package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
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
import java.util.Optional;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The Hierarchy's search: only the objects whose name has the text, with what is under them and the objects they are
 * under, unfolded to — the one selected staying selected while hidden, and every row back when the text is cleared.
 *
 * <p>The arms are under a folded Body, so finding them has to unfold it.
 */
@LDLRegisterClient(
        name = "es_hierarchy_search",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HierarchySearchScenario implements UIScenario {

    private static final String PREFAB = "es.hs_prefab";
    private static final String BEFORE = "es.hs_before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "hierarchy")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800).step("a prefab: Body with two arms, a hand on one, and a Camera", ctx -> {
            ESObject root = new ESObject("SearchSubject");
            ESObject body = new ESObject("Body");
            ESObject left = new ESObject("Arm_L");
            left.addChild(new ESObject("Hand_L"));
            body.addChild(left);
            body.addChild(new ESObject("Arm_R"));
            root.addChild(body);
            root.addChild(new ESObject("Camera"));
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_hierarchy_search", root));
        });
        s.step("open it", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
                    ctx.put(BEFORE, Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open the editor asks whether to save it: no — whenever the question is up
        s.timeoutMs(10_000).waitUntil("the prefab is in the editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            Optional<ESObject> before = ctx.get(BEFORE);
            return root != null
                    && (before == null || before.isEmpty() || before.get() != root)
                    && root.findByName("Camera") != null
                    && ctx.query().type(Dialog.class).count() == 0;
        });
        s.step("select the Camera", ctx -> EsUiTest.editor(ctx).hierarchyView.select(object(ctx, "Camera")));
        s.timeoutMs(3_000)
                .waitUntil(
                        "Body folded, its arms not drawn, the Camera shown",
                        ctx -> shown(ctx, "Body") && row(ctx, "Arm_L") == null && shown(ctx, "Camera"));

        s.typeInto("#es_hierarchy_search", "arm");
        s.timeoutMs(3_000)
                .waitUntil(
                        "the arms found, Body unfolded to them and kept above them, the Camera hidden",
                        ctx -> shown(ctx, "Arm_L")
                                && shown(ctx, "Arm_R")
                                && shown(ctx, "Body")
                                && shown(ctx, "SearchSubject")
                                && !shown(ctx, "Camera"))
                .check(
                        "the hidden Camera still selected",
                        ctx -> EsUiTest.editor(ctx).hierarchyView.treeList.getSelected().stream()
                                .anyMatch(node -> node.getKey() == object(ctx, "Camera")))
                .step("unfold Arm_L", ctx -> {
                    var tree = EsUiTest.editor(ctx).hierarchyView.treeList;
                    tree.getNodeUIs().keySet().stream()
                            .filter(node -> node.getKey().name().equals("Arm_L"))
                            .findFirst()
                            .ifPresent(tree::expandNode);
                });
        s.timeoutMs(3_000)
                .waitUntil(
                        "the hand under a found arm shown, though it is not found itself", ctx -> shown(ctx, "Hand_L"))
                .screenshot("hs_01_arm");
        // the search field has the keys: Ctrl+D there is not the Hierarchy's Duplicate of the selected Camera
        s.key(GLFW.GLFW_KEY_D, Keys.MOD_CONTROL)
                .settleMs(300)
                .step("let it go through", ctx -> {})
                .check("Ctrl+D in the search duplicated nothing", ctx -> {
                    int count = count(EsUiTest.editor(ctx).prefabRoot());
                    ctx.log("objects: " + count);
                    return count == 6;
                });
        s.typeInto("#es_hierarchy_search", "body > hand");
        s.timeoutMs(3_000)
                .waitUntil(
                        "a path: the hand under Body, with the arm it is on; the other arm and the Camera hidden",
                        ctx -> shown(ctx, "Hand_L")
                                && shown(ctx, "Arm_L")
                                && !shown(ctx, "Arm_R")
                                && !shown(ctx, "Camera"));
        s.typeInto("#es_hierarchy_search", "");
        s.timeoutMs(3_000)
                .waitUntil(
                        "cleared: every row back",
                        ctx -> shown(ctx, "Arm_L") && shown(ctx, "Body") && shown(ctx, "Camera"))
                .screenshot("hs_02_cleared");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefab this wrote", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
    }

    private static int count(ESObject object) {
        int count = 1;
        for (ESObject child : object.childObjects()) {
            count += count(child);
        }
        return count;
    }

    private static ESObject object(TestContext ctx, String name) {
        return EsUiTest.editor(ctx).prefabRoot().findByName(name);
    }

    /** The row drawn for the object named {@code name}, or null while there is none (under a fold). */
    @Nullable
    private static UIElement row(TestContext ctx, String name) {
        for (var row : EsUiTest.editor(ctx).hierarchyView.treeList.getNodeUIs().entrySet()) {
            if (row.getKey().getKey().name().equals(name)) {
                return row.getValue();
            }
        }
        return null;
    }

    private static boolean shown(TestContext ctx, String name) {
        UIElement row = row(ctx, name);
        return row != null && row.isDisplayed();
    }
}
