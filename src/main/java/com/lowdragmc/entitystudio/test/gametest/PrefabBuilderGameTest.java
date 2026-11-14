package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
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
import java.io.File;
import java.io.IOException;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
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

    private static void write(File cacheDir, ImportedKind kind, String name, Object asset) {
        try {
            kind.write(new File(new File(cacheDir, kind.folder), name + kind.extension()), asset);
        } catch (IOException e) {
            throw new IllegalStateException("could not seed the cache folder " + cacheDir, e);
        }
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
