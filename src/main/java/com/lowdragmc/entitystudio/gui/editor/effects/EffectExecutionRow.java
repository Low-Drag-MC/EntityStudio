package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.ScopedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.CalculationConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>One execution row of an effect, while an author is editing it</b> — the mutable form of
 * {@link ExecutionDef} (doc 33 §4.3 / §19).
 *
 * <h2>⚠️⚠️⚠️ What this fixed, which was not "no UI"</h2>
 *
 * <p>{@code EffectDocument} did not read {@code def.executions()} and did not write them either. So
 * an effect with an execution — the whole of the damage pipeline — <b>lost it the moment anybody
 * opened that effect in the editor and pressed Save</b>. Not greyed out, not refused: gone, with the
 * asset still loading and the hit quietly doing nothing afterwards. The round trip is the fix; the
 * inspector below is what makes the feature reachable at all.
 *
 * <p>Everything an execution carries is always drawn — the formula, its passed-in tags, the scoped modifiers and the
 * follow-ups all mean something whatever the formula is. A scoped modifier's own row is the exception that shows two
 * shapes in one (see {@link ScopedRow}); its magnitude is a {@link MagnitudeRow}, held whole.
 */
public class EffectExecutionRow {

    /**
     * Which formula runs. Empty means the row is only "and also apply these", which Unreal allows
     * and which is what makes a calculation-less row an unconditional follow-up.
     */
    public String calculation = "";
    /**
     * Tags the row hands the calculation — Unreal's {@code PassedInTags}. Not the effect's tags and
     * not the body's: they belong to <i>this row</i>, so one effect can run one formula twice with
     * different flavours.
     */
    public final GameplayTagContainer passedInTags = new GameplayTagContainer();
    public final List<ScopedRow> scoped = new ArrayList<>();
    public final List<ConditionalRow> conditionals = new ArrayList<>();

    /** One scoped modifier — see {@link ScopedModifier} for the two shapes it has. */
    public static class ScopedRow {
        /**
         * ⚠️ Which shape this is. A capture-backed one adjusts an attribute <i>for this execution
         * only</i>; a transient is a named number the formula reads back. Both are in the same row
         * because they are the same idea seen from two sides.
         */
        public boolean isTransient;
        public String transientName = "";
        public AttributeRef attribute = AttributeRef.of("");
        /** Whose — the source's to begin with, as Unreal's captured attribute is (see {@link MagnitudeRow#captureSide}). */
        public AttributeCapture.Side side = AttributeCapture.Side.SOURCE;
        /**
         * ⚠️ Which reading of the attribute it adjusts — part of what a scoped modifier is matched to the formula's
         * capture by ({@code ExecutionContext.keyOf}: side, calculation, attribute). It was always written as the
         * attribute's value, so a scoped modifier over a formula's base-value capture reached nothing.
         */
        public AttributeCapture.Calculation calculation = AttributeCapture.Calculation.MAGNITUDE;
        /** Whether the source side is read as it was when the spec was made — {@code EffectSpec.sourceFor}. */
        public boolean snapshot;
        public ModOp op = ModOp.ADD_BASE;
        /** By how much — the whole magnitude, see {@link MagnitudeRow}; it was saved as a constant whatever it was. */
        public MagnitudeRow magnitude = new MagnitudeRow();

        public ScopedRow() {
        }

        public ScopedRow(ScopedModifier from) {
            this.isTransient = from.isTransient();
            this.transientName = from.transientName();
            this.attribute = from.capture().attribute();
            this.side = from.capture().side();
            this.calculation = from.capture().calculation();
            this.snapshot = from.capture().snapshot();
            this.op = from.op();
            this.magnitude = MagnitudeRow.of(from.magnitude());
        }

        public ScopedModifier toModifier() {
            EffectMagnitude value = magnitude.toMagnitude();
            return isTransient
                    ? ScopedModifier.transientValue(transientName, op, value)
                    : ScopedModifier.over(new AttributeCapture(attribute, side, calculation, snapshot), op, value);
        }
    }

    /**
     * One effect another brings along — the row brings it when the calculation says the hit landed; an Additional
     * Effects component, on application, where its removal policy is drawn too.
     */
    public static class ConditionalRow {
        public String effect = "";
        public final GameplayTagContainer requiredSourceTags = new GameplayTagContainer();
        public ConditionalEffect.RemovalPolicy removalPolicy =
                ConditionalEffect.RemovalPolicy.GRANTED_EFFECT_CONTROLS_OWN_LIFETIME;
        public int stackCountToRemove = -1;

        public ConditionalRow() {
        }

        public ConditionalRow(ConditionalEffect from) {
            this.effect = from.effect();
            this.requiredSourceTags.addAll(from.requiredSourceTags());
            this.removalPolicy = from.removalPolicy();
            this.stackCountToRemove = from.stackCountToRemove();
        }

        public ConditionalEffect toConditional() {
            return new ConditionalEffect(effect,
                    GameplayTagContainer.of(requiredSourceTags.explicit()).immutable(), removalPolicy,
                    stackCountToRemove);
        }
    }

