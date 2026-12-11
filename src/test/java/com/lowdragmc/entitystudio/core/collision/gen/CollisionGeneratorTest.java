package com.lowdragmc.entitystudio.core.collision.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.gen.CollisionGenerator.Mode;
import com.lowdragmc.entitystudio.core.collision.gen.CollisionGenerator.Options;
import com.lowdragmc.entitystudio.core.collision.gen.CollisionGenerator.Result;
import java.util.List;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** What the collider generator makes of the models a scene is made of. */
class CollisionGeneratorTest {

    private static Result still(TriangleSoup model) {
        return CollisionGenerator.generate(model, new Options(Mode.AUTO, 0.5, false, 8, 1), () -> false);
    }

    private static Result moving(TriangleSoup model) {
        return CollisionGenerator.generate(model, new Options(Mode.AUTO, 0.5, true, 8, 1), () -> false);
    }

    /** The turn the collider makes of the degrees it stores: Y, then X, then Z. */
    private static Quaternionf turnOf(Vector3f degrees) {
        return new Quaternionf()
                .rotateY((float) Math.toRadians(degrees.y))
                .rotateX((float) Math.toRadians(degrees.x))
                .rotateZ((float) Math.toRadians(degrees.z));
    }

    private static void near(double want, double had, double within, String what) {
        assertEquals(want, had, within, what);
    }

    @Test
    void aCrateIsABoxOfItsOwnSizeUnturned() {
        Result result = still(Models.start().box(1, 2, 3, 0.5, 0.75, 1).soup());
        assertFalse(result.mesh());
        assertEquals(1, result.fits().size());
        Fit.Box box = assertInstanceOf(Fit.Box.class, result.fits().get(0));
        near(0.5, box.half().x, 1e-4, "x");
        near(0.75, box.half().y, 1e-4, "y");
        near(1, box.half().z, 1e-4, "z");
        assertTrue(new Vector3f(1, 2, 3).distance(box.offset()) < 1e-5f, "centred: " + box.offset());
        assertEquals(new Vector3f(), box.rotationDegrees(), "an unturned box reads no turn at all");
        assertTrue(result.error() <= result.tolerance());
    }

    @Test
    void aTurnedCrateIsABoxTurnedTheSameWay() {
        Quaterniond turn = new Quaterniond().rotateY(Math.toRadians(30));
        Result result = still(Models.start()
                .box(new Vector3d(3, 1, -2), new Vector3d(0.5, 0.25, 1), turn)
                .soup());
        Fit.Box box = assertInstanceOf(Fit.Box.class, result.fits().get(0));
        near(0.5, box.half().x, 1e-4, "x");
        near(0.25, box.half().y, 1e-4, "y");
        near(1, box.half().z, 1e-4, "z");
        Vector3f degrees = box.rotationDegrees();
        near(0, degrees.x, 1e-3, "pitch");
        near(30, degrees.y, 1e-3, "yaw");
        near(0, degrees.z, 1e-3, "roll");
        Vector3f offset = box.offset();
        near(3, offset.x, 1e-4, "x");
        near(1, offset.y, 1e-4, "y");
        near(-2, offset.z, 1e-4, "z");
    }

