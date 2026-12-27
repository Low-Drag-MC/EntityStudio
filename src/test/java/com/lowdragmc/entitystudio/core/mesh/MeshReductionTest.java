package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** A mesh's coarser levels (doc 99 §2.2): how many triangles, how far off, and what must not come apart. */
class MeshReductionTest {

    private interface Shape {
        /** Writes position, normal and texture coordinate at {@code s}, {@code t}, both 0 to 1. */
        void at(float s, float t, Vector3f position, Vector3f normal, float[] uv);
    }

    /** {@code nx} by {@code ny} squares over a shape, each vertex shared by the squares round it. */
    private static SubMesh sheet(int slot, int nx, int ny, float fromS, float toS, Shape shape, MorphTarget... morphs) {
        int count = (nx + 1) * (ny + 1);
        float[] positions = new float[count * 3], normals = new float[count * 3], uvs = new float[count * 2];
        Vector3f position = new Vector3f(), normal = new Vector3f();
        float[] uv = new float[2];
        for (int y = 0, v = 0; y <= ny; y++) {
            for (int x = 0; x <= nx; x++, v++) {
                shape.at(fromS + (toS - fromS) * x / nx, (float) y / ny, position, normal, uv);
                for (int axis = 0; axis < 3; axis++) {
                    positions[v * 3 + axis] = position.get(axis) + 0f; // one zero, not two
                    normals[v * 3 + axis] = normal.get(axis);
                }
                uvs[v * 2] = uv[0];
                uvs[v * 2 + 1] = uv[1];
            }
        }
        int[] indices = new int[nx * ny * 6];
        for (int y = 0, i = 0; y < ny; y++) {
            for (int x = 0; x < nx; x++) {
                int a = y * (nx + 1) + x, b = a + 1, c = a + nx + 1, d = c + 1;
                for (int index : new int[] {a, c, b, b, c, d}) {
                    indices[i++] = index;
                }
            }
        }
        return new SubMesh(slot, positions, normals, uvs, null, null, null, indices, morphs);
    }

    private static final Shape SPHERE = (s, t, position, normal, uv) -> {
        // the seam's two sides, and all of a pole, at exactly one place
        double around = (s == 1f ? 0 : s) * Math.PI * 2, down = t * Math.PI;
        float ring = t == 0f || t == 1f ? 0f : (float) Math.sin(down);
        normal.set(ring * (float) Math.cos(around), (float) Math.cos(down), ring * (float) Math.sin(around));
        position.set(normal);
        uv[0] = s;
        uv[1] = t;
    };

    private static final Shape FLAT = (s, t, position, normal, uv) -> {
        position.set(s * 4, 0, t * 2);
        normal.set(0, 1, 0);
        uv[0] = s;
        uv[1] = t;
    };

    private static final Shape WAVES = (s, t, position, normal, uv) -> {
        FLAT.at(s, t, position, normal, uv);
        position.y = 0.2f * (float) (Math.sin(s * 9) * Math.cos(t * 7));
    };

    private static Mesh mesh(SubMesh... submeshes) {
        return new Mesh("test", new String[0], new Matrix4f[0], submeshes);
    }

    private static Mesh level(Mesh mesh, MeshLod level) {
        return mesh.withLods(level).atLevel(1);
    }

