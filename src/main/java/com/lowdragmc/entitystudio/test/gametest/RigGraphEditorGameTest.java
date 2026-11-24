package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkLimitType;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigArrayItems;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigEditorGraph;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphAuthoring;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphHost;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.example.FullBodyIkArmExample;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * A rig graph in the editor's form: drawn from a graph the game runs, saved, loaded and made into a graph the game
 * runs again, it has to be the graph it started as. Here rather than in a unit test because the editor's graph
 * classes need the game's registries.
 */
@GameTestHolder(EntityStudio.MODID)
public class RigGraphEditorGameTest {

    private static RigGraphHost host(List<RigVariables.Variable> variables, RigGraph graph) {
        return RigGraphHost.of(variables, List.copyOf(graph.functions().values()));
    }

    /** Through the editor and back: every function's body, then the graph itself. */
    private static RigGraph throughTheEditor(RigGraph graph, RigGraphHost host, boolean saved) {
        Map<String, RigGraph.Function> functions = new LinkedHashMap<>();
        for (RigGraph.Function function : graph.functions().values()) {
            RigGraph body = RigGraphFrontend.translate(
                            reopened(RigGraphAuthoring.draw(function.body(), host, function.name()), host, saved),
                            Map.of())
                    .graph();
            functions.put(
                    function.name(),
                    new RigGraph.Function(
                            function.name(), function.inputs(), function.outputs(), function.pure(), body));
        }
        return RigGraphFrontend.translate(reopened(RigGraphAuthoring.draw(graph, host, ""), host, saved), functions)
                .graph();
    }

