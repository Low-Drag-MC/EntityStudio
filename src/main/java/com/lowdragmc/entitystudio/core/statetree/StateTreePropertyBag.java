package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>A bag of named, typed values made in the editor</b> — Unreal's {@code FInstancedPropertyBag}: a tree's global parameters,
 * a state's parameters, and the instance data of a node whose properties are not a Java class's
 * ({@link StateTreeNodeBase#getInstanceDataBag}). Each property has an id that stays through renames and new types (Unreal's
 * {@code FPropertyBagPropertyDesc::ID}, which a binding path's segment keeps as its {@code PropertyGuid}), a name, a
 * {@link StateTreePropertyType}, a {@link StateTreeProperty.Usage} and a value. Copied by value, as a struct.
 */
public final class StateTreePropertyBag {

    private LinkedHashMap<String, Entry> properties = new LinkedHashMap<>();
    /**
     * The bag whose values this one's are wherever an author has not changed them — a node's data, its node's layout as it
     * last {@linkplain #reconcile followed} it — as Unreal's Blueprint node object's archetype is its class's default
     * object: what a file keeps of this bag is what differs from it ({@link #changed}), and a value still at it takes the
     * new one when the layout changes. Kept by a copy, not saved; null for a bag that follows nothing.
     */
    @Nullable
    private StateTreePropertyBag archetype;
    /**
     * What the node whose instance data this is keeps with it while it runs — a node written as a graph, its running graph,
     * as Unreal's Blueprint node instance object holds its own state beside its properties — so it goes when the data does.
     * Neither copied nor saved.
     */
    @Nullable
    private Attachment attachment;

    /** What a node keeps with its instance data while it runs — see {@link #attachment()}. */
    public interface Attachment {
        /**
         * The tree has dropped the data — a state's as the state is no longer selected, a frame's as it goes, a global
         * node's as a transition to another root gives the globals the tree's defaults again, and all of it as the tree
         * stops or finishes: what the node still holds goes now, as Unreal's object in it is garbage. May come more than
         * once, and after the node's own calls have let go of what they could.
         */
        void dropped();
    }

    /** One property. */
    public static final class Entry {
        private final UUID id;
        private final String name;
        private final StateTreePropertyType type;
        private final StateTreeProperty.Usage usage;
        @Nullable
        private Object value;
        @Nullable
        private final Object unread;

        Entry(UUID id, String name, StateTreePropertyType type, StateTreeProperty.Usage usage, @Nullable Object value,
              @Nullable Object unread) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.usage = usage;
            this.value = value;
            this.unread = unread;
        }

        /**
         * What a file said of this property when this build could not read it — its class is not here (a mod missing) — or
         * null: the reader's own form, which its writer puts back as it was. Such a property is an {@code Object} with no
         * value meanwhile.
         */
        @Nullable
        public Object unread() {
            return unread;
        }

        public UUID id() {
            return id;
        }

        public String name() {
            return name;
        }

        public StateTreePropertyType type() {
            return type;
        }

        /** What it is for as far as bindings go; a parameter bag's are all {@link StateTreeProperty.Usage#PARAMETER}. */
        public StateTreeProperty.Usage usage() {
            return usage;
        }

        @Nullable
        public Object value() {
            return value;
        }
    }

    /** Adds (or replaces) a property, its value the type's default: a new property gets a new id, a replaced one keeps its. */
    public StateTreePropertyBag add(String name, StateTreePropertyType type) {
        Entry old = properties.get(name);
        return add(old != null ? old.id : UUID.randomUUID(), name, type);
    }

    public StateTreePropertyBag add(String name, Class<?> type) {
        return add(name, StateTreePropertyType.of(type));
    }

    /** {@link #add(String, StateTreePropertyType)} with the id it is to have — one read from a file. */
    public StateTreePropertyBag add(UUID id, String name, StateTreePropertyType type) {
        return add(id, name, type, StateTreeProperty.Usage.PARAMETER);
    }

    /** {@link #add(UUID, String, StateTreePropertyType)} for a node's property of that usage. */
    public StateTreePropertyBag add(UUID id, String name, StateTreePropertyType type, StateTreeProperty.Usage usage) {
        properties.put(name, new Entry(id, name, type, usage, type.defaultValue(), null));
        return this;
    }

    /** A property a file has that this build cannot read: an {@code Object} with no value and its {@link Entry#unread}. */
    public StateTreePropertyBag addUnread(UUID id, String name, Object unread) {
        properties.put(name, new Entry(id, name, StateTreePropertyType.of(Object.class), StateTreeProperty.Usage.PARAMETER,
                null, unread));
        return this;
    }

    public boolean has(String name) {
        return properties.containsKey(name);
    }

    @Nullable
    public Entry entry(String name) {
        return properties.get(name);
    }

    /** The property with this id, whatever it is called now. */
    @Nullable
    public Entry entry(UUID id) {
        for (Entry entry : properties.values()) {
            if (entry.id.equals(id)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * The property a binding path's segment names: the one with its id — through renames, and two that swapped names —
     * else the one with its name (a path made in another tree, or before it knew the id). Unreal looks by name first and by
     * id only when the name is gone ({@code PropertyBindingPath.cpp:345-360}), which a swap fools.
     */
    @Nullable
    public Entry entryFor(String name, @Nullable UUID id) {
        Entry byId = id == null ? null : entry(id);
        return byId != null ? byId : properties.get(name);
    }

    @Nullable
    public StateTreePropertyType typeOf(String name) {
        Entry entry = properties.get(name);
        return entry == null ? null : entry.type;
    }

    @Nullable
    public Object get(String name) {
        Entry entry = properties.get(name);
        return entry == null ? null : entry.value;
    }

    /** Sets a value; false when there is no such property. */
    public boolean set(String name, @Nullable Object value) {
        Entry entry = properties.get(name);
        if (entry == null) {
            return false;
        }
        entry.value = value;
        return true;
    }

    public void remove(String name) {
        properties.remove(name);
    }

    public void clear() {
        properties.clear();
    }

    /**
     * A new name for a property — its id, place, type and value kept. False when it has no such property or another has the
     * new name already.
     */
    public boolean rename(String name, String newName) {
        Entry entry = properties.get(name);
        if (entry == null || (!name.equals(newName) && properties.containsKey(newName))) {
            return false;
        }
        replace(name, new Entry(entry.id, newName, entry.type, entry.usage, entry.value, entry.unread));
        return true;
    }

    /** A new type for a property, its value {@code value} — its id and place kept. False when it has no such property. */
    public boolean retype(String name, StateTreePropertyType type, @Nullable Object value) {
        Entry entry = properties.get(name);
        if (entry == null) {
            return false;
        }
        replace(name, new Entry(entry.id, name, type, entry.usage, value, null));
        return true;
    }

    /**
     * A property moved {@code delta} places — Unreal's Move Up / Down: swapped with the one at the place it goes to, kept
     * within the bag. False when it has no such property or it does not move.
     */
    public boolean move(String name, int delta) {
        List<Entry> order = new ArrayList<>(properties.values());
        int from = order.indexOf(properties.get(name));
        if (from < 0) {
            return false;
        }
        int to = Math.max(0, Math.min(order.size() - 1, from + delta));
        if (to == from) {
            return false;
        }
        Collections.swap(order, from, to);
        LinkedHashMap<String, Entry> moved = new LinkedHashMap<>();
        for (Entry entry : order) {
            moved.put(entry.name, entry);
        }
        properties = moved;
        return true;
    }

    private void replace(String name, Entry with) {
        LinkedHashMap<String, Entry> replaced = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> entry : properties.entrySet()) {
            if (entry.getKey().equals(name)) {
                replaced.put(with.name, with);
            } else {
                replaced.put(entry.getKey(), entry.getValue());
            }
        }
        properties = replaced;
    }

    public List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(properties.values()));
    }

    public int size() {
        return properties.size();
    }

    /**
     * This bag made {@code defaults}' — its properties, in its order, under its ids, names, types and usages — each value its
     * own where {@code overrides} lists the property and the value carries over ({@link #carried}), else the default's:
     * Unreal's {@code MigrateToNewBagInstanceWithOverrides}, by which a Linked state's parameters follow its subtree's.
     */
    public void migrateWithOverrides(StateTreePropertyBag defaults, List<UUID> overrides) {
        LinkedHashMap<String, Entry> made = new LinkedHashMap<>();
        for (Entry wanted : defaults.properties.values()) {
            Entry had = overrides.contains(wanted.id) ? entry(wanted.id) : null;
            Object value = had == null || had.unread != null ? NOT_CARRIED : carried(had, wanted.type);
            if (value == NOT_CARRIED) {
                value = StateTreeStructs.copyValue(wanted.value);
            }
            made.put(wanted.name, new Entry(wanted.id, wanted.name, wanted.type, wanted.usage, value, null));
        }
        properties = made;
    }

    /** What {@link #carried} gives for a value that does not carry over. */
    private static final Object NOT_CARRIED = new Object();

    /**
     * {@code had}'s value as a property of type {@code wanted} — Unreal's {@code CopyMatchingValues}
     * ({@code PropertyBag.cpp:1158-1240}): as it is when the types are compatible — the same, or an object that is the wanted
     * class; converted between two numbers, a bool counted as one — to a float through a double, else through a 64-bit
     * integer, a float cut towards zero and a bool true for anything but 0; else {@link #NOT_CARRIED}.
     */
    private static Object carried(Entry had, StateTreePropertyType wanted) {
        StateTreePropertyType was = had.type;
        if (was.container() == wanted.container() && compatible(was.container() == StateTreePropertyType.Container.NONE
                ? was.type() : was.elementType(), wanted.container() == StateTreePropertyType.Container.NONE
                ? wanted.type() : wanted.elementType())) {
            return had.value;
        }
        if (was.isContainer() || wanted.isContainer()) {
            return NOT_CARRIED;
        }
        if (isNumber(was.type()) && isNumber(wanted.type()) && had.value != null) {
            return convertNumber(had.value, StateTreeStructs.box(wanted.type()));
        }
        return NOT_CARRIED;
    }

    /** Unreal's {@code CompatibleType} for one value: the same type, or an object reference the wanted class can hold. */
    private static boolean compatible(@Nullable Class<?> was, @Nullable Class<?> wanted) {
        if (was == null || wanted == null) {
            return was == wanted;
        }
        if (StateTreeStructs.box(was) == StateTreeStructs.box(wanted)) {
            return true;
        }
        return StateTreeStructs.isObjectReference(was) && StateTreeStructs.isObjectReference(wanted)
                && wanted.isAssignableFrom(was);
    }

    /** Unreal's {@code IsNumericType}: a bool or a number. */
    private static boolean isNumber(Class<?> type) {
        Class<?> boxed = StateTreeStructs.box(type);
        return boxed == Boolean.class || boxed == Byte.class || boxed == Short.class || boxed == Integer.class
                || boxed == Long.class || boxed == Float.class || boxed == Double.class;
    }

    /** {@code value}, a bool or a number, as a {@code target} — see {@link #carried}. */
    private static Object convertNumber(Object value, Class<?> target) {
        if (target == Float.class || target == Double.class) {
            double d = value instanceof Boolean b ? (b ? 1 : 0) : ((Number) value).doubleValue();
            return target == Float.class ? (Object) (float) d : (Object) d;
        }
        long l = value instanceof Boolean b ? (b ? 1 : 0)
                : value instanceof Float || value instanceof Double ? (long) ((Number) value).doubleValue()
                : ((Number) value).longValue();
        if (target == Boolean.class) {
            return l != 0;
        }
        if (target == Byte.class) {
            return (byte) l;
        }
        if (target == Short.class) {
            return (short) l;
        }
        return target == Integer.class ? (Object) (int) l : (Object) l;
    }

    /**
     * The same struct, as Unreal's property bags are one struct when they have the same properties — ids included
     * ({@code StructUtils.cpp:52-82}): {@link #sameLayout} and the same ids, in order.
     */
    public boolean sameStruct(StateTreePropertyBag other) {
        return sameLayout(other) && sameIds(other);
    }

    /** Same names, types and usages, in order — Unreal's "same struct" for property bags, but for the ids. */
    public boolean sameLayout(StateTreePropertyBag other) {
        if (other.properties.size() != properties.size()) {
            return false;
        }
        var a = properties.values().iterator();
        var b = other.properties.values().iterator();
        while (a.hasNext()) {
            Entry ea = a.next();
            Entry eb = b.next();
            if (!ea.name.equals(eb.name) || !ea.type.equals(eb.type) || ea.usage != eb.usage) {
                return false;
            }
        }
        return true;
    }

    /**
     * This bag made {@code layout}'s — its properties, in its order, under its names, types and usages — each value kept
     * from the property it was before when the type is the same, else the layout's: Unreal's instance object made again for
     * a node's class that changed, the values it can take carried over ({@code StateTreeEditorNodeUtils.cpp:612-655}). The
     * property it was is the one with the same id — so a rename keeps the value — else, for one taken away and made again,
     * the one with the same name, as Unreal's matches a Blueprint's properties by name; that one is the property a binding
     * path finds too ({@link #entryFor}).
     *
     * <p>A value still at the {@link #archetype} it followed is no author's: it takes the layout's — a new default reaches
     * it, as Unreal's reinstancing copies a node object's properties only where they differ from its old class default
     * ({@code KismetReinstanceUtilities.cpp:3332}, {@code bDoDelta}). The layout is the archetype from then on.
     */
    public void reconcile(StateTreePropertyBag layout) {
        StateTreePropertyBag was = archetype;
        archetype = layout;
        if (sameLayout(layout) && sameIds(layout) && (was == null || was == layout || sameValues(was, layout))) {
            return;
        }
        LinkedHashMap<String, Entry> made = new LinkedHashMap<>();
        for (Entry wanted : layout.properties.values()) {
            Entry had = entry(wanted.id);
            if (had == null) {
                Entry named = properties.get(wanted.name);
                had = named != null && layout.entry(named.id) == null ? named : null;
            }
            Object value = had != null && had.unread == null && had.type.equals(wanted.type) && !at(had, was) ? had.value
                    : StateTreeStructs.copyValue(wanted.value);
            made.put(wanted.name, new Entry(wanted.id, wanted.name, wanted.type, wanted.usage, value, null));
        }
        properties = made;
    }

    private boolean sameIds(StateTreePropertyBag other) {
        var a = properties.values().iterator();
        var b = other.properties.values().iterator();
        while (a.hasNext() && b.hasNext()) {
            if (!a.next().id.equals(b.next().id)) {
                return false;
            }
        }
        return true;
    }

    /** Whether every property of one has the other's value — the same layout taken as given. */
    private static boolean sameValues(StateTreePropertyBag a, StateTreePropertyBag b) {
        for (Entry entry : a.properties.values()) {
            Entry other = b.entry(entry.id);
            if (other == null || !StateTreeStructs.valueEquals(entry.value, other.value)) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code entry} has the value {@code archetype} gives it — its property there by id, of its type. */
    private static boolean at(Entry entry, @Nullable StateTreePropertyBag archetype) {
        Entry base = archetype == null || entry.unread != null ? null : archetype.entry(entry.id);
        return base != null && base.type.equals(entry.type) && StateTreeStructs.valueEquals(entry.value, base.value);
    }

    /**
     * The properties not at the {@link #archetype}'s values — what Unreal saves of an object, its difference from its
     * archetype, so a file leaves the rest to the defaults as they are when it is read. Every one for a bag that follows
     * nothing.
     */
    public List<Entry> changed() {
        List<Entry> changed = new ArrayList<>();
        for (Entry entry : properties.values()) {
            if (!at(entry, archetype)) {
                changed.add(entry);
            }
        }
        return Collections.unmodifiableList(changed);
    }

    /** A deep copy — the ids kept, each value copied by {@link StateTreeStructs#copyValue}, following what this one does. */
    public StateTreePropertyBag copy() {
        StateTreePropertyBag copy = new StateTreePropertyBag();
        for (Entry e : properties.values()) {
            copy.properties.put(e.name, new Entry(e.id, e.name, e.type, e.usage, StateTreeStructs.copyValue(e.value),
                    e.unread));
        }
        copy.archetype = archetype;
        return copy;
    }

    /**
     * A new bag of this one's properties at its values, following them — Unreal's new object of a class, its archetype the
     * class default object: what a new node's data starts as, from its layout.
     */
    public StateTreePropertyBag newInstance() {
        StateTreePropertyBag instance = copy();
        instance.archetype = this;
        return instance;
    }

    /** What its node keeps with it while it runs — see the field — or null. */
    @Nullable
    public Attachment attachment() {
        return attachment;
    }

    public void setAttachment(@Nullable Attachment attachment) {
        this.attachment = attachment;
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("{");
        for (Entry entry : properties.values()) {
            if (text.length() > 1) {
                text.append(", ");
            }
            text.append(entry.name).append('=').append(entry.value);
        }
        return text.append('}').toString();
    }
}
