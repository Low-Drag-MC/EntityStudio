package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.blendprofile.BlendProfileEditorView;
import com.lowdragmc.entitystudio.gui.editor.blendprofile.BlendProfilePreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendProfileResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

/**
 * The blend profile editor end to end, on the fox's rig.
 *
 * <p>The headline assertion is not that a number reaches the document — it is that
 * <b>{@code includeChildren} means the subtree of the rig actually in the viewport</b>. A profile
 * stores a bone name and a flag, and every one of "the entry was written", "the tree redrew" and
 * "the file saved" can be true while the expansion reaches the wrong bones; so what is checked is
 * the expanded weight of a descendant and of a bone outside the subtree, read back through the same
 * {@code BlendProfile.expand} the runtime binds with.
 *
 * <p>Second: the asset is <b>shared</b>. Saving it and dropping it on a Layered Blend Per Bone node
 * has to leave the node carrying a reference, not a copy — that is the entire reason the asset
 * exists, and an inline copy would behave identically until the day someone edited the original.
 */
@LDLRegisterClient(name = "es_blend_profile", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlendProfileScenario implements UIScenario {

    private static final String BONE = "bone";
    private static final String CHILD = "child";
    private static final String OUTSIDE = "outside";
    private static final String NODES_BEFORE = "nodes_before";
    private static final String SAVED_REF = "saved_ref";
    private static final String CLOSED_PREVIEW = "closed_preview";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "blendprofile", "preview").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1200)
                .step("create and open an empty blend mask",
                        ctx -> EsFixtures.createAndOpenBlendProfile(ctx, "AutoTestMask",
                                BlendProfileMode.BLEND_MASK))
                .waitUntil("the editor is open", ctx -> EsUiTest.blendProfileView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blendProfileView);

        // ⚠️ Waited for, not assumed. The rig resolves a frame or two after the preview is built,
        // and every assertion below is about bones — asking before it lands would report "no rig" as
        // "the mask is empty", which is what an empty mask looks like anyway.
        s.waitUntil("the preview resolved the fox's rig", ctx -> skeleton(ctx) != null)
                .step("pick three bones off the rig itself", ctx -> {
                    Skeleton skeleton = skeleton(ctx);
                    String bone = EsFixtures.someBoneWithChildren(skeleton);
                    String child = EsFixtures.childOf(skeleton, bone);
                    String outside = EsFixtures.boneOutsideSubtreeOf(skeleton, bone);
                    ctx.log("bone=" + bone + " child=" + child + " outside=" + outside
                            + " of " + (skeleton == null ? 0 : skeleton.jointCount()) + " joints");
                    // named off the loaded skeleton rather than hard-coded, so the scenario says
                    // "a bone with children" rather than betting on the fox's naming convention
                    ctx.require("the rig has a bone with children", bone != null && child != null);
                    ctx.require("and one outside its subtree", outside != null);
                    ctx.put(BONE, bone);
                    ctx.put(CHILD, child);
                    ctx.put(OUTSIDE, outside);
                });

        s.group("a new mask starts with nothing in it", g -> g
                .check("no entries", ctx -> view(ctx).state().document.entries().isEmpty())
                .check("and every bone weighs 0, because that is what a mask's default is",
                        ctx -> weight(ctx, ctx.get(BONE)) == 0f
                                && weight(ctx, ctx.get(OUTSIDE)) == 0f))
                .screenshot("50_bp_empty");

        // Through the tree's own context-menu action rather than by calling the document: that menu
        // item IS the feature, and a test that wrote the entry directly would pass with it unwired.
        s.step("include the bone and its children from the tree menu", ctx ->
                view(ctx).boneTree().includeSubtree(ctx.get(BONE)));

        s.group("include-with-children covers the subtree and stops there", g -> g
                .check("the bone itself is in", ctx -> weight(ctx, ctx.get(BONE)) == 1f)
                .check("its descendant is in — the whole point of the flag",
                        ctx -> weight(ctx, ctx.get(CHILD)) == 1f)
                .check("and a bone outside the subtree is not", ctx -> {
                    float outside = weight(ctx, ctx.get(OUTSIDE));
                    ctx.log("outside bone " + ctx.<String>get(OUTSIDE) + " = " + outside);
                    return outside == 0f;
                })
                .check("one entry was written, not one per bone", ctx -> {
                    int entries = view(ctx).state().document.entries().size();
                    ctx.log("entries = " + entries);
                    // a mask that expanded the subtree at authoring time would still colour
                    // correctly and would stop meaning "the whole arm" on a rig with more fingers
                    return entries == 1;
                })
                .check("and the tree row shows the same number the viewport paints",
                        ctx -> view(ctx).boneTree().displayedWeight(ctx.get(CHILD)) == 1f))
                .screenshot("51_bp_subtree");

        s.group("a graded value is authorable, which a branch filter cannot express", g -> g
                .step("set the child to 0.25 on its own",
                        ctx -> view(ctx).state().document.set(ctx.get(CHILD), 0.25f, false))
                .check("the child took the graded value", ctx -> {
                    float value = weight(ctx, ctx.get(CHILD));
                    ctx.log("child weight = " + value);
                    return Math.abs(value - 0.25f) < 1e-4f;
                })
                .check("and it beat the subtree entry because it was added later",
                        ctx -> weight(ctx, ctx.get(BONE)) == 1f));

        s.group("the document is dirty and the toolbar says so", g -> g
                .check("dirty", ctx -> view(ctx).isDirty())
                .check("the Save button is live", ctx -> view(ctx).saveButton().isActive()));

        s.click("#es_blendprofile_save")
                .group("saving wrote it back", g -> g
                        .check("the view is clean again", ctx -> !view(ctx).isDirty())
                        .check("the library holds it", ctx -> {
                            String ref = EsUiTest.firstRef(BlendProfileResource.INSTANCE, "AutoTestMask");
                            ctx.log("saved ref = " + ref);
                            ctx.put(SAVED_REF, ref);
                            return ref != null;
                        })
                        .check("and what came back off disk has the entries that were authored", ctx -> {
                            BlendProfile saved = saved(ctx);
                            ctx.log("saved entries = " + (saved == null ? null : saved.entries()));
                            // ⚠️ Read back through the resource library, not off the document: the
                            // document was right before Save too, so asserting it proves nothing
                            // about the codec, the wrapper or the path.
                            return saved != null && saved.entries().size() == 2
                                    && saved.mode() == BlendProfileMode.BLEND_MASK;
                        })
                        .check("including the order, which is what 'except the hand' is made of", ctx -> {
                            BlendProfile saved = saved(ctx);
                            return saved != null
                                    && saved.entries().get(0).bone().equals(ctx.get(BONE))
                                    && saved.entries().get(1).bone().equals(ctx.get(CHILD));
                        }))
                .screenshot("52_bp_saved");

        // ⚠️ Closing has to hand the viewport's private rig back. An undestroyed tree gets no
        // onDisable and no onDestroy, so its pose source never releases its bones — and nothing
        // about a closed tab looks wrong, which is why this went unnoticed in the two editors that
        // had the same panel before this one existed.
        s.group("closing the document hands its rig back", g -> g
                .check("the viewport has a rig while it is open",
                        ctx -> view(ctx).preview().previewRoot() != null)
                // ⚠️ The PANEL is kept, not looked up again after the close. Asking the editor for
                // its view afterwards answers null whatever happened to the tree, so a check written
                // that way passes with the release removed — which is exactly what it did, until a
                // mutation said so. Only the panel itself can report whether it let go.
                .step("close the tab, keeping hold of its viewport", ctx -> {
                    BlendProfileEditorView open = view(ctx);
                    ctx.put(CLOSED_PREVIEW, open.preview());
                    open.closeForTest();
                })
                .settleMs(400)
                .check("the tab is gone", ctx -> EsUiTest.blendProfileView(ctx) == null)
                .check("and its rig was handed back rather than merely dropped", ctx -> {
                    BlendProfilePreviewPanel panel = ctx.get(CLOSED_PREVIEW);
                    ctx.log("preview root after close = " + panel.previewRoot());
                    return panel.previewRoot() == null;
                }));

        // ---- and the point of the whole asset: reference it from a graph ----
        s.settleMs(1200).step("create and open a blueprint to reference it from",
                        EsFixtures::createAndOpenBlueprint)
                .waitUntil("the blueprint editor is open", ctx -> EsUiTest.blueprintView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        EsUiTest.idGraphCanvas(s);

        s.step("add a Layered Blend Per Bone node and put it in Blend Mask mode", ctx -> {
            ctx.put(NODES_BEFORE, nodeCount(ctx));
            EsFixtures.addLayeredBlendWithMask(ctx, ctx.get(SAVED_REF));
        });

        s.group("the node references the shared mask rather than copying it", g -> g
                .check("a node was added", ctx -> nodeCount(ctx) > ctx.<Integer>get(NODES_BEFORE))
                .check("it is in Blend Mask mode", ctx -> {
                    var node = layeredNode(ctx);
                    return node != null && node.usesBlendMasks();
                })
                .check("and layer 0 carries the saved asset's reference", ctx -> {
                    var node = layeredNode(ctx);
                    String ref = node == null ? null : node.maskRef(0);
                    ctx.log("layer 0 mask ref = " + ref);
                    return ref != null && ref.equals(ctx.get(SAVED_REF));
                }))
                .screenshot("53_bp_in_abp")
                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    // ---- lookups ----

    private static BlendProfileEditorView view(TestContext ctx) {
        BlendProfileEditorView view = EsUiTest.blendProfileView(ctx);
        if (view == null) {
            throw new IllegalStateException("no blend profile editor is open");
        }
        return view;
    }

    @Nullable
    private static Skeleton skeleton(TestContext ctx) {
        BlendProfileEditorView view = EsUiTest.blendProfileView(ctx);
        return view == null ? null : view.preview().skeleton();
    }

    /**
     * The weight a bone ends up with, through the same expansion the runtime binds with.
     *
     * <p>Not through the document's entry list: "there is an entry saying 1" and "this bone is 1"
     * are different claims, and only the second one is what a mask means.
     */
    private static float weight(TestContext ctx, String bone) {
        Skeleton skeleton = skeleton(ctx);
        if (skeleton == null) {
            return Float.NaN;
        }
        return view(ctx).preview().weightOf(skeleton.indexOf(bone));
    }

    @Nullable
    private static BlendProfile saved(TestContext ctx) {
        String ref = ctx.get(SAVED_REF);
        return ref == null ? null : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup
                .findByRef(BlendProfileResource.INSTANCE, ref);
    }

    private static int nodeCount(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        return graph == null ? -1 : graph.graphModel.getNodeModels().size();
    }

    @Nullable
    private static LayeredBlendPerBoneEditorNode layeredNode(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        if (graph == null) {
            return null;
        }
        for (var node : graph.graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof LayeredBlendPerBoneEditorNode layered) {
                return layered;
            }
        }
        return null;
    }
}
