package com.lowdragmc.entitystudio.core.mesh;

import java.util.BitSet;
import java.util.Set;
import org.joml.Matrix4f;

/**
 * A renderable mesh asset: submeshes (one per material slot) plus, when skinned, its own joint table and inverse bind
 * matrices. Inverse binds live on the mesh, not on the skeleton, as Unity's {@code Mesh.bindposes} (design doc 04).
 * Joints are referenced by name; which bone drives each is the renderer's ({@code SkinnedMeshRendererComponent} holds
 * one bone object per joint, matched by name when the prefab is built or rebound).
 *
 * <p>Static meshes have an empty joint table and no inverse binds; their node transform is baked into the vertices at
 * import time.
 */
public final class Mesh {
    private final String name;
    private final String[] skinJoints; // empty = static mesh
    private final Matrix4f[] inverseBind; // aligned with skinJoints
    private final SubMesh[] submeshes;
    private final MeshLod[] lods; // coarser and coarser

    private static final MeshLod[] NO_LODS = new MeshLod[0];

    public Mesh(String name, String[] skinJoints, Matrix4f[] inverseBind, SubMesh[] submeshes) {
        this(name, skinJoints, inverseBind, submeshes, NO_LODS);
    }

    public Mesh(String name, String[] skinJoints, Matrix4f[] inverseBind, SubMesh[] submeshes, MeshLod[] lods) {
        if (skinJoints.length != inverseBind.length) {
            throw new IllegalArgumentException(
                    "skinJoints " + skinJoints.length + " != inverseBind " + inverseBind.length);
        }
        if (submeshes.length == 0) throw new IllegalArgumentException("mesh has no submeshes");
        for (SubMesh submesh : submeshes) {
            if (submesh.isSkinned() && skinJoints.length == 0) {
                throw new IllegalArgumentException("skinned submesh in a mesh without a joint table");
            }
        }
        for (MeshLod lod : lods) {
            if (lod.indices().length != submeshes.length) {
                throw new IllegalArgumentException(
                        "a level of " + lod.indices().length + " submeshes in a mesh of " + submeshes.length);
            }
            for (int s = 0; s < submeshes.length; s++) {
                submeshes[s].checkIndices(lod.indices()[s]);
            }
        }
        this.name = name;
        this.skinJoints = skinJoints.clone();
        this.inverseBind = inverseBind.clone();
        this.submeshes = submeshes.clone();
        this.lods = lods.length == 0 ? NO_LODS : lods.clone();
    }

    /** The same mesh with these coarser levels in place of its own. */
    public Mesh withLods(MeshLod... lods) {
        return new Mesh(name, skinJoints, inverseBind, submeshes, lods);
    }

    public String name() {
        return name;
    }

    public int skinJointCount() {
        return skinJoints.length;
    }

    public String skinJointName(int index) {
        return skinJoints[index];
    }

    public Matrix4f inverseBind(int index) {
        return inverseBind[index];
    }
    /**
     * Number of material slots = 1 + highest slot index used by any submesh. A mesh is pure geometry: slots only
     * partition triangles, and which material fills a slot is decided by whoever renders it (renderer component /
     * import manifest), never stored here.
     */
    public int materialSlotCount() {
        int max = -1;
        for (SubMesh submesh : submeshes) {
            max = Math.max(max, submesh.materialSlot());
        }
        return max + 1;
    }

    public int submeshCount() {
        return submeshes.length;
    }

    public SubMesh submesh(int index) {
        return submeshes[index];
    }

    /** How many coarser levels there are: level 0 is the mesh itself, level {@code lodCount()} the coarsest. */
    public int lodCount() {
        return lods.length;
    }

    /** The coarser level {@code level}, from 1. */
    public MeshLod lod(int level) {
        return lods[level - 1];
    }

    /** The triangles of submesh {@code submesh} at {@code level}, 0 for the mesh itself; past the coarsest, that one's. */
    public int[] indices(int level, int submesh) {
        int own = Math.min(level, lods.length);
        return own == 0 ? submeshes[submesh].indices() : lods[own - 1].indices()[submesh];
    }

    /** {@link MeshLod#error} of {@code level}: none for the mesh itself; past the coarsest, that one's. */
    public float error(int level) {
        int own = Math.min(level, lods.length);
        return own == 0 ? 0f : lods[own - 1].error();
    }

