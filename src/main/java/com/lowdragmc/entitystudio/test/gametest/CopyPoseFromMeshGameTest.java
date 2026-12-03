package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.findCustom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setOption;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CopyPoseFromMeshNode;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CopyPoseFromMeshEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * Copy Pose From Mesh (doc 76 §10.5) through the editor's node, the front-end and the component's game-thread feed. The
 * body plays clip {@code a}, which holds the spine at x = 1; the copying blueprint has nothing of its own, so a spine at
 * 1 is the copy.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CopyPoseFromMeshGameTest {

    private static final float EPS = 1e-4f;
    private static final int SPINE = 1;
    private static final float DT = 1f / 60f;

    private CopyPoseFromMeshGameTest() {}

    /** {@code SequencePlayer(a) → Output}. */
    private static CompoundTag bodyIr() {
        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var main = blueprint.mainGraph().graphModel;
        NodeModel player = addNode(main, SequencePlayerEditorNode.class, new Vector2f(0, 0));
        setOption(player, "clip", "a");
        wire(main, player, "pose", findCustom(main, OutputPoseEditorNode.class), "result");
        return AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
    }

    private static AnimationBlueprintComponent body(ESObject on, CompoundTag ir, CompoundTag event) {
        AnimationBlueprintComponent body = new AnimationBlueprintComponent();
        body.setSkeletonRef("s");
        body.setLiveIr(() -> ir);
        body.setLiveEventGraph(() -> event);
        on.addComponent(body);
        body.resolveNow();
        return body;
    }

    private static CompoundTag eventOf(AnimationBlueprint blueprint) {
        return blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The two halves of the frame pass for each, the body first, as attached trees are; then the copy's pose. */
    private static float copiedSpine(AnimationBlueprintComponent body, AnimationBlueprintComponent copy) {
        for (AnimationBlueprintComponent each : new AnimationBlueprintComponent[] {body, copy}) {
            each.updateFrame(DT);
            each.evaluateFrame();
            each.afterFrame(DT);
        }
        LocalPose pose = new LocalPose(copy.instance().binding().skeleton().jointCount());
        copy.instance().evaluate(pose);
        return pose.tx(SPINE);
    }

    /** With Use Attached Parent and no Source Mesh, the rig this one hangs from: here its object's parent. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withUseAttachedParentItCopiesTheRigItHangsFrom(GameTestHelper helper) {
        AnimationBlueprint copying = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var main = copying.mainGraph().graphModel;
        NodeModel copy = addNode(main, CopyPoseFromMeshEditorNode.class, new Vector2f(0, 0));
        setOption(copy, CopyPoseFromMeshEditorNode.USE_ATTACHED_PARENT, true);
        wire(main, copy, "pose", findCustom(main, OutputPoseEditorNode.class), "result");
        CompoundTag copyIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(copying));

        ESObject root = new ESObject("Body");
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        AnimationBlueprintComponent body =
                body(root, bodyIr(), eventOf(ESGameTestHelpers.blueprint(new AnimGraph(true))));
        ESObject weapon = new ESObject("Weapon");
        root.addChild(weapon);
        AnimationBlueprintComponent copier = body(weapon, copyIr, eventOf(copying));

        var nodes = copier.instance().nodesOf(CopyPoseFromMeshNode.class);
        assertEq(helper, "the editor's node compiled", 1, nodes.size());
        assertTrue(helper, "with its option", nodes.get(0).useAttachedParent());
        copiedSpine(body, copier);
        assertEq(helper, "⭐ the body's spine on the copy", 1f, copiedSpine(body, copier), EPS);

        body.setEnabled(false);
        assertEq(helper, "nothing above it animated: the reference pose", 0f, copiedSpine(body, copier), EPS);
        helper.succeed();
    }

    /**
     * The Source Mesh pin, wired from an exposed component variable the instance points at a component of its tree: the
     * rig copied is that one, not the one it hangs from.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSourceMeshVariableNamesTheRigToCopy(GameTestHelper helper) {
        AnimationBlueprint copying = ESGameTestHelpers.blueprint(new AnimGraph(true));
        var variable = copying.addVariable(EsScriptTypeHandles.COMPONENT);
        copying.renameVariable(variable, "Source");
        variable.setScope(VariableScope.EXPOSED);
        var main = copying.mainGraph().graphModel;
        NodeModel copy = addNode(main, CopyPoseFromMeshEditorNode.class, new Vector2f(0, 0));
        NodeModel get = AbpVariableNodes.create(main, variable, new Vector2f(-200, 0), false);
        assertTrue(helper, "a component variable has a getter in the pose graph", get != null);
        wire(main, get, "out", copy, "source");
        wire(main, copy, "pose", findCustom(main, OutputPoseEditorNode.class), "result");
        CompoundTag copyIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(copying));
        ListTag exposed = ExposedVariables.write(copying.variables());
        assertEq(helper, "the blueprint exposes it", 1, exposed.size());

        ESObject root = new ESObject("Root");
        PrefabInstance.in(
                        ESGameTestHelpers.blueprintAssets("bp", copyIr, exposed).build())
                .editor(true)
                .adopt(root);
        ESObject bodyObject = new ESObject("Body");
        root.addChild(bodyObject);
        AnimationBlueprintComponent body =
                body(bodyObject, bodyIr(), eventOf(ESGameTestHelpers.blueprint(new AnimGraph(true))));
        ESObject weapon = new ESObject("Weapon");
        root.addChild(weapon);
        AnimationBlueprintComponent copier = new AnimationBlueprintComponent();
        copier.setBlueprintRef("bp");
        copier.setSkeletonRef("s");
        weapon.addComponent(copier);
        copier.resolveNow();
        assertTrue(helper, "the graph built", copier.instance() != null);

        assertEq(helper, "nothing named, nothing hung from: the reference pose", 0f, copiedSpine(body, copier), EPS);
        copier.setVariable("Source", body);
        assertTrue(
                helper,
                "the variable holds the body's blueprint",
                copier.instance().getRef(copier.instance().refIndex("Source")) == body);
        copiedSpine(body, copier);
        assertEq(helper, "⭐ the named rig's spine on the copy", 1f, copiedSpine(body, copier), EPS);
        helper.succeed();
    }
}
