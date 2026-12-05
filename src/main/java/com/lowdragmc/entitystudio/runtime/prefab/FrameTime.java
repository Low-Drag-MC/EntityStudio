package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

/**
 * How far the frame being drawn is into the current tick, and which tick that is, asked from common code.
 *
 * <p>Vanilla's partial tick behind a seam: the value is the client's ({@code Minecraft.getTimer()}), {@code runtime}
 * may not name a client type ({@code ArchitectureGuardTest}), and what needs it are components, which live on both
 * sides. The same inversion as {@code FxPlaybacks}: the client installs an answer at startup, a dedicated server never
 * does. {@code 1} where nothing is installed is the honest answer, not a fallback: one whole tick in is the tick
 * itself, which is what a machine with no frames should say.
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

    private FrameTime() {}

    /** Installed once by the client; null clears it, which is what a test that finished does. */
    public static void install(@Nullable Source source) {
        FrameTime.source = source;
    }

    /**
     * How far into the tick the frame being drawn is, or {@code 1} on a machine that draws nothing. Only meaningful
     * during a frame: from a tick it answers wherever the last frame was, so anything that must agree with another
     * machine passes {@code 1} explicitly instead.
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
        frames++;
    }

    private static long frames;

    /** How many frames the client has drawn; 0 on a machine that draws nothing. Render thread. */
    public static long frames() {
        return frames;
    }

    /** What {@link #tickInProgress} answers between ticks, and always on a machine that draws nothing. */
    public static final long NO_TICK = -1L;

    private static long ticks;
    private static boolean ticking;

    @Nullable
    private static Thread tickThread;

    /**
     * The client's tick driver, as a tick begins: whatever that thread sets until {@link #endTick} is set in this
     * tick. The first tick is 1, so the one before it is never {@link #NO_TICK}.
     */
    public static void beginTick() {
        ticks++;
        ticking = true;
        tickThread = Thread.currentThread();
    }

    /** The client's tick driver, as the tick ends; again as a frame begins, in case a tick that threw never ended. */
    public static void endTick() {
        ticking = false;
    }

    /**
     * How many ticks the client has begun: the tick a frame drawn now is {@link #partialTicks} into. 0 on a machine that
     * draws nothing.
     */
    public static long ticks() {
        return ticks;
    }

    /**
     * The client tick being run on this thread now, or {@link #NO_TICK} anywhere else: during a frame (an animation's
     * notify), while a packet is handled, on a server's thread, and on a machine that draws nothing. What a value set now
     * is told by — set in a tick, it holds for the whole tick and the frames after it are drawn between ticks; set in a
     * frame, it is that frame's.
     */
    public static long tickInProgress() {
        return ticking && tickThread == Thread.currentThread() ? ticks : NO_TICK;
    }
}
