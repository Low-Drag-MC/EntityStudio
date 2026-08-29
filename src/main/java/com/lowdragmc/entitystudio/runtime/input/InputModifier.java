package com.lowdragmc.entitystudio.runtime.input;

/**
 * A step in the chain that turns a raw device value into what an action is worth — Unreal's
 * {@code UInputModifier} ({@code InputModifiers.h:16}).
 *
 * <p>Applied <b>in order</b>, each taking the previous one's output. The order is the author's, and
 * it matters: a dead zone before a response curve and one after it are different feels.
 *
 * <p><b>Two chains, not one.</b> A mapping's modifiers run first (they are about <i>this key on this
 * device</i> — invert this stick, deadzone this trigger), then the action's (they are about what the
 * action means — scale, curve). Unreal draws the same line and its comment says so explicitly:
 * "Modifiers defined in the Input Action asset will be applied AFTER any modifiers defined in
 * individual key mappings".
 *
 * <p>May hold state — smoothing does — for the same reason a trigger may: this runs once, on the one
 * machine with the keyboard, before the request is recorded.
 */
public abstract class InputModifier {

    /** Registry id — {@code "es:negate"}, {@code "mymod:aim_assist"}. */
    public abstract String id();

    /**
     * The value this step produces.
     *
     * <p>⚠️ Whatever type is returned, the caller converts it back to the action's declared type
     * before the next step. That is Unreal's rule ({@code "it will be reset to the value type of the
     * associated action"}) and it is what stops a swizzle on a 1D action quietly producing a value
     * whose second component nothing will ever read.
     */
    public abstract InputValue modify(InputValue value, float deltaSeconds);

    /** Forgets anything accumulated. */
    public void reset() {
    }

    /** An independent instance with the same authored numbers — see {@link InputTrigger#copy()}. */
    public abstract InputModifier copy();
}
