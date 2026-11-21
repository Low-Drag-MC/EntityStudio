package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What is stored on a rig's elements by name, and their tags. The nodes that store and read a value are families and
 * have no method to call, so those are run as a graph does; the tags are called as the methods they are.
 */
class RigMetadataUnitsTest {

    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey UPPER = RigElementKey.bone("upper");
    private static final RigElementKey HAND = RigElementKey.bone("hand");
    private static final RigElementKey MISSING = RigElementKey.bone("no such bone");

    private static ControlRigDefinition.Builder arm() {
        return ControlRigDefinition.builder().hierarchy(h -> {
            var root = h.addBone("root", null, null);
            var upper = h.addBone("upper", root, null);
            h.addBone("hand", upper, null);
        });
    }

    private static ControlRig rig(ControlRigDefinition definition) {
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        return rig;
    }

    private static ControlRig solving(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(arm().logic(() -> new RigLogic() {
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

    private static List<RigElementKey> list(RigArray array) {
        List<RigElementKey> list = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            list.add(array.get(i));
        }
        return list;
    }

    private static RigArray words(String... words) {
        RigArray array = new RigArray(RigType.STRING);
        for (String word : words) {
            array.add(word);
        }
        return array;
    }

    // --------------------------------------------------------------------------------------------- values

    @Test
    void aValueStoredWhenTheRigIsMadeIsReadWhenItIsSolved() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event(RigEvents.CONSTRUCTION)
                .then(g.unit(RigMetadataUnits.SET, RigType.FLOAT)
                        .set("item", HAND)
                        .set("name", "reach")
                        .set("value", 2.5f))
                .then(g.unit(RigMetadataUnits.SET, RigType.VECTOR3)
                        .set("item", HAND)
                        .set("name", "axis")
                        .set("value", new Vector3f(0f, 1f, 0f)))
                .then(g.unit(RigMetadataUnits.SET, RigType.BOOL)
                        .set("item", UPPER)
                        .set("name", "reach")
                        .set("value", true))
                .then(g.unit(RigMetadataUnits.SET, RigType.enumOf(RigSpace.class))
                        .set("item", HAND)
                        .set("name", "space")
                        .set("value", RigSpace.LOCAL));
        var reach = g.unit(RigMetadataUnits.GET, RigType.FLOAT)
                .set("item", HAND)
                .set("name", "reach")
                .set("default", 9f);
        // a vector asked for as a number is not there
        var wrong = g.unit(RigMetadataUnits.GET, RigType.FLOAT)
                .set("item", HAND)
                .set("name", "axis")
                .set("default", 9f);
        var axis =
                g.unit(RigMetadataUnits.GET, RigType.VECTOR3).set("item", HAND).set("name", "axis");
        var space = g.unit(RigMetadataUnits.GET, RigType.enumOf(RigSpace.class))
                .set("item", HAND)
                .set("name", "space");
        var nowhere = g.unit(RigMetadataUnits.GET, RigType.FLOAT)
                .set("item", MISSING)
                .set("name", "reach")
                .set("default", 7f);
        var has = g.unit(RigMetadataUnits.HAS, RigType.FLOAT).set("item", HAND).set("name", "reach");
        var hasNot =
                g.unit(RigMetadataUnits.HAS, RigType.BOOL).set("item", HAND).set("name", "reach");
        var numbers = g.unit(RigMetadataUnits.FIND_ITEMS, RigType.FLOAT).set("name", "reach");
        var flags = g.unit(RigMetadataUnits.FIND_ITEMS, RigType.BOOL).set("name", "reach");
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Reach").in("value", reach.out("value")))
                .then(g.setVariable("ReachFound").in("value", reach.out("found")))
                .then(g.setVariable("Wrong").in("value", wrong.out("value")))
                .then(g.setVariable("WrongFound").in("value", wrong.out("found")))
                .then(g.setVariable("Axis").in("value", axis.out("value")))
                .then(g.setVariable("Space").in("value", space.out("value")))
                .then(g.setVariable("Nowhere").in("value", nowhere.out("value")))
                .then(g.setVariable("Has").in("value", has.out("found")))
                .then(g.setVariable("HasNot").in("value", hasNot.out("found")))
                .then(g.setVariable("Numbers").in("value", numbers.out("items")))
                .then(g.setVariable("Flags").in("value", flags.out("items")));
        ControlRig rig = rig(arm().variables(v -> v.output("Reach", RigType.FLOAT)
                        .output("ReachFound", RigType.BOOL)
                        .output("Wrong", RigType.FLOAT)
                        .output("WrongFound", RigType.BOOL)
                        .output("Axis", RigType.VECTOR3)
                        .output("Space", RigType.enumOf(RigSpace.class))
                        .output("Nowhere", RigType.FLOAT)
                        .output("Has", RigType.BOOL)
                        .output("HasNot", RigType.BOOL)
                        .output("Numbers", RigType.arrayOf(RigElementKey.TYPE))
                        .output("Flags", RigType.arrayOf(RigElementKey.TYPE)))
                .graph(g.build())
                .build());
        var v = rig.variables();
        assertEquals(2.5f, v.getFloat(v.index("Reach")));
        assertTrue(v.getBool(v.index("ReachFound")));
        assertEquals(9f, v.getFloat(v.index("Wrong")));
        assertFalse(v.getBool(v.index("WrongFound")));
        assertEquals(new Vector3f(0f, 1f, 0f), v.<Vector3f>get(v.index("Axis")));
        assertEquals(RigSpace.LOCAL.ordinal(), v.getInt(v.index("Space")));
        assertEquals(7f, v.getFloat(v.index("Nowhere")));
        assertTrue(v.getBool(v.index("Has")));
        assertFalse(v.getBool(v.index("HasNot")));
        assertEquals(List.of(HAND), list(v.get(v.index("Numbers"))));
        assertEquals(List.of(UPPER), list(v.get(v.index("Flags"))));

        // what a node stored, Java reads as what Java has for it
        RigHierarchy h = rig.hierarchy();
        assertEquals(2.5f, h.getMetadata(h.findBone("hand"), "reach", Float.class, 0f));
        assertEquals(Boolean.TRUE, h.getMetadata(h.findBone("upper"), "reach"));
        assertEquals(RigSpace.LOCAL, h.getMetadata(h.findBone("hand"), "space"));
        Object stored = h.getMetadata(h.findBone("hand"), "axis");
        assertEquals(new Vector3f(0f, 1f, 0f), stored);
        // and what the node read is its own: changing it changes nothing stored
        v.<Vector3f>get(v.index("Axis")).set(5f, 5f, 5f);
        assertEquals(new Vector3f(0f, 1f, 0f), h.getMetadata(h.findBone("hand"), "axis"));
    }

    @Test
    void whatJavaStoresANodeReadsAndTheSameValueIsNotStoredTwice() {
        RigGraphBuilder g = new RigGraphBuilder();
        var length =
                g.unit(RigMetadataUnits.GET, RigType.FLOAT).set("item", HAND).set("name", "length");
        var names = g.unit(RigMetadataUnits.GET, RigType.arrayOf(RigType.STRING))
                .set("item", HAND)
                .set("name", RigHierarchy.TAGS_METADATA);
        var store = g.unit(RigMetadataUnits.SET, RigType.VECTOR3)
                .set("item", HAND)
                .set("name", "aim")
                .in("value", g.getVariable("Aim").out("value"));
        var list = g.unit(RigMetadataUnits.SET, RigType.arrayOf(RigType.FLOAT))
                .set("item", HAND)
                .set("name", "steps")
                .in("value", g.arrayOf(RigType.FLOAT, 1f, 2f).out("array"));
        var nowhere = g.unit(RigMetadataUnits.SET, RigType.FLOAT)
                .set("item", MISSING)
                .set("name", "length")
                .set("value", 1f);
        var unnamed =
                g.unit(RigMetadataUnits.SET, RigType.FLOAT).set("item", HAND).set("value", 1f);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Length").in("value", length.out("value")))
                .then(g.setVariable("Tags")
                        .in(
                                "value",
                                g.unit(RigArrayUnits.NUM, RigType.STRING)
                                        .in("array", names.out("value"))
                                        .out("result")))
                .then(store)
                .then(g.setVariable("Stored").in("value", store.out("success")))
                .then(list)
                .then(nowhere)
                .then(g.setVariable("Nowhere").in("value", nowhere.out("success")))
                .then(unnamed)
                .then(g.setVariable("Unnamed").in("value", unnamed.out("success")));
        ControlRigDefinition definition = arm().variables(v -> v.input("Aim", RigType.VECTOR3, new Vector3f(1f, 0f, 0f))
                        .output("Length", RigType.FLOAT)
                        .output("Tags", RigType.INT)
                        .output("Stored", RigType.BOOL)
                        .output("Nowhere", RigType.BOOL)
                        .output("Unnamed", RigType.BOOL))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        // the first evaluation constructs the rig, which starts its elements afresh: what Java stores, it stores
        // after
        rig.evaluate();
        var v = rig.variables();
        assertEquals(0f, v.getFloat(v.index("Length")), "nothing stored yet");
        RigHierarchy h = rig.hierarchy();
        var hand = h.findBone("hand");
        h.setMetadata(hand, "length", 1.5f);
        h.setTag(hand, "limb");
        h.setTag(hand, "left");
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(1.5f, v.getFloat(v.index("Length")));
        assertEquals(2, v.getInt(v.index("Tags")), "the tags are a list stored like any other");
        assertTrue(v.getBool(v.index("Stored")));
        assertFalse(v.getBool(v.index("Nowhere")));
        assertFalse(v.getBool(v.index("Unnamed")));
        assertEquals(List.of(1f, 2f), h.getMetadata(hand, "steps"));

        // the same every frame is stored once
        Object aim = h.getMetadata(hand, "aim");
        Object steps = h.getMetadata(hand, "steps");
        assertEquals(new Vector3f(1f, 0f, 0f), aim);
        int version = h.metadataVersion();
        rig.evaluate();
        assertSame(aim, h.getMetadata(hand, "aim"));
        assertSame(steps, h.getMetadata(hand, "steps"));
        assertEquals(version, h.metadataVersion());
        // and another value is stored in its place, a copy: the variable going on changing does not change it
        Vector3f input = v.get(v.index("Aim"));
        input.set(0f, 0f, 1f);
        rig.evaluate();
        Object changed = h.getMetadata(hand, "aim");
        assertEquals(new Vector3f(0f, 0f, 1f), changed);
        assertNotSame(input, changed);
        input.set(3f, 3f, 3f);
        assertEquals(new Vector3f(0f, 0f, 1f), h.getMetadata(hand, "aim"));
    }

    @Test
    void aListStoredAgainAsAListOfSomethingElseIsFoundAsWhatItIsNow() {
        RigGraphBuilder g = new RigGraphBuilder();
        var numbers = g.unit(RigMetadataUnits.FIND_ITEMS, RigType.arrayOf(RigType.FLOAT))
                .set("name", "steps");
        var words = g.unit(RigMetadataUnits.FIND_ITEMS, RigType.arrayOf(RigType.STRING))
                .set("name", "steps");
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Numbers").in("value", numbers.out("items")))
                .then(g.setVariable("Words").in("value", words.out("items")));
        ControlRig rig = rig(arm().variables(v -> v.output("Numbers", RigType.arrayOf(RigElementKey.TYPE))
                        .output("Words", RigType.arrayOf(RigElementKey.TYPE)))
                .graph(g.build())
                .build());
        var v = rig.variables();
        RigHierarchy h = rig.hierarchy();
        var hand = h.findBone("hand");
        h.setMetadata(hand, "steps", List.of(1f));
        rig.evaluate();
        assertEquals(List.of(HAND), list(v.get(v.index("Numbers"))));
        assertEquals(List.of(), list(v.get(v.index("Words"))));
        // a list of one word is the same kind of Java object as a list of one number, and still another type
        h.setMetadata(hand, "steps", List.of("one"));
        rig.evaluate();
        assertEquals(List.of(), list(v.get(v.index("Numbers"))));
        assertEquals(List.of(HAND), list(v.get(v.index("Words"))));
    }

    @Test
    void whatIsStoredIsTakenAway() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            var hand = h.findBone("hand");
            h.setMetadata(hand, "length", 1.5f);
            h.setMetadata(hand, "side", "left");
            h.setTag(hand, "limb");
            CachedRigElement state = new CachedRigElement();
            assertTrue(RigMetadataUnits.remove(HAND, "length", state, context));
            assertFalse(RigMetadataUnits.remove(HAND, "length", state, context));
            assertFalse(RigMetadataUnits.remove(MISSING, "length", state, context));
            assertEquals(List.of("side", RigHierarchy.TAGS_METADATA), h.metadataNames(hand));
            assertTrue(RigMetadataUnits.removeAll(HAND, state, context));
            assertFalse(RigMetadataUnits.removeAll(HAND, state, context));
            assertFalse(RigMetadataUnits.removeAll(MISSING, state, context));
            assertEquals(List.of(), h.metadataNames(hand));
            assertFalse(h.hasTag(hand, "limb"));
        });
    }

    // ---------------------------------------------------------------------------------------------- tags

    @Test
    void elementsAreTaggedAndFoundByTheirTags() {
        ControlRig rig = solving(context -> {
            RigHierarchy h = context.hierarchy();
            CachedRigElement state = new CachedRigElement();
            RigMetadataUnits.Found one = new RigMetadataUnits.Found();
            RigMetadataUnits.Found several = new RigMetadataUnits.Found();
            RigArray items = new RigArray(RigElementKey.TYPE);
            RigMetadataUnits.findItemsWithTag("limb", items, one, context);
            assertEquals(List.of(), list(items));

            RigMetadataUnits.addTag(HAND, "limb", state, context);
            RigMetadataUnits.addTag(HAND, "limb", state, context);
            RigMetadataUnits.addTag(HAND, "", state, context);
            RigMetadataUnits.addTag(MISSING, "limb", state, context);
            RigMetadataUnits.addTags(UPPER, words("limb", "upper", ""), state, context);
            assertEquals(List.of("limb"), h.tags(h.findBone("hand")));
            assertEquals(List.of("limb", "upper"), h.tags(h.findBone("upper")));

            RigArray tags = new RigArray(RigType.STRING);
            RigMetadataUnits.getTags(UPPER, tags, state, context);
            assertEquals(2, tags.size());
            assertEquals("upper", tags.<String>get(1));
            RigMetadataUnits.getTags(ROOT, tags, state, context);
            assertEquals(0, tags.size());

            assertTrue(RigMetadataUnits.hasTag(HAND, "limb", state, context));
            assertFalse(RigMetadataUnits.hasTag(HAND, "upper", state, context));
            assertFalse(RigMetadataUnits.hasTag(MISSING, "limb", state, context));
            assertTrue(RigMetadataUnits.hasTags(UPPER, words("upper", "limb"), state, context));
            assertFalse(RigMetadataUnits.hasTags(HAND, words("upper", "limb"), state, context));

            // the same nodes asked again see the tags that have been put on since
            RigMetadataUnits.findItemsWithTag("limb", items, one, context);
            assertEquals(List.of(UPPER, HAND), list(items));
            RigMetadataUnits.findItemsWithTags(words("limb", "upper"), items, several, context);
            assertEquals(List.of(UPPER), list(items));
            RigMetadataUnits.findItemsWithTags(words("limb"), items, several, context);
            assertEquals(List.of(UPPER, HAND), list(items));

            RigArray all = new RigArray(RigElementKey.TYPE);
            all.add(HAND);
            all.add(ROOT);
            all.add(MISSING);
            all.add(UPPER);
            RigMetadataUnits.Found filter = new RigMetadataUnits.Found();
            RigMetadataUnits.filterItemsByTags(all, words("limb"), true, items, filter, context);
            assertEquals(List.of(HAND, UPPER), list(items));
            RigMetadataUnits.filterItemsByTags(all, words("limb", "upper"), true, items, filter, context);
            assertEquals(List.of(UPPER), list(items));
            // those with none of them: the root has no tags at all and stays
            RigMetadataUnits.filterItemsByTags(all, words("upper", "other"), false, items, filter, context);
            assertEquals(List.of(HAND, ROOT), list(items));

            assertTrue(RigMetadataUnits.removeTag(HAND, "limb", state, context));
            assertFalse(RigMetadataUnits.removeTag(HAND, "limb", state, context));
            RigMetadataUnits.findItemsWithTag("limb", items, one, context);
            assertEquals(List.of(UPPER), list(items));
            RigMetadataUnits.filterItemsByTags(all, words("upper", "other"), false, items, filter, context);
            assertEquals(List.of(HAND, ROOT), list(items));
            RigMetadataUnits.filterItemsByTags(all, words("limb"), true, items, filter, context);
            assertEquals(List.of(UPPER), list(items));
        });
        assertEquals(
                List.of("Filter Items by Tags: the rig has no " + MISSING),
                rig.context().messages().stream().map(RigContext.Message::text).toList());
    }
}
