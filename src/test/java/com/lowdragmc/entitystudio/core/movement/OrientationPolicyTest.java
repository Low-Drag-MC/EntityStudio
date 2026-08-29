package com.lowdragmc.entitystudio.core.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which way a body decides to face, and the one memory that decision is allowed to have.
 *
 * <p>Pure arithmetic over a builder, so it is provable without a world — which matters here more
 * than usual, because every fault in this file presents as an <b>animation</b> problem. A body that
 * stops turning half way round, or that springs back to face the camera the moment a key comes up,
 * looks exactly like a blend tree with a bad transition, and that is where the day gets spent.
 */
class OrientationPolicyTest {

    private static MoveSettings settings(boolean turnBody, boolean maintain) {
        MoveSettings settings = new MoveSettings();
        settings.turnBody = turnBody;
        settings.maintainLastOrientation = maintain;
        return settings;
    }

    private static MoveIntentBuilder asking(float bodyYaw, float forward, float strafe) {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(bodyYaw, 0f);
        if (forward != 0f || strafe != 0f) {
            out.move(forward, strafe);
        }
        return out;
    }

    /** {@code turnBody = false}: something else owns the facing, so nothing is asked for. */
    @Test
    void aBodyThatDoesNotTurnNeverAsksForAFacing() {
        MoveIntentBuilder out = asking(30f, 1f, 0f);
        new OrientationPolicy().apply(out, settings(false, true));
        assertFalse(MoveFlags.has(out.flags(), MoveFlags.ORIENT));
    }

    /**
     * The policy points the body along the push, in world terms.
     *
     * <p>The expectations come from Minecraft's convention rather than from reading the
     * implementation back: yaw 0 looks down +Z and yaw grows clockwise, so pushing "left" while
     * facing +Z means facing +X, which is −90°.
     */
    @Test
    void toMovementFacesThePush() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(true, true);

        MoveIntentBuilder forward = asking(0f, 1f, 0f);
        policy.apply(forward, settings);
        assertTrue(MoveFlags.has(forward.flags(), MoveFlags.ORIENT));
        assertEquals(0f, orientation(forward), 1e-3f, "pushing forward keeps the facing");

        MoveIntentBuilder backward = asking(0f, -1f, 0f);
        policy.apply(backward, settings);
        assertEquals(180f, Math.abs(orientation(backward)), 1e-3f, "and backward is a half turn");

        MoveIntentBuilder left = asking(0f, 0f, 1f);
        policy.apply(left, settings);
        assertEquals(-90f, orientation(left), 1e-3f, "strafing left from +Z faces +X");
    }

    /**
     * <b>Releasing the stick mid-turn does not stop the turn.</b> Unreal's
     * {@code bMaintainLastInputOrientation}.
     *
     * <p>The whole feature is one branch and it is invisible in every test that holds a key down.
     * With it off, the request goes from "face 180°" to "no opinion" on the tick the key comes up
     * and the solver leaves the body wherever the turn had got to.
     */
    @Test
    void releasingTheStickKeepsTheLastDirectionAsked() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(true, true);

        MoveIntentBuilder pressed = asking(0f, -1f, 0f);
        policy.apply(pressed, settings);
        float wanted = orientation(pressed);

        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, settings);
        assertTrue(MoveFlags.has(released.flags(), MoveFlags.ORIENT),
                "letting go must not read as 'stop turning'");
        assertEquals(wanted, orientation(released), 1e-3f);
    }

    /** And with the setting off, letting go really does mean "no opinion". */
    @Test
    void withoutTheSettingReleasingTheStickDropsTheFacing() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(true, false);

        policy.apply(asking(0f, -1f, 0f), settings);
        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, settings);
        assertFalse(MoveFlags.has(released.flags(), MoveFlags.ORIENT));
    }

    /**
     * <b>Facing the camera is not this class's job any more.</b>
     *
     * <p>Unreal's {@code bUseControllerDesiredRotation} used to be a second branch in here, and it is
     * gone: it is {@link MoveSettings#bodyLookLeash} at zero, applied in the solver
     * ({@code MovementUtils.leashToLook}). Keeping both would be two mechanisms deciding one angle,
     * and the one that ran second would win silently.
     *
     * <p>What this asserts is the seam: however tight the leash, the policy still asks for the
     * <i>movement</i> direction, and the constraint is applied to that afterwards. A policy that
     * quietly started answering with the look direction would make the leash unobservable.
     */
    @Test
    void thePolicyAsksForTheMovementDirectionHoweverTightTheLeash() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(true, true);
        settings.bodyLookLeash = 0f;

        MoveIntentBuilder strafing = new MoveIntentBuilder();
        strafing.reset(0f, 0f);
        strafing.look(75f, 0f);
        strafing.move(0f, 1f);   // pushing left, while looking somewhere else entirely
        policy.apply(strafing, settings);

        assertTrue(MoveFlags.has(strafing.flags(), MoveFlags.ORIENT));
        assertEquals(-15f, orientation(strafing), 1e-3f,
                "left of a look direction of 75 is 75 - 90; the leash is applied later, not here");
    }

    /**
     * A producer that decided the facing itself keeps it — the policy is a default, not a veto.
     *
     * <p>Both ways round, because "deliberately do not turn" and "turn to face this" are different
     * decisions and a two-state flag can only express one of them. An AI holding its aim on a target
     * while it strafes is the first; a turret is the second.
     */
    @Test
    void aProducersOwnDecisionSurvivesThePolicy() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(true, true);

        MoveIntentBuilder aimed = asking(0f, 1f, 0f);
        aimed.orientTo(123f);
        policy.apply(aimed, settings);
        assertEquals(123f, orientation(aimed), 1e-3f, "the producer's target, not the push");

        MoveIntentBuilder frozen = asking(0f, 1f, 0f);
        frozen.orientToNothing();
        policy.apply(frozen, settings);
        assertFalse(MoveFlags.has(frozen.flags(), MoveFlags.ORIENT),
                "'do not turn' must not be mistaken for 'no opinion'");
    }

    /** Forgetting is what a driver letting go looks like: the memory must not outlive them. */
    @Test
    void forgettingDropsTheHeldDirection() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(true, true);

        policy.apply(asking(0f, -1f, 0f), settings);
        policy.forget();

        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, settings);
        assertFalse(MoveFlags.has(released.flags(), MoveFlags.ORIENT));
    }

    /** {@link MoveIntentBuilder#build} is the only place the orientation can be read back. */
    private static float orientation(MoveIntentBuilder out) {
        return CharacterIntentBlock.of(out.build(0)).orientationYaw;
    }
}
