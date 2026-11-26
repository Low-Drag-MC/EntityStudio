package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The cloth solver against UE's formulas and against what cloth has to look like: numbers first (stiffness mapping,
 * iterations, damping), then each constraint's promise, then whole behaviours (hanging, following, colliding,
 * teleporting, resetting, frame rates, abuse).
 */
class ClothSimulationTest {

    private static final float FRAME = 1 / 60f;

    // ---- UE's numbers ----

    /** UE's table ({@code ue-cloth-runtime.md} §2.8): 0.5 is about 0.06 at 60 fps and one iteration. */
    @Test
    void stiffnessMapsThroughUesExponentialFit() {
        // exponent = dt × 120 / iterations = 2 at 60 fps, 1 iteration
        assertEquals(0.0604f, ClothStiffness.map(0.5f, FRAME, 1), 1e-4f);
        assertEquals(0.3227f, ClothStiffness.map(0.75f, FRAME, 1), 1e-4f);
        assertEquals(0.7507f, ClothStiffness.map(0.9f, FRAME, 1), 1e-4f);
        assertEquals(0.9145f, ClothStiffness.map(0.95f, FRAME, 1), 1e-4f);
        assertEquals(0.9955f, ClothStiffness.map(0.99f, FRAME, 1), 1e-4f);
        assertEquals(1f, ClothStiffness.map(1f, FRAME, 1));
        assertEquals(0f, ClothStiffness.map(0f, FRAME, 1));
        // exponent 1: the fit itself
        assertEquals(0.0307f, ClothStiffness.map(0.5f, FRAME, 2), 1e-4f);
        assertEquals(0.1770f, ClothStiffness.map(0.75f, FRAME / 2, 1), 1e-4f);
        // values outside 0..1 are clamped first
        assertEquals(1f, ClothStiffness.map(3f, FRAME, 1));
        assertEquals(0f, ClothStiffness.map(-1f, FRAME, 1));
    }

    /** UE's mask lookup: sixteen entries, a weight truncated to its sixteenth. */
    @Test
    void aMaskPicksOneOfSixteenTruncatedSteps() {
        ClothStiffness stiffness = new ClothStiffness();
        stiffness.update(new ClothWeightedValue(0, 1), FRAME / 2, 1); // exponent 1: table = the fit
        assertEquals(0, ClothStiffness.quantise(1 / 15f - 1e-4f));
        assertEquals(1, ClothStiffness.quantise(1 / 15f + 1e-4f));
        assertEquals(15, ClothStiffness.quantise(1f));
        byte[] indices = {0, 7, 15};
        assertEquals(0f, stiffness.get(indices, 0));
        assertEquals(ClothStiffness.map(7 / 15f, FRAME / 2, 1), stiffness.get(indices, 1), 1e-6f);
        assertEquals(1f, stiffness.get(indices, 2));
        // without a mask, or with a pair whose ends agree, only Low counts
        assertEquals(0f, stiffness.get(null, 2));
        stiffness.update(new ClothWeightedValue(0.5f, 0.5f), FRAME / 2, 1);
        assertEquals(stiffness.get(null, 0), stiffness.get(indices, 2));
    }

    /** UE: {@code round(60 × dt × IterationCount)}, clamped to [1, Max]. */
    @Test
    void iterationsFollowTheFrameRate() {
        assertEquals(1, ClothSimulation.iterations(1 / 60f, 1, 10));
        assertEquals(2, ClothSimulation.iterations(1 / 30f, 1, 10));
        assertEquals(1, ClothSimulation.iterations(1 / 144f, 1, 10)); // round(0.42) = 0, clamped up
        assertEquals(3, ClothSimulation.iterations(1 / 60f, 3, 10));
        assertEquals(10, ClothSimulation.iterations(1 / 30f, 10, 10)); // 20, clamped down
        assertEquals(4, ClothSimulation.iterations(1 / 30f, 9, 4)); // the count itself is clamped to the max first
    }

