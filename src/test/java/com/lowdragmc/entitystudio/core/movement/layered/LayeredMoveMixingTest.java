package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The two mixing rules that were wrong, each stated as the thing a player would have seen.</b>
 *
 * <p>Both were found by auditing against Unreal's {@code MovementMixer.cpp} rather than by any
 * test, and both survived for the same reason: <b>the only move in the codebase that mixes by
 * overriding is {@code MontageRootMotionMove}</b>, which uses
 * {@code OVERRIDE_EXCEPT_VERTICAL_VELOCITY} and is deliberately built to produce no angular
 * velocity. One consumer, with exactly the shape that hides both holes.
 *
 * <p>⚠️ So these use a <b>stub</b> move rather than any real one. A test written against the moves
 * that happen to exist today would have passed against the broken code, which is the whole lesson.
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
        return group.generate(state, input, env, settings,
                new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out) ? out.mixMode : null;
    }

    private static LayeredMove pushing(float speed, MoveMixMode mix) {
        return LinearVelocityMove.push(new Vector3f(0f, 0f, speed), 10f, mix);
    }

    /**
     * ⭐⭐⭐ <b>An additive push is felt through a root-motion montage.</b>
     *
     * <p>Unreal's additive gate excludes only {@code OverrideVelocity} and {@code OverrideAll}
     * ({@code MovementMixer.cpp:56}); {@code OverrideAllExceptVerticalVelocity} is deliberately not
     * in that list. Ours asked {@code overridesVelocity()}, which is true for all three.
     *
     * <p>What that cost: {@code MontageRootMotionMove} uses exactly that mix mode, so a character
     * in the middle of an attack animation <b>absorbed every knockback, wind volume and conveyor
     * belt</b>. Nothing threw. The push simply did not happen.
     */
    @Test
    void anAdditivePushIsFeltThroughRootMotion() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(pushing(4f, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY));
        group.add(pushing(3f, MoveMixMode.ADDITIVE_VELOCITY));

        generate(group);
        assertEquals(7f, out.velocity.z, 1e-5f,
                "the additive layer has to reach a body that a montage is carrying");
    }

    /** But a full override still swallows it, which is what "override" means. */
    @Test
    void aFullOverrideStillSwallowsAnAdditivePush() {
        for (MoveMixMode full : new MoveMixMode[]{
                MoveMixMode.OVERRIDE_VELOCITY, MoveMixMode.OVERRIDE_ALL}) {
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(pushing(4f, full));
            group.add(pushing(3f, MoveMixMode.ADDITIVE_VELOCITY));

            generate(group);
            assertEquals(4f, out.velocity.z, 1e-5f, full + " must not let the additive through");
        }
    }

    /**
     * ⭐⭐⭐ <b>Every override carries its angular velocity, not just {@code OVERRIDE_ALL}.</b>
     *
     * <p>Unreal documents {@code EMoveMixMode::OverrideVelocity} as "Velocity (linear <b>and
     * angular</b>) should override others" and assigns it in all four mixing branches.
     *
     * <p>What that cost: an author drew a movement graph, chose "Override Velocity" and wired up
     * Angular Yaw — and the turn was <b>silently dropped</b>, leaving the body to be turned by the
     * mode's own turn-toward-movement instead. No warning anywhere.
     */
    @Test
    void anOverrideThatIsNotOverrideAllStillTurnsTheBody() {
        for (MoveMixMode override : new MoveMixMode[]{
                MoveMixMode.OVERRIDE_VELOCITY,
                MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY,
                MoveMixMode.OVERRIDE_ALL}) {
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(new TurningMove(override, 90f));

            generate(group);
            assertEquals(90f, out.angularYaw, 1e-5f,
                    override + " has to carry the turn it proposed");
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

    /** A move whose whole contribution is a turn — the shape no shipped move currently has. */
    private static final class TurningMove extends LayeredMove {
        static final LayeredMoveType<TurningMove> TYPE =
                LayeredMoves.register("es:test/turning",
                        () -> new TurningMove(MoveMixMode.ADDITIVE_VELOCITY, 0f));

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
        public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                    SharedSettings settings, ProposedMove out) {
            out.angularYaw = degreesPerSecond;
            out.hasAngularVelocity = true;   // it really does have an opinion about turning
            return true;
        }

        @Override
        public void write(com.lowdragmc.entitystudio.core.state.ESStateOut out) {
        }

        @Override
        public void read(com.lowdragmc.entitystudio.core.state.ESStateIn in) {
        }

        @Override
        public LayeredMove copy() {
            TurningMove copy = new TurningMove(mixMode, degreesPerSecond);
            copy.elapsed = elapsed;
            return copy;
        }
    }

    /** Sanity: the stub really is the shape the shipped moves are not. */
    @Test
    void theStubIsTheShapeNoShippedMoveHas() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(new TurningMove(MoveMixMode.OVERRIDE_VELOCITY, 12f));
        generate(group);
        assertTrue(Math.abs(out.velocity.z) < 1e-6f, "it proposes no linear velocity at all");
    }
}
