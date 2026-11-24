package com.lowdragmc.entitystudio.runtime.controlrig;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A rig laid over a pose (doc 70 §13.13): the three ways its keys meet the pose, its weight, a frame's keys being that
 * frame's, and a rig of its own as well as one made from the skeleton.
 */
class ControlRigLayerTest {

    private static final float EPS = 1e-4f;
    private static final float NAN = Float.NaN;
    private static final int SPINE = 1;
    private static final int ARM = 2;

    private static Skeleton skeleton() {
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(SPINE, 0f, 1f, 0f);
        bind.setTranslation(ARM, 0f, 1f, 0f);
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)}, bind);
    }

    /** What an animation would make of it: the spine half a block aside, the arm turned 30° about Z. */
    private static LocalPose animated(Skeleton skeleton) {
        LocalPose pose = new LocalPose(3);
        skeleton.copyBindPoseTo(pose);
        pose.setTranslation(SPINE, 0.5f, 1f, 0f);
        Quaternionf turn = new Quaternionf().rotationZ((float) Math.toRadians(30));
        pose.setRotation(ARM, turn.x, turn.y, turn.z, turn.w);
        return pose;
    }

    private static ControlRigLayer fk(Skeleton skeleton, ControlRigLayer.Blend blend) {
        return new ControlRigLayer(FkRig.definition(skeleton), skeleton, blend, 0);
    }

    private static float[] transform(float... nine) {
        return nine;
    }

    private static float turnZ(LocalPose pose, int joint) {
        Quaternionf q = new Quaternionf(pose.rx(joint), pose.ry(joint), pose.rz(joint), pose.rw(joint));
        return (float) Math.toDegrees(q.getEulerAnglesXYZ(new Vector3f()).z);
    }

    @Test
    void overrideReplacesTheKeyedChannelsAndLeavesTheAnimationElsewhere() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("arm", transform(NAN, NAN, NAN, NAN, NAN, 90f, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        assertEquals(90f, turnZ(pose, ARM), 1e-2f, "the keyed turn");
        assertEquals(1f, pose.ty(ARM), EPS, "the arm's place, not keyed, is the animation's");
        assertEquals(0.5f, pose.tx(SPINE), EPS, "a bone not keyed is the animation's");
    }

    @Test
    void absoluteIsTheRigAsAuthoredWithItsKeys() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.ABSOLUTE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("spine", transform(NAN, 2f, NAN, NAN, NAN, NAN, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        assertEquals(2f, pose.ty(SPINE), EPS, "keyed");
        assertEquals(0f, pose.tx(SPINE), EPS, "not keyed: the rig's own value, the bind pose, not the animation's");
        assertEquals(0f, turnZ(pose, ARM), 1e-2f, "and so for every bone the rig has");
    }

    @Test
    void additiveAddsItsKeysToTheAnimation() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.ADDITIVE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("spine", transform(0.25f, NAN, NAN, NAN, NAN, NAN, 2f, NAN, NAN));
        layer.key("arm", transform(NAN, NAN, NAN, NAN, NAN, 15f, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        assertEquals(0.75f, pose.tx(SPINE), EPS);
        assertEquals(2f, pose.sx(SPINE), EPS, "a scale is multiplied");
        assertEquals(1f, pose.sy(SPINE), EPS);
        assertEquals(45f, turnZ(pose, ARM), 1e-2f);
    }

    @Test
    void theWeightBlendsTheRigInFromTheAnimation() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 0.25f);
        layer.key("spine", transform(2.5f, NAN, NAN, NAN, NAN, NAN, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        assertEquals(1f, pose.tx(SPINE), EPS, "a quarter of the way from 0.5 to 2.5");

        LocalPose untouched = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 0f);
        layer.key("spine", transform(2.5f, NAN, NAN, NAN, NAN, NAN, NAN, NAN, NAN));
        layer.apply(skeleton, untouched);
        assertEquals(0.5f, untouched.tx(SPINE), EPS, "none of it");
    }

    @Test
    void aFramesKeysAreThatFramesAlone() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("spine", transform(3f, NAN, NAN, NAN, NAN, NAN, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        assertEquals(3f, pose.tx(SPINE), EPS);

        LocalPose next = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("arm", transform(NAN, NAN, NAN, NAN, NAN, 60f, NAN, NAN, NAN));
        layer.apply(skeleton, next);
        assertEquals(0.5f, next.tx(SPINE), EPS, "the spine, not keyed this frame, is the animation's again");
        assertEquals(60f, turnZ(next, ARM), 1e-2f, "and the name in its place is found");
    }

    @Test
    void aControlTheRigHasNotGotKeysNothing() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("tail", transform(9f, 9f, 9f, 9f, 9f, 9f, 9f, 9f, 9f));
        layer.apply(skeleton, pose);
        LocalPose expected = animated(skeleton);
        for (int joint = 0; joint < 3; joint++) {
            assertEquals(expected.tx(joint), pose.tx(joint), EPS);
            assertEquals(expected.ty(joint), pose.ty(joint), EPS);
            assertEquals(Math.abs(expected.rw(joint)), Math.abs(pose.rw(joint)), EPS);
        }
    }

    /** Lifts the spine by its Lift control, from wherever the pose handed in has it. */
    private static final class Lifter implements RigLogic {
        private final Trs scratch = new Trs();
        private final RigControlValue value = new RigControlValue();

        @Override
        public void forwardsSolve(RigContext context) {
            RigHierarchy hierarchy = context.hierarchy();
            RigBoneElement spine = hierarchy.findBone("spine");
            hierarchy.getLocalTransform(spine, scratch);
            scratch.translation.y += hierarchy
                    .getControlValue(hierarchy.findControl("Lift"), RigControlValueType.CURRENT, value)
                    .getFloat();
            hierarchy.setLocalTransform(spine, scratch, true);
        }
    }

    private static ControlRigDefinition lifter() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addControl(
                        "Lift", null, new RigControlSettings(RigControlType.FLOAT), null, null, null))
                .logic(Lifter::new)
                .build();
    }

    /** Review H2: a rig that cannot read the pose back is keyed from where it has its controls, every frame. */
    @Test
    void aRigThatCannotReadThePoseBackIsKeyedFromItsOwnControlsEachFrame() {
        Skeleton skeleton = skeleton();
        ControlRigLayer adds = new ControlRigLayer(lifter(), skeleton, ControlRigLayer.Blend.ADDITIVE, 0);
        for (int frame = 0; frame < 3; frame++) {
            LocalPose pose = animated(skeleton);
            adds.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
            adds.key("Lift", new float[] {1f});
            adds.apply(skeleton, pose);
            assertEquals(2f, pose.ty(SPINE), EPS, "the same lift each frame, not one more each frame: " + frame);
        }
        ControlRigLayer sets = new ControlRigLayer(lifter(), skeleton, ControlRigLayer.Blend.ABSOLUTE, 0);
        LocalPose pose = animated(skeleton);
        sets.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        sets.key("Lift", new float[] {2f});
        sets.apply(skeleton, pose);
        assertEquals(3f, pose.ty(SPINE), EPS);
        LocalPose next = animated(skeleton);
        sets.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        sets.apply(skeleton, next);
        assertEquals(1f, next.ty(SPINE), EPS, "not keyed (a hold let go of): the control as the rig has it again");
    }

    /** Review M5 (editor): weighed out, the rig runs only for whoever looks at it, and the pose is left alone. */
    @Test
    void weighedOutTheRigRunsOnlyWhileSomebodyLooksAtIt() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        Trs standing = new Trs();
        standing.translation.set(5f, 0f, 0f);
        LocalPose pose = animated(skeleton);
        layer.frame(standing, RigWorld.NONE, 0.05f, 0f);
        layer.key("arm", transform(NAN, NAN, NAN, NAN, NAN, 90f, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        RigControlValue unrun = layer.rig()
                .hierarchy()
                .getControlValue(
                        layer.rig().hierarchy().findControl("arm"), RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(0f, unrun.values[5], 1e-2f, "nobody looking: not run, its key not in");
        layer.frame(standing, RigWorld.NONE, 0.05f, 0f);
        layer.key("arm", transform(NAN, NAN, NAN, NAN, NAN, 90f, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        RigControlValue arm = layer.rig()
                .hierarchy()
                .getControlValue(
                        layer.rig().hierarchy().findControl("arm"), RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(90f, arm.values[5], 1e-2f, "looked at the frame before: run, its keys in");
        assertEquals(5f, layer.rig().context().toWorldTransform().translation.x, EPS, "and stood where the body is");
        assertEquals(30f, turnZ(pose, ARM), 1e-2f, "the pose the animation's all the same");
    }

    @Test
    void keysMadeForAnotherKindOfControlKeyNothing() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("spine", RigControlType.FLOAT, new float[] {7f});
        layer.apply(skeleton, pose);
        assertEquals(0.5f, pose.tx(SPINE), EPS, "a number keyed for a control the rig has as a transform");
        LocalPose keyed = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("spine", RigControlType.EULER_TRANSFORM, transform(7f, NAN, NAN, NAN, NAN, NAN, NAN, NAN, NAN));
        layer.apply(skeleton, keyed);
        assertEquals(7f, keyed.tx(SPINE), EPS, "and the same name keyed as what it is");
    }

    @Test
    void aFramesTimePassesOnceHoweverOftenThePoseIsAskedAgain() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        layer.frame(new Trs(), RigWorld.NONE, 0.5f, 1f);
        layer.apply(skeleton, animated(skeleton));
        layer.apply(skeleton, animated(skeleton));
        assertEquals(0.5f, layer.rig().absoluteTime(), EPS);
    }

    @Test
    void aWeightThatIsNoNumberIsNone() {
        Skeleton skeleton = skeleton();
        ControlRigLayer layer = fk(skeleton, ControlRigLayer.Blend.OVERRIDE);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, Float.NaN, Float.NaN);
        layer.key("spine", transform(4f, NAN, NAN, NAN, NAN, NAN, NAN, NAN, NAN));
        layer.apply(skeleton, pose);
        assertEquals(0.5f, pose.tx(SPINE), EPS);
    }

    @Test
    void aRigOfItsOwnIsHandedThePoseAndKeyed() {
        Skeleton skeleton = skeleton();
        ControlRigDefinition lifter = ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addControl(
                        "Lift", null, new RigControlSettings(RigControlType.FLOAT), null, null, null))
                .logic(Lifter::new)
                .build();
        ControlRigLayer layer = new ControlRigLayer(lifter, skeleton, ControlRigLayer.Blend.ABSOLUTE, 0);
        LocalPose pose = animated(skeleton);
        layer.frame(new Trs(), RigWorld.NONE, 0.05f, 1f);
        layer.key("Lift", new float[] {2f});
        layer.apply(skeleton, pose);
        assertEquals(3f, pose.ty(SPINE), EPS, "lifted from where the animation had it");
        assertEquals(0.5f, pose.tx(SPINE), EPS, "and the rest of it the animation's");
        assertEquals(30f, turnZ(pose, ARM), 1e-2f);
    }
}
