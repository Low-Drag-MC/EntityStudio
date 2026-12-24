package com.lowdragmc.entitystudio.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.StudioProfiler.Cause;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.Nullable;

/**
 * Sees what a slow frame is spent on, while {@link StudioProfiler#watchSpikes} watches for those: a thread of its own
 * that reads the frame's thread's stack every millisecond, once that frame has taken a share of what is slow. There is
 * none of it otherwise.
 *
 * <p>Whatever stops both threads at once leaves a gap between two readings. That is a garbage collection when one was
 * counted meanwhile, and else a machine with no processor to spare for the game.
 */
final class FrameSampler implements Runnable {

    /**
     * The stack the frame's thread was at — or null: both threads stood still {@code from} then until {@code at}, for a
     * garbage collection or not.
     */
    record Look(long from, long at, @Nullable StackTraceElement[] stack, boolean collecting) {}

    private record Written(LocalTime when, StudioProfiler.Spike spike) {}

    static final String STOOD_STILL = "the whole game stood still";
    static final String COLLECTING = "a garbage collection";
    static final String STARVED = "no processor left for it, or the Java runtime busy";

    /** Longer than the thread's own millisecond ever takes unless it, too, was stopped. */
    private static final long GAP_NANOS = 12_000_000L;

    /** Causes a slow frame is written down with; and lines of the stack each was mostly in. */
    private static final int KEEPS = 6;

    private static final int LINES = 60;

    /** Slow frames written down in one watch: a threshold no frame is under would fill the disk. */
    private static final int WRITES = 1000;

    private final long quietNanos;

    @Nullable
    private final Path log;
    /** Milliseconds this game has collected garbage for, standing still. */
    private final LongSupplier collected;

    private final ConcurrentLinkedQueue<Written> unwritten = new ConcurrentLinkedQueue<>();
    private int written;
    private final List<Look> looks = new ArrayList<>();

    @Nullable
    private Thread frames;

    private long began;
    /** When the sampling thread last woke. */
    private long woke;
    /** Nanoseconds it was to sleep after that. */
    private long sleepsFor;

    private long collectedThen;
    private volatile boolean stopped;

    /** @param log where slow frames are written down in full, or null */
    FrameSampler(long thresholdNanos, @Nullable Path log) {
        this(thresholdNanos, log, collectors());
    }

    FrameSampler(long thresholdNanos, @Nullable Path log, LongSupplier collected) {
        // most frames are over before it looks at all
        quietNanos = thresholdNanos / 4;
        this.log = log;
        this.collected = collected;
    }

    private static LongSupplier collectors() {
        // what cycles and concurrent ones count goes on beside the game
        List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .filter(bean ->
                        !bean.getName().contains("Cycles") && !bean.getName().contains("Concurrent"))
                .toList();
        return () -> {
            long sum = 0;
            for (GarbageCollectorMXBean bean : collectors) {
                sum += Math.max(0, bean.getCollectionTime());
            }
            return sum;
        };
    }

    /** Looks at {@code frames} from now on, a frame of it beginning. */
    synchronized void watch(Thread frames, long now) {
        this.frames = frames;
        begins(now);
        Thread thread = new Thread(this, "EntityStudio slow frames");
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void begins(long now) {
        began = now;
        woke = now;
        collectedThen = collected.getAsLong();
    }

    void stop() {
        stopped = true;
    }

    /**
     * A frame is over, on its own thread, and the next begins.
     *
     * @return what it was spent on, most first, when it was {@code slow}; else nothing
     */
    synchronized List<Cause> frameEnds(long now, boolean slow) {
        List<Cause> causes = List.of();
        if (slow) {
            // its thread may be the first to go on after what stopped both
            stoodStill(now);
            causes = causes(looks, began + quietNanos, now);
        }
        looks.clear();
        began = now;
        return causes;
    }

    /** Has a slow frame written down, with where in the code it was. */
    void write(StudioProfiler.Spike spike) {
        if (log != null) {
            unwritten.add(new Written(LocalTime.now(), spike));
        }
    }

    @Override
    public void run() {
        while (!stopped) {
            long now = System.nanoTime();
            long frame = wakes(now);
            long pause = 1;
            if (now - frame >= quietNanos) {
                pause = looks(frame, now, frames.getStackTrace());
            } else {
                writeDown();
                synchronized (this) {
                    // a slow disk is this thread's own
                    woke = System.nanoTime();
                }
            }
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                return;
            }
        }
        writeDown();
    }

