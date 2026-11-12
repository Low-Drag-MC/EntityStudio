package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * <b>Navigation links</b> (doc 60 §3.2): where an end lands, the search crossing them — which ways, for whom, at what
 * cost — the path's link points, and the region graph naming every step across one the search takes (doc 50 G4a).
 */
class NavLinkTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final long WATER = NavTestWorld.WATER;
    private static final NavAgent WALKER = NavAgent.HUMANOID;
    private static final NavAgent NON_SWIMMER = NavAgent.HUMANOID.without(NavCapabilities.SWIM);
    private static final NavCapability WINGS = NavCapabilities.register("entitystudio_test:link_wings");
    /** Crossed only by a body with wings. */
    private static final NavArea GLIDE = NavAreas.register(
            NavArea.builder("entitystudio_test:link_glide").move().requires(WINGS));

    /** Flat ground at y 0 but for a trench x 10..12 its whole length, nothing under it to land on. */
    private static NavTestWorld trench() {
        return new NavTestWorld().ground().fill(10, 0, -8, 12, 0, 40, 0L);
    }

    private static NavPathfinder.Result find(
            NavTestWorld world, NavAgent agent, double sx, double sz, double gx, double gz) {
        return new NavPathfinder().find(world, NavPathQuery.of(agent, sx, 1, sz, gx, 1, gz));
    }

    private static NavPathQuery whole(NavAgent agent, double sx, double sz, double gx, double gz) {
        return NavPathQuery.of(agent, sx, 1, sz, gx, 1, gz).withAllowPartialPaths(false);
    }

    /** Whether a way is there, cell by cell with no region graph and a budget past any world here. */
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

    @Test
    void anEndLandsOnTheCellUnderItWithinItsWindow() {
        NavTestWorld world = new NavTestWorld().ground();
        NavLinkSet.Landing landing = new NavLinkSet.Landing();
        NavLinkSet.land(world::section, 4.5, 1.2, 4.5, 0.3f, 0.5f, 0.5f, true, landing);
        assertNotNull(landing.section, "the floor a fifth of a block under it");
        assertEquals(1.0, NavCell.sectionFloor(landing.section.cell(landing.index)) / 16.0, 1.0E-9);
        NavLinkSet.land(world::section, 4.5, 4.0, 4.5, 0.3f, 0.5f, 0.5f, true, landing);
        assertSame(null, landing.section, "three blocks up and no projection: nothing");
        NavLinkSet.land(world::section, 4.5, 4.0, 4.5, 0.3f, 0.5f, 10f, true, landing);
        assertNotNull(landing.section, "projected ten down: the ground");
        NavLinkSet.land(world::section, 4.5, 1.0, 100.5, 0.3f, 0.5f, 0.5f, true, landing);
        assertTrue(landing.unknown, "over ground nobody knows");
    }

    @Test
    void aTrenchOnlyALinkCrossesIsCrossedByIt() {
        NavTestWorld world = trench();
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 4.5, 4.5, 16.5, 4.5).status());
        world.link(NavLink.between(9.5, 1, 4.5, 13.5, 1, 4.5).build());
        NavPathfinder.Result result = find(world, WALKER, 4.5, 4.5, 16.5, 4.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavPath path = result.path();
        int across = -1;
        for (int i = 0; i < path.size(); i++) {
            if (path.kind(i) == NavPath.LINK) {
                across = i;
            }
        }
        assertTrue(across > 0, "across the link");
        assertEquals(1, path.count(NavPath.LINK));
        assertEquals(1, path.link(across), "the link's number");
        assertEquals(13.5, path.x(across), 1.0E-9, "to its right end");
        assertEquals(9.5, path.x(across - 1), 1.0E-9, "from its left");
        assertEquals(-1, path.link(across - 1));
        NavPath straight = new NavPathSmoother().smooth(world, WALKER, NavQueryFilter.defaults(), path);
        int kept = -1;
        for (int i = 0; i < straight.size(); i++) {
            if (straight.kind(i) == NavPath.LINK) {
                kept = i;
            }
        }
        assertTrue(
                kept > 0 && straight.link(kept) == 1 && straight.x(kept - 1) == 9.5,
                "straightened, both its ends and its number kept");
        assertTrue(
                new NavPathfinder()
                                .find(world, NavPathQuery.of(WALKER, 16.5, 1, 4.5, 4.5, 1, 4.5))
                                .status()
                        == NavPathfinder.Status.SUCCESS,
                "both ways");
    }

    @Test
    void aLinkGoesOnlyTheWaysItSays() {
        NavTestWorld world = trench().link(NavLink.between(9.5, 1, 4.5, 13.5, 1, 4.5)
                .direction(NavLink.Direction.LEFT_TO_RIGHT)
                .build());
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(world, WALKER, 4.5, 4.5, 16.5, 4.5).status());
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 16.5, 4.5, 4.5, 4.5).status(),
                "not back from its right");
        NavTestWorld back = trench().link(NavLink.between(9.5, 1, 4.5, 13.5, 1, 4.5)
                .direction(NavLink.Direction.RIGHT_TO_LEFT)
                .build());
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(back, WALKER, 4.5, 4.5, 16.5, 4.5).status());
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(back, WALKER, 16.5, 4.5, 4.5, 4.5).status());
    }

    @Test
    void aLinkIsForWhomItsAreaAndItsOwnerSay() {
        NavTestWorld world = trench().link(
                        NavLink.between(9.5, 1, 4.5, 13.5, 1, 4.5).area(GLIDE).build());
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 4.5, 4.5, 16.5, 4.5).status(),
                "a body without what its area needs stays this side");
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(
                                world,
                                WALKER.withCapabilities(WALKER.capabilities() | NavCapabilities.bits(WINGS)),
                                4.5,
                                4.5,
                                16.5,
                                4.5)
                        .status());
        NavTestWorld obstacle = trench().link(NavLink.between(9.5, 1, 4.5, 13.5, 1, 4.5)
                .area(NavAreas.NULL)
                .build());
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(obstacle, WALKER, 4.5, 4.5, 16.5, 4.5).status(),
                "a link of Null is no way — a smart link switched off");
        Object friend = new Object();
        NavLinkCustom guard = new NavLinkCustom() {
            @Override
            public boolean isLinkPathfindingAllowed(Object querier) {
                return querier == friend;
            }

            @Override
            public boolean onLinkMoveStarted(Object pathFollowing, double x, double y, double z) {
                return true;
            }

            @Override
            public void onLinkMoveFinished(Object pathFollowing) {}
        };
        NavTestWorld smart = trench().link(
                        NavLink.between(9.5, 1, 4.5, 13.5, 1, 4.5).custom(guard).build());
        NavPathQuery query = NavPathQuery.of(WALKER, 4.5, 1, 4.5, 16.5, 1, 4.5);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                new NavPathfinder().find(smart, query).status(),
                "nobody asking");
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                new NavPathfinder().find(smart, query.withQuerier(friend)).status(),
                "the one it lets across");
        NavQueryFilter noLinks =
                NavQueryFilter.defaults().toBuilder().exclude(GLIDE).build();
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                new NavPathfinder()
                        .find(
                                world,
                                NavPathQuery.of(
                                                WALKER.withCapabilities(
                                                        WALKER.capabilities() | NavCapabilities.bits(WINGS)),
                                                4.5,
                                                1,
                                                4.5,
                                                16.5,
                                                1,
                                                4.5)
                                        .withFilter(noLinks))
                        .status(),
                "nor one whose filter keeps it off the area");
    }

    @Test
    void aLinkCostsWhatItsLengthAndAreaCostWalked() {
        // a wall x 10 across the ground but for a gap at z 30; a link through the wall at z 4
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(10, 1, -8, 10, 3, 29, STONE)
                .fill(10, 1, 31, 10, 3, 40, STONE)
                .link(NavLink.between(9.5, 1, 4.5, 11.5, 1, 4.5).build());
        NavPath cheap = find(world, WALKER, 4.5, 4.5, 16.5, 4.5).path();
        assertNotNull(cheap);
        assertEquals(1, cheap.count(NavPath.LINK), "through the link, not round by the gap");
        assertEquals(12 * 20f / 4.317f, cheap.cost(), 0.5f, "twelve blocks' walk, the link's two among them");
        NavArea dear = NavAreas.register(
                NavArea.builder("entitystudio_test:link_dear").move().cost(40f));
        NavTestWorld dearer = new NavTestWorld()
                .ground()
                .fill(10, 1, -8, 10, 3, 29, STONE)
                .fill(10, 1, 31, 10, 3, 40, STONE)
                .link(NavLink.between(9.5, 1, 4.5, 11.5, 1, 4.5).area(dear).build());
        NavPath round = find(dearer, WALKER, 4.5, 4.5, 16.5, 4.5).path();
        assertNotNull(round);
        assertEquals(0, round.count(NavPath.LINK), "a link dearer than the way round is not taken");
    }

    @Test
    void anEndInTheAirIsProjectedDownOnlyAsFarAsItSays() {
        // the right end five blocks over the far side: projected down, by default ten — the left end three over the
        // near side, projected nowhere by default
        NavTestWorld world = trench().link(NavLink.between(9.5, 1, 4.5, 13.5, 6, 4.5)
                .direction(NavLink.Direction.LEFT_TO_RIGHT)
                .build());
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(world, WALKER, 4.5, 4.5, 16.5, 4.5).status());
        NavTestWorld high = trench().link(NavLink.between(9.5, 4, 4.5, 13.5, 1, 4.5)
                .direction(NavLink.Direction.LEFT_TO_RIGHT)
                .build());
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(high, WALKER, 4.5, 4.5, 16.5, 4.5).status());
        NavTestWorld projected = trench().link(NavLink.between(9.5, 4, 4.5, 13.5, 1, 4.5)
                .direction(NavLink.Direction.LEFT_TO_RIGHT)
                .leftProjectHeight(5f)
                .build());
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(projected, WALKER, 4.5, 4.5, 16.5, 4.5).status());
    }

    @Test
    void theRegionGraphShowsReachableWhatOnlyALinkReaches() {
        // a river a body that cannot swim does not cross, but for a link over it
        NavTestWorld world =
                new NavTestWorld().ground().fill(14, -1, -8, 18, 0, 40, WATER).fill(14, -2, -8, 18, -2, 40, STONE);
        NavPathQuery across = whole(NON_SWIMMER, 2.5, 1.5, 30.5, 1.5);
        NavPathfinder.TestResult before = new NavPathfinder().test(world, across, NavPathfindingMode.REGULAR);
        assertFalse(before.exists());
        assertEquals(0, before.visited(), "shown out of reach by the regions alone");
        world.link(NavLink.between(12.5, 1, 20.5, 20.5, 1, 20.5).build());
        assertTrue(truth(world, across), "cell by cell, across the link");
        assertTrue(
                new NavPathfinder()
                        .test(world, across, NavPathfindingMode.REGULAR)
                        .exists(),
                "and the regions do not show it out of reach");
        assertTrue(
                new NavPathfinder()
                        .test(world, across, NavPathfindingMode.HIERARCHICAL)
                        .exists(),
                "nor does the hierarchical test");
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                new NavPathfinder().find(world, across).status());
        world.remakeHierarchy();
        assertTrue(
                new NavPathfinder()
                        .test(world, across, NavPathfindingMode.REGULAR)
                        .exists(),
                "nor the coarser levels");
        assertTrue(new NavPathfinder()
                .test(world, across, NavPathfindingMode.HIERARCHICAL)
                .exists());
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                new NavPathfinder().find(world, across).status());
    }

    /**
     * A pit walled in, its floor reached only by a link off a plateau whose far end is projected fifty-six blocks down:
     * that end lands three sections under its point, and the coarse level the proof goes by — 2, the world two sections
     * deep in z leaving level 3 incomplete — still has the link (review H1: it looked only a section round the point).
     */
    @Test
    void anEndProjectedFarDownIsTheCoarseLevelsToo() {
        NavTestWorld world = new NavTestWorld();
        world.minSz = 0;
        world.maxSz = 1;
        world.fill(-8, 56, 0, 20, 56, 31, STONE)
                .fill(24, 0, 0, 36, 0, 31, STONE)
                .fill(23, 1, 0, 23, 60, 31, STONE)
                .fill(37, 1, 0, 37, 60, 31, STONE)
                .link(NavLink.between(19.5, 57, 4.5, 30.5, 57, 4.5)
                        .direction(NavLink.Direction.LEFT_TO_RIGHT)
                        .maxFallDownLength(60f)
                        .build());
        NavPathQuery into = NavPathQuery.of(WALKER, 4.5, 57, 4.5, 30.5, 1, 10.5).withAllowPartialPaths(false);
        assertTrue(truth(world, into), "cell by cell, down the link");
        world.remakeHierarchy();
        assertTrue(
                NavCoarseSearch.levelOf(world.hierarchy, world.section(0, 3, 0), true) == 2,
                "the proof goes by level 2");
        assertTrue(
                new NavPathfinder()
                        .test(world, into, NavPathfindingMode.REGULAR)
                        .exists(),
                "not shown out of reach");
        assertTrue(new NavPathfinder()
                .test(world, into, NavPathfindingMode.HIERARCHICAL)
                .exists());
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                new NavPathfinder().find(world, into).status());
    }

    @Test
    void aLongWayAcrossALinkIsFoundAlongTheCorridor() {
        // a river across a wide world, a link over it far up the bank: a way long enough to go by a corridor
        NavTestWorld world = new NavTestWorld();
        world.minSx = -4;
        world.maxSx = 12;
        world.minSz = -4;
        world.maxSz = 12;
        world.fill(-60, 0, -60, 200, 0, 200, STONE)
                .fill(60, -1, -60, 64, 0, 200, WATER)
                .fill(60, -2, -60, 64, -2, 200, STONE)
                .link(NavLink.between(58.5, 1, 150.5, 66.5, 1, 150.5).build());
        NavPathfinder.Result result =
                new NavPathfinder().find(world, NavPathQuery.of(NON_SWIMMER, 2.5, 1, 2.5, 120.5, 1, 2.5));
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "uses " + Integer.toBinaryString(result.uses()));
        assertEquals(1, result.path().count(NavPath.LINK));
        assertTrue((result.uses() & NavPathfinder.USED_CORRIDOR) != 0, "along a corridor through the link");
    }

    /**
     * ⭐ <b>Random ground and random links</b>: wherever the search reaches cell by cell, the region graph — the
     * sections' regions and the coarser levels — never shows out of reach (doc 50 G4a, doc 60 §3.2).
     */
    @Test
    void theRegionGraphNamesEveryStepAcrossALinkTheSearchTakes() {
        SplittableRandom random = new SplittableRandom(60);
        int checked = 0;
        int byLink = 0;
        for (int round = 0; round < 6; round++) {
            NavTestWorld world = new NavTestWorld().ground();
            // walls and trenches across the ground, so links are the way across as often as not
            for (int i = 0; i < 5; i++) {
                int x = 2 + random.nextInt(34);
                if (random.nextBoolean()) {
                    world.fill(x, 1, -8, x, 3, 40, STONE);
                } else {
                    world.fill(x, 0, -8, x + 1, 0, 40, 0L);
                }
            }
            for (int i = 0; i < 6; i++) {
                double lx = -6 + random.nextInt(44) + 0.5;
                double lz = -6 + random.nextInt(44) + 0.5;
                double rx = -6 + random.nextInt(44) + 0.5;
                double rz = -6 + random.nextInt(44) + 0.5;
                NavLink.Direction direction = NavLink.Direction.values()[random.nextInt(3)];
                world.link(NavLink.between(lx, 1, lz, rx, 1, rz)
                        .direction(direction)
                        .build());
            }
            if (round % 2 == 1) {
                world.remakeHierarchy();
            }
            for (int q = 0; q < 40; q++) {
                double sx = -6 + random.nextInt(44) + 0.5;
                double sz = -6 + random.nextInt(44) + 0.5;
                double gx = -6 + random.nextInt(44) + 0.5;
                double gz = -6 + random.nextInt(44) + 0.5;
                NavPathQuery query = whole(NON_SWIMMER, sx, sz, gx, gz);
                if (!truth(world, query)) {
                    continue;
                }
                checked++;
                NavPathfinder.Result found = new NavPathfinder().find(world, query);
                assertEquals(
                        NavPathfinder.Status.SUCCESS,
                        found.status(),
                        "round " + round + " query " + q + " from " + sx + " " + sz + " to " + gx + " " + gz);
                byLink += found.path().count(NavPath.LINK) > 0 ? 1 : 0;
                assertTrue(new NavPathfinder()
                        .test(world, query, NavPathfindingMode.REGULAR)
                        .exists());
            }
        }
        assertTrue(checked > 60, "enough reached to say anything: " + checked);
        assertTrue(byLink > 10, "and enough of them across links: " + byLink);
    }
}
