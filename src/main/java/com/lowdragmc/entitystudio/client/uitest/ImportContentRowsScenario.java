package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.importer.ImportSelection;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettingsEditor;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.VirtualScrollerView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A kind with more assets than the panel lists scrolls them in a list of its own, each row built as it comes into
 * view</b> (doc 45 §10): three hundred meshes, as a scene exported a part at a time has thousands, and five materials.
 * The materials are rows of the panel; of the meshes only the rows in view are built. A row ticked off is counted in
 * the kind's title, and built again off when it is scrolled away and back; the last row is built ticked at the end of
 * the list; the kind's switch reaches the rows in view.
 */
@LDLRegisterClient(
        name = "es_import_content_rows",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ImportContentRowsScenario implements UIScenario {

    private static final int MESHES = 300;
    private static final String FIRST = "Part_000";
    private static final String LAST = "Part_299";

    @Nullable
    private static ImportSelection selection;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "import").scenarioTimeoutMs(60_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // closed first: its rows read the selection every tick
        s.teardown("closed, nothing held", ctx -> {
            ctx.mc().setScreen(null);
            selection = null;
        });
        s.step("everything picked", ctx -> selection = ImportSelection.ALL);
        s.openModularUI("a model's contents, as the Inspector lists them", ctx -> new ModularUI(UI.of(contents())))
                .awaitModularUI()
                .timeoutMs(5_000)
                .waitUntil("the meshes' list built its first rows", ctx -> row(ctx, FIRST) != null);
        s.check("the five materials: a row each in the panel itself", ctx -> {
            int materials = rows(ctx, ImportedKind.MATERIAL).size();
            int lists = ctx.query().type(VirtualScrollerView.class).count();
            ctx.log(materials + " material row(s), " + lists + " list(s)");
            return materials == 5 && lists == 1;
        });
        s.check("of the three hundred meshes, only the rows in view built", ctx -> {
            int built = rows(ctx, ImportedKind.MESH).size();
            ctx.log(built + " mesh row(s) built, " + list(ctx).getMountedItemCount() + " mounted");
            return built > 0 && built <= 40 && list(ctx).getItemCount() == MESHES && row(ctx, LAST) == null;
        });
        s.check("the meshes' title counts all of them", ctx -> title(ctx).endsWith("(300/300)"));

        s.step("the first mesh ticked off", ctx -> row(ctx, FIRST).toggle.setOn(false, true));
        s.timeoutMs(5_000)
                .waitUntil(
                        "left out, and the title counts it",
                        ctx -> !selection.includes(ImportedKind.MESH, FIRST)
                                && title(ctx).endsWith("(299/300)"));
        // by its scroll bar: a layout puts the list back where the bar says
        s.step(
                "scrolled to the end of the list",
                ctx -> list(ctx).verticalScroller.setNormalizedValue(1f, true));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the last mesh's row built, ticked; the first one's gone",
                        ctx -> row(ctx, LAST) != null && row(ctx, LAST).toggle.isOn() && row(ctx, FIRST) == null);
        s.step("scrolled back", ctx -> list(ctx).scrollToTop());
        s.timeoutMs(5_000)
                .waitUntil(
                        "the first mesh's row built again, off",
                        ctx -> row(ctx, FIRST) != null
                                && !row(ctx, FIRST).toggle.isOn());
        s.step("every mesh switched off by the kind's switch", ctx -> {
            for (UIElement found : EsUiTest.descendantsWithIdPrefix(
                    ctx.requireUI().ui.rootElement, "es_import_kind_" + ImportedKind.MESH.folder)) {
                if (found instanceof BooleanConfigurator all) {
                    all.toggle.setOn(false, true);
                    return;
                }
            }
            ctx.require("the meshes' switch", false);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "none of them counted, the rows in view off",
                        ctx -> title(ctx).endsWith("(0/300)")
                                && row(ctx, "Part_001") != null
                                && !row(ctx, "Part_001").toggle.isOn());
    }

    private static UIElement contents() {
        List<String> meshes = new ArrayList<>();
        for (int i = 0; i < MESHES; i++) {
            meshes.add(String.format("Part_%03d", i));
        }
        ConfiguratorGroup group = new ConfiguratorGroup();
        // open, as the Inspector's is: a folded group's kinds are not shown, and not ticked
        group.setCollapse(false);
        ImportSettingsEditor.addContentRows(
                group,
                () -> selection,
                now -> selection = now,
                Map.of(
                        ImportedKind.MESH,
                        meshes,
                        ImportedKind.MATERIAL,
                        List.of("Wood", "Stone", "Iron", "Glass", "Cloth")),
                (kind, name) -> Component.literal(name));
        UIElement root = new UIElement().layout(layout -> layout.width(280).height(480));
        root.addChild(group);
        return root;
    }

    private static List<BooleanConfigurator> rows(TestContext ctx, ImportedKind kind) {
        List<BooleanConfigurator> rows = new ArrayList<>();
        for (UIElement found :
                EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_import_item_" + kind.folder)) {
            if (found instanceof BooleanConfigurator row) {
                rows.add(row);
            }
        }
        return rows;
    }

    @Nullable
    private static BooleanConfigurator row(TestContext ctx, String mesh) {
        String id = ImportSettingsEditor.itemId(ImportedKind.MESH, mesh);
        for (BooleanConfigurator row : rows(ctx, ImportedKind.MESH)) {
            if (id.equals(row.getId())) {
                return row;
            }
        }
        return null;
    }

    private static VirtualScrollerView<?> list(TestContext ctx) {
        return (VirtualScrollerView<?>)
                ctx.query().type(VirtualScrollerView.class).list().getFirst().element();
    }

    private static String title(TestContext ctx) {
        for (UIElement found : EsUiTest.descendantsWithIdPrefix(
                ctx.requireUI().ui.rootElement, "es_import_group_" + ImportedKind.MESH.folder)) {
            if (found instanceof ConfiguratorGroup group) {
                return group.getLabel().getString();
            }
        }
        return "";
    }
}