    public static EffectExecutionRow of(ExecutionDef def) {
        EffectExecutionRow row = new EffectExecutionRow();
        row.calculation = def.calculation();
        row.passedInTags.addAll(def.passedInTags());
        for (ScopedModifier scoped : def.scopedModifiers()) {
            row.scoped.add(new ScopedRow(scoped));
        }
        for (ConditionalEffect conditional : def.conditionalEffects()) {
            row.conditionals.add(new ConditionalRow(conditional));
        }
        return row;
    }

    public ExecutionDef toDef() {
        List<ScopedModifier> modifiers = new ArrayList<>(scoped.size());
        for (ScopedRow row : scoped) {
            modifiers.add(row.toModifier());
        }
        List<ConditionalEffect> effects = new ArrayList<>(conditionals.size());
        for (ConditionalRow row : conditionals) {
            if (!row.effect.isEmpty()) {
                effects.add(row.toConditional());
            }
        }
        // ⚠️ A snapshot of the containers, not the containers: the document goes on being edited.
        return new ExecutionDef(calculation,
                GameplayTagContainer.of(passedInTags.explicit()).immutable(), modifiers, effects);
    }

    /** The inspector for one row. */
    public static Configurator configurator(Supplier<EffectExecutionRow> get,
                                            Consumer<EffectExecutionRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        // ⚠️⚠️ A picker, not a text box and not a dropdown. The formulas a project has are the
        // built-in ones PLUS every es_calculation in its library, and that second half is unbounded
        // — the same reason the attribute field beside it is a search box rather than a selector.
        row.addConfigurators(new CalculationConfigurator("es.effect.execution_calculation",
                () -> get.get().calculation,
                id -> {
                    get.get().calculation = id == null ? "" : id;
                    set.accept(get.get());
                }, true).setTips("es.effect.execution_calculation.tips"));
        row.addConfigurators(GameplayTagContainerConfigurator.of("es.effect.execution_passed_in_tags",
                () -> get.get().passedInTags, value -> set.accept(get.get()), true)
                .setTips("es.effect.execution_passed_in_tags.tips"));

        // ⚠️⚠️ The rows are built knowing which formula this execution names, because the formula
        // decides what may be scope-modified on it (Unreal's InvalidScopedModifierAttributes) and
        // which names count as temporary variables (ValidTransientAggregatorIdentifiers). Without
        // the reference those two class defaults have no reader and are decoration.
        ArrayConfiguratorGroup<ScopedRow> scoped = new ArrayConfiguratorGroup<>(
                "es.effect.execution_scoped", true, () -> get.get().scoped,
                (rowGet, rowSet) -> scopedRow(rowGet, rowSet, () -> get.get().calculation), true);
        scoped.setAddDefault(ScopedRow::new);
        scoped.setCanAdd(true);
        scoped.setCanRemove(true);
        scoped.setOnUpdate(list -> {
            get.get().scoped.clear();
            get.get().scoped.addAll(list);
            set.accept(get.get());
        });
        scoped.setTips("es.effect.execution_scoped.tips");
        scoped.addButton.setId("es_effect_scoped_add");
        row.addConfigurators(scoped);

        ArrayConfiguratorGroup<ConditionalRow> conditionals = new ArrayConfiguratorGroup<>(
                "es.effect.execution_conditionals", true, () -> get.get().conditionals,
                EffectExecutionRow::conditionalRow, true);
        conditionals.setAddDefault(ConditionalRow::new);
        conditionals.setCanAdd(true);
        conditionals.setCanRemove(true);
        conditionals.setOnUpdate(list -> {
            get.get().conditionals.clear();
            get.get().conditionals.addAll(list);
            set.accept(get.get());
        });
        conditionals.setTips("es.effect.execution_conditionals.tips");
        conditionals.addButton.setId("es_effect_conditional_add");
        row.addConfigurators(conditionals);
        return row;
    }

