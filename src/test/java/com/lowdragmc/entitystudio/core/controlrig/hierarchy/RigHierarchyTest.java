package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * {@link RigHierarchy}: that local and global stay one fact however they are written, that a write does to the
 * children what it was told to, that parents blend as weighted, and that a control is its value under its offset.
 *
 * <p>Expected transforms are composed here with matrices, never read back from the hierarchy.
 */
class RigHierarchyTest {

    private static final float EPS = 1e-4f;

    // ---------------------------------------------------------------------------------------------- fixtures

    private static Trs trs(float tx, float ty, float tz, float yawDegrees, float pitchDegrees, float scale) {
        Trs t = new Trs();
        t.translation.set(tx, ty, tz);
        t.rotation.rotateY((float) Math.toRadians(yawDegrees)).rotateX((float) Math.toRadians(pitchDegrees));
        t.scale.set(scale);
        return t;
    }

    private static Trs move(float tx, float ty, float tz) {
        return trs(tx, ty, tz, 0f, 0f, 1f);
    }

    private static Matrix4f matrix(Trs t) {
        return t.toMatrix(new Matrix4f());
    }

    /** {@code parent · local} for each in turn: what a chain of locals comes to. */
    private static Matrix4f compose(Trs... chain) {
        Matrix4f m = new Matrix4f();
        for (Trs t : chain) {
            m.mul(matrix(t));
        }
        return m;
    }

    private static void assertMatrix(Matrix4f expected, Trs actual) {
        assertMatrix(expected, matrix(actual));
    }

    private static void assertMatrix(Matrix4f expected, Matrix4f actual) {
        float[] e = expected.get(new float[16]);
        float[] a = actual.get(new float[16]);
        for (int i = 0; i < 16; i++) {
            assertEquals(e[i], a[i], EPS, () -> "expected\n" + expected + "but was\n" + actual);
        }
    }

    private static final Trs ROOT = trs(1f, 2f, 3f, 30f, 10f, 1f);
    private static final Trs MID = trs(0f, 1.5f, 0.25f, -50f, 20f, 1f);
    private static final Trs TIP = trs(0.5f, 1f, -0.5f, 15f, -35f, 1f);

    /** Three bones in a chain: root, mid, tip. */
    private static final class Chain {
        final RigHierarchy hierarchy = new RigHierarchy();
        final RigBoneElement root;
        final RigBoneElement mid;
        final RigBoneElement tip;

        Chain() {
            RigHierarchyController c = hierarchy.controller();
            root = c.addBone("root", null, ROOT);
            mid = c.addBone("mid", root, MID);
            tip = c.addBone("tip", mid, TIP);
        }

        Trs global(RigTransformElement e) {
            return hierarchy.getGlobalTransform(e, new Trs());
        }

        Trs local(RigTransformElement e) {
            return hierarchy.getLocalTransform(e, new Trs());
        }
    }

    // ---------------------------------------------------------------------------------------- local and global

    @Test
    void aGlobalTransformIsTheLocalOnesComposedDownTheChain() {
        Chain c = new Chain();
        assertMatrix(compose(ROOT), c.global(c.root));
        assertMatrix(compose(ROOT, MID), c.global(c.mid));
        assertMatrix(compose(ROOT, MID, TIP), c.global(c.tip));
        assertMatrix(compose(ROOT, MID, TIP), c.hierarchy.getInitialGlobalTransform(c.tip, new Trs()));
    }

    @Test
    void aReadComputesOnlyWhatIsStale() {
        Chain c = new Chain();
        assertTrue(c.hierarchy.isDirty(c.tip, RigTransformType.CURRENT_GLOBAL), "nothing has asked for it yet");
        c.global(c.mid);
        assertFalse(c.hierarchy.isDirty(c.root, RigTransformType.CURRENT_GLOBAL));
        assertFalse(c.hierarchy.isDirty(c.mid, RigTransformType.CURRENT_GLOBAL));
        assertTrue(c.hierarchy.isDirty(c.tip, RigTransformType.CURRENT_GLOBAL), "reading mid does not compute tip");
        c.global(c.tip);
        c.hierarchy.setLocalTransform(c.mid, move(0f, 2f, 0f), true);
        assertFalse(c.hierarchy.isDirty(c.root, RigTransformType.CURRENT_GLOBAL), "a write does not reach upward");
        assertTrue(c.hierarchy.isDirty(c.mid, RigTransformType.CURRENT_GLOBAL));
        assertTrue(c.hierarchy.isDirty(c.tip, RigTransformType.CURRENT_GLOBAL));
    }

    @Test
    void aGlobalWriteThatAffectsChildrenCarriesThemAlong() {
        Chain c = new Chain();
        Trs newMid = trs(4f, -1f, 2f, 100f, -20f, 1f);
        c.hierarchy.setGlobalTransform(c.mid, newMid, true);
        assertMatrix(compose(newMid), c.global(c.mid));
        assertMatrix(compose(newMid, TIP), c.global(c.tip));
        assertMatrix(compose(TIP), c.local(c.tip));
        // mid's local is what puts it there under the root
        assertMatrix(compose(ROOT).invert().mul(matrix(newMid)), c.local(c.mid));
        assertMatrix(compose(ROOT), c.global(c.root));
    }

    @Test
    void aGlobalWriteThatDoesNotAffectChildrenLeavesThemWhereTheyWere() {
        Chain c = new Chain();
        Matrix4f tipBefore = compose(ROOT, MID, TIP);
        Trs newMid = trs(4f, -1f, 2f, 100f, -20f, 1f);
        c.hierarchy.setGlobalTransform(c.mid, newMid, false);
        assertMatrix(compose(newMid), c.global(c.mid));
        assertMatrix(tipBefore, c.global(c.tip));
        assertMatrix(matrix(newMid).invert().mul(tipBefore), c.local(c.tip));
    }

    @Test
    void aLocalWriteThatDoesNotAffectChildrenLeavesThemWhereTheyWere() {
        Chain c = new Chain();
        Matrix4f tipBefore = compose(ROOT, MID, TIP);
        Trs newMidLocal = trs(-2f, 0.5f, 1f, 45f, 45f, 1f);
        c.hierarchy.setLocalTransform(c.mid, newMidLocal, false);
        assertMatrix(compose(ROOT, newMidLocal), c.global(c.mid));
        assertMatrix(tipBefore, c.global(c.tip));
    }

    @Test
    void aLocalDerivedFromAGlobalGivesThatGlobalBackUnderANonUniformScale() {
        RigHierarchy h = new RigHierarchy();
        Trs squashed = trs(1f, 0f, 2f, 40f, 25f, 1f);
        squashed.scale.set(2f, 0.5f, 3f);
        RigBoneElement parent = h.controller().addBone("parent", null, squashed);
        RigBoneElement child = h.controller().addBone("child", parent, move(0f, 1f, 0f));
        Trs wanted = trs(3f, 4f, -1f, -75f, 10f, 1f);
        wanted.scale.set(2f, 0.5f, 3f);
        h.setGlobalTransform(child, wanted, true);
        Trs local = h.getLocalTransform(child, new Trs());
        // written back as a local transform, the global one has to be derived again, through the parent
        h.setLocalTransform(child, move(9f, 9f, 9f), true);
        h.setLocalTransform(child, local, true);
        Trs back = h.getGlobalTransform(child, new Trs());
        assertEquals(wanted.translation.x, back.translation.x, EPS);
        assertEquals(wanted.translation.y, back.translation.y, EPS);
        assertEquals(wanted.translation.z, back.translation.z, EPS);
        assertTrue(wanted.nearlyEquals(back, 1e-3f), () -> wanted + " vs " + back);
    }

    @Test
    void aWriteOfWhatIsAlreadyThereTellsNobody() {
        Chain c = new Chain();
        c.global(c.tip);
        int before = c.hierarchy.poseVersion();
        c.hierarchy.setLocalTransform(c.mid, MID, true);
        assertEquals(before, c.hierarchy.poseVersion());
        assertFalse(c.hierarchy.isDirty(c.tip, RigTransformType.CURRENT_GLOBAL));
    }

    @Test
    void initialAndCurrentAreSeparatePoses() {
        Chain c = new Chain();
        Trs moved = move(0f, 5f, 0f);
        c.hierarchy.setLocalTransform(c.mid, moved, true);
        assertMatrix(compose(ROOT, moved, TIP), c.global(c.tip));
        assertMatrix(compose(ROOT, MID, TIP), c.hierarchy.getInitialGlobalTransform(c.tip, new Trs()));
        c.hierarchy.setInitialLocalTransform(c.mid, move(1f, 1f, 1f), true);
        assertMatrix(compose(ROOT, moved, TIP), c.global(c.tip));
        assertMatrix(compose(ROOT, move(1f, 1f, 1f), TIP), c.hierarchy.getInitialGlobalTransform(c.tip, new Trs()));
    }

    // -------------------------------------------------------------------------------------------------- nulls

    @Test
    void aNullKeepsItsPlaceWhenItsParentIsWrittenWithoutAffectingChildren() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        Trs nullLocal = trs(0.5f, 0f, 0f, 20f, 0f, 1f);
        Trs underLocal = move(0f, 0f, 1f);
        RigNullElement nul = ctl.addNull("space", c.mid, nullLocal, false);
        RigBoneElement under = ctl.addBone("under", nul, underLocal);
        Matrix4f nullBefore = compose(ROOT, MID, nullLocal);
        Matrix4f underBefore = compose(ROOT, MID, nullLocal, underLocal);
        assertMatrix(underBefore, c.global(under));

