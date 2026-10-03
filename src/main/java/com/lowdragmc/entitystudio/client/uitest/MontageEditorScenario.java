package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.notify.FxColorDrive;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.lowdraglib2.math.GradientColor;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigPropertyType;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.Gradient;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.HDRConstantColor;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator;
import org.jetbrains.annotations.Nullable;
import com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview;
import org.joml.Vector3f;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorView;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageFiles;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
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

import java.util.ArrayList;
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

    /**
     * Per-channel slack when counting the rig's blue — 4, not the 8 it was, because the scene grid's
     * Z axis is seven off {@code BONE_COLOR} on red. See {@code ClipAuthoringScenario.BONE_TOLERANCE}.
     */
    private static final int BONE_TOLERANCE = 4;

    private static final String PATH = "montage_path";
    private static final String CLIP_A = "clip_a";
    private static final String CLIP_B = "clip_b";
    private static final String ORDER_BEFORE = "order_before";
    private static final String PLAYHEAD_SEEN = "playhead_seen";
    private static final String NOTIFY = "notify";
    private static final String PUSHED = "details_pushed";
    private static final String BOX_FROM = "box_from";
    private static final String BOX_TO = "box_to";
    private static final String DRAG_BONE = "drag_bone";
    private static final String HISTORY_BEFORE_DROP = "history_before_drop";
    /** The user's Photon effect, the one the other FX scenarios play. */
    private static final String TEST_FX = "photon:test";
    private static final String FX_WINDOW_ID = "fx_window_id";
    private static final String DRIVE_OBJECT = "drive_object";
    private static final String DRIVE_SLOT = "drive_slot";
    private static final String DRIVE_COLOR = "drive_color";
    private static final String DRIVE_PROPERTY = "drive_property";
    private static final String DRIVE_FUNCTIONS = "drive_functions";
    private static final String DRIVE_AUTHORED = "drive_authored";
    private static final String PROBE_RIG_BEFORE = "probe_rig_before";
    /** A per-bone table name nothing in the library can ever carry — see the group that uses it. */
    private static final String ABSENT_PROFILE = "NoSuchTableOnAnyRig";
    private static final String PROBE_PROFILE = "ProbeUpperBody";
    private static final String PROBE_MASK = "ProbeMask";
    private static final String FX_AT_EARLY = "fx_at_early";
    private static final String FX_AT_LATE = "fx_at_late";
    private static final String SLOTS_BEFORE = "slots_before";
    private static final String LENGTH_BEFORE = "length_before";
    private static final String BLOCK_WIDTH = "block_width";
    private static final String RENAMED_FROM = "renamed_from";
    /** What the warp window is aimed at in §5b — typed a character at a time into its Warp Target field. */
    private static final String WARP_TARGET_TYPED = "target";
    private static final String LOOP_TARGET = "loop_target";
    private static final String NAME_ROW = "name_row";
    private static final String LOOP_ROW = "loop_row";
    private static final String RM_CLIP_PATH = "rm_clip_path";
    private static final String RM_SEGMENT_AT = "rm_segment_at";
    private static final String RM_HOME = "rm_home";
    /** §13's clip that only rises: how far, in blocks over its one second. */
    private static final float RISE = 2f;
    private static final String RISE_CLIP_PATH = "rise_clip_path";
    private static final String RISE_AT = "rise_at";
    private static final String RISE_FROM = "rise_from";
    private static final String ADDED_SLOT_KEY = "added_slot_key";
    /** §5b2's window on the notify lane, and where it stood before each drag. */
    private static final String WINDOW_ID = "window_id";
    private static final String WINDOW_BEFORE = "window_before";
    private static final String REBUILDS_AT = "rebuilds_at";
    /** Typed one character at a time into the section's name row. */
    private static final String RENAMED_TO = "Recover";
    /**
     * What {@code MontageDocument.addSection} calls the section added below — {@code "Section"} and
     * the count. Written out because the backspace loop that deletes it is unrolled at
     * {@code define()} time and needs its length; a {@code require} in the step that reads the real
     * name keeps the two honest.
     */
    private static final String ADDED_SECTION_NAME = "Section2";
    private static final float EPS = 1e-3f;
    /** Light pixels in the viewport's top-left corner with Display Info switched off, and with it on. */
    private static final String STATS_PIXELS_OFF = "stats_pixels_off";
    private static final String STATS_PIXELS_ON = "stats_pixels_on";
    /** Where the montage's own curve gets its first key — inside the montage, clear of the notify at 0.1. */
    private static final float CURVE_TIME = 0.6f;
    /**
     * What a click a quarter down the graph must produce: the default range is {@code [-1, 1]}, so a
     * quarter down is {@code -1 + 2 * 0.75}. Halfway would be 0, which an implementation that ignored
     * the cursor's y would also produce.
     */
    private static final float CURVE_VALUE = 0.5f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "montage", "resource").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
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
        // ⚠️ The View options are the EDITOR's settings now (EditorPrefs), so they survive the tab,
        // the scenario and the run. Every scenario that reads one has to say what it starts from
        // rather than trusting a default — §10 turns them on itself.
        s.step("start from a known viewport", ctx -> {
            state(ctx).setScrubFx(false);
            state(ctx).setClearFxOnLoop(false);
            state(ctx).setShowSkeleton(true);
        });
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
        // ⚠️ Through the section lane's own right-click menu and the Details pane's Next Section
        // combo, not through SectionTrackEditor.addAt and MontageDocument.setSectionNext. Calling
        // the document is a test of the document; the two things an author actually touches — the
        // menu leaf that carries addAt, and the selector whose candidate list is built from the
        // sections — were the parts nothing pressed, and a leaf wired to nothing or a combo built
        // with the wrong candidates looked exactly like this scenario passing.
        s.step("park the playhead where the second clip starts, so the click has something to snap to",
                        ctx -> view(ctx).timeline().setPlayhead(segments(ctx).get(1).startPos()))
                .settleMs(200);
        EsUiTest.rightClickPoint(s, "right-click the section lane there",
                ctx -> sectionLanePoint(ctx, segments(ctx).get(1).startPos()));
        s.settleMs(400)
                .step("let the menu come up", ctx -> {})
                .check("the lane offers exactly one entry, and it is the one that adds a section", ctx -> {
                    List<String> said = EsUiTest.menuLeaves(ctx);
                    ctx.log("menu says " + said);
                    return said.size() == 1 && said.get(0).contains("New Montage Section at");
                });
        EsUiTest.clickMenuLeaf(s, "pick New Montage Section", "New Montage Section");
        s.settleMs(400)
                .step("let the section land and the Details pane follow it", ctx -> {})
                .check("two sections, the first auto-linked to the new one", ctx -> {
                    List<MontageDocument.Section> sections = doc(ctx).sections();
                    // the menu adds at the SNAPPED click time; the playhead is a snap candidate and
                    // the click was on its pixel, so this is a couple of pixels' worth of tolerance
                    // rather than the document's own EPS
                    float tolerance = Math.max(EPS, 2f / view(ctx).timeline().scale());
                    ctx.log("sections = " + sections.stream().map(x -> x.name() + "@" + x.time() + ">" + x.next()).toList()
                            + ", wanted " + segments(ctx).get(1).startPos() + " ±" + tolerance);
                    return sections.size() == 2 && sections.get(0).time() == 0f
                            && sections.get(0).next().equals(sections.get(1).name())
                            && Math.abs(sections.get(1).time() - segments(ctx).get(1).startPos()) < tolerance;
                })
                .check("and the new section is what the Details pane shows", ctx -> view(ctx).details().pushedConfigurable() != null)
                .check("its Next Section combo offers None and every section, the new one included",
                        ctx -> {
                            List<String> candidates = nextSectionCandidates(ctx);
                            ctx.log("Next Section offers " + candidates);
                            return candidates.size() == doc(ctx).sections().size() + 1
                                    && candidates.contains("")
                                    && candidates.contains(doc(ctx).sections().get(0).name())
                                    && candidates.contains(doc(ctx).sections().get(1).name());
                        })
                .step("remember what the first section is called", ctx ->
                        ctx.put(LOOP_TARGET, doc(ctx).sections().get(0).name()))
                .step("open the Next Section combo", ctx -> {
                    UIElement selector = nextSectionRow(ctx).selector;
                    float x = selector.getPositionX() + selector.getSizeWidth() / 2f;
                    float y = selector.getPositionY() + selector.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                })
                .settleMs(300)
                .step("let the dropdown lay itself out", ctx -> {})
                .check("the dropdown is up", ctx -> nextSectionRow(ctx).selector.isOpen())
                .step("pick the first section, making a loop", ctx -> {
                    UIElement item = candidateLabelled(ctx, ctx.get(LOOP_TARGET));
                    ctx.require("the dropdown offers " + ctx.<String>get(LOOP_TARGET), item != null);
                    float x = item.getPositionX() + item.getSizeWidth() / 2f;
                    float y = item.getPositionY() + item.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                })
                .settleMs(300)
                .check("the pick went into the document: the second section now leads back to the first",
                        ctx -> {
                            List<MontageDocument.Section> sections = doc(ctx).sections();
                            ctx.log("links = " + sections.stream().map(x -> x.name() + ">" + x.next()).toList());
                            return sections.get(1).next().equals(ctx.<String>get(LOOP_TARGET));
                        })
                .step("put the playhead back to 0, where the preview steps below start from",
                        ctx -> view(ctx).timeline().setPlayhead(0f))
                .settleMs(200)
                .screenshot("63_montage_sections");

        // ---- 5. the preview plays it through the links, and a notify lights on the way
        s.step("give the preview the clip's own rig", ctx -> {
                    String ref = ctx.get(CLIP_A);
                    Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
                    IResourcePath path = IResourcePath.parse(ref);
                    ctx.require("the clip resolves", clip != null && path != null);
                    PreviewSubject subject = PreviewSubjects.infer(path, clip, null, "");
                    ctx.log("subject = " + subject);
                    ctx.require("the clip's source is known", subject.isSourceModel());
                    view(ctx).state().setPreviewSubject(subject);
                    view(ctx).state().setPreviewSkeletonRef("");
                })
                .waitUntil("the preview resolved the rig", ctx -> view(ctx).preview().previewedSkeleton() != null)
                .step("put a notify early on the first lane", ctx -> {
                    ClipTrack lane = row(ctx, "notify:0");
                    NotifyTrackEditor.INSTANCE.addAt(view(ctx).timeline(), lane, view(ctx).timeline().stateForTest(lane), 0.1f);
                    ctx.put(NOTIFY, doc(ctx).notifies().get(0));
                })
                .settleMs(200);

        // ---- 5a. a montage's notify menu offers what a clip's never does: Montage Notify Window,
        // the type whose placement rule is "montage only" (UAnimNotify_PlayMontageNotify::CanBePlaced)
        // — and whose Details hide the Branching Point switch, because it is one by nature
        EsUiTest.rightClickPoint(s, "right-click empty space on the notify lane", ctx -> notifyLanePoint(ctx, 0.4f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify State...", "Add Notify State...");
        s.settleMs(300)
                .check("Add Notify State... lists Montage Notify Window on a montage", ctx -> {
                    List<String> said = EsUiTest.menuLeaves(ctx);
                    ctx.log("entries " + said);
                    return said.contains("Montage Notify Window") && said.contains("New Notify State...");
                });
        EsUiTest.clickMenuLeaf(s, "pick Montage Notify Window", "Montage Notify Window");
        s.settleMs(400)
                .check("it landed as a window that is a branching point by nature", ctx -> {
                    var notifies = doc(ctx).notifies();
                    var placed = notifies.size() == 2 ? notifies.get(1) : null;   // sorted by time: the 0.1 s one first
                    ctx.log("notifies " + notifies.size()
                            + (placed == null ? "" : ", placed " + placed.type() + " at " + placed.time()));
                    return placed != null && placed.instance() instanceof MontageNotifyWindow && placed.isState()
                            && placed.toEvent(doc(ctx).duration()).isBranchingPoint()
                            && Math.abs(placed.time() - 0.4f) < 0.1f;
                })
                .check("and its Details hide the Branching Point switch", ctx -> {
                    List<BooleanConfigurator> booleans = new java.util.ArrayList<>();
                    collectRows(view(ctx).details(), BooleanConfigurator.class, booleans);
                    ctx.log("boolean rows " + booleans.size());
                    return booleans.size() == 3;   // dedicated server, follower, fire in editor
                })
                .step("undo it, so the play below meets the one notify it expects",
                        ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("one notify again", ctx -> doc(ctx).notifies().size() == 1);

        // ---- 5b. a Motion Warping window (doc 34): a window whose name is the warp target it lunges
        // onto — typed into its Details, and worn by its bar on the lane, so an author reads which
        // target a window is aimed at without opening it
        EsUiTest.rightClickPoint(s, "right-click empty notify-lane space for a warp window", ctx -> notifyLanePoint(ctx, 0.55f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify State... for it", "Add Notify State...");
        s.settleMs(300)
                .check("Add Notify State... lists Motion Warping", ctx -> {
                    List<String> said = EsUiTest.menuLeaves(ctx);
                    ctx.log("entries " + said);
                    return said.contains("Motion Warping");
                });
        EsUiTest.clickMenuLeaf(s, "pick Motion Warping", "Motion Warping");
        s.settleMs(400)
                .check("it landed as a warp window, aimed at nothing yet", ctx -> {
                    var notifies = doc(ctx).notifies();
                    var placed = notifies.size() == 2 ? notifies.get(1) : null;
                    ctx.log("notifies " + notifies.size()
                            + (placed == null ? "" : ", placed " + placed.type() + " at " + placed.time()));
                    return placed != null && placed.instance() instanceof MotionWarpNotify warp && placed.isState()
                            && warp.warpTargetName().isEmpty() && Math.abs(placed.time() - 0.55f) < 0.1f;
                })
                .check("and its Details lead with the Warp Target field, the window's identity", ctx -> {
                    List<StringConfigurator> rows = stringRows(ctx);
                    ctx.log("string rows " + rows.size());
                    return !rows.isEmpty();
                })
                .step("click into the Warp Target field", ctx -> {
                    StringConfigurator row = stringRows(ctx).get(0);
                    UIElement field = row.textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                });
        for (int i = 0; i < WARP_TARGET_TYPED.length(); i++) {
            char typed = WARP_TARGET_TYPED.charAt(i);
            s.step("type " + typed, ctx -> ctx.input().charTyped(typed, 0));
        }
        s.step("commit with Enter", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                })
                .settleMs(300)
                .check("the window is aimed at '" + WARP_TARGET_TYPED + "', and that is the label its bar wears", ctx -> {
                    var notifies = doc(ctx).notifies();
                    var placed = notifies.size() == 2 ? notifies.get(1) : null;
                    String label = placed == null ? null : placed.label();
                    ctx.log("target " + (placed != null && placed.instance() instanceof MotionWarpNotify warp
                            ? warp.warpTargetName() : "?") + ", label " + label);
                    return placed != null && placed.instance() instanceof MotionWarpNotify warp
                            && WARP_TARGET_TYPED.equals(warp.warpTargetName()) && WARP_TARGET_TYPED.equals(label);
                })
                // user's ask, 2026-10-04: a blend shape's curve is drawn under Custom only — the window's Added
                // Translation Easing too, as Unreal's EditConditionHides does (RootMotionModifier.h:384-386)
                .check("its Added Translation Easing draws every shape, and no curve under the default", ctx -> {
                    var easing = warpEasing(ctx);
                    int curves = curveEditors(ctx);
                    ctx.log("easing row " + easing + ", curve editors " + curves);
                    return easing != null && easing.selector.getValue() != AlphaBlendOption.CUSTOM
                            && firstOfType(easing, BlendCurveConfigurator.Swatch.class) != null && curves == 0;
                })
                .step("pick Custom for it", ctx -> warpEasing(ctx).selector.setSelected(AlphaBlendOption.CUSTOM))
                .settleMs(300)
                .check("and the curve to draw is under it now", ctx -> {
                    int curves = curveEditors(ctx);
                    ctx.log("curve editors " + curves);
                    return curves == 1;
                })
                .screenshot("60b_montage_warp_window")
                // ⚠️ Undone until the window is gone, not a counted number of times: the name was
                // typed a character at a time and the row may have committed each one as its own
                // history entry, and the play below needs the one notify it expects
                .step("undo it all, so the play below meets the one notify it expects", ctx -> {
                    var history = EsUiTest.editor(ctx).historyView;
                    int undone = 0;
                    while (doc(ctx).notifies().size() > 1 && undone++ < 12) {
                        history.undo();
                    }
                    ctx.log("undone " + undone + " times");
                })
                .settleMs(300)
                .check("one notify again", ctx -> {
                    ctx.log("notifies " + doc(ctx).notifies().size());
                    return doc(ctx).notifies().size() == 1;
                });
        // a notify with a transform of its own borrows the viewport's gizmo — which a montage's
        // viewport otherwise has not got at all — and a click on anything else hands it back
        EsUiTest.rightClickPoint(s, "right-click empty notify-lane space for an effect", ctx -> notifyLanePoint(ctx, 0.7f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify... for an effect", "Add Notify...");
        s.settleMs(300);
        EsUiTest.clickMenuLeaf(s, "pick Play Photon FX", "Play Photon FX");
        s.settleMs(400)
                .check("a Play Photon FX landed, and the viewport's gizmo came on for it, bar and all", ctx -> {
                    var notifies = doc(ctx).notifies();
                    var target = view(ctx).preview().gizmoTarget();
                    boolean bar = view(ctx).preview().sceneEditor().gizmoBar.isDisplayed();
                    ctx.log("notifies " + notifies.size() + ", gizmo "
                            + (target == null ? null : target.getClass().getSimpleName()) + ", bar shown " + bar);
                    return notifies.size() == 2
                            && target instanceof com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyOffsetHandle
                            && bar;
                });
        // the Skeleton pane lists the previewed rig, filters it, and a row dragged onto the effect's
        // Bone field names the bone — no typing, no typo; a name the rig has not got is flagged
        s.step("bring the Skeleton pane up", ctx -> {
                    var parent = view(ctx).skeletonPanel().getParent();
                    ctx.require("the skeleton pane is docked in a view",
                            parent instanceof com.lowdragmc.lowdraglib2.editor.ui.View);
                    var pane = (com.lowdragmc.lowdraglib2.editor.ui.View) parent;
                    ctx.require("that view is in a container", pane.getViewContainer() != null);
                    pane.getViewContainer().selectView(pane);
                })
                .settleMs(300);
        // the rows follow the previewed rig, which resolves on its own frame; the pane builds them
        // on its first ticks after it is shown
        s.timeoutMs(5_000).waitUntil("it lists every bone of the previewed rig", ctx -> {
            var rig = view(ctx).preview().previewedSkeleton();
            var tree = view(ctx).skeletonPanel().tree();
            var rows = tree.bonesForTest();
            ctx.log("rig " + (rig == null ? "none" : rig.jointCount() + " joints") + ", tree built from "
                    + (tree.rigForTest() == null ? "none" : "a rig") + ", rows " + rows.size());
            return rig != null && tree.rigForTest() == rig && rows.size() == rig.jointCount();
        });
        s.step("filter it to the root bone's name", ctx -> {
                    var rig = view(ctx).preview().previewedSkeleton();
                    ctx.require("a rig is previewed", rig != null);
                    String root = "";
                    for (int i = 0; i < rig.jointCount(); i++) {
                        if (rig.joint(i).parent() < 0) {
                            root = rig.joint(i).name();
                            break;
                        }
                    }
                    ctx.put(DRAG_BONE, root);
                    view(ctx).skeletonPanel().tree().searchField().setValue(root, true);
                })
                .settleMs(300)
                .check("the filter leaves the match and nothing that does not contain it", ctx -> {
                    var rows = view(ctx).skeletonPanel().tree().bonesForTest();
                    String root = ctx.get(DRAG_BONE);
                    ctx.log("filtered by '" + root + "': " + rows);
                    return rows.contains(root) && rows.stream().allMatch(r -> r.toLowerCase().contains(root.toLowerCase()));
                })
                .step("clear the filter", ctx -> view(ctx).skeletonPanel().tree().searchField().setValue("", true))
                .settleMs(300)
                // clicking a bone puts the viewport on it: the rig is drawn through the body with
                // that bone white, the way the clip editor's tree focuses a joint — and the top bar's
                // Bones switch takes the drawing away and brings it back. Counted in pixels: within
                // BONE_TOLERANCE the bone colour is drawn by nothing else in this viewport, and the
                // switch has to be pressed, not only exist.
                // ⚠️ "none" is a bound, not zero, for whatever of the model's own shading lands in
                // the colour. A drawn rig is a few thousand.
                .check("no rig is drawn while no bone is focused", ctx -> {
                    int bone = EsUiTest.countPixels(view(ctx).preview(),
                            com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                    ctx.log("bone-coloured pixels before any click: " + bone + ", focused " + state(ctx).focusedBone());
                    return bone < 20 && state(ctx).focusedBone() == null;
                })
                .step("click the root bone's row", ctx -> pressToggle(ctx, "#es_montage_bone_" + ctx.<String>get(DRAG_BONE)))
                .settleMs(200)
                .check("the Skeleton pane focused it", ctx -> {
                    ctx.log("focused bone: " + state(ctx).focusedBone());
                    return ctx.<String>get(DRAG_BONE).equals(state(ctx).focusedBone());
                })
                .timeoutMs(5_000).waitUntil("and the viewport draws the rig", ctx -> {
                    int bone = EsUiTest.countPixels(view(ctx).preview(),
                            com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                    ctx.log("bone-coloured pixels: " + bone);
                    return bone > 100;
                });
        // through the top bar's View menu, which is where the three switches went — one button, an
        // entry each, a tick for what is on
        EsUiTest.pickViewOption(s, "turn Bones off from the View menu", "#es_montage_view_options", "Bones");
        s.settleMs(200)
                .check("the option is off", ctx -> !state(ctx).showSkeleton())
                .timeoutMs(5_000).waitUntil("and the rig is gone from the viewport", ctx -> {
                    int bone = EsUiTest.countPixels(view(ctx).preview(),
                            com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                    ctx.log("bone-coloured pixels with the option off: " + bone);
                    return bone < 20;
                });
        EsUiTest.pickViewOption(s, "pick it again", "#es_montage_view_options", "Bones");
        s.settleMs(200)
                .timeoutMs(5_000).waitUntil("and the rig is back", ctx -> state(ctx).showSkeleton()
                        && EsUiTest.countPixels(view(ctx).preview(),
                        com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE) > 100)
                .step("remember the history depth before the drop", ctx ->
                        ctx.put(HISTORY_BEFORE_DROP, EsUiTest.editor(ctx).historyView.getUndoStack().size()));
        EsUiTest.drag(s, "drag the root bone's row onto the effect's Bone field",
                ctx -> {
                    var bounds = ctx.el("#es_montage_bone_" + ctx.<String>get(DRAG_BONE)).bounds();
                    return new float[]{bounds.centerX(), bounds.centerY()};
                },
                ctx -> {
                    var row = boneRow(ctx);
                    ctx.require("the effect's Bone field is in Details", row != null);
                    return new float[]{row.textField.getPositionX() + row.textField.getSizeWidth() / 2f,
                            row.textField.getPositionY() + row.textField.getSizeHeight() / 2f};
                });
        s.settleMs(300)
                .check("the notify names that bone now, the field shows it, and the rig knows it", ctx -> {
                    var effect = playEffect(ctx);
                    var row = boneRow(ctx);
                    String bone = ctx.get(DRAG_BONE);
                    ctx.log("bone '" + (effect == null ? "-" : effect.bone()) + "', field '"
                            + (row == null ? "-" : row.textField.getText()) + "', unknown " + (row != null && row.isUnknown()));
                    return effect != null && effect.bone().equals(bone) && row != null
                            && row.textField.getText().equals(bone) && !row.isUnknown();
                })
                .check("the drop is one undo step", ctx -> {
                    int before = ctx.get(HISTORY_BEFORE_DROP);
                    int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
                    ctx.log("undo stack across the drop: " + before + " -> " + now);
                    return now == before + 1;
                })
                // a Play Photon FX fires its FX and lets go of it, so an FX whose emitter loops on
                // its own never ends — the Details pane says so in red, exactly when the chosen FX
                // is one (Photon's emitters loop by default; Unreal refuses such a system, we warn)
                .check("the looping line under the picker shows exactly when the FX has a looping emitter", ctx -> {
                    var plays = playEffect(ctx);
                    var hint = ctx.el("#es_notify_fx_looping");
                    boolean loops = com.lowdragmc.entitystudio.client.fx.FxPickers.hasLoopingEmitter(plays.fx());
                    ctx.log("fx '" + plays.fx() + "' looping emitter: " + loops + ", hint shown: " + hint.isVisible());
                    return hint.isVisible() == loops;
                })
                .step("point it at an id no .fx answers to", ctx -> {
                    var item = playEffectItem(ctx);
                    ((PlayPhotonFxNotify) item.instance()).setFx("es:nothing_here");
                })
                .settleMs(200)
                .check("and the line goes away", ctx -> !ctx.el("#es_notify_fx_looping").isVisible())
                .step("and back at the test fx", ctx -> {
                    var item = playEffectItem(ctx);
                    ((PlayPhotonFxNotify) item.instance()).setFx(TEST_FX);
                })
                .settleMs(200)
                .check("and it follows", ctx -> ctx.el("#es_notify_fx_looping").isVisible()
                        == com.lowdragmc.entitystudio.client.fx.FxPickers.hasLoopingEmitter(TEST_FX))
                .step("give it a bone no rig has", ctx -> {
                    var item = playEffectItem(ctx);
                    ((PlayPhotonFxNotify) item.instance()).setBone("nope_bone");
                    doc(ctx).notifyEdited();
                })
                .settleMs(300)
                .check("the field says so", ctx -> {
                    var row = boneRow(ctx);
                    ctx.log("field '" + (row == null ? "-" : row.textField.getText()) + "', unknown " + (row != null && row.isUnknown()));
                    return row != null && row.textField.getText().equals("nope_bone") && row.isUnknown();
                })
                .step("bring Basic Settings back up", ctx -> {
                    var pane = (com.lowdragmc.lowdraglib2.editor.ui.View) view(ctx).basicSettings().getParent();
                    pane.getViewContainer().selectView(pane);
                });
        EsUiTest.clickPoint(s, "click the second section marker instead", ctx -> sectionPoint(ctx, 1));
        s.settleMs(300)
                .check("the gizmo went with the selection, bar and all", ctx -> {
                    var target = view(ctx).preview().gizmoTarget();
                    boolean bar = view(ctx).preview().sceneEditor().gizmoBar.isDisplayed();
                    ctx.log("gizmo " + target + ", bar shown " + bar);
                    return target == null && !bar;
                })
                .step("undo the drop", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("the bone is empty again", ctx -> {
                    var effect = playEffect(ctx);
                    ctx.log("bone after undo '" + (effect == null ? "-" : effect.bone()) + "'");
                    return effect != null && effect.bone().isEmpty();
                })
                .step("undo the effect notify", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("one notify again, the effect gone", ctx -> doc(ctx).notifies().size() == 1)
                // ⚠️ the undo rebuilt the list, and the lit-notify check below matches by identity
                .step("hold the notify that is there now", ctx -> ctx.put(NOTIFY, doc(ctx).notifies().get(0)));
        EsUiTest.clickPoint(s, "click the named notify", ctx -> notifyPoint(ctx));
        s.settleMs(300)
                .check("a named notify on a montage does get the Branching Point switch", ctx -> {
                    List<BooleanConfigurator> booleans = new java.util.ArrayList<>();
                    collectRows(view(ctx).details(), BooleanConfigurator.class, booleans);
                    ctx.log("boolean rows " + booleans.size());
                    return booleans.size() == 4;
                });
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
        EsUiTest.clickPoint(s, "press To Front", EsUiTest.at("#es_montage_to_start"));
        s.settleMs(200)
                // Persona's ToFront while paused: back to 0, showing frame 0 — the preview keeps an
                // instance alive so that the next scrub has something to move, so this is
                // paused-at-zero, not empty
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
        s.step("click into the End Time row", ctx -> {
                    ctx.put(PUSHED, view(ctx).details().pushedConfigurable());
                    UIElement field = numberRows(ctx).get(1).textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                })
                .check("it took the keyboard, and shows the window the segment actually has", ctx -> {
                    NumberConfigurator row = numberRows(ctx).get(1);
                    float shown = Float.parseFloat(row.textField.getText());
                    ctx.log("End Time reads '" + row.textField.getRawText() + "', segment ends at "
                            + segments(ctx).get(0).animEnd());
                    // ⚠️ Against the document, not merely "not empty": a row wired to the wrong
                    // supplier would show a plausible number and everything below would agree with it
                    return row.textField.isFocused()
                            && Math.abs(shown - segments(ctx).get(0).animEnd()) < 1e-2f;
                });
        // ⚠️⚠️ <b>All of this is ONE step, and it has to be.</b> Every other typing sequence in
        // this scenario is driven a character at a time, which is what catches a row rebuilt under
        // the cursor — but a segment's rows cannot be driven that way, by design.
        // {@code SlotTrackEditor.segmentEdit} rebuilds the Details pane whenever a keystroke leaves
        // the document unchanged ("the row shows what was typed until told otherwise"), and typing
        // 0.3 produces two such keystrokes on the way: a bare 0 is refused (an end at the start is
        // not a window) and so is "0.", which parses to the same number. Spread over frames the row
        // is therefore replaced under the caret after the first character and the rest go nowhere.
        // That is a real limit on what an author can type into this row rather than something to
        // route around in a test, and it is worth its own look; in one step every keystroke lands
        // before the rebuild does, which is also what a paste or a held key does.
        //
        // The character-by-character coverage this row cannot have is carried by the loop-count row
        // below and the section-name row further down, whose edit paths do not rebuild on a no-op.
        s.step("clear it and type 0.3, as an author would", ctx -> {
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
                    var selected = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "sections:0")));
                    Object now = view(ctx).details().pushedConfigurable();
                    ctx.log("sections selected = " + selected.size());
                    return selected.size() == 1 && now != null && now != ctx.get(PUSHED);
                })
                .step("remember what the pane holds now", ctx -> ctx.put(PUSHED, view(ctx).details().pushedConfigurable()));
        EsUiTest.clickPoint(s, "click the notify", ctx -> notifyPoint(ctx));
        s.settleMs(300)
                .check("and so did the notify", ctx -> {
                    var selected = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "notify:0")));
                    Object now = view(ctx).details().pushedConfigurable();
                    return selected.size() == 1 && now != null && now != ctx.get(PUSHED);
                })
                // ⚠️ ONE selection for the whole timeline. The section clicked before and the block
                // before that used to stay selected beside the notify — three things "selected" and
                // one of them inspected, and Delete would have taken whichever row was asked first
                .check("and a plain click let the section and the block go", ctx -> {
                    var sections = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "sections:0")));
                    var block = com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "slot:DefaultSlot")));
                    ctx.log("sections still selected = " + sections.size() + ", block still selected = " + (block != null));
                    return sections.isEmpty() && block == null;
                })
                // and the one box selects across rows of different kinds: a notify and a block
                // ⚠️ The whole empty run before the notify is the notify's own time, 0.1s — about 9px
                // on a view fitted to this montage. This named a time (0.05s) and asked for 8px of
                // clearance, which is most of the run: it passed by a fraction of a pixel and a window
                // one pixel narrower turned it red. Start at the lane's left edge, which is as far from
                // the notify as the row goes, and ask for what the step actually needs — that the press
                // land outside the marker, which is POINT_WIDTH wide about its own time.
                .step("start a box on empty notify-lane space, before the notify", ctx -> {
                    UIElement lane = lane(ctx, "es_clip_lane_notify");
                    float x = Math.max(lane.getPositionX() + 2f, view(ctx).timeline().timeToScreenX(0f) + 1f);
                    float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
                    float nearest = (float) doc(ctx).notifies().stream()
                            .mapToDouble(n -> Math.abs(view(ctx).timeline().timeToScreenX(n.time()) - x))
                            .min().orElse(Float.MAX_VALUE);
                    ctx.log("the nearest notify is drawn " + nearest + "px from the box's corner");
                    ctx.require("no notify is drawn there", nearest > 1f
                            + com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor.POINT_WIDTH / 2f);
                    ctx.put(BOX_FROM, new float[]{x, y});
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().dragTo(x + 3, y + 2, Keys.MOUSE_LEFT);
                })
                .step("drag it into the first block on the slot row", ctx -> {
                    float[] to = blockPoint(ctx, 0, 0.6f);
                    ctx.put(BOX_TO, to);
                    ctx.input().dragTo(to[0], to[1], Keys.MOUSE_LEFT);
                })
                .step("release it", ctx -> {
                    float[] to = ctx.get(BOX_TO);
                    ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT);
                }).settleMs(300)
                .check("the notify and the block are both selected, and Details show neither", ctx -> {
                    var notify = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "notify:0")));
                    var block = com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "slot:DefaultSlot")));
                    ctx.log("notifies selected = " + notify.size() + ", block = "
                            + (block == null ? "none" : block.clipRef()) + ", pushed = "
                            + (view(ctx).details().pushedConfigurable() != null));
                    return notify.size() == 1 && block == segments(ctx).get(0)
                            && view(ctx).details().pushedConfigurable() == null;
                });
        EsUiTest.clickPoint(s, "click the notify once more", ctx -> notifyPoint(ctx));
        s.settleMs(300)
                .check("and it alone is selected again", ctx -> {
                    var block = com.lowdragmc.entitystudio.gui.editor.montage.SlotTrackEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "slot:DefaultSlot")));
                    return block == null && view(ctx).details().pushedConfigurable() != null
                            && com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "notify:0"))).size() == 1;
                })
                .screenshot("66_montage_details_switching");

        // ---- 5b2. On a MONTAGE the sections and the notifies are ELEMENTS too — the same
        // PointLaneEditor the clip's lanes use, so each emits {@code es_montage_item_<track>_<i>}.
        // Nothing here touched them: every montage assertion aimed at a time and read the document
        // back afterwards, so a montage lane that drew no items at all — or drew them at the wrong
        // width — read exactly like this scenario passing. The clip's half is NotifyTrackScenario
        // §4e; this is the montage's, on the montage's own timeline.
        EsUiTest.rightClickPoint(s, "right-click free notify-lane space for a window",
                ctx -> notifyLanePoint(ctx, doc(ctx).duration() * 0.4f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify State... for a window", "Add Notify State...");
        s.settleMs(300);
        EsUiTest.clickMenuLeaf(s, "pick New Notify State...", "New Notify State...");
        s.settleMs(400)
                .step("give it a quarter of the montage's width, and remember it", ctx -> {
                    ClipDocument.NotifyItem window = null;
                    for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
                        if (item.isState()) {
                            window = item;
                        }
                    }
                    ctx.require("a window landed on the notify lane", window != null);
                    // a fraction of the montage rather than a literal second: the fixture's length
                    // is whatever two clips out of the user's library happen to add up to
                    float width = doc(ctx).duration() * 0.25f;
                    doc(ctx).setNotifyDuration(window, width);
                    ctx.require("it took the width asked for: " + window.duration() + " vs " + width,
                            Math.abs(window.duration() - width) < EPS);
                    ctx.put(WINDOW_ID, window.id());
                    ctx.log("window at " + window.time() + " for " + window.duration()
                            + " of a " + doc(ctx).duration() + " s montage");
                })
                .settleMs(300)
                .check("the montage timeline holds four items — two sections, two notifies", ctx -> {
                    // ⚠️ FOUR, not `sections().size() + notifies().size()`. The lanes build their
                    // items FROM the document, so an expectation read back OUT of the document is
                    // the same number twice: a lane that drew the sections onto the notify row
                    // would total four all the same. The scenario knows what is in the document
                    // here — §4 added the second section, §5 the named notify, this group the
                    // window — so the literal is the honest expectation, and the document counts
                    // are required separately.
                    ctx.require("two sections and two notifies at this point: "
                                    + doc(ctx).sections().size() + " / " + doc(ctx).notifies().size(),
                            doc(ctx).sections().size() == 2 && doc(ctx).notifies().size() == 2);
                    var items = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_item_");
                    var onSectionLane = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_item_sections_");
                    var onNotifyLane = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_item_notify_");
                    ctx.log("items " + items.size() + " = " + onSectionLane.size() + " on the section lane + "
                            + onNotifyLane.size() + " on the notify lane");
                    return items.size() == 4 && onSectionLane.size() == 2 && onNotifyLane.size() == 2;
                })
                // ⚠️ Against the QUARTER this group asked for, not against `window.duration() ×
                // scale()`. The number on the right has to come from somewhere the lane's layout
                // did not: reading the duration back out of the document is reading back the very
                // value the lane laid the bar out from, so a lane that drew every window at the
                // document's width and none of them where they belong would agree with it.
                // (The ratio is the same arithmetic — `timeToScreenX(d) − timeToScreenX(0)` IS
                // `d × scale` — so this does not additionally pin the zoom; what it pins is the
                // 0.25, which is a fact about the document that the scenario itself established.)
                .check("and the window's bar is a quarter of the montage wide, as its duration is", ctx -> {
                    UIElement bar = windowElement(ctx);
                    float whole = view(ctx).timeline().timeToScreenX(doc(ctx).duration())
                            - view(ctx).timeline().timeToScreenX(0f);
                    float fraction = bar == null || whole <= 0f ? -1f : bar.getSizeWidth() / whole;
                    ctx.log("bar " + (bar == null ? "missing" : bar.getSizeWidth() + " px")
                            + " of a montage drawn " + whole + " px wide = " + fraction);
                    return bar != null && Math.abs(fraction - 0.25f) < 0.02f;
                })
                .step("note the rebuild count", ctx -> ctx.put(REBUILDS_AT, view(ctx).timeline().rebuildCount()));
        EsUiTest.clickPoint(s, "click the MIDDLE of the window", ctx -> windowPoint(ctx, 0.5f));
        s.settleMs(200)
                .check("the middle selects it, alone, and Details show it", ctx -> {
                    var onNotify = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "notify:0")));
                    var onSections = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "sections:0")));
                    ctx.log("selected on the notify lane = " + onNotify.size()
                            + ", on the section lane = " + onSections.size());
                    return onNotify.equals(java.util.Set.of(window(ctx))) && onSections.isEmpty()
                            && view(ctx).details().pushedConfigurable() != null;
                })
                .step("remember where it stands", ctx -> rememberWindow(ctx));
        EsUiTest.drag(s, "drag it by its middle later", ctx -> windowPoint(ctx, 0.5f),
                ctx -> shifted(ctx, windowPoint(ctx, 0.5f), doc(ctx).duration() * 0.1f));
        s.settleMs(300)
                .check("it moved and kept its length — and the drag cost no rebuild", ctx -> {
                    float[] before = ctx.get(WINDOW_BEFORE);
                    ClipDocument.NotifyItem window = window(ctx);
                    // ⚠️ By the amount dragged, not merely "further along": the drag is an exact
                    // number of pixels, so "it moved at all" would be just as happy with a lane
                    // that converted pixels to time ten times over
                    float wanted = doc(ctx).duration() * 0.1f;
                    ctx.log("time " + before[0] + " -> " + window.time() + " (wanted +" + wanted
                            + "), duration " + before[1] + " -> " + window.duration()
                            + ", rebuilds " + ctx.<Integer>get(REBUILDS_AT) + " -> "
                            + view(ctx).timeline().rebuildCount());
                    return Math.abs((window.time() - before[0]) - wanted) < wanted * 0.15f
                            && Math.abs(window.duration() - before[1]) < EPS
                            && view(ctx).timeline().rebuildCount() == ctx.<Integer>get(REBUILDS_AT);
                })
                .step("remember where it stands", ctx -> rememberWindow(ctx));
        EsUiTest.drag(s, "drag its RIGHT end further", ctx -> windowEdgePoint(ctx),
                ctx -> shifted(ctx, windowEdgePoint(ctx), doc(ctx).duration() * 0.1f));
        s.settleMs(300)
                .check("it grew from the end; the start stayed", ctx -> {
                    float[] before = ctx.get(WINDOW_BEFORE);
                    ClipDocument.NotifyItem window = window(ctx);
                    float wanted = doc(ctx).duration() * 0.1f;
                    ctx.log("time " + before[0] + " -> " + window.time() + ", duration " + before[1]
                            + " -> " + window.duration() + " (wanted +" + wanted + ")");
                    return Math.abs((window.duration() - before[1]) - wanted) < wanted * 0.15f
                            && Math.abs(window.time() - before[0]) < EPS;
                });
        EsUiTest.rightClickPoint(s, "right-click the middle of the window", ctx -> windowPoint(ctx, 0.5f));
        s.settleMs(300)
                .check("the menu is the notify's own — Delete — and not the lane's Add", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    List<String> branches = EsUiTest.menuBranches(ctx);
                    ctx.log("leaves " + leaves + ", branches " + branches);
                    return leaves.stream().anyMatch(l -> l.startsWith("Delete"))
                            && branches.stream().noneMatch(b -> b.startsWith("Add Notify"));
                });
        EsUiTest.clickMenuLeaf(s, "delete it from there", "Delete Selection");
        s.settleMs(300)
                .check("the window went, and the lane is back to the one named notify the rest of this expects", ctx -> {
                    ctx.log("notifies = " + doc(ctx).notifies().size());
                    return doc(ctx).notifies().size() == 1
                            && doc(ctx).notifyById(ctx.get(WINDOW_ID)) == null;
                })
                // the list was rebuilt by the delete, and the checks below match the notify by identity
                .step("hold the notify that is there now", ctx -> ctx.put(NOTIFY, doc(ctx).notifies().get(0)));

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
        EsUiTest.clickMenuLeaf(s, "pick New Slot", "New Slot");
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
        EsUiTest.clickMenuLeaf(s, "pick Delete Slot", "Delete Slot");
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
                .step("click into the loop count", ctx -> {
                    NumberConfigurator row = numberRows(ctx).get(3);
                    ctx.put(LOOP_ROW, row);
                    UIElement field = row.textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                })
                .check("it took the keyboard, reading the one loop it has", ctx ->
                        loopRowReads(ctx, "1"))
                // one keystroke per step: an empty field is not a number, so the deletion must NOT
                // reach the document — a row that committed a 0 here would collapse the segment
                .step("backspace", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                })
                .check("the field is empty and the segment still loops once", ctx ->
                        loopRowReads(ctx, "") && segments(ctx).get(1).loopCount() == 1)
                .step("type '2'", ctx -> ctx.input().charTyped('2', 0))
                .check("the field reads 2 and so does the segment", ctx ->
                        loopRowReads(ctx, "2") && segments(ctx).get(1).loopCount() == 2)
                .step("commit with Enter", ctx -> {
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
                    // ⚠️ Required, not assumed: the loop below is written out at define() time and
                    // its length is this name's, so a change to what AddAnimCompositeSection calls a
                    // new section has to fail here rather than halfway through a truncation.
                    ctx.require("the added section came up with the name the document gives it: "
                            + ctx.<String>get(RENAMED_FROM), ADDED_SECTION_NAME.equals(ctx.get(RENAMED_FROM)));
                    ctx.require("the first section leads to the second",
                            doc(ctx).sections().get(0).next().equals(ctx.<String>get(RENAMED_FROM)));
                    return names.size() == 1 && names.get(0).textField.getText().equals(ctx.get(RENAMED_FROM));
                })
                .step("click into the name field", ctx -> {
                    StringConfigurator row = stringRows(ctx).get(0);
                    ctx.put(NAME_ROW, row);
                    UIElement field = row.textField;
                    float x = field.getPositionX() + field.getSizeWidth() - 3f;
                    float y = field.getPositionY() + field.getSizeHeight() / 2f;
                    ctx.input().moveTo(x, y);
                    ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                })
                .check("it took the keyboard", ctx -> nameRowReads(ctx, ctx.get(RENAMED_FROM)));
        // ⚠️ One backspace per step, asserting the DOCUMENT after each — because this row commits
        // on every keystroke and {@code renameSection} refuses only the empty string. So these
        // backspaces do not "clear the field and leave the section alone": they rename the live
        // section eight times, to "Section", "Sectio", … , "S", relinking the section that points
        // at it each time; and the last one, which would make the name empty, is the only one the
        // document refuses. The check this replaced said "the field is empty and the section kept
        // its name", which was true of a document that had quietly been truncated to "S" and would
        // have been just as true of one truncated to anything else.
        //
        // Backspaces, not Ctrl+A then one: select-all does not reach an LDLib2 TextField.
        for (int i = 0; i < ADDED_SECTION_NAME.length(); i++) {
            int index = i;
            String onScreen = ADDED_SECTION_NAME.substring(0, ADDED_SECTION_NAME.length() - index - 1);
            // the last accepted rename: every non-empty prefix, and then "S" for good, because the
            // empty one is refused and the section keeps what it had
            String inDocument = onScreen.isEmpty() ? ADDED_SECTION_NAME.substring(0, 1) : onScreen;
            s.step("backspace " + (index + 1), ctx -> {
                        ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                        ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                    })
                    .check("the field reads '" + onScreen + "' and the section is '" + inDocument
                            + "', with its link following", ctx -> {
                        var sections = doc(ctx).sections();
                        ctx.log("links " + sections.stream().map(x -> x.name() + ">" + x.next()).toList());
                        return nameRowReads(ctx, onScreen)
                                && sections.get(1).name().equals(inDocument)
                                && sections.get(0).next().equals(inDocument);
                    });
        }
        // A character at a time, asserting after each one. Asserting only the final value is blind
        // to a row that is destroyed and rebuilt under the cursor: the field would lose focus after
        // the first keystroke, every later character would go nowhere, and the one assertion at the
        // end would still pass on whatever that first keystroke happened to commit.
        for (int i = 0; i < RENAMED_TO.length(); i++) {
            String prefix = RENAMED_TO.substring(0, i + 1);
            char typed = RENAMED_TO.charAt(i);
            s.step("type " + typed, ctx -> ctx.input().charTyped(typed, 0))
                    .check("the field reads " + prefix + ", and the section and its link followed", ctx -> {
                        var sections = doc(ctx).sections();
                        ctx.log("links " + sections.stream().map(x -> x.name() + ">" + x.next()).toList());
                        return nameRowReads(ctx, prefix)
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
        // ⚠️ <b>And it is undoable.</b> The section rows only went through History today, so until
        // now a rename was the one edit in this editor the History panel could not take back — which
        // is the only way in, since LDLib2 wires no undo shortcut here, so these call what that
        // panel's own rows call rather than pressing a key nothing listens for. The link is
        // the half worth pinning: renameSection rewrites every {@code next} that named the old
        // name, so an undo that restored the name alone would leave the first section pointing at
        // a section that no longer exists — a montage that stops dead where it used to loop, and
        // nothing on screen to say why.
        //
        // One step back, not the whole rename: the row commits per keystroke, so each character is
        // its own History entry. That is what makes this a sharp test rather than a vague one —
        // "Recove" is a name nothing but the undo could have produced.
        s.step("undo the last keystroke of the rename", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .waitUntil("the section and the link that pointed at it both came back", ctx -> {
                    var sections = doc(ctx).sections();
                    String back = RENAMED_TO.substring(0, RENAMED_TO.length() - 1);
                    ctx.log("after undo: " + sections.stream().map(x -> x.name() + ">" + x.next()).toList()
                            + ", wanted " + back);
                    return sections.size() == 2 && sections.get(1).name().equals(back)
                            && sections.get(0).next().equals(back)
                            && sections.get(1).next().equals(sections.get(0).name());
                })
                .step("redo it", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .settleMs(300)
                .waitUntil("and redo put the name and the link back together", ctx -> {
                    var sections = doc(ctx).sections();
                    ctx.log("after redo: " + sections.stream().map(x -> x.name() + ">" + x.next()).toList());
                    return sections.size() == 2 && sections.get(1).name().equals(RENAMED_TO)
                            && sections.get(0).next().equals(RENAMED_TO)
                            && sections.get(1).next().equals(sections.get(0).name());
                });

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
                            + ", notifies " + fromDisk.notifies().size() + ", preview " + fromDisk.previewSubject());
                    return segments.size() == 2 && segments.get(0).clipRef().equals(ctx.get(CLIP_A))
                            && sections.size() == 2 && sections.get(1).next().equals(sections.get(0).name())
                            && fromDisk.notifies().size() == 1 && Math.abs(fromDisk.notifies().get(0).time() - 0.1f) < EPS
                            && fromDisk.previewSubject().isSourceModel();
                })
                .screenshot("65_montage_saved");

        // ---- 8b. loop playback: on by default, Persona's transport loop; off, the chain ends and stops
        s.group("loop playback", g -> g
                .check("looping is on by default and the transport shows the loop button", ctx -> {
                    boolean on = view(ctx).state().loopPlayback();
                    boolean button = !EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_loop").isEmpty();
                    ctx.log("loop = " + on + ", button = " + button);
                    return on && button;
                })
                .step("unlink the sections, so the chain ends instead of coming round", ctx -> doc(ctx).clearSectionLinks())
                .step("play from just before the end", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).timeline().setPlayhead(doc(ctx).duration() - 0.3f);
                    view(ctx).preview().play();
                })
                // ⚠️⚠️⚠️ Back to the start of the SECTION it was playing, not to the front of the
                // montage. This assertion used to read {@code playhead() < 0.2f} and that encoded a
                // real complaint: with the links cleared, previewing the second or third stage of a
                // chain played it once and then looped the FIRST stage for ever, so there was no way
                // to watch the stage you were working on. A montage is a set of sections an author
                // previews one at a time, and "loop" means loop the one being previewed.
                .waitUntil("the montage started the section it was in over", ctx -> {
                    float start = doc(ctx).sections().get(1).time();
                    float at = view(ctx).state().playhead();
                    return view(ctx).state().isPlaying()
                            && at >= start - EPS && at < start + 0.2f;
                })
                // ⚠️ And the other half, which the old assertion was only accidentally covering:
                // a run that IS in the first section still comes back to the front. Without this,
                // "loop to the section you are in" would be satisfied by a preview that never
                // looped anywhere at all.
                .step("now play from the front instead", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).timeline().setPlayhead(0f);
                    view(ctx).preview().play();
                })
                .waitUntil("a run that began at the front comes back to the front", ctx ->
                        view(ctx).state().isPlaying() && view(ctx).state().playhead() < 0.2f)
                .step("back to just before the end", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).timeline().setPlayhead(doc(ctx).duration() - 0.3f);
                    view(ctx).preview().play();
                })
                .step("switch looping off, the way the loop button does", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).state().setLoopPlayback(false);
                    view(ctx).timeline().setPlayhead(doc(ctx).duration() - 0.3f);
                    view(ctx).preview().play();
                })
                .waitUntil("this time the chain ended and playback stopped at the end", ctx ->
                        !view(ctx).state().isPlaying() && view(ctx).state().playhead() >= doc(ctx).duration() - 0.05f)
                .step("loop back on", ctx -> view(ctx).state().setLoopPlayback(true)));

        // ---- 9. root motion is PROCESSED by default — Persona's Loop and Reset — and Ignore pins the body
        //
        // ⚠️ The preview graph used to bake Ignore in, so every montage lunged on the spot with no
        // way to see it move. Proven on a clip that travels: the library's longest travel curve,
        // copied with root motion enabled and appended after the fox segments (after the save
        // above, so what was read back off disk is untouched).
        s.group("the montage's root motion moves the body by default", g -> g
                .check("the viewport processes root motion by default, Loop and Reset, and the driver is not pinned", ctx -> {
                    var driver = view(ctx).preview().driver();
                    ctx.log("process = " + view(ctx).state().rootMotionProcess()
                            + ", in place = " + (driver == null ? "-" : driver.isPreviewInPlace()));
                    return view(ctx).state().rootMotionProcess() == RootMotionPreview.Process.LOOP_AND_RESET
                            && driver != null && !driver.isPreviewInPlace();
                })
                .step("stop, and append the clip with the longest travel curve, root motion enabled", ctx -> {
                    view(ctx).preview().stop();
                    Clip best = null;
                    IResourcePath bestPath = null;
                    float bestTravel = 0f;
                    for (var entry : AssetLookup.listEntries(ClipResource.INSTANCE)) {
                        Clip clip = entry.getValue();
                        if (clip.rootMotion() == null) {
                            continue;
                        }
                        Vector3f start = clip.rootMotion().samplePosition(0f, new Vector3f());
                        float travel = clip.rootMotion().samplePosition(clip.duration(), new Vector3f()).sub(start).length();
                        if (travel > bestTravel) {
                            bestTravel = travel;
                            best = clip;
                            bestPath = entry.getKey();
                        }
                    }
                    ctx.require("the library has a clip that travels (best " + bestTravel + ")", best != null && bestTravel > 0.2f);
                    ctx.log("travelling clip " + bestPath.getResourceName() + " moves " + bestTravel + " over " + best.duration() + " s");
                    var provider = EsUiTest.fileProvider(ClipResource.INSTANCE);
                    ctx.require("the clip library has a writable provider", provider != null);
                    IResourcePath copy = provider.createSubPath("UiTestMontageRM");
                    provider.addResource(copy, best.withRootMotionEnabled(true));
                    ctx.put(RM_CLIP_PATH, copy);
                    MontageDocument doc = doc(ctx);
                    float at = doc.duration();
                    doc.addSegment(doc.slots().get(0), copy.getPathWithType(), best.duration(), at);
                    ctx.put(RM_SEGMENT_AT, at);
                })
                .settleMs(300)
                .step("play from the start of that segment", ctx -> {
                    var host = view(ctx).preview().driver().owner();
                    ctx.put(RM_HOME, new Vector3f(host.transform().localPosition()));
                    view(ctx).timeline().setPlayhead(ctx.get(RM_SEGMENT_AT));
                    view(ctx).preview().play();
                })
                .waitUntil("the body travelled", ctx -> {
                    var host = view(ctx).preview().driver().owner();
                    float moved = new Vector3f(host.transform().localPosition()).sub(ctx.<Vector3f>get(RM_HOME)).length();
                    return moved > 0.05f;
                })
                .step("switch to Ignore", ctx -> view(ctx).state().setRootMotionProcess(RootMotionPreview.Process.IGNORE))
                .waitUntil("the body is back home and the driver pinned in place", ctx -> {
                    var driver = view(ctx).preview().driver();
                    float off = new Vector3f(driver.owner().transform().localPosition()).sub(ctx.<Vector3f>get(RM_HOME)).length();
                    return driver.isPreviewInPlace() && off < 1e-3f;
                })
                // ⚠️ A scrub is a move, not a jump: paused, dragging the playhead across the
                // travelling segment stands the body where playing there would have — before, it
                // stayed where the last played frame left it and went on from there.
                .step("back to Loop and Reset, paused, and scrub to the end of the travelling segment", ctx -> {
                    view(ctx).preview().pause();
                    view(ctx).state().setRootMotionProcess(RootMotionPreview.Process.LOOP_AND_RESET);
                    view(ctx).timeline().setPlayhead(doc(ctx).duration());
                })
                .waitUntil("the body stands at the end of the travel without having played there", ctx -> {
                    var host = view(ctx).preview().driver().owner();
                    float moved = new Vector3f(host.transform().localPosition()).sub(ctx.<Vector3f>get(RM_HOME)).length();
                    return !view(ctx).state().isPlaying() && moved > 0.05f;
                })
                .step("scrub back to where the travelling segment starts", ctx ->
                        view(ctx).timeline().setPlayhead(ctx.get(RM_SEGMENT_AT)))
                .waitUntil("and it is home again", ctx -> {
                    var host = view(ctx).preview().driver().owner();
                    float off = new Vector3f(host.transform().localPosition()).sub(ctx.<Vector3f>get(RM_HOME)).length();
                    return off < 1e-3f;
                })
                .step("stop", ctx -> view(ctx).preview().stop()));

        // ---- 9b. An FX with NO BONE hangs off the body — and the body is the one root motion
        // carries, on the scrub path as well as while playing.
        //
        // ⚠️⚠️ The reported bug: dragging the playhead into a travelling segment put the replayed
        // FX back at the tree's origin. An empty bone name falls through to the "body"
        // ({@code BoneAnchor}: Unreal's GetSocketTransform order), and the two paths disagreed about
        // which object that is — the live dispatch uses the driver's owner (what root motion moves),
        // the scrub replay asked the panel, which answered {@code previewRoot} (the object the rig
        // was built under, which never moves).
        //
        // ⚠️ Asserted against the BODY's world position rather than "not zero": a check that only
        // said "away from the origin" would pass on any FX that happened to be somewhere, and the
        // travel here is what makes the two objects differ at all — so the distance from home is
        // asserted too, or the whole thing could pass with the body standing still.
        s.group("an FX with no bone follows the body the root motion moved, on the scrub path too", g -> {
            // ⚠️ Near the END of the travelling segment, not just inside it: measured, 0.3 s in the
            // body has moved 1.3 mm — the travel curve ramps — and a check that asks "has it moved"
            // there is asking about noise. The previous group's own scrub proves the end has moved.
            g.step("put a window with no bone at the end of the travelling segment, and stand in it", ctx -> {
                var document = doc(ctx);
                float end = document.duration();
                float at = Math.max(ctx.<Float>get(RM_SEGMENT_AT), end - 0.5f);
                var notify = new TimedPhotonFxNotify(TEST_FX);   // bone left empty: the body
                var window = document.addNotify(at, 0, notify);
                document.setNotifyDuration(window, end - at);
                ctx.put(FX_WINDOW_ID, window.id());
                view(ctx).preview().stop();
                view(ctx).state().setRootMotionProcess(RootMotionPreview.Process.LOOP_AND_RESET);
                view(ctx).timeline().setPlayhead(end - 0.05f);
            }).settleMs(500);
            EsUiTest.pickViewOption(g, "turn FX Scrub on", "#es_montage_view_options", "FX Scrub");
            g.settleMs(600)
                    .timeoutMs(8_000)
                    .waitUntil("the scrub replayed the window's FX", ctx -> scrubbedFx(ctx) != null)
                    .check("it stands where the body stands, which is not where the body started", ctx -> {
                        var host = view(ctx).preview().driver().owner();
                        Vector3f body = new Vector3f(host.transform().position());
                        Vector3f fx = new Vector3f();
                        ctx.require("the replayed FX has a runtime to ask", scrubbedFx(ctx).rootPosition(fx));
                        float travelled = new Vector3f(host.transform().localPosition())
                                .sub(ctx.<Vector3f>get(RM_HOME)).length();
                        float apart = new Vector3f(fx).sub(body).length();
                        ctx.log("body at " + body + " (travelled " + travelled + " from home), fx at " + fx
                                + ", apart " + apart);
                        return travelled > 0.05f && apart < 0.05f;
                    });
            EsUiTest.pickViewOption(g, "turn FX Scrub off again", "#es_montage_view_options", "FX Scrub");
            // ⚠️ Hand the scene back EMPTY. Switching the scrub off does not take its replayed
            // copies with it, and `photon:test` drains over fifty ticks — §10 opens by asserting a
            // stopped preview shows nothing, and it went red on this group's leftovers.
            g.step("take the window back out, stop, and clear what this group put in the air", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                if (window != null) {
                    doc(ctx).removeNotify(window);
                }
                view(ctx).preview().stop();
                var tree = view(ctx).preview().previewTree();
                if (tree != null) {
                    com.lowdragmc.entitystudio.client.fx.LivePhotonFx.of(tree).stopAll(true);
                }
            }).settleMs(400)
                    .check("the scene is empty again for whoever comes next", ctx -> {
                        ctx.log("particles left behind: " + particles(ctx));
                        return particles(ctx) == 0;
                    });
        });

        // ---- 10. FX Scrub: the effects stand for the playhead, not for the time since they fired
        //
        // ⚠️ The claim that matters is REPRODUCIBILITY, not "something is on screen". A scrub into a
        // window already showed particles before this switch existed — the dispatcher opens the
        // window and the effect spawns, aged zero — so a check that only counts them passes either
        // way. What was wrong is that the count depended on how long ago you dragged: the scene kept
        // running while the playhead stood still, and coming back to a frame showed something else.
        s.group("the viewport's FX Scrub switch makes the effects a function of the playhead", g -> {
            g.step("put a timed effect window at 0.2 s, stop the transport and stand a quarter into it", ctx -> {
                var document = doc(ctx);
                var window = document.addNotify(0.2f, 0,
                        new TimedPhotonFxNotify(TEST_FX));
                document.setNotifyDuration(window, 0.8f);
                ctx.put(FX_WINDOW_ID, window.id());
                view(ctx).preview().stop();
                view(ctx).timeline().setPlayhead(0.4f);
            }).settleMs(400)
                    // ⚠️ The switch is turned on WHERE THE EFFECT BELONGS, not before scrubbing to it.
                    // Turning it on used to do nothing at all until the playhead was nudged: the frames
                    // it spent switched off recorded the playhead as one it had already simulated.
                    .check("nothing is on screen: a stopped preview shows no effect for a window it stands in", ctx -> {
                        ctx.log("particles before the switch: " + particles(ctx));
                        return particles(ctx) == 0;
                    });
            // ⚠️ Opened by hand rather than through pickViewOption, because what is being checked
            // here is the MENU: picking an entry leaves it open, so several can be ticked in one go,
            // and it is the click outside that puts it away.
            EsUiTest.openViewOptions(g, "open the View menu", "#es_montage_view_options");
            EsUiTest.clickMenuLeaf(g, "tick FX Scrub", "FX Scrub");
            // ⚠️ The tick GLYPH is not asserted, and a pixel comparison of the row does not do it:
            // measured, 4568 of the row's 5592 pixels differ between two frames either side of a
            // click whatever the icon does, so such a check passes against a texture chosen once when
            // the menu was built — the very thing DynamicTexture is there to prevent. What is
            // asserted instead is the behaviour behind the tick: the entry reads the live value, so
            // clicking it twice puts the option back (below).
            g.settleMs(200)
                    .check("it stayed open, with every entry still on it", ctx -> {
                        List<String> said = EsUiTest.menuLeaves(ctx);
                        ctx.log("menu after the click: " + said);
                        return said.size() == 4 && said.contains("FX Scrub")
                                && said.contains("Display Info");
                    })
                    .screenshot("80b_view_menu_open");
            EsUiTest.clickMenuLeaf(g, "tick Clear FX On Loop from the same menu", "Clear FX On Loop");
            g.settleMs(200)
                    .check("both were written without reopening it", ctx -> {
                        ctx.log("scrubFx " + state(ctx).scrubFx() + ", clearFxOnLoop " + state(ctx).clearFxOnLoop());
                        return state(ctx).scrubFx() && state(ctx).clearFxOnLoop();
                    });
            EsUiTest.clickMenuLeaf(g, "untick Clear FX On Loop again", "Clear FX On Loop");
            g.settleMs(200)
                    .check("the same entry unticked it, so the entry reads the live value", ctx ->
                            !state(ctx).clearFxOnLoop());
            EsUiTest.closeViewOptions(g, "click the empty end of the bar", "#es_montage_view_options");
            g.settleMs(200)
                    .check("and that put the menu away", ctx -> {
                        ctx.log("menu leaves after clicking outside: " + EsUiTest.menuLeaves(ctx));
                        return EsUiTest.menuLeaves(ctx).isEmpty();
                    })
                    .check("the menu entry wrote the setting", ctx -> state(ctx).scrubFx())
                    .step("count what that frame shows", ctx -> ctx.put(FX_AT_EARLY, particles(ctx)))
                    .check("and the effect appears, at the age this playhead calls for", ctx -> {
                        ctx.log("particles at 0.4 s: " + ctx.<Integer>get(FX_AT_EARLY));
                        return ctx.<Integer>get(FX_AT_EARLY) > 0;
                    });
            // the scene is paused, so standing still changes nothing — this is the half that fails
            // without the switch, where the particle scene ages on wall-clock time
            // ⚠️ {@code > 0} as well as "the same": an empty scene is trivially the same as an empty
            // scene, so without this the check would pass against a preview that shows no effect at
            // all — which is exactly what a scrub did before the switch existed.
            // ⚠️ The wait is an idle step of its own. A settle idles AFTER the step it is on, and the
            // builder hands it to the NEXT step added — so `settleMs(900).check(..)` waited the
            // second AFTER asserting, and "waiting a second changes nothing" was asked one frame in.
            g.settleMs(900).step("stand still at the same playhead", ctx -> { });
            g.check("waiting a second at the same playhead changes nothing", ctx -> {
                int now = particles(ctx);
                ctx.log("particles after a second of standing still: " + ctx.<Integer>get(FX_AT_EARLY) + " -> " + now);
                return now > 0 && now == ctx.<Integer>get(FX_AT_EARLY);
            });
            // ⚠️ Deliberately NOT "further in shows more particles": this FX is at its steady two
            // from the first tick, so a count cannot tell 0.4 s from 0.95 s and a check that claimed
            // it would be measuring nothing. What "integrated from its own notify" means in ticks is
            // pinned exactly in PreviewFxTimelineTest; what is worth asserting here is that the scene
            // still holds the window's effect deeper in, and that going back reproduces the frame.
            g.step("scrub to the end of the window", ctx -> view(ctx).timeline().setPlayhead(0.95f))
                    .settleMs(400)
                    .check("the window's effect is still the one on screen deeper in", ctx -> {
                        int late = particles(ctx);
                        ctx.put(FX_AT_LATE, late);
                        ctx.log("particles at 0.95 s: " + late + " (0.4 s was " + ctx.<Integer>get(FX_AT_EARLY) + ")");
                        return late > 0;
                    });
            g.step("scrub past the end of the window", ctx -> view(ctx).timeline().setPlayhead(1.4f))
                    .settleMs(400)
                    .check("a closed window shows nothing: it stopped its own effect", ctx -> {
                        int after = particles(ctx);
                        ctx.log("particles past the window: " + after);
                        return after == 0;
                    });
            // ⚠️ The one that could not pass before: going back to a frame shows that frame again.
            g.step("scrub back to where we were", ctx -> view(ctx).timeline().setPlayhead(0.4f))
                    .settleMs(400)
                    .check("the same playhead shows the same frame again", ctx -> {
                        int again = particles(ctx);
                        ctx.log("particles back at 0.4 s: " + again + " (was " + ctx.<Integer>get(FX_AT_EARLY) + ")");
                        return again > 0 && again == ctx.<Integer>get(FX_AT_EARLY);
                    });
            // ⚠️ An EDIT is a change too, and it moves nothing on the timeline. This is the half the
            // author reported missing: with the switch on, dragging a notify's gizmo or typing into
            // the Details pane left the effect exactly as it was until the playhead was nudged. Both
            // of those go through the same door as this — NotifyList.notifyEdited, which is what
            // moves the document's version.
            g.step("move the window's start past the playhead, leaving the playhead alone", ctx -> {
                        var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                        ctx.require("the window is still there", window != null);
                        doc(ctx).moveNotify(window, 0.7f);
                    })
                    .settleMs(500)
                    .check("the effect goes: at this playhead its window has not opened yet", ctx -> {
                        int now = particles(ctx);
                        ctx.log("particles after the edit: " + now + ", playhead " + state(ctx).playhead());
                        return now == 0 && Math.abs(state(ctx).playhead() - 0.4f) < 1e-3f;
                    });
            g.step("put it back where it was, again without touching the playhead", ctx ->
                            doc(ctx).moveNotify(doc(ctx).notifyById(ctx.get(FX_WINDOW_ID)), 0.2f))
                    .settleMs(500)
                    .check("and the effect is back, at the very same playhead", ctx -> {
                        int now = particles(ctx);
                        ctx.log("particles after moving it back: " + now + ", playhead " + state(ctx).playhead());
                        return now > 0 && Math.abs(state(ctx).playhead() - 0.4f) < 1e-3f;
                    });
            // ⚠️⚠️ And now the door the author's own examples actually go through. Dragging the
            // gizmo and typing in the Details pane both write the notify's own fields and then call
            // NotifyList.notifyEdited() — nothing else; the steps above went through moveNotify,
            // which is a different way to reach touch(). Emptying notifyEdited's body would leave
            // every check above green and put the reported bug straight back.
            g.step("clear the FX on the notify itself, then say it was edited", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                ctx.require("the window is still there", window != null);
                ((TimedPhotonFxNotify) window.instance()).setFx("");
                doc(ctx).notifyEdited();
            }).settleMs(500)
                    .check("the scene follows an edit that moved nothing on the timeline", ctx -> {
                        int now = particles(ctx);
                        ctx.log("particles after editing the notify in place: " + now
                                + ", playhead " + state(ctx).playhead());
                        return now == 0 && Math.abs(state(ctx).playhead() - 0.4f) < 1e-3f;
                    });
            g.step("point it back at the test fx the same way", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                ((TimedPhotonFxNotify) window.instance()).setFx(TEST_FX);
                doc(ctx).notifyEdited();
            }).settleMs(500)
                    .check("and it comes back, still at the same playhead", ctx -> {
                        int now = particles(ctx);
                        ctx.log("particles after pointing it back: " + now + ", playhead " + state(ctx).playhead());
                        return now > 0 && Math.abs(state(ctx).playhead() - 0.4f) < 1e-3f;
                    });
            g.screenshot("99_montage_fx_scrub");
            // ---- Play Rate: the number has to reach PHOTON, not just our own field.
            //
            // ⚠️⚠️ Asserted on the far side of the bridge — {@code appliedRate()} reads the FX
            // runtime's root time scale, which is what Photon spends as each object's per-tick dt.
            // Reading our own {@code playRate()} back would pass with the push to Photon deleted,
            // which is the whole failure this is here to catch.
            //
            // ⚠️ Why not "a frozen FX puts nothing in the air": measured, `photon:test` holds a
            // steady 2 particles from its first tick to its last and emits its t=0 burst before any
            // clock runs, so the count reads 2 at every rate including 0. Counting particles cannot
            // tell 0x from 1x with this FX.
            //
            // ⚠️ This is the SCRUB path (FX Scrub is on in this group), which spawns its own copies
            // and so has to carry the rate itself — see PreviewFxScrub.spawn. The playing path's
            // per-tick push and the montage-rate multiplication are PhotonFxPlayRateTest's.
            g.step("set the window's FX to quarter speed, the way the Details pane would", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                ctx.require("the window is still there", window != null);
                ((TimedPhotonFxNotify) window.instance()).setPlayRate(0.25f);
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("Photon is holding the FX at a quarter speed", ctx -> {
                        float applied = scrubbedRate(ctx);
                        ctx.log("Photon's root time scale: " + applied + ", particles " + particles(ctx));
                        return Math.abs(applied - 0.25f) < 1e-4f;
                    });
            g.step("and back to full speed", ctx -> {
                ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID)).instance()).setPlayRate(1f);
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("and it follows back to 1x", ctx -> {
                        float applied = scrubbedRate(ctx);
                        ctx.log("Photon's root time scale after: " + applied);
                        return Math.abs(applied - 1f) < 1e-4f;
                    });
            // ---- what the window ANIMATES has to reach the FX on the scrub path too (doc 27 §10.5)
            //
            // ⚠️⚠️ A scrub has no elapsed time — it reconstructs a moment — so the window cannot push
            // its property animations from a clock the way a playing one does. The progress comes
            // from where the playhead sits inside the window, and this is the only check that says
            // the value crossed into Photon: it is read back off the FX's own runtime slot.
            g.step("animate one of the fx's float properties from 0 to 1 across the window", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                ctx.require("the window is still there", window != null);
                String object = "";
                String property = "";
                for (String candidate : FxPickers.objectNames(TEST_FX)) {
                    var target = FxPropertyTypes.authored(TEST_FX, candidate);
                    if (target == null) {
                        continue;
                    }
                    for (var type : FxPropertyTypes.drivable(target.getFXObjectType())) {
                        if (type instanceof ConfigPropertyType config
                                && config.valueType() == ConfigValueType.FLOAT) {
                            object = candidate;
                            property = type.path();
                            break;
                        }
                    }
                    if (!property.isEmpty()) {
                        break;
                    }
                }
                ctx.require("the test fx has an object with a float property", !property.isEmpty());
                ctx.put(DRIVE_OBJECT, object);
                ctx.put(DRIVE_SLOT, FxProperties.slotPath(property));
                ((TimedPhotonFxNotify) window.instance()).setDrives(List.of(new FxPropertyDrive(
                        object, property, new ClipCurve[]{new ClipCurve("", Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{0f, 1f})})));
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("the montage's own timeline grew a row for it", ctx -> {
                        var headers = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(),
                                "es_montage_drive_header_drive_");
                        ctx.log("drive rows on the montage timeline = " + headers.size());
                        return headers.size() == 1;
                    })
                    .check("the fx's slot reads the curve at the progress the playhead stands at", ctx -> {
                        var fx = scrubbedFx(ctx);
                        ctx.require("the scrub replayed the window's FX", fx != null);
                        Object value = fx.slotValue(ctx.get(DRIVE_OBJECT), ctx.get(DRIVE_SLOT));
                        ctx.log("playhead " + state(ctx).playhead() + ", slot reads " + value);
                        // the window is [0.2, 1.0) and the playhead stands at 0.4 — a quarter in
                        return value instanceof Number number && Math.abs(number.floatValue() - 0.25f) < 0.02f;
                    });
            g.step("drag the playhead three quarters of the way through the window", ctx ->
                            view(ctx).timeline().setPlayhead(0.8f)).settleMs(600)
                    .check("and the value follows the playhead rather than the clock", ctx -> {
                        var fx = scrubbedFx(ctx);
                        ctx.require("the scrub replayed the window's FX", fx != null);
                        Object value = fx.slotValue(ctx.get(DRIVE_OBJECT), ctx.get(DRIVE_SLOT));
                        ctx.log("playhead " + state(ctx).playhead() + ", slot reads " + value);
                        return value instanceof Number number && Math.abs(number.floatValue() - 0.75f) < 0.02f;
                    });
            g.step("take the animation off again", ctx -> {
                ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID)).instance())
                        .setDrives(List.of());
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("the slot is back to the value the FX's author gave it", ctx -> {
                        var fx = scrubbedFx(ctx);
                        ctx.require("the scrub replayed the window's FX", fx != null);
                        Object value = fx.slotValue(ctx.get(DRIVE_OBJECT), ctx.get(DRIVE_SLOT));
                        var headers = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(),
                                "es_montage_drive_header_drive_");
                        ctx.log("slot reads " + value + " with nothing animating it, rows " + headers.size());
                        // ⚠️ Not "some number": 0.25 is what the animation was writing here, so a
                        // slot left overridden would read exactly that and pass a laxer check
                        return headers.isEmpty() && value instanceof Number number
                                && Math.abs(number.floatValue() - 0.25f) > 0.02f;
                    });
            // ⚠️⚠️ A drive whose width does not match its property is refused <b>whole</b>, not
            // written in part: one scratch buffer serves every drive of a window, so a three-channel
            // drive let into a one-channel slot would write its x there — and a one-channel drive
            // let into a vector would follow its curve on x and the drive before it on y and z
            // (doc 27 §10.4). An FX re-authored under a notify that names it is how this arrives.
            g.step("remember what the FX's author gave that slot, then aim a three-channel drive at it", ctx -> {
                var fx = scrubbedFx(ctx);
                ctx.require("the scrub replayed the window's FX", fx != null);
                Object authored = fx.slotValue(ctx.get(DRIVE_OBJECT), ctx.get(DRIVE_SLOT));
                ctx.require("the slot reads a number with nothing animating it", authored instanceof Number);
                ctx.put(DRIVE_AUTHORED, ((Number) authored).floatValue());
                ctx.log("the author's own value for " + ctx.<String>get(DRIVE_SLOT) + " is " + authored);
                ClipCurve nine = new ClipCurve("", Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{9f, 9f});
                ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID)).instance())
                        .setDrives(List.of(new FxPropertyDrive(ctx.get(DRIVE_OBJECT),
                                FxProperties.CONFIG_PREFIX + ctx.<String>get(DRIVE_SLOT),
                                new ClipCurve[]{nine, nine, nine})));
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("the slot is untouched, rather than taking the first of the three", ctx -> {
                        var fx = scrubbedFx(ctx);
                        ctx.require("the scrub replayed the window's FX", fx != null);
                        Object value = fx.slotValue(ctx.get(DRIVE_OBJECT), ctx.get(DRIVE_SLOT));
                        float authored = ctx.get(DRIVE_AUTHORED);
                        ctx.log("slot reads " + value + ", the author's value is " + authored
                                + " and the drive is pushing 9");
                        return value instanceof Number number
                                && Math.abs(number.floatValue() - authored) < 1e-3f;
                    });
            // ---- and a COLOUR, which Photon does not keyframe in channels at all (doc 27 §10.2):
            // a COLOR slot is a gradient of ARGB stops on its own timeline, so a drive animates one
            // per component and writes it as a static colour through ColorPropertyType's own door.
            // startColor / colorOverLifetime are the obvious things to animate over a swing, and
            // they were the author's first question about this feature.
            g.step("animate a colour property of the same object with a Photon gradient", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                ctx.require("the window is still there", window != null);
                String object = ctx.get(DRIVE_OBJECT);
                var target = FxPropertyTypes.authored(TEST_FX, object);
                ctx.require("the object is in the fx", target != null);
                String property = "";
                for (var type : FxPropertyTypes.drivable(target.getFXObjectType())) {
                    if (type instanceof ColorPropertyType) {
                        property = type.path();
                        break;
                    }
                }
                ctx.require("the object has a colour property", !property.isEmpty());
                // ⚠️ Photon's OWN gradient, which is a function of 0..1 — the window's progress is
                // that t, so there is no conversion anywhere. Black at the start, red at the end.
                GradientColor ramp = new GradientColor(0xFF000000, 0xFFFF0000);
                ctx.log("animating " + object + " / " + property + " with a gradient");
                ctx.put(DRIVE_COLOR, property);
                ((TimedPhotonFxNotify) window.instance()).setDrives(
                        List.of(new FxColorDrive(object, property, new Gradient(ramp))));
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("the fx's colour slot reads the curve at the playhead's progress", ctx -> {
                        float red = scrubbedRed(ctx);
                        ctx.log("playhead " + state(ctx).playhead() + ", red in the slot = " + red);
                        // the window is [0.2, 1.0) and the playhead stands at 0.8 — three quarters in
                        return Math.abs(red - 0.75f) < 0.02f;
                    });
            // ⚠️ Put back where this group's other steps expect to find it, in a step of its own:
            // setting it in the same step as an edit that rebuilds the preview did not stick.
            g.step("stand a quarter into the window again", ctx ->
                            view(ctx).timeline().setPlayhead(0.4f)).settleMs(600)
                    .check("the playhead is back where the rest of the group expects it", ctx -> {
                        ctx.log("playhead " + state(ctx).playhead());
                        return Math.abs(state(ctx).playhead() - 0.4f) < 1e-3f;
                    })
                    .check("and the colour followed the playhead rather than the clock", ctx -> {
                        float red = scrubbedRed(ctx);
                        ctx.log("playhead " + state(ctx).playhead() + ", red in the slot = " + red);
                        return Math.abs(red - 0.25f) < 0.02f;
                    });
            // ⚠️ And an HDR colour, which Photon keeps as a colour PLUS an intensity: a drive that
            // dropped the intensity would quietly dim an emitter its author had turned up, and the
            // gradient above cannot see that (its own intensity is 1). Last, because it replaces the
            // gradient the checks above read.
            g.step("animate it with an HDR colour turned up instead", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                ctx.require("the window is still there", window != null);
                ((TimedPhotonFxNotify) window.instance()).setDrives(List.of(new FxColorDrive(
                        ctx.get(DRIVE_OBJECT), ctx.get(DRIVE_COLOR),
                        new HDRConstantColor(new HDRColor(1f, 0.5f, 0f, 1f, 2f)))));
                doc(ctx).notifyEdited();
            }).settleMs(600)
                    .check("the slot holds that colour at that intensity", ctx -> {
                        HDRColor now = scrubbedColor(ctx);
                        ctx.log("the slot reads " + now);
                        return Math.abs(now.getR() - 1f) < 0.01f && Math.abs(now.getG() - 0.5f) < 0.01f
                                && Math.abs(now.getIntensity() - 2f) < 0.01f;
                    });
            // ---- the pickers a drive is bound with (the author's report: "after I clear the text no
            // candidates appear until I type any character"). Driven here because the Details pane is
            // the visible tab in this scenario: LDLib2 only ticks displayed elements, and it is a tick
            // that moves an async search's results into the dropdown.
            EsUiTest.clickPoint(g, "click the window so its Details come up",
                    ctx -> notifyLanePoint(ctx, 0.3f));
            g.settleMs(400)
                    .check("the Details pane is showing this window", ctx -> {
                        var selected = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                                .selectionOf(view(ctx).timeline().stateForTest(row(ctx, "notify:0")));
                        var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                        ctx.log("selected on the notify lane = " + selected.size()
                                + ", the window is " + (selected.contains(window) ? "among them" : "not"));
                        return selected.contains(window) && view(ctx).details().pushedConfigurable() != null;
                    })
                    .step("add a property animation and point it at the fx's object", ctx -> {
                        var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                        String object = FxPickers.objectNames(TEST_FX).get(0);
                        ((TimedPhotonFxNotify) window.instance()).setDrives(List.of(
                                new FxPropertyDrive(object, "", null)));
                        ctx.put(DRIVE_OBJECT, object);
                        doc(ctx).notifyEdited();
                    }).settleMs(600)
                    // ⚠️ And nothing on the timeline for it yet: a binding that names no property has
                    // no curves, and a row for it would be a nameless track under the notify until
                    // both pickers had been filled in.
                    .check("a binding that names nothing yet has no track of its own", ctx -> {
                        var headers = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(),
                                "es_montage_drive_header_drive_");
                        ctx.log("drive rows while the binding is unfinished = " + headers.size());
                        return headers.isEmpty();
                    })
                    .step("open the property picker, which offers dozens, and type nothing", ctx -> {
                        var picker = propertyPicker(ctx);
                        ctx.require("the row has a property picker", picker != null);
                        picker.searchComponent.textField.focus();
                    }).settleMs(600)
                    .check("the dropdown offers them rather than an empty box", ctx -> {
                        var component = propertyPicker(ctx).searchComponent;
                        int offered = FxPropertyTypes.paths(TEST_FX, ctx.get(DRIVE_OBJECT)).size();
                        ctx.log("open = " + component.isOpen() + ", field = '"
                                + component.textField.getValue() + "', rows on screen = "
                                + candidateRows(component) + " of " + offered + " properties; "
                                + paths(component));
                        return component.isOpen() && offered > 5 && candidateRows(component) > 1;
                    })
                    // ⚠️⚠️ And again on a row that ALREADY HAS a property, which is the case the
                    // author reported. Closing a box writes the chosen value back into its text
                    // field, and that write used to be what searched — so re-opening the box showed
                    // the one entry matching what was already chosen, and clearing the text changed
                    // nothing until a character was typed.
                    .step("choose a property, then open the box again", ctx -> {
                        var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                        String object = ctx.get(DRIVE_OBJECT);
                        String property = FxPropertyTypes.paths(TEST_FX, object).get(0);
                        ctx.put(DRIVE_PROPERTY, property);
                        ((TimedPhotonFxNotify) window.instance()).setDrives(List.of(
                                new FxPropertyDrive(object, property, null)));
                        doc(ctx).notifyEdited();
                    }).settleMs(600)
                    .step("open it", ctx -> {
                        var picker = propertyPicker(ctx);
                        ctx.require("the row still has a property picker", picker != null);
                        picker.searchComponent.textField.focus();
                    }).settleMs(600)
                    .check("it offers all of them, not just the one already chosen", ctx -> {
                        var component = propertyPicker(ctx).searchComponent;
                        int offered = FxPropertyTypes.paths(TEST_FX, ctx.get(DRIVE_OBJECT)).size();
                        ctx.log("field = '" + component.textField.getValue() + "', rows on screen = "
                                + candidateRows(component) + " of " + offered + "; " + paths(component));
                        // ⚠️ And the chosen property is still in the field: opening a box to see what
                        // there is must not replace what the author already filled in.
                        return component.isOpen() && candidateRows(component) > 1
                                && component.textField.getValue().equals(ctx.<String>get(DRIVE_PROPERTY));
                    })
                    // ⚠️⚠️ And what a row starts as once it names something: <b>the FX's own authored
                    // value, held flat</b>, so adding a binding changes nothing on screen until the
                    // author drags a key (doc 27 §10.3). Chosen through the picker, which is the only
                    // path that runs `rebound` — nothing else seeds a drive.
                    .step("choose a FLOAT property in that row, the way an author does", ctx -> {
                        var target = FxPropertyTypes.authored(TEST_FX, ctx.get(DRIVE_OBJECT));
                        ctx.require("the object is in the fx", target != null);
                        String floatPath = "";
                        for (var type : FxPropertyTypes.drivable(target.getFXObjectType())) {
                            if (type instanceof ConfigPropertyType config
                                    && config.valueType() == ConfigValueType.FLOAT) {
                                floatPath = type.path();
                                break;
                            }
                        }
                        ctx.require("the object has a float property", !floatPath.isEmpty());
                        var fx = scrubbedFx(ctx);
                        ctx.require("the scrub replayed the window's FX", fx != null);
                        Object authored = fx.slotValue(ctx.get(DRIVE_OBJECT), FxProperties.slotPath(floatPath));
                        ctx.require("the slot reads a number before anything animates it",
                                authored instanceof Number);
                        ctx.put(DRIVE_AUTHORED, ((Number) authored).floatValue());
                        ctx.put(DRIVE_PROPERTY, floatPath);
                        ctx.log("picking " + floatPath + ", whose authored value is " + authored);
                        propertyPicker(ctx).searchComponent.setSelected(floatPath);
                    }).settleMs(700)
                    .check("the row holds one curve, flat on the value the FX's author gave the slot", ctx -> {
                        var drives = ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID))
                                .instance()).drives();
                        float authored = ctx.get(DRIVE_AUTHORED);
                        ctx.log("drives = " + drives + ", the author's value is " + authored);
                        // ⚠️ Not "a curve": a row seeded with 0, or with the type's default, would
                        // move the emitter the moment it was added
                        return drives.size() == 1 && drives.get(0) instanceof FxPropertyDrive curves
                                && curves.property().equals(ctx.<String>get(DRIVE_PROPERTY))
                                && curves.channelCount() == 1
                                && Math.abs(curves.sample(0f, new float[1])[0] - authored) < 1e-3f
                                && Math.abs(curves.sample(1f, new float[1])[0] - authored) < 1e-3f;
                    })
                    // ⚠️⚠️ And a COLOUR row draws PHOTON'S OWN control, which is the whole of the
                    // author's second complaint about this feature: "curve 设置颜色太反直觉了吧。你不
                    // 能都直接复用 photon 的组件吗？". Chosen through the picker, so what is asserted is
                    // the row the editor builds and not a constructor call (doc 27 §10.2.1).
                    .step("pick a colour property in that row", ctx -> {
                        var picker = propertyPicker(ctx);
                        ctx.require("the row still has a property picker", picker != null);
                        var target = FxPropertyTypes.authored(TEST_FX, ctx.get(DRIVE_OBJECT));
                        ctx.require("the object is in the fx", target != null);
                        String colour = "";
                        for (var type : FxPropertyTypes.drivable(target.getFXObjectType())) {
                            if (type instanceof ColorPropertyType) {
                                colour = type.path();
                                break;
                            }
                        }
                        ctx.require("the object has a colour property", !colour.isEmpty());
                        ctx.put(DRIVE_COLOR, colour);
                        ctx.put(DRIVE_FUNCTIONS, photonFunctionRows(ctx));
                        picker.searchComponent.setSelected(colour);
                    }).settleMs(700)
                    .check("the row became a colour one, with Photon's own colour control on it", ctx -> {
                        var drives = ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID))
                                .instance()).drives();
                        int functions = photonFunctionRows(ctx);
                        int before = ctx.get(DRIVE_FUNCTIONS);
                        ctx.log("drives = " + drives + ", Photon number-function rows " + before
                                + " -> " + functions);
                        // ⚠️ One MORE than before, not "at least one": the notify's own Attached field
                        // is drawn by the same control, so a count of one says nothing about the row.
                        return drives.size() == 1 && drives.get(0) instanceof FxColorDrive colour
                                && colour.property().equals(ctx.<String>get(DRIVE_COLOR))
                                && colour.color() != null && functions == before + 1;
                    })
                    // ⚠️⚠️⚠️ And it is still the row's OWN drive that the control writes into after the
                    // row has been aimed somewhere else. LDLib2 binds a control to the instance it was
                    // built from, and every retarget hands back a new drive — so a row that was not
                    // rebuilt keeps Photon's colour control wired to the drive it just discarded, and
                    // the author's next choice in that control goes nowhere anyone can see.
                    .step("aim the row at a second colour property", ctx -> {
                        var target = FxPropertyTypes.authored(TEST_FX, ctx.get(DRIVE_OBJECT));
                        ctx.require("the object is in the fx", target != null);
                        List<String> colours = new java.util.ArrayList<>();
                        for (var type : FxPropertyTypes.drivable(target.getFXObjectType())) {
                            if (type instanceof ColorPropertyType) {
                                colours.add(type.path());
                            }
                        }
                        ctx.log("the object's colour properties are " + colours);
                        ctx.require("the object has a second colour property", colours.size() > 1);
                        String second = colours.get(1);
                        ctx.put(DRIVE_COLOR, second);
                        propertyPicker(ctx).searchComponent.setSelected(second);
                    }).settleMs(700)
                    .step("set a gradient in the colour control the row is drawing", ctx -> {
                        var functions = photonFunctions(ctx);
                        ctx.require("the row is drawing Photon's colour control", !functions.isEmpty());
                        // the last one is the row's: the notify's own Attached field is drawn before it
                        functions.get(functions.size() - 1)
                                .updateValue(new Gradient(new GradientColor(0xFF000000, 0xFF00FF00)));
                    }).settleMs(500)
                    .check("what was set in it landed on the drive the row now holds", ctx -> {
                        var drives = ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID))
                                .instance()).drives();
                        ctx.log("drives = " + drives + ", aimed at " + ctx.<String>get(DRIVE_COLOR));
                        return drives.size() == 1 && drives.get(0) instanceof FxColorDrive colour
                                && colour.property().equals(ctx.<String>get(DRIVE_COLOR))
                                && colour.color() instanceof Gradient;
                    })
                    // ⚠️⚠️ And a colour survives the FILE as the kind of drive it is: the tag says
                    // `color` and nothing else reads it (doc 27 §10.2.1). Round-tripped here rather
                    // than in JUnit because a Photon function cannot be built headless at all.
                    .check("and it survives the file as a colour, function and all", ctx -> {
                        var drive = ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID))
                                .instance()).drives().get(0);
                        var tag = drive.save();
                        var back = FxDrive.load(tag);
                        ctx.log("saved as " + tag + ", loaded back as " + back);
                        return back instanceof FxColorDrive colour
                                && colour.object().equals(drive.object())
                                && colour.property().equals(drive.property())
                                && colour.color() instanceof Gradient
                                && Math.abs(colour.sample(1f).getG() - 1f) < 0.01f
                                && Math.abs(colour.sample(0f).getG()) < 0.01f;
                    })
                    .step("take the row back off", ctx -> {
                        ((TimedPhotonFxNotify) doc(ctx).notifyById(ctx.get(FX_WINDOW_ID)).instance())
                                .setDrives(List.of());
                        doc(ctx).notifyEdited();
                    }).settleMs(400);
            // the author's other example: a force-remove empties the scene where it stands
            g.step("delete the notify outright", ctx ->
                            doc(ctx).removeNotify(doc(ctx).notifyById(ctx.get(FX_WINDOW_ID))))
                    .settleMs(500)
                    .check("the scene empties without the playhead moving", ctx -> {
                        int now = particles(ctx);
                        ctx.log("particles after the delete: " + now + ", playhead " + state(ctx).playhead());
                        return now == 0 && Math.abs(state(ctx).playhead() - 0.4f) < 1e-3f;
                    });
            EsUiTest.pickViewOption(g, "turn FX Scrub off again", "#es_montage_view_options", "FX Scrub");
            g.settleMs(300).check("it is off", ctx -> !state(ctx).scrubFx());
        });

        // ---- 10a2. Follow Animation Rate, on a window that is ALREADY OPEN — the per-tick push.
        //
        // ⚠️⚠️ <b>The MONTAGE's rate is changed, not the notify's</b>, and that is the whole design of
        // this check. Editing the notify was tried first and proved nothing: a mutation that pushed
        // the rate only at the spawn stayed green, because the document changing restarts the
        // montage instance ({@code MontagePreviewPanel.followTransport} → {@code restartWith}) and
        // the window re-opens with a fresh spawn. {@code MontagePlayer.setPlayRateOf} touches no
        // document at all — the same call a script's Set Play Rate makes — so the only thing that
        // can carry it to an FX already in the air is the per-tick push. Unreal, which sets its
        // Niagara dilation once at the spawn, does not do this.
        s.group("a montage whose rate changes carries its open FX window with it", g -> {
            g.step("put a long FX window that follows the animation, and play into it", ctx -> {
                var document = doc(ctx);
                var notify = new TimedPhotonFxNotify(TEST_FX);
                notify.setFollowAnimationRate(true);
                var window = document.addNotify(0.1f, 0, notify);
                document.setNotifyDuration(window, 3f);
                ctx.put(FX_WINDOW_ID, window.id());
                view(ctx).timeline().setPlayhead(0f);
                view(ctx).preview().play();
            }).settleMs(400)
                    .timeoutMs(8_000)
                    .waitUntil("the window opened and its own FX is playing", ctx -> !windowFx(ctx).isEmpty())
                    .check("and it started at the montage's speed", ctx -> {
                        float applied = windowFx(ctx).get(0).appliedRate();
                        ctx.log("Photon's root time scale at the spawn: " + applied);
                        return Math.abs(applied - 1f) < 1e-4f;
                    });
            g.step("halve the PLAYING montage's rate, as a script's Set Play Rate does", ctx -> {
                var montages = view(ctx).preview().montages();
                ctx.require("the preview has a montage player", montages != null);
                ctx.require("something is playing", !montages.instances().isEmpty());
                int id = montages.instances().get(0).instanceId();
                ctx.require("the rate was accepted", montages.setPlayRateOf(id, 0.5f));
            })
                    .timeoutMs(4_000)
                    .waitUntil("the FX that is already in the air slows with it", ctx -> {
                        var live = windowFx(ctx);
                        if (live.isEmpty()) {
                            return false;
                        }
                        return Math.abs(live.get(0).appliedRate() - 0.5f) < 1e-4f;
                    });
            g.step("stop, and take the window back out", ctx -> {
                view(ctx).preview().stop();
                var window = doc(ctx).notifyById(ctx.get(FX_WINDOW_ID));
                if (window != null) {
                    doc(ctx).removeNotify(window);
                }
            }).settleMs(300);
        });

        // ---- 10b. Clear FX On Loop, from this menu.
        //
        // ⚠️⚠️ What is NOT asserted here, and why. "The scene is empty after a round" cannot be this
        // switch's doing on a montage transport loop: coming round goes through
        // MontagePreviewPanel.restartAt, which calls MontagePlayer.terminateAll(), and terminating
        // the montage takes its effects with it — the scene is empty at the wrap whatever the switch
        // says. Three versions of an end-state check were written here and all three stayed green
        // with the clear disabled (a Timed Effect stops when its window closes; an instant one fired
        // half a second from the end is on its last particle by the wrap; one fired a sixth of a
        // second from the end never reaches the air at all, for the reason above).
        //
        // So the switch is proven where it does the work — a CLIP's loop, which is the animation
        // component wrapping its own time with nothing terminated: es_notify_tracks §8b, where
        // disabling the clear makes the check time out. Here the menu entry is checked, and nothing
        // is claimed that this editor cannot show.
        s.group("Clear FX On Loop is set from the View menu", g -> {
            EsUiTest.pickViewOption(g, "turn Clear FX On Loop on", "#es_montage_view_options", "Clear FX On Loop");
            g.settleMs(200)
                    .check("the menu entry wrote the setting", ctx -> state(ctx).clearFxOnLoop());
            EsUiTest.pickViewOption(g, "turn it off again", "#es_montage_view_options", "Clear FX On Loop");
            g.settleMs(200)
                    .check("and back off again", ctx -> !state(ctx).clearFxOnLoop());
        });

        // ---- 10b. the Blend Profile of each blend (doc 24 §4.15): a montage's blend in and blend
        // out can each name a per-bone table on the rig, which is what makes "the sword arm arrives
        // first" a blend rather than two montages. Asserted through the row, because what the
        // runtime reads is exactly what the row writes.
        s.group("each blend names a per-bone table, or none", g -> {
            g.step("bring Basic Settings up", ctx -> {
                var pane = (com.lowdragmc.lowdraglib2.editor.ui.View) view(ctx).basicSettings().getParent();
                pane.getViewContainer().selectView(pane);
                ctx.put(PROBE_RIG_BEFORE, state(ctx).previewSkeletonRef());
            }).settleMs(400)
                    .check("there are two profile rows — one per blend — and both offer None", ctx -> {
                        List<SelectorConfigurator<?>> rows = blendProfileRows(ctx);
                        ctx.log("profile rows " + rows.size() + ", the first offers " + candidatesOf(rows.get(0)));
                        return rows.size() == 2 && candidatesOf(rows.get(0)).contains("")
                                && candidatesOf(rows.get(1)).contains("");
                    })
                    // ⚠️ A name this rig has never heard of, which is an ordinary thing to open: a
                    // montage is authored against one skeleton and played on whatever plays it. The
                    // row has to keep saying what the asset says rather than dropping it to None.
                    // ⚠️ notifyChanged, as every edit outside these rows does: a pane built out of
                    // configurators shows what it was built with until something rebuilds it, and
                    // that is the path the editor itself takes (MontageEditorView.onStateChanged).
                    // ⚠️⚠️ And a name nothing can ever carry: the asset library is seeded across
                    // scenarios and one of them writes a real table called UpperBody, which would
                    // make "the row kept what the asset says" true for the wrong reason.
                    .step("give the blend in a table the rig does not have", ctx -> {
                        doc(ctx).setBlendIn(doc(ctx).blendIn().withProfile(ABSENT_PROFILE));
                        state(ctx).notifyChanged();
                    }).settleMs(500)
                    .step("let the pane rebuild", ctx -> {})
                    .check("the row still offers it, so opening the montage cannot lose it", ctx -> {
                        List<String> offered = candidatesOf(blendProfileRows(ctx).get(0));
                        ctx.log("blend in offers " + offered + ", asset says '"
                                + doc(ctx).blendIn().blendProfile() + "'");
                        return offered.contains(ABSENT_PROFILE)
                                && ABSENT_PROFILE.equals(doc(ctx).blendIn().blendProfile());
                    })
                    // ⚠️⚠️ And now a rig that really does carry tables — the row's own job, which
                    // nothing above exercises: it lists the rig's, and it leaves out the BLEND MASK,
                    // which is a layer's per-bone alpha and would drop every bone it does not
                    // mention if a blend scaled itself by one (doc 24 §4.15).
                    .step("point the montage at a rig carrying a table and a mask", ctx -> {
                        Skeleton probe = new Skeleton(
                                new Joint[]{new Joint("root", -1), new Joint("spine", 0)},
                                new com.lowdragmc.entitystudio.core.skeleton.LocalPose(2),
                                java.util.Map.of(
                                        PROBE_PROFILE, new BlendProfile(PROBE_PROFILE,
                                                BlendProfileMode.TIME_FACTOR,
                                                List.of(new BlendProfile.Entry("spine", 0.5f, true))),
                                        PROBE_MASK, new BlendProfile(PROBE_MASK,
                                                BlendProfileMode.BLEND_MASK,
                                                List.of(new BlendProfile.Entry("spine", 1f, true)))));
                        String ref = CharacterExample.writeAsset(SkeletonResource.INSTANCE,
                                "MontageProfileProbeRig", probe);
                        ctx.log("probe rig written as " + ref);
                        state(ctx).setPreviewSkeletonRef(ref);
                        state(ctx).notifyChanged();
                    }).settleMs(600)
                    .step("let the pane rebuild", ctx -> {})
                    .check("the picker offers the rig's table and not its mask", ctx -> {
                        List<String> offered = candidatesOf(blendProfileRows(ctx).get(0));
                        ctx.log("blend in offers " + offered);
                        return offered.contains(PROBE_PROFILE) && !offered.contains(PROBE_MASK);
                    })
                    // ⚠️ Picked in the BLEND OUT row, which is the only thing that says the second
                    // row writes the second blend: two rows built from the same getter and setter
                    // would look exactly like this until something wrote through the second one.
                    .step("pick that table in the blend out row", ctx ->
                            select(blendProfileRows(ctx).get(1), PROBE_PROFILE)).settleMs(500)
                    .step("let the pane rebuild", ctx -> {})
                    .check("it landed on the blend out, and the blend in still says what it said", ctx -> {
                        ctx.log("blend in '" + doc(ctx).blendIn().blendProfile() + "', blend out '"
                                + doc(ctx).blendOut().blendProfile() + "'");
                        return PROBE_PROFILE.equals(doc(ctx).blendOut().blendProfile())
                                && ABSENT_PROFILE.equals(doc(ctx).blendIn().blendProfile());
                    })
                    .step("pick None in the blend in row", ctx ->
                            selectNone(blendProfileRows(ctx).get(0))).settleMs(500)
                    .step("let the pane rebuild", ctx -> {})
                    .check("and that blend names no table again", ctx -> {
                        ctx.log("blend in profile '" + doc(ctx).blendIn().blendProfile() + "'");
                        return doc(ctx).blendIn().blendProfile().isEmpty();
                    })
                    // ⚠️ Put the rig and both blends back: the groups after this one pose the
                    // preview, and a montage left naming a table this document's own rig has not got
                    // would make them read a blend nobody authored.
                    .step("put the rig and the blends back", ctx -> {
                        doc(ctx).setBlendOut(doc(ctx).blendOut().withProfile(""));
                        state(ctx).setPreviewSkeletonRef(ctx.get(PROBE_RIG_BEFORE));
                        state(ctx).notifyChanged();
                    }).settleMs(400)
                    .step("let the pane rebuild", ctx -> {})
                    .check("neither blend names one now", ctx -> doc(ctx).blendIn().blendProfile().isEmpty()
                            && doc(ctx).blendOut().blendProfile().isEmpty());
        });

        // ⭐ A blend's drawn curve — Unreal's CustomCurve on the montage's FAlphaBlendArgs (user's ask, 2026-10-03:
        // "我希望我们的montage也和ue一样，可以定义blend in blend out的blend曲线（包括custom curve）"): Custom is on the
        // Blend Option list, and a key double-clicked into the blend in's plot is the blend in's, not the blend out's
        s.group("a blend's Blend Option offers Custom, and the curve drawn under it is that blend's", g -> {
            g.check("the blend in's Blend Option offers Custom", ctx ->
                    blendOption(ctx, "es_montage_blend_in_option").getCandidates()
                            .contains(com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUSTOM));
            // user's ask, 2026-10-04: a curve editor under a built-in shape is a setting that does nothing
            g.check("under a built-in shape neither blend shows a curve to draw", ctx ->
                    ctx.count("#es_montage_blend_in_curve") == 0 && ctx.count("#es_montage_blend_out_curve") == 0);
            g.step("pick Custom for the blend in", ctx -> blendOption(ctx, "es_montage_blend_in_option")
                    .setSelected(com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUSTOM)).settleMs(500);
            g.step("let the pane rebuild", ctx -> {});
            g.check("the blend in is Custom, the blend out is not", ctx ->
                    doc(ctx).blendIn().option() == com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUSTOM
                            && doc(ctx).blendOut().option()
                            != com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUSTOM);
            g.check("and the curve to draw is under the blend in only", ctx ->
                    ctx.count("#es_montage_blend_in_curve") == 1 && ctx.count("#es_montage_blend_out_curve") == 0);
            g.step("scroll the blend in's curve into view", ctx -> ctx.require("the curve is in a scroller",
                    EsUiTest.scrollToShow(blendPlot(ctx, "es_montage_blend_in_curve")))).settleMs(300);
            EsUiTest.doubleClick(g, "double-click a key into the blend in's curve", ctx -> {
                var at = blendPlot(ctx, "es_montage_blend_in_curve").screenFor(0.25f, 0.8f);
                return new float[]{at.x, at.y};
            });
            g.settleMs(300).check("the blend in's curve has the key where it was put", ctx -> {
                var curve = doc(ctx).blendIn().customCurve();
                ctx.log("blend in curve " + curve + ", blend out curve " + doc(ctx).blendOut().customCurve());
                return curve.keyCount() == 3 && Math.abs(curve.keyTime(1) - 0.25f) < 0.1f
                        && Math.abs(curve.keyValue(1) - 0.8f) < 0.1f;
            });
            g.check("and the blend out's is still the straight line", ctx ->
                    doc(ctx).blendOut().customCurve().isLinearRamp());
            g.step("read the blend in's curve as Step", ctx -> ctx.el("#es_montage_blend_in_curve_interp")
                    .as(com.lowdragmc.lowdraglib2.gui.ui.elements.Selector.class)
                    .setSelected(com.lowdragmc.entitystudio.core.clip.Interpolation.STEP)).settleMs(300);
            g.check("the blend in's curve is Step, its keys kept", ctx -> {
                var curve = doc(ctx).blendIn().customCurve();
                ctx.log("blend in curve " + curve);
                return curve.interp() == com.lowdragmc.entitystudio.core.clip.Interpolation.STEP
                        && curve.keyCount() == 3;
            });
            g.screenshot("44_montage_blend_custom_curve");
            // an undo that takes Custom away takes its curve with it — the row follows the document, not the click
            g.step("undo back past the pick of Custom", ctx -> {
                var history = EsUiTest.editor(ctx).historyView;
                int undone = 0;
                while (doc(ctx).blendIn().option() == AlphaBlendOption.CUSTOM && undone++ < 12) {
                    history.undo();
                }
                ctx.log("undone " + undone + " times");
            }).settleMs(400);
            g.check("the blend in is no longer Custom, and its curve is gone from the pane", ctx ->
                    doc(ctx).blendIn().option() != AlphaBlendOption.CUSTOM
                            && ctx.count("#es_montage_blend_in_curve") == 0);
            // back as it was: the groups after this one play the montage
            g.step("put the blend in back", ctx -> {
                doc(ctx).setBlendIn(doc(ctx).blendIn()
                        .withOption(com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.DEFAULT)
                        .withCustomCurve(com.lowdragmc.entitystudio.core.blend.BlendCurve.LINEAR));
                state(ctx).notifyChanged();
            }).settleMs(400);
        });

        // ---- 11. the montage's OWN curves. A UAnimMontage inherits RawCurveData from
        // UAnimSequenceBase, so Persona shows a Curves track here exactly as it does on a sequence —
        // and the widget is the clip editor's, because the thing being edited is the same thing.
        // What differs is whose timeline the keys are in and who wins a name clash (SlotNode).
        s.group("a montage carries curves of its own", g -> {
            g.step("press Add Curve", ctx -> {
                view(ctx).timeline().setPlayhead(CURVE_TIME);
                EsUiTest.pressIn(ctx, view(ctx), "es_montage_add_curves");
            }).settleMs(400)
                    .check("an EMPTY curve was added to the montage document", ctx -> {
                        var curves = doc(ctx).curves();
                        ctx.log("curves = " + curves.size()
                                + (curves.isEmpty() ? "" : " named '" + curves.get(0).name()
                                + "' with " + curves.get(0).keyCount() + " key(s)"));
                        return curves.size() == 1 && curves.get(0).keyCount() == 0;
                    })
                    .step("expand it into its graph", ctx ->
                            EsUiTest.pressIn(ctx, view(ctx), "es_montage_expand_curve_"))
                    .settleMs(400)
                    .waitUntil("the graph is laid out", ctx -> {
                        var box = EsUiTest.descendantsWithIdPrefix(
                                view(ctx).timeline(), "es_montage_curve_box_curve_");
                        return !box.isEmpty() && box.get(0).getSizeHeight() > 8f;
                    })
                    // ⚠️ Laid out is not on screen: in a shorter timeline the graph sits past the track list's edge,
                    // and a double-click at its coordinates lands on the transport bar instead (the serial run's
                    // window, 2026-10-04 — the sweep's taller one happened to show it)
                    .step("scroll the graph into view", ctx -> ctx.require("the graph is in a scroller",
                            EsUiTest.scrollToShow(EsUiTest.descendantsWithIdPrefix(
                                    view(ctx).timeline(), "es_montage_curve_box_curve_").get(0))))
                    .settleMs(300)
                    .step("double-click in the graph, at the playhead, a quarter down", ctx -> {
                        float[] at = curveGraphPoint(ctx);
                        ctx.input().mouseDown(at[0], at[1], 0);
                        ctx.input().mouseUp(at[0], at[1], 0);
                        ctx.input().mouseDown(at[0], at[1], 0);
                        ctx.input().mouseUp(at[0], at[1], 0);
                    }).settleMs(400)
                    // ⚠️ A QUARTER down, not halfway: the graph's default range is symmetric about
                    // zero, so a click in the middle produces 0 — and so does an implementation that
                    // ignores the cursor's y entirely.
                    .check("a key appeared at the time AND the value the cursor was on", ctx -> {
                        var curve = doc(ctx).curves().get(0);
                        ctx.log("curve keys = " + curve.keyCount()
                                + (curve.keyCount() == 0 ? "" : " first at " + curve.key(0).time()
                                + "s = " + curve.key(0).value()[0] + ", expected " + CURVE_VALUE));
                        return curve.keyCount() == 1
                                && Math.abs(curve.key(0).time() - CURVE_TIME) < 0.05f
                                && Math.abs(curve.key(0).value()[0] - CURVE_VALUE) < 0.08f;
                    })
                    .step("give it a second key so the curve has a shape", ctx -> {
                        var document = doc(ctx);
                        var curve = document.curves().get(0);
                        view(ctx).edit("es.clip.edit.add_key",
                                () -> document.insertKey(curve, CURVE_TIME + 0.5f, new float[]{1f}));
                    }).settleMs(400)
                    .check("the montage samples its own curve between the two", ctx -> {
                        var document = doc(ctx);
                        var curve = document.curves().get(0);
                        float mid = document.sampleCurve(curve, CURVE_TIME + 0.25f);
                        ctx.log("curve at the midpoint = " + mid);
                        return mid > CURVE_VALUE + 0.05f && mid < 1f;
                    });
            g.screenshot("100_montage_curve");
            EsUiTest.clickPoint(g, "save it", EsUiTest.at("#es_montage_save"));
            g.waitUntil("the tab is clean", ctx -> !view(ctx).isDirty())
                    .check("and the file carries the curve, with its keys", ctx -> {
                        IResourcePath path = ctx.get(PATH);
                        ctx.require("the montage lives in a file", path instanceof FilePath);
                        MontageDocument fromDisk = MontageFiles.read(((FilePath) path).file);
                        ctx.require("it read back", fromDisk != null);
                        ctx.log("disk curves = " + fromDisk.curves().stream()
                                .map(c -> c.name() + "×" + c.keyCount()).toList());
                        return fromDisk.curves().size() == 1
                                && fromDisk.curves().get(0).keyCount() == 2
                                && Math.abs(fromDisk.sampleCurve(fromDisk.curves().get(0), CURVE_TIME)
                                - CURVE_VALUE) < 0.08f;
                    });
        });

        // ---- 12. Display Info in this viewport too — Persona's Mesh Info is a property of a
        // preview scene, not of one editor. The counting itself is proven in es_clip_authoring §8;
        // what is asserted here is that this editor's menu drives this editor's readout, and that
        // the readout describes the montage preview's own body and its own particle scene.
        s.group("the montage viewport has the same Display Info readout", g -> {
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
            EsUiTest.pickViewOption(g, "turn Display Info on", "#es_montage_view_options", "Display Info");
            g.settleMs(600)
                    .check("it is drawn, and it is about this preview", ctx -> {
                        var lines = statsOverlay(ctx).lines();
                        int on = statsPixels(ctx);
                        int off = ctx.get(STATS_PIXELS_OFF);
                        ctx.put(STATS_PIXELS_ON, on);
                        var rig = view(ctx).preview().previewedSkeleton();
                        ctx.log(String.join("  |  ", lines) + "; light pixels " + off + " -> " + on
                                + ", rig " + (rig == null ? "none" : rig.jointCount() + " joints"));
                        ctx.require("the montage preview resolved a rig", rig != null);
                        return on > off + 60 && on > off * 1.3f
                                && !lines.get(1).startsWith("0 tris")
                                && lines.get(2).endsWith(rig.jointCount() + " bones")
                                // this viewport HAS a particle scene of its own, so it says so
                                && lines.get(3).endsWith(" particles");
                    })
                    .screenshot("80_montage_display_info");
            EsUiTest.pickViewOption(g, "turn Display Info off again", "#es_montage_view_options", "Display Info");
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

        // ---- 13. §9's scrub, for HEIGHT. A clip whose source lifts it
        // (ImportSettings.extractVerticalRootMotion) keeps its height in its root motion, and playing moves
        // the body up by it (AnimationBlueprintComponent.applyRootMotion). The scrub built its step from
        // the horizontal part alone, so a dragged playhead stood a flying montage on the floor that played
        // in the air — and §9 could not see it, because it only asks whether the body moved at all.
        // Last, because the clip goes on the end and the groups before it place things from the end.
        s.group("a scrub stands the body as high as playing there would", g -> g
                .step("stop, and append a clip that only rises, " + RISE + " blocks over a second", ctx -> {
                    view(ctx).preview().stop();
                    Track rise = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                            new float[]{0f, 1f}, new float[]{0f, 0f, 0f, 0f, RISE, 0f});
                    Clip clip = new Clip("UiTestMontageRise", 1f, false, new Track[0], Clip.NO_NOTIFIES,
                            new RootMotionTrack(rise, 1f)).withRootMotionEnabled(true);
                    var provider = EsUiTest.fileProvider(ClipResource.INSTANCE);
                    ctx.require("the clip library has a writable provider", provider != null);
                    IResourcePath path = provider.createSubPath("UiTestMontageRise");
                    provider.addResource(path, clip);
                    ctx.put(RISE_CLIP_PATH, path);
                    MontageDocument doc = doc(ctx);
                    float at = doc.duration();
                    doc.addSegment(doc.slots().get(0), path.getPathWithType(), 1f, at);
                    ctx.put(RISE_AT, at);
                })
                .settleMs(300)
                .step("paused, Loop and Reset, scrub to where it starts", ctx -> {
                    view(ctx).preview().pause();
                    view(ctx).state().setRootMotionProcess(RootMotionPreview.Process.LOOP_AND_RESET);
                    view(ctx).timeline().setPlayhead(ctx.get(RISE_AT));
                })
                .settleMs(300)
                .step("note where the body stands there", ctx -> ctx.put(RISE_FROM,
                        new Vector3f(view(ctx).preview().driver().owner().transform().localPosition())))
                .step("scrub half way up it", ctx ->
                        view(ctx).timeline().setPlayhead(ctx.<Float>get(RISE_AT) + 0.5f))
                .settleMs(300)
                .check("the body stands half the rise higher, and no further along", ctx -> {
                    Vector3f moved = new Vector3f(view(ctx).preview().driver().owner().transform().localPosition())
                            .sub(ctx.<Vector3f>get(RISE_FROM));
                    ctx.log("moved " + moved + " scrubbing half way up a rise of " + RISE);
                    return Math.abs(moved.y - RISE * 0.5f) < 0.01f
                            && Math.abs(moved.x) < 0.01f && Math.abs(moved.z) < 0.01f;
                })
                .step("scrub back to where it starts", ctx -> view(ctx).timeline().setPlayhead(ctx.get(RISE_AT)))
                .settleMs(300)
                .check("and it is back down", ctx -> {
                    float off = new Vector3f(view(ctx).preview().driver().owner().transform().localPosition())
                            .sub(ctx.<Vector3f>get(RISE_FROM)).length();
                    ctx.log("off by " + off);
                    return off < 1e-3f;
                })
                // the other branch: Loop carries the travel from wherever the body already stands
                .step("switch to Loop, still paused", ctx ->
                        view(ctx).state().setRootMotionProcess(RootMotionPreview.Process.LOOP))
                .settleMs(200)
                .step("note where the body stands now", ctx -> ctx.put(RISE_FROM,
                        new Vector3f(view(ctx).preview().driver().owner().transform().localPosition())))
                .step("scrub half way up it again", ctx ->
                        view(ctx).timeline().setPlayhead(ctx.<Float>get(RISE_AT) + 0.5f))
                .settleMs(300)
                .check("in Loop too the body stands half the rise higher", ctx -> {
                    Vector3f moved = new Vector3f(view(ctx).preview().driver().owner().transform().localPosition())
                            .sub(ctx.<Vector3f>get(RISE_FROM));
                    ctx.log("moved " + moved + " in Loop");
                    return Math.abs(moved.y - RISE * 0.5f) < 0.01f
                            && Math.abs(moved.x) < 0.01f && Math.abs(moved.z) < 0.01f;
                })
                .step("stop, and back to Loop and Reset", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).state().setRootMotionProcess(RootMotionPreview.Process.LOOP_AND_RESET);
                }));

        s.step("close the tab", ctx -> view(ctx).closeForTest())
                .settleMs(300)
                .check("it is gone", ctx -> EsUiTest.montageView(ctx) == null);

        // ⚠️⚠️ <b>Take the montage back out of the library.</b> This scenario writes one and the
        // library survives between runs, so without this every run leaves another UiTestMontage
        // behind — and this is not hypothetical bookkeeping: {@code InputAssetScenario} found its
        // own copies growing the contexts list to four times the height of its panel until the
        // cell it double-clicks went off the bottom of the screen, and failed several steps away
        // from the cause. Deleting is not weakening anything either: everything worth asserting
        // about this file has been asserted by the time this runs, including reading it back off
        // disk.
        s.teardown("close whatever is open", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the montage this scenario wrote back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(MontageResource.INSTANCE);
            IResourcePath path = ctx.get(PATH, null);
            if (provider == null || path == null) {
                ctx.log("nothing to remove: provider " + provider + ", path " + path);
                return;
            }
            ctx.log("removing " + path);
            provider.removeResource(path);
        });
        s.teardown("and the travelling clip copy it made for the root motion check", ctx -> {
            var provider = EsUiTest.fileProvider(ClipResource.INSTANCE);
            IResourcePath path = ctx.get(RM_CLIP_PATH, null);
            if (provider != null && path != null) {
                provider.removeResource(path);
            }
        });
        s.teardown("and the rising clip it made for the height check", ctx -> {
            var provider = EsUiTest.fileProvider(ClipResource.INSTANCE);
            IResourcePath path = ctx.get(RISE_CLIP_PATH, null);
            if (provider != null && path != null) {
                provider.removeResource(path);
            }
        });
    }

    // ---- helpers ----

    private static MontageEditorView view(TestContext ctx) {
        MontageEditorView view = EsUiTest.montageView(ctx);
        ctx.require("the montage editor is open", view != null);
        return view;
    }

    private static com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorState state(TestContext ctx) {
        return view(ctx).state();
    }

    /** The Display Info readout hanging off this viewport's scene. */
    private static com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay statsOverlay(TestContext ctx) {
        var sceneEditor = view(ctx).preview().sceneEditor();
        ctx.require("the montage preview has a scene editor", sceneEditor != null);
        // ⚠️ Found under THIS viewport's scene rather than by id: every preview in the editor has
        // one, and this session has had more than one open.
        for (UIElement child : sceneEditor.scene.getChildren()) {
            if (child instanceof com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay overlay) {
                return overlay;
            }
        }
        ctx.require("the montage viewport has a Display Info readout", false);
        throw new IllegalStateException();
    }

    /** Near-white pixels where the readout is drawn — nothing else up there is that colour. */
    private static int statsPixels(TestContext ctx) {
        // wide tolerance: text at 0.7 scale is mostly antialiased — see es_clip_authoring §8
        return EsUiTest.countPixels(statsOverlay(ctx), 0xFFE6E6E6, 30);
    }

    /**
     * The time scale <b>Photon</b> is holding for the FX the scrub replay put in the scene.
     *
     * <p>The replay tags its copies {@code preview-scrub} ({@code PreviewFxScrub.SCRUB_TAG}); the
     * rate is read off the runtime's root rather than off our own field, which is the point — see
     * the check that uses this.
     */
    private static float scrubbedRate(TestContext ctx) {
        var replayed = scrubbedFx(ctx);
        ctx.require("the scrub replayed the window's FX", replayed != null);
        return replayed.appliedRate();
    }

    /**
     * The <b>property</b> picker of the drive row in whatever the Details pane is showing — the
     * third search row (the notify's own FX, the drive's object, then this).
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator<String> propertyPicker(
            TestContext ctx) {
        List<com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator> found =
                new java.util.ArrayList<>();
        collectRows(view(ctx).details(),
                com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator.class, found);
        return found.size() < 3 ? null
                : (com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator<String>) found.get(2);
    }

    /**
     * How many candidates an open dropdown is <b>showing</b>: its own rows, not every button in the
     * dialog (the scroller's head and tail buttons are always there, so counting buttons can never
     * read zero). A few candidates are a plain list; more than {@code SearchStyle.maxItemCount} — five
     * by default — become a virtualised scroller that mounts only the rows on screen plus a spacer.
     */
    private static int candidateRows(com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent<?> component) {
        int listed = component.listView.getChildren().size();
        int scrolled = component.scrollerView.viewContainer.getChildren().size();
        return listed + Math.max(0, scrolled - 1);
    }

    /**
     * How many of <b>Photon's own number-function controls</b> the Details pane is drawing — a
     * colour, a gradient and the notify's Attached curve are all one of these.
     */
    private static int photonFunctionRows(TestContext ctx) {
        return photonFunctions(ctx).size();
    }

    /** Those controls themselves, in the order the pane draws them — the notify's own first. */
    private static List<com.lowdragmc.photon.client.gameobject.emitter.data.number.configurator
            .NumberFunctionConfigurator> photonFunctions(TestContext ctx) {
        List<com.lowdragmc.photon.client.gameobject.emitter.data.number.configurator
                .NumberFunctionConfigurator> found = new java.util.ArrayList<>();
        collectRows(view(ctx).details(), com.lowdragmc.photon.client.gameobject.emitter.data.number
                .configurator.NumberFunctionConfigurator.class, found);
        return found;
    }

    /** Which of the dropdown's two paths is live, and what each holds — they read alike from outside. */
    private static String paths(com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent<?> component) {
        return "list " + (component.listView.isDisplayed() ? "shown" : "hidden") + " with "
                + component.listView.getChildren().size() + ", scroller "
                + (component.scrollerView.isDisplayed() ? "shown" : "hidden") + " with "
                + component.scrollerView.viewContainer.getChildren().size() + " (spacer included)";
    }

    /**
     * The <b>red</b> the replayed FX's colour slot is holding, {@code 0..1}.
     *
     * <p>Read the way Photon reads such a slot ({@code ColorPropertyType.captureHDRColor}), so an
     * HDR slot and a plain one answer the same way and neither the packing nor the function type is
     * assumed here — what is asserted is the colour that arrived, not the shape it arrived in.
     */
    private static float scrubbedRed(TestContext ctx) {
        return scrubbedColor(ctx).getR();
    }

    /** The whole colour the slot is holding — the same reading with the intensity kept. */
    private static HDRColor scrubbedColor(TestContext ctx) {
        var replayed = scrubbedFx(ctx);
        ctx.require("the scrub replayed the window's FX", replayed != null);
        var object = replayed.object(ctx.get(DRIVE_OBJECT));
        ctx.require("the fx has the object the drive names", object instanceof FXObject);
        FXObject target = (FXObject) object;
        var type = FxPropertyTypes.find(target.getFXObjectType(), ctx.get(DRIVE_COLOR));
        ctx.require("and that object still has the colour property", type instanceof ColorPropertyType);
        return ((ColorPropertyType) type).captureHDRColor(target);
    }

    /** The FX the scrub replay put in the scene, or null — its copies carry the scrub's own tag. */
    @Nullable
    private static com.lowdragmc.entitystudio.client.fx.PhotonFxInstance scrubbedFx(TestContext ctx) {
        var tree = view(ctx).preview().previewTree();
        var live = tree == null ? null
                : com.lowdragmc.entitystudio.client.fx.LivePhotonFx.existing(tree);
        if (live == null) {
            return null;
        }
        var replayed = live.ofTag("preview-scrub");
        return replayed.isEmpty() ? null : replayed.get(0);
    }

    /**
     * The FX a notify window of this preview is playing, as the body's own registry holds them.
     *
     * <p>Told from the scrub replay's copies by their source: a window's are
     * {@code PhotonFxSource.Notify}, a replay's are {@code Script("preview-scrub")}.
     */
    private static List<com.lowdragmc.entitystudio.client.fx.PhotonFxInstance> windowFx(TestContext ctx) {
        var tree = view(ctx).preview().previewTree();
        var live = tree == null ? null
                : com.lowdragmc.entitystudio.client.fx.LivePhotonFx.existing(tree);
        if (live == null) {
            return List.of();
        }
        List<com.lowdragmc.entitystudio.client.fx.PhotonFxInstance> found = new java.util.ArrayList<>();
        for (var instance : live.all()) {
            if (instance.source() instanceof com.lowdragmc.entitystudio.client.fx.PhotonFxSource.Notify) {
                found.add(instance);
            }
        }
        return found;
    }

    /** How many particles the montage preview's own scene holds — not the world's. */
    private static int particles(TestContext ctx) {
        var effects = view(ctx).preview().previewPhotonFx();
        return effects == null ? 0 : effects.liveParticles();
    }

    /** A press and release on the middle of the element {@code selector} names — a toggle on the scene editor's top bar, a tree row. */
    private static void pressToggle(TestContext ctx, String selector) {
        var bounds = ctx.el(selector).bounds();
        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), 0);
        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), 0);
    }

    /** The point in the expanded curve graph at {@link #CURVE_TIME}, a quarter down its height. */
    private static float[] curveGraphPoint(TestContext ctx) {
        var boxes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_curve_box_curve_");
        ctx.require("the curve graph is on screen", !boxes.isEmpty());
        UIElement box = boxes.get(0);
        float x = view(ctx).timeline().timeToScreenX(CURVE_TIME);
        float y = box.getPositionY() + box.getSizeHeight() * 0.25f;
        ctx.log("graph box at " + box.getPositionX() + "," + box.getPositionY()
                + " size " + box.getSizeWidth() + "x" + box.getSizeHeight() + "; aiming at " + x + "," + y);
        return new float[]{x, y};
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

    /** A point on the first notify lane at {@code time}. */
    private static float[] notifyLanePoint(TestContext ctx, float time) {
        UIElement lane = lane(ctx, "es_clip_lane_notify");
        return new float[]{view(ctx).timeline().timeToScreenX(time),
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    // ---- §5b2's window on the notify lane ----

    /** The window §5b2 adds, by the id it was given — the one thing a rebuild keeps. */
    private static ClipDocument.NotifyItem window(TestContext ctx) {
        ClipDocument.NotifyItem item = doc(ctx).notifyById(ctx.get(WINDOW_ID));
        ctx.require("the window is in the document", item != null);
        return item;
    }

    private static void rememberWindow(TestContext ctx) {
        ctx.put(WINDOW_BEFORE, new float[]{window(ctx).time(), window(ctx).duration()});
    }

    /** A point inside the window, {@code fraction} of the way from its start to its end. */
    private static float[] windowPoint(TestContext ctx, float fraction) {
        ClipDocument.NotifyItem window = window(ctx);
        return notifyLanePoint(ctx, window.time() + window.duration() * fraction);
    }

    /** A point inside the window's right-hand resize grab — a pixel and a half in from the end. */
    private static float[] windowEdgePoint(TestContext ctx) {
        float[] at = notifyLanePoint(ctx, window(ctx).endTime());
        at[0] -= 1.5f;
        return at;
    }

    /** {@code at}, moved {@code seconds} along the timeline at its current scale. */
    private static float[] shifted(TestContext ctx, float[] at, float seconds) {
        return new float[]{at[0] + seconds * view(ctx).timeline().scale(), at[1]};
    }

    /**
     * The window's own element: the montage lane item under its middle.
     *
     * <p>By bounds rather than by index, because the item's id carries its position in the lane's
     * list and a sort would move it.
     */
    @Nullable
    private static UIElement windowElement(TestContext ctx) {
        float[] middle = windowPoint(ctx, 0.5f);
        for (UIElement item : EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_montage_item_")) {
            if (middle[0] >= item.getPositionX() && middle[0] <= item.getPositionX() + item.getSizeWidth()
                    && middle[1] >= item.getPositionY() && middle[1] <= item.getPositionY() + item.getSizeHeight()) {
                return item;
            }
        }
        return null;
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

    /**
     * The section's name row is still the row that was clicked, still focused, and reads {@code want}.
     *
     * <p>The identity is the load-bearing half: a row rebuilt between keystrokes takes the keyboard
     * with it, and every character after that goes nowhere while the field left on screen still
     * shows the one that landed — which is the whole reason these are typed one at a time.
     */
    private static boolean nameRowReads(TestContext ctx, String want) {
        List<StringConfigurator> rows = stringRows(ctx);
        if (rows.size() != 1 || rows.get(0) != ctx.<Object>get(NAME_ROW)) {
            ctx.log("the name row was replaced mid-typing: " + rows.size() + " string rows");
            return false;
        }
        String reads = rows.get(0).textField.getText();
        ctx.log("name field '" + reads + "', wanted '" + want + "', focused " + rows.get(0).textField.isFocused());
        return reads.equals(want) && rows.get(0).textField.isFocused();
    }

    /** The loop-count row is still the one clicked, still focused, and reads {@code want}. */
    private static boolean loopRowReads(TestContext ctx, String want) {
        List<NumberConfigurator> rows = numberRows(ctx);
        if (rows.size() < 4 || rows.get(3) != ctx.<Object>get(LOOP_ROW)) {
            ctx.log("the loop-count row was replaced mid-typing: " + rows.size() + " rows");
            return false;
        }
        String reads = rows.get(3).textField.getRawText();
        ctx.log("loop field '" + reads + "', wanted '" + want + "', loops " + segments(ctx).get(1).loopCount());
        return reads.equals(want) && rows.get(3).textField.isFocused();
    }

    /** A point on the section lane at {@code time} — where a right-click offers to add one. */
    private static float[] sectionLanePoint(TestContext ctx, float time) {
        UIElement lane = lane(ctx, "es_montage_lane_section");
        return new float[]{view(ctx).timeline().timeToScreenX(time),
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    /**
     * The Details pane's Next Section row.
     *
     * <p>A section pushes exactly one selector row, so this both finds it and says, by there being
     * one, that the pane is showing a section and not something else.
     */
    private static SelectorConfigurator<?> nextSectionRow(TestContext ctx) {
        List<SelectorConfigurator> found = new java.util.ArrayList<>();
        collectRows(view(ctx).details(), SelectorConfigurator.class, found);
        ctx.require("the Details pane shows exactly one selector row, the section's Next Section: "
                + found.size(), found.size() == 1);
        return found.get(0);
    }

    /**
     * The two Blend Profile rows of Basic Settings, blend in first.
     *
     * <p>Found by their <b>label</b> rather than by where they sit: the pane has six selector rows
     * and three of them offer a "None", so neither an index nor the candidates would say which is
     * which — and an index would go on finding <i>something</i> after the pane was reordered.
     */
    private static List<SelectorConfigurator<?>> blendProfileRows(TestContext ctx) {
        List<SelectorConfigurator> all = new java.util.ArrayList<>();
        collectRows(view(ctx).basicSettings(), SelectorConfigurator.class, all);
        String wanted = net.minecraft.network.chat.Component
                .translatable("es.montage.blend.profile").getString();
        List<SelectorConfigurator<?>> found = new java.util.ArrayList<>();
        List<String> labels = new java.util.ArrayList<>();
        for (SelectorConfigurator<?> row : all) {
            String label = row.label.getText().getString();
            labels.add(label);
            if (label.equals(wanted) || label.equals("es.montage.blend.profile")) {
                found.add(row);
            }
        }
        ctx.require("Basic Settings shows the two Blend Profile rows, not " + found.size()
                + " of " + all.size() + " selectors " + labels, found.size() == 2);
        return found;
    }

    /** A blend's Blend Option selector, by id — its candidates are the options themselves. */
    @SuppressWarnings("unchecked")
    private static com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<com.lowdragmc.entitystudio.core.blend.AlphaBlendOption>
            blendOption(TestContext ctx, String id) {
        return ctx.el("#" + id).as(com.lowdragmc.lowdraglib2.gui.ui.elements.Selector.class);
    }

    /** A blend's Custom Curve plot, by id. */
    private static com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator.Plot blendPlot(
            TestContext ctx, String id) {
        return ctx.el("#" + id).as(com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator.Plot.class);
    }

    /** Picks the "None" entry of a profile row — its candidates are strings, as its writer's are. */
    private static void selectNone(SelectorConfigurator<?> row) {
        select(row, "");
    }

    @SuppressWarnings("unchecked")
    private static void select(SelectorConfigurator<?> row, String value) {
        ((SelectorConfigurator<String>) row).selector.setSelected(value);
    }

    /** What a combo offers, as the raw values — {@code ""} being the "None" entry. */
    private static List<String> candidatesOf(SelectorConfigurator<?> row) {
        List<String> out = new java.util.ArrayList<>();
        for (Object candidate : row.selector.getCandidates()) {
            out.add(String.valueOf(candidate));
        }
        return out;
    }

    /** What that combo offers, as the raw values — {@code ""} being the "None" entry. */
    private static List<String> nextSectionCandidates(TestContext ctx) {
        List<String> out = new java.util.ArrayList<>();
        for (Object candidate : nextSectionRow(ctx).selector.getCandidates()) {
            out.add(String.valueOf(candidate));
        }
        return out;
    }

    /**
     * The open dropdown's item whose label reads {@code text}.
     *
     * <p>⚠️ The clickable thing is an absolutely-positioned, text-less Button laid over the label
     * at the item's full size, so its own bounds are the label's — aiming at the label's centre
     * hits it. The dialog itself lives on the UI root rather than under the selector, which is why
     * this searches from the dialog and not from the Details pane.
     */
    @org.jetbrains.annotations.Nullable
    private static UIElement candidateLabelled(TestContext ctx, String text) {
        List<TextElement> labels = new java.util.ArrayList<>();
        collectRows(nextSectionRow(ctx).selector.dialog, TextElement.class, labels);
        for (TextElement label : labels) {
            if (label.getText().getString().equals(text)) {
                return label;
            }
        }
        ctx.log("the dropdown says " + labels.stream().map(l -> l.getText().getString()).toList());
        return null;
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
        ClipDocument.NotifyItem notify = doc(ctx).notifies().get(0);
        UIElement lane = lane(ctx, "es_clip_lane_notify");
        return new float[]{view(ctx).timeline().timeToScreenX(notify.time()),
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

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

    /** Every number row in the Details pane, in the order the panel added them. */
    private static List<NumberConfigurator> numberRows(TestContext ctx) {
        List<NumberConfigurator> found = new java.util.ArrayList<>();
        collectRows(view(ctx).details(), NumberConfigurator.class, found);
        return found;
    }

    /** The one Play Effect notify in the document, or null. */
    @Nullable
    private static ClipDocument.NotifyItem playEffectItem(TestContext ctx) {
        for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
            if (item.instance() instanceof PlayPhotonFxNotify) {
                return item;
            }
        }
        return null;
    }

    @Nullable
    private static PlayPhotonFxNotify playEffect(TestContext ctx) {
        ClipDocument.NotifyItem item = playEffectItem(ctx);
        return item == null ? null : (PlayPhotonFxNotify) item.instance();
    }

    /** The Bone field of whatever the Details pane is showing, or null. */
    @Nullable
    private static com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator boneRow(TestContext ctx) {
        List<com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator> rows = new java.util.ArrayList<>();
        collectRows(view(ctx).details(), com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator.class, rows);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static <T> void collectRows(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collectRows(child, type, out);
        }
    }

    /**
     * Every string row in the Details pane. A section pushes exactly one — its name — so this both
     * finds it and says, by its count, that the pane is showing a section and nothing else.
     */
    /** The warp window's Added Translation Easing row in the Details, or null. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator<AlphaBlendOption>
            warpEasing(TestContext ctx) {
        String label = net.minecraft.network.chat.Component.translatable("es.notify.warp.easing").getString();
        List<com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator> rows = new ArrayList<>();
        collectOfType(view(ctx).details(), com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator.class,
                rows);
        for (var row : rows) {
            if (label.equals(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    /** How many curve editors the Details draw. */
    private static int curveEditors(TestContext ctx) {
        List<BlendCurveConfigurator> found = new ArrayList<>();
        collectOfType(view(ctx).details(), BlendCurveConfigurator.class, found);
        return found.size();
    }

    @Nullable
    private static <T> T firstOfType(UIElement element, Class<T> type) {
        List<T> found = new ArrayList<>();
        collectOfType(element, type, found);
        return found.isEmpty() ? null : found.get(0);
    }

    private static <T> void collectOfType(UIElement element, Class<T> type, List<? super T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collectOfType(child, type, out);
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
