package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedClips;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * Enable Root Motion set on a clip of an import (doc 95): kept by the source's record, written into the cache's one
 * file at once with nothing else of the cache touched, handed out by the library, and a montage of the clip carries the
 * body only once it is set. A source nobody set anything on is saved as before.
 *
 * <p>The cache is seeded with the writer the import itself uses ({@link ImportedKind#write}): importing is the
 * editor's, and loads the client's render caches. That a re-import keeps what is set is the clip editor's scenario
 * ({@code es_import_clip_root_motion}), which imports a real file.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ImportedClipRootMotionGameTest {

    private static final String FILE = "es_probe_root_glide.gltf";
    private static final String CLIP = "glide";
    private static final String MONTAGE_REF = "glide_m";
    /** Blocks the root travels over the clip's one second. */
    private static final float GLIDE = 3f;

    private ImportedClipRootMotionGameTest() {}

    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void rootMotionSetOnAClipOfAnImportCarriesTheBody(GameTestHelper helper) {
        SourceCache.init();
        SourceModel imported = SourceModel.create(FILE);
        IResourceProvider<SourceModel> records = ResourceFolders.library(SourceModelResource.INSTANCE);
        IResourcePath recordPath = null;
        File cache = SourceCache.cacheDir(imported);
        try {
            assertTrue(helper, "the library keeps source records", records != null);
            recordPath = records.createSubPath("es_probe_root_glide");
            assertTrue(helper, "the source's record is written", records.addResource(recordPath, imported));
            File clipFile = cached(cache, CLIP);
            ImportedKind.ANIMATION.write(
                    clipFile, ESGameTestHelpers.rootMotionClip(CLIP, GLIDE).withRootMotionEnabled(false));
            ImportedKind.ANIMATION.write(cached(cache, "stay"), constX("stay", "root", 0f, 1f, true));
            AssetLookup.invalidate();
            CompoundTag asImported = NbtFiles.read(clipFile.toPath());
            Map<String, byte[]> cacheBefore = snapshot(cache);

            // control: as imported, the clip carries the glide as its root motion and does not use it
            Clip off = loaded(clipFile);
            assertTrue(helper, "an import leaves root motion off", !off.enableRootMotion() && !off.forceRootLock());
            float travel = horizontalTravel(off);
            assertTrue(helper, "the clip carries the glide as root motion, got " + travel, travel > 2f);
            float stoodStill = carried(helper, off);
            assertTrue(
                    helper, "with it off, the montage leaves the body where it was: " + stoodStill, stoodStill < 0.1f);

            // set it
            ImportedClips.Owner owner = ImportedClips.ownerOf(clipFile);
            assertTrue(helper, "the clip file is known as this import's", owner != null && owner.canEdit());
            assertTrue(helper, "named as its file is", CLIP.equals(owner.clip()));
            assertTrue(helper, "set", ImportedClips.setRootMotion(clipFile, true, false));

            Map<String, byte[]> cacheAfter = snapshot(cache);
            assertTrue(
                    helper, "the same files in the cache", cacheBefore.keySet().equals(cacheAfter.keySet()));
            for (var entry : cacheBefore.entrySet()) {
                if (!entry.getKey().equals(clipFile.getName())) {
                    assertTrue(
                            helper,
                            "nothing else in the cache was rewritten: " + entry.getKey(),
                            Arrays.equals(entry.getValue(), cacheAfter.get(entry.getKey())));
                }
            }
            CompoundTag setTag = NbtFiles.read(clipFile.toPath());
            CompoundTag withoutFlag = setTag.copy();
            withoutFlag.getCompound("data").remove("enableRootMotion");
            assertTrue(
                    helper,
                    "the clip's file differs from the import's by the one flag",
                    setTag.getCompound("data").getBoolean("enableRootMotion") && withoutFlag.equals(asImported));

            SourceModel stored = AssetLookup.findByRef(SourceModelResource.INSTANCE, recordPath.getPathWithType());
            assertTrue(helper, "the record came back", stored != null);
            assertTrue(
                    helper,
                    "the record keeps it, got " + stored.clips(),
                    stored.clips().flags(CLIP).equals(new SourceClipSettings.ClipFlags(true, false)));
            assertTrue(
                    helper,
                    "and its import settings as they were",
                    stored.settings().equals(imported.settings()));

            Clip on = loaded(clipFile);
            assertTrue(helper, "the library hands out the clip with it on", on.enableRootMotion());
            float went = carried(helper, on);
            assertTrue(
                    helper,
                    "with it on, the montage carries the body the clip's travel: " + went + " of " + travel,
                    Math.abs(went - travel) < 0.35f);

            // Force Root Lock beside it
            assertTrue(helper, "set with the lock", ImportedClips.setRootMotion(clipFile, true, true));
            Clip locked = loaded(clipFile);
            SourceModel lockedRecord =
                    AssetLookup.findByRef(SourceModelResource.INSTANCE, recordPath.getPathWithType());
            assertTrue(
                    helper,
                    "the lock is handed out and kept",
                    locked.enableRootMotion()
                            && locked.forceRootLock()
                            && lockedRecord != null
                            && lockedRecord.clips().flags(CLIP).equals(new SourceClipSettings.ClipFlags(true, true)));

            // and off again is the import's own clip. Compared as a compound: a key put in and taken out again can
            // leave the others in another order on the disk
            assertTrue(helper, "cleared", ImportedClips.setRootMotion(clipFile, false, false));
            assertTrue(
                    helper,
                    "off again, the clip's file is the import's",
                    asImported.equals(NbtFiles.read(clipFile.toPath())));
            SourceModel cleared = AssetLookup.findByRef(SourceModelResource.INSTANCE, recordPath.getPathWithType());
            assertTrue(
                    helper,
                    "and the record keeps nothing",
                    cleared != null && cleared.clips().isEmpty());
            Clip offAgain = loaded(clipFile);
            assertTrue(
                    helper, "the library hands it out off", !offAgain.enableRootMotion() && !offAgain.forceRootLock());

            // a file no import owns is refused, and nothing is written
            File stray = new File(SourceCache.sourcesDir(), CLIP + ImportedKind.ANIMATION.extension());
            assertTrue(helper, "a file outside any cache is refused", !ImportedClips.setRootMotion(stray, true, false));
            assertTrue(helper, "and not made", !stray.exists());
            File orphan = cached(SourceCache.cacheDir("00000000-0000-0000-0000-00000000c11c"), CLIP);
            ImportedKind.ANIMATION.write(orphan, off);
            assertTrue(
                    helper,
                    "a cache whose source is not in the library is refused",
                    !ImportedClips.setRootMotion(orphan, true, false)
                            && !loaded(orphan).enableRootMotion());
            helper.succeed();
        } catch (IOException e) {
            helper.fail("io: " + e);
        } finally {
            if (recordPath != null && records != null) {
                records.removeResource(recordPath);
            }
            SourceCache.remove(imported);
            deleteRecursively(SourceCache.cacheDir("00000000-0000-0000-0000-00000000c11c"));
            AssetLookup.invalidate();
            ClipResource.INSTANCE.getResourceInstance().clearCache();
        }
    }

    /**
     * Forgetting what a source keeps for a clip (the Inspector's Remove): for a name the import no longer writes, only
     * the record changes and no file is made; for an imported clip, its file is the import's own again, and the library
     * hands it out off. What is kept for other clips stays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void forgettingAClipsSettingTakesItOutOfTheRecordAndTheClip(GameTestHelper helper) {
        SourceCache.init();
        SourceClipSettings.ClipFlags on = new SourceClipSettings.ClipFlags(true, false);
        SourceClipSettings.ClipFlags locked = new SourceClipSettings.ClipFlags(true, true);
        SourceModel imported = SourceModel.create("es_probe_forget.gltf");
        imported = imported.withClips(
                imported.clips().with(CLIP, on).with("gone", locked).with("stay", on));
        IResourceProvider<SourceModel> records = ResourceFolders.library(SourceModelResource.INSTANCE);
        IResourcePath recordPath = null;
        File cache = SourceCache.cacheDir(imported);
        try {
            assertTrue(helper, "the library keeps source records", records != null);
            recordPath = records.createSubPath("es_probe_forget");
            assertTrue(helper, "the source's record is written", records.addResource(recordPath, imported));
            Clip glide = ESGameTestHelpers.rootMotionClip(CLIP, GLIDE).withRootMotionEnabled(false);
            File asImportedFile = cached(cache, "as_imported");
            ImportedKind.ANIMATION.write(asImportedFile, glide);
            CompoundTag asImported = NbtFiles.read(asImportedFile.toPath());
            Files.delete(asImportedFile.toPath());
            File clipFile = cached(cache, CLIP);
            ImportedKind.ANIMATION.write(clipFile, glide.withRootMotionEnabled(true));
            File stayFile = cached(cache, "stay");
            ImportedKind.ANIMATION.write(
                    stayFile, constX("stay", "root", 0f, 1f, true).withRootMotionEnabled(true));
            AssetLookup.invalidate();
            byte[] stayBefore = Files.readAllBytes(stayFile.toPath());

            assertTrue(
                    helper,
                    "a clip's file is where the import writes it",
                    ImportedClips.fileOf(imported, CLIP).equals(clipFile));
            File goneFile = ImportedClips.fileOf(imported, "gone");
            assertTrue(helper, "control: the import wrote no clip called gone", !goneFile.exists());
            assertTrue(
                    helper,
                    "control: the library hands the clip out on",
                    loaded(clipFile).enableRootMotion());

            // a name the import no longer writes
            assertTrue(
                    helper,
                    "gone forgotten",
                    ImportedClips.forget(new ImportedClips.Owner(records, recordPath, stored(recordPath), "gone")));
            SourceModel afterGone = stored(recordPath);
            assertTrue(
                    helper,
                    "the record keeps the other two, got " + afterGone.clips(),
                    afterGone.clips().byClip().keySet().equals(Set.of(CLIP, "stay"))
                            && afterGone.clips().flags(CLIP).equals(on));
            assertTrue(helper, "and no file was made for it", !goneFile.exists());
            assertTrue(
                    helper,
                    "the import settings as they were",
                    afterGone.settings().equals(imported.settings()));

            // an imported clip
            assertTrue(
                    helper,
                    "the glide forgotten",
                    ImportedClips.forget(new ImportedClips.Owner(records, recordPath, afterGone, CLIP)));
            SourceModel afterGlide = stored(recordPath);
            assertTrue(
                    helper,
                    "the record keeps only stay, got " + afterGlide.clips(),
                    afterGlide.clips().byClip().keySet().equals(Set.of("stay")));
            assertTrue(
                    helper,
                    "the clip's file is the import's own again",
                    asImported.equals(NbtFiles.read(clipFile.toPath())));
            Clip off = loaded(clipFile);
            assertTrue(helper, "the library hands it out off", !off.enableRootMotion() && !off.forceRootLock());
            assertTrue(
                    helper,
                    "the other clip's file untouched",
                    Arrays.equals(stayBefore, Files.readAllBytes(stayFile.toPath())));
            helper.succeed();
        } catch (IOException e) {
            helper.fail("io: " + e);
        } finally {
            if (recordPath != null && records != null) {
                records.removeResource(recordPath);
            }
            SourceCache.remove(imported);
            AssetLookup.invalidate();
            ClipResource.INSTANCE.getResourceInstance().clearCache();
        }
    }

    private static SourceModel stored(IResourcePath recordPath) {
        SourceModel stored = AssetLookup.findByRef(SourceModelResource.INSTANCE, recordPath.getPathWithType());
        if (stored == null) {
            throw new IllegalStateException("the record is not in the library");
        }
        return stored;
    }

    /**
     * A source record nobody set a clip's flags on is saved as it was before there were any, so a library saved with
     * an older version reads and writes back unchanged; one with them keeps them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSourceRecordWithoutClipSettingsIsSavedAsBefore(GameTestHelper helper) {
        var resource = SourceModelResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        SourceModel plain =
                new SourceModel("probe.glb", "00000000-0000-0000-0000-00000000c11b", ImportSettings.DEFAULT);
        CompoundTag plainTag = (CompoundTag) resource.serializeResource(plain, registries);
        assertTrue(helper, "no clips key when none are set: " + plainTag, !plainTag.contains("clips"));
        SourceModel back = resource.deserializeResource(plainTag, registries);
        assertTrue(helper, "and it reads back with none", back.clips().isEmpty() && back.equals(plain));

        SourceModel set = plain.withClips(plain.clips()
                .with("walk", new SourceClipSettings.ClipFlags(true, false))
                .with("roll", new SourceClipSettings.ClipFlags(true, true))
                .with("idle", SourceClipSettings.ClipFlags.NONE));
        CompoundTag setTag = (CompoundTag) resource.serializeResource(set, registries);
        assertTrue(helper, "control: set ones do write the key", setTag.contains("clips"));
        SourceModel setBack = resource.deserializeResource(setTag, registries);
        assertTrue(
                helper,
                "both come back, got " + setBack.clips(),
                setBack.clips().equals(set.clips()));
        assertTrue(
                helper,
                "and one set to nothing is not kept",
                !setBack.clips().byClip().containsKey("idle"));
        CompoundTag withoutClips = setTag.copy();
        withoutClips.remove("clips");
        assertTrue(helper, "nothing else of the record differs", withoutClips.equals(plainTag));
        helper.succeed();
    }

    // ---- the body

    /** How far a montage of {@code clip} carries a pig, horizontally, played to its end. */
    private static float carried(GameTestHelper helper, Clip clip) {
        buildFloor(helper);
        Entity pig = pig(helper, new BlockPos(2, 2, 2));
        pig.setYRot(0f);
        if (pig instanceof LivingEntity living) {
            living.yBodyRot = 0f;
            living.yBodyRotO = 0f;
        }
        Montage montage = ESGameTestHelpers.montageOf(MONTAGE_REF, clip);
        var component = giveBlueprint(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(
                        ref -> "idle".equals(ref)
                                ? constX("idle", "spine", 1f, 1f, true)
                                : clip.name().equals(ref) ? clip : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> root.addComponent(new CharacterMovementComponent()));
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the mover is on the body", ESEntityRuntime.mover(pig) != null);
        double x0 = pig.getX();
        double z0 = pig.getZ();
        assertTrue(helper, "the montage started", component.montages().play(montage, MONTAGE_REF, 1f, 0f, true) > 0);
        for (int i = 0; i < 30; i++) {
            frameThenTick(pig);
        }
        float went = (float) Math.hypot(pig.getX() - x0, pig.getZ() - z0);
        pig.discard();
        return went;
    }

    // ---- the cache

    private static File cached(File cache, String clip) {
        return new File(new File(cache, ImportedKind.ANIMATION.folder), clip + ImportedKind.ANIMATION.extension());
    }

    /** The clip as the library hands it out, by the reference the cache's own files use. */
    private static Clip loaded(File clipFile) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, new FilePath(clipFile).getPathWithType());
        if (clip == null) {
            throw new IllegalStateException("the library has no clip at " + clipFile);
        }
        return clip;
    }

    private static float horizontalTravel(Clip clip) {
        if (clip.rootMotion() == null) {
            return 0f;
        }
        Vector3f start = clip.rootMotion().samplePosition(0f, new Vector3f());
        Vector3f end = clip.rootMotion().samplePosition(clip.duration(), new Vector3f());
        return (float) Math.hypot(end.x - start.x, end.z - start.z);
    }

    /** Every file of the cache, by its name, with its bytes. */
    private static Map<String, byte[]> snapshot(File cache) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (var walk = Files.walk(cache.toPath())) {
            for (var path : walk.filter(Files::isRegularFile).toList()) {
                files.put(path.getFileName().toString(), Files.readAllBytes(path));
            }
        }
        return files;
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
