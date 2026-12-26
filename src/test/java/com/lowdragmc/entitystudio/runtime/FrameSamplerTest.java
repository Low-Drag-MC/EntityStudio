package com.lowdragmc.entitystudio.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link FrameSampler}: whose a slow frame was. */
class FrameSamplerTest {

    @TempDir
    Path folder;

    @AfterEach
    void off() {
        StudioProfiler.watchSpikes(0, null);
    }

    private static StackTraceElement[] stack(String... at) {
        StackTraceElement[] out = new StackTraceElement[at.length];
        for (int i = 0; i < at.length; i++) {
            int dot = at[i].lastIndexOf('.');
            out[i] = new StackTraceElement(at[i].substring(0, dot), at[i].substring(dot + 1), null, 1);
        }
        return out;
    }

    @Test
    void saysWhatAStackIsAtAndWhoAsked() {
        StackTraceElement[] shader = stack(
                "org.lwjgl.opengl.GL20C.nglLinkProgram",
                "org.lwjgl.opengl.GL20C.glLinkProgram",
                "com.mojang.blaze3d.platform.GlStateManager.glLinkProgram",
                "net.minecraft.client.renderer.ShaderInstance.<init>",
                "some.mod.fire.Flames.load",
                "net.minecraft.client.Minecraft.runTick");
        assertEquals("making shaders", FrameSampler.what(shader));
        assertEquals("ShaderInstance.<init> <- Flames.load", FrameSampler.where(shader));

        StackTraceElement[] show = stack(
                "org.lwjgl.system.JNI.invokePV",
                "org.lwjgl.glfw.GLFW.glfwSwapBuffers",
                "com.mojang.blaze3d.systems.RenderSystem.flipFrame",
                "net.minecraft.client.Minecraft.runTick");
        assertEquals("waiting for the graphics card to show it", FrameSampler.what(show));
        assertEquals("Minecraft.runTick", FrameSampler.where(show));

        assertEquals(
                "the window's messages (mouse, keyboard)",
                FrameSampler.what(
                        stack("org.lwjgl.glfw.GLFW.glfwPollEvents", "net.minecraft.client.Minecraft.runTick")));
        assertEquals(
                "reading or writing files",
                FrameSampler.what(stack(
                        "sun.nio.ch.FileDispatcherImpl.read0",
                        "java.nio.channels.Channels.read",
                        "java.util.zip.InflaterInputStream.read",
                        "some.mod.Assets.read")));
        assertEquals(
                "working",
                FrameSampler.what(stack("java.io.DataInputStream.readInt", "some.mod.Assets.read")),
                "out of memory, for all one can tell");
        assertEquals(
                "loading classes",
                FrameSampler.what(stack(
                        "org.objectweb.asm.ClassReader.accept",
                        "org.spongepowered.asm.mixin.transformer.MixinTransformer.transformClass",
                        "some.mod.Flames.load")));
        assertEquals(
                "waiting for another thread",
                FrameSampler.what(stack(
                        "jdk.internal.misc.Unsafe.park",
                        "java.util.concurrent.locks.LockSupport.park",
                        "java.util.concurrent.CompletableFuture.join",
                        "a.B.c")));
        assertEquals(
                "working",
                FrameSampler.what(stack("java.util.HashMap.get", "a.B.c", "java.io.Reader.read")),
                "what called it is not what it is at");
    }

    private static final long MS = 1_000_000L;

    private static final StackTraceElement[] AT_WORK = stack("a.B.c");

    /** One whose thread is not running: the test is its clock. */
    private static FrameSampler stopped(LongSupplier collected) {
        FrameSampler sampler = new FrameSampler(40 * MS, null, collected);
        sampler.begins(0);
        return sampler;
    }

    private static void lookAt(FrameSampler sampler, long ms) {
        long frame = sampler.wakes(ms * MS);
        if (ms * MS - frame >= 10 * MS) {
            sampler.looks(frame, ms * MS, AT_WORK);
        }
    }

    private static String said(List<StudioProfiler.Cause> causes) {
        return causes.stream()
                .map(cause -> Math.round(cause.ms()) + " " + cause.what() + "/" + cause.where())
                .toList()
                .toString();
    }

