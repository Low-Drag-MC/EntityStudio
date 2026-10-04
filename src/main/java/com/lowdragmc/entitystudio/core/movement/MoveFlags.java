package com.lowdragmc.entitystudio.core.movement;

/**
 * The character block's buttons, as they are stored and sent — "jump is held", "sprint is wanted".
 *
 * <p><b>An encoding, not the author's vocabulary.</b> A bit field so the whole character request stays
 * comparable, copyable and one {@code varInt} on the wire; what an author picks from is
 * {@link CharacterIntentBlock}'s {@linkplain MoveInputField fields} (Jump, Crouch, Sprint, …), which are
 * written into these bits. Unreal's {@code FCharacterDefaultInputs} carries its buttons as separate
 * {@code bool}s and serialises them a bit each; this is the same thing packed by hand.
 *
 * <p>⚠️ <b>There used to be sixteen spare bits here that a third party claimed by name</b>
 * ({@code register("mymod:dash")}), and a {@code Set Custom Flag} node that typed the name in. It gave a
 * button nobody anticipated a way onto the wire and no way into the author's hands — the name had to be
 * guessed, a wrong one did nothing, and only Java could read it. A feature with its own buttons now declares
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
     * Lying down — slower than a crouch. A stance anything with legs can be in, so it is the character
     * block's rather than one prefab's; see {@code CharacterMoveBlock.prone}.
     */
    public static final int PRONE = 1 << 4;

    /**
     * "Something is actually looking somewhere" — {@code MoveInput.controlYaw} is a controller's
     * direction rather than a stand-in for the body's own.
     *
     * <p><b>A flag rather than a null, because the field has no empty value.</b> The control
     * rotation falls back to the body's facing when nothing is steering, deliberately — an aim
     * offset computed as {@code controlYaw − bodyYaw} then comes out at zero, which is the truth for
     * an unsteered mover. But "face the camera" has to tell the two cases apart: on a body whose
     * camera is its own facing it would forbid it from turning at all — which is why
     * {@code OrientationPolicy} faces the direction of travel when this flag is clear, and why
     * {@code LeashedTurnGenerator} does not leash. Every angle is a legal angle, so the only way to
     * say "there isn't one" is a bit beside it.
     *
     * <p>(The orientation intent needs no such bit: it is a direction, and Unreal's zero vector is
     * its "none". It had one here while it was a yaw.)
     *
     * <p>In the input rather than read off the component so that a replay reaches the same answer:
     * whether somebody was steering is a fact about the tick being replayed, not about now.
     *
     * <p>Not a field an author sets as such: {@code Control Rotation} raises it.
     */
    public static final int LOOK = 1 << 5;

    /**
     * <b>Flip flight on or off</b> — an edge, not a level.
     *
     * <p>The one request here that asks for a <i>change</i> rather than stating what is held, and it
     * is a request because the decision is the author's: a prefab that binds nothing to it has no
     * flight toggle at all, which is what makes a dragon's mover silent about creative flight
     * without saying so anywhere (doc 28 §4).
     *
     * <p>Vanilla's double tap on jump is switched off for a driven player ({@code LocalPlayerMixin}),
     * so this is the only way the flag moves; {@code CharacterMoveBlock.flying} is what it moves, and
     * that is state, replicated and rolled back. Whether flight is <i>allowed</i> is still vanilla's
     * ({@code MoveEnv.mayFly}).
     */
    public static final int TOGGLE_FLY = 1 << 6;

    /**
     * <b>The push comes from keys a person taps</b> — so letting go and pressing again within seven ticks is the
     * double tap vanilla sprints on ({@code LocalPlayer.aiStep}, {@code CharacterMoveBlock.observeSprint}).
     *
     * <p>A producer that steers — an AI following a path, a script — stops and starts again as a matter of course,
     * and on a body whose mover follows vanilla's rule that read as a double tap: an NPC that paused at a door and
     * walked on did so at a sprint (doc 50 §4.10 ⑤). Vanilla only ever applies the rule to the local player's
     * keyboard, never to a mob; so does this. {@code PlayerInputComponent} raises it; nothing an author sets.
     *
     * <p>In the input, like {@link #LOOK}, so that a replay reaches the same answer.
     */
    public static final int TAPPED = 1 << 7;

    /** Every bit that means something — what a request arriving from outside is masked to. */
    public static final int ALL = JUMP | SNEAK | SPRINT | DESCEND | PRONE | LOOK | TOGGLE_FLY | TAPPED;

    private MoveFlags() {
    }

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }

    public static int with(int flags, int flag, boolean on) {
        return on ? flags | flag : flags & ~flag;
    }
}
