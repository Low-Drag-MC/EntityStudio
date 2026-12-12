package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.editor.ClipboardManager;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3f;

/**
 * <b>What the Inspector changes is in the History as the author did it</b>: a component's switch is a step and its undo
 * switches it back; one change to a list's item is one step, not two; a paste onto a row is a step; two separate edits
 * of the same box are two steps, while the edits of one gesture stay one.
 */
@LDLRegisterClient(
        name = "es_inspector_history",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class InspectorHistoryScenario implements UIScenario {

    private static final String SUBJECT = "es.inspector_history.subject";
    private static final String STEPS = "es.inspector_history.steps";

    private static final String SWITCH = "#es_component_enabled_" + BlockRendererComponent.TYPE;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "history").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // in a prefab file, not added to an open document: an undo that reaches the History's first entry puts the
        // document back as it was opened
        EsUiTest.openEditorWithPrefab(
                s,
                "uitest_inspector_history",
                () -> {
                    ESObject root = new ESObject("InspectorHistory");
                    ESObject subject = new ESObject("HistorySubject");
                    subject.addComponent(new BlockRendererComponent()).setBlockState(Blocks.STONE.defaultBlockState());
                    subject.addComponent(new HUDComponent()).setHiddenGuiLayers(List.of("minecraft:hotbar"));
                    root.addChild(subject);
                    return root;
                },
                "HistorySubject");
        s.step("an object drawing a block, with a HUD that hides the hotbar; selected", ctx -> {
            ESObject subject = EsUiTest.editor(ctx).prefabRoot().findByName("HistorySubject");
            ctx.put(SUBJECT, subject);
            EsUiTest.bringToFront(EsUiTest.editor(ctx).inspectorView);
            EsUiTest.prefab(ctx).hierarchyView.select(subject);
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "the Inspector on it, the block's switch drawn",
                        ctx -> inspected(ctx) == subject(ctx)
                                && !ctx.query().select(SWITCH).list().isEmpty());

        // ---- a component's switch ----
        s.step("note the History", InspectorHistoryScenario::remember);
        EsUiTest.clickPoint(s, "click the block's switch", EsUiTest.at(SWITCH));
        s.timeoutMs(3_000)
                .waitUntil("the block switched off", ctx -> !block(ctx).isEnabled())
                .check("as one History step", ctx -> added(ctx) == 1)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000).waitUntil("on again", ctx -> block(ctx).isEnabled());

        // ---- one item of a list ----
        s.step("note the History; pick another layer in the list's one row", ctx -> {
            remember(ctx);
            List<SearchComponentConfigurator> rows = new ArrayList<>();
            for (var list :
                    EsUiTest.descendantsOfType(EsUiTest.editor(ctx).inspectorView, ArrayConfiguratorGroup.class)) {
                rows.addAll(EsUiTest.descendantsOfType(list, SearchComponentConfigurator.class));
            }
            ctx.log("layer rows in lists: " + rows.size());
            ctx.require("one layer row in the Inspector's lists", rows.size() == 1);
            @SuppressWarnings("unchecked")
            var row = (SearchComponentConfigurator<String>) rows.getFirst();
            row.searchComponent.setSelected("minecraft:crosshair", true);
        });
        s.check("the list holds the new layer", ctx -> hud(ctx).hiddenGuiLayers()
                        .equals(List.of("minecraft:crosshair")))
                .check("as one History step", ctx -> {
                    ctx.log("steps added: " + added(ctx));
                    return added(ctx) == 1;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check(
                        "the hotbar back, in that one undo",
                        ctx -> hud(ctx).hiddenGuiLayers().equals(List.of("minecraft:hotbar")) && added(ctx) == 0);

        // ---- a paste onto a row ----
        s.step("note the History; a position on the clipboard", ctx -> {
            remember(ctx);
            ClipboardManager.INSTANCE.copyDirect(new Vector3f(1f, 2f, 3f));
        });
        EsUiTest.rightClickPoint(s, "right-click the Position row's name", ctx -> {
            ElementBounds bounds = ElementBounds.of(positionRow(ctx).label);
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "its menu opens",
                        ctx -> !ctx.query().select(".__menu_leaf-node__").list().isEmpty());
        EsUiTest.clickMenuLeaf(
                s,
                "pick Paste",
                Component.translatable("ldlib.gui.editor.menu.paste.type", Vector3f.class.getSimpleName())
                        .getString());
        s.timeoutMs(3_000)
                .waitUntil(
                        "pasted",
                        ctx -> subject(ctx).transform().localPosition().equals(new Vector3f(1f, 2f, 3f)))
                .check("as one History step", ctx -> added(ctx) == 1)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check(
                        "back where it was",
                        ctx -> subject(ctx).transform().localPosition().equals(new Vector3f()));

        // ---- the same box, twice ----
        s.step("note the History; type 4 into X", ctx -> {
            remember(ctx);
            xBox(ctx).textField.setText("4", true);
        });
        s.check("one step", ctx -> added(ctx) == 1);
        EsUiTest.clickPoint(
                s, "click the object's name, as moving on to the box again does", EsUiTest.at("#es_object_name"));
        s.step("type 5 into X", ctx -> xBox(ctx).textField.setText("5", true))
                .check("a second step: a separate edit", ctx -> {
                    ctx.log("steps added: " + added(ctx));
                    return added(ctx) == 2;
                })
                .step(
                        "type 6 into X with no click between",
                        ctx -> xBox(ctx).textField.setText("6", true))
                .check("still two: one gesture is one step", ctx -> added(ctx) == 2)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("4 again", ctx -> subject(ctx).transform().localPosition().x == 4f)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("0 again", ctx -> subject(ctx).transform().localPosition().x == 0f);

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static void remember(TestContext ctx) {
        ctx.put(STEPS, EsUiTest.editor(ctx).historyView.getUndoStack().size());
    }

    private static int added(TestContext ctx) {
        return EsUiTest.editor(ctx).historyView.getUndoStack().size() - ctx.<Integer>get(STEPS);
    }

    private static ESObject subject(TestContext ctx) {
        return ctx.get(SUBJECT);
    }

    private static BlockRendererComponent block(TestContext ctx) {
        return subject(ctx).getComponent(BlockRendererComponent.class);
    }

    private static HUDComponent hud(TestContext ctx) {
        return subject(ctx).getComponent(HUDComponent.class);
    }

    private static ESObject inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof ESObjectInspector shown
                ? shown.object()
                : null;
    }

    private static Configurator positionRow(TestContext ctx) {
        for (Configurator row : EsUiTest.descendantsOfType(EsUiTest.editor(ctx).inspectorView, Configurator.class)) {
            if ("t".equals(ESObjectInspector.transformKeyOf(row))) {
                return row;
            }
        }
        ctx.require("the Inspector has a Position row", false);
        return null;
    }

    private static NumberConfigurator xBox(TestContext ctx) {
        var boxes = EsUiTest.descendantsOfType(positionRow(ctx), NumberConfigurator.class);
        ctx.require("the Position row has its three boxes", boxes.size() == 3);
        return boxes.getFirst();
    }
}
