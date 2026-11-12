package com.lowdragmc.entitystudio.core.movement.turn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor.SweepResult;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A turn override: where it says to face, and how the simulation turns the body toward it</b> (doc 57 §4.1) — both
 * halves, because the facing alone at the mode's rate would be "the camera steers the laser" turning at whatever the
 * character's walk turns at, and the rate alone with the producers' facing would be no override at all.
 */
class TurnOverrideTest {

    private static MoveIntentBuilder steered(float lookYaw) {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        out.look(lookYaw, 0f);
        return out;
    }

    private static float facingYaw(MoveIntentBuilder out) {
        Vector3f facing = CharacterIntentBlock.of(out.build(0)).orientationIntent;
        return Orientation.yawOf(facing.x, facing.z);
    }

    // ---- where to face ----

    @Test
    void controlRotationFacesWhereTheControllerLooksWithNoKeyHeld() {
        MoveIntentBuilder out = steered(70f);
        out.orientToNothing(); // what a "turn only while moving" producer asks of a body standing still
        TurnOverride.of(TurnMode.CONTROL_ROTATION, 45f).applyTo(out, null, 0f, new Vector3f());

        assertEquals(70f, facingYaw(out), 1e-3f, "the camera's heading, whatever the producer said");
        TurnOverrideIntentBlock how = out.build(0).peek(TurnOverrideIntentBlock.TYPE);
        assertNotNull(how, "and the rate rides beside it");
        assertEquals(45f, how.rate, 1e-6f);
        assertEquals(RootMotionTurn.ALLOWED, how.rootMotionTurn, "a followed facing goes on under a montage");
    }

