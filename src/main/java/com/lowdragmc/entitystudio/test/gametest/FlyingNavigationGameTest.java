package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Bodies that fly, finding their way through the air</b> (doc 59 V1): a {@code studio_living} whose nav mover can fly
 * — kept in its mover's flying mode, its ways found by the volume search — sent to places in the air, out of a box by
 * its one hole, over a wall, round a wall put up while it flies, and a body too big for the hole kept in.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FlyingNavigationGameTest {

    private static final String BATCH = "navigation_flying";
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();

    private FlyingNavigationGameTest() {
    }

    /** Put in the air with nothing under it, it flies: in its mover's flying mode, and no lower a second on. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatFliesKeepsToTheAir(GameTestHelper helper) {
        Flyer flyer = Flyer.at(helper, 16, 12, 16, 0.6f);
        double[] spawnedAt = {0};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(MovementModes.FLYING.equals(flyer.mover.modeId()),
                        "in flight, not " + flyer.mover.modeId()))
                .thenExecute(() -> spawnedAt[0] = flyer.body.getY())
                .thenIdle(20)
                .thenExecute(() -> helper.assertTrue(flyer.body.getY() > spawnedAt[0] - 0.5,
                        "no lower: " + spawnedAt[0] + " → " + flyer.body.getY()))
                .thenSucceed();
    }

    /** Told it no longer flies: let out of the flight it was put in, down, and standing. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void toldItNoLongerFliesItComesDown(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        Flyer flyer = Flyer.at(helper, 16, 8, 16, 0.6f);
        helper.startSequence()
                .thenWaitUntil(() -> flyer.ready(helper))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertFalse(flyer.body.onGround(), "up in the air first: " + flyer.body.position());
                    flyer.nav.setCapability(NavCapabilities.FLY, false);
                })
                .thenWaitUntil(() -> helper.assertTrue(flyer.body.onGround(), "down: " + flyer.body.position()))
                .thenExecute(() -> helper.assertFalse(MovementModes.FLYING.equals(flyer.mover.modeId()),
                        "out of flight: " + flyer.mover.modeId()))
                .thenSucceed();
    }

    /** Across open air to a place higher up and away: flown there, straight. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void fliesStraightToAPlaceInTheAir(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        Flyer flyer = Flyer.at(helper, 3, 4, 3, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(26.5, 16, 26.5));
        flyer.fliesTo(helper, goal, () -> {
            NavPath path = flyer.firstPath;
            helper.assertTrue(path != null && path.count(NavPath.FLY) == 1, "one straight flight: " + describe(path));
        });
    }

    /**
     * Shut in a box of stone, its one way out a hole two blocks square high in one side: out by the hole and down to a
     * place on the far side — never a step into the box's walls on the way.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void fliesOutOfABoxByItsOneHole(GameTestHelper helper) {
        box(helper);
        Flyer flyer = Flyer.at(helper, 10, 7, 10, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(25.5, 7, 10.5));
        flyer.fliesTo(helper, goal, () -> {
            NavPath path = flyer.firstPath;
            helper.assertTrue(path != null && path.count(NavPath.FLY) >= 2, "round, by the hole: " + describe(path));
            helper.assertTrue(flyer.highest >= helper.absolutePos(new BlockPos(0, 11, 0)).getY(),
                    "up to the hole's height on the way: " + flyer.highest);
        });
    }

    /**
     * A goal in the top corner of its block: flown to the nearest place to it where the body's box — counted 10/16
     * wide and tall — stays in the block, and the move a success.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aGoalHighInItsBlockIsFlownTo(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        Flyer flyer = Flyer.at(helper, 4, 6, 4, 0.6f);
        Vec3 asked = helper.absoluteVec(new Vec3(20.95, 10.85, 20.95));
        Vec3 room = helper.absoluteVec(new Vec3(20.6875, 10.375, 20.6875));
        flyer.fliesTo(helper, asked, () -> helper.assertTrue(flyer.body.position().distanceTo(room) < 0.05,
                "at the goal as near as there is room: " + flyer.body.position() + " for " + room));
    }

    /**
     * A row of fences on the floor, the body flying just over the fences' block and the goal beyond at that height:
     * over the fences' collision, half a block higher than their block, not into it.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void fliesOverTheTopOfAFenceNotIntoIt(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        fill(helper, 16, 2, 0, 16, 2, 31, Blocks.OAK_FENCE.defaultBlockState());
        fill(helper, 0, 5, 0, 31, 5, 31, STONE);
        Flyer flyer = Flyer.at(helper, 6, 3, 16, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(26.5, 3, 16.5));
        flyer.fliesTo(helper, goal, () -> helper.assertTrue(
                flyer.highest >= helper.absolutePos(new BlockPos(0, 4, 0)).getY() - 0.01,
                "up over the fences' tops on the way: " + flyer.highest));
    }

    /**
     * A body two blocks tall flying in the world's top section — its room reads the section over the world's top,
     * never built: its path stays up to date, one path all the way.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aFlightUnderTheWorldsTopStaysUpToDate(GameTestHelper helper) {
        int top = helper.getLevel().getMaxBuildHeight() - 6 - helper.absolutePos(BlockPos.ZERO).getY();
        Flyer flyer = Flyer.at(helper, 4, top, 4, 0.6f, 1.8f);
        Vec3 goal = helper.absoluteVec(new Vec3(24.5, top, 24.5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        flyer.fliesTo(helper, goal, () -> {
            // far over the test's box, which is all the framework clears
            flyer.body.discard();
            NavPath path = flyer.firstPath;
            helper.assertTrue(path != null && system.isUpToDate(path), "still up to date: " + describe(path));
            helper.assertTrue(flyer.paths == 1, "one path all the way: " + flyer.paths);
        });
    }

    /** A wall from side to side and from the floor up, the goal behind it: flown over its top. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void fliesOverAWallFromSideToSide(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        fill(helper, 16, 2, 0, 16, 14, 31, STONE);
        Flyer flyer = Flyer.at(helper, 6, 4, 16, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(26.5, 4, 16.5));
        flyer.fliesTo(helper, goal, () -> helper.assertTrue(
                flyer.highest >= helper.absolutePos(new BlockPos(0, 15, 0)).getY(),
                "over the wall's top on the way: " + flyer.highest));
    }

    /** A wall put up across its way while it flies: a new way found, round it, and there all the same. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aWallPutUpOnTheWayIsFlownRound(GameTestHelper helper) {
        Flyer flyer = Flyer.at(helper, 3, 8, 16, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(28.5, 8, 16.5));
        double startX = helper.absoluteVec(new Vec3(3.5, 0, 0)).x;
        helper.startSequence()
                .thenWaitUntil(() -> flyer.ready(helper))
                .thenExecute(() -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertTrue(flyer.body.getX() > startX + 2, "under way"))
                .thenExecute(() -> {
                    helper.assertTrue(flyer.results.isEmpty(), "still on its way: " + flyer.results);
                    fill(helper, 18, 2, 6, 18, 14, 26, STONE);
                })
                .thenWaitUntil(() -> helper.assertFalse(flyer.results.isEmpty(), "on its way at "
                        + flyer.body.position() + ", path " + describe(flyer.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(flyer.results.getFirst().isSuccess(), "ended " + flyer.results.getFirst()
                            + " at " + flyer.body.position());
                    helper.assertTrue(flyer.body.position().distanceTo(goal) < 1.0, "at the goal: "
                            + flyer.body.position());
                    helper.assertTrue(flyer.paths >= 2, "a new way found: " + flyer.paths + " paths");
                })
                .thenSucceed();
    }

    /** The same box, a body three blocks wide: the hole is too small, and it stays in, its move ended. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyTooBigForTheHoleStaysInTheBox(GameTestHelper helper) {
        box(helper);
        Flyer flyer = Flyer.at(helper, 10, 7, 10, 2.9f);
        Vec3 goal = helper.absoluteVec(new Vec3(25.5, 7, 10.5));
        helper.startSequence()
                .thenWaitUntil(() -> flyer.ready(helper))
                .thenExecute(() -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertFalse(flyer.results.isEmpty(), "still trying"))
                .thenExecute(() -> {
                    PathFollowingResult result = flyer.results.getFirst();
                    helper.assertTrue(!result.isSuccess() && result.has(PathFollowingResult.PARTIAL_PATH),
                            "as near as it gets, partial: " + result);
                    helper.assertTrue(flyer.body.getX() < helper.absoluteVec(new Vec3(15, 0, 0)).x,
                            "still in the box: " + flyer.body.position());
                })
                .thenSucceed();
    }

    /** A box of stone (5..15)³ — floor, walls and roof — but for a hole at x = 15, y 11..12, z 9..10. */
    private static void box(GameTestHelper helper) {
        for (int x = 5; x <= 15; x++) {
            for (int y = 5; y <= 15; y++) {
                for (int z = 5; z <= 15; z++) {
                    boolean shell = x == 5 || x == 15 || y == 5 || y == 15 || z == 5 || z == 15;
                    boolean hole = x == 15 && y >= 11 && y <= 12 && z >= 9 && z <= 10;
                    if (shell && !hole) {
                        helper.setBlock(new BlockPos(x, y, z), STONE);
                    }
                }
            }
        }
    }

    private static void fill(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    helper.setBlock(new BlockPos(x, y, z), state);
                }
            }
        }
    }

    private static String describe(@Nullable NavPath path) {
        if (path == null) {
            return "none";
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            s.append(i == 0 ? "" : " → ").append(NavPath.kindName(path.kind(i))).append(String.format(
                    java.util.Locale.ROOT, " (%.1f, %.1f, %.1f)", path.x(i), path.y(i), path.z(i)));
        }
        return s.toString();
    }

    /** A body that flies, and what its moves came to. */
    private static final class Flyer {
        final StudioLivingEntity body;
        final AIControllerComponent ai;
        final PathFollowingComponent following;
        final MovementComponent mover;
        final NavMoverComponent nav;
        final List<PathFollowingResult> results = new ArrayList<>();
        @Nullable
        NavPath firstPath;
        @Nullable
        NavPath lastPath;
        int paths;
        double highest = Double.NEGATIVE_INFINITY;

        private Flyer(StudioLivingEntity body) {
            this.body = body;
            this.ai = ESEntityRuntime.find(body, AIControllerComponent.class);
            this.following = ESEntityRuntime.find(body, PathFollowingComponent.class);
            this.mover = ESEntityRuntime.find(body, MovementComponent.class);
            this.nav = ESEntityRuntime.find(body, NavMoverComponent.class);
            ai.addMoveCompletedListener((id, result) -> results.add(result));
        }

        static Flyer at(GameTestHelper helper, int x, int y, int z, float width) {
            return at(helper, x, y, z, width, width);
        }

        static Flyer at(GameTestHelper helper, int x, int y, int z, float width, float height) {
            StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, y, z));
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Flyer");
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new BodyShapeComponent().set(Stance.STANDING, width, height, height * 0.8f));
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
                NavMoverComponent nav = new NavMoverComponent();
                nav.setCapability(NavCapabilities.FLY, true);
                root.addComponent(nav);
                return root;
            });
            Flyer flyer = new Flyer(body);
            helper.onEachTick(() -> {
                NavPath path = flyer.following.path();
                if (path != null && path != flyer.lastPath) {
                    if (flyer.firstPath == null) {
                        flyer.firstPath = path;
                    }
                    flyer.lastPath = path;
                    flyer.paths++;
                }
                flyer.highest = Math.max(flyer.highest, body.getY());
            });
            return flyer;
        }

        /** In flight, and navigation built round it. */
        void ready(GameTestHelper helper) {
            NavigationSystem system = NavigationSystem.of(helper.getLevel());
            helper.assertTrue(MovementModes.FLYING.equals(mover.modeId()), "not flying yet");
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
            helper.assertTrue(system.section(body.getBlockX() >> 4, body.getBlockY() >> 4, body.getBlockZ() >> 4)
                    != null, "its own section not built");
        }

        /** Sent to {@code goal}: there, the move a success; then {@code then} checks. */
        void fliesTo(GameTestHelper helper, Vec3 goal, Runnable then) {
            helper.startSequence()
                    .thenWaitUntil(() -> ready(helper))
                    .thenExecute(() -> helper.assertTrue(ai.moveToLocation(goal).isSuccessful(), "asked"))
                    .thenWaitUntil(() -> helper.assertFalse(results.isEmpty(), "on its way at " + body.position()
                            + ", path " + describe(following.path())))
                    .thenExecute(() -> {
                        helper.assertTrue(results.getFirst().isSuccess(), "ended " + results.getFirst() + " at "
                                + body.position() + ", path " + describe(firstPath));
                        helper.assertTrue(body.position().distanceTo(goal) < 1.0,
                                "at the goal: " + body.position() + " for " + goal);
                        then.run();
                    })
                    .thenSucceed();
        }
    }
}
