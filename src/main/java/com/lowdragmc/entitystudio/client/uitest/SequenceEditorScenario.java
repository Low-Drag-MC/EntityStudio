package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ShakeFunctions;
import com.lowdragmc.entitystudio.client.camera.ViewOverlays;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.dev.SequenceDemo;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.clip.FxDriveChannel;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDriveRowEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceHeaderEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceScenePanel;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceTracks;
import com.lowdragmc.entitystudio.gui.editor.simulation.GamePicture;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCamera;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.TagConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceContainer;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.configurator.NumberFunctionConfigurator;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.ECBCurves;
import com.lowdragmc.photon.gui.editor.resource.RenderGraphResource;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * The sequence editor (doc 69): a sequence opens as a tab with its slots and tracks as timeline rows, edits made in
 * the editor reach the saved sequence, and the level preview follows the playhead and restarts when the sequence
 * changes.
 *
 * <p>The document model is {@code SequenceDocumentTest}'s; here it is the window and the game following the editor.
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
    /** The example's dummy without its script, to preview the roles with. */
    private static final ResourceLocation STAND_IN = PrefabLoader.defaultId("ui_test_sequence_stand_in");
    /** A body with two lamps on its head: what a role's components are listed from. */
    private static final ResourceLocation LAMPS = PrefabLoader.defaultId("ui_test_sequence_lamps");

    private static final String KEY_WAS = "es.sequence_editor_key_was";
    private static final String WHEEL_WAS = "es.sequence_editor_wheel_was";
    private static final String STEP_WAS = "es.sequence_editor_step_was";
    private static final String VIEW_WAS = "es.sequence_editor_view_was";
    private static final String KEYS_WAS = "es.sequence_editor_keys_was";
    private static final String PIXELS_BEFORE = "es.sequence_editor_pixels_before";
    private static final String NUMBERS_WERE = "es.sequence_editor_numbers_were";
    private static final String STAND = "es.sequence_editor_stand";
    private static final String STAGE = "es.sequence_editor_stage";
    private static final String STOOD_AT = "es.sequence_editor_stood_at";
    private static final String DRAGGED_TO = "es.sequence_editor_dragged_to";
    private static final String TICKS_BEFORE = "es.sequence_editor_ticks_before";
    private static final String PLACED_ON = "es.sequence_editor_placed_on";
    private static final String LENGTH_WAS = "es.sequence_editor_length_was";
    private static final String FIT_MONTAGE = "es.sequence_editor_fit_montage";
    private static final String FIT_MONTAGE_NAME = "es_uitest_fit_montage";
    private static final String FLEW_TO = "es.sequence_editor_flew_to";
    private static final String LAST_STOOD = "es.sequence_editor_last_stood";
    private static final String THROWN = "es.sequence_editor_thrown";
    private static final ResourceLocation PREVIEW_SCENE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest/sequence_preview_scene");
    private static final String SCENE_SPOT = "es.sequence_editor_scene_spot";
    private static final String SCENE_PIG = "es.sequence_editor_scene_pig";
    private static final ResourceLocation EDITED_SCENE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest/sequence_edited_scene");
    private static final String REVISION = "es.sequence_editor_scene_revision";
    private static final String HELD_AT = "es.sequence_editor_held_at";
    private static final String SCENE_STAND = "es.sequence_editor_scene_stand";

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
            // in a small window the box is below the pane's visible rows: scroll over the names until it shows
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
            // z is the third curve; its third key (1.1) is the lunge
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
            // a right-click on a key asks what to do with it rather than deleting it there and then
            g.step("right-click the lunge's key", ctx -> {
                var bounds = ElementBounds.of(ctx.el("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_2")
                        .as(UIElement.class));
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_RIGHT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_RIGHT);
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "a menu",
                            ctx -> ctx.query().select(".__menu_leaf-node__").count() > 0)
                    .check(
                            "and the key still there",
                            ctx -> ctx.exists("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_4"));
            EsUiTest.clickMenuLeaf(g, "Delete Key", "Delete Key");
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ Delete Key took one key off the z curve",
                            ctx -> !ctx.exists("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_4"))
                    .step(
                            "undo the delete",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "and an undo brings it back",
                            ctx -> ctx.exists("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_4"));
            // doc 69 §35: over the lanes the wheel zooms, Shift scrolls the rows, Ctrl pans along time, Alt scales a
            // graph's values. Each turned over the lunge's key in the curves' box — the one place there sure to be on
            // the screen — and each seen doing its one thing only
            g.check("the rows are taller than their pane: there is somewhere to scroll them", ctx -> {
                ScrollerView lanes = scrollerOf(curveBoxElement(ctx));
                ctx.log("the rows " + lanes.getContainerHeight() + " high in a pane of "
                        + lanes.viewPort.getContentHeight());
                return lanes.getContainerHeight() > lanes.viewPort.getContentHeight() + 10;
            });
            g.step(
                    "where the lunge's key is drawn, and how far the rows are scrolled",
                    ctx -> ctx.put(WHEEL_WAS, wheelSeen(ctx)));
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.step("Shift and the wheel over the key, the way the rows can go", ctx -> {
                float[] was = ctx.get(WHEEL_WAS);
                ElementBounds key = lungeKey(ctx);
                ctx.input().scroll(key.centerX(), key.centerY(), was[4] > 0 ? 1 : -1);
            });
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ Shift and the wheel scroll the rows, the names with them, neither zooming nor scaling",
                            ctx -> {
                                float[] was = ctx.get(WHEEL_WAS);
                                float[] now = wheelSeen(ctx);
                                ctx.log("wheel: " + Arrays.toString(was) + " -> " + Arrays.toString(now));
                                return now[4] != was[4]
                                        && now[5] == now[4]
                                        && Math.abs(now[1] - was[1]) > 1f
                                        && Math.abs(now[0] - was[0]) < 0.5f
                                        && Math.abs(now[2] - was[2]) < 0.5f
                                        && Math.abs(now[3] - was[3]) < 0.5f;
                            });
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.step("and back", ctx -> {
                float[] was = ctx.get(WHEEL_WAS);
                ElementBounds key = lungeKey(ctx);
                ctx.input().scroll(key.centerX(), key.centerY(), was[4] > 0 ? -1 : 1);
            });
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.timeoutMs(5_000).waitUntil("the rows where they were", ctx -> {
                float[] now = wheelSeen(ctx);
                return Math.abs(now[4] - ctx.<float[]>get(WHEEL_WAS)[4]) < 1e-4f && now[5] == now[4];
            });
            g.step("the wheel alone, three notches over the key", ctx -> {
                ElementBounds key = lungeKey(ctx);
                for (int i = 0; i < 3; i++) {
                    ctx.input().scroll(key.centerX(), key.centerY(), 1);
                }
            });
            g.timeoutMs(5_000).waitUntil("⭐ the wheel alone zooms in, scrolling nothing", ctx -> {
                float[] was = ctx.get(WHEEL_WAS);
                float[] now = wheelSeen(ctx);
                return now[3] > was[3] * 1.4f && Math.abs(now[4] - was[4]) < 1e-4f && Math.abs(now[1] - was[1]) < 0.5f;
            });
            g.step("where it is zoomed to", ctx -> {
                ctx.put(WHEEL_WAS, wheelSeen(ctx));
                ctx.put(VIEW_WAS, viewStart(ctx));
            });
            g.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
            g.step("Ctrl and the wheel over the key, the way time can go", ctx -> {
                ElementBounds key = lungeKey(ctx);
                ctx.input().scroll(key.centerX(), key.centerY(), ctx.<Float>get(VIEW_WAS) > 0.01f ? 1 : -1);
            });
            g.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
            g.timeoutMs(5_000)
                    .waitUntil("⭐ Ctrl and the wheel pan along time, at the same zoom, scrolling nothing", ctx -> {
                        float[] was = ctx.get(WHEEL_WAS);
                        float[] now = wheelSeen(ctx);
                        float from = ctx.get(VIEW_WAS);
                        float to = viewStart(ctx);
                        ctx.log("the view starts at " + from + " and now " + to);
                        boolean earlier = from > 0.01f;
                        return (earlier ? to < from - 1e-3f : to > from + 1e-3f)
                                && (earlier ? now[0] > was[0] + 1f : now[0] < was[0] - 1f)
                                && Math.abs(now[3] - was[3]) < 0.5f
                                && Math.abs(now[4] - was[4]) < 1e-4f;
                    });
            g.step("where it is panned to", ctx -> {
                ctx.put(WHEEL_WAS, wheelSeen(ctx));
                ctx.put(VIEW_WAS, viewStart(ctx));
            });
            g.keyDown(GLFW.GLFW_KEY_LEFT_ALT);
            // away from the key: the value under the cursor is the one that stays where it is
            g.step("Alt and the wheel over the box, at the end the key is further from", ctx -> {
                ElementBounds key = lungeKey(ctx);
                ElementBounds box = curveBox(ctx);
                boolean keyIsLow = key.centerY() - box.y() > box.bottom() - key.centerY();
                ctx.input().scroll(key.centerX(), keyIsLow ? box.y() + 4 : box.bottom() - 8, -1);
            });
            g.keyUp(GLFW.GLFW_KEY_LEFT_ALT);
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ Alt and the wheel scale the graph's values, its keys where they were in time", ctx -> {
                                float[] was = ctx.get(WHEEL_WAS);
                                float[] now = wheelSeen(ctx);
                                return Math.abs(now[2] - was[2]) > 0.5f
                                        && Math.abs(now[0] - was[0]) < 0.5f
                                        && Math.abs(now[3] - was[3]) < 0.5f
                                        && Math.abs(viewStart(ctx) - ctx.<Float>get(VIEW_WAS)) < 1e-4f
                                        && Math.abs(now[4] - was[4]) < 1e-4f;
                            });
            // the view's end, where it starts, how much it has, and the time under the pointer
            float[] near = new float[4];
            g.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
            g.step("Ctrl and the wheel to the end, and one notch back from it", ctx -> {
                float y = curveBox(ctx).y() + 4;
                for (int i = 0; i < 40; i++) {
                    ctx.input().scroll(rightOfLanes(ctx), y, -1);
                }
                near[0] = viewStart(ctx);
                ctx.input().scroll(rightOfLanes(ctx), y, 1);
                near[1] = viewStart(ctx);
                near[2] = timeInView(ctx);
                near[3] = view(ctx).timeline().xToTime(rightOfLanes(ctx));
                ctx.log("ends at " + near[0] + ", starts at " + near[1] + " with " + near[2] + " s in view");
                ctx.require("near the end, not at it", near[1] < near[0] - 1e-2f);
            });
            g.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
            g.step("the wheel alone, a notch out", ctx -> ctx.input()
                    .scroll(rightOfLanes(ctx), curveBox(ctx).y() + 4, -1));
            g.timeoutMs(5_000)
                    .waitUntil("zoomed out", ctx -> timeInView(ctx) > near[2] * 1.1f)
                    .check("⭐ about the time under the pointer, not thrown to the end", ctx -> {
                        float end = near[0] - (timeInView(ctx) - near[2]);
                        ctx.log("starts at " + viewStart(ctx) + ", and would end at " + end);
                        ctx.require("started past where it now ends", near[1] > end);
                        return viewStart(ctx) < end - 1e-3f
                                && Math.abs(view(ctx).timeline().xToTime(rightOfLanes(ctx)) - near[3]) < 1e-2f;
                    });
            g.step(
                    "the whole sequence in view again",
                    ctx -> view(ctx).timeline().fitToClip());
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

        s.group("a post effect has a row for each of its numbers, and another picked in the library has its own", g -> {
            g.check("⭐ the vignette's numbers are rows under it, the one nothing keys with the one that is", ctx -> {
                        List<String> numbers = effectNumbers(ctx);
                        ctx.log("the vignette's rows: " + numbers);
                        return numbers.contains("Darkness") && numbers.contains("Offset");
                    })
                    .step("pick the post effect's row", ctx -> {
                        for (ClipTrack row : view(ctx).timeline().rows()) {
                            if (row instanceof SequenceTracks.TrackRow track
                                    && track.row().type == SequenceRowTypes.POST_EFFECT) {
                                view(ctx).timeline().selectTrack(row);
                            }
                        }
                    })
                    .waitUntil(
                            "Details has the effect in the box every reference to an asset has",
                            ctx -> effectBox(ctx) != null);
            EsUiTest.clickPoint(g, "the effect's box", ctx -> {
                var bounds = ElementBounds.of(effectBox(ctx));
                return new float[] {bounds.centerX(), bounds.centerY()};
            });
            g.waitUntil("the library's picker", ctx -> picker(ctx) != null)
                    .step("the bloom picked in it", ctx -> pickEffect(ctx, "bloom_effect"));
            EsUiTest.clickPoint(g, "Confirm", EsUiTest.at(".__confirm-button__"));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the row is the bloom's: the bloom's numbers under it, and none of the vignette's",
                            ctx -> {
                                SequenceDocument.Row effect = row(ctx, SequenceRowTypes.POST_EFFECT);
                                List<String> numbers = effectNumbers(ctx);
                                ctx.log((effect == null ? "no row" : effect.text("effect")) + ": " + numbers);
                                return effect != null
                                        && effect.text("effect").contains("bloom_effect")
                                        && numbers.contains("Threshold")
                                        && numbers.contains("Strength")
                                        && !numbers.contains("Darkness")
                                        && picker(ctx) == null;
                            })
                    .step("note the order its numbers are in", ctx -> ctx.put(NUMBERS_WERE, effectNumbers(ctx)))
                    // what a double click on the row's lane does
                    .step("key the bloom's threshold", ctx -> {
                        var timeline = view(ctx).timeline();
                        for (ClipTrack row : timeline.rows()) {
                            if (row instanceof SequenceTracks.TrackRow track
                                    && track.row().type == SequenceRowTypes.PARAMETER
                                    && track.row().label.equals("Threshold")
                                    && row.editor() instanceof PointLaneEditor<?> lane) {
                                lane.addAt(timeline, row, timeline.stateOf(row), 1.0f);
                            }
                        }
                    })
                    .waitUntil(
                            "⭐ its first key starts from what the effect itself has the number at, not from nothing",
                            ctx -> {
                                SequenceDocument.Row effect = row(ctx, SequenceRowTypes.POST_EFFECT);
                                for (SequenceDocument.Row channel : effect.children) {
                                    if (channel.label.equals("Threshold") && channel.points.size() == 1) {
                                        ctx.log("the threshold is keyed at "
                                                + channel.points.get(0).number("value"));
                                        return Math.abs(channel.points.get(0).number("value") - 1f) < 1e-4f;
                                    }
                                }
                                return false;
                            })
                    .settleMs(300)
                    .screenshot("sequence_editor_02c_post_effect")
                    // An undo rebuilds the rows from the sequence, which stores only the keyed numbers, by name. Out
                    // of order, the keyed one comes back first and the timeline's per-position row state lands on
                    // another number.
                    .step("make another edit and take it back", ctx -> {
                        SequenceDocument document = view(ctx).state().document;
                        view(ctx)
                                .edit("es.sequence.edit.duration", () -> document.setDuration(document.duration() + 1));
                        EsUiTest.editor(ctx).historyView.undo();
                    })
                    .waitUntil("⭐ its numbers are in the order they were, the keyed one among them", ctx -> {
                        ctx.log("its numbers: " + effectNumbers(ctx));
                        return effectNumbers(ctx).equals(ctx.<List<String>>get(NUMBERS_WERE))
                                && effectNumbers(ctx).indexOf("Threshold") > 0;
                    })
                    .step(
                            "undo the key",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .step(
                            "undo the effect",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("⭐ an undo is the vignette again, its darkness keyed as it was", ctx -> {
                        SequenceDocument.Row effect = row(ctx, SequenceRowTypes.POST_EFFECT);
                        if (effect == null || !effect.text("effect").equals("vignette")) {
                            return false;
                        }
                        for (SequenceDocument.Row channel : effect.children) {
                            if (channel.label.equals("Darkness")) {
                                return channel.points.size() == 1
                                        && effectNumbers(ctx).contains("Offset");
                            }
                        }
                        return false;
                    });
        });

        s.group("a track is added from a menu of what fits its object, and a property by its name", g -> {
            g.step("fold the rows above the camera's away", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, null)).expanded = false;
                timeline.stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = false;
                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = false;
                timeline.requestRebuild();
            });
            g.settleMs(300);
            EsUiTest.clickPoint(
                    g,
                    "the + on the camera's row",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_", SequenceDemo.CAMERA)));
            g.waitUntil("its menu", ctx -> !menuSays(ctx, ".__menu_leaf-node__").isEmpty())
                    .check("⭐ a camera is offered what is a camera's, and one of what there is one of", ctx -> {
                        List<String> leaves = menuSays(ctx, ".__menu_leaf-node__");
                        List<String> branches = menuSays(ctx, ".__menu_branch-node__");
                        ctx.log("offered " + leaves + " and " + branches);
                        return leaves.contains("Camera Shakes")
                                && leaves.contains("Effects")
                                // already has transform, look-at and focus; animation is a body's, cuts the
                                // sequence's; a property is listed by what it keys, not as "Property"
                                && !leaves.contains("Transform")
                                && !leaves.contains("Look At")
                                && !leaves.contains("Focus")
                                && !leaves.contains("Animation")
                                && !leaves.contains("Camera Cuts")
                                && !leaves.contains("Property")
                                && !leaves.contains("Color")
                                && branches.contains("Camera");
                    });
            EsUiTest.hoverMenuBranch(g, "its camera's properties", "Camera");
            g.waitUntil(
                    "⭐ listed by what they are called: those not keyed yet",
                    ctx -> menuSays(ctx, ".__menu_leaf-node__").contains("Focal Length")
                            && !menuSays(ctx, ".__menu_leaf-node__").contains("Field Of View"));
            EsUiTest.clickMenuLeaf(g, "Focal Length", "Focal Length");
            g.timeoutMs(10_000)
                    .waitUntil("⭐ a row that keys the camera's focal length, called that", ctx -> {
                        for (ClipTrack row : view(ctx).timeline().rows()) {
                            if (row instanceof SequenceTracks.TrackRow track
                                    && track.row().type == SequenceRowTypes.PROPERTY
                                    && "camera".equals(track.row().text("component"))
                                    && "focalLength".equals(track.row().text("property"))) {
                                ctx.log("the row is called " + row.displayName().getString());
                                return row.displayName().getString().equals("Focal Length");
                            }
                        }
                        return false;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("and an undo takes the row out again", ctx -> {
                        for (SequenceDocument.Row row :
                                view(ctx).state().document.allRows()) {
                            if (row.type == SequenceRowTypes.PROPERTY && "focalLength".equals(row.text("property"))) {
                                return false;
                            }
                        }
                        return true;
                    });
            EsUiTest.clickPoint(
                    g, "the + on the sequence's own row", ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_", null)));
            g.waitUntil("its menu", ctx -> !menuSays(ctx, ".__menu_leaf-node__").isEmpty())
                    .check("⭐ the sequence is offered no second set of camera cuts, and no shakes of its own", ctx -> {
                        List<String> leaves = menuSays(ctx, ".__menu_leaf-node__");
                        ctx.log("offered " + leaves);
                        return leaves.contains("Fade")
                                && leaves.contains("Post Effect")
                                && !leaves.contains("Camera Cuts")
                                && !leaves.contains("Camera Shakes");
                    });
            EsUiTest.clickPoint(g, "the picture, away from the menu", ctx -> {
                var bounds = ElementBounds.of(
                        ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class));
                return new float[] {bounds.centerX(), bounds.centerY()};
            });
            g.step("open the rows again", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, null)).expanded = true;
                timeline.stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = true;
                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = true;
                timeline.requestRebuild();
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the menu gone, the editor still there",
                            ctx -> menuSays(ctx, ".__menu_leaf-node__").isEmpty() && ctx.exists("#es_sequence_view"));
        });

        s.group("a role is offered the components of its stand-in, each where it is, and none with none", g -> {
            g.teardown("take the lamps' prefab back out", ctx -> PrefabLoader.fileFor(LAMPS)
                    .delete());
            g.step("fold the rows above the victim's away", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, null)).expanded = false;
                timeline.stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = false;
                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = false;
                timeline.requestRebuild();
            });
            g.settleMs(300);
            g.check("⭐ an object's buttons are squares of 14, the button's own padding kept", ctx -> {
                for (String button : List.of("_add_", "_key_", "_pilot_", "_disable_")) {
                    UIElement element = ctx.el("#" + headerId(ctx, button, SequenceDemo.CAMERA))
                            .as(UIElement.class);
                    ctx.log(button + " is " + element.getSizeWidth() + " x " + element.getSizeHeight());
                    if (element.getSizeWidth() != 14f || element.getSizeHeight() != 14f) {
                        return false;
                    }
                }
                UIElement cast = ctx.el("#" + headerId(ctx, "_cast_", SequenceDemo.VICTIM))
                        .as(UIElement.class);
                return cast.getSizeWidth() == 14f && cast.getSizeHeight() == 14f;
            });
            EsUiTest.clickPoint(
                    g,
                    "the + on the victim's row",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_", SequenceDemo.VICTIM)));
            g.waitUntil("its menu", ctx -> !menuSays(ctx, ".__menu_leaf-node__").isEmpty())
                    .check("⭐ a role with no stand-in is offered no component, and a Lifetime", ctx -> {
                        List<String> leaves = menuSays(ctx, ".__menu_leaf-node__");
                        List<String> branches = menuSays(ctx, ".__menu_branch-node__");
                        ctx.log("offered " + leaves + " and " + branches);
                        // the Control Rig kinds are a branch of their own, not a component's
                        return branches.equals(List.of(controlRig())) && leaves.contains("Lifetime");
                    });
            EsUiTest.clickPoint(g, "the picture, away from the menu", ctx -> {
                var bounds = ElementBounds.of(
                        ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class));
                return new float[] {bounds.centerX(), bounds.centerY()};
            });
            g.waitUntil(
                    "the menu gone", ctx -> menuSays(ctx, ".__menu_leaf-node__").isEmpty());
            g.step("give the victim a stand-in with two lamps on its head", ctx -> {
                ESObject body = new ESObject("Body");
                ESObject head = new ESObject("Head");
                head.addComponent(new LightComponent());
                head.addComponent(new LightComponent());
                body.addChild(head);
                if (!PrefabLoader.write(LAMPS, body)) {
                    throw new IllegalStateException("could not write the lamps' prefab");
                }
                view(ctx).edit("es.sequence.edit.slot", () -> {
                    var document = view(ctx).state().document;
                    document.slot(SequenceDemo.VICTIM).prefab = LAMPS.toString();
                    document.touch();
                });
            });
            g.step(
                    "pick the victim's object, for its Details",
                    ctx -> view(ctx).timeline().selectTrack(header(ctx, SequenceDemo.VICTIM)));
            g.waitUntil(
                    "⭐ a role's prefab is its Preview Stand-in in Details",
                    ctx -> shownAt(ctx, "#es_sequence_slot_stand_in") != null
                            && shownAt(ctx, "#es_sequence_slot_prefab") == null);
            EsUiTest.clickPoint(
                    g,
                    "the + on the victim's row again",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_", SequenceDemo.VICTIM)));
            g.waitUntil("its menu", ctx -> !menuSays(ctx, ".__menu_leaf-node__").isEmpty())
                    .check("⭐ each lamp on the stand-in, by where it is and which of the two", ctx -> {
                        List<String> branches = menuSays(ctx, ".__menu_branch-node__");
                        ctx.log("offered " + branches);
                        return branches.equals(List.of(controlRig(), "Light (Head)", "Light #2 (Head)"));
                    });
            EsUiTest.hoverMenuBranch(g, "the second lamp's properties", "Light #2 (Head)");
            g.waitUntil(
                    "its numbers", ctx -> menuSays(ctx, ".__menu_leaf-node__").contains("Intensity"));
            EsUiTest.clickMenuLeaf(g, "Intensity", "Intensity");
            g.timeoutMs(10_000)
                    .waitUntil("⭐ a row that keys the second lamp on the head, named so", ctx -> {
                        for (SequenceDocument.Row row : victim(ctx).rows) {
                            if (row.type == SequenceRowTypes.PROPERTY) {
                                ctx.log("keys " + row.settings);
                                return "Head".equals(row.text("object"))
                                        && "light".equals(row.text("component"))
                                        && row.number("index") == 1f
                                        && "intensity".equals(row.text("property"));
                            }
                        }
                        return false;
                    })
                    .check("and the timeline calls it by them", ctx -> {
                        // its rows are folded away, so not among the timeline's: named as the timeline would
                        for (SequenceDocument.Row row : victim(ctx).rows) {
                            if (row.type == SequenceRowTypes.PROPERTY) {
                                String called = new SequenceTracks.TrackRow("named", row, victim(ctx), 1, List.of())
                                        .displayName()
                                        .getString();
                                ctx.log("the row is called " + called);
                                return called.equals("Light #2 (Head): Intensity");
                            }
                        }
                        return false;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("an undo takes it out again", ctx -> victim(ctx).rows.stream()
                            .noneMatch(row -> row.type == SequenceRowTypes.PROPERTY));
            EsUiTest.clickPoint(
                    g,
                    "the + on the camera's row",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_add_", SequenceDemo.CAMERA)));
            g.waitUntil("its menu", ctx -> menuSays(ctx, ".__menu_leaf-node__").contains("Lifetime"));
            EsUiTest.clickMenuLeaf(g, "Lifetime", "Lifetime");
            g.timeoutMs(10_000)
                    .waitUntil("⭐ a Lifetime the length of the sequence, to be cut down", ctx -> {
                        SequenceDocument.Row lifetime = row(ctx, SequenceRowTypes.LIFETIME);
                        if (lifetime == null) {
                            return false;
                        }
                        ctx.log("its sections " + lifetime.points.size());
                        return lifetime.points.size() == 1
                                && lifetime.points.get(0).time == 0f
                                && lifetime.points.get(0).duration
                                        == view(ctx).state().document.duration();
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("an undo takes it out", ctx -> row(ctx, SequenceRowTypes.LIFETIME) == null)
                    .step("the victim's stand-in back to none, and the rows open again", ctx -> {
                        view(ctx).edit("es.sequence.edit.slot", () -> {
                            var document = view(ctx).state().document;
                            document.slot(SequenceDemo.VICTIM).prefab = "";
                            document.touch();
                        });
                        var timeline = view(ctx).timeline();
                        timeline.stateOf(header(ctx, null)).expanded = true;
                        timeline.stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = true;
                        timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = true;
                        timeline.requestRebuild();
                    });
        });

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
            // the rows are rebuilt on the timeline's next tick; a row handed another kind's state would throw there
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
            g.check("⭐ the file holds the sequence as edited", ctx -> {
                // the file, not the library's copy: that is only reread on the library's next folder scan, which
                // nothing asks for while no Resources panel shows sequences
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
                // compared with the source sequence plus the three edits, not with what the editor would write:
                // whatever was not touched must come back unchanged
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
                // drop the earlier pick: with two things picked, Details shows neither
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
            // the montage effect notify's list, built with Details a tick after the pick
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
                        List<FxDrive> saved =
                                FxDrive.loadAll(effects.sections().get(0).drives());
                        return effects.sections().size() == 1
                                && saved.size() == 1
                                && saved.get(0) instanceof FxPropertyDrive drive
                                && Math.abs(drive.channel(0).copyTimes()[1] - 0.5f) < 1e-3f;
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
            // doc 69 §34: the transport's loop, on unless switched off
            g.check(
                    "⭐ it loops unless told not to, its button in the transport",
                    ctx -> view(ctx).preview().canLoop() && view(ctx).preview().isLooping());
            g.step("play it", ctx -> view(ctx).preview().play());
            g.timeoutMs(30_000)
                    .waitUntil(
                            "the playhead moves with the game, near its end",
                            ctx -> view(ctx).state().playhead() > SequenceDemo.DURATION + 1.5f)
                    .waitUntil("⭐ looping, at its end it goes round again from the top", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return view(ctx).state().isPlaying()
                                && shown != null
                                && !shown.isPaused()
                                && shown.time() < 1.5f
                                && view(ctx).state().playhead() < 1.5f;
                    })
                    .step("loop off", ctx -> view(ctx).preview().setLooping(false))
                    .waitUntil(
                            "the playhead moves with the game",
                            ctx -> view(ctx).state().playhead() > 2.5f)
                    .waitUntil(
                            "⭐ and stops at the end when the game does",
                            ctx -> !view(ctx).state().isPlaying()
                                    && view(ctx).state().playhead() >= SequenceDemo.DURATION + 2f - 1e-3f)
                    .waitUntil("⭐ where the game is held on the sequence's last moment, not over", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return shown != null
                                && shown.isPaused()
                                && Math.abs(shown.time() - (SequenceDemo.DURATION + 2f)) < 1e-3f;
                    });
            g.step("play it again", ctx -> view(ctx).preview().play());
            g.timeoutMs(20_000)
                    .waitUntil("⭐ from its end it plays from the top", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return view(ctx).state().isPlaying()
                                && shown != null
                                && !shown.isPaused()
                                && shown.time() > 0.1f
                                && shown.time() < 2.5f
                                && view(ctx).state().playhead() < 2.5f;
                    })
                    .step("hold it, and drag the playhead back to the end", ctx -> {
                        view(ctx).preview().pause();
                        view(ctx).state().setPlayhead(SequenceDemo.DURATION + 2f);
                    });
            g.timeoutMs(20_000).waitUntil("the game is held there", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null
                        && shown.isPaused()
                        && Math.abs(shown.time() - (SequenceDemo.DURATION + 2f)) < 1e-3f;
            });
            // the playhead is ahead of what this client's copy of the playback has heard: the copy is still held at
            // the end, which is also what having played out looks like
            g.step("to the top and play in the same breath", ctx -> {
                view(ctx).state().setPlayhead(0f);
                view(ctx).preview().play();
            });
            g.timeoutMs(20_000)
                    .waitUntil("⭐ it plays from the top, and the editor with it", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return view(ctx).state().isPlaying()
                                && shown != null
                                && !shown.isPaused()
                                && shown.time() > 0.1f
                                && shown.time() < 2.5f
                                && view(ctx).state().playhead() < 2.5f;
                    })
                    .step("hold it, looping again as it began", ctx -> {
                        view(ctx).preview().pause();
                        view(ctx).preview().setLooping(true);
                    });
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
            // not waited for: the flight takes over in the same step, with no frame of the player's view between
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
            // same controls as the Game view: the right button held over the picture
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
            // found, not fixed: the groups before this one have keyed the shot's camera elsewhere
            g.timeoutMs(10_000).waitUntil("find the ground the shot looks at", ctx -> {
                Vec3 met = GameSelection.dropAt(0.5, 0.7);
                if (met == null) {
                    return false;
                }
                // half a block off the face the ray met: floor() puts it on the ground's top
                ctx.put(STAGE, new Vec3(met.x, Math.floor(met.y), met.z));
                return true;
            });
            // an armour stand stays where it is put, and is the only one about for stand() to find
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
            // half the tab is the picture, so the victim's slot is below the pane's visible rows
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
                        // the victim's mark: two blocks ahead of the origin
                        Vec3 mark = shown(ctx).origin().toLevel(0f, 0f, 2f);
                        double off = stand(ctx).position().distanceTo(mark);
                        double moved = stand(ctx).position().distanceTo(ctx.<Vec3>get(STOOD_AT));
                        ctx.log("the armour stand is " + off + " from its mark, " + moved + " from where it stood");
                        return off < 0.05 && moved > 0.3;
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
            // clicked by position: the button is gone on press, before the harness lets go of it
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
            // the tool is shared with the Scene, so set it rather than trust whatever was last used
            g.step(
                    "the Move tool out",
                    ctx -> EsUiTest.editor(ctx).gizmoTools().setMode(TransformGizmo.Mode.TRANSLATE));
            g.step(
                    "pick the sequence's own header: no slot is being worked on",
                    ctx -> view(ctx).timeline().selectTrack(header(ctx, null)));
            g.timeoutMs(10_000)
                    // in free view with the sequence laid out: outside free view nothing is drawn either, which would
                    // prove nothing
                    .waitUntil(
                            "⭐ with no slot picked, nothing of the sequence is drawn in the level",
                            ctx -> view(ctx).preview().isFreeView()
                                    && FreeCamera.active()
                                    && view(ctx).preview().origin() != null
                                    && scene(ctx).drawnSlotForTests().isEmpty())
                    .settleMs(300)
                    // baseline: the stand-ins' pumpkins are near the camera's colour, so the count after the pick is
                    // compared with the picture's own with nothing drawn
                    .step("count the picture's own pixels of the camera's colour", ctx -> {
                        int pixels = EsUiTest.countPixels(
                                ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class), 0xFFE8C840, 24);
                        ctx.log(pixels + " pixels of that colour with nothing drawn");
                        ctx.put(PIXELS_BEFORE, pixels);
                    })
                    .step("pick the camera in the timeline", ctx -> view(ctx)
                            .timeline()
                            .selectSlot(view(ctx).state().document.slot(SequenceDemo.CAMERA)))
                    .waitUntil("⭐ the camera's path and its keys are the level's to draw, and nobody else's", ctx -> {
                        ctx.log(scene(ctx).drawnSlotForTests() + ", "
                                + scene(ctx).drawnKeysForTests() + " keys");
                        return scene(ctx).drawnSlotForTests().equals(SequenceDemo.CAMERA)
                                && scene(ctx).drawnKeysForTests() >= 4;
                    })
                    .waitUntil("⭐ and are in the picture: its path and frame, in its colour", ctx -> {
                        int pixels = EsUiTest.countPixels(
                                ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class), 0xFFE8C840, 24);
                        ctx.log(pixels + " pixels of the camera's colour, " + ctx.<Integer>get(PIXELS_BEFORE)
                                + " before it was picked");
                        // some seven hundred of them at 1080p: a path and a frame, not a handle's tip
                        return pixels > ctx.<Integer>get(PIXELS_BEFORE) + 300;
                    })
                    .waitUntil(
                            "and the Scene's bar of tools is down the picture's side: move and turn, scale not to be had",
                            ctx -> shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_translate") != null
                                    && shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_rotate") != null
                                    && shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_space") != null
                                    && shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_scale") != null
                                    && !ctx.el("#" + SequenceScenePanel.ID + "_tool_scale")
                                            .as(UIElement.class)
                                            .isActive());
            // The frame must show where the camera really looks. With a look-at the facing is keyed nowhere, and a
            // frame drawn from the keys alone faces the sequence's way whatever the camera does.
            g.step("have the camera look at the victim", ctx -> view(ctx).edit("es.sequence.edit.add_track", () -> {
                SequenceDocument document = view(ctx).state().document;
                SequenceDocument.Row look = SequenceRowTypes.create(SequenceRowTypes.LOOK_AT);
                look.settings.put("target", victim(ctx).id.toString());
                document.addRow(document.slot(SequenceDemo.CAMERA), look);
            }));
            g.timeoutMs(20_000).waitUntil("⭐ its frame is drawn turned towards the victim, as the camera is", ctx -> {
                SequencePlayer shown = shown(ctx);
                SequenceDocument.Slot camera = view(ctx).state().document.slot(SequenceDemo.CAMERA);
                var body = shown == null ? null : shown.entity(SequenceDemo.VICTIM);
                var lens = shown == null ? null : shown.target(SequenceDemo.CAMERA);
                Vec3 from = lens == null ? null : lens.point("", 1f);
                float[] framed = scene(ctx).framedForTests(camera);
                if (body == null || from == null || framed == null) {
                    return false;
                }
                // worked out from where the two stand, not asked of the camera
                float[] towards = LookAtTrack.facing(from, body.getEyePosition());
                float off = towards == null ? 180f : Mth.degreesDifferenceAbs(framed[0], towards[0]);
                float tipped = towards == null ? 180f : Math.abs(framed[1] - towards[1]);
                float keyed = Mth.degreesDifferenceAbs(framed[0], shown.origin().yaw());
                ctx.log("the frame looks " + off + " degrees off the victim and " + tipped + " off in pitch, " + keyed
                        + " off the way its keys alone would have it");
                return off < 5f && tipped < 5f && keyed > 20f;
            });
            // an earlier group folded the slots' rows away to make room
            g.step("open the camera's rows", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, SequenceDemo.CAMERA)).expanded = true;
                timeline.requestRebuild();
            });
            g.timeoutMs(10_000).waitUntil("the look-at is a row, and picked", ctx -> {
                for (ClipTrack row : view(ctx).timeline().rows()) {
                    if (row instanceof SequenceTracks.TrackRow track && track.row().type == SequenceRowTypes.LOOK_AT) {
                        view(ctx).timeline().selectTrack(row);
                        return true;
                    }
                }
                return false;
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a line is drawn from the camera to what it looks at",
                            ctx -> scene(ctx).drawnSlotForTests().equals(SequenceDemo.CAMERA)
                                    && scene(ctx).drawnAimForTests())
                    .settleMs(300)
                    .screenshot("sequence_editor_07a_camera_looking")
                    .step("fold the camera's rows away again", ctx -> {
                        var timeline = view(ctx).timeline();
                        timeline.stateOf(header(ctx, SequenceDemo.CAMERA)).expanded = false;
                        timeline.requestRebuild();
                    })
                    .waitUntil(
                            "⭐ folded out of sight, the look-at is the track picked still: the line stays",
                            ctx -> view(ctx).timeline().rows().stream()
                                            .noneMatch(row -> row instanceof SequenceTracks.TrackRow track
                                                    && track.row().type == SequenceRowTypes.LOOK_AT)
                                    && scene(ctx).drawnAimForTests())
                    .step(
                            "undo the look-at",
                            ctx -> EsUiTest.editor(ctx).historyView.undo());
            // The frame's facing is read from the keys, like its position, so a turn shows at once, not a fifth of a
            // second later when the playback catches up.
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the camera is as it was, turned by nothing",
                            ctx -> view(ctx).state().document.slot(SequenceDemo.CAMERA).rows.stream()
                                    .noneMatch(row -> row.type == SequenceRowTypes.LOOK_AT))
                    .step("key the camera's facing, and look at its frame in the same moment", ctx -> {
                        SequenceDocument document = view(ctx).state().document;
                        SequenceDocument.Slot camera = document.slot(SequenceDemo.CAMERA);
                        view(ctx).timeline().selectSlot(camera);
                        view(ctx)
                                .edit(
                                        "es.sequence.edit.key_from_view",
                                        () -> document.keyFacing(camera, 1.0f, 40f, 10f));
                        float[] framed = scene(ctx).framedForTests(camera);
                        float keyed = view(ctx).preview().origin().yaw() + 40f;
                        ctx.log("framed "
                                + (framed == null ? "nothing" : framed[0] + ", " + framed[1])
                                + "; keyed to face " + keyed + ", 10");
                        ctx.require(
                                "⭐ the frame is turned as the key turns it, before anything is played again",
                                framed != null
                                        && Mth.degreesDifferenceAbs(framed[0], keyed) < 0.5f
                                        && Math.abs(framed[1] - 10f) < 0.5f);
                    })
                    .step(
                            "undo the turn",
                            ctx -> EsUiTest.editor(ctx).historyView.undo());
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
                        ctx.put(DRAGGED_TO, key.number("x"));
                        return off < 0.05;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "⭐ one step of History takes the whole drag back",
                            ctx -> positionKeyAt(ctx, 1.0f) == null
                                    && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS))
                    .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                    .waitUntil("⭐ and one step puts it back: the same key, where it was dragged to", ctx -> {
                        SequenceDocument.Point key = positionKeyAt(ctx, 1.0f);
                        return key != null
                                && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS) + 1
                                && key.number("x") == ctx.<Float>get(DRAGGED_TO);
                    })
                    .step("undo again", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "back to before the drag",
                            ctx -> positionKeyAt(ctx, 1.0f) == null
                                    && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS));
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
                    .waitUntil("and an undo takes the turn back", ctx -> facingKeyAt(ctx, 1.0f) == null)
                    // the undo restarts the preview: until the new playback arrives there is none to look along
                    .waitUntil("the preview playing again", ctx -> shown(ctx) != null);
            // A free-standing object turns any way, roll included: the light, seen along its beam, is turned by the
            // ring about that axis, in local space as set on the Scene's bar.
            g.step("pick the light, and look along the way it shines", ctx -> {
                view(ctx).timeline().selectSlot(view(ctx).state().document.slot(SequenceDemo.LIGHT));
                EsUiTest.editor(ctx).gizmoTools().setSpace(TransformGizmo.Space.LOCAL);
                var origin = shown(ctx).origin();
                FreeCamera.put(origin.toLevel(1.2f, 2.6f, -3f), origin.yaw(), 0f);
            });
            g.timeoutMs(10_000).waitUntil("the ring about the way it shines is on the light, in the picture", ctx -> {
                var handled = scene(ctx).handledForTests();
                return handled != null
                        && handled.name.equals(SequenceDemo.LIGHT)
                        && scene(ctx).ringForTests(2, 20) != null
                        && scene(ctx).ringForTests(2, 55) != null;
            });
            g.step("press that ring", ctx -> {
                float[] from = scene(ctx).ringForTests(2, 20);
                float[] to = scene(ctx).ringForTests(2, 55);
                System.arraycopy(from, 0, ring, 0, 2);
                System.arraycopy(to, 0, ring, 2, 2);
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
                    .waitUntil("⭐ the light has a roll keyed at the playhead, and faces as it did", ctx -> {
                        SequenceDocument.Row transform = SequenceDocument.transform(
                                view(ctx).state().document.slot(SequenceDemo.LIGHT));
                        SequenceDocument.Point roll = transform == null ? null : keyAt(transform.children.get(2), 1.0f);
                        SequenceDocument.Point facing =
                                transform == null ? null : keyAt(transform.children.get(1), 1.0f);
                        if (roll != null && facing != null) {
                            ctx.log("rolled to " + roll.number("value") + ", facing " + facing.number("yaw") + ", "
                                    + facing.number("pitch"));
                        }
                        return roll != null
                                && facing != null
                                && Math.abs(roll.number("value")) > 8f
                                && Math.abs(Mth.wrapDegrees(facing.number("yaw"))) < 2f
                                && Math.abs(facing.number("pitch")) < 2f;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("and an undo takes the roll back", ctx -> {
                        SequenceDocument.Row transform = SequenceDocument.transform(
                                view(ctx).state().document.slot(SequenceDemo.LIGHT));
                        return transform != null && keyAt(transform.children.get(2), 1.0f) == null;
                    });
            // The light's own settings are the slot's, not a track's: a point light until it is made a spot, and what
            // is drawn of its reach is the light as the preview plays it
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the picked light's reach is drawn: a point light's sphere",
                            ctx -> scene(ctx).drawnReachForTests().startsWith("POINT "))
                    // the undo above emptied Details: every row was made again
                    .step("pick the light again", ctx -> view(ctx)
                            .timeline()
                            .selectSlot(view(ctx).state().document.slot(SequenceDemo.LIGHT)))
                    .waitUntil(
                            "and its own settings are in Details",
                            ctx -> shownAt(ctx, "#es_sequence_slot_light") != null)
                    // its cone, which no track of the demo keys: the range one does, and plays over what is set here
                    .step("make it a spot light with a cone of forty degrees", ctx -> view(ctx)
                            .edit("es.sequence.edit.slot", () -> {
                                SequenceDocument document = view(ctx).state().document;
                                SequenceDocument.Slot light = document.slot(SequenceDemo.LIGHT);
                                LightComponent made = SequenceCamera.lightOf(light.settings);
                                made.type = LightComponent.Type.SPOT;
                                made.outerAngle = 40f;
                                light.settings = made.serialize();
                                document.touch();
                            }))
                    .waitUntil("⭐ the light the preview plays is that spot", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceTarget target = shown == null ? null : shown.target(SequenceDemo.LIGHT);
                        LightComponent played = target == null || target.local() == null
                                ? null
                                : target.local().root().getComponentInChildren(LightComponent.class);
                        return played != null && played.type == LightComponent.Type.SPOT && played.outerAngle == 40f;
                    })
                    .waitUntil(
                            "⭐ and its cone is what is drawn of it",
                            ctx -> scene(ctx).drawnReachForTests().startsWith("SPOT "))
                    .settleMs(400)
                    .screenshot("sequence_editor_08_light_cone")
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "an undo makes it the point light it was",
                            ctx -> view(ctx)
                                            .state()
                                            .document
                                            .slot(SequenceDemo.LIGHT)
                                            .settings
                                            .isEmpty()
                                    && scene(ctx).drawnReachForTests().startsWith("POINT "));
            EsUiTest.clickPoint(
                    g, "the Move tool again", ctx -> shownAt(ctx, "#" + SequenceScenePanel.ID + "_tool_translate"));
            g.step("back to the side of the stage, the light still the slot picked", ctx -> {
                var origin = shown(ctx).origin();
                Vec3 from = origin.toLevel(4.5f, 2.6f, 0.8f);
                Vec3 to = origin.toLevel(0f, 0.6f, 0.8f).subtract(from);
                FreeCamera.put(from, (float) Math.toDegrees(Math.atan2(-to.x, to.z)), (float)
                        -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z))));
            });
            g.settleMs(300);
            EsUiTest.clickPoint(
                    g,
                    "the attacker's body in the picture",
                    ctx -> inPicture(ctx, shown(ctx).entity(SequenceDemo.ATTACKER)));
            g.timeoutMs(10_000).waitUntil("⭐ the attacker is the slot picked, and the one drawn", ctx -> {
                var picked = view(ctx).timeline().selectedSlot();
                return picked != null
                        && picked.name.equals(SequenceDemo.ATTACKER)
                        && scene(ctx).drawnSlotForTests().equals(SequenceDemo.ATTACKER);
            });
            EsUiTest.clickPoint(g, "the mark of the attacker's key at the lunge", ctx -> {
                float[] mark = scene(ctx)
                        .markForTests(view(ctx).state().document.slot(SequenceDemo.ATTACKER), SequenceDemo.KILL_TIME);
                if (mark == null) {
                    throw new IllegalStateException("the lunge's key is not in the picture");
                }
                return mark;
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the playhead is at that key",
                            ctx -> Math.abs(view(ctx).state().playhead() - SequenceDemo.KILL_TIME) < 1e-3f);
            // A key is moved by its mark without going to it first: pressed, the playhead is on it, and dragged on, the
            // key goes where the pointer does in the plane that faces the view. Up the picture is up in the level,
            // seen from the side as here.
            float[] mark = new float[2];
            g.step("press the mark of the attacker's first key", ctx -> {
                float[] first =
                        scene(ctx).markForTests(view(ctx).state().document.slot(SequenceDemo.ATTACKER), 0f);
                if (first == null) {
                    throw new IllegalStateException("the first key is not in the picture");
                }
                System.arraycopy(first, 0, mark, 0, 2);
                ctx.put(KEYS_WAS, positionKeys(ctx).size());
                ctx.input().moveTo(mark[0], mark[1]);
                ctx.input().mouseDown(mark[0], mark[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(mark[0], mark[1] - 1, Keys.MOUSE_LEFT));
            g.step("forty pixels up the picture", ctx -> ctx.input().dragTo(mark[0], mark[1] - 40, Keys.MOUSE_LEFT));
            g.step("let go", ctx -> ctx.input().mouseUp(mark[0], mark[1] - 40, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the playhead went to that key, and the key is higher: moved, not added to", ctx -> {
                        SequenceDocument.Point key = positionKeyAt(ctx, 0f);
                        if (key != null) {
                            ctx.log("the first key is at " + key.number("x") + ", " + key.number("y") + ", "
                                    + key.number("z"));
                        }
                        return key != null
                                && Math.abs(view(ctx).state().playhead()) < 1e-3f
                                && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS)
                                && key.number("y") > 0.1f;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("⭐ one step of History takes the whole drag back", ctx -> {
                        SequenceDocument.Point key = positionKeyAt(ctx, 0f);
                        return key != null && key.number("x") == 0f && key.number("y") == 0f && key.number("z") == 0f;
                    });
            g.step("press it again", ctx -> {
                float[] first =
                        scene(ctx).markForTests(view(ctx).state().document.slot(SequenceDemo.ATTACKER), 0f);
                if (first == null) {
                    throw new IllegalStateException("the first key is not in the picture");
                }
                System.arraycopy(first, 0, mark, 0, 2);
                ctx.input().moveTo(mark[0], mark[1]);
                ctx.input().mouseDown(mark[0], mark[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(mark[0], mark[1] - 1, Keys.MOUSE_LEFT));
            g.step("thirty pixels up", ctx -> ctx.input().dragTo(mark[0], mark[1] - 30, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000).waitUntil("moved while it is dragged", ctx -> {
                SequenceDocument.Point key = positionKeyAt(ctx, 0f);
                return key != null && key.number("y") > 0.1f;
            });
            g.step("the right button", ctx -> {
                ctx.input().mouseDown(mark[0], mark[1] - 30, Keys.MOUSE_RIGHT);
                ctx.input().mouseUp(mark[0], mark[1] - 30, Keys.MOUSE_RIGHT);
            });
            g.step("let go", ctx -> ctx.input().mouseUp(mark[0], mark[1] - 30, Keys.MOUSE_LEFT));
            g.timeoutMs(10_000).waitUntil("⭐ the drag is given up: the key is where it was", ctx -> {
                SequenceDocument.Point key = positionKeyAt(ctx, 0f);
                return key != null && key.number("y") == 0f && positionKeys(ctx).size() == ctx.<Integer>get(KEYS_WAS);
            });
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "nothing is shown, and nothing of it is drawn in the level any more",
                            ctx -> shown(ctx) == null
                                    && !FreeCamera.active()
                                    && scene(ctx).drawnSlotForTests().isEmpty());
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

        // At the blow the attacker stands 1.1 blocks on from where the sequence is laid out, so a camera that follows
        // its place is that much further on than its own key says. The expected place is worked out from the demo's
        // numbers, not asked of the code that follows.
        s.group("an object that follows another is played and measured from where the other stands", g -> {
            g.step("preview at the blow", ctx -> {
                view(ctx).state().setPlayhead(SequenceDemo.KILL_TIME);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000)
                    .waitUntil("the camera is where its own key has it", ctx -> cameraIsAt(ctx, 1.6f, 1.5f, 1.4f));
            g.step("have the camera follow the attacker's place for the whole of it", ctx -> view(ctx)
                    .edit("es.sequence.edit.add_track", () -> {
                        SequenceDocument document = view(ctx).state().document;
                        SequenceDocument.Row attach = SequenceRowTypes.create(SequenceRowTypes.ATTACH);
                        SequenceDocument.Point section = new SequenceDocument.Point(0f);
                        section.duration = document.duration();
                        section.values.put(
                                "target",
                                document.slot(SequenceDemo.ATTACKER).id.toString());
                        section.values.put("object", "");
                        section.values.put("followRotation", false);
                        attach.add(section);
                        document.addRow(document.slot(SequenceDemo.CAMERA), attach);
                    }));
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the camera the preview plays is its key on from where the attacker stands",
                            ctx -> cameraIsAt(ctx, 1.6f, 1.5f, 1.4f + 1.1f));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ and the editor measures the camera's keys from the attacker too", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        var frame = view(ctx)
                                .preview()
                                .frameOf(view(ctx).state().document.slot(SequenceDemo.CAMERA));
                        return shown != null
                                && frame != null
                                && frame.position().distanceTo(shown.origin().toLevel(0f, 0f, 1.1f)) < 0.02
                                && Math.abs(Mth.wrapDegrees(
                                                frame.yaw() - shown.origin().yaw()))
                                        < 0.01f;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(20_000)
                    .waitUntil("an undo has it where its own key says again", ctx -> cameraIsAt(ctx, 1.6f, 1.5f, 1.4f))
                    .step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });

        // A section is over at its own end, so that the next can begin there. One that runs to the sequence's end is
        // still on at the sequence's last moment, which is where the playhead is left after playing out and as far as
        // it can be dragged: looked up at the very end it would be over there, the picture the game's again and the
        // follower off what it follows, on the one frame that is meant to show how the sequence ends.
        s.group("what runs to the sequence's end is still there on its last moment", g -> {
            g.step("preview with the playhead as far as it goes", ctx -> {
                view(ctx).state().setPlayhead(view(ctx).state().document.duration());
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("shown there, the camera where its own keys have it", ctx -> {
                SequencePlayer shown = shown(ctx);
                SequenceTarget camera = shown == null ? null : shown.target(SequenceDemo.CAMERA);
                if (camera == null
                        || camera.local() == null
                        || shown.entity(SequenceDemo.VICTIM) == null
                        || Math.abs(shown.time() - shown.sequence().duration()) > 1e-3f) {
                    return false;
                }
                ctx.put(LAST_STOOD, camera.local().placedPosition());
                return true;
            });
            g.step(
                    "the shot to the end with no blend out, and the camera after the victim's place for the whole of it",
                    ctx -> view(ctx).edit("es.sequence.edit.add_track", () -> {
                        SequenceDocument document = view(ctx).state().document;
                        for (SequenceDocument.Row row : document.rows()) {
                            if (row.type == SequenceRowTypes.CAMERA_CUT) {
                                for (SequenceDocument.Point shot : row.points) {
                                    shot.duration = document.duration() - shot.time;
                                    shot.values.put("blendOut", 0f);
                                }
                            }
                        }
                        SequenceDocument.Row attach = SequenceRowTypes.create(SequenceRowTypes.ATTACH);
                        SequenceDocument.Point section = new SequenceDocument.Point(0f);
                        section.duration = document.duration();
                        section.values.put(
                                "target", document.slot(SequenceDemo.VICTIM).id.toString());
                        section.values.put("object", "");
                        section.values.put("followRotation", false);
                        attach.add(section);
                        document.addRow(document.slot(SequenceDemo.CAMERA), attach);
                    }));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ the camera is as far from where it stood as the victim is from the origin", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceTarget camera = shown == null ? null : shown.target(SequenceDemo.CAMERA);
                        Entity victim = shown == null ? null : shown.entity(SequenceDemo.VICTIM);
                        if (camera == null || camera.local() == null || victim == null) {
                            return false;
                        }
                        Vec3 by = victim.position().subtract(shown.origin().position());
                        double off = camera.local()
                                .placedPosition()
                                .distanceTo(ctx.<Vec3>get(LAST_STOOD).add(by));
                        ctx.log("the camera is " + off + " from its place after the victim, who is " + by.length()
                                + " from the origin");
                        return by.length() > 1.0 && off < 0.02;
                    })
                    .waitUntil("⭐ and the picture is the shot's", ctx -> SequenceEye.isHeld())
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(20_000)
                    .waitUntil("an undo has the camera where its own keys have it again", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceTarget camera = shown == null ? null : shown.target(SequenceDemo.CAMERA);
                        return camera != null
                                && camera.local() != null
                                && camera.local().placedPosition().distanceTo(ctx.<Vec3>get(LAST_STOOD)) < 0.02;
                    })
                    .step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });

        s.group("an object disabled is red in the timeline, and is not in what is previewed", g -> {
            g.step("unfold the victim's rows, and preview", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = true;
                timeline.requestRebuild();
                view(ctx).state().setPlayhead(0.5f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("the victim is in the preview, and no row is veiled", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null
                        && shown.entity(SequenceDemo.VICTIM) != null
                        && veils(ctx) == 0
                        && shownAt(ctx, "#" + headerId(ctx, "_disable_", SequenceDemo.VICTIM)) != null;
            });
            EsUiTest.clickPoint(
                    g,
                    "the no-entry sign on the victim's row",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_disable_", SequenceDemo.VICTIM)));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ disabled: the preview shown again has nobody in its place, and the rest", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return victim(ctx).disabled
                                && shown != null
                                && shown.sequence().binding(SequenceDemo.VICTIM) == null
                                && shown.entity(SequenceDemo.VICTIM) == null
                                && shown.entity(SequenceDemo.ATTACKER) != null
                                && shown.target(SequenceDemo.CAMERA) != null;
                    })
                    // the armour stand cast in the role earlier is still asked for, and the server leaves it be
                    .check(
                            "⭐ the body cast in it is not called a body the server could not find",
                            ctx -> view(ctx).preview().isCast(victim(ctx))
                                    && !view(ctx).preview().isCastMissing(victim(ctx)))
                    .check(
                            "⭐ its header and every row under it is veiled red, name and lane, and no other row",
                            ctx -> {
                                // a veil on each row's name and on its lane, and on both halves of a row's curve box
                                int own = 0;
                                int wanted = 0;
                                for (ClipTrack row : view(ctx).timeline().rows()) {
                                    if (victim(ctx).id.equals(slotOf(row))) {
                                        own++;
                                        wanted += row.editor().isExpandable() ? 4 : 2;
                                    }
                                }
                                ctx.log(own + " rows of the victim's, " + wanted + " veils wanted, " + veils(ctx)
                                        + " there");
                                return own >= 3 && veils(ctx) == wanted;
                            })
                    .check("⭐ and each veil lies over the whole of what it is on", ctx -> {
                        for (var ref : ctx.query().withClass(VEIL).list()) {
                            UIElement veil = ref.element();
                            UIElement under = veil.getParent();
                            if (under == null
                                    || Math.abs(veil.getSizeWidth() - under.getSizeWidth()) > 1f
                                    || Math.abs(veil.getSizeHeight() - under.getSizeHeight()) > 1f) {
                                ctx.log("a veil of " + veil.getSizeWidth() + " x " + veil.getSizeHeight());
                                return false;
                            }
                        }
                        return true;
                    })
                    .check("and it is something to save", ctx -> view(ctx).isDirty())
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(20_000)
                    .waitUntil("⭐ an undo has it back: no veil, and the victim in the preview again", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return !victim(ctx).disabled
                                && veils(ctx) == 0
                                && shown != null
                                && shown.entity(SequenceDemo.VICTIM) != null;
                    })
                    .step("switch the preview off, and fold the victim's rows away again", ctx -> {
                        view(ctx).preview().setOn(false);
                        // the groups after this one click rows of the camera's, which are below the pane otherwise
                        view(ctx).timeline().stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = false;
                        view(ctx).timeline().requestRebuild();
                    });
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });

        // The toolbar's switches and the buttons on an object's title are keys of the editor's keymap, heard with the
        // focus in the tab: real presses, through the keymap, on the object last clicked
        s.group("the sequence tab's buttons are keys, on the object last picked", g -> {
            CompoundTag[] before = {null};
            g.check(
                    "⭐ each button's tooltip names its key, a greyed-out one too",
                    ctx -> !ctx.el("#es_sequence_free_view").as(UIElement.class).isActive()
                            && tipsOf(ctx, "#es_sequence_preview").endsWith(" P")
                            && tipsOf(ctx, "#es_sequence_free_view").endsWith(" V")
                            && tipsOf(ctx, "#es_sequence_add_slot").endsWith(" Shift+A")
                            && tipsOf(ctx, "#es_sequence_save").endsWith(" Ctrl+S")
                            && tipsOf(ctx, "#" + headerId(ctx, "_key_", SequenceDemo.VICTIM))
                                    .endsWith(" K")
                            && tipsOf(ctx, "#" + headerId(ctx, "_disable_", SequenceDemo.VICTIM))
                                    .endsWith(" H"));
            EsUiTest.clickPoint(
                    g,
                    "the victim's title",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_group_header_", SequenceDemo.VICTIM)));
            g.check(
                            "the victim is the object picked, and nothing is previewed",
                            ctx -> view(ctx).timeline().selectedSlot() == victim(ctx)
                                    && !view(ctx).preview().isOn())
                    .key(GLFW.GLFW_KEY_P);
            g.timeoutMs(20_000).waitUntil("⭐ P: the preview is on", ctx -> {
                SequencePlayer shown = shown(ctx);
                return view(ctx).preview().isOn() && shown != null && shown.entity(SequenceDemo.VICTIM) != null;
            });
            g.key(GLFW.GLFW_KEY_V)
                    .check("⭐ V: free view is on", ctx -> view(ctx).preview().isFreeView())
                    .key(GLFW.GLFW_KEY_V)
                    .check("and off again", ctx -> !view(ctx).preview().isFreeView())
                    .key(GLFW.GLFW_KEY_H)
                    .check("⭐ H: the victim is disabled, one step of History", ctx -> victim(ctx).disabled)
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check("and an undo has it back", ctx -> !victim(ctx).disabled)
                    .key(GLFW.GLFW_KEY_C)
                    .check(
                            "C: a role is not flown, as it has no such button",
                            ctx -> !view(ctx).preview().isPiloting(victim(ctx)))
                    .key(GLFW.GLFW_KEY_B)
                    .check(
                            "⭐ B: a body of the level is being picked for the victim",
                            ctx -> view(ctx).preview().casting() == victim(ctx))
                    .key(GLFW.GLFW_KEY_B)
                    .check(
                            "and B again gives the picking up",
                            ctx -> view(ctx).preview().casting() == null)
                    .step(
                            "note the sequence as it is",
                            ctx -> before[0] = view(ctx).state().document.snapshot())
                    .key(GLFW.GLFW_KEY_K)
                    .check(
                            "⭐ K: the victim is keyed where it stands",
                            ctx -> !view(ctx).state().document.snapshot().equals(before[0])
                                    && view(ctx).isDirty())
                    .step("focus the picture", ctx -> ctx.requireUI().requestFocus(scene(ctx)))
                    .check(
                            "the focus is in the picture",
                            ctx -> isInside(ctx.requireUI().getFocusedElement(), scene(ctx)))
                    .key(GLFW.GLFW_KEY_S, GLFW.GLFW_MOD_CONTROL)
                    .check("⭐ Ctrl+S from the picture saves the sequence", ctx -> !view(ctx)
                            .isDirty())
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check(
                            "and an undo takes the key back off, one step of History",
                            ctx -> view(ctx).state().document.snapshot().equals(before[0]))
                    .step("focus the editor itself, outside the tab", ctx -> ctx.requireUI()
                            .requestFocus(EsUiTest.editor(ctx)))
                    .check(
                            "the focus is outside the tab",
                            ctx -> ctx.requireUI().getFocusedElement() != null
                                    && !isInside(ctx.requireUI().getFocusedElement(), view(ctx)))
                    .key(GLFW.GLFW_KEY_P)
                    .check(
                            "⭐ with the focus out of the tab, P is not the tab's",
                            ctx -> view(ctx).preview().isOn())
                    .step("focus the tab again", ctx -> ctx.requireUI().requestFocus(view(ctx)))
                    .key(GLFW.GLFW_KEY_P);
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ P again: the preview is off, and nothing is shown",
                            ctx -> !view(ctx).preview().isOn() && shown(ctx) == null && !SequenceEye.isHeld());
        });

        // A shake's amounts are Photon's number functions, set in Photon's own row. One read back and worked out by
        // the client is seen in the view itself: the same shake at the same moment, thrown as far as the curve says.
        s.group("a shake's amount is a number or a curve over its section, set in Photon's own row", g -> {
            float at = SequenceDemo.KILL_TIME + 0.2f;
            g.step("preview held inside the shake", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, SequenceDemo.CAMERA)).expanded = true;
                timeline.requestRebuild();
                view(ctx).state().setPlayhead(at);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("the view is the shot's and is shaken", ctx -> {
                SequencePlayer shown = shown(ctx);
                if (shown == null
                        || Math.abs(shown.time() - at) > 1e-3f
                        || !SequenceEye.isHeld()
                        || ViewOverlays.last().position.length() < 1e-4f) {
                    return false;
                }
                ctx.put(THROWN, new Vector3f(ViewOverlays.last().position));
                return true;
            });
            g.step("pick the shake", ctx -> pickShake(ctx, at));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ each of its amounts has Photon's row, with its switch between kinds", ctx -> {
                        for (String amount : List.of(
                                "scale", "frequency", "right", "up", "forward", "pitch", "yaw", "roll", "fov")) {
                            if (!ctx.exists("#es_sequence_shake_" + amount)
                                    || shownAt(ctx, "#es_sequence_shake_" + amount) == null) {
                                return false;
                            }
                        }
                        return kindSwitch(ctx).isDisplayed();
                    });
            // Photon's row reports every mouse move of a drag, and each report is written at once: nothing waits
            // unwritten for an undo to overtake, and the reports of one row are one step of History
            g.step("two changes to Sideways one after the other, as a drag reports them", ctx -> {
                        NumberFunctionConfigurator sideways =
                                ctx.el("#es_sequence_shake_right").as(NumberFunctionConfigurator.class);
                        sideways.updateValue(NumberFunction.constant(0.1f));
                        sideways.updateValue(NumberFunction.constant(0.15f));
                    })
                    .check("⭐ each written to the sequence as it is made", ctx -> ShakeValue.of(0.15f)
                            .equals(shakePoint(ctx).values.get("right")))
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the two are one step of History: an undo, and it is what it was before either", ctx -> {
                                SequenceDocument.Point shake = shakePoint(ctx);
                                return shake != null
                                        && CameraShake.IMPACT.right().equals(shake.values.get("right"));
                            })
                    .step("pick the shake again", ctx -> pickShake(ctx, at));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "its rows are back",
                            ctx -> ctx.exists("#es_sequence_shake_scale")
                                    && shownAt(ctx, "#es_sequence_shake_scale") != null
                                    && kindSwitch(ctx).isDisplayed());
            EsUiTest.clickPoint(g, "the switch beside Strength", ctx -> {
                var bounds = ElementBounds.of(kindSwitch(ctx));
                return new float[] {bounds.centerX(), bounds.centerY()};
            });
            g.waitUntil("⭐ offers a constant, a random range, a curve and a random pair of curves", ctx -> {
                // by the names Photon's own menu gives them; its curve is the one it has a word for
                List<String> kinds = menuSays(ctx, ".__menu_leaf-node__");
                ctx.log("offered " + kinds);
                return kinds.size() == 4 && kinds.containsAll(PLAIN_KINDS);
            });
            EsUiTest.clickPoint(g, "the curve", ctx -> {
                for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                    if (!PLAIN_KINDS.contains(EsUiTest.textOf(ref.element()))) {
                        UIElement entry = ref.element();
                        return new float[] {
                            entry.getPositionX() + entry.getSizeWidth() / 2f,
                            entry.getPositionY() + entry.getSizeHeight() / 2f
                        };
                    }
                }
                throw new IllegalStateException("the menu has no curve to pick");
            });
            g.timeoutMs(20_000)
                    .waitUntil("⭐ the section's strength is a curve, saved as Photon saves one", ctx -> {
                        ShakeValue scale = shakeScale(ctx);
                        if (scale == null || scale.isConstant()) {
                            return false;
                        }
                        ctx.log("saved as " + scale.function());
                        return scale.function().toString().contains("curve");
                    })
                    .waitUntil("flat at 1 as Photon first draws it, it throws the view as the number did", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        Vector3f was = ctx.get(THROWN);
                        double off = ViewOverlays.last().position.distance(was);
                        ctx.log("thrown " + ViewOverlays.last().position + ", was " + was);
                        return shown != null && Math.abs(shown.time() - at) < 1e-3f && off < was.length() * 0.02;
                    });
            g.step("a curve drawn from nothing up to 1 over the section", ctx -> view(ctx)
                    .edit("es.sequence.edit.value", () -> {
                        Curve rising = new Curve(
                                -10000f,
                                10000f,
                                0f,
                                1f,
                                "duration",
                                "scale",
                                new ECBCurves(0f, 0f, 1f / 3f, 1f / 3f, 2f / 3f, 2f / 3f, 1f, 1f));
                        shakePoint(ctx).values.put("scale", ShakeFunctions.of(rising));
                        view(ctx).state().document.touch();
                    }));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ the view is thrown as far as the curve has risen where the shake is", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceDocument.Point shake = shakePoint(ctx);
                        if (shown == null || shake == null || Math.abs(shown.time() - at) > 1e-3f) {
                            return false;
                        }
                        float risen = (at - shake.time) / shake.duration;
                        Vector3f was = ctx.get(THROWN);
                        Vector3f wanted = new Vector3f(was).mul(risen);
                        double off = ViewOverlays.last().position.distance(wanted);
                        ctx.log("thrown " + ViewOverlays.last().position + ", " + risen + " of the way through; was "
                                + was);
                        return risen > 0.2f && risen < 0.8f && off < was.length() * 0.02;
                    })
                    .step("undo both", ctx -> {
                        EsUiTest.editor(ctx).historyView.undo();
                        EsUiTest.editor(ctx).historyView.undo();
                    });
            g.timeoutMs(20_000)
                    .waitUntil("⭐ picking the curve was one step: two undos, and it is the number it was", ctx -> {
                        ShakeValue scale = shakeScale(ctx);
                        return scale != null && scale.equals(ShakeValue.of(1f));
                    })
                    .step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });

        s.group("what an event carries is typed as NBT, in the row LDLib2 has for it", g -> {
            g.step("pick the victim's event", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = true;
                timeline.requestRebuild();
            });
            g.settleMs(300).step("pick it", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.dropSelections();
                for (ClipTrack row : timeline.rows()) {
                    if (row instanceof SequenceTracks.TrackRow track
                            && track.row().type == SequenceRowTypes.EVENT
                            && track.slot() != null
                            && track.slot().name.equals(SequenceDemo.VICTIM)) {
                        float x = timeline.timeToScreenX(SequenceDemo.KILL_TIME);
                        row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
                        timeline.inspectSelection();
                    }
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ its data has the NBT row, with the button that opens it as a tree",
                            ctx -> shownAt(ctx, "#es_sequence_tag_payload_text") != null
                                    && ctx.el("#es_sequence_tag_payload")
                                            .as(TagConfigurator.class)
                                            .tagField
                                            .editButton
                                            .isDisplayed());
            g.typeInto("#es_sequence_tag_payload_text", "{damage:4,with:\"blade\"}");
            g.timeoutMs(10_000)
                    .waitUntil("⭐ typed, it is the event's data", ctx -> {
                        CompoundTag carried = eventData(ctx);
                        ctx.log("the event carries " + carried);
                        return carried != null
                                && carried.getInt("damage") == 4
                                && "blade".equals(carried.getString("with"));
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(10_000)
                    .waitUntil("⭐ one step: an undo, and it carries what it did", ctx -> {
                        CompoundTag carried = eventData(ctx);
                        return carried != null && !carried.contains("damage");
                    })
                    .step("fold the victim's rows away again", ctx -> {
                        view(ctx).timeline().stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = false;
                        view(ctx).timeline().requestRebuild();
                    });
        });

        // The event picked from the director's own: a row per parameter of it, a body one an object picked or dragged
        // there by its title, a number the field a pin of a number has
        s.group("a director's event is picked from its script, each of its parameters a row of its own", g -> {
            g.step("the sequence directed by a script with an event of two parameters", ctx -> {
                registerStrikeDirector();
                view(ctx)
                        .edit(
                                "es.sequence.edit.director",
                                () -> view(ctx).state().document.setDirector(STRIKE_DIRECTOR));
            });
            g.step("pick the victim's event", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = true;
                timeline.requestRebuild();
            });
            g.settleMs(300).step("pick it", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.dropSelections();
                for (ClipTrack row : timeline.rows()) {
                    if (row instanceof SequenceTracks.TrackRow track
                            && track.row().type == SequenceRowTypes.EVENT
                            && track.slot() != null
                            && track.slot().name.equals(SequenceDemo.VICTIM)) {
                        float x = timeline.timeToScreenX(SequenceDemo.KILL_TIME);
                        row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
                        timeline.inspectSelection();
                    }
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "its name is picked from a list, and its own name carries NBT: the director has no such event",
                            ctx -> shownAt(ctx, "#es_sequence_event_name") != null
                                    && shownAt(ctx, "#es_sequence_tag_payload_text") != null);
            g.step("pick the director's event", ctx -> ctx.el("#es_sequence_event_name")
                    .as(SearchComponentConfigurator.class)
                    .searchComponent
                    .setSelected(STRIKE, true));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a row for each of its parameters, and no NBT row",
                            ctx -> shownAt(ctx, "#es_sequence_event_object_" + STRUCK) != null
                                    && shownAt(ctx, "#es_sequence_event_value_" + DAMAGE) != null
                                    && !ctx.exists("#es_sequence_tag_payload_text"));
            // the key is the victim's, and its parameter named as the attacker: by name, not the key's own object
            g.check(
                    "⭐ its body parameter takes the object of its own name before anything is picked",
                    ctx -> attackerId(ctx)
                            .equals(SequenceRowTypes.objectsOf(victimEvent(ctx).values)
                                    .get(STRUCK)));
            g.step("type 7 into its number", ctx -> numberIn(ctx, "#es_sequence_event_value_" + DAMAGE)
                    .textField
                    .setText("7", true));
            g.timeoutMs(10_000).waitUntil("⭐ the number is the event's, as a pin saves one", ctx -> {
                Object value = EventParams.decode(
                        TypeHandles.FLOAT, payloadOf(victimEvent(ctx)).get(DAMAGE));
                ctx.log("damage " + value + " in " + payloadOf(victimEvent(ctx)));
                return value instanceof Float damage && damage == 7f;
            });
            // a real drag: down on the victim's title, out of it with the button held, up on the parameter's row
            float[] from = new float[2];
            g.step("the button down on the victim's title", ctx -> {
                var bounds = ElementBounds.of(ctx.el("#" + headerId(ctx, "_group_header_", SequenceDemo.VICTIM))
                        .as(UIElement.class));
                from[0] = bounds.x() + 30;
                from[1] = bounds.centerY();
                ctx.input().moveTo(from[0], from[1]);
                ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
            });
            g.step("out of it", ctx -> ctx.input().dragTo(from[0], from[1] + 40, Keys.MOUSE_LEFT));
            g.step("onto the parameter's row, and let go", ctx -> {
                float[] to = shownAt(ctx, "#es_sequence_event_object_" + STRUCK);
                ctx.input().dragTo(to[0], to[1], Keys.MOUSE_LEFT);
                ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT);
            });
            g.timeoutMs(10_000).waitUntil("⭐ dropped there, the parameter takes the victim", ctx -> victim(ctx)
                    .id
                    .equals(SequenceRowTypes.objectsOf(victimEvent(ctx).values).get(STRUCK)));
            g.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(10_000).waitUntil("⭐ one step: undone, it takes the attacker again", ctx -> attackerId(ctx)
                    .equals(SequenceRowTypes.objectsOf(victimEvent(ctx).values).get(STRUCK)));
            g.step("undo the number, the pick and the director", ctx -> {
                var history = EsUiTest.editor(ctx).historyView;
                history.undo();
                history.undo();
                history.undo();
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the event is the demo's again",
                            ctx -> view(ctx).state().document.director().isEmpty()
                                    && SequenceDemo.KILL.equals(victimEvent(ctx).text("name")));
            g.step("fold the victim's rows away again", ctx -> {
                view(ctx).timeline().stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = false;
                view(ctx).timeline().requestRebuild();
            });
        });

        // What an execution is made of in the editor: an animation section bent onto another object (its warp targets
        // picked as an event's objects are), an event that the preview fires too, and where a role's stand-in stands
        s.group(
                "an animation is bent onto an object picked or dragged there, and an event is marked for the preview",
                g -> {
                    g.step("give the attacker an animation section, and unfold its rows", ctx -> {
                        SequenceDocument document = view(ctx).state().document;
                        view(ctx).edit("es.sequence.edit.add_track", () -> {
                            SequenceDocument.Row lunge = SequenceRowTypes.create(SequenceRowTypes.ANIMATION);
                            SequenceDocument.Point section = new SequenceDocument.Point(0.5f);
                            section.duration = 1f;
                            SequenceRowTypes.ANIMATION
                                    .values()
                                    .forEach(field -> section.values.put(field.key(), field.initial()));
                            section.values.put(SequenceRowTypes.ANIMATION_KIND, AnimationTrack.Kind.MONTAGE.name());
                            section.values.put("animation", "estest:lunge");
                            lunge.points.add(section);
                            document.addRow(document.slot(SequenceDemo.ATTACKER), lunge);
                        });
                        var timeline = view(ctx).timeline();
                        timeline.stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = true;
                        timeline.requestRebuild();
                    });
                    g.settleMs(300).step("pick the section", ctx -> {
                        var timeline = view(ctx).timeline();
                        timeline.dropSelections();
                        for (ClipTrack row : timeline.rows()) {
                            if (row instanceof SequenceTracks.TrackRow track
                                    && track.row().type == SequenceRowTypes.ANIMATION
                                    && track.slot() != null
                                    && track.slot().name.equals(SequenceDemo.ATTACKER)) {
                                float x = timeline.timeToScreenX(1f);
                                row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
                                timeline.inspectSelection();
                            }
                        }
                    });
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "⭐ the section has rows for how it carries the body and for its warp targets",
                                    ctx -> shownAt(ctx, "#es_sequence_field_mix") != null
                                            && shownAt(ctx, "#es_sequence_field_turn") != null
                                            && shownAt(ctx, "#es_sequence_warp_add") != null);
                    EsUiTest.clickPoint(g, "the warp targets' +", ctx -> shownAt(ctx, "#es_sequence_warp_add"));
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "⭐ a warp target is added, at the one object it can bend toward, not its own body",
                                    ctx -> attackerWarps(ctx).size() == 1
                                            && attackerWarps(ctx)
                                                    .getFirst()
                                                    .object()
                                                    .equals(victim(ctx).id))
                            .step("set it to no object", ctx -> {
                                @SuppressWarnings("unchecked")
                                SelectorConfigurator<String> object =
                                        ctx.el("#es_sequence_warp_object").as(SelectorConfigurator.class);
                                object.selector.setSelected(EventTrack.NOBODY.toString(), true);
                            });
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "at nobody",
                                    ctx -> attackerWarps(ctx).size() == 1
                                            && EventTrack.NOBODY.equals(attackerWarps(ctx)
                                                    .getFirst()
                                                    .object()));
                    // a real drag, as onto an event's object row
                    float[] from = new float[2];
                    g.step("the button down on the victim's title", ctx -> {
                        var bounds = ElementBounds.of(ctx.el("#" + headerId(ctx, "_group_header_", SequenceDemo.VICTIM))
                                .as(UIElement.class));
                        from[0] = bounds.x() + 30;
                        from[1] = bounds.centerY();
                        ctx.input().moveTo(from[0], from[1]);
                        ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
                    });
                    g.step("out of it", ctx -> ctx.input().dragTo(from[0], from[1] + 40, Keys.MOUSE_LEFT));
                    g.step("onto the warp target's object, and let go", ctx -> {
                        float[] to = shownAt(ctx, "#es_sequence_warp_object");
                        ctx.input().dragTo(to[0], to[1], Keys.MOUSE_LEFT);
                        ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT);
                    });
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "⭐ dropped there, it bends toward the victim",
                                    ctx -> attackerWarps(ctx).size() == 1
                                            && attackerWarps(ctx)
                                                    .getFirst()
                                                    .object()
                                                    .equals(victim(ctx).id))
                            .check("⭐ and the sequence played has it on the section", ctx -> {
                                Sequence played = view(ctx).state().document.toSequence();
                                for (SequenceTrack track :
                                        played.binding(SequenceDemo.ATTACKER).tracks()) {
                                    if (track instanceof AnimationTrack animation) {
                                        return animation
                                                                .sections()
                                                                .getFirst()
                                                                .warps()
                                                                .size()
                                                        == 1
                                                && animation
                                                        .sections()
                                                        .getFirst()
                                                        .warps()
                                                        .getFirst()
                                                        .object()
                                                        .equals(victim(ctx).id);
                                    }
                                }
                                return false;
                            })
                            .step("undo the drag, the none, the add and the section", ctx -> {
                                var history = EsUiTest.editor(ctx).historyView;
                                history.undo();
                                history.undo();
                                history.undo();
                                history.undo();
                            });
                    g.timeoutMs(10_000)
                            .waitUntil("⭐ each its own step: the attacker has no animation again", ctx -> {
                                for (SequenceDocument.Row row :
                                        view(ctx).state().document.slot(SequenceDemo.ATTACKER).rows) {
                                    if (row.type == SequenceRowTypes.ANIMATION) {
                                        return false;
                                    }
                                }
                                return true;
                            })
                            .step("fold the attacker's rows, unfold the victim's", ctx -> {
                                var timeline = view(ctx).timeline();
                                timeline.stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = false;
                                timeline.stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = true;
                                timeline.requestRebuild();
                            });
                    g.settleMs(300).step("pick the victim's event", ctx -> {
                        var timeline = view(ctx).timeline();
                        timeline.dropSelections();
                        for (ClipTrack row : timeline.rows()) {
                            if (row instanceof SequenceTracks.TrackRow track
                                    && track.row().type == SequenceRowTypes.EVENT
                                    && track.slot() != null
                                    && track.slot().name.equals(SequenceDemo.VICTIM)) {
                                float x = timeline.timeToScreenX(SequenceDemo.KILL_TIME);
                                row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
                                timeline.inspectSelection();
                            }
                        }
                    });
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "its switch for the preview is there, and off",
                                    ctx -> shownAt(ctx, "#es_sequence_field_inPreview") != null
                                            && !victimEvent(ctx).flag("inPreview"));
                    EsUiTest.clickPoint(g, "the switch", ctx -> {
                        var toggle = ctx.el("#es_sequence_field_inPreview").as(BooleanConfigurator.class).toggle;
                        // the box, at the toggle's left; the rest of it is empty
                        var bounds = ElementBounds.of(toggle);
                        return new float[] {bounds.x() + bounds.height() / 2f, bounds.centerY()};
                    });
                    g.timeoutMs(10_000)
                            .waitUntil("⭐ switched on, the key fires in the preview too", ctx -> {
                                if (!victimEvent(ctx).flag("inPreview")) {
                                    return false;
                                }
                                for (SequenceTrack track : view(ctx)
                                        .state()
                                        .document
                                        .toSequence()
                                        .binding(SequenceDemo.VICTIM)
                                        .tracks()) {
                                    if (track instanceof EventTrack events) {
                                        return events.keys().getFirst().inPreview();
                                    }
                                }
                                return false;
                            })
                            .step(
                                    "undo",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo());
                    g.timeoutMs(10_000).waitUntil("undone, it is off", ctx -> !victimEvent(ctx)
                            .flag("inPreview"));
                    EsUiTest.clickPoint(
                            g,
                            "the victim's title",
                            ctx -> shownAt(ctx, "#" + headerId(ctx, "_group_header_", SequenceDemo.VICTIM)));
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "its stand-in's place is in Details",
                                    ctx -> shownAt(ctx, "#es_sequence_slot_stand_in_at") != null
                                            && shownAt(ctx, "#es_sequence_slot_stand_in_yaw") != null)
                            .step("type 2.5 into where it stands to the left", ctx -> numberIn(
                                            ctx, "#es_sequence_slot_stand_in_at")
                                    .textField
                                    .setText("2.5", true));
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "⭐ the role's stand-in stands there, saved with the sequence",
                                    ctx -> view(ctx)
                                                    .state()
                                                    .document
                                                    .toSequence()
                                                    .binding(SequenceDemo.VICTIM)
                                                    .standIn()
                                                    .x()
                                            == 2.5f)
                            .step("undo, and fold the victim's rows away again", ctx -> {
                                EsUiTest.editor(ctx).historyView.undo();
                                view(ctx).timeline().stateOf(header(ctx, SequenceDemo.VICTIM)).expanded = false;
                                view(ctx).timeline().requestRebuild();
                            });
                    g.timeoutMs(10_000).waitUntil("undone, it stands at the origin", ctx -> view(ctx)
                            .state()
                            .document
                            .toSequence()
                            .binding(SequenceDemo.VICTIM)
                            .standIn()
                            .equals(SequenceBinding.StandIn.ORIGIN));
                });

        // The view flown as a camera is the camera's own: where a flight takes it the camera is keyed at the playhead,
        // the whole flight one step of History, and wherever the playhead goes the view is put where its keys have it.
        s.group(
                "a camera that is flown is keyed where the flight takes it, and looked through as the playhead goes",
                g -> {
                    g.step(
                            "to the blow, with no preview on",
                            ctx -> view(ctx).state().setPlayhead(SequenceDemo.KILL_TIME));
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "the plane on the camera's row is in the timeline's pane",
                                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_pilot_", SequenceDemo.CAMERA)) != null);
                    EsUiTest.clickPoint(
                            g,
                            "the plane on the camera's row",
                            ctx -> shownAt(ctx, "#" + headerId(ctx, "_pilot_", SequenceDemo.CAMERA)));
                    // 1.6, 1.5, 1.4 is the demo's own key for its camera at the blow
                    g.timeoutMs(20_000)
                            .waitUntil(
                                    "⭐ the preview and free view come on with it, and the view is where the camera's key has"
                                            + " it",
                                    ctx -> {
                                        SequencePlayer shown = shown(ctx);
                                        var preview = view(ctx).preview();
                                        if (shown == null
                                                || !preview.isFlying()
                                                || !preview.isPiloting(view(ctx)
                                                        .state()
                                                        .document
                                                        .slot(SequenceDemo.CAMERA))) {
                                            return false;
                                        }
                                        double off = FreeCamera.position()
                                                .distanceTo(shown.origin().toLevel(1.6f, 1.5f, 1.4f));
                                        ctx.log("the view is " + off + " from the camera's key at the blow");
                                        return off < 0.02;
                                    });
                    g.step("the playhead to the top", ctx -> view(ctx).state().setPlayhead(0f));
                    // asked of the camera the preview plays, held at that moment: not of the keys the view is put from
                    g.timeoutMs(20_000).waitUntil("⭐ the view goes where the camera is at that moment", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        SequenceTarget camera = shown == null ? null : shown.target(SequenceDemo.CAMERA);
                        if (camera == null || camera.local() == null || Math.abs(shown.time()) > 1e-3f) {
                            return false;
                        }
                        Vec3 placed = camera.local().placedPosition();
                        double off = FreeCamera.position().distanceTo(placed);
                        double moved = placed.distanceTo(shown.origin().toLevel(1.6f, 1.5f, 1.4f));
                        ctx.log("the view is " + off + " from the camera, which is " + moved
                                + " from where it is at the blow");
                        // somewhere else than at the blow, or the view staying put would pass for following
                        return off < 0.02 && moved > 0.1;
                    });
                    // The view has no roll, so a flight says nothing of the camera's: a Dutch angle is the author's,
                    // and flying through its key must leave it.
                    g.step("give the camera a Dutch angle at this moment", ctx -> view(ctx)
                            .edit("es.sequence.edit.value", () -> {
                                SequenceDocument document = view(ctx).state().document;
                                document.keyRoll(document.slot(SequenceDemo.CAMERA), 0f, 12f);
                            }));
                    float[] at = new float[2];
                    g.step("the right button down in the picture", ctx -> {
                        ctx.put(FLOWN_TO, FreeCamera.position());
                        ctx.put(KEYS_WAS, cameraKeys(ctx).points.size());
                        var bounds = ElementBounds.of(
                                ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class));
                        at[0] = bounds.centerX();
                        at[1] = bounds.centerY();
                        ctx.input().moveTo(at[0], at[1]);
                        ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_RIGHT);
                    });
                    g.step("nudge", ctx -> ctx.input().dragTo(at[0] + 1, at[1], Keys.MOUSE_RIGHT));
                    g.step("twenty pixels right", ctx -> ctx.input().dragTo(at[0] + 20, at[1], Keys.MOUSE_RIGHT));
                    g.step("hold W", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_W, 0));
                    g.timeoutMs(20_000)
                            .waitUntil(
                                    "flown on, a block and more",
                                    ctx -> FreeCamera.position().distanceTo(ctx.<Vec3>get(FLOWN_TO)) > 1.0)
                            // the transport's keys work with the right button down: a flight keys where it began,
                            // not at every moment a playhead moved under it passes
                            .step(
                                    "the playhead is moved on under the flight",
                                    ctx -> view(ctx).state().setPlayhead(0.5f))
                            .waitUntil(
                                    "flown on further, with the playhead elsewhere",
                                    ctx -> FreeCamera.position().distanceTo(ctx.<Vec3>get(FLOWN_TO)) > 2.0)
                            .step("the playhead back", ctx -> view(ctx).state().setPlayhead(0f))
                            // noted with the right button still down: once it is up the view is put where the keys
                            // have it, and a key compared with the view then could not differ from it
                            .step(
                                    "let go of W, note where the flight has got to, and let go of the right button",
                                    ctx -> {
                                        ctx.input().keyUp(GLFW.GLFW_KEY_W, 0);
                                        ctx.put(FLEW_TO, FreeCamera.position());
                                        ctx.put(TURNED, new float[] {FreeCamera.yaw(), FreeCamera.pitch()});
                                        ctx.input().mouseUp(at[0] + 20, at[1], Keys.MOUSE_RIGHT);
                                    })
                            .waitUntil("flying no more", ctx -> !SequenceScenePanel.isCameraMoving());
                    g.timeoutMs(10_000)
                            .waitUntil(
                                    "⭐ the camera is keyed at the playhead where the flight got to, looking as it looked",
                                    ctx -> {
                                        SequenceDocument.Row transform = SequenceDocument.transform(
                                                view(ctx).state().document.slot(SequenceDemo.CAMERA));
                                        SequenceDocument.Point key = keyAt(cameraKeys(ctx), 0f);
                                        SequenceDocument.Point facing =
                                                transform == null ? null : keyAt(transform.children.get(1), 0f);
                                        var origin = view(ctx).preview().origin();
                                        if (key == null || facing == null || origin == null) {
                                            return false;
                                        }
                                        Vec3 flewTo = ctx.get(FLEW_TO);
                                        float[] looked = ctx.get(TURNED);
                                        Vec3 keyed = origin.toLevel(key.number("x"), key.number("y"), key.number("z"));
                                        double off = keyed.distanceTo(flewTo);
                                        float yawOff = Mth.degreesDifferenceAbs(
                                                origin.yaw() + facing.number("yaw"), looked[0]);
                                        float pitchOff = Math.abs(facing.number("pitch") - looked[1]);
                                        ctx.log("keyed " + off + " from where the flight got to, turned " + yawOff
                                                + " and " + pitchOff + " degrees from how it looked");
                                        return off < 0.01
                                                && yawOff < 0.05f
                                                && pitchOff < 0.05f
                                                && flewTo.distanceTo(ctx.<Vec3>get(FLOWN_TO)) > 1.0;
                                    })
                            .settleMs(300)
                            .check(
                                    "and let go of, the view stays where it was flown to",
                                    ctx -> FreeCamera.position().distanceTo(ctx.<Vec3>get(FLEW_TO)) < 0.01)
                            .check(
                                    "⭐ keyed where the flight began and at no moment the playhead passed, and the"
                                            + " Dutch angle is as it was given",
                                    ctx -> {
                                        SequenceDocument.Point roll = keyAt(cameraRoll(ctx), 0f);
                                        return keyAt(cameraKeys(ctx), 0.5f) == null
                                                && roll != null
                                                && Math.abs(roll.number("value") - 12f) < 1e-3f;
                                    })
                            .step(
                                    "undo",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil(
                                    "⭐ one step of History takes the whole flight back, and the view with it",
                                    ctx -> FreeCamera.position().distanceTo(ctx.<Vec3>get(FLOWN_TO)) < 0.02
                                            && cameraKeys(ctx).points.size() == ctx.<Integer>get(KEYS_WAS))
                            .step(
                                    "undo the Dutch angle",
                                    ctx -> EsUiTest.editor(ctx).historyView.undo())
                            .waitUntil("the camera is as it was before any of this", ctx -> {
                                SequenceDocument.Point roll = keyAt(cameraRoll(ctx), 0f);
                                return roll == null || Math.abs(roll.number("value") - 12f) > 1e-3f;
                            });
                    EsUiTest.clickPoint(
                            g,
                            "the plane again",
                            ctx -> shownAt(ctx, "#" + headerId(ctx, "_pilot_", SequenceDemo.CAMERA)));
                    g.timeoutMs(10_000)
                            .waitUntil("⭐ let go of: the camera is flown no more, and free view is as it was", ctx -> {
                                var preview = view(ctx).preview();
                                return preview.piloted() == null && preview.isFreeView() && preview.isFlying();
                            });
                    g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
                    g.timeoutMs(20_000)
                            .waitUntil("nothing is shown", ctx -> shown(ctx) == null && !FreeCamera.active());
                });

        // A length is fitted to what it holds: the sequence's to its last key or section, a section's to its animation.
        // A section says which kind of animation it plays first, and is offered only that kind's picker
        s.group("the sequence's length fits what is keyed, and a section's its animation, picked by its kind", g -> {
            g.teardown("the montage taken out of the library", ctx -> {
                var provider = EsUiTest.fileProvider(MontageResource.INSTANCE);
                if (ctx.get(FIT_MONTAGE) instanceof IResourcePath path && provider != null) {
                    provider.removeResource(path);
                }
            });
            g.step("the sequence made 10 seconds long, and nothing picked", ctx -> {
                ctx.put(LENGTH_WAS, view(ctx).state().document.duration());
                view(ctx)
                        .edit(
                                "es.sequence.edit.duration",
                                () -> view(ctx).state().document.setDuration(10f));
                view(ctx).timeline().dropSelections();
                view(ctx).timeline().inspectSelection();
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "Details has the length, with a button to fit it",
                            ctx -> shownAt(ctx, "#es_sequence_fit_duration") != null);
            EsUiTest.clickPoint(g, "Fit to Content", ctx -> shownAt(ctx, "#es_sequence_fit_duration"));
            g.timeoutMs(10_000).waitUntil("⭐ the length is where the last thing keyed ends", ctx -> {
                SequenceDocument document = view(ctx).state().document;
                ctx.log("length " + document.duration() + ", content " + document.contentEnd());
                return document.duration() == document.contentEnd() && document.duration() < 10f;
            });
            g.step("undo the fit and the 10 seconds", ctx -> {
                var history = EsUiTest.editor(ctx).historyView;
                history.undo();
                history.undo();
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ each its own step: the length is the demo's again",
                            ctx -> view(ctx).state().document.duration() == ctx.<Float>get(LENGTH_WAS));
            g.step("a montage of 1.6 seconds in the library, and an empty section on the attacker", ctx -> {
                var provider = EsUiTest.fileProvider(MontageResource.INSTANCE);
                ctx.require("a library to write the montage into", provider != null);
                IResourcePath path = provider.createSubPath(FIT_MONTAGE_NAME);
                provider.addResource(
                        path,
                        new DynamicMontage("estest:fit_clip", MontageSlotTrack.DEFAULT_SLOT, 0f, 0f, 1f).build(1.6f));
                ctx.put(FIT_MONTAGE, path);
                SequenceDocument document = view(ctx).state().document;
                view(ctx).edit("es.sequence.edit.add_track", () -> {
                    SequenceDocument.Row row = SequenceRowTypes.create(SequenceRowTypes.ANIMATION);
                    SequenceDocument.Point section = new SequenceDocument.Point(0.5f);
                    section.duration = 1f;
                    SequenceRowTypes.ANIMATION
                            .values()
                            .forEach(field -> section.values.put(field.key(), field.initial()));
                    row.points.add(section);
                    document.addRow(document.slot(SequenceDemo.ATTACKER), row);
                });
                view(ctx).timeline().stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = true;
                view(ctx).timeline().requestRebuild();
            });
            g.settleMs(300).step("pick the section", ctx -> pickAttackerSection(ctx, 1f));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a clip by default: its kind, and the clip picker alone",
                            ctx -> shownAt(ctx, "#es_sequence_animation_kind") != null
                                    && shownAt(ctx, "#es_sequence_animation_clip") != null
                                    && !ctx.exists("#es_sequence_animation_montage"))
                    .step(
                            "make it a montage",
                            ctx -> kindRow(ctx).selector.setSelected(AnimationTrack.Kind.MONTAGE, true));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the montage picker alone, and the section a montage's",
                            ctx -> shownAt(ctx, "#es_sequence_animation_montage") != null
                                    && !ctx.exists("#es_sequence_animation_clip")
                                    && SequenceRowTypes.animationKindOf(attackerSection(ctx).values)
                                            == AnimationTrack.Kind.MONTAGE)
                    .check("nothing to fit to yet: the button is greyed out", ctx -> !ctx.el(
                                    "#es_sequence_fit_animation")
                            .as(UIElement.class)
                            .isActive());
            EsUiTest.clickPoint(g, "the montage's box", ctx -> {
                List<UIElement> boxes = EsUiTest.descendantsWithIdPrefix(
                        ctx.el("#es_sequence_animation_montage").as(UIElement.class), "es_asset_pick");
                if (boxes.isEmpty()) {
                    return null;
                }
                var bounds = ElementBounds.of(boxes.getFirst());
                return new float[] {bounds.centerX(), bounds.centerY()};
            });
            g.waitUntil("the library's picker", ctx -> picker(ctx) != null)
                    .step("the montage picked in it", ctx -> pickMontage(ctx, (IResourcePath) ctx.get(FIT_MONTAGE)));
            EsUiTest.clickPoint(g, "Confirm", EsUiTest.at(".__confirm-button__"));
            g.timeoutMs(10_000).waitUntil("⭐ picked, the section is as long as the montage", ctx -> {
                SequenceDocument.Point section = attackerSection(ctx);
                ctx.log(section.text("animation") + " for " + section.duration);
                return section.text("animation").contains(FIT_MONTAGE_NAME)
                        && Math.abs(section.duration - 1.6f) < 1e-3f;
            });
            g.step(
                    "play it twice as fast",
                    ctx -> numberIn(ctx, "#es_sequence_field_rate").textField.setText("2", true));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a length that was fitted stays fitted: half as long",
                            ctx -> Math.abs(attackerSection(ctx).duration - 0.8f) < 1e-3f);
            g.step("give it a length by hand, then the rate back", ctx -> {
                SequenceDocument.Point section = attackerSection(ctx);
                view(ctx).edit("es.sequence.edit.resize", () -> {
                    section.duration = 1.2f;
                    view(ctx).state().document.touch();
                });
                numberIn(ctx, "#es_sequence_field_rate").textField.setText("1", true);
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a length given by hand is left as it is",
                            ctx -> Math.abs(attackerSection(ctx).duration - 1.2f) < 1e-3f
                                    && attackerSection(ctx).number("rate") == 1f);
            EsUiTest.clickPoint(g, "Fit to Animation", ctx -> shownAt(ctx, "#es_sequence_fit_animation"));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ fitted again, and played as a montage of that length", ctx -> {
                        if (Math.abs(attackerSection(ctx).duration - 1.6f) >= 1e-3f) {
                            return false;
                        }
                        for (SequenceTrack track : view(ctx)
                                .state()
                                .document
                                .toSequence()
                                .binding(SequenceDemo.ATTACKER)
                                .tracks()) {
                            if (track instanceof AnimationTrack animation) {
                                AnimationTrack.Section section =
                                        animation.sections().getFirst();
                                return section.kind() == AnimationTrack.Kind.MONTAGE
                                        && Math.abs(section.duration() - 1.6f) < 1e-3f;
                            }
                        }
                        return false;
                    })
                    .step("back to a clip", ctx -> kindRow(ctx).selector.setSelected(AnimationTrack.Kind.CLIP, true));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the montage is put aside: it is no clip",
                            ctx -> shownAt(ctx, "#es_sequence_animation_clip") != null
                                    && attackerSection(ctx).text("animation").isEmpty());
            g.step("undo the clip, the fit, the rate, the length, the rate, the pick and the montage", ctx -> {
                var history = EsUiTest.editor(ctx).historyView;
                for (int i = 0; i < 7; i++) {
                    history.undo();
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "undone, an empty clip section of a second",
                            ctx -> attackerSection(ctx).text("animation").isEmpty()
                                    && SequenceRowTypes.animationKindOf(attackerSection(ctx).values)
                                            == AnimationTrack.Kind.CLIP
                                    && attackerSection(ctx).duration == 1f);
        });

        // A track is dragged by its header among its object's tracks, an object by its title among the objects; and
        // a button that waits for a body to be picked in the picture is lit while it waits
        s.group("tracks and objects are dragged into another order, and picking a body is lit while it waits", g -> {
            // folded, as it is not by default: a state lost on the way comes back unfolded
            g.step("the attacker's movement folded", ctx -> {
                var timeline = view(ctx).timeline();
                timeline.stateOf(attackerTrack(ctx, SequenceRowTypes.TRANSFORM)).expanded = false;
                timeline.requestRebuild();
            });
            float[] from = new float[2];
            g.settleMs(300).step("the button down on the animation's header", ctx -> {
                var bounds = ElementBounds.of(headerRow(ctx, attackerTrack(ctx, SequenceRowTypes.ANIMATION)));
                from[0] = bounds.x() + 40;
                from[1] = bounds.centerY();
                ctx.input().moveTo(from[0], from[1]);
                ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
            });
            g.step("out of it", ctx -> ctx.input().dragTo(from[0], from[1] - 20, Keys.MOUSE_LEFT));
            g.check(
                    "the animation's track is being dragged",
                    ctx -> view(ctx).getModularUI().getDragHandler().draggingObject != null);
            g.step("onto the movement's header, and let go", ctx -> {
                var bounds = ElementBounds.of(headerRow(ctx, attackerTrack(ctx, SequenceRowTypes.TRANSFORM)));
                ctx.input().dragTo(bounds.x() + 40, bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.x() + 40, bounds.centerY(), Keys.MOUSE_LEFT);
            });
            g.timeoutMs(10_000)
                    .waitUntil("⭐ the animation is the attacker's first track now, and still the one picked", ctx -> {
                        List<SequenceDocument.Row> rows =
                                view(ctx).state().document.slot(SequenceDemo.ATTACKER).rows;
                        ClipTrack animation = attackerTrack(ctx, SequenceRowTypes.ANIMATION);
                        ctx.log("rows "
                                + rows.stream().map(row -> row.type.id()).toList() + ", picked "
                                + (animation != null && view(ctx).timeline().isTrackSelected(animation)));
                        return rows.getFirst().type == SequenceRowTypes.ANIMATION
                                && animation != null
                                && view(ctx).timeline().isTrackSelected(animation);
                    })
                    .check("⭐ the movement is still folded, in its new place", ctx -> !view(ctx)
                            .timeline()
                            .stateOf(attackerTrack(ctx, SequenceRowTypes.TRANSFORM))
                            .expanded);
            g.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ one step: the movement is first again, and still folded",
                            ctx -> attackerTrack(ctx, SequenceRowTypes.TRANSFORM) != null
                                    && !view(ctx)
                                            .timeline()
                                            .stateOf(attackerTrack(ctx, SequenceRowTypes.TRANSFORM))
                                            .expanded
                                    && view(ctx)
                                                    .state()
                                                    .document
                                                    .slot(SequenceDemo.ATTACKER)
                                                    .rows
                                                    .getFirst()
                                                    .type
                                            == SequenceRowTypes.TRANSFORM);
            g.settleMs(300).step("the button down on the victim's title", ctx -> {
                var bounds = ElementBounds.of(ctx.el("#" + headerId(ctx, "_group_header_", SequenceDemo.VICTIM))
                        .as(UIElement.class));
                from[0] = bounds.x() + 30;
                from[1] = bounds.centerY();
                ctx.input().moveTo(from[0], from[1]);
                ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
            });
            g.step("out of it", ctx -> ctx.input().dragTo(from[0], from[1] - 20, Keys.MOUSE_LEFT));
            g.step("onto the attacker's header, and let go", ctx -> {
                var bounds = ElementBounds.of(headerRow(ctx, header(ctx, SequenceDemo.ATTACKER)));
                ctx.input().dragTo(bounds.x() + 40, bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.x() + 40, bounds.centerY(), Keys.MOUSE_LEFT);
            });
            g.timeoutMs(10_000).waitUntil("⭐ the victim is the object before the attacker now", ctx -> {
                List<SequenceDocument.Slot> slots = view(ctx).state().document.slots();
                return slots.indexOf(victim(ctx))
                        < slots.indexOf(view(ctx).state().document.slot(SequenceDemo.ATTACKER));
            });
            g.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
            g.timeoutMs(10_000).waitUntil("⭐ one step: the attacker is first again", ctx -> view(ctx)
                    .state()
                    .document
                    .slots()
                    .getFirst()
                    .name
                    .equals(SequenceDemo.ATTACKER));
            EsUiTest.clickPoint(
                    g,
                    "the attacker's pick button",
                    ctx -> shownAt(ctx, "#" + headerId(ctx, "_cast_", SequenceDemo.ATTACKER)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ waiting for a body, the button is lit",
                            ctx -> view(ctx)
                                            .preview()
                                            .isCasting(
                                                    view(ctx).state().document.slot(SequenceDemo.ATTACKER))
                                    && isLit(ctx, "#" + headerId(ctx, "_cast_", SequenceDemo.ATTACKER)));
            EsUiTest.clickPoint(
                    g, "it again", ctx -> shownAt(ctx, "#" + headerId(ctx, "_cast_", SequenceDemo.ATTACKER)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ pressed again it waits no more, and is not lit",
                            ctx -> view(ctx).preview().casting() == null
                                    && !isLit(ctx, "#" + headerId(ctx, "_cast_", SequenceDemo.ATTACKER)))
                    .step("nothing picked, and a body to lay the preview on picked", ctx -> {
                        pickNothing(ctx);
                        view(ctx).preview().beginPlacing();
                    });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the origin's On a Body is lit meanwhile", ctx -> isLit(ctx, "#es_sequence_origin_pick"))
                    .step("give it up", ctx -> view(ctx).preview().stopPlacing());
            g.timeoutMs(10_000)
                    .waitUntil("and not lit after", ctx -> !isLit(ctx, "#es_sequence_origin_pick"))
                    .step("undo the section, and fold the attacker's rows away", ctx -> {
                        EsUiTest.editor(ctx).historyView.undo();
                        view(ctx).timeline().stateOf(header(ctx, SequenceDemo.ATTACKER)).expanded = false;
                        view(ctx).timeline().requestRebuild();
                    });
            g.timeoutMs(10_000).waitUntil("the attacker has no animation again", ctx -> {
                for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceDemo.ATTACKER).rows) {
                    if (row.type == SequenceRowTypes.ANIMATION) {
                        return false;
                    }
                }
                return true;
            });
        });

        // Where the preview is laid out is the tab's to say: where its author stands, or on a body picked in the
        // picture; and in front of them again when it is asked for no more.
        s.group("the preview is laid out where its tab asks", g -> {
            g.teardown("take the body away", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                Integer id = ctx.get(PLACED_ON);
                if (server != null && id != null) {
                    server.execute(() -> server.getAllLevels().forEach(level -> {
                        if (level.getEntity(id) instanceof ArmorStand stand) {
                            stand.discard();
                        }
                    }));
                }
            });
            g.step("preview again", ctx -> {
                view(ctx).state().setPlayhead(1.0f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("left to itself, laid out four blocks in front of the player", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && shown.origin().position().distanceTo(inFrontOfThePlayer(ctx)) < 0.05;
            });
            // doc 69 §32: the origin is one group in Details, the sequence's own rows
            g.step("nothing picked: the sequence's own rows", ctx -> pickNothing(ctx));
            g.waitUntil(
                    "⭐ Details says where it is laid out, with nowhere to go back to yet",
                    ctx -> displayed(ctx, "#es_sequence_origin_here")
                            && EsUiTest.textOf(
                                            ctx.el("#es_sequence_origin_says").as(UIElement.class))
                                    .contains("In front of you")
                            && !ctx.el("#es_sequence_origin_back")
                                    .as(UIElement.class)
                                    .isActive());
            EsUiTest.clickPoint(g, "Here, in the origin's rows", ctx -> shownAt(ctx, "#es_sequence_origin_here"));
            g.timeoutMs(20_000).waitUntil("⭐ laid out where the player stands, facing as they face", ctx -> {
                SequencePlayer shown = shown(ctx);
                var player = ctx.mc().player;
                return shown != null
                        && shown.origin().position().distanceTo(player.position()) < 0.05
                        && Mth.degreesDifferenceAbs(shown.origin().yaw(), player.getYRot()) < 0.5f;
            });
            g.check(
                    "⭐ and its numbers in the rows are where that is",
                    ctx -> view(ctx)
                                    .preview()
                                    .layoutOrigin()
                                    .position()
                                    .distanceTo(ctx.mc().player.position())
                            < 0.05);
            g.server("a body stands a few blocks off", sc -> {
                Vec3 at = sc.player().position().add(3, 0, 3);
                ArmorStand stand = EntityType.ARMOR_STAND.create(sc.level());
                // a quarter turn: a client is sent a body's yaw in 256ths of a turn, which a quarter is whole of
                stand.moveTo(at.x, at.y, at.z, 90f, 0f);
                sc.level().addFreshEntity(stand);
                sc.put(PLACED_ON, stand.getId());
                sc.put(STOOD_AT, stand.position());
            });
            g.step("into free view, looking down at it from a few blocks off", ctx -> {
                view(ctx).preview().setFreeView(true);
                Vec3 to = ctx.<Vec3>get(STOOD_AT).add(0, 1, 0);
                Vec3 from = to.add(-3, 2, -3);
                Vec3 look = to.subtract(from);
                FreeCamera.put(from, (float) Math.toDegrees(Math.atan2(-look.x, look.z)), (float)
                        -Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z))));
            });
            g.timeoutMs(20_000).waitUntil("this client has it, and it is in the picture", ctx -> {
                Entity stand = ctx.mc().level.getEntity(ctx.<Integer>get(PLACED_ON));
                double[] at = stand == null ? null : GameSelection.toPicture(middleOf(stand));
                return at != null && at[0] > 0.05 && at[0] < 0.95 && at[1] > 0.05 && at[1] < 0.95;
            });
            EsUiTest.clickPoint(
                    g, "On a Body..., in the origin's rows", ctx -> shownAt(ctx, "#es_sequence_origin_pick"));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ a body is being picked for it, the button lit, and the picture says so",
                            ctx -> view(ctx).preview().isPlacing()
                                    && isLit(ctx, "#es_sequence_origin_pick")
                                    && EsUiTest.textOf(ctx.el("#" + SequenceScenePanel.ID + "_status")
                                                    .as(UIElement.class))
                                            .contains("lay the sequence out"));
            g.settleMs(300);
            EsUiTest.clickPoint(
                    g,
                    "the armour stand in the picture",
                    ctx -> inPicture(ctx, ctx.mc().level.getEntity(ctx.<Integer>get(PLACED_ON))));
            g.timeoutMs(20_000).waitUntil("⭐ laid out where that body stands, facing as it faces", ctx -> {
                SequencePlayer shown = shown(ctx);
                if (shown == null || view(ctx).preview().isPlacing()) {
                    return false;
                }
                double off = shown.origin().position().distanceTo(ctx.<Vec3>get(STOOD_AT));
                ctx.log("laid out " + off + " from the body, facing "
                        + shown.origin().yaw());
                return off < 0.05 && Mth.degreesDifferenceAbs(shown.origin().yaw(), 90f) < 0.5f;
            });
            // its handles: the sequence's own row picked, in free view
            g.step(
                    "pick the sequence's own row in the timeline",
                    ctx -> view(ctx).timeline().selectTrack(header(ctx, null)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the handles are on the origin, in the picture",
                            ctx -> scene(ctx).originHandledForTests()
                                    && scene(ctx).arrowForTests(0, 0.7) != null
                                    && scene(ctx).arrowForTests(0, 0.9) != null);
            float[] arrow = new float[4];
            g.step("press its arrow", ctx -> {
                float[] near = scene(ctx).arrowForTests(0, 0.7);
                float[] far = scene(ctx).arrowForTests(0, 0.9);
                float length = (float) Math.hypot(far[0] - near[0], far[1] - near[1]);
                arrow[0] = near[0];
                arrow[1] = near[1];
                arrow[2] = (far[0] - near[0]) / length;
                arrow[3] = (far[1] - near[1]) / length;
                ctx.input().moveTo(arrow[0], arrow[1]);
                ctx.input().mouseDown(arrow[0], arrow[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(arrow[0] + arrow[2], arrow[1] + arrow[3], Keys.MOUSE_LEFT));
            g.step("forty pixels along it", ctx -> ctx.input()
                    .dragTo(arrow[0] + arrow[2] * 40, arrow[1] + arrow[3] * 40, Keys.MOUSE_LEFT));
            g.step("let go", ctx -> ctx.input()
                    .mouseUp(arrow[0] + arrow[2] * 40, arrow[1] + arrow[3] * 40, Keys.MOUSE_LEFT));
            // where the press lands (the arrow, or the plane square beside it) is the gizmo's own; what is checked is
            // that the origin went where it was dragged, and the preview with it
            g.timeoutMs(20_000).waitUntil("⭐ the preview is laid out where the origin was dragged to", ctx -> {
                SequencePlayer shown = shown(ctx);
                if (shown == null) {
                    return false;
                }
                Vec3 moved = shown.origin().position().subtract(ctx.<Vec3>get(STOOD_AT));
                ctx.log("the origin moved " + moved);
                return moved.length() > 0.3
                        && shown.origin()
                                        .position()
                                        .distanceTo(view(ctx)
                                                .preview()
                                                .layoutOrigin()
                                                .position())
                                < 1e-3;
            });
            g.step("nothing picked again", ctx -> pickNothing(ctx));
            g.waitUntil(
                    "the way back offered now",
                    ctx -> displayed(ctx, "#es_sequence_origin_back")
                            && ctx.el("#es_sequence_origin_back")
                                    .as(UIElement.class)
                                    .isActive());
            EsUiTest.clickPoint(g, "Reset", ctx -> shownAt(ctx, "#es_sequence_origin_back"));
            g.timeoutMs(20_000).waitUntil("⭐ and it is laid out in front of the player again", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && shown.origin().position().distanceTo(inFrontOfThePlayer(ctx)) < 0.05;
            });
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null && !FreeCamera.active());
        });

        // doc 69 §31: a sequence previewed in a scene of its own, its roles played by the scene's objects
        s.group("a sequence previewed in its scene is played by the scene's objects, the rest of it standing", g -> {
            // the editor may be gone by now: the sequence, and its preview scene, go with the scenario's file
            g.teardown("out of the scene, its file gone", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> server.getPlayerList().getPlayers().forEach(ScenePreviews::close));
                }
                SceneLoader.fileFor(PREVIEW_SCENE).delete();
            });
            g.server("write a scene: where it starts, an anchor to lay out on, a pig, and an armour stand", sc -> {
                ServerLevel level = sc.server().overworld();
                int y = SceneBackground.FLAT_SURFACE_Y + 1;
                SceneAnchor start = ESEntities.SCENE_ANCHOR.get().create(level);
                // facing south: the stand four blocks ahead, in the middle of the picture
                start.moveTo(0.5, y, 0.5, 0f, 0f);
                SceneAnchor spot = ESEntities.SCENE_ANCHOR.get().create(level);
                spot.moveTo(0.5, y, 8.5, 180f, 0f);
                spot.setCustomName(Component.literal("seq_spot"));
                Pig pig = EntityType.PIG.create(level);
                pig.moveTo(3.5, y, 4.5, 0f, 0f);
                ArmorStand stand = EntityType.ARMOR_STAND.create(level);
                stand.moveTo(0.5, y, 4.5, 0f, 0f);
                ListTag objects = new ListTag();
                for (Entity entity : List.<Entity>of(start, spot, pig, stand)) {
                    objects.add(SceneObjects.save(entity));
                }
                if (!SceneFile.write(
                        SceneLoader.fileFor(PREVIEW_SCENE),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withSpawn(Optional.of(start.getUUID())),
                                SceneTerrain.EMPTY.write(level.registryAccess()),
                                objects))) {
                    throw new IllegalStateException("could not write the scene " + PREVIEW_SCENE);
                }
                sc.put(SCENE_SPOT, spot.getUUID());
                sc.put(SCENE_PIG, pig.getUUID());
                sc.put(SCENE_STAND, stand.getUUID());
            });
            g.step("preview off, nothing picked", ctx -> {
                view(ctx).preview().setOn(false);
                pickNothing(ctx);
            });
            g.waitUntil(
                    "the sequence's own rows in Details: a preview scene, and no origin with none picked",
                    ctx -> displayed(ctx, "#es_sequence_preview_scene")
                            && !displayed(ctx, "#es_sequence_preview_origin"));
            g.step(
                    "arm a drag of the scene's file, as the asset browser carries it",
                    ctx -> EsUiTest.armFileDrag(ctx, SceneLoader.fileFor(PREVIEW_SCENE), "scene"));
            g.drag(EsUiTest.DRAG_SOURCE, "#es_sequence_preview_scene");
            g.timeoutMs(40_000)
                    .waitUntil(
                            "⭐ the editor takes the player into the scene's preview, where it starts",
                            ctx -> SimulationState.previewing().equals(Optional.of(PREVIEW_SCENE))
                                    && ctx.mc().player != null
                                    && ctx.mc()
                                                    .player
                                                    .position()
                                                    .distanceTo(new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 0.5))
                                            < 0.5)
                    .timeoutMs(30_000)
                    .waitUntil(
                            "⭐ the editor back, on the sequence's tab rather than the Game view",
                            ctx -> ESEditor.current() != null
                                    && ESEditor.current().isOnScreen()
                                    && ctx.exists("#es_sequence_view")
                                    && view(ctx).getViewContainer() != null
                                    && view(ctx).getViewContainer().isViewSelected(view(ctx)))
                    .step("put the drag source away", ctx -> ctx.el(EsUiTest.DRAG_SOURCE)
                            .as(UIElement.class)
                            .removeSelf())
                    .check("dropped on the row, it is the sequence's scene", ctx -> PREVIEW_SCENE
                            .toString()
                            .equals(view(ctx).state().document.previewScene().scene()))
                    .waitUntil(
                            "the origin's anchor row now there", ctx -> displayed(ctx, "#es_sequence_preview_origin"))
                    .check(
                            "⭐ laid out at the scene's own origin, its numbers the scene's zero",
                            ctx -> view(ctx).state().document.previewScene().atSceneOrigin()
                                    && view(ctx)
                                            .preview()
                                            .layoutOrigin()
                                            .position()
                                            .equals(Vec3.ZERO)
                                    && EsUiTest.textOf(ctx.el("#es_sequence_origin_says")
                                                    .as(UIElement.class))
                                            .contains("The scene's origin"))
                    // doc 69 §36: a field turned notch by notch is one step of History, not one a notch
                    .waitUntil("the origin's X shown", ctx -> displayed(ctx, "#es_sequence_origin_x"))
                    .step(
                            "note History's last step",
                            ctx -> ctx.put(STEP_WAS, Optional.ofNullable(CurveEditorScenario.lastStep(ctx))))
                    // a field takes the wheel once it has the focus, as it does after a click into it
                    .step("into the origin's X, and the wheel three notches over it", ctx -> {
                        TextField field = ctx.el("#es_sequence_origin_x").as(NumberConfigurator.class).textField;
                        field.focus();
                        ElementBounds at = ElementBounds.of(field);
                        for (int i = 0; i < 3; i++) {
                            ctx.input().scroll(at.centerX(), at.centerY(), 1);
                        }
                        field.blur();
                    })
                    .waitUntil("⭐ the origin moved along X three notches, as one step of History", ctx -> {
                        double x = view(ctx).preview().layoutOrigin().position().x;
                        ctx.log("the origin's X is " + x);
                        return Math.abs(x - 1.5) < 1e-3
                                && CurveEditorScenario.oneStepOver(
                                        ctx, ctx.<Optional<Object>>get(STEP_WAS).orElse(null));
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "⭐ and one undo puts it back",
                            ctx -> view(ctx).preview().layoutOrigin().position().equals(Vec3.ZERO))
                    .check("⭐ a body the scene's file does not have is not cast in its scene", ctx -> {
                        SequenceDocument.Slot slot = victim(ctx);
                        UUID was = view(ctx).state().document.sceneObject(slot);
                        view(ctx).preview().cast(slot, new ArmorStand(EntityType.ARMOR_STAND, ctx.mc().level));
                        return Objects.equals(view(ctx).state().document.sceneObject(slot), was);
                    })
                    .step("preview it there", ctx -> view(ctx).preview().setOn(true))
                    .timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the server lays it out at the scene's own origin, facing the scene's forward", ctx -> {
                                SequencePlayer shown = shown(ctx);
                                return shown != null
                                        && shown.origin().position().distanceTo(Vec3.ZERO) < 1e-3
                                        && Mth.degreesDifferenceAbs(
                                                        shown.origin().yaw(), 0f)
                                                < 0.5f;
                            })
                    .step("preview off again", ctx -> view(ctx).preview().setOn(false))
                    .timeoutMs(20_000)
                    .waitUntil("nothing shown", ctx -> shown(ctx) == null)
                    .check("⭐ it offers the scene's anchors, and none of its bodies", ctx -> {
                        List<String> found = new ArrayList<>();
                        originRow(ctx).search("", found::add);
                        ctx.log("the origin row offers " + found);
                        return found.contains("")
                                && found.contains(ctx.<UUID>get(SCENE_SPOT).toString())
                                && !found.contains(ctx.<UUID>get(SCENE_PIG).toString());
                    })
                    .check("⭐ found by its name", ctx -> {
                        List<String> found = new ArrayList<>();
                        originRow(ctx).search("seq_s", found::add);
                        return found.equals(List.of(ctx.<UUID>get(SCENE_SPOT).toString()));
                    })
                    .step("lay it out on the anchor", ctx -> originRow(ctx)
                            .searchComponent
                            .setSelected(ctx.<UUID>get(SCENE_SPOT).toString(), true))
                    .check("the anchor is the sequence's preview origin", ctx -> ctx.<UUID>get(SCENE_SPOT)
                            .equals(view(ctx).state().document.previewScene().anchor()));
            g.timeoutMs(20_000).waitUntil("the scene's armour stand in the picture", ctx -> {
                Entity stand = clientEntity(ctx, ctx.get(SCENE_STAND));
                double[] at = stand == null ? null : GameSelection.toPicture(middleOf(stand));
                return at != null && at[0] > 0.05 && at[0] < 0.95 && at[1] > 0.05 && at[1] < 0.95;
            });
            g.step(
                    "pick the victim's slot, for its Details",
                    ctx -> view(ctx).timeline().selectTrack(header(ctx, SequenceDemo.VICTIM)));
            g.waitUntil(
                    "⭐ in a scene, Details asks which of its objects plays the role, not the tab's pick",
                    ctx -> displayed(ctx, "#es_sequence_slot_scene_object")
                            && !displayed(ctx, "#es_sequence_slot_cast"));
            EsUiTest.clickPoint(g, "Pick in the Picture", ctx -> shownAt(ctx, "#es_sequence_slot_cast_pick"));
            g.waitUntil(
                    "a body is being picked for the victim",
                    ctx -> view(ctx).preview().isCasting(victim(ctx)));
            g.settleMs(300);
            EsUiTest.clickPoint(
                    g,
                    "the armour stand in the picture",
                    ctx -> inPicture(ctx, clientEntity(ctx, ctx.get(SCENE_STAND))));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the scene's armour stand plays the victim, saved with the sequence",
                            ctx -> ctx.<UUID>get(SCENE_STAND)
                                            .equals(view(ctx).state().document.sceneObject(victim(ctx)))
                                    && view(ctx).preview().casting() == null)
                    .check("and in what it saves", ctx -> view(ctx)
                            .state()
                            .document
                            .toSequence()
                            .binding(SequenceDemo.VICTIM)
                            .sceneObject()
                            .equals(ctx.get(SCENE_STAND)))
                    .step("preview it, from the start", ctx -> {
                        view(ctx).state().setPlayhead(0.5f);
                        view(ctx).preview().setOn(true);
                    })
                    .timeoutMs(20_000)
                    .waitUntil("⭐ laid out on the anchor, facing as it faces, the stand playing the victim", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        Entity stand = clientEntity(ctx, ctx.get(SCENE_STAND));
                        return shown != null
                                && stand != null
                                && shown.entity(SequenceDemo.VICTIM) == stand
                                && shown.origin()
                                                .position()
                                                .distanceTo(new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 8.5))
                                        < 0.05
                                && Mth.degreesDifferenceAbs(shown.origin().yaw(), 180f) < 0.5f;
                    })
                    .waitUntil(
                            "⭐ the scene's preview runs for it",
                            ctx -> !ctx.mc().level.tickRateManager().isFrozen()
                                    && SequencePreviews.stillShown().contains(ctx.<UUID>get(SCENE_PIG)))
                    // doc 69 §33: not playing, what it plays on is held still as well
                    .check("⭐ held, what it plays on is held still as the scene's pig is", ctx -> {
                        var ticks = ctx.mc().level.tickRateManager();
                        Entity pig = clientEntity(ctx, ctx.get(SCENE_PIG));
                        Entity stand = clientEntity(ctx, ctx.get(SCENE_STAND));
                        ctx.put(TICKS_BEFORE, pig == null ? -1 : pig.tickCount);
                        return pig != null && ticks.isEntityFrozen(pig) && ticks.isEntityFrozen(stand);
                    })
                    .step("play it", ctx -> view(ctx).preview().play())
                    .timeoutMs(20_000)
                    .waitUntil("⭐ played, what it plays on runs, and the scene's pig still does not", ctx -> {
                        var ticks = ctx.mc().level.tickRateManager();
                        Entity pig = clientEntity(ctx, ctx.get(SCENE_PIG));
                        Entity stand = clientEntity(ctx, ctx.get(SCENE_STAND));
                        return pig != null
                                && stand != null
                                && ticks.isEntityFrozen(pig)
                                && !ticks.isEntityFrozen(stand);
                    })
                    .settleMs(1000)
                    .check("⭐ the scene's pig never ticked while it played", ctx -> {
                        Entity pig = clientEntity(ctx, ctx.get(SCENE_PIG));
                        return pig != null && pig.tickCount == ctx.<Integer>get(TICKS_BEFORE);
                    })
                    .screenshot("sequence_editor_31_previewed_in_a_scene");
            // in the scene, Here moves the sequence's own origin off the anchor: a place in the scene, saved with it
            g.step("nothing picked: the sequence's own rows", ctx -> pickNothing(ctx));
            EsUiTest.clickPoint(g, "Here, in the origin's rows", ctx -> shownAt(ctx, "#es_sequence_origin_here"));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ laid out where the player stands, off the anchor", ctx -> {
                        SequencePlayer shown = shown(ctx);
                        return shown != null
                                && shown.origin()
                                                .position()
                                                .distanceTo(ctx.mc().player.position())
                                        < 0.05;
                    })
                    .check(
                            "⭐ a place in the scene, saved with the sequence",
                            ctx -> view(ctx).state().document.previewScene().anchor() == null
                                    && view(ctx)
                                                    .state()
                                                    .document
                                                    .previewScene()
                                                    .at()
                                                    .distanceTo(ctx.mc().player.position())
                                            < 0.05)
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("⭐ one step: back on the anchor", ctx -> ctx.<UUID>get(SCENE_SPOT)
                            .equals(view(ctx).state().document.previewScene().anchor()));
            // its handles in the scene: a drag of them takes it off the anchor to a place of the scene, one step
            g.step("into free view, looking down at the anchor from a few blocks off", ctx -> {
                view(ctx).preview().setFreeView(true);
                Vec3 to = new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 8.5);
                Vec3 from = to.add(-3, 3, -3);
                Vec3 look = to.subtract(from);
                FreeCamera.put(from, (float) Math.toDegrees(Math.atan2(-look.x, look.z)), (float)
                        -Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z))));
            });
            g.step(
                    "pick the sequence's own row in the timeline",
                    ctx -> view(ctx).timeline().selectTrack(header(ctx, null)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ the handles are on the origin, on the anchor",
                            ctx -> scene(ctx).originHandledForTests()
                                    && scene(ctx).arrowForTests(0, 0.7) != null
                                    && scene(ctx).arrowForTests(0, 0.9) != null);
            float[] arrow = new float[4];
            g.step("press its arrow", ctx -> {
                float[] near = scene(ctx).arrowForTests(0, 0.7);
                float[] far = scene(ctx).arrowForTests(0, 0.9);
                float length = (float) Math.hypot(far[0] - near[0], far[1] - near[1]);
                arrow[0] = near[0];
                arrow[1] = near[1];
                arrow[2] = (far[0] - near[0]) / length;
                arrow[3] = (far[1] - near[1]) / length;
                ctx.input().moveTo(arrow[0], arrow[1]);
                ctx.input().mouseDown(arrow[0], arrow[1], Keys.MOUSE_LEFT);
            });
            g.step("nudge", ctx -> ctx.input().dragTo(arrow[0] + arrow[2], arrow[1] + arrow[3], Keys.MOUSE_LEFT));
            g.step("forty pixels along it", ctx -> ctx.input()
                    .dragTo(arrow[0] + arrow[2] * 40, arrow[1] + arrow[3] * 40, Keys.MOUSE_LEFT));
            g.step("let go", ctx -> ctx.input()
                    .mouseUp(arrow[0] + arrow[2] * 40, arrow[1] + arrow[3] * 40, Keys.MOUSE_LEFT));
            g.timeoutMs(20_000)
                    .waitUntil("⭐ dragged off the anchor to a place in the scene, the preview laid out there", ctx -> {
                        var now = view(ctx).state().document.previewScene();
                        SequencePlayer shown = shown(ctx);
                        if (shown == null || now.anchor() != null) {
                            return false;
                        }
                        double off = now.at().distanceTo(new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 8.5));
                        ctx.log("dragged " + off + " off the anchor, to " + now.at());
                        return off > 0.3 && shown.origin().position().distanceTo(now.at()) < 1e-3;
                    })
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil("⭐ one step: the drag undone, back on the anchor", ctx -> ctx.<UUID>get(SCENE_SPOT)
                            .equals(view(ctx).state().document.previewScene().anchor()))
                    .waitUntil("⭐ the handles still on the origin after the undo", ctx -> scene(ctx)
                            .originHandledForTests())
                    .step("nothing picked, out of free view", ctx -> {
                        pickNothing(ctx);
                        view(ctx).preview().setFreeView(false);
                    })
                    .step("switch the preview off", ctx -> view(ctx).preview().setOn(false))
                    .timeoutMs(20_000)
                    .waitUntil(
                            "⭐ the scene frozen again as it was made",
                            ctx -> shown(ctx) == null
                                    && ctx.mc().level.tickRateManager().isFrozen()
                                    && SequencePreviews.stillShown().isEmpty())
                    // doc 69 §32: where an object starts, and starting it from where it stands
                    .step("a role with no keys, played by the scene's pig", ctx -> {
                        ctx.put(KEYS_WAS, view(ctx).state().document.version());
                        view(ctx)
                                .edit(
                                        "es.sequence.edit.add_slot",
                                        () -> view(ctx).state().document.addSlot(SequenceBinding.Kind.ROLE, "witness"));
                        view(ctx).edit("es.sequence.edit.scene_object", () -> view(ctx)
                                .state()
                                .document
                                .setSceneObject(view(ctx).state().document.slot("witness"), ctx.get(SCENE_PIG)));
                    })
                    .waitUntil("its header in the timeline", ctx -> header(ctx, "witness") != null)
                    .step("pick it", ctx -> view(ctx).timeline().selectTrack(header(ctx, "witness")))
                    .waitUntil(
                            "⭐ Details says it starts where it stands in the scene, and offers to key it there",
                            ctx -> displayed(ctx, "#es_sequence_slot_start_here")
                                    && ctx.el("#es_sequence_slot_start_here")
                                            .as(UIElement.class)
                                            .isActive()
                                    && EsUiTest.textOf(ctx.el("#es_sequence_slot_start")
                                                    .as(UIElement.class))
                                            .contains("Where it stands in the scene"));
            EsUiTest.clickPoint(g, "Start From Where It Stands", ctx -> shownAt(ctx, "#es_sequence_slot_start_here"));
            g.timeoutMs(10_000)
                    .waitUntil("⭐ keyed at the start where the pig stands, measured from the anchor", ctx -> {
                        SequenceDocument.Slot witness =
                                view(ctx).state().document.slot("witness");
                        SequenceDocument.Row transform = witness == null ? null : SequenceDocument.transform(witness);
                        if (transform == null
                                || transform.children.get(0).points.isEmpty()) {
                            return false;
                        }
                        SequenceDocument.Point key =
                                transform.children.get(0).points.get(0);
                        Vector3f wanted = SequenceOrigin.at(
                                        new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 8.5), 180f)
                                .fromLevel(new Vec3(3.5, SceneBackground.FLAT_SURFACE_Y + 1, 4.5));
                        ctx.log("keyed at " + key.number("x") + ", " + key.number("y") + ", " + key.number("z")
                                + " for " + wanted);
                        return Math.abs(key.time) < 1e-4f
                                && Math.abs(key.number("x") - wanted.x) < 1e-3f
                                && Math.abs(key.number("y") - wanted.y) < 1e-3f
                                && Math.abs(key.number("z") - wanted.z) < 1e-3f;
                    })
                    .waitUntil(
                            "and Details says it follows its keys now, the button greyed out",
                            ctx -> EsUiTest.textOf(ctx.el("#es_sequence_slot_start")
                                                    .as(UIElement.class))
                                            .contains("Its keys")
                                    && !ctx.el("#es_sequence_slot_start_here")
                                            .as(UIElement.class)
                                            .isActive())
                    .step("undo the key, the pig and the role", ctx -> {
                        EsUiTest.editor(ctx).historyView.undo();
                        EsUiTest.editor(ctx).historyView.undo();
                        EsUiTest.editor(ctx).historyView.undo();
                    })
                    .waitUntil(
                            "no witness any more",
                            ctx -> view(ctx).state().document.slot("witness") == null)
                    .step("no preview scene any more", ctx -> pickNothing(ctx));
            g.waitUntil(
                            "the sequence's rows, the scene's own searched by a word of its name",
                            ctx -> displayed(ctx, "#es_sequence_preview_scene_clear"))
                    .check("⭐ the scene row is a search: a word of the scene's name finds it", ctx -> {
                        List<String> found = new ArrayList<>();
                        @SuppressWarnings("unchecked")
                        SearchComponentConfigurator<String> row =
                                ctx.el("#es_sequence_preview_scene").as(SearchComponentConfigurator.class);
                        row.search("preview_sc", found::add);
                        return found.contains(PREVIEW_SCENE.toString());
                    });
            EsUiTest.clickPoint(
                    g, "⭐ Clear, beside the scene", ctx -> shownAt(ctx, "#es_sequence_preview_scene_clear"));
            g.timeoutMs(40_000)
                    // nothing of the editor asked meanwhile: the game's loading screen is up on the way
                    .waitUntil("⭐ back where the player was, out of the scene", ctx -> SimulationState.previewing()
                            .isEmpty())
                    .timeoutMs(30_000)
                    .waitUntil(
                            "and the editor back on the sequence's tab, which has no preview scene now",
                            ctx -> ESEditor.current() != null
                                    && ESEditor.current().isOnScreen()
                                    && ctx.exists("#es_sequence_view")
                                    && view(ctx).state().document.previewScene().isNone());
        });

        // A tab dragged to another pane, or out to a window of its own, is taken out of its place and put in again in
        // the same breath. That is no closing, and its preview stays as it is.
        s.group("a tab moved to another place keeps its preview", g -> {
            g.step("preview again, inside the shot", ctx -> {
                view(ctx).state().setPlayhead(1.0f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("held there, through the sequence's camera", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 1.0f) < 1e-3f && SequenceEye.isHeld();
            });
            g.step("take the tab out of its place and put it in again, as dropping it on a pane does", ctx -> {
                SequenceEditorView tab = view(ctx);
                ctx.put(SHOWN_FIRST, shown(ctx).id());
                tab.getWindow().getViewContainer().addView(tab);
                EsUiTest.bringToFront(tab);
                ctx.put(TICKS_BEFORE, ctx.mc().player.tickCount);
            });
            g.timeoutMs(20_000)
                    .waitUntil(
                            "for longer than an editor put away is given",
                            ctx -> ctx.mc().player.tickCount >= ctx.<Integer>get(TICKS_BEFORE) + 15)
                    .check(
                            "⭐ the preview is on as it was: the same playback, held at the same moment",
                            ctx -> view(ctx).preview().isOn()
                                    && shown(ctx) != null
                                    && shown(ctx).id() == ctx.<Integer>get(SHOWN_FIRST)
                                    && SequenceEye.isHeld());
            g.step("switch the preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null && !SequenceEye.isHeld());
        });

        // A minimised editor is neither closed nor drawn, so its tabs are not told and not ticked. Left to its tab, a
        // preview would keep holding the shot, with the player back in the game and unable to walk or look.
        s.group("an editor put away with its preview on gives the game back to its player", g -> {
            g.step("preview again, inside the shot", ctx -> {
                view(ctx).state().setPlayhead(1.0f);
                view(ctx).preview().setOn(true);
            });
            g.timeoutMs(20_000).waitUntil("held there, through the sequence's camera", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 1.0f) < 1e-3f && SequenceEye.isHeld();
            });
            g.step(
                    "the editor is minimised",
                    ctx -> EsUiTest.editor(ctx).getWindow().minimizeWindow());
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ with nobody having switched it off, the preview is over: nothing shown, nothing holds the"
                                    + " view, and the game looks through its player",
                            ctx -> ctx.mc().screen == null
                                    && shown(ctx) == null
                                    && !SequenceEye.isHeld()
                                    && !SequenceEye.isSuspended()
                                    && ctx.mc().getCameraEntity() == ctx.mc().player);
            g.server("⭐ and the server plays nothing of it either", sc -> {
                if (!Sequences.playing(sc.level()).isEmpty()) {
                    throw new IllegalStateException("the preview's playback is still on the server");
                }
            });
            EsUiTest.openEditor(g);
            g.timeoutMs(20_000)
                    .waitUntil(
                            "back up, the tab is as it was left, its preview off",
                            ctx -> ctx.exists("#es_sequence_view")
                                    && !view(ctx).preview().isOn());
        });

        // doc 69 §33: a scene open for editing is a frozen level. Played there, the sequence did not move, nor could
        // its
        // playhead be dragged; and its stand-ins became the scene's objects
        s.group("a sequence played while a scene is edited plays there, and leaves nothing of it in the scene", g -> {
            g.teardown("out of the scene, its file gone", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> server.getPlayerList().getPlayers().forEach(SceneEditing::close));
                }
                SceneLoader.fileFor(EDITED_SCENE).delete();
            });
            g.server("write a scene to edit, a pig in it", sc -> {
                ServerLevel level = sc.server().overworld();
                Pig pig = EntityType.PIG.create(level);
                pig.moveTo(3.5, SceneBackground.FLAT_SURFACE_Y + 1, 4.5, 0f, 0f);
                ListTag objects = new ListTag();
                objects.add(SceneObjects.save(pig));
                if (!SceneFile.write(
                        SceneLoader.fileFor(EDITED_SCENE),
                        SceneFile.compose(
                                SceneSettings.DEFAULT, SceneTerrain.EMPTY.write(level.registryAccess()), objects))) {
                    throw new IllegalStateException("could not write the scene " + EDITED_SCENE);
                }
                sc.put(SCENE_PIG, pig.getUUID());
            });
            g.step("open it, as the asset browser does", ctx -> {
                File file = SceneLoader.fileFor(EDITED_SCENE);
                try {
                    EsUiTest.editor(ctx).loadProject(ESSceneProject.TYPE.loadProjectFromFile(file), file);
                } catch (Exception e) {
                    ctx.require("opened: " + e, false);
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "asked where to open it",
                            ctx -> ctx.query().type(Dialog.class).count() > 0);
            g.click("in this editor", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT);
            // the empty prefab open before was never saved
            g.timeoutMs(10_000)
                    .waitUntil(
                            "asked to save the prefab open before",
                            ctx -> ctx.query().type(Dialog.class).count() > 0);
            g.click("do not save it", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT);
            g.timeoutMs(40_000)
                    .waitUntil(
                            "in its edit level, frozen, the editor back on screen",
                            ctx -> SceneEditState.editing()
                                    && SceneEditState.last().scene().equals(Optional.of(EDITED_SCENE))
                                    && ctx.mc().level != null
                                    && ctx.mc().level.tickRateManager().isFrozen()
                                    && ESEditor.current() != null
                                    && ESEditor.current().isOnScreen());
            g.step("the sequence open in it, as the asset browser opens one", ctx -> {
                if (!ctx.exists("#es_sequence_view")) {
                    var container = SequenceResource.INSTANCE.createResourceProviderContainer(
                            EsUiTest.fileProvider(SequenceResource.INSTANCE));
                    container.setEditor(EsUiTest.editor(ctx));
                    container.editResource(ctx.get(PATH));
                }
            });
            g.timeoutMs(20_000).waitUntil("the sequence's tab", ctx -> ctx.exists("#es_sequence_view"));
            g.step("its tab in front, from the top", ctx -> {
                EsUiTest.bringToFront(view(ctx));
                view(ctx).state().setPlayhead(0f);
            });
            g.server("the scene's History as it is", sc -> sc.put(REVISION, SceneEditing.revision(sc.player())));
            g.step("⭐ Play, as its button does", ctx -> view(ctx).preview().play());
            g.timeoutMs(20_000).waitUntil("⭐ it plays, and the playhead goes on with it", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && shown.isPlaying() && view(ctx).state().playhead() > 0.5f;
            });
            g.server("⭐ in the edit level, run for it, nothing of it a step of the scene's History", sc -> {
                SandboxLevel level = SceneEditing.editLevel(sc.player());
                if (level == null || sc.player().level() != level || !level.runsForPreview()) {
                    throw new IllegalStateException("the edit level does not run for the preview");
                }
                if (SceneEditing.revision(sc.player()) != sc.<Integer>get(REVISION)) {
                    throw new IllegalStateException("the preview made a step of the scene's History");
                }
            });
            g.step("pause", ctx -> view(ctx).preview().pause());
            g.timeoutMs(20_000).waitUntilServer("⭐ paused, what it plays on is held still", sc -> {
                var ticks = sc.player().level().tickRateManager();
                for (SequencePlayer playing : Sequences.playing(sc.player().level())) {
                    if (playing.isPreview() && playing.isPaused()) {
                        return !playing.bodies().isEmpty()
                                && playing.bodies().stream().allMatch(ticks::isEntityFrozen);
                    }
                }
                return false;
            });
            g.step("drag the playhead back", ctx -> view(ctx).state().setPlayhead(0.2f));
            g.timeoutMs(20_000).waitUntil("⭐ the preview goes there", ctx -> {
                SequencePlayer shown = shown(ctx);
                return shown != null && Math.abs(shown.time() - 0.2f) < 1e-3f;
            });
            g.server("where the server has what it plays on, held there", sc -> {
                Map<UUID, Vec3> at = new HashMap<>();
                for (SequencePlayer playing : Sequences.playing(sc.player().level())) {
                    if (playing.isPreview()) {
                        playing.bodies().forEach(body -> at.put(body.getUUID(), body.position()));
                    }
                }
                sc.put(HELD_AT, at);
            });
            g.timeoutMs(20_000).waitUntil("⭐ this client draws each of them there too, held still as they are", ctx -> {
                Map<UUID, Vec3> at = ctx.get(HELD_AT);
                if (at == null || at.isEmpty()) {
                    return false;
                }
                for (Map.Entry<UUID, Vec3> each : at.entrySet()) {
                    Entity body = clientEntity(ctx, each.getKey());
                    if (body == null || body.position().distanceTo(each.getValue()) > 0.1) {
                        ctx.log("drawn at " + (body == null ? null : body.position()) + " for " + each.getValue());
                        return false;
                    }
                }
                return true;
            });
            g.step("preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null);
            g.waitUntilServer(
                    "⭐ the scene as it was: frozen again, no step made, nothing left in it but its pig", sc -> {
                        SandboxLevel level = SceneEditing.editLevel(sc.player());
                        if (level == null
                                || level.runsForPreview()
                                || SceneEditing.revision(sc.player()) != sc.<Integer>get(REVISION)) {
                            return false;
                        }
                        for (Entity entity : level.getAllEntities()) {
                            if (!(entity instanceof Player) && !entity.getUUID().equals(sc.get(SCENE_PIG))) {
                                return false;
                            }
                        }
                        return true;
                    });
            g.step("back to a prefab, out of the scene", ctx -> EsUiTest.editor(ctx)
                    .loadProject(new ESPrefabProject(), null));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "asked where to open it",
                            ctx -> ctx.query().type(Dialog.class).count() > 0);
            g.click("in this editor", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT);
            g.timeoutMs(40_000).waitUntil("no longer editing", ctx -> !SceneEditState.editing());
        });

        // doc 69 §34: a transform measured from where its body starts, not the origin
        s.group("a role measured from where it starts is played and drawn from where it stands", g -> {
            g.timeoutMs(20_000).waitUntil("the sequence's tab", ctx -> ctx.exists("#es_sequence_view"));
            g.step(
                    "the victim's stand-in off to the side and turned, its transform measured from where it starts",
                    ctx -> {
                        EsUiTest.bringToFront(view(ctx));
                        SequenceDocument.Slot victim =
                                view(ctx).state().document.slot(SequenceDemo.VICTIM);
                        view(ctx).preview().uncast(victim);
                        view(ctx).edit("es.sequence.edit.setting", () -> {
                            victim.settings = SequenceBinding.StandIn.with(
                                    victim.settings, new SequenceBinding.StandIn(3f, 0f, 1f, 90f));
                            for (SequenceDocument.Row row : victim.rows) {
                                if (row.type == SequenceRowTypes.TRANSFORM) {
                                    row.settings.put("measuredFrom", TransformTrack.From.START.name());
                                }
                            }
                        });
                        view(ctx).state().setPlayhead(1.0f);
                        view(ctx).preview().setOn(true);
                    });
            g.timeoutMs(20_000)
                    .waitUntil(
                            "⭐ measured from where its stand-in stands, on the server and this client alike", ctx -> {
                                SequencePlayer shown = shown(ctx);
                                SequenceDocument.Slot victim =
                                        view(ctx).state().document.slot(SequenceDemo.VICTIM);
                                Entity body = shown == null ? null : shown.entity(SequenceDemo.VICTIM);
                                if (body == null || Math.abs(shown.time() - 1f) > 1e-3f) {
                                    return false;
                                }
                                SequenceOrigin own = shown.originOf(victim.id);
                                Vec3 stands = shown.origin().toLevel(3f, 0f, 1f);
                                // its one key: two ahead of the way it faces as it stands
                                Vec3 keyed = own.toLevel(0f, 0f, 2f);
                                SequenceOrigin drawn = view(ctx).preview().originOf(victim);
                                ctx.log("its own origin " + own.position() + " for " + stands + ", drawn from "
                                        + (drawn == null ? null : drawn.position()) + ", the body at "
                                        + body.position() + " for " + keyed);
                                // turned as its stand-in stands, a quarter turn from the origin
                                return own.position().distanceTo(stands) < 0.05
                                        && Mth.degreesDifferenceAbs(
                                                        own.yaw(),
                                                        shown.origin().yaw() + 90f)
                                                < 0.5f
                                        && drawn != null
                                        && drawn.position().distanceTo(own.position()) < 1e-3
                                        && body.position().distanceTo(keyed) < 0.1;
                            });
            g.step("its own rows", ctx -> view(ctx).timeline().selectTrack(header(ctx, SequenceDemo.VICTIM)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "⭐ Details says its keys are from where it starts",
                            ctx -> displayed(ctx, "#es_sequence_slot_start")
                                    && EsUiTest.textOf(ctx.el("#es_sequence_slot_start")
                                                    .as(UIElement.class))
                                            .contains("from where it starts"));
            g.step("preview off", ctx -> view(ctx).preview().setOn(false));
            g.timeoutMs(20_000).waitUntil("nothing is shown", ctx -> shown(ctx) == null);
        });
    }

    /** The Scene gizmo's tool, which the editor's bare keys change. */
    private static TransformGizmo.Mode sceneGizmo(TestContext ctx) {
        return EsUiTest.editor(ctx).gizmoTools().getMode();
    }

    /** Whether the camera the preview plays stands at {@code x, y, z} of the sequence, from where it is laid out. */
    private static boolean cameraIsAt(TestContext ctx, float x, float y, float z) {
        SequencePlayer shown = shown(ctx);
        SequenceTarget camera = shown == null ? null : shown.target(SequenceDemo.CAMERA);
        if (camera == null || camera.local() == null) {
            return false;
        }
        double off = camera.local().placedPosition().distanceTo(shown.origin().toLevel(x, y, z));
        ctx.log("the camera is " + off + " from " + x + ", " + y + ", " + z);
        return off < 0.02;
    }

    private static SequenceEditorView view(TestContext ctx) {
        return ctx.el("#es_sequence_view").as(SequenceEditorView.class);
    }

    /** A button of the dialog last up: for a project opened over another, 0 a new editor, 1 this one. */
    private static UIElement dialogButton(TestContext ctx, int index) {
        var dialogs = ctx.query().type(Dialog.class).list();
        ctx.require("a dialog is up", !dialogs.isEmpty());
        Dialog dialog = (Dialog) dialogs.getLast().element();
        return dialog.buttonContainer.getChildren().get(index);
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

    /** The post effect's parameter rows by label, in timeline order. */
    private static List<String> effectNumbers(TestContext ctx) {
        List<String> names = new ArrayList<>();
        SequenceDocument.Row effect = row(ctx, SequenceRowTypes.POST_EFFECT);
        if (effect != null) {
            for (SequenceDocument.Row channel : effect.children) {
                if (channel.type == SequenceRowTypes.PARAMETER) {
                    names.add(channel.label);
                }
            }
        }
        return names;
    }

    /** Details' asset reference box, clicked to pick another. */
    @Nullable
    private static UIElement effectBox(TestContext ctx) {
        List<UIElement> boxes =
                EsUiTest.descendantsWithIdPrefix(ctx.el("#es_sequence_details").as(UIElement.class), "es_asset_pick");
        return boxes.isEmpty() ? null : boxes.get(0);
    }

    /** The picker open in a dialog. Found by its dialog because the Resources panel is a resource container too. */
    @Nullable
    private static ResourceContainer<?> picker(TestContext ctx) {
        for (var ref : ctx.query().type(ResourceContainer.class).list()) {
            for (UIElement up = ref.element().getParent(); up != null; up = up.getParent()) {
                if (up instanceof Dialog) {
                    return (ResourceContainer<?>) ref.element();
                }
            }
        }
        return null;
    }

    /** Picks Photon's built-in post effect {@code name} in the open picker, as a click on its cell does. */
    @SuppressWarnings("unchecked")
    private static void pickEffect(TestContext ctx, String name) {
        var picker = (ResourceContainer<CompoundTag>) picker(ctx);
        ctx.require("a picker open", picker != null);
        for (var entry : RenderGraphResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path() instanceof BuiltinPath && name.equals(entry.getResourceName())) {
                ctx.require("located in the picker", picker.locateResource(entry.provider(), entry.path(), true));
                return;
            }
        }
        ctx.require("a post effect called " + name, false);
    }

    /** Picks the fixture montage at {@code path} in the open picker, as a click on its cell does. */
    @SuppressWarnings("unchecked")
    private static void pickMontage(TestContext ctx, IResourcePath path) {
        var picker = (ResourceContainer<Montage>) picker(ctx);
        ctx.require("a picker open", picker != null);
        for (var entry : MontageResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path().equals(path)) {
                ctx.require("located in the picker", picker.locateResource(entry.provider(), entry.path(), true));
                return;
            }
        }
        ctx.require("the montage " + path + " in the library", false);
    }

    /** The attacker's animation section, picked as a click on its lane at {@code time} does. */
    private static void pickAttackerSection(TestContext ctx, float time) {
        var timeline = view(ctx).timeline();
        timeline.dropSelections();
        ClipTrack row = attackerTrack(ctx, SequenceRowTypes.ANIMATION);
        ctx.require("the attacker's animation row in the timeline", row != null);
        float x = timeline.timeToScreenX(time);
        row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
        timeline.inspectSelection();
    }

    private static SequenceDocument.Point attackerSection(TestContext ctx) {
        for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceDemo.ATTACKER).rows) {
            if (row.type == SequenceRowTypes.ANIMATION) {
                return row.points.getFirst();
            }
        }
        throw new IllegalStateException("the attacker has no animation row");
    }

    /** The attacker's track of {@code type} as a timeline row; null while it is not one (folded away, or none). */
    @Nullable
    private static ClipTrack attackerTrack(TestContext ctx, Object type) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.TrackRow track
                    && track.row().type == type
                    && track.slot() != null
                    && track.slot().name.equals(SequenceDemo.ATTACKER)
                    && view(ctx).state().document.siblingsOf(track.row()) != null) {
                return row;
            }
        }
        return null;
    }

    /**
     * The whole header row of {@code track}: what a track or an object is dropped on. By its class as well as its id:
     * a track's own part of the header has the same id.
     */
    private static UIElement headerRow(TestContext ctx, ClipTrack track) {
        String id = view(ctx).timeline().idPrefix() + "_header_" + ClipTimelineContext.safeKey(track);
        for (var ref : ctx.query().select("#" + id).list()) {
            if (ref.element().hasClass("es-clip-track-header")) {
                return ref.element();
            }
        }
        throw new IllegalStateException("no header row " + id);
    }

    @SuppressWarnings("unchecked")
    private static ConfiguratorSelectorConfigurator<AnimationTrack.Kind> kindRow(TestContext ctx) {
        return ctx.el("#es_sequence_animation_kind").as(ConfiguratorSelectorConfigurator.class);
    }

    /** Whether the button is marked as switched on, as one waiting for a pick is. */
    private static boolean isLit(TestContext ctx, String selector) {
        return ctx.exists(selector)
                && ctx.el(selector).as(UIElement.class).getStyle().overlayTexture() != IGuiTexture.EMPTY;
    }

    private static List<String> menuSays(TestContext ctx, String selector) {
        List<String> said = new ArrayList<>();
        for (var ref : ctx.query().select(selector).list()) {
            said.add(EsUiTest.textOf(ref.element()));
        }
        return said;
    }

    private static SequenceDocument.Point effectSection(TestContext ctx) {
        for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceDemo.VICTIM).rows) {
            if (row.type == SequenceRowTypes.FX) {
                return row.points.get(0);
            }
        }
        throw new IllegalStateException("the demo's victim has no effects row");
    }

    @Nullable
    private static SequenceTracks.DriveRow driveRow(TestContext ctx) {
        for (ClipTrack row : view(ctx).timeline().rows()) {
            if (row instanceof SequenceTracks.DriveRow drive) {
                return drive;
            }
        }
        return null;
    }

    /** The drive row's x curve, as the timeline edits it. */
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

    /**
     * The kinds of number function Photon's menu lists besides the curve, by the names it gives them (since Photon
     * 2.2.12; before, the bare ids).
     */
    private static final List<String> PLAIN_KINDS = List.of("Constant", "Random Constant", "Random Curve");

    /** The class of what is laid over a disabled object's rows. */
    private static final String VEIL = "es-sequence-disabled";

    private static int veils(TestContext ctx) {
        return ctx.query().withClass(VEIL).count();
    }

    /** The object a row is a row of; null for one of the sequence's own. */
    @Nullable
    private static UUID slotOf(ClipTrack row) {
        SequenceDocument.Slot slot = null;
        if (row instanceof SequenceTracks.Header header) {
            slot = header.slot();
        } else if (row instanceof SequenceTracks.TrackRow track) {
            slot = track.slot();
        } else if (row instanceof SequenceTracks.CurveRow curves) {
            slot = curves.slot();
        } else if (row instanceof SequenceTracks.DriveRow drive) {
            slot = drive.slot();
        }
        return slot == null ? null : slot.id;
    }

    /** Picks the shake section under {@code at} seconds, so Details shows it. */
    private static void pickShake(TestContext ctx, float at) {
        var timeline = view(ctx).timeline();
        timeline.dropSelections();
        for (ClipTrack row : timeline.rows()) {
            if (row instanceof SequenceTracks.TrackRow track && track.row().type == SequenceRowTypes.SHAKE) {
                float x = timeline.timeToScreenX(at);
                row.editor().selectInRange(timeline, row, timeline.stateOf(row), x - 3f, x + 3f, false);
                timeline.inspectSelection();
            }
        }
    }

    /** The camera's one shake section. */
    @Nullable
    private static SequenceDocument.Point shakePoint(TestContext ctx) {
        for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceDemo.CAMERA).rows) {
            if (row.type == SequenceRowTypes.SHAKE && !row.points.isEmpty()) {
                return row.points.get(0);
            }
        }
        return null;
    }

    @Nullable
    private static ShakeValue shakeScale(TestContext ctx) {
        SequenceDocument.Point shake = shakePoint(ctx);
        return shake != null && shake.values.get("scale") instanceof ShakeValue scale ? scale : null;
    }

    /** The button of the Strength row that switches what kind of number function it is. */
    private static UIElement kindSwitch(TestContext ctx) {
        return ctx.el("#es_sequence_shake_scale").as(NumberFunctionConfigurator.class).numberFunctionButton;
    }

    /** A director the test gives the sequence: {@value #STRIKE}({@value #STRUCK}: body, {@value #DAMAGE}: number). */
    private static final String STRIKE_DIRECTOR = "estest:sequence_editor_strike";

    private static final String STRIKE = "strike";
    /**
     * Named as the demo's attacker while the key is the victim's: it takes the object of its name, not the key's own,
     * before anything is picked.
     */
    private static final String STRUCK = SequenceDemo.ATTACKER;

    private static UUID attackerId(TestContext ctx) {
        return view(ctx).state().document.slot(SequenceDemo.ATTACKER).id;
    }

    private static final String DAMAGE = "damage";

    private static boolean strikeRegistered;

    private static synchronized void registerStrikeDirector() {
        if (strikeRegistered) {
            return;
        }
        strikeRegistered = true;
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        var strike = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(strike, "name", STRIKE);
        GraphAuthoring.setOption(
                strike,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param(STRUCK, KGTypeHandles.ENTITY),
                        new EventParams.Param(DAMAGE, TypeHandles.FLOAT))));
        CompoundTag script = model.serializeNBT(Platform.getFrozenRegistry());
        ESAssets.registerSource(
                AssetSource.of(ESAssetKinds.SCRIPT, ref -> STRIKE_DIRECTOR.equals(ref) ? script : null));
    }

    /** The victim's one event key. */
    /** The warp targets of the attacker's first animation section; none without one. */
    private static List<AnimationTrack.Warp> attackerWarps(TestContext ctx) {
        for (SequenceDocument.Row row : view(ctx).state().document.slot(SequenceDemo.ATTACKER).rows) {
            if (row.type == SequenceRowTypes.ANIMATION && !row.points.isEmpty()) {
                return SequenceRowTypes.warpsOf(row.points.getFirst().values);
            }
        }
        return List.of();
    }

    private static SequenceDocument.Point victimEvent(TestContext ctx) {
        for (SequenceDocument.Row row : victim(ctx).rows) {
            if (row.type == SequenceRowTypes.EVENT && !row.points.isEmpty()) {
                return row.points.get(0);
            }
        }
        throw new IllegalStateException("the victim has no event");
    }

    private static CompoundTag payloadOf(SequenceDocument.Point point) {
        return point.values.get("payload") instanceof CompoundTag tag ? tag : new CompoundTag();
    }

    /** The number field under {@code selector}. */
    private static NumberConfigurator numberIn(TestContext ctx, String selector) {
        java.util.ArrayDeque<UIElement> open = new java.util.ArrayDeque<>();
        open.add(ctx.el(selector).as(UIElement.class));
        while (!open.isEmpty()) {
            UIElement each = open.poll();
            if (each instanceof NumberConfigurator number) {
                return number;
            }
            open.addAll(each.getChildren());
        }
        throw new IllegalStateException("no number under " + selector);
    }

    /** What the victim's one event carries. */
    @Nullable
    private static CompoundTag eventData(TestContext ctx) {
        for (SequenceDocument.Row row : victim(ctx).rows) {
            if (row.type == SequenceRowTypes.EVENT
                    && !row.points.isEmpty()
                    && row.points.get(0).values.get("payload") instanceof CompoundTag carried) {
                return carried;
            }
        }
        return null;
    }

    /** The header row of {@code slot}, or of the sequence's own tracks when null. */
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

    /** The Add menu's branch of Control Rig kinds, as it reads. */
    private static String controlRig() {
        return net.minecraft.network.chat.Component.translatable(SequenceRowTypes.CONTROL_RIG.nameKey())
                .getString();
    }

    private static SequenceScenePanel scene(TestContext ctx) {
        return ctx.el("#" + SequenceScenePanel.ID).as(SequenceScenePanel.class);
    }

    /** The camera's position keys. */
    private static SequenceDocument.Row cameraKeys(TestContext ctx) {
        SequenceDocument.Row transform =
                SequenceDocument.transform(view(ctx).state().document.slot(SequenceDemo.CAMERA));
        if (transform == null) {
            throw new IllegalStateException("the camera has no transform");
        }
        return transform.children.get(0);
    }

    /** The camera's roll keys. */
    private static SequenceDocument.Row cameraRoll(TestContext ctx) {
        SequenceDocument.Row transform =
                SequenceDocument.transform(view(ctx).state().document.slot(SequenceDemo.CAMERA));
        if (transform == null) {
            throw new IllegalStateException("the camera has no transform");
        }
        return transform.children.get(2);
    }

    /** Where a preview left to itself is laid out: {@code SequencePreviews.AHEAD} blocks on from the player. */
    private static Vec3 inFrontOfThePlayer(TestContext ctx) {
        var player = ctx.mc().player;
        return player.position()
                .add(Vec3.directionFromRotation(0f, player.getYRot()).scale(4));
    }

    private static List<SequenceDocument.Point> positionKeys(TestContext ctx) {
        SequenceDocument.Row transform =
                SequenceDocument.transform(view(ctx).state().document.slot(SequenceDemo.ATTACKER));
        return transform == null ? List.of() : transform.children.get(0).points;
    }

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

    @Nullable
    private static SequenceDocument.Point keyAt(SequenceDocument.Row row, float time) {
        for (SequenceDocument.Point point : row.points) {
            if (Math.abs(point.time - time) < 1e-3f) {
                return point;
            }
        }
        return null;
    }

    @Nullable
    private static SequenceDocument.Point positionKeyAt(TestContext ctx, float time) {
        for (SequenceDocument.Point point : positionKeys(ctx)) {
            if (Math.abs(point.time - time) < 1e-3f) {
                return point;
            }
        }
        return null;
    }

    /** The attacker's position row in the timeline; null while it is not shown. */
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

    /** The curve row under the attacker's position row; null while it is not shown. */
    @Nullable
    private static SequenceTracks.CurveRow curvesRow(TestContext ctx) {
        SequenceTracks.TrackRow keys = keysRow(ctx);
        SequenceTracks.CurveRow curves = keys == null ? null : keys.curves();
        return curves != null && view(ctx).timeline().rows().contains(curves) ? curves : null;
    }

    /**
     * Of the attacker's open position, as drawn: its lunge key's x and y, that y within its box, how far it is from the
     * key before it, and how far the lane column and the header column are scrolled.
     */
    private static float[] wheelSeen(TestContext ctx) {
        ElementBounds lunge = lungeKey(ctx);
        ElementBounds before = ElementBounds.of(
                ctx.el("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_1").as(UIElement.class));
        UIElement names = ctx.el("#" + headerId(ctx, "_group_header_", SequenceDemo.ATTACKER))
                .as(UIElement.class);
        return new float[] {
            lunge.centerX(),
            lunge.centerY(),
            lunge.centerY() - curveBox(ctx).y(),
            lunge.centerX() - before.centerX(),
            scrollerOf(curveBoxElement(ctx)).verticalScroller.getValue(),
            scrollerOf(names).verticalScroller.getValue()
        };
    }

    /** The lunge's key on the z curve of the attacker's open position, as drawn. */
    private static ElementBounds lungeKey(TestContext ctx) {
        return ElementBounds.of(
                ctx.el("#" + curveId(ctx, "_key_", curvesRow(ctx)) + "_2_2").as(UIElement.class));
    }

    private static UIElement curveBoxElement(TestContext ctx) {
        return ctx.el("#" + curveId(ctx, "_curve_box_", curvesRow(ctx))).as(UIElement.class);
    }

    private static ElementBounds curveBox(TestContext ctx) {
        return ElementBounds.of(curveBoxElement(ctx));
    }

    /** The scroller {@code element} is in. */
    private static ScrollerView scrollerOf(UIElement element) {
        UIElement at = element;
        while (!(at instanceof ScrollerView)) {
            at = at.getParent();
        }
        return (ScrollerView) at;
    }

    /** The time at the timeline's left edge. */
    private static float viewStart(TestContext ctx) {
        var timeline = view(ctx).timeline();
        return timeline.xToTime(timeline.originX());
    }

    /** How many seconds the lanes show. */
    private static float timeInView(TestContext ctx) {
        return scrollerOf(curveBoxElement(ctx)).viewPort.getContentWidth()
                / view(ctx).timeline().scale();
    }

    /** A screen x near the right edge of the lanes. */
    private static float rightOfLanes(TestContext ctx) {
        return view(ctx).timeline().originX()
                + 0.85f * scrollerOf(curveBoxElement(ctx)).viewPort.getContentWidth();
    }

    /** An element id in a curve row's box; {@code what} is e.g. {@code _curve_box_} or {@code _key_}. */
    private static String curveId(TestContext ctx, String what, SequenceTracks.CurveRow curves) {
        return view(ctx).timeline().idPrefix() + what + ClipTimelineContext.safeKey(curves);
    }

    /** An element id in a slot's header row; {@code what} is e.g. {@code _group_header_} or a button's. */
    private static String headerId(TestContext ctx, String what, String slot) {
        return view(ctx).timeline().idPrefix() + what + ClipTimelineContext.safeKey(header(ctx, slot));
    }

    /** The first line of the element's tooltip, as hovering it shows it. */
    private static String tipsOf(TestContext ctx, String selector) {
        var tooltips = ctx.el(selector).as(UIElement.class).collectHoverTooltips();
        String said = tooltips == null || tooltips.tooltipTexts().isEmpty()
                ? ""
                : tooltips.tooltipTexts().getFirst().getString();
        ctx.log(selector + " says: " + said);
        return said;
    }

    private static boolean isInside(@Nullable UIElement element, UIElement container) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at == container) {
                return true;
            }
        }
        return false;
    }

    /** The element's centre; null while it is not laid out and displayed. */
    private static boolean displayed(TestContext ctx, String selector) {
        return shownAt(ctx, selector) != null;
    }

    /** Nothing picked in the timeline: Details shows the sequence's own rows. */
    private static void pickNothing(TestContext ctx) {
        view(ctx).timeline().dropSelections();
        view(ctx).timeline().inspectSelection();
    }

    /** This client's entity of {@code id}, if it has one. */
    @Nullable
    private static Entity clientEntity(TestContext ctx, @Nullable UUID id) {
        if (ctx.mc().level == null || id == null) {
            return null;
        }
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            if (entity.getUUID().equals(id)) {
                return entity;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<String> originRow(TestContext ctx) {
        return ctx.el("#es_sequence_preview_origin").as(SearchComponentConfigurator.class);
    }

    private static float @Nullable [] shownAt(TestContext ctx, String selector) {
        if (!ctx.exists(selector)) {
            return null;
        }
        UIElement element = ctx.el(selector).as(UIElement.class);
        var bounds = ElementBounds.of(element);
        return bounds.isEmpty() || !element.isDisplayed() ? null : new float[] {bounds.centerX(), bounds.centerY()};
    }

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

    /** The middle of a body's box; the stand-in is a prop with no box, so 0.8 is the drawn dummy's middle. */
    private static Vec3 middleOf(Entity body) {
        return body.position().add(0, body.getBbHeight() > 0 ? body.getBbHeight() / 2 : 0.8, 0);
    }

    /** Screen position of the body's middle, in the tab's picture. */
    private static float[] inPicture(TestContext ctx, Entity body) {
        float[] picture = GamePicture.within(
                ctx.el("#" + SequenceScenePanel.ID + "_frame").as(UIElement.class));
        double[] at = GameSelection.toPicture(middleOf(body));
        if (picture == null || at == null) {
            throw new IllegalStateException(body.getName().getString() + " is not in the picture");
        }
        return new float[] {(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
    }

    /** This client's copy of what the server previews for its editor; null for nothing. */
    @Nullable
    private static SequencePlayer shown(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        SequencePlayer shown = Sequences.byId(ctx.mc().level, SequencePreviews.showing());
        return shown == null || shown.isFinished() ? null : shown;
    }
}
