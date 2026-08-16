package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Shares one {@link AnimGraphBinding} across every entity using the same (blueprint, model) pair
 * (design doc 16 §3.1).
 *
 * <p>A binding is expensive to build — it compiles the graph, resolves every clip, expands bone
 * masks into per-joint weight tables and triangulates every blend space — and none of that depends
 * on the entity. Building it per entity would make a crowd cost N compiles and N copies of every
 * joint table, for N identical results.
 *
 * <p>Keyed by the asset references rather than the resolved objects, because that is what an
 * entity actually carries (doc 16 §4.3: entities replicate paths, never assets).
 *
 * <p>Not thread-safe; call from the side that owns the animators (the client render thread today).
 */
public final class AnimBindingCache {

    private record Key(String blueprintRef, String modelRef) {
    }

    private final Map<Key, AnimGraphBinding> bindings = new HashMap<>();
    /** Refs that failed to build, so a broken asset is not retried every frame. */
    private final Map<Key, String> failures = new HashMap<>();

    /**
     * The binding for this pair, building it once on first request.
     *
     * @param builder builds the binding; may return null when an asset does not resolve
     * @return the shared binding, or null when it could not be built (reason cached)
     */
    @Nullable
    public AnimGraphBinding get(String blueprintRef, String modelRef,
                                Supplier<@Nullable AnimGraphBinding> builder) {
        Key key = new Key(blueprintRef, modelRef);
        AnimGraphBinding existing = bindings.get(key);
        if (existing != null) {
            return existing;
        }
        if (failures.containsKey(key)) {
            return null;
        }
        AnimGraphBinding built;
        try {
            built = builder.get();
        } catch (RuntimeException e) {
            failures.put(key, e.toString());
            return null;
        }
        if (built == null) {
            failures.put(key, "asset did not resolve");
            return null;
        }
        bindings.put(key, built);
        return built;
    }

    /** Why the last build for this pair failed, or null if it never failed. */
    @Nullable
    public String failure(String blueprintRef, String modelRef) {
        return failures.get(new Key(blueprintRef, modelRef));
    }

    /** Drops everything — after a resource reload, or when the editor saves an asset. */
    public void invalidateAll() {
        bindings.clear();
        failures.clear();
    }

    /** Drops one pair, so a re-saved asset is picked up without discarding every other binding. */
    public void invalidate(String blueprintRef, String modelRef) {
        Key key = new Key(blueprintRef, modelRef);
        bindings.remove(key);
        failures.remove(key);
    }

    public int size() {
        return bindings.size();
    }
}
