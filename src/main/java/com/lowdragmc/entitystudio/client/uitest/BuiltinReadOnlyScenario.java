package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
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
                .step("close the tab", ctx -> view(ctx).removeSelf())
                .waitUntil("closed", ctx -> !ctx.exists("#es_effect_components"));
    }

    /** ⚠️ A built-in is in the built-in provider: opened through the writable library's container, nothing opens. */
    private static void openBuiltin(TestContext ctx) {
        for (var entry : EffectResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path() instanceof BuiltinPath && StandardEffects.CC_IMMUNE.equals(entry.getResourceName())) {
                var container = EffectResource.INSTANCE.createResourceProviderContainer(entry.provider());
                container.setEditor(EsUiTest.editor(ctx));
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
