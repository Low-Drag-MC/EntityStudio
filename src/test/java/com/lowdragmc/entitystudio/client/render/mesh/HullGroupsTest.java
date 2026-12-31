package com.lowdragmc.entitystudio.client.render.mesh;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** Which vertices a hull keeps together, as {@code es_hull.glsl} reads them. */
class HullGroupsTest {

    private static final float[] EAST = {1, 0, 0};
    private static final float[] UP = {0, 1, 0};
    private static final float[] SOUTH = {0, 0, 1};
    private static final float[] NORTH = {0, 0, -1};

    private static final float[][] FAR = {{100, 0, 0}, {0, 0, 100}};

    @Test
    void aCubesCornersAreEachTheThreeFacesThatMeetThere() {
        float[][] at = new float[24][];
        float[][] normals = new float[24][];
        int[] groups = box(1, at, normals);

        for (int v = 0; v < 24; v++) {
            Set<Integer> together = new TreeSet<>();
            for (int other = 0; other < 24; other++) {
                if (Arrays.equals(at[v], at[other])) {
                    together.add(other);
                }
            }
            assertEquals(3, together.size());
            assertEquals(together, members(groups, v), "vertex " + v);
        }
        assertEquals(24 + 8 * (1 + 3 * 2), groups.length, "a corner's three share one group");
    }

    @Test
    void ofABoxOfNoThicknessOnlyTheTwoSidesCount() {
        float[][] at = new float[24][];
        float[][] normals = new float[24][];
        int[] groups = box(0, at, normals);

        for (int v = 0; v < 24; v++) {
            boolean side = normals[v][2] != 0;
            assertEquals(side, groups[v] > 0, "vertex " + v + " of a face with an area counts, the others follow");
            Set<Integer> members = members(groups, v);
            assertEquals(2, members.size());
            for (int member : members) {
                assertArrayEquals(at[v], at[member]);
                assertTrue(normals[member][2] != 0, "vertex " + member);
            }
        }
    }

    @Test
    void aNormalThatOnlyATriangleWithNoAreaHasDoesNotCount() {
        // a strip seen from both sides, and along its upper edge a triangle with two corners in one place
        float[][] at = {
            {0, 0, 0}, {3, 0, 0}, {3, 1, 0}, {0, 1, 0},
            {0, 0, 0}, {3, 0, 0}, {3, 1, 0}, {0, 1, 0},
            {3, 1, 0}, {0, 1, 0}, {0, 1, 0}
        };
        float[][] normals = {SOUTH, SOUTH, SOUTH, SOUTH, NORTH, NORTH, NORTH, NORTH, UP, UP, UP};
        int[] both = groups(at, normals, 0, 1, 2, 2, 3, 0, 6, 5, 4, 4, 7, 6, 8, 9, 10);

        for (int v = 0; v < 8; v++) {
            assertEquals(Set.of(v % 4, v % 4 + 4), members(both, v), "vertex " + v);
            assertTrue(both[v] > 0);
        }
        assertEquals(-both[2], both[8], "it goes where the strip goes, or the triangle has an area then");
        assertEquals(-both[3], both[9]);
        assertEquals(-both[3], both[10]);

        int[] one = groups(at, normals, 0, 1, 2, 2, 3, 0, 8, 9, 10);
        assertArrayEquals(new int[4], Arrays.copyOf(one, 4), "the strip's own is the only one there");
        assertEquals(Set.of(2), members(one, 8));
        assertTrue(one[8] < 0);
    }

    @Test
    void threeCornersInALineAreNoTriangleEither() {
        float[][] at = {{0, 0, 0}, {0.1f, 0.2f, 0.3f}, {0.7f, 1.4f, 2.1f}, {0, 5, 0}, {0.1f, 0.2f, 0.3f}};
        float[][] normals = {UP, UP, UP, UP, EAST};

        assertEquals(Set.of(1), members(groups(at, normals, 0, 1, 3, 0, 4, 2), 4));
        assertEquals(Set.of(1, 4), members(groups(at, normals, 0, 1, 3, 0, 4, 3), 4), "a triangle: it counts");
    }

