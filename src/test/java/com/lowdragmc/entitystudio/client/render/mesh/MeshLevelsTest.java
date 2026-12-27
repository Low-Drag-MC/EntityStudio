package com.lowdragmc.entitystudio.client.render.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** Which level a mesh is drawn at, by how many pixels a unit of it spans. */
class MeshLevelsTest {

    /** Levels off by a hundredth, a tenth and half a unit. */
    private static final Mesh MESH = new Mesh("m", new String[0], new Matrix4f[0], new SubMesh[] {
                new SubMesh(0, new float[9], new float[9], new float[6], null, null, null, new int[] {0, 1, 2})
            })
            .withLods(level(0.01f), level(0.1f), level(0.5f));

    private static MeshLod level(float error) {
        return new MeshLod(new int[][] {{0, 1, 2}}, error);
    }

    @Test
    void theCoarsestThatIsOffByNoMoreThanAPixel() {
        assertEquals(0, MeshLevels.pick(MESH, 1000), "ten pixels off at best");
        assertEquals(0, MeshLevels.pick(MESH, 101));
        assertEquals(1, MeshLevels.pick(MESH, 99));
        assertEquals(1, MeshLevels.pick(MESH, 11));
        assertEquals(2, MeshLevels.pick(MESH, 9));
        assertEquals(3, MeshLevels.pick(MESH, 1.9));
        assertEquals(3, MeshLevels.pick(MESH, 0));
    }

    /** A pose that is not a number says nothing about how small it is. */
    @Test
    void theMeshItselfWhereItIsNotKnown() {
        assertEquals(0, MeshLevels.pick(MESH, Double.NaN));
        assertEquals(0, MeshLevels.pick(MESH, Double.POSITIVE_INFINITY));
        assertEquals(0, MeshLevels.pick(MESH.withLods(), 0), "and where there are none");
        assertEquals(
                0,
                MeshLevels.pick(MESH.withLods(level(Float.POSITIVE_INFINITY)), 0),
                "nor a level of which it is not known how far it is off");
    }

    @Test
    void theLargestAxisAndTheLargestJointAreItsScale() {
        Matrix4f pose = new Matrix4f().translate(5, 5, 5).rotateY(1f).scale(1, 3, 2);
        assertEquals(3, MeshLevels.scaleOf(pose, null), 1e-5);
        SkinPalette palette = new SkinPalette(
                new Mesh("m", new String[] {"a", "b"}, new Matrix4f[] {new Matrix4f(), new Matrix4f()}, new SubMesh[] {
                    MESH.submesh(0)
                }));
        palette.matrix(0).scaling(0.5f);
        palette.matrix(1).scaling(1, 1, 4);
        assertEquals(12, MeshLevels.scaleOf(pose, palette), 1e-4);
    }
}
