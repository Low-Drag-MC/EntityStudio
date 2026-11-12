package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe;
import com.sun.management.ThreadMXBean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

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
        helper.setBlock(
                new BlockPos(4, storey, 2),
                Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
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
    private static boolean scan(
            GameTestHelper helper,
            BlockColumnProbe probe,
            int storey,
            int x,
            double fx,
            float radius,
            Vector3f hit,
            Vector3f normal) {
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
        assertTrue(
                helper,
                "the lower step, further along z",
                scan(helper, probe, storey, 4, 0.25, 0f, hit, normal)
                        && probe.sweepColumn(
                                worldX(helper, 4, 0.25),
                                worldZ(helper) + 0.3,
                                base + 2.5,
                                base - 0.5,
                                0f,
                                hit,
                                normal));
        assertEq(helper, "is still half a block", base + 0.5f, hit.y, EPS);

        assertTrue(helper, "a fence post", scan(helper, probe, storey, 5, 0.5, 0f, hit, normal));
        assertEq(helper, "stands a block and a half", base + 1.5f, hit.y, EPS);
        assertTrue(helper, "beside the post", scan(helper, probe, storey, 5, 0.1, 0f, hit, normal));
        assertEq(helper, "the column falls through to the stone below", base, hit.y, EPS);
        assertTrue(
                helper,
                "but a sweep with a radius reaches the post",
                scan(helper, probe, storey, 5, 0.3, 0.1f, hit, normal));
        assertEq(helper, "and takes the highest of its columns", base + 1.5f, hit.y, EPS);

        assertTrue(helper, "an empty column is a miss", !scan(helper, probe, storey, 6, 0.5, 0f, hit, normal));
        assertTrue(
                helper,
                "a probe too short to reach the stone misses too",
                !probe.sweepColumn(worldX(helper, 2, 0.5), worldZ(helper), base + 2.5, base + 1.5, 0f, hit, normal));
        assertTrue(
                helper,
                "a probe starting inside the stone hits",
                probe.sweepColumn(worldX(helper, 2, 0.5), worldZ(helper), base + 0.5, base - 0.5, 0f, hit, normal));
        assertEq(helper, "where it started, as a penetrating sweep reports", base + 0.5f, hit.y, EPS);

        // ⚠️ The float entry is the one GroundProbe exposes, and out here it cannot name a column:
        // at ten million blocks a float holds no fraction left, so the column it rounds to is not the
        // one these doubles name. That is the whole reason sweepColumn takes doubles and the node
        // calls it. What is asserted, then, is that the float entry still lands on a real top — the
        // start is the middle column of five, whose neighbours are built too, so a hit is owed
        // whichever way the rounding goes — and that the scan handed the float's own numbers agrees.
        // An earlier version compared the two results with no demand that either hit, which passed
        // with both of them missing.
        Vector3f start = new Vector3f((float) worldX(helper, 4, 0.5), base + 2.5f, (float) worldZ(helper));
        // ⚠️ Which column those floats name is not knowable in advance — it depends on where the test
        // world happened to put this structure — so put a block under wherever they do land, and then
        // the float entry owes a hit at a height this test chose. Asserting that it hits one of the
        // columns built above would be a coin toss on the rounding, and comparing it against the scan
        // with no demand that either hit passes with both of them missing, which is what it did.
        // ⚠️ straight into the level at its world position: going through the helper's relative
        // coordinates puts the structure's rotation between the write and the read, and the block
        // lands in a different column on the runs where that rotation is not zero
        BlockPos landed = BlockPos.containing(start.x, base, start.z);
        helper.getLevel().setBlock(landed, Blocks.STONE.defaultBlockState(), 3);
        for (int up = 1; up <= 2; up++) {
            helper.getLevel().setBlock(landed.above(up), Blocks.AIR.defaultBlockState(), 3);
        }
        boolean viaFloat = probe.sweep(start, DOWN, 3f, 0f, hit, normal);
        float floatY = hit.y;
        assertTrue(helper, "the float entry finds the block put under it", viaFloat);
        assertEq(helper, "on top of it", base + 1f, floatY, EPS);
        assertTrue(
                helper,
                "and the scan, handed the float's own numbers, finds it too",
                probe.sweepColumn(start.x, start.z, base + 2.5, base - 0.5, 0f, hit, normal));
        assertEq(helper, "at the same height", hit.y, floatY, EPS);

        // ⚠️ Not the pig's own onGround. The node asks the mover whether the body is walking
        // (Unreal's IsMovingOnGround), and a client's copy of a mover-driven body has vanilla's flag
        // false on nine frames in ten of a walk — the defect doc 36 §9.6 records. The game thread
        // pushes its answer in once a frame and the worker reads that; so push both answers.
        probe.setGrounded(true);
        assertTrue(helper, "the probe answers the snapshot the game thread gave it", probe.isOnGround());
        probe.setGrounded(false);
        assertTrue(helper, "and answers the other one", !probe.isOnGround());

        Vector3f floor = new Vector3f();
        assertTrue(helper, "the floor is known", probe.floorLocation(floor));
        assertEq(
                helper,
                "at the height this test put the body",
                (float) helper.absolutePos(new BlockPos(1, 2, 1)).getY(),
                floor.y,
                0.51f);
        helper.succeed();
    }

    /** The promise of doc 36 §6 I2: a thousand probes over every kind of column, and not a byte allocated. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFrameOfProbingAllocatesNothing(GameTestHelper helper) {
        int storey = 14;
        buildColumns(helper, storey);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        BlockColumnProbe probe = new BlockColumnProbe(pig);
        Vector3f hit = new Vector3f();
        Vector3f normal = new Vector3f();
        double base = base(helper, storey);
        double z = worldZ(helper);
        double[] xs = {
            worldX(helper, 2, 0.5),
            worldX(helper, 3, 0.5),
            worldX(helper, 4, 0.25),
            worldX(helper, 4, 0.75),
            worldX(helper, 5, 0.5),
            worldX(helper, 6, 0.5)
        };
        // the warm-up bakes the partial shapes' tables and lets the JIT see the path
        int hits = 0;
        for (int i = 0; i < 3000; i++) {
            if (probe.sweepColumn(xs[i % xs.length], z, base + 2.5, base - 0.5, 0.05f, hit, normal)) {
                hits++;
            }
        }
        // ⚠️ The gate on the warm-up has to be this run's own doing. Counting the baked shape tables
        // does not qualify: they live in a static map, another test in the same JVM fills it, and a
        // scan that returned early without touching a block would still find it full. Five of the
        // six columns hold something, so five sixths of the sweeps owe a hit.
        assertEq(
                helper,
                "the warm-up really scanned the columns (tables baked: " + BlockColumnProbe.bakedStates() + ")",
                2500,
                hits);
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(bean instanceof ThreadMXBean threads) || !threads.isThreadAllocatedMemoryEnabled()) {
            helper.succeed(); // this JVM cannot measure per-thread allocation; the scan above still ran
            return;
        }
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
