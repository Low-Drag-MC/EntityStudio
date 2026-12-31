package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Shares one {@link AnimGraphBinding} across every entity using the same (blueprint, skeleton) pair
 * (design doc 16 §3.1; the second key is the skeleton's reference, see {@link SharedBindings}).
 *
 * <p>A binding is expensive to build — it compiles the graph, resolves every clip, expands bone
 * masks into per-joint weight tables and triangulates every blend space — and none of that depends
 * on the entity. Per entity, a crowd would cost N compiles and N copies of every joint table.
 *
 * <p>Keyed by the asset references rather than the resolved objects, because that is what an
 * entity actually carries (doc 16 §4.3: entities replicate paths, never assets).
 *
 * <p>Not thread-safe; call from the side that owns the animators (the client render thread today).
 */
public final class AnimBindingCache {

    private record Key(String blueprintRef, String modelRef) {}

    private final Map<Key, AnimGraphBinding> bindings = new HashMap<>();
    /** Bindings {@linkplain #release released}: shared while an entity still plays one, built again once none does. */
    private final Map<Key, WeakReference<AnimGraphBinding>> released = new HashMap<>();
    /** Refs that failed to build, so a broken asset is not retried every frame. */
    private final Map<Key, String> failures = new HashMap<>();

    /**
     * The binding for this pair, building it once on first request.
     *
     * @param builder builds the binding; may return null when an asset does not resolve
     * @return the shared binding, or null when it could not be built (reason cached)
     */
    @Nullable
    public AnimGraphBinding get(String blueprintRef, String modelRef, Supplier<@Nullable AnimGraphBinding> builder) {
        AnimGraphBinding held = peek(blueprintRef, modelRef);
        if (held != null) {
            return held;
        }
        Key key = new Key(blueprintRef, modelRef);
        released.remove(key);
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

    /** The binding {@link #get} would hand out without building one; null when it would build. */
    @Nullable
    AnimGraphBinding peek(String blueprintRef, String modelRef) {
        Key key = new Key(blueprintRef, modelRef);
        AnimGraphBinding existing = bindings.get(key);
        if (existing != null) {
            return existing;
        }
        WeakReference<AnimGraphBinding> let = released.get(key);
        return let == null ? null : let.get();
    }

    /** Why the last build for this pair failed, or null if it never failed. */
    @Nullable
    public String failure(String blueprintRef, String modelRef) {
        return failures.get(new Key(blueprintRef, modelRef));
    }

    /** Drops everything — after a resource reload, or when the editor saves an asset. */
    public void invalidateAll() {
        bindings.clear();
        released.clear();
        failures.clear();
    }

    /** Drops one pair, so a re-saved asset is picked up without discarding every other binding. */
    public void invalidate(String blueprintRef, String modelRef) {
        Key key = new Key(blueprintRef, modelRef);
        bindings.remove(key);
        released.remove(key);
        failures.remove(key);
    }

    /**
     * Stops holding every binding of the blueprint (doc 66 §7.1): an entity playing one keeps it, and the next to ask
     * shares it while one does; once none does it goes, clips and all.
     */
    public void release(String blueprintRef) {
        bindings.entrySet().removeIf(entry -> {
            if (!entry.getKey().blueprintRef().equals(blueprintRef)) {
                return false;
            }
            released.put(entry.getKey(), new WeakReference<>(entry.getValue()));
            return true;
        });
    }

    /** Holds what {@link #release} let go of again, where it is still around. */
    public void keep(String blueprintRef) {
        released.entrySet().removeIf(entry -> {
            if (!entry.getKey().blueprintRef().equals(blueprintRef)) {
                return false;
            }
            AnimGraphBinding held = entry.getValue().get();
            if (held != null) {
                bindings.putIfAbsent(entry.getKey(), held);
            }
            return true;
        });
    }

    public int size() {
        return bindings.size();
    }
}
