package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.SpeedCapModifier;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>What a mover can be asked about the features running on it</b> — Unreal's
 * {@code IsModifierActiveOrQueued}, {@code FindMovementModifier}, {@code FindMovementModifierByType}
 * and {@code FindActiveLayeredMoveByType} — and the context the modifiers' hooks are handed when the
 * mover runs a tick.
 */
class MoverQueriesTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    private static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
    };

    private static void tick(MovementComponent mover) {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        mover.solve(input, NOWHERE);
    }

    /** Running or waiting to, and not once it is gone — how a caller holding a handle learns. */
    @Test
    void aModifierIsActiveOrQueuedUntilItIsCancelled() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        int handle = mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f));

        assertTrue(mover.isModifierActiveOrQueued(handle), "queued");
        tick(mover);
        assertTrue(mover.isModifierActiveOrQueued(handle), "active");
        mover.cancelModifier(handle);
        assertFalse(mover.isModifierActiveOrQueued(handle), "gone");
        assertFalse(mover.isModifierActiveOrQueued(MovementModifier.NO_HANDLE));
    }

    /**
     * ⚠️ A <b>copy</b>: written from outside the simulation, the running one would change in a way no
     * snapshot recorded — Unreal hands back a {@code const} pointer, or a copy from Blueprint.
     */
    @Test
    void aFoundModifierIsACopyAndWritingItChangesNothing() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        int handle = mover.queueModifier(ScaledSpeedModifier.of(0.5f, 3f));

        MovementModifier found = mover.findMovementModifier(handle);
        assertNotNull(found);
        assertEquals(3f, found.duration, 0f);
        found.duration = 99f;
        assertEquals(3f, mover.findMovementModifier(handle).duration, 0f, "the running one kept its own");
        assertNotSame(found, mover.findMovementModifier(handle));
    }

    /** By class, and a class that is not there is nothing. */
    @Test
    void aModifierIsFoundByItsClass() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f));

        ScaledSpeedModifier found = mover.findMovementModifierByType(ScaledSpeedModifier.class);
        assertNotNull(found);
        assertEquals(0.5f, found.speedScale, 0f);
        assertNull(mover.findMovementModifierByType(SpeedCapModifier.class));
    }

    /**
     * A layered move is found once it is <b>running</b> — Unreal's {@code FindActiveLayeredMoveByType}
     * does not look in the queue — and is found as a copy.
     */
    @Test
    void aLayeredMoveIsFoundOnceItRuns() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        LinearVelocityMove push = LinearVelocityMove.push(new Vector3f(0f, 0f, 3f), 1f,
                MoveMixMode.ADDITIVE_VELOCITY);
        mover.queueLayeredMove(push);
        assertNull(mover.findActiveLayeredMoveByType(LinearVelocityMove.class), "queued, not running");

        tick(mover);
        LinearVelocityMove found = mover.findActiveLayeredMoveByType(LinearVelocityMove.class);
        assertNotNull(found, "running");
        assertNotSame(push, found, "and a copy");
        assertEquals(0.05f, found.elapsed, 1e-6f, "of the one that ran a tick");
    }

    // ---- the hooks' context, from a mover ----

    /** Writes down whether each hook was a lived tick. */
    private static final class Listening extends MovementModifier {
        static final MovementModifierType<Listening> TYPE =
                MovementModifiers.register("es:test/mover_hooks", () -> new Listening(new ArrayList<>()));

        final List<String> heard;

        Listening(List<String> heard) {
            this.heard = heard;
            this.duration = -1f;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {
        }

        @Override
        public void onPreMovement(Context context, MoveInput slice) {
            heard.add(context.resimulating() ? "replayed" : "lived");
        }

        @Override
        public void write(ESStateOut out) {
        }

        @Override
        public void read(ESStateIn in) {
        }

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new Listening(heard));
        }
    }

    /**
     * ⭐ The mover tells its modifiers' hooks when a tick is a replay — {@code MoveEnv.resimulating},
     * the flag every other replay-sensitive thing on the mover already reads. Without it a hook that
     * plays a sound plays it once per replayed tick.
     */
    @Test
    void theMoverTellsTheHooksWhenATickIsAReplay() {
        List<String> heard = new ArrayList<>();
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.queueModifier(new Listening(heard));

        tick(mover);
        mover.env.resimulating = true;
        tick(mover);

        assertEquals(List.of("lived", "replayed"), heard);
    }

    // ---- Unreal's OnMovementModeChanged ----

    /** Something outside the mover is told when its mode changes, and which way. */
    @Test
    void aListenerIsToldWhenTheModeChanges() {
        List<String> heard = new ArrayList<>();
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementModeChangedListener((changed, previous, next) ->
                heard.add(previous + " -> " + next + (changed == mover ? "" : " on another mover")));
        mover.state().modeId = com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING;

        tick(mover);   // entered at the top of its first tick; then nothing underfoot, and the walk ends
        tick(mover);   // and a tick that changes nothing announces nothing

        assertEquals(List.of(" -> " + com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING,
                com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING + " -> "
                        + com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING), heard);
    }

    // ---- what an instant effect reads ----

    /** A mode with nothing to say, so a body put in it stays there. */
    private record Still(String id) implements com.lowdragmc.entitystudio.core.movement.MovementMode {
        @Override
        public void generateMove(MoveState state, MoveInput input,
                                 com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                                 SharedSettings settings,
                                 com.lowdragmc.entitystudio.core.movement.ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input,
                             com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                             SharedSettings settings,
                             com.lowdragmc.entitystudio.core.movement.ProposedMove proposed,
                             MoveExecutor executor, MoveExecutor.SweepResult scratch) {
        }
    }

    /** Sends the body's air somewhere other than its author did — what a modifier may do to any setting. */
    private static final class AirElsewhere extends MovementModifier {
        static final MovementModifierType<AirElsewhere> TYPE =
                MovementModifiers.register("es:test/air_elsewhere", AirElsewhere::new);

        AirElsewhere() {
            this.duration = -1f;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {
            settings.characterMovement().airMovementMode = "test:elsewhere";
        }

        @Override
        public void write(ESStateOut out) {
        }

        @Override
        public void read(ESStateIn in) {
        }

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new AirElsewhere());
        }
    }

    /** Prefers {@code test:b} — a preferred mode, taken up on the move's first slice. */
    private static final class PrefersB extends com.lowdragmc.entitystudio.core.movement.layered.LayeredMove {
        static final com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType<PrefersB> TYPE =
                com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves.register(
                        "es:test/mover_prefers_b", PrefersB::new);

        PrefersB() {
            this.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
            this.duration = 1f;
        }

        @Override
        public com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType<?> type() {
            return TYPE;
        }

        @Override
        public boolean generateMove(MoveState state, MoveInput input,
                                    com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                                    SharedSettings settings,
                                    com.lowdragmc.entitystudio.core.movement.ProposedMove out) {
            out.requestMode("test:b", 0f);
            return true;
        }

        @Override
        public void write(ESStateOut out) {
            writeBase(out);
        }

        @Override
        public void read(ESStateIn in) {
            readBase(in);
        }

        @Override
        public com.lowdragmc.entitystudio.core.movement.layered.LayeredMove copy() {
            return copyBase(new PrefersB());
        }
    }

    /**
     * ⚠️ A mode the request suggests is not a mode an instant effect set: Unreal queues it before the
     * tick and advances into it at the top, outside ApplyInstantEffects
     * ({@code KinematicActorSimulation.cpp:370-377}), so a layered move's preferred mode still
     * overrules it on its first slice. Counted as an effect's, the suggestion blocked the preference.
     */
    @Test
    void aSuggestedModeDoesNotBlockAPreferredOne() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new Still("test:a"));
        mover.addMovementMode(new Still("test:b"));
        mover.addMovementMode(new Still("test:c"));
        mover.state().modeId = "test:c";
        mover.queueLayeredMove(new PrefersB());
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        input.suggestedMovementMode = "test:a";   // a change, which is what an effect's would count as

        mover.solve(input, NOWHERE);

        assertEquals("test:b", mover.state().modeId);
    }

    /**
     * ⚠️ An instant effect reads the settings as the running modifiers leave them — Unreal's read
     * the component's, which its modifiers write — and not the author's. A jump under a modifier that
     * sends the body's air elsewhere jumped into the author's air mode.
     */
    @Test
    void anInstantEffectReadsTheSettingsTheModifiersLeave() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.addMovementMode(new Still("test:elsewhere"));
        mover.queueModifier(new AirElsewhere());
        tick(mover);   // it starts

        mover.queueInstantEffect(
                com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect.of(8f));
        tick(mover);

        assertEquals("test:elsewhere", mover.state().modeId);
    }
}