    /** The mesh {@code level} makes on its own, over only the vertices it uses; this one when it has no levels. */
    public Mesh atLevel(int level) {
        if (lods.length == 0) {
            return this;
        }
        SubMesh[] of = new SubMesh[submeshes.length];
        for (int s = 0; s < of.length; s++) {
            of[s] = submeshes[s].withIndices(indices(level, s)).withoutUnusedVertices();
        }
        return new Mesh(name, skinJoints, inverseBind, of);
    }

    /**
     * The mesh without its coarser levels, nor the vertices only those use (an author's own level has some): what its
     * surface is made of, for whatever takes the vertices as that surface.
     */
    public Mesh finest() {
        return atLevel(0);
    }

    public int triangleCount(int level) {
        int count = 0;
        for (int s = 0; s < submeshes.length; s++) {
            count += indices(level, s).length / 3;
        }
        return count;
    }

    /** How many vertices the triangles of {@code level} are over; all of them in a mesh without levels. */
    public int vertexCount(int level) {
        int[] counts = vertexCounts;
        if (counts == null) {
            counts = new int[1 + lods.length];
            for (int l = 0; l < counts.length; l++) {
                for (int s = 0; s < submeshes.length; s++) {
                    if (lods.length == 0) {
                        counts[l] += submeshes[s].vertexCount();
                    } else {
                        BitSet used = new BitSet(submeshes[s].vertexCount());
                        for (int index : indices(l, s)) {
                            used.set(index);
                        }
                        counts[l] += used.cardinality();
                    }
                }
            }
            vertexCounts = counts;
        }
        return counts[Math.min(level, lods.length)];
    }

    private volatile int[] vertexCounts;

    public boolean isSkinned() {
        return skinJoints.length > 0;
    }

    /**
     * The box round every vertex as imported — a skinned mesh's in its bind pose — {@code [minX, minY, minZ, maxX, maxY,
     * maxZ]}, in the mesh's own space: Unreal's {@code UStaticMesh::GetBounds} / {@code USkinnedAsset::GetBounds}, what a
     * renderer is culled by. Made once, on first asking. Do not write to it.
     */
    public float[] bounds() {
        float[] box = bounds;
        if (box == null) {
            box = new float[] {
                Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
            };
            for (SubMesh submesh : submeshes) {
                float[] positions = submesh.positions();
                for (int i = 0; i + 2 < positions.length; i += 3) {
                    for (int axis = 0; axis < 3; axis++) {
                        box[axis] = Math.min(box[axis], positions[i + axis]);
                        box[axis + 3] = Math.max(box[axis + 3], positions[i + axis]);
                    }
                }
            }
            if (box[0] > box[3]) {
                box = new float[6];
            }
            bounds = box;
        }
        return box;
    }

    private volatile float[] bounds;

    public double diagonal() {
        float[] box = bounds();
        double x = box[3] - box[0], y = box[4] - box[1], z = box[5] - box[2];
        return Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * The joints any vertex actually gives a non-zero weight to — Unreal's
     * {@code FSkeletonTreeBoneItem::IsBoneWeighted}, which its skeleton tree greys a bone on.
     *
     * <p>Not the same as the skin table: {@link #skinJointName} lists what the exporter put in the skin, and glTF
     * exporters routinely include joints no vertex is bound to (a helper, an IK target, a whole unused limb). A tree
     * that greys on the table would call those bones useful.
     *
     * <p>Names rather than indices because the indices are the mesh's own: {@code JOINTS_0} bytes index this table,
     * not a skeleton, and the two are matched by name.
     *
     * @param into added to and returned, so a caller can union several meshes
     */
    public Set<String> weightedJointNames(Set<String> into) {
        for (SubMesh submesh : submeshes) {
            byte[] joints = submesh.joints();
            float[] weights = submesh.weights();
            if (joints == null || weights == null) {
                continue;
            }
            for (int i = 0; i < joints.length && i < weights.length; i++) {
                int index = joints[i] & 0xFF;
                if (weights[i] > 0f && index < skinJoints.length) {
                    into.add(skinJoints[index]);
                }
            }
        }
        return into;
    }
}
