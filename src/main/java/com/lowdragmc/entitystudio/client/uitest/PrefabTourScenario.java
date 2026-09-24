package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.view.ESObjectTreeNode;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * <b>A tour of the nested prefab UI, a screenshot at every stop</b> (doc 42 §6, §8) — for a person to
 * look at, not a sweep to run: it is in a group of its own.
 *
 * <p>A knight holding a sword that it overrides every way an occurrence can — a value, an object added,
 * a component taken off, an override of the gem the sword itself nests — a pet that is a model prefab's
 * occurrence, and a nested prefab this machine does not have. Then each thing an author meets: the
 * Hierarchy's colours and marks, the Inspector's marked rows and prefab header, the row menu, the
 * Overrides list, the Prefab menus at each kind of row, the Ctrl-drop menu, Create Prefab Variant, and
 * a variant open as a document.
 */
@LDLRegisterClient(name = "es_prefab_tour", group = "entitystudio_tour", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabTourScenario implements UIScenario {

    private static final ResourceLocation GEM = PrefabLoader.defaultId("uitest_tour_gem");
    private static final ResourceLocation SWORD = PrefabLoader.defaultId("uitest_tour_sword");
    private static final ResourceLocation KNIGHT = PrefabLoader.defaultId("uitest_tour_knight");
    private static final ResourceLocation VARIANT = PrefabLoader.defaultId("uitest_tour_sword_variant");
    private static final ResourceLocation MODEL = PrefabLoader.defaultId("model/uitest_tour_fox");
    private static final ResourceLocation MISSING = PrefabLoader.defaultId("uitest_tour_missing");
    private static final String BEFORE = "es.tour.before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "tour").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        s.step("write the prefabs", ctx -> {
            var library = NestedPrefabEditing.library();
            ctx.require("the editor's library is installed", library != null);
            ESObject gem = new ESObject("Gem");
            gem.addComponent(new MeshRendererComponent());
            library.write(GEM, PrefabFile.toTag(gem));

            ESObject sword = new ESObject("Sword");
            sword.addComponent(new MeshRendererComponent());
            ESObject blade = new ESObject("Blade");
            blade.addComponent(new MeshRendererComponent());
            sword.addChild(blade);
            ESObject guard = new ESObject("Guard");
            sword.addChild(guard);
            ctx.require("the gem nested in the sword", PrefabUtility.instantiatePrefab(guard, GEM, library) != null);
            library.write(SWORD, PrefabFile.toTag(sword));

            ESObject fox = new ESObject("Fox");
            fox.addComponent(new MeshRendererComponent());
            fox.addChild(new ESObject("Tail"));
            library.write(MODEL, PrefabFile.modelTag(fox, "uitest_tour_fox.glb"));

            ESObject knight = new ESObject("Knight");
            ESObject hand = new ESObject("Hand");
            knight.addChild(hand);
            ESObject held = PrefabUtility.instantiatePrefab(hand, SWORD, library);
            ctx.require("the sword placed", held != null);
            // every kind of override an occurrence has
            held.findByName("Blade").getComponent(MeshRendererComponent.class).setGpuInstancing(false);
            held.findByName("Blade").addChild(new ESObject("Tassel"));
            held.removeComponent(held.getComponent(MeshRendererComponent.class));
            held.findByName("Gem").getComponent(MeshRendererComponent.class).setGpuInstancing(false);
            ESObject pet = PrefabUtility.instantiatePrefab(knight, MODEL, library);
            ctx.require("the model placed", pet != null);
            pet.setName("Pet");
            pet.findByName("Tail").setName("Stub");
            CompoundTag file = PrefabFile.toTag(knight);
            file.getCompound("root").getList("children", Tag.TAG_COMPOUND)
                    .add(PrefabInstanceRecord.of(MISSING, UUID.randomUUID()).write());
            library.write(KNIGHT, file);

            if (!library.exists(VARIANT)) {
                PrefabUtility.createVariant(SWORD, VARIANT, library);
            }
        });
        open(s, "open the knight", KNIGHT, "Hand");
        s.step("unfold every row", ctx -> unfoldAll(ctx));

        // ---- the Hierarchy and the Inspector of an overridden object
        s.step("select the blade", ctx -> EsUiTest.editor(ctx).hierarchyView.select(sword(ctx).findByName("Blade")))
                .waitUntil("the Inspector shows the blade", ctx -> inspected(ctx) == sword(ctx).findByName("Blade"));
        s.click("#es_component_icon_mesh_renderer");
        s.waitUntil("the renderer's rows are laid out", ctx -> ElementBounds.of(instancingRow(ctx).label).width() > 0);
        pause(s, "let it draw", 300);
        s.screenshot("hierarchy_marks_and_inspector_overridden_rows");

        s.step("right-click the instancing row", ctx -> {
            var bounds = ElementBounds.of(instancingRow(ctx).label);
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_RIGHT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_RIGHT);
        });
        s.waitUntil("the row's menu is open", ctx -> !EsUiTest.menuLeaves(ctx).isEmpty());
        pause(s, "let it draw", 200);
        s.screenshot("row_menu_revert_and_apply");
        s.step("close the menu", ctx -> closeMenus(ctx));

        // ---- the top of the occurrence: its prefab header and a component it took off
        s.step("select the sword", ctx -> EsUiTest.editor(ctx).hierarchyView.select(sword(ctx)))
                .waitUntil("the Inspector shows its prefab header", ctx -> ctx.query().select("#es_prefab_overrides").count() == 1);
        pause(s, "let it draw", 300);
        s.screenshot("occurrence_header_and_removed_component");

        EsUiTest.clickPoint(s, "open the Overrides list", EsUiTest.at("#es_prefab_overrides"));
        s.waitUntil("the Overrides list is open", ctx -> ctx.query().select("#es_overrides_revert_all").count() == 1);
        pause(s, "let it draw", 300);
        s.screenshot("overrides_list");
        s.step("close the list", ctx -> closeDialogs(ctx));

        prefabMenu(s, "the sword's", "#es_hier_Sword", "occurrence_prefab_menu");
        prefabMenu(s, "the gem's (a prefab the sword nests)", "#es_hier_Gem", "nested_object_apply_levels");
        prefabMenu(s, "the pet's (a model prefab)", "#es_hier_Pet", "model_prefab_menu");

        s.step("select the pet", ctx -> EsUiTest.editor(ctx).hierarchyView.select(root(ctx).findByName("Pet")))
                .waitUntil("the Inspector shows its prefab header", ctx -> ctx.query().select("#es_prefab_overrides").count() == 1);
        EsUiTest.clickPoint(s, "open the pet's Overrides list", EsUiTest.at("#es_prefab_overrides"));
        s.waitUntil("the Overrides list is open", ctx -> ctx.query().select("#es_overrides_revert_all").count() == 1);
        pause(s, "let it draw", 300);
        s.screenshot("model_prefab_overrides_list");
        s.step("close the list", ctx -> closeDialogs(ctx));

        prefabMenu(s, "the hand's (an object of the knight's own)", "#es_hier_Hand", "plain_object_replace_reconnect");

        // ---- Ctrl held while dropping a prefab on a row: Unity's drop menu
        s.step("arm a drag of the gem's file", ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(GEM), "gem"));
        s.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Sword");
        s.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
        s.waitUntil("the drop menu is open", ctx -> !EsUiTest.menuLeaves(ctx).isEmpty());
        pause(s, "let it draw", 200);
        s.screenshot("ctrl_drop_menu");
        s.step("close the menu", ctx -> closeMenus(ctx));

        // ---- the asset browser's menu of a prefab file
        s.step("show the prefabs folder in the asset browser", ctx -> {
            var editor = EsUiTest.editor(ctx);
            editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
            editor.resourceView.getAssetBrowser().openDirectory(PrefabLoader.folderFor(PrefabLoader.DEFAULT_NAMESPACE));
        });
        s.waitUntil("the sword's file is in the grid", ctx -> browserCell(ctx, "uitest_tour_sword.esprefab") != null);
        EsUiTest.rightClickPoint(s, "right-click the sword's file", cell("uitest_tour_sword.esprefab"));
        s.waitUntil("its menu is open", ctx -> !EsUiTest.menuLeaves(ctx).isEmpty());
        pause(s, "let it draw", 200);
        s.screenshot("asset_browser_create_prefab_variant");
        s.step("close the menu", ctx -> closeMenus(ctx));

        // ---- a variant, open as a document: its root is an occurrence of the sword
        open(s, "open the sword's variant", VARIANT, "Blade");
        s.step("unfold every row, and select the root", ctx -> {
            unfoldAll(ctx);
            EsUiTest.editor(ctx).hierarchyView.select(root(ctx));
        }).waitUntil("the Inspector shows the variant's header", ctx -> ctx.query().select("#es_prefab_overrides").count() == 1);
        pause(s, "let it draw", 300);
        s.screenshot("variant_document");

        s.teardown("delete what this wrote", ctx -> {
            for (ResourceLocation id : List.of(GEM, SWORD, KNIGHT, VARIANT, MODEL)) {
                File file = PrefabLoader.fileFor(id);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
    }

    /** Right-clicks a row, opens its Prefab submenu, and takes a picture of it. */
    private static void prefabMenu(ScenarioBuilder s, String whose, String row, String shot) {
        s.step("put " + whose + " row on screen", ctx -> closeMenus(ctx));
        EsUiTest.rightClickPoint(s, "right-click " + whose + " row", EsUiTest.at(row));
        EsUiTest.hoverMenuBranch(s, "open " + whose + " Prefab menu", "Prefab");
        s.waitUntil(whose + " Prefab menu is open", ctx -> EsUiTest.menuLeaves(ctx).size() > 1);
        pause(s, "let it draw", 200);
        s.screenshot(shot);
        s.step("close " + whose + " menu", ctx -> closeMenus(ctx));
    }

    private static void open(ScenarioBuilder s, String label, ResourceLocation id, String childName) {
        s.step(label, ctx -> {
            var file = PrefabLoader.fileFor(id);
            ctx.put(BEFORE, java.util.Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
            try {
                EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
            } catch (Exception e) {
                ctx.require("the prefab opened: " + e, false);
            }
        }).settleMs(300);
        s.step(label + " :here, not in a new editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
        });
        s.waitUntil(label + " :read from the file", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            java.util.Optional<ESObject> before = ctx.get(BEFORE);
            return root != null && (before == null || before.isEmpty() || before.get() != root)
                    && root.findByName(childName) != null && ctx.query().type(Dialog.class).count() == 0;
        });
    }

    private static void pause(ScenarioBuilder s, String label, long ms) {
        s.step(label + " :from now", ctx -> ctx.put("es.tour.pause", System.currentTimeMillis()));
        s.waitUntil(label, ctx -> {
            long since = ctx.get("es.tour.pause");
            return System.currentTimeMillis() - since >= ms;
        });
    }

    private static ESObject root(TestContext ctx) {
        return EsUiTest.editor(ctx).prefabRoot();
    }

    private static ESObject sword(TestContext ctx) {
        return root(ctx).findByName("Hand").childObjects().getFirst();
    }

    @Nullable
    private static ESObject inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                ? shown.object() : null;
    }

    private static BooleanConfigurator instancingRow(TestContext ctx) {
        for (var ref : ctx.query("*").type(BooleanConfigurator.class).list()) {
            var row = (BooleanConfigurator) ref.element();
            if (row.getSourceField() != null && row.getSourceField().getName().equals("gpuInstancing") && row.isDisplayed()) {
                return row;
            }
        }
        ctx.require("the Inspector has the instancing row", false);
        throw new IllegalStateException();
    }

    private static void unfoldAll(TestContext ctx) {
        EsUiTest.editor(ctx).hierarchyView.treeList.expandAllNodesIf(new ESObjectTreeNode(root(ctx)), node -> true);
    }

    private static void closeMenus(TestContext ctx) {
        for (var menu : ctx.query().type(Menu.class).list()) {
            menu.element().removeSelf();
        }
    }

    private static void closeDialogs(TestContext ctx) {
        for (var dialog : ctx.query().type(Dialog.class).list()) {
            ((Dialog) dialog.element()).close();
        }
    }

    @Nullable
    private static UIElement browserCell(TestContext ctx, String name) {
        for (var ref : ctx.query().select(".__asset-browser_entry__").list()) {
            if (ref.element().isDisplayed() && EsUiTest.textOf(ref.element()).equals(name)) {
                return ref.element();
            }
        }
        return null;
    }

    private static Function<TestContext, float[]> cell(String name) {
        return ctx -> {
            UIElement cell = browserCell(ctx, name);
            ctx.require("the grid shows " + name, cell != null);
            var bounds = ElementBounds.of(cell);
            return new float[]{bounds.centerX(), bounds.centerY()};
        };
    }
}
