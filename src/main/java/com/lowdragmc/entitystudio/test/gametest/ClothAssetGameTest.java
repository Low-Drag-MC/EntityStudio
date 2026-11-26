package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.asset.ClothAssetCodec;
import com.lowdragmc.entitystudio.runtime.asset.ClothAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.preload.PreloadContext;
import com.lowdragmc.entitystudio.runtime.preload.Preloaded;
import com.lowdragmc.entitystudio.runtime.preload.Preloads;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The cloth as an asset kind (doc 72 §4.1) and as the renderer's saved settings: a cloth made in Java goes through the
 * kind's file form, is registered, listed, found by either spelling and worn by a body, and is found no more once
 * unregistered; a renderer's cloth settings are saved with its prefab and read back, the preload walk names its cloth,
 * and a renderer read back in place lets its running cloth go and starts it again.
 *
 * <p>The bodies are {@link ClothGameTest}'s: a pig wearing a sheet off its {@code Body} bone, its top row pinned.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ClothAssetGameTest {

    /** The fixture's sheet: columns a row, so the first rows' worth of particles */
    private static final int COLUMNS = 7;

    /** Each registration's id is new, so a run of the whole suite twice in one game registers each once. */
    private static int registrations;

    private ClothAssetGameTest() {}

    /**
     * A cloth made in Java, written as its file is written and read back through the cloth kind, then registered: the
     * registry and every library list it, it is found by its bare id and by the picker's spelling — by a library with
     * no files of its own too, and not by a server's, which loads no cloth — and a body told either spelling wears it:
     * its pinned points and its damping are the registered cloth's, not the fixture's own cloth beside it. Once
     * unregistered it is listed and found no more, and a body told to wear it then has none running, where the same
     * body given a cloth that is there wears it.
     *
     * <p>A batch of its own: giving a body installs the server's library.
     */
    @GameTest(template = "empty", batch = "es_cloth_kind")
    @PrefixGameTestTemplate(false)
    public static void aClothRegisteredInJavaIsListedFoundAndWorn(GameTestHelper helper) {
        String id = "estest:cloth_kind_" + registrations++;
        String picked = RegistryRefs.pickerRef(id);
        try (ClothGameTest.LogWatch log = new ClothGameTest.LogWatch()) {
            ClothGameTest.Fixture fixture = new ClothGameTest.Fixture(false);
            ClothAsset made = twoRowsPinned(fixture);
            made.config.damping = 0.2f;
            made.physicsAsset = "estest:cloth_kind_colliders_none";

            // ---- through the kind's file form ----
            assertEq(helper, "the kind reads cloth files", ClothAssetCodec.TYPE, ESAssetKinds.CLOTH.fileType());
            CompoundTag saved = ClothAssetCodec.write(made);
            ClothAsset read = ESAssetKinds.CLOTH.decode(id, saved);
            assertTrue(helper, "⭐ the kind decoded the file", read != null && read != made);
            assertEq(helper, "its mesh", made.mesh, read.mesh);
            assertEq(helper, "the part drawn", made.renderSubmesh, read.renderSubmesh);
            assertEq(helper, "the part simulated", made.simSubmesh, read.simSubmesh);
            assertEq(helper, "its physics asset", made.physicsAsset, read.physicsAsset);
            assertEq(helper, "⭐ every layer, values and all", made.masks, read.masks);
            assertEq(helper, "the max distance's Low and High", made.config.maxDistance, read.config.maxDistance);
            assertEq(helper, "a setting changed from its default", 0.2f, read.config.damping, 0f);
            assertEq(helper, "what the mesh was when it was painted", made.simPositionHash, read.simPositionHash);
            assertTrue(helper, "so it fits the mesh still", !read.isStale(fixture.sheet));
            assertEq(helper, "⭐ written again, it is the same file", saved, ClothAssetCodec.write(read));

            ClothGameTest.Body control = fixture.give(helper, null, null);
            ClothGameTest.Body byId = fixture.give(helper, null, null, "");
            ClothGameTest.Body byPicker = fixture.give(helper, null, null, "");
            ClothAsset own = fixture.library.get(ESAssetKinds.CLOTH, fixture.cloth);
            assertTrue(helper, "the fixture's cloth is in its library", own != null);
            int pinned = pinnedPoints(read), ownPinned = pinnedPoints(own);
            assertTrue(
                    helper,
                    "the two cloths pin different points: " + pinned + " and " + ownPinned,
                    pinned == 2 * COLUMNS && ownPinned == COLUMNS);
            try {
                assertTrue(helper, "registered as given", ClothAssets.register(id, read) == read);

                assertTrue(
                        helper,
                        "⭐ listed by the cloth registry",
                        ClothAssets.ids().contains(id));
                assertTrue(
                        helper,
                        "⭐ and among what the registered sources list for the kind",
                        ESAssets.registeredRefs(ESAssetKinds.CLOTH).contains(id));
                assertTrue(
                        helper,
                        "a library lists it",
                        fixture.library.refs(ESAssetKinds.CLOTH).contains(id));
                assertTrue(
                        helper,
                        "⭐ found by its bare id",
                        ClothAssets.get(id) == read && fixture.library.get(ESAssetKinds.CLOTH, id) == read);
                assertTrue(
                        helper,
                        "⭐ and as a picker stores it",
                        ClothAssets.get(picked) == read && fixture.library.get(ESAssetKinds.CLOTH, picked) == read);
                assertTrue(
                        helper,
                        "a library with no files of its own finds it too",
                        ESAssets.NONE.get(ESAssetKinds.CLOTH, id) == read);
                ESAssets server = ESAssets.builder().server().build();
                assertTrue(
                        helper,
                        "a server's library, which loads no cloth, neither finds nor lists it",
                        server.get(ESAssetKinds.CLOTH, id) == null
                                && !server.refs(ESAssetKinds.CLOTH).contains(id));

                byId.renderer().setCloth(id);
                byPicker.renderer().setCloth(picked);
                byId.started().frames(2);
                byPicker.started().frames(2);
                control.frames(2);
                assertTrue(helper, "⭐ worn by its bare id, it runs", runs(byId));
                assertEq(
                        helper,
                        "⭐ and it is the registered cloth: its pinned points",
                        pinned,
                        byId.renderer().clothInteractor().numKinematicParticles());
                assertEq(
                        helper,
                        "and its damping",
                        0.2f,
                        byId.cloth().simulation().config().damping,
                        0f);
                assertTrue(helper, "⭐ worn by the picker's spelling, it runs", runs(byPicker));
                assertEq(
                        helper,
                        "the registered cloth there too",
                        pinned,
                        byPicker.renderer().clothInteractor().numKinematicParticles());
                assertTrue(helper, "the fixture's own cloth runs beside them", runs(control));
                assertEq(
                        helper,
                        "pinning its own points",
                        ownPinned,
                        control.renderer().clothInteractor().numKinematicParticles());
                assertEq(
                        helper,
                        "with its own damping",
                        own.config.damping,
                        control.cloth().simulation().config().damping,
                        0f);
            } finally {
                ClothAssets.unregister(id);
            }

            assertTrue(
                    helper,
                    "⭐ unregistered, it is listed no more",
                    !ClothAssets.ids().contains(id)
                            && !ESAssets.registeredRefs(ESAssetKinds.CLOTH).contains(id));
            assertTrue(
                    helper,
                    "⭐ and found by neither spelling",
                    ClothAssets.get(id) == null
                            && ClothAssets.get(picked) == null
                            && fixture.library.get(ESAssetKinds.CLOTH, id) == null
                            && fixture.library.get(ESAssetKinds.CLOTH, picked) == null);
            ClothGameTest.Body late = fixture.give(helper, null, null, id);
            late.frames(3);
            assertTrue(helper, "⭐ a body told to wear it now has none running", !runs(late));
            late.renderer().setCloth(fixture.cloth);
            late.started();
            assertTrue(helper, "the same body given a cloth that is there wears it", runs(late));
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    /**
     * A renderer's cloth settings — the cloth, the size threshold, colliding with blocks, Allow Cloth Actors and Disable
     * Cloth Simulation, each set to what it is not by default — are saved with its prefab and read back as they were;
     * and the preload walk of the renderer read back names its cloth (and its mesh, so the walk is seen to run), while a
     * renderer wearing no cloth names none.
     */
    @GameTest(template = "empty", batch = "es_cloth_fields")
    @PrefixGameTestTemplate(false)
    public static void aRenderersClothSettingsAreSavedWithItsPrefab(GameTestHelper helper) {
        String clothRef = "estest:cloth_fields/saved_cape";
        String meshRef = "estest:cloth_fields/saved_mesh";
        SkinnedMeshRendererComponent defaults = new SkinnedMeshRendererComponent();
        assertTrue(
                helper,
                "a renderer comes wearing no cloth, at every size, not meeting blocks, allowed, not held still",
                defaults.clothRef().isEmpty()
                        && defaults.clothSizeThreshold() == -1
                        && !defaults.clothCollidesWithBlocks()
                        && defaults.allowClothActors()
                        && !defaults.disableClothSimulation());

        ESObject root = new ESObject("saved_body");
        ESObject cape = new ESObject("cape");
        root.addChild(cape);
        SkinnedMeshRendererComponent renderer = cape.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(meshRef);
        renderer.setCloth(clothRef);
        renderer.setClothSizeThreshold(1);
        renderer.setClothCollidesWithBlocks(true);
        renderer.setAllowClothActors(false);
        renderer.setDisableClothSimulation(true);

        ESObject read = PrefabFile.fromTag(PrefabFile.toTag(root));
        assertTrue(helper, "the prefab was read back", read != null);
        SkinnedMeshRendererComponent back = read.getComponentInChildren(SkinnedMeshRendererComponent.class);
        assertTrue(helper, "with its renderer, a new one", back != null && back != renderer);
        assertEq(helper, "⭐ the cloth", clothRef, back.clothRef());
        assertEq(helper, "⭐ the size threshold", 1, back.clothSizeThreshold());
        assertEq(helper, "⭐ colliding with blocks", true, back.clothCollidesWithBlocks());
        assertEq(helper, "⭐ Allow Cloth Actors", false, back.allowClothActors());
        assertEq(helper, "⭐ Disable Cloth Simulation", true, back.disableClothSimulation());
        assertTrue(helper, "nothing of a cloth made yet", back.clothInstance() == null);

        List<String> walked = walk(back);
        assertTrue(
                helper,
                "the preload walk ran over the renderer: its mesh " + walked,
                walked.contains("mesh=" + meshRef));
        assertTrue(helper, "⭐ and named its cloth: " + walked, walked.contains("cloth=" + clothRef));
        List<String> bare = walk(defaults);
        assertTrue(helper, "a renderer wearing none walked as well: " + bare, bare.contains("cloth="));
        assertTrue(
                helper,
                "and named no cloth: " + bare,
                bare.stream().noneMatch(named -> named.startsWith("cloth=") && !named.equals("cloth=")));
        helper.succeed();
    }

    /**
     * A running renderer read back in place (its own saved values, the same cloth) lets its running cloth go and its pose
     * source finds it again: a new cloth on a simulation of its own runs. Read back as one wearing no cloth, it wears none
     * and nothing runs.
     *
     * <p>Beside the settings test: giving a body installs the server's library, which that test does not read.
     */
    @GameTest(template = "empty", batch = "es_cloth_fields")
    @PrefixGameTestTemplate(false)
    public static void aRendererReadBackInPlaceStartsItsClothAgain(GameTestHelper helper) {
        try (ClothGameTest.LogWatch log = new ClothGameTest.LogWatch()) {
            ClothGameTest.Fixture fixture = new ClothGameTest.Fixture(false);
            ClothGameTest.Body body = fixture.give(helper, null, null);
            body.frames(30);
            SkinnedMeshRendererComponent renderer = body.renderer();
            ClothInstance before = body.cloth();
            assertTrue(helper, "the cloth runs", before != null && before.hasResult());
            ClothSimulation running = before.simulation();

            renderer.deserialize(renderer.serialize());
            assertTrue(helper, "⭐ read back in place, the running cloth is let go", renderer.clothInstance() == null);
            assertEq(helper, "its cloth as it was", fixture.cloth, renderer.clothRef());
            body.started();
            ClothInstance after = body.cloth();
            assertTrue(
                    helper,
                    "⭐ and its pose source finds it again: a new one runs",
                    after != null && after != before && after.hasResult());
            assertTrue(helper, "on a simulation of its own", after.simulation() != running);

            renderer.setCloth("");
            CompoundTag none = renderer.serialize();
            renderer.setCloth(fixture.cloth);
            body.started();
            assertTrue(helper, "wearing it again", runs(body));
            renderer.deserialize(none);
            body.frames(3);
            assertEq(helper, "⭐ read back as wearing none, it wears none", "", renderer.clothRef());
            assertTrue(helper, "and nothing runs", body.cloth() == null);
            log.assertNoErrors(helper);
        }
        helper.succeed();
    }

    // ---- helpers ----

    private static boolean runs(ClothGameTest.Body body) {
        ClothInstance cloth = body.cloth();
        return cloth != null && cloth.hasResult() && cloth.simulation() != null;
    }

    /** The fixture's sheet with its first two rows held, the rest free a block and a half: another cloth for its mesh. */
    private static ClothAsset twoRowsPinned(ClothGameTest.Fixture fixture) {
        ClothAsset asset = ClothAsset.create(fixture.mesh, fixture.sheet, 0, -1);
        asset.config.maxDistance.set(0, 1.5f);
        float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < maxDistance.length; i++) {
            maxDistance[i] = i < 2 * COLUMNS ? 0 : 1;
        }
        return asset;
    }

    /** How many particles the cloth holds where the animation puts them: its Max Distance 0 there, Low being 0. */
    private static int pinnedPoints(ClothAsset asset) {
        ClothMask distance = asset.enabledMask(ClothTarget.MAX_DISTANCE);
        int pinned = 0;
        for (float value : distance.values) {
            if (asset.config.maxDistance.low + (asset.config.maxDistance.high - asset.config.maxDistance.low) * value
                    <= 0) {
                pinned++;
            }
        }
        return pinned;
    }

    /** What the preload walk of {@code object} asks for, each as {@code kind=ref}. */
    private static List<String> walk(Object object) {
        List<String> asked = new ArrayList<>();
        Preloads.walkObject(object, new PreloadContext() {
            @Override
            public ESAssets library() {
                return ESAssets.NONE;
            }

            @Override
            public boolean clientSide() {
                return false;
            }

            @Override
            public void asset(ESAssetKind<?> kind, @Nullable String ref) {
                asked.add(kind.id() + "=" + (ref == null ? "" : ref));
            }

            @Override
            public void prefab(@Nullable ResourceLocation prefab) {}

            @Override
            public void fx(@Nullable String fx) {}

            @Override
            public void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type) {}

            @Override
            public void onGameThread(Runnable job, Runnable dropped) {}

            @Override
            public void loaded(Preloaded preloaded) {}
        });
        return asked;
    }
}
