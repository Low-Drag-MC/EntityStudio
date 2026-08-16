package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Linear blend skinning on the CPU.
 *
 * <p>This is the <b>fallback</b> path of design doc 08: the shipping path uploads the mesh once and
 * skins in the vertex shader, but a client running Sodium or a shader pack may not be able to
 * install our core shader, and "no animation at all" is not an acceptable answer there. It is also
 * what the editor preview uses, and what the vertical slice uses before the GPU path exists.
 *
 * <p>One implementation rather than two: the fallback is going to outlive several rewrites of the
 * fast path, and a second copy of it drifts the moment either is touched.
 *
 * <p>Reuses its output buffers — a renderer holds one skinner per mesh and calls it every frame.
 */
public final class CpuSkinner {

    private float[] positions = new float[0];
    private float[] normals = new float[0];
    private final Vector3f scratch = new Vector3f();

    /** Skinned positions for the last {@link #skin} call, xyz per vertex. */
    public float[] positions() {
        return positions;
    }

    public float[] normals() {
        return normals;
    }

    /**
     * Transforms {@code submesh} by {@code palette}.
     *
     * <p>A zero weight is skipped rather than multiplied through: with ≤4 influences per vertex
     * (doc 02) most vertices use fewer, so the skip is the common case, not the exception.
     */
    public void skin(SubMesh submesh, SkinPalette palette) {
        int count = submesh.vertexCount();
        if (positions.length < count * 3) {
            positions = new float[count * 3];
            normals = new float[count * 3];
        }
        float[] srcPositions = submesh.positions();
        float[] srcNormals = submesh.normals();
        byte[] joints = submesh.joints();
        float[] weights = submesh.weights();
        for (int v = 0; v < count; v++) {
            int p = v * 3;
            int j = v * 4;
            float px = 0, py = 0, pz = 0, nx = 0, ny = 0, nz = 0;
            for (int c = 0; c < 4; c++) {
                float weight = weights[j + c];
                if (weight == 0) {
                    continue;
                }
                Matrix4f matrix = palette.matrix(joints[j + c] & 0xFF);
                matrix.transformPosition(srcPositions[p], srcPositions[p + 1], srcPositions[p + 2], scratch);
                px += scratch.x * weight;
                py += scratch.y * weight;
                pz += scratch.z * weight;
                matrix.transformDirection(srcNormals[p], srcNormals[p + 1], srcNormals[p + 2], scratch);
                nx += scratch.x * weight;
                ny += scratch.y * weight;
                nz += scratch.z * weight;
            }
            positions[p] = px;
            positions[p + 1] = py;
            positions[p + 2] = pz;
            // weights sum to 1 but the blended normals do not, and a non-unit normal reads as a
            // lighting bug rather than a skinning one
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1e-8f) {
                nx /= length;
                ny /= length;
                nz /= length;
            } else {
                ny = 1;
            }
            normals[p] = nx;
            normals[p + 1] = ny;
            normals[p + 2] = nz;
        }
    }
}
