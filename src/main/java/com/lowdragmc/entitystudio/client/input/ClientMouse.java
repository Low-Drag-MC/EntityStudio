package com.lowdragmc.entitystudio.client.input;

/**
 * <b>What the mouse asked for this frame, after Minecraft's own filtering and before anything turned
 * anybody.</b>
 *
 * <p>⚠️ <b>Not the raw device delta, and that is the whole design.</b>
 * {@code MouseHandler.turnPlayer} does six things to the accumulated deltas before it turns the
 * player — the sensitivity curve {@code (s*0.6+0.2)³·8}, cinematic smoothing, the spyglass's reduced
 * factor, inverted-Y, and the tutorial's hint — and only then calls {@code player.turn}. Taking the
 * raw deltas instead would mean re-implementing all five, which is the shape this project has paid
 * for four times already (see the notes on suppression cost). So {@code MouseHandlerMixin} lets
 * vanilla do every one of them and takes the <b>last line</b>: the two numbers it was about to hand
 * to {@code turn}.
 *
 * <p><b>Vanilla's units, not degrees.</b> {@code Entity.turn} multiplies by {@code 0.15} on the way
 * in, so these are degrees × 20/3. Keeping them in that scale is what makes the pass-through case —
 * a script that wires Look straight into Add Control Rotation — <b>bit-identical to vanilla</b>.
 * A Scalar modifier on the binding still means exactly "sensitivity multiplier".
 *
 * <p>⚠️ <b>Filled and read in the same frame, and the order is vanilla's rather than ours.</b>
 * {@code Minecraft.runTick} is {@code tick()} at :1167, then
 * {@code mouseHandler.handleAccumulatedMovement()} at :1196 — which is what reaches
 * {@code turnPlayer} and therefore {@code MouseHandlerMixin} — then {@code fireRenderFramePre} at
 * :1199, which is where the evaluation that reads this runs. So a frame's handlers see that frame's
 * mouse, not the previous one. Were those two ever to swap, every look would arrive one frame late
 * and nothing anywhere would say so.
 *
 * <p>⚠️ <b>Consumed, not sampled.</b> The frame pass reads it once and clears it; a frame in which
 * nothing evaluated must not let the previous frame's motion be counted twice. That is the same
 * rule vanilla applies to its own accumulator, which it zeroes at the end of every frame whether or
 * not it was used.
 */
public final class ClientMouse {

    private static float x;
    private static float y;

    private ClientMouse() {
    }

    /**
     * Called by {@code MouseHandlerMixin}, with the numbers vanilla was about to turn by.
     *
     * <p>⚠️ <b>Added, not assigned.</b> In practice {@code turnPlayer} runs at most once between two
     * {@link #clear}s, so the two are the same thing — but nothing enforces that, and assignment
     * quietly depends on it: a second call in one frame would <i>replace</i> the first rather than
     * compose with it, and the common second call carries <b>zero</b> (the mouse did not move), which
     * would erase a real one. Adding is also what the field already means, since vanilla's own
     * {@code accumulatedDX} is a sum over however many GLFW callbacks landed.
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
