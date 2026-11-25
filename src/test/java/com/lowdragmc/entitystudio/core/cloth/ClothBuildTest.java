package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** What a cloth becomes on a mesh: the weld, the embedding of the drawn surface, staleness, the reference bone. */
class ClothBuildTest {

    /** A Blockbench box writes each face with its own four vertices: 24 vertices, 8 corners, 8 particles. */
    @Test
    void weldingABlockbenchBoxGivesEightParticles() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.blockbenchBox(0.3f, 0.5f, 0.05f));
        ClothBuild build = ClothBuild.of(ClothFixtures.allFree(mesh, 1), mesh, null);
        assertEquals(8, build.particleCount());
        assertEquals(36, build.triangles().length, "all twelve triangles survive");
        assertEquals(0, build.droppedTriangles());
        assertEquals(18, build.edgeCount(), "a box's edges: 12 sides and 6 face diagonals");
        int[] toParticle = build.renderToParticle();
        assertNotNull(toParticle);
        assertEquals(24, toParticle.length);
        for (int v = 0; v < 24; v++) {
            float[] positions = mesh.submesh(0).positions();
            assertEquals(positions[3 * v], build.positions()[3 * toParticle[v]], 0f);
        }
        // a welded corner's normal is the mean of its three faces': diagonal, pointing out
        for (int i = 0; i < 8; i++) {
            float[] p = build.positions(), n = build.normals();
            assertTrue(p[3 * i] * n[3 * i] + p[3 * i + 1] * n[3 * i + 1] + p[3 * i + 2] * n[3 * i + 2] > 0);
        }
    }

    /** Embedding the simulated surface in itself puts every drawn vertex exactly back, position and normal. */
    @Test
    void embeddingAMeshInItselfReproducesIt() {
        for (boolean multiple : new boolean[] {false, true}) {
            SubMesh sheet = ClothFixtures.sheet(5, 6, 1, 1.2f, false, 0);
            Mesh mesh = ClothFixtures.mesh(sheet);
            ClothAsset asset = ClothFixtures.allFree(mesh, 1);
            asset.useMultipleInfluences = multiple;
            ClothBuild build = ClothBuild.of(asset, mesh, null);
            ClothRenderMapping mapping = build.renderMapping();
            assertEquals(multiple ? 5 : 1, mapping.influences());
            float[] out = new float[6];
            for (int v = 0; v < sheet.vertexCount(); v++) {
                float cloth = mapping.reconstruct(build.positions(), build.normals(), 1, v, out);
                assertEquals(1f, cloth, 1e-6f, "all cloth");
                for (int axis = 0; axis < 3; axis++) {
                    assertEquals(sheet.positions()[3 * v + axis], out[axis], 1e-5f, "vertex " + v);
                    assertEquals(sheet.normals()[3 * v + axis], out[3 + axis], 1e-4f, "vertex " + v + " normal");
                }
            }
        }
    }

    /**
     * A coarse sheet driving a fine one a little in front of it: at rest the fine one is reproduced, offset and all;
     * moved rigidly, it moves rigidly with it; bent, it bends smoothly between the coarse sheet's points.
     */
    @Test
    void aCoarseSheetDrivesAFineOne() {
        SubMesh coarse = ClothFixtures.sheet(3, 3, 1, 1, false, 0);
        SubMesh fine = ClothFixtures.sheet(9, 9, 1, 1, false, 0.02f);
        Mesh mesh = ClothFixtures.mesh(fine, coarse);
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, 1);
        asset.masks.clear();
        asset.config.maxDistance.set(1, 1);
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        assertEquals(9, build.particleCount());
        assertNull(build.renderToParticle());
        ClothRenderMapping mapping = build.renderMapping();
        float[] out = new float[6];
        for (int v = 0; v < fine.vertexCount(); v++) {
            mapping.reconstruct(build.positions(), build.normals(), 1, v, out);
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(fine.positions()[3 * v + axis], out[axis], 1e-5f, "vertex " + v);
            }
        }

        // rigidly moved and turned
        Matrix4f rigid = new Matrix4f()
                .translation(3, -1, 2)
                .rotate(new Quaternionf().rotationAxis(0.8f, 0.3f, 1, 0.2f).normalize());
        float[] moved = new float[build.positions().length], movedNormals = new float[moved.length];
        Vector3f scratch = new Vector3f();
        for (int i = 0; i < build.particleCount(); i++) {
            rigid.transformPosition(
                    build.positions()[3 * i], build.positions()[3 * i + 1], build.positions()[3 * i + 2], scratch);
            put(moved, i, scratch);
            rigid.transformDirection(
                    build.normals()[3 * i], build.normals()[3 * i + 1], build.normals()[3 * i + 2], scratch);
            put(movedNormals, i, scratch);
        }
        for (int v = 0; v < fine.vertexCount(); v++) {
            mapping.reconstruct(moved, movedNormals, 1, v, out);
            rigid.transformPosition(
                    fine.positions()[3 * v], fine.positions()[3 * v + 1], fine.positions()[3 * v + 2], scratch);
            assertEquals(scratch.x, out[0], 1e-4f);
            assertEquals(scratch.y, out[1], 1e-4f);
            assertEquals(scratch.z, out[2], 1e-4f);
        }

        // the middle point pushed forward: the fine sheet bulges there and nowhere outside the coarse one's reach
        float[] bent = build.positions().clone();
        bent[3 * 4 + 2] += 0.3f;
        for (int v = 0; v < fine.vertexCount(); v++) {
            mapping.reconstruct(bent, build.normals(), 1, v, out);
            float z = out[2];
            assertTrue(z >= 0.02f - 1e-4f && z <= 0.32f + 1e-4f, "vertex " + v + " at z " + z);
        }
        mapping.reconstruct(bent, build.normals(), 1, 40, out); // the fine sheet's centre
        assertEquals(0.32f, out[2], 1e-4f);
    }

    /**
     * UE's static share: without smooth transitions a triangle with any free particle is all cloth; with them, a drawn
     * vertex is as skinned as its barycentric weight on pinned particles. The painted blend fades on top.
     */
    @Test
    void pinnedParticlesAndThePaintedBlendKeepVerticesSkinned() {
        SubMesh sheet = ClothFixtures.sheet(4, 4, 1, 1, false, 0);
        Mesh mesh = ClothFixtures.mesh(sheet);
        float[] out = new float[6];
        for (boolean smooth : new boolean[] {false, true}) {
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
            asset.smoothTransition = smooth;
            asset.skinBlend = new float[sheet.vertexCount()];
            asset.skinBlend[15] = 0.25f;
            ClothBuild build = ClothBuild.of(asset, mesh, null);
            ClothRenderMapping mapping = build.renderMapping();
            // vertex 1 is a pinned corner of a triangle whose third point is free
            assertEquals(smooth ? 0f : 1f, mapping.reconstruct(build.positions(), build.normals(), 1, 1, out), 1e-6f);
            assertEquals(1f, mapping.reconstruct(build.positions(), build.normals(), 1, 10, out), 1e-6f);
            assertEquals(0.75f, mapping.reconstruct(build.positions(), build.normals(), 1, 15, out), 1e-6f);
        }
    }

    /**
     * Paint follows the surface when the mesh is reimported with its vertices in another order: the asset notices, and
     * every value lands back where it was painted.
     */
    @Test
    void aReorderedMeshIsNoticedAndThePaintFollowsPositions() {
        SubMesh sheet = ClothFixtures.sheet(5, 5, 1, 1, false, 0);
        Mesh mesh = ClothFixtures.mesh(sheet);
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        float[] painted = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < painted.length; i++) {
            painted[i] = paint(build.positions(), i);
        }
        asset.skinBlend = new float[sheet.vertexCount()];
        for (int v = 0; v < sheet.vertexCount(); v++) {
            asset.skinBlend[v] = paint(sheet.positions(), v) * 0.5f;
        }
        assertFalse(asset.isStale(mesh));

        Mesh reordered = ClothFixtures.mesh(reversed(sheet));
        assertTrue(asset.isStale(reordered));
        assertEquals(0f, asset.remapTo(reordered), 1e-6f, "only the order changed");
        assertFalse(asset.isStale(reordered));
        ClothBuild rebuilt = ClothBuild.of(asset, reordered, null);
        float[] remapped = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        assertEquals(rebuilt.particleCount(), remapped.length);
        for (int i = 0; i < remapped.length; i++) {
            assertEquals(paint(rebuilt.positions(), i), remapped[i], 1e-6f);
        }
        float[] positions = reordered.submesh(0).positions();
        for (int v = 0; v < positions.length / 3; v++) {
            assertEquals(paint(positions, v) * 0.5f, asset.skinBlend[v], 1e-6f);
        }

        // moved: still stale until remapped, and the distance moved is reported
        Mesh shifted = ClothFixtures.mesh(ClothFixtures.sheet(5, 5, 1, 1, false, 0.1f));
        assertTrue(asset.isStale(shifted));
        assertEquals(0.1f, asset.remapTo(shifted), 1e-5f);
    }

    private static void put(float[] array, int i, Vector3f value) {
        array[3 * i] = value.x;
        array[3 * i + 1] = value.y;
        array[3 * i + 2] = value.z;
    }

    private static float paint(float[] positions, int i) {
        return Math.clamp(positions[3 * i] + 0.5f - positions[3 * i + 1] * 0.25f, 0f, 1f);
    }

    /** The same sheet with its vertex list backwards and its triangles renumbered to match. */
    private static SubMesh reversed(SubMesh sheet) {
        int count = sheet.vertexCount();
        float[] positions = new float[3 * count],
                normals = new float[3 * count],
                uv = new float[2 * count],
                weights = new float[4 * count];
        byte[] joints = new byte[4 * count];
        for (int v = 0; v < count; v++) {
            int from = count - 1 - v;
            System.arraycopy(sheet.positions(), 3 * from, positions, 3 * v, 3);
            System.arraycopy(sheet.normals(), 3 * from, normals, 3 * v, 3);
            System.arraycopy(sheet.uv0(), 2 * from, uv, 2 * v, 2);
            System.arraycopy(sheet.weights(), 4 * from, weights, 4 * v, 4);
        }
        int[] indices = sheet.indices().clone();
        for (int i = 0; i < indices.length; i++) {
            indices[i] = count - 1 - indices[i];
        }
        return new SubMesh(0, positions, normals, uv, null, joints, weights, indices);
    }

    /** UE's reference bone: the deepest bone every weighted bone hangs from. */
    @Test
    void theReferenceBoneIsTheDeepestCommonAncestorOfTheWeightedBones() {
        Joint[] joints = {
            new Joint("root", -1),
            new Joint("spine", 0),
            new Joint("chest", 1),
            new Joint("cape_l", 2),
            new Joint("cape_r", 2)
        };
        LocalPose bind = new LocalPose(joints.length);
        bind.identity();
        Skeleton skeleton = new Skeleton(joints, bind);
        SubMesh sheet = ClothFixtures.sheet(4, 4, 1, 1, false, 0);
        byte[] boneOf = sheet.joints();
        for (int v = 0; v < sheet.vertexCount(); v++) {
            boneOf[4 * v] = (byte) (v % 4 < 2 ? 1 : 2); // mesh joints: 0 chest, 1 cape_l, 2 cape_r
        }
        Mesh mesh = new Mesh(
                "cape",
                new String[] {"chest", "cape_l", "cape_r"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f(), new Matrix4f()},
                new SubMesh[] {sheet});
        ClothBuild build = ClothBuild.of(ClothAsset.create("test:cape", mesh, 0, -1), mesh, skeleton);
        assertEquals("chest", build.referenceBone());
        assertEquals(0, build.referenceJoint());

        for (int v = 0; v < sheet.vertexCount(); v++) {
            boneOf[4 * v] = 1; // all on cape_l
        }
        build = ClothBuild.of(ClothAsset.create("test:cape", mesh, 0, -1), mesh, skeleton);
        assertEquals("cape_l", build.referenceBone());
    }

    /** Geodesic tethers measure along the surface and never through an anchor; straight ones measure the air. */
    @Test
    void tethersTieEachFreeParticleToItsNearestAnchors() {
        SubMesh sheet = ClothFixtures.sheet(4, 5, 0.9f, 1.2f, false, 0);
        Mesh mesh = ClothFixtures.mesh(sheet);
        for (boolean geodesic : new boolean[] {true, false}) {
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
            asset.config.useGeodesicTethers = geodesic;
            ClothBuild build = ClothBuild.of(asset, mesh, null);
            ClothTethers.Tethers tethers = build.tethers;
            // one island (the pinned row), so one tether per free particle
            assertEquals(build.particleCount() - 4, tethers.count());
            for (int t = 0; t < tethers.count(); t++) {
                assertTrue(build.kinematic(tethers.start()[t]));
                assertFalse(build.kinematic(tethers.end()[t]));
                float straight = ClothFixtures.distance(
                        build.positions(), tethers.start()[t], build.positions(), tethers.end()[t]);
                if (geodesic) {
                    assertTrue(tethers.length()[t] >= straight - 1e-6f);
                } else {
                    assertEquals(straight, tethers.length()[t], 1e-6f);
                }
            }
        }
    }
}
