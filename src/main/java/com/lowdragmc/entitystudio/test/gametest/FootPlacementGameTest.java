package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * Foot Placement's ground probe against real blocks — what JUnit cannot reach: the block column
 * scan on a stone top, a slab, both steps of a stair, a fence post and its side, an empty column,
 * a probe that starts inside a block; and the promise doc 36 §6 I2 makes for it, that a frame of
 * probing allocates nothing.
 *
 * <p>⚠️ Two things about where GameTest puts a test. The columns are built <b>high up</b>, each test
 * on its own storey: these 1×1×1 tests lie only a few blocks apart, {@code setBlock} does not clamp
 * to the structure, and every neighbour's floor is at y = 1 ({@link ESGameTestHelpers#buildFloor}).
 * And the structures sit <b>millions of blocks from the origin</b>, where a {@code float} cannot
 * hold a quarter of a block — so the sub-block probes go through the probe's double-precision
 * {@link BlockColumnProbe#sweepColumn}, and the float {@code sweep} is checked once, on a whole
 * block. The first run of this file read a neighbour's slab for its own stone and a fence for its
 * own stair, for those two reasons.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FootPlacementGameTest {

    private static final float EPS = 1e-4f;
    private static final Vector3f DOWN = new Vector3f(0f, -1f, 0f);

    /** Stone, a bottom slab, stairs facing east, a fence, and nothing, on x = 2..6 of row z = 2, at {@code storey}. */
    private static void buildColumns(GameTestHelper helper, int storey) {
        for (int x = 2; x <= 6; x++) {
            for (int y = storey - 1; y <= storey + 3; y++) {
                helper.setBlock(new BlockPos(x, y, 2), Blocks.AIR);
            }
        }
        helper.setBlock(new BlockPos(2, storey, 2), Blocks.STONE);
        helper.setBlock(new BlockPos(3, storey, 2), Blocks.STONE_SLAB);
        helper.setBlock(new BlockPos(4, storey, 2), Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
        helper.setBlock(new BlockPos(5, storey, 2), Blocks.OAK_FENCE);
        helper.setBlock(new BlockPos(5, storey - 1, 2), Blocks.STONE);
    }

    /** The exact world x of column {@code x} at fraction {@code fx} across it. */
    private static double worldX(GameTestHelper helper, int x, double fx) {
        return helper.absolutePos(new BlockPos(0, 0, 0)).getX() + x + fx;
    }

    /** The exact world z of row z = 2, mid-block. */
    private static double worldZ(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(0, 0, 0)).getZ() + 2.5;
    }

    /** The world height of the storey's base — where its blocks' bottoms are. */
    private static double base(GameTestHelper helper, int storey) {
        return helper.absolutePos(new BlockPos(0, 0, 0)).getY() + storey;
    }

    /** A column scan from 2.5 above the storey's base down to half a block below it. */
    private static boolean scan(GameTestHelper helper, BlockColumnProbe probe, int storey, int x, double fx, float radius,
                                Vector3f hit, Vector3f normal) {
        double base = base(helper, storey);
        return probe.sweepColumn(worldX(helper, x, fx), worldZ(helper), base + 2.5, base - 0.5, radius, hit, normal);
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theColumnScanFindsTheTopUnderTheFootShapeBySpot(GameTestHelper helper) {
        int storey = 8;
        buildColumns(helper, storey);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        BlockColumnProbe probe = new BlockColumnProbe(pig);
        Vector3f hit = new Vector3f();
        Vector3f normal = new Vector3f();
        float base = (float) base(helper, storey);

        assertTrue(helper, "stone is hit", scan(helper, probe, storey, 2, 0.5, 0f, hit, normal));
        assertEq(helper, "at its top", base + 1f, hit.y, EPS);
        assertEq(helper, "facing up", 1f, normal.y, EPS);

        assertTrue(helper, "a slab is hit", scan(helper, probe, storey, 3, 0.5, 0f, hit, normal));
        assertEq(helper, "half way up", base + 0.5f, hit.y, EPS);

        // a stair FACING east rises towards the east: the west half is the low step, the east half the high
        assertTrue(helper, "the stair's lower step", scan(helper, probe, storey, 4, 0.25, 0f, hit, normal));
        assertEq(helper, "is half a block", base + 0.5f, hit.y, EPS);
        assertTrue(helper, "the stair's upper step", scan(helper, probe, storey, 4, 0.75, 0f, hit, normal));
        assertEq(helper, "is a whole block", base + 1f, hit.y, EPS);
        // ⚠️ and the step is told apart along x, not z: VoxelShape.max(Y, a, b) reads a as z and b as x
        assertTrue(helper, "the lower step, further along z", scan(helper, probe, storey, 4, 0.25, 0f, hit, normal)
                && probe.sweepColumn(worldX(helper, 4, 0.25), worldZ(helper) + 0.3, base + 2.5, base - 0.5, 0f, hit, normal));
        assertEq(helper, "is still half a block", base + 0.5f, hit.y, EPS);

        assertTrue(helper, "a fence post", scan(helper, probe, storey, 5, 0.5, 0f, hit, normal));
        assertEq(helper, "stands a block and a half", base + 1.5f, hit.y, EPS);
        assertTrue(helper, "beside the post", scan(helper, probe, storey, 5, 0.1, 0f, hit, normal));
        assertEq(helper, "the column falls through to the stone below", base, hit.y, EPS);
        assertTrue(helper, "but a sweep with a radius reaches the post", scan(helper, probe, storey, 5, 0.3, 0.1f, hit, normal));
        assertEq(helper, "and takes the highest of its columns", base + 1.5f, hit.y, EPS);

        assertTrue(helper, "an empty column is a miss", !scan(helper, probe, storey, 6, 0.5, 0f, hit, normal));
        assertTrue(helper, "a probe too short to reach the stone misses too",
                !probe.sweepColumn(worldX(helper, 2, 0.5), worldZ(helper), base + 2.5, base + 1.5, 0f, hit, normal));
        assertTrue(helper, "a probe starting inside the stone hits",
                probe.sweepColumn(worldX(helper, 2, 0.5), worldZ(helper), base + 0.5, base - 0.5, 0f, hit, normal));
        assertEq(helper, "where it started, as a penetrating sweep reports", base + 0.5f, hit.y, EPS);

        // the float entry the node calls: whatever the float made of the coordinates out here — a
        // whole block off, at ten million — it answers exactly what the scan answers for the same numbers
        Vector3f start = new Vector3f((float) worldX(helper, 2, 0.5), base + 2.5f, (float) worldZ(helper));
        boolean viaFloat = probe.sweep(start, DOWN, 3f, 0f, hit, normal);
        float floatY = hit.y;
        boolean viaScan = probe.sweepColumn(start.x, start.z, base + 2.5, base - 0.5, 0f, hit, normal);
        assertEq(helper, "the float sweep delegates to the scan", viaScan, viaFloat);
        if (viaScan) {
            assertEq(helper, "and lands where the scan lands", hit.y, floatY, EPS);
        }

        assertEq(helper, "on the ground is the pig's own answer", pig.onGround(), probe.isOnGround());
        Vector3f floor = new Vector3f();
        assertTrue(helper, "the floor is known", probe.floorLocation(floor));
        assertEq(helper, "at the pig's feet", (float) pig.getY(), floor.y, EPS);
        helper.succeed();
    }

    /** The promise of doc 36 §6 I2: a thousand probes over every kind of column, and not a byte allocated. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFrameOfProbingAllocatesNothing(GameTestHelper helper) {
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean threads) || !threads.isThreadAllocatedMemoryEnabled()) {
            helper.succeed();   // this JVM cannot measure per-thread allocation
            return;
        }
        int storey = 14;
        buildColumns(helper, storey);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        BlockColumnProbe probe = new BlockColumnProbe(pig);
        Vector3f hit = new Vector3f();
        Vector3f normal = new Vector3f();
        double base = base(helper, storey);
        double z = worldZ(helper);
        double[] xs = {worldX(helper, 2, 0.5), worldX(helper, 3, 0.5), worldX(helper, 4, 0.25), worldX(helper, 4, 0.75),
                worldX(helper, 5, 0.5), worldX(helper, 6, 0.5)};
        // the warm-up bakes the partial shapes' tables and lets the JIT see the path
        for (int i = 0; i < 3000; i++) {
            probe.sweepColumn(xs[i % xs.length], z, base + 2.5, base - 0.5, 0.05f, hit, normal);
        }
        assertTrue(helper, "the slab, the stair and the fence have tables: " + BlockColumnProbe.bakedStates(),
                BlockColumnProbe.bakedStates() >= 3);
        long thread = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 1000; i++) {
            probe.sweepColumn(xs[i % xs.length], z, base + 2.5, base - 0.5, 0.05f, hit, normal);
        }
        long allocated = threads.getThreadAllocatedBytes(thread) - before;
        EntityStudio.LOGGER.info("[foot placement] a thousand block probes allocated {} bytes", allocated);
        assertTrue(helper, "a thousand probes allocated " + allocated + " bytes", allocated < 2048);
        helper.succeed();
    }
}
