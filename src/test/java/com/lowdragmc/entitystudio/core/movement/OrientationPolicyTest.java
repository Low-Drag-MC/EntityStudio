package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Which way a producer asks the body to face, and the one memory that decision is allowed to have —
 * {@code AMoverExamplesCharacter::ProduceInput}'s orientation block.
 *
 * <p>Pure arithmetic over a builder, so it is provable without a world — which matters more than usual, because every
 * fault here presents as an animation problem. A body that stops turning half way round, or springs back to face the
 * camera the moment a key comes up, looks exactly like a blend tree with a bad transition, and that is where the day
 * gets spent.
 */
class OrientationPolicyTest {

    private static final boolean TO_MOVEMENT = true;
    private static final boolean TO_CAMERA = false;
    private static final boolean MAINTAIN = true;

    private static MoveIntentBuilder asking(float bodyYaw, float forward, float strafe) {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(bodyYaw, 0f);
        if (forward != 0f || strafe != 0f) {
            out.move(forward, strafe);
        }
        return out;
    }

    /**
     * The policy points the body along the push, in world terms, as a unit direction — the
     * shape of Unreal's {@code OrientationIntent}.
     *
     * <p>The expectations come from Minecraft's convention rather than from reading the
     * implementation back: yaw 0 looks down +Z and yaw grows clockwise, so pushing "left" while
     * facing +Z means facing +X, which is −90°.
     */
    @Test
    void toMovementFacesThePush() {
        OrientationPolicy policy = new OrientationPolicy();

        MoveIntentBuilder forward = asking(0f, 1f, 0f);
        policy.apply(forward, TO_MOVEMENT, MAINTAIN);
        assertDirection(0f, 0f, 1f, intent(forward), "pushing forward faces +Z");

        MoveIntentBuilder backward = asking(0f, -1f, 0f);
        policy.apply(backward, TO_MOVEMENT, MAINTAIN);
        assertDirection(0f, 0f, -1f, intent(backward), "and backward is a half turn");

        MoveIntentBuilder left = asking(0f, 0f, 1f);
        policy.apply(left, TO_MOVEMENT, MAINTAIN);
        assertDirection(1f, 0f, 0f, intent(left), "strafing left from +Z faces +X");
    }

    /**
     * A velocity input is faced like a push — Unreal's policy reads {@code GetMoveInput()} without
     * asking which kind it is. Read the stick instead and a path follower asking for a velocity
     * would never turn to face where it goes.
     */
    @Test
    void toMovementFacesAVelocityInputToo() {
        MoveIntentBuilder going = asking(0f, 0f, 0f);
        going.moveVelocity(-3f, 0f, 0f); // west
        new OrientationPolicy().apply(going, TO_MOVEMENT, MAINTAIN);
        assertDirection(-1f, 0f, 0f, intent(going), "faces the way the velocity goes");
    }

    /** Half a stick is still a whole direction: the intent is where to face, not how hard. */
    @Test
    void theDirectionIsUnitLengthWhateverThePush() {
        MoveIntentBuilder half = asking(0f, 0.3f, 0f);
        new OrientationPolicy().apply(half, TO_MOVEMENT, MAINTAIN);
        assertEquals(1f, intent(half).length(), 1e-6f);
    }

