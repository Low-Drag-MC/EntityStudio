package com.lowdragmc.entitystudio.core.movement.sweep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import java.util.function.BiConsumer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A turned body moved through the blocks</b> (doc 43, R9.4) — {@code Entity.move}'s answers, against
 * the body's up.
 *
 * <p>⭐ Every case is written standing the world's way up and then run again in each of the six
 * frames a quarter turn apart — the world turned with it, which for blocks is still blocks. A body
 * standing on a wall has to do exactly what a body standing on a floor does, turned: that one
 * property covers the floor, the four walls and the ceiling at once.
 */
class OrientedMoverTest {

    private static final double EPS = 1e-6;
    /** Every up a block world can be turned to without leaving the grid. */
    private static final Vector3f[] UPS = {
        new Vector3f(0, 1, 0),
        new Vector3f(1, 0, 0),
        new Vector3f(-1, 0, 0),
        new Vector3f(0, 0, 1),
        new Vector3f(0, 0, -1),
        new Vector3f(0, -1, 0)
    };

    /** A world written standing up, and what moving through it says. */
    private record Case(double[][] boxes, double dx, double dy, double dz, double step, boolean onGround) {}

    /** The answer, in the world's-up frame the case was written in. */
    private record Answer(
            double mx, double my, double mz, boolean horizontal, boolean vertical, boolean onGround, boolean stepped) {}

    /** Runs {@code c} with the whole world turned so that up is {@code up}, and turns the answer back. */
    private static Answer run(Case c, Vector3f up) {
        int[][] r = rotation(up);
        BoxList world = world(r, c.boxes);
        Quaternionf frame = MovementUtils.worldToGravity(up, new Quaternionf());
        OrientedBox box = new OrientedBox().standing(0, 0, 0, frame, 0.3, 0.9);
        double[] d = turn(r, c.dx, c.dy, c.dz);
        OrientedMover.Result result = new OrientedMover.Result();
        OrientedMover.move(box, world, d[0], d[1], d[2], c.step, c.onGround, result);
        double[] back = turnBack(r, result.mx, result.my, result.mz);
        return new Answer(
                back[0],
                back[1],
                back[2],
                result.horizontalCollision,
                result.verticalCollision,
                result.onGround,
                result.steppedUp);
    }

    /** The blocks of a world written standing up, turned by {@code r}. */
    private static BoxList world(int[][] r, double[][] boxes) {
        BoxList world = new BoxList();
        for (double[] b : boxes) {
            double[] lo = turn(r, b[0], b[1], b[2]);
            double[] hi = turn(r, b[3], b[4], b[5]);
            world.add(
                    Math.min(lo[0], hi[0]),
                    Math.min(lo[1], hi[1]),
                    Math.min(lo[2], hi[2]),
                    Math.max(lo[0], hi[0]),
                    Math.max(lo[1], hi[1]),
                    Math.max(lo[2], hi[2]));
        }
        return world;
    }

    /** The frame as a matrix of whole numbers: a quarter turn in floats is a hair off, a block is not. */
    private static int[][] rotation(Vector3f up) {
        Quaternionf frame = MovementUtils.worldToGravity(up, new Quaternionf());
        int[][] r = new int[3][3];
        for (int column = 0; column < 3; column++) {
            Vector3f axis =
                    frame.transform(new Vector3f(column == 0 ? 1 : 0, column == 1 ? 1 : 0, column == 2 ? 1 : 0));
            r[0][column] = Math.round(axis.x);
            r[1][column] = Math.round(axis.y);
            r[2][column] = Math.round(axis.z);
        }
        return r;
    }

    private static double[] turn(int[][] r, double x, double y, double z) {
        return new double[] {
            r[0][0] * x + r[0][1] * y + r[0][2] * z,
            r[1][0] * x + r[1][1] * y + r[1][2] * z,
            r[2][0] * x + r[2][1] * y + r[2][2] * z
        };
    }

    private static double[] turnBack(int[][] r, double x, double y, double z) {
        return new double[] {
            r[0][0] * x + r[1][0] * y + r[2][0] * z,
            r[0][1] * x + r[1][1] * y + r[2][1] * z,
            r[0][2] * x + r[1][2] * y + r[2][2] * z
        };
    }

    /** The case in every frame, each answer checked by {@code check}. */
    private static void everyWayUp(Case c, BiConsumer<String, Answer> check) {
        for (Vector3f up : UPS) {
            check.accept("up " + up, run(c, up));
        }
    }

    /** A floor under the feet: the top of the block the body stands on is y = 0. */
    private static final double[] FLOOR = {-8, -1, -8, 8, 0, 8};

