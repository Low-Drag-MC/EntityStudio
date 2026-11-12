package com.lowdragmc.entitystudio.core.navigation.follow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.navigation.NavPath;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Following a path, without a world</b> (doc 50 §5.4, §5.5): the request's ids and states as Unreal's, a request
 * replaced and a listener asking again from inside, reaching points and the goal, how fast it is asked to go, the end
 * of a partial path, being stuck and being off the way, and each kind of move as itself.
 */
class PathFollowerTest {

    private static final float DT = 0.05f;

    /** A path through {@code xyz} triples, each reached by the kind beside it. */
    private static NavPath path(boolean partial, Object... pointsAndKinds) {
        return path(partial, false, pointsAndKinds);
    }

    /** A frontier path through {@code xyz} triples: its way goes on into ground not built yet (doc 50 §5.8). */
    private static NavPath frontier(Object... pointsAndKinds) {
        return path(true, true, pointsAndKinds);
    }

    private static NavPath path(boolean partial, boolean frontier, Object... pointsAndKinds) {
        int n = pointsAndKinds.length / 4;
        double[] points = new double[n * 3];
        byte[] kinds = new byte[n];
        float[] costs = new float[n];
        for (int i = 0; i < n; i++) {
            points[i * 3] = ((Number) pointsAndKinds[i * 4]).doubleValue();
            points[i * 3 + 1] = ((Number) pointsAndKinds[i * 4 + 1]).doubleValue();
            points[i * 3 + 2] = ((Number) pointsAndKinds[i * 4 + 2]).doubleValue();
            kinds[i] = (Byte) pointsAndKinds[i * 4 + 3];
            costs[i] = i;
        }
        return new NavPath(points, kinds, costs, partial, frontier, n, new long[0], new long[0]);
    }

    private static final Byte START = NavPath.START;
    private static final Byte WALK = NavPath.WALK;
    private static final Byte JUMP = NavPath.JUMP;
    private static final Byte DROP = NavPath.DROP;
    private static final Byte CLIMB = NavPath.CLIMB;
    private static final Byte SWIM = NavPath.SWIM;
    private static final Byte DOOR = NavPath.DOOR;

    /** Ten blocks along +x, a turn at 5. */
    private static NavPath corner() {
        return path(false, 0.5, 0, 0.5, START, 5.5, 0, 0.5, WALK, 5.5, 0, 6.5, WALK);
    }

    private static PathFollower.Body body(double x, double y, double z) {
        PathFollower.Body body = new PathFollower.Body();
        body.x = x;
        body.y = y;
        body.z = z;
        body.radius = 0.3f;
        body.halfHeight = 0.9f;
        body.stepHeight = 0.6f;
        body.speed = 4.317f;
        return body;
    }

    /** Every notice, in order. */
    private static final class Notices implements PathFollower.Listener {
        final List<Long> ids = new ArrayList<>();
        final List<PathFollowingResult> results = new ArrayList<>();

        @Override
        public void onRequestFinished(long requestId, PathFollowingResult result) {
            ids.add(requestId);
            results.add(result);
        }

        PathFollowingResult last() {
            return results.get(results.size() - 1);
        }
    }

    private static PathFollower follower(Notices notices) {
        PathFollower follower = new PathFollower();
        follower.setListener(notices);
        return follower;
    }

    /**
     * An ideal mover: takes the asked velocity at once, up to its speed across; jumps 1.32 up over ten ticks when the
     * jump is pressed on the ground; climbs at 2.4 a second with it held on a ladder.
     */
    private static void move(PathFollower.Body body, PathFollower.Command command) {
        if (!command.active) {
            return;
        }
        double across = Math.hypot(command.vx, command.vz);
        double scale = across > body.speed ? body.speed / across : 1.0;
        body.x += command.vx * scale * DT;
        body.z += command.vz * scale * DT;
        if (body.swimming) {
            body.y += Math.max(-2.0, Math.min(2.0, command.vy)) * DT;
        }
    }

    // ---- requests ----

    @Test
    void requestsGetNewIdsAndWaitForAPathWhenTheyHaveNone() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        assertEquals(PathFollowingStatus.IDLE, follower.status());
        assertEquals(PathFollower.INVALID_REQUEST, follower.requestId());

        long first = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        assertTrue(first > PathFollower.ANY_REQUEST, "ids are above 0, which means any request, and −1, none");
        assertEquals(PathFollowingStatus.MOVING, follower.status());
        assertEquals(1, follower.segmentEnd());

        long second = follower.requestMove(null, PathFollower.Goal.at(9, 0, 9), 0);
        assertTrue(second > first);
        assertEquals(PathFollowingStatus.WAITING, follower.status());
        assertEquals(List.of(first), notices.ids);

