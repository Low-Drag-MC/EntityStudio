package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.TwoBoneIK;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigEasingType;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import com.lowdragmc.entitystudio.core.rigvm.ValueRef;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The solvers, called as the methods they are from inside a rig's solve. The rig: an arm of a shoulder two up, an
 * elbow one along x from it and a hand one along x from that; a chain of four, {@code c0} to {@code c3}, each one
 * along x from the last, five along z; a chain of five, {@code d0} to {@code d4}, the same ten along z.
 */
class RigIkUnitsTest {

    private static final float QUARTER = (float) (Math.PI / 2);
    private static final float ROOT_HALF = (float) Math.sqrt(0.5);
    private static final float ROOT_TWO = (float) Math.sqrt(2.0);
    private static final RigElementKey SHOULDER = RigElementKey.bone("shoulder");
    private static final RigElementKey ELBOW = RigElementKey.bone("elbow");
    private static final RigElementKey HAND = RigElementKey.bone("hand");
    private static final RigElementKey NONE = RigElementKey.NONE;
    private static final Vector3fc X = new Vector3f(1f, 0f, 0f);
    private static final Vector3fc Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc POLE_UP = new Vector3f(0f, 10f, 0f);

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-3f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static RigElementKey c(int i) {
        return RigElementKey.bone("c" + i);
    }

    private static RigElementKey d(int i) {
        return RigElementKey.bone("d" + i);
    }

    private static ControlRig solving(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, null);
                    var shoulder = h.addBone("shoulder", root, move(0f, 2f, 0f));
                    var elbow = h.addBone("elbow", shoulder, move(1f, 0f, 0f));
                    h.addBone("hand", elbow, move(1f, 0f, 0f));
                    var link = h.addBone("c0", root, move(0f, 0f, 5f));
                    for (int i = 1; i < 4; i++) {
                        link = h.addBone("c" + i, link, move(1f, 0f, 0f));
                    }
                    link = h.addBone("d0", root, move(0f, 0f, 10f));
                    for (int i = 1; i < 5; i++) {
                        link = h.addBone("d" + i, link, move(1f, 0f, 0f));
                    }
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

    private static List<String> said(ControlRig rig) {
        return rig.context().messages().stream().map(RigContext.Message::text).toList();
    }

    private static Trs global(RigContext context, RigElementKey key) {
        RigHierarchy h = context.hierarchy();
        return h.getGlobalTransform(h.findTransform(key), new Trs());
    }

    private static Vector3f facing(RigContext context, RigElementKey key) {
        return global(context, key).rotation.transform(new Vector3f(1f, 0f, 0f));
    }

    private static RigArray chain(int count) {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (int i = 0; i < count; i++) {
            array.add(c(i));
        }
        return array;
    }

    private static RigArray floats(float... values) {
        RigArray array = new RigArray(RigType.FLOAT);
        for (float value : values) {
            array.addFloat(value);
        }
        return array;
    }

    // --------------------------------------------------------------------------------------- two bones

    @Test
    void whereTheElbowGoesForTheEndToReach() {
        Vector3f elbow = new Vector3f();
        Vector3f end = new Vector3f();
        TwoBoneIK.Scratch state = new TwoBoneIK.Scratch();
        // two bones of one, the goal the square root of two away: a right angle at the elbow, on the pole's side
        RigIkUnits.basicIkPositions(
                new Vector3f(),
                POLE_UP,
                new Vector3f(ROOT_TWO, 0f, 0f),
                false,
                0.75f,
                1.25f,
                1f,
                1f,
                elbow,
                end,
                state);
        near(ROOT_HALF, ROOT_HALF, 0f, elbow);
        near(ROOT_TWO, 0f, 0f, end);
        // out of reach: straight at it, and the end as far as the limb goes
        RigIkUnits.basicIkPositions(
                new Vector3f(), POLE_UP, new Vector3f(5f, 0f, 0f), false, 0.75f, 1.25f, 1f, 1f, elbow, end, state);
        near(1f, 0f, 0f, elbow);
        near(2f, 0f, 0f, end);
        // allowed to stretch to a quarter more, it reaches a goal a quarter further out than it is long
        RigIkUnits.basicIkPositions(
                new Vector3f(), POLE_UP, new Vector3f(2.5f, 0f, 0f), true, 0.75f, 1.25f, 1f, 1f, elbow, end, state);
        near(1.25f, 0f, 0f, elbow);
        near(2.5f, 0f, 0f, end);
    }

