package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Root motion semantics (design doc 05 §4): the delta math across loop wraps, the weighted blend
 * across a graph, and what each {@link RootMotionMode} does to the pose and to the owner.
 */
public class RootMotionTest {

    private static final int ROOT = 0;
    private static final float EPS = 1e-3f;

    /**
     * A 1s clip whose root walks {@code distance} along +Z, already in the shape the importer
     * produces: the pose track is pinned in place, the travel lives in the root motion track.
     */
    private static Clip walker(String name, float distance, boolean loop) {
        Track inPlace = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 0
                });
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 0, 0, distance
        });
        return new Clip(name, 1f, loop, new Track[] {inPlace}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
    }

    private static AnimGraphInstance instance(IRGraph ir, RootMotionMode mode, Clip... clips) {
        CompileResult result = AnimGraphCompiler.compile(ir.withRootMotionMode(mode));
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        return AnimGraphBinding.bind(result.graph(), skeleton3(), resolver(clips))
                .newInstance();
    }

    /** One player driving Output Pose. */
    private static IRGraph singlePlayer(String clip) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", clip));
        g.wire(player, "pose", out, "result");
        return g.build();
    }

    private static float[] step(AnimGraphInstance instance, float dt) {
        instance.update(dt);
        float[] delta = new float[4];
        instance.consumeRootMotion(delta);
        return delta;
    }

    // ---- delta math

    /** A frame that crosses the loop seam must report one lap's worth of travel, not a jump back. */
    @Test
    void loopWrapProducesNoSpike() {
        AnimGraphInstance instance = instance(
                singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, offered(walker("walk", 2f, true)));
        instance.update(0f);
        instance.consumeRootMotion(new float[4]);

        float travelled = 0f;
        for (int i = 0; i < 30; i++) { // 3 laps at 0.1s a frame
            float[] delta = step(instance, 0.1f);
            assertTrue(delta[2] >= 0f && delta[2] < 0.5f, "frame " + i + " reported a spike: " + delta[2]);
            travelled += delta[2];
        }
        assertEquals(6f, travelled, EPS, "three laps of a 2-unit cycle");
    }

    /** Yaw crossing the ±π seam is a small turn, not a full revolution backwards. */
    @Test
    void yawDeltaTakesTheShortestArc() {
        // rotates through 180°+ so the sampled yaw crosses the atan2 seam
        Track yaw = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 1, 0, (float) Math.sin(Math.PI * 0.45), 0, (float) Math.cos(Math.PI * 0.45)
        });
        Track position = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 0
                });
        RootMotionTrack motion = new RootMotionTrack(position, yaw, 1f);

        float total = 0f;
        for (int i = 0; i < 10; i++) {
            total += motion.deltaYawBetween(i * 0.1f, (i + 1) * 0.1f, false);
        }
        assertEquals(Math.PI * 0.9, total, 1e-2, "a 162° turn, accumulated in ten steps");
    }

    /**
     * A clip that turns as it travels is retraced in its own heading, across the loop's
     * seam as well. Whatever moves a body moves it by {@link RootMotionTrack#localDeltaBetween} in its
     * facing and turns it by {@link RootMotionTrack#deltaYawBetween}; that is Unreal's composition
     * (the extraction is relative, {@code UAnimSequence::ExtractRootMotionFromRange}), and it lays down the root's own
     * path, each lap starting where and how the last one ended.
     */
    @Test
    void aTurningLoopIsRetracedInItsOwnHeadingAcrossTheSeam() {
        // walks 2 along +Z while turning a quarter circle, every lap
        Track travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 2
                });
        float half = (float) Math.PI * 0.25f;
        Track turn = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 1, 0, (float) Math.sin(half), 0, (float) Math.cos(half)
        });
        RootMotionTrack motion = new RootMotionTrack(travel, turn, 1f);

        Vector3f body = new Vector3f();
        Vector3f arc = new Vector3f();
        float facing = 0f;
        for (int i = 0; i < 14; i++) { // 2.1 laps, in steps that straddle both seams
            float from = i * 0.15f;
            float to = from + 0.15f;
            body.add(motion.localDeltaBetween(from, to, true, new Vector3f()).rotateY(facing));
            arc.add(motion.deltaBetween(from, to, true, new Vector3f()).rotateY(facing));
            facing += motion.deltaYawBetween(from, to, true);
        }

        // lap one along +Z, lap two a quarter turn on along +X, then a tenth of lap three back along −Z
        assertEquals(2f, body.x, 1e-3f, "" + body);
        assertEquals(1.8f, body.z, 1e-3f, "" + body);
        assertEquals(Math.PI + motion.turnAt(0.1f), facing, 1e-3, "two laps' turn and a tenth of one");
        // the control: the clip's own space turned by the same facing is the arc this replaced
        assertTrue(arc.distance(body) > 1f, "the clip-space composition bends away: " + arc);
    }

    // ---- graph composition

    /** Two players under a Blend contribute in proportion to the pose they contribute. */
    @Test
    void blendedPlayersContributeByWeight() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0.25f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode slow = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "slow"));
        IRNode fast = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "fast"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(slow, "pose", blend, "a");
        g.wire(fast, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");

        AnimGraphInstance instance = instance(
                g.build(),
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                offered(walker("slow", 1f, true)),
                offered(walker("fast", 5f, true)));
        instance.update(0f);
        instance.consumeRootMotion(new float[4]);

        float[] delta = step(instance, 0.1f);
        // 0.75 × (1 × 0.1) + 0.25 × (5 × 0.1)
        assertEquals(0.75f * 0.1f + 0.25f * 0.5f, delta[2], EPS);
    }

    /** A branch below the relevancy threshold is never updated, so it cannot smuggle travel in. */
    @Test
    void prunedBranchContributesNothing() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode still = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "still"));
        IRNode moving = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "moving"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(still, "pose", blend, "a");
        g.wire(moving, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");

        AnimGraphInstance instance = instance(
                g.build(),
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                offered(walker("still", 100f, true)),
                offered(walker("moving", 1f, true)));
        instance.update(0f);
        instance.consumeRootMotion(new float[4]);

        float[] delta = step(instance, 0.1f);
        assertEquals(0.1f, delta[2], EPS, "only the fully-weighted player travels");
    }

    /** Draining is destructive: a host that updates twice before applying must not double-move. */
    @Test
    void consumingClearsTheAccumulator() {
        AnimGraphInstance instance = instance(
                singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, offered(walker("walk", 2f, true)));
        instance.update(0.1f);
        float[] first = new float[4];
        assertTrue(instance.consumeRootMotion(first));
        float[] second = new float[4];
        assertFalse(instance.consumeRootMotion(second), "already drained");
        assertEquals(0f, second[2], EPS);
    }

    // ---- the mode matrix

    @Test
    void everythingDrivesTheOwnerAndPlaysInPlace() {
        AnimGraphInstance instance = instance(
                singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, offered(walker("walk", 2f, true)));
        instance.update(0f);
        instance.consumeRootMotion(new float[4]);

        float[] delta = step(instance, 0.5f);
        assertEquals(1f, delta[2], EPS, "half a lap of a 2-unit cycle drives the owner");
        assertEquals(0f, poseZ(instance), EPS, "and the pose stays on the spot");
    }

    /**
     * Only a clip whose own Enable Root Motion is on, as Unreal extracts only from a sequence with
     * {@code bEnableRootMotion} ({@code AnimSequence.cpp:1550}) whatever the mode. It used to drive the owner too.
     */
    @Test
    void everythingLeavesAClipWithoutEnableRootMotionOut() {
        AnimGraphInstance instance =
                instance(singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, walker("walk", 2f, true));
        instance.update(0f);
        instance.consumeRootMotion(new float[4]);

        instance.update(0.5f);
        float[] seen = new float[4];
        instance.peekRootMotion(seen);
        assertEquals(0f, seen[2], EPS, "no travel handed to the graph");
        float[] taken = new float[4];
        assertFalse(instance.consumeRootMotion(taken), "nor to the owner");
        assertEquals(0f, taken[2], EPS);
    }

    private static Clip offered(Clip clip) {
        return clip.withRootMotionEnabled(true);
    }

    @Test
    void ignoreMovesNothingAtAll() {
        AnimGraphInstance instance =
                instance(singlePlayer("walk"), RootMotionMode.IGNORE_ROOT_MOTION, offered(walker("walk", 2f, true)));
        float[] delta = step(instance, 0.5f);
        assertEquals(0f, delta[2], EPS, "owner untouched");
        assertEquals(0f, poseZ(instance), EPS, "pose on the spot");
    }

    /**
     * Whether the travel leaves the pose is the clip's own Enable Root Motion too, as Unreal resets the root only when
     * it extracts and the sequence enables root motion ({@code AnimSequence.cpp:1862}): under the two modes that take
     * travel, a clip without it walks off in the pose and moves no owner. It used to stay on the spot.
     */
    @Test
    void underTheModesThatTakeTravelAClipWithoutEnableRootMotionWalksInThePose() {
        for (RootMotionMode mode :
                new RootMotionMode[] {RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, RootMotionMode.IGNORE_ROOT_MOTION}) {
            AnimGraphInstance instance = instance(singlePlayer("walk"), mode, walker("walk", 2f, true));
            float[] delta = step(instance, 0.5f);
            assertEquals(0f, delta[2], EPS, mode + ": owner untouched");
            assertEquals(1f, poseZ(instance), EPS, mode + ": half a lap of travel, in the pose");
        }
    }

    /**
     * An editor preview playing in place holds every root, whatever the mode and the flag, and changes nothing else:
     * the graph still hands on the travel of a clip that offers it.
     */
    @Test
    void anInstanceHoldingItsRootsPlaysEveryClipOnTheSpot() {
        for (boolean offered : new boolean[] {false, true}) {
            Clip walk = offered ? offered(walker("walk", 2f, true)) : walker("walk", 2f, true);
            AnimGraphInstance instance =
                    instance(singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, walk);
            instance.setRootsHeldInPlace(true);
            instance.update(0.5f);
            float[] seen = new float[4];
            instance.peekRootMotion(seen);
            assertEquals(offered ? 1f : 0f, seen[2], EPS, "offered " + offered + ": the graph's travel, as ever");
            assertEquals(0f, poseZ(instance), EPS, "offered " + offered + ": the pose on the spot");
        }
    }

    /** And under the default nothing changes: every graph-played clip keeps its travel in the pose, flag or not. */
    @Test
    void underMontagesOnlyTheFlagDoesNotTakeTheTravelOutOfThePose() {
        AnimGraphInstance instance = instance(
                singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, offered(walker("walk", 2f, true)));
        step(instance, 0.5f);
        assertEquals(1f, poseZ(instance), EPS);
    }

    @Test
    void noExtractionPutsTheTravelBackInThePose() {
        AnimGraphInstance instance =
                instance(singlePlayer("walk"), RootMotionMode.NO_ROOT_MOTION_EXTRACTION, walker("walk", 2f, true));
        float[] delta = step(instance, 0.5f);
        assertEquals(0f, delta[2], EPS, "owner untouched");
        assertEquals(1f, poseZ(instance), EPS, "the root bone animates as authored");
    }

    /** The default: a clip the graph plays is not a montage, so it is no source and the pose keeps the travel. */
    @Test
    void montagesOnlyBehavesLikeNoExtractionForGraphAnimations() {
        AnimGraphInstance instance =
                instance(singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, walker("walk", 2f, true));
        float[] delta = step(instance, 0.5f);
        assertEquals(0f, delta[2], EPS);
        assertEquals(1f, poseZ(instance), EPS);
    }

    /**
     * Montages Only keeps the travel from the owner, not from the graph: the nodes that warp the pose by it read it
     * ({@link AnimGraphInstance#peekRootMotion}) as Unreal's read the root motion attribute every sequence with root
     * motion enabled samples, whatever the mode ({@code HasRootMotion}, in {@code UAnimSequence::GetAnimationPose}).
     * A clip that leaves Enable Root Motion off hands it nothing, as Unreal's does not.
     */
    @Test
    void montagesOnlyStillHandsTheTravelToTheGraph() {
        AnimGraphInstance instance = instance(
                singlePlayer("walk"),
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                walker("walk", 2f, true).withRootMotionEnabled(true));
        instance.update(0f);
        instance.update(0.5f);
        float[] seen = new float[4];
        instance.peekRootMotion(seen);
        assertEquals(1f, seen[2], EPS, "half a lap, there for the nodes");
        float[] taken = new float[4];
        assertFalse(instance.consumeRootMotion(taken), "and none of it for the owner");
        assertEquals(0f, taken[2], EPS);

        AnimGraphInstance off =
                instance(singlePlayer("walk"), RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, walker("walk", 2f, true));
        off.update(0f);
        off.update(0.5f);
        off.peekRootMotion(seen);
        assertEquals(0f, seen[2], EPS, "a clip with root motion off hands the graph nothing");
    }

    /**
     * A looping clip played Once and held at its end keeps its last frame's travel in the
     * pose — the frame the pose itself is sampled at. Put back at the clip's own wrap, the end read as
     * its first frame and the root jumped back to where the clip began: every Once jump and landing
     * state dropped its hips back to the start the moment it finished.
     */
    @Test
    void aLoopingClipHeldAtItsEndByAOncePlayerKeepsItsLastFramesTravel() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk", "loop", "Once"));
        g.wire(player, "pose", out, "result");
        AnimGraphInstance instance =
                instance(g.build(), RootMotionMode.NO_ROOT_MOTION_EXTRACTION, walker("walk", 2f, true));
        step(instance, 1.5f); // past the end: a Once player holds there
        assertEquals(2f, poseZ(instance), 2e-3f, "the root stays where the clip ended");
    }

    // ---- Force Root Lock

    /**
     * The default mode plays a graph animation's root as authored — so a clip authored travelling
     * walks off its body and snaps back each lap ({@link #montagesOnlyBehavesLikeNoExtractionForGraphAnimations}).
     * Locked, it plays on the spot, as Unreal's {@code bForceRootLock} does.
     */
    @Test
    void aForceLockedClipPlaysOnTheSpotUnderMontagesOnly() {
        AnimGraphInstance instance = instance(
                singlePlayer("walk"),
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                walker("walk", 2f, true).withForceRootLock(true));
        float[] delta = step(instance, 0.5f);
        assertEquals(0f, delta[2], EPS, "owner untouched");
        assertEquals(0f, poseZ(instance), EPS, "the root held at its first frame");
    }

    /**
     * The lock is the pose's: a mode that takes the travel still takes it — and the climb the pose kept is held as
     * well, which taking the travel alone does not do.
     */
    @Test
    void aForceLockedClipStillDrivesTheOwnerWhenItsTravelIsTaken() {
        AnimGraphInstance free =
                instance(singlePlayer("jump"), RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, offered(jumper("jump")));
        step(free, 0.5f);
        assertEquals(1f, poseY(free), EPS, "the control: taken but unlocked, the pose still climbs");

        AnimGraphInstance instance = instance(
                singlePlayer("jump"),
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                offered(jumper("jump")).withForceRootLock(true));
        instance.update(0f);
        instance.consumeRootMotion(new float[4]);
        float[] delta = step(instance, 0.5f);
        assertEquals(1f, delta[2], EPS, "half the travel drives the owner");
        assertEquals(0f, poseY(instance), EPS, "and the climb is held");
    }

    /**
     * Held in model space: a Mixamo-shaped rig hangs its hips under a Z-up armature a hundredth the size,
     * so the hips' own Z is the model's height. The lock reads and writes the height through the same basis the
     * import lifted it in — along the joint's own Y it would hold the wrong axis and leave the climb.
     */
    @Test
    void theLockHoldsTheHeightInModelSpaceUnderATurnedScaledParent() {
        LocalPose bind = new LocalPose(2);
        // a quarter turn about X, −90°: the hips' +Z is the model's +Y
        float half = (float) (-Math.PI / 4);
        bind.setRotation(0, (float) Math.sin(half), 0f, 0f, (float) Math.cos(half));
        bind.setScale(0, 0.01f, 0.01f, 0.01f);
        Skeleton rig = new Skeleton(new Joint[] {new Joint("armature", -1), new Joint("hips", 0)}, bind);
        // the climb left in the pose — 200 along the hips' Z, two up in the model — and the travel lifted, flat
        Track inPose = new Track(
                "hips", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 200
                });
        Track travel = new Track(
                "hips", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 0
                });
        Clip climb =
                new Clip("climb", 1f, false, new Track[] {inPose}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));

        assertEquals(1f, hipsHeight(rig, climb), EPS, "the control: unlocked, half way up");
        assertEquals(0f, hipsHeight(rig, climb.withForceRootLock(true)), EPS, "locked, where the first frame has it");
    }

    /** The hips' model-space height half way through {@code clip}, played under the default mode on {@code rig}. */
    private static float hipsHeight(Skeleton rig, Clip clip) {
        CompileResult result = AnimGraphCompiler.compile(
                singlePlayer(clip.name()).withRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY));
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        AnimGraphInstance instance =
                AnimGraphBinding.bind(result.graph(), rig, resolver(clip)).newInstance();
        instance.update(0.5f);
        LocalPose pose = new LocalPose(2);
        instance.evaluate(pose);
        ModelPose model = new ModelPose(2);
        model.computeFrom(rig, pose);
        return model.matrix(1).getTranslation(new Vector3f()).y;
    }

    /**
     * The height too — the one part a source that keeps the height in the pose
     * ({@code ImportSettings.extractVerticalRootMotion} off) still moves on the root: a jump authored
     * lifting its hips two blocks. Unreal's lock holds the whole translation.
     */
    @Test
    void aForceLockedClipHoldsTheHeightItsPoseKept() {
        AnimGraphInstance free =
                instance(singlePlayer("jump"), RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, jumper("jump"));
        step(free, 0.5f);
        assertEquals(1f, poseY(free), EPS, "the control: unlocked, the hips are half way up");

        AnimGraphInstance locked = instance(
                singlePlayer("jump"),
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                jumper("jump").withForceRootLock(true));
        step(locked, 0.5f);
        assertEquals(0f, poseY(locked), EPS, "locked, they stay where the first frame has them");
        assertEquals(0f, poseZ(locked), EPS, "and so does the travel");
    }

    /**
     * A 1s clip that lifts its root 2 up while travelling 2 along +Z, in the shape an import that keeps
     * the height produces: the travel lifted (at a constant height), the climb left in the pose.
     */
    private static Clip jumper(String name) {
        Track inPose = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 2, 0
                });
        Track travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 2
                });
        return new Clip(name, 1f, false, new Track[] {inPose}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
    }

    private static float poseZ(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tz(ROOT);
    }

    private static float poseY(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.ty(ROOT);
    }
}
