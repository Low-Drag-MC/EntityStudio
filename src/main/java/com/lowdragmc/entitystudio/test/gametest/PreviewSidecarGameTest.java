package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.io.File;
import java.io.IOException;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The library's editor sidecar ({@link EditorMeta}) and the inference that reads it — on real
 * {@link IResourcePath}s, which is why this is a GameTest: the path types need the registries and
 * do not exist in a plain JVM.
 *
 * <p>What the sidecar promises: set once, found again after the in-memory copy is dropped; it
 * follows the asset through a rename; it goes with the asset when the asset goes — through the
 * editor's remove, or behind its back, in which case the next load drops the dead record. It is
 * not append-only.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PreviewSidecarGameTest {

    private PreviewSidecarGameTest() {}

    /** A real file under the assets folder, so its path round-trips through {@code IResourcePath.parse}. */
    private static FilePath tempAsset(GameTestHelper helper, String name) {
        File dir = new File(LDLib2.getAssetsDir(), "entitystudio/gametest_sidecar");
        assertTrue(helper, "the scratch folder exists", dir.isDirectory() || dir.mkdirs());
        File file = new File(dir, name + ".es_animation.nbt");
        try {
            NbtIo.write(new CompoundTag(), file.toPath());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return new FilePath(file);
    }

    private static void drop(FilePath... paths) {
        for (FilePath path : paths) {
            EditorMeta.forget(path);
            path.file.delete();
        }
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRecordedPreviewIsFoundAgainAfterTheInMemoryCopyIsDropped(GameTestHelper helper) {
        FilePath walk = tempAsset(helper, "walk");
        FilePath run = tempAsset(helper, "run");
        try {
            // the key is what the path prints, and it has to read back as the same file — pruning
            // depends on that round trip
            IResourcePath parsed = IResourcePath.parse(walk.getPathWithType());
            assertTrue(helper, "the key parses back to a file path", parsed instanceof FilePath);
            assertEq(
                    helper,
                    "and to the same file",
                    walk.file.getAbsoluteFile(),
                    ((FilePath) parsed).file.getAbsoluteFile());

            assertTrue(helper, "nothing recorded to begin with", !EditorMeta.has(walk));
            EditorMeta.setPreview(
                    walk, PreviewSubject.prefab("entitystudio:hfman"), "file(./ldlib2/assets/rig.es_skeleton)");
            EditorMeta.setPreview(run, PreviewSubject.source("file(./ldlib2/assets/hf_man.es_source)"), "");

            EditorMeta.reload(); // the next read has to come from the file

            assertTrue(helper, "walk is recorded", EditorMeta.has(walk));
            assertEq(
                    helper,
                    "walk's subject",
                    PreviewSubject.prefab("entitystudio:hfman"),
                    EditorMeta.previewSubject(walk));
            assertEq(
                    helper,
                    "walk's skeleton",
                    "file(./ldlib2/assets/rig.es_skeleton)",
                    EditorMeta.previewSkeleton(walk));
            assertEq(
                    helper,
                    "run's subject",
                    PreviewSubject.source("file(./ldlib2/assets/hf_man.es_source)"),
                    EditorMeta.previewSubject(run));
            assertEq(helper, "one asset's skeleton does not leak onto another", "", EditorMeta.previewSkeleton(run));

            // a skeleton alone is still a choice worth keeping; nothing at all forgets the asset
            EditorMeta.setPreview(walk, PreviewSubject.NONE, "file(./ldlib2/assets/rig.es_skeleton)");
            assertTrue(helper, "a bare skeleton override is kept", EditorMeta.has(walk));
            EditorMeta.setPreview(walk, PreviewSubject.NONE, "");
            assertTrue(helper, "clearing both halves forgets the asset", !EditorMeta.has(walk));
        } finally {
            drop(walk, run);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void renamingAnAssetMovesItsRecordAlong(GameTestHelper helper) {
        FilePath before = tempAsset(helper, "before");
        FilePath after = tempAsset(helper, "after");
        FilePath never = tempAsset(helper, "never");
        FilePath neverEither = tempAsset(helper, "never_either");
        try {
            EditorMeta.setPreview(before, PreviewSubject.prefab("entitystudio:hfman"), "");
            EditorMeta.rename(before, after);
            assertTrue(helper, "the old path has no record", !EditorMeta.has(before));
            assertEq(
                    helper,
                    "the new path has the old record",
                    PreviewSubject.prefab("entitystudio:hfman"),
                    EditorMeta.previewSubject(after));

            EditorMeta.rename(never, neverEither);
            assertTrue(
                    helper,
                    "renaming an unrecorded asset records nothing",
                    !EditorMeta.has(never) && !EditorMeta.has(neverEither));
        } finally {
            drop(before, after, never, neverEither);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRemovedAssetsRecordGoesWithIt(GameTestHelper helper) {
        FilePath gone = tempAsset(helper, "gone");
        FilePath kept = tempAsset(helper, "kept");
        FilePath forgotten = tempAsset(helper, "forgotten");
        try {
            EditorMeta.setPreview(gone, PreviewSubject.prefab("entitystudio:hfman"), "");
            EditorMeta.setPreview(kept, PreviewSubject.prefab("entitystudio:hfman"), "");
            EditorMeta.setPreview(forgotten, PreviewSubject.prefab("entitystudio:hfman"), "");

            // through the editor: the container forgets on removal
            EditorMeta.forget(forgotten);
            assertTrue(helper, "forget drops the record", !EditorMeta.has(forgotten));

            // behind the editor's back: the file goes, the next load prunes the record
            assertTrue(helper, "the asset file was deleted", gone.file.delete());
            EditorMeta.reload();
            assertTrue(helper, "a record whose asset is gone is not loaded", !EditorMeta.has(gone));
            assertTrue(helper, "a record whose asset is still there is", EditorMeta.has(kept));

            // and on demand, without a reload
            FilePath later = tempAsset(helper, "later");
            EditorMeta.setPreview(later, PreviewSubject.prefab("entitystudio:hfman"), "");
            assertTrue(helper, "the second asset file was deleted", later.file.delete());
            assertEq(helper, "pruneDead reports the one that went", 1, EditorMeta.pruneDead());
            assertTrue(helper, "and it is gone", !EditorMeta.has(later));
        } finally {
            drop(gone, kept, forgotten);
        }
        helper.succeed();
    }

    /**
     * A skeleton or blend space file from before the sidecar carried {@code previewSource} in its
     * asset tag. The codecs no longer write the key, so the first open moves the value into the
     * sidecar — otherwise the next save would have dropped the author's choice on the floor.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOldFilesPreviewSourceIsMovedIntoTheSidecarOnce(GameTestHelper helper) {
        File dir = new File(LDLib2.getAssetsDir(), "entitystudio/gametest_sidecar");
        assertTrue(helper, "the scratch folder exists", dir.isDirectory() || dir.mkdirs());
        FilePath rig = new FilePath(new File(dir, "old_rig.es_skeleton.nbt"));
        try {
            Skeleton skeleton = new Skeleton(new Joint[] {new Joint("root", -1)}, new LocalPose(1));
            CompoundTag data = SkeletonCodec.write(skeleton);
            data.putString("previewSource", "models/fox.es_source"); // what the old codec wrote
            CompoundTag wrapper = new CompoundTag();
            wrapper.putString("type", "es_skeleton");
            wrapper.put("data", data);
            NbtIo.write(wrapper, rig.file.toPath());

            assertEq(
                    helper,
                    "the old key is read as a Source Model subject",
                    PreviewSubject.source("models/fox.es_source"),
                    PreviewSubjects.legacySourceOf(rig));
            assertTrue(helper, "nothing in the sidecar yet", !EditorMeta.has(rig));
            assertEq(
                    helper,
                    "recordedOrLegacy answers with it",
                    PreviewSubject.source("models/fox.es_source"),
                    PreviewSubjects.recordedOrLegacy(rig));
            assertEq(
                    helper,
                    "and moved it into the sidecar",
                    PreviewSubject.source("models/fox.es_source"),
                    EditorMeta.previewSubject(rig));

            // a save through today's codec drops the key from the file; the sidecar still knows
            wrapper.put("data", SkeletonCodec.write(skeleton));
            NbtIo.write(wrapper, rig.file.toPath());
            assertEq(helper, "the file no longer says", PreviewSubject.NONE, PreviewSubjects.legacySourceOf(rig));
            assertEq(
                    helper,
                    "the sidecar still does",
                    PreviewSubject.source("models/fox.es_source"),
                    PreviewSubjects.recordedOrLegacy(rig));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            drop(rig);
        }
        helper.succeed();
    }

    /**
     * A record is followed only while what it names exists. A prefab that has been deleted is
     * passed over — the chain goes on to the next answer — rather than turned into an empty
     * viewport; the record itself stays, because the prefab may come back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRecordWhoseSubjectIsGoneIsPassedOverNotShownEmpty(GameTestHelper helper) {
        FilePath clip = tempAsset(helper, "dangling");
        ResourceLocation prefabId =
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gametest_sidecar_prefab");
        ResourceLocation riglessId =
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gametest_sidecar_rigless");
        File prefabFile = PrefabLoader.fileFor(prefabId);
        File riglessFile = PrefabLoader.fileFor(riglessId);
        try {
            // a prefab with a rig: a pose source that names a skeleton is what a viewport can stand up
            ESObject rigged = new ESObject("Scratch");
            rigged.addComponent(new AnimationComponent()).setSkeletonRef("es_skeleton(Scratch)");
            assertTrue(helper, "a scratch prefab was written", PrefabLoader.write(prefabId, rigged));
            assertTrue(helper, "and a rig-less one", PrefabLoader.write(riglessId, new ESObject("Camera")));
            PreviewSubject onPrefab = PreviewSubject.prefab(prefabId.toString());
            assertTrue(helper, "a prefab on disk with a rig resolves", PreviewSubjects.resolves(onPrefab));
            assertTrue(
                    helper,
                    "a prefab with nothing to pose does not, however much it exists",
                    !PreviewSubjects.resolves(PreviewSubject.prefab(riglessId.toString())));
            assertTrue(
                    helper,
                    "a prefab that is not on disk does not",
                    !PreviewSubjects.resolves(PreviewSubject.prefab("entitystudio:__never_written__")));
            assertTrue(helper, "nor does nothing", !PreviewSubjects.resolves(PreviewSubject.NONE));

            EditorMeta.setPreview(clip, onPrefab, "");
            assertEq(
                    helper,
                    "while the prefab exists, inference answers with the record",
                    onPrefab,
                    PreviewSubjects.infer(clip, null, null, ""));

            assertTrue(helper, "the prefab was deleted", prefabFile.delete());
            assertEq(
                    helper,
                    "once it is gone the record is passed over — nothing else resolves here, so none",
                    PreviewSubject.NONE,
                    PreviewSubjects.infer(clip, null, null, ""));
            assertEq(helper, "but the record itself is kept", onPrefab, EditorMeta.previewSubject(clip));
        } finally {
            drop(clip);
            prefabFile.delete();
            riglessFile.delete();
        }
        helper.succeed();
    }

    /** The write-through listener a read-only editor hangs on its state: no I/O until the choice changes. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void followWritesThroughOnlyWhenTheChoiceChanges(GameTestHelper helper) {
        FilePath clip = tempAsset(helper, "followed");
        try {
            PreviewSubject[] subject = {PreviewSubject.NONE};
            String[] skeleton = {""};
            Runnable follower = EditorMeta.follow(clip, () -> subject[0], () -> skeleton[0]);

            follower.run();
            assertTrue(helper, "an unchanged choice writes nothing", !EditorMeta.has(clip));

            subject[0] = PreviewSubject.prefab("entitystudio:hfman");
            follower.run();
            assertEq(
                    helper,
                    "a changed subject is written",
                    PreviewSubject.prefab("entitystudio:hfman"),
                    EditorMeta.previewSubject(clip));

            skeleton[0] = "file(./ldlib2/assets/rig.es_skeleton)";
            follower.run();
            assertEq(
                    helper,
                    "a changed skeleton is written",
                    "file(./ldlib2/assets/rig.es_skeleton)",
                    EditorMeta.previewSkeleton(clip));

            subject[0] = PreviewSubject.NONE;
            skeleton[0] = "";
            follower.run();
            assertTrue(helper, "clearing both through the listener forgets the asset", !EditorMeta.has(clip));
        } finally {
            drop(clip);
        }
        helper.succeed();
    }
}