    /**
     * Releasing the stick mid-turn does not stop the turn. Unreal's {@code bMaintainLastInputOrientation}.
     *
     * <p>The whole feature is one branch, invisible in every test that holds a key down. With it off, the request goes
     * from "face behind you" to "no intent" on the tick the key comes up and the solver leaves the body wherever the
     * turn had got to.
     */
    @Test
    void releasingTheStickKeepsTheLastDirectionAsked() {
        OrientationPolicy policy = new OrientationPolicy();

        MoveIntentBuilder pressed = asking(0f, -1f, 0f);
        policy.apply(pressed, TO_MOVEMENT, MAINTAIN);
        Vector3f wanted = intent(pressed);

        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, TO_MOVEMENT, MAINTAIN);
        assertTrue(intent(released).lengthSquared() > 0.5f, "letting go must not read as 'no intent'");
        assertDirection(wanted.x, wanted.y, wanted.z, intent(released), "the same direction");
    }

    /**
     * On a deck that turns after the key came up, the direction kept turns with it, so the body turns with the deck it
     * stands on. Kept in the world, it turned the body back to its old heading against the deck: a boat turned a
     * quarter round under a rider who had let go of the keys left the rider facing where the boat used to point.
     */
    @Test
    void theDirectionKeptTurnsWithTheDeck() {
        OrientationPolicy policy = new OrientationPolicy();
        int boat = 2;
        long key = 7L;

        MoveIntentBuilder pressed = asking(0f, 1f, 0f);
        policy.apply(pressed, TO_MOVEMENT, MAINTAIN, boat, key, BaseRef.NO_PART, 0f);
        assertDirection(0f, 0f, 1f, intent(pressed), "pushed forward on the deck");

        MoveIntentBuilder turned = asking(0f, 0f, 0f);
        policy.apply(turned, TO_MOVEMENT, MAINTAIN, boat, key, BaseRef.NO_PART, 90f);
        assertDirection(-1f, 0f, 0f, intent(turned), "the deck turned to face west, and the heading with it");

        MoveIntentBuilder another = asking(0f, 0f, 0f);
        policy.apply(another, TO_MOVEMENT, MAINTAIN, boat, key + 1, BaseRef.NO_PART, 180f);
        assertDirection(-1f, 0f, 0f, intent(another), "another deck's turn is not this one's");

        MoveIntentBuilder ashore = asking(0f, 0f, 0f);
        policy.apply(ashore, TO_MOVEMENT, MAINTAIN);
        assertDirection(-1f, 0f, 0f, intent(ashore), "and off any deck it is kept where it was left");
    }

    /** And with the flag off — Unreal's default — letting go really does mean "no intent". */
    @Test
    void withoutTheFlagReleasingTheStickDropsTheFacing() {
        OrientationPolicy policy = new OrientationPolicy();

        policy.apply(asking(0f, -1f, 0f), TO_MOVEMENT, false);
        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, TO_MOVEMENT, false);
        assertEquals(0f, intent(released).lengthSquared());
    }

    /**
     * The flag chooses between facing the travel and facing the camera — Unreal's two branches, from the one method
     * {@code AMoverExamplesCharacter::ProduceInput} puts them in.
     *
     * <p>Both halves in one test on purpose: the failure worth catching is not "one branch is wrong" but "the flag
     * does nothing", and only a pair of opposite answers from the same input can see that.
     */
    @Test
    void theFlagChoosesBetweenFacingTheTravelAndFacingTheCamera() {
        MoveIntentBuilder going = new MoveIntentBuilder();
        going.reset(0f, 0f);
        going.look(75f, 0f);
        going.move(0f, 1f); // pushing left, while looking somewhere else entirely
        new OrientationPolicy().apply(going, TO_MOVEMENT, MAINTAIN);
        assertEquals(
                -15f,
                yawOf(intent(going)),
                1e-3f,
                "left of a look direction of 75 is 75 - 90: the direction of travel");

        MoveIntentBuilder looking = new MoveIntentBuilder();
        looking.reset(0f, 0f);
        looking.look(75f, 0f);
        looking.move(0f, 1f);
        new OrientationPolicy().apply(looking, TO_CAMERA, MAINTAIN);
        assertEquals(
                75f, yawOf(intent(looking)), 1e-3f, "the control rotation itself, however the body is being pushed");
    }

    /**
     * Facing the camera means all of it — the control rotation's pitch goes into the intent,
     * as {@code ControlRotation.Vector()} does there. Levelling it is the settings' call
     * ({@code shouldRemainVertical}), made by the solver, not here.
     */
    @Test
    void facingTheCameraCarriesItsPitch() {
        MoveIntentBuilder looking = new MoveIntentBuilder();
        looking.reset(0f, 0f);
        looking.look(0f, -30f); // looking up
        looking.move(1f, 0f);
        new OrientationPolicy().apply(looking, TO_CAMERA, MAINTAIN);
        assertEquals(-30f, Orientation.pitchOf(intent(looking).y), 1e-3f);
    }

    /**
     * With nothing looking, "face the camera" falls back to the travel.
     *
     * <p>The reason one prefab works both ways: a mob has no camera, so a flag that made it ask to
     * face a camera it does not have would pin every spawned copy to its spawn angle. Unreal never
     * writes this because everything it steers has a controller.
     */
    @Test
    void facingTheCameraFallsBackToTheTravelWhenNobodyIsLooking() {
        MoveIntentBuilder mob = new MoveIntentBuilder();
        mob.reset(0f, 0f); // no look() call: MoveFlags.LOOK stays clear
        mob.move(0f, 1f);
        new OrientationPolicy().apply(mob, TO_CAMERA, MAINTAIN);
        assertEquals(-90f, yawOf(intent(mob)), 1e-3f, "it faces where it walks");
    }

    /**
     * A script that decided the facing itself keeps it — the policy fills in, it does not veto.
     *
     * <p>Both ways round, because "deliberately do not turn" and "turn to face this" are different
     * decisions, and the first is a zero in the request that must not be read as "nobody decided".
     */
    @Test
    void aScriptsOwnDecisionSurvivesThePolicy() {
        OrientationPolicy policy = new OrientationPolicy();

        MoveIntentBuilder aimed = asking(0f, 1f, 0f);
        aimed.orientToYaw(123f);
        policy.apply(aimed, TO_MOVEMENT, MAINTAIN);
        assertEquals(123f, yawOf(intent(aimed)), 1e-3f, "the script's target, not the push");

        MoveIntentBuilder frozen = asking(0f, 1f, 0f);
        frozen.orientToNothing();
        policy.apply(frozen, TO_MOVEMENT, MAINTAIN);
        assertEquals(0f, intent(frozen).lengthSquared(), "'do not turn' must not be mistaken for 'no opinion'");
    }

    /** Forgetting is what a driver letting go looks like: the memory must not outlive them. */
    @Test
    void forgettingDropsTheHeldDirection() {
        OrientationPolicy policy = new OrientationPolicy();

        policy.apply(asking(0f, -1f, 0f), TO_MOVEMENT, MAINTAIN);
        policy.forget();

        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, TO_MOVEMENT, MAINTAIN);
        assertEquals(0f, intent(released).lengthSquared());
    }

    /**
     * The direction that goes on the wire has to survive the server's sanitising bit for bit, or the two ends face a
     * ulp apart and the server corrects a client that did nothing wrong. The client sanitises when it builds, the
     * server again on receipt.
     */
    @Test
    void whatTheClientBuildsIsWhatTheServerKeeps() {
        for (float yaw = -180f; yaw < 180f; yaw += 7.3f) {
            MoveIntentBuilder out = asking(0f, 0f, 0f);
            out.look(yaw, 17f);
            out.move(0.4f, -0.7f);
            new OrientationPolicy().apply(out, TO_CAMERA, MAINTAIN);
            Vector3f built = intent(out);
            Vector3f received = new Vector3f(built);
            CharacterIntentBlock.sanitiseDirection(received);
            assertEquals(Float.floatToRawIntBits(built.x), Float.floatToRawIntBits(received.x));
            assertEquals(Float.floatToRawIntBits(built.y), Float.floatToRawIntBits(received.y));
            assertEquals(Float.floatToRawIntBits(built.z), Float.floatToRawIntBits(received.z));
        }
    }

    /** The orientation the built request carries ({@link MoveIntentBuilder#build}). */
    private static Vector3f intent(MoveIntentBuilder out) {
        return new Vector3f(CharacterIntentBlock.of(out.build(0)).orientationIntent);
    }

    private static float yawOf(Vector3f direction) {
        assertFalse(direction.lengthSquared() < 0.5f, "there is a direction to take a yaw of");
        return Orientation.yawOf(direction.x, direction.z);
    }

    private static void assertDirection(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, 1e-5f, what + " (x), got " + actual);
        assertEquals(y, actual.y, 1e-5f, what + " (y), got " + actual);
        assertEquals(z, actual.z, 1e-5f, what + " (z), got " + actual);
    }
}
