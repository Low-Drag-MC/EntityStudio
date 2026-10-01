package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CustomMagnitudes;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.PeriodInhibitionPolicy;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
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
 * <p>⚠️ A row with no attribute is <b>kept</b> here and dropped on the way out
 * ({@link EffectDef}'s constructor). An editor that deleted the row an author had just added, the
 * moment they added it and before they had chosen an attribute, would be unusable.
 */
public class EffectDocument implements IConfigurable {

    /** One editable line. Mutable on purpose: a configurator row edits the object it was handed. */
    public static class Row {
        public AttributeRef attribute = AttributeRef.EMPTY;
        public ModOp op = ModOp.ADD_BASE;
        public MagnitudeType magnitudeType = MagnitudeType.SCALABLE_FLOAT;
        /** The constant, or the coefficient for an attribute-based magnitude. */
        public float value;
        /** Attribute-based only. */
        public String captureAttribute = "";
        public AttributeCapture.Side captureSide = AttributeCapture.Side.TARGET;
        public AttributeCapture.Calculation captureCalculation = AttributeCapture.Calculation.MAGNITUDE;
        public boolean snapshot = true;
        public float preAdd;
        public float postAdd;
        /** Set By Caller: the tag the caller passes the number under — the one an author picks. */
        public GameplayTag dataTag = GameplayTag.NONE;
        /**
         * Set By Caller under a plain name — Unreal's {@code DataName}: carried through so a Java-made effect opened here keeps
         * it, and not editable, as Unreal's is not.
         */
        public String dataName = "";
        /** Custom: which registered calculation. */
        public String calculation = "";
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
            EffectMagnitude magnitude = modifier.magnitude();
            this.magnitudeType = magnitude.type();
            this.value = magnitude.value();
            this.captureAttribute = magnitude.capture().attribute().id();
            this.captureSide = magnitude.capture().side();
            this.captureCalculation = magnitude.capture().calculation();
            this.snapshot = magnitude.capture().snapshot();
            this.preAdd = magnitude.preAdd();
            this.postAdd = magnitude.postAdd();
            this.dataTag = magnitude.dataTag();
            this.dataName = magnitude.dataName();
            this.calculation = magnitude.calculation();
            this.sourceTags.set(modifier.sourceTags());
            this.targetTags.set(modifier.targetTags());
        }

        public EffectModifier toModifier() {
            EffectMagnitude magnitude = switch (magnitudeType) {
                case SCALABLE_FLOAT -> EffectMagnitude.constant(value);
                case ATTRIBUTE_BASED -> EffectMagnitude.fromAttribute(value,
                        new AttributeCapture(AttributeRef.of(captureAttribute), captureSide,
                                captureCalculation, snapshot), preAdd, postAdd);
                case SET_BY_CALLER -> dataTag.isValid() || dataName.isEmpty() ? EffectMagnitude.setByCaller(dataTag)
                        : EffectMagnitude.setByCallerName(dataName);
                case CUSTOM -> EffectMagnitude.custom(calculation);
            };
            // ⚠️ Copied, then made immutable: the modifier is shared with the runtime and this row
            // goes on being edited, so handing it these very containers would let a built effect
            // change under it.
            return new EffectModifier(attribute, op, magnitude,
                    GameplayTagContainer.of(sourceTags.explicit()).immutable(),
                    GameplayTagContainer.of(targetTags.explicit()).immutable());
        }

        public Row copy() {
            return new Row(toModifier());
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
    private float durationSeconds = 5f;
    private float period;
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
    private Stacking.PeriodPolicy stackPeriod = Stacking.PeriodPolicy.NEVER_RESET;
    private Stacking.ExpirationPolicy stackExpiration = Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK;
    /** ⚠️ True, as Unreal's is — see {@link EffectDef#factorInStackCount()}. */
    private boolean factorInStackCount = true;
    private final List<CueRow> cueRows = new ArrayList<>();
    /** ⚠️ True, as Unreal's is — see {@link EffectDef#requireModifierSuccessToTriggerCues()}. */
    private boolean requireModifierSuccessToTriggerCues = true;
    private boolean suppressStackingCues;

    public EffectDocument() {
    }

    public static EffectDocument of(EffectDef def) {
        EffectDocument document = new EffectDocument();
        document.duration = def.duration();
        document.durationSeconds = def.durationMagnitude().value();
        document.period = def.period().value();
        document.executeOnApplication = def.executeOnApplication();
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

    public void setDurationSeconds(float seconds) {
        this.durationSeconds = seconds;
    }

    public void setPeriod(float seconds) {
        this.period = seconds;
    }

    public void setExecuteOnApplication(boolean now) {
        this.executeOnApplication = now;
    }

    public void setStacking(Stacking.Type type, int limit) {
        this.stacking = type == null ? Stacking.Type.NONE : type;
        this.stackLimit = Math.max(0, limit);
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
                .duration(duration)
                .modifiers(modifiers)
                .stacking(stacking, stackLimit)
                .stackPolicies(stackDuration, stackPeriod, stackExpiration)
                .factorInStackCount(factorInStackCount);
        if (duration == EffectDuration.HAS_DURATION) {
            builder.lasting(durationSeconds);
        }
        if (period > 0f) {
            builder.every(period, executeOnApplication).periodInhibitionPolicy(periodInhibitionPolicy);
        }
        for (EffectComponentRow row : componentRows) {
            EffectComponent component = row.toComponent();
            if (component != null) {
                builder.component(component);
            }
        }
        for (EffectExecutionRow row : executionRows) {
            // ⚠️ The builder drops an empty row itself (no calculation and no conditional effects),
            // which is what a row an author added and changed their mind about comes to.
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
     * none. "Stacking Expiration Policy" and "Execute On Application" are not self-explanatory, and
     * {@link #modifierRow}'s own javadoc even said <i>"the tips say which apply to which"</i>, which
     * was describing code nobody had written.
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
        ConfiguratorGroup timing = tipped("es.effect.timing.tips",
                new ConfiguratorGroup("es.effect.timing", false));
        timing.addConfigurators(tipped("es.effect.duration.tips",
                new SelectorConfigurator<>("es.effect.duration",
                        this::duration, this::setDuration, EffectDuration.INSTANT, true,
                        List.of(EffectDuration.values()), EnumAccessor::getEnumDisplayKey)));
        timing.addConfigurators(tipped("es.effect.duration_seconds.tips",
                new NumberConfigurator("es.effect.duration_seconds",
                        () -> durationSeconds, value -> durationSeconds = value.floatValue(), 5f, true)));
        timing.addConfigurators(tipped("es.effect.period.tips", new NumberConfigurator("es.effect.period",
                () -> period, value -> period = value.floatValue(), 0f, true)));
        timing.addConfigurators(tipped("es.effect.execute_on_application.tips",
                new BooleanConfigurator("es.effect.execute_on_application",
                        () -> executeOnApplication, value -> executeOnApplication = value, true, true)));
        timing.addConfigurators(tipped("es.effect.period_inhibition_policy.tips",
                new SelectorConfigurator<>("es.effect.period_inhibition_policy",
                        () -> periodInhibitionPolicy, value -> periodInhibitionPolicy = value,
                        PeriodInhibitionPolicy.NEVER_RESET, true,
                        List.of(PeriodInhibitionPolicy.values()), EnumAccessor::getEnumDisplayKey)));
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

        ConfiguratorGroup stack = tipped("es.effect.stacking.tips",
                new ConfiguratorGroup("es.effect.stacking", true));
        stack.addConfigurators(tipped("es.effect.stacking_type.tips",
                new SelectorConfigurator<>("es.effect.stacking_type",
                        () -> stacking, value -> stacking = value, Stacking.Type.NONE, true,
                        List.of(Stacking.Type.values()), EnumAccessor::getEnumDisplayKey)));
        stack.addConfigurators(tipped("es.effect.stack_limit.tips",
                new NumberConfigurator("es.effect.stack_limit",
                        () -> stackLimit, value -> stackLimit = value.intValue(), 0, true)));
        stack.addConfigurators(tipped("es.effect.stack_duration.tips",
                new SelectorConfigurator<>("es.effect.stack_duration",
                        () -> stackDuration, value -> stackDuration = value,
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION, true,
                        List.of(Stacking.DurationPolicy.values()), EnumAccessor::getEnumDisplayKey)));
        stack.addConfigurators(tipped("es.effect.stack_period.tips",
                new SelectorConfigurator<>("es.effect.stack_period",
                        () -> stackPeriod, value -> stackPeriod = value, Stacking.PeriodPolicy.NEVER_RESET, true,
                        List.of(Stacking.PeriodPolicy.values()), EnumAccessor::getEnumDisplayKey)));
        stack.addConfigurators(tipped("es.effect.stack_expiration.tips",
                new SelectorConfigurator<>("es.effect.stack_expiration",
                        () -> stackExpiration, value -> stackExpiration = value,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK, true,
                        List.of(Stacking.ExpirationPolicy.values()), EnumAccessor::getEnumDisplayKey)));
        stack.addConfigurators(tipped("es.effect.factor_in_stack_count.tips",
                new BooleanConfigurator("es.effect.factor_in_stack_count",
                        () -> factorInStackCount, value -> factorInStackCount = value, true, true)));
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
     * One modifier's row.
     *
     * <p>⚠️ Every field of every magnitude form is shown at once rather than swapped by the type.
     * A row that changed shape as a dropdown moved is nicer and is a second source of truth about
     * which fields mean anything — the tips say which apply to which, and a coefficient left over
     * from a form an author moved away from is visible rather than hidden.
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
        row.addConfigurators(new SelectorConfigurator<>("es.effect.magnitude_type",
                () -> get.get().magnitudeType,
                type -> {
                    get.get().magnitudeType = type == null ? MagnitudeType.SCALABLE_FLOAT : type;
                    set.accept(get.get());
                },
                MagnitudeType.SCALABLE_FLOAT, true, List.of(MagnitudeType.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.magnitude_type.tips"));
        row.addConfigurators(new NumberConfigurator("es.effect.magnitude",
                () -> get.get().value,
                value -> {
                    get.get().value = value.floatValue();
                    set.accept(get.get());
                }, 0f, true).setTips("es.effect.magnitude.tips"));

        ConfiguratorGroup capture = tipped("es.effect.capture.tips",
                new ConfiguratorGroup("es.effect.capture", true));
        // ⚠️ allowNone: a capture is optional — most modifiers compute from a number — so the empty
        // search offers "<none>" as a real answer here, which the modifier's own attribute must not.
        capture.addConfigurators(new AttributeConfigurator("es.effect.capture_attribute",
                () -> get.get().captureAttribute,
                id -> {
                    get.get().captureAttribute = id == null ? "" : id;
                    set.accept(get.get());
                }, true, true).setTips("es.effect.capture_attribute.tips"));
        capture.addConfigurators(new SelectorConfigurator<>("es.effect.capture_side",
                () -> get.get().captureSide,
                side -> {
                    get.get().captureSide = side == null ? AttributeCapture.Side.TARGET : side;
                    set.accept(get.get());
                }, AttributeCapture.Side.TARGET, true,
                List.of(AttributeCapture.Side.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.capture_side.tips"));
        capture.addConfigurators(new SelectorConfigurator<>("es.effect.capture_calculation",
                () -> get.get().captureCalculation,
                value -> {
                    get.get().captureCalculation = value == null
                            ? AttributeCapture.Calculation.MAGNITUDE : value;
                    set.accept(get.get());
                }, AttributeCapture.Calculation.MAGNITUDE, true,
                List.of(AttributeCapture.Calculation.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.capture_calculation.tips"));
        capture.addConfigurators(new BooleanConfigurator("es.effect.snapshot",
                () -> get.get().snapshot,
                value -> {
                    get.get().snapshot = value;
                    set.accept(get.get());
                }, true, true).setTips("es.effect.snapshot.tips"));
        capture.addConfigurators(new NumberConfigurator("es.effect.pre_add",
                () -> get.get().preAdd,
                value -> {
                    get.get().preAdd = value.floatValue();
                    set.accept(get.get());
                }, 0f, true).setTips("es.effect.pre_add.tips"));
        capture.addConfigurators(new NumberConfigurator("es.effect.post_add",
                () -> get.get().postAdd,
                value -> {
                    get.get().postAdd = value.floatValue();
                    set.accept(get.get());
                }, 0f, true).setTips("es.effect.post_add.tips"));
        row.addConfigurators(capture);

        // Unreal's Set By Caller is a tag picker (FSetByCallerFloat.DataTag); the name beside it there is read-only
        row.addConfigurators(new GameplayTagConfigurator("es.effect.set_by_caller_tag",
                () -> get.get().dataTag.name(),
                name -> {
                    GameplayTag tag = GameplayTag.tryOf(name);
                    if (tag != null) {
                        get.get().dataTag = tag;
                        set.accept(get.get());
                    }
                }, true).setTips("es.effect.set_by_caller_tag.tips"));
        // the registered calculations, and the one this row already names even when nothing registers it now
        List<String> customs = new ArrayList<>(CustomMagnitudes.all());
        String named = get.get().calculation;
        if (!customs.contains(named)) {
            customs.addFirst(named);
        }
        if (!named.isEmpty() && !customs.contains("")) {
            customs.addFirst("");
        }
        row.addConfigurators(new SelectorConfigurator<>("es.effect.custom_calculation",
                () -> get.get().calculation,
                id -> {
                    get.get().calculation = id == null ? "" : id;
                    set.accept(get.get());
                }, "", true, customs, id -> id.isEmpty() ? "es.asset_ref.none" : id)
                .setTips("es.effect.custom_calculation.tips"));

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
