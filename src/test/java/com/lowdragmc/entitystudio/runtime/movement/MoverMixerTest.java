package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveTrajectory;
import com.lowdragmc.entitystudio.core.movement.MovementMixer;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The mover's mixer and its processing hook, reached the way a project reaches them</b> —
 * {@code setMovementMixer}, a subclass's {@code createMovementMixer}, and
 * {@code bindProcessGeneratedMovement}. Each is asserted by what the mover's own tick does, and
 * again by what it predicts, since a trajectory that mixed by other rules would be one for a
 * different body.
 */
class MoverMixerTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** Refuses every additive layer. */
    private static final class IgnoresPushes extends MovementMixer {
        @Override
        public void mixLayeredMove(LayeredMove activeMove, ProposedMove moveStep,
                                   ProposedMove cumulative) {
            if (moveStep.mixMode != MoveMixMode.ADDITIVE_VELOCITY) {
                super.mixLayeredMove(activeMove, moveStep, cumulative);
            }
        }
    }

    private static final Vector3f moved = new Vector3f();
    private static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
        moved.add(delta);
    };

    /** A mover in the air with a sideways push on it, ticked {@code ticks} times. */
    private static float pushedSideways(MovementComponent mover, int ticks) {
        mover.state().modeId = MovementModes.FALLING;
        mover.queueLayeredMove(LinearVelocityMove.push(new Vector3f(6f, 0f, 0f), 10f,
                MoveMixMode.ADDITIVE_VELOCITY));
        moved.zero();
        for (int i = 0; i < ticks; i++) {
            MoveInput input = new MoveInput();
            input.dt = 0.05f;
            mover.solve(input, NOWHERE);
        }
        return moved.x;
    }

    /** The default is Unreal's default. */
    @Test
    void aMoverStartsWithTheDefaultMixer() {
        assertSame(MovementMixer.class, new CharacterMovementComponent().movementMixer().getClass());
        assertTrue(pushedSideways(new CharacterMovementComponent(), 4) > 0.5f,
                "which adds a push");
    }

    /** ⭐ Set on a mover, it is the one the mover's ticks mix with. */
    @Test
    void aMixerSetOnTheMoverIsTheOneItsTicksMixWith() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setMovementMixer(new IgnoresPushes());
        assertEquals(0f, pushedSideways(mover, 4), 1e-6f);
    }

    /** And a subclass's {@code createMovementMixer} is what it starts with — both ends run that. */
    @Test
    void aSubclassesOwnMixerIsTheOneItStartsWith() {
        CharacterMovementComponent mover = new CharacterMovementComponent() {
            @Override
            protected MovementMixer createMovementMixer() {
                return new IgnoresPushes();
            }
        };
        assertInstanceOf(IgnoresPushes.class, mover.movementMixer());
        assertEquals(0f, pushedSideways(mover, 4), 1e-6f);
    }

    /** ⭐ Bound, it has the last say over the mover's ticks; unbound, it has none. */
    @Test
    void aBoundProcessingHookHasTheLastSayUntilUnbound() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.bindProcessGeneratedMovement((state, slice, proposed) -> {
            proposed.velocity.x = 0f;
            proposed.delta.x = 0f;
        });
        assertEquals(0f, pushedSideways(mover, 4), 1e-6f, "bound");

        mover.unbindProcessGeneratedMovement();
        assertTrue(pushedSideways(mover, 4) > 0.5f, "unbound");
    }

    /**
     * A trajectory is predicted with the mover's own mixer and hook — or it is the trajectory of a
     * body that mixes by other rules.
     */
    @Test
    void aPredictionMixesAndProcessesAsTheMoversTicksDo() {
        CharacterMovementComponent plain = new CharacterMovementComponent();
        CharacterMovementComponent custom = new CharacterMovementComponent();
        custom.setMovementMixer(new IgnoresPushes());
        CharacterMovementComponent processed = new CharacterMovementComponent();
        processed.bindProcessGeneratedMovement((state, slice, proposed) -> {
            proposed.velocity.x = 0f;
            proposed.delta.x = 0f;
        });
        for (CharacterMovementComponent mover : new CharacterMovementComponent[]{plain, custom,
                processed}) {
            mover.state().modeId = MovementModes.FALLING;
            mover.queueLayeredMove(LinearVelocityMove.push(new Vector3f(6f, 0f, 0f), 10f,
                    MoveMixMode.ADDITIVE_VELOCITY));
            moved.zero();
            MoveInput input = new MoveInput();
            input.dt = 0.05f;
            mover.solve(input, NOWHERE);   // one lived tick, so the push is running
        }

        assertTrue(sidewaysAt(plain.predictTrajectory(0.05f, 4)) > 0.5f, "the default drifts");
        assertEquals(0f, sidewaysAt(custom.predictTrajectory(0.05f, 4)), 1e-6f, "the mixer");
        assertEquals(0f, sidewaysAt(processed.predictTrajectory(0.05f, 4)), 1e-6f, "the hook");
    }

    /**
     * ⭐ The mover tells the solver when an instant effect put the body in a mode this tick, so a
     * jump's preferred air mode does not overrule it — Unreal's {@code bModeSetFromInstantEffect}.
     */
    @Test
    void aModeAnInstantEffectSetIsNotOverruledByAPreferredOne() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new com.lowdragmc.entitystudio.core.movement.MovementMode() {
            @Override
            public String id() {
                return "test:hover";
            }

            @Override
            public void generateMove(com.lowdragmc.entitystudio.core.movement.MoveState state,
                                     MoveInput input, com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                                     com.lowdragmc.entitystudio.core.movement.SharedSettings settings,
                                     ProposedMove out) {
            }

            @Override
            public void simulate(com.lowdragmc.entitystudio.core.movement.MoveState state,
                                 MoveInput input, com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                                 com.lowdragmc.entitystudio.core.movement.SharedSettings settings,
                                 ProposedMove proposed, MoveExecutor executor,
                                 MoveExecutor.SweepResult scratch) {
            }
        });
        mover.state().modeId = MovementModes.WALKING;
        mover.queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.JumpToMove.of(
                2f, 1f, 0.5f));   // prefers the air mode on its first tick
        mover.queueNextMode("test:hover");

        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        mover.solve(input, NOWHERE);

        assertEquals("test:hover", mover.modeId(), "the effect's mode stood");
    }

    private static float sidewaysAt(MoveTrajectory trajectory) {
        return trajectory.offsetAt(trajectory.count() - 1).x;
    }
}
