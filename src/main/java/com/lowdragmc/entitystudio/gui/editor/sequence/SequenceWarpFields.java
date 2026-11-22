package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * An animation section's warp targets ({@link AnimationTrack.Warp}): a list, each entry the name of one of the
 * animation's Motion Warping windows and the object of the sequence it bends toward — picked from the objects, or an
 * object's title dragged onto the row, as an event's object parameters are.
 */
final class SequenceWarpFields {

    private SequenceWarpFields() {}

    private static final Vector3fAccessor OFFSET_ROWS = new Vector3fAccessor();

    private static final List<String> DIRECTIONS =
            Arrays.stream(OffsetDirection.values()).map(Enum::name).toList();

    /** @param slot the object the section is under, which is not offered as its own target */
    static void add(
            ConfiguratorGroup group,
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        String key = field.key();
        ArrayConfiguratorGroup<AnimationTrack.Warp> rows = new ArrayConfiguratorGroup<>(
                field.label(),
                false,
                () -> SequenceRowTypes.warpsOf(values),
                (get, change) -> warpRow(get, change, values, document, slot),
                true);
        rows.setAddDefault(() -> fresh(values, document, slot));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(false);
        rows.setOnUpdate(list -> {
            if (!list.equals(SequenceRowTypes.warpsOf(values))) {
                edit.accept(() -> {
                    values.put(key, List.copyOf(list));
                    document.touch();
                });
            }
        });
        rows.setId("es_sequence_warps");
        rows.addButton.setId("es_sequence_warp_add");
        rows.setTips(Component.translatable(field.tips()));
        group.addConfigurator(rows);
    }

