package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorView;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonPreviewPanel;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

/**
 * The skeleton editor end to end, on the fox's rig.
 *
 * <p>Three things, in the order an author meets them:
 *
 * <ol>
 *   <li><b>An imported rig opens read-only.</b> It lives in {@code cache/}, which the importer owns
 *       and regenerates; the editor has to show it and refuse to write it. Before this editor
 *       existed, double-clicking a skeleton did nothing at all.</li>
 *   <li><b>A copy is editable</b>, and per-bone tables go on it — the clip editor's answer to the
 *       same problem, and the reason no new asset type was needed.</li>
 *   <li><b>{@code includeChildren} means the subtree of the rig actually in the viewport.</b> This
 *       is the headline: a table stores a bone name and a flag, and "the entry was written", "the
 *       tree redrew" and "the file saved" can all be true while the expansion reaches the wrong
 *       bones. So what is checked is the expanded weight of a descendant and of a bone on another
 *       limb, read back through the same {@code BlendProfile.expand} the runtime binds with.</li>
 * </ol>
 *
 * <p>Finally the table is named from a graph, which is the whole point of it living on the rig: a
 * Layered Blend Per Bone node stores the <i>name</i>, and the binding looks it up on whatever
 * skeleton it is bound to.
 */
@LDLRegisterClient(name = "es_skeleton_editor", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SkeletonEditorScenario implements UIScenario {

    private static final String IMPORTED = "imported_path";
    private static final String COPY = "copy_path";
    private static final String BONE = "bone";
    private static final String CHILD = "child";
    private static final String OUTSIDE = "outside";
    private static final String PROFILE = "profile";
    private static final String NODES_BEFORE = "nodes_before";
    private static final String CLOSED_PREVIEW = "closed_preview";

    private static final String MASK = "UpperBody";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "skeleton", "preview").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        // ---- 1. the imported rig opens, and refuses to be written ----
        s.settleMs(1200)
                .step("open the fox's imported skeleton",
                        ctx -> ctx.put(IMPORTED, EsFixtures.openImportedSkeleton(ctx, "fox")))
                .waitUntil("the skeleton editor is open", ctx -> EsUiTest.skeletonView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::skeletonView);

        s.group("an imported rig is read-only", g -> g
                .check("the editor says so", ctx -> !view(ctx).state().writable)
                .check("and its Save button is not live", ctx -> !view(ctx).saveButton().isActive()))
                .screenshot("50_skel_readonly");

        // ⚠️ The gesture the whole editor is built around, and it was dead: the cache provider
        // answers canCopy=false — correct when copyResource meant "duplicate this HERE", wrong since
        // it began asking which writable provider to use. One stale predicate took out both the
        // menu entry and the toolbar button, and neither said anything.
        s.group("an imported rig can be copied somewhere writable", g -> g
                .check("the panel offers it at all", ctx -> {
                    var container = EsUiTest.providerContainer(ctx, SkeletonResource.INSTANCE);
                    ctx.require("the es_skeleton panel is up", container != null);
                    boolean allowed = container.getCanCopy().test(ctx.get(IMPORTED));
                    ctx.log("canCopy(cache rig) = " + allowed);
                    // the predicate the context menu's Copy entry is gated on — false, and an author
                    // right-clicking an imported rig is offered nothing at all
                    return allowed;
                })
                .check("and the toolbar's button is there", ctx ->
                        ctx.count("#es_skeleton_make_copy") == 1));

        // ⚠️ Asserted on the dialog's OWN fields, not on "a Dialog exists". LDLib2's copy prompt is
        // built out of a target selector and a name field with those classes; a type check passes
        // for any dialog at all, including the notification shown when there is nowhere to copy to.
        EsUiTest.clickPoint(s, "press Create Copy", EsUiTest.at("#es_skeleton_make_copy"));
        s.settleMs(400)
                .check("it asks where to put the copy and what to call it", ctx -> {
                    ctx.log("target selectors = " + ctx.count(".__copy-target-selector__")
                            + ", name fields = " + ctx.count(".__copy-name-field__"));
                    return ctx.count(".__copy-target-selector__") == 1
                            && ctx.count(".__copy-name-field__") == 1;
                })
                .screenshot("50b_skel_copy_dialog");
        EsUiTest.clickPoint(s, "dismiss it — where the copy lands is asserted below",
                EsUiTest.at(".__cancel-button__"));
        s.settleMs(300)
                .check("the prompt closed", ctx -> ctx.count(".__copy-name-field__") == 0);

        // ⚠️ Closed before the copy is made, and not only for tidiness: every open tab carries a
        // toolbar with the same element ids, so a click query for the Save button below would find
        // two and refuse. Which is the right refusal — an id has to name one thing on screen.
        s.step("close the read-only tab", ctx -> view(ctx).closeForTest())
                .settleMs(400)
                .check("it is gone", ctx -> EsUiTest.skeletonView(ctx) == null);

        // ---- 2. copy it out, which is what makes it editable ----
        s.settleMs(600)
                .step("copy it into the writable library", ctx ->
                        ctx.put(COPY, EsFixtures.copySkeletonOut(ctx, ctx.get(IMPORTED), "AutoTestRig")))
                .waitUntil("the copy is the front tab", ctx -> {
                    SkeletonEditorView view = EsUiTest.skeletonView(ctx);
                    return view != null && view.state().writable;
                });

        // ⚠️ Waited for, not assumed. The rig resolves a frame or two after the preview is built,
        // and every assertion below is about bones — asking before it lands would report "no rig" as
        // "the table is empty", which is what an empty table looks like anyway.
        s.waitUntil("the preview resolved the rig", ctx -> skeleton(ctx) != null)
                .step("pick three bones off the rig itself", ctx -> {
                    Skeleton skeleton = skeleton(ctx);
                    String bone = EsFixtures.someBoneWithChildren(skeleton);
                    String child = EsFixtures.childOf(skeleton, bone);
                    String outside = EsFixtures.boneOutsideSubtreeOf(skeleton, bone);
                    ctx.log("bone=" + bone + " child=" + child + " outside=" + outside
                            + " of " + (skeleton == null ? 0 : skeleton.jointCount()) + " joints");
                    // named off the loaded skeleton rather than hard-coded, so the scenario says
                    // "a bone with children and a sibling" rather than betting on the fox's naming
                    ctx.require("the rig has a bone with children", bone != null && child != null);
                    ctx.require("and one on another branch", outside != null);
                    ctx.put(BONE, bone);
                    ctx.put(CHILD, child);
                    ctx.put(OUTSIDE, outside);
                });

        // ---- 3. author a table on it ----
        s.group("the copy carries no tables until one is added", g -> g
                .check("none to start with",
                        ctx -> view(ctx).state().document.profileNames().isEmpty())
                .step("add a blend mask and name it", ctx -> {
                    var state = view(ctx).state();
                    String created = state.document.addProfile(MASK, BlendProfileMode.BLEND_MASK);
                    state.setSelectedProfile(created);
                    ctx.put(PROFILE, created);
                    ctx.log("created table " + created);
                })
                .check("it is the selected one",
                        ctx -> MASK.equals(view(ctx).state().selectedProfile()))
                .check("and every bone weighs 0, which is what a mask's default is",
                        ctx -> weight(ctx, ctx.get(BONE)) == 0f
                                && weight(ctx, ctx.get(OUTSIDE)) == 0f))
                .screenshot("51_skel_empty_mask");

        // Through the tree's own context-menu action rather than by writing the entry: that menu
        // item IS the feature, and a test that wrote it directly would pass with the menu unwired.
        s.step("include the bone and its children from the tree menu", ctx ->
                view(ctx).boneTree().includeSubtree(ctx.get(BONE)));

        s.group("include-with-children covers the subtree and stops there", g -> g
                .check("the bone itself is in", ctx -> weight(ctx, ctx.get(BONE)) == 1f)
                .check("its descendant is in — the whole point of the flag",
                        ctx -> weight(ctx, ctx.get(CHILD)) == 1f)
                .check("and a bone on another branch is not", ctx -> {
                    float outside = weight(ctx, ctx.get(OUTSIDE));
                    ctx.log("outside bone " + ctx.<String>get(OUTSIDE) + " = " + outside);
                    return outside == 0f;
                })
                .check("one entry was written, not one per bone", ctx -> {
                    var profile = view(ctx).state().document.profile(ctx.get(PROFILE));
                    int entries = profile == null ? -1 : profile.entries.size();
                    ctx.log("entries = " + entries);
                    // a table that expanded the subtree at authoring time would still colour
                    // correctly and would stop meaning "the whole arm" on a rig with more fingers
                    return entries == 1;
                })
                .check("and the tree row shows the same number the viewport paints",
                        ctx -> view(ctx).boneTree().displayedWeight(ctx.get(CHILD)) == 1f))
                .screenshot("52_skel_subtree");

        s.group("a graded value is authorable, which a branch filter cannot express", g -> g
                .step("set the child to 0.25 on its own", ctx ->
                        view(ctx).state().document.set(ctx.get(PROFILE), ctx.get(CHILD), 0.25f, false))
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

        s.click("#es_skeleton_save")
                .group("saving wrote it back", g -> g
                        .check("the view is clean again", ctx -> !view(ctx).isDirty())
                        .check("and what came back out of the library carries the table", ctx -> {
                            Skeleton saved = saved(ctx);
                            ctx.log("saved profiles = " + (saved == null ? null : saved.profiles().keySet()));
                            // ⚠️ Read back through the resource library, not off the document: the
                            // document was right before Save too, so asserting it proves nothing
                            // about the codec or the provider.
                            return saved != null && saved.profile(MASK) != null;
                        })
                        .check("with both entries, in order — which is what 'except the hand' is made of",
                                ctx -> {
                                    BlendProfile profile = saved(ctx) == null ? null
                                            : saved(ctx).profile(MASK);
                                    if (profile == null || profile.entries().size() != 2) {
                                        return false;
                                    }
                                    return profile.entries().get(0).bone().equals(ctx.get(BONE))
                                            && profile.entries().get(1).bone().equals(ctx.get(CHILD));
                                })
                        .check("and the rig's own joints came through untouched", ctx -> {
                            Skeleton saved = saved(ctx);
                            Skeleton shown = skeleton(ctx);
                            return saved != null && shown != null
                                    && saved.jointCount() == shown.jointCount();
                        }))
                .screenshot("53_skel_saved");

        // ⚠️ Closing has to hand the viewport's private rig back. An undestroyed tree gets no
        // onDisable and no onDestroy, so its pose source never releases its bones — and nothing
        // about a closed tab looks wrong, which is why this went unnoticed in the two editors that
        // had the same preview panel before this one existed.
        s.group("closing the document hands its rig back", g -> g
                .check("the viewport has a rig while it is open",
                        ctx -> view(ctx).preview().previewRoot() != null)
                // ⚠️ The PANEL is kept, not looked up again after the close. Asking the editor for
                // its view afterwards answers null whatever happened to the tree, so a check written
                // that way passes with the release removed — which is what it did, until a mutation
                // said so. Only the panel itself can report whether it let go.
                .step("close the tab, keeping hold of its viewport", ctx -> {
                    SkeletonEditorView open = view(ctx);
                    ctx.put(CLOSED_PREVIEW, open.preview());
                    open.closeForTest();
                })
                .settleMs(400)
                .check("and its rig was handed back rather than merely dropped", ctx -> {
                    SkeletonPreviewPanel panel = ctx.get(CLOSED_PREVIEW);
                    ctx.log("preview root after close = " + panel.previewRoot());
                    return panel.previewRoot() == null;
                }));

        // ---- and the point of it living on the rig: a graph names it ----
        s.settleMs(1200).step("create and open a blueprint to name it from",
                        EsFixtures::createAndOpenBlueprint)
                .waitUntil("the blueprint editor is open", ctx -> EsUiTest.blueprintView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        EsUiTest.idGraphCanvas(s);

        s.step("add a Layered Blend Per Bone node in Blend Mask mode", ctx -> {
            ctx.put(NODES_BEFORE, nodeCount(ctx));
            EsFixtures.addLayeredBlendWithMask(ctx, MASK);
        });

        s.group("the node names the rig's table rather than copying it", g -> g
                .check("a node was added", ctx -> nodeCount(ctx) > ctx.<Integer>get(NODES_BEFORE))
                .check("it is in Blend Mask mode", ctx -> {
                    var node = layeredNode(ctx);
                    return node != null && node.usesBlendMasks();
                })
                .check("and layer 0 carries the table's NAME, not a path", ctx -> {
                    var node = layeredNode(ctx);
                    String ref = node == null ? null : node.maskRef(0);
                    ctx.log("layer 0 mask = " + ref);
                    // a path would still round-trip and still look authored; the name is what makes
                    // the same graph pick up a different rig's table when bound to that rig
                    return MASK.equals(ref);
                }))
                .screenshot("54_skel_mask_in_abp")
                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    // ---- input helpers ----

    private static void pressAt(TestContext ctx, String selector) {
        var bounds = ctx.el(selector).bounds();
        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), 0);
        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), 0);
    }

    /**
     * Press a button <b>inside one view</b>.
     *
     * <p>Two rigs can be open at once and a document editor's controls carry the same ids in both,
     * so {@code #es_skeleton_save} resolves to two elements and a global selector cannot say which.
     */
    private static void pressIn(TestContext ctx,
                                @Nullable com.lowdragmc.lowdraglib2.gui.ui.UIElement root, String id) {
        ctx.require("there is a view to press " + id + " in", root != null);
        var found = EsUiTest.descendantsWithIdPrefix(root, id);
        ctx.require("the view has a " + id + " button", !found.isEmpty());
        var button = found.get(0);
        float x = button.getPositionX() + button.getSizeWidth() / 2f;
        float y = button.getPositionY() + button.getSizeHeight() / 2f;
        ctx.input().mouseDown(x, y, 0);
        ctx.input().mouseUp(x, y, 0);
    }

    // ---- lookups ----

    private static SkeletonEditorView view(TestContext ctx) {
        SkeletonEditorView view = EsUiTest.skeletonView(ctx);
        if (view == null) {
            throw new IllegalStateException("no skeleton editor is open");
        }
        return view;
    }

    @Nullable
    private static Skeleton skeleton(TestContext ctx) {
        SkeletonEditorView view = EsUiTest.skeletonView(ctx);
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
    private static Skeleton saved(TestContext ctx) {
        IResourcePath path = ctx.get(COPY);
        return path == null ? null
                : SkeletonResource.INSTANCE.getResourceInstance().getResource(path);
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
