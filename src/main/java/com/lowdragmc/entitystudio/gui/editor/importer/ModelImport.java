package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ESRenderCaches;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Bringing a model file into the project: the Java API the import dialog is a face on. Two ways, keeping different
 * things:
 *
 * <ul>
 *   <li>{@link #intoSource} keeps the file. It is copied into the managed {@code sources/} folder and parsed into a
 *       read-only cache that follows it: change a setting or the file and the cache is rebuilt. Unity's model import
 *       (the file is the asset, its meshes and clips are sub-assets).</li>
 *   <li>{@link #intoFolder} keeps what was in it. Each chosen asset is written as an ordinary, editable resource file,
 *       and nothing ties it to the file afterwards.</li>
 * </ul>
 *
 * <p>Both write only what an {@link ImportSelection} picks, and both convert the whole file first ({@link #scan}):
 * what is listed, what is written and what is named are the same conversion.
 */
public final class ModelImport {

    private ModelImport() {}

    /** What happens when something is written where an asset of that kind and name already is. */
    public enum OnConflict {
        /** Write it beside the other under a free name: {@code Walk} becomes {@code Walk_1}. */
        KEEP_BOTH,
        /**
         * Write over the other. The path stays the same, so everything that references it gets the new one; for a
         * source model, its identity too (see {@link #intoSource}).
         */
        REPLACE
    }

    /**
     * A converted file: everything it holds, converted with {@code settings}.
     *
     * @param baseName  the file's name without its extension: what the skeleton is written under
     * @param converted what the file converted into, before what is done on that: combining static meshes (unless a
     *                  height to fit made it part of converting) and adding physics, see {@link #rescan}
     */
    public record Scan(
            File file, ImportSettings settings, ImportResult result, String baseName, ImportResult converted) {

        public boolean failed() {
            return !result.success();
        }

        /** Per kind, the name of everything the file holds, in import order. */
        public Map<ImportedKind, List<String>> contents() {
            Map<ImportedKind, List<String>> contents = new EnumMap<>(ImportedKind.class);
            for (ImportedKind kind : ImportedKind.values()) {
                contents.put(kind, kind.names(result, baseName));
            }
            return contents;
        }

        /** Per mesh under a node, that node's {@link MeshGroup#path}. */
        public Map<String, String> meshGroupPaths() {
            return groupPaths(result);
        }
    }

    /** Per mesh of {@code result} under a node, that node's {@link MeshGroup#path}. */
    static Map<String, String> groupPaths(ImportResult result) {
        Map<String, String> paths = new HashMap<>();
        result.meshGroups().forEach((mesh, group) -> {
            if (group.node() != MeshGroup.TOP) {
                paths.put(mesh, group.path());
            }
        });
        return paths;
    }

    /** Whether anything can import {@code file}. */
    public static boolean canImport(File file) {
        return file.isFile() && ModelImporter.forFile(file) != null;
    }

    /** Converts {@code file} with {@code settings}. Never throws; a file nothing reads is a failed scan. */
    public static Scan scan(File file, ImportSettings settings) {
        ModelImporter importer = ModelImporter.forFile(file);
        ImportResult converted = importer == null
                ? ImportResult.failure(
                        List.of(ImportIssue.error("source_format", "Nothing can import " + file.getName() + ".")))
                : importer.importModel(file, convertedWith(settings));
        return finish(file, settings, converted);
    }

    /**
     * {@code scan} as {@code settings} convert it, converting the file again only when they change the conversion:
     * combining static meshes is done again on what the conversion made, not on the file.
     */
    public static Scan rescan(Scan scan, ImportSettings settings) {
        if (!convertedWith(settings).equals(convertedWith(scan.settings()))) {
            return scan(scan.file(), settings);
        }
        if (finishedWith(settings).equals(finishedWith(scan.settings()))) {
            return new Scan(scan.file(), settings, scan.result(), scan.baseName(), scan.converted());
        }
        return finish(scan.file(), settings, scan.converted());
    }

    /**
     * The settings the file is converted with, before combining. Not with a height to fit and combining on: combined,
     * the height is measured over the whole scene, so combining is part of the conversion. Never what is picked, which
     * only chooses among what is made.
     */
    private static ImportSettings convertedWith(ImportSettings settings) {
        ImportSettings converted = settings.withSelection(ImportSelection.ALL);
        return settings.fitHeight() > 0f && settings.combineMeshes() != CombineMeshes.NONE
                ? converted
                : converted.withMeshesCombined(CombineMeshes.NONE).withLodsGenerated(false);
    }

    /** The settings finishing a conversion reads: as converting, never what is picked. */
    private static ImportSettings finishedWith(ImportSettings settings) {
        return settings.withSelection(ImportSelection.ALL);
    }

    private static boolean combinesAfter(ImportSettings settings) {
        return convertedWith(settings).combineMeshes() == CombineMeshes.NONE;
    }

    private static Scan finish(File file, ImportSettings settings, ImportResult converted) {
        ImportResult result = converted;
        if (converted.success() && combinesAfter(settings)) {
            result = combined(converted, settings);
        }
        result = ImportPhysics.withPhysics(result, settings);
        return new Scan(file, settings, result, ModelImporter.baseName(file.getName()), converted);
    }

    /**
     * What a file converted into with its meshes merged as {@code settings} say; the levels of detail it has of its own
     * go to the meshes they are of first, or they would be merged in as parts of the scene.
     */
    static ImportResult combined(ImportResult converted, ImportSettings settings) {
        ImportResult result = settings.generateLods() ? ImportLods.takeAuthored(converted) : converted;
        return StaticMeshCombine.combine(result, settings.combineMeshes());
    }

    /**
     * What is written of {@code result}: what {@code selection} picks, with the levels of detail {@code settings} ask
     * for, which only what is written is worth making them of.
     *
     * @param issues what there is to say about the levels is added here
     */
    static ImportResult picked(
            ImportResult result,
            ImportSettings settings,
            ImportSelection selection,
            String baseName,
            List<ImportIssue> issues) {
        ImportResult picked = selection.apply(result, baseName);
        return settings.generateLods() ? ImportLods.generate(picked, issues) : picked;
    }

    // ------------------------------------------------------------------ separate assets

    /**
     * One file {@link #intoFolder} wrote.
     *
     * @param kind     the asset's kind, or null for a texture written beside a material
     * @param replaced whether a file was there before and was written over
     */
    public record Written(@Nullable ImportedKind kind, String name, File file, boolean replaced) {}

    /**
     * The file an asset of {@code kind} called {@code name} is written as in {@code folder}, for a dialog to show
     * before anything is written.
     */
    public static File target(File folder, ImportedKind kind, String name, OnConflict onConflict) {
        return free(folder, name, kind.extension(), onConflict);
    }

    /**
     * Writes what {@code selection} picks out of {@code scan} into {@code folder}, each as the resource
     * file its type reads, and each asset's textures beside it.
     *
     * <p>A material's textures are bound by path. A texture name is only looked up in the caches, so a material
     * written out here and bound by name would draw untextured; bound to the file written next to it, it finds that
     * file wherever it is, and two models that both call their texture {@code texture} stay two textures. A texture
     * file already there with the same bytes is reused, so importing one model's parts in two goes leaves no copies.
     *
     * <p>Whether the panels and pickers list the files is the author's choice, asked in the dialog: {@code listFolder}
     * makes the folder a provider of every type written into it, the way a panel's "New → file" makes one.
     *
     * @param issues what went wrong on the way is added here
     * @return what was written, in the order it was
     */
    public static List<Written> intoFolder(
            Scan scan,
            ImportSelection selection,
            File folder,
            OnConflict onConflict,
            boolean listFolder,
            List<ImportIssue> issues) {
        List<Written> written =
                writeAssets(scan, selection, folder, onConflict, file -> new FilePath(file).getPathWithType(), issues);
        if (listFolder) {
            written.stream()
                    .map(Written::kind)
                    .filter(Objects::nonNull)
                    .distinct()
                    .forEach(kind -> ResourceFolders.at(kind.resource(), folder));
        }
        // the libraries answer from what they last read: a file written under a known path, or one they looked for
        // and did not find a moment ago, is only seen after they forget
        for (ImportedKind kind : ImportedKind.values()) {
            kind.resource().getResourceInstance().clearCache();
        }
        AssetLookup.invalidate();
        if (written.stream().anyMatch(Written::replaced)) {
            // a mesh or a texture that was drawn from these files is cached on the GPU by identity
            ESRenderCaches.releaseAll();
            ESPreload.reloaded(true);
        }
        return written;
    }

    /**
     * {@link #intoFolder}'s files, before the libraries are told about them.
     *
     * @param textureRef how a material names a texture file it was written with: a path reference, which only exists
     *                   inside a running game
     */
    static List<Written> writeAssets(
            Scan scan,
            ImportSelection selection,
            File folder,
            OnConflict onConflict,
            Function<File, String> textureRef,
            List<ImportIssue> issues) {
        ImportResult result = picked(scan.result(), scan.settings(), selection, scan.baseName(), issues);
        List<Written> written = new ArrayList<>();
        Map<String, String> textureRefs = new HashMap<>();
        for (ImportedTexture texture : result.textures()) {
            try {
                String name = texture.fileName();
                File file = new File(folder, name);
                // the same picture is not a conflict: the file already there is used as it is
                if (!samePicture(file, texture.data())) {
                    int dot = name.lastIndexOf('.');
                    file = free(folder, name.substring(0, dot), name.substring(dot), onConflict);
                    boolean existed = file.isFile();
                    Files.createDirectories(folder.toPath());
                    // waited on to reach the disk, as the assets written after it are
                    Files.write(
                            file.toPath(),
                            texture.data(),
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE,
                            StandardOpenOption.SYNC);
                    written.add(new Written(null, texture.name(), file, existed));
                }
                textureRefs.put(texture.name(), textureRef.apply(file));
            } catch (IOException e) {
                EntityStudio.LOGGER.error("Failed to write texture {} into {}", texture.name(), folder, e);
                issues.add(ImportIssue.error(
                        "texture_write_failed", "Cannot write texture '" + texture.name() + "': " + e.getMessage()));
            }
        }
        String skeletonRef = "";
        for (ImportedKind kind : ImportedKind.values()) {
            for (var asset : kind.assets(result, scan.baseName())) {
                Object value = asset.getValue();
                if (value instanceof MaterialData material) {
                    value = bindTextures(material, textureRefs);
                } else if (value instanceof com.lowdragmc.entitystudio.core.clip.Clip clip
                        && !skeletonRef.isEmpty()
                        && clip.skeletonRef().isEmpty()) {
                    value = clip.withSkeletonRef(skeletonRef);
                }
                File file = target(folder, kind, asset.getKey(), onConflict);
                boolean replaced = file.exists();
                try {
                    kind.write(file, value);
                    written.add(new Written(kind, asset.getKey(), file, replaced));
                    if (kind == ImportedKind.SKELETON && skeletonRef.isEmpty()) {
                        skeletonRef = textureRef.apply(file);
                    }
                } catch (IOException e) {
                    EntityStudio.LOGGER.error("Failed to write {} {} into {}", kind.folder, asset.getKey(), folder, e);
                    issues.add(ImportIssue.error(
                            "asset_write_failed",
                            "Cannot write " + kind.folder + " '" + asset.getKey() + "': " + e.getMessage()));
                }
            }
        }
        return written;
    }

    /** {@code material} with every texture of this import bound to the file it was written as. */
    static MaterialData bindTextures(MaterialData material, Map<String, String> textureRefs) {
        MaterialData bound = material;
        for (var param : material.params().entrySet()) {
            MaterialValue value = param.getValue();
            if (value.type() != MaterialParamType.TEXTURE) {
                continue;
            }
            String ref = textureRefs.get(value.asTexture().ref());
            if (ref != null) {
                bound = bound.withParam(param.getKey(), MaterialValue.texture(ref));
            }
        }
        return bound;
    }

    /**
     * {@code name + extension} in {@code folder}, or the first free {@code name_N} when keeping both. Free in every layer
     * ({@link AssetFiles}): a file only a mod or a resource pack ships is kept beside even when replacing, as writing it
     * would put a file of ours over theirs.
     */
    private static File free(File folder, String name, String extension, OnConflict onConflict) {
        File file = new File(folder, name + extension);
        if (onConflict == OnConflict.REPLACE && !AssetFiles.isReadOnly(file)) {
            return file;
        }
        for (int n = 1; AssetFiles.exists(file); n++) {
            file = new File(folder, name + "_" + n + extension);
        }
        return file;
    }

    /** Whether a texture already at {@code file}, in any layer, is this one: then it is used as it is. */
    private static boolean samePicture(File file, byte[] data) throws IOException {
        if (!AssetFiles.isFile(file)) {
            return false;
        }
        try (InputStream in = AssetFiles.open(file)) {
            return Arrays.equals(in.readAllBytes(), data);
        }
    }

    // ------------------------------------------------------------------ source model

    /**
     * What {@link #intoSource} did.
     *
     * @param name     the name to list the source under: its file's name without the extension
     * @param replaced the library entry that was written over, or null when the source is new and the
     *                 caller still has to add it
     */
    public record SourceImport(
            SourceModel source, String name, @Nullable IResourcePath replaced, List<ImportIssue> issues) {

        public boolean failed() {
            return issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
        }
    }

    /** The managed {@code sources/} name a picked file is copied in as, before any conflict. */
    public static String managedName(File picked) {
        return picked.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    /**
     * The source in the library whose managed file {@code picked} would be copied over in {@code namespace}'s
     * {@code sources/}, if any.
     */
    @Nullable
    public static Map.Entry<IResourcePath, SourceModel> existingSource(File picked, String namespace) {
        String managed = managedName(picked);
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (entry.getValue().fileName().equals(managed)
                    && entry.getValue().namespace().equals(namespace)
                    && entry.getKey() instanceof FilePath) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Copies {@code picked} into {@code namespace}'s managed {@code sources/} folder and parses it into its cache
     * ({@link AssetFolders#importNamespaceOf}: a mod's own when the source is added to its folder).
     *
     * <p>{@link OnConflict#REPLACE} with a source of that file already in the library writes over it and keeps its
     * identity: same file name, same uuid, so the cache folder every prefab and blueprint points into is the one
     * rebuilt, and the new file takes the old one's place (Unity's answer when a model is exported over the one in
     * {@code Assets/}). The library entry is rewritten with {@code settings}. Anything else is a new source beside the
     * others under a free file name, and the caller adds its entry ({@link SourceImport#replaced} is null).
     *
     * <p>A new source that fails to parse is taken out again, file and cache. A replaced one is not put back: its old
     * file is gone, and the report says why the new one did not import.
     */
    public static SourceImport intoSource(File picked, ImportSettings settings, OnConflict onConflict, String namespace)
            throws IOException {
        File dir = AssetFolders.importSources(namespace);
        Files.createDirectories(dir.toPath());
        var existing = onConflict == OnConflict.REPLACE ? existingSource(picked, namespace) : null;
        if (existing != null) {
            SourceModel old = existing.getValue();
            if (SourceCache.isReadOnly(old)) {
                // its cache is read from the packs and never rebuilt, so replacing it would leave the old model in use
                throw new IOException(old.fileName() + " comes from a mod or a resource pack and cannot be replaced");
            }
            File target = new File(dir, old.fileName());
            if (!target.exists() || !Files.isSameFile(picked.toPath(), target.toPath())) {
                copyToDisk(picked, target, StandardCopyOption.REPLACE_EXISTING);
            }
            SourceModel source = old.withSettings(settings);
            writeEntry((FilePath) existing.getKey(), source);
            List<ImportIssue> issues = SourceCache.ensureParsed(source);
            return new SourceImport(
                    source, AssetLookup.assetName(existing.getKey().getPathWithType()), existing.getKey(), issues);
        }
        // managed copy: rename-safe, machine-portable, packagable (Unity's Assets/)
        String managed = managedName(picked);
        String stem = ModelImporter.baseName(managed);
        String extension = managed.substring(stem.length());
        File target = new File(dir, managed);
        for (int counter = 2; target.exists(); counter++) {
            target = new File(dir, stem + "_" + counter + extension);
        }
        copyToDisk(picked, target);
        SourceModel source = new SourceModel(target.getName(), UUID.randomUUID().toString(), settings, namespace);
        List<ImportIssue> issues = SourceCache.ensureParsed(source);
        SourceImport outcome = new SourceImport(source, ModelImporter.baseName(target.getName()), null, issues);
        if (outcome.failed()) {
            SourceCache.remove(source); // roll back the managed copy + partial cache
        }
        return outcome;
    }

    /** Rewrites a library entry in place, in {@code FileResourceProvider}'s own wrapper. */
    private static void writeEntry(FilePath path, SourceModel source) throws IOException {
        var resource = SourceModelResource.INSTANCE;
        CompoundTag wrapper = new CompoundTag();
        wrapper.putString("type", resource.getName());
        var data = resource.serializeResource(source, Platform.getFrozenRegistry());
        if (data != null) {
            wrapper.put("data", data);
        }
        NbtFiles.writeReplacing(wrapper, path.file.toPath(), false);
        resource.getResourceInstance().clearCache();
        AssetLookup.invalidate();
    }

    /** The managed copy is the project's own source from then on: waited on to reach the disk. */
    private static void copyToDisk(File picked, File target, CopyOption... options) throws IOException {
        Files.copy(picked.toPath(), target.toPath(), options);
        try (FileChannel channel = FileChannel.open(target.toPath(), StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }
}
