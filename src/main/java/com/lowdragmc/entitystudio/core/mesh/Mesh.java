package com.lowdragmc.entitystudio.core.mesh;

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
    private final String[] skinJoints;      // empty = static mesh
    private final Matrix4f[] inverseBind;   // aligned with skinJoints
    private final SubMesh[] submeshes;

    public Mesh(String name, String[] skinJoints, Matrix4f[] inverseBind, SubMesh[] submeshes) {
        if (skinJoints.length != inverseBind.length) {
            throw new IllegalArgumentException("skinJoints " + skinJoints.length + " != inverseBind " + inverseBind.length);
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

    public String name() { return name; }
    public int skinJointCount() { return skinJoints.length; }
    public String skinJointName(int index) { return skinJoints[index]; }
    public Matrix4f inverseBind(int index) { return inverseBind[index]; }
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
    public int submeshCount() { return submeshes.length; }
    public SubMesh submesh(int index) { return submeshes[index]; }
    public boolean isSkinned() { return skinJoints.length > 0; }
}
