package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementFilter;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * The nodes that say what there is in a rig and what hangs under what, called as the methods they are from inside a
 * rig's own events. The rig: a root with a spine, two arms of two bones each under the spine and a socket on the left
 * hand; a null and a control under the root, the control with the null as a second parent it does not follow; a
 * curve.
 */
class RigItemUnitsTest {

    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey SPINE = RigElementKey.bone("spine");
    private static final RigElementKey ARM_L = RigElementKey.bone("arm_l");
    private static final RigElementKey HAND_L = RigElementKey.bone("hand_l");
    private static final RigElementKey ARM_R = RigElementKey.bone("arm_r");
    private static final RigElementKey HAND_R = RigElementKey.bone("hand_r");
    private static final RigElementKey SPACE = RigElementKey.nul("space");
    private static final RigElementKey GRIP = RigElementKey.control("grip");
    private static final RigElementKey TIP = RigElementKey.socket("tip");
    private static final RigElementKey BLINK = RigElementKey.curve("blink");
    private static final RigElementKey MISSING = RigElementKey.bone("no such bone");
    private static final RigElementKey NONE = RigElementKey.NONE;

    private static ControlRig rig(Consumer<RigContext> construction, Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, null);
                    var spine = h.addBone("spine", root, null);
                    var armL = h.addBone("arm_l", spine, null);
                    var handL = h.addBone("hand_l", armL, null);
                    var armR = h.addBone("arm_r", spine, null);
                    h.addBone("hand_r", armR, null);
                    var space = h.addNull("space", root, null, false);
                    var grip = h.addControl("grip", root, new RigControlSettings(), null, null, null);
                    h.addParent(grip, space, 0f, true);
                    h.addSocket("tip", handL, null, false);
                    h.addCurve("blink", 0f);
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

    private static void gripFollowsTheNull(RigContext context) {
        RigHierarchy h = context.hierarchy();
        assertTrue(h.switchToParent(h.findControl("grip"), h.findNull("space"), false));
    }

    private static List<String> said(ControlRig rig) {
        return rig.context().messages().stream().map(RigContext.Message::text).toList();
    }

    // ---------------------------------------------------------------------------------------- what there is

    @Test
    void everyElementComesAfterWhatItHangsUnder() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            // the control is come to under the null, which the root has before it
            assertEquals(
                    List.of(ROOT, SPINE, ARM_L, HAND_L, TIP, ARM_R, HAND_R, SPACE, GRIP, BLINK),
                    h.traversed().stream().map(RigElement::key).toList());

            RigItemUnits.Listed state = new RigItemUnits.Listed();
            RigArray items = new RigArray(RigElementKey.TYPE);
            RigItemUnits.getAll(RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(ROOT, SPINE, ARM_L, HAND_L, TIP, ARM_R, HAND_R, SPACE, GRIP, BLINK), list(items));
            RigItemUnits.getAll(RigElementFilter.BONE, items, state, context);
            assertEquals(List.of(ROOT, SPINE, ARM_L, HAND_L, ARM_R, HAND_R), list(items));
            RigItemUnits.getAll(RigElementFilter.CURVE, items, state, context);
            assertEquals(List.of(BLINK), list(items));

