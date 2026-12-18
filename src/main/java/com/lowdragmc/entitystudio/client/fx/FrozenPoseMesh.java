package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.animation.PoseCopy;
import com.lowdragmc.photon.client.gameobject.emitter.data.model.IDynamicMesh;
import com.lowdragmc.photon.client.gameobject.emitter.data.model.PhotonMesh;

/**
 * A {@link PoseCopy} as a Photon model: what a model emitter draws once a body's pose is copied into it
 * ({@link PhotonFxInstance#copyPose}).
 *
 * <p>Through Photon's door for meshes made at run time ({@code DynamicMeshSource}), the one that is neither registered
 * nor saved. Nothing about it changes after it is made, so it answers one revision for good; the geometry is handed
 * over as well as being in the topology, since a provider that hands none is taken to keep it on the GPU.
 */
public final class FrozenPoseMesh implements IDynamicMesh {

    private final PoseCopy copy;
    private final PhotonMesh mesh;

    public FrozenPoseMesh(PoseCopy copy) {
        this.copy = copy;
        PhotonMesh.Builder builder = new PhotonMesh.Builder();
        float[] positions = copy.positions();
        float[] normals = copy.normals();
        float[] uvs = copy.uvs();
        for (int v = 0; v < copy.vertexCount(); v++) {
            int at = v * 3;
            builder.vertex(
                    positions[at],
                    positions[at + 1],
                    positions[at + 2],
                    uvs[v * 2],
                    uvs[v * 2 + 1],
                    normals[at],
                    normals[at + 1],
                    normals[at + 2],
                    1f);
        }
        int[] indices = copy.indices();
        for (int i = 0; i + 2 < indices.length; i += 3) {
            builder.triangle(indices[i], indices[i + 1], indices[i + 2]);
        }
        this.mesh = builder.build();
    }

    /** What was copied: the meshes, and the bones each was posed with. */
    public PoseCopy copy() {
        return copy;
    }

    @Override
    public PhotonMesh topology() {
        return mesh;
    }

    @Override
    public long revision() {
        return 1L;
    }

    @Override
    public float[] geometry() {
        return mesh.geometry();
    }
}
