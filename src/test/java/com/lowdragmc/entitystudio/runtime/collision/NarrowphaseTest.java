package com.lowdragmc.entitystudio.runtime.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A sweep against a box stops where the shape itself first touches it, not where its bounding sphere would: a box or a
 * capsule is much smaller than the sphere around it, and stopped there it was reported up to half a block short.
 */
class NarrowphaseTest {

    private static final Quaternionf UPRIGHT = new Quaternionf();
    private static final Vec3 FROM = new Vec3(0, 0, 0);
    private static final Vec3 TO = new Vec3(5, 0, 0);
    /** A wall face on at x = 3. */
    private static final AABB WALL = new AABB(3, -1, -1, 4, 1, 1);

    private static double hit(EsShape shape) {
        Optional<Double> when = Narrowphase.sweep(shape, UPRIGHT, FROM, TO, WALL);
        assertTrue(when.isPresent(), "it meets the wall");
        return when.get() * FROM.distanceTo(TO);
    }

    @Test
    void aBoxStopsWhereItsFaceMeetsTheWall() {
        // its front face half a block ahead of its centre; its bounding sphere reaches 0.87
        assertEquals(2.5, hit(EsShape.box(0.5f, 0.5f, 0.5f)), 1e-3);
    }

    @Test
    void aCapsuleStopsWhereItsSideMeetsTheWall() {
        // upright, moving sideways: its side is its radius from the centre line; its bounding sphere reaches 0.8
        assertEquals(2.7, hit(EsShape.capsule(0.3f, 0.5f)), 1e-3);
    }

    @Test
    void aSphereStopsWhereItsSurfaceMeetsTheWall() {
        assertEquals(2.5, hit(EsShape.sphere(0.5f)), 1e-3);
    }

    @Test
    void aSpherePassingAnEdgeMissesIt() {
        // along the wall's top front edge (x = 3, y = 1), 0.57 from it: inside the box grown by the radius, never
        // touching the wall
        Optional<Double> when =
                Narrowphase.sweep(EsShape.sphere(0.5f), UPRIGHT, new Vec3(2.6, 1.4, -5), new Vec3(2.6, 1.4, 5), WALL);
        assertTrue(when.isEmpty(), "it passes the edge: " + when);
    }

    @Test
    void aRayStillStopsAtTheFace() {
        Optional<Double> when = Narrowphase.sweep(null, UPRIGHT, FROM, TO, WALL);
        assertTrue(when.isPresent());
        assertEquals(3.0, when.get() * 5.0, 1e-9);
    }

    // ---- the nearest point on a surface, for a blade that starts inside what it hits ----

    private static void assertNear(double x, double y, double z, Vector3d point, String what) {
        assertEquals(x, point.x, 1e-5, what + " x: " + point);
        assertEquals(y, point.y, 1e-5, what + " y: " + point);
        assertEquals(z, point.z, 1e-5, what + " z: " + point);
    }

    private static void assertFacing(double x, double y, double z, Vector3f normal, String what) {
        assertEquals(x, normal.x, 1e-5, what + " x: " + normal);
        assertEquals(y, normal.y, 1e-5, what + " y: " + normal);
        assertEquals(z, normal.z, 1e-5, what + " z: " + normal);
    }

    @Test
    void aSphereIsMetOnTheLineToItsMiddle() {
        Vector3d point = new Vector3d();
        Vector3f normal = new Vector3f();
        assertTrue(Narrowphase.nearestSurface(EsShape.sphere(2f), UPRIGHT, 10, 5, 0, 13, 9, 0, point, normal));
        assertNear(10 + 1.2, 5 + 1.6, 0, point, "outside");
        assertFacing(0.6, 0.8, 0, normal, "outside");

        assertTrue(Narrowphase.nearestSurface(EsShape.sphere(2f), UPRIGHT, 10, 5, 0, 9.5, 5, 0, point, normal));
        assertNear(8, 5, 0, point, "inside, it leaves on its own side");
        assertFacing(-1, 0, 0, normal, "inside");
    }

