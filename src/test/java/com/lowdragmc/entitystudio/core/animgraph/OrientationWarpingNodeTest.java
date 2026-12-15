package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OrientationWarpingNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Orientation Warping through the compiler, on the shape the node is written for: a root with a
 * spine of two bones above it and an IK foot root with two feet beside it.
 *
 * <p>Every test reads a bone's forward (its −Z in component space, which is forward for every
 * model this project imports) and its position, because those are the two things the node trades
 * against each other: the lower body turns and the upper body does not.
 */
class OrientationWarpingNodeTest {

    private static final float EPS = 2e-3f;
    private static final float DT = 1f / 60f;
    /** cos/sin 45°, for a half-applied quarter turn. */
    private static final float R2 = (float) Math.sqrt(0.5);

    private static final float SIN60 = (float) Math.sin(Math.toRadians(60));
    private static final float COS60 = (float) Math.cos(Math.toRadians(60));
    private static final String ANGLE_VAR = "Angle";
    private static final VarType CLIP_REF = VarType.reference("test:warp_clip", "Clip", String.class, 0);

    @Test
    void theRootTurnsAndTheSpineTurnsItBackSoTheChestStillFacesForward() {
        Graph g = new Graph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        ModelPose pose = g.pose();

        // the whole turn went to the body: the root is round by 90°, facing the rig's +X — which is
        // the body's RIGHT, because +90 means "travelling to the right" (see the convention test)
        assertVector(1f, 0f, 0f, g.forward(pose, "root"), "the root turned a quarter");
        // …and the spine gave every degree of it back, so the chest looks where it always did
        assertVector(0f, 0f, -1f, g.forward(pose, "chest"), "the chest still faces forward");
        assertVector(0f, 0f, -1f, g.forward(pose, "spine_02"), "and so does the top of the spine");
    }

    /**
     * Which way round. Every other test here says how far the bones turn; this one says
     * which side they turn to, and it is the only one that can fail when the sign is wrong — the
     * mistake that looks, from behind, exactly like a warp that works.
     *
     * <p>The expected direction is derived, not copied out of the solver: {@code Calculate
     * Direction} and Unreal both report a positive angle when the body is travelling to its right,
     * and this project's own {@link Orientation#right} says a body's right is −X in the world. A rig
     * is authored facing the other way — {@code MODEL_HALF_TURN} is applied by {@code PrefabInstance}
     * before the body's rotation — so the same physical direction is +X in the pose this node
     * writes. Read it back from the node instead and the test would agree with whatever it does.
     *
     * <p>Unreal gets this free: it is left-handed with Z up, so a positive rotation about its up
     * axis already carries forward towards right. Ours is right-handed with Y up, where the same
     * positive rotation goes the other way.
     */
    @Test
    void aPositiveAngleTurnsTheLowerBodyToTheBodysRightTheWayCalculateDirectionMeansIt() {
        Vector3f rightInTheRig = Orientation.right(0f, 0f, 0f, new Vector3f())
                .rotateY((float) -Math.toRadians(MontageRootMotion.MODEL_HALF_TURN));

        Graph right = new Graph();
        right.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        assertVector(
                rightInTheRig.x,
                rightInTheRig.y,
                rightInTheRig.z,
                right.forward(right.pose(), "ik_foot_root"),
                "travelling to the right, the lower body ends up on the body's right");

        Graph left = new Graph();
        left.warp(Map.of("pin.orientationAngle", -90f, "distributedBoneOrientationAlpha", 1f));
        assertVector(
                -rightInTheRig.x,
                -rightInTheRig.y,
                -rightInTheRig.z,
                left.forward(left.pose(), "ik_foot_root"),
                "and travelling to the left it ends up on the left");
    }

    @Test
    void oneWholeTurnIsSharedAlongTheSpineHoweverLongItIs() {
        // two bones take half each; the first is half way round, which is the only way to see that
        // the sharing happened rather than the last bone doing all of it
        Graph g = new Graph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        ModelPose pose = g.pose();
        assertVector(R2, 0f, -R2, g.forward(pose, "spine_01"), "half of the counter-turn, at the first bone");

        // and on three, where the shares are a third each and the middle bone is the only place
        // the arithmetic can go wrong: 60° / 30° / 0, not 60° / 20° / 0
        LongSpineGraph three = new LongSpineGraph();
        three.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        ModelPose longer = three.pose();
        assertVector(SIN60, 0f, -COS60, three.forward(longer, "spine_01"), "a third given back");
        assertVector(COS60, 0f, -SIN60, three.forward(longer, "spine_02"), "two thirds given back");
        assertVector(0f, 0f, -1f, three.forward(longer, "spine_03"), "and the last one gives back the rest");
        assertVector(0f, 0f, -1f, three.forward(longer, "chest"), "so the chest never moved");
        assertVector(
                1f,
                0f,
                0f,
                three.forward(longer, "ik_foot_root"),
                "while the lower body is still round by the whole angle");
    }

