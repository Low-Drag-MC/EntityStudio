package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.gui.editor.FXDocuments;
import com.lowdragmc.photon.gui.editor.FXEditor;
import com.lowdragmc.photon.gui.editor.FXProject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.ClientCommandHandler;
import org.jetbrains.annotations.Nullable;

/**
 * An effect worked on from here: found from an FX Player's row, opened from its file in the asset browser in a tab of
 * Photon's editor beside this one, saved there and shown as saved here; one of the mod's own opened to look at. And a
 * scene previewed in the world stays there while the effect's tab is in front.
 */
@LDLRegisterClient(
        name = "es_fx_documents",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FxDocumentScenario implements UIScenario {

    private static final String FX = "es_uitest_document";
    private static final String OTHER_FX = "es_uitest_document_other";
    private static final String NEW_FX = "es_uitest_document_new";
    private static final String BUILTIN = "es:status/burning";
    private static final String EMITTER = "Edited";

    private static final String LOOPED = "FdLooped";
    private static final String ONCE = "FdOnce";
    private static final ResourceLocation SCENE = ResourceLocation.parse("es:es_uitest_document_scene");

    private static final String ES = "es.fx_documents.editor";
    private static final String FX_TAB = "es.fx_documents.fx_editor";
    private static final String FX_WINDOW = "es.fx_documents.fx_window";
    private static final String ES_WINDOW = "es.fx_documents.window";
    private static final String SAVED_PROJECT = "es.fx_documents.saved_project";
    private static final String DROPPED = "es.fx_documents.dropped";
    private static final String BESIDE = "es.fx_documents.beside";
    private static final String MISSING_ROW = "es.fx_documents.missing_row";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "fx").guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effects and the scene out of the library", ctx -> {
            for (Path file : List.of(file(FX), file(OTHER_FX), file(NEW_FX))) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    ctx.log("could not delete " + file + ": " + e);
                }
            }
            SceneLoader.fileFor(SCENE).delete();
            reload();
        });
        s.teardown("the project made of the mod's own out of the library", ctx -> {
            File project = ctx.get(SAVED_PROJECT);
            if (project != null) {
                project.delete();
            }
        });
        s.teardown("out of the scene", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> server.getPlayerList().getPlayers().forEach(ScenePreviews::close));
            }
        });
        s.step("write two effects", ctx -> {
            PoseCopyScenario.writeEffect(file(FX), List.of(emitter(40)));
            PoseCopyScenario.writeEffect(file(OTHER_FX), List.of(emitter(50)));
            reload();
        });
        EsUiTest.openEditorWithPrefab(
                s,
                "uitest_fx_documents",
                () -> {
                    ESObject root = new ESObject("FxDocuments");
                    root.addChild(player(LOOPED, true));
                    root.addChild(player(ONCE, false));
                    addMissingPrefab(root);
                    return root;
                },
                LOOPED);
        s.timeoutMs(10_000)
                .waitUntil(
                        "both play, and the one that does not loop has ended",
                        ctx -> duration(ctx, LOOPED) == 40 && instance(ctx, ONCE) == null)
                .step("remember the editor", ctx -> ctx.put(ES, EsUiTest.editor(ctx)));

        s.group("from the FX Player's row to the file, to its editor", g -> {
            g.step(
                    "select the player",
                    ctx -> EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, LOOPED)));
            // a component's group comes up folded
            g.click("#es_component_label_" + PhotonFxPlayerComponent.TYPE);
            g.timeoutMs(5_000)
                    .waitUntil(
                            "the row has both buttons",
                            ctx -> displayed(ctx, "#es_fx_open") && displayed(ctx, "#es_asset_locate"));
            g.screenshot("es_fx_row");
            g.click("#es_asset_locate");
            g.timeoutMs(5_000).waitUntil("the asset browser shows the .fx", ctx -> tile(ctx, FX) != null);
            g.screenshot("es_fx_in_assets");
            EsUiTest.doubleClick(g, "open it there", ctx -> centre(tile(ctx, FX)));
            g.timeoutMs(10_000).waitUntil("an FX editor in a tab in front, on that file", ctx -> isIn(ctx, file(FX)));
            g.frames(6).step("the tab", ctx -> {
                ESEditor es = ctx.get(ES);
                ctx.put(FX_TAB, window(ctx).getCurrentEditor());
                ctx.check(
                        "two tabs",
                        window(ctx).getEditors().size() == 2,
                        2,
                        window(ctx).getEditors().size());
                ctx.check("this editor is not on screen", !es.isOnScreen(), false, es.isOnScreen());
                ctx.check("and still the one in use", ESEditor.inUse() == es, es, ESEditor.inUse());
            });
            g.screenshot("es_fx_tab");
        });

        s.group("saved there, shown here", g -> {
            g.step("make its emitter last longer, save, come back", ctx -> {
                FXEditor editor = fxEditor(ctx);
                for (var object : editor.runtime.objects.values()) {
                    if (object instanceof ParticleEmitter emitter) {
                        emitter.config.setDuration(90);
                    }
                }
                editor.saveProject(null, false);
                window(ctx).showEditor(ctx.get(ES));
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "the one that loops, and the one that had ended, play what was saved",
                            ctx -> duration(ctx, LOOPED) == 90 && duration(ctx, ONCE) == 90);
        });

        s.group("the row's own button, and a file dropped on it", g -> {
            g.timeoutMs(5_000).waitUntil("the row is back", ctx -> displayed(ctx, "#es_fx_open"));
            // press and release in one step: the press already puts the other tab in front
            EsUiTest.clickPoint(g, "open it", EsUiTest.at("#es_fx_open"));
            g.timeoutMs(5_000)
                    .waitUntil(
                            "the same tab",
                            ctx -> window(ctx).getCurrentEditor() == ctx.get(FX_TAB)
                                    && window(ctx).getEditors().size() == 2);
            g.step("back", ctx -> window(ctx).showEditor(ctx.get(ES)));
            g.step(
                    "a drag of the other .fx",
                    ctx -> EsUiTest.armFileDrag(ctx, file(OTHER_FX).toFile(), "fx"));
            EsUiTest.drag(
                    g,
                    "drop it on the row",
                    EsUiTest.at(EsUiTest.DRAG_SOURCE),
                    ctx -> beside(ctx.el("#es_asset_locate").element()));
            g.timeoutMs(5_000)
                    .waitUntil(
                            "the player plays it",
                            ctx -> player(ctx, LOOPED).fx().equals(id(OTHER_FX)) && duration(ctx, LOOPED) == 50);
        });

        s.group("one of the mod's own", g -> {
            g.step("name it", ctx -> player(ctx, LOOPED).setFx(BUILTIN));
            g.frames(10);
            EsUiTest.clickPoint(g, "open it", EsUiTest.at("#es_fx_open"));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "it opens, to look at",
                            ctx -> window(ctx).getCurrentEditor() instanceof FXEditor editor
                                    && editor.getCurrentProjectFile() != null
                                    && editor.getCurrentProjectFile().getPath().endsWith("burning.fx")
                                    && editor.runtime != null)
                    .frames(20);
            g.screenshot("es_fx_builtin");
            g.step("edit it, and save", ctx -> {
                anyEmitter(fxEditor(ctx)).config.setDuration(77);
                fxEditor(ctx).saveProject(null, true);
            });
            g.frames(4);
            EsUiTest.clickPoint(g, "where it is offered", EsUiTest.at(".__confirm-button__"));
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ it is a project now",
                            ctx -> fxEditor(ctx).getCurrentProjectFile() != null
                                    && fxEditor(ctx)
                                            .getCurrentProjectFile()
                                            .getName()
                                            .endsWith(".fxproj")
                                    && fxEditor(ctx).runtime != null)
                    .step("with the edit, saved, and nothing written over the mod's own", ctx -> {
                        FXEditor editor = fxEditor(ctx);
                        ctx.put(SAVED_PROJECT, editor.getCurrentProjectFile());
                        int duration = anyEmitter(editor).config.getDuration();
                        ctx.check("the edit", duration == 77, 77, duration);
                        ctx.check("saved", !editor.isCurrentProjectDirty(), "saved", "modified");
                        File own = FXHelper.fileOf(ResourceLocation.parse(BUILTIN));
                        ctx.check("the mod's own", !own.exists(), "not on disk", own);
                        File exportsTo = ((FXProject) editor.getCurrentProject()).getExportFile();
                        ctx.check("exports nowhere yet", exportsTo == null, null, exportsTo);
                    });
            g.step("close it", ctx -> fxEditor(ctx).exit());
            g.step("name the first again", ctx -> {
                window(ctx).showEditor(ctx.get(ES));
                player(ctx, LOOPED).setFx(id(FX));
            });
        });

        s.group("an effect that is not there yet", g -> {
            g.step("name it", ctx -> player(ctx, LOOPED).setFx(id(NEW_FX)));
            g.frames(10).check("nothing plays", ctx -> instance(ctx, LOOPED) == null);
            g.step("it is saved", ctx -> {
                PoseCopyScenario.writeEffect(file(NEW_FX), List.of(emitter(70)));
                reload();
            });
            g.timeoutMs(5_000).waitUntil("the player plays it", ctx -> duration(ctx, LOOPED) == 70);
            g.step("name the first again", ctx -> player(ctx, LOOPED).setFx(id(FX)));
        });

        s.group("effects dropped on the Hierarchy", FxDocumentScenario::droppedOnTheHierarchy);
        s.group("a scene previewed in the world, the effect's tab in front", FxDocumentScenario::overAScene);
        s.group("the same with the editors in two windows", FxDocumentScenario::overASceneFromAnotherWindow);
        s.group("this editor closed, the effect's tab left", FxDocumentScenario::closedBesideAnEffect);
    }

    private static void droppedOnTheHierarchy(ScenarioBuilder g) {
        g.step(
                "a drag of the other .fx",
                ctx -> EsUiTest.armFileDrag(ctx, file(OTHER_FX).toFile(), "fx"));
        g.drag(EsUiTest.DRAG_SOURCE, "#es_hier_" + ONCE);
        g.timeoutMs(5_000)
                .waitUntil(
                        "⭐ an object named after it, under the row, plays it",
                        ctx -> object(ctx, OTHER_FX) != null && duration(ctx, OTHER_FX) == 50)
                .step("it is under that row, selected, and shows its icon", ctx -> {
                    ESObject placed = object(ctx, OTHER_FX);
                    ctx.check("under the row", placed.parent() == object(ctx, ONCE), ONCE, placed.parent());
                    var selected = EsUiTest.prefab(ctx).selection();
                    ctx.check("selected", List.copyOf(selected).equals(List.of(placed)), placed, selected);
                    ctx.put(DROPPED, instance(ctx, OTHER_FX));
                });
        g.screenshot("es_fx_in_hierarchy");
        g.step("undo", ctx -> ctx.<ESEditor>get(ES).historyView.undo());
        g.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the object is gone and its effect with it",
                        ctx -> object(ctx, OTHER_FX) == null
                                && !ctx.<PhotonFxInstance>get(DROPPED).isAlive());
        g.step("redo", ctx -> ctx.<ESEditor>get(ES).historyView.redo());
        g.timeoutMs(5_000)
                .waitUntil(
                        "it is back and plays", ctx -> object(ctx, OTHER_FX) != null && duration(ctx, OTHER_FX) == 50)
                .step("undo again", ctx -> ctx.<ESEditor>get(ES).historyView.undo());

        g.step("two effects, a prefab and a file that is neither, dragged together", ctx -> {
            ResourceLocation prefab = EsFixtures.writePrefab("uitest_fx_beside", new ESObject("Beside"));
            ctx.put(BESIDE, prefab);
            EsUiTest.armFilesDrag(
                    ctx,
                    List.of(
                            file(FX).toFile(),
                            file(FX).resolveSibling("es_uitest_document.txt").toFile(),
                            PrefabLoader.fileFor(prefab),
                            file(OTHER_FX).toFile()),
                    "fx");
        });
        EsUiTest.drag(g, "onto the empty space", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
            var view = EsUiTest.prefab(ctx).hierarchyView.scroller;
            return new float[] {
                view.getPositionX() + view.getSizeWidth() / 2f, view.getPositionY() + view.getSizeHeight() - 20f
            };
        });
        g.step("⭐ all three under the root, nothing for the fourth", ctx -> {
            ESObject root = ctx.<ESEditor>get(ES).prefabRoot();
            var names = root.childObjects().stream().map(ESObject::name).toList();
            List<String> dropped = List.of(FX, "Beside", OTHER_FX);
            ctx.check(
                    "after what was there, in the order dragged",
                    names.size() == 6 && names.subList(3, 6).equals(dropped),
                    dropped,
                    names);
            dropped.forEach(name -> ctx.<ESEditor>get(ES).historyView.undo());
            ctx.check("one undo each", root.childObjects().size() == 3, 3, root.childObjects());
            EsFixtures.deletePrefab(ctx, ctx.get(BESIDE));
        });

        g.step("a drag onto the prefab that is missing", ctx -> {
            ESObject missing = missing(ctx);
            ctx.require("it is there", missing != null);
            ctx.put(MISSING_ROW, "#es_hier_" + missing.name().replaceAll("[^A-Za-z0-9_]", "_"));
            EsUiTest.armFileDrag(ctx, file(OTHER_FX).toFile(), "fx");
        });
        EsUiTest.drag(
                g, "drop it there", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> EsUiTest.at(ctx.<String>get(MISSING_ROW))
                        .apply(ctx));
        g.frames(4)
                .check(
                        "⭐ it takes nothing, and neither does the root",
                        ctx -> object(ctx, OTHER_FX) == null
                                && missing(ctx).childObjects().isEmpty());

        g.step("a drag of an .fx no id can name, not in an fx folder", ctx -> {
            File loose =
                    file(FX).getParent().resolveSibling("es_uitest_loose.fx").toFile();
            EsUiTest.armFileDrag(ctx, loose, "fx");
        });
        g.drag(EsUiTest.DRAG_SOURCE, "#es_hier_" + ONCE);
        g.frames(4).step("⭐ nothing is placed, and the author is told", ctx -> {
            ctx.check(
                    "nothing placed",
                    object(ctx, ONCE).childObjects().isEmpty(),
                    0,
                    object(ctx, ONCE).childObjects());
            var dialogs = ctx.query().type(Dialog.class).list();
            ctx.require("a notice", dialogs.size() == 1);
            String told = EsUiTest.textOf(dialogs.getFirst().element());
            ctx.check("it names the file", told.contains("es_uitest_loose.fx"), "es_uitest_loose.fx", told);
        });
        g.screenshot("es_fx_without_id");
        g.step("close it", ctx -> ctx.query().type(Dialog.class).list().forEach(dialog -> ((Dialog) dialog.element())
                .close()));
    }

    /** An occurrence of a prefab whose file is gone. */
    private static void addMissingPrefab(ESObject root) {
        ResourceLocation id = EsFixtures.writePrefab("uitest_fx_missing", new ESObject("Missing"));
        PrefabUtility.instantiatePrefab(root, id, NestedPrefabEditing.library());
        PrefabLoader.fileFor(id).delete();
    }

    @Nullable
    private static ESObject missing(TestContext ctx) {
        for (ESObject child : ctx.<ESEditor>get(ES).prefabRoot().childObjects()) {
            if (child.prefabLink() != null && !child.prefabLink().instance().isPlaced()) {
                return child;
            }
        }
        return null;
    }

    private static void overASceneFromAnotherWindow(ScenarioBuilder g) {
        g.step("this editor in a window of its own", ctx -> {
            ctx.require("a window can be opened here", window(ctx).popOutToOsWindow());
        });
        g.frames(10);
        g.step("an effect edited in the game window", ctx -> {
            FXDocuments.show();
            EditorWindow shown = (EditorWindow) ((ModularUIScreen) ctx.mc().screen).modularUI.ui.rootElement;
            ctx.put(FX_WINDOW, shown);
            FXDocuments.open(shown.getCurrentEditor(), file(OTHER_FX).toFile());
        });
        g.frames(6);
        g.step("on the Scene stage", ctx -> {
            FXEditor editor = (FXEditor) ctx.<EditorWindow>get(FX_WINDOW).getCurrentEditor();
            for (var object : editor.runtime.objects.values()) {
                if (object instanceof ParticleEmitter emitter) {
                    emitter.config.setDuration(33);
                }
            }
            ctx.<ESEditor>get(ES).simulation.pickStage(SimulationStage.SCENE_FILE);
        });
        g.timeoutMs(40_000).waitUntil("the player is in its preview", ctx -> SimulationState.previewing()
                .equals(Optional.of(SCENE)));
        g.waitMs(1_000).step("⭐ the effect is minimized with its edits, not closed", ctx -> {
            checkMinimizedWithItsEdits(ctx);
            ctx.<EditorWindow>get(FX_WINDOW).hostAsScreen();
        });
        g.frames(6);
        g.step("the game opens a screen over it", ctx -> ctx.mc().setScreen(new PauseScreen(true)));
        g.waitMs(500).step("⭐ minimized again, the screen shown", ctx -> {
            ctx.check(
                    "the game's screen",
                    ctx.mc().screen instanceof PauseScreen,
                    "the pause menu",
                    String.valueOf(ctx.mc().screen));
            checkMinimizedWithItsEdits(ctx);
            ctx.mc().setScreen(null);
            ctx.<ESEditor>get(ES).simulation.pickStage(SimulationStage.FLAT);
        });
        g.timeoutMs(40_000)
                .waitUntil(
                        "out of the scene", ctx -> SimulationState.previewing().isEmpty() && ctx.mc().screen == null);
        g.step("this editor back in the game window", ctx -> window(ctx).dockIntoGameWindow());
        g.frames(10);
    }

    /** Takes it out of the minimized windows to look at it. */
    private static void checkMinimizedWithItsEdits(TestContext ctx) {
        EditorWindow fx = EditorWindow.open(FXEditor.WINDOW_ID, FXEditor::new);
        ctx.check("the same window", fx == ctx.get(FX_WINDOW), "the same window", "a new one");
        FXEditor editor = (FXEditor) fx.getCurrentEditor();
        ctx.check(
                "still edited",
                editor.runtime != null && editor.isCurrentProjectDirty(),
                "edited",
                editor.getCurrentProject());
    }

    private static void closedBesideAnEffect(ScenarioBuilder g) {
        g.step("close this editor's tab, and put the window away", ctx -> {
            ESEditor es = ctx.get(ES);
            EditorWindow window = es.getWindow();
            ctx.put(ES_WINDOW, window);
            // closing saves the layout, and the scenarios after this one open with it
            EsUiTest.bringToFront(EsUiTest.prefab(ctx).hierarchyView);
            EsUiTest.bringToFront(EsUiTest.prefab(ctx).sceneView);
            es.closeCurrentProject(false, null);
            es.exit();
            ctx.check(
                    "only the effect's tab is left",
                    window.getEditors().size() == 1 && window.getCurrentEditor() instanceof FXEditor,
                    "the FX editor",
                    window.getEditors().keySet());
            window.minimizeWindow();
        });
        g.frames(4).step("/es editor", ctx -> ClientCommandHandler.runCommand("es editor"));
        g.timeoutMs(10_000)
                .waitUntil("⭐ an editor is on screen", ctx -> ESEditor.current() != null)
                .step("in the same window, the effect's tab kept", ctx -> {
                    EditorWindow window = ctx.get(ES_WINDOW);
                    ctx.check(
                            "the same window",
                            ESEditor.current().getWindow() == window,
                            window,
                            ESEditor.current().getWindow());
                    ctx.check(
                            "two tabs",
                            window.getEditors().size() == 2,
                            2,
                            window.getEditors().size());
                });
    }

    private static void overAScene(ScenarioBuilder g) {
        g.server("write a scene", sc -> {
            ServerLevel level = sc.server().overworld();
            SceneAnchor start = ESEntities.SCENE_ANCHOR.get().create(level);
            start.moveTo(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 0.5, 0f, 0f);
            ListTag objects = new ListTag();
            objects.add(SceneObjects.save(start));
            if (!SceneFile.write(
                    SceneLoader.fileFor(SCENE),
                    SceneFile.compose(
                            SceneSettings.DEFAULT.withSpawn(Optional.of(start.getUUID())),
                            SceneTerrain.EMPTY.write(level.registryAccess()),
                            objects))) {
                throw new IllegalStateException("could not write the scene " + SCENE);
            }
        });
        g.step("the prefab on the Scene stage, on it", ctx -> {
            ESEditor es = ctx.get(ES);
            es.simulation.pickScene(SCENE);
            es.simulation.pickStage(SimulationStage.SCENE_FILE);
        });
        g.timeoutMs(40_000)
                .waitUntil(
                        "the player is in its preview, the editor back on screen",
                        ctx -> SimulationState.previewing().equals(Optional.of(SCENE))
                                && ESEditor.current() == ctx.get(ES));
        g.waitMs(1_000)
                .step("open the effect", ctx -> FXDocuments.open(ctx.<ESEditor>get(ES), file(FX).toFile()))
                .waitMs(3_000);
        g.check(
                "⭐ three seconds later the scene is still there and the effect's tab still in front",
                ctx -> SimulationState.previewing().equals(Optional.of(SCENE)) && isIn(ctx, file(FX)));
        g.step("the game opens a screen over it", ctx -> ctx.mc().setScreen(new PauseScreen(true)));
        g.waitMs(500)
                .check(
                        "⭐ the window is put away, both its tabs kept",
                        ctx -> ctx.mc().screen instanceof PauseScreen
                                && window(ctx).getEditors().size() == 2)
                .step("close the screen", ctx -> ctx.mc().setScreen(null));
        g.timeoutMs(10_000)
                .waitUntil(
                        "⭐ and comes back with the effect's tab in front",
                        ctx -> window(ctx).getModularUI() != null
                                && !window(ctx).getModularUI().isRemoved()
                                && isIn(ctx, file(FX)));
        g.step("back to this editor, off the Scene stage", ctx -> {
            ESEditor es = ctx.get(ES);
            window(ctx).showEditor(es);
            es.simulation.pickStage(SimulationStage.FLAT);
        });
        g.timeoutMs(40_000)
                .waitUntil(
                        "out of the scene",
                        ctx -> SimulationState.previewing().isEmpty() && ESEditor.current() == ctx.get(ES));
    }

    private static ParticleEmitter anyEmitter(FXEditor editor) {
        return (ParticleEmitter) editor.runtime.objects.values().stream()
                .filter(ParticleEmitter.class::isInstance)
                .findFirst()
                .orElseThrow();
    }

    private static ParticleEmitter emitter(int duration) {
        ParticleEmitter emitter = new ParticleEmitter();
        emitter.setName(EMITTER);
        emitter.config.setDuration(duration);
        emitter.config.setLooping(false);
        emitter.config.setStartLifetime(NumberFunction.constant(10));
        return emitter;
    }

    private static ESObject player(String name, boolean loop) {
        ESObject object = new ESObject(name);
        PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
        player.setFx(id(FX));
        player.setLoop(loop);
        object.addComponent(player);
        return object;
    }

    private static String id(String name) {
        return "es:" + name;
    }

    private static Path file(String name) {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/" + name + ".fx");
    }

    private static void reload() {
        FXHelper.invalidate(Stream.of(FX, OTHER_FX, NEW_FX)
                .map(name -> ResourceLocation.parse(id(name)))
                .toList());
    }

    private static EditorWindow window(TestContext ctx) {
        return ctx.<ESEditor>get(ES).getWindow();
    }

    private static FXEditor fxEditor(TestContext ctx) {
        return (FXEditor) window(ctx).getCurrentEditor();
    }

    private static boolean isIn(TestContext ctx, Path file) {
        return window(ctx).getCurrentEditor() instanceof FXEditor editor
                && editor.getCurrentProjectFile() != null
                && editor.runtime != null
                && editor.getCurrentProjectFile()
                        .toPath()
                        .toAbsolutePath()
                        .normalize()
                        .equals(file.toAbsolutePath().normalize());
    }

    private static ESObject object(TestContext ctx, String name) {
        ESEditor es = ctx.get(ES);
        return (es == null ? EsUiTest.editor(ctx) : es).prefabRoot().findByName(name);
    }

    private static PhotonFxPlayerComponent player(TestContext ctx, String name) {
        return object(ctx, name).getComponent(PhotonFxPlayerComponent.class);
    }

    @Nullable
    private static PhotonFxInstance instance(TestContext ctx, String name) {
        return player(ctx, name).fxInstance();
    }

    /** How long the emitter of what the named player plays lasts; -1 while it plays nothing. */
    private static int duration(TestContext ctx, String name) {
        PhotonFxInstance instance = instance(ctx, name);
        return instance != null && instance.object(EMITTER) instanceof ParticleEmitter emitter
                ? emitter.config.getDuration()
                : -1;
    }

    private static boolean displayed(TestContext ctx, String selector) {
        return ctx.query().select(selector).list().stream()
                .anyMatch(ref -> ref.element().isDisplayed() && ref.element().getSizeWidth() > 0);
    }

    /** The asset browser's tile of an effect's file, or null while it shows none. */
    @Nullable
    private static UIElement tile(TestContext ctx, String name) {
        List<UIElement> found = new ArrayList<>();
        for (var ref : ctx.query().select(".__asset-browser_entry__").list()) {
            if (EsUiTest.textOf(ref.element()).contains(name + ".fx")) {
                found.add(ref.element());
            }
        }
        return found.size() == 1 && found.get(0).getSizeWidth() > 0 ? found.get(0) : null;
    }

    private static float[] centre(UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }

    /** On the search field, left of the row's buttons. */
    private static float[] beside(UIElement button) {
        return new float[] {button.getPositionX() - 20f, button.getPositionY() + button.getSizeHeight() / 2f};
    }
}
