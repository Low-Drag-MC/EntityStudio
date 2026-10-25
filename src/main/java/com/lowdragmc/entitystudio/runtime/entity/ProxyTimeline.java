package com.lowdragmc.entitystudio.runtime.entity;

/**
 * <b>The one timeline every body this client only watches is drawn on</b> — Unreal's fixed-tick interpolation clock
 * ({@code NetworkPredictionWorldManager.cpp:372-460}).
 *
 * <p>The server stamps everything it says with the frame it was true at ({@code ESStateSync}, the level's game time). A
 * body somebody else moves is shown here as the server had it at {@link #frame()}, which runs
 * {@link #DESIRED_FRAMES} behind the newest frame heard — and is never guessed forward from there. Unreal's
 * interpolation does not extrapolate: "if we under run an interpolation buffer we just use latest state ('cap at
 * 100%')" ({@code NetworkPredictionService_Interpolate.inl:27}). So what is drawn is always something the server
 * said — "client is never wrong. You will never see corrections on interpolated objects" (same file, :15) — and the
 * price is the buffer.
 *
 * <p><b>One per level</b>, as Unreal's is one per world: "all interpolated simulations are on the same timeline … they
 * have the same amount of buffered frames" (:22-23), so two bodies the server had touching are drawn touching.
 *
 * <p>Advanced once per client tick, before anything ticks ({@code ESClientRuntime}), by one frame — the real time
 * Unreal accumulates, at Minecraft's twenty ticks a second on both ends; between two ticks the drawing lerps from one
 * frame to the next, which is Unreal's {@code PCT}. Held while the game is paused, as the entities it draws are.
 */
public final class ProxyTimeline {

    /** Nothing heard yet, or not started. */
    public static final long NONE = Long.MIN_VALUE;

    /**
     * How far behind the newest frame heard the drawing runs: Unreal's {@code FixedTickInterpolationBufferedMS}, 100 ms
     * ({@code NetworkPredictionSettings.h:41-43}), at fifty milliseconds a frame. What it covers is the frames that
     * arrive late or two at once — the server and this client tick on their own clocks.
     */
    public static final int DESIRED_FRAMES = 2;

    /**
     * Further behind than this and the timeline jumps to {@link #DESIRED_FRAMES} behind again: Unreal's
     * {@code IndependentTickInterpolationMaxBufferedMS}, 250 ms ({@code NetworkPredictionSettings.h:49-51},
     * {@code NetworkPredictionWorldManager.cpp:470-475} "fell behind").
     *
     * <p>⚠️ Unreal's fixed-tick clock has no such rule — its independent-tick one does. Taken because a Minecraft server
     * that stalls catches up by running its ticks back to back, and every one of those frames lands here at once: with
     * no rule the drawing would stay that much further behind for the rest of the session.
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
     * One client tick: on by a frame while there is a frame to go on to, held at the newest one when there is not
     * (Unreal's {@code InterpolateRate = 0} when {@code NumBufferedFrames <= 0}), and back to {@link #DESIRED_FRAMES}
     * behind when it has fallen more than {@link #MAX_FRAMES} behind.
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
