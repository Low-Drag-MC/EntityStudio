package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceProviderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The ONE read-only provider per resource type over the whole derived-resource cache: it
 * enumerates {@code cache/<uuid>/<kind>/*.nbt} across ALL source uuids (Unity Library/ analog),
 * so a single instance attached as a builtin provider exposes every parsed sub-resource of its
 * kind to the matching resource panel.
 *
 * <p>Read-only by design — cache content is reference-only: {@link #addResource} refuses,
 * {@link #removeResource} returns null, and rename/edit/remove are disabled in the UI. The cache
 * is (re)generated exclusively by {@link SourceCache}.
 *
 * <p>Runtime-only: attached via {@link ResourceInstance#addBuiltinProvider} and therefore never
 * written to the resource meta file — {@link ResourceInstance} only serializes CUSTOM providers
 * ({@link #serializeNBT()} additionally returns null as a belt-and-braces guard).
 *
 * <p>Files use {@link FileResourceProvider}'s on-disk wrapper {@code {type: <resource name>,
 * data: <payload>}}; values are cached and invalidated per-file via {@code lastModified}.
 * {@link #checkAndUpdateResourceProvider()} rescans the uuid folders whenever a container polls it
 * (about once a second), so freshly imported sources show up without a restart.
 */
public final class CacheResourceProvider<T> implements IResourceProvider<T> {
    private final ResourceInstance<T> resourceInstance;
    /** {@code <gamedir>/ldlib2/assets/entitystudio/cache} — parent of all uuid folders. */
    private final File cacheRoot;
    /** Sub-folder inside each uuid folder holding this type: "skeleton"/"mesh"/"material"/"animation". */
    private final String kind;
    private final String resourceSuffix;

    /**
     * <b>Decoded values, filled on demand</b> — not the list of what exists, which is
     * {@link #known}.
     *
     * <p>⚠️⚠️⚠️ It used to be filled by the scan, so attaching this provider decoded every file of
     * its kind. Measured on the dev library: <b>11.8 s on the render thread</b>, of which 10.8 s was
     * 261 animation clips at ~41 ms each — and the scan runs from
     * {@code EditorAssetBridge.LibraryResolver.ensureLibrary}, which is reached by the <i>first
     * asset a character resolves</i>. So joining a world wearing a prefab froze the client for
     * eleven seconds to decode 260 clips it was not going to play.
     *
     * <p>Concurrent because the decode now happens on whichever thread asked, while the scan runs on
     * the screen tick.
     */
    private final Map<IResourcePath, T> contents = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<File, Long> resourcesLastModified = new LinkedHashMap<>();
    /**
     * Every file of this kind, in scan order — <b>what exists</b>, as opposed to what has been
     * decoded. An immutable snapshot replaced by the scan, so a reader on another thread never walks
     * a map the scan is writing to.
     */
    private volatile Map<IResourcePath, File> known = Map.of();
    /** {@link #known}'s order, kept separately because an immutable map does not promise one. */
    private volatile java.util.List<IResourcePath> order = java.util.List.of();
    /**
     * Display-name overrides for plain-name collisions across sources: the first file (sorted
     * uuid order) keeps the plain name — legacy name references stay valid — and later ones
     * show as {@code "name (source model)"}. All of them coexist as resources (unique paths).
     */
    private final Map<IResourcePath, String> displayNames = new LinkedHashMap<>();
    /** uuid dir → source model display name, rebuilt lazily on misses. */
    private final Map<String, String> sourceNamesByUuid = new HashMap<>();
    /** Whether {@link #sourceName} has already paid for a full listing during this scan. */
    private boolean sourceNamesListedThisScan;

    public CacheResourceProvider(ResourceInstance<T> resourceInstance, String kind) {
        this.resourceInstance = resourceInstance;
        this.cacheRoot = new File(LDLib2.getAssetsDir(), "entitystudio/cache");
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

    /** A cache path of this kind: {@code <cacheRoot>/<uuid>/<kind>/<name><suffix>}. */
    public boolean supportResourcePath(IResourcePath path) {
        if (path instanceof FilePath filePath && filePath.file.getName().endsWith(resourceSuffix)) {
            var kindDir = filePath.file.getParentFile();
            if (kindDir == null || !kind.equals(kindDir.getName())) return false;
            var uuidDir = kindDir.getParentFile();
            return uuidDir != null && cacheRoot.equals(uuidDir.getParentFile());
        }
        return false;
    }

    /** How many files of this kind the cache holds — what the startup log reports. */
    public int size() {
        return order.size();
    }

    @Override
    public boolean hasResource(IResourcePath key) {
        return known.containsKey(key);
    }

    /**
     * The asset at {@code path}, decoded the first time it is asked for.
     *
     * <p>⚠️ A file that fails to decode is <b>dropped from the listing</b> rather than retried on
     * every call: that is what the eager scan did (it only recorded a file whose decode succeeded),
     * and without it a corrupt clip would be re-read and re-logged by every frame that resolves it.
     * The next scan picks it up again if it changes on disk.
     */
    @Override
    public @Nullable T getResource(IResourcePath path) {
        T decoded = contents.get(path);
        if (decoded != null) {
            return decoded;
        }
        File file = known.get(path);
        if (file == null) {
            return null;
        }
        T read = readResourceFromFile(file);
        if (read == null) {
            forget(path, file);
            return null;
        }
        T raced = contents.putIfAbsent(path, read);
        return raced != null ? raced : read;
    }

    /**
     * What has been decoded, without decoding anything — what LDLib2 asks when it looks for where a value
     * lives, so that finding one does not decode every file in front of it.
     */
    @Override
    public @Nullable T getLoadedResource(IResourcePath path) {
        return contents.get(path);
    }

    /**
     * Only used by add/copy flows this provider refuses anyway; the path is intentionally NOT a
     * valid cache location (no uuid/kind segment) so nothing can be smuggled into the cache.
     */
    @Override
    public IResourcePath createSubPath(String name) {
        return new FilePath(new File(cacheRoot, name + resourceSuffix));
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

    /** File name without the type suffix — the legacy name-reference key. */
    private String plainName(File file) {
        var fileName = file.getName();
        return fileName.substring(0, fileName.length() - resourceSuffix.length());
    }

    /**
     * The source model's display name for a cache uuid folder (falls back to a uuid prefix).
     *
     * <p>⚠️⚠️ <b>Listing costs a full decode of every source model</b>, and this used to do it once
     * per uuid it had not seen — nine passes on the dev library, which was <b>most of what the scan
     * still cost</b> after the decoding was made lazy (849 ms of 869). Once per scan is enough: a
     * uuid imported while the game is running gets its prefix for one screen tick and its real name
     * on the next.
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
            var instance = com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource.INSTANCE
                    .getResourceInstance();
            for (var entry : instance.listAllResourceEntries()) {
                var source = entry.getResource();
                if (source != null) {
                    sourceNamesByUuid.put(source.uuid(), entry.getResourceName());
                }
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.debug("cannot resolve source model names for cache labels", e);
        }
        return sourceNamesByUuid.computeIfAbsent(uuid,
                key -> key.length() > 8 ? key.substring(0, 8) : key);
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
     * ⚠️ Overridden because the default is <b>true</b>, and the default was quietly wrong here.
     *
     * <p>{@code ResourceProviderContainer.copyResource} would offer "Copy" on a cache asset, run
     * it, ask {@link #createSubPath} for a destination — which deliberately is not a valid cache
     * location — and then get {@code false} back from {@link #addResource}. Nothing was copied and
     * nothing said so; worse, the undo entry had already been pushed, so the history listed an edit
     * that never happened.
     *
     * <p>{@code BuiltinResourceProvider} has always overridden this. This one had every other
     * mutator locked down and only this one missing, which is how it went unnoticed: the panel
     * looked read-only.
     *
     * <p>Copying a cache asset is a real thing to want — that is what a clip editor's "Create
     * Editable Copy" is for. It just cannot be a copy <i>into here</i>.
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
     * Rescans {@code cache/*}{@code /<kind>/*<suffix>} — called every screen tick by the
     * resource container. Detects added/changed/removed files via {@code lastModified}, keeping
     * loaded values cached otherwise. Uuid folders are visited in sorted order so duplicate plain
     * names resolve deterministically: the first wins, later ones are skipped.
     *
     * @return true if anything changed (the container then reloads its UI).
     */
    @Override
    public boolean checkAndUpdateResourceProvider() {
        try {
            sourceNamesListedThisScan = false;
            var changed = false;
            var found = new HashSet<File>();
            var claimedNames = new HashMap<String, File>();
            // built fresh and published at the end, so a reader on another thread only ever sees a
            // complete list — see the note on `known`
            var paths = new HashMap<IResourcePath, File>();
            var ordered = new java.util.ArrayList<IResourcePath>();
            var uuidDirs = cacheRoot.listFiles(File::isDirectory);
            if (uuidDirs != null) {
                Arrays.sort(uuidDirs, Comparator.comparing(File::getName));
                for (var uuidDir : uuidDirs) {
                    var files = new File(uuidDir, kind).listFiles((dir, name) -> name.endsWith(resourceSuffix));
                    if (files == null) continue;
                    Arrays.sort(files, Comparator.comparing(File::getName));
                    for (var file : files) {
                        var path = new FilePath(file);
                        var plain = plainName(file);
                        // colliding plain names all coexist (unique paths); the first keeps the
                        // plain display name, later ones are tagged with their source model
                        var owner = claimedNames.putIfAbsent(plain, file);
                        if (owner == null || owner.equals(file)) {
                            if (displayNames.remove(path) != null) {
                                changed = true; // collision resolved — back to the plain name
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
                        long stamp = file.lastModified();
                        if (seen != null && seen == stamp) {
                            continue;
                        }
                        // new, or rewritten on disk: forget what was decoded from the old bytes.
                        // ⚠️ Nothing is read here — see the note on `contents`.
                        contents.remove(path);
                        resourcesLastModified.put(file, stamp);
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
                    displayNames.remove(new FilePath(file));
                }
                changed = true;
            }
            // published together and only after the walk, so `known.get(path)` and the listing
            // always agree with each other
            known = Map.copyOf(paths);
            order = java.util.List.copyOf(ordered);
            if (changed) {
                resourceInstance.clearCache();
            }
            return changed;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to rescan cache provider {} under {}", kind, cacheRoot, e);
            return false;
        }
    }

    /** Same wrapper handling as {@link FileResourceProvider}: {@code {type,data}} with type checked. */
    @Nullable
    private T readResourceFromFile(File file) {
        try {
            var nbt = NbtIo.read(file.toPath());
            if (nbt != null && nbt.getString("type").equals(resourceInstance.resource.getName())) {
                var resource = resourceInstance.resource.deserializeResource(nbt.get("data"), Platform.getFrozenRegistry());
                if (resource != null) return resource;
            }
            EntityStudio.LOGGER.error("Failed to load cached {} resource from {}", kind, file);
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to load cached {} resource from {}", kind, file, e);
        }
        return null;
    }

    /**
     * Drops a file that would not decode, so nothing lists it and nothing re-reads it — see
     * {@link #getResource}. The next scan re-adds it if it changes on disk.
     */
    private void forget(IResourcePath path, File file) {
        var paths = new LinkedHashMap<IResourcePath, File>(known);
        if (paths.remove(path) == null) {
            return;
        }
        var ordered = new java.util.ArrayList<>(order);
        ordered.remove(path);
        known = Map.copyOf(paths);
        order = java.util.List.copyOf(ordered);
        resourcesLastModified.remove(file);
    }

    /**
     * Every file of this kind, <b>decoding each only if its value is actually taken</b>.
     *
     * <p>{@code ResourceInstance.listAllResourceEntries} walks this and keeps only the keys, and
     * {@code AssetLookup.findByRef}'s name fallback compares {@link #getResourceName} — so the
     * browser and a by-name lookup both run over the whole library without reading a single file.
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
