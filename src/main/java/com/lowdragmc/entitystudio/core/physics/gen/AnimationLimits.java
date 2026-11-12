package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.joml.Quaternionf;

/**
 * Joint limits read off animations (doc 56 §17.5, Houdini's): each constraint's twist and swings as far as the clips take
 * them, and a margin. A block model's rig knows no anatomy; its animations are the best word on how far a joint goes.
 * The bind pose is always within the limits, and an axis edited by hand is left alone.
 */
public final class AnimationLimits {

    /** Degrees past the farthest the clips reach */
    public float margin = 10;
    /** Samples a second of each clip */
    public float sampleRate = 30;

    /** What the clips showed: constraints given limits, and frames read. */
    public record Result(int constraints, int frames) {}

    /** UE's widest: just short of the twist's and the swing's undefined half turns (MineBox3D's joint, the same) */
    private static final float MAX_TWIST = 178;

    private static final float MAX_SWING = 174;
    private static final float MIN_LIMIT = (float) Math.toDegrees(0.01);

    public Result apply(PhysicsAsset asset, Skeleton skeleton, List<Clip> clips) {
        List<Reach> reaches = new ArrayList<>();
        for (PhysicsConstraint constraint : asset.constraints) {
            int child = skeleton.indexOf(constraint.childBone);
            int parent = skeleton.indexOf(constraint.parentBone);
            if (child >= 0 && parent >= 0) {
                reaches.add(new Reach(constraint, child, parent));
            }
        }
        if (reaches.isEmpty()) {
            return new Result(0, 0);
        }

        LocalPose pose = new LocalPose(skeleton.jointCount());
        ModelPose model = new ModelPose(skeleton.jointCount());
        JointAngles angles = new JointAngles();
        Quaternionf childFrame = new Quaternionf(), parentFrame = new Quaternionf();
        int frames = 0;
        for (Clip clip : clips) {
            if (clip.additive().type() != AdditiveType.NONE || clip.duration() <= 0) {
                continue;
            }
            ClipBinding binding = ClipBinding.bind(clip, skeleton);
            SampleCursors cursors = new SampleCursors(clip);
            for (float time : sampleTimes(clip)) {
                skeleton.copyBindPoseTo(pose);
                // the last sample at the clip's very end, which a looping clip would wrap to its start
                clip.sample(Math.min(time, clip.duration() * 0.9999f), binding, pose, cursors);
                model.computeFrom(skeleton, pose);
                for (Reach reach : reaches) {
                    model.matrix(reach.child)
                            .getUnnormalizedRotation(childFrame)
                            .mul(reach.constraint.childRotation);
                    model.matrix(reach.parent)
                            .getUnnormalizedRotation(parentFrame)
                            .mul(reach.constraint.parentRotation);
                    reach.add(angles.set(parentFrame, childFrame));
                }
                frames++;
            }
        }
        if (frames == 0) {
            return new Result(0, 0);
        }
        for (Reach reach : reaches) {
            reach.write(margin);
        }
        return new Result(reaches.size(), frames);
    }

    /** Every {@link #sampleRate}th of a second, and every key: between keys a joint goes no further than at them. */
    private float[] sampleTimes(Clip clip) {
        TreeSet<Float> times = new TreeSet<>();
        int samples = Math.max(1, (int) Math.ceil(clip.duration() * sampleRate));
        for (int s = 0; s <= samples; s++) {
            times.add(Math.min(s / sampleRate, clip.duration()));
        }
        for (int t = 0; t < clip.trackCount(); t++) {
            for (float key : clip.track(t).copyTimes()) {
                if (key >= 0 && key <= clip.duration()) {
                    times.add(key);
                }
            }
        }
        float[] out = new float[times.size()];
        int i = 0;
        for (float time : times) {
            out[i++] = time;
        }
        return out;
    }

    /** One constraint's angles over every frame, degrees. */
    private static final class Reach {
        final PhysicsConstraint constraint;
        final int child, parent;
        float lowerTwist, upperTwist;
        float swing1, swing2;
        final List<float[]> swings = new ArrayList<>();

        Reach(PhysicsConstraint constraint, int child, int parent) {
            this.constraint = constraint;
            this.child = child;
            this.parent = parent;
        }

        void add(JointAngles angles) {
            float twist = (float) Math.toDegrees(angles.twist);
            float s1 = (float) Math.toDegrees(angles.swing1);
            float s2 = (float) Math.toDegrees(angles.swing2);
            lowerTwist = Math.min(lowerTwist, twist);
            upperTwist = Math.max(upperTwist, twist);
            swing1 = Math.max(swing1, Math.abs(s1));
            swing2 = Math.max(swing2, Math.abs(s2));
            swings.add(new float[] {s1, s2});
        }

        void write(float margin) {
            ConstraintProfile profile = constraint.profile;
            if (!constraint.provenance.isOverridden(Provenance.TWIST)) {
                profile.twistMotion = JointMotion.LIMITED;
                profile.lowerTwistLimit = Math.max(-MAX_TWIST, lowerTwist - margin);
                profile.upperTwistLimit = Math.min(MAX_TWIST, upperTwist + margin);
            }
            // no narrower than the joint's smallest limit (0.01 rad, UE's), which a margin of nothing on an unmoved
            // axis would be
            float limit1 = Math.max(swing1 + margin, MIN_LIMIT);
            float limit2 = Math.max(swing2 + margin, MIN_LIMIT);
            if (profile.swingShape == SwingShape.ELLIPSE) {
                // the ellipse through the farthest swing each way may still cut a diagonal one off: grow it to take
                // them all
                float grow = 1;
                for (float[] s : swings) {
                    float r = (float) Math.sqrt(sq(s[0] / limit1) + sq(s[1] / limit2));
                    grow = Math.max(grow, r);
                }
                limit1 *= grow;
                limit2 *= grow;
            }
            if (!constraint.provenance.isOverridden(Provenance.SWING1)) {
                profile.swing1Motion = JointMotion.LIMITED;
                profile.swing1Limit = Math.min(MAX_SWING, limit1);
            }
            if (!constraint.provenance.isOverridden(Provenance.SWING2)) {
                profile.swing2Motion = JointMotion.LIMITED;
                profile.swing2Limit = Math.min(MAX_SWING, limit2);
            }
        }

        private static float sq(float x) {
            return x * x;
        }
    }
}
