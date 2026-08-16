package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * The process-wide {@link AnimBindingCache} — one binding per (blueprint, skeleton) pair, shared by
 * every entity using it (design doc 16 §3.1).
 *
 * <p>It lives here rather than beside the entity renderer because after design doc 17 the thing
 * that needs a binding is a <i>component</i>, not an entity: the same
 * {@code AnimationBlueprintComponent} drives the editor's preview and a thousand mobs, and it is
 * that sharing — not the entity — that keeps a crowd from paying for a thousand compiles.
 */
public final class SharedBindings {

    private static final AnimBindingCache CACHE = new AnimBindingCache();
    /** The IR each cached pair was built from, so a re-save is noticed once rather than N times. */
    private static final java.util.Map<String, Object> BUILT_FROM = new java.util.HashMap<>();

    private SharedBindings() {
    }

    @Nullable
    public static AnimGraphBinding get(String blueprintRef, String skeletonRef,
                                       Supplier<@Nullable AnimGraphBinding> builder) {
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
        if (BUILT_FROM.get(key) == source) {
            return false;
        }
        BUILT_FROM.put(key, source);
        CACHE.invalidate(blueprintRef, skeletonRef);
        return true;
    }

    public static void invalidateAll() {
        CACHE.invalidateAll();
        BUILT_FROM.clear();
    }

    public static int size() {
        return CACHE.size();
    }
}