    private static void basicIk(
            RigContext context,
            RigElementKey effectorItem,
            Vector3fc pole,
            RigVectorKind kind,
            RigElementKey space,
            float weight,
            float lengthA,
            float lengthB) {
        RigIkUnits.basicIk(
                SHOULDER,
                ELBOW,
                effectorItem,
                move(ROOT_TWO, 2f, 0f),
                X,
                Y,
                1f,
                pole,
                kind,
                space,
                false,
                0.75f,
                1.25f,
                weight,
                lengthA,
                lengthB,
                true,
                new RigIkUnits.TwoBone(),
                context);
    }

    @Test
    void anArmIsBentToPutItsHandOnAGoal() {
        solving(context -> {
            basicIk(context, HAND, POLE_UP, RigVectorKind.LOCATION, NONE, 1f, 0f, 0f);
            near(0f, 2f, 0f, global(context, SHOULDER).translation);
            near(ROOT_HALF, 2f + ROOT_HALF, 0f, global(context, ELBOW).translation);
            near(ROOT_TWO, 2f, 0f, global(context, HAND).translation);
            // each bone's x lies along it, and its y faces the way the arm bends
            near(ROOT_HALF, ROOT_HALF, 0f, facing(context, SHOULDER));
            near(ROOT_HALF, -ROOT_HALF, 0f, facing(context, ELBOW));
            near(-ROOT_HALF, ROOT_HALF, 0f, global(context, SHOULDER).rotation.transform(new Vector3f(Y)));
            near(ROOT_HALF, ROOT_HALF, 0f, global(context, ELBOW).rotation.transform(new Vector3f(Y)));
            // the hand is turned as the goal is
            near(1f, 0f, 0f, facing(context, HAND));
        });
        solving(context -> {
            // the pole given in the space of an element: c0 is five along z
            basicIk(context, HAND, new Vector3f(0f, 10f, -5f), RigVectorKind.LOCATION, c(0), 1f, 0f, 0f);
            near(ROOT_HALF, 2f + ROOT_HALF, 0f, global(context, ELBOW).translation);
        });
        solving(context -> {
            // a way to point is a place all the same: one up from the rig's origin is below the shoulder
            basicIk(context, HAND, Y, RigVectorKind.DIRECTION, NONE, 1f, 0f, 0f);
            near(ROOT_HALF, 2f - ROOT_HALF, 0f, global(context, ELBOW).translation);
        });
        solving(context -> {
            // half the way: the bones turn half as far and carry each other, so the arm stays whole
            basicIk(context, HAND, POLE_UP, RigVectorKind.LOCATION, NONE, 0.5f, 0f, 0f);
            float eighth = QUARTER / 4f;
            near((float) Math.cos(eighth), 2f + (float) Math.sin(eighth), 0f, global(context, ELBOW).translation);
            assertEquals(1f, global(context, HAND).translation.distance(global(context, ELBOW).translation), 1e-3f);
        });
    }

    @Test
    void theLengthsOfTheBonesAreGivenOrToldByWhatIsAtTheEnd() {
        ControlRig rig = solving(context -> {
            basicIk(context, NONE, POLE_UP, RigVectorKind.LOCATION, NONE, 1f, 0f, 0f);
            near(1f, 2f, 0f, global(context, ELBOW).translation);
            basicIk(context, NONE, POLE_UP, RigVectorKind.LOCATION, NONE, 1f, 1f, 1f);
            near(ROOT_HALF, 2f + ROOT_HALF, 0f, global(context, ELBOW).translation);
            // with nothing named at the end, the hand is only carried by the elbow
            near(ROOT_TWO, 2f, 0f, global(context, HAND).translation);
            // a bone that is not there: nothing done and nothing said
            RigIkUnits.basicIk(
                    RigElementKey.bone("no such bone"),
                    ELBOW,
                    HAND,
                    new Trs(),
                    X,
                    Y,
                    1f,
                    POLE_UP,
                    RigVectorKind.LOCATION,
                    NONE,
                    false,
                    0.75f,
                    1.25f,
                    1f,
                    0f,
                    0f,
                    true,
                    new RigIkUnits.TwoBone(),
                    context);
            near(ROOT_HALF, 2f + ROOT_HALF, 0f, global(context, ELBOW).translation);
        });
        assertEquals(
                List.of("Basic IK: the lengths of the bones are not given, and there is nothing at the end of the limb"
                        + " to tell them by"),
                said(rig));
    }

