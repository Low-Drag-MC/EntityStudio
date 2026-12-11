package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.effects.*;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.script.PickerLists;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import org.jetbrains.annotations.Nullable;

/**
 * One component of an effect while an author is editing it — the mutable, uniform form of the
 * {@link EffectComponents} records.
 *
 * <p>One row type holds every field but shows only the fields its kind reads, as {@link MagnitudeRow} does; what was
 * typed for another kind is kept, so switching kind and back loses nothing.
 */
public class EffectComponentRow {

    /** The kinds an author can add, in the order the inspector offers them. */
    public static final List<String> KINDS = List.of(
            EffectComponents.GrantTagsToTarget.KIND,
            EffectComponents.AssetTags.KIND,
            EffectComponents.TargetTagRequirements.KIND,
            EffectComponents.BlockAbilityTags.KIND,
            EffectComponents.CancelAbilityTags.KIND,
            EffectComponents.Immunity.KIND,
            EffectComponents.RemoveOtherEffects.KIND,
            EffectComponents.ChanceToApply.KIND,
            EffectComponents.AdditionalEffects.KIND,
            EffectComponents.GrantAbilities.KIND,
            EffectComponents.Knockback.KIND,
            EffectComponents.Knockup.KIND,
            EffectComponents.UIData.KIND,
            EffectComponents.ApplyVanillaMobEffect.KIND,
            EffectComponents.DamageType.KIND);

    public String kind = EffectComponents.GrantTagsToTarget.KIND;
    /** The tag list the tag-shaped kinds read, drawn as tag rows with a picker. */
    public final GameplayTagContainer tags = new GameplayTagContainer();
    /**
     * What the block kind lets through and the cancel kind spares all the same — ours, see
     * {@link EffectComponents.BlockAbilityTags#except}.
     */
    public final GameplayTagContainer except = new GameplayTagContainer();
    /** The effect queries the immunity and removal kinds read — Unreal 5.8's arrays of {@code FGameplayEffectQuery}. */
    public final List<EffectQueryRow> queries = new ArrayList<>();
    /**
     * Application requirement — the tag-requirements kind only: Unreal's {@code FGameplayTagRequirements}, the two
     * lists and the query beside them.
     */
    public final GameplayTagContainer requireApplication = new GameplayTagContainer();

    public final GameplayTagContainer ignoreApplication = new GameplayTagContainer();
    public String applicationQuery = "";
    /** Ongoing requirement: failing it inhibits rather than removes. */
    public final GameplayTagContainer requireOngoing = new GameplayTagContainer();

    public final GameplayTagContainer ignoreOngoing = new GameplayTagContainer();
    public String ongoingQuery = "";
    /** Removal query: meeting it removes the effect for good. */
    public String removalQuery = "";
    /** The chance it applies at all — Unreal's {@code ChanceToApplyToTarget}, a scalable float: a number and its curve. */
    public MagnitudeRow chance = MagnitudeRow.of(EffectMagnitude.constant(1f));
    /** How hard the knockback kind shoves, in Minecraft's units — any magnitude, a parameter most often. */
    public MagnitudeRow knockback =
            MagnitudeRow.of(EffectMagnitude.constant(EffectComponents.Knockback.DEFAULT_STRENGTH));
    /** How high the knock-up kind throws, in blocks. */
    public MagnitudeRow knockup = MagnitudeRow.of(EffectMagnitude.constant(EffectComponents.Knockup.DEFAULT_HEIGHT));
    /** Whether what an Additional Effects component brings on application is made from that application. */
    public boolean copyDataFromOriginalSpec;
    /** The effects it brings on application, each picked from the library, with its condition and removal policy. */
    public final List<EffectExecutionRow.ConditionalRow> onApplication = new ArrayList<>();
    /** And as it comes off, however it ends; by running out; taken off early. */
    public final List<String> onCompleteAlways = new ArrayList<>();

    public final List<String> onCompleteNormal = new ArrayList<>();
    public final List<String> onCompletePrematurely = new ArrayList<>();
    public String text = "";
    public String description = "";
    public String icon = "";
    public int amplifier;
    /** The damage type kind's registered damage type id. */
    public String damageType = "";
    /** The abilities the grant kind grants — each its own row, as Unreal's {@code GrantAbilityConfigs} array is. */
    public final List<GrantRow> grants = new ArrayList<>();