    @Test
    void aPlaceOnlyTrianglesWithNoAreaUseIsLeftAlone() {
        assertArrayEquals(new int[3], groups(points(3), new float[][] {UP, EAST, SOUTH}, 0, 1, 2));
    }

    @Test
    void aMembersNormalIsPackedAsTheGeometryStreamPacksIt() {
        int[] groups = HullGroups.of(mesh(submesh(points(2), new float[][] {{-1, 0, 0}, {0, 0.6f, -0.8f}})));

        int group = groups[0];
        assertArrayEquals(
                new int[] {2, 0, packed(-1, 0, 0), 1, packed(0, 0.6f, -0.8f)},
                sortedByVertex(Arrays.copyOfRange(groups, group, group + 5)));
    }

    @Test
    void aPlaceWithOneNormalHasNoGroup() {
        float[][] at = {{0, 0, 0}, {0, 0, 0}, {1, 0, 0}};

        assertArrayEquals(
                new int[3 + FAR.length],
                HullGroups.of(mesh(submesh(at, new float[][] {UP, UP, EAST}))),
                "a seam of the UVs, and a vertex by itself");
    }

    @Test
    void aNormalCountsOnceHoweverManyVerticesHaveIt() {
        int[] groups = HullGroups.of(mesh(submesh(points(4), new float[][] {UP, EAST, UP, UP})));

        assertEquals(2, groups[groups[0]]);
        for (int v = 1; v < 4; v++) {
            assertEquals(groups[0], groups[v], "every vertex there is pushed out by the group, vertex " + v);
        }
    }

    @Test
    void aVertexWithNoNormalFollowsTheOthersInItsPlace() {
        float[] none = {0, 0, 0};
        int[] groups = HullGroups.of(mesh(submesh(points(3), new float[][] {none, UP, EAST})));

        assertEquals(Set.of(1, 2), members(groups, 0));
        assertEquals(-groups[1], groups[0]);
        int[] alone = HullGroups.of(mesh(submesh(points(2), new float[][] {none, UP})));
        assertEquals(Set.of(1), members(alone, 0), "one is enough to follow");
        assertEquals(0, alone[1]);
    }

    @Test
    void theZerosOfBothSignsAreOnePlace() {
        float[][] at = {{0f, 1, 0f}, {-0f, 1, -0f}};

        assertEquals(Set.of(0, 1), members(HullGroups.of(mesh(submesh(at, new float[][] {UP, EAST}))), 0));
    }

    @Test
    void sectionsAreJoinedAndTheVerticesNumberedAsTheStreamsNumberThem() {
        int[] groups = HullGroups.of(mesh(
                submesh(new float[][] {{5, 5, 5}, {0, 0, 0}}, new float[][] {UP, UP}),
                submesh(new float[][] {{0, 0, 0}}, new float[][] {EAST})));

        int second = 2 + FAR.length;
        assertEquals(0, groups[0]);
        assertEquals(Set.of(1, second), members(groups, 1));
        assertEquals(groups[1], groups[second]);
    }

    @Test
    void cornersOnDifferentBonesAreApart() {
        int[] groups = HullGroups.of(skinned(
                new float[][] {UP, EAST, SOUTH},
                new byte[] {
                    0, 0, 0, 0,
                    1, 0, 0, 0,
                    1, 0, 0, 0
                },
                new float[] {
                    1, 0, 0, 0,
                    1, 0, 0, 0,
                    1, 0, 0, 0
                }));

        assertEquals(0, groups[0], "alone on its bone");
        assertEquals(Set.of(1, 2), members(groups, 1));
    }

