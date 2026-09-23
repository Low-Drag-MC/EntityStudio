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
 * <p>⚠️⚠️⚠️ <b>Epic's second branch used to be missing from here.</b> It was folded into a leash
 * angle — "face the camera" was {@code bodyLookLeash == 0} — on the argument that keeping both
 * would be two mechanisms deciding one angle. The fold was the mistake: it put a decision that
 * Unreal makes on the <i>producer</i>, where the camera and the keys are, inside the <i>solver</i>,
 * where neither belongs, and it made "turn like this instead" inexpressible because a number has no
 * seam to extend. The branch is back, {@link SharedSettings#orientToMovement} is the flag, and the
 * leash is gone — see that field for what went with it.
 *
 * <p>So this class is Epic's block entire, plus the memory it has and a pure function cannot:
 * <b>do not spring back when the stick is released mid-turn</b>.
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
     * @param settings the authored policy — {@code CharacterMovementSettings.turnBody} and
     *                 {@code CharacterMovementSettings.maintainLastOrientation}
     */
    public void apply(MoveIntentBuilder out, SharedSettings settings) {
        if (out.orientationDecided()) {
            return;   // a producer had a specific opinion; the prefab's policy is the default, not a veto
        }
        var character = settings.characterMovement();
        if (character == null || !character.turnBody) {
            out.orientToNothing();
            return;
        }
        if (out.forward() != 0f || out.strafe() != 0f) {
            // ⭐ Epic's two branches: the direction of travel, or the control rotation — which is
            // "commonly a player's camera rotation" in FCharacterDefaultInputs' own words.
            //
            // ⚠️ With no controller there is nothing to face, so this falls back to the push rather
            // than asking for a yaw of zero. That is what lets one prefab be a player's body and a
            // mob's: the mob has no look direction, so it walks where it walks whatever the flag
            // says. Unreal never has to write this because everything it steers has a controller.
            boolean looking = (out.flags() & MoveFlags.LOOK) != 0;
            lastAffirmative = character.orientToMovement || !looking ? pushYaw(out) : out.yaw();
            hasLastAffirmative = true;
            out.orientTo(lastAffirmative);
        } else if (character.maintainLastOrientation && hasLastAffirmative) {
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
