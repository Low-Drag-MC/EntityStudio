package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
                recorded, new PoseStack().last(), mesh, positions, mesh.normals(), 1, 1, 1, 1, light, TEXTURE);
        return recorded;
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
