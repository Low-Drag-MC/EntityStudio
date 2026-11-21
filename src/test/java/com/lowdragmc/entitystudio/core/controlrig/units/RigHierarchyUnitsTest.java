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
import com.lowdragmc.entitystudio.core.controlrig.units.RigHierarchyUnits.ModifyMode;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.function.Consumer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The nodes that read and write the rig's elements, called as the methods they are from inside a rig's own events:
 * a root one up, an arm of three bones each one along x from the last, and a control under the root.
 */
class RigHierarchyUnitsTest {

    private static final float QUARTER = (float) (Math.PI / 2);
    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey UPPER = RigElementKey.bone("upper");
    private static final RigElementKey LOWER = RigElementKey.bone("lower");
    private static final RigElementKey HAND = RigElementKey.bone("hand");
    private static final RigElementKey CONTROL = RigElementKey.control("grip");
    private static final RigElementKey MISSING = RigElementKey.bone("no such bone");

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
                actual.distance(x, y, z) < 1e-4f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    /** A rig that does {@code construction} when it is constructed and {@code solve} each time it is solved. */
    private static ControlRig rig(Consumer<RigContext> construction, Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, move(0f, 1f, 0f));
                    var upper = h.addBone("upper", root, move(1f, 0f, 0f));
                    var lower = h.addBone("lower", upper, move(1f, 0f, 0f));
                    h.addBone("hand", lower, move(1f, 0f, 0f));
                    h.addControl("grip", root, new RigControlSettings(), null, move(0f, 2f, 0f), null);
                })
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        construction.accept(context);
                    }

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

    private static ControlRig solving(Consumer<RigContext> solve) {
        return rig(context -> {}, solve);
    }

    private static Vector3f global(ControlRig rig, RigElementKey key) {
        RigHierarchy h = rig.hierarchy();
        return new Vector3f(h.getGlobalTransform(h.findTransform(key), new Trs()).translation);
    }

    private static Vector3f local(ControlRig rig, RigElementKey key) {
        RigHierarchy h = rig.hierarchy();
        return new Vector3f(h.getLocalTransform(h.findTransform(key), new Trs()).translation);
    }

    private static RigArray keys(RigElementKey... keys) {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (RigElementKey key : keys) {
            array.add(key);
        }
        return array;
    }

    // ------------------------------------------------------------------------------------------------ setting

    @Test
    void settingATransformGoesAShareOfTheWayAndCarriesChildrenOrLeavesThem() {
        ControlRig rig = solving(context -> RigHierarchyUnits.setTransform(
                UPPER, RigSpace.GLOBAL, false, move(1f, 5f, 0f), 1f, true, new RigHierarchyUnits.Item(), context));
        near(1f, 5f, 0f, global(rig, UPPER));
        near(3f, 5f, 0f, global(rig, HAND));

        // half the way from (1, 1, 0) to (1, 5, 0)
        rig = solving(context -> RigHierarchyUnits.setTransform(
                UPPER, RigSpace.GLOBAL, false, move(1f, 5f, 0f), 0.5f, true, new RigHierarchyUnits.Item(), context));
        near(1f, 3f, 0f, global(rig, UPPER));

        // what hangs under it stays where it was
        rig = solving(context -> RigHierarchyUnits.setTransform(
                UPPER, RigSpace.GLOBAL, false, move(1f, 5f, 0f), 1f, false, new RigHierarchyUnits.Item(), context));
        near(1f, 5f, 0f, global(rig, UPPER));
        near(2f, 1f, 0f, global(rig, LOWER));

        // from its parent rather than in the rig's space
        rig = solving(context -> RigHierarchyUnits.setTransform(
                UPPER, RigSpace.LOCAL, false, move(0f, 0f, 4f), 1f, true, new RigHierarchyUnits.Item(), context));
        near(0f, 1f, 4f, global(rig, UPPER));

        // no weight does nothing, and a bone that is not there is said once and passed over
        rig = solving(context -> {
            RigHierarchyUnits.Item item = new RigHierarchyUnits.Item();
            RigHierarchyUnits.setTransform(UPPER, RigSpace.GLOBAL, false, move(9f, 9f, 9f), 0f, true, item, context);
            RigHierarchyUnits.setTransform(MISSING, RigSpace.GLOBAL, false, move(9f, 9f, 9f), 1f, true, item, context);
            RigHierarchyUnits.setTransform(MISSING, RigSpace.GLOBAL, false, move(9f, 9f, 9f), 1f, true, item, context);
        });
        near(1f, 1f, 0f, global(rig, UPPER));
        assertEquals(1, rig.context().messages().size());
    }

    @Test
    void whereAThingStartsOutSetWhileTheRigIsMadeIsWhereItIsToo() {
        ControlRig rig = rig(
                context -> RigHierarchyUnits.setTransform(
                        UPPER, RigSpace.LOCAL, true, move(0f, 3f, 0f), 1f, true, new RigHierarchyUnits.Item(), context),
                context -> {});
        RigHierarchy h = rig.hierarchy();
        near(0f, 3f, 0f, h.getInitialLocalTransform(h.findTransform(UPPER), new Trs()).translation);
        near(0f, 3f, 0f, local(rig, UPPER));

        // set while it is solved, only where it starts out moves
        rig = solving(context -> RigHierarchyUnits.setTransform(
                UPPER, RigSpace.LOCAL, true, move(0f, 3f, 0f), 1f, true, new RigHierarchyUnits.Item(), context));
        h = rig.hierarchy();
        near(0f, 3f, 0f, h.getInitialLocalTransform(h.findTransform(UPPER), new Trs()).translation);
        near(1f, 0f, 0f, local(rig, UPPER));
    }

    @Test
    void whereAControlStartsOutIsItsOffset() {
        // the control rests two above the root, which is one up: three up. Put where it starts out at (5, 5, 5)
        ControlRig rig = rig(
                context -> RigHierarchyUnits.setTransform(
                        CONTROL,
                        RigSpace.GLOBAL,
                        true,
                        move(5f, 5f, 5f),
                        1f,
                        true,
                        new RigHierarchyUnits.Item(),
                        context),
                context -> {});
        RigHierarchy h = rig.hierarchy();
        var control = h.findControl("grip");
        near(5f, 5f, 5f, h.getControlOffsetTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs()).translation);
        near(5f, 5f, 5f, global(rig, CONTROL));
        // and its value is nothing: it sits exactly there
        near(0f, 0f, 0f, local(rig, CONTROL));
    }

    @Test
    void settingOnePartLeavesTheOthers() {
        ControlRig rig = solving(context -> {
            RigHierarchyUnits.Item item = new RigHierarchyUnits.Item();
            RigHierarchyUnits.setTransform(
                    UPPER, RigSpace.LOCAL, false, turnedY(1f, 0f, 0f, QUARTER), 1f, true, item, context);
            RigHierarchyUnits.setTranslation(
                    UPPER, RigSpace.GLOBAL, false, new Vector3f(4f, 4f, 4f), 1f, true, item, context);
        });
        near(4f, 4f, 4f, global(rig, UPPER));
        // still turned a quarter about y: the bone one along x from it is one along minus z
        near(4f, 4f, 3f, global(rig, LOWER));

        rig = solving(context -> RigHierarchyUnits.setRotation(
                UPPER,
                RigSpace.GLOBAL,
                false,
                new Quaternionf().rotationY(QUARTER),
                1f,
                true,
                new RigHierarchyUnits.Item(),
                context));
        near(1f, 1f, 0f, global(rig, UPPER));
        near(1f, 1f, -1f, global(rig, LOWER));

        rig = solving(context -> RigHierarchyUnits.setScale(
                UPPER,
                RigSpace.LOCAL,
                false,
                new Vector3f(2f, 2f, 2f),
                1f,
                true,
                new RigHierarchyUnits.Item(),
                context));
        near(1f, 1f, 0f, global(rig, UPPER));
        near(3f, 1f, 0f, global(rig, LOWER));
    }

    @Test
    void severalAtOnce() {
        Trs[] read = {new Trs(), new Trs()};
        ControlRig rig = solving(context -> {
            RigArray transforms = new RigArray(RigType.TRANSFORM);
            transforms.add(move(0f, 0f, 5f));
            transforms.add(move(0f, 0f, 9f));
            RigHierarchyUnits.Items items = new RigHierarchyUnits.Items();
            RigHierarchyUnits.setTransformArray(
                    keys(UPPER, HAND), RigSpace.GLOBAL, false, transforms, 1f, true, items, context);
            RigArray out = new RigArray(RigType.TRANSFORM);
            RigHierarchyUnits.getTransformArray(
                    keys(UPPER, HAND), RigSpace.GLOBAL, false, out, new RigHierarchyUnits.Items(), context);
            read[0].set(out.<Trs>get(0));
            read[1].set(out.<Trs>get(1));
            // one transform for two elements does nothing, and says so
            RigArray one = new RigArray(RigType.TRANSFORM);
            one.add(move(7f, 7f, 7f));
            RigHierarchyUnits.setTransformArray(
                    keys(UPPER, HAND), RigSpace.GLOBAL, false, one, 1f, true, items, context);
        });
        near(0f, 0f, 5f, global(rig, UPPER));
        near(0f, 0f, 9f, global(rig, HAND));
        near(0f, 0f, 5f, read[0].translation);
        near(0f, 0f, 9f, read[1].translation);
        assertEquals(1, rig.context().messages().size());
    }

    // ---------------------------------------------------------------------------------------- from another

    @Test
    void oneElementAsSeenFromAnotherThatNeedNotBeItsParent() {
        Trs seen = new Trs();
        ControlRig rig = solving(context -> {
            RigHierarchyUnits.getRelativeTransform(
                    HAND, false, UPPER, false, seen, new RigHierarchyUnits.Pair(), context);
            // put the hand three above the root, wherever the root is
            RigHierarchyUnits.setRelativeTransform(
                    HAND, ROOT, false, move(0f, 3f, 0f), 1f, true, new RigHierarchyUnits.Pair(), context);
        });
        near(2f, 0f, 0f, seen.translation);
        near(0f, 4f, 0f, global(rig, HAND));

        // only where: as seen from a root turned a quarter about y, two along its x is two along minus z
        rig = solving(context -> {
            RigHierarchyUnits.setTransform(
                    ROOT,
                    RigSpace.GLOBAL,
                    false,
                    turnedY(0f, 1f, 0f, QUARTER),
                    1f,
                    true,
                    new RigHierarchyUnits.Item(),
                    context);
            RigHierarchyUnits.setRelativeTranslation(
                    HAND, ROOT, false, new Vector3f(2f, 0f, 0f), 1f, true, new RigHierarchyUnits.Pair(), context);
        });
        near(0f, 1f, -2f, global(rig, HAND));

        // only which way: the lower arm turned a quarter about y as the root sees it, and the hand swings with it
        rig = solving(context -> RigHierarchyUnits.setRelativeRotation(
                LOWER,
                ROOT,
                false,
                new Quaternionf().rotationY(QUARTER),
                1f,
                true,
                new RigHierarchyUnits.Pair(),
                context));
        near(2f, 1f, 0f, global(rig, LOWER));
        near(2f, 1f, -1f, global(rig, HAND));
    }

    @Test
    void movingAnElementInItsOwnFrame() {
        ControlRig rig = solving(context -> {
            RigHierarchyUnits.Item item = new RigHierarchyUnits.Item();
            RigHierarchyUnits.setTransform(
                    UPPER, RigSpace.GLOBAL, false, turnedY(1f, 1f, 0f, QUARTER), 1f, true, item, context);
            // one along its own x, which now points along minus z
            RigHierarchyUnits.offsetTransform(UPPER, move(1f, 0f, 0f), 1f, true, item, context);
            // and one that is not there is passed over without a word
            RigHierarchyUnits.offsetTransform(
                    MISSING, move(1f, 0f, 0f), 1f, true, new RigHierarchyUnits.Item(), context);
        });
        near(1f, 1f, -1f, global(rig, UPPER));
        assertEquals(0, rig.context().messages().size());
    }

    @Test
    void changingSeveralElementsEachByItsOwnTransform() {
        Consumer<ModifyMode> none = mode -> {};
        for (ModifyMode mode : ModifyMode.values()) {
            ControlRig rig = solving(context -> {
                RigHierarchyUnits.setTransform(
                        UPPER,
                        RigSpace.GLOBAL,
                        false,
                        turnedY(1f, 1f, 0f, QUARTER),
                        1f,
                        true,
                        new RigHierarchyUnits.Item(),
                        context);
                RigArray transforms = new RigArray(RigType.TRANSFORM);
                transforms.add(move(2f, 0f, 0f));
                RigHierarchyUnits.modifyTransforms(
                        keys(UPPER), transforms, 1f, 0f, 1f, mode, new RigHierarchyUnits.ModifyState(), context);
            });
            Vector3f at = global(rig, UPPER);
            switch (mode) {
                // two along its own x, which points along minus z
                case ADDITIVE_LOCAL -> near(1f, 1f, -2f, at);
                // two along the rig's x
                case ADDITIVE_GLOBAL -> near(3f, 1f, 0f, at);
                // two along x from the root, in place of the one it had
                case OVERRIDE_LOCAL -> near(2f, 1f, 0f, at);
                case OVERRIDE_GLOBAL -> near(2f, 0f, 0f, at);
            }
            none.accept(mode);
        }
        // half the change, by a weight halfway between the least and the most
        ControlRig rig = solving(context -> {
            RigArray transforms = new RigArray(RigType.TRANSFORM);
            transforms.add(move(4f, 0f, 0f));
            RigHierarchyUnits.modifyTransforms(
                    keys(UPPER),
                    transforms,
                    0.5f,
                    0.25f,
                    0.75f,
                    ModifyMode.ADDITIVE_GLOBAL,
                    new RigHierarchyUnits.ModifyState(),
                    context);
        });
        near(3f, 1f, 0f, global(rig, UPPER));
        // at or below the least, nothing
        rig = solving(context -> {
            RigArray transforms = new RigArray(RigType.TRANSFORM);
            transforms.add(move(4f, 0f, 0f));
            RigHierarchyUnits.modifyTransforms(
                    keys(UPPER),
                    transforms,
                    0.25f,
                    0.25f,
                    0.75f,
                    ModifyMode.ADDITIVE_GLOBAL,
                    new RigHierarchyUnits.ModifyState(),
                    context);
        });
        near(1f, 1f, 0f, global(rig, UPPER));
    }

    @Test
    void whereAnElementWouldBeUnderAnotherParentAndWhichIsNearest() {
        Trs projected = new Trs();
        RigElementKey[] nearest = new RigElementKey[3];
        solving(context -> {
            // the hand as it starts out under the upper arm (two along x), carried to where the root is now
            RigHierarchyUnits.setTransform(
                    ROOT,
                    RigSpace.GLOBAL,
                    false,
                    turnedY(0f, 5f, 0f, QUARTER),
                    1f,
                    true,
                    new RigHierarchyUnits.Item(),
                    context);
            RigHierarchyUnits.projectToNewParent(
                    HAND, true, UPPER, true, ROOT, false, projected, new RigHierarchyUnits.Projection(), context);
            RigHierarchyUnits.Closest closest = new RigHierarchyUnits.Closest();
            nearest[0] = RigHierarchyUnits.findClosestItem(
                    keys(UPPER, MISSING, HAND), new Vector3f(0f, 5f, -2.6f), closest, context);
            nearest[1] = RigHierarchyUnits.findClosestItem(keys(), new Vector3f(), closest, context);
            nearest[2] = RigHierarchyUnits.findClosestItem(keys(MISSING), new Vector3f(), closest, context);
        });
        near(0f, 5f, -2f, projected.translation);
        // the root turned: upper at (0, 5, -1), hand at (0, 5, -3)
        assertEquals(HAND, nearest[0]);
        assertFalse(nearest[1].isValid());
        assertFalse(nearest[2].isValid());
    }

    @Test
    void placesAndRotationsToAndFromTheWorld() {
        Vector3f world = new Vector3f();
        Vector3f back = new Vector3f();
        Quaternionf turned = new Quaternionf();
        Quaternionf turnedBack = new Quaternionf();
        ControlRig rig = solving(context -> {});
        rig.context().setToWorldTransform(turnedY(100f, 64f, -50f, QUARTER));
        RigContext context = rig.context();
        RigSolveUnits.toWorldLocation(new Vector3f(1f, 2f, 0f), world, context);
        // turned a quarter about y, one along x is one along minus z; then to where the rig stands
        near(100f, 66f, -51f, world);
        RigSolveUnits.fromWorldLocation(world, back, context);
        near(1f, 2f, 0f, back);
        RigSolveUnits.toWorldRotation(new Quaternionf(), turned, context);
        near(0f, 0f, -1f, turned.transform(new Vector3f(1f, 0f, 0f)));
        RigSolveUnits.fromWorldRotation(turned, turnedBack, context);
        near(1f, 0f, 0f, turnedBack.transform(new Vector3f(1f, 0f, 0f)));
    }
}
