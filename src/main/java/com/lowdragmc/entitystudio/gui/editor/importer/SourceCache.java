package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import java.io.File;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The derived-resource cache — Unity Library/ analog. Each {@link SourceModel} parses into
 * {@code cache/<uuid>/{skeleton|mesh|material|animation|physics|textures}/}; each type's folders are
 * exposed to the matching resource panel through ONE {@link CacheResourceProvider} spanning
 * ALL uuids (READ-ONLY, reference-only). Validity = (source content hash, settings hash)
 * recorded in manifest.nbt.
 */
public final class SourceCache {
    private static volatile boolean initialized;

    private SourceCache() {}

    /**
     * One-time (idempotent) attach of the single read-only cache provider of each resource type.
     * The providers rescan the cache folders themselves ({@code checkAndUpdateResourceProvider},
     * polled by the resource containers), so no per-uuid registration is ever needed.
     */
    public static void init() {
        if (initialized) return;
        synchronized (SourceCache.class) {
            if (initialized) return;
            // Claim initialization BEFORE attaching. This runs from
            // SourceModelResource.buildBuiltin, i.e. while that resource's lazy ResourceInstance
            // getter is still on the stack; attaching builds the other resources' instances, and
            // CacheResourceProvider reads source-model entries, which re-enters the unset lazy
            // getter — the getter then re-runs its initializer and recurses until the stack dies.
            // Short-circuiting the re-entrant init() is what breaks that cycle.
            initialized = true;
            // ⚠️ Timed and said out loud, once. Attaching is not a registration: each provider's
            // constructor scans every source's cache folder and DECODES every file of its kind, so
            // this call is where a library's whole weight lands — on whichever thread first asks for
            // an asset, which in a world is the render thread drawing a character. It is the only
            // stall of its size in the mod and it had no number anywhere.
            long started = System.nanoTime();
            for (ImportedKind kind : ImportedKind.values()) {
                attach(kind.resource(), kind.folder);
            }
            EntityStudio.LOGGER.info(
                    "[studio] asset library built in {} ms", (System.nanoTime() - started) / 1_000_000);
            // prefabs are deliberately NOT here: they are not a browsable resource but the editor's
            // document, opened through File > Open and named by a ResourceLocation (PrefabLoader).
            // They were a resource because the project used to be something else, and the cost was
            // that only the editor's browser could find one — see EditorAssetBridge.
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
        EntityStudio.LOGGER.info(
                "[studio]   {} {} in {} ms", provider.size(), kind, (System.nanoTime() - started) / 1_000_000);
    }

    public static File sourcesDir() {
        return new File(LDLib2.getAssetsDir(), "entitystudio/sources");
    }

    public static File cacheDir(String uuid) {
        return new File(cacheRoot(), uuid);
    }

    /** Where every source's cache folder is — the one {@code cache} folder that is ours to rebuild. */
    public static File cacheRoot() {
        return new File(LDLib2.getAssetsDir(), "entitystudio/cache");
    }

    /**
     * Every source in the library checked against its file, and re-parsed where the file changed —
     * Unreal's auto-reimport, done at the moments a person would expect the library to be current:
     * opening the editor, building an example.
     *
     * <p>⚠️ Without this the check only ran when the source panel was asked (a double-click on the
     * tile), and nothing else ever asked: a corrected {@code hf_man.glb} sat on disk for an evening
     * while every character built from the library kept the old file's feet, and the scenarios,
     * which do ask, stayed green.
     *
     * <p>⚠️⚠️ <b>A stamp, not a hash.</b> {@link #ensureParsed} decides by content, which means
     * reading every byte of every model — tens to hundreds of megabytes across a real library, on
     * the thread that is drawing the editor. Here the file's length and timestamp, and the settings
     * it was imported with, are compared against what the cache recorded when it was built, and only
     * a source whose stamp moved is opened at all. A cache written before the stamp existed has none,
     * and is read once to gain one. Editing a file without moving either is the case this misses, and
     * the source panel's own double-click is still there for it.
     *
     * @return how many sources were checked
     */
    public static int checkAll() {
        int[] checked = {0};
        com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.forEachEntry(
                com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource.INSTANCE, (name, model) -> {
                    checked[0]++;
                    if (!stampMatches(model)) {
                        ensureParsed(model);
                    }
                });
        return checked[0];
    }

    /**
     * Whether the source file is the same length and age the cache was built from, and the cache was
     * built with the same settings by the same importer — the cheap half of {@link #ensureParsed}'s
     * question, answered without opening the model.
     *
     * <p>⚠️ The settings too, and they cost nothing to ask: without them a changed default (the
     * height a source lifts), or a fix to the importer, reached no library until somebody
     * double-clicked each source — the settings said one thing and every clip was the other.
     */
    private static boolean stampMatches(SourceModel source) {
        init();
        File file = new File(sourcesDir(), source.fileName());
        ModelImporter importer = ModelImporter.forFile(file);
        if (!file.isFile() || importer == null) {
            return false;
        }
        try {
            CompoundTag manifest = NbtIo.read(new File(cacheDir(source.uuid()), "manifest.nbt").toPath());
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
     * How this class lays a cache out, for the stamp below: 2 = materials bind their textures by path, 3 = materials
     * are written in the typed envelope (doc 48), the only one {@code MaterialCodec} reads, 4 = a physics asset when
     * asked for. A change here re-parses every cache written the old way, whichever importer wrote it.
     */
    private static final int LAYOUT = 4;

    /** What a cache is stamped with besides its file: the settings, which importer wrote it, and how it is laid out. */
    private static int settingsHash(SourceModel source, ModelImporter importer) {
        return (source.settings().hashCode() * 31 + importer.formatVersion()) * 31 + LAYOUT;
    }

    /**
     * Parses (or re-parses when stale) a source into its cache. Writes no prefab: dragging the source
     * into a Hierarchy builds its tree ({@link PrefabBuilder}), and the author saves that as a prefab if
     * they want one.
     */
    public static List<ImportIssue> ensureParsed(SourceModel source) {
        init(); // first import must show up too, even before the source panel was built
        List<ImportIssue> issues = new ArrayList<>();
        File file = new File(sourcesDir(), source.fileName());
        if (!file.isFile()) {
            issues.add(ImportIssue.error("source_missing", "Source file missing: " + file));
            return issues;
        }
        File dir = cacheDir(source.uuid());
        String sourceHash = hash(file);
        // ⚠️ The importer's own version is part of the key: a cache is only "still valid" if the
        // same importer would write the same files. Without it, a fix to what the importer lifts
        // (the root motion joint, say) leaves every already-imported source silently on the old
        // answer until somebody deletes its folder by hand.
        ModelImporter importer = ModelImporter.forFile(file);
        if (importer == null) {
            issues.add(ImportIssue.error("source_format", "Nothing can import " + file.getName() + "."));
            return issues;
        }
        int settingsHash = settingsHash(source, importer);
        if (!isValid(dir, sourceHash, settingsHash)) {
            deleteRecursively(dir);
            issues.addAll(parse(importer, source, file, dir, sourceHash, settingsHash));
            // derived data changed: every render cache is keyed on the identity of a mesh or a
            // texture that has just been rebuilt, so all of them are stale — not only the textures,
            // which is all this dropped before ESRenderCaches gathered them into one call
            com.lowdragmc.entitystudio.client.render.ESRenderCaches.releaseAll();
        }
        // new/changed files are picked up by the cache providers' own rescan (container-polled) —
        // but a lookup in the next half second would be answered from the index as it was BEFORE
        // this parse (AssetLookup's refresh throttle), and "import, then build from the import" is
        // one command away from here
        com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.invalidate();
        return issues;
    }

    /** Cascade removal: cache folder and the managed source file. */
    public static void remove(SourceModel source) {
        deleteRecursively(cacheDir(source.uuid()));
        File file = new File(sourcesDir(), source.fileName());
        if (file.isFile() && !file.delete()) {
            EntityStudio.LOGGER.warn("Could not delete managed source file {}", file);
        }
        // the cache providers drop the deleted folder's entries on their next rescan, which the
        // throttle must not hold off until after whoever deleted this has asked again
        com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.invalidate();
    }

    // ------------------------------------------------------------------

    private static boolean isValid(File dir, String sourceHash, int settingsHash) {
        try {
            CompoundTag manifest = NbtIo.read(new File(dir, "manifest.nbt").toPath());
            return manifest != null
                    && manifest.getString("sourceHash").equals(sourceHash)
                    && manifest.getInt("settingsHash") == settingsHash;
        } catch (Exception e) {
            return false;
        }
    }

    private static List<ImportIssue> parse(
            ModelImporter importer, SourceModel source, File file, File dir, String sourceHash, int settingsHash) {
        ImportResult converted =
                ImportPhysics.withPhysics(importer.importModel(file, source.settings()), source.settings());
        if (!converted.success()) {
            return converted.issues();
        }
        String base = ModelImporter.baseName(source.fileName());
        ImportResult result = source.settings().selection().apply(converted, base);
        try {
            // ⚠️ The textures first, so each material can be bound to its own source's file by path — by
            // name it went looking through every cache, and two models with a texture of the same name
            // drew whichever cache was listed first (doc 45 §6)
            File texturesDir = new File(dir, "textures");
            Map<String, String> textureRefs = new HashMap<>();
            for (var texture : result.textures()) {
                if (!texturesDir.isDirectory() && !texturesDir.mkdirs()) continue;
                File textureFile = new File(texturesDir, texture.fileName());
                Files.write(textureFile.toPath(), texture.data());
                textureRefs.put(texture.name(), new FilePath(textureFile).getPathWithType());
            }
            for (ImportedKind kind : ImportedKind.values()) {
                for (var asset : kind.assets(result, base)) {
                    Object value = asset.getValue() instanceof MaterialData material
                            ? ModelImport.bindTextures(material, textureRefs)
                            : asset.getValue();
                    kind.write(new File(new File(dir, kind.folder), asset.getKey() + kind.extension()), value);
                }
            }
            CompoundTag manifest = new CompoundTag();
            manifest.putString("sourceHash", sourceHash);
            manifest.putInt("settingsHash", settingsHash);
            manifest.putString("fileName", source.fileName());
            // the stamp {@link #checkAll} looks at before it decides to read the file at all
            manifest.putLong("fileLength", file.length());
            manifest.putLong("fileModified", file.lastModified());
            // per-mesh material binding (slot -> material asset name): import metadata, NOT
            // part of the mesh asset — meshes are pure geometry. Consumed by PrefabBuilder.
            CompoundTag bindings = new CompoundTag();
            for (var mesh : result.meshes()) {
                // the mesh's OWN slots, in its own order — the importer numbers them per mesh
                List<String> names = result.meshMaterials().getOrDefault(mesh.name(), List.of());
                ListTag slotNames = new ListTag();
                for (int slot = 0; slot < mesh.materialSlotCount(); slot++) {
                    slotNames.add(StringTag.valueOf(slot < names.size() ? names.get(slot) : ""));
                }
                bindings.put(mesh.name(), slotNames);
            }
            manifest.put("meshMaterials", bindings);
            manifest.put("contents", contentsTag(converted, base));
            NbtIo.write(manifest, new File(dir, "manifest.nbt").toPath());
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write cache for {}", source.fileName(), e);
            return List.of(ImportIssue.error("cache_write_failed", "Cannot write cache: " + e.getMessage()));
        }
        return result.issues();
    }

    /**
     * Everything the file holds, per kind, <b>whether or not the source writes it</b> — so a source's
     * Inspector can offer back what was left out without converting the model again to find out.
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
     * What the source's file held the last time it was imported, per kind, in import order —
     * including what its selection leaves out. Empty when the source has not been imported by an
     * editor that records it.
     */
    public static Map<ImportedKind, List<String>> contentsOf(SourceModel source) {
        Map<ImportedKind, List<String>> contents = new EnumMap<>(ImportedKind.class);
        try {
            CompoundTag manifest = NbtIo.read(new File(cacheDir(source.uuid()), "manifest.nbt").toPath());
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

    private static void deleteRecursively(File dir) {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        if (dir.exists() && !dir.delete()) {
            EntityStudio.LOGGER.warn("Could not delete {}", dir);
        }
    }
}
