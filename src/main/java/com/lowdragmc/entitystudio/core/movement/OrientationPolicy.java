package com.lowdragmc.entitystudio.core.movement;

/**
 * Turns "what was asked for" into "which way the body should face", once per gather.
 *
 * <p>This is {@code AMoverExamplesCharacter::ProduceInput}'s orientation block, and it is a
 * transcription rather than an interpretation:
 *
 * <pre>{@code
 * CharacterInputs.OrientationIntent = FVector::ZeroVector;
 * if (bHasAffirmativeMoveInput) {
 *     if (bOrientRotationToMovement) OrientationIntent = GetMoveInput().GetSafeNormal();
 *     else                           OrientationIntent = ControlRotation.Vector().GetSafeNormal();
 *     LastAffirmativeMoveInput = OrientationIntent;
 * } else if (bMaintainLastInputOrientation) {
 *     OrientationIntent = LastAffirmativeMoveInput;
 * }
 * }</pre>
 *
 * <p><b>Runs on the input side, and its answer is recorded.</b> That is what lets it remember
 * something: a replay replays saved {@link MoveIntent}s and never re-runs this, so the memory below
 * cannot desynchronise the two ends. Putting the same rule inside the solver would make replay
 * depend on state the snapshot does not carry, and the symptom — a body corrected a few degrees
 * every time anything else caused a rollback — points at the network rather than at here.
 *
 * <p><b>{@code TO_CONTROL} is not gated on having input</b>, unlike the Epic snippet above. That
 * snippet is one example character; the engine behaviour it corresponds to is
 * {@code UCharacterMovementComponent::PhysicsRotation}, where {@code bUseControllerDesiredRotation}
 * turns the body every tick and only {@code bOrientRotationToMovement} bails out on
 * {@code Acceleration.SizeSquared() < KINDA_SMALL_NUMBER}. A strafing shooter whose body sprang back
 * the moment the stick centred would be unusable, which is the whole reason that asymmetry exists.
 */
public final class OrientationPolicy {

    /**
     * The last direction that was actually asked for, in degrees.
     *
     * <p>Not restored by a rollback, and that is correct: it belongs to the thing producing input,
     * which lives in the present. A replay is re-running the past through the solver, and the past
     * already has its orientation written into the request being replayed.
     */
    private float lastAffirmative;
    private boolean hasLastAffirmative;

    /**
     * Writes the orientation into {@code out}, given what the producers put there.
     *
     * @param settings the authored policy — {@link MoveSettings#rotationMode} and
     *                 {@link MoveSettings#maintainLastOrientation}
     */
    public void apply(MoveIntentBuilder out, MoveSettings settings) {
        if (out.orientationDecided()) {
            return;   // a producer had a specific opinion; the prefab's policy is the default, not a veto
        }
        if (settings.rotationMode == RotationMode.NONE) {
            out.orientToNothing();
            return;
        }
        boolean affirmative = out.forward() != 0f || out.strafe() != 0f;
        if (settings.rotationMode == RotationMode.TO_CONTROL) {
            lastAffirmative = out.yaw();
            hasLastAffirmative = true;
            out.orientTo(out.yaw());
            return;
        }
        // TO_MOVEMENT
        if (affirmative) {
            lastAffirmative = pushYaw(out);
            hasLastAffirmative = true;
            out.orientTo(lastAffirmative);
        } else if (settings.maintainLastOrientation && hasLastAffirmative) {
            // the release case: without this a body that was turning when the key came up stops
            // half way round, which reads as an animation fault and is an input one
            out.orientTo(lastAffirmative);
        } else {
            out.orientToNothing();
        }
    }

    /** Forgets the last direction — a driver let go, or the body was placed somewhere new. */
    public void forget() {
        hasLastAffirmative = false;
        lastAffirmative = 0f;
    }

    /**
     * The world yaw the analogue push points along.
     *
     * <p>The same relation {@code MoveIntent.worldPush} builds and {@code MovementUtils.desiredYaw}
     * inverts: Minecraft's yaw 0 looks down +Z, so a direction {@code (x, z)} is
     * {@code atan2(-x, z)}. {@link StrictMath} for the same reason those two use it.
     */
    private static float pushYaw(MoveIntentBuilder out) {
        float radians = out.yaw() * ((float) StrictMath.PI / 180f);
        float sin = (float) StrictMath.sin(radians);
        float cos = (float) StrictMath.cos(radians);
        float x = out.strafe() * cos - out.forward() * sin;
        float z = out.forward() * cos + out.strafe() * sin;
        return (float) StrictMath.toDegrees(StrictMath.atan2(-x, z));
    }
}
