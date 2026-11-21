package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementFilter;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * Poses taken, put back, read and compared, by the nodes called as the methods they are from inside a rig's solve.
 * The rig: a root with {@code a} one along x under it and {@code b} one along x under that; a null five up; a
 * control under the root that could also follow the null; a curve.
 */
class RigPoseUnitsTest {

    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey A = RigElementKey.bone("a");
    private static final RigElementKey B = RigElementKey.bone("b");
    private static final RigElementKey SPACE = RigElementKey.nul("space");
    private static final RigElementKey CTL = RigElementKey.control("ctl");
    private static final RigElementKey BLINK = RigElementKey.curve("blink");
    private static final RigElementKey MISSING = RigElementKey.bone("no such bone");
    private static final RigElementFilter ALL = RigElementFilter.ALL;

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-4f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static ControlRig solving(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, null);
                    var a = h.addBone("a", root, move(1f, 0f, 0f));
                    h.addBone("b", a, move(1f, 0f, 0f));
                    var space = h.addNull("space", null, move(0f, 5f, 0f), true);
                    var ctl = h.addControl("ctl", root, new RigControlSettings(), null, null, null);
                    h.addParent(ctl, space, 0f, true);
                    h.addCurve("blink", 0f);
                })
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        solve.accept(context);
                    }
                })
                .build());
        rig.evaluate();
        assertFalse(rig.hasFailed());
        return rig;
    }

    private static RigArray keys(RigElementKey... keys) {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (RigElementKey key : keys) {
            array.add(key);
        }
        return array;
    }

    private static List<RigElementKey> list(RigArray array) {
        List<RigElementKey> list = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            list.add(array.get(i));
        }
        return list;
    }

    private static RigPose take(RigContext context, RigElementKey... only) {
        RigPose pose = new RigPose();
        RigPoseUnits.get(false, ALL, keys(only), pose, new RigPoseUnits.Chosen(), context);
        return pose;
    }

    private static void apply(RigContext context, RigPose pose, RigSpace space, float weight, RigElementKey... only) {
        RigPoseUnits.apply(pose, ALL, space, keys(only), weight, new RigPoseUnits.Chosen(), context);
    }

    private static Trs global(RigContext context, RigElementKey key) {
        RigHierarchy h = context.hierarchy();
        return h.getGlobalTransform(h.findTransform(key), new Trs());
    }

    private static void put(RigContext context, RigElementKey key, Trs global) {
        RigHierarchy h = context.hierarchy();
        h.setGlobalTransform(h.findTransform(key), global, true);
    }

    @Test
    void aPoseIsTakenAndPutBack() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            RigPose pose = take(context);
            RigArray items = new RigArray(RigElementKey.TYPE);
            RigPoseUnits.getItems(pose, ALL, items);
            assertEquals(List.of(ROOT, A, B, SPACE, CTL, BLINK), list(items));

            // everything moved, a curve given a value, the control made to follow the null
            put(context, A, move(5f, 5f, 5f));
            h.setCurveValue(h.findCurve("blink"), 0.5f);
            assertTrue(h.switchToParent(h.findControl("ctl"), h.findNull("space"), false));
            apply(context, pose, RigSpace.LOCAL, 1f);
            near(1f, 0f, 0f, global(context, A).translation);
            near(2f, 0f, 0f, global(context, B).translation);
            assertFalse(h.isCurveValueSet(h.findCurve("blink")), "it had no value when the pose was taken");
            assertSame(h.findBone("root"), h.activeParent(h.findControl("ctl")));

            // part of the way
            put(context, A, move(3f, 0f, 0f));
            apply(context, pose, RigSpace.LOCAL, 0.5f);
            near(2f, 0f, 0f, global(context, A).translation);
            apply(context, pose, RigSpace.LOCAL, 0f);
            near(2f, 0f, 0f, global(context, A).translation);
            apply(context, pose, RigSpace.LOCAL, 1f);

            // to where it was in the rig's space, whatever its parent has done since; and only what is named
            put(context, ROOT, move(0f, 10f, 0f));
            near(1f, 10f, 0f, global(context, A).translation);
            apply(context, pose, RigSpace.GLOBAL, 1f, A);
            near(1f, 0f, 0f, global(context, A).translation);
            near(0f, 10f, 0f, global(context, ROOT).translation);

            // only the types asked for
            h.setCurveValue(h.findCurve("blink"), 0.5f);
            RigPoseUnits.apply(
                    pose, RigElementFilter.BONE, RigSpace.LOCAL, keys(), 1f, new RigPoseUnits.Chosen(), context);
            assertTrue(h.isCurveValueSet(h.findCurve("blink")));
            near(0f, 0f, 0f, global(context, ROOT).translation);
        });
    }

    @Test
    void aPoseIsItsOwnCopyAndIsRead() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            assertTrue(RigPoseUnits.isEmpty(new RigPose()));
            h.setCurveValue(h.findCurve("blink"), 0.7f);
            RigPose pose = take(context);
            assertFalse(RigPoseUnits.isEmpty(pose));
            // the rig moving on changes nothing in it
            put(context, A, move(9f, 9f, 9f));
            h.setCurveValue(h.findCurve("blink"), 0.1f);

            BoolRef valid = new BoolRef();
            Trs transform = new Trs();
            FloatRef curve = new FloatRef();
            RigPoseUnits.getTransform(pose, B, RigSpace.GLOBAL, valid, transform, curve);
            assertTrue(valid.value);
            near(2f, 0f, 0f, transform.translation);
            RigPoseUnits.getTransform(pose, B, RigSpace.LOCAL, valid, transform, curve);
            near(1f, 0f, 0f, transform.translation);
            RigPoseUnits.getTransform(pose, BLINK, RigSpace.LOCAL, valid, transform, curve);
            assertTrue(valid.value);
            assertEquals(0.7f, curve.value);
            RigPoseUnits.getTransform(pose, MISSING, RigSpace.GLOBAL, valid, transform, curve);
            assertFalse(valid.value);
            near(0f, 0f, 0f, transform.translation);

            RigPoseUnits.getCurve(pose, "blink", valid, curve, new RigPoseUnits.Named());
            assertTrue(valid.value);
            assertEquals(0.7f, curve.value);
            RigPoseUnits.getCurve(pose, "frown", valid, curve, new RigPoseUnits.Named());
            assertFalse(valid.value);
            assertEquals(0f, curve.value);

            RigArray items = new RigArray(RigElementKey.TYPE);
            RigPoseUnits.getItems(pose, RigElementFilter.BONE, items);
            assertEquals(List.of(ROOT, A, B), list(items));
            RigArray transforms = new RigArray(RigType.TRANSFORM);
            RigPoseUnits.getTransformArray(pose, RigSpace.GLOBAL, valid, transforms);
            assertTrue(valid.value);
            assertEquals(6, transforms.size());
            near(1f, 0f, 0f, transforms.<Trs>get(1).translation);
            near(0f, 5f, 0f, transforms.<Trs>get(3).translation);
            RigPoseUnits.getTransformArray(new RigPose(), RigSpace.GLOBAL, valid, transforms);
            assertFalse(valid.value);
            assertEquals(0, transforms.size());

            // a curve with no value when the pose was taken has none in the pose
            h.unsetCurveValue(h.findCurve("blink"));
            RigPoseUnits.getCurve(take(context, BLINK), "blink", valid, curve, new RigPoseUnits.Named());
            assertFalse(valid.value);
            // only what was asked for is taken
            RigPoseUnits.getItems(take(context, B, CTL), ALL, items);
            assertEquals(List.of(B, CTL), list(items));
        });
    }

    private static List<RigElementKey> delta(
            RigPose a, RigPose b, float position, float rotation, float curve, RigSpace space, RigElementKey... only) {
        BoolRef equal = new BoolRef();
        RigArray differing = new RigArray(RigElementKey.TYPE);
        RigPoseUnits.getDelta(a, b, position, rotation, 0f, curve, ALL, space, keys(only), equal, differing);
        assertEquals(differing.isEmpty(), equal.value);
        return list(differing);
    }

    @Test
    void twoPosesAreComparedAndWhatDiffersNamed() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            h.setCurveValue(h.findCurve("blink"), 0.7f);
            RigPose before = take(context);
            assertEquals(List.of(), delta(before, take(context), 0.001f, 0.001f, 0.001f, RigSpace.LOCAL));

            // a moved: from its parent only it has changed; in the rig's space what hangs under it has too
            put(context, A, move(1.5f, 0f, 0f));
            RigPose moved = take(context);
            assertEquals(List.of(A), delta(before, moved, 0.001f, 0f, 0f, RigSpace.LOCAL));
            assertEquals(List.of(A, B), delta(before, moved, 0.001f, 0f, 0f, RigSpace.GLOBAL));
            // not far enough to count, or not looked at
            assertEquals(List.of(), delta(before, moved, 1f, 0f, 0f, RigSpace.GLOBAL));
            assertEquals(List.of(), delta(before, moved, 0f, 0f, 0f, RigSpace.GLOBAL));

            // turned ten degrees
            Trs turned = move(1f, 0f, 0f);
            turned.rotation.rotationY((float) Math.toRadians(10));
            h.setLocalTransform(h.findBone("a"), turned, true);
            RigPose rotated = take(context);
            assertEquals(List.of(A), delta(before, rotated, 0f, 5f, 0f, RigSpace.LOCAL));
            assertEquals(List.of(), delta(before, rotated, 0f, 20f, 0f, RigSpace.LOCAL));

            // a curve
            h.setCurveValue(h.findCurve("blink"), 0.75f);
            assertEquals(List.of(), delta(before, take(context), 0f, 0f, 0.1f, RigSpace.LOCAL));
            h.setCurveValue(h.findCurve("blink"), 0.9f);
            assertEquals(List.of(BLINK), delta(before, take(context), 0f, 0f, 0.1f, RigSpace.LOCAL));
            h.unsetCurveValue(h.findCurve("blink"));
            assertEquals(List.of(BLINK), delta(before, take(context), 0f, 0f, 0f, RigSpace.LOCAL), "one has none");

            // only what is named, and what either pose has not got differs
            assertEquals(List.of(B), delta(before, moved, 0.001f, 0f, 0f, RigSpace.GLOBAL, B, ROOT));
            assertEquals(List.of(MISSING), delta(before, moved, 0f, 0f, 0f, RigSpace.LOCAL, MISSING, ROOT));
            RigPose part = take(context, ROOT);
            assertEquals(List.of(A, B, SPACE, CTL, BLINK), delta(before, part, 0f, 0f, 0f, RigSpace.LOCAL));
            assertEquals(List.of(A, B, SPACE, CTL, BLINK), delta(part, before, 0f, 0f, 0f, RigSpace.LOCAL));
        });
    }

    @Test
    void aPoseIsMadeOfTransformsGiven() {
        ControlRig rig = solving(context -> {
            RigArray locals = new RigArray(RigType.TRANSFORM);
            RigArray globals = new RigArray(RigType.TRANSFORM);
            for (int i = 0; i < 3; i++) {
                locals.add(move(i, 0f, 0f));
                globals.add(move(i, 1f, 0f));
            }
            RigPose pose = new RigPose();
            RigPoseUnits.create(keys(A, MISSING, CTL), locals, globals, pose, context);
            assertEquals(2, pose.size());
            assertEquals(A, pose.key(0));
            near(0f, 1f, 0f, pose.global(0).translation);
            assertEquals(CTL, pose.key(1));
            near(2f, 0f, 0f, pose.local(1).translation);
            assertEquals(ROOT, pose.activeParent(1));
            // put on the rig like any other
            apply(context, pose, RigSpace.GLOBAL, 1f);
            near(0f, 1f, 0f, global(context, A).translation);
            near(2f, 1f, 0f, global(context, CTL).translation);

            RigPoseUnits.create(keys(A), locals, globals, pose, context);
            assertTrue(pose.isEmpty());
        });
        assertEquals(
                List.of("Create Pose Cache: 3 and 3 transforms for 1 items"),
                rig.context().messages().stream().map(RigContext.Message::text).toList());
    }
}
