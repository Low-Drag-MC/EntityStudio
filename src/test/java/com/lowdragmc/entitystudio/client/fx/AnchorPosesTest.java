package com.lowdragmc.entitystudio.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.function.DoubleUnaryOperator;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link AnchorPoses}: what a trail sampling between frames is told about a bone an animation swings.
 *
 * <p>An arm in an editor tree — shoulder, elbow, hand, a blade object under the hand — posed at any time by functions
 * of it, the truth a frame would draw then. Frames are recorded at 30 a second (two thirds of a tick apart), as a slow
 * client draws them, and every moment between two of them is asked for and set against the truth and against the line
 * from one frame's matrix to the next, which is what the trail draws with no answer.
 */
class AnchorPosesTest {

    /** Thirty frames a second, in ticks. */
    private static final double FRAME = 2.0 / 3.0;

    private static final float UPPER_ARM = 1.0f;
    private static final float FOREARM = 0.9f;
    private static final float BLADE = 1.2f;

    /** Frames recorded and times asked, all on the same clock. */
    private static final class Arm implements IPoseSource {
        final Skeleton skeleton = new Skeleton(
                new Joint[] {
                    new Joint("root", -1), new Joint("shoulder", 0), new Joint("elbow", 1), new Joint("hand", 2)
                },
                new LocalPose(4));
        final LocalPose local = new LocalPose(4);
        final ModelPose pose = new ModelPose(4);
        final ESObject rig = new ESObject("Rig");
        final ESObject hand = new ESObject("Hand");
        final ESObject blade = new ESObject("Blade");
        int version;

        DoubleUnaryOperator shoulder = t -> 0;
        DoubleUnaryOperator elbow = t -> 0;
        DoubleUnaryOperator yaw = t -> 0;
        /** The rig walking, in blocks a tick along x. */
        float walk;

        Arm() {
            rig.addChild(hand);
            hand.addChild(blade);
            PrefabInstance.in(ESAssets.NONE).editor(true).adopt(rig);
            hand.transform().bindToJoint(this, 3);
            blade.transform().localPosition().set(0f, 0f, -BLADE);
        }

        /** Everything as it is at {@code time}: the rig where it has walked, each joint turned as the functions say. */
        Arm at(double time) {
            rig.transform().localPosition().set((float) (walk * time), 0f, 0f);
            rig.transform().localRotation().rotationY((float) yaw.applyAsDouble(time));
            local.identity();
            local.setTranslation(1, 0f, 1.5f, 0f);
            setTurn(1, new Quaternionf().rotationX((float) shoulder.applyAsDouble(time)));
            local.setTranslation(2, 0f, 0f, -UPPER_ARM);
            setTurn(2, new Quaternionf().rotationX((float) elbow.applyAsDouble(time)));
            local.setTranslation(3, 0f, 0f, -FOREARM);
            pose.computeFrom(skeleton, local);
            version++;
            return this;
        }

        private void setTurn(int joint, Quaternionf q) {
            local.setRotation(joint, q.x, q.y, q.z, q.w);
        }

        @Override
        public Skeleton poseSkeleton() {
            return skeleton;
        }

        @Override
        public ModelPose modelPose() {
            return pose;
        }

        @Override
        public ESObject poseRoot() {
            return rig;
        }

        @Override
        public int poseVersion() {
            return version;
        }

        FxAnchor bone() {
            return new BoneAnchor(new PoseBoneLocator(this), "hand", null, rig);
        }

        FxAnchor tip() {
            return new ObjectAnchor(blade);
        }
    }

    private static Vector3f world(FxAnchor anchor) {
        Matrix4f m = new Matrix4f();
        assertTrue(anchor.world(m, 0.5f));
        return m.getTranslation(new Vector3f());
    }

    /**
     * The worst miss of each answer over a run: against where the anchor is at the moment asked, and against the path
     * it takes between the two frames at all (the shape a trail draws, whatever the timing along it).
     */
    private record Misses(float blended, float chord, float blendedOffPath, float chordOffPath, int asked) {}

    /** Points along the path between two frames, so close together that the line between two of them is the path. */
    private static final int DENSE = 256;

