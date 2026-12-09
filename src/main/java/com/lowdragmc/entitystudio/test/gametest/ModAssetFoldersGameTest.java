package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.cliplink.LinkFiles;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceFiles;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.asset.TagTableCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.tags.TagTables;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.AssetMounts;
import com.lowdragmc.lowdraglib2.utils.PackAssets;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;

/**
 * A namespace whose files are in a folder of its own ({@link AssetMounts}), as a mod's dev run reads them from its
 * source folder: the server finds its prefabs and assets by the ids and references that name them, and a model imported
 * into it keeps its cache there and is referenced through the namespace. And what an installed mod's jar ships, read
 * through the layers and never written over.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ModAssetFoldersGameTest {

    private static final String UUID = "00000000-0000-0000-0000-0000000000a5";

    private ModAssetFoldersGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aModsPrefabsAndAssetsAreFoundThroughItsFolder(GameTestHelper helper) {
        String namespace = "es_mount_files";
        File folder = folder(namespace);
        try {
            AssetMounts.mount(namespace, folder, namespace);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, "hello/probe");
            helper.assertTrue(PrefabLoader.write(id, new ESObject("probe")), "the dev folder takes a prefab");
            File prefab = PrefabLoader.fileFor(id);
            helper.assertTrue(inside(prefab, folder), "the prefab went to " + prefab + ", not into " + folder);
            helper.assertTrue(id.equals(PrefabLoader.idFor(prefab)), "its file names " + PrefabLoader.idFor(prefab));
            helper.assertTrue(PrefabLoader.list().contains(id), "the prefab is listed");

            String type = ESAssetKinds.BLUEPRINT.fileType();
            File asset = new File(folder, "hello/probe." + type + ".nbt");
            helper.assertTrue(AssetFile.write(asset, type, new CompoundTag()), "the dev folder takes an asset");
            String ref = AssetFile.refFor(asset);
            String expected = "file(./ldlib2/assets/" + namespace + "/hello/probe." + type + ".nbt)";
            helper.assertTrue(expected.equals(ref), "the asset is referenced as " + ref);
            helper.assertTrue(same(asset, AssetFile.fileFor(ref)), "the reference names " + AssetFile.fileFor(ref));
            helper.assertTrue(
                    new AssetFile.Source(kind -> true)
                            .refs(ESAssetKinds.BLUEPRINT)
                            .contains(ref),
                    "the asset is listed");
            helper.assertFalse(PrefabLoader.isReadOnly(id), "the dev folder is read-only");
            helper.assertTrue(
                    new PrefabLoader.Cache().template(id) != null, "the server reads the prefab out of the folder");
            helper.succeed();
        } finally {
            AssetMounts.unmount(namespace);
            deleteRecursively(folder);
        }
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aModelImportedIntoAModStaysInIt(GameTestHelper helper) {
        String namespace = "es_mount_imports";
        File folder = folder(namespace);
        SourceModel source = new SourceModel("probe.glb", UUID, ImportSettings.DEFAULT, namespace);
        try {
            AssetMounts.mount(namespace, folder, namespace);
            SourceCache.init();
            File cache = SourceCache.cacheDir(source);
            helper.assertTrue(
                    inside(cache, new File(folder, "es/cache")), "the cache is " + cache + ", not in the mod's");
            helper.assertTrue(
                    inside(SourceCache.sourceFile(source), new File(folder, "es/sources")),
                    "the model file is " + SourceCache.sourceFile(source));
            helper.assertTrue(ClipFiles.isInsideCache(cache), "the mod's cache is a cache");

            write(cache, ImportedKind.SKELETON, "probe", skeleton());
            write(cache, ImportedKind.MESH, "body", mesh());
            AssetLookup.invalidate();
            ESObject model = PrefabBuilder.instantiate(new ESObject("probe"), source);
            helper.assertTrue(model != null, "the mod's cache builds a model");
            String skeleton = PrefabBuilder.skeletonRefOf(source);
            String prefix = "file(./ldlib2/assets/" + namespace + "/es/cache/" + UUID + "/";
            helper.assertTrue(skeleton.startsWith(prefix), "the skeleton is referenced as " + skeleton);

            // an asset table in the import data is not read, one in an author's own folder called cache is
            File hidden = new File(cache, "hidden" + TagTables.SUFFIX);
            File own = new File(folder, "cache/own" + TagTables.SUFFIX);
            helper.assertTrue(AssetFile.write(hidden, TagTableCodec.TYPE, new CompoundTag()), "seeded " + hidden);
            helper.assertTrue(AssetFile.write(own, TagTableCodec.TYPE, new CompoundTag()), "seeded " + own);
            var tables = AssetFolders.collect(Map.of(namespace, folder), TagTables.SUFFIX);
            helper.assertTrue(
                    tables.keySet().equals(Set.of(namespace + "/cache/own" + TagTables.SUFFIX)),
                    "the tables read are " + tables.keySet());
            helper.succeed();
        } finally {
            AssetMounts.unmount(namespace);
            deleteRecursively(folder);
            // the library forgets the folder, so nothing later in this run lists an asset whose file is gone
            AssetLookup.invalidate();
            AssetLookup.listRefs(MeshResource.INSTANCE);
            AssetLookup.listRefs(SkeletonResource.INSTANCE);
        }
    }

    /**
     * On what a mod's jar really ships: LDLib2's UI examples, {@code ldlib2/resources/examples/} in its namespace. The
     * editors' readers read it from the jar; nothing of theirs writes over it, which would put a file of theirs in the
     * game folder in its place.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEditorsWriteNothingOverWhatAModShips(GameTestHelper helper) {
        // LDLib2 registers it with its resource type, which a dedicated server may never make
        PackAssets.registerSuffix(".ui.nbt");
        File shipped = new File(LDLib2.getAssetsDir(), "ldlib2/resources/examples/example_layout.ui.nbt");
        File elsewhere = new File(folder("es_pack_editors"), "outside" + ClipFiles.EXTENSION);
        try {
            helper.assertFalse(shipped.exists(), "the game folder holds " + shipped + ", the jar's cannot be tested");
            helper.assertTrue(AssetFiles.isReadOnly(shipped), "what LDLib2's jar ships is not read-only");
            CompoundTag read = AssetFile.readNbt(shipped);
            helper.assertTrue(read != null && !read.isEmpty(), "the asset reader does not read it from the jar");

            helper.assertFalse(ClipFiles.write(shipped, ClipDocument.empty("changed")), "a clip is written over it");
            helper.assertFalse(
                    MontageFiles.write(shipped, MontageDocument.empty("changed")), "a montage is written over it");
            helper.assertFalse(
                    SequenceFiles.write(shipped, SequenceResource.empty(), null), "a sequence is written over it");
            helper.assertFalse(
                    LinkFiles.changeEditorSegment(shipped, data -> data.putString("probe", "b")),
                    "its editor data is written");
            helper.assertTrue(ClipFiles.write(elsewhere, ClipDocument.empty("other")), "seeded " + elsewhere);
            helper.assertFalse(LinkFiles.copyWhole(elsewhere, shipped), "a file is copied over it");
            helper.assertFalse(
                    ClipProviderContainer.isWritable(new FilePath(shipped)), "the clip editor would save over it");
            helper.assertFalse(
                    AssetFile.write(shipped, TagTableCodec.TYPE, new CompoundTag()), "an asset is written over it");
            helper.assertFalse(new PrefabFile(shipped).write(new ESObject("changed")), "a prefab is written over it");
            helper.assertFalse(SceneFile.write(shipped, new CompoundTag()), "a scene is written over it");
            boolean imported;
            try {
                ImportedKind.SKELETON.write(shipped, skeleton());
                imported = true;
            } catch (IOException e) {
                imported = false;
            }
            helper.assertFalse(imported, "an import is written over it");
            helper.assertFalse(shipped.exists(), "something was written in its place");
            helper.assertTrue(read.equals(AssetFile.readNbt(shipped)), "it reads differently");
            helper.succeed();
        } catch (IOException e) {
            helper.fail("could not read " + shipped + ": " + e);
        } finally {
            deleteRecursively(elsewhere.getParentFile());
            if (shipped.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                shipped.delete();
            }
        }
    }

    /**
     * A file of ES's own of a name no pack hands out ({@code player/LICENSE}, capitals): read from the mod by that
     * name, as a model's import names its files, read-only, and said where from.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aModsFileOfAnyNameIsRead(GameTestHelper helper) {
        File license = new File(LDLib2.getAssetsDir(), EntityStudio.MODID + "/player/LICENSE");
        helper.assertFalse(license.exists(), "the game folder holds " + license + ", the mod's cannot be tested");
        helper.assertTrue(AssetFiles.isFile(license) && AssetFiles.isReadOnly(license), "not a read-only file");
        helper.assertTrue(AssetFiles.sourceOf(license) != null, "read from nowhere");
        try (var in = AssetFiles.open(license)) {
            helper.assertTrue(in.readAllBytes().length > 0, "read empty");
        } catch (IOException e) {
            helper.fail("could not read " + license + ": " + e);
        }
        // the bundle is gzipped, as the jar's player model reader expects, so this decodes every byte read
        File model = new File(license.getParentFile(), "es_player.nbt");
        try (var in = AssetFiles.open(model)) {
            CompoundTag read = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            helper.assertTrue(!read.isEmpty(), "the mod's model package is not read beside it");
        } catch (IOException e) {
            helper.fail("could not read " + model + ": " + e);
        }
        helper.succeed();
    }

    /** A fresh folder in the game directory, outside {@code ldlib2/assets}, where no mount may be. */
    private static File folder(String name) {
        File folder = new File(Platform.getGamePath().toFile(), "gametest_mounts/" + name);
        deleteRecursively(folder);
        try {
            Files.createDirectories(folder.toPath());
        } catch (IOException e) {
            throw new IllegalStateException("could not make " + folder, e);
        }
        return folder;
    }

    private static boolean same(File file, File other) {
        return other != null
                && file.getAbsoluteFile()
                        .toPath()
                        .normalize()
                        .equals(other.getAbsoluteFile().toPath().normalize());
    }

    private static boolean inside(File file, File folder) {
        return file.getAbsoluteFile()
                .toPath()
                .normalize()
                .startsWith(folder.getAbsoluteFile().toPath().normalize());
    }

    private static Skeleton skeleton() {
        return new Skeleton(new Joint[] {new Joint("Hips", -1)}, new LocalPose(1));
    }

    private static Mesh mesh() {
        float[] positions = {0f, 0f, 0f, 0.5f, 0f, 0f, 0f, 1f, 0f};
        float[] weights = {1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f};
        SubMesh submesh =
                new SubMesh(0, positions, new float[9], new float[6], null, new byte[12], weights, new int[] {0, 1, 2});
        return new Mesh("body", new String[] {"Hips"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {submesh});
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
