package com.lowdragmc.entitystudio.runtime.entity;

/**
 * The one timeline every body this client only watches is drawn on — Unreal's fixed-tick interpolation clock in
 * {@code NetworkPredictionWorldManager}.
 *
 * <p>The server stamps everything it says with the frame it was true at ({@code ESStateSync}, the level's game time). A
 * body somebody else moves is shown as the server had it at {@link #frame()}, {@link #DESIRED_FRAMES} behind the
 * newest frame heard, and never guessed forward: Unreal's interpolation does not extrapolate either ("if we under run
 * an interpolation buffer we just use latest state"). So what is drawn is always something the server said, with no
 * corrections on watched bodies, and the price is the buffer.
 *
 * <p>One per level, as Unreal's is one per world ("all interpolated simulations are on the same timeline"), so two
 * bodies the server had touching are drawn touching.
 *
 * <p>Advanced by one frame once per client tick, before anything ticks ({@code ESClientRuntime}): Minecraft ticks
 * twenty times a second on both ends, so a tick is the real time Unreal accumulates. Between two ticks the drawing
 * lerps from one frame to the next (Unreal's {@code PCT}). Held while the game is paused, as the entities it draws
 * are.
 */
public final class ProxyTimeline {

    /** Nothing heard yet, or not started. */
    public static final long NONE = Long.MIN_VALUE;

    /**
     * How far behind the newest frame heard the drawing runs: Unreal's {@code FixedTickInterpolationBufferedMS}, 100 ms,
     * at fifty milliseconds a frame. It covers frames that arrive late or two at once, as the server and this client
     * tick on their own clocks.
     */
    public static final int DESIRED_FRAMES = 2;

    /**
     * Further behind than this and the timeline jumps back to {@link #DESIRED_FRAMES} behind: Unreal's
     * {@code IndependentTickInterpolationMaxBufferedMS}, 250 ms.
     *
     * <p>Unreal's fixed-tick clock has no such rule, only its independent-tick one. Taken because a stalled Minecraft
     * server catches up by running ticks back to back, and all those frames land here at once: without it the drawing
     * would stay that much further behind for the rest of the session.
     */
    public static final int MAX_FRAMES = 5;

    private long latest = NONE;
    private long frame = NONE;

    /** The server said something true at {@code serverFrame}. */
    public void heard(long serverFrame) {
        if (serverFrame > latest) {
            latest = serverFrame;
        }
    }

    /**
     * One client tick: on by a frame while there is one to go on to, held at the newest when there is not (Unreal's
     * {@code InterpolateRate = 0} when {@code NumBufferedFrames <= 0}), and back to {@link #DESIRED_FRAMES} behind when
     * it has fallen more than {@link #MAX_FRAMES} behind.
     */
    public void advance() {
        if (latest == NONE) {
            return;
        }
        if (frame == NONE) {
            frame = latest - DESIRED_FRAMES;
            return;
        }
        long buffered = latest - frame;
        if (buffered > MAX_FRAMES) {
            frame = latest - DESIRED_FRAMES;
        } else if (buffered > 0) {
            frame++;
        }
    }

    /** The frame watched bodies are drawn at this tick, or {@link #NONE} before anything was heard. */
    public long frame() {
        return frame;
    }

    /** The newest frame heard, or {@link #NONE}. */
    public long latest() {
        return latest;
    }
}
