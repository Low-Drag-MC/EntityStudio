package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCall;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.IOptionBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/**
 * A parameter whose type is a registry of kinds, such as a movement modifier or an instant movement effect: Unreal's
 * {@code Queue Movement Modifier} and {@code Queue Instant Movement Effect}, whose one struct pin takes any subtype,
 * made by that subtype's own Make node. Here the node picks the kind itself (searched, since a kind is whatever any
 * mod registers) and draws the kind's {@code @ScriptProperty} fields as its pins: its class's, then each superclass's
 * up to the parameter's type, as Unreal's {@code TFieldIterator} walks a struct's. The call is handed a fresh one of
 * the kind, each pin written through its property.
 *
 * <p>A kind is described by its own fields and nothing else, so one another mod registers has its pins, their labels
 * and their docs with no edit here; a kind no machine reading the script registered keeps the pins the node was saved
 * with, as every expanded parameter does. The fields are the member framework's, so a kind's class is never offered
 * as Get and Set nodes of its own ({@link PinExpansions#expands}): a value of it is only ever made by the node that
 * takes it.
 *
 * <p>As cheap as a function written for one kind: a number is read off the graph's unboxed lane and handed to its
 * setter unboxed, and a vector is copied into the kind's own (Unreal copies a struct member by value), so making one
 * allocates the kind and nothing else.
 *
 * @param <T> the parameter's type: the registry's base class
 */
public final class KindExpansion<T> implements PinExpansion<T> {

    /** No kind picked yet — what a freshly placed node holds, so it does nothing until one is. */
    public static final String NONE = "";

    private final Class<T> base;
    private final Supplier<? extends Collection<String>> ids;
    private final Function<String, ? extends Supplier<? extends T>> factories;
    /** Each registered kind's description, by id: made once. */
    private final Map<String, Kind<T>> kinds = new ConcurrentHashMap<>();

    /**
     * @param base      the registry's base class, where the walk up a kind's superclasses stops
     * @param ids       every registered kind's id; asked off the render thread by the search, so it must be safe there
     * @param factories how to make a fresh one of a kind, or null for an id nothing registered
     */
    public KindExpansion(
            Class<T> base,
            Supplier<? extends Collection<String>> ids,
            Function<String, ? extends Supplier<? extends T>> factories) {
        this.base = base;
        this.ids = ids;
        this.factories = factories;
    }

    /** Draws every parameter of {@code base}'s type as a kind of it — from common setup, both sides. */
    public static <T> void register(
            Class<T> base,
            Supplier<? extends Collection<String>> ids,
            Function<String, ? extends Supplier<? extends T>> factories) {
        PinExpansions.register(base, new KindExpansion<>(base, ids, factories));
    }

    /** One kind: its class, how to make one, its pins, and how each is written. */
    private record Kind<T>(Class<?> type, Supplier<? extends T> factory, List<Pin> pins, Write[] writes) {}

    /**
     * The kind by id, described once — or null for one nothing has registered yet, which is not remembered: a mod's
     * kind registers when its class loads, and a node asking before then finds it once it has.
     */
    @Nullable
    private Kind<T> kindOf(String id) {
        // a plain read first: every call asks, and computeIfAbsent would make its lambda each time
        Kind<T> known = kinds.get(id);
        if (known == null && !id.isEmpty()) {
            Kind<T> described = describe(id);
            if (described != null) {
                known = kinds.computeIfAbsent(id, key -> described);
            }
        }
        return known;
    }

