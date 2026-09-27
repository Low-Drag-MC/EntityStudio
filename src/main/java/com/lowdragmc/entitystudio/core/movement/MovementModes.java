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

    /**
     * A mode's name in the lang file: {@code es:walking} → {@code es.movement_mode.es_walking}. Built from the id,
     * so another mod's mode gets a key of its own.
     */
    public static String labelKey(String id) {
        return "es.movement_mode." + id.replace(':', '_');
    }

    /**
     * <b>Everything a vanilla player can do with its legs</b>, onto {@code table} — the modes, and
     * the rules that move between them, placed so that vanilla's precedence holds. Unreal's
     * {@code UCharacterMoverComponent} sets its defaults up in its constructor; this is that, in a
     * place the mover and the tests both build from.
     *
     * <h2>⭐ Where each rule is put is the priority</h2>
     *
     * <p>Vanilla decides in five places: {@code LivingEntity.travel} branches on water, then lava,
     * then an open elytra, then everything else — inside which the climbable clamp runs and
     * levitation overwrites it — while creative flight sits above the lot. Unreal's tool for "this
     * rule may not pull the body out of that mode" is to leave the rule off that mode
     * ({@code UBaseMovementMode::Transitions}), and that is how it is said here:
     *
     * <table>
     *   <tr><th>rule</th><th>on, in this order</th><th>not on, because</th></tr>
     *   <tr><td>flight</td><td>walking, falling, swimming, climbing, gliding — <b>first</b> on
     *       each</td><td>—, nothing outranks it</td></tr>
     *   <tr><td>fluid</td><td>walking, falling, climbing, gliding</td><td>flying</td></tr>
     *   <tr><td>glide</td><td>walking, falling, climbing</td><td>flying, swimming</td></tr>
     *   <tr><td>levitation</td><td>walking, climbing</td><td>flying, swimming, gliding</td></tr>
     *   <tr><td>climbable</td><td>walking, falling</td><td>flying, swimming, gliding — and
     *       a levitating body, which the rule itself refuses</td></tr>
     * </table>
     *
     * <p>⚠️⚠️ It used to be one ordered list of global rules, with a rule of the solver's own making
     * doing the precedence: a rule that named the running mode <i>ended the scan</i>, so "flight
     * holds" silenced "water holds" below it. Unreal has no such veto — a rule naming the running
     * mode is simply not a match — and without it a creative player in water flips between flying
     * and swimming every tick ({@code ModePriorityTest}).
     *
     * <p>⚠️⚠️ And flight is <b>not</b> a global rule, though "whatever it was doing" sounds like
     * one. Unreal asks the running mode's rules <i>before</i> the global ones, so a global rule
     * cannot outrank anything a mode carries: a creative flier walking into water went walking →
     * swimming → flying inside one tick, entering and leaving a swim it never swam. First on every
     * mode is how Unreal says "above all of these".
     *
     * <p>⚠️ The price, which is Unreal's too: a mode a subclass adds later gets none of these
     * unless it is given them, with {@link ModeTable#transition(String, MoveTransition)} or its own
     * {@link MovementMode#transitions()}.
     *
     * <p>Ahead of all of these, each of walking, flying, gliding, climbing and swimming asks one
     * rule of its own, which it brings: whether the body may be in it at all — a floor, leave to fly,
     * a wing, a ladder, fluid ({@code LeaveGroundTransition} and its siblings). Nothing here puts
     * them there; a table that holds the mode has them. They are what make a request's suggested mode
     * safe to obey.
     */
    public static ModeTable character(ModeTable table) {
        table.put(new com.lowdragmc.entitystudio.core.movement.modes.WalkingMode())
                .put(new com.lowdragmc.entitystudio.core.movement.modes.FallingMode())
                .put(new com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode())
                .put(new com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode())
                .put(new com.lowdragmc.entitystudio.core.movement.modes.FlyingMode())
                .put(new com.lowdragmc.entitystudio.core.movement.modes.GlidingMode())
                .starting(FALLING);   // start airborne; the first tick finds the floor
        // a fresh rule per placement, not one shared: each placement's numbers are its own.
        // ⚠️ Flight first — the order a mode's rules are added in is the order they are asked in
        for (String mode : java.util.List.of(WALKING, FALLING, SWIMMING, CLIMBING, GLIDING)) {
            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions
                    .EnterFlightTransition());
        }
        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING, GLIDING)) {
            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions
                    .EnterFluidTransition());
        }
        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING)) {
            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions
                    .EnterGlideTransition());
        }
        for (String mode : java.util.List.of(WALKING, CLIMBING)) {
            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions
                    .LevitationTransition());
        }
        for (String mode : java.util.List.of(WALKING, FALLING)) {
            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions
                    .EnterClimbableTransition());
        }
        return table;
    }

    private MovementModes() {
    }
}
