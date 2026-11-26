package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modes.*;
import com.lowdragmc.entitystudio.core.movement.transitions.*;
import java.util.List;

/** The ids this package ships, so nothing has to spell them as literals. */
public final class MovementModes {

    /**
     * "Nobody has decided yet", the id a fresh {@link MoveState} carries. Distinct from {@link #FALLING} because "still
     * at the factory setting" and "genuinely falling" must be told apart: the mover fills in its table's starting mode
     * the first time it is asked, and doing that unconditionally would overwrite a mode already arrived from the
     * server, with no symptom but the client animating the wrong mode for a while.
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
     * The ids this package ships, for a picker to suggest — not the valid set. A mode is looked up on the mover by
     * name, so a prefab may carry one nobody here has heard of, and anything offering this list must still accept a
     * value not in it.
     */
    public static List<String> ids() {
        return List.of(WALKING, FALLING, SWIMMING, CLIMBING, FLYING, GLIDING);
    }

    /**
     * A mode's name in the lang file: {@code es:walking} → {@code es.movement_mode.es_walking}, and another mod's under
     * its own namespace, {@code mymod:hover} → {@code mymod.movement_mode.hover} — see {@link #langKey}.
     */
    public static String labelKey(String id) {
        return langKey("movement_mode", id);
    }

    /**
     * A movement thing's lang key, built from its id under the id's own namespace, so another mod names its modes,
     * rules and input blocks in its own lang file without knowing ours: {@code mymod:hover} →
     * {@code mymod.<kind>.hover}. Ours, and an id with no namespace, keep the keys they always had:
     * {@code es:walking} → {@code es.<kind>.es_walking}.
     */
    static String langKey(String kind, String id) {
        int colon = id.indexOf(':');
        if (colon < 0 || id.startsWith("es:")) {
            return "es." + kind + "." + id.replace(':', '_');
        }
        return id.substring(0, colon) + "." + kind + "." + id.substring(colon + 1);
    }

    /**
     * Everything a vanilla player can do with its legs, onto {@code table}: the modes, and the rules between them
     * placed so vanilla's precedence holds. Unreal's {@code UCharacterMoverComponent} sets its defaults up in its
     * constructor; this is that, in a place the mover and the tests both build from.
     *
     * <p>Where each rule is put is the priority. Vanilla decides in five places: {@code LivingEntity.travel} branches
     * on water, then lava, then an open elytra, then everything else (inside which the climbable clamp runs and
     * levitation overwrites it), while creative flight sits above the lot. Unreal's way to say "this rule may not pull
     * the body out of that mode" is to leave the rule off that mode ({@code UBaseMovementMode::Transitions}), and so
     * it is said here:
     *
     * <table>
     *   <tr><th>rule</th><th>on, in this order</th><th>not on, because</th></tr>
     *   <tr><td>flight</td><td>walking, falling, swimming, climbing, gliding — first on
     *       each</td><td>—, nothing outranks it</td></tr>
     *   <tr><td>fluid</td><td>walking, falling, climbing, gliding</td><td>flying</td></tr>
     *   <tr><td>glide</td><td>walking, falling, climbing</td><td>flying, swimming</td></tr>
     *   <tr><td>levitation</td><td>walking, climbing</td><td>flying, swimming, gliding</td></tr>
     *   <tr><td>climbable</td><td>walking, falling</td><td>flying, swimming, gliding — and
     *       a levitating body, which the rule itself refuses</td></tr>
     * </table>
     *
     * <p>Not one ordered list of global rules: that relied on a veto of the solver's own making (a rule naming the
     * running mode ended the scan, so "flight holds" silenced "water holds" below it). Unreal has no such veto — a rule
     * naming the running mode is simply not a match — and a single list without it flips a creative player in water
     * between flying and swimming every tick ({@code ModePriorityTest}).
     *
     * <p>And flight is not a global rule, though "whatever it was doing" sounds like one: Unreal asks the running
     * mode's rules before the global ones, so a global rule cannot outrank anything a mode carries — a creative flier
     * walking into water went walking → swimming → flying inside one tick. First on every mode is how Unreal says
     * "above all of these".
     *
     * <p>The price, Unreal's too: a mode a subclass adds later gets none of these unless given them, with
     * {@link ModeTable#transition(String, MoveTransition)} or its own {@link MovementMode#transitions()}.
     *
     * <p>Ahead of all of these, walking, flying, gliding, climbing and swimming each ask one rule they bring: whether
     * the body may be in the mode at all — a floor, leave to fly, a wing, a ladder, fluid
     * ({@code LeaveGroundTransition} and its siblings). A table holding the mode has them; they make a request's
     * suggested mode safe to obey.
     */
    public static ModeTable character(ModeTable table) {
        table.put(new WalkingMode())
                .put(new FallingMode())
                .put(new SwimmingMode())
                .put(new ClimbingMode())
                .put(new FlyingMode())
                .put(new GlidingMode())
                .starting(FALLING); // start airborne; the first tick finds the floor
        // a fresh rule per placement, not one shared: each placement's numbers are its own.
        // Flight first: the order a mode's rules are added in is the order they are asked in
        for (String mode : List.of(WALKING, FALLING, SWIMMING, CLIMBING, GLIDING)) {
            table.transition(mode, new EnterFlightTransition());
        }
        for (String mode : List.of(WALKING, FALLING, CLIMBING, GLIDING)) {
            table.transition(mode, new EnterFluidTransition());
        }
        for (String mode : List.of(WALKING, FALLING, CLIMBING)) {
            table.transition(mode, new EnterGlideTransition());
        }
        for (String mode : List.of(WALKING, CLIMBING)) {
            table.transition(mode, new LevitationTransition());
        }
        for (String mode : List.of(WALKING, FALLING)) {
            table.transition(mode, new EnterClimbableTransition());
        }
        return table;
    }

    private MovementModes() {}
}
