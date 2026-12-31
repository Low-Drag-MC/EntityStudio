package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * The coarser levels of the region graph (doc 50 §5.12): what a cell's groups join, what keeps them apart, when a cell
 * is out of date, and that a coarse level shows out of reach what the first level's budget cannot — and nothing the
 * cell-by-cell search reaches.
 */
class NavRegionHierarchyTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final long WATER = NavTestWorld.WATER;
    private static final long LADDER = NavTestWorld.LADDER;
    /**
     * A rail at the feet: ground of its own area, a region apart at the first level from the ground round it, which
     * keeps to one area — and joined with it at the coarser ones, the default body walking both.
     */
    private static final long RAIL = NavBlockInfo.of(NavBlockInfo.RAIL, 0, 0);

    private static final NavAgent WALKER = NavAgent.HUMANOID;
    private static final NavAgent NON_SWIMMER = NavAgent.HUMANOID.without(NavCapabilities.SWIM);

    private static NavPathQuery query(
            NavAgent agent, double sx, double sy, double sz, double gx, double gy, double gz) {
        return NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz).withAllowPartialPaths(false);
    }

    private static boolean truth(NavTestWorld world, NavPathQuery query) {
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavRegionHierarchy kept = world.hierarchy;
        world.hierarchy = null;
        try {
            return alone.test(
                            world,
                            query.withFilter(query.filter().toBuilder()
                                    .maxSearchNodes(1 << 22)
                                    .build()),
                            NavPathfindingMode.REGULAR)
                    .exists();
        } finally {
            world.hierarchy = kept;
        }
    }

    private static int groupsAt(NavTestWorld world, int level, int x, int y, int z) {
        NavRegionCell cell = world.hierarchy.cell(level, x, y, z);
        assertNotNull(cell, "a cell at level " + level + " " + x + " " + y + " " + z);
        return cell.count();
    }

    @Test
    void flatGroundIsOneGroupAtEveryLevelItFills() {
        NavTestWorld world = new NavTestWorld().ground().remakeHierarchy();
        assertEquals(1, groupsAt(world, 2, 0, 0, 0), "four sections of ground, one group");
        assertEquals(1, groupsAt(world, 3, 0, 0, 0), "and sixteen");
        assertTrue(world.hierarchy.cell(3, 0, 0, 0).isComplete());
        NavRegionCell four = world.hierarchy.cell(4, 0, 0, 0);
        assertNotNull(four);
        assertFalse(four.isComplete(), "a cell over sections nobody knows is not complete");
    }

    @Test
    void terracesTheDefaultBodyJumpsAreOneRegionAndOneGroup() {
        // ground rising a block every four along x: the terraces of a quarter one region at the first level — grouped
        // for the default body, which jumps up and drops down every one (doc 50 §5.16) — and one group at level 2
        NavTestWorld world = new NavTestWorld().ground();
        for (int step = 1; step < 8; step++) {
            world.fill(step * 4, 1, -8, 40, step, 40, STONE);
        }
        world.remakeHierarchy();
        assertEquals(4, world.section(0, 0, 0).regions().count(), "a region a quarter, terraces and all");
        assertEquals(1, groupsAt(world, 2, 0, 0, 0), "and one group");
        // a body that cannot jump, up a terrace in its own quarter: the region claims more for it than it walks, and
        // shows it nothing out of reach — it is searched for cell by cell. (Into the next quarter it is shown at once:
        // the edge there is up a terrace's step)
        NavAgent plain = WALKER.withReach(9, 0, 48).withCapabilities(NavCapabilities.PASS_DOORS);
        NavPathQuery upTerrace = query(plain, 0.5, 1.0, 0.5, 5.5, 2.0, 0.5);
        NavPathfinder.TestResult up = new NavPathfinder().test(world, upTerrace, NavPathfindingMode.REGULAR);
        assertFalse(up.exists());
        assertTrue(up.visited() > 0, "searched cell by cell");
        assertFalse(truth(world, upTerrace));
        NavPathQuery nextQuarter = query(plain, 0.5, 1.0, 0.5, 9.5, 3.0, 0.5);
        assertFalse(truth(world, nextQuarter));
        assertEquals(
                0,
                new NavPathfinder()
                        .test(world, nextQuarter, NavPathfindingMode.REGULAR)
                        .visited());
        // and its hierarchical test is the regular one, as Unreal's falls back for what its clusters are not made for:
        // the region would have the terraces one
        assertFalse(NavRegionHierarchy.walksAsReference(plain));
        assertFalse(NavRegionBuilder.groupedFor(plain, -1L));
        assertFalse(
                new NavPathfinder()
                        .test(world, upTerrace, NavPathfindingMode.HIERARCHICAL)
                        .exists(),
                "the terraces apart for a body that cannot jump");
        assertTrue(
                NavRegionHierarchy.walksAsReference(NON_SWIMMER), "a body that cannot swim walks as the default one");
        NavPathfinder.TestResult walked = new NavPathfinder()
                .test(world, query(WALKER, 0.5, 1.0, 0.5, 30.5, 8.0, 0.5), NavPathfindingMode.HIERARCHICAL);
        assertTrue(walked.exists());
        assertEquals(1, walked.visited(), "one group of a coarse level for the default body: " + walked);
    }

    @Test
    void deepWaterKeepsTheBanksApart() {
        NavTestWorld world = river(new NavTestWorld().ground()).remakeHierarchy();
        NavSection west = world.section(0, 0, 0);
        NavSection east = world.section(1, 0, 0);
        int westBank = groupOf(world, west, 2, 1, 2);
        int eastBank = groupOf(world, east, 28, 1, 2);
        assertNotEquals(westBank, eastBank, "the banks are groups apart at level 2");
    }

    /** A channel x 14..18 across the whole ground, two blocks of water, its floor at y = −2. */
    private static NavTestWorld river(NavTestWorld world) {
        return world.fill(14, -1, -8, 18, 0, 40, WATER).fill(14, -2, -8, 18, -2, 40, STONE);
    }

    /** The group at level 2 the cell at (x, y, z) is in. */
    private static int groupOf(NavTestWorld world, NavSection section, int x, int y, int z) {
        int cell = section.find(x & 15, y & 15, z & 15);
        assertTrue(cell >= 0);
        long[] stamp = {0L};
        int[] groups = NavCoarseSearch.groupsOf(world.hierarchy, section, 2, stamp);
        assertNotNull(groups);
        return groups[section.regions().region(cell)];
    }

    @Test
    void aCoarseLevelShowsOutOfReachWhatTheFirstLevelsBudgetCannot() {
        // both banks of the river patched: a rail on every other two by two, hundreds of regions a side — far past the
        // first level's 128 a side — but one group a cell at level 2, the default body walking both
        NavTestWorld world = river(new NavTestWorld().ground());
        for (int x = -8; x <= 40; x += 2) {
            for (int z = -8; z <= 40; z += 2) {
                if ((x + z) / 2 % 2 == 0 && (x < 13 || x > 19)) {
                    world.fill(x, 1, z, x + 1, 1, z + 1, RAIL);
                }
            }
        }
        NavPathQuery across = query(NON_SWIMMER, 2.5, 1.0, 1.5, 30.5, 1.0, 1.5);
        assertFalse(truth(world, across), "a body that cannot swim does not cross");
        NavPathfinder.TestResult firstLevel = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(firstLevel.exists());
        assertTrue(firstLevel.visited() > 0, "the first level alone runs out of budget: searched cell by cell");
        world.remakeHierarchy();
        NavPathfinder.TestResult coarse = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(coarse.exists());
        assertEquals(0, coarse.visited(), "level 2 shows it at once");
        // and a swimmer does cross
        assertTrue(new NavPathfinder()
                .test(world, query(WALKER, 2.5, 1.0, 1.5, 30.5, 1.0, 1.5), NavPathfindingMode.REGULAR)
                .exists());
    }

    @Test
    void aCellMadeOfOldSectionsIsNotUsedUntilMadeAgain() {
        NavTestWorld world = river(new NavTestWorld().ground()).remakeHierarchy();
        NavSection before = world.section(0, 0, 0);
        assertTrue(NavCoarseSearch.levelOf(world.hierarchy, before, false) >= 2);
        // the river bridged: every section built again, the hierarchy not told
        NavRegionHierarchy kept = world.hierarchy;
        world.fill(14, 1, 0, 18, 1, 0, STONE);
        world.hierarchy = kept;
        NavSection after = world.section(0, 0, 0);
        assertNotEquals(before, after);
        assertEquals(
                1, NavCoarseSearch.levelOf(world.hierarchy, after, false), "the cell over it names the old section");
        NavPathQuery across = query(NON_SWIMMER, 2.5, 1.0, 1.5, 30.5, 1.0, 1.5);
        assertTrue(
                new NavPathfinder()
                        .test(world, across, NavPathfindingMode.REGULAR)
                        .exists(),
                "over the bridge — the old cell, which shows the banks apart, is not asked");
        // told, and made again: used again, and right
        for (int sx = world.minSx; sx <= world.maxSx; sx++) {
            for (int sz = world.minSz; sz <= world.maxSz; sz++) {
                for (int sy = -2; sy <= 3; sy++) {
                    world.hierarchy.changed(sx, sy, sz);
                }
            }
        }
        assertNull(world.hierarchy.cell(2, 0, 0, 0), "out of date until made again");
        world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertTrue(NavCoarseSearch.levelOf(world.hierarchy, world.section(0, 0, 0), false) >= 2);
        assertTrue(new NavPathfinder()
                .test(world, across, NavPathfindingMode.REGULAR)
                .exists());
        int westBank = groupOf(world, world.section(0, 0, 0), 2, 1, 2);
        int eastBank = groupOf(world, world.section(1, 0, 0), 28, 1, 2);
        assertEquals(westBank, eastBank, "one group now, the bridge between");
    }

    @Test
    void anIslandOfPatchedGroundAndABridgeToIt() {
        // the GameTest's island, smaller: a lake ring three deep round an island, shore and island both patched — a
        // rail on every other two by two, hundreds of regions a side, so the first level shows nothing — and a bridge
        // built across later
        NavTestWorld world = new NavTestWorld();
        patchedIsland(world, -8, 56, 4, 44, 10, 38, -3, 0);
        NavPathQuery across = query(NON_SWIMMER, 0.5, 1.0, 27.5, 24.5, 1.0, 26.5);
        assertFalse(truth(world, across), "walled off by the lake");
        NavPathfinder.TestResult firstLevel = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(firstLevel.exists());
        assertTrue(firstLevel.visited() > 0, "the first level alone shows nothing: searched cell by cell");
        world.remakeHierarchy();
        NavPathfinder.TestResult coarse = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(coarse.exists());
        assertEquals(0, coarse.visited(), "a coarse level shows it at once");
        NavPathfinder.TestResult hierarchical =
                new NavPathfinder().test(world, across, NavPathfindingMode.HIERARCHICAL);
        assertFalse(hierarchical.exists());
        assertTrue(
                hierarchical.visited() <= 16, "the hierarchical test by a coarse level, a few groups: " + hierarchical);
        // the bridge, level with the shore and the island
        world.fill(4, 0, 25, 9, 0, 25, STONE);
        world.remakeHierarchy();
        assertTrue(truth(world, across), "over the bridge, cell by cell");
        NavPathfinder.TestResult over = new NavPathfinder()
                .test(
                        world,
                        across.withFilter(across.filter().toBuilder()
                                .maxSearchNodes(1 << 16)
                                .build()),
                        NavPathfindingMode.REGULAR);
        assertTrue(over.exists(), "and with the region graph: " + over);
        hierarchical = new NavPathfinder().test(world, across, NavPathfindingMode.HIERARCHICAL);
        assertTrue(hierarchical.exists());
        assertTrue(hierarchical.visited() <= 16, "at a coarse level: " + hierarchical);
    }

    @Test
    void aPartialPathToTheIslandEndsOnTheShoreNearestItAtOnce() {
        // NavigationRegionGameTest's island: a field 127 a side on the floor of the world, built round it a section and
        // no further, and nothing past that. A body that cannot swim, taking a partial path: the island is sealed off
        // at the third level, and the body's side gone through whole there — the edge of what is built a step past the
        // field's, the third level's cell beside it half unknown but the half next to the field built (a coarse cell
        // missing a child's part is looked into, not taken unknown whole). The search stops where it has already been,
        // on the shore nearest the island, as soon as it asks
        NavTestWorld world = new NavTestWorld();
        world.minSx = -1;
        world.maxSx = 8;
        world.minSz = -1;
        world.maxSz = 8;
        world.worldMinSy = 0;
        patchedIsland(world, 0, 126, 36, 90, 44, 82, 0, 4);
        world.remakeHierarchy();
        assertEquals(3, NavCoarseSearch.levelOf(world.hierarchy, world.section(1, 0, 3), true));
        NavPathQuery partial = NavPathQuery.of(NON_SWIMMER, 20.5, 5.0, 63.5, 61.5, 5.0, 62.5);
        NavPathfinder.Result with = new NavPathfinder().find(world, partial);
        NavPathfinder alone = new NavPathfinder();
        alone.setRegionGraph(false);
        NavPathfinder.Result without = alone.find(world, partial);
        assertEquals(NavPathfinder.Status.PARTIAL, with.status());
        assertTrue(with.path().explored() <= 1024, "at once: " + with.path().explored() + " nodes");
        assertEquals(4096, without.path().explored(), "the search alone through all its nodes");
        assertEquals(endOf(without.path()), endOf(with.path()), "on the same shore cell");
    }

    private static String endOf(NavPath path) {
        int last = path.size() - 1;
        return path.x(last) + " " + path.y(last) + " " + path.z(last);
    }

    /**
     * Ground over x, z {@code from..to}, its top at {@code top}, from {@code bottom}: a lake ring three deep over
     * {@code lakeFrom..lakeTo} round an island over {@code islandFrom..islandTo}, and a rail on every other two by two
     * of the ground — the regions of the first level far past its budget, both sides.
     */
    private static void patchedIsland(
            NavTestWorld world,
            int from,
            int to,
            int lakeFrom,
            int lakeTo,
            int islandFrom,
            int islandTo,
            int bottom,
            int top) {
        for (int x = from; x <= to; x++) {
            for (int z = from; z <= to; z++) {
                boolean lake = x >= lakeFrom
                        && x <= lakeTo
                        && z >= lakeFrom
                        && z <= lakeTo
                        && !(x >= islandFrom && x <= islandTo && z >= islandFrom && z <= islandTo);
                for (int y = bottom; y <= top; y++) {
                    world.blocks.put(packed(x, y, z), lake && y >= top - 2 ? WATER : STONE);
                }
                if (!lake && (Math.floorDiv(x, 2) + Math.floorDiv(z, 2)) % 2 == 0) {
                    world.blocks.put(packed(x, top + 1, z), RAIL);
                }
            }
        }
        world.built.clear();
        world.version++;
    }

    @Test
    void aCoarseLevelShowsOutOfReachOnTheFloorOfTheWorld() {
        // the island on the world's floor: the sections below the ground are outside the world — known to hold nothing
        // at every level, not ground nobody knows, or no group near the floor would ever show anything
        NavTestWorld world = new NavTestWorld();
        world.worldMinSy = -2;
        patchedIsland(world, -8, 56, 4, 44, 10, 38, -32, -29);
        NavPathQuery across = query(NON_SWIMMER, 0.5, -28.0, 27.5, 24.5, -28.0, 26.5);
        assertFalse(truth(world, across));
        assertTrue(
                new NavPathfinder()
                                .test(world, across, NavPathfindingMode.REGULAR)
                                .visited()
                        > 0,
                "the first level alone shows nothing");
        world.remakeHierarchy();
        assertTrue(
                NavCoarseSearch.levelOf(world.hierarchy, world.section(0, -2, 1), true) >= 3,
                "whole cells up to the third level, the floor of the world under them");
        NavPathfinder.TestResult coarse = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(coarse.exists());
        assertEquals(0, coarse.visited(), "shown at once");
        // and at the second level, whose cells' groups step down into one wholly below the floor
        NavCoarseSearch two = new NavCoarseSearch();
        two.begin(world, 2, NON_SWIMMER, allowed(NON_SWIMMER), Long.MIN_VALUE, 2);
        NavSection start = world.section(0, -2, 1);
        NavSection goal = world.section(1, -2, 1);
        assertTrue(two.from(start, start.find(0, 4, 11), 0.5, -28.0, 27.5));
        two.toward(24.5, -28.0, 26.5);
        assertTrue(two.goal(goal, goal.find(8, 4, 10)));
        assertEquals(NavRegionSearch.Reach.UNREACHABLE, two.prove(128), "the cell below the floor holds nothing");
        two.finish();
    }

    /** The areas the default filter lets {@code agent} onto, a bit per area, as the search works them out. */
    private static long allowed(NavAgent agent) {
        long allowed = 0L;
        for (int area = 0; area < NavAreas.count(); area++) {
            if (NavQueryFilter.defaults().costFor(agent, area) >= 0f) {
                allowed |= 1L << area;
            }
        }
        return allowed;
    }

    @Test
    void aQuestionWhoseCellIsMadeAgainBetweenItsEndsIsNotAsked() {
        NavTestWorld world = river(new NavTestWorld().ground()).remakeHierarchy();
        NavCoarseSearch three = new NavCoarseSearch();
        three.begin(world, 3, NON_SWIMMER, allowed(NON_SWIMMER), Long.MIN_VALUE, 3);
        NavSection start = world.section(0, 0, 0);
        assertTrue(three.from(start, start.find(2, 1, 1), 2.5, 1.0, 1.5), "read: the third level's cell over x 0..63");
        // a section under that cell and under no cell the goal's chain goes through built again, the cell made again:
        // the goal is carried up to the new one, the start was to the old
        world.built.remove(NavSection.key(3, 0, 3));
        world.version++;
        world.hierarchy.changed(3, 0, 3);
        world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        NavSection goal = world.section(2, 0, 0);
        assertFalse(three.goal(goal, goal.find(4, 1, 1)), "numbered otherwise: not asked");
        three.finish();
    }

    @Test
    void theFourthAndFifthLevelsAreWholeBetweenTheFloorAndTheTopOfTheWorld() {
        // ground 240 a side in the middle of 256 known, a river across it, both banks rough; the world six sections
        // high. Not to the edge of what is known: a bank there could go on into ground nobody knows, and shows nothing
        NavTestWorld world = new NavTestWorld();
        world.minSx = 0;
        world.maxSx = 15;
        world.minSz = 0;
        world.maxSz = 15;
        world.worldMinSy = -2;
        world.worldMaxSy = 3;
        for (int x = 8; x < 248; x++) {
            boolean river = x >= 120 && x <= 124;
            for (int z = 8; z < 248; z++) {
                world.blocks.put(packed(x, -2, z), STONE);
                world.blocks.put(packed(x, -1, z), river ? WATER : STONE);
                world.blocks.put(packed(x, 0, z), river ? WATER : STONE);
                if (!river && (Math.floorDiv(x, 2) + Math.floorDiv(z, 2)) % 2 == 0) {
                    world.blocks.put(packed(x, 1, z), STONE);
                }
            }
        }
        world.built.clear();
        world.version++;
        world.remakeHierarchy();
        assertEquals(
                NavRegionHierarchy.TOP,
                NavCoarseSearch.levelOf(world.hierarchy, world.section(0, 0, 0), true),
                "whole up to the fifth level: above and below the world is nothing, known");
        int west = topGroup(world, 0, 0, 0, 10, 10);
        assertEquals(
                west, topGroup(world, 7, 0, 15, 116, 246), "the west bank one group at the fifth level, all of it");
        assertNotEquals(west, topGroup(world, 15, 0, 0, 246, 10), "the east bank another");
        NavPathQuery across = query(NON_SWIMMER, 10.5, 1.0, 129.5, 242.5, 1.0, 129.5);
        NavPathfinder.TestResult coarse = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(coarse.exists());
        assertEquals(0, coarse.visited(), "shown at once");
        NavPathfinder.TestResult swum = new NavPathfinder()
                .test(world, query(WALKER, 10.5, 1.0, 129.5, 242.5, 1.0, 129.5), NavPathfindingMode.HIERARCHICAL);
        assertTrue(swum.exists());
        assertTrue(
                swum.visited() < 100,
                "across 230 blocks by the groups of the fifth level — the west bank and the" + " river's: " + swum);
    }

    /** The group at the fifth level of the ground cell at ({@code x}, 1, {@code z}) of section (sx, sy, sz). */
    private static int topGroup(NavTestWorld world, int sx, int sy, int sz, int x, int z) {
        NavSection section = world.section(sx, sy, sz);
        int cell = section.find(x & 15, 1, z & 15);
        if (cell < 0) {
            cell = section.find(x & 15, 2, z & 15);
        }
        assertTrue(cell >= 0, "ground at " + x + " " + z);
        int[] groups = NavCoarseSearch.groupsOf(world.hierarchy, section, NavRegionHierarchy.TOP, new long[1]);
        assertNotNull(groups);
        return groups[section.regions().region(cell)];
    }

    @Test
    void aStepIntoAPartNobodyKnowsIsOneFromBesideIt() {
        // the third level's cell over sections x 0..3, the last of them not known: its child over x 32..63 missing some
        NavTestWorld world = new NavTestWorld().ground();
        world.maxSx = 2;
        world.remakeHierarchy();
        NavRegionCell three = world.hierarchy.cell(3, 0, 0, 0);
        assertNotNull(three);
        assertFalse(three.isComplete());
        // its child over x 32..63 is there, missing only the section over x 48..63: looked into, not taken whole
        assertTrue(three.nearUnknown(40, 47, 16, 16, 0, 10), "a step from x 47 goes into the section nobody knows");
        assertFalse(three.nearUnknown(40, 46, 16, 16, 0, 10), "one from x 46 does not");
        assertFalse(
                three.nearUnknown(20, 31, 16, 16, 0, 10),
                "nor one from x 31, into the half of the child that is built");
    }

    @Test
    void aCellWithNothingUnderItIsDroppedAndMadeAgainWhenThereIs() {
        NavTestWorld world = new NavTestWorld().ground().remakeHierarchy();
        long[] all = world.hierarchy.stats();
        assertNotNull(world.hierarchy.cell(2, 1, 0, 0));
        // the eastern sections dropped, as a level drops what nobody wants any more: told, and made again
        world.maxSx = 1;
        for (int sx = 2; sx <= 3; sx++) {
            for (int sz = world.minSz; sz <= world.maxSz; sz++) {
                for (int sy = -2; sy <= 3; sy++) {
                    world.hierarchy.changed(sx, sy, sz);
                }
            }
        }
        world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertNull(world.hierarchy.cell(2, 1, 0, 0), "nothing under it");
        long[] west = world.hierarchy.stats();
        assertTrue(west[5] < all[5], "and nothing kept for it: " + west[5] + " places, " + all[5] + " before");
        assertEquals(west[0], west[5], "a place kept for every cell made, and no more");
        // wanted again
        world.maxSx = 3;
        for (int sx = 2; sx <= 3; sx++) {
            for (int sz = world.minSz; sz <= world.maxSz; sz++) {
                for (int sy = -2; sy <= 3; sy++) {
                    world.hierarchy.changed(sx, sy, sz);
                }
            }
        }
        world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertNotNull(world.hierarchy.cell(2, 1, 0, 0), "made again");
        assertEquals(all[0], world.hierarchy.stats()[0]);
    }

    @Test
    void cellsAreMadeWhereSearchesAskAndLetGoOfWhenNobodyDoes() {
        // flat ground, every section told to a hierarchy nobody has asked anything of: nothing to make (doc 50 §5.16)
        NavTestWorld world = new NavTestWorld().ground();
        NavRegionHierarchy hierarchy = new NavRegionHierarchy();
        world.hierarchy = hierarchy;
        world.tellHierarchyAll();
        assertFalse(hierarchy.hasDirty(), "nothing asked for, nothing to make");
        assertEquals(0, hierarchy.stats()[0]);
        // asked for: none yet — and marked, made in the next go
        assertNull(hierarchy.cell(2, 0, 0, 0));
        assertTrue(hierarchy.hasDirty());
        hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertNotNull(hierarchy.cell(2, 0, 0, 0), "made where asked");
        assertEquals(1, hierarchy.stats()[0], "and nowhere else");
        // a cell a level up: made with every cell under it it is made of
        assertNull(hierarchy.cell(3, 0, 0, 0));
        hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        NavRegionCell three = hierarchy.cell(3, 0, 0, 0);
        assertNotNull(three);
        assertTrue(three.isComplete(), "its children all made: " + hierarchy.stats()[0] + " cells");
        // kept while asked for, or a cell over it is: a change under it is made again
        for (int t = 0; t < NavRegionHierarchy.KEEP_TICKS / 2; t++) {
            hierarchy.tick();
        }
        hierarchy.changed(1, 0, 1);
        assertTrue(hierarchy.hasDirty(), "kept, under the cell asked for: made again");
        hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        // nobody asks for a while: let go of, and a change under it is not made again
        for (int t = 0; t <= NavRegionHierarchy.KEEP_TICKS; t++) {
            hierarchy.tick();
        }
        hierarchy.changed(1, 0, 1);
        assertFalse(hierarchy.hasDirty(), "not kept: let go of");
        hierarchy.evict(world);
        assertEquals(0, hierarchy.stats()[0], "nothing made is held");
        assertSame(NavRegionCell.PENDING, hierarchy.lookup(2, 0, 0, 0), "sections still built under it: not made");
        // a place nothing is built under any more is forgotten, as one nothing was ever built under
        hierarchy.changed(world.maxSx + 6, 0, 0);
        hierarchy.evict(world);
        assertNull(hierarchy.lookup(2, (world.maxSx + 6) >> 1, 0, 0));
        // a long way's level asked for along it: every cell of it the line crosses
        hierarchy.wantAlong(3, -8.5, 1.0, 0.5, 40.5, 1.0, 0.5);
        hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertNotNull(hierarchy.cell(3, -1, 0, 0));
        assertNotNull(hierarchy.cell(3, 0, 0, 0));
    }

    @Test
    void aCellIsNeverMadeWithHolesWhereItsChildrenWereNotMadeInTime() {
        // asked for on the spot with too little time for all it is made of: not made, and every cell under it marked.
        // Something under it changes before the next rebuild: it is made again whole — its children not made never
        // taken for ground nobody built. What this guards: a cell with holes handed out as new and never made again
        NavTestWorld world = new NavTestWorld().ground();
        NavRegionHierarchy hierarchy = new NavRegionHierarchy();
        world.hierarchy = hierarchy;
        world.tellHierarchyAll();
        // slow enough that the time is out once the first child's sections are read
        NavSectionSource slow = (sx, sy, sz) -> {
            try {
                Thread.sleep(3);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return world.section(sx, sy, sz);
        };
        NavRegionCell got =
                hierarchy.obtain(3, 0, 0, 0, slow, new NavRegionHierarchy.Scratch(), System.nanoTime() + 10_000_000L);
        assertSame(NavRegionCell.PENDING, got, "not all made in time");
        hierarchy.changed(0, 0, 0);
        for (int go = 0; hierarchy.hasDirty(); go++) {
            assertTrue(go < 10);
            hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        }
        NavRegionCell three = hierarchy.cell(3, 0, 0, 0);
        assertNotNull(three);
        assertTrue(three.isComplete(), "made whole");
        // the sections under a place of it dropped — nothing built there any more, as the level's navigation tells it:
        // let go of once nobody asks, and the place forgotten, as one nothing was ever built under
        for (int t = 0; t <= NavRegionHierarchy.KEEP_TICKS; t++) {
            hierarchy.tick();
        }
        world.maxSx = 1;
        for (int sy = 0; sy <= 1; sy++) {
            for (int sz = 0; sz <= 1; sz++) {
                hierarchy.changed(2, sy, sz);
                hierarchy.changed(3, sy, sz);
            }
        }
        hierarchy.evict(world);
        assertNull(hierarchy.lookup(2, 1, 0, 0), "forgotten");
        assertSame(NavRegionCell.PENDING, hierarchy.lookup(2, 0, 0, 0), "built under, not made: waiting");
    }

    @Test
    void aCellASearchMadeIsNotMadeAgainUnderTheCellMadeOfIt() {
        // one search out of time marks a cell; another makes it on the spot, and the cell over it of it. The rebuild
        // that comes for the mark must leave it: made again in its place, the cell over it — still up to date — would
        // hold a child that is not there, and never be usable until something under it changed
        NavTestWorld world = new NavTestWorld().ground();
        NavRegionHierarchy hierarchy = new NavRegionHierarchy();
        world.hierarchy = hierarchy;
        world.tellHierarchyAll();
        NavRegionHierarchy.Scratch scratch = new NavRegionHierarchy.Scratch();
        assertSame(NavRegionCell.PENDING, hierarchy.obtain(2, 0, 0, 0, world, scratch, Long.MIN_VALUE));
        NavRegionCell three = hierarchy.obtain(3, 0, 0, 0, world, scratch, Long.MAX_VALUE);
        assertNotNull(three);
        assertNotSame(NavRegionCell.PENDING, three);
        NavRegionCell two = hierarchy.cell(2, 0, 0, 0);
        assertNotNull(two);
        hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertSame(two, hierarchy.cell(2, 0, 0, 0), "the cell made since it was marked kept");
        assertTrue(
                NavCoarseSearch.levelOf(hierarchy, world.section(0, 0, 0), true) >= 3, "and the cell over it usable");
    }

    @Test
    void aLakeAndALadderAreEachOneGroupALevelUp() {
        // deep water across four sections, and a ladder hung over nothing up across two: many regions at the first
        // level — water and rungs are not walked — one group each at level 2, swum and climbed (doc 50 §5.16.6)
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(2, -1, 2, 29, 0, 29, WATER)
                .fill(2, -2, 2, 29, -2, 29, STONE)
                .fill(35, 1, 4, 35, 24, 4, STONE)
                .fill(34, 1, 4, 34, 22, 4, LADDER)
                .remakeHierarchy();
        Set<Long> regions = new HashSet<>();
        Set<Integer> groups = new HashSet<>();
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                NavSection section = world.section(x >> 4, 0, z >> 4);
                int cell = section.find(x & 15, 0, z & 15);
                assertTrue(cell >= 0, "the lake's surface at " + x + " " + z);
                regions.add(section.key() * 1024 + section.regions().region(cell));
                groups.add(groupOf(world, section, x, 0, z));
            }
        }
        assertTrue(regions.size() >= 4, "the lake a region a quarter at least: " + regions.size());
        assertEquals(1, groups.size(), "and one group");
        assertEquals(
                groupOf(world, world.section(2, 0, 0), 34, 5, 4),
                groupOf(world, world.section(2, 1, 0), 34, 20, 4),
                "one ladder across two sections, one group");
    }

    @Test
    void aBodyThatCannotClimbIsShownOutOfReachATowerOnlyALadderGoesUp() {
        // rungs joined a level up, and land with them only by climbing: one that cannot climb is shown the top out of
        // reach, one that can is not
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(20, 1, 4, 27, 20, 11, STONE)
                .fill(19, 1, 7, 19, 20, 7, LADDER)
                .remakeHierarchy();
        NavAgent noClimber = WALKER.without(NavCapabilities.CLIMB);
        NavPathQuery up = query(noClimber, 2.5, 1.0, 2.5, 23.5, 21.0, 7.5);
        assertFalse(truth(world, up));
        NavPathfinder.TestResult shown = new NavPathfinder().test(world, up, NavPathfindingMode.REGULAR);
        assertFalse(shown.exists());
        assertEquals(0, shown.visited(), "shown at once");
        NavPathQuery climbed = query(WALKER, 2.5, 1.0, 2.5, 23.5, 21.0, 7.5);
        assertTrue(truth(world, climbed));
        assertTrue(new NavPathfinder()
                .test(world, climbed, NavPathfindingMode.REGULAR)
                .exists());
        assertTrue(new NavPathfinder()
                .test(world, climbed, NavPathfindingMode.HIERARCHICAL)
                .exists());
    }

    @Test
    void aHierarchyMadeWhereSearchesAskAnswersAsOneMadeWhole() {
        // the corridor tests' hills, long ways and short: searched with a hierarchy nobody has asked anything of, cells
        // made on the spot as the searches meet them — the same ways found as with every cell made first; and made only
        // by rebuilds after (none on the spot), never a way there is shown out of reach while they are not all made
        List<int[]> columns = new ArrayList<>();
        NavTestWorld world = NavCorridorTest.hills(1, columns);
        SplittableRandom random = new SplittableRandom(5);
        List<NavPathQuery> queries = new ArrayList<>();
        while (queries.size() < 40) {
            int[] from = columns.get(random.nextInt(columns.size()));
            int[] to = columns.get(random.nextInt(columns.size()));
            if (Math.hypot(from[0] - to[0], from[1] - to[1]) >= 24) {
                queries.add(NavPathQuery.of(
                        WALKER, from[0] + 0.5, from[2], from[1] + 0.5, to[0] + 0.5, to[2], to[1] + 0.5));
            }
        }
        world.remakeHierarchy();
        List<NavPathfinder.Result> whole = new ArrayList<>();
        for (NavPathQuery query : queries) {
            whole.add(new NavPathfinder().find(world, query));
        }
        world.hierarchy = new NavRegionHierarchy();
        world.tellHierarchyAll();
        NavPathfinder onTheSpot = new NavPathfinder();
        onTheSpot.setCoarseMaking(1_000_000_000L);
        for (int q = 0; q < queries.size(); q++) {
            NavPathfinder.Result made = onTheSpot.find(world, queries.get(q));
            assertEquals(whole.get(q).status(), made.status(), "way " + q);
            assertTrue(
                    made.path() == null
                            ? whole.get(q).path() == null
                            : NavRegionsTest.samePoints(whole.get(q).path(), made.path()),
                    "the same way, " + q);
        }
        assertTrue(world.hierarchy.stats()[0] > 0, "made as asked");
        world.hierarchy = new NavRegionHierarchy();
        world.tellHierarchyAll();
        NavPathfinder waiting = new NavPathfinder();
        waiting.setCoarseMaking(0);
        for (int round = 0; round < 3; round++) {
            for (int q = 0; q < queries.size(); q++) {
                NavPathfinder.Result result = waiting.find(world, queries.get(q));
                if (whole.get(q).status() == NavPathfinder.Status.SUCCESS) {
                    assertEquals(
                            0,
                            result.uses() & NavPathfinder.USED_PROVEN_UNREACHABLE,
                            "way " + q + ", round " + round + ": shown out of reach");
                }
            }
            world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        }
    }

    @Test
    void aRebuildCutShortGoesOnWhereItLeftOff() {
        NavTestWorld world = river(new NavTestWorld().ground());
        world.hierarchy = new NavRegionHierarchy();
        world.tellHierarchyAll();
        world.hierarchy.wantAll();
        int passes = 0;
        while (!world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MIN_VALUE)) {
            passes++;
            assertTrue(passes < 10_000);
        }
        assertTrue(passes > 10, "a cell a go: " + passes + " goes");
        assertFalse(world.hierarchy.hasDirty());
        assertSameCells(river(new NavTestWorld().ground()).remakeHierarchy(), world);
    }

    @Test
    void aRebuildThatThrowsMarksAgainWhatItDidNotMake() {
        NavTestWorld world = river(new NavTestWorld().ground());
        world.hierarchy = new NavRegionHierarchy();
        world.tellHierarchyAll();
        world.hierarchy.wantAll();
        int[] reads = {0};
        NavSectionSource failing = (sx, sy, sz) -> {
            // a few cells made first: the third of them cannot be
            if (++reads[0] == 20) {
                throw new IllegalStateException("a section that cannot be read");
            }
            return world.section(sx, sy, sz);
        };
        assertThrows(
                IllegalStateException.class,
                () -> world.hierarchy.rebuild(failing, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE));
        assertTrue(world.hierarchy.hasDirty(), "what it did not make is marked again — else never made");
        world.hierarchy.rebuild(world, new NavRegionHierarchy.Scratch(), Long.MAX_VALUE);
        assertFalse(world.hierarchy.hasDirty());
        assertSameCells(river(new NavTestWorld().ground()).remakeHierarchy(), world);
    }

    /** Every cell of {@code actual} over the known sections there, up to date, as in {@code expected}, and none other. */
    private static void assertSameCells(NavTestWorld expected, NavTestWorld actual) {
        for (int level = 2; level <= NavRegionHierarchy.TOP; level++) {
            int shift = level - 1;
            for (int x = -2 >> shift; x <= 3 >> shift; x++) {
                for (int y = -2 >> shift; y <= 3 >> shift; y++) {
                    for (int z = -2 >> shift; z <= 3 >> shift; z++) {
                        NavRegionCell a = actual.hierarchy.cell(level, x, y, z);
                        NavRegionCell b = expected.hierarchy.cell(level, x, y, z);
                        String where = "level " + level + " " + x + " " + y + " " + z;
                        assertEquals(b == null, a == null, where);
                        if (a != null) {
                            assertEquals(b.count(), a.count(), where);
                            assertEquals(b.isComplete(), a.isComplete(), where);
                        }
                    }
                }
            }
        }
    }

    @Test
    void aCellNotMadeAgainYetIsNoWallToTheHierarchicalTest() {
        // the river bridged; the way from the west to the east bank through the level 2 cell over sections x 0..1
        NavTestWorld world = river(new NavTestWorld().ground())
                .fill(14, 1, 0, 18, 1, 0, STONE)
                .remakeHierarchy();
        NavPathQuery across = query(NON_SWIMMER, -6.5, 1.0, 1.5, 36.5, 1.0, 1.5);
        assertTrue(new NavPathfinder()
                .test(world, across, NavPathfindingMode.HIERARCHICAL)
                .exists());
        // the section under it built again, and the hierarchy told — not made again yet
        world.built.remove(NavSection.key(0, 0, 0));
        world.version++;
        world.hierarchy.changed(0, 0, 0);
        assertNull(world.hierarchy.cell(2, 0, 0, 0));
        assertSame(NavRegionCell.PENDING, world.hierarchy.lookup(2, 0, 0, 0));
        assertNotNull(world.hierarchy.cell(2, -1, 0, 0), "the cells at either end are up to date");
        assertNotNull(world.hierarchy.cell(2, 1, 0, 0));
        NavPathfinder.TestResult over = new NavPathfinder().test(world, across, NavPathfindingMode.HIERARCHICAL);
        assertTrue(over.exists(), "the sections asked where the coarse level passed a cell not made again: " + over);
    }

    private static long packed(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }

    @Test
    void theHierarchicalTestGoesByTheCoarsestLevel() {
        NavTestWorld world = new NavTestWorld().ground().remakeHierarchy();
        NavPathfinder.TestResult far = new NavPathfinder()
                .test(world, NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 38.5, 1.0, 38.5), NavPathfindingMode.HIERARCHICAL);
        assertTrue(far.exists());
        assertEquals(1, far.visited(), "one group of the coarsest level holds both ends");

        NavPathQuery patient = NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 38.5, 1.0, 38.5)
                .withFilter(NavQueryFilter.defaults().toBuilder()
                        .maxSearchNodes(1 << 16)
                        .build());
        assertEquals(
                far,
                new NavPathfinder().test(world, patient, NavPathfindingMode.HIERARCHICAL),
                "a larger budget asks the same question");
    }
}
