package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

/**
 * <b>How far the frame being drawn is into the current tick</b>, asked from common code.
 *
 * <p>Vanilla's partial tick, behind a seam. It exists because the value is the <b>client's</b> —
 * {@code Minecraft.getTimer()} — and {@code runtime/**} is forbidden from naming a client type
 * ({@code ArchitectureGuardTest.runtimeDoesNotDependOnSceneEditorOrRendering}), while the things
 * that need it are components, which live on both sides by design.
 *
 * <p>The same inversion {@code FxPlaybacks} is: the client installs an answer at startup, and a
 * dedicated server never does. <b>{@code 1} is the answer where nothing is installed</b>, and it is
 * the honest one rather than a fallback — one whole tick in is <i>the tick itself</i>, which is
 * exactly what a machine with no frames should say.
 */
public final class FrameTime {

    /** What the client installs. */
    @FunctionalInterface
    public interface Source {
        /** {@code [0, 1]}, where 1 is the tick itself. */
        float partialTicks();
    }

    @Nullable
    private static Source source;

    private FrameTime() {
    }

    /** Installed once by the client; null clears it, which is what a test that finished does. */
    public static void install(@Nullable Source source) {
        FrameTime.source = source;
    }

    /**
     * How far into the tick the frame being drawn is, or {@code 1} on a machine that draws nothing.
     *
     * <p>⚠️ Only meaningful <i>during</i> a frame. Asked from a tick it answers whatever the last
     * frame happened to be at, which is why anything that must agree with another machine passes
     * {@code 1} explicitly instead of calling this.
     */
    public static float partialTicks() {
        Source installed = source;
        return installed == null ? 1f : installed.partialTicks();
    }

    private static double worldSeconds;

    /**
     * Unreal's {@code UWorld::TimeSeconds}: the client's frame clock, standing still while the game is paused; 0 on a
     * machine that draws nothing. What a Rigid Body node tells "not evaluated for a while" by. Render thread.
     */
    public static double worldSeconds() {
        return worldSeconds;
    }

    /** The client's frame driver, once a frame, with the frame's world time. */
    public static void advanceWorld(float seconds) {
        worldSeconds += seconds;
    }
}
