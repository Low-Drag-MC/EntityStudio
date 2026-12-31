package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * The CPU fallback's vertices: each triangle as {@code (v0, v1, v2, v2)}, each corner with its vertex's light. The lookup
 * where a vertex stands is {@code LightVolumeTest}'s; with no level it is the caller's light.
 */
class MeshDrawHelperTest {

    private static final ResolvedTexture TEXTURE =
            ResolvedTexture.of(ResourceLocation.fromNamespaceAndPath("es", "test"));

    /** A square of two triangles sharing an edge; its vertices at x = their index. */
    private static SubMesh square() {
        float[] positions = {0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 0, 0};
        float[] normals = {0, 0, -1, 0, 0, -1, 0, 0, -1, 0, 0, -1};
        float[] uv0 = new float[8];
        return new SubMesh(0, positions, normals, uv0, null, null, null, new int[] {0, 1, 2, 0, 2, 3});
    }

    private static Recorded draw(SubMesh mesh, float[] positions, int light) {
        Recorded recorded = new Recorded();
        MeshDrawHelper.drawSubMesh(
                type -> recorded,
                null,
                new PoseStack().last(),
                mesh,
                positions,
                mesh.normals(),
                1,
                1,
                1,
                1,
                light,
                TEXTURE,
                true);
        return recorded;
    }

    @Test
    void aMeshWrittenInPartsIsTheMeshWrittenWhole() {
        SubMesh mesh = square();
        int[] lights = {10, 11, 12, 13};
        Recorded whole = new Recorded();
        writeRange(whole, mesh, 0, 2, lights);
        Recorded parts = new Recorded();
        writeRange(parts, mesh, 0, 1, lights);
        writeRange(parts, mesh, 1, 2, lights);
        assertEquals(List.of(0, 1, 2, 2, 0, 2, 3, 3), whole.vertices);
        assertEquals(List.of(10, 11, 12, 12, 10, 12, 13, 13), whole.lights);
        assertEquals(whole.vertices, parts.vertices);
        assertEquals(whole.lights, parts.lights);
    }

    private static void writeRange(Recorded into, SubMesh mesh, int from, int to, int[] lights) {
        MeshDrawHelper.write(
                into,
                new PoseStack().last(),
                mesh,
                mesh.positions(),
                mesh.normals(),
                from,
                to,
                1,
                1,
                1,
                1,
                0,
                lights,
                TEXTURE);
    }

    @Test
    void aFramesVerticesGoIntoThePassesBuffersUpToTheirLimit() {
        int frame = 1_000_001;
        int most = FallbackBuffers.SHARED_VERTICES;
        assertTrue(FallbackBuffers.share(most - 8, frame));
        assertFalse(FallbackBuffers.share(12, frame));
        assertFalse(FallbackBuffers.share(Integer.MAX_VALUE, frame));
        assertTrue(FallbackBuffers.share(8, frame), "a smaller one still fits");
        assertFalse(FallbackBuffers.share(4, frame));
        assertTrue(FallbackBuffers.share(most, frame + 1), "the next frame's are its own");
    }

    @Test
    void aSectionsPassesGoIntoThePassesBuffersTogetherOrNotAtAll() {
        FallbackBuffers.share(0, 1_000_003);
        assertTrue(FallbackBuffers.share(FallbackBuffers.SHARED_VERTICES - 12));
        assertFalse(MeshDrawHelper.share(square(), 2), "room for the base's eight, not for its glint's too");
        assertTrue(MeshDrawHelper.share(square(), 1));
    }

    @Test
    void eachTriangleGoesOutAsADegenerateQuadWithTheCallersLight() {
        int light = 7 << 4 | 12 << 20;
        Recorded drawn = draw(square(), square().positions(), light);
        assertEquals(List.of(0, 1, 2, 2, 0, 2, 3, 3), drawn.vertices);
        drawn.lights.forEach(l -> assertEquals(light, l));
    }

    @Test
    void lightWhereEachVertexStandsIsTheCallersWithNoLevelToLookIn() {
        int light = 3 << 4 | 9 << 20;
        Recorded drawn = draw(square(), square().positions(), light | LevelLightVolume.PER_VERTEX);
        assertEquals(List.of(0, 1, 2, 2, 0, 2, 3, 3), drawn.vertices);
        drawn.lights.forEach(l -> assertEquals(light, l));
    }

    @Test
    void aDrawsLightIsNotAnEarlierDraws() {
        SubMesh mesh = square();
        // a skinner's arrays, longer than the mesh, then the mesh's own
        float[] longer = new float[64 * 3];
        System.arraycopy(mesh.positions(), 0, longer, 0, mesh.positions().length);
        int first = 15 << 4 | 15 << 20;
        int second = 2 << 4 | 4 << 20;
        draw(mesh, longer, first | LevelLightVolume.PER_VERTEX);
        Recorded drawn = draw(mesh, mesh.positions(), second | LevelLightVolume.PER_VERTEX);
        assertEquals(8, drawn.lights.size());
        drawn.lights.forEach(l -> assertEquals(second, l));
    }

    /** The vertices written, by their x, and each one's light. */
    private static final class Recorded implements VertexConsumer {
        final List<Integer> vertices = new ArrayList<>();
        final List<Integer> lights = new ArrayList<>();

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            vertices.add(Math.round(x));
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            lights.add(u | v << 16);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }
}
