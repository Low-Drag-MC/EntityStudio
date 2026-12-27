package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ESRenderCaches;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.FileUtility;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The derived-resource cache, Unity's {@code Library/}. Each {@link SourceModel} parses into
 * {@code cache/<uuid>/{skeleton|mesh|material|animation|physics|textures}/}; each type's folders are exposed to the
 * matching resource panel through one read-only {@link CacheResourceProvider} spanning all uuids. Validity is (source
 * content hash, settings hash) recorded in manifest.nbt, where the settings hash also covers the importer's format
 * version and this class's layout.
 */
public final class SourceCache {
    private static volatile boolean initialized;

    private SourceCache() {}

    /**
     * One-time (idempotent) attach of the single read-only cache provider of each resource type. The providers rescan
     * the cache folders themselves ({@code checkAndUpdateResourceProvider}, polled by the resource containers), so no
     * per-uuid registration is needed.
     */
    public static void init() {
        if (initialized) return;
        synchronized (SourceCache.class) {
            if (initialized) return;
            // Claim initialization before attaching. This runs from SourceModelResource.buildBuiltin, while that
            // resource's lazy ResourceInstance getter is still on the stack; attaching builds the other resources'
            // instances, and CacheResourceProvider reads source-model entries, which re-enters the unset getter and
            // recurses until the stack dies. Short-circuiting the re-entrant init() breaks the cycle.
            initialized = true;
            // Timed and logged once. Attaching is not just a registration: each provider's constructor scans every
            // source's cache folder (files are decoded on demand, see CacheResourceProvider), on whichever thread first
            // asks for an asset, which in a world is the render thread drawing a character.
            long started = System.nanoTime();
            for (ImportedKind kind : ImportedKind.values()) {
                attach(kind.resource(), kind.folder);
            }
            EntityStudio.LOGGER.info(
                    "[studio] asset library built in {} ms", (System.nanoTime() - started) / 1_000_000);
            // prefabs are deliberately not here: they are not a browsable resource but the editor's document, opened
            // through File > Open and named by a ResourceLocation (PrefabLoader). As a resource only the editor's
            // browser could find one (see EditorAssetBridge).
        }
    }

    /** The type's read-only provider over every source's cache, or null for a type the cache does not hold. */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <T> CacheResourceProvider<T> providerOf(Resource<T> resource) {
        for (var providers :
                resource.getResourceInstance().getBuiltinProviders().values()) {
            for (var provider : providers) {
                if (provider instanceof CacheResourceProvider<?> cache) {
                    return (CacheResourceProvider<T>) cache;
                }
            }
        }
        return null;
    }

    private static <T> void attach(Resource<T> resource, String kind) {
        long started = System.nanoTime();
        var instance = resource.getResourceInstance();
        var provider = new CacheResourceProvider<>(instance, kind);
        instance.addBuiltinProvider(provider);
        // LDLib2 offers each folder of a mod's that holds files of a type, its cache's among them: those files are
        // this provider's, and listed twice they would be two of everything
        List<IResourceProvider<T>> listedTwice = new ArrayList<>();
        for (var providers : instance.getBuiltinProviders().values()) {
            for (var other : providers) {
                if (other instanceof FileResourceProvider<T> files && ClipFiles.isInsideCache(files.resourceLocation)) {
                    listedTwice.add(other);
                }
            }
        }
        listedTwice.forEach(instance::removeBuiltinProvider);
        EntityStudio.LOGGER.info(
                "[studio]   {} {} in {} ms", provider.size(), kind, (System.nanoTime() - started) / 1_000_000);
    }

    /** {@code es}'s managed model files: where its examples find theirs. */
    public static File sourcesDir() {
        return AssetFolders.importSources(AssetFolders.IMPORT_NAMESPACE);
    }

    /** The managed copy of a source's model file. */
    public static File sourceFile(SourceModel source) {
        return new File(AssetFolders.importSources(source.namespace()), source.fileName());
    }

    /** The cache folder of the source {@code uuid} in {@code es}. */
    public static File cacheDir(String uuid) {
        return new File(cacheRoot(), uuid);
    }

    public static File cacheDir(SourceModel source) {
        return new File(AssetFolders.importCache(source.namespace()), source.uuid());
    }

