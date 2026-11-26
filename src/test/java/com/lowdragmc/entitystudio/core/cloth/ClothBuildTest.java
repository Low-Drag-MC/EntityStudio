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

    /**
     * Embedding the simulated surface in itself puts every drawn vertex exactly back, position and normal: each on a
     * corner of a triangle round its own particle, one slot whether or not several are asked for.
     */
    @Test
    void embeddingAMeshInItselfReproducesIt() {
        for (boolean multiple : new boolean[] {false, true}) {
            SubMesh sheet = ClothFixtures.sheet(5, 6, 1, 1.2f, false, 0);
            Mesh mesh = ClothFixtures.mesh(sheet);
            ClothAsset asset = ClothFixtures.allFree(mesh, 1);
            asset.useMultipleInfluences = multiple;
            ClothBuild build = ClothBuild.of(asset, mesh, null);
            ClothRenderMapping mapping = build.renderMapping();
            assertEquals(1, mapping.influences());
            for (int v = 0; v < sheet.vertexCount(); v++) {
                int particle = build.renderToParticle()[v];
                int corner = -1;
                for (int k = 0; k < 3; k++) {
                    if (mapping.triangles()[3 * v + k] == particle) {
                        corner = k;
                    }
                }
                assertTrue(corner >= 0, "vertex " + v + " is on a triangle of its own particle");
                assertEquals(1f, mapping.positionBary()[4 * v + corner], 0f, "exactly on its corner");
                assertEquals(0f, mapping.positionBary()[4 * v + 3], 0f);
            }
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

    /**
     * Two islands of anchors on a 5 × 4 sheet a step of 0.3 apart — the left column's top two, the top row's right two —
     * and every free particle tied to the nearest anchor of each: along the surface over free particles only (the
     * lengths worked out here by relaxing the grid's own edges, not by the build's search), nearest first; or in a
     * straight line, left island first (UE sorts those only when it has to drop some).
     */
    @Test
    void tethersTieEachFreeParticleToItsNearestAnchors() {
        int columns = 5, rows = 4;
        float step = 0.3f;
        SubMesh sheet = ClothFixtures.sheet(columns, rows, step * (columns - 1), step * (rows - 1), false, 0);
        Mesh mesh = ClothFixtures.mesh(sheet);
        int count = columns * rows;
        int[][] islands = {{0, columns}, {3, 4}};
        boolean[] anchor = new boolean[count];
        for (int[] island : islands) {
            for (int a : island) {
                anchor[a] = true;
            }
        }
        double[][] alongSurface = new double[count][];
        for (int a = 0; a < count; a++) {
            if (anchor[a]) {
                alongSurface[a] = shortestOverFree(a, anchor, columns, rows, step);
            }
        }
        for (boolean geodesic : new boolean[] {true, false}) {
            ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
            float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
            for (int i = 0; i < maxDistance.length; i++) {
                maxDistance[i] = anchor[i] ? 0 : 1;
            }
            asset.config.useGeodesicTethers = geodesic;
            ClothBuild build = ClothBuild.of(asset, mesh, null);
            ClothTethers.Tethers tethers = build.tethers;
            int free = count - 4;
            assertEquals(2 * free, tethers.count(), "two islands, so two tethers a free particle");
            for (int slot = 0; slot < 2; slot++) {
                for (int k = 0; k < free; k++) {
                    int t = slot * free + k; // slot-major: every particle's first, then every particle's second
                    int node = tethers.end()[t];
                    int[] nearest = new int[2];
                    double[] length = new double[2];
                    for (int i = 0; i < 2; i++) {
                        length[i] = Double.MAX_VALUE;
                        for (int a : islands[i]) { // the lower particle wins a tie
                            double d = geodesic
                                    ? alongSurface[a][node]
                                    : step * Math.hypot(node / columns - a / columns, node % columns - a % columns);
                            if (d < length[i] - 1e-9) {
                                length[i] = d;
                                nearest[i] = a;
                            }
                        }
                    }
                    int island = geodesic && length[1] < length[0] ? 1 - slot : slot;
                    if (geodesic && Math.abs(length[0] - length[1]) < 1e-5) {
                        // as long as each other: either order is nearest first
                        island = tethers.start()[t] == nearest[1] ? 1 : 0;
                    }
                    String what = (geodesic ? "geodesic" : "straight") + " slot " + slot + " of particle " + node;
                    assertEquals(nearest[island], tethers.start()[t], what);
                    assertEquals(length[island], tethers.length()[t], 1e-5, what);
                }
            }
        }
    }

    /**
     * From an anchor, the shortest way to every particle over free ones only, along the sheet's grid edges — across,
     * down, and the diagonal each square is split by (down and right) — by relaxing until nothing shortens.
     */
    private static double[] shortestOverFree(int from, boolean[] anchor, int columns, int rows, float step) {
        int count = columns * rows;
        double[] distance = new double[count];
        java.util.Arrays.fill(distance, Double.MAX_VALUE);
        distance[from] = 0;
        int[][] moves = {{0, 1}, {0, -1}, {1, 0}, {-1, 0}, {1, 1}, {-1, -1}};
        for (boolean changed = true; changed; ) {
            changed = false;
            for (int node = 0; node < count; node++) {
                if (distance[node] == Double.MAX_VALUE || (anchor[node] && node != from)) {
                    continue;
                }
                for (int[] move : moves) {
                    int r = node / columns + move[0], c = node % columns + move[1];
                    if (r < 0 || r >= rows || c < 0 || c >= columns || anchor[r * columns + c]) {
                        continue;
                    }
                    double d = distance[node] + step * (move[0] != 0 && move[1] != 0 ? Math.sqrt(2) : 1);
                    if (d < distance[r * columns + c] - 1e-12) {
                        distance[r * columns + c] = d;
                        changed = true;
                    }
                }
            }
        }
        return distance;
    }

    // ---- surfaces drawn on both sides ----

    /**
     * A Blockbench cube of no depth, and a sheet drawn on both sides: the two layers weld onto one surface and are kept
     * once — facing one way rather than cancelling to the X fallback, with one sheet's area — and the back layer's
     * drawn vertices still face away from the front's as the surface bends.
     */
    @Test
    void aSurfaceDrawnOnBothSidesWeldsIntoOneLayer() {
        Mesh flatBox = ClothFixtures.mesh(ClothFixtures.blockbenchBox(0.3f, 0.5f, 0f));
        ClothBuild box = ClothBuild.of(ClothFixtures.allFree(flatBox, 1), flatBox, null);
        assertEquals(4, box.particleCount());
        assertEquals(6, box.triangles().length, "one pair of triangles, not the front and the back");
        assertEquals(5, box.edgeCount(), "four sides and a diagonal");
        for (int i = 0; i < 4; i++) {
            assertEquals(1f, Math.abs(box.normals()[3 * i + 2]), 1e-6f, "corner " + i + " faces along Z");
        }

        int columns = 4, rows = 5;
        SubMesh front = ClothFixtures.sheet(columns, rows, 1, 1, false, 0);
        SubMesh both = twoLayers(front);
        Mesh mesh = ClothFixtures.mesh(both);
        ClothBuild build = ClothBuild.of(ClothFixtures.allFree(mesh, 1), mesh, null);
        int count = columns * rows;
        assertEquals(count, build.particleCount());
        assertEquals(2 * 3 * (columns - 1) * (rows - 1), build.triangles().length);
        float area = 0;
        for (int i = 0; i < count; i++) {
            assertEquals(1f, build.normals()[3 * i + 2], 1e-6f, "particle " + i + " faces the front");
            area += build.areas[i];
        }
        assertEquals(1f, area, 1e-5f, "one sheet's area, so one sheet's mass");

        ClothRenderMapping mapping = build.renderMapping();
        float[] out = new float[6], twin = new float[6];
        float[] bent = build.positions().clone();
        for (int i = 0; i < count; i++) {
            bent[3 * i + 2] += 0.4f * bent[3 * i + 1] * bent[3 * i + 1] + 0.2f * bent[3 * i];
        }
        float[] bentNormals = new float[bent.length];
        ClothGeometry.averagedNormals(bent, build.triangles(), count, bentNormals);
        for (int v = 0; v < count; v++) {
            mapping.reconstruct(build.positions(), build.normals(), 1, v, out);
            mapping.reconstruct(build.positions(), build.normals(), 1, count + v, twin);
            assertEquals(1f, out[5], 1e-5f, "front vertex " + v + " at rest");
            assertEquals(-1f, twin[5], 1e-5f, "back vertex " + v + " at rest");
            mapping.reconstruct(bent, bentNormals, 1, v, out);
            mapping.reconstruct(bent, bentNormals, 1, count + v, twin);
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(out[axis], twin[axis], 1e-5f, "the two layers stay together at vertex " + v);
            }
            float dot = out[3] * twin[3] + out[4] * twin[4] + out[5] * twin[5];
            assertEquals(-1f, dot, 1e-4f, "bent, the back still faces away from the front at vertex " + v);
        }
    }

    /** A sheet followed by a copy of itself facing the other way: the back of a double-sided cape. */
    private static SubMesh twoLayers(SubMesh front) {
        int count = front.vertexCount();
        float[] positions = new float[6 * count], normals = new float[6 * count], uv = new float[4 * count];
        float[] weights = new float[8 * count];
        byte[] joints = new byte[8 * count];
        for (int layer = 0; layer < 2; layer++) {
            System.arraycopy(front.positions(), 0, positions, layer * 3 * count, 3 * count);
            System.arraycopy(front.uv0(), 0, uv, layer * 2 * count, 2 * count);
            System.arraycopy(front.weights(), 0, weights, layer * 4 * count, 4 * count);
            for (int i = 0; i < 3 * count; i++) {
                normals[layer * 3 * count + i] = layer == 0 ? front.normals()[i] : -front.normals()[i];
            }
        }
        int[] indices = front.indices();
        int[] doubled = new int[2 * indices.length];
        System.arraycopy(indices, 0, doubled, 0, indices.length);
        for (int t = 0; t < indices.length; t += 3) {
            // wound the other way, so it faces the back
            doubled[indices.length + t] = indices[t] + count;
            doubled[indices.length + t + 1] = indices[t + 2] + count;
            doubled[indices.length + t + 2] = indices[t + 1] + count;
        }
        return new SubMesh(0, positions, normals, uv, null, joints, weights, doubled);
    }

    // ---- drawn normals ----

    /**
     * A drawn normal is not the simulated surface's: smooth normals from an import leant off it, a Blockbench face's
     * against its welded corner's diagonal one. Kept in the frame of the triangle it is drawn on — the corner's two edges
     * and its normal — it turns with the surface as the cloth bends; one baked a whole unit out follows the far corners'
     * normals instead, which bending turns by more.
     */
    @Test
    void aDrawnNormalTurnsWithTheSurfaceAsItBends() {
        SubMesh sheet = ClothFixtures.sheet(3, 3, 1, 1, false, 0);
        float lean = (float) Math.toRadians(40);
        for (int v = 0; v < sheet.vertexCount(); v++) {
            sheet.normals()[3 * v] = (float) Math.sin(lean);
            sheet.normals()[3 * v + 2] = (float) Math.cos(lean);
        }
        Mesh sheetMesh = ClothFixtures.mesh(sheet);
        ClothBuild build = ClothBuild.of(ClothFixtures.allFree(sheetMesh, 1), sheetMesh, null);
        // the bottom row folded 60 degrees back about the middle one
        float[] folded = build.positions().clone();
        float fold = (float) Math.toRadians(60);
        for (int i = 0; i < build.particleCount(); i++) {
            float y = folded[3 * i + 1] + 0.5f, z = folded[3 * i + 2];
            if (y < -1e-6f) {
                folded[3 * i + 1] = -0.5f + y * (float) Math.cos(fold) - z * (float) Math.sin(fold);
                folded[3 * i + 2] = y * (float) Math.sin(fold) + z * (float) Math.cos(fold);
            }
        }
        assertNormalsTurnWithTheirTriangles("leant sheet", build, sheet, folded, 1.5f);

        SubMesh cube = ClothFixtures.blockbenchBox(0.5f, 0.5f, 0.5f);
        Mesh cubeMesh = ClothFixtures.mesh(cube);
        ClothBuild box = ClothBuild.of(ClothFixtures.allFree(cubeMesh, 1), cubeMesh, null);
        float[] pulled = box.positions().clone();
        for (int i = 0; i < box.particleCount(); i++) {
            if (pulled[3 * i] > 0 && pulled[3 * i + 1] > 0 && pulled[3 * i + 2] > 0) {
                pulled[3 * i] += 0.15f;
                pulled[3 * i + 1] += 0.1f;
                pulled[3 * i + 2] -= 0.1f;
            }
        }
        assertNormalsTurnWithTheirTriangles("box", box, cube, pulled, 2f);
    }

    /**
     * Each drawn normal written in the frame of its slot's triangle at rest — the two edges out of the vertex's corner
     * and that corner's normal — then rebuilt from the same three in the moved surface, against the mapping's.
     */
    private static void assertNormalsTurnWithTheirTriangles(
            String what, ClothBuild build, SubMesh drawn, float[] moved, float degrees) {
        float[] movedNormals = new float[moved.length];
        ClothGeometry.averagedNormals(moved, build.triangles(), build.particleCount(), movedNormals);
        ClothRenderMapping mapping = build.renderMapping();
        int[] toParticle = build.renderToParticle();
        float[] out = new float[6];
        float worst = 0;
        for (int v = 0; v < drawn.vertexCount(); v++) {
            int slot = v * mapping.influences();
            int p = toParticle[v];
            int[] triangle = {
                mapping.triangles()[3 * slot], mapping.triangles()[3 * slot + 1], mapping.triangles()[3 * slot + 2]
            };
            int corner = triangle[0] == p ? 0 : triangle[1] == p ? 1 : 2;
            assertEquals(p, triangle[corner], what + ": vertex " + v + " is drawn on a triangle of its own particle");
            int q = triangle[(corner + 1) % 3], r = triangle[(corner + 2) % 3];
            org.joml.Matrix3f rest = frame(build.positions(), build.normals(), p, q, r);
            Vector3f coefficients = rest.invert()
                    .transform(new Vector3f(
                            drawn.normals()[3 * v], drawn.normals()[3 * v + 1], drawn.normals()[3 * v + 2]));
            Vector3f expected =
                    frame(moved, movedNormals, p, q, r).transform(coefficients).normalize();
            mapping.reconstruct(moved, movedNormals, 1, v, out);
            float cos = Math.clamp(expected.dot(out[3], out[4], out[5]), -1f, 1f);
            worst = Math.max(worst, (float) Math.toDegrees(Math.acos(cos)));
        }
        assertTrue(worst < degrees, what + ": a drawn normal ended up " + worst + " degrees off its triangle's turn");
    }

    private static org.joml.Matrix3f frame(float[] positions, float[] normals, int p, int q, int r) {
        Vector3f at = new Vector3f(positions[3 * p], positions[3 * p + 1], positions[3 * p + 2]);
        return new org.joml.Matrix3f(
                new Vector3f(positions[3 * q], positions[3 * q + 1], positions[3 * q + 2]).sub(at),
                new Vector3f(positions[3 * r], positions[3 * r + 1], positions[3 * r + 2]).sub(at),
                new Vector3f(normals[3 * p], normals[3 * p + 1], normals[3 * p + 2]));
    }

    /**
     * A drawn submesh another one drives finds through the grid exactly the triangles trying every one finds — the
     * nearest five, in order, the lower one first in a tie — however the drawn points lie: on the surface, off it, and
     * out past its edge.
     */
    @Test
    void theGridFindsWhatTryingEveryTriangleFinds() {
        SubMesh coarse = ClothFixtures.sheet(7, 9, 1.2f, 1.6f, false, 0);
        java.util.Random random = new java.util.Random(3);
        for (int i = 0; i < coarse.vertexCount(); i++) {
            coarse.positions()[3 * i + 2] += 0.15f * (random.nextFloat() - 0.5f);
        }
        SubMesh fine = ClothFixtures.sheet(13, 17, 2.0f, 2.4f, false, 0);
        for (int i = 0; i < fine.vertexCount(); i++) {
            fine.positions()[3 * i + 1] += 0.3f;
            fine.positions()[3 * i + 2] += 0.6f * (random.nextFloat() - 0.5f);
        }
        Mesh mesh = ClothFixtures.mesh(fine, coarse);
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, 1);
        asset.masks.clear();
        asset.config.maxDistance.set(1, 1);
        asset.useMultipleInfluences = true;
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        ClothRenderMapping mapping = build.renderMapping();
        int[] simTriangles = build.triangles();
        int triangleCount = simTriangles.length / 3;
        double[] a = new double[3], b = new double[3], c = new double[3], p = new double[3], closest = new double[3];
        for (int v = 0; v < fine.vertexCount(); v++) {
            ClothGeometry.load(fine.positions(), v, p);
            double[] distance = new double[triangleCount];
            Integer[] order = new Integer[triangleCount];
            for (int t = 0; t < triangleCount; t++) {
                ClothGeometry.load(build.positions(), simTriangles[3 * t], a);
                ClothGeometry.load(build.positions(), simTriangles[3 * t + 1], b);
                ClothGeometry.load(build.positions(), simTriangles[3 * t + 2], c);
                ClothGeometry.closestPointOnTriangle(p, a, b, c, closest);
                distance[t] = ClothGeometry.distanceSquared(p, closest);
                order[t] = t;
            }
            java.util.Arrays.sort(order, (x, y) -> Double.compare(distance[x], distance[y]));
            for (int k = 0; k < ClothRenderMapping.MULTIPLE; k++) {
                int slot = v * ClothRenderMapping.MULTIPLE + k;
                int t = order[k];
                for (int corner = 0; corner < 3; corner++) {
                    assertEquals(
                            simTriangles[3 * t + corner],
                            mapping.triangles()[3 * slot + corner],
                            "vertex " + v + ", its " + k + "th nearest");
                }
            }
        }
    }

    /**
     * A cape of two sizes built both ways — drawn on its own surface, and drawing a finer sheet off it with five
     * triangles a vertex — makes a particle a vertex of the sheet, its two triangles a square, its top row pinned, and a
     * drawn vertex a slot each (on itself) or five (driving the finer one), every slot a triangle of the sheet's.
     */
    @Test
    void buildingACapeMakesWhatItIsDrawnFrom() {
        for (int size : new int[] {1, 4}) {
            int columns = 10 * size + 1, rows = 15 * size + 1;
            SubMesh sheet = ClothFixtures.sheet(columns, rows, 0.6f, 1.0f, false, 0);
            SubMesh drawn = ClothFixtures.sheet(columns * 2, rows * 2, 0.6f, 1.0f, false, 0.01f);
            Mesh same = ClothFixtures.mesh(sheet);
            Mesh driven = ClothFixtures.mesh(drawn, sheet);
            String what = columns + "x" + rows;

            ClothBuild itself = ClothBuild.of(ClothFixtures.pinnedFirstRow(same, columns), same, null);
            assertEquals(columns * rows, itself.particleCount, what + ": a particle a vertex");
            assertEquals(2 * (columns - 1) * (rows - 1), itself.triangles().length / 3, what + ": two a square");
            int pinned = 0;
            for (boolean kinematic : itself.kinematic) {
                pinned += kinematic ? 1 : 0;
            }
            assertEquals(columns, pinned, what + ": the top row pinned");
            assertEquals(columns * rows, itself.renderMapping().vertexCount(), what + ": every vertex drawn");
            assertEquals(1, itself.renderMapping().influences(), what + ": on itself, its own corner");

            ClothAsset other = ClothAsset.create("test:cloth", driven, 0, 1);
            other.useMultipleInfluences = true;
            ClothBuild byAnother = ClothBuild.of(other, driven, null);
            ClothRenderMapping mapping = byAnother.renderMapping();
            assertEquals(columns * rows, byAnother.particleCount, what + ": simulated on the sheet");
            assertEquals(4 * columns * rows, mapping.vertexCount(), what + ": every vertex of the finer one drawn");
            assertEquals(ClothRenderMapping.MULTIPLE, mapping.influences(), what + ": five triangles a vertex");
            int triangles = byAnother.triangles().length / 3;
            java.util.Set<Long> sheetTriangles = new java.util.HashSet<>();
            for (int t = 0; t < triangles; t++) {
                sheetTriangles.add(key(byAnother.triangles(), t));
            }
            int counted = 0;
            for (int slot = 0; slot < mapping.vertexCount() * mapping.influences(); slot++) {
                if (mapping.weights()[slot] > 0) {
                    counted++;
                    assertTrue(
                            sheetTriangles.contains(key(mapping.triangles(), slot)),
                            what + ": slot " + slot + " is a triangle of the sheet");
                }
            }
            assertTrue(counted >= mapping.vertexCount(), what + ": every vertex follows a triangle, " + counted);
        }
    }

    /** A triangle's three particles, in any order, as one number. */
    private static long key(int[] triangles, int t) {
        int a = triangles[3 * t], b = triangles[3 * t + 1], c = triangles[3 * t + 2];
        int low = Math.min(a, Math.min(b, c)), high = Math.max(a, Math.max(b, c));
        int middle = a + b + c - low - high;
        return ((long) low << 42) | ((long) middle << 21) | high;
    }

    // ---- several triangles a vertex ----

    /**
     * With several triangles a vertex, one whose three particles are all pinned still counts against the cloth's share
     * (UE divides by every slot): a drawn vertex deep in a pinned band stays mostly skinned rather than following, whole,
     * the one partly free triangle in reach.
     */
    @Test
    void aVertexInAPinnedBandStaysMostlySkinned() {
        SubMesh fine = ClothFixtures.sheet(9, 9, 1, 1, false, 0.02f);
        SubMesh coarse = ClothFixtures.sheet(3, 5, 1, 1, false, 0);
        Mesh mesh = ClothFixtures.mesh(fine, coarse);
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, 1);
        float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < maxDistance.length; i++) {
            maxDistance[i] = i < 6 ? 0 : 1; // the coarse sheet's top two rows
        }
        asset.useMultipleInfluences = true;
        asset.skinningKernelRadius = 0.5f;
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        ClothRenderMapping mapping = build.renderMapping();
        assertEquals(ClothRenderMapping.MULTIPLE, mapping.influences());
        float[] out = new float[6];
        float inBand = mapping.reconstruct(build.positions(), build.normals(), 1, 9 + 4, out);
        assertTrue(inBand < 0.3f, "the middle of the pinned band follows the cloth by " + inBand);
        float free = mapping.reconstruct(build.positions(), build.normals(), 1, 8 * 9 + 4, out);
        assertEquals(1f, free, 1e-6f, "the far edge, all of it free, is all cloth");
    }
}
