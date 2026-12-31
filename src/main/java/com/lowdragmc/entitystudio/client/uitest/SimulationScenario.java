package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.input.ClientKeyEdges;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.EditorSimulation;
import com.lowdragmc.entitystudio.gui.editor.simulation.GameView;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountDialog;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountPreset;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeCopy;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeEntityInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeMountInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeObjectInspector;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationTweaks;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.floating.FloatingViewWindow;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * Play in the editor, in a real world, and back (doc 63): a prefab someone can wear, the mode following its
 * components until one is picked, a prefab the server cannot read refused, an unsaved edit saved and Played — the
 * editor out of the way, the saved prefab worn in a sandbox — and stopped by Play's key in Fullscreen; then placed, the
 * choice remembered, and stopped with {@code /es sim stop} in a frozen world; then placed in a copy of this world, and
 * stopped by the key while played in the view; last, the editor taken down mid-way, stopped from the pause menu. Started
 * and stopped by the buttons and by the keymap's keys alike, each mode in its perspective and the player's given back;
 * paused, stepped a tick and resumed, a world frozen during it let go when it is over and one frozen before kept so.
 */
@LDLRegisterClient(
        name = "es_simulation",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SimulationScenario implements UIScenario {

    private static final String PREFAB = "es.sim.prefab";
    private static final String MOVER = "es.sim.mover";
    private static final String EMPTY = "es.sim.empty";
    private static final String DRIVEN = "es.sim.driven";
    /** A prefab put on bodies, not put down: {@link #carrying} the empty one stays the empty body. */
    private static final String HAT = "es.sim.hat";
    /** The body the empty prefab was dropped as, by id: wearing nothing it carries nothing to be found by. */
    private static final String EMPTY_BODY = "es.sim.empty_body";

    private static final String PIG = "es.sim.pig";

    private static final String BEFORE_DEATH = "es.sim.before_death";
    private static final String BODY = "es.sim.body";
    private static final String HISTORY = "es.sim.history";
    private static final String HOME = "es.sim.home";
    private static final String HOME_MODE = "es.sim.home_mode";
    private static final String ANSWER = "es.sim.answer";
    private static final String EDITOR = "es.sim.editor";
    private static final String MARKER = "es.sim.marker";
    private static final String FRAMES = "es.sim.frames";
    private static final String WINDOW_ACTIVE = "es.sim.window_active";
    private static final String STOOD = "es.sim.stood";
    private static final String HEARD = "es.sim.heard";
    private static final String LISTENERS = "es.sim.listeners";
    private static final String FLYING_SPEED = "es.sim.flying_speed";
    private static final String TAKEN = "es.sim.taken";
    private static final String FOV_EFFECTS = "es.sim.fov_effects";
    private static final String STARTED_AT = "es.sim.started_at";
    private static final String CAMERA_BEFORE = "es.sim.camera_before";
    private static final String GUI_SCALE = "es.sim.gui_scale";
    private static final String TIME_ASKED = "es.sim.time_asked";
    private static final String LATER = "es.sim.later";
    private static final String SINCE = "es.sim.since";
    private static final String CLOCK = "es.sim.clock";
    private static final String FIRST_BODY = "es.sim.first_body";
    private static final String STOOD_AT = "es.sim.stood_at";
    private static final String FACED = "es.sim.faced";
    private static final String AXIS = "es.sim.axis";
    private static final String BUILT = "es.sim.built";
    private static final String SLID_TO = "es.sim.slid_to";
    private static final String FIRST_AT = "es.sim.first_at";
    private static final String DROPPED_AT = "es.sim.dropped_at";
    private static final String GRABBED = "es.sim.grabbed";
    private static final String EYES = "es.sim.eyes";
    private static final String LOOKED = "es.sim.looked";
    private static final String PITCHED = "es.sim.pitched";
    private static final String ROOT_AT = "es.sim.root_at";
    private static final String CAMERA_AT = "es.sim.camera_at";
    private static final String TURNED = "es.sim.turned";
    private static final String SPEED = "es.sim.speed";
    private static final String PERSPECTIVE = "es.sim.perspective";
    private static final String SHARED = "es.sim.shared";
    /**
     * ⚠️ A synthetic key that comes up with no screen to hand it to is heard by no one, though the game's keyboard
     * would have posted it: the key put the editor away. Posted as the game's keyboard would, or the key stays held.
     */
    private static final String SCREENLESS_RELEASE = "Enter comes up in the game, as its keyboard hands it on";

    private static final String BACK = "es.simulation.back_to_editor";
    private static final String STOP = "es.simulation.stop";
    private static final String MODE_PREF = "simulation.mode";
    private static final String STAGE_PREF = "simulation.stage";
    private static final String SCENE_PREF = "simulation.scene";

    /** The scene simulated on: its spawn anchor where {@link #STAGE_START} is, a pig named {@link #STAGE_PIG}. */
    private static final ResourceLocation STAGE_SCENE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_simulation_stage");

    private static final Vec3 STAGE_START = new Vec3(3.5, SceneBackground.FLAT_SURFACE_Y + 1, -2.5);
    private static final String STAGE_PIG = "uitest_stage_pig";
    private static final String CAMERA_FROM = "es.sim.camera_from";
    private static final String CAMERA_YAW = "es.sim.camera_yaw";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "simulation")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);
        // first, so the player is out of any sandbox before being put back where the scenario found them
        s.teardownServer("stop a simulation this left running", sc -> Simulations.stop(sc.player()));
        s.teardownServer(
                "let a world this froze go on",
                sc -> sc.server().tickRateManager().setFrozen(false));
        s.teardownServer("take away the gold this put in the world", sc -> {
            BlockPos marker = sc.get(MARKER);
            if (marker != null) {
                sc.server().overworld().setBlockAndUpdate(marker, Blocks.AIR.defaultBlockState());
            }
        });
        s.teardown(
                "give back an input this left captured, the camera, the field of view's effects and the perspective",
                ctx -> {
                    // first: it puts back the perspective it found, which may be the run's rather than the one before
                    // it
                    FreeCamera.exit();
                    Double fovEffects = ctx.get(FOV_EFFECTS);
                    if (fovEffects != null) {
                        ctx.mc().options.fovEffectScale().set(fovEffects);
                    }
                    CameraType camera = ctx.get(CAMERA_BEFORE);
                    if (camera != null) {
                        ctx.mc().options.setCameraType(camera);
                    }
                    Integer guiScale = ctx.get(GUI_SCALE);
                    if (guiScale != null
                            && !guiScale.equals(ctx.mc().options.guiScale().get())) {
                        ctx.mc().options.guiScale().set(guiScale);
                        ctx.mc().resizeDisplay();
                    }
                    unlisten(ctx);
                    GameViewInput.release();
                    Boolean active = ctx.get(WINDOW_ACTIVE);
                    if (active != null) {
                        ctx.mc().setWindowActive(active);
                    }
                });
        EsUiTest.restorePlayerOnTeardown(s);
        // the scene picked is an editor setting: put back by openEditor's teardown, which runs before this one
        s.teardown("delete the scene this wrote", ctx -> {
            File scene = SceneLoader.fileFor(STAGE_SCENE);
            if (scene.isFile() && !scene.delete()) {
                ctx.log("could not delete " + scene);
            }
        });
        s.teardown("delete the prefabs this wrote, and the mode remembered for them", ctx -> {
            for (String key : List.of(PREFAB, MOVER, EMPTY, DRIVEN, HAT)) {
                ResourceLocation id = ctx.get(key);
                if (id == null) {
                    continue;
                }
                forgetMode(id);
                if (PrefabLoader.fileFor(id).isFile()
                        && !PrefabLoader.fileFor(id).delete()) {
                    ctx.log("could not delete " + PrefabLoader.fileFor(id));
                }
            }
        });

        s.step("write a prefab someone can wear", ctx -> {
                    ESObject root = new ESObject("Wearable");
                    root.addComponent(new PlayerInputComponent());
                    ResourceLocation id = EsFixtures.writePrefab("uitest_simulation", root);
                    forgetMode(id);
                    ctx.put(PREFAB, id);
                })
                .step("and one that moves itself, to be dragged into the running world", ctx -> {
                    ESObject root = new ESObject("Walker");
                    root.addComponent(new CharacterMovementComponent());
                    ResourceLocation id = EsFixtures.writePrefab("uitest_simulation_mover", root);
                    forgetMode(id);
                    ctx.put(MOVER, id);
                })
                .step("and one with nothing on it", ctx -> {
                    ResourceLocation id = EsFixtures.writePrefab("uitest_simulation_empty", new ESObject("Empty"));
                    forgetMode(id);
                    ctx.put(EMPTY, id);
                })
                .step("and one to put on a body", ctx -> {
                    ResourceLocation id = EsFixtures.writePrefab("uitest_simulation_hat", new ESObject("Hat"));
                    forgetMode(id);
                    ctx.put(HAT, id);
                })
                .step("and one worn that moves who wears it", ctx -> {
                    ESObject root = new ESObject("Driven");
                    root.addComponent(new PlayerInputComponent());
                    root.addComponent(new CharacterMovementComponent());
                    ResourceLocation id = EsFixtures.writePrefab("uitest_simulation_driven", root);
                    forgetMode(id);
                    ctx.put(DRIVEN, id);
                })
                .step("open it", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open the editor asks whether to open this one in a new editor: "no — here"
        s.step("answer here, not in a new editor, if asked", ctx -> press(ctx, ".__reject-button__"));
        s.waitUntil("the prefab is in the editor", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    return root != null && "Wearable".equals(root.name());
                })
                .step("hold on to the editor", ctx -> ctx.put(EDITOR, EsUiTest.editor(ctx)))
                // the stage is remembered across sessions: whatever the author last picked, the first two runs are flat
                .step("choose Superflat", ctx -> stage(ctx).setValue(SimulationStage.FLAT, true))
                .waitUntil(
                        "Play as Player is what is chosen",
                        ctx -> EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLAY)
                // doc 63 §11.9: the Scene's bar has Play alone, in its middle; what it starts is set on the Game view's
                .check(
                        "Play in the middle of the Scene's bar",
                        ctx -> centredIn(ctx, "#es_simulation_play", EsUiTest.prefab(ctx).sceneView.sceneEditor.topBar))
                .check(
                        "the mode and the stage on the Game view's bar, not the Scene's",
                        ctx -> within(ctx, "#es_simulation_mode", EsUiTest.editor(ctx).gameView)
                                && within(ctx, "#es_simulation_stage", EsUiTest.editor(ctx).gameView))
                .check(
                        "Play is green",
                        ctx -> colouredPixels(ctx, "#es_simulation_play", false) > 20
                                && colouredPixels(ctx, "#es_simulation_play", true) == 0)
                .check("its tooltip ends in its key", ctx -> tooltip(ctx, "#es_simulation_play")
                        .endsWith("Alt+P"))
                .screenshot("the Scene's bar, Play alone in its middle")
                // the gizmo keys are the Scene's, the Game view's tools included (§11.19)
                .key(GLFW.GLFW_KEY_E)
                .waitUntil("E turns the Scene's gizmo to rotate", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.ROTATE)
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("and W back to move", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE);

        // ---- nothing is guessed from the components (doc 76 §9.21)
        s.step("take the controls off", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    root.removeComponent(root.getComponent(PlayerInputComponent.class));
                })
                .settleMs(300)
                .check(
                        "still Play as Player",
                        ctx -> EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLAY)
                .step(
                        "put them back",
                        ctx -> EsUiTest.editor(ctx).prefabRoot().addComponent(new PlayerInputComponent()));

        // ---- refused: the server cannot read it
        s.step(
                "ask for a prefab the server cannot read",
                ctx -> ClientSimulation.requestStart(
                        EsUiTest.editor(ctx),
                        ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_simulation_missing"),
                        SimulationMode.PLAY,
                        SimulationStage.FLAT));
        s.waitUntil(
                        "the same editor is back, saying why",
                        ctx -> sameEditorBack(ctx, "Wearable")
                                && ctx.query().type(Dialog.class).count() > 0)
                .check("and nobody went anywhere", ctx -> !inSandbox(ctx))
                .screenshot("refused")
                .step("close it", ctx -> ctx.query().type(Dialog.class).list().forEach(found -> ((Dialog)
                                found.element())
                        .close()))
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0);

        // ---- 1. played, unsaved
        s.step("rename it without saving, and remember where the player stands", ctx -> {
                    EsUiTest.editor(ctx).prefabRoot().setName("Wearable Edited");
                    ctx.put(HOME, ctx.mc().player.position());
                    ctx.put(HOME_MODE, ctx.mc().gameMode.getPlayerMode());
                })
                .check("it is unsaved", ctx -> EsUiTest.editor(ctx).isCurrentProjectDirty())
                // neither of the two a simulation starts in, so giving it back shows
                .step("look at the player from the front, as F5 twice does", ctx -> {
                    ctx.put(CAMERA_BEFORE, ctx.mc().options.getCameraType());
                    ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                });
        // ⚠️ a Button acts on the press, and the save dialog it opens is over it by the release — so the press and the
        // release are made by hand; the builder's click refuses a release that lands elsewhere
        s.step("press Play", ctx -> press(ctx, "#es_simulation_play"));
        s.waitUntil(
                "the save is asked for first",
                ctx -> ctx.query().select(".__confirm-button__").count() == 1);
        s.step("save and start", ctx -> press(ctx, ".__confirm-button__"));
        s.timeoutMs(30_000)
                .waitUntil("the player is in a sandbox", ctx -> inSandbox(ctx))
                .waitUntil("wearing the prefab", ctx -> wears(ctx, ctx.get(PREFAB)))
                .check("as a survival player", ctx -> ctx.mc().gameMode.getPlayerMode() == GameType.SURVIVAL)
                .check("the edit was saved", ctx -> !ctx.<ESEditor>get(EDITOR).isCurrentProjectDirty())
                .step("ask the server what it built", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server runs the saved prefab", ctx -> {
                    UUID player = ctx.mc().player.getUUID();
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> {
                        var served = server.getPlayerList().getPlayer(player);
                        var worn = served == null ? null : IESEntity.of(served).esInstance(Simulations.MOUNT_ID);
                        return worn != null
                                && "Wearable Edited".equals(worn.root().name());
                    });
                });
        s.timeoutMs(30_000)
                .waitUntil(
                        "the same editor is back once there, on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .waitUntil(
                        "Pause beside Stop, nothing to resume or skip yet",
                        ctx -> displayed(ctx, "#es_game_pause")
                                && !displayed(ctx, "#es_game_resume")
                                && !displayed(ctx, "#es_game_step"))
                .check(
                        "played from behind the body worn",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK)
                .check(
                        "Stop, red, in the middle of the Game view's bar, where Play was on the Scene's",
                        ctx -> centredIn(
                                        ctx,
                                        "#es_game_play",
                                        element(ctx, "#es_game_play").getParent())
                                && colouredPixels(ctx, "#es_game_play", true) > 20
                                && colouredPixels(ctx, "#es_game_play", false) == 0)
                .check("Select clear of what is beside it", ctx -> {
                    var select = (Toggle) element(ctx, "#es_game_select");
                    var bounds = ElementBounds.of(select);
                    return ElementBounds.of(select.toggleButton).right() <= bounds.right() + 0.01f
                            && ElementBounds.of(element(ctx, "#es_game_fullscreen"))
                                                    .x()
                                            - bounds.right()
                                    >= 1.5f;
                })
                .check(
                        "the status under the picture",
                        ctx -> ElementBounds.of(element(ctx, "#" + GameView.ID + "_status"))
                                        .y()
                                >= ElementBounds.of(element(ctx, "#" + GameView.ID + "_frame"))
                                                .bottom()
                                        - 0.01f)
                .step("count the frames", ctx -> ctx.put(FRAMES, GameFrame.copies()))
                .waitUntil(
                        "copying the game's frame, live",
                        ctx -> GameFrame.texture() >= 0 && GameFrame.copies() > ctx.<Integer>get(FRAMES) + 3)
                .screenshot("the Game view")
                // ⚠️ what reaches the screen, not the copy: a frame drawn under the view's own background passed the
                // two above and showed an empty panel
                // ⚠️ waited for: the sandbox's ground can still be coming in, a chunk's dark side where the grass will
                // be
                .waitUntil(
                        "the game in the view, the right way up: sky along its top, grass along its bottom",
                        SimulationScenario::skyOverGrass);
        // what they wear has controls and nothing that moves them: vanilla does, and its client is told
        movingThePlayer(s, "moved by vanilla");
        s.step(
                        "the Runtime Settings view in front",
                        ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeSettingsView))
                .waitUntil(
                        "on the server's player",
                        ctx -> EsUiTest.editor(ctx).runtimeSettingsView.shown() != null)
                .step(
                        "note that player",
                        ctx -> ctx.put(
                                BEFORE_DEATH,
                                EsUiTest.editor(ctx).runtimeSettingsView.shown().player()));

        // a death while the editor shows the game, in Edit Mode: the death screen must put the editor away, not close
        // it
        s.server("kill the player", sc -> sc.player().kill());
        s.waitUntil(
                        "the death screen, the editor put away",
                        ctx -> ctx.mc().screen instanceof DeathScreen && ESEditor.current() == null)
                .step("respawn, as its button does", ctx -> ctx.mc().player.respawn())
                .timeoutMs(20_000)
                .waitUntil(
                        "respawned in the sandbox, the same editor back on the Game view",
                        ctx -> inSandbox(ctx)
                                && ctx.mc().player.isAlive()
                                && sameEditorBack(ctx, "Wearable Edited")
                                && onGameView(ctx))
                .check(
                        "Edit Mode's camera gone with the death: the new player looked through, from behind as played",
                        ctx -> !FreeCamera.active()
                                && ctx.mc().getCameraEntity() == ctx.mc().player
                                && ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK)
                .waitUntil("its switch off", ctx -> !selecting(ctx))
                // the editor comes back with the Runtime pane in front, as it went into the simulation
                .step(
                        "the Runtime Settings view in front again",
                        ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeSettingsView))
                .waitUntil("the Runtime Settings view on the new player", ctx -> {
                    var shown = EsUiTest.editor(ctx).runtimeSettingsView.shown();
                    return shown != null
                            && shown.player() != ctx.get(BEFORE_DEATH)
                            && shown.player().isAlive();
                })
                .step(
                        "the Runtime pane in front again",
                        ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView));

        // Alt+Enter: fullscreen, and in the game back again. ⚠️ In the game through its own keyboard handler, as a key
        // comes from the window: it hands the key to the game's key mappings before anyone else hears it
        s.key(GLFW.GLFW_KEY_ENTER, GLFW.GLFW_MOD_ALT)
                .waitUntil("the fullscreen key puts the editor away", ctx -> ESEditor.current() == null)
                .step(SCREENLESS_RELEASE, ctx -> keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE))
                .screenshot("in the sandbox, wearing it, from behind")
                .step("the same key in the game, held", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_ALT, 0);
                    ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_PRESS);
                })
                .waitUntil(
                        "brings the same editor back, on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step("the key repeats, still held", ctx -> {
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_REPEAT);
                    ctx.put(STARTED_AT, ctx.mc().level.getGameTime());
                })
                .waitUntil("a few ticks on", ctx -> ctx.mc().level.getGameTime() > ctx.<Long>get(STARTED_AT) + 3)
                .check(
                        "the repeat did not put it away again",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step("let go", ctx -> {
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                });
        s.step("play fullscreen", ctx -> press(ctx, "#es_game_fullscreen"))
                .waitUntil("the editor put away", ctx -> ESEditor.current() == null)
                .step("open the pause menu", ctx -> ctx.mc().setScreen(new PauseScreen(true)))
                .waitUntil(
                        "it offers Back to Editor and Stop Simulation",
                        ctx -> pauseButton(ctx, BACK) != null && pauseButton(ctx, STOP) != null)
                .screenshot("the pause menu's ways out")
                .step("back to the editor", ctx -> pauseButton(ctx, BACK).onPress())
                .waitUntil(
                        "the same editor, on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step("fullscreen again", ctx -> press(ctx, "#es_game_fullscreen"))
                .waitUntil("put away again", ctx -> ESEditor.current() == null)
                // Alt+P, Play's key, stops it from Fullscreen as from the editor; P alone is the game's Social
                // Interactions, which the keyboard handler pressed before the key was posted
                .step("the play key in the game", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_ALT, 0);
                    keyboard(ctx, GLFW.GLFW_KEY_P, GLFW.GLFW_PRESS);
                    ctx.put(TAKEN, gamePressed(ctx, GLFW.GLFW_KEY_P));
                    keyboard(ctx, GLFW.GLFW_KEY_P, GLFW.GLFW_RELEASE);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                })
                .check("nothing of the game's on P pressed by it", ctx -> Boolean.FALSE.equals(ctx.get(TAKEN)));
        backHome(s, "stopped with the play key in the game");
        s.check(
                        "wearing nothing",
                        ctx -> IESEntity.of(ctx.mc().player).esMounts().isEmpty())
                .check("in the game mode they had", ctx -> ctx.mc().gameMode.getPlayerMode() == ctx.get(HOME_MODE))
                .check("seen as they had it", ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .waitUntil(
                        "and the same editor is back, still on the Game view, the document's Hierarchy beside it",
                        ctx -> sameEditorBack(ctx, "Wearable Edited")
                                && onGameView(ctx)
                                && hierarchyInFront(ctx)
                                && mode(ctx) != null);

        // ---- 2. placed, the choice remembered
        s.step("choose Place (Living)", ctx -> mode(ctx).setValue(SimulationMode.PLACE_LIVING, true))
                .check("remembered for this prefab", ctx -> "place_living"
                        .equals(EditorPrefs.compound(MODE_PREF)
                                .getString(ctx.<ResourceLocation>get(PREFAB).toString())));
        s.step("take the controls off again", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    root.removeComponent(root.getComponent(PlayerInputComponent.class));
                })
                .settleMs(300)
                .check(
                        "a picked mode stays when the components change",
                        ctx -> EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLACE_LIVING)
                .step("put them back and save", ctx -> {
                    EsUiTest.editor(ctx).prefabRoot().addComponent(new PlayerInputComponent());
                    EsUiTest.editor(ctx).saveDocument();
                })
                .check("saved", ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty())
                .step(
                        "the Scene in front, as its tab does",
                        ctx -> ESEditor.bringForward(EsUiTest.prefab(ctx).sceneView))
                .step("select the document's root, as a click on its Hierarchy row does", ctx -> EsUiTest.prefab(ctx)
                        .hierarchyView
                        .select(EsUiTest.editor(ctx).prefabRoot()))
                // the Scene's bar live with something selected: a key's tool over another stays — LDLib2's group used
                // to
                // turn the one it put off out loud, and that one's listener took the tool away
                .key(GLFW.GLFW_KEY_E)
                .waitUntil("E: the Scene's gizmo turns", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.ROTATE)
                .key(GLFW.GLFW_KEY_W)
                .step("note the time", ctx -> ctx.put(STARTED_AT, ctx.mc().level.getGameTime()))
                .waitUntil(
                        "a few ticks on, the bar caught up",
                        ctx -> ctx.mc().level.getGameTime() > ctx.<Long>get(STARTED_AT) + 3)
                .check("W: it moves, and still does", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE);
        // Alt+P, the play key
        s.key(GLFW.GLFW_KEY_P, GLFW.GLFW_MOD_ALT);
        s.timeoutMs(30_000)
                .waitUntil("saved, so straight into a sandbox", ctx -> inSandbox(ctx))
                .waitUntil("a living body carrying the prefab stands there", ctx -> placed(ctx) != null)
                .check("watched as a spectator", ctx -> ctx.mc().player.isSpectator())
                .check(
                        "through the spectator's eyes",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.FIRST_PERSON)
                .check("in front of the player", ctx -> placed(ctx).distanceTo(ctx.mc().player) > 4)
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx));
        builtAnewInEveryPicture(s);

        // narrow, as a 1080p screen at a big GUI scale leaves it: the selectors shrink, nothing slides out of the bar
        s.step("make the GUI bigger, the Game view narrow", ctx -> {
                    ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
                    ctx.mc().options.guiScale().set(6);
                    ctx.mc().resizeDisplay();
                })
                .waitUntil(
                        "laid out narrow",
                        ctx -> ElementBounds.of(EsUiTest.editor(ctx).gameView).width() < 400)
                // running: the quick tools where what Play starts is before it
                .check(
                        "the quick tools in the bar, readable",
                        ctx -> onTheLeft(ctx, "#es_quick_game_mode")
                                && onTheLeft(ctx, "#es_quick_time")
                                && onTheLeft(ctx, "#es_quick_weather"))
                .check(
                        "Stop still in its middle",
                        ctx -> centredIn(
                                ctx,
                                "#es_game_play",
                                element(ctx, "#es_game_play").getParent()))
                .screenshot("the Game view's bar, narrow")
                .step("the GUI scale back", ctx -> {
                    ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
                    ctx.mc().resizeDisplay();
                })
                .waitUntil(
                        "laid out wide again",
                        ctx -> ElementBounds.of(EsUiTest.editor(ctx).gameView).width() > 600);

        // ---- the running world in the editor (doc 63 §11.8, §11.19): its Hierarchy beside the document's; Edit Mode,
        // the
        // camera off the player; a body picked in the picture and boxed there, the body itself in the Inspector, moved
        // and
        // turned with the Scene's tools; a component's live tab beside the Inspector
        s.check("the Runtime pane in front, beside the Hierarchy", ctx -> inFront(EsUiTest.editor(ctx).runtimeView))
                .timeoutMs(10_000)
                .waitUntil(
                        "the placed body in it",
                        ctx -> placed(ctx) != null
                                && EsUiTest.editor(ctx).runtime.showsRowForTests(bodyRow(ctx)))
                // ⚠️ off the middle of the picture and below the horizon, where it is worked out from the camera and
                // the
                // options rather than from what picking captured: a mirrored axis, a wrong aspect or letterbox misses
                .step("turn a little away from the body, level, the field of view just as the options say", ctx -> {
                    ctx.put(FOV_EFFECTS, ctx.mc().options.fovEffectScale().get());
                    ctx.mc().options.fovEffectScale().set(0.0);
                    var player = ctx.mc().player;
                    player.lookAt(
                            EntityAnchorArgument.Anchor.EYES,
                            placed(ctx).getBoundingBox().getCenter());
                    player.setYRot(player.getYRot() + 10);
                    player.setXRot(0);
                    player.yRotO = player.getYRot();
                    player.xRotO = player.getXRot();
                    ctx.put(STARTED_AT, ctx.mc().level.getGameTime());
                })
                .waitUntil(
                        "the flight's wider view eased back, the picture drawn so",
                        ctx -> ctx.mc().level.getGameTime() > ctx.<Long>get(STARTED_AT) + 20)
                .step("note the eyes; the Scene's gizmo moving, in its own axes", ctx -> {
                    ctx.put(EYES, ctx.mc().player.getEyePosition(1f));
                    ctx.put(LOOKED, ctx.mc().player.getViewVector(1f));
                    TransformGizmo tools =
                            EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo();
                    tools.setMode(TransformGizmo.Mode.TRANSLATE);
                    tools.setSpace(TransformGizmo.Space.LOCAL);
                });
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_SELECT);
        s.waitUntil(
                        "Edit Mode on, the camera off the player",
                        ctx -> selecting(ctx) && FreeCamera.active() && ctx.mc().getCameraEntity() != ctx.mc().player)
                .check("from behind the eyes, looking where they looked, in first person", ctx -> {
                    Vec3 behind =
                            ctx.<Vec3>get(EYES).subtract(ctx.<Vec3>get(LOOKED).scale(4));
                    return FreeCamera.position().distanceTo(behind) < 0.05
                            && Vec3.directionFromRotation(FreeCamera.pitch(), FreeCamera.yaw())
                                            .dot(ctx.get(LOOKED))
                                    > 0.999
                            && ctx.mc().options.getCameraType() == CameraType.FIRST_PERSON;
                })
                .waitUntil(
                        "the picture drawn from there",
                        ctx -> GameSelection.cameraAt().distanceTo(FreeCamera.position()) < 0.01)
                .check(
                        "the Scene's tools over it, moving",
                        ctx -> displayed(ctx, "#" + GameView.ID + "_tools") && toolOn(ctx, "translate"))
                .check("nothing boxed yet", ctx -> selectionPixels(ctx) == 0)
                .step("click it where it is in the picture", ctx -> clickPicture(ctx, aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil(
                        "picked: selected in the Runtime pane, unfolded down to its controls",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx)
                                && EsUiTest.editor(ctx).runtime.showsRowForTests(controlsRow(ctx)))
                .waitUntil("and boxed in the picture", ctx -> selectionPixels(ctx) > 20)
                .check(
                        "the body itself in the Inspector: where it is and which way it faces, nothing of its prefab's",
                        ctx -> bodyShown(ctx) != null
                                && bodyShown(ctx).entity() == placed(ctx)
                                && displayed(ctx, "#es_runtime_entity_yaw")
                                && displayed(ctx, "#es_runtime_entity_pitch")
                                && ctx.query().select("#es_runtime_visible").count() == 0)
                // a row reads its value back every tick: one a tick behind what was typed would type over it
                .step(
                        "note where it stands; type an X a block on into the Inspector: there on this client at once",
                        ctx -> {
                            ctx.put(STOOD_AT, placed(ctx).position());
                            bodyField(ctx, "x")
                                    .textField
                                    .setText(String.valueOf(placed(ctx).getX() + 1), true);
                            double x = placed(ctx).getX();
                            ctx.require(
                                    "there (x " + x + ", stood at " + ctx.<Vec3>get(STOOD_AT).x + ")",
                                    Math.abs(x - (ctx.<Vec3>get(STOOD_AT).x + 1)) < 1e-6);
                        })
                .step("a frame on", ctx -> {})
                .step("still there", ctx -> {
                    double x = placed(ctx).getX();
                    ctx.require("still there (x " + x + ")", Math.abs(x - (ctx.<Vec3>get(STOOD_AT).x + 1)) < 1e-6);
                })
                .step("note the time", ctx -> ctx.put(STARTED_AT, ctx.mc().level.getGameTime()))
                .waitUntil("a few ticks on", ctx -> ctx.mc().level.getGameTime() > ctx.<Long>get(STARTED_AT) + 3)
                .check(
                        "the row still says so",
                        ctx -> Math.abs(bodyField(ctx, "x").getValue().doubleValue() - (ctx.<Vec3>get(STOOD_AT).x + 1))
                                < 1e-6)
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("and the server has it there", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    double x = ctx.<Vec3>get(STOOD_AT).x + 1;
                    return serverSays(ctx, () -> Sandboxes.all(server).stream()
                            .map(sandbox -> sandbox.getEntity(body))
                            .filter(Objects::nonNull)
                            .anyMatch(entity -> Math.abs(entity.getX() - x) < 1e-6));
                })
                .step(
                        "type it back",
                        ctx -> bodyField(ctx, "x").textField.setText(String.valueOf(ctx.<Vec3>get(STOOD_AT).x), true))
                .waitUntil("back where it stood", ctx -> placed(ctx).position().distanceTo(ctx.get(STOOD_AT)) < 1e-6)
                // ⚠️ handles put away: a press on one grabs it instead of picking, and the arrows reach across the
                // picture
                .key(GLFW.GLFW_KEY_Q)
                .waitUntil(
                        "no handles: the Scene's tools put away, from the Game view",
                        ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.NONE && !toolOn(ctx, "translate"))
                .step("click there mirrored left to right", ctx -> clickPicture(ctx, 1 - aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil(
                        "nothing there: deselected",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == null)
                .step("click it again", ctx -> clickPicture(ctx, aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil("picked again", ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx))
                .step("click there mirrored top to bottom", ctx -> clickPicture(ctx, aimed(ctx)[0], 1 - aimed(ctx)[1]))
                .waitUntil(
                        "nothing there either",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == null)
                .step("click it once more", ctx -> clickPicture(ctx, aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil(
                        "picked once more, boxed",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx)
                                && selectionPixels(ctx) > 20)
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("its arrows drawn over it", ctx -> gizmoRed(ctx) > 20)
                .check(
                        "move on the Game view's bar; nothing to scale on a body",
                        ctx -> toolOn(ctx, "translate")
                                && !element(ctx, "#" + GameView.ID + "_tool_scale")
                                        .isActive())
                .step(
                        "the world's axes, from the Game view's bar",
                        ctx -> press(ctx, "#" + GameView.ID + "_tool_space"))
                .waitUntil("the Scene's gizmo in them", ctx -> sceneSpace(ctx) == TransformGizmo.Space.GLOBAL)
                .screenshot("the selected body's handles")
                .step("note where it stands, which way it faces, and the level arrow that looks the longer", ctx -> {
                    ctx.put(STOOD_AT, placed(ctx).position());
                    ctx.put(FACED, placed(ctx).getYRot());
                    ctx.put(AXIS, arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2);
                });
        // frozen, a drag shows here at once: nothing comes from the server till the body ticks. Running, the body shows
        // what the server says — put here as well, the server's word pulled it back every tick, a flicker
        s.server(
                "freeze the world, as a pause does",
                sc -> sc.server().tickRateManager().setFrozen(true));
        s.waitUntil("frozen here too", ctx -> ClientSimulation.paused());
        dragNotedArrow(
                s,
                "drag that arrow out along itself, frozen",
                "out along it here at once",
                ctx -> alongAxis(ctx) > 0.25);
        cancelledArrowDrag(s);
        dragFloorIntoTheSky(s);
        // Unreal's End, from up in the air (doc 63 §11.21) — frozen, so a body stays up there, and shows End here at
        // once
        s.step("type a Y two blocks up into the Inspector", ctx -> {
                    ctx.put(STOOD_AT, placed(ctx).position());
                    bodyField(ctx, "y")
                            .textField
                            .setText(String.valueOf(placed(ctx).getY() + 2), true);
                })
                .check("up in the air here", ctx -> placed(ctx).getY() > ctx.<Vec3>get(STOOD_AT).y + 1.9)
                .step("the focus in the picture", ctx -> element(ctx, "#" + GameView.ID + "_frame")
                        .focus());
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_TO_FLOOR);
        s.waitUntil(
                        "End puts it back on the floor here",
                        ctx -> placed(ctx).position().distanceTo(ctx.get(STOOD_AT)) < 1e-3)
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("and the server has it there", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    Vec3 stood = ctx.get(STOOD_AT);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream()
                            .map(sandbox -> sandbox.getEntity(body))
                            .filter(Objects::nonNull)
                            .anyMatch(entity -> entity.position().distanceTo(stood) < 1e-3));
                });
        s.server("let the world go on", sc -> sc.server().tickRateManager().setFrozen(false));
        s.waitUntil("running", ctx -> !ClientSimulation.paused())
                .step("ask the server where the body is", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("here where the server has it, and noted", SimulationScenario::noteWhereTheServerHasIt);
        dragNotedArrow(
                s, "drag it out again, running", "here no further than the server has it", ctx -> alongAxis(ctx) < 0.1);
        s.step("ask the server where it is", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("moved out along that axis on the server, and along nothing else", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    Vec3 stood = ctx.get(STOOD_AT);
                    int axis = ctx.get(AXIS);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream()
                            .map(sandbox -> sandbox.getEntity(body))
                            .filter(Objects::nonNull)
                            .anyMatch(entity -> {
                                Vec3 moved = entity.position().subtract(stood);
                                double along = axis == 0 ? moved.x : moved.z;
                                double across = axis == 0 ? moved.z : moved.x;
                                return along > 0.3 && Math.abs(moved.y) < 0.01 && Math.abs(across) < 0.01;
                            }));
                })
                .step("ask the server where it is now", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("here where the server has it, and noted", SimulationScenario::noteWhereTheServerHasIt)
                // E with the focus in the Game view: the Scene's tools, as anywhere
                .key(GLFW.GLFW_KEY_E)
                .waitUntil(
                        "the Scene's gizmo turns, the Game view's bar with it",
                        ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.ROTATE && toolOn(ctx, "rotate"))
                .check(
                        "the world's axes not to be had: a body's rings are about up and its own right",
                        ctx -> !element(ctx, "#" + GameView.ID + "_tool_space").isActive());
        dragRing(s, "drag a quarter of the way round the ring about up", SimulationScenario::placed, 1);
        s.step("ask the server which way it faces", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("turned on the server, where it stood", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    Vec3 stood = ctx.get(STOOD_AT);
                    float faced = ctx.get(FACED);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream()
                            .map(sandbox -> sandbox.getEntity(body))
                            .filter(Objects::nonNull)
                            .anyMatch(entity -> Math.abs(Mth.wrapDegrees(entity.getYRot() - faced)) > 45
                                    && entity.position().distanceTo(stood) < 0.01));
                })
                .step(
                        "note how it looks up or down",
                        ctx -> ctx.put(PITCHED, placed(ctx).getXRot()));
        dragRing(s, "drag a quarter of the way round the ring about its right", SimulationScenario::placed, 0);
        s.step("ask the server how it looks", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("tipped up or down on the server, where it stood", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    Vec3 stood = ctx.get(STOOD_AT);
                    float pitched = ctx.get(PITCHED);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream()
                            .map(sandbox -> sandbox.getEntity(body))
                            .filter(Objects::nonNull)
                            .anyMatch(entity -> Math.abs(entity.getXRot() - pitched) > 20
                                    && entity.position().distanceTo(stood) < 0.01));
                })
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("the arrows back", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE)
                .step("double-click the controls' row", ctx -> {
                    var bounds = ElementBounds.of(EsUiTest.editor(ctx).runtime.rowForTests(controlsRow(ctx)));
                    for (int i = 0; i < 2; i++) {
                        ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                    }
                })
                .waitUntil("their live tab opened beside the Inspector, in front", ctx -> {
                    ESEditor editor = EsUiTest.editor(ctx);
                    ComponentAddress address = ComponentAddress.of(controls(ctx));
                    return editor.runtime.isShowingForTests(address)
                            && editor.runtime.containerForTests(address) == editor.inspectorView.getViewContainer();
                })
                .screenshot("the running world in the editor")
                .step("click the sky", ctx -> clickPicture(ctx, 0.5, 0.08))
                .waitUntil(
                        "nothing selected, nothing boxed, nothing of it in the Inspector",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == null
                                && selectionPixels(ctx) == 0
                                && running(ctx) == null
                                && bodyShown(ctx) == null)
                .step("note where the camera is, and the body", ctx -> {
                    ctx.put(CAMERA_AT, FreeCamera.position());
                    ctx.put(STOOD_AT, placed(ctx).position());
                });
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_FOCUS);
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_TO_FLOOR);
        s.check(
                "F and End with nothing selected: the camera where it was, the body too",
                ctx -> !FreeCamera.gliding()
                        && FreeCamera.position().equals(ctx.get(CAMERA_AT))
                        && placed(ctx).position().distanceTo(ctx.get(STOOD_AT)) < 1e-6);
        flyTheCamera(s);
        // ⚠️ with a tick of the camera's before its next setup, as one can land: it eases towards what it last looked
        // through, the marker, till that setup tells it otherwise
        s.step("turn Edit Mode off, a camera tick at once, the field of view's effects back", ctx -> {
                    press(ctx, "#es_game_select");
                    ctx.mc().gameRenderer.getMainCamera().tick();
                    ctx.mc().options.fovEffectScale().set(ctx.get(FOV_EFFECTS));
                })
                .waitUntil(
                        "off, the camera back on the player as it was",
                        ctx -> !selecting(ctx)
                                && !FreeCamera.active()
                                && ctx.mc().getCameraEntity() == ctx.mc().player
                                && ctx.mc().options.getCameraType() == CameraType.FIRST_PERSON)
                .step("a frame on", ctx -> {})
                // ⚠️ before a tick has gone by: the camera's eye height eased up from the marker's would still be low
                .step("the view at the player's eyes already, not rising from the feet", ctx -> {
                    var player = ctx.mc().player;
                    Vec3 off = GameSelection.cameraAt().subtract(player.getEyePosition(1f));
                    ctx.require(
                            "at the eyes (" + off + " off; moving "
                                    + player.position().subtract(player.xo, player.yo, player.zo) + ")",
                            off.length() < 0.05);
                })
                .waitUntil("the tools put away with it", ctx -> !displayed(ctx, "#" + GameView.ID + "_tools"));

        // ---- a prefab dragged in from the Resources panel is put down where it is dropped, in the sandbox alone, and
        // selected, as Unreal's is; turned with the gizmo though a mover steers it; Delete takes the selected body out
        // again (doc 63 §11.12)
        s.step(
                        "remember the body Play placed",
                        ctx -> ctx.put(FIRST_BODY, placed(ctx).getId()))
                .step(
                        "arm a drag of the moving prefab's file, as the Resources panel's own",
                        ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(MOVER)), "prefab"));
        EsUiTest.drag(
                s,
                "drag it onto the ground in the picture",
                ctx -> {
                    var source = ElementBounds.of(element(ctx, EsUiTest.DRAG_SOURCE));
                    return new float[] {source.centerX(), source.centerY()};
                },
                ctx -> pictureXY(ctx, 0.5, 0.8));
        // asked how first (doc 63 §11.24): as before unless told otherwise — the new body's own, replacing
        s.timeoutMs(5_000)
                .waitUntil(
                        "asked how it goes in: as the body's own, Replace",
                        ctx -> mountDialogSays(ctx, ESMount.BODY, MountPreset.REPLACE))
                .step("put it in", ctx -> press(ctx, "#es_simulation_mount_confirm"));
        s.timeoutMs(10_000)
                .waitUntil("a second body there, selected in the Runtime pane", ctx -> {
                    Entity dropped = dropped(ctx);
                    return dropped != null && EsUiTest.editor(ctx).runtime.selectedEntity() == dropped;
                })
                .check("steered by its mover", ctx -> ESEntityRuntime.drivingMover(dropped(ctx)) != null)
                .check("on the floor the first stands on, ahead of the player, facing them", ctx -> {
                    Entity dropped = dropped(ctx);
                    var first = ctx.mc().level.getEntity(ctx.<Integer>get(FIRST_BODY));
                    var player = ctx.mc().player;
                    Vec3 toPlayer = player.position().subtract(dropped.position());
                    Vec3 level = new Vec3(toPlayer.x, 0, toPlayer.z).normalize();
                    return first != null
                            && Math.abs(dropped.getY() - first.getY()) < 0.01
                            && dropped.position().subtract(player.position()).dot(player.getLookAngle()) > 0
                            && Vec3.directionFromRotation(0f, dropped.getYRot()).dot(level) > 0.9;
                })
                .screenshot("a body dragged in")
                .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE)
                        .removeSelf())
                .waitUntil(
                        "the body itself in the Inspector, in front",
                        ctx -> bodyShown(ctx) != null
                                && bodyShown(ctx).entity() == dropped(ctx)
                                && inFront(EsUiTest.editor(ctx).inspectorView))
                .step(
                        "click its mount's row",
                        ctx -> clickRow(
                                ctx,
                                DebugHierarchyNode.of(droppedRoot(ctx), DebugHierarchyNode.Listing.EVERYTHING)
                                        .getParent()))
                .waitUntil("which prefab it wears there, and how, to be changed here", ctx -> {
                    var shown = EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
                    return shown instanceof RuntimeMountInspector mount
                            && mount.mount().prefab().equals(ctx.get(MOVER))
                            && mountFlag(ctx, "control").getValue()
                            && mountFlag(ctx, "control").inlineContainer.isActive()
                            && !mountFlag(ctx, "fit_host").getValue();
                })
                .screenshot("a mount in the Inspector")
                // changed there, on the server, its tree kept (doc 63 §11.24)
                .step("note its tree's root", ctx -> ctx.put(BUILT, droppedRoot(ctx)))
                .step("tick As Tall as the Body", ctx -> clickBox(ctx, mountFlag(ctx, "fit_host")))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil(
                        "worn so on the server, Custom now; the same tree here",
                        ctx -> serverWears(
                                        ctx,
                                        dropped(ctx).getUUID(),
                                        ESMount.BODY,
                                        ESMountFlags.REPLACE | ESMountFlags.FIT_HOST)
                                && mountPreset(ctx) == MountPreset.CUSTOM
                                && droppedRoot(ctx) == ctx.get(BUILT))
                .step("untick it", ctx -> clickBox(ctx, mountFlag(ctx, "fit_host")))
                .step("ask the server again", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil(
                        "Replace again",
                        ctx -> serverWears(ctx, dropped(ctx).getUUID(), ESMount.BODY, ESMountFlags.REPLACE)
                                && mountPreset(ctx) == MountPreset.REPLACE)
                .step(
                        "click its tree's root's row",
                        ctx -> clickRow(
                                ctx, DebugHierarchyNode.of(droppedRoot(ctx), DebugHierarchyNode.Listing.EVERYTHING)))
                .waitUntil(
                        "its tree's root in the Inspector",
                        ctx -> running(ctx) != null && running(ctx).object() == droppedRoot(ctx))
                .step("note the History; hide the root here, as a script of its might", ctx -> {
                    ctx.put(HISTORY, historyMark(ctx));
                    droppedRoot(ctx).setVisible(false);
                })
                .waitUntil("the Inspector's Visible goes off with it", ctx -> !visibleRow(ctx)
                        .getValue())
                .step("click the Inspector's Visible", ctx -> {
                    var toggle = ElementBounds.of(visibleRow(ctx).toggle.toggleButton);
                    ctx.input().moveTo(toggle.centerX(), toggle.centerY());
                    ctx.input().mouseDown(toggle.centerX(), toggle.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(toggle.centerX(), toggle.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil(
                        "shown again on this client, by the Inspector",
                        ctx -> droppedRoot(ctx).isVisible() && visibleRow(ctx).getValue())
                .check("and nothing put on the document's History", ctx -> historyMark(ctx)
                        .equals(ctx.get(HISTORY)))
                .step("click its mover's row in the Runtime pane", ctx -> {
                    var row = ElementBounds.of(EsUiTest.editor(ctx)
                            .runtime
                            .rowForTests(
                                    DebugHierarchyNode.of(droppedMover(ctx), DebugHierarchyNode.Listing.EVERYTHING)));
                    ctx.input().moveTo(row.centerX(), row.centerY());
                    ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil(
                        "the Inspector on the object it is on, opened at its group",
                        ctx -> running(ctx) != null
                                && running(ctx).object() == droppedRoot(ctx)
                                && running(ctx).groupOf(droppedMover(ctx)) != null
                                && !running(ctx).groupOf(droppedMover(ctx)).isCollapse())
                .screenshot("the running world's object in the Inspector")
                .step("double-click its mover's row", ctx -> {
                    var row = ElementBounds.of(EsUiTest.editor(ctx)
                            .runtime
                            .rowForTests(
                                    DebugHierarchyNode.of(droppedMover(ctx), DebugHierarchyNode.Listing.EVERYTHING)));
                    for (int i = 0; i < 2; i++) {
                        ctx.input().moveTo(row.centerX(), row.centerY());
                        ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                        ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                    }
                })
                .waitUntil(
                        "its live tab, in front",
                        ctx -> EsUiTest.editor(ctx).runtime.isShowingForTests(ComponentAddress.of(droppedMover(ctx))))
                .step(
                        "note what the Inspector shows; drop the trees here, the pane to look before they are built",
                        ctx -> {
                            ctx.put(BUILT, running(ctx).object());
                            ESLevelRuntime.reloadPrefabs(ctx.mc().level);
                            DebugHierarchyNode.nextTickForTests();
                        })
                .timeoutMs(10_000)
                .waitUntil("the Inspector on the root built anew, its mover's row selected again", ctx -> {
                    DebugHierarchyNode selected = EsUiTest.editor(ctx).runtime.selectedRow();
                    return running(ctx) != null
                            && running(ctx).object() != ctx.get(BUILT)
                            && running(ctx).object() == droppedRoot(ctx)
                            && selected != null
                            && selected.kind() == DebugHierarchyNode.Kind.COMPONENT
                            && selected.resolveComponent() == droppedMover(ctx);
                })
                .check(
                        "the live tab still in front",
                        ctx -> EsUiTest.editor(ctx).runtime.isShowingForTests(ComponentAddress.of(droppedMover(ctx))))
                .step("note the body; show the server's copy", ctx -> {
                    ctx.put(BODY, dropped(ctx).getUUID());
                    runtimeCopy(ctx).setValue(RuntimeCopy.SERVER, true);
                })
                .waitUntil("the server's side in the Inspector, in front", ctx -> {
                    RuntimeObjectInspector shown = running(ctx);
                    return shown != null
                            && shown.copy() == RuntimeCopy.SERVER
                            && shown.object() != droppedRoot(ctx)
                            && inFront(EsUiTest.editor(ctx).inspectorView);
                })
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's own object, not a copy of it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    ESObject shown = running(ctx).object();
                    return serverSays(ctx, () -> serverRoot(server, body) == shown);
                })
                .server("hide the root on the server alone", sc -> serverRoot(sc.server(), sc.get(BODY))
                        .setVisible(false))
                .waitUntil(
                        "the Inspector's Visible goes off with the server's, this client's still shown",
                        ctx -> !visibleRow(ctx).getValue() && droppedRoot(ctx).isVisible())
                // ⚠️ opened at the mover, the object's own rows are scrolled out of view
                .step("scroll the Inspector to its top", ctx -> EsUiTest.editor(ctx)
                        .inspectorView
                        .inspector
                        .scrollerView
                        .verticalScroller
                        .setNormalizedValue(0))
                .step("note the History; click the Inspector's Visible", ctx -> {
                    ctx.put(HISTORY, historyMark(ctx));
                    clickBox(ctx, visibleRow(ctx));
                })
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("shown again on the server, by the Inspector", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> serverRoot(server, body).isVisible());
                })
                .check("nothing put on the document's History", ctx -> historyMark(ctx)
                        .equals(ctx.get(HISTORY)))
                .waitUntil("the mover's group opened in it", ctx -> serverMoverSwitch(ctx) != null)
                .screenshot("the server's copy in the Inspector")
                .step("click the server's mover's switch", ctx -> clickBox(ctx, serverMoverSwitch(ctx)))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("its mover stopped on the server", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> !serverRoot(server, body)
                            .getComponent(CharacterMovementComponent.class)
                            .isActive());
                })
                .waitUntil("the switch shows it off", ctx -> !serverMoverSwitch(ctx)
                        .getValue())
                .step("click it again", ctx -> clickBox(ctx, serverMoverSwitch(ctx)))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("its mover going again", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> serverRoot(server, body)
                            .getComponent(CharacterMovementComponent.class)
                            .isActive());
                })
                .check(
                        "a plain field of the server's mover in its group, not yet 0.75",
                        ctx -> serverMoverField(ctx, "eventSchedulingMinDelay") != null
                                && serverMoverField(ctx, "eventSchedulingMinDelay")
                                                .getValue()
                                                .floatValue()
                                        != 0.75f)
                .step("type 0.75 into it", ctx -> serverMoverField(ctx, "eventSchedulingMinDelay")
                        .textField
                        .setText("0.75", true))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's mover has it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(
                            ctx,
                            () -> serverRoot(server, body)
                                            .getComponent(CharacterMovementComponent.class)
                                            .eventSchedulingMinDelay()
                                    == 0.75f);
                })
                .waitUntil(
                        "and the row shows it",
                        ctx -> serverMoverField(ctx, "eventSchedulingMinDelay")
                                        .getValue()
                                        .floatValue()
                                == 0.75f)
                // a group the mover builds by hand, out of what its modes share: a row like any other here
                .check(
                        "its walking speed in the settings group, not yet 7.5",
                        ctx -> serverMoverField(ctx, "maxSpeed") != null
                                && serverMoverField(ctx, "maxSpeed").getValue().floatValue() != 7.5f)
                .step(
                        "type 7.5 into it",
                        ctx -> serverMoverField(ctx, "maxSpeed").textField.setText("7.5", true))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's mover walks at it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> walkingSpeed(serverRoot(server, body)) == 7.5f);
                })
                .check(
                        "this client's not: an edit changes the side it is on alone",
                        ctx -> walkingSpeed(droppedRoot(ctx)) != 7.5f)
                .step(
                        "note the server's object",
                        ctx -> ctx.put(BUILT, running(ctx).object()));
        s.server("reload the sandbox, as a save does", sc -> Simulations.reload(sc.player()));
        s.timeoutMs(10_000)
                .waitUntil(
                        "the Inspector on the server's root built anew",
                        ctx -> running(ctx) != null
                                && running(ctx).copy() == RuntimeCopy.SERVER
                                && running(ctx).object() != ctx.get(BUILT))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's own again", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    ESObject shown = running(ctx).object();
                    return serverSays(ctx, () -> serverRoot(server, body) == shown);
                })
                .step("this client's copy again", ctx -> runtimeCopy(ctx).setValue(RuntimeCopy.CLIENT, true))
                .waitUntil(
                        "the Inspector on the live root again",
                        ctx -> running(ctx) != null
                                && running(ctx).copy() == RuntimeCopy.CLIENT
                                && running(ctx).object() == droppedRoot(ctx))
                .step(
                        "note what the Inspector shows",
                        ctx -> ctx.put(BUILT, running(ctx).object()));
        s.server("reload the sandbox, as a save does", sc -> Simulations.reload(sc.player()));
        // ⚠️ the selected row goes with the old tree only if the pane looks between the two: then it is picked again
        s.timeoutMs(10_000)
                .waitUntil("the Inspector on the root built anew, a row of it selected", ctx -> {
                    DebugHierarchyNode selected = EsUiTest.editor(ctx).runtime.selectedRow();
                    return running(ctx) != null
                            && running(ctx).object() != ctx.get(BUILT)
                            && running(ctx).object() == droppedRoot(ctx)
                            && selected != null
                            && selected.resolveObject() == droppedRoot(ctx);
                })
                // an object's handles are the Scene's on its own transform, on the side the Inspector shows
                .step("turn Edit Mode on", ctx -> press(ctx, "#es_game_select"))
                .waitUntil(
                        "on, the root's arrows drawn: what the Inspector shows",
                        ctx -> selecting(ctx)
                                && gizmoRed(ctx) > 20
                                && !EsUiTest.editor(ctx).gameView.gizmo().onBody())
                .check("scale to be had for an object", ctx -> element(ctx, "#" + GameView.ID + "_tool_scale")
                        .isActive())
                .step("note the History, where the root and its body are, and the root's longer level arrow", ctx -> {
                    ctx.put(HISTORY, historyMark(ctx));
                    ctx.put(DROPPED_AT, dropped(ctx).position());
                    ctx.put(ROOT_AT, droppedRoot(ctx).transform().levelPosition());
                    ctx.put(AXIS, arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2);
                    ctx.put(BODY, dropped(ctx).getUUID());
                });
        dragNotedArrow(
                s,
                "drag the root's arrow out along itself",
                "the root out along it here at once",
                ctx -> droppedRoot(ctx).transform().levelPosition().distance(ctx.get(ROOT_AT)) > 0.1);
        s.check("its body where it stood", ctx -> dropped(ctx).position().distanceTo(ctx.get(DROPPED_AT)) < 1e-3)
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's root where it was: this client's was moved", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(
                            ctx,
                            () -> serverRoot(server, body)
                                            .transform()
                                            .localPosition()
                                            .length()
                                    < 1e-4);
                })
                .step("note this client's root; show the server's", ctx -> {
                    ctx.put(ROOT_AT, droppedRoot(ctx).transform().levelPosition());
                    runtimeCopy(ctx).setValue(RuntimeCopy.SERVER, true);
                })
                .waitUntil(
                        "the server's root in the Inspector, its arrows drawn where it is",
                        ctx -> running(ctx) != null && running(ctx).copy() == RuntimeCopy.SERVER && gizmoRed(ctx) > 20);
        dragNotedArrow(
                s,
                "drag the server's root's arrow out along itself",
                "this client's root left where it was",
                ctx -> droppedRoot(ctx).transform().levelPosition().distance(ctx.get(ROOT_AT)) < 1e-4);
        s.step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's root moved out", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(
                            ctx,
                            () -> serverRoot(server, body)
                                            .transform()
                                            .localPosition()
                                            .length()
                                    > 0.1);
                })
                .check("nothing put on the document's History", ctx -> historyMark(ctx)
                        .equals(ctx.get(HISTORY)))
                .step("this client's copy again, its root put back", ctx -> {
                    runtimeCopy(ctx).setValue(RuntimeCopy.CLIENT, true);
                    droppedRoot(ctx).transform().localPosition(0, 0, 0);
                })
                .server(
                        "and the server's",
                        sc -> serverRoot(sc.server(), sc.get(BODY)).transform().localPosition(0, 0, 0))
                // ⚠️ its mover writes the facing it keeps over the body every tick: one given to the body alone is gone
                // the tick after
                .step(
                        "the dropped body itself, as a click on its row in the Runtime pane does",
                        ctx -> EsUiTest.editor(ctx).runtime.select(dropped(ctx)))
                .waitUntil(
                        "its arrows drawn",
                        ctx -> bodyShown(ctx) != null
                                && EsUiTest.editor(ctx).gameView.gizmo().onBody()
                                && gizmoRed(ctx) > 20)
                .step("note where both bodies stand; the pointer off in a corner", ctx -> {
                    ctx.put(DROPPED_AT, dropped(ctx).position());
                    ctx.put(FIRST_AT, placed(ctx).position());
                    float[] corner = pictureXY(ctx, 0.02, 0.98);
                    ctx.input().moveTo(corner[0], corner[1]);
                })
                // ⚠️ with no frame drawn since the pointer was in the corner: the press is where it is pressed
                .step("press on the dropped body's longer level arrow, well out along it", ctx -> {
                    float[] arrow = EsUiTest.editor(ctx)
                            .gameView
                            .arrowForTests(arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2, 0.7);
                    ctx.put(GRABBED, arrow);
                    ctx.input().mouseDown(arrow[0], arrow[1], Keys.MOUSE_LEFT);
                })
                .waitUntil("held", ctx -> EsUiTest.editor(ctx).gameView.gizmo().isDragging())
                .step("drag it out along itself", ctx -> dragAlongGrabbed(ctx, 30))
                .waitUntil("out", ctx -> dropped(ctx).position().distanceTo(ctx.get(DROPPED_AT)) > 0.2)
                .step(
                        "select the first body in the Runtime pane, the button still down",
                        ctx -> EsUiTest.editor(ctx).runtime.select(placed(ctx)))
                .waitUntil(
                        "the drag over, the handles on the first body",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx)
                                && !EsUiTest.editor(ctx).gameView.gizmo().isDragging())
                .step("drag on", ctx -> dragAlongGrabbed(ctx, 60))
                .waitUntil("the server's time", ctx -> remember(ctx, STARTED_AT, serverTime(ctx)))
                .waitUntil("five ticks on", ctx -> {
                    Long now = serverTime(ctx);
                    return now != null && now >= ctx.<Long>get(STARTED_AT) + 5;
                })
                .step("let go", ctx -> {
                    float[] arrow = ctx.get(GRABBED);
                    ctx.input().mouseUp(arrow[0] + arrow[2] * 60, arrow[1] + arrow[3] * 60, Keys.MOUSE_LEFT);
                })
                .step("ask the server where the two are", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the first where it stood, the dropped one out where the drag left it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID first = placed(ctx).getUUID();
                    UUID other = dropped(ctx).getUUID();
                    Vec3 firstAt = ctx.get(FIRST_AT);
                    Vec3 droppedAt = ctx.get(DROPPED_AT);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream().anyMatch(sandbox -> {
                        Entity one = sandbox.getEntity(first);
                        Entity two = sandbox.getEntity(other);
                        return one != null
                                && two != null
                                && one.position().distanceTo(firstAt) < 0.01
                                && two.position().distanceTo(droppedAt) > 0.2;
                    }));
                })
                .step(
                        "select the dropped body again",
                        ctx -> EsUiTest.editor(ctx).runtime.select(dropped(ctx)))
                .waitUntil(
                        "its arrows drawn",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == dropped(ctx) && gizmoRed(ctx) > 20)
                .step(
                        "note which way it faces",
                        ctx -> ctx.put(FACED, dropped(ctx).getYRot()))
                .key(GLFW.GLFW_KEY_E)
                .waitUntil("its rings", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.ROTATE);
        dragRing(s, "drag a quarter of the way round its ring about up", SimulationScenario::dropped, 1);
        s.step("ask the server which way it faces", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("turned on the server, and its mover facing so", SimulationScenario::moverTurned)
                .waitUntil("the server's time", ctx -> remember(ctx, STARTED_AT, serverTime(ctx)))
                .waitUntil("ten ticks on", ctx -> {
                    Long now = serverTime(ctx);
                    return now != null && now >= ctx.<Long>get(STARTED_AT) + 10;
                })
                .step("ask the server again", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("still turned: its mover kept the facing it was given", SimulationScenario::moverTurned);
        // frozen, turned and then moved: the move keeps the turn. ⚠️ Its facing is its mover's — this client's copy of
        // a
        // body a mover drives never takes in a look while frozen, and the one it takes in running is rounded
        s.server("freeze the world", sc -> sc.server().tickRateManager().setFrozen(true));
        s.waitUntil("frozen here too", ctx -> ClientSimulation.paused())
                .step("note which way it faces", ctx -> ctx.put(FACED, Simulations.yawOf(dropped(ctx))));
        dragRing(s, "frozen, a quarter of the way round its ring about up", SimulationScenario::dropped, 1);
        s.check(
                        "turned here at once",
                        ctx -> Math.abs(Mth.wrapDegrees(Simulations.yawOf(dropped(ctx)) - ctx.<Float>get(FACED))) > 45)
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("the arrows back", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE)
                .step("note where it stands, and its longer level arrow", ctx -> {
                    ctx.put(DROPPED_AT, dropped(ctx).position());
                    ctx.put(AXIS, arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2);
                });
        dragNotedArrow(
                s,
                "frozen, drag its arrow out",
                "out here at once",
                ctx -> dropped(ctx).position().distanceTo(ctx.get(DROPPED_AT)) > 0.1);
        s.server("let the world go on", sc -> sc.server().tickRateManager().setFrozen(false));
        s.waitUntil("running", ctx -> !ClientSimulation.paused())
                .step("ask the server which way it faces", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(
                        "moved and still turned on the server",
                        ctx -> moverTurned(ctx) && dropped(ctx).position().distanceTo(ctx.get(DROPPED_AT)) > 0.1)
                .step("click its row in the Runtime pane", ctx -> clickRuntimeRow(ctx, dropped(ctx)))
                .key(GLFW.GLFW_KEY_DELETE)
                .timeoutMs(10_000)
                .waitUntil(
                        "Delete takes it out, the first body left",
                        ctx -> dropped(ctx) == null && ctx.mc().level.getEntity(ctx.<Integer>get(FIRST_BODY)) != null)
                .waitUntil("and the Inspector lets go of it", ctx -> running(ctx) == null && bodyShown(ctx) == null)
                .step("turn Edit Mode off", ctx -> press(ctx, "#es_game_select"))
                .waitUntil(
                        "off again, the camera the player's",
                        ctx -> !selecting(ctx) && ctx.mc().getCameraEntity() == ctx.mc().player);
        // an empty prefab is listed, selected and deleted as any (the user's new.esprefab looked as if it had not gone
        // in)
        s.step(
                "arm a drag of the empty prefab's file",
                ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(EMPTY)), "prefab"));
        EsUiTest.drag(
                s,
                "drag it onto the ground",
                ctx -> {
                    var source = ElementBounds.of(element(ctx, EsUiTest.DRAG_SOURCE));
                    return new float[] {source.centerX(), source.centerY()};
                },
                ctx -> pictureXY(ctx, 0.5, 0.8));
        s.timeoutMs(5_000)
                .waitUntil("asked how", ctx -> mountDialogSays(ctx, ESMount.BODY, MountPreset.REPLACE))
                .step("put it in", ctx -> press(ctx, "#es_simulation_mount_confirm"));
        s.timeoutMs(10_000)
                .waitUntil("there, listed and selected in the Runtime pane, itself in the Inspector", ctx -> {
                    Entity empty = carrying(ctx, EMPTY);
                    // unfolded: the body arrives before what it wears, and was once revealed as an empty row
                    return empty != null
                            && EsUiTest.editor(ctx).runtime.selectedEntity() == empty
                            && EsUiTest.editor(ctx).runtime.showsRowForTests(mountRowOf(ctx, empty))
                            && EsUiTest.editor(ctx)
                                    .runtime
                                    .showsRowForTests(runtimeRoot().entity(empty.getId()))
                            && bodyShown(ctx) != null
                            && bodyShown(ctx).entity() == empty;
                })
                .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE)
                        .removeSelf());
        // the Runtime pane's search: bodies the text is not in hidden, and with them nothing lost
        s.check(
                        "both bodies listed",
                        ctx -> runtimeRowShown(ctx, carrying(ctx, EMPTY)) && runtimeRowShown(ctx, firstBody(ctx)))
                .typeInto("#es_runtime_search", "no body is called this")
                .waitUntil(
                        "every body's row hidden, the empty one still selected and in the Inspector",
                        ctx -> !runtimeRowShown(ctx, carrying(ctx, EMPTY))
                                && !runtimeRowShown(ctx, firstBody(ctx))
                                && EsUiTest.editor(ctx).runtime.selectedEntity() == carrying(ctx, EMPTY)
                                && bodyShown(ctx) != null)
                .step("search for its number", ctx -> searchField(ctx)
                        .setText("#" + carrying(ctx, EMPTY).getId(), true))
                .waitUntil(
                        "its row back, the first body's still hidden",
                        ctx -> runtimeRowShown(ctx, carrying(ctx, EMPTY)) && !runtimeRowShown(ctx, firstBody(ctx)))
                .typeInto("#es_runtime_search", "")
                .waitUntil(
                        "emptied, every row back",
                        ctx -> EsUiTest.editor(ctx).runtime.filter().isEmpty()
                                && runtimeRowShown(ctx, carrying(ctx, EMPTY))
                                && runtimeRowShown(ctx, firstBody(ctx)))
                // its one mount taken off: the body stays, wearing nothing, listed still (doc 63 §11.25)
                .step(
                        "note the empty body",
                        ctx -> ctx.put(EMPTY_BODY, carrying(ctx, EMPTY).getId()))
                .step(
                        "right-click the empty body's mount row",
                        ctx -> rightClickRow(ctx, mountRowOf(ctx, carrying(ctx, EMPTY))));
        EsUiTest.clickMenuLeaf(s, "take it off from the menu", "Remove Mount");
        s.step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(10_000)
                .waitUntil("off, here and on the server; the body still there, listed, wearing nothing", ctx -> {
                    Entity body = ctx.mc().level.getEntity(ctx.<Integer>get(EMPTY_BODY));
                    if (body == null || carrying(ctx, EMPTY) != null) {
                        return false;
                    }
                    UUID id = body.getUUID();
                    var server = ctx.mc().getSingleplayerServer();
                    return EsUiTest.editor(ctx)
                                    .runtime
                                    .showsRowForTests(runtimeRoot().entity(body.getId()))
                            && serverSays(ctx, () -> Sandboxes.all(server).stream()
                                    .map(sandbox -> sandbox.getEntity(id))
                                    .filter(Objects::nonNull)
                                    .anyMatch(entity -> entity.isAlive()
                                            && IESEntity.of(entity).esMounts().isEmpty()));
                })
                .step(
                        "right-click its row",
                        ctx -> rightClickRuntimeRow(ctx, ctx.mc().level.getEntity(ctx.<Integer>get(EMPTY_BODY))));
        EsUiTest.clickMenuLeaf(s, "delete it from the menu", "Delete Body");
        s.timeoutMs(10_000)
                .waitUntil(
                        "the menu takes it out", ctx -> ctx.mc().level.getEntity(ctx.<Integer>get(EMPTY_BODY)) == null);

        // ---- prefabs dropped onto bodies, and onto nothing (doc 63 §11.24)
        dropPrefab(s, "drop the hat on the first body's row", HAT, ctx -> runtimeRowXY(ctx, firstBody(ctx)), null);
        s.timeoutMs(5_000)
                .waitUntil(
                        "asked how it goes on the first body: under its own name, drawn over it",
                        ctx -> asking(ctx) != null
                                && asking(ctx).onto() == firstBody(ctx)
                                && mountDialogSays(ctx, "uitest_simulation_hat", MountPreset.ADDITIVE))
                .screenshot("the mount dialog")
                .step("put it on", ctx -> press(ctx, "#es_simulation_mount_confirm"))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil(
                        "worn so on the server, and listed here under the body",
                        ctx -> serverWears(
                                        ctx, firstBody(ctx).getUUID(), "uitest_simulation_hat", ESMountFlags.ADDITIVE)
                                && EsUiTest.editor(ctx).runtime.showsRowForTests(hatRow(ctx)));
        dropPrefab(s, "drop it on the same row again", HAT, ctx -> runtimeRowXY(ctx, firstBody(ctx)), null);
        s.timeoutMs(5_000)
                .waitUntil(
                        "a name of its own this time, nothing said to be replaced",
                        ctx -> mountDialogSays(ctx, "uitest_simulation_hat_2", MountPreset.ADDITIVE)
                                && !element(ctx, "#es_simulation_mount_said").isDisplayed())
                .typeInto("#es_simulation_mount_id_field", "uitest_simulation_hat")
                .waitUntil("said to replace the one it wears", ctx -> {
                    UIElement said = element(ctx, "#es_simulation_mount_said");
                    return said.isDisplayed()
                            && said instanceof Label label
                            && label.getText().getString().contains("uitest_simulation_hat");
                })
                // longer than the window is wide: the title and the prefab cut and rolled, the sentence wrapped
                .check(
                        "every line of it inside the window, cut there or wrapped",
                        ctx -> insideMountDialog(ctx, "#es_simulation_mount_title")
                                && insideMountDialog(ctx, "#es_simulation_mount_prefab")
                                && insideMountDialog(ctx, "#es_simulation_mount_said")
                                && rolls(ctx, "#es_simulation_mount_title")
                                && rolls(ctx, "#es_simulation_mount_prefab")
                                && ((Label) element(ctx, "#es_simulation_mount_said"))
                                                .getTextStyle()
                                                .textWrap()
                                        == TextWrap.WRAP)
                .screenshot("the mount dialog saying what it replaces")
                .step("as its skin", ctx -> presetRow(ctx).selector.setSelected(MountPreset.SKIN, true))
                .waitUntil(
                        "Skin: its own model hidden, nothing driven",
                        ctx -> mountDialogSays(ctx, "uitest_simulation_hat", MountPreset.SKIN)
                                && dialogFlag(ctx, "hide_host_render").getValue()
                                && !dialogFlag(ctx, "control").getValue())
                .step("put it on", ctx -> press(ctx, "#es_simulation_mount_confirm"))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil(
                        "the one worn as a skin now, still one",
                        ctx -> serverWears(ctx, firstBody(ctx).getUUID(), "uitest_simulation_hat", ESMountFlags.SKIN))
                .step("right-click its row", ctx -> rightClickRow(ctx, hatRow(ctx)));
        EsUiTest.clickMenuLeaf(s, "take it off from the menu", "Remove Mount");
        s.step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil("off on the server, its row gone here; the body itself still there", ctx -> {
                    UUID first = firstBody(ctx).getUUID();
                    var server = ctx.mc().getSingleplayerServer();
                    return !EsUiTest.editor(ctx).runtime.showsRowForTests(hatRow(ctx))
                            && serverSays(ctx, () -> Sandboxes.all(server).stream()
                                    .map(sandbox -> sandbox.getEntity(first))
                                    .filter(Objects::nonNull)
                                    .anyMatch(entity -> IESEntity.of(entity).esMounts().stream()
                                                    .noneMatch(m -> m.id().equals("uitest_simulation_hat"))
                                            && !IESEntity.of(entity).esMounts().isEmpty()));
                });
        dropPrefab(
                s,
                "drop the hat on no row of the Runtime pane",
                HAT,
                ctx -> {
                    // below the last row, whatever is unfolded
                    var pane = ElementBounds.of(EsUiTest.editor(ctx).runtime.hierarchyContent());
                    float last = pane.y();
                    for (UIElement row : EsUiTest.editor(ctx)
                            .runtime
                            .hierarchyForTests()
                            .getNodeUIs()
                            .values()) {
                        if (row.isDisplayed()) {
                            last = Math.max(last, ElementBounds.of(row).bottom());
                        }
                    }
                    ctx.require("room below the rows", last + 12 < pane.bottom());
                    return new float[] {pane.centerX(), (last + pane.bottom()) / 2};
                },
                null);
        s.timeoutMs(5_000)
                .waitUntil(
                        "asked how it goes into the world: the body's own, Replace",
                        ctx -> asking(ctx) != null
                                && asking(ctx).onto() == null
                                && mountDialogSays(ctx, ESMount.BODY, MountPreset.REPLACE))
                .step("put it in", ctx -> press(ctx, "#es_simulation_mount_confirm"))
                .timeoutMs(10_000)
                .waitUntil("a body wearing it, ahead of the camera, selected", ctx -> {
                    Entity hat = carrying(ctx, HAT);
                    return hat != null
                            && hat.position().subtract(GameSelection.cameraAt()).dot(new Vec3(GameSelection.look())) > 0
                            && EsUiTest.editor(ctx).runtime.selectedEntity() == hat;
                })
                .step("right-click its row", ctx -> rightClickRuntimeRow(ctx, carrying(ctx, HAT)));
        EsUiTest.clickMenuLeaf(s, "delete it from the menu", "Delete Body");
        s.timeoutMs(10_000).waitUntil("the menu takes it out", ctx -> carrying(ctx, HAT) == null);
        dropPrefab(
                s,
                "drag the hat over the first body in the picture",
                HAT,
                ctx -> {
                    double[] at = GameSelection.toPicture(
                            firstBody(ctx).getBoundingBox().getCenter());
                    ctx.require("the first body in the picture", at != null);
                    return pictureXY(ctx, at[0], at[1]);
                },
                held -> held.timeoutMs(5_000)
                        .waitUntil(
                                "boxed in the drop colour while over it",
                                ctx -> EsUiTest.editor(ctx).gameView.dropTarget() == firstBody(ctx)
                                        && dropTargetPixels(ctx) > 20)
                        .screenshot("a body boxed for the drop"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "let go there, asked about putting it on that body",
                        ctx -> asking(ctx) != null && asking(ctx).onto() == firstBody(ctx))
                .check(
                        "no box once let go",
                        ctx -> EsUiTest.editor(ctx).gameView.dropTarget() == null)
                .step("cancel", ctx -> {
                    press(ctx, "#es_simulation_mount_cancel");
                    ctx.put(SINCE, System.nanoTime());
                })
                .waitUntil("closed", ctx -> asking(ctx) == null)
                // long enough for a request sent anyway to have arrived; then asked of the server, not this copy
                .waitUntil("half a second on", ctx -> millisSince(ctx) > 500)
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil("nothing put on it on the server", ctx -> {
                    UUID first = firstBody(ctx).getUUID();
                    ResourceLocation hat = ctx.get(HAT);
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).stream()
                            .map(sandbox -> sandbox.getEntity(first))
                            .filter(Objects::nonNull)
                            .anyMatch(entity -> IESEntity.of(entity).esMounts().stream()
                                    .noneMatch(m -> m.prefab().equals(hat))));
                });
        // two dropped together: asked about in turn; cancelling the second keeps the first
        dropPrefabs(
                s,
                "drop the hat and the empty prefab together on the first body's row",
                List.of(HAT, EMPTY),
                ctx -> runtimeRowXY(ctx, firstBody(ctx)),
                null);
        s.timeoutMs(5_000)
                .waitUntil(
                        "asked about the hat first",
                        ctx -> asking(ctx) != null && asking(ctx).prefab().equals(ctx.get(HAT)))
                .step("put it on", ctx -> press(ctx, "#es_simulation_mount_confirm"))
                .timeoutMs(5_000)
                .waitUntil(
                        "then about the empty one, on the same body",
                        ctx -> asking(ctx) != null
                                && asking(ctx).prefab().equals(ctx.get(EMPTY))
                                && asking(ctx).onto() == firstBody(ctx))
                .step("cancel it", ctx -> press(ctx, "#es_simulation_mount_cancel"))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil("the hat on it on the server, the empty one not", ctx -> {
                    UUID first = firstBody(ctx).getUUID();
                    ResourceLocation empty = ctx.get(EMPTY);
                    var server = ctx.mc().getSingleplayerServer();
                    return asking(ctx) == null
                            && serverSays(ctx, () -> Sandboxes.all(server).stream()
                                    .map(sandbox -> sandbox.getEntity(first))
                                    .filter(Objects::nonNull)
                                    .anyMatch(entity -> IESEntity.of(entity).esMounts().stream()
                                                    .anyMatch(m -> m.id().equals("uitest_simulation_hat"))
                                            && IESEntity.of(entity).esMounts().stream()
                                                    .noneMatch(m -> m.prefab().equals(empty))));
                })
                .step(
                        "the hat off again",
                        ctx -> ClientSimulation.requestUnmount(firstBody(ctx).getId(), "uitest_simulation_hat"))
                .timeoutMs(5_000)
                .waitUntil("off", ctx -> hatRow(ctx) == null);
        // a vanilla mob is put on as well, and listed once it wears something
        s.server("a pig in front of the player, standing still", sc -> {
            var player = sc.player();
            Vec3 ahead = Vec3.directionFromRotation(0f, player.getYRot()).scale(5);
            Pig pig = EntityType.PIG.create(player.level());
            if (pig == null) {
                throw new IllegalStateException("no pig");
            }
            pig.setNoAi(true);
            pig.moveTo(player.getX() + ahead.x, player.getY(), player.getZ() + ahead.z, 0f, 0f);
            player.level().addFreshEntity(pig);
            sc.put(PIG, pig.getId());
        });
        s.timeoutMs(5_000).waitUntil("the pig here, in the picture, not listed", ctx -> {
            Entity pig = ctx.mc().level.getEntity(ctx.<Integer>get(PIG));
            return pig != null
                    && GameSelection.toPicture(pig.getBoundingBox().getCenter()) != null
                    && !DebugHierarchyNode.lists(pig, DebugHierarchyNode.Listing.EVERYTHING);
        });
        dropPrefab(
                s,
                "drag the hat onto the pig in the picture",
                HAT,
                ctx -> {
                    double[] at = GameSelection.toPicture(ctx.mc()
                            .level
                            .getEntity(ctx.<Integer>get(PIG))
                            .getBoundingBox()
                            .getCenter());
                    return pictureXY(ctx, at[0], at[1]);
                },
                held -> held.timeoutMs(5_000)
                        .waitUntil(
                                "the pig boxed",
                                ctx -> EsUiTest.editor(ctx).gameView.dropTarget()
                                        == ctx.mc().level.getEntity(ctx.<Integer>get(PIG))));
        s.timeoutMs(5_000)
                .waitUntil(
                        "asked about putting it on the pig",
                        ctx -> asking(ctx) != null
                                && asking(ctx).onto() == ctx.mc().level.getEntity(ctx.<Integer>get(PIG))
                                && mountDialogSays(ctx, "uitest_simulation_hat", MountPreset.ADDITIVE))
                .step("put it on", ctx -> press(ctx, "#es_simulation_mount_confirm"))
                .timeoutMs(10_000)
                .waitUntil("the pig wears it, listed now and selected", ctx -> {
                    Entity pig = ctx.mc().level.getEntity(ctx.<Integer>get(PIG));
                    return pig != null
                            && IESEntity.of(pig).esMounts().stream()
                                    .anyMatch(m -> m.prefab().equals(ctx.get(HAT)))
                            && EsUiTest.editor(ctx).runtime.selectedEntity() == pig;
                })
                .step("the pig away", ctx -> ClientSimulation.requestRemove(ctx.<Integer>get(PIG)))
                .timeoutMs(5_000)
                .waitUntil("gone", ctx -> ctx.mc().level.getEntity(ctx.<Integer>get(PIG)) == null);

        // ---- played inside the Game view: clicked into, the game has the mouse and the keyboard; Esc gives them back
        s.step("the window has the focus, as under a player's hand", ctx -> {
                    ctx.put(WINDOW_ACTIVE, ctx.mc().isWindowActive());
                    ctx.mc().setWindowActive(true);
                })
                .step("listen to what the game hears", ctx -> {
                    int[] heard = new int[3];
                    ctx.put(HEARD, heard);
                    Consumer<InputEvent.Key> keys = event -> {
                        if (event.getKey() == GLFW.GLFW_KEY_W && event.getAction() == GLFW.GLFW_PRESS) {
                            heard[0]++;
                        }
                    };
                    Consumer<InputEvent.InteractionKeyMappingTriggered> attacks = event -> {
                        if (event.isAttack()) {
                            heard[1]++;
                        }
                    };
                    Consumer<InputEvent.MouseScrollingEvent> wheel = event -> heard[2]++;
                    NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, InputEvent.Key.class, keys);
                    NeoForge.EVENT_BUS.addListener(
                            EventPriority.NORMAL, false, InputEvent.InteractionKeyMappingTriggered.class, attacks);
                    NeoForge.EVENT_BUS.addListener(
                            EventPriority.NORMAL, false, InputEvent.MouseScrollingEvent.class, wheel);
                    ctx.put(LISTENERS, List.of(keys, attacks, wheel));
                })
                .step("click into the picture", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil(
                        "the game has the input: the mouse grabbed, ES's input on",
                        ctx -> GameViewInput.captured()
                                && ctx.mc().mouseHandler.isMouseGrabbed()
                                && ClientKeyEdges.gameHasInput())
                .check(
                        "the editor still up, on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .check("the click that took the input attacked nothing", ctx -> ctx.<int[]>get(HEARD)[1] == 0)
                .step("hold W", ctx -> {
                    ctx.put(STOOD, ctx.mc().player.position());
                    ctx.input().keyDown(GLFW.GLFW_KEY_W, 0);
                })
                .check(
                        "forward reads as down, though the editor's screen is up",
                        ctx -> ctx.mc().options.keyUp.isDown())
                .check(
                        "and the game heard it go down, as with no screen up — ES's edges too",
                        ctx -> ctx.<int[]>get(HEARD)[0] == 1)
                .timeoutMs(10_000)
                .waitUntil(
                        "the spectator flies forward",
                        ctx -> ctx.mc().player.position().distanceTo(ctx.get(STOOD)) > 1.5)
                .step("click", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil(
                        "it attacks, past the cooldown a screen puts on every tick",
                        ctx -> ctx.<int[]>get(HEARD)[1] > 0)
                .step("turn the wheel over the picture", ctx -> {
                    ctx.put(FLYING_SPEED, ctx.mc().player.getAbilities().getFlyingSpeed());
                    var bounds = ElementBounds.of(ctx.query()
                            .select("#" + GameView.ID + "_frame")
                            .list()
                            .getFirst()
                            .element());
                    ctx.input().scroll(bounds.centerX(), bounds.centerY(), 1);
                })
                .check(
                        "the game heard the wheel, as with no screen up, so a context can keep the hotbar still here",
                        ctx -> ctx.<int[]>get(HEARD)[2] == 1)
                .check("and the spectator's wheel did its job: faster", ctx -> {
                    float was = ctx.get(FLYING_SPEED);
                    float now = ctx.mc().player.getAbilities().getFlyingSpeed();
                    ctx.log("flying speed " + was + " -> " + now);
                    return now > was;
                })
                .step(
                        "back to the speed it had",
                        ctx -> ctx.mc().player.getAbilities().setFlyingSpeed(ctx.get(FLYING_SPEED)))
                // Not tested: that the mouse turns the view here; no uitest input reaches the grabbed mouse.
                .screenshot("playing in the Game view")
                .step("press Esc, W still held", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_ESCAPE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ESCAPE, 0);
                })
                .waitUntil(
                        "the input given back, the editor still up on the Game view",
                        ctx -> !GameViewInput.captured()
                                && !ctx.mc().mouseHandler.isMouseGrabbed()
                                && !ClientKeyEdges.gameHasInput()
                                && sameEditorBack(ctx, "Wearable Edited")
                                && onGameView(ctx))
                .step("click back into the picture", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has it again", ctx -> GameViewInput.captured())
                .check(
                        "W came up when the input was given back",
                        ctx -> !ctx.mc().options.keyUp.isDown())
                .step("let go of W, and leave the window", ctx -> {
                    ctx.input().keyUp(GLFW.GLFW_KEY_W, 0);
                    ctx.mc().setWindowActive(false);
                })
                .waitUntil("leaving the window gives the input back", ctx -> !GameViewInput.captured())
                .step("back in the window, and into the picture once more", ctx -> {
                    ctx.mc().setWindowActive(true);
                    press(ctx, "#" + GameView.ID + "_frame");
                })
                .waitUntil("the game has it once more", ctx -> GameViewInput.captured());
        // the simulation's keys stay the editor's while the game has the rest, as Unreal's F8 ejects mid-play
        s.step(
                "note the perspective played in",
                ctx -> ctx.put(PERSPECTIVE, ctx.mc().options.getCameraType()));
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_SELECT);
        s.waitUntil(
                        "Edit Mode's key while playing: the input given back, Edit Mode on, the camera off the player",
                        ctx -> !GameViewInput.captured()
                                && selecting(ctx)
                                && !ctx.mc().mouseHandler.isMouseGrabbed()
                                && ctx.mc().getCameraEntity() != ctx.mc().player)
                .step("Edit Mode off, and into the picture again", ctx -> {
                    press(ctx, "#es_game_select");
                    press(ctx, "#" + GameView.ID + "_frame");
                })
                .waitUntil(
                        "the game has it again, Edit Mode off, the camera the player's as they played",
                        ctx -> GameViewInput.captured()
                                && !selecting(ctx)
                                && ctx.mc().getCameraEntity() == ctx.mc().player
                                && ctx.mc().options.getCameraType() == ctx.get(PERSPECTIVE))
                // Unreal's Pause, Frame Skip and Resume (doc 63 §11.10), on its Pause key. ⚠️ The server's time, not
                // this
                // client's: the server sends its time each second even frozen, putting right a client a tick apart
                .key(GLFW.GLFW_KEY_PAUSE)
                .waitUntil(
                        "Pause while playing: the world frozen, the input given back, Resume and Frame Skip shown",
                        ctx -> ClientSimulation.paused()
                                && !GameViewInput.captured()
                                && displayed(ctx, "#es_game_resume")
                                && displayed(ctx, "#es_game_step")
                                && !displayed(ctx, "#es_game_pause"))
                .screenshot("paused")
                .waitUntil("the server's time, paused", ctx -> remember(ctx, STARTED_AT, serverTime(ctx)))
                .step("note the moment", ctx -> ctx.put(SINCE, System.nanoTime()))
                .waitUntil("a quarter of a second on: five ticks, running", ctx -> millisSince(ctx) > 250)
                .waitUntil("the server's time again", ctx -> remember(ctx, LATER, serverTime(ctx)))
                .check("it stands still", ctx -> ctx.<Long>get(LATER).equals(ctx.get(STARTED_AT)))
                .step("Frame Skip", ctx -> press(ctx, "#es_game_step"))
                .waitUntil("one tick on", ctx -> {
                    Long time = serverTime(ctx);
                    return time != null && time == ctx.<Long>get(STARTED_AT) + 1;
                })
                .step("note the moment again", ctx -> ctx.put(SINCE, System.nanoTime()))
                .waitUntil("a quarter of a second on again", ctx -> millisSince(ctx) > 250)
                .waitUntil("the server's time once more", ctx -> remember(ctx, LATER, serverTime(ctx)))
                .check(
                        "and no more, still paused",
                        ctx -> ctx.<Long>get(LATER) == ctx.<Long>get(STARTED_AT) + 1 && ClientSimulation.paused())
                // Resume with the game hidden behind the Scene: it goes on, and takes no input it cannot be seen with
                .step(
                        "the Scene in front, as its tab does",
                        ctx -> ESEditor.bringForward(EsUiTest.prefab(ctx).sceneView))
                .waitUntil("on the Scene", SimulationScenario::onSceneView)
                .key(GLFW.GLFW_KEY_PAUSE)
                .waitUntil("Resume: the world goes on", ctx -> !ClientSimulation.paused())
                .step("note the moment", ctx -> ctx.put(SINCE, System.nanoTime()))
                .waitUntil("a few ticks on", ctx -> millisSince(ctx) > 200)
                .check("and the hidden game took no input", ctx -> !GameViewInput.captured())
                .step("the Game view in front again", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .waitUntil("on the Game view", SimulationScenario::onGameView)
                .step("into the picture", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("playing", ctx -> GameViewInput.captured())
                .key(GLFW.GLFW_KEY_PAUSE)
                .waitUntil(
                        "paused again, the input given back",
                        ctx -> ClientSimulation.paused() && !GameViewInput.captured())
                .key(GLFW.GLFW_KEY_PAUSE)
                .waitUntil(
                        "Resume in front of it: the world goes on, and the play the pause stopped is taken up again",
                        ctx -> !ClientSimulation.paused()
                                && GameViewInput.captured()
                                && displayed(ctx, "#es_game_pause"))
                .step("stop listening", ctx -> unlisten(ctx))
                // the way a real keyboard and mouse reach a screen: the game's screen events, which the synthetic input
                // above goes around
                .step(
                        "press W as the game's keyboard hands it to a screen",
                        ctx -> ctx.put(
                                TAKEN,
                                ClientHooks.onScreenKeyPressedPre(
                                        ctx.mc().screen, GLFW.GLFW_KEY_W, Keys.scanCodeOf(GLFW.GLFW_KEY_W), 0)))
                .check(
                        "taken before the editor sees it, and down in the game",
                        ctx -> Boolean.TRUE.equals(ctx.get(TAKEN))
                                && ctx.mc().options.keyUp.isDown())
                .step(
                        "and let it go",
                        ctx -> ctx.put(
                                TAKEN,
                                ClientHooks.onScreenKeyReleasedPre(
                                        ctx.mc().screen, GLFW.GLFW_KEY_W, Keys.scanCodeOf(GLFW.GLFW_KEY_W), 0)))
                .check(
                        "taken, and up",
                        ctx -> Boolean.TRUE.equals(ctx.get(TAKEN))
                                && !ctx.mc().options.keyUp.isDown())
                .step(
                        "press the right button the same way, wherever the hidden cursor is",
                        ctx -> ctx.put(
                                TAKEN,
                                ClientHooks.onScreenMouseClickedPre(
                                        ctx.mc().screen, -5000, -5000, GLFW.GLFW_MOUSE_BUTTON_RIGHT)))
                .check(
                        "taken, and use is down",
                        ctx -> Boolean.TRUE.equals(ctx.get(TAKEN))
                                && ctx.mc().options.keyUse.isDown())
                .step(
                        "and let it go",
                        ctx -> ClientHooks.onScreenMouseReleasedPre(
                                ctx.mc().screen, -5000, -5000, GLFW.GLFW_MOUSE_BUTTON_RIGHT))
                // a screen of the game's own over the editor while it is played in: the chat
                .step("open the chat", ctx -> ctx.mc().setScreen(new ChatScreen("")))
                .waitUntil(
                        "the input given back, the editor put away, the chat up",
                        ctx -> !GameViewInput.captured()
                                && ESEditor.current() == null
                                && ctx.mc().screen instanceof ChatScreen)
                .step("close it", ctx -> ctx.mc().setScreen(null))
                .waitUntil(
                        "the same editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                // any LDLib2 screen but the editor's own: a block's, say
                .step("open another LDLib2 screen over it", ctx -> ctx.mc()
                        .setScreen(new ModularUIScreen(new ModularUI(UI.of(new UIElement())), Component.empty())))
                .waitUntil(
                        "the editor put away, not closed under it",
                        ctx -> ESEditor.current() == null
                                && ctx.mc().screen instanceof ModularUIScreen other
                                && other.modularUI.ui.rootElement
                                        != ctx.<ESEditor>get(EDITOR).getWindow())
                .step("close that", ctx -> ctx.mc().setScreen(null))
                .waitUntil(
                        "the same editor back again", ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                // a portal the client player stands in closes whatever screen is up: none starts in a sandbox
                .step("stand in a portal, as the client sees it", ctx -> ctx.mc()
                        .player
                        .setAsInsidePortal(
                                (Portal) Blocks.NETHER_PORTAL, ctx.mc().player.blockPosition()))
                .check("no portal process on the client", ctx -> ctx.mc().player.portalProcess == null)
                .step("into the picture once more", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input", ctx -> GameViewInput.captured());
        // paused by anyone, the input is the editor's, as Unreal's pause gives it back; let go by anyone else, the
        // world
        // goes on without taking it — only this client's Resume takes up a play again
        s.server(
                "freeze the world, as a breakpoint does",
                sc -> sc.server().tickRateManager().setFrozen(true));
        s.waitUntil(
                        "a freeze from elsewhere gives the input back too",
                        ctx -> ClientSimulation.paused() && !GameViewInput.captured())
                .server(
                        "let it go from elsewhere, as another's Resume or /tick unfreeze does",
                        sc -> sc.server().tickRateManager().setFrozen(false))
                .waitUntil("the world goes on", ctx -> !ClientSimulation.paused())
                .step("note the moment", ctx -> ctx.put(SINCE, System.nanoTime()))
                .waitUntil("a few ticks on", ctx -> millisSince(ctx) > 200)
                .check("and takes nobody's input: the Resume was not this client's", ctx -> !GameViewInput.captured());
        runtimeTools(s);
        s.step("into the picture again", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input again", ctx -> GameViewInput.captured())
                .step(
                        "the placed body selected in the Runtime pane",
                        ctx -> EsUiTest.editor(ctx).runtime.select(placed(ctx)))
                .waitUntil("it in the Inspector", ctx -> bodyShown(ctx) != null);
        // stopped by the server while the editor shows the game, and has the input: the trip's terrain screen must not
        // close it, and the input comes back
        EsUiTest.esCommand(s, "sim stop");
        backHome(s, "stopped by the command");
        s.waitUntil(
                        "the same editor there, still on the Game view, the input given back",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx) && !GameViewInput.captured())
                .check(
                        "seen as they had it again",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .check(
                        "in the game mode they had, the runtime tools' creative undone",
                        ctx -> ctx.mc().gameMode.getPlayerMode() == ctx.get(HOME_MODE))
                .check(
                        "the Hierarchy and the Inspector back in front",
                        ctx -> inFront(EsUiTest.prefab(ctx).hierarchyView)
                                && inFront(EsUiTest.editor(ctx).inspectorView))
                // ⚠️ a stop the server makes takes the bodies away a tick before it says so: the Inspector let go of
                // them
                // first is owed back all the same
                .check(
                        "the document's root back in the Inspector",
                        ctx -> EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                                        instanceof ESObjectInspector shown
                                && shown.object() == EsUiTest.editor(ctx).prefabRoot())
                .waitUntil(
                        "the live tab closed with its body",
                        ctx -> !EsUiTest.editor(ctx).runtime.hasTabs())
                // the runtime tools' changes to what the whole server shares, put back with the stop
                .check("what the server shares as it was before the runtime tools", ctx -> ctx.<List<Object>>get(SHARED)
                        .equals(shared(ctx.mc().getSingleplayerServer())))
                .check(
                        "the Runtime Settings view let go of the simulation",
                        ctx -> EsUiTest.editor(ctx).runtimeSettingsView.shown() == null)
                .step("the Game view in front", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .waitUntil(
                        "what Play starts back on its bar, the quick tools gone, Edit Mode not to be had",
                        ctx -> visible(ctx, "#es_simulation_mode")
                                && visible(ctx, "#es_simulation_stage")
                                && !visible(ctx, "#es_quick_game_mode")
                                && !element(ctx, "#es_game_select").isActive())
                .step("the Scene in front again", ctx -> ESEditor.bringForward(EsUiTest.prefab(ctx).sceneView))
                .step("the window's focus as it was", ctx -> ctx.mc().setWindowActive(ctx.get(WINDOW_ACTIVE)))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000)
                .waitUntil("no sandbox is left", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });

        // ---- 3. a copy of this world: entered where the player stands, with what is around them
        s.server("mark a spot beside the player in the world", sc -> {
            BlockPos marker = sc.player().blockPosition().east(2);
            sc.player().serverLevel().setBlockAndUpdate(marker, Blocks.GOLD_BLOCK.defaultBlockState());
            sc.state().put(MARKER, marker);
        });
        s.step("choose This World", ctx -> stage(ctx).setValue(SimulationStage.WORLD, true))
                .check("remembered for every prefab", ctx -> "world"
                        .equals(EditorPrefs.compound(STAGE_PREF).getString("last")))
                .step(
                        "bring the Game view forward, as its tab does",
                        ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .step("move the pointer off the bar, and its tooltip with it", ctx -> ctx.input()
                        .moveTo(40, 300))
                .waitUntil(
                        "its bar shows what Play starts, and nothing to pause",
                        ctx -> mode(ctx).isDisplayed()
                                && stage(ctx).getValue() == SimulationStage.WORLD
                                && mode(ctx).getValue() == SimulationMode.PLACE_LIVING
                                && !displayed(ctx, "#es_game_pause")
                                && !displayed(ctx, "#es_game_resume")
                                && !displayed(ctx, "#es_game_step"))
                .screenshot("what Play starts, on the Game view's bar")
                .step("press Play on it", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil("in a copy of the world", ctx -> inSandbox(ctx))
                .waitUntil("where they stood", ctx -> ctx.mc().player.position().distanceTo(ctx.get(HOME)) < 0.5)
                .waitUntil(
                        "the world's gold beside them",
                        ctx -> ctx.mc().level.getBlockState(ctx.get(MARKER)).is(Blocks.GOLD_BLOCK))
                .waitUntil(
                        "and the placed body in front of them",
                        ctx -> placed(ctx) != null && placed(ctx).distanceTo(ctx.mc().player) > 4)
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .screenshot("a copy of the world")
                .step("into the picture, the window's focus taken", ctx -> {
                    ctx.mc().setWindowActive(true);
                    press(ctx, "#" + GameView.ID + "_frame");
                })
                .waitUntil("the game has the input", ctx -> GameViewInput.captured())
                // the simulation's keys while playing in the view: the editor's, not the game's
                .key(GLFW.GLFW_KEY_ENTER, GLFW.GLFW_MOD_ALT)
                .waitUntil(
                        "Alt+Enter while playing: the input given back, the editor put away for Fullscreen",
                        ctx -> !GameViewInput.captured() && ESEditor.current() == null)
                .step(SCREENLESS_RELEASE, ctx -> keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE))
                .step("Alt+Enter in the game", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_ALT, 0);
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_PRESS);
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                })
                .waitUntil(
                        "the same editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step("into the picture again", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input again", ctx -> GameViewInput.captured())
                .key(GLFW.GLFW_KEY_P, GLFW.GLFW_MOD_ALT);
        backHome(s, "stopped with the play key while playing in the view");
        s.waitUntil(
                        "the same editor is back once more, still on the Game view, the input given back",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx) && !GameViewInput.captured())
                .step("the window's focus as it was again", ctx -> ctx.mc().setWindowActive(ctx.get(WINDOW_ACTIVE)))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000)
                .waitUntil("no sandbox is left on the server", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });

        sceneStage(s);
        pausedStopIntoAFrozenLevel(s);
        sceneGone(s);

        // ---- worn, and what is worn moves them (doc 63 §11.21): this client predicts the player's body, the server
        // runs
        // it after — moved and turned from the editor, the two agree after it, nothing taken back
        s.step(
                "play the prefab that moves who wears it",
                ctx -> ClientSimulation.requestStart(
                        EsUiTest.editor(ctx), ctx.get(DRIVEN), SimulationMode.PLAY, SimulationStage.FLAT));
        s.timeoutMs(30_000)
                .waitUntil(
                        "in a sandbox wearing it, this client's mover driving them",
                        ctx -> inSandbox(ctx)
                                && wears(ctx, ctx.get(DRIVEN))
                                && ClientSimulation.drivesItself(ctx.mc().player))
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx));
        movingThePlayer(s, "driven by their mover");
        s.step("stop, from the Game view, still in Edit Mode", ctx -> press(ctx, "#es_game_play"));
        backHome(s, "stopped from the Game view");
        s.waitUntil(
                        "the same editor back, still on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .check(
                        "Edit Mode's camera gone with the stop: the player looked through, seen as before",
                        ctx -> !FreeCamera.active()
                                && ctx.mc().getCameraEntity() == ctx.mc().player
                                && ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000)
                .waitUntil("no sandbox is left after it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });

        // ---- 4. an editor taken down with a live tab open lets go of it: a state tree's holds the server's recording
        // for it, breakpoints and all. Last: the editor is gone after it
        s.step("press Play once more, on the Game view the stop left in front", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil("in a sandbox again, the body in it", ctx -> inSandbox(ctx) && controls(ctx) != null)
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step(
                        "open the body's controls in a live tab",
                        ctx -> EsUiTest.editor(ctx).runtime.openForTests(controls(ctx)))
                .check("open", ctx -> ctx.<ESEditor>get(EDITOR).runtime.hasTabs())
                // docked back beside the Inspector, not into the Scene's pane (Editor#redockView's default)
                .step("right-click its tab", ctx -> {
                    var header = ElementBounds.of(
                            EsUiTest.editor(ctx).runtime.tabHeaderForTests(ComponentAddress.of(controls(ctx))));
                    ctx.input().moveTo(header.centerX(), header.centerY());
                    ctx.input().mouseDown(header.centerX(), header.centerY(), Keys.MOUSE_RIGHT);
                    ctx.input().mouseUp(header.centerX(), header.centerY(), Keys.MOUSE_RIGHT);
                });
        EsUiTest.clickMenuLeaf(s, "float it from the menu", "Float in New Window");
        s.timeoutMs(5_000)
                .waitUntil(
                        "in a window of its own, in front there and updated",
                        ctx -> floatingWindowOfControls(ctx) != null
                                && EsUiTest.editor(ctx).runtime.isShowingForTests(ComponentAddress.of(controls(ctx))))
                .step(
                        "dock it back, as its window's Dock Back does",
                        ctx -> EsUiTest.editor(ctx).getFloatingViews().dockBack(controlsTab(ctx)))
                .waitUntil("beside the Inspector, in front and updated, its window gone", ctx -> {
                    var editor = EsUiTest.editor(ctx);
                    return controlsTab(ctx).getViewContainer() == editor.inspectorView.getViewContainer()
                            && editor.runtime.isShowingForTests(ComponentAddress.of(controls(ctx)))
                            && floatingWindowOfControls(ctx) == null;
                })
                // and an editor taken down with it floating lets go of it all the same, its window with it
                .step(
                        "float it again",
                        ctx -> EsUiTest.editor(ctx).getFloatingViews().floatView(controlsTab(ctx)))
                .timeoutMs(5_000)
                .waitUntil("floated", ctx -> floatingWindowOfControls(ctx) != null)
                .step("the game takes the editor's screen down, not putting it away", ctx -> ctx.mc()
                        .setScreen(null))
                .waitUntil(
                        "the editor gone, and its live tab let go of, no window of it left",
                        ctx -> ESEditor.current() == null
                                && !ctx.<ESEditor>get(EDITOR).runtime.hasTabs()
                                && ctx.<ESEditor>get(EDITOR)
                                        .getFloatingViews()
                                        .allViews()
                                        .isEmpty())
                // stopped while a breakpoint holds the world: it goes on at once, as a new simulation starts running
                .server(
                        "a breakpoint freezes the world",
                        sc -> sc.server().tickRateManager().setFrozen(true))
                // with no editor to go back to, the pause menu offers only the way out
                .step("open the pause menu", ctx -> ctx.mc().setScreen(new PauseScreen(true)))
                .waitUntil(
                        "it offers Stop Simulation, and no Back to Editor",
                        ctx -> pauseButton(ctx, STOP) != null && pauseButton(ctx, BACK) == null)
                .step("stop", ctx -> pauseButton(ctx, STOP).onPress());
        backHome(s, "stopped from the pause menu, the editor gone");
        s.check(
                        "seen as they had it, the editor gone or not",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .step("ask the server whether the world goes on", ctx -> ctx.state()
                        .remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil("it does: frozen during the simulation, not before it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> !server.tickRateManager().isFrozen());
                })
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000)
                .waitUntil("no sandbox is left", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });

        // ---- 5. a world an operator froze before the simulation stays frozen after it, where a pause is let go; and
        // what arrives in a frozen world is built and drawn, standing still with it. By the commands: the editor is
        // gone
        s.server(
                "freeze the world first, as an operator's /tick freeze does",
                sc -> sc.server().tickRateManager().setFrozen(true));
        s.server("start a simulation by the command", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es sim start " + sc.<ResourceLocation>get(PREFAB) + " place_living flat"));
        s.timeoutMs(30_000)
                .waitUntil("in a sandbox, the world frozen", ctx -> inSandbox(ctx) && ClientSimulation.paused())
                .waitUntil(
                        "the body placed in it built all the same, though it never ticks: as Unreal's client begins "
                                + "what arrives while paused",
                        ctx -> controls(ctx) != null)
                .check(
                        "advanced by nothing a frame, frozen with the world; the player, whom a freeze does not stop, is",
                        ctx -> ESFrameDriver.deltaFor(placed(ctx)) == 0f
                                && ESFrameDriver.deltaFor(ctx.mc().player) > 0f)
                .step("note the world's clock", ctx -> {
                    ctx.put(CLOCK, FrameTime.worldSeconds());
                    ctx.put(SINCE, System.nanoTime());
                })
                .waitUntil("a quarter of a second on", ctx -> millisSince(ctx) > 250)
                .check("it stands still", ctx -> FrameTime.worldSeconds() == ctx.<Double>get(CLOCK));
        // a prefab saved while frozen: the sandbox reloaded, every tree dropped, and nothing ticks to build them again
        s.step("note the body's controls", ctx -> ctx.put(BUILT, controls(ctx)));
        s.server("reload the sandbox, as a save does", sc -> Simulations.reload(sc.player()));
        s.timeoutMs(10_000)
                .waitUntil(
                        "its trees built again all the same, the world frozen still",
                        ctx -> controls(ctx) != null && controls(ctx) != ctx.get(BUILT) && ClientSimulation.paused());
        // ⚠️ a frozen world purges no tickets, and a chunk asked for on the server thread leaves one: a sandbox closed
        // then must drain itself as stopServer drains a level, not wait out its timeout (10 s)
        s.server("ask the sandbox for a chunk", sc -> Sandboxes.all(sc.server())
                .forEach(sandbox -> sandbox.getChunk(20, 20)));
        EsUiTest.esCommand(s, "sim stop");
        backHome(s, "stopped by the command, frozen");
        s.step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000)
                .waitUntil(
                        "frozen, the sandbox is still gone well within its timeout, and the world "
                                + "frozen still, as it was before",
                        ctx -> {
                            var server = ctx.mc().getSingleplayerServer();
                            return serverSays(
                                    ctx,
                                    () -> Sandboxes.all(server).isEmpty()
                                            && server.tickRateManager().isFrozen());
                        })
                .server("let it go on", sc -> sc.server().tickRateManager().setFrozen(false));
    }

    /** The editor put away for the trip back as it was, the document in it — not a new one built in its place. */
    private static boolean sameEditorBack(TestContext ctx, String rootName) {
        ESEditor editor = ESEditor.current();
        return editor != null
                && editor == ctx.get(EDITOR)
                && editor.prefabRoot() != null
                && rootName.equals(editor.prefabRoot().name());
    }

    private static void forgetMode(ResourceLocation id) {
        CompoundTag byPrefab = EditorPrefs.compound(MODE_PREF);
        if (byPrefab.contains(id.toString())) {
            byPrefab.remove(id.toString());
            EditorPrefs.setCompound(MODE_PREF, byPrefab);
        }
    }

    /** Asks {@code question} on the server thread, again each poll, until it answers yes. */
    private static boolean serverSays(TestContext ctx, Supplier<Boolean> question) {
        CompletableFuture<Boolean> answer = ctx.get(ANSWER);
        if (answer != null && !answer.isDone()) {
            return false;
        }
        if (answer != null && Boolean.TRUE.equals(answer.getNow(false))) {
            return true;
        }
        ctx.put(ANSWER, ctx.mc().getSingleplayerServer().submit(question));
        return false;
    }

    /**
     * A scene as the stage (doc 65 §10.22, §10.25): picked by dropping its file on the bar's field, shown frozen in its
     * preview, played from its spawn anchor or from Edit Mode's camera, and stopped back into the preview.
     */
    private static void sceneStage(ScenarioBuilder s) {
        s.server("write a scene to simulate on: a pig in it, and an anchor to start at", sc -> {
            ServerLevel level = sc.server().overworld();
            int y = SceneBackground.FLAT_SURFACE_Y + 1;
            SceneAnchor anchor = ESEntities.SCENE_ANCHOR.get().create(level);
            anchor.moveTo(STAGE_START.x, y, STAGE_START.z, 90f, 0f);
            anchor.setCustomName(Component.literal("start"));
            Pig pig = EntityType.PIG.create(level);
            pig.moveTo(-3.5, y, 3.5, 0f, 0f);
            pig.setCustomName(Component.literal(STAGE_PIG));
            ListTag objects = new ListTag();
            objects.add(SceneObjects.save(anchor));
            objects.add(SceneObjects.save(pig));
            if (!SceneFile.write(
                    SceneLoader.fileFor(STAGE_SCENE),
                    SceneFile.compose(
                            SceneSettings.DEFAULT.withSpawn(Optional.of(anchor.getUUID())),
                            SceneTerrain.EMPTY.write(level.registryAccess()),
                            objects))) {
                throw new IllegalStateException("could not write the scene " + STAGE_SCENE);
            }
        });
        s.step("none picked, as at first, started from the spawn anchor", ctx -> {
                    EsUiTest.editor(ctx).simulation.pickScene(null);
                    EsUiTest.editor(ctx).simulation.pickSceneStart(EditorSimulation.SceneStart.SPAWN);
                })
                .step("choose Scene", ctx -> stage(ctx).setValue(SimulationStage.SCENE_FILE, true))
                .step("the Game view in front", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .waitUntil(
                        "the scene's field beside the stage, asking for one",
                        ctx -> displayed(ctx, "#es_simulation_scene")
                                && sceneField(ctx).getValue() == null)
                .check(
                        "the three on the bar's left, none slid out of it",
                        ctx -> onTheLeft(ctx, "#es_simulation_mode")
                                && onTheLeft(ctx, "#es_simulation_stage")
                                && onTheLeft(ctx, "#es_simulation_scene"))
                .screenshot("the Scene stage, no scene picked")
                .step("press Play", ctx -> press(ctx, "#es_game_play"))
                .waitUntil(
                        "told to pick one first",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .check("and nobody went anywhere", ctx -> !inSandbox(ctx))
                .step("close it", ctx -> ctx.query().type(Dialog.class).list().forEach(found -> ((Dialog)
                                found.element())
                        .close()))
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0)
                .step(
                        "arm a drag of the scene's file, as the asset browser carries it",
                        ctx -> EsUiTest.armFileDrag(ctx, SceneLoader.fileFor(STAGE_SCENE), "scene"));
        s.drag(EsUiTest.DRAG_SOURCE, "#es_simulation_scene");
        // doc 65 §10.25: picking a scene takes the player into its preview, the editor put away for the trip
        s.timeoutMs(30_000)
                .waitUntil(
                        "the Game view shows the scene: in its preview, at its spawn anchor",
                        ctx -> inPreview(ctx) && ctx.mc().player.position().distanceTo(STAGE_START) < 0.5)
                .waitUntil("its pig in the preview", ctx -> stagePigThere(ctx))
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .check(
                        "dropped on the field, it is the scene",
                        ctx -> STAGE_SCENE.equals(sceneField(ctx).getValue())
                                && STAGE_SCENE.equals(
                                        EsUiTest.editor(ctx).simulation.scene().orElse(null)))
                .check("remembered for every prefab", ctx -> STAGE_SCENE
                        .toString()
                        .equals(EditorPrefs.compound(SCENE_PREF).getString("last")))
                .check(
                        "its whole id shown at the bar's own width",
                        ctx -> ElementBounds.of(element(ctx, "#es_simulation_scene"))
                                        .width()
                                >= ctx.mc().font.width(STAGE_SCENE.toString()))
                .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE)
                        .removeSelf())
                .check("the status says what is previewed", ctx -> statusSays(ctx, STAGE_SCENE.toString()))
                .check(
                        "where it starts beside it, the four on the bar's left",
                        ctx -> displayed(ctx, "#es_simulation_scene_start")
                                && onTheLeft(ctx, "#es_simulation_mode")
                                && onTheLeft(ctx, "#es_simulation_stage")
                                && onTheLeft(ctx, "#es_simulation_scene")
                                && onTheLeft(ctx, "#es_simulation_scene_start"))
                .step("move the pointer off the bar, and its tooltip with it", ctx -> ctx.input()
                        .moveTo(40, 300))
                .screenshot("the Scene stage, the scene in its preview")
                .step("make the GUI bigger, the Game view narrow", ctx -> {
                    ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
                    ctx.mc().options.guiScale().set(6);
                    ctx.mc().resizeDisplay();
                })
                .waitUntil(
                        "laid out narrow",
                        ctx -> ElementBounds.of(EsUiTest.editor(ctx).gameView).width() < 400)
                .check(
                        "the four still on the bar's left, readable",
                        ctx -> onTheLeft(ctx, "#es_simulation_mode")
                                && onTheLeft(ctx, "#es_simulation_stage")
                                && onTheLeft(ctx, "#es_simulation_scene")
                                && onTheLeft(ctx, "#es_simulation_scene_start"))
                .screenshot("the Scene stage, narrow")
                .step("the GUI scale back", ctx -> {
                    ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
                    ctx.mc().resizeDisplay();
                })
                .waitUntil(
                        "laid out wide again",
                        ctx -> ElementBounds.of(EsUiTest.editor(ctx).gameView).width() > 600)
                .step("press Play", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil("in a sandbox", ctx -> inSandbox(ctx))
                .waitUntil(
                        "at the scene's spawn anchor",
                        ctx -> ctx.mc().player.position().distanceTo(STAGE_START) < 0.5)
                .waitUntil("its pig there", ctx -> stagePigThere(ctx))
                .waitUntil(
                        "and the placed body in front of them",
                        ctx -> placed(ctx) != null && placed(ctx).distanceTo(ctx.mc().player) > 4)
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .check("the status names the scene", ctx -> statusSays(ctx, STAGE_SCENE.toString()))
                .screenshot("simulating on a scene")
                .step("stop, from the Game view", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil(
                        "stopped: back in the scene's preview, not home",
                        ctx -> !SimulationState.active() && !inSandbox(ctx) && inPreview(ctx))
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step("From Camera", ctx -> startSelector(ctx).setValue(EditorSimulation.SceneStart.CAMERA, true))
                // its button, not toggleEditMode: the button was once greyed out in a preview and did nothing
                .waitUntil(
                        "Edit Mode off, its button there to press in the preview",
                        ctx -> !selecting(ctx)
                                && element(ctx, "#es_game_select").isActive())
                .step("Edit Mode on, from its button", ctx -> press(ctx, "#es_game_select"))
                .waitUntil("on, its camera on", ctx -> selecting(ctx) && FreeCamera.active())
                .step("the camera turned off the way it looked, noted", ctx -> {
                    FreeCamera.turn(60, -10);
                    ctx.put(CAMERA_FROM, FreeCamera.position());
                    ctx.put(CAMERA_YAW, FreeCamera.yaw());
                })
                .step("press Play", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil("in a sandbox again", ctx -> inSandbox(ctx))
                .waitUntil("its eyes where the camera was, looking its way", ctx -> {
                    var player = ctx.mc().player;
                    Vec3 camera = ctx.get(CAMERA_FROM);
                    return player.getEyePosition().distanceTo(camera) < 0.05
                            && Math.abs(Mth.wrapDegrees(player.getYRot() - ctx.<Float>get(CAMERA_YAW))) < 0.5f;
                })
                .timeoutMs(30_000)
                .waitUntil("the editor back", ctx -> sameEditorBack(ctx, "Wearable Edited"))
                .step("stop, from the Game view", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil(
                        "back in the preview again",
                        ctx -> !SimulationState.active() && !inSandbox(ctx) && inPreview(ctx))
                .timeoutMs(30_000)
                .waitUntil("the editor back again", ctx -> sameEditorBack(ctx, "Wearable Edited"))
                .step("Edit Mode off", ctx -> {
                    if (EsUiTest.editor(ctx).gameView.isEditing()) {
                        EsUiTest.editor(ctx).gameView.toggleEditMode();
                    }
                })
                .step("From Spawn again, as it was", ctx -> startSelector(ctx)
                        .setValue(EditorSimulation.SceneStart.SPAWN, true))
                .step("This World again, as it was", ctx -> stage(ctx).setValue(SimulationStage.WORLD, true));
        backHome(s, "the preview left for another stage");
        s.check("not in the preview", ctx -> !inPreview(ctx))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000)
                .waitUntil("no sandbox is left after the scene", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                })
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back, home",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && ESEditor.current() != null);
    }

    /**
     * Paused, then stopped back into the scene's frozen preview: the stop's Resume goes to every player, broadcast after
     * this one is already back in the preview, yet this client's level still stands still, its entities and the frame
     * driver with it (doc 65 §10.3).
     */
    private static void pausedStopIntoAFrozenLevel(ScenarioBuilder s) {
        // in front first: with the scene still picked, choosing Scene puts the editor away for the trip at once
        s.step("the Game view in front", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .step("choose Scene again, the scene still picked", ctx -> stage(ctx)
                        .setValue(SimulationStage.SCENE_FILE, true));
        s.timeoutMs(30_000)
                .waitUntil("in its preview again", ctx -> inPreview(ctx))
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .waitUntil("the preview standing still", SimulationScenario::standsStill)
                .step("press Play", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil("in a sandbox", ctx -> inSandbox(ctx))
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back on the Game view, Pause on its bar",
                        ctx -> sameEditorBack(ctx, "Wearable Edited")
                                && onGameView(ctx)
                                && displayed(ctx, "#es_game_pause"))
                .step("Pause", ctx -> press(ctx, "#es_game_pause"))
                .waitUntil("paused", ctx -> ClientSimulation.paused())
                .step("stop, paused, from the Game view", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000)
                .waitUntil(
                        "stopped: back in the preview",
                        ctx -> !SimulationState.active() && !inSandbox(ctx) && inPreview(ctx))
                .step("ask the server whether it goes on", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(10_000)
                .waitUntil("the pause let go with the last simulation", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> !server.tickRateManager().isFrozen());
                })
                .timeoutMs(5_000)
                .waitUntil("the preview standing still here all the same", SimulationScenario::standsStill);
        holdsFor(s, "and standing still", SimulationScenario::standsStill);
        s.timeoutMs(30_000)
                .waitUntil("the editor back", ctx -> sameEditorBack(ctx, "Wearable Edited"))
                .step("This World again, as it was", ctx -> stage(ctx).setValue(SimulationStage.WORLD, true));
        backHome(s, "the preview left after the paused stop");
        s.step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000)
                .waitUntil("no sandbox is left after the paused stop", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(
                            ctx,
                            () -> Sandboxes.all(server).isEmpty()
                                    && !server.tickRateManager().isFrozen());
                })
                .timeoutMs(30_000)
                .waitUntil(
                        "the editor back, home, after the paused stop",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && ESEditor.current() != null);
    }

    /**
     * A sandbox building its prefabs anew, as saving one does: every picture has the body, the ones drawn between the
     * word of it and the tick that builds it among them.
     */
    private static void builtAnewInEveryPicture(ScenarioBuilder s) {
        s.step("look at the body in every picture", ctx -> {
                    ctx.require("its trees are there", placedRoot(ctx) != null);
                    ctx.put(BUILT, placedRoot(ctx));
                    // waiting to be built, and without its trees
                    int[] pictures = new int[2];
                    ctx.put(FRAMES, pictures);
                    Consumer<RenderFrameEvent.Pre> look = event -> {
                        StudioLivingEntity body = placed(ctx);
                        if (body != null && ESEntityRuntime.waitsToBeBuilt(body)) {
                            pictures[0]++;
                        }
                        if (placedRoot(ctx) == null) {
                            pictures[1]++;
                        }
                    };
                    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderFrameEvent.Pre.class, look);
                    ctx.put(LISTENERS, List.of(look));
                    ClientSimulation.requestReload();
                })
                .timeoutMs(20_000)
                .waitUntil("built anew, and drawn while it waited for that", ctx -> {
                    ESObject root = placedRoot(ctx);
                    if (root == null || root == ctx.get(BUILT)) {
                        return false;
                    }
                    if (ctx.<int[]>get(FRAMES)[0] > 0) {
                        return true;
                    }
                    // the tick came before a picture was drawn: once more
                    ctx.put(BUILT, root);
                    ClientSimulation.requestReload();
                    return false;
                })
                .check("⭐ never drawn without its trees", ctx -> ctx.<int[]>get(FRAMES)[1] == 0)
                .step("look no more", SimulationScenario::unlisten);
    }

    @Nullable
    private static ESObject placedRoot(TestContext ctx) {
        StudioLivingEntity body = placed(ctx);
        var tree = ESEntityRuntime.bodyTree(body);
        return tree == null ? null : tree.root();
    }

    /**
     * The scene simulated on in an earlier session is not here (gone since, or this is another world): prefabs are on the
     * flat stage with nothing said, the scene still picked. Picked now, it is refused out loud, as one that does not
     * read always is.
     */
    private static void sceneGone(ScenarioBuilder s) {
        s.step("the scene's file gone, and prefabs on it as an earlier session left them", ctx -> {
                    File scene = SceneLoader.fileFor(STAGE_SCENE);
                    ctx.require("the scene is deleted", scene.delete());
                    asAnEarlierSessionLeftIt(ctx);
                })
                .timeoutMs(30_000)
                .waitUntil(
                        "⭐ on the flat stage, both picks kept",
                        ctx -> ESEditor.current() != null
                                && EsUiTest.editor(ctx).simulation.stage() == SimulationStage.FLAT
                                && isOnTheScenePicked(ctx))
                .step("how often the server was asked", ctx -> ctx.put(ASKED, SimulationState.previewGeneration()))
                .waitUntil(
                        "the editor there, its bar saying so",
                        ctx -> sameEditorBack(ctx, "Wearable Edited")
                                && stage(ctx).getValue() == SimulationStage.FLAT)
                .waitMs(500)
                .check(
                        "⭐ with nothing said, nobody sent anywhere",
                        ctx -> ctx.query().type(Dialog.class).count() == 0 && !inPreview(ctx) && !inSandbox(ctx))
                .check(
                        "⭐ and the server not asked again",
                        ctx -> SimulationState.previewGeneration() == ctx.<Integer>get(ASKED)
                                && EsUiTest.editor(ctx)
                                        .simulation
                                        .previewWanted()
                                        .isEmpty())
                .step("choose Scene", ctx -> stage(ctx).setValue(SimulationStage.SCENE_FILE, true));
        toldAndClosed(s, "⭐ picked now, the author is told");
        s.check(
                        "and it stays picked",
                        ctx -> EsUiTest.editor(ctx).simulation.stage() == SimulationStage.SCENE_FILE
                                && isOnTheScenePicked(ctx))
                .step("This World again, as it was", ctx -> stage(ctx).setValue(SimulationStage.WORLD, true))
                .waitMs(200)
                .step("a file of it that does not read, and prefabs on it as an earlier session left them", ctx -> {
                    try {
                        Files.writeString(SceneLoader.fileFor(STAGE_SCENE).toPath(), "no scene");
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    asAnEarlierSessionLeftIt(ctx);
                });
        toldAndClosed(s, "⭐ the author is told of that");
        s.step("This World again, and the file away", ctx -> {
            stage(ctx).setValue(SimulationStage.WORLD, true);
            ctx.require("deleted", SceneLoader.fileFor(STAGE_SCENE).delete());
        });
    }

    private static final String ASKED = "es.simulation_previews_asked";

    /** Prefabs on {@link #STAGE_SCENE}, not by a pick of this session. */
    private static void asAnEarlierSessionLeftIt(TestContext ctx) {
        CompoundTag last = new CompoundTag();
        last.putString("last", SimulationStage.SCENE_FILE.getSerializedName());
        EditorPrefs.setCompound(STAGE_PREF, last);
        ctx.require("the scene is remembered", isOnTheScenePicked(ctx));
    }

    private static boolean isOnTheScenePicked(TestContext ctx) {
        return STAGE_SCENE.equals(EsUiTest.editor(ctx).simulation.scene().orElse(null))
                && SimulationStage.SCENE_FILE
                        .getSerializedName()
                        .equals(EditorPrefs.compound(STAGE_PREF).getString("last"));
    }

    private static void toldAndClosed(ScenarioBuilder s, String what) {
        s.timeoutMs(30_000)
                .waitUntil(
                        what,
                        ctx -> sameEditorBack(ctx, "Wearable Edited")
                                && ctx.query().type(Dialog.class).count() > 0)
                .step("close it", ctx -> ctx.query().type(Dialog.class).list().forEach(found -> ((Dialog)
                                found.element())
                        .close()))
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0);
    }

    /** This client's level frozen as a frozen sandbox is: nothing in it ticked here, the frame driver stood still. */
    private static boolean standsStill(TestContext ctx) {
        var level = ctx.mc().level;
        return level != null
                && level.tickRateManager().isFrozen()
                && !level.tickRateManager().isSteppingForward()
                && !level.tickRateManager().runsNormally();
    }

    private static boolean inPreview(TestContext ctx) {
        var player = ctx.mc().player;
        if (player == null) {
            return false;
        }
        ResourceKey<Level> key = player.level().dimension();
        return key.location().getNamespace().equals(EntityStudio.MODID)
                && key.location().getPath().startsWith("preview/");
    }

    private static boolean stagePigThere(TestContext ctx) {
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof Pig
                    && entity.getCustomName() != null
                    && STAGE_PIG.equals(entity.getCustomName().getString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean statusSays(TestContext ctx, String text) {
        return ((Label) element(ctx, "#" + GameView.ID + "_status"))
                .getText()
                .getString()
                .contains(text);
    }

    @SuppressWarnings("unchecked")
    private static Selector<EditorSimulation.SceneStart> startSelector(TestContext ctx) {
        return (Selector<EditorSimulation.SceneStart>) element(ctx, "#es_simulation_scene_start");
    }

    @SuppressWarnings("unchecked")
    private static SearchComponent<ResourceLocation> sceneField(TestContext ctx) {
        return (SearchComponent<ResourceLocation>) element(ctx, "#es_simulation_scene");
    }

    private static void backHome(ScenarioBuilder s, String how) {
        s.timeoutMs(30_000).waitUntil(how + ": the player is home", ctx -> {
            var player = ctx.mc().player;
            Vec3 home = ctx.get(HOME);
            return player != null && !inSandbox(ctx) && player.position().distanceTo(home) < 0.5;
        });
    }

    private static boolean inSandbox(TestContext ctx) {
        var player = ctx.mc().player;
        if (player == null) {
            return false;
        }
        ResourceKey<Level> key = player.level().dimension();
        return key.location().getNamespace().equals(EntityStudio.MODID)
                && key.location().getPath().startsWith("sim/");
    }

    private static boolean wears(TestContext ctx, ResourceLocation prefab) {
        return IESEntity.of(ctx.mc().player)
                .esMounts()
                .equals(List.of(new ESMount(Simulations.MOUNT_ID, prefab, ESMountFlags.REPLACE)));
    }

    @Nullable
    private static StudioLivingEntity placed(TestContext ctx) {
        ResourceLocation prefab = ctx.get(PREFAB);
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity living
                    && IESEntity.of(living).esMounts().stream()
                            .anyMatch(mount -> mount.prefab().equals(prefab))) {
                return living;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Selector<SimulationMode> mode(TestContext ctx) {
        var found = ctx.query().select("#es_simulation_mode").list();
        return found.isEmpty()
                ? null
                : (Selector<SimulationMode>) found.getFirst().element();
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Selector<SimulationStage> stage(TestContext ctx) {
        var found = ctx.query().select("#es_simulation_stage").list();
        return found.isEmpty()
                ? null
                : (Selector<SimulationStage>) found.getFirst().element();
    }

    private static UIElement element(TestContext ctx, String selector) {
        var found = ctx.query().select(selector).list();
        ctx.require(selector + " is there", !found.isEmpty());
        return found.getFirst().element();
    }

    /**
     * A key handed on as the game's keyboard handler does (1.21.1 {@code KeyboardHandler.keyPress}): to a screen's
     * events, then the screen; with no screen, to the game's key mappings first and only then posted. Alt as the test
     * holds it. ⚠️ Not the handler itself: LDLib2 drops what reaches it while a scripted run drives the window
     * ({@code RawInputGate}).
     */
    private static void keyboard(TestContext ctx, int key, int action) {
        int scanCode = Keys.scanCodeOf(key);
        int modifiers = KeyState.isAltDown() ? GLFW.GLFW_MOD_ALT : 0;
        Screen screen = ctx.mc().screen;
        if (screen != null
                && (action == GLFW.GLFW_RELEASE
                        ? ClientHooks.onScreenKeyReleasedPre(screen, key, scanCode, modifiers)
                                || screen.keyReleased(key, scanCode, modifiers)
                        : ClientHooks.onScreenKeyPressedPre(screen, key, scanCode, modifiers)
                                || screen.keyPressed(key, scanCode, modifiers))) {
            return;
        }
        InputConstants.Key mapped = InputConstants.getKey(key, scanCode);
        if (action == GLFW.GLFW_RELEASE) {
            KeyMapping.set(mapped, false);
        } else if (ctx.mc().screen == null) {
            KeyMapping.set(mapped, true);
            KeyMapping.click(mapped);
        }
        ClientHooks.onKeyInput(key, scanCode, action, modifiers);
    }

    /** Whether any of the game's key mappings on {@code key} has a press waiting; they are taken. */
    private static boolean gamePressed(TestContext ctx, int key) {
        var on = InputConstants.Type.KEYSYM.getOrCreate(key);
        boolean bound = false;
        boolean pressed = false;
        for (KeyMapping mapping : ctx.mc().options.keyMappings) {
            if (on.equals(mapping.getKey())) {
                bound = true;
                while (mapping.consumeClick()) {
                    pressed = true;
                }
            }
        }
        ctx.require("something of the game's is on the key", bound);
        return pressed;
    }

    /** Wide enough to read, and inside the left of the Game view's bar rather than cut off by it. */
    private static boolean onTheLeft(TestContext ctx, String selector) {
        var bounds = ElementBounds.of(element(ctx, selector));
        var side = ElementBounds.of(element(ctx, "#" + GameView.ID + "_left"));
        return bounds.width() >= 30 && bounds.x() >= side.x() - 0.01f && bounds.right() <= side.right() + 0.01f;
    }

    /**
     * The game time of the world the player is in, asked on the server's thread: null until it answers. ⚠️ Not this
     * client's: a client a tick apart is put right by the server's time each second, frozen or not.
     */
    @Nullable
    private static Long serverTime(TestContext ctx) {
        CompletableFuture<Long> asked = ctx.get(TIME_ASKED);
        if (asked == null) {
            var server = ctx.mc().getSingleplayerServer();
            UUID player = ctx.mc().player.getUUID();
            ctx.put(TIME_ASKED, server.submit(() -> server.getPlayerList()
                    .getPlayer(player)
                    .serverLevel()
                    .getGameTime()));
            return null;
        }
        if (!asked.isDone()) {
            return null;
        }
        ctx.state().remove(TIME_ASKED);
        return asked.join();
    }

    private static boolean remember(TestContext ctx, String key, @Nullable Long value) {
        if (value != null) {
            ctx.put(key, value);
        }
        return value != null;
    }

    private static long millisSince(TestContext ctx) {
        return (System.nanoTime() - ctx.<Long>get(SINCE)) / 1_000_000;
    }

    private static TransformGizmo.Mode sceneGizmo(TestContext ctx) {
        return EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo().getMode();
    }

    private static TransformGizmo.Space sceneSpace(TestContext ctx) {
        return EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo().getSpace();
    }

    /** Whether the Game view's bar has {@code tool} on: translate, rotate or scale. */
    private static boolean toolOn(TestContext ctx, String tool) {
        return ((Toggle) element(ctx, "#" + GameView.ID + "_tool_" + tool)).isOn();
    }

    @Nullable
    private static RuntimeEntityInspector bodyShown(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof RuntimeEntityInspector body
                ? body
                : null;
    }

    private static BooleanConfigurator mountFlag(TestContext ctx, String flag) {
        return (BooleanConfigurator) element(ctx, "#es_runtime_mount_" + flag);
    }

    /** A row of the body's own in the Inspector: x, y, z, yaw or pitch. */
    private static NumberConfigurator bodyField(TestContext ctx, String name) {
        return (NumberConfigurator) element(ctx, "#es_runtime_entity_" + name);
    }

    private static boolean displayed(TestContext ctx, String selector) {
        return element(ctx, selector).isDisplayed();
    }

    /** Displayed with every element above it: a hidden parent takes it off the screen, its own flag aside. */
    private static boolean visible(TestContext ctx, String selector) {
        for (UIElement at = element(ctx, selector); at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    private static boolean selecting(TestContext ctx) {
        return ((Toggle) element(ctx, "#es_game_select")).isOn();
    }

    /** In the middle of {@code bar} across, and within it up and down. */
    private static boolean centredIn(TestContext ctx, String selector, UIElement bar) {
        var button = ElementBounds.of(element(ctx, selector));
        var around = ElementBounds.of(bar);
        return !button.isEmpty()
                && Math.abs(button.centerX() - around.centerX()) < 1
                && button.y() >= around.y() - 0.01f
                && button.bottom() <= around.bottom() + 0.01f;
    }

    private static boolean within(TestContext ctx, String selector, UIElement ancestor) {
        for (UIElement at = element(ctx, selector); at != null; at = at.getParent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** The element's pixels on screen that are plainly red, or plainly green. */
    private static int colouredPixels(TestContext ctx, String selector, boolean red) {
        int count = 0;
        for (int[] row : EsUiTest.pixelRows(element(ctx, selector))) {
            for (int pixel : row) {
                // ABGR
                int r = pixel & 0xFF;
                int g = pixel >> 8 & 0xFF;
                int b = pixel >> 16 & 0xFF;
                if (red ? r > g + 60 && r > b + 60 : g > r + 60 && g > b + 60) {
                    count++;
                }
            }
        }
        return count;
    }

    private static String tooltip(TestContext ctx, String selector) {
        var tooltips = element(ctx, selector).getStyle().tooltips();
        return tooltips == null || tooltips.tooltips().length == 0 ? "" : tooltips.tooltips()[0].getString();
    }

    @Nullable
    private static Button pauseButton(TestContext ctx, String key) {
        if (!(ctx.mc().screen instanceof PauseScreen pause)) {
            return null;
        }
        for (var child : pause.children()) {
            if (child instanceof Button button
                    && button.getMessage().getContents() instanceof TranslatableContents text
                    && text.getKey().equals(key)) {
                return button;
            }
        }
        return null;
    }

    private static void unlisten(TestContext ctx) {
        List<Object> listeners = ctx.get(LISTENERS);
        if (listeners != null) {
            listeners.forEach(NeoForge.EVENT_BUS::unregister);
            ctx.state().remove(LISTENERS);
        }
    }

    /** Read off the screen at a quarter of the picture's width, clear of the hotbar and the crosshair. */
    private static boolean skyOverGrass(TestContext ctx) {
        var found = ctx.query().select("#" + GameView.ID + "_frame").list();
        if (found.isEmpty() || GameFrame.height() == 0) {
            return false;
        }
        int[][] rows = EsUiTest.pixelRows(found.getFirst().element());
        if (rows.length == 0) {
            return false;
        }
        double picture = Math.min(rows.length, rows[0].length * GameFrame.height() / (double) GameFrame.width());
        int top = (int) ((rows.length - picture) / 2);
        int x = rows[0].length / 4;
        int sky = rows[top + (int) (picture * 0.1)][x];
        int grass = rows[top + (int) (picture * 0.9)][x];
        // ABGR
        return (sky >> 16 & 0xFF) > (sky & 0xFF)
                && (sky >> 16 & 0xFF) > (sky >> 8 & 0xFF)
                && (grass >> 8 & 0xFF) > (grass & 0xFF)
                && (grass >> 8 & 0xFF) > (grass >> 16 & 0xFF);
    }

    private static boolean onGameView(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        return editor != null
                && editor.gameView.getViewContainer() != null
                && editor.gameView.getViewContainer().isViewSelected(editor.gameView);
    }

    private static boolean onSceneView(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        PrefabSession session = editor == null ? null : editor.prefabSession();
        return session != null
                && session.sceneView.getViewContainer() != null
                && session.sceneView.getViewContainer().isViewSelected(session.sceneView);
    }

    private static boolean inFront(View view) {
        return view.getViewContainer() != null && view.getViewContainer().isViewSelected(view);
    }

    private static boolean hierarchyInFront(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        PrefabSession session = editor == null ? null : editor.prefabSession();
        return session != null && inFront(session.hierarchyView);
    }

    private static DebugHierarchyNode bodyRow(TestContext ctx) {
        return runtimeRoot().entity(placed(ctx).getId());
    }

    private static DebugHierarchyNode runtimeRoot() {
        return DebugHierarchyNode.root(DebugHierarchyNode.Listing.EVERYTHING);
    }

    /** The placed body's controls — its prefab's Player Input. */
    @Nullable
    private static ESComponent controls(TestContext ctx) {
        StudioLivingEntity body = placed(ctx);
        if (body == null) {
            return null;
        }
        for (ESMount mount : IESEntity.of(body).esMounts()) {
            PrefabInstance tree =
                    mount.prefab().equals(ctx.get(PREFAB)) ? ESEntityRuntime.instance(body, mount.id()) : null;
            if (tree != null && tree.root() != null) {
                return tree.root().getComponent(PlayerInputComponent.class);
            }
        }
        return null;
    }

    @Nullable
    private static DebugHierarchyNode controlsRow(TestContext ctx) {
        ESComponent controls = controls(ctx);
        return controls == null ? null : DebugHierarchyNode.of(controls, DebugHierarchyNode.Listing.EVERYTHING);
    }

    /**
     * Where the placed body's middle, below the eyes, is in the picture — {@code u} and {@code v}, each 0..1 from its top
     * left — worked out from the camera, the field of view option and the window, as the game's projection is. The
     * camera is Edit Mode's.
     */
    private static double[] aimed(TestContext ctx) {
        AABB body = placed(ctx).getBoundingBox();
        Vec3 point = new Vec3(body.getCenter().x, body.minY + 0.7, body.getCenter().z);
        Vec3 forward = Vec3.directionFromRotation(FreeCamera.pitch(), FreeCamera.yaw());
        Vec3 right = forward.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = right.cross(forward);
        Vec3 to = point.subtract(FreeCamera.position());
        double depth = to.dot(forward);
        double tanHalf = Math.tan(Math.toRadians(ctx.mc().options.fov().get()) / 2);
        var window = ctx.mc().getWindow();
        double x = to.dot(right) / depth / (tanHalf * window.getWidth() / window.getHeight());
        double y = to.dot(up) / depth / tanHalf;
        return new double[] {(x + 1) / 2, (1 - y) / 2};
    }

    /** A click at a point of the picture, {@code u} and {@code v} each 0..1 from its top left. */
    private static void clickPicture(TestContext ctx, double u, double v) {
        float[] at = pictureXY(ctx, u, v);
        ctx.input().moveTo(at[0], at[1]);
        ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
        ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
    }

    /** Where {@code (u, v)} of the picture is on screen: the frame letterboxed at the window's proportions. */
    private static float[] pictureXY(TestContext ctx, double u, double v) {
        UIElement frame = ctx.query()
                .select("#" + GameView.ID + "_frame")
                .list()
                .getFirst()
                .element();
        float aspect = GameFrame.width() / (float) GameFrame.height();
        float width = frame.getContentWidth();
        float height = width / aspect;
        if (height > frame.getContentHeight()) {
            height = frame.getContentHeight();
            width = height * aspect;
        }
        return new float[] {
            frame.getContentX() + (frame.getContentWidth() - width) / 2 + (float) (width * u),
            frame.getContentY() + (frame.getContentHeight() - height) / 2 + (float) (height * v)
        };
    }

    /**
     * How much of the Game view on screen is the X arrow's red — nothing else in a superflat sandbox is, the selection
     * box's orange included (its green is too high).
     */
    private static int gizmoRed(TestContext ctx) {
        int count = 0;
        for (int[] row : EsUiTest.pixelRows(element(ctx, "#" + GameView.ID + "_frame"))) {
            for (int pixel : row) {
                // ABGR
                if ((pixel & 0xFF) > 180 && (pixel >> 8 & 0xFF) < 110 && (pixel >> 16 & 0xFF) < 110) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * The player themselves in Edit Mode (doc 63 §11.21): picked in the picture, framed with F, moved with an arrow and
     * turned with the ring about up, and moved from the Inspector — on the server, and here after it, not taken back.
     * Left in Edit Mode, for what ends the run to end it.
     */
    private static void movingThePlayer(ScenarioBuilder s, String who) {
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_SELECT);
        s.waitUntil(
                        who + ": Edit Mode on",
                        ctx -> selecting(ctx)
                                && FreeCamera.active()
                                && GameSelection.cameraAt().distanceTo(FreeCamera.position()) < 0.01)
                .step(who + ": click them where they are in the picture", ctx -> {
                    double[] at = GameSelection.toPicture(
                            ctx.mc().player.getBoundingBox().getCenter());
                    ctx.require("in the picture", at != null && at[0] > 0 && at[0] < 1 && at[1] > 0 && at[1] < 1);
                    clickPicture(ctx, at[0], at[1]);
                })
                .waitUntil(
                        who + ": picked, themselves in the Inspector",
                        ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == ctx.mc().player
                                && bodyShown(ctx) != null
                                && bodyShown(ctx).entity() == ctx.mc().player)
                // a player is not deleted, from the menu as by the Delete key
                .step(who + ": right-click their row", ctx -> rightClickRuntimeRow(ctx, ctx.mc().player))
                .settleMs(100)
                .check(
                        who + ": no menu for it",
                        ctx -> EsUiTest.editor(ctx)
                                                .runtime
                                                .rowForTests(runtimeRoot()
                                                        .entity(ctx.mc().player.getId()))
                                        != null
                                && ctx.query()
                                        .select(".__menu_leaf-node__")
                                        .list()
                                        .isEmpty())
                // the search finds them by what they wear: their row is named for them
                .step(who + ": search for the prefab they wear", ctx -> searchField(ctx)
                        .setText(wornByThePlayer(ctx), true))
                .waitUntil(who + ": their row shown, found by it and not by their name", ctx -> {
                    String worn = wornByThePlayer(ctx).toLowerCase(Locale.ROOT);
                    ctx.require(
                            "the player's own name does not say it",
                            !DebugNames.entity(ctx.mc().player)
                                    .toLowerCase(Locale.ROOT)
                                    .contains(worn));
                    return runtimeRowShown(ctx, ctx.mc().player);
                })
                // and a component inside it: a row any depth down, unfolded to
                .step(who + ": search for the input component they wear", ctx -> searchField(ctx)
                        .setText(DebugNames.component(wornInput(ctx)), true))
                .timeoutMs(3_000)
                .waitUntil(who + ": its row shown, with their row above it", ctx -> {
                    UIElement row = EsUiTest.editor(ctx)
                            .runtime
                            .rowForTests(DebugHierarchyNode.of(wornInput(ctx), DebugHierarchyNode.Listing.EVERYTHING));
                    return row != null && row.isDisplayed() && runtimeRowShown(ctx, ctx.mc().player);
                })
                // set, not typed: typing leaves the field focused, and the next key pressed would go into it
                .step(who + ": empty the search", ctx -> searchField(ctx).setText("", true))
                .waitUntil(
                        who + ": search emptied",
                        ctx -> EsUiTest.editor(ctx).runtime.filter().isEmpty());
        EsUiTest.pressBound(s, ESEditorActions.SIMULATION_FOCUS);
        s.waitUntil(
                        who + ": F glides the camera to them, the picture drawn from there",
                        ctx -> !FreeCamera.gliding()
                                && GameSelection.cameraAt().distanceTo(FreeCamera.position()) < 0.01)
                .check(who + ": framed: in the middle of the picture, a few blocks off", ctx -> {
                    Vec3 middle = ctx.mc().player.getBoundingBox().getCenter();
                    double[] at = GameSelection.toPicture(middle);
                    double off = FreeCamera.position().distanceTo(middle);
                    return at != null
                            && Math.abs(at[0] - 0.5) < 0.02
                            && Math.abs(at[1] - 0.5) < 0.02
                            && off > 2.5
                            && off < 6;
                })
                .key(GLFW.GLFW_KEY_W)
                .step(who + ": in the world's axes", ctx -> EsUiTest.prefab(ctx)
                        .sceneView
                        .sceneEditor
                        .getTransformGizmo()
                        .setSpace(TransformGizmo.Space.GLOBAL))
                .waitUntil(who + ": their arrows drawn over them", ctx -> gizmoRed(ctx) > 20)
                .step(who + ": note where they stand, and the level arrow that looks the longer", ctx -> {
                    ctx.put(STOOD_AT, ctx.mc().player.position());
                    ctx.put(AXIS, arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2);
                });
        // ⚠️ one this client drives itself is put there here as the move is sent, the release's included: a correction
        // would bring it too, a few ticks on, and the waits below would pass without the placing
        dragNotedArrow(
                s,
                who + ": drag that arrow out along itself",
                null,
                null,
                "one this client drives there here at once",
                ctx -> !ClientSimulation.drivesItself(ctx.mc().player)
                        || movedAlong(
                                        ctx.get(STOOD_AT),
                                        ctx.<Integer>get(AXIS),
                                        ctx.mc().player.position())
                                > 0.3);
        s.step(who + ": ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(who + ": moved out along it on the server, and along nothing else", ctx -> {
                    Vec3 stood = ctx.get(STOOD_AT);
                    int axis = ctx.get(AXIS);
                    return serverSays(
                            ctx, () -> movedAlong(stood, axis, serverPlayer(ctx).position()) > 0.3);
                })
                .step(who + ": ask the server where they are", ctx -> ctx.state()
                        .remove(ANSWER))
                .waitUntil(who + ": here where the server has them", ctx -> {
                    Vec3 here = ctx.mc().player.position();
                    return serverSays(ctx, () -> serverPlayer(ctx).position().distanceTo(here) < 0.01);
                });
        holdsFor(
                s,
                who + ": still out along it every frame, not taken back for a moment",
                ctx -> movedAlong(
                                ctx.get(STOOD_AT),
                                ctx.<Integer>get(AXIS),
                                ctx.mc().player.position())
                        > 0.3);
        // a row reads its value back every tick: one a tick behind what was typed would type over it
        s.step(who + ": type an X a block on into the Inspector: there here at once", ctx -> {
                    ctx.put(STOOD_AT, ctx.mc().player.position());
                    bodyField(ctx, "x")
                            .textField
                            .setText(String.valueOf(ctx.mc().player.getX() + 1), true);
                    double x = ctx.mc().player.getX();
                    ctx.require("there (x " + x + ")", Math.abs(x - (ctx.<Vec3>get(STOOD_AT).x + 1)) < 1e-6);
                })
                .step(who + ": ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(who + ": and there on the server", ctx -> {
                    double x = ctx.<Vec3>get(STOOD_AT).x + 1;
                    return serverSays(ctx, () -> Math.abs(serverPlayer(ctx).getX() - x) < 1e-6);
                });
        holdsFor(s, who + ": there here every frame, the row saying so", ctx -> {
            double x = ctx.<Vec3>get(STOOD_AT).x + 1;
            return Math.abs(ctx.mc().player.getX() - x) < 1e-3
                    && Math.abs(bodyField(ctx, "x").getValue().doubleValue() - x) < 1e-3;
        });
        s.step(who + ": note which way they face", ctx -> ctx.put(FACED, Simulations.yawOf(ctx.mc().player)))
                .key(GLFW.GLFW_KEY_E)
                .waitUntil(who + ": rings", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.ROTATE);
        dragRing(s, who + ": drag a quarter of the way round the ring about up", ctx -> ctx.mc().player, 1);
        s.step(who + ": ask the server which way they face", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(who + ": turned on the server", ctx -> {
                    float faced = ctx.get(FACED);
                    return serverSays(
                            ctx, () -> Math.abs(Mth.wrapDegrees(Simulations.yawOf(serverPlayer(ctx)) - faced)) > 45);
                })
                .step(who + ": ask the server once more", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(who + ": and here as the server has it", ctx -> {
                    float here = Simulations.yawOf(ctx.mc().player);
                    return serverSays(
                            ctx, () -> Math.abs(Mth.wrapDegrees(Simulations.yawOf(serverPlayer(ctx)) - here)) < 1);
                })
                .step(
                        who + ": note which way they face now",
                        ctx -> ctx.put(FACED, Simulations.yawOf(ctx.mc().player)));
        holdsFor(
                s,
                who + ": facing so every frame",
                ctx -> Math.abs(Mth.wrapDegrees(Simulations.yawOf(ctx.mc().player) - ctx.<Float>get(FACED))) < 1);
        s.key(GLFW.GLFW_KEY_W)
                .waitUntil(who + ": the arrows back", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE);
    }

    /** How far {@code at} is from {@code stood} along {@code axis}, X or Z — 0 when it went across it or up or down. */
    private static double movedAlong(Vec3 stood, int axis, Vec3 at) {
        Vec3 moved = at.subtract(stood);
        double across = axis == 0 ? moved.z : moved.x;
        return Math.abs(moved.y) > 0.01 || Math.abs(across) > 0.01 ? 0 : axis == 0 ? moved.x : moved.z;
    }

    /**
     * The noted arrow dragged out along itself ({@link #aimAlongArrow}), as {@link EsUiTest#drag} drags, {@code atOnce}
     * asked in the step the pointer gets there — before a tick could take the drag to the server and back.
     */
    private static void dragNotedArrow(ScenarioBuilder s, String label, String atOnce, Predicate<TestContext> check) {
        dragNotedArrow(s, label, atOnce, check, null, null);
    }

    /** As above, {@code letGo} asked in the step that lets go — a release sends what the drag has not. */
    private static void dragNotedArrow(
            ScenarioBuilder s,
            String label,
            @Nullable String atOnce,
            @Nullable Predicate<TestContext> check,
            @Nullable String letGo,
            @Nullable Predicate<TestContext> released) {
        float[] start = new float[2];
        float[] end = new float[2];
        s.step(label + " :aim", ctx -> {
            aimAlongArrow(ctx, start, end);
            ctx.input().moveTo(start[0], start[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
        s.step(label + (atOnce == null ? " :out" : " :out, " + atOnce), ctx -> {
            ctx.input().dragTo(end[0], end[1], Keys.MOUSE_LEFT);
            if (check != null) {
                ctx.require(atOnce, check.test(ctx));
            }
        });
        s.step(label + (letGo == null ? " :drop" : " :drop, " + letGo), ctx -> {
            ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT);
            if (released != null) {
                ctx.require(letGo, released.test(ctx));
            }
        });
    }

    /**
     * A drag of the noted arrow: from well out along its shaft (near the body the plane squares and the centre box
     * crowd it), twice its own length on. The gizmo keeps one size on screen, so that is the same stretch of world in
     * any layout; a fixed count of pixels moved a body less than the checks ask in the default one.
     */
    private static void aimAlongArrow(TestContext ctx, float[] start, float[] end) {
        int axis = ctx.get(AXIS);
        float[] arrow = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 0.7);
        float out = (float) arrowLength(ctx, axis) * 2;
        start[0] = arrow[0];
        start[1] = arrow[1];
        end[0] = arrow[0] + arrow[2] * out;
        end[1] = arrow[1] + arrow[3] * out;
    }

    /** {@code label} holding every frame for a third of a second: what is taken back for a tick and put right shows. */
    private static void holdsFor(ScenarioBuilder s, String label, Predicate<TestContext> holds) {
        s.step(label + " :from now", ctx -> ctx.put(SINCE, System.nanoTime())).waitUntil(label, ctx -> {
            ctx.require(label, holds.test(ctx));
            return millisSince(ctx) > 330;
        });
    }

    /**
     * The runtime tools while it runs (doc 63 §11.20): the most used on the Game view's bar in place of what Play starts,
     * the rest in the Runtime Settings view — on the server's own player and sandbox, what the whole server shares noted
     * to be found put back after the stop.
     */
    private static void runtimeTools(ScenarioBuilder s) {
        s.waitUntil(
                        "the quick tools on the Game view's bar, what Play starts gone from it",
                        ctx -> visible(ctx, "#es_quick_game_mode")
                                && !visible(ctx, "#es_simulation_mode")
                                && !visible(ctx, "#es_simulation_stage"))
                .step(
                        "note what the server shares",
                        ctx -> ctx.put(SHARED, shared(ctx.mc().getSingleplayerServer())))
                .step("creative, from the bar", ctx -> quick(ctx, "game_mode").setValue(GameType.CREATIVE, true))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(
                        "the server's player in creative",
                        ctx -> serverSays(
                                ctx, () -> serverPlayer(ctx).gameMode.getGameModeForPlayer() == GameType.CREATIVE))
                .server("hurt them on the server", sc -> sc.player().setHealth(5f))
                .step("heal, from the bar", ctx -> press(ctx, "#es_quick_heal"))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(
                        "healed on the server",
                        ctx -> serverSays(
                                ctx,
                                () -> serverPlayer(ctx).getHealth()
                                        == serverPlayer(ctx).getMaxHealth()))
                .step("noon, from the bar", ctx -> quick(ctx, "time").setValue(SimulationTweaks.TimeOfDay.NOON, true))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(
                        "noon in the sandbox",
                        ctx -> serverSays(ctx, () -> {
                            long time = SimulationTweaks.timeOfDay(Simulations.ownSandbox(serverPlayer(ctx)));
                            return time >= 6000 && time < 6200;
                        }))
                .step("rain, from the bar", ctx -> press(ctx, "#es_quick_weather_rain"))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(
                        "raining in the sandbox",
                        ctx -> serverSays(
                                ctx,
                                () -> SimulationTweaks.weather(Simulations.ownSandbox(serverPlayer(ctx)))
                                        == SimulationTweaks.Weather.RAIN))
                .waitUntil(
                        "the bar lights rain alone",
                        ctx -> ((Toggle) element(ctx, "#es_quick_weather_rain")).isOn()
                                && !((Toggle) element(ctx, "#es_quick_weather_clear")).isOn()
                                && !((Toggle) element(ctx, "#es_quick_weather_thunder")).isOn())
                .step(
                        "the Runtime Settings view in front",
                        ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeSettingsView))
                .waitUntil(
                        "its groups, on this simulation",
                        ctx -> EsUiTest.editor(ctx).runtimeSettingsView.shown() != null
                                && ctx.query().select("#es_settings_difficulty").count() == 1)
                .waitUntil(
                        "the bar's changes in its rows",
                        ctx -> setting(ctx, "game_mode").getValue() == GameType.CREATIVE
                                && setting(ctx, "weather").getValue() == SimulationTweaks.Weather.RAIN)
                .screenshot("the runtime settings")
                // the clock moves every tick: what is typed is one edit, on Enter, not typed over by the clock
                .step("type midnight into the time, in its field", ctx -> {
                    TextField field = textFieldIn(element(ctx, "#es_settings_time"));
                    field.focus();
                    field.setText("18000", false);
                })
                .step(
                        "a few frames on, still as typed",
                        ctx -> ctx.require(
                                "as typed",
                                "18000"
                                        .equals(textFieldIn(element(ctx, "#es_settings_time"))
                                                .getText())))
                .key(GLFW.GLFW_KEY_ENTER)
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil(
                        "midnight in the sandbox",
                        ctx -> serverSays(ctx, () -> {
                            long time = SimulationTweaks.timeOfDay(Simulations.ownSandbox(serverPlayer(ctx)));
                            return time >= 18000 && time < 18200;
                        }))
                .step("another difficulty, half the speed, the other way to keep the inventory", ctx -> {
                    List<Object> was = ctx.get(SHARED);
                    setting(ctx, "difficulty")
                            .selector
                            .setValue(was.get(0) == Difficulty.HARD ? Difficulty.EASY : Difficulty.HARD, true);
                    setting(ctx, "game_speed").selector.setValue(0.5f, true);
                    clickBox(ctx, (BooleanConfigurator) element(ctx, "#es_settings_rule_keepInventory"));
                })
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("all three changed on the server", ctx -> {
                    List<Object> was = ctx.get(SHARED);
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(
                            ctx,
                            () -> server.getWorldData().getDifficulty() != was.get(0)
                                    && server.tickRateManager().tickrate() == 10f
                                    && server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                                            != (Boolean) was.get(2));
                })
                .step(
                        "the Runtime pane in front again",
                        ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView));
    }

    /** What the whole server shares of what the runtime tools change. Read here: only compared. */
    private static List<Object> shared(MinecraftServer server) {
        return List.of(
                server.getWorldData().getDifficulty(),
                server.tickRateManager().tickrate(),
                server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY));
    }

    /** The server's own copy of this client's player. Server thread. */
    private static ServerPlayer serverPlayer(TestContext ctx) {
        return ctx.mc()
                .getSingleplayerServer()
                .getPlayerList()
                .getPlayer(ctx.mc().player.getUUID());
    }

    private static TextField textFieldIn(UIElement at) {
        if (at instanceof TextField field) {
            return field;
        }
        for (UIElement child : at.getChildren()) {
            TextField found = textFieldIn(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> Selector<T> quick(TestContext ctx, String name) {
        return (Selector<T>) element(ctx, "#es_quick_" + name);
    }

    @SuppressWarnings("unchecked")
    private static <T> SelectorConfigurator<T> setting(TestContext ctx, String name) {
        return (SelectorConfigurator<T>) element(ctx, "#es_settings_" + name);
    }

    /**
     * The noted arrow dragged out, then the right button pressed with the left still down: the drag undone, the body back
     * where it was grabbed, as the Scene's right button does. Frozen, so it shows here at once.
     */
    private static void cancelledArrowDrag(ScenarioBuilder s) {
        float[] start = new float[2];
        float[] end = new float[2];
        String label = "drag the arrow out, then the right button";
        s.step(label + " :aim", ctx -> {
            ctx.put(STOOD_AT, placed(ctx).position());
            aimAlongArrow(ctx, start, end);
            ctx.input().moveTo(start[0], start[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
        s.step(label + " :out", ctx -> {
            ctx.input().dragTo(end[0], end[1], Keys.MOUSE_LEFT);
            ctx.require("out along it", alongAxis(ctx) > 0.25);
        });
        s.step(label + " :the right button, back where it was grabbed at once", ctx -> {
            ctx.input().mouseDown(end[0], end[1], Keys.MOUSE_RIGHT);
            double off = placed(ctx).position().distanceTo(ctx.get(STOOD_AT));
            ctx.require(
                    "back (" + off + " off), the drag over",
                    off < 1e-3 && !EsUiTest.editor(ctx).gameView.gizmo().isDragging());
        });
        s.step(label + " :let go of both", ctx -> {
            ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_RIGHT);
            ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT);
        });
        s.step(
                label + " :not flying after it",
                ctx -> ctx.require("not flying", !EsUiTest.editor(ctx).gameView.isCameraMoving()));
    }

    /**
     * The floor's square dragged towards the horizon, then on into the sky, where the pointer meets the floor only behind
     * the eye — which had flung the body there. Frozen, so the body shows here at once.
     */
    private static void dragFloorIntoTheSky(ScenarioBuilder s) {
        float[] square = new float[2];
        String label = "drag the floor's square";
        s.step(label + " :aim", ctx -> {
            float[] at = EsUiTest.editor(ctx)
                    .gameView
                    .pointForTests(TransformGizmo.PLANE_CENTRE, 0, TransformGizmo.PLANE_CENTRE);
            square[0] = at[0];
            square[1] = at[1];
            ctx.put(STOOD_AT, placed(ctx).position());
            ctx.input().moveTo(square[0], square[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(square[0], square[1], Keys.MOUSE_LEFT))
                .waitUntil(
                        label + " :held",
                        ctx -> EsUiTest.editor(ctx).gameView.gizmo().isDragging());
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(square[0] + 1, square[1] + 1, Keys.MOUSE_LEFT));
        s.step(label + " :a third of the way to the horizon, slid along the floor here at once", ctx -> {
            // looking level: the horizon is across the picture's middle
            float horizon = pictureXY(ctx, 0.5, 0.5)[1];
            ctx.input().dragTo(square[0], square[1] + (horizon - square[1]) / 3, Keys.MOUSE_LEFT);
            Vec3 slid = placed(ctx).position().subtract(ctx.<Vec3>get(STOOD_AT));
            ctx.require("slid along the floor", slid.horizontalDistance() > 0.05 && Math.abs(slid.y) < 1e-3);
            ctx.put(SLID_TO, placed(ctx).position());
        });
        // a frame on, the drawing's pointer applied as well: still exactly where the drag put it
        s.step(label + " :held there a frame, no further", ctx -> {
            double off = placed(ctx).position().distanceTo(ctx.get(SLID_TO));
            ctx.require("no further (" + off + " off)", off < 1e-3);
        });
        s.step(label + " :on up into the sky", ctx -> {
            float sky = pictureXY(ctx, 0.5, 0.05)[1];
            ctx.input().dragTo(square[0], sky, Keys.MOUSE_LEFT);
            ctx.input().dragTo(square[0] + 1, sky, Keys.MOUSE_LEFT);
        });
        s.step(label + " :left where it was a frame on, not flung behind the eye", ctx -> {
            double off = placed(ctx).position().distanceTo(ctx.get(SLID_TO));
            ctx.require("left where it was (" + off + " off)", off < 1e-3);
        });
        s.step(label + " :drop", ctx -> ctx.input()
                .mouseUp(square[0] + 1, pictureXY(ctx, 0.5, 0.05)[1], Keys.MOUSE_LEFT));
    }

    /** The pointer {@code pixels} out along the arrow pressed on, the button still down. */
    private static void dragAlongGrabbed(TestContext ctx, float pixels) {
        float[] arrow = ctx.get(GRABBED);
        ctx.input().dragTo(arrow[0] + arrow[2] * pixels, arrow[1] + arrow[3] * pixels, Keys.MOUSE_LEFT);
    }

    private static double arrowLength(TestContext ctx, int axis) {
        float[] base = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 0);
        float[] tip = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 1);
        return base == null || tip == null ? 0 : Math.hypot(tip[0] - base[0], tip[1] - base[1]);
    }

    /**
     * A quarter of the way round one of a body's rings — about up ({@code axis} 1) or about its own right (0) — grabbed
     * on its near half, the only half drawn and grabbed, and off where the two cross.
     */
    private static void dragRing(ScenarioBuilder s, String label, Function<TestContext, Entity> body, int axis) {
        double[] arc = new double[2];
        EsUiTest.drag(
                s,
                label,
                ctx -> {
                    Entity on = body.apply(ctx);
                    Vec3 toCamera = GameSelection.cameraAt().subtract(on.position());
                    // in the body's own frame, its yaw undone: the rings' own
                    Vector3f local = new Quaternionf()
                            .rotationY(Simulations.yawOf(on) * Mth.DEG_TO_RAD)
                            .transform(new Vector3f((float) toCamera.x, (float) toCamera.y, (float) toCamera.z));
                    double toward =
                            Math.toDegrees(axis == 1 ? Math.atan2(local.x, local.z) : Math.atan2(local.z, local.y));
                    double from = toward - 45;
                    double offAxis = Math.abs(Mth.wrapDegrees(from) % 90);
                    arc[0] = offAxis < 15 || offAxis > 75 ? from + 20 : from;
                    arc[1] = arc[0] + 90;
                    return EsUiTest.editor(ctx).gameView.ringForTests(axis, arc[0]);
                },
                ctx -> EsUiTest.editor(ctx).gameView.ringForTests(axis, arc[1]));
    }

    /**
     * Edit Mode's camera flown as the Scene's is: with the right button held the pointer turns it a degree a pixel, W takes
     * it where it looks and E up — not the gizmo's keys till it is let go — and the wheel makes it faster.
     */
    private static void flyTheCamera(ScenarioBuilder s) {
        float[] at = new float[2];
        s.step("note where the camera is and looks; the right button down in the picture", ctx -> {
            ctx.put(CAMERA_AT, FreeCamera.position());
            ctx.put(TURNED, new float[] {FreeCamera.yaw(), FreeCamera.pitch()});
            ctx.put(SPEED, FreeCamera.speed());
            float[] middle = pictureXY(ctx, 0.5, 0.5);
            at[0] = middle[0];
            at[1] = middle[1];
            ctx.input().moveTo(at[0], at[1]);
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_RIGHT);
        });
        s.step("nudge", ctx -> ctx.input().dragTo(at[0] + 1, at[1], Keys.MOUSE_RIGHT));
        s.step("on to thirty-one pixels right and ten down", ctx -> ctx.input()
                .dragTo(at[0] + 31, at[1] + 10, Keys.MOUSE_RIGHT));
        s.waitUntil("turned right and down by as many degrees", ctx -> {
                    float[] was = ctx.get(TURNED);
                    return EsUiTest.editor(ctx).gameView.isCameraMoving()
                            && Math.abs(Mth.wrapDegrees(FreeCamera.yaw() - was[0] - 31)) < 1.5f
                            && Math.abs(FreeCamera.pitch() - was[1] - 10) < 1.5f;
                })
                .step("note where it is; hold W", ctx -> {
                    ctx.put(CAMERA_AT, FreeCamera.position());
                    ctx.input().keyDown(GLFW.GLFW_KEY_W, 0);
                })
                .waitUntil("flown where it looks", ctx -> {
                    Vec3 moved = FreeCamera.position().subtract(ctx.get(CAMERA_AT));
                    return moved.length() > 0.5
                            && moved.normalize().dot(Vec3.directionFromRotation(FreeCamera.pitch(), FreeCamera.yaw()))
                                    > 0.99;
                })
                .step("let go of W; note where it is; hold E", ctx -> {
                    ctx.input().keyUp(GLFW.GLFW_KEY_W, 0);
                    ctx.put(CAMERA_AT, FreeCamera.position());
                    ctx.input().keyDown(GLFW.GLFW_KEY_E, 0);
                })
                .waitUntil("flown up", ctx -> FreeCamera.position().y > ctx.<Vec3>get(CAMERA_AT).y + 0.5)
                .check(
                        "and E did not turn the Scene's gizmo to rotate",
                        ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE)
                .step("let go of E; the wheel up", ctx -> {
                    ctx.input().keyUp(GLFW.GLFW_KEY_E, 0);
                    ctx.input().scroll(at[0] + 31, at[1] + 10, 1);
                })
                .waitUntil("faster", ctx -> FreeCamera.speed() > ctx.<Float>get(SPEED))
                .step("let go of the right button", ctx -> ctx.input()
                        .mouseUp(at[0] + 31, at[1] + 10, Keys.MOUSE_RIGHT))
                .waitUntil(
                        "flying no more", ctx -> !EsUiTest.editor(ctx).gameView.isCameraMoving());
    }

    /** How far the placed body here has gone along the noted axis since it was noted. */
    private static double alongAxis(TestContext ctx) {
        Vec3 moved = placed(ctx).position().subtract(ctx.<Vec3>get(STOOD_AT));
        return ctx.<Integer>get(AXIS) == 0 ? moved.x : moved.z;
    }

    /** Whether the placed body here is where the server has it, noted when it is — this copy follows a beat behind. */
    private static boolean noteWhereTheServerHasIt(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        UUID body = placed(ctx).getUUID();
        Vec3 here = placed(ctx).position();
        // ⚠️ to a thousandth: vanilla sends a position in 4096ths of a block, so this copy can stand that far off it
        boolean there = serverSays(ctx, () -> Sandboxes.all(server).stream()
                .map(sandbox -> sandbox.getEntity(body))
                .filter(Objects::nonNull)
                .anyMatch(entity -> entity.position().distanceTo(here) < 1e-3));
        if (there) {
            ctx.put(STOOD_AT, here);
        }
        return there;
    }

    /** The body carrying the moving prefab: the one dropped in. */
    @Nullable
    private static Entity dropped(TestContext ctx) {
        return carrying(ctx, MOVER);
    }

    /** A body here carrying the prefab noted under {@code key}. */
    @Nullable
    private static Entity carrying(TestContext ctx, String key) {
        ResourceLocation prefab = ctx.get(key);
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (IESEntity.of(entity).esMounts().stream()
                    .anyMatch(mount -> mount.prefab().equals(prefab))) {
                return entity;
            }
        }
        return null;
    }

    /** This client's copy of the dropped body's tree root. */
    @Nullable
    private static ESObject droppedRoot(TestContext ctx) {
        Entity dropped = dropped(ctx);
        PrefabInstance tree = dropped == null ? null : ESEntityRuntime.instance(dropped, ESMount.BODY);
        return tree == null ? null : tree.root();
    }

    @Nullable
    private static ESComponent droppedMover(TestContext ctx) {
        ESObject root = droppedRoot(ctx);
        return root == null ? null : root.getComponent(CharacterMovementComponent.class);
    }

    @Nullable
    private static RuntimeObjectInspector running(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof RuntimeObjectInspector running
                ? running
                : null;
    }

    private static BooleanConfigurator visibleRow(TestContext ctx) {
        return (BooleanConfigurator) element(ctx, "#es_runtime_visible");
    }

    @SuppressWarnings("unchecked")
    private static Selector<RuntimeCopy> runtimeCopy(TestContext ctx) {
        return (Selector<RuntimeCopy>) element(ctx, "#es_runtime_copy");
    }

    /** The switch of the mover on the server's copy in the Inspector, once its group is open. */
    @Nullable
    private static BooleanConfigurator serverMoverSwitch(TestContext ctx) {
        RuntimeObjectInspector shown = running(ctx);
        ESComponent mover = shown == null || shown.copy() != RuntimeCopy.SERVER
                ? null
                : shown.object().getComponent(CharacterMovementComponent.class);
        ConfiguratorGroup group = mover == null ? null : shown.groupOf(mover);
        return group == null
                        || group.isCollapse()
                        || group.getConfigurators().isEmpty()
                        || !(group.getConfigurators().getFirst() instanceof BooleanConfigurator first)
                ? null
                : first;
    }

    /** Its mover's walking speed, in the settings its modes share. */
    private static float walkingSpeed(ESObject root) {
        return root.getComponent(CharacterMovementComponent.class)
                .settings()
                .get(CharacterMovementSettings.TYPE)
                .maxSpeed;
    }

    /** The row of one of the server mover's number fields in the Inspector, by the field's name. */
    @Nullable
    private static NumberConfigurator serverMoverField(TestContext ctx, String field) {
        RuntimeObjectInspector shown = running(ctx);
        ESComponent mover = shown == null || shown.copy() != RuntimeCopy.SERVER
                ? null
                : shown.object().getComponent(CharacterMovementComponent.class);
        ConfiguratorGroup group = mover == null ? null : shown.groupOf(mover);
        return group == null ? null : numberRow(group, field);
    }

    @Nullable
    private static NumberConfigurator numberRow(UIElement at, String field) {
        if (at instanceof NumberConfigurator row
                && row.getSourceField() != null
                && row.getSourceField().getName().equals(field)) {
            return row;
        }
        for (UIElement child : at.getChildren()) {
            NumberConfigurator found = numberRow(child, field);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** A press and release on a check box — its box, the only part of it that takes a click. */
    private static void clickBox(TestContext ctx, BooleanConfigurator row) {
        var box = ElementBounds.of(row.toggle.toggleButton);
        ctx.input().moveTo(box.centerX(), box.centerY());
        ctx.input().mouseDown(box.centerX(), box.centerY(), Keys.MOUSE_LEFT);
        ctx.input().mouseUp(box.centerX(), box.centerY(), Keys.MOUSE_LEFT);
    }

    /** The server's copy of the dropped body's tree root. Server thread. */
    @Nullable
    private static ESObject serverRoot(MinecraftServer server, UUID body) {
        for (var sandbox : Sandboxes.all(server)) {
            Entity entity = sandbox.getEntity(body);
            if (entity != null) {
                PrefabInstance tree = ESEntityRuntime.instance(entity, ESMount.BODY);
                return tree == null ? null : tree.root();
            }
        }
        return null;
    }

    /** Changes when an edit is recorded on the document's History. */
    private static List<Object> historyMark(TestContext ctx) {
        var history = EsUiTest.editor(ctx).historyView;
        return Arrays.asList(history.getUndoStack().size(), history.getCurrentHistory());
    }

    /** A press and release on a body's row in the Runtime pane — what gives the pane the keyboard. */
    private static void clickRuntimeRow(TestContext ctx, Entity body) {
        clickRow(ctx, runtimeRoot().entity(body.getId()));
    }

    @Nullable
    private static FloatingViewWindow floatingWindowOfControls(TestContext ctx) {
        View tab = controlsTab(ctx);
        return tab == null ? null : EsUiTest.editor(ctx).getFloatingViews().windowOf(tab);
    }

    @Nullable
    private static View controlsTab(TestContext ctx) {
        ESComponent controls = controls(ctx);
        return controls == null ? null : EsUiTest.editor(ctx).runtime.tabForTests(ComponentAddress.of(controls));
    }

    private static void rightClickRuntimeRow(TestContext ctx, Entity body) {
        rightClickRow(ctx, runtimeRoot().entity(body.getId()));
    }

    private static void rightClickRow(TestContext ctx, DebugHierarchyNode node) {
        var row = ElementBounds.of(EsUiTest.editor(ctx).runtime.rowForTests(node));
        ctx.input().moveTo(row.centerX(), row.centerY());
        ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_RIGHT);
        ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_RIGHT);
    }

    /** The row of a body's first mount — a row under the body's own; null while it wears nothing here. */
    @Nullable
    private static DebugHierarchyNode mountRowOf(TestContext ctx, Entity body) {
        var mounts = runtimeRoot().entity(body.getId()).getChildren();
        return mounts.isEmpty() ? null : mounts.getFirst();
    }

    @Nullable
    private static Entity firstBody(TestContext ctx) {
        return ctx.mc().level.getEntity(ctx.<Integer>get(FIRST_BODY));
    }

    /** Whether a body's row in the Runtime pane is there and not hidden by the search. */
    private static boolean runtimeRowShown(TestContext ctx, @Nullable Entity body) {
        UIElement row = body == null
                ? null
                : EsUiTest.editor(ctx).runtime.rowForTests(runtimeRoot().entity(body.getId()));
        return row != null && row.isDisplayed();
    }

    /** The input component on what the player wears: both prefabs worn here have one. */
    private static PlayerInputComponent wornInput(TestContext ctx) {
        PlayerInputComponent input = ESEntityRuntime.find(ctx.mc().player, PlayerInputComponent.class);
        if (input == null) {
            throw new IllegalStateException("what the player wears has no input component");
        }
        return input;
    }

    /** The name of a prefab the player wears, as the Runtime pane's mount row has it. */
    private static String wornByThePlayer(TestContext ctx) {
        ESEntityRuntime runtime = ESEntityRuntime.of(ctx.mc().player);
        if (runtime != null) {
            for (String mount : runtime.mountIds()) {
                PrefabInstance tree = runtime.instance(mount);
                if (tree != null && tree.prefabRef() != null) {
                    return PrefabLoader.displayName(tree.prefabRef());
                }
            }
        }
        throw new IllegalStateException("the player wears nothing");
    }

    private static TextField searchField(TestContext ctx) {
        return (TextField)
                ctx.query().select("#es_runtime_search").list().getFirst().element();
    }

    private static void clickRow(TestContext ctx, DebugHierarchyNode node) {
        var row = ElementBounds.of(EsUiTest.editor(ctx).runtime.rowForTests(node));
        ctx.input().moveTo(row.centerX(), row.centerY());
        ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
        ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
    }

    /**
     * Whether the server has the dropped body turned more than an eighth of the way round from where it faced, its mover
     * facing the same way — the facing it writes back over the body every tick.
     */
    private static boolean moverTurned(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        UUID body = dropped(ctx).getUUID();
        float faced = ctx.get(FACED);
        return serverSays(ctx, () -> Sandboxes.all(server).stream()
                .map(sandbox -> sandbox.getEntity(body))
                .filter(Objects::nonNull)
                .anyMatch(entity -> {
                    MovementComponent mover = ESEntityRuntime.drivingMover(entity);
                    return mover != null
                            && Math.abs(Mth.wrapDegrees(entity.getYRot() - faced)) > 45
                            && Math.abs(Mth.wrapDegrees(mover.state().yaw - entity.getYRot())) < 1;
                }));
    }

    /**
     * A prefab's file dragged from a source like the Resources panel's onto {@code to} and let go of there; {@code held},
     * if any, run while it is held over it.
     */
    private static void dropPrefab(
            ScenarioBuilder s,
            String label,
            String prefabKey,
            Function<TestContext, float[]> to,
            @Nullable Consumer<ScenarioBuilder> held) {
        dropPrefabs(s, label, List.of(prefabKey), to, held);
    }

    private static void dropPrefabs(
            ScenarioBuilder s,
            String label,
            List<String> prefabKeys,
            Function<TestContext, float[]> to,
            @Nullable Consumer<ScenarioBuilder> held) {
        float[] start = new float[2];
        float[] end = new float[2];
        s.step(
                label + " :arm",
                ctx -> EsUiTest.armFilesDrag(
                        ctx,
                        prefabKeys.stream()
                                .map(key -> PrefabLoader.fileFor(ctx.<ResourceLocation>get(key)))
                                .toList(),
                        "prefab"));
        s.step(label + " :aim", ctx -> {
            var source = ElementBounds.of(element(ctx, EsUiTest.DRAG_SOURCE));
            start[0] = source.centerX();
            start[1] = source.centerY();
            System.arraycopy(to.apply(ctx), 0, end, 0, 2);
            ctx.input().moveTo(start[0], start[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
        for (float t : new float[] {0.35f, 0.75f, 1f}) {
            s.step(label + " :move " + t, ctx -> ctx.input()
                    .dragTo(Mth.lerp(t, start[0], end[0]), Mth.lerp(t, start[1], end[1]), Keys.MOUSE_LEFT));
        }
        // a jitter there, so the target hears a drag over it and not only the entering
        s.step(label + " :settle", ctx -> ctx.input().dragTo(end[0] + 1, end[1], Keys.MOUSE_LEFT));
        if (held != null) {
            held.accept(s);
        }
        s.step(label, ctx -> ctx.input().mouseUp(end[0] + 1, end[1], Keys.MOUSE_LEFT));
        s.step(label + " :source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE)
                .removeSelf());
    }

    private static float[] runtimeRowXY(TestContext ctx, Entity body) {
        var row = ElementBounds.of(
                EsUiTest.editor(ctx).runtime.rowForTests(runtimeRoot().entity(body.getId())));
        return new float[] {row.centerX(), row.centerY()};
    }

    /** The row of the hat the first body wears, while it does. */
    @Nullable
    private static DebugHierarchyNode hatRow(TestContext ctx) {
        Entity first = firstBody(ctx);
        if (first == null) {
            return null;
        }
        for (DebugHierarchyNode row : runtimeRoot().entity(first.getId()).getChildren()) {
            if (row.kind() == DebugHierarchyNode.Kind.MOUNT && row.mountId().equals("uitest_simulation_hat")) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static MountDialog.Drop asking(TestContext ctx) {
        return MountDialog.askingForTests();
    }

    /** Whether the mount dialog is open, saying the id and the preset. */
    private static boolean mountDialogSays(TestContext ctx, String id, MountPreset preset) {
        if (asking(ctx) == null) {
            return false;
        }
        var idField = (TextField) element(ctx, "#es_simulation_mount_id_field");
        return idField.getValue().equals(id) && presetRow(ctx).getValue() == preset;
    }

    /** Whether a line is cut at its own width and rolls while hovered, as a line too long for it must. */
    private static boolean rolls(TestContext ctx, String selector) {
        var line = (Label) element(ctx, selector);
        return line.getTextStyle().textWrap() == TextWrap.HOVER_ROLL
                && !line.getStyle().overflowVisible();
    }

    /** Whether a part of the mount dialog lies within its window, side to side. */
    private static boolean insideMountDialog(TestContext ctx, String selector) {
        var window = ElementBounds.of(((Dialog) element(ctx, "#es_simulation_mount_dialog")).overlay);
        var part = ElementBounds.of(element(ctx, selector));
        return part.width() > 0 && part.x() >= window.x() - 0.5f && part.right() <= window.right() + 0.5f;
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<MountPreset> presetRow(TestContext ctx) {
        return (SelectorConfigurator<MountPreset>) element(ctx, "#es_simulation_mount_preset");
    }

    private static BooleanConfigurator dialogFlag(TestContext ctx, String flag) {
        return (BooleanConfigurator) element(ctx, "#es_simulation_mount_" + flag);
    }

    @SuppressWarnings("unchecked")
    private static MountPreset mountPreset(TestContext ctx) {
        return ((SelectorConfigurator<MountPreset>) element(ctx, "#es_runtime_mount_preset")).getValue();
    }

    /** Whether the server's copy of a body wears {@code id} once, worn so. */
    private static boolean serverWears(TestContext ctx, UUID body, String id, int flags) {
        var server = ctx.mc().getSingleplayerServer();
        return serverSays(ctx, () -> Sandboxes.all(server).stream()
                .map(sandbox -> sandbox.getEntity(body))
                .filter(Objects::nonNull)
                .anyMatch(entity -> {
                    List<ESMount> worn = IESEntity.of(entity).esMounts().stream()
                            .filter(mount -> mount.id().equals(id))
                            .toList();
                    return worn.size() == 1 && worn.getFirst().flags() == flags;
                }));
    }

    /** How much of the Game view on screen is the drop target's box colour. */
    private static int dropTargetPixels(TestContext ctx) {
        var found = ctx.query().select("#" + GameView.ID + "_frame").list();
        if (found.isEmpty()) {
            return -1;
        }
        int count = 0;
        for (int[] row : EsUiTest.pixelRows(found.getFirst().element())) {
            for (int abgr : row) {
                int r = abgr & 0xFF;
                int g = abgr >> 8 & 0xFF;
                int b = abgr >> 16 & 0xFF;
                if (r < 110 && g > 160 && b > 210) {
                    count++;
                }
            }
        }
        return count;
    }

    /** How much of the Game view on screen is the selection box's orange — nothing else in a superflat sandbox is. */
    private static int selectionPixels(TestContext ctx) {
        var found = ctx.query().select("#" + GameView.ID + "_frame").list();
        if (found.isEmpty()) {
            return -1;
        }
        int count = 0;
        for (int[] row : EsUiTest.pixelRows(found.getFirst().element())) {
            for (int abgr : row) {
                int r = abgr & 0xFF;
                int g = abgr >> 8 & 0xFF;
                int b = abgr >> 16 & 0xFF;
                if (r > 180 && g > 70 && g < 200 && b < 100 && r - g > 40) {
                    count++;
                }
            }
        }
        return count;
    }

    /** A press and release at the centre of whatever {@code selector} picks out, if anything — an author's click. */
    private static void press(TestContext ctx, String selector) {
        for (var button : ctx.query().select(selector).list()) {
            var bounds = ElementBounds.of(button.element());
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        }
    }
}
