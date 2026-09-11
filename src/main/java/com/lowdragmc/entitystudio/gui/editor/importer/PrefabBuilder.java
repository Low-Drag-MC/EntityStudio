package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;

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
    private PrefabBuilder() {
    }

    /** @return the created model root (already parented under {@code parent}), or null when the cache is empty. */
    @Nullable
    public static ESObject instantiate(ESObject parent, SourceModel source) {
        File dir = SourceCache.cacheDir(source.uuid());
        if (!dir.isDirectory()) {
            return null;
        }
        String base = source.fileName().replaceAll("\\.(gltf|glb)$", "");
        ESObject modelRoot = new ESObject(base);

        // one object per joint, in the skeleton's own hierarchy, holding the bind pose — which is
        // also the reference pose the author edits when nothing is animating
        Skeleton skeleton = readSkeleton(dir);
        ESObject[] bones = buildBones(modelRoot, skeleton);

        // material bindings come from the import manifest (meshes are pure geometry): the
        // renderer's materials are assigned EXPLICITLY here, Unity sharedMaterials semantics
        CompoundTag meshMaterials = readManifestBindings(dir);
        File[] meshFiles = new File(dir, "mesh").listFiles((d, name) -> name.endsWith(".nbt"));
        float height = 0f;
        if (meshFiles != null) {
            for (File meshFile : meshFiles) {
                String meshName = meshFile.getName().replaceAll("\\.es_mesh\\.nbt$", "");
                String meshRef = refOf(meshFile);
                ESObject meshObject = new ESObject(meshName);
                var renderer = meshObject.addComponent(new SkinnedMeshRendererComponent());
                renderer.setMeshName(meshRef);
                ListTag slotNames = meshMaterials.getList(meshName, Tag.TAG_STRING);
                String[] materials = new String[slotNames.size()];
                for (int slot = 0; slot < materials.length; slot++) {
                    materials[slot] = materialRef(dir, slotNames.getString(slot));
                }
                renderer.setMaterials(materials);
                modelRoot.addChild(meshObject);
                // the importer holds both halves — the bones it just made and the mesh's own joint
                // name table — so it writes the array down instead of leaving the renderer to work
                // it out again at draw time
                height = Math.max(height, bindRenderer(renderer, meshRef, skeleton, bones));
            }
        }
        if (meshFiles == null || meshFiles.length == 0) {
            return null;
        }
        fitToBlocks(modelRoot, height);

        // sources with clips get an Animation component on the model root, ready to play — so
        // "import a model" already produces something that moves, before any graph is authored
        File[] clipFiles = new File(dir, "animation").listFiles((d, name) -> name.endsWith(".nbt"));
        if (clipFiles != null && clipFiles.length > 0) {
            var animation = modelRoot.addComponent(new AnimationComponent());
            animation.setClipName(refOf(clipFiles[0]));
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
            fitToBlocks(modelRoot, bindRenderer(renderer, meshRef, skeleton, bones));
        }

        var animation = modelRoot.addComponent(new AnimationComponent());
        animation.setSkeletonRef(skeletonRef);
        animation.setRootBone(rootBoneOf(bones, skeleton));
        animation.setBones(bones);
        parent.addChild(modelRoot);
        return modelRoot;
    }

    /**
     * <b>Puts a measured model into blocks, on its own root transform.</b>
     *
     * <p>glTF has no unit convention and exporters do not agree: the Khronos fox is 79 units tall,
     * a Mixamo rig about 1. The importer measures the bind pose and writes the scale that brings it
     * to {@link ESObject#AUTHORED_HEIGHT} — the same normalisation the renderer used to do
     * invisibly, at draw time, against whatever entity the prefab happened to be mounted on.
     *
     * <p>⚠️ On the transform, deliberately, and that is the whole point of doing it here. It is a
     * number the author can see in the Inspector and change — a fox that should be 0.6 blocks is one
     * field away — and it is the same number in the editor and in the game, because it is part of
     * the asset rather than something the renderer works out. {@code unitHeight} is kept, now
     * meaning "how tall this prefab is in blocks", for the two things that still need it: nesting
     * one prefab inside another's unit space, and {@code ESMountFlags.FIT_HOST}.
     *
     * <p>A model the importer could not measure (no mesh — an animation-only import) is left alone:
     * a scale derived from a height of zero is an infinity, and "I do not know" is the honest answer.
     */
    private static void fitToBlocks(ESObject modelRoot, float measuredHeight) {
        if (measuredHeight <= 1e-4f) {
            return;
        }
        modelRoot.transform().localScale().mul(ESObject.AUTHORED_HEIGHT / measuredHeight);
        modelRoot.setUnitHeight(ESObject.AUTHORED_HEIGHT);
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
     * @return the mesh's bind-pose height, for {@code ESObject.setUnitHeight}
     */
    private static float bindRenderer(SkinnedMeshRendererComponent renderer, String meshRef,
                                      @Nullable Skeleton skeleton, ESObject[] bones) {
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
        return measureHeight(mesh);
    }

    /** The material slots the import manifest recorded for a mesh, or none when it has no manifest. */
    private static String[] manifestMaterials(String meshRef, String meshName) {
        var path = com.lowdragmc.lowdraglib2.editor.resource.IResourcePath.parse(meshRef);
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
     * Vertical extent of a mesh's bind-pose geometry, in model units.
     *
     * <p>glTF carries no unit convention — the Khronos Fox is ~100 units tall, a Mixamo rig ~1 — so
     * a model dropped into the world at 1:1 is either invisible or fills the screen. Measuring it
     * once at import and recording it on the prefab root lets an entity normalise against its own
     * height instead of demanding that every model be re-exported to a house scale.
     */
    private static float measureHeight(@Nullable Mesh mesh) {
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
        File file = new File(new File(cacheDir, "material"),
                materialName + MaterialResource.INSTANCE.getFileExtension());
        return file.isFile() ? refOf(file) : materialName;
    }

    /** The skeleton asset a source imported — what a graph's tables are looked up on. */
    public static String skeletonRefOf(SourceModel source) {
        return skeletonRefOf(SourceCache.cacheDir(source.uuid()));
    }

    /** The skeleton asset this source imported. */
    private static String skeletonRefOf(File cacheDir) {
        File[] files = new File(cacheDir, "skeleton").listFiles((d, name) -> name.endsWith(".nbt"));
        return files == null || files.length == 0 ? "" : refOf(files[0]);
    }

    @Nullable
    private static Skeleton readSkeleton(File cacheDir) {
        File[] files = new File(cacheDir, "skeleton").listFiles((d, name) -> name.endsWith(".nbt"));
        if (files == null || files.length == 0) {
            return null;
        }
        try {
            CompoundTag wrapper = NbtIo.read(files[0].toPath());
            if (wrapper != null && wrapper.contains("data")) {
                return com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec.read(wrapper.getCompound("data"));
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
