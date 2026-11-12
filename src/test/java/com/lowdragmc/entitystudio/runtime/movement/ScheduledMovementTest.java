package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Scheduling on the mover</b> — Unreal's {@code ScheduleInstantMovementEffect} and
 * {@code ScheduleLayeredMove}: the delay, the frame it counts from, a proxy refusing, the authority's
 * own kind refused anywhere else, and a predicting owner's own effect kept with its frame.
 *
 * <p>What a replay and the network do with it is {@code ScheduledMovementGameTest} and the
 * multiplayer scenario; the queue's own rules are {@code ScheduledMovementQueueTest}.
 */
class ScheduledMovementTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** A target that teleports and has nothing in the world to bump into. */
    private static final class Target implements IMovementTarget {
        double x = Double.NaN;

        @Override
        public void sweep(Vector3f delta, MoveExecutor.SweepResult out) {
            out.reset();
            out.moved.set(delta);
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
        public void setLookRotation(float yaw, float pitch) {}

        @Override
        public void teleportTo(double x, double y, double z) {
            this.x = x;
        }
    }

    private static MoveInput tick(int number) {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        input.tick = number;
        return input;
    }

    /** A mover falling through nothing, with a delay of three frames. */
    private static CharacterMovementComponent mover() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.state().modeId = MovementModes.FALLING;
        mover.setEventSchedulingMinDelay(0.15f);
        return mover;
    }

    /** A sideways shove, added to what the body has — so applying it twice shows. */
    private static ApplyVelocityEffect shove() {
        return ApplyVelocityEffect.of(3f, 0f, 0f).additive(true);
    }

    /**
     * ⭐ The current frame plus the delay — Unreal's GetScheduledNetworkTime — and not a frame sooner;
     * and once, not again on every frame after.
     */
    @Test
    void anEffectRunsTheDelayAfterTheCurrentFrame() {
        CharacterMovementComponent mover = mover();
        Target target = new Target();
        mover.solve(tick(10), target);

        assertTrue(mover.scheduleInstantEffect(shove()));
        mover.solve(tick(11), target);
        mover.solve(tick(12), target);
        assertEquals(0f, mover.state().velocity.x, 1e-6f, "not yet");

        mover.solve(tick(13), target);
        float shoved = mover.state().velocity.x;
        assertTrue(shoved > 2f, "on frame 10 + 3: " + shoved);

        mover.solve(tick(14), target);
        assertTrue(mover.state().velocity.x <= shoved, "and not again: " + mover.state().velocity.x);
    }

    /** A move the same way: in the state from its frame on, and not before. */
    @Test
    void aMoveStartsOnItsFrame() {
        CharacterMovementComponent mover = mover();
        Target target = new Target();
        mover.solve(tick(10), target);

        mover.scheduleLayeredMove(LinearVelocityMove.push(new Vector3f(0f, 0f, 3f), 1f, MoveMixMode.ADDITIVE_VELOCITY));
        mover.solve(tick(12), target);
        assertTrue(mover.state().layered.isEmpty());

        mover.solve(tick(13), target);
        assertEquals(1, mover.state().layered.moves().size());
    }

    /** Before any frame has run there is nothing to count from, so the first frame is the first of three. */
    @Test
    void beforeAnyFrameItCountsFromTheFirst() {
        CharacterMovementComponent mover = mover();
        Target target = new Target();
        mover.scheduleInstantEffect(TeleportEffect.to(7, 0, 0));

        mover.solve(tick(20), target);
        mover.solve(tick(21), target);
        assertTrue(Double.isNaN(target.x));
        mover.solve(tick(22), target);
        assertEquals(7.0, target.x, 1e-9);
    }

    /** ⚠️ A proxy does not simulate, so it has nothing to schedule into — as it has nothing to queue into. */
    @Test
    void aProxyCannotSchedule() {
        CharacterMovementComponent mover = mover();
        mover.setRole(MovementRole.SIMULATED);
        assertFalse(mover.scheduleInstantEffect(TeleportEffect.to(7, 0, 0)));
        assertFalse(
                mover.scheduleLayeredMove(LinearVelocityMove.push(new Vector3f(), 1f, MoveMixMode.ADDITIVE_VELOCITY)));
    }

    /**
     * ⭐ <b>An authority's schedule is refused anywhere else</b> — Unreal's "No-ops silently if called
     * without authority": a client cannot schedule for the server, and a proxy does not simulate.
     */
    @Test
    void onlyTheAuthoritySchedulesAsTheAuthority() {
        CharacterMovementComponent mover = mover();
        for (MovementRole role : new MovementRole[] {MovementRole.AUTONOMOUS, MovementRole.SIMULATED}) {
            mover.setRole(role);
            assertFalse(mover.scheduleInstantEffectAsAuthority(shove()), role.name());
            assertFalse(
                    mover.scheduleLayeredMoveAsAuthority(
                            LinearVelocityMove.push(new Vector3f(), 1f, MoveMixMode.ADDITIVE_VELOCITY)),
                    role.name());
        }
        mover.setRole(MovementRole.AUTHORITY);
        Target target = new Target();
        mover.solve(tick(10), target);
        assertTrue(mover.scheduleInstantEffectAsAuthority(shove()));
        mover.solve(tick(11), target);
        mover.solve(tick(12), target);
        assertEquals(0f, mover.state().velocity.x, 1e-6f, "not yet");
        mover.solve(tick(13), target);
        assertTrue(mover.state().velocity.x > 2f, "on frame 10 + 3, as any schedule: " + mover.state().velocity.x);
    }

    /**
     * ⭐ <b>A predicting owner's own effect is on the input of its frame</b>, which is what a replay
     * runs again: the same recorded input, run twice from the same start, applies it twice alike —
     * and a copy of the input, which is how {@code ReplayBackend} records a frame, carries it.
     */
    @Test
    void anEffectOnTheInputRunsEveryTimeTheInputIsRun() {
        CharacterMovementComponent mover = mover();
        Target target = new Target();
        MoveInput queued = tick(7);
        queued.localEffects.add(shove());
        MoveInput recorded = new MoveInput();
        recorded.copyFrom(queued);

        MoveState start = mover.state().copy();
        mover.solve(recorded, target);
        float first = mover.state().velocity.x;
        assertTrue(first > 2f, "it ran: " + first);

        mover.state().copyFrom(start); // back to the start of the frame, as a replay puts it
        mover.solve(recorded, target);
        assertEquals(first, mover.state().velocity.x, 0f, "and ran again on the replay");
    }
}
