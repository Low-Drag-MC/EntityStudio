package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneView;
import com.lowdragmc.entitystudio.gui.editor.simulation.GameView;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditPayloads;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A scene edited in a frozen edit level of its own (doc 65 §10.3): blocks and bounds on the History, the bounds'
 * handles, another background, saving and opening again, blocks kept from a world left, and scenes in several editors.
 */
@LDLRegisterClient(
        name = "es_scene_edit",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SceneEditScenario implements UIScenario {

    private static final ResourceLocation SCENE = ResourceLocation.fromNamespaceAndPath("es", "uitest_scene_edit");
    private static final String LEVEL = "es.scene_edit.level";
    private static final String PLACED_AT = "es.scene_edit.placed_at";
    private static final String HOME = "es.scene_edit.home";
    private static final String WENT_IN = "es.scene_edit.went_in";
    private static final String WATCHING_LEVELS = "es.scene_edit.watching_levels";
    private static final String FIRST_EDITOR = "es.scene_edit.first_editor";
    private static final String SECOND_EDITOR = "es.scene_edit.second_editor";
    private static final String FINISHED = "es.scene_edit.finished";
    private static final String SETTINGS = "es.scene_edit.settings";
    private static final String KEPT = "es.scene_edit.kept";
    private static final String AXIS = "es.scene_edit.axis";
    private static final String ENTRIES = "es.scene_edit.entries";
    /** The default bounds' top, which the bounds group moves and puts back. */
    private static final int DEFAULT_TOP = SceneSettings.DEFAULT.bounds().maxY();

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "scene")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("delete the scene this wrote", ctx -> {
            for (File file : new File[] {SceneLoader.fileFor(SCENE), badFile(), SceneRecovery.fileFor(keptKey())}) {
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
        s.teardownServer("out of any edit level", sc -> SceneEditing.close(sc.player()));
        EsUiTest.openEditor(s);

        s.step(
                        "remember where the player is",
                        ctx -> ctx.put(HOME, Minecraft.getInstance().level.dimension()))
                .step("a new scene, as File > New does", ctx -> EsUiTest.editor(ctx)
                        .loadProject(new ESSceneProject(), null))
                .waitUntil("in its edit level, the editor back on screen", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .waitUntilServer(
                        "the server put them in creative, in a frozen level",
                        sc -> sc.player().level() instanceof SandboxLevel level
                                && SceneEditing.editLevel(sc.player()) == level
                                && !level.tickRateManager().runsNormally()
                                && sc.player().isCreative())
                .check(
                        "frozen here too",
                        ctx -> Minecraft.getInstance().level.tickRateManager().isFrozen())
                .check(
                        "the Game view and the scene's settings in front",
                        ctx -> inFront(EsUiTest.editor(ctx).gameView) && inFront(session(ctx).view))
                .check(
                        "its settings view is the editor's, and no prefab's",
                        ctx -> count(EsUiTest.editor(ctx), SceneView.class) == 1
                                && EsUiTest.editor(ctx).prefabSession() == null)
                .check("unsaved: it has no file", ctx -> EsUiTest.editor(ctx).isCurrentProjectDirty())
                .waitUntil("Play there, and no stage to pick: a scene is simulated on itself", ctx -> {
                    var play = ctx.query().select("#es_game_play").list();
                    var stage = ctx.query().select("#es_simulation_stage").list();
                    return !play.isEmpty()
                            && play.getFirst().element().isDisplayed()
                            && !stage.isEmpty()
                            && !stage.getFirst().element().isDisplayed();
                })
                .screenshot("10_scene_editor")
                .screenshotElement("11_scene_view", "#" + SceneView.ID);

        s.group("a block placed is a step", g -> g.server("place planks in the bounds", sc -> {
                    BlockPos at = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 1, 0);
                    sc.put(PLACED_AT, at);
                    sc.player().level().setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState());
                })
                .waitUntil(
                        "the History has it",
                        ctx -> EsUiTest.editor(ctx).historyView.getCurrentHistory() != null
                                && EsUiTest.editor(ctx)
                                        .historyView
                                        .getCurrentHistory()
                                        .name()
                                        .getString()
                                        .contains(Blocks.OAK_PLANKS.getName().getString()))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntilServer("the planks are gone", sc -> sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .isAir())
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .waitUntilServer("the planks are back", sc -> sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .is(Blocks.OAK_PLANKS)));

        s.group("the bounds are on the History", g -> g.step("move the bounds' top up by 4", ctx -> {
                    BoundingBox was = session(ctx).project.settings().bounds();
                    session(ctx)
                            .changeBounds(
                                    new BoundingBox(
                                            was.minX(), was.minY(), was.minZ(), was.maxX(), was.maxY() + 4, was.maxZ()),
                                    "max_y");
                })
                .check("moved", ctx -> session(ctx).project.settings().bounds().maxY() == DEFAULT_TOP + 4)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("back", ctx -> session(ctx).project.settings().bounds().maxY() == DEFAULT_TOP)
                .step("bounds wider than saving can read", ctx -> {
                    BoundingBox was = session(ctx).project.settings().bounds();
                    session(ctx)
                            .changeBounds(
                                    new BoundingBox(
                                            was.minX(),
                                            was.minY(),
                                            was.minZ(),
                                            was.minX() + SceneSettings.MAX_WIDTH,
                                            was.maxY(),
                                            was.maxZ()),
                                    "max_x");
                })
                .check("refused", ctx -> session(ctx).project.settings().equals(SceneSettings.DEFAULT))
                .waitUntil("and said why", ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("ok", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .step("bounds above the build height", ctx -> {
                    BoundingBox was = session(ctx).project.settings().bounds();
                    session(ctx)
                            .changeBounds(
                                    new BoundingBox(was.minX(), was.minY(), was.minZ(), was.maxX(), 400, was.maxZ()),
                                    "max_y");
                })
                .check("refused too", ctx -> session(ctx).project.settings().equals(SceneSettings.DEFAULT))
                .waitUntil("and said why", ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("ok", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT));

        s.group("the bounds' handles: a face's dot sizes them, the move tool's arrows move them", g -> g.step(
                        "no tool, and the bounds framed in Edit Mode", ctx -> {
                            EsUiTest.editor(ctx).gizmoTools().setMode(TransformGizmo.Mode.NONE);
                            session(ctx).frameBounds();
                        })
                .timeoutMs(5_000)
                .waitUntil(
                        "framed, a dot on each face",
                        ctx -> EsUiTest.editor(ctx).gameView.isEditing()
                                && !FreeCamera.gliding()
                                && EsUiTest.editor(ctx).gameView.dotForTests(0, true) != null)
                .step("note the side most across the picture, and the History", ctx -> {
                    ctx.put(AXIS, across(ctx));
                    ctx.put(ENTRIES, undoCount(ctx));
                })
                .settleMs(200)
                .screenshot("12_bounds_handles"));
        gizmoDrag(
                s,
                "drag that side's far dot six blocks out",
                ctx -> dotTo(ctx, 6),
                "only drawn so far: the scene's bounds as they were",
                ctx -> bounds(ctx).equals(SceneSettings.DEFAULT.bounds())
                        && session(ctx).shownBounds().equals(grown(ctx.get(AXIS), 6)),
                false);
        s.waitUntil("let go: that face six blocks out, the rest of the box where it was", ctx -> bounds(ctx)
                        .equals(grown(ctx.get(AXIS), 6)))
                .check(
                        "one step of the History",
                        ctx -> undoCount(ctx) == ctx.<Integer>get(ENTRIES) + 1
                                && historyNamed(
                                        ctx,
                                        Component.translatable("es.scene.history.bounds")
                                                .getString()))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("back", ctx -> bounds(ctx).equals(SceneSettings.DEFAULT.bounds()));
        gizmoDrag(
                s,
                "drag it out again, and press the right button before letting go",
                ctx -> dotTo(ctx, 6),
                null,
                null,
                true);
        s.waitUntil(
                "put back: the bounds as they were, drawn so, and no step",
                ctx -> bounds(ctx).equals(SceneSettings.DEFAULT.bounds())
                        && session(ctx).shownBounds().equals(SceneSettings.DEFAULT.bounds())
                        && undoCount(ctx) == ctx.<Integer>get(ENTRIES));
        gizmoDrag(s, "drag it in past the near face", ctx -> dotTo(ctx, -36), null, null, false);
        s.waitUntil("a block thick at the near face, no less", ctx -> bounds(ctx)
                        .equals(thin(ctx.get(AXIS))))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("back", ctx -> bounds(ctx).equals(SceneSettings.DEFAULT.bounds()))
                .step("the move tool", ctx -> EsUiTest.editor(ctx).gizmoTools().setMode(TransformGizmo.Mode.TRANSLATE))
                .waitUntil(
                        "its arrows on the bounds",
                        ctx -> EsUiTest.editor(ctx).gameView.arrowForTests(ctx.get(AXIS), 0.7) != null);
        gizmoDrag(
                s,
                "drag that side's arrow six blocks on, as the box's middle goes on screen",
                ctx -> {
                    int axis = ctx.get(AXIS);
                    float[] arrow = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 0.7);
                    BoundingBox was = SceneSettings.DEFAULT.bounds();
                    Vec3 middle = was.getCenter().getCenter();
                    float[] from = EsUiTest.editor(ctx).gameView.toScreenForTests(middle);
                    float[] to =
                            EsUiTest.editor(ctx).gameView.toScreenForTests(middle.relative(axisDirection(axis), 6));
                    ctx.require(
                            "the arrow and the box's middle on screen", arrow != null && from != null && to != null);
                    return new float[] {arrow[0], arrow[1], arrow[0] + to[0] - from[0], arrow[1] + to[1] - from[1]};
                },
                null,
                null,
                false);
        // the arrow is grabbed off the middle, nearer the eye: six blocks there is a little more or less on screen
        s.waitUntil("the whole box moved along it by about six whole blocks, its size kept", ctx -> {
                    BoundingBox at = bounds(ctx);
                    BoundingBox was = SceneSettings.DEFAULT.bounds();
                    int axis = ctx.get(AXIS);
                    int by = axis == 0 ? at.minX() - was.minX() : at.minZ() - was.minZ();
                    return by >= 5 && by <= 7 && at.equals(was.moved(axis == 0 ? by : 0, 0, axis == 2 ? by : 0));
                })
                .check("one step of the History", ctx -> undoCount(ctx) == ctx.<Integer>get(ENTRIES) + 1)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("back", ctx -> bounds(ctx).equals(SceneSettings.DEFAULT.bounds()))
                .server("an armor stand in the bounds, off their middle", sc -> sc.player()
                        .level()
                        .addFreshEntity(
                                new ArmorStand(sc.player().level(), 8.5, SceneBackground.FLAT_SURFACE_Y + 1, 8.5)))
                .waitUntil("here too", ctx -> stand() != null)
                .step(
                        "click it in the picture",
                        ctx -> clickAt(ctx, stand().getBoundingBox().getCenter()))
                .waitUntil("picked: no dots, the gizmo on it", SceneEditScenario::standPicked)
                .step(
                        "click the sky beside the bounds",
                        ctx -> clickAt(
                                ctx,
                                new Vec3(
                                        SceneSettings.DEFAULT.bounds().minX() - 12,
                                        SceneSettings.DEFAULT.bounds().maxY() + 6,
                                        0)))
                .waitUntil("nothing picked: the handles back on the bounds", SceneEditScenario::boundsHandled)
                .step(
                        "pick it again",
                        ctx -> clickAt(ctx, stand().getBoundingBox().getCenter()))
                .waitUntil("picked again", SceneEditScenario::standPicked)
                .step(
                        "the scene's settings forward, as their tab does",
                        ctx -> ESEditor.bringForward(session(ctx).view))
                .waitUntil("Frame the Bounds shown", ctx -> frameButton(ctx) != null)
                .step("press it, in the bounds' rows", ctx -> {
                    var at = ElementBounds.of(frameButton(ctx));
                    ctx.input().moveTo(at.centerX(), at.centerY());
                    ctx.input().mouseDown(at.centerX(), at.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at.centerX(), at.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil("the handles back on the bounds again", SceneEditScenario::boundsHandled)
                .step(
                        "undo the armor stand",
                        ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("gone", ctx -> stand() == null)
                .step("Edit Mode off", ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                .check("off", ctx -> !EsUiTest.editor(ctx).gameView.isEditing());

        s.group("another background: the level made again, the scene carried over", g -> g.step(
                        "remember the level",
                        ctx -> ctx.put(LEVEL, Minecraft.getInstance().level.dimension()))
                .step("the void instead", ctx -> session(ctx)
                        .changeBackground(new SceneBackground(SceneBackground.Kind.VOID)))
                .waitUntil("asked first", ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("yes", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil("in a new edit level, the editor back", ctx -> backInLevel(ctx, ctx.get(LEVEL)))
                .waitUntilServer("the planks came along", sc -> sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .is(Blocks.OAK_PLANKS))
                .waitUntilServer("on the void: nothing under the bounds' floor", sc -> sc.player()
                        .level()
                        .getBlockState(new BlockPos(0, SceneBackground.FLAT_SURFACE_Y - 2, 0))
                        .isAir())
                .check(
                        "the scene's background now",
                        ctx -> session(ctx).project.settings().background().kind() == SceneBackground.Kind.VOID)
                .server("glass on the planks", sc -> sc.player()
                        .level()
                        .setBlockAndUpdate(sc.<BlockPos>get(PLACED_AT).above(), Blocks.GLASS.defaultBlockState()))
                .waitUntil(
                        "the History has it, after its new start",
                        ctx -> EsUiTest.editor(ctx).historyView.getCurrentHistory() != null
                                && EsUiTest.editor(ctx)
                                        .historyView
                                        .getCurrentHistory()
                                        .name()
                                        .getString()
                                        .contains(Blocks.GLASS.getName().getString()))
                .step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntilServer("the first step after the new start undoes", sc -> sc.player()
                        .level()
                        .getBlockState(sc.<BlockPos>get(PLACED_AT).above())
                        .isAir()));

        s.group("saved, closed, opened again", g -> g.step("save it as a scene file", ctx -> {
                    var editor = EsUiTest.editor(ctx);
                    try {
                        ESSceneProject.TYPE.saveProjectToFile(editor.getCurrentProject(), SceneLoader.fileFor(SCENE));
                    } catch (Exception e) {
                        ctx.require("saved: " + e, false);
                    }
                })
                .waitUntil(
                        "the server knows it by its id now, as the Game view names it",
                        ctx -> SceneEditState.last().scene().equals(Optional.of(SCENE)))
                .check("the file has the planks", ctx -> {
                    CompoundTag file = SceneFile.read(SceneLoader.fileFor(SCENE));
                    if (file == null) {
                        return false;
                    }
                    SceneTerrain terrain = SceneTerrain.read(
                            SceneFile.terrain(file),
                            Minecraft.getInstance().level.registryAccess());
                    return terrain.blockAt(ctx.get(PLACED_AT)).is(Blocks.OAK_PLANKS)
                            && SceneFile.settings(file).background().kind() == SceneBackground.Kind.VOID;
                })
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil(
                        "home, the editor back",
                        ctx -> !SceneEditState.editing()
                                && Minecraft.getInstance().level.dimension().equals(ctx.get(HOME))
                                && ESEditor.current() != null)
                .check("its view gone", ctx -> count(EsUiTest.editor(ctx), SceneView.class) == 0)
                .step("open it again, as File > Open does", ctx -> {
                    File file = SceneLoader.fileFor(SCENE);
                    try {
                        EsUiTest.editor(ctx).loadProject(ESSceneProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("opened: " + e, false);
                    }
                })
                .waitUntil("in its edit level again", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .waitUntilServer("the planks are there", sc -> sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .is(Blocks.OAK_PLANKS))
                .check("and nothing is unsaved", ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty()));

        s.group("blocks kept from a world left: offered back, restored", g -> g.server(
                        "glass on the planks, unsaved", sc -> sc.player()
                                .level()
                                .setBlockAndUpdate(
                                        sc.<BlockPos>get(PLACED_AT).above(), Blocks.GLASS.defaultBlockState()))
                .waitUntil(
                        "the History has it",
                        ctx -> historyNamed(ctx, Blocks.GLASS.getName().getString()))
                .step(
                        "remember the settings",
                        ctx -> ctx.put(SETTINGS, session(ctx).project.settings()))
                .server(
                        "read the level as leaving the world keeps it",
                        sc -> sc.put(
                                KEPT,
                                SceneEditing.captureTerrain(
                                        sc.player(),
                                        sc.<SceneSettings>get(SETTINGS).bounds())))
                .step("close it unsaved", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && ESEditor.current() != null)
                .step("keep it, as the server does when the world is left", ctx -> {
                    SceneEditing.Captured kept = ctx.get(KEPT);
                    ctx.require(
                            "kept", SceneRecovery.write(keptKey(), ctx.get(SETTINGS), kept.terrain(), kept.objects()));
                })
                .step("open the scene again", ctx -> openScene(ctx))
                .waitUntil(
                        "asked whether to take them back",
                        ctx -> session(ctx) != null
                                && ctx.query().type(Dialog.class).count() > 0)
                .click("restore", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil("in its edit level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .waitUntilServer("the glass is back", sc -> sc.player()
                        .level()
                        .getBlockState(sc.<BlockPos>get(PLACED_AT).above())
                        .is(Blocks.GLASS))
                .check("and it is unsaved, as it was", ctx -> EsUiTest.editor(ctx)
                        .isCurrentProjectDirty())
                .check("still kept until it is saved", ctx -> SceneRecovery.exists(keptKey()))
                .step("save", ctx -> EsUiTest.editor(ctx).saveProject(null, false))
                .check(
                        "saved: nothing kept any more",
                        ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty() && !SceneRecovery.exists(keptKey())));

        s.group("blocks kept from a world left: discarded", g -> g.step(
                        "close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && ESEditor.current() != null)
                .step(
                        "keep nothing at all, as if the scene had been emptied",
                        ctx -> ctx.require(
                                "kept",
                                SceneRecovery.write(keptKey(), ctx.get(SETTINGS), new CompoundTag(), new ListTag())))
                .step("open the scene again", ctx -> openScene(ctx))
                .waitUntil(
                        "asked",
                        ctx -> session(ctx) != null
                                && ctx.query().type(Dialog.class).count() > 0)
                .click("discard", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT)
                .waitUntil("in its edit level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .waitUntilServer(
                        "made of its file: the planks and glass there",
                        sc -> sc.player()
                                        .level()
                                        .getBlockState(sc.get(PLACED_AT))
                                        .is(Blocks.OAK_PLANKS)
                                && sc.player()
                                        .level()
                                        .getBlockState(
                                                sc.<BlockPos>get(PLACED_AT).above())
                                        .is(Blocks.GLASS))
                .check(
                        "nothing kept, nothing unsaved",
                        ctx -> !SceneRecovery.exists(keptKey())
                                && !EsUiTest.editor(ctx).isCurrentProjectDirty()));

        s.group("another scene in its place: straight from one edit level to the next", g -> g.step(
                        "remember the level and the editor", ctx -> {
                            ctx.put(LEVEL, Minecraft.getInstance().level.dimension());
                            ctx.put(FIRST_EDITOR, EsUiTest.editor(ctx));
                        })
                .step("a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                .waitUntil(
                        "asked where to open it",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("in this editor", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT)
                .waitUntil(
                        "the new one in a level of its own",
                        ctx -> backInLevel(ctx, ctx.get(LEVEL))
                                && EsUiTest.editor(ctx).getCurrentProjectFile() == null)
                // a level closes once its chunks are drained, a few milliseconds a tick, or after ten seconds anyway
                // (Sandboxes): a chunk still being made when it closes keeps it till then
                .timeoutMs(15_000)
                .waitUntilServer(
                        "the way home still the one taken going in, the first level gone",
                        sc -> SceneEditing.snapshot(sc.player()) != null
                                && SceneEditing.snapshot(sc.player())
                                        .dimension()
                                        .equals(sc.get(HOME))
                                && sc.server().getLevel(sc.get(LEVEL)) == null));

        s.group("the saved one in another tab: waits for this one", g -> g.step(
                        "remember the level",
                        ctx -> ctx.put(LEVEL, Minecraft.getInstance().level.dimension()))
                .step("open the saved one", ctx -> {
                    File file = SceneLoader.fileFor(SCENE);
                    try {
                        EsUiTest.editor(ctx).loadProject(ESSceneProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("opened: " + e, false);
                    }
                })
                .waitUntil(
                        "asked where to open it",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("in a new editor", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil(
                        "a second editor shows it, saying another scene is being edited",
                        ctx -> ESEditor.current() != firstEditor(ctx)
                                && session(ctx) != null
                                && session(ctx).busy()
                                && ctx.query().type(Dialog.class).count() > 0)
                .check(
                        "the first still in its level, the player too",
                        ctx -> !session(ctx).inLevel()
                                && firstEditor(ctx).sceneSession().inLevel()
                                && Minecraft.getInstance().level.dimension().equals(ctx.get(LEVEL)))
                .click("ok", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .step("remember the second", ctx -> ctx.put(SECOND_EDITOR, ESEditor.current()))
                .step(
                        "blocks kept for it from a world left",
                        ctx -> ctx.require(
                                "kept",
                                SceneRecovery.write(keptKey(), ctx.get(SETTINGS), new CompoundTag(), new ListTag())))
                .step("save it away from its level", ctx -> secondEditor(ctx).saveProject(null, false))
                .check("the file has the old blocks only: still kept", ctx -> SceneRecovery.exists(keptKey()))
                .step("back to the first, and close its scene", ctx -> {
                    firstEditor(ctx).getWindow().showEditor(firstEditor(ctx));
                    firstEditor(ctx).closeCurrentProject(false, null);
                })
                .waitUntil(
                        "home, the first editor back",
                        ctx -> !SceneEditState.editing()
                                && Minecraft.getInstance().level.dimension().equals(ctx.get(HOME))
                                && ESEditor.current() == firstEditor(ctx))
                .step("to the second", ctx -> secondEditor(ctx).getWindow().showEditor(secondEditor(ctx)))
                .waitUntil(
                        "it can go in now",
                        ctx -> ESEditor.current() == secondEditor(ctx)
                                && !ctx.query()
                                        .select("#" + SceneView.ID + "_enter")
                                        .list()
                                        .isEmpty()
                                && ctx.query()
                                        .select("#" + SceneView.ID + "_enter")
                                        .list()
                                        .getFirst()
                                        .element()
                                        .isDisplayed())
                .settleMs(200)
                .screenshotElement("20_scene_view_away", "#" + SceneView.ID)
                .click(
                        "Edit in Its Level",
                        ctx -> ctx.query()
                                .select("#" + SceneView.ID + "_enter")
                                .list()
                                .getFirst()
                                .element(),
                        Keys.MOUSE_LEFT)
                .waitUntil(
                        "asked about the kept blocks first",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("discard", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT)
                .waitUntil("in its level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .waitUntilServer("the planks are there", sc -> sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .is(Blocks.OAK_PLANKS))
                .check("nothing kept any more", ctx -> !SceneRecovery.exists(keptKey())));

        s.group("a save that fails says so, and what waited on it does not go on", g -> g.step(
                        "save it to a file no scene can be, with something waiting", ctx -> {
                            ESEditor editor = EsUiTest.editor(ctx);
                            File file = SceneLoader.fileFor(SCENE);
                            try {
                                // where it opened from does not matter: the file it saves to is no scene's
                                editor.closeCurrentProject(false, null);
                                editor.loadProject(ESSceneProject.TYPE.loadProjectFromFile(file), badFile());
                            } catch (Exception e) {
                                ctx.require("opened: " + e, false);
                            }
                        })
                .waitUntil("in its level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .step("save", ctx -> EsUiTest.editor(ctx).saveProject(() -> ctx.put(FINISHED, true), true))
                .waitUntil(
                        "it says it failed",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .check("nothing written, nothing went on", ctx -> !badFile().exists() && ctx.get(FINISHED) == null)
                .click("ok", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .step("close it", ctx -> EsUiTest.editor(ctx).exit())
                .waitUntil(
                        "home again",
                        ctx -> !SceneEditState.editing()
                                && Minecraft.getInstance().level.dimension().equals(ctx.get(HOME))
                                && ESEditor.current() == firstEditor(ctx)));

        s.teardown("stop watching the levels loaded", SceneEditScenario::stopWatchingLevels);
        s.group("closed on its way in: straight back out", g -> g.step("open a new scene and close it at once", ctx -> {
                    // ⚠️ Watched as it loads, not looked at once a frame: in and straight out is over in 30–230 ms,
                    // less than one frame under load, and a red here was the frame that missed it (12-15)
                    AtomicBoolean wentIn = new AtomicBoolean();
                    Consumer<LevelEvent.Load> listener = event -> {
                        if (event.getLevel() instanceof ClientLevel level
                                && Sandboxes.is(level.dimension(), SandboxPurpose.SCENE_EDIT)) {
                            wentIn.set(true);
                        }
                    };
                    NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Load.class, listener);
                    ctx.put(WENT_IN, wentIn);
                    ctx.put(WATCHING_LEVELS, (Runnable) () -> NeoForge.EVENT_BUS.unregister(listener));
                    // held in a local: put away for the trip as soon as it opens, it is no longer the one on screen
                    ESEditor editor = EsUiTest.editor(ctx);
                    editor.loadProject(new ESSceneProject(), null);
                    editor.closeCurrentProject(false, null);
                })
                .waitUntil("it went in", ctx -> ctx.<AtomicBoolean>get(WENT_IN).get())
                .step("stop watching", SceneEditScenario::stopWatchingLevels)
                .waitUntil(
                        "and straight out: home, the editor back",
                        ctx -> !SceneEditState.editing()
                                && Minecraft.getInstance().level.dimension().equals(ctx.get(HOME))
                                && ESEditor.current() == firstEditor(ctx))
                .waitUntilServer(
                        "no edit level left",
                        sc -> !SceneEditing.isEditing(sc.player())
                                && Sandboxes.all(sc.server()).stream()
                                        .noneMatch(level ->
                                                level.purpose() == SandboxPurpose.SCENE_EDIT && !level.isClosing())));

        historyStartAndOtherLevels(s);
    }

    private static final String WORLD_PLANKS = "es.scene_edit.world_planks";
    private static final String LEFT_EDITOR = "es.scene_edit.left_editor";
    private static final String NEXT_EDITOR = "es.scene_edit.next_editor";
    private static final String LEFT_LEVEL = "es.scene_edit.left_level";

    /**
     * A History starts from the settings a scene takes on its way in (bounds round the player, kept ones restored), and
     * a step undoes only in the level it was made in.
     */
    private static void historyStartAndOtherLevels(ScenarioBuilder s) {
        s.group("started from the world: undone to its start, the bounds stay round where they stood", g -> g.step(
                        "File > New > Scene > From the Current World",
                        ctx -> EsUiTest.editor(ctx).loadProject(ESSceneProject.fromWorld(), null))
                .waitUntil("in a copy of the world", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .step("remember its settings and History", ctx -> {
                    ctx.put(SETTINGS, session(ctx).project.settings());
                    ctx.put(ENTRIES, undoCount(ctx));
                })
                .check(
                        "the bounds round the player, not the default; nothing on the History but its start",
                        ctx -> !bounds(ctx).equals(SceneSettings.DEFAULT.bounds())
                                && bounds(ctx)
                                        .isInside(Minecraft.getInstance().player.blockPosition())
                                && ctx.<Integer>get(ENTRIES) == 1)
                .server("planks above the player", sc -> {
                    BlockPos at = sc.player().blockPosition().above(3);
                    sc.put(WORLD_PLANKS, at);
                    sc.player().level().setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState());
                })
                .waitUntil("a step on the History", ctx -> ESEditor.current() != null && undoCount(ctx) == 2)
                .step(
                        "undo, to its start",
                        ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntilServer("the planks gone", sc -> !sc.player()
                        .level()
                        .getBlockState(sc.get(WORLD_PLANKS))
                        .is(Blocks.OAK_PLANKS))
                .check(
                        "at its start, its settings as they were: the bounds round where they stood",
                        ctx -> undoCount(ctx) == 1
                                && session(ctx).project.settings().equals(ctx.get(SETTINGS)))
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", SceneEditScenario::backHome));

        s.group("kept changes restored with higher bounds: undone to its start, the bounds stay", g -> g.step(
                        "keep changes for the scene, its bounds four blocks higher", ctx -> {
                            CompoundTag file = SceneFile.read(SceneLoader.fileFor(SCENE));
                            ctx.require("the scene's file is there", file != null);
                            SceneSettings was = SceneFile.settings(file);
                            BoundingBox box = was.bounds();
                            SceneSettings higher = was.withBounds(new BoundingBox(
                                    box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY() + 4, box.maxZ()));
                            ctx.put(SETTINGS, higher);
                            ctx.require(
                                    "kept", SceneRecovery.write(keptKey(), higher, new CompoundTag(), new ListTag()));
                        })
                .step("open the scene again", ctx -> openScene(ctx))
                .waitUntil(
                        "asked whether to take them back",
                        ctx -> session(ctx) != null
                                && ctx.query().type(Dialog.class).count() > 0)
                .click("restore", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil("in its edit level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .check(
                        "the higher bounds taken back; nothing on the History but its start",
                        ctx -> session(ctx).project.settings().equals(ctx.get(SETTINGS)) && undoCount(ctx) == 1)
                .server("planks in the bounds", sc -> sc.player()
                        .level()
                        .setBlockAndUpdate(sc.get(PLACED_AT), Blocks.OAK_PLANKS.defaultBlockState()))
                .waitUntil("a step on the History", ctx -> ESEditor.current() != null && undoCount(ctx) == 2)
                .step(
                        "undo, to its start",
                        ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntilServer("the planks gone", sc -> !sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .is(Blocks.OAK_PLANKS))
                .check(
                        "at its start, the higher bounds kept",
                        ctx -> undoCount(ctx) == 1
                                && session(ctx).project.settings().equals(ctx.get(SETTINGS)))
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", SceneEditScenario::backHome));

        s.group("a scene whose level went unclosed: its undo does nothing to the next scene's level", g -> g.step(
                        "a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                .waitUntil("in its edit level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .step("remember its editor", ctx -> ctx.put(LEFT_EDITOR, EsUiTest.editor(ctx)))
                .server("planks in the bounds", sc -> sc.player()
                        .level()
                        .setBlockAndUpdate(sc.get(PLACED_AT), Blocks.OAK_PLANKS.defaultBlockState()))
                .waitUntil(
                        "on its History",
                        ctx -> leftEditor(ctx).historyView.getUndoStack().size() == 2)
                .checkServer("its level's first step: id 1", sc -> SceneEditing.revision(sc.player()) == 1)
                .server(
                        "its level taken away under it, as leaving the world does",
                        sc -> SceneEditing.close(sc.player()))
                .waitUntil(
                        "home, the scene still open and out of its level, its step still on its History",
                        ctx -> backHome(ctx)
                                && ESEditor.current() == leftEditor(ctx)
                                && session(ctx) != null
                                && !session(ctx).isClosed()
                                && !session(ctx).inLevel()
                                && leftEditor(ctx).historyView.getUndoStack().size() == 2)
                .step("another new scene", ctx -> leftEditor(ctx).loadProject(new ESSceneProject(), null))
                .waitUntil(
                        "asked where to open it",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("in a new editor", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil(
                        "in a level of its own, in a second editor",
                        ctx -> ESEditor.current() != leftEditor(ctx) && backInLevel(ctx, ctx.get(HOME)))
                .step("remember the second", ctx -> ctx.put(NEXT_EDITOR, ESEditor.current()))
                .server("planks in its bounds too", sc -> sc.player()
                        .level()
                        .setBlockAndUpdate(sc.get(PLACED_AT), Blocks.OAK_PLANKS.defaultBlockState()))
                .waitUntil(
                        "on its History",
                        ctx -> nextEditor(ctx).historyView.getUndoStack().size() == 2)
                .checkServer("its level's first step: id 1 as well", sc -> SceneEditing.revision(sc.player()) == 1)
                .step("in the first scene's tab, undo", ctx -> {
                    leftEditor(ctx).getWindow().showEditor(leftEditor(ctx));
                    leftEditor(ctx).historyView.undo();
                })
                .check(
                        "its History went back a step",
                        ctx -> leftEditor(ctx).historyView.getUndoStack().size() == 1)
                .serverTicks(10)
                .checkServer(
                        "the second scene's planks still there: nothing undone in its level",
                        sc -> sc.player()
                                        .level()
                                        .getBlockState(sc.get(PLACED_AT))
                                        .is(Blocks.OAK_PLANKS)
                                && SceneEditing.revision(sc.player()) == 1)
                .step("in the second's tab, undo", ctx -> {
                    nextEditor(ctx).getWindow().showEditor(nextEditor(ctx));
                    nextEditor(ctx).historyView.undo();
                })
                .waitUntilServer("its own undo takes its step 1", sc -> !sc.player()
                        .level()
                        .getBlockState(sc.get(PLACED_AT))
                        .is(Blocks.OAK_PLANKS))
                .step("close both", ctx -> {
                    nextEditor(ctx).closeCurrentProject(false, null);
                    leftEditor(ctx).closeCurrentProject(false, null);
                })
                .waitUntil("home", SceneEditScenario::backHome)
                .step("leave the second editor", ctx -> nextEditor(ctx).exit())
                .waitUntil("the first on screen", ctx -> ESEditor.current() == leftEditor(ctx)));

        s.group("a step of the level being left, reaching the scene opened in its place: not that scene's", g -> g.step(
                        "a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                .waitUntil("in its edit level", ctx -> backInLevel(ctx, ctx.get(HOME)))
                .step("remember its level", ctx -> {
                    ctx.put(LEFT_LEVEL, session(ctx).levelId());
                    ctx.put(LEVEL, Minecraft.getInstance().level.dimension());
                })
                .check("it has an id", ctx -> ctx.get(LEFT_LEVEL) != null)
                .step("another scene in its place, then a step of the level left arriving", ctx -> {
                    ESEditor editor = EsUiTest.editor(ctx);
                    editor.closeCurrentProject(false, null);
                    editor.loadProject(new ESSceneProject(), null);
                    SceneEditState.step(placedPlanks(ctx.get(LEFT_LEVEL)));
                })
                .waitUntil("in a level of its own", ctx -> backInLevel(ctx, ctx.get(LEVEL)))
                .check("not on its History: only its start there", ctx -> undoCount(ctx) == 1)
                .step(
                        "a step of its own level arriving",
                        ctx -> SceneEditState.step(placedPlanks(session(ctx).levelId())))
                .waitUntil("on its History", ctx -> undoCount(ctx) == 2)
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", SceneEditScenario::backHome));
    }

    /** A step "Place Oak Planks" of the edit level {@code level}, as the server sends one. */
    private static SceneEditPayloads.Step placedPlanks(UUID level) {
        return new SceneEditPayloads.Step(
                level, 1, 1, "es.scene.history.place", Blocks.OAK_PLANKS.getDescriptionId(), "");
    }

    private static boolean backHome(TestContext ctx) {
        return !SceneEditState.editing()
                && Minecraft.getInstance().level.dimension().equals(ctx.get(HOME))
                && ESEditor.current() != null;
    }

    private static ESEditor leftEditor(TestContext ctx) {
        return ctx.get(LEFT_EDITOR);
    }

    private static ESEditor nextEditor(TestContext ctx) {
        return ctx.get(NEXT_EDITOR);
    }

    /** What the scene's blocks are kept under when the world is left with them unsaved. */
    private static String keptKey() {
        return SceneRecovery.keyOf(Optional.of(SCENE), UUID.randomUUID());
    }

    private static void openScene(TestContext ctx) {
        File file = SceneLoader.fileFor(SCENE);
        try {
            EsUiTest.editor(ctx).loadProject(ESSceneProject.TYPE.loadProjectFromFile(file), file);
        } catch (Exception e) {
            ctx.require("opened: " + e, false);
        }
    }

    private static boolean historyNamed(TestContext ctx, String name) {
        var current = EsUiTest.editor(ctx).historyView.getCurrentHistory();
        return current != null && current.name().getString().contains(name);
    }

    /** A click where {@code point} of the level is in the Game view's picture. */
    private static void clickAt(TestContext ctx, Vec3 point) {
        float[] at = EsUiTest.editor(ctx).gameView.toScreenForTests(point);
        ctx.require(point + " is on screen", at != null);
        ctx.input().moveTo(at[0], at[1]);
        ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
        ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
    }

    private static boolean standPicked(TestContext ctx) {
        return EsUiTest.editor(ctx).runtime.selectedEntity() == stand()
                && EsUiTest.editor(ctx).gameView.dotForTests(0, true) == null
                && EsUiTest.editor(ctx).gameView.gizmo().onBody();
    }

    private static boolean boundsHandled(TestContext ctx) {
        return EsUiTest.editor(ctx).runtime.selectedRow() == null
                && EsUiTest.editor(ctx).gameView.dotForTests(0, true) != null;
    }

    /** Frame the Bounds as drawn; null while it is not. */
    @Nullable
    private static UIElement frameButton(TestContext ctx) {
        var found = ctx.query().select("#" + SceneView.ID + "_frame").list();
        UIElement button = found.isEmpty() ? null : found.getFirst().element();
        return button != null
                        && button.isDisplayed()
                        && ElementBounds.of(button).width() > 0
                ? button
                : null;
    }

    @Nullable
    private static ArmorStand stand() {
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (entity instanceof ArmorStand stand && stand.isAlive()) {
                return stand;
            }
        }
        return null;
    }

    private static int undoCount(TestContext ctx) {
        return EsUiTest.editor(ctx).historyView.getUndoStack().size();
    }

    private static BoundingBox bounds(TestContext ctx) {
        return session(ctx).project.settings().bounds();
    }

    private static Direction axisDirection(int axis) {
        return axis == 0 ? Direction.EAST : Direction.SOUTH;
    }

    /** The middle of the default bounds' far face across {@code axis}, X or Z, {@code blocks} further out. */
    private static Vec3 farDot(int axis, int blocks) {
        BoundingBox was = SceneSettings.DEFAULT.bounds();
        Vec3 dot = axis == 0
                ? new Vec3(was.maxX() + 1, (was.minY() + was.maxY() + 1) / 2.0, (was.minZ() + was.maxZ() + 1) / 2.0)
                : new Vec3((was.minX() + was.maxX() + 1) / 2.0, (was.minY() + was.maxY() + 1) / 2.0, was.maxZ() + 1);
        return dot.relative(axisDirection(axis), blocks);
    }

    /** The default bounds with their far face across {@code axis}, X or Z, {@code blocks} further out. */
    private static BoundingBox grown(int axis, int blocks) {
        BoundingBox was = SceneSettings.DEFAULT.bounds();
        return new BoundingBox(
                was.minX(),
                was.minY(),
                was.minZ(),
                was.maxX() + (axis == 0 ? blocks : 0),
                was.maxY(),
                was.maxZ() + (axis == 2 ? blocks : 0));
    }

    /** X or Z, whichever's far dot moves further on screen for six blocks: the camera looks along the other. */
    private static int across(TestContext ctx) {
        GameView view = EsUiTest.editor(ctx).gameView;
        int pick = 0;
        double longest = -1;
        for (int axis : new int[] {0, 2}) {
            float[] dot = view.dotForTests(axis, true);
            float[] out = view.toScreenForTests(farDot(axis, 6));
            double length = dot == null || out == null ? -1 : Math.hypot(out[0] - dot[0], out[1] - dot[1]);
            if (length > longest) {
                longest = length;
                pick = axis;
            }
        }
        return pick;
    }

    /**
     * A drag in the Game view along the {@code x0, y0, x1, y1} that {@code line} gives: {@code midway} checked before
     * letting go, and with {@code cancel} the right button pressed first, which undoes a drag.
     */
    private static void gizmoDrag(
            ScenarioBuilder s,
            String label,
            Function<TestContext, float[]> line,
            @Nullable String midwayLabel,
            @Nullable Predicate<TestContext> midway,
            boolean cancel) {
        float[] at = new float[4];
        s.step(label + " :aim", ctx -> {
            System.arraycopy(line.apply(ctx), 0, at, 0, 4);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT));
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(at[0] + 1, at[1] + 1, Keys.MOUSE_LEFT));
        for (float t : new float[] {0.35f, 0.75f, 1f}) {
            s.step(label + " :move " + t, ctx -> ctx.input()
                    .dragTo(Mth.lerp(t, at[0], at[2]), Mth.lerp(t, at[1], at[3]), Keys.MOUSE_LEFT));
        }
        if (midway != null) {
            s.check(label + " :" + midwayLabel, midway);
        }
        if (cancel) {
            s.step(label + " :right button", ctx -> {
                ctx.input().mouseDown(at[2], at[3], Keys.MOUSE_RIGHT);
                ctx.input().mouseUp(at[2], at[3], Keys.MOUSE_RIGHT);
            });
        }
        s.step(label + " :drop", ctx -> ctx.input().mouseUp(at[2], at[3], Keys.MOUSE_LEFT));
    }

    /** From the noted side's far dot to where it would be {@code blocks} further out. */
    private static float[] dotTo(TestContext ctx, int blocks) {
        int axis = ctx.get(AXIS);
        float[] dot = EsUiTest.editor(ctx).gameView.dotForTests(axis, true);
        float[] to = EsUiTest.editor(ctx).gameView.toScreenForTests(farDot(axis, blocks));
        ctx.require("the dot, and " + blocks + " blocks from it, on screen", dot != null && to != null);
        return new float[] {dot[0], dot[1], to[0], to[1]};
    }

    /** The default bounds a block thick across {@code axis}, X or Z, at their near face. */
    private static BoundingBox thin(int axis) {
        BoundingBox was = SceneSettings.DEFAULT.bounds();
        return new BoundingBox(
                was.minX(),
                was.minY(),
                was.minZ(),
                axis == 0 ? was.minX() : was.maxX(),
                was.maxY(),
                axis == 2 ? was.minZ() : was.maxZ());
    }

    /** Beside the scenes' folder, not in it: a file no scene id names. */
    private static File badFile() {
        return new File(
                SceneLoader.folderFor(SceneLoader.DEFAULT_NAMESPACE).getParentFile(),
                "uitest_not_a_scene" + SceneFile.EXTENSION);
    }

    private static void stopWatchingLevels(TestContext ctx) {
        if (ctx.state().remove(WATCHING_LEVELS) instanceof Runnable watching) {
            watching.run();
        }
    }

    private static ESEditor firstEditor(TestContext ctx) {
        return ctx.get(FIRST_EDITOR);
    }

    private static ESEditor secondEditor(TestContext ctx) {
        return ctx.get(SECOND_EDITOR);
    }

    /** The scene open in the editor on screen; null while the editor is put away for a trip. */
    @Nullable
    private static SceneSession session(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        return editor != null && editor.getCurrentProject() instanceof ESSceneProject scene ? scene.session() : null;
    }

    /** In the scene's edit level with the editor back on screen, its level other than {@code not}. */
    private static boolean backInLevel(TestContext ctx, @Nullable ResourceKey<Level> not) {
        SceneSession session = session(ctx);
        return SceneEditState.editing()
                && session != null
                && session.inLevel()
                && !Minecraft.getInstance().level.dimension().equals(not);
    }

    private static long count(ESEditor editor, Class<? extends View> type) {
        return editor.getAllViews().stream().filter(type::isInstance).count();
    }

    private static boolean inFront(View view) {
        return view.getViewContainer() != null && view.getViewContainer().isViewSelected(view);
    }

    private static UIElement dialogButton(TestContext ctx, int index) {
        var dialogs = ctx.query().type(Dialog.class).list();
        ctx.require("a dialog is up", !dialogs.isEmpty());
        Dialog dialog = (Dialog) dialogs.getLast().element();
        return dialog.buttonContainer.getChildren().get(index);
    }
}
