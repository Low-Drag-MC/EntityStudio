package com.lowdragmc.entitystudio.core.mesh.obj;

import java.util.List;

/**
 * What a Wavefront OBJ file says, before anything turns it into an asset.
 *
 * <p>Separate from {@code Mesh} on purpose: this is the file's own vocabulary (groups named by {@code usemtl}, a
 * material library to go and read, positions not yet scaled or re-oriented), and the importer turns it into geometry
 * with material slots. Keeping the two apart lets the parser be a pure function with unit tests and no Minecraft.
 *
 * @param groups   one per material the file used, in first-use order. This is what Photon's parser throws away: it
 *                 ignores {@code usemtl} and merges everything into one soup, right for a particle mesh and useless
 *                 for a model whose head and cloak take different textures.
 * @param mtlLib   the {@code mtllib} filename, or null — a path relative to the obj, to be resolved
 *                 by whoever knows where the obj came from
 */
public record ObjMesh(List<ObjGroup> groups, String mtlLib) {

    /** One material's worth of triangles. */
    public record ObjGroup(String material, float[] positions, float[] normals, float[] uv0, int[] indices) {

        public int vertexCount() {
            return positions.length / 3;
        }

        public int triangleCount() {
            return indices.length / 3;
        }
    }

    public int totalTriangles() {
        int total = 0;
        for (ObjGroup group : groups) {
            total += group.triangleCount();
        }
        return total;
    }
}
