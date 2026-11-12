package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * Turns "what was asked for" into "which way the body should face" — <b>a producer's code</b>.
 *
 * <p>This is {@code AMoverExamplesCharacter::ProduceInput}'s orientation block
 * ({@code MoverExamplesCharacter.cpp:221-246}), line for line:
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
 * <p>⚠️⚠️⚠️ <b>It used to run inside the mover</b>, on whatever every producer had gathered, and read
 * its two flags off the shared settings. Both halves were ours. In Unreal the flags are fields on the
 * example <i>character</i> ({@code MoverExamplesCharacter.h:95, 102}) — the thing producing input —
 * and nothing in the Mover plugin reads them; the mover only ever sees the answer, the
 * {@code OrientationIntent}. So this is now called by {@code PlayerInputComponent}, which owns the
 * two flags and the memory, and a mover pushed by anything else faces wherever that thing says.
 *
 * <p>⚠️ The control rotation's pitch goes into the intent, as it does there: facing the camera means
 * facing <i>all</i> of it. Whether a body may then leave the vertical is the settings' call
 * ({@code CharacterMovementSettings.shouldRemainVertical}), applied by the solver — which is how
 * Unreal splits it too ({@code WalkingMode.cpp:74}).
 *
 * <p><b>Its answer is recorded, which is what lets it remember anything.</b> A replay replays saved
 * {@link MoveIntent}s and never re-runs this, so the memory below cannot desynchronise the two ends.
 */
public final class OrientationPolicy {

    /**
     * Unreal's {@code RotationMagMin}: a push shorter than this is not "affirmative". Squared.
     */
    private static final float AFFIRMATIVE_SQUARED = 1e-3f * 1e-3f;

    /**
     * The last direction that was actually asked for — {@code LastAffirmativeOrientationIntent}.
     * Zero until there has been one, which is exactly what maintaining it then asks for.
     *
     * <p>Not restored by a rollback, and that is correct: it belongs to the thing producing input,
     * which lives in the present. A replay is re-running the past through the solver, and the past
     * already has its orientation written into the request being replayed.
     */
    private final Vector3f lastAffirmative = new Vector3f();

    private final Vector3f scratch = new Vector3f();

    /**
     * Writes the orientation into {@code out}, given what has been gathered into it so far.
     *
     * <p>Does nothing when something already {@linkplain MoveIntentBuilder#orientationDecided()
     * decided} — a script that turned the body to watch something, or deliberately held it still,
     * is the more specific opinion.
     *
     * @param orientToMovement Unreal's {@code bOrientRotationToMovement}: face the push, or the
     *                         control rotation
     * @param maintainLast     Unreal's {@code bMaintainLastInputOrientation}: keep turning toward the
     *                         last direction after the push stops
     */
    public void apply(MoveIntentBuilder out, boolean orientToMovement, boolean maintainLast) {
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
            // ⚠️ With no controller there is no camera to face, so this faces the push whatever the
            // flag says. That is what lets one prefab be a player's body and a mob's. Unreal never
            // has to write it: its ControlRotation is a zero rotator without a controller, and its
            // example character always has one.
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

    /** Forgets the last direction — a driver let go, or the body was placed somewhere new. */
    public void forget() {
        lastAffirmative.zero();
    }
}
