package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.Test;

/**
 * Straightening, the straight walk, and the other questions (doc 50 §5.2): a path across open ground
 * is one line, a corner is rounded and not cut, ground the search went round is not cut across, jumps and
 * doors keep their ends; a raycast stops where a body would; a point is put on the nearest floor; a random
 * reachable place is reachable.
 */
class NavPathSmootherTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final NavAgent WALKER = NavAgent.HUMANOID;

    private static NavPath straightened(
            NavTestWorld world, NavAgent agent, double sx, double sy, double sz, double gx, double gy, double gz) {
        NavPathfinder.Result raw = new NavPathfinder().find(world, NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz));
        assertNotNull(raw.path());
        return new NavPathSmoother().smooth(world, agent, NavQueryFilter.defaults(), raw.path());
    }

    private static NavPath raw(
            NavTestWorld world, NavAgent agent, double sx, double sy, double sz, double gx, double gy, double gz) {
        return new NavPathfinder()
                .find(world, NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz))
                .path();
    }

    /** Whether a 0.8-wide body anywhere along any of the path's lines overlaps a column {@code blocked} says. */
    private static boolean touches(NavPath path, BiPredicate<Integer, Integer> blocked) {
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 50; s++) {
                double t = s / 50.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                for (int cx = (int) Math.floor(x - 0.399); cx <= (int) Math.floor(x + 0.399); cx++) {
                    for (int cz = (int) Math.floor(z - 0.399); cz <= (int) Math.floor(z + 0.399); cz++) {
                        if (blocked.test(cx, cz)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    // ---- straightening ----

    @Test
    void openGroundIsOneStraightLine() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPath raw = raw(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 6.5);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 6.5);
        assertTrue(raw.size() > 2, "the search's own path steps cell by cell");
        assertEquals(2, path.size(), "start and goal");
        assertEquals(NavPath.WALK, path.kind(1));
        assertEquals(10.5, path.x(1), 1.0E-9);
        assertEquals(6.5, path.z(1), 1.0E-9);
        assertEquals(Math.hypot(10, 6) * 20f / 4.317f, path.cost(), 0.01, "the line's own cost, at walking pace");
        assertTrue(path.cost() <= raw.cost(), "never more than the search's path it replaces: " + raw.cost());
    }

    @Test
    void aLineAlongTheBottomPaysWhatTheSearchDoes() {
        // a channel three blocks deep across the map, walked straight over along its bottom by a body that walks
        // under water, the bottom dearer than the water: a line over it is priced as the search priced the path, so
        // straightening it leaves its cost as it was — priced as water, a line would undercut the path it replaces
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 7, 3, 40, NavTestWorld.WATER);
        NavAgent wader = WALKER.withReach(9, 0, 48)
                .withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.WALK_UNDERWATER);
        NavQueryFilter dear = NavQueryFilter.defaults().toBuilder()
                .cost(NavAreas.UNDERWATER, 20f)
                .build();
        NavPath raw = new NavPathfinder()
                .find(
                        world,
                        NavPathQuery.of(wader, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).withFilter(dear))
                .path();
        assertNotNull(raw);
        assertEquals(0, raw.count(NavPath.SWIM), "walked along the bottom");
        NavPath smoothed = new NavPathSmoother().smooth(world, wader, dear, raw);
        assertTrue(smoothed.size() < raw.size(), "straightened where the ground is one: " + smoothed.size());
        assertEquals(raw.cost(), smoothed.cost(), 0.01f, "the bottom costs the line what it cost the path");
        // cheaper than the water it is in, the bottom is the water's nine, line and path alike
        NavQueryFilter cheap = NavQueryFilter.defaults().toBuilder()
                .cost(NavAreas.UNDERWATER, 2f)
                .build();
        NavPath cheapRaw = new NavPathfinder()
                .find(
                        world,
                        NavPathQuery.of(wader, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).withFilter(cheap))
                .path();
        assertEquals(
                cheapRaw.cost(),
                new NavPathSmoother().smooth(world, wader, cheap, cheapRaw).cost(),
                0.01f);
        // and going under costs the line what it cost the path, once
        NavQueryFilter entering =
                dear.toBuilder().entering(NavAreas.UNDERWATER, 15f).build();
        NavPath enteringRaw = new NavPathfinder()
                .find(
                        world,
                        NavPathQuery.of(wader, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).withFilter(entering))
                .path();
        assertEquals(raw.cost() + 15f, enteringRaw.cost(), 0.01f);
        assertEquals(
                enteringRaw.cost(),
                new NavPathSmoother()
                        .smooth(world, wader, entering, enteringRaw)
                        .cost(),
                0.01f,
                "the line pays for going under as the path did");
    }

    @Test
    void aDipABlockDeepBetweenLevelEndsIsNotOneLine() {
        // a trench a block deep across the way, half-slab steps down into it and up out of it: walked, every step
        // within a step — but a line straight over it from level ground to level ground has the body a block below
        // both its ends half way, which path following calls off the path (doc 50 §5.7, the maze on rising ground)
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(4, 0, -8, 8, 0, 40, 0L)
                .fill(4, -1, -8, 8, -1, 40, STONE)
                .fill(4, 0, -8, 4, 0, 40, NavTestWorld.BOTTOM_SLAB)
                .fill(8, 0, -8, 8, 0, 40, NavTestWorld.BOTTOM_SLAB);
        NavPath raw = raw(world, WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 0.5);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 0.5);
        assertEquals(12.5, path.x(path.size() - 1), 1.0E-9, "across the trench");
        // held, not given up: a check that turned every line down would pass the one below too
        assertTrue(path.size() < raw.size(), "still straightened where it can be: " + points(path));
        for (int i = 1; i < path.size(); i++) {
            double low = Math.min(path.y(i - 1), path.y(i));
            for (int s = 0; s <= 40; s++) {
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * s / 40.0;
                double ground = x >= 5 && x < 8 ? 0.0 : x >= 4 && x < 9 ? 0.5 : 1.0;
                assertTrue(
                        ground >= low - NavPath.BELOW_SEGMENT,
                        String.format(
                                Locale.ROOT,
                                "segment %d over ground at %.1f, its lower end at %.1f: a body walking it is off it",
                                i,
                                ground,
                                low));
            }
        }
    }

    @Test
    void aHillTwoBlocksHighBetweenLevelEndsIsNotOneLine() {
        // half-slab steps up a hill two blocks high and down again: walked, every step within a step — but a line
        // straight over it from level ground to level ground has the body two blocks above both its ends at the top,
        // which path following calls off the path as surely as a dip a block deep (the envelope's other half had no
        // test)
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(4, 1, -8, 4, 1, 40, NavTestWorld.BOTTOM_SLAB)
                .fill(5, 1, -8, 10, 1, 40, STONE)
                .fill(6, 2, -8, 6, 2, 40, NavTestWorld.BOTTOM_SLAB)
                .fill(7, 2, -8, 8, 2, 40, STONE)
                .fill(9, 2, -8, 9, 2, 40, NavTestWorld.BOTTOM_SLAB)
                .fill(11, 1, -8, 11, 1, 40, NavTestWorld.BOTTOM_SLAB);
        NavPath raw = raw(world, WALKER, 0.5, 1.0, 0.5, 15.5, 1.0, 0.5);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 0.5, 15.5, 1.0, 0.5);
        assertEquals(15.5, path.x(path.size() - 1), 1.0E-9, "over the hill");
        assertTrue(path.size() < raw.size(), "still straightened where it can be: " + points(path));
        for (int i = 1; i < path.size(); i++) {
            double high = Math.max(path.y(i - 1), path.y(i));
            for (int s = 0; s <= 40; s++) {
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * s / 40.0;
                // a body 0.8 wide stands on the highest floor under it
                double standing = Math.max(hill(x - 0.4), hill(x + 0.4));
                assertTrue(
                        standing <= high + NavPath.ABOVE_SEGMENT,
                        String.format(
                                Locale.ROOT,
                                "segment %d over a floor at %.1f, its higher end at %.1f: a body walking it is off it",
                                i,
                                standing,
                                high));
            }
        }
    }

    /** The top of {@link #aHillTwoBlocksHighBetweenLevelEndsIsNotOneLine}'s floor at x. */
    private static double hill(double x) {
        return switch ((int) Math.floor(x)) {
            case 4, 11 -> 1.5;
            case 5, 10 -> 2.0;
            case 6, 9 -> 2.5;
            case 7, 8 -> 3.0;
            default -> 1.0;
        };
    }

    @Test
    void floorsWithinAStepAreOneLineAcross() {
        // a carpet's sixteenth up and a slab's half: walked onto and off without a step of the body's own — a
        // line over them is still one line, along a lane and slantwise over a field of them
        long carpet = NavBlockInfo.of(NavBlockInfo.SOLID, 1, 0) | NavBlockInfo.COLLIDES;
        NavTestWorld lane = new NavTestWorld()
                .ground()
                .set(3, 1, 0, carpet)
                .set(5, 1, 0, NavTestWorld.BOTTOM_SLAB)
                .set(7, 1, 0, carpet);
        NavPath along = straightened(lane, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(2, along.size(), "along the lane: " + points(along));
        // where a straight walk gets to, it stands on what is under it there — off the carpet, on the ground
        double[] under = {1.0, 1.0, 1.0625, 1.0, 1.5, 1.0, 1.0625, 1.0, 1.0, 1.0};
        for (int x = 1; x <= 10; x++) {
            NavPathSmoother.Raycast ray =
                    new NavPathSmoother().raycast(lane, WALKER, NavQueryFilter.defaults(), 0.5, 1.0, 0.5, x + 0.5, 0.5);
            assertFalse(ray.hit());
            assertEquals(under[x - 1], ray.y(), 1.0E-9, "standing at x = " + (x + 0.5));
        }
        NavTestWorld field = new NavTestWorld().ground();
        for (int x = 1; x <= 12; x++) {
            for (int z = 1; z <= 12; z++) {
                if ((x + z) % 3 == 0) {
                    field.set(x, 1, z, carpet);
                }
            }
        }
        NavPath across = straightened(field, WALKER, 0.5, 1.0, 0.5, 13.5, 1.0, 9.5);
        assertEquals(2, across.size(), "across the field: " + points(across));
    }

    @Test
    void aStepIsMeasuredFromWhereTheBodyStandsNotFromWhatItWalkedOver() {
        // ground, a slab, ground, a full block: off the slab the body is back on the ground, and the block is a
        // whole block above that — measured from the slab it walked over a moment ago it would be half of one
        NavTestWorld lane = new NavTestWorld()
                .ground()
                .set(3, 1, 0, NavTestWorld.BOTTOM_SLAB)
                .set(5, 1, 0, STONE);
        NavPathSmoother.Raycast ray =
                new NavPathSmoother().raycast(lane, WALKER, NavQueryFilter.defaults(), 0.5, 1.0, 0.5, 10.5, 0.5);
        assertTrue(ray.hit(), "the block stops the walk: " + ray);
        assertEquals(4.5, ray.x(), 1.0E-9, "just before it");
        assertEquals(1.0, ray.y(), 1.0E-9, "on the ground, not on top of it");
    }

    private static String points(NavPath path) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            text.append(String.format(
                    Locale.ROOT,
                    " %s(%.2f %.4f %.2f)@%.2f",
                    NavPath.kindName(path.kind(i)),
                    path.x(i),
                    path.y(i),
                    path.z(i),
                    path.costAt(i)));
        }
        return text.toString();
    }

    @Test
    void aCornerIsRoundedNotCut() {
        // a wall along x = 5 from z = −8 to 3: from one side to the other means round its end
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 5, 3, 3, STONE);
        NavPath raw = raw(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertFalse(path.isPartial());
        assertTrue(path.size() >= 3 && path.size() < raw.size(), path.size() + " points of " + raw.size());
        assertFalse(touches(path, (cx, cz) -> cx == 5 && cz <= 3), "a line through the wall");
    }

    @Test
    void groundTheSearchWentRoundIsNotCutAcross() {
        // a cactus in the middle of the way: its eight neighbours cost nine times as much, so the search goes
        // round; a straight line from start to goal would go through them. (The search's own diagonal steps
        // graze them — a diagonal past a corner has the body's side over it and its centre on the corner
        // point — so what is checked is the centre being inside one.)
        NavTestWorld world = new NavTestWorld().ground().set(5, 1, 0, NavTestWorld.CACTUS);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertFalse(path.isPartial());
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 50; s++) {
                double t = s / 50.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                assertFalse(
                        x > 4.05 && x < 6.95 && z > -0.95 && z < 1.95,
                        "through the cactus's neighbourhood at " + x + ", " + z + " on line " + i);
            }
        }
        assertTrue(
                path.size() < raw(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).size(), "but straightened");
    }

    @Test
    void groundThatHoldsABodyBackIsNotCutAcrossEither() {
        // a cobweb in the way: its own ground costs nothing extra, but a body in it moves at a quarter of its pace;
        // the search goes round it, and the straight line must not go back through it
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        NavTestWorld world = new NavTestWorld().ground().set(5, 1, 0, cobweb);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 50; s++) {
                double t = s / 50.0;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                assertFalse(x > 5.05 && x < 5.95 && z > 0.05 && z < 0.95, "through the cobweb at " + x + ", " + z);
            }
        }
    }

    @Test
    void aJumpKeepsBothItsEnds() {
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE);
        NavPath raw = raw(world, WALKER, 0.5, 1.0, 2.5, 10.5, 2.0, 0.5);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 2.5, 10.5, 2.0, 0.5);
        assertEquals(1, path.count(NavPath.JUMP));
        int jump = indexOf(path, NavPath.JUMP);
        int rawJump = indexOf(raw, NavPath.JUMP);
        assertEquals(raw.x(rawJump - 1), path.x(jump - 1), 1.0E-9, "the take-off is kept");
        assertEquals(raw.z(rawJump - 1), path.z(jump - 1), 1.0E-9);
        assertEquals(raw.x(rawJump), path.x(jump), 1.0E-9, "and the landing");
        assertTrue(path.size() < raw.size());
    }

    @Test
    void aDoorwayIsNotWalkedThroughSideways() {
        long door = NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.DOOR, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 3);
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 3, 40, STONE)
                .set(5, 1, 0, door)
                .set(5, 2, 0, door | NavBlockInfo.UPPER);
        NavPath path = straightened(world, WALKER, 0.5, 1.0, 4.5, 10.5, 1.0, 4.5);
        assertFalse(path.isPartial());
        int through = indexOf(path, NavPath.DOOR);
        assertEquals(5.5, path.x(through), 1.0E-9, "into the doorway, as a point of its own");
        assertEquals(4.5, path.x(through - 1), 1.0E-9, "from straight in front of it");
        assertEquals(0.5, path.z(through - 1), 1.0E-9);
        assertFalse(touches(path, (cx, cz) -> cx == 5 && cz != 0), "a line through the wall either side");
    }

    private static int indexOf(NavPath path, byte kind) {
        for (int i = 0; i < path.size(); i++) {
            if (path.kind(i) == kind) {
                return i;
            }
        }
        throw new AssertionError("no " + NavPath.kindName(kind));
    }

    // ---- the straight walk ----

    @Test
    void aRaycastStopsWhereTheBodyWould() {
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 5, 3, 40, STONE);
        NavPathSmoother.Raycast hit =
                new NavPathSmoother().raycast(world, WALKER, NavQueryFilter.defaults(), 0.5, 1.0, 0.5, 10.5, 0.5);
        assertTrue(hit.hit());
        assertEquals(4.5, hit.x(), 1.0E-9, "the last quarter step before the body's side meets the wall");
        assertEquals(1.0, hit.y(), 1.0E-9);
        NavPathSmoother.Raycast open = new NavPathSmoother()
                .raycast(new NavTestWorld().ground(), WALKER, NavQueryFilter.defaults(), 0.5, 1.0, 0.5, 10.5, 3.5);
        assertFalse(open.hit());
        assertEquals(10.5, open.x(), 1.0E-9);
        assertEquals(3.5, open.z(), 1.0E-9);
    }

    @Test
    void aRaycastWalksUpStepsButNotUpABlock() {
        NavTestWorld slabs = new NavTestWorld().ground().fill(4, 1, -8, 40, 1, 40, NavTestWorld.BOTTOM_SLAB);
        NavPathSmoother.Raycast up =
                new NavPathSmoother().raycast(slabs, WALKER, NavQueryFilter.defaults(), 0.5, 1.0, 0.5, 10.5, 0.5);
        assertFalse(up.hit(), "half a block is a step");
        assertEquals(1.5, up.y(), 1.0E-9, "and the body ends on it");
        NavTestWorld ledge = new NavTestWorld().ground().fill(4, 1, -8, 40, 1, 40, STONE);
        assertTrue(
                new NavPathSmoother()
                        .raycast(ledge, WALKER, NavQueryFilter.defaults(), 0.5, 1.0, 0.5, 10.5, 0.5)
                        .hit(),
                "a whole block is not walked");
    }

    @Test
    void aWideBodysRaycastHangsOverWhatItsSearchDoes() {
        // a body two columns wide stood on a ledge's edge, half of it over the ground a block below: along the edge it
        // walks, as the search has it stand there; off the far end of the ledge it stops
        NavAgent wide = NavAgent.HUMANOID.withSize(1.4f, 3.1f);
        NavTestWorld ledge = new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 12, STONE);
        NavPathSmoother.Raycast along =
                new NavPathSmoother().raycast(ledge, wide, NavQueryFilter.defaults(), 5.0, 2.0, 1.0, 5.0, 10.0);
        assertFalse(along.hit(), "along the edge, not stopped where it stands");
        assertEquals(10.0, along.z(), 1.0E-9);
        assertEquals(2.0, along.y(), 1.0E-9, "on the ledge all the way");
        NavPathSmoother.Raycast pastTheEnd =
                new NavPathSmoother().raycast(ledge, wide, NavQueryFilter.defaults(), 5.0, 2.0, 1.0, 5.0, 20.0);
        assertTrue(pastTheEnd.hit(), "the ledge ends at z = 12: nothing holds it up past it but the ground below");
    }

    // ---- the other questions ----

    @Test
    void aPointIsPutOnTheNearestFloorWithRoom() {
        NavTestWorld world = new NavTestWorld().ground().fill(6, 1, 6, 6, 3, 6, STONE);
        NavPathfinder search = new NavPathfinder();
        NavQueryFilter filter = NavQueryFilter.defaults();
        NavLocation on = search.projectPoint(world, WALKER, filter, 3.2, 1.4, 3.7, 1, 1);
        assertNotNull(on);
        assertEquals(3.5, on.x(), 1.0E-9, "the centre of the column");
        assertEquals(1.0, on.y(), 1.0E-9, "on the floor");
        assertEquals(3.5, on.z(), 1.0E-9);
        assertNull(
                search.projectPoint(world, WALKER, filter, 3.5, 5.0, 3.5, 1, 1), "nothing within a block up or down");
        NavLocation beside = search.projectPoint(world, WALKER, filter, 6.5, 2.0, 6.5, 1, 1.5);
        assertNotNull(beside, "inside a pillar: the nearest floor next to it");
        assertEquals(1.0, beside.y(), 1.0E-9);
        assertEquals(1.0, Math.abs(beside.x() - 6.5) + Math.abs(beside.z() - 6.5), 1.0E-9, "a column beside it");
        NavLocation top = search.projectPoint(world, WALKER, filter, 6.5, 4.2, 6.5, 0, 0.5);
        assertNotNull(top);
        assertEquals(4.0, top.y(), 1.0E-9, "or on top of it, when that is nearer");
    }

    @Test
    void aPointIsNotPutWhereTheBodyCannotBe() {
        // a low tunnel: the floor under a top slab has room for a short body, not a tall one; lava beside it
        NavTestWorld world = new NavTestWorld()
                .ground()
                .set(3, 2, 3, NavBlockInfo.of(NavBlockInfo.SOLID, 16, 8) | NavBlockInfo.COLLIDES)
                .set(5, 1, 3, NavTestWorld.LAVA);
        NavPathfinder search = new NavPathfinder();
        NavQueryFilter filter = NavQueryFilter.defaults();
        NavLocation tall = search.projectPoint(world, WALKER, filter, 3.5, 1.2, 3.5, 0, 0.5);
        assertNull(tall, "a block and a half of room is no place for a body of 1.9");
        assertNotNull(
                search.projectPoint(world, WALKER.withSize(0.8f, 1.4f), filter, 3.5, 1.2, 3.5, 0, 0.5),
                "but is for one of 1.4");
        assertNull(search.projectPoint(world, WALKER, filter, 5.5, 1.2, 3.5, 0, 0.5), "nor lava the filter excludes");
    }

    @Test
    void aRandomReachablePlaceIsReachableAndWithinTheRadius() {
        // a pen 5 × 5 inside walls nobody steps over, in a wide field
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(0, 1, 0, 6, 3, 0, STONE)
                .fill(0, 1, 6, 6, 3, 6, STONE)
                .fill(0, 1, 0, 0, 3, 6, STONE)
                .fill(6, 1, 0, 6, 3, 6, STONE);
        NavPathfinder search = new NavPathfinder();
        SplittableRandom random = new SplittableRandom(7);
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            NavLocation at =
                    search.randomReachable(world, WALKER, NavQueryFilter.defaults(), 3.5, 1.0, 3.5, 10, random);
            assertNotNull(at);
            assertTrue(at.x() > 1 && at.x() < 6 && at.z() > 1 && at.z() < 6, "outside the pen: " + at);
            assertEquals(1.0, at.y(), 1.0E-9);
            seen.add((long) Math.floor(at.x()) << 32 | (long) Math.floor(at.z()) & 0xFFFFFFFFL);
        }
        assertEquals(25, seen.size(), "every place in the pen comes up");
        NavLocation near = search.randomReachable(world, WALKER, NavQueryFilter.defaults(), 20.5, 1.0, 20.5, 2, random);
        assertNotNull(near);
        assertTrue(Math.hypot(near.x() - 20.5, near.z() - 20.5) <= 2, "within two blocks across: " + near);
        assertNull(
                search.randomReachable(world, WALKER, NavQueryFilter.defaults(), 20.5, 9.0, 20.5, 2, random),
                "standing on nothing");
    }

    @Test
    void aRandomReachablePlaceIsOnTheGroundAndTheStartMustBeAllowed() {
        // a ladder against a wall in the middle of a field: its rungs are reachable, and no place to stand
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, 5, 5, 4, 5, STONE).fill(4, 1, 5, 4, 4, 5, NavTestWorld.LADDER);
        NavPathfinder search = new NavPathfinder();
        SplittableRandom random = new SplittableRandom(11);
        for (int i = 0; i < 300; i++) {
            NavLocation at = search.randomReachable(world, WALKER, NavQueryFilter.defaults(), 2.5, 1.0, 5.5, 4, random);
            assertNotNull(at);
            // the wall's top is ground too, up the ladder and over; the ladder itself is not
            assertFalse(at.x() == 4.5 && at.z() == 5.5, "never the ladder's own column: " + at);
            assertTrue(at.y() == 1.0 || at.y() == 5.0, "the field, or the wall's top: " + at);
        }
        NavQueryFilter noWater =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.WATER).build();
        NavTestWorld wet = new NavTestWorld().ground().set(2, 1, 2, NavTestWorld.WATER);
        assertNull(
                search.randomReachable(wet, WALKER, noWater, 2.5, 1.0, 2.5, 4, random),
                "standing on ground the filter excludes, there is nowhere to start from");
    }

    @Test
    void aRandomNavigablePlaceNeedNotBeReachable() {
        // the pen again, asked from outside it: a place inside is navigable, though not reachable from here
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(0, 1, 0, 6, 3, 0, STONE)
                .fill(0, 1, 6, 6, 3, 6, STONE)
                .fill(0, 1, 0, 0, 3, 6, STONE)
                .fill(6, 1, 0, 6, 3, 6, STONE);
        NavPathfinder search = new NavPathfinder();
        SplittableRandom random = new SplittableRandom(3);
        boolean inside = false;
        for (int i = 0; i < 300 && !inside; i++) {
            NavLocation at =
                    search.randomNavigable(world, WALKER, NavQueryFilter.defaults(), -1.5, 1.0, 3.5, 6, random);
            assertNotNull(at);
            assertTrue(Math.hypot(at.x() + 1.5, at.z() - 3.5) <= 6 + 1.0E-9, "within the radius: " + at);
            inside |= at.x() > 1 && at.x() < 6 && at.z() > 1 && at.z() < 6;
        }
        assertTrue(inside, "a place inside the pen came up");
    }
}
