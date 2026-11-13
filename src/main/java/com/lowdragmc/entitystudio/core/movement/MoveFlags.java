package com.lowdragmc.entitystudio.core.movement;

/**
 * The character block's buttons, as they are stored and sent — "jump is held", "sprint is wanted".
 *
 * <p>An encoding, not the author's vocabulary: a bit field so the whole character request stays comparable, copyable
 * and one {@code varInt} on the wire. An author picks from {@link CharacterIntentBlock}'s
 * {@linkplain MoveInputField fields} (Jump, Crouch, Sprint, …), which are written into these bits. Unreal's
 * {@code FCharacterDefaultInputs} carries its buttons as separate {@code bool}s serialised a bit each; this is the
 * same thing packed by hand.
 *
 * <p>No spare bits for third parties. There were sixteen, claimed by name ({@code register("mymod:dash")}) and set by
 * a {@code Set Custom Flag} node: a button nobody anticipated got onto the wire but not into the author's hands — the
 * name had to be guessed, a wrong one did nothing, only Java could read it. A feature with its own buttons declares
 * its own {@link MoveIntentBlock} with its own fields ({@link MoveInputField#button}), which is Unreal's
 * {@code FMoverExampleAbilityInputs}: listed, typed, documented, and not limited to booleans.
 */
public final class MoveFlags {

    public static final int NONE = 0;

    /** Held, not pressed: the solver decides when a held jump becomes a jump. */
    public static final int JUMP = 1;

    public static final int SNEAK = 1 << 1;
    public static final int SPRINT = 1 << 2;
    /** Swim/fly downward — the vertical counterpart of {@link #JUMP}. */
    public static final int DESCEND = 1 << 3;

    /**
     * Lying down, slower than a crouch. A stance anything with legs can be in, so the character block's rather than
     * one prefab's; see {@code CharacterMoveBlock.prone}.
     */
    public static final int PRONE = 1 << 4;

    /**
     * Something is actually looking somewhere: {@code MoveInput.controlYaw} is a controller's direction rather than a
     * stand-in for the body's own.
     *
     * <p>A flag because the field has no empty value: every angle is legal. The control rotation falls back to the
     * body's facing when nothing steers, deliberately, so an aim offset ({@code controlYaw − bodyYaw}) comes out at
     * zero for an unsteered mover. But "face the camera" must tell the cases apart — on a body whose camera is its own
     * facing it would never turn — so {@code OrientationPolicy} faces the direction of travel when this is clear, and
     * {@code LeashedTurnGenerator} does not leash. The orientation intent needs no such bit: it is a direction, and
     * zero is its "none", as in Unreal.
     *
     * <p>In the input rather than read off the component so a replay reaches the same answer: whether somebody was
     * steering is a fact about the tick being replayed, not about now. Raised by {@code Control Rotation}, not set by
     * an author as such.
     */
    public static final int LOOK = 1 << 5;

    /**
     * Flip flight on or off — an edge, not a level: the one request here asking for a change rather than stating what
     * is held. A request because the decision is the author's: a prefab that binds nothing to it has no flight toggle,
     * which is how a dragon's mover stays silent about creative flight (doc 28 §4).
     *
     * <p>Vanilla's double tap on jump is switched off for a driven player ({@code LocalPlayerMixin}), so this is the
     * only way {@code CharacterMoveBlock.flying} is switched on (landing or losing {@code mayFly} clears it), and that
     * is state, replicated and rolled back. Whether flight
     * is allowed is still vanilla's ({@code MoveEnv.mayFly}).
     */
    public static final int TOGGLE_FLY = 1 << 6;

    /**
     * The push comes from keys a person taps, so letting go and pressing again within seven ticks is the double tap
     * vanilla sprints on ({@code LocalPlayer.aiStep}, {@code CharacterMoveBlock.observeSprint}).
     *
     * <p>A producer that steers (an AI following a path, a script) stops and starts as a matter of course, which read
     * as a double tap: an NPC that paused at a door walked on at a sprint (doc 50 §4.10 ⑤). Vanilla applies the rule
     * only to the local player's keyboard, never to a mob; so does this. Raised by {@code PlayerInputComponent}, not
     * by an author. In the input, like {@link #LOOK}, so a replay reaches the same answer.
     */
    public static final int TAPPED = 1 << 7;

    /** Every bit that means something — what a request arriving from outside is masked to. */
    public static final int ALL = JUMP | SNEAK | SPRINT | DESCEND | PRONE | LOOK | TOGGLE_FLY | TAPPED;

    private MoveFlags() {}

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }

    public static int with(int flags, int flag, boolean on) {
        return on ? flags | flag : flags & ~flag;
    }
}
