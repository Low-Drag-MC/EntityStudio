package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A rig made from a skeleton: one control a bone, holding that bone's own transform from its parent, so that animating
 * the controls is animating the bones one by one. Its backwards solve reads a pose back into the controls: what lets
 * keys be laid over a body's animation, and a clip be read into keys.
 *
 * <p>Each control is named after its bone (a key of another type, so the two do not clash), hangs under its parent
 * bone's control, and is an Euler transform: location, rotation in degrees, scale.
 *
 * @implNote Unreal's {@code UFKControlRig}, whose controls are {@code <bone>_CONTROL} Euler transforms parented as the
 *     bones are. Not here: its float control for each curve, and its apply modes (Replace / Additive / Direct): how
 *     a rig is laid over a pose is the layer's to say ({@code ControlRigLayer}), not the rig's.
 */
public final class FkRig {

    /**
     * Each skeleton's rig while something runs it. Held weakly both ways: the rig keeps its skeleton, and a map value
     * that keeps its own key keeps the entry for ever.
     */
    private static final Map<Skeleton, Made> MADE = new WeakHashMap<>();

    /** A skeleton's rig, and its controls' names joint by joint (a rig's names are cleaned of what it will not take). */
    private record Made(WeakReference<ControlRigDefinition> definition, String[] controlNames) {}

    /** A ring a control, sized to its bone between these, in blocks across. */
    private static final float MIN_SHAPE = 0.06f;

    private static final float MAX_SHAPE = 0.4f;
    private static final int SHAPE_COLOR = 0xFF3E9BFF;

    private FkRig() {}

    /** Each bone's length: to its farthest child, or as far from its parent as it is for one with none. */
    private static float[] lengths(Skeleton skeleton, LocalPose bind) {
        int count = skeleton.jointCount();
        float[] own = new float[count];
        float[] lengths = new float[count];
        for (int joint = 0; joint < count; joint++) {
            own[joint] = (float) Math.sqrt(bind.tx(joint) * bind.tx(joint)
                    + bind.ty(joint) * bind.ty(joint)
                    + bind.tz(joint) * bind.tz(joint));
            int parent = skeleton.joint(joint).parent();
            if (parent >= 0) {
                lengths[parent] = Math.max(lengths[parent], own[joint]);
            }
        }
        for (int joint = 0; joint < count; joint++) {
            if (lengths[joint] == 0f) {
                lengths[joint] = own[joint];
            }
        }
        return lengths;
    }

    /** The FK rig for a skeleton, made once for each skeleton and shared by every body running it. */
    public static ControlRigDefinition definition(Skeleton skeleton) {
        synchronized (MADE) {
            Made known = MADE.get(skeleton);
            ControlRigDefinition definition =
                    known == null ? null : known.definition().get();
            if (definition == null) {
                String[] names = new String[skeleton.jointCount()];
                definition = make(skeleton, names);
                MADE.put(skeleton, new Made(new WeakReference<>(definition), names));
            }
            return definition;
        }
    }

    /** The name of the control of joint {@code joint}: its bone's, unless the rig had to clean it. */
    public static String controlName(Skeleton skeleton, int joint) {
        synchronized (MADE) {
            Made known = MADE.get(skeleton);
            if (known == null) {
                definition(skeleton);
                known = MADE.get(skeleton);
            }
            return known.controlNames()[joint];
        }
    }