    /** ⭐ Walking along the floor, pressing into it as the walking mode does: all of it made, and on the ground. */
    @Test
    void walkingAlongTheFloor() {
        everyWayUp(new Case(new double[][] {FLOOR}, 0.2, -0.005, 0.1, 0.6, true), (up, a) -> {
            assertEquals(0.2, a.mx, EPS, up);
            assertEquals(0.1, a.mz, EPS, up);
            assertEquals(0.0, a.my, EPS, up + ": stays on the floor");
            assertTrue(a.onGround, up + ": on the ground");
            assertTrue(a.vertical, up);
            assertFalse(a.horizontal, up);
            assertFalse(a.stepped, up);
        });
    }

    /**
     * ⭐⭐ Where a body lands it rests on the floor, not in it: the next move off the floor is all
     * made, and meets nothing — a jump, a bounce.
     *
     * <p>It used to land a skin deep, and the move after began by being pushed out: it made a little
     * more along its up than it asked, which is how a collision along up is told, and the solver
     * dropped the upward velocity as it does for a head meeting a ceiling. Every jump and every
     * bounce off a surface a turned body had landed on died after one tick — found by a slime wall
     * that bounced a body half a block (doc 43, R9.5).
     */
    @Test
    void aBodyThatLandedLeavesTheFloorFreely() {
        for (Vector3f up : UPS) {
            String at = "up " + up;
            int[][] r = rotation(up);
            BoxList world = world(r, new double[][] {FLOOR});
            Quaternionf frame = MovementUtils.worldToGravity(up, new Quaternionf());
            double[] air = turn(r, 0, 0.5, 0);
            OrientedBox box = new OrientedBox().standing(air[0], air[1], air[2], frame, 0.3, 0.9);
            OrientedMover.Result result = new OrientedMover.Result();

            double[] fall = turn(r, 0, -1, 0);
            OrientedMover.move(box, world, fall[0], fall[1], fall[2], 0.6, false, result);
            assertTrue(result.onGround, at + ": landed");
            assertEquals(-0.5, turnBack(r, result.mx, result.my, result.mz)[1], 1e-12, at + ": on it, not in it");

            double[] jump = turn(r, 0, 0.4, 0.1);
            OrientedMover.move(box, world, jump[0], jump[1], jump[2], 0.6, true, result);
            double[] made = turnBack(r, result.mx, result.my, result.mz);
            assertEquals(0.4, made[1], 1e-12, at + ": all of the jump made");
            assertEquals(0.1, made[2], 1e-12, at);
            assertFalse(result.verticalCollision, at + ": and nothing met along up");
            assertFalse(result.horizontalCollision, at);
            assertFalse(result.onGround, at);
        }
    }

    /** Into a wall: stopped at it, across blocked, still on the ground. */
    @Test
    void walkingIntoAWall() {
        double[] wall = {1.0, 0, -8, 2, 3, 8};
        everyWayUp(new Case(new double[][] {FLOOR, wall}, 1.0, -0.005, 0, 0.6, true), (up, a) -> {
            assertEquals(0.7, a.mx, EPS, up + ": stopped with its side on the wall");
            assertTrue(a.horizontal, up);
            assertTrue(a.onGround, up);
        });
    }

    /** One box as a rigid body answers a sweep, saying whether it may be stepped up onto. */
    private record BodyBox(double[] b, boolean canStepUpOn) implements ObstacleSource {
        @Override
        public boolean sweep(OrientedBox box, double dx, double dy, double dz, boolean ignoreExits, SweepHit out) {
            if (!BoxCast.cast(box, dx, dy, dz, b[0], b[1], b[2], b[3], b[4], b[5], out)) {
                return false;
            }
            out.canStepUpOn = canStepUpOn;
            return true;
        }
    }

    /** Standing the world's way up at the origin, moved by {@code (dx, 0, 0)} with a step of 0.6 over a floor and {@code body}. */
    private static OrientedMover.Result moveOver(double[] block, BodyBox body, double dx) {
        return block == null ? moveThrough(body, dx, FLOOR) : moveThrough(body, dx, FLOOR, block);
    }

    /** The same among {@code blocks} and {@code body}. */
    private static OrientedMover.Result moveThrough(BodyBox body, double dx, double[]... blocks) {
        BoxList world = new BoxList();
        for (double[] block : blocks) {
            world.add(block[0], block[1], block[2], block[3], block[4], block[5]);
        }
        world.setExtra(body);
        Quaternionf frame = MovementUtils.worldToGravity(new Vector3f(0, 1, 0), new Quaternionf());
        OrientedBox box = new OrientedBox().standing(0, 0, 0, frame, 0.3, 0.9);
        OrientedMover.Result result = new OrientedMover.Result();
        OrientedMover.move(box, world, dx, -0.005, 0, 0.6, true, result);
        return result;
    }