    /**
     * One scoped modifier.
     *
     * @param formula what the execution row names — read live, because an author may change the
     *                formula with these rows open, and the formula is what decides which of them
     *                are legal (doc 33 §24)
     */
    private static Configurator scopedRow(Supplier<ScopedRow> get, Consumer<ScopedRow> set,
                                          Supplier<String> formula) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new BooleanConfigurator("es.effect.scoped_is_transient",
                () -> get.get().isTransient,
                value -> {
                    get.get().isTransient = Boolean.TRUE.equals(value);
                    set.accept(get.get());
                }, false, true).setTips("es.effect.scoped_is_transient.tips"));
        // ⚠️ A picker over the names the formula declares, not a free text box — a transient whose
        // name the formula never mentions is a modifier that silently does nothing, and this is the
        // one place the author could have been told.
        row.addConfigurators(TransientNameConfigurator.of("es.effect.scoped_transient_name",
                () -> get.get().transientName,
                value -> {
                    get.get().transientName = value == null ? "" : value;
                    set.accept(get.get());
                }, formula).setTips("es.effect.scoped_transient_name.tips"));
        row.addConfigurators(new AttributeConfigurator("es.effect.scoped_attribute",
                () -> get.get().attribute.id(),
                id -> {
                    get.get().attribute = AttributeRef.of(id == null ? "" : id);
                    set.accept(get.get());
                }, true, false,
                id -> com.lowdragmc.entitystudio.gui.editor.calculation.CalculationLookup
                        .allowsScopedModifier(formula.get(), id)).setTips("es.effect.scoped_attribute.tips"));
        row.addConfigurators(new SelectorConfigurator<>("es.effect.scoped_side",
                () -> get.get().side,
                value -> {
                    get.get().side = value == null ? AttributeCapture.Side.SOURCE : value;
                    set.accept(get.get());
                }, AttributeCapture.Side.SOURCE, true,
                List.of(AttributeCapture.Side.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.scoped_side.tips"));
        row.addConfigurators(new SelectorConfigurator<>("es.effect.scoped_calculation",
                () -> get.get().calculation,
                value -> {
                    get.get().calculation = value == null ? AttributeCapture.Calculation.MAGNITUDE : value;
                    set.accept(get.get());
                }, AttributeCapture.Calculation.MAGNITUDE, true,
                List.of(AttributeCapture.Calculation.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.scoped_calculation.tips"));
        row.addConfigurators(new BooleanConfigurator("es.effect.snapshot",
                () -> get.get().snapshot,
                value -> {
                    get.get().snapshot = Boolean.TRUE.equals(value);
                    set.accept(get.get());
                }, false, true).setTips("es.effect.snapshot.tips"));
        row.addConfigurators(new SelectorConfigurator<>("es.effect.scoped_op",
                () -> get.get().op,
                value -> {
                    get.get().op = value == null ? ModOp.ADD_BASE : value;
                    set.accept(get.get());
                }, ModOp.ADD_BASE, true, List.of(ModOp.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.scoped_op.tips"));
        row.addConfigurators(MagnitudeRow.configurator("es.effect.scoped_magnitude",
                "es.effect.scoped_magnitude.tips", () -> get.get().magnitude, () -> set.accept(get.get()),
                "es_effect_scoped"));
        return row;
    }

    private static Configurator conditionalRow(Supplier<ConditionalRow> get, Consumer<ConditionalRow> set) {
        return conditionalRow(get, set, false);
    }

    /**
     * One conditional effect's row — with {@code withRemoval}, its removal policy too, and how many stacks come off only
     * when it comes off at all (Unreal's {@code EditCondition}, {@code GameplayEffect.h:517}). An execution's are drawn
     * without it: Unreal reads the policy only for an Additional Effects component's ({@code :510-511}).
     */
    static Configurator conditionalRow(Supplier<ConditionalRow> get, Consumer<ConditionalRow> set,
                                       boolean withRemoval) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        // a picker over the library, as every other reference row is (doc 33 §24.1)
        row.addConfigurators(AssetPickers.row("es.effect.conditional_effect", ESAssetKinds.EFFECT,
                () -> get.get().effect,
                value -> {
                    get.get().effect = value == null ? "" : value;
                    set.accept(get.get());
                }).setTips("es.effect.conditional_effect.tips"));
        row.addConfigurators(GameplayTagContainerConfigurator.of("es.effect.conditional_required_source_tags",
                () -> get.get().requiredSourceTags, value -> set.accept(get.get()), true)
                .setTips("es.effect.conditional_required_source_tags.tips"));
        if (withRemoval) {
            var policy = new ConfiguratorSelectorConfigurator<ConditionalEffect.RemovalPolicy>(
                    "es.effect.conditional_removal_policy",
                    () -> get.get().removalPolicy,
                    chosen -> {
                        get.get().removalPolicy = chosen == null
                                ? ConditionalEffect.RemovalPolicy.GRANTED_EFFECT_CONTROLS_OWN_LIFETIME : chosen;
                        set.accept(get.get());
                    }, ConditionalEffect.RemovalPolicy.GRANTED_EFFECT_CONTROLS_OWN_LIFETIME, true,
                    List.of(ConditionalEffect.RemovalPolicy.values()), EnumAccessor::getEnumDisplayKey,
                    (chosen, rows) -> {
                        if (chosen == ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END) {
                            rows.addConfigurator(new NumberConfigurator("es.effect.conditional_stack_count_to_remove",
                                    () -> get.get().stackCountToRemove,
                                    value -> {
                                        int count = value.intValue();
                                        get.get().stackCountToRemove = count <= 0 ? -1 : count;
                                        set.accept(get.get());
                                    }, -1, true).setRange(-1, Integer.MAX_VALUE)
                                    .setTips("es.effect.conditional_stack_count_to_remove.tips"));
                        }
                    });
            policy.setTips("es.effect.conditional_removal_policy.tips");
            row.addConfigurators(policy);
        }
        return row;
    }
}
