package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.configurator.UIRefConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.editor.view.UIEditorView;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A world UI made without code</b>: a UI asset from the library, picked in the Inspector, saved
 * into a prefab and mounted on a mob.
 *
 * <p>Every other world-UI scenario draws an interface registered in Java, so until this one the
 * library half — the half an author reaches for first — had never been run at all: nothing had ever
 * looked a template up, built it, or drawn it. So this walks the author's whole path, through the
 * controls they use:
 *
 * <ol>
 *   <li>a UI asset is made and opened in LDLib2's own designer, the way a double-click opens it,
 *       and the designer is seen to hold it;</li>
 *   <li>a World UI is added to a prefab and the asset is picked through the Inspector's row — the
 *       row, its menu, the library dialog and its confirm button, which is the only path that turns
 *       the picked <i>value</i> back into the <i>reference</i> the component stores;</li>
 *   <li>the prefab is saved, the editor closed, and the prefab mounted on a villager.</li>
 * </ol>
 *
 * <p>⚠️ The panel is solid bar red, the colour {@link WorldUIPixels} counts, so "it is drawn" is a
 * number rather than a look — and the preview is measured before the pick as well as after, so a
 * gizmo or anything else red that happens to be in the viewport cannot pass for the panel.
 */
@LDLRegisterClient(name = "es_world_ui_template", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUITemplateScenario implements UIScenario {

    private static final String ASSET_NAME = "uitest_world_panel";
    private static final ResourceLocation PREFAB = PrefabLoader.defaultId("uitest_world_ui_template");

    private static final String PATH = "es.world_ui_template.path";
    private static final String ANCHOR = "es.world_ui_template.anchor";
    private static final String RED_BEFORE = "es.world_ui_template.red_before";
    private static final int TOLERANCE = 24;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ui", "world").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        // ---- 1. a UI asset, opened in the designer an author edits it with
        s.settleMs(600).step("make a panel in the UI library and open it for editing", ctx ->
                        ctx.put(PATH, EsUiTest.addAndOpen(ctx, UIResource.INSTANCE, ASSET_NAME,
                                UITemplate.of(redPanel()))))
                .settleMs(800)
                .check("LDLib2's UI designer opened a tab for it", ctx -> designer(ctx) != null)
                // ⚠️ A tab, left BEHIND the Scene: LDLib2's UI container places the view and does not
                // select it, where every EntityStudio container brings its own forward. So the tab is
                // pressed here as an author would have to — and the finding is in the roadmap rather
                // than papered over by the test.
                .step("bring the designer's tab forward, as the author has to", ctx -> EsUiTest.bringToFront(designer(ctx)))
                .settleMs(600)
                .screenshot("world_ui_template_designer")
                .check("and it shows the asset", ctx -> {
                    int red = EsUiTest.countPixels(designer(ctx), ColorPattern.RED.color, TOLERANCE);
                    ctx.log("panel pixels in the designer: " + red);
                    return red > 200;
                })
                .step("back to the Scene", ctx -> EsUiTest.bringToFront(EsUiTest.editor(ctx).sceneView))
                .settleMs(400)
                // ⚠️ What WorldUIs relies on to tell "the author re-saved this" from "the same asset,
                // another frame": a lookup that handed back a fresh copy would rebuild the whole
                // interface at every check, once a second, losing whatever its elements held.
                .check("the library hands back one instance for it, however often it is asked", ctx -> {
                    UITemplate first = ESAssets.client().get(ESAssetKinds.UI, ref(ctx));
                    UITemplate second = ESAssets.client().get(ESAssetKinds.UI, ref(ctx));
                    ctx.log("resolved " + ref(ctx) + " to " + first + " and " + second);
                    return first != null && first == second;
                });

        // ---- 2. picked for a World UI through the Inspector's own row
        s.step("put a World UI in the open prefab, with nothing picked yet", ctx -> {
                    var editor = EsUiTest.editor(ctx);
                    ESObject root = editor.prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject anchor = new ESObject("PanelUI");
                    anchor.transform().localPosition().set(0f, 1f, 0f);
                    WorldUIComponent ui = new WorldUIComponent();
                    ui.setDrawSize(64, 16);
                    ui.setPivot(0.5f, 0.5f);
                    ui.setFacing(WorldUIFacing.BILLBOARD);
                    // mounted, this sits inside the villager's body; seen through it, it is measurable
                    ui.setDepthTest(false);
                    anchor.addComponent(ui);
                    root.addChild(anchor);
                    ctx.put(ANCHOR, anchor);
                    editor.onObjectSelected(anchor);
                }).settleMs(800)
                .step("measure the preview before anything is picked", ctx -> ctx.put(RED_BEFORE, previewRed(ctx)));
        // A new component's group opens folded, as Unity's does, so its rows are laid out at nothing
        // until somebody opens it — the name on the header bar is what opens it.
        EsUiTest.clickPoint(s, "unfold the World UI in the Inspector", ctx -> {
            var icons = EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx).rootWindow,
                    "es_component_icon_" + WorldUIComponent.TYPE);
            ctx.require("the Inspector has a World UI header", icons.size() == 1);
            UIElement icon = icons.get(0);
            // past the icon and the enabled switch, onto the name
            return new float[]{icon.getPositionX() + icon.getSizeWidth() + 30f,
                    icon.getPositionY() + icon.getSizeHeight() / 2f};
        });
        s.settleMs(300);
        EsUiTest.clickPoint(s, "press the Inspector's UI row", ctx -> {
            // ⚠️ The one that is laid out. The tree can hold more than one UI row — the first the
            // walk met was 0 by 0, not on screen at all — and a press aimed at it lands on nothing.
            List<UIElement> shown = new ArrayList<>();
            List<UIRefConfigurator> rows = allOfType(EsUiTest.editor(ctx).rootWindow, UIRefConfigurator.class);
            for (UIRefConfigurator row : rows) {
                for (UIElement pick : EsUiTest.descendantsWithIdPrefix(row, "es_asset_pick")) {
                    ctx.log("UI row " + row.getParent() + " picker " + pick.getSizeWidth() + "x"
                            + pick.getSizeHeight() + " at " + pick.getPositionX() + "," + pick.getPositionY()
                            + " displayed=" + pick.isDisplayed());
                    if (pick.getSizeWidth() > 0 && pick.getSizeHeight() > 0) {
                        shown.add(pick);
                    }
                }
            }
            ctx.require("exactly one UI row is on screen (found " + shown.size() + ")", shown.size() == 1);
            return EsUiTest.clickPointInside(ctx, "the UI row's picker box", shown.get(0), shown.get(0));
        });
        s.settleMs(300)
                .check("it offers the library beside the interfaces built in code", ctx -> {
                    var said = EsUiTest.menuLeaves(ctx);
                    ctx.log("menu leaves " + said + ", branches " + EsUiTest.menuBranches(ctx));
                    return said.stream().anyMatch(entry -> entry.contains("Browse Library"));
                });
        EsUiTest.clickMenuLeaf(s, "choose the library over the interfaces built in code", "Browse Library");
        s.settleMs(400).step("pick the panel in the library dialog", ctx -> {
                    var dialogs = ctx.query().type(Dialog.class).list();
                    ctx.require("the library dialog opened", !dialogs.isEmpty());
                    ResourceContainer<?> library = firstOfType(dialogs.get(0).element(), ResourceContainer.class);
                    ctx.require("the dialog lists the library", library != null);
                    ctx.require("the panel is in it", library.locateResource(ctx.<IResourcePath>get(PATH), true));
                })
                .settleMs(200);
        EsUiTest.clickPoint(s, "confirm the pick", EsUiTest.at(".__confirm-button__"));
        s.settleMs(1000)
                .check("the dialog closed", ctx -> ctx.query().type(Dialog.class).count() == 0)
                .check("the component now names the asset by its path", ctx -> {
                    String stored = component(ctx).template().ref();
                    ctx.log("the component stores '" + stored + "', the asset is '" + ref(ctx) + "'");
                    return ref(ctx).equals(stored);
                })
                .check("and the preview draws it", ctx -> {
                    int before = ctx.get(RED_BEFORE);
                    int after = previewRed(ctx);
                    ctx.log("panel pixels in the preview: before the pick=" + before + " after=" + after);
                    return after - before > 200;
                })
                .screenshot("world_ui_template_preview");

        // ---- 3. saved into a prefab, mounted on a mob, drawn in the world
        s.step("save the prefab", ctx -> ctx.check("the prefab was written",
                        PrefabLoader.write(PREFAB, EsUiTest.editor(ctx).prefabRoot())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null))
                .settleMs(400);
        WorldUIFixture.spawnSubject(s, PREFAB.toString())
                .check("the mounted tree names the same asset", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    return ui != null && ref(ctx).equals(ui.template().ref());
                })
                .check("and draws it over the mob", ctx -> {
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("panel pixels in the world: " + red);
                    return red > 200;
                })
                .screenshot("world_ui_template_world");

        WorldUIFixture.cleanUp(s);
        // ⚠️ Both files, and as teardowns: a fixture that writes assets and leaves them is a later
        // run's input — the parallel shards keep their library between runs.
        s.teardown("take the prefab and the UI asset back out", ctx -> {
            if (!PrefabLoader.fileFor(PREFAB).delete()) {
                ctx.log("no prefab to delete at " + PrefabLoader.fileFor(PREFAB));
            }
            IResourcePath path = ctx.get(PATH);
            var provider = EsUiTest.fileProvider(UIResource.INSTANCE);
            if (path != null && provider != null) {
                provider.removeResource(path);
            }
        });
        s.teardown("close the editor if it is still open", ctx -> ctx.mc().setScreen(null));
    }

    /** A panel the size of its canvas, in the one colour the pixel counters look for. */
    private static UIElement redPanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        root.style(style -> style.backgroundTexture(new ColorRectTexture(ColorPattern.RED.color)));
        return root;
    }

    @Nullable
    private static UIEditorView designer(TestContext ctx) {
        return firstOfType(EsUiTest.editor(ctx).rootWindow, UIEditorView.class);
    }

    private static String ref(TestContext ctx) {
        return ctx.<IResourcePath>get(PATH).getPathWithType();
    }

    private static WorldUIComponent component(TestContext ctx) {
        ESObject anchor = ctx.get(ANCHOR);
        WorldUIComponent ui = anchor == null ? null : anchor.getComponent(WorldUIComponent.class);
        ctx.require("the prefab still carries its World UI", ui != null);
        return ui;
    }

    /** Bar-red pixels inside the preview pane — the rest of the editor is not the subject. */
    private static int previewRed(TestContext ctx) {
        return EsUiTest.countPixels(EsUiTest.editor(ctx).sceneView, ColorPattern.RED.color, TOLERANCE);
    }

    private static <T> List<T> allOfType(UIElement element, Class<T> type) {
        List<T> found = new ArrayList<>();
        collect(element, type, found);
        return found;
    }

    private static <T> void collect(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collect(child, type, out);
        }
    }

    @Nullable
    private static <T> T firstOfType(UIElement element, Class<T> type) {
        if (type.isInstance(element)) {
            return type.cast(element);
        }
        for (UIElement child : element.getChildren()) {
            T found = firstOfType(child, type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
