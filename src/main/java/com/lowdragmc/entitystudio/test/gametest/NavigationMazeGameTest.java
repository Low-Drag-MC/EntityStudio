package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavWorkers;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Navigation in a maze</b> (doc 50 §5.7) — the user: 「生产一个很大的迷宫，做一个测试用的实体走迷宫……特别是走的过程中迷宫被改变了？复杂的环境？比如有上下坡？」
 *
 * <p>Each test builds a {@link NavMaze} from a seed in the {@code nav_maze} template (128 × 16 × 128), puts a walker —
 * a mover, an AI controller, path following and a nav mover, nothing else — at its start, and asks it across:
 * <ul>
 *   <li>by the shortest way, held to the maze's own breadth-first answer to the block, through corridors a block wide
 *       (a body 0.8 wide has a tenth of a block to spare on each side, round every one of a hundred corners);</li>
 *   <li>while the maze is changed under it: a wall built across its way, a shortcut opened beside it, a pit dug in
 *       front of it, a wall that comes and goes, its goal walled off altogether;</li>
 *   <li>over rising and falling ground: stairs, slabs, drops, carpet, moss and snow;</li>
 *   <li>to a goal far beyond the ground built round it (navigation is built only near what finds paths): in a maze,
 *       round a wall longer than what is built, and to one walled in, which it gives up on (doc 50 §5.8);</li>
 *   <li>a dozen of them at once.</li>
 * </ul>
 *
 * <p>The maze is built round by an invoker of the test's own whose heartbeat is the test's tick, so its ground is
 * there before anybody asks — except where finding that out is the point — and is let go the moment the test ends,
 * pass or fail. A walker a failed test leaves standing goes when its batch ends.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationMazeGameTest {

    private static final String BATCH = "navigation_maze";
    /**
     * Each test's time out — more than any walk's own allowance ({@link Mazer#allow}), which is checked against it, so
     * a walker that does not get there is reported as that, not as a time out.
     */
    static final int TIMEOUT = 4000;
    /** Room for a walk through ground not built yet to give up, as it may: eight times the way there, and 128 more. */
    private static final int EXPLORE_TIMEOUT = 12000;
    /** The maze's floor base in the template; solid ground under it down to y 1, so a pit dug in it has a bottom. */
    static final int BASE = 4;
    /** A walk's speed, blocks a second: the humanoid agent's. */
    private static final double SPEED = 4.317;
    /** How long a test's invoker outlives the last tick of its test. */
    private static final int HEARTBEAT = 20;
    /**
     * How long the waiting test has its walker stand at the end of what was built before it builds on: past the second
     * a path is waited for anywhere else ({@code waiting_timeout}), well short of the three the wait lasts at most.
     */
    private static final int HOLD_PROBE_TICKS = 22;

    private NavigationMazeGameTest() {}

    // ---- the shortest way ----

    /**
     * Through a maze of corridors a block wide: the path it sets off on is exactly as long as the maze's own shortest
     * way — no corner cut, none gone round — and it walks the whole of it, round every corner, to the goal.
     */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void walksTheShortestWayThroughCorridorsABlockWide(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(24, 1, 0x5EED_0001L, 0.2, false), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(23, 23);
        int shortest = maze.distance(walker.startX, walker.startZ, goal[0], goal[1]);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    helper.assertTrue(shortest > 60, "a maze worth the name: " + shortest);
                    walker.go(goal);
                    walker.allow(walkTicks(shortest));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    NavPath first = walker.taken.getFirst().path();
                    // ⚠️ to the hundredth, and rightly: a maze a block wide is a grid any other way through which is
                    // two blocks longer at least; the search's tie-break (1/1024 over) is worth a fraction of one;
                    // the floors are level, nothing in it can be cut diagonally, straightening only joins segments in
                    // line, and the start and the goal are column middles (maze review)
                    helper.assertTrue(
                            Math.abs(first.length() - shortest) < 0.01,
                            String.format(
                                    Locale.ROOT,
                                    "set off on the shortest way: %.2f blocks, the maze's own is %d",
                                    first.length(),
                                    shortest));
                    helper.assertTrue(walker.taken.size() == 1, "and never needed another: " + walker.taken);
                    log(helper, "a block wide", maze, walker, shortest);
                })
                .thenSucceed();
    }

    // ---- the maze changed under it ----

    /** A wall built across its way six or more blocks ahead of it: it turns, by a new path, and gets there by another. */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void turnsBackFromAWallBuiltAcrossItsWay(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(20, 2, 0x5EED_0002L, 0.6, false), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(19, 19);
        long[] built = new long[1];
        double[] ahead = new double[1];
        int[][][] wall = new int[1][][];
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> walker.go(goal))
                .thenWaitUntil(() -> helper.assertTrue(walker.walked() > 8, "on its way: " + walker.walked()))
                .thenExecute(() -> {
                    wall[0] = walker.passageAhead(goal, 6);
                    helper.assertTrue(wall[0] != null, "a passage ahead with a way round it");
                    ahead[0] = walker.enters(wall[0]);
                    for (int[] column : wall[0]) {
                        shut(helper, maze, column);
                    }
                    built[0] = helper.getLevel().getGameTime();
                    walker.mark();
                    walker.allowTo(goal);
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.pathsSinceMark() > 0, "a new path"))
                .thenExecute(() -> {
                    Mazer.Taken taken = walker.firstSinceMark();
                    long latency = taken.tick() - built[0];
                    helper.assertTrue(latency <= 40, "found a new way within two seconds: " + latency + " ticks");
                    helper.assertTrue(
                            !walker.crosses(taken.path(), wall[0]),
                            "the new way does not go through the wall: " + taken);
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: a wall across its way {} blocks ahead — a new path {} ticks" + " after",
                            String.format(Locale.ROOT, "%.1f", ahead[0]),
                            latency);
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> walker.assertArrived(goal))
                .thenSucceed();
    }

    /**
     * A shortcut opened beside the way it is on — in ground its path runs over — saving ten blocks or more: it takes
     * it, as Unreal's does when the navigation its path lies on changes.
     */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void takesAShortcutOpenedBesideIt(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(20, 2, 0x5EED_0003L, 0.0, false), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(19, 19);
        int[] before = new int[2];
        int[][][] opened = new int[1][][];
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> walker.go(goal))
                .thenWaitUntil(() -> helper.assertTrue(walker.walked() > 4, "on its way: " + walker.walked()))
                .thenExecute(() -> {
                    int[] at = walker.column();
                    before[0] = maze.distance(at[0], at[1], goal[0], goal[1]);
                    walker.allowTo(goal);
                    opened[0] = walker.shortcut(goal, 10);
                    helper.assertTrue(opened[0] != null, "a wall beside its path that, opened, saves ten blocks");
                    for (int[] column : opened[0]) {
                        open(helper, maze, column, walker.neighbourRoomColumn(column));
                    }
                    before[1] = maze.distance(at[0], at[1], goal[0], goal[1]);
                    walker.mark();
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.pathsSinceMark() > 0, "a new path"))
                .thenExecute(() -> {
                    Mazer.Taken taken = walker.firstSinceMark();
                    String said = String.format(
                            Locale.ROOT,
                            "%.1f blocks of its new way ahead of it, %.1f of the one"
                                    + " it gave up; the maze's own %d before the wall came down, %d after",
                            taken.ahead(),
                            taken.aheadOfLast(),
                            before[0],
                            before[1]);
                    helper.assertTrue(walker.crosses(taken.path(), opened[0]), "it took the shortcut: " + said);
                    // both measured the same way, from beside the body the tick it changed paths: a way through the
                    // gap that is no shorter would be a detour, not a shortcut (maze review T13)
                    helper.assertTrue(taken.ahead() < taken.aheadOfLast() - 2.0, "and it is shorter: " + said);
                    EntityStudio.LOGGER.info("[es] nav maze: a shortcut opened — {}", said);
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> walker.assertArrived(goal))
                .thenSucceed();
    }

    /** A pit three blocks deep dug across its way: it could drop in and never climb out, so it goes round. */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void goesRoundAPitDugAcrossItsWay(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(20, 2, 0x5EED_0004L, 0.6, false), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(19, 19);
        int[][][] pit = new int[1][][];
        double[] ahead = new double[1];
        long[] dug = new long[1];
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> walker.go(goal))
                .thenWaitUntil(() -> helper.assertTrue(walker.walked() > 8, "on its way: " + walker.walked()))
                .thenExecute(() -> {
                    pit[0] = walker.passageAhead(goal, 5);
                    helper.assertTrue(pit[0] != null, "a passage ahead with a way round it");
                    ahead[0] = walker.enters(pit[0]);
                    dug[0] = helper.getLevel().getGameTime();
                    for (int[] column : pit[0]) {
                        for (int y = BASE - 2; y <= BASE + maze.heightAt(column[0], column[1]); y++) {
                            helper.setBlock(new BlockPos(column[0], y, column[1]), Blocks.AIR);
                        }
                        maze.close(column[0], column[1]);
                    }
                    walker.mark();
                    walker.allowTo(goal);
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.pathsSinceMark() > 0, "a new path"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !walker.crosses(walker.firstSinceMark().path(), pit[0]),
                            "the new way does not go over the pit: " + walker.firstSinceMark());
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: a pit dug across its way {} blocks ahead — a new path {}" + " ticks after",
                            String.format(Locale.ROOT, "%.1f", ahead[0]),
                            walker.firstSinceMark().tick() - dug[0]);
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    helper.assertTrue(
                            walker.lowest >= helper.absolutePos(BlockPos.ZERO).getY() + BASE + 0.5,
                            "it never went down into the pit: lowest at " + walker.lowest);
                })
                .thenSucceed();
    }

    /**
     * A wall across its way that is built and knocked down again every second, eight times: it is not thrown by it —
     * it looks again, gets there, and the paths it takes up are few, not one a tick.
     */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void getsThroughAWallThatComesAndGoes(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(20, 2, 0x5EED_0005L, 0.6, false), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(19, 19);
        int[][][] wall = new int[1][][];
        int[] toggles = {0};
        int[] ticks = {0};
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> walker.go(goal))
                .thenWaitUntil(() -> helper.assertTrue(walker.walked() > 6, "on its way: " + walker.walked()))
                .thenExecute(() -> {
                    wall[0] = walker.passageAhead(goal, 8);
                    helper.assertTrue(wall[0] != null, "a passage ahead with a way round it");
                    // as long as the longer of the ways, round the wall and through it, and the eight seconds
                    NavMaze shut = maze.copy();
                    for (int[] column : wall[0]) {
                        shut.close(column[0], column[1]);
                    }
                    int[] at = walker.column();
                    walker.allow(walkTicks((int) Math.ceil(walker.walked())
                                    + Math.max(
                                            maze.distance(at[0], at[1], goal[0], goal[1]),
                                            shut.distance(at[0], at[1], goal[0], goal[1])))
                            + 160);
                    walker.mark();
                })
                .thenExecuteFor(160, () -> {
                    // the first at once, while the wall is still as far ahead as it was chosen to be
                    if (ticks[0]++ % 20 == 0) {
                        boolean shut = toggles[0]++ % 2 == 0;
                        for (int[] column : wall[0]) {
                            if (shut) {
                                shut(helper, maze, column);
                            } else {
                                open(helper, maze, column, column);
                            }
                        }
                    }
                })
                .thenExecute(() -> {
                    for (int[] column : wall[0]) {
                        open(helper, maze, column, column);
                    }
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    int taken = walker.pathsSinceMark();
                    // at least one: a follower that never looked again would get through on the open seconds as well
                    helper.assertTrue(
                            taken >= 1 && taken <= toggles[0] + 6,
                            "paths taken up while it came and went: "
                                    + taken + " for " + toggles[0]
                                    + " changes — at least one, and one a look at most, not one"
                                    + " a tick");
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: a wall built and knocked down {} times — {} paths taken up",
                            toggles[0],
                            taken);
                })
                .thenSucceed();
    }

    /**
     * Its goal walled off once it is on its way: the search finds as near as it can get, it goes there, and the move
     * ends — {@code Blocked} and a partial path (doc 50 §5.5 deviation 2) — rather than walking for ever.
     */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void stopsAsNearAsItCanGetToAGoalWalledOff(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(16, 2, 0x5EED_0006L, 0.3, false), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(15, 15);
        double[] nearest = new double[1];
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> walker.go(goal))
                .thenWaitUntil(() -> helper.assertTrue(walker.walked() > 6, "on its way: " + walker.walked()))
                .thenExecute(() -> {
                    // every way into the goal's room shut: its two open sides are the left and the top
                    int[][] left = maze.passageAt(goal[0] - 1, goal[1]);
                    int[][] top = maze.passageAt(goal[0], goal[1] - 1);
                    for (int[][] passage : new int[][][] {left, top}) {
                        for (int[] column : passage) {
                            shut(helper, maze, column);
                        }
                    }
                    int[] at = walker.column();
                    helper.assertTrue(
                            maze.distance(at[0], at[1], goal[0], goal[1]) < 0, "the goal is out of reach now");
                    nearest[0] = maze.nearestReachable(at[0], at[1], goal[0], goal[1]);
                    // wherever the nearest place is, no walk from here is longer than this
                    walker.allow(walkTicks((int) Math.ceil(walker.walked()) + maze.farthest(at[0], at[1])));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.ended(),
                            "still going, " + walker.following.status() + " at " + walker.where()
                                    + " — not ended at the end of what it could reach");
                    PathFollowingResult result = walker.results.getLast();
                    helper.assertTrue(
                            result.code() == PathFollowingResult.Code.BLOCKED
                                    && result.has(PathFollowingResult.PARTIAL_PATH),
                            "ended at the partial path's end: " + result);
                    Vec3 aim = walker.goalAt(goal);
                    double off = Math.hypot(walker.body.getX() - aim.x, walker.body.getZ() - aim.z);
                    // the nearest column middle there is a way to, and a stride for where in it the body stops
                    String said = String.format(
                            Locale.ROOT, "%.1f blocks off, the nearest there is a way to %.1f", off, nearest[0]);
                    helper.assertTrue(off <= nearest[0] + 1.0, "as near as there is a way: " + said);
                    EntityStudio.LOGGER.info("[es] nav maze: its goal walled off — ended {}, {}", result, said);
                })
                .thenSucceed();
    }

    // ---- rising and falling ground ----

    /**
     * Over rising and falling ground — rooms a block above or below each other joined by stairs or a slab, now and
     * then two apart, which is a drop one way and a wall the other; carpet, moss and snow on the floors — it gets
     * there, up and down on its way, by a way not much longer than the maze's own shortest.
     */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void crossesRisingAndFallingGround(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(18, 2, 0x5EED_0007L, 0.4, true), true);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0));
        int[] goal = maze.room(17, 17);
        int shortest = maze.distance(walker.startX, walker.startZ, goal[0], goal[1]);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    helper.assertTrue(shortest > 0, "the maze's own answer: there is a way");
                    walker.go(goal);
                    walker.allow(walkTicks(shortest));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    helper.assertTrue(
                            walker.highest - walker.lowest >= 1.9,
                            String.format(
                                    Locale.ROOT,
                                    "up and down on its way: from %.2f to %.2f",
                                    walker.lowest,
                                    walker.highest));
                    NavPath first = walker.taken.getFirst().path();
                    // a tenth over: the search weighs a jump and a stair dearer than a step, and straightening cuts
                    // corners the maze's own count goes round
                    helper.assertTrue(
                            first.length() <= shortest * 1.1,
                            String.format(
                                    Locale.ROOT,
                                    "by a way not much" + " longer than the shortest: %.1f blocks, the maze's own %d",
                                    first.length(),
                                    shortest));
                    log(helper, "on rising and falling ground", maze, walker, shortest);
                })
                .thenSucceed();
    }

    // ---- a dozen at once ----

    /**
     * Twelve walkers in one maze, each from a room of its own to a room of its own: every move ends, nine in ten or
     * more at their goals. Nothing steers them round each other yet (avoidance is N7), so two meeting in a corridor
     * may push.
     */
    @GameTest(template = "nav_maze", batch = BATCH, timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void aDozenWalkersShareAMaze(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(20, 2, 0x5EED_0008L, 0.6, false), true);
        SplittableRandom random = new SplittableRandom(0x5EED_0008L);
        List<Mazer> walkers = new ArrayList<>();
        List<int[]> goals = new ArrayList<>();
        // no two starting in one room or making for one: two on one column, or one goal for two, which the second can
        // never get to while the first stands on it (maze review T8)
        Set<Integer> rooms = new HashSet<>();
        while (walkers.size() < 12) {
            int fromRoom = random.nextInt(400);
            int toRoom = random.nextInt(400);
            int[] from = maze.room(fromRoom / 20, fromRoom % 20);
            int[] to = maze.room(toRoom / 20, toRoom % 20);
            if (fromRoom == toRoom
                    || rooms.contains(fromRoom)
                    || rooms.contains(toRoom)
                    || maze.distance(from[0], from[1], to[0], to[1]) < 20) {
                continue; // somewhere worth walking to, and nobody else's
            }
            rooms.add(fromRoom);
            rooms.add(toRoom);
            walkers.add(Mazer.at(helper, maze, from));
            goals.add(to);
        }
        helper.startSequence()
                .thenWaitUntil(() -> walkers.forEach(Mazer::ready))
                .thenExecute(() -> {
                    for (int k = 0; k < walkers.size(); k++) {
                        Mazer walker = walkers.get(k);
                        int[] goal = goals.get(k);
                        walker.go(goal);
                        // and half a minute more, for being pushed
                        walker.allow(walkTicks(maze.distance(walker.startX, walker.startZ, goal[0], goal[1])) + 600);
                    }
                })
                .thenWaitUntil(() -> walkers.forEach(Mazer::assertEnded))
                .thenExecute(() -> {
                    int arrived = 0;
                    StringBuilder ends = new StringBuilder();
                    for (Mazer walker : walkers) {
                        PathFollowingResult result = walker.ended() ? walker.results.getLast() : null;
                        arrived += result != null && result.isSuccess() ? 1 : 0;
                        ends.append(
                                        result == null
                                                ? "still " + walker.following.status() + " at " + walker.where()
                                                : result)
                                .append(' ');
                    }
                    EntityStudio.LOGGER.info("[es] nav maze: twelve walkers — {} arrived; {}", arrived, ends);
                    helper.assertTrue(arrived >= 11, "nine in ten or more got there: " + arrived + " — " + ends);
                })
                .thenSucceed();
    }

    // ---- far beyond the ground built round it ----

    /**
     * A goal far beyond the ground built round the walker (navigation is built within 32 blocks of what finds paths,
     * doc 50 §4.13 ③), in a maze: headed for, not refused — its first path goes as far as the built ground does, into
     * ground not built, and is looked at again as more is built round it, until one reaches the goal (doc 50 §5.8).
     * Asked for a place a block and a half over the goal's floor: it is there only if the goal was put on the ground
     * once its ground was built — the reach test has a body's half height up or down, not more (review T3a).
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_maze", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void reachesAGoalFarBeyondTheGroundBuiltRoundIt(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(30, 1, 0x5EED_0009L, 0.2, false), false);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0), EXPLORE_TIMEOUT);
        int[] goal = maze.room(29, 29);
        int shortest = maze.distance(walker.startX, walker.startZ, goal[0], goal[1]);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal).add(0, 1.5, 0));
                    walker.go(goal, 1.5);
                    walker.allow(exploreTicks(walker, goal));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    helper.assertTrue(
                            walker.taken.getFirst().path().isFrontier(),
                            "its first path went on into ground" + " not built: " + walker.taken);
                    helper.assertTrue(walker.taken.size() > 1, "and others reached further: " + walker.taken);
                    helper.assertTrue(
                            walker.walked() < 2 * shortest,
                            String.format(
                                    Locale.ROOT,
                                    "and not the long way"
                                            + " round twice over: %.0f blocks walked, the shortest way %d",
                                    walker.walked(),
                                    shortest));
                    log(helper, "far beyond the ground built round it", maze, walker, shortest);
                })
                .thenSucceed();
    }

    /**
     * A goal 112 blocks across a field from the walker, far past the 32 built round it: the ground on along the way from
     * where its path runs into ground nobody has built is built ahead of it (doc 50 §5.14) — a section 80 blocks on,
     * two short of the goal's, is built while the walker is still more than 62 from it, farther than the ground round
     * the walker ever reaches; a path is found through it that far; and none of it is let go of before the walker gets
     * there (review: each new way on dropped the ground the path was found through, so the path was out of date, found
     * again short, the way on asked for from there again, and round). The goal's own is not built (§5.8); without
     * building ahead (the next test) none of it is until the walker comes near.
     */
    @GameTest(template = "nav_maze", batch = "navigation_build_ahead", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void buildsTheGroundAheadOfABodyGoingFar(GameTestHelper helper) {
        aheadOfAFarGoal(
                helper, true, false, new int[] {8, 64}, new int[] {120, 64}, new int[][] {{56, 64}, {72, 64}, {88, 64}
                });
    }

    /**
     * The same across the field corner to corner: the sections the way on crosses at a corner of two are built with
     * both the others there, or a path cannot go on from one to the next — a step across a corner needs the cells
     * either side of it — and the ground built ahead is no use past the first (review).
     */
    @GameTest(template = "nav_maze", batch = "navigation_build_ahead_across", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void buildsTheGroundAheadOfABodyGoingFarAcross(GameTestHelper helper) {
        aheadOfAFarGoal(
                helper, true, false, new int[] {8, 8}, new int[] {120, 120}, new int[][] {{56, 56}, {72, 72}, {88, 88}
                });
    }

    /**
     * The same asked for again every tick, as a behaviour that chases may: each ask starts its half-second looks again,
     * so they never come — the ground ahead is asked for as each path is taken too (review).
     */
    @GameTest(template = "nav_maze", batch = "navigation_build_ahead_asked", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void buildsTheGroundAheadOfABodyAskedForAgainEveryTick(GameTestHelper helper) {
        aheadOfAFarGoal(
                helper, true, true, new int[] {8, 64}, new int[] {120, 64}, new int[][] {{56, 64}, {72, 64}, {88, 64}});
    }

    @GameTest(template = "nav_maze", batch = "navigation_not_built_ahead", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void withoutBuildingAheadOnlyTheGroundRoundTheBodyIsBuilt(GameTestHelper helper) {
        aheadOfAFarGoal(
                helper, false, false, new int[] {8, 64}, new int[] {120, 64}, new int[][] {{56, 64}, {72, 64}, {88, 64}
                });
    }

    @BeforeBatch(batch = "navigation_not_built_ahead")
    public static void stopBuildingAhead(ServerLevel level) {
        buildAheadWas = buildAhead().get();
        buildAhead().set(false);
    }

    @AfterBatch(batch = "navigation_not_built_ahead")
    public static void buildAheadAgain(ServerLevel level) {
        buildAhead().set(buildAheadWas);
        Mazer.discardAll();
    }

    private static boolean buildAheadWas = true;

    private static ModConfigSpec.BooleanValue buildAhead() {
        return (ModConfigSpec.BooleanValue) ESServerConfig.SPEC.getValues().get("navigation.buildAhead");
    }

    @AfterBatch(batch = "navigation_build_ahead")
    public static void discardAheadWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_build_ahead_across")
    public static void discardAheadAcrossWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_build_ahead_asked")
    public static void discardAheadAskedWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    /**
     * {@code onTheWay}: places on the way, nearest the walker first; the last 32 short of the goal on each axis it
     * differs on — two sections off the goal's own wherever the structure falls, so out of the ones never built ahead.
     */
    private static void aheadOfAFarGoal(
            GameTestHelper helper, boolean ahead, boolean asks, int[] start, int[] goal, int[][] onTheWay) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        Mazer walker = asks
                ? Mazer.asking(helper, field, start, EXPLORE_TIMEOUT)
                : Mazer.at(helper, field, start, EXPLORE_TIMEOUT);
        PathFollowingGameTest.ChasesEveryTick chaser =
                asks ? ESEntityRuntime.find(walker.body, PathFollowingGameTest.ChasesEveryTick.class) : null;
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        Vec3 goalAt = walker.goalAt(goal);
        Vec3[] waysAt = Arrays.stream(onTheWay).map(walker::goalAt).toArray(Vec3[]::new);
        Vec3 wayAt = waysAt[waysAt.length - 1];
        // the ground round the walker reaches a point at most 32 + two section half-diagonals off: 59.7
        double nearest = 62;
        double[] farWhenBuilt = {-1};
        boolean[] goalBuilt = {false};
        boolean[] seen = new boolean[waysAt.length];
        List<String> dropped = new ArrayList<>();
        helper.onEachTick(() -> {
            Vec3 at = walker.body.position();
            if (farWhenBuilt[0] < 0 && builtAt(system, wayAt)) {
                farWhenBuilt[0] = at.distanceTo(wayAt);
            }
            goalBuilt[0] |= at.distanceTo(goalAt) > nearest && builtAt(system, goalAt);
            for (int i = 0; i < waysAt.length; i++) {
                if (builtAt(system, waysAt[i])) {
                    seen[i] = true;
                } else if (seen[i] && at.distanceTo(goalAt) > waysAt[i].distanceTo(goalAt)) {
                    seen[i] = false;
                    dropped.add(Arrays.toString(onTheWay[i]) + " with the walker "
                            + String.format(Locale.ROOT, "%.0f", at.distanceTo(waysAt[i])) + " off");
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    assertGoalGroundNotBuilt(helper, walker, goalAt);
                    helper.assertFalse(builtAt(system, wayAt), "the premise: the ground on the way not built yet");
                    walker.go(goal);
                    if (chaser != null) {
                        chaser.location = goalAt;
                    }
                    walker.allow(exploreTicks(walker, goal));
                })
                .thenWaitUntil(asks ? walker::assertGotThere : walker::assertEnded)
                .thenExecute(() -> {
                    if (chaser != null) {
                        chaser.location = null;
                        helper.assertTrue(
                                walker.results.stream().anyMatch(PathFollowingResult::isSuccess),
                                "got there, asked " + chaser.asked + " times: " + walker.where());
                    } else {
                        walker.assertArrived(goal);
                    }
                    // the farthest a path taken went on from where it set off, ending by the last place on the way
                    double reached = 0;
                    for (Mazer.Taken taken : walker.taken) {
                        NavPath path = taken.path();
                        Vec3 from = new Vec3(path.x(0), path.y(0), path.z(0));
                        Vec3 end = new Vec3(path.x(path.size() - 1), path.y(path.size() - 1), path.z(path.size() - 1));
                        if (end.distanceTo(goalAt) <= wayAt.distanceTo(goalAt) + 8) {
                            reached = Math.max(reached, from.distanceTo(end));
                        }
                    }
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: {}{} to {}, the ground {} blocks on built {} blocks short of"
                                    + " it; a path went {} blocks on; {} path(s) taken",
                            ahead ? "built ahead" : "not built ahead",
                            asks ? ", asked every tick" : "",
                            Arrays.toString(goal),
                            String.format(
                                    Locale.ROOT, "%.0f", walker.goalAt(start).distanceTo(wayAt)),
                            String.format(Locale.ROOT, "%.1f", farWhenBuilt[0]),
                            String.format(Locale.ROOT, "%.1f", reached),
                            walker.taken.size());
                    if (ahead) {
                        helper.assertTrue(
                                farWhenBuilt[0] > nearest,
                                "the ground on the way built ahead of the walker: " + farWhenBuilt[0]
                                        + " blocks from it");
                        helper.assertTrue(
                                reached > nearest,
                                "a path found through it, further on than the ground round" + " the walker reaches: "
                                        + reached + " blocks; " + walker.taken);
                    } else {
                        helper.assertTrue(farWhenBuilt[0] < nearest, "built as the walker came: " + farWhenBuilt[0]);
                        helper.assertTrue(
                                reached < nearest,
                                "no path further on than the ground round the walker: " + reached + " blocks");
                    }
                    helper.assertTrue(
                            dropped.isEmpty(), "none of it let go of before the walker got there: " + dropped);
                    helper.assertFalse(goalBuilt[0], "the goal's ground not built while the walker was far");
                })
                .thenSucceed();
    }

    private static boolean builtAt(NavigationSystem system, Vec3 at) {
        return system.section(Mth.floor(at.x) >> 4, Mth.floor(at.y) >> 4, Mth.floor(at.z) >> 4) != null;
    }

    /**
     * A way on from a frontier path's end straight through the corner of four columns — every look along it, half a
     * section apart, in a column a corner on from the last: the two columns beside each corner are built with it, or a
     * path cannot step from one of its sections to the next (review: on a slant, a way joined at corners only).
     */
    @GameTest(template = "nav_maze", batch = "navigation_build_ahead_corner", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void buildsTheGroundAheadAcrossACornerWithBothColumnsBesideIt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int sx = (origin.getX() + 40) >> 4;
        int sz = (origin.getZ() + 40) >> 4;
        double y = origin.getY() + BASE + field.stand(40, 40);
        // 2.5 short of the corner on both axes: its first look past it already a column on in each
        double ex = (sx << 4) + 13.5;
        double ez = (sz << 4) + 13.5;
        NavPath end = new NavPath(
                new double[] {ex - 1, y, ez - 1, ex, y, ez},
                new byte[] {NavPath.START, NavPath.WALK},
                new float[] {0f, 1f},
                false,
                true,
                0,
                new long[0],
                new long[0]);
        Object owner = new Object();
        Vec3 diagonal = new Vec3((sx << 4) + 24, y, (sz << 4) + 24);
        Vec3[] beside = {new Vec3((sx << 4) + 24, y, (sz << 4) + 8), new Vec3((sx << 4) + 8, y, (sz << 4) + 24)};
        helper.startSequence()
                .thenExecute(() -> {
                    helper.assertFalse(
                            builtAt(system, diagonal) || builtAt(system, beside[0]) || builtAt(system, beside[1]),
                            "the premise: none of it built yet");
                    system.buildAlong(
                            owner,
                            end,
                            new Vec3(ex + 60, y, ez + 60),
                            32,
                            helper.getLevel().getGameTime() + 400);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(builtAt(system, diagonal), "the column a corner on built");
                    helper.assertTrue(
                            builtAt(system, beside[0]) && builtAt(system, beside[1]),
                            "and both beside the corner: " + builtAt(system, beside[0]) + ", "
                                    + builtAt(system, beside[1]));
                })
                .thenExecute(() -> system.forgetRoute(owner))
                .thenSucceed();
    }

    /**
     * A wall across a field, its only gap at the far end of it — 96 blocks off, out of sight of the ground built round
     * the walker however that falls in sections: it heads for the goal, comes to the wall, goes along it as far as the
     * built ground goes and on as more is built, finds the gap and goes through (doc 50 §5.8) — keeping what it saw on
     * the way, or the end of the wall it turned back from looks walkable again (review T6), and letting go of it when it
     * is gone (U8). A search that settled for where it got nearest stands at the foot of the wall, as vanilla's mobs do
     * — taken out, this test goes red there.
     *
     * <p>⚠️ The way round is a worker's search: with none — two cores or fewer — searches are the server thread's, a
     * budget each, and that settles for the wall's foot (review U5, D5).
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_wall", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void findsTheWayRoundAWallLongerThanTheGroundBuiltRoundIt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        for (int z = 0; z < field.size; z++) {
            if (z < 2 || z > 4) {
                field.close(64, z);
            }
        }
        build(helper, field, false);
        int[] start = {8, 100};
        int[] goal = {120, 100};
        Mazer walker = Mazer.at(helper, field, start, EXPLORE_TIMEOUT);
        int shortest = field.distance(start[0], start[1], goal[0], goal[1]);
        int[] keptMost = {0};
        helper.onEachTick(() -> keptMost[0] =
                Math.max(keptMost[0], NavigationSystem.of(helper.getLevel()).pinned(walker.following)));
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    helper.assertTrue(
                            NavWorkers.threads() > 0,
                            "the premise: workers to search on — this machine has"
                                    + " none, and the server thread's searches settle for the wall's foot");
                    helper.assertTrue(shortest > 0, "a way, through the gap");
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal));
                    walker.go(goal);
                    walker.allow(exploreTicks(walker, goal));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    helper.assertTrue(
                            walker.taken.getFirst().path().isFrontier(),
                            "it set off into ground not built: " + walker.taken);
                    helper.assertTrue(keptMost[0] > 0, "it kept the ground it saw on its way");
                    // the maze's own count goes a step across or along at a time: the walk, straightened, is shorter —
                    // one trip along the wall and back again too many is not (review T7)
                    helper.assertTrue(
                            walker.walked() < shortest,
                            String.format(
                                    Locale.ROOT,
                                    "along the wall once:" + " %.0f blocks walked, the maze's own count %d",
                                    walker.walked(),
                                    shortest));
                    log(helper, "round a wall longer than the ground built round it", field, walker, shortest);
                    EntityStudio.LOGGER.info("[es] nav maze: round a wall — {} sections kept at most", keptMost[0]);
                })
                // a range look on from its move's end: the ground where it set off, a hundred blocks back and seen a
                // thousand ticks ago, kept by what it saw — not let go of as the move ends (review C5, V3)
                .thenIdle(21)
                .thenExecute(() -> {
                    int[] from = sectionOf(walker.goalAt(start));
                    helper.assertTrue(
                            NavigationSystem.of(helper.getLevel()).section(from[0], from[1], from[2]) != null,
                            "the ground where it set off still kept after the move");
                    walker.body.discard();
                })
                .thenIdle(1)
                .thenExecute(() -> helper.assertTrue(
                        NavigationSystem.of(helper.getLevel()).pinned(walker.following) == 0,
                        "the ground it kept let go of once it is gone"))
                .thenSucceed();
    }

    /**
     * A goal walled in, in ground not built when it set off: it heads there, comes to the walls, and the move ends —
     * {@code BLOCKED | PARTIAL_PATH}, as near as there is a way — rather than going round them, or anywhere, for ever
     * (doc 50 §5.8). It ends by the rule for the end of a partial path, once all the ground round the goal is built;
     * the limit on how far a walk through ground not built goes is never reached here, and is tested by JUnit
     * ({@code PathFollowerTest}) only (review T2).
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_walled", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void givesUpOnAGoalWalledInWhereNothingWasBuilt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        for (int i = 0; i <= 6; i++) {
            field.close(100 + i, 60);
            field.close(100 + i, 66);
            field.close(100, 60 + i);
            field.close(106, 60 + i);
        }
        build(helper, field, false);
        int[] start = {8, 63};
        int[] goal = {103, 63};
        Mazer walker = Mazer.at(helper, field, start, EXPLORE_TIMEOUT);
        double nearest = field.nearestReachable(start[0], start[1], goal[0], goal[1]);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    helper.assertTrue(field.distance(start[0], start[1], goal[0], goal[1]) < 0, "walled in");
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal));
                    walker.go(goal);
                    walker.allow(exploreTicks(walker, goal));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.ended(),
                            "still going, " + walker.following.status() + " at " + walker.where() + " — not given up");
                    PathFollowingResult result = walker.results.getLast();
                    Vec3 aim = walker.goalAt(goal);
                    double off = Math.hypot(walker.body.getX() - aim.x, walker.body.getZ() - aim.z);
                    String said = String.format(
                            Locale.ROOT,
                            "ended %s %.1f blocks from the goal (the nearest there is"
                                    + " a way to %.1f), after %.0f blocks walked in %d ticks and %d path(s)",
                            result,
                            off,
                            nearest,
                            walker.walked(),
                            walker.walkedTicks(),
                            walker.taken.size());
                    helper.assertTrue(
                            result.code() == PathFollowingResult.Code.BLOCKED
                                    && result.has(PathFollowingResult.PARTIAL_PATH),
                            "as near as it could get: " + said);
                    helper.assertTrue(off <= nearest + 1.0, "by the walls round it: " + said);
                    EntityStudio.LOGGER.info("[es] nav maze: a goal walled in where nothing was built — {}", said);
                })
                .thenSucceed();
    }

    /**
     * A goal in the air, six blocks over a field, its ground not built when it set off: headed for — nobody knew there
     * was no ground under it — and once its ground is built and there is none in reach of it, the move ends
     * {@code ABORTED | INVALID_PATH}, as it would have been refused had that been known (doc 50 §5.8 review T3b).
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_air", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void endsAMoveToAGoalInTheAirOnceItsGroundIsBuilt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        int[] goal = {110, 63};
        Mazer walker = Mazer.at(helper, field, start, EXPLORE_TIMEOUT);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal).add(0, 6, 0));
                    walker.go(goal, 6);
                    walker.allow(exploreTicks(walker, goal));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.ended(), "still going, " + walker.following.status() + " at " + walker.where());
                    PathFollowingResult result = walker.results.getLast();
                    Vec3 aim = walker.goalAt(goal);
                    double off = Math.hypot(walker.body.getX() - aim.x, walker.body.getZ() - aim.z);
                    String said = String.format(Locale.ROOT, "ended %s %.1f blocks from under the goal", result, off);
                    helper.assertTrue(
                            result.code() == PathFollowingResult.Code.ABORTED
                                    && result.has(PathFollowingResult.INVALID_PATH),
                            "for want of ground at the goal: " + said);
                    helper.assertTrue(off < 60, "having gone towards it until its ground was built: " + said);
                    EntityStudio.LOGGER.info("[es] nav maze: a goal in the air — {}", said);
                })
                .thenSucceed();
    }

    /**
     * A walker that builds next to nothing round it — two blocks — across a field to a goal a hundred blocks off: it
     * gets there, a frontier path at a time (doc 50 §5.8). It has not had to wait at the end of one in any run: a
     * section is wanted once any of it could be within reach, so the next is built a few blocks before the walker comes
     * to it — nothing here makes sure of that. The wait is the next tests', whose walkers build nothing at all.
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_near", timeoutTicks = EXPLORE_TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void getsThereBuildingNextToNothingRoundIt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        int[] goal = {110, 63};
        Mazer walker = Mazer.at(helper, field, start, EXPLORE_TIMEOUT);
        walker.following.setGenerationRadii(2, 4);
        int shortest = field.distance(start[0], start[1], goal[0], goal[1]);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    // the premise: next to nothing built round it — at the default radius, all of this would be (U10)
                    helper.assertFalse(
                            NavigationSystem.of(helper.getLevel()).hasCompleteDataInRadius(walker.body.position(), 20),
                            "the premise: next to nothing built round it");
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal));
                    walker.go(goal);
                    walker.allow(exploreTicks(walker, goal));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    log(helper, "building two blocks round it", field, walker, shortest);
                })
                .thenSucceed();
    }

    /**
     * A walker that builds nothing round it, on ground built round where it set off and no further: it comes to the end
     * of its frontier path and stands there waiting for the ground past it — longer than a path is waited for anywhere
     * else, a second — and goes on once that ground is built (doc 50 §5.8 review U1). Not waited for, the search at
     * that end, asked before the ground past it comes, gets no further, and the move ends there; not told the ground is
     * coming, the follower gives up on its path a second on. Its own ask for a path at that end is not searched for
     * while it waits — searched for, the answer would start the wait over (review V1).
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_hold", timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void waitsAtTheEndOfWhatIsBuiltForTheGroundPastIt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        int[] goal = {110, 63};
        Mazer walker = Mazer.at(helper, field, start, TIMEOUT);
        walker.following.setGenerationRadii(0, 0);
        walker.following.setRecordingSearches(true);
        // whether the last search, as it stood there, was the one whose path it stood at the end of
        boolean[] ownAskHeld = {false};
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        boolean[] done = {false};
        long deadline = helper.getLevel().getGameTime() + TIMEOUT + 200;
        Vec3 setOff = walker.goalAt(start);
        system.addInvoker(NavInvoker.following(
                () -> setOff, 16, 16, () -> !done[0] && helper.getLevel().getGameTime() < deadline));
        int shortest = field.distance(start[0], start[1], goal[0], goal[1]);
        // ticks it has stood still at the end of a frontier path, now and at most; whether the ground on is coming
        int[] stood = {0, 0};
        boolean[] building = {false};
        double[] last = {Double.NaN, Double.NaN};
        helper.onEachTick(() -> {
            NavPath path = walker.following.path();
            double x = walker.body.getX();
            double z = walker.body.getZ();
            boolean still = Math.hypot(x - last[0], z - last[1]) < 0.01;
            last[0] = x;
            last[1] = z;
            if (path != null
                    && path.isFrontier()
                    && walker.following.status() == PathFollowingStatus.MOVING
                    && still
                    && Math.hypot(x - path.x(path.size() - 1), z - path.z(path.size() - 1)) < 1.0) {
                stood[0]++;
            } else {
                stood[0] = 0;
            }
            stood[1] = Math.max(stood[1], stood[0]);
            if (!building[0] && stood[0] >= HOLD_PROBE_TICKS) {
                // past the second a new path is waited for anywhere else: the ground on built round it from here
                building[0] = true;
                PathFollowingComponent.SearchRecord searched = walker.following.lastSearch();
                ownAskHeld[0] = searched != null && searched.path() == walker.following.path();
                system.addInvoker(NavInvoker.following(
                        walker.body::position,
                        32,
                        48,
                        () -> !done[0]
                                && !walker.body.isRemoved()
                                && helper.getLevel().getGameTime() < deadline));
            }
        });
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal));
                    walker.go(goal);
                    walker.allow(walkTicks(2 * shortest));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    done[0] = true;
                    helper.assertTrue(
                            building[0],
                            "it never stood at the end of what was built for "
                                    + HOLD_PROBE_TICKS + " ticks — "
                                    + (walker.ended() ? walker.results.getLast() : walker.following.status())
                                    + " after standing there " + stood[1] + "; " + walker.taken);
                    helper.assertTrue(
                            ownAskHeld[0],
                            "its own ask at the end not searched for while it waited: the last"
                                    + " search's answer was not the path it stood at the end of");
                    walker.assertArrived(goal);
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: waited at the end of what was built — stood there {} ticks"
                                    + " at most; there in {} ticks, {} path(s): {}",
                            stood[1],
                            walker.walkedTicks(),
                            walker.taken.size(),
                            walker.taken);
                })
                .thenSucceed();
    }

    /**
     * The same, the ground past the end never built: it waits there three seconds and no longer, then the move ends as
     * near as there is a way, {@code BLOCKED | PARTIAL_PATH} (doc 50 §5.8). Meanwhile a way changed behind it — a block
     * put where it set off — is searched for: the wait holds the follower's own ask at the end, nothing else (review
     * D8); and that search's answer, no further than this end, the ground on still to come, does not end the move (C4)
     * (review V1).
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_hold_cap", timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void waitsAtTheEndOfWhatIsBuiltThreeSecondsAtMost(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        int[] goal = {110, 63};
        Mazer walker = Mazer.at(helper, field, start, TIMEOUT);
        walker.following.setGenerationRadii(0, 0);
        walker.following.setRecordingSearches(true);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        boolean[] done = {false};
        long deadline = helper.getLevel().getGameTime() + TIMEOUT + 200;
        Vec3 setOff = walker.goalAt(start);
        system.addInvoker(NavInvoker.following(
                () -> setOff, 16, 16, () -> !done[0] && helper.getLevel().getGameTime() < deadline));
        int shortest = field.distance(start[0], start[1], goal[0], goal[1]);
        int[] stood = {0, 0};
        double[] last = {Double.NaN, Double.NaN};
        Object[] before = {null};
        boolean[] changed = {false};
        long[] changedAt = {0};
        boolean[] searchedMeanwhile = {false};
        int[] searches = {0};
        boolean[] stillGoing = {false};
        helper.onEachTick(() -> {
            NavPath path = walker.following.path();
            double x = walker.body.getX();
            double z = walker.body.getZ();
            boolean still = Math.hypot(x - last[0], z - last[1]) < 0.01;
            last[0] = x;
            last[1] = z;
            if (path != null
                    && path.isFrontier()
                    && walker.following.status() == PathFollowingStatus.MOVING
                    && still
                    && Math.hypot(x - path.x(path.size() - 1), z - path.z(path.size() - 1)) < 1.0) {
                stood[0]++;
            } else {
                stood[0] = 0;
            }
            stood[1] = Math.max(stood[1], stood[0]);
            if (!changed[0] && stood[0] == 2) {
                // a block where it set off: a section its path went through changed, looked at again within half a
                // second
                changed[0] = true;
                changedAt[0] = helper.getLevel().getGameTime();
                before[0] = walker.following.lastSearch();
                place(helper, start[0], BASE + 1, start[1], Blocks.STONE.defaultBlockState());
            }
            // a search for it within two seconds of the change — the wait's own, once its three are up, is not it;
            // and only the one: the answer waited past has seen the change, and is what is looked at after (F1)
            if (changed[0]
                    && helper.getLevel().getGameTime() - changedAt[0] <= 40
                    && walker.following.lastSearch() != before[0]) {
                searchedMeanwhile[0] = true;
                searches[0]++;
                before[0] = walker.following.lastSearch();
            }
            if (changed[0] && stood[0] == 20) {
                stillGoing[0] = walker.following.status() == PathFollowingStatus.MOVING;
            }
        });
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal));
                    walker.go(goal);
                    walker.allow(walkTicks(2 * shortest));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    done[0] = true;
                    helper.assertTrue(changed[0], "it never stood at the end of what was built: " + walker.taken);
                    helper.assertTrue(searchedMeanwhile[0], "the way changed behind it, searched for while it waited");
                    helper.assertTrue(searches[0] == 1, "once, not again at each look after: " + searches[0]);
                    helper.assertTrue(stillGoing[0], "and that search's answer, no further, waited past");
                    helper.assertTrue(walker.ended(), "still waiting after " + stood[1] + " ticks there");
                    PathFollowingResult result = walker.results.getLast();
                    helper.assertTrue(
                            result.code() == PathFollowingResult.Code.BLOCKED
                                    && result.has(PathFollowingResult.PARTIAL_PATH),
                            "ended " + result);
                    helper.assertTrue(
                            stood[1] >= 55 && stood[1] <= 70,
                            "after waiting three seconds there: " + stood[1] + " ticks");
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: waited at the end of what was built, nothing more coming —"
                                    + " {} after {} ticks there",
                            result,
                            stood[1]);
                })
                .thenSucceed();
    }

    /**
     * At the end of what is built, the section past it built at last — and a wall across all of it: the way on goes
     * round, into another section not built yet, from right where the walker stands. It waits again, for that one, and
     * goes on once it is built (doc 50 §5.8 review E1: the wait looked at the section the path it stood on went into,
     * built now, and the answer that got no further ended the move on the spot). Built for it a section at a time: its
     * own row; the section past the end; the two north of the wall. The walker goes down a corridor along its row's
     * north edge, so that its end is a corner — the way round starts where it stands, not a block on — and its goal
     * lies south of the corridor's line, so that its first path goes on into the section past the end rather than the
     * one north-east of it, as near.
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_hold_round", timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void waitsAgainForTheGroundTheWayOnGoesInto(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        // the row's north edge, and a section's first column for the wall
        int row = 63 + Math.floorMod(-(origin.getZ() + 63), 16);
        int wallX = 96 + Math.floorMod(-(origin.getX() + 96), 16);
        int[] start = {8, row};
        int[] goal = {wallX + 8, row + 6};
        for (int y = BASE + 1; y <= BASE + 3; y++) {
            for (int z = row; z < row + 16; z++) {
                place(helper, wallX, y, z, Blocks.STONE.defaultBlockState());
            }
            for (int x = start[0] - 1; x < wallX; x++) {
                place(helper, x, y, row + 1, Blocks.STONE.defaultBlockState());
            }
        }
        Mazer walker = Mazer.at(helper, field, start, TIMEOUT);
        walker.following.setGenerationRadii(0, 0);
        boolean[] done = {false};
        int[] from = sectionOf(walker.goalAt(start));
        int[] past = sectionOf(walker.goalAt(new int[] {wallX, row}));
        for (int sx = from[0]; sx < past[0]; sx++) {
            invokeAt(helper, sx, from[1], from[2], 0, done);
        }
        int[] stood = {0, 0};
        double[] last = {Double.NaN, Double.NaN};
        int[] built = {0};
        Vec3 corner = walker.goalAt(new int[] {wallX - 1, row});
        boolean[] atCorner = {false};
        helper.onEachTick(() -> {
            NavPath path = walker.following.path();
            double x = walker.body.getX();
            double z = walker.body.getZ();
            boolean still = Math.hypot(x - last[0], z - last[1]) < 0.01;
            last[0] = x;
            last[1] = z;
            if (path != null
                    && path.isFrontier()
                    && walker.following.status() == PathFollowingStatus.MOVING
                    && still
                    && Math.hypot(x - path.x(path.size() - 1), z - path.z(path.size() - 1)) < 1.0) {
                stood[0]++;
            } else {
                stood[0] = 0;
            }
            stood[1] = Math.max(stood[1], stood[0]);
            if (built[0] == 0 && stood[0] >= 5) {
                // the section past the end, the wall in it
                built[0] = 1;
                atCorner[0] = Math.hypot(path.x(path.size() - 1) - corner.x, path.z(path.size() - 1) - corner.z) < 0.01;
                invokeAt(helper, past[0], past[1], past[2], 0, done);
            } else if (built[0] == 1 && stood[0] >= 30) {
                // and the two north of the wall, the way round it
                built[0] = 2;
                invokeAt(helper, past[0] - 1, past[1], past[2] - 1, 0, done);
                invokeAt(helper, past[0], past[1], past[2] - 1, 0, done);
            }
        });
        Legs legs = new Legs();
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(legs.step(() -> {
                    helper.assertTrue(
                            past[2] == from[2] && (origin.getZ() + row & 15) == 0,
                            "the premise: the walker on"
                                    + " its section's north edge, the wall's section past the end of its row");
                    walker.go(goal);
                    walker.allow(walkTicks(2 * (goal[0] - start[0]) + 64));
                }))
                .thenWaitUntil(legs.waitFor(walker::assertEnded))
                .thenExecute(legs.step(() -> {
                    helper.assertTrue(
                            atCorner[0], "the premise: its first end the corridor's corner — " + walker.taken);
                    helper.assertTrue(
                            built[0] == 2,
                            "it never stood at the end of what was built long enough for the" + " way round: "
                                    + walker.results.getLast() + " after standing there " + stood[1]);
                    walker.assertArrived(goal);
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: waited again for the ground the way on went into — stood"
                                    + " there {} ticks at most; {} path(s): {}",
                            stood[1],
                            walker.taken.size(),
                            walker.taken);
                }))
                .thenExecute(() -> done[0] = true)
                .thenSucceed();
    }

    /**
     * A goal over two floors, its ground not all built: put on the lower — the higher, nearer it, not built yet — and,
     * once all its ground is built, on the nearer, and got to there (doc 50 §5.8 review C10, E2). The goal's column is
     * the last of its section; the higher floor a platform two blocks up on the next one, stairs on its far side.
     * Nothing else looks at the way again once that section is built — the whole way to the lower floor goes through
     * none of it — so it is the look for the goal's ground all built that puts the goal right.
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_floors", timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void putsTheGoalOnTheNearestFloorOnceAllItsGroundIsBuilt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        int originX = helper.absolutePos(BlockPos.ZERO).getX();
        int[] goal = {100 + Math.floorMod(15 - (originX + 100), 16), 63};
        // the platform over the next section's first six columns, two blocks up; a step a block up past it
        for (int x = goal[0] + 1; x <= goal[0] + 7; x++) {
            for (int z = 62; z <= 64; z++) {
                place(helper, x, BASE + 1, z, Blocks.STONE.defaultBlockState());
                if (x <= goal[0] + 6) {
                    place(helper, x, BASE + 2, z, Blocks.STONE.defaultBlockState());
                }
            }
        }
        Mazer walker = Mazer.at(helper, field, start, TIMEOUT);
        walker.following.setGenerationRadii(0, 0);
        boolean[] done = {false};
        Vec3 low = walker.goalAt(goal);
        // within half a block across of the platform's first column, and nearer its top than the floor below
        Vec3 asked = low.add(0.2, 2.4, 0);
        int[] at = sectionOf(low);
        buildRow(helper, walker, start, at[0], done);
        int allowance = walkTicks(2 * (field.distance(start[0], start[1], goal[0], goal[1]) + 24));
        Legs legs = new Legs();
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(legs.step(() -> {
                    assertGoalGroundNotBuilt(helper, walker, asked);
                    walker.goTo(asked, false);
                    walker.allow(allowance);
                }))
                .thenWaitUntil(legs.waitFor(() -> helper.assertFalse(walker.taken.isEmpty(), "setting off")))
                .thenExecute(legs.step(() -> {
                    NavPath first = walker.following.path();
                    helper.assertTrue(
                            first != null && !first.isPartial(), "the whole way to the lower floor: " + walker.taken);
                    // all of the goal's ground built, the platform with it
                    invokeAt(helper, at[0], at[1], at[2], 16, done);
                }))
                .thenWaitUntil(legs.waitFor(walker::assertEnded))
                .thenExecute(legs.step(() -> {
                    PathFollowingResult result = walker.results.getLast();
                    helper.assertTrue(result.isSuccess(), "ended " + result + " at " + walker.where());
                    helper.assertTrue(
                            Math.abs(walker.body.getY() - (low.y + 2)) < 0.1,
                            "on the platform, the floor" + " nearest the goal: " + walker.where());
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: a goal over two floors — on the nearer once all its ground"
                                    + " was built, at {}; {} path(s)",
                            walker.where(),
                            walker.taken.size());
                }))
                .thenExecute(() -> done[0] = true)
                .thenSucceed();
    }

    /**
     * A goal whose ground is never all built — two and a quarter blocks over a floor at the end of a row of ground built
     * for a walker that builds none, the row stopping a section short of all of it, and asked for before even its floor
     * is built: put on what is built of its ground by the first search after that floor is, it is got to (doc 50 §5.8
     * review D4, V4). Waiting for all of it, the goal would stay where nobody stands, over the floor — beyond the
     * search's own look for ground under a goal, two blocks — and the move end short of it. Then, from sixteen blocks
     * back, the same asked for on the server's own thread: a whole way found, to the goal put on what is built of its
     * ground (D1, V2); there, asked again, already there (V4). And a goal three blocks up, out of reach of putting it on
     * any floor, its ground still not all built: not refused, on this thread or a worker's (V2) — the worker's search
     * gives the way as near as there is one, under it, where the walker stands, and the move ends there
     * {@code BLOCKED | PARTIAL_PATH}; wanting the goal's ground built, it would have ended {@code INVALID_PATH}.
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_unbuilt", timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void getsToAGoalWhoseGroundIsNeverAllBuilt(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        // the goal's column two from the end of its section: the ground round it reaches into the next one
        int originX = helper.absolutePos(BlockPos.ZERO).getX();
        int[] goal = {100 + Math.floorMod(14 - (originX + 100), 16), 63};
        int[] back = {goal[0] - 16, 63};
        double above = 2.25;
        Mazer walker = Mazer.at(helper, field, start, TIMEOUT);
        walker.following.setGenerationRadii(0, 0);
        boolean[] done = {false};
        Vec3 floor = walker.goalAt(goal);
        int[] at = sectionOf(floor);
        buildRow(helper, walker, start, at[0] - 1, done);
        int shortest = field.distance(start[0], start[1], goal[0], goal[1]);
        Legs legs = new Legs();
        int[] count = {0};
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(legs.step(() -> {
                    helper.assertTrue(
                            NavigationSystem.of(helper.getLevel()).section(at[0], at[1], at[2]) == null,
                            "the premise: its floor not built yet");
                    walker.go(goal, above, false);
                    walker.allow(walkTicks(2 * shortest));
                }))
                .thenWaitUntil(legs.waitFor(() -> helper.assertFalse(walker.taken.isEmpty(), "setting off")))
                .thenExecute(legs.step(() -> invokeAt(helper, at[0] - 1, at[1], at[2], 8, done)))
                .thenWaitUntil(legs.waitFor(walker::assertEnded))
                .thenExecute(legs.step(() -> {
                    walker.assertArrived(goal);
                    assertGoalGroundNotBuilt(helper, walker, floor.add(0, above, 0));
                    walker.go(back);
                    walker.allow(walkTicks(32));
                }))
                .thenWaitUntil(legs.waitFor(walker::assertEnded))
                .thenExecute(legs.step(() -> {
                    walker.assertArrived(back);
                    walker.go(goal, above, true);
                    helper.assertFalse(walker.following.hasPartialPath(), "the whole way found on this thread");
                    walker.allow(walkTicks(32));
                }))
                .thenWaitUntil(legs.waitFor(walker::assertEnded))
                .thenExecute(legs.step(() -> {
                    walker.assertArrived(goal);
                    MoveRequestResult again = walker.ai.moveToLocation(floor.add(0, above, 0));
                    helper.assertTrue(
                            again.code() == MoveRequestResult.Code.ALREADY_AT_GOAL,
                            "asked again there," + " already there: " + again);
                    MoveRequestResult high = walker.ai.moveTo(
                            MoveRequest.toLocation(floor.add(0, 3, 0)).setAsyncPathfinding(false));
                    helper.assertTrue(
                            high.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL,
                            "three blocks up," + " asked on this thread: not refused — " + high);
                    walker.ai.stopMovement();
                    high = walker.ai.moveTo(MoveRequest.toLocation(floor.add(0, 3, 0)));
                    helper.assertTrue(
                            high.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL, "nor on a worker: " + high);
                    count[0] = walker.results.size();
                }))
                // ⚠️ waited for: five ticks looked at once held only while the worker's answer came later than that —
                // which it does not, the server's ticks waiting for the workers (doc 50 §5.15)
                .thenWaitUntil(
                        legs.waitFor(() -> helper.assertTrue(walker.results.size() > count[0], "the worker's answer")))
                .thenExecute(legs.step(() -> {
                    PathFollowingResult result = walker.results.getLast();
                    helper.assertTrue(
                            result.code() == PathFollowingResult.Code.BLOCKED
                                    && result.has(PathFollowingResult.PARTIAL_PATH)
                                    && !result.has(PathFollowingResult.INVALID_PATH),
                            "the way under it, and the move ended there as near as it gets — not for want of ground at"
                                    + " its end: " + result);
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: a goal whose ground is never all built, {} over its floor —"
                                    + " got to, and again on the server's thread; {} path(s)",
                            above,
                            walker.taken.size());
                }))
                .thenExecute(() -> done[0] = true)
                .thenSucceed();
    }

    /** The section {@code at} is in: x, y and z. */
    private static int[] sectionOf(Vec3 at) {
        return new int[] {(int) Math.floor(at.x) >> 4, (int) Math.floor(at.y) >> 4, (int) Math.floor(at.z) >> 4};
    }

    /**
     * Ground built along the row of sections from where {@code walker} stands at {@code from} to section {@code last}
     * across, and none past it: an invoker at the middle of each section short of {@code last}, building it and the six
     * beside it — {@code last} built as the one beside the last of them, the one after it never (review D4). For as
     * long as the test runs.
     */
    private static void buildRow(GameTestHelper helper, Mazer walker, int[] from, int last, boolean[] done) {
        int[] start = sectionOf(walker.goalAt(from));
        for (int sx = start[0]; sx < last; sx++) {
            invokeAt(helper, sx, start[1], start[2], 8, done);
        }
    }

    /**
     * An invoker at the middle of section ({@code sx}, {@code sy}, {@code sz}), {@code radius} round it — 8 builds it
     * and the six beside it, not the ones edge to edge — for as long as the test runs.
     */
    private static void invokeAt(GameTestHelper helper, int sx, int sy, int sz, double radius, boolean[] done) {
        long deadline = helper.getLevel().getGameTime() + TIMEOUT + 200;
        Vec3 middle = new Vec3((sx << 4) + 8, (sy << 4) + 8, (sz << 4) + 8);
        NavigationSystem.of(helper.getLevel())
                .addInvoker(NavInvoker.following(
                        () -> middle,
                        radius,
                        radius,
                        () -> !done[0] && helper.getLevel().getGameTime() < deadline));
    }

    /**
     * Asked for again every tick, as a behaviour that chases may, a goal a hundred blocks off whose ground is not built:
     * it gets there, keeping the ground it sees on the way as a move asked for once does (doc 50 §5.8, found reading
     * the review's fixes again). Each ask takes over the search the one before left out — answers land a tick after
     * their asking at the soonest, so cancelled every tick none would ever come; and the search for a goal awaiting its
     * ground, asked for without needing ground at its end, is still the one each ask asks for — taken for another, this
     * walker stood where it was, waiting, for all 1518 of its asks. Its half-second looks never come, each ask starting
     * them again; the ground is kept as each path is taken.
     */
    @GameTest(template = "nav_maze", batch = "navigation_far_asked", timeoutTicks = TIMEOUT)
    @PrefixGameTestTemplate(false)
    public static void getsFarAskedForAgainEveryTick(GameTestHelper helper) {
        NavMaze field = NavMaze.field(42, 2);
        build(helper, field, false);
        int[] start = {8, 63};
        int[] goal = {110, 63};
        Mazer walker = Mazer.asking(helper, field, start, TIMEOUT);
        PathFollowingGameTest.ChasesEveryTick chaser =
                ESEntityRuntime.find(walker.body, PathFollowingGameTest.ChasesEveryTick.class);
        int shortest = field.distance(start[0], start[1], goal[0], goal[1]);
        int[] keptMost = {0};
        helper.onEachTick(() -> keptMost[0] =
                Math.max(keptMost[0], NavigationSystem.of(helper.getLevel()).pinned(walker.following)));
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    assertGoalGroundNotBuilt(helper, walker, walker.goalAt(goal));
                    walker.go(goal);
                    chaser.location = walker.goalAt(goal);
                    walker.allow(walkTicks(2 * shortest));
                })
                .thenWaitUntil(walker::assertGotThere)
                .thenExecute(() -> {
                    chaser.location = null;
                    helper.assertTrue(
                            walker.results.stream().anyMatch(PathFollowingResult::isSuccess),
                            "not there in "
                                    + walkTicks(2 * shortest) + " ticks, after " + chaser.asked + " asks: "
                                    + walker.following.status() + " at " + walker.where());
                    Vec3 aim = walker.goalAt(goal);
                    helper.assertTrue(
                            Math.hypot(walker.body.getX() - aim.x, walker.body.getZ() - aim.z) < 0.6,
                            "and stands at the goal: " + walker.where());
                    helper.assertTrue(
                            walker.taken.stream().anyMatch(t -> t.path().isFrontier()),
                            "it went on into" + " ground not built");
                    helper.assertTrue(keptMost[0] > 0, "it kept the ground it saw on its way");
                    // a hundred blocks back, out of reach of what its invoker keeps: kept by what it saw, though every
                    // ask ended the move before — what one move saw outlives it (review C5, V3)
                    int[] from = sectionOf(walker.goalAt(start));
                    helper.assertTrue(
                            NavigationSystem.of(helper.getLevel()).section(from[0], from[1], from[2]) != null,
                            "the ground where it set off still kept");
                    EntityStudio.LOGGER.info(
                            "[es] nav maze: asked for again every tick — there in {} ticks ({} b/s)"
                                    + " after {} asks, {} paths taken up, {} sections kept at most",
                            walker.walkedTicks(),
                            String.format(
                                    Locale.ROOT, "%.2f", walker.walked() / Math.max(1, walker.walkedTicks()) * 20.0),
                            chaser.asked,
                            walker.taken.size(),
                            keptMost[0]);
                })
                .thenSucceed();
    }

    /** The premise of a test of ground not built yet: the goal's ground is not, as it sets off (review T5). */
    private static void assertGoalGroundNotBuilt(GameTestHelper helper, Mazer walker, Vec3 goal) {
        NavAgent agent = walker.following.agentNow();
        helper.assertTrue(
                agent != null
                        && !PathFollowingComponent.goalGroundBuilt(NavigationSystem.of(helper.getLevel()), goal, agent),
                "the premise: its goal's ground not built yet");
    }

    // ---- the maze's own measures ----

    /**
     * What the tests above hold walkers to, held to answers worked by hand: a long line is found to cross a column it
     * clips only half a block of — which nine samples a segment stepped over (maze review T2) — and how far on a
     * column is entered is counted from the body, never from where its segment starts, and never behind it (T1).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theMazesOwnMeasuresAreExact(GameTestHelper helper) {
        // z = 0.5 + 0.15 (x − 0.5): in column x 10 it is below z 2 only from x 10 to 10.5
        NavPath diagonal = line(0.5, 0.5, 20.5, 3.5);
        int[][] clipped = {{10, 1}};
        helper.assertTrue(NavMaze.crosses(diagonal, 0, 0, clipped), "a column a long line clips half a block of");
        helper.assertTrue(
                Math.abs(NavMaze.enters(diagonal, 1, 0, 0, 0.5, 0.5, clipped) - Math.hypot(9.5, 9.5 * 0.15)) < 1.0E-9,
                "entered where the line comes to x 10");
        helper.assertFalse(NavMaze.crosses(diagonal, 0, 0, new int[][] {{10, 3}}), "but not the column above it");
        NavPath along = line(0.5, 0.5, 20.5, 0.5);
        helper.assertTrue(
                Math.abs(NavMaze.enters(along, 1, 0, 0, 9.7, 0.5, new int[][] {{12, 0}}) - 2.3) < 1.0E-9,
                "from the body, 9.7 along a segment from 0.5: 2.3 on");
        helper.assertTrue(NavMaze.enters(along, 1, 0, 0, 9.7, 0.5, new int[][] {{5, 0}}) < 0, "behind it: never");
        helper.assertTrue(
                NavMaze.enters(along, 1, 0, 0, 9.7, 0.5, new int[][] {{9, 0}}) == 0, "the one it is in: at once");
        helper.succeed();
    }

    private static NavPath line(double ax, double az, double bx, double bz) {
        return new NavPath(
                new double[] {ax, 0, az, bx, 0, bz},
                new byte[] {NavPath.START, NavPath.WALK},
                new float[] {0, 1},
                false,
                0,
                new long[0],
                new long[0]);
    }

    @AfterBatch(batch = BATCH)
    public static void discardWalkers(ServerLevel level) {
        Mazer.discardAll();
    }

    // ⚠️ each far test a batch of its own: run side by side, a walker's built ground — and what it keeps of it —
    // reached
    // into the next test's slot, and one test's "nothing built there yet" was another's ground (review T5)

    @AfterBatch(batch = "navigation_far_maze")
    public static void discardFarMazeWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_wall")
    public static void discardFarWallWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_walled")
    public static void discardFarWalledWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_air")
    public static void discardFarAirWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_near")
    public static void discardFarNearWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_asked")
    public static void discardFarAskedWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_hold")
    public static void discardFarHoldWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_unbuilt")
    public static void discardFarUnbuiltWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_hold_cap")
    public static void discardFarHoldCapWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_floors")
    public static void discardFarFloorsWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = "navigation_far_hold_round")
    public static void discardFarHoldRoundWalker(ServerLevel level) {
        Mazer.discardAll();
    }

    // ---- the maze ----

    /**
     * Builds {@code maze} in the template — solid ground under it — and, when {@code covered}, an invoker over all of
     * it for as long as the test runs, so its ground is built before anybody asks.
     */
    static NavMaze build(GameTestHelper helper, NavMaze maze, boolean covered) {
        for (int x = 0; x < maze.size; x++) {
            for (int z = 0; z < maze.size; z++) {
                for (int y = 1; y < BASE; y++) {
                    place(helper, x, y, z, Blocks.STONE.defaultBlockState());
                }
            }
        }
        maze.build((x, y, z, state) -> place(helper, x, BASE + y, z, state));
        if (covered) {
            cover(helper, maze.size);
        }
        return maze;
    }

    /**
     * An invoker over the template's first {@code size} blocks a side for exactly as long as the test runs: its
     * heartbeat is the test's own tick, which stops — pass or fail — when the test ends, so it is not left building
     * ground over the next test's (maze review T6).
     */
    static void cover(GameTestHelper helper, int size) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        Vec3 middle = new Vec3(origin.getX() + size / 2.0, origin.getY() + BASE, origin.getZ() + size / 2.0);
        double radius = size * 0.75 + 8;
        long[] beat = {level.getGameTime()};
        helper.onEachTick(() -> beat[0] = level.getGameTime());
        NavigationSystem.of(level)
                .addInvoker(NavInvoker.following(
                        () -> middle, radius, radius + 16, () -> level.getGameTime() - beat[0] <= HEARTBEAT));
    }

    /** A block set with no neighbour told — stairs keep the shape they were given, and nothing is knocked off. */
    private static void place(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.getLevel()
                .setBlock(
                        helper.absolutePos(new BlockPos(x, y, z)),
                        state,
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** A wall built in column {@code column}, floor to top, as a player would — and in the plan. */
    private static void shut(GameTestHelper helper, NavMaze maze, int[] column) {
        for (int y = BASE; y <= BASE + NavMaze.WALL_HEIGHT; y++) {
            helper.setBlock(new BlockPos(column[0], y, column[1]), Blocks.STONE_BRICKS);
        }
        maze.close(column[0], column[1]);
    }

    /** Column {@code column} opened, its floor level with {@code like}'s — and in the plan. */
    private static void open(GameTestHelper helper, NavMaze maze, int[] column, int[] like) {
        maze.openLike(column[0], column[1], like[0], like[1]);
        int h = maze.heightAt(column[0], column[1]);
        for (int y = BASE; y <= BASE + NavMaze.WALL_HEIGHT; y++) {
            helper.setBlock(
                    new BlockPos(column[0], y, column[1]),
                    y <= BASE + h ? maze.floorAt(column[0], column[1]) : Blocks.AIR.defaultBlockState());
        }
    }

    /** How long walking {@code blocks} may take: half again as long as at full speed, and five seconds more. */
    private static int walkTicks(int blocks) {
        return (int) (blocks / SPEED * 20 * 1.5) + 100;
    }

    /**
     * How long a walk through ground not built yet may take: as long as walking as far as it goes before it gives up —
     * eight times the way to its goal across, and 128 blocks more (doc 50 §5.8) — may.
     */
    private static int exploreTicks(Mazer walker, int[] goal) {
        return walkTicks((int) Math.ceil(8 * Math.hypot(goal[0] - walker.startX, goal[1] - walker.startZ) + 128));
    }

    private static void log(GameTestHelper helper, String what, NavMaze maze, Mazer walker, int shortest) {
        NavPath first = walker.taken.getFirst().path();
        EntityStudio.LOGGER.info(
                "[es] nav maze: {} — {}; the shortest way {} blocks; set off on {} blocks ({} nodes"
                        + " expanded, {} points); {} path(s) taken up: {}; there in {} ticks ({} b/s)",
                what,
                maze.describe(),
                shortest,
                String.format(Locale.ROOT, "%.1f", first.length()),
                first.explored(),
                first.size(),
                walker.taken.size(),
                walker.taken,
                walker.walkedTicks(),
                String.format(Locale.ROOT, "%.2f", walker.walked() / Math.max(1, walker.walkedTicks()) * 20.0));
    }

    // ---- the walker ----

    /**
     * The legs of a test with more than one, stopped at the first that fails: GameTest goes on with the steps after a
     * failed one in the same tick and says the last failure (testing lessons 41) — a later leg, run on what the failed
     * one left, would be the one reported (review V8).
     */
    static final class Legs {
        private boolean failed;

        /** A step that runs only while none before it failed. */
        Runnable step(Runnable body) {
            return () -> {
                if (failed) {
                    return;
                }
                try {
                    body.run();
                } catch (RuntimeException e) {
                    failed = true;
                    throw e;
                }
            };
        }

        /** A wait, over at once when a step before it failed. */
        Runnable waitFor(Runnable condition) {
            return () -> {
                if (!failed) {
                    condition.run();
                }
            };
        }
    }

    /** A body that walks where it is sent, and what it did on the way. */
    static final class Mazer {
        /** Every walker made in the batch running: a failed test leaves its own standing, and they go when it ends. */
        private static final List<Mazer> MADE = new ArrayList<>();

        final GameTestHelper helper;
        final NavMaze maze;
        final StudioLivingEntity body;
        final AIControllerComponent ai;
        final PathFollowingComponent following;
        final int startX;
        final int startZ;
        /** Its test's time out, which no allowance may run past. */
        private final int timeout;

        final List<PathFollowingResult> results = new ArrayList<>();
        /** Every path of its own it took up, in order. */
        final List<Taken> taken = new ArrayList<>();

        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        private double walked;
        private long setOff = -1;
        private long setOffTick;
        private long arrivedAt = -1;
        private int marked;
        private int count;
        private int allowed = Integer.MAX_VALUE;
        private double lastX;
        private double lastZ;
        /** The path it was walking last tick, the point on it it was walking to, and its feet — kept, said only if given up. */
        @Nullable
        private NavPath lastPath;

        private int lastEnd;
        private double lastFeet;

        /**
         * A path of its own it took up: the game time it did; how much of it lay ahead of the body then, and how much
         * of the one it gave up for it did the tick before (NaN for its first) — both across, from beside the body;
         * and all that said, for a log.
         */
        record Taken(NavPath path, long tick, double ahead, double aheadOfLast, String said) {
            @Override
            public String toString() {
                return said;
            }
        }

        private Mazer(GameTestHelper helper, NavMaze maze, StudioLivingEntity body, int x, int z, int timeout) {
            this.helper = helper;
            this.maze = maze;
            this.body = body;
            this.ai = ESEntityRuntime.find(body, AIControllerComponent.class);
            this.following = ESEntityRuntime.find(body, PathFollowingComponent.class);
            this.startX = x;
            this.startZ = z;
            this.timeout = timeout;
            ai.addMoveCompletedListener((id, result) -> {
                results.add(result);
                arrivedAt = helper.getLevel().getGameTime();
            });
        }

        static Mazer at(GameTestHelper helper, NavMaze maze, int[] column) {
            return at(helper, maze, column, TIMEOUT);
        }

        static Mazer at(GameTestHelper helper, NavMaze maze, int[] column, int timeout) {
            Mazer walker = spawn(helper, maze, column, timeout, false);
            helper.onEachTick(walker::tick);
            return walker;
        }

        /**
         * One that asks for its move again every tick, from its own tick as a behaviour that chases would — what it
         * asks for is its {@link PathFollowingGameTest.ChasesEveryTick}'s to say.
         */
        static Mazer asking(GameTestHelper helper, NavMaze maze, int[] column, int timeout) {
            Mazer walker = spawn(helper, maze, column, timeout, true);
            helper.onEachTick(walker::tick);
            return walker;
        }

        /**
         * One with nothing done for it each tick — what it did on the way is not kept — for the bench, so that what a
         * tick costs with it walking is its own (maze review T4).
         */
        static Mazer untracked(GameTestHelper helper, NavMaze maze, int[] column) {
            return spawn(helper, maze, column, TIMEOUT, false);
        }

        private static Mazer spawn(GameTestHelper helper, NavMaze maze, int[] column, int timeout, boolean asks) {
            // a block over its floor, to fall onto whatever lies on it — never inside a carpet or snow (maze review
            // T12)
            int y = BASE + (int) Math.floor(maze.stand(column[0], column[1])) + 1;
            StudioLivingEntity body =
                    helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(column[0], y, column[1]));
            if (asks) {
                PathFollowingGameTest.ChasesEveryTick.register();
            }
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Mazer");
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
                if (asks) {
                    // before the nav mover, so the move it asks for is the one followed that same tick
                    root.addComponent(new PathFollowingGameTest.ChasesEveryTick());
                }
                root.addComponent(new NavMoverComponent());
                return root;
            });
            Mazer walker = new Mazer(helper, maze, body, column[0], column[1], timeout);
            MADE.add(walker);
            return walker;
        }

        /** Every walker the batch made that still stands, gone. */
        static void discardAll() {
            for (Mazer walker : MADE) {
                if (!walker.body.isRemoved()) {
                    walker.body.discard();
                }
            }
            MADE.clear();
        }

        private void tick() {
            if (body.isRemoved()) {
                return;
            }
            NavPath path = following.path();
            boolean moving =
                    path != null && following.isFollowingOwnPath() && following.status() == PathFollowingStatus.MOVING;
            if (moving && (taken.isEmpty() || taken.getLast().path() != path)) {
                long now = helper.getLevel().getGameTime();
                taken.add(new Taken(
                        path,
                        now,
                        ahead(path, following.currentSegmentEnd(), body.getX(), body.getZ()),
                        lastPath == null ? Double.NaN : ahead(lastPath, lastEnd, lastX, lastZ),
                        String.format(
                                Locale.ROOT,
                                "%s%.0f blocks from %s at tick %d%s",
                                path.isPartial() ? "partial " : "",
                                path.length(),
                                where(),
                                now - Math.max(0, setOff),
                                lastPath == null
                                        ? ""
                                        : " (the one before was on " + segment(lastPath, lastEnd, lastFeet) + ")")));
            }
            if (moving) {
                lastPath = path;
                lastEnd = following.currentSegmentEnd();
                lastFeet = body.getY();
            }
            if (setOff >= 0) {
                lowest = Math.min(lowest, body.getY());
                highest = Math.max(highest, body.getY());
                walked += Math.hypot(body.getX() - lastX, body.getZ() - lastZ);
            }
            lastX = body.getX();
            lastZ = body.getZ();
        }

        /** How much of {@code path} lies ahead of a body at (x, z) walking to its point {@code end}, across. */
        static double ahead(NavPath path, int end, double x, double z) {
            if (path.size() < 2) {
                return 0;
            }
            int to = Math.clamp(end, 1, path.size() - 1);
            double dx = path.x(to) - path.x(to - 1);
            double dz = path.z(to) - path.z(to - 1);
            double ahead = Math.hypot(dx, dz) * (1 - NavMaze.beside(path.x(to - 1), path.z(to - 1), dx, dz, x, z));
            for (int i = to + 1; i < path.size(); i++) {
                ahead += Math.hypot(path.x(i) - path.x(i - 1), path.z(i) - path.z(i - 1));
            }
            return ahead;
        }

        /** Segment {@code end} of {@code path}, and where the feet were on it, said in the maze's terms. */
        private String segment(NavPath path, int end, double feet) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            int to = Math.min(end, path.size() - 1);
            int from = Math.max(0, to - 1);
            return String.format(
                    Locale.ROOT,
                    "%s (%.1f, %.2f, %.1f) → %s (%.1f, %.2f, %.1f), feet %.2f",
                    NavPath.kindName(path.kind(from)),
                    path.x(from) - origin.getX(),
                    path.y(from) - origin.getY() - BASE,
                    path.z(from) - origin.getZ(),
                    NavPath.kindName(path.kind(to)),
                    path.x(to) - origin.getX(),
                    path.y(to) - origin.getY() - BASE,
                    path.z(to) - origin.getZ(),
                    feet - origin.getY() - BASE);
        }

        /** Standing, its own ground built, and nothing left to build. */
        void ready() {
            NavigationSystem system = NavigationSystem.of(helper.getLevel());
            helper.assertTrue(body.onGround(), "not standing yet");
            // ⚠️ the region graph's coarse levels made too: still being made, they are the workers' — and a walker's
            // first
            // ask, waited for a second of the GameTest server's fast ticks, can come after them (doc 50 §5.12)
            helper.assertTrue(system.isHierarchySettled(), "still building: " + system.stats());
            helper.assertTrue(
                    system.section(body.getBlockX() >> 4, body.getBlockY() >> 4, body.getBlockZ() >> 4) != null,
                    "its own section not built");
        }

        void go(int[] goal) {
            go(goal, 0);
        }

        /** Sent to column {@code goal}, asked for a place {@code above} blocks over where a body stands there. */
        void go(int[] goal, double above) {
            go(goal, above, false);
        }

        /** The same, its way found on the server's own thread when {@code onThisThread} — Unreal's, as it does. */
        void go(int[] goal, double above, boolean onThisThread) {
            goTo(goalAt(goal).add(0, above, 0), onThisThread);
        }

        /** Sent to {@code to}, wherever that is. */
        void goTo(Vec3 to, boolean onThisThread) {
            count = results.size();
            setOff = helper.getLevel().getGameTime();
            setOffTick = helper.getTick();
            lastX = body.getX();
            lastZ = body.getZ();
            MoveRequestResult asked = onThisThread
                    ? ai.moveTo(MoveRequest.toLocation(to).setAsyncPathfinding(false))
                    : ai.moveToLocation(to);
            helper.assertTrue(asked.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL, "asked, answered " + asked);
        }

        /** Gives it {@code ticks} from setting off to get there — within what is left of its test's time. */
        void allow(int ticks) {
            allowed = ticks;
            helper.assertTrue(
                    setOffTick + ticks < timeout,
                    "an allowance the test's time out leaves room for: " + ticks + " ticks from tick " + setOffTick
                            + " of " + timeout);
        }

        /**
         * Gives it as long as walking what it has walked and the maze's own shortest way on from where it stands to
         * {@code goal} may take.
         */
        void allowTo(int[] goal) {
            int[] at = column();
            int left = maze.distance(at[0], at[1], goal[0], goal[1]);
            helper.assertTrue(left >= 0, "a way on from " + where());
            allow(walkTicks((int) Math.ceil(walked) + left));
        }

        /** For a wait: done once the move has ended — or its allowance has gone by, which the next step says. */
        void assertEnded() {
            helper.assertTrue(ended() || helper.getLevel().getGameTime() - setOff > allowed, "walking");
        }

        /**
         * For a wait on one asked again and again, whose every move but its last ends replaced: done once one has got
         * there — or its allowance has gone by.
         */
        void assertGotThere() {
            helper.assertTrue(
                    results.stream().anyMatch(PathFollowingResult::isSuccess)
                            || helper.getLevel().getGameTime() - setOff > allowed,
                    "walking");
        }

        boolean ended() {
            return results.size() > count;
        }

        void assertArrived(int[] goal) {
            helper.assertTrue(
                    ended(),
                    "not there in " + allowed + " ticks: " + following.status() + " at " + where() + ", going to "
                            + goal[0] + ", " + goal[1]);
            PathFollowingResult result = results.getLast();
            helper.assertTrue(
                    result.isSuccess(),
                    "ended " + result + " at " + where() + ", going to " + goal[0] + ", " + goal[1]);
            Vec3 aim = goalAt(goal);
            helper.assertTrue(
                    Math.hypot(body.getX() - aim.x, body.getZ() - aim.z) < 0.6,
                    "and stands at the goal " + goal[0] + ", " + goal[1] + ": " + where() + ", ended " + result);
        }

        /** Where a body stands in column {@code goal}: its middle, on its floor. */
        Vec3 goalAt(int[] goal) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return new Vec3(
                    origin.getX() + goal[0] + 0.5,
                    origin.getY() + BASE + maze.stand(goal[0], goal[1]),
                    origin.getZ() + goal[1] + 0.5);
        }

        /** How far it has walked since setting off, across the ground. */
        double walked() {
            return walked;
        }

        long walkedTicks() {
            return (arrivedAt < 0 ? helper.getLevel().getGameTime() : arrivedAt) - setOff;
        }

        /** Counts the paths taken up from now. */
        void mark() {
            marked = taken.size();
        }

        int pathsSinceMark() {
            return taken.size() - marked;
        }

        Taken firstSinceMark() {
            return taken.get(marked);
        }

        /** The column it stands in, in the maze's terms. */
        int[] column() {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return new int[] {body.getBlockX() - origin.getX(), body.getBlockZ() - origin.getZ()};
        }

        String where() {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return String.format(
                    Locale.ROOT,
                    "(%.2f, %.2f, %.2f)",
                    body.getX() - origin.getX(),
                    body.getY() - origin.getY() - BASE,
                    body.getZ() - origin.getZ());
        }

        /**
         * A passage — a gap knocked through between two rooms — that the path it is on comes into {@code ahead} blocks
         * or more on from it, whose shutting leaves a way round it. ⚠️ The path's, not the maze's own shortest way: of
         * two ways as short, the search may well take the other, and a wall across the one it is not on changes nothing
         * it would notice.
         */
        @Nullable
        int[][] passageAhead(int[] goal, int ahead) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return maze.passageOnPath(
                    following.path(),
                    following.currentSegmentEnd(),
                    origin.getX(),
                    origin.getZ(),
                    body.getX(),
                    body.getZ(),
                    ahead,
                    column(),
                    goal);
        }

        /** How far on along the path it is on it comes into {@code columns}; −1 if it never does. */
        double enters(int[][] columns) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return NavMaze.enters(
                    following.path(),
                    following.currentSegmentEnd(),
                    origin.getX(),
                    origin.getZ(),
                    body.getX(),
                    body.getZ(),
                    columns);
        }

        /** Whether {@code path} comes into any of {@code columns} anywhere. */
        boolean crosses(NavPath path, int[][] columns) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return NavMaze.crosses(path, origin.getX(), origin.getZ(), columns);
        }

        /**
         * A shut gap between two rooms that, opened, saves {@code saving} blocks or more from where it stands to
         * {@code goal} — and lies in ground the path it follows runs over, which is what it looks at again.
         */
        @Nullable
        int[][] shortcut(int[] goal, int saving) {
            int[] at = column();
            int now = maze.distance(at[0], at[1], goal[0], goal[1]);
            NavPath path = following.path();
            if (path == null) {
                return null;
            }
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            int[][] best = null;
            int bestSaved = saving - 1;
            for (int[][] passage : maze.shutPassages()) {
                // far enough on that it is not walked past before the new path comes
                if (Math.max(Math.abs(passage[0][0] - at[0]), Math.abs(passage[0][1] - at[1])) < 6) {
                    continue;
                }
                long key = NavSection.key(
                        (origin.getX() + passage[0][0]) >> 4,
                        (origin.getY() + BASE + 1) >> 4,
                        (origin.getZ() + passage[0][1]) >> 4);
                boolean onPath = false;
                for (int i = 0; i < path.sectionCount(); i++) {
                    onPath |= path.sectionKey(i) == key;
                }
                if (!onPath) {
                    continue;
                }
                NavMaze with = maze.copy();
                for (int[] column : passage) {
                    with.openLike(column[0], column[1], column[0], column[1]);
                }
                int saved = now - with.distance(at[0], at[1], goal[0], goal[1]);
                if (saved > bestSaved) {
                    bestSaved = saved;
                    best = passage;
                }
            }
            return best;
        }

        /** The column of the room next to a shut gap's column — any open one beside it. */
        int[] neighbourRoomColumn(int[] column) {
            int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : around) {
                if (maze.isOpen(column[0] + d[0], column[1] + d[1])) {
                    return new int[] {column[0] + d[0], column[1] + d[1]};
                }
            }
            return column;
        }
    }
}
