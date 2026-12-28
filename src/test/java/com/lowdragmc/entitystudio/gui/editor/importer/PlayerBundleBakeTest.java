package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The built-in player bundle ({@link PlayerModelAssets#BUNDLE}) is the glTF importer's reading of
 * {@code es_player.glb}, which the private {@code dev-assets/player-model} project generates.
 *
 * <p>Also the bake: with {@code ES_BAKE_PLAYER=1} in the environment the bundle in {@code src/main/resources} and the
 * public copy of the file, {@code player-model/es_player.glb}, are rewritten from the file first. Without it, a bundle
 * or a copy that no longer matches the file fails here, so a regenerated model is never shipped half-updated. Where
 * the file is not on this machine (no {@code dev-assets}), only the bundle itself is checked.
 *
 * <pre>ES_BAKE_PLAYER=1 ./gradlew test --tests "*PlayerBundleBakeTest"</pre>
 */
class PlayerBundleBakeTest {

    private static final Path RESOURCE = Path.of("src/main/resources" + PlayerModelAssets.BUNDLE);

    /** The model file as the public repository offers it. */
    private static final Path PUBLIC_COPY = Path.of("player-model/es_player.glb");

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
            "foot_r",
            "cape",
            "wing_l",
            "wing_r");

    @Test
    void theBundleIsTheModelFile() throws Exception {
        File glb = findSource();
        if (glb != null) {
            CompoundTag fresh = bake(glb);
            if (System.getenv("ES_BAKE_PLAYER") != null) {
                Files.createDirectories(RESOURCE.getParent());
                NbtIo.writeCompressed(fresh, RESOURCE);
                Files.write(PUBLIC_COPY, Files.readAllBytes(glb.toPath()));
            }
            assertEquals(
                    -1L,
                    Files.mismatch(glb.toPath(), PUBLIC_COPY),
                    PUBLIC_COPY + " is stale: rerun the bake (see the class javadoc)");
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
        assertEquals(17, assets.meshEntries().size());
        for (PlayerModelAssets.MeshEntry entry : assets.meshEntries()) {
            assertEquals(1, entry.materialSlots().size(), entry.name());
        }
        // the cloak is cloth: the box drawn, cut to bend, and the sheet it is simulated on, both in its one slot
        Mesh cloak = assets.find(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.MESH, PlayerModelAssets.meshRef("cloak"));
        assertNotNull(cloak);
        assertEquals(2, cloak.submeshCount(), "the cloak and its sheet");
        assertEquals(168, cloak.submesh(PlayerModelAssets.CLOAK_DRAWN).vertexCount(), "every face cut into the grid");
        assertEquals(54, cloak.submesh(PlayerModelAssets.CLOAK_SHEET).vertexCount(), "a 6 x 9 sheet");
        assertEquals(0, cloak.submesh(PlayerModelAssets.CLOAK_SHEET).materialSlot());
        assertEquals(129, assets.clips().size());
        // a turn on the spot carries how far it turns, for the update that turns the body under it
        for (String turn : List.of("turn_left", "turn_right", "sneak_turn_left", "sneak_turn_right")) {
            Clip clip = assets.clips().get(turn);
            assertNotNull(clip, turn);
            float turned = clip.curve(clip.curveIndexOf(VanillaPlayerAnimUpdate.TURN_YAW_CURVE))
                    .valueAt(clip.duration());
            assertTrue(Math.abs(turned) > 45f && Math.abs(turned) < 90f, turn + " turns " + turned);
            assertEquals(turn.endsWith("left"), turned < 0f, turn + ": a turn to the left is the game's negative");
            assertTrue(clip.curveIndexOf(VanillaPlayerAnimUpdate.TURN_WEIGHT_CURVE) >= 0, turn);
            assertTrue(clip.curveIndexOf(VanillaPlayerAnimUpdate.TURN_PHASE_CURVE) >= 0, turn);
        }
        for (String clip : List.of(
                "idle", "walk_forward", "sprint_forward", "sneak_idle", "jump_start", "swing_right", "swing_left")) {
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
        Skeleton skeleton = PlayerModelAssets.INSTANCE.skeleton();
        int root = skeleton.indexOf("root");
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        float[] translation = toArray(bind.getTranslation(root, new Vector3f()));
        float[] rotation = toArray(bind.getRotation(root, new Quaternionf()));
        float[] scale = toArray(bind.getScale(root, new Vector3f()));
        boolean hipsMove = false;
        for (Clip clip : PlayerModelAssets.INSTANCE.clips().values()) {
            assertTrue(clip.duration() > 0f, clip.name());
            for (int i = 0; i < clip.trackCount(); i++) {
                Track track = clip.track(i);
                if (track.jointName().equals("root")) {
                    float[] rest =
                            switch (track.path()) {
                                case TRANSLATION -> translation;
                                case ROTATION -> rotation;
                                case SCALE -> scale;
                            };
                    for (float time : sampleTimes(track)) {
                        float[] got = new float[track.path().components()];
                        track.sample(time, -1, got);
                        assertTrue(
                                track.path() == TrackPath.ROTATION ? sameRotation(rest, got) : same(rest, got),
                                clip.name() + ": the root's " + track.path() + " at " + time + " is "
                                        + Arrays.toString(got) + ", not its rest " + Arrays.toString(rest));
                    }
                } else if (track.jointName().equals("hips")) {
                    float[] first = new float[track.path().components()];
                    float[] other = new float[track.path().components()];
                    track.sample(track.startTime(), -1, first);
                    for (float time : sampleTimes(track)) {
                        track.sample(time, -1, other);
                        hipsMove |= !same(first, other);
                    }
                }
            }
        }
        assertTrue(hipsMove, "no clip moves the hips, so the root staying put says nothing");
    }

    /** Every key, and halfway between each two: a curved track can leave its keys' values in between. */
    private static List<Float> sampleTimes(Track track) {
        float[] times = track.copyTimes();
        List<Float> out = new ArrayList<>();
        for (int k = 0; k < times.length; k++) {
            out.add(times[k]);
            if (k + 1 < times.length) {
                out.add((times[k] + times[k + 1]) * 0.5f);
            }
        }
        return out;
    }

    private static float[] toArray(Vector3f v) {
        return new float[] {v.x, v.y, v.z};
    }

    private static float[] toArray(Quaternionf q) {
        return new float[] {q.x, q.y, q.z, q.w};
    }

    private static boolean same(float[] a, float[] b) {
        for (int i = 0; i < a.length; i++) {
            if (!(Math.abs(a[i] - b[i]) <= 1e-4f)) {
                return false;
            }
        }
        return true;
    }

    /** {@code q} and {@code -q} are one rotation. */
    private static boolean sameRotation(float[] a, float[] b) {
        float dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        return Math.abs(dot) >= 1f - 1e-5f;
    }

    static CompoundTag bake(File glb) {
        ImportResult result = new GltfImporter().importModel(glb, SETTINGS);
        assertTrue(result.success(), "issues: " + result.issues());
        List<PlayerModelAssets.MeshEntry> meshes = new ArrayList<>();
        for (Mesh mesh : result.meshes()) {
            meshes.add(new PlayerModelAssets.MeshEntry(
                    mesh.name(), result.meshMaterials().get(mesh.name()), PlayerModelAssets.encode(mesh)));
        }
        Map<String, List<ClipCurve>> curves = curves(glb);
        List<Clip> clips = new ArrayList<>();
        for (Clip clip : result.clips()) {
            for (ClipCurve curve : curves.getOrDefault(clip.name(), List.of())) {
                clip = clip.withCurve(curve);
            }
            clips.add(clip);
        }
        return PlayerModelAssets.bundle(result.skeleton(), meshes, clips);
    }

    /**
     * The named curves the generator wrote on its animations, as their {@code extras.curves}: glTF has no channel for
     * a number that is not a node's, so the importer never sees them and the bake puts them on the clips.
     */
    static Map<String, List<ClipCurve>> curves(File glb) {
        JsonObject doc;
        try {
            byte[] bytes = Files.readAllBytes(glb.toPath());
            // a .glb's first chunk is its JSON: 12 bytes of header, the chunk's length, its type
            int length = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(12);
            doc = JsonParser.parseString(new String(bytes, 20, length, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, List<ClipCurve>> out = new LinkedHashMap<>();
        if (!doc.has("animations")) {
            return out;
        }
        for (JsonElement element : doc.getAsJsonArray("animations")) {
            JsonObject animation = element.getAsJsonObject();
            JsonObject extras = animation.has("extras") ? animation.getAsJsonObject("extras") : null;
            if (extras == null || !extras.has("curves")) {
                continue;
            }
            List<ClipCurve> list = new ArrayList<>();
            for (var entry : extras.getAsJsonObject("curves").entrySet()) {
                JsonObject curve = entry.getValue().getAsJsonObject();
                list.add(new ClipCurve(
                        entry.getKey(), Interpolation.LINEAR, floats(curve, "times"), floats(curve, "values")));
            }
            out.put(animation.get("name").getAsString(), list);
        }
        return out;
    }

    private static float[] floats(JsonObject object, String key) {
        var array = object.getAsJsonArray(key);
        float[] out = new float[array.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = array.get(i).getAsFloat();
        }
        return out;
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
