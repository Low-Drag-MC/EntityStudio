package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigConnectorElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAnimationType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlTransformChannel;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementWeight;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigMultiParentElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A rig written to a tag and read back. Each part is checked against what was put in, not only against a second
 * writing: two writings agreeing says the reader and the writer agree, not that either kept what it was given.
 */
class ControlRigCodecTest {

    private static Trs trs(float x, float y, float z, float turnY, float scale) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        t.rotation.rotationY(turnY);
        t.scale.set(scale);
        return t;
    }

    private static void same(Trs expected, Trs actual, String what) {
        assertEquals(expected.translation, actual.translation, what + " translation");
        assertEquals(expected.rotation, actual.rotation, what + " rotation");
        assertEquals(expected.scale, actual.scale, what + " scale");
    }

    /** A hierarchy with one of everything a file has to hold. */
    private static RigHierarchy authored() {
        RigHierarchy h = new RigHierarchy();
        var c = h.controller();
        // listed before what it will hang under
        RigNullElement space = c.addNull("space", null, trs(0f, 5f, 0f, 0.3f, 1f), false);
        RigBoneElement root = c.addBone("root", null, trs(0f, 1f, 0f, 0f, 1f), false, RigBoneType.IMPORTED);
        RigBoneElement arm = c.addBone("arm", root, trs(1f, 0f, 0f, 0.7f, 1f));
        c.addBone("hand", arm, trs(0.5f, 0.25f, 0.125f, -0.2f, 2f));
        c.setParent(space, root, true);
        c.addSocket("grip", arm, trs(0f, 0.1f, 0f, 0f, 1f), false);

        RigControlSettings settings = new RigControlSettings(RigControlType.EULER_TRANSFORM);
        settings.displayName = "Arm";
        settings.shapeName = "Box";
        settings.shapeColor = 0xFF3366CC;
        settings.limitEnabled[1].set(true, false);
        // limits on two of its numbers; the one wound below has none
        settings.limitEnabled[3].set(true, true);
        settings.minimumValue.values[1] = -2f;
        settings.maximumValue.values[3] = 90f;
        settings.availableSpaces.add(new RigControlSettings.Space(RigElementKey.bone("hand"), "Hand"));
        settings.drivenControls.add(RigElementKey.control("other"));
        settings.filteredChannels.add(RigControlTransformChannel.TRANSLATION_X);
        settings.preferredRotationOrder = EulerRotationOrder.ZXY;
        settings.usePreferredRotationOrder = true;
        RigControlValue wound = new RigControlValue().setIdentity(RigControlType.EULER_TRANSFORM);
        wound.values[0] = 0.5f;
        // more than a whole turn, which a rotation alone would not remember
        wound.values[4] = 400f;
        RigControlElement control = c.addControl(
                "arm_ctrl", root, settings, wound, trs(0f, 0.5f, 0f, 0.4f, 1f), trs(0f, 0f, 0.3f, 0f, 1.5f));
        c.addParent(control, space, 0f, false);
        c.setParentLabel(control, 1, "Space");
        h.setParentWeight(control, 0, new RigElementWeight(0.25f, 0.5f, 1f), true, true);
        h.setParentWeight(control, 1, new RigElementWeight(0.75f, 0.5f, 0f), true, true);
        c.addAnimationChannel("open", control, new RigControlSettings(RigControlType.FLOAT));
        c.addControl("other", null, new RigControlSettings(RigControlType.BOOL), null, null, null);

        RigCurveElement blink = c.addCurve("blink", 0f);
        h.setCurveValue(blink, 0.75f);
        c.addCurve("unset", 0f);
        c.addConnector("spine", false, true, true, "where the spine goes");

        h.setMetadata(arm, "reach", 2.5f);
        h.setMetadata(arm, "axis", new Vector3f(0f, 1f, 0f));
        h.setMetadata(arm, "side", "left");
        h.setTag(arm, "limb");
        h.setTag(arm, "upper");
        h.resetPoseToInitial(RigElementType.ALL);
        return h;
    }

    @Test
    void aHierarchyReadBackIsTheHierarchyThatWasWritten() {
        RigHierarchy written = authored();
        ListTag tag = ControlRigCodec.writeHierarchy(written);
        RigHierarchy read = new RigHierarchy();
        ControlRigCodec.readHierarchy(tag, read);

        // the same elements in the same order, each under the same parents
        assertEquals(written.size(), read.size());
        Trs a = new Trs();
        Trs b = new Trs();
        for (int i = 0; i < written.size(); i++) {
            RigElement expected = written.get(i);
            RigElement actual = read.get(i);
            assertEquals(expected.key(), actual.key(), "element " + i);
            if (!(expected instanceof RigTransformElement place)) {
                continue;
            }
            RigTransformElement placed = (RigTransformElement) actual;
            assertEquals(place.parentCount(), placed.parentCount(), expected.key() + " parents");
            for (int p = 0; p < place.parentCount(); p++) {
                assertEquals(place.parent(p).key(), placed.parent(p).key(), expected.key() + " parent " + p);
            }
            // where it stands, from its parents and in the rig, as it starts and as it is
            for (RigTransformType type : RigTransformType.values()) {
                same(
                        written.getTransform(place, type, a),
                        read.getTransform(placed, type, b),
                        expected.key() + " " + type);
            }
        }
        // a bone remembers where it came from
        assertEquals(RigBoneType.IMPORTED, read.findBone("root").boneType());
        assertEquals(RigBoneType.USER, read.findBone("arm").boneType());
        near(1.5f, 1.25f, 0.125f, read, "hand");

        // a control: what kind it is, where it rests, how it is drawn, what it starts at
        RigControlElement control = read.findControl("arm_ctrl");
        RigControlElement original = written.findControl("arm_ctrl");
        assertTrue(control.settings().sameAs(original.settings()), "the settings");
        assertEquals("Box", control.settings().shapeName);
        assertEquals(0xFF3366CC, control.settings().shapeColor);
        assertTrue(control.settings().limitEnabled[1].minimum);
        assertFalse(control.settings().limitEnabled[1].maximum);
        assertTrue(control.settings().limitEnabled[3].maximum);
        assertEquals(90f, control.settings().maximumValue.values[3]);
        assertEquals(
                List.of(new RigControlSettings.Space(RigElementKey.bone("hand"), "Hand")),
                control.settings().availableSpaces);
        assertEquals(List.of(RigElementKey.control("other")), control.settings().drivenControls);
        assertEquals(EulerRotationOrder.ZXY, control.settings().rotationOrder());
        same(
                written.getControlOffsetTransform(original, RigTransformType.INITIAL_LOCAL, a),
                read.getControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, b),
                "the offset");
        assertEquals(0.5f, b.translation.y);
        same(
                written.getControlShapeTransform(original, RigTransformType.INITIAL_LOCAL, a),
                read.getControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, b),
                "the shape");
        assertEquals(1.5f, b.scale.x);
        RigControlValue value = read.getControlValue(control, RigControlValueType.INITIAL, new RigControlValue());
        assertEquals(0.5f, value.values[0]);
        assertEquals(400f, value.values[4], "wound past a whole turn, and still so");
        // how much each parent counts, as it starts and now, and what the second is called
        RigMultiParentElement multi = control;
        assertTrue(multi.constraint(0).weight(true).nearlyEquals(new RigElementWeight(0.25f, 0.5f, 1f)));
        assertTrue(multi.constraint(1).weight(true).nearlyEquals(new RigElementWeight(0.75f, 0.5f, 0f)));
        assertTrue(multi.constraint(1).weight(false).nearlyEquals(new RigElementWeight(0.75f, 0.5f, 0f)));
        assertEquals("Space", multi.constraint(1).displayLabel());
        // a channel is a channel under its control, and a control of another kind is that kind
        RigControlElement channel = read.findControl("open");
        assertTrue(channel.isAnimationChannel());
        assertEquals(RigControlAnimationType.ANIMATION_CHANNEL, channel.settings().animationType);
        assertSame(control, channel.parent(0));
        assertEquals(RigControlType.BOOL, read.findControl("other").settings().controlType);

        // curves, with a value and without
        assertTrue(read.isCurveValueSet(read.findCurve("blink")));
        assertEquals(0.75f, read.getCurveValue(read.findCurve("blink")));
        assertFalse(read.isCurveValueSet(read.findCurve("unset")));
        RigConnectorElement connector =
                (RigConnectorElement) read.find(new RigElementKey(RigElementType.CONNECTOR, "spine"));
        assertEquals("where the spine goes", connector.description());
        assertFalse(connector.isPrimary());
        assertTrue(connector.isOptional());
        assertTrue(connector.isArray());

        // what is stored on an element by name, each as what it was
        RigBoneElement arm = read.findBone("arm");
        assertEquals(2.5f, read.getMetadata(arm, "reach"));
        assertEquals(new Vector3f(0f, 1f, 0f), read.getMetadata(arm, "axis"));
        assertEquals("left", read.getMetadata(arm, "side"));
        assertEquals(List.of("limb", "upper"), read.tags(arm));
        assertEquals(List.of(), read.metadataNames(read.findBone("root")));

        // and written again it is what was written
        assertEquals(tag, ControlRigCodec.writeHierarchy(read));
    }

    private static void near(float x, float y, float z, RigHierarchy h, String bone) {
        // by hand: the root one up; the arm one along x from it, turned 0.7 about y; the hand from the arm
        Trs root = trs(0f, 1f, 0f, 0f, 1f);
        Trs arm = trs(1f, 0f, 0f, 0.7f, 1f);
        Trs hand = trs(x - 1f, y - 1f, z, 0f, 1f);
        Vector3f expected = arm.rotation
                .transform(new Vector3f(hand.translation))
                .add(arm.translation)
                .add(root.translation);
        Vector3f actual = h.getInitialGlobalTransform(h.findBone(bone), new Trs()).translation;
        assertTrue(actual.distance(expected) < 1e-5f, bone + " at " + actual + ", expected " + expected);
    }

    @Test
    void whatAFileNoLongerMeansIsLeftOutAndTheRestIsRead() {
        RigHierarchy written = new RigHierarchy();
        var c = written.controller();
        var root = c.addBone("root", null, null);
        c.addBone("kept", root, trs(1f, 0f, 0f, 0f, 1f));
        ListTag tag = ControlRigCodec.writeHierarchy(written);
        // a type of element that is no longer one, an element with no name, and a parent that is gone
        CompoundTag strange = new CompoundTag();
        strange.putString("type", "TENTACLE");
        strange.putString("name", "t");
        tag.add(strange);
        CompoundTag nameless = new CompoundTag();
        nameless.putString("type", "BONE");
        tag.add(nameless);
        CompoundTag orphan = tag.getCompound(1).copy();
        orphan.putString("name", "orphan");
        orphan.getList("parents", 10).getCompound(0).putString("name", "no such bone");
        tag.add(orphan);
        // the same element twice: the first stands
        tag.add(tag.getCompound(1).copy());

        RigHierarchy read = new RigHierarchy();
        ControlRigCodec.readHierarchy(tag, read);
        assertEquals(
                List.of(RigElementKey.bone("root"), RigElementKey.bone("kept"), RigElementKey.bone("orphan")),
                List.of(read.get(0).key(), read.get(1).key(), read.get(2).key()));
        assertEquals(3, read.size());
        assertEquals(0, read.findBone("orphan").parentCount());
        assertSame(read.findBone("root"), read.findBone("kept").parent(0));
        // an empty file is an empty rig
        assertEquals(0, ControlRigCodec.readAsset(null).hierarchy().size());
        assertEquals(0, ControlRigCodec.readAsset(new CompoundTag()).hierarchy().size());
    }

    @Test
    void variablesAreReadBackWithTheirTypesAndWhatTheyStartAt() {
        RigArray numbers = new RigArray(RigType.FLOAT);
        numbers.addFloat(1.5f);
        numbers.addFloat(-2f);
        RigArray keys = new RigArray(RigElementKey.TYPE);
        keys.add(RigElementKey.bone("arm"));
        List<RigVariables.Variable> written = new RigVariables.Builder()
                .input("Reach", RigType.FLOAT, 0.1f)
                .input("Count", RigType.INT, 3)
                .input("On", RigType.BOOL, true)
                .input("Aim", RigType.VECTOR3, new Vector3f(1f, 2f, 3f))
                .input("Space", RigType.enumOf(RigSpace.class), RigSpace.LOCAL)
                .input("Name", RigType.STRING, "left arm")
                .input("Item", RigElementKey.TYPE, RigElementKey.control("hand_ctrl"))
                .output("Result", RigType.FLOAT)
                .local("Numbers", RigType.arrayOf(RigType.FLOAT), numbers)
                .local("Items", RigType.arrayOf(RigElementKey.TYPE), keys)
                .local("Nothing", RigType.arrayOf(RigType.VECTOR3), null)
                .build()
                .variables();
        ListTag tag = ControlRigCodec.writeVariables(written);
        List<RigVariables.Variable> read = ControlRigCodec.readVariables(tag);
        assertEquals(written.size(), read.size());
        for (int i = 0; i < written.size(); i++) {
            RigVariables.Variable expected = written.get(i);
            RigVariables.Variable actual = read.get(i);
            assertEquals(expected.name(), actual.name());
            assertSame(expected.type(), actual.type(), expected.name());
            assertEquals(expected.isPublic(), actual.isPublic(), expected.name());
            assertEquals(expected.readOnly(), actual.readOnly(), expected.name());
            if (expected.defaultValue() == null) {
                assertNull(actual.defaultValue(), expected.name());
            } else {
                assertTrue(
                        same(expected.type(), expected.defaultValue(), actual.defaultValue()),
                        expected.name() + ": " + actual.defaultValue());
            }
        }
        assertEquals(0.1f, read.get(0).defaultValue());
        assertEquals(RigSpace.LOCAL, read.get(4).defaultValue());
        assertEquals(RigElementKey.control("hand_ctrl"), read.get(6).defaultValue());
        // a rig made with them starts them there
        ControlRigAsset asset = new ControlRigAsset();
        asset.variables().addAll(read);
        ControlRig rig = new ControlRig(asset.define());
        var values = rig.variables();
        assertEquals(3, values.getInt(values.index("Count")));
        assertTrue(values.getBool(values.index("On")));
        assertEquals(new Vector3f(1f, 2f, 3f), values.<Vector3f>get(values.index("Aim")));
        assertEquals(2, values.<RigArray>get(values.index("Numbers")).size());
        assertEquals(-2f, values.<RigArray>get(values.index("Numbers")).getFloat(1));

        // a variable of a type that is no longer one is left out, and one whose text is no longer a value starts
        // at its type's own
        tag.getCompound(0).putString("type", "no such type");
        tag.getCompound(1).putString("default", "three");
        read = ControlRigCodec.readVariables(tag);
        assertEquals(written.size() - 1, read.size());
        assertEquals("Count", read.get(0).name());
        assertNull(read.get(0).defaultValue());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean same(RigType type, Object a, Object b) {
        return type.same(a, b);
    }

    @Test
    void aGraphIsReadBackNodeForNodeAndWireForWire() {
        RigGraphBuilder g = new RigGraphBuilder();
        var twice = g.function("twice", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        twice.result.in(
                "result",
                twice.body
                        .unit("math.float.multiply")
                        .in("a", twice.entry.out("value"))
                        .set("b", 2f)
                        .out("result"));
        twice.end();
        var loop = g.forLoop().set("count", 3);
        var pick = g.select(RigType.VECTOR3, 3).set("index", 1);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Out")
                        .in("value", g.call("twice").set("value", 1.5f).out("result")))
                .then(loop);
        loop.on(
                "body",
                g.setVariable("Aim")
                        .in(
                                "value",
                                pick.in("0", g.getVariable("Aim").out("value")).out("result")));
        RigGraph written = g.build();
        CompoundTag tag = ControlRigCodec.writeGraph(written);
        RigGraph read = ControlRigCodec.readGraph(tag);
        assertEquals(written.nodes(), read.nodes());
        assertEquals(written.links(), read.links());
        assertEquals(written.functions().keySet(), read.functions().keySet());
        RigGraph.Function function = read.functions().get("twice");
        RigGraph.Function original = written.functions().get("twice");
        assertEquals(original.inputs(), function.inputs());
        assertEquals(original.outputs(), function.outputs());
        assertTrue(function.pure());
        assertEquals(original.body().nodes(), function.body().nodes());
        assertEquals(original.body().links(), function.body().links());
        // what it has that an empty graph has not: type arguments, a count, typed values
        RigGraph.Node select = read.nodes().stream()
                .filter(node -> node.kind().equals("select"))
                .findFirst()
                .orElseThrow();
        assertEquals(List.of(RigType.VECTOR3.id()), select.types());
        assertEquals(3, select.count());
        assertEquals("1", select.values().get("index"));
        assertEquals(tag, ControlRigCodec.writeGraph(read));

        // and it is a rig that runs: the function called, the loop gone round
        ControlRigAsset asset = new ControlRigAsset().setGraph(read);
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .output("Out", RigType.FLOAT)
                        .input("Aim", RigType.VECTOR3, new Vector3f(1f, 2f, 3f))
                        .build()
                        .variables());
        ControlRigDefinition definition = ControlRigCodec.read(ControlRigCodec.write(asset));
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(3f, rig.variables().getFloat(rig.variables().index("Out")));
    }

    /**
     * The order an author made a rig's functions in is the order they are listed in, and part of the rig: read back
     * in another order, a rig that was only opened is another file than the one it was opened from.
     */
    @Test
    void functionsAreReadBackInTheOrderTheyWereWrittenIn() {
        List<String> names = List.of("zeta", "alpha", "mid", "b", "Aa", "BB", "0", "last");
        RigGraphBuilder g = new RigGraphBuilder();
        for (String name : names) {
            var function = g.function(name, false);
            function.entry.then(function.result);
            function.end();
        }
        RigGraph written = g.build();
        assertEquals(names, List.copyOf(written.functions().keySet()), "a graph keeps the order it was built in");
        CompoundTag tag = ControlRigCodec.writeGraph(written);
        RigGraph read = ControlRigCodec.readGraph(tag);
        assertEquals(names, List.copyOf(read.functions().keySet()));
        assertEquals(tag, ControlRigCodec.writeGraph(read));
    }

    /**
     * A rig with other elements and the same graph is made without compiling the graph again: an editor says so
     * for every frame of a handle being dragged.
     */
    @Test
    void aDefinitionWithOtherElementsSharesWhatItsGraphCompiledTo() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Out")
                        .in(
                                "value",
                                g.unit("math.float.add")
                                        .set("a", 1f)
                                        .set("b", 2f)
                                        .out("result")));
        ControlRigAsset asset = new ControlRigAsset().setGraph(g.build());
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .output("Out", RigType.FLOAT)
                        .build()
                        .variables());
        asset.hierarchy().controller().addBone("spine", null, new Trs());
        ControlRigDefinition first = asset.define();
        assertEquals(List.of(), first.graphMessages());

        Trs moved = new Trs();
        moved.translation.set(0f, 1.5f, 0f);
        asset.hierarchy().controller().addBone("head", asset.hierarchy().findBone("spine"), moved);
        ControlRigDefinition second = first.withHierarchy(asset.hierarchy());

        assertSame(first.program(), second.program(), "nothing was compiled again");
        assertNotSame(first.hierarchy(), second.hierarchy());
        assertNull(first.hierarchy().findBone("head"), "the first is the rig it was");
        assertNotNull(second.hierarchy().findBone("head"));
        // its own copy: what the editor does to its elements afterwards is not the rig's
        asset.hierarchy().controller().addBone("hat", asset.hierarchy().findBone("head"), new Trs());
        assertNull(second.hierarchy().findBone("hat"));

        ControlRig rig = new ControlRig(second);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(3f, rig.variables().getFloat(rig.variables().index("Out")));
        assertEquals(
                1.5f,
                rig.hierarchy().getGlobalTransform(rig.hierarchy().findBone("head"), new Trs()).translation.y,
                1e-6f);
    }

    @Test
    void aRigKeepsItsSettingsAndAnEditorsOwnKeysAreLeftAlone() {
        ControlRigAsset asset = new ControlRigAsset().setImportBonesOnBind(true).setProceduralElementLimit(64);
        CompoundTag file = new CompoundTag();
        CompoundTag editor = new CompoundTag();
        editor.putString("layout", "the editor's own");
        file.put("editor", editor);
        ControlRigCodec.write(asset, file);
        assertEquals("the editor's own", file.getCompound("editor").getString("layout"));
        ControlRigAsset read = ControlRigCodec.readAsset(file);
        assertTrue(read.importBonesOnBind());
        assertEquals(64, read.proceduralElementLimit());
        ControlRigDefinition definition = read.define();
        assertTrue(definition.importBonesOnBind());
        assertEquals(64, definition.proceduralElementLimit());
        // a rig with nothing said about it is a rig that starts from its own bones
        assertFalse(ControlRigCodec.readAsset(new CompoundTag()).importBonesOnBind());
        assertEquals(2000, ControlRigCodec.readAsset(new CompoundTag()).proceduralElementLimit());
    }
}
