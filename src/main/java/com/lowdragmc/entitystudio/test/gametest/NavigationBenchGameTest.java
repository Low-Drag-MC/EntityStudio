package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavWorkers;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>What navigation data costs to build</b> — reported, never asserted (doc 50 §4.11): a test that fails
 * on a timing fails on whoever else is using the machine.
 *
 * <ul>
 *   <li><b>One section, on this thread</b>: copying its neighbourhood, and building it — over ordinary
 *       ground, over a dense cave pattern (the worst a section gets: cells and ceilings everywhere), over
 *       nothing, and inside stone.</li>
 *   <li><b>A neighbourhood, on the workers</b>: an invoker of radius 64 added, and the time until every
 *       section around it is built and published.</li>
 * </ul>
 *
 * <p>What is asserted is that the builds found what they should — a benchmark of a section with no cells
 * in it is a number about nothing. Its own batch, so no other scene runs beside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationBenchGameTest {

    private static final int ITERATIONS = 2000;

    private NavigationBenchGameTest() {}

    @GameTest(template = "nav_area", batch = "navigation_bench", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatBuildingCosts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NavigationSystem system = NavigationSystem.of(level);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);

        // ordinary ground: a floor, a step of slabs, some fences, the odd block — a section a village sits in
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.GRASS_BLOCK);
                if ((x * 7 + z * 3) % 11 == 0) {
                    helper.setBlock(new BlockPos(x, 2, z), Blocks.OAK_SLAB);
                } else if ((x + z * 5) % 13 == 0) {
                    helper.setBlock(new BlockPos(x, 2, z), Blocks.OAK_FENCE);
                } else if ((x * 3 + z) % 17 == 0) {
                    helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
                }
            }
        }
        BlockPos ground = origin.offset(16, 2, 16);
        report(helper, system, "ordinary ground", ground, true);

        // a dense cave: solid every fourth block in a diagonal lattice — cells, ceilings and floors everywhere
        for (int x = 0; x < 32; x++) {
            for (int y = 4; y < 24; y++) {
                for (int z = 0; z < 32; z++) {
                    if ((x + y * 3 + z * 2) % 4 == 0) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
            }
        }
        BlockPos cave = origin.offset(16, 14, 16);
        report(helper, system, "dense cave", cave, true);

        // nothing, and stone: what most of a world is
        report(helper, system, "open sky", origin.offset(16, 120, 16), false);
        for (int x = 0; x < 32; x++) {
            for (int y = 4; y < 24; y++) {
                for (int z = 0; z < 32; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        report(helper, system, "stone, with ground on its top", cave, false);

        // the workers: everything within 64 blocks, built and published
        Vec3 centre = Vec3.atCenterOf(origin.offset(16, 8, 16));
        long deadline = level.getGameTime() + 1100;
        NavInvoker invoker = NavInvoker.following(() -> centre, 64, 80, () -> level.getGameTime() < deadline);
        long[] began = new long[2];
        helper.startSequence()
                .thenExecute(() -> {
                    system.addInvoker(invoker);
                    began[0] = System.nanoTime();
                    began[1] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(system.isSettled() && system.stats().published() > 0, "still building");
                })
                .thenExecute(() -> {
                    long millis = (System.nanoTime() - began[0]) / 1_000_000;
                    // ⚠️ the round's own: the level's stats are everything any invoker built, and their percentiles
                    // are of the latest 512 builds, most of them before this round — one build's cost is the lines
                    // above, on this thread (maze review T4)
                    EntityStudio.LOGGER.info(
                            "[es] nav bench: radius 64 — {}, built and published in {} ms over {}"
                                    + " ticks on {} worker(s); server thread {} µs last tick",
                            NavigationMazeBenchGameTest.navigationOver(
                                    system,
                                    (int) centre.x - 64,
                                    (int) centre.z - 64,
                                    (int) centre.x + 64,
                                    (int) centre.z + 64),
                            millis,
                            level.getGameTime() - began[1],
                            NavWorkers.threads(),
                            system.stats().lastTickNanos() / 1000);
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /**
     * <b>What a search costs</b>: across open ground corner to corner, and through a maze of two-wide
     * corridors that doubles back on itself — the most nodes a 32 × 32 floor makes a search expand. Each on
     * this thread, warmed up; then the same maze search asked of the workers as many times at once as the level's
     * stats keep timings of ({@link NavigationSystem#TIMINGS}).
     *
     * <p>⚠️ The floor is walled round: it stands a block above the world's ground, and a body that jumps
     * would otherwise drop off its edge and walk round the maze.
     */
    @GameTest(template = "nav_area", batch = "navigation_bench_search", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatSearchingCosts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NavigationSystem system = NavigationSystem.of(level);
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                if (x == 0 || x == 31 || z == 0 || z == 31) {
                    for (int y = 2; y <= 4; y++) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
            }
        }
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        Vec3 from = new Vec3(origin.getX() + 1.5, origin.getY() + 2, origin.getZ() + 1.5);
        Vec3 to = new Vec3(origin.getX() + 30.5, origin.getY() + 2, origin.getZ() + 30.5);
        Vec3 centre = Vec3.atCenterOf(origin.offset(16, 4, 16));
        long deadline = level.getGameTime() + 1100;
        NavInvoker invoker = NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline);
        system.addInvoker(invoker);
        NavPathQuery query = NavPathQuery.of(NavAgent.HUMANOID, from.x, from.y, from.z, to.x, to.y, to.z)
                .withFilter(NavQueryFilter.defaults().toBuilder()
                        .maxSearchNodes(1 << 16)
                        .build());
        int[] answered = new int[2];
        int[] askedTick = new int[1];
        long[] askedBefore = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    NavPath open = search(helper, system, query, "open ground, corner to corner");
                    helper.assertTrue(open.size() == 2, "open ground is one straight line: " + open.size() + " points");
                    // walls three high across every third row, a gap at alternate ends: one corridor, there and back
                    for (int row = 1; row * 3 < 30; row++) {
                        int gap = row % 2 == 0 ? 1 : 30;
                        for (int x = 1; x <= 30; x++) {
                            if (x == gap) {
                                continue;
                            }
                            for (int y = 2; y <= 4; y++) {
                                helper.setBlock(new BlockPos(x, y, row * 3), Blocks.STONE);
                            }
                        }
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still rebuilding"))
                .thenExecute(() -> {
                    NavPath maze = search(helper, system, query, "a maze doubling back nine times");
                    // a maze that let the search through a gap it should not have would report a number about nothing
                    helper.assertTrue(
                            maze.explored() > 400 && maze.size() >= 10,
                            "the maze is a maze: " + maze.explored() + " nodes, " + maze.size() + " points");
                    askedTick[0] = level.getServer().getTickCount();
                    askedBefore[0] = system.stats().queries();
                    for (int i = 0; i < NavigationSystem.TIMINGS; i++) {
                        system.findPathAsync(query, (id, result) -> {
                            answered[0]++;
                            if (result.status() == NavPathfinder.Status.SUCCESS) {
                                answered[1]++;
                            }
                        });
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        answered[0] == NavigationSystem.TIMINGS, "waiting for the workers: " + answered[0]))
                .thenExecute(() -> {
                    helper.assertTrue(
                            answered[1] == NavigationSystem.TIMINGS,
                            "every one found the way: " + answered[1] + " of " + NavigationSystem.TIMINGS);
                    NavigationSystem.Stats stats = system.stats();
                    helper.assertTrue(
                            stats.queries() - askedBefore[0] == NavigationSystem.TIMINGS,
                            "nothing but these answered meanwhile: " + (stats.queries() - askedBefore[0]));
                    // timed on the workers, query by query — a wall clock across ticks measures how far behind the
                    // server happens to be after the searches above, not the searches; and as many as the level's
                    // stats keep, so their percentiles are these searches' alone, not the level's latest whosever
                    // (maze review T4)
                    EntityStudio.LOGGER.info(
                            "[es] nav bench: the maze search {} times at once on {} worker(s) — one"
                                    + " query p50 {} µs, p99 {} µs on its worker; all answered {} tick(s) after asking",
                            NavigationSystem.TIMINGS,
                            NavWorkers.threads(),
                            stats.queryP50Nanos() / 1000,
                            stats.queryP99Nanos() / 1000,
                            level.getServer().getTickCount() - askedTick[0]);
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    private static NavPath search(GameTestHelper helper, NavigationSystem system, NavPathQuery query, String what) {
        // warm-up, for the JIT: the open-ground search is the first this JVM makes, and fifty left it half
        // interpreted — a hundred µs for thirty nodes, against the maze's 1.5 million nodes a second after it
        for (int i = 0; i < 500; i++) {
            system.findPathSync(query);
        }
        int runs = 200;
        NavPathfinder.Result result = null;
        long start = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            result = system.findPathSync(query);
        }
        long nanos = (System.nanoTime() - start) / runs;
        helper.assertTrue(result.status() == NavPathfinder.Status.SUCCESS, what + ": found " + result.status());
        NavPath path = result.path();
        EntityStudio.LOGGER.info(
                "[es] nav bench: search over {} — {} µs (straightened), {} nodes expanded"
                        + " ({} k nodes/s), {} points after straightening, cost {} ticks",
                what,
                String.format("%.1f", nanos / 1000.0),
                path.explored(),
                String.format("%.0f", path.explored() / (nanos / 1.0E9) / 1000),
                path.size(),
                String.format("%.1f", path.cost()));
        return path;
    }

    private static void report(
            GameTestHelper helper, NavigationSystem system, String what, BlockPos at, boolean expectCells) {
        int sx = at.getX() >> 4;
        int sy = at.getY() >> 4;
        int sz = at.getZ() >> 4;
        system.measure(sx, sy, sz, ITERATIONS / 10); // warm-up, for the JIT
        NavigationSystem.Measured measured = system.measure(sx, sy, sz, ITERATIONS);
        NavSection section = measured.section();
        helper.assertTrue(!expectCells || section.size() > 0, what + ": the section has cells to build");
        EntityStudio.LOGGER.info(
                "[es] nav bench: {} — copy {} µs (all 27 sections, nothing shared), build {} µs;"
                        + " {} cells, {} bytes",
                what,
                String.format("%.1f", measured.copyNanos() / 1000.0),
                String.format("%.1f", measured.buildNanos() / 1000.0),
                section.size(),
                section.memoryBytes());
    }
}
