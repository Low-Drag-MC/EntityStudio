package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The process-wide {@link AnimBindingCache} — one binding per (blueprint, skeleton) pair, shared by
 * every entity using it (design doc 16 §3.1).
 *
 * <p>Here rather than beside the entity renderer because the thing that needs a binding is a
 * component, not an entity (design doc 17): the same {@code AnimationBlueprintComponent} drives the
 * editor's preview and a thousand mobs, and that sharing is what keeps a crowd from paying for a
 * thousand compiles.
 */
public final class SharedBindings {

    private static final AnimBindingCache CACHE = new AnimBindingCache();
    /**
     * The IR each cached pair was built from, so a re-save is noticed once rather than N times. Held weakly: an unloaded
     * blueprint's IR is not kept by having been compared.
     */
    private static final Map<String, WeakReference<Object>> BUILT_FROM = new HashMap<>();

    private SharedBindings() {}

    /**
     * The pair's binding as built from {@code source}, building it when the cache has none that was.
     *
     * <p>A binding is of the blueprint it was built from, and a reference goes on naming the blueprint after it is
     * saved again. So whoever asks says what they would build from, and a binding built from anything else is dropped
     * first. Without that, only an entity already playing the blueprint ever found out it had changed (it compares
     * what it resolved with what the library holds now); an entity made after the save, or a preload done before it,
     * had nothing to compare and went on being handed the old binding for as long as the world was open.
     *
     * @param source what the builder builds from, compared by identity: the blueprint's compiled graph as the
     *               library holds it now, or the Java source
     */
    @Nullable
    public static AnimGraphBinding get(
            String blueprintRef, String skeletonRef, Object source, Supplier<@Nullable AnimGraphBinding> builder) {
        invalidateIfChanged(blueprintRef, skeletonRef, source);
        return CACHE.get(blueprintRef, skeletonRef, builder);
    }

    /**
     * Drops the pair only if it was built from something other than {@code source}.
     *
     * <p>Every entity in a crowd notices a re-saved blueprint independently and on the same frame.
     * If each of them invalidated unconditionally, each would throw away the binding the previous
     * one had just compiled — N compiles for one edit, at the worst possible moment. Recording what
     * the cached binding was built from turns that back into one.
     *
     * @return true when this call is the one that invalidated
     */
    public static boolean invalidateIfChanged(String blueprintRef, String skeletonRef, Object source) {
        String key = blueprintRef + "\u0000" + skeletonRef;
        WeakReference<Object> built = BUILT_FROM.get(key);
        if (built != null && built.get() == source) {
            return false;
        }
        BUILT_FROM.put(key, new WeakReference<>(source));
        CACHE.invalidate(blueprintRef, skeletonRef);
        return true;
    }

    public static void invalidateAll() {
        CACHE.invalidateAll();
        BUILT_FROM.clear();
    }

    /** @see AnimBindingCache#release */
    public static void release(String blueprintRef) {
        CACHE.release(blueprintRef);
    }

    /** @see AnimBindingCache#keep */
    public static void keep(String blueprintRef) {
        CACHE.keep(blueprintRef);
    }

    public static int size() {
        return CACHE.size();
    }
}
