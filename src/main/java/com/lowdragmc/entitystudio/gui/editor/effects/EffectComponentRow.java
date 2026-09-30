package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>One component of an effect, while an author is editing it</b> — the mutable, uniform form of
 * the twelve {@link EffectComponents} records.
 *
 * <p>⚠️ <b>One row type with every field rather than twelve row types.</b> The components are
 * records of different shapes and an inspector cannot swap a row's controls as a dropdown moves
 * without the row losing whatever was typed into the previous shape. One row that shows all of the
 * fields, with a kind at the top and tips saying which fields that kind reads, keeps an author's
 * work when they change their mind — and makes what a kind ignores visible rather than hidden.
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
            EffectComponents.UIData.KIND,
            EffectComponents.ApplyVanillaMobEffect.KIND);

    public String kind = EffectComponents.GrantTagsToTarget.KIND;
    /**
     * The tag list the tag-shaped kinds read.
     *
     * <p>⚠️⚠️ A <b>container</b>, and drawn as tag rows with a picker. All five of these were packed
     * text in a plain text box — an author had to know the syntax, got no list of what exists, no
     * add, no remove, and no complaint about a typo. The runtime type was a container the whole
     * time; only the editor was speaking strings.
     */
    public final GameplayTagContainer tags = new GameplayTagContainer();
    /** The query the immunity and removal kinds read. ⚠️ Text by nature — a query is an expression. */
    public String query = "";
    /** Application requirement — the tag-requirements kind only. */
    public final GameplayTagContainer requireApplication = new GameplayTagContainer();
    public final GameplayTagContainer ignoreApplication = new GameplayTagContainer();
    /** Ongoing requirement: failing it <b>inhibits</b> rather than removes. */
    public final GameplayTagContainer requireOngoing = new GameplayTagContainer();
    public final GameplayTagContainer ignoreOngoing = new GameplayTagContainer();
    /** Removal query: meeting it removes the effect for good. */
    public String removalQuery = "";
    public float chance = 1f;
    /** Effect or ability references, {@code ;}-separated, for the kinds that carry a list. */
    public String refs = "";
    public String refsOnRemoval = "";
    public String text = "";
    public String description = "";
    public String icon = "";
    public int amplifier;
    /** The abilities the grant kind grants — each its own row, as Unreal's {@code GrantAbilityConfigs} array is. */
    public final List<GrantRow> grants = new ArrayList<>();

    /**
     * One ability a Grant Abilities component grants, while it is being edited — Unreal's
     * {@code FGameplayAbilitySpecConfig}: which ability, at what level, on which input, and what becomes of it when the
     * effect sleeps or comes off.
     */
    public static final class GrantRow {
        public String ability = "";
        /** Kept whole so a level curve an author gave in Java survives; the row edits its number. */
        public EffectMagnitude level = EffectMagnitude.constant(1f);
        public int inputId = -1;
        public EffectComponents.GrantAbilities.RemovalPolicy removalPolicy =
                EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY;

        static GrantRow of(EffectComponents.GrantAbilities.AbilityGrant grant) {
            GrantRow row = new GrantRow();
            row.ability = grant.ability();
            row.level = grant.level();
            row.inputId = grant.inputId();
            row.removalPolicy = grant.removalPolicy();
            return row;
        }

        EffectComponents.GrantAbilities.AbilityGrant toGrant() {
            return new EffectComponents.GrantAbilities.AbilityGrant(ability, level, inputId, removalPolicy);
        }
    }

    public EffectComponentRow() {
    }

    public static EffectComponentRow of(EffectComponent component) {
        EffectComponentRow row = new EffectComponentRow();
        row.kind = component.kind();
        switch (component) {
            case EffectComponents.AssetTags c -> row.tags.set(c.tags());
            case EffectComponents.GrantTagsToTarget c -> row.tags.set(c.tags());
            case EffectComponents.BlockAbilityTags c -> row.tags.set(c.tags());
            case EffectComponents.CancelAbilityTags c -> row.tags.set(c.tags());
            case EffectComponents.TargetTagRequirements c -> {
                if (c.application() != null) {
                    row.requireApplication.set(c.application().require());
                    row.ignoreApplication.set(c.application().ignore());
                }
                if (c.ongoing() != null) {
                    row.requireOngoing.set(c.ongoing().require());
                    row.ignoreOngoing.set(c.ongoing().ignore());
                }
                row.removalQuery = c.removal() == null ? "" : c.removal().toString();
            }
            case EffectComponents.Immunity c -> row.query = c.query() == null ? "" : c.query().toString();
            case EffectComponents.RemoveOtherEffects c ->
                    row.query = c.query() == null ? "" : c.query().toString();
            case EffectComponents.ChanceToApply c -> row.chance = c.chance();
            case EffectComponents.AdditionalEffects c -> {
                row.refs = String.join(";", c.onApplication());
                row.refsOnRemoval = String.join(";", c.onRemoval());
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
            default -> { }
        }
        return row;
    }

    /** An immutable snapshot of one of this row's containers. */
    private static GameplayTagContainer copyOf(GameplayTagContainer container) {
        return GameplayTagContainer.of(container.explicit()).immutable();
    }

    public EffectComponentRow copy() {
        EffectComponent built = toComponent();
        return built == null ? new EffectComponentRow() : of(built);
    }

    /** @return the component this row describes, or null for a kind this build has not got */
    @Nullable
    public EffectComponent toComponent() {
        return switch (kind) {
            // ⚠️ Copied on the way out, always: the component is shared with the runtime and this
            // row goes on being edited, so handing it these very containers would let a built
            // effect change under it.
            case EffectComponents.AssetTags.KIND ->
                    new EffectComponents.AssetTags(copyOf(tags));
            case EffectComponents.GrantTagsToTarget.KIND ->
                    new EffectComponents.GrantTagsToTarget(copyOf(tags));
            case EffectComponents.BlockAbilityTags.KIND ->
                    new EffectComponents.BlockAbilityTags(copyOf(tags));
            case EffectComponents.CancelAbilityTags.KIND ->
                    new EffectComponents.CancelAbilityTags(copyOf(tags));
            case EffectComponents.TargetTagRequirements.KIND -> new EffectComponents.TargetTagRequirements(
                    new GameplayTagRequirements(copyOf(requireApplication), copyOf(ignoreApplication),
                            GameplayTagQuery.EMPTY),
                    new GameplayTagRequirements(copyOf(requireOngoing), copyOf(ignoreOngoing),
                            GameplayTagQuery.EMPTY),
                    GameplayTagQuery.parse(removalQuery));
            case EffectComponents.Immunity.KIND ->
                    new EffectComponents.Immunity(GameplayTagQuery.parse(query));
            case EffectComponents.RemoveOtherEffects.KIND ->
                    new EffectComponents.RemoveOtherEffects(GameplayTagQuery.parse(query));
            case EffectComponents.ChanceToApply.KIND -> new EffectComponents.ChanceToApply(chance);
            case EffectComponents.AdditionalEffects.KIND ->
                    new EffectComponents.AdditionalEffects(split(refs), split(refsOnRemoval));
            case EffectComponents.GrantAbilities.KIND ->
                    new EffectComponents.GrantAbilities(grants.stream().map(GrantRow::toGrant).toList());
            case EffectComponents.UIData.KIND ->
                    new EffectComponents.UIData(text, description, icon);
            case EffectComponents.ApplyVanillaMobEffect.KIND ->
                    new EffectComponents.ApplyVanillaMobEffect(text, amplifier);
            default -> null;
        };
    }

    private static List<String> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return List.of(text.split(";")).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /** The row's controls. */
    public static Configurator configurator(Supplier<EffectComponentRow> get,
                                            Consumer<EffectComponentRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new SelectorConfigurator<>("es.effect.component_kind",
                () -> get.get().kind,
                value -> {
                    get.get().kind = value == null ? EffectComponents.GrantTagsToTarget.KIND : value;
                    set.accept(get.get());
                },
                EffectComponents.GrantTagsToTarget.KIND, true, KINDS, id -> id));
        // ⚠️ Pickers, not text boxes. Every one of these was a box an author had to know the syntax
        // for, with no list of what exists, no add, no remove and no complaint about a typo.
        tagRow(row, "es.effect.component_tags", get, set, r -> r.tags);
        tagRow(row, "es.effect.require_application", get, set, r -> r.requireApplication);
        tagRow(row, "es.effect.ignore_application", get, set, r -> r.ignoreApplication);
        tagRow(row, "es.effect.require_ongoing", get, set, r -> r.requireOngoing);
        tagRow(row, "es.effect.ignore_ongoing", get, set, r -> r.ignoreOngoing);
        // ⚠️ The two queries stay text, because a query IS an expression — but through the query
        // editor, which refuses to commit something that does not parse.
        queryRow(row, "es.effect.component_query", get, set, r -> r.query, (r, v) -> r.query = v);
        queryRow(row, "es.effect.removal_query", get, set, r -> r.removalQuery, (r, v) -> r.removalQuery = v);
        row.addConfigurators(new NumberConfigurator("es.effect.chance",
                () -> get.get().chance,
                value -> {
                    get.get().chance = value.floatValue();
                    set.accept(get.get());
                }, 1f, true));
        text(row, "es.effect.component_refs", get, set, r -> r.refs, (r, v) -> r.refs = v);
        text(row, "es.effect.component_refs_removal", get, set,
                r -> r.refsOnRemoval, (r, v) -> r.refsOnRemoval = v);
        row.addConfigurators(grantList(get, set));
        text(row, "es.effect.component_text", get, set, r -> r.text, (r, v) -> r.text = v);
        text(row, "es.effect.component_description", get, set, r -> r.description, (r, v) -> r.description = v);
        text(row, "es.effect.component_icon", get, set, r -> r.icon, (r, v) -> r.icon = v);
        row.addConfigurators(new NumberConfigurator("es.effect.amplifier",
                () -> get.get().amplifier,
                value -> {
                    get.get().amplifier = value.intValue();
                    set.accept(get.get());
                }, 0, true));
        return row;
    }

    /**
     * The abilities a Grant Abilities component grants, a row each — the ability through the library's picker rather
     * than a text box that has to be spelt right.
     */
    private static Configurator grantList(Supplier<EffectComponentRow> get, Consumer<EffectComponentRow> set) {
        ArrayConfiguratorGroup<GrantRow> list = new ArrayConfiguratorGroup<>("es.effect.ability_grants", true,
                () -> get.get().grants, (grant, update) -> grantRow(grant, update), true);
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
        row.addConfigurators(InspectorFields.assetRef("es.effect.grant_ability", ESAssetKinds.ABILITY,
                () -> get.get().ability,
                ref -> {
                    get.get().ability = ref == null ? "" : ref;
                    set.accept(get.get());
                }));
        row.addConfigurators(new NumberConfigurator("es.effect.grant_level",
                () -> get.get().level.value(),
                value -> {
                    EffectMagnitude was = get.get().level;
                    get.get().level = new EffectMagnitude(was.type(), value.floatValue(), was.curve(), was.capture(),
                            was.preAdd(), was.postAdd(), was.name());
                    set.accept(get.get());
                }, 1f, true).setTips("es.effect.grant_level.tips"));
        row.addConfigurators(new NumberConfigurator("es.effect.grant_input_id",
                () -> get.get().inputId,
                value -> {
                    get.get().inputId = Math.max(-1, value.intValue());
                    set.accept(get.get());
                }, -1, true).setTips("es.effect.grant_input_id.tips"));
        row.addConfigurators(new SelectorConfigurator<>("es.effect.grant_removal_policy",
                () -> get.get().removalPolicy,
                policy -> {
                    get.get().removalPolicy = policy == null
                            ? EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY : policy;
                    set.accept(get.get());
                }, EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY, true,
                List.of(EffectComponents.GrantAbilities.RemovalPolicy.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.grant_removal_policy.tips"));
        return row;
    }

    /** One tag list on the row — the picker, editing the container in place. */
    private static void tagRow(ConfiguratorGroup row, String key, Supplier<EffectComponentRow> get,
                               Consumer<EffectComponentRow> set,
                               java.util.function.Function<EffectComponentRow, GameplayTagContainer> read) {
        row.addConfigurators(com.lowdragmc.entitystudio.gui.editor.configurator
                .GameplayTagContainerConfigurator.of(key,
                        () -> read.apply(get.get()), edited -> set.accept(get.get()), true));
    }

    /** One tag query on the row — text, but refused when it does not parse. */
    private static void queryRow(ConfiguratorGroup row, String key, Supplier<EffectComponentRow> get,
                                 Consumer<EffectComponentRow> set,
                                 java.util.function.Function<EffectComponentRow, String> read,
                                 java.util.function.BiConsumer<EffectComponentRow, String> write) {
        row.addConfigurators(new com.lowdragmc.entitystudio.gui.editor.configurator
                .GameplayTagQueryConfigurator(key,
                        () -> read.apply(get.get()),
                        value -> {
                            write.accept(get.get(), value == null ? "" : value);
                            set.accept(get.get());
                        }, true));
    }

    private static void text(ConfiguratorGroup row, String key, Supplier<EffectComponentRow> get,
                             Consumer<EffectComponentRow> set,
                             java.util.function.Function<EffectComponentRow, String> read,
                             java.util.function.BiConsumer<EffectComponentRow, String> write) {
        row.addConfigurators(new StringConfigurator(key,
                () -> read.apply(get.get()),
                value -> {
                    write.accept(get.get(), value == null ? "" : value);
                    set.accept(get.get());
                }, "", true));
    }
}
