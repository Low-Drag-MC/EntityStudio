package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A palette is indexed by the <b>mesh's</b> skin joint list, in the mesh's own order — not by
 * skeleton joint, and not by tree order. Getting that wrong draws a scrambled character with no
 * error anywhere, which is why the ordering is asserted rather than assumed.
 */
class SkinPaletteIndexSpaceTest {

    /** {@code palette[i] = boneWorld[i] × inverseBind[i]}, entry by entry, in mesh order. */
    @Test
    void palettesAreInMeshJointOrderTimesTheMeshInverseBind() {
        Mesh mesh = mesh("hand", "root");   // deliberately NOT the order a skeleton would use
        SkinPalette palette = new SkinPalette(mesh);

        palette.update(new Matrix4f[]{
                new Matrix4f().translate(0.5f, 2f, 0f),   // "hand" is where the animation put it
                new Matrix4f(),                           // "root" has not moved
        });

        // mesh joint 0 is "hand": its world matrix times its identity inverse bind
        assertTrue(new Matrix4f().translate(0.5f, 2f, 0f).equals(palette.matrix(0), 1e-5f),
                "" + palette.matrix(0));
        // mesh joint 1 is "root": identity world times inverse bind translate(0,1,0)
        assertTrue(new Matrix4f().translate(0f, 1f, 0f).equals(palette.matrix(1), 1e-5f),
                "" + palette.matrix(1));
    }

    /**
     * Too few matrices is an error, not a partial fill.
     *
     * <p>Filling half the palette leaves the previous frame's matrices in the rest, and a mesh that
     * tears along a bone boundary reads as a pose bug — you would look at the animation for a day
     * before looking at the array length.
     */
    @Test
    void refusesAShortBoneArrayInsteadOfLeavingStaleMatrices() {
        SkinPalette palette = new SkinPalette(mesh("root", "hand"));
        assertThrows(IllegalArgumentException.class,
                () -> palette.update(new Matrix4f[]{new Matrix4f()}));
    }

    /** An unbound bone is identity, supplied by the renderer — the palette does not guess. */
    @Test
    void everyEntryIsRewrittenEveryUpdate() {
        SkinPalette palette = new SkinPalette(mesh("root", "hand"));
        palette.matrix(0).translate(5f, 0f, 0f);   // whatever a previous frame left behind
        palette.update(new Matrix4f[]{new Matrix4f(), new Matrix4f()});

        assertTrue(new Matrix4f().equals(palette.matrix(0), 1e-5f), "" + palette.matrix(0));
    }

    // ---- fixtures ----

    private static Mesh mesh(String... skinJoints) {
        Matrix4f[] inverseBind = new Matrix4f[skinJoints.length];
        for (int i = 0; i < inverseBind.length; i++) {
            inverseBind[i] = new Matrix4f().translate(0f, i, 0f);
        }
        SubMesh submesh = new SubMesh(0, new float[3], new float[]{0, 1, 0}, new float[2],
                null, null, null, new int[0]);
        return new Mesh("m", skinJoints, inverseBind, new SubMesh[]{submesh});
    }
}
