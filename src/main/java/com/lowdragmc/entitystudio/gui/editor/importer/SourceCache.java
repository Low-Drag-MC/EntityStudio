package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.io.AssetNames;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ImportedIds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import com.lowdragmc.lowdraglib2.Platform;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The derived-resource cache — Unity Library/ analog. Each {@link SourceModel} parses into
 * {@code cache/<uuid>/{skeleton|mesh|material|animation|textures}/}; each type's folders are
 * exposed to the matching resource panel through ONE {@link CacheResourceProvider} spanning
 * ALL uuids (READ-ONLY, reference-only). Validity = (source content hash, settings hash)
 * recorded in manifest.nbt.
 */
public final class SourceCache {
    private static volatile boolean initialized;

    private SourceCache() {
    }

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
            attach(SkeletonResource.INSTANCE, "skeleton");
            attach(MeshResource.INSTANCE, "mesh");
            attach(MaterialResource.INSTANCE, "material");
            attach(ClipResource.INSTANCE, "animation");
            EntityStudio.LOGGER.info("[studio] asset library built in {} ms",
                    (System.nanoTime() - started) / 1_000_000);
            // prefabs are deliberately NOT here: they are not a browsable resource but the editor's
            // document, opened through File > Open and named by a ResourceLocation (PrefabLoader).
            // They were a resource because the project used to be something else, and the cost was
            // that only the editor's browser could find one — see EditorAssetBridge.
        }
    }

    private static <T> void attach(Resource<T> resource, String kind) {
        long started = System.nanoTime();
        var instance = resource.getResourceInstance();
        var provider = new CacheResourceProvider<>(instance, kind);
        instance.addBuiltinProvider(provider);
        EntityStudio.LOGGER.info("[studio]   {} {} in {} ms", provider.size(), kind,
                (System.nanoTime() - started) / 1_000_000);
    }

    public static File sourcesDir() {
        return new File(LDLib2.getAssetsDir(), "entitystudio/sources");
    }

    public static File cacheDir(String uuid) {
        return new File(LDLib2.getAssetsDir(), "entitystudio/cache/" + uuid);
    }

    /**
     * Writes what an import makes of a freshly parsed source (design doc 17 Q2, doc 42 §8): its
     * <b>model prefab</b>, every time, and a <b>default prefab</b> — a variant of the model — when
     * there is none yet.
     *
     * <p>{@code PrefabBuilder} already produces exactly the tree a character needs — a renderer per
     * mesh, an animation component, the authored unit height — it simply had nowhere to put it.
     * Landing it as a real {@code .esprefab} is what makes "import a model, get something an entity
     * can reference" true without any special-case code downstream.
     *
     * <p>The model prefab is derived data, as the cache is, so it is written again whenever what it
     * says changed. The default prefab is where an author starts and is never overwritten once a
     * person has saved it. The one exception is a file an import wrote at an older format version or
     * import generation <b>and nobody has saved since</b>, which the importer can reproduce exactly —
     * see {@link PrefabFile#mayBeRegenerated}. ⚠️ It used to be any older file at this path, which is
     * how a version bump would have overwritten the prefab an author built on top of the import.
     */
    private static void ensureDefaultPrefab(SourceModel source) {
        String raw = ModelImporter.baseName(source.fileName());
        String base = PrefabLoader.nameFrom(raw);
        if (base == null) {
            // said once and skipped, rather than transliterated into a name the author would not
            // recognise or be able to search for. The model still imports; what is not written is
            // the free default prefab, which the author can make and name themselves
            EntityStudio.LOGGER.warn("[studio] no default prefab for '{}' — {}",
                    raw, PrefabLoader.NAMING_RULE);
            return;
        }
        // the builder parents what it makes under the object it is given; the prefab's root IS that
        // model root, so the unit height and the animation component are on the root an entity sees.
        // Null = nothing renderable in this source, which is not an error
        ESObject built = PrefabBuilder.instantiate(new ESObject(base), source);
        if (built == null) {
            return;
        }
        built.setParent(null, false);
        // through the editor's library when there is one: writing there drops every template built
        // from the file, so a document holding a variant of the model sees the re-import at once
        PrefabUtility.Library library = PrefabAssets.client().prefabLibrary();
        if (library == null) {
            library = new PrefabLoader.Cache();
        }
        ResourceLocation modelId = modelPrefabId(base);
        if (!writeModelPrefab(modelId, ImportedIds.assign(built, source.uuid()), library, source, raw)) {
            return;
        }
        var id = PrefabLoader.defaultId(base);
        File target = PrefabLoader.fileFor(id);
        boolean existed = target.isFile();
        PrefabBaker baker = new PrefabBaker(library);
        // one occurrence of the model, answering to the same ids however often this is written
        UUID instance = UUID.nameUUIDFromBytes(("variant|" + source.uuid()).getBytes(StandardCharsets.UTF_8));
        boolean written = PrefabLoader.writeGenerated(id, () -> baker.place(PrefabInstanceRecord.of(modelId, instance)));
        if (written) {
            EntityStudio.LOGGER.info("[studio] {} default prefab {}, a variant of {}",
                    existed ? "regenerated outdated" : "generated", target.getName(), modelId);
        }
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
     * the thread that is drawing the editor. Here the file's length and timestamp are compared
     * against what the cache recorded when it was built, and only a source whose stamp moved is
     * opened at all. A cache written before the stamp existed has none, and is read once to gain
     * one. Editing a file without moving either is the case this misses, and the source panel's own
     * double-click is still there for it.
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
     * Whether the source file is the same length and age the cache was built from — the cheap half
     * of {@link #ensureParsed}'s question, answered without opening the model.
     */
    private static boolean stampMatches(SourceModel source) {
        init();
        File file = new File(sourcesDir(), source.fileName());
        if (!file.isFile()) {
            return false;
        }
        try {
            CompoundTag manifest = NbtIo.read(new File(cacheDir(source.uuid()), "manifest.nbt").toPath());
            return manifest != null
                    && manifest.contains("fileLength")
                    && manifest.getLong("fileLength") == file.length()
                    && manifest.getLong("fileModified") == file.lastModified();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Writes a source's model prefab when what it says changed — so a re-import that changes nothing
     * does not look like a changed source to every document holding a variant of it — and never over
     * a file a person made at that path.
     *
     * @param model the import's tree, answering to the ids an import gives it ({@link ImportedIds})
     * @return whether the model prefab is there to make a variant of
     */
    private static boolean writeModelPrefab(ResourceLocation modelId, ESObject model, PrefabUtility.Library library,
                                            SourceModel source, String raw) {
        CompoundTag tag = PrefabFile.modelTag(model, source.fileName());
        CompoundTag existing = library.read(modelId);
        if (existing != null && !PrefabFile.isModel(existing)) {
            EntityStudio.LOGGER.warn("[studio] {} is where {}'s model prefab goes, but a person made it; "
                    + "it is left alone, and no default prefab is made from it", PrefabLoader.fileFor(modelId), raw);
            return false;
        }
        if (tag.equals(existing)) {
            return true;
        }
        if (!library.write(modelId, tag)) {
            return false;
        }
        EntityStudio.LOGGER.info("[studio] {} model prefab {}", existing == null ? "generated" : "re-generated", modelId);
        return true;
    }

    /**
     * Where a source's model prefab lives — {@code entitystudio:model/<name>}, beside the default
     * prefab named after the source, which is a variant of it.
     */
    public static ResourceLocation modelPrefabId(String base) {
        return PrefabLoader.defaultId("model/" + base);
    }

    /** Parses (or re-parses when stale) a source into its cache. */
    public static List<ImportIssue> ensureParsed(SourceModel source) {
        init();   // first import must show up too, even before the source panel was built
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
            issues.add(ImportIssue.error("source_format",
                    "Nothing can import " + file.getName() + "."));
            return issues;
        }
        int settingsHash = source.settings().hashCode() * 31 + importer.formatVersion();
        if (!isValid(dir, sourceHash, settingsHash)) {
            deleteRecursively(dir);
            issues.addAll(parse(importer, source, file, dir, sourceHash, settingsHash));
            // derived data changed: every render cache is keyed on the identity of a mesh or a
            // texture that has just been rebuilt, so all of them are stale — not only the textures,
            // which is all this dropped before ESRenderCaches gathered them into one call
            com.lowdragmc.entitystudio.client.render.ESRenderCaches.releaseAll();
        }
        ensureDefaultPrefab(source);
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

    private static List<ImportIssue> parse(ModelImporter importer, SourceModel source, File file,
                                           File dir, String sourceHash, int settingsHash) {
        ImportResult result = importer.importModel(file, source.settings());
        if (!result.success()) {
            return result.issues();
        }
        try {
            var provider = Platform.getFrozenRegistry();
            String base = ModelImporter.baseName(source.fileName());
            if (result.skeleton() != null) {
                write(dir, "skeleton", base, SkeletonResource.INSTANCE,
                        SkeletonCodec.write(result.skeleton()), provider);
            }
            for (var mesh : result.meshes()) {
                write(dir, "mesh", mesh.name(), MeshResource.INSTANCE, MeshCodec.write(mesh), provider);
            }
            for (var material : result.materials()) {
                write(dir, "material", material.name(), MaterialResource.INSTANCE,
                        MaterialCodec.write(material), provider);
            }
            for (var clip : result.clips()) {
                write(dir, "animation", clip.name(), ClipResource.INSTANCE, ClipCodec.write(clip), provider);
            }
            File texturesDir = new File(dir, "textures");
            for (var texture : result.textures()) {
                if (!texturesDir.isDirectory() && !texturesDir.mkdirs()) continue;
                // The same rule every other asset name goes through. It used to be a lowercasing
                // ASCII allowlist while the LOOKUP used the raw name — so a texture called
                // "Merlin" was written as "merlin.png" and asked for as "Merlin.png", which a
                // case-insensitive filesystem forgives and Linux does not, and a non-ASCII name
                // was destroyed on the way out and unfindable on the way back.
                String name = AssetNames.fileSafe(texture.name());
                if (!name.endsWith(".png") && !name.endsWith(".jpg")) {
                    name += texture.mimeType().contains("jpeg") ? ".jpg" : ".png";
                }
                Files.write(new File(texturesDir, name).toPath(), texture.data());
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
                net.minecraft.nbt.ListTag slotNames = new net.minecraft.nbt.ListTag();
                for (int slot = 0; slot < mesh.materialSlotCount(); slot++) {
                    slotNames.add(net.minecraft.nbt.StringTag.valueOf(slot < names.size() ? names.get(slot) : ""));
                }
                bindings.put(mesh.name(), slotNames);
            }
            manifest.put("meshMaterials", bindings);
            NbtIo.write(manifest, new File(dir, "manifest.nbt").toPath());
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write cache for {}", source.fileName(), e);
            return List.of(ImportIssue.error("cache_write_failed", "Cannot write cache: " + e.getMessage()));
        }
        return result.issues();
    }

    /** Cache files use FileResourceProvider's on-disk wrapper: { type: <resource>, data: <payload> }. */
    private static void write(File dir, String kind, String name, Resource<?> resource,
                              Tag payload, HolderLookup.Provider ignored) throws Exception {
        File kindDir = new File(dir, kind);
        if (!kindDir.isDirectory() && !kindDir.mkdirs()) {
            throw new java.io.IOException("cannot create " + kindDir);
        }
        CompoundTag wrapper = new CompoundTag();
        wrapper.putString("type", resource.getName());
        wrapper.put("data", payload);
        NbtIo.write(wrapper, new File(kindDir, name + resource.getFileExtension()).toPath());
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
