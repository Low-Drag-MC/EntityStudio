package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.io.File;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Instantiates a source model's cache into prefab objects — the "drag the model into the Hierarchy"
 * step, and (through {@code SourceCache}) the default {@code .esprefab} an import writes.
 *
 * <p>The tree is a model root, one object per skeleton joint in the skeleton's own hierarchy (its
 * local TRS is the bind pose, which is also the reference pose you edit), and one object per cached
 * mesh. Bones are ordinary objects: you select them, you drag a weapon under one, and the prefab
 * records that as an ordinary parent-child link (design doc 17 §4).
 *
 * <p>What bones do <b>not</b> do is carry the animation: a driven bone reads its world matrix out
 * of the {@code ModelPose} the graph already computed as an array, so the hierarchy costs nothing
 * per frame beyond existing.
 */
public final class PrefabBuilder {
    private PrefabBuilder() {}

    /** @return the created model root (already parented under {@code parent}), or null when the cache is empty. */
    @Nullable
    public static ESObject instantiate(ESObject parent, SourceModel source) {
        return instantiate(parent, source, false);
    }

    /**
     * @param withPhysics the physics asset made with the model held by its Animation component, as Unreal's skeletal mesh
     *                    holds the one made with it — for a model the author puts in a Hierarchy; examples and previews
     *                    say their own
     */
    @Nullable
    public static ESObject instantiate(ESObject parent, SourceModel source, boolean withPhysics) {
        File dir = SourceCache.cacheDir(source.uuid());
        if (!dir.isDirectory()) {
            return null;
        }
        String base = ModelImporter.baseName(source.fileName());
        ESObject modelRoot = new ESObject(base);

        // one object per joint, in the skeleton's own hierarchy, holding the bind pose — which is
        // also the reference pose the author edits when nothing is animating
        Skeleton skeleton = readSkeleton(dir);
        ESObject[] bones = buildBones(modelRoot, skeleton);

        // material bindings come from the import manifest (meshes are pure geometry): the
        // renderer's materials are assigned EXPLICITLY here, Unity sharedMaterials semantics
        CompoundTag meshMaterials = readManifestBindings(dir);
        File[] meshFiles = new File(dir, ImportedKind.MESH.folder).listFiles((d, name) -> name.endsWith(".nbt"));
        float height = 0f;
        if (meshFiles != null) {
            for (File meshFile : meshFiles) {
                String meshName = meshFile.getName().replaceAll("\\.es_mesh\\.nbt$", "");
                String meshRef = refOf(meshFile);
                ESObject meshObject = new ESObject(meshName);
                // ⚠️ Which renderer follows from whether the MESH carries joint influences, and it
                // has to: a static model given a skinned renderer binds no bones, reports it once to
                // the log and then draws its bind pose for ever — which for a model with no bones is
                // indistinguishable from working. That is what every import did before, so every
                // prop in the library was a character with no skeleton.
                Mesh imported = AssetLookup.findByRef(MeshResource.INSTANCE, meshRef);
                MeshRendererBase renderer;
                if (imported == null || imported.isSkinned()) {
                    var skinnedRenderer = meshObject.addComponent(new SkinnedMeshRendererComponent());
                    renderer = skinnedRenderer;
                    skinnedRenderer.setMeshName(meshRef);
                    // the importer holds both halves — the bones it just made and the mesh's own
                    // joint name table — so it writes the array down instead of leaving the renderer
                    // to work it out again at draw time
                    height = Math.max(height, bindRenderer(skinnedRenderer, meshRef, skeleton, bones));
                } else {
                    renderer = meshObject.addComponent(new MeshRendererComponent());
                    renderer.setMeshName(meshRef);
                    // ⚠️ No rig scale here, unlike the skinned branch. An import's scale goes onto
                    // the root joint's bind scale for a rigged model — so its vertices are raw and
                    // have to be multiplied by it — but a static mesh has no joint to hang it on and
                    // the importer bakes it into the vertices themselves, which is where Unreal and
                    // Unity both put it. Applying it twice would report a prop 79 times its size.
                    height = Math.max(height, measureHeight(imported));
                }
                ListTag slotNames = meshMaterials.getList(meshName, Tag.TAG_STRING);
                String[] materials = new String[slotNames.size()];
                for (int slot = 0; slot < materials.length; slot++) {
                    String material = slotNames.getString(slot);
                    // a material the source leaves out leaves its slot empty — not a name, which
                    // would go looking for some other model's material that happens to share it
                    materials[slot] = source.settings().selection().includes(ImportedKind.MATERIAL, material)
                            ? materialRef(dir, material)
                            : "";
                }
                renderer.setMaterials(materials);
                modelRoot.addChild(meshObject);
            }
        }
        if (meshFiles == null || meshFiles.length == 0) {
            return null;
        }
        modelRoot.setUnitHeight(height);

        // sources with clips get an Animation component on the model root, ready to play — so
        // "import a model" already produces something that moves, before any graph is authored
        File[] clipFiles = new File(dir, ImportedKind.ANIMATION.folder).listFiles((d, name) -> name.endsWith(".nbt"));
        File[] physicsFiles = withPhysics
                ? new File(dir, ImportedKind.PHYSICS.folder).listFiles((d, name) -> name.endsWith(".nbt"))
                : null;
        boolean clips = clipFiles != null && clipFiles.length > 0;
        boolean physics = physicsFiles != null && physicsFiles.length > 0;
        if (clips || physics) {
            var animation = modelRoot.addComponent(new AnimationComponent());
            if (clips) {
                animation.setClipName(refOf(clipFiles[0]));
            }
            if (physics) {
                animation.setPhysicsAssetRef(AssetRef.of(refOf(physicsFiles[0])));
            }
            // stated at import: a component plays a clip ON a skeleton. It does not go looking for
            // one whose joint names happen to match, which picks a different answer the day a
            // second character is imported.
            animation.setSkeletonRef(skeletonRefOf(dir));
            animation.setRootBone(rootBoneOf(bones, skeleton));
            animation.setBones(bones);
        }
        parent.addChild(modelRoot);
        return modelRoot;
    }