    @Test
    void aCapsuleIsMetAcrossItsSidesAndOnItsEnds() {
        Vector3d point = new Vector3d();
        Vector3f normal = new Vector3f();
        EsShape capsule = EsShape.capsule(0.5f, 1f);
        assertTrue(Narrowphase.nearestSurface(capsule, UPRIGHT, 0, 0, 0, 0.2, 0.7, 0, point, normal));
        assertNear(0.5, 0.7, 0, point, "inside, across the side");
        assertFacing(1, 0, 0, normal, "side");

        assertTrue(Narrowphase.nearestSurface(capsule, UPRIGHT, 0, 0, 0, 0, 3, 0, point, normal));
        assertNear(0, 1.5, 0, point, "above, the top cap");
        assertFacing(0, 1, 0, normal, "top");

        Quaternionf lying = new Quaternionf().rotateZ((float) Math.toRadians(90));
        assertTrue(Narrowphase.nearestSurface(capsule, lying, 0, 0, 0, -3, 0, 0, point, normal));
        assertNear(-1.5, 0, 0, point, "laid along x, its end");
        assertFacing(-1, 0, 0, normal, "laid end");
    }

    @Test
    void aTurnedBoxIsMetOnItsOwnFaces() {
        Vector3d point = new Vector3d();
        Vector3f normal = new Vector3f();
        Quaternionf turned = new Quaternionf().rotateY((float) Math.toRadians(90));
        EsShape box = EsShape.box(2f, 0.5f, 0.25f);
        // Turned a quarter about y, its long side (x) lies along z.
        assertTrue(Narrowphase.nearestSurface(box, turned, 1, 1, 1, 1, 1, 1 + 1.9, point, normal));
        assertNear(1, 1, 1 + 2, point, "inside, out through the near end");
        assertFacing(0, 0, 1, normal, "end");

        assertTrue(Narrowphase.nearestSurface(box, turned, 1, 1, 1, 1 + 5, 1, 1, point, normal));
        assertNear(1 + 0.25, 1, 1, point, "outside, its thin side");
        assertFacing(1, 0, 0, normal, "thin side");
    }

    @Test
    void anEntityBoxIsMetFromOutsideAtTheClampAndFromInsideThroughTheNearestFace() {
        Vector3d point = new Vector3d();
        Vector3f normal = new Vector3f();
        AABB pig = new AABB(10, 64, 20, 10.9, 64.9, 20.9);
        Narrowphase.nearestSurface(pig, 9, 64.5, 20.4, point, normal);
        assertNear(10, 64.5, 20.4, point, "outside");
        assertFacing(-1, 0, 0, normal, "outside");

        Narrowphase.nearestSurface(pig, 12, 66, 20.4, point, normal);
        assertNear(10.9, 64.9, 20.4, point, "outside, past a corner edge");
        double edge = Math.sqrt(0.5);
        assertFacing(edge, edge, 0, normal, "corner edge");

        Narrowphase.nearestSurface(pig, 10.45, 64.8, 20.45, point, normal);
        assertNear(10.45, 64.9, 20.45, point, "inside, out through the top");
        assertFacing(0, 1, 0, normal, "top");
    }

    @Test
    void aHullIsMetOnTheBoxAroundItAndAHullWithNoCornersYetIsNot() {
        Vector3d point = new Vector3d();
        Vector3f normal = new Vector3f();
        assertTrue(Narrowphase.nearestSurface(cubeHull(0.5f), UPRIGHT, 0, 0, 0, 0, -0.3, 0.1, point, normal));
        assertNear(0, -0.5, 0.1, point, "inside, out through the bottom");
        assertFacing(0, -1, 0, normal, "bottom");

        EsShape empty = EsShape.convex(new float[0], new int[0]);
        assertFalse(Narrowphase.nearestSurface(empty, UPRIGHT, 0, 0, 0, 1, 0, 0, point, normal));
    }

    // ---- hulls and meshes ----

