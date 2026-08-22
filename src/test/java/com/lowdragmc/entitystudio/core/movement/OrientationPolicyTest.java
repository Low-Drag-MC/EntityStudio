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

    private static MoveSettings settings(RotationMode mode, boolean maintain) {
        MoveSettings settings = new MoveSettings();
        settings.rotationMode = mode;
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

    /** {@link RotationMode#NONE}: something else owns the facing, so nothing is asked for. */
    @Test
    void noneNeverAsksForAFacing() {
        MoveIntentBuilder out = asking(30f, 1f, 0f);
        new OrientationPolicy().apply(out, settings(RotationMode.NONE, true));
        assertFalse(MoveFlags.has(out.flags(), MoveFlags.ORIENT));
    }

    /**
     * {@link RotationMode#TO_MOVEMENT} points the body along the push, in world terms.
     *
     * <p>The expectations come from Minecraft's convention rather than from reading the
     * implementation back: yaw 0 looks down +Z and yaw grows clockwise, so pushing "left" while
     * facing +Z means facing +X, which is −90°.
     */
    @Test
    void toMovementFacesThePush() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, true);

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
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, true);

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
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, false);

        policy.apply(asking(0f, -1f, 0f), settings);
        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, settings);
        assertFalse(MoveFlags.has(released.flags(), MoveFlags.ORIENT));
    }

    /**
     * {@link RotationMode#TO_CONTROL} turns the body every tick, pressed or not.
     *
     * <p>Deliberately unlike the {@code MoverExamplesCharacter} snippet this class transcribes,
     * which gates both modes on having input. The engine behaviour that matters is
     * {@code UCharacterMovementComponent::PhysicsRotation}, where {@code bUseControllerDesiredRotation}
     * has no such gate and only {@code bOrientRotationToMovement} bails out on zero acceleration —
     * a strafing shooter whose body sprang back when the stick centred would be unusable.
     */
    @Test
    void toControlFacesTheCameraWhetherOrNotAnythingIsPressed() {
        OrientationPolicy policy = new OrientationPolicy();
        MoveSettings settings = settings(RotationMode.TO_CONTROL, true);

        MoveIntentBuilder standing = new MoveIntentBuilder();
        standing.reset(0f, 0f);
        standing.look(75f, 0f);
        policy.apply(standing, settings);
        assertTrue(MoveFlags.has(standing.flags(), MoveFlags.ORIENT));
        assertEquals(75f, orientation(standing), 1e-3f);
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
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, true);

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
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, true);

        policy.apply(asking(0f, -1f, 0f), settings);
        policy.forget();

        MoveIntentBuilder released = asking(0f, 0f, 0f);
        policy.apply(released, settings);
        assertFalse(MoveFlags.has(released.flags(), MoveFlags.ORIENT));
    }

    /** {@link MoveIntentBuilder#build} is the only place the orientation can be read back. */
    private static float orientation(MoveIntentBuilder out) {
        return out.build(0).orientationYaw();
    }
}
