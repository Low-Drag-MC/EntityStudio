package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.notify.FxColorDrive;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxDriveRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.FieldKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector2fAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.TagConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.photon.gui.editor.resource.RenderGraphResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The Details rows for a row's settings or a point's values, one per {@link Field} by its kind, with the field's tips.
 * Every change goes through the {@code edit} handed in, which makes it one step of History and refuses it on a
 * sequence that cannot be written.
 *
 * <p>Nothing is a name typed from memory: an asset is picked in its library's dialog, a sound, a component or a
 * property from a list of what the game and the object have.
 */
final class SequenceFields {

    private SequenceFields() {}

    /** LDLib2's row for three numbers, as an annotated {@code Vector3f} field gets. */
    private static final Vector3fAccessor VECTOR_ROWS = new Vector3fAccessor();

    private static final Vector2fAccessor VECTOR2_ROWS = new Vector2fAccessor();

    /**
     * @param slot the object the row is under, whose components a component field lists; null for a row of the
     *             sequence's own
     * @param edit runs a change as one edit; the change itself bumps the document's version when it changed anything
     */
    static void add(
            ConfiguratorGroup group,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        add(
                group,
                fields,
                values,
                document,
                slot,
                edit,
                (before, after) -> {},
                (source, change) -> edit.accept(change));
    }

