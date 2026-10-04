package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;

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
 *   <li>to a goal far beyond the ground built round it (navigation is built only near what finds paths);</li>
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
    private static final String FAR_BATCH = "navigation_maze_far";
    /**
     * Each test's time out — more than any walk's own allowance ({@link Mazer#allow}), which is checked against it, so
     * a walker that does not get there is reported as that, not as a time out.
     */
    static final int TIMEOUT = 4000;
    private static final int FAR_TIMEOUT = 6000;
    /** The maze's floor base in the template; solid ground under it down to y 1, so a pit dug in it has a bottom. */
    static final int BASE = 4;
    /** A walk's speed, blocks a second: the humanoid agent's. */
    private static final double SPEED = 4.317;
    /** How long a test's invoker outlives the last tick of its test. */
    private static final int HEARTBEAT = 20;

    private NavigationMazeGameTest() {
    }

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
                    helper.assertTrue(Math.abs(first.length() - shortest) < 0.01, String.format(Locale.ROOT,
                            "set off on the shortest way: %.2f blocks, the maze's own is %d", first.length(), shortest));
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
                    helper.assertTrue(!walker.crosses(taken.path(), wall[0]),
                            "the new way does not go through the wall: " + taken);
                    EntityStudio.LOGGER.info("[es] nav maze: a wall across its way {} blocks ahead — a new path {} ticks"
                            + " after", String.format(Locale.ROOT, "%.1f", ahead[0]), latency);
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
                    String said = String.format(Locale.ROOT, "%.1f blocks of its new way ahead of it, %.1f of the one"
                                    + " it gave up; the maze's own %d before the wall came down, %d after", taken.ahead(),
                            taken.aheadOfLast(), before[0], before[1]);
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
                    helper.assertTrue(!walker.crosses(walker.firstSinceMark().path(), pit[0]),
                            "the new way does not go over the pit: " + walker.firstSinceMark());
                    EntityStudio.LOGGER.info("[es] nav maze: a pit dug across its way {} blocks ahead — a new path {}"
                                    + " ticks after", String.format(Locale.ROOT, "%.1f", ahead[0]),
                            walker.firstSinceMark().tick() - dug[0]);
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    helper.assertTrue(walker.lowest >= helper.absolutePos(BlockPos.ZERO).getY() + BASE + 0.5,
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
                    walker.allow(walkTicks((int) Math.ceil(walker.walked()) + Math.max(maze.distance(at[0], at[1],
                            goal[0], goal[1]), shut.distance(at[0], at[1], goal[0], goal[1]))) + 160);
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
                    helper.assertTrue(taken >= 1 && taken <= toggles[0] + 6, "paths taken up while it came and went: "
                            + taken + " for " + toggles[0] + " changes — at least one, and one a look at most, not one"
                            + " a tick");
                    EntityStudio.LOGGER.info("[es] nav maze: a wall built and knocked down {} times — {} paths taken up",
                            toggles[0], taken);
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
                    for (int[][] passage : new int[][][]{left, top}) {
                        for (int[] column : passage) {
                            shut(helper, maze, column);
                        }
                    }
                    int[] at = walker.column();
                    helper.assertTrue(maze.distance(at[0], at[1], goal[0], goal[1]) < 0, "the goal is out of reach now");
                    nearest[0] = maze.nearestReachable(at[0], at[1], goal[0], goal[1]);
                    // wherever the nearest place is, no walk from here is longer than this
                    walker.allow(walkTicks((int) Math.ceil(walker.walked()) + maze.farthest(at[0], at[1])));
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    helper.assertTrue(walker.ended(), "still going, " + walker.following.status() + " at "
                            + walker.where() + " — not ended at the end of what it could reach");
                    PathFollowingResult result = walker.results.getLast();
                    helper.assertTrue(result.code() == PathFollowingResult.Code.BLOCKED
                            && result.has(PathFollowingResult.PARTIAL_PATH), "ended at the partial path's end: " + result);
                    Vec3 aim = walker.goalAt(goal);
                    double off = Math.hypot(walker.body.getX() - aim.x, walker.body.getZ() - aim.z);
                    // the nearest column middle there is a way to, and a stride for where in it the body stops
                    String said = String.format(Locale.ROOT, "%.1f blocks off, the nearest there is a way to %.1f",
                            off, nearest[0]);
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
                    helper.assertTrue(walker.highest - walker.lowest >= 1.9, String.format(Locale.ROOT,
                            "up and down on its way: from %.2f to %.2f", walker.lowest, walker.highest));
                    NavPath first = walker.taken.getFirst().path();
                    // a tenth over: the search weighs a jump and a stair dearer than a step, and straightening cuts
                    // corners the maze's own count goes round
                    helper.assertTrue(first.length() <= shortest * 1.1, String.format(Locale.ROOT, "by a way not much"
                            + " longer than the shortest: %.1f blocks, the maze's own %d", first.length(), shortest));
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
            if (fromRoom == toRoom || rooms.contains(fromRoom) || rooms.contains(toRoom)
                    || maze.distance(from[0], from[1], to[0], to[1]) < 20) {
                continue;   // somewhere worth walking to, and nobody else's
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
                        ends.append(result == null ? "still " + walker.following.status() + " at " + walker.where()
                                : result).append(' ');
                    }
                    EntityStudio.LOGGER.info("[es] nav maze: twelve walkers — {} arrived; {}", arrived, ends);
                    helper.assertTrue(arrived >= 11, "nine in ten or more got there: " + arrived + " — " + ends);
                })
                .thenSucceed();
    }

    // ---- far beyond the ground built round it ----

    /**
     * A goal far beyond the ground built round the walker (navigation is built within 32 blocks of what finds paths,
     * doc 50 §4.13 ③): its first path stops where the built ground does, it walks to that end and the ground is built
     * on round it as it goes, and the next path reaches further — until one reaches the goal.
     *
     * <p>⚠️ Not required: today the move is refused at once, as Unreal's is with no navigation round the goal, and
     * what it should do instead waits on the user (doc 50 §5.7). Required, it would turn every run red and hide what
     * else went red with it (maze review T7).
     */
    @GameTest(template = "nav_maze", batch = FAR_BATCH, timeoutTicks = FAR_TIMEOUT, required = false)
    @PrefixGameTestTemplate(false)
    public static void reachesAGoalFarBeyondTheGroundBuiltRoundIt(GameTestHelper helper) {
        NavMaze maze = build(helper, NavMaze.generate(30, 1, 0x5EED_0009L, 0.2, false), false);
        Mazer walker = Mazer.at(helper, maze, maze.room(0, 0), FAR_TIMEOUT);
        int[] goal = maze.room(29, 29);
        int shortest = maze.distance(walker.startX, walker.startZ, goal[0], goal[1]);
        helper.startSequence()
                .thenWaitUntil(walker::ready)
                .thenExecute(() -> {
                    walker.go(goal);
                    // and half a minute more, for the ground being built on ahead of it
                    walker.allow(walkTicks(shortest) + 600);
                })
                .thenWaitUntil(walker::assertEnded)
                .thenExecute(() -> {
                    walker.assertArrived(goal);
                    helper.assertTrue(walker.taken.getFirst().path().isPartial(), "its first path stopped where the"
                            + " built ground did: " + walker.taken);
                    helper.assertTrue(walker.taken.size() > 1, "and others reached further: " + walker.taken);
                    log(helper, "far beyond the ground built round it", maze, walker, shortest);
                })
                .thenSucceed();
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
        helper.assertTrue(Math.abs(NavMaze.enters(diagonal, 1, 0, 0, 0.5, 0.5, clipped) - Math.hypot(9.5, 9.5 * 0.15))
                < 1.0E-9, "entered where the line comes to x 10");
        helper.assertFalse(NavMaze.crosses(diagonal, 0, 0, new int[][]{{10, 3}}), "but not the column above it");
        NavPath along = line(0.5, 0.5, 20.5, 0.5);
        helper.assertTrue(Math.abs(NavMaze.enters(along, 1, 0, 0, 9.7, 0.5, new int[][]{{12, 0}}) - 2.3) < 1.0E-9,
                "from the body, 9.7 along a segment from 0.5: 2.3 on");
        helper.assertTrue(NavMaze.enters(along, 1, 0, 0, 9.7, 0.5, new int[][]{{5, 0}}) < 0, "behind it: never");
        helper.assertTrue(NavMaze.enters(along, 1, 0, 0, 9.7, 0.5, new int[][]{{9, 0}}) == 0, "the one it is in: at once");
        helper.succeed();
    }

    private static NavPath line(double ax, double az, double bx, double bz) {
        return new NavPath(new double[]{ax, 0, az, bx, 0, bz}, new byte[]{NavPath.START, NavPath.WALK},
                new float[]{0, 1}, false, 0, new long[0], new long[0]);
    }

    @AfterBatch(batch = BATCH)
    public static void discardWalkers(ServerLevel level) {
        Mazer.discardAll();
    }

    @AfterBatch(batch = FAR_BATCH)
    public static void discardFarWalker(ServerLevel level) {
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
        NavigationSystem.of(level).addInvoker(NavInvoker.following(() -> middle, radius, radius + 16,
                () -> level.getGameTime() - beat[0] <= HEARTBEAT));
    }

    /** A block set with no neighbour told — stairs keep the shape they were given, and nothing is knocked off. */
    private static void place(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, y, z)), state,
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
            helper.setBlock(new BlockPos(column[0], y, column[1]),
                    y <= BASE + h ? maze.floorAt(column[0], column[1]) : Blocks.AIR.defaultBlockState());
        }
    }

    /** How long walking {@code blocks} may take: half again as long as at full speed, and five seconds more. */
    private static int walkTicks(int blocks) {
        return (int) (blocks / SPEED * 20 * 1.5) + 100;
    }

    private static void log(GameTestHelper helper, String what, NavMaze maze, Mazer walker, int shortest) {
        NavPath first = walker.taken.getFirst().path();
        EntityStudio.LOGGER.info("[es] nav maze: {} — {}; the shortest way {} blocks; set off on {} blocks ({} nodes"
                        + " expanded, {} points); {} path(s) taken up: {}; there in {} ticks ({} b/s)", what,
                maze.describe(), shortest, String.format(Locale.ROOT, "%.1f", first.length()), first.explored(),
                first.size(), walker.taken.size(), walker.taken, walker.walkedTicks(), String.format(Locale.ROOT,
                        "%.2f", walker.walked() / Math.max(1, walker.walkedTicks()) * 20.0));
    }

    // ---- the walker ----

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
            Mazer walker = spawn(helper, maze, column, timeout);
            helper.onEachTick(walker::tick);
            return walker;
        }

        /**
         * One with nothing done for it each tick — what it did on the way is not kept — for the bench, so that what a
         * tick costs with it walking is its own (maze review T4).
         */
        static Mazer untracked(GameTestHelper helper, NavMaze maze, int[] column) {
            return spawn(helper, maze, column, TIMEOUT);
        }

        private static Mazer spawn(GameTestHelper helper, NavMaze maze, int[] column, int timeout) {
            // a block over its floor, to fall onto whatever lies on it — never inside a carpet or snow (maze review T12)
            int y = BASE + (int) Math.floor(maze.stand(column[0], column[1])) + 1;
            StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(column[0], y,
                    column[1]));
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Mazer");
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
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
            boolean moving = path != null && following.isFollowingOwnPath()
                    && following.status() == PathFollowingStatus.MOVING;
            if (moving && (taken.isEmpty() || taken.getLast().path() != path)) {
                long now = helper.getLevel().getGameTime();
                taken.add(new Taken(path, now, ahead(path, following.currentSegmentEnd(), body.getX(), body.getZ()),
                        lastPath == null ? Double.NaN : ahead(lastPath, lastEnd, lastX, lastZ),
                        String.format(Locale.ROOT, "%s%.0f blocks from %s at tick %d%s", path.isPartial() ? "partial "
                                        : "", path.length(), where(), now - Math.max(0, setOff), lastPath == null ? ""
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
            return String.format(Locale.ROOT, "%s (%.1f, %.2f, %.1f) → %s (%.1f, %.2f, %.1f), feet %.2f",
                    NavPath.kindName(path.kind(from)), path.x(from) - origin.getX(),
                    path.y(from) - origin.getY() - BASE, path.z(from) - origin.getZ(), NavPath.kindName(path.kind(to)),
                    path.x(to) - origin.getX(), path.y(to) - origin.getY() - BASE, path.z(to) - origin.getZ(),
                    feet - origin.getY() - BASE);
        }

        /** Standing, its own ground built, and nothing left to build. */
        void ready() {
            NavigationSystem system = NavigationSystem.of(helper.getLevel());
            helper.assertTrue(body.onGround(), "not standing yet");
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
            helper.assertTrue(system.section(body.getBlockX() >> 4, body.getBlockY() >> 4, body.getBlockZ() >> 4)
                    != null, "its own section not built");
        }

        void go(int[] goal) {
            count = results.size();
            setOff = helper.getLevel().getGameTime();
            setOffTick = helper.getTick();
            lastX = body.getX();
            lastZ = body.getZ();
            MoveRequestResult asked = ai.moveToLocation(goalAt(goal));
            helper.assertTrue(asked.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL, "asked, answered " + asked);
        }

        /** Gives it {@code ticks} from setting off to get there — within what is left of its test's time. */
        void allow(int ticks) {
            allowed = ticks;
            helper.assertTrue(setOffTick + ticks < timeout, "an allowance the test's time out leaves room for: "
                    + ticks + " ticks from tick " + setOffTick + " of " + timeout);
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

        boolean ended() {
            return results.size() > count;
        }

        void assertArrived(int[] goal) {
            helper.assertTrue(ended(), "not there in " + allowed + " ticks: " + following.status() + " at " + where()
                    + ", going to " + goal[0] + ", " + goal[1]);
            PathFollowingResult result = results.getLast();
            helper.assertTrue(result.isSuccess(), "ended " + result + " at " + where() + ", going to "
                    + goal[0] + ", " + goal[1]);
            Vec3 aim = goalAt(goal);
            helper.assertTrue(Math.hypot(body.getX() - aim.x, body.getZ() - aim.z) < 0.6,
                    "and stands at the goal: " + where());
        }

        /** Where a body stands in column {@code goal}: its middle, on its floor. */
        Vec3 goalAt(int[] goal) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return new Vec3(origin.getX() + goal[0] + 0.5, origin.getY() + BASE + maze.stand(goal[0], goal[1]),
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
            return new int[]{body.getBlockX() - origin.getX(), body.getBlockZ() - origin.getZ()};
        }

        String where() {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return String.format(Locale.ROOT, "(%.2f, %.2f, %.2f)", body.getX() - origin.getX(),
                    body.getY() - origin.getY() - BASE, body.getZ() - origin.getZ());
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
            return maze.passageOnPath(following.path(), following.currentSegmentEnd(), origin.getX(), origin.getZ(),
                    body.getX(), body.getZ(), ahead, column(), goal);
        }

        /** How far on along the path it is on it comes into {@code columns}; −1 if it never does. */
        double enters(int[][] columns) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            return NavMaze.enters(following.path(), following.currentSegmentEnd(), origin.getX(), origin.getZ(),
                    body.getX(), body.getZ(), columns);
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
                long key = NavSection.key((origin.getX() + passage[0][0]) >> 4, (origin.getY() + BASE + 1) >> 4,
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
                    return new int[]{column[0] + d[0], column[1] + d[1]};
                }
            }
            return column;
        }
    }
}
