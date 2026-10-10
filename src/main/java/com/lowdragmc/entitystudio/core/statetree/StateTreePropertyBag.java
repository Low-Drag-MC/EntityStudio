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
 * a state's parameters. Each property has an id that stays through renames and new types (Unreal's
 * {@code FPropertyBagPropertyDesc::ID}), a name, a {@link StateTreePropertyType} and a value; a binding path's first segment
 * is the property's name. Copied by value, as a struct.
 */
public final class StateTreePropertyBag {

    private LinkedHashMap<String, Entry> properties = new LinkedHashMap<>();

    /** One property. */
    public static final class Entry {
        private final UUID id;
        private final String name;
        private final StateTreePropertyType type;
        @Nullable
        private Object value;
        /** What a file said of it when this build could not read it (its class is not here) — written back as it was. */
        @Nullable
        private final Object unread;

        Entry(UUID id, String name, StateTreePropertyType type, @Nullable Object value) {
            this(id, name, type, value, null);
        }

        Entry(UUID id, String name, StateTreePropertyType type, @Nullable Object value, @Nullable Object unread) {
            this.id = id;
            this.name = name;
            this.type = type;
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
        properties.put(name, new Entry(id, name, type, type.defaultValue()));
        return this;
    }

    /**
     * A property a file has that this build cannot read — its class is not here — kept as an {@code Object} with no value,
     * and {@code unread} (the reader's own form of it) for the writer to put back ({@link Entry#unread}).
     */
    public StateTreePropertyBag addUnread(UUID id, String name, Object unread) {
        properties.put(name, new Entry(id, name, StateTreePropertyType.of(Object.class), null, unread));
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
        replace(name, new Entry(entry.id, newName, entry.type, entry.value, entry.unread));
        return true;
    }

    /** A new type for a property, its value {@code value} — its id and place kept. False when it has no such property. */
    public boolean retype(String name, StateTreePropertyType type, @Nullable Object value) {
        Entry entry = properties.get(name);
        if (entry == null) {
            return false;
        }
        replace(name, new Entry(entry.id, name, type, value));
        return true;
    }

    /**
     * A property moved {@code delta} places — Unreal's Move Up / Down: swapped with the one at the place it goes to, kept within
     * the bag. False when it has no such property or it does not move.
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

    /** Same names and types, in order — Unreal's "same struct" for property bags. */
    public boolean sameLayout(StateTreePropertyBag other) {
        if (other.properties.size() != properties.size()) {
            return false;
        }
        var a = properties.values().iterator();
        var b = other.properties.values().iterator();
        while (a.hasNext()) {
            Entry ea = a.next();
            Entry eb = b.next();
            if (!ea.name.equals(eb.name) || !ea.type.equals(eb.type)) {
                return false;
            }
        }
        return true;
    }

    /** A deep copy — the ids kept, the values copied by value where their type is a struct. */
    public StateTreePropertyBag copy() {
        StateTreePropertyBag copy = new StateTreePropertyBag();
        for (Entry e : properties.values()) {
            copy.properties.put(e.name, new Entry(e.id, e.name, e.type, StateTreeStructs.copyValue(e.value), e.unread));
        }
        return copy;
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