    @Test
    void theSameBonesInAnotherOrderAreTheSame() {
        int[] groups = HullGroups.of(skinned(
                new float[][] {UP, EAST, SOUTH},
                new byte[] {
                    3, 7, 0, 0,
                    7, 3, 9, 9,
                    7, 3, 0, 0
                },
                new float[] {
                    0.25f, 0.75f, 0, 0,
                    0.75f, 0.25f, 0, 0,
                    0.25f, 0.75f, 0, 0
                }));

        assertEquals(Set.of(0, 1), members(groups, 0), "and a bone that holds nothing is not one of them");
        assertEquals(0, groups[2], "the weights the other way round are another place");
    }

    @Test
    void aFineTipIsHeldByNormalsFromAllRoundIt() {
        int sides = HullGroups.MOST * 4;
        float[][] normals = new float[sides][];
        for (int i = 0; i < sides; i++) {
            double angle = 2 * Math.PI * i / sides;
            normals[i] = new float[] {(float) Math.cos(angle) * 0.8f, 0.6f, (float) Math.sin(angle) * 0.8f};
        }
        int[] groups = HullGroups.of(mesh(submesh(points(sides), normals)));

        Set<Integer> members = members(groups, 0);
        assertEquals(HullGroups.MOST, members.size());
        float x = 0;
        float z = 0;
        for (int member : members) {
            x += normals[member][0];
            z += normals[member][2];
        }
        assertEquals(0, x / members.size(), 0.1f);
        assertEquals(0, z / members.size(), 0.1f);
    }

    @Test
    void aDeformedCopysGroupsAreTheMeshsWithItsOwnNormals() {
        int[] authored = HullGroups.of(mesh(submesh(
                new float[][] {{0, 0, 0}, {0, 0, 0}, {1, 1, 1}, {1, 1, 1}, {1, 1, 1}},
                new float[][] {UP, EAST, UP, EAST, SOUTH})));
        int[] kept = authored.clone();
        int[] normals = new int[5 + FAR.length];
        Arrays.setAll(normals, v -> 1000 + v);

        int[] deformed = HullGroups.withNormals(authored, normals);

        assertArrayEquals(kept, authored, "the mesh's own are shared");
        for (int v = 0; v < 5; v++) {
            int group = deformed[v];
            assertEquals(authored[v], group);
            assertEquals(v < 2 ? 2 : 3, deformed[group]);
            for (int i = 0; i < deformed[group]; i++) {
                int member = deformed[group + 1 + i * 2];
                assertEquals(authored[group + 1 + i * 2], member);
                assertEquals(1000 + member, deformed[group + 2 + i * 2], "vertex " + member);
            }
        }
    }

    @Test
    void theGroupsOfAMeshWithShapesAreWorkedOutOnce() {
        SubMesh plain = submesh(points(2), new float[][] {UP, EAST});
        Mesh mesh = mesh(new SubMesh(
                0,
                plain.positions(),
                plain.normals(),
                plain.uv0(),
                null,
                null,
                null,
                plain.indices(),
                new MorphTarget[] {new MorphTarget("shape", new int[] {0}, new float[] {0, 1, 0}, null)}));

        int[] groups = HullGroups.shared(mesh);
        assertArrayEquals(HullGroups.of(mesh), groups);
        assertSame(groups, HullGroups.shared(mesh));
        HullGroups.releaseAll();
        assertNotSame(groups, HullGroups.shared(mesh));

        Mesh once = mesh(plain);
        assertNotSame(HullGroups.shared(once), HullGroups.shared(once), "nothing reads them again: not kept");
    }

    private static Set<Integer> members(int[] groups, int vertex) {
        int group = Math.abs(groups[vertex]);
        assertTrue(group > 0, "vertex " + vertex + " has a group");
        Set<Integer> members = new TreeSet<>();
        for (int i = 0; i < groups[group]; i++) {
            members.add(groups[group + 1 + i * 2]);
        }
        return members;
    }

    private static int[] sortedByVertex(int[] pair) {
        return pair[1] < pair[3] ? pair : new int[] {pair[0], pair[3], pair[4], pair[1], pair[2]};
    }

