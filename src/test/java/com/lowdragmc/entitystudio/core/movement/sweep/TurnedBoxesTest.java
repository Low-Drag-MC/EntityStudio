package com.lowdragmc.entitystudio.core.movement.sweep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Boxes that lie turned, a ship's blocks: swept as the world's are, only turned; and a body standing and walking on a
 * deck that leans.
 */
class TurnedBoxesTest {

    private static final double EPS = 1e-6;
    private static final double[] DECK = {-8, -1, -8, 8, 0, 8};

    /** A sweep into boxes and the same turned whole, box and boxes and move, come to the same. */
    @Test
    void theSameAsTheWorldsTurned() {
        Random random = new Random(20261228);
        int met = 0;
        for (int i = 0; i < 2000; i++) {
            BoxList straight = new BoxList();
            Quaterniond turn = randomTurn(random);
            TurnedBoxes turned = new TurnedBoxes(turn);
            for (int b = 0; b < 4; b++) {
                double x = random.nextDouble() * 6 - 3;
                double y = random.nextDouble() * 6 - 3;
                double z = random.nextDouble() * 6 - 3;
                double w = 0.2 + random.nextDouble();
                double h = 0.2 + random.nextDouble();
                double d = 0.2 + random.nextDouble();
                straight.add(x, y, z, x + w, y + h, z + d);
                turned.boxes().add(x, y, z, x + w, y + h, z + d);
            }
            BoxList world = new BoxList();
            world.add(turned);
            Vector3d move =
                    new Vector3d(random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4, random.nextDouble() * 8 - 4);
            Vector3d moveTurned = turn.transform(new Vector3d(move));
            Quaternionf stands = new Quaternionf(randomTurn(random));
            OrientedBox box = new OrientedBox().standing(0, 0, 0, stands, 0.3, 0.9);
            OrientedBox boxTurned = new OrientedBox().standing(0, 0, 0, new Quaternionf(turn).mul(stands), 0.3, 0.9);

            SweepHit hit = new SweepHit();
            SweepHit hitTurned = new SweepHit();
            boolean touched = straight.sweep(box, move.x, move.y, move.z, hit);
            boolean touchedTurned = world.sweep(boxTurned, moveTurned.x, moveTurned.y, moveTurned.z, hitTurned);
            assertEquals(touched, touchedTurned, "sweep " + i);
            if (!touched || hit.startPenetrating) {
                continue;
            }
            met++;
            assertEquals(hit.time, hitTurned.time, 1e-5, "sweep " + i + ": as far");
            Vector3d normal = turn.transform(new Vector3d(hit.nx, hit.ny, hit.nz));
            assertEquals(
                    0.0, normal.distance(hitTurned.nx, hitTurned.ny, hitTurned.nz), 1e-4, "sweep " + i + ": facing");
        }
        assertTrue(met > 300, "it met something in " + met);
    }

    /** Standing on a deck that leans: pressed down onto it tick after tick, it does not creep down it. */
    @Test
    void standingOnALeaningDeckStaysPut() {
        for (int lean = 5; lean <= 40; lean += 5) {
            Body body = new Body(deck(new Quaterniond().rotationZ(Math.toRadians(lean))));
            body.move(0, -2, 0);
            assertTrue(body.last.onGround, lean + ": landed");
            double x = body.x;
            double y = body.y;
            for (int i = 0; i < 40; i++) {
                body.move(0, -0.005, 0);
                assertTrue(body.last.onGround, lean + ": on the ground");
            }
            assertEquals(x, body.x, EPS, lean + ": not down it");
            assertEquals(y, body.y, EPS, lean + ": nor sunk");
            assertEquals(0.0, body.z, EPS, lean + ": nor aside");
        }
    }

