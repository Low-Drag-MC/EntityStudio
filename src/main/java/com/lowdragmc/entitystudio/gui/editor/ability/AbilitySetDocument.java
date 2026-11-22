package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.EffectEntryRows;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * An {@code es_ability_set} while an author is editing it — the abilities a body is given, each
 * with the input that starts it, and the effects put on with them.
 */
public class AbilitySetDocument implements IConfigurable {

    /** One grant. Mutable: a configurator row edits the object it was handed. */
    public static class Row {
        public String ability = "";
        /** {@link AbilitySpec#NO_INPUT} for a grant no key starts. */
        public int inputId = AbilitySpec.NO_INPUT;

        public Row() {}

        public Row(AbilitySetDef.Entry entry) {
            this.ability = entry.ability();
            this.inputId = entry.inputId();
        }

        public AbilitySetDef.Entry toEntry() {
            return new AbilitySetDef.Entry(ability, inputId);
        }

        public Row copy() {
            return new Row(toEntry());
        }
    }

    private final List<Row> rows = new ArrayList<>();
    /** The effects the set puts on, each with its numbers — records, so a copy of the list is a copy of them. */
    private final List<EffectEntry> effects = new ArrayList<>();

    public AbilitySetDocument() {}

    public static AbilitySetDocument of(AbilitySetDef def) {
        AbilitySetDocument document = new AbilitySetDocument();
        for (AbilitySetDef.Entry entry : def.abilities()) {
            document.rows.add(new Row(entry));
        }
        document.effects.addAll(def.effects());
        return document;
    }

    public AbilitySetDocument copy() {
        AbilitySetDocument copy = new AbilitySetDocument();
        for (Row row : rows) {
            copy.rows.add(row.copy());
        }
        copy.effects.addAll(effects);
        return copy;
    }

    public List<Row> rows() {
        return rows;
    }

    /** @param id the asset's name, which the file carries and the document does not */
    public AbilitySetDef toDef(String id) {
        List<AbilitySetDef.Entry> entries = new ArrayList<>(rows.size());
        for (Row row : rows) {
            entries.add(row.toEntry());
        }
        return new AbilitySetDef(id, entries, effects);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<Row> abilities =
                new ArrayConfiguratorGroup<>("es.ability_set.abilities", false, () -> rows, this::abilityRow, true);
        abilities.setAddDefault(Row::new);
        abilities.setCanAdd(true);
        abilities.setCanRemove(true);
        abilities.setCanReorder(true);
        abilities.setOnUpdate(list -> {
            rows.clear();
            rows.addAll(list);
        });
        abilities.addButton.setId("es_ability_set_add");
        abilities.removeButton.setId("es_ability_set_remove");
        father.addConfigurators(abilities);
        // the effects in the rows every field naming an effect has: the picker, what it reads, the numbers handed it
        father.addConfigurators(EffectEntryRows.list(
                "es.ability_set.effects",
                "es.ability_set.effects.tips",
                "es.ability_set.effect",
                "es.ability_set.effect.tips",
                () -> effects,
                list -> {
                    effects.clear();
                    effects.addAll(list);
                },
                "es_ability_set_effect"));
    }

    private Configurator abilityRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(
                AssetPickers.row("es.ability_set.ability", ESAssetKinds.ABILITY, () -> get.get().ability, ref -> {
                    get.get().ability = ref == null ? "" : ref;
                    set.accept(get.get());
                }));
        NumberConfigurator input = new NumberConfigurator(
                "es.ability_set.input_id",
                () -> get.get().inputId,
                value -> {
                    get.get().inputId = Math.max(AbilitySpec.NO_INPUT, value.intValue());
                    set.accept(get.get());
                },
                AbilitySpec.NO_INPUT,
                true);
        input.setRange(AbilitySpec.NO_INPUT, 255).setWheel(1);
        row.addConfigurators(input);
        return row;
    }
}
