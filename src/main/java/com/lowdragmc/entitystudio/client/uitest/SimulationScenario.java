package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.input.ClientKeyEdges;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import net.minecraft.util.Mth;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.mixin.client.MouseHandlerAccessor;
import org.lwjgl.glfw.GLFW;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.simulation.GameView;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeCopy;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.simulation.ServerCopies;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.server.MinecraftServer;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.phys.AABB;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.world.level.block.Portal;
import net.neoforged.neoforge.client.ClientHooks;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Play in the editor, in a real world, and back (doc 63): a prefab someone can wear, the mode following its
 * components until one is picked, a prefab the server cannot read refused, an unsaved edit saved and Played — the
 * editor out of the way, the saved prefab worn in a sandbox — and stopped by Play's key in Fullscreen; then placed, the
 * choice remembered, and stopped with {@code /es sim stop} in a frozen world; then placed in a copy of this world, and
 * stopped by the key while played in the view; last, the editor taken down mid-way, stopped from the pause menu. Started
 * and stopped by the buttons and by the keymap's keys alike, each mode in its perspective and the player's given back;
 * paused, stepped a tick and resumed, a world frozen during it let go when it is over and one frozen before kept so.
 */
@LDLRegisterClient(name = "es_simulation", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SimulationScenario implements UIScenario {

    private static final String PREFAB = "es.sim.prefab";
    private static final String MOVER = "es.sim.mover";
    private static final String EMPTY = "es.sim.empty";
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
    private static final String YAW = "es.sim.yaw";
    private static final String HEARD = "es.sim.heard";
    private static final String LISTENERS = "es.sim.listeners";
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
    /**
     * ⚠️ A synthetic key that comes up with no screen to hand it to is heard by no one, though the game's keyboard
     * would have posted it: the key put the editor away. Posted as the game's keyboard would, or the key stays held.
     */
    private static final String SCREENLESS_RELEASE = "Enter comes up in the game, as its keyboard hands it on";
    private static final String BACK = "entitystudio.simulation.back_to_editor";
    private static final String STOP = "entitystudio.simulation.stop";
    private static final String MODE_PREF = "simulation.mode";
    private static final String STAGE_PREF = "simulation.stage";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "simulation").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);
        // first, so the player is out of any sandbox before being put back where the scenario found them
        s.teardownServer("stop a simulation this left running", sc -> Simulations.stop(sc.player()));
        s.teardownServer("let a world this froze go on", sc -> sc.server().tickRateManager().setFrozen(false));
        s.teardownServer("take away the gold this put in the world", sc -> {
            BlockPos marker = sc.get(MARKER);
            if (marker != null) {
                sc.server().overworld().setBlockAndUpdate(marker, Blocks.AIR.defaultBlockState());
            }
        });
        s.teardown("give back an input this left captured, the field of view's effects and the perspective", ctx -> {
            Double fovEffects = ctx.get(FOV_EFFECTS);
            if (fovEffects != null) {
                ctx.mc().options.fovEffectScale().set(fovEffects);
            }
            CameraType camera = ctx.get(CAMERA_BEFORE);
            if (camera != null) {
                ctx.mc().options.setCameraType(camera);
            }
            Integer guiScale = ctx.get(GUI_SCALE);
            if (guiScale != null && !guiScale.equals(ctx.mc().options.guiScale().get())) {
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
        s.teardown("delete the prefabs this wrote, and the mode remembered for them", ctx -> {
            for (String key : List.of(PREFAB, MOVER, EMPTY)) {
                ResourceLocation id = ctx.get(key);
                if (id == null) {
                    continue;
                }
                forgetMode(id);
                if (PrefabLoader.fileFor(id).isFile() && !PrefabLoader.fileFor(id).delete()) {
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
        }).step("and one that moves itself, to be dragged into the running world", ctx -> {
            ESObject root = new ESObject("Walker");
            root.addComponent(new CharacterMovementComponent());
            ResourceLocation id = EsFixtures.writePrefab("uitest_simulation_mover", root);
            forgetMode(id);
            ctx.put(MOVER, id);
        }).step("and one with nothing on it", ctx -> {
            ResourceLocation id = EsFixtures.writePrefab("uitest_simulation_empty", new ESObject("Empty"));
            forgetMode(id);
            ctx.put(EMPTY, id);
        }).step("open it", ctx -> {
            var file = PrefabLoader.fileFor(ctx.get(PREFAB));
            try {
                EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
            } catch (Exception e) {
                ctx.require("the prefab opened: " + e, false);
            }
        }).settleMs(300);
        // with a document already open the editor asks whether to open this one in a new editor: "no — here"
        s.step("answer here, not in a new editor, if asked", ctx -> press(ctx, ".__reject-button__"));
        s.waitUntil("the prefab is in the editor", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            return root != null && "Wearable".equals(root.name());
        }).step("hold on to the editor", ctx -> ctx.put(EDITOR, EsUiTest.editor(ctx)))
                // the stage is remembered across sessions: whatever the author last picked, the first two runs are flat
                .step("choose Superflat", ctx -> stage(ctx).setValue(SimulationStage.FLAT, true))
                .waitUntil("Play as Player is what it recommends, and what is chosen", ctx ->
                        EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLAY)
                // doc 63 §11.9: the Scene's bar has Play alone, in its middle; what it starts is set on the Game view's
                .check("Play in the middle of the Scene's bar", ctx -> centredIn(ctx, "#es_simulation_play",
                        EsUiTest.editor(ctx).sceneView.sceneEditor.topBar))
                .check("the mode and the stage on the Game view's bar, not the Scene's", ctx ->
                        within(ctx, "#es_simulation_mode", EsUiTest.editor(ctx).gameView)
                                && within(ctx, "#es_simulation_stage", EsUiTest.editor(ctx).gameView))
                .check("Play is green", ctx -> colouredPixels(ctx, "#es_simulation_play", false) > 20
                        && colouredPixels(ctx, "#es_simulation_play", true) == 0)
                .check("its tooltip ends in its key", ctx -> tooltip(ctx, "#es_simulation_play").endsWith("Alt+P"))
                .screenshot("the Scene's bar, Play alone in its middle")
                // the gizmo keys are the Scene's anywhere but the Game view, which has a gizmo of its own (§11.12)
                .key(GLFW.GLFW_KEY_E)
                .waitUntil("E turns the Scene's gizmo to rotate", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.ROTATE)
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("and W back to move", ctx -> sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE);

        // ---- the mode follows the components until one is picked
        s.step("take the controls off", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            root.removeComponent(root.getComponent(PlayerInputComponent.class));
        }).waitUntil("the mode follows to Place (Prop)",
                        ctx -> EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLACE_PROP)
                .step("put them back", ctx -> EsUiTest.editor(ctx).prefabRoot().addComponent(new PlayerInputComponent()))
                .waitUntil("and back to Play as Player",
                        ctx -> EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLAY);

        // ---- refused: the server cannot read it
        s.step("ask for a prefab the server cannot read", ctx -> ClientSimulation.requestStart(EsUiTest.editor(ctx),
                ResourceLocation.fromNamespaceAndPath("entitystudio", "uitest_simulation_missing"),
                SimulationMode.PLAY, SimulationStage.FLAT));
        s.waitUntil("the same editor is back, saying why", ctx -> sameEditorBack(ctx, "Wearable")
                        && ctx.query().type(Dialog.class).count() > 0)
                .check("and nobody went anywhere", ctx -> !inSandbox(ctx))
                .screenshot("refused")
                .step("close it", ctx -> ctx.query().type(Dialog.class).list()
                        .forEach(found -> ((Dialog) found.element()).close()))
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0);

        // ---- 1. played, unsaved
        s.step("rename it without saving, and remember where the player stands", ctx -> {
            EsUiTest.editor(ctx).prefabRoot().setName("Wearable Edited");
            ctx.put(HOME, ctx.mc().player.position());
            ctx.put(HOME_MODE, ctx.mc().gameMode.getPlayerMode());
        }).check("it is unsaved", ctx -> EsUiTest.editor(ctx).isCurrentProjectDirty())
                // neither of the two a simulation starts in, so giving it back shows
                .step("look at the player from the front, as F5 twice does", ctx -> {
                    ctx.put(CAMERA_BEFORE, ctx.mc().options.getCameraType());
                    ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                });
        // ⚠️ a Button acts on the press, and the save dialog it opens is over it by the release — so the press and the
        // release are made by hand; the builder's click refuses a release that lands elsewhere
        s.step("press Play", ctx -> press(ctx, "#es_simulation_play"));
        s.waitUntil("the save is asked for first", ctx -> ctx.query().select(".__confirm-button__").count() == 1);
        s.step("save and start", ctx -> press(ctx, ".__confirm-button__"));
        s.timeoutMs(30_000).waitUntil("the player is in a sandbox", ctx -> inSandbox(ctx))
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
                        return worn != null && "Wearable Edited".equals(worn.root().name());
                    });
                });
        s.timeoutMs(30_000).waitUntil("the same editor is back once there, on the Game view",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .waitUntil("Pause beside Stop, nothing to resume or skip yet", ctx -> displayed(ctx, "#es_game_pause")
                        && !displayed(ctx, "#es_game_resume") && !displayed(ctx, "#es_game_step"))
                .check("played from behind the body worn",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK)
                .check("Stop, red, in the middle of the Game view's bar, where Play was on the Scene's", ctx ->
                        centredIn(ctx, "#es_game_play", element(ctx, "#es_game_play").getParent())
                                && colouredPixels(ctx, "#es_game_play", true) > 20
                                && colouredPixels(ctx, "#es_game_play", false) == 0)
                .check("Select clear of what is beside it", ctx -> {
                    var select = (Toggle) element(ctx, "#es_game_select");
                    var bounds = ElementBounds.of(select);
                    return ElementBounds.of(select.toggleButton).right() <= bounds.right() + 0.01f
                            && ElementBounds.of(element(ctx, "#es_game_fullscreen")).x() - bounds.right() >= 1.5f;
                })
                .check("the status under the picture", ctx -> ElementBounds.of(element(ctx, "#" + GameView.ID + "_status")).y()
                        >= ElementBounds.of(element(ctx, "#" + GameView.ID + "_frame")).bottom() - 0.01f)
                .step("count the frames", ctx -> ctx.put(FRAMES, GameFrame.copies()))
                .waitUntil("copying the game's frame, live", ctx -> GameFrame.texture() >= 0
                        && GameFrame.copies() > ctx.<Integer>get(FRAMES) + 3)
                .screenshot("the Game view")
                // ⚠️ what reaches the screen, not the copy: a frame drawn under the view's own background passed the
                // two above and showed an empty panel
                // ⚠️ waited for: the sandbox's ground can still be coming in, a chunk's dark side where the grass will be
                .waitUntil("the game in the view, the right way up: sky along its top, grass along its bottom",
                        SimulationScenario::skyOverGrass);

        // a death while the editor shows the game: the death screen must put the editor away, not close it
        s.server("kill the player", sc -> sc.player().kill());
        s.waitUntil("the death screen, the editor put away", ctx -> ctx.mc().screen instanceof DeathScreen
                        && ESEditor.current() == null)
                .step("respawn, as its button does", ctx -> ctx.mc().player.respawn())
                .timeoutMs(20_000).waitUntil("respawned in the sandbox, the same editor back on the Game view",
                        ctx -> inSandbox(ctx) && ctx.mc().player.isAlive() && sameEditorBack(ctx, "Wearable Edited")
                                && onGameView(ctx));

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
                .waitUntil("brings the same editor back, on the Game view", ctx -> sameEditorBack(ctx,
                        "Wearable Edited") && onGameView(ctx))
                .step("the key repeats, still held", ctx -> {
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_REPEAT);
                    ctx.put(STARTED_AT, ctx.mc().level.getGameTime());
                })
                .waitUntil("a few ticks on", ctx -> ctx.mc().level.getGameTime() > ctx.<Long>get(STARTED_AT) + 3)
                .check("the repeat did not put it away again", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && onGameView(ctx))
                .step("let go", ctx -> {
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                });
        s.step("play fullscreen", ctx -> press(ctx, "#es_game_fullscreen"))
                .waitUntil("the editor put away", ctx -> ESEditor.current() == null)
                .step("open the pause menu", ctx -> ctx.mc().setScreen(new PauseScreen(true)))
                .waitUntil("it offers Back to Editor and Stop Simulation", ctx -> pauseButton(ctx, BACK) != null
                        && pauseButton(ctx, STOP) != null)
                .screenshot("the pause menu's ways out")
                .step("back to the editor", ctx -> pauseButton(ctx, BACK).onPress())
                .waitUntil("the same editor, on the Game view", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && onGameView(ctx))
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
        s.check("wearing nothing", ctx -> IESEntity.of(ctx.mc().player).esMounts().isEmpty())
                .check("in the game mode they had", ctx -> ctx.mc().gameMode.getPlayerMode() == ctx.get(HOME_MODE))
                .check("seen as they had it", ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .waitUntil("and the same editor is back on the Scene, the document in it",
                        ctx -> sameEditorBack(ctx, "Wearable Edited") && onSceneView(ctx) && mode(ctx) != null);

        // ---- 2. placed, the choice remembered
        s.step("choose Place (Living)", ctx -> mode(ctx).setValue(SimulationMode.PLACE_LIVING, true))
                .check("remembered for this prefab", ctx -> "place_living".equals(
                        EditorPrefs.compound(MODE_PREF).getString(ctx.<ResourceLocation>get(PREFAB).toString())));
        s.step("take the controls off again", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            root.removeComponent(root.getComponent(PlayerInputComponent.class));
        }).settleMs(300)
                .check("a picked mode stays when the recommendation moves",
                        ctx -> EsUiTest.editor(ctx).simulation.mode() == SimulationMode.PLACE_LIVING)
                .step("put them back and save", ctx -> {
                    EsUiTest.editor(ctx).prefabRoot().addComponent(new PlayerInputComponent());
                    EsUiTest.editor(ctx).savePrefab();
                })
                .check("saved", ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty())
                .step("select the document's root, as a click on its Hierarchy row does",
                        ctx -> EsUiTest.editor(ctx).hierarchyView.select(EsUiTest.editor(ctx).prefabRoot()));
        // Alt+P, the play key
        s.key(GLFW.GLFW_KEY_P, GLFW.GLFW_MOD_ALT);
        s.timeoutMs(30_000).waitUntil("saved, so straight into a sandbox", ctx -> inSandbox(ctx))
                .waitUntil("a living body carrying the prefab stands there", ctx -> placed(ctx) != null)
                .check("watched as a spectator", ctx -> ctx.mc().player.isSpectator())
                .check("through the spectator's eyes", ctx -> ctx.mc().options.getCameraType() == CameraType.FIRST_PERSON)
                .check("in front of the player", ctx -> placed(ctx).distanceTo(ctx.mc().player) > 4)
                .timeoutMs(30_000).waitUntil("the editor back on the Game view", ctx -> sameEditorBack(ctx,
                        "Wearable Edited") && onGameView(ctx));

        // narrow, as a 1080p screen at a big GUI scale leaves it: the selectors shrink, nothing slides out of the bar
        s.step("make the GUI bigger, the Game view narrow", ctx -> {
            ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
            ctx.mc().options.guiScale().set(6);
            ctx.mc().resizeDisplay();
        })
                .waitUntil("laid out narrow", ctx -> ElementBounds.of(EsUiTest.editor(ctx).gameView).width() < 400)
                .check("the mode and the stage both in the bar, readable", ctx -> onTheLeft(ctx, "#es_simulation_mode")
                        && onTheLeft(ctx, "#es_simulation_stage"))
                .check("Stop still in its middle", ctx -> centredIn(ctx, "#es_game_play",
                        element(ctx, "#es_game_play").getParent()))
                .screenshot("the Game view's bar, narrow")
                .step("the GUI scale back", ctx -> {
                    ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
                    ctx.mc().resizeDisplay();
                })
                .waitUntil("laid out wide again", ctx -> ElementBounds.of(EsUiTest.editor(ctx).gameView).width() > 600);

        // ---- the running world in the editor (doc 63 §11.8): its Hierarchy beside the document's, a body picked in the
        // picture and boxed there, a component's live tab beside the Inspector
        s.check("the Runtime pane in front, beside the Hierarchy", ctx -> inFront(EsUiTest.editor(ctx).runtimeView))
                .timeoutMs(10_000).waitUntil("the placed body in it", ctx -> placed(ctx) != null
                        && EsUiTest.editor(ctx).runtime.showsRowForTests(bodyRow(ctx)))
                // F8, the Select key
                .key(GLFW.GLFW_KEY_F8)
                .waitUntil("Select on", SimulationScenario::selecting)
                // ⚠️ off the middle of the picture and below the horizon, where it is worked out from the camera and the
                // options rather than from what picking captured: a mirrored axis, a wrong aspect or letterbox misses
                .step("turn a little away from the body, level, the field of view just as the options say", ctx -> {
                    ctx.put(FOV_EFFECTS, ctx.mc().options.fovEffectScale().get());
                    ctx.mc().options.fovEffectScale().set(0.0);
                    var player = ctx.mc().player;
                    player.lookAt(EntityAnchorArgument.Anchor.EYES, placed(ctx).getBoundingBox().getCenter());
                    player.setYRot(player.getYRot() + 10);
                    player.setXRot(0);
                    player.yRotO = player.getYRot();
                    player.xRotO = player.getXRot();
                    ctx.put(STARTED_AT, ctx.mc().level.getGameTime());
                })
                .waitUntil("the flight's wider view eased back, the picture drawn so",
                        ctx -> ctx.mc().level.getGameTime() > ctx.<Long>get(STARTED_AT) + 20)
                .check("nothing boxed yet", ctx -> selectionPixels(ctx) == 0)
                .step("click it where it is in the picture", ctx -> clickPicture(ctx, aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil("picked: selected in the Runtime pane, unfolded down to its controls", ctx ->
                        EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx)
                                && EsUiTest.editor(ctx).runtime.showsRowForTests(controlsRow(ctx)))
                .waitUntil("and boxed in the picture", ctx -> selectionPixels(ctx) > 20)
                // ⚠️ handles put away: a press on one grabs it instead of picking, and the arrows reach across the picture
                .key(GLFW.GLFW_KEY_Q)
                .waitUntil("no handles", ctx -> EsUiTest.editor(ctx).gameView.gizmo().mode() == TransformGizmo.Mode.NONE)
                .step("click there mirrored left to right", ctx -> clickPicture(ctx, 1 - aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil("nothing there: deselected", ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == null)
                .step("click it again", ctx -> clickPicture(ctx, aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil("picked again", ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx))
                .step("click there mirrored top to bottom", ctx -> clickPicture(ctx, aimed(ctx)[0], 1 - aimed(ctx)[1]))
                .waitUntil("nothing there either", ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == null)
                .step("click it once more", ctx -> clickPicture(ctx, aimed(ctx)[0], aimed(ctx)[1]))
                .waitUntil("picked once more, boxed", ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx)
                        && selectionPixels(ctx) > 20)
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("its arrows drawn over it", ctx -> gizmoRed(ctx) > 20)
                .screenshot("the selected body's handles")
                .step("note where it stands, which way it faces, and the level arrow that looks the longer", ctx -> {
                    ctx.put(STOOD_AT, placed(ctx).position());
                    ctx.put(FACED, placed(ctx).getYRot());
                    ctx.put(AXIS, arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2);
                });
        // frozen, a drag shows here at once: nothing comes from the server till the body ticks. Running, the body shows
        // what the server says — put here as well, the server's word pulled it back every tick, a flicker
        s.server("freeze the world, as a pause does", sc -> sc.server().tickRateManager().setFrozen(true));
        s.waitUntil("frozen here too", ctx -> ClientSimulation.paused());
        dragNotedArrow(s, "drag that arrow out along itself, frozen", "out along it here at once",
                ctx -> alongAxis(ctx) > 0.25);
        dragFloorIntoTheSky(s);
        s.server("let the world go on", sc -> sc.server().tickRateManager().setFrozen(false));
        s.waitUntil("running", ctx -> !ClientSimulation.paused())
                .step("ask the server where the body is", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("here where the server has it, and noted", SimulationScenario::noteWhereTheServerHasIt);
        dragNotedArrow(s, "drag it out again, running", "here no further than the server has it",
                ctx -> alongAxis(ctx) < 0.1);
        s.step("ask the server where it is", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("moved out along that axis on the server, and along nothing else", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    Vec3 stood = ctx.get(STOOD_AT);
                    int axis = ctx.get(AXIS);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream().map(sandbox -> sandbox.getEntity(body))
                            .filter(java.util.Objects::nonNull).anyMatch(entity -> {
                                Vec3 moved = entity.position().subtract(stood);
                                double along = axis == 0 ? moved.x : moved.z;
                                double across = axis == 0 ? moved.z : moved.x;
                                return along > 0.3 && Math.abs(moved.y) < 0.01 && Math.abs(across) < 0.01;
                            }));
                })
                .step("ask the server where it is now", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("here where the server has it, and noted", SimulationScenario::noteWhereTheServerHasIt)
                // E with the focus in the Game view: its gizmo turns, not the Scene's
                .key(GLFW.GLFW_KEY_E)
                .waitUntil("the rings instead, the Scene's gizmo as it was", ctx ->
                        EsUiTest.editor(ctx).gameView.gizmo().mode() == TransformGizmo.Mode.ROTATE
                                && sceneGizmo(ctx) == TransformGizmo.Mode.TRANSLATE);
        dragRing(s, "drag a quarter of the way round the ring about up", SimulationScenario::placed);
        s.step("ask the server which way it faces", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("turned on the server, where it stood", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = placed(ctx).getUUID();
                    Vec3 stood = ctx.get(STOOD_AT);
                    float faced = ctx.get(FACED);
                    return serverSays(ctx, () -> Sandboxes.all(server).stream().map(sandbox -> sandbox.getEntity(body))
                            .filter(java.util.Objects::nonNull).anyMatch(entity ->
                                    Math.abs(Mth.wrapDegrees(entity.getYRot() - faced)) > 45
                                            && entity.position().distanceTo(stood) < 0.01));
                })
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("the arrows back", ctx -> EsUiTest.editor(ctx).gameView.gizmo().mode()
                        == TransformGizmo.Mode.TRANSLATE)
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
                .waitUntil("nothing selected, nothing boxed, nothing of it in the Inspector", ctx ->
                        EsUiTest.editor(ctx).runtime.selectedEntity() == null && selectionPixels(ctx) == 0
                                && running(ctx) == null)
                .step("turn Select off, the field of view's effects back", ctx -> {
                    press(ctx, "#es_game_select");
                    ctx.mc().options.fovEffectScale().set(ctx.get(FOV_EFFECTS));
                })
                .check("off", ctx -> !selecting(ctx));

        // ---- a prefab dragged in from the Resources panel is put down where it is dropped, in the sandbox alone, and
        // selected, as Unreal's is; turned with the gizmo though a mover steers it; Delete takes the selected body out
        // again (doc 63 §11.12)
        s.step("remember the body Play placed", ctx -> ctx.put(FIRST_BODY, placed(ctx).getId()))
                .step("arm a drag of the moving prefab's file, as the Resources panel's own",
                        ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(MOVER)), "prefab"));
        EsUiTest.drag(s, "drag it onto the ground in the picture", ctx -> {
            var source = ElementBounds.of(element(ctx, EsUiTest.DRAG_SOURCE));
            return new float[]{source.centerX(), source.centerY()};
        }, ctx -> pictureXY(ctx, 0.5, 0.8));
        s.timeoutMs(10_000).waitUntil("a second body there, selected in the Runtime pane", ctx -> {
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
                    return first != null && Math.abs(dropped.getY() - first.getY()) < 0.01
                            && dropped.position().subtract(player.position()).dot(player.getLookAngle()) > 0
                            && Vec3.directionFromRotation(0f, dropped.getYRot()).dot(level) > 0.9;
                })
                .screenshot("a body dragged in")
                .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE).removeSelf())
                .waitUntil("its tree's root in the Inspector, in front", ctx -> running(ctx) != null
                        && running(ctx).object() == droppedRoot(ctx) && inFront(EsUiTest.editor(ctx).inspectorView))
                .step("note the History; hide the root here, as a script of its might", ctx -> {
                    ctx.put(HISTORY, historyMark(ctx));
                    droppedRoot(ctx).setVisible(false);
                })
                .waitUntil("the Inspector's Visible goes off with it", ctx -> !visibleRow(ctx).getValue())
                .step("click the Inspector's Visible", ctx -> {
                    var toggle = ElementBounds.of(visibleRow(ctx).toggle.toggleButton);
                    ctx.input().moveTo(toggle.centerX(), toggle.centerY());
                    ctx.input().mouseDown(toggle.centerX(), toggle.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(toggle.centerX(), toggle.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil("shown again on this client, by the Inspector", ctx -> droppedRoot(ctx).isVisible()
                        && visibleRow(ctx).getValue())
                .check("and nothing put on the document's History", ctx -> historyMark(ctx).equals(ctx.get(HISTORY)))
                .step("click its mover's row in the Runtime pane", ctx -> {
                    var row = ElementBounds.of(EsUiTest.editor(ctx).runtime.rowForTests(DebugHierarchyNode.of(
                            droppedMover(ctx), DebugHierarchyNode.Listing.EVERYTHING)));
                    ctx.input().moveTo(row.centerX(), row.centerY());
                    ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil("the Inspector on the object it is on, opened at its group", ctx -> running(ctx) != null
                        && running(ctx).object() == droppedRoot(ctx) && running(ctx).groupOf(droppedMover(ctx)) != null
                        && !running(ctx).groupOf(droppedMover(ctx)).isCollapse())
                .screenshot("the running world's object in the Inspector")
                .step("double-click its mover's row", ctx -> {
                    var row = ElementBounds.of(EsUiTest.editor(ctx).runtime.rowForTests(DebugHierarchyNode.of(
                            droppedMover(ctx), DebugHierarchyNode.Listing.EVERYTHING)));
                    for (int i = 0; i < 2; i++) {
                        ctx.input().moveTo(row.centerX(), row.centerY());
                        ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                        ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                    }
                })
                .waitUntil("its live tab, in front", ctx -> EsUiTest.editor(ctx).runtime.isShowingForTests(
                        ComponentAddress.of(droppedMover(ctx))))
                .step("note what the Inspector shows; drop the trees here, the pane to look before they are built", ctx -> {
                    ctx.put(BUILT, running(ctx).object());
                    ESLevelRuntime.reloadPrefabs(ctx.mc().level);
                    DebugHierarchyNode.nextPeriodForTests();
                })
                .timeoutMs(10_000).waitUntil("the Inspector on the root built anew, its mover's row selected again", ctx -> {
                    DebugHierarchyNode selected = EsUiTest.editor(ctx).runtime.selectedRow();
                    return running(ctx) != null && running(ctx).object() != ctx.get(BUILT)
                            && running(ctx).object() == droppedRoot(ctx) && selected != null
                            && selected.kind() == DebugHierarchyNode.Kind.COMPONENT
                            && selected.resolveComponent() == droppedMover(ctx);
                })
                .check("the live tab still in front", ctx -> EsUiTest.editor(ctx).runtime.isShowingForTests(
                        ComponentAddress.of(droppedMover(ctx))))
                .step("note the body; show the server's copy", ctx -> {
                    ctx.put(BODY, dropped(ctx).getUUID());
                    runtimeCopy(ctx).setValue(RuntimeCopy.SERVER, true);
                })
                .waitUntil("the server's copy in the Inspector, in front: one of its own, of the same object", ctx -> {
                    RuntimeObjectInspector shown = running(ctx);
                    return shown != null && shown.copy() == RuntimeCopy.SERVER && shown.object() != droppedRoot(ctx)
                            && shown.object().uuid().equals(droppedRoot(ctx).uuid())
                            && inFront(EsUiTest.editor(ctx).inspectorView);
                })
                .server("hide the root on the server alone", sc -> serverRoot(sc.server(), sc.get(BODY)).setVisible(false))
                .waitUntil("the Inspector's Visible goes off with the server's, this client's still shown", ctx ->
                        !visibleRow(ctx).getValue() && droppedRoot(ctx).isVisible())
                // ⚠️ opened at the mover, the object's own rows are scrolled out of view
                .step("scroll the Inspector to its top", ctx -> EsUiTest.editor(ctx).inspectorView.inspector.scrollerView
                        .verticalScroller.setNormalizedValue(0))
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
                .check("nothing put on the document's History", ctx -> historyMark(ctx).equals(ctx.get(HISTORY)))
                .waitUntil("the mover's group opened in it", ctx -> serverMoverSwitch(ctx) != null)
                .screenshot("the server's copy in the Inspector")
                .step("click the server's mover's switch", ctx -> clickBox(ctx, serverMoverSwitch(ctx)))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("its mover stopped on the server", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> !serverRoot(server, body)
                            .getComponent(CharacterMovementComponent.class).isActive());
                })
                .waitUntil("the switch shows it off", ctx -> !serverMoverSwitch(ctx).getValue())
                .step("click it again", ctx -> clickBox(ctx, serverMoverSwitch(ctx)))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("its mover going again", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> serverRoot(server, body)
                            .getComponent(CharacterMovementComponent.class).isActive());
                })
                .check("a plain field of the server's mover in its group, not yet 0.75",
                        ctx -> serverMoverField(ctx, "eventSchedulingMinDelay") != null
                                && serverMoverField(ctx, "eventSchedulingMinDelay").getValue().floatValue() != 0.75f)
                .step("type 0.75 into it", ctx -> serverMoverField(ctx, "eventSchedulingMinDelay").textField
                        .setText("0.75", true))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server's mover has it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    UUID body = ctx.get(BODY);
                    return serverSays(ctx, () -> serverRoot(server, body)
                            .getComponent(CharacterMovementComponent.class).eventSchedulingMinDelay() == 0.75f);
                })
                .waitUntil("and the copy the server sends back says so", ctx ->
                        serverMoverField(ctx, "eventSchedulingMinDelay").getValue().floatValue() == 0.75f)
                .check("a number in a group the mover builds by hand greyed: the server could not set it", ctx ->
                        serverMoverField(ctx, "maxSpeed") != null
                                && !serverMoverField(ctx, "maxSpeed").inlineContainer.isActive()
                                && serverMoverField(ctx, "eventSchedulingMinDelay").inlineContainer.isActive())
                .step("an edit to an object the server no longer has, as one sent just as it went", ctx ->
                        PacketDistributor.sendToServer(new SimulationPayloads.Edit(
                                new ObjectAddress(-1, ESMount.BODY, UUID.randomUUID()), Optional.empty(),
                                List.of(ServerCopies.VISIBLE), new CompoundTag(), SimulationState.nextEdit())))
                .server("hide the root on the server again", sc -> serverRoot(sc.server(), sc.get(BODY)).setVisible(false))
                .waitUntil("its copies still come: the Inspector's Visible goes off", ctx -> !visibleRow(ctx).getValue())
                .server("show it again", sc -> serverRoot(sc.server(), sc.get(BODY)).setVisible(true))
                .waitUntil("and on", ctx -> visibleRow(ctx).getValue())
                .step("this client's copy again", ctx -> runtimeCopy(ctx).setValue(RuntimeCopy.CLIENT, true))
                .waitUntil("the Inspector on the live root again", ctx -> running(ctx) != null
                        && running(ctx).copy() == RuntimeCopy.CLIENT && running(ctx).object() == droppedRoot(ctx))
                .step("ask the server", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("and the server sends its copy no more", ctx -> {
                    UUID player = ctx.mc().player.getUUID();
                    return serverSays(ctx, () -> ServerCopies.watchedBy(player) == null);
                })
                .step("note what the Inspector shows", ctx -> ctx.put(BUILT, running(ctx).object()));
        s.server("reload the sandbox, as a save does", sc -> Simulations.reload(sc.player()));
        // ⚠️ the selected row goes with the old tree only if the pane looks between the two: then it is picked again
        s.timeoutMs(10_000).waitUntil("the Inspector on the root built anew, a row of it selected", ctx -> {
                    DebugHierarchyNode selected = EsUiTest.editor(ctx).runtime.selectedRow();
                    return running(ctx) != null && running(ctx).object() != ctx.get(BUILT)
                            && running(ctx).object() == droppedRoot(ctx)
                            && selected != null && selected.resolveObject() == droppedRoot(ctx);
                })
                // ⚠️ its mover writes the facing it keeps over the body every tick: one given to the body alone is gone
                // the tick after
                .step("turn Select on", ctx -> press(ctx, "#es_game_select"))
                .waitUntil("on, the dropped body's arrows drawn", ctx -> selecting(ctx) && gizmoRed(ctx) > 20)
                .step("note where both bodies stand; the pointer off in a corner", ctx -> {
                    ctx.put(DROPPED_AT, dropped(ctx).position());
                    ctx.put(FIRST_AT, placed(ctx).position());
                    float[] corner = pictureXY(ctx, 0.02, 0.98);
                    ctx.input().moveTo(corner[0], corner[1]);
                })
                // ⚠️ with no frame drawn since the pointer was in the corner: the press is where it is pressed
                .step("press on the dropped body's longer level arrow, well out along it", ctx -> {
                    float[] arrow = EsUiTest.editor(ctx).gameView.arrowForTests(
                            arrowLength(ctx, 0) >= arrowLength(ctx, 2) ? 0 : 2, 0.7);
                    ctx.put(GRABBED, arrow);
                    ctx.input().mouseDown(arrow[0], arrow[1], Keys.MOUSE_LEFT);
                })
                .waitUntil("held", ctx -> EsUiTest.editor(ctx).gameView.gizmo().isDragging())
                .step("drag it out along itself", ctx -> dragAlongGrabbed(ctx, 30))
                .waitUntil("out", ctx -> dropped(ctx).position().distanceTo(ctx.get(DROPPED_AT)) > 0.2)
                .step("select the first body in the Runtime pane, the button still down",
                        ctx -> EsUiTest.editor(ctx).runtime.select(placed(ctx)))
                .waitUntil("the drag over, the handles on the first body", ctx ->
                        EsUiTest.editor(ctx).runtime.selectedEntity() == placed(ctx)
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
                        return one != null && two != null && one.position().distanceTo(firstAt) < 0.01
                                && two.position().distanceTo(droppedAt) > 0.2;
                    }));
                })
                .step("select the dropped body again", ctx -> EsUiTest.editor(ctx).runtime.select(dropped(ctx)))
                .waitUntil("its arrows drawn", ctx -> EsUiTest.editor(ctx).runtime.selectedEntity() == dropped(ctx)
                        && gizmoRed(ctx) > 20)
                .step("note which way it faces", ctx -> ctx.put(FACED, dropped(ctx).getYRot()))
                .key(GLFW.GLFW_KEY_E)
                .waitUntil("its rings", ctx -> EsUiTest.editor(ctx).gameView.gizmo().mode() == TransformGizmo.Mode.ROTATE);
        dragRing(s, "drag a quarter of the way round its ring about up", SimulationScenario::dropped);
        s.step("ask the server which way it faces", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("turned on the server, and its mover facing so", SimulationScenario::moverTurned)
                .waitUntil("the server's time", ctx -> remember(ctx, STARTED_AT, serverTime(ctx)))
                .waitUntil("ten ticks on", ctx -> {
                    Long now = serverTime(ctx);
                    return now != null && now >= ctx.<Long>get(STARTED_AT) + 10;
                })
                .step("ask the server again", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("still turned: its mover kept the facing it was given", SimulationScenario::moverTurned)
                .key(GLFW.GLFW_KEY_W)
                .waitUntil("the arrows back", ctx -> EsUiTest.editor(ctx).gameView.gizmo().mode()
                        == TransformGizmo.Mode.TRANSLATE)
                .step("click its row in the Runtime pane", ctx -> clickRuntimeRow(ctx, dropped(ctx)))
                .key(GLFW.GLFW_KEY_DELETE)
                .timeoutMs(10_000).waitUntil("Delete takes it out, the first body left", ctx -> dropped(ctx) == null
                        && ctx.mc().level.getEntity(ctx.<Integer>get(FIRST_BODY)) != null)
                .waitUntil("and the Inspector lets go of it", ctx -> running(ctx) == null)
                .step("turn Select off", ctx -> press(ctx, "#es_game_select"))
                .check("off again", ctx -> !selecting(ctx));
        // an empty prefab is listed, selected and deleted as any (the user's new.esprefab looked as if it had not gone in)
        s.step("arm a drag of the empty prefab's file", ctx -> EsUiTest.armFileDrag(ctx,
                PrefabLoader.fileFor(ctx.get(EMPTY)), "prefab"));
        EsUiTest.drag(s, "drag it onto the ground", ctx -> {
            var source = ElementBounds.of(element(ctx, EsUiTest.DRAG_SOURCE));
            return new float[]{source.centerX(), source.centerY()};
        }, ctx -> pictureXY(ctx, 0.5, 0.8));
        s.timeoutMs(10_000).waitUntil("there, listed and selected in the Runtime pane, its root in the Inspector",
                        ctx -> {
                            Entity empty = carrying(ctx, EMPTY);
                            return empty != null && EsUiTest.editor(ctx).runtime.selectedEntity() == empty
                                    && EsUiTest.editor(ctx).runtime.showsRowForTests(runtimeRoot().entity(empty.getId()))
                                    && running(ctx) != null && "Empty".equals(running(ctx).object().name());
                        })
                .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE).removeSelf())
                .step("click its row", ctx -> clickRuntimeRow(ctx, carrying(ctx, EMPTY)))
                .key(GLFW.GLFW_KEY_DELETE)
                .timeoutMs(10_000).waitUntil("Delete takes it out", ctx -> carrying(ctx, EMPTY) == null);

        // ---- played inside the Game view: clicked into, the game has the mouse and the keyboard; Esc gives them back
        s.step("the window has the focus, as under a player's hand", ctx -> {
            ctx.put(WINDOW_ACTIVE, ctx.mc().isWindowActive());
            ctx.mc().setWindowActive(true);
        }).step("listen to what the game hears", ctx -> {
            int[] heard = new int[2];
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
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, InputEvent.Key.class, keys);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, InputEvent.InteractionKeyMappingTriggered.class,
                    attacks);
            ctx.put(LISTENERS, List.of(keys, attacks));
        }).step("click into the picture", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input: the mouse grabbed, ES's input on", ctx -> GameViewInput.captured()
                        && ctx.mc().mouseHandler.isMouseGrabbed() && ClientKeyEdges.gameHasInput())
                .check("the editor still up, on the Game view", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && onGameView(ctx))
                .check("the click that took the input attacked nothing", ctx -> ctx.<int[]>get(HEARD)[1] == 0)
                .step("hold W", ctx -> {
                    ctx.put(STOOD, ctx.mc().player.position());
                    ctx.input().keyDown(GLFW.GLFW_KEY_W, 0);
                })
                .check("forward reads as down, though the editor's screen is up",
                        ctx -> ctx.mc().options.keyUp.isDown())
                .check("and the game heard it go down, as with no screen up — ES's edges too",
                        ctx -> ctx.<int[]>get(HEARD)[0] == 1)
                .timeoutMs(10_000).waitUntil("the spectator flies forward",
                        ctx -> ctx.mc().player.position().distanceTo(ctx.get(STOOD)) > 1.5)
                .step("click", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("it attacks, past the cooldown a screen puts on every tick",
                        ctx -> ctx.<int[]>get(HEARD)[1] > 0)
                .step("move the mouse", ctx -> {
                    ctx.put(YAW, ctx.mc().player.getYRot());
                    ((MouseHandlerAccessor) ctx.mc().mouseHandler).entitystudio$setAccumulatedDX(400);
                })
                .waitUntil("the view turns with it", ctx -> Math.abs(ctx.mc().player.getYRot() - ctx.<Float>get(YAW)) > 5)
                .screenshot("playing in the Game view")
                .step("press Esc, W still held", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_ESCAPE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ESCAPE, 0);
                })
                .waitUntil("the input given back, the editor still up on the Game view", ctx -> !GameViewInput.captured()
                        && !ctx.mc().mouseHandler.isMouseGrabbed() && !ClientKeyEdges.gameHasInput()
                        && sameEditorBack(ctx, "Wearable Edited") && onGameView(ctx))
                .step("click back into the picture", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has it again", ctx -> GameViewInput.captured())
                .check("W came up when the input was given back", ctx -> !ctx.mc().options.keyUp.isDown())
                .step("let go of W, and leave the window", ctx -> {
                    ctx.input().keyUp(GLFW.GLFW_KEY_W, 0);
                    ctx.mc().setWindowActive(false);
                })
                .waitUntil("leaving the window gives the input back", ctx -> !GameViewInput.captured())
                .step("back in the window, and into the picture once more", ctx -> {
                    ctx.mc().setWindowActive(true);
                    press(ctx, "#" + GameView.ID + "_frame");
                })
                .waitUntil("the game has it once more", ctx -> GameViewInput.captured())
                // the simulation's keys stay the editor's while the game has the rest, as Unreal's F8 ejects mid-play
                .key(GLFW.GLFW_KEY_F8)
                .waitUntil("F8 while playing: the input given back, Select on", ctx -> !GameViewInput.captured()
                        && selecting(ctx) && !ctx.mc().mouseHandler.isMouseGrabbed())
                .step("Select off, and into the picture again", ctx -> {
                    press(ctx, "#es_game_select");
                    press(ctx, "#" + GameView.ID + "_frame");
                })
                .waitUntil("the game has it again, Select off", ctx -> GameViewInput.captured() && !selecting(ctx))
                // Unreal's Pause, Frame Skip and Resume (doc 63 §11.10), on its Pause key. ⚠️ The server's time, not this
                // client's: the server sends its time each second even frozen, putting right a client a tick apart
                .key(GLFW.GLFW_KEY_PAUSE)
                .waitUntil("Pause while playing: the world frozen, the input given back, Resume and Frame Skip shown",
                        ctx -> ClientSimulation.paused() && !GameViewInput.captured() && displayed(ctx, "#es_game_resume")
                                && displayed(ctx, "#es_game_step") && !displayed(ctx, "#es_game_pause"))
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
                .check("and no more, still paused", ctx -> ctx.<Long>get(LATER) == ctx.<Long>get(STARTED_AT) + 1
                        && ClientSimulation.paused())
                // Resume with the game hidden behind the Scene: it goes on, and takes no input it cannot be seen with
                .step("the Scene in front, as its tab does", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).sceneView))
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
                .waitUntil("paused again, the input given back", ctx -> ClientSimulation.paused() && !GameViewInput.captured())
                .key(GLFW.GLFW_KEY_PAUSE)
                .waitUntil("Resume in front of it: the world goes on, and the play the pause stopped is taken up again",
                        ctx -> !ClientSimulation.paused() && GameViewInput.captured() && displayed(ctx, "#es_game_pause"))
                .step("stop listening", ctx -> unlisten(ctx))
                // the way a real keyboard and mouse reach a screen: the game's screen events, which the synthetic input
                // above goes around
                .step("press W as the game's keyboard hands it to a screen", ctx -> ctx.put(TAKEN,
                        ClientHooks.onScreenKeyPressedPre(ctx.mc().screen, GLFW.GLFW_KEY_W,
                                Keys.scanCodeOf(GLFW.GLFW_KEY_W), 0)))
                .check("taken before the editor sees it, and down in the game",
                        ctx -> Boolean.TRUE.equals(ctx.get(TAKEN)) && ctx.mc().options.keyUp.isDown())
                .step("and let it go", ctx -> ctx.put(TAKEN, ClientHooks.onScreenKeyReleasedPre(ctx.mc().screen,
                        GLFW.GLFW_KEY_W, Keys.scanCodeOf(GLFW.GLFW_KEY_W), 0)))
                .check("taken, and up", ctx -> Boolean.TRUE.equals(ctx.get(TAKEN)) && !ctx.mc().options.keyUp.isDown())
                .step("press the right button the same way, wherever the hidden cursor is", ctx -> ctx.put(TAKEN,
                        ClientHooks.onScreenMouseClickedPre(ctx.mc().screen, -5000, -5000, GLFW.GLFW_MOUSE_BUTTON_RIGHT)))
                .check("taken, and use is down", ctx -> Boolean.TRUE.equals(ctx.get(TAKEN))
                        && ctx.mc().options.keyUse.isDown())
                .step("and let it go", ctx -> ClientHooks.onScreenMouseReleasedPre(ctx.mc().screen, -5000, -5000,
                        GLFW.GLFW_MOUSE_BUTTON_RIGHT))
                // a screen of the game's own over the editor while it is played in: the chat
                .step("open the chat", ctx -> ctx.mc().setScreen(new ChatScreen("")))
                .waitUntil("the input given back, the editor put away, the chat up", ctx -> !GameViewInput.captured()
                        && ESEditor.current() == null && ctx.mc().screen instanceof ChatScreen)
                .step("close it", ctx -> ctx.mc().setScreen(null))
                .waitUntil("the same editor back on the Game view", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && onGameView(ctx))
                // any LDLib2 screen but the editor's own: a block's, say
                .step("open another LDLib2 screen over it", ctx -> ctx.mc().setScreen(new ModularUIScreen(
                        new ModularUI(UI.of(new UIElement())), Component.empty())))
                .waitUntil("the editor put away, not closed under it", ctx -> ESEditor.current() == null
                        && ctx.mc().screen instanceof ModularUIScreen other
                        && other.modularUI.ui.rootElement != ctx.<ESEditor>get(EDITOR).getWindow())
                .step("close that", ctx -> ctx.mc().setScreen(null))
                .waitUntil("the same editor back again", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && onGameView(ctx))
                // a portal the client player stands in closes whatever screen is up: none starts in a sandbox
                .step("stand in a portal, as the client sees it", ctx -> ctx.mc().player.setAsInsidePortal(
                        (Portal) Blocks.NETHER_PORTAL, ctx.mc().player.blockPosition()))
                .check("no portal process on the client", ctx -> ctx.mc().player.portalProcess == null)
                .step("into the picture once more", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input", ctx -> GameViewInput.captured());
        // paused by anyone, the input is the editor's, as Unreal's pause gives it back; let go by anyone else, the world
        // goes on without taking it — only this client's Resume takes up a play again
        s.server("freeze the world, as a breakpoint does", sc -> sc.server().tickRateManager().setFrozen(true));
        s.waitUntil("a freeze from elsewhere gives the input back too", ctx -> ClientSimulation.paused()
                        && !GameViewInput.captured())
                .server("let it go from elsewhere, as another's Resume or /tick unfreeze does",
                        sc -> sc.server().tickRateManager().setFrozen(false))
                .waitUntil("the world goes on", ctx -> !ClientSimulation.paused())
                .step("note the moment", ctx -> ctx.put(SINCE, System.nanoTime()))
                .waitUntil("a few ticks on", ctx -> millisSince(ctx) > 200)
                .check("and takes nobody's input: the Resume was not this client's", ctx -> !GameViewInput.captured())
                .step("into the picture again", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input again", ctx -> GameViewInput.captured())
                .step("the placed body selected in the Runtime pane", ctx -> EsUiTest.editor(ctx).runtime.select(placed(ctx)))
                .waitUntil("its root in the Inspector", ctx -> running(ctx) != null);
        // stopped by the server while the editor shows the game, and has the input: the trip's terrain screen must not
        // close it, and the input comes back
        EsUiTest.esCommand(s, "sim stop");
        backHome(s, "stopped by the command");
        s.waitUntil("the same editor there, on the Scene, the input given back", ctx -> sameEditorBack(ctx,
                        "Wearable Edited") && onSceneView(ctx) && !GameViewInput.captured())
                .check("seen as they had it again", ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .check("the Hierarchy and the Inspector back in front", ctx -> inFront(EsUiTest.editor(ctx).hierarchyView)
                        && inFront(EsUiTest.editor(ctx).inspectorView))
                // ⚠️ a stop the server makes takes the bodies away a tick before it says so: the Inspector let go of them
                // first is owed back all the same
                .check("the document's root back in the Inspector", ctx -> EsUiTest.editor(ctx).inspectorView.inspector
                        .getInspectedConfigurable() instanceof ESObjectInspector shown
                        && shown.object() == EsUiTest.editor(ctx).prefabRoot())
                .waitUntil("the live tab closed with its body", ctx -> !EsUiTest.editor(ctx).runtime.hasTabs())
                .step("the window's focus as it was", ctx -> ctx.mc().setWindowActive(ctx.get(WINDOW_ACTIVE)))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000).waitUntil("no sandbox is left", ctx -> {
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
                .check("remembered for every prefab",
                        ctx -> "world".equals(EditorPrefs.compound(STAGE_PREF).getString("last")))
                .step("bring the Game view forward, as its tab does", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .step("move the pointer off the bar, and its tooltip with it", ctx -> ctx.input().moveTo(40, 300))
                .waitUntil("its bar shows what Play starts, and nothing to pause", ctx -> mode(ctx).isDisplayed()
                        && stage(ctx).getValue() == SimulationStage.WORLD && mode(ctx).getValue() == SimulationMode.PLACE_LIVING
                        && !displayed(ctx, "#es_game_pause") && !displayed(ctx, "#es_game_resume")
                        && !displayed(ctx, "#es_game_step"))
                .screenshot("what Play starts, on the Game view's bar")
                .step("press Play on it", ctx -> press(ctx, "#es_game_play"));
        s.timeoutMs(30_000).waitUntil("in a copy of the world", ctx -> inSandbox(ctx))
                .waitUntil("where they stood", ctx -> ctx.mc().player.position().distanceTo(ctx.get(HOME)) < 0.5)
                .waitUntil("the world's gold beside them",
                        ctx -> ctx.mc().level.getBlockState(ctx.get(MARKER)).is(Blocks.GOLD_BLOCK))
                .waitUntil("and the placed body in front of them", ctx -> placed(ctx) != null
                        && placed(ctx).distanceTo(ctx.mc().player) > 4)
                .timeoutMs(30_000).waitUntil("the editor back on the Game view", ctx -> sameEditorBack(ctx,
                        "Wearable Edited") && onGameView(ctx))
                .screenshot("a copy of the world")
                .step("into the picture, the window's focus taken", ctx -> {
                    ctx.mc().setWindowActive(true);
                    press(ctx, "#" + GameView.ID + "_frame");
                })
                .waitUntil("the game has the input", ctx -> GameViewInput.captured())
                // the simulation's keys while playing in the view: the editor's, not the game's
                .key(GLFW.GLFW_KEY_ENTER, GLFW.GLFW_MOD_ALT)
                .waitUntil("Alt+Enter while playing: the input given back, the editor put away for Fullscreen",
                        ctx -> !GameViewInput.captured() && ESEditor.current() == null)
                .step(SCREENLESS_RELEASE, ctx -> keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE))
                .step("Alt+Enter in the game", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_ALT, 0);
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_PRESS);
                    keyboard(ctx, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_RELEASE);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_ALT, 0);
                })
                .waitUntil("the same editor back on the Game view", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && onGameView(ctx))
                .step("into the picture again", ctx -> press(ctx, "#" + GameView.ID + "_frame"))
                .waitUntil("the game has the input again", ctx -> GameViewInput.captured())
                .key(GLFW.GLFW_KEY_P, GLFW.GLFW_MOD_ALT);
        backHome(s, "stopped with the play key while playing in the view");
        s.waitUntil("the same editor is back once more, on the Scene, the input given back", ctx -> sameEditorBack(ctx,
                        "Wearable Edited") && onSceneView(ctx) && !GameViewInput.captured())
                .step("the window's focus as it was again", ctx -> ctx.mc().setWindowActive(ctx.get(WINDOW_ACTIVE)))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000).waitUntil("no sandbox is left on the server", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });

        // ---- 4. an editor taken down with a live tab open lets go of it: a state tree's holds the server's recording
        // for it, breakpoints and all. Last: the editor is gone after it
        s.step("press Play once more", ctx -> press(ctx, "#es_simulation_play"));
        s.timeoutMs(30_000).waitUntil("in a sandbox again, the body in it", ctx -> inSandbox(ctx) && controls(ctx) != null)
                .timeoutMs(30_000).waitUntil("the editor back on the Game view", ctx -> sameEditorBack(ctx,
                        "Wearable Edited") && onGameView(ctx))
                .step("open the body's controls in a live tab",
                        ctx -> EsUiTest.editor(ctx).runtime.openForTests(controls(ctx)))
                .check("open", ctx -> ctx.<ESEditor>get(EDITOR).runtime.hasTabs())
                .step("the game takes the editor's screen down, not putting it away", ctx -> ctx.mc().setScreen(null))
                .waitUntil("the editor gone, and its live tab let go of", ctx -> ESEditor.current() == null
                        && !ctx.<ESEditor>get(EDITOR).runtime.hasTabs())
                // stopped while a breakpoint holds the world: it goes on at once, as a new simulation starts running
                .server("a breakpoint freezes the world", sc -> sc.server().tickRateManager().setFrozen(true))
                // with no editor to go back to, the pause menu offers only the way out
                .step("open the pause menu", ctx -> ctx.mc().setScreen(new PauseScreen(true)))
                .waitUntil("it offers Stop Simulation, and no Back to Editor", ctx -> pauseButton(ctx, STOP) != null
                        && pauseButton(ctx, BACK) == null)
                .step("stop", ctx -> pauseButton(ctx, STOP).onPress());
        backHome(s, "stopped from the pause menu, the editor gone");
        s.check("seen as they had it, the editor gone or not",
                        ctx -> ctx.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT)
                .step("ask the server whether the world goes on", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000).waitUntil("it does: frozen during the simulation, not before it", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> !server.tickRateManager().isFrozen());
                })
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000).waitUntil("no sandbox is left", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });

        // ---- 5. a world an operator froze before the simulation stays frozen after it, where a pause is let go; and
        // what arrives in a frozen world is built and drawn, standing still with it. By the commands: the editor is gone
        s.server("freeze the world first, as an operator's /tick freeze does",
                sc -> sc.server().tickRateManager().setFrozen(true));
        s.server("start a simulation by the command", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es sim start " + sc.<ResourceLocation>get(PREFAB) + " place_living flat"));
        s.timeoutMs(30_000).waitUntil("in a sandbox, the world frozen", ctx -> inSandbox(ctx) && ClientSimulation.paused())
                .waitUntil("the body placed in it built all the same, though it never ticks: as Unreal's client begins "
                        + "what arrives while paused", ctx -> controls(ctx) != null)
                .check("advanced by nothing a frame, frozen with the world; the player, whom a freeze does not stop, is",
                        ctx -> ESFrameDriver.deltaFor(placed(ctx)) == 0f && ESFrameDriver.deltaFor(ctx.mc().player) > 0f)
                .step("note the world's clock", ctx -> {
                    ctx.put(CLOCK, FrameTime.worldSeconds());
                    ctx.put(SINCE, System.nanoTime());
                })
                .waitUntil("a quarter of a second on", ctx -> millisSince(ctx) > 250)
                .check("it stands still", ctx -> FrameTime.worldSeconds() == ctx.<Double>get(CLOCK));
        // a prefab saved while frozen: the sandbox reloaded, every tree dropped, and nothing ticks to build them again
        s.step("note the body's controls", ctx -> ctx.put(BUILT, controls(ctx)));
        s.server("reload the sandbox, as a save does", sc -> Simulations.reload(sc.player()));
        s.timeoutMs(10_000).waitUntil("its trees built again all the same, the world frozen still", ctx ->
                controls(ctx) != null && controls(ctx) != ctx.get(BUILT) && ClientSimulation.paused());
        // ⚠️ a frozen world purges no tickets, and a chunk asked for on the server thread leaves one: a sandbox closed
        // then must drain itself as stopServer drains a level, not wait out its timeout (10 s)
        s.server("ask the sandbox for a chunk", sc -> Sandboxes.all(sc.server()).forEach(sandbox -> sandbox.getChunk(20, 20)));
        EsUiTest.esCommand(s, "sim stop");
        backHome(s, "stopped by the command, frozen");
        s.step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000).waitUntil("frozen, the sandbox is still gone well within its timeout, and the world "
                        + "frozen still, as it was before", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty() && server.tickRateManager().isFrozen());
                })
                .server("let it go on", sc -> sc.server().tickRateManager().setFrozen(false));
    }

    /** The editor put away for the trip back as it was, the document in it — not a new one built in its place. */
    private static boolean sameEditorBack(TestContext ctx, String rootName) {
        ESEditor editor = ESEditor.current();
        return editor != null && editor == ctx.get(EDITOR) && editor.prefabRoot() != null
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
        return key.location().getNamespace().equals("entitystudio") && key.location().getPath().startsWith("sim/");
    }

    private static boolean wears(TestContext ctx, ResourceLocation prefab) {
        return IESEntity.of(ctx.mc().player).esMounts().equals(
                List.of(new ESMount(Simulations.MOUNT_ID, prefab, ESMountFlags.REPLACE)));
    }

    @Nullable
    private static StudioLivingEntity placed(TestContext ctx) {
        ResourceLocation prefab = ctx.get(PREFAB);
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity living && IESEntity.of(living).esMounts().stream()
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
        return found.isEmpty() ? null : (Selector<SimulationMode>) found.getFirst().element();
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Selector<SimulationStage> stage(TestContext ctx) {
        var found = ctx.query().select("#es_simulation_stage").list();
        return found.isEmpty() ? null : (Selector<SimulationStage>) found.getFirst().element();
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
        if (screen != null && (action == GLFW.GLFW_RELEASE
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
            ctx.put(TIME_ASKED, server.submit(() -> server.getPlayerList().getPlayer(player).serverLevel().getGameTime()));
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
        return EsUiTest.editor(ctx).sceneView.sceneEditor.getTransformGizmo().getMode();
    }

    private static boolean displayed(TestContext ctx, String selector) {
        return element(ctx, selector).isDisplayed();
    }

    private static boolean selecting(TestContext ctx) {
        return ((Toggle) element(ctx, "#es_game_select")).isOn();
    }

    /** In the middle of {@code bar} across, and within it up and down. */
    private static boolean centredIn(TestContext ctx, String selector, UIElement bar) {
        var button = ElementBounds.of(element(ctx, selector));
        var around = ElementBounds.of(bar);
        return !button.isEmpty() && Math.abs(button.centerX() - around.centerX()) < 1
                && button.y() >= around.y() - 0.01f && button.bottom() <= around.bottom() + 0.01f;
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
            if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents text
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
        return (sky >> 16 & 0xFF) > (sky & 0xFF) && (sky >> 16 & 0xFF) > (sky >> 8 & 0xFF)
                && (grass >> 8 & 0xFF) > (grass & 0xFF) && (grass >> 8 & 0xFF) > (grass >> 16 & 0xFF);
    }

    private static boolean onGameView(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        return editor != null && editor.gameView.getViewContainer() != null
                && editor.gameView.getViewContainer().isViewSelected(editor.gameView);
    }

    private static boolean onSceneView(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        return editor != null && editor.sceneView.getViewContainer() != null
                && editor.sceneView.getViewContainer().isViewSelected(editor.sceneView);
    }

    private static boolean inFront(View view) {
        return view.getViewContainer() != null && view.getViewContainer().isViewSelected(view);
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
            PrefabInstance tree = mount.prefab().equals(ctx.get(PREFAB)) ? ESEntityRuntime.instance(body, mount.id())
                    : null;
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
     * left — worked out from the camera, the field of view option and the window, as the game's projection is.
     */
    private static double[] aimed(TestContext ctx) {
        var player = ctx.mc().player;
        AABB body = placed(ctx).getBoundingBox();
        Vec3 point = new Vec3(body.getCenter().x, body.minY + 0.7, body.getCenter().z);
        Vec3 forward = player.getViewVector(1f);
        Vec3 right = forward.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = right.cross(forward);
        Vec3 to = point.subtract(player.getEyePosition(1f));
        double depth = to.dot(forward);
        double tanHalf = Math.tan(Math.toRadians(ctx.mc().options.fov().get()) / 2);
        var window = ctx.mc().getWindow();
        double x = to.dot(right) / depth / (tanHalf * window.getWidth() / window.getHeight());
        double y = to.dot(up) / depth / tanHalf;
        return new double[]{(x + 1) / 2, (1 - y) / 2};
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
        UIElement frame = ctx.query().select("#" + GameView.ID + "_frame").list().getFirst().element();
        float aspect = GameFrame.width() / (float) GameFrame.height();
        float width = frame.getContentWidth();
        float height = width / aspect;
        if (height > frame.getContentHeight()) {
            height = frame.getContentHeight();
            width = height * aspect;
        }
        return new float[]{frame.getContentX() + (frame.getContentWidth() - width) / 2 + (float) (width * u),
                frame.getContentY() + (frame.getContentHeight() - height) / 2 + (float) (height * v)};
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
     * The noted arrow dragged 40 pixels out along itself, as {@link EsUiTest#drag} drags, {@code atOnce} asked in the
     * step the pointer gets there — before a tick could take the drag to the server and back.
     */
    private static void dragNotedArrow(ScenarioBuilder s, String label, String atOnce, Predicate<TestContext> check) {
        float[] start = new float[2];
        float[] end = new float[2];
        s.step(label + " :aim", ctx -> {
            // well out along the shaft: near the body the plane squares and the centre box crowd it
            float[] arrow = EsUiTest.editor(ctx).gameView.arrowForTests(ctx.get(AXIS), 0.7);
            start[0] = arrow[0];
            start[1] = arrow[1];
            end[0] = arrow[0] + arrow[2] * 40;
            end[1] = arrow[1] + arrow[3] * 40;
            ctx.input().moveTo(start[0], start[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
        s.step(label + " :out, " + atOnce, ctx -> {
            ctx.input().dragTo(end[0], end[1], Keys.MOUSE_LEFT);
            ctx.require(atOnce, check.test(ctx));
        });
        s.step(label + " :drop", ctx -> ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT));
    }

    /**
     * The floor's square dragged towards the horizon, then on into the sky, where the pointer meets the floor only behind
     * the eye — which had flung the body there. Frozen, so the body shows here at once.
     */
    private static void dragFloorIntoTheSky(ScenarioBuilder s) {
        float[] square = new float[2];
        String label = "drag the floor's square";
        s.step(label + " :aim", ctx -> {
            float[] at = EsUiTest.editor(ctx).gameView.pointForTests(TransformGizmo.PLANE_CENTRE, 0,
                    TransformGizmo.PLANE_CENTRE);
            square[0] = at[0];
            square[1] = at[1];
            ctx.put(STOOD_AT, placed(ctx).position());
            ctx.input().moveTo(square[0], square[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(square[0], square[1], Keys.MOUSE_LEFT))
                .waitUntil(label + " :held", ctx -> EsUiTest.editor(ctx).gameView.gizmo().isDragging());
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
        s.step(label + " :drop", ctx -> ctx.input().mouseUp(square[0] + 1, pictureXY(ctx, 0.5, 0.05)[1],
                Keys.MOUSE_LEFT));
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
     * A quarter of the way round the ring about up, grabbed on its near half — the only half drawn and grabbed — and off
     * where the other two rings cross it.
     */
    private static void dragRing(ScenarioBuilder s, String label, java.util.function.Function<TestContext, Entity> body) {
        double[] arc = new double[2];
        EsUiTest.drag(s, label, ctx -> {
            Vec3 toCamera = GameSelection.cameraAt().subtract(body.apply(ctx).position());
            double from = Math.toDegrees(Math.atan2(toCamera.z, toCamera.x)) - 45;
            double offAxis = Math.abs(Mth.wrapDegrees(from) % 90);
            arc[0] = offAxis < 15 || offAxis > 75 ? from + 20 : from;
            arc[1] = arc[0] + 90;
            return EsUiTest.editor(ctx).gameView.ringForTests(arc[0]);
        }, ctx -> EsUiTest.editor(ctx).gameView.ringForTests(arc[1]));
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
        boolean there = serverSays(ctx, () -> Sandboxes.all(server).stream().map(sandbox -> sandbox.getEntity(body))
                .filter(java.util.Objects::nonNull).anyMatch(entity -> entity.position().distanceTo(here) < 1e-3));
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
            if (IESEntity.of(entity).esMounts().stream().anyMatch(mount -> mount.prefab().equals(prefab))) {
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
                instanceof RuntimeObjectInspector running ? running : null;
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
        ESComponent mover = shown == null || shown.copy() != RuntimeCopy.SERVER ? null
                : shown.object().getComponent(CharacterMovementComponent.class);
        ConfiguratorGroup group = mover == null ? null : shown.groupOf(mover);
        return group == null || group.isCollapse() || group.getConfigurators().isEmpty()
                || !(group.getConfigurators().getFirst() instanceof BooleanConfigurator first) ? null : first;
    }

    /** The row of one of the server mover's number fields in the Inspector, by the field's name. */
    @Nullable
    private static NumberConfigurator serverMoverField(TestContext ctx, String field) {
        RuntimeObjectInspector shown = running(ctx);
        ESComponent mover = shown == null || shown.copy() != RuntimeCopy.SERVER ? null
                : shown.object().getComponent(CharacterMovementComponent.class);
        ConfiguratorGroup group = mover == null ? null : shown.groupOf(mover);
        return group == null ? null : numberRow(group, field);
    }

    @Nullable
    private static NumberConfigurator numberRow(UIElement at, String field) {
        if (at instanceof NumberConfigurator row && row.getSourceField() != null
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
        return java.util.Arrays.asList(history.getUndoStack().size(), history.getCurrentHistory());
    }

    /** A press and release on a body's row in the Runtime pane — what gives the pane the keyboard. */
    private static void clickRuntimeRow(TestContext ctx, Entity body) {
        var row = ElementBounds.of(EsUiTest.editor(ctx).runtime.rowForTests(runtimeRoot().entity(body.getId())));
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
        return serverSays(ctx, () -> Sandboxes.all(server).stream().map(sandbox -> sandbox.getEntity(body))
                .filter(java.util.Objects::nonNull).anyMatch(entity -> {
                    MovementComponent mover = ESEntityRuntime.drivingMover(entity);
                    return mover != null && Math.abs(Mth.wrapDegrees(entity.getYRot() - faced)) > 45
                            && Math.abs(Mth.wrapDegrees(mover.state().yaw - entity.getYRot())) < 1;
                }));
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