    /** Walking on it: as far across as was asked, and up or down with it. */
    @Test
    void walkingOnALeaningDeck() {
        double lean = Math.toRadians(20);
        for (double across : new double[] {0.2, -0.2}) {
            Body body = new Body(deck(new Quaterniond().rotationZ(lean)));
            body.move(0, -2, 0);
            double y = body.y;
            for (int i = 0; i < 10; i++) {
                double before = body.x;
                // down the deck, pressed as far as it falls away: less leaves the body in the air above it
                body.move(across, across < 0 ? -0.08 : -0.005, 0);
                assertEquals(across, body.x - before, EPS, "as far across as it asked");
                assertTrue(body.last.onGround, "on the ground");
                assertFalse(body.last.horizontalCollision, "the deck is no wall");
            }
            assertEquals(y + 10 * across * Math.tan(lean), body.y, EPS, "with the deck");
        }
    }

    /** A move down that ends as it reaches the deck was stopped by nothing: it is not on it yet. */
    @Test
    void reachingADeckIsNotStandingOnIt() {
        Body body = new Body(deck(new Quaterniond()));
        body.y = 0.4;
        body.move(0, -0.4, 0);
        assertFalse(body.last.onGround, "all of it made");
        body.move(0, -0.005, 0);
        assertTrue(body.last.onGround, "pressed onto it");
    }

    /** A deck stood too steep is no floor: pressed onto it, a body slides down. */
    @Test
    void aSteepDeckIsNoFloor() {
        Body body = new Body(deck(new Quaterniond().rotationZ(Math.toRadians(55))));
        body.move(0, -2, 0);
        double y = body.y;
        for (int i = 0; i < 10; i++) {
            body.move(0, -0.2, 0);
            assertFalse(body.last.onGround, "nothing to stand on");
        }
        assertTrue(body.y < y - 1.0, "slid down: " + (y - body.y));
        assertTrue(body.x < -0.5, "and off along it: " + body.x);

        y = body.y;
        for (int i = 0; i < 10; i++) {
            body.move(0.2, -0.05, 0);
            assertTrue(body.last.my <= 0.0, "not pushed up it: " + body.last.my);
        }
        assertTrue(body.y < y - 0.1, "sliding still: " + (y - body.y));
    }

    /** A hull that leans away from a body on the ground is a wall to it: neither walked up nor stepped onto. */
    @Test
    void aHullIsNotWalkedUp() {
        for (int lean = 0; lean <= 40; lean += 10) {
            TurnedBoxes hull = new TurnedBoxes(new Quaterniond().rotationZ(Math.toRadians(-lean)));
            hull.boxes().add(0, -8, -8, 2, 8, 8);
            Body body = new Body(hull);
            body.ground = 0.0;
            body.x = -3;
            for (int i = 0; i < 40; i++) {
                body.move(0.2, -0.005, 0.1);
                assertTrue(body.last.onGround, lean + ": on the ground");
                assertFalse(body.last.steppedUp, lean + ": no step");
            }
            assertEquals(0.0, body.y, EPS, lean + ": not up it");
            assertEquals(-0.3, body.x, 1e-3, lean + ": against it");
            assertEquals(4.0, body.z, 1e-2, lean + ": and along it");
        }
    }

    /**
     * Against the wall on the low side of a deck that leans, which leans out over the feet: the deck is still what is
     * under them, and a step along the wall is still climbed.
     */
    @Test
    void alongTheWallOnTheLowSide() {
        for (int lean = 5; lean <= 40; lean += 5) {
            TurnedBoxes ship = deck(new Quaterniond().rotationZ(Math.toRadians(lean)));
            ship.boxes().add(-4, 0, -8, -3, 4, 8);
            ship.boxes().add(-8, 0, 2, 8, 0.4, 8);
            Body body = new Body(ship);
            body.move(0, -2, 0);
            for (int i = 0; i < 40; i++) {
                body.move(-0.1, -0.08, 0);
            }
            assertTrue(body.last.horizontalCollision, lean + ": against the wall");
            double x = body.x;
            for (int i = 0; i < 20; i++) {
                body.move(0, -0.005, 0);
                assertTrue(body.last.onGround, lean + ": on the deck");
                OrientedBox box = new OrientedBox().standing(body.x, body.y, body.z, new Quaternionf(), 0.3, 0.9);
                assertTrue(ship.floorUnder(box, 0.08, new SweepHit()), lean + ": and it is found under it");
            }
            assertEquals(x, body.x, EPS, lean + ": staying put");
            double y = body.y;
            for (int i = 0; i < 20; i++) {
                body.move(-0.05, -0.02, 0.2);
            }
            assertEquals(4.0, body.z, 1e-2, lean + ": all the way along it");
            assertTrue(body.y > y + 0.3, lean + ": up the step: " + (body.y - y));
        }
    }

