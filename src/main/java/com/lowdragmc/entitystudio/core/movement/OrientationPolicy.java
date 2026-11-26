package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * Turns "what was asked for" into "which way the body should face": a producer's code. This is
 * {@code AMoverExamplesCharacter::ProduceInput}'s orientation block ({@code MoverExamplesCharacter.cpp:221-246}),
 * line for line:
 *
 * <pre>{@code
 * CharacterInputs.OrientationIntent = FVector::ZeroVector;
 * if (bHasAffirmativeMoveInput) {
 *     if (bOrientRotationToMovement) OrientationIntent = GetMoveInput().GetSafeNormal();
 *     else                           OrientationIntent = ControlRotation.Vector().GetSafeNormal();
 *     LastAffirmativeOrientationIntent = OrientationIntent;
 * } else if (bMaintainLastInputOrientation) {
 *     OrientationIntent = LastAffirmativeOrientationIntent;
 * }
 * }</pre>
 *
 * <p>Not the mover's. In Unreal the two flags are fields on the example character, the thing producing input, and
 * nothing in the Mover plugin reads them; the mover only sees the answer, the {@code OrientationIntent}. So
 * {@code PlayerInputComponent}, which owns the flags and the memory, calls this, and a mover pushed by anything else
 * faces wherever that thing says. (It once ran inside the mover on what every producer had gathered, reading the flags
 * off the shared settings; both halves were ours.)
 *
 * <p>The control rotation's pitch goes into the intent, as there: facing the camera means facing all of it. Whether a
 * body may then leave the vertical is the settings' call ({@code CharacterMovementSettings.shouldRemainVertical}),
 * applied by the solver, which is how Unreal splits it too.
 *
 * <p>Its answer is recorded, which is what lets it remember anything: a replay replays saved {@link MoveIntent}s and
 * never re-runs this, so the memory below cannot desynchronise the two ends.
 */
public final class OrientationPolicy {

    /** Unreal's {@code RotationMagMin}, squared: a push shorter than this is not "affirmative". */
    private static final float AFFIRMATIVE_SQUARED = 1e-3f * 1e-3f;

    /**
     * The last direction actually asked for — {@code LastAffirmativeOrientationIntent}. Zero until there has been one,
     * which is what maintaining it then asks for. Not restored by a rollback, correctly: it belongs to the producer,
     * which lives in the present, and a replayed request already has its orientation written in.
     */
    private final Vector3f lastAffirmative = new Vector3f();

    /**
     * The base {@link #lastAffirmative} turns with, as {@link BaseRef}'s three parts, and how far it was turned when
     * last seen; {@link BaseRef#NO_KIND} and NaN when the body was carried by none.
     */
    private int baseKind = BaseRef.NO_KIND;

    private long baseKey;
    private int basePart = BaseRef.NO_PART;
    private float baseYaw = Float.NaN;

    private final Vector3f scratch = new Vector3f();

    /**
     * Writes the orientation into {@code out}, given what has been gathered into it so far. Does nothing when
     * something already {@linkplain MoveIntentBuilder#orientationDecided() decided}: a script that turned the body to
     * watch something, or held it still, is the more specific opinion.
     *
     * @param orientToMovement Unreal's {@code bOrientRotationToMovement}: face the push, or the control rotation
     * @param maintainLast Unreal's {@code bMaintainLastInputOrientation}: keep turning toward the last direction after
     *     the push stops
     */
    public void apply(MoveIntentBuilder out, boolean orientToMovement, boolean maintainLast) {
        apply(out, orientToMovement, maintainLast, BaseRef.NO_KIND, 0L, BaseRef.NO_PART, Float.NaN);
    }

    /**
     * The same, for a body carried by the base named by {@code kind}/{@code key}/{@code part}, turned {@code yaw}
     * degrees about the body's up ({@link BaseRef#NO_KIND} or NaN: carried by none). The direction kept for
     * {@code maintainLast} turns with that base: a deck that turns after the key came up takes the body round with
     * it, where kept in the world it turned the body back to the heading it was pushed to, against the deck.
     *
     * @implNote Unreal's example keeps {@code LastAffirmativeOrientationIntent} in world space, and does that.
     */
    public void apply(
            MoveIntentBuilder out,
            boolean orientToMovement,
            boolean maintainLast,
            int kind,
            long key,
            int part,
            float yaw) {
        followBase(kind, key, part, yaw);
        if (out.orientationDecided()) {
            return;
        }
        CharacterIntentBlock asked = out.peekCharacter();
        // the move input, whichever kind — Unreal's reads GetMoveInput() without asking its type
        Vector3f push = asked == null
                ? scratch.zero()
                : asked.moveInputType == MoveInputType.VELOCITY
                        ? scratch.set(asked.velocity)
                        : asked.worldPush(scratch);
        if (push.lengthSquared() >= AFFIRMATIVE_SQUARED) {
            // With no controller there is no camera to face, so this faces the push whatever the flag says, which
            // lets one prefab be a player's body and a mob's. Unreal never has to: its ControlRotation is a zero
            // rotator without a controller, and its example character always has one.
            boolean looking = (out.flags() & MoveFlags.LOOK) != 0;
            if (!orientToMovement && looking) {
                Orientation.forward(out.yaw(), out.pitch(), push);
            }
            out.orientTo(push.x, push.y, push.z);
            lastAffirmative.set(asked.orientationIntent);
        } else if (maintainLast) {
            // the release case: without this a body that was turning when the key came up stops
            // half way round, which reads as an animation fault and is an input one
            out.orientTo(lastAffirmative.x, lastAffirmative.y, lastAffirmative.z);
        } else {
            out.orientToNothing();
        }
    }

    /** Turns the kept direction by what the same base turned since it was last seen. */
    private void followBase(int kind, long key, int part, float yaw) {
        boolean carried = kind != BaseRef.NO_KIND && !Float.isNaN(yaw);
        if (carried && kind == baseKind && key == baseKey && part == basePart) {
            MovementUtils.rotateYaw(lastAffirmative, yaw - baseYaw);
        }
        baseKind = carried ? kind : BaseRef.NO_KIND;
        baseKey = key;
        basePart = part;
        baseYaw = carried ? yaw : Float.NaN;
    }

    /** Forgets the last direction — a driver let go, or the body was placed somewhere new. */
    public void forget() {
        lastAffirmative.zero();
        baseKind = BaseRef.NO_KIND;
    }
}
