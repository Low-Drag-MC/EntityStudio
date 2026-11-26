package com.lowdragmc.entitystudio.gui.editor.mesh;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.renderer.MultiBufferSource;

/**
 * A mesh's triangle edges as lines, at its bind pose: each edge once per submesh, however many triangles share it.
 * Worked out once; a mesh viewer shows one mesh that never changes.
 */
final class MeshWireframe {

    /** x0 y0 z0 x1 y1 z1 for each edge */
    private final float[] edges;

    MeshWireframe(Mesh mesh) {
        this.edges = edgesOf(mesh);
    }

    static float[] edgesOf(Mesh mesh) {
        FloatArrayList out = new FloatArrayList();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] positions = submesh.positions();
            int[] indices = submesh.indices();
            LongOpenHashSet seen = new LongOpenHashSet();
            for (int t = 0; t + 2 < indices.length; t += 3) {
                for (int corner = 0; corner < 3; corner++) {
                    int a = indices[t + corner];
                    int b = indices[t + (corner + 1) % 3];
                    if (a == b || !seen.add(((long) Math.min(a, b) << 32) | Math.max(a, b))) {
                        continue;
                    }
                    out.add(positions[a * 3]);
                    out.add(positions[a * 3 + 1]);
                    out.add(positions[a * 3 + 2]);
                    out.add(positions[b * 3]);
                    out.add(positions[b * 3 + 1]);
                    out.add(positions[b * 3 + 2]);
                }
            }
        }
        return out.toFloatArray();
    }

    int edgeCount() {
        return edges.length / 6;
    }

    /** Drawn with the depth test: over a shaded mesh, only the edges in front of it show. */
    void draw(PoseStack poseStack, MultiBufferSource buffers, int argb) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.thinLines(true));
        PoseStack.Pose pose = poseStack.last();
        for (int i = 0; i < edges.length; i += 6) {
            float dx = edges[i + 3] - edges[i];
            float dy = edges[i + 4] - edges[i + 1];
            float dz = edges[i + 5] - edges[i + 2];
            float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            // the line shader widens a segment across its direction: one with none has nowhere to widen
            if (length < 1.0E-6f) {
                continue;
            }
            dx /= length;
            dy /= length;
            dz /= length;
            lines.addVertex(pose, edges[i], edges[i + 1], edges[i + 2])
                    .setColor(argb)
                    .setNormal(pose, dx, dy, dz);
            lines.addVertex(pose, edges[i + 3], edges[i + 4], edges[i + 5])
                    .setColor(argb)
                    .setNormal(pose, dx, dy, dz);
        }
    }
}