        Trs newMid = trs(4f, -1f, 2f, 100f, -20f, 1f);
        c.hierarchy.setGlobalTransform(c.mid, newMid, false);
        assertMatrix(nullBefore, c.global(nul));
        assertMatrix(underBefore, c.global(under));
        assertMatrix(matrix(newMid).invert().mul(nullBefore), c.local(nul));
        assertMatrix(compose(underLocal), c.local(under));
    }

    @Test
    void twoParentsBlendByTheirWeights() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement a = ctl.addBone("a", null, move(0f, 0f, 0f));
        RigBoneElement b = ctl.addBone("b", null, trs(4f, 2f, 0f, 90f, 0f, 1f));
        RigNullElement nul = ctl.addNull("between", a, null, false);
        assertTrue(ctl.addParent(nul, b, 1f, false));

        Trs global = h.getGlobalTransform(nul, new Trs());
        assertEquals(2f, global.translation.x, EPS);
        assertEquals(1f, global.translation.y, EPS);
        Quaternionf half = new Quaternionf().rotateY((float) Math.toRadians(45f));
        assertEquals(1f, Math.abs(half.dot(global.rotation)), EPS, "halfway round between no turn and a quarter turn");

        assertTrue(h.setParentWeight(nul, 1, new RigElementWeight(3f), false, true));
        global = h.getGlobalTransform(nul, new Trs());
        assertEquals(3f, global.translation.x, EPS, "three parts of b to one of a");
        assertEquals(1.5f, global.translation.y, EPS);
        Quaternionf threeQuarters = new Quaternionf().rotateY((float) Math.toRadians(67.5f));
        assertEquals(1f, Math.abs(threeQuarters.dot(global.rotation)), EPS);
    }

    @Test
    void threeParentsAverage() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement a = ctl.addBone("a", null, move(3f, 0f, 0f));
        RigBoneElement b = ctl.addBone("b", null, move(0f, 6f, 0f));
        RigBoneElement c = ctl.addBone("c", null, move(0f, 0f, 9f));
        RigNullElement nul = ctl.addNull("middle", a, null, false);
        ctl.addParent(nul, b, 1f, false);
        ctl.addParent(nul, c, 2f, false);
        Trs global = h.getGlobalTransform(nul, new Trs());
        assertEquals(3f / 4f, global.translation.x, EPS);
        assertEquals(6f / 4f, global.translation.y, EPS);
        assertEquals(18f / 4f, global.translation.z, EPS);
    }

    @Test
    void eachChannelFollowsItsOwnParents() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        Trs aT = trs(1f, 2f, 3f, 0f, 0f, 1f);
        Trs bT = trs(-5f, 0f, 0f, 90f, 0f, 2f);
        RigBoneElement a = ctl.addBone("a", null, aT);
        RigBoneElement b = ctl.addBone("b", null, bT);
        RigNullElement nul = ctl.addNull("split", a, null, false);
        ctl.addParent(nul, b, 0f, false);
        h.setParentWeight(nul, 0, new RigElementWeight(1f, 0f, 0f), false, true);
        h.setParentWeight(nul, 1, new RigElementWeight(0f, 1f, 1f), false, true);
        Trs global = h.getGlobalTransform(nul, new Trs());
        assertEquals(1f, global.translation.x, EPS, "position from a");
        assertEquals(2f, global.translation.y, EPS);
        assertEquals(3f, global.translation.z, EPS);
        assertEquals(1f, Math.abs(bT.rotation.dot(global.rotation)), EPS, "rotation from b");
        assertEquals(2f, global.scale.x, EPS, "scale from b");
    }

    @Test
    void aLocalDerivedUnderTwoParentsGivesTheGlobalBack() {
        for (float weightB : new float[] {1f, 0.25f, 3f}) {
            RigHierarchy h = new RigHierarchy();
            RigHierarchyController ctl = h.controller();
            RigBoneElement a = ctl.addBone("a", null, trs(1f, 0f, 2f, 20f, 5f, 1f));
            RigBoneElement b = ctl.addBone("b", null, trs(-3f, 2f, 0f, 110f, -30f, 1f));
            RigNullElement nul = ctl.addNull("n", a, null, false);
            ctl.addParent(nul, b, weightB, false);
            Trs wanted = trs(0.5f, 4f, -2f, 60f, 15f, 1f);
            h.setGlobalTransform(nul, wanted, true);
            Trs local = h.getLocalTransform(nul, new Trs());
            h.setLocalTransform(nul, move(7f, 7f, 7f), true);
            h.setLocalTransform(nul, local, true);
            Trs back = h.getGlobalTransform(nul, new Trs());
            assertTrue(wanted.nearlyEquals(back, 1e-3f), () -> "weight " + weightB + ": " + wanted + " vs " + back);
        }
    }

    @Test
    void anElementNoParentHoldsIsInRigSpace() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement a = ctl.addBone("a", null, move(10f, 0f, 0f));
        Trs local = trs(1f, 2f, 3f, 30f, 0f, 1f);
        RigNullElement nul = ctl.addNull("n", a, local, false);
        assertMatrix(compose(move(10f, 0f, 0f), local), h.getGlobalTransform(nul, new Trs()));
        h.setParentWeight(nul, 0, new RigElementWeight(0f), false, true);
        assertMatrix(compose(local), h.getGlobalTransform(nul, new Trs()));
    }

    // ------------------------------------------------------------------------------------------------- spaces

    @Test
    void switchingSpaceKeepsThePlaceAndChangesWhoIsFollowed() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        Trs aT = trs(1f, 0f, 0f, 30f, 0f, 1f);
        Trs bT = trs(0f, 5f, 0f, -60f, 20f, 1f);
        RigBoneElement a = ctl.addBone("a", null, aT);
        RigBoneElement b = ctl.addBone("b", null, bT);
        Trs local = trs(0f, 1f, 1f, 10f, 0f, 1f);
        RigNullElement nul = ctl.addNull("n", a, local, false);
        Matrix4f before = compose(aT, local);
        int topology = h.topologyVersion();

        h.setControllerEnabled(false);
        assertTrue(h.switchToParent(nul, b, false), "a space switch may add the parent even while a rig runs");
        h.setControllerEnabled(true);
        assertTrue(h.topologyVersion() != topology);
        assertSame(b, h.activeParent(nul));
        assertMatrix(before, h.getGlobalTransform(nul, new Trs()));

        h.setGlobalTransform(a, move(100f, 0f, 0f), true);
        assertMatrix(before, h.getGlobalTransform(nul, new Trs()));
        Trs movedB = trs(2f, 2f, 2f, 45f, 0f, 1f);
        Matrix4f inB = matrix(bT).invert().mul(before);
        h.setGlobalTransform(b, movedB, true);
        assertMatrix(matrix(movedB).mul(inB), h.getGlobalTransform(nul, new Trs()));

        assertFalse(h.switchToParent(nul, b, false), "already there");
        assertTrue(h.switchToDefaultParent(nul, false));
        assertSame(a, h.activeParent(nul));
    }

    @Test
    void anElementParkedInTheWorldStaysPutWhileTheRigMoves() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement body = ctl.addBone("body", null, move(0f, 1f, 0f));
        RigNullElement foot = ctl.addNull("foot", body, move(0.5f, -1f, 0f), false);
        Trs[] world = {new Trs()};
        // the world as seen from the rig: the rig stands at `world[0]`, so the world's origin is at its inverse
        h.setReferenceSource(h.worldSpaceReference(), (initial, dest) -> dest.invert(world[0]));
        h.updateReferences();
        assertTrue(h.switchToWorldSpace(foot, false));
        assertMatrix(compose(move(0.5f, 0f, 0f)), h.getGlobalTransform(foot, new Trs()));

        // the rig walks two along x: in rig space a foot planted in the world slides back by two
        world[0] = move(2f, 0f, 0f);
        h.updateReferences();
        assertMatrix(compose(move(-1.5f, 0f, 0f)), h.getGlobalTransform(foot, new Trs()));
    }

    @Test
    void aSpaceSwitchThatWouldMakeALoopIsRefused() {
        Chain c = new Chain();
        RigNullElement nul = c.hierarchy.controller().addNull("n", c.root, null, false);
        RigBoneElement below = c.hierarchy.controller().addBone("below", nul, null);
        assertFalse(c.hierarchy.switchToParent(nul, below, false));
        assertFalse(c.hierarchy.switchToParent(nul, nul, false));
        assertEquals(1, nul.parentCount());
    }

    // ------------------------------------------------------------------------------------------------ controls

    private static RigControlSettings settings(RigControlType type) {
        return new RigControlSettings(type);
    }

    @Test
    void aControlIsItsValueUnderItsOffsetUnderItsParent() {
        Chain c = new Chain();
        Trs offset = trs(0f, 0.5f, 0f, 90f, 0f, 1f);
        RigControlElement control = c.hierarchy
                .controller()
                .addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, offset, null);
        assertMatrix(compose(ROOT, MID, offset), c.global(control));
        assertMatrix(
                compose(ROOT, MID, offset),
                c.hierarchy.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));

        Trs value = trs(1f, 0f, 2f, 0f, 30f, 1f);
        c.hierarchy.setLocalTransform(control, value, true);
        assertMatrix(compose(ROOT, MID, offset, value), c.global(control));

        // moving the parent moves the offset, and the control with it
        Trs newMid = move(0f, 10f, 0f);
        c.hierarchy.setLocalTransform(c.mid, newMid, true);
        assertMatrix(compose(ROOT, newMid, offset, value), c.global(control));
    }

    @Test
    void settingAControlsGlobalTransformSolvesForItsValue() {
        Chain c = new Chain();
        Trs offset = trs(0f, 0.5f, 0f, 90f, 0f, 1f);
        RigControlElement control = c.hierarchy
                .controller()
                .addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, offset, null);
        Trs wanted = trs(3f, 3f, 3f, -45f, 10f, 1f);
        c.hierarchy.setGlobalTransform(control, wanted, true);
        assertMatrix(compose(wanted), c.global(control));
        assertMatrix(compose(ROOT, MID, offset).invert().mul(matrix(wanted)), c.local(control));
    }

    @Test
    void movingTheOffsetMovesTheControlAndKeepsItsValue() {
        Chain c = new Chain();
        Trs offset = move(0f, 1f, 0f);
        Trs value = move(0.25f, 0f, 0f);
        RigControlElement control = c.hierarchy
                .controller()
                .addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, offset, null);
        c.hierarchy.setLocalTransform(control, value, true);
        Trs newOffset = trs(2f, 0f, 0f, 45f, 0f, 1f);
        c.hierarchy.setControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, newOffset, true);
        assertMatrix(compose(value), c.local(control));
        assertMatrix(compose(ROOT, MID, newOffset, value), c.global(control));
        // an initial offset is the current one too
        c.hierarchy.setControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, offset, true);
        assertMatrix(compose(ROOT, MID, offset, value), c.global(control));
    }

    @Test
    void aControlsShapeHangsOnTheControl() {
        Chain c = new Chain();
        Trs shape = trs(0f, 0f, 0.5f, 0f, 90f, 2f);
        Trs value = move(1f, 0f, 0f);
        RigControlElement control = c.hierarchy
                .controller()
                .addControl("ctl", c.tip, settings(RigControlType.EULER_TRANSFORM), null, null, shape);
        c.hierarchy.setLocalTransform(control, value, true);
        assertMatrix(
                compose(ROOT, MID, TIP, value, shape),
                c.hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        // set in rig space, it is kept relative to the control and follows it from then on
        Trs wanted = move(5f, 5f, 5f);
        c.hierarchy.setControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, wanted);
        Matrix4f relative = compose(ROOT, MID, TIP, value).invert().mul(matrix(wanted));
        Trs moved = move(-1f, 2f, 0f);
        c.hierarchy.setLocalTransform(control, moved, true);
        assertMatrix(
                compose(ROOT, MID, TIP, moved).mul(relative),
                c.hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
    }

    @Test
    void aNumberSlidesAlongItsPrimaryAxis() {
        RigHierarchy h = new RigHierarchy();
        RigControlSettings settings = settings(RigControlType.FLOAT);
        settings.primaryAxis = RigControlAxis.Z;
        RigControlElement control = h.controller().addControl("f", null, settings, null, null, null);
        h.setControlValue(control, new RigControlValue().setFloat(2.5f), RigControlValueType.CURRENT);
        Trs local = h.getLocalTransform(control, new Trs());
        assertEquals(0f, local.translation.x, EPS);
        assertEquals(2.5f, local.translation.z, EPS);
        assertEquals(
                2.5f,
                h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue())
                        .getFloat(),
                EPS);
        // dragged in the viewport, it reads back as the number
        h.setLocalTransform(control, move(9f, 9f, -1f), true);
        assertEquals(
                -1f,
                h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue())
                        .getFloat(),
                EPS);
    }

    @Test
    void limitsClampAValueHoweverItIsSet() {
        RigHierarchy h = new RigHierarchy();
        RigControlSettings settings = settings(RigControlType.POSITION);
        settings.limitEnabled[0].set(true, true);
        settings.limitEnabled[1].set(false, true);
        settings.minimumValue.setVector(-1f, 0f, 0f);
        settings.maximumValue.setVector(1f, 2f, 0f);
        RigBoneElement parent = h.controller().addBone("parent", null, move(10f, 0f, 0f));
        RigControlElement control = h.controller().addControl("p", parent, settings, null, null, null);

        h.setControlValue(control, new RigControlValue().setVector(5f, 5f, 5f), RigControlValueType.CURRENT);
        RigControlValue value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(1f, value.values[0], EPS, "both ends on x");
        assertEquals(2f, value.values[1], EPS, "a ceiling only on y");
        assertEquals(5f, value.values[2], EPS, "nothing on z");

        h.setControlValue(control, new RigControlValue().setVector(-5f, -5f, -5f), RigControlValueType.CURRENT);
        value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(-1f, value.values[0], EPS);
        assertEquals(-5f, value.values[1], EPS, "no floor on y");

        // a global transform is clamped through the value it comes to
        h.setGlobalTransform(control, move(100f, 0f, 0f), true);
        assertEquals(11f, h.getGlobalTransform(control, new Trs()).translation.x, EPS);
    }

    @Test
    void eulerAnglesKeepTheWindingTheyWereSetWith() {
        RigHierarchy h = new RigHierarchy();
        RigControlElement control =
                h.controller().addControl("r", null, settings(RigControlType.ROTATOR), null, null, null);
        h.setControlValue(control, new RigControlValue().setVector(0f, 370f, 0f), RigControlValueType.CURRENT);
        RigControlValue value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(370f, value.values[1], 1e-2f);
        Quaternionf ten = new Quaternionf().rotateY((float) Math.toRadians(10f));
        assertEquals(1f, Math.abs(ten.dot(h.getLocalTransform(control, new Trs()).rotation)), EPS);

        // turned a little further by a drag, which only knows the rotation, the angle carries on from where it was
        Trs dragged = new Trs();
        dragged.rotation.rotateY((float) Math.toRadians(25f));
        h.setLocalTransform(control, dragged, true);
        value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(385f, value.values[1], 1e-2f);
    }

    @Test
    void anAnimationChannelIsANumberThatDoesNotSwitchSpace() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigControlElement host =
                ctl.addControl("host", null, settings(RigControlType.EULER_TRANSFORM), null, null, null);
        RigControlElement channel = ctl.addAnimationChannel("blend", host, settings(RigControlType.FLOAT));
        assertTrue(channel.isAnimationChannel());
        assertTrue(channel.settings().groupWithParentControl);
        h.setControlValue(channel, new RigControlValue().setFloat(0.75f), RigControlValueType.CURRENT);
        h.setLocalTransform(host, move(5f, 0f, 0f), true);
        assertEquals(
                0.75f,
                h.getControlValue(channel, RigControlValueType.CURRENT, new RigControlValue())
                        .getFloat(),
                EPS);
        assertFalse(h.setParentWeight(channel, 0, new RigElementWeight(0f), false, true));
        RigBoneElement bone = ctl.addBone("bone", null, null);
        assertFalse(ctl.addParent(channel, bone, 1f, false), "a channel sits under a control and nothing else");
        assertFalse(ctl.addParent(bone, channel, 1f, false), "and nothing sits under a channel");
    }

    // --------------------------------------------------------------------------------------------------- reset

    @Test
    void resettingBonesLeavesAControlWhereItWasRelativeToItsBone() {
        Chain c = new Chain();
        Trs offset = move(0f, 1f, 0f);
        Trs value = trs(0.5f, 0f, 0f, 30f, 0f, 1f);
        RigControlElement control = c.hierarchy
                .controller()
                .addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, offset, null);
        c.hierarchy.setLocalTransform(control, value, true);
        Trs movedMid = trs(3f, 3f, 3f, 80f, 0f, 1f);
        c.hierarchy.setLocalTransform(c.mid, movedMid, true);
        assertMatrix(compose(ROOT, movedMid, offset, value), c.global(control));

        c.hierarchy.resetPoseToInitial(RigElementType.BONE.mask);
        assertMatrix(compose(ROOT, MID), c.global(c.mid));
        assertMatrix(compose(value), c.local(control));
        assertMatrix(compose(ROOT, MID, offset, value), c.global(control));
    }

    @Test
    void aControlSetInRigSpaceStillFollowsItsBoneThroughAReset() {
        Chain c = new Chain();
        RigControlElement control = c.hierarchy
                .controller()
                .addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, null, null);
        Trs movedMid = trs(3f, 3f, 3f, 80f, 0f, 1f);
        c.hierarchy.setLocalTransform(c.mid, movedMid, true);
        Trs wanted = move(1f, 1f, 1f);
        // the global transform is the half that is held now; the reset has to derive the value before the bone moves
        c.hierarchy.setGlobalTransform(control, wanted, true);
        Matrix4f value = compose(ROOT, movedMid).invert().mul(matrix(wanted));
        c.hierarchy.resetPoseToInitial(RigElementType.BONE.mask);
        assertMatrix(compose(ROOT, MID).mul(value), c.global(control));
    }

    @Test
    void aBoneResetUnderAControlThatIsNotFollowsTheControl() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigControlElement control =
                ctl.addControl("ctl", null, settings(RigControlType.EULER_TRANSFORM), null, null, null);
        Trs boneLocal = move(0f, 1f, 0f);
        Trs tipLocal = move(0f, 0f, 1f);
        RigBoneElement bone = ctl.addBone("bone", control, boneLocal);
        RigBoneElement tip = ctl.addBone("tip", bone, tipLocal);
        h.getGlobalTransform(tip, new Trs());
        Trs value = trs(5f, 0f, 0f, 90f, 0f, 1f);
        h.setLocalTransform(control, value, true);
        h.setLocalTransform(bone, move(0f, 9f, 0f), true);
        h.setLocalTransform(tip, move(0f, 0f, 9f), true);

        h.resetPoseToInitial(RigElementType.BONE.mask);
        assertMatrix(compose(value), h.getGlobalTransform(control, new Trs()));
        assertMatrix(compose(value, boneLocal), h.getGlobalTransform(bone, new Trs()));
        assertMatrix(compose(value, boneLocal, tipLocal), h.getGlobalTransform(tip, new Trs()));
    }

    @Test
    void resettingEverythingPutsWeightsBackToo() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement a = ctl.addBone("a", null, move(1f, 0f, 0f));
        RigBoneElement b = ctl.addBone("b", null, move(0f, 1f, 0f));
        Trs local = move(0f, 0f, 1f);
        RigNullElement nul = ctl.addNull("n", a, local, false);
        ctl.addParent(nul, b, 0f, true);
        h.switchToParent(nul, b, false);
        h.setLocalTransform(a, move(7f, 7f, 7f), true);
        h.resetPoseToInitial(RigElementType.ALL);
        assertSame(a, h.activeParent(nul));
        assertMatrix(compose(move(1f, 0f, 0f), local), h.getGlobalTransform(nul, new Trs()));
    }

    // ------------------------------------------------------------------------------------------ whole poses

    @Test
    void aPoseWrittenInThreeStepsIsThePoseWrittenBoneByBone() {
        Chain stepped = new Chain();
        Chain plain = new Chain();
        for (Chain c : new Chain[] {stepped, plain}) {
            c.hierarchy
                    .controller()
                    .addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, move(0f, 1f, 0f), null);
            // held as a global transform, so the write has to turn it into a value first or it would stay behind
            c.hierarchy.setGlobalTransform(c.hierarchy.findControl("ctl"), move(2f, 2f, 2f), true);
        }
        Trs newRoot = trs(0f, 0f, 5f, 180f, 0f, 1f);
        Trs newMid = trs(1f, 1f, 1f, 10f, 10f, 1f);
        plain.hierarchy.setLocalTransform(plain.root, newRoot, true);
        plain.hierarchy.setLocalTransform(plain.mid, newMid, true);

        stepped.hierarchy.beginPoseWrite();
        write(stepped.hierarchy, stepped.root, newRoot);
        write(stepped.hierarchy, stepped.mid, newMid);
        stepped.hierarchy.endPoseWrite();

        for (String name : new String[] {"root", "mid", "tip"}) {
            assertMatrix(
                    matrix(plain.global(plain.hierarchy.findBone(name))),
                    stepped.global(stepped.hierarchy.findBone(name)));
        }
        assertMatrix(
                matrix(plain.global(plain.hierarchy.findControl("ctl"))),
                stepped.global(stepped.hierarchy.findControl("ctl")));
        float[] out = new float[RigHierarchy.STRIDE];
        stepped.hierarchy.readLocal(stepped.mid, out, 0);
        assertEquals(newMid.translation.x, out[0], EPS);
        assertEquals(newMid.rotation.w, out[6], EPS);
        assertEquals(1f, out[9], EPS);
    }

    private static void write(RigHierarchy h, RigTransformElement e, Trs t) {
        h.writeLocal(
                e,
                t.translation.x,
                t.translation.y,
                t.translation.z,
                t.rotation.x,
                t.rotation.y,
                t.rotation.z,
                t.rotation.w,
                t.scale.x,
                t.scale.y,
                t.scale.z);
    }

    @Test
    void aCopyIsEqualAndItsOwn() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        RigControlSettings settings = settings(RigControlType.POSITION);
        settings.shapeName = "Box";
        RigControlElement control = ctl.addControl("ctl", c.mid, settings, null, move(0f, 1f, 0f), null);
        RigNullElement nul = ctl.addNull("n", c.root, move(1f, 0f, 0f), false);
        ctl.addParent(nul, c.tip, 0.5f, false);
        ctl.addCurve("blink", 0f);
        c.hierarchy.setCurveValue(c.hierarchy.findCurve("blink"), 0.4f);
        c.hierarchy.setMetadata(c.tip, "side", "left");
        c.hierarchy.setTag(c.tip, "leg");
        // out of creation order, which is what storage is in
        assertTrue(ctl.reorderElement(nul, 0));
        c.hierarchy.setLocalTransform(c.mid, move(0f, 4f, 0f), true);

        RigHierarchy copy = new RigHierarchy();
        copy.copyFrom(c.hierarchy);
        assertEquals(c.hierarchy.size(), copy.size());
        for (int i = 0; i < copy.size(); i++) {
            assertEquals(c.hierarchy.get(i).key(), copy.get(i).key());
            assertNotSame(c.hierarchy.get(i), copy.get(i));
            if (copy.get(i) instanceof RigTransformElement element) {
                RigTransformElement original = (RigTransformElement) c.hierarchy.get(i);
                assertMatrix(matrix(c.global(original)), copy.getGlobalTransform(element, new Trs()));
                assertMatrix(
                        matrix(c.hierarchy.getInitialGlobalTransform(original, new Trs())),
                        copy.getInitialGlobalTransform(element, new Trs()));
            }
        }
        assertEquals("Box", copy.findControl("ctl").settings().shapeName);
        assertEquals(0.4f, copy.getCurveValue(copy.findCurve("blink")), EPS);
        assertEquals("left", copy.getMetadata(copy.findBone("tip"), "side"));
        assertTrue(copy.hasTag(copy.findBone("tip"), "leg"));
        assertEquals(2, copy.findNull("n").parentCount());

        // and its own: moving one does not move the other
        Matrix4f tipBefore = matrix(c.global(c.tip));
        copy.setLocalTransform(copy.findBone("root"), move(50f, 0f, 0f), true);
        assertMatrix(tipBefore, c.global(c.tip));
        assertEquals(control.key(), copy.findControl("ctl").key());
    }

    @Test
    void aPoseCopiedByKeyReachesWhatBothSidesHave() {
        Chain from = new Chain();
        Chain to = new Chain();
        to.hierarchy.controller().addBone("extra", to.tip, move(0f, 1f, 0f));
        from.hierarchy.setLocalTransform(from.mid, move(0f, 8f, 0f), true);
        to.hierarchy.copyPose(from.hierarchy, true, false, false);
        assertMatrix(compose(ROOT, move(0f, 8f, 0f), TIP), to.global(to.tip));
        assertMatrix(compose(ROOT, move(0f, 8f, 0f), TIP, move(0f, 1f, 0f)), to.global(to.hierarchy.findBone("extra")));
        assertMatrix(compose(ROOT, MID, TIP), to.hierarchy.getInitialGlobalTransform(to.tip, new Trs()));
    }

    // --------------------------------------------------------------------------------------------- controller

    @Test
    void reparentingKeepsThePlaceOrTheLocalTransformAsAsked() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        Matrix4f tipGlobal = compose(ROOT, MID, TIP);
        assertTrue(ctl.setParent(c.tip, c.root, true));
        assertSame(c.root, c.tip.firstParent());
        assertMatrix(tipGlobal, c.global(c.tip));
        assertMatrix(compose(ROOT).invert().mul(tipGlobal), c.local(c.tip));
        assertEquals(0, c.mid.childCount());
        assertEquals(2, c.root.childCount());

        assertTrue(ctl.setParent(c.tip, c.mid, false));
        assertMatrix(compose(ROOT, MID).mul(compose(ROOT).invert().mul(tipGlobal)), c.global(c.tip));

        assertTrue(ctl.setParent(c.tip, null, true));
        assertEquals(0, c.tip.parentCount());
        assertMatrix(compose(ROOT, MID).mul(compose(ROOT).invert().mul(tipGlobal)), c.local(c.tip));
    }

    @Test
    void aControlReparentedInPlaceKeepsWhereItRestsAndChangesItsValue() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        Trs offset = move(0f, 1f, 0f);
        Trs value = move(0.5f, 0f, 0f);
        RigControlElement control =
                ctl.addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, offset, null);
        c.hierarchy.setLocalTransform(control, value, true);
        Matrix4f before = compose(ROOT, MID, offset, value);
        assertTrue(ctl.setParent(control, c.root, true));
        assertMatrix(before, c.global(control));
        // it rests where it rested under its parent, which is another parent now, so its value took up the difference
        assertMatrix(
                compose(offset),
                c.hierarchy.getControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
        assertMatrix(compose(ROOT, offset).invert().mul(before), c.local(control));
        assertMatrix(
                compose(ROOT, offset),
                c.hierarchy.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
    }

    @Test
    void aControlWithTwoParentsGivenAThirdInPlaceIsStillOneFact() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        RigControlElement control =
                ctl.addControl("ctl", c.root, settings(RigControlType.EULER_TRANSFORM), null, move(0f, 1f, 0f), null);
        assertTrue(ctl.addParent(control, c.tip, 1f, false));
        c.hierarchy.setLocalTransform(control, trs(0.5f, 0.25f, 0f, 20f, 0f, 1f), true);
        Matrix4f before = matrix(c.global(control));
        assertTrue(ctl.addParent(control, c.mid, 0.5f, true));
        assertMatrix(before, c.global(control));
        // the value it has now, set again from scratch, puts it in the same place: the two halves are one fact
        Trs value = c.local(control);
        c.hierarchy.setLocalTransform(control, move(9f, 9f, 9f), true);
        c.hierarchy.setLocalTransform(control, value, true);
        assertMatrix(before, c.global(control));
    }

    @Test
    void aParentBelowItsChildIsRefused() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        assertFalse(ctl.setParent(c.root, c.tip, true));
        assertFalse(ctl.setParent(c.mid, c.mid, true));
        assertFalse(ctl.addParent(c.root, c.mid, 1f, true));
        assertEquals(0, c.root.parentCount());
    }

    @Test
    void removingAnElementLeavesWhatHungUnderItInPlace() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        RigControlSettings settings = settings(RigControlType.EULER_TRANSFORM);
        settings.availableSpaces.add(new RigControlSettings.Space(c.mid.key(), "Mid"));
        settings.drivenControls.add(c.mid.key());
        RigControlElement control = ctl.addControl("ctl", c.root, settings, null, null, null);
        Matrix4f tipGlobal = compose(ROOT, MID, TIP);
        int topology = c.hierarchy.topologyVersion();
        List<String> seen = new ArrayList<>();
        c.hierarchy.addListener((hierarchy, change, element) -> seen.add(change + ":" + element));

        assertTrue(ctl.removeElement(c.mid));
        assertNull(c.hierarchy.findBone("mid"));
        assertEquals(-1, c.mid.index());
        assertEquals(0, c.tip.parentCount());
        assertMatrix(tipGlobal, c.global(c.tip));
        assertTrue(control.settings().availableSpaces.isEmpty());
        assertTrue(control.settings().drivenControls.isEmpty());
        assertTrue(c.hierarchy.topologyVersion() != topology);
        assertEquals("ELEMENT_REMOVED:Bone(mid)", seen.get(0));
        for (int i = 0; i < c.hierarchy.size(); i++) {
            assertEquals(i, c.hierarchy.get(i).index());
        }
        // what is left still works
        c.hierarchy.setLocalTransform(c.root, move(0f, 0f, 0f), true);
        assertMatrix(tipGlobal, c.global(c.tip));
        assertFalse(ctl.removeElement(c.mid));
    }

    @Test
    void namesAreMadeSafeAndUnique() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        assertEquals("hand_L", ctl.addBone("hand_L", null, null).name());
        assertEquals("hand_L_2", ctl.addBone("hand_L", null, null).name());
        assertEquals("hand_L_3", ctl.addBone("hand_L", null, null).name());
        assertEquals("hand_L", ctl.addNull("hand_L", null, null, false).name(), "a name is taken per type");
        assertEquals("a_b c", ctl.addBone("a/b c", null, null).name());
        assertEquals("_lead", ctl.addBone(" lead", null, null).name());
        assertEquals("Bone", ctl.addBone("", null, null).name());
        assertEquals(
                RigHierarchyController.MAX_NAME_LENGTH,
                ctl.addBone("x".repeat(300), null, null).name().length());
    }

    @Test
    void renamingCarriesTheReferencesToTheElementAlong() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        RigControlSettings settings = settings(RigControlType.EULER_TRANSFORM);
        settings.availableSpaces.add(new RigControlSettings.Space(c.mid.key(), "Mid"));
        RigControlElement control = ctl.addControl("ctl", c.root, settings, null, null, null);
        CachedRigElement cached = new CachedRigElement(RigElementKey.bone("mid"));
        assertSame(c.mid, cached.resolve(c.hierarchy));

        RigElementKey renamed = ctl.renameElement(c.mid, "middle");
        assertEquals(RigElementKey.bone("middle"), renamed);
        assertSame(c.mid, c.hierarchy.findBone("middle"));
        assertNull(c.hierarchy.findBone("mid"));
        assertEquals(renamed, control.settings().availableSpaces.get(0).key());
        assertNull(cached.resolve(c.hierarchy), "the old name names nothing now");
        assertSame(c.mid, cached.setKey(renamed).resolve(c.hierarchy));
        assertEquals(RigElementKey.bone("root_2"), ctl.renameElement(c.mid, "root"));
    }

    @Test
    void theControllerIsShutWhileARigRuns() {
        Chain c = new Chain();
        c.hierarchy.setControllerEnabled(false);
        assertThrows(IllegalStateException.class, () -> c.hierarchy.controller().addBone("late", null, null));
        assertThrows(IllegalStateException.class, () -> c.hierarchy.controller().removeElement(c.tip));
        assertThrows(IllegalStateException.class, () -> c.hierarchy.controller().setParent(c.tip, c.root, true));
        assertEquals(3, c.hierarchy.size());
    }

    @Test
    void aSkeletonsJointsBecomeImportedBones() {
        Joint[] joints = {new Joint("pelvis", -1), new Joint("spine", 0), new Joint("leg", 0), new Joint("foot", 2)};
        LocalPose bind = new LocalPose(4);
        Trs[] locals = {ROOT, MID, TIP, trs(0f, -1f, 0f, 0f, 45f, 1f)};
        for (int i = 0; i < 4; i++) {
            bind.setTranslation(i, locals[i].translation.x, locals[i].translation.y, locals[i].translation.z);
            bind.setRotation(i, locals[i].rotation.x, locals[i].rotation.y, locals[i].rotation.z, locals[i].rotation.w);
        }
        Skeleton skeleton = new Skeleton(joints, bind);
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement mine = ctl.addBone("mine", null, null);
        RigBoneElement gone = ctl.addBone("gone", null, null, false, RigBoneType.IMPORTED);

        List<RigBoneElement> bones = ctl.importBones(skeleton, true);
        assertEquals(4, bones.size());
        assertSame(bones.get(2), bones.get(3).firstParent());
        assertEquals(RigBoneType.IMPORTED, bones.get(3).boneType());
        assertMatrix(compose(ROOT, TIP, locals[3]), h.getGlobalTransform(bones.get(3), new Trs()));
        assertMatrix(compose(ROOT, TIP, locals[3]), h.getInitialGlobalTransform(bones.get(3), new Trs()));
        assertSame(mine, h.findBone("mine"));
        assertEquals(-1, gone.index(), "an imported bone the skeleton no longer has goes");

        // again, with something hanging on a bone: the bone is brought in line, not made again
        RigControlElement control =
                ctl.addControl("ctl", bones.get(3), settings(RigControlType.EULER_TRANSFORM), null, null, null);
        h.setLocalTransform(bones.get(3), move(9f, 9f, 9f), true);
        List<RigBoneElement> again = ctl.importBones(skeleton, true);
        assertSame(bones.get(3), again.get(3));
        assertSame(bones.get(3), control.firstParent());
        assertMatrix(compose(ROOT, TIP, locals[3]), h.getGlobalTransform(control, new Trs()));
    }

    // -------------------------------------------------------------------------------------- curves, metadata

    @Test
    void aCurveHasAValueOnlyOnceSet() {
        RigHierarchy h = new RigHierarchy();
        RigCurveElement curve = h.controller().addCurve("blink", 0f);
        RigCurveElement other = h.controller().addCurve("smile", 0f);
        assertFalse(h.isCurveValueSet(curve));
        assertEquals(0f, h.getCurveValue(curve));
        h.setRecordCurveChanges(true);
        h.setCurveValue(curve, 0.5f);
        h.setCurveValue(curve, 0.6f);
        assertTrue(h.isCurveValueSet(curve));
        assertEquals(0.6f, h.getCurveValue(curve), EPS);
        assertEquals(1, h.changedCurveCount());
        assertSame(curve, h.changedCurve(0));
        assertFalse(h.isCurveValueSet(other));
        h.unsetCurveValues();
        assertFalse(h.isCurveValueSet(curve));
        assertEquals(0, h.changedCurveCount());
        h.resetCurveValues();
        assertTrue(h.isCurveValueSet(other));
        assertEquals(0f, h.getCurveValue(other));
    }

    @Test
    void metadataAndTagsLiveOnAnElement() {
        Chain c = new Chain();
        int version = c.hierarchy.metadataVersion();
        assertTrue(c.hierarchy.setMetadata(c.tip, "length", 1.5f));
        assertFalse(c.hierarchy.setMetadata(c.tip, "length", 2.5f), "a new value is not a new entry");
        assertEquals(version + 1, c.hierarchy.metadataVersion());
        assertEquals(2.5f, c.hierarchy.getMetadata(c.tip, "length", Float.class, 0f));
        assertEquals("none", c.hierarchy.getMetadata(c.tip, "length", String.class, "none"));
        assertNull(c.hierarchy.getMetadata(c.mid, "length"));
        assertTrue(c.hierarchy.setTag(c.tip, "leg"));
        assertFalse(c.hierarchy.setTag(c.tip, "leg"));
        assertTrue(c.hierarchy.hasTag(c.tip, "leg"));
        assertEquals(List.of("length", RigHierarchy.TAGS_METADATA), c.hierarchy.metadataNames(c.tip));
        assertTrue(c.hierarchy.removeTag(c.tip, "leg"));
        assertFalse(c.hierarchy.hasTag(c.tip, "leg"));
        assertTrue(c.hierarchy.removeMetadata(c.tip, "length"));
        assertFalse(c.hierarchy.removeMetadata(c.tip, "length"));
    }

    @Test
    void keysReadBackFromTheirText() {
        RigElementKey key = RigElementKey.control("hand (left)");
        assertEquals("Control(hand (left))", key.toString());
        assertEquals(key, RigElementKey.parse(key.toString()));
        assertNull(RigElementKey.parse("Nothing(x)"));
        assertNull(RigElementKey.parse("Bone"));
        assertFalse(RigElementKey.bone("").isValid());
    }

    // ------------------------------------------------------------- what is stale does not change what a write does

    @Test
    void aSiblingThatIsAlsoAParentStillMovesAlong() {
        for (boolean spineMovedFirst : new boolean[] {false, true}) {
            RigHierarchy h = new RigHierarchy();
            RigHierarchyController ctl = h.controller();
            RigBoneElement root = ctl.addBone("root", null, null);
            Trs spineLocal = move(0f, 2f, 0f);
            RigBoneElement spine = ctl.addBone("spine", root, spineLocal);
            RigNullElement nul = ctl.addNull("n", root, null, false);
            assertTrue(h.switchToParent(nul, spine, false));
            // held as a global transform, so the write to the root has to work out its local one, and that asks
            // the spine, already told to move, where it is
            h.setGlobalTransform(nul, move(3f, 3f, 3f), true);
            if (spineMovedFirst) {
                spineLocal = move(0f, 5f, 0f);
                h.setLocalTransform(spine, spineLocal, false);
            }
            Trs newRoot = move(10f, 0f, 0f);
            h.setLocalTransform(root, newRoot, true);
            assertMatrix(compose(newRoot, spineLocal), h.getGlobalTransform(spine, new Trs()));
            assertMatrix(compose(newRoot, move(3f, 3f, 3f)), h.getGlobalTransform(nul, new Trs()));
        }
    }

    @Test
    void whatStayedBehindOnceStillMovesAlongLater() {
        Chain c = new Chain();
        Trs newMid = trs(1f, 0f, 2f, 70f, 0f, 1f);
        // the tip stays where it is while mid moves from under it ...
        c.hierarchy.setLocalTransform(c.mid, newMid, false);
        // ... and then, with nothing read in between, the whole chain is carried somewhere else
        Trs newRoot = trs(-4f, 1f, 0f, 120f, -20f, 1f);
        c.hierarchy.setLocalTransform(c.root, newRoot, true);
        Matrix4f tipLocal = compose(ROOT, newMid).invert().mul(compose(ROOT, MID, TIP));
        assertMatrix(compose(newRoot, newMid).mul(tipLocal), c.global(c.tip));
        assertMatrix(tipLocal, c.local(c.tip));
    }

    @Test
    void whatStayedBehindWhenAControlsRestingPlaceMovedStillMovesAlongLater() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        Trs offset = move(0f, 1f, 0f);
        Trs value = trs(0.5f, 0f, 0f, 20f, 0f, 1f);
        RigControlElement control =
                ctl.addControl("ctl", c.root, settings(RigControlType.EULER_TRANSFORM), null, offset, null);
        c.hierarchy.setLocalTransform(control, value, true);
        Trs boneLocal = move(0f, 0f, 2f);
        RigBoneElement bone = ctl.addBone("under", control, boneLocal);
        Trs newOffset = trs(3f, 0f, 0f, -60f, 0f, 1f);
        c.hierarchy.setControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, newOffset, false);
        Trs newRoot = trs(0f, 4f, 0f, 45f, 30f, 1f);
        c.hierarchy.setLocalTransform(c.root, newRoot, true);
        Matrix4f keptLocal = compose(ROOT, newOffset, value).invert().mul(compose(ROOT, offset, value, boneLocal));
        assertMatrix(compose(newRoot, newOffset, value).mul(keptLocal), c.global(bone));
    }

    @Test
    void whatWasPutInPlaceUnderAParentStillMovesAlongWithItLater() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        Trs apart = trs(5f, 5f, 5f, 45f, 0f, 1f);
        RigBoneElement loose = ctl.addBone("loose", null, apart);
        // nothing reads mid after this, so where it is has yet to be worked out when things are put under it
        Trs firstRoot = trs(0f, 1f, 0f, 90f, 0f, 1f);
        c.hierarchy.setLocalTransform(c.root, firstRoot, true);
        assertTrue(ctl.setParent(loose, c.mid, true));
        Trs placed = move(-2f, 0f, 1f);
        RigNullElement nul = ctl.addNull("n", c.mid, placed, true);
        Trs secondRoot = trs(3f, 0f, 0f, -30f, 15f, 1f);
        c.hierarchy.setLocalTransform(c.root, secondRoot, true);
        Matrix4f carried = compose(secondRoot, MID).mul(compose(firstRoot, MID).invert());
        assertMatrix(new Matrix4f(carried).mul(matrix(apart)), c.global(loose));
        assertMatrix(new Matrix4f(carried).mul(matrix(placed)), c.global(nul));
    }

    @Test
    void aControlLeftBehindTwiceRestsWhereItsParentIsEachTime() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        Trs parentLocal = move(1f, 0f, 0f);
        Trs offset = move(0f, 1f, 0f);
        Trs shape = move(0f, 0f, 0.5f);
        RigBoneElement parent = ctl.addBone("parent", null, parentLocal);
        RigControlElement control =
                ctl.addControl("ctl", parent, settings(RigControlType.EULER_TRANSFORM), null, offset, shape);
        Matrix4f place = compose(parentLocal, offset);
        Trs first = trs(2f, 0f, 0f, 40f, 0f, 1f);
        h.setLocalTransform(parent, first, false);
        // read, and so fresh, when the parent moves from under the control a second time
        assertMatrix(
                compose(first, offset),
                h.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        assertMatrix(
                new Matrix4f(place).mul(matrix(shape)),
                h.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        Trs second = trs(-3f, 1f, 0f, -70f, 10f, 1f);
        h.setLocalTransform(parent, second, false);
        assertMatrix(
                compose(second, offset),
                h.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        assertMatrix(place, h.getGlobalTransform(control, new Trs()));
        assertMatrix(
                new Matrix4f(place).mul(matrix(shape)),
                h.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        assertMatrix(compose(second, offset).invert().mul(place), h.getLocalTransform(control, new Trs()));
    }

    @Test
    void aControlsRestingPlaceFollowsItsBoneThroughAResetThoughItWasJustRead() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        Trs parentLocal = move(1f, 0f, 0f);
        Trs offset = move(0f, 1f, 0f);
        Trs shape = move(0f, 0f, 0.5f);
        RigBoneElement parent = ctl.addBone("parent", null, parentLocal);
        RigControlElement control =
                ctl.addControl("ctl", parent, settings(RigControlType.EULER_TRANSFORM), null, offset, shape);
        Trs moved = trs(2f, 0f, 0f, 40f, 0f, 1f);
        Trs value = trs(0.5f, 0f, 0f, 0f, 25f, 1f);
        h.setLocalTransform(parent, moved, true);
        // the control's own place is stale after this, and where it rests is read and so fresh
        h.setLocalTransform(control, value, true);
        assertMatrix(
                compose(moved, offset),
                h.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        h.resetPoseToInitial(RigElementType.BONE.mask);
        assertMatrix(
                compose(parentLocal, offset),
                h.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        assertMatrix(compose(parentLocal, offset, value), h.getGlobalTransform(control, new Trs()));
        assertMatrix(
                compose(parentLocal, offset, value, shape),
                h.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
    }

    @Test
    void aControlsRestingPlaceAndShapeFollowAPoseWrittenInAndAChangeOfParent() {
        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        Trs offset = move(0f, 1f, 0f);
        Trs shape = trs(0f, 0f, 0.5f, 0f, 90f, 2f);
        Trs value = trs(0.5f, 0f, 0f, 30f, 0f, 1f);
        RigControlElement control =
                ctl.addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, offset, shape);
        c.hierarchy.setLocalTransform(control, value, true);
        c.hierarchy.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs());
        c.hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs());
        Trs newRoot = trs(0f, 0f, 5f, 180f, 0f, 1f);
        Trs newMid = trs(1f, 1f, 1f, 10f, 10f, 1f);
        c.hierarchy.beginPoseWrite();
        write(c.hierarchy, c.root, newRoot);
        write(c.hierarchy, c.mid, newMid);
        c.hierarchy.endPoseWrite();
        assertMatrix(
                compose(newRoot, newMid, offset),
                c.hierarchy.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        assertMatrix(
                compose(newRoot, newMid, offset, value, shape),
                c.hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        // carried to another parent with its local transforms kept
        assertTrue(ctl.setParent(control, c.root, false));
        assertMatrix(
                compose(newRoot, offset),
                c.hierarchy.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
        assertMatrix(
                compose(newRoot, offset, value, shape),
                c.hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
    }

    // --------------------------------------------------------------------------------- more about controls

    @Test
    void aControlTurnedPastAQuarterTurnOnItsMiddleAxisDoesNotFlip() {
        for (RigControlType type : new RigControlType[] {RigControlType.ROTATOR, RigControlType.EULER_TRANSFORM}) {
            int at = type == RigControlType.ROTATOR ? 0 : 3;
            RigHierarchy h = new RigHierarchy();
            RigControlElement control = h.controller().addControl("r", null, settings(type), null, null, null);
            RigControlValue set = new RigControlValue().setIdentity(type);
            set.values[at] = 10f;
            set.values[at + 1] = 100f;
            set.values[at + 2] = -20f;
            h.setControlValue(control, set, RigControlValueType.CURRENT);
            RigControlValue value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
            // what was set, to the digit
            assertEquals(10f, value.values[at]);
            assertEquals(100f, value.values[at + 1]);
            assertEquals(-20f, value.values[at + 2]);
            // dragged on round: only a rotation is given, and the angles carry on from where they were
            Vector3f angles = new Vector3f(10f, 100f, -20f);
            Trs dragged = new Trs();
            for (float y = 100f; y <= 290f; y += 5f) {
                angles.y = y;
                EulerRotationOrder.XYZ.toQuaternion(angles, dragged.rotation);
                h.setLocalTransform(control, dragged, true);
                value = h.getControlValue(control, RigControlValueType.CURRENT, value);
                Vector3f read = new Vector3f(value.values[at], value.values[at + 1], value.values[at + 2]);
                assertTrue(read.distance(angles) < 0.1f, () -> type + " at " + angles + " read " + read);
            }
        }
    }

    @Test
    void aControlWhoseValueWasWorkedOutFromItsPlaceStillDoesNotFlip() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement parent = ctl.addBone("parent", null, null);
        RigControlElement control = ctl.addControl("r", parent, settings(RigControlType.ROTATOR), null, null, null);
        h.setControlValue(control, new RigControlValue().setVector(0f, 100f, 0f), RigControlValueType.CURRENT);
        // the parent turns from under the control, so the control's value is whatever keeps it where it is
        Trs turned = new Trs();
        turned.rotation.rotateY((float) Math.toRadians(-10f));
        h.setLocalTransform(parent, turned, false);
        RigControlValue value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(0f, value.values[0], 1e-2f);
        assertEquals(110f, value.values[1], 1e-2f);
        assertEquals(0f, value.values[2], 1e-2f);
    }

    @Test
    void aQuaternionControlIsLimitedByItsQuaternionWhateverItsAnglesWereLeftAt() {
        RigHierarchy h = new RigHierarchy();
        RigControlSettings limited = settings(RigControlType.TRANSFORM);
        limited.limitEnabled[4].set(false, true);
        limited.maximumValue.values[4] = 30f;
        RigControlElement control = h.controller().addControl("t", null, limited, null, null, null);
        RigControlValue value = new RigControlValue().setIdentity(RigControlType.TRANSFORM);
        // the three angles stay at nothing: the rotation of this kind is the quaternion
        value.rotation.rotationY((float) Math.toRadians(80f));
        h.setControlValue(control, value, RigControlValueType.CURRENT);
        Quaternionf thirty = new Quaternionf().rotationY((float) Math.toRadians(30f));
        assertEquals(1f, Math.abs(thirty.dot(h.getLocalTransform(control, new Trs()).rotation)), EPS);

        // where only something else is clamped, the rotation is left exactly as given
        RigControlSettings slid = settings(RigControlType.TRANSFORM);
        slid.limitEnabled[0].set(false, true);
        slid.maximumValue.values[0] = 1f;
        RigControlElement other = h.controller().addControl("u", null, slid, null, null, null);
        value.values[0] = 9f;
        value.values[4] = 5f;
        value.rotation.rotationY((float) Math.toRadians(80f));
        h.setControlValue(other, value, RigControlValueType.CURRENT);
        Trs local = h.getLocalTransform(other, new Trs());
        assertEquals(1f, local.translation.x, EPS);
        Quaternionf eighty = new Quaternionf().rotationY((float) Math.toRadians(80f));
        assertEquals(1f, Math.abs(eighty.dot(local.rotation)), EPS);
    }

    @Test
    void aWoundControlIsLimitedAsTheAnglesItIsWoundTo() {
        RigHierarchy h = new RigHierarchy();
        RigControlSettings settings = settings(RigControlType.ROTATOR);
        settings.limitEnabled[1].set(true, true);
        settings.minimumValue.values[1] = 0f;
        settings.maximumValue.values[1] = 270f;
        RigControlElement control = h.controller().addControl("r", null, settings, null, null, null);
        h.setControlValue(control, new RigControlValue().setVector(0f, 200f, 0f), RigControlValueType.CURRENT);
        // placed, not valued: 210 degrees is inside the limit though a quaternion reads it as -150
        Trs placed = new Trs();
        placed.rotation.rotateY((float) Math.toRadians(210f));
        h.setGlobalTransform(control, placed, true);
        RigControlValue value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(210f, value.values[1], 1e-2f);
        // and past the end it stops there
        placed.rotation.identity().rotateY((float) Math.toRadians(280f));
        h.setGlobalTransform(control, placed, true);
        value = h.getControlValue(control, RigControlValueType.CURRENT, value);
        assertEquals(270f, value.values[1], 1e-2f);
    }

    @Test
    void anInitialPoseCopiedAloneLeavesTheCurrentOneAlone() {
        Trs initialOffset = move(1f, 0f, 0f);
        Trs initialShape = move(0f, 1f, 0f);
        Trs currentOffset = move(0f, 0f, 5f);
        Trs currentShape = move(0f, 0f, 7f);
        RigHierarchy source = new RigHierarchy();
        RigControlElement from = source.controller()
                .addControl("ctl", null, settings(RigControlType.EULER_TRANSFORM), null, initialOffset, initialShape);
        RigHierarchy h = new RigHierarchy();
        RigControlElement control =
                h.controller().addControl("ctl", null, settings(RigControlType.EULER_TRANSFORM), null, null, null);
        h.setControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, currentOffset, true);
        h.setControlShapeTransform(control, RigTransformType.CURRENT_LOCAL, currentShape);
        assertNotNull(from);

        h.copyPose(source, false, true, false);
        assertMatrix(
                compose(initialOffset),
                h.getControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, new Trs()));
        assertMatrix(
                compose(initialShape), h.getControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, new Trs()));
        assertMatrix(
                compose(currentOffset),
                h.getControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
        assertMatrix(
                compose(currentShape), h.getControlShapeTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
        assertMatrix(compose(currentOffset), h.getGlobalTransform(control, new Trs()));
    }

    /** Two bones, a null under the first that can follow the second, and a control under the first. */
    private static RigHierarchy spaces() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigBoneElement a = ctl.addBone("a", null, move(1f, 0f, 0f));
        RigBoneElement b = ctl.addBone("b", null, trs(0f, 1f, 0f, 90f, 0f, 1f));
        RigNullElement nul = ctl.addNull("n", a, move(0f, 0f, 1f), false);
        ctl.addParent(nul, b, 0f, true);
        ctl.addControl("ctl", a, settings(RigControlType.EULER_TRANSFORM), null, move(0f, 2f, 0f), null);
        return h;
    }

    @Test
    void aPoseCopiedByKeyBringsControlsAndWeightsAlong() {
        RigHierarchy source = spaces();
        RigHierarchy h = spaces();
        source.switchToParent(source.findNull("n"), source.findBone("b"), false);
        RigControlElement from = source.findControl("ctl");
        RigControlValue set = new RigControlValue().setIdentity(RigControlType.EULER_TRANSFORM);
        set.values[0] = 0.5f;
        set.values[4] = 370f;
        source.setControlValue(from, set, RigControlValueType.CURRENT);
        Trs offset = trs(3f, 0f, 0f, 45f, 0f, 1f);
        Trs shape = move(0f, 0f, 0.25f);
        source.setControlOffsetTransform(from, RigTransformType.CURRENT_LOCAL, offset, true);
        source.setControlShapeTransform(from, RigTransformType.CURRENT_LOCAL, shape);
        source.setLocalTransform(source.findBone("b"), move(4f, 4f, 4f), true);

        h.copyPose(source, true, true, true);
        RigNullElement nul = h.findNull("n");
        RigControlElement control = h.findControl("ctl");
        assertSame(h.findBone("b"), h.activeParent(nul));
        assertMatrix(
                matrix(source.getGlobalTransform(source.findNull("n"), new Trs())),
                h.getGlobalTransform(nul, new Trs()));
        assertMatrix(compose(offset), h.getControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
        assertMatrix(compose(shape), h.getControlShapeTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
        // where it rested to begin with was not what was moved
        assertMatrix(
                compose(move(0f, 2f, 0f)),
                h.getControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, new Trs()));
        RigControlValue value = h.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
        assertEquals(0.5f, value.values[0], EPS);
        assertEquals(370f, value.values[4], "the winding comes along");
        assertMatrix(matrix(source.getGlobalTransform(from, new Trs())), h.getGlobalTransform(control, new Trs()));
    }

    @Test
    void nothingHangsUnderAChannelAndAChannelOnlyUnderAControl() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        RigControlElement host =
                ctl.addControl("host", null, settings(RigControlType.EULER_TRANSFORM), null, null, null);
        RigControlElement other =
                ctl.addControl("other", null, settings(RigControlType.EULER_TRANSFORM), null, move(3f, 0f, 0f), null);
        RigControlElement channel = ctl.addAnimationChannel("blend", host, settings(RigControlType.FLOAT));
        RigBoneElement bone = ctl.addBone("bone", null, null);
        h.setControlValue(channel, new RigControlValue().setFloat(0.75f), RigControlValueType.CURRENT);

        assertFalse(ctl.setParent(bone, channel, false));
        assertFalse(ctl.setParent(channel, bone, false));
        assertFalse(ctl.setParent(channel, null, false));
        assertSame(host, channel.firstParent());
        assertThrows(IllegalArgumentException.class, () -> ctl.addBone("under", channel, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> ctl.addAnimationChannel("deeper", channel, settings(RigControlType.FLOAT)));
        RigControlSettings stray = settings(RigControlType.FLOAT);
        stray.animationType = RigControlAnimationType.ANIMATION_CHANNEL;
        assertThrows(IllegalArgumentException.class, () -> ctl.addControl("stray", bone, stray, null, null, null));
        assertNull(h.findBone("under"), "what was refused left nothing behind");
        assertNull(h.findControl("deeper"));
        assertNull(h.findControl("stray"));

        // moved to another control, asked to stay in place or not, it is still the number it was
        assertTrue(ctl.setParent(channel, other, true));
        assertSame(other, channel.firstParent());
        assertFalse(h.isDirty(channel, RigTransformType.CURRENT_LOCAL));
        assertEquals(
                0.75f,
                h.getControlValue(channel, RigControlValueType.CURRENT, new RigControlValue())
                        .getFloat(),
                EPS);
        // and when its control goes
        assertTrue(ctl.removeElement(other));
        assertFalse(h.isDirty(channel, RigTransformType.CURRENT_LOCAL));
        assertEquals(
                0.75f,
                h.getControlValue(channel, RigControlValueType.CURRENT, new RigControlValue())
                        .getFloat(),
                EPS);
    }

    @Test
    void removingAnElementLeavesTheStorageOfThoseAfterItIntact() {
        RigHierarchy h = new RigHierarchy();
        RigHierarchyController ctl = h.controller();
        Trs boneLocal = trs(1f, 2f, 3f, 30f, 0f, 1f);
        Trs offset = move(0f, 1f, 0f);
        Trs shape = trs(0f, 0f, 0.5f, 0f, 45f, 2f);
        Trs value = trs(0.5f, 0f, 0f, -20f, 0f, 1f);
        Trs lastLocal = move(0f, 0f, 4f);
        RigBoneElement first = ctl.addBone("first", null, move(9f, 9f, 9f));
        RigControlElement early = ctl.addControl(
                "early", null, settings(RigControlType.EULER_TRANSFORM), null, move(7f, 7f, 7f), move(6f, 6f, 6f));
        RigBoneElement bone = ctl.addBone("bone", null, boneLocal);
        RigControlElement control =
                ctl.addControl("ctl", bone, settings(RigControlType.EULER_TRANSFORM), null, offset, shape);
        h.setLocalTransform(control, value, true);
        RigNullElement last = ctl.addNull("last", control, lastLocal, false);
        // some of it read and some not, so that both kinds of flag have to come through
        h.getGlobalTransform(control, new Trs());
        for (RigElement removed : new RigElement[] {early, first}) {
            assertTrue(ctl.removeElement(removed));
            assertMatrix(compose(boneLocal), h.getGlobalTransform(bone, new Trs()));
            assertMatrix(
                    compose(offset), h.getControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
            assertMatrix(
                    compose(shape), h.getControlShapeTransform(control, RigTransformType.CURRENT_LOCAL, new Trs()));
            assertMatrix(compose(value), h.getLocalTransform(control, new Trs()));
            assertMatrix(compose(boneLocal, offset, value), h.getGlobalTransform(control, new Trs()));
            assertMatrix(
                    compose(boneLocal, offset, value, shape),
                    h.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()));
            assertMatrix(compose(boneLocal, offset, value, lastLocal), h.getGlobalTransform(last, new Trs()));
            assertMatrix(
                    compose(boneLocal, offset),
                    h.getControlOffsetTransform(control, RigTransformType.INITIAL_GLOBAL, new Trs()));
        }
    }

    // ----------------------------------------------------------------------------------------------- the math

    @Test
    void eulerAnglesRoundTripInEveryOrder() {
        Vector3f[] samples = {
            new Vector3f(10f, 20f, 30f),
            new Vector3f(-170f, 45f, 95f),
            new Vector3f(60f, -80f, -120f),
            new Vector3f(0f, 0f, 0f),
            new Vector3f(179f, 0f, -179f)
        };
        for (EulerRotationOrder order : EulerRotationOrder.values()) {
            for (Vector3f angles : samples) {
                Quaternionf q = order.toQuaternion(angles, new Quaternionf());
                Vector3f back = order.fromQuaternion(q, new Vector3f());
                Quaternionf again = order.toQuaternion(back, new Quaternionf());
                assertEquals(1f, Math.abs(q.dot(again)), 1e-4f, () -> order + " " + angles + " came back as " + back);
            }
            // straight up, where two of the three angles turn about the same line
            Vector3f locked = new Vector3f(25f, 25f, 25f);
            locked.setComponent(middleAxis(order), 90f);
            Quaternionf q = order.toQuaternion(locked, new Quaternionf());
            Quaternionf again = order.toQuaternion(order.fromQuaternion(q, new Vector3f()), new Quaternionf());
            assertEquals(1f, Math.abs(q.dot(again)), 1e-3f, () -> order + " at gimbal lock");
        }
        // XYZ is the project's own: JOML's
        Vector3f angles = new Vector3f(10f, 20f, 30f);
        Quaternionf joml = new Quaternionf()
                .rotationXYZ((float) Math.toRadians(10f), (float) Math.toRadians(20f), (float) Math.toRadians(30f));
        assertEquals(1f, Math.abs(joml.dot(EulerRotationOrder.XYZ.toQuaternion(angles, new Quaternionf()))), EPS);
        Vector3f radians = joml.getEulerAnglesXYZ(new Vector3f());
        Vector3f degrees = EulerRotationOrder.XYZ.fromQuaternion(joml, new Vector3f());
        assertEquals(Math.toDegrees(radians.x), degrees.x, 1e-3f);
        assertEquals(Math.toDegrees(radians.y), degrees.y, 1e-3f);
        assertEquals(Math.toDegrees(radians.z), degrees.z, 1e-3f);
    }

    private static int middleAxis(EulerRotationOrder order) {
        return switch (order) {
            case XYZ, ZYX -> 1;
            case XZY, YZX -> 2;
            case YXZ, ZXY -> 0;
        };
    }

    @Test
    void anglesReadNearOthersKeepTheirWholeTurns() {
        Quaternionf q = EulerRotationOrder.XYZ.toQuaternion(new Vector3f(10f, -10f, 5f), new Quaternionf());
        Vector3f out = EulerRotationOrder.XYZ.fromQuaternion(q, new Vector3f(350f, -350f, 720f), new Vector3f());
        assertEquals(370f, out.x, 1e-3f);
        assertEquals(-370f, out.y, 1e-3f);
        assertEquals(725f, out.z, 1e-3f);
    }

    /** Each order against its three single-axis turns multiplied out by hand, and against JOML where JOML has it. */
    @Test
    void everyOrderIsItsThreeTurnsMultipliedInThatOrder() {
        // each within a quarter turn, so that whichever is the middle angle reads back as itself
        Vector3f angles = new Vector3f(35f, -62f, 78f);
        float x = (float) Math.toRadians(angles.x);
        float y = (float) Math.toRadians(angles.y);
        float z = (float) Math.toRadians(angles.z);
        Quaternionf rx = new Quaternionf().rotationX(x);
        Quaternionf ry = new Quaternionf().rotationY(y);
        Quaternionf rz = new Quaternionf().rotationZ(z);
        Quaternionf[] expected = {
            new Quaternionf(rx).mul(ry).mul(rz),
            new Quaternionf(rx).mul(rz).mul(ry),
            new Quaternionf(ry).mul(rx).mul(rz),
            new Quaternionf(ry).mul(rz).mul(rx),
            new Quaternionf(rz).mul(rx).mul(ry),
            new Quaternionf(rz).mul(ry).mul(rx)
        };
        EulerRotationOrder[] orders = {
            EulerRotationOrder.XYZ,
            EulerRotationOrder.XZY,
            EulerRotationOrder.YXZ,
            EulerRotationOrder.YZX,
            EulerRotationOrder.ZXY,
            EulerRotationOrder.ZYX
        };
        for (int i = 0; i < orders.length; i++) {
            EulerRotationOrder order = orders[i];
            Quaternionf q = order.toQuaternion(angles, new Quaternionf());
            assertEquals(1f, Math.abs(q.dot(expected[i])), 1e-5f, () -> order + " composes its axes in its order");
            Vector3f back = order.fromQuaternion(expected[i], new Vector3f());
            assertEquals(angles.x, back.x, 1e-2f, () -> order + " x");
            assertEquals(angles.y, back.y, 1e-2f, () -> order + " y");
            assertEquals(angles.z, back.z, 1e-2f, () -> order + " z");
        }
        assertEquals(
                1f,
                Math.abs(new Quaternionf()
                        .rotationYXZ(y, x, z)
                        .dot(EulerRotationOrder.YXZ.toQuaternion(angles, new Quaternionf()))),
                1e-5f);
        assertEquals(
                1f,
                Math.abs(new Quaternionf()
                        .rotationZYX(z, y, x)
                        .dot(EulerRotationOrder.ZYX.toQuaternion(angles, new Quaternionf()))),
                1e-5f);
    }

    @Test
    void anglesReadNearOthersFollowThemPastAQuarterTurn() {
        Vector3f[] samples = {
            new Vector3f(20f, 100f, -30f),
            new Vector3f(-140f, 135f, 60f),
            new Vector3f(10f, 260f, 400f),
            new Vector3f(725f, -100f, -15f),
            new Vector3f(0f, 180f, 0f)
        };
        for (EulerRotationOrder order : EulerRotationOrder.values()) {
            int middle = middleAxis(order);
            for (Vector3f sample : samples) {
                // the sample's second number is the middle angle, whichever axis that is in this order
                Vector3f angles = new Vector3f();
                angles.setComponent((middle + 1) % 3, sample.x);
                angles.setComponent((middle + 2) % 3, sample.z);
                angles.setComponent(middle, sample.y);
                Quaternionf q = order.toQuaternion(angles, new Quaternionf());
                Vector3f reference = new Vector3f(angles).add(2f, -1f, 1.5f);
                Vector3f back = order.fromQuaternion(q, reference, new Vector3f());
                assertTrue(
                        back.distance(angles) < 2e-2f,
                        () -> order + " " + angles + " read near " + reference + " came back as " + back);
            }
            // turned steadily through three quarters of a turn about the middle axis, never jumping
            Vector3f held = new Vector3f(15f, 15f, 15f);
            held.setComponent(middle, 60f);
            Vector3f turning = new Vector3f(held);
            for (float angle = 60f; angle <= 300f; angle += 1f) {
                turning.setComponent(middle, angle);
                Quaternionf q = order.toQuaternion(turning, new Quaternionf());
                Vector3f next = order.fromQuaternion(q, held, new Vector3f());
                float at = angle;
                assertTrue(next.distance(turning) < 0.2f, () -> order + " at " + at + " read " + next);
                held.set(next);
            }
        }
    }

    @Test
    void whereTheOuterTwoAnglesTurnAboutOneLineTheLastIsKeptAsItWas() {
        for (EulerRotationOrder order : EulerRotationOrder.values()) {
            int middle = middleAxis(order);
            for (float quarter : new float[] {90f, -90f}) {
                // the outer two differ, so that giving all of the turn to one of them would show
                Vector3f angles = new Vector3f(25f, 25f, 25f);
                angles.setComponent((middle + 1) % 3, 40f);
                angles.setComponent(middle, quarter);
                Quaternionf q = order.toQuaternion(angles, new Quaternionf());
                Vector3f back = order.fromQuaternion(q, angles, new Vector3f());
                assertTrue(back.distance(angles) < 0.1f, () -> order + " " + angles + " came back as " + back);
                // and from somewhere else it still is the same rotation
                Vector3f elsewhere = order.fromQuaternion(q, new Vector3f(-70f, 10f, 200f), new Vector3f());
                Quaternionf again = order.toQuaternion(elsewhere, new Quaternionf());
                assertEquals(1f, Math.abs(q.dot(again)), 1e-3f, () -> order + " at " + quarter + " as " + elsewhere);
            }
        }
    }

    @Test
    void relativeToUndoesMultiplyUnderAnyScale() {
        Trs parent = trs(1f, 2f, 3f, 40f, 25f, 1f);
        parent.scale.set(2f, 0.5f, 3f);
        Trs local = trs(-1f, 0.5f, 2f, -70f, 10f, 1f);
        local.scale.set(1f, 2f, 0.5f);
        Trs global = new Trs().mul(parent, local);
        Trs back = new Trs().relativeTo(global, parent);
        assertTrue(local.nearlyEquals(back, 1e-4f), () -> local + " vs " + back);
        // and in place
        Trs inPlace = new Trs().set(global);
        inPlace.relativeTo(inPlace, parent);
        assertTrue(local.nearlyEquals(inPlace, 1e-4f));
    }

    @Test
    void lerpTurnsAlongTheArc() {
        Trs a = trs(0f, 0f, 0f, 0f, 0f, 1f);
        Trs b = trs(4f, 0f, 0f, 120f, 0f, 3f);
        Trs third = new Trs().lerp(a, b, 1f / 3f);
        assertEquals(4f / 3f, third.translation.x, EPS);
        assertEquals(1f + 2f / 3f, third.scale.x, EPS);
        Quaternionf forty = new Quaternionf().rotateY((float) Math.toRadians(40f));
        assertEquals(
                1f, Math.abs(forty.dot(third.rotation)), EPS, "a third of the angle, which a straight lerp is not");
        assertTrue(new Trs().set(a).nearlyEquals(a, 0f));
        Trs negated = new Trs().set(b);
        negated.rotation.set(-b.rotation.x, -b.rotation.y, -b.rotation.z, -b.rotation.w);
        assertTrue(b.nearlyEquals(negated, 1e-6f), "a rotation and its negation are the same rotation");
    }

    // --------------------------------------------------------------------------------------------- allocation

    @Test
    void aFrameOfReadsAndWritesAllocatesNothing() {
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());

        Chain c = new Chain();
        RigHierarchyController ctl = c.hierarchy.controller();
        RigBoneElement other = ctl.addBone("other", null, move(3f, 0f, 0f));
        RigControlElement control =
                ctl.addControl("ctl", c.mid, settings(RigControlType.EULER_TRANSFORM), null, move(0f, 1f, 0f), null);
        RigNullElement nul = ctl.addNull("n", c.tip, null, false);
        ctl.addParent(nul, other, 1f, false);
        ctl.addParent(nul, c.root, 1f, false);
        c.hierarchy.worldSpaceReference();
        c.hierarchy.setControllerEnabled(false);
        Trs in = new Trs();
        Trs out = new Trs();
        RigControlValue value = new RigControlValue();
        float[] floats = new float[RigHierarchy.STRIDE];
        Runnable frame = () -> {
            for (int i = 0; i < 4; i++) {
                c.hierarchy.resetPoseToInitial(RigElementType.BONE.mask);
                c.hierarchy.beginPoseWrite();
                c.hierarchy.writeLocal(c.mid, i, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f);
                c.hierarchy.endPoseWrite();
                in.translation.set(i, 2f, 3f);
                c.hierarchy.setGlobalTransform(control, in, true);
                c.hierarchy.setGlobalTransform(c.tip, in, i % 2 == 0);
                c.hierarchy.getGlobalTransform(nul, out);
                c.hierarchy.setGlobalTransform(nul, in, false);
                c.hierarchy.getLocalTransform(nul, out);
                c.hierarchy.switchToParent(nul, i % 2 == 0 ? other : c.tip, false);
                c.hierarchy.getControlValue(control, RigControlValueType.CURRENT, value);
                c.hierarchy.setControlValue(control, value, RigControlValueType.CURRENT);
                c.hierarchy.updateReferences();
                c.hierarchy.readLocal(c.tip, floats, 0);
            }
        };
        for (int i = 0; i < 2000; i++) {
            frame.run();
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 2000; i++) {
            frame.run();
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 4096, "allocated " + allocated + " bytes over 2000 frames");
    }
}
