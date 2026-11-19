package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.notify.FxColorDrive;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxDriveRows;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

/**
 * The Details rows for a row's settings or a point's values: one for each {@link Field}, made from what kind of
 * thing the field holds. Every change goes through the {@code edit} it is handed — which is what makes it one step of
 * History, and refuses it on a sequence that cannot be written.
 */
final class SequenceFields {

    private SequenceFields() {}

    /** LDLib2's own row for three numbers, which is what an annotated {@code Vector3f} field gets. */
    private static final Vector3fAccessor VECTOR_ROWS = new Vector3fAccessor();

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
        add(group, fields, values, document, edit, (before, after) -> {});
    }

    /**
     * @param applied remembers a change that was made in place before anything could be asked, from the sequence as it
     *                was before and as it is after: Photon's colour control edits the colour it was built on
     */
    static void add(
            ConfiguratorGroup group,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            Consumer<Runnable> edit,
            BiConsumer<CompoundTag, CompoundTag> applied) {
        for (Field field : fields) {
            String key = field.key();
            switch (field.kind()) {
                case FX_DRIVES -> addDrives(group, key, values, document, edit, applied);
                case VECTOR ->
                    // the row a montage's effect notify has for its offsets: three numbers side by side
                    group.addConfigurator(VECTOR_ROWS.create(
                            field.labelKey(),
                            () -> new Vector3f(
                                    values.get(key) instanceof Vector3f vector ? vector : (Vector3f) field.initial()),
                            value -> set(values, key, new Vector3f(value), document, edit),
                            true,
                            null,
                            null));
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

    /**
     * What an effect does to its own properties over the point's length: the list a Timed Photon FX notify has
     * ({@link FxDriveRows}), for the effect the point's {@code fx} names. The curves of an entry are drawn on the
     * timeline, in a row under the effects row ({@code SequenceDriveRowEditor}).
     */
    private static void addDrives(
            ConfiguratorGroup group,
            String key,
            Map<String, Object> values,
            SequenceDocument document,
            Consumer<Runnable> edit,
            BiConsumer<CompoundTag, CompoundTag> applied) {
        ArrayConfiguratorGroup<FxDrive> rows = FxDriveRows.build(
                () -> values.get("fx") instanceof String text ? text : "",
                () -> SequenceRowTypes.drivesOf(values),
                list -> {
                    if (!list.equals(SequenceRowTypes.drivesOf(values))) {
                        edit.accept(() -> {
                            values.put(key, List.copyOf(list));
                            document.touch();
                        });
                    }
                });
        // A colour is the one thing here changed without being asked: Photon's control edits the colour it was built
        // on, and says so afterwards. So the sequence as it was is kept ready while there is a colour to change, and
        // a change that came by no edit of ours is remembered against it.
        CompoundTag[] before = {null};
        int[] seen = {-1};
        rows.addEventListener(UIEvents.TICK, event -> {
            if (document.version() != seen[0] && hasColour(values)) {
                seen[0] = document.version();
                before[0] = document.snapshot();
            }
        });
        rows.addEventListener(Configurator.CHANGE_EVENT, event -> {
            if (before[0] == null || document.version() != seen[0]) {
                return; // an edit of ours, already a step of its own
            }
            CompoundTag after = document.snapshot();
            if (after.equals(before[0])) {
                return;
            }
            CompoundTag was = before[0];
            document.touch();
            seen[0] = document.version();
            before[0] = after;
            applied.accept(was, after);
        });
        group.addConfigurator(rows);
    }

    private static boolean hasColour(Map<String, Object> values) {
        for (FxDrive drive : SequenceRowTypes.drivesOf(values)) {
            if (drive instanceof FxColorDrive) {
                return true;
            }
        }
        return false;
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
