package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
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

    private NavigationBenchGameTest() {
    }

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
                    NavigationSystem.Stats stats = system.stats();
                    long millis = (System.nanoTime() - began[0]) / 1_000_000;
                    EntityStudio.LOGGER.info("[es] nav bench: radius 64 — {} sections ({} with cells, {} cells) built"
                                    + " and published in {} ms over {} ticks on {} worker(s); one build p50 {} µs, p99 {} µs;"
                                    + " {} KiB; server thread {} µs last tick",
                            stats.published(), stats.withCells(), stats.cells(), millis,
                            level.getGameTime() - began[1], NavWorkers.threads(), stats.buildP50Nanos() / 1000,
                            stats.buildP99Nanos() / 1000, stats.memoryBytes() / 1024, stats.lastTickNanos() / 1000);
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    private static void report(GameTestHelper helper, NavigationSystem system, String what, BlockPos at,
                               boolean expectCells) {
        int sx = at.getX() >> 4;
        int sy = at.getY() >> 4;
        int sz = at.getZ() >> 4;
        system.measure(sx, sy, sz, ITERATIONS / 10);   // warm-up, for the JIT
        NavigationSystem.Measured measured = system.measure(sx, sy, sz, ITERATIONS);
        NavSection section = measured.section();
        helper.assertTrue(!expectCells || section.size() > 0, what + ": the section has cells to build");
        EntityStudio.LOGGER.info("[es] nav bench: {} — copy {} µs (all 27 sections, nothing shared), build {} µs;"
                        + " {} cells, {} bytes", what, String.format("%.1f", measured.copyNanos() / 1000.0),
                String.format("%.1f", measured.buildNanos() / 1000.0), section.size(), section.memoryBytes());
    }
}
