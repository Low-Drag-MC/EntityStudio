package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>"Which way is it trying to go" is a different quantity from "which way is it going".</b>
 *
 * <p>Unreal keeps {@code DirectionIntent} on the proposal and {@code MoveDirectionIntent} in the
 * replicated sync state. Both halves matter here:
 *
 * <ul>
 *   <li>They <b>come apart</b> exactly where it counts — a body walking into a wall has no
 *       velocity and full intent; a body on a conveyor has velocity and no intent.</li>
 *   <li>It <b>replicates</b>. A watcher's animation graph and its orientation warping read it, and
 *       input is not sent to watchers — so a remote copy deriving this from input derives it from
 *       nothing.</li>
 * </ul>
 */
class DirectionIntentTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private MoveMixMode generate(LayeredMoveGroup group) {
        input.dt = 0.05f;
        out.reset();
        return group.generate(state, input, env, settings, new MovementMixer(), out)
                ? out.mixMode : null;
    }

    /** ⚠️ Zero is a real answer and "nothing said" is a different one — hence the flag. */
    @Test
    void aFreshProposalHasNoIntentRatherThanAZeroOne() {
        out.reset();
        assertFalse(out.hasDirectionIntent, "nothing has said anything yet");
        assertEquals(0f, out.directionIntent.lengthSquared(), 1e-6f);
    }

    /**
     * ⭐⭐ <b>A move that only adds velocity can still say which way the body is trying to go.</b>
     *
     * <p>Unreal's mixer takes intent on its own rule — the move has some, the combination is not a
     * full override, and the move is at least as important as the best so far — which is
     * deliberately not the mix mode's rule. Intent is about the character's decision; the mix mode
     * is about arithmetic.
     */
    @Test
    void anAdditiveMoveCanStillSupplyIntent() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(new Steering(MoveMixMode.ADDITIVE_VELOCITY, 0f, 0f, 1f));

        generate(group);
        assertTrue(out.hasDirectionIntent);
        assertEquals(1f, out.directionIntent.z, 1e-5f);
    }

    /** ⚠️ But a full override silences it: nothing about that body is its own decision any more. */
    @Test
    void aFullOverrideSuppressesIntent() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(LinearVelocityMove.push(new Vector3f(0f, 0f, 9f), 5f, MoveMixMode.OVERRIDE_ALL));
        group.add(new Steering(MoveMixMode.ADDITIVE_VELOCITY, 0f, 0f, 1f));

        generate(group);
        assertFalse(out.hasDirectionIntent,
                "a body under a total override is not steering itself");
    }

    /** Between two moves that both have an opinion, priority decides — as it does for velocity. */
    @Test
    void theStrongerMovesIntentWins() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        Steering weak = new Steering(MoveMixMode.ADDITIVE_VELOCITY, 1f, 0f, 0f);
        weak.priority = 1;
        Steering strong = new Steering(MoveMixMode.ADDITIVE_VELOCITY, 0f, 0f, 1f);
        strong.priority = 5;
        group.add(weak);
        group.add(strong);

        generate(group);
        assertEquals(1f, out.directionIntent.z, 1e-5f, "the stronger move's intent");
        assertEquals(0f, out.directionIntent.x, 1e-5f);
    }

    /**
     * ⭐⭐⭐ <b>A knockback does not make a body stop wanting to walk.</b>
     *
     * <p>The mixer takes the layers' intent only when they have one. Taken unconditionally, a
     * shove would overwrite the walking mode's intent with an empty one and the character would
     * animate as though it had let go of the stick while being thrown.
     */
    @Test
    void aShoveDoesNotEraseTheModesOwnIntent() {
        // stand in for the mode's proposal: it is walking forwards
        out.reset();
        out.directionIntent.set(0f, 0f, 1f);
        out.hasDirectionIntent = true;

        ProposedMove layers = new ProposedMove();
        layers.velocity.set(8f, 0f, 0f);       // a shove, with no opinion about intent

        layers.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        new MovementMixer().mixProposedMoves(layers, new org.joml.Vector3f(0f, 1f, 0f), 0.05f,
                SharedSettings.defaults(), out);
        assertTrue(out.hasDirectionIntent, "the mode still wants to walk");
        assertEquals(1f, out.directionIntent.z, 1e-5f);
    }

    /**
     * ⭐⭐ <b>Every mode says which way the body is trying to go, not only walking</b> — Unreal's air and water
     * helpers propose one as its ground one does ({@code AirMovementUtils.cpp:18-19},
     * {@code WaterMovementUtils.cpp:12-13}). Only walking did here, so a body jumping, flying, swimming or climbing
     * forward replicated "trying to do nothing", and a watcher's animation gated on it stopped mid-stride.
     */
    @Test
    void everyModeProposesTheIntentItWasGiven() {
        for (com.lowdragmc.entitystudio.core.movement.MovementMode mode : java.util.List.of(
                new com.lowdragmc.entitystudio.core.movement.modes.FallingMode(),
                new com.lowdragmc.entitystudio.core.movement.modes.FlyingMode(),
                new com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode(),
                new com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode())) {
            String name = mode.getClass().getSimpleName();
            input.clear();
            input.intent.set(0f, 0f, 0.5f);
            out.reset();
            mode.generateMove(new MoveState(), input, env, settings, out);
            assertTrue(out.hasDirectionIntent, name + " proposes one");
            assertEquals(0.5f, out.directionIntent.z, 1e-5f, name + ": half a stick is half");
            assertEquals(0f, out.directionIntent.y, 1e-5f, name + ": and nothing up or down was asked");

            input.intent.zero();
            out.reset();
            mode.generateMove(new MoveState(), input, env, settings, out);
            assertFalse(out.hasDirectionIntent, name + ": asked for nothing, it is trying for nothing");
        }
    }

    /**
     * ⚠️ Up and down are in a flier's and a swimmer's intent as far as they were asked for — the whole input, as
     * Unreal proposes it — and a swimmer sinking is the water's doing, not something it is trying to do.
     */
    @Test
    void upAndDownAreIntentOnlyWhenAsked() {
        var flying = new com.lowdragmc.entitystudio.core.movement.modes.FlyingMode();
        var swimming = new com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode();

        input.clear();
        input.set(MoveFlags.JUMP, true);
        out.reset();
        flying.generateMove(new MoveState(), input, env, settings, out);
        assertEquals(1f, out.directionIntent.y, 1e-5f, "a flier asked to climb");

        input.intent.set(0f, 0f, 1f);
        out.reset();
        flying.generateMove(new MoveState(), input, env, settings, out);
        assertEquals(1f, out.directionIntent.length(), 1e-5f, "forward and up together are still full, not more");

        input.clear();
        out.reset();
        swimming.generateMove(new MoveState(), input, env, settings, out);
        assertFalse(out.hasDirectionIntent, "a swimmer left alone sinks, and is not trying to");

        input.set(MoveFlags.DESCEND, true);
        out.reset();
        swimming.generateMove(new MoveState(), input, env, settings, out);
        assertEquals(-1f, out.directionIntent.y, 1e-5f, "one asked to dive is");
    }

    /** ⚠️ It is part of the state, so a snapshot that differs in it is a different state. */
    @Test
    void theIntentIsPartOfWhatAStateIs() {
        MoveState walking = new MoveState();
        MoveState still = new MoveState();
        assertTrue(walking.matches(still));

        walking.moveDirectionIntent.set(0f, 0f, 1f);
        assertFalse(walking.matches(still),
                "a body pushing at a wall and one standing still are not the same state");

        MoveState copy = new MoveState();
        copy.copyFrom(walking);
        assertTrue(copy.matches(walking), "and a copy carries it");
    }

    /** A move whose whole contribution is an intent. */
    private static final class Steering extends LayeredMove {
        static final LayeredMoveType<Steering> TYPE =
                LayeredMoves.register("es:test/steering",
                        () -> new Steering(MoveMixMode.ADDITIVE_VELOCITY, 0f, 0f, 0f));

        private final float x;
        private final float y;
        private final float z;

        Steering(MoveMixMode mix, float x, float y, float z) {
            this.mixMode = mix;
            this.duration = 10f;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public LayeredMoveType<?> type() {
            return TYPE;
        }

        @Override
        public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                    SharedSettings settings, ProposedMove out) {
            out.directionIntent.set(x, y, z);
            out.hasDirectionIntent = true;
            return true;
        }

        @Override
        public void write(com.lowdragmc.entitystudio.core.state.ESStateOut out) {
            writeBase(out);
        }

        @Override
        public void read(com.lowdragmc.entitystudio.core.state.ESStateIn in) {
            readBase(in);
        }

        @Override
        public LayeredMove copy() {
            return copyBase(new Steering(mixMode, x, y, z));
        }
    }
}
