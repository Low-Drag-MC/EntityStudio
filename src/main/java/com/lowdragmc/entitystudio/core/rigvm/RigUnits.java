package com.lowdragmc.entitystudio.core.rigvm;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Every node there is: the {@link RigUnit} methods of the classes registered here, and the families of nodes over
 * any type ({@link RigUnitFactory}). What a graph's compiler finds a node's pins and call in, and what an editor
 * lists.
 *
 * <p>A mod adds nodes by marking static methods {@link RigUnit}, putting the build's processor on its annotation
 * processor path, and calling {@link #register} with each class before any graph using them is compiled.
 *
 * @implNote Unreal's {@code FRigVMRegistry}.
 */
public final class RigUnits {

    private static final Map<String, RigUnitInfo> UNITS = new ConcurrentHashMap<>();
    private static final Map<String, RigUnitFactory> FACTORIES = new ConcurrentHashMap<>();
    private static final Map<String, RigUnitInfo> INSTANCES = new ConcurrentHashMap<>();
    private static final Set<Class<?>> OWNERS = ConcurrentHashMap.newKeySet();

    private RigUnits() {}

    /**
     * Adds the nodes of a class: every {@link RigUnit} method it has. Does nothing the second time.
     *
     * @throws IllegalStateException when the build wrote no table for the class (its processor was not run, or the
     *                               class has no such method), or a node's id is already another's
     */
    public static void register(Class<?> owner) {
        if (!OWNERS.add(owner)) {
            return;
        }
        RigUnitTable table;
        try {
            table = (RigUnitTable) Class.forName(RigUnitTable.nameFor(owner), true, owner.getClassLoader())
                    .getDeclaredConstructor()
                    .newInstance();
        } catch (ReflectiveOperationException e) {
            OWNERS.remove(owner);
            throw new IllegalStateException(
                    owner.getName() + " has no node table: is the rig unit processor on the build's annotation "
                            + "processor path, and has the class a @RigUnit method?",
                    e);
        }
        try {
            table.declare(id -> new Declared(id, owner));
        } catch (RuntimeException e) {
            // not registered, as far as asking again goes: the nodes before the one refused stay, and are said to
            // be there already if it is tried again, which is the truth
            OWNERS.remove(owner);
            throw e;
        }
    }

    /** Adds one node described by hand. */
    public static void register(RigUnitInfo unit) {
        RigUnitInfo before = UNITS.putIfAbsent(unit.id(), unit);
        if (before != null || FACTORIES.containsKey(unit.id())) {
            throw new IllegalStateException("a node called " + unit.id() + " is already registered");
        }
    }

    /** Adds a family of nodes. */
    public static void register(RigUnitFactory factory) {
        RigUnitFactory before = FACTORIES.putIfAbsent(factory.id(), factory);
        if (before != null || UNITS.containsKey(factory.id())) {
            throw new IllegalStateException("a node called " + factory.id() + " is already registered");
        }
    }

    /** The node of that id, or null: one that is not a family's. */
    @Nullable
    public static RigUnitInfo get(String id) {
        return UNITS.get(id);
    }

    @Nullable
    public static RigUnitFactory factory(String id) {
        return FACTORIES.get(id);
    }

    /**
     * The node a graph means by an id and the types it names with it: the node of that id, or the member of the
     * family of that id for those types.
     *
     * @return null when there is no node or family of that id
     * @throws IllegalArgumentException when the family has no member for the types
     */
    @Nullable
    public static RigUnitInfo resolve(String id, List<RigType<?>> types) {
        RigUnitInfo unit = UNITS.get(id);
        if (unit != null) {
            return unit;
        }
        RigUnitFactory factory = FACTORIES.get(id);
        if (factory == null) {
            return null;
        }
        if (types.size() != factory.typeParameters()) {
            throw new IllegalArgumentException(
                    id + " is used with " + factory.typeParameters() + " type(s), not " + types.size());
        }
        StringBuilder key = new StringBuilder(id);
        for (RigType<?> type : types) {
            key.append('<').append(type.id()).append('>');
        }
        return INSTANCES.computeIfAbsent(key.toString(), k -> factory.instantiate(types));
    }

    public static Collection<RigUnitInfo> all() {
        return List.copyOf(UNITS.values());
    }

    public static Collection<RigUnitFactory> factories() {
        return List.copyOf(FACTORIES.values());
    }

    /** One node as a table declares it. */
    private static final class Declared implements RigUnitTable.Unit {
        private final RigUnitInfo.Builder builder;
        private final String id;
        private final Class<?> owner;

        Declared(String id, Class<?> owner) {
            this.builder = RigUnitInfo.builder(id);
            this.id = id;
            this.owner = owner;
        }

        private RigType<?> type(String pin, Class<?> valueClass, @Nullable Class<?> elementOf) {
            RigType<?> type = RigType.forClass(elementOf != null ? elementOf : valueClass);
            if (type == null) {
                throw new IllegalStateException(owner.getName() + ": " + id + "'s pin " + pin + " is of "
                        + (elementOf != null ? elementOf : valueClass).getName()
                        + ", which is no rig type: register one for it before the class's nodes");
            }
            if (elementOf == null
                    && type.lane() != RigType.Lane.OBJECT
                    && !valueClass.isPrimitive()
                    && !valueClass.isEnum()) {
                // The build wrote this pin's argument as an object out of the object lane, and the type keeps its
                // values among the numbers: a Float where a float was meant. The build refuses that itself; this is
                // for a table written by anything else.
                throw new IllegalStateException(owner.getName() + ": " + id + "'s pin " + pin + " is a "
                        + valueClass.getSimpleName() + ", which a node takes as the number it is, unboxed");
            }
            return elementOf != null ? RigType.arrayOf(type) : type;
        }

        @Override
        public RigUnitTable.Unit name(String name) {
            builder.name(name);
            return this;
        }

        @Override
        public RigUnitTable.Unit category(String category) {
            builder.category(category);
            return this;
        }

        @Override
        public RigUnitTable.Unit keywords(String keywords) {
            builder.keywords(keywords);
            return this;
        }

        @Override
        public RigUnitTable.Unit doc(String doc) {
            builder.doc(doc);
            return this;
        }

        @Override
        public RigUnitTable.Unit pure() {
            builder.pure();
            return this;
        }

        @Override
        public RigUnitTable.Unit varying() {
            builder.varying();
            return this;
        }

        @Override
        public RigUnitTable.Unit deprecated() {
            builder.deprecated();
            return this;
        }

        @Override
        public RigUnitTable.Unit context(Class<?> contextClass) {
            builder.context(contextClass);
            return this;
        }

        @Override
        public RigUnitTable.Unit in(
                String pin, Class<?> valueClass, Class<?> elementOf, String defaultText, boolean constant, String doc) {
            builder.in(pin, type(pin, valueClass, elementOf), defaultText, constant, doc);
            return this;
        }

        @Override
        public RigUnitTable.Unit choices(String set) {
            builder.choices(set);
            return this;
        }

        @Override
        public RigUnitTable.Unit out(String pin, Class<?> valueClass, Class<?> elementOf, String doc) {
            RigType<?> type = type(pin, valueClass, elementOf);
            if (type.lane() == RigType.Lane.OBJECT && type.isImmutable()) {
                throw new IllegalStateException(owner.getName() + ": " + id + " has an @Out " + type + " called "
                        + pin + ", which is not an object it can write into: return it, or take a ValueRef<"
                        + valueClass.getSimpleName() + ">");
            }
            builder.out(pin, type, doc);
            return this;
        }

        @Override
        public RigUnitTable.Unit result(String pin, Class<?> valueClass, String doc) {
            RigType<?> type = type(pin, valueClass, null);
            if (type.lane() == RigType.Lane.OBJECT && !type.isImmutable()) {
                throw new IllegalStateException(owner.getName() + ": " + id + " returns a " + type
                        + ", which would be a new object every run: write it into an @Out parameter instead");
            }
            builder.out(pin, type, doc);
            return this;
        }

        @Override
        public RigUnitTable.Unit inOut(String pin, Class<?> valueClass, Class<?> elementOf, String doc) {
            builder.inOut(pin, type(pin, valueClass, elementOf), doc);
            return this;
        }

        @Override
        public RigUnitTable.Unit state(String pin, Supplier<?> factory) {
            builder.state(pin, factory);
            return this;
        }

        @Override
        public RigUnitTable.Unit op(RigOp op) {
            builder.op(op);
            return this;
        }

        @Override
        public void end() {
            register(builder.build());
        }
    }
}
