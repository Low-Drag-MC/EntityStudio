package com.lowdragmc.entitystudio.gui.editor.attributes;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.MagnitudeRow;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * An {@code es_attribute_set} while an author is editing it — a group of numbers a body can
 * be given.
 *
 * <p>Unbounded is written as a blank, which the row turns into an infinity on the way out — a
 * very large number is not the same thing (an override to "infinite health" would clamp).
 */
public class AttributeSetDocument implements IConfigurable {

    /** One editable attribute. Mutable: a configurator row edits the object it was handed. */
    public static class Row {
        public String id = "";
        /** What it starts at, and by level — Unreal's scalable float, drawn as a {@link MagnitudeRow}. */
        public MagnitudeRow base = MagnitudeRow.of(EffectMagnitude.scalable(0f, null));
        /** Blank means no floor. */
        public String min = "";
        /** Blank means no ceiling. */
        public String max = "";
        /** The ceiling that is another attribute; blank for none. */
        public String maxAttribute = "";
        /** Only an execution ever sees it: never saved, never sent, not modifiable by a lasting effect. */
        public boolean meta;

        public boolean replicate = true;
        /** Sent to the owning player's client alone. */
        public boolean ownerOnly;
        /** Set by its level curve only as the body starts, not again as it gains a level. */
        public boolean initialOnly;

        public Row() {}

        public Row(AttributeDef def) {
            this.id = def.id();
            this.base = MagnitudeRow.of(EffectMagnitude.scalable(def.base(), def.baseCurve()));
            this.min = def.min() == Float.NEGATIVE_INFINITY ? "" : String.valueOf(def.min());
            this.max = def.max() == Float.POSITIVE_INFINITY ? "" : String.valueOf(def.max());
            this.maxAttribute = def.maxAttribute();
            this.meta = def.meta();
            this.replicate = def.replicate();
            this.ownerOnly = def.ownerOnly();
            this.initialOnly = def.initialOnly();
        }

        public AttributeDef toDef() {
            EffectMagnitude scaled = base.toMagnitude();
            return new AttributeDef(
                    id,
                    scaled.value(),
                    bound(min, Float.NEGATIVE_INFINITY),
                    bound(max, Float.POSITIVE_INFINITY),
                    meta,
                    replicate,
                    ownerOnly,
                    maxAttribute,
                    scaled.curve(),
                    initialOnly);
        }

        public Row copy() {
            return new Row(toDef());
        }

        static boolean parses(String text) {
            try {
                Float.parseFloat(text.trim());
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }

        /** Unreadable reads as unbounded, not as zero: a typo must not silently pin an attribute to 0. */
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

    public AttributeSetDocument() {}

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
        attributes.setTips("es.attribute_set.attributes.tips");
        attributes.addButton.setId("es_attribute_add");
        attributes.removeButton.setId("es_attribute_remove");
        father.addConfigurators(attributes);
    }

    private Configurator attributeRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new StringConfigurator(
                        "es.attribute_set.id",
                        () -> get.get().id,
                        text -> {
                            get.get().id = text == null ? "" : text;
                            set.accept(get.get());
                        },
                        "",
                        true)
                .setTips("es.attribute_set.id.tips"));
        // a number and, folded under it, its level curve — the scalable float the effect editor draws
        row.addConfigurators(MagnitudeRow.scalableConfigurator(
                "es.attribute_set.base",
                "es.attribute_set.base.tips",
                () -> get.get().base,
                () -> set.accept(get.get()),
                "es_attribute_base"));
        row.addConfigurators(boundRow("es.attribute_set.min", () -> get.get().min, text -> {
            get.get().min = text;
            set.accept(get.get());
        }));
        row.addConfigurators(boundRow("es.attribute_set.max", () -> get.get().max, text -> {
            get.get().max = text;
            set.accept(get.get());
        }));
        row.addConfigurators(new AttributeConfigurator(
                        "es.attribute_set.max_attribute",
                        () -> get.get().maxAttribute,
                        id -> {
                            get.get().maxAttribute = id == null ? "" : id;
                            set.accept(get.get());
                        },
                        true,
                        true)
                .setTips("es.attribute_set.max_attribute.tips"));
        row.addConfigurators(new BooleanConfigurator(
                        "es.attribute_set.initial_only",
                        () -> get.get().initialOnly,
                        value -> {
                            get.get().initialOnly = value;
                            set.accept(get.get());
                        },
                        false,
                        true)
                .setTips("es.attribute_set.initial_only.tips"));
        // a meta attribute is never sent, and Owner Only narrows sending: what the saved form forces
        // (AttributeDef), shown as it happens rather than after the file is opened again
        row.addConfigurators(new BooleanConfigurator(
                        "es.attribute_set.meta",
                        () -> get.get().meta,
                        value -> {
                            get.get().meta = value;
                            if (value) {
                                get.get().replicate = false;
                                get.get().ownerOnly = false;
                            }
                            set.accept(get.get());
                        },
                        false,
                        true)
                .setTips("es.attribute_set.meta.tips"));
        BooleanConfigurator replicate = new BooleanConfigurator(
                "es.attribute_set.replicate",
                () -> get.get().replicate,
                value -> {
                    get.get().replicate = value;
                    if (!value) {
                        get.get().ownerOnly = false;
                    }
                    set.accept(get.get());
                },
                true,
                true);
        BooleanConfigurator ownerOnly = new BooleanConfigurator(
                "es.attribute_set.owner_only",
                () -> get.get().ownerOnly,
                value -> {
                    get.get().ownerOnly = value;
                    set.accept(get.get());
                },
                false,
                true);
        replicate.setTips("es.attribute_set.replicate.tips");
        ownerOnly.setTips("es.attribute_set.owner_only.tips");
        row.addConfigurators(replicate, ownerOnly);
        row.addEventListener(UIEvents.TICK, e -> {
            replicate.setActive(!get.get().meta);
            ownerOnly.setActive(!get.get().meta && get.get().replicate);
        });
        return row;
    }

    /** Min or Max: blank is no bound; anything that is not a number is shown red and not taken. */
    private static StringConfigurator boundRow(String key, Supplier<String> get, Consumer<String> set) {
        StringConfigurator bound =
                new StringConfigurator(key, get, text -> set.accept(text == null ? "" : text), "", true);
        bound.textField.setTextValidator(text -> text == null || text.isBlank() || Row.parses(text));
        bound.setTips(key + ".tips");
        return bound;
    }
}
