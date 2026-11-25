package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * A physics asset's tapered capsule as the cloth meets it: UE's conversion of the shape (sphere, capsule, tapered,
 * extruded), its distance and normal at points worked out here by hand, the one-sided push, and the distance a debug
 * view asks per particle per collider allocating nothing.
 */
class ClothTaperedCapsuleTest {

    private static final float FRAME = 1 / 60f;
    private static final float EPS = 1e-5f;

    /** A collider list holding the shape on an unturned frame at {@code (cx, cy, cz)}, stepped into one substep. */
    private static ClothColliders placed(PhysicsShape shape, float cx, float cy, float cz, Quaternionf turn) {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(2, 2, 0.1f, 0.1f, true, 50));
        ClothAsset asset = ClothFixtures.allFree(mesh, 1);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        simulation.setPhysicsAsset(ClothFixtures.bodyWith(shape.at(cx, cy, cz).turned(turn)));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        rig.step(simulation, FRAME);
        return simulation.colliders();
    }

    @Test
    void uesConversionPicksTheGeometry() {
        Quaternionf none = new Quaternionf();
        assertEquals(
                ClothColliders.Kind.TAPERED_CAPSULE,
                placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f), 0, 0, 0, none)
                        .kind(0));
        // no length and both ways: a sphere of the larger radius
        ClothColliders sphere = placed(PhysicsShape.taperedCapsule(0.1f, 0.3f, 0), 0, 0, 0, none);
        assertEquals(ClothColliders.Kind.SPHERE, sphere.kind(0));
        assertEquals(0.3f, sphere.size(0, 0), EPS);
        // the same radius at both ends: a capsule
        ClothColliders capsule = placed(PhysicsShape.taperedCapsule(0.2f, 0.2f, 0.4f), 0, 0, 0, none);
        assertEquals(ClothColliders.Kind.CAPSULE, capsule.kind(0));
        assertEquals(0.2f, capsule.size(0, 0), EPS);
        assertEquals(0.4f, capsule.size(0, 1), EPS);
        // one-sided stays tapered even when it would have been a capsule or a sphere
        PhysicsShape oneSided = PhysicsShape.taperedCapsule(0.2f, 0.2f, 0.4f);
        oneSided.oneSided = true;
        assertEquals(
                ClothColliders.Kind.TAPERED_CAPSULE,
                placed(oneSided, 0, 0, 0, none).kind(0));
        // a width: the extruded one, whatever else
        assertEquals(
                ClothColliders.Kind.EXTRUDED_TAPERED_CAPSULE,
                placed(PhysicsShape.taperedCapsule(0.2f, 0.2f, 0).widened(0.3f), 0, 0, 0, none)
                        .kind(0));
    }

    /**
     * A top radius of 0.3 at +Y 0.5, a bottom of 0.1 at -Y 0.5. UE's distance: from the nearest point of the axis, less
     * the radius lerped from the top end's to the bottom end's along it.
     */
    @Test
    void theDistanceIsUesFromTheAxisLessTheLerpedRadius() {
        ClothColliders c = placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f), 0, 0, 0, new Quaternionf());
        float[] normal = new float[3];
        // above the top end: the top sphere, 0.5 from its centre
        assertEquals(0.2f, c.phi(0, 0, 1.0f, 0, normal), EPS);
        assertVector(0, 1, 0, normal);
        // below the bottom end: the bottom sphere
        assertEquals(0.4f, c.phi(0, 0, -1.0f, 0, normal), EPS);
        assertVector(0, -1, 0, normal);
        // level with the middle: radius 0.2 there
        assertEquals(0.8f, c.phi(0, 1.0f, 0, 0, normal), EPS);
        assertVector(1, 0, 0, normal);
        // a quarter of the way down: radius 0.3 - 0.2 / 4 = 0.25, the point 0.6 off the axis
        assertEquals(0.35f, c.phi(0, 0, 0.25f, 0.6f, normal), EPS);
        assertVector(0, 0, 1, normal);
        // inside, near the top: negative
        assertEquals(0.05f - 0.3f, c.phi(0, 0.05f, 0.5f, 0, normal), EPS);
        // the debug view's distance agrees and is this frame's
        assertEquals(0.35f, c.distance(0, 0, 0.25f, 0.6f), EPS);
    }

    /**
     * A half height below zero — from the Java API, or a hand-edited asset (the codec takes any number) — is a size, not
     * an error that stops the cloth: UE puts the two end spheres at ±Length/2, so a negative length swaps which end has
     * which radius, and -0 is 0 (ChaosClothingSimulationCollider.cpp:648-656).
     */
    @Test
    void aHalfHeightBelowZeroIsASizeNotAnError() {
        Quaternionf none = new Quaternionf();
        float[] normal = new float[3];
        ClothColliders capsule = placed(PhysicsShape.capsule(0.2f, -0.4f), 0, 0, 0, none);
        assertEquals(ClothColliders.Kind.CAPSULE, capsule.kind(0));
        assertEquals(0.4f, capsule.size(0, 1), EPS);
        assertEquals(0.1f, capsule.phi(0, 0, 0.7f, 0, normal), EPS);
        assertEquals(
                0.3f, placed(PhysicsShape.capsule(0.2f, -0f), 0, 0, 0, none).phi(0, 0, 0.5f, 0, normal), EPS);
        // the 0.3 end is built at -Y and the 0.1 end at +Y
        ClothColliders swapped = placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, -0.5f), 0, 0, 0, none);
        assertEquals(ClothColliders.Kind.TAPERED_CAPSULE, swapped.kind(0));
        assertEquals(0.4f, swapped.phi(0, 0, 1.0f, 0, normal), EPS);
        assertEquals(0.2f, swapped.phi(0, 0, -1.0f, 0, normal), EPS);
        PhysicsShape oneSided = PhysicsShape.taperedCapsule(0.3f, 0.1f, -0f);
        oneSided.oneSided = true;
        ClothColliders point = placed(oneSided, 0, 0, 0, none);
        assertEquals(ClothColliders.Kind.TAPERED_CAPSULE, point.kind(0));
        assertEquals(0.7f, point.phi(0, 0, 1.0f, 0, normal), EPS);
        ClothColliders wide =
                placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, -0.5f).widened(0.4f), 0, 0, 0, none);
        assertEquals(ClothColliders.Kind.EXTRUDED_TAPERED_CAPSULE, wide.kind(0));
        assertEquals(0.4f, wide.phi(0, 0, 1.0f, 0, normal), EPS);
    }

    @Test
    void theShapeTurnsAndMovesWithItsFrame() {
        // a quarter turn about Z lays its +Y end along -X
        Quaternionf turn = new Quaternionf().rotationAxis((float) (Math.PI / 2), 0, 0, 1);
        ClothColliders c = placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f), 2, 3, 4, turn);
        float[] normal = new float[3];
        assertEquals(0.2f, c.phi(0, 2 - 1.0f, 3, 4, normal), EPS);
        assertVector(-1, 0, 0, normal);
        assertEquals(0.4f, c.phi(0, 2 + 1.0f, 3, 4, normal), EPS);
        assertVector(1, 0, 0, normal);
    }

    /** Stretched 0.4 either way along X: the nearest point of the rectangle its axis sweeps, the radius along the axis. */
    @Test
    void anExtrudedOneMeasuresFromItsRectangle() {
        ClothColliders c =
                placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f).widened(0.4f), 0, 0, 0, new Quaternionf());
        float[] normal = new float[3];
        // level with the middle, past the width: 0.6 from the rectangle's edge, radius 0.2
        assertEquals(0.4f, c.phi(0, 1.0f, 0, 0, normal), EPS);
        assertVector(1, 0, 0, normal);
        // in front of the rectangle, within the width: straight out along Z
        assertEquals(0.3f, c.phi(0, 0.2f, 0, 0.5f, normal), EPS);
        assertVector(0, 0, 1, normal);
        // above the top edge's corner: the top's radius
        assertEquals(0.5f - 0.3f, c.phi(0, -0.4f, 1.0f, 0, normal), EPS);
    }

    /**
     * One-sided: a particle inside on the -X side would be pushed out to -X; UE mirrors that push across the plane
     * through the axis, so it comes out on +X, the radius (0.2 at the middle) and the thickness away.
     */
    @Test
    void aOneSidedOnePushesEverythingOutOnItsPlusXSide() {
        PhysicsShape shape = PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f);
        shape.oneSided = true;
        ClothColliders c = placed(shape, 0, 0, 0, new Quaternionf());
        assertTrue(c.oneSided(0));
        float[] normal = new float[3];
        float thickness = 0.01f;
        float phi = c.phi(0, -0.05f, 0, 0, normal);
        float penetration = thickness - phi;
        assertEquals(0.16f, penetration, EPS);
        assertVector(-1, 0, 0, normal);
        float reflected = c.reflectOneSided(0, -0.05f, 0, 0, penetration, normal);
        assertEquals(0.26f, reflected, EPS, "out to x = 0.21");
        assertVector(1, 0, 0, normal);
        // already on +X: left as it is
        phi = c.phi(0, 0.05f, 0, 0, normal);
        assertEquals(0.16f, c.reflectOneSided(0, 0.05f, 0, 0, thickness - phi, normal), EPS);
        assertVector(1, 0, 0, normal);
    }

    /** In the solver: a sheet laid through a one-sided shape all ends up on its +X side. */
    @Test
    void theSolverPushesThroughToThePlusXSide() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(7, 7, 0.3f, 0.6f, false, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.friction = 0;
        asset.config.collisionThickness = 0.01f;
        // the vertical sheet at z = 0 spans x ±0.15, y 0..-0.6; the shape lies along Z through it, its +X facing +X
        PhysicsShape shape = PhysicsShape.taperedCapsule(0.25f, 0.25f, 0.3f)
                .at(-0.05f, -0.3f, 0)
                .turned(new Quaternionf().rotationAxis((float) (Math.PI / 2), 1, 0, 0));
        shape.oneSided = true;
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        simulation.setPhysicsAsset(ClothFixtures.bodyWith(shape));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        for (int frame = 0; frame < 5; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] x = simulation.positions(), rest = simulation.build().positions();
        int crossed = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            float dx = x[3 * i] + 0.05f, dy = x[3 * i + 1] + 0.3f;
            float fromAxis = (float) Math.sqrt(dx * dx + dy * dy);
            assertTrue(
                    fromAxis >= 0.25f + 0.01f - 1e-3f, "particle " + i + " left inside, " + fromAxis + " off the axis");
            float restX = rest[3 * i] + 0.05f, restY = rest[3 * i + 1] + 0.3f;
            if (restX < -1e-4f && restX * restX + restY * restY < 0.25f * 0.25f) {
                // started inside on its -X side: a two-sided shape would have sent it out that way
                assertTrue(dx > 0, "particle " + i + " came out on the -X side at " + dx);
                crossed++;
            }
        }
        assertTrue(crossed > 0, "some particles started inside on the -X side");
    }

    @Test
    void theDebugDistanceAllocatesNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        ClothColliders c = placed(PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.5f), 0, 0, 0, new Quaternionf());
        float sink = 0;
        for (int i = 0; i < 10_000; i++) {
            sink += c.distance(0, i * 1e-4f, 0.1f, 0.2f);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 100_000; i++) {
            sink += c.distance(0, i * 1e-5f, 0.1f, 0.2f);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        assertTrue(Float.isFinite(sink));
        // two arrays a call were 4.8 MB here
        assertTrue(allocated < 8_000, "a hundred thousand distances allocated " + allocated + " bytes");
    }

    private static void assertVector(float x, float y, float z, float[] v) {
        assertEquals(x, v[0], EPS, "x");
        assertEquals(y, v[1], EPS, "y");
        assertEquals(z, v[2], EPS, "z");
    }

    private static ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof ThreadMXBean sun ? sun : null;
    }
}
