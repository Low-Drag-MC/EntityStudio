package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import org.joml.Matrix4f;

/**
 * Turns a set of posed bones into the matrices a skinned mesh consumes:
 * {@code palette[i] = boneWorld(i) × inverseBind(i)}.
 *
 * <p>Indexed by the mesh's <b>own</b> skin joint list, in its own order — not by skeleton joint. A
 * mesh may skin to a subset of a rig, and the same mesh may be reused on a different rig, so which
 * bone drives entry {@code i} is the renderer's business: it holds an object reference per entry
 * and hands over their world matrices here
 * ({@code SkinnedMeshRendererComponent}).
 *
 * <p>Separate from {@link EntityAnimator} on purpose: one animation feeds several meshes (body,
 * weapon, cape), each with its own joint subset and its own palette.
 */
public final class SkinPalette {

    private final Matrix4f[] inverseBind;
    private final Matrix4f[] palette;

    public SkinPalette(Mesh mesh) {
        int count = mesh.skinJointCount();
        inverseBind = new Matrix4f[count];
        palette = new Matrix4f[count];
        for (int i = 0; i < count; i++) {
            inverseBind[i] = new Matrix4f(mesh.inverseBind(i));
            palette[i] = new Matrix4f();
        }
    }

    public int size() {
        return palette.length;
    }

    public Matrix4f matrix(int index) {
        return palette[index];
    }

    /** Fills from world matrices supplied per mesh joint, in the mesh's own order. */
    public void update(Matrix4f[] boneWorldMatrices) {
        if (boneWorldMatrices.length < palette.length) {
            // filling part of the palette leaves last frame's matrices in the rest, which reads as
            // a pose bug rather than as the caller having supplied the wrong array
            throw new IllegalArgumentException("expected " + palette.length
                    + " bone matrices, got " + boneWorldMatrices.length);
        }
        for (int i = 0; i < palette.length; i++) {
            palette[i].set(boneWorldMatrices[i]).mul(inverseBind[i]);
        }
    }
}
