package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneView;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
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
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A scene is edited in an edit level of its own</b> (doc 65 §10.3): a new scene takes the player into it, frozen, the
 * editor back on screen; a block placed there is a History step that undoes and redoes; the bounds are on the History
 * too; another background makes the level again with the scene carried over; saving writes the terrain inside the
 * bounds, and the scene opened again from its file has it.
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
    private static final String FIRST_EDITOR = "es.scene_edit.first_editor";
    private static final String SECOND_EDITOR = "es.scene_edit.second_editor";
    private static final String FINISHED = "es.scene_edit.finished";
    private static final String SETTINGS = "es.scene_edit.settings";
    private static final String KEPT = "es.scene_edit.kept";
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
                .settleMs(300)
                .check("Play put away: it cannot leave a scene yet", ctx -> {
                    var play = ctx.query().select("#es_game_play").list();
                    return !play.isEmpty() && !play.getFirst().element().isDisplayed();
                })
                .check("no dimension to pick on a superflat background", ctx -> {
                    var row = ctx.query()
                            .select("#" + SceneView.ID + "_background_dimension")
                            .list();
                    return !row.isEmpty() && !row.getFirst().element().isDisplayed();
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
                .click("ok", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT));

        s.group("another background: the level made again, the scene carried over", g -> g.step(
                        "remember the level",
                        ctx -> ctx.put(LEVEL, Minecraft.getInstance().level.dimension()))
                .step("the void instead", ctx -> session(ctx)
                        .changeBackground(new SceneBackground(SceneBackground.Kind.VOID, Level.OVERWORLD)))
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

        s.group("a background the bounds do not fit in: refused, nothing changed", g -> g.step(
                        "remember the level",
                        ctx -> ctx.put(LEVEL, Minecraft.getInstance().level.dimension()))
                .step("the Nether's terrain, whose floor is above the bounds", ctx -> session(ctx)
                        .changeBackground(new SceneBackground(SceneBackground.Kind.TERRAIN, Level.NETHER)))
                .waitUntil("asked first", ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("yes", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil(
                        "the editor back, saying why",
                        ctx -> session(ctx) != null
                                && ctx.query().type(Dialog.class).count() > 0)
                .check(
                        "in the same level, on the same background",
                        ctx -> session(ctx).inLevel()
                                && Minecraft.getInstance().level.dimension().equals(ctx.get(LEVEL))
                                && session(ctx).project.settings().background().kind() == SceneBackground.Kind.VOID)
                .click("ok", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT));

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
                                                sc.<SceneSettings>get(SETTINGS).bounds())
                                        .terrain()))
                .step("close it unsaved", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && ESEditor.current() != null)
                .step(
                        "keep it, as the server does when the world is left",
                        ctx -> ctx.require("kept", SceneRecovery.write(keptKey(), ctx.get(SETTINGS), ctx.get(KEPT))))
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
                                "kept", SceneRecovery.write(keptKey(), ctx.get(SETTINGS), new CompoundTag())))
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
                                "kept", SceneRecovery.write(keptKey(), ctx.get(SETTINGS), new CompoundTag())))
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

        s.group("closed on its way in: straight back out", g -> g.step("open a new scene and close it at once", ctx -> {
                    // put away for the trip as soon as it opens: no longer the editor on screen
                    ESEditor editor = EsUiTest.editor(ctx);
                    editor.loadProject(new ESSceneProject(), null);
                    editor.closeCurrentProject(false, null);
                })
                .waitUntil(
                        "it went in",
                        ctx -> Sandboxes.is(Minecraft.getInstance().level.dimension(), SandboxPurpose.SCENE_EDIT))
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

    /** Beside the scenes' folder, not in it: a file no scene id names. */
    private static File badFile() {
        return new File(
                SceneLoader.folderFor(SceneLoader.DEFAULT_NAMESPACE).getParentFile(),
                "uitest_not_a_scene" + SceneFile.EXTENSION);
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
