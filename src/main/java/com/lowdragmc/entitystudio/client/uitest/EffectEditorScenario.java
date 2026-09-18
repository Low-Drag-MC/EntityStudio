package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The effect editor's two things an author actually clicks</b> — and both were broken when one
 * did (doc 33 §15).
 *
 * <ol>
 *   <li><b>Add on a tag row did nothing.</b> The modifier's {@code Only When} source and target tag
 *       lists are the same widget the ability's Details uses, and a blank row could not survive the
 *       refresh after it — so the button appeared dead.</li>
 *   <li><b>An attribute an author declared themselves was not in the dropdown.</b> The picker listed
 *       {@code AttributeSets.allAttributeIds()}, which is the <b>Java registry</b> — so an
 *       {@code es_attribute_set} asset worked at runtime and was invisible at edit time, which is
 *       the worst possible split: the feature is real and the only place it does not exist is the
 *       one place you would look.</li>
 * </ol>
 *
 * <p>Both had no coverage at all, which is how they shipped. This is that coverage.
 */
@LDLRegisterClient(name = "es_effect_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EffectEditorScenario implements UIScenario {

    /** An attribute no built-in set declares — so finding it proves the library was asked. */
    private static final String MANA = "demo:mana";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "effect")
                .guiScale(2).scenarioTimeoutMs(180_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("declare an attribute set of our own", ctx -> {
            AttributeSetDocument set = new AttributeSetDocument();
            AttributeSetDocument.Row row = new AttributeSetDocument.Row();
            row.id = MANA;
            row.base = 50f;
            row.min = "0";
            set.rows().add(row);
            var provider = EsUiTest.fileProvider(AttributeSetResource.INSTANCE);
            provider.addResource(provider.createSubPath("ScenarioAttributes"), set);
        });

        s.step("open an effect with a modifier on it", ctx -> {
            EffectDocument effect = new EffectDocument();
            EffectDocument.Row row = new EffectDocument.Row();
            row.attribute = AttributeRef.of(AttributeSets.HEALTH);
            row.op = ModOp.ADD_BASE;
            row.value = -1f;
            effect.rows().add(row);
            EsUiTest.addAndOpen(ctx, EffectResource.INSTANCE, "ScenarioEffect", effect);
        });
        s.settleMs(600).screenshot("10_effect_open");

        s.check("the effect editor opened", ctx -> view(ctx) != null);

        // ---- ⚠️ the attribute dropdown offers what an author declared, not only what Java did ----
        s.check("the attribute picker offers our own attribute", ctx -> {
            List<String> ids = attributeCandidates(ctx);
            ctx.log("attribute dropdown: " + ids);
            return ids.contains(AttributeSets.HEALTH) && ids.contains(MANA);
        });

        // ---- ⚠️ and Add on the modifier's tag rows puts a row there that stays ----
        s.check("the modifier's tag row starts empty", ctx -> {
            var tags = firstTagRow(ctx);
            return tags != null && tags.rowCount() == 0;
        });
        s.step("add a row to it", ctx -> firstTagRow(ctx).addRow());
        // the settle is the assertion — the row used to be deleted by the next frame
        s.settleMs(500);
        s.check("the row is still there a moment later", ctx -> {
            var tags = firstTagRow(ctx);
            int rows = tags == null ? -1 : tags.rowCount();
            ctx.log("rows in the modifier's tag list: " + rows);
            return rows == 1;
        });
        s.screenshot("20_row_added");
    }

    @Nullable
    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> input) {
                return input;
            }
        }
        return null;
    }

    /**
     * The attribute dropdown's candidates.
     *
     * <p>⚠️ Found by <b>what it offers</b> rather than by position: the modifier row has several
     * dropdowns (the operator, the magnitude type, the capture side) and which comes first is a
     * layout decision this should not be pinned to. The attribute one is the one offering
     * {@code es:health}.
     */
    private static List<String> attributeCandidates(TestContext ctx) {
        UIElement root = view(ctx);
        if (root == null) {
            return List.of();
        }
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(root, SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> selector : found) {
            List<?> candidates = selector.selector.getCandidates();
            if (candidates.contains(AttributeSets.HEALTH)) {
                List<String> ids = new ArrayList<>(candidates.size());
                for (Object candidate : candidates) {
                    ids.add(String.valueOf(candidate));
                }
                return ids;
            }
        }
        return List.of();
    }

    @Nullable
    private static GameplayTagContainerConfigurator firstTagRow(TestContext ctx) {
        UIElement root = view(ctx);
        if (root == null) {
            return null;
        }
        List<GameplayTagContainerConfigurator> found = new ArrayList<>();
        collect(root, GameplayTagContainerConfigurator.class, found);
        return found.isEmpty() ? null : found.getFirst();
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(UIElement element, Class<?> type, List<T> into) {
        if (type.isInstance(element)) {
            into.add((T) element);
        }
        for (var child : element.getChildren()) {
            collect(child, type, into);
        }
    }
}
