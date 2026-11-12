package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The region graph (doc 50 §5.12): how a section's cells are grouped, the edges between the groups, and above all that
 * it never says a goal the cell-by-cell search reaches is out of reach — checked against that search on worlds built
 * to have one way through, and on random ones.
 */
class NavRegionsTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final long LADDER = NavTestWorld.LADDER;
    private static final long LAVA = NavTestWorld.LAVA;
    private static final long WATER = NavTestWorld.WATER;
    private static final long FENCE = NavTestWorld.FENCE;
    private static final long SLAB = NavTestWorld.BOTTOM_SLAB;
    private static final long CARPET = NavBlockInfo.of(NavBlockInfo.SOLID, 1, 0) | NavBlockInfo.COLLIDES;
    private static final long TOP_SLAB = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 8) | NavBlockInfo.COLLIDES;
    /**
     * A beam a block up from a floor, its underside a sixteenth short of the block's top: over ground a block below a
     * ledge, room for the default body to jump the ledge (47 sixteenths, its height and the rise) — and not for the
     * two blocks over the jump ground is grouped across a block's rise with, so the ledge stays two regions.
     */
    private static final long BEAM = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 15) | NavBlockInfo.COLLIDES;

    private static final NavAgent WALKER = NavAgent.HUMANOID;
    /** Grounded: no jumping, no ladders, no water, no opening doors. */
    private static final NavAgent PLAIN =
            NavAgent.HUMANOID.withReach(9, 0, 48).withCapabilities(NavCapabilities.PASS_DOORS);

    private static long door(int facing, boolean open, boolean byHand) {
        return NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.DOOR, 16, 0)
                        | NavBlockInfo.COLLIDES
                        | (byHand ? NavBlockInfo.BY_HAND : 0L)
                        | (open ? NavBlockInfo.OPEN : 0L),
                facing);
    }

    private static long gate(int facing, boolean open, boolean byHand) {
        return NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.GATE, 24, 0)
                        | NavBlockInfo.COLLIDES
                        | (byHand ? NavBlockInfo.BY_HAND : 0L)
                        | (open ? NavBlockInfo.OPEN : 0L),
                facing);
    }

    private static NavRegions regions(NavTestWorld world, int sx, int sy, int sz) {
        return world.section(sx, sy, sz).regions();
    }

    private static int regionAt(NavTestWorld world, int x, int y, int z) {
        NavSection section = world.section(x >> 4, y >> 4, z >> 4);
        int cell = section.find(x & 15, y & 15, z & 15);
        assertTrue(cell >= 0, "a cell at " + x + " " + y + " " + z);
        return section.regions().region(cell);
    }

    /** From feet {@code sy} to a goal at {@code gy}: no partial path, so a goal out of reach is a failure. */
    private static NavPathQuery query(
            NavAgent agent, double sx, double sy, double sz, double gx, double gy, double gz) {
        return NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz).withAllowPartialPaths(false);
    }

    /** The cell-by-cell search alone, with nodes enough to go through any of these worlds: what is true. */
    private static boolean truth(NavTestWorld world, NavPathQuery query) {
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavQueryFilter unlimited =
                query.filter().toBuilder().maxSearchNodes(1 << 22).build();
        return alone.test(world, query.withFilter(unlimited), NavPathfindingMode.REGULAR)
                .exists();
    }

    /** The search asking the region graph first, with the query's own budget. */
    private static NavPathfinder.TestResult asked(NavTestWorld world, NavPathQuery query) {
        return new NavPathfinder().test(world, query, NavPathfindingMode.REGULAR);
    }

    /** Out of reach, and the region graph said so without the search expanding a node. */
    private static void assertProven(NavTestWorld world, NavPathQuery query, String what) {
        assertFalse(truth(world, query), what + ": out of reach to begin with");
        NavPathfinder.TestResult result = asked(world, query);
        assertFalse(result.exists(), what);
        assertEquals(0, result.visited(), what + ": answered from the region graph, no node expanded");
    }

    private static void assertReached(NavTestWorld world, NavPathQuery query, String what) {
        assertTrue(truth(world, query), what + ": reachable to begin with");
        assertTrue(asked(world, query).exists(), what);
    }

    // ---- how cells are grouped ----

    @Test
    void flatGroundIsARegionAQuarter() {
        NavTestWorld world = new NavTestWorld().ground();
        NavRegions flat = regions(world, 0, 0, 0);
        assertEquals(4, flat.count(), "a region is a quarter of its section at most");
        for (int cell = 0; cell < 256; cell++) {
            int x = cell & 15;
            int z = cell >> 4;
            assertEquals((z >= 8 ? 2 : 0) + (x >= 8 ? 1 : 0), flat.region(cell), "every cell in its quarter's");
        }
        assertEquals(4, regions(world, 1, 0, 1).count());
        assertEquals(NavRegions.EMPTY, regions(world, 0, 1, 0), "a section of air has none");
    }

    @Test
    void aBlocksRiseWithRoomIsOneRegionAndABlockAndAHalfIsTwo() {
        // a raised floor north of z = 4, a block up, two blocks of room over the jump onto it: one region, the default
        // body jumping up and dropping down (doc 50 §5.16)
        NavTestWorld world = new NavTestWorld().ground().fill(-8, 1, -8, 40, 1, 3, STONE);
        assertEquals(regionAt(world, 3, 1, 6), regionAt(world, 3, 2, 2), "a block up, jumped");
        // a beam over the low side: a sixteenth short of two blocks over the jump, and two regions
        world.fill(-8, 3, 4, 40, 3, 40, BEAM);
        assertNotEquals(regionAt(world, 3, 1, 6), regionAt(world, 3, 2, 2), "no room for the jump grouped across");
        // half a block more of rise and no beam: past the default body's jump
        world.fill(-8, 3, 4, 40, 3, 40, 0L).fill(-8, 2, -8, 40, 2, 3, SLAB);
        assertNotEquals(regionAt(world, 3, 1, 6), regionAt(world, 3, 2, 2), "a block and a half up");
        assertFalse(NavRegionBuilder.groupedFor(PLAIN, -1L), "a body that cannot jump is not one they are grouped for");
        assertTrue(NavRegionBuilder.groupedFor(WALKER, -1L));
        assertFalse(
                NavRegionBuilder.groupedFor(WALKER, ~(1L << NavAreas.JUMP.index())),
                "nor a filter keeping it from" + " jumping");
    }

    @Test
    void stairsAndCarpetsAreTheGroundTheyRiseFrom() {
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        NavTestWorld world = new NavTestWorld().ground();
        world.profiles = stairs(interner);
        // a raised floor north of z = 4 a block up, a stair up to it walked from the south, a carpet on the low ground
        // —
        // all under ceilings a sixteenth short of two blocks over each floor: below the top band of headroom, where a
        // block's rise is joined by nothing but a stair's front
        long ceiling = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 14) | NavBlockInfo.COLLIDES;
        world.fill(-8, 1, -8, 40, 1, 3, STONE)
                .fill(-8, 2, 4, 40, 2, 40, ceiling)
                .fill(-8, 3, -8, 40, 3, 4, ceiling)
                .set(3, 2, 4, 0L)
                .set(3, 1, 4, stair(interner, NavEntryProfiles.NORTH))
                .set(9, 1, 6, CARPET);
        int ground = regionAt(world, 3, 1, 6);
        assertEquals(ground, regionAt(world, 3, 2, 4), "the stair's front walked onto");
        assertEquals(ground, regionAt(world, 3, 2, 2), "and from its top the raised floor");
        assertEquals(regionAt(world, 9, 1, 7), regionAt(world, 9, 1, 6), "and the carpet");
        // without the stair the raised floor is a block up: a region of its own
        world.set(3, 1, 4, 0L);
        assertNotEquals(regionAt(world, 3, 1, 6), regionAt(world, 3, 2, 2));
    }

    @Test
    void waterDoorsLaddersLavaHazardsAndLowRoomAreKeptApart() {
        NavTestWorld world = new NavTestWorld().ground();
        world.fill(2, 0, 2, 4, 0, 4, WATER).fill(2, -1, 2, 4, -1, 4, STONE); // a pond, its surface at y = 0
        world.fill(8, 1, 0, 8, 3, 15, STONE)
                .set(8, 1, 7, door(3, false, true))
                .set(8, 2, 7, door(3, false, true) | NavBlockInfo.UPPER);
        world.fill(12, 1, 12, 12, 4, 12, LADDER).fill(13, 1, 12, 13, 4, 12, STONE);
        world.set(14, 1, 2, LAVA);
        world.set(1, 2, 12, TOP_SLAB); // a slab overhead: a block and a half of room under it
        world.set(4, 3, 12, NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f));
        NavRegions regions = regions(world, 0, 0, 0);
        // each against the ground beside it in its quarter, a region's most
        int ground = regionAt(world, 0, 1, 0);
        assertNotEquals(ground, regionAt(world, 3, 0, 3), "the pond's surface");
        assertEquals(regionAt(world, 2, 0, 2), regionAt(world, 4, 0, 4), "one pond, one region");
        assertNotEquals(regionAt(world, 9, 1, 7), regionAt(world, 8, 1, 7), "the doorway");
        assertNotEquals(regionAt(world, 12, 1, 12), regionAt(world, 12, 2, 12), "the rung on the floor");
        assertEquals(regionAt(world, 12, 2, 12), regionAt(world, 12, 4, 12), "and the rungs over nothing one ladder");
        assertNotEquals(regionAt(world, 13, 1, 2), regionAt(world, 14, 1, 2), "the lava");
        assertNotEquals(
                regionAt(world, 0, 1, 12),
                regionAt(world, 1, 1, 12),
                "under the slab, a block and a half of" + " room");
        assertNotEquals(regionAt(world, 5, 1, 12), regionAt(world, 4, 1, 12), "under the cobweb");
        assertEquals(ground, regionAt(world, 7, 1, 7), "and the rest of its quarter one region, round the pond");
        assertTrue(regions.count() >= 8);
    }

    @Test
    void aLedgeIsTwoRegionsUpOneWayDownTheOther() {
        // the ledge's top is at 2, from x = 5 on; beams over the low side, so it is two regions and their edges say who
        // crosses it
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE).fill(-8, 3, -8, 4, 3, 40, BEAM);
        NavSection section = world.section(0, 0, 0);
        NavRegions regions = section.regions();
        int low = regionAt(world, 0, 1, 0);
        int high = regionAt(world, 6, 2, 0);
        assertNotEquals(low, high);
        long all = NavQueryFilter.defaults().cost(NavAreas.DEFAULT) >= 0 ? -1L : 0L;
        assertTrue(crosses(regions.out(), low, high, WALKER, all), "a jumper goes up");
        assertFalse(crosses(regions.out(), low, high, PLAIN, all), "a body that cannot jump does not");
        assertTrue(crosses(regions.out(), high, low, PLAIN, all), "and comes down, a block, either way");
        assertTrue(crosses(regions.in(), high, low, WALKER, all), "the same edges, by where they arrive");
        long noDrops = ~(1L << NavAreas.DROP.index());
        assertFalse(crosses(regions.out(), high, low, PLAIN, noDrops), "a block down is a drop to a short stepper");
        assertTrue(
                crosses(regions.out(), high, low, PLAIN.withReach(16, 0, 48), noDrops),
                "and a step to one that steps a block");
    }

    @Test
    void aTerracesCornerIsADiagonalOnlyForABodyThatStepsUpItsSides() {
        // two low quadrants, x, z ≤ 5 and x, z ≥ 6, meeting corner to corner at (5, 5) and (6, 6); the other two a
        // block
        // higher. The search takes a diagonal only between two sides it walks level into: a body that steps a block
        // crosses the corner, one that steps half a block does not — the region graph says as much (doc 50 §5.12 G4c-2:
        // it took the corner for any body's, and a way through the regions of terraced ground ended at one). Beams over
        // the low quadrants keep them regions apart from the high ones
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(6, 1, -8, 40, 1, 5, STONE)
                .fill(-8, 1, 6, 5, 1, 40, STONE)
                .fill(-8, 3, -8, 5, 3, 5, BEAM)
                .fill(6, 3, 6, 40, 3, 40, BEAM);
        NavRegions regions = world.section(0, 0, 0).regions();
        int north = regionAt(world, 5, 1, 5);
        int south = regionAt(world, 6, 1, 6);
        assertNotEquals(north, south);
        assertFalse(crosses(regions.out(), north, south, PLAIN, -1L), "half a block of step: not across the corner");
        assertTrue(crosses(regions.out(), north, south, PLAIN.withReach(16, 0, 48), -1L), "a block of step: across");
        assertTrue(crosses(regions.out(), south, north, PLAIN.withReach(16, 0, 48), -1L), "either way");
        assertFalse(truth(world, query(PLAIN, 5.5, 1.0, 5.5, 6.5, 1.0, 6.5)), "the search agrees: not across");
        assertTrue(truth(world, query(PLAIN.withReach(16, 0, 48), 5.5, 1.0, 5.5, 6.5, 1.0, 6.5)), "and across");
        // a wall's corner, half way up a section: nothing beside the step within any body's step, and no diagonal (the
        // terrace's above is at a section's bottom, the one under it not looked at: a cell there would be a block and a
        // sixteenth down at least, which a body stepping a block does not step — so it is the side a block up that
        // says)
        world = new NavTestWorld()
                .fill(-8, 0, -8, 40, 7, 40, STONE)
                .fill(6, 8, -8, 40, 10, 5, STONE)
                .fill(-8, 8, 6, 5, 10, 40, STONE);
        regions = world.section(0, 0, 0).regions();
        int inside = regionAt(world, 5, 8, 5);
        int outside = regionAt(world, 6, 8, 6);
        assertFalse(crosses(regions.out(), inside, outside, WALKER.withReach(32, 64, 255), -1L), "between walls");
    }

    @Test
    void aStepAcrossFourSectionsCornerIsKeptWithItsSidesNotLookedAt() {
        // ground with its floor at y = 8; at the corner of four sections, (16, 16) nine sixteenths up and walled round
        // but
        // for the corner — got to only across it from (15, 15), its two sides nine down: for a body that steps nine and
        // does not jump, each side a step and the corner level between them, and from a side to it eighteen, no step.
        // The two sides lie in neither section the corner's edges are between: not looked at, they say nothing — taken
        // for no cell, a way the search takes would be no edge
        long low = NavBlockInfo.of(NavBlockInfo.SOLID, 7, 0) | NavBlockInfo.COLLIDES;
        long high = NavBlockInfo.of(NavBlockInfo.SOLID, 9, 0) | NavBlockInfo.COLLIDES;
        NavTestWorld world = new NavTestWorld()
                .fill(-8, 0, -8, 40, 7, 40, STONE)
                .fill(16, 8, 16, 16, 8, 16, high)
                .fill(16, 7, 15, 16, 7, 15, low)
                .fill(15, 7, 16, 15, 7, 16, low)
                .fill(17, 8, 15, 17, 12, 17, STONE)
                .fill(15, 8, 17, 16, 12, 17, STONE);
        assertEquals(
                137,
                NavRegionMoves.floor(
                        world.section(1, 0, 1),
                        world.section(1, 0, 1).cell(world.section(1, 0, 1).find(0, 8, 0))),
                "the corner's far cell, nine up");
        assertReached(world, query(PLAIN, 15.5, 8.0, 15.5, 16.5, 8.5625, 16.5), "across the corner");
    }

    private static boolean crosses(NavRegionLinks links, int from, int to, NavAgent agent, long allowed) {
        for (int e = links.start(from); e < links.end(from); e++) {
            if (links.other(e) == to
                    && NavRegionLinks.passes(links.need(e), links.all(e), links.any(e), agent, allowed)) {
                return true;
            }
        }
        return false;
    }

    // ---- out of reach, said at once ----

    /** A room walled in three high, x and z 10..14 inside, and the ground round it. */
    private static NavTestWorld walledRoom() {
        NavTestWorld world = new NavTestWorld().ground();
        world.fill(9, 1, 9, 15, 3, 9, STONE)
                .fill(9, 1, 15, 15, 3, 15, STONE)
                .fill(9, 1, 9, 9, 3, 15, STONE)
                .fill(15, 1, 9, 15, 3, 15, STONE);
        return world;
    }

    @Test
    void aWalledInRoomIsOutOfReachAtOnce() {
        NavTestWorld world = walledRoom();
        assertProven(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "into the room");
        assertProven(world, query(WALKER, 12.5, 1.0, 12.5, 0.5, 1.0, 0.5), "out of it");
        // a door in the wall: a body that opens doors gets in; one that does not, does not, at once
        world.set(12, 1, 9, door(0, false, true)).set(12, 2, 9, door(0, false, true) | NavBlockInfo.UPPER);
        assertReached(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "through the door");
        assertProven(
                world,
                query(WALKER.without(NavCapabilities.OPEN_DOORS), 0.5, 1.0, 0.5, 12.5, 1.0, 12.5),
                "a body that does not open doors");
        assertProven(
                world,
                query(WALKER.withSize(0.95f, 1.9f), 0.5, 1.0, 0.5, 12.5, 1.0, 12.5),
                "a body too wide for a doorway");
        world.set(12, 1, 9, door(0, false, false)).set(12, 2, 9, door(0, false, false) | NavBlockInfo.UPPER);
        assertProven(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "an iron door");
        world.set(12, 1, 9, door(0, true, false)).set(12, 2, 9, door(0, true, false) | NavBlockInfo.UPPER);
        assertReached(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "an iron door held open");
        assertProven(
                world,
                query(
                        WALKER,
                        NavQueryFilter.defaults().toBuilder()
                                .exclude(NavAreas.DOORWAY)
                                .build(),
                        0.5,
                        1.0,
                        0.5,
                        12.5,
                        1.0,
                        12.5),
                "an open door, doorways excluded");
    }

    private static NavPathQuery query(
            NavAgent agent, NavQueryFilter filter, double sx, double sy, double sz, double gx, double gy, double gz) {
        return query(agent, sx, sy, sz, gx, gy, gz).withFilter(filter);
    }

    @Test
    void aGateALadderAndATopTooHighEachSayWho() {
        // the same room; a shut gate in its wall
        NavTestWorld world = walledRoom();
        world.set(12, 1, 9, gate(0, false, true)).fill(12, 2, 9, 12, 3, 9, 0L);
        assertReached(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "through the gate");
        assertProven(
                world,
                query(WALKER.without(NavCapabilities.OPEN_GATES), 0.5, 1.0, 0.5, 12.5, 1.0, 12.5),
                "a body that does not open gates");
        // no gate; a ladder up the outside of the wall: the top is reached by climbing, the room by dropping in
        world = walledRoom();
        world.fill(12, 1, 8, 12, 3, 8, LADDER);
        assertReached(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "up the ladder and in");
        assertProven(
                world,
                query(WALKER.without(NavCapabilities.CLIMB), 0.5, 1.0, 0.5, 12.5, 1.0, 12.5),
                "a body that does not climb");
        assertProven(
                world,
                query(
                        WALKER,
                        NavQueryFilter.defaults().toBuilder()
                                .exclude(NavAreas.CLIMB)
                                .build(),
                        0.5,
                        1.0,
                        0.5,
                        12.5,
                        1.0,
                        12.5),
                "climbing excluded");
        assertProven(
                world,
                query(WALKER.withReach(9, 19, 32), 0.5, 1.0, 0.5, 12.5, 1.0, 12.5),
                "a body that does not drop three blocks gets up and not in");
        // and out: three blocks of wall are no jump, from inside either
        assertProven(world, query(WALKER, 12.5, 1.0, 12.5, 0.5, 1.0, 0.5), "out of the room");
    }

    @Test
    void anIslandIsOutOfReachForABodyThatNeitherSwimsNorWades() {
        // an island x, z 10..14 in a moat two deep, surface at y = 0, the ground round it at 1
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(6, -1, 6, 18, 0, 18, WATER)
                .fill(6, -2, 6, 18, -2, 18, STONE)
                .fill(10, -1, 10, 14, 0, 14, STONE);
        NavPathQuery across = query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5);
        assertReached(world, across, "a swimmer swims");
        assertProven(world, query(PLAIN, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), "a body that cannot");
        assertProven(
                world,
                query(
                        PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.WALK_UNDERWATER),
                        0.5,
                        1.0,
                        0.5,
                        12.5,
                        1.0,
                        12.5),
                "a body that walks the bottom, two blocks under the island's bank");
        assertProven(
                world,
                query(
                        WALKER,
                        NavQueryFilter.defaults().toBuilder()
                                .exclude(NavAreas.SWIM)
                                .build(),
                        0.5,
                        1.0,
                        0.5,
                        12.5,
                        1.0,
                        12.5),
                "a swimmer kept out of swimming");
        assertProven(
                world,
                query(WALKER.withSwimExit(NavAgent.NO_SWIM_EXIT), 0.5, 1.0, 0.5, 12.5, 1.0, 12.5),
                "a swimmer that cannot climb out onto the island's bank, a block over the water");
    }

    @Test
    void lavaRoundAnIslandIsOutOfReachUnlessTheFilterAllowsIt() {
        // lava a block deep on the ground round an island a block up: jumped onto from the lava
        NavTestWorld world =
                new NavTestWorld().ground().fill(6, 1, 6, 18, 1, 18, LAVA).fill(10, 1, 10, 14, 1, 14, STONE);
        assertProven(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 2.0, 12.5), "lava is no way across by default");
        NavQueryFilter hot =
                NavQueryFilter.defaults().toBuilder().cost(NavAreas.LAVA, 1f).build();
        assertReached(world, query(WALKER, hot, 0.5, 1.0, 0.5, 12.5, 2.0, 12.5), "a filter that lets it through");
    }

    @Test
    void aClimbedPillarAndAFallenCliffGoOneWay() {
        // a pillar four high, its top x, z 10..12; and a plateau three up east of x = 20
        NavTestWorld world =
                new NavTestWorld().ground().fill(10, 1, 10, 12, 4, 12, STONE).fill(20, 1, -8, 40, 3, 40, STONE);
        assertProven(world, query(WALKER, 0.5, 1.0, 0.5, 11.5, 5.0, 11.5), "onto the pillar's top");
        assertReached(world, query(WALKER, 21.5, 4.0, 0.5, 0.5, 1.0, 0.5), "off the plateau, three down");
        assertFalse(truth(world, query(WALKER, 0.5, 1.0, 0.5, 21.5, 4.0, 0.5)), "and not back up");
        assertReached(
                world,
                query(WALKER.withReach(9, 52, 48), 0.5, 1.0, 0.5, 21.5, 4.0, 0.5),
                "unless it jumps three blocks");
    }

    @Test
    void groundNobodyBuiltLeavesItUnsaid() {
        NavTestWorld world = walledRoom();
        world.maxSx = 0; // nothing known east of x = 15: the room's east wall is the edge of what is known
        NavPathfinder.TestResult result = asked(world, query(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5));
        assertFalse(result.exists());
        assertTrue(result.visited() > 0, "the room touches ground nobody built: searched for, cell by cell");
    }

    @Test
    void aGoalSealedOffIsNotSearchedForAgainThroughGroundNotBuilt() {
        // nothing known east of x = 15; a walled room x, z 3..7 inside, well within the section, the goal in it
        NavTestWorld world = new NavTestWorld().ground();
        world.maxSx = 0;
        world.fill(2, 1, 2, 8, 3, 2, STONE)
                .fill(2, 1, 8, 8, 3, 8, STONE)
                .fill(2, 1, 2, 2, 3, 8, STONE)
                .fill(8, 1, 2, 8, 3, 8, STONE);
        NavPathQuery in = NavPathQuery.of(WALKER, 12.5, 1.0, 12.5, 5.5, 1.0, 5.5);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, in);
        assertTrue(
                without.path().isFrontier(),
                "without the graph: searched for again on through the ground east of"
                        + " what is built, and headed into it");
        NavPathfinder.Result with = new NavPathfinder().find(world, in);
        assertEquals(NavPathfinder.Status.PARTIAL, with.status());
        assertFalse(with.path().isFrontier(), "with it: the room shown sealed, the closest place in built ground");
    }

    @Test
    void aBodySealedInIsStillSearchedForAgainWithTheLargerBudget() {
        // a corridor a block wide along x 0..50, walled in all round; the goal far east and far down, a block up from
        // the
        // bottom of the lowest section known, over one nobody has built — its projection reaches into that one (the
        // search met ground not built, beside its goal), what is near enough to it does not (so the region graph can
        // still be asked). Short of it, the search goes again (doc 50 §5.8) with four times the nodes, and gets further
        // along the corridor. The region graph shows the body sealed in, not the goal: the second search must still run
        // (G4a review S1)
        NavTestWorld world = new NavTestWorld();
        world.fill(0, 0, 0, 50, 0, 0, STONE)
                .fill(-1, 1, -1, 51, 3, -1, STONE)
                .fill(-1, 1, 1, 51, 3, 1, STONE)
                .fill(-1, 1, -1, -1, 3, 1, STONE)
                .fill(51, 1, -1, 51, 3, 1, STONE)
                .set(60, -32, 0, STONE);
        NavPathQuery query = NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 60.5, -31.0, 0.5)
                .withFilter(
                        NavQueryFilter.defaults().toBuilder().maxSearchNodes(20).build());
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, query);
        NavPathfinder.Result with = new NavPathfinder().find(world, query);
        NavPath far = without.path();
        assertTrue(
                far.x(far.size() - 1) > 40,
                "without the graph the second search reached the corridor's far end: " + far.x(far.size() - 1));
        assertEquals(far.size(), with.path().size(), "and with it too");
        assertEquals(far.x(far.size() - 1), with.path().x(with.path().size() - 1), 1.0E-9);
    }

    @Test
    void aPartialPathIsStillTheClosestPlace() {
        NavTestWorld world = walledRoom();
        NavPathfinder.Result partial =
                new NavPathfinder().find(world, NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5));
        assertEquals(NavPathfinder.Status.PARTIAL, partial.status());
        assertTrue(partial.path().size() > 1, "to the wall, as before there was a region graph");
    }

    @Test
    void theHierarchicalTestAnswersFromTheRegionsWithTheDefaultFilter() {
        NavTestWorld world = walledRoom();
        NavPathfinder pathfinder = new NavPathfinder();
        NavPathfinder.TestResult in = pathfinder.test(
                world, NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 12.5, 1.0, 12.5), NavPathfindingMode.HIERARCHICAL);
        assertFalse(in.exists());
        NavPathfinder.TestResult along = pathfinder.test(
                world, NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 30.5, 1.0, 30.5), NavPathfindingMode.HIERARCHICAL);
        assertTrue(along.exists());
        assertTrue(along.visited() < 64, "regions, not cells: " + along.visited());
        // another filter: the regular test, as Unreal's falls back to its own
        NavQueryFilter other =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(4096).build();
        NavPathfinder.TestResult regular = pathfinder.test(
                world,
                NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 30.5, 1.0, 30.5).withFilter(other),
                NavPathfindingMode.HIERARCHICAL);
        assertTrue(regular.exists());
        assertTrue(regular.visited() > 30, "cell by cell: " + regular.visited());
    }

    @Test
    void edgesToAChangedNeighbourAreWorkedOutAgain() {
        // a wall three high along x = 16, the first column of the next section east, across all the ground; from the
        // west section's quarter next to it
        NavTestWorld world = new NavTestWorld().ground().fill(16, 1, -8, 16, 3, 40, STONE);
        NavPathQuery across = query(WALKER, 12.5, 1.0, 0.5, 20.5, 1.0, 0.5);
        assertProven(world, across, "walled off");
        NavSection west = world.section(0, 0, 0);
        int east = NavRegions.direction(1, 0, 0);
        NavSideLinks before = west.regions().side(east);
        assertTrue(before != null && before.matches(world.section(1, 0, 0)), "the west section kept its edges east");
        // a gap in the wall: only the wall's own section is built again — the west one, and the edges it keeps to the
        // east one, are the same objects as before
        for (int y = 1; y <= 3; y++) {
            world.blocks.put(packed(16, y, 0), 0L);
        }
        world.version++;
        world.built.remove(NavSection.key(1, 0, 0));
        assertEquals(west, world.section(0, 0, 0), "the west section is the one that kept its edges");
        assertFalse(before.matches(world.section(1, 0, 0)), "and they are not the new east section's");
        assertReached(world, across, "through the gap");
        NavSideLinks after = west.regions().side(east);
        assertTrue(
                after != before && after.matches(world.section(1, 0, 0)),
                "worked out again against the new one, and kept in place of the old");
        // ⚠️ the way through: the west ground into the gap, as only edges worked out again would know — the search that
        // met the backward side would also have passed with the old ones, the east section's own being new
        int ground = regionAt(world, 12, 1, 0);
        int gap = regionAt(world, 16, 1, 0);
        boolean into = false;
        for (int e = after.out.start(ground); e < after.out.end(ground); e++) {
            into |= after.out.other(e) == gap;
        }
        assertTrue(into, "an edge from the west ground into the gap");
    }

    // ---- a partial path to a goal sealed off: stopped where nothing nearer can be reached (doc 50 §5.12 G4c) ----

    /**
     * {@code query} taking a partial path, with the region graph and without it: both partial, the one with the graph
     * ending no farther from the goal. The nodes the last search of each expanded, and how far from the goal each ends.
     */
    private static double[] partialBothWays(NavTestWorld world, NavPathQuery query) {
        NavPathfinder.Result with = new NavPathfinder().find(world, query);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, query);
        assertEquals(NavPathfinder.Status.PARTIAL, without.status());
        assertEquals(without.status(), with.status());
        assertTrue(with.path().isPartial());
        double near = endDistance(with.path(), query);
        double far = endDistance(without.path(), query);
        assertTrue(near <= far + 1e-9, "no farther from the goal: " + near + " against " + far);
        return new double[] {with.path().explored(), without.path().explored(), near, far};
    }

    /** How far from the goal a path ends. */
    private static double endDistance(NavPath path, NavPathQuery query) {
        int last = path.size() - 1;
        double dx = path.x(last) - query.goalX();
        double dy = path.y(last) - query.goalY();
        double dz = path.z(last) - query.goalZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** The nodes a partial-path search expands before it asks whether its goal is sealed off: NavPathfinder's. */
    private static final int PROVE_AFTER = 512;

    @Test
    void aPartialPathToAGoalOnAPillarStopsAtItsFoot() {
        // four blocks high: no jumping onto it, the top sealed off. The search is at its foot well before it asks: told
        // nothing the body reaches is nearer, it stops there — the very path it ends on going through the whole field
        NavTestWorld world = new NavTestWorld().ground().fill(20, 1, 20, 21, 4, 21, STONE);
        NavPathQuery query = NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 20.5, 5.0, 20.5);
        double[] got = partialBothWays(world, query);
        assertEquals(PROVE_AFTER, got[0], "stopped as soon as it asked: " + got[0] + " nodes");
        assertTrue(got[1] > 4 * PROVE_AFTER, "the field gone through without: " + got[1]);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        assertTrue(
                samePoints(
                        new NavPathfinder().find(world, query).path(),
                        alone.find(world, query).path()),
                "the very path, point by point");
    }

    @Test
    void aPartialPathToAPointInTheAirNoCellIsNearStopsNoSooner() {
        // a body in a U of walls three high, open to the south; the goal five blocks over the ground north of the U's
        // bottom wall, a point nothing stands near enough to be at — a move with no navigable end asked. The goal's
        // side is
        // nothing: shown sealed, the body's side gone through whole from its own region, not from nothing (review G4c-1
        // H1 — from nothing, the bound was the radius, and the search stopped inside the U)
        NavTestWorld world = new NavTestWorld()
                .fill(-24, 0, -24, 40, 0, 40, STONE)
                .fill(-20, 1, 10, 20, 3, 10, STONE)
                .fill(-20, 1, -20, -20, 3, 10, STONE)
                .fill(20, 1, -20, 20, 3, 10, STONE);
        NavPathQuery query = NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 0.5, 6.0, 30.5)
                .withAcceptRadius(0.0)
                .withRequireNavigableEndLocation(false);
        double[] got = partialBothWays(world, query);
        assertEquals(5.0, got[2], 1e-9, "round the U, under the goal");
        assertEquals(got[3], got[2], 1e-9);
    }

    @Test
    void aNearestPlaceNotReachedInWhatIsLeftIsSearchedForAsEver() {
        // a pillar in the middle of rings of wall three high, each open on one side, the sides taking turns: the
        // nearest
        // place to the goal on top, beside the pillar, is hundreds of blocks of corridor in. With a budget of 1024, the
        // search for it has 512 left and does not get there — and the query is searched for again as it would have been
        // without the region graph: the same path, the same nodes
        NavTestWorld world = new NavTestWorld().ground().fill(16, 1, 16, 16, 4, 16, STONE);
        for (int d = 2; d <= 22; d += 2) {
            for (int i = -d; i <= d; i++) {
                world.fill(16 + i, 1, 16 - d, 16 + i, 3, 16 - d, STONE)
                        .fill(16 + i, 1, 16 + d, 16 + i, 3, 16 + d, STONE)
                        .fill(16 - d, 1, 16 + i, 16 - d, 3, 16 + i, STONE)
                        .fill(16 + d, 1, 16 + i, 16 + d, 3, 16 + i, STONE);
            }
            int gap = d / 2 % 2 == 0 ? 16 - d : 16 + d;
            world.fill(gap, 1, 16, gap, 3, 16, 0L);
        }
        NavQueryFilter small =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(1024).build();
        NavPathQuery query =
                NavPathQuery.of(WALKER, 40.5, 1.0, 16.5, 16.5, 5.0, 16.5).withFilter(small);
        NavPathfinder.Result with = new NavPathfinder().find(world, query);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, query);
        assertEquals(without.status(), with.status());
        assertTrue(samePoints(with.path(), without.path()), "the path the search alone finds");
        assertEquals(without.path().explored(), with.path().explored(), "searched for again, all of it");
        assertTrue(endDistance(with.path(), query) > 5.0, "short of the rings' middle in 1024 nodes");
    }

    @Test
    void aPartialPathToAGoalWalledInFarOffGoesStraightOutsideTheWall() {
        // a room thirteen a side, walls three high and nothing over it — the tops of the walls on the goal's side too,
        // a
        // body there dropping in — in the far corner of a field 128 a side: when the search asks, it is nowhere near.
        // Every place the body gets to known (the field), it goes for the nearest of them, outside the wall, at once
        NavTestWorld world = new NavTestWorld();
        world.minSx = -1;
        world.maxSx = 8;
        world.minSz = -1;
        world.maxSz = 8;
        world.fill(0, 0, 0, 127, 0, 127, STONE);
        world.fill(110, 1, 110, 122, 3, 110, STONE)
                .fill(110, 1, 122, 122, 3, 122, STONE)
                .fill(110, 1, 110, 110, 3, 122, STONE)
                .fill(122, 1, 110, 122, 3, 122, STONE);
        double[] got = partialBothWays(world, NavPathQuery.of(WALKER, 4.5, 1.0, 4.5, 116.5, 1.0, 116.5));
        assertTrue(got[0] < 1024, "straight outside the wall: " + got[0] + " nodes");
        assertEquals(7.0, got[2], 1e-9, "beside the wall, across it from the goal");
        assertTrue(got[1] >= 4096, "the search alone through all its nodes: " + got[1]);
        assertEquals(got[3], got[2], 1e-9, "and as near in the end");
    }

    @Test
    void aPartialPathToAGoalPastWaterItCannotCrossEndsOnTheNearestGroundItReaches() {
        // the pillar in a moat a body that cannot swim does not cross: the water nearer the goal than any ground it
        // reaches, and not on the goal's side — the nearest place it gets to is the moat's edge, as the search alone
        // has it
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(17, -2, 17, 24, -2, 24, STONE)
                .fill(17, -1, 17, 24, 0, 24, WATER)
                .fill(20, -1, 20, 21, 4, 21, STONE);
        double[] got = partialBothWays(
                world, NavPathQuery.of(WALKER.without(NavCapabilities.SWIM), 0.5, 1.0, 0.5, 20.5, 5.0, 20.5));
        assertEquals(got[3], got[2], 1e-9);
    }

    // ---- random worlds: never out of reach where the search reaches ----

    @Test
    void neverSaysOutOfReachWhatTheSearchReaches() {
        Random random = new Random(0x5EED_6A4L);
        int proven = 0;
        int reached = 0;
        int partials = 0;
        int sealedSkipped = 0;
        int stoppedEarly = 0;
        int wentNearest = 0;
        int crossings = 0;
        // ⚠️ one search for every partial path with the region graph, as a worker's thread keeps one: what one query
        // leaves set must not change the next
        NavPathfinder shared = new NavPathfinder();
        int coarse = 0;
        int deep = 0;
        int cutShort = 0;
        int[] kinds = new int[7];
        double[] worst = new double[1];
        for (int round = 0; round < 200; round++) {
            NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
            NavTestWorld world = randomWorld(random, interner);
            if (round % 4 == 0) {
                // the world's floor and top round the ground, and known far enough every way that the fourth and fifth
                // levels are whole over it — but for a half nobody has built
                world.worldMinSy = -2;
                world.worldMaxSy = 3;
                world.maxSx = world.maxSx == 3 ? 15 : world.maxSx;
                world.maxSz = world.maxSz == 3 ? 15 : world.maxSz;
            }
            LongArrayList cells = cellsOf(world);
            if (cells.size() < 2) {
                continue;
            }
            if (round % 2 == 0) {
                // the coarser levels too (doc 50 §5.12): asked first, so a goal they show out of reach must be
                world.remakeHierarchy();
            }
            for (int q = 0; q < 24; q++) {
                if (round % 4 == 2 && q % 6 == 5) {
                    // a block changed: only the sections round it built again, and the cells over them made again a
                    // few at a time, the rest of the hierarchy kept — as a level's navigation does
                    int x = 16 + random.nextInt(32);
                    int z = 16 + random.nextInt(32);
                    int top = topOf(world, x, z);
                    world.change(x, top + random.nextInt(3) - 1, z, random.nextBoolean() ? STONE : 0L);
                    while (!world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MIN_VALUE)) {
                        cutShort++;
                    }
                }
                long from = cells.getLong(random.nextInt(cells.size()));
                long to = cells.getLong(random.nextInt(cells.size()));
                if (world.hierarchy != null) {
                    int levels = Math.min(levelAt(world, from), levelAt(world, to));
                    coarse += levels >= 2 ? 1 : 0;
                    deep += levels >= 4 ? 1 : 0;
                }
                NavAgent agent = AGENTS.get(random.nextInt(AGENTS.size()));
                NavQueryFilter filter = FILTERS.get(random.nextInt(FILTERS.size()));
                double accept = new double[] {0.5, 0.5, 1.0, 2.0, 3.5}[random.nextInt(5)];
                NavPathQuery query = query(
                                agent, filter, x(from) + 0.5, y(from), z(from) + 0.5, x(to) + 0.5, y(to), z(to) + 0.5)
                        .withAcceptRadius(accept);
                crossings += (int) Math.floor(y(from)) >> 4 != (int) Math.floor(y(to)) >> 4 ? 1 : 0;
                if (q % 4 == 3) {
                    // taking a partial path: the same search either way, but for the second one through ground not
                    // built yet — which a goal the region graph shows sealed off is not searched for again with
                    partials++;
                    int same = samePartialPath(shared, world, query.withAllowPartialPaths(true), round, q, worst);
                    sealedSkipped += same < 0 ? 1 : 0;
                    stoppedEarly += same == 1 ? 1 : 0;
                    wentNearest += same == 2 ? 1 : 0;
                    kinds[Math.max(0, same)]++;
                    continue;
                }
                boolean truth = truth(world, query);
                NavPathfinder.TestResult asked = new NavPathfinder()
                        .test(
                                world,
                                query.withFilter(filter.toBuilder()
                                        .maxSearchNodes(1 << 22)
                                        .build()),
                                NavPathfindingMode.REGULAR);
                assertEquals(truth, asked.exists(), "round " + round + " query " + q + ": " + describe(query));
                if (truth) {
                    reached++;
                } else if (asked.visited() == 0) {
                    proven++;
                }
            }
        }
        assertTrue(proven > 100, "the region graph said out of reach at once " + proven + " times");
        // the corridor (doc 50 §5.12 G4c-2): another way now and then, never one lost — measured 24 other ways, the
        // dearest 1.30 times the cheapest, none got to only by one of the two, none ending farther off
        String corridor = "another way through the corridor " + kinds[3] + " times, the dearest " + worst[0]
                + " times the cheapest; got to only with it " + kinds[4] + ", only without it " + kinds[6]
                + "; partial and farther off " + kinds[5];
        assertTrue(kinds[3] > 10, corridor);
        assertTrue(worst[0] < 1.5, corridor);
        assertEquals(0, kinds[6], corridor);
        assertTrue(reached > 300, "reached " + reached + " times");
        assertTrue(crossings > 200, "between sections one over another " + crossings + " times");
        assertTrue(
                partials > 1000,
                "partial paths compared " + partials + " times, " + sealedSkipped
                        + " with the goal sealed off and not searched for again");
        assertTrue(
                stoppedEarly + wentNearest > 20,
                "a partial path to a goal sealed off got with fewer nodes: the same" + " one stopped early "
                        + stoppedEarly + " times, the nearest place gone for " + wentNearest + " times");
        // ⚠️ the coarse levels asked, not only made: both ends under whole cells of them — a level that is never whole
        // would leave every query to the first level, and this test green
        assertTrue(coarse > 1000, "both ends under whole cells of the second level or above " + coarse + " times");
        assertTrue(deep > 300, "of the fourth or fifth " + deep + " times");
        assertTrue(cutShort > 500, "a rebuild cut short and gone on with " + cutShort + " times");
    }

    /** The coarsest level the section of {@code cell} is under whole cells of, as a proof asks. */
    private static int levelAt(NavTestWorld world, long cell) {
        NavSection section = world.section(x(cell) >> 4, (int) Math.floor(y(cell)) >> 4, z(cell) >> 4);
        return section == null ? 1 : NavCoarseSearch.levelOf(world.hierarchy, section, true);
    }

    /**
     * Whether {@code query}, taking a partial path, finds the same with the region graph as without it, point by point —
     * 0, or 1 found expanding fewer nodes, stopped where nothing nearer the goal could be reached (doc 50 §5.12 G4c).
     * The differences allowed: the second search through ground not built yet left out for a goal sealed off — the
     * path without the graph goes on into that ground and the one with it does not (−1); a goal sealed off in ground
     * all known, the nearest place the body gets to gone for at once — ending as near the goal or nearer than the
     * search alone got within its budget (2); and a search gone past the nodes it asks the graph after, narrowed to the
     * corridor (G4c-2) — another whole way, its dearness to the cheapest put in {@code worst} (3), a whole way where the
     * search alone ran out (4), a partial path ending farther off (5), none where the search alone got there (6).
     */
    private static int samePartialPath(
            NavPathfinder shared, NavTestWorld world, NavPathQuery query, int round, int q, double[] worst) {
        NavPathfinder.Result with = shared.find(world, query);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, query);
        boolean same = with.status() == without.status()
                && (with.path() == null) == (without.path() == null)
                && (with.path() == null
                        || samePoints(with.path(), without.path())
                                && with.path().isFrontier() == without.path().isFrontier());
        if (same) {
            return with.path() != null
                            && with.path().explored() < without.path().explored()
                    ? 1
                    : 0;
        }
        String what = "round " + round + " query " + q + ": " + describe(query) + " — with the graph " + with.status()
                + ", without " + without.status();
        if (without.path() != null
                && without.path().isFrontier()
                && (with.path() == null || !with.path().isFrontier())) {
            assertEquals(NavPathfinder.Status.PARTIAL, with.status(), what);
            return -1;
        }
        if (with.status() == NavPathfinder.Status.SUCCESS) {
            assertTrue(with.path() != null && !with.path().isPartial(), what);
            if (without.status() != NavPathfinder.Status.SUCCESS) {
                // the corridor's way: got there in nodes the search alone spent going round elsewhere
                return 4;
            }
            // ⚠️ the very same search up to where it asks the region graph: another way only past it
            assertTrue(
                    without.path().explored() > PROVE_AFTER,
                    what + ": another way after " + without.path().explored() + " nodes");
            worst[0] = Math.max(worst[0], with.path().cost() / without.path().cost());
            return 3;
        }
        assertEquals(NavPathfinder.Status.PARTIAL, with.status(), what);
        if (without.status() == NavPathfinder.Status.SUCCESS) {
            return 6;
        }
        assertEquals(NavPathfinder.Status.PARTIAL, without.status(), what);
        assertTrue(with.path() != null && with.path().isPartial(), what);
        return endDistance(with.path(), query) <= endDistance(without.path(), query) + 1e-9 ? 2 : 5;
    }

    static boolean samePoints(NavPath a, NavPath b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.x(i) != b.x(i) || a.y(i) != b.y(i) || a.z(i) != b.z(i)) {
                return false;
            }
        }
        return true;
    }

    private static String describe(NavPathQuery query) {
        return String.format(
                Locale.ROOT,
                "%s from %.1f %.1f %.1f to %.1f %.1f %.1f within %.1f",
                query.agent(),
                query.startX(),
                query.startY(),
                query.startZ(),
                query.goalX(),
                query.goalY(),
                query.goalZ(),
                query.acceptRadius());
    }

    private static final List<NavAgent> AGENTS = List.of(
            WALKER,
            PLAIN,
            WALKER.without(NavCapabilities.OPEN_DOORS),
            WALKER.without(NavCapabilities.SWIM),
            WALKER.without(NavCapabilities.CLIMB),
            WALKER.without(NavCapabilities.OPEN_GATES),
            PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.WALK_UNDERWATER),
            WALKER.withSize(0.6f, 0.9f),
            WALKER.withSize(0.9f, 2.6f),
            WALKER.withSize(0.95f, 1.9f),
            WALKER.withReach(9, 40, 96),
            WALKER.withReach(16, 19, 48),
            WALKER.withReach(4, 0, 16),
            WALKER.withSwimExit(NavAgent.NO_SWIM_EXIT),
            // at what NavRegionSearch.eligible lets in: the loose model's windows end here
            WALKER.withReach(32, 64, 255).withSwimExit(64),
            WALKER.withReach(32, 0, 255),
            WALKER.withReach(0, 0, 0).withSwimExit(0),
            WALKER.withReach(9, 64, 48)
                    .withCapabilities(
                            NavCapabilities.SWIM,
                            NavCapabilities.WALK_UNDERWATER,
                            NavCapabilities.CLIMB,
                            NavCapabilities.PASS_DOORS));

    private static final List<NavQueryFilter> FILTERS = List.of(
            NavQueryFilter.defaults(),
            NavQueryFilter.defaults(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DROP).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.JUMP).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.WATER_BORDER).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DOORWAY).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.SWIM).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.CLIMB).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.UNDERWATER).build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DOOR).build(),
            NavQueryFilter.defaults().toBuilder()
                    .cost(NavAreas.LAVA, 1f)
                    .cost(NavAreas.DAMAGE_OTHER, 2f)
                    .build(),
            NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DEFAULT).build());

    /**
     * Ground over x, z 0..31 — hills and holes either side of y = 16, so a good part of every step goes from one section
     * into the one over or under it — and everything the search treats as its own case scattered on it. A quarter of the
     * time, part of it nobody has built.
     */
    private static NavTestWorld randomWorld(Random random, NavEntryProfiles.Interner interner) {
        NavTestWorld world = new NavTestWorld();
        world.profiles = stairs(interner);
        // the ground over x, z 16..47: across the cells of 32 of the region graph's second level, all four of them one
        // cell of its third; known a section beyond it every way, what is off the ground known to be empty
        world.minSx = 0;
        world.maxSx = 3;
        world.minSz = 0;
        world.maxSz = 3;
        if (random.nextInt(4) == 0) {
            // ground nobody has built: the far half east, or south
            if (random.nextBoolean()) {
                world.maxSx = 1;
            } else {
                world.maxSz = 1;
            }
        }
        int[][] height = new int[32][32];
        for (int[] row : height) {
            Arrays.fill(row, 13);
        }
        for (int i = random.nextInt(10); i >= 0; i--) {
            int x0 = random.nextInt(32);
            int z0 = random.nextInt(32);
            int w = 1 + random.nextInt(12);
            int d = 1 + random.nextInt(12);
            int by = random.nextInt(11) - 4;
            for (int x = x0; x < Math.min(32, x0 + w); x++) {
                for (int z = z0; z < Math.min(32, z0 + d); z++) {
                    height[x][z] = Math.max(4, Math.min(22, height[x][z] + by));
                }
            }
        }
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                for (int y = 0; y <= height[x][z]; y++) {
                    world.blocks.put(shifted(x, y, z), STONE);
                }
            }
        }
        // walls, a few blocks high, now and then round a room
        for (int i = random.nextInt(4); i > 0; i--) {
            int x0 = random.nextInt(28);
            int z0 = random.nextInt(28);
            int w = 3 + random.nextInt(8);
            int d = 3 + random.nextInt(8);
            int tall = 2 + random.nextInt(3);
            for (int x = x0; x < Math.min(32, x0 + w); x++) {
                for (int z = z0; z < Math.min(32, z0 + d); z++) {
                    boolean edge = x == x0 || z == z0 || x == Math.min(31, x0 + w - 1) || z == Math.min(31, z0 + d - 1);
                    if (edge) {
                        for (int y = 1; y <= tall; y++) {
                            world.blocks.put(shifted(x, height[x][z] + y, z), STONE);
                        }
                    }
                }
            }
        }
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                int top = topOf(world, SHIFT + x, SHIFT + z);
                int roll = random.nextInt(100);
                int facing = random.nextInt(4);
                if (roll < 6) {
                    world.blocks.put(shifted(x, top + 1, z), SLAB);
                } else if (roll < 10) {
                    int[] sides = {
                        NavEntryProfiles.NORTH, NavEntryProfiles.SOUTH, NavEntryProfiles.WEST, NavEntryProfiles.EAST
                    };
                    world.blocks.put(shifted(x, top + 1, z), stair(interner, sides[facing]));
                } else if (roll < 12) {
                    world.blocks.put(shifted(x, top + 1, z), CARPET);
                } else if (roll < 15) {
                    world.blocks.put(shifted(x, top + 1, z), FENCE);
                } else if (roll < 17) {
                    int up = 1 + random.nextInt(4);
                    for (int y = 1; y <= up; y++) {
                        world.blocks.put(shifted(x, top + y, z), LADDER);
                    }
                } else if (roll < 18) {
                    // a ladder that faces a way, an open trapdoor of its facing over it: a hatch climbed through
                    int up = 1 + random.nextInt(3);
                    for (int y = 1; y <= up; y++) {
                        world.blocks.put(shifted(x, top + y, z), facedLadder(facing));
                    }
                    world.blocks.put(shifted(x, top + up + 1, z), openTrapdoor(facing));
                } else if (roll < 19) {
                    int up = 1 + random.nextInt(4);
                    for (int y = 1; y <= up; y++) {
                        world.blocks.put(shifted(x, top + y, z), SCAFFOLDING);
                    }
                } else if (roll < 20) {
                    // vines hanging off nothing, a block or two up
                    world.blocks.put(shifted(x, top + 2 + random.nextInt(2), z), VINE);
                } else if (roll < 25 && top >= 6) {
                    // a pond two to four deep, its bottom stone
                    int deep = 2 + random.nextInt(3);
                    for (int y = 0; y < deep; y++) {
                        world.blocks.put(shifted(x, top - y, z), WATER);
                    }
                } else if (roll < 27) {
                    world.blocks.put(shifted(x, top, z), LAVA);
                } else if (roll < 28) {
                    world.blocks.put(shifted(x, top + 1, z), FIRE);
                } else if (roll < 29) {
                    world.blocks.put(shifted(x, top + 1 + random.nextInt(2), z), POWDER_SNOW);
                } else if (roll < 30) {
                    world.blocks.put(shifted(x, top + 1, z), HONEY);
                } else if (roll < 33) {
                    boolean open = random.nextBoolean();
                    boolean hand = random.nextInt(4) != 0;
                    world.blocks.put(shifted(x, top + 1, z), door(facing, open, hand));
                    world.blocks.put(shifted(x, top + 2, z), door(facing, open, hand) | NavBlockInfo.UPPER);
                } else if (roll < 36) {
                    world.blocks.put(
                            shifted(x, top + 1, z), gate(facing, random.nextBoolean(), random.nextInt(4) != 0));
                } else if (roll < 38) {
                    world.blocks.put(
                            shifted(x, top + 2, z),
                            NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f));
                } else if (roll < 40) {
                    world.blocks.put(shifted(x, top + 1, z), NavTestWorld.CACTUS);
                } else if (roll < 43) {
                    world.blocks.put(shifted(x, top + 2, z), TOP_SLAB);
                } else if (roll < 45) {
                    world.blocks.put(shifted(x, top + 2 + random.nextInt(2), z), STONE);
                }
            }
        }
        world.built.clear();
        world.version++;
        return world;
    }

    private static final long SCAFFOLDING = NavBlockInfo.of(NavBlockInfo.SCAFFOLDING, 16, 0) | NavBlockInfo.COLLIDES;
    private static final long VINE = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 0, 0);
    private static final long FIRE =
            NavBlockInfo.withDanger(NavBlockInfo.of(NavBlockInfo.BURNING, 0, 0), NavBlockInfo.DANGER_FIRE);
    private static final long POWDER_SNOW = NavBlockInfo.of(NavBlockInfo.POWDER_SNOW, 0, 0);
    private static final long HONEY =
            NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.HONEY, 15, 0) | NavBlockInfo.COLLIDES, 0.4f);

    /** A ladder against a wall on side {@code facing}'s far side, as the block table has one. */
    private static long facedLadder(int facing) {
        return NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.LADDER, facing);
    }

    private static long openTrapdoor(int facing) {
        return NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.TRAPDOOR, 16, 0)
                        | NavBlockInfo.COLLIDES
                        | NavBlockInfo.OPEN
                        | NavBlockInfo.BY_HAND,
                facing);
    }

    private static int topOf(NavTestWorld world, int x, int z) {
        int top = 0;
        for (int y = 0; y < 32; y++) {
            if (world.info(x, y, z) != 0L) {
                top = y;
            }
        }
        return top;
    }

    /** {@code NavTestWorld}'s own packing, for filling its map directly. */
    private static long packed(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }

    /** Where a random world's ground begins, x and z. */
    private static final int SHIFT = 16;

    /** {@link #packed} of a random world's (x, y, z), x and z from where its ground begins. */
    private static long shifted(int x, int y, int z) {
        return packed(SHIFT + x, y, SHIFT + z);
    }

    /** Every cell of every known section, as x | y | z packed. */
    private static LongArrayList cellsOf(NavTestWorld world) {
        LongArrayList found = new LongArrayList();
        for (int sx = world.minSx; sx <= world.maxSx; sx++) {
            for (int sz = world.minSz; sz <= world.maxSz; sz++) {
                for (int sy = -1; sy <= 1; sy++) {
                    NavSection section = world.section(sx, sy, sz);
                    for (int i = 0; i < section.size(); i++) {
                        long cell = section.cell(i);
                        int x = (sx << 4) + NavCell.x(cell);
                        int y16 = ((sy << 4) + NavCell.y(cell)) * 16 + NavCell.floor(cell);
                        int z = (sz << 4) + NavCell.z(cell);
                        found.add(((long) (x + 1024) << 40) | ((long) (y16 + 1_000_000) << 16) | (z + 1024));
                    }
                }
            }
        }
        return found;
    }

    private static int x(long cell) {
        return (int) (cell >>> 40) - 1024;
    }

    private static double y(long cell) {
        return ((int) (cell >>> 16 & 0xFFFFFF) - 1_000_000) / 16.0;
    }

    private static int z(long cell) {
        return (int) (cell & 0xFFFF) - 1024;
    }

    // ---- stairs ----

    private static final int[] STAIR = new int[4];

    /** The four stair profiles, facing each way, interned into the table the world reads. */
    private static NavEntryProfiles stairs(NavEntryProfiles.Interner interner) {
        for (int side = 0; side < 4; side++) {
            int[] tops = new int[256];
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    boolean high =
                            switch (side) {
                                case NavEntryProfiles.NORTH ->
                                    z < 8; // high half at the north: walked up from the south
                                case NavEntryProfiles.SOUTH -> z >= 8;
                                case NavEntryProfiles.WEST -> x < 8;
                                default -> x >= 8;
                            };
                    tops[z * 16 + x] = high ? 16 : 8;
                }
            }
            STAIR[side] = interner.intern(NavEntryProfiles.profileOf(tops));
        }
        return interner.build();
    }

    /** A stair whose high half is on side {@code high} — walked up from the opposite side. */
    private static long stair(NavEntryProfiles.Interner interner, int high) {
        return NavBlockInfo.withProfile(
                NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES, STAIR[high]);
    }
}
