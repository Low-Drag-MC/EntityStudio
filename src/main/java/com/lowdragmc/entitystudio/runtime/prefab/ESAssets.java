package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The assets one side can load, by {@link ESAssetKind kind} and reference.
 *
 * <p>One per side, because a single-player world is one process holding an integrated server and its
 * client, and the server deliberately loads less: {@linkplain ESAssetKind#isClientOnly client-only}
 * kinds never ({@link #forServer}). A tree carries its side's ({@link PrefabInstance#assets()}).
 *
 * <p>An asset comes from the first source that has it: the {@linkplain #registerSource registered}
 * ones, which every library asks first, then the library's own. Unresolved is not an error — a prefab
 * may name an asset this side does not have, and the caller degrades.
 */
public final class ESAssets {

    /** Built in code: present on every side, and never shadowed by a file of the same name. */
    private static volatile AssetSource[] registered = {BuiltinInputs.SOURCE, GameplayAssets.REGISTRIES};

    /** Nothing but the registered sources — a host with no library, and a tree nobody placed. */
    public static final ESAssets NONE = new ESAssets(List.of(), false);

    private static volatile ESAssets client = NONE;
    private static volatile ESAssets server = NONE;

    /** One derived value: what it was derived from, and against which generation. */
    private static final class Slot {
        @Nullable
        private WeakReference<Object> base;
        private int generation;
        @Nullable
        private Object value;

        boolean derivedFrom(Object base) {
            return this.base != null && this.base.get() == base;
        }

        boolean isFor(Object base, int generation) {
            return derivedFrom(base) && this.generation == generation;
        }
    }

    private final AssetSource[] sources;
    private final boolean stripsClientOnly;
    private final Map<ESAssetKind<?>, Map<String, Slot>> derived = new ConcurrentHashMap<>();

    private ESAssets(List<AssetSource> sources, boolean stripsClientOnly) {
        this.sources = sources.toArray(AssetSource[]::new);
        this.stripsClientOnly = stripsClientOnly;
    }

    /** A library asking these sources, in order, after the registered ones. */
    public static ESAssets of(AssetSource... sources) {
        return new ESAssets(List.of(sources), false);
    }

    /**
     * A server's library: the asset files and the prefab files, and no client-only kind from anywhere.
     * A dedicated server needs those files shipped to it; an id it cannot read degrades to an entity
     * with no tree, which is what a client without the asset does too.
     */
    public static ESAssets forServer() {
        return new ESAssets(List.of(new AssetFile.Source(kind -> true), new PrefabLoader.Cache()), true);
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Adds a source every library asks before its own, on both sides — assets an add-on builds in
     * code. Call it from common setup. Asked first, so it answers only references of its own shape.
     */
    public static synchronized void registerSource(AssetSource source) {
        AssetSource[] grown = Arrays.copyOf(registered, registered.length + 1);
        grown[registered.length] = source;
        registered = grown;
    }

    public static void installClient(@Nullable ESAssets assets) {
        client = assets == null ? NONE : assets;
    }

    public static void installServer(@Nullable ESAssets assets) {
        server = assets == null ? NONE : assets;
    }

    public static ESAssets client() {
        return client;
    }

    public static ESAssets server() {
        return server;
    }

    /** The library installed for one side. */
    public static ESAssets installed(boolean clientSide) {
        return clientSide ? client : server;
    }

    /**
     * The asset, or null when this side has none. A derived kind nobody hands over directly is derived
     * from its base here, once per base instance.
     */
    @Nullable
    public <T> T get(ESAssetKind<T> kind, @Nullable String ref) {
        if (ref == null || ref.isEmpty() || (stripsClientOnly && kind.isClientOnly())) {
            return null;
        }
        T found = find(registered, kind, ref);
        if (found == null) {
            found = find(sources, kind, ref);
        }
        return found != null || !kind.isDerived() ? found : derive(kind, ref);
    }

    /**
     * Every reference this side can load for {@code kind}, each once, from every source that can list what it holds
     * ({@link AssetSource#refs}) — for an asset found by something other than its reference. Nothing for a kind this
     * side does not load.
     */
    public List<String> refs(ESAssetKind<?> kind) {
        if (stripsClientOnly && kind.isClientOnly()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        for (AssetSource source : registered) {
            all.addAll(source.refs(kind));
        }
        for (AssetSource source : sources) {
            all.addAll(source.refs(kind));
        }
        return List.copyOf(all);
    }

    @Nullable
    private static <T> T find(AssetSource[] sources, ESAssetKind<T> kind, String ref) {
        for (AssetSource source : sources) {
            T found = source.find(kind, ref);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * ⚠️ Under the slot's own lock, not inside the map's: a derivation may ask this library for other
     * assets, and a compile should not hold up lookups of anything else.
     */
    @Nullable
    private <T> T derive(ESAssetKind<T> kind, String ref) {
        Object base = get(kind.base(), ref);
        if (base == null) {
            return null;
        }
        Slot slot = derived.computeIfAbsent(kind, k -> new ConcurrentHashMap<>()).computeIfAbsent(ref, r -> new Slot());
        int generation = kind.generation();
        synchronized (slot) {
            if (!slot.isFor(base, generation)) {
                if (slot.derivedFrom(base)) {
                    // should only happen during start-up, so said out loud
                    EntityStudio.LOGGER.info("[es] {} '{}' derived again: what it was derived against changed",
                            kind, ref);
                }
                slot.value = kind.derive(ref, base);
                slot.base = new WeakReference<>(base);
                slot.generation = generation;
            }
            return kind.cast(slot.value);
        }
    }

    /** A library holding fixtures in memory ({@link #put}) in front of the given sources. */
    public static final class Builder {
        private final Map<ESAssetKind<?>, Map<String, Object>> held = new HashMap<>();
        private final List<AssetSource> sources = new ArrayList<>();
        private boolean stripsClientOnly;

        private Builder() {
        }

        public <T> Builder put(ESAssetKind<T> kind, String ref, T value) {
            held.computeIfAbsent(kind, k -> new HashMap<>()).put(ref, Objects.requireNonNull(value, "no asset to put"));
            return this;
        }

        public Builder source(AssetSource source) {
            sources.add(source);
            return this;
        }

        /** Answers like a server's library: no client-only kind. */
        public Builder server() {
            stripsClientOnly = true;
            return this;
        }

        public ESAssets build() {
            List<AssetSource> all = new ArrayList<>();
            if (!held.isEmpty()) {
                Map<ESAssetKind<?>, Map<String, Object>> copy = new HashMap<>();
                held.forEach((kind, values) -> copy.put(kind, Map.copyOf(values)));
                all.add(new AssetSource() {
                    @Nullable
                    @Override
                    public <T> T find(ESAssetKind<T> kind, String ref) {
                        Map<String, Object> values = copy.get(kind);
                        return values == null ? null : kind.cast(values.get(ref));
                    }

                    @Override
                    public List<String> refs(ESAssetKind<?> kind) {
                        Map<String, Object> values = copy.get(kind);
                        return values == null ? List.of() : List.copyOf(values.keySet());
                    }
                });
            }
            all.addAll(sources);
            return new ESAssets(all, stripsClientOnly);
        }
    }
}