    /** Where every {@code es} source's cache folder is. */
    public static File cacheRoot() {
        return AssetFolders.importCache(AssetFolders.IMPORT_NAMESPACE);
    }

    /** Every namespace's cache folder ({@link AssetFolders#importCaches}), {@code es}'s first. */
    public static List<File> cacheRoots() {
        return AssetFolders.importCaches();
    }

    /** Whether {@code dir} is one of the {@link #cacheRoots}. */
    public static boolean isCacheRoot(@Nullable File dir) {
        if (dir == null) {
            return false;
        }
        Path path = dir.getAbsoluteFile().toPath().normalize();
        for (File root : cacheRoots()) {
            if (path.equals(root.getAbsoluteFile().toPath().normalize())) {
                return true;
            }
        }
        return false;
    }

    /**
     * What a mod's jar ships, imported by its author: its cache, or some of it, is only in the packs ({@link AssetFiles}).
     * Never parsed again here, nor deleted.
     */
    public static boolean isReadOnly(SourceModel source) {
        return AssetFiles.holdsPacked(cacheDir(source));
    }

    /**
     * The files in one folder of a cache ({@link ImportedKind#folder}) whose names end with {@code suffix}, sorted by
     * name, through the layers: a mod's jar ships its cache.
     */
    public static File[] cached(File cacheDir, String folder, String suffix) {
        List<File> found = new ArrayList<>();
        for (FileUtility.DirEntry entry : AssetFiles.list(new File(cacheDir, folder))) {
            if (entry.regularFile() && entry.file().getName().endsWith(suffix)) {
                found.add(entry.file());
            }
        }
        found.sort(Comparator.comparing(File::getName));
        return found.toArray(File[]::new);
    }

    /** The first of {@link #cached} in a source's cache, or null when there is none. */
    @Nullable
    public static File firstCached(SourceModel source, String folder, String suffix) {
        File[] files = cached(cacheDir(source), folder, suffix);
        return files.length == 0 ? null : files[0];
    }

