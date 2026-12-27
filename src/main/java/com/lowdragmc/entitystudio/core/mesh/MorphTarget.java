package com.lowdragmc.entitystudio.core.mesh;

/**
 * One named shape a {@link SubMesh} can be deformed towards — a morph target, what Unity and Blender call a blend
 * shape. Design doc 31 §3.1.
 *
 * <p>Sparse, as Unreal's {@code FMorphTargetDelta} is (a position delta, a normal delta and the index of the vertex
 * they belong to): one facial expression moves a few hundred vertices of a body's twenty thousand, and a dense array
 * per target would be tens of megabytes of zeroes.
 *
 * <p>The deltas are displacements, not positions (what glTF stores in a morph target's accessors), which is why the
 * importer must put them through the linear part of its bake (rotation and scale) and never its translation (doc 31
 * §2.2).
 *
 * @param name            what a curve or a script names to drive it
 * @param vertices        the vertex indices this target moves, ascending
 * @param positionDeltas  {@code 3 × vertices.length}
 * @param normalDeltas    {@code 3 × vertices.length}, or {@code null} when glTF gave no {@code NORMAL}
 *                        target — then the normals are left alone, which is what Unreal does with a
 *                        zero tangent delta anyway
 */
public record MorphTarget(String name, int[] vertices, float[] positionDeltas, float[] normalDeltas) {

    public MorphTarget {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("a morph target needs a name — it is what drives it");
        }
        if (vertices == null || positionDeltas == null) {
            throw new IllegalArgumentException("morph target '" + name + "' has no deltas");
        }
        if (positionDeltas.length != vertices.length * 3) {
            throw new IllegalArgumentException("morph target '" + name + "' has " + vertices.length + " vertices but "
                    + positionDeltas.length + " position floats");
        }
        if (normalDeltas != null && normalDeltas.length != vertices.length * 3) {
            throw new IllegalArgumentException("morph target '" + name + "' has " + vertices.length + " vertices but "
                    + normalDeltas.length + " normal floats");
        }
    }

    /** The same shape with vertex {@code v} at {@code into[v]}, and without those at -1. */
    MorphTarget remapped(int[] into) {
        int kept = 0;
        for (int vertex : vertices) {
            kept += into[vertex] >= 0 ? 1 : 0;
        }
        int[] ofVertices = new int[kept];
        float[] ofPositions = new float[kept * 3];
        float[] ofNormals = normalDeltas == null ? null : new float[kept * 3];
        int to = 0;
        for (int i = 0; i < vertices.length; i++) {
            if (into[vertices[i]] >= 0) {
                ofVertices[to] = into[vertices[i]];
                System.arraycopy(positionDeltas, i * 3, ofPositions, to * 3, 3);
                if (normalDeltas != null) {
                    System.arraycopy(normalDeltas, i * 3, ofNormals, to * 3, 3);
                }
                to++;
            }
        }
        return new MorphTarget(name, ofVertices, ofPositions, ofNormals);
    }

    /** How many vertices this target moves — the cost of applying it. */
    public int count() {
        return vertices.length;
    }

    public boolean hasNormals() {
        return normalDeltas != null;
    }

    /**
     * Whether every delta is within {@code epsilon} of zero, i.e. the target is a shape that does
     * nothing. Worth reporting at import: it is memory and a row in the inspector for no effect,
     * and it usually means the export lost the shape rather than that the author wanted a flat one.
     */
    public boolean isEmpty(float epsilon) {
        for (float delta : positionDeltas) {
            if (Math.abs(delta) > epsilon) {
                return false;
            }
        }
        if (normalDeltas != null) {
            for (float delta : normalDeltas) {
                if (Math.abs(delta) > epsilon) {
                    return false;
                }
            }
        }
        return true;
    }
}
