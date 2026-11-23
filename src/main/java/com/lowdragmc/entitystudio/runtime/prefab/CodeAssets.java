package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Assets of any kind made in Java and registered under an id, named by that id wherever a file would be named. The
 * editor lists them in each kind's {@code registered} folder, read-only.
 *
 * <pre>{@code
 * CodeAssets.register(ESAssetKinds.MONTAGE, ResourceLocation.fromNamespaceAndPath("mymod", "slash"), slash);
 * }</pre>
 *
 * <p>Effects, abilities and attribute sets are refused: they have registries of their own
 * ({@code GameplayEffects.define}, {@code GameplayAbilities.define}, {@code AttributeSets.define}), so a lookup
 * through one finds everything. Code that is not a value of its kind goes to {@code BuiltInBlueprints},
 * {@code BuiltInMoveGraphs}, {@code UIProviders} or {@code Executions}.
 *
 * <p>Asked before any library ({@link ESAssets}), so a file cannot take over an id code relies on. Both the bare id and
 * {@link RegistryRefs#pickerRef} are kept as keys, so a per-frame lookup allocates nothing.
 *
 * <p>A value is shared and must not change once registered: callers tell an edit by identity. Registering twice under
 * one id keeps the first.
 */
public final class CodeAssets {

    private static final class Registered {
        private final Map<String, Object> byRef = new ConcurrentHashMap<>();
        private final List<String> ids = new CopyOnWriteArrayList<>();
        private final List<String> view = Collections.unmodifiableList(ids);
    }

    private static final Map<ESAssetKind<?>, Registered> BY_KIND = new ConcurrentHashMap<>();

    public static final AssetSource SOURCE = new AssetSource() {
        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            return get(kind, ref);
        }

        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            return ids(kind);
        }
    };

    private CodeAssets() {}

    /**
     * Registers {@code value} as the {@code kind} asset called {@code id}.
     *
     * @return what is registered under {@code id} now: {@code value}, or the one registered first
     * @throws IllegalArgumentException for an empty id, a value that is not of the kind, or a kind with a registry
     *     of its own
     */
    public static <T> T register(ESAssetKind<T> kind, String id, T value) {
        if (id == null || id.isEmpty() || id.indexOf('(') >= 0 || id.indexOf(')') >= 0) {
            throw new IllegalArgumentException("a registered asset needs an id, without brackets: '" + id + "'");
        }
        // not a static set: this class is reached from ESAssets' initialiser, which ESAssetKinds' may be part of
        if (kind == ESAssetKinds.EFFECT || kind == ESAssetKinds.ABILITY || kind == ESAssetKinds.ATTRIBUTE_SET) {
            throw new IllegalArgumentException(kind + " is registered through its own registry, not here");
        }
        if (!kind.valueClass().isInstance(value)) {
            throw new IllegalArgumentException(
                    kind + " '" + id + "' is not a " + kind.valueClass().getSimpleName());
        }
        Registered registered = BY_KIND.computeIfAbsent(kind, k -> new Registered());
        synchronized (registered) {
            Object first = registered.byRef.putIfAbsent(id, value);
            if (first != null) {
                return kind.cast(first);
            }
            registered.byRef.put(RegistryRefs.pickerRef(id), value);
            registered.ids.add(id);
            return value;
        }
    }

    public static <T> T register(ESAssetKind<T> kind, ResourceLocation id, T value) {
        return register(kind, id.toString(), value);
    }

    /** Takes {@code id}'s registration away: whoever holds the value keeps it, and no lookup finds it any more. */
    public static void unregister(ESAssetKind<?> kind, String id) {
        Registered registered = BY_KIND.get(kind);
        if (registered == null) {
            return;
        }
        synchronized (registered) {
            if (registered.byRef.remove(id) != null) {
                registered.byRef.remove(RegistryRefs.pickerRef(id));
                registered.ids.remove(id);
            }
        }
    }

    /** What is registered for {@code ref}, bare id or picker spelling, or null. */
    @Nullable
    public static <T> T get(ESAssetKind<T> kind, @Nullable String ref) {
        Registered registered = ref == null ? null : BY_KIND.get(kind);
        return registered == null ? null : kind.cast(registered.byRef.get(ref));
    }

    /** Every id registered for {@code kind}, in registration order. */
    public static List<String> ids(ESAssetKind<?> kind) {
        Registered registered = BY_KIND.get(kind);
        return registered == null ? List.of() : registered.view;
    }
}