    /** What stops both threads is nobody's code, wherever in a frame it comes. */
    @Test
    void aGarbageCollectionIsNotTheCodesItStopped() {
        long[] collected = {0};
        String collecting = FrameSampler.STOOD_STILL + "/" + FrameSampler.COLLECTING;

        FrameSampler early = stopped(() -> collected[0]);
        lookAt(early, 1);
        collected[0] += 70;
        // the first it sees of the frame's thread is after it
        lookAt(early, 73);
        lookAt(early, 74);
        assertEquals("[72 " + collecting + ", 2 working/B.c]", said(early.frameEnds(75 * MS, true)), "before any look");

        FrameSampler late = stopped(() -> collected[0]);
        for (int ms = 1; ms <= 20; ms++) {
            lookAt(late, ms);
        }
        collected[0] += 70;
        assertEquals(
                "[70 " + collecting + ", 10 working/B.c]",
                said(late.frameEnds(90 * MS, true)),
                "the frame's thread first to go on");
        lookAt(late, 91);
        assertEquals("[]", said(late.frameEnds(100 * MS, true)), "and none of it the next frame's");

        FrameSampler starved = stopped(() -> collected[0]);
        lookAt(starved, 1);
        assertEquals(
                "[59 " + FrameSampler.STOOD_STILL + "/" + FrameSampler.STARVED + "]",
                said(starved.frameEnds(60 * MS, true)),
                "nothing collected");
    }

    @Test
    void aSlowFrameSaysWhatItWasSpentOnAndIsWrittenDown() throws Exception {
        Path log = folder.resolve("logs/slow.txt");
        StudioProfiler.watchSpikes(40, log);
        StudioProfiler.onFrame(0);
        StudioProfiler.onFrame(0);
        // a machine with no processor to spare holds up the thread that looks as well: another frame, then
        double asleep = 0;
        for (int i = 1; i <= 15 && asleep <= 60; i++) {
            Thread.sleep(150);
            StudioProfiler.onFrame(0);
            List<StudioProfiler.Spike> spikes = StudioProfiler.spikes();
            assertEquals(i, spikes.size());
            for (StudioProfiler.Spike spike : spikes) {
                double seen = spike.causes().stream()
                        .mapToDouble(StudioProfiler.Cause::ms)
                        .sum();
                assertTrue(seen <= spike.wallMs(), "no more than there was: " + seen + " of " + spike);
                asleep = Math.max(
                        asleep,
                        spike.causes().stream()
                                .filter(cause -> cause.what().equals("waiting for another thread"))
                                .mapToDouble(StudioProfiler.Cause::ms)
                                .sum());
            }
        }
        assertTrue(asleep > 60, "it slept: " + StudioProfiler.spikes());

        // it is written as a frame begins: they go on, as a game's do
        String name = "aSlowFrameSaysWhatItWasSpentOnAndIsWrittenDown";
        String written = "";
        for (int i = 0; i < 1_000 && !written.contains(name); i++) {
            Thread.sleep(10);
            StudioProfiler.onFrame(0);
            written = Files.exists(log) ? Files.readString(log) : "";
        }
        assertTrue(written.contains(name), "with its stack: " + written);
    }

    /** Nobody watches: no thread of it. */
    @Test
    void itsThreadIsThereOnlyWhileSomebodyWatches() throws InterruptedException {
        assertTrue(goes(), "another test's");
        StudioProfiler.onFrame(0);
        assertFalse(isThere());
        StudioProfiler.watchSpikes(40, null);
        StudioProfiler.onFrame(0);
        assertTrue(isThere());
        StudioProfiler.watchSpikes(0, null);
        assertTrue(goes());

        StudioProfiler.watchSpikes(40, null);
        StudioProfiler.onFrame(0);
        StudioProfiler.stop();
        assertFalse(StudioProfiler.watchingSpikes());
        assertTrue(goes(), "the profiler's end is its end");
    }

    /** Each watch writes its own file, not after the last one's. */
    @Test
    void aWatchBeginsItsLogAnew() throws Exception {
        Path log = folder.resolve("slow.txt");
        Files.writeString(log, "of the last watch");
        StudioProfiler.watchSpikes(5, log);
        StudioProfiler.onFrame(0);
        for (int i = 0; i < 2; i++) {
            Thread.sleep(20);
            StudioProfiler.onFrame(0);
        }
        StudioProfiler.watchSpikes(0, null);
        assertTrue(goes());
        String text = Files.readString(log);
        assertFalse(text.contains("of the last watch"), text);
        assertEquals(2, text.split(" ms frame, ours", -1).length - 1, text);
    }

    private static boolean goes() throws InterruptedException {
        for (int i = 0; i < 200 && isThere(); i++) {
            Thread.sleep(10);
        }
        return !isThere();
    }

    private static boolean isThere() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.isAlive() && thread.getName().equals("EntityStudio slow frames"));
    }
}