    /**
     * One ability a Grant Abilities component grants, while it is being edited — Unreal's
     * {@code FGameplayAbilitySpecConfig}: which ability, at what level, on which input, and what becomes of it when the
     * effect sleeps or comes off.
     */
    public static final class GrantRow {
        public String ability = "";
        /** The level it is granted at — Unreal's {@code LevelScalableFloat}, a number and its level curve. */
        public MagnitudeRow level = MagnitudeRow.of(EffectMagnitude.constant(1f));

        public int inputId = -1;
        /** The input tags it answers to, edited in place. */
        public final GameplayTagContainer inputTags = new GameplayTagContainer();

        public EffectComponents.GrantAbilities.RemovalPolicy removalPolicy =
                EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY;

        static GrantRow of(EffectComponents.GrantAbilities.AbilityGrant grant) {
            GrantRow row = new GrantRow();
            row.ability = grant.ability();
            row.level = MagnitudeRow.of(grant.level());
            row.inputId = grant.inputId();
            row.inputTags.set(grant.inputTags());
            row.removalPolicy = grant.removalPolicy();
            return row;
        }

        EffectComponents.GrantAbilities.AbilityGrant toGrant() {
            return new EffectComponents.GrantAbilities.AbilityGrant(
                    ability, level.toMagnitude(), inputId, inputTags, removalPolicy);
        }
    }

    public EffectComponentRow() {}

    public static EffectComponentRow of(EffectComponent component) {
        EffectComponentRow row = new EffectComponentRow();
        row.kind = component.kind();
        switch (component) {
            case EffectComponents.AssetTags c -> row.tags.set(c.tags());
            case EffectComponents.GrantTagsToTarget c -> row.tags.set(c.tags());
            case EffectComponents.BlockAbilityTags c -> {
                row.tags.set(c.tags());
                row.except.set(c.except());
            }
            case EffectComponents.CancelAbilityTags c -> {
                row.tags.set(c.tags());
                row.except.set(c.except());
            }
            case EffectComponents.TargetTagRequirements c -> {
                if (c.application() != null) {
                    row.requireApplication.set(c.application().require());
                    row.ignoreApplication.set(c.application().ignore());
                    row.applicationQuery = queryText(c.application().query());
                }
                if (c.ongoing() != null) {
                    row.requireOngoing.set(c.ongoing().require());
                    row.ignoreOngoing.set(c.ongoing().ignore());
                    row.ongoingQuery = queryText(c.ongoing().query());
                }
                row.removalQuery = queryText(c.removal());
            }
            case EffectComponents.Immunity c -> c.queries().forEach(query -> row.queries.add(EffectQueryRow.of(query)));
            case EffectComponents.RemoveOtherEffects c ->
                c.queries().forEach(query -> row.queries.add(EffectQueryRow.of(query)));
            case EffectComponents.ChanceToApply c -> row.chance = MagnitudeRow.of(c.chance());
            case EffectComponents.Knockback c -> row.knockback = MagnitudeRow.of(c.strength());
            case EffectComponents.Knockup c -> row.knockup = MagnitudeRow.of(c.height());
            case EffectComponents.AdditionalEffects c -> {
                row.copyDataFromOriginalSpec = c.onApplicationCopyDataFromOriginalSpec();
                for (ConditionalEffect conditional : c.onApplication()) {
                    row.onApplication.add(new EffectExecutionRow.ConditionalRow(conditional));
                }
                row.onCompleteAlways.addAll(c.onCompleteAlways());
                row.onCompleteNormal.addAll(c.onCompleteNormal());
                row.onCompletePrematurely.addAll(c.onCompletePrematurely());
            }
            case EffectComponents.GrantAbilities c -> {
                for (EffectComponents.GrantAbilities.AbilityGrant grant : c.abilities()) {
                    row.grants.add(GrantRow.of(grant));
                }
            }
            case EffectComponents.UIData c -> {
                row.text = c.nameKey();
                row.description = c.descriptionKey();
                row.icon = c.icon();
            }
            case EffectComponents.ApplyVanillaMobEffect c -> {
                row.text = c.effectId();
                row.amplifier = c.amplifier();
            }
            case EffectComponents.DamageType c -> row.damageType = c.damageType();
            default -> {}
        }
        return row;
    }