    /**
     * Records a frame every {@link #FRAME} from 0 to {@code until} and asks {@code between} moments between each frame
     * and the one before it: the blended answer and the chord, each against where the anchor is then.
     */
    private static Misses run(Arm arm, FxAnchor anchor, double until, int between) {
        AnchorPoses poses = new AnchorPoses();
        Vector3f previous = null;
        float blended = 0f, chord = 0f, blendedOff = 0f, chordOff = 0f;
        int asked = 0;
        long frame = 0;
        Vector3f[] path = new Vector3f[DENSE + 1];
        for (double time = 0; time <= until + 1e-9; time += FRAME, frame++) {
            arm.at(time);
            Vector3f now = world(anchor);
            assertTrue(poses.record(anchor, frame, time, 0.5f));
            if (previous != null) {
                for (int i = 0; i <= DENSE; i++) {
                    arm.at(time - FRAME + FRAME * i / DENSE);
                    path[i] = world(anchor);
                }
                for (int i = 1; i < between; i++) {
                    double asking = time - FRAME + FRAME * i / between;
                    Matrix4f answer = poses.at(asking);
                    assertNotNull(answer, "between two frames kept");
                    arm.at(asking);
                    Vector3f truth = world(anchor);
                    Vector3f at = answer.getTranslation(new Vector3f());
                    blended = Math.max(blended, at.distance(truth));
                    Vector3f line = new Vector3f(previous).lerp(now, (float) i / between);
                    chord = Math.max(chord, line.distance(truth));
                    blendedOff = Math.max(blendedOff, offPath(at, path));
                    chordOff = Math.max(chordOff, offPath(line, path));
                    asked++;
                }
            }
            previous = now;
        }
        return new Misses(blended, chord, blendedOff, chordOff, asked);
    }

    private static float offPath(Vector3f point, Vector3f[] path) {
        float nearest = Float.MAX_VALUE;
        Vector3f along = new Vector3f();
        for (int i = 1; i < path.length; i++) {
            Vector3f a = path[i - 1];
            along.set(path[i]).sub(a);
            float length = along.lengthSquared();
            float f = length < 1e-12f
                    ? 0f
                    : Math.max(0f, Math.min(1f, new Vector3f(point).sub(a).dot(along) / length));
            nearest = Math.min(nearest, new Vector3f(a).fma(f, along).distance(point));
        }
        return nearest;
    }

    @Test
    void aSteadySwingIsOnItsArcWhereTheLineCutsAcross() {
        Arm arm = new Arm();
        arm.shoulder = t -> 1.0 * t; // a radian a tick, a fast slash
        arm.elbow = t -> 0.4;
        Misses bone = run(arm, arm.bone(), 12, 8);
        Misses tip = run(arm, arm.tip(), 12, 8);
        System.out.printf(
                "[AnchorPoses] steady swing at 30 fps: hand off by %.5f (the line %.4f), blade tip %.5f (%.4f), %d asked%n",
                bone.blended, bone.chord, tip.blended, tip.chord, bone.asked + tip.asked);
        assertTrue(bone.chordOffPath > 0.05f, "the swing is fast enough for the line to miss: " + bone.chordOffPath);
        assertTrue(bone.blended < 1e-4f, "the hand on its arc: " + bone.blended);
        assertTrue(tip.blended < 1e-4f, "the blade under it on its arc too: " + tip.blended);
    }

    /**
     * A swing that speeds up and slows down hard at both joints (the whole arm back and forth in 16 ticks), on a body
     * walking and turning: no longer exact between two frames, as each joint is blended at its average speed, but
     * still well inside the line.
     */
    @Test
    void aSwingThatSpeedsUpAndSlowsDownStaysFarCloserThanTheLine() {
        Arm arm = new Arm();
        arm.shoulder = t -> 2.6 * Math.sin(2 * Math.PI * t / 16);
        arm.elbow = t -> 0.4 + 0.8 * Math.sin(2 * Math.PI * t / 10);
        arm.yaw = t -> 0.1 * t;
        arm.walk = 0.3f;
        Misses bone = run(arm, arm.bone(), 32, 8);
        Misses tip = run(arm, arm.tip(), 32, 8);
        System.out.printf(
                "[AnchorPoses] eased swing at 30 fps, body walking and turning: hand off by %.4f (the line %.4f),"
                        + " off its path %.4f (%.4f); blade tip %.4f (%.4f), off its path %.4f (%.4f)%n",
                bone.blended,
                bone.chord,
                bone.blendedOffPath,
                bone.chordOffPath,
                tip.blended,
                tip.chord,
                tip.blendedOffPath,
                tip.chordOffPath);
        // at the moment asked and in the shape drawn: what is left is each joint taken at its average speed between
        // two frames, second order in the frame's length where the line is second order in the speed
        assertTrue(bone.blended * 2 < bone.chord, bone.blended + " vs " + bone.chord);
        assertTrue(tip.blended * 2 < tip.chord, tip.blended + " vs " + tip.chord);
        assertTrue(bone.blendedOffPath * 2 < bone.chordOffPath, bone.blendedOffPath + " vs " + bone.chordOffPath);
        assertTrue(tip.blendedOffPath * 2 < tip.chordOffPath, tip.blendedOffPath + " vs " + tip.chordOffPath);
    }

