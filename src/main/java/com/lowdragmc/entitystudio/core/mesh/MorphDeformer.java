package com.lowdragmc.entitystudio.core.mesh;

/**
 * Applies morph target weights to a submesh's vertices — design doc 31 §3.3.
 *
 * <p>On the CPU, and deliberately: the deltas are <b>sparse</b>
 * ({@link MorphTarget}), so the cost is the number of vertices the active shapes actually move
 * rather than the number the mesh has, and weights change on the tick rather than on the frame.
 * Unreal's own CPU path has exactly this shape. The GPU form — a delta buffer and a weights uniform
 * — is the upgrade path, and this class's signature is the seam it would be swapped in at.
 *
 * <p>⚠️ Normals are accumulated and then <b>renormalised only where something moved</b>. Leaving
 * them unnormalised makes the lighting drift as a weight comes up; renormalising the whole array
 * would cost the mesh's whole length for a shape that moved forty vertices.
 */
public final class MorphDeformer {

    /**
     * A weight below which a target contributes nothing. The same number the animation weights use
     * ({@code AnimNode.RELEVANCY_EPS}), for the same reason: below it the contribution is noise, and
     * skipping the target saves its whole delta list.
     */
    public static final float WEIGHT_EPS = 1e-4f;

    private MorphDeformer() {
    }

    /**
     * Whether any of {@code weights} is worth applying — what tells a renderer to take the morph
     * path at all. {@code weights} is per target, in the submesh's own order; a shorter array
     * counts as zero for the rest.
     */
    public static boolean anyActive(float[] weights) {
        for (float weight : weights) {
            if (Math.abs(weight) > WEIGHT_EPS) {
                return true;
            }
        }
        return false;
    }

    /**
     * Writes {@code submesh}'s vertices, deformed by {@code weights}, into {@code positions} and
     * {@code normals} — both {@code 3 × vertexCount}, both fully overwritten.
     *
     * @param weights one per morph target, in the submesh's order; entries past its end are ignored
     *                and missing entries count as zero
     */
    public static void deform(SubMesh submesh, float[] weights, float[] positions, float[] normals) {
        int floats = submesh.vertexCount() * 3;
        if (positions.length < floats || normals.length < floats) {
            throw new IllegalArgumentException("deform needs " + floats + " floats, got "
                    + positions.length + "/" + normals.length);
        }
        System.arraycopy(submesh.positions(), 0, positions, 0, floats);
        System.arraycopy(submesh.normals(), 0, normals, 0, floats);
        boolean[] touched = null;
        int targets = Math.min(weights.length, submesh.morphTargetCount());
        for (int t = 0; t < targets; t++) {
            float weight = weights[t];
            if (Math.abs(weight) <= WEIGHT_EPS) {
                continue;
            }
            MorphTarget target = submesh.morphTarget(t);
            int[] vertices = target.vertices();
            float[] deltas = target.positionDeltas();
            float[] normalDeltas = target.normalDeltas();
            for (int i = 0; i < vertices.length; i++) {
                int out = vertices[i] * 3;
                int in = i * 3;
                positions[out] += deltas[in] * weight;
                positions[out + 1] += deltas[in + 1] * weight;
                positions[out + 2] += deltas[in + 2] * weight;
                if (normalDeltas != null) {
                    normals[out] += normalDeltas[in] * weight;
                    normals[out + 1] += normalDeltas[in + 1] * weight;
                    normals[out + 2] += normalDeltas[in + 2] * weight;
                    if (touched == null) {
                        touched = new boolean[submesh.vertexCount()];
                    }
                    touched[vertices[i]] = true;
                }
            }
        }
        if (touched != null) {
            for (int v = 0; v < touched.length; v++) {
                if (touched[v]) {
                    normalize(normals, v * 3);
                }
            }
        }
    }

    private static void normalize(float[] normals, int at) {
        float x = normals[at], y = normals[at + 1], z = normals[at + 2];
        float len2 = x * x + y * y + z * z;
        if (len2 < 1e-12f) {
            normals[at] = 0f;
            normals[at + 1] = 1f;
            normals[at + 2] = 0f;
            return;
        }
        float inv = 1f / (float) Math.sqrt(len2);
        normals[at] = x * inv;
        normals[at + 1] = y * inv;
        normals[at + 2] = z * inv;
    }
}
