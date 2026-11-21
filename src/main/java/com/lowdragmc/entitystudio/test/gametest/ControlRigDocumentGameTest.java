package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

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
        made.setPreviewSubject(PreviewSubject.source("models/spider.es_source"));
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
}
