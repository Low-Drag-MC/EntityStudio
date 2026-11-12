package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ImportSettings#bakeHelperJoints} on the Wither Queen's problem in miniature: an unweighted
 * {@code Helper} that one clip leaves alone and another turns a quarter round, with the skinned
 * {@code Skull} a unit away under it making up for the turn — so the skull stands in the same place
 * in both, and a blend between them that turns the helper swings it through the air.
 */
class HelperJointBakeTest {
    private static final float EPS = 1e-4f;
    /** The skull's own bind turn and size: with neither, every rotation composed here is the identity. */
    private static final Quaternionf SKULL_TIP = new Quaternionf().rotationX((float) Math.toRadians(30));

    private static final float SKULL_SCALE = 1.5f;

    @TempDir
    Path tempDir;

    @Test
    void theSkullBlendsWhereItIsDrawnOnceItsHelperIsBaked() throws IOException {
        ImportResult as = importWith(false);
        ImportResult baked = importWith(true);
        int skull = baked.skeleton().indexOf("Skull");

        // the control: the unbaked blend is the swing the option is there to take out — the helper
        // turned 45°, the skull's local offset lerped short, the skull 0.29 off where both clips draw it
        Vector3f swung = blendedAt(as, 0f, skull);
        assertTrue(swung.distance(1f, 1f, 0f) > 0.25f, "unbaked, the blend swings the skull to " + swung);

        Vector3f straight = blendedAt(baked, 0f, skull);
        assertEquals(0f, straight.distance(1f, 1f, 0f), EPS, "baked, it stays where both clips draw it: " + straight);
    }

    @Test
    void everyKeyDrawsTheSameAsBefore() throws IOException {
        ImportResult as = importWith(false);
        ImportResult baked = importWith(true);
        for (String name : new String[] {"still", "turned", "walk"}) {
            for (float t : new float[] {0f, 1f}) {
                ModelPose before = modelAt(as, clip(as, name), t);
                ModelPose after = modelAt(baked, clip(baked, name), t);
                for (String joint : new String[] {"Root", "Skull"}) {
                    int index = baked.skeleton().indexOf(joint);
                    Vector3f was = before.matrix(index).getTranslation(new Vector3f());
                    Vector3f now = after.matrix(index).getTranslation(new Vector3f());
                    assertEquals(0f, was.distance(now), EPS, name + " at " + t + ": " + joint + " moved");
                    assertTrue(
                            before.matrix(index).equals(after.matrix(index), EPS),
                            name + " at " + t + ": " + joint + " turned");
                }
            }
        }
    }

    @Test
    void theHelpersStandStillAndTheRootMotionJointIsLeftAlone() throws IOException {
        ImportResult baked = importWith(true);
        for (Clip clip : baked.clips()) {
            for (int i = 0; i < clip.trackCount(); i++) {
                String joint = clip.track(i).jointName();
                assertNotEquals("Helper", joint, clip.name() + " still animates the helper");
                // ⚠️ and the one under it, which no clip animated until the helper was folded into it
                assertNotEquals("Pelvis", joint, clip.name() + " animates the pelvis it was handed");
            }
        }
        Clip walk = clip(baked, "walk");
        assertNotNull(walk.rootMotion(), "the root is the root motion joint, unweighted as it is");
        assertEquals("Root", walk.rootMotion().jointName());
        ImportIssue report = baked.issues().stream()
                .filter(issue -> issue.code().equals("helper_joints_baked"))
                .findFirst()
                .orElseThrow();
        assertTrue(
                report.message().contains("Helper")
                        && report.message().contains("Pelvis")
                        && !report.message().contains("Root"),
                report.message());
    }

    @Test
    void offByDefault() {
        assertFalse(ImportSettings.DEFAULT.bakeHelperJoints());
        assertFalse(new ImportSettings(1f, false, false, true, 0f).bakeHelperJoints());
    }

    private ImportResult importWith(boolean bake) throws IOException {
        // no loop: a looping clip sampled at its duration wraps back to key 0
        ImportResult result = new GltfImporter()
                .importModel(
                        writeHelperGltf().toFile(),
                        new ImportSettings(1f, false, false, true, 0f).withHelperJointsBaked(bake));
        assertTrue(result.success(), "issues: " + result.issues());
        return result;
    }