    /**
     * @param applied records a change already made in place, from snapshots before and after: Photon's colour control
     *                edits the colour it was built on
     * @param merged  runs a change as {@code edit} does, merged into the previous History step from the same source:
     *                Photon's number rows report every mouse move of a drag
     */
    static void add(
            ConfiguratorGroup group,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit,
            BiConsumer<CompoundTag, CompoundTag> applied,
            BiConsumer<Object, Runnable> merged) {
        for (Field field : fields) {
            String key = field.key();
            switch (field.kind()) {
                case FX_DRIVES -> addDrives(group, key, values, document, edit, applied);
                case VECTOR ->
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
                case CHANNEL_COLOR -> said(group, field, channelColorRow(field, values, document, merged));
                case CHANNEL_VECTOR -> said(group, field, channelVectorRow(field, values, document, merged));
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
                    // not said(): the picker gives its own tips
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
                case SLOT, CAMERA_SLOT, FOLLOWED_SLOT -> {
                    List<String> ids = new ArrayList<>();
                    ids.add("");
                    if (field.kind() == FieldKind.FOLLOWED_SLOT) {
                        for (Slot each : document.slots()) {
                            if (each != slot && (slot == null || slot.isLocal() || !each.isLocal())) {
                                ids.add(each.id.toString());
                            }
                        }
                    } else if (field.kind() == FieldKind.CAMERA_SLOT) {
                        // the sequence's own cameras first: what a shot is most often of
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
                case SHAKE_VALUE -> {
                    Configurator row = ShakeValueRow.of(field, values, document, merged);
                    row.setId("es_sequence_shake_" + key);
                    said(group, field, row);
                }
                case TAG -> {
                    TagConfigurator row = new TagConfigurator(
                            field.label(),
                            () -> values.get(key) instanceof CompoundTag tag ? tag : (CompoundTag) field.initial(),
                            tag -> set(
                                    values,
                                    key,
                                    tag instanceof CompoundTag compound ? compound.copy() : new CompoundTag(),
                                    document,
                                    edit),
                            (CompoundTag) field.initial(),
                            true);
                    row.tagField.setCompoundTagOnly();
                    row.setId("es_sequence_tag_" + key);
                    row.tagField.textField.setId("es_sequence_tag_" + key + "_text");
                    said(group, field, row);
                }
                case EVENT -> SequenceEventFields.add(group, field, values, document, slot, edit, merged);
                case WARPS -> SequenceWarpFields.add(group, field, values, document, slot, edit);
                case CONTROL_RIG -> SequenceControlRigs.addSource(group, field, values, document, slot, edit);
                case COMPONENT -> said(group, field, componentRow(field, fields, values, document, slot, edit));
                case NUMBER_PROPERTY, COLOR_PROPERTY -> said(group, field, propertyRow(field, values, document, edit));
                case RENDERER -> said(group, field, rendererRow(field, values, document, slot, edit));
                case MATERIAL_SLOT -> said(group, field, materialSlotRow(field, values, document, slot, edit));
            }
        }
    }

    /** Adds {@code row} with the field's tips. */
    private static void said(ConfiguratorGroup group, Field field, Configurator row) {
        if (!field.tips().isEmpty()) {
            row.setTips(Component.translatable(field.tips()));
        }
        if (row.getId().isEmpty()) {
            row.setId("es_sequence_field_" + field.key());
        }
        group.addConfigurator(row);
    }

    /**
     * A clip or a montage: the kind first, then that kind's picker. Changing the kind clears the picked animation, as
     * it is not one of the new kind's.
     */
    private static void addAnimation(
            ConfiguratorGroup group,
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            Consumer<Runnable> edit) {
        String key = field.key();
        ConfiguratorSelectorConfigurator<AnimationTrack.Kind> kind = new ConfiguratorSelectorConfigurator<>(
                "es.sequence.field.animation_kind",
                () -> SequenceRowTypes.animationKindOf(values),
                chosen -> {
                    if (chosen != SequenceRowTypes.animationKindOf(values)) {
                        edit.accept(() -> {
                            values.put(SequenceRowTypes.ANIMATION_KIND, chosen.name());
                            values.put(key, "");
                            document.touch();
                        });
                    }
                },
                AnimationTrack.Kind.CLIP,
                true,
                List.of(AnimationTrack.Kind.values()),
                each -> Component.translatable("es.sequence.choice." + each.name())
                        .getString(),
                (chosen, rows) -> {
                    boolean montage = chosen == AnimationTrack.Kind.MONTAGE;
                    Configurator picker = AssetPickers.row(
                            montage ? "es.sequence.field.animation.montage" : "es.sequence.field.animation",
                            montage ? ESAssetKinds.MONTAGE : ESAssetKinds.CLIP,
                            () -> values.get(key) instanceof String text ? text : "",
                            value -> set(values, key, value, document, edit));
                    picker.setId(montage ? "es_sequence_animation_montage" : "es_sequence_animation_clip");
                    picker.setTips(Component.translatable(
                            montage ? "es.sequence.tip.animation.montage" : "es.sequence.tip.animation.animation"));
                    rows.addConfigurator(picker);
                });
        kind.selector.layout(l -> l.widthPercent(100));
        kind.setId("es_sequence_animation_kind");
        kind.setTips(Component.translatable("es.sequence.tip.animation.kind"));
        group.addConfigurator(kind);
    }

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

    /**
     * The components of the row's object that have something to key, each where it is on the body. Changing it moves
     * the row's property to the new component's first of the same sort (number or colour) when the new one has not got
     * it.
     */
    private static Configurator componentRow(
            Field field,
            List<Field> fields,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        Supplier<ComponentPath> current = chosenComponent(values, slot);
        ComponentPath now = current.get();
        List<ComponentPath> components = new ArrayList<>(SequenceProperties.componentsOf(slot));
        if (!now.kind().isEmpty() && !components.contains(now)) {
            components.add(0, now); // a choice the body has not got still shows, not a blank
        }
        SelectorConfigurator<ComponentPath> row = new SelectorConfigurator<>(
                field.label(),
                current,
                value -> {
                    if (value == null || current.get().equals(value)) {
                        return;
                    }
                    edit.accept(() -> {
                        SequenceRowTypes.putComponent(values, value);
                        for (Field other : fields) {
                            boolean colour = other.kind() == FieldKind.COLOR_PROPERTY;
                            if (colour || other.kind() == FieldKind.NUMBER_PROPERTY) {
                                String had = values.get(other.key()) instanceof String text ? text : "";
                                List<SequenceProperties.Keyable> offered = offered(value.kind(), colour);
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
                components,
                component -> SequenceProperties.nameOf(slot, component).getString());
        row.selector.layout(l -> l.widthPercent(100));
        row.setId("es_sequence_component");
        return row;
    }

    /** The HDR picker the material editor gives a colour parameter; a drag is one step of History. */
    private static Configurator channelColorRow(
            Field field, Map<String, Object> values, SequenceDocument document, BiConsumer<Object, Runnable> merged) {
        Object source = new Object();
        return new HDRColorConfigurator(
                field.label(),
                () -> {
                    float[] rgba = channels(values, 4);
                    return HDRColor.fromPremultiplied(rgba[0], rgba[1], rgba[2], rgba[3]);
                },
                value -> {
                    Vector4f rgba = value.toVector4f();
                    setChannels(values, new float[] {rgba.x, rgba.y, rgba.z, rgba.w}, document, source, merged);
                },
                HDRColor.fromPremultiplied(1f, 1f, 1f, 1f),
                true,
                true);
    }

    private static Configurator channelVectorRow(
            Field field, Map<String, Object> values, SequenceDocument document, BiConsumer<Object, Runnable> merged) {
        Object source = new Object();
        if ((Integer) field.initial() == 2) {
            return VECTOR2_ROWS.create(
                    field.label(),
                    () -> {
                        float[] xy = channels(values, 2);
                        return new Vector2f(xy[0], xy[1]);
                    },
                    value -> setChannels(values, new float[] {value.x, value.y}, document, source, merged),
                    true,
                    null,
                    null);
        }
        return VECTOR_ROWS.create(
                field.label(),
                () -> {
                    float[] xyz = channels(values, 3);
                    return new Vector3f(xyz[0], xyz[1], xyz[2]);
                },
                value -> setChannels(values, new float[] {value.x, value.y, value.z}, document, source, merged),
                true,
                null,
                null);
    }

    private static float[] channels(Map<String, Object> values, int count) {
        float[] numbers = new float[count];
        for (int i = 0; i < count; i++) {
            numbers[i] = values.get(SequenceRowTypes.parameterChannel(i)) instanceof Number number
                    ? number.floatValue()
                    : 0f;
        }
        return numbers;
    }

    private static void setChannels(
            Map<String, Object> values,
            float[] numbers,
            SequenceDocument document,
            Object source,
            BiConsumer<Object, Runnable> merged) {
        if (Arrays.equals(channels(values, numbers.length), numbers)) {
            return;
        }
        merged.accept(source, () -> {
            for (int i = 0; i < numbers.length; i++) {
                values.put(SequenceRowTypes.parameterChannel(i), numbers[i]);
            }
            document.touch();
        });
    }

    /**
     * The row's component as the body's list names it: "the first lamp" and "the lamp on the head" may be the one lamp.
     * Asked every tick and finding out builds the body, so cached until the row or the body's prefab changes.
     */
    private static Supplier<ComponentPath> chosenComponent(Map<String, Object> values, @Nullable Slot slot) {
        ComponentPath[] asked = {null};
        String[] askedOf = {null};
        ComponentPath[] named = {null};
        return () -> {
            ComponentPath path = SequenceRowTypes.componentOf(values);
            String prefab = slot == null ? "" : slot.prefab;
            if (!path.equals(asked[0]) || !prefab.equals(askedOf[0])) {
                asked[0] = path;
                askedOf[0] = prefab;
                named[0] = SequenceProperties.canonical(slot, path);
            }
            return named[0];
        };
    }

    /**
     * The object's mesh renderers, but for those another row of this one's kind keys on its slot; another renderer lists
     * other channels ({@link SequenceMaterialRows}).
     */
    private static Configurator rendererRow(
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        Supplier<ComponentPath> current = chosenComponent(values, slot);
        SelectorConfigurator<ComponentPath> row = new SelectorConfigurator<>(
                field.label(),
                current,
                value -> {
                    if (value != null && !current.get().equals(value)) {
                        edit.accept(() -> {
                            SequenceRowTypes.putComponent(values, value);
                            document.touch();
                        });
                    }
                },
                current.get(),
                true,
                List.of(),
                component -> SequenceProperties.nameOf(slot, component).getString());
        row.selector.layout(l -> l.widthPercent(100));
        Object[] listedFrom = {null};
        Runnable list = () -> {
            List<Object> from = slot == null ? List.of() : SequenceMaterialRows.offeredFrom(slot, values, null);
            if (from.equals(listedFrom[0])) {
                return;
            }
            listedFrom[0] = from;
            ComponentPath now = current.get();
            Set<SequenceMaterialRows.Keyed> keyed =
                    slot == null ? Set.of() : SequenceMaterialRows.keyedByOthers(slot, values, rowTypeOf(slot, values));
            int at = SequenceRowTypes.materialSlotOf(values);
            List<ComponentPath> renderers = new ArrayList<>();
            for (ComponentPath renderer : SequenceMaterialRows.renderersOf(slot)) {
                if (renderer.equals(now) || !keyed.contains(new SequenceMaterialRows.Keyed(renderer, at))) {
                    renderers.add(renderer);
                }
            }
            if (!now.kind().isEmpty() && !renderers.contains(now)) {
                renderers.add(0, now); // one the body has not got still shows, not a blank
            }
            row.selector.setCandidates(renderers);
            row.selector.setSelected(now, false);
        };
        list.run();
        row.addEventListener(UIEvents.TICK, e -> list.run());
        row.setId("es_sequence_renderer");
        return row;
    }

    /** All of the renderer's materials, or one of its slots, but for those another row keys on that renderer. */
    private static Configurator materialSlotRow(
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        String key = field.key();
        Supplier<ComponentPath> component = chosenComponent(values, slot);
        Supplier<Integer> chosen = () -> SequenceRowTypes.materialSlotOf(values);
        Object[] listedFrom = {null};
        MeshRendererBase[] renderer = {null};
        SelectorConfigurator<Integer> row = new SelectorConfigurator<>(
                field.label(),
                chosen,
                value -> {
                    if (value != null) {
                        set(values, key, value, document, edit);
                    }
                },
                chosen.get(),
                true,
                List.of(),
                at -> SequenceMaterialRows.slotName(renderer[0], at).getString());
        row.selector.layout(l -> l.widthPercent(100));
        Runnable list = () -> {
            List<Object> from = slot == null ? List.of() : SequenceMaterialRows.offeredFrom(slot, values, renderer[0]);
            if (from.equals(listedFrom[0])) {
                return;
            }
            ComponentPath now = component.get();
            renderer[0] = SequenceMaterialRows.rendererOf(slot, now);
            // read again with the renderer just found, so its mesh is what the next tick compares
            listedFrom[0] = slot == null ? List.of() : SequenceMaterialRows.offeredFrom(slot, values, renderer[0]);
            Set<SequenceMaterialRows.Keyed> keyed = slot == null
                    ? Set.of()
                    : SequenceMaterialRows.keyedByOthers(slot, values, SequenceRowTypes.MATERIAL_PARAMETERS);
            int at = chosen.get();
            List<Integer> slots = new ArrayList<>();
            int count = renderer[0] == null ? 0 : SequenceMaterialRows.slotCount(renderer[0]);
            for (int i = MeshRendererBase.ALL_SLOTS; i < count; i++) {
                if (i == at || !keyed.contains(new SequenceMaterialRows.Keyed(now, i))) {
                    slots.add(i);
                }
            }
            if (!slots.contains(at)) {
                slots.add(at);
            }
            row.selector.setCandidates(slots);
            row.selector.setSelected(at, false);
        };
        list.run();
        row.addEventListener(UIEvents.TICK, e -> list.run());
        row.setId("es_sequence_material_slot");
        return row;
    }

    @Nullable
    private static SequenceRowType rowTypeOf(Slot slot, Map<String, Object> settings) {
        for (SequenceDocument.Row row : slot.rows) {
            if (row.settings == settings) {
                return row.type;
            }
        }
        return null;
    }

    /** The colours, or the numbers and switches, of component kind {@code kind}. */
    private static List<SequenceProperties.Keyable> offered(String kind, boolean colour) {
        List<SequenceProperties.Keyable> offered = new ArrayList<>();
        for (SequenceProperties.Keyable each : SequenceProperties.of(kind)) {
            if (each.colour() == colour) {
                offered.add(each);
            }
        }
        return offered;
    }

    /** Listed again whenever the component row above changes the component. */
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

    /** The display name; the script name for a property the component has not got. */
    private static String propertyName(Map<String, Object> values, String name) {
        String kind = values.get(SequenceRowTypes.COMPONENT) instanceof String text ? text : "";
        return SequenceProperties.find(kind, name)
                .map(found -> found.name().getString())
                .orElse(name);
    }

    /**
     * The property animations of the point's effect, the list a Timed Photon FX notify has ({@link FxDriveRows}); an
     * entry's curves are drawn in a timeline row ({@code SequenceDriveRowEditor}).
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
        // Photon's colour control edits its colour in place and reports afterwards, so while there is a colour a
        // snapshot is kept ready, and a change that came by no edit of ours is recorded against it.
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

    /** Shown as missing for an id the sequence no longer has. */
    static String slotName(SequenceDocument document, String id) {
        for (Slot slot : document.slots()) {
            if (slot.id.toString().equals(id)) {
                return slot.name;
            }
        }
        return Component.translatable(id.isEmpty() ? "es.sequence.slot.none" : "es.sequence.slot.missing")
                .getString();
    }

    /** No edit at all for a value it already had. */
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