    /** An immutable snapshot of one of this row's containers. */
    private static GameplayTagContainer copyOf(GameplayTagContainer container) {
        return GameplayTagContainer.of(container.explicit()).immutable();
    }

    /** A query as the row holds it — its text, none for an empty one. */
    private static String queryText(@Nullable GameplayTagQuery query) {
        return query == null || query.isEmpty() ? "" : query.toString();
    }

    /** The queries worth saving — one that asks nothing is a row added and never filled in. */
    private List<EffectQuery> builtQueries() {
        return queries.stream()
                .map(EffectQueryRow::toQuery)
                .filter(query -> !query.isEmpty())
                .toList();
    }

    /** @return the component this row describes, or null for a kind this build has not got */
    @Nullable
    public EffectComponent toComponent() {
        return switch (kind) {
            // copied: the component is shared with the runtime and this row goes on being edited
            case EffectComponents.AssetTags.KIND -> new EffectComponents.AssetTags(copyOf(tags));
            case EffectComponents.GrantTagsToTarget.KIND -> new EffectComponents.GrantTagsToTarget(copyOf(tags));
            case EffectComponents.BlockAbilityTags.KIND ->
                new EffectComponents.BlockAbilityTags(copyOf(tags), copyOf(except));
            case EffectComponents.CancelAbilityTags.KIND ->
                new EffectComponents.CancelAbilityTags(copyOf(tags), copyOf(except));
            case EffectComponents.TargetTagRequirements.KIND ->
                new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(
                                copyOf(requireApplication),
                                copyOf(ignoreApplication),
                                GameplayTagQuery.parse(applicationQuery)),
                        new GameplayTagRequirements(
                                copyOf(requireOngoing), copyOf(ignoreOngoing), GameplayTagQuery.parse(ongoingQuery)),
                        GameplayTagQuery.parse(removalQuery));
            case EffectComponents.Immunity.KIND -> new EffectComponents.Immunity(builtQueries());
            case EffectComponents.RemoveOtherEffects.KIND -> new EffectComponents.RemoveOtherEffects(builtQueries());
            case EffectComponents.ChanceToApply.KIND -> new EffectComponents.ChanceToApply(chance.toMagnitude());
            case EffectComponents.Knockback.KIND -> new EffectComponents.Knockback(knockback.toMagnitude());
            case EffectComponents.Knockup.KIND -> new EffectComponents.Knockup(knockup.toMagnitude());
            case EffectComponents.AdditionalEffects.KIND ->
                new EffectComponents.AdditionalEffects(
                        copyDataFromOriginalSpec,
                        onApplication.stream()
                                .map(EffectExecutionRow.ConditionalRow::toConditional)
                                .filter(conditional -> !conditional.isEmpty())
                                .toList(),
                        EffectRefList.filled(onCompleteAlways),
                        EffectRefList.filled(onCompleteNormal),
                        EffectRefList.filled(onCompletePrematurely));
            case EffectComponents.GrantAbilities.KIND ->
                new EffectComponents.GrantAbilities(
                        grants.stream().map(GrantRow::toGrant).toList());
            case EffectComponents.UIData.KIND -> new EffectComponents.UIData(text, description, icon);
            case EffectComponents.ApplyVanillaMobEffect.KIND ->
                new EffectComponents.ApplyVanillaMobEffect(text, amplifier);
            case EffectComponents.DamageType.KIND -> new EffectComponents.DamageType(damageType);
            default -> null;
        };
    }

    /** The row's controls: its kind, and under it what that kind reads. */
    public static Configurator configurator(Supplier<EffectComponentRow> get, Consumer<EffectComponentRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        var kind = new ConfiguratorSelectorConfigurator<String>(
                "es.effect.component_kind",
                () -> get.get().kind,
                value -> {
                    get.get().kind = value == null ? EffectComponents.GrantTagsToTarget.KIND : value;
                    set.accept(get.get());
                },
                EffectComponents.GrantTagsToTarget.KIND,
                true,
                KINDS,
                EffectComponentRow::kindKey,
                (chosen, rows) -> kindRows(chosen, rows, get, set));
        kind.setTips("es.effect.component_kind.tips");
        kind.selector.setId("es_effect_component_kind");
        row.addConfigurators(kind);
        return row;
    }

    /**
     * What the kind dropdown calls a kind — Unreal's component display names ({@code UCLASS(DisplayName=…)} on each
     * {@code UGameplayEffectComponent}), not the id the file keeps. Each key a literal, so {@code LangCoverageTest}
     * sees them; a kind this build has not got shows its id.
     */
    public static String kindKey(String kind) {
        return switch (kind) {
            case EffectComponents.GrantTagsToTarget.KIND -> "es.effect.component_kind.grant_tags";
            case EffectComponents.AssetTags.KIND -> "es.effect.component_kind.asset_tags";
            case EffectComponents.TargetTagRequirements.KIND -> "es.effect.component_kind.target_tag_requirements";
            case EffectComponents.BlockAbilityTags.KIND -> "es.effect.component_kind.block_abilities";
            case EffectComponents.CancelAbilityTags.KIND -> "es.effect.component_kind.cancel_abilities";
            case EffectComponents.Immunity.KIND -> "es.effect.component_kind.immunity";
            case EffectComponents.RemoveOtherEffects.KIND -> "es.effect.component_kind.remove_others";
            case EffectComponents.ChanceToApply.KIND -> "es.effect.component_kind.chance";
            case EffectComponents.Knockback.KIND -> "es.effect.component_kind.knockback";
            case EffectComponents.Knockup.KIND -> "es.effect.component_kind.knockup";
            case EffectComponents.AdditionalEffects.KIND -> "es.effect.component_kind.additional_effects";
            case EffectComponents.GrantAbilities.KIND -> "es.effect.component_kind.grant_abilities";
            case EffectComponents.UIData.KIND -> "es.effect.component_kind.ui";
            case EffectComponents.ApplyVanillaMobEffect.KIND -> "es.effect.component_kind.vanilla_mob_effect";
            case EffectComponents.DamageType.KIND -> "es.effect.component_kind.damage_type";
            default -> kind;
        };
    }

    /**
     * What one kind reads — pickers wherever a thing exists to be picked. Queries stay text, through the query editor,
     * which refuses what does not parse.
     */
    private static void kindRows(
            String chosen, ConfiguratorGroup rows, Supplier<EffectComponentRow> get, Consumer<EffectComponentRow> set) {
        switch (chosen) {
            case EffectComponents.GrantTagsToTarget.KIND, EffectComponents.AssetTags.KIND ->
                tagRow(rows, "es.effect.component_tags", "es.effect.component_tags.tips", get, set, r -> r.tags);
            case EffectComponents.BlockAbilityTags.KIND -> {
                tagRow(rows, "es.effect.component_tags", "es.effect.component_tags.tips", get, set, r -> r.tags);
                tagRow(rows, "es.effect.block_except", "es.effect.block_except.tips", get, set, r -> r.except);
            }
            case EffectComponents.CancelAbilityTags.KIND -> {
                tagRow(rows, "es.effect.component_tags", "es.effect.component_tags.tips", get, set, r -> r.tags);
                tagRow(rows, "es.effect.cancel_except", "es.effect.cancel_except.tips", get, set, r -> r.except);
            }
            case EffectComponents.TargetTagRequirements.KIND -> {
                tagRow(
                        rows,
                        "es.effect.require_application",
                        "es.effect.require_application.tips",
                        get,
                        set,
                        r -> r.requireApplication);
                tagRow(
                        rows,
                        "es.effect.ignore_application",
                        "es.effect.ignore_application.tips",
                        get,
                        set,
                        r -> r.ignoreApplication);
                queryRow(
                        rows,
                        "es.effect.application_query",
                        "es.effect.application_query.tips",
                        get,
                        set,
                        r -> r.applicationQuery,
                        (r, v) -> r.applicationQuery = v);
                tagRow(
                        rows,
                        "es.effect.require_ongoing",
                        "es.effect.require_ongoing.tips",
                        get,
                        set,
                        r -> r.requireOngoing);
                tagRow(
                        rows,
                        "es.effect.ignore_ongoing",
                        "es.effect.ignore_ongoing.tips",
                        get,
                        set,
                        r -> r.ignoreOngoing);
                queryRow(
                        rows,
                        "es.effect.ongoing_query",
                        "es.effect.ongoing_query.tips",
                        get,
                        set,
                        r -> r.ongoingQuery,
                        (r, v) -> r.ongoingQuery = v);
                queryRow(
                        rows,
                        "es.effect.removal_query",
                        "es.effect.removal_query.tips",
                        get,
                        set,
                        r -> r.removalQuery,
                        (r, v) -> r.removalQuery = v);
            }
            case EffectComponents.Immunity.KIND, EffectComponents.RemoveOtherEffects.KIND ->
                rows.addConfigurator(EffectQueryRow.list(
                        "es.effect.component_queries",
                        "es.effect.component_queries.tips",
                        () -> get.get().queries,
                        () -> set.accept(get.get()),
                        "es_effect_query_add"));
            case EffectComponents.ChanceToApply.KIND ->
                rows.addConfigurator(MagnitudeRow.scalableConfigurator(
                        "es.effect.chance",
                        "es.effect.chance.tips",
                        () -> get.get().chance,
                        () -> set.accept(get.get()),
                        "es_effect_chance",
                        1f));
            case EffectComponents.Knockback.KIND ->
                rows.addConfigurator(MagnitudeRow.configurator(
                        "es.effect.knockback_strength",
                        "es.effect.knockback_strength.tips",
                        () -> get.get().knockback,
                        () -> set.accept(get.get()),
                        "es_effect_knockback"));
            case EffectComponents.Knockup.KIND ->
                rows.addConfigurator(MagnitudeRow.configurator(
                        "es.effect.knockup_height",
                        "es.effect.knockup_height.tips",
                        () -> get.get().knockup,
                        () -> set.accept(get.get()),
                        "es_effect_knockup"));
            case EffectComponents.AdditionalEffects.KIND -> additionalEffects(rows, get, set);
            case EffectComponents.GrantAbilities.KIND -> rows.addConfigurator(grantList(get, set));
            case EffectComponents.UIData.KIND -> {
                text(
                        rows,
                        "es.effect.component_text",
                        "es.effect.component_text.tips",
                        get,
                        set,
                        r -> r.text,
                        (r, v) -> r.text = v);
                text(
                        rows,
                        "es.effect.component_description",
                        "es.effect.component_description.tips",
                        get,
                        set,
                        r -> r.description,
                        (r, v) -> r.description = v);
                text(
                        rows,
                        "es.effect.component_icon",
                        "es.effect.component_icon.tips",
                        get,
                        set,
                        r -> r.icon,
                        (r, v) -> r.icon = v);
            }
            case EffectComponents.ApplyVanillaMobEffect.KIND -> {
                rows.addConfigurator(mobEffectPicker(get, set));
                rows.addConfigurator(new NumberConfigurator(
                                "es.effect.amplifier",
                                () -> get.get().amplifier,
                                value -> {
                                    get.get().amplifier = value.intValue();
                                    set.accept(get.get());
                                },
                                0,
                                true)
                        .setRange(0, 255)
                        .setTips("es.effect.amplifier.tips"));
            }
            case EffectComponents.DamageType.KIND ->
                text(
                        rows,
                        "es.effect.damage_type",
                        "es.effect.damage_type.tips",
                        get,
                        set,
                        r -> r.damageType,
                        (r, v) -> r.damageType = v);
            default -> {} // a kind this build has not got: nothing it could read is known
        }
    }

    /**
     * An Additional Effects component, as Unreal 5.8's details panel lays it out
     * ({@code UAdditionalEffectsGameplayEffectComponent}): on application, whether what it brings is made from
     * the application and the list — a row each, as an execution's conditional effects are, with the removal policy;
     * on completion, the three lists.
     */
    private static void additionalEffects(
            ConfiguratorGroup rows, Supplier<EffectComponentRow> get, Consumer<EffectComponentRow> set) {
        rows.addConfigurator(new BooleanConfigurator(
                        "es.effect.additional_copy_data",
                        () -> get.get().copyDataFromOriginalSpec,
                        value -> {
                            get.get().copyDataFromOriginalSpec = value;
                            set.accept(get.get());
                        },
                        false,
                        true)
                .setTips("es.effect.additional_copy_data.tips"));
        ArrayConfiguratorGroup<EffectExecutionRow.ConditionalRow> onApplication = new ArrayConfiguratorGroup<>(
                "es.effect.additional_on_application",
                false,
                () -> get.get().onApplication,
                (row, update) -> EffectExecutionRow.conditionalRow(row, update, true),
                true);
        onApplication.setAddDefault(EffectExecutionRow.ConditionalRow::new);
        onApplication.setCanAdd(true);
        onApplication.setCanRemove(true);
        // written back on every change, or a row added, removed or reordered is lost at save
        onApplication.setOnUpdate(list -> {
            get.get().onApplication.clear();
            get.get().onApplication.addAll(list);
            set.accept(get.get());
        });
        onApplication.setTips("es.effect.additional_on_application.tips");
        onApplication.addButton.setId("es_effect_additional_add");
        rows.addConfigurator(onApplication);
        rows.addConfigurator(EffectRefList.of(
                "es.effect.additional_on_complete_always",
                "es.effect.additional_on_complete_always.tips",
                () -> get.get().onCompleteAlways,
                () -> set.accept(get.get()),
                "es_effect_additional_always_add"));
        rows.addConfigurator(EffectRefList.of(
                "es.effect.additional_on_complete_normal",
                "es.effect.additional_on_complete_normal.tips",
                () -> get.get().onCompleteNormal,
                () -> set.accept(get.get()),
                "es_effect_additional_normal_add"));
        rows.addConfigurator(EffectRefList.of(
                "es.effect.additional_on_complete_prematurely",
                "es.effect.additional_on_complete_prematurely.tips",
                () -> get.get().onCompletePrematurely,
                () -> set.accept(get.get()),
                "es_effect_additional_prematurely_add"));
    }

    /** The abilities a Grant Abilities component grants, a row each, the ability through the library's picker. */
    private static Configurator grantList(Supplier<EffectComponentRow> get, Consumer<EffectComponentRow> set) {
        ArrayConfiguratorGroup<GrantRow> list = new ArrayConfiguratorGroup<>(
                "es.effect.ability_grants",
                true,
                () -> get.get().grants,
                (grant, update) -> grantRow(grant, update),
                true);
        list.setAddDefault(GrantRow::new);
        list.setCanAdd(true);
        list.setCanRemove(true);
        list.setCanReorder(true);
        list.setOnUpdate(rows -> {
            get.get().grants.clear();
            get.get().grants.addAll(rows);
            set.accept(get.get());
        });
        list.setTips("es.effect.ability_grants.tips");
        list.addButton.setId("es_effect_grant_add");
        return list;
    }

    private static Configurator grantRow(Supplier<GrantRow> get, Consumer<GrantRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(InspectorFields.assetRef(
                        "es.effect.grant_ability", ESAssetKinds.ABILITY, () -> get.get().ability, ref -> {
                            get.get().ability = ref == null ? "" : ref;
                            set.accept(get.get());
                        })
                .setTips("es.effect.grant_ability.tips"));
        // Unreal's LevelScalableFloat (FGameplayAbilitySpecConfig): a number and its level curve
        row.addConfigurators(MagnitudeRow.scalableConfigurator(
                "es.effect.grant_level",
                "es.effect.grant_level.tips",
                () -> get.get().level,
                () -> set.accept(get.get()),
                "es_effect_grant_level"));
        row.addConfigurators(new NumberConfigurator(
                        "es.effect.grant_input_id",
                        () -> get.get().inputId,
                        value -> {
                            get.get().inputId = Math.max(-1, value.intValue());
                            set.accept(get.get());
                        },
                        -1,
                        true)
                .setTips("es.effect.grant_input_id.tips"));
        row.addConfigurators(GameplayTagContainerConfigurator.of(
                        "es.effect.grant_input_tags", () -> get.get().inputTags, edited -> set.accept(get.get()), true)
                .setTips("es.effect.grant_input_tags.tips"));
        row.addConfigurators(new SelectorConfigurator<>(
                        "es.effect.grant_removal_policy",
                        () -> get.get().removalPolicy,
                        policy -> {
                            get.get().removalPolicy = policy == null
                                    ? EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY
                                    : policy;
                            set.accept(get.get());
                        },
                        EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY,
                        true,
                        List.of(EffectComponents.GrantAbilities.RemovalPolicy.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.grant_removal_policy.tips"));
        return row;
    }

    /** One tag list on the row — the picker, editing the container in place. */
    private static void tagRow(
            ConfiguratorGroup row,
            String key,
            String tipKey,
            Supplier<EffectComponentRow> get,
            Consumer<EffectComponentRow> set,
            Function<EffectComponentRow, GameplayTagContainer> read) {
        row.addConfigurators(GameplayTagContainerConfigurator.of(
                        key, () -> read.apply(get.get()), edited -> set.accept(get.get()), true)
                .setTips(tipKey));
    }

    /** One tag query on the row — text, but refused when it does not parse. */
    private static void queryRow(
            ConfiguratorGroup row,
            String key,
            String tipKey,
            Supplier<EffectComponentRow> get,
            Consumer<EffectComponentRow> set,
            Function<EffectComponentRow, String> read,
            BiConsumer<EffectComponentRow, String> write) {
        row.addConfigurators(new GameplayTagQueryConfigurator(
                        key,
                        () -> read.apply(get.get()),
                        value -> {
                            write.accept(get.get(), value == null ? "" : value);
                            set.accept(get.get());
                        },
                        true)
                .setTips(tipKey));
    }

    /**
     * The status effect Apply Vanilla Mob Effect puts on, picked from every one registered (Minecraft's and other
     * mods'), by its name and its id. Stored as the id, as before; one no longer registered is still shown as itself.
     */
    private static Configurator mobEffectPicker(Supplier<EffectComponentRow> get, Consumer<EffectComponentRow> set) {
        // listed here, on the render thread, before the search asks on a thread of its own
        List<String> ids = BuiltInRegistries.MOB_EFFECT.keySet().stream()
                .map(ResourceLocation::toString)
                .sorted()
                .toList();
        Map<String, String> names = new HashMap<>();
        for (String id : ids) {
            MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(ResourceLocation.parse(id));
            names.put(id, effect == null ? id : effect.getDisplayName().getString() + "  (" + id + ")");
        }
        SearchComponentConfigurator<String> picker = new SearchComponentConfigurator<>(
                "es.effect.mob_effect",
                () -> get.get().text,
                value -> {
                    get.get().text = value == null ? "" : value;
                    set.accept(get.get());
                },
                "",
                true,
                (word, results) -> {
                    String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
                    for (String id : ids) {
                        if (needle.isEmpty()
                                || names.get(id).toLowerCase(Locale.ROOT).contains(needle)) {
                            results.accept(id);
                        }
                    }
                },
                id -> id == null || id.isEmpty() ? "" : names.getOrDefault(id, id),
                UIElementProvider.text(id -> Component.literal(id == null ? "" : names.getOrDefault(id, id))));
        PickerLists.tall(picker);
        picker.setTips("es.effect.mob_effect.tips");
        return picker;
    }

    private static void text(
            ConfiguratorGroup row,
            String key,
            String tipKey,
            Supplier<EffectComponentRow> get,
            Consumer<EffectComponentRow> set,
            Function<EffectComponentRow, String> read,
            BiConsumer<EffectComponentRow, String> write) {
        row.addConfigurators(new StringConfigurator(
                        key,
                        () -> read.apply(get.get()),
                        value -> {
                            write.accept(get.get(), value == null ? "" : value);
                            set.accept(get.get());
                        },
                        "",
                        true)
                .setTips(tipKey));
    }
}
