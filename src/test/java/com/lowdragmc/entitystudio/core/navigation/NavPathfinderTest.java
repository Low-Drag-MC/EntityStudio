package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * The search's rules (doc 50 §5.2), on sections built by the real builder from blocks written by
 * hand — one test per row of what a body can and cannot do.
 */
class NavPathfinderTest {

    private static final long STONE = NavTestWorld.STONE;
    private static final long FENCE = NavTestWorld.FENCE;
    private static final long LADDER = NavTestWorld.LADDER;
    private static final long LAVA = NavTestWorld.LAVA;
    private static final long WATER = NavTestWorld.WATER;

    private static final NavAgent WALKER = NavAgent.HUMANOID;
    /** Grounded: no jumping, no ladders, no water — the plainest body. */
    private static final NavAgent PLAIN =
            NavAgent.HUMANOID.withReach(9, 0, 48).withCapabilities(NavCapabilities.PASS_DOORS);

    private static NavPathfinder.Result find(
            NavTestWorld world,
            NavAgent agent,
            NavQueryFilter filter,
            double sx,
            double sz,
            double gx,
            double gz,
            double y) {
        return new NavPathfinder()
                .find(world, NavPathQuery.of(agent, sx, y, sz, gx, y, gz).withFilter(filter));
    }

    /** From feet height {@code sy} to a goal standing at {@code gy}. */
    private static NavPathfinder.Result find(
            NavTestWorld world, NavAgent agent, double sx, double sy, double sz, double gx, double gy, double gz) {
        return new NavPathfinder().find(world, NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz));
    }

    private static NavPathfinder.Result find(
            NavTestWorld world,
            NavAgent agent,
            NavQueryFilter filter,
            double sx,
            double sy,
            double sz,
            double gx,
            double gy,
            double gz) {
        return new NavPathfinder()
                .find(world, NavPathQuery.of(agent, sx, sy, sz, gx, gy, gz).withFilter(filter));
    }

    private static NavPathfinder.Result find(
            NavTestWorld world, NavAgent agent, double sx, double sz, double gx, double gz) {
        return find(world, agent, NavQueryFilter.defaults(), sx, sz, gx, gz, 1.0);
    }

    /** The path's points and kinds, for a failure message. */
    private static String describe(NavPath path) {
        if (path == null) {
            return "no path";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            text.append(
                    String.format(Locale.ROOT, " %d(%.1f %.1f %.1f)", path.kind(i), path.x(i), path.y(i), path.z(i)));
        }
        return text.toString();
    }

    // ---- walking ----

    @Test
    void aStraightWalkOnFlatGround() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPathfinder.Result result = find(world, WALKER, 0.5, 0.5, 10.5, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavPath path = result.path();
        assertEquals(11, path.size(), "start and ten steps");
        assertEquals(10, path.count(NavPath.WALK));
        assertEquals(10 * 20f / 4.317f, path.cost(), 0.01f, "ten blocks at walking pace");
        assertEquals(10.5, path.x(path.size() - 1), 1.0E-9);
        assertEquals(1.0, path.y(path.size() - 1), 1.0E-9, "on the floor, which is the top of the stone");
    }

    @Test
    void diagonalsAreTakenAcrossOpenGround() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPath path = find(world, WALKER, 0.5, 0.5, 6.5, 6.5).path();
        assertEquals(7, path.size(), "six diagonal steps, not twelve straight ones");
        assertEquals(6 * Math.sqrt(2) * 20f / 4.317f, path.cost(), 0.01);
    }

    @Test
    void aDiagonalNeverCutsAWallsCorner() {
        // a wall along z = 1 from x = 1 onwards: going from (0, 0) to (1, 2) must go round its end at x = 0, and
        // the step past that end — (0, 1) to (1, 2) — would have the body over the wall's first block
        NavTestWorld world = new NavTestWorld().ground().fill(1, 1, 1, 30, 2, 1, STONE);
        NavPath path = find(world, WALKER, 0.5, 0.5, 1.5, 2.5).path();
        assertFalse(path.isPartial());
        int diagonals = 0;
        for (int i = 1; i < path.size(); i++) {
            int x0 = (int) Math.floor(path.x(i - 1));
            int z0 = (int) Math.floor(path.z(i - 1));
            int x1 = (int) Math.floor(path.x(i));
            int z1 = (int) Math.floor(path.z(i));
            if (x0 != x1 && z0 != z1) {
                diagonals++;
                // the two columns beside a diagonal step are the ones its body crosses at the corner
                assertFalse(
                        z0 == 1 && x1 >= 1 || z1 == 1 && x0 >= 1,
                        "a diagonal past the wall's corner at step " + i + ": " + x0 + "," + z0 + " to " + x1 + ","
                                + z1);
            }
        }
        assertEquals(
                4,
                path.size(),
                "round the end: (0,0) (0,1) (0,2) (1,2), and no shortcut: " + diagonals + " diagonal(s)");
    }

    @Test
    void aWallIsWalkedAround() {
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -3, 5, 3, 6, STONE);
        NavPathfinder.Result result = find(world, PLAIN, 0.5, 0.5, 10.5, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        assertTrue(result.path().cost() > 10 * 20f / 4.317f, "longer than the straight line");
    }

    // ---- up and down ----

    @Test
    void aOneBlockLedgeIsJumpedByAJumperAndStopsAWalker() {
        // the ledge's top is at 2: the goal stands on it
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE);
        NavPathfinder.Result jumper = find(world, WALKER, 0.5, 1.0, 0.5, 8.5, 2.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, jumper.status());
        assertEquals(1, jumper.path().count(NavPath.JUMP), "one jump, onto the ledge");
        NavPathfinder.Result walker = find(world, PLAIN, 0.5, 1.0, 0.5, 8.5, 2.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, walker.status(), "it gets as close as it can and no closer");
        NavPath stopped = walker.path();
        assertEquals(4.5, stopped.x(stopped.size() - 1), 1.0E-9, "at the foot of the ledge");
    }

    @Test
    void aStairIsWalkedUpFromItsFrontAndJumpedFromItsBack() {
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        int[] tops = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                tops[z * 16 + x] = z < 8 ? 16 : 8; // facing north: high half at the north
            }
        }
        int profile = interner.intern(NavEntryProfiles.profileOf(tops));
        long stairs =
                NavBlockInfo.withProfile(NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES, profile);
        NavTestWorld world = new NavTestWorld().ground();
        world.profiles = interner.build();
        // a raised floor north of z = 4, reached by a stair at (3, 1, 4) whose front faces south
        world.fill(-8, 1, -8, 40, 1, 3, STONE).set(3, 1, 4, stairs);
        // from the south, walking north, straight at the stair's front: no jump
        NavPath front = find(world, PLAIN, 3.5, 1.0, 6.5, 3.5, 2.0, 1.5).path();
        assertFalse(front.isPartial(), "a body that cannot jump walks up the stair's front");
        assertEquals(0, front.count(NavPath.JUMP));
        // the same stair, reached from its back by the raised floor's edge: that is a whole block
        NavTestWorld back = new NavTestWorld().ground();
        back.profiles = world.profiles;
        back.fill(-8, 1, 5, 40, 1, 40, STONE).set(3, 1, 4, stairs); // raised floor to the south now
        NavPathfinder.Result fromBack = find(back, PLAIN, 3.5, 1.0, 1.5, 3.5, 2.0, 6.5);
        assertTrue(
                fromBack.path().isPartial(), "from the back the stair is a block-high wall to a body that cannot jump");
        NavPathfinder.Result jumped = find(back, WALKER, 3.5, 1.0, 1.5, 3.5, 2.0, 6.5);
        assertFalse(jumped.path().isPartial(), "a body that can jump gets up from the back");
        assertEquals(1, jumped.path().count(NavPath.JUMP));
    }

    @Test
    void aFenceIsHigherThanAJump() {
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 5, 1, 40, FENCE);
        NavPathfinder.Result result = find(world, WALKER, 0.5, 0.5, 10.5, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status(), "a fence line with no gap cannot be crossed");
    }

    @Test
    void threeBlocksAreDroppedAndFourAreNot() {
        NavTestWorld three = new NavTestWorld().ground().fill(-8, 1, -8, 4, 3, 40, STONE); // a platform 3 high
        NavPath down = find(three, WALKER, 0.5, 4.0, 0.5, 8.5, 1.0, 0.5).path();
        assertFalse(down.isPartial());
        assertEquals(1, down.count(NavPath.DROP));
        NavTestWorld four = new NavTestWorld().ground().fill(-8, 1, -8, 4, 4, 40, STONE);
        NavPathfinder.Result refused = find(four, WALKER, 0.5, 5.0, 0.5, 8.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, refused.status(), "four blocks is past the safe fall");
        NavPath edge = refused.path();
        assertEquals(5.0, edge.y(edge.size() - 1), 1.0E-9, "still up on the platform");
    }

    @Test
    void aLowCeilingStopsATallBody() {
        // a tunnel through a wall, its roof 1.5 above the floor: 0.8 × 1.9 does not fit
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 3, 40, STONE)
                .set(5, 1, 0, 0L)
                .set(5, 2, 0, NavBlockInfo.of(NavBlockInfo.SOLID, 16, 8) | NavBlockInfo.COLLIDES);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 0.5, 0.5, 10.5, 0.5).status());
        world.set(5, 2, 0, 0L);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(world, WALKER, 0.5, 0.5, 10.5, 0.5).status(),
                "two blocks of room is enough");
    }

    // ---- what the ground is ----

    @Test
    void lavaIsNeverWalkedAndWalkedAroundWhenItCanBe() {
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -2, 5, 1, 2, LAVA);
        NavPath path = find(world, WALKER, 0.5, 0.5, 10.5, 0.5).path();
        assertFalse(path.isPartial());
        for (int i = 0; i < path.size(); i++) {
            assertFalse(Math.abs(path.x(i) - 5.5) < 0.1 && Math.abs(path.z(i)) < 3, "stepped in the lava at " + i);
        }
        // across the whole map, there is no way round, and nothing makes the lava a way across: the filter
        // excludes it, whatever the danger beside it costs
        NavTestWorld river = new NavTestWorld().ground().fill(5, 1, -8, 5, 1, 40, LAVA);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(river, WALKER, 0.5, 0.5, 10.5, 0.5).status());
    }

    /** Water six sixteenths deep: walked in, not swum, and dear by vanilla's malus. */
    private static final long SHALLOW = NavBlockInfo.withDanger(
            NavBlockInfo.withFluid(NavBlockInfo.of(NavBlockInfo.PLANT, 0, 0), NavBlockInfo.FLUID_WATER, 6),
            NavBlockInfo.DANGER_WATER);

    @Test
    void shallowWaterIsAvoidedWhenThereIsAWayRound() {
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -2, 5, 1, 2, SHALLOW);
        NavPath path = find(world, WALKER, 0.5, 0.5, 10.5, 0.5).path();
        assertFalse(path.isPartial());
        for (int i = 0; i < path.size(); i++) {
            assertFalse(Math.abs(path.x(i) - 5.5) < 0.1 && Math.abs(path.z(i)) < 3, "waded at " + i);
        }
        // and the same puddle costing nothing extra is walked straight through: the detour was the water's price
        NavQueryFilter free = NavQueryFilter.defaults().toBuilder()
                .cost(NavAreas.WATER, 1f)
                .cost(NavAreas.WATER_BORDER, 1f)
                .build();
        NavPath through = find(world, WALKER, free, 0.5, 0.5, 10.5, 0.5, 1.0).path();
        boolean waded = false;
        for (int i = 0; i < through.size(); i++) {
            waded |= Math.abs(through.x(i) - 5.5) < 0.1 && Math.abs(through.z(i) - 0.5) < 0.1;
        }
        assertTrue(waded, "straight through the water when it is no dearer than ground");
        assertEquals(0, through.count(NavPath.SWIM), "walked, not swum: six sixteenths is no swimming depth");
    }

    @Test
    void deepWaterIsSwumBySwimmersOnly() {
        NavTestWorld world = new NavTestWorld().ground();
        // a channel across the whole map, two blocks of water deep; its far bank lies a block lower, level with
        // the floor of the water's own block — a beach, walked out onto
        world.fill(5, -1, -8, 7, 0, 40, WATER)
                .fill(5, -2, -8, 7, -2, 40, STONE)
                .fill(8, 0, -8, 40, 0, 40, 0L)
                .fill(8, -1, -8, 40, -1, 40, STONE);
        NavPath swum = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 0.0, 0.5).path();
        assertFalse(swum.isPartial(), "a swimmer crosses");
        assertTrue(swum.count(NavPath.SWIM) > 0);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, PLAIN, 0.5, 1.0, 0.5, 10.5, 0.0, 0.5).status(),
                "a body that cannot swim does not");
    }

    @Test
    void aSwimmerClimbsOutOntoABankLevelWithTheWaterButNotOneHigher() {
        // the same channel with both banks level with the water (their tops the water block's top): the near one is
        // dropped from, the far one climbed out onto as vanilla's swimmer does (SwimmingMode.climbOut, doc 50
        // §4.10 ②) — a walk out of the water, sixteen up, that costs a jump's air time
        NavTestWorld world = new NavTestWorld().ground();
        world.fill(5, -1, -8, 7, 0, 40, WATER).fill(5, -2, -8, 7, -2, 40, STONE);
        NavPathfinder.Result across = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, across.status(), "out onto the far bank");
        NavPath path = across.path();
        assertTrue(path.count(NavPath.SWIM) > 0, "having swum the channel");
        int out = -1;
        for (int i = 1; i < path.size(); i++) {
            if (path.kind(i - 1) == NavPath.SWIM && path.kind(i) != NavPath.SWIM) {
                out = i;
            }
        }
        assertTrue(out > 0, "a move out of the water");
        assertEquals(NavPath.WALK, path.kind(out), "climbed out is walked — the follower swims on at the bank and up");
        assertEquals(
                16.0,
                (path.y(out) - path.y(out - 1)) * 16.0,
                1.0E-6,
                "sixteen up, from the floor of the water's block");
        // the bank beside the water is the water's border, which costs nine times (vanilla's malus 8)
        assertEquals(
                9f * 20f / 4.317f + 6f,
                path.costAt(out) - path.costAt(out - 1),
                1.0E-3f,
                "a block's walk on the water's border and a jump's air time");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER.withSwimExit(NavAgent.NO_SWIM_EXIT), 0.5, 1.0, 0.5, 10.5, 1.0, 0.5)
                        .status(),
                "a body that does not climb out of water does not get out there");
        // a bank a block above the water is more than the climb out reaches
        world.fill(8, 1, -8, 40, 1, 40, STONE);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 2.0, 0.5).status(),
                "not onto one a block higher");
    }

    @Test
    void aVineOverTheWaterIsNeitherABankNorAWall() {
        // the same channel with vines hanging over all of it, their lowest a block above the water: no bank to climb
        // out onto, and nothing at all to a body that cannot hold on to them — it drops through them
        // into the water from the near bank, swims under them, and climbs out onto the far one
        long vine = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 0, 0);
        NavTestWorld world = new NavTestWorld().ground();
        world.fill(5, -1, -8, 7, 0, 40, WATER).fill(5, -2, -8, 7, -2, 40, STONE).fill(5, 1, -8, 7, 1, 40, vine);
        NavAgent swimsOnly = WALKER.withCapabilities(NavCapabilities.SWIM);
        NavPathfinder.Result across = find(world, swimsOnly, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, across.status(), "in under the vines and across");
        assertTrue(across.path().count(NavPath.SWIM) > 0, "swum");
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(world, swimsOnly, 6.5, 0.0, 0.5, 10.5, 1.0, 0.5).status(),
                "and from the water under them");
        // a body that does climb sees the vines — but a vine hanging over the next column is no bank to climb out
        // onto: grabbing one from the water is nothing the mover does
        NavPathfinder.Result climber = find(world, WALKER, 6.5, 0.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, climber.status(), "a climber swims out from under them too");
        assertEquals(0, climber.path().count(NavPath.CLIMB), "out onto the far bank, not up a hanging vine");
    }

    @Test
    void aCobwebAtHeadHeightCostsATallBodyAndNotAShortOne() {
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        // a corridor along x, one wide, walls either side; a cobweb hangs a block up in the middle of it
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(-8, 1, 1, 40, 3, 1, STONE)
                .fill(-8, 1, -1, 40, 3, -1, STONE)
                .set(5, 2, 0, cobweb);
        NavPath tall = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).path();
        NavPath shortBody = find(world, WALKER.withSize(0.8f, 14f / 16f), 0.5, 1.0, 0.5, 10.5, 1.0, 0.5)
                .path();
        assertFalse(tall.isPartial());
        assertFalse(shortBody.isPartial());
        assertEquals(10 * 20f / 4.317f, shortBody.cost(), 0.01f, "under it at walking pace");
        assertEquals(13 * 20f / 4.317f, tall.cost(), 0.01f, "through it at a quarter of the pace for the one block");
    }

    // ---- ladders ----

    @Test
    void aLadderIsClimbedByAClimberOnly() {
        // a wall three high along x = 5 with a ladder on its near side, a floor on top beyond it
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 40, 3, 40, STONE).fill(4, 1, 0, 4, 3, 0, LADDER);
        NavPath climbed = find(world, WALKER, 0.5, 1.0, 0.5, 8.5, 4.0, 0.5).path();
        assertFalse(climbed.isPartial(), "up the ladder and onto the top");
        assertTrue(climbed.count(NavPath.CLIMB) >= 2);
        NavPathfinder.Result plain = find(world, PLAIN, 0.5, 1.0, 0.5, 8.5, 4.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, plain.status());
    }

    // ---- doors ----

    @Test
    void aShutDoorIsOpenedByThoseWhoCanAndAnIronOneByNobody() {
        long door = NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.DOOR, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND,
                3); // facing east: walked through along x
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 3, 40, STONE)
                .set(5, 1, 0, door)
                .set(5, 2, 0, door | NavBlockInfo.UPPER);
        NavPath through = find(world, WALKER, 0.5, 0.5, 10.5, 0.5).path();
        assertFalse(through.isPartial());
        assertEquals(1, through.count(NavPath.DOOR), "into the doorway");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, PLAIN, 0.5, 0.5, 10.5, 0.5).status(),
                "a body that does not open doors stays this side");
        long iron = door & ~NavBlockInfo.BY_HAND;
        world.set(5, 1, 0, iron).set(5, 2, 0, iron | NavBlockInfo.UPPER);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 0.5, 0.5, 10.5, 0.5).status(),
                "an iron door opens for nobody's hand");
    }

    // ---- what the search cannot know, or cannot afford ----

    @Test
    void aGoalOnGroundNotBuiltIsHeadedForAsFarAsTheBuiltGroundGoes() {
        // doc 50 §5.8: ground nobody has built is not ground known to have no floor. Unreal refuses such an end (its
        // bRequireNavigableEndLocation); we head for it — on the path that goes on into it, as far as it is built
        NavTestWorld world = new NavTestWorld().ground();
        world.maxSx = 0; // nothing known east of x = 15
        NavPathQuery query = NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 30.5, 1.0, 0.5);
        NavPathfinder.Result result = new NavPathfinder().find(world, query);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status(), "headed for, not refused");
        assertTrue(result.metUnknown(), "and it says the data was not there to know");
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "its way goes on into the ground not built");
        assertEquals(15.5, path.x(path.size() - 1), 1.0E-9, "as far as is known");
        boolean dependsOnIt = false;
        for (int i = 0; i < path.sectionCount(); i++) {
            dependsOnIt |= path.sectionKey(i) == NavSection.key(1, 0, 0) && path.sectionVersion(i) == NavPath.UNBUILT;
        }
        assertTrue(dependsOnIt, "it depends on the section it goes on into, as not built: built, that is a change");
        NavPath straight = new NavPathSmoother().smooth(world, WALKER, NavQueryFilter.defaults(), path);
        boolean stillDepends = false;
        for (int i = 0; i < straight.sectionCount(); i++) {
            stillDepends |=
                    straight.sectionKey(i) == NavSection.key(1, 0, 0) && straight.sectionVersion(i) == NavPath.UNBUILT;
        }
        assertTrue(straight.isFrontier() && stillDepends, "and straightened, still so");
        NavPathfinder.Result whole = new NavPathfinder()
                .find(world, query.withAllowPartialPaths(false).withRecordExplored(true));
        assertEquals(
                NavPathfinder.Status.FAIL,
                whole.status(),
                "a query that takes no partial path fails, rather than" + " refuse an end it cannot know");
        assertNull(
                whole.explored(),
                "and without a search: none could end whole while nobody knows the goal's ground" + " (review C6)");
        assertFalse(new NavPathfinder().testPath(world, query), "and there is no whole path to test for");
    }

    /**
     * Up a stair into ground not built yet, the section at the body's own height built beside it: the way goes on into
     * the one above — what the column was looked through for a floor found not built (doc 50 §5.8).
     */
    @Test
    void aWayUpIntoGroundNotBuiltIsHeadedOnTo() {
        // a floor at y 59 west of x 11, then steps a block high each: the third stands at 63, the top of what is built
        // (sections up to y 63); the plateau past it, at 64, is not
        NavTestWorld world = new NavTestWorld()
                .fill(-8, 59, -8, 10, 59, 8, STONE)
                .fill(11, 59, -8, 11, 60, 8, STONE)
                .fill(12, 59, -8, 12, 61, 8, STONE)
                .fill(13, 59, -8, 13, 62, 8, STONE)
                .fill(14, 59, -8, 40, 63, 8, STONE);
        NavPathfinder.Result result = find(world, WALKER, 0.5, 60.0, 0.5, 30.5, 64.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, up into ground not built");
        assertEquals(13.5, path.x(path.size() - 1), 1.0E-9, "from the top step there is");
        assertEquals(63.0, path.y(path.size() - 1), 1.0E-9);
    }

    /** A body wider than a block goes on into ground not built yet as a narrow one does (doc 50 §5.8). */
    @Test
    void aWideBodyHeadsOnIntoGroundNotBuiltToo() {
        NavTestWorld world = new NavTestWorld().ground();
        world.maxSx = 0; // nothing known east of x = 15
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        NavPathfinder.Result result =
                new NavPathfinder().find(world, NavPathQuery.of(wide, 1.0, 1.0, 1.0, 30.0, 1.0, 1.0));
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, through ground not built");
        // its footprint over x 14 and 15, the last columns built: on from there, not a column short
        assertEquals(15.0, path.x(path.size() - 1), 1.0E-9, "from the last place it stands on built ground");
    }

    /**
     * Up a slope into ground not built yet, for a body two blocks wide: on into the section above, as a narrow body
     * goes (doc 50 §5.8). Its way on once looked at its own height only, and stopped at the top of what is built.
     */
    @Test
    void aWideBodyGoesUpIntoGroundNotBuiltToo() {
        // half a block a column from 60 at x 10: stood on at 63.5 by x 17, the top of what is built (sections up to
        // y 63); the plateau past it, at 64, is not
        NavTestWorld world = new NavTestWorld()
                .fill(-8, 59, -8, 40, 59, 8, STONE)
                .fill(11, 60, -8, 11, 60, 8, NavTestWorld.BOTTOM_SLAB)
                .fill(12, 60, -8, 40, 60, 8, STONE)
                .fill(13, 61, -8, 13, 61, 8, NavTestWorld.BOTTOM_SLAB)
                .fill(14, 61, -8, 40, 61, 8, STONE)
                .fill(15, 62, -8, 15, 62, 8, NavTestWorld.BOTTOM_SLAB)
                .fill(16, 62, -8, 40, 62, 8, STONE)
                .fill(17, 63, -8, 17, 63, 8, NavTestWorld.BOTTOM_SLAB)
                .fill(18, 63, -8, 40, 63, 8, STONE);
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        NavPathfinder.Result result =
                new NavPathfinder().find(world, NavPathQuery.of(wide, 1.0, 60.0, 1.0, 30.0, 64.0, 1.0));
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, up into ground not built");
        // which top step it goes on from is a tie the cost sums break: what it goes on into is the point
        assertEquals(4, unbuiltSectionY(path), "into the section above");
    }

    /** Down a slope into ground not built yet, for a body two blocks wide: on into the section below. */
    @Test
    void aWideBodyGoesDownIntoGroundNotBuiltToo() {
        // half a block a column down from -28 at x 10: -32 by x 18, the foot of what is built (sections down to
        // y -32); the floor past it, at -32.5, is not
        NavTestWorld world = new NavTestWorld().fill(-8, -40, -8, 10, -29, 8, STONE);
        for (int x = 11; x <= 40; x++) {
            double stand = -28 - 0.5 * Math.min(x - 10, 9);
            int top = (int) Math.floor(stand) - 1;
            world.fill(x, -40, -8, x, top, 8, STONE);
            if (stand != Math.floor(stand)) {
                world.fill(x, top + 1, -8, x, top + 1, 8, NavTestWorld.BOTTOM_SLAB);
            }
        }
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        NavPathfinder.Result result =
                new NavPathfinder().find(world, NavPathQuery.of(wide, 1.0, -28.0, 1.0, 30.0, -32.5, 1.0));
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, down into ground not built");
        assertEquals(-3, unbuiltSectionY(path), "into the section below");
    }

    /**
     * Off a cliff, for a wide body that drops a long way: on into the nearest section below that is not built, not the
     * farthest it could drop into — that one is out of the way a search goes on through ground not built, a section
     * up or down from the start's and the goal's (doc 50 §5.8).
     */
    @Test
    void aWideBodyThatDropsFarGoesOnIntoTheNearestSectionBelow() {
        // two ledges at -28, a gap between them down to nothing built (sections from y -32 down are not)
        NavTestWorld world =
                new NavTestWorld().fill(-8, -29, -8, 10, -29, 8, STONE).fill(28, -29, -8, 40, -29, 8, STONE);
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        wide = wide.withReach(wide.step16(), wide.jump16(), 32 * 16);
        NavPathfinder.Result result =
                new NavPathfinder().find(world, NavPathQuery.of(wide, 1.0, -28.0, 1.0, 30.0, -28.0, 1.0));
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, down off the ledge into ground not built");
        assertEquals(-3, unbuiltSectionY(path), "into the section right below");
    }

    /** The height, in sections, of the section not built yet a frontier path goes on into. */
    private static int unbuiltSectionY(NavPath path) {
        for (int i = 0; i < path.sectionCount(); i++) {
            if (path.sectionVersion(i) == NavPath.UNBUILT) {
                return NavSection.keyY(path.sectionKey(i));
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * A search out of nodes on its way through ground not built yet goes on along the best guess it had open — a
     * frontier path — not back to the built ground nearest the goal, which round a wall is its foot (doc 50 §5.8).
     */
    @Test
    void aSearchOutOfNodesInGroundNotBuiltGoesOnAlongItsBestGuess() {
        NavTestWorld world = new NavTestWorld().fill(-40, 0, -40, 600, 0, 40, STONE);
        world.maxSx = 0; // nothing known east of x = 15; the goal far beyond
        NavQueryFilter tight =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(5).build();
        NavPathfinder.Result result = find(world, WALKER, tight, 0.5, 1.0, 0.5, 500.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        assertTrue(result.path().isFrontier(), "the way on it guessed at, out of nodes before the goal");
    }

    /**
     * A goal in built ground behind a wall the built ground does not get round, by unbuilt ground: the search in built
     * ground cannot reach it, so a second goes on through what is not built — round the wall's end (doc 50 §5.8;
     * nothing else tests that second search). With all of the ground round the goal built, there is nothing to guess
     * at, and no second search.
     */
    @Test
    void aGoalTheBuiltGroundCannotReachIsSearchedForAgainThroughGroundNotBuilt() {
        NavTestWorld world =
                new NavTestWorld().fill(-40, 0, -40, 100, 0, 100, STONE).fill(20, 1, -40, 20, 4, 31, STONE);
        world.maxSx = 1;
        world.maxSz = 1;
        NavPathfinder.Result result = find(world, WALKER, 0.5, 1.0, 0.5, 25.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, through ground not built, to a goal that is built");
        assertTrue(Math.abs(path.z(path.size() - 1)) > 25, "round the wall's end: " + path.z(path.size() - 1));

        NavTestWorld walled = new NavTestWorld()
                .fill(-40, 0, -40, 100, 0, 100, STONE)
                .fill(20, 1, -40, 20, 4, 63, STONE); // every section round the goal's built: x, z in [−32, 63]
        NavPathfinder.Result control = find(walled, WALKER, 0.5, 1.0, 0.5, 25.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, control.status());
        assertFalse(control.path().isFrontier(), "as near as there is a way, and no guess");
        // and no second search: the first stops at its budget, the 4992 cells west of the wall more than it — a second
        // would have gone through them all, and more (a frontier never comes of it either way)
        assertEquals(NavQueryFilter.defaults().maxSearchNodes(), control.path().explored(), "one search");

        // on the server's own thread, one budget for both searches: the first went through the 3328 cells west of the
        // wall, more than half of it — the second would not get past them — so there is none
        NavPathfinder serverThread = new NavPathfinder();
        serverThread.setOptimisticNodes(1);
        NavPathfinder.Result spare = serverThread.find(world, NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 25.5, 1.0, 0.5));
        assertEquals(NavPathfinder.Status.PARTIAL, spare.status());
        assertFalse(spare.path().isFrontier(), "as near as there is a way, the budget spent");
        assertEquals(3328, spare.path().explored(), "the first search's, all of the ground it could reach");
    }

    /**
     * An end just past a ledge's edge is the ledge's, a start there too — Unreal puts both ends of a search on the mesh
     * within its query extent ({@code findNearestPoly}, {@code DefaultQueryExtent} 50, 50, 250): a body held up by a
     * ledge's edge, its middle over a three-block drop (on the obstacle course a body following somebody who stood there
     * gave up). Nothing within the extent is still nothing.
     */
    @Test
    void anEndJustPastALedgesEdgeIsTheLedges() {
        // a ledge three blocks over the ground, x 5..12, its top at 4; past its east edge the ground is at 1
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 12, 3, 40, STONE);
        NavPathfinder.Result to = find(world, WALKER, 8.5, 4.0, 0.5, 13.05, 4.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, to.status(), "the goal is the ledge's edge");
        NavPath path = to.path();
        assertEquals(4.0, path.y(path.size() - 1), 1.0E-9, "on the ledge, not the ground below");
        NavPathfinder.Result from = find(world, WALKER, 13.05, 4.0, 0.5, 8.5, 4.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, from.status(), "and a body standing there finds its way back");
        // three over the ground and more than half a block from the ledge: nothing within the extent
        assertEquals(
                NavPathfinder.Status.NO_END,
                find(world, WALKER, 8.5, 4.0, 0.5, 14.5, 4.0, 0.5).status());
    }

    @Test
    void aGoalOverBuiltGroundWithNoFloorIsStillNoEnd() {
        // built out to x = 63, the stone ends at x = 40: known to have no floor — Unreal's NO_END, as ever
        NavTestWorld world = new NavTestWorld().ground();
        NavPathfinder.Result result = find(world, WALKER, 0.5, 1.0, 0.5, 50.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.NO_END, result.status());
    }

    /**
     * A wall across the way, longer than the ground built round the body: a search that stopped where it got closest
     * would stop at its foot — as vanilla's mobs do — and never find the way round, out of sight. Taking the ground not
     * built as walkable, the way goes along the wall to where the built ground ends, to go round there (doc 50 §5.8).
     */
    @Test
    void aWallLongerThanTheBuiltGroundIsHeadedRoundNotStoppedAt() {
        NavTestWorld world =
                new NavTestWorld().fill(-40, 0, -40, 100, 0, 100, STONE).fill(20, 1, -40, 20, 4, 31, STONE);
        world.maxSx = 1; // built for x in [−32, 31]
        world.maxSz = 1; // and z in [−32, 31]: the wall runs the built ground's length and on to the north (−z)
        NavPathfinder.Result result = find(world, WALKER, 0.5, 1.0, 0.5, 60.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavPath path = result.path();
        assertTrue(path.isFrontier(), "a way on, through ground not built");
        double endX = path.x(path.size() - 1);
        double endZ = path.z(path.size() - 1);
        assertTrue(
                endX < 20 && Math.abs(endZ) > 25,
                String.format(
                        Locale.ROOT,
                        "along the wall to the end of what is"
                                + " built, to go round — not at its foot, where it is nearest the goal: ends at (%.1f, %.1f)",
                        endX,
                        endZ));
    }

    /**
     * A goal in built ground at its edge, reached through built ground the long way round: that way is taken, however
     * much shorter a guess through ground not built would be. The guess is for a goal built ground does not reach.
     */
    @Test
    void aWayThroughBuiltGroundIsTakenOverAShorterGuessThroughGroundNotBuilt() {
        NavTestWorld world =
                new NavTestWorld().fill(-40, 0, -40, 100, 0, 100, STONE).fill(-20, 1, 20, 31, 4, 20, STONE);
        world.maxSx = 1;
        world.maxSz = 1;
        // the goal by the built ground's south-east corner (+z is south), behind the wall: round its west end through
        // what is built, or — shorter, as a guess — east off the built ground and back
        NavPathfinder.Result result = find(world, WALKER, 0.5, 1.0, 0.5, 25.5, 1.0, 28.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "the whole way, through built ground");
        NavPath path = result.path();
        assertFalse(path.isFrontier());
        double west = Double.MAX_VALUE;
        for (int i = 0; i < path.size(); i++) {
            west = Math.min(west, path.x(i));
        }
        assertTrue(west < -20, "round the wall's west end: " + west);
    }

    @Test
    void aSearchThatRunsOutOfNodesSettlesForTheClosest() {
        NavTestWorld world = new NavTestWorld().ground();
        NavQueryFilter tight =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(5).build();
        NavPathfinder.Result result = find(world, WALKER, tight, 0.5, 0.5, 30.5, 0.5, 1.0);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        assertTrue(result.path().explored() <= 5);
        assertTrue(result.path().x(result.path().size() - 1) > 0.5, "it got somewhere");
    }

    @Test
    void aStartOnNothingIsSaidSo() {
        NavTestWorld world = new NavTestWorld();
        assertEquals(
                NavPathfinder.Status.NO_START,
                find(world, WALKER, 0.5, 0.5, 5.5, 0.5).status());
    }

    // ---- what is under a higher floor is not hidden by it ----

    @Test
    void aShutGateIsOpenedByThoseWhoCanNotJumpedOnto() {
        // a fence line across the map with a shut gate in it, facing east: passed along x
        long gate = NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.GATE, 24, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 3);
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 5, 1, 40, FENCE).set(5, 1, 0, gate);
        NavPathfinder.Result opened = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, opened.status(), "through the gate: its top hides nothing");
        assertEquals(1, opened.path().count(NavPath.DOOR), "the gate is opened on the way");
        NavAgent noGates = WALKER.without(NavCapabilities.OPEN_GATES);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, noGates, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "a body that does not open gates stays this side");
        // an add-on's gate kept for redstone: nobody's hand opens it
        world.set(5, 1, 0, gate & ~NavBlockInfo.BY_HAND);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "a gate that does not open by hand stays shut to everyone");
    }

    @Test
    void aLadderIsWalkedIntoAtItsFootNotJumpedAt() {
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 40, 3, 40, STONE).fill(4, 1, 0, 4, 3, 0, LADDER);
        NavAgent climberWhoCannotJump = PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.CLIMB);
        NavPathfinder.Result up = find(world, climberWhoCannotJump, 0.5, 1.0, 0.5, 8.5, 4.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), "into the ladder at its foot, and up");
        assertEquals(0, up.path().count(NavPath.JUMP));
        NavAgent jumperWhoCannotClimb = WALKER.without(NavCapabilities.CLIMB);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, jumperWhoCannotClimb, 0.5, 1.0, 0.5, 8.5, 4.0, 0.5).status(),
                "a body that does not climb does not get up the ladder, jumping or not");
    }

    @Test
    void aShortBodyWalksUnderWhatATallOneCannot() {
        // a corridor along x, one wide, with a bottom slab hanging at a tall body's chest
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(-8, 1, 1, 40, 3, 1, STONE)
                .fill(-8, 1, -1, 40, 3, -1, STONE)
                .set(5, 2, 0, NavTestWorld.BOTTOM_SLAB);
        NavAgent small = WALKER.withSize(0.8f, 15f / 16f);
        NavPathfinder.Result under = find(world, small, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, under.status(), "under the slab, a block of room is enough");
        assertEquals(0, under.path().count(NavPath.JUMP), "walked, not jumped onto the slab and off again");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "too tall to pass under, and the slab's top is out of reach");
    }

    // ---- water deep enough to go under ----

    /** Ground at y = 0; a channel x 5..7 three blocks of water deep, its banks level with its bottom. */
    private static NavTestWorld deepChannel() {
        return new NavTestWorld().ground().fill(5, 1, -8, 7, 3, 40, WATER);
    }

    @Test
    void aSwimmerCrossesDeepWaterAtItsSurfaceNotAlongItsBottom() {
        NavPathfinder.Result crossed = find(deepChannel(), WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        NavPath path = crossed.path();
        assertTrue(path.count(NavPath.SWIM) > 0, "it swims");
        for (int i = 0; i < path.size(); i++) {
            if (path.x(i) > 5 && path.x(i) < 8) {
                assertEquals(3.0, path.y(i), 1.0E-9, "at the surface, not three blocks under it, at point " + i);
            }
        }
    }

    @Test
    void walkingUnderwaterIsWhatTheCapabilitySays() {
        NavAgent wader = PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.WALK_UNDERWATER);
        NavPathfinder.Result walked = find(deepChannel(), wader, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, walked.status(), "across the bottom, head under");
        assertEquals(0, walked.path().count(NavPath.SWIM), "walked, not swum");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(deepChannel(), PLAIN, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "a body that neither swims nor walks under water does not cross");
    }

    // ---- more of what a body can and cannot do ----

    private static long oakDoor(int facing, boolean open) {
        return NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.DOOR, 16, 0)
                        | NavBlockInfo.COLLIDES
                        | NavBlockInfo.BY_HAND
                        | (open ? NavBlockInfo.OPEN : 0L),
                facing);
    }

    @Test
    void aDoorwaysCostIsAFiltersToSet() {
        // a wall across the map at x = 5, its only way through an open oak door
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 3, 40, STONE)
                .set(5, 1, 0, oakDoor(3, true))
                .set(5, 2, 0, oakDoor(3, true) | NavBlockInfo.UPPER);
        NavQueryFilter defaults = NavQueryFilter.defaults();
        float block = 20f / WALKER.walkSpeed();
        NavPath plain = find(world, WALKER, 0.5, 0.5, 10.5, 0.5).path();
        NavPath dear = find(
                        world,
                        WALKER,
                        defaults.toBuilder().cost(NavAreas.DOORWAY, 3f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(plain.cost() + 2f * block, dear.cost(), 1.0E-3f, "the doorway's block at three times the time");
        NavPath entered = find(
                        world,
                        WALKER,
                        defaults.toBuilder().entering(NavAreas.DOORWAY, 7f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(plain.cost() + 7f, entered.cost(), 1.0E-3f, "and seven ticks for stepping into it, once");
        NavQueryFilter noDoorways =
                defaults.toBuilder().exclude(NavAreas.DOORWAY).build();
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, noDoorways, 0.5, 0.5, 10.5, 0.5, 1.0).status(),
                "with doorways excluded, an open door is not gone through");

        world.set(5, 1, 0, oakDoor(3, false)).set(5, 2, 0, oakDoor(3, false) | NavBlockInfo.UPPER);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, noDoorways, 0.5, 0.5, 10.5, 0.5, 1.0).status(),
                "nor one it could open");
        NavPath opened = find(world, WALKER, 0.5, 0.5, 10.5, 0.5).path();
        NavPath openedDear = find(
                        world,
                        WALKER,
                        defaults.toBuilder().cost(NavAreas.DOORWAY, 3f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(1, opened.count(NavPath.DOOR));
        assertTrue(
                openedDear.cost() > opened.cost() + 2f * block,
                "a door opened is a doorway too: " + openedDear.cost() + " against " + opened.cost());
    }

    @Test
    void theBottomsCostIsAFiltersToSetAndTheWorseOfItAndTheWaters() {
        NavAgent wader = PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.WALK_UNDERWATER);
        NavQueryFilter defaults = NavQueryFilter.defaults();
        float block = 20f / wader.walkSpeed();
        NavPath walked =
                find(deepChannel(), wader, defaults, 0.5, 0.5, 10.5, 0.5, 1.0).path();
        assertEquals(0, walked.count(NavPath.SWIM), "walked along the bottom");
        NavPath dear = find(
                        deepChannel(),
                        wader,
                        defaults.toBuilder().cost(NavAreas.UNDERWATER, 20f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(
                walked.cost() + 3f * 11f * block,
                dear.cost(),
                1.0E-2f,
                "three blocks of the bottom at twenty times the time, where the water's own was nine");
        NavPath cheaper = find(
                        deepChannel(),
                        wader,
                        defaults.toBuilder().cost(NavAreas.UNDERWATER, 2f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(walked.cost(), cheaper.cost(), 1.0E-3f, "the worse of the two: the water's nine stands");
        NavPath entered = find(
                        deepChannel(),
                        wader,
                        defaults.toBuilder()
                                .cost(NavAreas.UNDERWATER, 20f)
                                .entering(NavAreas.UNDERWATER, 15f)
                                .build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(dear.cost() + 15f, entered.cost(), 1.0E-2f, "and fifteen ticks for going under, once");
        NavPath enteredCheap = find(
                        deepChannel(),
                        wader,
                        defaults.toBuilder().entering(NavAreas.UNDERWATER, 15f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(
                walked.cost() + 15f,
                enteredCheap.cost(),
                1.0E-2f,
                "going under is paid however much the water costs: a situation's entering cost always counts");

        NavPath swum =
                find(deepChannel(), WALKER, defaults, 0.5, 0.5, 10.5, 0.5, 1.0).path();
        NavPath swumDear = find(
                        deepChannel(),
                        WALKER,
                        defaults.toBuilder().cost(NavAreas.UNDERWATER, 20f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertTrue(swum.count(NavPath.SWIM) > 0);
        assertEquals(swum.cost(), swumDear.cost(), 1.0E-3f, "a swimmer swims it: the bottom's cost is not its");
    }

    @Test
    void aSwimmerJumpsUpIntoWaterItSwims() {
        // a pool whose bed is a block above the ground, across the whole map: jumped up into, swum, dropped out of —
        // a jump into water a body swims is no walk along the bottom
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 7, 1, 40, STONE).fill(5, 2, -8, 7, 2, 40, WATER);
        NavPathfinder.Result across = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, across.status(), "up into the pool and across");
        assertTrue(
                across.path().count(NavPath.JUMP) > 0 && across.path().count(NavPath.SWIM) > 0,
                "jumped in and swum: " + describe(across.path()));
    }

    @Test
    void theBottomIsWalkedHeadOutTooAndNeverPastTheWatersOwnExclusion() {
        NavAgent wader = PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.WALK_UNDERWATER);
        NavQueryFilter defaults = NavQueryFilter.defaults();
        NavQueryFilter dear =
                defaults.toBuilder().cost(NavAreas.UNDERWATER, 20f).build();
        float block = 20f / wader.walkSpeed();
        // water a block deep over the ground: deep enough to swim in, not to go under — waded by a body that does not
        // swim, along the bottom with its head out
        NavTestWorld shallow = new NavTestWorld().ground().fill(5, 1, -8, 7, 1, 40, WATER);
        NavPath waded = find(shallow, wader, defaults, 0.5, 0.5, 10.5, 0.5, 1.0).path();
        assertEquals(0, waded.count(NavPath.SWIM), "waded");
        assertEquals(
                waded.cost() + 3f * 11f * block,
                find(shallow, wader, dear, 0.5, 0.5, 10.5, 0.5, 1.0).path().cost(),
                1.0E-2f,
                "the bottom's cost, head out as under");
        // two blocks wide: its footprint is in the water as a small body is
        NavAgent wide = wader.withSize(1.4f, 1.9f);
        NavPath wideWaded =
                find(shallow, wide, defaults, 0.5, 0.5, 10.5, 0.5, 1.0).path();
        NavPath wideDear = find(shallow, wide, dear, 0.5, 0.5, 10.5, 0.5, 1.0).path();
        assertTrue(
                wideDear.cost() > wideWaded.cost() + 2f * 11f * block,
                "and a big body pays it too: " + wideDear.cost() + " against " + wideWaded.cost());
        NavPath wideEntered = find(
                        shallow,
                        wide,
                        dear.toBuilder().entering(NavAreas.UNDERWATER, 15f).build(),
                        0.5,
                        0.5,
                        10.5,
                        0.5,
                        1.0)
                .path();
        assertEquals(
                wideDear.cost() + 15f,
                wideEntered.cost(),
                1.0E-2f,
                "going in once is paid once, by the ground its whole footprint was on (§5.10 review S4)");
        // starting astride the bank, one column already in the water: it is in it from the start, as its footprint is
        NavQueryFilter enteringOnly =
                defaults.toBuilder().entering(NavAreas.UNDERWATER, 15f).build();
        assertEquals(
                find(shallow, wide, defaults, 5.0, 1.0, 1.0, 12.0, 1.0, 1.0)
                        .path()
                        .cost(),
                find(shallow, wide, enteringOnly, 5.0, 1.0, 1.0, 12.0, 1.0, 1.0)
                        .path()
                        .cost(),
                1.0E-2f,
                "a big body that starts in the water does not go in again (§5.10 second review 2)");

        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(
                                deepChannel(),
                                wader,
                                defaults.toBuilder().exclude(NavAreas.WATER).build(),
                                0.5,
                                0.5,
                                10.5,
                                0.5,
                                1.0)
                        .status(),
                "water a filter keeps out of is kept out of along its bottom too");
    }

    @Test
    void aFilterSaysWhereABodyMayGoNotWhatItDoes() {
        NavQueryFilter defaults = NavQueryFilter.defaults();
        // a platform three blocks up, its east face hung with vines all along: the only way down is a climb, or a fall
        long vine = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 0, 0);
        NavTestWorld cliff =
                new NavTestWorld().ground().fill(-8, 1, -8, 4, 3, 40, STONE).fill(5, 1, -8, 5, 3, 40, vine);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(cliff, WALKER, 0.5, 4.0, 0.5, 10.5, 1.0, 0.5).status(),
                "a climber climbs down");
        NavQueryFilter noClimbing = defaults.toBuilder().exclude(NavAreas.CLIMB).build();
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(cliff, WALKER, noClimbing, 0.5, 4.0, 0.5, 10.5, 1.0, 0.5).status(),
                "kept out of climbing, a climber is not sent down past the vines — it would catch hold of them");
        NavPathfinder.Result fallen = find(cliff, WALKER.without(NavCapabilities.CLIMB), 0.5, 4.0, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, fallen.status(), "a body that cannot climb falls past them");
        assertTrue(fallen.path().count(NavPath.DROP) > 0);
        // the other way: vines hanging down a platform's west face to a block above the ground — caught by a jump
        NavTestWorld wall =
                new NavTestWorld().ground().fill(6, 1, -8, 40, 4, 40, STONE).fill(5, 2, -8, 5, 4, 40, vine);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(wall, WALKER, 0.5, 1.0, 0.5, 10.5, 5.0, 0.5).status(),
                "a climber jumps for the vines and climbs up");
        NavPath stayed =
                find(wall, WALKER, noClimbing, 0.5, 1.0, 0.5, 10.5, 5.0, 0.5).path();
        assertEquals(
                1.0,
                stayed.y(stayed.size() - 1),
                1.0E-9,
                "kept out of climbing, it does not jump for them either: a jump onto a rung is a climb (§5.10 second"
                        + " review 1): " + describe(stayed));

        // water a block deep: a body that swims swims it, so kept out of swimming it is kept out of the water — it
        // does not wade it instead, however well it walks under water
        NavAgent both =
                WALKER.withCapabilities(WALKER.capabilities() | NavCapabilities.bits(NavCapabilities.WALK_UNDERWATER));
        NavTestWorld shallow = new NavTestWorld().ground().fill(5, 1, -8, 7, 1, 40, WATER);
        assertTrue(
                find(shallow, both, defaults, 0.5, 0.5, 10.5, 0.5, 1.0).path().count(NavPath.SWIM) > 0, "it swims");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(shallow, both, defaults.toBuilder().exclude(NavAreas.SWIM).build(), 0.5, 0.5, 10.5, 0.5, 1.0)
                        .status(),
                "kept out of swimming, it stays this side");
    }

    @Test
    void theEstimateNeverOutbidsAFilterThatMakesOpeningCheap() {
        long gate = NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.GATE, 24, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 3);
        assertCheapOpeningIsFound(gate, 0L, NavAreas.GATE);
        assertCheapOpeningIsFound(oakDoor(3, false), oakDoor(3, false) | NavBlockInfo.UPPER, NavAreas.DOOR);
    }

    /**
     * A row of shut {@code lower}s along x at z = 5, x 2..18, off the straight way from (0.5, 0.5) to (20.5, 0.5):
     * opening them one after another, with {@code opening} nearly free, beats walking straight — which an estimate
     * that priced every block at walking would hide, going straight first.
     */
    private static void assertCheapOpeningIsFound(long lower, long upper, NavArea opening) {
        NavTestWorld world = new NavTestWorld().ground();
        for (int x = 2; x <= 18; x++) {
            world.set(x, 1, 5, lower);
            if (upper != 0L) {
                world.set(x, 2, 5, upper);
            }
        }
        NavQueryFilter cheap =
                NavQueryFilter.defaults().toBuilder().cost(opening, 0.05f).build();
        NavPathfinder.Result estimated = find(world, WALKER, cheap, 0.5, 0.5, 20.5, 0.5, 1.0);
        NavPathfinder.Result exhaustive =
                find(world, WALKER, cheap.toBuilder().heuristicScale(0f).build(), 0.5, 0.5, 20.5, 0.5, 1.0);
        assertTrue(
                exhaustive.path().count(NavPath.DOOR) > 10,
                "the cheapest way is through them: " + describe(exhaustive.path()));
        assertEquals(
                exhaustive.path().cost(),
                estimated.path().cost(),
                exhaustive.path().cost() / 1024 + 1.0E-3f,
                "the estimate found it too, through " + opening.id());
    }

    @Test
    void aDoorIsGoneThroughAlongItsAxisNeverClimbedUpInto() {
        // an iron door standing on a scaffolding tower: nobody's hand opens it, and climbing the tower up into it is no
        // way in either — it is gone through along its axis or not at all
        long scaffold = NavBlockInfo.of(NavBlockInfo.SCAFFOLDING, 16, 0) | NavBlockInfo.COLLIDES;
        long iron = NavBlockInfo.withFacing(NavBlockInfo.of(NavBlockInfo.DOOR, 16, 0) | NavBlockInfo.COLLIDES, 3);
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, 0, 5, 3, 0, scaffold)
                .set(5, 4, 0, iron)
                .set(5, 5, 0, iron | NavBlockInfo.UPPER);
        // the goal a block up in the doorway: higher than a body on the tower's top reaches
        assertNeverUpInto(find(world, WALKER, 0.5, 1.0, 0.5, 5.5, 5.0, 0.5).path(), "a door");
        // a shut gate on the tower, and a body short enough to stand on the tower's top under it: not up into it either
        NavAgent small = WALKER.withSize(0.8f, 0.9f);
        long shutGate = NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.GATE, 24, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 3);
        world.set(5, 4, 0, shutGate).set(5, 5, 0, 0L);
        assertNeverUpInto(find(world, small, 0.5, 1.0, 0.5, 5.5, 4.5, 0.5).path(), "a shut gate");
        // an open one has nothing in the way: climbed up through
        world.set(
                5,
                4,
                0,
                NavBlockInfo.withFacing(
                        NavBlockInfo.of(NavBlockInfo.GATE, 0, 0) | NavBlockInfo.OPEN | NavBlockInfo.BY_HAND, 3));
        NavPathfinder.Result through = find(world, WALKER, 0.5, 1.0, 0.5, 5.5, 5.0, 0.5);
        assertEquals(
                NavPathfinder.Status.SUCCESS, through.status(), "up into an open gate: " + describe(through.path()));
    }

    private static void assertNeverUpInto(NavPath path, String what) {
        assertNotNull(path);
        for (int i = 0; i < path.size(); i++) {
            assertFalse(
                    Math.floor(path.x(i)) == 5 && Math.floor(path.z(i)) == 0 && path.y(i) >= 4.0 - 1.0E-9,
                    "climbed up into " + what + " at point " + i + ":" + describe(path));
        }
    }

    @Test
    void aShutDoorIsWalkedIntoNeverJumpedAt() {
        // a raised floor beyond a wall at x = 6, its doorway a block up from the ground in front of it
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(6, 1, -8, 40, 1, 40, STONE)
                .fill(6, 2, -8, 6, 4, 40, STONE)
                .set(6, 2, 0, oakDoor(3, false))
                .set(6, 3, 0, oakDoor(3, false) | NavBlockInfo.UPPER);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 2.0, 0.5).status(),
                "a shut door a jump up: opened from the ground and jumped through is no move a follower makes");
        world.set(6, 2, 0, oakDoor(3, true)).set(6, 3, 0, oakDoor(3, true) | NavBlockInfo.UPPER);
        NavPathfinder.Result open = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 2.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, open.status(), "an open one is jumped into along its axis");
        assertEquals(1, open.path().count(NavPath.JUMP));
        assertEquals(0, open.path().count(NavPath.DOOR), "nothing to open");
    }

    @Test
    void doorsAskWhatVanillaAsks() {
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 3, 40, STONE)
                .set(5, 1, 0, oakDoor(3, false))
                .set(5, 2, 0, oakDoor(3, false) | NavBlockInfo.UPPER);
        NavAgent opensButDoesNotPass = WALKER.withCapabilities(NavCapabilities.OPEN_DOORS);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, opensButDoesNotPass, 0.5, 0.5, 10.5, 0.5).status(),
                "vanilla: a shut wooden door needs a body that opens doors and passes them");
        world.set(5, 1, 0, oakDoor(3, true)).set(5, 2, 0, oakDoor(3, true) | NavBlockInfo.UPPER);
        NavAgent passesOnly = WALKER.withCapabilities(NavCapabilities.PASS_DOORS);
        NavPathfinder.Result passed = find(world, passesOnly, 0.5, 0.5, 10.5, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, passed.status(), "an open one, a body that passes them");
        assertEquals(0, passed.path().count(NavPath.DOOR), "walked, not opened");
        // gates: an open one has nothing to collide with and costs nothing extra; a shut one is opened
        long openGate = NavBlockInfo.withFacing(NavBlockInfo.of(NavBlockInfo.GATE, 0, 0) | NavBlockInfo.OPEN, 3);
        long shutGate = NavBlockInfo.withFacing(
                NavBlockInfo.of(NavBlockInfo.GATE, 24, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.BY_HAND, 3);
        NavTestWorld fence =
                new NavTestWorld().ground().fill(5, 1, -8, 5, 1, 40, FENCE).set(5, 1, 0, openGate);
        NavQueryFilter noOpening = NavQueryFilter.defaults().toBuilder()
                .exclude(NavAreas.DOOR)
                .exclude(NavAreas.GATE)
                .build();
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(fence, WALKER, noOpening, 0.5, 0.5, 10.5, 0.5, 1.0).status(),
                "through an open gate with opening excluded: nothing is opened");
        fence.set(5, 1, 0, shutGate);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(fence, WALKER, noOpening, 0.5, 0.5, 10.5, 0.5, 1.0).status(),
                "a shut one is, so no");
        NavQueryFilter noDoors =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DOOR).build();
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(fence, WALKER, noDoors, 0.5, 0.5, 10.5, 0.5, 1.0).status(),
                "a gate is not a door: excluding doors leaves it opened");
    }

    @Test
    void aDoorwayIsOnlyAsWideAsWhatItsPanelLeaves() {
        // a door's panel is 3/16 thick, shut or open (open, it lies along one side): 13/16 of the doorway is clear
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 3, 40, STONE)
                .set(5, 1, 0, oakDoor(3, true))
                .set(5, 2, 0, oakDoor(3, true) | NavBlockInfo.UPPER);
        NavAgent fits = WALKER.withSize(13 / 16f, 1.9f);
        NavAgent tooWide = WALKER.withSize(14 / 16f, 1.9f);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(world, fits, 0.5, 0.5, 10.5, 0.5).status(),
                "a body 13/16 wide goes through an open door");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, tooWide, 0.5, 0.5, 10.5, 0.5).status(),
                "one 14/16 wide does not");
        world.set(5, 1, 0, oakDoor(3, false)).set(5, 2, 0, oakDoor(3, false) | NavBlockInfo.UPPER);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, tooWide, 0.5, 0.5, 10.5, 0.5).status(),
                "nor through a shut one it would open");
        assertEquals(
                1,
                find(world, fits, 0.5, 0.5, 10.5, 0.5).path().count(NavPath.DOOR),
                "the narrow one opens it and goes through");
    }

    @Test
    void aStaircaseIsWalkedDownAsWellAsUp() {
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        int[] tops = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                tops[z * 16 + x] = z < 8 ? 16 : 8;
            }
        }
        int profile = interner.intern(NavEntryProfiles.profileOf(tops));
        long stairs =
                NavBlockInfo.withProfile(NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES, profile);
        NavTestWorld world = new NavTestWorld().ground();
        world.profiles = interner.build();
        world.fill(-8, 1, -8, 40, 1, 3, STONE).set(3, 1, 4, stairs);
        NavQueryFilter noDrops =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DROP).build();
        NavPathfinder.Result down = find(world, PLAIN, noDrops, 3.5, 2.0, 1.5, 3.5, 1.0, 6.5);
        assertEquals(NavPathfinder.Status.SUCCESS, down.status(), "down the stair's front, half a block at a time");
        assertEquals(0, down.path().count(NavPath.DROP));
        // stairs facing east, climbed walking east: the x sides of a profile
        int[] east = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                east[z * 16 + x] = x >= 8 ? 16 : 8;
            }
        }
        NavEntryProfiles.Interner eastInterner = new NavEntryProfiles.Interner();
        int eastProfile = eastInterner.intern(NavEntryProfiles.profileOf(east));
        NavTestWorld along = new NavTestWorld().ground();
        along.profiles = eastInterner.build();
        along.fill(6, 1, -8, 40, 1, 40, STONE)
                .set(
                        5,
                        1,
                        0,
                        NavBlockInfo.withProfile(
                                NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES, eastProfile));
        NavPathfinder.Result up = find(along, PLAIN, 0.5, 1.0, 0.5, 10.5, 2.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), "walking east up a stair facing east");
    }

    @Test
    void theEstimateNeverOutbidsAFilterThatMakesJumpingCheap() {
        // a field of single blocks every other column: over them is jump, drop, jump, drop … and the filter makes
        // both nearly free, so the way over beats the way round — which an estimate priced at walking would hide
        NavTestWorld world = new NavTestWorld().ground();
        for (int x = 2; x < 20; x += 2) {
            world.fill(x, 1, -2, x, 1, 2, STONE);
        }
        NavQueryFilter cheap = NavQueryFilter.defaults().toBuilder()
                .cost(NavAreas.JUMP, 0.1f)
                .cost(NavAreas.DROP, 0.1f)
                .build();
        NavPathfinder.Result estimated = find(world, WALKER, cheap, 0.5, 1.0, 0.5, 21.5, 1.0, 0.5);
        NavPathfinder.Result exhaustive =
                find(world, WALKER, cheap.toBuilder().heuristicScale(0f).build(), 0.5, 1.0, 0.5, 21.5, 1.0, 0.5);
        // within the search's tie-break of it — an estimate weighed 1/1024 over finds a path at most that much dearer
        assertEquals(
                exhaustive.path().cost(),
                estimated.path().cost(),
                exhaustive.path().cost() / 1024 + 1.0E-3f,
                "the cheapest path, as a search that estimates nothing finds it");
        assertTrue(estimated.path().count(NavPath.JUMP) > 0, "and it is the way over");
    }

    @Test
    void groundVinesAreWalkedThroughByABodyThatDoesNotClimb() {
        long vine = NavBlockInfo.of(NavBlockInfo.CLIMBABLE, 0, 0);
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(1, 1, -8, 3, 1, 40, vine)
                .fill(4, 1, -8, 40, 1, 40, NavTestWorld.BOTTOM_SLAB);
        NavPathfinder.Result result = find(world, PLAIN, 0.5, 1.0, 0.5, 8.5, 1.5, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "from the vines up half a block onto the slabs");
        assertEquals(0, result.path().count(NavPath.CLIMB));
    }

    @Test
    void scaffoldingIsClimbedUpAndDown() {
        long scaffold = NavBlockInfo.of(NavBlockInfo.SCAFFOLDING, 16, 0) | NavBlockInfo.COLLIDES;
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, 0, 5, 3, 0, scaffold);
        // a climber that cannot jump and takes no fall at all: only the scaffolding's own column, both ways
        NavAgent climber = PLAIN.withCapabilities(NavCapabilities.PASS_DOORS, NavCapabilities.CLIMB)
                .withReach(9, 0, 0);
        NavPathfinder.Result up = find(world, climber, 4.5, 1.0, 0.5, 5.5, 4.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), "up to the top of the tower");
        NavPathfinder.Result down = find(world, climber, 5.5, 4.0, 0.5, 4.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, down.status(), "and down from it again, into the tower");
        assertEquals(3, down.path().count(NavPath.CLIMB), "climbed down every block of it, from the cell on top");
        assertEquals(0, down.path().count(NavPath.DROP));
    }

    @Test
    void aStepDownIsWalkedByABodyThatTakesNoFall() {
        NavTestWorld world = new NavTestWorld().ground().fill(-8, 1, -8, 4, 1, 40, NavTestWorld.BOTTOM_SLAB);
        NavAgent noFalls = PLAIN.withReach(9, 0, 0);
        NavPathfinder.Result result = find(world, noFalls, 0.5, 1.5, 0.5, 10.5, 1.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "half a block down off the slabs is a step");
        assertEquals(0, result.path().count(NavPath.DROP));
    }

    @Test
    void whatAFallPassesThroughCounts() {
        // a platform three high, and over the ground at its foot a cobweb two blocks up — in the fall's way
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        NavTestWorld world =
                new NavTestWorld().ground().fill(-8, 1, -8, 4, 3, 40, STONE).set(5, 3, 0, cobweb);
        NavQueryFilter noWebs =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.COBWEB).build();
        NavPath path =
                find(world, WALKER, noWebs, 0.5, 4.0, 0.5, 10.5, 1.0, 0.5).path();
        assertFalse(path.isPartial());
        for (int i = 1; i < path.size(); i++) {
            assertFalse(
                    path.kind(i) == NavPath.DROP && Math.abs(path.x(i) - 5.5) < 0.1 && Math.abs(path.z(i) - 0.5) < 0.1,
                    "dropped through the cobweb at point " + i);
        }
    }

    @Test
    void aDiagonalPaysForTheCornersItsBodyCrosses() {
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        NavTestWorld world = new NavTestWorld().ground().set(5, 1, 0, cobweb);
        NavPath path = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).path();
        for (int i = 1; i < path.size(); i++) {
            int x0 = (int) Math.floor(path.x(i - 1));
            int z0 = (int) Math.floor(path.z(i - 1));
            int x1 = (int) Math.floor(path.x(i));
            int z1 = (int) Math.floor(path.z(i));
            assertFalse(x1 == 5 && z1 == 0, "through the cobweb at point " + i);
            if (x0 != x1 && z0 != z1) {
                assertFalse(
                        x1 == 5 && z0 == 0 || x0 == 5 && z1 == 0, "a diagonal past the cobweb's corner at point " + i);
            }
        }
    }

    @Test
    void enteringIsPaidOnTheWayInNotForEveryBlock() {
        NavTestWorld world = new NavTestWorld().ground();
        world.fill(5, -1, -8, 7, 0, 40, WATER)
                .fill(5, -2, -8, 7, -2, 40, STONE)
                .fill(8, 0, -8, 40, 0, 40, 0L)
                .fill(8, -1, -8, 40, -1, 40, STONE);
        NavPath plain = find(world, WALKER, 0.5, 1.0, 0.5, 10.5, 0.0, 0.5).path();
        NavQueryFilter dear = NavQueryFilter.defaults().toBuilder()
                .entering(NavAreas.SWIM, 20f)
                .build();
        NavPath charged =
                find(world, WALKER, dear, 0.5, 1.0, 0.5, 10.5, 0.0, 0.5).path();
        assertTrue(plain.count(NavPath.SWIM) >= 3, "three blocks of water swum");
        assertEquals(plain.cost() + 20f, charged.cost(), 0.01f, "twenty for going in, once — Unreal's entering cost");
    }

    @Test
    void groundAtTheTopOfWhatIsKnownIsStillWalked() {
        // the test world knows sections up to y = 63; ground at 62 puts every move's reach into the unknown above
        NavTestWorld world = new NavTestWorld().fill(-8, 62, -8, 40, 62, 40, STONE);
        NavPathfinder.Result result = find(world, WALKER, 0.5, 63.0, 0.5, 10.5, 63.0, 0.5);
        assertEquals(NavPathfinder.Status.SUCCESS, result.status(), "nothing unknown is in the way, only above it");
        assertTrue(result.metUnknown(), "and it says it looked");
    }

    @Test
    void oneSearchAfterAnotherIsEverySearchOnItsOwn() {
        // the scratch kept between searches must never leak: run a varied sequence on one instance and compare
        // each answer with a fresh instance's
        NavTestWorld open = new NavTestWorld().ground();
        NavTestWorld walls = new NavTestWorld().ground().fill(5, 1, -8, 5, 3, 3, STONE);
        NavTestWorld ledge = new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE);
        NavPathQuery[] queries = {
            NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 6.5),
            NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5),
            NavPathQuery.of(WALKER, 0.5, 1.0, 2.5, 10.5, 2.0, 0.5),
            NavPathQuery.of(PLAIN, 0.5, 1.0, 2.5, 10.5, 2.0, 0.5),
        };
        NavTestWorld[] worlds = {open, walls, ledge, ledge};
        NavPathfinder reused = new NavPathfinder();
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < queries.length; i++) {
                NavPathfinder.Result again = reused.find(worlds[i], queries[i]);
                NavPathfinder.Result fresh = new NavPathfinder().find(worlds[i], queries[i]);
                assertEquals(fresh.status(), again.status(), "round " + round + ", query " + i);
                assertEquals(fresh.path().size(), again.path().size(), "round " + round + ", query " + i);
                assertEquals(fresh.path().cost(), again.path().cost(), 1.0E-6f, "round " + round + ", query " + i);
                for (int p = 0; p < fresh.path().size(); p++) {
                    assertEquals(fresh.path().x(p), again.path().x(p), 1.0E-9);
                    assertEquals(fresh.path().y(p), again.path().y(p), 1.0E-9);
                    assertEquals(fresh.path().z(p), again.path().z(p), 1.0E-9);
                }
            }
        }
    }

    // ---- big bodies ----

    @Test
    void aBigBodyStandsOnWhatIsUnderAllOfIt() {
        // a two-wide corridor along z: its x = 4 half is stone, its x = 5 half lava level with it
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(3, 1, -8, 3, 3, 40, STONE)
                .fill(6, 1, -8, 6, 3, 40, STONE)
                .fill(5, 1, 2, 5, 1, 30, LAVA);
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        NavPathfinder.Result result = find(world, wide, 5.0, 1.0, 0.0, 5.0, 1.0, 32.0);
        assertEquals(NavPathfinder.Status.PARTIAL, result.status(), "half the body in lava is no way through");
    }

    @Test
    void aTwoWideBodyDoesNotFitAOneWideGap() {
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        // a wall along x = 5 with a gap one block wide at z = 0, and another two wide at z = 10..11
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 5, 3, 40, STONE).fill(5, 1, 0, 5, 3, 0, 0L);
        NavPathfinder.Result narrow = find(world, wide, 1.0, 1.0, 10.0, 1.0);
        assertEquals(NavPathfinder.Status.PARTIAL, narrow.status(), "one block of gap, two of body");
        world.fill(5, 1, 10, 5, 3, 11, 0L);
        NavPathfinder.Result through = find(world, wide, 1.0, 1.0, 10.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, through.status(), "through the two-wide gap instead");
    }

    /** Two columns wide and three blocks tall: a body that is always partly over one column while it crosses another. */
    private static final NavAgent WIDE = NavAgent.HUMANOID.withSize(1.4f, 3.1f);

    @Test
    void aWideBodyJumpsUpABlockAndDropsBackOffIt() {
        // the ledge's top is at 2, from x = 5 on
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE);
        NavPathfinder.Result up = find(world, WIDE, 1.0, 1.0, 1.0, 10.0, 2.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), describe(up.path()));
        assertEquals(1, up.path().count(NavPath.JUMP), "one jump: " + describe(up.path()));
        int jump = indexOf(up.path(), NavPath.JUMP);
        assertEquals(5.0, up.path().x(jump), 1.0E-9, "onto its edge, half the body still over the ground below");
        assertEquals(2.0, up.path().y(jump), 1.0E-9, "standing on the ledge");
        NavPathfinder.Result down = find(world, WIDE, 10.0, 2.0, 1.0, 1.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, down.status(), describe(down.path()));
        assertEquals(1, down.path().count(NavPath.DROP), "one drop: " + describe(down.path()));
        int drop = indexOf(down.path(), NavPath.DROP);
        assertEquals(4.0, down.path().x(drop), 1.0E-9, "once the last of it is off the edge, not before");
        NavAgent grounded = WIDE.withReach(WIDE.step16(), 0, WIDE.drop16());
        NavPathfinder.Result walker = find(world, grounded, 1.0, 1.0, 1.0, 10.0, 2.0, 1.0);
        assertEquals(NavPathfinder.Status.PARTIAL, walker.status(), "a wide body that does not jump does not get up");
        // sent to the edge, half of it over the ground below — its corner column the low one: there, on the ledge
        NavPathfinder.Result toEdge = find(world, WIDE, 1.0, 1.0, 1.0, 5.0, 2.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, toEdge.status(), describe(toEdge.path()));
        assertEquals(2.0, toEdge.path().y(toEdge.path().size() - 1), 1.0E-9, "ending up on the ledge");
        // and from there, down
        NavPathfinder.Result fromEdge = find(world, WIDE, 5.0, 2.0, 1.0, 1.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, fromEdge.status(), describe(fromEdge.path()));
        assertEquals(2.0, fromEdge.path().y(0), 1.0E-9, "starting on the ledge");
        assertEquals(1, fromEdge.path().count(NavPath.DROP));
    }

    @Test
    void aWideBodyWalksUpAStairOnlyWithRoomOverWhatItLeaves() {
        NavTestWorld world = new NavTestWorld().ground();
        long stair = northStair(world);
        // a stair across x 0..3 at z = 6, the floor a block up north of it, walls either side of the way in
        world.fill(-8, 1, -8, 40, 1, 5, STONE)
                .fill(0, 1, 6, 3, 1, 6, stair)
                .fill(-1, 1, 6, -1, 5, 9, STONE)
                .fill(4, 1, 6, 4, 5, 9, STONE);
        NavAgent grounded = WIDE.withReach(WIDE.step16(), 0, WIDE.drop16());
        NavPathfinder.Result open = find(world, grounded, 2.0, 1.0, 12.0, 2.0, 2.0, 2.0);
        assertEquals(NavPathfinder.Status.SUCCESS, open.status(), describe(open.path()));
        // a slab's underside 3.5 over the ground at z = 8: room to stand under, not to rise half a block there
        long topSlab = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 8) | NavBlockInfo.COLLIDES;
        world.fill(0, 4, 8, 3, 4, 8, topSlab);
        NavPathfinder.Result low = find(world, grounded, 2.0, 1.0, 12.0, 2.0, 2.0, 2.0);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                low.status(),
                "its back still under the slab as it steps up: " + describe(low.path()));
    }

    @Test
    void aShortWideBodyStandsUnderARoofsEdgeAndOnItBoth() {
        // a roof a block thick from x = 5 on, its underside a block up — under it room for a body under a block tall;
        // a block to get up onto it by at x 3..4, z 6..9. At the roof's edge over the open ground, the one cell under
        // the corner column is a place under the roof and another on it: reached under it first, on it too
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 2, -8, 40, 2, 40, STONE).fill(3, 1, 6, 4, 1, 9, STONE);
        NavAgent low = NavAgent.HUMANOID.withSize(1.4f, 0.9f);
        NavPathfinder.Result onTheEdge = find(world, low, 1.0, 1.0, 1.0, 5.0, 3.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, onTheEdge.status(), describe(onTheEdge.path()));
        NavPath path = onTheEdge.path();
        assertEquals(3.0, path.y(path.size() - 1), 1.0E-9, "on the roof, over the corner it walked under");
    }

    @Test
    void aWideBodySwimsDeepWaterAndClimbsOutOntoABankLevelWithIt() {
        // the channel three wide, two deep, its banks level with the water: dropped in, swum, climbed out
        NavTestWorld world = new NavTestWorld().ground();
        world.fill(5, -1, -8, 7, 0, 40, WATER).fill(5, -2, -8, 7, -2, 40, STONE);
        NavPathfinder.Result across = find(world, WIDE, 1.0, 1.0, 1.0, 11.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, across.status(), describe(across.path()));
        NavPath path = across.path();
        assertTrue(path.count(NavPath.SWIM) > 0, "having swum: " + describe(path));
        int out = -1;
        for (int i = 1; i < path.size(); i++) {
            if (path.kind(i - 1) == NavPath.SWIM && path.kind(i) != NavPath.SWIM) {
                out = i;
            }
        }
        assertTrue(out > 0, "a move out of the water");
        assertEquals(NavPath.WALK, path.kind(out), "climbed out, walked: " + describe(path));
        assertEquals(
                16.0, (path.y(out) - path.y(out - 1)) * 16.0, 1.0E-6, "onto the bank, the rest still over the water");
        assertEquals(0, path.count(NavPath.JUMP), "no jump out of water");
        assertEquals(
                9f * 20f / 4.317f + 6f,
                path.costAt(out) - path.costAt(out - 1),
                1.0E-3f,
                "a block's walk on the water's border and a jump's air time, as a narrow body's climb out");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, WIDE.withSwimExit(NavAgent.NO_SWIM_EXIT), 1.0, 1.0, 1.0, 11.0, 1.0, 1.0)
                        .status(),
                "a body that does not climb out of water does not get out");
        NavAgent sinker = WIDE.withCapabilities(NavCapabilities.PASS_DOORS);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(world, sinker, 1.0, 1.0, 1.0, 11.0, 1.0, 1.0).status(),
                "nor one that does not swim across");
    }

    @Test
    void aWideBodyWadesFromWaterItSwimsOntoTheBeach() {
        // a block of water on the ground from x = 5 on, deep enough to swim, its head out: swum, then waded out with
        // part of it still in the water and part on the beach, then walked
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, WATER);
        NavPathfinder.Result out = find(world, WIDE, 10.0, 1.0, 1.0, 1.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, out.status(), describe(out.path()));
        assertTrue(out.path().count(NavPath.SWIM) > 0, "swum first: " + describe(out.path()));
        NavPathfinder.Result in = find(world, WIDE, 1.0, 1.0, 1.0, 10.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, in.status(), "and back in: " + describe(in.path()));
    }

    @Test
    void aWideBodySwimsFromDeepWaterIntoTheShallowsByIt() {
        // a shore as the sea has one: the beach, a block of water on the ground from x = 5, deep from x = 10 on — the
        // shallows' floor level with the top of the deep water, half of the body on each as it crosses
        NavTestWorld world = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 40, 1, 40, WATER)
                .fill(10, -2, -8, 40, -2, 40, STONE)
                .fill(10, -1, -8, 40, 0, 40, WATER);
        NavPathfinder.Result in = find(world, WIDE, 1.0, 1.0, 1.0, 15.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, in.status(), "out into the deep: " + describe(in.path()));
        NavPathfinder.Result out = find(world, WIDE, 15.0, 1.0, 1.0, 1.0, 1.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, out.status(), "and back onto the beach: " + describe(out.path()));
    }

    @Test
    void aWideBodyJumpsOnlyFromDryGround() {
        // a ledge from x = 5; before it a strip of water a block wide at x = 4 for z up to 6, dry from z = 7 on. Half
        // in the water it does not jump: it takes off where all of it stands dry
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE).fill(4, 1, -8, 4, 1, 6, WATER);
        NavPathfinder.Result up = find(world, WIDE, 1.0, 1.0, 1.0, 10.0, 2.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), describe(up.path()));
        int jump = indexOf(up.path(), NavPath.JUMP);
        assertTrue(jump > 0, "a jump: " + describe(up.path()));
        assertTrue(up.path().z(jump - 1) >= 8.0, "taking off with none of it in the water: " + describe(up.path()));
    }

    @Test
    void aWideBodyHangsPastRungsToTheFloorUnderThem() {
        // the ledge from x = 5, a ladder two high up its face at x = 4: the upper rung hangs in the air, which holds
        // up nobody that does not climb — the body jumps up hanging over the ladder's foot
        NavTestWorld world =
                new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE).fill(4, 1, -8, 4, 2, 40, LADDER);
        NavPathfinder.Result up = find(world, WIDE, 1.0, 1.0, 1.0, 10.0, 2.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), describe(up.path()));
        assertEquals(1, up.path().count(NavPath.JUMP), describe(up.path()));
    }

    @Test
    void whatAWideBodyPassesThroughJumpingOrDroppingCounts() {
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        NavQueryFilter noWebs =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.COBWEB).build();
        // a jump up a block, webs all along over where it takes off from: over its head standing, in its way rising
        NavTestWorld up =
                new NavTestWorld().ground().fill(5, 1, -8, 40, 1, 40, STONE).fill(3, 5, -8, 3, 5, 40, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(up, WIDE, 1.0, 1.0, 1.0, 10.0, 2.0, 1.0).status(),
                "the webs only slow one that may go through them");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(up, WIDE, noWebs, 1.0, 1.0, 1.0, 10.0, 2.0, 1.0).status(),
                "and keep out one that may not");
        // a drop three blocks east off a ledge, webs all along in the shaft over where its far side lands
        NavTestWorld down =
                new NavTestWorld().ground().fill(-8, 1, -8, 4, 3, 40, STONE).fill(6, 5, -8, 6, 5, 40, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(down, WIDE, 1.0, 4.0, 1.0, 10.0, 1.0, 1.0).status(),
                "dropped through them");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(down, WIDE, noWebs, 1.0, 4.0, 1.0, 10.0, 1.0, 1.0).status(),
                "not by one kept off webs");
    }

    @Test
    void everythingHangingOverAFloorCountsNotOnlyTheLowest() {
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        // a wither rose's kind: walked through, at a little care
        long rose = NavBlockInfo.of(NavBlockInfo.CAUTIOUS, 0, 0);
        NavQueryFilter noWebs =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.COBWEB).build();
        // a body a block wide, three tall, and the only way on a gap in a wall: a rose at its knees there, a cobweb at
        // its chest over it
        NavAgent tall = NavAgent.HUMANOID.withSize(0.8f, 3.1f);
        NavTestWorld gap = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 5, 40, STONE)
                .fill(5, 1, 0, 5, 5, 0, 0L)
                .set(5, 2, 0, rose)
                .set(5, 3, 0, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(gap, tall, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "through the gap, slowed");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(gap, tall, noWebs, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "the cobweb over the rose is in its way");
        // a wide body crossing a trench: a rose low in it, a cobweb hanging at the body's chest over it
        NavTestWorld trench = new NavTestWorld()
                .fill(-8, 0, -8, 40, 3, 40, STONE)
                .fill(5, 1, -8, 5, 3, 40, 0L)
                .fill(5, 2, -8, 5, 2, 40, rose)
                .fill(5, 5, -8, 5, 5, 40, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(trench, WIDE, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "over the trench, slowed");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(trench, WIDE, noWebs, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "the cobweb over the rose is in its way over the trench too");
    }

    @Test
    void aFiltersSayGoesForEverythingTheBodyTouches() {
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        long fire = NavBlockInfo.of(NavBlockInfo.BURNING, 0, 0);
        NavQueryFilter noWebs =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.COBWEB).build();
        NavAgent tall = NavAgent.HUMANOID.withSize(0.8f, 3.1f);
        // the only way on a gap in a wall: fire at the knees there, a cobweb at the chest — fire ranks above a cobweb,
        // and was the ground there; a filter kept off cobwebs is kept off this one all the same
        NavTestWorld gap = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 5, 40, STONE)
                .fill(5, 1, 0, 5, 5, 0, 0L)
                .set(5, 2, 0, fire)
                .set(5, 3, 0, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(gap, tall, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "through the fire and the web, at the fire's price");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(gap, tall, noWebs, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "the web over the fire keeps out a body kept off webs");
        assertTrue(
                new NavPathSmoother()
                        .raycast(gap, tall, noWebs, 0.5, 1.0, 0.5, 10.5, 0.5)
                        .hit(),
                "and stops its straight walk");
        // the web on the floor itself, under the fire
        NavTestWorld underfoot = new NavTestWorld()
                .ground()
                .fill(5, 1, -8, 5, 5, 40, STONE)
                .fill(5, 1, 0, 5, 5, 0, 0L)
                .set(5, 1, 0, cobweb)
                .set(5, 2, 0, fire);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(underfoot, tall, noWebs, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).status(),
                "the web it stands in counts under the fire over it too");
        // a wide body hung over a trench: fire and a web both in it over the trench
        NavTestWorld trench = new NavTestWorld()
                .fill(-8, 0, -8, 40, 3, 40, STONE)
                .fill(5, 1, -8, 5, 3, 40, 0L)
                .fill(5, 4, -8, 5, 4, 40, fire)
                .fill(5, 5, -8, 5, 5, 40, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(trench, WIDE, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "over the trench through both");
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(trench, WIDE, noWebs, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "not for one kept off webs");
    }

    @Test
    void aWideBodyIsAtItsGoalOnlyAtTheGoalsHeight() {
        // a roof a block thick from x = 5 on, its underside a block up: a body under a block tall walks under it, and
        // stands on its edge over the open ground beside it — over the same corner column, two blocks higher
        NavTestWorld world = new NavTestWorld().ground().fill(5, 2, -8, 40, 2, 40, STONE);
        NavAgent low = NavAgent.HUMANOID.withSize(1.4f, 0.9f);
        NavPathfinder.Result onTheRoof = find(world, low, 1.0, 1.0, 1.0, 5.0, 3.0, 1.0);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                onTheRoof.status(),
                "the roof's edge is out of its reach; under it is not there: " + describe(onTheRoof.path()));
    }

    @Test
    void aWideBodyWalksUpAndDownAStaircase() {
        NavTestWorld world = new NavTestWorld().ground();
        long stair = northStair(world);
        // four wide (x 0..3), up north: stairs at z = 6, 5, 4 a block higher each, the landing at 4 north of them
        world.fill(-8, 1, -8, 40, 3, 3, STONE)
                .fill(0, 1, 6, 3, 1, 6, stair)
                .fill(0, 1, 5, 3, 1, 5, STONE)
                .fill(0, 2, 5, 3, 2, 5, stair)
                .fill(0, 1, 4, 3, 2, 4, STONE)
                .fill(0, 3, 4, 3, 3, 4, stair);
        NavAgent grounded = WIDE.withReach(WIDE.step16(), 0, WIDE.drop16());
        NavPathfinder.Result up = find(world, grounded, 2.0, 1.0, 11.0, 2.0, 4.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, up.status(), "walked up, no jump needed: " + describe(up.path()));
        assertEquals(0, up.path().count(NavPath.JUMP));
        NavPathfinder.Result jumper = find(world, WIDE, 2.0, 1.0, 11.0, 2.0, 4.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, jumper.status(), describe(jumper.path()));
        assertEquals(
                0, jumper.path().count(NavPath.JUMP), "and walked by one that can jump: " + describe(jumper.path()));
        NavQueryFilter noDrops =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.DROP).build();
        NavPathfinder.Result down = find(world, grounded, noDrops, 2.0, 4.0, 1.0, 2.0, 1.0, 11.0);
        assertEquals(NavPathfinder.Status.SUCCESS, down.status(), "walked down its fronts: " + describe(down.path()));
        assertEquals(0, down.path().count(NavPath.DROP));
        // stood on a stair, half of it over the one below: from there, and to there
        NavPathfinder.Result fromHalfway = find(world, grounded, 2.0, 3.0, 6.0, 2.0, 4.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, fromHalfway.status(), describe(fromHalfway.path()));
        assertEquals(3.0, fromHalfway.path().y(0), 1.0E-9, "starting on the stair it stands on");
        NavPathfinder.Result toHalfway = find(world, grounded, 2.0, 1.0, 11.0, 2.0, 3.0, 6.0);
        assertEquals(NavPathfinder.Status.SUCCESS, toHalfway.status(), describe(toHalfway.path()));
        NavPath there = toHalfway.path();
        assertEquals(3.0, there.y(there.size() - 1), 1.0E-9, "ending on the stair it was sent to");
    }

    @Test
    void aWideBodyHangsOverATrenchNoDeeperThanItDrops() {
        // a trench a block wide along x = 5, three deep: no deeper than the body drops
        NavTestWorld shallow =
                new NavTestWorld().fill(-8, 0, -8, 40, 3, 40, STONE).fill(5, 1, -8, 5, 3, 40, 0L);
        NavPathfinder.Result over = find(shallow, WIDE, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0);
        assertEquals(NavPathfinder.Status.SUCCESS, over.status(), describe(over.path()));
        assertEquals(0, over.path().count(NavPath.DROP), "walked over, never down into it");
        assertEquals(0, over.path().count(NavPath.JUMP));
        // four deep: past the drop it takes, not stood over
        NavTestWorld deep = new NavTestWorld().fill(-8, 0, -8, 40, 4, 40, STONE).fill(5, 1, -8, 5, 4, 40, 0L);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(deep, WIDE, 1.0, 5.0, 1.0, 10.0, 5.0, 1.0).status(),
                "a trench deeper than it drops is a wall to it");
    }

    @Test
    void whatAWideBodyHangsOverCountsOnlyWhereItReachesIntoTheBody() {
        long cobweb = NavBlockInfo.withSpeed(NavBlockInfo.of(NavBlockInfo.COBWEB, 0, 0), 0.25f);
        NavQueryFilter noWebs =
                NavQueryFilter.defaults().toBuilder().exclude(NavAreas.COBWEB).build();
        // the trench, three deep, webs all along its bottom: under the body crossing it
        NavTestWorld under = new NavTestWorld()
                .fill(-8, 0, -8, 40, 3, 40, STONE)
                .fill(5, 1, -8, 5, 3, 40, 0L)
                .fill(5, 1, -8, 5, 1, 40, cobweb);
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(under, WIDE, noWebs, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "webs below it are not in its way");
        // and webs hung where the body crosses: in it
        NavTestWorld across = new NavTestWorld()
                .fill(-8, 0, -8, 40, 3, 40, STONE)
                .fill(5, 1, -8, 5, 3, 40, 0L)
                .fill(5, 5, -8, 5, 5, 40, cobweb);
        assertEquals(
                NavPathfinder.Status.PARTIAL,
                find(across, WIDE, noWebs, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "webs at its chest over the trench keep out a body kept off webs");
        assertEquals(
                NavPathfinder.Status.SUCCESS,
                find(across, WIDE, 1.0, 4.0, 1.0, 10.0, 4.0, 1.0).status(),
                "and only slow one that is not");
    }

    /** A stair facing south — its high half to the north — the profiles it needs put in {@code world}. */
    private static long northStair(NavTestWorld world) {
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        int[] tops = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                tops[z * 16 + x] = z < 8 ? 16 : 8;
            }
        }
        int profile = interner.intern(NavEntryProfiles.profileOf(tops));
        world.profiles = interner.build();
        return NavBlockInfo.withProfile(NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES, profile);
    }

    /** The first point of {@code path} reached by a move of {@code kind}; −1 with none. */
    private static int indexOf(NavPath path, byte kind) {
        for (int i = 0; i < path.size(); i++) {
            if (path.kind(i) == kind) {
                return i;
            }
        }
        return -1;
    }

    // ---- what a search went through, for the debug view (doc 50 §5.6) ----

    @Test
    void aSearchKeepsWhatItWentThroughOnlyWhenAsked() {
        NavTestWorld world = new NavTestWorld().ground();
        NavPathQuery query = NavPathQuery.of(WALKER, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5);
        assertNull(new NavPathfinder().find(world, query).explored(), "not asked: nothing kept");
        NavSearchTrace trace =
                new NavPathfinder().find(world, query.withRecordExplored(true)).explored();
        assertNotNull(trace);
        assertTrue(trace.count() > 0);
        assertFalse(trace.truncated());
    }

    @Test
    void theExpandedNodesAreTheOnesTheSearchCountedAndThePathRunsThroughThem() {
        // a wall to go round, so the search spreads wider than its path
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -3, 5, 3, 6, STONE);
        NavPathfinder.Result result = new NavPathfinder()
                .find(
                        world,
                        NavPathQuery.of(PLAIN, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).withRecordExplored(true));
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavSearchTrace trace = result.explored();
        int closed = trace.closed().cardinality();
        NavPath path = result.path();
        assertEquals(path.explored(), closed, "every node it expanded, and only those");
        assertEquals(closed, trace.expanded());
        assertEquals(trace.count(), trace.reached(), "nothing left out");
        assertTrue(trace.count() > closed, "and the ones still waiting in its open list besides");
        assertEquals(1, trace.footprint());
        for (int p = 0; p < path.size(); p++) {
            int at = nodeAt(trace, path, p);
            assertTrue(at >= 0, "point " + p + " of the path is one of the nodes");
            assertTrue(trace.closed().get(at), "and was expanded on the way");
            assertEquals(path.costAt(p), trace.cost()[at], 1.0E-4f, "costing what the path says it had by then");
        }
        assertEquals(0f, trace.cost()[nodeAt(trace, path, 0)], "the start cost nothing");
        for (int i = 0; i < trace.count(); i++) {
            assertTrue(trace.cost()[i] >= 0f && trace.cost()[i] <= trace.maxCost());
        }
    }

    @Test
    void aBigBodysNodesAreTheCornersOfTheSquaresItStandsOver() {
        NavAgent wide = NavAgent.HUMANOID.withSize(2f, 2f);
        NavTestWorld world = new NavTestWorld().ground().fill(6, 1, -8, 6, 3, 6, STONE);
        NavPathfinder.Result result = new NavPathfinder()
                .find(
                        world,
                        NavPathQuery.of(wide, 1.0, 1.0, 1.0, 12.0, 1.0, 1.0).withRecordExplored(true));
        assertEquals(NavPathfinder.Status.SUCCESS, result.status());
        NavSearchTrace trace = result.explored();
        assertEquals(2, trace.footprint(), "two columns a side");
        NavPath path = result.path();
        for (int p = 0; p < path.size(); p++) {
            int at = nodeAt(trace, path, p);
            assertTrue(
                    at >= 0 && trace.closed().get(at),
                    "point " + p + " is its node's square's middle: the corner column and a column in");
        }
    }

    @Test
    void aSearchThatWentThroughMoreThanIsKeptKeepsWhatItExpandedFirst() {
        // a field 140 blocks square, searched for a goal on a pillar nobody can climb until 16300 nodes are expanded —
        // a few hundred more still open round them (measured 290 at 16000), so more are reached than are kept
        NavTestWorld world = new NavTestWorld();
        world.minSx = -4;
        world.maxSx = 5;
        world.minSz = -4;
        world.maxSz = 5;
        world.fill(-60, 0, -60, 79, 0, 79, STONE).fill(75, 1, 75, 75, 5, 75, STONE);
        NavQueryFilter budget =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(16_300).build();
        // cell by cell alone: the region graph shows the pillar's top sealed off and stops the search at its foot
        // (doc 50 §5.12 G4c) — a few hundred nodes, not the sixteen thousand this is about
        NavPathfinder finder = new NavPathfinder();
        finder.setRegionGraph(false);
        NavPathfinder.Result result = finder.find(
                world,
                NavPathQuery.of(PLAIN, 0.5, 1.0, 0.5, 75.5, 6.0, 75.5)
                        .withFilter(budget)
                        .withRecordExplored(true));
        assertEquals(NavPathfinder.Status.PARTIAL, result.status());
        NavSearchTrace trace = result.explored();
        assertTrue(trace.truncated(), "more nodes than are kept: " + trace.reached());
        assertEquals(NavSearchTrace.MAX_NODES, trace.count());
        assertEquals(NavSearchTrace.MAX_NODES, trace.x().length, "and no more room than that taken");
        assertEquals(16_300, trace.expanded(), "the search's own count, not what is kept");
        assertEquals(16_300, trace.closed().cardinality(), "every expanded node kept, before any open one");
        assertTrue(trace.reached() > NavSearchTrace.MAX_NODES);
    }

    @Test
    void aSecondSearchByTheSameFinderKeepsNothingOfTheFirst() {
        // the workers reuse one finder a thread, its arrays and all
        NavTestWorld world = new NavTestWorld().ground().fill(5, 1, -3, 5, 3, 6, STONE);
        NavPathfinder finder = new NavPathfinder();
        NavSearchTrace wide = finder.find(
                        world,
                        NavPathQuery.of(PLAIN, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5).withRecordExplored(true))
                .explored();
        NavPathfinder.Result near = finder.find(
                world, NavPathQuery.of(PLAIN, 20.5, 1.0, 20.5, 23.5, 1.0, 20.5).withRecordExplored(true));
        NavSearchTrace fresh = new NavPathfinder()
                .find(
                        world,
                        NavPathQuery.of(PLAIN, 20.5, 1.0, 20.5, 23.5, 1.0, 20.5).withRecordExplored(true))
                .explored();
        assertTrue(wide.count() > fresh.count(), "the first went far wider");
        assertEquals(fresh.count(), near.explored().count(), "the second as many as a new finder's");
        assertEquals(fresh.expanded(), near.explored().expanded());
        assertEquals(near.path().explored(), near.explored().expanded());
    }

    /** The node under point {@code p} of {@code path}, or −1: the corner column of the square the point is in the middle of. */
    private static int nodeAt(NavSearchTrace trace, NavPath path, int p) {
        int x = (int) Math.floor(path.x(p) - trace.footprint() / 2.0);
        int z = (int) Math.floor(path.z(p) - trace.footprint() / 2.0);
        int stand = (int) Math.round(path.y(p) * 16.0);
        for (int i = 0; i < trace.count(); i++) {
            if (trace.x()[i] == x && trace.z()[i] == z && trace.stand16()[i] == stand) {
                return i;
            }
        }
        return -1;
    }
}