    /**
     * Every source in the library checked against its file, and re-parsed where the file changed: Unreal's
     * auto-reimport, at the moments a person expects the library to be current (opening the editor, building an
     * example). Before this the check only ran on a double-click of the source tile, so a corrected model on disk went
     * unseen by every character built from the library.
     *
     * <p>A stamp, not a hash: {@link #ensureParsed} decides by content, which reads every byte of every model (tens to
     * hundreds of megabytes) on the thread drawing the editor. Here the file's length and timestamp and the settings
     * hash are compared against what the cache recorded, and only a source whose stamp moved is opened. A cache with
     * no stamp always takes the full check. Editing a file without moving length or timestamp is missed; the source
     * panel's double-click still covers it.
     *
     * @return how many sources were checked
     */
    public static int checkAll() {
        int[] checked = {0};
        AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, model) -> {
            if (isReadOnly(model)) {
                return;
            }
            checked[0]++;
            if (!stampMatches(model)) {
                ensureParsed(model);
            }
        });
        return checked[0];
    }

    /**
     * Whether the source file is the same length and age the cache was built from, and the cache was built with the
     * same settings: the cheap half of {@link #ensureParsed}'s question, without opening the model. The settings too,
     * at no cost: a setting changed on a source re-imports it at once.
     */
    private static boolean stampMatches(SourceModel source) {
        init();
        File file = sourceFile(source);
        ModelImporter importer = ModelImporter.forFile(file);
        if (!file.isFile() || importer == null) {
            return false;
        }
        try {
            CompoundTag manifest = NbtFiles.read(new File(cacheDir(source), MANIFEST).toPath());
            return manifest != null
                    && manifest.contains("fileLength")
                    && manifest.getLong("fileLength") == file.length()
                    && manifest.getLong("fileModified") == file.lastModified()
                    && manifest.getInt("settingsHash") == settingsHash(source, importer);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * How this class lays a cache out, for the stamp below, fixed for good as {@link ModelImporter#formatVersion} is:
     * a cache already written is never re-parsed for an update, so a change to the layout has to read the old one
     * too. Until then: 2 = materials bind their textures by path, 3 = materials are written in the typed envelope (doc
     * 48), the only one {@code MaterialCodec} reads, 4 = a physics asset when asked for.
     */
    private static final int LAYOUT = 5;

    private static final String MANIFEST = "manifest.nbt";

    /**
     * What a cache is stamped with besides its file: the settings. The importer's number and the layout are fixed and
     * stay in only so that the caches stamped when they still changed match.
     */
    private static int settingsHash(SourceModel source, ModelImporter importer) {
        return (source.settings().stamp() * 31 + importer.formatVersion()) * 31 + LAYOUT;
    }

    /**
     * Parses (or re-parses when stale) a source into its cache. Writes no prefab: dragging the source into a Hierarchy
     * builds its tree ({@link PrefabBuilder}), and the author saves that as a prefab if they want one.
     *
     * <p>What a mod's jar ships is left as its author parsed it ({@link #isReadOnly}): its cache is read from the jar,
     * and every reference in it points there.
     */
    public static List<ImportIssue> ensureParsed(SourceModel source) {
        init(); // first import must show up too, even before the source panel was built
        List<ImportIssue> issues = new ArrayList<>();
        if (isReadOnly(source)) {
            return issues;
        }
        File file = sourceFile(source);
        if (!file.isFile()) {
            issues.add(ImportIssue.error("source_missing", "Source file missing: " + file));
            return issues;
        }
        File dir = cacheDir(source);
        String sourceHash = hash(file);
        ModelImporter importer = ModelImporter.forFile(file);
        if (importer == null) {
            issues.add(ImportIssue.error("source_format", "Nothing can import " + file.getName() + "."));
            return issues;
        }
        int settingsHash = settingsHash(source, importer);
        if (!isValid(dir, sourceHash, settingsHash)) {
            CacheFileWork.deleteRecursively(dir);
            issues.addAll(parse(source, file, dir, sourceHash, settingsHash));
            // derived data changed: every render cache is keyed on the identity of a mesh or texture that has just been
            // rebuilt, so all of them are stale, not only the textures
            ESRenderCaches.releaseAll();
            // and what is kept preloaded is warmed again
            ESPreload.reloaded(true);
        }
        // new / changed files are picked up by the cache providers' own rescan, but a lookup in the next half second
        // would be answered from the index as it was before this parse (AssetLookup's refresh throttle), and "import,
        // then build from the import" is one command away
        AssetLookup.invalidate();
        return issues;
    }

    /** Cascade removal: cache folder and the managed source file. Neither of what a mod ships ({@link #isReadOnly}). */
    public static void remove(SourceModel source) {
        if (isReadOnly(source)) {
            return;
        }
        CacheFileWork.deleteRecursively(cacheDir(source));
        File file = sourceFile(source);
        if (file.isFile() && !file.delete()) {
            EntityStudio.LOGGER.warn("Could not delete managed source file {}", file);
        }
        // the cache providers drop the deleted folder's entries on their next rescan, which the throttle must not hold
        // off until after whoever deleted this has asked again
        AssetLookup.invalidate();
    }

    /**
     * A file of a source's cache is not whole. The cache is not waited on to reach the disk, so a crash just after an
     * import can leave a file cut short or zero-filled behind a manifest that reads whole: the manifest's stamp is
     * taken off, and the next check ({@link #checkAll}, the source's Check Again) parses the source again. What its
     * manifest says the source holds stays for the Inspector until then.
     */
    static synchronized void unreadable(File file) {
        File kindDir = file.getParentFile();
        File dir = kindDir == null ? null : kindDir.getParentFile();
        if (dir == null || !isCacheRoot(dir.getParentFile()) || !MARKED.add(dir.getName())) {
            return;
        }
        File manifestFile = new File(dir, MANIFEST);
        if (AssetFiles.isReadOnly(manifestFile)) {
            return;
        }
        try {
            CompoundTag manifest = NbtFiles.read(manifestFile.toPath());
            if (manifest == null || !manifest.contains("sourceHash")) {
                return;
            }
            manifest.remove("sourceHash");
            manifest.remove("fileLength");
            NbtFiles.writeReplacing(manifest, manifestFile.toPath(), false);
            EntityStudio.LOGGER.warn("[es] {} is not whole: its source is imported again at the next check", file);
        } catch (IOException e) {
            MARKED.remove(dir.getName());
            EntityStudio.LOGGER.warn("[es] cannot mark the cache of {} to be imported again", file, e);
        }
    }

    /** The caches, by their source's uuid, {@link #unreadable} has marked since each was last written. */
    private static final Set<String> MARKED = ConcurrentHashMap.newKeySet();

    // ------------------------------------------------------------------

    private static boolean isValid(File dir, String sourceHash, int settingsHash) {
        try {
            CompoundTag manifest = NbtFiles.read(new File(dir, MANIFEST).toPath());
            return manifest != null
                    && manifest.getString("sourceHash").equals(sourceHash)
                    && manifest.getInt("settingsHash") == settingsHash;
        } catch (Exception e) {
            return false;
        }
    }

    /** Converted as the import dialog converts it ({@link ModelImport#scan}), so the two cannot make different things. */
    private static List<ImportIssue> parse(
            SourceModel source, File file, File dir, String sourceHash, int settingsHash) {
        ImportResult converted = ModelImport.scan(file, source.settings()).result();
        if (!converted.success()) {
            return converted.issues();
        }
        String base = ModelImporter.baseName(source.fileName());
        List<ImportIssue> issues = new ArrayList<>(converted.issues());
        ImportResult result = ModelImport.picked(
                converted, source.settings(), source.settings().selection(), base, issues);
        try {
            // textures first, so each material can be bound to its own source's file by path: by name it searched every
            // cache, and two models with a same-named texture drew whichever cache was listed first (doc 45 §6)
            File texturesDir = new File(dir, "textures");
            Map<String, String> textureRefs = new HashMap<>();
            for (var texture : result.textures()) {
                if (!texturesDir.isDirectory() && !texturesDir.mkdirs()) continue;
                File textureFile = new File(texturesDir, texture.fileName());
                // waited on, unlike the files after: nothing finds a picture cut short and has its source parsed again
                Files.write(
                        textureFile.toPath(),
                        texture.data(),
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE,
                        StandardOpenOption.SYNC);
                textureRefs.put(texture.name(), new FilePath(textureFile).getPathWithType());
            }
            String skeletonRef = "";
            List<CacheFileWork.Write> writes = new ArrayList<>();
            for (ImportedKind kind : ImportedKind.values()) {
                for (var asset : kind.assets(result, base)) {
                    File outFile = new File(new File(dir, kind.folder), asset.getKey() + kind.extension());
                    Object value = asset.getValue();
                    if (value instanceof MaterialData material) {
                        value = ModelImport.bindTextures(material, textureRefs);
                    } else if (value instanceof com.lowdragmc.entitystudio.core.clip.Clip clip) {
                        if (!skeletonRef.isEmpty() && clip.skeletonRef().isEmpty()) {
                            clip = clip.withSkeletonRef(skeletonRef);
                        }
                        // what the author set on the clip outlives the import that rewrites it
                        value = source.clips().apply(asset.getKey(), clip);
                    }
                    Object written = value;
                    writes.add(new CacheFileWork.Write(outFile, () -> kind.writeCached(outFile, written)));
                    if (kind == ImportedKind.SKELETON && skeletonRef.isEmpty()) {
                        skeletonRef = new FilePath(outFile).getPathWithType();
                    }
                }
            }
            CacheFileWork.writeAll(writes);
            CompoundTag manifest = new CompoundTag();
            manifest.putString("sourceHash", sourceHash);
            manifest.putInt("settingsHash", settingsHash);
            manifest.putString("fileName", source.fileName());
            // the stamp {@link #checkAll} looks at before it decides to read the file at all
            manifest.putLong("fileLength", file.length());
            manifest.putLong("fileModified", file.lastModified());
            // per-mesh material binding (slot -> material asset name): import metadata, not part of the mesh asset
            // (meshes are pure geometry). Consumed by PrefabBuilder.
            CompoundTag bindings = new CompoundTag();
            for (var mesh : result.meshes()) {
                // the mesh's own slots, in its own order: the importer numbers them per mesh
                List<String> names = result.meshMaterials().getOrDefault(mesh.name(), List.of());
                ListTag slotNames = new ListTag();
                for (int slot = 0; slot < mesh.materialSlotCount(); slot++) {
                    slotNames.add(StringTag.valueOf(slot < names.size() ? names.get(slot) : ""));
                }
                bindings.put(mesh.name(), slotNames);
            }
            manifest.put("meshMaterials", bindings);
            manifest.put("contents", contentsTag(converted, base));
            putMeshGroups(manifest, converted, base);
            // nothing written before it when nothing is picked
            Files.createDirectories(dir.toPath());
            NbtFiles.writeUnsynced(manifest, new File(dir, MANIFEST).toPath());
            MARKED.remove(dir.getName());
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write cache for {}", source.fileName(), e);
            return List.of(ImportIssue.error("cache_write_failed", "Cannot write cache: " + e.getMessage()));
        }
        return issues;
    }

    /**
     * Everything the file holds, per kind, whether or not the source writes it, so a source's Inspector can offer back
     * what was left out without converting the model again.
     */
    private static CompoundTag contentsTag(ImportResult converted, String baseName) {
        CompoundTag contents = new CompoundTag();
        for (ImportedKind kind : ImportedKind.values()) {
            ListTag names = new ListTag();
            kind.names(converted, baseName).forEach(name -> names.add(StringTag.valueOf(name)));
            contents.put(kind.folder, names);
        }
        return contents;
    }

    /**
     * What the source's file held the last time it was imported, per kind, in import order, including what its
     * selection leaves out. Empty when the source has not been imported by an editor that records it.
     */
    public static Map<ImportedKind, List<String>> contentsOf(SourceModel source) {
        Map<ImportedKind, List<String>> contents = new EnumMap<>(ImportedKind.class);
        try {
            CompoundTag manifest = AssetFile.readNbt(new File(cacheDir(source), MANIFEST));
            if (manifest == null || !manifest.contains("contents", Tag.TAG_COMPOUND)) {
                return contents;
            }
            CompoundTag tag = manifest.getCompound("contents");
            for (ImportedKind kind : ImportedKind.values()) {
                List<String> names = new ArrayList<>();
                for (Tag name : tag.getList(kind.folder, Tag.TAG_STRING)) {
                    names.add(name.getAsString());
                }
                contents.put(kind, names);
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.debug("no manifest for source {}", source.fileName(), e);
        }
        return contents;
    }

    /**
     * The node each listed mesh sits under, as the paths there are ({@code groupPaths}, each once) and per mesh of
     * {@code contents} an index into them ({@code meshGroups}, -1 for none): a scene's parts mostly share their groups,
     * and a path per mesh would put the same string into the manifest thousands of times, read whenever the source is.
     */
    private static void putMeshGroups(CompoundTag manifest, ImportResult converted, String baseName) {
        Map<String, String> pathOf = ModelImport.groupPaths(converted);
        List<String> meshes = ImportedKind.MESH.names(converted, baseName);
        Map<String, Integer> indexOf = new HashMap<>();
        ListTag paths = new ListTag();
        int[] groups = new int[meshes.size()];
        for (int i = 0; i < groups.length; i++) {
            String path = pathOf.get(meshes.get(i));
            groups[i] = path == null
                    ? -1
                    : indexOf.computeIfAbsent(path, p -> {
                        paths.add(StringTag.valueOf(p));
                        return paths.size() - 1;
                    });
        }
        manifest.put("groupPaths", paths);
        manifest.putIntArray("meshGroups", groups);
    }

    /**
     * Per mesh under a node in the source's file, that node's {@link MeshGroup#path}, as the last import found it.
     * Empty for a cache written before the groups were recorded: its rows show names only until it is next imported.
     */
    public static Map<String, String> meshGroupsOf(SourceModel source) {
        Map<String, String> groups = new HashMap<>();
        try {
            CompoundTag manifest = AssetFile.readNbt(new File(cacheDir(source), MANIFEST));
            if (manifest == null) {
                return groups;
            }
            ListTag meshes = manifest.getCompound("contents").getList(ImportedKind.MESH.folder, Tag.TAG_STRING);
            ListTag paths = manifest.getList("groupPaths", Tag.TAG_STRING);
            int[] indices = manifest.getIntArray("meshGroups");
            if (indices.length != meshes.size()) {
                return groups;
            }
            for (int i = 0; i < indices.length; i++) {
                if (indices[i] >= 0 && indices[i] < paths.size()) {
                    groups.put(meshes.getString(i), paths.getString(indices[i]));
                }
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.debug("no manifest for source {}", source.fileName(), e);
        }
        return groups;
    }

    private static String hash(File file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] bytes = Files.readAllBytes(file.toPath());
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest(bytes)) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return "unhashable-" + file.length() + "-" + file.lastModified();
        }
    }
}
