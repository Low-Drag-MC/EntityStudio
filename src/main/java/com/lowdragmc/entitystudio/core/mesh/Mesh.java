package com.lowdragmc.entitystudio.core.mesh;

import java.util.Set;
import org.joml.Matrix4f;

/**
 * A renderable mesh asset: submeshes (one per material slot) plus, when skinned, the local
 * joint table and its inverse bind matrices. Inverse binds live on the mesh — not on the
 * skeleton — mirroring Unity's {@code Mesh.bindposes} (design doc 04). Joints are referenced
 * by name and resolved against a concrete skeleton at load time (MeshSkinBinding, client layer).
 *
 * <p>Static meshes have an empty joint table and no inverse binds; their node transform is
 * baked into the vertices at import time.
 */
public final class Mesh {
    private final String name;
    private final String[] skinJoints; // empty = static mesh
    private final Matrix4f[] inverseBind; // aligned with skinJoints
    private final SubMesh[] submeshes;

    public Mesh(String name, String[] skinJoints, Matrix4f[] inverseBind, SubMesh[] submeshes) {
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
        this.name = name;
        this.skinJoints = skinJoints.clone();
        this.inverseBind = inverseBind.clone();
        this.submeshes = submeshes.clone();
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
     * Number of material slots = 1 + highest slot index used by any submesh. A mesh is pure
     * geometry — slots only PARTITION triangles; which material fills a slot is decided by
     * whoever renders it (renderer component / import manifest), never stored here.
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

    /**
     * The joints any vertex actually gives a non-zero weight to — Unreal's
     * {@code FSkeletonTreeBoneItem::IsBoneWeighted}, which is what its skeleton tree greys a bone on
     * ({@code SkeletonTreeBoneItem.cpp:290-337, 550-565}).
     *
     * <p>⚠️ <b>Not the same as the skin table.</b> {@link #skinJointName} lists what the exporter put
     * in the skin, and glTF exporters routinely include joints no vertex is bound to — a helper, an
     * IK target, a whole unused limb. A tree that greys on the table would call those bones useful.
     *
     * <p>Names rather than indices because the indices are the mesh's own: {@code JOINTS_0} bytes
     * index this table, not a skeleton, and the two are matched by name.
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
