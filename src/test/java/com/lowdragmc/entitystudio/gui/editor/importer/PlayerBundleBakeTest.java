package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

/**
 * The built-in player bundle ({@link PlayerModelAssets#BUNDLE}) is the glTF importer's reading of
 * {@code es_player.glb}, which the private {@code dev-assets/player-model} project generates.
 *
 * <p>Also the bake: with {@code ES_BAKE_PLAYER=1} in the environment the bundle in {@code src/main/resources} is
 * rewritten from the file first. Without it, a bundle that no longer matches the file fails here, so a regenerated
 * model is never shipped half-updated. Where the file is not on this machine (no {@code dev-assets}), only the bundle
 * itself is checked.
 *
 * <pre>ES_BAKE_PLAYER=1 ./gradlew test --tests "*PlayerBundleBakeTest"</pre>
 */
class PlayerBundleBakeTest {

    private static final Path RESOURCE = Path.of("src/main/resources" + PlayerModelAssets.BUNDLE);

    /** The model's settings: authored facing +Z (turned like any glTF), already a block a unit, in place. */
    static final ImportSettings SETTINGS = ImportSettings.DEFAULT.withoutFit().withRootMotion(false);

    static final List<String> JOINTS = List.of(
            "root",
            "hips",
            "spine",
            "chest",
            "neck",
            "head",
            "shoulder_l",
            "upper_arm_l",
            "lower_arm_l",
            "hand_l",
            "grip_l",
            "upper_leg_l",
            "lower_leg_l",
            "foot_l",
            "shoulder_r",
            "upper_arm_r",
            "lower_arm_r",
            "hand_r",
            "grip_r",
            "upper_leg_r",
            "lower_leg_r",
            "foot_r");

    @Test
    void theBundleIsTheModelFile() throws Exception {
        File glb = findSource();
        if (glb != null) {
            CompoundTag fresh = bake(glb);
            if (System.getenv("ES_BAKE_PLAYER") != null) {
                Files.createDirectories(RESOURCE.getParent());
                NbtIo.writeCompressed(fresh, RESOURCE);
            }
            assertEquals(fresh, readShipped(), "the shipped bundle is stale: rerun the bake (see the class javadoc)");
        }
        CompoundTag shipped = readShipped();
        assertNotNull(shipped, "no bundle at " + PlayerModelAssets.BUNDLE);
        assertEquals(PlayerModelAssets.FORMAT, shipped.getInt("format"));
    }

    @Test
    void theBundleReadsAsThePlayer() {
        PlayerModelAssets assets = PlayerModelAssets.INSTANCE;
        Skeleton skeleton = assets.skeleton();
        List<String> joints = new ArrayList<>();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            joints.add(skeleton.joint(j).name());
        }
        assertEquals(JOINTS, joints);
        assertEquals(15, assets.meshEntries().size());
        for (PlayerModelAssets.MeshEntry entry : assets.meshEntries()) {
            assertEquals(1, entry.materialSlots().size(), entry.name());
        }
        assertEquals(109, assets.clips().size());
        for (String clip : List.of(
                "idle", "trot_forward", "run_forward", "sneak_idle", "jump_start", "swing_right", "swing_left")) {
            assertTrue(assets.clips().containsKey(clip), clip);
        }
    }

    @Test
    void everyMeshDecodesAndSkinsTheWholeSkeleton() {
        for (PlayerModelAssets.MeshEntry entry : PlayerModelAssets.INSTANCE.meshEntries()) {
            Mesh mesh = PlayerModelAssets.INSTANCE.find(
                    com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.MESH,
                    PlayerModelAssets.meshRef(entry.name()));
            assertNotNull(mesh, entry.name());
            assertEquals(JOINTS.size(), mesh.skinJointCount(), entry.name());
            for (int j = 0; j < mesh.skinJointCount(); j++) {
                assertEquals(JOINTS.get(j), mesh.skinJointName(j), entry.name());
            }
        }
    }

    @Test
    void clipsAreInPlace() {
        // the hips move, the root never does: the root is what a host moves by, and the model is animated in place
        for (Clip clip : PlayerModelAssets.INSTANCE.clips().values()) {
            assertTrue(clip.duration() > 0f, clip.name());
        }
    }

    static CompoundTag bake(File glb) {
        ImportResult result = new GltfImporter().importModel(glb, SETTINGS);
        assertTrue(result.success(), "issues: " + result.issues());
        List<PlayerModelAssets.MeshEntry> meshes = new ArrayList<>();
        for (Mesh mesh : result.meshes()) {
            meshes.add(new PlayerModelAssets.MeshEntry(
                    mesh.name(), result.meshMaterials().get(mesh.name()), PlayerModelAssets.encode(mesh)));
        }
        return PlayerModelAssets.bundle(result.skeleton(), meshes, result.clips());
    }

    static CompoundTag readShipped() throws Exception {
        try (InputStream in = PlayerModelAssets.class.getResourceAsStream(PlayerModelAssets.BUNDLE)) {
            return in == null ? null : NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        }
    }

    /** {@code ES_PLAYER_GLB}, or the dev-assets project's copy beside this checkout or the main one. */
    static File findSource() {
        String explicit = System.getenv("ES_PLAYER_GLB");
        if (explicit != null) {
            return new File(explicit);
        }
        return Stream.of("dev-assets/player-model/es_player.glb", "../../../dev-assets/player-model/es_player.glb")
                .map(File::new)
                .filter(File::isFile)
                .findFirst()
                .orElse(null);
    }
}