    /** The names the section's animation's warp windows ask for, in its order; none for a clip or none found. */
    static List<String> windowsOf(Map<String, Object> values) {
        if (SequenceRowTypes.animationKindOf(values) != AnimationTrack.Kind.MONTAGE) {
            return List.of();
        }
        String ref = values.get("animation") instanceof String text ? text : "";
        Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, ref);
        if (montage == null) {
            return List.of();
        }
        Set<String> names = new LinkedHashSet<>();
        for (int i = 0; i < montage.notifyCount(); i++) {
            if (montage.notify(i).instance() instanceof MotionWarpNotify window
                    && !window.warpTargetName().isEmpty()) {
                names.add(window.warpTargetName());
            }
        }
        return List.copyOf(names);
    }

    /** A target for the next window not given one yet, at the first object that can be warped to. */
    private static AnimationTrack.Warp fresh(
            Map<String, Object> values, SequenceDocument document, @Nullable Slot slot) {
        List<String> windows = windowsOf(values);
        Set<String> given = new LinkedHashSet<>();
        SequenceRowTypes.warpsOf(values).forEach(warp -> given.add(warp.name()));
        String name = windows.stream()
                .filter(each -> !given.contains(each))
                .findFirst()
                .orElse("");
        UUID at = EventTrack.NOBODY;
        for (Slot each : document.slots()) {
            if (offers(each, slot)) {
                at = each.id;
                break;
            }
        }
        return AnimationTrack.Warp.at(name, at);
    }

    /**
     * What a warp can bend toward: an object the server plays — a camera or a light each client makes for itself is
     * not there — and not the warped body itself.
     */
    private static boolean offers(Slot each, @Nullable Slot own) {
        return !each.isLocal() && each != own && (own == null || !each.id.equals(own.id));
    }

    private static Configurator warpRow(
            Supplier<AnimationTrack.Warp> get,
            Consumer<AnimationTrack.Warp> change,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);

        List<String> names = new ArrayList<>(windowsOf(values));
        String named = get.get().name();
        if (!names.contains(named)) {
            names.add(named); // one the animation no longer has still shows what was chosen
        }
        SelectorConfigurator<String> name = new SelectorConfigurator<>(
                "es.sequence.warp.name",
                () -> get.get().name(),
                value -> change.accept(with(get.get(), value, null, null, null, null, null, null)),
                "",
                true,
                names,
                each -> each.isEmpty() ? "---" : each);
        name.selector.layout(l -> l.widthPercent(100));
        name.setTips(Component.translatable("es.sequence.warp.name.tips"));
        name.setId("es_sequence_warp_name");

        List<String> ids = new ArrayList<>();
        ids.add(EventTrack.NOBODY.toString());
        for (Slot each : document.slots()) {
            if (offers(each, slot)) {
                ids.add(each.id.toString());
            }
        }
        String now = get.get().object().toString();
        if (!ids.contains(now)) {
            ids.add(now);
        }
        Consumer<String> choose = id -> {
            UUID to;
            try {
                to = UUID.fromString(id);
            } catch (IllegalArgumentException e) {
                return;
            }
            if (!to.equals(get.get().object())) {
                change.accept(with(get.get(), null, to, null, null, null, null, null));
            }
        };
        SelectorConfigurator<String> object = new SelectorConfigurator<>(
                "es.sequence.warp.object",
                () -> get.get().object().toString(),
                choose,
                EventTrack.NOBODY.toString(),
                true,
                ids,
                id -> EventTrack.NOBODY.toString().equals(id)
                        ? Component.translatable("es.sequence.slot.none").getString()
                        : SequenceFields.slotName(document, id));
        object.selector.layout(l -> l.widthPercent(100));
        object.setTips(Component.translatable("es.sequence.warp.object.tips"));
        object.setId("es_sequence_warp_object");
        SequenceSlotDrag.into(
                object, document, each -> offers(each, slot), dropped -> choose.accept(dropped.id.toString()));

        StringConfigurator part = new StringConfigurator(
                "es.sequence.warp.part",
                () -> get.get().part(),
                value -> change.accept(
                        with(get.get(), null, null, value == null ? "" : value.strip(), null, null, null, null)),
                "",
                true);
        part.setTips(Component.translatable("es.sequence.warp.part.tips"));

        BooleanConfigurator follow = new BooleanConfigurator(
                "es.sequence.warp.follow",
                () -> get.get().follow(),
                value -> change.accept(with(get.get(), null, null, null, value, null, null, null)),
                true,
                true);
        follow.setTips(Component.translatable("es.sequence.warp.follow.tips"));

        SelectorConfigurator<String> direction = new SelectorConfigurator<>(
                "es.sequence.warp.direction",
                () -> get.get().direction().name(),
                value -> change.accept(
                        with(get.get(), null, null, null, null, OffsetDirection.valueOf(value), null, null)),
                OffsetDirection.TARGET_FORWARD.name(),
                true,
                DIRECTIONS,
                each -> Component.translatable("es.sequence.choice." + each).getString());
        direction.selector.layout(l -> l.widthPercent(100));
        direction.setTips(Component.translatable("es.sequence.warp.direction.tips"));

        Configurator offset = OFFSET_ROWS.create(
                "es.sequence.warp.offset",
                () -> new Vector3f(get.get().offset()),
                value -> change.accept(with(get.get(), null, null, null, null, null, new Vector3f(value), null)),
                true,
                null,
                null);
        offset.setTips(Component.translatable("es.sequence.warp.offset.tips"));

        NumberConfigurator rotation = new NumberConfigurator(
                "es.sequence.warp.rotation",
                () -> get.get().rotation(),
                value -> change.accept(with(get.get(), null, null, null, null, null, null, value.floatValue())),
                0f,
                true);
        rotation.setRange(-360f, 360f);
        rotation.setWheel(5f);
        rotation.setTips(Component.translatable("es.sequence.warp.rotation.tips"));

        row.addConfigurators(name, object, part, follow, direction, offset, rotation);
        return row;
    }

    /** {@code warp} with whichever of these is given changed; the same object when nothing is. */
    private static AnimationTrack.Warp with(
            AnimationTrack.Warp warp,
            @Nullable String name,
            @Nullable UUID object,
            @Nullable String part,
            @Nullable Boolean follow,
            @Nullable OffsetDirection direction,
            @Nullable Vector3f offset,
            @Nullable Float rotation) {
        AnimationTrack.Warp changed = new AnimationTrack.Warp(
                name == null ? warp.name() : name,
                object == null ? warp.object() : object,
                part == null ? warp.part() : part,
                follow == null ? warp.follow() : follow,
                direction == null ? warp.direction() : direction,
                offset == null ? warp.offset() : offset,
                rotation == null ? warp.rotation() : rotation);
        return changed.equals(warp) ? warp : changed;
    }
}
