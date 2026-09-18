package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import org.jetbrains.annotations.Nullable;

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
    /** The tag list the tag-shaped kinds read, packed. */
    public String tags = "";
    /** The query the immunity and removal kinds read. */
    public String query = "";
    /** Application requirement — the tag-requirements kind only. */
    public String requireApplication = "";
    public String ignoreApplication = "";
    /** Ongoing requirement: failing it <b>inhibits</b> rather than removes. */
    public String requireOngoing = "";
    public String ignoreOngoing = "";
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

    public EffectComponentRow() {
    }

    public static EffectComponentRow of(EffectComponent component) {
        EffectComponentRow row = new EffectComponentRow();
        row.kind = component.kind();
        switch (component) {
            case EffectComponents.AssetTags c -> row.tags = c.tags().write();
            case EffectComponents.GrantTagsToTarget c -> row.tags = c.tags().write();
            case EffectComponents.BlockAbilityTags c -> row.tags = c.tags().write();
            case EffectComponents.CancelAbilityTags c -> row.tags = c.tags().write();
            case EffectComponents.TargetTagRequirements c -> {
                if (c.application() != null) {
                    row.requireApplication = c.application().require().write();
                    row.ignoreApplication = c.application().ignore().write();
                }
                if (c.ongoing() != null) {
                    row.requireOngoing = c.ongoing().require().write();
                    row.ignoreOngoing = c.ongoing().ignore().write();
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
            case EffectComponents.GrantAbilities c -> row.refs = String.join(";", c.abilities());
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

    public EffectComponentRow copy() {
        EffectComponent built = toComponent();
        return built == null ? new EffectComponentRow() : of(built);
    }

    /** @return the component this row describes, or null for a kind this build has not got */
    @Nullable
    public EffectComponent toComponent() {
        return switch (kind) {
            case EffectComponents.AssetTags.KIND ->
                    new EffectComponents.AssetTags(GameplayTagContainer.parse(tags).immutable());
            case EffectComponents.GrantTagsToTarget.KIND ->
                    new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(tags).immutable());
            case EffectComponents.BlockAbilityTags.KIND ->
                    new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse(tags).immutable());
            case EffectComponents.CancelAbilityTags.KIND ->
                    new EffectComponents.CancelAbilityTags(GameplayTagContainer.parse(tags).immutable());
            case EffectComponents.TargetTagRequirements.KIND -> new EffectComponents.TargetTagRequirements(
                    new GameplayTagRequirements(GameplayTagContainer.parse(requireApplication),
                            GameplayTagContainer.parse(ignoreApplication), GameplayTagQuery.EMPTY),
                    new GameplayTagRequirements(GameplayTagContainer.parse(requireOngoing),
                            GameplayTagContainer.parse(ignoreOngoing), GameplayTagQuery.EMPTY),
                    GameplayTagQuery.parse(removalQuery));
            case EffectComponents.Immunity.KIND ->
                    new EffectComponents.Immunity(GameplayTagQuery.parse(query));
            case EffectComponents.RemoveOtherEffects.KIND ->
                    new EffectComponents.RemoveOtherEffects(GameplayTagQuery.parse(query));
            case EffectComponents.ChanceToApply.KIND -> new EffectComponents.ChanceToApply(chance);
            case EffectComponents.AdditionalEffects.KIND ->
                    new EffectComponents.AdditionalEffects(split(refs), split(refsOnRemoval));
            case EffectComponents.GrantAbilities.KIND ->
                    new EffectComponents.GrantAbilities(split(refs));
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
        text(row, "es.effect.component_tags", get, set, r -> r.tags, (r, v) -> r.tags = v);
        text(row, "es.effect.component_query", get, set, r -> r.query, (r, v) -> r.query = v);
        text(row, "es.effect.require_application", get, set,
                r -> r.requireApplication, (r, v) -> r.requireApplication = v);
        text(row, "es.effect.ignore_application", get, set,
                r -> r.ignoreApplication, (r, v) -> r.ignoreApplication = v);
        text(row, "es.effect.require_ongoing", get, set, r -> r.requireOngoing, (r, v) -> r.requireOngoing = v);
        text(row, "es.effect.ignore_ongoing", get, set, r -> r.ignoreOngoing, (r, v) -> r.ignoreOngoing = v);
        text(row, "es.effect.removal_query", get, set, r -> r.removalQuery, (r, v) -> r.removalQuery = v);
        row.addConfigurators(new NumberConfigurator("es.effect.chance",
                () -> get.get().chance,
                value -> {
                    get.get().chance = value.floatValue();
                    set.accept(get.get());
                }, 1f, true));
        text(row, "es.effect.component_refs", get, set, r -> r.refs, (r, v) -> r.refs = v);
        text(row, "es.effect.component_refs_removal", get, set,
                r -> r.refsOnRemoval, (r, v) -> r.refsOnRemoval = v);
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
