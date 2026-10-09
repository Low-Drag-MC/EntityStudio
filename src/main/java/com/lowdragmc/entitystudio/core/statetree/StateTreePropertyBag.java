package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>A bag of named, typed values made in the editor</b> — Unreal's {@code FInstancedPropertyBag}: a tree's global parameters,
 * a state's parameters. Each property has a name, a {@link StateTreePropertyType} and a value; a binding path's first
 * segment is the property's name. Copied by value, as a struct.
 */
public final class StateTreePropertyBag {

    private final LinkedHashMap<String, Entry> properties = new LinkedHashMap<>();

    /** One property. */
    public static final class Entry {
        private final String name;
        private final StateTreePropertyType type;
        @Nullable
        private Object value;

        Entry(String name, StateTreePropertyType type, @Nullable Object value) {
            this.name = name;
            this.type = type;
            this.value = value;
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

    /** Adds (or replaces) a property, its value the type's default. */
    public StateTreePropertyBag add(String name, StateTreePropertyType type) {
        properties.put(name, new Entry(name, type, type.defaultValue()));
        return this;
    }

    public StateTreePropertyBag add(String name, Class<?> type) {
        return add(name, StateTreePropertyType.of(type));
    }

    public boolean has(String name) {
        return properties.containsKey(name);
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

    /** A deep copy — the values copied by value where their type is a struct. */
    public StateTreePropertyBag copy() {
        StateTreePropertyBag copy = new StateTreePropertyBag();
        for (Map.Entry<String, Entry> entry : properties.entrySet()) {
            Entry e = entry.getValue();
            copy.properties.put(e.name, new Entry(e.name, e.type, StateTreeStructs.copyValue(e.value)));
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
