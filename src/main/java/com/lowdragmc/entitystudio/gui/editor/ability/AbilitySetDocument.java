package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantRow;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.EffectEntryRows;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.ArrayList;
import java.util.List;

/**
 * An {@code es_ability_set} while an author is editing it — the abilities a body is given, each with the input that
 * starts it by id or by tag (the row an Ability System's own list has, {@link AbilityGrantRow}), the effects put on
 * with them and the attribute sets given with them.
 */
public class AbilitySetDocument implements IConfigurable {

    private final List<AbilityGrantRow> rows = new ArrayList<>();
    /** The effects the set puts on, each with its numbers — records, so a copy of the list is a copy of them. */
    private final List<EffectEntry> effects = new ArrayList<>();
    /** Blank rows are ones still being filled in; {@link #toDef} drops them. */
    private final List<String> attributeSets = new ArrayList<>();

    public AbilitySetDocument() {}

    public static AbilitySetDocument of(AbilitySetDef def) {
        AbilitySetDocument document = new AbilitySetDocument();
        for (AbilitySetDef.Entry entry : def.abilities()) {
            document.rows.add(AbilityGrantRow.of(entry));
        }
        document.effects.addAll(def.effects());
        document.attributeSets.addAll(def.attributeSets());
        return document;
    }

    public AbilitySetDocument copy() {
        AbilitySetDocument copy = new AbilitySetDocument();
        for (AbilityGrantRow row : rows) {
            copy.rows.add(row.copy());
        }
        copy.effects.addAll(effects);
        copy.attributeSets.addAll(attributeSets);
        return copy;
    }

    public List<AbilityGrantRow> rows() {
        return rows;
    }

    public List<String> attributeSets() {
        return attributeSets;
    }

    /** @param id the asset's name, which the file carries and the document does not */
    public AbilitySetDef toDef(String id) {
        List<AbilitySetDef.Entry> entries = new ArrayList<>(rows.size());
        for (AbilityGrantRow row : rows) {
            entries.add(row.toEntry());
        }
        return new AbilitySetDef(id, entries, effects, attributeSets);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<AbilityGrantRow> abilities = new ArrayConfiguratorGroup<>(
                "es.ability_set.abilities", false, () -> rows, (get, set) -> AbilityGrantRow.configurator(get), true);
        abilities.setTips("es.ability_set.abilities.tips");
        abilities.setAddDefault(AbilityGrantRow::new);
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
        ArrayConfiguratorGroup<String> attributes = new ArrayConfiguratorGroup<>(
                "es.ability_set.attribute_sets",
                false,
                () -> attributeSets,
                (get, set) -> InspectorFields.assetRef("", ESAssetKinds.ATTRIBUTE_SET, get, set),
                true);
        attributes.setTips("es.ability_set.attribute_sets.tips");
        attributes.setAddDefault(() -> "");
        attributes.setCanAdd(true);
        attributes.setCanRemove(true);
        attributes.setCanReorder(false);
        attributes.setOnUpdate(list -> {
            attributeSets.clear();
            attributeSets.addAll(list);
        });
        attributes.addButton.setId("es_ability_set_attribute_add");
        father.addConfigurators(attributes);
    }
}
