package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class MeshMaterialCodecTest {

    @Test
    void meshRoundTrip() {
        SubMesh submesh = new SubMesh(
                0,
                new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[] {0, 0, 1, 0, 0, 1},
                new byte[] {-1, -1, -1, -1, 0, 0, 0, -1, 127, 0, 0, -1},
                new byte[] {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0},
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 0.5f, 0.5f, 0, 0},
                new int[] {0, 1, 2});
        Mesh mesh = new Mesh(
                "body",
                new String[] {"Root", "Child"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[] {submesh});

        Mesh back = MeshCodec.read(MeshCodec.write(mesh));

        assertEquals("body", back.name());
        assertEquals(1, back.materialSlotCount());
        assertEquals(2, back.skinJointCount());
        assertEquals("Child", back.skinJointName(1));
        Vector3f t = back.inverseBind(1).getTranslation(new Vector3f());
        assertEquals(-1f, t.y, 1e-6f);
        SubMesh sub = back.submesh(0);
        assertEquals(3, sub.vertexCount());
        assertArrayEquals(submesh.positions(), sub.positions());
        assertArrayEquals(submesh.colors(), sub.colors());
        assertArrayEquals(submesh.joints(), sub.joints());
        assertArrayEquals(submesh.weights(), sub.weights());
        assertArrayEquals(submesh.indices(), sub.indices());
    }

    @Test
    void staticMeshRoundTripWithoutSkin() {
        SubMesh submesh = new SubMesh(
                2,
                new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[6],
                null,
                null,
                null,
                new int[] {0, 1, 2});
        Mesh mesh = new Mesh("prop", new String[0], new Matrix4f[0], new SubMesh[] {submesh});
        Mesh back = MeshCodec.read(MeshCodec.write(mesh));
        assertEquals(false, back.isSkinned());
        assertEquals(2, back.submesh(0).materialSlot());
        assertEquals(null, back.submesh(0).joints());
    }

    @Test
    void materialRoundTrip() {
        MaterialData material = MaterialData.defaultMaterial("skin")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.PLAYER_SKIN))
                .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 0.5f, 0.25f, 1f))
                .withParam(BuiltinShaders.EMISSION, MaterialValue.texture("glow"))
                .withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(0.1f, 0.2f, 0.3f, 1f))
                .withBlend(BlendMode.TRANSLUCENT)
                .withCutoff(0.42f)
                .withTwoSided(true);
        MaterialData back = (MaterialData) MaterialCodec.read(MaterialCodec.write(material));
        assertEquals(material, back, "field for field, overrides and state included");
        assertEquals("skin", back.name());
        assertEquals(true, back.usesPlayerSkin());
        assertArrayEquals(new float[] {1f, 0.5f, 0.25f, 1f}, back.tint());
        assertEquals("glow", back.emission().ref());
        assertEquals(BlendMode.TRANSLUCENT, back.blend());
        assertEquals(0.42f, back.cutoff(), 1e-6f);
        assertEquals(true, back.twoSided());
    }
}
