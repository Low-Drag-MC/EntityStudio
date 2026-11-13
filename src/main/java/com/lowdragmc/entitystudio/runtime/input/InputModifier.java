package com.lowdragmc.entitystudio.runtime.input;

/**
 * A step in the chain that turns a raw device value into what an action is worth — Unreal's
 * {@code UInputModifier}.
 *
 * <p>Applied in the author's order, each taking the previous one's output: a dead zone before a response curve and
 * one after it feel different.
 *
 * <p>Two chains, as in Unreal: a mapping's modifiers run first (about this key on this device — invert this stick),
 * then the action's (about what the action means — scale, curve).
 *
 * <p>May hold state (smoothing does), as a trigger may: it runs once, on the machine with the keyboard, before the
 * request is recorded.
 */
public abstract class InputModifier {

    /** Registry id — {@code "es:negate"}, {@code "mymod:aim_assist"}. */
    public abstract String id();

    /**
     * The value this step produces.
     *
     * <p>Whatever type is returned, the caller converts it back to the action's declared type before the next step.
     * Unreal's rule; it stops a swizzle on a 1D action producing a second component nothing reads.
     */
    public abstract InputValue modify(InputValue value, float deltaSeconds);

    /** Forgets anything accumulated. */
    public void reset() {}

    /** An independent instance with the same authored numbers — see {@link InputTrigger#copy()}. */
    public abstract InputModifier copy();
}