    @Test
    void threeTransformsBentToReach() {
        Trs root = new Trs();
        Trs elbow = new Trs();
        Trs effector = new Trs();
        RigIkUnits.basicIkTransforms(
                new Trs(),
                POLE_UP,
                move(ROOT_TWO, 0f, 0f),
                X,
                Y,
                1f,
                false,
                0.75f,
                1.25f,
                1f,
                1f,
                move(1f, 0f, 0f),
                root,
                elbow,
                effector,
                new RigIk.TwoBoneWork());
        near(0f, 0f, 0f, root.translation);
        near(ROOT_HALF, ROOT_HALF, 0f, root.rotation.transform(new Vector3f(X)));
        near(ROOT_HALF, ROOT_HALF, 0f, elbow.translation);
        near(ROOT_HALF, -ROOT_HALF, 0f, elbow.rotation.transform(new Vector3f(X)));
        near(ROOT_TWO, 0f, 0f, effector.translation);
    }

    // ------------------------------------------------------------------------------------------ chains

    private static void ccdik(
            RigContext context, Trs effector, float weight, RigArray limitItems, RigArray limits, boolean setEffector) {
        RigIkUnits.ccdik(
                chain(4),
                effector,
                0.001f,
                weight,
                200,
                true,
                180f,
                limitItems,
                limits,
                true,
                setEffector,
                new RigIkUnits.Ccd(),
                context);
    }

    @Test
    void aChainCurlsOntoAGoal() {
        RigArray noKeys = new RigArray(RigElementKey.TYPE);
        solving(context -> {
            // three along and one up from where it starts is within reach of a chain three long
            ccdik(context, move(2f, 1f, 5f), 1f, noKeys, floats(), false);
            assertTrue(global(context, c(3)).translation.distance(2f, 1f, 5f) < 0.02f);
            near(0f, 0f, 5f, global(context, c(0)).translation);
            for (int i = 1; i < 4; i++) {
                assertEquals(
                        1f,
                        global(context, c(i)).translation.distance(global(context, c(i - 1)).translation),
                        1e-3f,
                        "the chain stays whole");
            }
        });
        solving(context -> {
            // no weight: nothing
            ccdik(context, move(2f, 1f, 5f), 0f, noKeys, floats(), true);
            near(3f, 0f, 5f, global(context, c(3)).translation);
        });
        solving(context -> {
            // a joint kept from turning at all does not turn, and the rest do what they can
            RigArray kept = new RigArray(RigElementKey.TYPE);
            kept.add(c(0));
            ccdik(context, move(2f, 1f, 5f), 1f, kept, floats(0f), false);
            near(1f, 0f, 5f, global(context, c(1)).translation);
            assertTrue(global(context, c(3)).translation.distance(3f, 0f, 5f) > 0.1f);
        });
        solving(context -> {
            // out of reach, the end is put on the goal all the same when that is asked for
            Trs goal = move(9f, 9f, 5f);
            goal.rotation.rotationY(QUARTER);
            ccdik(context, goal, 1f, noKeys, floats(), true);
            near(9f, 9f, 5f, global(context, c(3)).translation);
            near(0f, 0f, -1f, facing(context, c(3)));
            assertTrue(global(context, c(2)).translation.distance(0f, 0f, 5f) < 2.001f);
        });
    }

    @Test
    void fabrikPutsTheEndOnTheGoalOnlyWhenAsked() {
        solving(context -> {
            Trs goal = move(9f, 0f, 5f);
            goal.rotation.rotationY(QUARTER);
            RigSolveUnits.fabrik(chain(4), goal, 0.01f, 1f, true, 10, false, new RigSolveUnits.FabrikState(), context);
            near(3f, 0f, 5f, global(context, c(3)).translation);
            near(1f, 0f, 0f, facing(context, c(3)));
            RigSolveUnits.fabrik(chain(4), goal, 0.01f, 1f, true, 10, true, new RigSolveUnits.FabrikState(), context);
            near(9f, 0f, 5f, global(context, c(3)).translation);
            near(0f, 0f, -1f, facing(context, c(3)));
            near(2f, 0f, 5f, global(context, c(2)).translation);
        });
    }

