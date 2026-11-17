package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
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
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A document brings its own views and takes them away again</b> (doc 65 §10.2): a prefab's Hierarchy, Scene,
 * live tree and selection belong to its {@link PrefabSession}, made when it opens and taken down when it closes.
 *
 * <p>Every way a document stops being open is walked: replaced in its editor, closed, read again because its file
 * changed, its editor's tab closed, and the editor left with it still open — the one LDLib2 does not tell a project
 * about. Each is checked for what a leak looks like: a second Hierarchy, a view still docked, a tree not destroyed, an
 * eye toggle still remembered, the Inspector still on an object of the closed tree.
 */
@LDLRegisterClient(
        name = "es_editor_documents",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EditorDocumentsScenario implements UIScenario {

    private static final String FIRST = "es.documents.first";
    private static final String SECOND = "es.documents.second";
    /** The editor the scenario opened; the second editor of its window is {@link #OTHER}. */
    private static final String EDITOR = "es.documents.editor";

    private static final String OTHER = "es.documents.other";
    private static final String SESSION = "es.documents.session";
    private static final String OTHER_SESSION = "es.documents.other_session";
    private static final String LAMP = "es.documents.lamp";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("write two prefabs to open", ctx -> {
            ctx.put(FIRST, EsFixtures.writePrefab("uitest_documents_first", tree("First", "Lamp")));
            ctx.put(SECOND, EsFixtures.writePrefab("uitest_documents_second", tree("Second", "Crate")));
        });
        s.teardown("delete the prefabs this wrote", ctx -> {
            for (String key : List.of(FIRST, SECOND)) {
                ResourceLocation id = ctx.get(key);
                File file = id == null ? null : PrefabLoader.fileFor(id);
                if (file != null && file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
        EsUiTest.openEditor(s);

        s.group("with no document, the shell alone", g -> g.settleMs(300)
                .step("remember the editor", ctx -> ctx.put(EDITOR, EsUiTest.editor(ctx)))
                .check("no prefab open", ctx -> editor(ctx).prefabSession() == null)
                .check(
                        "no Hierarchy and no Scene in it",
                        ctx -> count(editor(ctx), HierarchyView.class) == 0
                                && count(editor(ctx), PreviewSceneView.class) == 0)
                .check("no Game view and no Runtime panes either", ctx -> noRunningViews(editor(ctx))));
        EsUiTest.pressBound(s, ESEditorActions.GIZMO_ROTATE);
        EsUiTest.pressBound(s, ESEditorActions.GIZMO_SPACE);
        s.check(
                        "a gizmo key still sets the tool, the editor keeping it",
                        ctx -> isTool(
                                editor(ctx).gizmoTools(), TransformGizmo.Mode.ROTATE, TransformGizmo.Space.GLOBAL))
                .step(
                        "Play, with nothing to play",
                        ctx -> editor(ctx).simulation.playOrStop())
                .settleMs(300)
                .check(
                        "nothing starts and nothing asks",
                        ctx -> !SimulationState.active()
                                && ctx.query().type(Dialog.class).count() == 0);

        s.step("open the first prefab, as File > Open does", ctx -> editor(ctx)
                        .loadProject(load(ctx, FIRST), file(ctx, FIRST)))
                .waitUntil("its tree is in the editor", ctx -> rootNamed(editor(ctx), "First"))
                .step(
                        "remember its session",
                        ctx -> ctx.put(SESSION, editor(ctx).prefabSession()))
                .check(
                        "one Hierarchy and one Scene, its own",
                        ctx -> count(editor(ctx), HierarchyView.class) == 1
                                && count(editor(ctx), PreviewSceneView.class) == 1
                                && has(editor(ctx), session(ctx).hierarchyView)
                                && has(editor(ctx), session(ctx).sceneView))
                .check("both in front", ctx -> inFront(session(ctx).hierarchyView) && inFront(session(ctx).sceneView))
                .check("the Game view and the Runtime panes with it", ctx -> hasRunningViews(editor(ctx)))
                // the space as before: the editor's one Scene kept it from document to document. The tool is none,
                // nothing being selected yet
                .check(
                        "its Scene's tools are the Game view's: the space picked with no document, no tool",
                        ctx -> isTool(tools(session(ctx)), TransformGizmo.Mode.NONE, TransformGizmo.Space.GLOBAL)
                                && editor(ctx).gizmoTools() == tools(session(ctx)))
                .step("select the lamp and hide it with the eye", ctx -> {
                    ESObject lamp = session(ctx).root().findByName("Lamp");
                    ctx.require("the lamp came out of the file", lamp != null);
                    ctx.put(LAMP, lamp);
                    session(ctx).hierarchyView.select(lamp);
                    EditorVisibility.setHidden(lamp, true);
                })
                .waitUntil("the Inspector shows the lamp", ctx -> inspected(editor(ctx)) == ctx.get(LAMP));

        s.group("a second prefab, in a second editor of the same window", g -> g.step(
                        "open the second while the first is open",
                        ctx -> editor(ctx).loadProject(load(ctx, SECOND), file(ctx, SECOND)))
                .waitUntil(
                        "asked where to open it",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("in a new editor", ctx -> dialogButton(ctx, 0), Keys.MOUSE_LEFT)
                .waitUntil(
                        "a second editor shows it",
                        ctx -> ESEditor.current() != null
                                && ESEditor.current() != editor(ctx)
                                && rootNamed(ESEditor.current(), "Second"))
                .step("remember it", ctx -> {
                    ctx.put(OTHER, ESEditor.current());
                    ctx.put(OTHER_SESSION, ESEditor.current().prefabSession());
                })
                .check(
                        "each editor has its own Hierarchy and Scene",
                        ctx -> count(other(ctx), HierarchyView.class) == 1
                                && has(other(ctx), second(ctx).hierarchyView)
                                && !has(editor(ctx), second(ctx).hierarchyView)
                                && !has(other(ctx), session(ctx).hierarchyView))
                .check(
                        "the first still open, as it was",
                        ctx -> stillOpen(ctx, session(ctx), editor(ctx))
                                && EditorVisibility.isHidden(ctx.get(LAMP))
                                && session(ctx).selected() == ctx.get(LAMP))
                .step("back to the first", ctx -> editor(ctx).getWindow().showEditor(editor(ctx)))
                .waitUntil(
                        "the first on screen, with its document",
                        ctx -> ESEditor.current() == editor(ctx) && editor(ctx).prefabSession() == session(ctx))
                .check("the second's untouched", ctx -> stillOpen(ctx, second(ctx), other(ctx)))
                .check("and unmodified, so closing it asks nothing", ctx -> !other(ctx)
                        .isCurrentProjectDirty())
                .step("close the second's tab, as its X does", ctx -> {
                    other(ctx).getWindow().showEditor(other(ctx));
                    other(ctx).exit();
                })
                .waitUntil("its document was told it closed", ctx -> second(ctx).isClosed())
                .check("all of it gone", ctx -> gone(second(ctx)))
                .waitUntil(
                        "the first on screen again, still open",
                        ctx -> ESEditor.current() == editor(ctx) && stillOpen(ctx, session(ctx), editor(ctx)))
                // a closed tab's editor, were it still found by its window and file, would come back with its document
                // closed — no Hierarchy, no Scene, the first hidden behind it (LDLib2's exit used to leave it so)
                .step("open the second again, as a double click on it does", ctx -> editor(ctx)
                        .openPrefab(ctx.get(SECOND)))
                .waitUntil(
                        "a fresh editor shows it, not the closed one",
                        ctx -> ESEditor.current() != null
                                && ESEditor.current() != other(ctx)
                                && ESEditor.current() != editor(ctx)
                                && rootNamed(ESEditor.current(), "Second")
                                && count(ESEditor.current(), HierarchyView.class) == 1)
                .step("close that one's tab too", ctx -> ESEditor.current().exit())
                .waitUntil(
                        "the first on screen again",
                        ctx -> ESEditor.current() == editor(ctx) && stillOpen(ctx, session(ctx), editor(ctx))));

        s.group("replaced in its editor by a new prefab", g -> g.step(
                        "the first's Scene on the move tool, local", ctx -> {
                            tools(session(ctx)).setMode(TransformGizmo.Mode.TRANSLATE);
                            tools(session(ctx)).setSpace(TransformGizmo.Space.LOCAL);
                        })
                .check("the first is unmodified, so replacing it asks nothing", ctx -> !editor(ctx)
                        .isCurrentProjectDirty())
                .step("open a new prefab", ctx -> editor(ctx).loadProject(new ESPrefabProject(), null))
                .waitUntil(
                        "asked where to open it",
                        ctx -> ctx.query().type(Dialog.class).count() > 0)
                .click("in this editor", ctx -> dialogButton(ctx, 1), Keys.MOUSE_LEFT)
                .waitUntil(
                        "a new document in the same editor",
                        ctx -> editor(ctx).prefabSession() != null
                                && editor(ctx).prefabSession() != session(ctx))
                .check(
                        "the first closed and all of it gone",
                        ctx -> session(ctx).isClosed() && gone(session(ctx)))
                .check("its eye toggle forgotten", ctx -> !EditorVisibility.isHidden(ctx.get(LAMP)))
                .check("the Inspector off its lamp", ctx -> inspected(editor(ctx)) != ctx.get(LAMP))
                .check(
                        "one Hierarchy and one Scene, the new document's",
                        ctx -> count(editor(ctx), HierarchyView.class) == 1
                                && count(editor(ctx), PreviewSceneView.class) == 1
                                && has(editor(ctx), editor(ctx).prefabSession().hierarchyView))
                .check(
                        "the space carried across, no tool",
                        ctx -> isTool(
                                tools(editor(ctx).prefabSession()),
                                TransformGizmo.Mode.NONE,
                                TransformGizmo.Space.LOCAL)));

        s.group("closed, then nothing open", g -> g.step(
                        "remember the new document",
                        ctx -> ctx.put(SESSION, editor(ctx).prefabSession()))
                .step("its Scene on the scale tool, in the world's axes", ctx -> {
                    tools(session(ctx)).setMode(TransformGizmo.Mode.SCALE);
                    tools(session(ctx)).setSpace(TransformGizmo.Space.GLOBAL);
                })
                .step("close it", ctx -> editor(ctx).closeCurrentProject(false, null))
                .check("no prefab open", ctx -> editor(ctx).prefabSession() == null)
                .check("its tree destroyed, its views gone", ctx -> session(ctx).isClosed() && gone(session(ctx)))
                .check(
                        "no Hierarchy and no Scene left",
                        ctx -> count(editor(ctx), HierarchyView.class) == 0
                                && count(editor(ctx), PreviewSceneView.class) == 0)
                .check("nor the Game view and the Runtime panes", ctx -> noRunningViews(editor(ctx)))
                .check(
                        "the Game view's tools the editor's own again: the space kept, no tool",
                        ctx -> editor(ctx).gizmoTools() != tools(session(ctx))
                                && isTool(
                                        editor(ctx).gizmoTools(),
                                        TransformGizmo.Mode.NONE,
                                        TransformGizmo.Space.GLOBAL)));

        s.group("read again when its file changes", g -> g.step(
                        "open the first again", ctx -> editor(ctx).loadProject(load(ctx, FIRST), file(ctx, FIRST)))
                .waitUntil("its tree is in the editor", ctx -> rootNamed(editor(ctx), "First"))
                .step(
                        "remember its session",
                        ctx -> ctx.put(SESSION, editor(ctx).prefabSession()))
                // a file stamp a second apart: the change below must not read as this load's own
                .settleMs(1100)
                .step(
                        "another document applies a change to its file",
                        ctx -> ctx.require(
                                "written", PrefabLoader.write(ctx.get(FIRST), tree("First", "Lamp", "Shade"))))
                .waitUntil(
                        "it is read again by itself, having no edits of its own",
                        ctx -> editor(ctx).prefabSession() != null
                                && editor(ctx).prefabSession() != session(ctx)
                                && editor(ctx).prefabSession().root().findByName("Shade") != null)
                .check(
                        "the session it replaced closed and all of it gone",
                        ctx -> session(ctx).isClosed() && gone(session(ctx)))
                .check(
                        "one Hierarchy and one Scene",
                        ctx -> count(editor(ctx), HierarchyView.class) == 1
                                && count(editor(ctx), PreviewSceneView.class) == 1));

        s.group("the editor left with a document open", g -> g.step(
                        "remember the open document",
                        ctx -> ctx.put(SESSION, editor(ctx).prefabSession()))
                .check("unmodified, so leaving asks nothing", ctx -> !editor(ctx)
                        .isCurrentProjectDirty())
                .step("leave the editor", ctx -> editor(ctx).exit())
                .waitUntil(
                        "its document was told it closed", ctx -> session(ctx).isClosed())
                .check("its tree destroyed", ctx -> session(ctx).tree().isDestroyed()));
    }

    private static ESObject tree(String name, String... children) {
        ESObject root = new ESObject(name);
        for (String child : children) {
            root.addChild(new ESObject(child));
        }
        return root;
    }

    private static ESEditor editor(TestContext ctx) {
        return ctx.get(EDITOR);
    }

    private static ESEditor other(TestContext ctx) {
        return ctx.get(OTHER);
    }

    /** The session last remembered under {@link #SESSION}. */
    private static PrefabSession session(TestContext ctx) {
        return ctx.get(SESSION);
    }

    private static PrefabSession second(TestContext ctx) {
        return ctx.get(OTHER_SESSION);
    }

    private static File file(TestContext ctx, String key) {
        return PrefabLoader.fileFor(ctx.get(key));
    }

    private static IProject load(TestContext ctx, String key) {
        try {
            return ESPrefabProject.TYPE.loadProjectFromFile(file(ctx, key));
        } catch (Exception e) {
            throw new IllegalStateException("could not read " + file(ctx, key), e);
        }
    }

    private static boolean rootNamed(ESEditor editor, String name) {
        PrefabSession session = editor.prefabSession();
        return session != null && name.equals(session.root().name());
    }

    private static long count(ESEditor editor, Class<? extends View> type) {
        return editor.getAllViews().stream().filter(type::isInstance).count();
    }

    private static boolean has(ESEditor editor, View view) {
        return editor.getAllViews().contains(view);
    }

    /** The Game view and both Runtime panes: a document's, with it or not at all. */
    private static boolean hasRunningViews(ESEditor editor) {
        return has(editor, editor.gameView)
                && has(editor, editor.runtimeView)
                && has(editor, editor.runtimeSettingsView);
    }

    private static boolean noRunningViews(ESEditor editor) {
        return !has(editor, editor.gameView)
                && !has(editor, editor.runtimeView)
                && !has(editor, editor.runtimeSettingsView);
    }

    private static boolean inFront(View view) {
        return view.getViewContainer() != null && view.getViewContainer().isViewSelected(view);
    }

    private static TransformGizmo tools(PrefabSession session) {
        return session.sceneView.sceneEditor.getTransformGizmo();
    }

    private static boolean isTool(TransformGizmo gizmo, TransformGizmo.Mode mode, TransformGizmo.Space space) {
        return gizmo.getMode() == mode && gizmo.getSpace() == space;
    }

    @Nullable
    private static ESObject inspected(ESEditor editor) {
        return editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                ? shown.object()
                : null;
    }

    private static boolean stillOpen(TestContext ctx, PrefabSession session, ESEditor editor) {
        boolean open = !session.isClosed()
                && !session.tree().isDestroyed()
                && editor.prefabSession() == session
                && has(editor, session.hierarchyView)
                && has(editor, session.sceneView);
        if (!open) {
            ctx.log("closed=" + session.isClosed() + " destroyed="
                    + session.tree().isDestroyed() + " current=" + (editor.prefabSession() == session));
        }
        return open;
    }

    /** What a closed session leaves behind: nothing docked, a destroyed tree, no selection. */
    private static boolean gone(PrefabSession session) {
        return session.tree().isDestroyed()
                && session.hierarchyView.getViewContainer() == null
                && session.sceneView.getViewContainer() == null
                && !has(session.editor, session.hierarchyView)
                && !has(session.editor, session.sceneView)
                && session.selected() == null;
    }

    /** The dialog on top's button {@code index}: LDLib2's check dialogs put yes first, no second. */
    private static UIElement dialogButton(TestContext ctx, int index) {
        var dialogs = ctx.query().type(Dialog.class).list();
        ctx.require("a dialog is up", !dialogs.isEmpty());
        Dialog dialog = (Dialog) dialogs.getLast().element();
        return dialog.buttonContainer.getChildren().get(index);
    }
}