    @Test
    void controlRotationWithNobodyLookingHoldsTheFacing() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(30f, 0f);
        out.move(1f, 0f); // steered, but nobody looks
        TurnOverride.of(TurnMode.CONTROL_ROTATION, 45f).applyTo(out, null, 0f, new Vector3f());
        assertEquals(
                0f,
                CharacterIntentBlock.of(out.build(0)).orientationIntent.length(),
                1e-6f,
                "zero: no turn, rather than toward a look that is only the body's own facing");
    }

    @Test
    void movementFacesThePushOrTheVelocity() {
        MoveIntentBuilder keys = steered(90f);
        keys.move(1f, 0f); // forward, in the frame the look defines
        TurnOverride.of(TurnMode.MOVEMENT, -1f).applyTo(keys, null, 0f, new Vector3f());
        assertEquals(90f, facingYaw(keys), 1e-3f);

        MoveIntentBuilder path = steered(0f);
        path.moveVelocity(-3f, 0f, 0f);
        TurnOverride.of(TurnMode.MOVEMENT, -1f).applyTo(path, null, 0f, new Vector3f());
        assertEquals(
                Orientation.yawOf(-3f, 0f), facingYaw(path), 1e-3f, "a path follower's velocity is a direction too");

        MoveIntentBuilder idle = steered(0f);
        TurnOverride.of(TurnMode.MOVEMENT, -1f).applyTo(idle, null, 0f, new Vector3f());
        assertEquals(
                0f,
                CharacterIntentBlock.of(idle.build(0)).orientationIntent.length(),
                1e-6f,
                "asked to go nowhere: held");
    }

    @Test
    void warpTargetFacesItAndHoldsWithoutOne() {
        MoveIntentBuilder out = steered(0f);
        TurnOverride override = new TurnOverride(TurnMode.WARP_TARGET, 90f, "Track");
        assertTrue(override.facesWarpTarget());
        override.applyTo(out, new Vector3f(1f, 0f, 0f), 0f, new Vector3f());
        assertEquals(Orientation.yawOf(1f, 0f), facingYaw(out), 1e-3f);

        MoveIntentBuilder none = steered(0f);
        override.applyTo(none, null, 0f, new Vector3f());
        assertEquals(
                0f, CharacterIntentBlock.of(none.build(0)).orientationIntent.length(), 1e-6f);
    }

    @Test
    void lockedAsksForNoTurnAndLeavesTheFacingToTheClip() {
        MoveIntentBuilder out = steered(120f);
        out.orientToYaw(120f);
        TurnOverride.of(TurnMode.LOCKED, 360f).applyTo(out, null, 0f, new Vector3f());

        MoveIntent built = out.build(0);
        assertEquals(0f, CharacterIntentBlock.of(built).orientationIntent.length(), 1e-6f);
        TurnOverrideIntentBlock how = built.peek(TurnOverrideIntentBlock.TYPE);
        assertEquals(0f, how.rate, 1e-6f);
        assertEquals(RootMotionTurn.LOCKED, how.rootMotionTurn);
    }

    @Test
    void defaultOverridesNothing() {
        MoveIntentBuilder out = steered(50f);
        out.orientToYaw(10f);
        TurnOverride.of(TurnMode.DEFAULT, 45f).applyTo(out, null, 0f, new Vector3f());
        MoveIntent built = out.build(0);
        assertEquals(
                10f,
                Orientation.yawOf(
                        CharacterIntentBlock.of(built).orientationIntent.x,
                        CharacterIntentBlock.of(built).orientationIntent.z),
                1e-3f);
        assertNull(built.peek(TurnOverrideIntentBlock.TYPE), "and says nothing about how");
    }

    /** A camera is in world space; a request on a turning deck is in the deck's. */
    @Test
    void aWorldFacingIsReExpressedOnAMovementBase() {
        MoveIntentBuilder out = steered(90f);
        out.relativeToBase(0, 7L, -1, 30f);
        TurnOverride.of(TurnMode.CONTROL_ROTATION, 45f).applyTo(out, null, 30f, new Vector3f());
        assertEquals(
                60f, MovementUtils.wrapDegrees(facingYaw(out)), 1e-3f, "90 in the world is 60 on a deck facing 30");
    }

    @Test
    void aRateThatIsNotANumberTurnsAtOnce() {
        assertEquals(TurnOverride.INSTANT, new TurnOverride(TurnMode.MOVEMENT, Float.NaN, null).rate(), 0f);
        TurnOverrideIntentBlock block = new TurnOverrideIntentBlock();
        block.rate = Float.POSITIVE_INFINITY;
        block.sanitise();
        assertEquals(TurnOverrideIntentBlock.MAX_RATE, block.rate, 0f);
    }

    // ---- how the simulation turns ----

    private static final class Nowhere implements MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            out.onGround = true;
        }
    }

    /** Walking with a generator that would pin the body if it were asked — a leash, say. */
    private static final class GeneratorWalk extends WalkingMode {
        final TurnGenerator generator = new LinearTurnGenerator();

        GeneratorWalk() {
            ((LinearTurnGenerator) generator).headingRate = 1f;
        }

        @Override
        public TurnGenerator turnGenerator() {
            return generator;
        }
    }

    private static MoveInput facingWithOverride(float yaw, float rate, RootMotionTurn underClip) {
        MoveIntent request = new MoveIntent(0);
        TurnOverrideIntentBlock how = request.block(TurnOverrideIntentBlock.TYPE);
        how.rate = rate;
        how.rootMotionTurn = underClip;
        MoveInput input = new MoveInput();
        input.copyIntentBlocksFrom(request);
        Orientation.forward(yaw, 0f, input.orientationIntent);
        return input;
    }

    private static MoveState standing() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        return state;
    }

    @Test
    void theOverridesRateReplacesTheModesRateAndItsGenerator() {
        ModeTable modes = new ModeTable().put(new GeneratorWalk()).starting(MovementModes.WALKING);
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turningRate = 720f;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        MoveSolver.step(
                standing(),
                facingWithOverride(90f, 45f, RootMotionTurn.ALLOWED),
                new MoveEnv(),
                settings,
                modes,
                new Nowhere(),
                scratch);

        assertEquals(
                45f,
                scratch.proposed.angularYaw,
                1e-3f,
                "the window's 45°/s — not the generator's 1, not the settings' 720");
    }

    @Test
    void aNegativeRateArrivesInOneTick() {
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turningRate = 30f;
        MoveState state = standing();
        MoveSolver.step(
                state,
                facingWithOverride(90f, TurnOverride.INSTANT, RootMotionTurn.ALLOWED),
                new MoveEnv(),
                settings,
                modes,
                new Nowhere(),
                new MoveSolver.Scratch());
        assertEquals(90f, state.yaw, 0.5f);
    }

    /** A montage's root motion carrying the body, proposing the clip's own turn as an override — as a montage does. */
    private static final class ClipTurn extends LayeredMove {
        static final LayeredMoveType<ClipTurn> TYPE =
                LayeredMoves.register("es:test/turn_override_clip", () -> new ClipTurn(0f));
        private final float clipYaw;

        ClipTurn(float clipYaw) {
            this.mixMode = MoveMixMode.OVERRIDE_ALL;
            this.duration = 10f;
            this.clipYaw = clipYaw;
        }

        @Override
        public LayeredMoveType<?> type() {
            return TYPE;
        }

        @Override
        public boolean generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.angularYaw = clipYaw;
            out.hasAngularVelocity = true;
            out.angularIsRootMotion = true;
            out.rootMotionTurn = RootMotionTurn.MOVER_SETTING;
            return true;
        }

        @Override
        public void write(ESStateOut out) {}

        @Override
        public void read(ESStateIn in) {}

        @Override
        public LayeredMove copy() {
            ClipTurn copy = new ClipTurn(clipYaw);
            copy.elapsed = elapsed;
            return copy;
        }
    }

    private static float turnUnderClip(RootMotionTurn underClip) {
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().allowTurnDuringRootMotion = false; // the character's own: the clip owns it
        MoveState state = standing();
        state.layered.add(new ClipTurn(10f));
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        MoveSolver.step(
                state, facingWithOverride(90f, 60f, underClip), new MoveEnv(), settings, modes, new Nowhere(), scratch);
        return scratch.proposed.angularYaw;
    }

    /**
     * ⭐ "The camera steers this attack": a character whose clips own the facing (allowTurnDuringRootMotion off) still
     * turns after the camera inside the window — the window's turn and the clip's compose — and a locked window leaves
     * the clip's alone.
     */
    @Test
    void underAClipAFollowedFacingComposesAndALockedOneLeavesTheClips() {
        assertEquals(70f, turnUnderClip(RootMotionTurn.ALLOWED), 1e-3f, "60 of the window and 10 of the clip");
        assertEquals(10f, turnUnderClip(RootMotionTurn.LOCKED), 1e-3f, "the clip's alone");
    }

    @Test
    void withoutAnOverrideTheClipOwnsTheFacingAsBefore() {
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().allowTurnDuringRootMotion = false;
        MoveState state = standing();
        state.layered.add(new ClipTurn(10f));
        MoveInput input = new MoveInput();
        Orientation.forward(90f, 0f, input.orientationIntent);
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        MoveSolver.step(state, input, new MoveEnv(), settings, modes, new Nowhere(), scratch);
        assertEquals(10f, scratch.proposed.angularYaw, 1e-3f);
        assertFalse(new TurnOverride(TurnMode.LOCKED, 0f, "x").facesWarpTarget());
    }
}
