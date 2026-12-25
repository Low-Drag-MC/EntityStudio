package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Turns a set of posed bones into the matrices a skinned mesh consumes:
 * {@code palette[i] = boneWorld(i) × inverseBind(i)}.
 *
 * <p>Indexed by the mesh's own skin joint list, in its own order — not by skeleton joint. A mesh may
 * skin to a subset of a rig, and the same mesh may be reused on a different rig, so which bone drives
 * entry {@code i} is the renderer's business: it holds an object reference per entry and hands over
 * their world matrices here ({@code SkinnedMeshRendererComponent}).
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

    private SkinPalette(SkinPalette of) {
        inverseBind = of.inverseBind;
        palette = new Matrix4f[of.palette.length];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = new Matrix4f(of.palette[i]);
        }
        version = of.version;
    }

    /**
     * The matrices this holds now, kept from what is filled in later. One while no bone moves, so the sections of a body
     * share it; not to be filled itself.
     */
    public SkinPalette snapshot() {
        if (snapshot == null || snapshot.version != version) {
            snapshot = new SkinPalette(this);
        }
        return snapshot;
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
            throw new IllegalArgumentException(
                    "expected " + palette.length + " bone matrices, got " + boneWorldMatrices.length);
        }
        boolean moved = false;
        for (int i = 0; i < palette.length; i++) {
            scratch.set(boneWorldMatrices[i]).mul(inverseBind[i]);
            if (!moved && !scratch.equals(palette[i])) {
                moved = true;
            }
            palette[i].set(scratch);
        }
        if (moved) {
            version++;
        }
    }

    /**
     * A number that changes only when a bone actually moved.
     *
     * <p>Not a frame counter and not an evaluation counter: a character standing still is
     * re-evaluated every frame and produces the same matrices, so anything counting evaluations
     * would say it moved. This says what a consumer needs to know: whether work done against the
     * last value is still valid.
     *
     * <p>For the deformation pool, and the largest single saving the compute path has — a subject
     * whose bones have not moved already has its deformed vertices in the pool and needs no dispatch
     * at all. Unreal's GPU skin cache gets its win the same way, from a revision number on the bone
     * buffer ({@code GPUSkinCache.cpp} looks the current revision up and skips when it finds a match).
     *
     * <p>The comparison costs sixteen floats a bone, against a dispatch over every vertex the bone
     * touches; for the mesh sizes this renderer is for, that is two orders of magnitude.
     */
    public int version() {
        return version;
    }

    private final Matrix4f scratch = new Matrix4f();
    private int version;

    @Nullable
    private SkinPalette snapshot;
}
