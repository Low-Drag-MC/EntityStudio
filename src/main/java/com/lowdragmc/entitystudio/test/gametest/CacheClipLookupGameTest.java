package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.lowdraglib2.Platform;
import java.io.File;
import java.io.IOException;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Finding a clip of ONE import when another import has a clip by the same name.
 *
 * <p>Clip names come from whoever exported the model, so a library with two characters in it has
 * two {@code idle}s and two {@code walk}s as a matter of course. The resource panel cannot show
 * two rows called {@code idle}, so the cache provider renames all but the first claimant —
 * {@code "idle (spider)"} — and that renamed string is what a listing hands back. Every example
 * matched a wanted clip against it, which meant each name resolved for exactly ONE model in the
 * library and for no other: {@code /entitystudio_example spider} died with "the spider import has
 * no clip called 'idle'" while pointing at a cache folder holding {@code idle.es_animation.nbt}.
 *
 * <p>A GameTest and not a unit test because the thing under test is the library: the provider that
 * does the renaming, the path form the cache writes, and {@link AssetLookup} over both. The
 * fixture is two cache folders with the same clip name in them, which is the collision itself
 * rather than a story about it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CacheClipLookupGameTest {

    /** Both synthetic sources, ordered: the provider resolves collisions in sorted uuid order. */
    private static final String FIRST_UUID = "00000000-0000-0000-0000-00000000000a";

    private static final String SECOND_UUID = "00000000-0000-0000-0000-00000000000b";
    /** Deliberately not a name any shipped model exports — the collision here must be ours. */
    private static final String CLIP_NAME = "es_dup_probe";

    private CacheClipLookupGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipNameAnotherImportClaimedFirstStillResolvesToItsOwnImport(GameTestHelper helper) {
        // the cache providers are attached lazily, by the source panel or by an import; a server
        // that has done neither has no provider over the cache at all
        SourceCache.init();
        try {
            writeClip(FIRST_UUID);
            writeClip(SECOND_UUID);
            AssetLookup.invalidate();

            String listedFirst = listedName(FIRST_UUID);
            String listedSecond = listedName(SECOND_UUID);
            helper.assertTrue(
                    listedFirst != null && listedSecond != null,
                    "both synthetic imports should be in the library, got " + listedFirst + " and " + listedSecond);
            // the fixture has to actually collide, or the rest of this test proves nothing: the
            // second claimant is the one whose LISTED name is not the clip's name any more
            helper.assertTrue(
                    CLIP_NAME.equals(listedFirst),
                    "the first import should keep the plain name, it is listed as " + listedFirst);
            helper.assertTrue(
                    !CLIP_NAME.equals(listedSecond),
                    "the second import's clip should be renamed for the panel, it is listed as " + listedSecond);

            String first = CharacterExample.clipIn(FIRST_UUID, CLIP_NAME);
            String second = CharacterExample.clipIn(SECOND_UUID, CLIP_NAME);
            helper.assertTrue(
                    first != null && first.contains("/" + FIRST_UUID + "/"),
                    "the first import's clip should resolve to its own folder, got " + first);
            helper.assertTrue(
                    second != null && second.contains("/" + SECOND_UUID + "/"),
                    "the renamed clip should still resolve for the import that owns it, got " + second);
            helper.succeed();
        } finally {
            deleteRecursively(SourceCache.cacheDir(FIRST_UUID));
            deleteRecursively(SourceCache.cacheDir(SECOND_UUID));
            // and make the library forget them, so nothing later in this run lists a clip whose
            // file is gone (uitest fixtures that seeded a library and left it are a known way to
            // poison every run after)
            AssetLookup.invalidate();
            AssetLookup.listRefs(ClipResource.INSTANCE);
        }
    }

    /**
     * ⚠️ A source keeps the import's height option through a save — its cache is stamped with the
     * settings' hash, so a source that came back with the other answer would re-import its clips
     * the other way on the next start. And one saved before the option existed reads it as the
     * default, on, so it is re-imported with its height lifted like a new one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSourceKeepsItsHeightOptionThroughASave(GameTestHelper helper) {
        var resource = SourceModelResource.INSTANCE;
        var registries = Platform.getFrozenRegistry();
        SourceModel level =
                new SourceModel("probe.glb", FIRST_UUID, ImportSettings.DEFAULT.withVerticalRootMotion(false));
        SourceModel back = resource.deserializeResource(resource.serializeResource(level, registries), registries);
        helper.assertTrue(!back.settings().extractVerticalRootMotion(), "switched off, it came back off");
        helper.assertTrue(
                back.settings().equals(level.settings()), "with every other setting as it was, got " + back.settings());

        CompoundTag old = (CompoundTag) resource.serializeResource(level, registries);
        old.getCompound("settings").remove("extractVerticalRootMotion");
        helper.assertTrue(
                resource.deserializeResource(old, registries).settings().extractVerticalRootMotion(),
                "a source saved before the option reads it as the default, on");

        // the turn the same way: off survives a save, and absent is the default, on
        SourceModel turnInPose =
                new SourceModel("probe.glb", FIRST_UUID, ImportSettings.DEFAULT.withRootMotionTurn(false));
        SourceModel turnBack =
                resource.deserializeResource(resource.serializeResource(turnInPose, registries), registries);
        helper.assertTrue(
                turnBack.settings().equals(turnInPose.settings()),
                "the turn left in the pose came back so, got " + turnBack.settings());
        CompoundTag noTurn = (CompoundTag) resource.serializeResource(turnInPose, registries);
        noTurn.getCompound("settings").remove("extractRootMotionTurn");
        helper.assertTrue(
                resource.deserializeResource(noTurn, registries).settings().extractRootMotionTurn(),
                "a source saved before the turn option lifts the turn");

        // the helper-joint bake is the other way round: on survives a save, and absent is off
        SourceModel baked =
                new SourceModel("probe.glb", FIRST_UUID, ImportSettings.DEFAULT.withHelperJointsBaked(true));
        helper.assertTrue(
                resource.deserializeResource(resource.serializeResource(baked, registries), registries)
                        .settings()
                        .bakeHelperJoints(),
                "switched on, it came back on");
        CompoundTag before = (CompoundTag) resource.serializeResource(baked, registries);
        before.getCompound("settings").remove("bakeHelperJoints");
        helper.assertTrue(
                !resource.deserializeResource(before, registries).settings().bakeHelperJoints(),
                "a source saved before the option bakes nothing");
        helper.succeed();
    }

    /** The name the library LISTS for this import's copy of the clip, or null when it has none. */
    private static String listedName(String uuid) {
        for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
            if (entry.getKey().contains("/" + uuid + "/")) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** One clip into one synthetic source's cache folder, in the on-disk shape the cache uses. */
    private static void writeClip(String uuid) {
        try {
            File dir = new File(SourceCache.cacheDir(uuid), "animation");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("cannot create " + dir);
            }
            Clip clip = ESGameTestHelpers.constX(CLIP_NAME, "root", 0f, 1f, true);
            CompoundTag wrapper = new CompoundTag();
            wrapper.putString("type", ClipResource.INSTANCE.getName());
            wrapper.put("data", ClipCodec.write(clip));
            NbtIo.write(wrapper, new File(dir, CLIP_NAME + ClipResource.INSTANCE.getFileExtension()).toPath());
        } catch (Exception e) {
            throw new IllegalStateException("could not seed the cache folder of " + uuid, e);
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
