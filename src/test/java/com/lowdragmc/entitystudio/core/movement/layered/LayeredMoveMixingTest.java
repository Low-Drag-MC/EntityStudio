package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The two mixing rules that were wrong, each stated as the thing a player would have seen. Both were found by
 * auditing against Unreal's {@code UMovementMixer} rather than by any test, and survived for the same reason: the only
 * overriding move then was {@code MontageRootMotionMove}, which used {@code OVERRIDE_EXCEPT_VERTICAL_VELOCITY} and
 * produced no angular velocity, exactly the shape that hid both holes.
 *
 * <p>So these use a stub move rather than a real one: a test written against the moves that happened to exist would
 * have passed against the broken code.
 */
class LayeredMoveMixingTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private MoveMixMode generate(LayeredMoveGroup group) {
        input.dt = 0.05f;
        out.reset();
        return group.generate(state, input, env, settings, new MovementMixer(), out) ? out.mixMode : null;
    }

    private static LayeredMove pushing(float speed, MoveMixMode mix) {
        return LinearVelocityMove.push(new Vector3f(0f, 0f, speed), 10f, mix);
    }

    /**
     * An additive push is felt through a root-motion montage. Unreal's additive gate excludes only
     * {@code OverrideVelocity} and {@code OverrideAll} ({@code UMovementMixer::MixLayeredMove});
     * {@code OverrideAllExceptVerticalVelocity} is deliberately not in that list. Ours asked
     * {@code overridesVelocity()}, true for all three, so a character mid-attack on a montage with that mix mode
     * silently absorbed every knockback, wind volume and conveyor belt.
     */
    @Test
    void anAdditivePushIsFeltThroughRootMotion() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(pushing(4f, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY));
        group.add(pushing(3f, MoveMixMode.ADDITIVE_VELOCITY));

        generate(group);
        assertEquals(7f, out.velocity.z, 1e-5f, "the additive layer has to reach a body that a montage is carrying");
    }

    /** But a full override still swallows it, which is what "override" means. */
    @Test
    void aFullOverrideStillSwallowsAnAdditivePush() {
        for (MoveMixMode full : new MoveMixMode[] {MoveMixMode.OVERRIDE_VELOCITY, MoveMixMode.OVERRIDE_ALL}) {
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(pushing(4f, full));
            group.add(pushing(3f, MoveMixMode.ADDITIVE_VELOCITY));

            generate(group);
            assertEquals(4f, out.velocity.z, 1e-5f, full + " must not let the additive through");
        }
    }

    /**
     * Every override carries its angular velocity, not just {@code OVERRIDE_ALL}. Unreal documents
     * {@code EMoveMixMode::OverrideVelocity} as "Velocity (linear and angular) should override others" and assigns it
     * in all four mixing branches. Without it, a movement graph on "Override Velocity" with Angular Yaw wired up had
     * its turn silently dropped, and the mode's own turn-toward-movement turned the body instead.
     */
    @Test
    void anOverrideThatIsNotOverrideAllStillTurnsTheBody() {
        for (MoveMixMode override : new MoveMixMode[] {
            MoveMixMode.OVERRIDE_VELOCITY, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, MoveMixMode.OVERRIDE_ALL
        }) {
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(new TurningMove(override, 90f));

            generate(group);
            assertEquals(90f, out.angularYaw, 1e-5f, override + " has to carry the turn it proposed");
        }
    }

    /** And an additive move adds its turn, as Unreal's additive branch does with {@code +=}. */
    @Test
    void additiveTurnsAddUp() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(new TurningMove(MoveMixMode.ADDITIVE_VELOCITY, 30f));
        group.add(new TurningMove(MoveMixMode.ADDITIVE_VELOCITY, 45f));

        generate(group);
        assertEquals(75f, out.angularYaw, 1e-5f, "two additive turns compose");
    }

    /** A move whose whole contribution is a turn. */
    private static final class TurningMove extends LayeredMove {
        static final LayeredMoveType<TurningMove> TYPE =
                LayeredMoves.register("es:test/turning", () -> new TurningMove(MoveMixMode.ADDITIVE_VELOCITY, 0f));

        private final float degreesPerSecond;

        TurningMove(MoveMixMode mix, float degreesPerSecond) {
            this.mixMode = mix;
            this.duration = 10f;
            this.degreesPerSecond = degreesPerSecond;
        }

        @Override
        public LayeredMoveType<?> type() {
            return TYPE;
        }

        @Override
        public boolean generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.angularYaw = degreesPerSecond;
            out.hasAngularVelocity = true; // it really does have an opinion about turning
            return true;
        }

        @Override
        public void write(ESStateOut out) {}

        @Override
        public void read(ESStateIn in) {}

        @Override
        public LayeredMove copy() {
            TurningMove copy = new TurningMove(mixMode, degreesPerSecond);
            copy.elapsed = elapsed;
            return copy;
        }
    }

    /** Sanity: the stub proposes no linear velocity at all, so the tests above see only its turn. */
    @Test
    void theStubIsTheShapeNoShippedMoveHas() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(new TurningMove(MoveMixMode.OVERRIDE_VELOCITY, 12f));
        generate(group);
        assertTrue(Math.abs(out.velocity.z) < 1e-6f, "it proposes no linear velocity at all");
    }
}
