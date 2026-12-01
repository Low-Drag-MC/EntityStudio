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
 * What one asset kind's registry class keeps ({@code Montages}, {@code Materials}, {@code ControlRigs}…): not an entry
 * point of its own, each kind is registered through its class.
 *
 * <p>Each value is kept under its id and under {@link RegistryRefs#pickerRef}, so a lookup made every frame in either
 * spelling allocates nothing; the ids in registration order, for the editor's {@code registered} folder; the first
 * registration of an id kept, so a class initialiser that runs twice changes nothing. Made, it joins the sources every
 * library asks before its files ({@link ESAssets#registerSource}): an id code relies on is not taken over by a file.
 *
 * <p>A value that is the kind's own is handed to whatever asks the library for the kind. Code that only stands where
 * an asset would ({@link #listing}: a blueprint, a move, an interface written in Java) is listed, and found by its
 * registry class alone.
 */
public final class AssetRegistry<T> implements AssetSource {

    private final ESAssetKind<?> kind;
    private final boolean handsOver;
    private final Map<String, T> byRef = new ConcurrentHashMap<>();
    private final List<String> ids = new CopyOnWriteArrayList<>();
    private final List<String> view = Collections.unmodifiableList(ids);

    private AssetRegistry(ESAssetKind<?> kind, boolean handsOver) {
        this.kind = kind;
        this.handsOver = handsOver;
    }

    /** Values of {@code kind} itself, handed over by the library. */
    public static <T> AssetRegistry<T> of(ESAssetKind<T> kind) {
        return joined(new AssetRegistry<>(kind, true));
    }

    /** Code that stands where a {@code kind} asset would, listed but never handed over as one. */
    public static <T> AssetRegistry<T> listing(ESAssetKind<?> kind) {
        return joined(new AssetRegistry<>(kind, false));
    }

    private static <T> AssetRegistry<T> joined(AssetRegistry<T> registry) {
        ESAssets.registerSource(registry);
        return registry;
    }

    /**
     * Registers {@code value} under {@code id} unless something already is: the first registration of an id is kept,
     * and a later one changes nothing. The id is matched as written, case and all. (Effects, Java abilities, attribute
     * sets and vanilla rules have registries of their own, which do the opposite: a later registration replaces, and
     * the id is lower-cased.)
     *
     * @return what is registered under {@code id} now: {@code value}, or the one registered first
     * @throws IllegalArgumentException for an empty id, one with brackets (it could not be told from a file
     *     reference), or no value
     */
    public synchronized T register(String id, T value) {
        if (id == null || id.isEmpty() || id.indexOf('(') >= 0 || id.indexOf(')') >= 0) {
            throw new IllegalArgumentException(kind + ": a registered id needs a name without brackets: '" + id + "'");
        }
        if (value == null) {
            throw new IllegalArgumentException(kind + " '" + id + "' registered with nothing");
        }
        T first = byRef.putIfAbsent(id, value);
        if (first != null) {
            return first;
        }
        byRef.put(RegistryRefs.pickerRef(id), value);
        ids.add(id);
        return value;
    }

    public T register(ResourceLocation id, T value) {
        return register(id.toString(), value);
    }

    /** Takes {@code id}'s registration away: whoever holds the value keeps it, and no lookup finds it any more. */
    public synchronized void unregister(String id) {
        if (id != null && byRef.remove(id) != null) {
            byRef.remove(RegistryRefs.pickerRef(id));
            ids.remove(id);
        }
    }

    /** What is registered under {@code ref}, bare id or picker spelling, or null. */
    @Nullable
    public T get(@Nullable String ref) {
        return ref == null ? null : byRef.get(ref);
    }

    public boolean has(@Nullable String ref) {
        return get(ref) != null;
    }

    /** Every registered id, in registration order. */
    public List<String> ids() {
        return view;
    }

    @Nullable
    @Override
    public <K> K find(ESAssetKind<K> asked, String ref) {
        if (!handsOver || asked != kind) {
            return null;
        }
        T value = get(ref);
        return value == null ? null : asked.cast(value);
    }

    @Override
    public List<String> refs(ESAssetKind<?> asked) {
        return asked == kind ? view : List.of();
    }
}
