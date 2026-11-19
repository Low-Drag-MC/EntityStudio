package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.FxDriveChannel;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceExample;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDriveRowEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceHeaderEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceScenePanel;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceTracks;
import com.lowdragmc.entitystudio.gui.editor.simulation.GamePicture;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The sequence editor (doc 69, batch 5): a sequence opens as a tab with its slots and tracks as the timeline's rows,
 * an edit made through the editor is in the sequence it saves, and the preview plays the sequence being edited in the
 * level — held where the playhead is, following it, and started again when the sequence is changed.</b>
 *
 * <p>The document itself — every kind of track taken apart and put back the same — is {@code SequenceDocumentTest}'s.
 * Here it is the window: that the rows are drawn, read by the screenshots, and that the game follows the editor.
 */
@LDLRegisterClient(
        name = "es_sequence_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequenceEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioSequence";
    private static final String SHOWN_FIRST = "es.sequence_editor_shown_first";
    private static final String FRAMES_BEFORE = "es.sequence_editor_frames_before";
    private static final String SHOT_AT = "es.sequence_editor_shot_at";
    private static final String FLOWN_TO = "es.sequence_editor_flown_to";
    private static final String TURNED = "es.sequence_editor_turned";
    private static final String GIZMO = "es.sequence_editor_gizmo";
    private static final String PERSPECTIVE = "es.sequence_editor_perspective";
    private static final String PATH = "es.sequence_editor_path";
    private static final String ROWS_BEFORE = "es.sequence_editor_rows_before";
    /** A prefab of this scenario's own for the roles to be previewed with: the example's dummy, with no script. */
    private static final ResourceLocation STAND_IN = PrefabLoader.defaultId("ui_test_sequence_stand_in");

    private static final String KEY_WAS = "es.sequence_editor_key_was";
    private static final String KEYS_WAS = "es.sequence_editor_keys_was";
    private static final String STAND = "es.sequence_editor_stand";
    private static final String STAGE = "es.sequence_editor_stage";
    private static final String STOOD_AT = "es.sequence_editor_stood_at";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "sequence")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.teardown("stop whatever the editor was previewing", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> {
                    server.getPlayerList().getPlayers().forEach(SequencePreviews::close);
                    server.getAllLevels().forEach(Sequences::stopAll);
                });
            }
        });
        s.settleMs(300)
                .step(
                        "make the sequence and open it",
                        ctx -> ctx.put(
                                PATH,
                                EsUiTest.addAndOpen(ctx, SequenceResource.INSTANCE, NAME, SequenceDemo.build("", ""))));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        // a fixture left in the library is the next scenario's asset too
        s.teardown("take the scenario's sequence back out", ctx -> {
            var sequences = EsUiTest.fileProvider(SequenceResource.INSTANCE);
            IResourcePath path = ctx.get(PATH);
            if (sequences != null && path != null) {
                if (sequences.hasResource(path)) {
                    sequences.removeResource(path);
                }
                if (path instanceof FilePath files && files.file.isFile()) {
                    files.file.delete();
                }
            }
        });
        s.waitUntil("its tab", ctx -> ctx.exists("#es_sequence_view") && ctx.exists("#es_sequence_details"))
                .settleMs(500);

        s.group("the sequence's slots and tracks are the timeline's rows", g -> g.check(
                        "a header for the sequence's own tracks and one a slot", ctx -> {
                            long headers = view(ctx).timeline().rows().stream()
                                    .filter(row -> row instanceof SequenceTracks.Header)
                                    .count();
                            ctx.log(headers + " headers, "
                                    + view(ctx).timeline().rows().size() + " rows");
                            return headers == 5;
                        })
                .check("the camera cut is a row with its one shot, named for the camera it looks through", ctx -> {
                    SequenceDocument.Row cuts = row(ctx, SequenceRowTypes.CAMERA_CUT);
                    return cuts != null
                            && cuts.points.size() == 1
                            && SequenceDemo.CAMERA.equals(cuts.type.labelOf(cuts, cuts.points.get(0)));
                })
                .check("a transform has its channels under it", ctx -> view(ctx).timeline().rows().stream()
                        .anyMatch(row -> row instanceof SequenceTracks.TrackRow track
                                && track.row().type == SequenceRowTypes.POSITION
                                && !track.row().points.isEmpty()))
                .check("nothing to save yet", ctx -> !view(ctx).isDirty()));
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ the tab has a picture of the level over its timeline: the game's own frame, being drawn",
                        ctx -> {
                            int copies = GameFrame.copies();
                            Integer before = ctx.get(FRAMES_BEFORE);
                            if (before == null) {
                                ctx.put(FRAMES_BEFORE, copies);
                            }
                            return ctx.exists("#" + SequenceScenePanel.ID + "_frame")
                                    && GameFrame.texture() >= 0
                                    && before != null
                                    && copies > before + 2;
                        });
        s.screenshot("sequence_editor_01_opened");

        s.group("a row of keys opens onto its curves, and a key dragged there is the row's key moved", g -> {
            g.step("fold the sequence's own tracks away, and open the attacker's position", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, null)).expanded = false;
                timeline.requestRebuild();
            });
            g.waitUntil("the attacker's position is a row on the screen", ctx -> keysRow(ctx) != null)
                    .step("open it", ctx -> {
                        var timeline = view(ctx).timeline();
                        timeline.stateOf(keysRow(ctx)).expanded = true;
                        timeline.requestRebuild();
                    });
            g.timeoutMs(10_000)
                    .waitUntil("⭐ a row of curves is under it, its box open", ctx -> {
                        SequenceTracks.CurveRow curves = curvesRow(ctx);
                        return curves != null && ctx.exists("#" + curveId(ctx, "_curve_box_", curves));
                    })
                    .waitUntil(
                            "⭐ with a key for each of the row's five, on each of the three curves",
                            ctx -> ctx.exists("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_4")
                                    && !ctx.exists("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_5")
                                    && !ctx.exists("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_3_0"));
            // in a small window the box is rows below what the timeline's pane shows: wheeled into it, over the names
            g.timeoutMs(10_000).waitUntil("the box is in the timeline's pane", ctx -> {
                var key = ElementBounds.of(ctx.el("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_2")
                        .as(UIElement.class));
                var pane = ElementBounds.of(view(ctx).timeline());
                if (key.centerY() + 16 < pane.bottom()) {
                    return true;
                }
                var names = ElementBounds.of(ctx.el("#" + headerId(ctx, "_group_header_", SequenceDemo.ATTACKER))
                        .as(UIElement.class));
                ctx.input().scroll(names.centerX(), names.centerY(), -1);
                return false;
            });
            g.settleMs(300).screenshot("sequence_editor_01b_curves");
            // z, the third curve: 1.1 at its third key, the lunge. Dragged up by a real hand
            float[] at = new float[2];
            g.step("press the lunge's key on the z curve", ctx -> {
                var bounds = ElementBounds.of(ctx.el("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_2")
                        .as(UIElement.class));
                at[0] = bounds.centerX();
                at[1] = bounds.centerY();
                ctx.put(KEY_WAS, keysRow(ctx).row().points.get(2).number("z"));
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(at[0], at[1] - 1, Keys.MOUSE_LEFT));
            g.step("up twelve pixels", ctx -> ctx.input().dragTo(at[0], at[1] - 12, Keys.MOUSE_LEFT));
            g.step("let go", ctx -> ctx.input().mouseUp(at[0], at[1] - 12, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the row's key has the number it was dragged up to", ctx -> {
                        float now = keysRow(ctx).row().points.get(2).number("z");
                        ctx.log("z at the lunge was " + ctx.<Float>get(KEY_WAS) + " and is " + now);
                        return now > ctx.<Float>get(KEY_WAS) + 0.05f;
                    })
                    .screenshot("sequence_editor_01c_key_in_curves")
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "⭐ and an undo puts it back, as one step",
                            ctx -> Math.abs(keysRow(ctx).row().points.get(2).number("z") - ctx.<Float>get(KEY_WAS))
                                    < 1e-4f);
            g.step("shut it again, and open the sequence's own tracks", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(keysRow(ctx)).expanded = false;
                timeline.stateOf(header(ctx, null)).expanded = true;
                timeline.requestRebuild();
            });
        });

        s.step("pick the camera's field of view track", ctx -> {
            for (ClipTrack row : view(ctx).timeline().rows()) {
                if (row instanceof SequenceTracks.TrackRow track
                        && track.row().type == SequenceRowTypes.PROPERTY
                        && "fieldOfView".equals(track.row().text("property"))) {
                    view(ctx).timeline().selectTrack(row);
                }
            }
        });
        s.settleMs(400).screenshot("sequence_editor_02_track_settings");
        s.step("pick its key at the blow, as a box select over it does", ctx -> {
            var timeline = view(ctx).timeline();
            for (ClipTrack row : timeline.rows()) {
                if (row instanceof SequenceTracks.TrackRow track
                        && track.row().type == SequenceRowTypes.PROPERTY
                        && "fieldOfView".equals(track.row().text("property"))) {
                    float at = timeline.timeToScreenX(SequenceDemo.KILL_TIME);
                    row.editor().selectInRange(timeline, row, timeline.stateOf(row), at - 3f, at + 3f, false);
                    timeline.inspectSelection();
                }
            }
        });
        s.settleMs(400).screenshot("sequence_editor_02b_key");

        s.group("a track taken away leaves the rows after it their own", g -> {
            g.step("remove the camera's Look At, which has keyed rows after it", ctx -> {
                SequenceDocument document = view(ctx).state().document;
                ctx.put(ROWS_BEFORE, view(ctx).timeline().rows().size());
                view(ctx).edit("es.sequence.edit.remove_track", () -> {
                    for (SequenceDocument.Row row : document.slot(SequenceDemo.CAMERA).rows) {
                        if (row.type == SequenceRowTypes.LOOK_AT) {
                            document.removeRow(row);
                            return;
                        }
                    }
                });
            });
            // the rows are built again on the timeline's next tick: a row handed another kind's state threw there
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the timeline is built again, a row shorter",
                            ctx -> view(ctx).timeline().rows().size() == ctx.<Integer>get(ROWS_BEFORE) - 1)
                    .settleMs(400)
                    .check(
                            "the field of view row is still there, with its keys",
                            ctx -> view(ctx).timeline().rows().stream()
                                    .anyMatch(row -> row instanceof SequenceTracks.TrackRow track
                                            && track.row().type == SequenceRowTypes.PROPERTY
                                            && "fieldOfView".equals(track.row().text("property"))
                                            && track.row().points.size() == 5));
        });

        s.group("an edit made through the editor is in what it saves", g -> {
            g.step("add a light slot and make the sequence a second longer", ctx -> view(ctx)
                    .edit("es.sequence.edit.add_slot", () -> {
                        SequenceDocument document = view(ctx).state().document;
                        document.addSlot(SequenceBinding.Kind.LIGHT, "Fill");
                        document.setDuration(SequenceDemo.DURATION + 1f);
                    }));
            g.waitUntil("the new slot is a row", ctx -> view(ctx).timeline().rows().stream()
                            .anyMatch(row -> row instanceof SequenceTracks.Header header
                                    && header.slot() != null
                                    && "Fill".equals(header.slot().name)))
                    .check("and there is something to save", ctx -> view(ctx).isDirty());
            g.step("save", ctx -> {
                if (!view(ctx).saveDocument()) {
                    throw new IllegalStateException("the sequence could not be saved");
                }
            });
            // waited for: the library reads a file again when its next scan of the folder sees it changed
            g.check("⭐ the file holds the sequence as edited", ctx -> {
                // the file itself, and not the library's copy of it: that one is read again when the library next
                // scans the folder, which with no Resources panel showing sequences nobody asks it to
                Sequence saved = null;
                if (view(ctx).assetPath() instanceof FilePath path) {
                    try {
                        CompoundTag nbt = NbtFiles.read(path.file.toPath());
                        saved = nbt == null ? null : SequenceCodec.read(nbt.getCompound("data"));
                    } catch (Exception e) {
                        ctx.log("the saved file could not be read: " + e);
                    }
                }
                if (saved == null) {
                    return false;
                }
                // against the sequence it was made from and the three edits, not against what the editor itself
                // would write: what was not touched is to be what it was
                Sequence demo = SequenceDemo.build("", "");
                List<SequenceTrack> camera =
                        new ArrayList<>(demo.binding(SequenceDemo.CAMERA).tracks());
                camera.removeIf(track -> track instanceof LookAtTrack);
                boolean untouched = saved.tracks().equals(demo.tracks())
                        && demo.binding(SequenceDemo.ATTACKER).equals(saved.binding(SequenceDemo.ATTACKER))
                        && demo.binding(SequenceDemo.VICTIM).equals(saved.binding(SequenceDemo.VICTIM))
                        && demo.binding(SequenceDemo.LIGHT).equals(saved.binding(SequenceDemo.LIGHT));
                boolean edited = saved.binding("Fill") != null
                        && saved.binding("Fill").kind() == SequenceBinding.Kind.LIGHT
                        && saved.duration() == SequenceDemo.DURATION + 1f
                        && camera.equals(saved.binding(SequenceDemo.CAMERA).tracks());
                ctx.log("untouched " + untouched + ", edited " + edited);
                return untouched && edited && !view(ctx).isDirty();
            });
        });
        s.screenshot("sequence_editor_03_slot_added");

        s.group("what an effect section animates is curves in a row under the effects row", g -> {
            g.step("have the victim's effect grow one of its objects over the section", ctx -> {
                List<String> objects = FxPickers.objectNames(SequenceDemo.HIT_EFFECT);
                if (objects.isEmpty()) {
                    throw new IllegalStateException(SequenceDemo.HIT_EFFECT + " has no objects to animate");
                }
                ClipCurve grow = new ClipCurve("", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {1f, 2f});
                view(ctx).edit("es.sequence.edit.value", () -> {
                    SequenceDocument document = view(ctx).state().document;
                    effectSection(ctx)
                            .values
                            .put(
                                    SequenceRowTypes.DRIVES,
                                    List.of(new FxPropertyDrive(
                                            objects.get(0), FxProperties.SCALE, new ClipCurve[] {grow, grow, grow})));
                    document.touch();
                });
            });
            g.timeoutMs(20_000)
                    .waitUntil("⭐ the timeline has a row for it, under the effects row", ctx -> driveRow(ctx) != null)
                    .waitUntil("⭐ whose keys stand at the section's two ends, in the sequence's seconds", ctx -> {
                        FxDriveChannel x = driveChannel(ctx);
                        if (x == null || x.keyCount() != 2) {
                            return false;
                        }
                        SequenceDocument.Point section = effectSection(ctx);
                        ctx.log("keys at " + x.key(0).time() + " and "
                                + x.key(1).time() + " s");
                        return Math.abs(x.key(0).time() - section.time) < 1e-3f
                                && Math.abs(x.key(1).time() - (section.time + section.duration)) < 1e-3f;
                    });
            g.step("pick the section, and open the row's curves", ctx -> {
                var timeline = view(ctx).timeline();
                // the key picked earlier let go of: with two things picked, Details shows neither
                timeline.dropSelections();
                for (ClipTrack row : timeline.rows()) {
                    if (row instanceof SequenceTracks.TrackRow track && track.row().type == SequenceRowTypes.FX) {
                        float at = timeline.timeToScreenX(effectSection(ctx).time + 0.1f);
                        row.editor().selectInRange(timeline, row, timeline.stateOf(row), at - 3f, at + 3f, false);
                        timeline.inspectSelection();
                    }
                }
                timeline.stateOf(driveRow(ctx)).expanded = true;
                timeline.requestRebuild();
            });
            // the list is the one a montage's effect notify has, and is made when Details is, a tick after the pick
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ Details has the section's list of what it animates, with its add button",
                            ctx -> ctx.exists("#es_notify_drive_add"));
            g.step("move the x curve's last key to the middle of the section", ctx -> {
                FxDriveChannel x = driveChannel(ctx);
                SequenceDocument.Point section = effectSection(ctx);
                view(ctx).state().document.curveKeys().moveKey(x, x.key(1), section.time + section.duration / 2f);
            });
            g.check("⭐ the section's curve has it half-way through its length", ctx -> {
                FxPropertyDrive drive = (FxPropertyDrive)
                        SequenceRowTypes.drivesOf(effectSection(ctx)).get(0);
                float[] times = drive.channel(0).copyTimes();
                ctx.log("the curve's keys are at " + java.util.Arrays.toString(times) + " of the section");
                return times.length == 2 && Math.abs(times[1] - 0.5f) < 1e-3f;
            });
            g.check("⭐ and the sequence as it would be saved carries it", ctx -> {
                for (SequenceTrack track : view(ctx)
                        .state()
                        .document
                        .toSequence()
                        .binding(SequenceDemo.VICTIM)
                        .tracks()) {
                    if (track instanceof FxTrack effects) {
                        return effects.sections().size() == 1
                                && effects.sections().get(0).drives().size() == 1;
                    }
                }
                return false;
            });
        });

        s.group("the preview is the game: the sequence being edited plays in the level", g -> {
            g.step("hold the playhead before the blow and switch the preview on", ctx -> {
                view(ctx).state().setPlayhead(1.4f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000)
                    .waitUntil("⭐ this client is shown it, held where the playhead is", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        if (shown == null
                                || shown.status() != SequencePlayer.Status.PAUSED
                                || Math.abs(shown.time() - 1.4f) > 1e-3f) {
                            return false;
                        }
                        ctx.put(SHOWN_FIRST, shown.id());
                        return true;
                    })
                    .waitUntil("through the sequence's own camera", ctx -> SequenceEye.isHeld());
            g.step("drag the playhead", ctx -> view(ctx).state().setPlayhead(2.0f));
            g.timeoutMs(20_000).waitUntil("⭐ the game follows it", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 2.0f) < 1e-3f;
            });
            g.step("change the sequence under it", ctx -> view(ctx)
                    .edit(
                            "es.sequence.edit.duration",
                            () -> view(ctx).state().document.setDuration(SequenceDemo.DURATION + 2f)));
            g.timeoutMs(20_000).waitUntil("⭐ and it is shown again as changed, at the same moment", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null
                        && shown.id() != ctx.<Integer>get(SHOWN_FIRST)
                        && shown.sequence().duration() == SequenceDemo.DURATION + 2f
                        && Math.abs(shown.time() - 2.0f) < 1e-3f;
            });
            g.step("play it", ctx -> view(ctx).preview().play());
            g.timeoutMs(30_000)
                    .waitUntil(
                            "the playhead moves with the game",
                            ctx -> view(ctx).state().playhead() > 2.5f)
                    .waitUntil(
                            "⭐ and stops at the end when the game does",
                            ctx -> !view(ctx).state().isPlaying()
                                    && view(ctx).state().playhead() >= SequenceDemo.DURATION + 2f - 1e-3f);
        });

        s.group("free view is flown in the tab's picture, and a camera is keyed where it has flown to", g -> {
            g.step("back to a moment inside the shot", ctx -> view(ctx).state().setPlayhead(1.0f));
            g.timeoutMs(20_000).waitUntil("shown again, held there, through the sequence's camera", ctx -> {
                SequencePlayer shown = shown(ctx);
                if (shown == null || Math.abs(shown.time() - 1.0f) > 1e-3f || !SequenceEye.isHeld()) {
                    return false;
                }
                ctx.put(SHOT_AT, ctx.mc().gameRenderer.getMainCamera().getPosition());
                return true;
            });
            g.step("leave the shots", ctx -> view(ctx).preview().setFreeView(true));
            // not waited for: the flight takes over in the same step, with no frame of the player's own view between
            g.check("⭐ the sequence still shows, and the view is flown — from where the shot's camera stood", ctx -> {
                if (shown(ctx) == null
                        || SequenceEye.isHeld()
                        || !FreeCamera.active()
                        || !view(ctx).preview().isFlying()) {
                    return false;
                }
                double off = FreeCamera.position().distanceTo(ctx.<Vec3>get(SHOT_AT));
                ctx.log("the flight begins " + off + " from the shot's camera");
                return off < 0.01;
            });
            g.settleMs(300)
                    .check(
                            "and the shot, still playing held, does not take the view back from the flight",
                            ctx -> FreeCamera.active() && !SequenceEye.isHeld());
            // flown as the Game view's is, with what a hand would do: the right button held over the picture
            float[] at = new float[2];
            g.step("the right button down in the tab's picture", ctx -> {
                ctx.put(FLOWN_TO, FreeCamera.position());
                ctx.put(TURNED, new float[] {FreeCamera.yaw(), FreeCamera.pitch()});
                ctx.put(GIZMO, sceneGizmo(ctx));
                var bounds = ElementBounds.of(ctx.el("#" + SequenceScenePanel.ID + "_frame")
                        .as(com.lowdragmc.lowdraglib2.gui.ui.UIElement.class));
                at[0] = bounds.centerX();
                at[1] = bounds.centerY();
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_RIGHT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(at[0] + 1, at[1], Keys.MOUSE_RIGHT));
            g.step("on to twenty-five pixels right and fifteen down", ctx -> ctx.input()
                    .dragTo(at[0] + 25, at[1] + 15, Keys.MOUSE_RIGHT));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ turned right and down by as many degrees", ctx -> {
                        float[] was = ctx.get(TURNED);
                        return SequenceScenePanel.isCameraMoving()
                                && Math.abs(Mth.wrapDegrees(FreeCamera.yaw() - was[0] - 25)) < 1.5f
                                && Math.abs(FreeCamera.pitch() - was[1] - 15) < 1.5f;
                    })
                    .step("hold W", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_W, 0))
                    .waitUntil("⭐ flown where it looks", ctx -> {
                        Vec3 moved = FreeCamera.position().subtract(ctx.<Vec3>get(FLOWN_TO));
                        return moved.length() > 1.0
                                && moved.normalize()
                                                .dot(Vec3.directionFromRotation(FreeCamera.pitch(), FreeCamera.yaw()))
                                        > 0.99;
                    })
                    .step("let go of W; note where it is; hold E", ctx -> {
                        ctx.input().keyUp(GLFW.GLFW_KEY_W, 0);
                        ctx.put(FLOWN_TO, FreeCamera.position());
                        ctx.input().keyDown(GLFW.GLFW_KEY_E, 0);
                    })
                    .waitUntil("flown up", ctx -> FreeCamera.position().y > ctx.<Vec3>get(FLOWN_TO).y + 0.5)
                    .check(
                            "⭐ and E was the camera's, not the editor's: the Scene's gizmo is the tool it was",
                            ctx -> sceneGizmo(ctx) == ctx.<TransformGizmo.Mode>get(GIZMO))
                    .step("let go of E, and of the right button", ctx -> {
                        ctx.input().keyUp(GLFW.GLFW_KEY_E, 0);
                        ctx.input().mouseUp(at[0] + 25, at[1] + 15, Keys.MOUSE_RIGHT);
                    })
                    .waitUntil("flying no more", ctx -> !SequenceScenePanel.isCameraMoving());
            g.step("note where the view has got to, and how it looks", ctx -> {
                ctx.put(FLOWN_TO, FreeCamera.position());
                ctx.put(TURNED, new float[] {FreeCamera.yaw(), FreeCamera.pitch()});
            });
            g.step("key the camera's slot here, with the button its header has", ctx -> {
                SequenceDocument.Slot camera = view(ctx).state().document.slot(SequenceDemo.CAMERA);
                SequenceHeaderEditor.keyFromView(view(ctx).timeline(), camera);
            });
            g.check("⭐ its position has a key at the playhead that is where the view has flown to", ctx -> {
                SequenceDocument.Row position = view(ctx).state().document.slot(SequenceDemo.CAMERA).rows.stream()
                        .filter(row -> row.type == SequenceRowTypes.TRANSFORM)
                        .findFirst()
                        .orElseThrow()
                        .children
                        .get(0);
                SequencePlayer shown = shown(ctx);
                for (SequenceDocument.Point point : position.points) {
                    if (Math.abs(point.time - 1.0f) < 1e-3f && shown != null) {
                        var keyed = shown.origin().toLevel(point.number("x"), point.number("y"), point.number("z"));
                        double off = keyed.distanceTo(ctx.<Vec3>get(FLOWN_TO));
                        ctx.log("keyed " + off + " from where the view is");
                        return off < 0.01;
                    }
                }
                return false;
            });
            g.step("and back to the shots", ctx -> view(ctx).preview().setFreeView(false));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the sequence is shown again as keyed, through its camera — where the view was flown to,"
                                    + " looking as it looked",
                            ctx -> {
                                SequencePlayer shown = shown(ctx);
                                var camera = ctx.mc().gameRenderer.getMainCamera();
                                float[] looked = ctx.get(TURNED);
                                if (shown == null || !SequenceEye.isHeld() || FreeCamera.active()) {
                                    return false;
                                }
                                double off = camera.getPosition().distanceTo(ctx.<Vec3>get(FLOWN_TO));
                                float yawOff = Math.abs(Mth.wrapDegrees(camera.getYRot() - looked[0]));
                                float pitchOff = Math.abs(camera.getXRot() - looked[1]);
                                ctx.log("the shot is " + off + " from the flight, turned " + yawOff + " and " + pitchOff
                                        + " degrees from it");
                                return off < 0.05 && yawOff < 0.5f && pitchOff < 0.5f;
                            });
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000)
                    .waitUntil("nothing is shown any more", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });
        s.screenshot("sequence_editor_04_after_preview");

        s.group("a role is previewed with a body of the level, picked in the picture", g -> {
            g.step("preview again, inside the shot", ctx -> {
                view(ctx).state().setPlayhead(1.0f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("held there, through the sequence's camera", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 1.0f) < 1e-3f && SequenceEye.isHeld();
            });
            g.teardown("take the armour stand away", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                Integer id = ctx.get(STAND);
                if (server != null && id != null) {
                    server.execute(() -> server.getAllLevels().forEach(level -> {
                        if (level.getEntity(id) instanceof ArmorStand stand) {
                            stand.discard();
                        }
                    }));
                }
            });
            // wherever the shot looks by now: the groups before this one have keyed its camera elsewhere
            g.timeoutMs(10_000).waitUntil("find the ground the shot looks at", ctx -> {
                Vec3 met = GameSelection.dropAt(0.5, 0.7);
                if (met == null) {
                    return false;
                }
                // a point half a block off the face the ray met: the top of the ground is under it
                ctx.put(STAGE, new Vec3(met.x, Math.floor(met.y), met.z));
                return true;
            });
            // an armour stand: a body that stays where it is put, and the only one of its kind about
            g.server("a body stands there", sc -> {
                Vec3 at = sc.get(STAGE);
                ArmorStand stand = EntityType.ARMOR_STAND.create(sc.level());
                stand.moveTo(at.x, at.y, at.z, 0f, 0f);
                sc.level().addFreshEntity(stand);
                sc.put(STAND, stand.getId());
                sc.put(STOOD_AT, stand.position());
            });
            g.timeoutMs(20_000).waitUntil("this client has it, and it is in the picture", ctx -> {
                ArmorStand stand = stand(ctx);
                double[] at = stand == null ? null : GameSelection.toPicture(middleOf(stand));
                return at != null && at[0] > 0.05 && at[0] < 0.95 && at[1] > 0.05 && at[1] < 0.95;
            });
            // half the tab is the picture: the victim's slot is rows below what the timeline's pane shows
            g.step("fold every group, so that the slots' headers are all on the screen", ctx -> {
                var timeline = view(ctx).timeline();
                for (ClipTrack row : timeline.rows()) {
                    if (row instanceof SequenceTracks.Header) {
                        timeline.stateOf(row).expanded = false;
                    }
                }
                timeline.requestRebuild();
            });
            g.timeoutMs(10_000).waitUntil("the victim's header is in the timeline's pane", ctx -> {
                String id = "#" + headerId(ctx, "_cast_", SequenceDemo.VICTIM);
                if (!ctx.exists(id)) {
                    return false;
                }
                var button = ElementBounds.of(ctx.el(id).as(UIElement.class));
                var pane = ElementBounds.of(view(ctx).timeline());
                return button.centerY() > pane.y() && button.centerY() < pane.y() + pane.height();
            });
            EsUiTest.clickPoint(g, "the pointer button on the victim's slot", ctx -> {
                var bounds = ElementBounds.of(ctx.el("#" + headerId(ctx, "_cast_", SequenceDemo.VICTIM))
                        .as(UIElement.class));
                return new float[] {bounds.centerX(), bounds.centerY()};
            });
            g.waitUntil(
                    "⭐ a body is being picked for the victim",
                    ctx -> view(ctx).preview().casting() == victim(ctx));
            EsUiTest.hoverPoint(g, "over the armour stand in the picture", ctx -> inPicture(ctx, stand(ctx)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the level boxes what a click would pick",
                            ctx -> SequenceScenePanel.castTarget() == stand(ctx))
                    .waitUntil("and the picture says so", ctx -> EsUiTest.textOf(
                                    ctx.el("#" + SequenceScenePanel.ID + "_status")
                                            .as(UIElement.class))
                            .contains(stand(ctx).getDisplayName().getString()));
            g.settleMs(300).screenshot("sequence_editor_05_picking_a_body");
            EsUiTest.clickPoint(g, "click it", ctx -> inPicture(ctx, stand(ctx)));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the victim is cast with it, and nothing is being picked any more",
                            ctx -> view(ctx).preview().isCast(victim(ctx))
                                    && view(ctx).preview().casting() == null)
                    .waitUntil("⭐ the server shows the sequence again, on that body", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return shown != null
                                && shown.entity(SequenceDemo.VICTIM) == stand(ctx)
                                && SequencePreviews.castShown().contains(victim(ctx).id)
                                && !view(ctx).preview().isCastMissing(victim(ctx));
                    })
                    .waitUntil("⭐ which the sequence has moved onto its mark", ctx -> {
                        double moved = stand(ctx).position().distanceTo(ctx.<Vec3>get(STOOD_AT));
                        ctx.log("the armour stand is " + moved + " from where it stood");
                        return moved > 0.3;
                    })
                    .waitUntil("⭐ and the slot's header names it", ctx -> EsUiTest.textOf(
                                    ctx.el("#" + headerId(ctx, "_group_header_", SequenceDemo.VICTIM))
                                            .as(UIElement.class))
                            .contains(stand(ctx).getDisplayName().getString()));
            g.step(
                    "pick the victim's slot, for its Details",
                    ctx -> view(ctx).timeline().selectTrack(header(ctx, SequenceDemo.VICTIM)));
            g.waitUntil(
                    "Details says who it is previewed with, and offers the stand-in back",
                    ctx -> ctx.exists("#es_sequence_slot_cast")
                            && shownAt(ctx, "#es_sequence_slot_cast_clear") != null);
            g.settleMs(300).screenshot("sequence_editor_06_cast");
            // by where it is, not by what it is: pressed, the button is gone before the harness lets go of it
            EsUiTest.clickPoint(g, "Use the Stand-In", ctx -> shownAt(ctx, "#es_sequence_slot_cast_clear"));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ cast no more", ctx -> !view(ctx).preview().isCast(victim(ctx)))
                    .waitUntil("the server shows the sequence again, with nobody in the slot", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return shown != null
                                && shown.entity(SequenceDemo.VICTIM) == null
                                && SequencePreviews.castShown().isEmpty();
                    })
                    .waitUntil(
                            "⭐ and the body is back where it stood",
                            ctx -> stand(ctx).position().distanceTo(ctx.<Vec3>get(STOOD_AT)) < 0.05)
                    .waitUntil(
                            "and Details no longer offers the stand-in",
                            ctx -> shownAt(ctx, "#es_sequence_slot_cast_clear") == null);
            EsUiTest.clickPoint(g, "Pick in the Picture", ctx -> shownAt(ctx, "#es_sequence_slot_cast_pick"));
            g.waitUntil(
                            "picking again, from Details",
                            ctx -> view(ctx).preview().casting() == victim(ctx))
                    .step("Esc", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_ESCAPE, 0))
                    .step("let go of Esc", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_ESCAPE, 0))
                    .waitUntil(
                            "⭐ Esc gives the picking up, and the editor is still there",
                            ctx -> view(ctx).preview().casting() == null && ctx.exists("#es_sequence_view"));
            EsUiTest.clickPoint(g, "Pick in the Picture again", ctx -> shownAt(ctx, "#es_sequence_slot_cast_pick"));
            g.waitUntil("picking once more", ctx -> view(ctx).preview().casting() == victim(ctx));
            EsUiTest.clickPoint(g, "click the armour stand", ctx -> inPicture(ctx, stand(ctx)));
            g.timeoutMs(20_000).waitUntil("cast again, and moved onto the mark", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null
                        && shown.entity(SequenceDemo.VICTIM) == stand(ctx)
                        && stand(ctx).position().distanceTo(ctx.<Vec3>get(STOOD_AT)) > 0.3;
            });
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000)
                    .waitUntil("nothing is shown any more", ctx -> shown(ctx) == null && !SequenceEye.isHeld())
                    .waitUntil(
                            "⭐ and the body is back where it stood, the preview over",
                            ctx -> stand(ctx).position().distanceTo(ctx.<Vec3>get(STOOD_AT)) < 0.05)
                    .check(
                            "the tab remembers who was cast, for the next preview",
                            ctx -> view(ctx).preview().isCast(victim(ctx)));
            g.server("take the armour stand away", sc -> {
                Integer id = sc.get(STAND);
                if (sc.level().getEntity(id) instanceof ArmorStand stand) {
                    stand.discard();
                }
            });
            g.timeoutMs(20_000).waitUntil("gone here too", ctx -> stand(ctx) == null);
        });

        s.group("in free view the sequence is drawn in the level, and a slot is moved there by its handles", g -> {
            g.teardown("take the stand-in's prefab back out", ctx -> PrefabLoader.fileFor(STAND_IN)
                    .delete());
            // the example's dummy, so that the two roles are bodies to look at and to see moved
            g.step("give the two roles a prefab to be previewed with", ctx -> {
                if (!PrefabLoader.write(STAND_IN, SequenceExample.look("StandIn"))) {
                    throw new IllegalStateException("could not write the stand-in's prefab");
                }
                view(ctx).edit("es.sequence.edit.slot", () -> {
                    var document = view(ctx).state().document;
                    document.slot(SequenceDemo.ATTACKER).prefab = STAND_IN.toString();
                    document.slot(SequenceDemo.VICTIM).prefab = STAND_IN.toString();
                    document.touch();
                });
            });
            g.step("preview again, inside the shot", ctx -> {
                view(ctx).state().setPlayhead(1.0f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000)
                    .waitUntil("held there, through the sequence's camera", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return shown != null && Math.abs(shown.time() - 1.0f) < 1e-3f && SequenceEye.isHeld();
                    })
                    .waitUntil(
                            "⭐ with a body standing in for the attacker, and nobody missing",
                            ctx -> shown(ctx).entity(SequenceDemo.ATTACKER) != null
                                    && view(ctx).preview().rolesWithNobody().isEmpty());
            g.step("into free view, looking at the stage from its side and above", ctx -> {
                view(ctx).preview().setFreeView(true);
                var origin = shown(ctx).origin();
                Vec3 from = origin.toLevel(4.5f, 2.6f, 0.8f);
                Vec3 to = origin.toLevel(0f, 0.6f, 0.8f).subtract(from);
                FreeCamera.put(from, (float) Math.toDegrees(Math.atan2(-to.x, to.z)), (float)
                        -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z))));
                ctx.put(SHOWN_FIRST, shown(ctx).id());
            });
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the slots' paths and their keys are the level's to draw", ctx -> {
                        int[] drawn = scene(ctx).drawnForTests();
                        ctx.log(drawn[0] + " paths, " + drawn[1] + " keys");
                        return drawn[0] >= 2 && drawn[1] >= 6;
                    })
                    // the camera's, picked so that it is drawn in its full colour: the others are drawn fainter
                    .step("pick the camera in the timeline", ctx -> view(ctx)
                            .timeline()
                            .selectSlot(view(ctx).state().document.slot(SequenceDemo.CAMERA)))
                    .waitUntil("⭐ and are in the picture: the camera's path and frame, in its colour", ctx -> {
                        int pixels = EsUiTest.countPixels(
                                ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class), 0xFFE8C840, 24);
                        ctx.log(pixels + " pixels of the camera's path");
                        return pixels > 40;
                    })
                    .waitUntil(
                            "and the two tools of the handles are offered",
                            ctx -> shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_translate") != null
                                    && shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_rotate") != null);
            g.step("pick the attacker in the timeline", ctx -> view(ctx)
                    .timeline()
                    .selectSlot(view(ctx).state().document.slot(SequenceDemo.ATTACKER)));
            g.timeoutMs(10_000).waitUntil("⭐ the handles are on it, in the picture", ctx -> {
                var handled = scene(ctx).handledForTests();
                return handled != null
                        && handled.name.equals(SequenceDemo.ATTACKER)
                        && scene(ctx).arrowForTests(0, 0.7) != null
                        && scene(ctx).arrowForTests(0, 0.9) != null;
            });
            g.settleMs(400).screenshot("sequence_editor_07_paths_and_handles");
            // moved as a hand moves it: the arrow pressed and dragged along the way it points on the screen
            float[] at = new float[4];
            g.step("press the arrow", ctx -> {
                float[] near = scene(ctx).arrowForTests(0, 0.7);
                float[] far = scene(ctx).arrowForTests(0, 0.9);
                float length = (float) Math.hypot(far[0] - near[0], far[1] - near[1]);
                at[0] = near[0];
                at[1] = near[1];
                at[2] = (far[0] - near[0]) / length;
                at[3] = (far[1] - near[1]) / length;
                ctx.put(KEYS_WAS, positionKeys(ctx).size());
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(at[0] + at[2], at[1] + at[3], Keys.MOUSE_LEFT));
            g.step("forty pixels along it", ctx -> ctx.input()
                    .dragTo(at[0] + at[2] * 40, at[1] + at[3] * 40, Keys.MOUSE_LEFT));
            g.step("let go", ctx -> ctx.input().mouseUp(at[0] + at[2] * 40, at[1] + at[3] * 40, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the attacker has a key at the playhead, away from where it stood", ctx -> {
                        SequenceDocument.Point key = positionKeyAt(ctx, 1.0f);
                        if (key != null) {
                            ctx.log("keyed at " + key.number("x") + ", " + key.number("y") + ", " + key.number("z"));
                        }
                        return key != null
                                && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS) + 1
                                && Math.abs(key.number("x")) > 0.1f
                                && Math.abs(key.number("y")) < 1e-3f
                                && Math.abs(key.number("z")) < 1e-3f;
                    })
                    .waitUntil("⭐ and the body in the level is where it was dragged to", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceDocument.Point key = positionKeyAt(ctx, 1.0f);
                        var body = shown == null ? null : shown.entity(SequenceDemo.ATTACKER);
                        if (shown == null
                                || key == null
                                || body == null
                                || shown.id() == ctx.<Integer>get(SHOWN_FIRST)) {
                            return false;
                        }
                        double off = body.position().distanceTo(shown.origin().toLevel(key.number("x"), 0f, 0f));
                        ctx.log("the attacker's body is " + off + " from where its key has it");
                        return off < 0.05;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "⭐ one step of History takes the whole drag back",
                            ctx -> positionKeyAt(ctx, 1.0f) == null
                                    && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS));
            // a drag given up with the right button is as if it had not been: no key, and nothing to undo
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the handles are on the attacker still: an undo makes its slot afresh, and it is the slot picked",
                            ctx -> {
                                var handled = scene(ctx).handledForTests();
                                return handled != null
                                        && handled.name.equals(SequenceDemo.ATTACKER)
                                        && scene(ctx).arrowForTests(0, 0.7) != null
                                        && scene(ctx).arrowForTests(0, 0.9) != null;
                            });
            g.step("press the arrow again", ctx -> {
                float[] near = scene(ctx).arrowForTests(0, 0.7);
                float[] far = scene(ctx).arrowForTests(0, 0.9);
                float length = (float) Math.hypot(far[0] - near[0], far[1] - near[1]);
                at[0] = near[0];
                at[1] = near[1];
                at[2] = (far[0] - near[0]) / length;
                at[3] = (far[1] - near[1]) / length;
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(at[0] + at[2], at[1] + at[3], Keys.MOUSE_LEFT));
            g.step("thirty pixels along it", ctx -> ctx.input()
                    .dragTo(at[0] + at[2] * 30, at[1] + at[3] * 30, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000).waitUntil("keyed where it is dragged to, while it is dragged", ctx -> {
                SequenceDocument.Point key = positionKeyAt(ctx, 1.0f);
                return key != null && Math.abs(key.number("x")) > 0.1f;
            });
            g.step("the right button", ctx -> {
                ctx.input().mouseDown(at[0] + at[2] * 30, at[1] + at[3] * 30, Keys.MOUSE_RIGHT);
                ctx.input().mouseUp(at[0] + at[2] * 30, at[1] + at[3] * 30, Keys.MOUSE_RIGHT);
            });
            g.step("let go", ctx -> ctx.input().mouseUp(at[0] + at[2] * 30, at[1] + at[3] * 30, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the drag is given up: no key at the playhead, the sequence as it was",
                            ctx -> positionKeyAt(ctx, 1.0f) == null
                                    && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS))
                    .waitUntil("and the handles are on the attacker still", ctx -> {
                        var handled = scene(ctx).handledForTests();
                        return handled != null && handled.name.equals(SequenceDemo.ATTACKER);
                    });
            // and turned, with the other tool: the ring about up, dragged a little way round
            EsUiTest.clickPoint(g, "the Turn tool", ctx -> shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_rotate"));
            g.timeoutMs(10_000).waitUntil("the ring about up is on the attacker, in the picture", ctx -> {
                var handled = scene(ctx).handledForTests();
                return handled != null
                        && handled.name.equals(SequenceDemo.ATTACKER)
                        && scene(ctx).ringForTests(1, 20) != null
                        && scene(ctx).ringForTests(1, 55) != null;
            });
            float[] ring = new float[4];
            g.step("press the ring", ctx -> {
                float[] from = scene(ctx).ringForTests(1, 20);
                float[] to = scene(ctx).ringForTests(1, 55);
                System.arraycopy(from, 0, ring, 0, 2);
                System.arraycopy(to, 0, ring, 2, 2);
                ctx.put(SHOWN_FIRST, shown(ctx).id());
                ctx.input().moveTo(ring[0], ring[1]);
                ctx.input().mouseDown(ring[0], ring[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input()
                    .dragTo(
                            ring[0] + Math.signum(ring[2] - ring[0]),
                            ring[1] + Math.signum(ring[3] - ring[1]),
                            Keys.MOUSE_LEFT));
            g.step("round it", ctx -> ctx.input().dragTo(ring[2], ring[3], Keys.MOUSE_LEFT));
            g.step("let go", ctx -> ctx.input().mouseUp(ring[2], ring[3], Keys.MOUSE_LEFT));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the attacker's facing has a key at the playhead, turned", ctx -> {
                        SequenceDocument.Point key = facingKeyAt(ctx, 1.0f);
                        if (key != null) {
                            ctx.log("turned to " + key.number("yaw") + ", tipped to " + key.number("pitch"));
                        }
                        return key != null
                                && Math.abs(key.number("yaw")) > 8f
                                && Math.abs(key.number("pitch")) < 1e-3f
                                && positionKeyAt(ctx, 1.0f) == null;
                    })
                    .waitUntil("⭐ and the body in the level faces that way", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceDocument.Point key = facingKeyAt(ctx, 1.0f);
                        var body = shown == null ? null : shown.entity(SequenceDemo.ATTACKER);
                        if (shown == null
                                || key == null
                                || body == null
                                || shown.id() == ctx.<Integer>get(SHOWN_FIRST)) {
                            return false;
                        }
                        float off = Mth.degreesDifferenceAbs(
                                body.getYRot(), shown.origin().yaw() + key.number("yaw"));
                        ctx.log("the attacker's body faces " + off + " degrees off its key");
                        return off < 3f;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("and an undo takes the turn back", ctx -> facingKeyAt(ctx, 1.0f) == null);
            EsUiTest.clickPoint(
                    g, "the Move tool again", ctx -> shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_translate"));
            // a key picked in the picture: its slot is picked, and the playhead goes to it
            g.step("pick the camera, so that the attacker is not the slot picked", ctx -> view(ctx)
                    .timeline()
                    .selectSlot(view(ctx).state().document.slot(SequenceDemo.CAMERA)));
            EsUiTest.clickPoint(g, "the mark of the attacker's key at the lunge", ctx -> {
                float[] mark = scene(ctx)
                        .markForTests(view(ctx).state().document.slot(SequenceDemo.ATTACKER), SequenceDemo.KILL_TIME);
                if (mark == null) {
                    throw new IllegalStateException("the lunge's key is not in the picture");
                }
                return mark;
            });
            g.timeoutMs(10_000).waitUntil("⭐ the playhead is at that key, and the attacker is the slot picked", ctx -> {
                var picked = view(ctx).timeline().selectedSlot();
                return Math.abs(view(ctx).state().playhead() - SequenceDemo.KILL_TIME) < 1e-3f
                        && picked != null
                        && picked.name.equals(SequenceDemo.ATTACKER);
            });
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "nothing is shown, and nothing of it is drawn in the level any more",
                            ctx -> shown(ctx) == null
                                    && !FreeCamera.active()
                                    && scene(ctx).drawnForTests()[0] == 0);
        });

        s.group("what the game looked through before a flight is what it looks through after", g -> {
            g.step("the player's own perspective: from behind", ctx -> {
                ctx.put(PERSPECTIVE, ctx.mc().options.getCameraType());
                ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            g.teardown("the perspective as it was", ctx -> {
                CameraType before = ctx.get(PERSPECTIVE);
                if (before != null) {
                    ctx.mc().options.setCameraType(before);
                }
            });
            g.step("preview again, inside the shot", ctx -> {
                view(ctx).state().setPlayhead(1.0f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("held there, through the sequence's camera", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 1.0f) < 1e-3f && SequenceEye.isHeld();
            });
            g.step("into free view", ctx -> view(ctx).preview().setFreeView(true));
            g.check("flown", ctx -> view(ctx).preview().isFlying());
            g.step(
                    "switch the preview off from the flight",
                    ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ nothing is shown, the flight is over, and the game looks through the player from behind again",
                            ctx -> shown(ctx) == null
                                    && !SequenceEye.isHeld()
                                    && !FreeCamera.active()
                                    && ctx.mc().getCameraEntity() == ctx.mc().player
                                    && ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK);
        });
    }

    /** The tool the Scene's gizmo is on, which the editor's bare keys change. */
    private static TransformGizmo.Mode sceneGizmo(TestContext ctx) {
        return EsUiTest.editor(ctx).sceneView.sceneEditor.getTransformGizmo().getMode();
    }

    private static SequenceEditorView view(TestContext ctx) {
        return ctx.el("#es_sequence_view").as(SequenceEditorView.class);
    }

    @Nullable
    private static SequenceDocument.Row row(TestContext ctx, Object type) {
        for (SequenceDocument.Row row : view(ctx).state().document.allRows()) {
            if (row.type == type) {
                return row;
            }
        }
        return null;
    }

    /** The demo's one effect section: on the victim, at the blow. */
    private static SequenceDocument.Point effectSection(TestContext ctx) {
        for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceDemo.VICTIM).rows) {
            if (row.type == SequenceRowTypes.FX) {
                return row.points.get(0);
            }
        }
        throw new IllegalStateException("the demo's victim has no effects row");
    }

    /** The timeline's row for what the effect section animates; null while there is none. */
    @Nullable
    private static SequenceTracks.DriveRow driveRow(TestContext ctx) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.DriveRow drive) {
                return drive;
            }
        }
        return null;
    }

    /** The x curve of that row as the timeline edits it; null while there is no such row. */
    @Nullable
    private static FxDriveChannel driveChannel(TestContext ctx) {
        SequenceTracks.DriveRow row = driveRow(ctx);
        List<FxDriveChannel> channels = row == null
                ? List.of()
                : SequenceDriveRowEditor.channelsOf(view(ctx).state().document, row);
        return channels.isEmpty() ? null : channels.get(0);
    }

    private static SequenceDocument.Slot victim(TestContext ctx) {
        return view(ctx).state().document.slot(SequenceDemo.VICTIM);
    }

    /** The timeline's header row of the slot called {@code slot}. */
    private static ClipTrack header(TestContext ctx, @Nullable String slot) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.Header header
                    && (slot == null
                            ? header.slot() == null
                            : header.slot() != null && header.slot().name.equals(slot))) {
                return row;
            }
        }
        throw new IllegalStateException("the timeline has no header for " + slot);
    }

    private static SequenceScenePanel scene(TestContext ctx) {
        return ctx.el("#" + SequenceScenePanel.ID).as(SequenceScenePanel.class);
    }

    /** The keys of the attacker's position, as the document has them. */
    private static List<SequenceDocument.Point> positionKeys(TestContext ctx) {
        SequenceDocument.Row transform =
                SequenceDocument.transform(view(ctx).state().document.slot(SequenceDemo.ATTACKER));
        return transform == null ? List.of() : transform.children.get(0).points;
    }

    /** The attacker's facing key at {@code time}; null with none there. */
    @Nullable
    private static SequenceDocument.Point facingKeyAt(TestContext ctx, float time) {
        SequenceDocument.Row transform =
                SequenceDocument.transform(view(ctx).state().document.slot(SequenceDemo.ATTACKER));
        for (SequenceDocument.Point point :
                transform == null ? List.<SequenceDocument.Point>of() : transform.children.get(1).points) {
            if (Math.abs(point.time - time) < 1e-3f) {
                return point;
            }
        }
        return null;
    }

    /** The attacker's position key at {@code time}; null with none there. */
    @Nullable
    private static SequenceDocument.Point positionKeyAt(TestContext ctx, float time) {
        for (SequenceDocument.Point point : positionKeys(ctx)) {
            if (Math.abs(point.time - time) < 1e-3f) {
                return point;
            }
        }
        return null;
    }

    /** The attacker's row of position keys, as the timeline lists it; null while it is not on the screen. */
    @Nullable
    private static SequenceTracks.TrackRow keysRow(TestContext ctx) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.TrackRow track
                    && track.row().type == SequenceRowTypes.POSITION
                    && track.slot() != null
                    && track.slot().name.equals(SequenceDemo.ATTACKER)) {
                return track;
            }
        }
        return null;
    }

    /** The row of curves under it; null while that is not on the screen. */
    @Nullable
    private static SequenceTracks.CurveRow curvesRow(TestContext ctx) {
        SequenceTracks.TrackRow keys = keysRow(ctx);
        SequenceTracks.CurveRow curves = keys == null ? null : keys.curves();
        return curves != null && view(ctx).timeline().rows().contains(curves) ? curves : null;
    }

    /** The id of something the curve box of a row of curves has: the box ({@code _curve_box_}), a key. */
    private static String curveId(TestContext ctx, String what, SequenceTracks.CurveRow curves) {
        return view(ctx).timeline().idPrefix() + what + ClipTimelineContext.safeKey(curves);
    }

    /** The id of something a slot's header row has: its label ({@code _group_header_}), its buttons. */
    private static String headerId(TestContext ctx, String what, String slot) {
        return view(ctx).timeline().idPrefix() + what + ClipTimelineContext.safeKey(header(ctx, slot));
    }

    /** The middle of the element {@code selector} names, when it is laid out and shown; null when it is not. */
    private static float @Nullable [] shownAt(TestContext ctx, String selector) {
        if (!ctx.exists(selector)) {
            return null;
        }
        UIElement element = ctx.el(selector).as(UIElement.class);
        var bounds = ElementBounds.of(element);
        return bounds.isEmpty() || !element.isDisplayed() ? null : new float[] {bounds.centerX(), bounds.centerY()};
    }

    /** The one armour stand this client sees; null with none. */
    @Nullable
    private static ArmorStand stand(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof ArmorStand stand) {
                return stand;
            }
        }
        return null;
    }

    private static Vec3 middleOf(ArmorStand stand) {
        return stand.position().add(0, stand.getBbHeight() / 2, 0);
    }

    /** Where the middle of {@code stand} is on the screen, in the tab's picture. */
    private static float[] inPicture(TestContext ctx, ArmorStand stand) {
        float[] picture = GamePicture.within(
                ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class));
        double[] at = GameSelection.toPicture(middleOf(stand));
        if (picture == null || at == null) {
            throw new IllegalStateException("the armour stand is not in the picture");
        }
        return new float[] {(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
    }

    /** What the server is showing this client's editor, as this client has it; null for nothing. */
    @Nullable
    private static SequencePlayer shown(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        SequencePlayer shown = Sequences.byId(ctx.mc().level, SequencePreviews.showing());
        return shown == null || shown.isFinished() ? null : shown;
    }
}
