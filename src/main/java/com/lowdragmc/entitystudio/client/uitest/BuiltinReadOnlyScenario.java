package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A built-in opens to be read</b>: its closed groups open, its lists show their items, and nothing in it takes an
 * edit — a kind's dropdown does not drop, no field is typed in, there is nothing to add, and the asset is as it was.
 */
@LDLRegisterClient(
        name = "es_builtin_read_only",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BuiltinReadOnlyScenario implements UIScenario {

    private static final String BEFORE = "builtin_read_only_before";
    private static final String KIND = "#es_effect_component_kind";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(60_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("open the built-in CC Immune, through its own provider", BuiltinReadOnlyScenario::openBuiltin)
                .awaitElement("#es_effect_components")
                .timeoutMs(15_000)
                .step("what it holds now", ctx -> ctx.put(BEFORE, written(ctx)))
                .check(
                        "read only: not writable, a copy offered instead",
                        ctx -> !view(ctx).isWritable() && ctx.exists("#es_input_make_copy"))
                .check("Components starts closed", ctx -> components(ctx).isCollapse());
        EsUiTest.clickPoint(s, "the Components title", ctx -> centre(components(ctx).label));
        s.waitUntil("Components opened", ctx -> !components(ctx).isCollapse())
                .check(
                        "its items are there: each one's kind shown",
                        ctx -> kind(ctx) != null && !ElementBounds.of(kind(ctx)).isEmpty())
                .check(
                        "nothing to add",
                        ctx -> !ctx.el("#es_effect_component_add").element().isDisplayed())
                .check("no field takes typing, no dropdown drops", ctx -> {
                    for (UIElement widget : widgets(view(ctx))) {
                        if (widget.isActiveInHierarchy()) {
                            ctx.log("still live: " + widget);
                            return false;
                        }
                    }
                    return true;
                })
                .screenshot("builtin_read_only_01_open");
        EsUiTest.clickPoint(s, "the first component's kind", ctx -> centre(kind(ctx)));
        s.settleMs(300)
                .check("its dropdown did not drop", ctx -> !kind(ctx).isOpen())
                .check("the asset is as it was", ctx -> written(ctx).equals(ctx.get(BEFORE)))
                .check("nothing to save", ctx -> !view(ctx).isDirty())
                .step("remember its tab", ctx -> ctx.put(BUILTIN_TAB, view(ctx)));

        // the button's tip says the copy is what gets edited: the copy opens in its own tab
        s.teardown("the copy this made deleted", ctx -> {
            var provider = copyProvider();
            if (provider != null) {
                provider.removeResource(provider.createSubPath(COPY));
            }
        });
        EsUiTest.clickPoint(s, "Create Editable Copy", EsUiTest.at("#es_input_make_copy"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "asked where the copy goes",
                        ctx -> ctx.query(".__copy-name-field__").count() == 1)
                .step("name it", ctx -> ((TextField)
                                ctx.query(".__copy-name-field__").nth(0).one().element())
                        .setText(COPY, true));
        EsUiTest.clickPoint(s, "confirm", EsUiTest.at(".__confirm-button__"));
        s.timeoutMs(5_000)
                .waitUntil("the copy opened in a tab of its own, one that takes edits", ctx -> copyTab(ctx) != null)
                .check("and the copy is in a library that is written to", ctx -> copyProvider() != null)
                .step("close both tabs", ctx -> {
                    copyTab(ctx).removeSelf();
                    ctx.<InputAssetEditorView<?>>get(BUILTIN_TAB).removeSelf();
                })
                .waitUntil("closed", ctx -> !ctx.exists("#es_effect_components"));

        // a material from a read-only folder: its provider says it cannot be copied (an in-place copy), which left the
        // tab's Create Editable Copy doing nothing at all
        s.teardown("the material copy this made deleted", ctx -> {
            for (var provider : MaterialResource.INSTANCE.getResourceInstance().listWritableProviders()) {
                provider.removeResource(provider.createSubPath(MATERIAL_COPY));
            }
        });
        s.step("open the player's registered material, from its folder's page", BuiltinReadOnlyScenario::openMaterial)
                .timeoutMs(5_000)
                .waitUntil("its tab, read only", ctx -> materialTab(ctx, false) != null);
        EsUiTest.clickPoint(s, "Create Editable Copy", EsUiTest.at("#es_input_make_copy"));
        s.timeoutMs(3_000)
                .waitUntil(
                        "asked where the copy goes",
                        ctx -> ctx.query(".__copy-name-field__").count() == 1)
                .step("name it", ctx -> ((TextField)
                                ctx.query(".__copy-name-field__").nth(0).one().element())
                        .setText(MATERIAL_COPY, true));
        EsUiTest.clickPoint(s, "confirm", EsUiTest.at(".__confirm-button__"));
        s.timeoutMs(5_000)
                .waitUntil("the copy opened in a tab that takes edits", ctx -> materialTab(ctx, true) != null)
                .step("close both tabs", ctx -> {
                    materialTab(ctx, true).removeSelf();
                    materialTab(ctx, false).removeSelf();
                });
    }

    private static final String BUILTIN_TAB = "builtin_read_only_tab";
    private static final String COPY = "builtin_read_only_copy";
    private static final String MATERIAL_COPY = "builtin_read_only_material_copy";

    /** The player's registered material, opened through the Resources panel's page for its folder. */
    private static void openMaterial(TestContext ctx) {
        for (var entry : MaterialResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.provider() instanceof RegisteredFolders.Folder<?>
                    && MaterialData.PLAYER.equals(entry.getResourceName())) {
                ctx.require(
                        "the Resources panel shows the materials' registered folder",
                        EsUiTest.openResourceType(ctx, MaterialResource.INSTANCE, entry.provider()));
                var container = EsUiTest.providerContainer(ctx, MaterialResource.INSTANCE, entry.provider());
                ctx.require("the registered page is there", container != null);
                container.editResource(entry.path());
                return;
            }
        }
        throw new IllegalStateException("no registered material " + MaterialData.PLAYER);
    }

    /** The tab on a material that can or cannot be written; null when there is none. */
    @Nullable
    private static InputAssetEditorView<?> materialTab(TestContext ctx, boolean writable) {
        for (var handle : ctx.query().type(InputAssetEditorView.class).list()) {
            if (handle.element() instanceof InputAssetEditorView<?> tab
                    && tab.isWritable() == writable
                    && tab.working() instanceof MaterialDocument) {
                return tab;
            }
        }
        return null;
    }

    /** The writable tab on an effect: only the copy, since the built-in's tab is read only. */
    @Nullable
    private static InputAssetEditorView<?> copyTab(TestContext ctx) {
        for (var handle : ctx.query().type(InputAssetEditorView.class).list()) {
            if (handle.element() instanceof InputAssetEditorView<?> tab
                    && tab.isWritable()
                    && tab.working() instanceof EffectDocument) {
                return tab;
            }
        }
        return null;
    }

    /** The library the copy was written into; null when none holds it. */
    @Nullable
    private static IResourceProvider<?> copyProvider() {
        for (var provider : EffectResource.INSTANCE.getResourceInstance().listWritableProviders()) {
            if (provider.hasResource(provider.createSubPath(COPY))) {
                return provider;
            }
        }
        return null;
    }

    /**
     * ⚠️ A built-in is in the built-in provider: opened through the writable library's container, nothing opens. And
     * through the Resources panel's own page for it, since the copy prompt is shown on the container that opened the
     * tab: one the panel does not show has nowhere to show it.
     */
    private static void openBuiltin(TestContext ctx) {
        for (var entry : EffectResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path() instanceof BuiltinPath && StandardEffects.CC_IMMUNE.equals(entry.getResourceName())) {
                ctx.require(
                        "the Resources panel shows the effects' built-in page",
                        EsUiTest.openResourceType(ctx, EffectResource.INSTANCE, entry.provider()));
                var container = EsUiTest.providerContainer(ctx, EffectResource.INSTANCE, entry.provider());
                ctx.require("the built-in page is there", container != null);
                container.editResource(entry.path());
                return;
            }
        }
        throw new IllegalStateException("no built-in " + StandardEffects.CC_IMMUNE);
    }

    private static float[] centre(UIElement element) {
        var bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    private static ArrayConfiguratorGroup<?> components(TestContext ctx) {
        return (ArrayConfiguratorGroup<?>) ctx.el("#es_effect_components").element();
    }

    @Nullable
    private static Selector<?> kind(TestContext ctx) {
        return ctx.query(KIND).count() == 0
                ? null
                : (Selector<?>) ctx.query(KIND).nth(0).one().element();
    }

    private static InputAssetEditorView<?> view(TestContext ctx) {
        UIElement element = ctx.el("#es_effect_components").element();
        while (!(element instanceof InputAssetEditorView<?> view)) {
            element = element.getParent();
        }
        return view;
    }

    /** The tab's own copy, as it would be saved. */
    private static Tag written(TestContext ctx) {
        return EffectCodec.write(((EffectDocument) view(ctx).working()).toDef(""));
    }

    /** Every text field and dropdown in the tab's rows that is shown. */
    private static List<UIElement> widgets(UIElement root) {
        List<UIElement> found = new ArrayList<>();
        collect(root, found);
        return found;
    }

    private static void collect(UIElement element, List<UIElement> found) {
        if (!element.isDisplayed()) {
            return;
        }
        if (element instanceof TextField || element instanceof Selector<?>) {
            found.add(element);
            return;
        }
        for (UIElement child : element.getChildren()) {
            collect(child, found);
        }
    }
}
