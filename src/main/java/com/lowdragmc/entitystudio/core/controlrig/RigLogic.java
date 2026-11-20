package com.lowdragmc.entitystudio.core.controlrig;

/**
 * What a rig does, written in Java: one method per event. The first of the ways to author a rig, and what the other
 * ways come down to: a graph compiles to a program that implements this same interface.
 *
 * <p>One instance per rig instance, made by the definition's factory, so an implementation keeps whatever it
 * remembers between frames in its own fields: a foot's planted position, a spring's velocity, the elements it looked
 * up during construction.
 *
 * <p>Everything a method needs comes through the {@link RigContext}: the hierarchy, the variables, time, the world.
 * Evaluated wherever the host evaluates the rig, which in the game is an animation worker: read the world only
 * through the context, and write nothing but the rig's own state.
 *
 * <pre>{@code
 * final class LookAt implements RigLogic {
 *     private final CachedRigElement head = new CachedRigElement(RigElementKey.bone("head"));
 *     private final Trs scratch = new Trs();
 *
 *     public void forwardsSolve(RigContext context) {
 *         RigTransformElement bone = head.resolveTransform(context.hierarchy());
 *         if (bone != null) {
 *             context.hierarchy().getGlobalTransform(bone, scratch);
 *             // ... turn scratch toward a target ...
 *             context.hierarchy().setGlobalTransform(bone, scratch, true);
 *         }
 *     }
 * }
 * }</pre>
 */
public interface RigLogic {

    /** {@link RigEvents#CONSTRUCTION}: the one place elements may be added, removed or reparented. */
    default void construction(RigContext context) {}

    /** {@link RigEvents#POST_CONSTRUCTION}. */
    default void postConstruction(RigContext context) {}

    /** {@link RigEvents#PRE_FORWARDS_SOLVE}. */
    default void preForwardsSolve(RigContext context) {}

    /** {@link RigEvents#FORWARDS_SOLVE}: every frame, from controls and the incoming pose to bones. */
    default void forwardsSolve(RigContext context) {}

    /** {@link RigEvents#POST_FORWARDS_SOLVE}. */
    default void postForwardsSolve(RigContext context) {}

    /** {@link RigEvents#BACKWARDS_SOLVE}: from bones back to the control values that give them. */
    default void backwardsSolve(RigContext context) {}

    /** {@link RigEvents#INTERACTION}: while a control is being dragged. */
    default void interaction(RigContext context) {}

    /**
     * An event of the rig's own naming.
     *
     * @return whether this rig has such an event
     */
    default boolean userEvent(String name, RigContext context) {
        return false;
    }

    /**
     * Whether this rig does anything on {@code event}. A host uses it to leave out of the queue what would do
     * nothing, and to know whether a rig can be solved backwards at all. The default says yes to every built-in
     * event; a rig that does not implement one may say so.
     */
    default boolean supports(String event) {
        return true;
    }

    /** Before the events of one evaluation: once a frame, before any of them runs. */
    default void beginEvaluation() {}

    /**
     * Whether the logic was stopped partway by somebody stepping through it: the rig then runs no more of this
     * evaluation's events, so that what it holds stays as it was at the stop. Only a logic that can be stepped
     * through ever says yes.
     */
    default boolean isHalted() {
        return false;
    }

    /** A rig that does nothing. */
    RigLogic NONE = new RigLogic() {};
}
