package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.sun.management.ThreadMXBean;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * What the queries cost — reported, never asserted (doc 41 §13.3): a test that fails on a
 * timing fails on whoever else is using the machine.
 *
 * <p>One body carrying an 8 × 8 grid of hurt spheres — a boss's worth — twelve blocks over its head,
 * where no other scene's volumes are. Timed, and weighed in bytes allocated: a ray across one row
 * (volumes only, then the whole query with bodies and blocks), a sphere overlapping the middle of the
 * grid, one meeting nothing at all, and a tick of the body placing all sixty-four. What is asserted is
 * that each query found what it should: a benchmark of a query that silently met nothing is a number
 * about nothing.
 *
 * <p>Its own batch, so no other scene runs beside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionBenchGameTest {

    private CollisionBenchGameTest() {}

    private static final int SIDE = 8;
    private static final float SPACING = 0.6f;
    private static final float HEIGHT = 12f;
    private static final int QUERIES = 20_000;
    private static final int TICKS = 200;

    @GameTest(template = "empty", batch = "collision_bench")
    @PrefixGameTestTemplate(false)
    public static void reportsWhatTheQueriesCost(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 3));
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("Boss");
            for (int x = 0; x < SIDE; x++) {
                for (int z = 0; z < SIDE; z++) {
                    ESObject part = new ESObject("Part" + x + "_" + z);
                    ColliderComponent volume = ColliderComponent.hurtBox(EsShape.sphere(0.25f));
                    volume.offset().set(offset(x), HEIGHT, offset(z));
                    part.addComponent(volume);
                    root.addChild(part);
                }
            }
            return root;
        });
        assertTrue(helper, "the grid was built", tree != null);
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        Level level = pig.level();
        Vec3 middle = pig.position().add(0.0, HEIGHT, 0.0);
        for (int i = 0; i < QUERIES / 10; i++) { // warm-up, for the JIT
            row(level, middle, i, true);
        }

        long started = System.nanoTime();
        long allocated = allocated();
        int met = 0;
        for (int i = 0; i < QUERIES; i++) {
            met += row(level, middle, i, true);
        }
        double volumesOnly = micros(started, QUERIES);
        long volumesOnlyBytes = (allocated() - allocated) / QUERIES;
        assertTrue(helper, "a row of the grid was found (" + met + ")", met > 0);

        started = System.nanoTime();
        allocated = allocated();
        int metAll = 0;
        for (int i = 0; i < QUERIES; i++) {
            metAll += row(level, middle, i, false);
        }
        double whole = micros(started, QUERIES);
        long wholeBytes = (allocated() - allocated) / QUERIES;

        started = System.nanoTime();
        allocated = allocated();
        int found = 0;
        for (int i = 0; i < QUERIES; i++) {
            found += Collision.overlap(level, SPHERE, Collision.NO_TURN, middle)
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .bodies(false)
                    .world(false)
                    .multi()
                    .size();
        }
        double overlap = micros(started, QUERIES);
        long overlapBytes = (allocated() - allocated) / QUERIES;
        assertTrue(helper, "the middle of the grid was found (" + found + ")", found > 0);

        started = System.nanoTime();
        allocated = allocated();
        int empty = 0;
        Vec3 nowhere = middle.add(0.0, 6.0, 0.0);
        for (int i = 0; i < QUERIES; i++) {
            empty += Collision.overlap(level, SPHERE, Collision.NO_TURN, nowhere)
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .multi()
                    .size();
        }
        double miss = micros(started, QUERIES);
        long missBytes = (allocated() - allocated) / QUERIES;
        assertTrue(helper, "and nothing is where nothing was put (" + empty + ")", empty == 0);

        started = System.nanoTime();
        allocated = allocated();
        for (int i = 0; i < TICKS; i++) {
            ESGameTestHelpers.tick(pig);
        }
        double tick = micros(started, TICKS);
        long tickBytes = (allocated() - allocated) / TICKS;

        // where it ran goes in the report: a test's place is anywhere in the world, and a cast millions of blocks out
        // walks the tree with a wider margin (doc 56 §19.9) — 1.4 µs near spawn is 6 µs eight million blocks out
        EntityStudio.LOGGER.info(String.format(
                Locale.ROOT,
                "[es] collision bench, %d volumes on one body, %.0f blocks out: a ray across a row %.2f us / %d B volumes"
                        + " only (%.1f met), %.2f us / %d B with bodies and blocks (%.1f met); a 1-block sphere %.2f us"
                        + " / %d B (%.1f found); one meeting nothing, bodies and blocks asked, %.2f us / %d B;"
                        + " a tick of the body placing them %.1f us / %d B",
                SIDE * SIDE,
                Math.max(Math.abs(middle.x), Math.abs(middle.z)),
                volumesOnly,
                volumesOnlyBytes,
                met / (double) QUERIES,
                whole,
                wholeBytes,
                metAll / (double) QUERIES,
                overlap,
                overlapBytes,
                found / (double) QUERIES,
                miss,
                missBytes,
                tick,
                tickBytes));
        helper.succeed();
    }

    private static final EsShape SPHERE = EsShape.sphere(1f);

    /** What this thread has allocated so far — what "no allocation" is measured by. */
    private static long allocated() {
        return ((ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean())
                .getThreadAllocatedBytes(Thread.currentThread().threadId());
    }

    private static float offset(int index) {
        return (index - (SIDE - 1) / 2f) * SPACING;
    }

    /** A ray along x across one row of the grid; how many volumes it met. */
    private static int row(Level level, Vec3 middle, int i, boolean volumesOnly) {
        double z = middle.z + offset(i % SIDE);
        Vec3 from = new Vec3(middle.x - 3.0, middle.y, z);
        Vec3 to = new Vec3(middle.x + 3.0, middle.y, z);
        var query = Collision.trace(level, from, to).byChannel(CollisionChannels.ATTACK_ID);
        return (volumesOnly ? query.bodies(false).world(false) : query).multi().size();
    }

    private static double micros(long started, int count) {
        return (System.nanoTime() - started) / 1000.0 / count;
    }
}