    /** Unreal's TryMoveToStepUp: no step onto what stopped the move when that may not be stepped up onto. */
    @Test
    void aBodyThatMayNotBeSteppedOntoIsNoStep() {
        double[] step = {0.5, 0, -8, 3, 0.5, 8};
        assertTrue(moveOver(null, new BodyBox(step, true), 0.4).steppedUp, "a body that may be: stepped onto");
        OrientedMover.Result refused = moveOver(null, new BodyBox(step, false), 0.4);
        assertFalse(refused.steppedUp, "one that may not: no step");
        assertEquals(0.2, refused.mx, EPS, "up against it");
        assertTrue(refused.horizontalCollision);
    }

    /**
     * What a step asks is what stopped the move, not the floor the move's gravity hit first: standing on a body that may
     * not be stepped onto, a block step is climbed; a wall body that may not be stopping it, there is no step even where
     * it would land on a block.
     */
    @Test
    void aStepAsksWhatStoppedTheMoveNotTheFloor() {
        double[] step = {0.5, 0, -8, 3, 0.5, 8};
        assertTrue(
                moveThrough(new BodyBox(FLOOR, false), 0.4, step).steppedUp,
                "on a floor that may not be stepped onto: a block step climbed");
        double[] wall = {0.5, 0, -8, 0.6, 0.5, 8};
        double[] behind = {0.6, 0, -8, 3, 0.5, 8};
        assertTrue(moveThrough(new BodyBox(wall, true), 0.4, FLOOR, behind).steppedUp, "a wall that may: climbed");
        OrientedMover.Result refused = moveThrough(new BodyBox(wall, false), 0.4, FLOOR, behind);
        assertFalse(refused.steppedUp, "a wall that may not: no step, though the block behind it is where it lands");
        assertEquals(0.2, refused.mx, EPS, "up against it");
    }

    /**
     * Unreal's step down onto a surface it may not step up onto, going up: not taken. The block is what stops the move (it
     * comes first of the two at the same face); the body's top, a little above the block's, is what the step lands on.
     */
    @Test
    void aStepThatLandsOnABodyThatMayNotBeSteppedOntoIsNoStep() {
        double[] block = {0.5, 0, -8, 3, 0.5, 8};
        double[] top = {0.5, 0.45, -8, 3, 0.52, 8};
        OrientedMover.Result taken = moveOver(block, new BodyBox(top, true), 0.4);
        assertTrue(taken.steppedUp, "onto a body that may be stepped onto");
        assertEquals(0.52, taken.my, EPS, "on its top");
        assertFalse(moveOver(block, new BodyBox(top, false), 0.4).steppedUp, "onto one that may not: no step");
    }

    /** ⭐ A half-block step: climbed, and stood on. */
    @Test
    void steppingUpAHalfBlock() {
        double[] step = {0.5, 0, -8, 3, 0.5, 8};
        everyWayUp(new Case(new double[][] {FLOOR, step}, 0.4, -0.005, 0, 0.6, true), (up, a) -> {
            assertTrue(a.stepped, up);
            assertEquals(0.5, a.my, EPS, up + ": on top of it");
            assertEquals(0.4, a.mx, EPS, up + ": and the whole way across");
            assertTrue(a.onGround, up);
            assertFalse(a.horizontal, up);
        });
    }

    /** A whole block is higher than the step: blocked. */
    @Test
    void aWholeBlockIsNoStep() {
        double[] block = {0.5, 0, -8, 3, 1.0, 8};
        everyWayUp(new Case(new double[][] {FLOOR, block}, 0.4, -0.005, 0, 0.6, true), (up, a) -> {
            assertFalse(a.stepped, up);
            assertEquals(0.2, a.mx, EPS, up + ": up against it");
            assertTrue(a.horizontal, up);
        });
    }

    /** Not on the ground and not landing: no step, as vanilla — a ledge in mid-air stops the body. */
    @Test
    void noStepInTheAir() {
        double[] ledge = {0.5, -0.25, -8, 3, 0.25, 8}; // a quarter of a block over the feet, no floor
        everyWayUp(new Case(new double[][] {ledge}, 0.4, 0.0, 0, 0.6, false), (up, a) -> {
            assertFalse(a.stepped, up);
            assertEquals(0.2, a.mx, EPS, up + ": up against it");
            assertTrue(a.horizontal, up);
        });
        // and a ledge level with the feet is no obstacle at all: touching is not overlapping
        double[] level = {0.5, -0.5, -8, 3, 0.0, 8};
        everyWayUp(
                new Case(new double[][] {level}, 0.4, 0.0, 0, 0.6, false),
                (up, a) -> assertEquals(0.4, a.mx, EPS, up + ": over it"));
    }

