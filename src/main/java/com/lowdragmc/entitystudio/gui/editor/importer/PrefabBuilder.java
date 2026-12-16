package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.entitystudio.runtime.player.PlayerMaterials;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Instantiates a source model's cache into prefab objects: the "drag the model into the Hierarchy" step (an import
 * itself writes no prefab, see {@code SourceCache.ensureParsed}).
 *
 * <p>The tree is a model root, one object per skeleton joint in the skeleton's own hierarchy (its local TRS is the
 * bind pose, which is also the reference pose you edit), and one object per cached mesh. Bones are ordinary objects:
 * you select them, drag a weapon under one, and the prefab records an ordinary parent-child link (design doc 17 §4).
 *
 * <p>Bones do not carry the animation: a driven bone reads its world matrix out of the {@code ModelPose} the graph
 * already computed as an array, so the hierarchy costs nothing per frame beyond existing.
 */
public final class PrefabBuilder {
    private PrefabBuilder() {}

    /** @return the created model root (already parented under {@code parent}), or null when the cache is empty. */
    @Nullable
    public static ESObject instantiate(ESObject parent, SourceModel source) {
        return instantiate(parent, source, false);
    }

    /**
     * @param withPhysics the physics asset made with the model held by its Animation component, as Unreal's skeletal
     *                    mesh holds the one made with it; for a model the author puts in a Hierarchy (examples and
     *                    previews say their own)
     */
    @Nullable
    public static ESObject instantiate(ESObject parent, SourceModel source, boolean withPhysics) {
        File dir = SourceCache.cacheDir(source);
        if (!AssetFiles.isDirectory(dir)) {
            return null;
        }
        String base = ModelImporter.baseName(source.fileName());
        ESObject modelRoot = new ESObject(base);

        // one object per joint, in the skeleton's own hierarchy, holding the bind pose (also the reference pose the
        // author edits when nothing is animating)
        Skeleton skeleton = readSkeleton(dir);
        ESObject[] bones = buildBones(modelRoot, skeleton);

        // material bindings come from the import manifest (meshes are pure geometry): the renderer's materials are
        // assigned explicitly here, Unity's sharedMaterials semantics
        CompoundTag meshMaterials = readManifestBindings(dir);
        File[] meshFiles = SourceCache.cached(dir, ImportedKind.MESH.folder, ".nbt");
        if (meshFiles.length == 0) {
            return null;
        }
        // the library looked at once for the whole model: asked per mesh, its half-second rescan throttle let a
        // model of eleven thousand meshes rescan its cache folder, a file stamp each, several times over while it
        // was built
        AssetLookup.refresh(MeshResource.INSTANCE);
        readAhead(MeshResource.INSTANCE, meshFiles);
        // a scene's parts mostly share a material or two: its file is looked for once, not once a part
        Map<String, String> materialRefs = new HashMap<>();
        float height = 0f;
        List<Mesh> found = new ArrayList<>();
        for (File meshFile : meshFiles) {
            String meshName = meshFile.getName().replaceAll("\\.es_mesh\\.nbt$", "");
            String meshRef = refOf(meshFile);
            ESObject meshObject = new ESObject(meshName);
            // Which renderer follows from whether the mesh carries joint influences: a static model given a
            // skinned renderer binds no bones, logs it once and draws its bind pose for ever, which for a model
            // with no bones is indistinguishable from working.
            Mesh imported = AssetLookup.findKnown(MeshResource.INSTANCE, meshRef);
            if (imported != null) {
                found.add(imported);
            }
            MeshRendererBase renderer;
            if (imported == null || imported.isSkinned()) {
                var skinnedRenderer = meshObject.addComponent(new SkinnedMeshRendererComponent());
                renderer = skinnedRenderer;
                skinnedRenderer.setMeshName(meshRef);
                // this holds both halves (the bones it just made and the mesh's joint name table), so it writes
                // the array down instead of leaving the renderer to work it out at draw time
                height = Math.max(height, bindRenderer(skinnedRenderer, imported, skeleton, bones));
            } else {
                renderer = meshObject.addComponent(new MeshRendererComponent());
                renderer.setMeshName(meshRef);
                height = Math.max(height, measureHeight(imported));
            }
            ListTag slotNames = meshMaterials.getList(meshName, Tag.TAG_STRING);
            String[] materials = new String[slotNames.size()];
            for (int slot = 0; slot < materials.length; slot++) {
                String material = slotNames.getString(slot);
                // a material the source leaves out leaves its slot empty, not a name, which would find some
                // other model's material that happens to share it
                materials[slot] = source.settings().selection().includes(ImportedKind.MATERIAL, material)
                        ? materialRefs.computeIfAbsent(material, name -> materialRef(dir, name))
                        : "";
            }
            renderer.setMaterials(materials);
            modelRoot.addChild(meshObject);
        }
        // combined, the scene is measured whole, as GltfImporter.fittedScale fits it; apart, by its tallest part, as
        // sources imported before combining were
        modelRoot.setUnitHeight(
                source.settings().combineMeshes() != CombineMeshes.NONE ? measureHeightTogether(found) : height);

        // sources with clips get an Animation component on the model root, ready to play, so an imported model moves
        // before any graph is authored
        File[] clipFiles = SourceCache.cached(dir, ImportedKind.ANIMATION.folder, ".nbt");
        File[] physicsFiles = withPhysics ? SourceCache.cached(dir, ImportedKind.PHYSICS.folder, ".nbt") : null;
        boolean clips = clipFiles.length > 0;
        boolean physics = physicsFiles != null && physicsFiles.length > 0;
        if (clips || physics) {
            var animation = modelRoot.addComponent(new AnimationComponent());
            if (clips) {
                animation.setClipName(refOf(clipFiles[0]));
            }
            if (physics) {
                animation.setPhysicsAssetRef(AssetRef.of(refOf(physicsFiles[0])));
            }
            // stated here: a component plays a clip on a skeleton, and does not go looking for one whose joint names
            // happen to match, which picks a different answer the day a second character is imported
            animation.setSkeletonRef(skeletonRefOf(dir));
            animation.setRootBone(rootBoneOf(bones, skeleton));
            animation.setBones(bones);
        }
        parent.addChild(modelRoot);
        return modelRoot;
    }