    @Nullable
    private Kind<T> describe(String id) {
        Supplier<? extends T> factory = id.isEmpty() ? null : factories.apply(id);
        T fresh = factory == null ? null : factory.get();
        if (fresh == null) {
            return null;
        }
        List<Pin> pins = new ArrayList<>();
        List<Write> writes = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Value read = new Value();
        for (Class<?> level = fresh.getClass();
                level != null && base.isAssignableFrom(level);
                level = level.getSuperclass()) {
            for (MemberProperty property : ScriptMembers.of(level).properties()) {
                // a property shadowed by a nearer one of its name is the nearer one's
                if (property.readOnly() || !names.add(property.name())) {
                    continue;
                }
                Object held = readOff(property, fresh, read);
                pins.add(new Pin(
                        property.name(),
                        property.pin().handle(),
                        MemberDocs.name(property),
                        tooltipOf(property),
                        property.pin().pin(held),
                        property.pin().editor()));
                writes.add(new Write(property, Write.how(property, held)));
            }
        }
        return new Kind<>(fresh.getClass(), factory, List.copyOf(pins), writes.toArray(Write[]::new));
    }

    /** The property's whole description — what an author sees on the pin is all the field's javadoc says. */
    @Nullable
    private static Component tooltipOf(MemberProperty property) {
        return property.doc().isEmpty()
                ? null
                : Component.translatableWithFallback(MemberDocs.key(property) + ".desc", property.doc());
    }