    @Test
    void aFramesOwnMomentIsExactlyThatFrame() {
        Arm arm = new Arm();
        arm.shoulder = t -> 1.3 * t;
        arm.walk = 0.5f;
        for (FxAnchor anchor : new FxAnchor[] {arm.bone(), arm.tip()}) {
            AnchorPoses poses = new AnchorPoses();
            for (int frame = 0; frame < 5; frame++) {
                double time = 3 + frame * FRAME;
                arm.at(time);
                assertTrue(poses.record(anchor, frame, time, 0.5f));
                Matrix4f drawn = new Matrix4f();
                assertTrue(anchor.world(drawn, 0.5f));
                assertEquals(drawn, poses.at(time), "the frame's own matrix, not a blend that lands near it");
            }
        }
    }

    @Test
    void nothingIsInventedPastTheNewestFrameOrBeforeTheOldest() {
        Arm arm = new Arm();
        arm.shoulder = t -> t;
        FxAnchor anchor = arm.bone();
        AnchorPoses poses = new AnchorPoses();
        assertNull(poses.at(0), "nothing kept, nothing answered");
        for (int frame = 0; frame < AnchorPoses.CAPACITY + 3; frame++) {
            arm.at(frame * FRAME);
            poses.record(anchor, frame, frame * FRAME, 0.5f);
        }
        double newest = (AnchorPoses.CAPACITY + 2) * FRAME;
        double oldest = 3 * FRAME;
        assertNull(poses.at(newest + 0.01), "the moment a tick ends, which no frame has reached");
        assertNull(poses.at(newest + 1), "nor further");
        assertNotNull(poses.at(oldest), "the oldest frame kept");
        assertNull(poses.at(oldest - 0.01), "before it: let the trail draw its own line");
    }

    /**
     * An animation that stops dead (a hit pausing the swing) or doubles its speed between two frames: an answer is only
     * ever a blend of two real frames, so it never passes where the blade stopped, and it stays on the blade's circle.
     */
    @Test
    void aSwingThatStopsOrChangesSpeedIsNeverOvershot() {
        Arm arm = new Arm();
        double stop = 4.1;
        arm.shoulder = t -> t < 2 ? 0.3 * t : 0.6 + 0.9 * (Math.min(t, stop) - 2);
        arm.elbow = t -> 0;
        FxAnchor anchor = arm.bone();
        AnchorPoses poses = new AnchorPoses();
        Vector3f shoulder = new Vector3f(0f, 1.5f, 0f);
        float radius = UPPER_ARM + FOREARM;
        float offCircle = 0f;
        double furthest = 0;
        long frame = 0;
        for (double time = 0; time < 7; time += FRAME, frame++) {
            arm.at(time);
            poses.record(anchor, frame, time, 0.5f);
            for (int i = 1; i <= 16 && time > 0; i++) {
                Matrix4f answer = poses.at(time - FRAME + FRAME * i / 16);
                assertNotNull(answer);
                Vector3f at = answer.getTranslation(new Vector3f());
                offCircle = Math.max(offCircle, Math.abs(at.distance(shoulder) - radius) + Math.abs(at.x));
                // the shoulder turns about x from straight ahead (−z) towards up (+y)
                furthest = Math.max(furthest, Math.atan2(at.y - shoulder.y, -at.z));
            }
            assertNull(poses.at(time + 0.2), "nothing past the newest frame");
        }
        double stoppedAt = 0.6 + 0.9 * (stop - 2);
        System.out.printf(
                "[AnchorPoses] speed change and a dead stop: off the circle %.6f, furthest %.5f rad (stopped at %.5f)%n",
                offCircle, furthest, stoppedAt);
        assertTrue(offCircle < 1e-4f, "on the circle through the speed change: " + offCircle);
        assertTrue(furthest <= stoppedAt + 1e-4, "never past where it stopped: " + furthest + " > " + stoppedAt);
    }

    @Test
    void oneFrameIsKeptOnceHoweverOftenItIsAsked() {
        Arm arm = new Arm();
        arm.shoulder = t -> t;
        FxAnchor anchor = arm.bone();
        AnchorPoses poses = new AnchorPoses();
        arm.at(1);
        Matrix4f first = new Matrix4f();
        anchor.world(first, 0.5f);
        assertTrue(poses.record(anchor, 7, 5.0, 0.5f));
        arm.at(2);
        assertTrue(poses.record(anchor, 7, 5.0, 0.5f), "the frame is kept");
        assertEquals(first, poses.at(5.0), "the same frame asked again keeps what it drew first");

        // the same moment drawn by a later frame (the game paused): the later drawing stands
        Matrix4f later = new Matrix4f();
        anchor.world(later, 0.5f);
        assertTrue(poses.record(anchor, 8, 5.0, 0.5f));
        assertEquals(later, poses.at(5.0));
        assertNull(poses.at(4.9), "and it is one frame, not two at one moment");
    }

