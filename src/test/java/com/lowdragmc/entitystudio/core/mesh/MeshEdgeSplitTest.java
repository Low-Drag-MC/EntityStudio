package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Long faces cut for a shader pack's shadows (doc 37 §9): every edge short enough, the surface and its winding kept,
 * no crack opened, every vertex attribute carried to the new vertices.
 */
class MeshEdgeSplitTest {

    private static final float EPS = 1e-4f;

    /** A flat {@code w x d} quad on y = 0 facing up, UV = position / size, colour red along x. */
    private static SubMesh quad(float w, float d) {
        float[] positions = {0, 0, 0, w, 0, 0, w, 0, d, 0, 0, d};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0};
        float[] uv0 = {0, 0, 1, 0, 1, 1, 0, 1};
        byte[] colors = {
            0, 0, 0, (byte) 255, (byte) 200, 0, 0, (byte) 255, (byte) 200, 0, 0, (byte) 255, 0, 0, 0, (byte) 255
        };
        // counter-clockwise seen from above
        int[] indices = {0, 2, 1, 0, 3, 2};
        return new SubMesh(0, positions, normals, uv0, colors, null, null, indices);
    }

    private static Mesh mesh(SubMesh... submeshes) {
        return new Mesh("test", new String[0], new Matrix4f[0], submeshes);
    }

    /** A closed {@code size} cube sharing its eight corners, outward winding: every edge has a twin. */
    private static SubMesh cube(float size) {
        float[] positions = new float[24];
        float[] normals = new float[24];
        for (int i = 0; i < 8; i++) {
            positions[i * 3] = (i & 1) * size;
            positions[i * 3 + 1] = ((i >> 1) & 1) * size;
            positions[i * 3 + 2] = ((i >> 2) & 1) * size;
            Vector3f n = new Vector3f((i & 1) - 0.5f, ((i >> 1) & 1) - 0.5f, ((i >> 2) & 1) - 0.5f).normalize();
            normals[i * 3] = n.x;
            normals[i * 3 + 1] = n.y;
            normals[i * 3 + 2] = n.z;
        }
        int[] indices = {
            0, 2, 1, 1, 2, 3, // z = 0
            4, 5, 6, 5, 7, 6, // z = size
            0, 1, 4, 1, 5, 4, // y = 0
            2, 6, 3, 3, 6, 7, // y = size
            0, 4, 2, 2, 4, 6, // x = 0
            1, 3, 5, 3, 7, 5 // x = size
        };
        return new SubMesh(0, positions, normals, new float[16], null, null, null, indices);
    }

    private static Vector3f at(SubMesh submesh, int vertex) {
        float[] p = submesh.positions();
        return new Vector3f(p[vertex * 3], p[vertex * 3 + 1], p[vertex * 3 + 2]);
    }

    /** The triangle's normal scaled by twice its area. */
    private static Vector3f cross(SubMesh submesh, int triangle) {
        int[] idx = submesh.indices();
        Vector3f a = at(submesh, idx[triangle * 3]);
        Vector3f b = at(submesh, idx[triangle * 3 + 1]);
        Vector3f c = at(submesh, idx[triangle * 3 + 2]);
        return new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
    }

    private static float area(SubMesh submesh) {
        float area = 0f;
        for (int t = 0; t < submesh.indices().length / 3; t++) {
            area += cross(submesh, t).length() * 0.5f;
        }
        return area;
    }

    @Test
    void aMeshWithNoLongEdgeIsHandedBackAsItIs() {
        Mesh mesh = mesh(quad(1f, 1f));
        assertSame(mesh, MeshEdgeSplit.split(mesh, 2f, Long.MAX_VALUE));
        for (float none : new float[] {0f, -1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertSame(mesh, MeshEdgeSplit.split(mesh, none, Long.MAX_VALUE), none + " cuts nothing");
        }
    }

    @Test
    void theMeshKeepsItsNameAndJointTable() {
        Matrix4f bind = new Matrix4f().translate(1f, 2f, 3f);
        float[] positions = {0, 0, 0, 4, 0, 0, 2, 0, 1};
        SubMesh source = new SubMesh(
                0,
                positions,
                new float[9],
                new float[6],
                null,
                new byte[12],
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                new int[] {0, 2, 1});
        Mesh skinned = new Mesh("body", new String[] {"root"}, new Matrix4f[] {bind}, new SubMesh[] {source});
        Mesh cut = MeshEdgeSplit.split(skinned, 3f, Long.MAX_VALUE);
        assertNotSame(skinned, cut);
        assertEquals("body", cut.name());
        assertEquals(1, cut.skinJointCount());
        assertEquals("root", cut.skinJointName(0));
        assertEquals(bind, cut.inverseBind(0));
    }

    @Test
    void aTriangleWithARepeatedCornerIsCutWithoutRunningAway() {
        float[] positions = {0, 0, 0, 8, 0, 0, 0, 0, 1};
        SubMesh source =
                new SubMesh(0, positions, new float[9], new float[6], null, null, null, new int[] {0, 0, 1, 0, 2, 1});
        Mesh cut = MeshEdgeSplit.split(mesh(source), 1f, 10_000);
        assertNotNull(cut);
        assertTrue(MeshEdgeSplit.longestEdge(cut) <= 1f + EPS);
    }

    @Test
    void endsFacingApartGiveTheMiddleOneOfTheirNormals() {
        // a crease folded flat: the two ends' normals cancel
        float[] positions = {0, 0, 0, 4, 0, 0, 2, 0, 1};
        float[] normals = {0, 1, 0, 0, -1, 0, 0, 1, 0};
        SubMesh source = new SubMesh(0, positions, normals, new float[6], null, null, null, new int[] {0, 2, 1});
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 3f, Long.MAX_VALUE).submesh(0);
        assertEquals(4, cut.vertexCount());
        Vector3f middle = new Vector3f(cut.normals()[9], cut.normals()[10], cut.normals()[11]);
        assertEquals(1f, middle.length(), EPS, "not a unit normal: " + middle);
        assertEquals(1f, Math.abs(middle.y), EPS);
    }

    @Test
    void everyEdgeComesOutNoLongerThanAsked() {
        Mesh mesh = mesh(quad(10f, 6f));
        Mesh cut = MeshEdgeSplit.split(mesh, 2f, Long.MAX_VALUE);
        assertNotNull(cut);
        assertNotSame(mesh, cut);
        assertTrue(MeshEdgeSplit.longestEdge(cut) <= 2f + EPS, "longest " + MeshEdgeSplit.longestEdge(cut));
        assertTrue(
                MeshEdgeSplit.longestEdge(cut) > 1f, "halved past the size asked: " + MeshEdgeSplit.longestEdge(cut));
    }

    @Test
    void theSurfaceAndItsWindingAreKept() {
        SubMesh source = quad(10f, 6f);
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 1.5f, Long.MAX_VALUE).submesh(0);
        assertEquals(area(source), area(cut), 1e-3f);
        Vector3f up = cross(source, 0).normalize();
        for (int t = 0; t < cut.indices().length / 3; t++) {
            Vector3f n = cross(cut, t);
            assertTrue(n.length() > 1e-6f, "triangle " + t + " is degenerate");
            assertTrue(n.normalize().dot(up) > 0.999f, "triangle " + t + " turned over");
        }
    }

    @Test
    void theOriginalVerticesKeepTheirIndicesAndValues() {
        SubMesh source = quad(10f, 6f);
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 2f, Long.MAX_VALUE).submesh(0);
        for (int i = 0; i < source.positions().length; i++) {
            assertEquals(source.positions()[i], cut.positions()[i]);
        }
        for (int i = 0; i < source.uv0().length; i++) {
            assertEquals(source.uv0()[i], cut.uv0()[i]);
        }
        for (int i = 0; i < source.normals().length; i++) {
            assertEquals(source.normals()[i], cut.normals()[i]);
        }
        for (int i = 0; i < source.colors().length; i++) {
            assertEquals(source.colors()[i], cut.colors()[i]);
        }
        assertEquals(0, cut.materialSlot());
    }

    @Test
    void aClosedMeshStaysClosed() {
        SubMesh cut = MeshEdgeSplit.split(mesh(cube(8f)), 1f, Long.MAX_VALUE).submesh(0);
        // every directed edge meets its twin exactly once: no crack, no vertex standing on another's edge
        Map<Long, Integer> directed = new HashMap<>();
        int[] idx = cut.indices();
        for (int t = 0; t < idx.length; t += 3) {
            for (int e = 0; e < 3; e++) {
                long key = ((long) idx[t + e] << 32) | idx[t + (e + 1) % 3];
                directed.merge(key, 1, Integer::sum);
            }
        }
        for (Map.Entry<Long, Integer> edge : directed.entrySet()) {
            assertEquals(1, edge.getValue(), "an edge drawn twice the same way");
            long twin = (edge.getKey() << 32) | (edge.getKey() >>> 32);
            assertEquals(1, directed.getOrDefault(twin, 0), "an edge with no twin: a crack");
        }
        assertTrue(MeshEdgeSplit.longestEdge(mesh(cut)) <= 1f + EPS);
        // Euler characteristic of a sphere
        Set<Long> undirected = new HashSet<>();
        for (long key : directed.keySet()) {
            long a = key >>> 32, b = key & 0xFFFFFFFFL;
            undirected.add(Math.min(a, b) << 32 | Math.max(a, b));
        }
        assertEquals(2, cut.vertexCount() - undirected.size() + idx.length / 3);
    }

    @Test
    void aSeamCutOnBothSidesLandsOnTheSamePoints() {
        // two triangles on one plane sharing an edge by position but not by vertex, as a UV seam does
        float[] positions = {0, 0, 0, 9, 0, 0, 0, 0, 9, 9, 0, 0, 9, 0, 9, 0, 0, 9};
        float[] normals = new float[18];
        for (int i = 0; i < 6; i++) {
            normals[i * 3 + 1] = 1f;
        }
        SubMesh source =
                new SubMesh(0, positions, normals, new float[12], null, null, null, new int[] {0, 2, 1, 3, 5, 4});
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 1f, Long.MAX_VALUE).submesh(0);
        Set<String> onSeamA = new HashSet<>(), onSeamB = new HashSet<>();
        int[] idx = cut.indices();
        for (int t = 0; t < idx.length; t += 3) {
            Vector3f centroid = at(cut, idx[t])
                    .add(at(cut, idx[t + 1]))
                    .add(at(cut, idx[t + 2]))
                    .div(3f);
            boolean firstSide = centroid.x + centroid.z < 9f;
            for (int e = 0; e < 3; e++) {
                Vector3f p = at(cut, idx[t + e]);
                // the seam runs from (9,0,0) to (0,0,9): x + z = 9
                if (Math.abs(p.x + p.z - 9f) < 1e-4f) {
                    (firstSide ? onSeamA : onSeamB).add(p.x + "," + p.z);
                }
            }
        }
        assertFalse(onSeamA.isEmpty());
        assertEquals(onSeamA, onSeamB, "the two sides cut the seam at different points: a crack");
    }

    @Test
    void aSeamIsCutAlikeFromSidesShapedApartAndNumberedTheOtherWay() {
        // side A as above; side B lists the seam's ends the other way round and reaches far off, so its own long
        // edges are cut first and the seam reaches its turn in pieces cut in another order
        float[] positions = {0, 0, 0, 9, 0, 0, 0, 0, 9, 0, 0, 9, 9, 0, 0, 20, 0, 20};
        float[] normals = new float[18];
        for (int i = 0; i < 6; i++) {
            normals[i * 3 + 1] = 1f;
        }
        SubMesh source =
                new SubMesh(0, positions, normals, new float[12], null, null, null, new int[] {0, 2, 1, 3, 5, 4});
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 1f, Long.MAX_VALUE).submesh(0);
        Set<String> onSeamA = new HashSet<>(), onSeamB = new HashSet<>();
        int[] idx = cut.indices();
        for (int t = 0; t < idx.length; t += 3) {
            Vector3f centroid = at(cut, idx[t])
                    .add(at(cut, idx[t + 1]))
                    .add(at(cut, idx[t + 2]))
                    .div(3f);
            boolean firstSide = centroid.x + centroid.z < 9f;
            for (int e = 0; e < 3; e++) {
                Vector3f p = at(cut, idx[t + e]);
                if (p.x + p.z == 9f) {
                    (firstSide ? onSeamA : onSeamB).add(Float.floatToIntBits(p.x) + "," + Float.floatToIntBits(p.z));
                }
            }
        }
        // 12.7 long, halved down to no more than 1: 16 pieces, 17 points
        assertEquals(17, onSeamA.size());
        assertEquals(onSeamA, onSeamB, "the two sides cut the seam at different points: a crack");
    }

    @Test
    void uvNormalAndColourAreTheMeansOfTheEdge() {
        SubMesh source = quad(8f, 4f);
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 1f, Long.MAX_VALUE).submesh(0);
        for (int v = 0; v < cut.vertexCount(); v++) {
            Vector3f p = at(cut, v);
            // a flat quad: UV is the position over the size, and stays so
            assertEquals(p.x / 8f, cut.uv0()[v * 2], EPS);
            assertEquals(p.z / 4f, cut.uv0()[v * 2 + 1], EPS);
            assertEquals(0f, cut.normals()[v * 3], EPS);
            assertEquals(1f, cut.normals()[v * 3 + 1], EPS);
            // red runs 0 to 200 along x, rounded at every halving
            int red = cut.colors()[v * 4] & 0xFF;
            assertEquals(200f * p.x / 8f, red, 5f, "red at x = " + p.x);
            assertEquals(255, cut.colors()[v * 4 + 3] & 0xFF);
        }
    }

    @Test
    void skinWeightsAreBlendedAndTheHeaviestFourKept() {
        // only the 0-1 edge is longer than 3
        float[] positions = {0, 0, 0, 4, 0, 0, 2, 0, 1};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0};
        // vertex 0 on joints 1-4, vertex 1 on joints 5-8, vertex 2 wholly on joint 1
        byte[] joints = {1, 2, 3, 4, 5, 6, 7, 8, 1, 0, 0, 0};
        float[] weights = {0.4f, 0.3f, 0.2f, 0.1f, 0.7f, 0.1f, 0.1f, 0.1f, 1f, 0f, 0f, 0f};
        SubMesh source = new SubMesh(0, positions, normals, new float[6], null, joints, weights, new int[] {0, 2, 1});
        Mesh skinned = new Mesh(
                "skinned",
                new String[] {"j0", "j1", "j2", "j3", "j4", "j5", "j6", "j7", "j8"},
                new Matrix4f[] {
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f(),
                    new Matrix4f()
                },
                new SubMesh[] {source});
        Mesh cutMesh = MeshEdgeSplit.split(skinned, 3f, Long.MAX_VALUE);
        assertEquals(9, cutMesh.skinJointCount(), "the joint table is the mesh's own");
        SubMesh cut = cutMesh.submesh(0);
        // the one new vertex, halfway along the 0-1 edge
        assertEquals(4, cut.vertexCount());
        int m = 3;
        assertEquals(2f, cut.positions()[m * 3], EPS);
        float sum = 0f;
        Map<Integer, Float> byJoint = new HashMap<>();
        for (int k = 0; k < 4; k++) {
            sum += cut.weights()[m * 4 + k];
            byJoint.put(cut.joints()[m * 4 + k] & 0xFF, cut.weights()[m * 4 + k]);
        }
        assertEquals(1f, sum, EPS, "the total kept");
        // halved: 5 at 0.35, 1 at 0.2, 2 at 0.15, 3 at 0.1; the four at 0.05 dropped
        assertEquals(Set.of(5, 1, 2, 3), byJoint.keySet());
        assertTrue(byJoint.get(5) > byJoint.get(1) && byJoint.get(1) > byJoint.get(2));
        for (int i = 0; i < joints.length; i++) {
            assertEquals(joints[i], cut.joints()[i], "an original vertex's joints changed");
            assertEquals(weights[i], cut.weights()[i], "an original vertex's weights changed");
        }
    }

    @Test
    void aJointOnBothEndsIsOneJointInTheMiddle() {
        // only the 0-1 edge is longer than 3
        float[] positions = {0, 0, 0, 4, 0, 0, 2, 0, 1};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0};
        // both ends lean on joint 2, through different slots
        byte[] joints = {1, 2, 0, 0, 3, 2, 0, 0, 2, 0, 0, 0};
        float[] weights = {0.5f, 0.5f, 0f, 0f, 0.4f, 0.6f, 0f, 0f, 1f, 0f, 0f, 0f};
        SubMesh source = new SubMesh(0, positions, normals, new float[6], null, joints, weights, new int[] {0, 2, 1});
        Mesh skinned = new Mesh(
                "skinned",
                new String[] {"j0", "j1", "j2", "j3"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f(), new Matrix4f(), new Matrix4f()},
                new SubMesh[] {source});
        SubMesh cut = MeshEdgeSplit.split(skinned, 3f, Long.MAX_VALUE).submesh(0);
        assertEquals(4, cut.vertexCount());
        int m = 3;
        Map<Integer, Float> byJoint = new HashMap<>();
        for (int k = 0; k < 4; k++) {
            if (cut.weights()[m * 4 + k] > 0f) {
                assertNull(
                        byJoint.put(cut.joints()[m * 4 + k] & 0xFF, cut.weights()[m * 4 + k]), "a joint listed twice");
            }
        }
        assertEquals(Set.of(1, 2, 3), byJoint.keySet());
        assertEquals(0.55f, byJoint.get(2), EPS);
        assertEquals(0.25f, byJoint.get(1), EPS);
        assertEquals(0.2f, byJoint.get(3), EPS);
        // heaviest first
        assertEquals(2, cut.joints()[m * 4] & 0xFF);
    }

    @Test
    void morphTargetsAreCarriedToTheNewVertices() {
        // only the 0-1 edge is longer than 3
        float[] positions = {0, 0, 0, 4, 0, 0, 2, 0, 1};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0};
        // moves vertex 0 up by 1, and tips its normal
        MorphTarget raise = new MorphTarget("raise", new int[] {0}, new float[] {0, 1, 0}, new float[] {0.2f, 0, 0});
        // moves vertex 2 only, nowhere near the edge that is cut
        MorphTarget far = new MorphTarget("far", new int[] {2}, new float[] {0, 0, 1}, null);
        // moves vertex 1, with no normals
        MorphTarget push = new MorphTarget("push", new int[] {1}, new float[] {2, 0, 0}, null);
        SubMesh source = new SubMesh(
                0, positions, normals, new float[6], null, null, null, new int[] {0, 2, 1}, new MorphTarget[] {
                    raise, far, push
                });
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 3f, Long.MAX_VALUE).submesh(0);
        assertEquals(3, cut.morphTargetCount());
        assertEquals("raise", cut.morphTarget(0).name());
        assertEquals("far", cut.morphTarget(1).name());
        assertArrayEquals(new int[] {1, 3}, cut.morphTarget(2).vertices());
        assertEquals(1f, cut.morphTarget(2).positionDeltas()[3], EPS);
        assertNull(cut.morphTarget(2).normalDeltas());
        MorphTarget carried = cut.morphTarget(0);
        assertArrayEquals(new int[] {0, 3}, carried.vertices());
        assertEquals(0.5f, carried.positionDeltas()[4], EPS);
        assertEquals(0.1f, carried.normalDeltas()[3], EPS);
        // the far shape does not reach the new vertex: both ends of its edge are still
        assertArrayEquals(new int[] {2}, cut.morphTarget(1).vertices());
        assertNull(cut.morphTarget(1).normalDeltas());
    }

    @Test
    void aMorphTargetReachesVerticesCutFromCutEdges() {
        // a shape that lifts the surface in step with x, absent at x = 0: cut many times over, every new vertex,
        // the middles of middles too, is lifted by the same rule
        SubMesh flat = quad(8f, 8f);
        MorphTarget slope = new MorphTarget(
                "slope", new int[] {1, 2}, new float[] {0, 1, 0, 0, 1, 0}, new float[] {0.5f, 0, 0, 0.5f, 0, 0});
        SubMesh source = new SubMesh(
                0,
                flat.positions(),
                flat.normals(),
                flat.uv0(),
                flat.colors(),
                null,
                null,
                flat.indices(),
                new MorphTarget[] {slope});
        SubMesh cut = MeshEdgeSplit.split(mesh(source), 1f, Long.MAX_VALUE).submesh(0);
        MorphTarget carried = cut.morphTarget(0);
        float[] lift = new float[cut.vertexCount()];
        float[] tip = new float[cut.vertexCount()];
        int[] moved = carried.vertices();
        for (int i = 0; i < moved.length; i++) {
            lift[moved[i]] = carried.positionDeltas()[i * 3 + 1];
            tip[moved[i]] = carried.normalDeltas()[i * 3];
        }
        int halfway = 0;
        for (int v = 0; v < cut.vertexCount(); v++) {
            float x = at(cut, v).x;
            assertEquals(x / 8f, lift[v], EPS, "lift at x = " + x);
            assertEquals(x / 16f, tip[v], EPS, "normal at x = " + x);
            if (x > 0f && x < 8f) {
                halfway++;
            }
        }
        assertTrue(halfway > 20, "cut only " + halfway + " times inside");
        // nothing listed that the shape does not move
        for (int v : moved) {
            assertTrue(at(cut, v).x > 0f, "vertex " + v + " at x = 0 listed");
        }
    }

    @Test
    void aCutPastTheTriangleLimitIsRefused() {
        Mesh mesh = mesh(quad(64f, 64f));
        assertNull(MeshEdgeSplit.split(mesh, 1f, 1000));
        Mesh cut = MeshEdgeSplit.split(mesh, 1f, 100_000);
        assertNotNull(cut);
        assertTrue(MeshEdgeSplit.triangleCount(cut) <= 100_000);
    }

    @Test
    void theEstimateRefusedOnNeverExceedsTheCut() {
        Mesh[] meshes = {mesh(quad(10f, 6f)), mesh(cube(8f)), mesh(quad(64f, 1f)), mesh(quad(3f, 3f), quad(9f, 2f))};
        for (Mesh mesh : meshes) {
            for (float edge : new float[] {0.25f, 1f, 1.5f, 4f, 100f}) {
                long least = MeshEdgeSplit.leastTriangles(mesh, edge);
                int made = MeshEdgeSplit.triangleCount(MeshEdgeSplit.split(mesh, edge, Long.MAX_VALUE));
                assertTrue(least <= made, least + " > " + made + " at " + edge);
                assertTrue(least >= MeshEdgeSplit.triangleCount(mesh));
            }
        }
        // far past any budget: the estimate alone says so
        assertTrue(MeshEdgeSplit.leastTriangles(mesh(quad(1e5f, 1e5f)), 0.01f) > Integer.MAX_VALUE);
        assertNull(MeshEdgeSplit.split(mesh(quad(1e5f, 1e5f)), 0.01f, 2_000_000));
    }

    @Test
    void theTriangleLimitIsForTheWholeMesh() {
        Mesh two = mesh(quad(8f, 8f), quad(8f, 8f));
        Mesh one = MeshEdgeSplit.split(mesh(quad(8f, 8f)), 1f, Long.MAX_VALUE);
        int each = MeshEdgeSplit.triangleCount(one);
        assertNull(MeshEdgeSplit.split(two, 1f, 2L * each - 1), "each fits alone, both do not");
        assertEquals(2 * each, MeshEdgeSplit.triangleCount(MeshEdgeSplit.split(two, 1f, 2L * each)));
        assertNull(MeshEdgeSplit.split(two, 1f, 3), "fewer than the mesh has already");
    }

    @Test
    void aPositionThatIsNotANumberIsLeftAlone() {
        float[] positions = {0, 0, 0, Float.NaN, 0, 0, 0, 0, 1, Float.POSITIVE_INFINITY, 0, 0};
        float[] normals = new float[12];
        SubMesh source =
                new SubMesh(0, positions, normals, new float[8], null, null, null, new int[] {0, 2, 1, 0, 2, 3});
        Mesh cut = MeshEdgeSplit.split(mesh(source), 0.25f, 10_000);
        assertNotNull(cut, "ran away instead of leaving them");
        // the finite edge from 0 to 2 is still cut
        assertTrue(MeshEdgeSplit.triangleCount(cut) > 2);
    }

    @Test
    void submeshesKeepTheirSlotsAndAShortOneIsShared() {
        SubMesh small = new SubMesh(
                3, new float[] {0, 0, 0, 1, 0, 0, 0, 0, 1}, new float[9], new float[6], null, null, null, new int[] {
                    0, 2, 1
                });
        SubMesh large = quad(6f, 6f);
        Mesh cut = MeshEdgeSplit.split(mesh(small, large), 2f, Long.MAX_VALUE);
        assertSame(small, cut.submesh(0));
        assertEquals(3, cut.submesh(0).materialSlot());
        assertNotSame(large, cut.submesh(1));
    }
}
