package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A built-in provider whose entries are a registry's, kept in step with it on every
 * {@code checkAndUpdateResourceProvider}: {@code buildBuiltin} runs once, and a registry keeps growing after the
 * editor's library is built ({@code /es example java_gas} registers from a command).
 *
 * <p>An entry's value is made the first time it is read, not when its id is listed: the folder is built at client
 * setup, and making every value there decoded the built-in player's hundred clips on every client, editor or not. An
 * id whose value turns out to be nothing is listed until then, and dropped by the next update.
 *
 * <p>Made once per id: a registered value is shared, and a new object on every refresh would tell an open editor its
 * asset changed under it.
 *
 * <p>Read from searches and preloads off the render thread, so the listing is a snapshot replaced whole after each
 * change, and values are made under the provider's lock.
 */
public class RegistryBuiltinProvider<T> extends BuiltinResourceProvider<T> {

    /** What {@link #made} holds for an id that has nothing to list. */
    private static final Object NOTHING = new Object();

    private final Supplier<? extends Collection<String>> ids;
    private final Function<String, T> valueOf;
    private final Supplier<?> version;
    /** The ids the last sync looked at: the listing is made again only once this changes. */
    private Set<String> seen = Set.of();

    @Nullable
    private Object publishedVersion;

    private volatile Set<IResourcePath> listed = Set.of();
    /** Each read id's value, or {@link #NOTHING}. */
    private final Map<IResourcePath, Object> made = new ConcurrentHashMap<>();
    /** A read found an id with nothing to list: the next sync drops it. */
    private volatile boolean foundNothing;

    /** @param valueOf what is listed for an id, or null to list nothing for it */
    public RegistryBuiltinProvider(
            String name,
            ResourceInstance<T> instance,
            Supplier<? extends Collection<String>> ids,
            Function<String, T> valueOf) {
        this(name, instance, ids, valueOf, () -> null);
    }

    /**
     * As above, and every value made again, when next read, whenever {@code version} answers something unequal to its
     * last answer: for entries whose ids stay put while their contents move.
     */
    public RegistryBuiltinProvider(
            String name,
            ResourceInstance<T> instance,
            Supplier<? extends Collection<String>> ids,
            Function<String, T> valueOf,
            Supplier<?> version) {
        super(name, instance);
        this.ids = ids;
        this.valueOf = valueOf;
        this.version = version;
        this.publishedVersion = version.get();
        sync();
    }

    @Override
    public boolean checkAndUpdateResourceProvider() {
        return sync();
    }

    /** @return whether anything moved */
    private synchronized boolean sync() {
        boolean moved = false;
        boolean relist = false;
        Object nowVersion = version.get();
        if (!Objects.equals(nowVersion, publishedVersion)) {
            publishedVersion = nowVersion;
            for (IResourcePath path : made.keySet()) {
                forget(getResourceName(path));
            }
            made.clear();
            moved = !listed.isEmpty();
            relist = true;
        }
        Collection<String> now = ids.get();
        if (relist || now.size() != seen.size() || !seen.containsAll(now)) {
            // an id that had nothing to list is asked again once the ids change
            made.values().removeIf(value -> value == NOTHING);
            Set<IResourcePath> nowListed = new LinkedHashSet<>();
            for (String id : now) {
                nowListed.add(createSubPath(id));
            }
            for (IResourcePath gone : listed) {
                if (!nowListed.contains(gone) && made.remove(gone) != null) {
                    forget(getResourceName(gone));
                }
            }
            moved |= !nowListed.equals(listed);
            listed = Collections.unmodifiableSet(nowListed);
            seen = Set.copyOf(now);
            foundNothing = false;
        } else if (foundNothing) {
            foundNothing = false;
            Set<IResourcePath> kept = new LinkedHashSet<>(listed);
            moved |= kept.removeIf(path -> made.get(path) == NOTHING);
            listed = Collections.unmodifiableSet(kept);
        }
        if (moved) {
            // as addResource and removeResource would: the library caches what a path read, and a value made again or
            // gone must not be handed out from there (a stand-in page made for the last language, say)
            resourceInstance.clearCache();
        }
        return moved;
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private T value(IResourcePath path) {
        if (!listed.contains(path)) {
            return null;
        }
        Object value = made.get(path);
        if (value == null) {
            value = make(path);
        }
        return value == NOTHING ? null : (T) value;
    }

    private synchronized Object make(IResourcePath path) {
        Object value = made.get(path);
        if (value != null) {
            return value;
        }
        String id = getResourceName(path);
        T madeValue;
        try {
            madeValue = valueOf.apply(id);
        } catch (RuntimeException e) {
            // one entry that cannot be listed must not take the panel, or whoever read it, down with it
            EntityStudio.LOGGER.warn("[es] '{}' could not be listed in the {} folder", id, name, e);
            madeValue = null;
        }
        value = madeValue == null ? NOTHING : madeValue;
        if (value == NOTHING) {
            foundNothing = true;
        }
        made.put(path, value);
        return value;
    }

    @Override
    public boolean hasResource(IResourcePath path) {
        return listed.contains(path) && made.get(path) != NOTHING;
    }

    @Override
    public T getResource(IResourcePath path) {
        return value(path);
    }

    @Override
    @SuppressWarnings("unchecked")
    public T getLoadedResource(IResourcePath path) {
        Object value = listed.contains(path) ? made.get(path) : null;
        return value == null || value == NOTHING ? null : (T) value;
    }

    /** The listed ids; each value made only when the entry's value is read. */
    @Override
    public @NotNull Iterator<Map.Entry<IResourcePath, T>> iterator() {
        return listed.stream()
                .filter(path -> made.get(path) != NOTHING)
                .map(path -> (Map.Entry<IResourcePath, T>) new Entry(path))
                .iterator();
    }

    /**
     * An id is no longer listed, or its value is to be made again: what a subclass kept about it can go. Reached from
     * the constructor too, so a subclass keeps what it keeps where {@code valueOf} can reach it before its own fields
     * are set.
     */
    protected void forget(String id) {}

    private final class Entry implements Map.Entry<IResourcePath, T> {
        private final IResourcePath path;

        private Entry(IResourcePath path) {
            this.path = path;
        }

        @Override
        public IResourcePath getKey() {
            return path;
        }

        @Override
        public T getValue() {
            return value(path);
        }

        @Override
        public T setValue(T value) {
            throw new UnsupportedOperationException("a registered entry is not written to");
        }
    }
}