    @Test
    void aChainSlidesAlongItself() {
        solving(context -> {
            // a third of its length towards its first element: each goes where the one before it was, and the
            // first two gather at the start
            RigIkUnits.slideChain(chain(4), 1f / 3f, X, true, new RigIkUnits.Along(), context);
            near(0f, 0f, 5f, global(context, c(0)).translation);
            near(0f, 0f, 5f, global(context, c(1)).translation);
            near(1f, 0f, 5f, global(context, c(2)).translation);
            near(2f, 0f, 5f, global(context, c(3)).translation);
        });
        solving(context -> {
            // half a bone the other way
            RigIkUnits.slideChain(chain(4), -1f / 6f, X, true, new RigIkUnits.Along(), context);
            near(0.5f, 0f, 5f, global(context, c(0)).translation);
            near(1.5f, 0f, 5f, global(context, c(1)).translation);
            near(2.5f, 0f, 5f, global(context, c(2)).translation);
            near(3f, 0f, 5f, global(context, c(3)).translation);
        });
        solving(context -> {
            // round a corner: the chain bent a quarter turn at c1, each element goes to where the next was and
            // points down the chain as it is there
            RigHierarchy h = context.hierarchy();
            Trs bent = move(1f, 0f, 0f);
            bent.rotation.rotationY(-QUARTER);
            h.setLocalTransform(h.findBone("c1"), bent, true);
            near(1f, 0f, 7f, global(context, c(3)).translation);
            RigIkUnits.slideChain(chain(4), -1f / 3f, X, true, new RigIkUnits.Along(), context);
            near(1f, 0f, 5f, global(context, c(0)).translation);
            near(1f, 0f, 6f, global(context, c(1)).translation);
            near(0f, 0f, 1f, facing(context, c(0)));
            // nothing to slide: nothing done
            RigIkUnits.slideChain(chain(4), 0f, Y, true, new RigIkUnits.Along(), context);
            near(0f, 0f, 1f, facing(context, c(0)));
        });
    }

    private static RigArray five() {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (int i = 0; i < 5; i++) {
            array.add(d(i));
        }
        return array;
    }

    /** The angle about y an element is turned from its parent, in quarters of a turn. */
    private static float quarters(RigContext context, RigElementKey key) {
        RigHierarchy h = context.hierarchy();
        Vector3f x =
                h.getLocalTransform(h.findTransform(key), new Trs()).rotation.transform(new Vector3f(1f, 0f, 0f));
        return (float) (Math.atan2(-x.z, x.x) / QUARTER);
    }

    @Test
    void rotationsAreSpreadAlongAChain() {
        RigArray rotations = new RigArray(RigType.QUAT);
        rotations.add(new Quaternionf());
        rotations.add(new Quaternionf().rotationY(QUARTER));
        rotations.add(new Quaternionf());
        solving(context -> {
            // none at the start, a quarter turn halfway, none at the end: each element between gets its share
            RigIkUnits.distributeRotation(
                    five(), rotations, floats(0f, 0.5f, 1f), RigEasingType.LINEAR, 1f, new RigIkUnits.Along(), context);
            float[] expected = {0f, 0.5f, 1f, 0.5f, 0f};
            for (int i = 0; i < 5; i++) {
                assertEquals(expected[i], quarters(context, d(i)), 1e-3f, "d" + i);
            }
        });
        solving(context -> {
            // given in another order, and half of it
            RigArray shuffled = new RigArray(RigType.QUAT);
            shuffled.add(new Quaternionf());
            shuffled.add(new Quaternionf());
            shuffled.add(new Quaternionf().rotationY(QUARTER));
            RigIkUnits.distributeRotation(
                    five(),
                    shuffled,
                    floats(1f, 0f, 0.5f),
                    RigEasingType.LINEAR,
                    0.5f,
                    new RigIkUnits.Along(),
                    context);
            float[] expected = {0f, 0.25f, 0.5f, 0.25f, 0f};
            for (int i = 0; i < 5; i++) {
                assertEquals(expected[i], quarters(context, d(i)), 1e-3f, "d" + i);
            }
        });
        solving(context -> {
            // one rotation is every element's
            RigArray one = new RigArray(RigType.QUAT);
            one.add(new Quaternionf().rotationY(QUARTER));
            RigIkUnits.distributeRotation(
                    five(), one, floats(), RigEasingType.LINEAR, 1f, new RigIkUnits.Along(), context);
            for (int i = 0; i < 5; i++) {
                assertEquals(1f, quarters(context, d(i)), 1e-3f, "d" + i);
            }
            // and none is nothing
            RigIkUnits.distributeRotation(
                    five(),
                    new RigArray(RigType.QUAT),
                    floats(),
                    RigEasingType.LINEAR,
                    1f,
                    new RigIkUnits.Along(),
                    context);
            assertEquals(1f, quarters(context, d(2)), 1e-3f);
        });
    }

