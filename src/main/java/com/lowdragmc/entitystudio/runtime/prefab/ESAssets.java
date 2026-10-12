package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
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

    /**
     * One composed value ({@link ESAssetKind.Builder#composedOf}), kept only while something else holds it — Unreal's
     * transient montage, collected once nothing plays it ({@code AnimMontage.cpp:3245}). Its references are for anybody
     * to make up — a recipe's numbers, a client's included — so nothing one names may stay for good.
     */
    private static final class Composed extends WeakReference<Object> {
        private final Map<String, Composed> in;
        private final String ref;
        private final WeakReference<Object> part;

        Composed(Object value, ReferenceQueue<Object> collected, Map<String, Composed> in, String ref, Object part) {
            super(value, collected);
            this.in = in;
            this.ref = ref;
            this.part = new WeakReference<>(part);
        }
    }

    private final AssetSource[] sources;
    private final boolean stripsClientOnly;
    private final Map<ESAssetKind<?>, Map<String, Slot>> derived = new ConcurrentHashMap<>();
    private final Map<ESAssetKind<?>, Map<String, Composed>> composed = new ConcurrentHashMap<>();
    /** Where a {@link Composed} whose value was collected goes, to be taken out of {@link #composed}. */
    private final ReferenceQueue<Object> collected = new ReferenceQueue<>();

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

    /** The library a derivation on this thread is running for — see {@link #deriving()}. */
    private static final ThreadLocal<ESAssets> DERIVING = new ThreadLocal<>();

    /** Counts {@code /es reload}s — see {@link #reloadGeneration()}. */
    private static final java.util.concurrent.atomic.AtomicInteger RELOADS = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * How many times an author asked for everything to be built again ({@code /es reload}): what a derived kind made from
     * more than its own asset is invalidated by ({@link ESAssetKind.Builder#invalidatedBy}) — a state tree, which keeps the
     * node graphs it was compiled with until then (doc 52 §4.1.1).
     */
    public static int reloadGeneration() {
        return RELOADS.get();
    }

    /** Everything derived from more than its own asset is made again when next asked — see {@link #reloadGeneration()}. */
    public static void reloaded() {
        RELOADS.incrementAndGet();
    }

    /**
     * The library deriving something on this thread, or null outside a derivation: what a derivation reading other assets
     * reads them from — a state tree compiled on one side reads that side's node graphs.
     */
    @Nullable
    public static ESAssets deriving() {
        return DERIVING.get();
    }

    /**
     * The asset, or null when this side has none. A derived kind nobody hands over directly is derived
     * from its base here, once per base instance; a composed reference nobody hands over is composed from
     * its part here ({@link ESAssetKind.Builder#composedOf}), kept for as long as something holds it.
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
        if (found != null) {
            return found;
        }
        if (kind.isDerived()) {
            return derive(kind, ref);
        }
        String part = kind.partRef(ref);
        return part == null || part.isEmpty() ? null : compose(kind, part, ref);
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
                ESAssets outer = DERIVING.get();
                DERIVING.set(this);
                try {
                    slot.value = kind.derive(ref, base);
                } finally {
                    DERIVING.set(outer);
                }
                slot.base = new WeakReference<>(base);
                slot.generation = generation;
            }
            return kind.cast(slot.value);
        }
    }

    /**
     * The value {@code ref} is composed into from its part: the same one for as long as it is held anywhere, made again
     * once the part has changed or nothing held it ({@link Composed}); the entry of one that was collected is swept out
     * by the next composition. A reference nothing can be composed of is not kept either — asked again, it is tried
     * again. ⚠️ Under the kind's lock, the part looked up outside it, as a derivation's is: one composition of a
     * reference at a time, so two asking at once are handed the same value — only a part changed while what was made of
     * the old one still plays leaves two, the old and the new.
     */
    @Nullable
    private <T> T compose(ESAssetKind<T> kind, String partRef, String ref) {
        ESAssetKind<?> partKind = kind.part();
        Object part = partKind == null ? null : get(partKind, partRef);
        if (part == null) {
            return null;
        }
        for (Reference<?> gone; (gone = collected.poll()) != null; ) {
            Composed was = (Composed) gone;
            was.in.remove(was.ref, was);
        }
        Map<String, Composed> byRef = composed.computeIfAbsent(kind, k -> new ConcurrentHashMap<>());
        synchronized (byRef) {
            Composed held = byRef.get(ref);
            Object value = held == null || held.part.get() != part ? null : held.get();
            if (value == null) {
                value = kind.compose(ref, part);
                if (value == null) {
                    byRef.remove(ref);
                    return null;
                }
                byRef.put(ref, new Composed(value, collected, byRef, ref, part));
            }
            return kind.cast(value);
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
