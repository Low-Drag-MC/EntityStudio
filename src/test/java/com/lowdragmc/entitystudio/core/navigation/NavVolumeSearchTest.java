package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Ways through the air for a body that flies (doc 59 §5): what the volume holds, and what the search makes of it. */
class NavVolumeSearchTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final long WATER = NavTestWorld.WATER;
    private static final int FLIES = NavCapabilities.bits(NavCapabilities.FLY);
    private static final NavAgent FLYER =
            NavAgent.of(0.6f, 0.6f, 0.5f, 0f, 3f, 4f, 2f, 2f, 2f, FLIES).withFlySpeed(6f);
    private static final NavAgent TWO =
            NavAgent.of(1.9f, 1.9f, 0.5f, 0f, 3f, 4f, 2f, 2f, 2f, FLIES).withFlySpeed(6f);
    private static final NavAgent THREE =
            NavAgent.of(2.9f, 2.9f, 0.5f, 0f, 3f, 4f, 2f, 2f, 2f, FLIES).withFlySpeed(6f);

    private static NavPathfinder.Result find(
            NavTestWorld world, NavAgent agent, double sx, double sy, double sz, double gx, double gy, double gz) {
        return new NavVolumeSearch().find(world, NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz));
    }

    /**
     * A wall across the whole world at x = 10, floor to top — under the ground is air too — but for a hole {@code size}
     * blocks square at y 12, z 4.
     */
    private static NavTestWorld walled(long wall, int size) {
        NavTestWorld world = new NavTestWorld().ground().fill(10, -32, -32, 10, 63, 63, wall);
        return world.fill(10, 12, 4, 10, 11 + size, 3 + size, 0L);
    }

    /**
     * Every straight run of {@code path} flown by a box the agent's own size, its feet on the line: never in a block that
     * blocks — checked from the blocks themselves, not by the search's own masks.
     */
    private static void assertFlown(NavTestWorld world, NavAgent agent, NavPath path) {
        double half = agent.width16() / 32.0;
        double height = agent.height16() / 16.0;
        for (int i = 1; i < path.size(); i++) {
            double length = Math.sqrt(Math.pow(path.x(i) - path.x(i - 1), 2)
                    + Math.pow(path.y(i) - path.y(i - 1), 2)
                    + Math.pow(path.z(i) - path.z(i - 1), 2));
            int steps = Math.max(1, (int) Math.ceil(length / 0.1));
            for (int s = 0; s <= steps; s++) {
                double t = (double) s / steps;
                double x = path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t;
                double y = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                for (int bx = (int) Math.floor(x - half); bx <= (int) Math.floor(x + half - 1.0E-6); bx++) {
                    for (int by = (int) Math.floor(y); by <= (int) Math.floor(y + height - 1.0E-6); by++) {
                        for (int bz = (int) Math.floor(z - half); bz <= (int) Math.floor(z + half - 1.0E-6); bz++) {
                            assertFalse(
                                    NavVolume.blocks(world.info(bx, by, bz))
                                            || NavBlockInfo.fluid(world.info(bx, by, bz)) == NavBlockInfo.FLUID_WATER,
                                    "segment " + i + " at " + x + " " + y + " " + z + " runs into " + bx + " " + by
                                            + " " + bz);
                        }
                    }
                }
            }
        }
    }

    @Test
    void aSectionAllAirOrAllStoneIsOneSharedVolume() {
        NavTestWorld world = new NavTestWorld().ground().fill(16, 16, 16, 31, 31, 31, STONE);
        assertSame(NavVolume.AIR, world.section(0, 2, 0).volume(), "high in the air");
        assertSame(NavVolume.SOLID, world.section(1, 1, 1).volume(), "stone through");
        NavVolume ground = world.section(0, 0, 0).volume();
        assertNotSame(NavVolume.AIR, ground);
        assertTrue(ground.blocked(3, 0, 3) && !ground.blocked(3, 1, 3), "the floor, and the air over it");
        assertEquals(0, ground.openRow(0, 3, false), "nothing open along the floor");
        assertEquals(0xFFFF, ground.openRow(1, 3, false), "all of it a block up");
    }

    @Test
    void openAirIsOneStraightRun() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPathfinder.Result result = find(world, FLYER, 0.5, 5, 0.5, 30.5, 20, 30.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavPath path = result.path();
        assertEquals(2, path.size(), "straight there");
        assertEquals(NavPath.FLY, path.kind(1));
        assertEquals(30.5, path.x(1), 1.0E-9);
        assertEquals(20, path.y(1), 1.0E-9);
        assertFlown(world, FLYER, path);
    }

    @Test
    void goesThroughTheHoleInAWall() {
        NavTestWorld world = walled(STONE, 2);
        NavPathfinder.Result result = find(world, FLYER, 2.5, 5, 2.5, 20.5, 5, 2.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "through the hole: " + result);
        NavPath path = result.path();
        assertTrue(path.size() > 2, "not straight: " + path.size());
        assertFlown(world, FLYER, path);
        // where the run that crosses the wall is at its middle plane: in the hole
        boolean through = false;
        for (int i = 1; i < path.size(); i++) {
            if (path.x(i - 1) < 10.5 && path.x(i) >= 10.5) {
                double t = (10.5 - path.x(i - 1)) / (path.x(i) - path.x(i - 1));
                double y = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                through = y >= 12 && y < 14 && z >= 4 && z < 6;
            }
        }
        assertTrue(through, "across the wall by the hole");
    }

    @Test
    void aBodyTooBigForTheHoleDoesNotGetThroughAndOneItFitsDoes() {
        NavTestWorld world = walled(STONE, 2);
        NavVolumeSearch search = new NavVolumeSearch();
        assertTrue(search.test(world, NavPathQuery.of(TWO, 2.5, 5, 2.5, 20.5, 5, 2.5)), "two by two: just fits");
        NavPathfinder.Result two = find(world, TWO, 2.5, 5, 2.5, 20.5, 5, 2.5);
        assertEquals(NavPathfinder.Status.SUCCESS, two.status());
        assertFlown(world, TWO, two.path());
        assertFalse(search.test(world, NavPathQuery.of(THREE, 2.5, 5, 2.5, 20.5, 5, 2.5)), "three by three: does not");
        NavPathfinder.Result three = find(world, THREE, 2.5, 5, 2.5, 20.5, 5, 2.5);
        assertEquals(NavPathfinder.Status.PARTIAL, three.status());
        assertTrue(three.path().x(three.path().size() - 1) < 10, "stopped this side of the wall");
        assertFlown(world, THREE, three.path());
    }

    @Test
    void waterIsNoWayForABodyThatFlies() {
        NavTestWorld world = walled(WATER, 2);
        NavPathfinder.Result result = find(world, FLYER, 2.5, 5, 2.5, 20.5, 5, 2.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "through the hole, not the water");
        assertFlown(world, FLYER, result.path());
        world.fill(10, 12, 4, 10, 13, 5, WATER);
        assertFalse(
                new NavVolumeSearch().test(world, NavPathQuery.of(FLYER, 2.5, 5, 2.5, 20.5, 5, 2.5)),
                "a wall of water all the way: no way");
    }

    @Test
    void aGoalInsideStoneIsNoEnd() {
        NavTestWorld world = new NavTestWorld().ground().fill(20, 1, -8, 30, 20, 10, STONE);
        assertEquals(
                NavPathfinder.Status.NO_END,
                find(world, FLYER, 2.5, 5, 2.5, 25.5, 10, 0.5).status());
        NavPathfinder.Result nearest = new NavVolumeSearch()
                .find(world, NavPathQuery.of(FLYER, 2.5, 5, 2.5, 25.5, 10, 0.5).withRequireNavigableEndLocation(false));
        assertEquals(NavPathfinder.Status.PARTIAL, nearest.status(), "or as near as it gets");
        assertFlown(world, FLYER, nearest.path());
    }

    @Test
    void groundNobodyHasBuiltIsNoSpaceAndSaidToBeUnknown() {
        NavTestWorld world = new NavTestWorld().ground();
        // y 70: past the sections the test world knows, so nobody has built them
        NavPathfinder.Result result = find(world, FLYER, 2.5, 5, 2.5, 2.5, 70, 2.5);
        assertTrue(result.metUnknown(), "met ground not built");
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.y(path.size() - 1) <= 63, "no further than what is built: " + path.y(path.size() - 1));
        boolean dependsOnUnbuilt = false;
        for (int i = 0; i < path.sectionCount(); i++) {
            dependsOnUnbuilt |= path.sectionVersion(i) == NavPath.UNBUILT;
        }
        assertTrue(dependsOnUnbuilt, "and found again once it is built");
    }

    @Test
    void aPathRemembersTheSectionsItWasFoundThrough() {
        NavTestWorld world = walled(STONE, 2);
        NavPath path = find(world, FLYER, 2.5, 5, 2.5, 20.5, 5, 2.5).path();
        long hole = NavSection.key(0, 0, 0);
        boolean knows = false;
        for (int i = 0; i < path.sectionCount(); i++) {
            knows |= path.sectionKey(i) == hole
                    && path.sectionVersion(i) == world.section(0, 0, 0).version();
        }
        assertTrue(knows, "the hole's section, at the version read");
        world.change(10, 12, 4, STONE);
        assertTrue(
                world.section(0, 0, 0).version() != path.sectionVersion(indexOf(path, hole)),
                "a change there is a version the path did not read");
    }

    private static int indexOf(NavPath path, long key) {
        for (int i = 0; i < path.sectionCount(); i++) {
            if (path.sectionKey(i) == key) {
                return i;
            }
        }
        return -1;
    }

    /**
     * High over the known sections, nothing built: with every chunk's sky known to start at section 4, the air there is
     * flown straight across — the sky of each chunk crossed a dependency of the path, at the version it was read; with
     * no sky known it is nobody's to fly.
     */
    @Test
    void theSkyIsFlownWithoutBeingBuilt() {
        NavTestWorld world = new NavTestWorld().ground();
        assertEquals(
                NavPathfinder.Status.START_UNKNOWN,
                find(world, FLYER, 8.5, 70, 8.5, 200.5, 70, 8.5).status(),
                "no sky known: the start is in nobody's air");

        world.skyFromSy = 4;
        world.skyVersion = 7;
        NavPathfinder.Result flown = find(world, FLYER, 8.5, 70, 8.5, 200.5, 70, 8.5);
        assertEquals(NavPathfinder.Status.SUCCESS, flown.status());
        NavPath path = flown.path();
        assertNotNull(path);
        assertEquals(2, path.size(), "one straight flight");
        for (int cx = 0; cx <= 200 >> 4; cx++) {
            int at = indexOf(path, NavSection.skyKey(cx, 0));
            assertTrue(at >= 0, "chunk " + cx + "'s sky read");
            assertEquals(7, path.sectionVersion(at));
        }
        assertEquals(-1, indexOf(path, NavSection.key(5, 4, 0)), "the section itself never in it: nobody built it");
    }

    /**
     * A layer of stone across a section: its air in two pieces, the one under the layer and the one over it — and only
     * the one over it goes on into the section above.
     */
    @Test
    void aSectionsAirIsCutIntoThePiecesABodyGetsBetween() {
        NavTestWorld world = new NavTestWorld().ground().fill(0, 8, 0, 15, 8, 15, STONE);
        NavVolumeRegions air = world.section(0, 0, 0).volumeRegions(false);
        assertEquals(2, air.count());
        int under = air.region(3, 4, 3);
        int over = air.region(3, 12, 3);
        assertTrue(under >= 0 && over >= 0 && under != over, "two pieces: " + under + ", " + over);
        assertEquals(-1, air.region(3, 8, 3), "the layer in neither");
        assertEquals(-1, air.region(3, 0, 3), "nor the floor");
        int[] up = air.across(3, world.section(0, 1, 0).volumeRegions(false));
        assertEquals(1, up.length, "one step up out of it");
        assertEquals(over, up[0] >>> 16, "from the piece over the layer");
        assertSame(up, air.across(3, world.section(0, 1, 0).volumeRegions(false)), "and kept");
        assertEquals(1, world.section(0, 2, 0).volumeRegions(false).count(), "a section all air, one piece");
        assertEquals(0, world.section(0, 0, 0).volumeRegions(true).count(), "and no water at all");
    }

    /**
     * A hollow box of stone sections away, the goal inside it: no way — told at once, with no partial path asked for;
     * asked for one, the nearest it gets is the box's outside, found by the pieces, not by a search the budget's size.
     */
    @Test
    void aGoalShutInIsNoWayAndTheNearestIsItsOutside() {
        NavTestWorld world =
                new NavTestWorld().ground().fill(40, 20, 40, 46, 26, 46, STONE).fill(41, 21, 41, 45, 25, 45, 0L);
        NavPathfinder.Result none = new NavVolumeSearch()
                .find(world, NavPathQuery.of(FLYER, 2.5, 5, 2.5, 43.5, 22, 43.5).withAllowPartialPaths(false));
        assertEquals(NavPathfinder.Status.FAIL, none.status());
        assertFalse(none.metUnknown(), "nothing unknown about it");

        NavPathfinder.Result near = find(world, FLYER, 2.5, 5, 2.5, 43.5, 22, 43.5);
        assertEquals(NavPathfinder.Status.PARTIAL, near.status());
        NavPath path = near.path();
        assertNotNull(path);
        assertFlown(world, FLYER, path);
        int end = path.size() - 1;
        double off = Math.max(
                Math.abs(path.x(end) - 43.5), Math.max(Math.abs(path.y(end) - 22.5), Math.abs(path.z(end) - 43.5)));
        assertTrue(off < 4.5, "against the box: " + path.x(end) + " " + path.y(end) + " " + path.z(end));
        assertTrue(path.explored() < 1000, "found by the pieces: " + path.explored() + " anchors opened");
        assertFalse(path.isFrontier(), "nothing to wait for at its end: the box is known to be shut");
    }

    /**
     * A wall across one row of sections, a slit a block high its only way through there; round its end, a section over,
     * open air. A body a block high takes the slit; one two blocks high does not fit it, and is sent round the end — the
     * pieces' way found again without the step it did not fit.
     */
    @Test
    void aBodyThatDoesNotFitTheShortWayIsSentRound() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(31, -32, -32, 31, 63, 15, STONE)
                .fill(31, 20, 0, 31, 20, 15, 0L);
        NavPathfinder.Result small = find(world, FLYER, 8.5, 20, 8.5, 60.5, 20, 8.5);
        assertEquals(NavPathfinder.Status.SUCCESS, small.status());
        assertNotNull(small.path());
        assertFlown(world, FLYER, small.path());

        NavPathfinder.Result big = find(world, TWO, 8, 20, 8, 60, 20, 8);
        assertEquals(NavPathfinder.Status.SUCCESS, big.status(), "round the end, not stuck at the slit");
        NavPath path = big.path();
        assertNotNull(path);
        assertFlown(world, TWO, path);
        boolean round = false;
        for (int i = 0; i < path.size(); i++) {
            round |= path.z(i) > 16;
        }
        assertTrue(round, "past the wall's end, z over 16");
    }

    /**
     * A wall the whole height and width of the known world but for one hole in a far corner, the goal sections away
     * behind it: through the hole, by the pieces — far fewer anchors opened than the search alone takes to find it.
     */
    @Test
    void aFarWayGoesByThePiecesThroughTheOneHole() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(24, -32, -32, 24, 63, 63, STONE)
                .fill(24, 50, 56, 24, 51, 57, 0L);
        NavPathfinder.Result result = find(world, FLYER, 2.5, 5, 2.5, 50.5, 5, 2.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavPath path = result.path();
        assertNotNull(path);
        assertFlown(world, FLYER, path);
        boolean throughHole = false;
        for (int i = 1; i < path.size(); i++) {
            double ax = path.x(i - 1);
            double bx = path.x(i);
            if (ax < 24 && bx > 25 || ax > 25 && bx < 24) {
                double t = (24.5 - ax) / (bx - ax);
                double y = path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t;
                double z = path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t;
                throughHole = y >= 49.5 && y <= 51.5 && z >= 55.5 && z <= 58.5;
            }
        }
        assertTrue(throughHole, "across the wall by the hole only");
        assertTrue(path.explored() < 4096, "the stretches between doorways only: " + path.explored());
    }

    /** A goal past every known section, no sky known: as far as is known, said to be unknown, the edge a dependency. */
    @Test
    void aFarWayIntoTheUnknownStopsAtTheEdgeAndSaysSo() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPathfinder.Result result = find(world, FLYER, 2.5, 5, 2.5, 120.5, 5, 2.5);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        assertTrue(result.metUnknown());
        NavPath path = result.path();
        assertNotNull(path);
        assertTrue(path.x(path.size() - 1) > 56, "out to the edge: " + path.x(path.size() - 1));
        assertTrue(path.isFrontier(), "a frontier path: the way on is past its end");
        assertEquals(NavSection.key(4, 0, 0), path.sectionKey(0), "and waits for the section past it, first");
        assertEquals(NavPath.UNBUILT, path.sectionVersion(0));
        assertTrue(path.explored() < 1000, "by the pieces, toward the goal's section: " + path.explored());
    }

    /**
     * {@code world}, with known sky over sections y 4 to 7 of the chunks x −2 to 9, z −2 to 3 — but for the chunk
     * ({@code missingCx}, {@code missingCz}), which nobody knows yet.
     */
    private static NavSectionSource skyOver(NavTestWorld world, int missingCx, int missingCz) {
        return new NavSectionSource() {
            @Override
            public NavSection section(int sx, int sy, int sz) {
                return world.section(sx, sy, sz);
            }

            @Override
            public long sky(int sx, int sy, int sz) {
                boolean loaded = sx >= -2 && sx <= 9 && sz >= -2 && sz <= 3 && !(sx == missingCx && sz == missingCz);
                return loaded && sy >= 4 && sy <= 7 ? 1L : -1L;
            }
        };
    }

    /**
     * A goal at chunk-local z 1 of a chunk nobody knows yet, the chunk beside it known sky: not moved two blocks into
     * that one and called reached — partial, waiting at the edge; the chunk known, one straight flight to the goal.
     */
    @Test
    void aGoalInAChunkNobodyKnowsIsNotMovedIntoTheKnownOneBeside() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPathQuery query = NavPathQuery.of(FLYER, 8.5, 70, 17.5, 120.5, 70, 17.5);
        NavSectionSource notLoaded = skyOver(world, 7, 1);

        NavPathfinder.Result before = new NavVolumeSearch().find(notLoaded, query);
        assertEquals(NavPathfinder.Status.PARTIAL, before.status(), "not a whole way: " + before);
        assertTrue(before.metUnknown());
        NavPath path = before.path();
        assertNotNull(path);
        int end = path.size() - 1;
        assertTrue(path.x(end) < 112, "short of the chunk nobody knows: " + path.x(end));
        assertEquals(17.5, path.z(end), 1.0E-9, "not moved into the chunk beside it");
        assertTrue(path.isFrontier());
        assertEquals(NavSection.key(7, 4, 1), path.sectionKey(0), "waiting for the goal's own section");
        assertEquals(NavPath.UNBUILT, path.sectionVersion(0));
        assertFalse(new NavVolumeSearch().test(notLoaded, query), "no whole way known yet");
        assertEquals(
                null,
                new NavVolumeSearch().project(notLoaded, FLYER, 120.5, 70, 17.5, 2, 2),
                "nor a place for it in the chunk beside");

        NavPathfinder.Result after =
                new NavVolumeSearch().find(skyOver(world, Integer.MIN_VALUE, Integer.MIN_VALUE), query);
        assertEquals(NavPathfinder.Status.SUCCESS, after.status());
        assertEquals(2, after.path().size(), "one straight flight");
        assertEquals(120.5, after.path().x(1), 1.0E-9);
        assertEquals(17.5, after.path().z(1), 1.0E-9);
    }

    private static final NavAgent DIVER =
            NavAgent.of(0.6f, 0.6f, 0.5f, 0f, 3f, 4f, 2f, 2f, 2f, NavCapabilities.bits(NavCapabilities.DIVE));

    /**
     * A body that dives (doc 59 §11): through water only — a wall across a long pool, its one hole under the water,
     * swum through, every block of the way water; two pools with air between, no way from one to the other.
     */
    @Test
    void aBodyThatDivesGoesThroughWaterAndNothingElse() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(0, 1, 0, 40, 20, 15, WATER)
                .fill(20, -32, -32, 20, 63, 63, STONE)
                .fill(20, 3, 10, 20, 4, 11, WATER);
        NavPathfinder.Result result = find(world, DIVER, 5.5, 10, 5.5, 35.5, 10, 5.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavPath path = result.path();
        assertNotNull(path);
        assertTrue(path.count(NavPath.DIVE) >= 2 && path.count(NavPath.FLY) == 0, "dived, round by the hole");
        for (int i = 1; i < path.size(); i++) {
            for (int s = 0; s <= 50; s++) {
                double t = s / 50.0;
                int x = (int) Math.floor(path.x(i - 1) + (path.x(i) - path.x(i - 1)) * t);
                int y = (int) Math.floor(path.y(i - 1) + (path.y(i) - path.y(i - 1)) * t);
                int z = (int) Math.floor(path.z(i - 1) + (path.z(i) - path.z(i - 1)) * t);
                assertEquals(
                        NavBlockInfo.FLUID_WATER,
                        NavBlockInfo.fluid(world.info(x, y, z)),
                        "segment " + i + " out of the water at " + x + " " + y + " " + z);
            }
        }

        NavTestWorld pools =
                new NavTestWorld().ground().fill(0, 1, 0, 15, 10, 15, WATER).fill(32, 1, 0, 47, 10, 15, WATER);
        NavPathfinder.Result apart = new NavVolumeSearch()
                .find(pools, NavPathQuery.of(DIVER, 5.5, 5, 5.5, 40.5, 5, 5.5).withAllowPartialPaths(false));
        assertEquals(NavPathfinder.Status.FAIL, apart.status(), "no water between them: no way");
    }

    /** A row of fences on the floor: over them, the block their tops stick up into is as blocked as their own. */
    @Test
    void theBlockOverAFenceIsBlockedToo() {
        NavTestWorld world = new NavTestWorld().ground().fill(12, 1, 0, 12, 1, 15, NavTestWorld.FENCE);
        NavVolume volume = world.section(0, 0, 0).volume();
        assertTrue(volume.blocked(12, 1, 5) && volume.blocked(12, 2, 5), "the fence, and the block over it");
        assertFalse(volume.blocked(12, 3, 5) || volume.blocked(11, 2, 5), "and nothing more");
    }

    @Test
    void aPlaceIsProjectedIntoTheAirAndARaycastStopsAtAWall() {
        NavTestWorld world = walled(STONE, 2);
        NavVolumeSearch search = new NavVolumeSearch();
        NavLocation onGround = search.project(world, FLYER, 3.5, 0.2, 3.5, 2, 2);
        assertNotNull(onGround);
        assertEquals(1, onGround.y(), 1.0E-9, "the block over the floor");
        assertEquals(-1, onGround.cell(), "no ground cell");
        NavPathSmoother.Raycast blocked = search.raycast(world, FLYER, 2.5, 5, 2.5, 20.5, 5, 2.5);
        assertTrue(blocked.hit());
        assertTrue(blocked.x() < 10, "stopped short of the wall: " + blocked.x());
        assertFalse(search.raycast(world, FLYER, 2.5, 5, 2.5, 8.5, 20, 2.5).hit(), "this side of it, clear");
    }
}
