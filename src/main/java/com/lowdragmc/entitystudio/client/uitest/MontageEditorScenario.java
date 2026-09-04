package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipPreviewSource;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorView;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageFiles;
import com.lowdragmc.entitystudio.gui.editor.montage.SectionTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * The montage editor (doc 24 §4.9.4), end to end: a new montage opens; two clips dropped on its
 * slot pack end to end; a dragged block reorders them and undo puts them back; a section is added
 * and linked into a loop; the preview plays the montage <b>through the section links</b> and
 * lights a notify as it crosses it; and what Save writes reads back with all of it.
 */
@LDLRegisterClient(name = "es_montage_editor", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MontageEditorScenario implements UIScenario {

    private static final String PATH = "montage_path";
    private static final String CLIP_A = "clip_a";
    private static final String CLIP_B = "clip_b";
    private static final String ORDER_BEFORE = "order_before";
    private static final String PLAYHEAD_SEEN = "playhead_seen";
    private static final String NOTIFY = "notify";
    private static final String PUSHED = "details_pushed";
    private static final String SLOTS_BEFORE = "slots_before";
    private static final String LENGTH_BEFORE = "length_before";
    private static final String BLOCK_WIDTH = "block_width";
    private static final String RENAMED_FROM = "renamed_from";
    private static final String ADDED_SLOT_KEY = "added_slot_key";
    /** Typed one character at a time into the section's name row. */
    private static final String RENAMED_TO = "Recover";
    private static final float EPS = 1e-3f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "montage", "resource").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        // ---- 1. a new montage opens empty and writable
        s.settleMs(800)
                .step("create a montage in the library and open it", ctx -> ctx.put(PATH,
                        EsUiTest.addAndOpen(ctx, MontageResource.INSTANCE, "UiTestMontage",
                                MontageResource.empty("UiTestMontage"))))
                .waitUntil("the montage editor opened", ctx -> EsUiTest.montageView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::montageView);
        s.group("a fresh montage", g -> g
                .check("is writable", ctx -> view(ctx).state().writable)
                .check("has one slot, one section and no length", ctx -> {
                    MontageDocument doc = doc(ctx);
                    ctx.log(doc.summary());
                    return doc.slots().size() == 1 && doc.sections().size() == 1 && doc.duration() == 0f;
                })
                .check("and nothing to save yet", ctx -> !view(ctx).isDirty() && !view(ctx).saveButton().isActive())
                .check("its timeline shows the Montage root, the section row and the slot row",
                        ctx -> rowKeys(ctx).contains("montage") && rowKeys(ctx).contains("sections:0")
                                && rowKeys(ctx).contains("slot:DefaultSlot")))
                .screenshot("60_montage_fresh");

        // ---- 2. two clips dropped on the slot pack end to end
        s.step("arm a clip drag source", ctx -> {
            List<String> clips = EsFixtures.locomotionClips();
            ctx.require("the fox's locomotion clips are in the cache: " + clips, clips.size() >= 2);
            ctx.put(CLIP_A, clips.get(0));
            ctx.put(CLIP_B, clips.get(1));
            EsUiTest.armAssetDrag(ctx, ClipResource.INSTANCE, clips.get(0), "clip A");
        });
        EsUiTest.drag(s, "drop the first clip on the slot row", EsUiTest.at(EsUiTest.DRAG_SOURCE),
                ctx -> slotLanePoint(ctx, 0.3f));
        s.check("the drop made one segment, the clip's whole length", ctx -> {
                    List<MontageDocument.Segment> segments = segments(ctx);
                    float expected = EsFixtures.clipDuration(ctx.get(CLIP_A));
                    ctx.log("segments = " + segments.size() + ", length = " + doc(ctx).duration() + ", clip = " + expected);
                    return segments.size() == 1 && segments.get(0).clipRef().equals(ctx.get(CLIP_A))
                            && Math.abs(segments.get(0).length() - expected) < EPS
                            && Math.abs(doc(ctx).duration() - expected) < EPS;
                })
                .check("and the tab is dirty with Save live", ctx -> view(ctx).isDirty() && view(ctx).saveButton().isActive())
                .step("arm the second clip", ctx -> EsUiTest.armAssetDrag(ctx, ClipResource.INSTANCE, ctx.get(CLIP_B), "clip B"));
        EsUiTest.drag(s, "drop it at the far right of the row", EsUiTest.at(EsUiTest.DRAG_SOURCE),
                ctx -> slotLanePoint(ctx, 0.9f));
        s.check("two segments, the second butted against the first, the length their sum", ctx -> {
                    List<MontageDocument.Segment> segments = segments(ctx);
                    if (segments.size() != 2) {
                        return false;
                    }
                    float a = EsFixtures.clipDuration(ctx.get(CLIP_A));
                    float b = EsFixtures.clipDuration(ctx.get(CLIP_B));
                    ctx.log("second starts at " + segments.get(1).startPos() + " (first is " + a + " long), length " + doc(ctx).duration());
                    return segments.get(1).clipRef().equals(ctx.get(CLIP_B))
                            && Math.abs(segments.get(1).startPos() - a) < EPS
                            && Math.abs(doc(ctx).duration() - (a + b)) < EPS;
                })
                .screenshot("61_montage_two_segments");

        // ---- 3. dragging a block left of its neighbour reorders them; undo puts them back
        // the second clip landed past the right edge of a view fitted to the first: Fit, as an author would
        EsUiTest.clickPoint(s, "fit the timeline to the whole montage", EsUiTest.at("#es_montage_fit"));
        s.settleMs(300)
                .step("remember the order", ctx -> ctx.put(ORDER_BEFORE, order(ctx)))
                .check("both blocks are on screen to be dragged", ctx -> {
                    UIElement lane = slotLane(ctx);
                    float[] from = blockPoint(ctx, 1, 0.5f);
                    float[] to = blockPoint(ctx, 0, 0.05f);
                    ctx.log("lane x " + lane.getPositionX() + ".." + (lane.getPositionX() + lane.getSizeWidth())
                            + " y " + lane.getPositionY() + "; from " + from[0] + "," + from[1] + " to " + to[0] + "," + to[1]
                            + "; scale " + view(ctx).timeline().scale() + " viewStart " + view(ctx).timeline().viewStart());
                    return from[0] > lane.getPositionX() && from[0] < lane.getPositionX() + lane.getSizeWidth()
                            && to[0] >= lane.getPositionX();
                });
        EsUiTest.drag(s, "drag the second block over the start of the first",
                ctx -> blockPoint(ctx, 1, 0.5f), ctx -> blockPoint(ctx, 0, 0.05f));
        s.check("the blocks swapped and stayed packed from 0", ctx -> {
                    List<String> now = order(ctx);
                    List<String> before = ctx.get(ORDER_BEFORE);
                    ClipTrack slotRow = row(ctx, "slot:DefaultSlot");
                    var selected = com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor
                            .selectionOf(view(ctx).timeline().stateForTest(slotRow));
                    ctx.log("order " + before + " -> " + now + "; selected after the drag = "
                            + (selected == null ? "none" : selected.clipRef()) + "; starts "
                            + segments(ctx).stream().map(MontageDocument.Segment::startPos).toList());
                    return now.size() == 2 && now.get(0).equals(before.get(1)) && now.get(1).equals(before.get(0))
                            && segments(ctx).get(0).startPos() == 0f;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("undo restored the order", ctx -> order(ctx).equals(ctx.get(ORDER_BEFORE)))
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .settleMs(300)
                .check("redo swapped them again", ctx -> !order(ctx).equals(ctx.get(ORDER_BEFORE)))
                .step("undo again, to keep the authored order for what follows", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .screenshot("62_montage_reordered");

        // ---- 4. sections: add one at the second segment, link it back into a loop
        s.step("add a section where the second clip starts", ctx -> {
                    ClipTrack row = row(ctx, "sections:0");
                    float at = segments(ctx).get(1).startPos();
                    SectionTrackEditor.INSTANCE.addAt(view(ctx).timeline(), row, view(ctx).timeline().stateForTest(row), at);
                })
                .settleMs(300)
                .check("two sections, the first auto-linked to the new one", ctx -> {
                    List<MontageDocument.Section> sections = doc(ctx).sections();
                    ctx.log("sections = " + sections.stream().map(x -> x.name() + "@" + x.time() + ">" + x.next()).toList());
                    return sections.size() == 2 && sections.get(0).time() == 0f
                            && sections.get(0).next().equals(sections.get(1).name())
                            && Math.abs(sections.get(1).time() - segments(ctx).get(1).startPos()) < EPS;
                })
                .check("and the new section is what the Details pane shows", ctx -> view(ctx).details().pushedConfigurable() != null)
                .step("link the second section back to the first, making a loop",
                        ctx -> doc(ctx).setSectionNext(doc(ctx).sections().get(1), doc(ctx).sections().get(0).name()))
                .screenshot("63_montage_sections");

        // ---- 5. the preview plays it through the links, and a notify lights on the way
        s.step("give the preview the clip's own rig", ctx -> {
                    String ref = ctx.get(CLIP_A);
                    Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
                    IResourcePath path = IResourcePath.parse(ref);
                    ctx.require("the clip resolves", clip != null && path != null);
                    ClipPreviewSource.Rig rig = ClipPreviewSource.infer(path, clip);
                    ctx.log("rig = " + rig.meshRef() + " / " + rig.skeletonRef());
                    view(ctx).state().setPreviewMeshRef(rig.meshRef());
                    view(ctx).state().setPreviewSkeletonRef(rig.skeletonRef());
                })
                .waitUntil("the preview resolved the rig", ctx -> view(ctx).preview().previewedSkeleton() != null)
                .step("put a notify early on the first lane", ctx -> {
                    ClipTrack lane = row(ctx, "notify:0");
                    NotifyTrackEditor.INSTANCE.addNotify(view(ctx).timeline(), lane, view(ctx).timeline().stateForTest(lane), 0.1f);
                    ctx.put(NOTIFY, doc(ctx).notifies().get(0));
                })
                .settleMs(200);
        // ⚠️ Before anything has been played. The preview used to have no montage instance until
        // the first press of Play, so a scrub moved the number and nothing else; Persona keeps a
        // preview instance alive from the moment the editor opens, and so does this now.
        s.step("remember the rig's pose at 0", ctx -> ctx.put(POSE_AT_ZERO, poseSnapshot(ctx)))
                .step("scrub to 0.25 s before anything has been played", ctx -> view(ctx).timeline().setPlayhead(0.25f))
                .settleMs(300)
                .check("a paused instance is already there and followed it", ctx -> {
                    var montages = view(ctx).preview().montages();
                    float at = montages == null ? -1f : montages.position(null);
                    ctx.log("instance position before any Play = " + at);
                    return montages != null && !view(ctx).state().isPlaying() && Math.abs(at - 0.25f) < 0.02f;
                })
                // the number moving is not the point; the rig must move with it, or a scrub while
                // paused is exactly the "nothing happens" this fixed
                .check("and the rig is posed differently than at 0", ctx -> {
                    float[] before = ctx.get(POSE_AT_ZERO);
                    float[] now = poseSnapshot(ctx);
                    var driver = view(ctx).preview().driver();
                    ctx.log("pose delta = " + poseDelta(before, now) + ", joints " + (now == null ? -1 : now.length / 16)
                            + ", driver poseVersion " + (driver == null ? -1 : driver.poseVersion())
                            + ", instance " + (driver == null ? null : driver.instance())
                            + ", rendered source " + EsUiTest.renderedPoseSource(view(ctx).preview().previewRoot())
                            + ", driver == source " + (driver == EsUiTest.renderedPoseSource(view(ctx).preview().previewRoot())));
                    return before != null && now != null && poseDelta(before, now) > 1e-4f;
                })
                .step("and back to 0, so the play below starts where it always did", ctx -> view(ctx).timeline().setPlayhead(0f))
                .settleMs(200);
        EsUiTest.clickPoint(s, "press Play", EsUiTest.at("#es_montage_play"));
        s.waitUntil("the montage is playing and the playhead moves", ctx -> {
                    var montages = view(ctx).preview().montages();
                    return montages != null && montages.isPlaying(null) && view(ctx).state().playhead() > 0.05f;
                })
                .waitUntil("the notify at 0.1 s lit as the playhead crossed it",
                        ctx -> view(ctx).state().isNotifyFiring(ctx.get(NOTIFY)))
                .screenshot("64_montage_playing")
                .step("note where the playhead is", ctx -> ctx.put(PLAYHEAD_SEEN, view(ctx).state().playhead()))
                .waitUntil("it kept going", ctx -> view(ctx).state().playhead() > ctx.<Float>get(PLAYHEAD_SEEN) + 0.1f)
                .step("note it again, further on", ctx -> {
                    ctx.log("playhead " + view(ctx).state().playhead() + ", section " + view(ctx).preview().montages().currentSection(null));
                    ctx.put(PLAYHEAD_SEEN, view(ctx).state().playhead());
                })
                // ⚠️ The proof that sections chain: a montage with no links would blend out at its
                // end and STOP; this one is linked into a loop, so the playhead comes back round
                .waitUntil("the playhead came back round through the loop", ctx -> {
                    float now = view(ctx).state().playhead();
                    return view(ctx).state().isPlaying() && now < ctx.<Float>get(PLAYHEAD_SEEN) - 0.2f;
                })
                .check("and it is still playing, the loop being the whole point", ctx -> view(ctx).preview().montages().isPlaying(null));
        EsUiTest.clickPoint(s, "press Pause", EsUiTest.at("#es_montage_play"));
        s.settleMs(200)
                .step("note the paused playhead", ctx -> ctx.put(PLAYHEAD_SEEN, view(ctx).state().playhead()))
                .settleMs(400)
                .check("paused: the playhead stays put", ctx -> Math.abs(view(ctx).state().playhead() - ctx.<Float>get(PLAYHEAD_SEEN)) < EPS)
                .step("scrub to 0.25 s while paused", ctx -> view(ctx).timeline().setPlayhead(0.25f))
                .settleMs(300)
                .check("the paused instance followed the scrub", ctx -> {
                    float at = view(ctx).preview().montages().position(null);
                    ctx.log("instance position after scrub = " + at);
                    return Math.abs(at - 0.25f) < 0.02f;
                });
        EsUiTest.clickPoint(s, "press Stop", EsUiTest.at("#es_montage_stop"));
        s.settleMs(200)
                // Persona's Stop: back to 0, showing frame 0 — the preview keeps an instance alive so
                // that the next scrub has something to move, so "stopped" is paused-at-zero, not empty
                .check("stopped: playhead at 0, not playing, and the pose is frame 0", ctx -> {
                    var montages = view(ctx).preview().montages();
                    float at = montages == null ? -1f : montages.position(null);
                    float[] zero = ctx.get(POSE_AT_ZERO);
                    float[] now = poseSnapshot(ctx);
                    ctx.log("after stop: playhead " + view(ctx).state().playhead() + ", instance at " + at
                            + ", pose delta to frame 0 = " + poseDelta(zero, now));
                    return view(ctx).state().playhead() == 0f && !view(ctx).state().isPlaying()
                            && montages != null && Math.abs(at) < 0.02f
                            && zero != null && now != null && poseDelta(zero, now) < 1e-4f;
                });

        // ---- 5b. the three kinds of row each push their own Details, and a click is what does it
        s.group("what is selected is what the Details pane shows", g -> g
                .step("click the first segment", ctx -> {
                    float[] at = blockPoint(ctx, 0, 0.5f);
                    ctx.input().moveTo(at[0], at[1]);
                    ctx.input().mouseDown(at[0], at[1], com.lowdragmc.lowdraglib2.uitest.input.Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], com.lowdragmc.lowdraglib2.uitest.input.Keys.MOUSE_LEFT);
                })
                .settleMs(300)
                .check("the block is selected and its rows are up", ctx -> {
                    var selected = com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "slot:DefaultSlot")));
                    ctx.put(PUSHED, view(ctx).details().pushedConfigurable());
                    ctx.log("selected = " + (selected == null ? "none" : selected.clipRef()));
                    return selected == segments(ctx).get(0) && ctx.get(PUSHED) != null;
                }));
        // Reset to Clip rebuilds the rows. A value row only re-reads its supplier when told to, so
        // before this the End Time field kept the typed value across a reset until the block was
        // clicked again — the document was right and the pane said otherwise.
        // typed, as the author does — the symptom was the field keeping the typed text after a reset
        s.step("type 0.3 into the End Time row", ctx -> {
                    ctx.put(PUSHED, view(ctx).details().pushedConfigurable());
                    UIElement field = numberRows(ctx).get(1).textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                    for (int i = 0; i < 8; i++) {
                        ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                        ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                    }
                    for (char c : "0.3".toCharArray()) {
                        ctx.input().charTyped(c, 0);
                    }
                    ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                })
                .settleMs(300)
                .check("the segment's window ends at 0.3 now", ctx -> {
                    var segment = segments(ctx).get(0);
                    ctx.log("typed: " + segment.animStart() + " .. " + segment.animEnd());
                    return Math.abs(segment.animEnd() - 0.3f) < EPS;
                });
        EsUiTest.clickPoint(s, "press Reset to Clip in the Details pane", EsUiTest.at("#es_montage_segment_reset"));
        s.settleMs(300)
                .check("the window is the whole clip again", ctx -> {
                    var segment = segments(ctx).get(0);
                    Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipRef());
                    ctx.log("after reset: " + segment.animStart() + " .. " + segment.animEnd()
                            + " of " + (clip == null ? "?" : clip.duration()));
                    return clip != null && segment.animStart() == 0f && Math.abs(segment.animEnd() - clip.duration()) < EPS;
                })
                .check("and the End Time row shows the clip's length, not the 0.3 that was typed", ctx -> {
                    var segment = segments(ctx).get(0);
                    Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipRef());
                    String text = numberRows(ctx).get(1).textField.getText();
                    ctx.log("End Time row shows '" + text + "'");
                    return clip != null && Math.abs(Float.parseFloat(text) - clip.duration()) < 1e-3f;
                })
                .check("and the pane was rebuilt to show it, not left holding the old value",
                        ctx -> view(ctx).details().pushedConfigurable() != null
                                && view(ctx).details().pushedConfigurable() != ctx.get(PUSHED))
                .step("remember what is pushed now", ctx -> ctx.put(PUSHED, view(ctx).details().pushedConfigurable()));
        EsUiTest.clickPoint(s, "click the second section marker", ctx -> sectionPoint(ctx, 1));
        s.settleMs(300)
                .check("the section took the pane over", ctx -> {
                    var selected = com.lowdragmc.entitystudio.gui.editor.montage.SectionTrackEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "sections:0")));
                    Object now = view(ctx).details().pushedConfigurable();
                    ctx.log("sections selected = " + selected.size());
                    return selected.size() == 1 && now != null && now != ctx.get(PUSHED);
                })
                .step("remember what the pane holds now", ctx -> ctx.put(PUSHED, view(ctx).details().pushedConfigurable()));
        EsUiTest.clickPoint(s, "click the notify", ctx -> notifyPoint(ctx));
        s.settleMs(300)
                .check("and so did the notify", ctx -> {
                    var selected = NotifyTrackEditor.selectionOf(
                            view(ctx).timeline().stateForTest(row(ctx, "notify:0")));
                    Object now = view(ctx).details().pushedConfigurable();
                    return selected.size() == 1 && now != null && now != ctx.get(PUSHED);
                })
                .screenshot("66_montage_details_switching");

        // ---- 5c. a slot's own menu, and the rows a second slot brings
        EsUiTest.rightClickPoint(s, "right-click the slot row", ctx -> slotLanePoint(ctx, 0.5f));
        s.settleMs(400)
                .check("its menu opened, with the slot entries on it", ctx -> {
                    int entries = ctx.count(".__menu_leaf-node__");
                    ctx.log("menu leaves = " + entries);
                    // New Slot / Duplicate Slot / Preview Slot at least; Delete only with two
                    return entries >= 3;
                })
                .screenshot("67_montage_slot_menu");
        s.step("remember how many slots there are", ctx -> ctx.put(SLOTS_BEFORE, doc(ctx).slots().size()));
        clickMenuLeaf(s, "pick New Slot", "New Slot");
        s.settleMs(400)
                .check("a second slot arrived, with a row of its own", ctx -> {
                    ctx.log("rows = " + rowKeys(ctx));
                    return doc(ctx).slots().size() == ctx.<Integer>get(SLOTS_BEFORE) + 1
                            && rowKeys(ctx).stream().filter(k -> k.startsWith("slot:")).count() == 2;
                })
                .step("remember the new slot's row key", ctx ->
                        ctx.put(ADDED_SLOT_KEY, "slot:" + doc(ctx).slots().get(1).name()));
        // Delete only appears once there are two, so this menu is a different one from the first
        EsUiTest.rightClickPoint(s, "right-click the new slot's row", ctx -> slotLanePoint(ctx, 1, 0.5f));
        s.settleMs(400)
                .check("this menu offers Delete Slot too", ctx -> {
                    int entries = ctx.count(".__menu_leaf-node__");
                    ctx.log("menu leaves = " + entries);
                    return entries == 4;
                });
        clickMenuLeaf(s, "pick Delete Slot", "Delete Slot");
        s.settleMs(400)
                .check("the slot and its row went away", ctx -> {
                    ctx.log("rows = " + rowKeys(ctx) + ", remembered " + view(ctx).timeline().stateKeysForTest());
                    return doc(ctx).slots().size() == ctx.<Integer>get(SLOTS_BEFORE)
                            && !rowKeys(ctx).contains(ctx.<String>get(ADDED_SLOT_KEY));
                })
                // ⚠️ And the timeline forgot the row rather than keeping its state under the name.
                // Row state is keyed by name so expansion survives a rebuild; without a prune, the
                // next slot created under that name comes up holding a dead row's selection.
                .check("and the timeline is not still holding its row state", ctx ->
                        !view(ctx).timeline().stateKeysForTest().contains(ctx.<String>get(ADDED_SLOT_KEY)))
                .step("undo the delete", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(400)
                .check("the slot came back, with a clean row", ctx -> {
                    if (!rowKeys(ctx).contains(ctx.<String>get(ADDED_SLOT_KEY))) {
                        ctx.log("the row did not come back: " + rowKeys(ctx));
                        return false;
                    }
                    return com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor.selectionOf(
                            view(ctx).timeline().stateForTest(row(ctx, ctx.get(ADDED_SLOT_KEY)))) == null;
                })
                // ⚠️ And the pane let go of what the undo replaced. A restore rebuilds every slot,
                // segment and section from a tag; a Details pane still editing the old object
                // rewrites links that are not on screen and silently drops every other edit.
                .check("and nothing is still selected or being edited", ctx ->
                        view(ctx).details().pushedConfigurable() == null
                                && com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor.selectionOf(
                                        view(ctx).timeline().stateForTest(row(ctx, "slot:DefaultSlot"))) == null)
                .step("undo the add as well", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(400)
                .check("one slot again", ctx -> doc(ctx).slots().size() == ctx.<Integer>get(SLOTS_BEFORE)
                        && rowKeys(ctx).stream().filter(k -> k.startsWith("slot:")).count() == 1);

        // ---- 5d. editing a segment through its rows changes what the lane draws
        s.step("select the second segment and shorten it", ctx -> {
                    ctx.put(LENGTH_BEFORE, doc(ctx).duration());
                    var segment = segments(ctx).get(1);
                    ctx.put(BLOCK_WIDTH, blockWidth(ctx, 1));
                    // ⚠️ Through the editor's undo bracket, which is what a Details row does.
                    // Mutating the document straight leaves the next Ctrl+Z undoing whatever came
                    // before — the assertion below would then be about a different action entirely
                    view(ctx).edit("es.montage.edit.segment",
                            () -> doc(ctx).setSegmentRange(segment, 0f, segment.animEnd() / 2f));
                })
                .settleMs(400)
                .check("the montage got shorter and so did the block", ctx -> {
                    float now = blockWidth(ctx, 1);
                    ctx.log("length " + ctx.<Float>get(LENGTH_BEFORE) + " -> " + doc(ctx).duration()
                            + ", block " + ctx.<Float>get(BLOCK_WIDTH) + " -> " + now);
                    return doc(ctx).duration() < ctx.<Float>get(LENGTH_BEFORE) - 0.1f
                            && now < ctx.<Float>get(BLOCK_WIDTH) - 1f;
                })
                // ⚠️ And the section that was past the new end came back with it, rather than being
                // silently rewritten by the next Save
                .check("a section past the new end was pulled back to it", ctx -> {
                    var sections = doc(ctx).sections();
                    ctx.log("sections = " + sections.stream().map(x -> x.name() + "@" + x.time()).toList()
                            + " length " + doc(ctx).duration());
                    return sections.stream().allMatch(x -> x.time() <= doc(ctx).duration() + EPS);
                })
                .step("undo the shortening", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(400)
                .check("the length came back", ctx ->
                        Math.abs(doc(ctx).duration() - ctx.<Float>get(LENGTH_BEFORE)) < EPS);

        // ---- 5d2. a segment's own rows: typing a loop count lengthens the block it draws
        s.group("the segment's Details rows drive the lane", g -> g
                .step("select the second segment", ctx -> {
                    float[] at = blockPoint(ctx, 1, 0.5f);
                    ctx.input().moveTo(at[0], at[1]);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .settleMs(300)
                // four, not five: Starting Position is derived from the segments before, so it is a
                // live read-only row now rather than a number field nobody could type into
                .check("its four number rows are up: in, out, rate, loops", ctx -> {
                    List<NumberConfigurator> rows = numberRows(ctx);
                    ctx.log("number rows = " + rows.size());
                    ctx.put(LENGTH_BEFORE, doc(ctx).duration());
                    ctx.put(BLOCK_WIDTH, blockWidth(ctx, 1));
                    return rows.size() == 4 && segments(ctx).get(1).loopCount() == 1;
                })
                .step("type 2 into the loop count", ctx -> {
                    UIElement field = numberRows(ctx).get(3).textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                    ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                    ctx.input().charTyped('2', 0);
                    ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                })
                .settleMs(400)
                // the block is what the author sees: a loop that does not widen it is a loop that
                // reads as ignored, whatever the number says
                .check("the segment loops twice, and its block and the montage both grew by its length", ctx -> {
                    MontageDocument.Segment segment = segments(ctx).get(1);
                    float grew = doc(ctx).duration() - ctx.<Float>get(LENGTH_BEFORE);
                    float wide = blockWidth(ctx, 1) / ctx.<Float>get(BLOCK_WIDTH);
                    ctx.log("loops " + segment.loopCount() + ", length +" + grew + ", block x" + wide);
                    return segment.loopCount() == 2
                            && Math.abs(grew - segment.length() / 2f) < 0.05f
                            && Math.abs(wide - 2f) < 0.1f;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(400)
                .check("one loop again, and the block is back to its old width", ctx ->
                        segments(ctx).get(1).loopCount() == 1
                                && Math.abs(doc(ctx).duration() - ctx.<Float>get(LENGTH_BEFORE)) < EPS
                                && Math.abs(blockWidth(ctx, 1) - ctx.<Float>get(BLOCK_WIDTH)) < 1f));

        // ---- 5e. renaming a section, by typing in its Details row, relinks what pointed at it
        EsUiTest.clickPoint(s, "select the second section", ctx -> sectionPoint(ctx, 1));
        s.settleMs(300)
                .check("its rows are up, name / time / next", ctx -> {
                    List<StringConfigurator> names = stringRows(ctx);
                    ctx.log("string rows = " + names.size());
                    ctx.put(RENAMED_FROM, doc(ctx).sections().get(1).name());
                    ctx.require("the first section leads to the second",
                            doc(ctx).sections().get(0).next().equals(ctx.<String>get(RENAMED_FROM)));
                    return names.size() == 1 && names.get(0).textField.getText().equals(ctx.get(RENAMED_FROM));
                })
                .step("click into the name field and clear it", ctx -> {
                    StringConfigurator row = stringRows(ctx).get(0);
                    UIElement field = row.textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                    // Backspaces, not Ctrl+A then one: select-all does not reach an LDLib2 TextField
                    for (int i = 0; i < ctx.<String>get(RENAMED_FROM).length(); i++) {
                        ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                        ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                    }
                })
                .check("the field is empty and the section kept its name", ctx -> {
                    // an empty name is refused by the document, so the section is still findable
                    ctx.log("field = " + stringRows(ctx).get(0).textField.getText() + ", section = "
                            + doc(ctx).sections().get(1).name());
                    return stringRows(ctx).get(0).textField.getText().isEmpty()
                            && !doc(ctx).sections().get(1).name().isEmpty();
                });
        // A character at a time, asserting after each one. Asserting only the final value is blind
        // to a row that is destroyed and rebuilt under the cursor: the field would lose focus after
        // the first keystroke, every later character would go nowhere, and the one assertion at the
        // end would still pass on whatever that first keystroke happened to commit.
        for (int i = 0; i < RENAMED_TO.length(); i++) {
            String prefix = RENAMED_TO.substring(0, i + 1);
            char typed = RENAMED_TO.charAt(i);
            s.step("type " + typed, ctx -> ctx.input().charTyped(typed, 0))
                    .check("the field reads " + prefix + ", and the section and its link followed", ctx -> {
                        List<StringConfigurator> rows = stringRows(ctx);
                        if (rows.size() != 1) {
                            ctx.log("the name row went away mid-typing: " + rows.size() + " string rows");
                            return false;
                        }
                        var sections = doc(ctx).sections();
                        ctx.log("field " + rows.get(0).textField.getText() + ", links "
                                + sections.stream().map(x -> x.name() + ">" + x.next()).toList());
                        return rows.get(0).textField.getText().equals(prefix)
                                && sections.get(1).name().equals(prefix)
                                && sections.get(0).next().equals(prefix);
                    });
        }
        s.step("commit with Enter", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                })
                .settleMs(300)
                .check("the rename stuck, both ways round the loop", ctx -> {
                    var sections = doc(ctx).sections();
                    ctx.log("links = " + sections.stream().map(x -> x.name() + ">" + x.next()).toList());
                    return sections.get(1).name().equals(RENAMED_TO)
                            && sections.get(0).next().equals(RENAMED_TO)
                            && sections.get(1).next().equals(sections.get(0).name());
                })
                .screenshot("68_montage_renamed_section");

        // ---- 6. save, and read the file back
        EsUiTest.clickPoint(s, "press Save", EsUiTest.at("#es_montage_save"));
        s.waitUntil("the tab is clean", ctx -> !view(ctx).isDirty())
                .check("the file carries the segments, the sections and their links, the notify and the rig", ctx -> {
                    IResourcePath path = ctx.get(PATH);
                    ctx.require("the montage lives in a file", path instanceof FilePath);
                    MontageDocument fromDisk = MontageFiles.read(((FilePath) path).file);
                    ctx.require("it read back", fromDisk != null);
                    List<MontageDocument.Segment> segments = fromDisk.slots().get(0).segments();
                    List<MontageDocument.Section> sections = fromDisk.sections();
                    ctx.log("disk: " + fromDisk.summary() + ", links "
                            + sections.stream().map(x -> x.name() + ">" + x.next()).toList()
                            + ", notifies " + fromDisk.notifies().size() + ", mesh " + fromDisk.previewMeshRef());
                    return segments.size() == 2 && segments.get(0).clipRef().equals(ctx.get(CLIP_A))
                            && sections.size() == 2 && sections.get(1).next().equals(sections.get(0).name())
                            && fromDisk.notifies().size() == 1 && Math.abs(fromDisk.notifies().get(0).time() - 0.1f) < EPS
                            && !fromDisk.previewMeshRef().isEmpty();
                })
                .screenshot("65_montage_saved")
                .step("close the tab", ctx -> view(ctx).closeForTest())
                .settleMs(300)
                .check("it is gone", ctx -> EsUiTest.montageView(ctx) == null);
    }

    // ---- helpers ----

    private static MontageEditorView view(TestContext ctx) {
        MontageEditorView view = EsUiTest.montageView(ctx);
        ctx.require("the montage editor is open", view != null);
        return view;
    }

    private static MontageDocument doc(TestContext ctx) {
        return view(ctx).state().document;
    }

    private static List<MontageDocument.Segment> segments(TestContext ctx) {
        return doc(ctx).slots().get(0).segments();
    }

    private static List<String> order(TestContext ctx) {
        return segments(ctx).stream().map(MontageDocument.Segment::clipRef).toList();
    }

    private static List<String> rowKeys(TestContext ctx) {
        return view(ctx).timeline().visibleRows().stream().map(ClipTrack::key).toList();
    }

    private static ClipTrack row(TestContext ctx, String key) {
        for (ClipTrack track : view(ctx).timeline().visibleRows()) {
            if (track.key().equals(key)) {
                return track;
            }
        }
        throw new IllegalStateException("no row " + key + " among " + rowKeys(ctx));
    }

    private static UIElement slotLane(TestContext ctx) {
        List<UIElement> lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_lane_slot");
        ctx.require("the slot row's lane is on screen", !lanes.isEmpty());
        return lanes.get(0);
    }

    /** A point on the slot lane, {@code fraction} of the way across its visible width. */
    private static float[] slotLanePoint(TestContext ctx, float fraction) {
        return slotLanePoint(ctx, 0, fraction);
    }

    /** A point on slot row {@code index}'s lane — the second one is where Delete Slot is offered. */
    private static float[] slotLanePoint(TestContext ctx, int index, float fraction) {
        List<UIElement> lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_lane_slot");
        ctx.require("slot row " + index + " has a lane on screen", lanes.size() > index);
        UIElement lane = lanes.get(index);
        return new float[]{lane.getPositionX() + lane.getSizeWidth() * fraction,
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    /**
     * Clicks the open menu's entry by what it says.
     *
     * <p>⚠️ An entry's text is not on the entry: the row is a container, its label sits two levels
     * down, and LDLib2's text lookup only looks one level in — so a text query for the entry finds
     * nothing. This walks each row's subtree for its label instead, and clicks the row, which is
     * what carries the handler.
     */
    private static void clickMenuLeaf(ScenarioBuilder s, String label, String text) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            List<UIElement> hit = new java.util.ArrayList<>();
            List<String> said = new java.util.ArrayList<>();
            for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                String entry = textOf(ref.element());
                said.add(entry);
                if (entry.contains(text)) {
                    hit.add(ref.element());
                }
            }
            ctx.log("menu says " + said);
            ctx.require("exactly one entry says '" + text + "' (menu: " + said + ")", hit.size() == 1);
            UIElement element = hit.get(0);
            at[0] = element.getPositionX() + element.getSizeWidth() / 2f;
            at[1] = element.getPositionY() + element.getSizeHeight() / 2f;
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    /** Every bit of text under an element, joined — how a menu row is identified. */
    private static String textOf(UIElement element) {
        StringBuilder out = new StringBuilder();
        collectText(element, out);
        return out.toString();
    }

    private static void collectText(UIElement element, StringBuilder out) {
        if (element instanceof TextElement text) {
            out.append(text.getText().getString());
        }
        for (UIElement child : element.getChildren()) {
            collectText(child, out);
        }
    }

    /** A point inside segment {@code index}'s block, {@code fraction} of the way along it. */
    private static float[] blockPoint(TestContext ctx, int index, float fraction) {
        MontageDocument.Segment segment = segments(ctx).get(index);
        UIElement lane = slotLane(ctx);
        float x = view(ctx).timeline().timeToScreenX(segment.startPos() + segment.length() * fraction);
        return new float[]{x, lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    /** How wide segment {@code index}'s block is drawn, in pixels. */
    private static float blockWidth(TestContext ctx, int index) {
        MontageDocument.Segment segment = segments(ctx).get(index);
        return view(ctx).timeline().timeToScreenX(segment.endPos())
                - view(ctx).timeline().timeToScreenX(segment.startPos());
    }

    /** The section marker at {@code index}, on the section row. */
    private static float[] sectionPoint(TestContext ctx, int index) {
        MontageDocument.Section section = doc(ctx).sections().get(index);
        UIElement lane = lane(ctx, "es_montage_lane_section");
        return new float[]{view(ctx).timeline().timeToScreenX(section.time()),
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    /** The one notify on lane 0. */
    private static float[] notifyPoint(TestContext ctx) {
        ClipDocument.Notify notify = doc(ctx).notifies().get(0);
        UIElement lane = lane(ctx, "es_clip_lane_notify");
        return new float[]{view(ctx).timeline().timeToScreenX(notify.time()),
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    /**
     * Every string row in the Details pane. A section pushes exactly one — its name — so this both
     * finds it and says, by its count, that the pane is showing a section and nothing else.
     */
    /** Every number row in the Details pane, in the order the panel added them. */
    private static final String POSE_AT_ZERO = "pose_at_zero";

    /**
     * Every joint's model matrix of the preview rig, flattened — what a scrub has to change. Read
     * the way the renderer reads it ({@link EsUiTest#renderedPose}), not off the driver: the two
     * can differ, and the screen is what the author sees.
     */
    private static float[] poseSnapshot(TestContext ctx) {
        var pose = EsUiTest.renderedPose(view(ctx).preview().previewRoot());
        if (pose == null) {
            var driver = view(ctx).preview().driver();
            pose = driver == null ? null : driver.modelPose();
        }
        if (pose == null) {
            return null;
        }
        float[] out = new float[pose.size() * 16];
        float[] cell = new float[16];
        for (int joint = 0; joint < pose.size(); joint++) {
            pose.matrix(joint).get(cell);
            System.arraycopy(cell, 0, out, joint * 16, 16);
        }
        return out;
    }

    private static float poseDelta(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return Float.NaN;
        }
        float max = 0f;
        for (int i = 0; i < a.length; i++) {
            max = Math.max(max, Math.abs(a[i] - b[i]));
        }
        return max;
    }

    private static List<NumberConfigurator> numberRows(TestContext ctx) {
        List<NumberConfigurator> found = new java.util.ArrayList<>();
        collectRows(view(ctx).details(), NumberConfigurator.class, found);
        return found;
    }

    private static <T> void collectRows(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collectRows(child, type, out);
        }
    }

    private static List<StringConfigurator> stringRows(TestContext ctx) {
        List<StringConfigurator> found = new java.util.ArrayList<>();
        collectStringRows(view(ctx).details(), found);
        return found;
    }

    private static void collectStringRows(UIElement element, List<StringConfigurator> out) {
        if (element instanceof StringConfigurator row) {
            out.add(row);
        }
        for (UIElement child : element.getChildren()) {
            collectStringRows(child, out);
        }
    }

    private static UIElement lane(TestContext ctx, String idPrefix) {
        List<UIElement> lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), idPrefix);
        ctx.require("a " + idPrefix + " lane is on screen", !lanes.isEmpty());
        return lanes.get(0);
    }
}
