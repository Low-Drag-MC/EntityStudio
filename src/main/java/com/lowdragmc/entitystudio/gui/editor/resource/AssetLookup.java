package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceProviderType;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Name-based asset lookup that REFRESHES the providers before searching (throttled).
 * Providers normally rescan only when their panel ticks ({@code ResourceProviderContainer
 * .screenTick}) — components resolving references must not depend on a panel being open
 * (the "imported but nothing renders until I click the mesh tab" bug). Photon's
 * MeshResource does the same refresh-before-list dance.
 */
public final class AssetLookup {
    private static final long REFRESH_INTERVAL_NANOS = 500_000_000L;
    private static final Map<Resource<?>, Long> LAST_REFRESH = new IdentityHashMap<>();

    private AssetLookup() {}

    /**
     * Resolves an asset reference. The canonical form is a serialized {@link IResourcePath}
     * ({@code "type(path)"}): direct provider lookup, no duplicate-name ambiguity. A reference
     * that doesn't parse as a path is treated as a legacy display-name reference (pre-path
     * saves, PrefabBuilder output) and falls back to an entry scan.
     */
    @Nullable
    public static <T> T findByRef(Resource<T> resource, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) return null;
        refresh(resource);
        IResourcePath path = IResourcePath.parse(ref);
        if (path != null) {
            T value = resource.getResourceInstance().getResource(path);
            if (value != null) {
                return value;
            }
        }
        T first = null;
        int matches = 0;
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            if (ref.equals(entry.getResourceName())) {
                matches++;
                if (first == null) {
                    first = entry.getResource();
                }
            }
        }
        if (matches > 1) {
            warnAmbiguous(resource, ref, matches);
        }
        return first;
    }

    /**
     * <b>Where a reference points</b> — its path, found without reading the asset or anything else in the
     * library: the path form is its own answer, a legacy name is the first entry listed under it, as
     * {@link #findByRef} resolves them.
     *
     * <p>⚠️⚠️⚠️ <b>Not {@code ResourceInstance.findResourcePath(value)}</b>, which answers a different
     * question — where a <i>value</i> lives — by reading every entry until one is the same object. With the
     * providers reading lazily that is the whole library off disk, on the render thread: opening her big
     * laser's montage read all 46 of the library's clips and the import cache's 300-odd behind them — 16.7 s
     * — to find the path of a clip whose reference already was that path.
     */
    @Nullable
    public static <T> IResourcePath pathOf(Resource<T> resource, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) return null;
        refresh(resource);
        IResourcePath path = IResourcePath.parse(ref);
        if (path != null) {
            return path;
        }
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            if (ref.equals(entry.getResourceName())) {
                return entry.path();
            }
        }
        return null;
    }

    /**
     * Says out loud that a name reference had more than one candidate.
     *
     * <p>This is the failure the path form exists to prevent, and it is invisible from the outside:
     * the asset resolves, the model renders, and it is the wrong one. Once per (type, name) — it is
     * reached from resolve paths that run every frame.
     */
    private static void warnAmbiguous(Resource<?> resource, String ref, int matches) {
        WarnOnce.warn(
                "ambiguous-asset:" + resource.getName() + "/" + ref,
                "asset reference '{}' ({}) matches {} assets by name and was resolved to the first. "
                        + "Re-import the source to write path references.",
                ref,
                resource.getName(),
                matches);
    }

    /**
     * Human-readable name of a reference: path form → its resource name; legacy names as-is.
     *
     * <p>The cache writes derived assets as {@code <name>.es_animation.nbt}, and a file path only
     * strips the LAST extension — so the raw resource name still trails an {@code .es_<type>}
     * marker that says nothing the surrounding UI does not (the row is already labelled "Clip").
     * It is dropped here, once, for every place that shows an asset reference.
     */
    public static String displayName(@Nullable String ref) {
        return assetName(ref);
    }

    /** The same for a path in hand — what a tab's title asks every frame, without writing the path out to parse it back. */
    public static String displayName(IResourcePath path) {
        return stripAssetTypeSuffix(path.getResourceName());
    }

    /**
     * The name an asset's own PATH spells — {@code cache/<uuid>/animation/idle.es_animation.nbt}
     * is {@code idle}, whoever else in the library is also called that.
     *
     * <p>⚠️ <b>This, not the name a listing hands back, is what code matches a wanted asset
     * against.</b> The name in a listing is the name the PANEL shows, and the cache provider
     * renames colliding plain names for the panel: the first source in uuid order keeps
     * {@code idle} and every later one becomes {@code "idle (spider)"}. An equality test against
     * the listed name therefore finds the asset of whichever model happens to sort first and
     * nothing at all for the others — which is a build of the spider example failing with "the
     * spider import has no clip called 'idle'" on a library whose spider folder has exactly that
     * file. The path name is unaffected by who else is in the library.
     */
    public static String assetName(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) return "";
        IResourcePath path = IResourcePath.parse(ref);
        return path != null ? stripAssetTypeSuffix(path.getResourceName()) : ref;
    }

    private static String stripAssetTypeSuffix(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && name.startsWith("es_", dot + 1) ? name.substring(0, dot) : name;
    }

    /** All assets as (serialized path, display name) pairs — dropdown candidates. */
    public static java.util.List<java.util.Map.Entry<String, String>> listRefs(Resource<?> resource) {
        refresh(resource);
        java.util.List<java.util.Map.Entry<String, String>> refs = new java.util.ArrayList<>();
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            refs.add(java.util.Map.entry(entry.path().getPathWithType(), entry.getResourceName()));
        }
        return refs;
    }

    /**
     * All assets as (path, value) pairs — refreshed first, like everything else here.
     *
     * <p>The path rather than the display name, because a caller that wants to know <i>where</i> an
     * asset came from cannot ask its name: names collide across source models by design (the cache
     * provider even has a whole display-name override map for it), and the path is the only thing
     * that is unique.
     */
    public static <T> java.util.List<java.util.Map.Entry<IResourcePath, T>> listEntries(Resource<T> resource) {
        refresh(resource);
        java.util.List<java.util.Map.Entry<IResourcePath, T>> entries = new java.util.ArrayList<>();
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            T value = entry.getResource();
            if (value != null) {
                entries.add(java.util.Map.entry(entry.path(), value));
            }
        }
        return entries;
    }

    /**
     * All entries of the resource, refreshed first, each with the provider holding it — what a listing that says where an
     * asset comes from (built-in or a library folder) and what the panel calls it ({@code getResourceName}) reads.
     */
    public static <T>
            java.util.List<com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance.ResourceEntry<T>>
                    listResourceEntries(Resource<T> resource) {
        refresh(resource);
        return resource.getResourceInstance().listAllResourceEntries();
    }

    /** @deprecated legacy name-only lookup — use {@link #findByRef} (accepts both forms). */
    @Deprecated
    @Nullable
    public static <T> T findByName(Resource<T> resource, @Nullable String name) {
        return findByRef(resource, name);
    }

    /** All display names of the resource's assets (refreshed first) — dropdown candidates. */
    public static java.util.List<String> listNames(Resource<?> resource) {
        refresh(resource);
        java.util.List<String> names = new java.util.ArrayList<>();
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            names.add(entry.getResourceName());
        }
        return names;
    }

    /** Visits every (name, asset) pair of the resource, refreshing the index first. */
    public static <T> void forEachEntry(Resource<T> resource, java.util.function.BiConsumer<String, T> visitor) {
        refresh(resource);
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            visitor.accept(entry.getResourceName(), entry.getResource());
        }
    }

    /**
     * Forgets when the providers last rescanned, so the very next lookup really does look.
     *
     * <p>The throttle below exists because resolving references happens every frame; it also means
     * that for half a second after something WRITES assets to disk, the library still answers from
     * before the write. That is invisible in the editor — the panel ticks, the half second passes —
     * and fatal to code that imports and then immediately builds from what it imported, which is
     * exactly what {@code /entitystudio_example} does. Callers that wrote assets say so here.
     */
    public static synchronized void invalidate() {
        LAST_REFRESH.clear();
    }

    private static synchronized <T> void refresh(Resource<T> resource) {
        long now = System.nanoTime();
        Long last = LAST_REFRESH.get(resource);
        if (last != null && now - last < REFRESH_INTERVAL_NANOS) return;
        LAST_REFRESH.put(resource, now);
        var instance = resource.getResourceInstance();
        refreshProviders(instance.getBuiltinProviders());
        refreshProviders(instance.getCustomProviders());
    }

    private static <T> void refreshProviders(Map<ResourceProviderType, List<IResourceProvider<T>>> providersByType) {
        for (List<IResourceProvider<T>> providers : providersByType.values()) {
            for (IResourceProvider<T> provider : providers) {
                provider.checkAndUpdateResourceProvider();
            }
        }
    }
}
