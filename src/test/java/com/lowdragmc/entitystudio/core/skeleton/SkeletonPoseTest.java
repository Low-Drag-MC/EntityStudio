package com.lowdragmc.entitystudio.core.skeleton;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkeletonPoseTest {
    private static final float EPS = 1e-5f;

    @Test
    void rejectsNonTopologicalOrderAndDuplicateNames() {
        LocalPose bind = new LocalPose(2);
        assertThrows(IllegalArgumentException.class, () -> new Skeleton(
                new Joint[]{new Joint("a", 1), new Joint("b", -1)}, bind));   // parent after child
        assertThrows(IllegalArgumentException.class, () -> new Skeleton(
                new Joint[]{new Joint("a", -1), new Joint("a", 0)}, bind));   // duplicate name
    }

    @Test
    void indexOfResolvesNames() {
        Skeleton skeleton = new Skeleton(
                new Joint[]{new Joint("Root", -1), new Joint("Hips", 0)}, new LocalPose(2));
        assertEquals(0, skeleton.indexOf("Root"));
        assertEquals(1, skeleton.indexOf("Hips"));
        assertEquals(-1, skeleton.indexOf("Missing"));
    }

    @Test
    void modelPoseComposesParentChain() {
        // root translated (1,0,0) and rotated 90 deg around Z; child at local (0,1,0)
        // rotZ90 maps (0,1,0) -> (-1,0,0), so child model position = (1,0,0) + (-1,0,0) = (0,0,0)
        LocalPose pose = new LocalPose(2);
        pose.setTranslation(0, 1f, 0f, 0f);
        Quaternionf rotZ90 = new Quaternionf().rotateZ((float) Math.PI / 2);
        pose.setRotation(0, rotZ90.x, rotZ90.y, rotZ90.z, rotZ90.w);
        pose.setTranslation(1, 0f, 1f, 0f);

        Skeleton skeleton = new Skeleton(
                new Joint[]{new Joint("Root", -1), new Joint("Child", 0)}, new LocalPose(2));
        ModelPose modelPose = new ModelPose(2);
        modelPose.computeFrom(skeleton, pose);

        Vector3f childOrigin = modelPose.matrix(1).transformPosition(new Vector3f(0, 0, 0));
        assertEquals(0f, childOrigin.x, EPS);
        assertEquals(0f, childOrigin.y, EPS);
        assertEquals(0f, childOrigin.z, EPS);

        Vector3f rootOrigin = modelPose.matrix(0).transformPosition(new Vector3f(0, 0, 0));
        assertEquals(1f, rootOrigin.x, EPS);
    }

    @Test
    void nonUniformScalePropagatesToChildren() {
        LocalPose pose = new LocalPose(2);
        pose.setScale(0, 2f, 1f, 1f);
        pose.setTranslation(1, 1f, 1f, 0f);
        Skeleton skeleton = new Skeleton(
                new Joint[]{new Joint("Root", -1), new Joint("Child", 0)}, new LocalPose(2));
        ModelPose modelPose = new ModelPose(2);
        modelPose.computeFrom(skeleton, pose);
        Vector3f childOrigin = modelPose.matrix(1).transformPosition(new Vector3f());
        assertEquals(2f, childOrigin.x, EPS);   // x scaled by parent
        assertEquals(1f, childOrigin.y, EPS);
    }

    @Test
    void boneMaskSubtreeSelection() {
        // Root -> Spine -> Head, Root -> Leg; Spine subtree = {Spine, Head}
        Skeleton skeleton = new Skeleton(new Joint[]{
                new Joint("Root", -1), new Joint("Spine", 0), new Joint("Head", 1), new Joint("Leg", 0)},
                new LocalPose(4));
        BoneMask mask = BoneMask.empty(4);
        mask.set(3);                            // unrelated joint already set
        mask.setWithChildren(skeleton, 1);
        assertTrue(mask.test(1));
        assertTrue(mask.test(2));
        assertTrue(mask.test(3));               // untouched
        assertFalse(mask.test(0));              // parent not included
    }

    @Test
    void bindPoseIsCopiedNotShared() {
        LocalPose bind = new LocalPose(1);
        bind.setTranslation(0, 5f, 0f, 0f);
        Skeleton skeleton = new Skeleton(new Joint[]{new Joint("Root", -1)}, bind);
        bind.setTranslation(0, 9f, 0f, 0f);     // mutate the input afterwards

        LocalPose out = new LocalPose(1);
        skeleton.copyBindPoseTo(out);
        Vector3f v = new Vector3f();
        out.getTranslation(0, v);
        assertEquals(5f, v.x, EPS);
    }
}