    /**
     * UE's exponential damping, exactly: a free particle with no forces keeps {@code (e^{λdt} − 1) / (λ dt)} of its
     * velocity over a substep, {@code λ = 60 ln(1 − d)}.
     */
    @Test
    void globalDampingIsUesExactExponential() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(3, 3, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 10);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.damping = 0.1f;
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        rig.step(simulation, FRAME); // the first frame resets
        for (int i = 0; i < simulation.particleCount(); i++) {
            simulation.v[3 * i] = 1;
        }
        rig.step(simulation, FRAME);
        float dt = simulation.lastDeltaTime();
        double lambda = Math.log(1 - 0.1) * 60;
        double expected = (Math.exp(lambda * dt) - 1) / lambda / dt;
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertEquals(expected, simulation.v[3 * i], 1e-5, "particle " + i);
            assertEquals(0, simulation.v[3 * i + 1], 1e-6);
        }
    }

    // ---- each constraint's promise ----

    /** A tether lets its particle out to its rest length times its scale and no further. */
    @Test
    void aTetherIsALimitOnDistanceFromItsAnchor() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(5, 8, 1, 1.5f, false, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 5);
        ClothFixtures.noMaterial(asset.config);
        asset.config.tetherStiffness.set(1, 1);
        asset.config.tetherScale.set(1.05f, 1.05f);
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        assertTrue(build.tetherCount() > 0, "the free rows are tied to the pinned one");
        ClothSimulation simulation = new ClothSimulation(build);
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.set(0, -40, 0); // pulling hard, no springs to hold it
        for (int frame = 0; frame < 90; frame++) {
            rig.step(simulation, FRAME);
        }
        ClothTethers.Tethers tethers = build.tethers;
        float[] x = simulation.positions();
        float worst = 0;
        for (int t = 0; t < tethers.count(); t++) {
            float distance = ClothFixtures.distance(x, tethers.start()[t], x, tethers.end()[t]);
            float allowed = tethers.length()[t] * 1.05f;
            worst = Math.max(worst, distance - allowed);
            assertTrue(distance <= allowed + 1e-4f, "tether " + t + " at " + distance + " of " + allowed);
        }
        assertTrue(worst > -0.01f, "and the strongest pull reaches the limit: " + worst);
    }

    /**
     * The lengths the cloth's shape gives it are its mesh as the bones and the host draw it — a bone three times its
     * size and a host twice as tall make it six times as long — but a distance typed into the asset in blocks (Max
     * Distance, the backstop, the collision thickness) is the host's alone, by its longest axis, as Unreal's are its
     * component's ({@code GetScale3D().GetMax()}).
     */
    @Test
    void itsShapeFollowsTheBonesAndTheHostButADistanceTypedInTheHostAlone() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 0.2f);
        asset.config.collisionThickness = 0.01f;
        asset.config.backstopRadius.set(0.1f, 0.1f);
        asset.config.backstopDistance.set(0.05f, 0.05f);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.root.scaling(3);
        rig.modelToSim.scaling(1, 2, 1);
        rig.step(simulation, FRAME);
        assertEquals(3, simulation.skinScale(), 1e-5f, "the bone's");
        assertEquals(2, simulation.hostScale(), 1e-5f, "the host's longest axis");
        assertEquals(6, simulation.meshScale(), 1e-5f, "the shape: both");
        assertEquals(0.02f, simulation.collisionThickness(), 1e-6f, "the thickness: the host's");
        float[] sphere = new float[4];
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertEquals(0.4f, simulation.maxDistanceOf(i), 1e-6f, "how far " + i + " may go");
            assertTrue(simulation.backstopOf(i, sphere), "kept off what is behind it");
            assertEquals(0.2f, sphere[3], 1e-6f, "by a sphere the host's size");
        }
    }

    /** Max distance: a sphere round the animated position, its radius Low..High by the mask. */
    @Test
    void maxDistanceKeepsEachParticleInItsSphere() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 0.2f);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.set(3, -30, 5);
        for (int frame = 0; frame < 120; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] x = simulation.positions(), anim = simulation.animatedPositions();
        for (int i = 0; i < simulation.particleCount(); i++) {
            float d = ClothFixtures.distance(x, i, anim, i);
            assertTrue(d <= 0.2f + 1e-4f, "particle " + i + " at " + d);
            assertTrue(d > 0.19f, "gravity holds it at the sphere's edge: " + d);
        }

        // and the runtime scale shrinks every sphere
        simulation.setMaxDistanceScale(0.5f);
        for (int frame = 0; frame < 30; frame++) {
            rig.step(simulation, FRAME);
        }
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertTrue(ClothFixtures.distance(x, i, anim, i) <= 0.1f + 1e-4f);
        }
    }

    /**
     * Backstop: a sphere behind the animated surface along its normal, its centre {@code A − (R + d) N} (legacy:
     * {@code A − d N}), which nothing gets into.
     */
    @Test
    void theBackstopSphereSitsBehindTheSurface() {
        for (boolean legacy : new boolean[] {false, true}) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, false, 0)); // facing +Z
            ClothAsset asset = ClothFixtures.allFree(mesh, 0.5f);
            ClothFixtures.noMaterial(asset.config);
            asset.config.backstopRadius.set(0.2f, 0.2f);
            asset.config.backstopDistance.set(legacy ? 0.3f : 0.1f, legacy ? 0.3f : 0.1f);
            asset.config.useLegacyBackstop = legacy;
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.gravity.set(0, 0, -20); // into the body
            for (int frame = 0; frame < 120; frame++) {
                rig.step(simulation, FRAME);
            }
            float[] x = simulation.positions(), anim = simulation.animatedPositions();
            for (int i = 0; i < simulation.particleCount(); i++) {
                // centre 0.3 behind the animated position along -Z either way
                float cx = anim[3 * i], cy = anim[3 * i + 1], cz = anim[3 * i + 2] - 0.3f;
                float dx = x[3 * i] - cx, dy = x[3 * i + 1] - cy, dz = x[3 * i + 2] - cz;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                assertEquals(0.2f, d, 2e-3f, (legacy ? "legacy " : "") + "particle " + i + " rests on the sphere");
            }
        }
    }

    // ---- whole behaviours ----

    /** A flat sheet pinned along one edge swings down under gravity and comes to rest hanging. */
    @Test
    void aSheetPinnedAlongOneEdgeSagsAndComesToRest() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(6, 9, 1, 1, true, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 6);
        asset.config.maxDistance.set(0, 3); // room to hang straight down
        // UE's default 1% per 60 Hz frame takes this metre-long pendulum the better part of a minute to stop
        asset.config.damping = 0.1f;
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        for (int frame = 0; frame < 600; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] x = simulation.positions(), v = simulation.velocities();
        float lowest = Float.MAX_VALUE, fastest = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            lowest = Math.min(lowest, x[3 * i + 1]);
            fastest = Math.max(fastest, new Vector3f(v[3 * i], v[3 * i + 1], v[3 * i + 2]).length());
        }
        assertTrue(ClothFixtures.finite(x));
        assertTrue(
                lowest < -0.95f && lowest > -1.1f,
                "the far edge hangs a sheet's length below the pinned one: " + lowest);
        assertTrue(fastest < 0.05f, "and has stopped swinging: " + fastest);
        for (int i = 0; i < 6; i++) {
            assertEquals(0f, x[3 * i + 1], 1e-6f, "the pinned row stays put");
        }
    }

    /** A pinned particle is exactly where the animation puts it, every frame, however the bone moves. */
    @Test
    void pinnedParticlesFollowTheAnimationExactly() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 5, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        ClothSimulation simulation = new ClothSimulation(build);
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        Vector3f expected = new Vector3f();
        for (int frame = 0; frame < 120; frame++) {
            float t = frame * FRAME;
            rig.root
                    .translation(2 * (float) Math.sin(t * 3), 0.5f * t, 0)
                    .rotate(new Quaternionf().rotationAxis(t * 2, 0, 1, 0));
            rig.step(simulation, FRAME);
            for (int i = 0; i < 4; i++) {
                assertTrue(build.kinematic(i));
                rig.root.transformPosition(
                        build.positions[3 * i], build.positions[3 * i + 1], build.positions[3 * i + 2], expected);
                float[] x = simulation.positions();
                assertEquals(expected.x, x[3 * i], 1e-5f);
                assertEquals(expected.y, x[3 * i + 1], 1e-5f);
                assertEquals(expected.z, x[3 * i + 2], 1e-5f);
            }
        }
    }

    /** Every shape pushes a particle out to the collision thickness from its surface. */
    @ParameterizedTest
    @EnumSource(PhysicsShape.Kind.class)
    void collidersPushParticlesOutToTheThickness(PhysicsShape.Kind kind) {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(7, 7, 1.2f, 1.2f, true, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.friction = 0;
        asset.config.collisionThickness = 0.05f;
        PhysicsShape shape =
                switch (kind) {
                    case SPHERE -> PhysicsShape.sphere(0.3f);
                    case CAPSULE ->
                        PhysicsShape.capsule(0.2f, 0.2f)
                                .turned(new Quaternionf().rotationAxis((float) (Math.PI / 2), 0, 0, 1));
                    case BOX -> PhysicsShape.box(0.3f, 0.2f, 0.25f);
                    case CONVEX -> ClothFixtures.cubeHull(0.25f);
                    case TAPERED_CAPSULE ->
                        PhysicsShape.taperedCapsule(0.3f, 0.12f, 0.2f)
                                .turned(new Quaternionf().rotationAxis((float) (Math.PI / 2), 0, 0, 1));
                };
        // the sheet lies at y = 0, x across ±0.6, z from 0 to 1.2; the shape straddles it
        shape.at(0.05f, 0.05f, 0.55f);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        simulation.setPhysicsAsset(ClothFixtures.bodyWith(shape));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        rig.step(simulation, FRAME);

        assertEquals(1, simulation.colliders().count());
        float[] x = simulation.positions();
        float[] rest = simulation.build().positions;
        int inside = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            float distance = signedDistance(kind, x[3 * i], x[3 * i + 1], x[3 * i + 2]);
            assertTrue(distance >= 0.05f - 1e-4f, kind + ": particle " + i + " left at " + distance);
            if (signedDistance(kind, rest[3 * i], rest[3 * i + 1], rest[3 * i + 2]) < 0.05f) {
                inside++;
            }
        }
        assertTrue(inside > 0, kind + ": some particles started inside");
    }

    /**
     * The shapes of {@link #collidersPushParticlesOutToTheThickness} measured here, not by the solver: a sphere of 0.3,
     * a capsule of radius 0.2 whose straight part (its local Y, half 0.2) the turn about Z lays along X, a box of half
     * extents 0.3 × 0.2 × 0.25, a cube hull of half extent 0.25 — each centred at (0.05, 0.05, 0.55). The tapered
     * capsule is turned the same way, so its +Y end (radius 0.3) is at -X and its -Y end (0.12) at +X, and measured as
     * UE measures one: from the nearest point of its axis, less the radius lerped along it.
     */
    private static float signedDistance(PhysicsShape.Kind kind, float px, float py, float pz) {
        float x = px - 0.05f, y = py - 0.05f, z = pz - 0.55f;
        return switch (kind) {
            case SPHERE -> (float) Math.sqrt(x * x + y * y + z * z) - 0.3f;
            case CAPSULE -> {
                float along = Math.clamp(x, -0.2f, 0.2f);
                yield (float) Math.sqrt((x - along) * (x - along) + y * y + z * z) - 0.2f;
            }
            case BOX -> boxDistance(x, y, z, 0.3f, 0.2f, 0.25f);
            case CONVEX -> boxDistance(x, y, z, 0.25f, 0.25f, 0.25f);
            case TAPERED_CAPSULE -> {
                float along = Math.clamp(x, -0.2f, 0.2f);
                float radius = 0.3f + (0.12f - 0.3f) * (along + 0.2f) / 0.4f;
                yield (float) Math.sqrt((x - along) * (x - along) + y * y + z * z) - radius;
            }
        };
    }

    private static float boxDistance(float x, float y, float z, float hx, float hy, float hz) {
        float qx = Math.abs(x) - hx, qy = Math.abs(y) - hy, qz = Math.abs(z) - hz;
        float ox = Math.max(qx, 0), oy = Math.max(qy, 0), oz = Math.max(qz, 0);
        return (float) Math.sqrt(ox * ox + oy * oy + oz * oz) + Math.min(Math.max(qx, Math.max(qy, qz)), 0);
    }

    /** Friction drags what rests on a collider along with it; without friction the collider slides away underneath. */
    @Test
    void frictionCarriesClothAlongAMovingCollider() {
        float[] moved = new float[2];
        for (int run = 0; run < 2; run++) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(5, 5, 0.6f, 0.6f, true, 0));
            ClothAsset asset = ClothFixtures.allFree(mesh, 5);
            ClothFixtures.noAir(asset.config);
            asset.config.friction = run == 0 ? 0.8f : 0;
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            // the floor rides a bone of its own, slid under a cloth that hangs off nothing
            PhysicsAsset physics =
                    ClothFixtures.bodyWith(PhysicsShape.box(2, 0.1f, 2).at(0, -0.12f, 0.3f));
            physics.bodies.get(0).bone = "floor";
            simulation.setPhysicsAsset(physics);
            Matrix4f floor = new Matrix4f();
            ClothBones both = ClothBones.of(new String[] {"root", "floor"}, new Matrix4f[] {rig.root, floor});
            for (int frame = 0; frame < 60; frame++) {
                floor.translation(frame * 0.01f, 0, 0);
                simulation.prepare(FRAME, rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
                simulation.simulate(both);
            }
            float[] x = simulation.positions(), rest = simulation.build().positions;
            float sum = 0;
            for (int i = 0; i < simulation.particleCount(); i++) {
                sum += x[3 * i] - rest[3 * i];
            }
            moved[run] = sum / simulation.particleCount();
        }
        assertTrue(moved[0] > 0.3f, "with friction the cloth rides the floor: " + moved[0]);
        assertTrue(Math.abs(moved[1]) < 0.05f, "without, it stays: " + moved[1]);
    }

    /** Continuous collision stops a particle that would cross a thin board within one step; without it, it tunnels. */
    @Test
    void continuousCollisionStopsWhatWouldTunnel() {
        float[] lowest = new float[2];
        for (int run = 0; run < 2; run++) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(3, 3, 0.4f, 0.4f, true, 0));
            ClothAsset asset = ClothFixtures.allFree(mesh, 5);
            ClothFixtures.noMaterial(asset.config);
            ClothFixtures.noAir(asset.config);
            asset.config.damping = 0;
            asset.config.friction = 0;
            asset.config.useCcd = run == 0;
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            simulation.setPhysicsAsset(
                    ClothFixtures.bodyWith(PhysicsShape.box(1, 0.02f, 1).at(0, -0.5f, 0.2f)));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.gravity.zero();
            rig.step(simulation, FRAME);
            for (int i = 0; i < simulation.particleCount(); i++) {
                simulation.v[3 * i + 1] = -60; // over a block a frame
            }
            rig.step(simulation, FRAME);
            lowest[run] = Float.MAX_VALUE;
            for (int i = 0; i < simulation.particleCount(); i++) {
                lowest[run] = Math.min(lowest[run], simulation.positions()[3 * i + 1]);
            }
        }
        // to within a tenth of the extra push a swept contact gets, so a contact without it shows
        assertEquals(
                -0.48f + 0.01f + ClothColliders.POINT_ON_PLANE,
                lowest[0],
                ClothColliders.POINT_ON_PLANE / 10,
                "stopped on the board's top");
        assertTrue(lowest[1] < -1f, "straight through without: " + lowest[1]);
    }

    /**
     * Pressure pushes along the front for a positive value and towards the back for a negative one (UE's tooltip), and
     * wind pushes the cloth along with it — each as hard as UE's {@code FVelocityAndPressureField} says
     * ({@code VelocityField.h:228-240}, applied at {@code :115-124}): a triangle's force is {@code Area · Cp · N} for
     * pressure and {@code ρ/4 · 2·Area · ((Cd − Cl)(v·N) v + Cl |v|² N)} for the air (the outer pair, signs turned, for
     * air from behind), the whole of it to each of its three particles. A particle's mass is a third of its triangles'
     * area times the density, so on the still, flat sheet of the first frame every free particle is pushed at
     * {@code 3 · Cp / density}, and by the wind (drag and lift alike, so only the lift's term is left) at
     * {@code 1.5 · ρ · Cl · |v|² / density}, whatever its triangles.
     */
    @Test
    void pressureAndWindPushTheWayUeSays() {
        for (float pressure : new float[] {5, -5}) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, false, 0)); // front +Z
            ClothAsset asset = ClothFixtures.allFree(mesh, 0.5f);
            ClothFixtures.noAir(asset.config);
            asset.config.pressure.set(pressure, pressure);
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.gravity.zero();
            rig.step(simulation, FRAME);
            float expected = 3 * pressure / asset.config.density;
            for (int i = 0; i < simulation.particleCount(); i++) {
                assertEquals(0, simulation.a[3 * i], 1e-4f, "pressure " + pressure + ", particle " + i + ": x");
                assertEquals(0, simulation.a[3 * i + 1], 1e-4f, "y");
                assertEquals(expected, simulation.a[3 * i + 2], Math.abs(expected) * 1e-4f, "particle " + i + ": z");
            }
            for (int frame = 1; frame < 30; frame++) {
                rig.step(simulation, FRAME);
            }
            float mean = meanOffset(simulation, 2);
            assertTrue(Math.signum(mean) == Math.signum(pressure), "pressure " + pressure + " moved the sheet " + mean);
        }
        for (float wind : new float[] {8, -8}) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, false, 0));
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.wind.set(0, 0, wind);
            rig.step(simulation, FRAME);
            float lift = asset.config.lift.low;
            assertEquals(asset.config.drag.low, lift, "drag and lift alike, so the drag's term is nothing");
            float expected = Math.signum(wind)
                    * 1.5f
                    * ClothSimulation.FLUID_DENSITY
                    * lift
                    * wind
                    * wind
                    / asset.config.density;
            for (int i = 0; i < simulation.particleCount(); i++) {
                float want = i < 4 ? 0 : expected; // the pinned row has no inverse mass
                assertEquals(want, simulation.a[3 * i + 2], Math.abs(expected) * 1e-4f, "wind " + wind + ", " + i);
                assertEquals(0, simulation.a[3 * i], 1e-4f, "across: " + i);
            }
            for (int frame = 1; frame < 60; frame++) {
                rig.step(simulation, FRAME);
            }
            float mean = meanOffset(simulation, 2);
            assertTrue(Math.signum(mean) == Math.signum(wind) && Math.abs(mean) > 0.05f, "wind " + wind + ": " + mean);
        }
    }

    private static float meanOffset(ClothSimulation simulation, int axis) {
        float[] x = simulation.positions(), anim = simulation.animatedPositions();
        float sum = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            sum += x[3 * i + axis] - anim[3 * i + axis];
        }
        return sum / simulation.particleCount();
    }

    /** A full anim drive holds every particle on the animation; a partial one only pulls towards it. */
    @Test
    void theAnimDrivePullsTowardsTheAnimation() {
        float[] worst = new float[3];
        float[] stiffness = {1, 0.6f, 0};
        for (int run = 0; run < 3; run++) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
            ClothAsset asset = ClothFixtures.allFree(mesh, 1);
            asset.config.animDriveStiffness.set(stiffness[run], stiffness[run]);
            asset.config.animDriveDamping.set(0, 0);
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            for (int frame = 0; frame < 60; frame++) {
                rig.step(simulation, FRAME);
            }
            for (int i = 0; i < simulation.particleCount(); i++) {
                worst[run] = Math.max(
                        worst[run],
                        ClothFixtures.distance(simulation.positions(), i, simulation.animatedPositions(), i));
            }
        }
        assertEquals(0, worst[0], 1e-6f);
        assertTrue(worst[1] > 1e-4f && worst[1] < worst[2] * 0.5f, worst[1] + " against " + worst[2]);
    }

    /**
     * Bending elements rest at the authored fold times {@code 1 − flatness} (UE's legacy rest angles): flatness 1 lays a
     * fold out flat, 0 keeps it.
     */
    @Test
    void bendingElementsRestAtTheFoldTimesOneMinusFlatness() {
        // two triangles on the edge 0-1, folded 90 degrees
        SubMesh hinge = new SubMesh(
                0,
                new float[] {0, 0, 0, 0, 1, 0, 0.6f, 0.5f, 0, 0, 0.5f, 0.6f},
                new float[12],
                new float[8],
                null,
                new byte[16],
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                new int[] {0, 1, 2, 1, 0, 3});
        Mesh mesh = ClothFixtures.mesh(hinge);
        float folded = 0;
        for (float flatness : new float[] {0, 0.5f, 1}) {
            ClothAsset asset = ClothAsset.create("test:hinge", mesh, 0, -1);
            asset.enabledMask(ClothTarget.MAX_DISTANCE).values = new float[] {0, 0, 1, 1};
            asset.config.useBendingElements = true;
            asset.config.flatnessRatio.set(flatness, flatness);
            ClothBuild build = ClothBuild.of(asset, mesh, null);
            assertEquals(1, build.elementRestAngle.length);
            float authored = ClothSimulation.dihedral(build.positions, build.elements, 0);
            if (flatness == 0) {
                folded = authored;
                assertEquals(Math.PI / 2, Math.abs(authored), 1e-5);
            }
            assertEquals((1 - flatness) * authored, build.elementRestAngle[0], 1e-6f);

            ClothSimulation simulation = new ClothSimulation(build);
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.gravity.zero();
            for (int frame = 0; frame < 240; frame++) {
                rig.step(simulation, FRAME);
            }
            float angle = ClothSimulation.dihedral(simulation.positions(), build.elements, 0);
            assertEquals(build.elementRestAngle[0], angle, 0.05f, "flatness " + flatness);
        }
        assertTrue(folded != 0);
    }

    /**
     * With no inertia let through (velocity scales 0), the reference bone's motion is applied as one rigid carry: a
     * hanging cloth turned and moved with its bone keeps hanging exactly beneath it. With the default 0.75 it lags.
     */
    @Test
    void aZeroVelocityScaleCarriesTheClothRigidlyWithItsBone() {
        float[] lag = new float[2];
        for (int run = 0; run < 2; run++) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(5, 6, 1, 1, false, 0));
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 5);
            if (run == 0) {
                asset.config.linearVelocityScale.set(0);
                asset.config.angularVelocityScale = 0;
                // UE's FullScale fictitious force spins out of the whole turn whatever the scales; switched off here
                asset.config.fictitiousForces = ClothConfig.FictitiousForces.NONE;
            }
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            for (int frame = 0; frame < 40; frame++) {
                rig.root.translation(frame * 0.1f, 0, 0).rotate(new Quaternionf().rotationAxis(frame * 0.08f, 0, 1, 0));
                rig.step(simulation, FRAME);
            }
            for (int i = 0; i < simulation.particleCount(); i++) {
                lag[run] = Math.max(
                        lag[run], ClothFixtures.distance(simulation.positions(), i, simulation.animatedPositions(), i));
            }
        }
        assertEquals(0, lag[0], 2e-4f, "carried rigidly");
        assertTrue(lag[1] > 0.02f, "with inertia it lags: " + lag[1]);
    }

    /**
     * A teleport carries everything rigidly with the reference bone: the shape and the velocities come out moved and
     * turned, nothing else. Checked against a twin that did not move, with no gravity so turning the cloth is a
     * symmetry, and the bone holding still on the teleport frame — a teleport also drops whatever the bone itself did
     * that frame (UE), which the twin would feel.
     */
    @Test
    void aTeleportCarriesShapeAndVelocityRigidly() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(5, 6, 1, 1, true, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 5);
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        ClothSimulation moved = new ClothSimulation(build), still = new ClothSimulation(build);
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        Matrix4f jump = new Matrix4f().translation(20, 3, -7).rotate(new Quaternionf().rotationAxis(1.3f, 0, 1, 0));
        for (int frame = 0; frame < 31; frame++) {
            float t = Math.min(frame, 29) * FRAME;
            rig.root.translation(0.4f * (float) Math.sin(t * 7), 0.2f * (float) Math.cos(t * 5), 0);
            boolean teleport = frame == 30;
            if (teleport) {
                moved.teleport();
            }
            moved.prepare(FRAME, frame >= 30 ? jump : rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
            moved.simulate(rig.bones);
            still.prepare(FRAME, rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
            still.simulate(rig.bones);
            if (teleport) {
                assertEquals(ClothSimulation.TeleportMode.TELEPORT, moved.lastTeleportMode());
                Vector3f expected = new Vector3f(), velocity = new Vector3f();
                float[] a = moved.positions(), b = still.positions(), va = moved.velocities(), vb = still.velocities();
                float fastest = 0;
                for (int i = 0; i < build.particleCount(); i++) {
                    jump.transformPosition(b[3 * i], b[3 * i + 1], b[3 * i + 2], expected);
                    assertEquals(expected.x, a[3 * i], 2e-4f, "particle " + i);
                    assertEquals(expected.y, a[3 * i + 1], 2e-4f);
                    assertEquals(expected.z, a[3 * i + 2], 2e-4f);
                    jump.transformDirection(vb[3 * i], vb[3 * i + 1], vb[3 * i + 2], velocity);
                    assertEquals(velocity.x, va[3 * i], 2e-3f);
                    assertEquals(velocity.y, va[3 * i + 1], 2e-3f);
                    assertEquals(velocity.z, va[3 * i + 2], 2e-3f);
                    fastest = Math.max(fastest, velocity.length());
                }
                assertTrue(fastest > 0.1f, "the cloth was moving, so carrying velocity was tested: " + fastest);
            }
        }
    }

    /** A reset puts the cloth back on this frame's skinned pose, at rest, and still simulates the frame. */
    @Test
    void aResetReturnsToTheSkinnedPoseAtRest() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(5, 6, 1, 1, true, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 5);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        for (int frame = 0; frame < 30; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] x = simulation.positions(), anim = simulation.animatedPositions();
        assertTrue(ClothFixtures.distance(x, 29, anim, 29) > 0.2f, "the cloth had swung away from the pose");
        rig.root.translation(0.3f, 0, 0);
        rig.gravity.zero();
        simulation.teleportAndReset();
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT_AND_RESET, simulation.lastTeleportMode());
        float[] v = simulation.velocities();
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertEquals(0, ClothFixtures.distance(x, i, anim, i), 1e-5f, "particle " + i + " on the pose");
            assertEquals(0, new Vector3f(v[3 * i], v[3 * i + 1], v[3 * i + 2]).length(), 1e-4f, "and at rest");
        }
    }

    /** The reference bone jumping further than the threshold in one frame teleports and resets by itself (UE). */
    @Test
    void aBigJumpOfTheReferenceBoneTeleportsAndResets() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
        ClothSimulation simulation =
                new ClothSimulation(ClothBuild.of(ClothFixtures.pinnedFirstRow(mesh, 4), mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.step(simulation, FRAME);
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.NONE, simulation.lastTeleportMode());
        rig.root.translation(2.5f, 0, 0);
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.NONE, simulation.lastTeleportMode(), "2.5 blocks is not a jump");
        rig.root.translation(6f, 0, 0);
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT_AND_RESET, simulation.lastTeleportMode());
        simulation.setResetAfterTeleport(false);
        rig.root.translation(10f, 0, 0);
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT, simulation.lastTeleportMode());
        // and a long frame teleports without resetting
        rig.step(simulation, 0.06f);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT, simulation.lastTeleportMode());
    }

    /**
     * In Unreal's order: the jump check first, on what was forced; then the body's own teleport, which raises the frame
     * to a teleport and no further; then the long frame. A body teleported past the distance resets as one that simply
     * jumped there does; teleported a block, it is carried over. A forced teleport stands in for the check, as
     * {@code ForceClothNextUpdateTeleport} does before {@code CheckClothTeleport}. A long frame that also jumped resets.
     */
    @Test
    void theJumpCheckComesBeforeTheBodysTeleportAndTheLongFrame() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
        ClothSimulation simulation =
                new ClothSimulation(ClothBuild.of(ClothFixtures.pinnedFirstRow(mesh, 4), mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.step(simulation, FRAME);
        rig.step(simulation, FRAME);
        rig.root.translation(6f, 0, 0);
        simulation.movedByTeleport();
        rig.step(simulation, FRAME);
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                simulation.lastTeleportMode(),
                "teleported past the distance: reset");
        rig.root.translation(7f, 0, 0);
        simulation.movedByTeleport();
        rig.step(simulation, FRAME);
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT, simulation.lastTeleportMode(), "teleported a block: carried");
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.NONE, simulation.lastTeleportMode(), "and only that frame");
        simulation.setResetAfterTeleport(false);
        rig.root.translation(20f, 0, 0);
        simulation.movedByTeleport();
        rig.step(simulation, FRAME);
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT,
                simulation.lastTeleportMode(),
                "past the distance with no reset after a teleport: carried");
        simulation.setResetAfterTeleport(true);
        rig.root.translation(30f, 0, 0);
        simulation.teleport();
        rig.step(simulation, FRAME);
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT,
                simulation.lastTeleportMode(),
                "a forced teleport stands in for the check");
        rig.root.translation(40f, 0, 0);
        rig.step(simulation, 0.06f);
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                simulation.lastTeleportMode(),
                "a long frame that jumped too: the check came first");
        // a frame with no time takes nothing up: the body's teleport waits for the next stepped one
        rig.root.translation(41f, 0, 0);
        simulation.movedByTeleport();
        rig.step(simulation, 0);
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT, simulation.lastTeleportMode());
    }

    /**
     * A threshold of 0 or less is no check (UE's {@code ComputeTeleportDistanceThresholdSquared} and its rotation twin):
     * at 0 and at -1 neither an ordinary frame nor a jump of six blocks teleports; at 0.001 a step of a centimetre does.
     */
    @Test
    void aTeleportThresholdOfZeroOrLessChecksNothing() {
        for (float threshold : new float[] {0f, -1f}) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
            ClothSimulation simulation =
                    new ClothSimulation(ClothBuild.of(ClothFixtures.pinnedFirstRow(mesh, 4), mesh, null));
            simulation.setTeleportDistanceThreshold(threshold);
            simulation.setTeleportRotationThreshold(threshold);
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.step(simulation, FRAME);
            for (int frame = 0; frame < 5; frame++) {
                rig.root.translation(0.01f * frame, 0, 0);
                rig.step(simulation, FRAME);
                assertEquals(
                        ClothSimulation.TeleportMode.NONE,
                        simulation.lastTeleportMode(),
                        "at " + threshold + ", an ordinary frame is not a teleport");
            }
            rig.root.translation(6f, 0, 0).rotateY((float) Math.PI);
            rig.step(simulation, FRAME);
            assertEquals(
                    ClothSimulation.TeleportMode.NONE,
                    simulation.lastTeleportMode(),
                    "at " + threshold + ", no jump is looked for at all");
        }
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
        ClothSimulation tight = new ClothSimulation(ClothBuild.of(ClothFixtures.pinnedFirstRow(mesh, 4), mesh, null));
        tight.setTeleportDistanceThreshold(0.001f);
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.step(tight, FRAME);
        rig.root.translation(0.01f, 0, 0);
        rig.step(tight, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT_AND_RESET, tight.lastTeleportMode(), "and above 0 it is");
    }

    /**
     * The same cloth swings and rests alike at 30, 60 and 144 fps: UE's iterations follow the frame rate and its
     * stiffness is rescaled to the substep.
     *
     * <p>Two things UE does that this has to step round, both kept. Its time-step smoother starts at 1/30 s
     * ({@code ChaosClothingSimulationSolver.cpp:118}), so a fresh cloth at 144 fps lives a quarter of a second extra over
     * its first frames; the swing is timed from after a second of settling. And a soft cloth without tethers sags by
     * PBD's {@code g dt²} per step, more at low frame rates — UE's stiffness scaling evens out convergence, not that — so
     * the shapes compared are the default cloth's, held by its tethers.
     */
    @Test
    void theClothDoesNotDependOnTheFrameRate() {
        int[] rates = {30, 60, 144};
        float[][] swinging = new float[3][], resting = new float[3][];
        for (int r = 0; r < rates.length; r++) {
            swinging[r] = hang(rates[r], 0.4f);
            resting[r] = hang(rates[r], 8);
        }
        float swing = 0, rest = 0;
        for (int r = 1; r < rates.length; r++) {
            for (int i = 0; i < swinging[0].length / 3; i++) {
                swing = Math.max(swing, ClothFixtures.distance(swinging[0], i, swinging[r], i));
                rest = Math.max(rest, ClothFixtures.distance(resting[0], i, resting[r], i));
            }
        }
        System.out.printf(
                "[cloth] 30 / 60 / 144 fps: 0.4 s into the swing they differ by %.4f, at rest by %.4f blocks%n",
                swing, rest);
        assertTrue(swinging[0][3 * 53 + 1] < -0.3f, "0.4 s in, the far edge has swung well down");
        assertTrue(rest < 0.01f, "resting shapes differ by " + rest);
        assertTrue(swing < 0.1f, "0.4 s into the swing they differ by " + swing);
    }

    /** A second without gravity for the time-step smoother to settle, then {@code seconds} of falling. */
    private static float[] hang(int rate, float seconds) {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(6, 9, 1, 1, true, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 6);
        asset.config.maxDistance.set(0, 3);
        asset.config.damping = 0.1f;
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        for (int frame = 0; frame < rate; frame++) {
            rig.step(simulation, 1f / rate);
        }
        rig.gravity.set(0, -9.80665f, 0);
        int frames = Math.round(rate * seconds);
        for (int frame = 0; frame < frames; frame++) {
            rig.step(simulation, 1f / rate);
        }
        return simulation.positions().clone();
    }

    /** Absurd frames — huge steps, teleports across the world, spinning bones, gale-force gravity — stay finite. */
    @Test
    void violentFramesStayFinite() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(6, 6, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 6);
        asset.config.useBendingElements = true;
        asset.config.localDamping = 0.3f;
        asset.config.pressure.set(4, 4);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        simulation.setPhysicsAsset(
                ClothFixtures.bodyWith(PhysicsShape.capsule(0.2f, 0.3f).at(0, -0.4f, -0.1f)));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        Random random = new Random(7);
        for (int frame = 0; frame < 300; frame++) {
            rig.root
                    .translation(
                            random.nextFloat() * 200 - 100, random.nextFloat() * 50, random.nextFloat() * 200 - 100)
                    .rotate(new Quaternionf()
                            .rotationAxis(
                                    random.nextFloat() * 20,
                                    random.nextFloat(),
                                    random.nextFloat() + 0.1f,
                                    random.nextFloat()))
                    .scale(0.2f + random.nextFloat() * 3);
            rig.gravity.set(random.nextFloat() * 2000 - 1000, -random.nextFloat() * 2000, 0);
            rig.wind.set(random.nextFloat() * 300, 0, random.nextFloat() * 300);
            float dt = random.nextFloat() < 0.2f ? random.nextFloat() * 2 : random.nextFloat() / 30;
            rig.step(simulation, dt);
            assertTrue(ClothFixtures.finite(simulation.positions()), "frame " + frame);
            assertTrue(ClothFixtures.finite(simulation.velocities()), "frame " + frame);
            assertTrue(ClothFixtures.finite(simulation.normals()), "frame " + frame);
        }
    }

    /**
     * Local damping removes motion relative to the cloth's own rigid motion and nothing else: a rigid spin survives a
     * frame untouched. UE's code adds {@code c (R × ω)} where Müller's local damping has {@code c (ω × R)}, which damps a
     * rigid spin at twice the rate; we use Müller's (design doc 72 §4.4).
     */
    @Test
    void localDampingLeavesARigidSpinAlone() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 10);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.damping = 0;
        asset.config.localDamping = 0.5f;
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        rig.step(simulation, FRAME);

        // a rigid spin about the sheet's centre (all masses equal here only by symmetry of the grid's areas)
        Vector3f centre = centreOfMass(simulation);
        Vector3f omega = new Vector3f(0.3f, 2, -0.5f);
        Vector3f r = new Vector3f(), spin = new Vector3f();
        float[] x = simulation.positions();
        for (int i = 0; i < simulation.particleCount(); i++) {
            r.set(x[3 * i], x[3 * i + 1], x[3 * i + 2]).sub(centre);
            omega.cross(r, spin);
            simulation.v[3 * i] = spin.x + 0.2f; // and a drift, which local damping also leaves alone
            simulation.v[3 * i + 1] = spin.y;
            simulation.v[3 * i + 2] = spin.z;
        }
        float[] before = simulation.v.clone();
        rig.step(simulation, FRAME);
        for (int i = 0; i < before.length; i++) {
            assertEquals(before[i], simulation.v[i], 2e-4f, "component " + i);
        }

        // while motion that is not rigid is damped
        for (int i = 0; i < simulation.particleCount(); i++) {
            simulation.v[3 * i] = x[3 * i] - centre.x; // spreading out
            simulation.v[3 * i + 1] = 0;
            simulation.v[3 * i + 2] = 0;
        }
        before = simulation.v.clone();
        rig.step(simulation, FRAME);
        for (int i = 0; i < simulation.particleCount(); i++) {
            if (Math.abs(before[3 * i]) > 0.1f) {
                assertTrue(Math.abs(simulation.v[3 * i]) < Math.abs(before[3 * i]) * 0.6f, "particle " + i);
            }
        }
    }

    private static Vector3f centreOfMass(ClothSimulation simulation) {
        Vector3f centre = new Vector3f();
        float total = 0;
        float[] x = simulation.positions();
        for (int i = 0; i < simulation.particleCount(); i++) {
            centre.add(x[3 * i] * simulation.m[i], x[3 * i + 1] * simulation.m[i], x[3 * i + 2] * simulation.m[i]);
            total += simulation.m[i];
        }
        return centre.div(total);
    }

    /** Suspended, the cloth is not stepped but goes where its reference bone goes; resuming teleports (UE). */
    @Test
    void aSuspendedClothFollowsItsBoneAndResumesWithATeleport() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
        ClothSimulation simulation =
                new ClothSimulation(ClothBuild.of(ClothFixtures.pinnedFirstRow(mesh, 4), mesh, null));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        for (int frame = 0; frame < 20; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] before = simulation.positions().clone();
        int stepped = simulation.framesSimulated();
        simulation.suspend();
        rig.root.translation(1, 0, 0);
        rig.step(simulation, FRAME);
        assertEquals(stepped, simulation.framesSimulated());
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertEquals(before[3 * i] + 1, simulation.positions()[3 * i], 1e-5f);
            assertEquals(before[3 * i + 1], simulation.positions()[3 * i + 1], 1e-5f);
        }
        simulation.resume();
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT, simulation.lastTeleportMode());
    }

    /**
     * Suspended for two seconds while the body walks eight blocks and turns a quarter, then resumed with the body still:
     * the cloth carries on from where its bone is, as it hung, and the walk does not arrive as one frame's motion — not
     * in the particles, not in the animation's own velocity, not in the colliders. UE leaves the solver alone while
     * suspended, and the resuming teleport carries everything over by the whole time away at once.
     */
    @Test
    void aClothResumedAfterAWalkCarriesOnWithoutAJerk() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 5, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
        asset.config.damping = 0.1f;
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        simulation.setPhysicsAsset(
                ClothFixtures.bodyWith(PhysicsShape.box(0.4f, 0.4f, 0.1f).at(0, -0.5f, -0.3f)));
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        for (int frame = 0; frame < 120; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] before = simulation.positions().clone();
        simulation.suspend();
        for (int frame = 1; frame <= 120; frame++) {
            float t = frame / 120f;
            rig.root.translation(8 * t, 0, 0).rotate(new Quaternionf().rotationY((float) Math.PI / 2 * t));
            rig.step(simulation, FRAME);
        }
        simulation.resume();
        rig.step(simulation, FRAME);
        assertEquals(ClothSimulation.TeleportMode.TELEPORT, simulation.lastTeleportMode());
        Vector3f expected = new Vector3f();
        float place = 0, fastest = 0, animation = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            rig.root.transformPosition(before[3 * i], before[3 * i + 1], before[3 * i + 2], expected);
            place = Math.max(
                    place,
                    expected.distance(
                            simulation.positions()[3 * i],
                            simulation.positions()[3 * i + 1],
                            simulation.positions()[3 * i + 2]));
            fastest = Math.max(fastest, length(simulation.v, i));
            animation = Math.max(animation, length(simulation.animVelocity, i));
        }
        ClothColliders colliders = simulation.colliders();
        float collider = 0;
        for (int c = 0; c < colliders.count(); c++) {
            collider = Math.max(collider, length(colliders.v, c));
        }
        assertTrue(place < 0.02f, "it hangs where it hung, carried with its bone: off by " + place);
        assertTrue(fastest < 0.5f, "nothing was thrown: fastest particle " + fastest);
        assertTrue(animation < 0.5f, "the animation did not jump either: " + animation);
        assertTrue(collider < 0.5f, "nor did the collider sweep across: " + collider);
    }

    private static float length(float[] xyz, int i) {
        return (float)
                Math.sqrt(xyz[3 * i] * xyz[3 * i] + xyz[3 * i + 1] * xyz[3 * i + 1] + xyz[3 * i + 2] * xyz[3 * i + 2]);
    }

    /**
     * Colliders are told apart by their shape: one whose bone is scaled away is out of the frame but keeps its place, so
     * the next one does not take over its past (and a velocity from where the other was); back, it starts without a
     * past; and a physics asset swapped in starts its colliders afresh.
     */
    @Test
    void aColliderKeepsItsPlaceWhileAnotherIsScaledAway() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(3, 3, 0.4f, 0.4f, true, 0));
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(ClothFixtures.allFree(mesh, 1), mesh, null));
        PhysicsAsset physics = new PhysicsAsset();
        physics.bodies.add(ClothFixtures.bodyWith(PhysicsShape.sphere(0.1f).at(-3, 0, 0))
                .bodies
                .get(0));
        physics.bodies.add(ClothFixtures.bodyWith(PhysicsShape.sphere(0.1f).at(3, 0, 0))
                .bodies
                .get(0));
        physics.bodies.get(0).bone = "a";
        physics.bodies.get(1).bone = "b";
        simulation.setPhysicsAsset(physics);
        Matrix4f root = new Matrix4f(), a = new Matrix4f(), b = new Matrix4f();
        ClothBones bones = ClothBones.of(new String[] {"root", "a", "b"}, new Matrix4f[] {root, a, b});
        Vector3f gravity = new Vector3f(), wind = new Vector3f();
        Matrix4f modelToSim = new Matrix4f();
        for (int frame = 0; frame < 5; frame++) {
            simulation.prepare(FRAME, modelToSim, 0, 0, 0, gravity, wind);
            simulation.simulate(bones);
        }
        ClothColliders colliders = simulation.colliders();
        assertEquals(2, colliders.count());

        a.scaling(0);
        simulation.prepare(FRAME, modelToSim, 0, 0, 0, gravity, wind);
        simulation.simulate(bones);
        assertEquals(2, colliders.count(), "the hidden one keeps its place");
        assertTrue(!colliders.active(0) && colliders.active(1));
        assertEquals(0f, length(colliders.v, 1), 1e-4f, "the one that stood still is still");

        a.translation(0, 4, 0); // shown again somewhere else
        simulation.prepare(FRAME, modelToSim, 0, 0, 0, gravity, wind);
        simulation.simulate(bones);
        assertTrue(colliders.active(0));
        assertEquals(0f, length(colliders.v, 0), 1e-4f, "back, it has no past to have come from");

        simulation.setPhysicsAsset(
                ClothFixtures.bodyWith(PhysicsShape.sphere(0.1f).at(0, -3, 0)));
        simulation.prepare(FRAME, modelToSim, 0, 0, 0, gravity, wind);
        simulation.simulate(ClothBones.of(new String[] {"root"}, new Matrix4f[] {root}));
        assertEquals(1, colliders.count());
        assertEquals(0f, length(colliders.v, 0), 1e-4f, "a new physics asset's collider starts without a past");
    }

    /**
     * Hiding the bone the cloth hangs from by scaling it to 0 leaves no direction to read off it; its last one stands
     * (UE's transform keeps its rotation at zero scale). Whichever way the hidden bone faced, the cloth does the same,
     * turned: no quarter turn felt on hiding and again on showing.
     */
    @Test
    void hidingTheReferenceBoneByScaleTurnsNothing() {
        // the sheet hangs off two bones under a chest, so the chest is the bone it hangs from (the reference) while
        // its particles are skinned by the other two: hiding the chest alone changes nothing but what is read off it
        Skeleton skeleton = new Skeleton(
                new Joint[] {
                    new Joint("root", -1), new Joint("chest", 0), new Joint("cape_l", 1), new Joint("cape_r", 1)
                },
                identityBind(4));
        SubMesh sheet = ClothFixtures.sheet(4, 5, 1, 1, false, 0);
        for (int v = 0; v < sheet.vertexCount(); v++) {
            sheet.joints()[4 * v] = (byte) (sheet.positions()[3 * v] < 0 ? 1 : 2);
        }
        Mesh mesh = new Mesh(
                "cape",
                new String[] {"chest", "cape_l", "cape_r"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f(), new Matrix4f()},
                new SubMesh[] {sheet});
        float[][] result = new float[2][];
        for (int run = 0; run < 2; run++) {
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
            // UE's lift flips with the sign of the air's speed across the surface, which a sway in the sheet's
            // own plane leaves at a rounding error either way: no air, so turning the scene is a symmetry
            ClothFixtures.noAir(asset.config);
            ClothBuild build = ClothBuild.of(asset, mesh, skeleton);
            assertEquals("chest", build.referenceBone());
            ClothSimulation simulation = new ClothSimulation(build);
            Matrix4f chest = new Matrix4f(), left = new Matrix4f(), right = new Matrix4f();
            ClothBones bones =
                    ClothBones.of(new String[] {"chest", "cape_l", "cape_r"}, new Matrix4f[] {chest, left, right});
            Vector3f gravity = new Vector3f(0, -9.80665f, 0), wind = new Vector3f();
            Quaternionf facing = new Quaternionf().rotationY(run == 0 ? 0 : (float) Math.PI / 2);
            for (int frame = 0; frame < 60; frame++) {
                float hidden = frame >= 30 && frame < 36 ? 0 : 1;
                // a sway along the body's own X, whichever way it faces
                Vector3f sway = facing.transform(new Vector3f(0.3f * (float) Math.sin(frame * 0.2f), 0, 0));
                chest.translationRotateScale(
                        sway.x, sway.y, sway.z, facing.x, facing.y, facing.z, facing.w, hidden, hidden, hidden);
                left.translationRotate(sway.x, sway.y, sway.z, facing);
                right.set(left);
                simulation.prepare(FRAME, new Matrix4f(), 0, 0, 0, gravity, wind);
                simulation.simulate(bones);
            }
            float[] x = simulation.positions().clone();
            Quaternionf back = new Quaternionf(facing).conjugate();
            Vector3f at = new Vector3f();
            for (int i = 0; i < simulation.particleCount(); i++) {
                back.transform(at.set(x[3 * i], x[3 * i + 1], x[3 * i + 2]));
                x[3 * i] = at.x;
                x[3 * i + 1] = at.y;
                x[3 * i + 2] = at.z;
            }
            result[run] = x;
        }
        float worst = 0;
        for (int i = 0; i < result[0].length / 3; i++) {
            worst = Math.max(worst, ClothFixtures.distance(result[0], i, result[1], i));
        }
        assertTrue(worst < 1e-3f, "turned, the cloth went " + worst + " another way");
    }

    private static LocalPose identityBind(int joints) {
        LocalPose bind = new LocalPose(joints);
        bind.identity();
        return bind;
    }

    /**
     * A frame with no time but a new pose — a paused preview scrubbed — carries the cloth with its bone as it hangs, as a
     * teleport would, its pinned particles on their bones: the body does not walk out of its cape.
     */
    @Test
    void aFrameWithNoTimeCarriesTheClothWithItsBone() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 5, 1, 1, false, 0));
        ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, 4);
        asset.config.damping = 0.1f;
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        ClothSimulation simulation = new ClothSimulation(build);
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.wind.set(0, 0, 3);
        for (int frame = 0; frame < 120; frame++) {
            rig.step(simulation, FRAME);
        }
        float[] before = simulation.positions().clone();
        int stepped = simulation.framesSimulated();
        Matrix4f scrubbed = new Matrix4f().translation(1, 0.2f, 0.5f).rotateY(0.6f);
        rig.root.set(scrubbed);
        rig.step(simulation, 0);
        assertEquals(stepped, simulation.framesSimulated(), "no time, no step");
        Vector3f expected = new Vector3f();
        for (int i = 0; i < simulation.particleCount(); i++) {
            scrubbed.transformPosition(before[3 * i], before[3 * i + 1], before[3 * i + 2], expected);
            assertEquals(expected.x, simulation.positions()[3 * i], 1e-4f, "particle " + i);
            assertEquals(expected.y, simulation.positions()[3 * i + 1], 1e-4f, "particle " + i);
            assertEquals(expected.z, simulation.positions()[3 * i + 2], 1e-4f, "particle " + i);
        }
        for (int i = 0; i < 4; i++) {
            scrubbed.transformPosition(
                    build.positions[3 * i], build.positions[3 * i + 1], build.positions[3 * i + 2], expected);
            assertEquals(
                    0f,
                    expected.distance(
                            simulation.positions()[3 * i],
                            simulation.positions()[3 * i + 1],
                            simulation.positions()[3 * i + 2]),
                    1e-5f,
                    "pinned particle " + i + " on its bone");
        }
    }

    /**
     * The simulation's origin is only a re-centring: a million blocks out it gives the same numbers, and moving it while
     * the model stays put in the level gives no inertia (UE's local space).
     */
    @Test
    void theOriginIsOnlyARecentring() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(4, 4, 1, 1, true, 0));
        ClothBuild build = ClothBuild.of(ClothFixtures.pinnedFirstRow(mesh, 4), mesh, null);
        ClothSimulation near = new ClothSimulation(build),
                far = new ClothSimulation(build),
                sliding = new ClothSimulation(build);
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        Matrix4f slidingModel = new Matrix4f();
        float shift = 0;
        for (int frame = 0; frame < 60; frame++) {
            near.prepare(FRAME, rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
            near.simulate(rig.bones);
            far.prepare(FRAME, rig.modelToSim, 1.0e6, 64, -1.0e6, rig.gravity, rig.wind);
            far.simulate(rig.bones);
            // the origin walks away while the model stays where it was in the level
            shift = frame * 0.37f;
            slidingModel.translation(-shift, 0, 0);
            sliding.prepare(FRAME, slidingModel, shift, 0, 0, rig.gravity, rig.wind);
            sliding.simulate(rig.bones);
        }
        float[] a = near.positions(), b = far.positions(), c = sliding.positions();
        for (int i = 0; i < a.length; i++) {
            assertEquals(a[i], b[i], 1e-6f, "far, component " + i);
            assertEquals(a[i], c[i] + (i % 3 == 0 ? shift : 0), 1e-4f, "sliding, component " + i);
        }
    }
}
