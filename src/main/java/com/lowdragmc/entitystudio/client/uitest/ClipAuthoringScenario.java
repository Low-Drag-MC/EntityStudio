package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.clip.JointPoseHandle;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

import java.io.File;

/**
 * The clip editor's <b>authoring</b> half: notifies, record mode, undo and delete.
 *
 * <p>Split from {@code es_clip_editor}, which covers getting a clip open, copied and saved. This
 * one is about changing what is in it, and it exists because two of the things it checks cannot be
 * confirmed by looking:
 *
 * <ul>
 *   <li><b>Record mode.</b> A bone an animation is driving takes its world matrix from the
 *       {@code ModelPose}, and {@code ESObjectProxy.pull} refuses to write into one. So a recorder
 *       that wrote the transform instead of a key would move the bone for exactly one frame and
 *       then be overwritten, with nothing reported. "The bone moved" is therefore not the test —
 *       <b>moving the playhead away and back and finding the pose still there</b> is, because only
 *       a real keyframe survives that.</li>
 *   <li><b>Undo.</b> The history stores whole-document snapshots rather than inverse operations.
 *       That is the safe choice precisely because inverses drift, and the way it fails is
 *       silently: an undo that restores <i>almost</i> the right document.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_clip_authoring", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClipAuthoringScenario implements UIScenario {

    /** Where the notify is put, and where the pose is recorded. A whole second, so f30 at 30 fps. */
    private static final float NOTIFY_TIME = 2f;
    private static final float RECORD_TIME = 1f;
    /** The pose the "gizmo" puts the bone in: 40° about Y, far from anything a rig sits at. */
    private static final float RECORD_DEGREES = 40f;

    private static final String COPY_FILE = "copy_file";
    private static final String COPY_PATH = "copy_path";
    private static final String JOINT = "joint";
    private static final String POSED = "posed_rotation";
    private static final String MOVED_TO = "notify_moved_to";
    /**
     * Where the window section parks the notify, how long it makes it, and how much further it then
     * drags the end — <b>as fractions of the clip</b>, each with a floor in seconds.
     *
     * <p>⚠️ Not plain seconds, and that is the whole point. The lane is fitted to the clip, so a
     * window fixed in seconds is a bar whose <b>width in pixels</b> depends on how long the clip is
     * — and the clip is whichever one {@link #liveliest} found in the cache. On a 16.7 s import a
     * 0.3 s window draws thirteen pixels wide with its end handle sitting on its start handle, the
     * drag below grabs nothing, and three checks go red in a row off that one miss: the window never
     * grew, the undo that followed undid the <i>resize</i> instead, and "still lit" then asked about
     * a window that was no longer there. As a fraction the bar is the same size on every clip.
     *
     * <p>The floors are what the checks need in real time rather than in pixels: the window is
     * played through, and "still lit" waits out a point notify's whole flash inside it.
     */
    private static final float WINDOW_AT_FRACTION = 0.03f;
    private static final float WINDOW_FRACTION = 0.06f;
    private static final float WINDOW_GROW_FRACTION = 0.05f;
    private static final float WINDOW_AT_FLOOR = 0.5f;
    private static final float WINDOW_LENGTH_FLOOR = 0.3f;
    private static final float WINDOW_GROW_FLOOR = 0.4f;
    private static final String WINDOW_AFTER = "notify_window_after";
    /** What the notify's script handler points at; any reference will do, the file only carries it. */
    private static final String NOTIFY_SCRIPT_REF = "estest:attack_notify_script";
    private static final String PLAY_FROM = "notify_window_play_from";
    private static final String PLAY_STARTED_NANOS = "notify_window_play_started";
    private static final String KEYS_BEFORE = "keys_before";
    private static final String TRANSLATION_KEYS_BEFORE = "translation_keys_before";
    private static final String PLAYING_BEFORE = "playing_before";
    private static final String WHITE_BEFORE = "white_pixels_before_focus";
    private static final String BLUE_WITH_LONG_THIN = "blue_pixels_with_the_long_bone_thin";
    /** Where the curve's first key goes — clear of the notify and of the recorded correction. */
    private static final float CURVE_TIME = 4f;
    /** Where the sync marker goes — clear of the notify so a drag of one cannot snap onto it. */
    private static final float MARKER_TIME = 3f;
    /**
     * The value a click a quarter down the graph must produce: the default range is {@code [-1, 1]},
     * so a quarter down is {@code -1 + 2 * 0.75}. See {@link #graphPoint}.
     */
    private static final float CURVE_VALUE = 0.5f;
    /** Where the recorded joint is visibly somewhere else; chosen from the clip, see pickRecordTarget. */
    private static final String AWAY_TIME = "away_time";
    private static final String REBUILDS_BEFORE = "rebuilds_before";
    private static final String PAIR_BEFORE = "pair_before";
    private static final String VERSION_BEFORE_DRAG = "version_before_drag";
    private static final String SIGNATURE_BEFORE = "signature_before";
    /** What the Details pane's bone rows were showing before the playhead moved. */
    private static final String ROWS_HERE = "bone_rows_here";
    /** The joint clicked in the skeleton tree — the rig's root, the row certain to be on screen. */
    private static final String TREE_JOINT = "tree_joint";
    /**
     * Per-channel slack when counting the rig's blue. Under 7: the scene grid's Z axis {@code (117, 138, 196)}
     * is seven off {@code BONE_COLOR} on red; the rig itself is drawn in the exact colour.
     */
    private static final int BONE_TOLERANCE = 4;
    /** A euler far outside the range a decomposition would hand back unchanged. See the check. */
    private static final float AWKWARD_YAW = 100f;
    private static final String POSE_VERSION = "pose_history_size";
    private static final String HISTORY_BEFORE_POSE = "history_before_pose";
    private static final String ROTATION_BEFORE_POSE = "rotation_before_pose";
    /** Where the marquee drag started. */
    private static final String MARQUEE_FROM = "marquee_from";
    /** The off-grid keyframe time a notify has to snap onto. */
    private static final String SNAP_TARGET = "snap_target";
    private static final String RIG_BEFORE = "rig_before";
    private static final String RIG_AFTER = "rig_after";
    /** Light pixels in the viewport's top-left corner with Display Info switched off, and with it on. */
    private static final String STATS_PIXELS_OFF = "stats_pixels_off";
    private static final String STATS_PIXELS_ON = "stats_pixels_on";
    /** A cache folder no source owns, named to sort ahead of every real one. */
    private static final String ORPHAN_UUID = "00000000-0000-0000-0000-000000000000";
    private static final String ORPHAN_DIR = "orphan_dir";
    private static final String LIVE_UUID = "orphan_live_uuid";

    /** Where the first ref naming {@code part} is, or -1. */
    private static int firstContaining(java.util.List<String> refs, String part) {
        for (int i = 0; i < refs.size(); i++) {
            if (refs.get(i).contains(part)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "clip", "authoring").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        // ---- a writable clip to author into
        s.settleMs(800)
                .step("show the cached animation clips", ctx -> ctx.require("the clip panel opened",
                        EsUiTest.openResourceType(ctx, ClipResource.INSTANCE,
                                EsUiTest.cacheProvider(ClipResource.INSTANCE))))
                .settleMs(500)
                .step("copy one into the library and open the copy", ctx -> {
                    var panel = EsUiTest.providerContainer(ctx, ClipResource.INSTANCE);
                    ctx.require("the clip panel is on screen", panel != null);
                    Clip source = liveliest(panel);
                    ctx.require("there is a cached clip with keys in it", source != null);
                    File target = new File(ClipFiles.defaultSaveDir(), "UiTestAuthoring");
                    ctx.put(COPY_FILE, ClipFiles.withExtension(target));
                    IResourcePath copy = ClipProviderContainer.copyTo(source, target);
                    ctx.require("the copy was written", copy != null);
                    ctx.put(COPY_PATH, copy);
                    ((ClipProviderContainer) panel).openForEdit(copy);
                })
                .waitUntil("the copy opened", ctx -> view(ctx) != null);

        EsUiTest.collapseScene(s, ClipAuthoringScenario::view);

        s.waitUntil("the preview resolved a rig to pose it on",
                ctx -> view(ctx) != null && view(ctx).preview().skeleton() != null)
                .check("it opened writable", ctx -> view(ctx).state().writable)
                // ⚠️ A freshly opened clip is CLEAN. Inference fills in a preview rig on arrival and
                // that must not count as an edit — this editor has had "unsaved from the moment it
                // opened" twice, and both times something that ran by itself moved the version.
                .check("and clean, with Save inactive", ctx -> {
                    ClipEditorView view = view(ctx);
                    Boolean active = saveIsActive(ctx);
                    ctx.log("dirty = " + view.isDirty() + ", Save active = " + active
                            + ", preview = " + view.state().previewSubject()
                            + ", skeleton = '" + view.state().previewSkeletonRef() + "'");
                    return !view.isDirty() && Boolean.FALSE.equals(active);
                })
                // the subject alone: a clip authored on the model's own rig names no other skeleton
                .check("inference filled the preview subject anyway", ctx -> {
                    ClipEditorView view = view(ctx);
                    return view.state().previewSubject().isSourceModel()
                            && view.state().previewSkeletonRef().isEmpty();
                })
                // Persona's default: root motion is processed (Loop and Reset) unless the asset has
                // none. A clip that crosses a room must not open walking on the spot.
                .check("and root motion is processed by default, Loop and Reset", ctx ->
                        view(ctx).state().rootMotionProcess()
                                == com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview.Process.LOOP_AND_RESET);

        // ⚠️ A cache folder no source owns any more — the source deleted, or re-imported under a new
        // uuid — holds the very same rig. On a real library one sorted ahead of its live twin, won the
        // joint match, and every copied clip of that rig previewed nothing. Made here, sorting first.
        s.step("leave an orphaned copy of the preview's rig in the cache, sorting first", ctx -> {
            var source = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.findByRef(
                    com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource.INSTANCE,
                    view(ctx).state().previewSubject().ref());
            ctx.require("the preview is on a source", source != null);
            File from = com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.cacheDir(source.uuid());
            File orphan = com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.cacheDir(ORPHAN_UUID);
            ctx.put(ORPHAN_DIR, orphan);
            ctx.put(LIVE_UUID, String.valueOf(source.uuid()));
            // every rig and mesh the source has, so the orphan holds the preview's rig whichever it is — one file
            // picked out of an unordered listing could be another rig, and the check below pass for that reason
            for (String kind : new String[]{"skeleton", "mesh"}) {
                File[] files = new File(from, kind).listFiles(File::isFile);
                ctx.require("the source has a " + kind, files != null && files.length > 0);
                File into = new File(orphan, kind);
                ctx.require("made the orphan's " + kind + " folder", into.mkdirs() || into.isDirectory());
                for (File file : files) {
                    try {
                        java.nio.file.Files.copy(file.toPath(), new File(into, file.getName()).toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            }
            com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.invalidate();
        }).check("the orphan's rig is listed, ahead of the live one — the tie it used to win", ctx -> {
            java.util.List<String> rigs = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup
                    .listRefs(com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource.INSTANCE).stream()
                    .map(java.util.Map.Entry::getKey).toList();
            int orphanAt = firstContaining(rigs, ORPHAN_UUID);
            int liveAt = firstContaining(rigs, ctx.get(LIVE_UUID));
            ctx.log("rigs " + rigs + ", the orphan's at " + orphanAt + ", the live source's at " + liveAt);
            return orphanAt >= 0 && liveAt >= 0 && orphanAt < liveAt;
        }).check("the copy still infers a source that exists, not the orphan", ctx -> {
            PreviewSubject inferred = com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects.infer(
                    ctx.get(COPY_PATH), view(ctx).state().document.toAsset(), null, "");
            ctx.log("inferred " + inferred + " with the orphan in place");
            return com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects.resolves(inferred);
        }).step("take the orphan away again", ClipAuthoringScenario::removeOrphan);

        // ---- 0. the shell's own layout. ⚠️ Worth a check of its own, because nothing about it is
        // visible in a screenshot of the middle: this view is a toolbar row ABOVE a
        // SplittableWindow, and a SplittableWindow makes itself 100% tall in its constructor. With
        // LDLib2's flex-shrink defaulting to 0, the two of them together came to sixteen pixels
        // more than the view they sit in, and the bottom of the timeline — its horizontal scrollbar
        // — hung outside the editor.
        s.check("the panes fit inside the editor view rather than hanging past it", ctx -> {
            ClipEditorView view = view(ctx);
            float viewBottom = view.getPositionY() + view.getSizeHeight();
            var timeline = view.timeline();
            float timelineBottom = timeline.getPositionY() + timeline.getSizeHeight();
            ctx.log("editor bottom = " + viewBottom + ", timeline bottom = " + timelineBottom
                    + " (timeline is " + timeline.getSizeHeight() + "px tall)");
            return timeline.getSizeHeight() > 20f && timelineBottom <= viewBottom + 1f;
        });

        // ---- 0b. Snap to Frames has two controls — the transport toggle and a Basic Settings row —
        // over ONE field. Neither used to read it back, so whichever you had not touched last showed
        // the wrong thing.
        // ⚠️ scoped to the timeline: `es_clip_snap` is a PREFIX of the Basic Settings row's own id,
        // and the left column comes first in the tree, so pressing it inside the whole view pressed
        // the row's label and reported nothing at all
        s.step("flip Snap to Frames from the timeline's toggle",
                ctx -> EsUiTest.pressIn(ctx, view(ctx).timeline(), "es_clip_snap"))
                .settleMs(400)
                .check("the setting flipped and the Basic Settings row followed", ctx -> {
                    boolean on = view(ctx).state().snapToFrames();
                    Boolean row = snapRowShows(ctx);
                    ctx.log("snapToFrames = " + on + ", Basic Settings row shows " + row);
                    return !on && Boolean.FALSE.equals(row);
                })
                .step("and set it back from the model, behind both controls' backs",
                        ctx -> view(ctx).state().setSnapToFrames(true))
                .settleMs(400)
                .check("both controls followed that too", ctx -> {
                    Boolean row = snapRowShows(ctx);
                    Boolean toggle = timelineSnapShows(ctx);
                    ctx.log("Basic Settings row = " + row + ", transport toggle = " + toggle);
                    return Boolean.TRUE.equals(row) && Boolean.TRUE.equals(toggle);
                });

        // ---- 1. notifies: add at the playhead, drag it, and find it in the file
        s.step("put the playhead where the notify goes", ctx -> {
            view(ctx).state().setPlayhead(NOTIFY_TIME);
            view(ctx).timeline().fitToClip();
        }).settleMs(300)
                .step("add a notify at the playhead", ctx -> {
                    ClipTrack lane = notifyRow(ctx);
                    NotifyTrackEditor.INSTANCE.addAt(view(ctx).timeline(), lane,
                            view(ctx).timeline().stateForTest(lane), view(ctx).state().playhead());
                })
                .settleMs(300)
                .check("Save lit up once there was something to save", ctx -> {
                    Boolean active = saveIsActive(ctx);
                    ctx.log("dirty = " + view(ctx).isDirty() + ", Save active = " + active);
                    return view(ctx).isDirty() && Boolean.TRUE.equals(active);
                })
                .check("one notify landed on the playhead", ctx -> {
                    var notifies = view(ctx).state().document.notifies();
                    ctx.log("notifies = " + notifies.size()
                            + (notifies.isEmpty() ? "" : " at " + notifies.get(0).time()));
                    return notifies.size() == 1
                            && Math.abs(notifies.get(0).time() - NOTIFY_TIME) < 1e-3f;
                });

        EsUiTest.drag(s, "drag the notify a second later",
                ClipAuthoringScenario::notifyPoint, ctx -> notifyPointOffset(ctx, 1f));

        s.settleMs(300).check("the notify moved along the lane", ctx -> {
            float now = view(ctx).state().document.notifies().get(0).time();
            ctx.log("notify moved to " + now + "s");
            ctx.put(MOVED_TO, now);
            return now > NOTIFY_TIME + 0.5f;
        });

        // ---- 1a. the notify FIRES. Everything above this only proves a marker can be put on a
        // lane and dragged; a marker that never emits anything is decoration. The preview plays the
        // live document through AnimationComponent, whose events come from Clip.collectEvents — the
        // same rule SequencePlayerNode obeys in the world — so what lights up here is the real
        // thing, at the real time, and not a second guess made in the UI.
        s.step("rewind to just before the notify and play", ctx -> {
            ClipEditorView view = view(ctx);
            float from = Math.max(0f, ctx.<Float>get(MOVED_TO) - 0.4f);
            view.state().setPlayhead(from);
            view.preview().driver().setTime(from);
            view.preview().play();
            ctx.log("playing from " + from + "s towards the notify at " + ctx.<Float>get(MOVED_TO) + "s");
        }).waitUntil("the notify lit up as the preview crossed it", ctx -> {
            var notifies = view(ctx).state().document.notifies();
            return !notifies.isEmpty() && view(ctx).state().isNotifyFiring(notifies.get(0));
        }).screenshot("95_clip_notify_fired")
                .step("stop the preview", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).state().setPlayhead(NOTIFY_TIME);
                })
                // ⚠️⚠️ <b>Waited for, not timed.</b> The flash is {@code FLASH_TICKS = 6} counted
                // down one per UI tick, which is 300 ms at twenty ticks a second — and this used to
                // be a flat 400 ms settle, a hundred milliseconds of margin against a clock the
                // scenario does not control. Four headless clients sharing a machine tick slower
                // than that and it went red, describing itself as a highlight that would not decay.
                //
                // The half above already waits for the notify to light; this is the same question
                // in reverse and had no business being asked differently. It cannot pass vacuously
                // either: it only runs after that wait has proved the thing was lit.
                .timeoutMs(10_000)
                .waitUntil("and the highlight decayed once it stopped firing", ctx -> {
                    var notifies = view(ctx).state().document.notifies();
                    return notifies.isEmpty() || !view(ctx).state().isNotifyFiring(notifies.get(0));
                });

        // ---- 1b. the keyboard, which in the first version of this widget was completely dead:
        // it had a KEY_DOWN listener on a non-focusable element, and ModularUI only sends KEY_DOWN
        // to the FOCUSED element (ModularUI.java:1142-1178). Clicking a lane has to focus the
        // timeline for any of this to arrive.
        s.step("click the notify lane so the timeline takes focus", ctx -> {
            var lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_lane_notify");
            ctx.require("the notify lane is on screen", !lanes.isEmpty());
            UIElement lane = lanes.get(0);
            float x = lane.getPositionX() + lane.getSizeWidth() * 0.8f;
            float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
            ctx.input().mouseDown(x, y, 0);
            ctx.input().mouseUp(x, y, 0);
        }).settleMs(200)
                .check("the timeline is focused", ctx -> {
                    boolean focused = view(ctx).timeline().isFocused();
                    ctx.log("timeline focused = " + focused);
                    return focused;
                })
                .step("press Space", ctx -> {
                    ctx.put(PLAYING_BEFORE, view(ctx).state().isPlaying());
                    ctx.input().keyDown(GLFW.GLFW_KEY_SPACE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_SPACE, 0);
                }).settleMs(300)
                .check("Space started playback", ctx -> {
                    boolean before = ctx.get(PLAYING_BEFORE);
                    boolean now = view(ctx).state().isPlaying();
                    ctx.log("playing " + before + " -> " + now);
                    return now != before;
                })
                .step("press Space again", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_SPACE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_SPACE, 0);
                }).settleMs(300)
                .check("and stopped it again", ctx -> !view(ctx).state().isPlaying())
                .step("put the playhead back where the notify test left it", ctx -> {
                    view(ctx).preview().stop();
                    view(ctx).state().setPlayhead(NOTIFY_TIME);
                });

        // ---- 2. undo/redo, on the drag that just happened
        s.step("undo the drag", ctx -> EsUiTest.editor(ctx).historyView.undo()).settleMs(300)
                .check("the notify is back where it was added", ctx -> {
                    var notifies = view(ctx).state().document.notifies();
                    ctx.log("after undo: " + notifies.size() + " notify at "
                            + (notifies.isEmpty() ? "-" : notifies.get(0).time()));
                    return notifies.size() == 1
                            && Math.abs(notifies.get(0).time() - NOTIFY_TIME) < 1e-3f;
                })
                .step("undo the add as well", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("and now there is no notify at all",
                        ctx -> view(ctx).state().document.notifies().isEmpty())
                .step("redo both", ctx -> {
                    EsUiTest.editor(ctx).historyView.redo();
                    EsUiTest.editor(ctx).historyView.redo();
                }).settleMs(300)
                .check("redo put it back where the drag left it", ctx -> {
                    var notifies = view(ctx).state().document.notifies();
                    float expected = ctx.get(MOVED_TO);
                    ctx.log("after redo: " + notifies.size() + " notify at "
                            + (notifies.isEmpty() ? "-" : notifies.get(0).time()) + ", expected " + expected);
                    return notifies.size() == 1
                            && Math.abs(notifies.get(0).time() - expected) < 1e-3f;
                });

        // ---- 1'. ⚠️ MULTI-SELECT AND GROUP DRAG. This is complaint 3, and nothing above tests it:
        // dragging one marker moves one marker whether or not the implementation understands
        // selections. Two markers, both selected, one dragged, BOTH have to move — and a lane whose
        // markers are elements could not have had this at all, which is why they are drawn.
        s.step("add a second notify further along", ctx -> {
            ClipTrack lane = notifyRow(ctx);
            NotifyTrackEditor.INSTANCE.addAt(view(ctx).timeline(), lane,
                    view(ctx).timeline().stateForTest(lane), NOTIFY_TIME + 2f);
        }).settleMs(300)
                .check("there are two notifies and the new one is selected", ctx -> {
                    ctx.log("notifies = " + view(ctx).state().document.notifies().size()
                            + ", selected = " + selectedNotifies(ctx));
                    return view(ctx).state().document.notifies().size() == 2
                            && selectedNotifies(ctx) == 1;
                })
                // the seam complaint 7's fix rests on: whoever selects something says what to show,
                // and the Details pane knows nothing about notifies
                .check("selecting ONE notify pushed its own fields into Details", ctx -> {
                    boolean pushed = view(ctx).details().pushedConfigurable() != null;
                    ctx.log("Details has something pushed = " + pushed);
                    return pushed;
                })
                .step("shift-click the first one to add it to the selection", ctx -> {
                    float[] at = pointOfNotify(ctx, 0);
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_SHIFT, 0);
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_SHIFT, 0);
                }).settleMs(200)
                .check("both are selected now", ctx -> {
                    ctx.log("selected = " + selectedNotifies(ctx));
                    return selectedNotifies(ctx) == 2;
                })
                .check("and Details stopped showing one notify's fields", ctx -> {
                    // two selected is not "a notify" — there is no single id or time to edit, and
                    // leaving the first one's fields up would let an author edit one of two
                    boolean pushed = view(ctx).details().pushedConfigurable() != null;
                    ctx.log("Details still has something pushed = " + pushed);
                    return !pushed;
                })
                .step("remember where both of them are", ctx -> {
                    var notifies = view(ctx).state().document.notifies();
                    ctx.put(PAIR_BEFORE, new float[]{notifies.get(0).time(), notifies.get(1).time()});
                });

        EsUiTest.drag(s, "drag the SECOND one half a second later",
                ctx -> pointOfNotify(ctx, 1), ctx -> {
                    float[] here = pointOfNotify(ctx, 1);
                    return new float[]{here[0] + 0.5f * view(ctx).timeline().scale(), here[1]};
                });

        s.settleMs(300)
                .check("BOTH moved, by the same amount", ctx -> {
                    float[] before = ctx.get(PAIR_BEFORE);
                    var notifies = view(ctx).state().document.notifies();
                    float d0 = notifies.get(0).time() - before[0];
                    float d1 = notifies.get(1).time() - before[1];
                    ctx.log("moved by " + d0 + " and " + d1 + " (from "
                            + before[0] + ", " + before[1] + ")");
                    return d0 > 0.2f && Math.abs(d0 - d1) < 1e-3f;
                })
                .step("click empty lane space to clear the selection", ctx -> {
                    UIElement lane = notifyLane(ctx);
                    float x = lane.getPositionX() + lane.getSizeWidth() * 0.92f;
                    float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
                    ctx.input().mouseDown(x, y, 0);
                    ctx.input().mouseUp(x, y, 0);
                }).settleMs(300)
                .check("that cleared the selection", ctx -> {
                    ctx.log("selected = " + selectedNotifies(ctx));
                    return selectedNotifies(ctx) == 0;
                })
                .step("remove the second notify again", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    view(ctx).edit("es.clip.edit.remove_notify",
                            () -> document.removeNotify(document.notifies().get(1)));
                    // put the first one back where the single-notify checks below expect it
                    ctx.put(MOVED_TO, document.notifies().get(0).time());
                }).settleMs(300)
                .check("one notify left", ctx -> view(ctx).state().document.notifies().size() == 1);

        // ---- 1c. WINDOWS. A notify with a duration is Unreal's notify STATE: it draws as a bar, its
        // end is a handle, and it stays lit for as long as the preview is inside it rather than
        // flashing once. Everything above is a point; the lane has to be both.
        //
        // ⚠️ Moved to the front of the clip for this section and put back afterwards: the window is
        // dragged longer and then played through, and that has to fit inside whatever clip the
        // library handed us — a window that ran past the clip's end could never be "left" by the
        // playhead, and the wait below would time out describing itself as a bar that never went
        // dark. How long is a fraction of the clip; see WINDOW_FRACTION for why it cannot be seconds.
        s.step("move the notify to the front and give it a window", ctx -> {
            ClipDocument document = view(ctx).state().document;
            var notify = document.notifies().get(0);
            float at = windowAt(ctx);
            float length = windowLength(ctx);
            ctx.log("clip is " + document.duration() + "s, so the window is " + length
                    + "s at " + at + "s");
            view(ctx).edit("es.clip.edit.move_notify", () -> document.moveNotify(notify, at));
            // a window is a TYPE, not a duration (UAnimNotifyState vs UAnimNotify): "Replace with
            // Notify State..." first, then the width — a point's duration is always 0
            view(ctx).edit("es.clip.edit.replace_notify", () -> document.replaceNotify(notify,
                    new com.lowdragmc.entitystudio.runtime.notify.NamedNotifyState(notify.label())));
            view(ctx).edit("es.clip.edit.resize_notify", () -> document.setNotifyDuration(notify, length));
            view(ctx).state().setPlayhead(at);
            view(ctx).timeline().fitToClip();
        }).settleMs(300)
                .check("it is a window now", ctx -> {
                    var notify = view(ctx).state().document.notifies().get(0);
                    ctx.log("window [" + notify.time() + ", " + notify.endTime() + ")");
                    return notify.isState() && Math.abs(notify.duration() - windowLength(ctx)) < 1e-3f;
                });

        EsUiTest.drag(s, "drag the window's end later",
                ClipAuthoringScenario::notifyEndPoint, ctx -> notifyEndOffset(ctx, windowGrow(ctx)));

        s.settleMs(300).check("the window grew, and only its end moved", ctx -> {
            var notify = view(ctx).state().document.notifies().get(0);
            ctx.log("window now " + notify.time() + "s + " + notify.duration() + "s");
            ctx.put(WINDOW_AFTER, notify.duration());
            // most of the drag, not all of it: the end snaps to a frame on the way
            return notify.duration() > windowLength(ctx) + windowGrow(ctx) * 0.6f
                    && Math.abs(notify.time() - windowAt(ctx)) < 1e-3f;
        })
                .step("undo the resize", ctx -> EsUiTest.editor(ctx).historyView.undo()).settleMs(300)
                .check("undo put the end back", ctx ->
                        Math.abs(view(ctx).state().document.notifies().get(0).duration()
                                - windowLength(ctx)) < 1e-3f)
                .step("redo it", ctx -> EsUiTest.editor(ctx).historyView.redo()).settleMs(300)
                .check("redo grew it again", ctx ->
                        Math.abs(view(ctx).state().document.notifies().get(0).duration()
                                - ctx.<Float>get(WINDOW_AFTER)) < 1e-3f);

        s.step("rewind to just before the window and play", ctx -> {
            ClipEditorView view = view(ctx);
            float from = Math.max(0f, windowAt(ctx) - 0.3f);
            view.state().setPlayhead(from);
            view.preview().driver().setTime(from);
            view.preview().play();
            ctx.put(PLAY_FROM, from);
            ctx.put(PLAY_STARTED_NANOS, System.nanoTime());
        }).waitUntil("the window lit as the preview entered it", ctx -> {
            var notifies = view(ctx).state().document.notifies();
            return !notifies.isEmpty() && view(ctx).state().isNotifyFiring(notifies.get(0));
        }).screenshot("95b_clip_notify_window_lit")
                // longer than a point's whole flash (FLASH_TICKS = 6 ticks = 300 ms): a bar that
                // were merely flashing would be dark again by now
                //
                // ⚠️ The wait is the whole substance of this check, so it gets a step of its own to
                // hang off. {@code settleMs} binds to the NEXT step and waits AFTER that step's
                // body — so written as {@code .settleMs(400).check(..)} the check ran on the
                // default sixty milliseconds and the four hundred were spent after it, on the way
                // to the step below. "STILL lit" was then a question asked a twentieth of a second
                // after the window opened, which a point notify's flash would have passed just as
                // well, and the whole point-versus-window distinction went untested.
                .settleMs(400)
                .step("let the preview run past a point notify's whole flash", ctx -> {})
                .check("and it is STILL lit while the playhead is inside it", ctx -> {
                    var notify = view(ctx).state().document.notifies().get(0);
                    // the ruler's playhead: normalised, so a looping clip reads as a time IN the
                    // clip rather than as how long the preview has been running
                    float at = view(ctx).state().playhead();
                    boolean lit = view(ctx).state().isNotifyFiring(notify);
                    ctx.log("playhead " + at + "s, window [" + notify.time() + ", " + notify.endTime()
                            + "), lit = " + lit);
                    return at >= notify.time() && at < notify.endTime() && lit;
                })
                // ⚠️ The scene calls updateFrame on EVERY object of the mirrored tree, and once
                // every proxy held the adapter, a document advanced once per object per frame —
                // the window above went dark in a fraction of its length. Real time, loosely:
                // a stalled frame is clamped, so the preview may run slow, but never fast.
                .check("and the preview advanced at real time, not once per mirrored object", ctx -> {
                    float advanced = view(ctx).state().playhead() - ctx.<Float>get(PLAY_FROM);
                    float elapsed = (System.nanoTime() - ctx.<Long>get(PLAY_STARTED_NANOS)) / 1e9f;
                    ctx.log("clip advanced " + advanced + "s in " + elapsed + "s of wall time");
                    return elapsed > 0f && advanced / elapsed < 1.5f;
                })
                .timeoutMs(10_000)
                .waitUntil("and dark once the playhead left it", ctx -> {
                    var notify = view(ctx).state().document.notifies().get(0);
                    return view(ctx).preview().driver().getTime() >= notify.endTime() + 0.05f
                            && !view(ctx).state().isNotifyFiring(notify);
                })
                .step("stop, and make it the point it was, where it was", ctx -> {
                    view(ctx).preview().stop();
                    ClipDocument document = view(ctx).state().document;
                    var notify = document.notifies().get(0);
                    float back = ctx.get(MOVED_TO);
                    view(ctx).edit("es.clip.edit.replace_notify", () -> document.replaceNotify(notify,
                            new com.lowdragmc.entitystudio.runtime.notify.NamedNotify(notify.label())));
                    view(ctx).edit("es.clip.edit.move_notify", () -> document.moveNotify(notify, back));
                    view(ctx).state().setPlayhead(NOTIFY_TIME);
                    view(ctx).timeline().fitToClip();
                }).settleMs(300)
                .check("a point again, back at the time the drag left it", ctx -> {
                    var notify = view(ctx).state().document.notifies().get(0);
                    return !notify.isState() && Math.abs(notify.time() - ctx.<Float>get(MOVED_TO)) < 1e-3f;
                });

        // Dragging the end selected the notify and pushed its fields into Details, as any click on
        // it would. Clicking empty lane space is how an author puts that down — and what the
        // sections after this one, which read Details for a BONE, count on having been done.
        s.step("click empty lane space to put the notify down", ctx -> {
            float[] at = emptyLanePoint(ctx);
            ctx.input().mouseDown(at[0], at[1], 0);
            ctx.input().mouseUp(at[0], at[1], 0);
        }).settleMs(200).check("nothing is selected, and Details is back to the default pane", ctx -> {
            boolean pushed = view(ctx).details().pushedConfigurable() != null;
            ctx.log("selected = " + selectedNotifies(ctx) + ", Details has something pushed = " + pushed);
            return selectedNotifies(ctx) == 0 && !pushed;
        });

        // ---- 3. posing a bone, and Key. Unreal's model: drag whenever you like, press Key.
        //
        // ⚠️ Driven through the UI, not the API. The version before this called
        // `state.setRecording(true)` and `setTransformGizmoMode(ROTATE)` itself — and passed, while
        // the editor shipped with no gizmo-mode control at all and a record toggle two tabs from the
        // bone. A test that reaches past the controls cannot notice that they are missing.
        // ⚠️ Bones is an EDITOR setting now (EditorPrefs) and survives the run, so this says what it
        // starts from rather than trusting a default.
        s.step("start from a known viewport", ctx -> {
            view(ctx).state().setShowSkeleton(true);
            // ⚠️ These two default to ON now and are remembered between runs, so this says what the
            // scenario runs under: FX Scrub pauses the particle scene and replays it on every
            // document change, which is a lot of work for a scenario that never looks at a particle.
            view(ctx).state().setScrubFx(false);
            view(ctx).state().setClearFxOnLoop(false);
        });
        s.step("pick a joint to pose", ctx -> {
            ClipEditorView view = view(ctx);
            SceneEditor sceneEditor = view.preview().sceneEditor();
            ctx.require("the preview has a scene editor", sceneEditor != null);
            view.state().setPlayhead(RECORD_TIME);
            // ⚠️ Not just any animated joint. The acceptance check below is "move the playhead away
            // and the pose changes, come back and it is there"; on a joint whose rotation the clip
            // does NOT animate, a constant correction over a constant base is the same rotation
            // everywhere, and that check passes without proving anything. Pick one that moves.
            Object[] target = pickRecordTarget(view.state().document);
            ctx.require("the clip animates some joint's rotation away from " + RECORD_TIME + "s",
                    target != null);
            String joint = (String) target[0];
            ctx.put(JOINT, joint);
            ctx.put(AWAY_TIME, (Float) target[1]);
            ctx.log("posing " + joint + " at " + RECORD_TIME + "s; it is visibly elsewhere at "
                    + ctx.<Float>get(AWAY_TIME) + "s");
            view.state().setFocusedJoint(joint);
        }).settleMs(400)
                // ⚠️ The SCENE EDITOR's own gizmo bar, found by position rather than by id, because
                // it has none: SceneEditor.initGizmos() adds translate / rotate / scale / space, in
                // that order. This editor used to add three letter-toggles of its own beside them,
                // which is what a test could name — and having a name is not a reason for a control
                // to exist. Clicking the real one is still clicking the real one.
                .step("press the viewport's rotate gizmo toggle", ctx -> {
                    var bar = view(ctx).preview().sceneEditor().gizmoBar;
                    ctx.require("the gizmo bar is shown for the focused bone",
                            bar.isDisplayed() && bar.getChildren().size() > 1);
                    UIElement rotate = bar.getChildren().get(1);
                    ctx.input().mouseDown(rotate.getPositionX() + rotate.getSizeWidth() / 2f,
                            rotate.getPositionY() + rotate.getSizeHeight() / 2f, 0);
                    ctx.input().mouseUp(rotate.getPositionX() + rotate.getSizeWidth() / 2f,
                            rotate.getPositionY() + rotate.getSizeHeight() / 2f, 0);
                })
                .settleMs(200)
                .check("the viewport is in rotate mode", ctx -> {
                    var mode = view(ctx).preview().sceneEditor().getTransformGizmoMode();
                    ctx.log("gizmo mode = " + mode);
                    return mode == TransformGizmo.Mode.ROTATE;
                })
                // ⚠️ NOTHING is armed, and no correction row is created first. That is the point:
                // in Unreal a bone is dragged whenever the author likes. The row appears because the
                // key appears, not the other way round.
                .check("no correction exists for that joint yet", ctx -> {
                    var channel = view(ctx).state().document
                            .additiveChannel(ctx.get(JOINT), ClipDocument.AdditivePath.ROTATION);
                    ctx.log("rotation channel = " + (channel == null ? "none" : channel.keyCount()));
                    return channel == null;
                })
                .screenshot("94_clip_bone_selected")
                // the focused joint is also drawn: the rig through the body, that joint white, as the
                // montage editor and the skeleton editor draw it — and the top bar's Bones switch,
                // pressed, takes it away and brings it back. Pixels, because within BONE_TOLERANCE
                // the bone colour is drawn by nothing else in this viewport — the grid's Z axis is
                // the nearest thing, and the reason the slack is not wider.
                // ⚠️ "gone" is a bound, not zero, for whatever of the model's own shading lands in
                // the colour. A drawn rig is a few thousand.
                .timeoutMs(5_000).waitUntil("the viewport draws the rig for the focused joint", ctx -> {
                    int bone = EsUiTest.countPixels(view(ctx).preview(),
                            com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                    ctx.log("bone-coloured pixels: " + bone);
                    return bone > 100;
                });
        // through the top bar's View menu — one button and a ticked entry each, since a strip of
        // switches overlapped into a smear on a header this narrow
        EsUiTest.pickViewOption(s, "turn Bones off from the View menu", "#es_clip_view_options", "Bones");
        s.settleMs(200)
                .check("the option is off", ctx -> !view(ctx).state().showSkeleton())
                .timeoutMs(5_000).waitUntil("and the rig is gone from the viewport", ctx -> {
                    int bone = EsUiTest.countPixels(view(ctx).preview(),
                            com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                    ctx.log("bone-coloured pixels with the option off: " + bone);
                    return bone < 20;
                });
        EsUiTest.pickViewOption(s, "pick it again", "#es_clip_view_options", "Bones");
        s.settleMs(200)
                .timeoutMs(5_000).waitUntil("and the rig is back", ctx -> view(ctx).state().showSkeleton()
                        && EsUiTest.countPixels(view(ctx).preview(),
                        com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE) > 100)
                // ⚠️ The gizmo is on a JointPoseHandle, not on the bone's own ESTransform, and
                // that is the whole adaptation to LDLib2's ITransform: ESTransform REFUSES a
                // world-space write while an animation drives the bone, so aiming the gizmo at it
                // would make the drag silently do nothing. Checking which object it is on is the
                // only way a test can tell those two apart — they look identical on screen.
                .check("the gizmo is on a pose handle for that joint", ctx -> {
                    ClipEditorView view = view(ctx);
                    var target = view.preview().gizmoTarget();
                    ctx.log("gizmo target = " + (target == null ? null : target.getClass().getSimpleName())
                            + " for joint " + (target instanceof JointPoseHandle h ? h.jointName() : "-"));
                    return target instanceof JointPoseHandle handle
                            && handle.jointName().equals(ctx.<String>get(JOINT));
                })
                .check("and it reads the POSED bone, not its reference pose", ctx -> {
                    // the difference this catches: ESTransform.localRotation() is the bone's
                    // reference pose for a driven bone. If the handle delegated to it, the gizmo
                    // would sit in a T-pose while the character stands somewhere else.
                    ClipEditorView view = view(ctx);
                    // ⚠️ Read through ITransform, NOT by casting to JointPoseHandle. A cast turns a
                    // wrong target into a ClassCastException, which aborts the scenario at this step
                    // — so every check after it stops running and the report shows two reds for a
                    // change that actually breaks eight. An assertion has to survive being false.
                    var handle = view.preview().gizmoTarget();
                    ctx.require("the gizmo has a target", handle != null);
                    var bone = view.preview().boneObject(view.preview().jointIndex(ctx.get(JOINT)));
                    ctx.require("the joint has a bone object", bone != null);
                    Quaternionf reference = new Quaternionf(bone.transform().localRotation());
                    Quaternionf posed = new Quaternionf(handle.localRotation());
                    ctx.log("reference " + reference + " vs posed " + posed);
                    return !sameRotation(reference, posed);
                })
                // ⭐ And the Details pane shows the same thing. This is complaint 2: the pane used to
                // draw the joint's un-keyed CORRECTION, so on a clip that was plainly animating it
                // read 0,0,0 / 0,0,0 / 1,1,1 at every frame — the correct value of a correction
                // nobody had made, and no answer at all to "where is this bone".
                .check("the Details pane is showing the focused bone's own transform", ctx -> {
                    var subject = view(ctx).details().boneSubject();
                    ctx.log("Details bone subject = "
                            + (subject == null ? "none" : subject.jointName()));
                    return subject != null && subject.jointName().equals(ctx.<String>get(JOINT));
                })
                .step("read what those rows say here, then scrub somewhere else", ctx -> {
                    ClipEditorView view = view(ctx);
                    var subject = view.details().boneSubject();
                    ctx.require("the Details pane is showing the bone", subject != null);
                    // ⚠️ rowValues, not the ITransform getters: those re-read the rig, so they would
                    // answer "where is the bone" when the question is "what does the pane SAY".
                    Quaternionf shown = new Quaternionf();
                    subject.rowValues(new org.joml.Vector3f(), shown, new org.joml.Vector3f());
                    ctx.put(ROWS_HERE, shown);
                    float away = ctx.get(AWAY_TIME);
                    view.state().setPlayhead(away);
                    view.preview().driver().setTime(away);
                })
                .settleMs(500)
                .check("and they follow the playhead instead of standing still at the identity", ctx -> {
                    var subject = view(ctx).details().boneSubject();
                    ctx.require("the Details pane is still showing the bone", subject != null);
                    Quaternionf now = new Quaternionf();
                    subject.rowValues(new org.joml.Vector3f(), now, new org.joml.Vector3f());
                    Quaternionf before = ctx.get(ROWS_HERE);
                    ctx.log("bone rows at " + RECORD_TIME + "s = " + before
                            + ", at " + ctx.<Float>get(AWAY_TIME) + "s = " + now);
                    // both halves matter: a pane wired back to the correction would report the
                    // identity at both times, and one that never refreshed would report the same
                    // (correct) rotation at both
                    return !sameRotation(before, now) && !sameRotation(now, new Quaternionf());
                })
                .step("scrub back to where the pose goes", ctx -> {
                    ClipEditorView view = view(ctx);
                    view.state().setPlayhead(RECORD_TIME);
                    view.preview().driver().setTime(RECORD_TIME);
                })
                .settleMs(400)
                .step("drag the bone, exactly as the gizmo does", ctx -> {
                    ClipEditorView view = view(ctx);
                    String joint = ctx.get(JOINT);
                    // the BASE rotation key count, so "the imported animation was not touched"
                    // is something this test can actually check afterwards
                    ClipDocument.Channel before = view.state().document.channel(joint, TrackPath.ROTATION);
                    ctx.put(KEYS_BEFORE, before == null ? 0 : before.keyCount());
                    ClipDocument.Channel moved = view.state().document.channel(joint, TrackPath.TRANSLATION);
                    ctx.put(TRANSLATION_KEYS_BEFORE, moved == null ? 0 : moved.keyCount());
                    ctx.put(VERSION_BEFORE_DRAG, view.documentVersion());
                    var target = view.preview().gizmoTarget();
                    ctx.require("the gizmo has a target", target != null);
                    ctx.put(HISTORY_BEFORE_POSE, EsUiTest.editor(ctx).historyView.getUndoStack().size());
                    ctx.put(ROTATION_BEFORE_POSE, new Quaternionf(target.localRotation()));
                    // turned FROM where the bone already is, which is what dragging a rotate gizmo
                    // does. Replacing the local rotation outright would also be recorded correctly,
                    // but it throws away the rig's own resting orientation and lands the character
                    // in a heap — a pose that proves the same thing while looking like a bug.
                    Quaternionf posed = new Quaternionf(target.localRotation())
                            .rotateY((float) Math.toRadians(RECORD_DEGREES));
                    ctx.put(POSED, new Quaternionf(posed));
                    // ⚠️ Exactly what the gizmo does, and nothing else: the mouse goes down on the
                    // viewport, one ITransform setter fires while it is down, the mouse comes up.
                    // No callback, no direct call into the recorder, nothing armed first. Down in
                    // the corner, where the view axes sit and no gizmo handle can be under it.
                    var scene = view.preview().sceneEditor().scene;
                    float x = scene.getPositionX() + 6f;
                    float y = scene.getPositionY() + scene.getSizeHeight() - 6f;
                    ctx.input().mouseDown(x, y, 0);
                    target.localRotation(posed);
                    ctx.input().mouseUp(x, y, 0);
                })
                .settleMs(400)
                // ⭐ The drag alone moves the bone. This is complaint 2: before, a drag outside
                // record mode did nothing at all and said nothing.
                .check("the bone moved immediately, with nothing keyed yet", ctx -> {
                    Quaternionf now = posedRotation(ctx);
                    Quaternionf posed = ctx.get(POSED);
                    var channel = view(ctx).state().document
                            .additiveChannel(ctx.get(JOINT), ClipDocument.AdditivePath.ROTATION);
                    ctx.log("bone is now " + now + ", wanted " + posed
                            + "; keys = " + (channel == null ? "no channel" : channel.keyCount()));
                    return sameRotation(now, posed) && channel == null;
                })
                .check("and the viewport says one bone is waiting to be keyed", ctx -> {
                    int count = 0;
                    for (var pose : view(ctx).state().document.posedBones().values()) {
                        if (!pose.isIdentity()) {
                            count++;
                        }
                    }
                    // ⚠️ The label too, not just the model. It is the only thing on screen that
                    // says "you have moves that are not keyed yet", and a label that quietly fails
                    // to render looks exactly like having moved nothing.
                    var badge = EsUiTest.descendantsWithIdPrefix(view(ctx).preview(), "es_clip_posed_count");
                    boolean shown = !badge.isEmpty() && badge.get(0).isDisplayed()
                            && badge.get(0).getSizeWidth() > 0f;
                    ctx.log("posed bones = " + count + ", badge shown = " + shown);
                    return count == 1 && shown;
                })
                // ⚠️ An un-keyed pose is NOT an edit to the clip. It cannot be saved, so marking the
                // tab unsaved for it would be a promise Save cannot keep.
                //
                // ⚠️ Compared ACROSS THE DRAG, not against the last save. The document is already
                // dirty here from the notify edits above, so `!isDirty()` would have been asking a
                // different question and failing for a reason that has nothing to do with posing.
                .check("but moving a bone did not dirty the document", ctx -> {
                    int before = ctx.get(VERSION_BEFORE_DRAG);
                    int now = view(ctx).documentVersion();
                    ctx.log("document version across the drag: " + before + " -> " + now);
                    return now == before;
                })
                // ⭐ And yet it CAN be undone: the drag is one history step, bracketed by the
                // viewport's mouse down and up — not a step per gizmo write, and not nothing, which
                // is what it was ("only Reset could take it back").
                .check("the drag is one step in the history", ctx -> {
                    int before = ctx.get(HISTORY_BEFORE_POSE);
                    int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
                    ctx.log("undo stack across the drag: " + before + " -> " + now);
                    return now == before + 1;
                })
                .step("undo the drag", ctx -> EsUiTest.editor(ctx).historyView.undo()).settleMs(300)
                .check("undo put the bone back where the rig had it", ctx -> {
                    Quaternionf now = posedRotation(ctx);
                    Quaternionf reference = ctx.get(ROTATION_BEFORE_POSE);
                    ctx.log("after undo " + now + ", reference " + reference);
                    return sameRotation(now, reference);
                })
                .step("redo it", ctx -> EsUiTest.editor(ctx).historyView.redo()).settleMs(300)
                .check("redo posed it again", ctx -> {
                    Quaternionf now = posedRotation(ctx);
                    Quaternionf posed = ctx.get(POSED);
                    ctx.log("after redo " + now + ", posed " + posed);
                    return sameRotation(now, posed);
                })
                .screenshot("95_clip_bone_posed")
                .step("press Key", ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_clip_key"))
                .settleMs(400)
                .check("Key turned it into a correction and cleared the pose", ctx -> {
                    var channel = view(ctx).state().document
                            .additiveChannel(ctx.get(JOINT), ClipDocument.AdditivePath.ROTATION);
                    boolean stillPosed = view(ctx).state().document.hasPosedBones();
                    ctx.log("rotation keys = " + (channel == null ? "no channel" : channel.keyCount())
                            + ", still posed = " + stillPosed);
                    return channel != null && channel.keyCount() > 0 && !stillPosed;
                })
                .check("and THAT changed the document — a key is an edit", ctx -> {
                    int before = ctx.get(VERSION_BEFORE_DRAG);
                    int now = view(ctx).documentVersion();
                    ctx.log("document version after Key: " + before + " -> " + now);
                    return now != before && view(ctx).isDirty();
                })
                .check("the bone did not move when the pose became a key", ctx -> {
                    // ⚠️ The composition the bake uses and the one Key writes have to be the same
                    // one, or the character twitches at the instant of keying. This is what catches
                    // them drifting apart.
                    Quaternionf now = posedRotation(ctx);
                    Quaternionf posed = ctx.get(POSED);
                    ctx.log("after Key the bone is " + now + ", was " + posed);
                    return sameRotation(now, posed);
                })
                .check("a correction row appeared for it, without anyone asking", ctx -> {
                    var rows = view(ctx).timeline().visibleRows().stream()
                            .map(ClipTrack::key).toList();
                    ctx.log("rows = " + rows);
                    return rows.contains("additive:" + ctx.<String>get(JOINT));
                })
                .check("an additive rotation correction now sits at the playhead", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    ClipDocument.AdditiveChannel channel = document
                            .additiveChannel(ctx.get(JOINT), ClipDocument.AdditivePath.ROTATION);
                    if (channel == null) {
                        ctx.log("no additive rotation channel for " + ctx.<String>get(JOINT));
                        return false;
                    }
                    ClipDocument.Key key = document.keyAt(channel, RECORD_TIME);
                    ctx.log("correction has " + channel.keyCount() + " key(s), one at "
                            + RECORD_TIME + "s = " + (key != null)
                            + (key == null ? "" : ", euler " + java.util.Arrays.toString(key.value())));
                    return key != null;
                })
                .check("and the BAKED clip really carries the posed rotation there", ctx -> {
                    // The correction is euler degrees against the base pose, so reading the key back
                    // proves only that something was written. What the author actually gets is the
                    // baked track — which is what the preview plays and what the game would.
                    Quaternionf baked = bakedRotation(view(ctx).state().document,
                            ctx.get(JOINT), RECORD_TIME);
                    Quaternionf posed = ctx.get(POSED);
                    ctx.log("baked " + baked + " vs posed " + posed);
                    return baked != null && sameRotation(baked, posed);
                })
                .check("the imported animation itself was not edited", ctx -> {
                    // ⚠️ The whole reason record mode targets the layer. A recorder that wrote into
                    // the base would look identical in the viewport and would have quietly rewritten
                    // mocap the author cannot get back.
                    ClipDocument.Channel base = view(ctx).state().document
                            .channel(ctx.get(JOINT), TrackPath.ROTATION);
                    int before = ctx.get(KEYS_BEFORE);
                    int now = base == null ? 0 : base.keyCount();
                    ctx.log("base rotation keys " + before + " -> " + now);
                    return now == before;
                })
                .check("and the translation correction is EXACTLY the identity — the bone was only turned",
                        ctx -> {
                            // Unreal keys all three paths of a keyed bone (SetKeyImplementation
                            // writes one FTransform), so the channel exists; what matters is that it
                            // says "no offset".
                            //
                            // ⚠️ Exactly zero, not "within a thousandth". The values the gizmo hands
                            // back come out of a decomposed pose matrix, and recomposing them into a
                            // correction lands a few parts in 10⁵ from where they started — small
                            // enough to be invisible in the viewport and NOT small enough on the
                            // timeline, where the row auto-scales to its own content and drew that
                            // dust as a shape. A tolerance here is what let that through. The write
                            // now names the axis set it may change (ClipRecorder.pose), so the other
                            // two are untouched and this is exact.
                            ClipDocument.AdditiveChannel translation = view(ctx).state().document
                                    .additiveChannel(ctx.get(JOINT), ClipDocument.AdditivePath.TRANSLATION);
                            ctx.require("the translation channel was keyed too", translation != null
                                    && translation.keyCount() > 0);
                            float[] value = translation.key(0).value();
                            ClipDocument.AdditiveChannel scale = view(ctx).state().document
                                    .additiveChannel(ctx.get(JOINT), ClipDocument.AdditivePath.SCALE);
                            ctx.require("the scale channel was keyed too",
                                    scale != null && scale.keyCount() > 0);
                            float[] resize = scale.key(0).value();
                            ctx.log("translation correction = " + java.util.Arrays.toString(value)
                                    + ", scale correction = " + java.util.Arrays.toString(resize));
                            return value[0] == 0f && value[1] == 0f && value[2] == 0f
                                    && resize[0] == 1f && resize[1] == 1f && resize[2] == 1f;
                        })
                // ⚠️ And therefore the row DRAWS as a flat line. A correction of exactly zero is only
                // half the story: the collapsed lane used to fit its own vertical range to whatever
                // it held, so a channel of dust was magnified two thousand times into a
                // fourteen-pixel mountain range while the graph one click away showed the same
                // channel dead flat. The range is now the row's own, floored at ±1.
                // ⚠️ <b>This joint's group row, by name.</b> The id is
                // {@code es_clip_expand_ + key.replace(':','_')}, a group row is keyed
                // {@code additive:<joint>} and an axis row under it {@code additive:<joint>:<path>},
                // so the bare prefix also matches every axis row already open and every other joint
                // that has a correction. Taking the first of those takes whichever the tree happens
                // to hold first.
                .step("open the correction's three axis rows", ctx -> {
                    // it is a toggle, so pressing it when the rows are open is what closes them
                    if (additiveAxisRow(ctx, ClipDocument.AdditivePath.TRANSLATION) != null) {
                        return;
                    }
                    EsUiTest.pressIn(ctx, view(ctx), "es_clip_expand_additive_"
                            + ctx.<String>get(JOINT).replace(':', '_').replace(' ', '_'));
                })
                // ⚠️ Waited for rather than settled for: expanding a lane rebuilds the timeline's
                // rows, and how long that takes belongs to the machine rather than to this scenario.
                .timeoutMs(10_000)
                .waitUntil("the three axis rows appeared", ctx ->
                        additiveAxisRow(ctx, ClipDocument.AdditivePath.TRANSLATION) != null)
                .check("the translation row draws against the same range its own graph does", ctx -> {
                    var row = additiveAxisRow(ctx, ClipDocument.AdditivePath.TRANSLATION);
                    ctx.require("the translation correction row is on the timeline", row != null);
                    var state = view(ctx).timeline().stateForTest(row);
                    float[] lane = com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveRowEditor
                            .laneRange(state);
                    float[] graph = com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveRowEditor
                            .valueRange(state);
                    ctx.log("translation lane range = [" + lane[0] + ", " + lane[1]
                            + "], graph range = [" + graph[0] + ", " + graph[1] + "]");
                    // the ±1 floor as well as the agreement: a lane fitted to a channel of zeroes
                    // would be about two thousandths wide, and would agree with nothing
                    return lane[0] == graph[0] && lane[1] == graph[1]
                            && lane[0] <= -1f && lane[1] >= 1f;
                })
                .screenshot("95b_clip_correction_rows");

        // ---- 3a-bis. the Details rows: a euler that survives being typed, and an undo that takes it
        // back. ⚠️ Both were reported and both were real.
        s.step("focus the bone again and note the history depth", ctx -> {
            ClipEditorView view = view(ctx);
            view.state().setFocusedJoint(ctx.get(JOINT));
            view.details().inspectDefault();
            ctx.put(POSE_VERSION, EsUiTest.editor(ctx).historyView.getUndoStack().size());
        }).settleMs(400)
                .step("type an awkward yaw into the rotation row", ctx -> {
                    var subject = view(ctx).details().boneSubject();
                    ctx.require("the Details pane is showing the bone", subject != null);
                    org.joml.Vector3f shown = new org.joml.Vector3f();
                    subject.rowEuler(shown);
                    ctx.put(ROWS_HERE, new Quaternionf());   // reused slot; only the euler matters
                    // exactly what the configurator's consumer does: the other two components as
                    // displayed, the edited one replaced
                    subject.setRowRotation(new org.joml.Vector3f(shown.x, AWKWARD_YAW, shown.z));
                    // ⚠️ And the pane's tick, BEFORE a frame has re-evaluated the rig — the order a
                    // slow frame produces. Left to chance this passed alone and failed four-wide:
                    // the refresh read the old rotation back over the typed one, and the next one
                    // canonicalised the new rotation into the very jump the row is meant to stop.
                    subject.refreshFromRig();
                    org.joml.Vector3f after = new org.joml.Vector3f();
                    subject.rowEuler(after);
                    ctx.log("row right after a refresh against the not-yet-updated rig = " + after);
                })
                .settleMs(600)
                // ⭐ The row still says what was typed. A Quaternionf field would have been drawn by
                // QuaternionAccessor, which displays getEulerAnglesXYZ and writes rotateXYZ — and
                // that round trip is only the identity inside Y ∈ [-90, 90]. At 100 it came back as
                // an equivalent triple and the row jumped to it, which is "值会被飞".
                .check("the rotation row still reads the number that was typed", ctx -> {
                    var subject = view(ctx).details().boneSubject();
                    ctx.require("the Details pane is still showing the bone", subject != null);
                    org.joml.Vector3f shown = new org.joml.Vector3f();
                    subject.rowEuler(shown);
                    ctx.log("rotation row = " + shown + ", typed yaw " + AWKWARD_YAW);
                    return Math.abs(shown.y - AWKWARD_YAW) < 0.01f;
                })
                .check("and the bone actually turned to it", ctx -> {
                    var subject = view(ctx).details().boneSubject();
                    ctx.require("the Details pane is still showing the bone", subject != null);
                    // through the RIG, not the field: the field agreeing with itself proves nothing
                    Quaternionf posed = posedRotation(ctx);
                    org.joml.Vector3f shown = new org.joml.Vector3f();
                    subject.rowEuler(shown);
                    ctx.log("rig says " + posed + ", row says " + shown);
                    return sameRotation(posed, new Quaternionf().rotateXYZ(
                            (float) Math.toRadians(shown.x), (float) Math.toRadians(shown.y),
                            (float) Math.toRadians(shown.z)));
                })
                // ⭐ And it is one undo step. A pose is not in the document snapshot, so the editor's
                // snapshot-based history cannot see one — `edit()` would compare two identical
                // snapshots and push nothing, which is what "改 transform 根本没法 ctrl+z" was.
                .check("typing into a row pushed exactly one history entry", ctx -> {
                    int before = ctx.get(POSE_VERSION);
                    int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
                    ctx.log("history " + before + " -> " + now);
                    return now == before + 1;
                })
                .step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(600)
                .check("undo put the bone back", ctx -> {
                    var subject = view(ctx).details().boneSubject();
                    ctx.require("the Details pane is still showing the bone", subject != null);
                    org.joml.Vector3f shown = new org.joml.Vector3f();
                    subject.rowEuler(shown);
                    ctx.log("rotation row after undo = " + shown);
                    return Math.abs(shown.y - AWKWARD_YAW) > 1f;
                })
                .step("and clear whatever is left posed",
                        ctx -> view(ctx).recorder().resetPosed())
                .settleMs(300);

        // ---- 3a-ter. the skeleton tree's grey. ⚠️ Unreal's rule, which is about the MESH:
        // `IsBoneWeighted` — does any vertex give this bone a non-zero weight
        // (SkeletonTreeBoneItem.cpp:290-337). "This clip does not animate it" is a different
        // question and gets a different shade; see ClipSkeletonTreePanel.rowColour.
        s.check("the tree can tell a bone the mesh is skinned to from one it is not", ctx -> {
            var skeleton = view(ctx).preview().skeleton();
            ctx.require("the preview has a rig", skeleton != null);
            var tree = view(ctx).skeletonTree();
            int weighted = 0;
            int unweighted = 0;
            String exampleUnweighted = null;
            for (int i = 0; i < skeleton.jointCount(); i++) {
                if (tree.isWeightedForTest(skeleton.joint(i).name())) {
                    weighted++;
                } else {
                    unweighted++;
                    exampleUnweighted = skeleton.joint(i).name();
                }
            }
            ctx.log("of " + skeleton.jointCount() + " joints, " + weighted + " are skinned to and "
                    + unweighted + " are not (e.g. " + exampleUnweighted + ")");
            // both halves: an empty set would grey the whole tree, and a full one would grey none —
            // either way the row colour would carry no information at all
            return weighted > 0 && unweighted > 0;
        });

        // The one that separates a recorder from a transform write that gets overwritten: leave,
        // come back, and the pose has to be there because it is in the clip now.
        s.step("scrub away from the recorded frame", ctx -> {
            ClipEditorView view = view(ctx);
            float away = ctx.get(AWAY_TIME);
            view.state().setPlayhead(away);
            view.preview().driver().setTime(away);
        }).settleMs(400)
                .check("the bone is somewhere else now", ctx -> {
                    Quaternionf now = posedRotation(ctx);
                    Quaternionf posed = ctx.get(POSED);
                    boolean elsewhere = !sameRotation(now, posed);
                    ctx.log("at t=" + ctx.<Float>get(AWAY_TIME) + " the bone is "
                            + (elsewhere ? "elsewhere" : "STILL POSED")
                            + " — if it is still posed the next check proves nothing");
                    return elsewhere;
                })
                .step("scrub back to it", ctx -> {
                    ClipEditorView view = view(ctx);
                    view.state().setPlayhead(RECORD_TIME);
                    view.preview().driver().setTime(RECORD_TIME);
                }).settleMs(400)
                .check("the recorded pose is still there — it is a keyframe, not a transform write", ctx -> {
                    Quaternionf now = posedRotation(ctx);
                    Quaternionf posed = ctx.get(POSED);
                    ctx.log("bone rotation back at " + RECORD_TIME + "s = " + now
                            + ", recorded " + posed);
                    return sameRotation(now, posed);
                })
                .screenshot("96_clip_recorded_pose");

        // ---- 3b. curves. ⚠️ The point of this block is WHERE a key comes from.
        //
        // Adding a curve adds a curve — an empty one. A key is made by double-clicking in the
        // curve's own graph, at the time and the value the cursor is on, which is Photon's
        // `onCurveDoubleClick` and Unreal's behaviour too. The previous version had "add key" on
        // the row's menu, which had to guess which of a row's curves was meant and could only ever
        // key them all at whatever value they already had — the complaint was exactly this.
        s.step("press Add Curve", ctx -> {
            view(ctx).state().setPlayhead(CURVE_TIME);
            EsUiTest.pressIn(ctx, view(ctx), "es_clip_add_curves");
        }).settleMs(400)
                .check("an EMPTY curve was added", ctx -> {
                    var curves = view(ctx).state().document.curves();
                    ctx.log("curves = " + curves.size()
                            + (curves.isEmpty() ? "" : " named '" + curves.get(0).name()
                            + "' with " + curves.get(0).keyCount() + " key(s)"));
                    return curves.size() == 1 && curves.get(0).keyCount() == 0;
                })
                .step("expand it into its graph", ctx ->
                        EsUiTest.pressIn(ctx, view(ctx), "es_clip_expand_curve_"))
                .settleMs(400)
                .check("expanding added a second row PAIR, not a taller row", ctx -> {
                    // both halves, because that is the structure: one extra child in the header
                    // column and one in the lane column, shown together, so the two independent
                    // scrollers stay level by construction
                    var left = EsUiTest.descendantsWithIdPrefix(
                            view(ctx).timeline(), "es_clip_expand_left_curve_");
                    var right = EsUiTest.descendantsWithIdPrefix(
                            view(ctx).timeline(), "es_clip_expand_right_curve_");
                    var lanes = EsUiTest.descendantsWithIdPrefix(
                            view(ctx).timeline(), "es_clip_lane_curve_");
                    ctx.require("the curve lane is on screen", !lanes.isEmpty());
                    ctx.log("expanded left = " + left.size() + ", right = " + right.size()
                            + ", the collapsed lane is still " + lanes.get(0).getSizeHeight() + "px");
                    return left.size() == 1 && left.get(0).isDisplayed()
                            && right.size() == 1 && right.get(0).isDisplayed();
                })
                .waitUntil("the graph is laid out", ctx -> {
                    var box = EsUiTest.descendantsWithIdPrefix(
                            view(ctx).timeline(), "es_clip_curve_box_curve_");
                    return !box.isEmpty() && box.get(0).getSizeHeight() > 8f;
                })
                .step("double-click in the graph, at the playhead, a quarter down", ctx -> {
                    float[] at = graphPoint(ctx);
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                }).settleMs(400)
                .check("a key appeared at the time AND the value the cursor was on", ctx -> {
                    ClipDocument.Curve curve = view(ctx).state().document.curves().get(0);
                    ctx.log("curve keys = " + curve.keyCount()
                            + (curve.keyCount() == 0 ? "" : " first at " + curve.key(0).time()
                            + "s = " + curve.key(0).value()[0] + ", expected " + CURVE_VALUE));
                    // ⚠️ A QUARTER down, not halfway. The graph's default range is symmetric about
                    // zero, so a click in the middle produces 0 — and so does an implementation that
                    // ignores the cursor's y entirely. This is the 0/1-fixture trap this project has
                    // already been caught by once; a quarter down means 0.5, which only a version
                    // that reads y can produce.
                    return curve.keyCount() == 1
                            && Math.abs(curve.key(0).time() - CURVE_TIME) < 0.05f
                            && Math.abs(curve.key(0).value()[0] - CURVE_VALUE) < 0.08f;
                })
                .check("and THAT one is a real element — a keyframe in a graph is, a marker is not", ctx -> {
                    // scoped to this curve's own ids: nine additive curves are on the timeline too
                    var keys = EsUiTest.descendantsWithIdPrefix(
                            view(ctx).timeline(), "es_clip_key_curve_Curve_");
                    ctx.log("curve keyframe elements = " + keys.size());
                    return keys.size() == 1;
                })
                .step("give it a second key so the curve has a shape", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    ClipDocument.Curve curve = document.curves().get(0);
                    view(ctx).edit("es.clip.edit.add_key",
                            () -> document.insertKey(curve, CURVE_TIME + 1f, new float[]{1f}));
                }).settleMs(400)
                .check("the curve now reads different values at its two keys", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    ClipDocument.Curve curve = document.curves().get(0);
                    float a = document.sampleCurve(curve, CURVE_TIME);
                    float b = document.sampleCurve(curve, CURVE_TIME + 1f);
                    ctx.log("curve " + a + " -> " + b + ", expected " + CURVE_VALUE + " -> 1.0");
                    return Math.abs(a - CURVE_VALUE) < 0.08f && Math.abs(b - 1f) < 1e-3f;
                })
                .check("and the second key grew an element of its own, with no rebuild asked for",
                        ctx -> {
                            var keys = EsUiTest.descendantsWithIdPrefix(
                                    view(ctx).timeline(), "es_clip_key_curve_Curve_");
                            ctx.log("curve keyframe elements = " + keys.size());
                            return keys.size() == 2;
                        })
                .screenshot("97_clip_curve_expanded");

        // ---- 3d. ⚠️ Picking a bone has to reach the Details pane. The pane shows whatever was last
        // pushed into it, and a keyframe stays pushed until something replaces it — so after
        // selecting a key there was no way back to the bone's rows short of clearing the timeline's
        // selection first, which is not a thing anyone would think to do.
        s.step("select a keyframe so Details is showing its rows",
                ctx -> EsUiTest.pressIn(ctx, view(ctx).timeline(), "es_clip_key_curve_Curve_"))
                .settleMs(400)
                .check("Details is showing the key and not the bone", ctx -> {
                    var pushed = view(ctx).details().pushedConfigurable();
                    var bone = view(ctx).details().boneSubject();
                    ctx.log("pushed = " + (pushed == null ? "nothing" : "a key's rows")
                            + ", bone subject = " + (bone == null ? "none" : bone.jointName()));
                    return pushed != null && bone == null;
                })
                .step("bring the Skeleton Tree tab up", ctx -> {
                    var parent = view(ctx).skeletonTree().getParent();
                    ctx.require("the skeleton tree is docked in a view",
                            parent instanceof com.lowdragmc.lowdraglib2.editor.ui.View);
                    var pane = (com.lowdragmc.lowdraglib2.editor.ui.View) parent;
                    ctx.require("that view is in a container", pane.getViewContainer() != null);
                    pane.getViewContainer().selectView(pane);
                    // the tree only expands its root, so the row that is certainly on screen is the
                    // root joint's — and it is also the one this focuses, to be clicked next
                    ctx.put(TREE_JOINT, rootJoint(ctx));
                })
                .settleMs(500)
                .step("hover the root bone's row", ctx -> {
                    float[] at = jointRowPoint(ctx);
                    ctx.input().moveTo(at[0], at[1]);
                })
                .settleMs(200)
                .step("click it", ctx -> {
                    float[] at = jointRowPoint(ctx);
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                })
                .settleMs(500)
                .check("Details went back to the bone", ctx -> {
                    var pushed = view(ctx).details().pushedConfigurable();
                    var bone = view(ctx).details().boneSubject();
                    String wanted = ctx.get(TREE_JOINT);
                    ctx.log("pushed = " + (pushed == null ? "nothing" : "still a key's rows")
                            + ", bone subject = " + (bone == null ? "none" : bone.jointName())
                            + ", wanted " + wanted);
                    return pushed == null && bone != null && bone.jointName().equals(wanted);
                })
                // ⚠️ And again on the SAME bone. TreeList reports a selection that CHANGED, so a
                // second click on the row that is already selected reports nothing — which is the
                // case that has to work too, and the one a "clear it in onSelectedChanged" fix would
                // have missed.
                .step("select the keyframe again",
                        ctx -> EsUiTest.pressIn(ctx, view(ctx).timeline(), "es_clip_key_curve_Curve_"))
                .settleMs(400)
                // ⚠️ Checked before the second click, or the check after it proves nothing: if the
                // keyframe were not selected, "Details is showing the bone" would already be true
                // and the click would have nothing to undo. A mutation caught exactly that.
                .check("Details is showing the key again", ctx -> {
                    var pushed = view(ctx).details().pushedConfigurable();
                    ctx.log("pushed = " + (pushed == null ? "nothing" : "a key's rows"));
                    return pushed != null;
                })
                .step("and click the same bone row a second time", ctx -> {
                    float[] at = jointRowPoint(ctx);
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                })
                .settleMs(500)
                .check("clicking an already-selected bone still brings its rows back", ctx -> {
                    var pushed = view(ctx).details().pushedConfigurable();
                    var bone = view(ctx).details().boneSubject();
                    ctx.log("pushed = " + (pushed == null ? "nothing" : "still a key's rows")
                            + ", bone subject = " + (bone == null ? "none" : bone.jointName())
                            + ", focused joint = " + view(ctx).state().focusedJoint()
                            + ", tree selection = " + view(ctx).skeletonTree().selectionForTest());
                    return pushed == null && bone != null;
                })
                .screenshot("97b_clip_bone_details");

        // ---- 3c. ⚠️ the vertical scrollbar. With Notifies alone the timeline never overflowed, so
        // "the rows below the fold are reachable" was untestable — and untested. Enough curves to
        // pass the viewport is the cheapest way to make the timeline taller than its own pane.
        s.step("add curves until the rows overflow the pane", ctx -> {
            ClipDocument document = view(ctx).state().document;
            view(ctx).edit("es.clip.edit.add_curve", () -> {
                for (int i = 0; i < 24; i++) {
                    document.addCurve("Filler " + i, com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);
                    document.insertKey(document.curves().get(document.curves().size() - 1),
                            CURVE_TIME, new float[]{0f});
                }
            });
        }).settleMs(600)
                .check("the content is now taller than the viewport", ctx -> {
                    var timeline = view(ctx).timeline();
                    ctx.log("content " + timeline.contentHeight() + " vs viewport " + timeline.viewportHeight());
                    return timeline.contentHeight() > timeline.viewportHeight() + 1f;
                })
                .step("scroll the lane column to the bottom", ctx ->
                        view(ctx).timeline().verticalScroller().setNormalizedValue(1f))
                .settleMs(300)
                .check("the last row is reachable, and the header column came with it", ctx -> {
                    var timeline = view(ctx).timeline();
                    var rows = timeline.visibleRows();
                    var last = rows.get(rows.size() - 1);
                    UIElement lane = timeline.laneOf(last);
                    ctx.require("the last row has a lane", lane != null);
                    // on screen means: inside the lane column's own rectangle, not merely laid out
                    float laneBottom = lane.getPositionY() + lane.getSizeHeight();
                    float viewBottom = timeline.getPositionY() + timeline.getSizeHeight();
                    ctx.log("last row '" + last.key() + "' bottom = " + laneBottom
                            + ", timeline bottom = " + viewBottom
                            + ", vertical scroll = " + timeline.verticalScroller().getNormalizedValue());
                    return laneBottom <= viewBottom + 1f && lane.getPositionY() >= timeline.getPositionY() - 1f;
                })
                .screenshot("98_clip_scrolled_to_bottom")
                .step("remove the filler curves again", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    view(ctx).edit("es.clip.edit.remove_curve", () -> {
                        for (var curve : java.util.List.copyOf(document.curves())) {
                            if (curve.name().startsWith("Filler ")) {
                                document.removeCurve(curve);
                            }
                        }
                    });
                    view(ctx).timeline().verticalScroller().setNormalizedValue(0f);
                }).settleMs(400);

        // ---- 4. Delete, from the keyboard, on the notify
        // ⚠️ The rows are rebuilt from a signature polled every tick, which is what lets record mode
        // write a correction straight into the document and still get a row. A signature that is not
        // stable would rebuild every tick — every element in the timeline thrown away and remade
        // sixty times a second, which costs nothing visible and is wrong in every other way.
        // ⚠️ Wait for quiescence FIRST. A settle is a number of milliseconds, not a number of ticks,
        // and under the full suite's load 400ms can be two ticks — so an edit's own queued rebuild
        // can still be pending when the count is noted, and land during the window being measured.
        // That made the first version of this check fail about one full-suite run in two, for a
        // reason that had nothing to do with what it is about. Two consecutive equal reads means the
        // queue has drained.
        s.waitUntil("the timeline has finished rebuilding", ctx -> {
            int now = view(ctx).timeline().rebuildCount();
            Integer last = ctx.get(REBUILDS_BEFORE);
            ctx.put(REBUILDS_BEFORE, now);
            return last != null && last == now;
        })
                // ⚠️ The settle goes on the step BEFORE the check, not between them. It idles AFTER
                // the step it is attached to (`Step.settleMs`, `UITestRunner.completeStep`), and a
                // builder consumes it on the NEXT step added — so written the other way round the
                // 700 ms landed after the assertion and this asked "did it rebuild" a single frame
                // after noting the count. The log below says ~14 idle ticks; it was one.
                .settleMs(700)
                .step("note the rebuild count, then stand still", ctx -> {
                    ctx.put(REBUILDS_BEFORE, view(ctx).timeline().rebuildCount());
                    ctx.put(SIGNATURE_BEFORE, view(ctx).timeline().rowSignatureForTest());
                })
                .check("an idle timeline does not rebuild itself", ctx -> {
                    int before = ctx.get(REBUILDS_BEFORE);
                    int now = view(ctx).timeline().rebuildCount();
                    ctx.log("rebuilds over ~14 idle ticks: " + before + " -> " + now);
                    if (now != before) {
                        ctx.log("signature was: " + ctx.<String>get(SIGNATURE_BEFORE));
                        ctx.log("signature now: " + view(ctx).timeline().rowSignatureForTest());
                    }
                    return now == before;
                });

        // The lane still has to be laid out before anything can be aimed at inside it — a structural
        // edit rebuilds the rows, and on the rebuild tick Taffy has not run, so the lane reports size
        // 0 at the container's origin. A person waits for the frame to draw and clicks what they see;
        // a test that reads geometry on the tick a rebuild happened aims at a position nothing was
        // ever at, and fails about one run in three.
        s.waitUntil("the notify lane is laid out", ctx -> {
            var lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_lane_notify");
            return !lanes.isEmpty() && lanes.get(0).isDisplayed() && lanes.get(0).getSizeWidth() > 0f;
        });

        // ⚠️ The marquee, mid-drag. An element's overlay texture is painted OUTSIDE its own
        // overflow scissor, so a rectangle dragged past the bottom of the notify lane escaped the
        // lane and was then painted over by every row underneath it — a selection box with rows
        // drawn on top of it. It is the host that draws it now, in the one overlay that comes after
        // all of them, beside the playhead.
        s.step("start a marquee on empty notify-lane space", ctx -> {
            UIElement lane = notifyLane(ctx);
            float x = view(ctx).timeline().timeToScreenX(0.15f);
            float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
            ctx.put(MARQUEE_FROM, new float[]{x, y});
            // it has to be empty space, or this is a notify drag and not a marquee
            ctx.require("no notify is drawn there", view(ctx).state().document.notifies().stream()
                    .noneMatch(n -> Math.abs(view(ctx).timeline().timeToScreenX(n.time()) - x) < 8f));
            ctx.input().moveTo(x, y);
            ctx.input().mouseDown(x, y, 0);
            ctx.input().dragTo(x + 3, y + 2, 0);
        }).step("drag it well past the bottom of that lane", ctx -> {
            float[] from = ctx.get(MARQUEE_FROM);
            ctx.input().dragTo(from[0] + 110f, from[1] + 70f, 0);
        }).settleMs(300)
                .check("the timeline owns the rectangle, and it reaches past the lane it started in",
                        ctx -> {
                            // ⚠️ Reported, not thrown. A require here turns one red into an abort,
                            // and every check after it stops running — so a change that breaks this
                            // one shows up as "and eleven others did not get to run".
                            float[] box = view(ctx).timeline().marqueeForTest();
                            UIElement lane = notifyLane(ctx);
                            float laneBottom = lane.getPositionY() + lane.getSizeHeight();
                            ctx.log("marquee = " + java.util.Arrays.toString(box)
                                    + ", notify lane bottom = " + laneBottom);
                            return box != null && Math.max(box[1], box[3]) > laneBottom + 4f;
                        })
                .screenshot("98b_clip_marquee_over_rows")
                .step("release it", ctx -> {
                    float[] from = ctx.get(MARQUEE_FROM);
                    ctx.input().mouseUp(from[0] + 110f, from[1] + 70f, 0);
                }).settleMs(300)
                .check("and it is gone once the button comes up", ctx -> {
                    float[] box = view(ctx).timeline().marqueeForTest();
                    ctx.log("marquee after release = " + java.util.Arrays.toString(box));
                    return box == null;
                });

        // ---- 4a. magnetic snapping. Photon's snapKeyTick offers the whole timeline as candidates —
        // every clip edge, EVERY KEYFRAME, every signal, zero and the playhead
        // (FXTimelineView:1310-1356). Ours offered the frame grid, the playhead, zero and the
        // duration: a key could snap to a number but never to another key.
        //
        // ⚠️ Asserted on snapKeyTime rather than through a drag, and that is a deliberate choice
        // rather than a shortcut. What changed is the CANDIDATE LIST; the drag itself is covered by
        // "the notify moved along the lane" above. Driving it through a synthetic drag instead made
        // the check depend on converting a pixel to a time at whatever zoom the clip happened to fit
        // at — one pixel is a twenty-fifth of a second there — so it failed twice for reasons that
        // had nothing to do with snapping.
        s.step("put a keyframe exactly half a frame off the grid", ctx -> {
            ClipEditorView view = view(ctx);
            // half a frame is the furthest from the grid a time can be, so "it snapped to the key"
            // and "it rounded to a frame" are as far apart as they can be made
            float frame = 1f / view.state().frameRate();
            float offGrid = view.state().snap(CURVE_TIME + 0.5f) + frame / 2f;
            ClipDocument.Curve curve = view.state().document.curves().get(0);
            view.edit("es.clip.edit.add_key",
                    () -> view.state().document.insertKey(curve, offGrid, new float[]{0.25f}));
            ctx.put(SNAP_TARGET, offGrid);
        }).settleMs(400)
                .check("a time nearer that key than any frame snaps ONTO the key", ctx -> {
                    ClipEditorView view = view(ctx);
                    float target = ctx.get(SNAP_TARGET);
                    float frame = 1f / view.state().frameRate();
                    float from = target - frame / 8f;   // a quarter of the way to either neighbour
                    float snapped = view.timeline().snapKeyTime(from, false, null);
                    ctx.log("from " + from + "s -> " + snapped + "s; key at " + target
                            + "s, nearest frame " + view.state().snap(from));
                    return Math.abs(snapped - target) < 1e-4f;
                })
                .check("a notify is a candidate too", ctx -> {
                    ClipEditorView view = view(ctx);
                    var notifies = view.state().document.notifies();
                    ctx.require("there is a notify to snap to", !notifies.isEmpty());
                    float target = notifies.get(0).time();
                    float frame = 1f / view.state().frameRate();
                    // the notify itself sits on a frame, so nudge the SOURCE off the grid and check
                    // it comes back to the notify rather than to the frame it is standing on
                    float snapped = view.timeline().snapKeyTime(target + frame / 8f, false, null);
                    ctx.log("notify at " + target + "s, snapped to " + snapped + "s");
                    return Math.abs(snapped - target) < 1e-4f;
                })
                .check("and the thing being dragged is not a candidate for itself", ctx -> {
                    ClipEditorView view = view(ctx);
                    float target = ctx.get(SNAP_TARGET);
                    float frame = 1f / view.state().frameRate();
                    ClipDocument.Curve curve = view.state().document.curves().get(0);
                    ClipDocument.Key self = view.state().document.keyAt(curve, target);
                    ctx.require("the key is still there", self != null);
                    float from = target - frame / 8f;
                    float snapped = view.timeline().snapKeyTime(from, false, java.util.Set.of(self));
                    ctx.log("excluding itself, " + from + "s -> " + snapped
                            + "s (it must NOT come back to " + target + "s)");
                    // without the exclusion a dragged item snaps to where it already is and will not
                    // move at all — Photon passes the same exclusion for the sub-clip it is resizing
                    return Math.abs(snapped - target) > 1e-4f;
                })
                .check("Ctrl turns all of it off", ctx -> {
                    ClipEditorView view = view(ctx);
                    float target = ctx.get(SNAP_TARGET);
                    float from = target - 1f / view.state().frameRate() / 8f;
                    float snapped = view.timeline().snapKeyTime(from, true, null);
                    ctx.log("with ctrl, " + from + "s -> " + snapped + "s");
                    return Math.abs(snapped - from) < 1e-6f;
                })
                // ⚠️ Taken away again: the curve's key count is asserted against the FILE further
                // down, and a step that quietly leaves an extra key behind breaks a check that is
                // about something else entirely. This project has been caught by that before.
                .step("remove the key this block added", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    ClipDocument.Curve curve = document.curves().get(0);
                    ClipDocument.Key added = document.keyAt(curve, ctx.<Float>get(SNAP_TARGET));
                    ctx.require("the key this block added is still there", added != null);
                    view(ctx).edit("es.clip.edit.remove_key", () -> document.removeKey(curve, added));
                }).settleMs(300);

        s.step("click where the marker is drawn", ctx -> {
            float[] at = notifyPoint(ctx);
            ctx.input().mouseDown(at[0], at[1], 0);
            ctx.input().mouseUp(at[0], at[1], 0);
        }).settleMs(200)
                .check("the click landed on the notify's element and selected it", ctx -> {
                    int selected = selectedNotifies(ctx);
                    ctx.log("selected notifies = " + selected);
                    return selected == 1;
                })
                .step("press Delete", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_DELETE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_DELETE, 0);
                }).settleMs(300)
                .check("the notify is gone, and the lane's selection with it", ctx -> {
                    int left = view(ctx).state().document.notifies().size();
                    int selected = selectedNotifies(ctx);
                    ctx.log("notifies = " + left + ", still selected = " + selected);
                    return left == 0 && selected == 0;
                })
                .step("undo the delete", ctx -> EsUiTest.editor(ctx).historyView.undo()).settleMs(300)
                .check("undo brought it back where the drag left it", ctx -> {
                    var notifies = view(ctx).state().document.notifies();
                    float expected = ctx.get(MOVED_TO);
                    ctx.log("after undo: " + notifies.size() + " at "
                            + (notifies.isEmpty() ? "-" : notifies.get(0).time()) + ", expected " + expected);
                    return notifies.size() == 1
                            && Math.abs(notifies.get(0).time() - expected) < 1e-3f;
                })
                // ---- sync markers: the OTHER kind of point, which fires nothing
                //
                // ⚠️ Its own lane, its own selection, its own undo — and it shares every line of
                // that machinery with the notify lane above (PointLaneEditor). Adding it here rather
                // than in a scenario of its own is deliberate: this is where a marker leaking into
                // the notify list, or a notify into the marker list, would show up.
                // ⚠️ Scrolled to first. Twenty-four filler curves went in further up to make the
                // timeline overflow, and the Sync Markers group is the last root — its add button is
                // a long way below the fold, and pressing a button that is not on screen does
                // nothing at all rather than failing, which is how this check first passed for the
                // wrong reason.
                .step("scroll down to the Sync Markers group and put a marker on the playhead", ctx -> {
                    view(ctx).state().setPlayhead(MARKER_TIME);
                    view(ctx).timeline().verticalScroller().setNormalizedValue(1f);
                }).settleMs(300)
                .step("press Add Sync Marker",
                        ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_clip_add_sync_markers")).settleMs(300)
                .check("one marker landed, and the notify lane did not gain anything", ctx -> {
                    var markers = view(ctx).state().document.markers();
                    int notifies = view(ctx).state().document.notifies().size();
                    ctx.log("markers = " + markers.size()
                            + (markers.isEmpty() ? "" : " '" + markers.get(0).name() + "' at "
                            + markers.get(0).time()) + ", notifies = " + notifies);
                    return markers.size() == 1 && notifies == 1
                            && Math.abs(markers.get(0).time() - MARKER_TIME) < 1e-3f;
                })
                .step("name it LeftFoot, which is the whole of what a marker means", ctx -> {
                    var marker = view(ctx).state().document.markers().get(0);
                    view(ctx).state().document.setMarkerName(marker, "LeftFoot");
                }).settleMs(200)
                // ---- Ctrl+C / Ctrl+V, through the real keyboard path
                //
                // ⚠️ Asserted on the NAME as well as the count. Paste that re-adds a point with the
                // lane's default name ("Marker") rather than the copied one produces exactly the
                // right number of exactly the wrong things, and a count-only check passes.
                .step("copy the marker and paste it a second later", ctx -> {
                    // ⚠️ Click the marker itself, not empty lane space: the click is what focuses
                    // the timeline so Ctrl+C reaches it at all, and a click on empty space would
                    // clear the very selection about to be copied. Clicking an already-selected
                    // point keeps it selected, which is what makes this safe.
                    var lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(),
                            "es_clip_lane_sync_marker");
                    ctx.require("the sync marker lane is on screen", !lanes.isEmpty());
                    UIElement lane = lanes.get(0);
                    float x = view(ctx).timeline().timeToScreenX(MARKER_TIME);
                    float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
                    ctx.input().mouseDown(x, y, 0);
                    ctx.input().mouseUp(x, y, 0);
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                    ctx.input().keyDown(GLFW.GLFW_KEY_C, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_C, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                }).settleMs(200)
                .step("move the playhead and paste", ctx -> {
                    view(ctx).state().setPlayhead(MARKER_TIME + 1f);
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                    ctx.input().keyDown(GLFW.GLFW_KEY_V, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_V, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                }).settleMs(400)
                .check("the pasted marker landed at the playhead, keeping its name", ctx -> {
                    var markers = view(ctx).state().document.markers();
                    ctx.log("markers = " + markers.stream()
                            .map(m -> m.name() + "@" + m.time()).toList());
                    return markers.size() == 2
                            && markers.stream().allMatch(m -> "LeftFoot".equals(m.name()))
                            && markers.stream().anyMatch(m ->
                                    Math.abs(m.time() - (MARKER_TIME + 1f)) < 1e-3f);
                })
                .step("undo the paste", ctx -> EsUiTest.editor(ctx).historyView.undo()).settleMs(300)
                .check("the paste undid as ONE action, not one per point", ctx -> {
                    var markers = view(ctx).state().document.markers();
                    ctx.log("after one undo: " + markers.size());
                    return markers.size() == 1;
                })
                .step("put the playhead back", ctx -> view(ctx).state().setPlayhead(MARKER_TIME))
                // The notify blueprint: a notify whose handler is a script asset (doc 24 §3.2,
                // es:script). The kind is offered where every kind is, and what the author picks
                // has to reach the file - the editor's half of what ScriptContextGameTest proves
                // on an entity.
                .check("the type registry offers a script notify on a clip", ctx -> {
                    var types = com.lowdragmc.entitystudio.core.notify.NotifyTypes.placeable(
                            com.lowdragmc.entitystudio.core.notify.NotifySource.CLIP,
                            com.lowdragmc.entitystudio.core.notify.NotifyKind.INSTANT);
                    ctx.log("instant types on a clip = " + types);
                    return types.contains(com.lowdragmc.entitystudio.runtime.notify.ScriptNotify.TYPE);
                })
                .step("replace the notify with a script notify pointing at a script asset", ctx -> {
                    ClipDocument document = view(ctx).state().document;
                    var notify = document.notifies().get(0);
                    var script = new com.lowdragmc.entitystudio.runtime.notify.ScriptNotify();
                    script.setScriptRef(NOTIFY_SCRIPT_REF);
                    script.setName("event");
                    view(ctx).edit("es.clip.edit.replace_notify", () -> document.replaceNotify(notify, script));
                }).settleMs(200)
                .step("save", ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_clip_save")).settleMs(500)
                .check("the sync marker is in the FILE, with its name", ctx -> {
                    Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                    ctx.require("the copy re-read from disk", fromDisk != null);
                    ctx.log("on disk: " + fromDisk.syncMarkerCount() + " marker(s)"
                            + (fromDisk.syncMarkerCount() == 0 ? "" : " '"
                            + fromDisk.syncMarker(0).name() + "' at " + fromDisk.syncMarker(0).time()));
                    // ⚠️ And the events are still one: markers and notifies are separate arrays in
                    // the file, and a codec that wrote one into the other would round-trip happily
                    // while making every marker fire.
                    return fromDisk.syncMarkerCount() == 1
                            && "LeftFoot".equals(fromDisk.syncMarker(0).name())
                            && Math.abs(fromDisk.syncMarker(0).time() - MARKER_TIME) < 1e-3f
                            && fromDisk.notifyCount() == 1;
                })
                .check("the notify is in the FILE at the time the drag left it", ctx -> {
                    Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                    ctx.require("the copy re-read from disk", fromDisk != null);
                    float expected = ctx.get(MOVED_TO);
                    ctx.log("on disk: " + fromDisk.notifyCount() + " notify(s), first at "
                            + (fromDisk.notifyCount() == 0 ? "-" : fromDisk.notify(0).time())
                            + ", expected " + expected);
                    return fromDisk.notifyCount() == 1
                            && Math.abs(fromDisk.notify(0).time() - expected) < 1e-3f
                            && "event".equals(fromDisk.notify(0).label());
                })
                .check("and the FILE carries it as a script notify, with the asset it points at", ctx -> {
                    Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                    ctx.require("the copy re-read from disk", fromDisk != null);
                    var placed = fromDisk.notifyCount() == 0 ? null : fromDisk.notify(0).instance();
                    ctx.log("on disk the notify is " + placed
                            + (placed instanceof com.lowdragmc.entitystudio.runtime.notify.ScriptNotify script
                            ? " -> " + script.scriptRef() : ""));
                    return placed instanceof com.lowdragmc.entitystudio.runtime.notify.ScriptNotify script
                            && NOTIFY_SCRIPT_REF.equals(script.scriptRef());
                })
                .check("the curve is in the FILE, with its keys", ctx -> {
                    Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                    ctx.require("the copy re-read from disk", fromDisk != null);
                    ctx.log("on disk: " + fromDisk.curveCount() + " curve(s)"
                            + (fromDisk.curveCount() == 0 ? "" : ", '" + fromDisk.curve(0).name()
                            + "' with " + fromDisk.curve(0).keyCount() + " key(s), value at "
                            + (CURVE_TIME + 1f) + "s = " + fromDisk.curve(0).valueAt(CURVE_TIME + 1f)));
                    return fromDisk.curveCount() == 1 && fromDisk.curve(0).keyCount() == 2
                            && Math.abs(fromDisk.curve(0).valueAt(CURVE_TIME + 1f) - 1f) < 1e-3f;
                })
                // ⚠️ The additive round trip, through the real file. The baked rotation is what the
                // game plays and the layer is what the editor re-opens with; a file that carried only
                // the first would look right forever and be uneditable, and one that carried only the
                // second would play the animation uncorrected. Re-reading the document is the only
                // check that can tell those apart.
                .check("the FILE carries the baked correction AND the layer that made it", ctx -> {
                    ClipDocument reopened = ClipFiles.read(ctx.get(COPY_FILE));
                    ctx.require("the file re-read as a document", reopened != null);
                    String joint = ctx.get(JOINT);
                    var channel = reopened.additiveChannel(joint, ClipDocument.AdditivePath.ROTATION);
                    Quaternionf baked = bakedRotation(reopened, joint, RECORD_TIME);
                    Quaternionf posed = ctx.get(POSED);
                    ctx.log("reopened: correction = " + (channel == null ? "none" : channel.keyCount() + " key(s)")
                            + ", baked rotation at " + RECORD_TIME + "s = " + baked + ", posed " + posed);
                    return channel != null && channel.keyCount() == 1
                            && baked != null && sameRotation(baked, posed);
                })
                .check("and re-opening it did not compose the correction a second time", ctx -> {
                    // source + layer reproduces the baked clip; source alone must still be the
                    // imported animation, or every open-and-save cycle would drift a little further
                    ClipDocument reopened = ClipFiles.read(ctx.get(COPY_FILE));
                    ctx.require("the file re-read as a document", reopened != null);
                    String joint = ctx.get(JOINT);
                    Quaternionf once = bakedRotation(reopened, joint, RECORD_TIME);
                    ClipDocument twice = ClipDocument.fromFileTag(reopened.toFileTag());
                    Quaternionf again = bakedRotation(twice, joint, RECORD_TIME);
                    ctx.log("bake once " + once + ", saved and re-read " + again);
                    return once != null && again != null && sameRotation(once, again);
                });

        // ---- 6. the preview rig is part of the clip, and Save says so
        s.check("saving cleared the dirty flag and put Save out again", ctx -> {
            Boolean active = saveIsActive(ctx);
            ctx.log("after save: dirty = " + view(ctx).isDirty() + ", Save active = " + active);
            return !view(ctx).isDirty() && Boolean.FALSE.equals(active);
        }).step("point the preview at a different skeleton, then save again", ctx -> {
            ClipEditorView view = view(ctx);
            ctx.put(RIG_BEFORE, view.state().previewSkeletonRef());
            // any other skeleton in the library will do; this is about the reference surviving,
            // not about the rig being usable
            String other = "";
            for (var entry : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                    com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource.INSTANCE)) {
                if (!entry.getKey().equals(view.state().previewSkeletonRef())) {
                    other = entry.getKey();
                    break;
                }
            }
            ctx.require("the library has a second skeleton to point at", !other.isEmpty());
            ctx.put(RIG_AFTER, other);
            view.state().setPreviewSkeletonRef(other);
        }).settleMs(300)
                .check("changing it IS an edit", ctx -> {
                    Boolean active = saveIsActive(ctx);
                    ctx.log("dirty = " + view(ctx).isDirty() + ", Save active = " + active);
                    return view(ctx).isDirty() && Boolean.TRUE.equals(active);
                })
                .step("save", ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_clip_save")).settleMs(500)
                // ⭐ the whole of complaint 2: it used to live on the view, so it lasted exactly as
                // long as the tab and reopening put you back where you started
                .check("and the FILE carries the preview rig", ctx -> {
                    ClipDocument reopened = ClipFiles.read(ctx.get(COPY_FILE));
                    ctx.require("the file re-read as a document", reopened != null);
                    String wanted = ctx.get(RIG_AFTER);
                    ctx.log("on disk: subject " + reopened.previewSubject() + ", skeleton '"
                            + reopened.previewSkeletonRef() + "', expected skeleton '" + wanted + "'");
                    return wanted.equals(reopened.previewSkeletonRef())
                            && reopened.previewSubject().isSourceModel();
                })
                .step("put the rig back", ctx ->
                        view(ctx).state().setPreviewSkeletonRef(ctx.get(RIG_BEFORE)))
                .settleMs(600)
                // ⚠️ An animation-only import has a rig and no geometry. Refusing to build anything
                // for one left the Skeleton Tree empty and the gizmo with nothing to aim at, so the
                // clip could not be worked on at all.
                .step("clear the subject, keeping only its skeleton", ctx -> {
                    ClipEditorView view = view(ctx);
                    String rig = view.preview().skeletonRef();
                    ctx.require("the preview knows which skeleton it is on", !rig.isEmpty());
                    ctx.put(RIG_AFTER, view.state().previewSubject());
                    view.state().setPreviewSkeletonRef(rig);
                    view.state().setPreviewSubject(PreviewSubject.NONE);
                })
                .waitUntil("the rig is still there with nothing to draw",
                        ctx -> view(ctx).preview().skeleton() != null && view(ctx).preview().meshCount() == 0)
                .check("the skeleton tree still has bones to list", ctx -> {
                    var skeleton = view(ctx).preview().skeleton();
                    ctx.log("subject = " + view(ctx).state().previewSubject() + ", rig joints = "
                            + (skeleton == null ? -1 : skeleton.jointCount()));
                    return skeleton != null && skeleton.jointCount() > 0;
                })
                .screenshot("99_clip_rig_without_mesh")
                .step("put the subject back", ctx -> {
                    view(ctx).state().setPreviewSubject(ctx.get(RIG_AFTER));
                    view(ctx).state().setPreviewSkeletonRef("");
                })
                .settleMs(600);

        // ---- 7. clicking no bone selects no bone, and the transport keys are the EDITOR's
        //
        // Two complaints in one section, because they are the same click: the Skeleton pane had no
        // way to let go of a bone (only picking the same row again did it, which nobody guesses),
        // and pressing Space anywhere but on the timeline widget did nothing at all.
        s.group("the Skeleton pane lets go of a bone, and Space plays from anywhere in the tab", g -> {
            g.step("filter the tree down, so the pane has room that is not a bone row",
                            ClipAuthoringScenario::narrowTreeToOneRow)
                    .settleMs(400)
                    .check("the filter left the root and nothing under it", ctx -> {
                        var rows = view(ctx).skeletonTree().tree().bonesForTest();
                        ctx.log("rows on screen: " + rows);
                        return rows.size() == 1;
                    });
            g.step("select a bone again", ctx -> {
                float[] at = jointRowPoint(ctx);
                ctx.input().mouseDown(at[0], at[1], 0);
                ctx.input().mouseUp(at[0], at[1], 0);
            }).settleMs(400)
                    .check("it is focused and its rig is drawn", ctx -> {
                        int bone = EsUiTest.countPixels(view(ctx).preview(),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                        ctx.log("focused " + view(ctx).state().focusedJoint() + ", bone pixels " + bone);
                        return view(ctx).state().focusedJoint() != null && bone > 100;
                    });
            g.step("click the empty space under the last bone row", ctx -> {
                float[] at = emptyTreePoint(ctx);
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], 0);
                ctx.input().mouseUp(at[0], at[1], 0);
            }).settleMs(400)
                    .check("nothing is selected any more", ctx -> {
                        ctx.log("focused " + view(ctx).state().focusedJoint()
                                + ", tree selection " + view(ctx).skeletonTree().selectionForTest());
                        return view(ctx).state().focusedJoint() == null
                                && view(ctx).skeletonTree().selectionForTest().isEmpty();
                    })
                    .timeoutMs(5_000).waitUntil("and the viewport stopped drawing the rig", ctx -> {
                        int bone = EsUiTest.countPixels(view(ctx).preview(),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                        ctx.log("bone pixels after deselecting: " + bone);
                        return bone < 20;
                    });
            // ⚠️ The selected bone is drawn in a HEAVIER line, not only a different colour: white on
            // a blue rig reads on a thigh and not on a finger.
            //
            // ⚠️⚠️ Measured as a RATIO between the same bone drawn both ways, not against a pixel
            // count written into this file. The rig's longest bone is first drawn like the rest of it
            // (a short bone is selected instead) and its blue pixels counted, then selected and its
            // white pixels counted. A magic number would have been a number for one window size, and
            // this suite runs at two.
            //
            // ⚠️⚠️⚠️ A ratio is invariant to the window size but NOT to how densely the rig is drawn,
            // and the bound below has to be read with that in mind. The widths are 3 and 6, so the
            // arithmetic says 2 — but BOTH terms are deltas against a reference state, and the joint
            // that state focuses is the root, whose marker alone costs more ink than the longest bone
            // clears: measured on wither_queen, white goes 594 -> 973 and blue 3848 -> 3607, so a
            // 973-against-487 comparison is reported as 379 against 241. Subtracting a reference that
            // large magnifies everything left over — the hairline the 6px line covers as it crosses
            // its neighbours, the blue that 118 joints inside eighty pixels overlap away — and turns
            // a 2 into a 1.57. How far under 2 therefore depends on which clip the library makes
            // liveliest, which is not this scenario's choice. A bound of 1.6 was one library away
            // from red and got there. Anything clear of 1 still catches the regression this is here
            // for: drop the second pass, or give it the same width, and the ratio measures 1.
            g.step("select a short bone, so the long one is drawn like the rest of the rig", ctx ->
                            view(ctx).state().setFocusedJoint(ctx.get(TREE_JOINT)))
                    .settleMs(500)
                    .step("count the long bone while it is a hairline", ctx -> {
                        ctx.put(WHITE_BEFORE, EsUiTest.countPixels(scene(ctx),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.FOCUS_COLOR, 8));
                        ctx.put(BLUE_WITH_LONG_THIN, EsUiTest.countPixels(scene(ctx),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE));
                    })
                    .step("now select the longest bone in the rig", ctx ->
                            view(ctx).state().setFocusedJoint(longestBone(ctx)))
                    .settleMs(500)
                    .check("it stands out from the hairline the rest of the rig is drawn with", ctx -> {
                        int white = EsUiTest.countPixels(scene(ctx),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.FOCUS_COLOR, 8);
                        int blue = EsUiTest.countPixels(scene(ctx),
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines.BONE_COLOR, BONE_TOLERANCE);
                        int thick = white - ctx.<Integer>get(WHITE_BEFORE);
                        int thin = ctx.<Integer>get(BLUE_WITH_LONG_THIN) - blue;
                        ctx.log("'" + view(ctx).state().focusedJoint() + "' drawn thin = " + thin
                                + " blue px, drawn selected = " + thick + " white px"
                                + " (white " + ctx.<Integer>get(WHITE_BEFORE) + " -> " + white
                                + ", blue " + ctx.<Integer>get(BLUE_WITH_LONG_THIN) + " -> " + blue + ")");
                        // the floor keeps the ratio honest: two handfuls of noise also divide nicely
                        return thin > 40 && thick > thin * 1.3f;
                    });
            // ⚠️ The filter box WITH a bone still selected — the guard that says "clicking into the
            // search box is not letting go of a bone" is only reachable when there is one to let go of.
            g.step("click into the tree's filter box", ctx -> {
                var box = ctx.el("#es_clip_joint_search").bounds();
                ctx.input().mouseDown(box.centerX(), box.centerY(), 0);
                ctx.input().mouseUp(box.centerX(), box.centerY(), 0);
            }).settleMs(300)
                    .check("the box has the focus and the bone is still selected", ctx -> {
                        ctx.log("focused joint " + view(ctx).state().focusedJoint() + ", box focused "
                                + view(ctx).skeletonTree().tree().searchField().isFocused());
                        return view(ctx).skeletonTree().tree().searchField().isFocused()
                                && view(ctx).state().focusedJoint() != null;
                    });
            // ⚠️ And the other half, which is the reason this is a guard and not a global hotkey:
            // a focused text field is being typed into. LDLib2's TextField does not stop KEY_DOWN
            // from bubbling — it does not even see Space there — so without the guard this would
            // type a space AND start playback.
            g.step("type a space into it", ctx -> {
                ctx.put(PLAYING_BEFORE, view(ctx).state().isPlaying());
                ctx.input().keyDown(GLFW.GLFW_KEY_SPACE, 0);
                ctx.input().charTyped(' ', 0);
                ctx.input().keyUp(GLFW.GLFW_KEY_SPACE, 0);
            }).settleMs(400)
                    .check("the space went into the box and NOT into the transport", ctx -> {
                        String text = view(ctx).skeletonTree().tree().searchField().getValue();
                        ctx.log("filter box = '" + text + "', playing " + view(ctx).state().isPlaying());
                        return text.contains(" ") && !view(ctx).state().isPlaying();
                    })
                    .step("clear the filter and let go of the bone", ctx -> {
                        view(ctx).skeletonTree().tree().searchField().setValue("", true);
                        view(ctx).skeletonTree().tree().clearSelection();
                    })
                    .settleMs(300);
            // the step above put the whole rig back on screen, so the pane needs shortening again
            // before there is anywhere in it to click that is not a bone
            g.step("filter the tree down again", ClipAuthoringScenario::narrowTreeToOneRow)
                    .settleMs(400);
            // ⚠️ The focus goes to the Skeleton pane and NOT to the timeline — asserted, because that
            // is the entire claim: with the timeline widget still focused, Space would go through its
            // own KEY_DOWN and prove nothing about TimelineShortcuts.
            g.step("click the empty space in the Skeleton pane again", ctx -> {
                float[] at = emptyTreePoint(ctx);
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], 0);
                ctx.input().mouseUp(at[0], at[1], 0);
            }).settleMs(300)
                    .check("the timeline does not have the focus", ctx -> {
                        boolean timeline = view(ctx).timeline().isFocused();
                        ctx.log("timeline focused = " + timeline);
                        return !timeline;
                    });
            // ⚠️ The focus is on the Skeleton pane, NOT on the timeline — the click above put it
            // there. That is the whole point: before this, Space here did nothing.
            g.step("press Space with the Skeleton pane focused", ctx -> {
                ctx.put(PLAYING_BEFORE, view(ctx).state().isPlaying());
                ctx.input().keyDown(GLFW.GLFW_KEY_SPACE, 0);
                ctx.input().keyUp(GLFW.GLFW_KEY_SPACE, 0);
            }).settleMs(300)
                    .check("it started playback from over there", ctx -> {
                        ctx.log("playing " + ctx.<Boolean>get(PLAYING_BEFORE) + " -> " + view(ctx).state().isPlaying());
                        return view(ctx).state().isPlaying() && !ctx.<Boolean>get(PLAYING_BEFORE);
                    });
            g.step("press it again", ctx -> {
                ctx.input().keyDown(GLFW.GLFW_KEY_SPACE, 0);
                ctx.input().keyUp(GLFW.GLFW_KEY_SPACE, 0);
            }).settleMs(300)
                    .check("and stopped it", ctx -> !view(ctx).state().isPlaying());
        });

        // ---- 8. Display Info — Persona's Mesh Info, off the same View menu.
        //
        // ⚠️ Two halves, and it needs both. The numbers are read off the readout and compared with
        // a walk of the tree done here, so a counter that quietly answers about something else
        // fails; and the pixels are counted, because a readout that is right and never reaches the
        // screen is exactly the bug the skeleton lines had (see EsUiTest.countPixels).
        s.group("the viewport says what it is drawing and what it costs", g -> {
            // ⚠️ Forced off first rather than assumed off: this setting is SAVED (EditorPrefs), so
            // whether the entry starts ticked depends on what the last run left behind, and a
            // toggle from an unknown state would be turning it OFF half the time.
            g.step("make sure it starts off", ctx -> com.lowdragmc.entitystudio.gui.editor.EditorPrefs
                            .setFlag(com.lowdragmc.entitystudio.gui.editor.EditorPrefs.SHOW_STATS, false))
                    .settleMs(400)
                    // ⚠️ The corner is not empty and this is not a fixed number: it is a viewport,
                    // and the ground grid runs through it. So it is measured, and what is asserted
                    // is what the readout ADDS to it — measured, 210 with it off and 433 with it on.
                    .step("count the corner while it is off", ctx -> {
                        int off = statsPixels(ctx);
                        ctx.put(STATS_PIXELS_OFF, off);
                        ctx.log("light pixels in the corner with it off: " + off);
                    });
            EsUiTest.pickViewOption(g, "turn Display Info on", "#es_clip_view_options", "Display Info");
            g.settleMs(600)
                    .check("the readout is drawn in the corner", ctx -> {
                        int on = statsPixels(ctx);
                        int off = ctx.get(STATS_PIXELS_OFF);
                        ctx.put(STATS_PIXELS_ON, on);
                        ctx.log("light pixels: " + off + " off -> " + on + " on");
                        return on > off + 60 && on > off * 1.3f;
                    })
                    .check("and it says what this viewport is actually drawing", ctx -> {
                        var lines = statsOverlay(ctx).lines();
                        int triangles = trianglesByHand(ctx);
                        var preview = view(ctx).preview();
                        var rig = preview.skeleton();
                        ctx.log(String.join("  |  ", lines) + "; walked " + triangles + " triangles, "
                                + preview.meshCount() + " renderers, "
                                + (rig == null ? "no rig" : rig.jointCount() + " joints"));
                        ctx.require("the preview resolved a rig and a mesh", rig != null && triangles > 0);
                        return lines.get(1).startsWith(
                                com.lowdragmc.entitystudio.gui.editor.view.PreviewStats.compact(triangles) + " tris")
                                && lines.get(2).equals(preview.meshCount() + " mesh  " + rig.jointCount() + " bones");
                    })
                    // ⚠️ The cost is a MEASUREMENT and not a placeholder: "-" is what an unmeasured
                    // viewport says, and a readout stuck on it would look perfectly reasonable.
                    .check("the animation cost is a real reading", ctx -> {
                        var lines = statsOverlay(ctx).lines();
                        float millis = view(ctx).preview().adapter().animationMillis();
                        ctx.log("first line '" + lines.get(0) + "', the adapter measured " + millis + " ms");
                        return millis > 0f && lines.get(0).contains(" ms") && !lines.get(0).contains("anim -");
                    })
                    .screenshot("80_clip_display_info");
            EsUiTest.pickViewOption(g, "turn Display Info off again", "#es_clip_view_options", "Display Info");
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

        s.teardown("remove the clip this scenario wrote", ctx -> {
            File copy = ctx.get(COPY_FILE);
            if (copy != null && copy.isFile() && !copy.delete()) {
                ctx.log("could not delete " + copy);
            }
            removeOrphan(ctx);
        });
    }

    // ------------------------------------------------------------------ helpers

    private static void removeOrphan(TestContext ctx) {
        File orphan = ctx.get(ORPHAN_DIR);
        if (orphan != null && orphan.isDirectory()) {
            try (var walk = java.nio.file.Files.walk(orphan.toPath())) {
                for (var path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    java.nio.file.Files.delete(path);
                }
            } catch (java.io.IOException e) {
                ctx.log("could not delete " + orphan + ": " + e);
            }
            com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.invalidate();
        }
    }

    @Nullable
    private static ClipEditorView view(TestContext ctx) {
        IResourcePath path = ctx.get(COPY_PATH);
        return path == null ? null : EsUiTest.clipViewFor(ctx, path);
    }

    /**
     * The focused joint's rotation as the rig currently poses it, parent-relative.
     *
     * <p>Through the recorder because it is the one thing that knows how to get a driven bone's
     * <i>posed</i> local transform out of {@code ESTransform.localToWorld()} — the TRS fields hold
     * the reference pose and would answer a different question.
     */
    private static Quaternionf posedRotation(TestContext ctx) {
        Quaternionf rotation = new Quaternionf();
        boolean ok = view(ctx).recorder().posedLocal(ctx.get(JOINT),
                new org.joml.Vector3f(), rotation, new org.joml.Vector3f());
        ctx.require("the joint has a pose to read", ok);
        return rotation;
    }

    /** q and -q are the same rotation, so compare the axis-angle and not the components. */
    private static boolean sameRotation(Quaternionf a, Quaternionf b) {
        float dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w;
        return Math.abs(dot) > 0.995f;
    }

    private static boolean sameRotation(float[] raw, Quaternionf b) {
        float dot = raw[0] * b.x + raw[1] * b.y + raw[2] * b.z + raw[3] * b.w;
        return Math.abs(dot) > 0.995f;
    }

    /**
     * Where the notify marker is drawn on screen.
     *
     * <p>Computed from its time rather than looked up by id. A point <i>is</i> an element of its
     * own now ({@code es_clip_item_<track>_<index>}, see {@code PointLaneEditor}) — that is what
     * gives a window a body to grab and two ends to resize — but the gesture worth testing is the
     * one a person makes: put the cursor where the marker is drawn and click.
     *
     * <p>The x comes from the timeline's own {@code timeToScreenX}, which is the very arithmetic
     * {@code PointLaneEditor} lays the element out with, so this aims at exactly where the pixels
     * are rather than at a re-derivation that could agree by luck.
     */
    private static float[] notifyPoint(TestContext ctx) {
        var notifies = view(ctx).state().document.notifies();
        ctx.require("there is exactly one notify to aim at", notifies.size() == 1);
        UIElement lane = notifyLane(ctx);
        float x = view(ctx).timeline().timeToScreenX(notifies.get(0).time());
        float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
        ctx.log("notify at " + notifies.get(0).time() + "s draws at " + x + "," + y);
        return new float[]{x, y};
    }

    /**
     * A point a quarter down the expanded curve graph, at the playhead.
     *
     * <p>⚠️ A quarter and not a half, deliberately — see the check that reads it. The graph's default
     * range is {@code [-1, 1]}, so a quarter down is {@link #CURVE_VALUE}, a number only a version
     * that actually reads the cursor's y can produce.
     */
    private static float[] graphPoint(TestContext ctx) {
        var boxes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_curve_box_curve_");
        ctx.require("the curve graph is on screen", !boxes.isEmpty());
        UIElement box = boxes.get(0);
        float x = view(ctx).timeline().timeToScreenX(CURVE_TIME);
        float y = box.getPositionY() + box.getSizeHeight() * 0.25f;
        ctx.log("graph box at " + box.getPositionX() + "," + box.getPositionY()
                + " size " + box.getSizeWidth() + "x" + box.getSizeHeight()
                + "; aiming at " + x + "," + y);
        return new float[]{x, y};
    }

    /** Where notify {@code index}'s marker is drawn, when there is more than one. */
    private static float[] pointOfNotify(TestContext ctx, int index) {
        var notifies = view(ctx).state().document.notifies();
        ctx.require("there is a notify " + index + " to aim at", notifies.size() > index);
        UIElement lane = notifyLane(ctx);
        return new float[]{view(ctx).timeline().timeToScreenX(notifies.get(index).time()),
                lane.getPositionY() + lane.getSizeHeight() / 2f};
    }

    private static UIElement notifyLane(TestContext ctx) {
        var lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_lane_notify");
        ctx.require("the notify lane is on screen", !lanes.isEmpty());
        return lanes.get(0);
    }

    /** The previewed rig's root joint — the one row the skeleton tree is certain to be showing. */
    private static String rootJoint(TestContext ctx) {
        var skeleton = view(ctx).preview().skeleton();
        ctx.require("the preview has a rig", skeleton != null);
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() < 0) {
                return skeleton.joint(i).name();
            }
        }
        ctx.require("the rig has a root joint", false);
        throw new IllegalStateException();
    }

    /** Where the tree row for {@link #TREE_JOINT} is drawn. */
    /** The Display Info readout hanging off this viewport's scene. */
    private static com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay statsOverlay(TestContext ctx) {
        // ⚠️ Found under THIS viewport's scene rather than by id: every preview in the editor has
        // one, and the editor has more than one preview open by the end of a session.
        for (UIElement child : scene(ctx).getChildren()) {
            if (child instanceof com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay overlay) {
                return overlay;
            }
        }
        ctx.require("the clip viewport has a Display Info readout", false);
        throw new IllegalStateException();
    }

    /** Near-white pixels where the readout is drawn — nothing else up there is that colour. */
    private static int statsPixels(TestContext ctx) {
        // ⚠️ A wide tolerance on purpose: text drawn at 0.7 scale is mostly antialiased pixels, and
        // an exact match would count only the few solid ones. Nothing else in this corner is light —
        // the viewport behind it is #151515 and the readout's own plate is black.
        return EsUiTest.countPixels(statsOverlay(ctx), 0xFFE6E6E6, 30);
    }

    /**
     * The preview's triangles, walked here.
     *
     * <p>⚠️ Deliberately a second implementation and not a call to {@code PreviewStats}: comparing
     * the readout with the very function that fills it would pass whatever that function did. The
     * walk is {@code forEachInSubtree}, which is a different route through the tree than the
     * recursion being checked — everything in a preview is switched on, so the two must agree.
     */
    private static int trianglesByHand(TestContext ctx) {
        var root = view(ctx).preview().previewRoot();
        if (root == null) {
            return 0;
        }
        int[] triangles = {0};
        root.forEachInSubtree(object -> {
            var renderer = object.getComponent(
                    com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase.class);
            var mesh = renderer == null ? null : renderer.mesh();
            if (mesh == null) {
                return;
            }
            for (int i = 0; i < mesh.submeshCount(); i++) {
                triangles[0] += mesh.submesh(i).indices().length / 3;
            }
        });
        return triangles[0];
    }

    /** The viewport's 3D scene alone — the panel around it is full of near-white UI. */
    private static UIElement scene(TestContext ctx) {
        var sceneEditor = view(ctx).preview().sceneEditor();
        ctx.require("the preview has a scene editor", sceneEditor != null);
        return sceneEditor.scene;
    }

    /** The rig's longest bone, in world space — the one whose line is worth counting pixels of. */
    private static String longestBone(TestContext ctx) {
        var preview = view(ctx).preview();
        var rig = preview.skeleton();
        ctx.require("the preview resolved a rig", rig != null);
        String best = "";
        float bestLength = -1f;
        for (int joint = 0; joint < rig.jointCount(); joint++) {
            int parent = rig.joint(joint).parent();
            if (parent < 0) {
                continue;
            }
            var child = preview.boneObject(joint);
            var above = preview.boneObject(parent);
            if (child == null || above == null) {
                continue;
            }
            float length = new org.joml.Vector3f(child.transform().worldPosition())
                    .sub(above.transform().worldPosition()).length();
            if (length > bestLength) {
                bestLength = length;
                best = rig.joint(joint).name();
            }
        }
        ctx.require("the rig has a bone with a parent", !best.isEmpty());
        ctx.log("longest bone: " + best + " at " + bestLength);
        return best;
    }

    /**
     * Leaves the Skeleton pane showing one bone row, so that there is room in it to click that is
     * not a bone.
     *
     * <p>⚠️ <b>Staging, and it has to be done rather than assumed.</b> The pane is as tall as the
     * left column and the rig is whichever one the clip brought with it — a 65-joint humanoid fills
     * it from the search box to the scrollbar, and "below the last row" is then outside the pane
     * altogether, which is precisely what {@link #emptyTreePoint} refuses to aim at. The filter is
     * the one lever that shortens the tree without touching what is selected: it keeps the bones
     * whose name contains the query <i>and their ancestors</i>, so the rig's root — which no bone
     * beneath it is named after — leaves exactly one row.
     *
     * <p>⚠️⚠️ Applied <b>before</b> the bone is picked, never after. Rebuilding the rows clears the
     * tree's own selection ({@code setRoot}), so filtering with a bone already chosen would have
     * made half of "nothing is selected any more" true before the click that is supposed to do it.
     */
    private static void narrowTreeToOneRow(TestContext ctx) {
        view(ctx).skeletonTree().tree().searchField().setValue(ctx.get(TREE_JOINT), true);
    }

    /**
     * A point in the Skeleton pane where there is no bone row — below the last one.
     *
     * <p>⚠️ Measured off the rows rather than "the bottom of the pane": a rig with enough joints to
     * fill it would put that point on a row, and the test would then be clicking a bone while
     * claiming to click nothing. {@link #narrowTreeToOneRow} is how a caller makes sure there is a
     * point to find at all.
     */
    private static float[] emptyTreePoint(TestContext ctx) {
        UIElement pane = view(ctx).skeletonTree();
        float lowest = pane.getPositionY();
        for (UIElement row : EsUiTest.descendantsWithIdPrefix(pane, "es_clip_joint_")) {
            if (row.isDisplayed()) {
                lowest = Math.max(lowest, row.getPositionY() + row.getSizeHeight());
            }
        }
        float bottom = pane.getPositionY() + pane.getSizeHeight();
        ctx.require("the pane has empty space below its rows", lowest + 8f < bottom);
        return new float[]{pane.getPositionX() + pane.getSizeWidth() / 2f, lowest + 6f};
    }

    private static float[] jointRowPoint(TestContext ctx) {
        String joint = ctx.get(TREE_JOINT);
        var rows = EsUiTest.descendantsWithIdPrefix(view(ctx).skeletonTree(), "es_clip_joint_" + joint);
        for (UIElement candidate : rows) {
            ctx.log("row " + candidate.getId() + " displayed=" + candidate.isDisplayed()
                    + " at " + candidate.getPositionX() + "," + candidate.getPositionY()
                    + " size " + candidate.getSizeWidth() + "x" + candidate.getSizeHeight());
        }
        ctx.require("the skeleton tree is showing a row for " + joint, !rows.isEmpty());
        UIElement row = rows.get(0);
        ctx.require("that row is laid out", row.isDisplayed() && row.getSizeHeight() > 0f);
        // a few pixels in from the left, not the centre: a tree row is as wide as its own label,
        // and the middle of a short one is still over the label rather than past it
        return new float[]{row.getPositionX() + Math.min(6f, Math.max(1f, row.getSizeWidth() / 2f)),
                row.getPositionY() + row.getSizeHeight() / 2f};
    }

    /** Whether the toolbar's Save button is active, or null when it is not on screen. */
    @Nullable
    private static Boolean saveIsActive(TestContext ctx) {
        var found = EsUiTest.descendantsWithIdPrefix(view(ctx), "es_clip_save");
        return found.isEmpty() ? null : found.get(0).isActive();
    }

    /** What the Basic Settings "Snap to Frames" row is showing, or null when it is not on screen. */
    @Nullable
    private static Boolean snapRowShows(TestContext ctx) {
        var rows = EsUiTest.descendantsWithIdPrefix(view(ctx).basicSettings(), "es_clip_snap_setting");
        if (rows.isEmpty()
                || !(rows.get(0) instanceof com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator row)) {
            return null;
        }
        return row.toggle.isOn();
    }

    /** What the transport bar's snap toggle is showing, or null when it is not on screen. */
    @Nullable
    private static Boolean timelineSnapShows(TestContext ctx) {
        var found = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_snap");
        if (found.isEmpty()
                || !(found.get(0) instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle toggle)) {
            return null;
        }
        return toggle.isOn();
    }

    /** One axis row of the corrected joint, or null when the joint row is not open. */
    @Nullable
    private static ClipTrack additiveAxisRow(TestContext ctx, ClipDocument.AdditivePath path) {
        String wanted = "additive:" + ctx.<String>get(JOINT) + ":" + path;
        for (ClipTrack row : view(ctx).timeline().visibleRows()) {
            if (row.key().equals(wanted)) {
                return row;
            }
        }
        return null;
    }

    /** The Notifies lane row, so a test can ask it what it has selected. */
    private static ClipTrack notifyRow(TestContext ctx) {
        for (ClipTrack row : view(ctx).timeline().visibleRows()) {
            if (row.key().startsWith("notify:")) {
                return row;
            }
        }
        ctx.require("the notify lane row exists", false);
        throw new IllegalStateException();
    }

    /** How many notifies that lane has selected. */
    private static int selectedNotifies(TestContext ctx) {
        ClipTrack row = notifyRow(ctx);
        return com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                .selectionOf(view(ctx).timeline().stateForTest(row)).size();
    }

    /**
     * The joint to record onto, and a time at which it is visibly somewhere else.
     *
     * <p>⚠️ Both are chosen from the clip rather than hard-coded, and that is the difference between
     * this test proving something and not. The acceptance criterion is "scrub away, the pose
     * changes; scrub back, it is still there" — and on a joint whose rotation the animation barely
     * moves, a constant correction over a nearly-constant base looks the same everywhere, so the
     * first half passes vacuously and the second half proves nothing. An idle clip has plenty of
     * joints like that; picking the loudest one is what keeps the check honest.
     *
     * @return {@code {jointName, awayTime}}, or null when no joint in this clip turns far enough
     */
    @Nullable
    private static Object[] pickRecordTarget(ClipDocument document) {
        float[] atRecord = new float[4];
        float[] atOther = new float[4];
        String bestJoint = null;
        float bestTime = 0f;
        float bestSpread = 1f;   // dot product: lower is further apart
        for (ClipDocument.Channel channel : document.channels()) {
            if (channel.path() != TrackPath.ROTATION || channel.keyCount() < 2) {
                continue;
            }
            document.sample(channel, RECORD_TIME, atRecord);
            Quaternionf recorded = new Quaternionf(atRecord[0], atRecord[1], atRecord[2], atRecord[3]);
            for (float t = 0f; t < document.duration(); t += 0.25f) {
                if (Math.abs(t - RECORD_TIME) < 0.2f) {
                    continue;
                }
                document.sample(channel, t, atOther);
                float dot = Math.abs(atOther[0] * recorded.x + atOther[1] * recorded.y
                        + atOther[2] * recorded.z + atOther[3] * recorded.w);
                if (dot < bestSpread) {
                    bestSpread = dot;
                    bestJoint = channel.jointName();
                    bestTime = t;
                }
            }
        }
        // the same threshold sameRotation uses, so "elsewhere" means what the check means by it
        return bestSpread < 0.99f ? new Object[]{bestJoint, bestTime} : null;
    }

    /** A point one second later on the same lane row. */
    private static float[] notifyPointOffset(TestContext ctx, float seconds) {
        float[] here = notifyPoint(ctx);
        var timeline = view(ctx).timeline();
        return new float[]{here[0] + seconds * timeline.scale(), here[1]};
    }

    /** Where the window section parks the notify, on this clip. See {@link #WINDOW_AT_FRACTION}. */
    private static float windowAt(TestContext ctx) {
        return Math.max(WINDOW_AT_FLOOR, WINDOW_AT_FRACTION * view(ctx).state().document.duration());
    }

    /** How long it makes it, on this clip — enough pixels to grab and enough seconds to play. */
    private static float windowLength(TestContext ctx) {
        return Math.max(WINDOW_LENGTH_FLOOR, WINDOW_FRACTION * view(ctx).state().document.duration());
    }

    /** And how much further the end is then dragged. */
    private static float windowGrow(TestContext ctx) {
        return Math.max(WINDOW_GROW_FLOOR, WINDOW_GROW_FRACTION * view(ctx).state().document.duration());
    }

    /**
     * Where the one notify's window ends — the handle an author drags to lengthen it.
     *
     * <p>⚠️ Half a grip <b>inside</b> the end rather than on it. The grip is the last
     * {@link PointLaneEditor#EDGE_PX} of the bar's own element ({@code dragModeAt} measures from
     * that element's left edge), and the element stops at whichever pixel
     * {@code timeToScreenX(endTime)} lands on — so aiming exactly there is a coin toss between the
     * last pixel of the window and the first pixel of the empty lane behind it. Losing the toss
     * starts a <i>marquee</i>, and nothing says so: the drag runs to completion, the window does not
     * grow, and the undo that follows takes back whichever edit came before it instead.
     */
    private static float[] notifyEndPoint(TestContext ctx) {
        var notifies = view(ctx).state().document.notifies();
        ctx.require("there is exactly one notify to aim at", notifies.size() == 1);
        ctx.require("and it is a window", notifies.get(0).isState());
        UIElement lane = notifyLane(ctx);
        float startX = view(ctx).timeline().timeToScreenX(notifies.get(0).time());
        float endX = view(ctx).timeline().timeToScreenX(notifies.get(0).endTime());
        // both grips have to fit, or the point below would land in the one that moves the start
        ctx.require("the window is drawn wide enough to have two grips",
                endX - startX > PointLaneEditor.EDGE_PX * 3f);
        float x = endX - PointLaneEditor.EDGE_PX / 2f;
        float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
        ctx.log("window ends at " + notifies.get(0).endTime() + "s, drawn "
                + (endX - startX) + "px wide, grabbing at " + x + "," + y);
        return new float[]{x, y};
    }

    private static float[] notifyEndOffset(TestContext ctx, float seconds) {
        float[] here = notifyEndPoint(ctx);
        return new float[]{here[0] + seconds * view(ctx).timeline().scale(), here[1]};
    }

    /** A spot on the notify lane with no notify within reach of a click — 0.3 s clear of every one. */
    private static float[] emptyLanePoint(TestContext ctx) {
        var notifies = view(ctx).state().document.notifies();
        float duration = view(ctx).state().document.duration();
        float at = -1f;
        for (float candidate = 0.05f; candidate < duration; candidate += 0.1f) {
            boolean clear = true;
            for (var notify : notifies) {
                if (candidate > notify.time() - 0.3f && candidate < notify.endTime() + 0.3f) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                at = candidate;
                break;
            }
        }
        ctx.require("there is empty lane space to click", at >= 0f);
        UIElement lane = notifyLane(ctx);
        float x = view(ctx).timeline().timeToScreenX(at);
        float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
        ctx.log("empty lane space at " + at + "s, drawn at " + x + "," + y);
        return new float[]{x, y};
    }

    /** The cached clip with the most keyframes — a single-pose clip proves nothing about posing. */
    @Nullable
    private static Clip liveliest(
            com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer<?> panel) {
        Clip best = null;
        int bestKeys = 0;
        for (var entry : panel.resourceProvider) {
            if (!(entry.getValue() instanceof Clip clip)) {
                continue;
            }
            int keys = 0;
            for (int i = 0; i < clip.trackCount(); i++) {
                keys += clip.track(i).keyCount();
            }
            if (keys > bestKeys) {
                bestKeys = keys;
                best = clip;
            }
        }
        return best;
    }

    /**
     * The joint's rotation in the document's <b>baked</b> asset at {@code t}.
     *
     * <p>Through {@code toAsset()} rather than through the preview's pose, because that is what the
     * game would play: the additive layer never leaves the editor, so "the correction worked" means
     * "the composed track carries it".
     */
    @Nullable
    private static Quaternionf bakedRotation(ClipDocument document, String jointName, float time) {
        Clip baked = document.toAsset();
        for (int i = 0; i < baked.trackCount(); i++) {
            var track = baked.track(i);
            if (track.path() == TrackPath.ROTATION && track.jointName().equals(jointName)) {
                float[] out = new float[4];
                track.sample(time, -1, out);
                return new Quaternionf(out[0], out[1], out[2], out[3]);
            }
        }
        return null;
    }

}
