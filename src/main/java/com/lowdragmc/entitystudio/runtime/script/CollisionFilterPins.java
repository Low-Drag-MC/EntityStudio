package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * <b>What a trace or an overlap asks as, as a pin of its own type</b> — Unreal's three node families, each with
 * its own filter pin: a channel ({@code ETraceTypeQuery}), object types ({@code TArray<EObjectTypeQuery>}), a
 * profile ({@code FName}). One node here asks any of the three, and its {@code By} decides which of these its
 * {@code filter} pin is — so the pin offers the channels, the object types or the profiles there are, rather than
 * a text box an author has to spell a name into.
 *
 * <p>All three carry a string, so a wire from anything that makes one still works.
 */
public final class CollisionFilterPins {

    /** A channel, by id — edited as the list of channels. */
    public static final TypeHandle CHANNEL = TypeHandleHelpers.customType(String.class, "ES_COLLISION_CHANNEL",
            "Collision Channel");
    /** Object types, by id, separated by commas — edited as a tick per object type. */
    public static final TypeHandle OBJECT_TYPES = TypeHandleHelpers.customType(String.class, "ES_OBJECT_TYPES",
            "Object Types");
    /** A profile, by id — edited as the list of profiles. */
    public static final TypeHandle PROFILE = TypeHandleHelpers.customType(String.class, "ES_COLLISION_PROFILE",
            "Collision Profile");

    static {
        for (TypeHandle handle : List.of(CHANNEL, OBJECT_TYPES, PROFILE)) {
            TypeHandleHelpers.setCustomColor(handle, 0xFF8FD16F);
            TypeHandleHelpers.setCustomDefaultValue(handle, () -> "");
        }
        // Unlabelled, as every inline editor here is: the pin draws its own name beside it
        TypeHandleHelpers.setCustomConfigurable(CHANNEL, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(pick(value, CollisionChannels.ids()))));
        TypeHandleHelpers.setCustomConfigurable(PROFILE, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(pick(value, CollisionProfiles.ids()))));
        TypeHandleHelpers.setCustomConfigurable(OBJECT_TYPES, (value, type) -> IConfigurable.create(group -> {
            for (String id : CollisionChannels.ids(CollisionChannels.Kind.OBJECT)) {
                group.addConfigurator(new BooleanConfigurator(id, () -> typesOf(value).contains(id), on -> {
                    Set<String> types = typesOf(value);
                    if (on) {
                        types.add(id);
                    } else {
                        types.remove(id);
                    }
                    value.setValue(String.join(",", types));
                }, false, false));
            }
        }));
    }

    private CollisionFilterPins() {
    }

    /** Forces the class to load, so the editors are registered before the first graph is drawn. */
    public static void init() {
    }

    /** The pin a query asking {@code by} filters with. */
    public static TypeHandle typeFor(EsCollisionQueryNodes.QueryBy by) {
        return switch (by) {
            case CHANNEL -> CHANNEL;
            case OBJECT_TYPES -> OBJECT_TYPES;
            case PROFILE -> PROFILE;
        };
    }

    /** A list of the ids there are — and the value itself, when it names one nothing registers any more. */
    private static SelectorConfigurator<String> pick(IFieldValueConfigurable value, List<String> ids) {
        List<String> choices = new ArrayList<>(ids);
        String current = valueOf(value);
        if (!current.isEmpty() && !choices.contains(current)) {
            choices.add(current);
        }
        return new SelectorConfigurator<>("", () -> valueOf(value), value::setValue, "", false, choices,
                Function.identity());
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
