package com.lowdragmc.entitystudio.core.movement.sweep;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Something else in a body's way</b> (doc 58 §16): a {@link BoxList}'s second source of obstacles — a physics mod's
 * rigid bodies — swept with the boxes, the earlier (or deeper) answer winning either way; and its normals, a rigid body's
 * own surface, left as they are rather than taken for a block's face.
 */
class ObstacleSourceTest {

    private static OrientedBox upright() {
        Quaternionf frame = MovementUtils.worldToGravity(new Vector3f(0f, 1f, 0f), new Quaternionf());
        return new OrientedBox().standing(0, 0, 0, frame, 0.3, 0.9);
    }

    /** A source that answers one hit, whatever it is asked, and counts how it was asked. */
    private static final class Fixed implements ObstacleSource {
        final SweepHit answer = new SweepHit();
        int asked;
        boolean askedIgnoringExits;

        @Override
        public boolean sweep(OrientedBox box, double dx, double dy, double dz, boolean ignoreExits, SweepHit out) {
            asked++;
            askedIgnoringExits |= ignoreExits;
            out.set(answer);
            return true;
        }
    }

    @Test
    void theEarlierOfABlockAndABodyIsMet() {
        BoxList list = new BoxList();
        // a floor block a block below the feet
        list.add(-1, -2, -1, 1, -1, 1);
        Fixed body = new Fixed();
        body.answer.reset();
        body.answer.time = 0.25;
        body.answer.ny = 1;
        body.answer.exactNormal = true;
        list.setExtra(body);

        SweepHit hit = new SweepHit();
        assertTrue(list.sweep(upright(), 0, -2, 0, hit));
        assertEquals(0.25, hit.time, 1e-9, "the body, a quarter of the way, before the block at half");
        assertTrue(hit.exactNormal, "and says its normal is its own");

        body.answer.time = 0.75;
        assertTrue(list.sweep(upright(), 0, -2, 0, hit));
        assertEquals(0.5, hit.time, 1e-6, "the block, at half, before the body");
        assertFalse(hit.exactNormal, "a block's face");
    }

    @Test
    void startingInsideABodyWinsOverABlockAhead() {
        BoxList list = new BoxList();
        list.add(-1, -2, -1, 1, -1, 1);
        Fixed body = new Fixed();
        body.answer.reset();
        body.answer.time = 0;
        body.answer.startPenetrating = true;
        body.answer.depth = 0.1;
        body.answer.ny = 1;
        list.setExtra(body);
        SweepHit hit = new SweepHit();
        assertTrue(list.sweep(upright(), 0, -2, 0, hit));
        assertTrue(hit.startPenetrating, "inside the body: out of it first");
        assertEquals(0.1, hit.depth, 1e-9);
    }

    @Test
    void clearingTheListLetsTheSourceGo() {
        BoxList list = new BoxList();
        list.setExtra(new Fixed());
        list.clear();
        assertTrue(list.extra() == null, "a move's bodies are that move's");
    }

    @Test
    void aBodysOwnNormalIsNotTakenForABlockFace() {
        SweepHit hit = new SweepHit();
        hit.reset();
        hit.nx = -0.34;
        hit.ny = 0.94;
        double[] out = new double[3];
        OrientedMover.impactNormal(hit, 0, -1, 0, out);
        assertEquals(0.0, out[0], 1e-9, "a block's: the face most against the move, straight up");
        assertEquals(1.0, out[1], 1e-9);
        hit.exactNormal = true;
        OrientedMover.impactNormal(hit, 0, -1, 0, out);
        assertEquals(-0.34, out[0], 1e-9, "a body's: its slope as it is");
        assertEquals(0.94, out[1], 1e-9);
    }

    @Test
    void aBodyStoppingAMoveIsMetByTheMover() {
        BoxList list = new BoxList();
        Fixed body = new Fixed();
        body.answer.reset();
        body.answer.time = 0.5;
        body.answer.ny = 1;
        body.answer.exactNormal = true;
        list.setExtra(body);
        OrientedBox box = upright();
        OrientedMover.Result result = new OrientedMover.Result();
        OrientedMover.move(box, list, 0, -1, 0, 0.0, false, result);
        assertTrue(body.asked > 0, "the mover asked the bodies");
        assertEquals(-0.5, result.my, 1e-9, "and stopped where one said");
        assertTrue(result.onGround, "on it");
        assertEquals(1.0, result.groundY, 1e-9, "its own normal the ground's");
    }
}