    /** A wall on a deck turned about: a body goes along it, and is never in it. */
    @Test
    void alongAWallOfATurnedShip() {
        Quaterniond turn = new Quaterniond().rotationY(Math.toRadians(30));
        TurnedBoxes ship = deck(turn);
        ship.boxes().add(1, 0, -8, 2, 3, 8);
        Body body = new Body(ship);
        for (int i = 0; i < 40; i++) {
            body.move(0.15, -0.005, 0);
        }
        Vector3d among = turn.transformInverse(new Vector3d(body.x, body.y, body.z));
        double reach = 0.3 * (Math.cos(Math.toRadians(30)) + Math.sin(Math.toRadians(30)));
        assertEquals(1.0 - reach, among.x, 1e-3, "against the wall");
        assertTrue(among.z > 1.5, "and along it: " + among.z);
        assertEquals(0.0, body.y, EPS, "on the deck");
    }

    /** A slab's step on a turned ship is climbed as the world's is. */
    @Test
    void aStepOfATurnedShip() {
        Quaterniond turn = new Quaterniond().rotationY(Math.toRadians(30));
        TurnedBoxes ship = deck(turn);
        ship.boxes().add(1, 0, -8, 8, 0.5, 8);
        Body body = new Body(ship);
        Vector3f ahead = new Quaternionf(turn).transform(new Vector3f(0.2f, 0f, 0f));
        for (int i = 0; i < 10; i++) {
            body.move(ahead.x, -0.005, ahead.z);
        }
        Vector3d among = turn.transformInverse(new Vector3d(body.x, body.y, body.z));
        assertEquals(0.5, body.y, 1e-3, "up on it");
        assertEquals(2.0, among.x, 1e-3, "having lost none of its way");
    }

    // ----

    /** A body standing the world's way up, moved through one ship's boxes about the origin, over the world's ground. */
    private static final class Body {

        private final TurnedBoxes ship;
        private final OrientedMover.Result last = new OrientedMover.Result();
        private double x;
        private double y;
        private double z;
        private boolean grounded;
        /** How high the world's own ground is; far under everything where a test gives none. */
        private double ground = -100;

        private Body(TurnedBoxes ship) {
            this.ship = ship;
        }

        void move(double dx, double dy, double dz) {
            BoxList world = new BoxList();
            world.add(-50, ground - 1, -50, 50, ground, 50);
            world.add(ship);
            OrientedBox box = new OrientedBox().standing(x, y, z, new Quaternionf(), 0.3, 0.9);
            OrientedMover.move(box, world, dx, dy, dz, 0.6, grounded, last);
            x += last.mx;
            y += last.my;
            z += last.mz;
            grounded = last.onGround;
        }
    }

    private static TurnedBoxes deck(Quaterniond turn) {
        TurnedBoxes ship = new TurnedBoxes(turn);
        ship.boxes().add(DECK[0], DECK[1], DECK[2], DECK[3], DECK[4], DECK[5]);
        return ship;
    }

    private static Quaterniond randomTurn(Random random) {
        return new Quaterniond(
                        random.nextGaussian(), random.nextGaussian(), random.nextGaussian(), random.nextGaussian())
                .normalize();
    }
}
