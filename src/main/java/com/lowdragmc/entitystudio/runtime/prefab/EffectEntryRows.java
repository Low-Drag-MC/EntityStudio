package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The rows an {@link EffectEntry} is edited in, wherever one is: the effect's picker, what the effect reads (the
 * editor's readout, with a button for a number it needs and is not given), and the numbers handed to it. One shape for
 * every field naming an effect that is put on for it — an attack window's effects, a combo move's start effects, an
 * ability's costs — so each is filled in the same way.
 */
public final class EffectEntryRows {

    private EffectEntryRows() {}

    /**
     * One entry. Every key is the caller's literal, so the lang check sees it.
     *
     * @param pickerKey  the picker's name
     * @param pickerTips what the effect is for there
     * @param id         the element id stem: {@code id + "_parameters_add"} adds a number
     */
    public static ConfiguratorGroup entry(
            String pickerKey, String pickerTips, Supplier<EffectEntry> get, Consumer<EffectEntry> set, String id) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        row.addConfigurators(InspectorFields.assetRef(
                        pickerKey,
                        ESAssetKinds.EFFECT,
                        () -> get.get().effect(),
                        ref -> set.accept(get.get().withEffect(ref)))
                .setTips(pickerTips));
        // what the effect reads, so the numbers below are the ones it means — the editor's, nothing without one
        Configurator reads = InspectorFields.effectParameters(
                () -> get.get().effect(),
                () -> get.get().tags(),
                tag -> set.accept(get.get().with(tag, 0f)));
        if (reads != null) {
            row.addConfigurators(reads);
        }
        row.addConfigurators(parameters(
                "es.effect_entry.parameters",
                "es.effect_entry.parameters.tips",
                () -> get.get().parameters(),
                list -> set.accept(get.get().withParameters(list)),
                id + "_parameters"));
        return row;
    }

    /**
     * A list of entries, each an {@link #entry} row.
     *
     * @param listKey  the list's name
     * @param listTips what its effects are for
     * @param id       the element id stem: {@code id + "_add"} adds one, {@code id + "_remove"} takes the picked one out
     */
    public static ArrayConfiguratorGroup<EffectEntry> list(
            String listKey,
            String listTips,
            String pickerKey,
            String pickerTips,
            Supplier<List<EffectEntry>> get,
            Consumer<List<EffectEntry>> set,
            String id) {
        ArrayConfiguratorGroup<EffectEntry> rows = new ArrayConfiguratorGroup<>(
                listKey, false, get, (getter, setter) -> entry(pickerKey, pickerTips, getter, setter, id), true);
        rows.setTips(listTips);
        rows.setAddDefault(() -> EffectEntry.EMPTY);
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        // written back on every change, or a row added, removed or reordered is lost at save
        rows.setOnUpdate(list -> set.accept(new ArrayList<>(list)));
        rows.addButton.setId(id + "_add");
        rows.removeButton.setId(id + "_remove");
        return rows;
    }

    /**
     * Tag-and-number rows: an effect's numbers, or anything else handed numbers by tag (a hit's own parameters).
     *
     * @param key  the list's name
     * @param tips what the numbers are for
     */
    public static ArrayConfiguratorGroup<EffectEntry.Parameter> parameters(
            String key,
            String tips,
            Supplier<List<EffectEntry.Parameter>> get,
            Consumer<List<EffectEntry.Parameter>> set,
            String id) {
        ArrayConfiguratorGroup<EffectEntry.Parameter> rows =
                new ArrayConfiguratorGroup<>(key, false, get, EffectEntryRows::parameter, true);
        rows.setTips(tips);
        rows.setAddDefault(() -> new EffectEntry.Parameter(GameplayTag.NONE, 0f));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> set.accept(new ArrayList<>(list)));
        rows.addButton.setId(id + "_add");
        rows.removeButton.setId(id + "_remove");
        return rows;
    }

    /** One number: the tag it is read under, by the tag picker, and the number. */
    private static Configurator parameter(Supplier<EffectEntry.Parameter> get, Consumer<EffectEntry.Parameter> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        row.addConfigurators(InspectorFields.gameplayTag(
                        "es.effect_entry.parameter_tag",
                        () -> get.get().tag().isValid() ? get.get().tag().name() : "",
                        name -> {
                            GameplayTag tag = name == null || name.isEmpty() ? null : GameplayTag.tryOf(name);
                            set.accept(new EffectEntry.Parameter(tag, get.get().value()));
                        })
                .setTips("es.effect_entry.parameter_tag.tips"));
        NumberConfigurator value = new NumberConfigurator(
                "es.effect_entry.parameter_value",
                () -> get.get().value(),
                number -> set.accept(new EffectEntry.Parameter(get.get().tag(), number.floatValue())),
                0f,
                true);
        value.setTips("es.effect_entry.parameter_value.tips");
        row.addConfigurators(value);
        return row;
    }
}
