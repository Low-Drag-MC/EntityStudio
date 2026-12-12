package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;

/**
 * What {@link PrefabBuilder} records about an imported model, on a cache folder written by hand in the shape an import
 * leaves. A GameTest because the builder finds the mesh through the library's cache provider.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PrefabBuilderGameTest {

    private static final String UUID = "00000000-0000-0000-0000-00000000001c";
    /** One folder per test: GameTests in a batch run side by side, and each deletes its folder at the end. */
    private static final String DROPPED_UUID = "00000000-0000-0000-0000-00000000001d";

    private static final String LOOSE_UUID = "00000000-0000-0000-0000-00000000001e";

    private PrefabBuilderGameTest() {}

    /**
     * A Mixamo-shaped rig: the armature root carries a scale of 0.01 and the inverse bind cancels it, so the mesh draws
     * at the size its vertices say. The recorded height is that size, the one {@code ESMountFlags.FIT_HOST} divides by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRootJointScaleDoesNotShrinkTheRecordedHeight(GameTestHelper helper) {
        SourceCache.init();
        File dir = SourceCache.cacheDir(UUID);
        try {
            LocalPose bind = new LocalPose(2);
            bind.setScale(0, 0.01f, 0.01f, 0.01f);
            bind.setTranslation(1, 0f, 100f, 0f);
            Skeleton skeleton = new Skeleton(new Joint[] {new Joint("Armature", -1), new Joint("Hips", 0)}, bind);
            Matrix4f hipsInverseBind =
                    new Matrix4f().scale(0.01f).translate(0f, 100f, 0f).invert();

            float height = 1.5f;
            float[] positions = {0f, 0f, 0f, 0.5f, 0f, 0f, 0f, height, 0f};
            float[] weights = {1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f};
            SubMesh submesh = new SubMesh(
                    0, positions, new float[9], new float[6], null, new byte[12], weights, new int[] {0, 1, 2});
            Mesh mesh =
                    new Mesh("body", new String[] {"Hips"}, new Matrix4f[] {hipsInverseBind}, new SubMesh[] {submesh});

            write(dir, ImportedKind.SKELETON, "probe", skeleton);
            write(dir, ImportedKind.MESH, "body", mesh);
            AssetLookup.invalidate();

            ESObject model = PrefabBuilder.instantiate(
                    new ESObject("probe"), new SourceModel("probe.glb", UUID, ImportSettings.DEFAULT));
            helper.assertTrue(model != null, "the cache folder should build a model");
            helper.assertTrue(
                    Math.abs(model.unitHeight() - height) < 1e-4f,
                    "the recorded height should be the drawn " + height + ", got " + model.unitHeight());
            helper.succeed();
        } finally {
            deleteRecursively(dir);
            // and make the library forget the folder, so nothing later in this run lists an asset whose file is gone
            AssetLookup.invalidate();
            AssetLookup.listRefs(MeshResource.INSTANCE);
            AssetLookup.listRefs(SkeletonResource.INSTANCE);
        }
    }

    /**
     * A mesh dragged into the Hierarchy on its own: one object with a plain renderer of it (skinned or not, as nothing
     * brings a rig), and in each slot the material the import that wrote it gave that slot, read from the manifest
     * beside it. A material the manifest names but the import did not write (left out of its selection) leaves its slot
     * empty, not a name that would find another model's material.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDroppedMeshTakesTheMaterialsItsImportGaveIt(GameTestHelper helper) {
        SourceCache.init();
        File dir = SourceCache.cacheDir(DROPPED_UUID);
        try {
            Mesh mesh = twoSlotMesh();
            File meshFile = write(dir, ImportedKind.MESH, "crate", mesh);
            File woodFile = write(dir, ImportedKind.MATERIAL, "Wood", MaterialData.defaultMaterial("Wood"));
            CompoundTag bindings = new CompoundTag();
            ListTag slots = new ListTag();
            slots.add(StringTag.valueOf("Wood"));
            // Blender's name for every first material: one by that name elsewhere would answer to it
            slots.add(StringTag.valueOf("Material"));
            bindings.put("crate", slots);
            CompoundTag manifest = new CompoundTag();
            manifest.put("meshMaterials", bindings);
            NbtIo.write(manifest, new File(dir, "manifest.nbt").toPath());

            ESObject parent = new ESObject("parent");
            FilePath path = new FilePath(meshFile);
            ESObject placed = PrefabBuilder.instantiate(parent, mesh, path);
            helper.assertTrue(placed.parent() == parent, "the mesh's object should hang under the drop target");
            helper.assertTrue("crate".equals(placed.name()), "named after the asset, got " + placed.name());
            MeshRendererComponent renderer = placed.getComponent(MeshRendererComponent.class);
            helper.assertTrue(
                    renderer != null && placed.getComponent(SkinnedMeshRendererComponent.class) == null,
                    "a skinned mesh on its own should get a plain renderer");
            helper.assertTrue(
                    path.getPathWithType().equals(renderer.meshName()),
                    "the renderer should name the mesh by its path, got " + renderer.meshName());
            String[] materials = renderer.materials();
            helper.assertTrue(
                    materials.length == 2
                            && new FilePath(woodFile).getPathWithType().equals(materials[0])
                            && materials[1].isEmpty(),
                    "slot 0 should be the import's Wood and slot 1, left out of the import, empty, got "
                            + Arrays.toString(materials));
            helper.succeed();
        } catch (IOException e) {
            throw new IllegalStateException("could not write the manifest in " + dir, e);
        } finally {
            deleteRecursively(dir);
            AssetLookup.invalidate();
        }
    }

    /** A mesh with no import behind it records no material anywhere, so every slot is left unassigned. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDroppedMeshWithNoImportBehindItHasEmptySlots(GameTestHelper helper) {
        SourceCache.init();
        File dir = SourceCache.cacheDir(LOOSE_UUID);
        try {
            Mesh mesh = twoSlotMesh();
            File meshFile = write(dir, ImportedKind.MESH, "crate", mesh);
            ESObject placed = PrefabBuilder.instantiate(new ESObject("parent"), mesh, new FilePath(meshFile));
            String[] materials =
                    placed.getComponent(MeshRendererComponent.class).materials();
            helper.assertTrue(
                    materials.length == 2 && materials[0].isEmpty() && materials[1].isEmpty(),
                    "every slot should be unassigned, got " + Arrays.toString(materials));
            helper.succeed();
        } finally {
            deleteRecursively(dir);
            AssetLookup.invalidate();
        }
    }

    /** Two slots, skinned to one joint. */
    private static Mesh twoSlotMesh() {
        float[] positions = {0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f};
        float[] weights = {1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f};
        SubMesh first =
                new SubMesh(0, positions, new float[9], new float[6], null, new byte[12], weights, new int[] {0, 1, 2});
        SubMesh second =
                new SubMesh(1, positions, new float[9], new float[6], null, new byte[12], weights, new int[] {0, 2, 1});
        return new Mesh("crate", new String[] {"Root"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {first, second});
    }

    private static File write(File cacheDir, ImportedKind kind, String name, Object asset) {
        File file = new File(new File(cacheDir, kind.folder), name + kind.extension());
        try {
            kind.write(file, asset);
        } catch (IOException e) {
            throw new IllegalStateException("could not seed the cache folder " + cacheDir, e);
        }
        return file;
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
