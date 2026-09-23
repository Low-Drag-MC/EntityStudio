package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Gravity and up on the mover</b> (doc 43, R9.1) — Unreal's {@code SetGravityOverride},
 * {@code SetUpDirectionOverride}, {@code GetGravityAcceleration}, {@code GetUpDirection} and the
 * two transforms, on a real component.
 */
class MoverGravityTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    private static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
    };

    private static final IMovementTarget TARGET = new IMovementTarget() {
        @Override
        public void sweep(Vector3f delta, MoveExecutor.SweepResult out) {
            NOWHERE.sweep(delta, out);
        }

        @Override
        public double x() {
            return 0;
        }

        @Override
        public double y() {
            return 0;
        }

        @Override
        public double z() {
            return 0;
        }

        @Override
        public float yaw() {
            return 0f;
        }

        @Override
        public float pitch() {
            return 0f;
        }

        @Override
        public void setLookRotation(float yaw, float pitch) {
        }

        @Override
        public void teleportTo(double x, double y, double z) {
        }
    };

    private static MoveInput tick(int number) {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        input.tick = number;
        return input;
    }

    private static CharacterMovementComponent mover() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.state().modeId = MovementModes.FALLING;
        return mover;
    }

    /** ⭐ Overridden on the next frame — through an effect, so every copy that simulates does it there. */
    @Test
    void anOverrideTakesHoldOnTheNextFrame() {
        CharacterMovementComponent mover = mover();
        assertEquals(1f, mover.upDirection(new Vector3f()).y, 1e-6f, "the world's, to begin with");

        assertTrue(mover.setGravityOverride(true, new Vector3f(0f, 0f, -20f)));
        mover.solve(tick(1), TARGET);

        Vector3f gravity = mover.gravityAcceleration(new Vector3f());
        assertEquals(-20f, gravity.z, 1e-6f);
        assertEquals(1f, mover.upDirection(new Vector3f()).z, 1e-6f, "up follows gravity");

        assertTrue(mover.setUpDirectionOverride(true, new Vector3f(3f, 0f, 0f)));
        mover.solve(tick(2), TARGET);
        assertEquals(1f, mover.upDirection(new Vector3f()).x, 1e-6f, "until up is overridden itself");
    }

    /** The transforms take the world's up onto the body's, and back. */
    @Test
    void theTransformsTurnUpOntoUp() {
        CharacterMovementComponent mover = mover();
        mover.setUpDirectionOverride(true, new Vector3f(0f, 0f, -1f));
        mover.solve(tick(1), TARGET);

        Vector3f mapped = mover.worldToGravity(new Quaternionf()).transform(new Vector3f(0f, 1f, 0f));
        assertEquals(-1f, mapped.z, 1e-6f);
        Vector3f back = mover.gravityToWorld(new Quaternionf()).transform(new Vector3f(0f, 0f, -1f));
        assertEquals(1f, back.y, 1e-6f);
    }

    /** Scheduled, it lands on the frame it was scheduled for — how a player's gravity is flipped uncorrected. */
    @Test
    void aGravityFlipCanBeScheduled() {
        CharacterMovementComponent mover = mover();
        mover.setEventSchedulingMinDelay(0.1f);   // two frames
        mover.solve(tick(10), TARGET);
        mover.scheduleInstantEffect(SetGravityEffect.of(0f, 30f, 0f));

        mover.solve(tick(11), TARGET);
        assertEquals(1f, mover.upDirection(new Vector3f()).y, 1e-6f, "not yet");
        mover.solve(tick(12), TARGET);
        assertEquals(-1f, mover.upDirection(new Vector3f()).y, 1e-6f, "on 10 + 2: pulled up, so up is down");
    }

    /**
     * Speed is along the body's ground and across its up — a body running along a wall is running,
     * and one falling toward it is falling — so an animation graph reading it on a wall reads what it
     * reads on the floor.
     */
    @Test
    void speedIsMeasuredAgainstTheBodysUp() {
        CharacterMovementComponent mover = mover();
        mover.setUpDirectionOverride(true, new Vector3f(1f, 0f, 0f));
        mover.solve(tick(1), TARGET);

        mover.state().velocity.set(0f, 3f, 4f);   // along the +x wall
        assertEquals(5f, mover.horizontalSpeed(), 1e-5f, "running along it");
        assertEquals(0f, mover.verticalSpeed(), 1e-5f);

        mover.state().velocity.set(-2f, 0f, 0f);   // toward it
        assertEquals(0f, mover.horizontalSpeed(), 1e-5f);
        assertEquals(-2f, mover.verticalSpeed(), 1e-5f, "falling onto it");
    }

    /** ⚠️ A proxy does not simulate, so it cannot be told to — as it cannot be queued anything. */
    @Test
    void aProxyIsRefused() {
        CharacterMovementComponent mover = mover();
        mover.setRole(MovementRole.SIMULATED);
        assertFalse(mover.setGravityOverride(true, new Vector3f(0f, 0f, -20f)));
        assertFalse(mover.setUpDirectionOverride(true, new Vector3f(1f, 0f, 0f)));
    }
}