    /** A cube as a hull: its eight corners and twelve outward triangles. */
    private static EsShape cubeHull(float half) {
        float[] points = new float[24];
        int i = 0;
        for (int x = -1; x <= 1; x += 2) {
            for (int y = -1; y <= 1; y += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    points[i++] = x * half;
                    points[i++] = y * half;
                    points[i++] = z * half;
                }
            }
        }
        // corner index = 4 * (x > 0) + 2 * (y > 0) + (z > 0); each face's two triangles counter-clockwise from outside
        int[] triangles = {
            0, 1, 3, 0, 3, 2, // -x
            4, 6, 7, 4, 7, 5, // +x
            0, 4, 5, 0, 5, 1, // -y
            2, 3, 7, 2, 7, 6, // +y
            0, 2, 6, 0, 6, 4, // -z
            1, 5, 7, 1, 7, 3 // +z
        };
        return EsShape.convex(points, triangles);
    }

    @Test
    void aCubeHullStopsWhereACubeBoxDoes() {
        assertEquals(2.5, hit(cubeHull(0.5f)), 1e-3);
    }

    /**
     * The hull test against the box test it has to agree with, turned every which way: the same cube as a hull and as
     * a box, a thousand random turns, places and target boxes. The box test is the exact separating-axis one.
     */
    @Test
    void aCubeHullOverlapsExactlyWhereTheSameBoxDoes() {
        Random random = new Random(7);
        EsShape hull = cubeHull(0.5f);
        EsShape box = EsShape.box(0.5f, 0.5f, 0.5f);
        int touching = 0;
        for (int i = 0; i < 2000; i++) {
            Quaternionf turn = randomTurn(random);
            AABB target = randomBox(random);
            double x = near(random, target.getCenter().x, 1.6);
            double y = near(random, target.getCenter().y, 1.6);
            double z = near(random, target.getCenter().z, 1.6);
            boolean expected = Narrowphase.overlaps(box, turn, x, y, z, target);
            assertEquals(expected, Narrowphase.overlaps(hull, turn, x, y, z, target), "case " + i);
            touching += expected ? 1 : 0;
        }
        assertTrue(touching > 300 && touching < 1700, "both answers came up often: " + touching);
    }

    /**
     * A hull that is not a box, against a separating-axis test written out here: a tetrahedron's four faces, the box's
     * three axes and every edge of one crossed with every edge of the other. Two convex shapes are apart exactly when
     * one of those axes separates them.
     */
    @Test
    void aTetrahedronOverlapsExactlyWhereTheSeparatingAxesSay() {
        Random random = new Random(11);
        int touching = 0;
        for (int i = 0; i < 3000; i++) {
            float[] points = new float[12];
            for (int k = 0; k < 12; k++) {
                points[k] = random.nextFloat() * 2f - 1f;
            }
            EsShape hull = EsShape.convex(points, new int[0]);
            Quaternionf turn = randomTurn(random);
            AABB target = randomBox(random);
            double x = near(random, target.getCenter().x, 1.4);
            double y = near(random, target.getCenter().y, 1.4);
            double z = near(random, target.getCenter().z, 1.4);
            boolean expected = tetrahedronOverlaps(points, turn, x, y, z, target);
            assertEquals(expected, Narrowphase.overlaps(hull, turn, x, y, z, target), "case " + i);
            touching += expected ? 1 : 0;
        }
        assertTrue(touching > 300 && touching < 2700, "both answers came up often: " + touching);
    }

    @Test
    void aPointInsideAHullIsNoDistanceAndOneOutsideIsToItsFace() {
        EsShape hull = cubeHull(0.5f);
        assertEquals(0.0, Narrowphase.pointDistanceSqr(hull, UPRIGHT, 0, 0, 0, 0.2, -0.3, 0.1), 1e-12);
        assertEquals(1.0, Narrowphase.pointDistanceSqr(hull, UPRIGHT, 0, 0, 0, 1.5, 0.2, 0.2), 1e-9, "a face away");
        assertEquals(
                0.5,
                Narrowphase.pointDistanceSqr(hull, UPRIGHT, 0, 0, 0, 1, 1, 0),
                1e-9,
                "past an edge: to the edge, not to either face's plane");
    }

    @Test
    void aMeshIsNeverFoundByAnOverlap() {
        EsShape mesh = EsShape.mesh(AssetRef.EMPTY);
        mesh.collisionMesh = CollisionMesh.of(new float[] {-1, 0, -1, 1, 0, -1, 0, 0, 1}, new int[] {0, 2, 1});
        assertFalse(Narrowphase.overlaps(mesh, UPRIGHT, 0, 0, 0, new AABB(-1, -1, -1, 1, 1, 1)));
        assertEquals(
                0.25,
                Narrowphase.pointDistanceSqr(mesh, UPRIGHT, 0, 0, 0, 0, 0.5, 0),
                1e-9,
                "its distance is to the nearest triangle");
    }

    private static Quaternionf randomTurn(Random random) {
        return new Quaternionf()
                .rotateXYZ(
                        (float) (random.nextDouble() * Math.PI * 2),
                        (float) (random.nextDouble() * Math.PI * 2),
                        (float) (random.nextDouble() * Math.PI * 2));
    }

    private static double near(Random random, double centre, double spread) {
        return centre + (random.nextDouble() * 2 - 1) * spread;
    }

    private static AABB randomBox(Random random) {
        double x = random.nextDouble() * 2 - 1, y = random.nextDouble() * 2 - 1, z = random.nextDouble() * 2 - 1;
        return new AABB(
                x, y, z, x + 0.1 + random.nextDouble(), y + 0.1 + random.nextDouble(), z + 0.1 + random.nextDouble());
    }

    private static boolean tetrahedronOverlaps(
            float[] points, Quaternionf turn, double x, double y, double z, AABB box) {
        Vector3d[] p = new Vector3d[4];
        for (int i = 0; i < 4; i++) {
            Vector3f at = turn.transform(new Vector3f(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]));
            p[i] = new Vector3d(at.x + x, at.y + y, at.z + z);
        }
        Vector3d[] boxAxes = {new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, 1)};
        int[][] faces = {{0, 1, 2}, {0, 1, 3}, {0, 2, 3}, {1, 2, 3}};
        int[][] edges = {{0, 1}, {0, 2}, {0, 3}, {1, 2}, {1, 3}, {2, 3}};
        List<Vector3d> axes = new ArrayList<>(List.of(boxAxes));
        for (int[] face : faces) {
            axes.add(new Vector3d(p[face[1]]).sub(p[face[0]]).cross(new Vector3d(p[face[2]]).sub(p[face[0]])));
        }
        for (int[] edge : edges) {
            Vector3d along = new Vector3d(p[edge[1]]).sub(p[edge[0]]);
            for (Vector3d boxAxis : boxAxes) {
                axes.add(new Vector3d(along).cross(boxAxis));
            }
        }
        Vector3d[] corners = new Vector3d[8];
        int c = 0;
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                for (int k = 0; k < 2; k++) {
                    corners[c++] = new Vector3d(
                            i == 0 ? box.minX : box.maxX, j == 0 ? box.minY : box.maxY, k == 0 ? box.minZ : box.maxZ);
                }
            }
        }
        for (Vector3d axis : axes) {
            if (axis.lengthSquared() < 1e-12) {
                continue;
            }
            double minA = Double.MAX_VALUE, maxA = -Double.MAX_VALUE, minB = Double.MAX_VALUE, maxB = -Double.MAX_VALUE;
            for (Vector3d point : p) {
                double along = point.dot(axis);
                minA = Math.min(minA, along);
                maxA = Math.max(maxA, along);
            }
            for (Vector3d corner : corners) {
                double along = corner.dot(axis);
                minB = Math.min(minB, along);
                maxB = Math.max(maxB, along);
            }
            if (maxA < minB || maxB < minA) {
                return false;
            }
        }
        return true;
    }
}
