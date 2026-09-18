package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>An {@code es_effect} while an author is editing it</b> — the mutable half of
 * {@link EffectDef}, which is immutable because the runtime shares one copy of it between every
 * body it is applied to.
 *
 * <p>Same split as every other asset here: a document is what a tab holds and a row edits, and the
 * asset's own name is the file's, not a field — so renaming the file renames the effect and nothing
 * inside has to agree.
 *
 * <p>⚠️ A row with no attribute is <b>kept</b> here and dropped on the way out
 * ({@link EffectDef}'s constructor). An editor that deleted the row an author had just added, the
 * moment they added it and before they had chosen an attribute, would be unusable.
 */
public class EffectDocument implements com.lowdragmc.lowdraglib2.configurator.IConfigurable {

    /** One editable line. Mutable on purpose: a configurator row edits the object it was handed. */
    public static class Row {
        public AttributeRef attribute = AttributeRef.EMPTY;
        public ModOp op = ModOp.ADD_BASE;
        public float magnitude;

        public Row() {
        }

        public Row(EffectModifier modifier) {
            this.attribute = modifier.attribute();
            this.op = modifier.op();
            this.magnitude = modifier.magnitude();
        }

        public EffectModifier toModifier() {
            return new EffectModifier(attribute, op, magnitude);
        }

        public Row copy() {
            return new Row(toModifier());
        }
    }

    private EffectDuration duration = EffectDuration.INSTANT;
    private final List<Row> rows = new ArrayList<>();

    public EffectDocument() {
    }

    public static EffectDocument of(EffectDef def) {
        EffectDocument document = new EffectDocument();
        document.duration = def.duration();
        for (EffectModifier modifier : def.modifiers()) {
            document.rows.add(new Row(modifier));
        }
        return document;
    }

    public EffectDocument copy() {
        EffectDocument copy = new EffectDocument();
        copy.duration = duration;
        for (Row row : rows) {
            copy.rows.add(row.copy());
        }
        return copy;
    }

    public EffectDuration duration() {
        return duration;
    }

    public void setDuration(EffectDuration duration) {
        this.duration = duration == null ? EffectDuration.INSTANT : duration;
    }

    /** The live rows — an editor adds to and removes from this list. */
    public List<Row> rows() {
        return rows;
    }

    /**
     * The Inspector: what this effect does to a body, and for how long.
     *
     * <p>⚠️ The attribute is a <b>picker over the registered attributes</b>, not a text box. In
     * Unreal an attribute is a reflected C++ field and the editor <i>has</i> to ship a picker,
     * because there is nothing an author could type; ours is a name, so a text box would have worked
     * and would have been a silent-typo machine. The list is the thing that makes a name safe.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurators(new SelectorConfigurator<>("es.effect.duration",
                this::duration, this::setDuration, EffectDuration.INSTANT, true,
                List.of(EffectDuration.values()), EffectDuration::name));

        ArrayConfiguratorGroup<Row> lines = new ArrayConfiguratorGroup<>("es.effect.modifiers", false,
                () -> rows, this::modifierRow, true);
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
    }

    private Configurator modifierRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        List<String> attributes = AttributeSets.allAttributeIds();
        row.addConfigurators(new SelectorConfigurator<>("es.effect.attribute",
                () -> get.get().attribute.id(),
                id -> {
                    get.get().attribute = AttributeRef.of(id);
                    set.accept(get.get());
                },
                attributes.isEmpty() ? "" : attributes.getFirst(), true, attributes, id -> id));
        row.addConfigurators(new SelectorConfigurator<>("es.effect.op",
                () -> get.get().op,
                op -> {
                    get.get().op = op == null ? ModOp.ADD_BASE : op;
                    set.accept(get.get());
                },
                ModOp.ADD_BASE, true, List.of(ModOp.values()), ModOp::name));
        row.addConfigurators(new NumberConfigurator("es.effect.magnitude",
                () -> get.get().magnitude,
                value -> {
                    get.get().magnitude = value.floatValue();
                    set.accept(get.get());
                }, 0f, true));
        return row;
    }

    /** @param id the asset's name, which the file carries and the document does not */
    public EffectDef toDef(String id) {
        List<EffectModifier> modifiers = new ArrayList<>(rows.size());
        for (Row row : rows) {
            modifiers.add(row.toModifier());
        }
        return new EffectDef(id, duration, modifiers);
    }
}