    private static Vector3f at(SubMesh submesh, int vertex) {
        float[] positions = submesh.positions();
        return new Vector3f(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2]);
    }

    /** How long the edges are that only one triangle has, over all submeshes, by where their ends are. */
    private static double openEdges(Mesh mesh) {
        Map<List<Vector3f>, Integer> edges = new HashMap<>();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            int[] indices = mesh.submesh(s).indices();
            for (int i = 0; i < indices.length; i++) {
                Vector3f a = at(mesh.submesh(s), indices[i]);
                Vector3f b = at(mesh.submesh(s), indices[i % 3 == 2 ? i - 2 : i + 1]);
                if (!a.equals(b) && edges.merge(List.of(b, a), -1, Integer::sum) == 0) {
                    edges.remove(List.of(b, a));
                }
                if (!a.equals(b) && edges.merge(List.of(a, b), 1, Integer::sum) == 0) {
                    edges.remove(List.of(a, b));
                }
            }
        }
        double open = 0;
        for (List<Vector3f> edge : edges.keySet()) {
            open += edge.get(0).distance(edge.get(1)) / 2;
        }
        return open;
    }

    private static double area(Mesh mesh) {
        double area = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            int[] indices = mesh.submesh(s).indices();
            for (int i = 0; i < indices.length; i += 3) {
                Vector3f a = at(mesh.submesh(s), indices[i]);
                area += at(mesh.submesh(s), indices[i + 1])
                                .sub(a)
                                .cross(at(mesh.submesh(s), indices[i + 2]).sub(a))
                                .length()
                        / 2;
            }
        }
        return area;
    }

    /** How far the furthest vertex of {@code mesh} is from the surface of {@code level}, looked at one by one. */
    private static double furthest(Mesh mesh, Mesh level) {
        double furthest = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            for (int v = 0; v < mesh.submesh(s).vertexCount(); v++) {
                Vector3f point = at(mesh.submesh(s), v);
                double nearest = Double.MAX_VALUE;
                for (int l = 0; l < level.submeshCount(); l++) {
                    int[] indices = level.submesh(l).indices();
                    for (int i = 0; i < indices.length; i += 3) {
                        nearest = Math.min(
                                nearest,
                                distance(
                                        point,
                                        at(level.submesh(l), indices[i]),
                                        at(level.submesh(l), indices[i + 1]),
                                        at(level.submesh(l), indices[i + 2])));
                    }
                }
                furthest = Math.max(furthest, nearest);
            }
        }
        return furthest;
    }

    private static double distance(Vector3f p, Vector3f a, Vector3f b, Vector3f c) {
        Vector3f normal = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
        boolean inside = normal.length() > 0;
        Vector3f[] corners = {a, b, c};
        double nearest = Double.MAX_VALUE;
        for (int k = 0; k < 3; k++) {
            Vector3f from = corners[k], along = new Vector3f(corners[(k + 1) % 3]).sub(from);
            Vector3f to = new Vector3f(p).sub(from);
            inside &= new Vector3f(along).cross(to).dot(normal) >= 0;
            float share =
                    along.lengthSquared() == 0 ? 0 : Math.max(0, Math.min(1, to.dot(along) / along.lengthSquared()));
            nearest = Math.min(nearest, to.sub(along.mul(share)).length());
        }
        return inside ? Math.abs(new Vector3f(p).sub(a).dot(normal.normalize())) : nearest;
    }

    /** Each of half the triangles of the last or fewer, further and further off, and never by more than it says. */
    private static List<MeshLod> checked(Mesh mesh) {
        List<MeshLod> levels = MeshReduction.levels(mesh);
        int last = MeshEdgeSplit.triangleCount(mesh);
        float error = 0;
        for (MeshLod level : levels) {
            assertTrue(level.triangleCount() <= last * 0.8, level.triangleCount() + " of " + last);
            assertTrue(level.error() >= error, "a coarser one is no nearer");
            double really = furthest(mesh, level(mesh, level));
            assertTrue(really <= level.error() + 1e-4, "off by " + really + ", says " + level.error());
            last = level.triangleCount();
            error = level.error();
        }
        return levels;
    }

    @Test
    void aSphereIsHalvedThreeTimesAndStaysClosed() {
        Mesh sphere = mesh(sheet(0, 48, 24, 0, 1, SPHERE));
        assertEquals(0, openEdges(sphere), 1e-6);
        List<MeshLod> levels = checked(sphere);
        assertEquals(3, levels.size());
        int whole = MeshEdgeSplit.triangleCount(sphere);
        for (int i = 0; i < 3; i++) {
            assertTrue(levels.get(i).triangleCount() <= whole >> i + 1);
            assertTrue(levels.get(i).triangleCount() > (whole >> i + 1) * 0.8, "and no fewer than asked for");
            assertEquals(0, openEdges(level(sphere, levels.get(i))), 1e-6, "level " + (i + 1) + " has a hole");
        }
        assertTrue(
                levels.get(0).error() < 0.03, "half of them: " + levels.get(0).error());
        assertTrue(levels.get(2).error() < 0.12, "an eighth: " + levels.get(2).error());
    }

    @Test
    void whatIsFlatLosesItsTrianglesAndNothingElse() {
        // six sides of their own vertices: a hard-edged box
        SubMesh[] sides = new SubMesh[6];
        for (int i = 0; i < 6; i++) {
            Matrix4f turn = i < 4
                    ? new Matrix4f().rotateX((float) Math.PI / 2 * i)
                    : new Matrix4f().rotateZ((float) Math.PI / 2 * (i == 4 ? 1 : -1));
            sides[i] = sheet(0, 10, 10, 0, 1, (s, t, position, normal, uv) -> {
                turn.transformDirection(normal.set(0, 1, 0)).round();
                // two sides' edges at exactly one place
                turn.transformPosition(position.set(s * 2 - 1, 1, t * 2 - 1))
                        .mul(1000)
                        .round()
                        .div(1000);
                uv[0] = s;
                uv[1] = t;
            });
        }
        Mesh box = mesh(together(sides));
        assertEquals(0, openEdges(box), 1e-6);
        List<MeshLod> levels = checked(box);
        assertEquals(3, levels.size());
        for (MeshLod level : levels) {
            offByItsEdgesAlone(box, level);
            Mesh coarse = level(box, level);
            assertEquals(24, area(coarse), 1e-3);
            assertEquals(0, openEdges(coarse), 1e-6);
            SubMesh all = coarse.submesh(0);
            for (int i = 0; i < all.indices().length; i += 3) {
                Vector3f a = at(all, all.indices()[i]);
                Vector3f faces = at(all, all.indices()[i + 1])
                        .sub(a)
                        .cross(at(all, all.indices()[i + 2]).sub(a))
                        .normalize();
                for (int k = 0; k < 3; k++) {
                    int v = all.indices()[i + k] * 3;
                    float alike = faces.dot(all.normals()[v], all.normals()[v + 1], all.normals()[v + 2]);
                    assertEquals(1, Math.abs(alike), 1e-3, "lit as another side of the box");
                }
            }
        }
    }

    private static SubMesh together(SubMesh... parts) {
        int vertices = 0, corners = 0;
        for (SubMesh part : parts) {
            vertices += part.vertexCount();
            corners += part.indices().length;
        }
        float[] positions = new float[vertices * 3], normals = new float[vertices * 3], uvs = new float[vertices * 2];
        int[] indices = new int[corners];
        int v = 0, i = 0;
        for (SubMesh part : parts) {
            System.arraycopy(part.positions(), 0, positions, v * 3, part.positions().length);
            System.arraycopy(part.normals(), 0, normals, v * 3, part.normals().length);
            System.arraycopy(part.uv0(), 0, uvs, v * 2, part.uv0().length);
            for (int index : part.indices()) {
                indices[i++] = v + index;
            }
            v += part.vertexCount();
        }
        return new SubMesh(0, positions, normals, uvs, null, null, null, indices);
    }

    @Test
    void anOpenEdgeKeepsItsLine() {
        Mesh sheet = mesh(sheet(0, 40, 20, 0, 1, FLAT));
        for (MeshLod level : checked(sheet)) {
            Mesh coarse = level(sheet, level);
            assertEquals(8, area(coarse), 1e-3);
            assertEquals(12, openEdges(coarse), 1e-3);
        }
        Mesh waves = mesh(sheet(0, 60, 30, 0, 1, WAVES));
        double edge = openEdges(waves);
        for (MeshLod level : checked(waves)) {
            assertEquals(edge, openEdges(level(waves, level)), edge * 0.03);
        }
    }

    /** The left half takes its picture from one part of the texture and the right half from another. */
    @Test
    void noTriangleReachesOverACutInTheTexture() {
        Shape cut = (s, t, position, normal, uv) -> {
            FLAT.at(s, t, position, normal, uv);
            uv[0] = s * 0.4f;
        };
        Shape other = (s, t, position, normal, uv) -> {
            FLAT.at(s, t, position, normal, uv);
            uv[0] = 1 - s * 0.4f;
        };
        SubMesh all = together(sheet(0, 20, 20, 0, 0.5f, cut), sheet(0, 20, 20, 0.5f, 1, other));
        Mesh sheet = mesh(all);
        List<MeshLod> levels = checked(sheet);
        assertEquals(3, levels.size());
        for (MeshLod level : levels) {
            offByItsEdgesAlone(sheet, level);
            int[] indices = level.indices()[0];
            for (int i = 0; i < indices.length; i += 3) {
                float x = 0, u = 0, v = 0, z = 0;
                for (int k = 0; k < 3; k++) {
                    x += all.positions()[indices[i + k] * 3] / 3;
                    z += all.positions()[indices[i + k] * 3 + 2] / 3;
                    u += all.uv0()[indices[i + k] * 2] / 3;
                    v += all.uv0()[indices[i + k] * 2 + 1] / 3;
                }
                assertEquals(x < 2 ? x / 4 * 0.4f : 1 - x / 4 * 0.4f, u, 1e-3);
                assertEquals(z / 2, v, 1e-3);
            }
        }
    }

    /** Coloured from a strip of a gradient, no triangle covers any of the texture: as good as one laid on it whole. */
    @Test
    void aSphereColouredFromAGradientIsNoWorse() {
        Shape gradient = (s, t, position, normal, uv) -> {
            SPHERE.at(s, t, position, normal, uv);
            uv[0] = 0.3f;
            uv[1] = 0.1f + t * 0.05f;
        };
        List<MeshLod> whole = checked(mesh(sheet(0, 48, 24, 0, 1, SPHERE)));
        List<MeshLod> levels = checked(mesh(sheet(0, 48, 24, 0, 1, gradient)));
        assertEquals(3, levels.size());
        for (int i = 0; i < 3; i++) {
            assertTrue(
                    levels.get(i).error() <= whole.get(i).error() * 1.1,
                    levels.get(i).error() + " beside " + whole.get(i).error());
        }
    }

    /** The same waves in a texture along a sheet are lost as soon however often it repeats across: a plank's grain. */
    @Test
    void aTextureStretchedOneWaySlidesNoFurtherUnseen() {
        Shape[] shapes = new Shape[2];
        for (int i = 0; i < 2; i++) {
            float across = i == 0 ? 1 : 60;
            shapes[i] = (s, t, position, normal, uv) -> {
                FLAT.at(s, t, position, normal, uv);
                uv[0] = s + 0.03f * (float) Math.sin(s * 25);
                uv[1] = t * across;
            };
        }
        List<MeshLod> even = checked(mesh(sheet(0, 40, 20, 0, 1, shapes[0])));
        List<MeshLod> stretched = checked(mesh(sheet(0, 40, 20, 0, 1, shapes[1])));
        assertEquals(3, even.size());
        for (int i = 0; i < Math.min(even.size(), stretched.size()); i++) {
            assertTrue(
                    stretched.get(i).error() >= even.get(i).error() * 0.9,
                    stretched.get(i).error() + " beside " + even.get(i).error());
        }
    }

    /** A stripe of another colour round a flat sheet's middle, by a gradient that is another there. */
    @Test
    void aStripeOfAnotherGradientIsKept() {
        Shape striped = (s, t, position, normal, uv) -> {
            FLAT.at(s, t, position, normal, uv);
            uv[0] = Math.abs(t - 0.5f) < 0.11f ? 0.8f : 0.3f;
            uv[1] = 0.1f + s * 0.05f;
        };
        Mesh sheet = mesh(sheet(0, 20, 20, 0, 1, striped));
        for (MeshLod level : MeshReduction.levels(sheet)) {
            float[] uvs = sheet.submesh(0).uv0(), positions = sheet.submesh(0).positions();
            int[] indices = level.indices()[0];
            for (int i = 0; i < indices.length; i += 3) {
                double z = 0, u = 0;
                for (int k = 0; k < 3; k++) {
                    z += positions[indices[i + k] * 3 + 2] / 3;
                    u += uvs[indices[i + k] * 2] / 3;
                }
                double off = Math.abs(z / 2 - 0.5);
                // between the two are the squares where one runs into the other
                if (off < 0.1 - 1e-3 || off > 0.15 + 1e-3) {
                    assertEquals(off < 0.1 ? 0.8 : 0.3, u, 0.5 * level.error(), "at " + z);
                }
            }
        }
    }

    @Test
    void noGapOpensBetweenTwoMaterials() {
        Mesh waves = mesh(sheet(0, 30, 30, 0, 0.5f, WAVES), sheet(1, 30, 30, 0.5f, 1, WAVES));
        double edge = openEdges(waves);
        List<MeshLod> levels = checked(waves);
        assertEquals(3, levels.size());
        for (MeshLod level : levels) {
            assertEquals(edge, openEdges(level(waves, level)), edge * 0.03);
            assertTrue(level.indices()[0].length > 0 && level.indices()[1].length > 0);
        }
    }

    @Test
    void smallPartsGoOnceTheyAreSmallerThanTheRestIsOff() {
        List<SubMesh> parts = new ArrayList<>();
        parts.add(sheet(0, 40, 20, 0, 1, WAVES));
        for (int i = 0; i < 60; i++) {
            float x = i % 10 * 0.4f, z = i / 10 * 0.3f, size = 0.01f;
            parts.add(sheet(0, 1, 1, 0, 1, (s, t, position, normal, uv) -> {
                position.set(x + s * size, 1, z + t * size);
                normal.set(0, 1, 0);
                uv[0] = s;
                uv[1] = t;
            }));
        }
        Mesh all = mesh(together(parts.toArray(SubMesh[]::new)));
        MeshLod last = MeshReduction.levels(all).getLast();
        assertTrue(last.error() >= 0.014f, "what is gone counts: " + last.error());
        SubMesh coarse = level(all, last).submesh(0);
        for (int index : coarse.indices()) {
            assertTrue(at(coarse, index).y < 0.5f, "one of them is still there");
        }
    }

    /** A tree's leaves too small to see one by one are together what it looks like. */
    @Test
    void aTreeKeepsMostOfItsLeavesAndThinsEvenly() {
        for (boolean twoSided : new boolean[] {false, true}) {
            List<SubMesh> leaves = new ArrayList<>();
            for (int i = 0; i < 1000; i++) {
                float x = i % 10, y = i / 10 % 10, z = i / 100, size = 0.125f, turn = twoSided ? i : 0;
                SubMesh leaf = sheet(0, 1, 1, 0, 1, (s, t, position, normal, uv) -> {
                    position.set(s * size, 0, t * size).rotateY(turn).add(x, y, z);
                    normal.set(0, 1, 0);
                    uv[0] = s;
                    uv[1] = t;
                });
                leaves.add(leaf);
                if (twoSided) {
                    leaves.add(turned(leaf));
                }
            }
            Mesh tree = mesh(together(leaves.toArray(SubMesh[]::new)));
            List<MeshLod> levels = MeshReduction.levels(tree);
            assertFalse(levels.isEmpty());
            Mesh coarse = level(tree, levels.getLast());
            double whole = area(tree);
            assertTrue(area(coarse) >= whole * 0.749, area(coarse) + " left of " + whole);
            for (int axis = 0; axis < 3; axis++) {
                double low = 0;
                SubMesh all = coarse.submesh(0);
                for (int i = 0; i < all.indices().length; i += 3) {
                    low += at(all, all.indices()[i]).get(axis) < 4.5f ? 1 : 0;
                }
                assertEquals(
                        0.5,
                        low / (all.indices().length / 3.0),
                        0.05,
                        "one side of it is barer, two sided: " + twoSided);
            }
        }
    }

    /** The same from the back: its corners where the sheet's are, its faces the other way round. */
    private static SubMesh turned(SubMesh sheet) {
        int[] indices = sheet.indices().clone();
        for (int i = 0; i < indices.length; i += 3) {
            int first = indices[i];
            indices[i] = indices[i + 1];
            indices[i + 1] = first;
        }
        float[] normals = sheet.normals().clone();
        for (int i = 0; i < normals.length; i++) {
            normals[i] = -normals[i];
        }
        return new SubMesh(sheet.materialSlot(), sheet.positions(), normals, sheet.uv0(), null, null, null, indices);
    }

    /** No edge of it is open, as each has the back's beside it. */
    @Test
    void aSheetWithABackKeepsItsOutline() {
        SubMesh front = sheet(0, 40, 20, 0, 1, FLAT);
        Mesh sail = mesh(together(front, turned(front)));
        assertEquals(0, openEdges(sail), 1e-6);
        List<MeshLod> levels = checked(sail);
        assertEquals(3, levels.size());
        for (MeshLod level : levels) {
            assertEquals(16, area(level(sail, level)), 1e-3);
        }
    }

    @Test
    void aCornerThatIsNowhereIsNoReasonToGoOnForever() {
        for (float broken : new float[] {Float.NaN, Float.POSITIVE_INFINITY}) {
            SubMesh sheet = sheet(0, 40, 20, 0, 1, WAVES);
            sheet.positions()[400 * 3 + 1] = broken;
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> MeshReduction.levels(mesh(sheet)));
        }
    }

    /** The cap of a cylinder made as a fan: every triangle at one corner. */
    @Test
    void aCornerWhereAllTrianglesMeetIsNotLookedAtForEach() {
        int rim = 32000;
        float[] positions = new float[(rim + 1) * 3], normals = new float[positions.length];
        int[] indices = new int[rim * 3];
        for (int i = 0; i < rim; i++) {
            positions[i * 3 + 3] = (float) Math.cos(i * Math.PI * 2 / rim);
            positions[i * 3 + 5] = (float) Math.sin(i * Math.PI * 2 / rim);
            indices[i * 3 + 1] = (i + 1) % rim + 1;
            indices[i * 3 + 2] = i + 1;
        }
        for (int v = 0; v <= rim; v++) {
            normals[v * 3 + 1] = 1;
        }
        Mesh fan = mesh(new SubMesh(0, positions, normals, new float[(rim + 1) * 2], null, null, null, indices));
        assertEquals(
                3,
                assertTimeoutPreemptively(Duration.ofSeconds(4), () -> MeshReduction.levels(fan))
                        .size());
    }

    /** Where a vertex is once something has moved it. */
    private interface Pose {
        Vector3f at(SubMesh submesh, int vertex);
    }

    private static Mesh posed(Mesh mesh, Pose pose) {
        SubMesh[] submeshes = new SubMesh[mesh.submeshCount()];
        for (int s = 0; s < submeshes.length; s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] positions = new float[submesh.vertexCount() * 3];
            for (int v = 0; v < submesh.vertexCount(); v++) {
                Vector3f at = pose.at(submesh, v);
                for (int axis = 0; axis < 3; axis++) {
                    positions[v * 3 + axis] = at.get(axis);
                }
            }
            submeshes[s] = new SubMesh(
                    submesh.materialSlot(),
                    positions,
                    submesh.normals(),
                    submesh.uv0(),
                    null,
                    null,
                    null,
                    submesh.indices());
        }
        return mesh(submeshes);
    }

    private static void noFurtherOffPosed(Mesh mesh, Pose pose) {
        List<MeshLod> levels = checked(mesh);
        assertFalse(levels.isEmpty());
        for (MeshLod level : levels) {
            double really = furthest(posed(mesh, pose), posed(level(mesh, level), pose));
            assertTrue(really <= level.error() + 1e-4, "off by " + really + ", says " + level.error());
        }
    }

    @Test
    void anArmBentAtARightAngleIsNoFurtherOffThanItSays() {
        SubMesh arm = sheet(0, 24, 60, 0, 1, (s, t, position, normal, uv) -> {
            double around = (s == 1f ? 0 : s) * Math.PI * 2;
            normal.set((float) Math.cos(around), 0, (float) Math.sin(around));
            position.set(normal).mul(0.5f).add(0, t * 6 - 3, 0);
            uv[0] = s;
            uv[1] = t;
        });
        byte[] joints = new byte[arm.vertexCount() * 4];
        float[] weights = new float[joints.length];
        for (int v = 0; v < arm.vertexCount(); v++) {
            float lower = Math.max(0, Math.min(1, arm.positions()[v * 3 + 1] + 0.5f));
            joints[v * 4 + 1] = 1;
            weights[v * 4] = 1 - lower;
            weights[v * 4 + 1] = lower;
        }
        Matrix4f[] inverseBind = {new Matrix4f().translation(0, 3, 0), new Matrix4f()};
        Mesh skinned = new Mesh("arm", new String[] {"upper", "lower"}, inverseBind, new SubMesh[] {
            new SubMesh(0, arm.positions(), arm.normals(), arm.uv0(), null, joints, weights, arm.indices())
        });
        Matrix4f bend = new Matrix4f().rotateZ((float) Math.PI / 2);
        noFurtherOffPosed(skinned, (submesh, v) -> {
            float lower = 0;
            for (int k = 0; k < 4; k++) {
                lower += submesh.joints()[v * 4 + k] == 1 ? submesh.weights()[v * 4 + k] : 0;
            }
            Vector3f at = at(submesh, v);
            return bend.transformPosition(new Vector3f(at)).mul(lower).add(at.mul(1 - lower));
        });
    }

    @Test
    void aMorphOnTopOfWhatIsOffAlreadyIsNoFurtherOffThanItSays() {
        SubMesh waves = sheet(0, 40, 20, 0, 1, WAVES);
        int[] raised = new int[waves.vertexCount()];
        float[] by = new float[raised.length * 3];
        for (int v = 0; v < raised.length; v++) {
            raised[v] = v;
            by[v * 3 + 1] = waves.positions()[v * 3 + 1] * 2;
        }
        Mesh morphs = mesh(sheet(0, 40, 20, 0, 1, WAVES, new MorphTarget("higher", raised, by, null)));
        noFurtherOffPosed(morphs, (submesh, v) -> {
            Vector3f at = at(submesh, v);
            MorphTarget target = submesh.morphTarget(0);
            for (int i = 0; i < target.vertices().length; i++) {
                if (target.vertices()[i] == v) {
                    at.y += target.positionDeltas()[i * 3 + 1];
                }
            }
            return at;
        });
    }

    @Test
    void whatAMorphTargetRaisesIsKept() {
        int[] raised = new int[41 * 21];
        float[] by = new float[raised.length * 3];
        for (int v = 0; v < raised.length; v++) {
            raised[v] = v;
            float x = v % 41 / 40f - 0.5f, z = v / 41 / 20f - 0.5f;
            by[v * 3 + 1] = (float) Math.exp(-(x * x + z * z) * 60);
        }
        Mesh plain = mesh(sheet(0, 40, 20, 0, 1, FLAT));
        Mesh morphs = mesh(sheet(0, 40, 20, 0, 1, FLAT, new MorphTarget("raise", raised, by, null)));
        List<MeshLod> without = checked(plain), with = checked(morphs);
        offByItsEdgesAlone(plain, without.getLast());
        float error = with.getLast().error();
        assertTrue(error > without.getLast().error() && error < 0.1, "says " + error);
        int near = 0, nearWithout = 0;
        for (int index : with.getLast().indices()[0]) {
            near += by[index * 3 + 1] > 0.1f ? 1 : 0;
        }
        for (int index : without.getLast().indices()[0]) {
            nearWithout += by[index * 3 + 1] > 0.1f ? 1 : 0;
        }
        assertTrue(near > nearWithout, "more triangles where it rises: " + near + ", " + nearWithout);
    }

    /**
     * What is worked out at the vertices, light say, is no coarser than it may be: a floor in small squares keeps even
     * ones, and is not drawn with larger ones from close by; the large triangles a mesh has itself cost nothing.
     */
    @Test
    void aFlatFloorKeepsEvenTriangles() {
        Mesh floor = mesh(sheet(0, 40, 20, 0, 1, FLAT));
        List<MeshLod> levels = checked(floor);
        assertEquals(3, levels.size());
        double own = longestEdge(floor);
        for (int i = 0; i < 3; i++) {
            double longest = longestEdge(level(floor, levels.get(i)));
            assertTrue(longest > own && longest < own * (3 << i), "level " + (i + 1) + ": " + longest + " of " + own);
        }

        // the same floor twenty times as long: its edges are that long to begin with
        SubMesh fine = sheet(0, 40, 20, 0, 1, WAVES);
        SubMesh slab = sheet(0, 1, 1, 0, 1, (s, t, position, normal, uv) -> {
            FLAT.at(s, t, position, normal, uv);
            position.mul(20).add(0, 1, 0);
        });
        assertEquals(
                MeshReduction.levels(mesh(fine)).getFirst().error(),
                MeshReduction.levels(mesh(together(fine, slab))).getFirst().error(),
                1e-6);
    }

    @Test
    void whatIsPaintedOnTheVerticesIsKept() {
        SubMesh plain = sheet(0, 40, 20, 0, 1, FLAT);
        byte[] colours = new byte[plain.vertexCount() * 4];
        for (int v = 0; v < plain.vertexCount(); v++) {
            float x = v % 41 / 40f - 0.5f, z = v / 41 / 20f - 0.5f;
            byte light = (byte) (x * x + z * z < 0.04f ? 0 : 255);
            colours[v * 4] = colours[v * 4 + 1] = colours[v * 4 + 2] = light;
            colours[v * 4 + 3] = (byte) 255;
        }
        Mesh painted = mesh(
                new SubMesh(0, plain.positions(), plain.normals(), plain.uv0(), colours, null, null, plain.indices()));
        MeshLod with = checked(painted).get(1), without = checked(mesh(plain)).get(1);
        int lost = repainted(plain, colours, with), lostWithout = repainted(plain, colours, without);
        assertTrue(lostWithout > 20, "what losing it looks like: " + lostWithout);
        assertTrue(lost <= lostWithout / 10, "of the vertices, shown in another colour: " + lost);
        assertTrue(with.error() < 0.1, "off by less than a square of the sheet: " + with.error());

        for (int i = 0; i < colours.length; i++) {
            colours[i] = (byte) (i % 4 == 3 ? 255 : i / 4 % 41 * 6);
        }
        Mesh even = mesh(
                new SubMesh(0, plain.positions(), plain.normals(), plain.uv0(), colours, null, null, plain.indices()));
        assertEquals(
                without.error(),
                checked(even).get(1).error(),
                2e-3,
                "one colour running evenly into another is kept by any triangle");
    }

    /** A flat sheet lit as if it had a dent: nothing but its normals says so. */
    @Test
    void whatTheLightShowsIsKept() {
        Shape dented = (s, t, position, normal, uv) -> {
            FLAT.at(s, t, position, normal, uv);
            float x = s - 0.5f, z = t - 0.5f;
            if (x * x + z * z < 0.04f) {
                normal.set(x * 5, 1, z * 5).normalize();
            }
        };
        SubMesh dent = sheet(0, 40, 20, 0, 1, dented);
        MeshLod with = checked(mesh(dent)).get(1),
                without = checked(mesh(sheet(0, 40, 20, 0, 1, FLAT))).get(1);
        int lost = relit(dent, with), lostWithout = relit(dent, without);
        assertTrue(lostWithout > 20, "what losing it looks like: " + lostWithout);
        assertTrue(lost <= lostWithout / 4, "of the vertices, lit from another side: " + lost);

        // every other vertex faces another way: no fewer triangles show that, and the level says so
        SubMesh rough = sheet(0, 40, 20, 0, 1, (s, t, position, normal, uv) -> {
            FLAT.at(s, t, position, normal, uv);
            normal.set(Math.round(s * 40 + t * 20) % 2 == 0 ? 0.6f : -0.6f, 0.8f, 0);
        });
        assertTrue(
                checked(mesh(rough)).get(1).error() > without.error() * 4,
                "off by " + checked(mesh(rough)).get(1).error() + ", flat by " + without.error());
    }

    /** How many vertices of a flat sheet face a quarter of a radian another way where the level shows them. */
    private static int relit(SubMesh sheet, MeshLod level) {
        return shownOtherwise(
                sheet,
                level,
                (v, a, b, c, ofB, ofC) -> normal(sheet, a)
                                .mul(1 - ofB - ofC)
                                .add(normal(sheet, b).mul(ofB))
                                .add(normal(sheet, c).mul(ofC))
                                .angle(normal(sheet, v))
                        > 0.25f);
    }

    private static Vector3f normal(SubMesh submesh, int vertex) {
        return new Vector3f(
                submesh.normals()[vertex * 3], submesh.normals()[vertex * 3 + 1], submesh.normals()[vertex * 3 + 2]);
    }

    /** How many vertices of a flat sheet are a quarter of the way to another colour where the level shows them. */
    private static int repainted(SubMesh sheet, byte[] colours, MeshLod level) {
        return shownOtherwise(sheet, level, (v, a, b, c, ofB, ofC) -> {
            float shown = (1 - ofB - ofC) * (colours[a * 4] & 0xFF)
                    + ofB * (colours[b * 4] & 0xFF)
                    + ofC * (colours[c * 4] & 0xFF);
            return Math.abs(shown - (colours[v * 4] & 0xFF)) > 64;
        });
    }

    private interface Otherwise {
        /** Whether {@code vertex} is, where the triangle of the other three with so much of each is what is seen. */
        boolean at(int vertex, int a, int b, int c, float ofB, float ofC);
    }

    private static int shownOtherwise(SubMesh sheet, MeshLod level, Otherwise otherwise) {
        int count = 0;
        int[] indices = level.indices()[0];
        for (int v = 0; v < sheet.vertexCount(); v++) {
            Vector3f p = at(sheet, v);
            for (int i = 0; i < indices.length; i += 3) {
                Vector3f a = at(sheet, indices[i]), b = at(sheet, indices[i + 1]), c = at(sheet, indices[i + 2]);
                float whole = (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x);
                float ofB = ((p.x - a.x) * (c.z - a.z) - (p.z - a.z) * (c.x - a.x)) / whole;
                float ofC = ((b.x - a.x) * (p.z - a.z) - (b.z - a.z) * (p.x - a.x)) / whole;
                if (ofB < -1e-4f || ofC < -1e-4f || ofB + ofC > 1 + 1e-4f) {
                    continue;
                }
                count += otherwise.at(v, indices[i], indices[i + 1], indices[i + 2], ofB, ofC) ? 1 : 0;
                break;
            }
        }
        return count;
    }

    private static double longestEdge(Mesh mesh) {
        double longest = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            int[] indices = mesh.submesh(s).indices();
            for (int i = 0; i < indices.length; i++) {
                longest = Math.max(
                        longest,
                        at(mesh.submesh(s), indices[i])
                                .distance(at(mesh.submesh(s), indices[i % 3 == 2 ? i - 2 : i + 1])));
            }
        }
        return longest;
    }

    /** For a mesh of even triangles, none of it moved: off by a thirty-second of what its edges grew by. */
    private static void offByItsEdgesAlone(Mesh mesh, MeshLod level) {
        double grown = (longestEdge(level(mesh, level)) - longestEdge(mesh)) / 32;
        assertEquals(grown, level.error(), 1e-3 + grown * 0.2);
    }

    @Test
    void aSmallMeshHasNone() {
        assertEquals(List.of(), MeshReduction.levels(mesh(sheet(0, 15, 15, 0, 1, SPHERE))));
    }

    @Test
    void theSameMeshGivesTheSameLevels() {
        Mesh waves = mesh(sheet(0, 30, 30, 0, 0.5f, WAVES), sheet(1, 30, 30, 0.5f, 1, WAVES));
        List<MeshLod> once = MeshReduction.levels(waves), again = MeshReduction.levels(waves);
        assertEquals(once.size(), again.size());
        for (int i = 0; i < once.size(); i++) {
            assertEquals(once.get(i).error(), again.get(i).error());
            assertArrayEquals(once.get(i).indices(), again.get(i).indices());
        }
    }
}