    /** {@code names} filled as the hierarchy is built, which is at once. */
    private static ControlRigDefinition make(Skeleton skeleton, String[] names) {
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        String[] bones = new String[skeleton.jointCount()];
        return ControlRigDefinition.builder()
                .hierarchy(controller -> {
                    List<RigBoneElement> imported = controller.importBones(skeleton, true);
                    RigControlElement[] controls = new RigControlElement[skeleton.jointCount()];
                    float[] lengths = lengths(skeleton, bind);
                    Trs local = new Trs();
                    Trs shape = new Trs();
                    RigControlValue value = new RigControlValue();
                    for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                        int parent = skeleton.joint(joint).parent();
                        local.translation.set(bind.tx(joint), bind.ty(joint), bind.tz(joint));
                        local.rotation.set(bind.rx(joint), bind.ry(joint), bind.rz(joint), bind.rw(joint));
                        local.scale.set(bind.sx(joint), bind.sy(joint), bind.sz(joint));
                        RigControlSettings settings = new RigControlSettings(RigControlType.EULER_TRANSFORM);
                        settings.shapeColor = SHAPE_COLOR;
                        value.setIdentity(RigControlType.EULER_TRANSFORM)
                                .fromTransform(
                                        local,
                                        RigControlType.EULER_TRANSFORM,
                                        settings.primaryAxis,
                                        settings.rotationOrder());
                        shape.identity();
                        shape.scale.set(Math.max(MIN_SHAPE, Math.min(MAX_SHAPE, lengths[joint] * 0.4f)));
                        controls[joint] = controller.addControl(
                                imported.get(joint).key().name(),
                                parent < 0 ? null : controls[parent],
                                settings,
                                value,
                                null,
                                shape);
                        bones[joint] = imported.get(joint).key().name();
                        names[joint] = controls[joint].key().name();
                    }
                })
                .logic(() -> new Logic(bones, names))
                .build();
    }

    /** The rate a clip is read at: 1 to 240 frames a second, 30 for one that is no rate. */
    public static float framesPerSecond(float frameRate) {
        return ClipFrames.rate(frameRate);
    }

    /** {@link #framesOf(Clip, Skeleton, float, boolean)} as a body playing the clip shows it. */
    public static List<float[]> framesOf(Clip clip, Skeleton skeleton, float frameRate) {
        return framesOf(clip, skeleton, frameRate, false);
    }

    /**
     * A clip as the FK rig's control values, frame by frame: {@code frameRate} frames a second from its start to its
     * end (the end always one, {@link ClipFrames}), each {@code 9 × joints} numbers, a joint's nine in
     * {@link RigControlChannels} order (location, rotation in degrees in the controls' order, scale). Each frame's
     * angles are the ones nearest the frame before, so a turn past 180° goes on turning rather than jumping back.
     *
     * @param asAuthored the clip as its file has it ({@link ClipFrames#authoredPose}): its root lock ignored and a
     *     looping clip's end its own, for keys that are to be baked back into it. Otherwise as a body playing it shows
     *     it: locked, and a looping clip's end its start
     */
    public static List<float[]> framesOf(Clip clip, Skeleton skeleton, float frameRate, boolean asAuthored) {
        ClipBinding binding = ClipBinding.bind(clip, skeleton);
        SampleCursors cursors = new SampleCursors(clip);
        LocalPose pose = new LocalPose(skeleton.jointCount());
        EulerRotationOrder order = new RigControlSettings(RigControlType.EULER_TRANSFORM).rotationOrder();
        int frames = ClipFrames.count(clip.duration(), frameRate);
        List<float[]> out = new ArrayList<>(frames);
        Quaternionf rotation = new Quaternionf();
        Vector3f euler = new Vector3f();
        float[] previous = null;
        for (int frame = 0; frame < frames; frame++) {
            float time = ClipFrames.time(frame, clip.duration(), frameRate);
            if (asAuthored) {
                ClipFrames.authoredPose(clip, binding, cursors, skeleton, time, pose);
            } else {
                skeleton.copyBindPoseTo(pose);
                clip.sample(time, binding, pose, cursors);
                // what the import lifted off the root goes back on, as a clip played on a body has it: its height and
                // heading (its travel does not, a clip player never moving its body), or held at the first frame
                RootMotionTrack motion = clip.rootMotion();
                if (motion != null && clip.forceRootLock()) {
                    binding.lockRoot(pose, motion);
                } else if (motion != null) {
                    binding.addRootMotion(pose, motion, time);
                }
            }
            float[] values = new float[skeleton.jointCount() * RigControlChannels.MAX];
            for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                int at = joint * RigControlChannels.MAX;
                values[at] = pose.tx(joint);
                values[at + 1] = pose.ty(joint);
                values[at + 2] = pose.tz(joint);
                rotation.set(pose.rx(joint), pose.ry(joint), pose.rz(joint), pose.rw(joint));
                if (previous == null) {
                    order.fromQuaternion(rotation, euler);
                } else {
                    euler.set(previous[at + 3], previous[at + 4], previous[at + 5]);
                    order.fromQuaternion(rotation, euler, euler);
                }
                values[at + 3] = euler.x;
                values[at + 4] = euler.y;
                values[at + 5] = euler.z;
                values[at + 6] = pose.sx(joint);
                values[at + 7] = pose.sy(joint);
                values[at + 8] = pose.sz(joint);
            }
            out.add(values);
            previous = values;
        }
        return out;
    }

    /** Each bone the transform its control holds, forwards; each control its bone's, backwards. */
    private static final class Logic implements RigLogic {
        /** Joint by joint, parents first: a bone's name and its control's, which the rig may have had to clean. */
        private final String[] boneNames;

        private final String[] controlNames;
        private RigBoneElement[] bones = new RigBoneElement[0];
        private RigControlElement[] controls = new RigControlElement[0];
        private int topology = -1;
        private RigHierarchy pairedIn;
        private final RigControlValue value = new RigControlValue();
        private final Trs local = new Trs();

        Logic(String[] boneNames, String[] controlNames) {
            this.boneNames = boneNames;
            this.controlNames = controlNames;
        }

        /** The bones and their controls, paired again whenever the elements change. */
        private void pair(RigHierarchy hierarchy) {
            if (hierarchy == pairedIn && hierarchy.topologyVersion() == topology) {
                return;
            }
            pairedIn = hierarchy;
            topology = hierarchy.topologyVersion();
            RigBoneElement[] foundBones = new RigBoneElement[boneNames.length];
            RigControlElement[] foundControls = new RigControlElement[boneNames.length];
            int count = 0;
            for (int joint = 0; joint < boneNames.length; joint++) {
                RigBoneElement bone = hierarchy.findBone(boneNames[joint]);
                RigControlElement control = hierarchy.findControl(controlNames[joint]);
                if (bone != null && control != null) {
                    foundBones[count] = bone;
                    foundControls[count] = control;
                    count++;
                }
            }
            bones = Arrays.copyOf(foundBones, count);
            controls = Arrays.copyOf(foundControls, count);
        }

        @Override
        public void forwardsSolve(RigContext context) {
            RigHierarchy hierarchy = context.hierarchy();
            pair(hierarchy);
            for (int i = 0; i < bones.length; i++) {
                RigControlElement control = controls[i];
                RigControlSettings settings = control.settings();
                hierarchy
                        .getControlValue(control, RigControlValueType.CURRENT, value)
                        .toTransform(settings.controlType, settings.primaryAxis, settings.rotationOrder(), local);
                hierarchy.setLocalTransform(bones[i], local, true);
            }
        }

        @Override
        public void backwardsSolve(RigContext context) {
            RigHierarchy hierarchy = context.hierarchy();
            pair(hierarchy);
            for (int i = 0; i < bones.length; i++) {
                RigControlElement control = controls[i];
                RigControlSettings settings = control.settings();
                hierarchy.getLocalTransform(bones[i], local);
                hierarchy
                        .getControlValue(control, RigControlValueType.CURRENT, value)
                        .fromTransform(local, settings.controlType, settings.primaryAxis, settings.rotationOrder());
                hierarchy.setControlValue(control, value, RigControlValueType.CURRENT);
            }
        }
    }
}
