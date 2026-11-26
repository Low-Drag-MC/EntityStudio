package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What a cloth costs per frame, asserted as allocation and printed as time (as {@code AnimDynamicsCostTest}): a cape of
 * 11 × 17 particles against four capsules, the size design doc 72 budgets for. A thousand frames must allocate
 * essentially nothing; a vector in the substep loop would be a garbage collection every few seconds in a crowd.
 */
class ClothCostTest {

    @Test
    void steppingACapeAllocatesNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");

        Cape cape = new Cape(false);
        for (int i = 0; i < 500; i++) {
            cape.frame(i);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            cape.frame(500 + i);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;

        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            cape.frame(1500 + i);
        }
        long each = (System.nanoTime() - start) / 1000;
        System.out.printf(
                "[cloth] 11x17 cape, 4 capsules, %d iterations: %d ns/frame, %d bytes/1000 frames%n",
                cape.simulation.lastIterations(), each, allocated);
        assertTrue(
                allocated < ALLOWED,
                "a thousand frames allocated " + allocated + " bytes, which is a vector in the loop");
    }

    /**
     * Bytes a thousand frames may allocate: under one of the smallest objects a frame (16 bytes, a header and a field),
     * so a single vector a frame fails, while the measurement's own noise passes.
     */
    static final long ALLOWED = 8_000;

    /** With everything optional on — bending elements, local damping, pressure, CCD — still nothing. */
    @Test
    void everyOptionalPathAllocatesNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Cape cape = new Cape(true);
        for (int i = 0; i < 500; i++) {
            cape.frame(i);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            cape.frame(500 + i);
        }
        long each = (System.nanoTime() - start) / 1000;
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        System.out.printf("[cloth] 11x17 cape, every option on: %d ns/frame, %d bytes/1000 frames%n", each, allocated);
        assertTrue(allocated < ALLOWED, "a thousand frames allocated " + allocated + " bytes");
    }

    /**
     * Self collision of each kind on the same cape (the triangles' with its intersection repair too), and the cape among
     * blocks (a floor and a wall of boxes handed over each frame, as the render thread does), with and without
     * continuous collision: still nothing allocated, and what each costs printed against the same cape without it.
     */
    @ParameterizedTest
    @ValueSource(strings = {"self", "intersections", "spheres", "blocks", "blocksCcd"})
    void selfCollisionAndBlocksAllocateNothing(String what) {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        boolean ccd = what.equals("blocksCcd");
        Cape cape = new Cape(
                false,
                config -> {
                    config.useSelfCollisions = what.equals("self") || what.equals("intersections");
                    config.useSelfIntersections = what.equals("intersections");
                    config.useSelfCollisionSpheres = what.equals("spheres");
                    // a sphere on every few points of the cape, not one a point: UE's 0.5 cm would find no pair
                    config.selfCollisionSphereRadius = 0.04f;
                    config.useCcd = ccd;
                },
                what.startsWith("blocks") ? BLOCKS : 0);
        Cape plain = new Cape(false, config -> config.useCcd = ccd, 0);
        for (int i = 0; i < 500; i++) {
            cape.frame(i);
            plain.frame(i);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            cape.frame(500 + i);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        long crossings = 0;
        int most = 0;
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            cape.frame(1500 + i);
            int found = cape.simulation.selfIntersectionCount();
            crossings += found;
            most = Math.max(most, found);
        }
        long each = (System.nanoTime() - start) / 1000;
        start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            plain.frame(1500 + i);
        }
        long without = (System.nanoTime() - start) / 1000;
        System.out.printf(
                "[cloth] 11x17 cape, %s: %d ns/frame (the same cape without it %d ns), %d bytes/1000 frames%s%n",
                what,
                each,
                without,
                allocated,
                what.equals("intersections")
                        ? String.format(", %.1f crossings a frame (most %d)", crossings / 1000.0, most)
                        : "");
        assertTrue(allocated < ALLOWED, what + ": a thousand frames allocated " + allocated + " bytes");
    }

    /**
     * The cape hangs behind the body as a real one does: its pinned top row clear of every capsule at every phase of the
     * walk, the rest of it against the body now and then. Pinned points inside a capsule would have the free rows next
     * to them pushed out past points that cannot move, folding the cape every frame, and every cost measured on it would
     * be that fold's.
     */
    @Test
    void theCapeHangsClearOfTheBody() {
        Cape cape = new Cape(false);
        ClothColliders colliders = cape.simulation.colliders();
        int frames = 600, touching = 0;
        float closestPinned = Float.POSITIVE_INFINITY;
        for (int i = 0; i < frames; i++) {
            cape.frame(i);
            float[] x = cape.simulation.positions();
            boolean touched = false;
            for (int c = 0; c < colliders.count(); c++) {
                for (int p = 0; p < x.length / 3; p++) {
                    float d = colliders.distance(c, x[3 * p], x[3 * p + 1], x[3 * p + 2]);
                    if (p < CAPE_COLS) {
                        closestPinned = Math.min(closestPinned, d);
                    } else if (d < 0.02f) {
                        touched = true;
                    }
                }
            }
            if (touched) {
                touching++;
            }
        }
        System.out.printf(
                "[cloth] cape: pinned row at least %.3f from the body, the cape on it %d of %d frames%n",
                closestPinned, touching, frames);
        assertTrue(closestPinned > 0.05f, "a pinned point " + closestPinned + " from a capsule");
        assertTrue(touching > 0, "the cape never touches the body");
    }

    /** The cape's width in particles, its pinned top row */
    private static final int CAPE_COLS = 11;

    /** A cape's worth of blocks: a floor under it and a wall behind it, one box a block */
    private static final int BLOCKS = 40;

    /**
     * Each body bone's swing about X as the body walks: how far either way (radians), the height it turns about, and its
     * phase — the torso rocking a little about the shoulders, the legs about the hips and the arm about its shoulder,
     * the right leg and the arm against the left leg.
     */
    private static final float[] SWING = {0, 0.1f, 0.4f, 0.4f, 0.4f};

    private static final float[] PIVOT = {0, 0, -0.75f, -0.75f, 0};
    private static final float[] PHASE = {0, 0, 0, (float) Math.PI, (float) Math.PI};

    /**
     * A cape on a walking, turning body with four capsules — torso, two legs, one arm — all in front of it, as a cape
     * hangs down its wearer's back: the top row pinned at shoulder height 0.05 behind the torso, clear of every capsule
     * at every phase ({@link ClothCostTest#theCapeHangsClearOfTheBody}), the wind pressing the cape onto the back, the
     * torso's lower end, the legs and the arm pushing it as they swing.
     */
    private static final class Cape {
        final ClothSimulation simulation;
        final Matrix4f[] matrices = {new Matrix4f(), new Matrix4f(), new Matrix4f(), new Matrix4f(), new Matrix4f()};
        final ClothBones bones = ClothBones.of(new String[] {"root", "chest", "leg_l", "leg_r", "arm_l"}, matrices);
        final Matrix4f modelToSim = new Matrix4f();
        final Vector3f gravity = new Vector3f(0, -9.80665f, 0);
        final Vector3f wind = new Vector3f(2, 0, 1);
        final Quaternionf turn = new Quaternionf();
        final int blocks;

        Cape(boolean everything) {
            this(everything, config -> {}, 0);
        }

        Cape(boolean everything, java.util.function.Consumer<ClothConfig> tweak, int blocks) {
            this.blocks = blocks;
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(CAPE_COLS, 17, 0.6f, 1.0f, false, -0.2f));
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, CAPE_COLS);
            tweak.accept(asset.config);
            if (everything) {
                asset.config.useBendingElements = true;
                asset.config.localDamping = 0.2f;
                asset.config.pressure.set(0.5f, 0.5f);
                asset.config.useCcd = true;
                asset.config.backstopRadius.set(0.1f, 0.1f);
                asset.config.animDriveStiffness.set(0.3f, 0.3f);
                asset.config.enableLinearVelocityClamping = true;
                asset.config.enableAngularAccelerationClamping = true;
            }
            simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            PhysicsAsset physics = new PhysicsAsset();
            physics.bodies.add(body("chest", PhysicsShape.capsule(0.2f, 0.25f).at(0, -0.4f, 0.05f)));
            physics.bodies.add(body("leg_l", PhysicsShape.capsule(0.12f, 0.35f).at(-0.12f, -1.1f, 0)));
            physics.bodies.add(body("leg_r", PhysicsShape.capsule(0.12f, 0.35f).at(0.12f, -1.1f, 0)));
            physics.bodies.add(body("arm_l", PhysicsShape.capsule(0.08f, 0.3f).at(-0.35f, -0.4f, 0)));
            simulation.setPhysicsAsset(physics);
        }

        private static PhysicsBody body(String bone, PhysicsShape shape) {
            PhysicsBody body = new PhysicsBody();
            body.bone = bone;
            body.shapes.add(shape);
            return body;
        }

        void frame(int i) {
            float t = i / 60f;
            matrices[0]
                    .translation(0.8f * (float) Math.sin(t), 0, 0.1f * t)
                    .rotate(turn.rotationAxis(0.6f * (float) Math.sin(t * 0.7f), 0, 1, 0));
            for (int b = 1; b < matrices.length; b++) {
                float angle = SWING[b] * (float) Math.sin(t * 4 + PHASE[b]);
                matrices[b]
                        .set(matrices[0])
                        .translate(0, PIVOT[b], 0)
                        .rotate(turn.rotationAxis(angle, 1, 0, 0))
                        .translate(0, -PIVOT[b], 0);
            }
            simulation.prepare(1 / 60f, modelToSim, 0, 0, 0, gravity, wind);
            if (blocks > 0) {
                // the floor a body's height down, and a wall behind the cape: the boxes, one a block, as gathered
                ClothBlockBoxes boxes = simulation.blocks();
                boxes.clear();
                float x0 = matrices[0].m30() - 2, z0 = matrices[0].m32();
                for (int b = 0; b < blocks; b++) {
                    float bx = x0 + b % 5,
                            by = b < 20 ? -2.5f : -1.5f + (b - 20) / 5,
                            bz = b < 20 ? z0 - 2 + b / 5 : z0 - 0.6f;
                    boxes.add(bx, by, bz, bx + 1, by + 1, bz + 1);
                }
            }
            simulation.simulate(bones);
        }
    }

    private static ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof ThreadMXBean sun ? sun : null;
    }
}
