package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.material.AlphaMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MeshMaterialCodecTest {

    @Test
    void meshRoundTrip() {
        SubMesh submesh = new SubMesh(0,
                new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0},
                new float[]{0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[]{0, 0, 1, 0, 0, 1},
                new byte[]{-1, -1, -1, -1, 0, 0, 0, -1, 127, 0, 0, -1},
                new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0},
                new float[]{1, 0, 0, 0, 1, 0, 0, 0, 0.5f, 0.5f, 0, 0},
                new int[]{0, 1, 2});
        Mesh mesh = new Mesh("body",
                new String[]{"Root", "Child"},
                new Matrix4f[]{new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[]{submesh});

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
        SubMesh submesh = new SubMesh(2,
                new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0},
                new float[]{0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[6],
                null, null, null,
                new int[]{0, 1, 2});
        Mesh mesh = new Mesh("prop", new String[0], new Matrix4f[0], new SubMesh[]{submesh});
        Mesh back = MeshCodec.read(MeshCodec.write(mesh));
        assertEquals(false, back.isSkinned());
        assertEquals(2, back.submesh(0).materialSlot());
        assertEquals(null, back.submesh(0).joints());
    }

    @Test
    void materialRoundTrip() {
        MaterialData material = new MaterialData("skin", "es:player_skin",
                new float[]{1, 0.5f, 0.25f, 1}, "glow", new float[]{0.1f, 0.2f, 0.3f},
                AlphaMode.MASK, 0.42f, true);
        MaterialData back = MaterialCodec.read(MaterialCodec.write(material));
        assertEquals(material.name(), back.name());
        assertEquals(material.baseColorTex(), back.baseColorTex());
        assertArrayEquals(material.baseColor(), back.baseColor());
        assertEquals(material.emissiveTex(), back.emissiveTex());
        assertEquals(material.alphaMode(), back.alphaMode());
        assertEquals(material.alphaCutoff(), back.alphaCutoff(), 1e-6f);
        assertEquals(material.doubleSided(), back.doubleSided());
    }
}
