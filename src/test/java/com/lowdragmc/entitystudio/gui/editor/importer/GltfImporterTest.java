package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end importer test on a hand-constructed glTF: 2-joint skeleton (Root -> Child at
 * (0,1,0)), one skinned triangle (v2 on Child), one LINEAR rotation animation on Child.
 * The binary buffer is built at runtime and embedded as a data URI, so the test asset is
 * fully readable in code.
 */
class GltfImporterTest {
    private static final float EPS = 1e-5f;

    @TempDir
    Path tempDir;

    private Path writeTestGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(272).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0: (0,0,0) (1,0,0) (0,1,0)
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // JOINTS_0 @36 (u8 x4): v0,v1 -> joint0; v2 -> joint1
        buffer.put(new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0});
        // WEIGHTS_0 @48: (1,0,0,0) x3
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (u16): 0,1,2 + 2 bytes padding
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse bind @104: identity; translate(0,-1,0) — column-major
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(-1).putFloat(0).putFloat(1);
        // animation input @232: 0, 1
        buffer.putFloat(0).putFloat(1);
        // animation output @240: identity, rotZ(90deg)
        float s = (float) Math.sin(Math.PI / 4), c = (float) Math.cos(Math.PI / 4);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(0).putFloat(s).putFloat(c);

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
                    "name": "turn",
                    "channels": [{"sampler": 0, "target": {"node": 1, "path": "rotation"}}],
                    "samplers": [{"input": 5, "interpolation": "LINEAR", "output": 6}]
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
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 128},
                    {"buffer": 0, "byteOffset": 232, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 240, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 272, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """.replace("$B64$", b64);
        Path file = tempDir.resolve("test.gltf");
        Files.writeString(file, json);
        return file;
    }

    @Test
    void importsSkeletonMeshAndAnimation() throws IOException {
        ImportResult result = new GltfImporter().importModel(
                writeTestGltf().toFile(), new ImportSettings(1f, false, true, true, false));

        assertTrue(result.success(), "issues: " + result.issues());

        // skeleton
        assertNotNull(result.skeleton());
        assertEquals(2, result.skeleton().jointCount());
        assertEquals(0, result.skeleton().indexOf("Root"));
        assertEquals(1, result.skeleton().indexOf("Child"));
        assertEquals(0, result.skeleton().joint(1).parent());
        LocalPose bind = new LocalPose(2);
        result.skeleton().copyBindPoseTo(bind);
        Vector3f v = new Vector3f();
        bind.getTranslation(1, v);
        assertEquals(1f, v.y, EPS);

        // mesh: skinned, joint table in topo order, invBind carried over, joints remapped
        assertEquals(1, result.meshes().size());
        Mesh mesh = result.meshes().get(0);
        assertTrue(mesh.isSkinned());
        assertEquals(2, mesh.skinJointCount());
        assertEquals("Child", mesh.skinJointName(1));
        mesh.inverseBind(1).getTranslation(v);
        assertEquals(-1f, v.y, EPS);
        var submesh = mesh.submesh(0);
        assertEquals(3, submesh.vertexCount());
        assertEquals(1, submesh.joints()[8]);            // v2 -> joint 1
        assertEquals(1f, submesh.weights()[0], EPS);
        assertEquals(0f, submesh.normals()[0], EPS);     // rebuilt flat normal (0,0,1)
        assertEquals(1f, submesh.normals()[2], EPS);
        assertTrue(result.issues().stream().anyMatch(issue -> issue.code().equals("no_normals")));

        // default material assigned
        assertEquals(1, result.materials().size());
        assertEquals(0, submesh.materialSlot());

        // animation: LINEAR rotation on Child; nlerp midpoint == exact 45 deg
        assertEquals(1, result.clips().size());
        Clip clip = result.clips().get(0);
        assertEquals("turn", clip.name());
        assertEquals(1f, clip.duration(), EPS);
        assertEquals(1, clip.trackCount());
        assertEquals("Child", clip.track(0).jointName());

        LocalPose pose = new LocalPose(2);
        result.skeleton().copyBindPoseTo(pose);
        clip.sample(0.5f, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        Quaternionf q = new Quaternionf();
        pose.getRotation(1, q);
        assertEquals(Math.sin(Math.PI / 8), q.z, 1e-4);
        assertEquals(Math.cos(Math.PI / 8), q.w, 1e-4);
    }

    @Test
    void bakesScaleAndFacingIntoRootJoint() throws IOException {
        ImportResult result = new GltfImporter().importModel(
                writeTestGltf().toFile(), new ImportSettings(2f, true, false, true, false));

        assertTrue(result.success(), "issues: " + result.issues());
        LocalPose bind = new LocalPose(2);
        result.skeleton().copyBindPoseTo(bind);

        Vector3f scale = new Vector3f();
        bind.getScale(0, scale);
        assertEquals(2f, scale.x, EPS);                  // root carries the scale bake

        Quaternionf rotation = new Quaternionf();
        bind.getRotation(0, rotation);
        assertEquals(1f, Math.abs(rotation.y), 1e-4);    // ~180 deg around Y
        assertEquals(0f, Math.abs(rotation.w), 1e-4);

        Vector3f childT = new Vector3f();
        bind.getTranslation(1, childT);
        assertEquals(1f, childT.y, EPS);                 // non-root locals untouched
    }
}
