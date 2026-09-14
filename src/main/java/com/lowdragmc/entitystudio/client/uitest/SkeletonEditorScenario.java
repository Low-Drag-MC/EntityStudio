package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendProfileOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorView;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonPreviewPanel;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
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
    private static final String BONES_BEFORE = "bones_before";
    private static final String WEIGHT_BEFORE = "weight_before";
    private static final String SOURCE_BEFORE = "source_before";
    private static final String SHOWN_BEFORE = "shown_before";
    /** The full bone list, snapshotted by the filter steps. */
    private static final String ALL_BONES = "all_bones";
    /** A clip in the library that shares no bone with this rig. */
    private static final String FOREIGN_CLIP = "foreign_clip";
    /** Layer 0's filter before a drop aimed elsewhere — the guard against it moving. */
    private static final String FILTER_BEFORE = "filter_before";

    private static final String MASK = "UpperBody";
    /** What the mask is briefly renamed to, to watch the profile list follow it. */
    private static final String RENAMED = "Torso";
    /** A per-bone TRANSITION table — a different KIND from the mask, on the same rig. */
    private static final String TIMING = "FastArm";
    /** A second character, so "the preview is a different rig" is a real difference and not a nuance. */
    private static final String OTHER_MODEL = "mc_man";
    /** Light pixels in the viewport's top-left corner with Display Info switched off, and with it on. */
    private static final String STATS_PIXELS_OFF = "stats_pixels_off";
    private static final String STATS_PIXELS_ON = "stats_pixels_on";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "skeleton", "preview").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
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

        // The document's joints are there the moment it opens — they came out of the asset. The
        // PREVIEW takes a frame or two more, and the group below is about it, so it is waited for.
        s.waitUntil("the previewed body resolved",
                        ctx -> view(ctx).preview().previewedSkeleton() != null)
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
        s.check("the copy carries no tables to start with",
                ctx -> view(ctx).state().document.profileNames().isEmpty());

        // ⚠️ The button is PRESSED, not called. "Add Blend Profile" lives in the details pane's own
        // list; a step that called addProfile would pass with the button unwired, which is the whole
        // of what an author has to click to get started.
        EsUiTest.clickPoint(s, "press Add Blend Profile", EsUiTest.at("#es_skeleton_add_profile"));
        s.settleMs(300)
                .group("adding one selects it", g -> g
                        .check("a table exists now", ctx -> {
                            var names = view(ctx).state().document.profileNames();
                            ctx.log("tables = " + names);
                            return names.size() == 1;
                        })
                        .check("and it is the one being edited", ctx ->
                                view(ctx).state().selectedProfile() != null)
                        .step("name it", ctx -> {
                            var state = view(ctx).state();
                            String created = state.selectedProfile();
                            state.document.renameProfile(created, MASK);
                            state.setSelectedProfile(MASK);
                            ctx.put(PROFILE, MASK);
                        })
                        .check("every bone weighs 0, which is what a mask's default is",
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
                        ctx -> view(ctx).boneTree().displayedWeight(ctx.get(CHILD)) == 1f)
                // By PIXELS, not by the model: a rig is drawn inside its body, and this viewport
                // once painted every bone correctly into nowhere — an overlay that ran, coloured,
                // and never reached the screen passes every assertion that does not look at it.
                .check("the weighted subtree is painted hot THROUGH the body, the rest cold", ctx -> {
                    var panel = view(ctx).preview();
                    // tolerance 8, not more: the grid's Z axis (#6A8AE0) is within 24 of cold
                    // (#7C90C8) and alone would have carried the cold half of this check
                    int hot = EsUiTest.countPixels(panel, SkeletonPreviewPanel.colorFor(1f), 8);
                    int cold = EsUiTest.countPixels(panel, SkeletonPreviewPanel.colorFor(0f), 8);
                    ctx.log("bone pixels on screen: hot " + hot + ", cold " + cold);
                    // a 3px line the length of a fox's spine is a few hundred pixels at this scale;
                    // a hidden skeleton is zero of either
                    return hot >= 200 && cold >= 200;
                }))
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

        // ⚠️ The entry list is the only place application order can be seen or changed, and order IS
        // the semantics — "the whole arm, except the hand" is two overlapping entries and nothing
        // else. So the arrows are pressed for real, and what is asserted is the WEIGHT that comes
        // out the other end rather than the index in a list.
        s.settleMs(300)
                .check("both entries have a row", ctx ->
                        ctx.count("#es_skeleton_entry_0") == 1 && ctx.count("#es_skeleton_entry_1") == 1);
        EsUiTest.clickPoint(s, "move the graded entry earlier", EsUiTest.at("#es_skeleton_entry_up_1"));
        s.settleMs(300)
                .group("reordering changes which entry wins", g -> g
                        .check("the subtree entry now overwrites the graded one", ctx -> {
                            float value = weight(ctx, ctx.get(CHILD));
                            ctx.log("child weight after moving it earlier = " + value);
                            return value == 1f;
                        })
                        .check("and the list agrees about the order", ctx -> {
                            var profile = view(ctx).state().document.profile(ctx.get(PROFILE));
                            return profile != null && profile.entries.get(0).bone.equals(ctx.get(CHILD));
                        }));
        EsUiTest.clickPoint(s, "move it back", EsUiTest.at("#es_skeleton_entry_down_0"));
        s.settleMs(300)
                .check("the graded value is back", ctx ->
                        Math.abs(weight(ctx, ctx.get(CHILD)) - 0.25f) < 1e-4f);

        // ⚠️⚠️ Select a bone, TYPE a value, done — the workflow this editor exists for, and the one
        // that was broken twice over: once by moving every value editor onto its entry's row (so a
        // bone with no entry had nowhere to be given one but a right-click menu), and once by
        // rebuilding this pane whenever the document version moved. Configurator rows commit on
        // every keystroke, so that second one destroyed the field after ONE character — every field
        // in the pane was unusable, and nothing about it looked wrong from a test that set values
        // through the document.
        s.step("select a bone that is not in the table", ctx ->
                        view(ctx).state().setFocusedBone(ctx.get(OUTSIDE)))
                .settleMs(300)
                .group("the selected bone is editable whether or not it has an entry", g -> g
                        .check("it has no entry", ctx -> {
                            var profile = view(ctx).state().document.profile(ctx.get(PROFILE));
                            return profile != null && profile.entries.stream()
                                    .noneMatch(entry -> entry.bone.equals(ctx.get(OUTSIDE)));
                        })
                        .check("and there is still a Scale field for it", ctx ->
                                ctx.count("#es_skeleton_scale_field") == 1));
        EsUiTest.clickPoint(s, "click into the Scale field", EsUiTest.at("#es_skeleton_scale_field"));
        s.settleMs(200)
                .check("the field took the keyboard", ctx -> view(ctx).details().isEditing())
                // ⚠️ Checked BETWEEN characters, not after the word. The failure was that the first
                // one created the entry, the pane rebuilt around it and the field went away;
                // asserting only the final value would pass on a field that had been replaced three
                // times and happened to end up right.
                .step("type a graded value one character at a time", ctx ->
                        clearAndType(ctx, "0.75", c -> ctx.require(
                                "the field still has the keyboard after '" + c + "'",
                                view(ctx).details().isEditing())))
                .settleMs(300)
                .group("the value arrived and the bone is in the table now", g -> g
                        .check("the weight is what was typed", ctx -> {
                            float value = weight(ctx, ctx.get(OUTSIDE));
                            ctx.log("typed weight = " + value);
                            return Math.abs(value - 0.75f) < 1e-4f;
                        })
                        .check("as a third entry", ctx -> {
                            var profile = view(ctx).state().document.profile(ctx.get(PROFILE));
                            return profile != null && profile.entries.size() == 3;
                        })
                        // ⚠️⚠️ The list has to show it WHILE the field still has the keyboard. The
                        // pane's own rebuild is deliberately deferred so the field survives — and a
                        // list that could only refresh with that rebuild therefore froze: the entry
                        // was created and the author could not see it until they selected a
                        // different bone. Asserted on the ROWS, not on the document.
                        .check("the entry list shows it straight away, without a rebuild", ctx -> {
                            var details = view(ctx).details();
                            var rows = details.entryRowsForTest();
                            ctx.log("entry rows while typing = " + rows
                                    + ", still editing = " + details.isEditing());
                            return details.isEditing() && rows.contains(ctx.<String>get(OUTSIDE));
                        })
                        // and it did not even cost a deferred rebuild: creating an entry changes no
                        // configurator in this pane, only the list — which owns itself
                        .check("and the pane never needed rebuilding for it", ctx -> {
                            var details = view(ctx).details();
                            return details.signatureForTest().equals(details.builtSignatureForTest());
                        }));

        // clicking the profile it is already on: no change to anything except who holds the keyboard
        EsUiTest.clickPoint(s, "click away from the field", EsUiTest.at("#es_skeleton_profile_0"));
        s.settleMs(300)
                .group("and it catches up the moment the keyboard leaves", g -> g
                        .check("nothing is being typed into", ctx -> !view(ctx).details().isEditing())
                        .check("and the pane is up to date", ctx -> {
                            var details = view(ctx).details();
                            return details.signatureForTest().equals(details.builtSignatureForTest());
                        }));
        EsUiTest.clickPoint(s, "take it back out with the row's own x",
                EsUiTest.at("#es_skeleton_entry_remove_2"));
        s.settleMs(300)
                .group("the row's x is the only remove there needs to be", g -> g
                        .check("back to nothing", ctx -> weight(ctx, ctx.get(OUTSIDE)) == 0f)
                        .check("and two entries", ctx -> {
                            var profile = view(ctx).state().document.profile(ctx.get(PROFILE));
                            return profile != null && profile.entries.size() == 2;
                        })
                        .check("and the list dropped its row", ctx ->
                                !view(ctx).details().entryRowsForTest().contains(ctx.get(OUTSIDE))));

        // ⚠️⚠️ The other half, and it needs its own case. Above, the keyboard guard is what saves the
        // field — the entry is being CREATED, which really is a structural change. Here the bone
        // already has an entry, so changing its number changes nothing this pane is built out of and
        // the pane must not so much as WANT to rebuild. A mutation that put the document version back
        // into the signature survived the test above, because the guard covered for it; this is the
        // check that tells the two mechanisms apart.
        s.step("select a bone that is already in the table", ctx ->
                view(ctx).state().setFocusedBone(ctx.get(CHILD)));
        EsUiTest.clickPoint(s, "click into its Scale field", EsUiTest.at("#es_skeleton_scale_field"));
        s.settleMs(200)
                .step("retype its value", ctx -> {
                    var details = view(ctx).details();
                    ctx.require("the field took the keyboard", details.isEditing());
                    clearAndType(ctx, "0.5", c -> ctx.require(
                            "no rebuild is even pending after '" + c + "'",
                            details.signatureForTest().equals(details.builtSignatureForTest())));
                })
                .settleMs(300)
                .group("changing a number is not a change of shape", g -> g
                        .check("the value went in", ctx -> {
                            float value = weight(ctx, ctx.get(CHILD));
                            ctx.log("child weight = " + value);
                            return Math.abs(value - 0.5f) < 1e-4f;
                        })
                        .check("the pane never went out of date", ctx -> {
                            var details = view(ctx).details();
                            return details.signatureForTest().equals(details.builtSignatureForTest());
                        })
                        .check("and the entry row shows the new number without one", ctx -> {
                            // the row's value is supplier-bound; a rebuild is what it must NOT need
                            var profile = view(ctx).state().document.profile(ctx.get(PROFILE));
                            return profile != null && profile.entries.size() == 2
                                    && Math.abs(profile.entries.get(1).scale - 0.5f) < 1e-4f;
                        }));

        // ⚠️ Same shape as the entry list, in the other list: renaming a profile is typed into a
        // field, so the pane's rebuild is being held off — and the profile list showed the OLD name
        // until something else forced one. The list is asserted on its rows, and while typing.
        s.step("select the profile row so its Name field is on screen", ctx ->
                view(ctx).state().setSelectedProfile(ctx.get(PROFILE)));
        EsUiTest.clickPoint(s, "click into the profile's Name field",
                EsUiTest.at("#es_skeleton_profile_name_field"));
        s.settleMs(200)
                .step("retype the name", ctx -> {
                    var details = view(ctx).details();
                    ctx.require("the name field took the keyboard", details.isEditing());
                    clearAndType(ctx, RENAMED, c -> {
                    });
                })
                .settleMs(300)
                .group("the profile list follows a rename as it is typed", g -> g
                        .check("the document renamed it", ctx ->
                                view(ctx).state().document.hasProfile(RENAMED))
                        .check("and the row says the new name", ctx -> {
                            var rows = view(ctx).details().profileRowsForTest();
                            ctx.log("profile rows = " + rows);
                            return rows.contains(RENAMED) && !rows.contains(MASK);
                        }))
                .step("put the name back, since the graph below names it", ctx -> {
                    var state = view(ctx).state();
                    state.document.renameProfile(RENAMED, MASK);
                    state.setSelectedProfile(MASK);
                })
                .settleMs(300)
                .check("and it followed back", ctx ->
                        view(ctx).details().profileRowsForTest().contains(MASK));

        // ⚠️ The keyboard is released first, deliberately. The Name field above still holds it after
        // the rename, and the first press anywhere else is spent blurring it — so a row click made
        // here would land on nothing and the focused bone would not move. That is LDLib2's focus
        // behaviour, not a bug in the row; what would be a bug is a test that only passed because a
        // rebuild happened to destroy the field first.
        EsUiTest.clickPoint(s, "let go of the name field", EsUiTest.at("#es_skeleton_profile_0"));
        // ⚠️ Waited until the pane has finished catching up, not just "a moment". Releasing the
        // keyboard lets the deferred rebuild run, and a rebuild between clickPoint's two halves —
        // it resolves the bounds in one step and presses in the next — moves the row out from under
        // the coordinates that were already taken.
        s.settleMs(200)
                .check("nothing has the keyboard", ctx -> !view(ctx).details().isEditing())
                .waitUntil("and the pane has stopped rebuilding", ctx -> {
                    var details = view(ctx).details();
                    return details.signatureForTest().equals(details.builtSignatureForTest());
                });
        // ⚠️ The row's LEFT end, not its centre. A row is [index | name | value | ▲ ▼ ×] and the
        // buttons stopPropagation, so a click aimed at the middle of a narrow pane lands on one of
        // them and the row never hears it — which reads exactly like "clicking a row does nothing".
        EsUiTest.clickPoint(s, "click the first entry's row", ctx -> {
            var bounds = ctx.el("#es_skeleton_entry_0").bounds();
            return new float[]{bounds.x() + 6f, bounds.centerY()};
        });
        s.settleMs(300)
                .check("clicking a row focuses that bone", ctx -> {
                    String focused = view(ctx).state().focusedBone();
                    ctx.log("focused = " + focused
                            + ", rows = " + view(ctx).details().entryRowsForTest());
                    return ctx.<String>get(BONE).equals(focused);
                });

        // ⚠️ The headline of this pass. The bone tree and every weight used to be built from the
        // PREVIEWED model's rig, so choosing a Preview Model changed which bones the skeleton
        // appeared to have — and made every number on screen a claim about a rig other than the one
        // being saved. Swapping in a completely different character is the sharpest way to say so:
        // if anything here still reads the viewport, the fox's bones stop existing.
        s.group("the Preview Model chooses a body to look at, not the rig", g -> g
                .step("remember what the rig looks like", ctx -> {
                    ctx.put(BONES_BEFORE, view(ctx).boneTree().bonesForTest());
                    ctx.put(WEIGHT_BEFORE, weight(ctx, ctx.get(CHILD)));
                })
                .check("the tree has a row for every joint of the rig being edited", ctx -> {
                    var rows = view(ctx).boneTree().bonesForTest();
                    ctx.log("rows = " + rows.size() + ", joints = " + skeleton(ctx).jointCount());
                    // read off the rows the tree built, not off the document — a hook that asked the
                    // document would agree with itself whatever the tree had drawn
                    return rows.size() == skeleton(ctx).jointCount()
                            && rows.contains(ctx.<String>get(BONE))
                            && rows.contains(ctx.<String>get(OUTSIDE));
                })
                .check("the previewed body is this very rig to start with", ctx -> {
                    var foreign = view(ctx).preview().previewOnlyBones();
                    ctx.log("bones the preview has that the rig has not = " + foreign.size());
                    return foreign.isEmpty();
                })
                .step("point the preview at a different character entirely", ctx -> {
                    String other = EsUiTest.firstRef(SourceModelResource.INSTANCE, OTHER_MODEL);
                    ctx.require("the project has a second model to swap to", other != null);
                    ctx.put(SOURCE_BEFORE, view(ctx).state().document.previewSubject());
                    ctx.put(SHOWN_BEFORE, view(ctx).preview().previewedSkeleton());
                    view(ctx).state().document.setPreviewSubject(
                            com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject.source(other));
                })
                // ⚠️ Waited on the rig OBJECT changing, not on the foreign-bone count going up. The
                // count is what the check below asserts, and a wait on the same call would make the
                // check unable to fail: it would simply never be reached.
                .waitUntil("the other character is on screen", ctx -> {
                    Skeleton shown = view(ctx).preview().previewedSkeleton();
                    return shown != null && shown != ctx.<Skeleton>get(SHOWN_BEFORE);
                })
                .check("the bone tree still lists this rig's bones and only those", ctx -> {
                    var now = view(ctx).boneTree().bonesForTest();
                    ctx.log("bones before = " + ctx.<java.util.List<String>>get(BONES_BEFORE).size()
                            + ", now = " + now.size());
                    return now.equals(ctx.get(BONES_BEFORE));
                })
                .check("and the weight on the selected bone did not move", ctx -> {
                    float now = weight(ctx, ctx.get(CHILD));
                    ctx.log("child weight = " + now + " (was " + ctx.<Float>get(WEIGHT_BEFORE) + ")");
                    return Math.abs(now - ctx.<Float>get(WEIGHT_BEFORE)) < 1e-4f;
                })
                .check("the mismatch is reported rather than left to be noticed", ctx -> {
                    // the one visible effect of the Preview Model, and its one failure mode: bones
                    // on screen that can never take a weight. Silence here is what made the old
                    // behaviour look like the mask had emptied itself.
                    int foreign = view(ctx).preview().previewOnlyBones().size();
                    ctx.log("foreign bones on screen = " + foreign);
                    return foreign > 0;
                })
                .screenshot("52b_skel_wrong_model")
                .step("put the right model back", ctx ->
                        view(ctx).state().document.setPreviewSubject(ctx.get(SOURCE_BEFORE)))
                .waitUntil("the fox is back", ctx -> {
                    Skeleton shown = view(ctx).preview().previewedSkeleton();
                    return shown != null && shown.indexOf(ctx.<String>get(BONE)) >= 0;
                })
                .check("and nothing is foreign again", ctx ->
                        view(ctx).preview().previewOnlyBones().isEmpty()));

        s.group("the document is dirty and the toolbar says so", g -> g
                .check("dirty", ctx -> view(ctx).isDirty())
                .check("the Save button is live", ctx -> view(ctx).saveButton().isActive()));

        // ⚠️ A second table, of the OTHER kind. A layer reads a Blend Mask and a transition reads a
        // Time Factor table, and the only thing that tells them apart is that kind — so a rig with
        // one of each is the only rig on which "the transition pane offers the right ones" is a
        // claim at all. Authored on the document: the Add button is pressed above, and what this is
        // for is the transition inspector further down.
        s.step("author a per-bone TRANSITION table on the same rig", ctx -> {
            var state = view(ctx).state();
            String created = state.document.addProfile(TIMING, BlendProfileMode.TIME_FACTOR);
            state.document.renameProfile(created, TIMING);
            state.document.setScale(TIMING, ctx.get(BONE), 0.25f);
            state.setSelectedProfile(MASK);
        });
        s.settleMs(300)
                .check("the rig now carries one of each kind", ctx -> {
                    var names = view(ctx).state().document.profileNames();
                    ctx.log("tables = " + names);
                    return names.contains(MASK) && names.contains(TIMING);
                });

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

        boneFilterSteps(s);
        // ⚠️ Before the tab is closed a few lines down — everything after that point in this
        // scenario is about the blueprint editor, and this viewport no longer exists there.
        displayInfoSteps(s);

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
                .screenshot("54_skel_mask_in_abp");

        // ⚠️ And the piece that makes any of it reachable. A blueprint's rig came from its Preview
        // Model, whose skeleton is the CACHE original — never the copy the tables were added to. So
        // the dropdown that is supposed to offer them was structurally always empty, and an author
        // could only type the name and hope. Target Skeleton is Unreal's UAnimBlueprint::TargetSkeleton
        // and is the way to say "author me against my copy".
        s.group("the blueprint can be pointed at the copied rig and then sees its tables", g -> g
                .step("give the blueprint the fox as its preview model", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    ctx.require("the blueprint editor is open", abp != null);
                    String fox = EsUiTest.firstRef(SourceModelResource.INSTANCE, "fox");
                    ctx.require("the fox model is in the library", fox != null);
                    abp.blueprint().setPreviewSource(fox);
                })
                .check("with no override it sees the imported rig, which carries none", ctx -> {
                    var node = layeredNode(ctx);
                    Skeleton rig = node == null ? null : BlendProfileOptions.previewSkeleton(node);
                    ctx.log("default rig = " + (rig == null ? null : rig.profiles().keySet()));
                    return rig != null && rig.profile(MASK) == null;
                })
                .step("point the blueprint at the copy", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    ctx.require("the blueprint editor is open", abp != null);
                    abp.blueprint().setTargetSkeleton(ctx.<IResourcePath>get(COPY).getPathWithType());
                })
                .check("now the mask it named is a table it can actually find", ctx -> {
                    var node = layeredNode(ctx);
                    Skeleton rig = node == null ? null : BlendProfileOptions.previewSkeleton(node);
                    ctx.log("target rig = " + (rig == null ? null : rig.profiles().keySet()));
                    // the same lookup AnimGraphBinding does at bind time, so a name that resolves
                    // here is a name that resolves in the graph
                    return rig != null && rig.profile(MASK) != null;
                })
                // ⚠️ And the viewport has to follow, not just the dropdown. The preview rebuilds on
                // a change of subject, and the subject used to be the model alone — so pointing a
                // blueprint at a copied rig changed which tables were offered and left the preview
                // playing on the cache original, which is where the mask is not.
                .waitUntil("the preview rebuilt onto the copy", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    var driver = abp == null ? null : abp.previewDriver();
                    return driver != null && driver.skeletonRef()
                            .equals(ctx.<IResourcePath>get(COPY).getPathWithType());
                })
                .check("and it is posing on a rig that carries the mask", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    var driver = abp == null ? null : abp.previewDriver();
                    Skeleton posed = driver == null ? null : driver.poseSkeleton();
                    ctx.log("preview is posing on " + (posed == null ? null : posed.profiles().keySet()));
                    // the rig the graph is BOUND to, which is the one whose tables a layer resolves
                    return posed != null && posed.profile(MASK) != null;
                })
                .check("and it survives a save and reload of the blueprint", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    if (abp == null) {
                        return false;
                    }
                    var tag = AnimationBlueprintResource.INSTANCE.serializeBlueprint(abp.blueprint());
                    var reloaded = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag);
                    ctx.log("target skeleton after round trip = " + reloaded.targetSkeleton());
                    return reloaded.targetSkeleton().equals(abp.blueprint().targetSkeleton());
                }))
                .screenshot("55_skel_abp_target");

        // ⚠️ The pane that makes any of this typeable. Bone names and table names are strings in
        // node options resolved only at bind time, so before this an author had no way to see what
        // the rig was called — the names were written from memory and a typo produced a layer that
        // contributes nothing, a graph that compiles clean, and no message at all.
        // ⚠️ Brought to the front first. It shares a window with the Outliner, so it is a tab — and a
        // tab that is not in front does not tick, which is how the first run of this read an empty
        // pane and a null rig.
        s.step("open the Skeleton tab", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    ctx.require("the blueprint editor is open", abp != null);
                    abp.showSkeletonPane();
                })
                .settleMs(400)
                .group("the graph editor lists the rig it is authored against", g -> g
                        .check("the pane found the copy, not the imported original", ctx -> {
                            var rig = skeletonPanel(ctx).rigForTest();
                            ctx.log("pane rig profiles = "
                                    + (rig == null ? null : rig.profiles().keySet()));
                            // the Target Skeleton is the copy, and the copy is the one with the mask
                            return rig != null && rig.profile(MASK) != null;
                        })
                        .check("it lists that rig's bones", ctx -> {
                            var bones = skeletonPanel(ctx).bonesForTest();
                            ctx.log("pane bones = " + bones.size());
                            return bones.contains(ctx.<String>get(BONE))
                                    && bones.contains(ctx.<String>get(OUTSIDE));
                        })
                        .check("and the tables it carries", ctx -> {
                            var names = skeletonPanel(ctx).profilesForTest();
                            ctx.log("pane profiles = " + names);
                            return names.contains(MASK);
                        }))
                .screenshot("56_skel_abp_pane");

        // ⚠️⚠️ The filter here has a measurable job, and this is it. The pane lists every bone above
        // the tables, so on the fox — 25 bones — the mask's row already sat BELOW THE BOTTOM of the
        // pane, which is why the steps further down have to scroll before they can click it. A
        // mixamorig rig has several hundred. Filtering the bones has to bring the tables back into
        // reach, and that is what is asserted: the row is inside the pane, with nothing scrolled.
        EsUiTest.clickPoint(s, "click into the pane's bone filter",
                EsUiTest.at("#es_abp_bone_search"));
        s.settleMs(200)
                .check("it took the keyboard", ctx -> ctx.el("#es_abp_bone_search").isFocused())
                .step("remember where the table row is with every bone listed", ctx -> {
                    var row = ctx.el("#es_abp_profile_" + MASK).bounds();
                    var pane = skeletonPanel(ctx);
                    ctx.log("table row y=" + row.centerY() + " | pane "
                            + pane.getPositionY() + ".."
                            + (pane.getPositionY() + pane.getSizeHeight()));
                })
                .step("type a bone name one character at a time", ctx ->
                        clearAndType(ctx, ctx.get(BONE), c -> ctx.require(
                                "the filter still has the keyboard after '" + c + "'",
                                ctx.el("#es_abp_bone_search").isFocused())))
                .settleMs(400)
                .group("the pane is down to that chain, and its tables are reachable", g -> g
                        .check("the bone is still listed", ctx ->
                                skeletonPanel(ctx).bonesForTest().contains(ctx.<String>get(BONE)))
                        .check("the other limb is gone", ctx ->
                                !skeletonPanel(ctx).bonesForTest().contains(ctx.<String>get(OUTSIDE)))
                        .check("the table row is inside the pane now, with nothing scrolled", ctx -> {
                            var row = ctx.el("#es_abp_profile_" + MASK).bounds();
                            var pane = skeletonPanel(ctx);
                            ctx.log("table row y=" + row.centerY() + " | pane "
                                    + pane.getPositionY() + ".."
                                    + (pane.getPositionY() + pane.getSizeHeight()));
                            return row.centerY() > pane.getPositionY()
                                    && row.centerY() < pane.getPositionY() + pane.getSizeHeight();
                        }))
                .screenshot("61_skel_abp_bone_filter")
                // ⚠️ Cleared, or every later step that drags a bone out of this pane aims at a row
                // the filter removed — and a removed row still answers with bounds.
                .step("clear the filter", ctx -> clearAndType(ctx, "", c -> {
                }))
                .settleMs(400)
                .check("every bone is back", ctx ->
                        skeletonPanel(ctx).bonesForTest().contains(ctx.<String>get(OUTSIDE)));

        // ⚠️⚠️ The row is PRESSED. Everything above reads the pane's lists and asserts what is in
        // them, which is why this shipped broken: clicking a blend mask here was a hard crash —
        // "Cannot add the same child twice" — because the click rebuilt the pane, the rebuild
        // cleared the tree's selection, and the cleared selection re-entered the rebuild. A list
        // whose contents are asserted but whose rows are never clicked is a list nobody has used.
        // ⚠️⚠️ Scrolled to FIRST. The pane lists 25 bones above the tables, so the mask's row sat
        // 55px below the bottom of the pane — and an element outside its scroll view still has
        // bounds, so `count(...) == 1` passed and the click went to whatever was drawn at those
        // coordinates. The assertion below is the guard; without it this step tested nothing at all,
        // which is exactly how a hard crash on clicking a mask reached a release.
        s.step("scroll the Skeleton pane down to the tables",
                ctx -> skeletonPanel(ctx).scrollForTest(1f));
        s.settleMs(300)
                .check("the mask's row is on screen now", ctx -> {
                    var row = ctx.el("#es_abp_profile_" + MASK).bounds();
                    var pane = skeletonPanel(ctx);
                    ctx.log("row y=" + row.centerY()
                            + " | pane y=" + pane.getPositionY() + ".."
                            + (pane.getPositionY() + pane.getSizeHeight()));
                    return row.centerY() > pane.getPositionY()
                            && row.centerY() < pane.getPositionY() + pane.getSizeHeight();
                });
        EsUiTest.clickPoint(s, "click the mask in the Skeleton pane",
                EsUiTest.at("#es_abp_profile_" + MASK));
        s.settleMs(400)
                .group("clicking a table selects it and the pane survives", g -> g
                        .check("the editor is still up — no crash", ctx ->
                                EsUiTest.blueprintView(ctx) != null
                                        && ctx.count("#es_abp_profile_" + MASK) == 1)
                        .check("and that table is the one tinting the bones", ctx -> {
                            var picked = skeletonPanel(ctx).selectedProfileForTest();
                            ctx.log("selected profile = " + picked);
                            return MASK.equals(picked);
                        })
                        .check("the bone list is still there afterwards", ctx ->
                                !skeletonPanel(ctx).bonesForTest().isEmpty()));
        // ⚠️ And it STAYS picked. One click delivers the tree's selection callback twice, so the
        // "click the same table again to turn it off" toggle this used to have turned itself off
        // again within the same click — the table lit up and went out, and picking one looked like
        // it did nothing. Clicking it a second time must leave it exactly where it was.
        EsUiTest.clickPoint(s, "click the same table again",
                EsUiTest.at("#es_abp_profile_" + MASK));
        s.settleMs(400)
                .check("it is still the one tinting the bones, not turned off again", ctx -> {
                    var picked = skeletonPanel(ctx).selectedProfileForTest();
                    ctx.log("after a second click = " + picked);
                    return MASK.equals(picked);
                })
                // ⚠️⚠️ Scrolled back. Left at the bottom, the bone rows the next steps drag FROM are
                // outside the pane — and their bounds then land on the Blueprint tab behind it, so
                // the "drag a bone" gesture picked that tab up and docked it over the graph editor.
                // Every later step then measured a canvas of zero width and failed for a reason
                // that had nothing to do with what it was testing.
                .step("scroll the pane back to the bones",
                        ctx -> skeletonPanel(ctx).scrollForTest(0f))
                .settleMs(300);

        // ⚠️ A real drag, not a call: press on the bone's row in the pane, release over the node.
        // The payload, the canvas hit test and the drop rule are three separate pieces and only a
        // gesture crosses all three — which is what "drag a bone onto the node" means.
        s.group("a bone dragged from the pane lands on the node", g -> g
                .step("put the node back in branch filter mode", ctx -> {
                    var node = layeredNode(ctx);
                    ctx.require("the layered node is still there", node != null);
                    if (node.getNodeModel() instanceof com.lowdragmc.lowdraglib2.nodegraphtookit
                            .model.node.NodeModel model) {
                        ESGameTestHelpers.setOption(model, "blendMode",
                                LayeredBlendPerBoneEditorNode.MODE_BRANCH_FILTER);
                    }
                })
                .check("it starts with no bones", ctx -> {
                    var node = layeredNode(ctx);
                    return node != null && node.filterRef(0).isEmpty();
                }));
        // ⚠️ Onto the LAYER'S OWN HEADER. It used to be the node's body: the graph view hit-tested
        // the node rectangle and applied the drop to layer 0 whatever was under the cursor. Every
        // target is a visible control that knows which layer it is now, and there is no node-wide
        // drop left to guess with.
        // ⚠️⚠️ SELECTED, or there are no rows to drop onto. A node's option rows live in the graph
        // inspector and are put there by `NodeElement.onSelectionInspect` — so they exist only while
        // that node is the selection. Everything since the layer-list section selected something
        // else (a bone, a table, a transition), which is why this read zero of every id and looked
        // like "the branch filter mode did not come back".
        s.step("select the node, which is what puts its rows in the inspector", ctx -> {
            ABPEditorView abp = EsUiTest.blueprintView(ctx);
            ctx.require("the blueprint editor is open", abp != null);
            var view = abp.graphEditor().getCurrentView();
            var node = layeredNode(ctx);
            ctx.require("the layered node is still there", node != null);
            view.clearAllSelected();
            view.addSelected(node.getNodeModel());
        }).settleMs(400)
                .step("bring the node into view for the drop", ctx -> placeLayeredNode(ctx, 30f, 90f))
                .settleMs(400)
                // ⚠️ And correct it. The first placement converts a screen point through the
                // canvas's CURRENT transform, and the canvas has been panned by every drag since —
                // measured once, the node landed at y = -33, entirely above the viewport, where
                // LDLib2 builds none of its option rows. So the node is measured and nudged by
                // whatever the first pass was out by, which is transform-independent.
                .step("correct it by where it actually landed", ctx -> placeLayeredNode(ctx, 30f, 90f))
                .settleMs(400);
        s.check("the layer's bone list is on screen to drop onto", ctx -> {
            ABPEditorView abp = EsUiTest.blueprintView(ctx);
            var canvas = abp == null ? null : abp.graphEditor().getCurrentView();
            var element = canvas == null ? null
                    : canvas.getModelElements().get(layeredNode(ctx).getNodeModel());
            // ⚠️ The node's own position is logged with the counts: rows of zero mean "the node is
            // off the top of the canvas", not "the mode is wrong", and the two read identically
            // from the counts alone.
            ctx.log("headers=" + ctx.count("#es_bones_header")
                    + " adds=" + ctx.count("#es_bones_add")
                    + " bones=" + ctx.count("#es_branch_bone")
                    + " mode=" + layeredNode(ctx).usesBlendMasks()
                    + " node=" + (element == null ? "none"
                        : element.getPositionX() + "," + element.getPositionY()));
            return ctx.count("#es_bones_header") >= 1;
        });
        EsUiTest.drag(s, "drag a bone onto layer 0's header",
                ctx -> paneBone(ctx, ctx.get(BONE)),
                ctx -> centreOf(ctx, "#es_bones_header", 0));
        s.settleMs(400)
                .check("the bone is on layer 0 of its branch filter", ctx -> {
                    var node = layeredNode(ctx);
                    String filter = node == null ? null : node.filterRef(0);
                    ctx.log("layer 0 filter = " + filter);
                    return filter != null && filter.contains(ctx.<String>get(BONE));
                })
                .screenshot("57_skel_abp_dropped");

        // ⚠️⚠️ That the check RUNS. The gametests drive RigValidation directly, which says nothing
        // about whether anything calls it — and a validator nobody calls is exactly as useful as no
        // validator. The rig only resolves where the asset library does, so this is the one place it
        // can be asserted end to end: write a bone the rig does not have, re-run the graph's own
        // diagnostics, and read the bar.
        s.group("the diagnostics bar says when a bone is not on the rig", g -> g
                .step("name a bone this rig has never heard of", ctx -> {
                    var node = layeredNode(ctx);
                    ctx.require("the layered node is still there", node != null);
                    if (node.getNodeModel() instanceof com.lowdragmc.lowdraglib2.nodegraphtookit
                            .model.node.NodeModel model) {
                        ESGameTestHelpers.setOption(model, "filters", "not_a_bone:0");
                    }
                })
                .check("the graph warns about it, naming the bone", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    ctx.require("the blueprint editor is open", abp != null);
                    var logger = new com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger();
                    abp.blueprint().mainGraph().onGraphChanged(logger);
                    var texts = logger.getEntries().stream()
                            .map(entry -> entry.message().getString()).toList();
                    ctx.log("diagnostics = " + texts);
                    return texts.stream().anyMatch(text -> text.contains("not_a_bone"));
                })
                .step("put a real bone back", ctx -> {
                    var node = layeredNode(ctx);
                    if (node != null && node.getNodeModel() instanceof com.lowdragmc.lowdraglib2
                            .nodegraphtookit.model.node.NodeModel model) {
                        ESGameTestHelpers.setOption(model, "filters",
                                ctx.<String>get(BONE) + ":0");
                    }
                })
                .check("and then says nothing about bones", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    if (abp == null) {
                        return false;
                    }
                    var logger = new com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger();
                    abp.blueprint().mainGraph().onGraphChanged(logger);
                    // the control: without it, a check that fires on every graph would pass above
                    return logger.getEntries().stream()
                            .noneMatch(entry -> entry.message().getString().contains("not a bone")
                                    || entry.message().getString().contains("does not have"));
                }));

        layerListSteps(s);
        transitionProfileSteps(s);
        clipRigWarningSteps(s);
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /**
     * <b>Display Info in this viewport</b> — Persona's Mesh Info, off a View button this editor did
     * not have at all until it was one of the three that had to carry it.
     *
     * <p>The counting is proven in {@code es_clip_authoring} §8. What is asserted here is that this
     * editor has the button, that it drives this viewport's readout, and that the readout is about
     * the rig on screen — this is the one preview whose body and whose document are routinely two
     * different rigs, so "which one does it count" is a real question here and nowhere else.
     */
    private static void displayInfoSteps(ScenarioBuilder s) {
        s.group("the skeleton viewport says what it is drawing", g -> {
            // saved setting: forced off rather than assumed off — see es_clip_authoring §8
            g.step("make sure it starts off", ctx -> com.lowdragmc.entitystudio.gui.editor.EditorPrefs
                            .setFlag(com.lowdragmc.entitystudio.gui.editor.EditorPrefs.SHOW_STATS, false))
                    .settleMs(400)
                    // the corner is a viewport, not a blank: measured with it off, so what is
                    // asserted below is what the readout ADDS — see es_clip_authoring §8
                    .step("count the corner while it is off", ctx -> {
                        int off = statsPixels(ctx);
                        ctx.put(STATS_PIXELS_OFF, off);
                        ctx.log("light pixels in the corner with it off: " + off);
                    });
            EsUiTest.pickViewOption(g, "turn Display Info on", "#es_skeleton_view_options", "Display Info");
            g.settleMs(600)
                    .check("it is drawn, and it counts the body on screen", ctx -> {
                        var lines = statsOverlay(ctx).lines();
                        int on = statsPixels(ctx);
                        int off = ctx.get(STATS_PIXELS_OFF);
                        ctx.put(STATS_PIXELS_ON, on);
                        var shown = view(ctx).preview().previewedSkeleton();
                        ctx.log(String.join("  |  ", lines) + "; light pixels " + off + " -> " + on
                                + ", previewed rig "
                                + (shown == null ? "none" : shown.jointCount() + " joints")
                                + ", edited rig " + skeleton(ctx).jointCount() + " joints");
                        ctx.require("the skeleton preview resolved a rig", shown != null);
                        return on > off + 60 && on > off * 1.3f
                                && !lines.get(1).startsWith("0 tris")
                                && lines.get(2).endsWith(shown.jointCount() + " bones");
                    })
                    .screenshot("80_skeleton_display_info");
            EsUiTest.pickViewOption(g, "turn Display Info off again", "#es_skeleton_view_options", "Display Info");
            g.settleMs(600)
                    .check("and the corner goes back to being the viewport", ctx -> {
                        int now = statsPixels(ctx);
                        int off = ctx.get(STATS_PIXELS_OFF);
                        int on = ctx.get(STATS_PIXELS_ON);
                        ctx.log("light pixels after switching it off: " + now
                                + " (off " + off + ", on " + on + ")");
                        return now < off + (on - off) / 3;
                    });
        });
    }

    /**
     * ⚠️ <b>The bone filter, in both trees.</b>
     *
     * <p>Both open fully expanded on purpose, which is right at the fox's 25 bones and wrong at the
     * several hundred a {@code mixamorig_*} or Rigify rig carries. It was already visible at 25: the
     * table list in the blueprint's Skeleton pane sat below the bottom of the pane, which is why the
     * steps further down have to scroll before they can click a table.
     *
     * <p>⚠️ Asserted on the ROWS the tree actually built ({@code bonesForTest} reads the tree, not the
     * document) and <b>between keystrokes</b>: the blueprint pane rebuilds itself from a signature,
     * and putting the query in that signature tears the field down on every character — the same bug
     * that made every field in the details pane unusable once already.
     */
    private static void boneFilterSteps(ScenarioBuilder s) {
        s.step("remember the whole bone list", ctx ->
                        ctx.put(ALL_BONES, view(ctx).boneTree().bonesForTest()))
                .check("the rig is worth filtering", ctx ->
                        ctx.<java.util.List<String>>get(ALL_BONES).size() > 4);
        EsUiTest.clickPoint(s, "click into the bone filter", EsUiTest.at("#es_skeleton_bone_search"));
        s.settleMs(200)
                .check("the filter took the keyboard", ctx ->
                        ctx.el("#es_skeleton_bone_search").isFocused())
                .step("type the selected bone's name, one character at a time", ctx ->
                        clearAndType(ctx, ctx.get(BONE), c -> ctx.require(
                                "the filter still has the keyboard after '" + c + "'",
                                ctx.el("#es_skeleton_bone_search").isFocused())))
                .settleMs(400)
                .group("the tree is down to that bone and the chain above it", g -> g
                        .check("it still lists the bone", ctx -> {
                            var rows = view(ctx).boneTree().bonesForTest();
                            ctx.log("filtered rows = " + rows);
                            return rows.contains(ctx.<String>get(BONE));
                        })
                        .check("it dropped the bone on the other limb", ctx ->
                                !view(ctx).boneTree().bonesForTest().contains(ctx.<String>get(OUTSIDE)))
                        .check("and it is genuinely shorter than the whole rig", ctx ->
                                view(ctx).boneTree().bonesForTest().size()
                                        < ctx.<java.util.List<String>>get(ALL_BONES).size())
                        // ⚠️ The ancestors, which is what keeps a match readable: a filtered tree
                        // that dropped the parents would be a flat list of names with no rig in it.
                        .check("the chain above it is still there", ctx -> {
                            var rows = view(ctx).boneTree().bonesForTest();
                            return rows.size() > 1;
                        }))
                .screenshot("60_skel_bone_filter");

        s.step("clear the filter", ctx ->
                        clearAndType(ctx, "", c -> {
                        }))
                .settleMs(400)
                .check("the whole rig is back", ctx ->
                        view(ctx).boneTree().bonesForTest().equals(ctx.get(ALL_BONES)));
    }

    /**
     * ⚠️⚠️ <b>The other thing on this rig a graph can name: a transition's per-bone blend profile.</b>
     *
     * <p>Unreal's per-bone transition. It reads a <b>Time Factor</b> table where a layer reads a
     * <b>Blend Mask</b>, and the two are only ever told apart by that kind — a mask used as a
     * transition profile gives every bone it does not name "no time at all" rather than zero weight,
     * so the character still poses, plausibly and wrongly. It reads as a broken transition, never as
     * the wrong table.
     *
     * <p>Every test of this until now wrote the option with {@code setOption}. That covers the
     * front-end seam and nothing about the pane an author actually uses: the inspector that opens
     * when a transition is selected on the state machine canvas.
     */
    private static void transitionProfileSteps(ScenarioBuilder s) {
        s.step("add a state machine with a transition to this blueprint",
                        EsFixtures::addStateMachineToOpenBlueprint)
                .settleMs(600)
                .step("dive into it", ctx -> {
                    ABPEditorView view = EsUiTest.blueprintView(ctx);
                    ctx.require("a blueprint editor is open", view != null);
                    for (var node : view.blueprint().mainGraph().graphModel.getNodeModels()) {
                        if (node instanceof com.lowdragmc.entitystudio.gui.editor.animgraph
                                .StateMachineNodeModel smNode) {
                            view.graphEditor().enterSubgraph(smNode);
                            return;
                        }
                    }
                    throw new IllegalStateException("no state machine node found");
                })
                .waitUntil("the state machine canvas is up", ctx -> stateMachineCanvas(ctx) != null)
                .settleMs(600);

        EsUiTest.clickPoint(s, "select the transition", ctx -> {
            var canvas = stateMachineCanvas(ctx);
            ctx.require("there is a canvas", canvas != null);
            var markers = canvas.markerScreenPositions();
            ctx.require("there is a transition marker to click", !markers.isEmpty());
            return new float[]{markers.getFirst().x, markers.getFirst().y};
        });
        s.settleMs(500)
                .group("its inspector offers the rig's TRANSITION tables and no others", g -> g
                        .check("the transition is selected", ctx ->
                                stateMachineCanvas(ctx) != null
                                        && stateMachineCanvas(ctx).hasSelection())
                        .check("the Blend Profile picker is there", ctx ->
                                ctx.count("#es_transition_blend_profile") == 1)
                        // ⚠️ The CONTENTS, not just that a dropdown exists. Offering the mask here
                        // is the mistake this kind exists to prevent, and a picker that offered
                        // everything would look identical until a character started snapping.
                        .check("it lists the Time Factor table", ctx ->
                                transitionProfileOptions(ctx).contains(TIMING))
                        .check("and NOT the Blend Mask", ctx -> {
                            var options = transitionProfileOptions(ctx);
                            ctx.log("transition profile options = " + options);
                            return !options.contains(MASK);
                        }));

        // ⚠️ Dropped from the Skeleton pane, which is the gesture that pane exists for — and the
        // refusal below is the half that matters: a mask dropped here would be taken silently by a
        // picker that only asked "is this a profile".
        s.step("scroll the pane to the tables", ctx -> skeletonPanel(ctx).scrollForTest(1f))
                .settleMs(300);
        // ⚠️⚠️ The picker has to be REACHABLE, not merely present. An element scrolled out of its
        // panel still has bounds, so a drop aimed at one lands on the canvas behind and does
        // nothing at all — which is exactly how this scenario failed when the transition inspector
        // grew: "the option holds it" went red and blamed the option. The hit test is what tells
        // the two apart, and it is why this is asserted before the drag rather than after it.
        s.check("the picker is the thing at that point, not something in front of it", ctx -> {
            float[] at = centreOf(ctx, "#es_transition_blend_profile", 0);
            var hit = ctx.requireUI().hitTestAtScreen(at[0], at[1]);
            var picker = ctx.el("#es_transition_blend_profile").element();
            ctx.log("hit = " + (hit == null ? "null" : hit.getClass().getSimpleName() + "#" + hit.getId()));
            for (var e = hit; e != null; e = e.getParent()) {
                if (e == picker) {
                    return true;
                }
            }
            return false;
        });
        EsUiTest.drag(s, "drag the Time Factor table onto the transition's picker",
                ctx -> paneProfile(ctx, TIMING),
                ctx -> centreOf(ctx, "#es_transition_blend_profile", 0));
        s.settleMs(500)
                .group("the transition took it, and says so", g -> g
                        .check("the option holds it", ctx -> {
                            String named = transitionProfile(ctx);
                            ctx.log("transition blendProfile = " + named);
                            return TIMING.equals(named);
                        })
                        // ⚠️⚠️ And what the BOX READS. These are two different claims and only the
                        // first one used to be made: the drop wrote the option and never told the
                        // widget, so the dropdown went on saying "None" while the transition really
                        // did have a profile. A test that only reads the model is blind to exactly
                        // the half an author can see, and this one was — it passed while the pane
                        // showed nothing at all.
                        .check("and the dropdown shows it instead of None", ctx -> {
                            Object shown = ctx.el("#es_transition_blend_profile").value();
                            ctx.log("dropdown reads = " + shown);
                            return TIMING.equals(String.valueOf(shown));
                        }))
                .screenshot("59_skel_transition_profile");

        EsUiTest.drag(s, "drag the Blend Mask onto the same picker",
                ctx -> paneProfile(ctx, MASK),
                ctx -> centreOf(ctx, "#es_transition_blend_profile", 0));
        s.settleMs(500)
                .check("it was refused, and what was there is untouched", ctx -> {
                    String named = transitionProfile(ctx);
                    ctx.log("after dropping the mask = " + named);
                    return TIMING.equals(named);
                });
    }

    /**
     * ⚠️⚠️ <b>A clip from another rig is now said out loud instead of animating nothing.</b>
     *
     * <p>The quietest failure the animation system has: a clip's track joints are resolved by name
     * and the ones that do not resolve are <b>skipped</b>, so a clip authored on a different rig
     * binds "successfully", moves not one bone, and the character stands in its bind pose with no
     * message anywhere. The binding did record a diagnostic per missing joint — and nothing in the
     * editor had ever read {@code diagnostics()}.
     *
     * <p>⚠️ This is here rather than only in the game tests because the game test hands the check a
     * <b>fake clip resolver</b>. The one line that says which resource a clip reference resolves
     * through is only exercised here; pointed at the wrong resource type it would resolve nothing,
     * warn about nothing, and leave every game test green.
     *
     * <p>⚠️ And it is <b>last</b>: the warning it produces would fail the earlier step that asserts
     * the bar has stopped talking about bones.
     */
    private static void clipRigWarningSteps(ScenarioBuilder s) {
        s.step("find a clip this rig has no bones for", ctx -> {
            ABPEditorView abp = EsUiTest.blueprintView(ctx);
            ctx.require("the blueprint editor is open", abp != null);
            Skeleton rig = com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig
                    .of(abp.blueprint());
            ctx.require("the blueprint has a rig to check against", rig != null);
            for (var entry : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup
                    .listRefs(com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE)) {
                var clip = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.findByRef(
                        com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE,
                        entry.getKey());
                if (clip == null || clip.trackCount() == 0) {
                    continue;
                }
                boolean any = false;
                for (int i = 0; i < clip.trackCount() && !any; i++) {
                    any = rig.indexOf(clip.track(i).jointName()) >= 0;
                }
                if (!any) {
                    ctx.log("foreign clip = " + entry.getValue() + " (" + clip.trackCount()
                            + " tracks, none on this rig)");
                    ctx.put(FOREIGN_CLIP, entry.getKey());
                    return;
                }
            }
            // ⚠️ Loud, not skipped. A library where every clip happens to fit this rig would make
            // this step pass while testing nothing at all.
            throw new IllegalStateException("no clip in the library is foreign to this rig");
        });
        s.step("put a Sequence Player on it into the main graph", ctx -> {
            ABPEditorView abp = EsUiTest.blueprintView(ctx);
            var model = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl)
                    abp.blueprint().mainGraph().graphModel;
            var node = ESGameTestHelpers.addNode(model,
                    com.lowdragmc.entitystudio.gui.editor.animgraph.nodes
                            .SequencePlayerEditorNode.class);
            ESGameTestHelpers.setOption(node, "clip", ctx.<String>get(FOREIGN_CLIP));
        });
        s.settleMs(400)
                .check("the graph warns that the clip animates nothing on this rig", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    ctx.require("the blueprint editor is open", abp != null);
                    var logger = new com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger();
                    abp.blueprint().mainGraph().onGraphChanged(logger);
                    var texts = logger.getEntries().stream()
                            .map(entry -> entry.message().getString()).toList();
                    ctx.log("diagnostics = " + texts);
                    return texts.stream().anyMatch(text -> text.contains("NOTHING"));
                })
                .screenshot("62_skel_foreign_clip");
    }

    @Nullable
    private static com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineCanvas
            stateMachineCanvas(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        return view != null && view.graphEditor().getCurrentView()
                instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView graphView
                ? graphView.stateMachineCanvas() : null;
    }

    /** What the transition's Blend Profile picker offers — its contents, not just its existence. */
    private static java.util.List<String> transitionProfileOptions(TestContext ctx) {
        var selector = ctx.el("#es_transition_blend_profile")
                .as(com.lowdragmc.lowdraglib2.gui.ui.elements.Selector.class);
        return selector == null ? java.util.List.of()
                : selector.getCandidates().stream().map(String::valueOf).toList();
    }

    /** The blend profile the transition names, read off the rule's Result node. */
    @Nullable
    private static String transitionProfile(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        return view == null ? null : ruleProfileIn(view.blueprint().mainGraph().graphModel);
    }

    @Nullable
    private static String ruleProfileIn(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel graph) {
        for (var node : graph.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode()
                    instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.nodes
                            .RuleResultEditorNode result) {
                String named = result.readStringOption("blendProfile", "");
                if (!named.isEmpty()) {
                    return named;
                }
            }
        }
        var nested = graph.getLocalSubGraphs();
        if (nested != null) {
            for (var sub : nested) {
                String found = ruleProfileIn(sub);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** The centre of a table's row in the Skeleton pane, having checked it is inside the pane. */
    private static float[] paneProfile(TestContext ctx, String profile) {
        var bounds = ctx.el("#es_abp_profile_" + profile).bounds();
        var pane = skeletonPanel(ctx);
        ctx.require("the table row is inside the Skeleton pane: " + profile,
                bounds.centerY() > pane.getPositionY()
                        && bounds.centerY() < pane.getPositionY() + pane.getSizeHeight());
        return new float[]{bounds.centerX(), bounds.centerY()};
    }

    /**
     * ⚠️ <b>The layer list, pressed rather than called.</b>
     *
     * <p>The game tests prove what adding, removing and re-ordering a layer do to the pins and to
     * the wires; not one of them touches a button. What only a gesture can show is that the buttons
     * are there at all, that they are wired to those operations, and that a row's bone field can be
     * typed into and dropped on — which is the whole reason the list stopped being a number in a
     * field.
     *
     * <p>These ids are on the node's own body, because {@code showInInspectorOnly()} is declared but
     * not implemented in this LDLib2. When it is, the same controls move to the Inspector and this
     * will need the pane open; the ids do not change.
     */
    private static void layerListSteps(ScenarioBuilder s) {
        // ⚠️⚠️ The node has to be brought into the visible canvas FIRST, and this is not tidying up.
        // It was added at the graph's origin and the view is not there, so it was drawn nowhere —
        // while its option elements still existed in the UI tree with bounds off-screen. Every
        // `count("#...") == 1` passed, and the click that followed went to whatever happened to be
        // drawn at those coordinates (the bone tree, as it turned out) and did nothing. The check
        // below is the guard: a button outside the canvas is a step that tests nothing.
        s.step("wire the node up and bring it into the visible canvas", ctx -> {
            ABPEditorView abp = EsUiTest.blueprintView(ctx);
            ctx.require("the blueprint editor is open", abp != null);
            var view = abp.graphEditor().getCurrentView();
            var node = layeredNode(ctx);
            ctx.require("the layered node is still there", node != null);
            // ⚠️ Wired to the output, and not for realism: an unreachable node makes the graph's
            // diagnostics bar expand into a panel across the lower half of the canvas, and the
            // node's own controls go behind it. A click still resolves to bounds, so the step that
            // followed pressed the warning panel and reported nothing wrong.
            var model = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl)
                    abp.graphEditor().getCurrentView().getGraph().graphModel;
            var output = outputNode(ctx);
            if (output != null && node.getNodeModel()
                    instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel nm) {
                ESGameTestHelpers.wire(model, nm, "pose", output, "result");
            }
            var container = view.getContentViewContainer();
            // the same screen -> canvas transform the editor uses to place a node under the cursor
            var target = container.worldToLocalLayoutOffset(new org.joml.Vector2f(
                    view.getPositionX() + 30f, view.getPositionY() + 90f));
            node.getNodeModel().setPosition(target);
        });
        s.settleMs(400)
                .check("its + button is inside the canvas now, not off-screen", ctx -> {
                    ABPEditorView abp = EsUiTest.blueprintView(ctx);
                    var view = abp.graphEditor().getCurrentView();
                    var button = ctx.el("#es_layer_add").bounds();
                    ctx.log("button at " + button.centerX() + "," + button.centerY()
                            + " canvas x " + view.getPositionX() + ".."
                            + (view.getPositionX() + view.getSizeWidth())
                            + " y " + view.getPositionY() + ".."
                            + (view.getPositionY() + view.getSizeHeight()));
                    return button.centerX() > view.getPositionX()
                            && button.centerX() < view.getPositionX() + view.getSizeWidth()
                            && button.centerY() > view.getPositionY()
                            && button.centerY() < view.getPositionY() + view.getSizeHeight();
                });

        s.group("the layers are a list with buttons, not a count", g -> g
                .check("one layer, one bone row", ctx -> {
                    var node = layeredNode(ctx);
                    ctx.log("layers = " + (node == null ? -1 : node.layerCount())
                            + ", bone rows = " + ctx.count("#es_branch_bone"));
                    return node != null && node.layerCount() == 1
                            && ctx.count("#es_branch_bone") == 1;
                })
                .check("and no field to type a layer count into", ctx ->
                        ctx.count("#es_layer_add") == 1));

        clickControl(s, "press + on the layer list", "#es_layer_add", 0);
        s.settleMs(500)
                .group("a second layer arrived, with a pin pair of its own", g -> g
                        .check("the node says two", ctx -> {
                            var node = layeredNode(ctx);
                            var graphView = EsUiTest.blueprintView(ctx).graphEditor().getCurrentView();
                            ctx.log("layers=" + (node == null ? -1 : node.layerCount())
                                    + " addButtons=" + ctx.count("#es_layer_add")
                                    + " boneRows=" + ctx.count("#es_branch_bone")
                                    + " removeButtons=" + ctx.count("#es_layer_remove")
                                    // the node has to still be selected: the inspector is only on
                                    // screen while it is, so losing it is how a missed click shows
                                    + " selected=" + (node != null && graphView.isSelected(node.getNodeModel())));
                            return node != null && node.layerCount() == 2;
                        })
                        // ⚠️ The pin, not just the option. Adding a layer that the ports do not
                        // follow is the state the old int option was permanently in: nothing
                        // re-defines a node when an option value changes, so typing 2 left the node
                        // with one pin pair until the graph was next opened.
                        .check("and the node grew a Blend 1 pin", ctx -> {
                            var node = layeredNode(ctx);
                            if (node == null || !(node.getNodeModel() instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel model)) {
                                return false;
                            }
                            ctx.log("input ports = " + model.getInputsById().keySet());
                            return model.getInputsById().containsKey("blend1");
                        })
                        .check("and the pane draws a bone list for each layer", ctx ->
                                ctx.count("#es_bones_add") == 2));

        clickControl(s, "press + on the second layer's bones", "#es_bones_add", 1);
        // ⚠️⚠️ That the row is still there AFTER a settle. The list re-reads itself from the packed
        // option every frame, so a row that option could not hold appeared and was swept away again
        // before anything could be typed in it — which is what this button used to do: visibly
        // nothing. An assertion taken in the same frame as the click would have passed.
        s.settleMs(500)
                .check("the new bone row survived being stored and read back", ctx -> {
                    ctx.log("bone rows = " + ctx.count("#es_branch_bone"));
                    return ctx.count("#es_branch_bone") == 2;
                });

        clickControl(s, "click into the new bone field", "#es_branch_bone", 1);
        s.settleMs(200)
                .check("the field took the keyboard", ctx ->
                        ctx.query("#es_branch_bone").nth(1).one().isFocused())
                // ⚠️ Between characters. Each one commits the whole layer list, and committing used
                // to re-define the node — which rebuilds its element, and with it the field being
                // typed in. Asserting only the final value passes on a field replaced five times.
                .step("type a bone name one character at a time", ctx ->
                        clearAndType(ctx, "q_bone", c -> ctx.require(
                                "the field still has the keyboard after '" + c + "'",
                                ctx.query("#es_branch_bone").nth(1).one().isFocused())))
                .settleMs(300)
                .group("what was typed went to the layer it was typed in", g -> g
                        .check("layer 1 has it", ctx -> {
                            var node = layeredNode(ctx);
                            ctx.log("layer0=" + node.filterRef(0) + " layer1=" + node.filterRef(1));
                            return node.filterRef(1).contains("q_bone");
                        })
                        .check("and layer 0 does not", ctx ->
                                !layeredNode(ctx).filterRef(0).contains("q_bone")));

        // ⚠️ Onto the FIELD, which is the drop target now. The version before this one had no field
        // at all: a row could only be made by dropping onto the list's empty space, so there was
        // nowhere to type, a typo could not be corrected, and a blueprint whose rig had not resolved
        // could not be given a filter at all.
        // ⚠️⚠️ Aimed at the second layer's DEPTH box, which is the exact control that produced the
        // worst bug this node has had: it took no drop of its own, so the release fell through to
        // the graph view, which hit-tested the node rectangle and appended the bone to LAYER 0 —
        // a layer the cursor was nowhere near, silently. The whole row is the target now, and the
        // second half of this check is the part that would have caught it.
        s.step("keep that row on screen for the drop",
                ctx -> revealOnCanvas(ctx, "#es_branch_depth", 1)).settleMs(250);
        s.check("the depth box is on the canvas", ctx -> onCanvas(ctx, "#es_branch_depth", 1))
                .step("remember what layer 0 says", ctx ->
                        ctx.put(FILTER_BEFORE, layeredNode(ctx).filterRef(0)));
        EsUiTest.drag(s, "drag a bone onto the second layer's DEPTH box",
                ctx -> paneBone(ctx, ctx.get(OUTSIDE)),
                ctx -> centreOf(ctx, "#es_branch_depth", 1));
        s.settleMs(400)
                .group("it landed on the row it was dropped on", g -> g
                        .check("layer 1's bone was replaced", ctx -> {
                            var node = layeredNode(ctx);
                            ctx.log("layer0 = " + node.filterRef(0)
                                    + " | layer1 = " + node.filterRef(1));
                            return node.filterRef(1).contains(ctx.<String>get(OUTSIDE))
                                    && !node.filterRef(1).contains("q_bone");
                        })
                        .check("and LAYER 0 IS UNTOUCHED — no bone appeared in it", ctx ->
                                layeredNode(ctx).filterRef(0)
                                        .equals(ctx.<String>get(FILTER_BEFORE))))
                .screenshot("58_skel_abp_layers");

        // the − button only exists while a row is selected, and a click inside the row selects it
        clickControl(s, "select the second layer", "#es_branch_bone", 1);
        clickControl(s, "press − to remove it", "#es_layer_remove", 0);
        s.settleMs(500)
                .group("the layer and its pin pair are both gone", g -> g
                        .check("one layer again", ctx -> layeredNode(ctx).layerCount() == 1)
                        .check("and no Blend 1 pin", ctx -> {
                            var node = layeredNode(ctx);
                            return node.getNodeModel() instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel model
                                    && !model.getInputsById().containsKey("blend1");
                        })
                        .check("and the layer that stayed kept its bones", ctx ->
                                !layeredNode(ctx).filterRef(0).isEmpty()));
    }

    /**
     * The centre of a bone's row in the Skeleton pane, <b>having checked it is inside the pane</b>.
     *
     * <p>⚠️ The pane scrolls and its rows do not stop existing when they leave it, so a row that is
     * scrolled away still answers with bounds — bounds that land on whatever is drawn there instead.
     * Grabbing one of those started a drag on the Blueprint tab behind the pane and re-docked it
     * over the graph editor; nothing failed until four steps later, somewhere else entirely.
     */
    private static float[] paneBone(TestContext ctx, String bone) {
        var bounds = ctx.el("#es_abp_bone_" + bone).bounds();
        var pane = skeletonPanel(ctx);
        ctx.require("the bone row '" + bone + "' is inside the Skeleton pane (y=" + bounds.centerY()
                        + " of " + pane.getPositionY() + ".."
                        + (pane.getPositionY() + pane.getSizeHeight()) + ")",
                bounds.centerY() > pane.getPositionY()
                        && bounds.centerY() < pane.getPositionY() + pane.getSizeHeight());
        return new float[]{bounds.centerX(), bounds.centerY()};
    }

    /** The centre of the nth match — the rows repeat, so they are addressed by index. */
    private static float[] centreOf(TestContext ctx, String selector, int index) {
        var bounds = ctx.query(selector).nth(index).one().bounds();
        return new float[]{bounds.centerX(), bounds.centerY()};
    }

    /**
     * Clicks a control on the node, having first slid the node so the control is actually on screen
     * and then <b>checked that it is</b>.
     *
     * <p>⚠️ Both halves matter. A node carrying a layer list is taller than the canvas, so its lower
     * controls sit outside the viewport — and an element outside the viewport still has bounds, so
     * {@code count(...) == 1} passes, the click resolves to a point over the bone tree, and the step
     * reports success having pressed something else entirely. That happened twice while writing
     * this: once with the whole node off-screen, once with only its second layer off the bottom.
     */
    private static void clickControl(ScenarioBuilder s, String label, String selector, int index) {
        float[] at = new float[2];
        s.step(label + " :reveal", ctx -> revealOnCanvas(ctx, selector, index))
                .settleMs(250)
                .waitUntil(label + " :scrolled into view", ctx -> scrollIntoPanel(ctx, selector, index))
                .settleMs(150)
                .check(label + " :is on the canvas", ctx -> onCanvas(ctx, selector, index))
                .step(label + " :hover", ctx -> {
                    System.arraycopy(centreOf(ctx, selector, index), 0, at, 0, 2);
                    ctx.input().moveTo(at[0], at[1]);
                })
                .settleMs(150)
                // ⚠️ That the cursor reached it, not that it exists. A control inside the graph's
                // floating inspector can be laid out and drawn below the panel's fold: it still has
                // bounds, a click at those bounds passes through to the canvas underneath, and the
                // canvas answers by clearing the selection — which takes the panel away. Without
                // this the next assertion reports the edit "did nothing" and says nothing about why.
                .check(label + " :the cursor is on it", ctx -> {
                    var control = ctx.query(selector).nth(index).one();
                    if (control.isHovered()) {
                        return true;
                    }
                    ctx.log("the cursor at " + at[0] + "," + at[1] + " is on " + hoveredPath(ctx)
                            + " instead of " + selector + " at " + control.bounds());
                    return false;
                })
                .step(label, ctx -> {
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                });
    }

    /**
     * Wheels the panel a control lives in until the control is inside it. One notch per call, so a
     * {@code waitUntil} gives the layout a frame to catch up between them.
     *
     * <p>⚠️ The graph's inspector is a small floating panel with a scroller, and a node with several
     * options puts its lower rows <b>past the fold</b>: laid out, clipped, and still answering with
     * bounds. A click at those bounds goes to the canvas underneath, which clears the selection and
     * takes the panel away with it — the edit silently does not happen. This is also why
     * {@code ScrollerView#scrollToChild} is no use here: it only takes its own direct children, and
     * the control is several levels down inside one of them.
     *
     * @return true once the control is fully inside every clipping ancestor
     */
    private static boolean scrollIntoPanel(TestContext ctx, String selector, int index) {
        UIElement control = ctx.query(selector).nth(index).one().element();
        UIElement clip = null;
        for (UIElement up = control.getParent(); up != null; up = up.getParent()) {
            if (!up.getStyle().overflowVisible()) {
                clip = up;
                break;
            }
        }
        if (clip == null) {
            return true;
        }
        float top = control.getPositionY();
        float bottom = top + control.getSizeHeight();
        float viewTop = clip.getContentY();
        float viewBottom = viewTop + clip.getContentHeight();
        if (top >= viewTop && bottom <= viewBottom) {
            return true;
        }
        ctx.input().scroll(clip.getContentX() + clip.getContentWidth() / 2f,
                clip.getContentY() + clip.getContentHeight() / 2f,
                bottom > viewBottom ? -1 : 1);
        return false;
    }

    /** What the mouse is actually over, as a path — the useful half of a missed click. */
    private static String hoveredPath(TestContext ctx) {
        return describe(ctx.requireUI().getLastHoveredElement());
    }

    /** Slides the node until the nth match of {@code selector} is inside the canvas viewport. */
    /** An element and its ancestors, for a log line. */
    private static String describe(@Nullable UIElement element) {
        if (element == null) {
            return "nothing";
        }
        StringBuilder out = new StringBuilder();
        for (UIElement up = element; up != null; up = up.getParent()) {
            out.insert(0, "/" + up.getClass().getSimpleName() + (up.getId() == null ? "" : "#" + up.getId()));
        }
        return out.toString();
    }

    private static void revealOnCanvas(TestContext ctx, String selector, int index) {
        ABPEditorView abp = EsUiTest.blueprintView(ctx);
        ctx.require("the blueprint editor is open", abp != null);
        var view = abp.graphEditor().getCurrentView();
        var node = layeredNode(ctx);
        ctx.require("the layered node is still there", node != null);
        var bounds = ctx.query(selector).nth(index).one().bounds();
        float minX = view.getPositionX() + 24f;
        float maxX = view.getPositionX() + view.getSizeWidth() - 24f;
        float minY = view.getPositionY() + 40f;
        float maxY = view.getPositionY() + view.getSizeHeight() - 40f;
        float dx = bounds.centerX() < minX ? minX - bounds.centerX()
                : bounds.centerX() > maxX ? maxX - bounds.centerX() : 0f;
        float dy = bounds.centerY() < minY ? minY - bounds.centerY()
                : bounds.centerY() > maxY ? maxY - bounds.centerY() : 0f;
        if (dx == 0f && dy == 0f) {
            return;
        }
        // screen delta -> canvas delta, by transforming two screen points rather than assuming the
        // zoom is 1: the same container the editor uses to place a node under the cursor
        var container = view.getContentViewContainer();
        var origin = container.worldToLocalLayoutOffset(new org.joml.Vector2f(0f, 0f));
        var moved = container.worldToLocalLayoutOffset(new org.joml.Vector2f(dx, dy));
        var position = node.getNodeModel().getPosition();
        node.getNodeModel().setPosition(new org.joml.Vector2f(
                position.x + moved.x - origin.x, position.y + moved.y - origin.y));
    }

    /** Whether the nth match sits inside the graph canvas, rather than merely existing. */
    private static boolean onCanvas(TestContext ctx, String selector, int index) {
        ABPEditorView abp = EsUiTest.blueprintView(ctx);
        var view = abp.graphEditor().getCurrentView();
        var bounds = ctx.query(selector).nth(index).one().bounds();
        ctx.log(selector + "[" + index + "] at " + bounds.centerX() + "," + bounds.centerY()
                + " canvas " + view.getPositionX() + ".."
                + (view.getPositionX() + view.getSizeWidth()) + " / " + view.getPositionY() + ".."
                + (view.getPositionY() + view.getSizeHeight()));
        return bounds.centerX() > view.getPositionX()
                && bounds.centerX() < view.getPositionX() + view.getSizeWidth()
                && bounds.centerY() > view.getPositionY()
                && bounds.centerY() < view.getPositionY() + view.getSizeHeight();
    }

    /** The graph's fixed Output Pose node. */
    @Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel outputNode(
            TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        if (graph == null) {
            return null;
        }
        for (var node : graph.graphModel.getNodeModels()) {
            if (node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel model
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof com.lowdragmc.entitystudio.gui.editor.animgraph
                            .nodes.OutputPoseEditorNode) {
                return model;
            }
        }
        return null;
    }

    private static com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpSkeletonPanel
            skeletonPanel(TestContext ctx) {
        ABPEditorView abp = EsUiTest.blueprintView(ctx);
        if (abp == null) {
            throw new IllegalStateException("no blueprint editor is open");
        }
        return abp.skeletonPanel();
    }

    /**
     * Puts the Layered Blend Per Bone node at {@code (canvasX, canvasY)} inside the canvas.
     *
     * <p>Two passes: the first converts the screen point through the canvas transform, the second
     * measures where the element actually is and adds the difference. One pass is not enough — the
     * conversion is only right if nothing has panned the canvas since, and by this point in the
     * scenario several drags have.
     */
    private static void placeLayeredNode(TestContext ctx, float canvasX, float canvasY) {
        ABPEditorView abp = EsUiTest.blueprintView(ctx);
        ctx.require("the blueprint editor is open", abp != null);
        var view = abp.graphEditor().getCurrentView();
        var node = layeredNode(ctx);
        ctx.require("the layered node is still there", node != null);
        var container = view.getContentViewContainer();
        var wanted = new org.joml.Vector2f(view.getPositionX() + canvasX, view.getPositionY() + canvasY);
        var element = view.getModelElements().get(node.getNodeModel());
        if (element == null) {
            node.getNodeModel().setPosition(container.worldToLocalLayoutOffset(wanted));
            return;
        }
        // the difference of two conversions cancels the origin and keeps the scale, so this is the
        // screen error expressed in the canvas's own units
        var here = container.worldToLocalLayoutOffset(
                new org.joml.Vector2f(element.getPositionX(), element.getPositionY()));
        var there = container.worldToLocalLayoutOffset(wanted);
        var current = node.getNodeModel().getPosition();
        node.getNodeModel().setPosition(new org.joml.Vector2f(
                current.x + (there.x - here.x), current.y + (there.y - here.y)));
    }

    /** The middle of the Layered Blend Per Bone node's element on the canvas. */
    private static float[] nodeCentre(TestContext ctx) {
        ABPEditorView abp = EsUiTest.blueprintView(ctx);
        var node = layeredNode(ctx);
        if (abp == null || node == null) {
            throw new IllegalStateException("no layered node on the canvas");
        }
        var element = abp.graphEditor().getCurrentView().getModelElements().get(node.getNodeModel());
        if (element == null) {
            throw new IllegalStateException("the layered node has no element on screen");
        }
        return new float[]{element.getPositionX() + element.getSizeWidth() / 2f,
                element.getPositionY() + element.getSizeHeight() / 2f};
    }

    // ---- input helpers ----

    /**
     * Empties the focused text field and types {@code text} into it, one character at a time.
     *
     * <p>⚠️ Cleared with <b>backspaces</b>, not with Ctrl+A. Select-all does not reach this field:
     * the first version sent {@code keyDown(GLFW_KEY_A, MOD_CONTROL)} and one backspace, which on a
     * field reading "0.25" deleted exactly one character — so "0.5" was appended to "0.2", the result
     * did not parse, and the value stayed at 0.2 while the test read as "typing did not work". The
     * modifier constant was right; the shortcut simply is not handled there.
     *
     * @param afterEach run after every character, so a failure names the keystroke that caused it
     */
    private static void clearAndType(TestContext ctx, String text, java.util.function.Consumer<Character> afterEach) {
        for (int i = 0; i < 12; i++) {   // longer than any value this field can hold
            ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
            ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
        }
        for (char c : text.toCharArray()) {
            ctx.input().charTyped(c, 0);
            afterEach.accept(c);
        }
    }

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

    /**
     * The Display Info readout of THIS viewport.
     *
     * <p>⚠️ Looked up under the skeleton preview panel and not by a bare id: the blueprint editor is
     * open behind this one and its viewport has a readout of its own.
     */
    private static com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay statsOverlay(TestContext ctx) {
        for (UIElement element : EsUiTest.descendantsWithIdPrefix(view(ctx).preview(), "es_preview_stats")) {
            if (element instanceof com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay overlay) {
                return overlay;
            }
        }
        ctx.require("the skeleton viewport has a Display Info readout", false);
        throw new IllegalStateException();
    }

    /** Near-white pixels where the readout is drawn — nothing else up there is that colour. */
    private static int statsPixels(TestContext ctx) {
        // wide tolerance: text at 0.7 scale is mostly antialiased — see es_clip_authoring §8
        return EsUiTest.countPixels(statsOverlay(ctx), 0xFFE6E6E6, 30);
    }

    /**
     * <b>The rig being edited</b> — the document's own joints.
     *
     * <p>⚠️ Not {@code preview().previewedSkeleton()}, which is the previewed model's. The two were
     * the same call once, and that is exactly the bug this scenario now pins: the bone list and every
     * weight came from whatever model happened to be in the viewport.
     */
    private static Skeleton skeleton(TestContext ctx) {
        return view(ctx).state().skeleton();
    }

    /**
     * The weight a bone ends up with, through the same expansion the runtime binds with.
     *
     * <p>Not through the document's entry list: "there is an entry saying 1" and "this bone is 1"
     * are different claims, and only the second one is what a mask means.
     */
    private static float weight(TestContext ctx, String bone) {
        return view(ctx).state().weightOf(bone);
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
