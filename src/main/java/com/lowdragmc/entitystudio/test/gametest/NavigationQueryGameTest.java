package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavLocation;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathSmoother;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The questions navigation answers, in a real level (doc 50 G2) — Unreal's {@code FindPathSync},
 * {@code FindPathAsync} and its abort, {@code TestPathSync}, {@code GetPathLength}, {@code ProjectPointToNavigation},
 * {@code GetRandomReachablePointInRadius} and {@code NavigationRaycast}, over sections the workers built from real
 * blocks: a room whose only way in is a door, and a platform whose only way up for a body that cannot jump is a
 * stair's front.
 */
@GameTestHolder(EntityStudio.MODID)
public final class NavigationQueryGameTest {

    /** A body that cannot jump: up a block only by a stair's front. */
    private static final NavAgent PLAIN = NavAgent.HUMANOID.withReach(9, 0, 48);

    private static final String TICKS_BATCH = "navigation_query_ticks";

    private NavigationQueryGameTest() {}

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    private static NavPathQuery query(NavAgent agent, Vec3 from, Vec3 to) {
        return NavPathQuery.of(agent, from.x, from.y, from.z, to.x, to.y, to.z);
    }

    private static void door(GameTestHelper helper, Block door, BlockPos lower) {
        helper.setBlock(
                lower,
                door.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(
                lower.above(),
                door.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 29; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static NavInvoker invoke(GameTestHelper helper, NavigationSystem system, int lifetime) {
        ServerLevel level = helper.getLevel();
        Vec3 centre = at(helper, 16, 4, 16);
        long deadline = level.getGameTime() + lifetime;
        NavInvoker invoker = NavInvoker.following(() -> centre, 40, 64, () -> level.getGameTime() < deadline);
        system.addInvoker(invoker);
        return invoker;
    }

    /** Paths through a door and up a stair, the other questions, and the asynchronous one. */
    @GameTest(template = "nav_area", batch = "navigation_queries", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void navigationAnswersItsQuestions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        floor(helper);
        // a room, walls three high, its only way in an oak door in its west wall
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
        BlockPos doorway = new BlockPos(20, 2, 21);
        door(helper, Blocks.OAK_DOOR, doorway);
        // a platform a block high, a stair at its south edge facing north: walked up from the south
        for (int x = 4; x <= 10; x++) {
            for (int z = 3; z <= 8; z++) {
                helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
            }
        }
        helper.setBlock(
                new BlockPos(7, 2, 9),
                Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));

        NavigationSystem system = NavigationSystem.of(level);
        NavInvoker invoker = invoke(helper, system, 580);
        NavQueryFilter filter = NavQueryFilter.defaults();
        Vec3 outside = at(helper, 15.5, 2, 21.5);
        Vec3 inside = at(helper, 24.5, 2, 21.5);
        NavPathfinder.Result[] async = new NavPathfinder.Result[1];
        long[] asyncId = new long[2];
        long[] answeredId = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> {
                    NavPathfinder.Result through = system.findPathSync(query(NavAgent.HUMANOID, outside, inside));
                    helper.assertTrue(
                            through.status() == NavPathfinder.Status.SUCCESS, "into the room: " + through.status());
                    helper.assertTrue(through.path().count(NavPath.DOOR) == 1, "through its door, opened");
                    NavPath path = through.path();
                    helper.assertTrue(
                            Math.abs(path.x(path.size() - 1) - inside.x) < 1.0E-6
                                    && Math.abs(path.y(path.size() - 1) - inside.y) < 1.0E-6,
                            "to the goal, on its floor");
                    helper.assertTrue(system.testPathSync(query(NavAgent.HUMANOID, outside, inside)), "a path exists");
                    double length = system.pathLength(query(NavAgent.HUMANOID, outside, inside))
                            .orElse(-1);
                    helper.assertTrue(length >= 9.0 && length < 12.0, "about nine blocks long: " + length);

                    NavPathfinder.Result up =
                            system.findPathSync(query(PLAIN, at(helper, 7.5, 2, 14.5), at(helper, 7.5, 3, 5.5)));
                    helper.assertTrue(
                            up.status() == NavPathfinder.Status.SUCCESS
                                    && up.path().count(NavPath.JUMP) == 0,
                            "a body that cannot jump walks up the stair's front: " + up.status());
                    NavPathfinder.Result down = system.findPathSync(query(
                                    PLAIN, at(helper, 7.5, 3, 5.5), at(helper, 7.5, 2, 14.5))
                            .withFilter(
                                    filter.toBuilder().exclude(NavAreas.DROP).build()));
                    helper.assertTrue(
                            down.status() == NavPathfinder.Status.SUCCESS,
                            "and back down it, walked, with drops excluded: " + down.status());

                    NavLocation projected =
                            system.projectPoint(NavAgent.HUMANOID, filter, at(helper, 5.3, 2.4, 14.8), 1, 1);
                    Vec3 floorBelow = at(helper, 5.5, 2, 14.5);
                    helper.assertTrue(
                            projected != null
                                    && Math.abs(projected.y() - floorBelow.y) < 1.0E-6
                                    && Math.abs(projected.x() - floorBelow.x) < 1.0E-6
                                    && Math.abs(projected.z() - floorBelow.z) < 1.0E-6,
                            "a point just above the floor is put on it, at its column's centre: " + projected);

                    NavLocation wander = system.randomReachablePoint(
                            NavAgent.HUMANOID,
                            filter,
                            at(helper, 10.5, 2, 14.5),
                            5,
                            new SplittableRandom(level.getRandom().nextLong()));
                    helper.assertTrue(wander != null, "somewhere to wander to");
                    Vec3 there = new Vec3(wander.x(), wander.y(), wander.z());
                    helper.assertTrue(
                            Math.hypot(there.x - (at(helper, 10.5, 2, 14.5).x), there.z - at(helper, 10.5, 2, 14.5).z)
                                    <= 5.0 + 1.0E-6,
                            "within five blocks across");
                    helper.assertTrue(
                            system.findPathSync(query(NavAgent.HUMANOID, at(helper, 10.5, 2, 14.5), there))
                                            .status()
                                    == NavPathfinder.Status.SUCCESS,
                            "and reachable");

                    NavPathSmoother.Raycast ray = system.raycast(
                            NavAgent.HUMANOID, filter, at(helper, 15.5, 2, 18.5), at(helper, 25.5, 2, 18.5));
                    helper.assertTrue(
                            ray.hit() && Math.abs(ray.x() - at(helper, 19.5, 0, 0).x) < 1.0E-6,
                            "a straight walk at the room's wall stops before it: " + ray);

                    // the listener only notes what it got: an assertion thrown in it would be caught and logged by
                    // the delivery, and the test would only time out
                    asyncId[0] = system.findPathAsync(query(NavAgent.HUMANOID, outside, inside), (id, result) -> {
                        answeredId[0] = id;
                        async[0] = result;
                    });
                    asyncId[1] = system.findPathAsync(query(NavAgent.HUMANOID, outside, inside), (id, result) -> {});
                    helper.assertTrue(
                            asyncId[0] != NavigationSystem.INVALID_QUERY && asyncId[1] != asyncId[0],
                            "each question has its own id");
                    system.abortAsyncFindPath(asyncId[1]);
                })
                .thenWaitUntil(() -> helper.assertTrue(async[0] != null, "waiting for the asynchronous answer"))
                .thenExecute(() -> {
                    helper.assertTrue(answeredId[0] == asyncId[0], "the answer says which question it answers");
                    helper.assertTrue(
                            async[0].status() == NavPathfinder.Status.SUCCESS
                                    && async[0].path().count(NavPath.DOOR) == 1,
                            "the same answer, from a worker");
                })
                // its own step: a failed assertion above leaves the rest of its step undone, and the sequence goes on
                .thenExecute(() -> door(helper, Blocks.IRON_DOOR, doorway))
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "rebuilding"))
                .thenExecute(() -> {
                    // with workers, the abort may have come after a worker took it: then it is answered (Unreal's
                    // rule) — either way nothing of it is left waiting. Never-answered is the inline round's to show.
                    helper.assertTrue(system.pendingQueries() == 0, "nothing left waiting, aborted or answered");
                    NavPathfinder.Result shut = system.findPathSync(query(NavAgent.HUMANOID, outside, inside));
                    helper.assertTrue(
                            shut.status() == NavPathfinder.Status.PARTIAL,
                            "an iron door opens for nobody's hand: " + shut.status());
                    NavPathfinder.Result none = system.findPathSync(
                            query(NavAgent.HUMANOID, outside, inside).withAllowPartialPaths(false));
                    helper.assertTrue(
                            none.status() == NavPathfinder.Status.FAIL && none.path() == null,
                            "with partial paths not allowed, no path at all: " + none.status());
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /**
     * An answer is given in a later server tick than its question — also to a listener that asks again.
     * Asked from inside the level's own tick, as an agent's component asks; then the listener
     * asks the same thing again, and its answer too must wait for a tick after. Once with the workers, once with
     * none (the inline path: two cores or fewer, or the setting at 0).
     *
     * <p>Answered in the same pass, a listener that asks again is answered again and the server thread never gets out
     * (the watchdog kills it); asked from the test's own step instead, an answer comes next tick anyway and this could
     * not fail.
     */
    @GameTest(template = "nav_area", batch = TICKS_BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void anAnswerComesInALaterTickThanItsQuestion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        floor(helper);
        NavigationSystem system = NavigationSystem.of(level);
        NavInvoker invoker = invoke(helper, system, 480);
        Vec3 from = at(helper, 4.5, 2, 4.5);
        Vec3 to = at(helper, 24.5, 2, 24.5);
        Round withWorkers = new Round(system, query(NavAgent.HUMANOID, from, to));
        Round inline = new Round(system, query(NavAgent.HUMANOID, from, to));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenExecute(() -> withWorkers.start(level))
                .thenWaitUntil(() -> helper.assertTrue(withWorkers.done(), "waiting for both answers, with workers"))
                .thenExecute(() -> {
                    withWorkers.check(helper, "with workers");
                    workerThreads().set(0);
                    inline.start(level);
                })
                .thenWaitUntil(() -> helper.assertTrue(inline.done(), "waiting for both answers, inline"))
                .thenExecute(() -> {
                    inline.check(helper, "inline");
                    helper.assertTrue(
                            !inline.abortedAnswered, "inline: a query withdrawn before it started is never answered");
                    workerThreads().set(-1);
                    system.removeInvoker(invoker);
                })
                .thenSucceed();
    }

    /** One round: a question asked in a level tick, and the listener's own question when it is answered. */
    private static final class Round {
        final NavigationSystem system;
        final NavPathQuery query;
        int askedTick = -1;
        int answeredTick = -1;
        int askedAgainTick = -1;
        int answeredAgainTick = -1;
        NavPathfinder.Result first;
        NavPathfinder.Result second;
        boolean abortedAnswered;
        Consumer<LevelTickEvent.Pre> hook;

        Round(NavigationSystem system, NavPathQuery query) {
            this.system = system;
            this.query = query;
        }

        /** Asks from inside the next level tick of {@code level}, before its entities tick. */
        void start(ServerLevel level) {
            hook = event -> {
                if (event.getLevel() != level || askedTick >= 0) {
                    return;
                }
                askedTick = level.getServer().getTickCount();
                system.findPathAsync(query, (id, result) -> {
                    first = result;
                    answeredTick = level.getServer().getTickCount();
                    askedAgainTick = answeredTick;
                    system.findPathAsync(query, (again, secondResult) -> {
                        second = secondResult;
                        answeredAgainTick = level.getServer().getTickCount();
                    });
                });
                // and one withdrawn at once: with no worker it cannot have started, so it is never answered
                long withdrawn = system.findPathAsync(query, (id, result) -> abortedAnswered = true);
                system.abortAsyncFindPath(withdrawn);
            };
            NeoForge.EVENT_BUS.addListener(LevelTickEvent.Pre.class, hook);
        }

        boolean done() {
            if (second != null && hook != null) {
                NeoForge.EVENT_BUS.unregister(hook);
                hook = null;
            }
            return second != null;
        }

        void check(GameTestHelper helper, String how) {
            helper.assertTrue(
                    first.status() == NavPathfinder.Status.SUCCESS && second.status() == NavPathfinder.Status.SUCCESS,
                    how + ": both found the way: " + first.status() + ", " + second.status());
            helper.assertTrue(
                    answeredTick > askedTick,
                    how + ": asked in tick " + askedTick + ", answered in " + answeredTick + " — never the same");
            helper.assertTrue(
                    answeredAgainTick > askedAgainTick,
                    how + ": asked again from the answer in tick " + askedAgainTick + ", answered in "
                            + answeredAgainTick + " — never the same");
        }
    }

    /** The worker count setting — the inline round sets it to 0, and the batch puts it back whatever happened. */
    @SuppressWarnings("unchecked")
    private static ModConfigSpec.IntValue workerThreads() {
        return (ModConfigSpec.IntValue) ESServerConfig.SPEC.getValues().get("navigation.workerThreads");
    }

    @AfterBatch(batch = TICKS_BATCH)
    public static void restoreWorkers(ServerLevel level) {
        workerThreads().set(-1);
    }
}
