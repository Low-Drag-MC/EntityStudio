package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.lowdraglib2.editor.resource.*;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;

/**
 * Asset lookup that refreshes the providers before searching (throttled). Providers otherwise rescan only when their
 * panel ticks ({@code ResourceProviderContainer.screenTick}), and components resolving references must not depend on
 * a panel being open (an import rendered nothing until the mesh tab was clicked). Photon's MeshResource refreshes
 * before listing too.
 */
public final class AssetLookup {
    private static final long REFRESH_INTERVAL_NANOS = 500_000_000L;
    private static final Map<Resource<?>, Long> LAST_REFRESH = new IdentityHashMap<>();

    private AssetLookup() {}

    /**
     * Resolves an asset reference. The canonical form is a serialized {@link IResourcePath} ({@code "type(path)"}):
     * direct provider lookup, no duplicate-name ambiguity. A reference that doesn't parse as a path is a name, found by
     * an entry scan: a built-in's ({@code MaterialData.PLAYER} is referenced as {@code es_player}), and
     * {@code PrefabBuilder.materialRef}'s when the cache file is missing.
     */
    @Nullable
    public static <T> T findByRef(Resource<T> resource, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) return null;
        refresh(resource);
        return findKnown(resource, ref);
    }

    /**
     * {@link #findByRef} from what the library knows already, its folders not rescanned: for a caller asking again and
     * again only to notice a re-save. A save through the library ({@code addResource}, the editor's) is known at once;
     * a file changed behind its back only once something rescans.
     */
    @Nullable
    public static <T> T findKnown(Resource<T> resource, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) return null;
        IResourcePath path = IResourcePath.parse(ref);
        if (path != null) {
            T value = resource.getResourceInstance().getResource(path);
            if (value != null) {
                return RegisteredFolders.isStandIn(value) ? null : value;
            }
        }
        T first = null;
        int matches = 0;
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            if (ref.equals(entry.getResourceName())) {
                // asked of the folder, not the value: reading every match would load files only the first needs
                if (entry.provider() instanceof RegisteredFolders.Folder<?> folder && folder.isStandIn(entry.path())) {
                    continue;
                }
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
     * Whether a reference finds anything, by {@link #findByRef}'s rules but without reading the asset: what a row asks
     * to show a reference left dangling by a rename, a move or a delete, where reading would load every clip a montage
     * lists. A registered entry finds something even as a stand-in: it stands for code registered under that id (a
     * Java UI, blueprint or move), which the runtime asks its registry for before the library. A file no folder lists
     * still does, as the library reads any path.
     */
    public static boolean resolves(Resource<?> resource, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) return false;
        refresh(resource);
        IResourcePath path = IResourcePath.parse(ref);
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            if (path != null ? entry.path().equals(path) : ref.equals(entry.getResourceName())) {
                return true;
            }
        }
        return path instanceof FilePath file && AssetFiles.isFile(file.file);
    }

    /**
     * Where a reference points: its path, found without reading the asset or anything else in the library. The path
     * form is its own answer, a name is the first entry listed under it, as {@link #findByRef} resolves them.
     *
     * <p>Use this, not {@code ResourceInstance.findResourcePath(value)}, which answers where a value lives by reading
     * every entry until one is the same object. With the providers reading lazily that is the whole library off disk,
     * on the render thread: opening one montage once read the library's clips and the import cache's 300-odd behind
     * them (16.7 s) to find the path of a clip whose reference already was that path.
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
     * Says out loud that a name reference had more than one candidate: the failure the path form exists to prevent,
     * invisible from outside (the asset resolves, the model renders, and it is the wrong one). Once per (type, name):
     * it is reached from resolve paths that run every frame.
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
     * Human-readable name of a reference: path form → its resource name; a name as-is.
     *
     * <p>The cache writes derived assets as {@code <name>.es_animation.nbt}, and a file path only strips the last
     * extension, so the raw resource name still trails an {@code .es_<type>} marker that says nothing the surrounding
     * UI does not (the row is already labelled "Clip"). It is dropped here, once, for every place that shows an asset
     * reference.
     */
    public static String displayName(@Nullable String ref) {
        return assetName(ref);
    }

    /**
     * The same for a path in hand: what a tab's title asks every frame, without writing the path out to parse it back.
     */
    public static String displayName(IResourcePath path) {
        return stripAssetTypeSuffix(nameOf(path));
    }

    /** A built-in's name without its folder ({@code es:damage}, not {@code registered:es:damage}), as the panel shows. */
    private static String nameOf(IResourcePath path) {
        String name = path.getResourceName();
        if (path instanceof BuiltinPath) {
            int colon = name.indexOf(':');
            return colon < 0 ? name : name.substring(colon + 1);
        }
        return name;
    }

    /**
     * Whether a dragged built-in is one of {@code resource}'s, by identity: every registered folder spells its entries
     * alike, so a rig's and a blueprint's look the same from the path. A file is the caller's to tell by its type.
     */
    public static boolean holdsBuiltin(Resource<?> resource, IResourcePath path, @Nullable Object value) {
        return path instanceof BuiltinPath
                && value != null
                && resource.getResourceInstance().getResource(path) == value;
    }

    /**
     * The name an asset's own path spells: {@code cache/<uuid>/animation/idle.es_animation.nbt} is {@code idle},
     * whoever else in the library is also called that.
     *
     * <p>This, not the name a listing hands back, is what code matches a wanted asset against. A listing's name is
     * the one the panel shows, and the cache provider renames colliding plain names for the panel: the first source in
     * uuid order keeps {@code idle} and every later one becomes {@code "idle (<source>)"}. An equality test against
     * the listed name finds the asset of whichever model sorts first and nothing for the others. The path name is
     * unaffected by who else is in the library.
     */
    public static String assetName(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) return "";
        IResourcePath path = IResourcePath.parse(ref);
        return path != null ? stripAssetTypeSuffix(nameOf(path)) : ref;
    }

    private static String stripAssetTypeSuffix(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && name.startsWith("es_", dot + 1) ? name.substring(0, dot) : name;
    }

    /** All assets as (serialized path, display name) pairs: dropdown candidates. */
    public static List<Map.Entry<String, String>> listRefs(Resource<?> resource) {
        refresh(resource);
        List<Map.Entry<String, String>> refs = new ArrayList<>();
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            refs.add(Map.entry(entry.path().getPathWithType(), entry.getResourceName()));
        }
        return refs;
    }

    /**
     * All assets as (path, value) pairs, refreshed first like everything else here. The path rather than the display
     * name: names collide across source models by design (the cache provider has a display-name override map for
     * it), and the path is the only thing that is unique.
     */
    public static <T> List<Map.Entry<IResourcePath, T>> listEntries(Resource<T> resource) {
        refresh(resource);
        List<Map.Entry<IResourcePath, T>> entries = new ArrayList<>();
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            T value = entry.getResource();
            if (value != null) {
                entries.add(Map.entry(entry.path(), value));
            }
        }
        return entries;
    }

    /**
     * All entries of the resource, refreshed first, each with the provider holding it: what a listing reads that says
     * where an asset comes from (built-in or a library folder) and what the panel calls it ({@code getResourceName}).
     */
    public static <T> List<ResourceInstance.ResourceEntry<T>> listResourceEntries(Resource<T> resource) {
        refresh(resource);
        return resource.getResourceInstance().listAllResourceEntries();
    }

    /** All display names of the resource's assets (refreshed first): dropdown candidates. */
    public static List<String> listNames(Resource<?> resource) {
        refresh(resource);
        List<String> names = new ArrayList<>();
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            names.add(entry.getResourceName());
        }
        return names;
    }

    /** Visits every (name, asset) pair of the resource, refreshing the index first. */
    public static <T> void forEachEntry(Resource<T> resource, BiConsumer<String, T> visitor) {
        refresh(resource);
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            visitor.accept(entry.getResourceName(), entry.getResource());
        }
    }

    /**
     * Forgets when the providers last rescanned, so the very next lookup really does look. The throttle exists
     * because resolving references happens every frame, and it means that for half a second after something writes
     * assets to disk the library still answers from before the write: invisible in the editor, fatal to code that
     * imports and then immediately builds from what it imported ({@code /es example}). Callers that wrote
     * assets say so here.
     */
    public static synchronized void invalidate() {
        LAST_REFRESH.clear();
    }

    /** {@link #invalidate()} for a caller that wrote assets of one kind: the others need no rescan. */
    public static synchronized void invalidate(Resource<?> resource) {
        LAST_REFRESH.remove(resource);
    }

    /** Whether {@code resource}'s folders were rescanned since assets were last written ({@link #invalidate}). */
    static synchronized boolean isScanned(Resource<?> resource) {
        return LAST_REFRESH.containsKey(resource);
    }

    /**
     * What {@link #findByRef} does before it looks: rescans {@code resource}'s folders, unless they were looked at in
     * the last half second. For a caller about to ask {@link #findKnown} many times in a row.
     */
    public static synchronized <T> void refresh(Resource<T> resource) {
        // a preload reads what the library knows; a rescan from its worker would race the scans the panel runs
        if (ESPreload.isPreloadThread()) {
            return;
        }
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
