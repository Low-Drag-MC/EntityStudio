package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.PeriodInhibitionPolicy;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConditionalRowsConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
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
 * <b>An {@code es_effect} while an author is editing it</b> — the mutable half of {@link EffectDef},
 * which is immutable because the runtime shares one copy of it between every body it is applied to.
 *
 * <p>Laid out the way an author thinks about an effect: <b>how long</b>, <b>what it does</b>
 * (modifiers, each with its own magnitude form and tag filters), <b>what else it does</b>
 * (components), and <b>what a second one does</b> (stacking).
 *
 * <p>⚠️⚠️⚠️ <b>What it reads it writes back.</b> An author who opens an effect and presses Save must get the same
 * effect back — {@code EffectDocumentTest} compares what the codec writes before and after. It did not: a duration or a
 * period came back as a constant, a level curve not at all, the overflow effects were dropped because this had no
 * field for them. Every magnitude here is held whole, as a {@link MagnitudeRow}, for that reason. What it does not
 * keep is what means nothing: a blank reference, a conditional effect that names none — the same rows an author adds
 * and leaves empty, which are dropped on the way out.
 *
 * <p>⚠️ A row with no attribute is <b>kept</b> here and dropped on the way out
 * ({@link EffectDef}'s constructor). An editor that deleted the row an author had just added, the
 * moment they added it and before they had chosen an attribute, would be unusable.
 */
public class EffectDocument implements IConfigurable {

    /** One editable line. Mutable on purpose: a configurator row edits the object it was handed. */
    public static class Row {
        public AttributeRef attribute = AttributeRef.EMPTY;
        public ModOp op = ModOp.ADD_BASE;
        /** How much — the whole magnitude, see {@link MagnitudeRow}. */
        public MagnitudeRow magnitude = new MagnitudeRow();
        /**
         * The two tag filters — <b>containers</b>, edited in place by their rows.
         *
         * <p>⚠️ They were the packed text form, "because that is what the tag container configurator
         * edits" — which had it backwards: the row speaks containers now, and text is a wire format
         * for the things that genuinely store text.
         */
        public final GameplayTagContainer sourceTags = new GameplayTagContainer();
        public final GameplayTagContainer targetTags = new GameplayTagContainer();

        public Row() {
        }

        public Row(EffectModifier modifier) {
            this.attribute = modifier.attribute();
            this.op = modifier.op();
            this.magnitude = MagnitudeRow.of(modifier.magnitude());
            this.sourceTags.set(modifier.sourceTags());
            this.targetTags.set(modifier.targetTags());
        }

        public EffectModifier toModifier() {
            // ⚠️ Copied, then made immutable: the modifier is shared with the runtime and this row
            // goes on being edited, so handing it these very containers would let a built effect
            // change under it.
            return new EffectModifier(attribute, op, magnitude.toMagnitude(),
                    GameplayTagContainer.of(sourceTags.explicit()).immutable(),
                    GameplayTagContainer.of(targetTags.explicit()).immutable());
        }

    }

    /** One cue line — see {@link EffectCue}. Mutable for the same reason a {@link Row} is. */
    public static class CueRow {
        public final GameplayTagContainer tags = new GameplayTagContainer();
        public String magnitudeAttribute = "";
        public float minLevel;
        public float maxLevel;

        public CueRow() {
        }

        public CueRow(EffectCue cue) {
            this.tags.set(cue.tags());
            this.magnitudeAttribute = cue.magnitudeAttribute().id();
            this.minLevel = cue.minLevel();
            this.maxLevel = cue.maxLevel();
        }

        public EffectCue toCue() {
            return new EffectCue(GameplayTagContainer.of(tags.explicit()).immutable(),
                    AttributeRef.of(magnitudeAttribute), minLevel, maxLevel);
        }
    }

    private EffectDuration duration = EffectDuration.INSTANT;
    /** How long, when it has a duration — Unreal's {@code DurationMagnitude}, any of the four forms. */
    private MagnitudeRow durationMagnitude = constant(5f);
    /** The longest it may last — Unreal's {@code MaxDurationMagnitude}, any of the four forms; nothing for no limit. */
    private MagnitudeRow maxDurationMagnitude = new MagnitudeRow();
    /** Seconds between executions; nothing for an effect that does not tick. */
    private MagnitudeRow period = new MagnitudeRow();
    /** ⚠️ True, as Unreal's {@code bExecutePeriodicEffectOnApplication} is. */
    private boolean executeOnApplication = true;
    private PeriodInhibitionPolicy periodInhibitionPolicy = PeriodInhibitionPolicy.NEVER_RESET;
    private final List<Row> rows = new ArrayList<>();
    private final List<EffectComponentRow> componentRows = new ArrayList<>();
    /**
     * ⚠️⚠️⚠️ <b>These were missing entirely</b>, in both directions — see
     * {@link EffectExecutionRow}. An effect with an execution lost it on the first Save anybody did,
     * silently, which for the damage pipeline means the hit quietly stops doing anything.
     */
    private final List<EffectExecutionRow> executionRows = new ArrayList<>();
    private Stacking.Type stacking = Stacking.Type.NONE;
    private int stackLimit;
    private Stacking.DurationPolicy stackDuration = Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION;
    /** ⚠️ Reset, as Unreal's is — see {@link EffectDef#stackPeriod()}. */
    private Stacking.PeriodPolicy stackPeriod = Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION;
    private Stacking.ExpirationPolicy stackExpiration = Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK;
    /** What an application that would take the stack past its limit applies — Unreal's {@code OverflowEffects}. */
    private final List<String> overflowEffects = new ArrayList<>();
    private boolean denyOverflowApplication;
    private boolean clearStackOnOverflow;
    /** ⚠️ True, as Unreal's is — see {@link EffectDef#factorInStackCount()}. */
    private boolean factorInStackCount = true;
    private final List<CueRow> cueRows = new ArrayList<>();
    /** ⚠️ True, as Unreal's is — see {@link EffectDef#requireModifierSuccessToTriggerCues()}. */
    private boolean requireModifierSuccessToTriggerCues = true;
    private boolean suppressStackingCues;

    public EffectDocument() {
    }

    private static MagnitudeRow constant(float seconds) {
        return MagnitudeRow.of(EffectMagnitude.constant(seconds));
    }

    public static EffectDocument of(EffectDef def) {
        EffectDocument document = new EffectDocument();
        document.duration = def.duration();
        // ⚠️ Only an effect that has a duration says how long — the file keeps it for Has Duration alone — so one that
        // has none keeps the document's own default rather than a zero: an author who makes it last next would
        // otherwise save an effect that ends the tick it lands
        if (def.duration() == EffectDuration.HAS_DURATION) {
            document.durationMagnitude = MagnitudeRow.of(def.durationMagnitude());
        }
        document.maxDurationMagnitude = MagnitudeRow.of(def.maxDurationMagnitude());
        document.period = MagnitudeRow.of(def.period());
        // ⚠️ Only an effect with a period says anything here — the file keeps the flag beside the period alone — so one
        // without keeps Unreal's default, which is what an author who gives it a period next expects to find ticked
        document.executeOnApplication = def.period().isNothing() || def.executeOnApplication();
        document.periodInhibitionPolicy = def.periodInhibitionPolicy();
        for (EffectModifier modifier : def.modifiers()) {
            document.rows.add(new Row(modifier));
        }
        for (EffectComponent component : def.components()) {
            document.componentRows.add(EffectComponentRow.of(component));
        }
        for (com.lowdragmc.entitystudio.core.effects.ExecutionDef execution : def.executions()) {
            document.executionRows.add(EffectExecutionRow.of(execution));
        }
        document.stacking = def.stacking();
        document.stackLimit = def.stackLimit();
        document.stackDuration = def.stackDuration();
        document.stackPeriod = def.stackPeriod();
        document.stackExpiration = def.stackExpiration();
        document.overflowEffects.addAll(def.overflowEffects());
        document.denyOverflowApplication = def.denyOverflowApplication();
        document.clearStackOnOverflow = def.clearStackOnOverflow();
        document.factorInStackCount = def.factorInStackCount();
        for (EffectCue cue : def.cues()) {
            document.cueRows.add(new CueRow(cue));
        }
        document.requireModifierSuccessToTriggerCues = def.requireModifierSuccessToTriggerCues();
        document.suppressStackingCues = def.suppressStackingCues();
        return document;
    }

    public EffectDocument copy() {
        return of(toDef(""));
    }

    public EffectDuration duration() {
        return duration;
    }

    public void setDuration(EffectDuration duration) {
        this.duration = duration == null ? EffectDuration.INSTANT : duration;
    }

    /** The duration as a plain number of seconds — what a test or an example usually means. */
    public void setDurationSeconds(float seconds) {
        this.durationMagnitude = constant(seconds);
    }

    /** The duration's magnitude, live — the row the inspector edits. */
    public MagnitudeRow durationMagnitude() {
        return durationMagnitude;
    }

    /** The period as a plain number of seconds. */
    public void setPeriod(float seconds) {
        this.period = constant(seconds);
    }

    /** The period's magnitude, live — the row the inspector edits. */
    public MagnitudeRow period() {
        return period;
    }

    public void setExecuteOnApplication(boolean now) {
        this.executeOnApplication = now;
    }

    public void setStacking(Stacking.Type type, int limit) {
        this.stacking = type == null ? Stacking.Type.NONE : type;
        this.stackLimit = Math.max(0, limit);
    }

    /** The overflow effects, live — what the inspector's list edits. */
    public List<String> overflowEffects() {
        return overflowEffects;
    }

    /** The live rows — an editor adds to and removes from this list. */
    public List<Row> rows() {
        return rows;
    }

    public List<EffectComponentRow> componentRows() {
        return componentRows;
    }

    public List<EffectExecutionRow> executionRows() {
        return executionRows;
    }

    public List<CueRow> cueRows() {
        return cueRows;
    }

    /** @param id the asset's name, which the file carries and the document does not */
    public EffectDef toDef(String id) {
        List<EffectModifier> modifiers = new ArrayList<>(rows.size());
        for (Row row : rows) {
            modifiers.add(row.toModifier());
        }
        EffectDef.Builder builder = EffectDef.builder(id)
                .modifiers(modifiers)
                .stacking(stacking, stackLimit)
                .stackPolicies(stackDuration, stackPeriod, stackExpiration)
                .overflow(EffectRefList.filled(overflowEffects), denyOverflowApplication)
                .clearStackOnOverflow(clearStackOnOverflow)
                .factorInStackCount(factorInStackCount);
        if (duration == EffectDuration.HAS_DURATION) {
            builder.lasting(durationMagnitude.toMagnitude()).maxDuration(maxDurationMagnitude.toMagnitude());
        }
        builder.duration(duration);
        // ⚠️ Whatever the duration is, so a period an author hid by making the effect instant is still there when they
        // make it last again — it reads as nothing to an instant effect (EffectDef.isPeriodic)
        EffectMagnitude every = period.toMagnitude();
        if (!every.isNothing()) {
            builder.every(every, executeOnApplication).periodInhibitionPolicy(periodInhibitionPolicy);
        }
        for (EffectComponentRow row : componentRows) {
            EffectComponent component = row.toComponent();
            if (component != null) {
                builder.component(component);
            }
        }
        for (EffectExecutionRow row : executionRows) {
            // ⚠️ An empty row (no calculation and no conditional effect that names one) is dropped by EffectDef's
            // constructor, which is what a row an author added and changed their mind about comes to.
            builder.execution(row.toDef());
        }
        for (CueRow row : cueRows) {
            builder.cue(row.toCue());   // one with no tags is dropped by the def, as an empty modifier is
        }
        builder.requireModifierSuccessToTriggerCues(requireModifierSuccessToTriggerCues)
                .suppressStackingCues(suppressStackingCues);
        return builder.build();
    }

    // ---- the inspector ----------------------------------------------------------------------

    /**
     * ⚠️⚠️⚠️ <b>Every row here carries a tip, and none of them did until somebody asked.</b>
     *
     * <p>This project sets tips in 596 places — colliders, anim dynamics, notifies, the ABP — and on
     * the <b>entire gameplay editor surface</b>, sixty-five rows across four documents, there were
     * none. "Stacking Expiration Policy" and "Execute On Application" are not self-explanatory.
     *
     * <p>⚠️⚠️ <b>The whole key is spelled out at the call site, not composed from the row's name.</b>
     * It was composed for one commit — {@code tipped("es.effect.timing", row)} doing
     * {@code setTips(key + ".tips")} — which reads better and is <b>invisible to
     * {@code LangCoverageTest}</b>: that test scans string literals, so a key nothing spells cannot
     * be checked to exist, and a deleted translation would show the raw key with nothing failing.
     * Trading "wired up" for "unverifiable" is not an improvement.
     */
    private static <T extends Configurator> T tipped(String tipKey, T row) {
        row.setTips(tipKey);
        return row;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // how long, and under it only what that reads — Unreal's details show the duration magnitude for Has Duration
        // alone, and the period for an effect that lasts
        ConfiguratorGroup timing = tipped("es.effect.timing.tips",
                new ConfiguratorGroup("es.effect.timing", false));
        var policy = new ConfiguratorSelectorConfigurator<EffectDuration>("es.effect.duration",
                this::duration, this::setDuration, EffectDuration.INSTANT, true,
                List.of(EffectDuration.values()), EnumAccessor::getEnumDisplayKey, this::timingRows);
        policy.setTips("es.effect.duration.tips");
        policy.selector.setId("es_effect_duration_policy");
        timing.addConfigurators(policy);
        father.addConfigurators(timing);

        ArrayConfiguratorGroup<Row> lines = tipped("es.effect.modifiers.tips",
                new ArrayConfiguratorGroup<>("es.effect.modifiers", false,
                        () -> rows, this::modifierRow, true));
        lines.setAddDefault(Row::new);
        lines.setCanAdd(true);
        lines.setCanRemove(true);
        lines.setCanReorder(true);
        lines.setOnUpdate(list -> {
            rows.clear();
            rows.addAll(list);
        });
        lines.addButton.setId("es_effect_modifier_add");
        lines.removeButton.setId("es_effect_modifier_remove");
        father.addConfigurators(lines);

        // what a second one does — only once there is stacking at all, as Unreal shows it
        ConfiguratorGroup stack = tipped("es.effect.stacking.tips",
                new ConfiguratorGroup("es.effect.stacking", true));
        stack.setId("es_effect_stacking_group");
        var type = new ConfiguratorSelectorConfigurator<Stacking.Type>("es.effect.stacking_type",
                () -> stacking, value -> stacking = value == null ? Stacking.Type.NONE : value, Stacking.Type.NONE, true,
                List.of(Stacking.Type.values()), EnumAccessor::getEnumDisplayKey, this::stackingRows);
        type.setTips("es.effect.stacking_type.tips");
        type.selector.setId("es_effect_stacking_type");
        stack.addConfigurators(type);
        father.addConfigurators(stack);

        // what it looks like: Unreal's GameplayCues category — the list, and its two switches
        ConfiguratorGroup looks = tipped("es.effect.cues_group.tips",
                new ConfiguratorGroup("es.effect.cues_group", true));
        ArrayConfiguratorGroup<CueRow> cues = tipped("es.effect.cues.tips",
                new ArrayConfiguratorGroup<>("es.effect.cues", false, () -> cueRows, this::cueRow, true));
        cues.setAddDefault(CueRow::new);
        cues.setCanAdd(true);
        cues.setCanRemove(true);
        cues.setCanReorder(true);
        cues.setOnUpdate(list -> {
            cueRows.clear();
            cueRows.addAll(list);
        });
        cues.addButton.setId("es_effect_cue_add");
        cues.removeButton.setId("es_effect_cue_remove");
        looks.addConfigurators(cues);
        looks.addConfigurators(tipped("es.effect.require_modifier_success_to_trigger_cues.tips",
                new BooleanConfigurator("es.effect.require_modifier_success_to_trigger_cues",
                        () -> requireModifierSuccessToTriggerCues,
                        value -> requireModifierSuccessToTriggerCues = value, true, true)));
        looks.addConfigurators(tipped("es.effect.suppress_stacking_cues.tips",
                new BooleanConfigurator("es.effect.suppress_stacking_cues",
                        () -> suppressStackingCues, value -> suppressStackingCues = value, false, true)));
        father.addConfigurators(looks);

        ArrayConfiguratorGroup<EffectComponentRow> parts = tipped("es.effect.components.tips",
                new ArrayConfiguratorGroup<>(
                        "es.effect.components", true, () -> componentRows,
                        EffectComponentRow::configurator, true));
        parts.setAddDefault(EffectComponentRow::new);
        parts.setCanAdd(true);
        parts.setCanRemove(true);
        parts.setCanReorder(true);
        parts.setOnUpdate(list -> {
            componentRows.clear();
            componentRows.addAll(list);
        });
        parts.addButton.setId("es_effect_component_add");
        parts.removeButton.setId("es_effect_component_remove");
        father.addConfigurators(parts);

        // ⚠️⚠️ Last, because it is the heaviest row and an effect that has one usually has one.
        ArrayConfiguratorGroup<EffectExecutionRow> executions = tipped("es.effect.executions.tips",
                new ArrayConfiguratorGroup<>(
                        "es.effect.executions", true, () -> executionRows,
                        EffectExecutionRow::configurator, true));
        executions.setAddDefault(EffectExecutionRow::new);
        executions.setCanAdd(true);
        executions.setCanRemove(true);
        executions.setCanReorder(true);
        executions.setOnUpdate(list -> {
            executionRows.clear();
            executionRows.addAll(list);
        });
        executions.addButton.setId("es_effect_execution_add");
        executions.removeButton.setId("es_effect_execution_remove");
        father.addConfigurators(executions);
    }

    /**
     * The rows under the duration policy: how long, for Has Duration; the period, for anything that lasts — a scalable
     * float, as Unreal's {@code Period} is ({@code GameplayEffect.h:2267-2268}); a form Java gave it is kept, not offered —
     * and what only a period reads, while its number is above zero, as Unreal shows them
     * ({@code GameplayEffectDetails.cpp:54-60}), or it is a form Java gave.
     */
    private void timingRows(EffectDuration chosen, ConfiguratorGroup under) {
        if (chosen == EffectDuration.HAS_DURATION) {
            under.addConfigurator(MagnitudeRow.configurator("es.effect.duration_magnitude",
                    "es.effect.duration_magnitude.tips", () -> durationMagnitude, () -> { }, "es_effect_duration"));
            // Unreal's shows beside the duration, for Has Duration alone (GameplayEffect.h:2262-2264)
            under.addConfigurator(MagnitudeRow.configurator("es.effect.max_duration_magnitude",
                    "es.effect.max_duration_magnitude.tips", () -> maxDurationMagnitude, () -> { },
                    "es_effect_max_duration"));
        }
        if (!chosen.lasts()) {
            return;
        }
        under.addConfigurator(MagnitudeRow.scalableConfigurator("es.effect.period", "es.effect.period.tips",
                () -> period, () -> { }, "es_effect_period"));
        var periodic = new ConditionalRowsConfigurator(
                () -> period.type != MagnitudeType.SCALABLE_FLOAT || period.value > 0f, rows -> {
                    rows.addConfigurator(tipped("es.effect.execute_on_application.tips",
                            new BooleanConfigurator("es.effect.execute_on_application",
                                    () -> executeOnApplication, value -> executeOnApplication = value, true, true)));
                    var inhibition = new SelectorConfigurator<>("es.effect.period_inhibition_policy",
                            () -> periodInhibitionPolicy,
                            value -> periodInhibitionPolicy = value == null ? PeriodInhibitionPolicy.NEVER_RESET : value,
                            PeriodInhibitionPolicy.NEVER_RESET, true,
                            List.of(PeriodInhibitionPolicy.values()), EnumAccessor::getEnumDisplayKey);
                    rows.addConfigurator(tipped("es.effect.period_inhibition_policy.tips", inhibition));
                });
        periodic.setId("es_effect_periodic_rows");
        under.addConfigurator(periodic);
    }

    /** The rows under a stacking type other than none: the limit, the three policies, the count, the overflow. */
    private void stackingRows(Stacking.Type chosen, ConfiguratorGroup under) {
        if (chosen == Stacking.Type.NONE) {
            return;
        }
        under.addConfigurator(tipped("es.effect.stack_limit.tips",
                new NumberConfigurator("es.effect.stack_limit",
                        () -> stackLimit, value -> stackLimit = Math.max(0, value.intValue()), 0, true)));
        under.addConfigurator(tipped("es.effect.stack_duration.tips",
                new SelectorConfigurator<>("es.effect.stack_duration",
                        () -> stackDuration,
                        value -> stackDuration = value == null
                                ? Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION : value,
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION, true,
                        List.of(Stacking.DurationPolicy.values()), EnumAccessor::getEnumDisplayKey)));
        under.addConfigurator(tipped("es.effect.stack_period.tips",
                new SelectorConfigurator<>("es.effect.stack_period",
                        () -> stackPeriod,
                        value -> stackPeriod = value == null ? Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION : value,
                        Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION, true,
                        List.of(Stacking.PeriodPolicy.values()), EnumAccessor::getEnumDisplayKey)));
        under.addConfigurator(tipped("es.effect.stack_expiration.tips",
                new SelectorConfigurator<>("es.effect.stack_expiration",
                        () -> stackExpiration,
                        value -> stackExpiration = value == null ? Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK : value,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK, true,
                        List.of(Stacking.ExpirationPolicy.values()), EnumAccessor::getEnumDisplayKey)));
        under.addConfigurator(tipped("es.effect.factor_in_stack_count.tips",
                new BooleanConfigurator("es.effect.factor_in_stack_count",
                        () -> factorInStackCount, value -> factorInStackCount = value, true, true)));
        // Unreal's Overflow category: what an application past the limit sets off, whether it is turned away, and
        // whether the whole stack goes with it
        ConfiguratorGroup overflow = tipped("es.effect.overflow.tips", new ConfiguratorGroup("es.effect.overflow", true));
        overflow.setId("es_effect_overflow_group");
        overflow.addConfigurators(EffectRefList.of("es.effect.overflow_effects", "es.effect.overflow_effects.tips",
                () -> overflowEffects, () -> { }, "es_effect_overflow_add"));
        overflow.addConfigurators(tipped("es.effect.deny_overflow.tips",
                new BooleanConfigurator("es.effect.deny_overflow",
                        () -> denyOverflowApplication, value -> denyOverflowApplication = value, false, true)));
        // only under Deny, which it is read with — Unreal's EditCondition (GameplayEffect.h:2309)
        var clear = new ConditionalRowsConfigurator(() -> denyOverflowApplication, rows -> rows.addConfigurator(tipped(
                "es.effect.clear_stack_on_overflow.tips", new BooleanConfigurator(
                        "es.effect.clear_stack_on_overflow", () -> clearStackOnOverflow,
                        value -> clearStackOnOverflow = value, false, true))));
        clear.setId("es_effect_clear_rows");
        overflow.addConfigurators(clear);
        under.addConfigurator(overflow);
    }

    /** One cue's row: its tags, the attribute its raw magnitude reads, and the level range. */
    private Configurator cueRow(Supplier<CueRow> get, Consumer<CueRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator
                .of("es.effect.cue_tags", () -> get.get().tags, value -> set.accept(get.get()), true)
                .setTips("es.effect.cue_tags.tips"));
        row.addConfigurators(new AttributeConfigurator("es.effect.cue_magnitude_attribute",
                () -> get.get().magnitudeAttribute,
                id -> {
                    get.get().magnitudeAttribute = id == null ? "" : id;
                    set.accept(get.get());
                }, true, true).setTips("es.effect.cue_magnitude_attribute.tips"));
        row.addConfigurators(new NumberConfigurator("es.effect.cue_min_level",
                () -> get.get().minLevel,
                value -> {
                    get.get().minLevel = value.floatValue();
                    set.accept(get.get());
                }, 0f, true).setTips("es.effect.cue_min_level.tips"));
        row.addConfigurators(new NumberConfigurator("es.effect.cue_max_level",
                () -> get.get().maxLevel,
                value -> {
                    get.get().maxLevel = value.floatValue();
                    set.accept(get.get());
                }, 0f, true).setTips("es.effect.cue_max_level.tips"));
        return row;
    }

    /**
     * One modifier's row: the attribute, the operation, how much ({@link MagnitudeRow} — its form, and under it what
     * that form reads), and the two tag filters.
     */
    private Configurator modifierRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        // ⚠️⚠️ A picker, not a dropdown. How many attributes a project has is up to the project —
        // the built-ins are already nine and an es_attribute_set adds as many as it likes — so the
        // field that names one is a search box, like the tag field beside it. It also lists both
        // routes: an attribute an author declared in an es_attribute_set is as real as es:health.
        row.addConfigurators(new AttributeConfigurator("es.effect.attribute",
                () -> get.get().attribute.id(),
                id -> {
                    get.get().attribute = AttributeRef.of(id == null ? "" : id);
                    set.accept(get.get());
                }, true).setTips("es.effect.attribute.tips"));
        row.addConfigurators(new SelectorConfigurator<>("es.effect.op",
                () -> get.get().op,
                op -> {
                    get.get().op = op == null ? ModOp.ADD_BASE : op;
                    set.accept(get.get());
                },
                ModOp.ADD_BASE, true, List.of(ModOp.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.op.tips"));
        row.addConfigurators(MagnitudeRow.configurator("es.effect.magnitude_type", "es.effect.magnitude_type.tips",
                () -> get.get().magnitude, () -> set.accept(get.get()), "es_effect_modifier"));

        // ⚠️ Containers, through the row's container form — a modifier's filters are two sets of
        // tags, and an editor row holding them as packed text was the adapter pointing the wrong way.
        ConfiguratorGroup filters = tipped("es.effect.filters.tips",
                new ConfiguratorGroup("es.effect.filters", true));
        filters.addConfigurators(com.lowdragmc.entitystudio.gui.editor.configurator
                .GameplayTagContainerConfigurator.of("es.effect.source_tags",
                () -> get.get().sourceTags, value -> set.accept(get.get()), true)
                .setTips("es.effect.source_tags.tips"));
        filters.addConfigurators(com.lowdragmc.entitystudio.gui.editor.configurator
                .GameplayTagContainerConfigurator.of("es.effect.target_tags",
                () -> get.get().targetTags, value -> set.accept(get.get()), true)
                .setTips("es.effect.target_tags.tips"));
        row.addConfigurators(filters);
        return row;
    }
}
