package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;

/**
 * <b>Static Batching is set where an author expects it</b> (doc 86 §4.1): the Hierarchy's right-click sets it for an
 * object and everything under it, offering on, off or both as the objects have it, one History step each, and on
 * empty space for the whole document whatever is selected; the renderer's own row in the Inspector; and a model dropped
 * on the Hierarchy comes in with every plain mesh renderer of it marked, a single mesh dropped with none.
 */
@LDLRegisterClient(
        name = "es_static_batching_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StaticBatchingEditorScenario implements UIScenario {

    private static final String CUBE_MESH = "StaticBatchingEditorCube";
    private static final String MODEL = "es_static_batching.gltf";
    /** Under two nodes, two by two. */
    private static final int MODEL_PARTS = 4;

    private static final String SOURCE = "es.static_batching_editor.source";
    private static final String BUILT = "es.static_batching_editor.built";
    private static final String STEPS = "es.static_batching_editor.steps";
    private static final String DOCUMENT = "es.static_batching_editor.document";
    private static final String DROPPED = "es.static_batching_editor.dropped";

    private static final String STATIC_BATCHING = "staticBatching";
    private static final String CAST_SHADOW = "castShadow";
    private static final int[] TOLD = new int[1];

    private static final String GROUP = "SBGroup";
    private static final String MESH_A = "SBMeshA";
    private static final String MESH_B = "SBMeshB";
    private static final String INNER = "SBInner";
    private static final String APART = "SBApart";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the cube and the model out of the library", ctx -> {
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, CUBE_MESH);
            SourceModel source = ctx.get(SOURCE);
            if (source != null) {
                SourceCache.remove(source);
            }
            new File(SourceCache.sourcesDir(), MODEL).delete();
        });
        EsUiTest.openEditorWithPrefab(
                s,
                "uitest_static_batching",
                () -> {
                    String cube = CharacterExample.writeAsset(MeshResource.INSTANCE, CUBE_MESH, EsFixtures.propCube());
                    ESObject root = new ESObject("StaticBatchingSubject");
                    ESObject group = new ESObject(GROUP);
                    group.addChild(mesh(MESH_A, cube));
                    ESObject b = mesh(MESH_B, cube);
                    b.addChild(mesh(INNER, cube));
                    group.addChild(b);
                    root.addChild(group);
                    root.addChild(mesh(APART, cube));
                    return root;
                },
                GROUP);
        s.step("every row shown, nothing selected", ctx -> {
            var session = EsUiTest.prefab(ctx);
            session.hierarchyView.select(object(ctx, INNER));
            session.clearSelection();
            EsUiTest.bringToFront(session.hierarchyView);
            // two entries first: undoing back to the History's first one reads the document as it was opened
            session.prefabs.setStaticBatching(List.of(object(ctx, APART)), true);
            session.prefabs.setStaticBatching(List.of(object(ctx, APART)), false);
            ctx.put(DOCUMENT, PrefabFile.toTag(EsUiTest.editor(ctx).prefabRoot()));
        });
        s.settleMs(300);

        rightClick(s, GROUP);
        s.check("on offered for the group, off not: none is on", ctx -> offered(ctx, true) && !offered(ctx, false));
        pick(s, "pick On", true);
        s.timeoutMs(3_000)
                .waitUntil("the three under the group on", ctx -> marked(ctx, true, MESH_A, MESH_B, INNER))
                .check("the one apart not", ctx -> marked(ctx, false, APART))
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1);

        rightClick(s, GROUP);
        s.check("now off offered, on not", ctx -> offered(ctx, false) && !offered(ctx, true));
        pick(s, "pick Off", false);
        s.timeoutMs(3_000)
                .waitUntil("the three off again", ctx -> marked(ctx, false, MESH_A, MESH_B, INNER))
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1);
        s.step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check("the three on", ctx -> marked(ctx, true, MESH_A, MESH_B, INNER));
        s.step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo());
        s.check("the three off", ctx -> marked(ctx, false, MESH_A, MESH_B, INNER));
        s.step("undo twice", ctx -> {
            EsUiTest.editor(ctx).historyView.undo();
            EsUiTest.editor(ctx).historyView.undo();
        });
        s.check(
                "the document as it was before, to the byte",
                ctx -> marked(ctx, false, MESH_A, MESH_B, INNER, APART)
                        && PrefabFile.toTag(EsUiTest.editor(ctx).prefabRoot()).equals(ctx.get(DOCUMENT)));
        s.step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo());
        s.check("the three on", ctx -> marked(ctx, true, MESH_A, MESH_B, INNER));

        s.step("one on and one off selected", ctx -> EsUiTest.prefab(ctx)
                .setSelection(List.of(object(ctx, MESH_A), object(ctx, APART))));
        rightClick(s, APART);
        s.check("both offered", ctx -> offered(ctx, true) && offered(ctx, false));
        pick(s, "pick On", true);
        s.timeoutMs(3_000)
                .waitUntil("the one apart on", ctx -> marked(ctx, true, APART))
                .check("the other as it was", ctx -> marked(ctx, true, MESH_A))
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1);
        s.step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check("the one apart off again, the other on", ctx -> marked(ctx, false, APART) && marked(ctx, true, MESH_A));

        // on empty space the menu is the root's: the whole document, whatever is selected
        s.step("the first mesh alone selected", ctx -> EsUiTest.prefab(ctx).setSelection(List.of(object(ctx, MESH_A))));
        openMenu(s, "right-click below the rows", StaticBatchingEditorScenario::belowTheRows);
        s.check("both offered: three on, one off", ctx -> offered(ctx, true) && offered(ctx, false));
        pick(s, "pick Off", false);
        s.timeoutMs(3_000)
                .waitUntil(
                        "every mesh of the document off, not the selected one alone",
                        ctx -> marked(ctx, false, MESH_A, MESH_B, INNER, APART))
                .check(
                        "the selection as it was",
                        ctx -> EsUiTest.prefab(ctx).selection().equals(List.of(object(ctx, MESH_A))))
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1);
        s.step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check(
                "the three on again, the one apart off",
                ctx -> marked(ctx, true, MESH_A, MESH_B, INNER) && marked(ctx, false, APART));

        // a mesh dropped on its own: nothing says it stands still, unlike a model's parts
        s.step("the cube mesh dropped on the root", ctx -> {
            ctx.put(STEPS, steps(ctx));
            IResourcePath path = ResourceFolders.library(MeshResource.INSTANCE).createSubPath(CUBE_MESH);
            ctx.put(
                    DROPPED,
                    EsUiTest.prefab(ctx)
                            .prefabs
                            .instantiate(EsUiTest.editor(ctx).prefabRoot(), EsFixtures.propCube(), path));
        });
        s.check("its renderer not marked static", ctx -> {
            ESObject dropped = ctx.get(DROPPED);
            ctx.require("the mesh came in", dropped != null);
            return !dropped.getComponent(MeshRendererComponent.class).isStaticBatching()
                    && steps(ctx) == ctx.<Integer>get(STEPS) + 1;
        });
        s.step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check("the mesh gone again", ctx -> ctx.<ESObject>get(DROPPED).parent() == null);

        // the renderer's own row
        s.step("select the first mesh", ctx -> {
            EsUiTest.prefab(ctx).select(object(ctx, MESH_A));
            ctx.put(STEPS, steps(ctx));
        });
        s.settleMs(300);
        s.click("#es_component_icon_mesh_renderer");
        s.timeoutMs(3_000)
                .waitUntil(
                        "the renderer's Static Batching row laid out",
                        ctx -> ElementBounds.of(row(ctx, STATIC_BATCHING).toggle.toggleButton)
                                        .width()
                                > 0)
                .check("named so", ctx -> {
                    String said = EsUiTest.textOf(row(ctx, STATIC_BATCHING).label);
                    ctx.log("the row says '" + said + "'");
                    return said.contains(Component.translatable("es.renderer.static_batching")
                            .getString());
                })
                .check("on, as the mesh is", ctx -> row(ctx, STATIC_BATCHING).getValue());
        clickSwitch(s, STATIC_BATCHING);
        s.timeoutMs(3_000)
                .waitUntil("the mesh off", ctx -> marked(ctx, false, MESH_A))
                .check("as one History step", ctx -> steps(ctx) == ctx.<Integer>get(STEPS) + 1);
        s.step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check("on again", ctx -> marked(ctx, true, MESH_A));

        // a row with no word of its own to a static batch, as Cast Shadow had none: its setter says so
        s.step("listen to the mesh's renderer", ctx -> {
            TOLD[0] = 0;
            object(ctx, MESH_A).getComponent(MeshRendererComponent.class).setDrawStateListener(changed -> TOLD[0]++);
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "its Cast Shadow row laid out",
                        ctx -> ElementBounds.of(row(ctx, CAST_SHADOW).toggle.toggleButton)
                                        .width()
                                > 0);
        clickSwitch(s, CAST_SHADOW);
        s.timeoutMs(3_000)
                .waitUntil("it casts no shadow", ctx -> !object(ctx, MESH_A)
                        .getComponent(MeshRendererComponent.class)
                        .castsShadow())
                .check("and said its drawing changed", ctx -> {
                    ctx.log("told " + TOLD[0] + " time(s)");
                    return TOLD[0] >= 1;
                });
        s.step("undo once, and stop listening", ctx -> {
            EsUiTest.editor(ctx).historyView.undo();
            object(ctx, MESH_A).getComponent(MeshRendererComponent.class).setDrawStateListener(null);
        });
        s.check("casting a shadow again", ctx -> object(ctx, MESH_A)
                .getComponent(MeshRendererComponent.class)
                .castsShadow());

        // a model dropped on the Hierarchy
        s.step("a model of four parts under two nodes in the source library, dropped on the root", ctx -> {
            File dir = SourceCache.sourcesDir();
            try {
                Files.createDirectories(dir.toPath());
                Files.writeString(new File(dir, MODEL).toPath(), ManyPartsImportScenario.gltf(MODEL_PARTS, true));
            } catch (IOException e) {
                throw new IllegalStateException("could not write the model into " + dir, e);
            }
            SourceModel source = SourceModel.create(MODEL);
            ctx.put(SOURCE, source);
            ctx.log("import issues: " + SourceCache.ensureParsed(source));
            ctx.put(STEPS, steps(ctx));
            var session = EsUiTest.prefab(ctx);
            ctx.put(BUILT, session.prefabs.instantiate(EsUiTest.editor(ctx).prefabRoot(), source));
        });
        s.check("every part of it marked static, as one History step", ctx -> {
            ESObject built = ctx.get(BUILT);
            ctx.require("the model came in", built != null);
            List<MeshRendererComponent> parts = new ArrayList<>();
            collect(built, parts);
            int on = 0;
            for (MeshRendererComponent part : parts) {
                if (part.isStaticBatching()) {
                    on++;
                }
            }
            ctx.log(on + " of " + parts.size() + " part(s) marked");
            return parts.size() == MODEL_PARTS && on == parts.size() && steps(ctx) == ctx.<Integer>get(STEPS) + 1;
        });
        s.step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check("the model gone again", ctx -> ctx.<ESObject>get(BUILT).parent() == null);
    }

    private static void rightClick(ScenarioBuilder s, String name) {
        openMenu(s, "right-click " + name + "'s row", EsUiTest.at("#es_hier_" + name));
    }

    private static void openMenu(ScenarioBuilder s, String label, Function<TestContext, float[]> point) {
        s.step("note the History", ctx -> ctx.put(STEPS, steps(ctx)));
        EsUiTest.rightClickPoint(s, label, point);
        s.timeoutMs(3_000)
                .waitUntil(
                        "a menu opens",
                        ctx -> !ctx.query().select(".__menu_leaf-node__").list().isEmpty());
    }

    private static float[] belowTheRows(TestContext ctx) {
        var hierarchy = EsUiTest.prefab(ctx).hierarchyView;
        var pane = ElementBounds.of(hierarchy.scroller);
        float last = pane.y();
        for (UIElement row : hierarchy.treeList.getNodeUIs().values()) {
            if (row.isDisplayed()) {
                last = Math.max(last, ElementBounds.of(row).bottom());
            }
        }
        ctx.require("room below the rows", last + 12 < pane.bottom());
        return new float[] {pane.centerX(), (last + pane.bottom()) / 2};
    }

    private static void pick(ScenarioBuilder s, String label, boolean on) {
        EsUiTest.clickMenuLeafExactly(s, label, Component.translatable(key(on)).getString());
    }

    private static String key(boolean on) {
        return on ? "es.hierarchy.static_batching_on" : "es.hierarchy.static_batching_off";
    }

    private static boolean offered(TestContext ctx, boolean on) {
        String text = Component.translatable(key(on)).getString();
        for (var leaf : ctx.query().select(".__menu_leaf-node__").list()) {
            if (EsUiTest.textOf(leaf.element()).contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static boolean marked(TestContext ctx, boolean on, String... names) {
        for (String name : names) {
            if (object(ctx, name).getComponent(MeshRendererComponent.class).isStaticBatching() != on) {
                return false;
            }
        }
        return true;
    }

    private static ESObject object(TestContext ctx, String name) {
        ESObject found = EsUiTest.editor(ctx).prefabRoot().findByName(name);
        ctx.require("the document has " + name, found != null);
        return found;
    }

    private static BooleanConfigurator row(TestContext ctx, String field) {
        for (var ref : ctx.query("*").type(BooleanConfigurator.class).list()) {
            var row = (BooleanConfigurator) ref.element();
            if (row.getSourceField() != null && row.getSourceField().getName().equals(field) && row.isDisplayed()) {
                return row;
            }
        }
        ctx.require("the Inspector has a row for " + field, false);
        throw new IllegalStateException();
    }

    private static void clickSwitch(ScenarioBuilder s, String field) {
        s.step("note the History", ctx -> ctx.put(STEPS, steps(ctx)));
        EsUiTest.clickPoint(s, "click the " + field + " switch", ctx -> {
            var bounds = ElementBounds.of(row(ctx, field).toggle.toggleButton);
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
    }

    private static int steps(TestContext ctx) {
        return EsUiTest.editor(ctx).historyView.getUndoStack().size();
    }

    private static ESObject mesh(String name, String mesh) {
        ESObject object = new ESObject(name);
        object.addComponent(new MeshRendererComponent()).setMeshName(mesh);
        return object;
    }

    private static void collect(ESObject object, List<MeshRendererComponent> out) {
        MeshRendererComponent renderer = object.getComponent(MeshRendererComponent.class);
        if (renderer != null) {
            out.add(renderer);
        }
        for (ESObject child : object.childObjects()) {
            collect(child, out);
        }
    }
}
