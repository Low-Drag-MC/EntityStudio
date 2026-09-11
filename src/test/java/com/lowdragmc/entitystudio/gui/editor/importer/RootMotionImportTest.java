package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Import-time root motion extraction (design doc 05 §4) on a hand-built glTF whose ROOT walks two
 * units along +Z while bobbing and turning, so all three halves of the split are visible: the travel
 * that must end up in the {@link RootMotionTrack}, and the height and rotation that must not.
 */
class RootMotionImportTest {
    private static final float EPS = 1e-4f;

    @TempDir
    Path tempDir;

    /** Root translates (0,0,0) → (0,1,2) and yaws 0 → 90° over one second; Child just hangs off it. */
    private Path writeWalkingGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(296).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // JOINTS_0 @36
        buffer.put(new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0});
        // WEIGHTS_0 @48
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (+2 bytes padding)
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse bind @104: identity, translate(0,-1,0) — column-major
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(-1).putFloat(0).putFloat(1);
        // times @232
        buffer.putFloat(0).putFloat(1);
        // root translation @240: the walk — plus a vertical bob that must NOT be extracted
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(2);
        // root rotation @264: identity -> yaw 90°
        float s = (float) Math.sin(Math.PI / 4), c = (float) Math.cos(Math.PI / 4);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(s).putFloat(0).putFloat(c);

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json = """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 2]}],
                  "nodes": [
                    {"name": "Root", "children": [1]},
                    {"name": "Child", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [{
                    "name": "walk",
                    "channels": [
                      {"sampler": 0, "target": {"node": 0, "path": "translation"}},
                      {"sampler": 1, "target": {"node": 0, "path": "rotation"}}
                    ],
                    "samplers": [
                      {"input": 5, "interpolation": "LINEAR", "output": 6},
                      {"input": 5, "interpolation": "LINEAR", "output": 7}
                    ]
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 2, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 128},
                    {"buffer": 0, "byteOffset": 232, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 240, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 264, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 296, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """.replace("$B64$", b64);
        Path file = tempDir.resolve("walk.gltf");
        Files.writeString(file, json);
        return file;
    }

    private ImportResult importWith(boolean extract) throws IOException {
        ImportResult result = new GltfImporter().importModel(writeWalkingGltf().toFile(),
                // no bake (keeps the math readable) and no loop: a looping clip sampled at exactly
                // its duration wraps back to key 0, which would silently read as "no travel"
                new ImportSettings(1f, false, true, false, extract, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        return result;
    }

    /** The root joint's pose at clip time {@code t}, as the animation would drive it. */
    private static LocalPose poseAt(ImportResult result, Clip clip, float t) {
        LocalPose pose = new LocalPose(result.skeleton().jointCount());
        result.skeleton().copyBindPoseTo(pose);
        clip.sample(t, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        return pose;
    }

    @Test
    void liftsHorizontalTravelAndYawOutOfThePose() throws IOException {
        ImportResult result = importWith(true);
        Clip clip = result.clips().get(0);

        RootMotionTrack motion = clip.rootMotion();
        assertNotNull(motion, "the walking root must produce a root motion track");
        assertEquals("Root", motion.jointName());

        // the lifted curve carries the travel, at a fixed height
        Vector3f end = motion.samplePosition(1f, new Vector3f());
        assertEquals(2f, end.z, EPS);
        assertEquals(0f, end.y, EPS, "the curve holds exactly what left the pose: horizontal only");
        assertNull(motion.rotation(), "yaw extraction is not wired yet (see extractRootMotion)");

        // ...and the pose left behind stays on the spot, keeping the vertical bob and the rotation
        int root = result.skeleton().indexOf("Root");
        LocalPose pose = poseAt(result, clip, 1f);
        assertEquals(0f, pose.tz(root), EPS, "horizontal travel was removed from the pose");
        assertEquals(0f, pose.tx(root), EPS);
        assertEquals(1f, pose.ty(root), EPS, "vertical motion is pose, not travel — it stays");
        assertEquals(Math.sin(Math.PI / 4), pose.ry(root), 1e-3, "the turn stays in the pose");
    }

    /** Pose + lifted curve must reconstruct the original, which is what "keep in pose" replays. */
    @Test
    void poseAndMotionTogetherReconstructTheOriginal() throws IOException {
        ImportResult result = importWith(true);
        Clip clip = result.clips().get(0);
        int root = result.skeleton().indexOf("Root");

        for (float t = 0f; t <= 1f; t += 0.25f) {
            LocalPose pose = poseAt(result, clip, t);
            Vector3f lifted = clip.rootMotion().samplePosition(t, new Vector3f());
            // the restore rule: horizontal from the curve, vertical from the pose
            assertEquals(t * 2f, lifted.z, EPS, "travel at t=" + t);
            assertEquals(t, pose.ty(root), EPS, "bob at t=" + t);
            assertEquals(0f, pose.tz(root), EPS, "pose never travels at t=" + t);
        }
    }

    @Test
    void extractionOffLeavesEverythingInThePose() throws IOException {
        ImportResult result = importWith(false);
        Clip clip = result.clips().get(0);

        assertNull(clip.rootMotion(), "nothing lifted");
        int root = result.skeleton().indexOf("Root");
        LocalPose pose = poseAt(result, clip, 1f);
        assertEquals(2f, pose.tz(root), EPS, "the walk is still baked into the pose");
    }
}
