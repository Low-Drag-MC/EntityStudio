package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectExecutionRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.CalculationConfigurator;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.PeriodInhibitionPolicy;
import com.lowdragmc.entitystudio.core.effects.VanillaArmorExecution;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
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
 * did (doc 33 §14).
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

    /** A name nothing authored — so "it came from Java" is the only way it can be on offer. */
    private static final String JAVA_ABILITY = "estest:scenario_java_ability";
    /** Where the authored ability was written — what a grant row is given by a drop. */
    private static final String ABILITY_PATH = "es.effect.ability_path";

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

        // ⚠️ The field holds the id; the list explains it. A field reading "es:health — starts at 20"
        // is a field you cannot type into, and it is what the tag picker next to it used to do.
        s.check("the attribute field holds the id, and the list row explains it", ctx -> {
            AttributeConfigurator picker = attributePicker(ctx);
            if (picker == null) {
                return false;
            }
            String field = picker.resultText(AttributeSets.HEALTH);
            String listed = AttributeConfigurator.describe(AttributeSets.HEALTH).getString();
            ctx.log("field: '" + field + "', list row: '" + listed + "'");
            return field.equals(AttributeSets.HEALTH) && listed.startsWith(AttributeSets.HEALTH)
                    && !listed.equals(AttributeSets.HEALTH);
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

        // ---- ⭐ Set By Caller is a tag, picked — Unreal's FSetByCallerFloat.DataTag — not a name typed into a box ----
        s.step("make the modifier Set By Caller", ctx -> {
            firstRow(ctx).magnitudeType = com.lowdragmc.entitystudio.core.effects.MagnitudeType.SET_BY_CALLER;
            EsUiTest.scrollToShow(setByCallerPicker(ctx));
        }).settleMs(300);
        EsUiTest.clickPoint(s, "open its Set By Caller tag picker", ctx -> visiblePoint(ctx, "the tag field",
                EsUiTest.descendantsWithIdPrefix(setByCallerPicker(ctx), "es_tag_field").getFirst()));
        s.settleMs(300).awaitElement("#es_tag_picker_search")
                .typeInto("#es_tag_picker_search", CALLER_TAG)
                .settleMs(300);
        EsUiTest.doubleClick(s, "choose it", EsUiTest.at("#es_tag_found_" + CALLER_TAG.replace('.', '_')));
        s.settleMs(300).check("the modifier reads its number under that tag", ctx -> {
            var tag = com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CALLER_TAG);
            var magnitude = document(ctx).toDef("estest:scenario").modifiers().getFirst().magnitude();
            ctx.log("row tag: " + firstRow(ctx).dataTag + ", built: " + magnitude.type() + " " + magnitude.dataTag());
            return firstRow(ctx).dataTag == tag && magnitude.dataTag() == tag;
        });

        // ---- ⚠️ an attribute set dropped on the field ----
        s.check("the modifier starts on health", ctx -> firstRow(ctx).attribute.id().equals(AttributeSets.HEALTH));

        s.step("drag a one-attribute set onto the field", ctx -> dropOnAttributeField(ctx, setOf(MANA)));
        s.settleMs(200);
        s.step("let go", ctx -> release(ctx));
        s.settleMs(300);
        s.check("the field took the set's only attribute", ctx -> {
            String id = firstRow(ctx).attribute.id();
            ctx.log("attribute after the drop: " + id);
            return MANA.equals(id);
        });
        s.screenshot("30_dropped");

        // ⚠️ Two attributes is not "take the first". A set is a group, so the drop asks which.
        s.step("drag a two-attribute set onto the field", ctx ->
                dropOnAttributeField(ctx, setOf("demo:stamina", "demo:focus")));
        s.settleMs(200);
        s.step("let go", ctx -> release(ctx));
        s.settleMs(300);
        s.check("it asks which one rather than guessing", ctx -> {
            int menus = openMenus(ctx).size();
            String id = firstRow(ctx).attribute.id();
            ctx.log("menus open: " + menus + ", attribute still: " + id);
            return menus == 1 && MANA.equals(id);
        });
        s.screenshot("40_which_one");

        // ---- ⚠️⚠️⚠️ executions, which the editor could neither show nor keep ----
        //
        // The document read neither direction, so an effect that ran the damage formula lost it on
        // the first Save anybody did. There is no "it looked wrong" here: the asset came back
        // smaller and the weapon stopped hurting.
        s.check("the effect has no executions to begin with", ctx -> document(ctx).executionRows().isEmpty());
        s.step("add one", ctx -> document(ctx).executionRows().add(new EffectExecutionRow()));
        s.settleMs(400);
        s.check("and the row is still there a moment later", ctx -> {
            int rows = document(ctx).executionRows().size();
            ctx.log("execution rows: " + rows);
            return rows == 1;
        });

        s.check("its formula picker offers the built-in ones", ctx -> {
            List<String> ids = CalculationConfigurator.allIds();
            ctx.log("formulas on offer: " + ids);
            return ids.contains(DamageExecution.ID) && ids.contains(VanillaArmorExecution.ID);
        });
        // ⚠️ The field holds the value; the list explains it — the rule the tag and attribute
        // pickers next to it already follow.
        s.check("the field holds the id and the list says where it came from", ctx -> {
            String listed = CalculationConfigurator.describe(DamageExecution.ID).getString();
            ctx.log("list row: '" + listed + "'");
            return listed.startsWith(DamageExecution.ID) && listed.contains("built in");
        });

        s.step("name a formula on it", ctx ->
                document(ctx).executionRows().getFirst().calculation = DamageExecution.ID);
        s.settleMs(300);
        // ⭐ The assertion that would have caught the loss: what the document BUILDS, not what it shows
        s.check("and the effect it builds carries it", ctx -> {
            var executions = document(ctx).toDef("estest:scenario").executions();
            ctx.log("executions built: " + executions.size()
                    + (executions.isEmpty() ? "" : ", first = " + executions.getFirst().calculation()));
            return executions.size() == 1 && DamageExecution.ID.equals(executions.getFirst().calculation());
        });
        s.screenshot("50_execution_added");

        // ---- Unreal's PeriodicInhibitionPolicy, next to the period it is about ----
        s.check("the timing group offers the period inhibition policy", ctx -> policyRow(ctx) != null);
        s.step("choose Reset Period in it", ctx ->
                policyRow(ctx).selector.setValue(PeriodInhibitionPolicy.RESET_PERIOD, true));
        s.step("and give the effect a period", ctx -> document(ctx).setPeriod(1f));
        s.settleMs(200);
        s.check("the effect it builds carries the policy", ctx -> {
            var policy = document(ctx).toDef("estest:scenario").periodInhibitionPolicy();
            ctx.log("period inhibition policy built: " + policy);
            return policy == PeriodInhibitionPolicy.RESET_PERIOD;
        });

        // ⚠️⚠️⚠️ <b>The tips are SHOWN.</b> Seventy-two tip texts for this layer were already sitting
        // in en_us.json and not one of them was ever displayed — {@code setTips} was never called on
        // any row of any gameplay document. A missing translation is loud (LangCoverageTest); a
        // translation nothing asks for is silent, and it stayed silent for the whole of M1–M3.
        //
        // ⚠️ The reading is the widget's own tip element, not the lang file: asserting the key
        // resolves is what the unit test already does, and it is exactly the half that was never
        // the problem.
        // ⚠️ `tip.isDisplayed()`, because that is precisely what setTips changes: it appends the
        // tooltips to the tip element's style and turns the element on. A row nobody tipped keeps
        // its tip hidden, which is the difference this asserts.
        s.check("the attribute row actually displays its tip", ctx -> {
            AttributeConfigurator picker = attributePicker(ctx);
            boolean shown = picker != null && picker.tip.isDisplayed();
            ctx.log("tip displayed: " + (picker == null ? "no row" : shown));
            return shown;
        });

        abilitySystemRows(s);
        grantAbilities(s);
    }

    /**
     * <b>Unreal's Grant Abilities component, built by hand</b> (doc 33 §26) — the one component whose row holds a
     * list of its own, each entry an ability picker, a level, an input and a removal policy.
     *
     * <p>⚠️ Both + buttons are pressed, not called: the component's is on the Details pane, the grant's is on a row
     * inside that component's row, and a list inside a list item is where a row that appears and is gone the next
     * frame would hide. The ability goes in by a drop from the library, the way an author gives it one.
     */
    private static void grantAbilities(ScenarioBuilder s) {
        s.check("the effect has no components to begin with", ctx -> document(ctx).componentRows().isEmpty());
        s.step("open the components list", ctx -> {
            var list = listWithAdd(ctx, "es_effect_component_add");
            ctx.require("the Details pane has a components list", list != null);
            list.setCollapse(false);
        });
        s.settleMs(200);
        press(s, "press + on the components list", "es_effect_component_add");
        s.settleMs(300);
        s.check("+ adds a component, and it stays", ctx -> {
            int rows = document(ctx).componentRows().size();
            ctx.log("component rows: " + rows);
            return rows == 1;
        });

        s.step("make it a Grant Abilities", ctx -> {
            SelectorConfigurator<?> kind = kindRow(ctx);
            ctx.require("the new component has a kind row", kind != null);
            @SuppressWarnings("unchecked")
            var selector = (com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<String>) kind.selector;
            selector.setValue(EffectComponents.GrantAbilities.KIND, true);
        });
        s.settleMs(200);
        s.check("which reached the document", ctx ->
                EffectComponents.GrantAbilities.KIND.equals(document(ctx).componentRows().getFirst().kind));

        s.step("open its ability list", ctx -> {
            var list = listWithAdd(ctx, "es_effect_grant_add");
            ctx.require("the component row has an ability list", list != null);
            list.setCollapse(false);
        });
        s.settleMs(200);
        press(s, "press + on the ability list", "es_effect_grant_add");
        s.settleMs(300);
        s.check("+ adds a grant, and it stays", ctx -> {
            int grants = document(ctx).componentRows().getFirst().grants.size();
            ctx.log("grant rows: " + grants);
            return grants == 1;
        });
        s.check("a new grant is Unreal's default: level 1, no input, taken away at once", ctx -> {
            EffectComponentRow.GrantRow grant = document(ctx).componentRows().getFirst().grants.getFirst();
            return grant.ability.isEmpty() && grant.level.value() == 1f && grant.inputId == -1
                    && grant.removalPolicy == EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY;
        });
        s.screenshot("60_grant_added");

        s.step("bring the grant's ability picker on screen", ctx -> {
            var picker = grantPicker(ctx);
            ctx.require("the grant row has an ability picker", picker != null);
            EsUiTest.scrollToShow(picker);
        });
        s.settleMs(200);
        s.step("arm a drag of the authored ability", ctx -> {
            IResourcePath path = ctx.get(ABILITY_PATH);
            EsUiTest.armAssetDrag(ctx, com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource.INSTANCE,
                    path.getPathWithType(), "ability");
        });
        s.settleMs(100);
        EsUiTest.drag(s, "drop it on the grant's ability picker", EsUiTest.at(EsUiTest.DRAG_SOURCE),
                ctx -> visiblePoint(ctx, "the grant's ability picker", grantPicker(ctx)));
        s.settleMs(300);
        s.check("the grant names the ability dropped on it", ctx -> {
            IResourcePath path = ctx.get(ABILITY_PATH);
            String ability = document(ctx).componentRows().getFirst().grants.getFirst().ability;
            ctx.log("grant's ability: '" + ability + "'");
            return path.getPathWithType().equals(ability);
        });

        // ---- a reference row's menu: copy, None, paste — and None in the library dialog ----
        EsUiTest.rightClickPoint(s, "right-click the grant's ability picker",
                ctx -> visiblePoint(ctx, "the grant's ability picker", grantPicker(ctx)));
        s.settleMs(200);
        EsUiTest.clickMenuLeaf(s, "copy the reference", "Copy");
        s.settleMs(200);
        EsUiTest.rightClickPoint(s, "right-click it again",
                ctx -> visiblePoint(ctx, "the grant's ability picker", grantPicker(ctx)));
        s.settleMs(200);
        EsUiTest.clickMenuLeaf(s, "choose None", "None");
        s.settleMs(200).check("None empties it", ctx -> grantedAbility(ctx).isEmpty());
        pasteTheGrantBack(s, "paste the copied reference back");
        EsUiTest.clickPoint(s, "open the library dialog", ctx -> {
            var picker = grantPicker(ctx);
            ctx.require("the grant row has an ability picker", picker != null);
            return visiblePoint(ctx, "the picker's box",
                    EsUiTest.descendantsWithIdPrefix(picker, "es_asset_pick").getFirst());
        });
        s.settleMs(400).awaitElement("#es_asset_none").screenshot("61_library_dialog_none");
        EsUiTest.clickPoint(s, "press the dialog's None", EsUiTest.at("#es_asset_none"));
        s.settleMs(300).check("the dialog's None empties it, and closes", ctx -> {
            ctx.log("grant's ability: '" + grantedAbility(ctx) + "', dialogs: " + ctx.count("#es_asset_none"));
            return grantedAbility(ctx).isEmpty() && ctx.count("#es_asset_none") == 0;
        });
        pasteTheGrantBack(s, "paste it back again");

        s.step("take it away once it ends, rather than at once", ctx ->
                removalPolicyRow(ctx).selector.setValue(
                        EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END, true));
        s.settleMs(200);
        // ⚠️ What the row SHOWS, read off its own preview — not the lang file asked for the key, which would pass with
        // the row drawing Enum::name
        s.check("the removal policy row reads as words, not a key or a constant", ctx -> {
            var policy = removalPolicyRow(ctx);
            if (policy == null) {
                return false;
            }
            var chosen = EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END;
            String shown = EsUiTest.textOf(policy.selector.preview).trim();
            String words = net.minecraft.network.chat.Component.translatable(EnumAccessor.getEnumDisplayKey(chosen))
                    .getString();
            ctx.log("the row shows '" + shown + "'");
            return shown.equals(words) && !shown.equals(chosen.name()) && !shown.contains("RemovalPolicy");
        });
        // ⭐ What the document BUILDS — the component the runtime is handed — not what the rows show
        s.check("and the effect it builds grants that ability, taken away on end", ctx -> {
            IResourcePath path = ctx.get(ABILITY_PATH);
            var built = document(ctx).toDef("estest:scenario").components().stream()
                    .filter(EffectComponents.GrantAbilities.class::isInstance)
                    .map(EffectComponents.GrantAbilities.class::cast)
                    .toList();
            ctx.log("grant components built: " + built);
            if (built.size() != 1 || built.getFirst().abilities().size() != 1) {
                return false;
            }
            var grant = built.getFirst().abilities().getFirst();
            return grant.ability().equals(path.getPathWithType())
                    && grant.removalPolicy() == EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END
                    && grant.level().value() == 1f && grant.inputId() == -1;
        });
        s.screenshot("70_grant_filled");
    }

    /**
     * Presses the button {@code id} names in the effect's view, having brought it on screen — the Details pane
     * scrolls, and a press at the coordinates of a button laid out past its edge lands on whatever is drawn there.
     */
    private static void press(ScenarioBuilder s, String label, String id) {
        float[] at = new float[2];
        s.step(label + " :reveal", ctx -> {
            var found = EsUiTest.descendantsWithIdPrefix(view(ctx), id);
            ctx.require("the view has a " + id + " button", found.size() == 1);
            EsUiTest.scrollToShow(found.getFirst());
        }).settleMs(200).step(label + " :hover", ctx -> {
            float[] point = visiblePoint(ctx, "the " + id + " button",
                    EsUiTest.descendantsWithIdPrefix(view(ctx), id).getFirst());
            at[0] = point[0];
            at[1] = point[1];
            ctx.input().moveTo(at[0], at[1]);
        }).step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], 0);
            ctx.input().mouseUp(at[0], at[1], 0);
        });
    }

    /** Where a click on {@code target} lands, required to be inside the scroller that draws it. */
    private static float[] visiblePoint(TestContext ctx, String what, @Nullable UIElement target) {
        ctx.require(what + " is there", target != null);
        UIElement visible = view(ctx);
        for (UIElement up = target.getParent(); up != null; up = up.getParent()) {
            if (up instanceof ScrollerView scroller) {
                visible = scroller;
                break;
            }
        }
        return EsUiTest.clickPointInside(ctx, what, target, visible);
    }

    /** The list whose + carries {@code addId}. */
    @Nullable
    private static ArrayConfiguratorGroup<?> listWithAdd(TestContext ctx, String addId) {
        UIElement root = view(ctx);
        if (root == null) {
            return null;
        }
        List<ArrayConfiguratorGroup<?>> found = new ArrayList<>();
        collect(root, ArrayConfiguratorGroup.class, found);
        for (ArrayConfiguratorGroup<?> list : found) {
            if (addId.equals(list.addButton.getId())) {
                return list;
            }
        }
        return null;
    }

    /** The first component's kind row — the one selector whose values are the component kinds. */
    @Nullable
    private static SelectorConfigurator<?> kindRow(TestContext ctx) {
        var list = listWithAdd(ctx, "es_effect_component_add");
        if (list == null) {
            return null;
        }
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(list, SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> row : found) {
            if (row.getValue() instanceof String kind && EffectComponentRow.KINDS.contains(kind)) {
                return row;
            }
        }
        return null;
    }

    /** What the modifier's Set By Caller row is given — nobody declared it, so the picker offers it as typed. */
    private static final String CALLER_TAG = "data.scenario.amount";

    /** The first modifier's Set By Caller tag row. */
    private static com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator setByCallerPicker(
            TestContext ctx) {
        String label = net.minecraft.network.chat.Component.translatable("es.effect.set_by_caller_tag").getString();
        List<com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator> found = new ArrayList<>();
        collect(view(ctx), com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator.class, found);
        for (var picker : found) {
            if (picker.label.getText().getString().equals(label)) {
                return picker;
            }
        }
        ctx.require("the modifier has a Set By Caller tag row", false);
        return null;
    }

    /** The first grant's ability, as the document holds it. */
    private static String grantedAbility(TestContext ctx) {
        return document(ctx).componentRows().getFirst().grants.getFirst().ability;
    }

    /** Right-click the grant's picker, Paste, and check the authored ability is back. */
    private static void pasteTheGrantBack(ScenarioBuilder s, String label) {
        EsUiTest.rightClickPoint(s, label + ": right-click",
                ctx -> visiblePoint(ctx, "the grant's ability picker", grantPicker(ctx)));
        s.settleMs(200);
        EsUiTest.clickMenuLeaf(s, label, "Paste");
        s.settleMs(200).check(label + ": the copied reference is back", ctx -> {
            IResourcePath path = ctx.get(ABILITY_PATH);
            ctx.log("grant's ability: '" + grantedAbility(ctx) + "'");
            return path.getPathWithType().equals(grantedAbility(ctx));
        });
    }

    /** The first grant's ability picker. */
    @Nullable
    private static AssetRefConfigurator<?> grantPicker(TestContext ctx) {
        var list = listWithAdd(ctx, "es_effect_grant_add");
        if (list == null) {
            return null;
        }
        List<AssetRefConfigurator<?>> found = new ArrayList<>();
        collect(list, AssetRefConfigurator.class, found);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The first grant's removal policy row. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<EffectComponents.GrantAbilities.RemovalPolicy> removalPolicyRow(
            TestContext ctx) {
        var list = listWithAdd(ctx, "es_effect_grant_add");
        if (list == null) {
            return null;
        }
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(list, SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> row : found) {
            if (row.getValue() instanceof EffectComponents.GrantAbilities.RemovalPolicy) {
                return (SelectorConfigurator<EffectComponents.GrantAbilities.RemovalPolicy>) row;
            }
        }
        return null;
    }

    /**
     * <b>⚠️⚠️⚠️ The ability system's own fields are pickers too</b> — the fourth time this project
     * has had to be told (doc 33 §14, §14.6, §21.2).
     *
     * <p>{@code AbilitySystemComponent} named its abilities, its attribute sets and its two incoming
     * effects as <b>bare strings</b>, so the Inspector gave each of them a text box — on a component
     * whose whole job is to refer to four kinds of asset, every one of which already had a
     * registered picker sitting unused. An author had to know {@code es:vitals} by heart.
     *
     * <p>⚠️ Two of the four are <b>not</b> the library picker, and that is the part worth pinning: an
     * ability and an attribute set each come from a Java registration <i>or</i> an asset, and a
     * widget that browses the resource panel would offer the second and hide the first — including
     * the three sets that are in the field by default. So the assertions below are that the list
     * contains <b>both routes</b>, not merely that a picker appeared.
     *
     * <p>It lives in this scenario because this is where the gameplay layer's editor rows are
     * checked; it needs no effect editor open and touches nothing above.
     */
    private static void abilitySystemRows(ScenarioBuilder s) {
        s.step("register an ability from Java, as a mod would", ctx ->
                com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities.define(
                        JAVA_ABILITY, () -> run -> { }));
        s.step("and author one as an asset", ctx -> {
            var provider = EsUiTest.fileProvider(
                    com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource.INSTANCE);
            IResourcePath path = provider.createSubPath("ScenarioAbility");
            provider.addResource(path, new net.minecraft.nbt.CompoundTag());
            ctx.put(ABILITY_PATH, path);
        });
        s.settleMs(300);

        s.check("the ability LIBRARY holds both routes, not just the drawn ones", ctx -> {
            var refs = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                    com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource.INSTANCE);
            ctx.log("abilities in the library: " + refs);
            // ⚠️⚠️ And the provider each came from is the assertion, not decoration: the browser
            // groups by it, so "built-in(...)" vs "file(...)" IS the editor telling an author that
            // one of these is a mod's and the other is theirs. It used to be a string we wrote into
            // a search row; now it is the library's own answer.
            return refs.stream().anyMatch(e -> e.getKey().startsWith("built-in(")
                            && e.getKey().contains(JAVA_ABILITY))
                    && refs.stream().anyMatch(e -> e.getKey().startsWith("file(")
                            && e.getKey().contains("ScenarioAbility"));
        });

        s.check("the attribute-set library holds the built-in sets, which are not files at all", ctx -> {
            var refs = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.listRefs(
                    com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource.INSTANCE);
            ctx.log("sets in the library: " + refs);
            return refs.stream().anyMatch(e -> e.getKey().contains(AttributeSets.VITALS))
                    && refs.stream().anyMatch(e -> e.getKey().contains(AttributeSets.VANILLA))
                    && refs.stream().anyMatch(e -> e.getKey().contains("ScenarioAttributes"));
        });

        // ⭐ The row itself, through the same seam the Inspector uses — so this fails if a field
        // ever goes back to being a bare String, or if a kind loses its registration.
        s.check("and each of the three kinds builds the ordinary asset row", ctx -> {
            var abilityRow = row(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.ABILITY);
            var setRow = row(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.ATTRIBUTE_SET);
            var effectRow = row(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.EFFECT);
            ctx.log("ability=" + abilityRow.getClass().getSimpleName()
                    + " set=" + setRow.getClass().getSimpleName()
                    + " effect=" + effectRow.getClass().getSimpleName());
            // ⚠️ The same class a montage field gets, which is the whole point of the change: these
            // three were search boxes for a round, and a search box has no icon, no drag from the
            // Resources panel and nothing to double-click.
            return abilityRow instanceof com.lowdragmc.entitystudio.gui.editor.configurator
                            .AssetRefConfigurator<?>
                    && setRow instanceof com.lowdragmc.entitystudio.gui.editor.configurator
                            .AssetRefConfigurator<?>
                    && effectRow instanceof com.lowdragmc.entitystudio.gui.editor.configurator
                            .AssetRefConfigurator<?>;
        });
    }

    private static com.lowdragmc.lowdraglib2.configurator.ui.Configurator row(
            com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind kind) {
        return com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers.row(
                "row", kind, () -> "", ref -> { });
    }

    private static EffectDocument document(TestContext ctx) {
        return (EffectDocument) view(ctx).working();
    }

    private static EffectDocument.Row firstRow(TestContext ctx) {
        InputAssetEditorView<?> open = view(ctx);
        return ((EffectDocument) open.working()).rows().getFirst();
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
     * What the attribute picker offers for an empty search — everything it knows.
     *
     * <p>⚠️ Asked of the picker itself rather than of a dropdown's candidate list, because it is no
     * longer a dropdown: how many attributes a project has is up to the project, so the field that
     * names one is a search box (see {@link AttributeConfigurator}). The search is the same code
     * path typing into it runs.
     */
    private static List<String> attributeCandidates(TestContext ctx) {
        AttributeConfigurator picker = attributePicker(ctx);
        if (picker == null) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        picker.search("", ids::add);
        return ids;
    }

    /** The modifier's own attribute field — the first of the two, the capture's being the other. */
    @Nullable
    private static AttributeConfigurator attributePicker(TestContext ctx) {
        UIElement root = view(ctx);
        if (root == null) {
            return null;
        }
        List<AttributeConfigurator> found = new ArrayList<>();
        collect(root, AttributeConfigurator.class, found);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** An attribute set built here rather than saved — a drag payload is an object, not a path. */
    private static AttributeSetDocument setOf(String... ids) {
        AttributeSetDocument set = new AttributeSetDocument();
        for (String id : ids) {
            AttributeSetDocument.Row row = new AttributeSetDocument.Row();
            row.id = id;
            set.rows().add(row);
        }
        return set;
    }

    /**
     * Drops {@code payload} on the attribute field, through the real drag handler.
     *
     * <p>⚠️ Not by calling the drop handler: {@code ModularUI} only dispatches {@code DRAG_PERFORM}
     * to the element under the pointer, so a test that skipped the hover would pass with the field
     * nowhere near the cursor.
     */
    private static void dropOnAttributeField(TestContext ctx, Object payload) {
        AttributeConfigurator picker = attributePicker(ctx);
        ctx.require("the attribute field is there to drop on", picker != null);
        var mui = picker.getModularUI();
        float[] at = EsUiTest.clickPointInside(ctx, "attribute field", picker, mui.ui.rootElement);
        mui.getDragHandler().startDrag(payload, null, mui.ui.rootElement);
        ctx.input().moveTo(at[0], at[1]);
    }

    /** Releases over the attribute field — the same point the hover moved to; nothing has re-laid out. */
    private static void release(TestContext ctx) {
        AttributeConfigurator picker = attributePicker(ctx);
        ctx.require("the attribute field is still there to release over", picker != null);
        ctx.input().mouseUp(picker.getPositionX() + picker.getSizeWidth() / 2f,
                picker.getPositionY() + picker.getSizeHeight() / 2f, 0);
    }

    /** Every open popup menu — the drop raises one when the set declares more than one attribute. */
    private static List<Menu<?, ?>> openMenus(TestContext ctx) {
        List<Menu<?, ?>> found = new ArrayList<>();
        collect(EsUiTest.editor(ctx).getModularUI().ui.rootElement, Menu.class, found);
        return found;
    }

    /** The period inhibition policy's row — the one selector whose value is a policy. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<PeriodInhibitionPolicy> policyRow(TestContext ctx) {
        UIElement root = view(ctx);
        if (root == null) {
            return null;
        }
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(root, SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> row : found) {
            if (row.getValue() instanceof PeriodInhibitionPolicy) {
                return (SelectorConfigurator<PeriodInhibitionPolicy>) row;
            }
        }
        return null;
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