    /** @return when the frame under way began */
    synchronized long wakes(long now) {
        stoodStill(now);
        woke = now;
        sleepsFor = 1_000_000L;
        collectedThen = collected.getAsLong();
        return began;
    }

    /** @return milliseconds before the next look: ever more in a frame that goes on for seconds */
    synchronized long looks(long frame, long now, StackTraceElement[] stack) {
        if (began == frame) {
            looks.add(new Look(now, now, stack, false));
        }
        long pause = 1 + looks.size() / 200;
        sleepsFor = pause * 1_000_000L;
        return pause;
    }

    /** Keeps it, when it is long past the time this thread should have woken. */
    private void stoodStill(long now) {
        long from = Math.max(woke, began);
        if (now - from > GAP_NANOS + sleepsFor) {
            looks.add(new Look(from, now, null, collected.getAsLong() > collectedThen));
        }
    }

    private void writeDown() {
        for (Written next = unwritten.poll(); next != null; next = unwritten.poll()) {
            if (written > WRITES) {
                continue;
            }
            try {
                Files.createDirectories(log.toAbsolutePath().getParent());
                // each watch its own
                Files.writeString(
                        log,
                        written == WRITES ? "and more, not written down\n" : text(next),
                        StandardOpenOption.CREATE,
                        written == 0 ? StandardOpenOption.TRUNCATE_EXISTING : StandardOpenOption.APPEND,
                        StandardOpenOption.WRITE);
                written++;
            } catch (IOException e) {
                EntityStudio.LOGGER.warn("cannot write slow frames to {}", log, e);
                unwritten.clear();
            }
        }
    }

    private static String text(Written slow) {
        StringBuilder text = new StringBuilder(
                        slow.when.truncatedTo(ChronoUnit.MILLIS).toString())
                .append("  ")
                .append(slow.spike)
                .append('\n');
        for (Cause cause : slow.spike.causes()) {
            text.append("  ").append(cause).append('\n');
            for (StackTraceElement at :
                    cause.stack().subList(0, Math.min(LINES, cause.stack().size()))) {
                text.append("      ").append(at).append('\n');
            }
        }
        return text.append('\n').toString();
    }

    // ---- what a stack is doing

    static List<Cause> causes(List<Look> looks, long from, long to) {
        Map<String, Cause> found = new LinkedHashMap<>();
        long before = from;
        for (int i = 0; i < looks.size(); i++) {
            Look look = looks.get(i);
            String what = STOOD_STILL;
            String where = look.collecting ? COLLECTING : STARVED;
            List<StackTraceElement> stack = List.of();
            long took = look.at - look.from;
            if (look.stack != null) {
                what = what(look.stack);
                where = where(look.stack);
                stack = List.of(look.stack);
                // the last one is what it was still at when it ended
                took = (i == looks.size() - 1 ? to : look.at) - before;
            }
            before = Math.max(before, look.at);
            if (took > 0) {
                found.merge(
                        what + where,
                        new Cause(what, where, took / 1_000_000.0, stack),
                        (a, b) -> new Cause(a.what(), a.where(), a.ms() + b.ms(), a.stack()));
            }
        }
        return found.values().stream()
                .sorted(Comparator.comparingDouble(Cause::ms).reversed())
                .limit(KEEPS)
                .toList();
    }

