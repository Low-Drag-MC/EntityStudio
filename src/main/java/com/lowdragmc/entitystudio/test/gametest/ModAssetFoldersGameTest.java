package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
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
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceFiles;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.asset.TagTableCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.tags.TagTables;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.utils.AssetMounts;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;

/**
 * A namespace whose files are in a folder of its own ({@link AssetMounts}): a mod's, as its dev run reads them from its
 * source folder and as an installed mod's copy is read. The server finds its prefabs and assets by the ids and
 * references that name them; a model imported into it keeps its cache there and is referenced through the namespace;
 * and once the folder is a mod's copy, nothing writes, re-parses or deletes in it.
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
            AssetMounts.mount(namespace, folder, true, AssetMounts.Kind.CUSTOM, namespace);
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

            // the same folder as an installed mod's copy
            long written = prefab.lastModified();
            AssetMounts.mount(namespace, folder, false, AssetMounts.Kind.CUSTOM, namespace);
            helper.assertTrue(PrefabLoader.isReadOnly(id), "a mod's copy is read-only");
            helper.assertFalse(PrefabLoader.write(id, new ESObject("changed")), "a mod's copy takes no prefab");
            helper.assertTrue(prefab.lastModified() == written, "the prefab was written over");
            helper.assertTrue(
                    new PrefabLoader.Cache().template(id) != null, "the server reads the prefab out of the copy");
            helper.assertTrue(same(asset, AssetFile.fileFor(ref)), "the reference still names the copy's file");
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
            AssetMounts.mount(namespace, folder, true, AssetMounts.Kind.CUSTOM, namespace);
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

            // a mod's copy: never parsed again (its model file is not even there), never deleted
            AssetMounts.mount(namespace, folder, false, AssetMounts.Kind.CUSTOM, namespace);
            File mesh = new File(cache, ImportedKind.MESH.folder + "/body" + ImportedKind.MESH.extension());
            helper.assertTrue(SourceCache.ensureParsed(source).isEmpty(), "a mod's import reports a problem");
            helper.assertTrue(mesh.isFile(), "checking a mod's import deleted its cache");
            SourceCache.remove(source);
            helper.assertTrue(mesh.isFile(), "removing a mod's source deleted its cache");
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

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEditorsWriteNothingIntoAModsCopy(GameTestHelper helper) {
        String namespace = "es_mount_editors";
        File folder = folder(namespace);
        File clip = new File(folder, "clips/walk" + ClipFiles.EXTENSION);
        File montage = new File(folder, "montages/swing" + MontageResource.INSTANCE.getFileExtension());
        File sequence = new File(folder, "sequences/intro" + SequenceFiles.EXTENSION);
        File elsewhere = new File(folder.getParentFile(), namespace + "_outside" + ClipFiles.EXTENSION);
        try {
            // what the read-only phase is refused, taken while the folder can be written
            AssetMounts.mount(namespace, folder, true, AssetMounts.Kind.CUSTOM, namespace);
            helper.assertTrue(ClipFiles.write(clip, ClipDocument.empty("walk")), "the dev folder takes a clip");
            helper.assertTrue(
                    MontageFiles.write(montage, MontageDocument.empty("swing")), "the dev folder takes a montage");
            helper.assertTrue(
                    SequenceFiles.write(sequence, SequenceResource.empty(), null), "the dev folder takes a sequence");
            helper.assertTrue(
                    LinkFiles.changeEditorSegment(clip, editor -> editor.putString("probe", "a")),
                    "the dev folder takes a clip's editor data");
            helper.assertTrue(ClipFiles.write(elsewhere, ClipDocument.empty("other")), "seeded " + elsewhere);
            helper.assertTrue(LinkFiles.copyWhole(elsewhere, clip), "the dev folder takes a copy over a clip");
            byte[] clipBytes = bytes(clip);
            byte[] montageBytes = bytes(montage);
            byte[] sequenceBytes = bytes(sequence);

            AssetMounts.mount(namespace, folder, false, AssetMounts.Kind.CUSTOM, namespace);
            helper.assertFalse(ClipFiles.write(clip, ClipDocument.empty("changed")), "a mod's copy takes a clip");
            helper.assertFalse(
                    MontageFiles.write(montage, MontageDocument.empty("changed")), "a mod's copy takes a montage");
            CompoundTag editor = new CompoundTag();
            editor.putString("probe", "b");
            helper.assertFalse(
                    SequenceFiles.write(sequence, SequenceResource.empty(), editor), "a mod's copy takes a sequence");
            helper.assertFalse(
                    LinkFiles.changeEditorSegment(clip, data -> data.putString("probe", "b")),
                    "a mod's copy takes a clip's editor data");
            helper.assertTrue(ClipFiles.write(elsewhere, ClipDocument.empty("changed")), "rewrote " + elsewhere);
            helper.assertFalse(LinkFiles.copyWhole(elsewhere, clip), "a mod's copy takes a copy over a clip");
            helper.assertTrue(Arrays.equals(clipBytes, bytes(clip)), "the clip was written over");
            helper.assertTrue(Arrays.equals(montageBytes, bytes(montage)), "the montage was written over");
            helper.assertTrue(Arrays.equals(sequenceBytes, bytes(sequence)), "the sequence was written over");
            helper.succeed();
        } finally {
            AssetMounts.unmount(namespace);
            deleteRecursively(folder);
            //noinspection ResultOfMethodCallIgnored
            elsewhere.delete();
        }
    }

    private static byte[] bytes(File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (IOException e) {
            throw new IllegalStateException("could not read " + file, e);
        }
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