    /**
     * A preview tree from a mesh and a skeleton chosen <b>independently</b> — the clip editor's
     * viewport, where the two are separate settings.
     *
     * <p>⚠️ The two halves have to agree about joint names and nothing checks that they do. A mesh's
     * {@code JOINTS_0} bytes index the mesh's own skin table, and {@link #bindRenderer} resolves that
     * table against the skeleton <b>by name</b>: a name the skeleton does not have leaves a null
     * bone, and the vertices weighted to it collapse onto the model root. That is the price of
     * letting the two be picked apart, and it is why the importer's own entry point above still takes
     * one source, where the pairing is a fact rather than a choice.
     *
     * <p>Materials come from the mesh's own import manifest when it has one: a mesh reference is a
     * path into {@code cache/<uuid>/mesh/}, so its cache directory is two levels up. Without that the
     * model draws untextured, which reads as a broken import rather than a deliberately split preview.
     *
     * <p>⚠️ <b>A skeleton with no mesh still builds.</b> An animation-only import — a Mixamo
     * {@code idle.glb}, a clip saved on its own — has a rig and no geometry, and refusing to build
     * anything for it left the Skeleton Tree empty and the gizmo with nothing to aim at, so the clip
     * could not be worked on at all. There is nothing to draw and that is honest; there is still a
     * rig to pose, list and correct.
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
            modelRoot.setUnitHeight(bindRenderer(renderer, meshRef, skeleton, bones));
        }

        var animation = modelRoot.addComponent(new AnimationComponent());
        animation.setSkeletonRef(skeletonRef);
        animation.setRootBone(rootBoneOf(bones, skeleton));
        animation.setBones(bones);
        parent.addChild(modelRoot);
        return modelRoot;
    }

    /**
     * A skeleton's joints as objects and nothing else — the "drag a skeleton into the Hierarchy" step: a root
     * called {@code name} and, under it, one object per joint in the skeleton's own hierarchy holding the bind
     * pose, as {@link #instantiate(ESObject, SourceModel)} builds them. No renderer, no animation, no component
     * at all: a rig to hang things on, pose or build a prefab around.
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
     * Points a renderer at the bone objects its mesh's skin table names.
     *
     * <p>The array is written down rather than resolved at draw time because whoever builds the tree
     * is holding both halves — the bones it just made and the mesh's own joint name table.
     *
     * @return how tall this model is <b>as drawn</b>, for {@code ESObject.setUnitHeight}
     */
    private static float bindRenderer(
            SkinnedMeshRendererComponent renderer, String meshRef, @Nullable Skeleton skeleton, ESObject[] bones) {
        renderer.setRootBone(rootBoneOf(bones, skeleton));
        Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, meshRef);
        if (mesh != null && skeleton != null) {
            ESObject[] meshBones = new ESObject[mesh.skinJointCount()];
            for (int i = 0; i < meshBones.length; i++) {
                int joint = skeleton.indexOf(mesh.skinJointName(i));
                meshBones[i] = joint >= 0 && joint < bones.length ? bones[joint] : null;
            }
            renderer.setBones(meshBones);
        }
        return measureHeight(mesh) * rigScale(skeleton);
    }

    /**
     * The scale the import baked onto the rig's root joint, or 1.
     *
     * <p>⚠️ {@code measureHeight} reads the mesh's own vertices, and for a <b>skinned</b> mesh those
     * are never touched by the import scale: the factor goes onto the root joint's bind scale, so
     * the geometry is drawn through it. Recording the raw number as the prefab's height would say a
     * fitted fox is 79 blocks tall while it is drawn 1.9 — and everything that reads a height, from
     * {@code ESMountFlags.FIT_HOST} to the migration in {@code PrefabFile}, would be that wrong.
     */
    private static float rigScale(@Nullable Skeleton skeleton) {
        if (skeleton == null || skeleton.jointCount() == 0) {
            return 1f;
        }
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        Vector3f scale = new Vector3f();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() < 0) {
                return bind.getScale(i, scale).y;
            }
        }
        return 1f;
    }

    /** The material slots the import manifest recorded for a mesh, or none when it has no manifest. */
    private static String[] manifestMaterials(String meshRef, String meshName) {
        var path = IResourcePath.parse(meshRef);
        if (!(path instanceof FilePath filePath)) {
            return new String[0];
        }
        File meshDir = filePath.file.getParentFile();
        File cacheDir = meshDir == null ? null : meshDir.getParentFile();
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
     * Vertical extent of a mesh's bind-pose geometry, <b>in whatever units the mesh is in</b>.
     *
     * <p>Two callers, and the distinction between them is the whole of how scale works here.
     * {@code GltfImporter} measures the <i>unscaled</i> conversion to work out the factor that puts
     * the model into blocks, and bakes it ({@code ImportSettings.fitHeight}). This class measures the
     * <i>finished</i> mesh, so what it records on the prefab root is already a height in blocks.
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

    /** The object of the skeleton's first root joint — what "the rig" points at. */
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
     * A reference to a cached asset, by <b>path</b>.
     *
     * <p>Not by display name. Names are not unique across sources — two models with a mesh called
     * {@code Cube}, or a clip called {@code Walk}, are entirely ordinary — and a name reference
     * resolves to whichever the library happens to list first. The second model then renders the
     * first one's geometry, permanently, with no error anywhere. The importer is holding the file,
     * so it writes down the file.
     */
    private static String refOf(File assetFile) {
        return new FilePath(assetFile).getPathWithType();
    }

    /**
     * The material named by the import manifest, as a path reference into this source's own cache.
     *
     * <p>Falls back to the bare name when the file is missing: a dangling path is a reference that
     * can never resolve, while a name at least still finds a same-named material if one exists.
     */
    private static String materialRef(File cacheDir, String materialName) {
        if (materialName.isEmpty()) {
            return "";
        }
        File file = new File(
                new File(cacheDir, ImportedKind.MATERIAL.folder),
                materialName + MaterialResource.INSTANCE.getFileExtension());
        return file.isFile() ? refOf(file) : materialName;
    }

    /** The skeleton asset a source imported — what a graph's tables are looked up on. */
    public static String skeletonRefOf(SourceModel source) {
        return skeletonRefOf(SourceCache.cacheDir(source.uuid()));
    }

    /** The skeleton asset this source imported. */
    private static String skeletonRefOf(File cacheDir) {
        File[] files = new File(cacheDir, ImportedKind.SKELETON.folder).listFiles((d, name) -> name.endsWith(".nbt"));
        return files == null || files.length == 0 ? "" : refOf(files[0]);
    }

    @Nullable
    private static Skeleton readSkeleton(File cacheDir) {
        File[] files = new File(cacheDir, ImportedKind.SKELETON.folder).listFiles((d, name) -> name.endsWith(".nbt"));
        if (files == null || files.length == 0) {
            return null;
        }
        try {
            CompoundTag wrapper = NbtIo.read(files[0].toPath());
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
            CompoundTag manifest = NbtIo.read(new File(cacheDir, "manifest.nbt").toPath());
            if (manifest != null) {
                return manifest.getCompound("meshMaterials");
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read cache manifest in {}", cacheDir, e);
        }
        return new CompoundTag();
    }
}