    /** What code with this stack is at, in plain words. */
    static String what(StackTraceElement[] stack) {
        for (StackTraceElement at : stack) {
            String type = at.getClassName();
            String method = at.getMethodName();
            if (type.startsWith("org.lwjgl.glfw.")) {
                return method.contains("SwapBuffers")
                        ? "waiting for the graphics card to show it"
                        : method.contains("WaitEvents")
                                ? "keeping to the frame limit"
                                : method.contains("PollEvents")
                                        ? "the window's messages (mouse, keyboard)"
                                        : "the window";
            }
            if (type.startsWith("org.lwjgl.opengl.")) {
                return driver(method);
            }
            if (type.startsWith("org.lwjgl.stb.")) {
                return "reading pictures";
            }
            if (method.equals("park")
                    || type.equals("java.lang.Object") && method.startsWith("wait")
                    || type.equals("java.lang.Thread") && method.startsWith("sleep")) {
                return "waiting for another thread";
            }
            if (type.equals("java.lang.ClassLoader")
                    || type.startsWith("cpw.mods.cl.")
                    || type.startsWith("org.objectweb.asm.")
                    || type.startsWith("org.spongepowered.asm.mixin.transformer.")
                    || type.startsWith("java.lang.invoke.LambdaForm")
                    || type.startsWith("java.lang.invoke.InnerClassLambda")) {
                return "loading classes";
            }
            if (type.startsWith("java.util.zip.")) {
                return "packing or unpacking data";
            }
            if (type.startsWith("java.io.File")
                    || type.equals("java.io.RandomAccessFile")
                    || type.equals("java.io.WinNTFileSystem")
                    || type.startsWith("java.nio.file.")
                    || type.startsWith("sun.nio.fs.")
                    || type.startsWith("sun.nio.ch.File")) {
                return "reading or writing files";
            }
            if (!isPlumbing(type)) {
                break;
            }
        }
        return "working";
    }

    private static String driver(String method) {
        if (has(
                method,
                "CompileShader",
                "LinkProgram",
                "ProgramBinary",
                "GetProgram",
                "GetShader",
                "ValidateProgram")) {
            return "making shaders";
        }
        if (has(
                method,
                "WaitSync",
                "GetQuery",
                "MapBuffer",
                "ReadPixels",
                "Finish",
                "GetTexImage",
                "GetBufferSubData")) {
            return "waiting for the graphics card";
        }
        if (has(
                method,
                "TexImage",
                "TexSubImage",
                "TexStorage",
                "Mipmap",
                "BufferData",
                "BufferSubData",
                "BufferStorage")) {
            return "sending pictures or meshes to the graphics card";
        }
        // what a program needs the first time it draws is only made then
        return has(method, "Draw", "Dispatch")
                ? "the graphics driver, drawing (or making what a shader's first use needs)"
                : "the graphics driver";
    }

    private static boolean has(String method, String... parts) {
        for (String part : parts) {
            if (method.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** The code that is at it, past the libraries under it; and the mod's that asked, when the game's own is. */
    static String where(StackTraceElement[] stack) {
        StackTraceElement at = null;
        for (StackTraceElement each : stack) {
            String type = each.getClassName();
            if (isPlumbing(type)) {
                continue;
            }
            if (at == null) {
                at = each;
            }
            if (!isGames(type)) {
                return at == each ? name(each) : name(at) + " <- " + name(each);
            }
        }
        return at == null ? "" : name(at);
    }

    private static String name(StackTraceElement at) {
        String type = at.getClassName();
        return type.substring(type.lastIndexOf('.') + 1) + "." + at.getMethodName();
    }

    private static boolean isPlumbing(String type) {
        return type.startsWith("java.")
                || type.startsWith("javax.")
                || type.startsWith("jdk.")
                || type.startsWith("sun.")
                || type.startsWith("com.sun.")
                || type.startsWith("org.lwjgl.")
                || type.startsWith("cpw.mods.")
                || type.startsWith("org.objectweb.asm.")
                || type.startsWith("org.spongepowered.asm.")
                || type.startsWith("it.unimi.")
                || type.startsWith("com.google.")
                || type.startsWith("com.mojang.blaze3d.");
    }

    private static boolean isGames(String type) {
        return type.startsWith("net.minecraft.") || type.startsWith("com.mojang.") || type.startsWith("net.neoforged.");
    }
}
