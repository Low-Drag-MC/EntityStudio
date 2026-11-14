package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * A physics asset made with the model when the import is asked to: Unreal's Create Physics Asset
 * ({@code UFbxImportUI::bCreatePhysicsAsset}), off here by default ({@link ImportSettings#createPhysicsAsset}). The
 * file's own physics when it carries a standard one ({@link KhrPhysics}), else, for a skeleton with meshes skinned to
 * it, the bodies and joints the physics asset editor's Generate makes with its default settings. One more asset of the
 * import, kept or left out with the rest of the selection; in a source's cache it is made again with the rest, edited
 * as a copy.
 */
public final class ImportPhysics {

    private ImportPhysics() {}

    /**
     * The source model a physics asset in a source's cache was made for: what the physics asset editor previews it on
     * when nothing else was chosen; {@link PreviewSubject#NONE} for any other. Lists the source models, decoding each,
     * so call it once, as an editor opens.
     */
    public static PreviewSubject madeFor(IResourcePath path) {
        if (!(path instanceof FilePath file)) {
            return PreviewSubject.NONE;
        }
        File kindFolder = file.file.getParentFile();
        File uuidFolder = kindFolder == null ? null : kindFolder.getParentFile();
        if (uuidFolder == null
                || !ImportedKind.PHYSICS.folder.equals(kindFolder.getName())
                || !SourceCache.cacheRoot().equals(uuidFolder.getParentFile())) {
            return PreviewSubject.NONE;
        }
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (entry.getValue().uuid().equals(uuidFolder.getName())) {
                return PreviewSubject.source(entry.getKey().getPathWithType());
            }
        }
        return PreviewSubject.NONE;
    }

    /** The physics asset in the cache of the source model {@code sourceRef} names, or {@code ""}. */
    public static String madeWith(String sourceRef) {
        SourceModel source = AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
        File[] made = source == null
                ? null
                : new File(SourceCache.cacheDir(source.uuid()), ImportedKind.PHYSICS.folder)
                        .listFiles((dir, name) -> name.endsWith(".nbt"));
        return made == null || made.length == 0 ? "" : new FilePath(made[0]).getPathWithType();
    }

    /**
     * {@code result} with its physics asset when {@code settings} ask for one: the file's own when the importer read
     * one ({@link KhrPhysics}), else one fitted to it; none when it has no skeleton, nothing skinned to it, or no
     * bodies fit. Without being asked, none at all.
     */
    public static ImportResult withPhysics(ImportResult result, ImportSettings settings) {
        if (!settings.createPhysicsAsset()) {
            return result.physics() == null ? result : result.withPhysics(null);
        }
        if (!result.success() || result.physics() != null || result.skeleton() == null) {
            return result;
        }
        List<Mesh> skinned = result.meshes().stream().filter(Mesh::isSkinned).toList();
        if (skinned.isEmpty()) {
            return result;
        }
        try {
            PhysicsAsset asset = PhysicsAssetGenerator.generate(result.skeleton(), skinned, new GeneratorSettings());
            if (asset.bodies.isEmpty()) {
                return result;
            }
            List<ImportIssue> issues = new ArrayList<>(result.issues());
            issues.add(ImportIssue.info(
                    "physics_fitted",
                    "The physics asset was fitted to the skinned meshes: " + asset.bodies.size() + " bodies, "
                            + asset.constraints.size() + " constraints."));
            return new ImportResult(
                    result.skeleton(),
                    result.meshes(),
                    result.materials(),
                    result.textures(),
                    result.clips(),
                    result.meshMaterials(),
                    issues,
                    asset);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("Making a physics asset for an import failed", e);
            List<ImportIssue> issues = new ArrayList<>(result.issues());
            issues.add(ImportIssue.warning("physics_failed", "No physics asset was made: " + e.getMessage()));
            return new ImportResult(
                    result.skeleton(),
                    result.meshes(),
                    result.materials(),
                    result.textures(),
                    result.clips(),
                    result.meshMaterials(),
                    issues);
        }
    }
}
