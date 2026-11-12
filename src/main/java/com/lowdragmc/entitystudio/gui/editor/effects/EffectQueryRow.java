package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>One effect query, while an author is editing it</b> — an immunity's or a "removes other effects" component's
 * ({@link EffectQuery}, Unreal's {@code FGameplayEffectQuery}): the four tag queries, the attribute and the definition,
 * which is what Unreal's details panel lets an asset say. A source object and handles to ignore are a running game's.
 */
public class EffectQueryRow {

    public String owningTagQuery = "";
    public String effectTagQuery = "";
    public String sourceSpecTagQuery = "";
    public String sourceAggregateTagQuery = "";
    public String modifyingAttribute = "";
    public String effectDefinition = "";

    public static EffectQueryRow of(EffectQuery query) {
        EffectQueryRow row = new EffectQueryRow();
        row.owningTagQuery = text(query.owningTagQuery());
        row.effectTagQuery = text(query.effectTagQuery());
        row.sourceSpecTagQuery = text(query.sourceSpecTagQuery());
        row.sourceAggregateTagQuery = text(query.sourceAggregateTagQuery());
        row.modifyingAttribute = query.modifyingAttribute() == null
                ? ""
                : query.modifyingAttribute().id();
        row.effectDefinition = query.effectDefinition();
        return row;
    }

    private static String text(GameplayTagQuery query) {
        return query.isEmpty() ? "" : query.toString();
    }

    public EffectQuery toQuery() {
        return new EffectQuery(
                GameplayTagQuery.parse(owningTagQuery),
                GameplayTagQuery.parse(effectTagQuery),
                GameplayTagQuery.parse(sourceSpecTagQuery),
                GameplayTagQuery.parse(sourceAggregateTagQuery),
                modifyingAttribute.isEmpty() ? null : AttributeRef.of(modifyingAttribute),
                null,
                effectDefinition,
                List.of(),
                null);
    }

    /**
     * The list of queries a component holds, a row each — written back on every change, or a row added, removed or
     * filled in is lost at save.
     */
    static ArrayConfiguratorGroup<EffectQueryRow> list(
            String nameKey, String tipKey, Supplier<List<EffectQueryRow>> rows, Runnable changed, String addId) {
        ArrayConfiguratorGroup<EffectQueryRow> list =
                new ArrayConfiguratorGroup<>(nameKey, false, rows, EffectQueryRow::configurator, true);
        list.setTips(tipKey);
        list.setAddDefault(EffectQueryRow::new);
        list.setCanAdd(true);
        list.setCanRemove(true);
        list.setOnUpdate(edited -> {
            List<EffectQueryRow> held = rows.get();
            held.clear();
            held.addAll(edited);
            changed.run();
        });
        list.addButton.setId(addId);
        return list;
    }

    private static Configurator configurator(Supplier<EffectQueryRow> get, Consumer<EffectQueryRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        query(
                row,
                "es.effect.query_owning_tags",
                "es.effect.query_owning_tags.tips",
                get,
                set,
                r -> r.owningTagQuery,
                (r, v) -> r.owningTagQuery = v);
        query(
                row,
                "es.effect.query_effect_tags",
                "es.effect.query_effect_tags.tips",
                get,
                set,
                r -> r.effectTagQuery,
                (r, v) -> r.effectTagQuery = v);
        query(
                row,
                "es.effect.query_source_spec_tags",
                "es.effect.query_source_spec_tags.tips",
                get,
                set,
                r -> r.sourceSpecTagQuery,
                (r, v) -> r.sourceSpecTagQuery = v);
        query(
                row,
                "es.effect.query_source_aggregate_tags",
                "es.effect.query_source_aggregate_tags.tips",
                get,
                set,
                r -> r.sourceAggregateTagQuery,
                (r, v) -> r.sourceAggregateTagQuery = v);
        row.addConfigurators(new AttributeConfigurator(
                        "es.effect.query_modifying_attribute",
                        () -> get.get().modifyingAttribute,
                        id -> {
                            get.get().modifyingAttribute = id == null ? "" : id;
                            set.accept(get.get());
                        },
                        true,
                        true)
                .setTips("es.effect.query_modifying_attribute.tips"));
        row.addConfigurators(AssetPickers.row(
                        "es.effect.query_effect_definition",
                        ESAssetKinds.EFFECT,
                        () -> get.get().effectDefinition,
                        value -> {
                            get.get().effectDefinition = value == null ? "" : value;
                            set.accept(get.get());
                        })
                .setTips("es.effect.query_effect_definition.tips"));
        return row;
    }

    private static void query(
            ConfiguratorGroup row,
            String key,
            String tipKey,
            Supplier<EffectQueryRow> get,
            Consumer<EffectQueryRow> set,
            Function<EffectQueryRow, String> read,
            BiConsumer<EffectQueryRow, String> write) {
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
}
