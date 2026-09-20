package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.SkewWarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpFixtures;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MontageRootMotionMove} with warp windows on its montage: the warp runs inside the move,
 * its state travels with the move, and the move owns the turn as Unreal's does (doc 34 §3.4).
 */
class MontageRootMotionMoveWarpTest {

    private static final float EPS = 1e-3f;

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final MoveSettings settings = new MoveSettings();
    private final ProposedMove out = new ProposedMove();

    private static MontageAssets library(Montage montage, Clip... clips) {
        return new MontageAssets() {
            @Override
            public Montage montage(String ref) {
                return "lib:m".equals(ref) ? montage : null;
            }

            @Override
            public Clip clip(String name) {
                for (Clip clip : clips) {
                    if (clip.name().equals(name)) {
                        return clip;
                    }
                }
                return null;
            }
        };
    }

    /** A 1 s lunge of 4 along the model's +x with one window over it; the body faces −z so that is world +x. */
    private LayeredMoveGroup lunge(RootMotionModifier modifier) {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[]{WarpFixtures.window(1, 0f, 1f, modifier)}, clip);
        env.assets = library(montage, clip);
        state.yaw = 180f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        return group;
    }

    /** One tick through the group, the body moved by what it proposed — the executor's half, in one line. */
    private MoveMixMode tick(LayeredMoveGroup group, float dt) {
        input.dt = dt;
        out.reset();
        MoveMixMode mix = group.generate(state, input, env, settings, out);
        env.position.add(new Vector3f(out.velocity).mul(dt));
        if (out.hasAngularVelocity) {
            state.yaw += out.angularYaw * dt;
        }
        return mix;
    }

    @Test
    void theWarpRunsInsideTheMoveAndLandsTheBodyOnTheTarget() {
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder().warpTargetName("target").warpRotation(false).build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 3f));
        for (int i = 0; i < 20; i++) {
            assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, tick(group, 0.05f));
        }
        assertEquals(8f, env.position.x, EPS);
        assertEquals(3f, env.position.z, EPS);
        assertEquals(0f, env.position.y, EPS, "the vertical is never the warp's");
        MontageRootMotionMove move = (MontageRootMotionMove) group.moves().getFirst();
        assertEquals(1, move.warping().windows().size());
        assertTrue(move.toString().contains("warping"));
    }

    @Test
    void withNoTargetOnTheBodyTheLungeIsTheAnimations() {
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder().warpTargetName("target").build());
        for (int i = 0; i < 20; i++) {
            tick(group, 0.05f);
        }
        assertEquals(4f, env.position.x, EPS);
    }

    /**
     * ⚠️⚠️⚠️ <b>A cut montage fades its TURN on the same curve as its travel.</b>
     *
     * <p>The fade and the turn were built on two branches that never met — the blend-out fade by the
     * movement line, the rotation output by the ability line — and the merge scaled one and not the
     * other. What that looks like in play: dodge out of a lunge and the body stops moving at the cut
     * and goes on whipping round to face the target at full rate for the whole blend-out, which
     * reads as the warp being broken.
     *
     * <p>The claim is the <b>ratio</b>, not either number: the same weight has to reach both. Unreal
     * scales the whole transform by the montage's weight
     * ({@code FRootMotionMovementParams::Accumulate}), so half a fade is half of each.
     *
     * <p>⚠️ Two runs from identical state rather than two ticks of one run: a facing warp converges
     * on its target, so its turn is different on every tick and tick N is not a control for N+1.
     */
    @Test
    void aCutMontageFadesItsTurnOnTheSameCurveAsItsTravel() {
        float[] uncut = turnAndSpeedOnTheNextTick(false);
        float[] cut = turnAndSpeedOnTheNextTick(true);

        assertTrue(Math.abs(uncut[0]) > 1f, "the control is turning at all: " + uncut[0]);
        assertTrue(uncut[1] > 0.1f, "and moving at all: " + uncut[1]);
        float turnLeft = cut[0] / uncut[0];
        float travelLeft = cut[1] / uncut[1];
        assertTrue(travelLeft < 0.99f, "the cut faded the travel: " + travelLeft);
        assertEquals(travelLeft, turnLeft, EPS,
                "the turn is faded by the same weight as the travel, not handed over whole: "
                        + turnLeft + " of the turn against " + travelLeft + " of the travel");
    }

    /**
     * One facing-warp lunge run five ticks in, optionally cut, then one more tick — the turn and the
     * speed it proposes on that last tick.
     */
    private float[] turnAndSpeedOnTheNextTick(boolean cut) {
        env.position.zero();
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder().warpTargetName("target")
                .rotationType(WarpRotationType.FACING).build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 8f));
        for (int i = 0; i < 5; i++) {
            tick(group, 0.05f);
        }
        if (cut) {
            ((MontageRootMotionMove) group.moves().getFirst()).cutAfter(0.2f);
        }
        tick(group, 0.05f);
        return new float[]{out.angularYaw, out.velocity.length()};
    }

    /**
     * ⚠️⚠️⚠️ <b>{@code allowTurningDuringRootMotion} hands the STICK the turn; it does not throw the
     * CLIP's away.</b>
     *
     * <p>Unreal is explicit, and in two separate blocks: the flag guards {@code PhysicsRotation}
     * alone ({@code CharacterMovementComponent.cpp:3043}), and the root motion's own rotation is
     * applied immediately after in a block of its own, on its own condition — that the rotation is
     * not identity ({@code .cpp:2143}, {@code .cpp:3049}). Both were gated on this one setting here,
     * so switching it on discarded the animation's heading.
     *
     * <p>⚠️ It cost nothing for as long as the importer produced no yaw curve at all
     * ({@code RootMotionTrack}: "the importer simply passes null"), which is why no test caught it.
     * The curve, its delta maths and this fixture have been correct the whole time — so this drives
     * the runtime path the importer is about to start feeding.
     */
    @Test
    void theSettingHandsInputTheTurnWithoutThrowingAwayTheClipsOwn() {
        LayeredMoveGroup group = turningLunge();
        settings.allowTurningDuringRootMotion = true;
        tick(group, 0.05f);

        assertTrue(out.hasAngularVelocity,
                "a clip that turns carries a turn whatever the setting says about the stick");
        assertTrue(Math.abs(out.angularYaw) > 1f,
                "and it is the clip's own heading, not zero: " + out.angularYaw);
    }

    /**
     * The same again with a clip that does <b>not</b> turn — the case the setting is actually for,
     * and the one that must keep working: nothing to contribute, so the mode's turn stands and the
     * leash goes on pointing the body where the stick asks.
     */
    @Test
    void aClipWithNoHeadingStillHandsTheTurnBackWhenTheSettingSaysSo() {
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder().warpTargetName("target")
                .warpRotation(false).build());
        settings.allowTurningDuringRootMotion = true;
        tick(group, 0.05f);

        assertFalse(out.hasAngularVelocity, "nothing in the clip to turn with, so the mode keeps it");
        assertEquals(0f, out.angularYaw, EPS);
    }

    /** A 1 s lunge whose clip also turns a quarter circle, with no warp window on it. */
    private LayeredMoveGroup turningLunge() {
        Clip clip = WarpFixtures.turning("turning_lunge", 1f, 4f, (float) Math.toRadians(90));
        Montage montage = WarpFixtures.montage(new NotifyEvent[0], clip);
        env.assets = library(montage, clip);
        state.yaw = 180f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        return group;
    }

    @Test
    void theMoveOwnsTheTurnByDefaultAndTheSettingHandsItBack() {
        // no rotation warp: the animation's own turn, which is none — so the move says "turns"
        // with a zero turn, and the mode's turn is replaced by nothing
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder().warpTargetName("target").warpRotation(false).build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f));
        tick(group, 0.05f);
        assertTrue(out.hasAngularVelocity, "Unreal's default: the animation owns the facing while it plays");
        assertEquals(0f, out.angularYaw, EPS);

        settings.allowTurningDuringRootMotion = true;
        tick(group, 0.05f);
        assertFalse(out.hasAngularVelocity, "the project let the stick keep the turn");

        // a rotation warp takes it back regardless
        LayeredMoveGroup facing = lunge(SkewWarpModifier.builder().warpTargetName("target")
                .rotationType(WarpRotationType.FACING).build());
        env.position.zero();
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 8f));
        tick(facing, 0.05f);
        assertTrue(out.hasAngularVelocity);
        assertTrue(out.angularYaw != 0f, "turning toward the target: " + out.angularYaw);
    }

    @Test
    void aFacingWarpTurnsTheBodyToFaceTheTargetByTheWindowsEnd() {
        // a clip that stands still, so the body stays at the origin and "facing the target" is one angle
        Clip still = WarpFixtures.travel("still", 1f, 0f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[]{WarpFixtures.window(1, 0f, 1f,
                SkewWarpModifier.builder().warpTargetName("target").rotationType(WarpRotationType.FACING)
                        .warpTranslation(false).build())}, still);
        env.assets = library(montage, still);
        state.yaw = 180f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 0f, 0f, 20f));   // due +z of the origin
        for (int i = 0; i < 20; i++) {
            tick(group, 0.05f);
        }
        assertEquals(0f, Math.abs(com.lowdragmc.entitystudio.core.warp.WarpMath.wrapDeg(state.yaw)), 0.05f,
                "facing +z is yaw 0; it was 180");
    }

    @Test
    void theWarpingStateTravelsWithTheMoveAndCopiesDeep() {
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder().warpTargetName("target").build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f, 45f));
        for (int i = 0; i < 6; i++) {
            tick(group, 0.05f);
        }
        MontageRootMotionMove move = (MontageRootMotionMove) group.moves().getFirst();
        assertEquals(1, move.warping().activeCount());
        RootMotionModifier.State before = move.warping().stateOf(0);
        assertNotNull(before);

        ESStateBytes bytes = new ESStateBytes(128);
        group.write(bytes);
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(ESStateBytes.reading(bytes.toByteArray()));
        MontageRootMotionMove back = (MontageRootMotionMove) decoded.moves().getFirst();
        assertEquals(1, back.warping().activeCount(), "the open window came with the move");
        RootMotionModifier.State after = back.warping().stateOf(0);
        assertEquals(before.phase, after.phase);
        assertEquals(before.actualStartTime, after.actualStartTime, 0f);
        assertEquals(before.cachedTarget, after.cachedTarget);
        assertEquals(before.cachedTargetYaw, after.cachedTargetYaw, 0f);

        // and the decoded move carries on from there without a tick of difference
        LayeredMoveGroup original = group;
        MoveEnv otherEnv = new MoveEnv();
        otherEnv.copyFrom(env);
        MoveState otherState = new MoveState();
        otherState.copyFrom(state);
        for (int i = 0; i < 14; i++) {
            tick(original, 0.05f);
            input.dt = 0.05f;
            out.reset();
            decoded.generate(otherState, input, otherEnv, settings, out);
            otherEnv.position.add(new Vector3f(out.velocity).mul(0.05f));
            if (out.hasAngularVelocity) {
                otherState.yaw += out.angularYaw * 0.05f;
            }
        }
        assertEquals(env.position.x, otherEnv.position.x, EPS);
        assertEquals(env.position.z, otherEnv.position.z, EPS);
        assertEquals(state.yaw, otherState.yaw, EPS);

        MontageRootMotionMove copy = (MontageRootMotionMove) move.copy();
        assertEquals(1, copy.warping().activeCount(), "the copy holds the window too");
        copy.warping().reset();
        assertEquals(0, copy.warping().activeCount());
        assertEquals(1, move.warping().activeCount(), "the copy's reset did not touch the original: a deep copy");
    }

    /** Nothing in the way: whatever the solver asks for is what happens. */
    private static final class OpenAir implements MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
        }
    }

    /**
     * ⚠️ Through the real solver: the stick pushes sideways while a montage carries the body. By
     * default the body does not turn — the montage owns the facing — and with the setting it does.
     */
    @Test
    void inTheSolverTheStickCannotTurnTheBodyDuringAMontageUnlessAllowed() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[0], clip);
        MoveEnv air = new MoveEnv();
        air.assets = library(montage, clip);
        ModeTable modes = new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
        MoveInput sideways = new MoveInput();
        sideways.intent.set(1f, 0f, 0f);   // pushing +x, which is yaw −90

        MoveState committed = new MoveState();
        committed.modeId = MovementModes.FALLING;
        committed.yaw = 180f;
        committed.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        MoveSettings defaults = new MoveSettings();
        for (int tick = 0; tick < 10; tick++) {
            MoveSolver.step(committed, sideways, air, defaults, modes, new OpenAir(), new MoveSolver.Scratch());
        }
        assertEquals(180f, Math.abs(committed.yaw), EPS, "the montage owns the facing");

        MoveState free = new MoveState();
        free.modeId = MovementModes.FALLING;
        free.yaw = 180f;
        free.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        MoveSettings allowing = new MoveSettings();
        allowing.allowTurningDuringRootMotion = true;
        for (int tick = 0; tick < 10; tick++) {
            MoveSolver.step(free, sideways, air, allowing, modes, new OpenAir(), new MoveSolver.Scratch());
        }
        assertTrue(Math.abs(free.yaw) < 179f, "the stick turned it: " + free.yaw);
    }

    /**
     * ⚠️⚠️⚠️ <b>The same for the camera, which is a different path and was the one that was wrong.</b>
     *
     * <p>The stick's intent is read by the <i>mode</i>, and a move that owns the turn simply replaces
     * what the mode proposed — which is what the test above checks. The camera is read by
     * {@code MovementUtils.leashToLook}, a constraint the solver applied <b>after</b> the turn, every
     * slice, unconditionally. So the body was pulled back toward the camera every tick of a montage
     * that is documented to own the facing (doc 34 Q2), and a rotation warp could never arrive: with
     * the default leash it lands 40° short for ever, and at {@code bodyLookLeash = 0} — the value
     * {@link MoveSettings#bodyLookLeash} itself recommends for locked-on melee — {@code leashToLook}
     * returns the camera angle outright and the warp is a <b>silent no-op</b>.
     *
     * <p>Both leash values are checked because 0 is not an extreme of the bug, it is a different
     * shape of it: at 50 the warp is clamped, at 0 it is erased.
     */
    @Test
    void inTheSolverTheCameraCannotTurnTheBodyDuringAMontageEither() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[0], clip);
        MoveEnv air = new MoveEnv();
        air.assets = library(montage, clip);
        ModeTable modes = new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
        MoveInput looking = new MoveInput();
        looking.set(MoveFlags.LOOK, true);
        looking.controlYaw = 0f;   // the camera faces +z; the body starts facing −z, 180° away

        for (float leash : new float[]{50f, 0f}) {
            MoveState committed = new MoveState();
            committed.modeId = MovementModes.FALLING;
            committed.yaw = 180f;
            committed.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
            MoveSettings defaults = new MoveSettings();
            defaults.bodyLookLeash = leash;
            for (int tick = 0; tick < 10; tick++) {
                MoveSolver.step(committed, looking, air, defaults, modes, new OpenAir(), new MoveSolver.Scratch());
            }
            assertEquals(180f, Math.abs(committed.yaw), EPS,
                    "the montage owns the facing whatever the leash is, and this one is " + leash);
        }

        // and with the setting on, the leash is in charge again — at 0 the body is the camera
        MoveState free = new MoveState();
        free.modeId = MovementModes.FALLING;
        free.yaw = 180f;
        free.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        MoveSettings allowing = new MoveSettings();
        allowing.allowTurningDuringRootMotion = true;
        allowing.bodyLookLeash = 0f;
        MoveSolver.step(free, looking, air, allowing, modes, new OpenAir(), new MoveSolver.Scratch());
        assertEquals(0f, free.yaw, EPS, "turning allowed and no leash: the body is where the camera is");
    }
}
