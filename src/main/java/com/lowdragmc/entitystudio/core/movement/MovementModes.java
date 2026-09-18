package com.lowdragmc.entitystudio.core.movement;

/** The ids this package ships, so nothing has to spell them as literals. */
public final class MovementModes {

    /**
     * "Nobody has decided yet" — the id a fresh {@link MoveState} carries.
     *
     * <p>A distinct value rather than defaulting to {@link #FALLING}, because "still at the factory
     * setting" and "genuinely falling" have to be told apart: the mover fills in its table's starting
     * mode the first time it is asked, and doing that unconditionally would overwrite a mode that had
     * already arrived from the server. That overwrite has no symptom other than the client animating
     * the wrong mode for a while.
     */
    public static final String NONE = "";

    public static final String WALKING = "es:walking";
    public static final String FALLING = "es:falling";
    public static final String SWIMMING = "es:swimming";
    /** On a ladder, a vine or a scaffold. */
    public static final String CLIMBING = "es:climbing";
    /** Free flight with gravity switched off — a creative-mode player. */
    public static final String FLYING = "es:flying";
    /** Gliding on an elytra. */
    public static final String GLIDING = "es:gliding";

    /**
     * The ids this package ships, for a picker to suggest.
     *
     * <p>⚠️ <b>Suggestions, not the valid set.</b> A mode is looked up on the mover by name, so a
     * prefab may carry one nobody here has heard of — anything offering this list has to go on
     * accepting a value that is not in it.
     */
    public static java.util.List<String> ids() {
        return java.util.List.of(WALKING, FALLING, SWIMMING, CLIMBING, FLYING, GLIDING);
    }

    private MovementModes() {
    }
}