    private static Clip clip(ImportResult result, String name) {
        return result.clips().stream()
                .filter(c -> c.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static LocalPose poseAt(ImportResult result, Clip clip, float t) {
        LocalPose pose = new LocalPose(result.skeleton().jointCount());
        result.skeleton().copyBindPoseTo(pose);
        clip.sample(t, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        return pose;
    }

    private static ModelPose modelAt(ImportResult result, Clip clip, float t) {
        return model(result, poseAt(result, clip, t));
    }

    private static ModelPose model(ImportResult result, LocalPose pose) {
        ModelPose model = new ModelPose(result.skeleton().jointCount());
        model.computeFrom(result.skeleton(), pose);
        return model;
    }

    /** Where {@code joint} is drawn half way through a blend from "still" to "turned". */
    private static Vector3f blendedAt(ImportResult result, float t, int joint) {
        LocalPose blend = poseAt(result, clip(result, "still"), t);
        blend.blendWith(poseAt(result, clip(result, "turned"), t), 0.5f);
        return model(result, blend).matrix(joint).getTranslation(new Vector3f());
    }

    /**
     * {@code Root → Helper → Pelvis → Skull}, the skin on {@code Skull} alone, which hangs a unit
     * along +X from the helper at (0,1,0) and is scaled 1.5 — as her skulls are, 1.65, and a rotation
     * read off a scaled matrix as if it were not came out 12° wrong. "still" keeps the helper at its
     * bind; "turned" turns it
     * 90° → 150° about +Y and turns the skull's local offset back by the same, so the skull stays at
     * (1,1,0); "walk" moves the root two units along +Z and nothing else. No clip touches the pelvis.
     */
    private Path writeHelperGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(536).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0, around the skull
        buffer.putFloat(1).putFloat(1).putFloat(0);
        buffer.putFloat(2).putFloat(1).putFloat(0);
        buffer.putFloat(1).putFloat(2).putFloat(0);
        // JOINTS_0 @36: every vertex on Skull (joint 3)
        buffer.put(new byte[] {3, 0, 0, 0, 3, 0, 0, 0, 3, 0, 0, 0});
        // WEIGHTS_0 @48
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (+2 bytes padding)
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse binds @104 — column-major: Root at the origin, Helper and Pelvis at y=1, Skull at
        // (1,1,0) tipped and scaled
        Matrix4f[] binds = {
            new Matrix4f(),
            new Matrix4f().translation(0, 1, 0),
            new Matrix4f().translation(0, 1, 0),
            new Matrix4f()
                    .translationRotateScale(
                            1,
                            1,
                            0,
                            SKULL_TIP.x,
                            SKULL_TIP.y,
                            SKULL_TIP.z,
                            SKULL_TIP.w,
                            SKULL_SCALE,
                            SKULL_SCALE,
                            SKULL_SCALE)
        };
        for (Matrix4f bind : binds) {
            for (float value : bind.invert().get(new float[16])) {
                buffer.putFloat(value);
            }
        }
        // times @360
        buffer.putFloat(0).putFloat(1);
        // walk: root translation @368
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(2);
        // still: helper rotation @392, its bind both times
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        // still: skull translation @424, its bind both times
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        // turned: helper rotation @448, skull translation @480, skull rotation @504
        float[] angles = {(float) Math.toRadians(90), (float) Math.toRadians(150)};
        for (float angle : angles) {
            buffer.putFloat(0).putFloat((float) Math.sin(angle / 2)).putFloat(0).putFloat((float) Math.cos(angle / 2));
        }
        for (float angle : angles) {
            // R_y(-angle)·(1,0,0): turned back, so the helper's turn carries it onto (1,0,0) again
            buffer.putFloat((float) Math.cos(angle)).putFloat(0).putFloat((float) Math.sin(angle));
        }
        for (float angle : angles) {
            // and its turn taken back the same way, over its own tip
            Quaternionf back = new Quaternionf().rotationY(-angle).mul(SKULL_TIP);
            buffer.putFloat(back.x).putFloat(back.y).putFloat(back.z).putFloat(back.w);
        }

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 4]}],
                  "nodes": [
                    {"name": "Root", "children": [1]},
                    {"name": "Helper", "translation": [0, 1, 0], "children": [2]},
                    {"name": "Pelvis", "children": [3]},
                    {"name": "Skull", "translation": [1, 0, 0], "rotation": [$TIP$], "scale": [1.5, 1.5, 1.5]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1, 2, 3], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [
                    {"name": "walk",
                     "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}],
                     "samplers": [{"input": 5, "interpolation": "LINEAR", "output": 6}]},
                    {"name": "still",
                     "channels": [
                       {"sampler": 0, "target": {"node": 1, "path": "rotation"}},
                       {"sampler": 1, "target": {"node": 3, "path": "translation"}}
                     ],
                     "samplers": [
                       {"input": 5, "interpolation": "LINEAR", "output": 7},
                       {"input": 5, "interpolation": "LINEAR", "output": 8}
                     ]},
                    {"name": "turned",
                     "channels": [
                       {"sampler": 0, "target": {"node": 1, "path": "rotation"}},
                       {"sampler": 1, "target": {"node": 3, "path": "translation"}},
                       {"sampler": 2, "target": {"node": 3, "path": "rotation"}}
                     ],
                     "samplers": [
                       {"input": 5, "interpolation": "LINEAR", "output": 9},
                       {"input": 5, "interpolation": "LINEAR", "output": 10},
                       {"input": 5, "interpolation": "LINEAR", "output": 11}
                     ]}
                  ],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [1, 1, 0], "max": [2, 2, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 4, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC4"},
                    {"bufferView": 8, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 9, "componentType": 5126, "count": 2, "type": "VEC4"},
                    {"bufferView": 10, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 11, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 256},
                    {"buffer": 0, "byteOffset": 360, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 368, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 392, "byteLength": 32},
                    {"buffer": 0, "byteOffset": 424, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 448, "byteLength": 32},
                    {"buffer": 0, "byteOffset": 480, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 504, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 536, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64)
                        .replace("$TIP$", SKULL_TIP.x + ", " + SKULL_TIP.y + ", " + SKULL_TIP.z + ", " + SKULL_TIP.w);
        Path file = tempDir.resolve("helper.gltf");
        Files.writeString(file, json);
        return file;
    }
}
