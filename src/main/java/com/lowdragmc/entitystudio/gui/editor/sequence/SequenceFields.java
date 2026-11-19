package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.notify.FxColorDrive;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxDriveRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.FieldKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.photon.gui.editor.resource.RenderGraphResource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The Details rows for a row's settings or a point's values: one for each {@link Field}, made from what kind of
 * thing the field holds, under the field's own name and saying what the field does when it is pointed at. Every
 * change goes through the {@code edit} it is handed — which is what makes it one step of History, and refuses it on a
 * sequence that cannot be written.
 *
 * <p>What is picked is picked from what there is: an asset in the library's own dialog, as every other reference to
 * one is; a sound, a component, a property from a list of those the game and the object have. Nothing is a name to be
 * typed from memory.
 */
final class SequenceFields {

    private SequenceFields() {}

    /** LDLib2's own row for three numbers, which is what an annotated {@code Vector3f} field gets. */
    private static final Vector3fAccessor VECTOR_ROWS = new Vector3fAccessor();

    /**
     * @param values what the fields read and write
     * @param slot   the object the row is under: what a field that picks one of its components picks from; null for a
     *               row of the sequence's own
     * @param edit   runs a change as one edit; the change bumps the document's version itself when it changed anything
     */
    static void add(
            ConfiguratorGroup group,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        add(group, fields, values, document, slot, edit, (before, after) -> {});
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
            @Nullable Slot slot,
            Consumer<Runnable> edit,
            BiConsumer<CompoundTag, CompoundTag> applied) {
        for (Field field : fields) {
            String key = field.key();
            switch (field.kind()) {
                case FX_DRIVES -> addDrives(group, key, values, document, edit, applied);
                case VECTOR ->
                    // the row a montage's effect notify has for its offsets: three numbers side by side
                    said(
                            group,
                            field,
                            VECTOR_ROWS.create(
                                    field.label(),
                                    () -> new Vector3f(
                                            values.get(key) instanceof Vector3f vector
                                                    ? vector
                                                    : (Vector3f) field.initial()),
                                    value -> set(values, key, new Vector3f(value), document, edit),
                                    true,
                                    null,
                                    null));
                case NUMBER -> {
                    NumberConfigurator row = new NumberConfigurator(
                            field.label(),
                            () -> values.get(key) instanceof Number number ? number : (Number) field.initial(),
                            value -> set(values, key, clamp(value.floatValue(), field), document, edit),
                            (Number) field.initial(),
                            true);
                    if (field.min() > -Float.MAX_VALUE || field.max() < Float.MAX_VALUE) {
                        row.setRange(field.min(), field.max());
                    }
                    row.setWheel(0.1f);
                    said(group, field, row);
                }
                case SWITCH ->
                    said(
                            group,
                            field,
                            new BooleanConfigurator(
                                    field.label(),
                                    () -> Boolean.TRUE.equals(values.get(key)),
                                    value -> set(values, key, value, document, edit),
                                    (Boolean) field.initial(),
                                    true));
                case TEXT ->
                    said(
                            group,
                            field,
                            new StringConfigurator(
                                    field.label(),
                                    () -> values.get(key) instanceof String text ? text : "",
                                    value -> set(values, key, value, document, edit),
                                    (String) field.initial(),
                                    true));
                case COLOR ->
                    said(
                            group,
                            field,
                            new ColorConfigurator(
                                    field.label(),
                                    () -> 0xFF000000
                                            | (values.get(key) instanceof Number number ? number.intValue() : 0),
                                    value -> set(values, key, value & 0xFFFFFF, document, edit),
                                    0xFF000000 | (Integer) field.initial(),
                                    true));
                case FX ->
                    // says what it does itself, from its name
                    FxPickers.addPhotonFxPicker(
                            group,
                            field.label(),
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value == null ? "" : value, document, edit));
                case POST_EFFECT ->
                    said(
                            group,
                            field,
                            new AssetRefConfigurator<>(
                                    field.label(),
                                    () -> values.get(key) instanceof String text ? text : "",
                                    value -> set(values, key, value == null ? "" : value, document, edit),
                                    RenderGraphResource.INSTANCE,
                                    CompoundTag.class,
                                    ref -> RenderGraphResource.INSTANCE.getIcon()));
                case ANIMATION -> addAnimation(group, field, values, document, edit);
                case SOUND -> said(group, field, soundRow(field, values, document, edit));
                case CHOICE -> {
                    SelectorConfigurator<String> row = new SelectorConfigurator<>(
                            field.label(),
                            () -> values.get(key) instanceof String text ? text : (String) field.initial(),
                            value -> set(values, key, value, document, edit),
                            (String) field.initial(),
                            true,
                            field.choices(),
                            choice -> Component.translatable("es.sequence.choice." + choice)
                                    .getString());
                    row.selector.layout(l -> l.widthPercent(100));
                    said(group, field, row);
                }
                case SLOT, CAMERA_SLOT -> {
                    List<String> ids = new ArrayList<>();
                    ids.add("");
                    if (field.kind() == FieldKind.CAMERA_SLOT) {
                        // what a shot is most often of comes first: the sequence's own cameras
                        for (Slot each : document.slots()) {
                            if (each.kind == SequenceBinding.Kind.CAMERA) {
                                ids.add(each.id.toString());
                            }
                        }
                        for (Slot each : document.slots()) {
                            if (each.kind != SequenceBinding.Kind.CAMERA && SequenceRowTypes.canBeLookedThrough(each)) {
                                ids.add(each.id.toString());
                            }
                        }
                    } else {
                        for (Slot each : document.slots()) {
                            ids.add(each.id.toString());
                        }
                    }
                    String chosen = values.get(key) instanceof String text ? text : "";
                    if (!ids.contains(chosen)) {
                        ids.add(chosen); // one no longer offered still shows what was chosen
                    }
                    SelectorConfigurator<String> row = new SelectorConfigurator<>(
                            field.label(),
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value, document, edit),
                            "",
                            true,
                            ids,
                            id -> slotName(document, id));
                    row.selector.layout(l -> l.widthPercent(100));
                    said(group, field, row);
                }
                case COMPONENT -> said(group, field, componentRow(field, fields, values, document, slot, edit));
                case NUMBER_PROPERTY, COLOR_PROPERTY -> said(group, field, propertyRow(field, values, document, edit));
            }
        }
    }

    /** Adds {@code row} to {@code group}, saying what {@code field} does when it is pointed at. */
    private static void said(ConfiguratorGroup group, Field field, Configurator row) {
        if (!field.tips().isEmpty()) {
            row.setTips(Component.translatable(field.tips()));
        }
        group.addConfigurator(row);
    }

    // ---- a clip or a montage ----

    /**
     * What a section plays: a clip or a montage, each picked in its own library's dialog — two rows of one value, the
     * one whose library has it showing it and the other empty. Picking in either is the section's animation.
     */
    private static void addAnimation(
            ConfiguratorGroup group,
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            Consumer<Runnable> edit) {
        String key = field.key();
        boolean[] montage = {false};
        String[] asked = {null};
        // which library a reference is of is asked once for each reference, not once a frame
        Runnable sort = () -> {
            String ref = values.get(key) instanceof String text ? text : "";
            if (!ref.equals(asked[0])) {
                asked[0] = ref;
                Resource<?> montages = AssetPickers.resourceOf(ESAssetKinds.MONTAGE);
                montage[0] = !ref.isEmpty() && montages != null && AssetLookup.findByRef(montages, ref) != null;
            }
        };
        Configurator clip = AssetPickers.row(
                "es.sequence.field.animation",
                ESAssetKinds.CLIP,
                () -> {
                    sort.run();
                    return montage[0] ? "" : asked[0];
                },
                value -> {
                    // cleared in this row while the other has it: nothing of this row's to clear
                    if (!(value.isEmpty() && montage[0])) {
                        set(values, key, value, document, edit);
                    }
                });
        clip.setId("es_sequence_animation_clip");
        said(group, field, clip);
        Configurator other = AssetPickers.row(
                "es.sequence.field.animation.montage",
                ESAssetKinds.MONTAGE,
                () -> {
                    sort.run();
                    return montage[0] ? asked[0] : "";
                },
                value -> {
                    if (!(value.isEmpty() && !montage[0])) {
                        set(values, key, value, document, edit);
                    }
                });
        other.setId("es_sequence_animation_montage");
        said(group, field, other);
    }

    // ---- a sound ----

    /** A search over every sound the game has, by its id. */
    private static Configurator soundRow(
            Field field, Map<String, Object> values, SequenceDocument document, Consumer<Runnable> edit) {
        String key = field.key();
        return new SearchComponentConfigurator<>(
                field.label(),
                () -> values.get(key) instanceof String text ? text : "",
                value -> set(values, key, value == null ? "" : value, document, edit),
                "",
                true,
                (word, found) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (ResourceLocation sound :
                            Minecraft.getInstance().getSoundManager().getAvailableSounds()) {
                        if (Thread.currentThread().isInterrupted()) {
                            return; // the search runs off-thread and is cancelled when the query moves on
                        }
                        if (sound.toString().contains(search)) {
                            found.accept(sound.toString());
                        }
                    }
                },
                value -> value,
                UIElementProvider.text(value -> Component.literal(value == null || value.isEmpty() ? "---" : value)));
    }

    // ---- a component of the row's object, and a property of it ----

    /**
     * One of the kinds of component the row's object has that have something to key. Changed, the property the row
     * names goes with it: to the new component's first that is the row's sort, a number's or a colour's.
     */
    private static Configurator componentRow(
            Field field,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        String key = field.key();
        String now = values.get(key) instanceof String text ? text : "";
        List<String> kinds = new ArrayList<>(SequenceProperties.componentsOf(slot));
        if (!now.isEmpty() && !kinds.contains(now)) {
            kinds.add(0, now); // one the object has not got still shows what was chosen, not a blank
        }
        SelectorConfigurator<String> row = new SelectorConfigurator<>(
                field.label(),
                () -> values.get(key) instanceof String text ? text : "",
                value -> {
                    if (value == null || Objects.equals(values.get(key), value)) {
                        return;
                    }
                    edit.accept(() -> {
                        values.put(key, value);
                        for (Field other : fields) {
                            boolean colour = other.kind() == FieldKind.COLOR_PROPERTY;
                            if (colour || other.kind() == FieldKind.NUMBER_PROPERTY) {
                                String had = values.get(other.key()) instanceof String text ? text : "";
                                List<SequenceProperties.Keyable> offered = offered(value, colour);
                                if (!offered.isEmpty()
                                        && offered.stream().noneMatch(each -> each.property()
                                                .equals(had))) {
                                    values.put(other.key(), offered.get(0).property());
                                }
                            }
                        }
                        document.touch();
                    });
                },
                now,
                true,
                kinds,
                kind -> SequenceProperties.componentName(kind).getString());
        row.selector.layout(l -> l.widthPercent(100));
        row.setId("es_sequence_component");
        return row;
    }

    /** The properties of the kind of component {@code kind} of one sort: the colours, or the numbers and switches. */
    private static List<SequenceProperties.Keyable> offered(String kind, boolean colour) {
        List<SequenceProperties.Keyable> offered = new ArrayList<>();
        for (SequenceProperties.Keyable each : SequenceProperties.of(kind)) {
            if (each.colour() == colour) {
                offered.add(each);
            }
        }
        return offered;
    }

    /**
     * One of the properties of the component the row names: listed again whenever that component is another, which
     * the row before this one changes.
     */
    private static Configurator propertyRow(
            Field field, Map<String, Object> values, SequenceDocument document, Consumer<Runnable> edit) {
        String key = field.key();
        boolean colour = field.kind() == FieldKind.COLOR_PROPERTY;
        String[] listedFor = {null};
        SelectorConfigurator<String> row = new SelectorConfigurator<>(
                field.label(),
                () -> values.get(key) instanceof String text ? text : "",
                value -> set(values, key, value, document, edit),
                values.get(key) instanceof String text ? text : "",
                true,
                List.of(),
                name -> propertyName(values, name));
        row.selector.layout(l -> l.widthPercent(100));
        Runnable list = () -> {
            String kind = values.get(SequenceRowTypes.COMPONENT) instanceof String text ? text : "";
            if (kind.equals(listedFor[0])) {
                return;
            }
            listedFor[0] = kind;
            List<String> names = new ArrayList<>();
            for (SequenceProperties.Keyable each : offered(kind, colour)) {
                names.add(each.property());
            }
            String now = values.get(key) instanceof String text ? text : "";
            if (!now.isEmpty() && !names.contains(now)) {
                names.add(0, now);
            }
            row.selector.setCandidates(names);
            row.selector.setSelected(now, false);
        };
        list.run();
        row.addEventListener(UIEvents.TICK, e -> list.run());
        row.setId("es_sequence_property");
        return row;
    }

    /** What the property {@code name} of the component {@code values} names is called; its script name for one not there. */
    private static String propertyName(Map<String, Object> values, String name) {
        String kind = values.get(SequenceRowTypes.COMPONENT) instanceof String text ? text : "";
        return SequenceProperties.find(kind, name)
                .map(found -> found.name().getString())
                .orElse(name);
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

    /** The name of the object {@code id} names; said as missing for one the sequence no longer has (taken out since). */
    static String slotName(SequenceDocument document, String id) {
        for (Slot slot : document.slots()) {
            if (slot.id.toString().equals(id)) {
                return slot.name;
            }
        }
        return Component.translatable(id.isEmpty() ? "es.sequence.slot.none" : "es.sequence.slot.missing")
                .getString();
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
