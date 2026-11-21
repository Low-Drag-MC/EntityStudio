package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.controlrig.units.RigConstraintUnits.Constraint;
import com.lowdragmc.entitystudio.core.controlrig.units.RigConstraintUnits.InterpolationType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxisFilter;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The constraints, called as the methods they are from inside a rig's solve. The rig, all under a root at the
 * origin: {@code a} ten along x and {@code b} ten along z to be followed; {@code child} five up to follow them;
 * {@code held}, five up under a {@code holder} of its own; a control resting two up; a {@code head} five up with a
 * {@code nose} one along x from it.
 */
class RigConstraintUnitsTest {

    private static final float QUARTER = (float) (Math.PI / 2);
    private static final float ROOT_HALF = (float) Math.sqrt(0.5);
    private static final RigElementKey A = RigElementKey.bone("a");
    private static final RigElementKey B = RigElementKey.bone("b");
    private static final RigElementKey C = RigElementKey.bone("c");
    private static final RigElementKey CHILD = RigElementKey.bone("child");
    private static final RigElementKey HOLDER = RigElementKey.bone("holder");
    private static final RigElementKey HELD = RigElementKey.bone("held");
    private static final RigElementKey CTL = RigElementKey.control("ctl");
    private static final RigElementKey HEAD = RigElementKey.bone("head");
    private static final RigElementKey NOSE = RigElementKey.bone("nose");
    private static final RigElementKey MISSING = RigElementKey.bone("no such bone");
    private static final RigElementKey NONE = RigElementKey.NONE;
    private static final RigAxisFilter ALL = RigAxisFilter.ALL;
    private static final Vector3fc X = new Vector3f(1f, 0f, 0f);
    private static final Vector3fc Y = new Vector3f(0f, 1f, 0f);

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static Trs turnedY(float x, float y, float z, float radians) {
        Trs t = move(x, y, z);
        t.rotation.rotationY(radians);
        return t;
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-3f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static ControlRig solving(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, null);
                    h.addBone("a", root, move(10f, 0f, 0f));
                    h.addBone("b", root, move(0f, 0f, 10f));
                    h.addBone("c", root, move(0f, 0f, 0f));
                    h.addBone("child", root, move(0f, 5f, 0f));
                    var holder = h.addBone("holder", root, null);
                    h.addBone("held", holder, move(0f, 5f, 0f));
                    h.addControl("ctl", root, new RigControlSettings(), null, move(0f, 2f, 0f), null);
                    var head = h.addBone("head", root, move(0f, 5f, 0f));
                    h.addBone("nose", head, move(1f, 0f, 0f));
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

    private static void put(RigContext context, RigElementKey key, Trs global) {
        RigHierarchy h = context.hierarchy();
        h.setGlobalTransform(h.findTransform(key), global, true);
    }

    /** Which way an element's own x points, in the rig's space. */
    private static Vector3f facing(RigContext context, RigElementKey key) {
        return global(context, key).rotation.transform(new Vector3f(1f, 0f, 0f));
    }

    private static RigArray keys(RigElementKey... keys) {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (RigElementKey key : keys) {
            array.add(key);
        }
        return array;
    }

    private static RigArray weights(float... weights) {
        RigArray array = new RigArray(RigType.FLOAT);
        for (float weight : weights) {
            array.addFloat(weight);
        }
        return array;
    }

    private static void parent(
            RigContext context, RigElementKey child, boolean offset, RigArray parents, RigArray weights, float weight) {
        RigConstraintUnits.parentConstraint(
                child,
                offset,
                ALL,
                ALL,
                ALL,
                parents,
                weights,
                InterpolationType.AVERAGE,
                EulerRotationOrder.XZY,
                weight,
                new Constraint(),
                context);
    }

    // ---------------------------------------------------------------------------------------------- aiming

    @Test
    void aTransformIsTurnedToPointOneAxisAtATargetAndKeepAnotherUp() {
        ControlRig rig = solving(context -> {
            Constraint state = new Constraint();
            Trs result = new Trs();
            // x at a place along minus z, y kept up
            aim(context, new Trs(), 1f, new Vector3f(0f, 0f, -5f), RigVectorKind.LOCATION, NONE, 1f, Y, state, result);
            near(0f, 0f, -1f, result.rotation.transform(new Vector3f(X)));
            near(0f, 1f, 0f, result.rotation.transform(new Vector3f(Y)));
            near(0f, 0f, 0f, result.translation);
            // already pointing: only turned about x, to bring y to z
            aim(
                    context,
                    new Trs(),
                    1f,
                    new Vector3f(5f, 0f, 0f),
                    RigVectorKind.LOCATION,
                    NONE,
                    1f,
                    new Vector3f(0f, 0f, 1f),
                    state,
                    result);
            near(1f, 0f, 0f, result.rotation.transform(new Vector3f(X)));
            near(0f, 0f, 1f, result.rotation.transform(new Vector3f(Y)));
            // up the other way: half a turn about x, which leaves x where it points
            aim(
                    context,
                    new Trs(),
                    1f,
                    new Vector3f(5f, 0f, 0f),
                    RigVectorKind.LOCATION,
                    NONE,
                    1f,
                    new Vector3f(0f, -1f, 0f),
                    state,
                    result);
            near(1f, 0f, 0f, result.rotation.transform(new Vector3f(X)));
            near(0f, -1f, 0f, result.rotation.transform(new Vector3f(Y)));
            // half the way to a way to point
            aim(
                    context,
                    new Trs(),
                    0.5f,
                    new Vector3f(0f, 0f, -1f),
                    RigVectorKind.DIRECTION,
                    NONE,
                    0f,
                    Y,
                    state,
                    result);
            near(ROOT_HALF, 0f, -ROOT_HALF, result.rotation.transform(new Vector3f(X)));
            // half the way to straight behind is no way in particular: it stays as it is, and is still a rotation
            aim(
                    context,
                    new Trs(),
                    0.5f,
                    new Vector3f(-1f, 0f, 0f),
                    RigVectorKind.DIRECTION,
                    NONE,
                    0f,
                    Y,
                    state,
                    result);
            assertTrue(result.rotation.isFinite(), "turned to " + result.rotation);
            near(1f, 0f, 0f, result.rotation.transform(new Vector3f(X)));
            // and the same of the second axis: y halfway to straight down, with x where it should be already
            RigConstraintUnits.aimMath(
                    new Trs(),
                    1f,
                    X,
                    X,
                    RigVectorKind.DIRECTION,
                    NONE,
                    0.5f,
                    Y,
                    new Vector3f(0f, -1f, 0f),
                    RigVectorKind.DIRECTION,
                    NONE,
                    1f,
                    result,
                    state,
                    context);
            assertTrue(result.rotation.isFinite(), "turned to " + result.rotation);
            near(0f, 1f, 0f, result.rotation.transform(new Vector3f(Y)));
            // a target given in the space of an element: a, ten along x, turned a quarter about y, has its minus z
            // along the rig's minus x
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            aim(context, new Trs(), 1f, new Vector3f(0f, 0f, -1f), RigVectorKind.DIRECTION, A, 0f, Y, state, result);
            near(-1f, 0f, 0f, result.rotation.transform(new Vector3f(X)));
            // and as a place there: one along a's minus z from a is nine along x
            aim(
                    context,
                    move(9f, 0f, 5f),
                    1f,
                    new Vector3f(0f, 0f, -1f),
                    RigVectorKind.LOCATION,
                    A,
                    0f,
                    Y,
                    state,
                    result);
            near(0f, 0f, -1f, result.rotation.transform(new Vector3f(X)));
            near(9f, 0f, 5f, result.translation);
            // nothing to aim at: where it is already
            aim(
                    context,
                    move(1f, 1f, 1f),
                    1f,
                    new Vector3f(1f, 1f, 1f),
                    RigVectorKind.LOCATION,
                    NONE,
                    0f,
                    Y,
                    state,
                    result);
            near(1f, 0f, 0f, result.rotation.transform(new Vector3f(X)));
        });
        assertEquals(List.of("Aim Math: there is nothing for the primary axis to aim at"), said(rig));
    }

    private static void aim(
            RigContext context,
            Trs input,
            float primaryWeight,
            Vector3fc primaryTarget,
            RigVectorKind primaryKind,
            RigElementKey primarySpace,
            float secondaryWeight,
            Vector3fc up,
            Constraint state,
            Trs result) {
        RigConstraintUnits.aimMath(
                input,
                primaryWeight,
                X,
                primaryTarget,
                primaryKind,
                primarySpace,
                secondaryWeight,
                Y,
                up,
                RigVectorKind.DIRECTION,
                NONE,
                1f,
                result,
                state,
                context);
    }

    @Test
    void anElementIsTurnedWhereItIsAndCarriesWhatHangsUnderIt() {
        solving(context -> {
            RigConstraintUnits.aim(
                    HEAD,
                    1f,
                    X,
                    new Vector3f(0f, 5f, -7f),
                    RigVectorKind.LOCATION,
                    NONE,
                    1f,
                    Y,
                    Y,
                    RigVectorKind.DIRECTION,
                    NONE,
                    1f,
                    new Constraint(),
                    context);
            near(0f, 5f, 0f, global(context, HEAD).translation);
            near(0f, 5f, -1f, global(context, NOSE).translation);
        });
    }

    @Test
    void anElementIsKeptPointingAtWhereOthersAre() {
        solving(context -> {
            Constraint state = new Constraint();
            // c at the origin points its x at the place a and b amount to: five along x and five along minus z
            put(context, B, move(0f, 0f, -10f));
            aimConstraint(context, false, ALL, 1f, state);
            near(ROOT_HALF, 0f, -ROOT_HALF, facing(context, C));
            near(0f, 1f, 0f, global(context, C).rotation.transform(new Vector3f(Y)));
        });
        solving(context -> {
            Constraint state = new Constraint();
            // keeping the offset: turned on, nothing moves
            aimConstraint(context, true, ALL, 1f, state);
            near(1f, 0f, 0f, facing(context, C));
            // a goes from ten along x to ten along minus x: the place they amount to swings a quarter about y,
            // from (5, 0, 5) to (-5, 0, 5), and c with it
            put(context, A, move(-10f, 0f, 0f));
            aimConstraint(context, true, ALL, 1f, state);
            near(0f, 0f, 1f, facing(context, C));
        });
        solving(context -> {
            // half the way, counted once: an eighth of a turn
            put(context, A, move(-10f, 0f, 0f));
            aimConstraint(context, true, ALL, 0.5f, new Constraint());
            near(ROOT_HALF, 0f, ROOT_HALF, facing(context, C));
        });
        solving(context -> {
            // only the turn about x let through: there is none, so it stays
            put(context, A, move(-10f, 0f, 0f));
            aimConstraint(context, true, RigAxisFilter.parse("x"), 1f, new Constraint());
            near(1f, 0f, 0f, facing(context, C));
        });
    }

    private static void aimConstraint(
            RigContext context, boolean maintainOffset, RigAxisFilter filter, float weight, Constraint state) {
        RigConstraintUnits.aimConstraint(
                C,
                maintainOffset,
                filter,
                X,
                Y,
                Y,
                RigVectorKind.DIRECTION,
                NONE,
                keys(A, B),
                weights(),
                EulerRotationOrder.XZY,
                weight,
                state,
                context);
    }

    // ------------------------------------------------------------------------------------------- following

    @Test
    void anElementFollowsOthersAsIfItHungUnderThem() {
        solving(context -> {
            // put where they are, each counting the same: halfway between
            parent(context, CHILD, false, keys(A, B), weights(), 1f);
            near(5f, 0f, 5f, global(context, CHILD).translation);
            // three to one
            parent(context, CHILD, false, keys(A, B), weights(3f, 1f), 1f);
            near(7.5f, 0f, 2.5f, global(context, CHILD).translation);
            // one that is not in the rig and one that counts for nothing are passed over
            parent(context, CHILD, false, keys(A, MISSING, B), weights(1f, 1f, 0f), 1f);
            near(10f, 0f, 0f, global(context, CHILD).translation);
            // and with none left nothing is done
            parent(context, CHILD, false, keys(MISSING), weights(), 1f);
            parent(context, CHILD, false, keys(A), weights(0f), 1f);
            near(10f, 0f, 0f, global(context, CHILD).translation);

            // under a parent of its own that is moved and turned, it is still put where they are
            put(context, HOLDER, turnedY(0f, 1f, 0f, QUARTER));
            parent(context, HELD, false, keys(A, B), weights(), 1f);
            near(5f, 0f, 5f, global(context, HELD).translation);
            // a control too, and where it rests is left as it was
            RigHierarchy h = context.hierarchy();
            parent(context, CTL, false, keys(A, B), weights(), 1f);
            near(5f, 0f, 5f, global(context, CTL).translation);
            near(5f, -2f, 5f, h.getLocalTransform(h.findControl("ctl"), new Trs()).translation);
            near(
                    0f,
                    2f,
                    0f,
                    h.getControlOffsetTransform(h.findControl("ctl"), RigTransformType.CURRENT_GLOBAL, new Trs())
                            .translation);
        });
    }

    @Test
    void keepingTheOffsetCarriesItFromWhereTheRigStartsOut() {
        solving(context -> {
            // turned on, nothing moves
            parent(context, CHILD, true, keys(A, B), weights(), 1f);
            near(0f, 5f, 0f, global(context, CHILD).translation);
            // a moves two along x: the child, carried half by it, moves one
            put(context, A, move(12f, 0f, 0f));
            parent(context, CHILD, true, keys(A, B), weights(), 1f);
            near(1f, 5f, 0f, global(context, CHILD).translation);
            // a turns a quarter about y where it was: carried by a alone the child would swing from ten behind it
            // along x to ten along z from it, (10, 5, 10); by b alone it stays; half each
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            parent(context, CHILD, true, keys(A, B), weights(), 1f);
            near(5f, 5f, 5f, global(context, CHILD).translation);
            // and turned half of a's quarter
            near(ROOT_HALF, 0f, -ROOT_HALF, facing(context, CHILD));
        });
    }

    @Test
    void partOfTheWayAndOnlyAlongSomeAxes() {
        solving(context -> {
            parent(context, CHILD, false, keys(A, B), weights(), 0.5f);
            near(2.5f, 2.5f, 2.5f, global(context, CHILD).translation);
        });
        solving(context -> {
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            RigConstraintUnits.parentConstraint(
                    CHILD,
                    false,
                    RigAxisFilter.parse("xz"),
                    RigAxisFilter.NONE,
                    ALL,
                    keys(A, B),
                    weights(),
                    InterpolationType.AVERAGE,
                    EulerRotationOrder.XZY,
                    1f,
                    new Constraint(),
                    context);
            // its height and how it is turned are its own
            near(5f, 5f, 5f, global(context, CHILD).translation);
            near(1f, 0f, 0f, facing(context, CHILD));
        });
        solving(context -> {
            // rotations blended one after another come to the same as all at once when it is the true blend:
            // none, a quarter and a half about y, a third each, make a quarter
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            put(context, B, turnedY(0f, 0f, 10f, 2f * QUARTER));
            RigConstraintUnits.parentConstraint(
                    CHILD,
                    false,
                    ALL,
                    ALL,
                    ALL,
                    keys(C, A, B),
                    weights(),
                    InterpolationType.SHORTEST,
                    EulerRotationOrder.XZY,
                    1f,
                    new Constraint(),
                    context);
            near(0f, 0f, -1f, facing(context, CHILD));
            near(10f / 3f, 0f, 10f / 3f, global(context, CHILD).translation);
        });
    }

    @Test
    void whereATransformWouldBeCarriedTo() {
        solving(context -> {
            Trs output = new Trs();
            put(context, A, move(12f, 0f, 0f));
            RigConstraintUnits.parentConstraintMath(
                    move(0f, 5f, 0f), keys(A), weights(), InterpolationType.AVERAGE, output, new Constraint(), context);
            near(2f, 5f, 0f, output.translation);
            RigConstraintUnits.parentConstraintMath(
                    move(0f, 5f, 0f), keys(), weights(), InterpolationType.AVERAGE, output, new Constraint(), context);
            near(0f, 5f, 0f, output.translation);
        });
    }

    @Test
    void anElementTakesOnlyItsPlaceFromOthers() {
        solving(context -> {
            Constraint state = new Constraint();
            RigHierarchy h = context.hierarchy();
            h.setLocalTransform(h.findTransform(CHILD), turnedY(0f, 5f, 0f, QUARTER), true);
            RigConstraintUnits.positionConstraint(CHILD, false, ALL, keys(A, B), weights(), 1f, state, context);
            near(5f, 0f, 5f, global(context, CHILD).translation);
            near(0f, 0f, -1f, facing(context, CHILD));
            // only its height
            RigConstraintUnits.positionConstraint(
                    HEAD, false, RigAxisFilter.parse("y"), keys(A), weights(), 1f, state, context);
            near(0f, 0f, 0f, global(context, HEAD).translation);
        });
        solving(context -> {
            Constraint state = new Constraint();
            // keeping the offset: nothing moves, then it moves as what it follows does
            RigConstraintUnits.positionConstraint(CHILD, true, ALL, keys(A, B), weights(), 1f, state, context);
            near(0f, 5f, 0f, global(context, CHILD).translation);
            put(context, A, move(12f, 0f, 0f));
            RigConstraintUnits.positionConstraint(CHILD, true, ALL, keys(A, B), weights(), 1f, state, context);
            near(1f, 5f, 0f, global(context, CHILD).translation);
        });
        solving(context -> {
            // the offset is kept in the frame of the element's own parent, and turns with it: from the place they
            // amount to, (5, 0, 5), the held bone was (-5, 5, -5) away; its holder turned a quarter about y makes
            // that (-5, 5, 5)
            put(context, HOLDER, turnedY(0f, 0f, 0f, QUARTER));
            RigConstraintUnits.positionConstraint(
                    HELD, true, ALL, keys(A, B), weights(), 1f, new Constraint(), context);
            near(0f, 5f, 10f, global(context, HELD).translation);
        });
    }

    @Test
    void anElementTakesOnlyItsRotationFromOthers() {
        solving(context -> {
            Constraint state = new Constraint();
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            rotation(context, false, ALL, 1f, state);
            near(ROOT_HALF, 0f, -ROOT_HALF, facing(context, CHILD));
            near(0f, 5f, 0f, global(context, CHILD).translation);
        });
        solving(context -> {
            Constraint state = new Constraint();
            // keeping the offset: as it was until what it follows turns, then turned with it from there
            rotation(context, true, ALL, 1f, state);
            near(1f, 0f, 0f, facing(context, CHILD));
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            put(context, B, turnedY(0f, 0f, 10f, QUARTER));
            rotation(context, true, ALL, 1f, state);
            near(0f, 0f, -1f, facing(context, CHILD));
            rotation(context, true, ALL, 0.5f, state);
            near(0f, 0f, -1f, facing(context, CHILD));
        });
        solving(context -> {
            // only the turn about x let through, of which there is none
            put(context, A, turnedY(10f, 0f, 0f, QUARTER));
            rotation(context, false, RigAxisFilter.parse("x"), 1f, new Constraint());
            near(1f, 0f, 0f, facing(context, CHILD));
            rotation(context, false, RigAxisFilter.parse("y"), 1f, new Constraint());
            near(ROOT_HALF, 0f, -ROOT_HALF, facing(context, CHILD));
        });
    }

    private static void rotation(
            RigContext context, boolean maintainOffset, RigAxisFilter filter, float weight, Constraint state) {
        RigConstraintUnits.rotationConstraint(
                CHILD,
                maintainOffset,
                filter,
                keys(A, B),
                weights(),
                InterpolationType.AVERAGE,
                EulerRotationOrder.XZY,
                weight,
                state,
                context);
    }

    @Test
    void anElementTakesOnlyItsSizeFromOthers() {
        solving(context -> {
            Constraint state = new Constraint();
            Trs big = move(10f, 0f, 0f);
            big.scale.set(4f);
            put(context, A, big);
            // sizes blend by multiplying: halfway between four times and once is twice
            RigConstraintUnits.scaleConstraint(CHILD, false, ALL, keys(A, B), weights(), 1f, state, context);
            near(2f, 2f, 2f, global(context, CHILD).scale);
            near(0f, 5f, 0f, global(context, CHILD).translation);
            RigConstraintUnits.scaleConstraint(
                    HEAD, false, RigAxisFilter.parse("y"), keys(A), weights(), 1f, state, context);
            near(1f, 4f, 1f, global(context, HEAD).scale);
            RigConstraintUnits.scaleConstraint(HELD, false, ALL, keys(A), weights(), 0.5f, state, context);
            near(2.5f, 2.5f, 2.5f, global(context, HELD).scale);
        });
        solving(context -> {
            Constraint state = new Constraint();
            RigConstraintUnits.scaleConstraint(CHILD, true, ALL, keys(A, B), weights(), 1f, state, context);
            near(1f, 1f, 1f, global(context, CHILD).scale);
            Trs big = move(10f, 0f, 0f);
            big.scale.set(9f);
            put(context, A, big);
            RigConstraintUnits.scaleConstraint(CHILD, true, ALL, keys(A, B), weights(), 1f, state, context);
            near(3f, 3f, 3f, global(context, CHILD).scale);
        });
    }

    @Test
    void anAxisFilterIsWrittenAsTheLettersOfItsAxes() {
        assertEquals(new RigAxisFilter(true, false, true), RigAxisFilter.parse("xz"));
        assertEquals(new RigAxisFilter(true, true, true), RigAxisFilter.parse(" Z, y x "));
        assertEquals(RigAxisFilter.NONE, RigAxisFilter.parse("none"));
        assertEquals(RigAxisFilter.NONE, RigAxisFilter.parse(""));
        assertEquals("xz", new RigAxisFilter(true, false, true).toString());
        assertEquals("none", RigAxisFilter.NONE.toString());
        assertEquals(RigAxisFilter.ALL, RigAxisFilter.TYPE.defaultValue());
        assertEquals(
                RigAxisFilter.parse("y"),
                RigAxisFilter.TYPE.parse(RigAxisFilter.TYPE.format(RigAxisFilter.parse("y"))));
        assertThrows(IllegalArgumentException.class, () -> RigAxisFilter.parse("w"));
    }
}
