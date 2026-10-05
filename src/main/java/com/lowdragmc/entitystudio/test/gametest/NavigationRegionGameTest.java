package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavPathfindingMode;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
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

    private NavigationRegionGameTest() {
    }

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
    private static void assertAnsweredAtOnce(GameTestHelper helper, NavigationSystem system, NavPathQuery query,
                                             String what) {
        NavPathQuery whole = query.withAllowPartialPaths(false);
        NavPathfinder.TestResult tested = system.testPath(whole, NavPathfindingMode.REGULAR);
        helper.assertTrue(!tested.exists() && tested.visited() == 0, what + ": out of reach with no node expanded — "
                + tested);
        NavPathfinder.Result found = system.findPathSync(whole);
        helper.assertTrue(found.status() == NavPathfinder.Status.FAIL && found.path() == null,
                what + ": a find that takes no partial path fails at once — " + found.status());
        NavPathfinder.Result partial = system.findPathSync(query);
        helper.assertTrue(partial.status() == NavPathfinder.Status.PARTIAL && partial.path() != null
                && partial.path().size() > 1, what + ": one that takes a partial path still gets the closest place — "
                + partial.status());
        helper.assertTrue(!system.testPathSync(query, NavPathfindingMode.HIERARCHICAL),
                what + ": the hierarchical test says no as well");
        regionGraph().set(false);
        try {
            NavPathfinder.TestResult alone = system.testPath(whole, NavPathfindingMode.REGULAR);
            helper.assertTrue(!alone.exists() && alone.visited() > 0, what + ": the same answer cell by cell, the long"
                    + " way — " + alone);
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
                    assertAnsweredAtOnce(helper, system, query(NavAgent.HUMANOID, outside, at(helper, 24.5, 2, 21.5)),
                            "into the room");
                    assertAnsweredAtOnce(helper, system, query(NavAgent.HUMANOID, outside, at(helper, 4.5, 7, 20.5)),
                            "onto the pillar");
                    NavPathQuery across = query(NavAgent.HUMANOID, outside, at(helper, 12.5, 2, 26.5))
                            .withAllowPartialPaths(false);
                    helper.assertTrue(system.findPathSync(across).status() == NavPathfinder.Status.SUCCESS,
                            "across open ground: found");
                    NavPathfinder.TestResult hierarchical = system.testPath(across, NavPathfindingMode.HIERARCHICAL);
                    helper.assertTrue(hierarchical.exists() && hierarchical.visited() < 32,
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
                    helper.assertTrue(system.findPathSync(query(NavAgent.HUMANOID, shore, island)
                            .withAllowPartialPaths(false)).status() == NavPathfinder.Status.SUCCESS,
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
                    helper.assertTrue(system.testPathSync(in, NavPathfindingMode.HIERARCHICAL),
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