            assertTrue(RigItemUnits.itemExists(GRIP, new CachedRigElement(), context));
            assertFalse(RigItemUnits.itemExists(MISSING, new CachedRigElement(), context));
            assertFalse(RigItemUnits.itemExists(RigElementKey.bone("grip"), new CachedRigElement(), context));
        });
    }

    @Test
    void elementsAreFoundByWhatIsInTheirNames() {
        solving(context -> {
            RigItemUnits.Listed state = new RigItemUnits.Listed();
            RigArray items = new RigArray(RigElementKey.TYPE);
            // a small letter for its capital
            RigItemUnits.nameSearch("ARM", RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(ARM_L, ARM_R), list(items));
            RigItemUnits.nameSearch("*_l", RigElementFilter.BONE, items, state, context);
            assertEquals(List.of(ARM_L, HAND_L), list(items));
            RigItemUnits.nameSearch("H?nd_*", RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(HAND_L, HAND_R), list(items));
            RigItemUnits.nameSearch("", RigElementFilter.CONTROL, items, state, context);
            assertEquals(List.of(GRIP), list(items));
            RigItemUnits.nameSearch("wing", RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(), list(items));
        });
        assertTrue(RigItemUnits.isLike("*", ""));
        assertTrue(RigItemUnits.isLike("a*b*c", "aXXbYc"));
        assertTrue(RigItemUnits.isLike("a*b", "ab"));
        assertTrue(RigItemUnits.isLike("*b", "abab"));
        assertFalse(RigItemUnits.isLike("a?b", "ab"));
        assertFalse(RigItemUnits.isLike("*x", "abc"));
        assertFalse(RigItemUnits.isLike("a", "ab"));
    }

    // ------------------------------------------------------------------------------------------ up and down

    @Test
    void theParentItWasMadeUnderAndTheOneItFollows() {
        ControlRig rig = solving(context -> {
            RigHierarchyUnits.Item state = new RigHierarchyUnits.Item();
            assertEquals(ARM_L, RigItemUnits.getParent(HAND_L, true, state, context));
            assertEquals(NONE, RigItemUnits.getParent(ROOT, true, state, context));
            assertEquals(NONE, RigItemUnits.getParent(BLINK, true, state, context));
            assertEquals(ROOT, RigItemUnits.getParent(GRIP, true, state, context));
            assertEquals(ROOT, RigItemUnits.getParent(GRIP, false, state, context));
            assertEquals(HAND_L, RigItemUnits.getParent(TIP, true, state, context));
            gripFollowsTheNull(context);
            assertEquals(ROOT, RigItemUnits.getParent(GRIP, true, state, context));
            assertEquals(SPACE, RigItemUnits.getParent(GRIP, false, state, context));
            assertEquals(NONE, RigItemUnits.getParent(MISSING, true, state, context));
            assertEquals(NONE, RigItemUnits.getParent(MISSING, true, state, context));
        });
        assertEquals(List.of("Get Parent: the rig has no " + MISSING), said(rig));
    }

    @Test
    void everythingAnElementHangsUnder() {
        ControlRig rig = solving(context -> {
            RigItemUnits.Listed state = new RigItemUnits.Listed();
            RigArray parents = new RigArray(RigElementKey.TYPE);
            RigItemUnits.getParents(HAND_L, false, false, true, parents, state, context);
            assertEquals(List.of(ARM_L, SPINE, ROOT), list(parents));
            // the same node asked another way gives another answer
            RigItemUnits.getParents(HAND_L, true, false, true, parents, state, context);
            assertEquals(List.of(HAND_L, ARM_L, SPINE, ROOT), list(parents));
            RigItemUnits.getParents(HAND_L, false, true, true, parents, state, context);
            assertEquals(List.of(ROOT, SPINE, ARM_L), list(parents));
            RigItemUnits.getParents(ROOT, false, false, true, parents, state, context);
            assertEquals(List.of(), list(parents));

            RigItemUnits.Listed followed = new RigItemUnits.Listed();
            RigItemUnits.getParents(GRIP, false, false, false, parents, followed, context);
            assertEquals(List.of(ROOT), list(parents));
            gripFollowsTheNull(context);
            RigItemUnits.getParents(GRIP, false, false, false, parents, followed, context);
            assertEquals(List.of(SPACE, ROOT), list(parents), "the node sees that the control follows another");
            RigItemUnits.getParents(GRIP, false, false, true, parents, state, context);
            assertEquals(List.of(ROOT), list(parents));

            RigItemUnits.getParents(MISSING, true, false, true, parents, state, context);
            assertEquals(List.of(), list(parents));
        });
        assertEquals(List.of("Get Parents: the rig has no " + MISSING), said(rig));
    }

    @Test
    void whatHangsUnderAnElement() {
        ControlRig rig = solving(context -> {
            RigItemUnits.Listed state = new RigItemUnits.Listed();
            RigArray items = new RigArray(RigElementKey.TYPE);
            RigItemUnits.getChildren(ROOT, false, false, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(SPINE, SPACE, GRIP), list(items));
            RigItemUnits.getChildren(ROOT, true, false, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(ROOT, SPINE, SPACE, GRIP), list(items));
            // on down, the nearest first, the control once though it has two parents here
            RigItemUnits.getChildren(ROOT, false, true, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(SPINE, SPACE, GRIP, ARM_L, ARM_R, HAND_L, HAND_R, TIP), list(items));
            // a type chooses what is listed, not what is looked under: the socket is under bones
            RigItemUnits.getChildren(SPINE, false, true, true, RigElementFilter.SOCKET, items, state, context);
            assertEquals(List.of(TIP), list(items));
            RigItemUnits.getChildren(ROOT, false, true, true, RigElementFilter.CONTROL, items, state, context);
            assertEquals(List.of(GRIP), list(items));
            RigItemUnits.getChildren(HAND_R, false, true, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(), list(items));
            RigItemUnits.getChildren(BLINK, true, true, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(BLINK), list(items));

            // what follows it right now: the control leaves the root for the null, and the nodes see it
            RigItemUnits.Listed ofRoot = new RigItemUnits.Listed();
            RigItemUnits.Listed ofSpace = new RigItemUnits.Listed();
            RigItemUnits.getChildren(ROOT, false, false, false, RigElementFilter.ALL, items, ofRoot, context);
            assertEquals(List.of(SPINE, SPACE, GRIP), list(items));
            RigItemUnits.getChildren(SPACE, false, false, false, RigElementFilter.ALL, items, ofSpace, context);
            assertEquals(List.of(), list(items));
            gripFollowsTheNull(context);
            RigItemUnits.getChildren(ROOT, false, false, false, RigElementFilter.ALL, items, ofRoot, context);
            assertEquals(List.of(SPINE, SPACE), list(items));
            RigItemUnits.getChildren(SPACE, false, false, false, RigElementFilter.ALL, items, ofSpace, context);
            assertEquals(List.of(GRIP), list(items));
            RigItemUnits.getChildren(ROOT, false, true, false, RigElementFilter.CONTROL, items, ofRoot, context);
            assertEquals(List.of(GRIP), list(items), "under the null, which follows the root");
            // everything that names the root a parent is as it was
            RigItemUnits.getChildren(ROOT, false, false, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(SPINE, SPACE, GRIP), list(items));

            RigItemUnits.getChildren(MISSING, true, true, true, RigElementFilter.ALL, items, state, context);
            assertEquals(List.of(), list(items));
        });
        assertEquals(List.of("Get Children: the rig has no " + MISSING), said(rig));
    }

    @Test
    void aListIsMadeAgainWhenTheRigGainsAnElement() {
        rig(
                context -> {
                    RigItemUnits.Listed state = new RigItemUnits.Listed();
                    RigArray items = new RigArray(RigElementKey.TYPE);
                    RigItemUnits.getChildren(SPACE, false, false, true, RigElementFilter.ALL, items, state, context);
                    assertEquals(List.of(GRIP), list(items));
                    context.controller().addNull("made", context.hierarchy().findNull("space"), null, false);
                    RigItemUnits.getChildren(SPACE, false, false, true, RigElementFilter.ALL, items, state, context);
                    assertEquals(List.of(GRIP, RigElementKey.nul("made")), list(items));
                },
                context -> {});
    }

    @Test
    void whatHangsUnderTheSameParent() {
        solving(context -> {
            RigItemUnits.Listed state = new RigItemUnits.Listed();
            RigArray siblings = new RigArray(RigElementKey.TYPE);
            RigItemUnits.getSiblings(ARM_L, false, true, siblings, state, context);
            assertEquals(List.of(ARM_R), list(siblings));
            RigItemUnits.getSiblings(ARM_L, true, true, siblings, state, context);
            assertEquals(List.of(ARM_L, ARM_R), list(siblings));
            // the top has nothing beside it
            RigItemUnits.getSiblings(ROOT, false, true, siblings, state, context);
            assertEquals(List.of(), list(siblings));
            RigItemUnits.getSiblings(ROOT, true, true, siblings, state, context);
            assertEquals(List.of(ROOT), list(siblings));
            RigItemUnits.getSiblings(BLINK, true, true, siblings, state, context);
            assertEquals(List.of(BLINK), list(siblings));

            // by who follows whom: the control beside the spine and the null until it follows the null
            RigItemUnits.Listed followed = new RigItemUnits.Listed();
            RigItemUnits.getSiblings(SPINE, false, false, siblings, followed, context);
            assertEquals(List.of(SPACE, GRIP), list(siblings));
            gripFollowsTheNull(context);
            RigItemUnits.getSiblings(SPINE, false, false, siblings, followed, context);
            assertEquals(List.of(SPACE), list(siblings));
            RigItemUnits.getSiblings(GRIP, false, false, siblings, followed, context);
            assertEquals(List.of(), list(siblings));
            // what follows nothing follows the world, and the root is alone in that
            RigItemUnits.getSiblings(ROOT, true, false, siblings, followed, context);
            assertEquals(List.of(ROOT), list(siblings));
            RigItemUnits.getSiblings(ROOT, false, false, siblings, followed, context);
            assertEquals(List.of(), list(siblings));
        });
    }

    @Test
    void theElementsFromOneDownToAnother() {
        ControlRig rig = solving(context -> {
            RigItemUnits.Listed state = new RigItemUnits.Listed();
            RigArray items = new RigArray(RigElementKey.TYPE);
            RigItemUnits.getChain(SPINE, HAND_L, true, true, false, items, state, context);
            assertEquals(List.of(SPINE, ARM_L, HAND_L), list(items));
            RigItemUnits.getChain(SPINE, HAND_L, false, true, false, items, state, context);
            assertEquals(List.of(ARM_L, HAND_L), list(items));
            RigItemUnits.getChain(SPINE, HAND_L, true, false, false, items, state, context);
            assertEquals(List.of(SPINE, ARM_L), list(items));
            RigItemUnits.getChain(SPINE, HAND_L, true, true, true, items, state, context);
            assertEquals(List.of(HAND_L, ARM_L, SPINE), list(items));
            // a socket stands for the bone it is on
            RigItemUnits.getChain(SPINE, TIP, true, true, false, items, state, context);
            assertEquals(List.of(SPINE, ARM_L, HAND_L), list(items));
            RigItemUnits.getChain(SPINE, SPINE, true, true, false, items, state, context);
            assertEquals(List.of(SPINE), list(items));
            RigItemUnits.getChain(SPINE, SPINE, false, true, false, items, state, context);
            assertEquals(List.of(), list(items));
            // not one under the other
            RigItemUnits.getChain(ARM_L, HAND_R, true, true, false, items, state, context);
            assertEquals(List.of(), list(items));
            RigItemUnits.getChain(HAND_L, SPINE, true, true, false, items, state, context);
            assertEquals(List.of(), list(items));
            RigItemUnits.getChain(MISSING, HAND_L, true, true, false, items, state, context);
            assertEquals(List.of(), list(items));
            // nothing named is nothing asked
            RigItemUnits.getChain(NONE, HAND_L, true, true, false, items, state, context);
            assertEquals(List.of(), list(items));
        });
        assertEquals(
                List.of(
                        "Get Chain: " + HAND_R + " does not hang under " + ARM_L,
                        "Get Chain: " + SPINE + " does not hang under " + HAND_L,
                        "Get Chain: " + MISSING + " is not in the rig"),
                said(rig));
    }

    @Test
    void whereInAListEachElementsParentIs() {
        solving(context -> {
            RigItemUnits.ParentIndices state = new RigItemUnits.ParentIndices();
            RigArray indices = new RigArray(RigType.INT);
            // the left hand's parent is not in the list, the spine above it is; a curve and a bone that is not
            // there have none
            RigItemUnits.getParentIndices(
                    keys(HAND_L, SPINE, ROOT, HAND_R, BLINK, MISSING, GRIP), indices, state, context);
            assertEquals(List.of(1, 2, -1, 1, -1, -1, 2), ints(indices));
            // the control goes by the parent it follows
            gripFollowsTheNull(context);
            RigItemUnits.getParentIndices(keys(SPACE, GRIP, ROOT), indices, state, context);
            assertEquals(List.of(2, 0, -1), ints(indices));
        });
    }

    private static List<Integer> ints(RigArray array) {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            list.add(array.getInt(i));
        }
        return list;
    }

    // -------------------------------------------------------------------------------------------- of a key

    @Test
    void aKeyMadeTakenApartAndChanged() {
        assertEquals(GRIP, RigItemUnits.item(GRIP));
        RigItemUnits.Made made = new RigItemUnits.Made();
        RigElementKey first = RigItemUnits.make(RigElementType.BONE, "arm_l", made);
        assertEquals(ARM_L, first);
        assertSame(first, RigItemUnits.make(RigElementType.BONE, "arm_l", made), "made once, handed out after");
        assertEquals(RigElementKey.nul("arm_l"), RigItemUnits.make(RigElementType.NULL, "arm_l", made));
        assertEquals(RigElementType.CONTROL, RigItemUnits.type(GRIP));
        assertEquals("grip", RigItemUnits.toName(GRIP));
        assertTrue(RigItemUnits.typeEquals(ARM_L, ROOT));
        assertFalse(RigItemUnits.typeEquals(ARM_L, GRIP));
        assertTrue(RigItemUnits.typeNotEquals(ARM_L, GRIP));
        assertFalse(RigItemUnits.typeNotEquals(ARM_L, ROOT));

        RigItemUnits.Made replaced = new RigItemUnits.Made();
        RigElementKey right = RigItemUnits.replace(ARM_L, "_l", "_r", replaced);
        assertEquals(ARM_R, right);
        assertSame(right, RigItemUnits.replace(ARM_L, "_l", "_r", replaced));
        assertEquals(HAND_R, RigItemUnits.replace(HAND_L, "_l", "_r", replaced));
        assertSame(ARM_L, RigItemUnits.replace(ARM_L, "", "x", replaced), "nothing to change changes nothing");
        assertSame(ARM_L, RigItemUnits.replace(ARM_L, "_L", "_r", replaced), "a capital is not its small letter");
        assertEquals(RigElementKey.bone("b_b"), RigItemUnits.replace(RigElementKey.bone("a_a"), "a", "b", replaced));
    }

    @Test
    void aListOfKeysChanged() {
        solving(context -> {
            RigItemUnits.Replaced state = new RigItemUnits.Replaced();
            RigArray result = new RigArray(RigElementKey.TYPE);
            RigItemUnits.replaceItems(keys(ARM_L, HAND_L, SPINE), "_l", "_r", false, false, result, state, context);
            assertEquals(List.of(ARM_R, HAND_R, SPINE), list(result));
            // what the rig has not got keeps its place as a key that names nothing, or is left out
            RigItemUnits.replaceItems(keys(ARM_L, ROOT), "arm", "leg", false, false, result, state, context);
            assertEquals(List.of(NONE, ROOT), list(result));
            RigItemUnits.replaceItems(keys(ARM_L, ROOT), "arm", "leg", true, false, result, state, context);
            assertEquals(List.of(ROOT), list(result));
            RigItemUnits.replaceItems(keys(ARM_L, ARM_R), "_l", "_r", false, false, result, state, context);
            assertEquals(List.of(ARM_R), list(result));
            RigItemUnits.replaceItems(keys(ARM_L, ARM_R), "_l", "_r", false, true, result, state, context);
            assertEquals(List.of(ARM_R, ARM_R), list(result));
            // another list through the same node
            RigItemUnits.replaceItems(keys(HAND_L), "_l", "_r", false, true, result, state, context);
            assertEquals(List.of(HAND_R), list(result));
        });
    }

    // ------------------------------------------------------------------------------------------------ curves

    @Test
    void aCurveIsThereOrNotAndItsValueTakenAway() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            assertTrue(RigHierarchyUnits.curveExists("blink", new CachedRigElement(), context));
            assertFalse(RigHierarchyUnits.curveExists("frown", new CachedRigElement(), context));
            assertFalse(RigHierarchyUnits.curveExists("root", new CachedRigElement(), context), "a bone is no curve");
            RigHierarchyUnits.Item state = new RigHierarchyUnits.Item();
            RigHierarchyUnits.setCurveValue("blink", 0.5f, state, context);
            assertTrue(h.isCurveValueSet(h.findCurve("blink")));
            RigHierarchyUnits.unsetCurveValue("blink", state, context);
            assertFalse(h.isCurveValueSet(h.findCurve("blink")));
            assertTrue(RigHierarchyUnits.curveExists("blink", new CachedRigElement(), context), "still there");
        });
    }
}
