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
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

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
                .check("stopped: playhead at 0 and no instance left", ctx -> view(ctx).state().playhead() == 0f
                        && view(ctx).preview().montages().instances().isEmpty());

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
        UIElement lane = slotLane(ctx);
        return new float[]{lane.getPositionX() + lane.getSizeWidth() * fraction,
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    /** A point inside segment {@code index}'s block, {@code fraction} of the way along it. */
    private static float[] blockPoint(TestContext ctx, int index, float fraction) {
        MontageDocument.Segment segment = segments(ctx).get(index);
        UIElement lane = slotLane(ctx);
        float x = view(ctx).timeline().timeToScreenX(segment.startPos() + segment.length() * fraction);
        return new float[]{x, lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    @SuppressWarnings("unused")
    private static ClipDocument.Notify firstNotify(TestContext ctx) {
        return doc(ctx).notifies().get(0);
    }
}
