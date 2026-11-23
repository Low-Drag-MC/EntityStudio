package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A built-in provider whose entries are a registry's, kept in step with it on every
 * {@code checkAndUpdateResourceProvider}: {@code buildBuiltin} runs once, and a registry keeps growing after the
 * editor's library is built ({@code /es example java_gas} registers from a command).
 *
 * <p>Only the entries for new ids are made: a registered value is shared, and a new object on every refresh would tell
 * an open editor its asset changed under it.
 *
 * <p>Read from searches and preloads off the render thread, so readers see a snapshot replaced whole after each change.
 */
public class RegistryBuiltinProvider<T> extends BuiltinResourceProvider<T> {

    private final Supplier<? extends Collection<String>> ids;
    private final Function<String, T> valueOf;
    private final Supplier<?> version;
    /** The ids the last sync looked at, listed or not: an id with nothing to list is asked again once this changes. */
    private Set<String> seen = Set.of();

    private Set<String> published = Set.of();

    @Nullable
    private Object publishedVersion;

    private volatile Map<IResourcePath, T> snapshot = Map.of();

    /** @param valueOf what is listed for an id, or null to list nothing for it */
    public RegistryBuiltinProvider(
            String name,
            ResourceInstance<T> instance,
            Supplier<? extends Collection<String>> ids,
            Function<String, T> valueOf) {
        this(name, instance, ids, valueOf, () -> null);
    }

    /**
     * As above, and listed again, whole, whenever {@code version} answers something unequal to its last answer: for
     * entries whose ids stay put while their contents move.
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
        Object nowVersion = version.get();
        if (!Objects.equals(nowVersion, publishedVersion)) {
            publishedVersion = nowVersion;
            for (String stale : published) {
                removeResource(createSubPath(stale));
                forget(stale);
            }
            moved = !published.isEmpty();
            published = Set.of();
            seen = Set.of();
        }
        Collection<String> now = ids.get();
        if (now.size() == seen.size() && seen.containsAll(now)) {
            return publish(moved);
        }
        Set<String> nowSet = Set.copyOf(now);
        for (String gone : published) {
            if (!nowSet.contains(gone)) {
                removeResource(createSubPath(gone));
                forget(gone);
                moved = true;
            }
        }
        Set<String> listed = new LinkedHashSet<>();
        for (String id : now) {
            if (published.contains(id)) {
                listed.add(id);
                continue;
            }
            T value = valueOf(id);
            if (value != null) {
                addResource(id, value);
                listed.add(id);
                moved = true;
            }
        }
        published = listed;
        seen = nowSet;
        return publish(moved);
    }

    @Nullable
    private T valueOf(String id) {
        try {
            return valueOf.apply(id);
        } catch (RuntimeException e) {
            // one entry that cannot be listed must not take the panel, or the game's loading, down with it
            EntityStudio.LOGGER.warn("[es] '{}' could not be listed in the {} folder", id, name, e);
            return null;
        }
    }

    private boolean publish(boolean moved) {
        if (moved) {
            snapshot = Collections.unmodifiableMap(new LinkedHashMap<>(contents));
        }
        return moved;
    }

    @Override
    public boolean hasResource(IResourcePath path) {
        return snapshot.containsKey(path);
    }

    @Override
    public T getResource(IResourcePath path) {
        return snapshot.get(path);
    }

    @Override
    public T getLoadedResource(IResourcePath path) {
        return snapshot.get(path);
    }

    @Override
    public @NotNull Iterator<Map.Entry<IResourcePath, T>> iterator() {
        return snapshot.entrySet().iterator();
    }

    /**
     * An id is no longer listed: what a subclass kept about it can go. Called from the constructor too, so a subclass
     * keeps what it keeps where {@code valueOf} can reach it before its own fields are set.
     */
    protected void forget(String id) {}
}
