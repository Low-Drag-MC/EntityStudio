package com.lowdragmc.entitystudio.core.controlrig;

/**
 * The events a rig's logic answers. A host runs a queue of them per evaluation, by default just
 * {@link #FORWARDS_SOLVE}; a rig may also answer events of its author's own naming.
 *
 * @implNote The names are Unreal's ({@code FRigUnit_BeginExecution::EventName} and its siblings), kept letter for
 *     letter so a rig described for one reads the same in the other.
 */
public final class RigEvents {

    private RigEvents() {}

    /**
     * Runs when the rig is set up and whenever it asks to be set up again, on a hierarchy freshly copied from the
     * rig's own. The only event that may add, remove or reparent elements.
     */
    public static final String CONSTRUCTION = "Construction";
    /** Runs right after {@link #CONSTRUCTION}. */
    public static final String POST_CONSTRUCTION = "PostConstruction";

    public static final String PRE_FORWARDS_SOLVE = "Pre Forwards Solve";
    /** The every-frame event: controls and the incoming pose in, bones out. */
    public static final String FORWARDS_SOLVE = "Forwards Solve";

    public static final String POST_FORWARDS_SOLVE = "Post Forwards Solve";
    /**
     * The other direction: from the bones, work out the control values that would have put them there. Not run every
     * frame; what bakes an animation onto controls, and what a rig layered on an animation runs first.
     */
    public static final String BACKWARDS_SOLVE = "Backwards Solve";
    /** Runs while a control is being dragged, before the solve. */
    public static final String INTERACTION = "Interaction";

    /**
     * The events a host may put in a rig's queue: the solves, and a construction for a rig that is to be rebuilt
     * every frame. The pre and post events and the interaction are run around the forwards solve by the rig itself.
     */
    public static final java.util.List<String> QUEUEABLE =
            java.util.List.of(FORWARDS_SOLVE, BACKWARDS_SOLVE, CONSTRUCTION);

    private static final java.util.Set<String> BUILT_IN = java.util.Set.of(
            CONSTRUCTION,
            POST_CONSTRUCTION,
            PRE_FORWARDS_SOLVE,
            FORWARDS_SOLVE,
            POST_FORWARDS_SOLVE,
            BACKWARDS_SOLVE,
            INTERACTION);

    /** Whether an event is one of the rig's own machinery's, rather than one of a rig author's naming. */
    public static boolean isBuiltIn(String event) {
        return BUILT_IN.contains(event);
    }
}