    @Test
    void aClockThatGoesBackStartsAgain() {
        Arm arm = new Arm();
        arm.shoulder = t -> t;
        FxAnchor anchor = arm.bone();
        AnchorPoses poses = new AnchorPoses();
        arm.at(10);
        poses.record(anchor, 1, 10, 0.5f);
        arm.at(10.5);
        poses.record(anchor, 2, 10.5, 0.5f);
        assertNotNull(poses.at(10.25));
        arm.at(3);
        poses.record(anchor, 3, 3, 0.5f);
        assertNull(poses.at(10.25), "the frames of the old clock are gone");
        assertNotNull(poses.at(3));
    }

    @Test
    void framesTooFarApartAreNotBlended() {
        Arm arm = new Arm();
        arm.shoulder = t -> t;
        FxAnchor anchor = arm.bone();
        AnchorPoses poses = new AnchorPoses();
        arm.at(0);
        poses.record(anchor, 1, 0, 0.5f);
        arm.at(AnchorPoses.MAX_SPAN + 2);
        poses.record(anchor, 2, AnchorPoses.MAX_SPAN + 2, 0.5f);
        assertNull(poses.at(5), "half a second and more between them: the body was out of sight");
        assertNotNull(poses.at(0));
        assertNotNull(poses.at(AnchorPoses.MAX_SPAN + 2));
    }

    @Test
    void nowhereIsNotKept() {
        AnchorPoses poses = new AnchorPoses();
        FxAnchor nowhere = new FxAnchor() {
            @Override
            public boolean world(Matrix4f dest, float partialTicks) {
                return false;
            }

            @Override
            public boolean alive() {
                return true;
            }
        };
        assertFalse(poses.record(nowhere, 1, 1, 0.5f));
        assertNull(poses.at(1));
    }

    /**
     * Each anchor's chain ends exactly where the anchor is: the frame's own answer is the matrix the effect was placed
     * at, to the bit.
     */
    @Test
    void everyAnchorsChainEndsWhereTheAnchorIs() {
        Arm arm = new Arm();
        arm.shoulder = t -> 0.7;
        arm.elbow = t -> -0.3;
        arm.yaw = t -> 0.4;
        arm.walk = 0.25f;
        arm.at(3);
        FxAnchor[] anchors = {
            arm.bone(),
            arm.tip(),
            new BoneAnchor(new PoseBoneLocator(arm), "missing", null, arm.blade),
            new BoneAnchor(new PoseBoneLocator(arm), "", null, null),
            new ObjectAnchor(arm.rig)
        };
        int[] links = {6, 7, 7, 0, 2};
        for (int i = 0; i < anchors.length; i++) {
            Matrix4f world = new Matrix4f();
            TransformChain chain = new TransformChain();
            boolean somewhere = anchors[i].world(world, 0.5f);
            assertEquals(somewhere, anchors[i].chain(chain, 0.5f), "anchor " + i);
            if (somewhere) {
                assertEquals(world, chain.matrix(new Matrix4f()), "anchor " + i + " ends where it is");
                assertEquals(links[i], chain.size(), "anchor " + i + "'s links");
            }
        }
    }

    /** Printed, not asserted: what keeping a frame and answering a moment cost on this machine. */
    @Test
    void whatItCosts() {
        Arm arm = new Arm();
        arm.shoulder = t -> t;
        arm.elbow = t -> 0.5 * t;
        FxAnchor anchor = arm.tip();
        AnchorPoses poses = new AnchorPoses();
        int frames = 20_000;
        long recording = 0, answering = 0;
        int answered = 0;
        for (int round = 0; round < 2; round++) {
            recording = 0;
            answering = 0;
            for (int frame = 0; frame < frames; frame++) {
                double time = frame * FRAME;
                arm.at(time);
                long started = System.nanoTime();
                poses.record(anchor, frame + (long) round * frames, time + round * 1e6, 0.5f);
                recording += System.nanoTime() - started;
                started = System.nanoTime();
                for (int i = 1; i <= 3; i++) {
                    if (poses.at(time + round * 1e6 - FRAME * i / 3) != null) {
                        answered++;
                    }
                }
                answering += System.nanoTime() - started;
            }
        }
        System.out.printf(
                "[AnchorPoses] keeping a frame of a 7-link blade: %.2f us; answering a moment: %.2f us (%d answered)%n",
                recording / 1000.0 / frames, answering / 1000.0 / (frames * 3), answered);
    }
}
