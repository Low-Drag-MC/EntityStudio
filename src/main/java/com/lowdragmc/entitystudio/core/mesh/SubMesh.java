package com.lowdragmc.entitystudio.core.mesh;

/**
 * One material slot's worth of triangles inside a {@link Mesh} (a glTF primitive).
 * Interleaving/upload layout is a client-layer concern; core stores flat channel arrays.
 *
 * <p>Invariants: {@code positions/normals} are {@code 3*vertexCount}, {@code uv0} is
 * {@code 2*vertexCount}; {@code colors} (RGBA8) and the skin pair {@code joints}(u8)/
 * {@code weights} are {@code 4*vertexCount} or {@code null}; {@code indices} form triangles.
 * Joint bytes index into the owning mesh's {@link Mesh#skinJointName local joint table}.
 */
public final class SubMesh {
    private final int materialSlot;
    private final int vertexCount;
    private final float[] positions;
    private final float[] normals;
    private final float[] uv0;
    private final byte[] colors; // nullable
    private final byte[] joints; // nullable (static mesh)
    private final float[] weights; // nullable (static mesh)
    private final int[] indices;
    /**
     * The shapes this submesh can be deformed towards — doc 31 §3.1. Empty for a mesh that has none, which keeps the
     * feature free for it.
     */
    private final MorphTarget[] morphTargets;

    /** Without morph targets, which most callers want. */
    public SubMesh(
            int materialSlot,
            float[] positions,
            float[] normals,
            float[] uv0,
            byte[] colors,
            byte[] joints,
            float[] weights,
            int[] indices) {
        this(materialSlot, positions, normals, uv0, colors, joints, weights, indices, NO_MORPH_TARGETS);
    }

    public SubMesh(
            int materialSlot,
            float[] positions,
            float[] normals,
            float[] uv0,
            byte[] colors,
            byte[] joints,
            float[] weights,
            int[] indices,
            MorphTarget[] morphTargets) {
        if (positions.length % 3 != 0) throw new IllegalArgumentException("positions not a multiple of 3");
        this.vertexCount = positions.length / 3;
        check("normals", normals.length, vertexCount * 3);
        check("uv0", uv0.length, vertexCount * 2);
        if (colors != null) check("colors", colors.length, vertexCount * 4);
        if ((joints == null) != (weights == null)) {
            throw new IllegalArgumentException("joints and weights must both be present or both absent");
        }
        if (joints != null) {
            check("joints", joints.length, vertexCount * 4);
            check("weights", weights.length, vertexCount * 4);
        }
        checkIndices(indices);
        for (MorphTarget target : morphTargets) {
            for (int vertex : target.vertices()) {
                if (vertex < 0 || vertex >= vertexCount) {
                    throw new IllegalArgumentException("morph target '" + target.name() + "' moves vertex " + vertex
                            + ", outside 0.." + (vertexCount - 1));
                }
            }
        }
        this.materialSlot = materialSlot;
        this.positions = positions;
        this.normals = normals;
        this.uv0 = uv0;
        this.colors = colors;
        this.joints = joints;
        this.weights = weights;
        this.indices = indices;
        this.morphTargets = morphTargets.length == 0 ? NO_MORPH_TARGETS : morphTargets.clone();
    }

    private static final MorphTarget[] NO_MORPH_TARGETS = new MorphTarget[0];

    /** @throws IllegalArgumentException when {@code indices} are not triangles over these vertices */
    void checkIndices(int[] indices) {
        if (indices.length % 3 != 0) throw new IllegalArgumentException("indices not a multiple of 3");
        for (int index : indices) {
            if (index < 0 || index >= vertexCount) {
                throw new IllegalArgumentException("index " + index + " out of range 0.." + (vertexCount - 1));
            }
        }
    }

    private static void check(String what, int actual, int expected) {
        if (actual != expected) {
            throw new IllegalArgumentException(what + " length " + actual + " != expected " + expected);
        }
    }

    /** Other triangles over the same vertices. */
    public SubMesh withIndices(int[] indices) {
        return new SubMesh(materialSlot, positions, normals, uv0, colors, joints, weights, indices, morphTargets);
    }

    /** The same triangles over only the vertices they use; this one when they use them all. */
    SubMesh withoutUnusedVertices() {
        int[] into = new int[vertexCount];
        for (int index : indices) {
            into[index] = 1;
        }
        int kept = 0;
        for (int v = 0; v < vertexCount; v++) {
            into[v] = into[v] == 0 ? -1 : kept++;
        }
        if (kept == vertexCount) {
            return this;
        }
        float[] ofPositions = new float[kept * 3], ofNormals = new float[kept * 3], ofUv0 = new float[kept * 2];
        byte[] ofColors = colors == null ? null : new byte[kept * 4];
        byte[] ofJoints = joints == null ? null : new byte[kept * 4];
        float[] ofWeights = weights == null ? null : new float[kept * 4];
        for (int v = 0; v < vertexCount; v++) {
            int to = into[v];
            if (to < 0) {
                continue;
            }
            System.arraycopy(positions, v * 3, ofPositions, to * 3, 3);
            System.arraycopy(normals, v * 3, ofNormals, to * 3, 3);
            System.arraycopy(uv0, v * 2, ofUv0, to * 2, 2);
            if (colors != null) {
                System.arraycopy(colors, v * 4, ofColors, to * 4, 4);
            }
            if (joints != null) {
                System.arraycopy(joints, v * 4, ofJoints, to * 4, 4);
                System.arraycopy(weights, v * 4, ofWeights, to * 4, 4);
            }
        }
        int[] ofIndices = new int[indices.length];
        for (int i = 0; i < indices.length; i++) {
            ofIndices[i] = into[indices[i]];
        }
        MorphTarget[] ofTargets = new MorphTarget[morphTargets.length];
        for (int m = 0; m < ofTargets.length; m++) {
            ofTargets[m] = morphTargets[m].remapped(into);
        }
        return new SubMesh(
                materialSlot, ofPositions, ofNormals, ofUv0, ofColors, ofJoints, ofWeights, ofIndices, ofTargets);
    }

    public int materialSlot() {
        return materialSlot;
    }

    public int vertexCount() {
        return vertexCount;
    }

    public float[] positions() {
        return positions;
    }

    public float[] normals() {
        return normals;
    }

    public float[] uv0() {
        return uv0;
    }

    public byte[] colors() {
        return colors;
    }

    public byte[] joints() {
        return joints;
    }

    public float[] weights() {
        return weights;
    }

    public int[] indices() {
        return indices;
    }

    public boolean isSkinned() {
        return joints != null;
    }

    /** The shapes this submesh can be deformed towards; empty when it has none. */
    public MorphTarget[] morphTargets() {
        return morphTargets.length == 0 ? morphTargets : morphTargets.clone();
    }

    public int morphTargetCount() {
        return morphTargets.length;
    }

    public MorphTarget morphTarget(int index) {
        return morphTargets[index];
    }

    /** The index of the target of that name, or {@code -1} — how a curve or a script finds one. */
    public int morphTargetIndexOf(String name) {
        for (int i = 0; i < morphTargets.length; i++) {
            if (morphTargets[i].name().equals(name)) {
                return i;
            }
        }
        return -1;
    }
}
