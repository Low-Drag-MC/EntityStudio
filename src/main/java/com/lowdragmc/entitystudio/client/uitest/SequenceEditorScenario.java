package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.FxDriveChannel;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDriveRowEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceHeaderEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceTracks;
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
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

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
    private static final String PATH = "es.sequence_editor_path";
    private static final String ROWS_BEFORE = "es.sequence_editor_rows_before";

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
        s.screenshot("sequence_editor_01_opened");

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
            g.step("fold the other slots away, which brings the victim's rows into view", ctx -> {
                var timeline = view(ctx).timeline();
                for (ClipTrack row : timeline.rows()) {
                    if (row instanceof SequenceTracks.Header header
                            && (header.slot() == null || !SequenceDemo.VICTIM.equals(header.slot().name))) {
                        timeline.stateOf(row).expanded = false;
                    }
                }
                timeline.requestRebuild();
            });
            g.settleMs(400).step("pick the section, and open the row's curves", ctx -> {
                var timeline = view(ctx).timeline();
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
            g.settleMs(600).screenshot("sequence_editor_03b_effect_curves");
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

        s.group("a camera is keyed from where the author stands", g -> {
            g.step("back to a moment inside the shot", ctx -> view(ctx).state().setPlayhead(1.0f));
            g.timeoutMs(20_000).waitUntil("shown again, held there, through the sequence's camera", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 1.0f) < 1e-3f && SequenceEye.isHeld();
            });
            g.step("take the view back", ctx -> view(ctx).preview().setFreeView(true));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the sequence still shows, and the view is the player's own",
                            ctx -> shown(ctx) != null
                                    && !SequenceEye.isHeld()
                                    && ctx.mc().getCameraEntity() == ctx.mc().player);
            g.step("key the camera's slot here, with the button its header has", ctx -> {
                SequenceDocument.Slot camera = view(ctx).state().document.slot(SequenceDemo.CAMERA);
                SequenceHeaderEditor.keyFromView(view(ctx).timeline(), camera);
            });
            g.check("⭐ its position has a key at the playhead that is where the player's eyes are", ctx -> {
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
                        double off = keyed.distanceTo(ctx.mc().player.getEyePosition());
                        ctx.log("keyed " + off + " from the player's eyes");
                        return off < 0.01;
                    }
                }
                return false;
            });
            g.step("and back to the shots", ctx -> view(ctx).preview().setFreeView(false));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the sequence is shown again as keyed, through its camera — which is now at the player's eyes",
                            ctx -> {
                                SequencePlayer shown = shown(ctx);
                                return shown != null
                                        && SequenceEye.isHeld()
                                        && ctx.mc()
                                                        .gameRenderer
                                                        .getMainCamera()
                                                        .getPosition()
                                                        .distanceTo(
                                                                ctx.mc().player.getEyePosition())
                                                < 0.05;
                            });
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000)
                    .waitUntil("nothing is shown any more", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });
        s.screenshot("sequence_editor_04_after_preview");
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
