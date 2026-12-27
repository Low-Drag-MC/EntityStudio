package com.lowdragmc.entitystudio.core.mesh;

/**
 * A coarser level of a mesh, drawn in its place where it is small on the screen (doc 99 §2.2): other triangles over the
 * mesh's own vertices, so whatever moves or colours those moves and colours every level.
 *
 * @param indices the triangles, for each submesh over its own vertices; empty for one none are left of
 * @param error   how far this level is from the mesh at most, in the mesh's units: what it is drawn from is the distance
 *                at which that is no longer seen
 */
public record MeshLod(int[][] indices, float error) {

    public int triangleCount() {
        int count = 0;
        for (int[] submesh : indices) {
            count += submesh.length / 3;
        }
        return count;
    }
}