    /**
     * ⭐ A body leaning off the grid finds a block's top too steep to stand on: stood up 50° from the
     * world's, a block top tips at 50° under it, past Unreal's 44.8° — so no step lands there.
     */
    @Test
    void aBlockTopTooSteepIsNoStep() {
        Vector3f up = new Vector3f((float) Math.sin(Math.toRadians(50)), (float) Math.cos(Math.toRadians(50)), 0f);
        Quaternionf frame = MovementUtils.worldToGravity(up, new Quaternionf());
        OrientedBox box = new OrientedBox().standing(0, 0, 0, frame, 0.3, 0.9);
        BoxList world = new BoxList();
        // a low block in the body's way across its up, its top well under the step height
        world.add(-8, -3, -8, 8, box.y - box.reach(1) - 0.05, 8);
        world.add(box.x + box.reach(0) + 0.05, -3, -8, 6, box.y - box.reach(1) + 0.3, 8);
        OrientedMover.Result result = new OrientedMover.Result();
        // across the body's up toward +x, pressing along -up
        Vector3f across = frame.transform(new Vector3f(1, 0, 0)).mul(0.4f);
        Vector3f down = new Vector3f(up).mul(-0.005f);
        OrientedMover.move(box, world, across.x + down.x, across.y + down.y, across.z + down.z, 0.6, true, result);
        assertFalse(result.steppedUp, "no step onto a top too steep to stand on");
    }

    /** Off a ledge: nothing presses back, so not on the ground. */
    @Test
    void walkingOffALedge() {
        double[] ledge = {-8, -1, -8, -0.5, 0, 8}; // ends half a block behind the body's back
        everyWayUp(new Case(new double[][] {ledge}, 0.2, -0.005, 0, 0.6, true), (up, a) -> {
            assertFalse(a.onGround, up);
            assertFalse(a.vertical, up);
            assertEquals(-0.005, a.my, EPS, up + ": the press went into the air");
        });
    }

    /** Falling onto the floor: stopped on it, on the ground. */
    @Test
    void landing() {
        double[] floor = {-8, -2, -8, 8, -0.5, 8};
        everyWayUp(new Case(new double[][] {floor}, 0.1, -1.0, 0, 0.6, false), (up, a) -> {
            assertEquals(-0.5, a.my, EPS, up + ": down to it");
            assertEquals(0.1, a.mx, EPS, up + ": and across, sliding along it");
            assertTrue(a.onGround, up);
        });
    }

    /** A head against the ceiling: stopped along up, not on the ground. */
    @Test
    void aCeiling() {
        double[] ceiling = {-8, 2.0, -8, 8, 3, 8};
        everyWayUp(new Case(new double[][] {FLOOR, ceiling}, 0, 0.5, 0, 0.6, true), (up, a) -> {
            assertEquals(0.2, a.my, EPS, up + ": up until the head touches");
            assertTrue(a.vertical, up);
            assertFalse(a.onGround, up);
        });
    }

    /** Diagonally into a wall: slides along it, keeping the part along the wall. */
    @Test
    void slidingAlongAWall() {
        double[] wall = {0.5, 0, -8, 2, 3, 8};
        everyWayUp(new Case(new double[][] {FLOOR, wall}, 0.4, -0.005, 0.4, 0.6, true), (up, a) -> {
            assertEquals(0.2, a.mx, EPS, up + ": up to the wall");
            assertEquals(0.4, a.mz, EPS, up + ": and all of the part along it");
            assertTrue(a.horizontal, up);
            assertTrue(a.onGround, up);
            // ⚠️ by sliding, not by a step: a step up that finds nothing to climb slides along the
            // wall on its own way across, gets further than a slide that stopped at the crease, and
            // would pass everything above having hidden the crease being lost
            assertFalse(a.stepped, up + ": along the crease, not over anything");
        });
    }

    /** Started a tenth of a block into the floor: pushed out first, then moved. */
    @Test
    void startingInTheFloor() {
        double[] floor = {-8, -1, -8, 8, 0.1, 8};
        everyWayUp(new Case(new double[][] {floor}, 0.2, -0.005, 0, 0.6, true), (up, a) -> {
            assertTrue(a.my > 0.099, up + ": out of the floor: " + a.my);
            assertEquals(0.2, a.mx, 1e-4, up + ": and on with the move");
        });
    }
}
