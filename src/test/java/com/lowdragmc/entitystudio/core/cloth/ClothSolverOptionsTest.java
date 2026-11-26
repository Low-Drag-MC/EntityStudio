package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The solver's options each against a number worked out here from UE's formula, not read off the solver: the three mass
 * modes and the least mass, the gravity scale and the two gravity overrides, drag and lift on one triangle from in front
 * and from behind, the four velocity clamps one at a time, a partial velocity scale in each of the three spaces it is
 * measured in, the centrifugal force of each fictitious forces model, and continuous collision against every kind of
 * collider. Each with a control that the option moves away from.
 *
 * <p>Most are on cloths whose particles are bound by nothing — no edges, no air, no damping — so what a particle does in
 * a frame is the option alone. The bone-motion ones first run the cloth still until the solver's smoothed time step has
 * settled on the frame's, so the scales are not stretched by the smoothing (UE's {@code CalculateClampedVelocityScale}
 * divides by it).
 */
class ClothSolverOptionsTest {

    private static final float FRAME = 1 / 60f;

    // ---- the masses ----

    /**
     * Two triangles of areas 2 and 1 — {@code (0,0,0) (2,0,0) (2,0,2)} and {@code (0,0,0) (2,0,2) (0,0,1)} — so the four
     * particles carry a third of the area of each of their triangles: 1, ⅔, 1 and ⅓ square blocks. Density 0.35 makes
     * those 0.35, 0.2333, 0.35, 0.1167 kg; Total 1.5 spreads 1.5 kg over the 3 square blocks, 0.5 a square block;
     * Uniform 0.05 is 0.05 each; and a least mass of 0.2 lifts only what is under it (UE's {@code MinPerParticleMass}).
     */
    @Test
    void eachMassModeWeighsTheParticlesAsUeDoes() {
        Mesh mesh = ClothFixtures.mesh(
                ClothFixtures.triangles(new float[] {0, 0, 0, 2, 0, 0, 2, 0, 2, 0, 0, 1}, 0, 1, 2, 0, 2, 3));
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        // the running cloth's own settings, a copy of the asset's taken as it was built
        ClothConfig config = simulation.config();
        config.density = 0.35f;
        config.totalMass = 1.5f;
        config.uniformMass = 0.05f;
        config.minPerParticleMass = 0.0001f;
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        float[] areas = {1, 2 / 3f, 1, 1 / 3f};

        config.massMode = ClothConfig.MassMode.DENSITY;
        rig.step(simulation, FRAME);
        assertMasses(simulation, "density", 0.35f * areas[0], 0.35f * areas[1], 0.35f * areas[2], 0.35f * areas[3]);
        assertEquals(0.35f * 3, sum(simulation.m), 1e-5f, "density: the density times the whole area");

        config.massMode = ClothConfig.MassMode.TOTAL;
        rig.step(simulation, FRAME);
        assertMasses(simulation, "total", 0.5f * areas[0], 0.5f * areas[1], 0.5f * areas[2], 0.5f * areas[3]);
        assertEquals(1.5f, sum(simulation.m), 1e-5f, "total: the total, whatever the area");

        config.massMode = ClothConfig.MassMode.UNIFORM;
        rig.step(simulation, FRAME);
        assertMasses(simulation, "uniform", 0.05f, 0.05f, 0.05f, 0.05f);

        config.minPerParticleMass = 0.2f;
        rig.step(simulation, FRAME);
        assertMasses(simulation, "uniform under the least", 0.2f, 0.2f, 0.2f, 0.2f);
        config.massMode = ClothConfig.MassMode.DENSITY;
        rig.step(simulation, FRAME);
        assertMasses(simulation, "density, the least lifting the smallest", 0.35f, 0.35f * 2 / 3f, 0.35f, 0.2f);
    }

