package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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

    private static final Map<Skeleton, ControlRigDefinition> MADE = Collections.synchronizedMap(new WeakHashMap<>());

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
        return MADE.computeIfAbsent(skeleton, FkRig::make);
    }

    private static ControlRigDefinition make(Skeleton skeleton) {
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        return ControlRigDefinition.builder()
                .hierarchy(controller -> {
                    List<RigBoneElement> bones = controller.importBones(skeleton, true);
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
                                bones.get(joint).key().name(),
                                parent < 0 ? null : controls[parent],
                                settings,
                                value,
                                null,
                                shape);
                    }
                })
                .logic(Logic::new)
                .build();
    }

    /**
     * A clip as the FK rig's control values, frame by frame: {@code frameRate} frames a second from its start to its
     * end (the end always one), each {@code 9 × joints} numbers, a joint's nine in {@link RigControlChannels} order
     * (location, rotation in degrees in the controls' order, scale). Each frame's angles are the ones nearest the frame
     * before, so a turn past 180° goes on turning rather than jumping back.
     */
    public static List<float[]> framesOf(Clip clip, Skeleton skeleton, float frameRate) {
        ClipBinding binding = ClipBinding.bind(clip, skeleton);
        SampleCursors cursors = new SampleCursors(clip);
        LocalPose pose = new LocalPose(skeleton.jointCount());
        EulerRotationOrder order = new RigControlSettings(RigControlType.EULER_TRANSFORM).rotationOrder();
        float step = 1f / Math.max(1f, frameRate);
        int frames = Math.max(1, (int) Math.ceil(clip.duration() / step - 1e-4f)) + 1;
        List<float[]> out = new ArrayList<>(frames);
        Quaternionf rotation = new Quaternionf();
        Vector3f euler = new Vector3f();
        float[] previous = null;
        for (int frame = 0; frame < frames; frame++) {
            skeleton.copyBindPoseTo(pose);
            float time = Math.min(frame * step, clip.duration());
            clip.sample(time, binding, pose, cursors);
            // what the import lifted off the root goes back on, as a clip played on a body has it: its height and
            // heading (its travel does not, a clip player never moving its body), or held at the first frame
            RootMotionTrack motion = clip.rootMotion();
            if (motion != null && clip.forceRootLock()) {
                binding.lockRoot(pose, motion);
            } else if (motion != null) {
                binding.addRootRise(pose, motion.riseAt(time));
                binding.addRootTurn(pose, motion.turnAt(time));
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
        private RigBoneElement[] bones = new RigBoneElement[0];
        private RigControlElement[] controls = new RigControlElement[0];
        private int topology = -1;
        private RigHierarchy pairedIn;
        private final RigControlValue value = new RigControlValue();
        private final Trs local = new Trs();

        /** The bones and their controls, parents first, paired again whenever the elements change. */
        private void pair(RigHierarchy hierarchy) {
            if (hierarchy == pairedIn && hierarchy.topologyVersion() == topology) {
                return;
            }
            pairedIn = hierarchy;
            topology = hierarchy.topologyVersion();
            List<RigElement> all = hierarchy.elementsOfType(RigElementType.BONE);
            RigBoneElement[] foundBones = new RigBoneElement[all.size()];
            RigControlElement[] foundControls = new RigControlElement[all.size()];
            int count = 0;
            for (RigElement element : all) {
                RigControlElement control = hierarchy.findControl(element.key().name());
                if (control != null) {
                    foundBones[count] = (RigBoneElement) element;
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
