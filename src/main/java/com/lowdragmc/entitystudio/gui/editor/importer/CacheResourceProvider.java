package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceProviderType;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The one read-only provider per resource type over the whole derived-resource cache (Unity's {@code Library/}): it
 * enumerates {@code cache/<uuid>/<kind>/*.nbt} across all source uuids in every namespace's cache
 * ({@link SourceCache#cacheRoots}), so a single instance attached as a builtin provider exposes every parsed
 * sub-resource of its kind to the matching resource panel.
 *
 * <p>Read-only by design, cache content is reference-only: {@link #addResource} refuses, {@link #removeResource}
 * returns null, and rename / edit / remove are disabled in the UI. Only {@link SourceCache} (re)generates the cache.
 *
 * <p>Runtime-only: attached via {@link ResourceInstance#addBuiltinProvider}, so never written to the resource meta
 * file ({@link ResourceInstance} only serializes custom providers, and {@link #serializeNBT()} returns null anyway).
 *
 * <p>Files use {@link FileResourceProvider}'s on-disk wrapper {@code {type: <resource name>, data: <payload>}};
 * values are cached and invalidated per file via {@code lastModified}. {@link #checkAndUpdateResourceProvider()}
 * rescans whenever a container polls it (about once a second), so fresh imports show up without a restart.
 */
public final class CacheResourceProvider<T> implements IResourceProvider<T> {
    private final ResourceInstance<T> resourceInstance;
    /** Sub-folder inside each uuid folder holding this type: {@link ImportedKind#folder}. */
    private final String kind;

    private final String resourceSuffix;

    /**
     * Decoded values, filled on demand; what exists is {@link #known}. Filling this from the scan decoded every file of
     * the kind, and the scan runs from {@code EditorAssetBridge.LibraryResolver.ensureLibrary}, reached by the first
     * asset a character resolves: joining a world froze the client for about 11 s on the dev library, decoding some
     * 260 clips it was not going to play.
     *
     * <p>Concurrent because the decode happens on whichever thread asked, while the scan runs on the screen tick.
     */
    private final Map<IResourcePath, T> contents = new ConcurrentHashMap<>();
    /** What was decoded and then {@linkplain #release released}: no longer in {@link #contents}. */
    private final Map<IResourcePath, WeakReference<T>> released = new ConcurrentHashMap<>();

    /** Concurrent as {@link #contents} is: a read on a worker (a preload) checks it while the scan writes it. */
    private final Map<File, Long> resourcesLastModified = new ConcurrentHashMap<>();
    /** Files left out of the listing until they change, see {@link #forget}. */
    private final Map<File, Unreadable> unreadable = new ConcurrentHashMap<>();
    /**
     * Every file of this kind, in scan order: what exists, as opposed to what has been decoded. An immutable snapshot
     * replaced by the scan, so a reader on another thread never walks a map the scan is writing to.
     */
    private volatile Map<IResourcePath, File> known = Map.of();
    /** {@link #known}'s order, kept separately because an immutable map does not promise one. */
    private volatile List<IResourcePath> order = List.of();
    /**
     * Display-name overrides for plain-name collisions across sources: the first file (sorted uuid order) keeps the
     * plain name, so name references stay valid, and later ones show as {@code "name (source model)"}. All coexist as
     * resources (unique paths).
     */
    private final Map<IResourcePath, String> displayNames = new ConcurrentHashMap<>();
    /** uuid dir → source model display name, rebuilt lazily on misses. */
    private final Map<String, String> sourceNamesByUuid = new HashMap<>();
    /** Whether {@link #sourceName} has already paid for a full listing during this scan. */
    private boolean sourceNamesListedThisScan;

    public CacheResourceProvider(ResourceInstance<T> resourceInstance, String kind) {
        this.resourceInstance = resourceInstance;
        this.kind = kind;
        this.resourceSuffix = resourceInstance.resource.getFileExtension();
        checkAndUpdateResourceProvider();
    }

    @Override
    public String getName() {
        return "cache";
    }

    @Override
    public ResourceInstance<T> getResourceInstance() {
        return resourceInstance;
    }

    /**
     * Reuses {@link FileResourceProvider#TYPE}: {@link FilePath#getType()} maps to it, so
     * {@link ResourceInstance#getResource} finds this provider for cache file paths, and no
     * extra {@link ResourceProviderType} registration is needed.
     */
    @Override
    public ResourceProviderType getType() {
        return FileResourceProvider.TYPE;
    }

    /** A cache path of this kind: {@code <a cache root>/<uuid>/<kind>/<name><suffix>}. */
    public boolean supportResourcePath(IResourcePath path) {
        if (path instanceof FilePath filePath && filePath.file.getName().endsWith(resourceSuffix)) {
            var kindDir = filePath.file.getParentFile();
            if (kindDir == null || !kind.equals(kindDir.getName())) return false;
            var uuidDir = kindDir.getParentFile();
            return uuidDir != null && SourceCache.isCacheRoot(uuidDir.getParentFile());
        }
        return false;
    }

    /** How many files of this kind the cache holds (the startup log reports it). */
    public int size() {
        return order.size();
    }

    @Override
    public boolean hasResource(IResourcePath key) {
        return known.containsKey(key);
    }

    /**
     * The asset at {@code path}, decoded the first time it is asked for. A file that will not decode is dropped from
     * the listing until it changes on disk, or a corrupt clip would be re-read and re-logged by every frame that
     * resolves it; one that is not whole has its source parsed again at the next check ({@link SourceCache#unreadable}).
     * One the disk would not hand over is listed again by the next scan.
     */
    @Override
    public @Nullable T getResource(IResourcePath path) {
        T decoded = contents.get(path);
        if (decoded != null) {
            return decoded;
        }
        WeakReference<T> let = released.get(path);
        if (let != null) {
            T held = let.get();
            if (held != null) {
                return held;
            }
            released.remove(path, let);
        }
        File file = known.get(path);
        if (file == null) {
            return null;
        }
        Long stamp = resourcesLastModified.get(file);
        var version = new Unreadable(AssetFiles.lastModified(file), AssetFiles.length(file));
        T read;
        try {
            read = readResourceFromFile(file);
        } catch (IOException | RuntimeException e) {
            EntityStudio.LOGGER.error("Failed to load cached {} resource from {}", kind, file, e);
            if (!(e instanceof NbtFiles.NotWhole)) {
                forget(path, file, null);
                return null;
            }
            read = null;
            // not whole as it lies, rather than rewritten or deleted by a re-import while it was read. Only then: what
            // is whole and will not decode would be made the same way again, at every check
            if (file.isFile()
                    && version.equals(new Unreadable(AssetFiles.lastModified(file), AssetFiles.length(file)))) {
                SourceCache.unreadable(file);
            }
        }
        if (read == null) {
            forget(path, file, version);
            return null;
        }
        T raced = contents.putIfAbsent(path, read);
        if (raced != null) {
            return raced;
        }
        // the scan saw the file rewritten while it was being read: what was read may be the old bytes
        if (!Objects.equals(stamp, resourcesLastModified.get(file))) {
            contents.remove(path, read);
        }
        return read;
    }

    /**
     * What has been decoded, without decoding anything: what LDLib2 asks when it looks for where a value lives, so
     * finding one does not decode every file in front of it.
     */
    @Override
    public @Nullable T getLoadedResource(IResourcePath path) {
        T decoded = contents.get(path);
        if (decoded != null) {
            return decoded;
        }
        WeakReference<T> let = released.get(path);
        return let == null ? null : let.get();
    }

    @Override
    public void release(IResourcePath path) {
        T decoded = contents.remove(path);
        if (decoded != null) {
            released.put(path, new WeakReference<>(decoded));
        }
    }

    @Override
    public void keep(IResourcePath path) {
        WeakReference<T> let = released.remove(path);
        T held = let == null ? null : let.get();
        if (held != null) {
            contents.putIfAbsent(path, held);
        }
    }

    @Override
    public boolean isReleased(IResourcePath path) {
        WeakReference<T> let = released.get(path);
        return let != null && let.get() != null;
    }

    /**
     * Only used by add / copy flows this provider refuses anyway; the path is intentionally not a valid cache location
     * (no uuid / kind segment), so nothing can be smuggled into the cache.
     */
    @Override
    public IResourcePath createSubPath(String name) {
        return new FilePath(new File(SourceCache.cacheRoot(), name + resourceSuffix));
    }

    @Override
    public String getResourceName(IResourcePath path) {
        var override = displayNames.get(path);
        if (override != null) {
            return override;
        }
        if (path instanceof FilePath filePath && filePath.file.getName().endsWith(resourceSuffix)) {
            return plainName(filePath.file);
        }
        return path.getResourceName();
    }

    /** File name without the type suffix: the name-reference key. */
    private String plainName(File file) {
        var fileName = file.getName();
        return fileName.substring(0, fileName.length() - resourceSuffix.length());
    }

    /**
     * The source model's display name for a cache uuid folder (falls back to a uuid prefix). Listing decodes every
     * source model, so it runs at most once per scan; doing it once per unseen uuid was most of what the scan still
     * cost after decoding went lazy. A uuid imported while the game runs shows its prefix for one screen tick.
     */
    private String sourceName(String uuid) {
        String cached = sourceNamesByUuid.get(uuid);
        if (cached != null) {
            return cached;
        }
        if (sourceNamesListedThisScan) {
            return uuid.length() > 8 ? uuid.substring(0, 8) : uuid;
        }
        sourceNamesListedThisScan = true;
        try {
            var instance = SourceModelResource.INSTANCE.getResourceInstance();
            for (var entry : instance.listAllResourceEntries()) {
                var source = entry.getResource();
                if (source != null) {
                    sourceNamesByUuid.put(source.uuid(), entry.getResourceName());
                }
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.debug("cannot resolve source model names for cache labels", e);
        }
        return sourceNamesByUuid.computeIfAbsent(uuid, key -> key.length() > 8 ? key.substring(0, 8) : key);
    }

    // ------------------------------ read-only surface ------------------------------

    @Override
    public boolean addResource(IResourcePath path, T resource) {
        return false;
    }

    @Override
    public @Nullable T removeResource(IResourcePath path) {
        return null;
    }

    @Override
    public boolean canRemove(IResourcePath path) {
        return false;
    }

    @Override
    public boolean canRename(IResourcePath path) {
        return false;
    }

    @Override
    public boolean canEdit(IResourcePath path) {
        return false;
    }

    /**
     * Overridden because the default is true. A copy into this provider (what
     * {@code ResourceProviderContainer.copyResource} used to do, now {@code duplicateResource}) asks
     * {@link #createSubPath} for a destination that is deliberately not a valid cache location, then gets
     * {@code false} from {@link #addResource}: nothing copied, nothing said, and an undo entry already pushed for an
     * edit that never happened. {@code BuiltinResourceProvider} overrides it too.
     *
     * <p>Copying a cache asset out is a real thing to want (the clip editor's "Create Editable Copy",
     * {@code SkeletonProviderContainer}'s Copy); it just cannot be a copy into here.
     */
    @Override
    public boolean canCopy(IResourcePath path) {
        return false;
    }

    @Override
    public boolean supportAdd() {
        return false;
    }

    /** Runtime-only: never persisted into the resource meta (builtin providers are not serialized anyway). */
    @Override
    public @Nullable CompoundTag serializeNBT() {
        return null;
    }

    // ------------------------------ scanning ------------------------------

    /**
     * Rescans {@code cache/*}{@code /<kind>/*<suffix>} in every cache root; called every screen tick by the resource
     * container. Detects added / changed / removed files via {@code lastModified}, keeping decoded values otherwise.
     * The roots in their order, and each one's uuid folders in sorted order, so duplicate plain names resolve
     * deterministically: the first keeps the plain name, later ones are tagged with their source model.
     *
     * @return true if anything changed (the container then reloads its UI).
     */
    @Override
    public synchronized boolean checkAndUpdateResourceProvider() {
        try {
            sourceNamesListedThisScan = false;
            var changed = false;
            var found = new HashSet<File>();
            var claimedNames = new HashMap<String, File>();
            // built fresh and published at the end, so a reader on another thread only sees a complete list
            var paths = new HashMap<IResourcePath, File>();
            var ordered = new ArrayList<IResourcePath>();
            var stillUnreadable = new HashSet<File>();
            // asked every scan: a mod mounted while the game runs is picked up by the next
            for (var cacheRoot : SourceCache.cacheRoots()) {
                var uuidDirs = new ArrayList<File>();
                for (var entry : AssetFiles.list(cacheRoot)) {
                    if (entry.directory()) uuidDirs.add(entry.file());
                }
                uuidDirs.sort(Comparator.comparing(File::getName));
                for (var uuidDir : uuidDirs) {
                    var files = SourceCache.cached(uuidDir, kind, resourceSuffix);
                    for (var file : files) {
                        long stamp = AssetFiles.lastModified(file);
                        var failed = unreadable.get(file);
                        if (failed != null) {
                            if (failed.equals(new Unreadable(stamp, AssetFiles.length(file)))) {
                                stillUnreadable.add(file);
                                continue;
                            }
                            unreadable.remove(file);
                        }
                        var path = new FilePath(file);
                        var plain = plainName(file);
                        // colliding plain names all coexist (unique paths); the first keeps the
                        // plain display name, later ones are tagged with their source model
                        var owner = claimedNames.putIfAbsent(plain, file);
                        if (owner == null || owner.equals(file)) {
                            if (displayNames.remove(path) != null) {
                                changed = true; // collision resolved: back to the plain name
                            }
                        } else {
                            String display = plain + " (" + sourceName(uuidDir.getName()) + ")";
                            if (!display.equals(displayNames.put(path, display))) {
                                changed = true;
                            }
                        }
                        found.add(file);
                        paths.put(path, file);
                        ordered.add(path);
                        var seen = resourcesLastModified.get(file);
                        if (seen != null && seen == stamp) {
                            continue;
                        }
                        // new, or rewritten on disk: forget what was decoded from the old bytes. Nothing is read
                        // here (see `contents`). The stamp first: a read in flight checks it after publishing.
                        resourcesLastModified.put(file, stamp);
                        contents.remove(path);
                        released.remove(path);
                        changed = true;
                    }
                }
            }
            if (found.size() != resourcesLastModified.size()) {
                var removed = new HashSet<>(resourcesLastModified.keySet());
                removed.removeAll(found);
                for (var file : removed) {
                    resourcesLastModified.remove(file);
                    contents.remove(new FilePath(file));
                    released.remove(new FilePath(file));
                    displayNames.remove(new FilePath(file));
                }
                changed = true;
            }
            unreadable.keySet().retainAll(stillUnreadable);
            // published together and only after the walk, so `known.get(path)` and the listing always agree
            known = Map.copyOf(paths);
            order = List.copyOf(ordered);
            if (changed) {
                resourceInstance.clearCache();
            }
            return changed;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to rescan cache provider {}", kind, e);
            return false;
        }
    }

    /**
     * Same wrapper handling as {@link FileResourceProvider}: {@code {type,data}} with type checked.
     *
     * @return null for a file that is whole and will not decode
     * @throws NbtFiles.NotWhole also for a compound without its type or data, which the cache always writes: a file
     *     zero-filled from inside one of them reads as a shorter compound
     */
    @Nullable
    private T readResourceFromFile(File file) throws IOException {
        CompoundTag nbt = file.isFile() ? NbtFiles.readWhole(file.toPath()) : AssetFile.readNbt(file);
        if (nbt == null) {
            return null;
        }
        if (!nbt.contains("data") || !nbt.getString("type").equals(resourceInstance.resource.getName())) {
            throw new NbtFiles.NotWhole(file + " has no " + resourceInstance.resource.getName() + " in it");
        }
        try {
            var resource = resourceInstance.resource.deserializeResource(nbt.get("data"), Platform.getFrozenRegistry());
            if (resource != null) return resource;
            EntityStudio.LOGGER.error("Failed to load cached {} resource from {}", kind, file);
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to load cached {} resource from {}", kind, file, e);
        }
        return null;
    }

    /** A version of a file that would not decode: its timestamp and length. */
    private record Unreadable(long modified, long length) {}

    /**
     * Drops a file that would not decode, so nothing lists or re-reads it (see {@link #getResource}). The scans leave it
     * out until it changes from {@code version}; with none, the next scan lists it again.
     */
    private synchronized void forget(IResourcePath path, File file, @Nullable Unreadable version) {
        if (version != null) {
            unreadable.put(file, version);
        }
        var paths = new LinkedHashMap<IResourcePath, File>(known);
        if (paths.remove(path) == null) {
            return;
        }
        var ordered = new ArrayList<>(order);
        ordered.remove(path);
        known = Map.copyOf(paths);
        order = List.copyOf(ordered);
        resourcesLastModified.remove(file);
    }

    /**
     * Every file of this kind, decoding each only if its value is actually taken.
     * {@code ResourceInstance.listAllResourceEntries} keeps only the keys and {@code AssetLookup.findByRef}'s name
     * fallback compares {@link #getResourceName}, so the browser and a by-name lookup run over the whole library
     * without reading a file.
     */
    @Override
    public @NotNull Iterator<Map.Entry<IResourcePath, T>> iterator() {
        var paths = order.iterator();
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return paths.hasNext();
            }

            @Override
            public Map.Entry<IResourcePath, T> next() {
                IResourcePath path = paths.next();
                return new Map.Entry<>() {
                    @Override
                    public IResourcePath getKey() {
                        return path;
                    }

                    @Override
                    public T getValue() {
                        return getResource(path);
                    }

                    @Override
                    public T setValue(T value) {
                        throw new UnsupportedOperationException("the cache is read-only");
                    }
                };
            }
        };
    }
}
