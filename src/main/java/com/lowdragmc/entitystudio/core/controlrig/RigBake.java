package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A clip read into a rig's controls, frame by frame: each frame the clip's pose, as authored
 * ({@link ClipFrames#authoredPose}), is handed to the rig's bones, the controls are put back where the rig starts them,
 * and its backwards solve reads the controls that give the pose. What lets a clip be edited through a rig of handles and
 * IK rather than bone by bone.
 *
 * <p>A rig that cannot solve backwards is refused ({@link #canBake}). A rig written in Java says it can whether or not
 * it does anything, so every bake is checked after: the baked controls are solved forwards over the clip the way a
 * sequence lays the rig over it (its pose read back, every control set over it) and each bone's furthest from where the
 * clip has it is reported ({@link Check}).
 *
 * @implNote Unreal's {@code UMovieSceneControlRigParameterSection::LoadAnimSequenceIntoThisSection}
 *     (MovieSceneControlRigParameterSection.cpp:4241-4458) behind Bake To Control Rig: the pose reset to initial each
 *     frame, the clip's local pose into the bones, the inverse event, every control recorded. Its first frame is meant
 *     to be solved twice (UE-100069, :4401-4406), but it tests the key index after counting it up (:4356) and never
 *     does; here it is. Unreal's rate is the clip's own sampling rate, ours the one asked for (a clip has none of its own). The
 *     check is ours.
 */
public final class RigBake {

    private RigBake() {}

    /**
     * One control's values, frame by frame.
     *
     * @param frames a frame each, each as many channels as {@code type} has ({@link RigControlChannels}); a turn's
     *     angles wound on from the frame before
     */
    public record Control(String name, RigControlType type, float[][] frames) {}

    /**
     * How far the rig, solved forwards from the baked controls, leaves each bone from where the clip has it: the most
     * over every frame, in the model's space.
     *
     * @param joints   the skeleton's joints, by name
     * @param distance in blocks, joint by joint
     * @param degrees  joint by joint
     */
    public record Check(String[] joints, float[] distance, float[] degrees) {

        /** The joint furthest off (by distance, then by turn); -1 for a skeleton of none. */
        public int worstJoint() {
            int worst = -1;
            for (int joint = 0; joint < joints.length; joint++) {
                if (worst < 0
                        || distance[joint] > distance[worst]
                        || (distance[joint] == distance[worst] && degrees[joint] > degrees[worst])) {
                    worst = joint;
                }
            }
            return worst;
        }

        public float maxDistance() {
            float most = 0f;
            for (float each : distance) {
                most = Math.max(most, each);
            }
            return most;
        }

        public float maxDegrees() {
            float most = 0f;
            for (float each : degrees) {
                most = Math.max(most, each);
            }
            return most;
        }
    }

    /**
     * A clip baked into a rig.
     *
     * @param frameRate what it was read at ({@link ClipFrames#rate})
     * @param duration  the clip's
     * @param times     each frame's time in the clip
     * @param controls  every animatable control of the rig, in the rig's order
     */
    public record Baked(float frameRate, float duration, float[] times, List<Control> controls, Check check) {}

    /** Whether a rig can be keyed from a clip: whether it can read a pose back into its controls. */
    public static boolean canBake(ControlRigDefinition definition) {
        return new ControlRig(definition).supportsEvent(RigEvents.BACKWARDS_SOLVE);
    }

    /**
     * Reads {@code clip} into the controls of {@code definition} run on {@code skeleton}, {@code frameRate} frames a
     * second ({@link ClipFrames}).
     *
     * @throws IllegalArgumentException for a rig that cannot solve backwards
     * @throws IllegalStateException    for a rig that breaks while it is run
     */
    public static Baked bake(ControlRigDefinition definition, Clip clip, Skeleton skeleton, float frameRate) {
        if (!canBake(definition)) {
            throw new IllegalArgumentException(
                    "the rig cannot read a pose back into its controls (it has no Backwards Solve), so a clip cannot be"
                            + " keyed into it");
        }
        ControlRig rig = running(definition, skeleton);
        RigHierarchy hierarchy = rig.hierarchy();
        List<RigControlElement> controls = new ArrayList<>();
        for (int i = 0; i < hierarchy.size(); i++) {
            RigElement each = hierarchy.get(i);
            if (each instanceof RigControlElement control && control.settings().isAnimatable()) {
                controls.add(control);
            }
        }
        float rate = ClipFrames.rate(frameRate);
        int frames = ClipFrames.count(clip.duration(), rate);
        float[] times = new float[frames];
        float[][][] values = new float[controls.size()][frames][];
        ClipBinding binding = ClipBinding.bind(clip, skeleton);
        SampleCursors cursors = new SampleCursors(clip);
        LocalPose pose = new LocalPose(skeleton.jointCount());
        RigPoseMapping mapping = new RigPoseMapping();
        RigControlValue value = new RigControlValue();
        for (int frame = 0; frame < frames; frame++) {
            times[frame] = ClipFrames.time(frame, clip.duration(), rate);
            ClipFrames.authoredPose(clip, binding, cursors, skeleton, times[frame], pose);
            if (mapping.isStale(hierarchy, skeleton)) {
                mapping.rebuild(hierarchy, skeleton);
            }
            mapping.input(pose, true);
            hierarchy.resetPoseToInitial(RigElementType.CONTROL.mask);
            if (frame == 0) {
                rig.execute(RigEvents.BACKWARDS_SOLVE);
            }
            rig.execute(RigEvents.BACKWARDS_SOLVE);
            failedOrNot(rig, "reading the clip back into its controls");
            for (int c = 0; c < controls.size(); c++) {
                RigControlElement control = controls.get(c);
                RigControlSettings settings = control.settings();
                hierarchy.getControlValue(control, RigControlValueType.CURRENT, value);
                float[] channels = new float[RigControlChannels.count(settings.controlType)];
                for (int channel = 0; channel < channels.length; channel++) {
                    channels[channel] =
                            RigControlChannels.get(value, settings.controlType, settings.rotationOrder(), channel);
                }
                if (frame > 0) {
                    windOn(settings.controlType, settings.rotationOrder(), channels, values[c][frame - 1]);
                }
                values[c][frame] = channels;
            }
        }
        List<Control> baked = new ArrayList<>(controls.size());
        for (int c = 0; c < controls.size(); c++) {
            RigControlElement control = controls.get(c);
            baked.add(new Control(control.key().name(), control.settings().controlType, values[c]));
        }
        Check check = check(definition, clip, skeleton, times, controls, values);
        return new Baked(rate, clip.duration(), times, List.copyOf(baked), check);
    }

    /** A rig on {@code skeleton}, constructed, keeping what is written into it through a construction (as a layer does). */
    private static ControlRig running(ControlRigDefinition definition, Skeleton skeleton) {
        ControlRig rig = new ControlRig(definition);
        rig.bind(skeleton);
        rig.setKeepCurrentTransformsThroughConstruction(true);
        rig.constructIfRequired();
        failedOrNot(rig, "putting itself together");
        return rig;
    }

    private static void failedOrNot(ControlRig rig, String doing) {
        if (rig.hasFailed()) {
            List<RigContext.Message> said = rig.context().messages();
            throw new IllegalStateException("the rig broke " + doing + ": "
                    + (said.isEmpty() ? "it threw" : said.getLast().text()));
        }
    }

    /**
     * A turn's angles taken as near the frame before's as the same turn allows, so that a control turning past half a
     * turn goes on turning. Left as read unless that is another winding: no rounding is added to a frame that needs none.
     */
    private static void windOn(RigControlType type, EulerRotationOrder order, float[] now, float[] before) {
        int from =
                switch (type) {
                    case ROTATOR -> 0;
                    case EULER_TRANSFORM, TRANSFORM, TRANSFORM_NO_SCALE -> 3;
                    default -> -1;
                };
        if (from < 0) {
            return;
        }
        Quaternionf turn = order.toQuaternion(new Vector3f(now[from], now[from + 1], now[from + 2]), new Quaternionf());
        Vector3f nearest = order.fromQuaternion(
                turn, new Vector3f(before[from], before[from + 1], before[from + 2]), new Vector3f());
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(nearest.get(axis) - now[from + axis]) > 1e-3f) {
                now[from] = nearest.x;
                now[from + 1] = nearest.y;
                now[from + 2] = nearest.z;
                return;
            }
        }
    }

    /**
     * The baked controls solved forwards over the clip, frame by frame, as a layer laid over it to override it runs
     * them (its pose read back first, every control set over that), each bone's furthest from the clip's measured.
     */
    private static Check check(
            ControlRigDefinition definition,
            Clip clip,
            Skeleton skeleton,
            float[] times,
            List<RigControlElement> controls,
            float[][][] values) {
        ControlRig rig = running(definition, skeleton);
        RigHierarchy hierarchy = rig.hierarchy();
        RigPoseMapping mapping = new RigPoseMapping();
        int joints = skeleton.jointCount();
        String[] names = new String[joints];
        for (int joint = 0; joint < joints; joint++) {
            names[joint] = skeleton.joint(joint).name();
        }
        float[] distance = new float[joints];
        float[] degrees = new float[joints];
        ClipBinding binding = ClipBinding.bind(clip, skeleton);
        SampleCursors cursors = new SampleCursors(clip);
        LocalPose wanted = new LocalPose(joints);
        LocalPose solved = new LocalPose(joints);
        ModelPose wantedModel = new ModelPose(joints);
        ModelPose solvedModel = new ModelPose(joints);
        RigControlValue value = new RigControlValue();
        Quaternionf a = new Quaternionf();
        Quaternionf b = new Quaternionf();
        for (int frame = 0; frame < times.length; frame++) {
            ClipFrames.authoredPose(clip, binding, cursors, skeleton, times[frame], wanted);
            solved.copyFrom(wanted);
            if (mapping.isStale(hierarchy, skeleton)) {
                mapping.rebuild(hierarchy, skeleton);
            }
            mapping.input(solved, true);
            hierarchy.resetPoseToInitial(RigElementType.CONTROL.mask);
            rig.execute(RigEvents.BACKWARDS_SOLVE);
            for (int c = 0; c < controls.size(); c++) {
                RigControlElement control =
                        hierarchy.findControl(controls.get(c).key().name());
                if (control == null) {
                    continue;
                }
                RigControlSettings settings = control.settings();
                hierarchy.getControlValue(control, RigControlValueType.CURRENT, value);
                RigControlChannels.set(value, settings.controlType, settings.rotationOrder(), values[c][frame]);
                rig.setControlValue(control, value, null);
            }
            rig.setDeltaTime(frame == 0 ? 0f : times[frame] - times[frame - 1]);
            rig.evaluate();
            failedOrNot(rig, "solving the baked controls forwards");
            mapping.output(solved);
            wantedModel.computeFrom(skeleton, wanted);
            solvedModel.computeFrom(skeleton, solved);
            for (int joint = 0; joint < joints; joint++) {
                Matrix4f want = wantedModel.matrix(joint);
                Matrix4f got = solvedModel.matrix(joint);
                float dx = want.m30() - got.m30();
                float dy = want.m31() - got.m31();
                float dz = want.m32() - got.m32();
                distance[joint] = Math.max(distance[joint], (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
                Rotations.of(want, a).normalize();
                Rotations.of(got, b).normalize();
                degrees[joint] = Math.max(degrees[joint], degreesBetween(a, b));
            }
        }
        return new Check(names, distance, degrees);
    }

    /**
     * The turn from one unit quaternion to the other, in degrees, by the chord between them: an arc cosine of their dot
     * product cannot tell anything under about 0.04° from nothing in float.
     */
    private static float degreesBetween(Quaternionf a, Quaternionf b) {
        double sign = a.dot(b) < 0f ? -1.0 : 1.0;
        double dx = a.x - sign * b.x;
        double dy = a.y - sign * b.y;
        double dz = a.z - sign * b.z;
        double dw = a.w - sign * b.w;
        double chord = Math.sqrt(dx * dx + dy * dy + dz * dz + dw * dw);
        return (float) Math.toDegrees(4.0 * Math.asin(Math.min(1.0, chord / 2.0)));
    }
}
