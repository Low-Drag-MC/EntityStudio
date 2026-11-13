package com.lowdragmc.entitystudio.client.input;

/**
 * What the mouse asked for this frame, after Minecraft's own filtering and before anything turned anybody.
 *
 * <p>Not the raw device delta, and that is the design. {@code MouseHandler.turnPlayer} applies the sensitivity curve
 * {@code (s*0.6+0.2)³·8}, cinematic smoothing, the spyglass's reduced factor, inverted-Y and the tutorial's hint
 * before it calls {@code player.turn}; taking the raw deltas would mean re-implementing all five, a pattern this
 * project has paid for four times (see {@code MouseHandlerMixin}). So the mixin lets vanilla do every one and takes
 * the last line: the two numbers it was about to hand to {@code turn}.
 *
 * <p>Vanilla's units, not degrees: {@code Entity.turn} multiplies by {@code 0.15}, so these are degrees × 20/3. That
 * scale makes the pass-through case (a script wiring Look straight into Add Control Rotation) bit-identical to
 * vanilla, and a Scalar modifier on the binding still means exactly "sensitivity multiplier".
 *
 * <p>Filled and read in the same frame, in vanilla's order: {@code Minecraft.runTick} runs {@code tick()}, then
 * {@code mouseHandler.handleAccumulatedMovement()} (which reaches {@code turnPlayer} and the mixin), then
 * {@code fireRenderFramePre}, where the evaluation that reads this runs. Were the last two ever to swap, every look
 * would arrive a frame late and nothing would say so.
 *
 * <p>Consumed, not sampled: the frame pass reads it once and clears it, so a frame in which nothing evaluated does not
 * count the previous frame's motion twice — the rule vanilla applies to its own accumulator.
 */
public final class ClientMouse {

    private static float x;
    private static float y;

    private ClientMouse() {}

    /**
     * Called by {@code MouseHandlerMixin}, with the numbers vanilla was about to turn by.
     *
     * <p>Added, not assigned. In practice {@code turnPlayer} runs at most once between two {@link #clear}s, but
     * nothing enforces that: a second call in one frame would replace the first, and the common second call carries
     * zero (the mouse did not move), which would erase a real one. Vanilla's own {@code accumulatedDX} is likewise a
     * sum.
     */
    public static void offer(double deltaX, double deltaY) {
        x += (float) deltaX;
        y += (float) deltaY;
    }

    public static float x() {
        return x;
    }

    public static float y() {
        return y;
    }

    /** Once per frame, after the evaluation that read it. */
    public static void clear() {
        x = 0f;
        y = 0f;
    }
}
