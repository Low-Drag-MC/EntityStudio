package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A built-in provider whose entries are a registry's, kept in step with it.
 *
 * <p>Not just {@code buildBuiltin}, which runs once, in the {@code ResourceInstance} constructor: wrong for registries a
 * mod fills during loading and anything can add to afterwards ({@code /es example java_gas} registers three effects
 * and an ability from a command, long after the editor's library was built). Those would have been in the game and
 * silently missing from the panel.
 *
 * <p>So it re-derives on {@code checkAndUpdateResourceProvider}, the hook a file provider rescans its folder in,
 * called on the throttled refresh {@code AssetLookup} does before every lookup and listing. Nothing has to remember
 * to announce a registration.
 *
 * <p>Only additions and removals make anything (or a {@code version} change, see the second constructor), and only
 * the entries for the ids that are new: a registered value is immutable and shared, and making the entries again on
 * every refresh would hand the browser a new object several times a second — and that identity is what decides
 * whether an editor thinks an asset has changed under it.
 */
public class RegistryBuiltinProvider<T> extends BuiltinResourceProvider<T> {

    private final Supplier<? extends Collection<String>> ids;
    private final Function<String, T> valueOf;
    private final Supplier<?> version;
    /** The ids last published, so that "nothing changed" costs one comparison. */
    private Set<String> published = Set.of();

    @Nullable
    private Object publishedVersion;

    /** @param valueOf what is listed for an id, or null to list nothing for it */
    public RegistryBuiltinProvider(
            String name,
            ResourceInstance<T> instance,
            Supplier<? extends Collection<String>> ids,
            Function<String, T> valueOf) {
        this(name, instance, ids, valueOf, () -> null);
    }

    /**
     * As above, and published again, whole, whenever {@code version} answers something unequal to what it answered
     * last: for entries whose ids stay put while their contents move (the one table of everything Java declared,
     * which a mod adds to at any point).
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
    private boolean sync() {
        Object nowVersion = version.get();
        if (!Objects.equals(nowVersion, publishedVersion)) {
            publishedVersion = nowVersion;
            for (String stale : published) {
                removeResource(createSubPath(stale));
                forget(stale);
            }
            published = Set.of();
        }
        Collection<String> now = ids.get();
        if (now.size() == published.size() && published.containsAll(now)) {
            return false;
        }
        boolean moved = false;
        Set<String> listed = new LinkedHashSet<>();
        for (String gone : published) {
            if (!now.contains(gone)) {
                removeResource(createSubPath(gone));
                forget(gone);
                moved = true;
            }
        }
        for (String id : now) {
            if (published.contains(id)) {
                listed.add(id);
                continue;
            }
            // an id with nothing to list yet is asked again on the next refresh, not dropped for good
            T value = valueOf.apply(id);
            if (value != null) {
                addResource(id, value);
                listed.add(id);
                moved = true;
            }
        }
        published = listed;
        return moved;
    }

    /**
     * An id is no longer listed: what a subclass kept about it can go. Called from the constructor too, as everything
     * here is, so a subclass keeps what it keeps where {@code valueOf} can reach it before its own fields are set.
     */
    protected void forget(String id) {}
}
