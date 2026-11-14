package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A built-in provider whose entries are a registry's, kept in step with it.
 *
 * <p>Not just {@code buildBuiltin}, which runs once, in the {@code ResourceInstance} constructor: right for a registry
 * that is full before anything can look at it (the built-in input actions are code), wrong for the gameplay
 * registries, which a mod fills during loading and anything can add to afterwards ({@code /entitystudio_example
 * java_gas} registers three effects and an ability from a command, long after the editor's library was built).
 * Those would have been in the game and silently missing from the panel.
 *
 * <p>So it re-derives on {@code checkAndUpdateResourceProvider}, the hook a file provider rescans its folder in,
 * called on the throttled refresh {@code AssetLookup} does before every lookup and listing. Nothing has to remember
 * to announce a registration.
 *
 * <p>Only additions and removals rebuild anything (or a {@code version} change, see the second constructor). The
 * comparison is over the id set, not the values: a registered def is immutable and shared, and rebuilding the
 * entries on every refresh would hand the browser a new object several times a second, and that identity is what
 * decides whether an editor thinks an asset has changed under it.
 */
public class RegistryBuiltinProvider<T> extends BuiltinResourceProvider<T> {

    private final Supplier<Map<String, T>> entries;
    private final Supplier<?> version;
    /** The ids last published, so that "nothing changed" costs one set comparison. */
    private Set<String> published = Set.of();

    @Nullable
    private Object publishedVersion;

    public RegistryBuiltinProvider(String name, ResourceInstance<T> instance, Supplier<Map<String, T>> entries) {
        this(name, instance, entries, () -> null);
    }

    /**
     * As above, and published again, whole, whenever {@code version} answers something unequal to what it answered
     * last: for entries whose ids stay put while their contents move (the one table of everything Java declared,
     * which a mod adds to at any point).
     */
    public RegistryBuiltinProvider(
            String name, ResourceInstance<T> instance, Supplier<Map<String, T>> entries, Supplier<?> version) {
        super(name, instance);
        this.entries = entries;
        this.version = version;
        this.publishedVersion = version.get();
        sync();
    }

    @Override
    public boolean checkAndUpdateResourceProvider() {
        return sync();
    }

    /** @return whether anything moved */
    private boolean sync() {
        Object nowVersion = version.get();
        if (!Objects.equals(nowVersion, publishedVersion)) {
            publishedVersion = nowVersion;
            for (String stale : published) {
                removeResource(createSubPath(stale));
            }
            published = Set.of();
        }
        Map<String, T> now = entries.get();
        if (now.keySet().equals(published)) {
            return false;
        }
        for (String gone : published) {
            if (!now.containsKey(gone)) {
                removeResource(createSubPath(gone));
            }
        }
        for (var entry : now.entrySet()) {
            if (!published.contains(entry.getKey()) && entry.getValue() != null) {
                addResource(entry.getKey(), entry.getValue());
            }
        }
        published = new LinkedHashMap<>(now).keySet();
        return true;
    }
}
