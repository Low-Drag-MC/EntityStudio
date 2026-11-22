package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptAssets;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.TagConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldConstantConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Details of an event key ({@link SequenceRowType.FieldKind#EVENT}): which event, and what it carries.
 *
 * <p>The name is picked from the events the sequence's director script declares, or typed — an event a playback's
 * listener or a body's own script hears needs no director. For a director's event, a row per parameter of it, as that
 * event's caller node in a graph has a pin per parameter: a body or a prefab is one of the sequence's objects, picked
 * from a list or dropped there by dragging the object's title in from the timeline; anything else is the field a pin of
 * that type has. For any other name, what it carries is NBT.
 *
 * <p>Picking a director's event fills each body or prefab parameter not already given: the object of the parameter's
 * own name, else the object the key is under — what a key that names none takes when it plays.
 *
 * @implNote Unreal's event key: an endpoint picked from the director blueprint's functions, its payload a field per
 *     parameter of it, an object binding parameter a picker of the sequence's bindings.
 */
final class SequenceEventFields {

    private SequenceEventFields() {}

    /** The id a parameter given no object holds, as a string. */
    private static final String NOBODY = EventTrack.NOBODY.toString();

    static void add(
            ConfiguratorGroup group,
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit,
            BiConsumer<Object, Runnable> merged) {
        String key = field.key();
        // read on the UI thread, for a search that runs off it
        List<String> offered = new ArrayList<>(eventsOf(document).keySet());
        SearchComponentConfigurator<String> name = new SearchComponentConfigurator<>(
                field.label(),
                () -> nameOf(values, key),
                picked -> {
                    String chosen = picked == null ? "" : picked.trim();
                    if (chosen.isEmpty() || chosen.equals(nameOf(values, key))) {
                        return;
                    }
                    edit.accept(() -> {
                        values.put(key, chosen);
                        fillObjects(values, document, slot, eventsOf(document).get(chosen));
                        document.touch();
                    });
                },
                (String) field.initial(),
                true,
                (word, found) -> {
                    String typed = word == null ? "" : word.trim();
                    List<String> events;
                    synchronized (offered) {
                        events = List.copyOf(offered);
                    }
                    // opened, the box holds the name already picked: every event is listed, not only that one
                    boolean all = typed.isEmpty() || typed.equals(nameOf(values, key));
                    String search = typed.toLowerCase(Locale.ROOT);
                    for (String event : events) {
                        if (all || event.toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(event);
                        }
                    }
                    if (!typed.isEmpty() && !events.contains(typed)) {
                        found.accept(typed); // a name of its own
                    }
                },
                value -> value,
                UIElementProvider.text(value -> label(value, document)));
        name.setId("es_sequence_event_name");
        if (!field.tips().isEmpty()) {
            name.setTips(Component.translatable(field.tips()));
        }
        group.addConfigurator(name);

        // what it carries: made again whenever the event, the director or its declaration of the event changes
        ConfiguratorGroup carried = new ConfiguratorGroup("", false);
        carried.hideTitle();
        carried.setId("es_sequence_event_carried");
        Object[] builtFor = {null};
        Runnable build = () -> {
            Map<String, List<EventParams.Param>> declared = eventsOf(document);
            String now = nameOf(values, key);
            List<EventParams.Param> params = declared.get(now);
            Object signature = List.of(now, document.director(), params == null ? "" : EventParams.write(params));
            synchronized (offered) {
                offered.clear();
                offered.addAll(declared.keySet());
            }
            if (signature.equals(builtFor[0])) {
                return;
            }
            builtFor[0] = signature;
            carried.removeAllConfigurators();
            if (params == null) {
                carried.addConfigurator(payloadRow(values, document, edit));
                return;
            }
            for (EventParams.Param param : params) {
                carried.addConfigurator(
                        takesObject(param)
                                ? objectRow(param, values, document, slot, edit)
                                : valueRow(param, values, document, merged));
            }
        };
        build.run();
        carried.addEventListener(UIEvents.TICK, e -> build.run());
        group.addConfigurator(carried);
    }

    /** The director script's events, by name; none without a director. */
    static Map<String, List<EventParams.Param>> eventsOf(SequenceDocument document) {
        String director = document.director();
        return director.isEmpty() ? Map.of() : ScriptAssets.customScriptEvents(director);
    }

    /** Whether the parameter takes one of the sequence's objects: a body, or a prefab. */
    static boolean takesObject(EventParams.Param param) {
        return param.type().resolve() instanceof Class<?> type
                && (Entity.class.isAssignableFrom(type) || ESObject.class.isAssignableFrom(type));
    }

    private static String nameOf(Map<String, Object> values, String key) {
        return values.get(key) instanceof String text ? text : "";
    }

    /** A director's event says it is one; a name of its own says it goes to no director. */
    private static Component label(@Nullable String name, SequenceDocument document) {
        if (name == null || name.isEmpty()) {
            return Component.literal("---");
        }
        return eventsOf(document).containsKey(name)
                ? Component.literal(name)
                : Component.translatable("es.sequence.event.own_name", name);
    }

    /** Each body or prefab parameter of {@code params} not already given: the object it takes when given none. */
    private static void fillObjects(
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            @Nullable List<EventParams.Param> params) {
        if (params == null) {
            return;
        }
        CompoundTag objects =
                values.get(SequenceRowTypes.OBJECTS) instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
        for (EventParams.Param param : params) {
            if (takesObject(param) && !objects.contains(param.name())) {
                objects.putString(param.name(), defaultObject(param, document, slot));
            }
        }
        values.put(SequenceRowTypes.OBJECTS, objects);
    }

    /** The object a parameter the key names none for takes: the one of its own name, else the key's own. */
    private static String defaultObject(EventParams.Param param, SequenceDocument document, @Nullable Slot slot) {
        for (Slot each : document.slots()) {
            if (each.name.equals(param.name()) && offers(each)) {
                return each.id.toString();
            }
        }
        return slot != null && offers(slot) ? slot.id.toString() : NOBODY;
    }

    /**
     * Whether an object can be handed to a director: it plays on the server, and what each client makes for itself
     * alone — a camera, a light, a client-only prop — is not there.
     */
    private static boolean offers(Slot slot) {
        return !slot.isLocal();
    }

    /**
     * A body or prefab parameter: one of the sequence's objects, or none. Shows what it takes even when the key named
     * none (a sequence built in code that left it to the defaults).
     */
    private static Configurator objectRow(
            EventParams.Param param,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        List<String> ids = new ArrayList<>();
        ids.add(NOBODY);
        for (Slot each : document.slots()) {
            if (offers(each)) {
                ids.add(each.id.toString());
            }
        }
        Supplier<String> current = () -> {
            if (values.get(SequenceRowTypes.OBJECTS) instanceof CompoundTag objects && objects.contains(param.name())) {
                return objects.getString(param.name());
            }
            return defaultObject(param, document, slot);
        };
        String now = current.get();
        if (!ids.contains(now)) {
            ids.add(now); // one no longer offered still shows what was chosen
        }
        Consumer<String> choose = id -> {
            if (id == null || id.equals(current.get())) {
                return;
            }
            edit.accept(() -> {
                CompoundTag objects = values.get(SequenceRowTypes.OBJECTS) instanceof CompoundTag tag
                        ? tag.copy()
                        : new CompoundTag();
                objects.putString(param.name(), id);
                values.put(SequenceRowTypes.OBJECTS, objects);
                document.touch();
            });
        };
        SelectorConfigurator<String> row = new SelectorConfigurator<>(
                param.name(), current, choose, NOBODY, true, ids, id -> objectName(document, id));
        row.selector.layout(l -> l.widthPercent(100));
        row.setLabel(Component.literal(param.name()));
        row.setTips(Component.translatable("es.sequence.event.object.tips"));
        row.setId("es_sequence_event_object_" + param.name());
        // an object's title dragged in from the timeline
        row.addEventListener(UIEvents.DRAG_PERFORM, e -> {
            UUID dropped = e.dragHandler == null ? null : SequenceSlotDrag.idOf(e.dragHandler.getDraggingObject());
            Slot to = dropped == null ? null : document.slot(dropped);
            if (to != null && offers(to) && row.isActiveInHierarchy()) {
                choose.accept(to.id.toString());
            }
            row.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
        });
        row.addEventListener(
                UIEvents.DRAG_ENTER,
                e -> {
                    UUID dragged =
                            e.dragHandler == null ? null : SequenceSlotDrag.idOf(e.dragHandler.getDraggingObject());
                    Slot over = dragged == null ? null : document.slot(dragged);
                    if (over != null && offers(over)) {
                        row.style(style -> style.overlayTexture(ColorPattern.T_BLUE.rectTexture()));
                    }
                },
                true);
        row.addEventListener(
                UIEvents.DRAG_LEAVE, e -> row.style(style -> style.overlayTexture(IGuiTexture.EMPTY)), true);
        return row;
    }

    private static String objectName(SequenceDocument document, String id) {
        return NOBODY.equals(id)
                ? Component.translatable("es.sequence.slot.none").getString()
                : SequenceFields.slotName(document, id);
    }

    /**
     * Any other parameter: the field a graph's pin of that type has, its value kept in the key's payload under the
     * parameter's name, as the graph saves that pin's constant ({@link EventParams#encode}).
     */
    private static Configurator valueRow(
            EventParams.Param param,
            Map<String, Object> values,
            SequenceDocument document,
            BiConsumer<Object, Runnable> merged) {
        TypeConstant constant = new TypeConstant();
        constant.init(param.type());
        if (param.declaredDefault() != null) {
            constant.setDefaultValue(param.declaredDefault());
            constant.setValue(param.declaredDefault());
        }
        // what the field shows follows the key, an undo included: read again whenever the saved value changes
        Tag[] shown = {null};
        Runnable read = () -> {
            Tag saved = payloadOf(values).get(param.name());
            if (Objects.equals(saved, shown[0])) {
                return;
            }
            shown[0] = saved == null ? null : saved.copy();
            Object value = EventParams.decode(param.type(), saved);
            constant.setValue(value != null ? value : constant.getDefaultValue());
        };
        read.run();
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.hideTitle();
        row.addEventListener(UIEvents.TICK, e -> read.run());
        Object source = new Object();
        IFieldConstantConfigurable field = new IFieldConstantConfigurable() {
            @Override
            public Constant getConfigurableConstant() {
                return constant;
            }

            @Override
            public void onValueChanged() {
                Tag tag = EventParams.encode(param.type(), constant.getValue());
                if (tag == null || Objects.equals(tag, payloadOf(values).get(param.name()))) {
                    return;
                }
                merged.accept(source, () -> {
                    CompoundTag payload = payloadOf(values).copy();
                    payload.put(param.name(), tag);
                    values.put(SequenceRowTypes.PAYLOAD, payload);
                    document.touch();
                });
            }

            @Override
            public Tooltips getTooltips() {
                return Tooltips.empty();
            }
        };
        field.buildConfigurator(row);
        // the type's own field names nothing: the row says which parameter it is
        for (Configurator each : row.getConfigurators()) {
            each.setLabel(Component.literal(param.name()));
        }
        row.setId("es_sequence_event_value_" + param.name());
        return row;
    }

    private static CompoundTag payloadOf(Map<String, Object> values) {
        return values.get(SequenceRowTypes.PAYLOAD) instanceof CompoundTag tag ? tag : new CompoundTag();
    }

    /** What a name of its own carries: NBT, in the row LDLib2 has for it. */
    private static Configurator payloadRow(
            Map<String, Object> values, SequenceDocument document, Consumer<Runnable> edit) {
        TagConfigurator row = new TagConfigurator(
                "es.sequence.field.payload",
                () -> payloadOf(values),
                tag -> {
                    CompoundTag next = tag instanceof CompoundTag compound ? compound.copy() : new CompoundTag();
                    if (next.equals(payloadOf(values))) {
                        return;
                    }
                    edit.accept(() -> {
                        values.put(SequenceRowTypes.PAYLOAD, next);
                        document.touch();
                    });
                },
                new CompoundTag(),
                true);
        row.tagField.setCompoundTagOnly();
        row.setId("es_sequence_tag_payload");
        row.tagField.textField.setId("es_sequence_tag_payload_text");
        row.setTips(Component.translatable("es.sequence.tip.event.payload"));
        return row;
    }
}