    /** The graph as it is, or written to a tag and read into a new one, as a save and a load do. */
    private static RigEditorGraph reopened(RigEditorGraph graph, RigGraphHost host, boolean saved) {
        if (!saved) {
            return graph;
        }
        CompoundTag tag = graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
        RigEditorGraph loaded = new RigEditorGraph().attach(host, graph.function());
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), tag);
        return loaded;
    }

    /**
     * A graph as something two can be compared by: its nodes in their order with what each is, the values typed on
     * their pins that are not what the pin starts at anyway, and its links between the nodes by their places.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<String> described(RigGraph graph, RigGraphHost host, String function) {
        RigNodeShape.Context context =
                new RigEditorGraph().attach(host, function).shapeContext();
        Map<Integer, Integer> place = new HashMap<>();
        List<String> lines = new ArrayList<>();
        for (RigGraph.Node node : graph.nodes()) {
            int at = place.size();
            place.put(node.id(), at);
            TreeSet<String> values = new TreeSet<>();
            for (RigNodeShape.Pin pin : RigNodeShape.of(node, context)) {
                String typed = pin.input() && !pin.isExecution() ? node.values().get(pin.name()) : null;
                if (typed == null || !pin.type().hasText()) {
                    continue;
                }
                RigType type = pin.type();
                Object value = type.parse(typed);
                Object start = pin.defaultValue() != null ? pin.defaultValue() : type.defaultValue();
                if (!type.same(value, start)) {
                    values.add(pin.name() + "=" + type.format(value));
                }
            }
            lines.add(
                    at + " " + node.kind() + " " + node.ref() + " " + node.types() + " " + node.count() + " " + values);
        }
        TreeSet<String> links = new TreeSet<>();
        for (RigGraph.Link link : graph.links()) {
            links.add(place.get(link.fromNode()) + "." + link.fromPin() + " -> " + place.get(link.toNode()) + "."
                    + link.toPin());
        }
        lines.addAll(links);
        for (String name : new TreeSet<>(graph.functions().keySet())) {
            RigGraph.Function declared = graph.functions().get(name);
            lines.add("function " + name + " " + declared.inputs() + " " + declared.outputs() + " " + declared.pure());
            for (String line : described(declared.body(), host, name)) {
                lines.add("  " + line);
            }
        }
        return lines;
    }

    private static void sameGraph(
            GameTestHelper helper, String what, RigGraph expected, RigGraph actual, RigGraphHost host) {
        List<String> a = described(expected, host, "");
        List<String> b = described(actual, host, "");
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            assertEq(helper, what + ", line " + i, a.get(i), b.get(i));
        }
        assertEq(helper, what + ": as many lines", a.size(), b.size());
    }

    /** The walking rig's graph: a real one, of a hundred or so nodes with loops and typed values. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWalkingGraphGoesThroughTheEditorAndComesBackItself(GameTestHelper helper) {
        WalkingRig.Config config = new WalkingRig.Config();
        config.pelvisBone = "body";
        config.legs.add(new WalkingRig.Leg("hip_0", "shin_0", "foot_0", 0));
        config.legs.add(new WalkingRig.Leg("hip_1", "shin_1", "foot_1", 1));
        ControlRigAsset asset = WalkingRig.graphAsset(config);
        RigGraph graph = asset.graph();
        RigGraphHost host = host(asset.variables(), graph);
        assertTrue(helper, "a graph of some size", graph.nodes().size() > 40);

        RigGraph drawn = throughTheEditor(graph, host, false);
        sameGraph(helper, "drawn and read back", graph, drawn, host);
        RigGraph saved = throughTheEditor(graph, host, true);
        sameGraph(helper, "drawn, saved, loaded and read back", graph, saved, host);

        // and it is still a rig that compiles
        ControlRigAsset back = asset.copy().setGraph(saved);
        assertEq(helper, "compiles clean", List.of(), back.define().graphMessages());
        helper.succeed();
    }

    /**
     * And the sorts of node the walk does not use: a function and its call, a value chosen among several, an array
     * made of values, a switch by an enum, a pin typed and never wired, a pin changed in place.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everySortOfNodeGoesThroughTheEditorAndComesBackItself(GameTestHelper helper) {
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
        var step = g.function("step", false).input("by", RigType.VECTOR3);
        step.entry
                .then(step.body.setVariable("Aim").in("value", step.entry.out("by")))
                .then(step.result);
        step.end();

        var pick = g.select(RigType.VECTOR3, 3)
                .set("index", 2)
                .set("1", new Vector3f(0f, 1f, 0f))
                .in("0", g.getVariable("Aim").out("value"));
        var numbers = g.arrayOf(RigType.FLOAT, 1f, 2.5f);
        var appended = g.unit("array.add", RigType.FLOAT)
                .in("array", numbers.out("array"))
                .in("element", g.call("twice").set("value", 1.5f).out("result"));
        var bySpace = g.switchOn(RigType.enumOf(RigSpace.class)).set("index", RigSpace.LOCAL);
        var average = g.unit("sim.average_over_time_float")
                .set("bufferSize", 8)
                .in("value", g.getVariable("Out").out("value"));
        var loop = g.forLoop().set("count", 3);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.call("step").in("by", pick.out("result")))
                .then(appended)
                .then(g.setVariable("Out").in("value", average.out("result")))
                .then(bySpace);
        bySpace.on(RigSpace.LOCAL.name(), loop);
        bySpace.on(RigNodeKinds.DEFAULT, g.invoke("Other"));
        loop.on(RigNodeKinds.BODY, g.unit("hierarchy.set_transform").set("item", RigElementKey.bone("spine")));
        g.event("Other").then(g.setVariable("Out").set("value", 4f));
        RigGraph graph = g.build();

        ControlRigAsset asset = new ControlRigAsset().setImportBonesOnBind(true).setGraph(graph);
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .input("Aim", RigType.VECTOR3, null)
                        .output("Out", RigType.FLOAT)
                        .build()
                        .variables());
        assertEq(
                helper,
                "the graph itself compiles clean",
                List.of(),
                asset.define().graphMessages());
        RigGraphHost host = host(asset.variables(), graph);

        RigGraph saved = throughTheEditor(graph, host, true);
        sameGraph(helper, "drawn, saved, loaded and read back", graph, saved, host);
        assertEq(
                helper,
                "compiles clean",
                List.of(),
                asset.copy().setGraph(saved).define().graphMessages());

        // what the editor drew: a pin typed and never wired is an option with no connector, and a pin changed in
        // place has its way out under another id than its way in
        RigEditorGraph drawn = RigGraphAuthoring.draw(graph, host, "");
        NodeModel buffered = null;
        NodeModel add = null;
        for (var each : drawn.graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rigNode) {
                if (rigNode.ref().equals("sim.average_over_time_float")) {
                    buffered = node;
                } else if (rigNode.ref().equals("array.add")) {
                    add = node;
                }
            }
        }
        assertTrue(helper, "both nodes drawn", buffered != null && add != null);
        boolean wired = false;
        for (var port : buffered.getInputsByDisplayOrder()) {
            wired |= port.getPortId().equals("bufferSize");
        }
        assertTrue(helper, "the buffer's size is no pin to wire", !wired);
        assertTrue(
                helper,
                "an array comes out of where it went in under its own id",
                GraphAuthoring.port(add, "array" + RigGraphNode.OUT_SUFFIX, false) != null
                        && GraphAuthoring.port(add, "array", true) != null);
        // A pin says how its value is saved only for a class the editor's serializer does not know. A graph is read
        // in two passes and the first knows nothing a pin says: a vector saved a pin's own way was an error in the
        // log from that pass on every load, with the value still arriving by the second, which is why nothing above
        // saw it. The classes of ours that are typed on pins are ones the serializer has been taught (ESAccessors).
        assertTrue(helper, "a vector is saved the editor's way", RigTypeHandles.codec(RigType.VECTOR3) == null);
        assertTrue(helper, "and a number", RigTypeHandles.codec(RigType.FLOAT) == null);
        for (RigType<?> ours : List.of(RigType.TRANSFORM, RigType.COLOR, RigElementKey.TYPE)) {
            assertTrue(
                    helper,
                    "the serializer knows a " + ours,
                    AccessorRegistries.findByTypeOrNull(ours.valueClass()) != null
                            && RigTypeHandles.codec(ours) == null);
        }
        helper.succeed();
    }

    /**
     * A node whose pins take an array of values with parts, typed: the Full Body IK arm's graph, through the editor and
     * back; and an element added to the node's bone settings the way the Details pane adds one (the whole array
     * written back), saved, loaded and read back with every number it was given.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void typedArraysOfValuesWithPartsGoThroughTheEditorAndComeBackThemselves(GameTestHelper helper) {
        ControlRigAsset asset = FullBodyIkArmExample.rigAsset();
        RigGraph graph = asset.graph();
        RigGraphHost host = host(asset.variables(), graph);
        sameGraph(helper, "drawn, saved, loaded and read back", graph, throughTheEditor(graph, host, true), host);

        RigEditorGraph drawn = RigGraphAuthoring.draw(graph, host, "");
        NodeModel solve = null;
        for (var each : drawn.graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rigNode
                    && rigNode.ref().equals("ik.full_body")) {
                solve = node;
                assertTrue(
                        helper,
                        "its bone settings and its settings have rows in the Details pane",
                        rigNode.typedPinNames().containsAll(List.of("boneSettings", "settings")));
                assertTrue(
                        helper,
                        "its goals are wired, and have none",
                        !rigNode.typedPinNames().contains("effectors"));
            }
        }
        assertTrue(helper, "the Full Body IK node is drawn", solve != null);
        PortModel pin = GraphAuthoring.port(solve, "boneSettings", true);
        RigArrayItems items = new RigArrayItems(FullBodyIkBoneSetting.TYPE);
        List<Object> listed = new ArrayList<>(items.items(pin.getValue()));
        assertEq(helper, "the elbow's setting is listed", 1, listed.size());
        FullBodyIkBoneSetting shoulder = (FullBodyIkBoneSetting) items.newElement();
        shoulder.bone(RigElementKey.bone(FullBodyIkArmExample.UPPER))
                .rotationStiffness(0.25f)
                .limit(RigAxis.X, -95.5f, 120f)
                .lock(RigAxis.Z)
                .preferredAngles(10f, -5f, 2.5f);
        listed.add(shoulder);
        pin.setValue(items.write(listed));
        pin.notifyValueChanged();

        RigEditorGraph loaded = reopened(drawn, host, true);
        RigGraph back = RigGraphFrontend.translate(loaded, Map.of()).graph();
        RigArray expected = FullBodyIkArmExample.boneSettings();
        expected.add(shoulder);
        boolean found = false;
        for (RigGraph.Node node : back.nodes()) {
            if (node.ref().equals("ik.full_body")) {
                found = true;
                RigArray read = RigType.arrayOf(FullBodyIkBoneSetting.TYPE)
                        .parse(node.values().get("boneSettings"));
                assertEq(helper, "two settings", 2, read.size());
                assertTrue(helper, "every number as it was given: " + read, read.sameAs(expected));
            }
        }
        assertTrue(helper, "read back", found);
        assertEq(
                helper,
                "and it is still a rig that compiles",
                List.of(),
                asset.copy().setGraph(back).define().graphMessages());
        helper.succeed();
    }

    /**
     * A pin that keeps its name and changes its type (a Switch by a number made one by an enum, an If over one type made
     * one over another) asks for the Details pane's rows again: they are made for a type, and a row made for a number
     * would write a number into an enum's pin.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPinThatChangesTypeKeepingItsNameAsksForItsRowsAgain(GameTestHelper helper) {
        RigGraphBuilder g = new RigGraphBuilder();
        g.switchOn(2);
        g.switchOn(RigType.enumOf(FullBodyIkLimitType.class));
        g.ifElse(RigType.FLOAT);
        g.ifElse(RigType.INT);
        RigEditorGraph drawn = RigGraphAuthoring.draw(g.build(), RigGraphHost.of(List.of(), List.of()), "");
        Map<String, List<RigGraphNode>> byKind = new HashMap<>();
        for (var each : drawn.graphModel.getNodeModels()) {
            if (each instanceof ICustomNodeModel custom && custom.getNode() instanceof RigGraphNode rigNode) {
                byKind.computeIfAbsent(rigNode.kind(), kind -> new ArrayList<>())
                        .add(rigNode);
            }
        }
        for (String kind : List.of(RigNodeKinds.SWITCH, RigNodeKinds.IF)) {
            List<RigGraphNode> two = byKind.getOrDefault(kind, List.of());
            assertEq(helper, kind + ": both drawn", 2, two.size());
            assertTrue(
                    helper,
                    kind + ": a pin is typed on them",
                    !two.get(0).typedPinNames().isEmpty());
            assertEq(
                    helper,
                    kind + ": the same names typed on both",
                    two.get(0).typedPinNames(),
                    two.get(1).typedPinNames());
            assertTrue(
                    helper,
                    "⭐ " + kind + ": and what the Details pane's rows are made from is not the same: "
                            + two.get(0).detailsKey() + " / " + two.get(1).detailsKey(),
                    !two.get(0).detailsKey().equals(two.get(1).detailsKey()));
        }
        helper.succeed();
    }
}
