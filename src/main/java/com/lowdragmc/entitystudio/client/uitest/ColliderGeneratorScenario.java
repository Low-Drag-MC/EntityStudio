package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.tool.EditorTools;
import com.lowdragmc.entitystudio.gui.editor.tool.collider.ColliderGeneratorSettings;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The collider generator, from the Tools menu to the history</b> (doc 81): opened on a prefab of a cube and a
 * pyramid, it fits the whole prefab when nothing is selected, the selected object alone when one is, and each of several
 * selected once — the cube under the root selected with it is the root's — shows what it will write in the viewport,
 * writes it — a box on the cube, a hull on the pyramid — as one step to undo and redo, and closes from the menu that
 * opened it.
 *
 * <p>The fitting itself is the JUnit tests' ({@code CollisionGeneratorTest}); this is the editor around it.
 */
@LDLRegisterClient(
        name = "es_collider_generator",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ColliderGeneratorScenario implements UIScenario {

    private static final String TOOL = "es:collider_generator";
    private static final String ROWS = "#es_collider_generator_rows";
    private static final String APPLY = "#es_collider_generator_apply";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "collision")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the cube and the pyramid out of the library", EsFixtures::removeMeshPair);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1500).step("a cube and a pyramid, open", ctx -> {
            ctx.put(EsFixtures.MESH_PAIR_PREFAB, EsFixtures.createMeshPairPrefab());
            ESEditor.current().openPrefab(ctx.get(EsFixtures.MESH_PAIR_PREFAB));
        });
        s.waitUntil("the prefab is open", ctx -> {
            var session = EsUiTest.prefab(ctx);
            return session != null && object(ctx, "Cube") != null && object(ctx, "Pyramid") != null;
        });

        EsUiTest.clickPoint(s, "open the Tools menu", ColliderGeneratorScenario::toolsTab);
        s.waitUntil("the menu is open", ColliderGeneratorScenario::menuOpen);
        EsUiTest.clickMenuLeaf(s, "open the collider generator", "Collider Generator");
        s.timeoutMs(15_000)
                .waitUntil(
                        "the whole prefab worked out: a row for each mesh",
                        ctx -> rows(ctx).size() == 2 && applyActive(ctx));
        s.check("the cube a box, the pyramid a hull", ctx -> {
            List<String> said = rows(ctx);
            ctx.log("rows: " + said);
            return said.stream().anyMatch(row -> row.startsWith("Cube: Box "))
                    && said.stream().anyMatch(row -> row.startsWith("Pyramid: Convex Hull "));
        });
        s.check(
                "and what it will write is drawn in the viewport",
                ctx -> EsUiTest.prefab(ctx).sceneView.adapter.overlay() != null);
        s.check(
                "nothing written yet",
                ctx -> colliders(object(ctx, "Cube")).isEmpty()
                        && colliders(object(ctx, "Pyramid")).isEmpty());
        s.check("listed as the Hierarchy nests them: the cube and the pyramid under the prefab's root", ctx -> {
            var root = list(ctx).getRoot();
            return root != null
                    && root.getKey() == EsUiTest.prefab(ctx).root()
                    && root.getChildren().stream()
                            .map(node -> node.getKey().name())
                            .toList()
                            .equals(List.of("Cube", "Pyramid"));
        });

        s.click("#es_collider_generator_row_Cube");
        s.check("a row clicked is picked", ctx -> picked(ctx).equals(List.of("Cube")));
        s.click("#es_collider_generator_use_Pyramid");
        s.check(
                "the pyramid's box cleared: left out of what is written",
                ctx -> !used(ctx, "Pyramid") && heading(ctx).contains("1 meshes left out") && applyActive(ctx));

        s.step("select the cube", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, "Cube")));
        s.timeoutMs(10_000)
                .waitUntil(
                        "the cube alone",
                        ctx -> rows(ctx).size() == 1 && rows(ctx).get(0).startsWith("Cube: ") && applyActive(ctx));
        s.step("select the cube and the pyramid", ctx -> selectRows(ctx, "Cube", "Pyramid"));
        s.timeoutMs(10_000)
                .waitUntil(
                        "both, the pyramid still left out",
                        ctx -> rows(ctx).size() == 2
                                && heading(ctx)
                                        .startsWith("2 objects and everything under them: 1 meshes, 1 colliders"));
        s.check(
                "listed under the prefab's root, where the Hierarchy has them",
                ctx -> list(ctx).getRoot() != null
                        && list(ctx).getRoot().getKey() == EsUiTest.prefab(ctx).root());
        s.settleMs(500).step("as a rigid body", ctx -> settings().rigidBody = true);
        s.timeoutMs(10_000).waitUntil("worked out again", ColliderGeneratorScenario::applyActive);
        s.click(APPLY);
        s.check(
                "a body on the cube, none on the pyramid with nothing written, none on the root",
                ctx -> body(object(ctx, "Cube"))
                        && colliders(object(ctx, "Cube")).size() == 1
                        && !body(object(ctx, "Pyramid"))
                        && !body(EsUiTest.prefab(ctx).root()));
        s.step("undo the body", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check(
                "the cube bare again",
                ctx -> !body(object(ctx, "Cube"))
                        && colliders(object(ctx, "Cube")).isEmpty());
        s.settleMs(500).step("not a rigid body", ctx -> settings().rigidBody = false);
        s.timeoutMs(10_000).waitUntil("worked out again", ColliderGeneratorScenario::applyActive);
        s.step("select the prefab's root and the cube under it", ctx -> selectRows(ctx, "MeshPair", "Cube"));
        s.timeoutMs(10_000)
                .waitUntil(
                        "the cube once, as the root's: not a second time as its own",
                        ctx -> rows(ctx).size() == 2
                                && heading(ctx).startsWith("MeshPair and everything under it: 1 meshes, 1 colliders"));
        s.step("select nothing", ctx -> EsUiTest.prefab(ctx).clearSelection());
        s.timeoutMs(10_000).waitUntil("the whole prefab again", ctx -> rows(ctx).size() == 2 && applyActive(ctx));
        s.check(
                "worked out again, the cube still picked and the pyramid still left out",
                ctx -> picked(ctx).equals(List.of("Cube"))
                        && !used(ctx, "Pyramid")
                        && heading(ctx).contains("1 meshes left out"));

        s.click(APPLY);
        s.check(
                "the cube alone is written",
                ctx -> colliders(object(ctx, "Cube")).size() == 1
                        && colliders(object(ctx, "Pyramid")).isEmpty());
        s.step("undo the cube's", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.click("#es_collider_generator_use_Pyramid");
        s.check(
                "the pyramid's box ticked again",
                ctx -> used(ctx, "Pyramid")
                        && !heading(ctx).contains("left out")
                        && colliders(object(ctx, "Cube")).isEmpty());

        s.click(APPLY);
        // Buildable by default (doc 83), as the Solid preset's are
        s.check("the cube has a solid box and the pyramid a solid hull, both buildable, and nothing else", ctx -> {
            List<ColliderComponent> cube = colliders(object(ctx, "Cube"));
            List<ColliderComponent> pyramid = colliders(object(ctx, "Pyramid"));
            ctx.log("cube " + kinds(cube) + ", pyramid " + kinds(pyramid));
            return cube.size() == 1
                    && cube.get(0).shape().kind == EsShape.Kind.BOX
                    && pyramid.size() == 1
                    && pyramid.get(0).shape().kind == EsShape.Kind.CONVEX
                    && solid(cube.get(0))
                    && solid(pyramid.get(0))
                    && cube.get(0).isBuildable()
                    && pyramid.get(0).isBuildable()
                    && colliders(EsUiTest.prefab(ctx).root()).isEmpty()
                    && EsUiTest.prefab(ctx).root().getComponent(RigidBodyComponent.class) == null;
        });
        s.check("the box is the cube's own size, where the cube is", ctx -> {
            ColliderComponent box = colliders(object(ctx, "Cube")).get(0);
            var half = box.shape().halfExtents;
            ctx.log("half extents " + half + " at " + box.offset() + " turned " + box.rotationDegrees());
            return half.distance(0.5f, 0.5f, 0.5f) < 1e-3
                    && box.offset().length() < 1e-3
                    && box.rotationDegrees().length() < 1e-3;
        });

        s.step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check(
                "both are bare again",
                ctx -> colliders(object(ctx, "Cube")).isEmpty()
                        && colliders(object(ctx, "Pyramid")).isEmpty());
        s.step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo());
        s.check(
                "and back",
                ctx -> colliders(object(ctx, "Cube")).size() == 1
                        && colliders(object(ctx, "Pyramid")).size() == 1);
        s.step("undo again", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.check("the button still writes what it shows, after an undo", ctx -> applyActive(ctx));
        s.click(APPLY);
        s.check(
                "written again, once",
                ctx -> colliders(object(ctx, "Cube")).size() == 1
                        && colliders(object(ctx, "Pyramid")).size() == 1);
        s.click(APPLY);
        s.check(
                "pressed twice: the generated ones replaced, not doubled",
                ctx -> colliders(object(ctx, "Cube")).size() == 1
                        && colliders(object(ctx, "Pyramid")).size() == 1);

        EsUiTest.clickPoint(s, "the Tools menu again", ColliderGeneratorScenario::toolsTab);
        s.waitUntil("the menu is open again", ColliderGeneratorScenario::menuOpen);
        EsUiTest.clickMenuLeaf(s, "close it from the menu", "Collider Generator");
        s.check("closed, and its drawing taken out of the viewport", ctx -> {
            var tool = EditorTools.byId(TOOL);
            return tool != null
                    && EsUiTest.editor(ctx).toolsMenu().view(tool) == null
                    && EsUiTest.prefab(ctx).sceneView.adapter.overlay() == null;
        });
    }

    /**
     * The open editor's own Tools tab. By its editor rather than by a page-wide query, which found two where one was
     * drawn.
     */
    private static float[] toolsTab(TestContext ctx) {
        List<UIElement> tabs = EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx), "es_tools_menu");
        ctx.require("the editor has one Tools tab, found " + tabs.size(), tabs.size() == 1);
        UIElement tab = tabs.get(0);
        return new float[] {tab.getPositionX() + tab.getSizeWidth() / 2f, tab.getPositionY() + tab.getSizeHeight() / 2f
        };
    }

    private static boolean menuOpen(TestContext ctx) {
        return !ctx.query().select(".__menu_leaf-node__").list().isEmpty();
    }

    @Nullable
    private static ESObject object(TestContext ctx, String name) {
        var session = EsUiTest.prefab(ctx);
        if (session == null) {
            return null;
        }
        for (ESObject child : session.root().childObjects()) {
            if (child.name().equals(name)) {
                return child;
            }
        }
        return null;
    }

    private static List<ColliderComponent> colliders(@Nullable ESObject object) {
        List<ColliderComponent> out = new ArrayList<>();
        if (object != null) {
            object.components().forEach(component -> {
                if (component instanceof ColliderComponent collider) {
                    out.add(collider);
                }
            });
        }
        return out;
    }

    /** The generator's choices, the same object its view reads. */
    private static ColliderGeneratorSettings settings() {
        return EditorTools.settings(EditorTools.byId(TOOL), ColliderGeneratorSettings::new);
    }

    private static boolean body(@Nullable ESObject object) {
        return object != null && object.getComponent(RigidBodyComponent.class) != null;
    }

    private static boolean solid(ColliderComponent collider) {
        return CollisionProfiles.BLOCK_ALL.equals(collider.profile());
    }

    private static List<EsShape.Kind> kinds(List<ColliderComponent> colliders) {
        return colliders.stream().map(collider -> collider.shape().kind).toList();
    }

    /** What each of the generator's rows for an object with meshes says: not the rows of the objects above them. */
    private static List<String> rows(TestContext ctx) {
        List<String> out = new ArrayList<>();
        for (UIElement row : EsUiTest.descendantsWithIdPrefix(list(ctx), "es_collider_generator_row_")) {
            // the row's own words, not the hidden ones of the box beside them
            for (UIElement child : row.getChildren()) {
                if (child instanceof TextElement text
                        && text.getText().getString().contains(" (off by ")) {
                    out.add(text.getText().getString());
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static TreeList<? extends ITreeNode<ESObject, ?>> list(TestContext ctx) {
        return (TreeList<? extends ITreeNode<ESObject, ?>>)
                ctx.query().select(ROWS).list().get(0).element();
    }

    /** The Hierarchy rows of the objects called so selected together, as Ctrl-clicks on them leave them. */
    private static void selectRows(TestContext ctx, String... names) {
        var tree = EsUiTest.prefab(ctx).hierarchyView.treeList;
        List<String> wanted = List.of(names);
        var chosen = tree.getNodeUIs().keySet().stream()
                .filter(node -> wanted.contains(node.getKey().name()))
                .toList();
        ctx.require("a row for each of " + wanted, chosen.size() == wanted.size());
        tree.setSelected(chosen, true);
    }

    /** The names of the picked rows' objects. */
    private static List<String> picked(TestContext ctx) {
        return list(ctx).getSelected().stream()
                .map(node -> node.getKey().name())
                .toList();
    }

    /** Whether the box on the row of the object called {@code name} is ticked. */
    private static boolean used(TestContext ctx, String name) {
        var found = ctx.query().select("#es_collider_generator_use_" + name).list();
        return found.size() == 1 && ((Toggle) found.get(0).element()).getValue();
    }

    private static String heading(TestContext ctx) {
        return EsUiTest.textOf(ctx.query()
                .select("#es_collider_generator_heading")
                .list()
                .get(0)
                .element());
    }

    private static boolean applyActive(TestContext ctx) {
        var found = ctx.query().select(APPLY).list();
        return found.size() == 1 && found.get(0).element().isActive();
    }
}