    /**
     * What a fresh one of the kind holds, as its pin's default, so a pin left alone hands over what the kind starts
     * with rather than its type's zero: a speed scale that started at 0 would stop every body it was queued on.
     */
    @Nullable
    private static Object readOff(MemberProperty property, Object fresh, Value read) {
        read.clear();
        try {
            property.getter().get(fresh, read);
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "kind-default:" + property.owner().getName() + "#" + property.name(),
                    "could not read {}'s {} for its pin's default: {}",
                    property.owner().getSimpleName(),
                    property.name(),
                    e.toString());
            return null;
        }
        return read.boxed(property.type());
    }

    // ---- the parameter ----

    @Override
    public TypeHandle optionType() {
        return TypeHandles.STRING;
    }

    @Override
    public void defineOption(IOptionBuilder<?> option, MemberParam param, Component label) {
        // the name on the option, which the node and the Inspector both label the row with; none on the picker
        option.withDisplayName(label)
                .withDefaultValue(NONE)
                .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        picker(() -> value.getValue() instanceof String id ? id : NONE, value::setValue))));
    }

    @Override
    @Nullable
    public List<Pin> pins(@Nullable Object choice) {
        String id = choice instanceof String picked ? picked : NONE;
        if (id.isEmpty()) {
            return List.of();
        }
        Kind<T> kind = kindOf(id);
        return kind == null ? null : kind.pins();
    }

    /**
     * What one node keeps between its calls ({@link Values#memo}): the kind its choice named, and the argument its
     * writes go through — so a call looks nothing up and makes nothing but the kind.
     */
    private static final class NodeMemo<T> {
        final String id;

        @Nullable
        final Kind<T> kind;

        final Value argument = new Value();
        /** Which of the kind's pins the node has — all of them, but for one a function's own parameter shadows. */
        final boolean[] present;

        NodeMemo(String id, @Nullable Kind<T> kind, Values values) {
            this.id = id;
            this.kind = kind;
            Write[] writes = kind == null ? new Write[0] : kind.writes();
            present = new boolean[writes.length];
            for (int i = 0; i < writes.length; i++) {
                present[i] = values.has(writes[i].name);
            }
        }
    }

    /** A fresh one of the kind, every pin the node has written onto it — null for no kind, or one nothing registered. */
    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public T assemble(@Nullable Object choice, Values values) {
        String id = choice instanceof String picked ? picked : NONE;
        NodeMemo<T> memo = values.memo() instanceof NodeMemo<?> kept && kept.id.equals(id) ? (NodeMemo<T>) kept : null;
        // asked again while the kind is not registered: it may be by now
        if (memo == null || memo.kind == null && !id.isEmpty()) {
            memo = new NodeMemo<>(id, id.isEmpty() ? null : kindOf(id), values);
            values.memo(memo);
        }
        Kind<T> kind = memo.kind;
        if (kind == null) {
            return null;
        }
        T made = kind.factory().get();
        Value argument = memo.argument;
        Write[] writes = kind.writes();
        boolean[] present = memo.present;
        for (int i = 0; i < writes.length; i++) {
            if (present[i]) {
                writes[i].apply(made, values, argument);
            }
        }
        argument.clear();
        return made;
    }

    /** How one pin reaches its property: through which lane, and into what. */
    private static final class Write {
        static final byte OBJECT = 0;
        static final byte FLOAT = 1;
        static final byte DOUBLE = 2;
        static final byte INT = 3;
        static final byte LONG = 4;
        static final byte BOOLEAN = 5;
        /** Into the vector the kind already holds — its own, as a struct member is copied by value. */
        static final byte INTO_VECTOR = 6;

        final String name;
        final MemberProperty property;
        final byte how;

        Write(MemberProperty property, byte how) {
            this.name = property.name();
            this.property = property;
            this.how = how;
        }

        static byte how(MemberProperty property, @Nullable Object held) {
            Class<?> type = property.type();
            // a char is a number to no lane, and a kinded primitive (a colour's int) has a conversion to go through
            if (property.pin().unboxed() && type != char.class) {
                return type == float.class
                        ? FLOAT
                        : type == double.class
                                ? DOUBLE
                                : type == long.class
                                        ? LONG
                                        : type == boolean.class ? BOOLEAN : INT; // int, and byte and short read as it
            }
            // only into a field's own vector: a setter may check or turn what it is given, and a getter may hand a copy
            return property.directWrite()
                            && (held instanceof Vector3f
                                    || held instanceof Vector3d
                                    || held instanceof Vector2f
                                    || held instanceof Vector4f)
                    ? INTO_VECTOR
                    : OBJECT;
        }

        void apply(Object made, Values values, Value argument) {
            argument.clear();
            switch (how) {
                case FLOAT -> argument.number = values.getFloat(name);
                case DOUBLE -> argument.number = values.getDouble(name);
                case INT -> argument.bits = values.getInt(name);
                case LONG -> argument.bits = values.getLong(name);
                case BOOLEAN -> argument.flag = values.getBoolean(name);
                case INTO_VECTOR -> {
                    if (copyInto(made, values.get(name), argument)) {
                        return;
                    }
                    if (!object(values, argument)) {
                        return;
                    }
                }
                default -> {
                    if (!object(values, argument)) {
                        return;
                    }
                }
            }
            property.setter().set(made, argument);
        }

        /**
         * The pin's value as the property takes it; false when there is none to write. A primitive that came this way —
         * a char, a colour's int — is read off it by the setter in its own lane ({@link Value}).
         */
        private boolean object(Values values, Value argument) {
            Object value = property.pin().java(values.get(name));
            argument.object = value;
            return value != null;
        }

        /** Copies a vector into the one the kind holds — false when the two are not of a width that copies. */
        private boolean copyInto(Object made, @Nullable Object raw, Value argument) {
            argument.object = null;
            property.getter().get(made, argument);
            Object own = argument.object;
            argument.object = null;
            if (own instanceof Vector3f into && raw instanceof Vector3fc from) {
                into.set(from);
            } else if (own instanceof Vector3d into && raw instanceof Vector3dc from) {
                into.set(from);
            } else if (own instanceof Vector3d into && raw instanceof Vector3fc from) {
                into.set(from.x(), from.y(), from.z());
            } else if (own instanceof Vector3f into && raw instanceof Vector3dc from) {
                into.set((float) from.x(), (float) from.y(), (float) from.z());
            } else if (own instanceof Vector2f into && raw instanceof Vector2fc from) {
                into.set(from);
            } else if (own instanceof Vector4f into && raw instanceof Vector4fc from) {
                into.set(from);
            } else {
                return false;
            }
            return true;
        }
    }

    // ---- the picker ----

    /**
     * The kinds, searched by name and id — every one registered, the blank first — Unreal's struct picker, which a
     * mod's kinds join by being registered.
     */
    private SearchComponentConfigurator<String> picker(Supplier<String> current, Consumer<String> set) {
        // every kind described here, on the render thread, before the search names them on a thread of its own:
        // describing one reads its class's member table and the pins its fields ride on
        for (String id : ids.get()) {
            kindOf(id);
        }
        return new SearchComponentConfigurator<>(
                "", current, set, NONE, true, this::search, this::text, this::candidate);
    }

    private void search(String word, Consumer<String> results) {
        String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            results.accept(NONE);
        }
        for (String id : ids.get()) {
            if (Thread.currentThread().isInterrupted()) {
                return; // the search runs off-thread and is cancelled when the query moves on
            }
            if (needle.isEmpty()
                    || id.toLowerCase(Locale.ROOT).contains(needle)
                    || text(id).toLowerCase(Locale.ROOT).contains(needle)) {
                results.accept(id);
            }
        }
    }

    /** A kind's name: its class's, in words unless a language file says otherwise; its id when nothing registered it. */
    private String text(String id) {
        if (id.isEmpty()) {
            return Component.translatable("es.node.kind.none").getString();
        }
        Kind<T> kind = kindOf(id);
        return kind == null ? id : MemberDocs.name(kind.type()).getString();
    }

    private UIElement candidate(String id) {
        List<Component> tooltip =
                id.isEmpty() ? List.of() : List.of(Component.literal(id).withStyle(ChatFormatting.GRAY));
        return DeclarationDocs.row(Component.literal(text(id)), tooltip);
    }

    /**
     * One argument, in the lane its type rides — what a setter reads its value from, and a getter writes into. A
     * primitive that came boxed — a kinded one, converted on the way ({@link Write#object}) — is read off the box, so a
     * setter asking its own lane gets it whichever way it came.
     */
    private static final class Value implements ScriptCall {
        @Nullable
        Object object;

        double number;
        long bits;
        boolean flag;

        void clear() {
            object = null;
            number = 0d;
            bits = 0L;
            flag = false;
        }

        /** What a getter handed over, boxed as {@code type} — only for a pin's default. */
        @Nullable
        Object boxed(Class<?> type) {
            if (!type.isPrimitive() || object != null) {
                return object;
            }
            if (type == float.class) {
                return (float) number;
            }
            if (type == double.class) {
                return number;
            }
            if (type == boolean.class) {
                return flag;
            }
            if (type == long.class) {
                return bits;
            }
            if (type == byte.class) {
                return (byte) bits;
            }
            if (type == short.class) {
                return (short) bits;
            }
            return type == char.class ? (char) bits : (Object) (int) bits;
        }

        @Override
        @Nullable
        public Object get(int index) {
            return object;
        }

        @Override
        public boolean getBoolean(int index) {
            return object instanceof Boolean boxed ? boxed : flag;
        }

        @Override
        public byte getByte(int index) {
            return object instanceof Number boxed ? boxed.byteValue() : (byte) bits;
        }

        @Override
        public short getShort(int index) {
            return object instanceof Number boxed ? boxed.shortValue() : (short) bits;
        }

        @Override
        public char getChar(int index) {
            return object instanceof Character boxed ? boxed : (char) bits;
        }

        @Override
        public int getInt(int index) {
            return object instanceof Number boxed ? boxed.intValue() : (int) bits;
        }

        @Override
        public long getLong(int index) {
            return object instanceof Number boxed ? boxed.longValue() : bits;
        }

        @Override
        public float getFloat(int index) {
            return object instanceof Number boxed ? boxed.floatValue() : (float) number;
        }

        @Override
        public double getDouble(int index) {
            return object instanceof Number boxed ? boxed.doubleValue() : number;
        }

        @Override
        public void returnValue(@Nullable Object value) {
            object = value;
        }

        @Override
        public void returnBoolean(boolean value) {
            flag = value;
        }

        @Override
        public void returnInt(int value) {
            bits = value;
        }

        @Override
        public void returnLong(long value) {
            bits = value;
        }

        @Override
        public void returnFloat(float value) {
            number = value;
        }

        @Override
        public void returnDouble(double value) {
            number = value;
        }
    }
}
