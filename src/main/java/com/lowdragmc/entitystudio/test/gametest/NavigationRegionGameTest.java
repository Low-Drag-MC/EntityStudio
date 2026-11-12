package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavPathfindingMode;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The region graph in a real level</b> (doc 50 §5.12): a goal walled in, on a pillar, or on an island a body cannot
 * swim to is answered at once — {@code TestPath} and a find that takes no partial path expand no node — while a find
 * that takes one still gets the closest place; a wall opened is seen once its section is built again; Unreal's
 * hierarchical {@code TestPath} answers from the regions alone.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationRegionGameTest {

    private static final String BATCH = "navigation_regions";
    private static final NavAgent NON_SWIMMER = NavAgent.HUMANOID.without(NavCapabilities.SWIM);

    private NavigationRegionGameTest() {}

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    private static NavPathQuery query(NavAgent agent, Vec3 from, Vec3 to) {
        return NavPathQuery.of(agent, from.x, from.y, from.z, to.x, to.y, to.z);
    }

    private static NavInvoker invoke(GameTestHelper helper, NavigationSystem system, int lifetime) {
        ServerLevel level = helper.getLevel();
        Vec3 centre = at(helper, 16, 4, 16);
        long deadline = level.getGameTime() + lifetime;
        NavInvoker invoker = NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline);
        system.addInvoker(invoker);
        return invoker;
    }

    /** Stone at y = 1 over x, z 2..29. */
    private static void floor(GameTestHelper helper) {
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    /** Walls three high round x 20..28, z 16..26 — a room x 21..27, z 17..25 inside. */
    private static void room(GameTestHelper helper) {
        for (int y = 2; y <= 4; y++) {
            for (int x = 20; x <= 28; x++) {
                helper.setBlock(new BlockPos(x, y, 16), Blocks.STONE);
                helper.setBlock(new BlockPos(x, y, 26), Blocks.STONE);
            }
            for (int z = 16; z <= 26; z++) {
                helper.setBlock(new BlockPos(20, y, z), Blocks.STONE);
                helper.setBlock(new BlockPos(28, y, z), Blocks.STONE);
            }
        }
    }

    /**
     * What a goal out of reach is answered with, and how much was spent on it: no node, from the region graph; the
     * same answer the long way with the graph turned off.
     */
    private static void assertAnsweredAtOnce(
            GameTestHelper helper, NavigationSystem system, NavPathQuery query, String what) {
        NavPathQuery whole = query.withAllowPartialPaths(false);
        NavPathfinder.TestResult tested = system.testPath(whole, NavPathfindingMode.REGULAR);
        helper.assertTrue(
                !tested.exists() && tested.visited() == 0, what + ": out of reach with no node expanded — " + tested);
        NavPathfinder.Result found = system.findPathSync(whole);
        helper.assertTrue(
                found.status() == NavPathfinder.Status.FAIL && found.path() == null,
                what + ": a find that takes no partial path fails at once — " + found.status());
        NavPathfinder.Result partial = system.findPathSync(query);
        helper.assertTrue(
                partial.status() == NavPathfinder.Status.PARTIAL
                        && partial.path() != null
                        && partial.path().size() > 1,
                what + ": one that takes a partial path still gets the closest place — " + partial.status());
        helper.assertTrue(
                !system.testPathSync(query, NavPathfindingMode.HIERARCHICAL),
                what + ": the hierarchical test says no as well");
        regionGraph().set(false);
        try {
            NavPathfinder.TestResult alone = system.testPath(whole, NavPathfindingMode.REGULAR);
            helper.assertTrue(
                    !alone.exists() && alone.visited() > 0,
                    what + ": the same answer cell by cell, the long" + " way — " + alone);
        } finally {
            regionGraph().set(true);
        }
    }

    /** ⭐ <b>A room walled in, a pillar's top: out of reach, answered at once</b>; a way across open ground is not. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aGoalWalledInOrOnAPillarIsAnsweredAtOnce(GameTestHelper helper) {
        floor(helper);
        room(helper);
        // a pillar five high, two by two
        for (int y = 2; y <= 6; y++) {
            for (int x = 4; x <= 5; x++) {
                for (int z = 20; z <= 21; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system, 580);
        Vec3 outside = at(helper, 10.5, 2, 10.5);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    assertAnsweredAtOnce(
                            helper,
                            system,
                            query(NavAgent.HUMANOID, outside, at(helper, 24.5, 2, 21.5)),
                            "into the room");
                    assertAnsweredAtOnce(
                            helper,
                            system,
                            query(NavAgent.HUMANOID, outside, at(helper, 4.5, 7, 20.5)),
                            "onto the pillar");
                    NavPathQuery across = query(NavAgent.HUMANOID, outside, at(helper, 12.5, 2, 26.5))
                            .withAllowPartialPaths(false);
                    helper.assertTrue(
                            system.findPathSync(across).status() == NavPathfinder.Status.SUCCESS,
                            "across open ground: found");
                    NavPathfinder.TestResult hierarchical = system.testPath(across, NavPathfindingMode.HIERARCHICAL);
                    helper.assertTrue(
                            hierarchical.exists() && hierarchical.visited() < 32,
                            "and the hierarchical test finds a way through a few regions — " + hierarchical);
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /** <b>An island in a moat two deep</b>: a swimmer gets there; a body that cannot swim is answered at once. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void anIslandIsOutOfReachAtOnceForABodyThatCannotSwim(GameTestHelper helper) {
        floor(helper);
        // land two blocks up over the floor, a moat dug through it two deep round an island x, z 12..16
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                boolean moat = x >= 8 && x <= 20 && z >= 8 && z <= 20 && !(x >= 12 && x <= 16 && z >= 12 && z <= 16);
                for (int y = 2; y <= 3; y++) {
                    helper.setBlock(new BlockPos(x, y, z), moat ? Blocks.WATER : Blocks.STONE);
                }
            }
        }
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system, 580);
        Vec3 shore = at(helper, 4.5, 4, 4.5);
        Vec3 island = at(helper, 14.5, 4, 14.5);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            system.findPathSync(query(NavAgent.HUMANOID, shore, island)
                                                    .withAllowPartialPaths(false))
                                            .status()
                                    == NavPathfinder.Status.SUCCESS,
                            "a swimmer swims the moat and climbs out onto the island");
                    assertAnsweredAtOnce(helper, system, query(NON_SWIMMER, shore, island), "a body that cannot swim");
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /**
     * <b>A way opened, and shut again, is seen once the wall's section is built again</b>, in a level whose workers
     * build and publish it. That a section kept as it was works its edges out again against a neighbour built anew is
     * {@code NavRegionsTest.edgesToAChangedNeighbourAreWorkedOutAgain}'s: here a block changed beside a border is
     * built again on both sides of it.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 800)
    @PrefixGameTestTemplate(false)
    public static void aWallOpenedAndShutIsSeenOnceBuiltAgain(GameTestHelper helper) {
        floor(helper);
        room(helper);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavInvoker invoker = invoke(helper, system, 780);
        NavPathQuery in = query(NavAgent.HUMANOID, at(helper, 10.5, 2, 10.5), at(helper, 24.5, 2, 21.5))
                .withAllowPartialPaths(false);
        BlockPos gap = new BlockPos(20, 2, 21);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    helper.assertTrue(!system.testPathSync(in), "walled in");
                    helper.setBlock(gap, Blocks.AIR);
                    helper.setBlock(gap.above(), Blocks.AIR);
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "building the wall's section again"))
                .thenExecute(() -> {
                    helper.assertTrue(system.testPathSync(in), "in through the gap");
                    helper.assertTrue(
                            system.testPathSync(in, NavPathfindingMode.HIERARCHICAL),
                            "and the hierarchical test sees it too");
                    helper.setBlock(gap, Blocks.STONE);
                    helper.setBlock(gap.above(), Blocks.STONE);
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "building it again"))
                .thenExecute(() -> {
                    NavPathfinder.TestResult shut = system.testPath(in, NavPathfindingMode.REGULAR);
                    helper.assertTrue(!shut.exists() && shut.visited() == 0, "walled in again, at once — " + shut);
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    private static final int BASE = NavigationMazeGameTest.BASE;

    private static void place(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.getLevel()
                .setBlock(
                        helper.absolutePos(new BlockPos(x, y, z)),
                        state,
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /**
     * ⭐ <b>An island of patched ground in a deep lake, answered at once by a coarser level</b> (doc 50 §5.12) — a rail on
     * every other two by two of the island and of the shore round the lake, ground of another area, hundreds of regions
     * each side, past the first level's budget both ways (⚠️ a flat shore, closed in by the drop off the field's edge, is
     * a few dozen regions: the first level shows it alone — review H2; and so is one of block-high bumps, grouped for the
     * default body jumping them — doc 50 §5.16), but a few groups a cell at level 2 and up, the default body walking both
     * areas. On the floor of the world, as GameTests stand: the cells under it are outside the world. A body
     * that cannot swim, asking a second time — the first asks for the coarser levels, made where searches ask — is shown
     * it cannot get there without a node expanded; a bridge built across is seen once the hierarchy is made again over
     * it, and taken away, the same.
     */
    @GameTest(template = "nav_maze", batch = COARSE_BATCH, timeoutTicks = 1600)
    @PrefixGameTestTemplate(false)
    public static void anIslandOfPatchedGroundIsAnsweredAtOnceByACoarseLevel(GameTestHelper helper) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState rail = Blocks.RAIL.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        Vec3 shore = at(helper, 20.5, BASE + 1, 63.5);
        Vec3 island = at(helper, 61.5, BASE + 1, 62.5);
        // ⚠️ cell by cell, round the shore to the water's edge and over the island's patches takes more than the
        // default
        // 4096 nodes, with the region graph or without: given them, the levels must let the search look
        NavQueryFilter more =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(1 << 16).build();
        int[] asked = {0, 0};
        helper.startSequence()
                .thenExecute(() -> {
                    for (int x = 0; x < 127; x++) {
                        for (int z = 0; z < 127; z++) {
                            boolean lake = x >= 36
                                    && x <= 90
                                    && z >= 36
                                    && z <= 90
                                    && !(x >= 44 && x <= 82 && z >= 44 && z <= 82);
                            for (int y = 1; y <= BASE; y++) {
                                place(helper, x, y, z, lake && y >= BASE - 2 ? water : stone);
                            }
                            for (int y = BASE + 1; y < 16; y++) {
                                place(helper, x, y, z, !lake && (x / 2 + z / 2) % 2 == 0 && y == BASE + 1 ? rail : air);
                            }
                        }
                    }
                    NavigationMazeGameTest.cover(helper, 127);
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> {
                    // the coarser levels are made where searches ask for them (doc 50 §5.16): the first question asks,
                    // and is answered without them
                    NavPathQuery across = query(NON_SWIMMER, shore, island).withAllowPartialPaths(false);
                    NavPathfinder.TestResult first =
                            system.testPath(across.withFilter(more), NavPathfindingMode.REGULAR);
                    helper.assertTrue(!first.exists(), "asked first: " + first);
                })
                // asked again as each lot it asked for is made, until a coarse level answers
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isHierarchySettled(), "making what it asked for");
                    NavPathfinder.TestResult again = system.testPath(
                            query(NON_SWIMMER, shore, island).withAllowPartialPaths(false), NavPathfindingMode.REGULAR);
                    asked[0]++;
                    helper.assertTrue(again.visited() == 0, "asked " + asked[0] + " times: " + again);
                })
                // and the hierarchical test, going out from the shore through cells the proof never asked for: asked as
                // its cells are made, until a coarse level answers
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isHierarchySettled(), "making what it asked for");
                    NavPathfinder.TestResult hierarchical = system.testPath(
                            query(NON_SWIMMER, shore, island).withAllowPartialPaths(false),
                            NavPathfindingMode.HIERARCHICAL);
                    asked[1]++;
                    helper.assertTrue(
                            !hierarchical.exists() && hierarchical.visited() <= 32,
                            "the hierarchical test," + " asked " + asked[1] + " times: " + hierarchical);
                })
                .thenExecute(() -> {
                    EntityStudio.LOGGER.info(
                            "[es] nav regions: the island shown out of reach by a coarse level after {}"
                                    + " questions, and to the hierarchical test after {}",
                            asked[0] + 1,
                            asked[1]);
                    // a go a level a question, about: not a cell a question (measured 3 and 1)
                    helper.assertTrue(
                            asked[0] <= 6 && asked[1] <= 6,
                            "within a few questions: " + (asked[0] + 1) + ", " + asked[1]);
                    NavPathQuery across = query(NON_SWIMMER, shore, island).withAllowPartialPaths(false);
                    NavPathfinder.TestResult tested = system.testPath(across, NavPathfindingMode.REGULAR);
                    helper.assertTrue(
                            !tested.exists() && tested.visited() == 0,
                            "a body that cannot swim: out of reach, shown by a coarser level at once — " + tested);
                    // what that saves: the same question, with the region graph and without (reported, not asserted)
                    long[] nanos = new long[2];
                    for (int graph = 0; graph < 2; graph++) {
                        regionGraph().set(graph == 0);
                        try {
                            for (int i = 0; i < 10; i++) {
                                system.testPath(across, NavPathfindingMode.REGULAR);
                            }
                            long begin = System.nanoTime();
                            for (int i = 0; i < 20; i++) {
                                system.testPath(across, NavPathfindingMode.REGULAR);
                            }
                            nanos[graph] = (System.nanoTime() - begin) / 20;
                        } finally {
                            regionGraph().set(true);
                        }
                    }
                    EntityStudio.LOGGER.info(
                            "[es] nav regions: an island of patched ground, a body that cannot swim — {} µs"
                                    + " with the region graph, {} µs cell by cell",
                            nanos[0] / 1000,
                            nanos[1] / 1000);
                    // taking a partial path, as a move does: the shore nearest the island, gone for once the island is
                    // shown sealed off — no farther than the search alone gets (doc 50 §5.12 G4c)
                    NavPathQuery partial = query(NON_SWIMMER, shore, island);
                    long began = System.nanoTime();
                    NavPathfinder.Result near = system.findPathSync(partial);
                    long nearNanos = System.nanoTime() - began;
                    NavPathfinder.Result alone;
                    regionGraph().set(false);
                    try {
                        began = System.nanoTime();
                        alone = system.findPathSync(partial);
                        began = System.nanoTime() - began;
                    } finally {
                        regionGraph().set(true);
                    }
                    helper.assertTrue(
                            near.status() == NavPathfinder.Status.PARTIAL
                                    && near.path() != null
                                    && alone.path() != null,
                            "a partial path, either way: " + near.status() + ", " + alone.status());
                    double nearEnd = endDistance(near.path(), island);
                    double aloneEnd = endDistance(alone.path(), island);
                    helper.assertTrue(
                            nearEnd <= aloneEnd + 1e-6,
                            "on the shore no farther from the island: " + nearEnd + " against " + aloneEnd);
                    // ⚠️ a path's own count is its last search's: one gone for the nearest place had 512 more before it
                    helper.assertTrue(
                            near.path().explored() + 512 < alone.path().explored(),
                            "with fewer nodes: " + near.path().explored() + " (and up to 512 before it) against "
                                    + alone.path().explored());
                    EntityStudio.LOGGER.info(
                            "[es] nav regions: a partial path to the island — {} µs with the region graph,"
                                    + " {} µs cell by cell, ending {} and {} blocks off",
                            nearNanos / 1000,
                            began / 1000,
                            String.format(Locale.ROOT, "%.2f", nearEnd),
                            String.format(Locale.ROOT, "%.2f", aloneEnd));
                    // ⚠️ a failed assertion here is not the one reported: the steps after it run in the same tick, and
                    // the last to fail is what the test says — so each says what it saw
                    NavPathfinder.TestResult swum = system.testPath(
                            query(NavAgent.HUMANOID, shore, island)
                                    .withAllowPartialPaths(false)
                                    .withFilter(more),
                            NavPathfindingMode.REGULAR);
                    helper.assertTrue(
                            swum.exists(), "a swimmer swims the lake and climbs out onto the island — " + swum);
                    // a bridge across, a block wide, level with the shore and the island
                    for (int x = 36; x <= 43; x++) {
                        place(helper, x, BASE, 63, stone);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building the bridge in"))
                .thenExecute(() -> {
                    NavPathQuery across = query(NON_SWIMMER, shore, island).withAllowPartialPaths(false);
                    NavPathfinder.TestResult over =
                            system.testPath(across.withFilter(more), NavPathfindingMode.REGULAR);
                    NavPathfinder.TestResult alone;
                    regionGraph().set(false);
                    try {
                        alone = system.testPath(across.withFilter(more), NavPathfindingMode.REGULAR);
                    } finally {
                        regionGraph().set(true);
                    }
                    helper.assertTrue(over.exists(), "over the bridge — " + over + "; cell by cell alone, " + alone);
                    NavPathfinder.TestResult hierarchical = system.testPath(across, NavPathfindingMode.HIERARCHICAL);
                    helper.assertTrue(
                            hierarchical.exists() && hierarchical.visited() <= 32,
                            "and the hierarchical test sees the way at a coarser level — " + hierarchical);
                    for (int x = 36; x <= 43; x++) {
                        place(helper, x, BASE, 63, water);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "taking the bridge away"))
                .thenExecute(() -> {
                    NavPathfinder.TestResult again = system.testPath(
                            query(NON_SWIMMER, shore, island).withAllowPartialPaths(false), NavPathfindingMode.REGULAR);
                    helper.assertTrue(
                            !again.exists() && again.visited() == 0, "out of reach again, at once — " + again);
                    helper.assertTrue(
                            !system.testPathSync(
                                    query(NON_SWIMMER, shore, island).withAllowPartialPaths(false),
                                    NavPathfindingMode.HIERARCHICAL),
                            "and to the hierarchical test");
                    NavigationSystem.Stats stats = system.stats();
                    EntityStudio.LOGGER.info(
                            "[es] nav regions: the island's level — {} cells made over the field and"
                                    + " round it, {} KiB; {} made since the level loaded, {} µs each",
                            stats.regionCells(),
                            stats.regionCellBytes() / 1024,
                            stats.regionCellsMade(),
                            stats.regionCellsMade() == 0
                                    ? 0
                                    : stats.regionMakeNanos() / stats.regionCellsMade() / 1000);
                })
                .thenSucceed();
    }

    private static final String COARSE_BATCH = "navigation_regions_coarse";

    /** How far from {@code goal} a path ends. */
    private static double endDistance(NavPath path, Vec3 goal) {
        int last = path.size() - 1;
        return Math.sqrt(Math.pow(path.x(last) - goal.x, 2)
                + Math.pow(path.y(last) - goal.y, 2)
                + Math.pow(path.z(last) - goal.z, 2));
    }

    @AfterBatch(batch = COARSE_BATCH)
    public static void restoreRegionGraphAfterCoarse(ServerLevel level) {
        regionGraph().set(true);
    }

    /** The region graph setting — turned off for a moment by a test, and the batch puts it back whatever happened. */
    @SuppressWarnings("unchecked")
    private static ModConfigSpec.BooleanValue regionGraph() {
        return (ModConfigSpec.BooleanValue) ESServerConfig.SPEC.getValues().get("navigation.useRegionGraph");
    }

    @AfterBatch(batch = BATCH)
    public static void restoreRegionGraph(ServerLevel level) {
        regionGraph().set(true);
    }
}