    /**
     * Each branch of a Y-shaped spine gives back a whole turn of its own — what
     * {@code shareSpineWeights} means by dividing per chain rather than per array. The second branch
     * is the one that can go wrong: a running total carried over from the first leaves it flat, with
     * its tip still carrying the hips' turn and nothing above it to notice.
     */
    @Test
    void eachBranchOfAYShapedSpineCountersTheTurnOnceOnItsOwn() {
        YSpineGraph g = new YSpineGraph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        ModelPose pose = g.pose();
        assertVector(R2, 0f, -R2, g.forward(pose, "left_01"), "the first branch gives back half");
        assertVector(0f, 0f, -1f, g.forward(pose, "left_02"), "and the rest at its tip");
        assertVector(
                R2,
                0f,
                -R2,
                g.forward(pose, "right_01"),
                "the second branch starts its own share over rather than inheriting the first's");
        assertVector(0f, 0f, -1f, g.forward(pose, "right_02"), "and ends flat too");
    }

    /**
     * The property that is easy to get backwards (it once was here): the IK foot root ends up turned
     * by the whole angle at every split, not by {@code 1 − alpha} of it. Unreal turns the root
     * by {@code alpha} — which carries the foot root with it — and then turns the foot root again by
     * {@code 1 − alpha}, so the two always add to one. The split decides where the turn comes
     * from (rotating the body and unwinding the spine, or rotating the IK chain alone), never how
     * far the lower body ends up round. It has to be all of it: that is what "the feet face the way
     * the character is travelling" means.
     */
    @Test
    void theLowerBodyEndsOnTheTravelDirectionWhateverTheSplit() {
        for (float alpha : new float[] {0f, 0.5f, 1f}) {
            Graph g = new Graph();
            g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", alpha));
            ModelPose pose = g.pose();
            assertVector(
                    1f,
                    0f,
                    0f,
                    g.forward(pose, "ik_foot_root"),
                    "at alpha " + alpha + " the foot root is round by the whole 90°");
            assertVector(0f, 0f, -1f, g.forward(pose, "chest"), "at alpha " + alpha + " the chest still faces forward");
        }
    }