        assertEquals(
                PathFollower.INVALID_REQUEST,
                follower.requestMove(corner(), new PathFollower.Goal(0, 0, 0, -2f, true, 0f, 0f), 0),
                "a negative radius other than −1 is refused");
        assertEquals(second, follower.requestId(), "and the move under way is untouched");
    }

    @Test
    void aReplacedRequestEndsAbortedByANewOneAndKeepsItsVelocity() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        long first = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        long second = follower.requestMove(
                null, PathFollower.Goal.at(9, 0, 9), PathFollowingResult.FORCED_SCRIPT | PathFollowingResult.SUCCESS);

        PathFollowingResult replaced = notices.last();
        assertEquals(first, notices.ids.get(0));
        assertEquals(PathFollowingResult.Code.ABORTED, replaced.code());
        assertTrue(replaced.has(PathFollowingResult.USER_ABORT)
                && replaced.has(PathFollowingResult.NEW_REQUEST)
                && replaced.has(PathFollowingResult.FORCED_SCRIPT));
        assertFalse(replaced.has(PathFollowingResult.SUCCESS), "an abort carries no outcome bits");
        assertTrue(replaced.isInterrupted());

        // waiting for its own path it carries on along the old one, and is not stopped
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(1, 0, 0.5), DT, out);
        assertFalse(out.stop);
        assertTrue(out.active && out.vx > 4.0, "still walking the old way: " + out.vx);
        assertFalse(follower.followingOwnPath());
        assertEquals(second, follower.requestId());

        NavPath own = path(false, 1, 0, 0.5, START, 9, 0, 9, WALK);
        follower.setPath(own);
        assertEquals(PathFollowingStatus.MOVING, follower.status());
        assertSame(own, follower.path());
        assertTrue(follower.followingOwnPath());
    }

    @Test
    void aListenerMayAskForTheNextMoveFromInside() {
        PathFollower follower = new PathFollower();
        long[] next = {PathFollower.INVALID_REQUEST};
        follower.setListener((id, result) -> {
            if (result.isSuccess()) {
                next[0] = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
            }
        });
        follower.requestMove(path(false, 0.5, 0, 0.5, START, 1.5, 0, 0.5, WALK), PathFollower.Goal.at(1.5, 0, 0.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(1.5, 0, 0.5), DT, out);
        assertTrue(out.stop, "the move that ended stops the body");
        assertNotEquals(PathFollower.INVALID_REQUEST, next[0]);
        assertEquals(next[0], follower.requestId(), "and the one asked for from inside is under way");
        assertEquals(PathFollowingStatus.MOVING, follower.status());
    }

    @Test
    void aRequestMadeInsideTheNoticeOfAReplacementIsRefusedAndTheReplacementWins() {
        PathFollower follower = new PathFollower();
        long[] fromInside = {0};
        follower.setListener((id, result) -> {
            if (result.has(PathFollowingResult.NEW_REQUEST)) {
                fromInside[0] = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
            }
        });
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        NavPath replacement = path(false, 0.5, 0, 0.5, START, 0.5, 0, 9.5, WALK);
        long id = follower.requestMove(replacement, PathFollower.Goal.at(0.5, 0, 9.5), 0);
        assertEquals(PathFollower.INVALID_REQUEST, fromInside[0], "refused, not taken and silently dropped");
        assertEquals(id, follower.requestId());
        assertSame(replacement, follower.path());
    }

    @Test
    void anAbortStopsTheBodyAndCarriesNoOutcome() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        assertFalse(follower.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST), "nothing to stop");
        long id = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        assertFalse(follower.abortMove(0, id + 1000), "another request's id");
        assertTrue(follower.abortMove(
                PathFollowingResult.MOVEMENT_STOP | PathFollowingResult.BLOCKED, PathFollower.ANY_REQUEST));
        assertEquals(PathFollowingResult.Code.ABORTED, notices.last().code());
        assertTrue(notices.last().has(PathFollowingResult.MOVEMENT_STOP));
        assertFalse(notices.last().has(PathFollowingResult.BLOCKED));
        assertEquals(PathFollowingStatus.IDLE, follower.status());
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(1, 0, 0.5), DT, out);
        assertTrue(out.stop);
        assertFalse(out.active);
    }

    @Test
    void aPausedMoveStopsTheBodyAndResumesWithItsOwnId() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        NavPath path = corner();
        PathFollower.Goal goal = PathFollower.Goal.at(5.5, 0, 6.5);
        long id = follower.requestMove(path, goal, 0);
        assertTrue(follower.pauseMove(id));
        assertFalse(follower.pauseMove(id), "already paused");
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(1, 0, 0.5), DT, out);
        assertTrue(out.stop);
        follower.follow(body(1, 0, 0.5), DT, out);
        assertFalse(out.active || out.stop, "paused, nothing is asked");

        assertEquals(id, follower.requestMove(path, goal, 0), "the same path and goal resume it");
        assertEquals(PathFollowingStatus.MOVING, follower.status());
        assertTrue(notices.ids.isEmpty(), "and nothing ended");

        assertTrue(follower.pauseMove(PathFollower.ANY_REQUEST));
        assertTrue(follower.resumeMove(id));
        assertFalse(follower.resumeMove(id), "only a paused move resumes");
    }

    @Test
    void aPathWaitedForTooLongIsInvalid() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(null, PathFollower.Goal.at(5, 0, 5), 0);
        PathFollower.Command out = new PathFollower.Command();
        for (int i = 0; i < 19; i++) {
            follower.follow(body(0, 0, 0), DT, out);
        }
        assertEquals(PathFollowingStatus.WAITING, follower.status(), "a second is waited for");
        // the twentieth tick is a second, give or take a float
        for (int i = 0; i < 2 && follower.status() != PathFollowingStatus.IDLE; i++) {
            follower.follow(body(0, 0, 0), DT, out);
        }
        assertEquals(PathFollowingStatus.IDLE, follower.status());
        assertEquals(PathFollowingResult.Code.INVALID, notices.last().code());
        assertEquals(PathFollowingResult.INVALID_PATH, notices.last().flags(), "INVALID has no bit of its own");
        assertTrue(out.stop);
    }

    @Test
    void noPathFoundIsInvalidWhenWaitingAndAbortedWhenFollowing() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(null, PathFollower.Goal.at(5, 0, 5), 0);
        follower.pathNotFound();
        assertEquals(PathFollowingResult.Code.INVALID, notices.last().code());

        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.repathRequested();
        assertTrue(follower.isRepathPending());
        follower.pathNotFound();
        assertEquals(PathFollowingResult.Code.ABORTED, notices.last().code());
        assertTrue(notices.last().has(PathFollowingResult.INVALID_PATH));
    }

    @Test
    void aMoveThatEndsAtOnceIsToldWithANewId() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        long under = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        long id = follower.requestMoveWithImmediateFinish(
                PathFollowingResult.of(PathFollowingResult.Code.SUCCESS, PathFollowingResult.ALREADY_AT_GOAL), 0);
        assertTrue(id > under);
        assertEquals(List.of(under, id), notices.ids);
        assertTrue(notices.results.get(0).has(PathFollowingResult.NEW_REQUEST));
        assertFalse(notices.results.get(0).has(PathFollowingResult.FORCED_SCRIPT), "nobody forced it");
        assertTrue(notices.last().isSuccess() && notices.last().has(PathFollowingResult.ALREADY_AT_GOAL));
        assertTrue(follower.lastMoveReachedGoal());
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(1, 0, 0.5), DT, out);
        assertTrue(out.stop, "the replaced move's body is stopped");
    }

    /**
     * A script's move to where the body already is ends the move under way as any move a script asks for does —
     * {@code FORCED_SCRIPT} with {@code NEW_REQUEST} — as Unreal's {@code MoveToLocation} aborts it so before asking.
     */
    @Test
    void aMoveThatEndsAtOnceEndsTheOneUnderWayWithTheFlagsItWasAskedWith() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        long under = follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.requestMoveWithImmediateFinish(
                PathFollowingResult.of(PathFollowingResult.Code.SUCCESS, PathFollowingResult.ALREADY_AT_GOAL),
                PathFollowingResult.FORCED_SCRIPT);
        assertEquals(under, notices.ids.get(0));
        PathFollowingResult replaced = notices.results.get(0);
        assertEquals(PathFollowingResult.Code.ABORTED, replaced.code());
        assertTrue(
                replaced.has(PathFollowingResult.NEW_REQUEST)
                        && replaced.has(PathFollowingResult.FORCED_SCRIPT)
                        && replaced.has(PathFollowingResult.USER_ABORT),
                "forced, a new request: " + replaced);
        assertTrue(notices.last().isSuccess() && notices.last().has(PathFollowingResult.ALREADY_AT_GOAL));
    }

    // ---- reaching ----

    @Test
    void aPointIsReachedGonePastOrStoodOnAndNotBeside() {
        PathFollower follower = new PathFollower();
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(4.0, 0, 0.5), DT, out);
        assertEquals(1, follower.segmentEnd(), "short of the corner");
        follower.follow(body(5.55, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd(), "gone past it, along the way into it");

        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.follow(body(5.4, 0, 0.9), DT, out);
        assertEquals(1, follower.segmentEnd(), "beside it, short of it: not reached");
        follower.follow(body(5.5, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd(), "stood on");
    }

    @Test
    void theGoalIsReachedWithinTheRadiiAndTheHeightAndNeverInTheAir() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        PathFollower.Command out = new PathFollower.Command();
        // a tenth of the radius plus 1.1 of it: 0.03 + 0.33 — looked for on the last stretch, past the corner
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.follow(body(5.6, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd());
        follower.follow(body(5.5, 0, 6.5 - 0.37), DT, out);
        assertTrue(notices.ids.isEmpty(), "just outside");
        PathFollower.Body above = body(5.5, 0.96, 6.5 - 0.35);
        follower.follow(above, DT, out);
        assertTrue(notices.ids.isEmpty(), "within across, above its half height × 1.05");
        PathFollower.Body falling = body(5.5, 0, 6.5);
        falling.airborne = true;
        follower.follow(falling, DT, out);
        assertTrue(notices.ids.isEmpty(), "in the air nothing is judged");
        follower.follow(body(5.5, 0.9, 6.5 - 0.35), DT, out);
        assertTrue(notices.last().isSuccess());
        assertTrue(out.stop);
        assertTrue(follower.lastMoveReachedGoal());

        // a goal given its own radius and half height: both count too
        follower.requestMove(corner(), new PathFollower.Goal(5.5, 0.9, 6.5, 0f, false, 0.5f, 0.9f), 0);
        follower.follow(body(5.6, 0, 0.5), DT, out);
        follower.follow(body(5.5, -0.5, 6.5 - 0.49), DT, out);
        assertEquals(2, notices.ids.size());
        assertTrue(
                notices.last().isSuccess(),
                "within the goal's own radius, and 1.4 under it: its half height and ours × 1.05 reach that far");
    }

    @Test
    void itIsAskedForFullSpeedAlongTheWayAndToArriveAtTheGoal() {
        PathFollower follower = new PathFollower();
        PathFollower.Command out = new PathFollower.Command();
        // reached only standing on it, so the last stretch can be asked about
        follower.requestMove(corner(), new PathFollower.Goal(5.5, 0, 6.5, 0f, false, 0f, 0f), 0);
        follower.follow(body(5.45, 0, 0.5), DT, out);
        assertEquals(1, follower.segmentEnd());
        assertEquals(
                4.317, Math.hypot(out.vx, out.vz), 1.0E-6, "a twentieth of a block from the corner, still full speed");
        follower.follow(body(4.0, 0, 0.5), DT, out);
        assertEquals(1.5 / DT, Math.hypot(out.vx, out.vz), 1.0E-6, "far from it, where it should be next tick");
        assertEquals(1.0, out.faceX, 1.0E-9, "facing the way");

        follower.follow(body(5.6, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd());
        follower.follow(body(5.5, 0, 6.3), DT, out);
        assertEquals(0.2 / DT, Math.hypot(out.vx, out.vz), 1.0E-6, "into the goal: where it should be next tick");
        assertEquals(1.0, out.faceZ, 1.0E-9);
    }

    @Test
    void anIdealBodyWalksTheWholeWayAndArrives() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        PathFollower.Command out = new PathFollower.Command();
        int ticks = 0;
        while (notices.ids.isEmpty() && ticks < 200) {
            follower.follow(body, DT, out);
            move(body, out);
            ticks++;
        }
        assertTrue(notices.last().isSuccess(), "ended " + notices.last());
        // eleven blocks at 4.317 a second is 51 ticks; arriving within the reach radius saves a couple, going a
        // little past the corner costs one
        assertTrue(ticks >= 48 && ticks <= 54, "in " + ticks + " ticks");
    }

    // ---- partial paths ----

    @Test
    void theEndOfAPartialPathAsksOnceAndEndsBlockedWhenItGetsNoNearer() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        NavPath partial = path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK);
        follower.requestMove(partial, PathFollower.Goal.at(9.5, 0, 0.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(4.0, 0, 0.5), DT, out);
        assertFalse(out.repath, "not there yet");
        assertEquals(0.5 / DT, out.vx, 1.0E-9, "walking to the end of it, not to the goal beyond");

        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.repath, "at its end, a new path");
        assertTrue(out.active && out.vx == 0, "standing meanwhile");
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertFalse(out.repath, "once");

        follower.setPath(path(true, 4.5, 0, 0.5, START, 4.6, 0, 0.5, WALK));
        PathFollowingResult result = notices.last();
        assertEquals(PathFollowingResult.Code.BLOCKED, result.code());
        assertTrue(result.has(PathFollowingResult.PARTIAL_PATH) && result.has(PathFollowingResult.BLOCKED));
        assertFalse(follower.lastMoveReachedGoal());
    }

    @Test
    void theEndOfAPartialPathGoesOnWhenTheNewOneGetsNearer() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(9.5, 0, 0.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.repath);
        NavPath nearer = path(false, 4.5, 0, 0.5, START, 9.5, 0, 0.5, WALK);
        follower.setPath(nearer);
        assertTrue(notices.ids.isEmpty());
        assertSame(nearer, follower.path());
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.vx > 4.0);
    }

    /**
     * At the end of a frontier path — its way going on into ground not built yet — a new one is taken if it goes on
     * from there at all, whichever way: round a wall found there it leads away from the goal for a while (doc 50 §5.8).
     * One that ends where it was ends the move, as a partial one that gets no nearer does.
     */
    @Test
    void theEndOfAFrontierPathGoesOnWhicheverWayTheNewOneLeads() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        PathFollower.Command out = new PathFollower.Command();
        follower.requestMove(frontier(0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(30.5, 0, 0.5), 0);
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.repath, "at its end, a new path");
        NavPath round = frontier(4.5, 0, 0.5, START, 4.5, 0, 12.5, WALK);
        follower.setPath(round);
        assertTrue(notices.ids.isEmpty(), "taken: it goes on, though further from the goal than where it stands");
        assertSame(round, follower.path());

        follower.follow(body(4.5, 0, 12.5), DT, out);
        assertTrue(out.repath);
        follower.setPath(frontier(4.5, 0, 12.5, START, 4.6, 0, 12.5, WALK));
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code(), "one that goes nowhere ends it");
        assertTrue(notices.last().has(PathFollowingResult.PARTIAL_PATH));

        // at the end of an ordinary partial path — the foot of a wall — a frontier one round it is taken just the same
        // (review C3: the rule went by the old path only)
        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(30.5, 0, 0.5), 0);
        int told = notices.ids.size();
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.repath);
        assertTrue(follower.takes(round), "said beforehand, for whoever finds it");
        follower.setPath(round);
        assertEquals(told, notices.ids.size(), "taken: a way on, though away from the goal");
    }

    /** At the end of a frontier path, the wait for the next is not given up while the ground past it is coming. */
    @Test
    void theEndOfAFrontierPathWaitsWhileTheGroundIsComing() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        PathFollower.Command out = new PathFollower.Command();
        follower.requestMove(frontier(0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(30.5, 0, 0.5), 0);
        for (int i = 0; i < 60; i++) {
            follower.awaitingGround();
            follower.follow(body(4.5, 0, 0.5), DT, out);
        }
        assertTrue(notices.ids.isEmpty(), "three seconds, still waiting: the ground is coming");
        for (int i = 0; i < 22; i++) {
            follower.follow(body(4.5, 0, 0.5), DT, out);
        }
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code(), "and its wait runs out once it is not");
    }

    /**
     * Going on through ground not built yet, a move gives up once it has walked eight times as far as its goal lay and
     * 128 blocks more — a goal nobody can reach is not walked round for ever (doc 50 §5.8) — and never more than 448
     * blocks longer than straight, and 128 more (review D6). A body flung across has not walked it. A path through
     * built ground is walked however long it is.
     */
    @Test
    void goingOnThroughGroundNotBuiltGivesUpPastEightTimesTheWayThere() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        PathFollower.Command out = new PathFollower.Command();
        // the goal 10 blocks away, across: given up at 8 × 10 + 128 = 208 blocks walked
        follower.requestMove(frontier(0.5, 0, 0.5, START, 0.5, 0, 300.5, WALK), PathFollower.Goal.at(10.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        for (int i = 0; i < 2000 && notices.ids.isEmpty() && body.z < 180.5; i++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertTrue(notices.ids.isEmpty(), "still going, 180 blocks walked");
        // flung forty blocks back along its way in a tick: no walk — counted, it would be past 208 at once (review U4)
        body.z -= 40;
        follower.follow(body, DT, out);
        assertTrue(notices.ids.isEmpty(), "still going after it was flung forty blocks back");
        for (int i = 0; i < 2000 && notices.ids.isEmpty(); i++) {
            move(body, out);
            follower.follow(body, DT, out);
        }
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code());
        assertTrue(notices.last().has(PathFollowingResult.PARTIAL_PATH));
        assertEquals(
                168.5, body.z, 0.5, "given up once 208 blocks were walked — the forty it was flung not among them");

        follower.requestMove(
                path(true, 0.5, 0, 0.5, START, 0.5, 0, 300.5, WALK), PathFollower.Goal.at(10.5, 0, 0.5), 0);
        body = body(0.5, 0, 0.5);
        int told = notices.ids.size();
        for (int i = 0; i < 2000 && !out.repath; i++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertEquals(told, notices.ids.size(), "through built ground, walked to its end");
        assertTrue(body.z > 299, "all 300 blocks: " + body.z);

        // and the walk before is not counted: from 300 blocks out, a frontier path back towards the goal is followed —
        // its limit min(8 × 300, 300 + 448) + 128 from here — not given up at once (review C2: counted from the move's
        // start, a long chase gave up the moment its goal stepped off the built ground)
        follower.setPath(frontier(0.5, 0, 300.5, START, 0.5, 0, 250.5, WALK));
        for (int i = 0; i < 20; i++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertEquals(told, notices.ids.size(), "still going, 300 blocks walked before");

        // a goal 300 blocks off across: the way round it grows no longer than 448 blocks past straight — given up at
        // 300 + 448 + 128 = 876 blocks walked, not at 8 × 300 + 128 (review D6: an island across the water, its shore
        // walked round for ten minutes)
        follower.requestMove(
                frontier(0.5, 0, 0.5, START, 0.5, 0, 1200.5, WALK), PathFollower.Goal.at(300.5, 0, 0.5), 0);
        body = body(0.5, 0, 0.5);
        told = notices.ids.size();
        for (int i = 0; i < 8000 && notices.ids.size() == told; i++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertEquals(told + 1, notices.ids.size(), "given up on");
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code());
        assertEquals(876.5, body.z, 0.5, "once 876 blocks were walked");
    }

    @Test
    void theEndOfAPartialPathEndsBlockedWhenNoNewPathComes() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(9.5, 0, 0.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(4.5, 0, 0.5), DT, out);
        follower.pathNotFound();
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code());
        assertTrue(notices.last().has(PathFollowingResult.PARTIAL_PATH));

        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(9.5, 0, 0.5), 0);
        for (int i = 0; i < 22; i++) {
            follower.follow(body(4.5, 0, 0.5), DT, out);
        }
        assertEquals(2, notices.ids.size(), "nothing came within the waiting timeout");
        assertTrue(notices.last().has(PathFollowingResult.PARTIAL_PATH));
    }

    // ---- stuck, off the way ----

    @Test
    void aBodyThatDoesNotMoveForTenSamplesIsBlocked() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        int ticks = 0;
        while (notices.ids.isEmpty() && ticks < 400) {
            follower.follow(body(2.0 + (ticks % 2) * 0.01, 0, 0.5), DT, out);
            ticks++;
        }
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code());
        assertFalse(notices.last().has(PathFollowingResult.PARTIAL_PATH));
        // the first sample at once, then one every half second: the tenth at 4.5 s (a tick either way, floats)
        assertTrue(ticks >= 91 && ticks <= 101, "blocked after " + ticks + " ticks");
        assertTrue(out.stop);

        // in the air it is not sampled; and with detection off it is never blocked
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        PathFollower.Body falling = body(2.0, 0, 0.5);
        falling.airborne = true;
        for (int i = 0; i < 200; i++) {
            follower.follow(falling, DT, out);
        }
        follower.useBlockDetection = false;
        for (int i = 0; i < 200; i++) {
            follower.follow(body(2.0, 0, 0.5), DT, out);
        }
        assertEquals(1, notices.ids.size());
    }

    /**
     * Stuck detection switched part way through a move — Unreal's {@code SetBlockDetectionState}: switched on, the move
     * under way is judged from then, from a first sample; switched off and on again, its samples start over (G3c review
     * M1: switched from a script it waited for the next move).
     */
    @Test
    void stuckDetectionSwitchedDuringAMoveIsTakenUpAtOnceAndStartsOver() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.setBlockDetection(false);
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        for (int i = 0; i < 200; i++) {
            follower.follow(body(2.0, 0, 0.5), DT, out);
        }
        assertTrue(notices.ids.isEmpty(), "off: never blocked");
        follower.setBlockDetection(true);
        int ticks = 0;
        while (notices.ids.isEmpty() && ticks < 400) {
            follower.follow(body(2.0 + (ticks % 2) * 0.01, 0, 0.5), DT, out);
            ticks++;
        }
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code(), "on: the move under way judged");
        assertTrue(ticks >= 91 && ticks <= 101, "from a first sample when it was switched on: " + ticks + " ticks");

        // nine samples in, switched off and on again: the tenth sample would have ended it
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        for (int i = 0; i < 85; i++) {
            follower.follow(body(2.0, 0, 0.5), DT, out);
        }
        follower.setBlockDetection(false);
        follower.setBlockDetection(true);
        for (int i = 0; i < 20; i++) {
            follower.follow(body(2.0, 0, 0.5), DT, out);
        }
        assertEquals(1, notices.ids.size(), "its samples started over");
    }

    @Test
    void aBodyKnockedOffItsWayAsksForANewPathOnce() {
        PathFollower follower = new PathFollower();
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(2.0, 0, 1.3), DT, out);
        assertFalse(out.repath, "less than a block aside");
        follower.follow(body(2.0, 0, 1.6), DT, out);
        assertTrue(out.repath, "more than a block aside");
        follower.follow(body(2.0, 0, 1.7), DT, out);
        assertFalse(out.repath, "once, until a path comes");
        assertTrue(out.vx > 0, "and still steered meanwhile");
        follower.setPath(path(false, 2.0, 0, 1.7, START, 5.5, 0, 6.5, WALK));
        follower.follow(body(2.0, 0, 1.7), DT, out);
        assertFalse(out.repath);

        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.follow(body(2.0, -1.6, 0.5), DT, out);
        assertTrue(out.repath, "fallen below a walk");

        follower.requestMove(
                path(false, 0.5, 3, 0.5, START, 1.5, 0, 0.5, DROP, 6.5, 0, 0.5, WALK),
                PathFollower.Goal.at(6.5, 0, 0.5),
                0);
        follower.follow(body(0.9, 3, 0.5), DT, out);
        assertFalse(out.repath, "a drop goes down by design");
    }

    // ---- each kind of move ----

    @Test
    void aJumpIsPressedAtTheTakeOffLetGoAndPressedAgainAfterAFailedTry() {
        PathFollower follower = new PathFollower();
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 3.5, 0, 0.5, WALK, 4.5, 1, 0.5, JUMP, 8.5, 1, 0.5, WALK),
                PathFollower.Goal.at(8.5, 1, 0.5),
                0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(3.0, 0, 0.5), DT, out);
        assertEquals(1, follower.segmentEnd());
        assertFalse(out.jump);
        assertTrue(out.vx >= 4.317, "at full speed up to the take-off: " + out.vx);

        follower.follow(body(3.2, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd(), "the take-off is reached a little before its middle");
        assertTrue(out.jump, "and the jump pressed from there");
        follower.follow(body(3.4, 0, 0.5), DT, out);
        assertFalse(out.jump, "let go the tick after");
        PathFollower.Body up = body(3.6, 0.8, 0.5);
        up.airborne = true;
        follower.follow(up, DT, out);
        assertFalse(out.jump);
        assertTrue(out.vx > 0, "steered in the air");
        follower.follow(body(3.6, 0, 0.5), DT, out);
        assertTrue(out.jump, "back on the ground below it: another try");
        follower.follow(body(3.6, 0, 0.5), DT, out);
        follower.follow(body(4.2, 1, 0.5), DT, out);
        assertFalse(out.jump, "on top, not again");
    }

    @Test
    void aLadderIsClimbedWithTheJumpHeldAndCentredOn() {
        PathFollower follower = new PathFollower();
        NavPath ladder = path(
                false, 0.5, 0, 0.5, START, 1.5, 0, 0.5, WALK, 1.5, 1, 0.5, CLIMB, 1.5, 2, 0.5, CLIMB, 2.5, 3, 0.5,
                CLIMB, 6.5, 3, 0.5, WALK);
        follower.requestMove(ladder, PathFollower.Goal.at(6.5, 3, 0.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        PathFollower.Body foot = body(1.5, 0, 0.5);
        follower.follow(foot, DT, out);
        assertEquals(2, follower.segmentEnd());
        assertTrue(out.jump, "the rung above: held");

        PathFollower.Body climbing = body(1.45, 0.6, 0.5);
        climbing.climbing = true;
        follower.follow(climbing, DT, out);
        assertEquals(2, follower.segmentEnd(), "half a block short is not there");
        assertTrue(out.jump);
        assertEquals(0.05 / DT, Math.hypot(out.vx, out.vz), 1.0E-6, "centred on the column, not swung across it");

        climbing.y = 2.1;
        climbing.x = 1.5;
        climbing.z = 0.5;
        follower.follow(climbing, DT, out);
        assertEquals(4, follower.segmentEnd(), "up past both rungs, to the top");
        assertTrue(out.jump && out.vx > 0, "up and over");

        // and down again, from the top of what it climbs down into
        follower.requestMove(
                path(false, 1.5, 3, 0.5, START, 0.5, 2, 0.5, CLIMB, 0.5, 0, 0.5, CLIMB),
                PathFollower.Goal.at(0.5, 0, 0.5),
                0);
        follower.follow(body(1.2, 3, 0.5), DT, out);
        assertFalse(out.descend, "not over it yet");
        follower.follow(body(0.7, 3, 0.5), DT, out);
        assertTrue(out.descend && !out.jump, "standing over it: let go of the top");
        assertTrue(
                Math.hypot(out.vx, out.vz) >= 4.317f - 1.0E-6,
                "and walking on through: centred over a ladder, a body stands on its plate");
        PathFollower.Body sliding = body(0.45, 2.5, 0.5);
        sliding.climbing = true;
        follower.follow(sliding, DT, out);
        assertFalse(out.descend || out.jump, "on it, sliding down");
        assertEquals(0.05 / DT, Math.hypot(out.vx, out.vz), 1.0E-6, "centred, once the ladder has it");
    }

    @Test
    void aShutDoorIsWalkedUpToStoodAtAndOpenedBeforeGoingThrough() {
        PathFollower follower = new PathFollower();
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 3.5, 0, 0.5, WALK, 4.5, 0, 0.5, DOOR, 5.5, 0, 0.5, WALK),
                PathFollower.Goal.at(5.5, 0, 0.5),
                0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(3.3, 0, 0.5), DT, out);
        assertEquals(1, follower.segmentEnd());
        assertEquals(0.2 / DT, out.vx, 1.0E-6, "up to the front of the door no faster than gets it there");
        follower.follow(body(3.35, 0, 0.5), DT, out);
        assertEquals(1, follower.segmentEnd(), "the front is stood on, not nearly");

        follower.follow(body(3.5, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd());
        assertEquals(2, out.door, "the door is asked for");
        assertTrue(out.active && out.vx == 0 && out.vz == 0, "standing meanwhile");
        follower.follow(body(3.5, 0, 0.5), DT, out);
        assertEquals(2, out.door, "until it is open");
        follower.doorOpened(2);
        follower.follow(body(3.5, 0, 0.5), DT, out);
        assertEquals(-1, out.door);
        assertTrue(out.vx > 4.0, "then through");
    }

    @Test
    void aDoorwayIsAimedAtWhereTheAdjusterSays() {
        PathFollower follower = new PathFollower();
        follower.setPointAdjuster((path, index, xyz) -> {
            if (index == 2) {
                xyz[2] += 3.0 / 32.0;
            }
        });
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 3.5, 0, 0.5, WALK, 4.5, 0, 0.5, WALK, 5.5, 0, 0.5, WALK),
                PathFollower.Goal.at(5.5, 0, 0.5),
                0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(3.5, 0, 0.5), DT, out);
        assertEquals(2, follower.segmentEnd());
        assertEquals(Math.atan2(3.0 / 32.0, 1.0), Math.atan2(out.vz, out.vx), 1.0E-9);
    }

    @Test
    void aSwimmerIsAskedForTheVerticalAsWell() {
        PathFollower follower = new PathFollower();
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 5.5, 0, 0.5, SWIM, 6.5, 1, 0.5, WALK),
                PathFollower.Goal.at(6.5, 1, 0.5),
                0);
        PathFollower.Command out = new PathFollower.Command();
        PathFollower.Body deep = body(1.0, -0.7, 0.5);
        deep.swimming = true;
        follower.follow(deep, DT, out);
        assertEquals(0.7 / DT, out.vy, 1.0E-9, "up to the surface it swims at");
        PathFollower.Body atBank = body(5.6, 0, 0.5);
        atBank.swimming = true;
        follower.follow(atBank, DT, out);
        assertEquals(2, follower.segmentEnd());
        assertTrue(out.vy > 0, "and up onto the bank");
        PathFollower.Body walking = body(1.0, 0, 0.5);
        follower.requestMove(path(false, 0.5, 0, 0.5, START, 5.5, 0, 0.5, WALK), PathFollower.Goal.at(5.5, 0, 0.5), 0);
        follower.follow(walking, DT, out);
        assertEquals(0, out.vy, "walking, the vertical is the ground's");
    }

    // ---- the review round's (G3b) ----

    /**
     * Passing near the goal on the wrong side of a wall is not being there: the goal is looked for only on the
     * stretches within the acceptance radius of the way's end — Unreal's precise acceptance check (review S1).
     */
    @Test
    void theGoalIsLookedForOnlyOnTheStretchesNearTheEndOfTheWay() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        // round a wall between z 2.5 and 4.5: out along x, up z, back along x and down to the goal beside the start
        NavPath round = path(
                false, 0.5, 0, 2.5, START, 6.5, 0, 2.5, WALK, 6.5, 0, 6.5, WALK, 2.5, 0, 6.5, WALK, 2.5, 0, 4.5, WALK);
        follower.requestMove(round, new PathFollower.Goal(2.5, 0, 4.5, 2f, true, 0f, 0f), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(2.5, 0, 2.5), DT, out);
        assertTrue(
                notices.ids.isEmpty(), "two across from the goal — within 2.33 — but on the first stretch: not there");
        follower.follow(body(6.6, 0, 2.5), DT, out);
        follower.follow(body(6.5, 0, 6.6), DT, out);
        follower.follow(body(4.0, 0, 6.5), DT, out);
        assertTrue(notices.ids.isEmpty(), "on the stretches near the end, 2.5 across: not yet");
        follower.follow(body(3.5, 0, 6.5), DT, out);
        assertTrue(notices.last().isSuccess(), "2.24 across, on them: there");
    }

    /** A move that ends while the body is in the air leaves it its jump, as Unreal's does (review S4). */
    @Test
    void aMoveThatEndsInTheAirDoesNotStopTheBodyThere() {
        PathFollower follower = new PathFollower();
        PathFollower.Command out = new PathFollower.Command();
        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST);
        PathFollower.Body jumping = body(2.0, 0.8, 0.5);
        jumping.airborne = true;
        follower.follow(jumping, DT, out);
        assertFalse(out.stop, "half way up a jump it is not stopped: it would fall straight back down");
        follower.follow(body(2.0, 1.0, 0.5), DT, out);
        assertFalse(out.stop, "nor when it lands: that stop was for then");

        follower.requestMove(corner(), PathFollower.Goal.at(5.5, 0, 6.5), 0);
        follower.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST);
        follower.follow(body(2.0, 0, 0.5), DT, out);
        assertTrue(out.stop, "on the ground it is");
    }

    /**
     * At the end of a partial path a whole one is taken however near its end lies across, and a partial one by how
     * near it ends up and down too — the goal may be right overhead, up stairs not known before (review S5).
     */
    @Test
    void aWholePathFoundAtThePartialEndIsTakenAndNearerCountsUpAndDown() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        PathFollower.Command out = new PathFollower.Command();
        // a fifth of a block short of a goal that must be stood on exactly
        PathFollower.Goal exact = new PathFollower.Goal(4.7, 0, 0.5, 0f, false, 0f, 0f);
        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), exact, 0);
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.repath);
        NavPath whole = path(false, 4.5, 0, 0.5, START, 4.7, 0, 0.5, WALK);
        follower.setPath(whole);
        assertTrue(notices.ids.isEmpty(), "taken: it reaches the goal, though it ends no quarter-block nearer");
        assertSame(whole, follower.path());

        // a floor under the goal, then a partial path that ends a floor up, right under it no nearer across
        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(4.5, 4, 0.5), 0);
        int told = notices.ids.size();
        follower.follow(body(4.5, 0, 0.5), DT, out);
        assertTrue(out.repath);
        NavPath upstairs = path(true, 4.5, 0, 0.5, START, 8.5, 3, 0.5, WALK, 4.5, 3, 0.5, WALK);
        follower.setPath(upstairs);
        assertEquals(told, notices.ids.size(), "taken: three blocks nearer, up");
        assertSame(upstairs, follower.path());
    }

    /**
     * Knocked a block down off the ledge it walks along, it has left its way; walked up straightened stairs and on
     * across a floor, a block and a half above the straight line between the ends, it has not (review S6).
     */
    @Test
    void aBlockDownOffALedgeIsOffTheWayAndStairsThenAFloorAreNot() {
        PathFollower follower = new PathFollower();
        PathFollower.Command out = new PathFollower.Command();
        follower.requestMove(path(false, 0.5, 3, 0.5, START, 8.5, 3, 0.5, WALK), PathFollower.Goal.at(8.5, 3, 0.5), 0);
        follower.follow(body(3.0, 2.0, 0.5), DT, out);
        assertTrue(out.repath, "a block under the ledge");

        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 20.5, 2, 0.5, WALK), PathFollower.Goal.at(20.5, 2, 0.5), 0);
        follower.follow(body(4.5, 2.0, 0.5), DT, out);
        assertFalse(out.repath, "at the top of the stairs: 1.6 over the line, under the higher end");
    }

    /**
     * Nothing ends on a ladder — let go there, a body slides back down — and a rung is reached by getting to it, not
     * by being half a block under it (review S7).
     */
    @Test
    void nothingEndsOnALadderAndARungHalfABlockUpIsNotReached() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        PathFollower.Command out = new PathFollower.Command();
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 0.5, 1, 0.5, CLIMB, 0.5, 2, 0.5, CLIMB, 0.5, 3, 0.5, CLIMB),
                PathFollower.Goal.at(0.5, 3, 0.5),
                0);
        PathFollower.Body climbing = body(0.5, 2.2, 0.5);
        climbing.climbing = true;
        follower.follow(climbing, DT, out);
        assertEquals(3, follower.segmentEnd());
        assertTrue(notices.ids.isEmpty(), "0.8 under the goal, within its height — but on the ladder: not ended");
        assertTrue(out.jump, "still climbing");

        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 0.5, 1, 0.5, CLIMB, 0.5, 2, 0.5, CLIMB),
                PathFollower.Goal.at(0.5, 2, 0.5),
                0);
        PathFollower.Body under = body(0.5, 0.55, 0.5);
        under.climbing = true;
        follower.follow(under, DT, out);
        assertEquals(1, follower.segmentEnd(), "0.45 under the first rung: not there yet");
        assertTrue(out.jump);
    }

    /** Stuck detection keeps the world's time: a jump that fails over and over is stuck within seconds (review S9). */
    @Test
    void aJumpThatKeepsFailingIsStuckToo() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 2.5, 0, 0.5, WALK, 3.5, 1, 0.5, JUMP, 6.5, 1, 0.5, WALK),
                PathFollower.Goal.at(6.5, 1, 0.5),
                0);
        PathFollower.Command out = new PathFollower.Command();
        int ticks = 0;
        while (notices.ids.isEmpty() && ticks < 2000) {
            // at the take-off, jumping and falling back each time: eleven ticks in the air, two on the ground
            PathFollower.Body at = body(2.5, 0, 0.5);
            at.airborne = ticks % 13 >= 2;
            follower.follow(at, DT, out);
            ticks++;
        }
        assertEquals(PathFollowingResult.Code.BLOCKED, notices.last().code());
        // a sample at the first landing half a second after the last: ten landings. Counting the ground's time only,
        // a sample took five of them
        assertTrue(ticks < 160, "stuck after " + ticks + " ticks");
    }

    /**
     * A goal just past a ledge's edge: the drop's own landing is aimed at until the body is down — aimed at the goal
     * from up there, it stops with its box still over the ledge and never falls — and then the goal.
     */
    @Test
    void offALedgeTheLandingIsAimedAtBeforeTheGoal() {
        PathFollower follower = new PathFollower();
        follower.requestMove(path(false, 8.5, 3, 0.5, START, 9.5, 1, 0.5, DROP), PathFollower.Goal.at(9.15, 1, 0.5), 0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(8.6, 3, 0.5), DT, out);
        assertEquals((9.5 - 8.6) / DT, out.vx, 1.0E-9, "at the landing's middle, clear of the ledge");
        follower.follow(body(9.6, 1, 0.5), DT, out);
        assertEquals((9.15 - 9.6) / DT, out.vx, 1.0E-9, "down: at the goal");
    }

    /** Standing on a point, which way it lies is noise: the facing is left alone, the steering is not. */
    @Test
    void standingOnAPointTheFacingIsLeftAlone() {
        PathFollower follower = new PathFollower();
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK),
                new PathFollower.Goal(4.5, 0, 0.5, 0f, false, 0f, 0f),
                0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(4.47, 0, 0.53), DT, out);
        assertTrue(out.active);
        assertEquals(0.0, out.faceX);
        assertEquals(0.0, out.faceZ, "a thirtieth of a block off: no new facing");
        assertTrue(out.vx > 0 && out.vz < 0, "and still steered on to it");
    }

    @Test
    void aWholePathsLastPointFollowsAGoalThatMovesAndAPartialOnesDoesNot() {
        PathFollower follower = new PathFollower();
        follower.requestMove(path(false, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(4.5, 0, 0.5), 0);
        follower.setGoalLocation(4.5, 0, 2.5);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(2.5, 0, 0.5), DT, out);
        assertEquals(Math.atan2(2.0, 2.0), Math.atan2(out.vz, out.vx), 1.0E-9, "towards where the goal is now");

        follower.requestMove(path(true, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK), PathFollower.Goal.at(9.5, 0, 9.5), 0);
        follower.follow(body(2.5, 0, 0.5), DT, out);
        assertEquals(0.0, out.vz, 1.0E-9, "a partial path's end is where it ends");
    }

    @Test
    void itIsSteeredAtThePointItWalksToAndOnTheLastStretchAtTheGoal() {
        PathFollower follower = new PathFollower();
        assertNull(follower.aim(), "nothing followed: nowhere");
        follower.requestMove(
                path(false, 0.5, 0, 0.5, START, 4.5, 0, 0.5, WALK, 8.5, 0, 0.5, WALK),
                PathFollower.Goal.at(8.3, 0, 0.7),
                0);
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body(0.5, 0, 0.5), DT, out);
        double[] aim = follower.aim();
        assertEquals(4.5, aim[0], 1.0E-9, "the point walked to");
        assertEquals(0.5, aim[2], 1.0E-9);
        follower.follow(body(4.5, 0, 0.5), DT, out);
        aim = follower.aim();
        assertEquals(8.3, aim[0], 1.0E-9, "on the last stretch of a whole path, the goal itself, as Unreal's");
        assertEquals(0.7, aim[2], 1.0E-9);
        aim[0] = 99;
        assertEquals(8.3, follower.aim()[0], 1.0E-9, "a copy each time");
    }

    @Test
    void aResultReadsAsUnrealsDoes() {
        assertEquals(
                "Success[Success]",
                PathFollowingResult.of(PathFollowingResult.Code.SUCCESS, 0).toString());
        assertEquals(
                "Aborted[UserAbort NewRequest]",
                PathFollowingResult.of(PathFollowingResult.Code.ABORTED, PathFollowingResult.NEW_REQUEST)
                        .toString());
        assertEquals(
                "Blocked[Blocked PartialPath]",
                PathFollowingResult.of(PathFollowingResult.Code.BLOCKED, PathFollowingResult.PARTIAL_PATH)
                        .toString());
        assertEquals(
                "Invalid[]",
                PathFollowingResult.of(PathFollowingResult.Code.INVALID, 0).toString());
        assertEquals(
                "Aborted[UserAbort Game0 Game2]",
                PathFollowingResult.of(
                                PathFollowingResult.Code.ABORTED,
                                1 << PathFollowingResult.FIRST_GAMEPLAY_FLAG_SHIFT
                                        | 1 << PathFollowingResult.FIRST_GAMEPLAY_FLAG_SHIFT + 2)
                        .toString(),
                "a game's own flags, numbered from its first as Unreal's are");
    }

    // ---- links (doc 60 §3.2) ----

    /** Walked to x 4.5, then across link 3 to x 9.5 — a gap no ground spans — and on to x 12.5. */
    private static NavPath acrossLink() {
        return new NavPath(
                new double[] {0.5, 0, 0.5, 4.5, 0, 0.5, 9.5, 0, 0.5, 12.5, 0, 0.5},
                new byte[] {NavPath.START, NavPath.WALK, NavPath.LINK, NavPath.WALK},
                new float[] {0, 1, 2, 3},
                false,
                false,
                4,
                new long[0],
                new long[0],
                new int[] {-1, -1, 3, -1});
    }

    /** A smart link that takes every body, and what it was told. */
    private static final class Lift implements com.lowdragmc.entitystudio.core.navigation.NavLinkCustom {
        boolean takes = true;
        int started;
        int finished;
        double destX;
        Object user;

        @Override
        public boolean onLinkMoveStarted(Object pathFollowing, double x, double y, double z) {
            started++;
            destX = x;
            user = pathFollowing;
            return takes;
        }

        @Override
        public void onLinkMoveFinished(Object pathFollowing) {
            finished++;
        }
    }

    @Test
    void aSimpleLinkIsWalkedStraightAtItsEndAndNothingIsOffItsWay() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.setLinks(id -> null, follower);
        follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        PathFollower.Command out = new PathFollower.Command();
        boolean wasOn = false;
        for (int tick = 0; tick < 200 && follower.status() == PathFollowingStatus.MOVING; tick++) {
            // over the gap, a block and a half under the way — on the ground the way lies on, either side
            body.y = body.x > 4.8 && body.x < 9.2 ? -1.5 : 0;
            follower.follow(body, DT, out);
            assertFalse(out.repath, "a link is no way to be off at tick " + tick);
            if (follower.isOnLink()) {
                wasOn = true;
                assertTrue(out.active && out.vx > 0, "walked straight at its end");
            }
            move(body, out);
        }
        assertTrue(wasOn);
        assertEquals(PathFollowingResult.Code.SUCCESS, notices.last().code());
    }

    @Test
    void aSmartLinkHasTheBodyWholeUntilItSaysItIsDone() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        Lift lift = new Lift();
        Object owner = new Object();
        follower.setLinks(id -> id == 3 ? lift : null, owner);
        follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        PathFollower.Command out = new PathFollower.Command();
        int tick = 0;
        while (lift.started == 0 && tick++ < 100) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertEquals(1, lift.started, "told once as the body came to its start");
        assertEquals(9.5, lift.destX, 1.0E-9, "bound for its end");
        assertSame(owner, lift.user, "told what the body's path following is");
        assertSame(lift, follower.currentLink());
        follower.follow(body, DT, out);
        assertFalse(out.active, "nothing asked of the mover");
        double x = body.x;
        for (int i = 0; i < 400; i++) {
            follower.follow(body, DT, out);
            assertFalse(out.active || out.repath, "nothing asked, nothing judged");
        }
        assertEquals(PathFollowingStatus.MOVING, follower.status(), "twenty seconds stood still, not stuck");
        assertEquals(x, body.x, 1.0E-9);
        follower.setPath(acrossLink());
        assertTrue(follower.isOnLink(), "a path come meanwhile is not taken on the link");
        // the link puts the body at its end, and says it is done
        body.x = 9.5;
        follower.finishUsingCustomLink(lift);
        assertEquals(1, lift.finished);
        assertNull(follower.currentLink());
        boolean askedAgain = false;
        for (int i = 0; i < 200 && follower.status() == PathFollowingStatus.MOVING; i++) {
            follower.follow(body, DT, out);
            askedAgain |= out.repath;
            if (out.repath) {
                follower.setPath(new NavPath(
                        new double[] {body.x, 0, 0.5, 12.5, 0, 0.5},
                        new byte[] {NavPath.START, NavPath.WALK},
                        new float[] {0, 1},
                        false,
                        2,
                        new long[0],
                        new long[0]));
            }
            move(body, out);
        }
        assertTrue(askedAgain, "off the link, the path that came on it found again from there");
        assertEquals(PathFollowingResult.Code.SUCCESS, notices.last().code());
        assertEquals(1, lift.started, "never taken across twice");
    }

    /** Ticks until the lift has the body, at most a hundred. */
    private static void toTheLink(PathFollower follower, PathFollower.Body body, Lift lift) {
        PathFollower.Command out = new PathFollower.Command();
        for (int tick = 0; tick < 100 && lift.started == 0; tick++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
    }

    @Test
    void aSmartLinkGoneWhileItHasTheBodyLetsItGo() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        Lift lift = new Lift();
        boolean[] there = {true};
        follower.setLinks(id -> there[0] ? lift : null, follower);
        follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        toTheLink(follower, body, lift);
        assertSame(lift, follower.currentLink());
        // its body removed, say: nothing is left to hand the body back
        there[0] = false;
        PathFollower.Command out = new PathFollower.Command();
        follower.follow(body, DT, out);
        assertNull(follower.currentLink(), "let go of");
        assertEquals(1, lift.finished, "and told");
        assertTrue(out.active, "walked on toward its end, as a simple link");
    }

    @Test
    void aMovePausedAndResumedOnALinkIsNotTakenAcrossTwice() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        Lift lift = new Lift();
        follower.setLinks(id -> lift, follower);
        long id = follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        toTheLink(follower, body, lift);
        follower.pauseMove(id);
        follower.finishUsingCustomLink(lift);
        follower.resumeMove(id);
        assertEquals(1, lift.started, "resumed on the segment it began: not begun again (review H2)");
        assertNull(follower.currentLink());
    }

    @Test
    void aMoveEndedFromInsideALinksNoticeIsDoneWith() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        long[] id = new long[1];
        int[] started = new int[1];
        follower.setLinks(
                any -> new com.lowdragmc.entitystudio.core.navigation.NavLinkCustom() {
                    @Override
                    public boolean onLinkMoveStarted(Object pathFollowing, double x, double y, double z) {
                        started[0]++;
                        follower.abortMove(0, id[0]);
                        return true;
                    }

                    @Override
                    public void onLinkMoveFinished(Object pathFollowing) {}
                },
                follower);
        id[0] = follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        PathFollower.Command out = new PathFollower.Command();
        for (int tick = 0; tick < 100 && follower.status() != PathFollowingStatus.IDLE; tick++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        follower.follow(body, DT, out);
        assertEquals(1, started[0], "told once, not again along the old path (review M1)");
        assertEquals(PathFollowingStatus.IDLE, follower.status());
        assertNull(follower.currentLink(), "an idle follower holds no link");
        assertEquals(PathFollowingResult.Code.ABORTED, notices.last().code());
    }

    @Test
    void thePathAtTheEndOfAPartialOneALinkEndsIsTaken() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        follower.setLinks(id -> null, follower);
        NavPath toLink = new NavPath(
                new double[] {0.5, 0, 0.5, 4.5, 0, 0.5, 9.5, 0, 0.5},
                new byte[] {NavPath.START, NavPath.WALK, NavPath.LINK},
                new float[] {0, 1, 2},
                true,
                false,
                3,
                new long[0],
                new long[0],
                new int[] {-1, -1, 3});
        follower.requestMove(toLink, PathFollower.Goal.at(20.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        PathFollower.Command out = new PathFollower.Command();
        boolean asked = false;
        for (int tick = 0; tick < 200 && !asked; tick++) {
            follower.follow(body, DT, out);
            asked = out.repath;
            move(body, out);
        }
        assertTrue(asked && follower.isAtPartialEnd(), "at the partial end, the link's");
        assertFalse(follower.isOnLink(), "and no longer on it (review M2)");
        follower.setPath(path(false, 9.5, 0, 0.5, START, 20.5, 0, 0.5, WALK));
        assertFalse(follower.isAtPartialEnd(), "the way on taken");
        assertEquals(PathFollowingStatus.MOVING, follower.status());
    }

    @Test
    void aMoveEndedWhileASmartLinkHasTheBodyTellsTheLink() {
        Notices notices = new Notices();
        PathFollower follower = follower(notices);
        Lift lift = new Lift();
        follower.setLinks(id -> lift, follower);
        long id = follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        PathFollower.Body body = body(0.5, 0, 0.5);
        PathFollower.Command out = new PathFollower.Command();
        for (int tick = 0; tick < 100 && lift.started == 0; tick++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertSame(lift, follower.currentLink());
        follower.abortMove(0, id);
        assertEquals(1, lift.finished, "Unreal's OnPathFinished: the link told");
        assertNull(follower.currentLink());
        follower.finishUsingCustomLink(lift);
        assertEquals(1, lift.finished, "and not again");

        Lift refusing = new Lift();
        refusing.takes = false;
        follower.setLinks(any -> refusing, follower);
        follower.requestMove(acrossLink(), PathFollower.Goal.at(12.5, 0, 0.5), 0);
        body = body(0.5, 0, 0.5);
        for (int tick = 0; tick < 200 && follower.status() == PathFollowingStatus.MOVING; tick++) {
            follower.follow(body, DT, out);
            move(body, out);
        }
        assertEquals(1, refusing.started);
        assertEquals(0, refusing.finished, "one that would not take the body is walked across, not told it is done");
        assertEquals(PathFollowingResult.Code.SUCCESS, notices.last().code());
    }
}
