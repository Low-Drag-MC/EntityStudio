package com.lowdragmc.entitystudio.core.movement;

/**
 * Turns "what was asked for" into "which way the body should face", once per gather.
 *
 * <p>This is {@code AMoverExamplesCharacter::ProduceInput}'s orientation block:
 *
 * <pre>{@code
 * CharacterInputs.OrientationIntent = FVector::ZeroVector;
 * if (bHasAffirmativeMoveInput) {
 *     OrientationIntent = GetMoveInput().GetSafeNormal();
 *     LastAffirmativeMoveInput = OrientationIntent;
 * } else if (bMaintainLastInputOrientation) {
 *     OrientationIntent = LastAffirmativeMoveInput;
 * }
 * }</pre>
 *
 * <p><b>What is left of it after the leash arrived.</b> Epic's snippet has a second branch — face
 * the control rotation instead, when {@code bOrientRotationToMovement} is off — and that branch is
 * gone from here, because it is not a separate behaviour: it is
 * {@link MoveSettings#bodyLookLeash} at zero. Keeping both would be two mechanisms deciding one
 * angle, and the one that ran second would win silently.
 *
 * <p>So the whole of this class is now the memory Epic's has and a pure function cannot: <b>do not
 * spring back when the stick is released mid-turn</b>.
 *
 * <p><b>Runs on the input side, and its answer is recorded.</b> That is what lets it remember
 * anything: a replay replays saved {@link MoveIntent}s and never re-runs this, so the memory below
 * cannot desynchronise the two ends. Putting the same rule inside the solver would make replay
 * depend on state the snapshot does not carry, and the symptom — a body corrected a few degrees
 * every time anything else caused a rollback — points at the network rather than at here.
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
     * @param settings the authored policy — {@link MoveSettings#turnBody} and
     *                 {@link MoveSettings#maintainLastOrientation}
     */
    public void apply(MoveIntentBuilder out, MoveSettings settings) {
        if (out.orientationDecided()) {
            return;   // a producer had a specific opinion; the prefab's policy is the default, not a veto
        }
        if (!settings.turnBody) {
            out.orientToNothing();
            return;
        }
        if (out.forward() != 0f || out.strafe() != 0f) {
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
     * <p>The same relation {@code MoveIntent.worldPush} builds and {@link Orientation#yawOf}
     * inverts: Minecraft's yaw 0 looks down +Z, so a direction {@code (x, z)} is
     * {@code atan2(-x, z)}. {@link StrictMath} for the same reason those two use it.
     */
    private static float pushYaw(MoveIntentBuilder out) {
        float radians = out.yaw() * ((float) StrictMath.PI / 180f);
        float sin = (float) StrictMath.sin(radians);
        float cos = (float) StrictMath.cos(radians);
        float x = out.strafe() * cos - out.forward() * sin;
        float z = out.forward() * cos + out.strafe() * sin;
        return Orientation.yawOf(x, z);
    }
}
