package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A collision name, as a pin of its own type — Unreal's filter pins: a channel ({@code ETraceTypeQuery},
 * {@code ECollisionChannel}), an object type ({@code EObjectTypeQuery}), object types
 * ({@code TArray<EObjectTypeQuery>}), a profile ({@code FName}). A member says which with
 * {@code @ScriptPin(kind = "collision_channel" | "collision_object_type" | "collision_object_types" |
 * "collision_profile")} on a {@code String}, so the pin offers the channels, the object types or the profiles there
 * are — searched, as anything a mod can register is — rather than a text box an author has to spell a name into.
 *
 * <p>All four carry a string, so a wire from anything that makes one still works.
 */
public final class CollisionFilterPins {

    /** A channel, by id — searched among the channels, object types and the rest. */
    public static final TypeHandle CHANNEL =
            TypeHandleHelpers.customType(String.class, "ES_COLLISION_CHANNEL", "Collision Channel");
    /** One object type, by id — searched among the object types. */
    public static final TypeHandle OBJECT_TYPE =
            TypeHandleHelpers.customType(String.class, "ES_OBJECT_TYPE", "Object Type");
    /** Object types, by id, separated by commas — edited as a tick per object type. */
    public static final TypeHandle OBJECT_TYPES =
            TypeHandleHelpers.customType(String.class, "ES_OBJECT_TYPES", "Object Types");
    /** A profile, by id — searched among the profiles. */
    public static final TypeHandle PROFILE =
            TypeHandleHelpers.customType(String.class, "ES_COLLISION_PROFILE", "Collision Profile");

    static {
        for (TypeHandle handle : List.of(CHANNEL, OBJECT_TYPE, OBJECT_TYPES, PROFILE)) {
            TypeHandleHelpers.setCustomColor(handle, 0xFF8FD16F);
            TypeHandleHelpers.setCustomDefaultValue(handle, () -> "");
        }
        // Unlabelled, as every inline editor here is: the pin draws its own name beside it. Channels by their names,
        // as the Collider's response grid shows them, not es:vanilla_aim
        TypeHandleHelpers.setCustomConfigurable(
                CHANNEL,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        search(value, CollisionChannels::ids, null, CollisionFilterPins::channelName))));
        TypeHandleHelpers.setCustomConfigurable(
                OBJECT_TYPE,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(search(
                        value,
                        () -> CollisionChannels.ids(CollisionChannels.Kind.OBJECT),
                        null,
                        CollisionFilterPins::channelName))));
        TypeHandleHelpers.setCustomConfigurable(
                PROFILE,
                (value, type) ->
                        IConfigurable.create(group -> group.addConfigurator(search(value, CollisionProfiles::ids))));
        TypeHandleHelpers.setCustomConfigurable(
                OBJECT_TYPES,
                (value, type) -> IConfigurable.create(group -> {
                    for (String id : CollisionChannels.ids(CollisionChannels.Kind.OBJECT)) {
                        group.addConfigurator(new BooleanConfigurator(
                                channelName(id),
                                () -> typesOf(value).contains(id),
                                on -> {
                                    Set<String> types = typesOf(value);
                                    if (on) {
                                        types.add(id);
                                    } else {
                                        types.remove(id);
                                    }
                                    value.setValue(String.join(",", types));
                                },
                                false,
                                value.forceUpdate()));
                    }
                }));
    }

    private CollisionFilterPins() {}

    /** Forces the class to load, so the editors are registered before the first graph is drawn. */
    public static void init() {}

    /**
     * The ids there are, searched by a word — and the value itself, when it names one nothing registers any more, so
     * it is not switched out from under the author. Every registry-named pin's editor ({@link NavigationPins} too).
     */
    static SearchComponentConfigurator<String> search(IFieldValueConfigurable value, Supplier<List<String>> ids) {
        return search(value, ids, null);
    }

    /**
     * {@link #search(IFieldValueConfigurable, Supplier)}, offering blank first as well when {@code blankKey} names it —
     * a pin whose blank means something, a navigation filter's default — so one picked can be put back.
     */
    static SearchComponentConfigurator<String> search(
            IFieldValueConfigurable value, Supplier<List<String>> ids, @Nullable String blankKey) {
        return search(value, ids, blankKey, id -> id);
    }

    /** The same, showing each id as {@code names} calls it and finding it by that name as well as by its id. */
    static SearchComponentConfigurator<String> search(
            IFieldValueConfigurable value,
            Supplier<List<String>> ids,
            @Nullable String blankKey,
            Function<String, String> names) {
        // asked here, on the render thread, before the search asks on a thread of its own
        List<String> known = List.copyOf(ids.get());
        Map<String, String> named = new HashMap<>();
        for (String id : known) {
            named.put(id, names.apply(id));
        }
        String blank =
                blankKey == null ? "---" : Component.translatable(blankKey).getString();
        Consumer<String> set = value::setValue;
        SearchComponentConfigurator<String> picker = new SearchComponentConfigurator<>(
                "",
                () -> valueOf(value),
                set,
                "",
                value.forceUpdate(),
                (word, results) -> {
                    String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
                    String current = valueOf(value);
                    if (blankKey != null
                            && (needle.isEmpty()
                                    || blank.toLowerCase(Locale.ROOT).contains(needle))) {
                        results.accept("");
                    }
                    if (!current.isEmpty() && !known.contains(current) && current.contains(needle)) {
                        results.accept(current);
                    }
                    for (String id : known) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }
                        if (needle.isEmpty()
                                || id.toLowerCase(Locale.ROOT).contains(needle)
                                || named.get(id).toLowerCase(Locale.ROOT).contains(needle)) {
                            results.accept(id);
                        }
                    }
                },
                id -> id == null || id.isEmpty() ? id : named.getOrDefault(id, id),
                UIElementProvider.text(
                        id -> Component.literal(id == null || id.isEmpty() ? blank : named.getOrDefault(id, id))));
        picker.searchComponent.getSearchStyle().scrollerViewHeight(EsMovementTypeHandles.PICKER_LIST_HEIGHT);
        return picker;
    }

    /** A channel by its name in the language, or its id for one the language does not name. */
    private static String channelName(String id) {
        String key = ColliderComponent.channelLabel(id);
        return Language.getInstance().has(key) ? Language.getInstance().getOrDefault(key) : id;
    }

    private static Set<String> typesOf(IFieldValueConfigurable value) {
        Set<String> types = new LinkedHashSet<>();
        for (String id : valueOf(value).split("\\s*,\\s*")) {
            if (!id.isBlank()) {
                types.add(id.trim());
            }
        }
        return types;
    }

    private static String valueOf(IFieldValueConfigurable value) {
        return value.getValue() instanceof String s ? s : "";
    }
}
