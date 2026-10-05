package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadoutConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.configurator.CalculationConfigurator;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.PeriodInhibitionPolicy;
import com.lowdragmc.entitystudio.core.effects.VanillaArmorExecution;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The effect editor, through its rows</b> — what an author clicks, types and drops, held to what the document
 * <b>builds</b> (doc 33 §14, §24–§26, §33.6).
 *
 * <p>It started as the coverage of two defects nothing had covered: Add on a tag row did nothing (a blank row could not
 * survive the refresh after it), and an attribute an author declared in an {@code es_attribute_set} was not in the
 * picker (it listed the Java registry alone). It now walks every kind of row the editor has: the magnitude forms and
 * their level curves, the timing and stacking rows that appear and go with the choices above them, the overflow, the
 * executions and their scoped modifiers, the components by kind, the ability grants — and asks every row named by one
 * of our keys for its tip.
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
    /** Where the scenario's own effect was written — what its overflow row is given by a drop. */
    private static final String EFFECT_PATH = "es.effect.effect_path";
    /** What the modifier's Set By Caller row is given — nobody declared it, so the picker offers it as typed. */
    private static final String CALLER_TAG = "data.scenario.amount";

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
            row.magnitude.value = -1f;
            effect.rows().add(row);
            ctx.put(EFFECT_PATH, EsUiTest.addAndOpen(ctx, EffectResource.INSTANCE, "ScenarioEffect", effect));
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
        // ⚠️ Picked on the magnitude's form row, as an author does: the Set By Caller tag row is one of the rows that form
        // shows, and it is not there until the form is chosen
        s.check("a scalable float shows no Set By Caller row", ctx -> setByCallerPickers(ctx).isEmpty());
        s.step("make the modifier Set By Caller", ctx -> selectorById(ctx, "es_effect_modifier_type")
                .selector.setSelected(MagnitudeType.SET_BY_CALLER));
        s.settleMs(300).step("bring its tag row on screen", ctx -> EsUiTest.scrollToShow(setByCallerPicker(ctx)))
                .settleMs(300);
        EsUiTest.clickPoint(s, "open its Set By Caller tag picker", ctx -> visiblePoint(ctx, "the tag field",
                EsUiTest.descendantsWithIdPrefix(setByCallerPicker(ctx), "es_tag_field").getFirst()));
        s.settleMs(300).awaitElement("#es_tag_picker_search")
                .typeInto("#es_tag_picker_search", CALLER_TAG)
                .settleMs(300);
        EsUiTest.doubleClick(s, "choose it", EsUiTest.at("#es_tag_found_" + CALLER_TAG.replace('.', '_')));
        s.settleMs(300).check("the modifier reads its number under that tag", ctx -> {
            var tag = GameplayTag.of(CALLER_TAG);
            var magnitude = document(ctx).toDef("estest:scenario").modifiers().getFirst().magnitude();
            ctx.log("row tag: " + firstRow(ctx).magnitude.dataTag + ", built: " + magnitude.type() + " "
                    + magnitude.dataTag());
            return firstRow(ctx).magnitude.dataTag == tag && magnitude.dataTag() == tag
                    && magnitude.type() == MagnitudeType.SET_BY_CALLER;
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
        s.step("open the executions", ctx -> {
            var list = listWithAdd(ctx, "es_effect_execution_add");
            ctx.require("the Details pane has an executions list", list != null);
            list.setCollapse(false);
        });
        s.settleMs(200);
        // ⚠️ By its + — a list that shows the row it added and never writes it back is gone the next frame
        press(s, "press + on the executions", "es_effect_execution_add");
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

        // ---- a scoped modifier's number is a whole magnitude, through the deepest write-back there is: the form, in
        // the scoped row, in the execution row, in the document ----
        // ⚠️ Both lists, outer first, for the reason the overflow's two groups are opened below
        s.step("open the executions and the execution's scoped modifiers", ctx -> {
            for (String addId : List.of("es_effect_execution_add", "es_effect_scoped_add")) {
                var list = listWithAdd(ctx, addId);
                ctx.require("the Details pane has the list whose + is " + addId, list != null);
                list.setCollapse(false);
            }
        });
        s.settleMs(200);
        press(s, "press + on the scoped modifiers", "es_effect_scoped_add");
        s.settleMs(300);
        s.step("make its number Set By Caller", ctx -> selectorById(ctx, "es_effect_scoped_type")
                .selector.setSelected(MagnitudeType.SET_BY_CALLER));
        s.settleMs(300);
        s.check("the scoped modifier it builds reads its number from the caller", ctx -> {
            var scoped = document(ctx).toDef("estest:scenario").executions().getFirst().scopedModifiers();
            ctx.log("scoped built: " + scoped);
            // a row with no attribute and no name is skipped by the runtime, not by the asset: the asset keeps it
            return scoped.size() == 1 && scoped.getFirst().magnitude().type() == MagnitudeType.SET_BY_CALLER;
        });
        // what a scoped modifier is matched to the formula's capture by — how the attribute is read, and when
        // (ExecutionContext.keyOf) — through its own two rows
        s.step("read its attribute as a base value, snapshotted", ctx -> {
            var scoped = listWithAdd(ctx, "es_effect_scoped_add");
            var calculation = selectorIn(scoped, AttributeCapture.Calculation.class);
            ctx.require("the scoped modifier has a Capture Value row", calculation != null);
            calculation.selector.setSelected(AttributeCapture.Calculation.BASE_VALUE);
            var snapshot = rowIn(scoped, BooleanConfigurator.class, "es.effect.snapshot");
            ctx.require("and a Snapshot row", snapshot != null);
            snapshot.toggle.setOn(true, true);
        });
        s.settleMs(300);
        s.check("the scoped modifier it builds reads the base value, as the spec was made", ctx -> {
            var capture = document(ctx).toDef("estest:scenario").executions().getFirst().scopedModifiers().getFirst()
                    .capture();
            ctx.log("scoped capture built: " + capture);
            return capture.calculation() == AttributeCapture.Calculation.BASE_VALUE && capture.snapshot();
        });
        s.step("open its conditional effects", ctx -> {
            var list = listWithAdd(ctx, "es_effect_conditional_add");
            ctx.require("the execution has a conditional effect list", list != null);
            list.setCollapse(false);
        });
        s.settleMs(200);
        press(s, "press + on the conditional effects", "es_effect_conditional_add");
        s.settleMs(300);
        s.check("+ adds a conditional effect, and it stays", ctx ->
                document(ctx).executionRows().getFirst().conditionals.size() == 1);

        // ---- the timing rows follow the duration policy, as Unreal's details do ----
        s.check("an instant effect shows no period rows", ctx -> policyRow(ctx) == null);
        s.step("make it last", ctx -> selectorById(ctx, "es_effect_duration_policy")
                .selector.setSelected(EffectDuration.HAS_DURATION));
        s.settleMs(300);
        // the period is a scalable float, as Unreal's is (GameplayEffect.h:2267-2268): a number and its level curve, no form
        s.check("now it has a duration magnitude, and a period that is a scalable float", ctx ->
                !selectorsById(ctx, "es_effect_duration_type").isEmpty()
                        && selectorsById(ctx, "es_effect_period_type").isEmpty() && periodRows(ctx) != null);
        // ⚠️ what only a period reads is not drawn while there is none — Unreal hides both (GameplayEffectDetails.cpp:54-60)
        s.check("with no period, neither Execute On Application nor the inhibition policy", ctx ->
                periodOnlyRows(ctx).isEmpty());
        // ⭐ typed into the row, not written into the document: the number's own writer is what is under test
        s.step("type a period of one second", ctx -> typePeriod(ctx, "1"));
        s.settleMs(300);
        // ---- Unreal's PeriodicInhibitionPolicy, next to the period it is about ----
        s.check("given a period, the timing group draws both", ctx -> {
            var rows = periodOnlyRows(ctx);
            ctx.log("period-only rows: " + rows.size() + ", heights " + rows.stream().map(UIElement::getSizeHeight).toList());
            return rows.size() == 2 && rows.stream().allMatch(row -> row.getSizeHeight() > 0);
        });
        s.step("choose Reset Period in it", ctx ->
                policyRow(ctx).selector.setValue(PeriodInhibitionPolicy.RESET_PERIOD, true));
        s.settleMs(200);
        s.check("the effect it builds carries the period and the policy", ctx -> {
            var built = document(ctx).toDef("estest:scenario");
            ctx.log("period built: " + built.period() + ", inhibition policy " + built.periodInhibitionPolicy());
            return built.period().value() == 1f && built.periodInhibitionPolicy() == PeriodInhibitionPolicy.RESET_PERIOD;
        });
        // and back: typed to nothing, the two go — and what they held is held, as Unreal's EditConditionHides holds it
        s.step("type the period back to nothing", ctx -> typePeriod(ctx, "0"));
        s.settleMs(300);
        s.check("with the period nothing again, both rows go", ctx -> periodOnlyRows(ctx).isEmpty());
        s.step("and type one second again", ctx -> typePeriod(ctx, "1"));
        s.settleMs(300);
        s.check("they come back, the policy still Reset Period", ctx -> {
            var policy = policyRow(ctx);
            return periodOnlyRows(ctx).size() == 2 && policy != null
                    && policy.getValue() == PeriodInhibitionPolicy.RESET_PERIOD;
        });
        // ---- a period in a form Java gave it: said so, kept, and a scalable float as soon as one is typed ----
        s.step("give the period a Set By Caller form, as Java would", ctx -> document(ctx).period().type =
                MagnitudeType.SET_BY_CALLER);
        s.settleMs(300);
        s.check("the period names the form it was given", ctx -> {
            var given = rowIn(periodRows(ctx), ReadoutConfigurator.class, "es.effect.magnitude_kept_form");
            String words = Component.translatable(EnumAccessor.getEnumDisplayKey(MagnitudeType.SET_BY_CALLER))
                    .getString();
            String shown = given == null ? null : EsUiTest.textOf(given.value).trim();
            ctx.log("the period says it is given as '" + shown + "'");
            return words.equals(shown);
        });
        s.step("type a period of two seconds", ctx -> typePeriod(ctx, "2"));
        s.settleMs(300);
        s.check("typing made it a scalable float of two, and the note went", ctx -> {
            var period = document(ctx).period();
            return period.type == MagnitudeType.SCALABLE_FLOAT
                    && period.value == 2f
                    && rowIn(periodRows(ctx), ReadoutConfigurator.class, "es.effect.magnitude_kept_form") == null;
        });
        s.step("type a duration of seven seconds", ctx -> {
            var number = rowIn(selectorById(ctx, "es_effect_duration_type"), NumberConfigurator.class,
                    "es.effect.magnitude");
            ctx.require("the duration has a number row", number != null);
            number.textField.setText("7", true);
        });
        s.settleMs(200);
        s.check("the effect it builds lasts seven seconds", ctx -> {
            var duration = document(ctx).toDef("estest:scenario").durationMagnitude();
            ctx.log("duration built: " + duration);
            return duration.value() == 7f;
        });
        levelCurve(s);
        overflow(s);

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
        requirementsAndModifiers(s);
        everyRowIsTipped(s);
    }

    /**
     * <b>A second component and a second modifier, each by its +</b> — and a tag query typed into the row it belongs
     * to: an Application Query that wrote itself into the ongoing requirement would be the defect this kind of row had
     * (the query dropped on Save, doc 33 §32.1) coming back by another door.
     */
    private static void requirementsAndModifiers(ScenarioBuilder s) {
        press(s, "press + on the components again", "es_effect_component_add");
        s.settleMs(300);
        s.step("make the new one Require Tags to Apply/Continue This Effect", ctx -> {
            var kinds = kindRows(ctx);
            ctx.require("there are two kind rows", kinds.size() == 2);
            kinds.getLast().selector.setSelected(EffectComponents.TargetTagRequirements.KIND);
        });
        s.settleMs(300);
        s.step("type an application query", ctx -> {
            var query = rowIn(view(ctx), GameplayTagQueryConfigurator.class, "es.effect.application_query");
            ctx.require("the requirement has an Application Query row", query != null);
            query.textField.setText("any(" + CALLER_TAG + ")", true);
        });
        s.settleMs(200);
        s.check("the requirement it builds asks it of the application, and nothing of the ongoing", ctx -> {
            var built = document(ctx).toDef("estest:scenario").components().stream()
                    .filter(EffectComponents.TargetTagRequirements.class::isInstance)
                    .map(EffectComponents.TargetTagRequirements.class::cast)
                    .toList();
            ctx.log("requirements built: " + built);
            if (built.size() != 1) {
                return false;
            }
            var tag = GameplayTagContainer.of(GameplayTag.of(CALLER_TAG));
            var requirement = built.getFirst();
            return requirement.application() != null && requirement.application().query().matches(tag)
                    && (requirement.ongoing() == null || requirement.ongoing().query().isEmpty());
        });

        press(s, "press + on the modifiers", "es_effect_modifier_add");
        s.settleMs(300);
        s.check("+ adds a modifier, and it stays", ctx -> {
            int rows = document(ctx).rows().size();
            ctx.log("modifier rows: " + rows);
            return rows == 2;
        });
        s.screenshot("80_requirements");
    }

    /** What the tip pass saw, between its two steps: every key asked, and the ones whose row showed no tip. */
    private static final String TIPS_ASKED = "es.effect.tips_asked";
    private static final String TIPS_MISSING = "es.effect.tips_missing";

    /**
     * ⚠️⚠️ <b>Every row the effect editor draws under one of our names shows a tip</b> — asked of the widgets, with every
     * kind of row drawn at least once: a cue row, the second modifier through all four forms (with a Set By Caller name a
     * Java author gave), the second component through every kind. One row's tip was the only one asserted, and nine
     * rows the review found untipped had keys sitting in both lang files.
     */
    private static void everyRowIsTipped(ScenarioBuilder s) {
        s.step("open the cues", ctx -> {
            var cues = rowIn(view(ctx), ConfiguratorGroup.class, "es.effect.cues_group");
            ctx.require("the Details pane has a cues group", cues != null);
            cues.setCollapse(false);
        });
        s.settleMs(200);
        press(s, "press + on the cues", "es_effect_cue_add");
        s.settleMs(300);
        // ⚠️ each choice rebuilds its rows as it is made (ConfiguratorSelectorConfigurator.reloadContainer), so the rows
        // of every form and every kind are on the pane in turn, within the one step
        s.step("draw every form and every kind, and ask each row for its tip", ctx -> {
            java.util.Set<String> asked = new java.util.TreeSet<>();
            java.util.Set<String> missing = new java.util.TreeSet<>();
            askTips(ctx, asked, missing);
            document(ctx).rows().getLast().magnitude.dataName = "legacy_amount";
            var form = selectorsById(ctx, "es_effect_modifier_type").getLast();
            for (MagnitudeType type : MagnitudeType.values()) {
                form.selector.setSelected(type);
                askTips(ctx, asked, missing);
            }
            var kind = kindRows(ctx).getLast();
            for (String each : EffectComponentRow.KINDS) {
                kind.selector.setSelected(each);
                askTips(ctx, asked, missing);
            }
            ctx.put(TIPS_ASKED, asked);
            ctx.put(TIPS_MISSING, missing);
        });
        s.check("every row with one of our names shows a tip", ctx -> {
            java.util.Set<String> asked = ctx.get(TIPS_ASKED);
            java.util.Set<String> missing = ctx.get(TIPS_MISSING);
            ctx.log(asked.size() + " keys asked, untipped: " + missing);
            // the rows only some forms and kinds draw were among them — or this asked nothing new
            List<String> drawnInTurn = List.of("es.effect.coefficient", "es.effect.capture_attribute",
                    "es.effect.capture_side", "es.effect.capture_calculation", "es.effect.pre_add", "es.effect.post_add",
                    "es.effect.custom_calculation", "es.effect.set_by_caller_name", "es.effect.cue_tags",
                    "es.effect.cue_min_level", "es.effect.component_tags", "es.effect.component_query",
                    "es.effect.chance", "es.effect.component_refs", "es.effect.component_refs_removal",
                    "es.effect.component_text", "es.effect.component_description", "es.effect.component_icon",
                    "es.effect.amplifier", "es.effect.ability_grants", "es.effect.removal_query");
            List<String> notDrawn = drawnInTurn.stream().filter(key -> !asked.contains(key)).toList();
            ctx.log("never drawn: " + notDrawn);
            return missing.isEmpty() && notDrawn.isEmpty();
        });
    }

    /** Asks every row on the pane named by one of our keys whether it shows a tip. */
    private static void askTips(TestContext ctx, java.util.Set<String> asked, java.util.Set<String> missing) {
        List<Configurator> rows = new ArrayList<>();
        collect(view(ctx), Configurator.class, rows);
        for (var row : rows) {
            String key = labelKey(row);
            if (key == null || !key.startsWith("es.")) {
                continue;
            }
            asked.add(key);
            if (!row.tip.isDisplayed()) {
                missing.add(key);
            }
        }
    }

    /** The lang key a row's name is, or null for a row named by a plain string. */
    @Nullable
    private static String labelKey(Configurator row) {
        return row.label.getText().getContents() instanceof TranslatableContents translatable
                ? translatable.getKey() : null;
    }

    /** Every row of {@code type} under {@code root} named {@code key}, top to bottom. */
    private static <T extends Configurator> List<T> rowsIn(@Nullable UIElement root, Class<T> type, String key) {
        List<T> found = new ArrayList<>();
        if (root != null) {
            collect(root, type, found);
        }
        found.removeIf(row -> !key.equals(labelKey(row)));
        return found;
    }

    /** The first row of {@code type} under {@code root} named {@code key}, or null. */
    @Nullable
    private static <T extends Configurator> T rowIn(@Nullable UIElement root, Class<T> type, String key) {
        List<T> found = rowsIn(root, type, key);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The first selector row under {@code root} whose value is a {@code type}, or null. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> SelectorConfigurator<T> selectorIn(@Nullable UIElement root, Class<T> type) {
        if (root == null) {
            return null;
        }
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(root, SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> row : found) {
            if (type.isInstance(row.getValue())) {
                return (SelectorConfigurator<T>) row;
            }
        }
        return null;
    }

    /** Every selector row whose dropdown is called {@code id} — a magnitude's form, a kind, a policy — top to bottom. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> List<ConfiguratorSelectorConfigurator<T>> selectorsById(TestContext ctx, String id) {
        List<ConfiguratorSelectorConfigurator> found = new ArrayList<>();
        collect(view(ctx), ConfiguratorSelectorConfigurator.class, found);
        List<ConfiguratorSelectorConfigurator<T>> named = new ArrayList<>();
        for (var row : found) {
            if (id.equals(row.selector.getId())) {
                named.add(row);
            }
        }
        return named;
    }

    /** The first selector row whose dropdown is called {@code id} — required to be there. */
    private static <T> ConfiguratorSelectorConfigurator<T> selectorById(TestContext ctx, String id) {
        List<ConfiguratorSelectorConfigurator<T>> found = selectorsById(ctx, id);
        ctx.require("the Details pane has a " + id + " row", !found.isEmpty());
        return found.getFirst();
    }

    /** Every component's kind row, top to bottom. */
    private static List<ConfiguratorSelectorConfigurator<String>> kindRows(TestContext ctx) {
        return selectorsById(ctx, "es_effect_component_kind");
    }

    /** The first component's kind row, or null. */
    @Nullable
    private static ConfiguratorSelectorConfigurator<String> kindRow(TestContext ctx) {
        var kinds = kindRows(ctx);
        return kinds.isEmpty() ? null : kinds.getFirst();
    }

    /** The one element whose id starts with {@code id}, or null. */
    @Nullable
    private static UIElement byId(TestContext ctx, String id) {
        var found = EsUiTest.descendantsWithIdPrefix(view(ctx), id);
        return found.size() == 1 ? found.getFirst() : null;
    }

    /** The period's rows — its number, its level curve, and what says the form a Java author gave it. */
    @Nullable
    private static UIElement periodRows(TestContext ctx) {
        return byId(ctx, "es_effect_period_scalable");
    }

    /** What only a period reads — Execute On Application, and the inhibition policy — as the pane draws them now. */
    private static List<Configurator> periodOnlyRows(TestContext ctx) {
        UIElement group = byId(ctx, "es_effect_periodic_rows");
        List<Configurator> rows = new ArrayList<>(rowsIn(group, BooleanConfigurator.class,
                "es.effect.execute_on_application"));
        rows.addAll(rowsIn(group, SelectorConfigurator.class, "es.effect.period_inhibition_policy"));
        return rows;
    }

    /** The inhibition policy's row, or null while there is no period to draw it under. */
    @Nullable
    private static SelectorConfigurator<PeriodInhibitionPolicy> policyRow(TestContext ctx) {
        return selectorIn(byId(ctx, "es_effect_periodic_rows"), PeriodInhibitionPolicy.class);
    }

    /** Types {@code text} into the period's number, as a keystroke commits it. */
    private static void typePeriod(TestContext ctx, String text) {
        var number = rowIn(periodRows(ctx), NumberConfigurator.class, "es.effect.period");
        ctx.require("the period has a number row", number != null);
        number.textField.setText(text, true);
    }

    /**
     * <b>A scalable float's level curve, by its + button</b> — the duration's, which is a scalable float until somebody
     * says otherwise. ⚠️ What the effect BUILDS is asserted, not the rows: a key list that showed a row and never wrote
     * it back is the defect this kind of list has had three times (memory: ArrayConfiguratorGroup must setOnUpdate).
     */
    private static void levelCurve(ScenarioBuilder s) {
        s.check("the duration does not scale with level to begin with",
                ctx -> document(ctx).toDef("estest:scenario").durationMagnitude().curve() == null);
        s.step("open the duration's level curve", ctx -> {
            var group = byId(ctx, "es_effect_duration_level_curve");
            ctx.require("the duration has a level curve group", group != null);
            ((ConfiguratorGroup) group).setCollapse(false);
        });
        s.settleMs(200);
        press(s, "press + on its keys", "es_effect_duration_curve_add");
        s.settleMs(300);
        s.check("+ adds a key, and the duration it builds scales with level", ctx -> {
            var curve = document(ctx).toDef("estest:scenario").durationMagnitude().curve();
            ctx.log("duration curve: " + (curve == null ? "none" : curve.keyCount() + " key(s) from level "
                    + curve.startTime()));
            return document(ctx).durationMagnitude().curve.size() == 1 && curve != null && curve.keyCount() == 1
                    && curve.startTime() == 1f;
        });
        s.screenshot("55_level_curve");
        // ⚠️ A second + — the list hands back a list of its own, and one written into the old instead of replacing it
        // holds the first key twice; and a fresh key is the level after the last, not a second level 1 the save drops
        press(s, "press + on its keys again", "es_effect_duration_curve_add");
        s.settleMs(300);
        s.check("two keys, at levels one and two", ctx -> {
            var keys = document(ctx).durationMagnitude().curve;
            ctx.log("keys: " + keys.stream().map(key -> key.level).toList());
            return keys.size() == 2 && keys.get(0).level == 1f && keys.get(1).level == 2f;
        });

        // ⚠️ a cubic key has two tangents the others do not: picking Cubic has to redraw the keys with them
        s.check("a linear curve's keys have no tangent rows", ctx -> tangentRows(ctx) == 0);
        s.step("make the duration's curve cubic", ctx -> {
            var interp = selectorIn(byId(ctx, "es_effect_duration_level_curve"), Interpolation.class);
            ctx.require("the curve has an interpolation row", interp != null);
            interp.selector.setSelected(Interpolation.CUBIC);
        });
        s.settleMs(300);
        s.check("each key now has both tangents, and the curve it builds is cubic", ctx -> {
            var curve = document(ctx).toDef("estest:scenario").durationMagnitude().curve();
            ctx.log("tangent rows: " + tangentRows(ctx) + ", curve: " + (curve == null ? "none" : curve.interp()));
            return tangentRows(ctx) == 4 && curve != null && curve.interp() == Interpolation.CUBIC;
        });
    }

    /** How many tangent rows the Details pane draws. */
    private static int tangentRows(TestContext ctx) {
        return rowsIn(view(ctx), NumberConfigurator.class, "es.effect.curve_in_tangent").size()
                + rowsIn(view(ctx), NumberConfigurator.class, "es.effect.curve_out_tangent").size();
    }

    /**
     * <b>The overflow effects, each a picker over the library</b> — Unreal's {@code OverflowEffects}. They had no row
     * at all, and Save dropped them. Only under a stacking type, as Unreal shows them; an effect is dropped on the +
     * row's picker the way an author gives it one.
     */
    private static void overflow(ScenarioBuilder s) {
        s.check("an effect that does not stack shows no overflow", ctx ->
                EsUiTest.descendantsWithIdPrefix(view(ctx), "es_effect_overflow_add").isEmpty());
        s.step("make it stack", ctx -> selectorById(ctx, "es_effect_stacking_type")
                .selector.setSelected(Stacking.Type.AGGREGATE_BY_TARGET));
        s.settleMs(300);
        // ⚠️ Both groups, outer first: a + inside a folded group has no layout, and the point worked out for it is the
        // pane's edge — where the Stacking header's own fold toggle is, so the press opened the group and added nothing
        s.step("open the stacking and its overflow", ctx -> {
            for (String id : List.of("es_effect_stacking_group", "es_effect_overflow_group")) {
                var group = byId(ctx, id);
                ctx.require("the Details pane has a " + id, group != null);
                ((ConfiguratorGroup) group).setCollapse(false);
            }
            ctx.require("the overflow has an effect list", listWithAdd(ctx, "es_effect_overflow_add") != null);
        });
        s.settleMs(200);
        press(s, "press + on the overflow effects", "es_effect_overflow_add");
        s.settleMs(300);
        s.check("+ adds an overflow row, and it stays", ctx -> document(ctx).overflowEffects().size() == 1);
        s.step("bring its picker on screen", ctx -> EsUiTest.scrollToShow(overflowPicker(ctx)));
        s.settleMs(200);
        s.step("arm a drag of the effect itself", ctx -> EsUiTest.armAssetDrag(ctx, EffectResource.INSTANCE,
                ctx.<IResourcePath>get(EFFECT_PATH).getPathWithType(), "effect"));
        s.settleMs(100);
        EsUiTest.drag(s, "drop it on the overflow picker", EsUiTest.at(EsUiTest.DRAG_SOURCE),
                ctx -> visiblePoint(ctx, "the overflow picker", overflowPicker(ctx)));
        s.settleMs(300);
        s.check("the effect it builds sets that effect off at the limit", ctx -> {
            String path = ctx.<IResourcePath>get(EFFECT_PATH).getPathWithType();
            var built = document(ctx).toDef("estest:scenario");
            ctx.log("overflow built: " + built.overflowEffects() + ", stacking " + built.stacking());
            return built.overflowEffects().equals(List.of(path)) && built.stacking() == Stacking.Type.AGGREGATE_BY_TARGET;
        });
        // ⚠️ what the list holds, not what is saved of it — a blank row the save drops would hide one written twice
        s.check("the list holds that effect alone", ctx ->
                document(ctx).overflowEffects().equals(List.of(ctx.<IResourcePath>get(EFFECT_PATH).getPathWithType())));
        s.screenshot("56_overflow");

        // ---- Clear Stack On Overflow, under the Deny it is read with (Unreal's EditCondition, GameplayEffect.h:2309) ----
        s.check("with Deny off, there is no Clear Stack On Overflow row", ctx -> clearRow(ctx) == null);
        s.step("tick Deny Overflow Application", ctx -> denyRow(ctx).toggle.setOn(true, true));
        s.settleMs(300);
        s.check("Deny ticked, the Clear row is drawn", ctx -> {
            var clear = clearRow(ctx);
            ctx.log("clear row height: " + (clear == null ? "none" : clear.getSizeHeight()));
            return clear != null && clear.getSizeHeight() > 0;
        });
        s.step("tick it", ctx -> clearRow(ctx).toggle.setOn(true, true));
        s.settleMs(200);
        s.check("the effect it builds denies and clears", ctx -> {
            var built = document(ctx).toDef("estest:scenario");
            ctx.log("deny " + built.denyOverflowApplication() + ", clear " + built.clearStackOnOverflow());
            return built.denyOverflowApplication() && built.clearStackOnOverflow();
        });
        // and Deny taken back: the row goes, what it held stays, and it is back as it was with Deny
        s.step("untick Deny", ctx -> denyRow(ctx).toggle.setOn(false, true));
        s.settleMs(300);
        s.check("the Clear row went, and the document still clears", ctx ->
                clearRow(ctx) == null && document(ctx).toDef("estest:scenario").clearStackOnOverflow());
        s.step("tick Deny again", ctx -> denyRow(ctx).toggle.setOn(true, true));
        s.settleMs(300);
        s.check("the Clear row is back, still ticked", ctx -> {
            var clear = clearRow(ctx);
            return clear != null && Boolean.TRUE.equals(clear.getValue());
        });
    }

    /** The overflow's Deny row — required to be there. */
    private static BooleanConfigurator denyRow(TestContext ctx) {
        var deny = rowIn(view(ctx), BooleanConfigurator.class, "es.effect.deny_overflow");
        ctx.require("the overflow has a Deny row", deny != null);
        return deny;
    }

    /** The Clear Stack On Overflow row, or null while Deny is off and it is not drawn. */
    @Nullable
    private static BooleanConfigurator clearRow(TestContext ctx) {
        return rowIn(byId(ctx, "es_effect_clear_rows"), BooleanConfigurator.class, "es.effect.clear_stack_on_overflow");
    }

    /** The first overflow row's picker. */
    @Nullable
    private static AssetRefConfigurator<?> overflowPicker(TestContext ctx) {
        var list = listWithAdd(ctx, "es_effect_overflow_add");
        if (list == null) {
            return null;
        }
        List<AssetRefConfigurator<?>> found = new ArrayList<>();
        collect(list, AssetRefConfigurator.class, found);
        return found.isEmpty() ? null : found.getFirst();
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

        // ⚠️ A new component is Grant Tags, and draws its tag list and nothing else — not the fifteen rows of every kind
        s.check("a new component draws only what its kind reads", ctx ->
                listWithAdd(ctx, "es_effect_grant_add") == null
                        && EsUiTest.descendantsWithIdPrefix(view(ctx), "es_effect_additional").isEmpty());
        // ⚠️ Its kind read off the dropdown's own preview: Unreal's display name for the component, not the file's id
        s.check("its kind reads as words, not the id the file keeps", ctx -> {
            var kind = kindRow(ctx);
            if (kind == null) {
                return false;
            }
            String shown = EsUiTest.textOf(kind.selector.preview).trim();
            String words = Component.translatable(EffectComponentRow.kindKey(EffectComponents.GrantTagsToTarget.KIND))
                    .getString();
            ctx.log("the kind row shows '" + shown + "'");
            return shown.equals(words) && !shown.equals(EffectComponents.GrantTagsToTarget.KIND);
        });
        s.step("make it Apply Additional Effects", ctx -> {
            var kind = kindRow(ctx);
            ctx.require("the new component has a kind row", kind != null);
            kind.selector.setSelected(EffectComponents.AdditionalEffects.KIND);
        });
        s.settleMs(200);
        s.check("which draws its two lists of effects, and no list of abilities", ctx ->
                listWithAdd(ctx, "es_effect_additional_add") != null
                        && listWithAdd(ctx, "es_effect_additional_removal_add") != null
                        && listWithAdd(ctx, "es_effect_grant_add") == null);
        s.step("make it a Grant Abilities", ctx -> {
            var kind = kindRow(ctx);
            ctx.require("the new component has a kind row", kind != null);
            kind.selector.setSelected(EffectComponents.GrantAbilities.KIND);
        });
        s.settleMs(200);
        s.check("which reached the document", ctx ->
                EffectComponents.GrantAbilities.KIND.equals(document(ctx).componentRows().getFirst().kind));
        s.check("and draws its ability list in place of the effect lists", ctx ->
                listWithAdd(ctx, "es_effect_grant_add") != null && listWithAdd(ctx, "es_effect_additional_add") == null);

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
            return grant.ability.isEmpty() && grant.level.value == 1f && grant.inputId == -1
                    && grant.removalPolicy == EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY;
        });
        // Unreal's LevelScalableFloat (AbilitiesGameplayEffectComponent.h:23): the number has its level curve under it
        s.check("its level is a scalable float, with a level curve under the number", ctx ->
                EsUiTest.descendantsWithIdPrefix(view(ctx), "es_effect_grant_level_level_curve").size() == 1);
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
            UIElement button = EsUiTest.descendantsWithIdPrefix(view(ctx), id).getFirst();
            // ⚠️ A button inside a folded group has no size, and the point clamped into the pane for it is the pane's
            // edge — a press there lands on whatever header is beside it, and the failure shows two steps later
            ctx.require("the " + id + " button is laid out (is every group around it open?)",
                    button.getSizeWidth() > 0 && button.getSizeHeight() > 0);
            float[] point = visiblePoint(ctx, "the " + id + " button", button);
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

    /** The first modifier's Set By Caller tag row. */
    private static GameplayTagConfigurator setByCallerPicker(TestContext ctx) {
        var found = setByCallerPickers(ctx);
        ctx.require("the modifier has a Set By Caller tag row", !found.isEmpty());
        return found.getFirst();
    }

    /** Every Set By Caller tag row the Details pane draws. */
    private static List<GameplayTagConfigurator> setByCallerPickers(TestContext ctx) {
        return rowsIn(view(ctx), GameplayTagConfigurator.class, "es.effect.set_by_caller_tag");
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
    private static SelectorConfigurator<EffectComponents.GrantAbilities.RemovalPolicy> removalPolicyRow(
            TestContext ctx) {
        return selectorIn(listWithAdd(ctx, "es_effect_grant_add"), EffectComponents.GrantAbilities.RemovalPolicy.class);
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

    /** The modifier's own attribute field — the first on the pane: a scoped modifier's comes after it. */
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
