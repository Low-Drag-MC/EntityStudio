package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/**
 * The Details rows for a row's settings or a point's values: one for each {@link Field}, made from what kind of
 * thing the field holds. Every change goes through the {@code edit} it is handed — which is what makes it one step of
 * History, and refuses it on a sequence that cannot be written.
 */
final class SequenceFields {

    private SequenceFields() {}

    /**
     * @param values what the fields read and write
     * @param edit   runs a change as one edit; the change bumps the document's version itself when it changed anything
     */
    static void add(
            ConfiguratorGroup group,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            Consumer<Runnable> edit) {
        for (Field field : fields) {
            String key = field.key();
            switch (field.kind()) {
                case NUMBER -> {
                    NumberConfigurator row = new NumberConfigurator(
                            field.labelKey(),
                            () -> values.get(key) instanceof Number number ? number : (Number) field.initial(),
                            value -> set(values, key, clamp(value.floatValue(), field), document, edit),
                            (Number) field.initial(),
                            true);
                    if (field.min() > -Float.MAX_VALUE || field.max() < Float.MAX_VALUE) {
                        row.setRange(field.min(), field.max());
                    }
                    row.setWheel(0.1f);
                    group.addConfigurator(row);
                }
                case SWITCH ->
                    group.addConfigurator(new BooleanConfigurator(
                            field.labelKey(),
                            () -> Boolean.TRUE.equals(values.get(key)),
                            value -> set(values, key, value, document, edit),
                            (Boolean) field.initial(),
                            true));
                case TEXT ->
                    group.addConfigurator(new StringConfigurator(
                            field.labelKey(),
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value, document, edit),
                            (String) field.initial(),
                            true));
                case COLOR ->
                    group.addConfigurator(new ColorConfigurator(
                            field.labelKey(),
                            () -> 0xFF000000 | (values.get(key) instanceof Number number ? number.intValue() : 0),
                            value -> set(values, key, value & 0xFFFFFF, document, edit),
                            0xFF000000 | (Integer) field.initial(),
                            true));
                case FX ->
                    FxPickers.addPhotonFxPicker(
                            group,
                            field.labelKey(),
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value == null ? "" : value, document, edit));
                case POST_EFFECT ->
                    FxPickers.addPostEffectPicker(
                            group,
                            field.labelKey(),
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value == null ? "" : value, document, edit));
                case CHOICE -> {
                    SelectorConfigurator<String> row = new SelectorConfigurator<>(
                            field.labelKey(),
                            () -> values.get(key) instanceof String text ? text : (String) field.initial(),
                            value -> set(values, key, value, document, edit),
                            (String) field.initial(),
                            true,
                            field.choices(),
                            choice -> Component.translatable("es.sequence.choice." + choice)
                                    .getString());
                    row.selector.layout(l -> l.widthPercent(100));
                    group.addConfigurator(row);
                }
                case SLOT -> {
                    List<String> ids = new ArrayList<>();
                    ids.add("");
                    for (Slot slot : document.slots()) {
                        ids.add(slot.id.toString());
                    }
                    SelectorConfigurator<String> row = new SelectorConfigurator<>(
                            field.labelKey(),
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value, document, edit),
                            "",
                            true,
                            ids,
                            id -> slotName(document, id));
                    row.selector.layout(l -> l.widthPercent(100));
                    group.addConfigurator(row);
                }
            }
        }
    }

    private static float clamp(float value, Field field) {
        return Math.max(field.min(), Math.min(field.max(), value));
    }

    private static String slotName(SequenceDocument document, String id) {
        for (Slot slot : document.slots()) {
            if (slot.id.toString().equals(id)) {
                return slot.name;
            }
        }
        return Component.translatable("es.sequence.slot.none").getString();
    }

    /** One field changed, as one edit; nothing at all for a value it already had. */
    private static void set(
            Map<String, Object> values, String key, Object value, SequenceDocument document, Consumer<Runnable> edit) {
        if (Objects.equals(values.get(key), value)) {
            return;
        }
        edit.accept(() -> {
            values.put(key, value);
            document.touch();
        });
    }
}