    private static int packed(float x, float y, float z) {
        return MeshStreams.packNormal(x) & 0xFF
                | (MeshStreams.packNormal(y) & 0xFF) << 8
                | (MeshStreams.packNormal(z) & 0xFF) << 16;
    }

    /** The groups of a box one wide and high and so deep, each face with corners of its own; those written out. */
    private static int[] box(float depth, float[][] at, float[][] normals) {
        float[][] faces = {SOUTH, NORTH, EAST, {-1, 0, 0}, UP, {0, -1, 0}};
        int[] indices = new int[36];
        for (int f = 0; f < 6; f++) {
            float[] n = faces[f];
            for (int c = 0; c < 4; c++) {
                float a = c == 1 || c == 2 ? 0.5f : -0.5f;
                float b = c >= 2 ? 0.5f : -0.5f;
                float[] corner = n[0] != 0
                        ? new float[] {n[0] / 2, a, b}
                        : n[1] != 0 ? new float[] {a, n[1] / 2, b} : new float[] {a, b, n[2] / 2};
                corner[2] = corner[2] * depth + 0f;
                at[f * 4 + c] = corner;
                normals[f * 4 + c] = n;
            }
            int[] quad = {0, 1, 2, 2, 3, 0};
            for (int i = 0; i < 6; i++) {
                indices[f * 6 + i] = f * 4 + quad[i];
            }
        }
        return groups(at, normals, indices);
    }

    /** So many vertices in one place. */
    private static float[][] points(int count) {
        float[][] at = new float[count][];
        Arrays.fill(at, new float[] {1, 2, 3});
        return at;
    }

    /** Each of the vertices in a triangle with an area, its other two corners the {@link #FAR} ones after them. */
    private static SubMesh submesh(float[][] at, float[][] normals) {
        return submesh(at, normals, null, null);
    }

    private static Mesh skinned(float[][] normals, byte[] joints, float[] weights) {
        int vertices = normals.length + FAR.length;
        byte[] allJoints = Arrays.copyOf(joints, vertices * 4);
        float[] allWeights = Arrays.copyOf(weights, vertices * 4);
        for (int v = normals.length; v < vertices; v++) {
            allWeights[v * 4] = 1;
        }
        return mesh(submesh(points(normals.length), normals, allJoints, allWeights));
    }

    private static SubMesh submesh(float[][] at, float[][] normals, byte[] joints, float[] weights) {
        int count = at.length;
        float[][] allAt = Arrays.copyOf(at, count + FAR.length);
        float[][] allNormals = Arrays.copyOf(normals, count + FAR.length);
        int[] indices = new int[count * 3];
        for (int i = 0; i < FAR.length; i++) {
            allAt[count + i] = FAR[i];
            allNormals[count + i] = UP;
        }
        for (int v = 0; v < count; v++) {
            indices[v * 3] = v;
            indices[v * 3 + 1] = count;
            indices[v * 3 + 2] = count + 1;
        }
        return new SubMesh(
                0, flat(allAt), flat(allNormals), new float[allAt.length * 2], null, joints, weights, indices);
    }

    private static int[] groups(float[][] at, float[][] normals, int... indices) {
        return HullGroups.of(
                mesh(new SubMesh(0, flat(at), flat(normals), new float[at.length * 2], null, null, null, indices)));
    }

    private static Mesh mesh(SubMesh... submeshes) {
        String[] joints = new String[10];
        Matrix4f[] binds = new Matrix4f[joints.length];
        Arrays.setAll(joints, i -> "bone" + i);
        Arrays.setAll(binds, i -> new Matrix4f());
        return new Mesh("m", joints, binds, submeshes);
    }

    private static float[] flat(float[][] vectors) {
        float[] flat = new float[vectors.length * 3];
        for (int v = 0; v < vectors.length; v++) {
            System.arraycopy(vectors[v], 0, flat, v * 3, 3);
        }
        return flat;
    }
}
