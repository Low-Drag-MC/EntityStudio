package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import org.jetbrains.annotations.Nullable;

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

    /**
     * What Java registered: present on every side, and never shadowed by a file of the same name. Each kind's
     * registry joins as it is made ({@link AssetRegistry}); the effect system's, in core, through its bridge.
     */
    private static volatile AssetSource[] registered = {GameplayAssets.REGISTRIES};

    /** Nothing but the registered sources — a host with no library, and a tree nobody placed. */
    public static final ESAssets NONE = new ESAssets(List.of(), false);

    private static volatile ESAssets client = NONE;
    private static volatile ESAssets server = NONE;

    /** Where one reference's derived value is kept. */
    private static final class Slot {
        @Nullable
        private volatile Derived current;
    }

    /**
     * One derived value: what it was derived from, against which generation, and what else it read ({@link #dependency}).
     * The value held, or only {@code released} for it once {@link #release} let go of it.
     */
    private record Derived(
            WeakReference<Object> base,
            int generation,
            @Nullable Object value,
            @Nullable WeakReference<Object> released,
            List<Dependency> dependencies) {

        @Nullable
        Object held() {
            return released == null ? value : released.get();
        }

        @Nullable
        Derived let() {
            return released != null ? this : value == null ? null : withHeld(null, new WeakReference<>(value));
        }

        @Nullable
        Derived kept() {
            Object held = held();
            return released == null ? this : held == null ? null : withHeld(held, null);
        }

        private Derived withHeld(@Nullable Object value, @Nullable WeakReference<Object> released) {
            return new Derived(base, generation, value, released, dependencies);
        }

        boolean derivedFrom(Object base) {
            return this.base.get() == base;
        }

        boolean isFor(Object base, int generation) {
            return derivedFrom(base) && this.generation == generation;
        }

        boolean dependenciesUnchanged(ESAssets library) {
            // indexed: asked on every lookup of the value, so no iterator made each time
            for (int i = 0; i < dependencies.size(); i++) {
                if (!dependencies.get(i).unchanged(library)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Another asset a derived value was made reading, and what tells two of it apart for the value ({@code same}). The asset
     * last found to read the same is kept: asked again and again (a tree looked up every tick), the same object is not
     * compared again.
     */
    private static final class Dependency {
        private final ESAssetKind<?> kind;
        private final String ref;
        private final BiPredicate<Object, Object> same;

        @Nullable
        private volatile Object seen;

        Dependency(ESAssetKind<?> kind, String ref, BiPredicate<Object, Object> same, @Nullable Object found) {
            this.kind = kind;
            this.ref = ref;
            this.same = same;
            this.seen = found;
        }

        boolean unchanged(ESAssets library) {
            Object now = library.get(kind, ref);
            if (now == seen) {
                return true;
            }
            if (now == null || seen == null || !same.test(seen, now)) {
                return false;
            }
            seen = now;
            return true;
        }
    }

    /**
     * One composed value ({@link ESAssetKind.Builder#composedOf}), kept only while something else holds it — Unreal's
     * transient montage, collected once nothing plays it. Its references are for anybody to make up — a recipe's
     * numbers, a client's included — so nothing one names may stay for good.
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
     * code. Call it from common setup; a {@linkplain AssetSource#isClientOnly client-only} one from client setup.
     * Asked first, so it answers only references of its own shape.
     */
    public static synchronized void registerSource(AssetSource source) {
        AssetSource[] grown = Arrays.copyOf(registered, registered.length + 1);
        grown[registered.length] = source;
        registered = grown;
    }

    /**
     * Every id the {@linkplain #registerSource registered} sources list for {@code kind}, each once, in their order —
     * including code that is not a value of the kind (a Java blueprint), which {@link #get} does not hand over.
     */
    public static List<String> registeredRefs(ESAssetKind<?> kind) {
        LinkedHashSet<String> all = new LinkedHashSet<>();
        for (AssetSource source : registered) {
            all.addAll(source.refs(kind));
        }
        return List.copyOf(all);
    }

    /** What the registered sources hand over for {@code ref}, asking no library: null for code {@link #get} cannot. */
    @Nullable
    public static <T> T registeredAsset(ESAssetKind<T> kind, @Nullable String ref) {
        return ref == null || ref.isEmpty() ? null : find(registered, kind, ref);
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
    /** What the derivation running on this thread has read of other assets — see {@link #dependency}. */
    private static final ThreadLocal<List<Dependency>> RECORDING = new ThreadLocal<>();
    /** The derived values being made or checked on this thread — one asked again is a loop of assets, see {@link #derive}. */
    private static final ThreadLocal<Set<Slot>> BUSY =
            ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));

    /** Counts {@code /es reload}s — see {@link #reloadGeneration()}. */
    private static final AtomicInteger RELOADS = new AtomicInteger();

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
     * This library as a montage's root motion reads it ({@code MontageRootMotionMove}): one object per library, so a
     * move bound to it is not bound again every tick.
     */
    public MontageAssets montages() {
        return montages;
    }

    private final MontageAssets montages = new MontageAssets() {
        @Override
        public Montage montage(String ref) {
            return get(ESAssetKinds.MONTAGE, ref);
        }

        @Override
        public Clip clip(String name) {
            return get(ESAssetKinds.CLIP, name);
        }
    };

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
        ref = canonical(ref);
        T found = findRegistered(kind, ref);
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
     * {@link #get} from what the sources hold already ({@link AssetSource#findKnown}): for a caller asking again and
     * again only to notice a re-save. A derived or composed kind is asked as {@link #get} asks.
     */
    @Nullable
    public <T> T getKnown(ESAssetKind<T> kind, @Nullable String ref) {
        if (ref == null || ref.isEmpty() || (stripsClientOnly && kind.isClientOnly())) {
            return null;
        }
        if (kind.isDerived() || kind.partRef(ref) != null) {
            return get(kind, ref);
        }
        ref = canonical(ref);
        T found = findRegistered(kind, ref);
        for (int i = 0; found == null && i < sources.length; i++) {
            found = sources[i].findKnown(kind, ref);
        }
        return found;
    }

    /**
     * This library stops holding the asset, and what is derived from it: whatever still holds one keeps getting the
     * same object, and what nothing holds is collected and read again when next asked for (doc 66 §7.1). Registered
     * sources are told too: what they build in code stays, as they hold nothing to let go of, and what one reads from a
     * file (scenes) goes as the library's own does.
     */
    public void release(ESAssetKind<?> kind, @Nullable String ref) {
        hold(kind, ref, false);
    }

    /** Holds what {@link #release} let go of again, if it is still around: a later preload of what was unloaded. */
    public void keep(ESAssetKind<?> kind, @Nullable String ref) {
        hold(kind, ref, true);
    }

    private void hold(ESAssetKind<?> kind, @Nullable String asked, boolean held) {
        if (asked == null || asked.isEmpty()) {
            return;
        }
        String ref = canonical(asked);
        for (AssetSource[] sourcesAsked : new AssetSource[][] {registered, sources}) {
            for (AssetSource source : sourcesAsked) {
                if (held) {
                    source.keep(kind, ref);
                } else {
                    source.release(kind, ref);
                }
            }
        }
        derived.forEach((derivedKind, slots) -> {
            Slot slot = derivedKind == kind || derivedKind.base() == kind ? slots.get(ref) : null;
            if (slot != null) {
                synchronized (slot) {
                    Derived now = slot.current;
                    if (now != null) {
                        slot.current = held ? now.kept() : now.let();
                    }
                }
            }
        });
    }

    /**
     * {@link #get}, for a derivation that depends on what it reads: the value being derived on this thread is made again
     * when next asked once the asset found is not {@code same} as the one read now — none where there was one, one where
     * there was none, or one that tells apart from it. Outside a derivation, {@link #get} itself.
     */
    @Nullable
    public <T> T dependency(ESAssetKind<T> kind, String ref, BiPredicate<? super T, ? super T> same) {
        T value = get(kind, ref);
        List<Dependency> recording = RECORDING.get();
        if (recording != null && recording.stream().noneMatch(read -> read.kind == kind && read.ref.equals(ref))) {
            recording.add(new Dependency(kind, ref, (was, now) -> same.test(kind.cast(was), kind.cast(now)), value));
        }
        return value;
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
        LinkedHashSet<String> all = new LinkedHashSet<>();
        for (AssetSource source : registered) {
            if (!(stripsClientOnly && source.isClientOnly())) {
                all.addAll(source.refs(kind));
            }
        }
        for (AssetSource source : sources) {
            all.addAll(source.refs(kind));
        }
        return List.copyOf(all);
    }

    /** The registered sources this side asks: a server's, not those only a client's library may. */
    @Nullable
    private <T> T findRegistered(ESAssetKind<T> kind, String ref) {
        for (AssetSource source : registered) {
            if (stripsClientOnly && source.isClientOnly()) {
                continue;
            }
            T found = source.find(kind, ref);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The panel's spelling is asked for as the bare id, so a value derived from it is made once, not per spelling. */
    private static String canonical(String ref) {
        return RegistryRefs.isPickerRef(ref) ? RegistryRefs.bareId(ref) : ref;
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
     * Made holding no lock: a derivation asks this library for other assets, which may be being derived on another
     * thread asking for this one (linked state trees, one compiled ahead by a preload while the game thread compiles the
     * other). Two threads deriving one value at once are both handed the one kept first. A value asked for again while
     * it is being made or checked on this thread — assets that read each other — is handed over as it is, made of
     * nothing more.
     */
    @Nullable
    private <T> T derive(ESAssetKind<T> kind, String ref) {
        Object base = get(kind.base(), ref);
        if (base == null) {
            return null;
        }
        Slot slot =
                derived.computeIfAbsent(kind, k -> new ConcurrentHashMap<>()).computeIfAbsent(ref, r -> new Slot());
        int generation = kind.generation();
        Derived was = slot.current;
        Object held = was == null ? null : was.held();
        Set<Slot> busy = BUSY.get();
        if (!busy.add(slot)) {
            return kind.cast(held);
        }
        try {
            if (was != null
                    && (was.released() == null || held != null)
                    && was.isFor(base, generation)
                    && was.dependenciesUnchanged(this)) {
                return kind.cast(held);
            }
            if (was != null && was.derivedFrom(base)) {
                // a generation moved, or an asset it read changed: rare, so said out loud
                EntityStudio.LOGGER.info("[es] {} '{}' derived again: what it was derived against changed", kind, ref);
            }
            ESAssets outer = DERIVING.get();
            List<Dependency> outerRecording = RECORDING.get();
            List<Dependency> read = new ArrayList<>();
            DERIVING.set(this);
            RECORDING.set(read);
            Object value;
            try {
                value = kind.derive(ref, base);
            } finally {
                DERIVING.set(outer);
                RECORDING.set(outerRecording);
            }
            Derived made = new Derived(new WeakReference<>(base), generation, value, null, List.copyOf(read));
            synchronized (slot) {
                Derived now = slot.current;
                Object theirs = now == null ? null : now.held();
                if (now != was
                        && now != null
                        && (now.released() == null || theirs != null)
                        && now.isFor(base, generation)) {
                    return kind.cast(theirs);
                }
                slot.current = made;
            }
            return kind.cast(value);
        } finally {
            busy.remove(slot);
        }
    }

    /**
     * The value {@code ref} is composed into from its part: the same one for as long as it is held anywhere, made again
     * once the part has changed or nothing held it ({@link Composed}); the entry of one that was collected is swept out
     * by the next composition. A reference nothing can be composed of is not kept either — asked again, it is tried
     * again.
     *
     * <p>Under the kind's lock, the part looked up outside it, as a derivation's is: one composition of a reference at
     * a time, so two asking at once are handed the same value — only a part changed while what was made of the old one
     * still plays leaves two, the old and the new.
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

        private Builder() {}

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
