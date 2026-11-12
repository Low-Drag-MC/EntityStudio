package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavPathfindingMode;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavRegionBuilder;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.navigation.NavWorkers;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.test.gametest.NavigationMazeGameTest.Mazer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What navigation costs in a maze</b> — reported, not asserted beyond "it measured what it says" (doc 50 §5.7, the
 * user: 「我希望有bench」). Each its own batch, so nothing else runs beside it:
 * <ul>
 *   <li>a search through mazes a block wide of growing size, with the default node budget and without one;</li>
 *   <li>a goal nobody can reach — the worst a search does — at three budgets;</li>
 *   <li>open ground, near and far;</li>
 *   <li>many searches at once on the workers;</li>
 *   <li>a block changed: until its section is built again and published;</li>
 *   <li>bodies following paths: what the server's tick pays for them, against the same bodies standing;</li>
 *   <li>the region graph: a goal walled in with and without it, what asking it first adds, grouping cells.</li>
 * </ul>
 *
 * <p>⚠️ What the level's navigation keeps is the level's, whosever: its percentiles are of the latest
 * {@link NavigationSystem#TIMINGS} builds and queries, and its sections are everything any invoker built. A number
 * here is this bench's own only where it says so — percentiles of a round that asked that many, and sections over
 * the bench's own ground (maze review T4).
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationMazeBenchGameTest {

    private static final String FOLLOWING_BATCH = "navigation_bench_following";
    private static final int BASE = NavigationMazeGameTest.BASE;
    private static final NavQueryFilter UNLIMITED =
            NavQueryFilter.defaults().toBuilder().maxSearchNodes(1 << 20).build();
    /** Runs before each timing: enough for the JIT to have compiled the search before the first maze is timed. */
    private static final int WARM = 200;

    private NavigationMazeBenchGameTest() {}

    /** A search through mazes a block wide, 33, 65 and 127 blocks a side; corner to corner; the default budget, and none. */
    @GameTest(template = "nav_maze", batch = "navigation_bench_maze", timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatAMazeCostsToSearch(GameTestHelper helper) {
        int[] sizes = {16, 32, 63};
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavMaze[] maze = new NavMaze[1];
        helper.startSequence()
                .thenExecute(
                        () -> maze[0] = buildAndCover(helper, NavMaze.generate(sizes[0], 1, 0xBE_0001L, 0.2, false)))
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> report(helper, maze[0]))
                .thenExecute(
                        () -> maze[0] = buildAndCover(helper, NavMaze.generate(sizes[1], 1, 0xBE_0002L, 0.2, false)))
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> report(helper, maze[0]))
                .thenExecute(
                        () -> maze[0] = buildAndCover(helper, NavMaze.generate(sizes[2], 1, 0xBE_0003L, 0.2, false)))
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> {
                    report(helper, maze[0]);
                    BlockPos origin = helper.absolutePos(BlockPos.ZERO);
                    EntityStudio.LOGGER.info(
                            "[es] nav bench maze: the navigation over the 127 maze — {}",
                            navigationOver(
                                    system,
                                    origin.getX(),
                                    origin.getZ(),
                                    origin.getX() + maze[0].size - 1,
                                    origin.getZ() + maze[0].size - 1));
                })
                .thenSucceed();
    }

    private static void report(GameTestHelper helper, NavMaze maze) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        int[] from = maze.room(0, 0);
        int[] to = maze.room(maze.rooms - 1, maze.rooms - 1);
        int shortest = maze.distance(from[0], from[1], to[0], to[1]);
        NavPathQuery query = query(helper, from, to);
        for (NavQueryFilter filter : new NavQueryFilter[] {NavQueryFilter.defaults(), UNLIMITED}) {
            NavPathQuery asked = query.withFilter(filter);
            Timed timed = time(system, asked, WARM, 100);
            NavPath path = timed.result.path();
            helper.assertTrue(path != null, "a path, whole or partial");
            EntityStudio.LOGGER.info(
                    "[es] nav bench maze: {}×{} a block wide, shortest way {} blocks, budget {} — {}:"
                            + " {} µs, {} nodes expanded ({} k nodes/s), path {} blocks",
                    maze.size,
                    maze.size,
                    shortest,
                    filter.maxSearchNodes(),
                    timed.result.status(),
                    format(timed.nanos / 1000.0),
                    path.explored(),
                    format(path.explored() / (timed.nanos / 1.0E9) / 1000),
                    format(path.length()));
        }
    }

    /** A goal on a pillar nobody can climb, in a field 127 blocks a side: every node within reach tried, at three budgets. */
    @GameTest(template = "nav_maze", batch = "navigation_bench_unreachable", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatAGoalOutOfReachCosts(GameTestHelper helper) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenExecute(() -> {
                    field(helper, 127);
                    for (int y = BASE + 1; y <= BASE + 6; y++) {
                        place(helper, 120, y, 120, Blocks.STONE.defaultBlockState());
                    }
                    NavigationMazeGameTest.cover(helper, 127);
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> {
                    NavPathQuery query = query(helper, new int[] {4, 4}, new int[] {120, 120})
                            .withRequireNavigableEndLocation(false);
                    for (int budget : new int[] {4096, 16384, 65536}) {
                        NavPathQuery asked = query.withFilter(NavQueryFilter.defaults().toBuilder()
                                .maxSearchNodes(budget)
                                .build());
                        Timed timed = time(system, asked, 5, 20);
                        NavPath path = timed.result.path();
                        EntityStudio.LOGGER.info(
                                "[es] nav bench maze: a goal out of reach in a 127 field, budget {} —"
                                        + " {}: {} µs, {} nodes expanded",
                                budget,
                                timed.result.status(),
                                format(timed.nanos / 1000.0),
                                path == null ? 0 : path.explored());
                    }
                    // and across the open field to somewhere it can go, near and far
                    for (int far : new int[] {30, 60, 110}) {
                        Timed timed = time(
                                system, query(helper, new int[] {4, 4}, new int[] {4 + far, 4 + far / 3}), WARM, 100);
                        NavPath path = timed.result.path();
                        helper.assertTrue(path != null, "a way across the open field: " + timed.result.status());
                        EntityStudio.LOGGER.info(
                                "[es] nav bench maze: open ground, {} blocks — {}: {} µs, {} nodes"
                                        + " expanded, {} points",
                                format(path.length()),
                                timed.result.status(),
                                format(timed.nanos / 1000.0),
                                path.explored(),
                                path.size());
                    }
                })
                .thenSucceed();
    }

    /**
     * <b>What the region graph saves, and what it costs</b> (doc 50 §5.12): a goal walled in at the far corner of a
     * field 127 a side, asked with and without the graph — a search that takes no partial path, one that takes one, and
     * {@code TestPath} regular and hierarchical; a goal across the open field the same way, for what asking the graph
     * first adds where it cannot say no; the first question after the ground is built, which works out the edges between
     * sections; and grouping a section's cells, which every build now does.
     */
    @GameTest(template = "nav_maze", batch = REGIONS_BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatTheRegionGraphSaves(GameTestHelper helper) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        long[] cold = new long[1];
        helper.startSequence()
                .thenExecute(() -> {
                    field(helper, 127);
                    // walls three high round x, z 110..122; and round x 8..18, z 100..110, asked about only once the
                    // rest has been: its sections' edges worked out by code already compiled
                    for (int y = BASE + 1; y <= BASE + 3; y++) {
                        for (int i = 110; i <= 122; i++) {
                            place(helper, i, y, 110, Blocks.STONE.defaultBlockState());
                            place(helper, i, y, 122, Blocks.STONE.defaultBlockState());
                            place(helper, 110, y, i, Blocks.STONE.defaultBlockState());
                            place(helper, 122, y, i, Blocks.STONE.defaultBlockState());
                        }
                        for (int i = 0; i <= 10; i++) {
                            place(helper, 8 + i, y, 100, Blocks.STONE.defaultBlockState());
                            place(helper, 8 + i, y, 110, Blocks.STONE.defaultBlockState());
                            place(helper, 8, y, 100 + i, Blocks.STONE.defaultBlockState());
                            place(helper, 18, y, 100 + i, Blocks.STONE.defaultBlockState());
                        }
                    }
                    NavigationMazeGameTest.cover(helper, 127);
                })
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> {
                    NavPathQuery walledIn = query(helper, new int[] {4, 4}, new int[] {116, 116});
                    long begin = System.nanoTime();
                    NavPathfinder.TestResult first =
                            system.testPath(walledIn.withAllowPartialPaths(false), NavPathfindingMode.REGULAR);
                    cold[0] = System.nanoTime() - begin;
                    helper.assertTrue(!first.exists() && first.visited() == 0, "walled in, said at once: " + first);
                    EntityStudio.LOGGER.info(
                            "[es] nav bench regions: the first question after the field was built,"
                                    + " the edges between its sections worked out as it went, the code not compiled yet — {} µs",
                            format(cold[0] / 1000.0));
                    for (boolean graph : new boolean[] {true, false}) {
                        regionGraph().set(graph);
                        String with = graph ? "with the region graph" : "cell by cell";
                        Timed whole = time(system, walledIn.withAllowPartialPaths(false), 20, 50);
                        Timed partial = time(system, walledIn, 5, 20);
                        Timed open = time(
                                system,
                                query(helper, new int[] {4, 4}, new int[] {100, 40})
                                        .withAllowPartialPaths(false),
                                20,
                                50);
                        EntityStudio.LOGGER.info(
                                "[es] nav bench regions: {} — a goal walled in 160 blocks off, no"
                                        + " partial path: {} µs ({}); taking a partial path: {} µs ({} nodes); across"
                                        + " open ground 104 blocks, no partial path: {} µs ({})",
                                with,
                                format(whole.nanos / 1000.0),
                                whole.result.status(),
                                format(partial.nanos / 1000.0),
                                partial.result.path() == null
                                        ? 0
                                        : partial.result.path().explored(),
                                format(open.nanos / 1000.0),
                                open.result.status());
                        helper.assertTrue(
                                whole.result.status() == NavPathfinder.Status.FAIL
                                        && open.result.status() == NavPathfinder.Status.SUCCESS,
                                with + ": the same answers");
                    }
                    regionGraph().set(true);
                    // the other room: its sections and the ground round it never asked about, the code warm
                    NavPathQuery other = query(helper, new int[] {30, 104}, new int[] {13, 105})
                            .withAllowPartialPaths(false);
                    long otherBegin = System.nanoTime();
                    NavPathfinder.TestResult otherFirst = system.testPath(other, NavPathfindingMode.REGULAR);
                    long otherCold = System.nanoTime() - otherBegin;
                    long warmBegin = System.nanoTime();
                    for (int i = 0; i < 50; i++) {
                        system.testPath(other, NavPathfindingMode.REGULAR);
                    }
                    helper.assertTrue(
                            !otherFirst.exists() && otherFirst.visited() == 0,
                            "the other room, said at once: " + otherFirst);
                    EntityStudio.LOGGER.info(
                            "[es] nav bench regions: the first question into another room, the code"
                                    + " compiled, its sections' edges not yet worked out — {} µs; asked again, {} µs",
                            format(otherCold / 1000.0),
                            format((System.nanoTime() - warmBegin) / 50 / 1000.0));
                    for (NavPathfindingMode mode : NavPathfindingMode.values()) {
                        for (int[] goal : new int[][] {{116, 116}, {100, 40}}) {
                            NavPathQuery asked = query(helper, new int[] {4, 4}, goal);
                            for (int i = 0; i < 20; i++) {
                                system.testPath(asked, mode);
                            }
                            NavPathfinder.TestResult result = null;
                            long start = System.nanoTime();
                            for (int i = 0; i < 50; i++) {
                                result = system.testPath(asked, mode);
                            }
                            EntityStudio.LOGGER.info(
                                    "[es] nav bench regions: TestPath {} to ({}, {}) — {}: {} µs, {}"
                                            + " nodes visited",
                                    mode,
                                    goal[0],
                                    goal[1],
                                    result.exists(),
                                    format((System.nanoTime() - start) / 50 / 1000.0),
                                    result.visited());
                        }
                    }
                    // grouping cells into regions, on top of building the cells: every section over the field
                    BlockPos origin = helper.absolutePos(BlockPos.ZERO);
                    List<NavSection> ground = new ArrayList<>();
                    system.forEachSection(section -> {
                        int sx = NavSection.keyX(section.key());
                        int sz = NavSection.keyZ(section.key());
                        if (!section.isEmpty()
                                && sx >= origin.getX() >> 4
                                && sx <= origin.getX() + 126 >> 4
                                && sz >= origin.getZ() >> 4
                                && sz <= origin.getZ() + 126 >> 4) {
                            ground.add(section);
                        }
                    });
                    NavRegionBuilder builder = new NavRegionBuilder();
                    for (int i = 0; i < 20; i++) {
                        ground.forEach(builder::build);
                    }
                    long start = System.nanoTime();
                    int regions = 0;
                    int cells = 0;
                    for (int i = 0; i < 20; i++) {
                        for (NavSection section : ground) {
                            regions += builder.build(section).count();
                            cells += section.size();
                        }
                    }
                    long each = (System.nanoTime() - start) / Math.max(1, 20 * ground.size());
                    EntityStudio.LOGGER.info(
                            "[es] nav bench regions: grouping a section's cells — {} sections with"
                                    + " cells, {} cells and {} regions a section on average: {} µs a section",
                            ground.size(),
                            cells / Math.max(1, 20 * ground.size()),
                            format(regions / (double) Math.max(1, 20 * ground.size())),
                            format(each / 1000.0));
                })
                .thenSucceed();
    }

    private static final String REGIONS_BATCH = "navigation_bench_regions";

    @SuppressWarnings("unchecked")
    private static ModConfigSpec.BooleanValue regionGraph() {
        return (ModConfigSpec.BooleanValue) ESServerConfig.SPEC.getValues().get("navigation.useRegionGraph");
    }

    @AfterBatch(batch = REGIONS_BATCH)
    public static void restoreRegionGraph(ServerLevel level) {
        regionGraph().set(true);
    }

    /**
     * Many searches at once in a maze 127 a side, between random rooms, on the workers: how long until all are
     * answered; and, for a round that asked as many as the level's stats keep, each search's own time on its worker —
     * then the same round again with the region graph turned off, what its corridor (doc 50 §5.12 G4c-2) does to them;
     * then other rooms as many, with the edges between the sections the rounds before went through worked out.
     */
    @GameTest(template = "nav_maze", batch = CONCURRENT_BATCH, timeoutTicks = 6000)
    @PrefixGameTestTemplate(false)
    public static void reportsManySearchesAtOnce(GameTestHelper helper) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavMaze[] maze = new NavMaze[1];
        int[] asked = new int[1];
        int[] answered = new int[2];
        int[] round = {0};
        long[] askedAt = new long[3];
        int[] counts = {32, 128, NavigationSystem.TIMINGS};
        helper.startSequence()
                .thenExecute(() -> maze[0] = buildAndCover(helper, NavMaze.generate(63, 1, 0xBE_0004L, 0.3, false)))
                // ⚠️ the coarser levels too: made on the same workers after the sections, and a search missing them is
                // another search (review G4c-3)
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "building"))
                .thenExecute(() -> ask(helper, system, maze[0], counts[0], counts[0], asked, answered, askedAt))
                .thenWaitUntil(() -> helper.assertTrue(answered[0] == asked[0], "answering " + answered[0]))
                .thenExecute(() -> reportRound(helper, system, counts[round[0]++], answered, askedAt, ""))
                .thenExecute(() -> ask(helper, system, maze[0], counts[1], counts[1], asked, answered, askedAt))
                .thenWaitUntil(() -> helper.assertTrue(answered[0] == asked[0], "answering " + answered[0]))
                .thenExecute(() -> reportRound(helper, system, counts[round[0]++], answered, askedAt, ""))
                .thenExecute(() -> ask(helper, system, maze[0], counts[2], counts[2], asked, answered, askedAt))
                .thenWaitUntil(() -> helper.assertTrue(answered[0] == asked[0], "answering " + answered[0]))
                .thenExecute(() -> reportRound(
                        helper,
                        system,
                        counts[2],
                        answered,
                        askedAt,
                        " with the region graph, the 160 before having worked out some of its edges"))
                // the very same searches — the rooms come of the seed — cell by cell
                .thenExecute(() -> {
                    regionGraph().set(false);
                    ask(helper, system, maze[0], counts[2], counts[2], asked, answered, askedAt);
                })
                .thenWaitUntil(() -> helper.assertTrue(answered[0] == asked[0], "answering " + answered[0]))
                .thenExecute(() -> {
                    regionGraph().set(true);
                    reportRound(helper, system, counts[2], answered, askedAt, " without the region graph");
                })
                // and with it once more, between other rooms: the rounds before worked out the edges between the
                // sections they went through as they went, which a level does once — what the graph costs a search
                // after that, not the same searches' second time
                .thenExecute(() -> ask(helper, system, maze[0], counts[2], counts[2] + 1, asked, answered, askedAt))
                .thenWaitUntil(() -> helper.assertTrue(answered[0] == asked[0], "answering " + answered[0]))
                .thenExecute(() -> reportRound(
                        helper,
                        system,
                        counts[2],
                        answered,
                        askedAt,
                        " with the region graph, other rooms, its edges worked out"))
                .thenSucceed();
    }

    private static final String CONCURRENT_BATCH = "navigation_bench_concurrent";

    @AfterBatch(batch = CONCURRENT_BATCH)
    public static void restoreRegionGraphAfterConcurrent(ServerLevel level) {
        regionGraph().set(true);
    }

    private static void ask(
            GameTestHelper helper,
            NavigationSystem system,
            NavMaze maze,
            int count,
            long seed,
            int[] asked,
            int[] answered,
            long[] askedAt) {
        SplittableRandom random = new SplittableRandom(seed);
        asked[0] = count;
        answered[0] = 0;
        answered[1] = 0;
        askedAt[0] = System.nanoTime();
        askedAt[1] = helper.getLevel().getServer().getTickCount();
        askedAt[2] = system.stats().queries();
        for (int i = 0; i < count; i++) {
            int[] from = maze.room(random.nextInt(maze.rooms), random.nextInt(maze.rooms));
            int[] to = maze.room(random.nextInt(maze.rooms), random.nextInt(maze.rooms));
            system.findPathAsync(query(helper, from, to), (id, result) -> {
                answered[0]++;
                answered[1] += result.status() == NavPathfinder.Status.SUCCESS ? 1 : 0;
            });
        }
    }

    private static void reportRound(
            GameTestHelper helper, NavigationSystem system, int count, int[] answered, long[] askedAt, String how) {
        NavigationSystem.Stats stats = system.stats();
        long since = stats.queries() - askedAt[2];
        helper.assertTrue(since == count, "nothing but this round's searches answered meanwhile: " + since);
        // the stats' percentiles are of the latest TIMINGS queries the level answered: this round's alone only when it
        // asked that many
        String each = count < NavigationSystem.TIMINGS
                ? ""
                : String.format(
                        Locale.ROOT,
                        "; one search p50 %d µs," + " p99 %d µs on its worker",
                        stats.queryP50Nanos() / 1000,
                        stats.queryP99Nanos() / 1000);
        EntityStudio.LOGGER.info(
                "[es] nav bench maze: {} searches at once in a 127 maze{}, {} worker(s) — {} found the"
                        + " whole way (the rest partial: the default budget); all answered {} tick(s) after asking, {}"
                        + " ms on the clock{}",
                count,
                how,
                NavWorkers.threads(),
                answered[1],
                helper.getLevel().getServer().getTickCount() - askedAt[1],
                (System.nanoTime() - askedAt[0]) / 1_000_000,
                each);
    }

    /**
     * A block changed in a built section: ticks until the section is built again and published; and forty bodies
     * following paths across a maze — what a server tick pays for them, against the same bodies standing still.
     */
    @GameTest(template = "nav_maze", batch = FOLLOWING_BATCH, timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatFollowingCosts(GameTestHelper helper) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavMaze maze = buildAndCover(helper, NavMaze.generate(40, 2, 0xBE_0005L, 0.6, false));
        SplittableRandom random = new SplittableRandom(5);
        // untracked: nothing of the test's own runs for them each tick, so the difference is theirs
        List<Mazer> walkers = new ArrayList<>();
        List<int[]> goals = new ArrayList<>();
        long[] changed = new long[2];
        long[] standing = new long[1];
        int[] released = {0};
        while (walkers.size() < 40) {
            int[] from = maze.room(random.nextInt(40), random.nextInt(40));
            int[] to = maze.room(random.nextInt(40), random.nextInt(40));
            if (maze.distance(from[0], from[1], to[0], to[1]) < 60) {
                continue;
            }
            walkers.add(Mazer.untracked(helper, maze, from));
            goals.add(to);
        }
        helper.startSequence()
                .thenWaitUntil(() -> walkers.forEach(Mazer::ready))
                .thenExecute(() -> {
                    // a block changed: until the section it is in is published again
                    int[] room = maze.room(5, 5);
                    BlockPos at = helper.absolutePos(new BlockPos(room[0], BASE + 1, room[1]));
                    NavSection before = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
                    changed[0] = before == null ? -1 : before.version();
                    changed[1] = helper.getLevel().getGameTime();
                    helper.setBlock(new BlockPos(room[0], BASE + 1, room[1]), Blocks.OAK_SLAB);
                })
                .thenWaitUntil(() -> {
                    int[] room = maze.room(5, 5);
                    BlockPos at = helper.absolutePos(new BlockPos(room[0], BASE + 1, room[1]));
                    NavSection now = system.section(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
                    helper.assertTrue(now != null && now.version() != changed[0], "rebuilding");
                })
                .thenExecute(() -> EntityStudio.LOGGER.info(
                        "[es] nav bench maze: a slab put down in a built section —"
                                + " published again {} tick(s) later",
                        helper.getLevel().getGameTime() - changed[1]))
                .thenIdle(100)
                .thenExecute(() -> standing[0] = averageTick(helper))
                // ⚠️ four at a time, each four once the four before have their paths: this server runs its ticks back
                // to back, never waiting, and a move's second of waiting for its path (Unreal's WaitingTimeout) is
                // twenty of them — on a machine with two workers, gone before forty searches are answered (maze
                // review T5)
                .thenWaitUntil(() -> {
                    if (released[0] < walkers.size() && answered(walkers, released[0])) {
                        for (int k = released[0]; k < Math.min(released[0] + 4, walkers.size()); k++) {
                            walkers.get(k).go(goals.get(k));
                        }
                        released[0] = Math.min(released[0] + 4, walkers.size());
                    }
                    helper.assertTrue(
                            released[0] == walkers.size() && answered(walkers, released[0]),
                            "setting off: " + released[0]);
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    long walking = averageTick(helper);
                    int moving = 0;
                    StringBuilder rest = new StringBuilder();
                    for (Mazer walker : walkers) {
                        if (walker.following.status() == PathFollowingStatus.MOVING) {
                            moving++;
                        } else {
                            rest.append(walker.following.status())
                                    .append(walker.ended() ? " " + walker.results.getLast() : "")
                                    .append(" at ")
                                    .append(walker.where())
                                    .append("; ");
                        }
                    }
                    helper.assertTrue(
                            moving >= 30,
                            "most still on their way while measured: " + moving + " — the" + " others: " + rest);
                    EntityStudio.LOGGER.info(
                            "[es] nav bench maze: {} bodies — the server's tick {} µs with them"
                                    + " standing, {} µs with {} following paths: {} µs a body following",
                            walkers.size(),
                            format(standing[0] / 1000.0),
                            format(walking / 1000.0),
                            moving,
                            format((walking - standing[0]) / 1000.0 / Math.max(1, moving)));
                    walkers.forEach(walker -> walker.body.discard());
                })
                .thenSucceed();
    }

    /** Whether the four set off last before {@code released} have their paths — or have ended without. */
    private static boolean answered(List<Mazer> walkers, int released) {
        for (int k = Math.max(0, released - 4); k < released; k++) {
            if (walkers.get(k).following.status() == PathFollowingStatus.WAITING) {
                return false;
            }
        }
        return true;
    }

    @AfterBatch(batch = FOLLOWING_BATCH)
    public static void discardWalkers(ServerLevel level) {
        Mazer.discardAll();
    }

    // ---- many bodies chasing one (doc 50 §4.12 G5) ----

    private static final String CHASE_MAZE_BATCH = "navigation_bench_chase_maze";
    private static final String CHASE_FIELD_BATCH = "navigation_bench_chase_field";
    private static final String CHASE_CROWD_BATCH = "navigation_bench_chase_crowd";
    /** The leader's pace, blocks a second: a little faster than the chasers' 4.317, so they stay behind it. */
    private static final double LEADER_SPEED = 4.5;
    /** How near a chaser has to come for its move to end; one is told to chase again once it is a block past that. */
    private static final float CHASE_ACCEPT = 2f;
    /** Ticks the chase runs before it is measured. */
    private static final int CHASE_WARM = 100;
    /** Ticks it is measured over: the hundred the server keeps its tick times for. */
    private static final int CHASE_MEASURED = 100;

    @GameTest(template = "nav_maze", batch = CHASE_MAZE_BATCH, timeoutTicks = 3000)
    @PrefixGameTestTemplate(false)
    public static void reportsFiftyBodiesChasingOneThroughAMaze(GameTestHelper helper) {
        chase(helper, NavMaze.generate(31, 3, 0xBE_0006L, 0.3, false), 50, "a maze of rooms three wide");
    }

    @GameTest(template = "nav_maze", batch = CHASE_FIELD_BATCH, timeoutTicks = 3000)
    @PrefixGameTestTemplate(false)
    public static void reportsFiftyBodiesChasingOneOverAField(GameTestHelper helper) {
        chase(helper, fieldWithWalls(0xBE_0007L), 50, "a field with walls across it");
    }

    @GameTest(template = "nav_maze", batch = CHASE_CROWD_BATCH, timeoutTicks = 3000)
    @PrefixGameTestTemplate(false)
    public static void reportsAHundredBodiesChasingOneOverAField(GameTestHelper helper) {
        chase(helper, fieldWithWalls(0xBE_0007L), 100, "a field with walls across it");
    }

    @AfterBatch(batch = CHASE_MAZE_BATCH)
    public static void discardMazeChasers(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = CHASE_FIELD_BATCH)
    public static void discardFieldChasers(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = CHASE_CROWD_BATCH)
    public static void discardCrowd(ServerLevel level) {
        Mazer.discardAll();
    }

    /**
     * <b>{@code count} bodies chasing one</b> — the way out of doc 50 §4.12's G5: a leader walks from room to room the
     * shortest way at {@link #LEADER_SPEED}, and each body is told to move to it, and told again whenever its move has
     * ended farther than a block past {@link #CHASE_ACCEPT} — a behaviour that keeps chasing. Each body's path following
     * looks again every half second and finds a new path once the leader has gone a block from where its last was
     * asked for to. Reported: what the server's tick pays for the chase, against the same bodies standing; how many
     * searches a second of game time they ask, what one costs on its worker and the workers' time that comes to; and
     * where the chasers are at the end.
     *
     * <p>⚠️ The GameTest server runs its ticks back to back, so a second of game time is far less than a second on the
     * clock: the workers have less time to answer in than they would on a server keeping time, and a chaser waits more
     * ticks for a path than it would there. The tick's own time is the server thread's, the test's own loop over the
     * chasers in it (a status read each).
     */
    private static void chase(GameTestHelper helper, NavMaze maze, int count, String where) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        NavMaze built = buildAndCover(helper, maze);
        SplittableRandom random = new SplittableRandom(count);
        int[] start = openRoom(built, random, null, 0);
        Leader leader = new Leader(helper, built, helper.spawn(EntityType.MARKER, BlockPos.ZERO), start, random);
        List<Mazer> chasers = new ArrayList<>();
        while (chasers.size() < count) {
            chasers.add(Mazer.untracked(helper, built, openRoom(built, random, start, 30)));
        }
        boolean[] on = {false};
        int[] told = {0};
        long[] standing = new long[1];
        long[] before = new long[2];
        helper.onEachTick(() -> {
            if (!on[0]) {
                return;
            }
            leader.step();
            for (Mazer chaser : chasers) {
                if (chaser.following.status() == PathFollowingStatus.IDLE
                        && chaser.body.position().distanceTo(leader.marker.position()) > CHASE_ACCEPT + 1) {
                    chaser.ai.moveToActor(leader.marker, CHASE_ACCEPT);
                    told[0]++;
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> chasers.forEach(Mazer::ready))
                .thenIdle(100)
                .thenExecute(() -> standing[0] = averageTick(helper))
                .thenExecute(() -> on[0] = true)
                .thenIdle(CHASE_WARM)
                .thenExecute(() -> {
                    before[0] = system.stats().queries();
                    before[1] = told[0];
                })
                .thenIdle(CHASE_MEASURED)
                .thenExecute(() -> {
                    long chasing = averageTick(helper);
                    NavigationSystem.Stats stats = system.stats();
                    long searches = stats.queries() - before[0];
                    double seconds = CHASE_MEASURED / 20.0;
                    int moving = 0;
                    int waiting = 0;
                    double[] behind = new double[chasers.size()];
                    for (int i = 0; i < chasers.size(); i++) {
                        Mazer chaser = chasers.get(i);
                        PathFollowingStatus status = chaser.following.status();
                        moving += status == PathFollowingStatus.MOVING ? 1 : 0;
                        waiting += status == PathFollowingStatus.WAITING ? 1 : 0;
                        behind[i] = chaser.body.position().distanceTo(leader.marker.position());
                    }
                    Arrays.sort(behind);
                    double perSecond = searches / seconds;
                    EntityStudio.LOGGER.info(
                            "[es] nav bench chase: {} bodies chasing one through {} at {} b/s — the"
                                    + " server's tick {} µs with them standing, {} µs chasing: {} µs a body; {} searches"
                                    + " in {} s of game time ({} a second, {} told to chase again), one p50 {} µs, p99 {}"
                                    + " µs on its worker ⇒ {}–{} ms of the workers' time a second ({} worker(s)), {}"
                                    + " still waiting; at the end {} moving, {} waiting for a path, the median {}"
                                    + " blocks from the leader, the farthest {}",
                            count,
                            where,
                            LEADER_SPEED,
                            format(standing[0] / 1000.0),
                            format(chasing / 1000.0),
                            format((chasing - standing[0]) / 1000.0 / count),
                            searches,
                            format(seconds),
                            format(perSecond),
                            told[0] - before[1],
                            stats.queryP50Nanos() / 1000,
                            stats.queryP99Nanos() / 1000,
                            format(perSecond * stats.queryP50Nanos() / 1e6),
                            format(perSecond * stats.queryP99Nanos() / 1e6),
                            NavWorkers.threads(),
                            stats.pendingQueries(),
                            moving,
                            waiting,
                            format(behind[behind.length / 2]),
                            format(behind[behind.length - 1]));
                    helper.assertTrue(searches > 0, "the chasers searched");
                    helper.assertTrue(
                            moving + waiting >= count / 2,
                            "most still chasing: " + moving + " moving, " + waiting + " waiting");
                    on[0] = false;
                    chasers.forEach(chaser -> chaser.body.discard());
                    leader.marker.discard();
                })
                .thenSucceed();
    }

    /**
     * A room's middle column that is open, at random — and, given {@code awayFrom}, at least {@code apart} blocks'
     * walk from it.
     */
    private static int[] openRoom(NavMaze maze, SplittableRandom random, @Nullable int[] awayFrom, int apart) {
        while (true) {
            int[] room = maze.room(random.nextInt(maze.rooms), random.nextInt(maze.rooms));
            if (maze.isOpen(room[0], room[1])
                    && (awayFrom == null || maze.distance(awayFrom[0], awayFrom[1], room[0], room[1]) >= apart)) {
                return room;
            }
        }
    }

    /**
     * An open field as wide as the maze of 31 rooms three wide, with thirty straight walls 6 to 20 blocks long across
     * it at random — open ground with something to go round, the way most bodies chase a player.
     */
    private static NavMaze fieldWithWalls(long seed) {
        NavMaze field = NavMaze.field(31, 3);
        SplittableRandom random = new SplittableRandom(seed);
        for (int i = 0; i < 30; i++) {
            boolean alongX = random.nextBoolean();
            int x = 4 + random.nextInt(field.size - 8);
            int z = 4 + random.nextInt(field.size - 8);
            int length = 6 + random.nextInt(15);
            for (int k = 0; k < length; k++) {
                int cx = alongX ? x + k : x;
                int cz = alongX ? z : z + k;
                if (cx < field.size - 1 && cz < field.size - 1) {
                    field.close(cx, cz);
                }
            }
        }
        return field;
    }

    /** The one chased: a marker walking from room to room the shortest way, a column at a time, at {@link #LEADER_SPEED}. */
    private static final class Leader {
        private final GameTestHelper helper;
        private final NavMaze maze;
        final Marker marker;
        private final SplittableRandom random;
        private final List<int[]> route = new ArrayList<>();
        private int next;
        /** Where it is, in the maze's columns: a column's middle is its number and a half. */
        private double x;

        private double z;

        Leader(GameTestHelper helper, NavMaze maze, Marker marker, int[] start, SplittableRandom random) {
            this.helper = helper;
            this.maze = maze;
            this.marker = marker;
            this.random = random;
            this.x = start[0] + 0.5;
            this.z = start[1] + 0.5;
            place();
        }

        /** A tick's walk on, a new room to walk to once at the last. */
        void step() {
            double left = LEADER_SPEED * 0.05;
            while (left > 1e-9) {
                if (next >= route.size()) {
                    plan();
                    if (route.isEmpty()) {
                        break;
                    }
                }
                int[] to = route.get(next);
                double dx = to[0] + 0.5 - x;
                double dz = to[1] + 0.5 - z;
                double gap = Math.hypot(dx, dz);
                if (gap <= left) {
                    x = to[0] + 0.5;
                    z = to[1] + 0.5;
                    next++;
                    left -= gap;
                } else {
                    x += dx / gap * left;
                    z += dz / gap * left;
                    left = 0;
                }
            }
            place();
        }

        /** The shortest way to an open room two dozen blocks' walk off or more, a column at a time. */
        private void plan() {
            int fromX = (int) Math.floor(x);
            int fromZ = (int) Math.floor(z);
            int[] to = openRoom(maze, random, new int[] {fromX, fromZ}, 24);
            route.clear();
            next = 0;
            int size = maze.size;
            int[] came = new int[size * size];
            Arrays.fill(came, -1);
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            int from = fromX * size + fromZ;
            int goal = to[0] * size + to[1];
            came[from] = from;
            queue.add(from);
            while (!queue.isEmpty() && came[goal] < 0) {
                int at = queue.poll();
                int ax = at / size;
                int az = at % size;
                for (int side = 0; side < 4; side++) {
                    int nx = ax + (side == 0 ? 1 : side == 1 ? -1 : 0);
                    int nz = az + (side == 2 ? 1 : side == 3 ? -1 : 0);
                    if (nx >= 0
                            && nz >= 0
                            && nx < size
                            && nz < size
                            && maze.isOpen(nx, nz)
                            && came[nx * size + nz] < 0) {
                        came[nx * size + nz] = at;
                        queue.add(nx * size + nz);
                    }
                }
            }
            for (int at = goal; came[at] >= 0 && at != from; at = came[at]) {
                route.addFirst(new int[] {at / size, at % size});
            }
        }

        private void place() {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            int column = (int) Math.floor(x);
            int row = (int) Math.floor(z);
            marker.teleportTo(origin.getX() + x, origin.getY() + BASE + maze.stand(column, row), origin.getZ() + z);
        }
    }

    // ---- helpers ----

    private record Timed(NavPathfinder.Result result, long nanos) {}

    /** {@code query}, warmed up {@code warm} times then timed over {@code runs}, on this thread, straightened. */
    private static Timed time(NavigationSystem system, NavPathQuery query, int warm, int runs) {
        for (int i = 0; i < warm; i++) {
            system.findPathSync(query);
        }
        NavPathfinder.Result result = null;
        long start = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            result = system.findPathSync(query);
        }
        return new Timed(result, (System.nanoTime() - start) / runs);
    }

    private static NavPathQuery query(GameTestHelper helper, int[] from, int[] to) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return NavPathQuery.of(
                NavAgent.HUMANOID,
                origin.getX() + from[0] + 0.5,
                origin.getY() + BASE + 1,
                origin.getZ() + from[1] + 0.5,
                origin.getX() + to[0] + 0.5,
                origin.getY() + BASE + 1,
                origin.getZ() + to[1] + 0.5);
    }

    private static NavMaze buildAndCover(GameTestHelper helper, NavMaze maze) {
        for (int x = 0; x < 128; x++) {
            for (int z = 0; z < 128; z++) {
                for (int y = 1; y < 16; y++) {
                    place(helper, x, y, z, (y < BASE ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                }
            }
        }
        maze.build((x, y, z, state) -> place(helper, x, BASE + y, z, state));
        NavigationMazeGameTest.cover(helper, maze.size);
        return maze;
    }

    /** An open floor {@code size} a side at the maze's base. */
    private static void field(GameTestHelper helper, int size) {
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                for (int y = 1; y <= BASE; y++) {
                    place(helper, x, y, z, Blocks.STONE.defaultBlockState());
                }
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

    /**
     * The navigation published over blocks {@code minX..maxX} × {@code minZ..maxZ}, at every height — what the level
     * keeps for that ground, and nothing built anywhere else.
     */
    static String navigationOver(NavigationSystem system, int minX, int minZ, int maxX, int maxZ) {
        long[] sum = new long[4];
        system.forEachSection(section -> {
            int sx = NavSection.keyX(section.key());
            int sz = NavSection.keyZ(section.key());
            if (sx >= minX >> 4 && sx <= maxX >> 4 && sz >= minZ >> 4 && sz <= maxZ >> 4) {
                sum[0]++;
                if (!section.isEmpty()) {
                    sum[1]++;
                    sum[2] += section.size();
                }
                sum[3] += section.memoryBytes();
            }
        });
        return sum[0] + " sections (" + sum[1] + " with cells, " + sum[2] + " cells), " + sum[3] / 1024 + " KiB";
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
