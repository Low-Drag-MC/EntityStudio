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
 * Assets of any kind made in Java and registered under an id — a montage, a blend space, a state tree, a material a
 * mod builds in code — named by that id wherever a file would be named: a prefab's field, a node's pin, another asset.
 * The editor lists them in each kind's {@code registered} folder, read-only, beside the files.
 *
 * <pre>{@code
 * CodeAssets.register(ESAssetKinds.MONTAGE, ResourceLocation.fromNamespaceAndPath("mymod", "slash"), slash);
 * }</pre>
 *
 * <p>The general form of the registries some kinds have for what they add: {@code GameplayEffects.define} (the id is
 * the effect's own), {@code GameplayAbilities.define} (a factory, for per-cast state), {@code AttributeSets.define},
 * and, for what is code rather than a value of its kind, {@code BuiltInBlueprints}, {@code BuiltInMoveGraphs},
 * {@code UIProviders} and {@code Executions}. Those three effect-system kinds are refused here, so each has one
 * registry and a lookup through it finds everything. {@code BuiltInControlRigs} is this, typed.
 *
 * <p>Asked before any library ({@link ESAssets}): an id code relies on is not taken over by a file of that name. Both
 * spellings resolve — the bare id code writes, and {@link RegistryRefs#panelRef} the editor stores when the entry is
 * picked from the panel — and each is kept as a key, so a lookup made every frame allocates nothing.
 *
 * <p>A value is shared by every user and must not change once registered: callers tell an edit by identity.
 * Registering twice under one id keeps the first, so a class initialiser that runs twice changes nothing.
 */
public final class CodeAssets {

    /** One kind's registrations: each under both spellings, and the ids in registration order. */
    private static final class Registered {
        private final Map<String, Object> byRef = new ConcurrentHashMap<>();
        private final List<String> ids = new CopyOnWriteArrayList<>();
        private final List<String> view = Collections.unmodifiableList(ids);
    }

    private static final Map<ESAssetKind<?>, Registered> BY_KIND = new ConcurrentHashMap<>();

    /** The registrations as the source every library asks first. */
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
        // asked here, not held in a static set: this class is reached from ESAssets' initialiser, which the kinds'
        // own may be part of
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
            registered.byRef.put(RegistryRefs.panelRef(id), value);
            registered.ids.add(id);
            return value;
        }
    }

    /** {@link #register(ESAssetKind, String, Object)} under a resource location's id. */
    public static <T> T register(ESAssetKind<T> kind, ResourceLocation id, T value) {
        return register(kind, id.toString(), value);
    }

    /** What is registered for {@code ref}, in either spelling; null for a reference nothing here answers. */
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