    /**
     * A preview tree from a mesh and a skeleton chosen independently: the clip editor's viewport, where the two are
     * separate settings.
     *
     * <p>The two halves have to agree about joint names and nothing checks it. A mesh's {@code JOINTS_0} bytes index
     * its own skin table, which {@link #bindRenderer} resolves against the skeleton by name: a name the skeleton lacks
     * leaves a null bone, and the vertices weighted to it collapse onto the model root. That is the price of picking
     * the two apart, and why the source entry point above takes one source, where the pairing is a fact.
     *
     * <p>Materials come from the mesh's own import manifest when it has one: a mesh reference is a path into
     * {@code cache/<uuid>/mesh/}, so its cache directory is two levels up. Without that the model draws untextured,
     * which reads as a broken import.
     *
     * <p>A skeleton with no mesh still builds. An animation-only import (a Mixamo {@code idle.glb}, a clip saved on its
     * own) has a rig and no geometry; building nothing left the Skeleton Tree empty and the gizmo with nothing to aim
     * at. There is nothing to draw, but still a rig to pose, list and correct.
     *
     * @return the created root (already parented), or null when neither half resolves
     */
    @Nullable
    public static ESObject instantiate(ESObject parent, String meshRef, String skeletonRef) {
        Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, meshRef);
        Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, skeletonRef);
        if (mesh == null && skeleton == null) {
            return null;
        }
        ESObject modelRoot = new ESObject(mesh != null ? mesh.name() : "Rig");
        ESObject[] bones = buildBones(modelRoot, skeleton);

        if (mesh != null) {
            ESObject meshObject = new ESObject(mesh.name());
            var renderer = meshObject.addComponent(new SkinnedMeshRendererComponent());
            renderer.setMeshName(meshRef);
            renderer.setMaterials(manifestMaterials(meshRef, mesh.name()));
            modelRoot.addChild(meshObject);
            modelRoot.setUnitHeight(bindRenderer(renderer, mesh, skeleton, bones));
        }

        var animation = modelRoot.addComponent(new AnimationComponent());
        animation.setSkeletonRef(skeletonRef);
        animation.setRootBone(rootBoneOf(bones, skeleton));
        animation.setBones(bones);
        parent.addChild(modelRoot);
        return modelRoot;
    }

    /**
     * A skeleton's joints as objects and nothing else, the "drag a skeleton into the Hierarchy" step: a root called
     * {@code name} and under it one object per joint, holding the bind pose, as
     * {@link #instantiate(ESObject, SourceModel)} builds them. No component at all: a rig to hang things on, pose or
     * build a prefab around.
     *
     * @return the created root (already parented), or null when the skeleton has no joints
     */
    @Nullable
    public static ESObject instantiate(ESObject parent, Skeleton skeleton, String name) {
        if (skeleton.jointCount() == 0) {
            return null;
        }
        ESObject rigRoot = new ESObject(name);
        buildBones(rigRoot, skeleton);
        parent.addChild(rigRoot);
        return rigRoot;
    }

    /**
     * A mesh on its own, the "drag a mesh into the Hierarchy" step (Unity's): one object named after the asset, holding
     * a renderer of it with the materials it came with ({@link #startingMaterials}).
     *
     * <p>A plain renderer whether or not the mesh is skinned, as the mesh viewer draws one: a mesh brings no rig, and a
     * skinned renderer with no bones draws the same bind pose at the tree root instead of where the object is.
     *
     * @return the created object, already parented
     */
    public static ESObject instantiate(ESObject parent, Mesh mesh, IResourcePath path) {
        String ref = path.getPathWithType();
        ESObject meshObject = new ESObject(AssetLookup.displayName(path));
        var renderer = meshObject.addComponent(new MeshRendererComponent());
        renderer.setMeshName(ref);
        renderer.setMaterials(startingMaterials(ref, mesh));
        parent.addChild(meshObject);
        return meshObject;
    }

    /**
     * What a mesh is drawn with where it came from: the built-in player's own materials, or what the import that wrote
     * it gave each slot. A mesh is pure geometry, so a slot with neither (any mesh written as an asset of its own) is
     * left empty, and draws as unassigned.
     */
    public static String[] startingMaterials(String meshRef, Mesh mesh) {
        String[] slots = new String[Math.max(0, mesh.materialSlotCount())];
        Arrays.fill(slots, "");
        String[] known = playerMaterials(AssetLookup.displayName(meshRef));
        if (known == null) {
            known = importedMaterials(meshRef, mesh.name());
        }
        for (int slot = 0; slot < slots.length && slot < known.length; slot++) {
            slots[slot] = known[slot] == null ? "" : known[slot];
        }
        return slots;
    }

    @Nullable
    private static String[] playerMaterials(String name) {
        for (PlayerModelAssets.MeshEntry entry : PlayerModelAssets.INSTANCE.meshEntries()) {
            if (PlayerModelAssets.meshRef(entry.name()).equals(name)) {
                return entry.materialSlots().stream()
                        .map(PlayerMaterials::materialFor)
                        .toArray(String[]::new);
            }
        }
        return null;
    }

    /** One object per joint in the skeleton's own hierarchy, holding the bind pose. */
    private static ESObject[] buildBones(ESObject modelRoot, @Nullable Skeleton skeleton) {
        if (skeleton == null) {
            return new ESObject[0];
        }
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        Vector3f v = new Vector3f();
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            ESObject bone = new ESObject(skeleton.joint(i).name());
            bone.transform().localPosition(bind.getTranslation(i, v));
            bone.transform().localRotation(bind.getRotation(i, q));
            bone.transform().localScale(bind.getScale(i, v));
            int parentJoint = skeleton.joint(i).parent();
            (parentJoint < 0 ? modelRoot : bones[parentJoint]).addChild(bone);
            bones[i] = bone;
        }
        return bones;
    }

    /**
     * Points a renderer at the bone objects its mesh's skin table names. Written down rather than resolved at draw
     * time, because whoever builds the tree holds both halves.
     *
     * @return how tall this model is as drawn, for {@code ESObject.setUnitHeight}
     */
    private static float bindRenderer(
            SkinnedMeshRendererComponent renderer, @Nullable Mesh mesh, @Nullable Skeleton skeleton, ESObject[] bones) {
        renderer.setRootBone(rootBoneOf(bones, skeleton));
        if (mesh != null && skeleton != null) {
            ESObject[] meshBones = new ESObject[mesh.skinJointCount()];
            for (int i = 0; i < meshBones.length; i++) {
                int joint = skeleton.indexOf(mesh.skinJointName(i));
                meshBones[i] = joint >= 0 && joint < bones.length ? bones[joint] : null;
            }
            renderer.setBones(meshBones);
        }
        // The vertices alone, not scaled by the root joint's bind scale: that scale is the file's own (a Mixamo
        // armature carries 0.01) and the inverse binds cancel it along with the rest of each joint's bind matrix, so
        // the stored vertices are the size the model draws. GltfImporter.fittedScale fits the same measure.
        return measureHeight(mesh);
    }

    /**
     * The material names the import manifest recorded for a mesh's slots, as the model file named them, or none when
     * the mesh is not in an import's cache: what an editor calls a part of the mesh by.
     */
    public static String[] slotNames(String meshRef, String meshName) {
        File cacheDir = cacheDirOf(meshRef);
        if (cacheDir == null || !AssetFiles.isFile(new File(cacheDir, "manifest.nbt"))) {
            return new String[0];
        }
        ListTag slotNames = readManifestBindings(cacheDir).getList(meshName, Tag.TAG_STRING);
        String[] names = new String[slotNames.size()];
        for (int slot = 0; slot < names.length; slot++) {
            names[slot] = slotNames.getString(slot);
        }
        return names;
    }

    /**
     * The materials the import gave a mesh's slots, as references, from the manifest beside it; none for a mesh with no
     * manifest (one written as a separate asset).
     */
    public static String[] manifestMaterials(String meshRef, String meshName) {
        File cacheDir = cacheDirOf(meshRef);
        if (cacheDir == null) {
            return new String[0];
        }
        ListTag slotNames = readManifestBindings(cacheDir).getList(meshName, Tag.TAG_STRING);
        String[] materials = new String[slotNames.size()];
        for (int slot = 0; slot < materials.length; slot++) {
            materials[slot] = materialRef(cacheDir, slotNames.getString(slot));
        }
        return materials;
    }

    /**
     * The same, but only the materials the import wrote into its own cache. The manifest names a slot's material even
     * when the import's selection left it out, and that name would find another model's material of the same name
     * (Blender calls every first one {@code Material}); left empty instead, as the source's own drop leaves it.
     */
    private static String[] importedMaterials(String meshRef, String meshName) {
        String[] materials = slotNames(meshRef, meshName);
        File cacheDir = cacheDirOf(meshRef);
        for (int slot = 0; slot < materials.length; slot++) {
            File file = cacheDir == null || materials[slot].isEmpty() ? null : materialFile(cacheDir, materials[slot]);
            materials[slot] = file != null && AssetFiles.isFile(file) ? refOf(file) : "";
        }
        return materials;
    }

    /** The import cache a mesh reference points into ({@code cache/<uuid>/mesh/<name>}), or null for none. */
    @Nullable
    private static File cacheDirOf(String meshRef) {
        if (!(IResourcePath.parse(meshRef) instanceof FilePath filePath)) {
            return null;
        }
        File meshDir = filePath.file.getParentFile();
        return meshDir == null ? null : meshDir.getParentFile();
    }

    /**
     * Vertical extent of a mesh's bind-pose geometry, in whatever units the mesh is in. {@code GltfImporter} measures
     * the unscaled conversion to work out the factor that puts the model into blocks
     * ({@code ImportSettings.fitHeight}); this class measures the finished mesh, so what it records on the prefab root
     * is already a height in blocks.
     */
    static float measureHeight(@Nullable Mesh mesh) {
        if (mesh == null) {
            return 0f;
        }
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            float[] positions = mesh.submesh(s).positions();
            for (int i = 1; i < positions.length; i += 3) {
                min = Math.min(min, positions[i]);
                max = Math.max(max, positions[i]);
            }
        }
        return max > min ? max - min : 0f;
    }

    /**
     * Vertical extent of {@code meshes} together, as {@link #measureHeight(Mesh)} measures one: how tall a scene is
     * whose parts were merged a group at a time, which no one of them is.
     */
    static float measureHeightTogether(Iterable<Mesh> meshes) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (Mesh mesh : meshes) {
            for (int s = 0; s < mesh.submeshCount(); s++) {
                float[] positions = mesh.submesh(s).positions();
                for (int i = 1; i < positions.length; i += 3) {
                    min = Math.min(min, positions[i]);
                    max = Math.max(max, positions[i]);
                }
            }
        }
        return max > min ? max - min : 0f;
    }

    /** The object of the skeleton's first root joint: what "the rig" points at. */
    @Nullable
    private static ESObject rootBoneOf(ESObject[] bones, @Nullable Skeleton skeleton) {
        if (skeleton == null) {
            return null;
        }
        for (int i = 0; i < skeleton.jointCount() && i < bones.length; i++) {
            if (skeleton.joint(i).parent() < 0) {
                return bones[i];
            }
        }
        return null;
    }

    /**
     * A reference to a cached asset, by path, not display name: names are not unique across sources (two models with a
     * mesh called {@code Cube} are ordinary), and a name reference resolves to whichever the library lists first, so
     * the second model renders the first one's geometry with no error anywhere.
     */
    private static String refOf(File assetFile) {
        return new FilePath(assetFile).getPathWithType();
    }

    /**
     * Reads the assets in {@code files} into the library several at once ({@link CacheFileWork}), for a loop about to
     * ask for each in turn: a file each, read one at a time, was most of dropping a scene of eleven thousand parts. One
     * that fails to decode is logged here and dropped from the library, as reading it in the loop would: its part is
     * built without its mesh.
     */
    private static void readAhead(Resource<?> resource, File[] files) {
        var library = resource.getResourceInstance();
        List<CacheFileWork.Task> reads = new ArrayList<>(files.length);
        for (File file : files) {
            IResourcePath path = IResourcePath.parse(refOf(file));
            if (path != null) {
                reads.add(() -> library.getResource(path));
            }
        }
        try {
            CacheFileWork.runAll(reads);
        } catch (IOException e) {
            EntityStudio.LOGGER.debug("[es] reading ahead of {} failed; read where asked for", resource.getName(), e);
        }
    }

    /**
     * The material named by the import manifest, as a path reference into this source's own cache. Falls back to the
     * bare name when the file is missing: a dangling path can never resolve, while a name still finds a same-named
     * material if one exists.
     */
    private static String materialRef(File cacheDir, String materialName) {
        if (materialName.isEmpty()) {
            return "";
        }
        File file = materialFile(cacheDir, materialName);
        return AssetFiles.isFile(file) ? refOf(file) : materialName;
    }

    private static File materialFile(File cacheDir, String materialName) {
        return new File(
                new File(cacheDir, ImportedKind.MATERIAL.folder),
                materialName + MaterialResource.INSTANCE.getFileExtension());
    }

    /** The skeleton asset a source imported: what a graph's tables are looked up on. */
    public static String skeletonRefOf(SourceModel source) {
        return skeletonRefOf(SourceCache.cacheDir(source));
    }

    /** The skeleton asset this source imported. */
    private static String skeletonRefOf(File cacheDir) {
        File[] files = SourceCache.cached(cacheDir, ImportedKind.SKELETON.folder, ".nbt");
        return files.length == 0 ? "" : refOf(files[0]);
    }

    @Nullable
    private static Skeleton readSkeleton(File cacheDir) {
        File[] files = SourceCache.cached(cacheDir, ImportedKind.SKELETON.folder, ".nbt");
        if (files.length == 0) {
            return null;
        }
        try {
            CompoundTag wrapper = AssetFile.readNbt(files[0]);
            if (wrapper != null && wrapper.contains("data")) {
                return SkeletonCodec.read(wrapper.getCompound("data"));
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read cached skeleton {}", files[0], e);
        }
        return null;
    }

    private static CompoundTag readManifestBindings(File cacheDir) {
        try {
            CompoundTag manifest = AssetFile.readNbt(new File(cacheDir, "manifest.nbt"));
            if (manifest != null) {
                return manifest.getCompound("meshMaterials");
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read cache manifest in {}", cacheDir, e);
        }
        return new CompoundTag();
    }
}
