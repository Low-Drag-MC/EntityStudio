package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMixer;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.LeashedTurnGenerator;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.SkewWarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpFixtures;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link MontageRootMotionMove} with warp windows on its montage: the warp runs inside the move,
 * its state travels with the move, and its turn is root motion like the clip's own (doc 34 §3.4).
 */
class MontageRootMotionMoveWarpTest {

    private static final float EPS = 1e-3f;

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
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
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, modifier)}, clip);
        env.assets = library(montage, clip);
        state.yaw = 180f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        return group;
    }

    /** One tick through the group, the body moved by what it proposed — the executor's half, in one line. */
    private MoveMixMode tick(LayeredMoveGroup group, float dt) {
        return tick(group, state, env, dt);
    }

    private MoveMixMode tick(LayeredMoveGroup group, MoveState body, MoveEnv where, float dt) {
        input.dt = dt;
        out.reset();
        boolean proposed = group.generate(body, input, where, settings, new MovementMixer(), out);
        where.position.add(new Vector3f(out.velocity).mul(dt));
        if (out.hasAngularVelocity) {
            body.yaw += out.angularYaw * dt;
        }
        return proposed ? out.mixMode : null;
    }

    @Test
    void theWarpRunsInsideTheMoveAndLandsTheBodyOnTheTarget() {
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder()
                .warpTargetName("target")
                .warpRotation(false)
                .build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 3f));
        for (int i = 0; i < 20; i++) {
            // an instant blend-out has no tail to hand the height back for: Unreal's
            // `BlendOutTimeSeconds > 0.f` guard, so the last tick is the move's too
            assertEquals(MoveMixMode.OVERRIDE_ALL, tick(group, 0.05f), "tick " + i);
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
        LayeredMoveGroup group =
                lunge(SkewWarpModifier.builder().warpTargetName("target").build());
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
        assertEquals(
                travelLeft,
                turnLeft,
                EPS,
                "the turn is faded by the same weight as the travel, not handed over whole: " + turnLeft
                        + " of the turn against " + travelLeft + " of the travel");
    }

    /**
     * One facing-warp lunge run five ticks in, optionally cut, then one more tick — the turn and the
     * speed it proposes on that last tick.
     */
    private float[] turnAndSpeedOnTheNextTick(boolean cut) {
        env.position.zero();
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder()
                .warpTargetName("target")
                .rotationType(WarpRotationType.FACING)
                .build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 8f));
        for (int i = 0; i < 5; i++) {
            tick(group, 0.05f);
        }
        if (cut) {
            ((MontageRootMotionMove) group.moves().getFirst()).cutAfter(0.2f);
        }
        tick(group, 0.05f);
        return new float[] {out.angularYaw, out.velocity.length()};
    }

    /**
     * ⚠️⚠️⚠️ <b>{@code allowTurnDuringRootMotion} lets the STICK turn the body as well; it does not
     * throw the CLIP's turn away.</b>
     *
     * <p>Unreal is explicit, and in two separate blocks: the flag guards {@code PhysicsRotation}
     * alone ({@code CharacterMovementComponent.cpp:3043}), and the root motion's own rotation is
     * applied immediately after in a block of its own, on its own condition — that the rotation is
     * not identity ({@code .cpp:3048-3055}). Both were once gated on the one setting here, so
     * switching it on discarded the animation's heading.
     */
    @Test
    void theSettingLetsInputTurnTheBodyWithoutThrowingAwayTheClipsOwnTurn() {
        LayeredMoveGroup group = turningLunge();
        settings.characterMovement().allowTurnDuringRootMotion = true;
        tick(group, 0.05f);

        assertTrue(
                out.hasAngularVelocity, "a clip that turns carries a turn whatever the setting says about the stick");
        assertTrue(Math.abs(out.angularYaw) > 1f, "and it is the clip's own heading, not zero: " + out.angularYaw);
        assertTrue(out.angularIsRootMotion, "marked as the animation's, so the mixer composes the stick's with it");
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

    /**
     * The move's half of who turns the body: it always proposes a turn, and always as root motion —
     * a warped one included. Which of that the stick may add to is the mixer's question
     * ({@code MovementMixer}), and the setting changes nothing about what the move proposes.
     *
     * <p>⚠️ A rotation warp's turn used to be proposed as the warp's own, replacing the mode's even
     * with the setting on, and was documented as Unreal's rule. It is not: Unreal warps the root
     * motion transform before the character applies it, so the warped rotation is the one
     * {@code CharacterMovementComponent.cpp:3048-3055} puts on top of an allowed
     * {@code PhysicsRotation}. The solver test below is the other half.
     */
    @Test
    void theMoveProposesItsTurnAsRootMotionWhetherOrNotAWarpIsSteeringIt() {
        // no rotation warp: the animation's own turn, which is none — so the move proposes a zero,
        // and the mode's turn is replaced by nothing unless the setting composes it
        LayeredMoveGroup group = lunge(SkewWarpModifier.builder()
                .warpTargetName("target")
                .warpRotation(false)
                .build());
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f));
        tick(group, 0.05f);
        assertTrue(out.hasAngularVelocity, "Unreal's default: the animation owns the facing while it plays");
        assertEquals(0f, out.angularYaw, EPS);
        assertTrue(out.angularIsRootMotion);

        settings.characterMovement().allowTurnDuringRootMotion = true;
        tick(group, 0.05f);
        assertTrue(out.hasAngularVelocity, "the setting is the mixer's, not the move's");
        assertTrue(out.angularIsRootMotion, "and it is this flag that lets the mixer compose the stick's turn");

        // a rotation warp: a real turn, and still root motion
        LayeredMoveGroup facing = lunge(SkewWarpModifier.builder()
                .warpTargetName("target")
                .rotationType(WarpRotationType.FACING)
                .build());
        env.position.zero();
        env.warpTargets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 8f));
        tick(facing, 0.05f);
        assertTrue(out.hasAngularVelocity);
        assertTrue(out.angularYaw != 0f, "turning toward the target: " + out.angularYaw);
        assertTrue(out.angularIsRootMotion, "a warped rotation is still the root motion's");
    }

    @Test
    void aFacingWarpTurnsTheBodyToFaceTheTargetByTheWindowsEnd() {
        LayeredMoveGroup group = standingFacingWarp(env);
        state.yaw = 180f;
        for (int i = 0; i < 20; i++) {
            tick(group, 0.05f);
        }
        assertEquals(
                0f,
                Math.abs(com.lowdragmc.entitystudio.core.warp.WarpMath.wrapDeg(state.yaw)),
                0.05f,
                "facing +z is yaw 0; it was 180");
    }

    /**
     * A clip that stands still with a facing warp over all of it, toward a target due +z of the
     * origin — so the body stays put and "facing the target" is one angle, yaw 0.
     */
    private static LayeredMoveGroup standingFacingWarp(MoveEnv where) {
        Clip still = WarpFixtures.travel("still", 1f, 0f, 0f, 0f);
        Montage montage = WarpFixtures.montage(
                new NotifyEvent[] {
                    WarpFixtures.window(
                            1,
                            0f,
                            1f,
                            SkewWarpModifier.builder()
                                    .warpTargetName("target")
                                    .rotationType(WarpRotationType.FACING)
                                    .warpTranslation(false)
                                    .build())
                },
                still);
        where.assets = library(montage, still);
        where.warpTargets.addOrUpdate(WarpTarget.at("target", 0f, 0f, 20f));
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        return group;
    }

    @Test
    void theWarpingStateTravelsWithTheMoveAndCopiesDeep() {
        LayeredMoveGroup group =
                lunge(SkewWarpModifier.builder().warpTargetName("target").build());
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
        MoveEnv otherEnv = new MoveEnv();
        otherEnv.copyFrom(env);
        MoveState otherState = new MoveState();
        otherState.copyFrom(state);
        for (int i = 0; i < 14; i++) {
            tick(group, 0.05f);
            tick(decoded, otherState, otherEnv, 0.05f);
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

    /** Asked to face {@code yaw}, and pushing forward so the mode has something to do. */
    private static MoveInput facing(float yaw) {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        Orientation.forward(yaw, 0f, input.orientationIntent);
        return input;
    }

    /** A body standing under {@link #standingFacingWarp}, facing away from the target. */
    private static MoveState standingUnderTheWarp(MoveEnv where) {
        MoveState body = new MoveState();
        body.modeId = MovementModes.WALKING;
        body.yaw = 180f;
        body.layered.add(standingFacingWarp(where).moves().getFirst());
        return body;
    }

    /**
     * ⭐⭐⭐ <b>Through the real solver: an allowed stick composes with a rotation warp, and the warp
     * still arrives.</b>
     *
     * <p>Three bodies under the same facing warp. With the setting off, a stick pulling toward 90°
     * changes nothing — the montage owns the facing, warp and all. With it on, the stick's turn goes
     * on top of the warp's, so mid-window the body stands somewhere else than the one nobody
     * steers; and that one, with no stick at all, ends the window facing the target.
     *
     * <p>⚠️ The unsteered body is the control for both claims: "the yaw moved" is also what a warp
     * that turned the body on its own reports, and only a body under the same warp without the
     * stick tells the two apart.
     */
    @Test
    void inTheSolverAnAllowedStickComposesWithARotationWarpAndTheWarpStillArrives() {
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        SharedSettings allowing = SharedSettings.defaults();
        allowing.characterMovement().allowTurnDuringRootMotion = true;

        MoveEnv unsteeredEnv = new MoveEnv();
        MoveState unsteered = standingUnderTheWarp(unsteeredEnv);
        MoveEnv lockedEnv = new MoveEnv();
        MoveState locked = standingUnderTheWarp(lockedEnv);
        MoveEnv steeredEnv = new MoveEnv();
        MoveState steered = standingUnderTheWarp(steeredEnv);
        MoveSolver.Scratch unsteeredScratch = new MoveSolver.Scratch();
        MoveSolver.Scratch lockedScratch = new MoveSolver.Scratch();
        MoveSolver.Scratch steeredScratch = new MoveSolver.Scratch();
        for (int tick = 0; tick < 10; tick++) {
            MoveSolver.step(unsteered, new MoveInput(), unsteeredEnv, allowing, modes, new OpenAir(), unsteeredScratch);
            MoveSolver.step(locked, facing(90f), lockedEnv, settings, modes, new OpenAir(), lockedScratch);
            MoveSolver.step(steered, facing(90f), steeredEnv, allowing, modes, new OpenAir(), steeredScratch);
        }
        float lockedApart = Math.abs(MovementUtils.wrapDegrees(locked.yaw - unsteered.yaw));
        float steeredApart = Math.abs(MovementUtils.wrapDegrees(steered.yaw - unsteered.yaw));
        assertEquals(0f, lockedApart, EPS, "the setting off: the stick is replaced by the warp's turn");
        assertTrue(
                steeredApart > 5f,
                "the setting on: the stick's turn went on top of the warp's, got " + steeredApart + " apart");

        for (int tick = 10; tick < 20; tick++) {
            MoveSolver.step(unsteered, new MoveInput(), unsteeredEnv, allowing, modes, new OpenAir(), unsteeredScratch);
        }
        assertEquals(
                0f,
                Math.abs(MovementUtils.wrapDegrees(unsteered.yaw)),
                0.05f,
                "and the warp still lands the facing on the target, from 180: " + unsteered.yaw);
    }

    /**
     * ⚠️⚠️⚠️ <b>The same for the camera, which was once a different path and the one that was
     * wrong.</b>
     *
     * <p>The camera's pull used to be a constraint the solver applied <b>after</b> the turn, every
     * slice, unconditionally — so the body was pulled back toward the camera every tick of a montage
     * that is documented to own the facing, and a rotation warp could never arrive: with a leash of
     * 50 it landed 40° short for ever, and at 0 the warp was a <b>silent no-op</b>. The leash is a
     * mode's turn generator now ({@link LeashedTurnGenerator}), so it is the mode's turn and the
     * mixer's rules apply to it like any other; this keeps it that way.
     *
     * <p>Both leash values are checked because 0 is not an extreme of that bug, it is a different
     * shape of it: at 50 the warp was clamped, at 0 it was erased.
     */
    @Test
    void inTheSolverTheCameraCannotTurnTheBodyDuringAMontageEither() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[0], clip);
        MoveEnv air = new MoveEnv();
        air.assets = library(montage, clip);
        MoveInput looking = new MoveInput();
        looking.set(MoveFlags.LOOK, true);
        looking.controlYaw = 0f; // the camera faces +z; the body starts facing −z, 180° away

        for (float leash : new float[] {50f, 0f}) {
            MoveState committed = new MoveState();
            committed.modeId = MovementModes.WALKING;
            committed.yaw = 180f;
            committed.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
            ModeTable modes = leashed(leash);
            MoveSolver.Scratch scratch = new MoveSolver.Scratch();
            for (int tick = 0; tick < 10; tick++) {
                MoveSolver.step(committed, looking, air, settings, modes, new OpenAir(), scratch);
            }
            assertEquals(
                    180f,
                    Math.abs(committed.yaw),
                    EPS,
                    "the montage owns the facing whatever the leash is, and this one is " + leash);
        }

        // and with the setting on, the leash is in charge again — at 0 the body is the camera
        MoveState free = new MoveState();
        free.modeId = MovementModes.WALKING;
        free.yaw = 180f;
        free.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, montage, 1f));
        SharedSettings allowing = SharedSettings.defaults();
        allowing.characterMovement().allowTurnDuringRootMotion = true;
        MoveSolver.step(free, looking, air, allowing, leashed(0f), new OpenAir(), new MoveSolver.Scratch());
        assertEquals(
                0f,
                Math.abs(MovementUtils.wrapDegrees(free.yaw)),
                EPS,
                "turning allowed and no leash: the body is where the camera is");
    }

    /** A walking mode that turns with a {@link LeashedTurnGenerator} of {@code degrees}. */
    private static ModeTable leashed(float degrees) {
        LeashedTurnGenerator leash = new LeashedTurnGenerator();
        leash.leashDegrees = degrees;
        WalkingMode walking = new WalkingMode();
        walking.setTurnGenerator(leash);
        return new ModeTable().put(walking).starting(MovementModes.WALKING);
    }
}
