package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

/**
 * How far the frame being drawn is into the current tick, asked from common code.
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
}
