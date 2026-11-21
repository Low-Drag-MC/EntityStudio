package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphAuthoring;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.gui.ui.utils.HistoryStack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * A rig as the editor holds it ({@link ControlRigDocument}): what it saves is the rig it was given, a rig saved and
 * opened is the same file again, and an edit that reaches into the graphs reaches every pin. Here rather than in a
 * unit test because the editor's graph classes need the game's registries.
 */
@GameTestHolder(EntityStudio.MODID)
public class ControlRigDocumentGameTest {

    private static ControlRigAsset walking() {
        WalkingRig.Config config = new WalkingRig.Config();
        config.pelvisBone = "body";
        config.legs.add(new WalkingRig.Leg("hip_0", "shin_0", "foot_0", 0));
        config.legs.add(new WalkingRig.Leg("hip_1", "shin_1", "foot_1", 1));
        return WalkingRig.graphAsset(config);
    }

    /**
     * A rig put together in Java and saved through the editor's document (what the spider example does) is still the
     * whole rig: every node, every wire, every typed value, and it compiles as clean as it did. And the file it then
     * is, opened, is that file: opening a rig is not an edit.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigSavedThroughTheEditorIsTheRigAndOpensUnchanged(GameTestHelper helper) {
        ControlRigAsset asset = walking();
        RigGraph graph = asset.graph();
        assertTrue(
                helper,
                "a graph of some size",
                graph.nodes().size() > 40 && graph.links().size() > 40);
        assertEq(
                helper,
                "the rig compiles clean to begin with",
                List.of(),
                asset.define().graphMessages());

        ControlRigDocument made = ControlRigDocument.fromPayload(ControlRigCodec.write(asset), true);
        assertEq(helper, "no animation under it to begin with", "", made.previewAnimation());
        made.setPreviewSubject(PreviewSubject.source("models/spider.es_source"));
        made.setPreviewAnimation("cache(spider/animation/idle.es_animation.nbt)");
        CompoundTag file = made.toPayload();
        RigGraph saved = ControlRigCodec.readAsset(file).graph();
        assertEq(
                helper,
                "as many nodes saved",
                graph.nodes().size(),
                saved.nodes().size());
        assertEq(
                helper,
                "as many wires saved",
                graph.links().size(),
                saved.links().size());
        assertEq(
                helper,
                "the saved rig compiles clean",
                List.of(),
                ControlRigCodec.readAsset(file).define().graphMessages());

        ControlRigDocument opened = ControlRigDocument.fromPayload(file, true);
        assertEq(helper, "opened, it has nothing to say", List.of(), opened.messages());
        assertEq(
                helper,
                "and names the model it is tried on",
                "models/spider.es_source",
                opened.previewSubject().sourceRef());
        assertEq(
                helper,
                "and the animation it plays under the rig there",
                "cache(spider/animation/idle.es_animation.nbt)",
                opened.previewAnimation());
        assertTrue(
                helper,
                "which is the editor's alone: the rig the game reads has nothing of it",
                ControlRigCodec.readAsset(file).define().graph() != null
                        && !ControlRigCodec.write(ControlRigCodec.readAsset(file))
                                .toString()
                                .contains("idle.es_animation"));
        assertTrue(helper, "and is the file it was opened from", file.equals(opened.toPayload()));
        // twice: a file that differs from itself on the second asking is unsaved for ever
        assertTrue(helper, "however often it is asked", file.equals(opened.toPayload()));
        helper.succeed();
    }

    /**
     * An element renamed is renamed on every pin that named it, in the main graph and in a function, so the rig goes
     * on doing what it did.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anElementRenamedIsRenamedOnEveryPin(GameTestHelper helper) {
        ControlRigAsset asset = new ControlRigAsset();
        asset.hierarchy().controller().addBone("spine", null, new Trs());
        asset.hierarchy().controller().addBone("head", asset.hierarchy().findBone("spine"), new Trs());

        RigGraphBuilder g = new RigGraphBuilder();
        var lift = g.function("lift", false);
        lift.entry
                .then(lift.body
                        .unit("hierarchy.set_transform")
                        .set("item", RigElementKey.bone("spine"))
                        .in(
                                "transform",
                                lift.body
                                        .unit("hierarchy.get_transform")
                                        .set("item", RigElementKey.bone("head"))
                                        .out("transform")))
                .then(lift.result);
        lift.end();
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("hierarchy.set_transform")
                        .set("item", RigElementKey.bone("head"))
                        .in(
                                "transform",
                                g.unit("hierarchy.get_transform")
                                        .set("item", RigElementKey.bone("spine"))
                                        .out("transform")))
                .then(g.call("lift"));
        asset.setGraph(g.build());

        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(asset), true);
        assertEq(helper, "the rig compiles clean", List.of(), document.messages());
        RigElementKey renamed =
                document.renameElement(document.asset().hierarchy().findBone("spine"), "chest");
        assertEq(helper, "the name it was given", RigElementKey.bone("chest"), renamed);
        document.compile();

        // every element a pin names, of the main graph and of the function: the two that named the bone renamed
        // name it by its new name, and the two that named the other bone are as they were
        RigGraph built = document.built().graph();
        List<String> named = new ArrayList<>();
        for (RigGraph.Node node : built.nodes()) {
            if (node.values().containsKey("item")) {
                named.add("main " + node.ref() + " " + node.values().get("item"));
            }
        }
        for (RigGraph.Node node : built.functions().get("lift").body().nodes()) {
            if (node.values().containsKey("item")) {
                named.add("lift " + node.ref() + " " + node.values().get("item"));
            }
        }
        Collections.sort(named);
        assertEq(
                helper,
                "what every pin names after the rename",
                List.of(
                        "lift hierarchy.get_transform Bone(head)",
                        "lift hierarchy.set_transform Bone(chest)",
                        "main hierarchy.get_transform Bone(chest)",
                        "main hierarchy.set_transform Bone(head)"),
                named);

        RigElementKey refused =
                document.renameElement(document.asset().hierarchy().findBone("chest"), "");
        assertEq(helper, "an empty name is refused", RigElementKey.bone("chest"), refused);
        helper.succeed();
    }

    /** A variable that starts out naming an element names it by its new name after a rename. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anElementRenamedIsRenamedWhereAVariableStartsAtIt(GameTestHelper helper) {
        ControlRigAsset asset = new ControlRigAsset();
        asset.hierarchy().controller().addBone("spine", null, new Trs());
        asset.hierarchy().controller().addBone("head", asset.hierarchy().findBone("spine"), new Trs());
        asset.variables()
                .add(new RigVariables.Variable("Lifted", RigElementKey.TYPE, true, false, RigElementKey.bone("spine")));
        asset.variables()
                .add(new RigVariables.Variable("Other", RigElementKey.TYPE, true, false, RigElementKey.bone("head")));
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(asset), true);
        document.renameElement(document.asset().hierarchy().findBone("spine"), "chest");
        assertEq(
                helper,
                "the variable that named it",
                RigElementKey.bone("chest"),
                document.variables().get(0).defaultValue());
        assertEq(
                helper,
                "the one that named another",
                RigElementKey.bone("head"),
                document.variables().get(1).defaultValue());
        // and saved, it is so in the file
        ControlRigAsset saved = ControlRigCodec.readAsset(document.toPayload());
        assertEq(
                helper,
                "saved",
                RigElementKey.bone("chest"),
                saved.variables().get(0).defaultValue());
        helper.succeed();
    }

    private static ControlRigAsset withFunctions() {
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
        var spare = g.function("spare", false);
        spare.entry.then(spare.result);
        spare.end();
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Out")
                        .in(
                                "value",
                                g.call("twice")
                                        .in("value", g.getVariable("In").out("value"))
                                        .out("result")))
                .then(g.setVariable("Typed")
                        .in("value", g.call("twice").set("value", 1.5f).out("result")));
        ControlRigAsset asset = new ControlRigAsset().setGraph(g.build());
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .input("In", RigType.FLOAT, 4f)
                        .output("Out", RigType.FLOAT)
                        .output("Typed", RigType.FLOAT)
                        .build()
                        .variables());
        return asset;
    }

    private static float out(ControlRigDocument document, String variable) {
        ControlRig rig = new ControlRig(document.definition());
        rig.evaluate();
        return rig.variables().getFloat(rig.variables().index(variable));
    }

    /**
     * A function's pin is found by its name, on every node that calls the function and inside its body. Renamed,
     * the wires on it and what is typed on it are on the pin of the new name, and the rig does what it did; a name
     * that would be two pins is refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFunctionsPinRenamedKeepsItsWiresAndWhatIsTypedOnIt(GameTestHelper helper) {
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(withFunctions()), true);
        assertEq(helper, "the rig compiles clean", List.of(), errors(document));
        assertEq(helper, "twice four", 8f, out(document, "Out"));
        assertEq(helper, "twice one and a half", 3f, out(document, "Typed"));
        ControlRigDocument.FunctionDocument twice = document.function("twice");

        assertTrue(helper, "what it takes, renamed", document.renameParameter(twice, true, 0, "amount"));
        assertEq(helper, "is called that", "amount", twice.inputs().get(0).name());
        assertEq(helper, "the rig compiles as clean", List.of(), errors(document));
        assertEq(helper, "the wire into it is still there", 8f, out(document, "Out"));
        assertEq(helper, "and what was typed on it", 3f, out(document, "Typed"));

        assertTrue(helper, "what it gives, renamed", document.renameParameter(twice, false, 0, "doubled"));
        assertEq(helper, "the rig compiles as clean still", List.of(), errors(document));
        assertEq(helper, "the wire out of it is still there", 8f, out(document, "Out"));
        assertEq(helper, "on both calls", 3f, out(document, "Typed"));

        // and it is so in the file
        ControlRigDocument opened = ControlRigDocument.fromPayload(document.toPayload(), true);
        assertEq(helper, "saved and opened", 8f, out(opened, "Out"));

        assertTrue(
                helper, "the name of its other pin is refused", !document.renameParameter(twice, true, 0, "doubled"));
        assertTrue(helper, "an execution pin's name is refused", !document.renameParameter(twice, true, 0, "then"));
        assertTrue(helper, "no name is refused", !document.renameParameter(twice, true, 0, "  "));
        assertEq(
                helper,
                "and refused, nothing changed",
                "amount",
                twice.inputs().get(0).name());
        helper.succeed();
    }

    private static List<ControlRigDocument.Message> errors(ControlRigDocument document) {
        return document.messages().stream()
                .filter(ControlRigDocument.Message::error)
                .toList();
    }

    /**
     * What is wrong inside a function is said of the node in the function's own graph, once however many nodes call
     * the function, and each node that calls it is marked too. A function nothing calls has not been looked at, and
     * that is said rather than nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsWrongInsideAFunctionIsShownInTheFunction(GameTestHelper helper) {
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(withFunctions()), true);
        ControlRigDocument.FunctionDocument spare = document.function("spare");
        List<ControlRigDocument.Message> said = document.messages();
        assertEq(helper, "one thing said of a rig with nothing wrong: the function nothing calls", 1, said.size());
        assertTrue(
                helper,
                "a warning, of the function's graph and no node of it",
                !said.get(0).error()
                        && said.get(0).graph() == spare.graph()
                        && said.get(0).node() == null);

        // A function with something wrong in it that two nodes call. Something an editor's graph can hold and the
        // compiler refuses: a value that depends on itself. (A wire to a pin its node has not got, the compiler's
        // other easy complaint, cannot be drawn at all.)
        ControlRigAsset wrong = withFunctions();
        RigGraphBuilder g = new RigGraphBuilder();
        var bad = g.function("bad", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var round = bad.body.unit("math.float.add").in("b", bad.entry.out("value"));
        round.in("a", round.out("result"));
        bad.result.in("result", round.out("result"));
        bad.end();
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.setVariable("Out")
                        .in(
                                "value",
                                g.call("bad")
                                        .in("value", g.getVariable("In").out("value"))
                                        .out("result")))
                .then(g.setVariable("Typed")
                        .in("value", g.call("bad").set("value", 1.5f).out("result")));
        wrong.setGraph(g.build());
        ControlRigDocument second = ControlRigDocument.fromPayload(ControlRigCodec.write(wrong), true);
        ControlRigDocument.FunctionDocument badFunction = second.function("bad");
        List<ControlRigDocument.Message> errors = errors(second);
        assertEq(helper, "said once, though two nodes call the function: " + errors, 1, errors.size());
        ControlRigDocument.Message error = errors.get(0);
        assertTrue(helper, "of the function's own graph", error.graph() == badFunction.graph());
        assertTrue(
                helper,
                "at a node of it",
                error.node() != null && badFunction.graph().graphModel.getModel(error.node()) != null);
        assertTrue(helper, "which is marked", second.messageOf(error.node()) != null);
        int marked = 0;
        for (var each : second.mainGraph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node && second.messageOf(node.getUid()) != null) {
                marked++;
            }
        }
        assertEq(helper, "and so is each of the two nodes that call it", 2, marked);
        helper.succeed();
    }

    /**
     * Undo of an edit of the rig's own puts back the rig's elements and the graphs that edit changed, and leaves a
     * graph it never touched as it is now: each graph's tab keeps its own undo, and what was done in a function's
     * graph since is not this edit's to take back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void undoOfAnEditOfTheRigLeavesGraphsItNeverTouchedAlone(GameTestHelper helper) {
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(withFunctions()), true);
        HistoryStack history = new HistoryStack();
        // as a graph's view starts its history: something to go back to
        history.pushHistory(Component.literal("initial"), EditAction.of(() -> {}, () -> {}), null, false);
        document.setHistory(history);
        ControlRigDocument.FunctionDocument twice = document.function("twice");
        int nodesBefore = twice.graph().graphModel.getNodeModels().size();

        document.edit(
                "add", null, () -> document.asset().hierarchy().controller().addBone("spine", null, new Trs()));
        assertTrue(helper, "the bone is the rig's", document.isAuthored(RigElementKey.bone("spine")));
        // then work in the function's graph, which the edit had nothing to do with
        RigGraphAuthoring.add(
                twice.graph(), RigNodeKinds.UNIT, "math.float.negate", List.of(), 0, new Vector2f(0f, 300f));
        int nodesAfter = twice.graph().graphModel.getNodeModels().size();
        assertEq(helper, "a node more in the function", nodesBefore + 1, nodesAfter);

        history.undo();
        assertTrue(helper, "Undo takes the bone back", !document.isAuthored(RigElementKey.bone("spine")));
        assertEq(
                helper,
                "and leaves the function's graph as it was left",
                nodesAfter,
                twice.graph().graphModel.getNodeModels().size());
        assertTrue(
                helper, "the function is the same object, for a tab open on it", document.function("twice") == twice);
        history.redo();
        assertTrue(helper, "Redo puts the bone back", document.isAuthored(RigElementKey.bone("spine")));
        assertEq(
                helper,
                "and still leaves the function's graph alone",
                nodesAfter,
                twice.graph().graphModel.getNodeModels().size());

        // an edit that does reach into a graph is undone there too: a variable renamed is renamed on its nodes
        document.edit(
                "rename",
                null,
                () -> document.setVariable(0, new RigVariables.Variable("Input", RigType.FLOAT, true, false, 4f)));
        assertEq(helper, "the rig compiles clean with the variable renamed", List.of(), errors(document));
        assertEq(helper, "and runs as it did", 8f, out(document, "Out"));
        history.undo();
        assertEq(helper, "the name is back", "In", document.variables().get(0).name());
        assertEq(helper, "and the node that reads it reads it again", List.of(), errors(document));
        assertEq(helper, "so the rig runs as it did", 8f, out(document, "Out"));
        helper.succeed();
    }

    /** The order of a rig's functions is the order they are listed in, and it is kept by a save and by an undo. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theOrderOfTheFunctionsIsKept(GameTestHelper helper) {
        ControlRigDocument document =
                ControlRigDocument.fromPayload(ControlRigCodec.write(new ControlRigAsset()), true);
        List<String> names = List.of("zeta", "alpha", "mid", "b", "Aa", "0", "last");
        for (String name : names) {
            document.addFunction(name, false);
        }
        // A function just made has its entry and its return with their pins, there and then: the two can be joined
        // without the rig being saved and opened first. (Joining them throws when either pin is not there.)
        ControlRigDocument.FunctionDocument made = document.function("zeta");
        NodeModel entry = null;
        NodeModel result = null;
        for (var each : made.graph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig) {
                if (rig.kind().equals(RigNodeKinds.FUNCTION_ENTRY)) {
                    entry = node;
                } else if (rig.kind().equals(RigNodeKinds.FUNCTION_RETURN)) {
                    result = node;
                }
            }
        }
        assertTrue(helper, "a new function has an entry and a return", entry != null && result != null);
        GraphAuthoring.wire(
                (CustomGraphModelImpl) made.graph().graphModel, entry, RigNodeKinds.THEN, result, RigNodeKinds.EXECUTE);
        document.compile();
        CompoundTag file = document.toPayload();
        ControlRigDocument opened = ControlRigDocument.fromPayload(file, true);
        List<String> read = new ArrayList<>();
        for (ControlRigDocument.FunctionDocument function : opened.functionDocuments()) {
            read.add(function.name());
        }
        assertEq(helper, "opened, they are in the order they were made in", names, read);
        assertEq(helper, "and the rig is the file it was opened from", "", difference("", file, opened.toPayload()));
        helper.succeed();
    }

    /** Where two tags first differ and how, or nothing for two that are the same: for a failure to say what. */
    private static String difference(String path, Tag a, Tag b) {
        if (a.equals(b)) {
            return "";
        }
        if (a instanceof CompoundTag first && b instanceof CompoundTag second) {
            for (String key : new TreeSet<>(first.getAllKeys())) {
                Tag other = second.get(key);
                if (other == null) {
                    return path + "/" + key + ": only in the first";
                }
                String inside = difference(path + "/" + key, first.get(key), other);
                if (!inside.isEmpty()) {
                    return inside;
                }
            }
            for (String key : new TreeSet<>(second.getAllKeys())) {
                if (!first.contains(key)) {
                    return path + "/" + key + ": only in the second";
                }
            }
        }
        if (a instanceof ListTag first && b instanceof ListTag second && first.size() == second.size()) {
            for (int i = 0; i < first.size(); i++) {
                String inside = difference(path + "[" + i + "]", first.get(i), second.get(i));
                if (!inside.isEmpty()) {
                    return inside;
                }
            }
        }
        String one = String.valueOf(a);
        String two = String.valueOf(b);
        return path + ": " + one.substring(0, Math.min(200, one.length())) + " <> "
                + two.substring(0, Math.min(200, two.length()));
    }
}