    @Test
    void aTurnStoredAsDegreesComesBackAsTheSameTurn() {
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < 200; i++) {
            Quaterniond turn = new Quaterniond()
                    .rotateXYZ(
                            random.nextDouble() * 7 - 3.5,
                            random.nextDouble() * 7 - 3.5,
                            random.nextDouble() * 7 - 3.5);
            Fit.Box box = new Fit.Box(new Vector3d(), turn, new Vector3d(1, 1, 1));
            Quaternionf back = turnOf(box.rotationDegrees());
            for (Vector3f axis : List.of(new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1))) {
                Vector3f want = new Quaternionf(turn).transform(new Vector3f(axis));
                Vector3f had = back.transform(new Vector3f(axis));
                assertTrue(want.distance(had) < 1e-3f, "turn " + i + " moved " + axis + " to " + had + ", not " + want);
            }
        }
    }

    @Test
    void aBallIsASphere() {
        Result result =
                still(Models.start().sphere(new Vector3d(0, 1, 0), 1, 24, 16).soup());
        Fit.Sphere sphere = assertInstanceOf(Fit.Sphere.class, result.fits().get(0));
        near(1, sphere.radius(), 1e-3, "radius");
        near(1, sphere.centre().y, 1e-3, "centre");
    }

    @Test
    void aPillarIsACapsuleAndALogLyingDownIsOneTurnedOver() {
        Result upright = still(Models.start()
                .capsule(new Vector3d(), new Quaterniond(), 0.5, 1, 24, 8)
                .soup());
        Fit.Capsule pillar = assertInstanceOf(Fit.Capsule.class, upright.fits().get(0));
        near(0.5, pillar.radius(), 1e-3, "radius");
        near(1, pillar.halfHeight(), 1e-3, "half height");
        assertEquals(new Vector3f(), pillar.rotationDegrees());

        Quaterniond over = new Quaterniond().rotateZ(Math.toRadians(90));
        Result lying = still(Models.start()
                .capsule(new Vector3d(0, 0.5, 0), over, 0.5, 2, 24, 8)
                .soup());
        Fit.Capsule log = assertInstanceOf(Fit.Capsule.class, lying.fits().get(0));
        near(2, log.halfHeight(), 1e-3, "half height");
        Vector3f along = turnOf(log.rotationDegrees()).transform(new Vector3f(0, 1, 0));
        near(1, Math.abs(along.x), 1e-3, "its axis lies along x");
    }

    @Test
    void aFloorIsAThinBoxGrownDownSoItsTopIsWhereItWas() {
        Result result = still(Models.start().floor(0, 2).soup());
        Fit.Box floor = assertInstanceOf(Fit.Box.class, result.fits().get(0));
        near(2, floor.half().x, 1e-4, "x");
        near(2, floor.half().z, 1e-4, "z");
        near(CollisionGenerator.MIN_HALF_THICKNESS, floor.half().y, 1e-6, "thickness");
        near(0, floor.offset().y + floor.half().y, 1e-6, "its top is the floor");
    }

    @Test
    void aCrateWithItsUnseenBottomLeftOutIsStillABox() {
        Result result = still(Models.start()
                .box(new Vector3d(0, 0.5, 0), new Vector3d(0.5, 0.5, 0.5), new Quaterniond(), "-y")
                .soup());
        assertFalse(result.mesh(), "the box is solid where the model has no bottom");
        Fit.Box box = assertInstanceOf(Fit.Box.class, result.fits().get(0));
        near(0.5, box.half().y, 1e-4, "y");
    }

    @Test
    void aRoomSeenFromWithinStaysItsOwnMeshBothSides() {
        TriangleSoup room = Models.start().box(0, 1.5, 0, 3, 1.5, 3).insideOut().soup();
        assertTrue(room.isClosed());
        assertFalse(room.isSolid());
        Result result = still(room);
        assertTrue(result.mesh(), "a box would fill the room");
        assertTrue(result.twoSided());
    }

    @Test
    void aStillLShapeIsItsMeshOneSided() {
        Result result = still(Models.start().letterL().soup());
        assertTrue(result.mesh(), "a box or a hull would fill the corner");
        assertFalse(result.twoSided(), "closed and facing out");
    }

    @Test
    void aMovingLShapeIsCutIntoHullsThatEachFit() {
        Result result = moving(Models.start().letterL().soup());
        assertFalse(result.mesh());
        assertTrue(
                result.fits().size() >= 2, "cut at least once: " + result.fits().size());
        assertTrue(result.fits().size() <= 8);
        assertTrue(
                result.error() <= result.tolerance(),
                "off by " + result.error() + " with " + result.fits().size() + " parts");
        double volume = 0;
        for (Fit fit : result.fits()) {
            volume += fit.volume();
        }
        near(3, volume, 0.15, "the parts add up to the L, not to its box");
    }

    @Test
    void aMovingRingIsCutRoundItsHoleNotSlicedFlat() {
        int rows = 24;
        double[] heights = new double[rows + 1], radii = new double[rows + 1];
        for (int i = 0; i <= rows; i++) {
            double angle = 2 * Math.PI * i / rows;
            heights[i] = 0.3 * Math.cos(angle);
            radii[i] = 1 + 0.3 * Math.sin(angle);
        }
        TriangleSoup ring = Models.start()
                .lathe(heights, radii, 48, new Vector3d(), new Quaterniond())
                .soup();
        assertTrue(ring.isSolid());
        Result result = moving(ring);
        assertTrue(
                result.error() <= result.tolerance(),
                "off by " + result.error() + " with " + result.fits().size() + " parts");
        for (Fit fit : result.fits()) {
            Fit.Hull hull = assertInstanceOf(Fit.Hull.class, fit);
            double x = 0, z = 0;
            for (int i = 0; i < hull.points().length; i += 3) {
                x += hull.points()[i];
                z += hull.points()[i + 2];
            }
            int corners = hull.points().length / 3;
            assertTrue(Math.hypot(x / corners, z / corners) > 0.5, "a part sits on the ring, not across the hole");
        }
        assertTrue(still(ring).mesh(), "standing still, the ring is its own mesh");
    }

    @Test
    void twoCratesApartStandingStillAreOneMeshNotABoxEach() {
        TriangleSoup crates = Models.start()
                .box(0, 0, 0, 0.5, 0.5, 0.5)
                .box(3, 0, 0, 0.5, 0.5, 0.5)
                .soup();
        Result still = still(crates);
        assertTrue(still.mesh(), "one collider, not one a piece: each costs its tick");
        assertFalse(still.twoSided(), "closed and facing out");
        Result moving = moving(crates);
        assertEquals(2, moving.fits().size(), "moving, a mesh will not do: a hull or a box each");
    }

    @Test
    void aForcedShapeIsMadeHoweverFarOffItIs() {
        TriangleSoup l = Models.start().letterL().soup();
        Result sphere = CollisionGenerator.generate(l, new Options(Mode.SPHERE, 0.5, false, 8, 1), () -> false);
        assertInstanceOf(Fit.Sphere.class, sphere.fits().get(0));
        assertTrue(sphere.error() > sphere.tolerance(), "and says how far off");
        Result mesh = CollisionGenerator.generate(l, new Options(Mode.MESH, 0.5, true, 8, 1), () -> false);
        assertFalse(mesh.mesh(), "a moving body cannot carry its mesh");
        for (Fit fit : mesh.fits()) {
            assertEquals(EsShape.Kind.CONVEX, fit.kind());
        }
    }

    @Test
    void theToleranceIsInBlocksWhateverTheModelsUnits() {
        // the same crate, modelled twice the size and scaled down by half
        Result blocks = still(Models.start().box(0, 0, 0, 0.5, 0.5, 0.5).soup());
        Result halved = CollisionGenerator.generate(
                Models.start().box(0, 0, 0, 1, 1, 1).soup(), new Options(Mode.AUTO, 0.5, false, 8, 0.5), () -> false);
        near(blocks.tolerance() * 2, halved.tolerance(), 1e-9, "tolerance");
        Fit.Box box = assertInstanceOf(Fit.Box.class, halved.fits().get(0));
        near(1, box.half().x, 1e-4, "the box is in the model's units");
    }

    @Test
    void aBoxPastTheLargestABoxCanBeIsAHullInstead() {
        Result result = still(Models.start().box(0, 0, 0, 20, 1, 20).soup());
        assertInstanceOf(Fit.Hull.class, result.fits().get(0), "a box's sides stop at " + EsShape.MAX_SIZE);
    }

    @Test
    void aBoxAskedForByNameButTooBigIsAHullOfTheSameSolid() {
        TriangleSoup slab = Models.start().box(0, 0, 0, 20, 1, 20).soup();
        Result result = CollisionGenerator.generate(slab, new Options(Mode.BOX, 0.5, false, 8, 1), () -> false);
        Fit.Hull hull = assertInstanceOf(Fit.Hull.class, result.fits().get(0), "not shrunk to " + EsShape.MAX_SIZE);
        near(40 * 2 * 40, hull.volume(), 1e-2, "the slab's own volume");
        assertTrue(result.error() <= result.tolerance(), "and it fits: " + result.error());
    }

    @Test
    void aSphereAskedForByNameButTooBigIsTheModelsHull() {
        TriangleSoup ball = Models.start().sphere(new Vector3d(), 30, 16, 8).soup();
        Result result = CollisionGenerator.generate(ball, new Options(Mode.SPHERE, 0.5, false, 8, 1), () -> false);
        assertInstanceOf(Fit.Hull.class, result.fits().get(0), "a radius stops at " + EsShape.MAX_SIZE);
    }

    @Test
    void aBoxAsAHullHasItsEightCorners() {
        Fit.Box box = new Fit.Box(
                new Vector3d(1, 2, 3), new Quaterniond().rotateY(Math.toRadians(30)), new Vector3d(20, 0.5, 3));
        Fit.Hull hull = CollisionGenerator.boxHull(box);
        assertEquals(8, hull.points().length / 3);
        near(box.volume(), hull.volume(), 1e-2, "volume");
        for (int i = 0; i < hull.points().length; i += 3) {
            float[] p = hull.points();
            assertTrue(box.outside(p[i], p[i + 1], p[i + 2]) < 1e-4, "corner " + i / 3 + " is on the box");
        }
    }

    @Test
    void aFloorOnAStretchedObjectIsNeverThinnerThanAColliderCanBe() {
        // ten blocks a unit: the twentieth of a block it would be is a two-hundredth of a unit, under the smallest size
        Result result = CollisionGenerator.generate(
                Models.start().floor(0, 2).soup(), new Options(Mode.AUTO, 0.5, false, 8, 10), () -> false);
        Fit.Box floor = assertInstanceOf(Fit.Box.class, result.fits().get(0));
        near(EsShape.MIN_RADIUS, floor.half().y, 1e-9, "thickness");
        near(0, floor.offset().y + floor.half().y, 1e-6, "its top is still the floor");
    }

    @Test
    void precisionTightensAndLoosensTheTolerance() {
        double usual = CollisionGenerator.tolerance(2, 0.5);
        near(0.06, usual, 1e-12, "three hundredths of the size");
        near(usual / 2, CollisionGenerator.tolerance(2, 1), 1e-12, "tightest");
        near(usual * 2, CollisionGenerator.tolerance(2, 0), 1e-12, "loosest");
        near(0.02, CollisionGenerator.tolerance(0.1, 0.5), 1e-12, "never under two hundredths");
        near(0.1, CollisionGenerator.tolerance(100, 0.5), 1e-12, "never over a tenth");
    }

    @Test
    void cancellingStopsACut() {
        Result result = CollisionGenerator.generate(
                Models.start().letterL().soup(), new Options(Mode.AUTO, 0.5, true, 8, 1), () -> true);
        assertEquals(1, result.fits().size(), "the one hull it had before the first cut");
    }
}