    @Test
    void whatThereIsToKnowOfAPlaceAlongAChain() {
        ControlRig rig = solving(context -> {
            RigIkUnits.Along state = new RigIkUnits.Along();
            Trs at = new Trs();
            FloatRef chainLength = new FloatRef();
            FloatRef paramLength = new FloatRef();
            FloatRef stretch = new FloatRef();
            IntRef segment = new IntRef();
            FloatRef segmentLength = new FloatRef();
            FloatRef segmentParam = new FloatRef();
            FloatRef segmentParamLength = new FloatRef();
            ValueRef<RigElementKey> start = new ValueRef<>();
            ValueRef<RigElementKey> end = new ValueRef<>();
            FloatRef segmentStretch = new FloatRef();
            // halfway along a chain three long is halfway between its second and third elements
            RigIkUnits.chainInfo(
                    chain(4),
                    0.5f,
                    true,
                    false,
                    at,
                    chainLength,
                    paramLength,
                    stretch,
                    segment,
                    segmentLength,
                    segmentParam,
                    segmentParamLength,
                    start,
                    end,
                    segmentStretch,
                    state,
                    context);
            near(1.5f, 0f, 5f, at.translation);
            assertEquals(3f, chainLength.value, 1e-4f);
            assertEquals(1.5f, paramLength.value, 1e-4f);
            assertEquals(1f, stretch.value, 1e-4f);
            assertEquals(1, segment.value);
            assertEquals(1f, segmentLength.value, 1e-4f);
            assertEquals(0.5f, segmentParam.value, 1e-4f);
            assertEquals(0.5f, segmentParamLength.value, 1e-4f);
            assertEquals(c(1), start.value);
            assertEquals(c(2), end.value);
            assertEquals(1f, segmentStretch.value, 1e-4f);

            // the last bone pulled out to three long: the chain is five, and halfway is half a unit along the last
            RigHierarchy h = context.hierarchy();
            h.setGlobalTransform(h.findBone("c3"), move(5f, 0f, 5f), true);
            RigIkUnits.chainInfo(
                    chain(4),
                    0.5f,
                    true,
                    false,
                    at,
                    chainLength,
                    paramLength,
                    stretch,
                    segment,
                    segmentLength,
                    segmentParam,
                    segmentParamLength,
                    start,
                    end,
                    segmentStretch,
                    state,
                    context);
            near(2.5f, 0f, 5f, at.translation);
            assertEquals(5f, chainLength.value, 1e-4f);
            assertEquals(5f / 3f, stretch.value, 1e-4f);
            assertEquals(2, segment.value);
            assertEquals(3f, segmentLength.value, 1e-4f);
            assertEquals(1f / 6f, segmentParam.value, 1e-4f);
            assertEquals(3f, segmentStretch.value, 1e-4f);
            assertEquals(c(3), end.value);
            // as the rig starts out, it is as it was
            RigIkUnits.chainInfo(
                    chain(4),
                    0.5f,
                    true,
                    true,
                    at,
                    chainLength,
                    paramLength,
                    stretch,
                    segment,
                    segmentLength,
                    segmentParam,
                    segmentParamLength,
                    start,
                    end,
                    segmentStretch,
                    state,
                    context);
            near(1.5f, 0f, 5f, at.translation);
            assertEquals(3f, chainLength.value, 1e-4f);
            assertEquals(1f, stretch.value, 1e-4f);
            // not asked for, the stretch is given as none
            RigIkUnits.chainInfo(
                    chain(4),
                    0.5f,
                    false,
                    false,
                    at,
                    chainLength,
                    paramLength,
                    stretch,
                    segment,
                    segmentLength,
                    segmentParam,
                    segmentParamLength,
                    start,
                    end,
                    segmentStretch,
                    state,
                    context);
            assertEquals(5f, chainLength.value, 1e-4f);
            assertEquals(1f, stretch.value, 1e-4f);
            assertEquals(1f, segmentStretch.value, 1e-4f);

            RigIkUnits.chainInfo(
                    chain(1),
                    0.5f,
                    true,
                    false,
                    at,
                    chainLength,
                    paramLength,
                    stretch,
                    segment,
                    segmentLength,
                    segmentParam,
                    segmentParamLength,
                    start,
                    end,
                    segmentStretch,
                    state,
                    context);
            assertEquals(0f, chainLength.value);
            assertEquals(RigElementKey.NONE, start.value);
        });
        assertEquals(List.of("Chain Info: a chain is two elements or more"), said(rig));
    }
}