    private static void assertMasses(ClothSimulation simulation, String what, float... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], simulation.m[i], 1e-5f, what + ": particle " + i + "'s mass");
            assertEquals(1 / expected[i], simulation.invM[i], 1e-3f, what + ": and its inverse");
        }
    }

    private static float sum(float[] values) {
        float sum = 0;
        for (float value : values) {
            sum += value;
        }
        return sum;
    }

    // ---- gravity ----

    /**
     * A free sheet's first frame, starting still: each particle's velocity after it is the gravity it fell by times the
     * frame's time. The world's times the scale; the cloth's own gravity (Use Gravity Override) instead, the scale not
     * applied to it; a gravity set by Enable Gravity Override replaces the world's and is scaled, the cloth's own then
     * left out (UE's {@code ChaosClothingSimulationCloth.cpp:808-812}).
     */
    @Test
    void theGravityScaleAndBothOverridesAreTheGravityItFallsBy() {
        Vector3f world = new Vector3f(0, -9.80665f, 0);
        assertFallsBy("the world's", world, config -> {}, null);
        assertFallsBy("half of it", new Vector3f(world).mul(0.5f), config -> config.gravityScale = 0.5f, null);
        assertFallsBy(
                "its own, unscaled",
                new Vector3f(1, -3, 2),
                config -> {
                    config.gravityScale = 0.5f;
                    config.useGravityOverride = true;
                    config.gravity.set(1, -3, 2);
                },
                null);
        assertFallsBy(
                "the override, scaled, its own left out",
                new Vector3f(0, -10, 0),
                config -> {
                    config.gravityScale = 0.5f;
                    config.useGravityOverride = true;
                    config.gravity.set(1, -3, 2);
                },
                new Vector3f(0, -20, 0));
    }

    private static void assertFallsBy(
            String what, Vector3f expected, Consumer<ClothConfig> setUp, @Nullable Vector3f solverOverride) {
        ClothSimulation simulation = freeSheet(setUp);
        if (solverOverride != null) {
            simulation.enableGravityOverride(solverOverride);
        }
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.step(simulation, FRAME);
        float dt = simulation.lastDeltaTime();
        float[] v = simulation.velocities();
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertEquals(expected.x * dt, v[3 * i], 1e-4f, what + ": particle " + i + ", x");
            assertEquals(expected.y * dt, v[3 * i + 1], 1e-4f, what + ": y");
            assertEquals(expected.z * dt, v[3 * i + 2], 1e-4f, what + ": z");
        }
    }

    /** A 3 × 3 horizontal sheet 0.4 across at y = 0, every particle free and bound by nothing, no damping. */
    private static ClothSimulation freeSheet(Consumer<ClothConfig> setUp) {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(3, 3, 0.4f, 0.4f, true, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.damping = 0;
        asset.config.friction = 0;
        setUp.accept(asset.config);
        return new ClothSimulation(ClothBuild.of(asset, mesh, null));
    }

    // ---- drag and lift ----

    /**
     * One free triangle, still, in a wind of 5 at 3 : 4 to its facing: UE's {@code CalculateForceLowLevel}
     * ({@code VelocityField.h:228-240}) gives {@code ρ/4 · 2A · ((Cd − Cl)(V·N) V + Cl |V|² N)} from in front and
     * {@code ρ/4 · 2A · ((Clo − Cdo)(V·N) V − Clo |V|² N)} from behind, the whole force to each of its corners
     * ({@code :115-124}), each of which weighs a third of the area times the density. Drag 0.5, lift 0.2 in front;
     * behind, the outer pair 0.8 and 0.1 once switched on, the inner pair (signs turned) while not.
     */
    @Test
    void dragAndLiftOnATriangleAreUesFromInFrontAndBehind() {
        float density = 0.35f, drag = 0.5f, lift = 0.2f, outerDrag = 0.8f, outerLift = 0.1f;
        for (int run = 0; run < 3; run++) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.triangles(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, 0, 1, 2));
            ClothAsset asset = ClothFixtures.allFree(mesh, 5);
            ClothConfig config = asset.config;
            config.density = density;
            config.drag.set(drag, drag);
            config.lift.set(lift, lift);
            config.pressure.set(0, 0);
            boolean behind = run > 0, outer = run == 2;
            config.enableOuterDrag = outer;
            config.enableOuterLift = outer;
            config.outerDrag.set(outerDrag, outerDrag);
            config.outerLift.set(outerLift, outerLift);
            ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            // the triangle's front as the cloth has it: (x1 − x0) × (x2 − x0) of its corners, in its own order
            int[] t = simulation.build().triangles();
            float[] at = simulation.build().positions;
            Vector3f e1 = new Vector3f(at[3 * t[1]] - at[3 * t[0]], at[3 * t[1] + 1] - at[3 * t[0] + 1], 0);
            Vector3f e2 = new Vector3f(at[3 * t[2]] - at[3 * t[0]], at[3 * t[2] + 1] - at[3 * t[0] + 1], 0);
            Vector3f n = e1.cross(e2, new Vector3f()).normalize();
            assertEquals(1, Math.abs(n.z), 1e-6f, "the triangle faces along z");
            // 5 blocks a second: 4 along the facing in front, 4 against it behind, 3 across
            Vector3f wind = new Vector3f(3, 0, 0).add(new Vector3f(n).mul(behind ? -4 : 4));
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.gravity.zero();
            rig.wind.set(wind);
            rig.step(simulation, FRAME);

            float vDotN = wind.dot(n), vSquare = wind.lengthSquared();
            Vector3f bracket;
            if (vDotN >= 0) {
                bracket = new Vector3f(wind).mul((drag - lift) * vDotN).add(new Vector3f(n).mul(lift * vSquare));
            } else {
                float cd = outer ? outerDrag : drag, cl = outer ? outerLift : lift;
                bracket = new Vector3f(wind).mul((cl - cd) * vDotN).sub(new Vector3f(n).mul(cl * vSquare));
            }
            // ρ/4 · 2A · bracket over a third of A times the density; A = ½
            float area = 0.5f, mass = density * area / 3;
            Vector3f expected = bracket.mul(ClothSimulation.FLUID_DENSITY / 4 * 2 * area / mass);
            String what = behind ? (outer ? "behind, the outer pair" : "behind, the inner pair") : "in front";
            for (int i = 0; i < 3; i++) {
                assertEquals(expected.x, simulation.a[3 * i], Math.abs(expected.x) * 1e-4f + 1e-4f, what + ": x");
                assertEquals(expected.y, simulation.a[3 * i + 1], 1e-4f, what + ": y");
                assertEquals(expected.z, simulation.a[3 * i + 2], Math.abs(expected.z) * 1e-4f, what + ": z");
            }
        }
    }

    // ---- the velocity clamps ----

    /**
     * The bone moves half a block along X in one frame; with every bit of its motion felt as inertia (scales 1) a free
     * particle stays where it was. Each clamp lets only so much be felt and carries the rest rigidly with the bone (UE's
     * {@code SetReferenceVelocityScale}, {@code ChaosClothingSimulationSolver.cpp:1235-1288}): a top speed of 6 lets
     * {@code 6·dt} be felt, so the particle goes {@code 0.5 − 6·dt}; a top acceleration of 600 from standing lets
     * {@code 600·dt} of speed be felt, {@code 600·dt²} of the move.
     */
    @Test
    void eachLinearClampLetsOnlyItsShareOfAMoveBeFelt() {
        assertEquals(0f, linearMove(config -> {}, 0), 1e-4f, "no clamp: all felt, the particle stays");
        float dt = FRAME; // the smoothed step, settled
        assertEquals(
                0.5f - 6 * dt,
                linearMove(
                        config -> {
                            config.enableLinearVelocityClamping = true;
                            config.maxLinearVelocity.set(6);
                        },
                        0),
                1e-4f,
                "a top speed of 6");
        assertEquals(
                0.5f - 600 * dt * dt,
                linearMove(
                        config -> {
                            config.enableLinearAccelerationClamping = true;
                            config.maxLinearAcceleration.set(600);
                        },
                        0),
                1e-4f,
                "a top acceleration of 600");
    }

    /**
     * The bone turned half a radian about Y in one frame, every bit felt (angular scale 1): a free particle stays put. A
     * top angular speed of 6 lets {@code 6·dt} of the turn be felt and the rest, {@code 0.5 − 6·dt}, carries the cloth
     * round the bone; a top angular acceleration of 600 from standing lets {@code 600·dt²}. No centrifugal force, so the
     * turn is all there is.
     */
    @Test
    void eachAngularClampLetsOnlyItsShareOfATurnBeFelt() {
        float dt = FRAME; // the smoothed step, settled
        assertTurnedBy(0, config -> {}, "no clamp: all felt, nothing carried");
        assertTurnedBy(
                0.5f - 6 * dt,
                config -> {
                    config.enableAngularVelocityClamping = true;
                    config.maxAngularVelocity = 6;
                },
                "a top angular speed of 6");
        assertTurnedBy(
                0.5f - 600 * dt * dt,
                config -> {
                    config.enableAngularAccelerationClamping = true;
                    config.maxAngularAcceleration = 600;
                },
                "a top angular acceleration of 600");
    }

    private static void assertTurnedBy(float carried, Consumer<ClothConfig> setUp, String what) {
        ClothSimulation simulation = freeSheet(config -> {
            config.linearVelocityScale.set(1);
            config.angularVelocityScale = 1;
            config.fictitiousForces = ClothConfig.FictitiousForces.NONE;
            setUp.accept(config);
        });
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        settle(simulation, rig);
        float[] before = simulation.positions().clone();
        rig.root.rotationY(0.5f);
        rig.step(simulation, FRAME);
        assertCarried(simulation, before, new Quaternionf().rotationY(carried), new Vector3f(), what);
    }

    /** Where every particle is against {@code before} carried by {@code turn} about the origin and then {@code move}. */
    private static void assertCarried(
            ClothSimulation simulation, float[] before, Quaternionf turn, Vector3f move, String what) {
        Vector3f expected = new Vector3f();
        float[] x = simulation.positions();
        for (int i = 0; i < simulation.particleCount(); i++) {
            turn.transform(before[3 * i], before[3 * i + 1], before[3 * i + 2], expected)
                    .add(move);
            assertEquals(expected.x, x[3 * i], 1e-4f, what + ": particle " + i + ", x");
            assertEquals(expected.y, x[3 * i + 1], 1e-4f, what + ": y");
            assertEquals(expected.z, x[3 * i + 2], 1e-4f, what + ": z");
        }
    }

    /**
     * How far along X a free particle goes when the bone moves half a block along X in one frame, scales 1 unless
     * {@code setUp} says otherwise.
     *
     * @param clothScale the renderer's velocity scale, or 0 for its default
     */
    private static float linearMove(Consumer<ClothConfig> setUp, float clothScale) {
        ClothSimulation simulation = freeSheet(config -> {
            config.linearVelocityScale.set(1);
            config.fictitiousForces = ClothConfig.FictitiousForces.NONE;
            setUp.accept(config);
        });
        if (clothScale > 0) {
            simulation.setClothVelocityScale(clothScale);
        }
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        settle(simulation, rig);
        float[] before = simulation.positions().clone();
        rig.root.translation(0.5f, 0, 0);
        rig.step(simulation, FRAME);
        float[] x = simulation.positions();
        float moved = x[0] - before[0];
        for (int i = 0; i < simulation.particleCount(); i++) {
            assertEquals(moved, x[3 * i] - before[3 * i], 1e-5f, "the sheet moves as one: particle " + i);
            assertEquals(before[3 * i + 1], x[3 * i + 1], 1e-5f, "and only along X");
            assertEquals(before[3 * i + 2], x[3 * i + 2], 1e-5f, "and only along X");
        }
        return moved;
    }

    /** Frames of the cloth standing still until the solver's smoothed time step is the frame's. */
    private static void settle(ClothSimulation simulation, ClothFixtures.Rig rig) {
        for (int i = 0; i < 150; i++) {
            rig.step(simulation, FRAME);
        }
        assertEquals(FRAME, simulation.lastDeltaTime(), 1e-7f, "the smoothed step settled");
    }

    // ---- the velocity scales ----

    /**
     * A partial scale, per axis: the bone moves {@code (0.4, 0.2, 0.6)} with scales {@code (0.25, 1, 0.5)}, so a quarter
     * of X's move, all of Y's and half of Z's are felt and the rest — {@code (0.3, 0, 0.3)} — carries the particles. The
     * renderer's velocity scale multiplies in (UE's {@code ClothVelocityScale} through the solver's): at a half with
     * scales 1, half the move carries them.
     */
    @Test
    void aPartialVelocityScaleCarriesTheRestOfEachAxis() {
        ClothSimulation simulation = freeSheet(config -> {
            config.linearVelocityScale.set(0.25f, 1, 0.5f);
            config.fictitiousForces = ClothConfig.FictitiousForces.NONE;
        });
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        settle(simulation, rig);
        float[] before = simulation.positions().clone();
        rig.root.translation(0.4f, 0.2f, 0.6f);
        rig.step(simulation, FRAME);
        assertCarried(simulation, before, new Quaternionf(), new Vector3f(0.3f, 0, 0.3f), "scales (0.25, 1, 0.5)");

        assertEquals(0.25f, linearMove(config -> {}, 0.5f), 1e-4f, "the renderer's half: half the move carried");
    }

    /**
     * The scales measured along the axes their space names (UE's {@code EChaosSoftsSimulationSpace}), with scales
     * {@code (0, 1, 1)} — X carried, the rest felt — and a move of half a block along the level's X. The component
     * turned a quarter about Y and the bone turned back level: in the bone's axes the move is along X and carried, in
     * the component's it is along its Z and felt. The bone turned a quarter, the component level: in the bone's axes it
     * is felt, in the level's and the component's (the same here) carried.
     */
    @Test
    void theScalesAreMeasuredAlongTheirSpacesAxes() {
        Vector3f carried = new Vector3f(0.5f, 0, 0), felt = new Vector3f();
        float quarter = (float) (Math.PI / 2);
        // the component turned, the bone level
        assertSpace(ClothConfig.VelocityScaleSpace.REFERENCE_BONE, quarter, -quarter, carried);
        assertSpace(ClothConfig.VelocityScaleSpace.COMPONENT, quarter, -quarter, felt);
        assertSpace(ClothConfig.VelocityScaleSpace.WORLD, quarter, -quarter, carried);
        // the bone turned, the component level
        assertSpace(ClothConfig.VelocityScaleSpace.REFERENCE_BONE, 0, quarter, felt);
        assertSpace(ClothConfig.VelocityScaleSpace.COMPONENT, 0, quarter, carried);
        assertSpace(ClothConfig.VelocityScaleSpace.WORLD, 0, quarter, carried);
    }

    private static void assertSpace(
            ClothConfig.VelocityScaleSpace space, float componentTurn, float boneTurn, Vector3f expected) {
        ClothSimulation simulation = freeSheet(config -> {
            config.velocityScaleSpace = space;
            config.linearVelocityScale.set(0, 1, 1);
            config.fictitiousForces = ClothConfig.FictitiousForces.NONE;
        });
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        rig.modelToSim.rotationY(componentTurn);
        rig.root.rotationY(boneTurn);
        settle(simulation, rig);
        float[] before = simulation.positions().clone();
        // half a block along the level's X: the component's whole frame moved
        rig.modelToSim.translation(0.5f, 0, 0).rotateY(componentTurn);
        rig.step(simulation, FRAME);
        assertCarried(
                simulation,
                before,
                new Quaternionf(),
                expected,
                space + ", the component turned " + componentTurn + ", the bone " + boneTurn);
    }

    // ---- the fictitious forces ----

    /**
     * The bone turned 0.3 radians about Y in one frame with an angular scale of a quarter: three quarters of the turn,
     * 0.225, carry the cloth round, and a quarter is felt. The centrifugal force pushes each free particle out from the
     * bone at {@code ω² r} for the frame's {@code dt}, so it ends {@code (ω·dt)²} of its radius further out — with ω
     * from the whole turn (Full Scale, 0.3), the part felt (Applied Scale, 0.075), the part carried (Legacy, 0.225), or
     * none (UE's {@code ChaosClothingSimulationSolver.cpp:1326-1350}).
     */
    @ParameterizedTest
    @EnumSource(ClothConfig.FictitiousForces.class)
    void eachFictitiousForcesModelSpinsTheClothOutByItsTurn(ClothConfig.FictitiousForces model) {
        ClothSimulation simulation = freeSheet(config -> {
            config.angularVelocityScale = 0.25f;
            config.fictitiousForces = model;
            config.fictitiousAngularScale = 1;
        });
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        settle(simulation, rig);
        float[] before = simulation.positions().clone();
        rig.root.rotationY(0.3f);
        rig.step(simulation, FRAME);
        float turn =
                switch (model) {
                    case NONE -> 0;
                    case LEGACY -> 0.225f;
                    case APPLIED_SCALE -> 0.075f;
                    case FULL_SCALE -> 0.3f;
                };
        Quaternionf carried = new Quaternionf().rotationY(0.225f);
        Vector3f expected = new Vector3f();
        float[] x = simulation.positions();
        float furthest = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            carried.transform(before[3 * i], before[3 * i + 1], before[3 * i + 2], expected)
                    .mul(1 + turn * turn);
            assertEquals(expected.x, x[3 * i], 1e-4f, model + ": particle " + i + ", x");
            assertEquals(expected.y, x[3 * i + 1], 1e-4f, model + ": y");
            assertEquals(expected.z, x[3 * i + 2], 1e-4f, model + ": z");
            furthest = Math.max(furthest, expected.length());
        }
        assertTrue(furthest > 0.4f, "the sheet reaches out from the bone, so the push shows: " + furthest);
    }

    // ---- continuous collision ----

    /**
     * Every kind of collider, its top 0.4 under a free sheet at y = 0 right below the sheet's middle particle, the sheet
     * thrown down at 60 blocks a second — more than a block in the frame, past every collider's far side. Swept, the
     * middle particle stops on the top, the thickness and UE's extra 0.1 cm off it; not swept, it goes straight through.
     */
    @ParameterizedTest
    @EnumSource(ClothColliders.Kind.class)
    void continuousCollisionStopsAFastPointOnEveryKind(ClothColliders.Kind kind) {
        assertSweptStops(kind.name(), (bones, modelToSim, out) -> addUnderTheMiddle(kind, out));
    }

    /** A block's box, which stands still in the level, is swept the same. */
    @Test
    void continuousCollisionStopsAFastPointOnABlock() {
        assertSweptStops("a block", (bones, modelToSim, out) -> out.addStillBox(0, -0.5f, 0.2f, 0.3f, 0.1f, 0.3f));
    }

    private static void assertSweptStops(String what, ClothSimulation.ColliderProvider collider) {
        float[] middle = new float[2];
        for (int run = 0; run < 2; run++) {
            boolean swept = run == 0;
            ClothSimulation simulation = freeSheet(config -> config.useCcd = swept);
            simulation.setExtraColliders(collider);
            ClothFixtures.Rig rig = new ClothFixtures.Rig();
            rig.gravity.zero();
            rig.step(simulation, FRAME);
            for (int i = 0; i < simulation.particleCount(); i++) {
                simulation.v[3 * i + 1] = -60;
            }
            rig.step(simulation, FRAME);
            assertEquals(1, simulation.colliders().count(), what + ": the collider is there");
            middle[run] = simulation.positions()[3 * MIDDLE + 1];
        }
        float top = -0.4f, thickness = 0.01f;
        assertEquals(
                top + thickness + ClothColliders.POINT_ON_PLANE,
                middle[0],
                ClothColliders.POINT_ON_PLANE / 10,
                what + ": swept, stopped on its top");
        assertTrue(middle[1] < -0.7f, what + ": not swept, straight through: " + middle[1]);
    }

    /** The middle particle of the 3 × 3 sheet: at {@code (0, 0, 0.2)}. */
    private static final int MIDDLE = 4;

    /**
     * {@code kind} centred at {@code (0, -0.5, 0.2)}, its top straight under the middle particle at y = -0.4: a sphere of
     * 0.1; a capsule of 0.1 and a tapered one of 0.12 to 0.08 (0.1 at its middle), both laid along X; a box and a box's
     * hull 0.3 × 0.1 × 0.3; an extruded tapered capsule standing up, its top end's radius 0.05 a 0.05 above the centre.
     */
    private static void addUnderTheMiddle(ClothColliders.Kind kind, ClothColliders out) {
        float x = 0, y = -0.5f, z = 0.2f;
        Quaternionf along = new Quaternionf().rotationZ((float) (Math.PI / 2));
        switch (kind) {
            case SPHERE -> out.addSphere(x, y, z, 0, 0, 0, 1, 0.1f);
            case CAPSULE -> out.addCapsule(x, y, z, along.x, along.y, along.z, along.w, 0.1f, 0.2f);
            case BOX -> out.addBox(x, y, z, 0, 0, 0, 1, 0.3f, 0.1f, 0.3f);
            case CONVEX -> out.addConvex(x, y, z, 0, 0, 0, 1, boxHull(0.3f, 0.1f, 0.3f), 1);
            case TAPERED_CAPSULE ->
                out.addTaperedCapsule(x, y, z, along.x, along.y, along.z, along.w, 0.12f, 0.08f, 0.2f, false);
            case EXTRUDED_TAPERED_CAPSULE ->
                out.addExtrudedTaperedCapsule(x, y, z, 0, 0, 0, 1, 0.05f, 0.02f, 0.05f, 0.3f);
        }
    }

    private static final ClothConvex[] HULL = new ClothConvex[1];

    /** A box's hull, half extents {@code hx × hy × hz}, outward triangles; made once. */
    private static ClothConvex boxHull(float hx, float hy, float hz) {
        if (HULL[0] == null) {
            float[] points = {
                -hx, -hy, -hz, hx, -hy, -hz, hx, hy, -hz, -hx, hy, -hz, -hx, -hy, hz, hx, -hy, hz, hx, hy, hz, -hx, hy,
                hz
            };
            int[] triangles = {
                0, 2, 1, 0, 3, 2, // -Z
                4, 5, 6, 4, 6, 7, // +Z
                0, 1, 5, 0, 5, 4, // -Y
                3, 7, 6, 3, 6, 2, // +Y
                0, 4, 7, 0, 7, 3, // -X
                1, 2, 6, 1, 6, 5 // +X
            };
            HULL[0] = ClothConvex.of(points, triangles);
        }
        return HULL[0];
    }
}