    /**
     * The other half of the same trap: an IK foot is counter-turned by the IK foot root's
     * share only, not by the whole angle. Unreal's comment says why — "these match the root
     * orientation, so don't rotate them, just preserve root rotation" — so a foot follows the body
     * turning (which is the character turning) and ignores the extra turn given to the IK chain
     * alone. What comes out is a foot turned by {@code alpha × angle}: all of it when the body did
     * the work, none of it when the IK chain did.
     */
    @Test
    void anIkFootFollowsTheBodyAndIgnoresTheIkChainsOwnTurn() {
        Graph none = new Graph();
        none.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0f));
        assertVector(
                0f,
                0f,
                -1f,
                none.forward(none.pose(), "ik_foot_l"),
                "the body never turned, so the foot did not either");

        Graph half = new Graph();
        half.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0.5f));
        assertVector(
                R2,
                0f,
                -R2,
                half.forward(half.pose(), "ik_foot_l"),
                "half the turn was the body's, so the foot came half way round with it");

        Graph all = new Graph();
        all.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        assertVector(
                1f,
                0f,
                0f,
                all.forward(all.pose(), "ik_foot_l"),
                "all of it was the body's, so the foot came all the way round");
    }

    @Test
    void theAlphaDecidesWhichBonesMoveToGetThere() {
        Graph body = new Graph();
        body.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        assertVector(
                1f,
                0f,
                0f,
                body.forward(body.pose(), "root"),
                "all of it on the body: the root turns and the spine unwinds");

        Graph feet = new Graph();
        feet.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0f));
        assertVector(
                0f,
                0f,
                -1f,
                feet.forward(feet.pose(), "root"),
                "none of it on the body: the root never moves and only the IK chain turns");

        // The gate: both ends produce the same lower body, so without this the pair above could
        // be two spellings of one behaviour. The bone that tells them apart is the root.
        Graph half = new Graph();
        half.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0.5f));
        assertVector(
                R2, 0f, -R2, half.forward(half.pose(), "root"), "half of it on the body puts the root half way round");
    }

    /**
     * The same split, wired: Unreal's {@code DistributedBoneOrientationAlpha} is
     * {@code PinHiddenByDefault}, and a pinned one reads the variable every update, over whatever the
     * option says — here 0, which would leave the root where it is.
     */
    @Test
    void aWiredAlphaIsReadFromTheVariableEachUpdate() {
        Graph g = new Graph();
        g.g.var("Split", VarType.FLOAT, 1f);
        IRNode split = g.g.add(NodeTypeIds.VAR_GET, opts("var", "Split"));
        IRNode warp = g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0f));
        g.g.wire(split, "out", warp, "distributedBoneOrientationAlpha");
        assertVector(1f, 0f, 0f, g.forward(g.pose(), "root"), "the variable's 1, not the option's 0");

        g.instance.setFloat(g.instance.paramIndex("Split"), 0.5f);
        assertVector(R2, 0f, -R2, g.forward(g.pose(), "root"), "and the next update follows it to 0.5");
    }

    /**
     * The node does nothing without a spine bone, an IK foot root and an IK foot; with only the spine filled (all a rig
     * without IK bones can give it) the compile says which of the other two is missing.
     */
    @Test
    void aWarpMissingWhatItNeedsIsWarnedAboutAtCompile() {
        GB spineOnly = new GB(IRGraph.ANIMGRAPH);
        IRNode out = spineOnly.add(NodeTypeIds.OUTPUT_POSE);
        IRNode play = spineOnly.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode warp = spineOnly.add(NodeTypeIds.ORIENTATION_WARPING, opts("spineBones", "bone=spine_01"));
        spineOnly.wire(play, "pose", warp, "source");
        spineOnly.wire(warp, "pose", out, "result");
        List<String> warned = AnimGraphCompiler.compile(spineOnly.build()).report().messages().stream()
                .filter(m -> m.severity() == CompileMessage.Severity.WARNING)
                .map(CompileMessage::text)
                .toList();
        assertTrue(warned.contains("no IK foot root bone: the node does nothing"), () -> "warned: " + warned);
        assertTrue(warned.contains("no IK foot bones: the node does nothing"), () -> "warned: " + warned);
        assertFalse(warned.contains("no spine bones: the node does nothing"), () -> "warned: " + warned);

        GB whole = new GB(IRGraph.ANIMGRAPH);
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("spineBones", "bone=spine_01");
        all.put("ikFootRootBone", "ik_foot_root");
        all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
        IRNode out2 = whole.add(NodeTypeIds.OUTPUT_POSE);
        IRNode play2 = whole.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode warp2 = whole.add(NodeTypeIds.ORIENTATION_WARPING, all);
        whole.wire(play2, "pose", warp2, "source");
        whole.wire(warp2, "pose", out2, "result");
        List<String> none = AnimGraphCompiler.compile(whole.build()).report().messages().stream()
                .map(CompileMessage::text)
                .filter(text -> text.endsWith("the node does nothing"))
                .toList();
        assertTrue(none.isEmpty(), () -> "warned: " + none);
    }

    /**
     * Unreal's {@code CurrentAnimAsset} is a pin, and here it takes the same thing a Sequence
     * Player's clip pin does — a Clip variable, read as a reference lane — and refuses anything else
     * rather than compiling a warp that silently never looks ahead.
     */
    @Test
    void theCurrentClipPinTakesAClipVariableAndNothingElse() {
        GB byVariable = new GB(IRGraph.ANIMGRAPH);
        byVariable.varRef("Playing", CLIP_REF);
        IRNode out = byVariable.add(NodeTypeIds.OUTPUT_POSE);
        IRNode play = byVariable.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode warp = byVariable.add(NodeTypeIds.ORIENTATION_WARPING, opts("spineBones", "bone=spine_01"));
        IRNode playing = byVariable.add(NodeTypeIds.VAR_GET, opts("var", "Playing"));
        byVariable.wire(play, "pose", warp, "source");
        byVariable.wire(playing, "out", warp, "currentClip");
        byVariable.wire(warp, "pose", out, "result");
        CompileResult wired = AnimGraphCompiler.compile(byVariable.build());
        assertTrue(
                wired.success(),
                () -> "a Clip variable is what the pin takes: " + wired.report().messages());

        GB byNumber = new GB(IRGraph.ANIMGRAPH);
        byNumber.var("Speed", VarType.FLOAT, 0f);
        IRNode out2 = byNumber.add(NodeTypeIds.OUTPUT_POSE);
        IRNode play2 = byNumber.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode warp2 = byNumber.add(NodeTypeIds.ORIENTATION_WARPING, opts("spineBones", "bone=spine_01"));
        IRNode speed = byNumber.add(NodeTypeIds.VAR_GET, opts("var", "Speed"));
        byNumber.wire(play2, "pose", warp2, "source");
        byNumber.wire(speed, "out", warp2, "currentClip");
        byNumber.wire(warp2, "pose", out2, "result");
        CompileResult refused = AnimGraphCompiler.compile(byNumber.build());
        assertFalse(refused.report().errors().isEmpty(), "a Float on the clip pin is reported, not ignored");
    }

    @Test
    void anAngleOfZeroOrAHalfTurnIsRefusedBeforeItTouchesTheRig() {
        for (float angle : new float[] {0f, 180f, -180f}) {
            Graph g = new Graph();
            g.warp(Map.of("pin.orientationAngle", angle, "distributedBoneOrientationAlpha", 1f));
            assertVector(
                    0f,
                    0f,
                    -1f,
                    g.forward(g.pose(), "root"),
                    "an angle of " + angle + " warps by nothing, as Unreal's IsInvalidWarpingAngleDegrees says");
        }
    }

    @Test
    void aSpineBoneTheRigHasNotStopsTheWholeNode() {
        Graph g = new Graph();
        g.warp(with(
                Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f),
                "spineBones",
                "bone=spine_01;bone=no_such_bone"));
        assertVector(
                0f,
                0f,
                -1f,
                g.forward(g.pose(), "root"),
                "one missing spine bone and the node does nothing — a turn it cannot give back is not half done");
    }

    /**
     * A root bone the rig has not is not the same as no root bone at all. Empty means
     * joint 0, which is what Unreal does and is right for a rig with one root; a misspelling, or a
     * bone renamed in the modelling tool, must not land on the same joint — on an export with
     * several top-level bones, joint 0 is a helper nobody is skinned to, so the node would report an
     * angle, answer {@code hasEvaluated()} and turn something invisible.
     */
    @Test
    void aRootBoneTheRigHasNotStopsTheNodeRatherThanTurningBoneZero() {
        Graph named = new Graph();
        named.warp(with(
                Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f),
                "rootBone",
                "no_such_bone"));
        assertVector(0f, 0f, -1f, named.forward(named.pose(), "root"), "a name the rig has not stops the node");
        assertVector(
                0f,
                0f,
                -1f,
                named.forward(named.pose(), "ik_foot_root"),
                "and stops it everywhere, not only on the root");

        Graph empty = new Graph();
        empty.warp(with(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f), "rootBone", ""));
        assertVector(
                1f,
                0f,
                0f,
                empty.forward(empty.pose(), "root"),
                "while an empty one still means joint 0, as Unreal has it");
    }

    @Test
    void withNoSpineAtAllItRefusesRatherThanSpinningTheCharacter() {
        Graph g = new Graph();
        g.warp(with(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f), "spineBones", ""));
        assertVector(0f, 0f, -1f, g.forward(g.pose(), "root"), "no spine, no warp");
    }

    @Test
    void theFirstFrameSnapsAndTheOnesAfterItInterpolate() {
        Graph g = new Graph();
        g.warpDrivenByVariable(Map.of("distributedBoneOrientationAlpha", 1f, "rotationInterpSpeed", 5f));
        g.setAngle(90f);
        g.pose();
        assertEquals(
                90f,
                g.node().bound(g.instance).appliedAngleDegrees(),
                0.5f,
                "the first update snaps: interpolating from an angle the node never had is a correction nobody asked for");

        // and once it is running, a change is travelled toward rather than jumped to
        g.setAngle(-90f);
        g.pose();
        float second = g.node().bound(g.instance).appliedAngleDegrees();
        assertTrue(
                second < 89f && second > -89f,
                "the second frame moved toward the new target without arriving: " + second);
        for (int i = 0; i < 400; i++) {
            g.pose();
        }
        assertEquals(
                -90f,
                g.node().bound(g.instance).appliedAngleDegrees(),
                1f,
                "and it does arrive, given the frames to do it in");
    }

    /**
     * A root turning while it travels straight on. Each step's travel is read in the heading the root had at its start,
     * so it swings back by the turn before it; with that turn taken back off the two steps agree, and there is nothing
     * to counter (Unreal's {@code PreviousRootMotionDeltaRotation.UnrotateVector}). Taken off the wrong way, the turn
     * is counted twice and drags the warp along with it.
     */
    @Test
    void aRootTurningAsItTravelsStraightOnIsNotCounteredByItsOwnTurn() {
        float[] applied = new float[2];
        for (int run = 0; run < 2; run++) {
            Graph g = new Graph();
            g.clip = turningAsItGoesStraightOn();
            g.warp(Map.of(
                    "mode",
                    "Graph",
                    "distributedBoneOrientationAlpha",
                    1f,
                    "targetTime",
                    0f,
                    "counterCompensateInterpolationByRootMotion",
                    run == 1));
            for (int i = 0; i < 20; i++) {
                g.pose();
            }
            applied[run] = g.node().bound(g.instance).appliedAngleDegrees();
        }
        assertEquals(applied[0], applied[1], 0.05f, "without and with the counter-compensation");
    }

    /**
     * A root whose travel swings to its right while it keeps its heading: the target follows the swing, and the
     * counter-compensation hands the swing to the applied angle at once rather than leaving a slow interpolator to
     * chase it. Handed through the wrong way, or not at all, the applied angle falls further behind.
     */
    @Test
    void aSwingInTheTravelIsHandedThroughTheWayTheTargetMoves() {
        float[] behind = new float[2];
        for (int run = 0; run < 2; run++) {
            Graph g = new Graph();
            g.clip = arcingRight();
            g.warp(Map.of(
                    "mode",
                    "Graph",
                    "distributedBoneOrientationAlpha",
                    1f,
                    "targetTime",
                    0f,
                    "rotationInterpSpeed",
                    2f,
                    "counterCompensateInterpolationByRootMotion",
                    run == 1));
            for (int i = 0; i < 20; i++) {
                g.pose();
            }
            var bound = g.node().bound(g.instance);
            behind[run] = Math.abs(bound.targetAngleDegrees() - bound.appliedAngleDegrees());
        }
        assertTrue(behind[0] > 5f, "the interpolator alone falls behind: " + behind[0]);
        assertTrue(behind[1] < behind[0] * 0.5f, "behind without " + behind[0] + ", with " + behind[1]);
    }

    /** A quarter circle of radius 3 in a second, the travel swinging from −Z to +X while the root does not turn. */
    private static Clip arcingRight() {
        int keys = 11;
        float[] times = new float[keys];
        float[] positions = new float[keys * 3];
        for (int i = 0; i < keys; i++) {
            float t = i / (keys - 1f);
            double theta = t * Math.PI / 2;
            times[i] = t;
            positions[i * 3] = (float) (3 - 3 * Math.cos(theta));
            positions[i * 3 + 2] = (float) (-3 * Math.sin(theta));
        }
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, times, positions);
        Track still = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 1, 0, 0, 0, 1
        });
        return new Clip("a", 1f, true, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, still, 1f))
                .withRootMotionEnabled(true);
    }

    /** Three units a second along the clip's −Z, the root turning 30° a second about +Y. */
    private static Clip turningAsItGoesStraightOn() {
        Track travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, -3
                });
        float half = (float) Math.toRadians(15);
        Track turn = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 1, 0, (float) Math.sin(half), 0, (float) Math.cos(half)
        });
        return new Clip("a", 1f, true, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, turn, 1f))
                .withRootMotionEnabled(true);
    }

    @Test
    void theInterpolationStepIsCappedByMaxCorrection() {
        Graph g = new Graph();
        g.warp(Map.of(
                "pin.orientationAngle",
                90f,
                "distributedBoneOrientationAlpha",
                1f,
                "rotationInterpSpeed",
                1000f,
                "maxCorrectionDegrees",
                30f));
        g.pose();
        float applied = g.node().bound(g.instance).appliedAngleDegrees();
        assertEquals(
                30f,
                Math.abs(applied),
                0.5f,
                "the total is clamped to the same number that clamps the step, as Unreal does it");
    }

    @Test
    void theAlphaIsNotAppliedTwice() {
        // The node deliberately does NOT scale its angle by the alpha, because this project's
        // base class blends the writes by it. If both did, a half-weight warp would come out at a
        // quarter.
        Graph full = new Graph();
        full.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f));
        Vector3f atFull = full.forward(full.pose(), "root");

        Graph half = new Graph();
        half.warp(Map.of(
                "pin.orientationAngle",
                90f,
                "distributedBoneOrientationAlpha",
                1f,
                "alphaInputType",
                "Float",
                "pin.alpha",
                0.5f));
        Vector3f atHalf = half.forward(half.pose(), "root");

        // atan2(x, −z), not atan2(−x, −z): forward is −Z and right is +X, so this is the same
        // right-is-positive convention the angle went in as
        float fullDegrees = (float) Math.toDegrees(Math.atan2(atFull.x, -atFull.z));
        float halfDegrees = (float) Math.toDegrees(Math.atan2(atHalf.x, -atHalf.z));
        assertEquals(90f, fullDegrees, 1f, "a full alpha turns the whole 90°");
        assertEquals(
                45f,
                halfDegrees,
                2f,
                "half the alpha turns half of it — not a quarter, which is what applying the alpha twice gives");
    }

    /**
     * The rig a real glTF export gives you: a helper bone at index 0, the body's root near the
     * end, and the IK chain sorted before the spine.
     *
     * <p>Unreal turns compact pose index 0 because a {@code USkeleton} has exactly one
     * root. Ours can have several top-level bones — on {@code hf_man} index 0 is {@code bei_L} and
     * the bone called {@code Root} is near the end — so copying the {@code 0} turns a helper nobody
     * is skinned to and leaves the body still, with nothing logged anywhere.
     *
     * <p>Applying the turns parent first is the next test's: here no gathered bone is an ancestor of one gathered
     * before it, so this rig passes without the sort.
     */
    @Test
    void itFindsTheBodyOnARigWhoseRootIsNotTheFirstBone() {
        MessyGraph g = new MessyGraph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 1f, "rootBone", "body_root"));
        ModelPose pose = g.pose();

        assertVector(1f, 0f, 0f, g.forward(pose, "body_root"), "the named root turned, not bone 0");
        assertVector(0f, 0f, -1f, g.forward(pose, "helper"), "the helper at index 0 was left alone");
        assertVector(0f, 0f, -1f, g.forward(pose, "chest"), "and the spine still gave the turn back");
        assertVector(
                1f,
                0f,
                0f,
                g.forward(pose, "ik_foot_root"),
                "the IK foot root — gathered after the spine but sorted before it — is round by the whole angle");
    }

    /**
     * The turns must be applied parent first, and this is the rig that can tell.
     *
     * <p>The bones are gathered root, spine, IK foot root, feet — an order that happens to be
     * parent-first on any tidy rig, which is why removing the sort passed every other test here. It
     * stops being parent-first the moment the IK foot root is an ancestor of the spine and the
     * root bone is something else: the spine is then turned against a pelvis that has not moved yet,
     * and the chest ends up somewhere nobody asked for.
     *
     * <p>Not a contrived shape: {@code ikFootRootBone} is the pelvis on more than one of the shipped
     * characters, and leaving {@link OrientationWarpingSettings#rootBone} empty — the default — puts
     * the root at joint 0, which on a multi-root export is a helper.
     */
    @Test
    void aPelvisThatIsAlsoTheIkFootRootIsTurnedBeforeTheSpineCountersIt() {
        // alpha 0.5, not 0: at 0 the spine's share is 0 and it never enters the list at all, so the order it would have
        // been in cannot be wrong — the first version of this test passed that way with the sort deleted.
        AncestorGraph g = new AncestorGraph();
        g.warp(Map.of("pin.orientationAngle", 90f, "distributedBoneOrientationAlpha", 0.5f));
        ModelPose pose = g.pose();
        assertVector(
                1f,
                0f,
                0f,
                g.forward(pose, "pelvis"),
                "the pelvis — the IK foot root, and not under the root bone — took the whole angle");
        assertVector(
                R2,
                0f,
                -R2,
                g.forward(pose, "spine_01"),
                "the first spine bone gave half of it back — which it can only do having seen the pelvis turn first");
        assertVector(
                0f,
                0f,
                -1f,
                g.forward(pose, "chest"),
                "and the top of the spine gave the rest, so the chest never moved");
        assertVector(
                R2, 0f, -R2, g.forward(pose, "ik_foot_l"), "while the foot ends where the body's own share put it");
    }

    // ------------------------------------------------------------------ fixtures

    private static Map<String, Object> with(Map<String, Object> options, String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(options);
        copy.put(key, value);
        return copy;
    }

    /** {@code root → spine_01 → spine_02 → chest}, and {@code root → ik_foot_root → two feet}. */
    private static class Graph {
        final Skeleton skeleton;
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final IRNode out;
        final Matrix4f rigToWorld = new Matrix4f();
        IRNode last;
        IRNode warpNode;
        AnimGraphInstance instance;
        /** What clip "a" is; the bind pose held still when unset. */
        Clip clip;

        private final LocalPose local;
        private final ModelPose model;

        Graph() {
            this(tidySkeleton());
        }

        private static Skeleton tidySkeleton() {
            Joint[] joints = {
                new Joint("root", -1),
                new Joint("spine_01", 0),
                new Joint("spine_02", 1),
                new Joint("chest", 2),
                new Joint("ik_foot_root", 0),
                new Joint("ik_foot_l", 4),
                new Joint("ik_foot_r", 4)
            };
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(1, 0f, 0.3f, 0f);
            bind.setTranslation(2, 0f, 0.3f, 0f);
            bind.setTranslation(3, 0f, 0.3f, 0f);
            bind.setTranslation(4, 0f, -1f, 0f);
            bind.setTranslation(5, 0.2f, 0f, 0f);
            bind.setTranslation(6, -0.2f, 0f, 0f);
            return new Skeleton(joints, bind);
        }

        Graph(Skeleton skeleton) {
            this.skeleton = skeleton;
            int joints = skeleton.jointCount();
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(joints);
            model = new ModelPose(joints);
        }

        IRNode warp(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("spineBones", "bone=spine_01;bone=spine_02");
            all.put("ikFootRootBone", "ik_foot_root");
            all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
            all.putAll(options);
            warpNode = g.add(NodeTypeIds.ORIENTATION_WARPING, all);
            g.wire(last, "pose", warpNode, "source");
            last = warpNode;
            return warpNode;
        }

        /**
         * The same node with its angle coming from a graph variable, so a test can move it between
         * frames — which is what a driven node really does, and the only way to see that the first
         * frame snaps and the rest do not.
         */
        IRNode warpDrivenByVariable(Map<String, Object> options) {
            g.var(ANGLE_VAR, VarType.FLOAT, 0f);
            IRNode angle = g.add(NodeTypeIds.VAR_GET, opts("var", ANGLE_VAR));
            IRNode node = warp(options);
            g.wire(angle, "out", node, "orientationAngle");
            return node;
        }

        /** Moves the variable the pin reads. Compiles the graph first if it has not been. */
        void setAngle(float degrees) {
            if (instance == null) {
                frame();
            }
            instance.setFloat(instance.paramIndex(ANGLE_VAR), degrees);
        }

        OrientationWarpingNode node() {
            return instance.nodesOf(OrientationWarpingNode.class).getFirst();
        }

        /** The bone's forward (−Z) in component space, unit. */
        Vector3f forward(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone))
                    .transformDirection(new Vector3f(0f, 0f, -1f))
                    .normalize();
        }

        Vector3f position(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
        }

        ModelPose pose() {
            frame();
            return model;
        }

        void frame() {
            if (instance == null) {
                g.wire(last, "pose", out, "result");
                CompileResult result = AnimGraphCompiler.compile(g.build());
                assertTrue(
                        result.success(),
                        () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), skeleton, resolver(clip != null ? clip : bindClip()))
                        .newInstance();
            }
            instance.setRigToWorld(rigToWorld);
            instance.update(DT);
            instance.evaluate(local);
            model.computeFrom(skeleton, local);
        }

        /** A clip that holds the rig exactly where the bind pose has it. */
        private Clip bindClip() {
            return new Clip("a", 1f, true, new Track[0], Clip.NO_NOTIFIES, null);
        }
    }

    /**
     * Three spine bones, which is the shortest chain on which "every bone gives back its
     * own share of the same turn" and "every bone gives back a share of what the bone above it kept"
     * are different numbers — two is the one length at which the wrong one is right, and two is what
     * every other fixture here has. Unreal's own mannequin and Lyra both run {@code spine_01..03}.
     */
    private static final class LongSpineGraph extends Graph {
        LongSpineGraph() {
            super(new Skeleton(
                    new Joint[] {
                        new Joint("root", -1),
                        new Joint("spine_01", 0),
                        new Joint("spine_02", 1),
                        new Joint("spine_03", 2),
                        new Joint("chest", 3),
                        new Joint("ik_foot_root", 0),
                        new Joint("ik_foot_l", 5),
                        new Joint("ik_foot_r", 5)
                    },
                    longSpineBind()));
        }

        private static LocalPose longSpineBind() {
            LocalPose bind = new LocalPose(8);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(1, 0f, 0.3f, 0f);
            bind.setTranslation(2, 0f, 0.3f, 0f);
            bind.setTranslation(3, 0f, 0.3f, 0f);
            bind.setTranslation(4, 0f, 0.3f, 0f);
            bind.setTranslation(5, 0f, -1f, 0f);
            bind.setTranslation(6, 0.2f, 0f, 0f);
            bind.setTranslation(7, -0.2f, 0f, 0f);
            return bind;
        }

        @Override
        IRNode warp(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("spineBones", "bone=spine_01;bone=spine_02;bone=spine_03");
            all.put("ikFootRootBone", "ik_foot_root");
            all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
            all.putAll(options);
            warpNode = g.add(NodeTypeIds.ORIENTATION_WARPING, all);
            g.wire(last, "pose", warpNode, "source");
            last = warpNode;
            return warpNode;
        }
    }

    /**
     * Two spine chains out of one root — the shape {@code shareSpineWeights} says it supports
     * ("a Y-shaped set … counter-turn each branch once rather than twice").
     */
    private static final class YSpineGraph extends Graph {
        YSpineGraph() {
            super(new Skeleton(
                    new Joint[] {
                        new Joint("root", -1),
                        new Joint("left_01", 0),
                        new Joint("left_02", 1),
                        new Joint("right_01", 0),
                        new Joint("right_02", 3),
                        new Joint("ik_foot_root", 0),
                        new Joint("ik_foot_l", 5),
                        new Joint("ik_foot_r", 5)
                    },
                    ySpineBind()));
        }

        private static LocalPose ySpineBind() {
            LocalPose bind = new LocalPose(8);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(1, 0.2f, 0.3f, 0f);
            bind.setTranslation(2, 0f, 0.3f, 0f);
            bind.setTranslation(3, -0.2f, 0.3f, 0f);
            bind.setTranslation(4, 0f, 0.3f, 0f);
            bind.setTranslation(5, 0f, -1f, 0f);
            bind.setTranslation(6, 0.2f, 0f, 0f);
            bind.setTranslation(7, -0.2f, 0f, 0f);
            return bind;
        }

        @Override
        IRNode warp(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("spineBones", "bone=left_01;bone=left_02;bone=right_01;bone=right_02");
            all.put("ikFootRootBone", "ik_foot_root");
            all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
            all.putAll(options);
            warpNode = g.add(NodeTypeIds.ORIENTATION_WARPING, all);
            g.wire(last, "pose", warpNode, "source");
            last = warpNode;
            return warpNode;
        }
    }

    /**
     * A rig shaped like an export rather than like a diagram: {@code helper} at index 0 with no
     * parent, then the IK chain, then the body's own root and its spine — so joint order and the
     * order the node gathers its turns in disagree.
     */
    private static final class MessyGraph extends Graph {
        MessyGraph() {
            super(new Skeleton(
                    new Joint[] {
                        new Joint("helper", -1), // 0 — a top-level helper, as glTF exports them
                        new Joint("ik_foot_root", -1), // 1 — the IK chain comes first in the file
                        new Joint("ik_foot_l", 1),
                        new Joint("ik_foot_r", 1),
                        new Joint("body_root", -1), // 4 — the bone that actually carries the body
                        new Joint("spine_01", 4),
                        new Joint("spine_02", 5),
                        new Joint("chest", 6)
                    },
                    messyBind()));
        }

        private static LocalPose messyBind() {
            LocalPose bind = new LocalPose(8);
            bind.setTranslation(0, 3f, 3f, 0f); // the helper sits off on its own
            bind.setTranslation(1, 0f, 0f, 0f);
            bind.setTranslation(2, 0.2f, 0f, 0f);
            bind.setTranslation(3, -0.2f, 0f, 0f);
            bind.setTranslation(4, 0f, 1f, 0f);
            bind.setTranslation(5, 0f, 0.3f, 0f);
            bind.setTranslation(6, 0f, 0.3f, 0f);
            bind.setTranslation(7, 0f, 0.3f, 0f);
            return bind;
        }
    }

    /**
     * A helper at joint 0 and a pelvis that is both the IK foot root and the spine's ancestor — so
     * the gather order (root, spine, IK foot root, feet) is NOT parent first.
     */
    private static final class AncestorGraph extends Graph {
        AncestorGraph() {
            super(new Skeleton(
                    new Joint[] {
                        new Joint("helper", -1), // 0 — where an empty rootBone lands
                        new Joint("pelvis", -1), // 1 — the IK foot root, above the spine
                        new Joint("spine_01", 1),
                        new Joint("spine_02", 2),
                        new Joint("chest", 3),
                        new Joint("ik_foot_l", 1),
                        new Joint("ik_foot_r", 1)
                    },
                    ancestorBind()));
        }

        private static LocalPose ancestorBind() {
            LocalPose bind = new LocalPose(7);
            bind.setTranslation(0, 3f, 3f, 0f);
            bind.setTranslation(1, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, 0.3f, 0f);
            bind.setTranslation(3, 0f, 0.3f, 0f);
            bind.setTranslation(4, 0f, 0.3f, 0f);
            bind.setTranslation(5, 0.2f, -1f, 0f);
            bind.setTranslation(6, -0.2f, -1f, 0f);
            return bind;
        }

        @Override
        IRNode warp(Map<String, Object> options) {
            Map<String, Object> all = new LinkedHashMap<>();
            all.put("spineBones", "bone=spine_01;bone=spine_02");
            all.put("ikFootRootBone", "pelvis");
            all.put("ikFootBones", "bone=ik_foot_l;bone=ik_foot_r");
            all.putAll(options);
            warpNode = g.add(NodeTypeIds.ORIENTATION_WARPING, all);
            g.wire(last, "pose", warpNode, "source");
            last = warpNode;
            return warpNode;
        }
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }
}
