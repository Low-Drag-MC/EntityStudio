package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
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
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Bodies that fly, finding their way through the air (doc 59 V1, §9.4): a {@code studio_living} whose mover starts in
 * flight and whose nav mover can fly (its ways found by the volume search, its moves only asked of its mover), sent to
 * places in the air, out of a box by its one hole, over a wall, round a wall put up while it flies, and a body too big
 * for the hole kept in; and a wyvern with a mover of its own, no character's, flown the same way.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FlyingNavigationGameTest {

    private static final String BATCH = "navigation_flying";
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();

    private FlyingNavigationGameTest() {}

    /** A character whose mover starts in flight, no navigation on it: in the air, and no lower a second on. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyStartingInFlightStaysInTheAir(GameTestHelper helper) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(16, 12, 16));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Flyer");
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setStartingMovementMode(MovementModes.FLYING);
            root.addComponent(mover);
            return root;
        });
        MovementComponent mover = ESEntityRuntime.find(body, MovementComponent.class);
        double[] spawnedAt = {0};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        MovementModes.FLYING.equals(mover.modeId()), "in flight, not " + mover.modeId()))
                .thenExecute(() -> spawnedAt[0] = body.getY())
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(
                            MovementModes.FLYING.equals(mover.modeId()), "still in flight: " + mover.modeId());
                    helper.assertTrue(
                            body.getY() > spawnedAt[0] - 0.01, "no lower: " + spawnedAt[0] + " → " + body.getY());
                })
                .thenSucceed();
    }

    /**
     * A character in flight asked for a velocity far over its speed and its climb rate, up a slope of one in five: it
     * flies that slope, slowed whole — not climbing at its full rate while it goes along at its full speed, which is a
     * slope of more than two in three and off any line a path was planned along.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aVelocityAskedOfAFlyerKeepsItsLine(GameTestHelper helper) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(4, 6, 16));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Flyer");
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setStartingMovementMode(MovementModes.FLYING);
            root.addComponent(mover);
            return root;
        });
        MovementComponent mover = ESEntityRuntime.find(body, MovementComponent.class);
        Vec3[] from = new Vec3[1];
        helper.onEachTick(() -> {
            if (from[0] != null) {
                mover.setVelocityInput(new Vector3f(40f, 8f, 0f));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(MovementModes.FLYING.equals(mover.modeId()), "in flight"))
                .thenExecute(() -> from[0] = body.position())
                .thenIdle(15)
                .thenExecute(() -> {
                    Vec3 moved = body.position().subtract(from[0]);
                    helper.assertTrue(moved.x > 3.0, "on its way: " + moved);
                    helper.assertTrue(
                            Math.abs(moved.y / moved.x - 0.2) < 0.03, "along a slope of one in five: " + moved);
                })
                .thenSucceed();
    }

    /**
     * A wyvern: a mover of its own with one mode, flying, and nothing of a character's — no flight settings, no mode a
     * character has. Its nav mover can fly, and it is flown out of the box by the hole all the same: navigation only
     * asks the mover for a velocity, and reads it by its tags.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aWyvernWithAMoverOfItsOwnFliesOutByTheHole(GameTestHelper helper) {
        ESComponents.register(WyvernMovement.TYPE, WyvernMovement::new);
        box(helper);
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(10, 7, 10));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Wyvern");
            root.addComponent(new WyvernMovement());
            root.addComponent(new BodyShapeComponent().standing(0.6f, 0.6f, 0.5f));
            root.addComponent(new AIControllerComponent());
            root.addComponent(new PathFollowingComponent());
            NavMoverComponent nav = new NavMoverComponent();
            nav.setCapability(NavCapabilities.SWIM, false);
            nav.setCapability(NavCapabilities.CLIMB, false);
            nav.setCapability(NavCapabilities.FLY, true);
            nav.setPlannedFlySpeed(WyvernMovement.SPEED);
            root.addComponent(nav);
            return root;
        });
        Flyer wyvern = new Flyer(body);
        wyvern.watch(helper);
        Vec3 goal = helper.absoluteVec(new Vec3(25.5, 7, 10.5));
        wyvern.fliesTo(helper, goal, () -> {
            helper.assertTrue(wyvern.mover instanceof WyvernMovement, "its own mover: " + wyvern.mover);
            helper.assertTrue(
                    wyvern.highest >= helper.absolutePos(new BlockPos(0, 11, 0)).getY(),
                    "up to the hole's height on the way: " + wyvern.highest);
        });
    }

    /**
     * A body that can fly, walking (doc 59 §11): sent past a wall, it finds its way round on the ground — what its
     * navigation does is go by how it moves now. Put in flight by its game half way, the way is found again through
     * the air, and flown: navigation never puts it in flight, nor out.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatCanFlyWalksUntilItsGamePutsItInFlight(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        fill(helper, 16, 2, 0, 16, 4, 26, STONE);
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(6, 2, 6));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Walker");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new BodyShapeComponent().standing(0.6f, 0.6f, 0.5f));
            root.addComponent(new AIControllerComponent());
            root.addComponent(new PathFollowingComponent());
            NavMoverComponent nav = new NavMoverComponent();
            nav.setCapability(NavCapabilities.FLY, true);
            root.addComponent(nav);
            return root;
        });
        Flyer walker = new Flyer(body);
        walker.watch(helper);
        Vec3 goal = helper.absoluteVec(new Vec3(26.5, 2, 6.5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(body.onGround(), "standing");
                    helper.assertTrue(system.isSettled(), "still building");
                })
                .thenExecute(
                        () -> helper.assertTrue(walker.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertTrue(walker.firstPath != null, "a path"))
                .thenExecute(() -> {
                    helper.assertFalse(MovementModes.FLYING.equals(walker.mover.modeId()), "not put in flight");
                    NavPath path = walker.firstPath;
                    boolean round = false;
                    for (int i = 0; i < path.size(); i++) {
                        round |= path.z(i) > helper.absoluteVec(new Vec3(0, 0, 26.5)).z;
                    }
                    helper.assertTrue(
                            path.count(NavPath.FLY) == 0 && round,
                            "a way on the ground, round the wall's" + " end: " + describe(path));
                })
                .thenIdle(20)
                .thenExecute(() -> helper.assertTrue(
                        walker.mover.queueNextMode(MovementModes.FLYING), "its game puts it in flight"))
                .thenWaitUntil(() -> helper.assertTrue(
                        walker.lastPath != null && walker.lastPath.count(NavPath.FLY) > 0,
                        "a way through the air now: " + describe(walker.lastPath)))
                .thenWaitUntil(() -> helper.assertFalse(walker.results.isEmpty(), "on its way at " + body.position()))
                .thenExecute(() -> {
                    helper.assertTrue(walker.results.getFirst().isSuccess(), "ended " + walker.results.getFirst());
                    helper.assertTrue(
                            body.position().distanceTo(goal) < 1.0, "at the goal, flown there: " + body.position());
                    helper.assertTrue(
                            MovementModes.FLYING.equals(walker.mover.modeId()),
                            "still in flight: " + walker.mover.modeId());
                })
                .thenSucceed();
    }

    /**
     * In flight, flying to a place on the ground; put down by its game half way: it falls — no new way asked for while
     * it does, there being no ground under it to find one from — lands, and walks on to the place.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aFlyerPutDownByItsGameLandsAndWalksOn(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        Flyer flyer = Flyer.at(helper, 4, 12, 6, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(26.5, 2, 6.5));
        helper.startSequence()
                .thenWaitUntil(() -> flyer.ready(helper))
                .thenExecute(
                        () -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertTrue(
                        flyer.firstPath != null && flyer.firstPath.count(NavPath.FLY) > 0, "flying there"))
                .thenIdle(10)
                .thenExecute(() ->
                        helper.assertTrue(flyer.mover.queueNextMode(MovementModes.FALLING), "its game puts it down"))
                .thenWaitUntil(() -> helper.assertFalse(
                        flyer.results.isEmpty(),
                        "on its way at " + flyer.body.position() + ", path " + describe(flyer.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            flyer.results.getFirst().isSuccess(),
                            "ended " + flyer.results.getFirst() + " at " + flyer.body.position());
                    helper.assertTrue(
                            flyer.body.position().distanceTo(goal) < 1.0, "walked there: " + flyer.body.position());
                    helper.assertTrue(
                            flyer.lastPath != null && flyer.lastPath.count(NavPath.FLY) == 0,
                            "the last way on the ground: " + describe(flyer.lastPath));
                })
                .thenSucceed();
    }

    /**
     * Swimming in a deep pool, a body that dives sent to a place on its bank: no water there to dive to — the way is
     * found on the ground, swum at the top and climbed out, and walked to the place.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatDivesSwimsOutToAPlaceOnLand(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 6, 31, STONE);
        fill(helper, 4, 2, 4, 14, 6, 14, Blocks.WATER.defaultBlockState());
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(8, 3, 8));
        Flyer fish = diver(helper, body, 0.6f, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(22.5, 7, 8.5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(fish.mover.hasGameplayTag(MoverTags.IS_SWIMMING, true), "swimming");
                    helper.assertTrue(system.isSettled(), "still building");
                })
                .thenExecute(
                        () -> helper.assertTrue(fish.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertFalse(
                        fish.results.isEmpty(),
                        "on its way at " + body.position() + ", path " + describe(fish.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            fish.firstPath != null && fish.firstPath.count(NavPath.DIVE) == 0,
                            "a way on the ground: " + describe(fish.firstPath));
                    helper.assertTrue(
                            fish.results.getFirst().isSuccess(),
                            "ended " + fish.results.getFirst() + " at " + body.position());
                    helper.assertTrue(body.position().distanceTo(goal) < 1.0, "on the bank: " + body.position());
                })
                .thenSucceed();
    }

    /**
     * A body that dives, as tall as two blocks, in a stream a block deep — swimming, and no room to dive: it goes on as
     * it would walking, along the stream to a place at its end, not stopped for want of water over its head.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aTallDiverInShallowWaterGoesOnAsItWalks(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        fill(helper, 0, 2, 0, 31, 2, 31, STONE);
        fill(helper, 3, 2, 6, 24, 2, 8, Blocks.WATER.defaultBlockState());
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(5, 2, 7));
        Flyer diver = diver(helper, body, 0.6f, 1.8f);
        Vec3 goal = helper.absoluteVec(new Vec3(28.5, 3, 7.5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "still building"))
                .thenIdle(10)
                .thenExecute(
                        () -> helper.assertTrue(diver.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertFalse(
                        diver.results.isEmpty(),
                        "on its way at " + body.position()
                                + ", swimming " + diver.mover.hasGameplayTag(MoverTags.IS_SWIMMING, true) + ", path "
                                + describe(diver.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            diver.results.getFirst().isSuccess(),
                            "ended " + diver.results.getFirst() + " at " + body.position());
                    helper.assertTrue(body.position().distanceTo(goal) < 1.0, "at the end: " + body.position());
                })
                .thenSucceed();
    }

    /** A character {@code width} by {@code height} whose nav mover can dive, and what its moves came to. */
    private static Flyer diver(GameTestHelper helper, StudioLivingEntity body, float width, float height) {
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Diver");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new BodyShapeComponent().standing(width, height, height * 0.8f));
            root.addComponent(new AIControllerComponent());
            root.addComponent(new PathFollowingComponent());
            NavMoverComponent nav = new NavMoverComponent();
            nav.setCapability(NavCapabilities.DIVE, true);
            root.addComponent(nav);
            return root;
        });
        Flyer diver = new Flyer(body);
        diver.watch(helper);
        return diver;
    }

    /**
     * A tank of water, a wall across it with a hole near its bottom: a body that dives, swimming, finds its way under
     * the water through the hole — and swims it, its mover in its swimming mode by the water's own say.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatDivesSwimsUnderTheWaterThroughAHole(GameTestHelper helper) {
        fill(helper, 1, 1, 1, 29, 1, 15, STONE);
        fill(helper, 1, 2, 1, 29, 14, 1, STONE);
        fill(helper, 1, 2, 15, 29, 14, 15, STONE);
        fill(helper, 1, 2, 1, 1, 14, 15, STONE);
        fill(helper, 29, 2, 1, 29, 14, 15, STONE);
        fill(helper, 2, 2, 2, 28, 13, 14, Blocks.WATER.defaultBlockState());
        fill(helper, 15, 2, 2, 15, 13, 14, STONE);
        fill(helper, 15, 3, 11, 15, 4, 12, Blocks.WATER.defaultBlockState());
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(6, 8, 6));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Fish");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new BodyShapeComponent().standing(0.6f, 0.6f, 0.4f));
            root.addComponent(new AIControllerComponent());
            root.addComponent(new PathFollowingComponent());
            NavMoverComponent nav = new NavMoverComponent();
            nav.setCapability(NavCapabilities.DIVE, true);
            root.addComponent(nav);
            return root;
        });
        Flyer fish = new Flyer(body);
        fish.watch(helper);
        Vec3 goal = helper.absoluteVec(new Vec3(24.5, 7, 6.5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(fish.mover.hasGameplayTag(MoverTags.IS_SWIMMING, true), "swimming");
                    helper.assertTrue(system.isSettled(), "still building");
                })
                .thenExecute(
                        () -> helper.assertTrue(fish.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertFalse(
                        fish.results.isEmpty(),
                        "on its way at " + body.position() + ", path " + describe(fish.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            fish.firstPath != null && fish.firstPath.count(NavPath.DIVE) >= 2,
                            "dived, round by the hole: " + describe(fish.firstPath));
                    helper.assertTrue(
                            fish.results.getFirst().isSuccess(),
                            "ended " + fish.results.getFirst() + " at " + body.position());
                    helper.assertTrue(body.position().distanceTo(goal) < 1.0, "at the goal: " + body.position());
                })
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
            helper.assertTrue(
                    flyer.highest >= helper.absolutePos(new BlockPos(0, 11, 0)).getY(),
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
        flyer.fliesTo(
                helper,
                asked,
                () -> helper.assertTrue(
                        flyer.body.position().distanceTo(room) < 0.05,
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
        flyer.fliesTo(
                helper,
                goal,
                () -> helper.assertTrue(
                        flyer.highest
                                >= helper.absolutePos(new BlockPos(0, 4, 0)).getY() - 0.01,
                        "up over the fences' tops on the way: " + flyer.highest));
    }

    /**
     * A body two blocks tall flying in the world's top section — its room reads the section over the world's top,
     * never built: its path stays up to date, one path all the way.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aFlightUnderTheWorldsTopStaysUpToDate(GameTestHelper helper) {
        int top = helper.getLevel().getMaxBuildHeight()
                - 6
                - helper.absolutePos(BlockPos.ZERO).getY();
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

    /**
     * High over everything, to a place 120 blocks off — far past where navigation is built round it: the sky there is
     * known air, so the way is one straight flight from the start, whole. A block put on that line far ahead, in a chunk
     * nobody built, raises that chunk's sky: the path goes stale, and a new one goes round it.
     */
    // as long as the far one down to the ground: the wait for the chunks along the way is a real one — a goal where
    // nobody knows is not taken for reached any more — and far out they are made as it waits
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void fliesFarThroughTheSkyNobodyBuilt(GameTestHelper helper) {
        int high = 80;
        Flyer flyer = Flyer.at(helper, 4, high, 16, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(124.5, high, 16.5));
        BlockPos ahead = helper.absolutePos(new BlockPos(96, high, 16));
        // the rows either side too: the way round the block can go a block across into one, and a body in a chunk
        // only loaded, not forced, stops ticking
        List<ChunkPos> forced = new ArrayList<>();
        int row = ahead.getZ() >> 4;
        for (int x = helper.absolutePos(BlockPos.ZERO).getX() >> 4; x <= Mth.floor(goal.x) >> 4; x++) {
            for (int z = row - 1; z <= row + 1; z++) {
                if (helper.getLevel().setChunkForced(x, z, true)) {
                    forced.add(new ChunkPos(x, z));
                }
            }
        }
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> flyer.ready(helper))
                .thenWaitUntil(() -> {
                    // the chunks forced along the way loaded, and navigation told of each — a few ticks after
                    NavAgent agent = ESEntityRuntime.find(flyer.body, NavMoverComponent.class)
                            .agent();
                    NavPathfinder.Result probe = system.findPathSync(NavPathQuery.of(
                            agent, flyer.body.getX(), flyer.body.getY(), flyer.body.getZ(), goal.x, goal.y, goal.z));
                    helper.assertTrue(probe.status() == NavPathfinder.Status.SUCCESS, "the sky ahead not known yet");
                })
                .thenExecute(() -> helper.assertTrue(
                        system.section(ahead.getX() >> 4, ahead.getY() >> 4, ahead.getZ() >> 4) == null,
                        "nobody built the air far ahead"))
                .thenExecute(() -> {
                    // water is no block in a flyer's way by its kind, and in its way all the same: it raises the sky.
                    // Put well under the way, the sky still starts under it, but a section stopped being sky, and a
                    // way over that chunk is stale
                    NavAgent agent = ESEntityRuntime.find(flyer.body, NavMoverComponent.class)
                            .agent();
                    NavPath probe = system.findPathSync(NavPathQuery.of(
                                    agent,
                                    flyer.body.getX(),
                                    flyer.body.getY(),
                                    flyer.body.getZ(),
                                    goal.x,
                                    goal.y,
                                    goal.z))
                            .path();
                    helper.assertTrue(probe != null && system.isUpToDate(probe), "a way, up to date");
                    BlockPos wet = ahead.offset(-24, -20, 0);
                    helper.getLevel().setBlock(wet, Blocks.WATER.defaultBlockState(), 2);
                    boolean stale = !system.isUpToDate(probe);
                    helper.getLevel().setBlock(wet, Blocks.AIR.defaultBlockState(), 2);
                    helper.assertTrue(stale, "gone stale for the water put under it");
                })
                .thenExecute(
                        () -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertTrue(flyer.firstPath != null, "a path"))
                .thenExecute(() -> {
                    NavPath path = flyer.firstPath;
                    helper.assertTrue(!path.isPartial() && path.size() == 2, "whole and straight: " + describe(path));
                    helper.assertTrue(system.isUpToDate(path), "and up to date");
                })
                .thenWaitUntil(() -> helper.assertTrue(flyer.body.getX() > ahead.getX() - 40, "on its way"))
                .thenExecute(() -> {
                    helper.getLevel().setBlockAndUpdate(ahead, STONE);
                    helper.assertFalse(system.isUpToDate(flyer.firstPath), "stale, the sky there risen");
                })
                .thenWaitUntil(() -> helper.assertFalse(
                        flyer.results.isEmpty(),
                        "on its way at " + flyer.body.position() + ", path " + describe(flyer.following.path())))
                .thenExecute(() -> {
                    helper.getLevel().removeBlock(ahead, false);
                    for (ChunkPos chunk : forced) {
                        helper.getLevel().setChunkForced(chunk.x, chunk.z, false);
                    }
                    flyer.body.discard();
                    helper.assertTrue(flyer.results.getFirst().isSuccess(), "ended " + flyer.results.getFirst());
                    helper.assertTrue(flyer.paths >= 2, "a new way found round the block: " + flyer.paths);
                })
                .thenSucceed();
    }

    /**
     * Down to a pad on the ground at the far corner of a big field, 160 blocks off — the air over the field known sky,
     * the ground there built by nobody yet: the first way stops where nobody built, a frontier; built on as it flies, it
     * gets there all the same. A batch of its own, as every test on the big field: laid out with small ones, its field
     * ran into another's.
     */
    @GameTest(template = "nav_maze", batch = "navigation_flying_far", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void fliesFarDownToGroundNobodyBuiltYet(GameTestHelper helper) {
        fill(helper, 118, 1, 118, 123, 1, 123, STONE);
        Flyer flyer = Flyer.at(helper, 4, 10, 4, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(120.5, 2, 120.5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        BlockPos pad = helper.absolutePos(new BlockPos(120, 2, 120));
        helper.startSequence()
                .thenWaitUntil(() -> flyer.ready(helper))
                .thenExecute(() -> helper.assertTrue(
                        system.section(pad.getX() >> 4, pad.getY() >> 4, pad.getZ() >> 4) == null,
                        "nobody built the ground at the pad"))
                .thenExecute(
                        () -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertTrue(flyer.firstPath != null, "a path"))
                .thenExecute(() -> helper.assertTrue(
                        flyer.firstPath.isFrontier(), "stopping where nobody built: " + describe(flyer.firstPath)))
                .thenWaitUntil(() -> helper.assertFalse(
                        flyer.results.isEmpty(),
                        "on its way at " + flyer.body.position() + ", path " + describe(flyer.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            flyer.results.getFirst().isSuccess(),
                            "ended " + flyer.results.getFirst() + " at " + flyer.body.position());
                    helper.assertTrue(
                            flyer.body.position().distanceTo(goal) < 1.0, "on the pad: " + flyer.body.position());
                })
                .thenSucceed();
    }

    /** A wall from side to side and from the floor up, the goal behind it: flown over its top. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void fliesOverAWallFromSideToSide(GameTestHelper helper) {
        fill(helper, 0, 1, 0, 31, 1, 31, STONE);
        fill(helper, 16, 2, 0, 16, 14, 31, STONE);
        Flyer flyer = Flyer.at(helper, 6, 4, 16, 0.6f);
        Vec3 goal = helper.absoluteVec(new Vec3(26.5, 4, 16.5));
        flyer.fliesTo(
                helper,
                goal,
                () -> helper.assertTrue(
                        flyer.highest
                                >= helper.absolutePos(new BlockPos(0, 15, 0)).getY(),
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
                .thenExecute(
                        () -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertTrue(flyer.body.getX() > startX + 2, "under way"))
                .thenExecute(() -> {
                    helper.assertTrue(flyer.results.isEmpty(), "still on its way: " + flyer.results);
                    fill(helper, 18, 2, 6, 18, 14, 26, STONE);
                })
                .thenWaitUntil(() -> helper.assertFalse(
                        flyer.results.isEmpty(),
                        "on its way at " + flyer.body.position() + ", path " + describe(flyer.following.path())))
                .thenExecute(() -> {
                    helper.assertTrue(
                            flyer.results.getFirst().isSuccess(),
                            "ended " + flyer.results.getFirst() + " at " + flyer.body.position());
                    helper.assertTrue(
                            flyer.body.position().distanceTo(goal) < 1.0, "at the goal: " + flyer.body.position());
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
                .thenExecute(
                        () -> helper.assertTrue(flyer.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenWaitUntil(() -> helper.assertFalse(flyer.results.isEmpty(), "still trying"))
                .thenExecute(() -> {
                    PathFollowingResult result = flyer.results.getFirst();
                    helper.assertTrue(
                            !result.isSuccess() && result.has(PathFollowingResult.PARTIAL_PATH),
                            "as near as it gets, partial: " + result);
                    helper.assertTrue(
                            flyer.body.getX() < helper.absoluteVec(new Vec3(15, 0, 0)).x,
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
            s.append(i == 0 ? "" : " → ")
                    .append(NavPath.kindName(path.kind(i)))
                    .append(String.format(Locale.ROOT, " (%.1f, %.1f, %.1f)", path.x(i), path.y(i), path.z(i)));
        }
        return s.toString();
    }

    /** A body that flies, and what its moves came to. */
    private static final class Flyer {
        final StudioLivingEntity body;
        final AIControllerComponent ai;
        final PathFollowingComponent following;
        final MovementComponent mover;
        final List<PathFollowingResult> results = new ArrayList<>();

        @Nullable
        NavPath firstPath;

        @Nullable
        NavPath lastPath;

        int paths;
        double highest = Double.NEGATIVE_INFINITY;

        Flyer(StudioLivingEntity body) {
            this.body = body;
            this.ai = ESEntityRuntime.find(body, AIControllerComponent.class);
            this.following = ESEntityRuntime.find(body, PathFollowingComponent.class);
            this.mover = ESEntityRuntime.find(body, MovementComponent.class);
            ai.addMoveCompletedListener((id, result) -> results.add(result));
        }

        static Flyer at(GameTestHelper helper, int x, int y, int z, float width) {
            return at(helper, x, y, z, width, width);
        }

        /** A character {@code width} by {@code height}, its mover starting in flight, its nav mover able to fly. */
        static Flyer at(GameTestHelper helper, int x, int y, int z, float width, float height) {
            StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, y, z));
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Flyer");
                CharacterMovementComponent mover = new CharacterMovementComponent();
                mover.setStartingMovementMode(MovementModes.FLYING);
                root.addComponent(mover);
                root.addComponent(new BodyShapeComponent().standing(width, height, height * 0.8f));
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
                NavMoverComponent nav = new NavMoverComponent();
                nav.setCapability(NavCapabilities.FLY, true);
                root.addComponent(nav);
                return root;
            });
            Flyer flyer = new Flyer(body);
            flyer.watch(helper);
            return flyer;
        }

        /** Its paths and its highest, kept each tick. */
        void watch(GameTestHelper helper) {
            helper.onEachTick(() -> {
                NavPath path = following.path();
                if (path != null && path != lastPath) {
                    if (firstPath == null) {
                        firstPath = path;
                    }
                    lastPath = path;
                    paths++;
                }
                highest = Math.max(highest, body.getY());
            });
        }

        /** In flight, and navigation built round it. */
        void ready(GameTestHelper helper) {
            NavigationSystem system = NavigationSystem.of(helper.getLevel());
            helper.assertTrue(mover.hasGameplayTag(MoverTags.IS_FLYING, true), "not flying yet: " + mover.modeId());
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
            helper.assertTrue(
                    system.section(body.getBlockX() >> 4, body.getBlockY() >> 4, body.getBlockZ() >> 4) != null,
                    "its own section not built");
        }

        /** Sent to {@code goal}: there, the move a success; then {@code then} checks. */
        void fliesTo(GameTestHelper helper, Vec3 goal, Runnable then) {
            helper.startSequence()
                    .thenWaitUntil(() -> ready(helper))
                    .thenExecute(() -> helper.assertTrue(ai.moveToLocation(goal).isSuccessful(), "asked"))
                    .thenWaitUntil(() -> helper.assertFalse(
                            results.isEmpty(),
                            "on its way at " + body.position() + ", path " + describe(following.path())))
                    .thenExecute(() -> {
                        helper.assertTrue(
                                results.getFirst().isSuccess(),
                                "ended " + results.getFirst() + " at " + body.position() + ", path "
                                        + describe(firstPath));
                        helper.assertTrue(
                                body.position().distanceTo(goal) < 1.0,
                                "at the goal: " + body.position() + " for " + goal);
                        then.run();
                    })
                    .thenSucceed();
        }
    }

    /**
     * A wyvern's mover: one mode of its own, flying — the velocity it is asked for, up to its speed, and no gravity —
     * and none of a character's settings or modes.
     */
    public static final class WyvernMovement extends MovementComponent {
        static final String TYPE = "test_wyvern_movement";
        static final String FLIGHT = "test:wyvern_flight";
        static final float SPEED = 8f;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(WYVERN_FLIGHT).starting(FLIGHT);
        }
    }

    private static final MovementMode WYVERN_FLIGHT = new MovementMode() {
        @Override
        public String id() {
            return WyvernMovement.FLIGHT;
        }

        @Override
        public GameplayTagContainer gameplayTags() {
            return GameplayTagContainer.of(MoverTags.IS_FLYING);
        }

        @Override
        public float maxSpeed(MoveState state, SharedSettings settings) {
            return WyvernMovement.SPEED;
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(input.intent);
            if (input.moveInputType != MoveInputType.VELOCITY) {
                out.velocity.mul(WyvernMovement.SPEED);
            }
            if (out.velocity.length() > WyvernMovement.SPEED) {
                out.velocity.normalize(WyvernMovement.SPEED);
            }
            out.delta.set(out.velocity).mul(input.dt);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult sweep) {
            sweep.reset();
            executor.sweep(proposed.delta, sweep);
            state.velocity.set(proposed.velocity);
        }
    };
}
