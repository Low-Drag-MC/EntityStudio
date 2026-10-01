package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.IOptionBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>What a kind of {@link MovementModifier} looks like to an author</b> — the pins
 * {@code Queue Movement Modifier} draws, the field each pin writes, and the name the kind is shown
 * under.
 *
 * <h2>⭐ Read off the kind's own {@code @Configurable} fields</h2>
 *
 * <p>Not from a table here, and that is the whole point: a modifier somebody else registers gets
 * its pins with <b>no edit to this file</b>, in the same way {@code TurnGeneratorRows} draws a turn
 * generator's dials by walking its annotations rather than by knowing about it. A table would make
 * the third movement channel the one where adding a kind means editing the author surface too — and
 * the kind whose author forgot is silently unreachable from a graph.
 *
 * <p>⚠️ The annotation is therefore <b>load-bearing</b> on a modifier, not decoration: a field
 * without one has no pin. {@link MovementModifier#duration} deliberately has none — it is on every
 * kind, so the node spells it out rather than drawing it once per kind.
 *
 * <p>{@code Queue Movement Modifier} takes the modifier as a parameter this class expands ({@link #register}): the
 * kind picked on the node, its fields the pins. A kind no machine reading the script registered — a mod not loaded —
 * keeps the pins the node was saved with, as every expanded parameter does.
 */
public final class ModifierKinds {

    /** What the picker shows before a kind has been chosen. */
    public static final String NONE = "";

    private static final Map<String, Kind> CACHE = new ConcurrentHashMap<>();

    private ModifierKinds() {
    }

    /**
     * One kind's author surface: its pins in order, the field each one writes, and the key each one
     * is labelled with — the same key the Inspector would draw the field under.
     */
    private record Kind(List<EventParams.Param> params, Map<String, Field> fields,
                        Map<String, String> labels) {
    }

    /** Every kind an author may pick, with the blank that means "none yet" first. */
    public static List<String> choices() {
        List<String> choices = new ArrayList<>();
        choices.add(NONE);
        choices.addAll(MovementModifiers.ids());
        return List.copyOf(choices);
    }

    /**
     * The translation key a kind is shown under — {@code es:scaled_speed} →
     * {@code es.movement.modifier.es_scaled_speed}.
     *
     * <p>⚠️ Built from the id rather than listed, so a kind another mod registers gets a key without
     * an edit here. The cost is that {@code LangCoverageTest} cannot see these — it scans literals —
     * which is why {@code ModifierKindsTest} checks the shipped kinds by hand.
     */
    public static String label(String id) {
        return id.isEmpty() ? "es.movement.modifier.none"
                : "es.movement.modifier." + id.replace(':', '_');
    }

    /** The pins this kind declares, or empty for a kind nothing here registered. */
    public static List<EventParams.Param> parameters(String kindId) {
        Kind kind = kindOf(kindId);
        return kind == null ? List.of() : kind.params();
    }

    /**
     * The key one pin is labelled with — its field's {@code @Configurable} name, so the pin and the
     * Inspector row say the same thing. Falls back to the field's own name, which is what a kind
     * that annotated without naming would otherwise show as blank.
     */
    public static String paramLabel(String kindId, String param) {
        Kind kind = kindOf(kindId);
        String key = kind == null ? null : kind.labels().get(param);
        return key == null || key.isEmpty() ? param : key;
    }

    /** A fresh modifier of this kind, or null for a kind nothing here registered. */
    @Nullable
    public static MovementModifier create(String kindId) {
        MovementModifierType<?> type = MovementModifiers.byId(kindId);
        return type == null ? null : type.create();
    }

    /**
     * Writes one pin's value onto a modifier.
     *
     * @return whether it landed — false for a name this kind does not declare, or a value of a
     *         shape the field cannot hold
     */
    public static boolean set(MovementModifier modifier, String name, @Nullable Object value) {
        Kind kind = kindOf(modifier.type().id());
        Field field = kind == null ? null : kind.fields().get(name);
        if (field == null || value == null) {
            return false;
        }
        try {
            Class<?> type = field.getType();
            if (type == float.class && value instanceof Number number) {
                field.setFloat(modifier, number.floatValue());
            } else if (type == double.class && value instanceof Number number) {
                field.setDouble(modifier, number.doubleValue());
            } else if (type == int.class && value instanceof Number number) {
                field.setInt(modifier, number.intValue());
            } else if (type == boolean.class && value instanceof Boolean flag) {
                field.setBoolean(modifier, flag);
            } else if (type == String.class && value instanceof String text) {
                field.set(modifier, text);
            } else if (type == Vector3f.class && value instanceof Vector3f vector) {
                // ⚠️ Into the modifier's own vector rather than over it: the pin hands out a value
                // the graph may hold on to, and a modifier that kept a reference to it would change
                // under the next run — and a copy taken for a rollback would share it.
                ((Vector3f) field.get(modifier)).set(vector);
            } else if (type == GameplayTagContainer.class && value instanceof String names) {
                // a container pin is its names in a row — EsTagTypeHandles — and into the
                // modifier's own container, for the reason the vector goes into its own
                ((GameplayTagContainer) field.get(modifier)).set(GameplayTagContainer.parse(names));
            } else {
                return false;
            }
            return true;
        } catch (IllegalAccessException refused) {
            return false;
        }
    }

    /** What a node's script function takes a {@code MovementModifier} as — from common setup, both sides. */
    public static void register() {
        PinExpansions.register(MovementModifier.class, new Expansion());
    }

    /**
     * The kind as the node's choice, picked among the registered kinds; its settings as the pins, at what a fresh one of
     * the kind holds. A kind nothing here registered — a mod not loaded — keeps the pins the node was saved with.
     */
    private static final class Expansion implements PinExpansion<MovementModifier> {

        @Override
        public TypeHandle optionType() {
            return TypeHandles.STRING;
        }

        @Override
        public void defineOption(IOptionBuilder<?> option, MemberParam param, Component label) {
            String name = label.getString();
            option.withDisplayName(Component.empty())
                    .withDefaultValue(NONE)
                    .withConfigurable((value, type) -> IConfigurable.create(group ->
                            group.addConfigurator(new SelectorConfigurator<>(name,
                                    () -> value.getValue() instanceof String id ? id : NONE,
                                    value::setValue, NONE, true, choices(), ModifierKinds::label))));
        }

        @Override
        @Nullable
        public List<Pin> pins(@Nullable Object choice) {
            String kind = choice instanceof String id ? id : NONE;
            if (kind.isEmpty()) {
                return List.of();
            }
            if (MovementModifiers.byId(kind) == null) {
                return null;
            }
            List<Pin> pins = new ArrayList<>();
            for (EventParams.Param param : parameters(kind)) {
                pins.add(new Pin(param.name(), param.type(), Component.translatable(paramLabel(kind, param.name())),
                        null, param.declaredDefault()));
            }
            return pins;
        }

        /** A fresh modifier of the kind, every pin written onto it — null for no kind, or one nothing registered. */
        @Override
        @Nullable
        public MovementModifier assemble(@Nullable Object choice, Values values) {
            String kind = choice instanceof String id ? id : NONE;
            MovementModifier modifier = create(kind);
            if (modifier == null) {
                return null;
            }
            for (EventParams.Param param : parameters(kind)) {
                if (values.has(param.name())) {
                    set(modifier, param.name(), values.get(param.name()));
                }
            }
            return modifier;
        }
    }

    @Nullable
    private static Kind kindOf(String kindId) {
        MovementModifierType<?> type = MovementModifiers.byId(kindId);
        return type == null ? null : CACHE.computeIfAbsent(kindId, ignored -> describe(type));
    }

    /**
     * ⚠️ Walks the class and its superclasses, so {@link MovementModifier#gameplayTags} — declared
     * once on the base — is a pin on every kind rather than a pin nobody has.
     */
    private static Kind describe(MovementModifierType<?> type) {
        MovementModifier fresh = type.create();
        List<EventParams.Param> params = new ArrayList<>();
        Map<String, Field> fields = new LinkedHashMap<>();
        Map<String, String> labels = new LinkedHashMap<>();
        for (Class<?> level = fresh.getClass();
             level != null && MovementModifier.class.isAssignableFrom(level);
             level = level.getSuperclass()) {
            for (Field field : level.getDeclaredFields()) {
                if (!field.isAnnotationPresent(Configurable.class)
                        || Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                TypeHandle handle = handleFor(field.getType());
                if (handle == null) {
                    WarnOnce.warn("modifier-param-type:" + type.id() + ":" + field.getName(),
                            "[es] The movement modifier '{}' declares '{}' as a {}, which no pin can "
                                    + "carry — it has no pin and a script cannot set it. Movement "
                                    + "modifier fields are float, int, boolean, String, Vector3f or a "
                                    + "tag container.",
                            type.id(), field.getName(), field.getType().getSimpleName());
                    continue;
                }
                field.setAccessible(true);
                params.add(new EventParams.Param(field.getName(), handle, defaultOf(field, fresh)));
                fields.put(field.getName(), field);
                labels.put(field.getName(), field.getAnnotation(Configurable.class).name());
            }
        }
        return new Kind(List.copyOf(params),
                Collections.unmodifiableMap(new LinkedHashMap<>(fields)),
                Collections.unmodifiableMap(new LinkedHashMap<>(labels)));
    }

    /**
     * ⭐ The value a fresh modifier of this kind starts with, put on the pin.
     *
     * <p>An input pin nothing is wired to reads back as its type's zero, never as null, so a
     * default that is not <i>on the pin</i> is a default nothing can reach — the mistake
     * {@code EventParams.Param.declaredDefault} was added for. A speed scale would default to 0 and
     * every unwired queue would stop the body dead.
     */
    @Nullable
    private static Object defaultOf(Field field, MovementModifier fresh) {
        try {
            Object value = field.get(fresh);
            // ⚠️ A vector is copied out. The instance it came from is thrown away, but the default
            // goes on the pin and is handed to every node drawn against this kind — one shared
            // mutable default is a value that changes for everybody the first time anything edits it.
            if (value instanceof GameplayTagContainer tags) {
                return tags.write();   // what a container pin holds
            }
            return value instanceof Vector3f vector ? new Vector3f(vector) : value;
        } catch (IllegalAccessException refused) {
            return null;
        }
    }

    @Nullable
    private static TypeHandle handleFor(Class<?> type) {
        if (type == float.class) {
            return TypeHandles.FLOAT;
        }
        // ⚠️ A double field gets a float pin, because a graph's numbers are floats. The field is a
        // double for a reason that only matters out where a float cannot name a world coordinate at
        // all; a graph setting one there is accurate to about a block, and says so in its tooltip.
        if (type == double.class) {
            return TypeHandles.FLOAT;
        }
        if (type == int.class) {
            return TypeHandles.INT;
        }
        if (type == boolean.class) {
            return TypeHandles.BOOL;
        }
        if (type == String.class) {
            return TypeHandles.STRING;
        }
        if (type == Vector3f.class) {
            return EsTypeHandles.VECTOR;
        }
        if (type == GameplayTagContainer.class) {
            return EsTagTypeHandles.TAG_CONTAINER;
        }
        return null;
    }
}
