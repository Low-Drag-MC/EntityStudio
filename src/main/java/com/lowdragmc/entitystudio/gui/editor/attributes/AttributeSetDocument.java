package com.lowdragmc.entitystudio.gui.editor.attributes;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>An {@code es_attribute_set} while an author is editing it</b> — a group of numbers a body can
 * be given.
 *
 * <p>⚠️⚠️ <b>Unbounded is written as a blank, not as an infinity.</b> An author who wants "no
 * ceiling" leaves the box empty; the row turns that into {@link Float#POSITIVE_INFINITY} on the way
 * out. Typing an infinity is not a thing a person can do in a number box, and a very large number
 * is not the same thing — a max of 1e9 makes an override to "infinite health" clamp.
 */
public class AttributeSetDocument implements IConfigurable {

    /** One editable attribute. Mutable: a configurator row edits the object it was handed. */
    public static class Row {
        public String id = "";
        public float base;
        /** Blank means no floor. */
        public String min = "";
        /** Blank means no ceiling. */
        public String max = "";
        /** ⚠️ Only an execution ever sees it: never saved, never sent, not modifiable by a lasting effect. */
        public boolean meta;
        public boolean replicate = true;

        public Row() {
        }

        public Row(AttributeDef def) {
            this.id = def.id();
            this.base = def.base();
            this.min = def.min() == Float.NEGATIVE_INFINITY ? "" : String.valueOf(def.min());
            this.max = def.max() == Float.POSITIVE_INFINITY ? "" : String.valueOf(def.max());
            this.meta = def.meta();
            this.replicate = def.replicate();
        }

        public AttributeDef toDef() {
            return new AttributeDef(id, base, bound(min, Float.NEGATIVE_INFINITY),
                    bound(max, Float.POSITIVE_INFINITY), meta, replicate);
        }

        public Row copy() {
            return new Row(toDef());
        }

        /** ⚠️ Unreadable reads as unbounded, not as zero: a typo must not silently pin an attribute to 0. */
        private static float bound(String text, float whenBlank) {
            if (text == null || text.isBlank()) {
                return whenBlank;
            }
            try {
                return Float.parseFloat(text.trim());
            } catch (NumberFormatException e) {
                return whenBlank;
            }
        }
    }

    private final List<Row> rows = new ArrayList<>();

    public AttributeSetDocument() {
    }

    public static AttributeSetDocument of(AttributeSetDef def) {
        AttributeSetDocument document = new AttributeSetDocument();
        for (AttributeDef attribute : def.defs()) {
            document.rows.add(new Row(attribute));
        }
        return document;
    }

    public AttributeSetDocument copy() {
        AttributeSetDocument copy = new AttributeSetDocument();
        for (Row row : rows) {
            copy.rows.add(row.copy());
        }
        return copy;
    }

    public List<Row> rows() {
        return rows;
    }

    /** @param id the asset's name, which the file carries and the document does not */
    public AttributeSetDef toDef(String id) {
        List<AttributeDef> defs = new ArrayList<>(rows.size());
        for (Row row : rows) {
            defs.add(row.toDef());
        }
        return new AttributeSetDef(id, defs);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<Row> attributes = new ArrayConfiguratorGroup<>(
                "es.attribute_set.attributes", false, () -> rows, this::attributeRow, true);
        attributes.setAddDefault(Row::new);
        attributes.setCanAdd(true);
        attributes.setCanRemove(true);
        attributes.setCanReorder(true);
        attributes.setOnUpdate(list -> {
            rows.clear();
            rows.addAll(list);
        });
        attributes.addButton.setId("es_attribute_add");
        attributes.removeButton.setId("es_attribute_remove");
        father.addConfigurators(attributes);
    }

    private Configurator attributeRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new StringConfigurator("es.attribute_set.id",
                () -> get.get().id, text -> {
                    get.get().id = text == null ? "" : text;
                    set.accept(get.get());
                }, "", true));
        row.addConfigurators(new NumberConfigurator("es.attribute_set.base",
                () -> get.get().base, value -> {
                    get.get().base = value.floatValue();
                    set.accept(get.get());
                }, 0f, true));
        row.addConfigurators(new StringConfigurator("es.attribute_set.min",
                () -> get.get().min, text -> {
                    get.get().min = text == null ? "" : text;
                    set.accept(get.get());
                }, "", true));
        row.addConfigurators(new StringConfigurator("es.attribute_set.max",
                () -> get.get().max, text -> {
                    get.get().max = text == null ? "" : text;
                    set.accept(get.get());
                }, "", true));
        row.addConfigurators(new BooleanConfigurator("es.attribute_set.meta",
                () -> get.get().meta, value -> {
                    get.get().meta = value;
                    set.accept(get.get());
                }, false, true));
        row.addConfigurators(new BooleanConfigurator("es.attribute_set.replicate",
                () -> get.get().replicate, value -> {
                    get.get().replicate = value;
                    set.accept(get.get());
                }, true, true));
        return row;
    }
}
