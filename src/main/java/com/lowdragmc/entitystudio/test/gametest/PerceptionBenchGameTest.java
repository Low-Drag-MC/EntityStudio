package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>What perception costs</b> (doc 50 §6) — reported, asserted only as far as "it measured what it says": fifty
 * watchers with the example's senses ({@link PerceptionExample#perception()}, its sight held to 20 / 25 / 60°;
 * hearing 16, damage) and a hundred pigs, at random over a field 96 blocks a side with walls across it, nothing moving.
 * Its own batch, so nothing else runs beside it.
 *
 * <ol>
 *   <li>the server's whole tick with every perception switched off — the bodies alone, for scale;</li>
 *   <li>sight with no budget: every pair in a cone looked at every tick — what the budget is there to stop;</li>
 *   <li>sight with the default budget: how many ticks until it has seen everything the unbudgeted look saw, and then
 *       what a tick pays for it;</li>
 *   <li>every pig making a noise every tick, on top: what hearing pays for a hundred noises a tick;</li>
 *   <li>sight switched off, nothing making a noise: what is left — sight's own share is the difference.</li>
 * </ol>
 *
 * <p>Perception's cost is its own tick as it times itself ({@link PerceptionSystem#averageTickNanos}), over the hundred
 * ticks of each phase: the difference of two whole server ticks is lost in their noise, a hundred microseconds either
 * way. Reporting a noise is outside that tick — the bench times its own loop doing it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PerceptionBenchGameTest {

    private static final String BATCH = "perception_bench";
    private static final int BASE = NavigationMazeGameTest.BASE;
    private static final int SIZE = 96;
    private static final int WATCHERS = 50;
    private static final int PIGS = 100;
    /** Ticks the server keeps its tick times for: what each phase is measured over. */
    private static final int MEASURED = 100;

    private PerceptionBenchGameTest() {}

    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void reportsFiftyWatchersAmongAHundredPigs(GameTestHelper helper) {
        SplittableRandom random = new SplittableRandom(0xBE_0101L);
        boolean[][] wall = field(helper, random);
        List<AIPerceptionComponent> watchers = new ArrayList<>();
        for (int i = 0; i < WATCHERS; i++) {
            watchers.add(watcher(helper, open(wall, random), random.nextFloat() * 360f));
        }
        List<Pig> pigs = new ArrayList<>();
        for (int i = 0; i < PIGS; i++) {
            int[] at = open(wall, random);
            Pig pig = helper.spawn(EntityType.PIG, new BlockPos(at[0], BASE + 1, at[1]));
            pig.setNoAi(true);
            pig.setSilent(true);
            pigs.add(pig);
        }
        // the server's whole tick with perception off; then perception's own, as it times itself
        long[] tick = new long[5];
        int[] heard = new int[1];
        int[] seen = new int[2];
        String[] sight = new String[2];
        long[] since = new long[2];
        boolean[] noisy = {false};
        long[] reporting = new long[1];
        helper.onEachTick(() -> {
            if (noisy[0]) {
                long start = System.nanoTime();
                for (Pig pig : pigs) {
                    PerceptionLibrary.reportNoiseEvent(helper.getLevel(), pig.position(), 1f, pig, 0f, "");
                }
                reporting[0] += System.nanoTime() - start;
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(helper.getLevel());
                    for (AIPerceptionComponent watcher : watchers) {
                        helper.assertTrue(system != null && system.listener(watcher) != null, "listening");
                    }
                })
                .thenExecute(() -> watchers.forEach(watcher -> watcher.setEnabled(false)))
                .thenIdle(MEASURED)
                .thenExecute(() -> {
                    tick[0] = averageTick(helper);
                    helper.assertTrue(system(helper).listeners().isEmpty(), "nobody listening");
                })
                // no budget: everything in a cone looked at the first tick, and every tick after
                .thenExecute(() -> {
                    // the most the config takes: more looks than there are pairs, and fifty milliseconds
                    traces().set(10_000);
                    budget().set(50_000);
                    watchers.forEach(watcher -> watcher.setEnabled(true));
                })
                .thenIdle(5)
                .thenExecute(() -> seen[0] = seenPairs(watchers))
                .thenIdle(MEASURED)
                .thenExecute(() -> {
                    tick[1] = system(helper).averageTickNanos();
                    sight[0] = describeSight(helper);
                    helper.assertTrue(
                            seen[0] > 0 && seenPairs(watchers) == seen[0],
                            "something seen, and the same throughout: " + seen[0] + ", " + seenPairs(watchers));
                })
                // the default budget, from nothing seen: until it has seen what the unbudgeted look did
                .thenExecute(() -> {
                    watchers.forEach(watcher -> watcher.setEnabled(false));
                    traces().set(traces().getDefault());
                    budget().set(budget().getDefault());
                    watchers.forEach(watcher -> watcher.setEnabled(true));
                    since[0] = helper.getLevel().getGameTime();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        seenPairs(watchers) == seen[0], "seeing again: " + seenPairs(watchers) + " of " + seen[0]))
                .thenExecute(() -> since[1] = helper.getLevel().getGameTime() - since[0])
                .thenIdle(MEASURED)
                .thenExecute(() -> {
                    tick[2] = system(helper).averageTickNanos();
                    sight[1] = describeSight(helper);
                    seen[1] = seenPairs(watchers);
                    helper.assertTrue(
                            seen[1] == seen[0], "the budget makes it later, not less: " + seen[1] + " of " + seen[0]);
                })
                // and a hundred noises a tick
                .thenExecute(() -> noisy[0] = true)
                .thenIdle(MEASURED)
                .thenExecute(() -> {
                    noisy[0] = false;
                    tick[3] = system(helper).averageTickNanos();
                    for (AIPerceptionComponent watcher : watchers) {
                        heard[0] += watcher.getKnownPerceivedActors(AISenses.HEARING)
                                .size();
                    }
                    helper.assertTrue(heard[0] > 0, "something heard");
                })
                // and without sight, quiet: what is left — aging, the listeners' eyes, the tick itself
                .thenExecute(() -> watchers.forEach(watcher -> watcher.setSenseEnabled(AISenses.SIGHT, false)))
                .thenIdle(MEASURED)
                .thenExecute(() -> {
                    tick[4] = system(helper).averageTickNanos();
                    helper.assertTrue(
                            describeSight(helper).contains(" 0 pairs"), "sight off: " + describeSight(helper));
                    EntityStudio.LOGGER.info(
                            "[es] perception bench: {} watchers (sight 20/25/60°, hearing 16, damage)"
                                    + " and {} pigs over a field {} a side with walls, the server's whole tick {} µs"
                                    + " with every perception off — perception's own tick: sight with no budget {} µs"
                                    + " ({} pairs seen; {}); with the default budget ({} traces, {} µs a tick)"
                                    + " everything seen {} tick(s) after switching on, then {} µs ({}); every pig"
                                    + " making a noise every tick on top {} µs, and {} µs a tick reporting the {}"
                                    + " noises ({} bodies heard); sight off and quiet {} µs",
                            WATCHERS,
                            PIGS,
                            SIZE,
                            format(tick[0] / 1000.0),
                            format(tick[1] / 1000.0),
                            seen[0],
                            sight[0],
                            traces().getDefault(),
                            budget().getDefault(),
                            since[1],
                            format(tick[2] / 1000.0),
                            sight[1],
                            format(tick[3] / 1000.0),
                            format(reporting[0] / (double) MEASURED / 1000.0),
                            PIGS,
                            heard[0],
                            format(tick[4] / 1000.0));
                })
                .thenSucceed();
    }

    @AfterBatch(batch = BATCH)
    public static void restoreBudget(ServerLevel level) {
        traces().set(traces().getDefault());
        budget().set(budget().getDefault());
    }

    @SuppressWarnings("unchecked")
    private static ModConfigSpec.IntValue traces() {
        return (ModConfigSpec.IntValue) ESServerConfig.SPEC.getValues().get("perception.sightTracesPerTick");
    }

    @SuppressWarnings("unchecked")
    private static ModConfigSpec.IntValue budget() {
        return (ModConfigSpec.IntValue) ESServerConfig.SPEC.getValues().get("perception.sightBudgetMicros");
    }

    /** A watcher at column {@code at}, looking {@code yaw}: the example's perception alone. */
    private static AIPerceptionComponent watcher(GameTestHelper helper, int[] at, float yaw) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(at[0], BASE + 1, at[1]));
        Vec3 where = helper.absoluteVec(new Vec3(at[0] + 0.5, BASE + 1, at[1] + 0.5));
        body.moveTo(where.x, where.y, where.z, yaw, 0f);
        body.setYHeadRot(yaw);
        body.yHeadRotO = yaw;
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Watcher");
            // the example's senses, its sight held to the 20 / 25 it had when this was measured (doc 50 §6.8): its 200
            // reaches every pig on the field from everywhere — another bench
            AIPerceptionComponent senses = PerceptionExample.perception();
            for (AISenseConfig config : senses.senseConfigs()) {
                if (config instanceof SightSenseConfig sight) {
                    sight.sightRadius = 20f;
                    sight.loseSightRadius = 25f;
                }
            }
            root.addComponent(senses);
            return root;
        });
        AIPerceptionComponent perception = ESEntityRuntime.find(body, AIPerceptionComponent.class);
        helper.assertTrue(perception != null, "the watcher's tree built");
        return perception;
    }

    /** Every watcher's bodies currently seen, added up. */
    private static int seenPairs(List<AIPerceptionComponent> watchers) {
        int pairs = 0;
        for (AIPerceptionComponent watcher : watchers) {
            pairs += watcher.getCurrentlyPerceivedActors(AISenses.SIGHT).size();
        }
        return pairs;
    }

    private static String describeSight(GameTestHelper helper) {
        AISense sight = system(helper).existingSense(AISenses.SIGHT);
        return sight == null ? "no sight" : sight.describe();
    }

    private static PerceptionSystem system(GameTestHelper helper) {
        return PerceptionSystem.of(helper.getLevel());
    }

    /**
     * A floor {@link #SIZE} a side, clear above, and thirty walls three high, 6 to 20 blocks long, across it at random:
     * where a wall is.
     */
    private static boolean[][] field(GameTestHelper helper, SplittableRandom random) {
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                for (int y = 1; y < 16; y++) {
                    place(helper, x, y, z, (y <= BASE ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                }
            }
        }
        boolean[][] wall = new boolean[SIZE][SIZE];
        for (int i = 0; i < 30; i++) {
            boolean alongX = random.nextBoolean();
            int x = 4 + random.nextInt(SIZE - 8);
            int z = 4 + random.nextInt(SIZE - 8);
            int length = 6 + random.nextInt(15);
            for (int k = 0; k < length; k++) {
                int cx = alongX ? x + k : x;
                int cz = alongX ? z : z + k;
                if (cx < SIZE && cz < SIZE) {
                    wall[cx][cz] = true;
                    for (int y = BASE + 1; y <= BASE + 3; y++) {
                        place(helper, cx, y, cz, Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }
        return wall;
    }

    /** A column with no wall in it, at random, two blocks from the field's edge at least. */
    private static int[] open(boolean[][] wall, SplittableRandom random) {
        while (true) {
            int x = 2 + random.nextInt(SIZE - 4);
            int z = 2 + random.nextInt(SIZE - 4);
            if (!wall[x][z]) {
                return new int[] {x, z};
            }
        }
    }

    private static void place(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.getLevel()
                .setBlock(
                        helper.absolutePos(new BlockPos(x, y, z)),
                        state,
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** The server's last hundred ticks, on average, in nanoseconds. */
    private static long averageTick(GameTestHelper helper) {
        long[] times = helper.getLevel().getServer().getTickTimesNanos();
        long sum = 0;
        for (long each : times) {
            sum += each;
        }
        return sum / times.length;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
