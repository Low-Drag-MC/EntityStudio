package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavCapability;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavSearchTrace;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavBlockTable;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebug;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugPayloads;
import com.lowdragmc.entitystudio.runtime.navigation.NavDoors;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavOpenable;
import com.lowdragmc.entitystudio.runtime.navigation.NavOpenables;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Following paths with real ticks (doc 50 §5.5): a {@code studio_living} — 0.8 wide, so a
 * doorway leaves it a sixteenth and a fifth to spare — with a mover, an {@code ai_controller}, {@code path_following}
 * and {@code nav_mover}, asked to go somewhere over each kind of move: walking straight and round, up a slab and a
 * jump, down a drop, a ladder and scaffolding both ways, across water and out of it, through a door and a gate it
 * opens and shuts behind it; a way blocked while it walks, a goal that moves, a body held back, a goal it cannot get
 * to, a body already there, and a move asked for again on the way.
 *
 * <p>Each test is its own 32 × 32 area, its ground a deck {@link #DECK} up in the air so nothing below is a way.
 * Navigation is built around the body by its own {@code path_following}; a test asks once the level has built it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PathFollowingGameTest {

    private static final String BATCH = "path_following";
    /** The deck's blocks; a body on it stands at {@code DECK + 1}. */
    private static final int DECK = 8;

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    /**
     * How near a move to a place ends, across: a tenth of the body's radius plus 1.1 of it — Unreal's defaults, 0.48
     * for this 0.8-wide body — and a hair.
     */
    private static final double REACH = 0.4 * 0.1 + 0.4 * 1.1 + 0.01;

    private PathFollowingGameTest() {}

    // ---- each kind of move ----

    /** Across open ground, round a wall's end and on: walked, straight lines and a turn. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void walksAcrossAndRoundAWall(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 22);
        fill(helper, 12, DECK + 1, 2, 12, DECK + 3, 17, STONE);
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        Vec3 goal = at(helper, 20.5, DECK + 1, 6.5);
        walker.goesTo(helper, goal, "round the wall's end", 400, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "stood where it was sent");
            NavPath path = w.firstPath;
            helper.assertTrue(
                    path != null && path.count(NavPath.WALK) >= 2 && path.count(NavPath.JUMP) == 0,
                    "walked, round the end: " + describe(path));
        });
    }

    /** Up a slab and on up a block: the slab walked, the block jumped. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void stepsUpASlabAndJumpsUpABlock(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 6);
        put(helper, 10, DECK + 1, 4, Blocks.STONE_SLAB.defaultBlockState());
        fill(helper, 11, DECK + 1, 2, 24, DECK + 1, 6, STONE);
        fill(helper, 16, DECK + 2, 2, 24, DECK + 2, 6, STONE);
        Walker walker = Walker.at(helper, 3, 4, mover -> {});
        Vec3 goal = at(helper, 21.5, DECK + 3, 4.5);
        walker.goesTo(helper, goal, "up the slab and the block", 400, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "on top");
            helper.assertTrue(
                    w.firstPath != null && w.firstPath.count(NavPath.JUMP) == 1, "one jump: " + describe(w.firstPath));
        });
    }

    /**
     * A body two columns wide and three blocks tall — always partly over one column while it crosses the next — up a
     * block and a flight of stairs onto a landing, and back down: the block jumped up and dropped off, the stairs walked
     * both ways.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aWideBodyGoesUpABlockAndStairsAndBackDown(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 10);
        fill(helper, 10, DECK + 1, 2, 28, DECK + 1, 10, STONE);
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        fill(helper, 16, DECK + 2, 2, 16, DECK + 2, 10, stair);
        fill(helper, 17, DECK + 2, 2, 17, DECK + 2, 10, STONE);
        fill(helper, 17, DECK + 3, 2, 17, DECK + 3, 10, stair);
        fill(helper, 18, DECK + 2, 2, 18, DECK + 3, 10, STONE);
        fill(helper, 18, DECK + 4, 2, 18, DECK + 4, 10, stair);
        fill(helper, 19, DECK + 2, 2, 28, DECK + 4, 10, STONE);
        Walker walker = Walker.at(
                helper,
                4,
                6,
                DECK + 1,
                mover -> {},
                root -> root.addComponent(new BodyShapeComponent().standing(1.4f, 3.1f, 2.6f)));
        Vec3 landing = at(helper, 24.0, DECK + 5, 6.0);
        Vec3 start = at(helper, 5.0, DECK + 1, 6.0);
        // its radius, 0.7: a tenth of it plus 1.1 of it, and a hair
        double reach = 0.7 * 0.1 + 0.7 * 1.1 + 0.01;
        walker.goesTo(
                helper,
                landing,
                "up the block and the stairs",
                500,
                w -> {
                    assertNear(helper, w.body.position(), landing, reach, "on the landing");
                    helper.assertTrue(
                            w.firstPath != null && w.firstPath.count(NavPath.JUMP) == 1,
                            "the block jumped, the stairs walked: " + describe(w.firstPath));
                },
                w -> w.goesTo(helper, start, "down the stairs and off the block", 500, back -> {
                    assertNear(helper, back.body.position(), start, reach, "where it started");
                    helper.assertTrue(
                            back.firstPath != null
                                    && back.firstPath.count(NavPath.DROP) == 1
                                    && back.firstPath.count(NavPath.JUMP) == 0,
                            "the stairs walked down, the block dropped off: " + describe(back.firstPath));
                }));
    }

    /** Off a ledge three blocks high. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void dropsThreeBlocks(GameTestHelper helper) {
        fill(helper, 2, DECK + 3, 2, 10, DECK + 3, 6, STONE);
        deck(helper, 11, 2, 24, 6);
        Walker walker = Walker.at(helper, 3, 4, DECK + 4, mover -> {});
        Vec3 goal = at(helper, 20.5, DECK + 1, 4.5);
        walker.goesTo(helper, goal, "down the ledge", 400, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "at the bottom");
            helper.assertTrue(
                    w.firstPath != null && w.firstPath.count(NavPath.DROP) == 1, "one drop: " + describe(w.firstPath));
        });
    }

    /** Up a ladder onto a wall four blocks high — too high to drop off — then back down it. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void climbsALadderUpAndDown(GameTestHelper helper) {
        deck(helper, 2, 2, 12, 6);
        fill(helper, 13, DECK + 1, 2, 22, DECK + 4, 6, STONE);
        fill(
                helper,
                12,
                DECK + 1,
                4,
                12,
                DECK + 4,
                4,
                Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        Vec3 top = at(helper, 18.5, DECK + 5, 4.5);
        Vec3 bottom = at(helper, 5.5, DECK + 1, 4.5);
        walker.goesTo(
                helper,
                top,
                "up the ladder",
                500,
                w -> {
                    assertNear(helper, w.body.position(), top, REACH, "on top of the wall");
                    helper.assertTrue(
                            w.firstPath != null && w.firstPath.count(NavPath.CLIMB) >= 3,
                            "climbed: " + describe(w.firstPath));
                },
                w -> w.goesTo(
                        helper,
                        bottom,
                        "down the ladder",
                        500,
                        back -> assertNear(helper, back.body.position(), bottom, REACH, "at the foot again")));
    }

    /**
     * Up a scaffolding tower and onto a wall beside it, then back down through the tower's top — the wall four high,
     * so dropping off it is no way down.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void climbsScaffoldingUpAndDown(GameTestHelper helper) {
        deck(helper, 2, 2, 12, 6);
        fill(helper, 13, DECK + 1, 2, 22, DECK + 4, 6, STONE);
        fill(
                helper,
                12,
                DECK + 1,
                4,
                12,
                DECK + 4,
                4,
                Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 0));
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        Vec3 top = at(helper, 18.5, DECK + 5, 4.5);
        Vec3 bottom = at(helper, 5.5, DECK + 1, 4.5);
        walker.goesTo(
                helper,
                top,
                "up the scaffolding",
                500,
                w -> assertNear(helper, w.body.position(), top, REACH, "on top of the wall"),
                w -> w.goesTo(
                        helper,
                        bottom,
                        "down through the tower",
                        500,
                        back -> assertNear(helper, back.body.position(), bottom, REACH, "at the foot again")));
    }

    /** Across a pool two deep and out onto a bank level with the water. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void swimsAcrossAPoolAndClimbsOut(GameTestHelper helper) {
        // banks at x 2..6 and 13..20 level with the water, a pool between them two deep across the whole deck — the
        // only way over — in a basin that holds it: a floor, its ends under the banks, its sides
        deck(helper, 2, 2, 20, 8);
        fill(helper, 6, DECK - 2, 1, 13, DECK - 2, 9, STONE);
        fill(helper, 6, DECK - 1, 1, 6, DECK - 1, 9, STONE);
        fill(helper, 13, DECK - 1, 1, 13, DECK - 1, 9, STONE);
        // the sides up past a jump, so they are no walkway round the water
        fill(helper, 6, DECK - 1, 1, 13, DECK + 3, 1, STONE);
        fill(helper, 6, DECK - 1, 9, 13, DECK + 3, 9, STONE);
        fill(helper, 7, DECK - 1, 2, 12, DECK, 8, Blocks.WATER.defaultBlockState());
        Walker walker = Walker.at(helper, 4, 5, mover -> {});
        Vec3 goal = at(helper, 17.5, DECK + 1, 5.5);
        walker.goesTo(helper, goal, "across the water and out", 600, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "on the far bank");
            helper.assertTrue(
                    w.firstPath != null && w.firstPath.count(NavPath.SWIM) >= 1, "swum: " + describe(w.firstPath));
        });
    }

    /**
     * A body two columns wide and three blocks tall across the same pool and out: in off the bank, swum, and climbed out
     * with its footing on the far bank while the rest of it is still over the water.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aWideBodySwimsAcrossAPoolAndClimbsOut(GameTestHelper helper) {
        deck(helper, 2, 2, 20, 8);
        fill(helper, 6, DECK - 2, 1, 13, DECK - 2, 9, STONE);
        fill(helper, 6, DECK - 1, 1, 6, DECK - 1, 9, STONE);
        fill(helper, 13, DECK - 1, 1, 13, DECK - 1, 9, STONE);
        fill(helper, 6, DECK - 1, 1, 13, DECK + 4, 1, STONE);
        fill(helper, 6, DECK - 1, 9, 13, DECK + 4, 9, STONE);
        fill(helper, 7, DECK - 1, 2, 12, DECK, 8, Blocks.WATER.defaultBlockState());
        Walker walker = Walker.at(
                helper,
                3,
                5,
                DECK + 1,
                mover -> {},
                root -> root.addComponent(new BodyShapeComponent().standing(1.4f, 3.1f, 2.6f)));
        Vec3 goal = at(helper, 17.0, DECK + 1, 5.0);
        double reach = 0.7 * 0.1 + 0.7 * 1.1 + 0.01;
        walker.goesTo(helper, goal, "across the water and out", 700, w -> {
            assertNear(helper, w.body.position(), goal, reach, "on the far bank");
            helper.assertTrue(
                    w.firstPath != null && w.firstPath.count(NavPath.SWIM) >= 1 && w.firstPath.count(NavPath.JUMP) == 0,
                    "swum and climbed out: " + describe(w.firstPath));
        });
    }

    /** Through a shut oak door it opens, lined up with the doorway, and shut behind it. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void opensADoorGoesThroughAndShutsIt(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        fill(helper, 12, DECK + 1, 2, 12, DECK + 3, 8, STONE);
        BlockPos door = new BlockPos(12, DECK + 1, 5);
        door(helper, Blocks.OAK_DOOR, door, Direction.EAST, false);
        Walker walker = Walker.at(helper, 4, 5, mover -> mover.setCapability(NavCapabilities.OPEN_DOORS, true));
        Vec3 goal = at(helper, 19.5, DECK + 1, 5.5);
        walker.goesTo(helper, goal, "through the door", 400, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "beyond the door");
            helper.assertTrue(
                    w.firstPath != null && w.firstPath.count(NavPath.DOOR) == 1, "a door: " + describe(w.firstPath));
            helper.assertTrue(w.sawOpen(door), "the door was opened");
            helper.assertFalse(helper.getBlockState(door).getValue(DoorBlock.OPEN), "and shut behind it");
        });
        walker.watch(door);
    }

    /** Through a shut fence gate it opens, and shut behind it. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void opensAGateGoesThroughAndShutsIt(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        fill(helper, 12, DECK + 1, 2, 12, DECK + 1, 8, Blocks.OAK_FENCE.defaultBlockState());
        BlockPos gate = new BlockPos(12, DECK + 1, 5);
        put(
                helper,
                gate.getX(),
                gate.getY(),
                gate.getZ(),
                Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.EAST));
        Walker walker = Walker.at(helper, 4, 5, mover -> mover.setCapability(NavCapabilities.OPEN_GATES, true));
        Vec3 goal = at(helper, 19.5, DECK + 1, 5.5);
        walker.goesTo(helper, goal, "through the gate", 400, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "beyond the gate");
            helper.assertTrue(w.sawOpen(gate), "the gate was opened");
            helper.assertFalse(helper.getBlockState(gate).getValue(FenceGateBlock.OPEN), "and shut behind it");
        });
        walker.watch(gate);
    }

    /**
     * An add-on's door (doc 50 §5.10): cherry doors made keycard doors by an openable registered for them —
     * opening one is the add-on's own area, which needs its own capability: a body with a keycard and no hand for
     * doors plans through one, opens it and shuts it behind; one with a hand for doors and no keycard stays out.
     *
     * <p>Its own batch: it builds the block table again, which every level's navigation is built from — nothing
     * else may be building then. Cherry doors stay keycard doors for the rest of the run; nothing else uses them.
     */
    @GameTest(template = "nav_area", batch = "navigation_openables", timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void opensAnAddOnsDoorAsItsOpenableSays(GameTestHelper helper) {
        NavCapability keycard = NavCapabilities.register("es:gametest_keycard");
        NavArea swipe =
                NavAreas.register(NavArea.builder("es:gametest_swipe").move().requires(keycard));
        NavOpenables.register("es:gametest_cherry_doors", new NavOpenable() {
            @Override
            public boolean matches(BlockState state) {
                return state.is(Blocks.CHERRY_DOOR);
            }

            @Override
            public Passage passage() {
                return Passage.DOOR;
            }

            @Override
            public boolean isOpen(BlockState state) {
                return NavOpenables.DOORS.isOpen(state);
            }

            @Override
            public boolean opensByHand(BlockState state) {
                return true;
            }

            @Override
            public Direction.Axis axis(BlockState state) {
                return NavOpenables.DOORS.axis(state);
            }

            @Override
            public boolean isUpper(BlockState state) {
                return NavOpenables.DOORS.isUpper(state);
            }

            @Override
            public NavArea area() {
                return swipe;
            }

            @Override
            public boolean open(Level level, BlockPos pos, BlockState state, Entity opener) {
                return NavOpenables.DOORS.open(level, pos, state, opener);
            }

            @Override
            public void close(Level level, BlockPos pos, BlockState state, Entity closer) {
                NavOpenables.DOORS.close(level, pos, state, closer);
            }
        });
        NavBlockTable.rebuild();

        deck(helper, 2, 2, 22, 8);
        fill(helper, 12, DECK + 1, 2, 12, DECK + 3, 8, STONE);
        BlockPos door = new BlockPos(12, DECK + 1, 5);
        door(helper, Blocks.CHERRY_DOOR, door, Direction.EAST, false);
        // the default nav mover: passes doors, opens none — and here, a keycard
        Walker walker = Walker.at(helper, 4, 5, mover -> mover.setCapability(keycard, true));
        Vec3 goal = at(helper, 19.5, DECK + 1, 5.5);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        walker.goesTo(
                helper,
                goal,
                "through the keycard door",
                400,
                w -> {
                    assertNear(helper, w.body.position(), goal, REACH, "beyond the door");
                    helper.assertTrue(
                            w.firstPath != null && w.firstPath.count(NavPath.DOOR) == 1,
                            "a door opened on the way: " + describe(w.firstPath));
                    helper.assertTrue(w.sawOpen(door), "the door was opened");
                    helper.assertFalse(helper.getBlockState(door).getValue(DoorBlock.OPEN), "and shut behind it");
                },
                w -> helper.startSequence()
                        // the door's shutting rebuilds its section: asked before that is published, the search would
                        // still see it open
                        .thenWaitUntil(() -> helper.assertTrue(system.isSettled(), "rebuilding after the door shut"))
                        .thenExecute(() -> {
                            Vec3 from = at(helper, 4.5, DECK + 1, 5.5);
                            NavPathfinder.Result handed = system.findPathSync(
                                    NavPathQuery.of(NavAgent.HUMANOID, from.x, from.y, from.z, goal.x, goal.y, goal.z));
                            helper.assertTrue(
                                    handed.status() == NavPathfinder.Status.PARTIAL,
                                    "a body that opens doors and has no keycard stays out: " + handed.status());
                            w.discard();
                        })
                        .thenSucceed());
        walker.watch(door);
    }

    /**
     * Whether {@link #anAddOnsOpenableThatThrowsIsContained}'s openable throws when asked its kind of passage — only
     * while that is asked, so no block table built later fails on it. Static: registering again gives back the first.
     */
    private static volatile boolean brokenPassage;

    /**
     * An add-on's openable that throws (doc 50 §5.10): its matcher on one block — a class
     * its optional dependency did not bring — is taken not to match, so that block is still the built-in gate rather
     * than solid; its opening, shutting and kind of passage throwing are taken as shut, and the tick goes on.
     *
     * <p>Its own batch, as {@link #opensAnAddOnsDoorAsItsOpenableSays}. Warped and crimson fence gates stay this
     * add-on's for the rest of the run; nothing else uses them.
     */
    @GameTest(template = "nav_area", batch = "navigation_openables_broken")
    @PrefixGameTestTemplate(false)
    public static void anAddOnsOpenableThatThrowsIsContained(GameTestHelper helper) {
        NavOpenables.register("es:gametest_broken_gates", new NavOpenable() {
            @Override
            public boolean matches(BlockState state) {
                if (state.is(Blocks.WARPED_FENCE_GATE)) {
                    throw new NoClassDefFoundError("gametest: a class an optional dependency did not bring");
                }
                return state.is(Blocks.CRIMSON_FENCE_GATE);
            }

            @Override
            public Passage passage() {
                if (brokenPassage) {
                    throw new IllegalStateException("gametest: a passage it cannot say");
                }
                return Passage.GATE;
            }

            @Override
            public boolean isOpen(BlockState state) {
                return NavOpenables.GATES.isOpen(state);
            }

            @Override
            public boolean opensByHand(BlockState state) {
                return true;
            }

            @Override
            public Direction.Axis axis(BlockState state) {
                return NavOpenables.GATES.axis(state);
            }

            @Override
            public NavArea area() {
                return NavAreas.GATE;
            }

            // each leaves a mark over the gate, then throws
            @Override
            public boolean open(Level level, BlockPos pos, BlockState state, Entity opener) {
                level.setBlock(pos.above(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                throw new NoClassDefFoundError("gametest: an opening that throws");
            }

            @Override
            public void close(Level level, BlockPos pos, BlockState state, Entity closer) {
                level.setBlock(pos.above(), Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                throw new IllegalStateException("gametest: a shutting that throws");
            }
        });
        NavBlockTable.rebuild();

        BlockState warped = Blocks.WARPED_FENCE_GATE.defaultBlockState();
        helper.assertTrue(
                NavBlockTable.openableOf(warped) == NavOpenables.GATES,
                "a block the add-on's matcher throws on is still the built-in gate");
        helper.assertTrue(
                NavBlockInfo.kind(NavBlockTable.info(warped)) == NavBlockInfo.GATE,
                "and a gate to the block table, not solid");

        BlockPos gate = new BlockPos(5, DECK + 1, 5);
        put(helper, gate.getX(), gate.getY(), gate.getZ(), Blocks.CRIMSON_FENCE_GATE.defaultBlockState());
        BlockPos at = helper.absolutePos(gate);
        Entity opener = helper.spawnWithNoFreeWill(EntityType.PIG, 4.5f, DECK + 1, 5.5f);
        helper.assertFalse(
                NavDoors.open(helper.getLevel(), at, opener, NavAgent.HUMANOID),
                "an opening that throws opens nothing");
        helper.assertTrue(helper.getBlockState(gate.above()).is(Blocks.GOLD_BLOCK), "the add-on's opening was asked");
        helper.assertFalse(helper.getBlockState(gate).getValue(FenceGateBlock.OPEN), "and the gate is shut");

        put(
                helper,
                gate.getX(),
                gate.getY(),
                gate.getZ(),
                Blocks.CRIMSON_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.OPEN, true));
        NavDoors.close(helper.getLevel(), at, opener);
        helper.assertTrue(helper.getBlockState(gate.above()).is(Blocks.IRON_BLOCK), "the add-on's shutting was asked");
        helper.assertTrue(helper.getBlockState(gate).getValue(FenceGateBlock.OPEN), "and the gate is left open");

        boolean door;
        brokenPassage = true;
        try {
            door = NavDoors.isDoor(helper.getBlockState(gate));
        } finally {
            brokenPassage = false;
        }
        helper.assertFalse(door, "a kind of passage it cannot say is no door's");
        opener.discard();
        helper.succeed();
    }

    /**
     * An openable is refused an area opening one may not be (doc 50 §5.10): ground, swimming — the search's estimate
     * prices it at swimming's pace, and a door is walked — or one of the two situations.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOpenableOpenedAsNoMoveWalkedIsRefused(GameTestHelper helper) {
        for (NavArea area : List.of(NavAreas.DEFAULT, NavAreas.SWIM, NavAreas.DOORWAY, NavAreas.UNDERWATER)) {
            String id = "es:gametest_opened_as_" + area.id().substring(area.id().indexOf(':') + 1);
            try {
                NavOpenables.register(id, gateOpenedAs(area));
                helper.fail("an openable opened as " + area.id() + " was registered");
            } catch (IllegalArgumentException refused) {
                helper.assertTrue(NavOpenables.byId(id) == null, "and is not kept: " + id);
            }
        }
        helper.assertTrue(
                NavOpenables.register("es:gametest_opened_as_jump", gateOpenedAs(NavAreas.JUMP))
                                .area()
                        == NavAreas.JUMP,
                "a kind of move walked is: a jump's");
        helper.succeed();
    }

    /** A gate that matches no block, opened as {@code area}. */
    private static NavOpenable gateOpenedAs(NavArea area) {
        return new NavOpenable() {
            @Override
            public boolean matches(BlockState state) {
                return false;
            }

            @Override
            public Passage passage() {
                return Passage.GATE;
            }

            @Override
            public boolean isOpen(BlockState state) {
                return false;
            }

            @Override
            public boolean opensByHand(BlockState state) {
                return true;
            }

            @Override
            public Direction.Axis axis(BlockState state) {
                return Direction.Axis.X;
            }

            @Override
            public NavArea area() {
                return area;
            }

            @Override
            public boolean open(Level level, BlockPos pos, BlockState state, Entity opener) {
                return false;
            }

            @Override
            public void close(Level level, BlockPos pos, BlockState state, Entity closer) {}
        };
    }

    // ---- on the way ----

    /** A wall put across its way while it walks: a new path, round it. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 800)
    @PrefixGameTestTemplate(false)
    public static void findsAWayRoundAWallPutInItsWay(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 12);
        Walker walker = Walker.at(helper, 3, 4, mover -> {});
        Vec3 goal = at(helper, 24.5, DECK + 1, 4.5);
        walker.goesTo(helper, goal, "round the wall put in its way", 600, w -> {
            assertNear(helper, w.body.position(), goal, REACH, "there all the same");
            helper.assertTrue(w.paths >= 2, "found its way again: " + w.paths + " paths");
        });
        walker.onTick(w -> {
            if (w.ticks == 30) {
                // across the straight way from x 14, z 2..8 — round its end at z 9 and beyond
                fill(helper, 14, DECK + 1, 2, 14, DECK + 3, 8, STONE);
            }
        });
    }

    /**
     * A goal body that moves while it is followed: a new path to where it went within half a second — Unreal's goal
     * tether. The stand starts beyond a wall, so the way goes round its end; it is moved back to the body's side while
     * the body is still on the first stretch, where nothing else would notice — the last point is walked to the goal
     * only on the last stretch, and the body is on its way.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 700)
    @PrefixGameTestTemplate(false)
    public static void followsAGoalThatMoves(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 26);
        fill(helper, 14, DECK + 1, 2, 14, DECK + 3, 20, STONE);
        Entity target = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(24, DECK + 1, 4));
        Walker walker = Walker.at(helper, 3, 4, mover -> {});
        int[] movedAt = {-1};
        walker.goesTo(helper, MoveRequest.toActor(target), "after the stand", 500, w -> {
            double left = Math.hypot(w.body.getX() - target.getX(), w.body.getZ() - target.getZ());
            helper.assertTrue(left < 1.0, "beside where it went: " + left + " away");
            helper.assertTrue(
                    w.pathChangedAt - movedAt[0] <= 15,
                    "a new path " + (w.pathChangedAt - movedAt[0]) + " ticks after it moved");
            helper.assertTrue(w.ticks - movedAt[0] <= 80, "there " + (w.ticks - movedAt[0]) + " ticks after it moved");
        });
        walker.onTick(w -> {
            if (w.ticks == 20) {
                movedAt[0] = w.ticks;
                Vec3 moved = at(helper, 8.5, DECK + 1, 4.5);
                target.teleportTo(moved.x, moved.y, moved.z);
            }
        });
    }

    /**
     * Asked again every tick from inside the body's own tick, as a chase written on a tick event asks: an answer lands
     * after the level's tick that follows its asking, so a request that cancelled the search out would never get one
     * — it gets there all the same. Asked from the test's own step instead, which runs after the level
     * hands its answers out, it would get there either way.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aChaseAskedForEveryTickGetsThere(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        Entity target = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(22, DECK + 1, 5));
        ChasesEveryTick.register();
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(3, DECK + 1, 5));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Chaser");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new AIControllerComponent());
            root.addComponent(new PathFollowingComponent());
            // before the nav mover, so the move it asks for is the one followed that same tick
            root.addComponent(new ChasesEveryTick());
            root.addComponent(new NavMoverComponent());
            return root;
        });
        Walker walker = new Walker(body);
        ChasesEveryTick chaser = ESEntityRuntime.find(body, ChasesEveryTick.class);
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> chaser.target = target)
                .thenWaitUntil(() -> helper.assertTrue(
                        walker.results.stream().anyMatch(r -> r.isSuccess()),
                        "still on its way after " + chaser.asked + " asks, at " + where(helper, body.position())))
                .thenExecute(() -> {
                    chaser.target = null;
                    // nineteen blocks at a walk is ninety ticks
                    helper.assertTrue(chaser.asked < 140, "there after " + chaser.asked + " ticks of asking");
                    helper.assertTrue(
                            walker.results.stream().anyMatch(r -> r.has(PathFollowingResult.NEW_REQUEST)),
                            "each ask replaced the last");
                    double left = Math.hypot(body.getX() - target.getX(), body.getZ() - target.getZ());
                    helper.assertTrue(left < 1.0, "beside it: " + left);
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /**
     * A producer that asks its AI to go to {@link #target}, or {@link #location}, every tick it is asked for its
     * input — a chase on Tick.
     */
    public static final class ChasesEveryTick extends InputProducerComponent {

        public static final String TYPE = "estest_chases_every_tick";
        private static boolean registered;

        @Nullable
        Entity target;

        @Nullable
        Vec3 location;

        int asked;

        static void register() {
            if (!registered) {
                registered = true;
                ESComponents.register(TYPE, ChasesEveryTick::new);
            }
        }

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void produceInput(int simTick, MoveIntentBuilder out) {
            AIControllerComponent ai =
                    owner() == null ? null : owner().getComponentInParent(AIControllerComponent.class);
            if (target != null && ai != null) {
                ai.moveToActor(target);
                asked++;
            } else if (location != null && ai != null) {
                ai.moveToLocation(location);
                asked++;
            }
        }
    }

    /**
     * Its nav mover switched off part way: the move ends, and none is taken while it is off; its mover switched off
     * part way: the move ends a second later, rather than waiting for ever on a mover that no longer asks.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 700)
    @PrefixGameTestTemplate(false)
    public static void aMoveNothingCarriesOutEnds(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        Walker walker = Walker.at(helper, 3, 5, mover -> {});
        Vec3 goal = at(helper, 24.5, DECK + 1, 5.5);
        CharacterMovementComponent mover = ESEntityRuntime.find(walker.body, CharacterMovementComponent.class);
        int[] told = {0};
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(
                        () -> helper.assertTrue(walker.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenIdle(20)
                .thenExecute(() -> walker.mover.setEnabled(false))
                .thenExecute(() -> {
                    helper.assertTrue(walker.results.size() == 1, "the move ended: " + walker.results);
                    PathFollowingResult ended = walker.lastResult;
                    helper.assertTrue(
                            ended.code() == PathFollowingResult.Code.ABORTED
                                    && ended.has(PathFollowingResult.MOVEMENT_STOP),
                            "as stopped: " + ended);
                    MoveRequestResult refused = walker.ai.moveToLocation(goal);
                    helper.assertTrue(
                            refused.code() == MoveRequestResult.Code.FAILED,
                            "nothing would carry a move out: " + refused);
                    helper.assertTrue(walker.results.size() == 1, "and nothing was told of it");
                })
                .thenExecute(() -> walker.mover.setEnabled(true))
                .thenExecute(
                        () -> helper.assertTrue(walker.ai.moveToLocation(goal).isSuccessful(), "asked again"))
                .thenIdle(10)
                .thenExecute(() -> {
                    told[0] = walker.results.size();
                    mover.setEnabled(false);
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.results.size() > told[0], "still waiting"))
                .thenExecute(() -> helper.assertTrue(
                        walker.lastResult.code() == PathFollowingResult.Code.ABORTED
                                && walker.lastResult.has(PathFollowingResult.MOVEMENT_STOP),
                        "ended: " + walker.lastResult))
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /** Stopped by its controller part way, then paused and resumed on another move: stops, and goes on. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 700)
    @PrefixGameTestTemplate(false)
    public static void stoppedPausedAndResumed(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 8);
        Walker walker = Walker.at(helper, 3, 5, mover -> {});
        Vec3 goal = at(helper, 26.5, DECK + 1, 5.5);
        double[] paused = new double[1];
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(
                        () -> helper.assertTrue(walker.ai.moveToLocation(goal).isSuccessful(), "asked"))
                .thenIdle(20)
                .thenExecute(() -> walker.ai.stopMovement())
                .thenExecute(() -> {
                    PathFollowingResult stopped = walker.lastResult;
                    helper.assertTrue(
                            stopped != null
                                    && stopped.code() == PathFollowingResult.Code.ABORTED
                                    && stopped.has(PathFollowingResult.MOVEMENT_STOP)
                                    && stopped.has(PathFollowingResult.FORCED_SCRIPT),
                            "stopped: " + stopped);
                })
                .thenIdle(3)
                .thenExecute(() ->
                        helper.assertTrue(walker.horizontalSpeed() < 0.2, "standing: " + walker.horizontalSpeed()))
                .thenExecute(
                        () -> helper.assertTrue(walker.ai.moveToLocation(goal).isSuccessful(), "asked again"))
                .thenIdle(15)
                .thenExecute(() -> helper.assertTrue(walker.following.pauseMove(PathFollower.ANY_REQUEST), "paused"))
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(walker.following.status() == PathFollowingStatus.PAUSED, "still paused");
                    helper.assertTrue(walker.horizontalSpeed() < 0.2, "and standing: " + walker.horizontalSpeed());
                    paused[0] = walker.body.getX();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(Math.abs(walker.body.getX() - paused[0]) < 0.05, "it stayed paused");
                    helper.assertTrue(walker.following.resumeMove(PathFollower.ANY_REQUEST), "resumed");
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.results.size() == 2, "the second ends"))
                .thenExecute(() -> {
                    helper.assertTrue(walker.lastResult.isSuccess(), "and got there: " + walker.lastResult);
                    assertNear(helper, walker.body.position(), goal, REACH, "at the place");
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /** A path found at once, and no path at all — a straight walk: both get there. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 700)
    @PrefixGameTestTemplate(false)
    public static void aPathFoundAtOnceAndAStraightWalk(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        Walker walker = Walker.at(helper, 3, 5, mover -> {});
        Vec3 far = at(helper, 24.5, DECK + 1, 5.5);
        Vec3 back = at(helper, 6.5, DECK + 1, 5.5);
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> {
                    MoveRequestResult result =
                            walker.ai.moveTo(MoveRequest.toLocation(far).setAsyncPathfinding(false));
                    helper.assertTrue(result.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL, "asked: " + result);
                    helper.assertTrue(
                            walker.following.status() == PathFollowingStatus.MOVING,
                            "the path found then and there: " + walker.following.status());
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.results.size() == 1, "the first ends"))
                .thenExecute(() -> {
                    helper.assertTrue(walker.lastResult.isSuccess(), "got there: " + walker.lastResult);
                    MoveRequestResult result =
                            walker.ai.moveTo(MoveRequest.toLocation(back).setUsePathfinding(false));
                    helper.assertTrue(result.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL, "asked: " + result);
                    NavPath path = walker.following.path();
                    helper.assertTrue(path != null && path.size() == 2, "a straight line: " + describe(path));
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.results.size() == 2, "the second ends"))
                .thenExecute(() -> {
                    helper.assertTrue(walker.lastResult.isSuccess(), "got back: " + walker.lastResult);
                    assertNear(helper, walker.body.position(), back, REACH, "where it walked straight to");
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /** A patrol: each place asked for by the listener told the last one was reached — from inside its notice. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aPatrolAskedForFromTheListener(GameTestHelper helper) {
        deck(helper, 2, 2, 20, 20);
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        List<Vec3> stops = List.of(
                at(helper, 16.5, DECK + 1, 4.5), at(helper, 16.5, DECK + 1, 16.5), at(helper, 4.5, DECK + 1, 16.5));
        int[] next = {0};
        walker.ai.addMoveCompletedListener((id, result) -> {
            if (result.isSuccess() && next[0] < stops.size()) {
                walker.ai.moveToLocation(stops.get(next[0]++));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> walker.ai.moveToLocation(stops.get(next[0]++)))
                .thenWaitUntil(() -> helper.assertTrue(
                        walker.results.size() == stops.size() && walker.following.status() == PathFollowingStatus.IDLE,
                        "patrolling: " + walker.results))
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.results.stream().allMatch(PathFollowingResult::isSuccess),
                            "every stop reached: " + walker.results);
                    assertNear(helper, walker.body.position(), stops.get(stops.size() - 1), REACH, "at the last stop");
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /** A goal body gone part way: the move goes on to where it was last, as Unreal's keeps its last destination. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aGoalThatIsGoneIsGoneToWhereItWas(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        Entity target = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(20, DECK + 1, 5));
        Vec3 last = target.position();
        Walker walker = Walker.at(helper, 3, 5, mover -> {});
        walker.goesTo(helper, MoveRequest.toActor(target), "to where the stand was", 400, w -> {
            double left = Math.hypot(w.body.getX() - last.x, w.body.getZ() - last.z);
            helper.assertTrue(left < 1.0, "where it was: " + left + " away");
        });
        walker.onTick(w -> {
            if (w.ticks == 20) {
                target.discard();
            }
        });
    }

    /**
     * A body on a ledge two blocks over the one it is sent to, right beside it: not there — its feet are two blocks
     * above the other's, as Unreal measures while following. Measured to the other's middle with its half height
     * added, it once counted as there and stood on the ledge.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnALedgeOverItsGoalComesDown(GameTestHelper helper) {
        fill(helper, 2, DECK + 2, 2, 8, DECK + 2, 8, STONE);
        deck(helper, 9, 2, 20, 8);
        // 0.65 across from the body at the ledge's edge — within the reach (0.04 + 0.44 + its own 0.25) — and down two
        Entity target = helper.spawn(EntityType.ARMOR_STAND, new Vec3(9.15, DECK + 1, 5.5));
        Walker walker = Walker.at(helper, 8, 5, DECK + 3, mover -> {});
        walker.goesTo(
                helper,
                MoveRequest.toActor(target),
                "down to the stand",
                300,
                w -> helper.assertTrue(
                        w.body.getY() < at(helper, 0, DECK + 1.5, 0).y,
                        "come down off the ledge: " + where(helper, w.body.position())));
    }

    /** Told it takes no drop deeper than two, it does not take three: as near as there is a way, partial. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatWillNotDropThatFarStopsAtTheEdge(GameTestHelper helper) {
        fill(helper, 2, DECK + 3, 2, 10, DECK + 3, 6, STONE);
        deck(helper, 11, 2, 24, 6);
        Walker walker = Walker.at(helper, 3, 4, DECK + 4, mover -> mover.setMaxDropHeight(2f));
        Vec3 goal = at(helper, 20.5, DECK + 1, 4.5);
        walker.endsAs(
                helper, MoveRequest.toLocation(goal), PathFollowingResult.Code.BLOCKED, "down the ledge", 400, w -> {
                    helper.assertTrue(w.lastResult.has(PathFollowingResult.PARTIAL_PATH), "partial: " + w.lastResult);
                    helper.assertTrue(
                            w.body.getY() > goal.y + 2.5, "still on top: " + where(helper, w.body.position()));
                    helper.assertTrue(w.body.getX() > goal.x - 11, "at the edge: " + where(helper, w.body.position()));
                });
    }

    /** Standing, with something to look at: it looks at it — its controller's focus is its control rotation. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aBodyLooksAtItsFocus(GameTestHelper helper) {
        deck(helper, 2, 2, 14, 14);
        Entity target = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(11, DECK + 1, 11));
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> walker.ai.setFocus(target, AIControllerComponent.FOCUS_GAMEPLAY))
                .thenIdle(5)
                .thenExecute(() -> {
                    Vec3 eyes = walker.body.getEyePosition();
                    Vec3 its = target.getEyePosition();
                    double across = Math.hypot(its.x - eyes.x, its.z - eyes.z);
                    float toward = (float) Math.toDegrees(Math.atan2(-(its.x - eyes.x), its.z - eyes.z));
                    float up = (float) -Math.toDegrees(Math.atan2(its.y - eyes.y, across));
                    float yaw = walker.ai.getControlRotation().y;
                    float pitch = walker.ai.getControlRotation().x;
                    helper.assertTrue(
                            Math.abs(Mth.wrapDegrees(yaw - toward)) < 3f,
                            "looking at it: yaw " + yaw + " for " + toward);
                    helper.assertTrue(
                            Math.abs(pitch - up) < 1f, "at its eyes, a living body: pitch " + pitch + " for " + up);
                })
                .thenExecute(() -> walker.ai.clearFocus(AIControllerComponent.FOCUS_GAMEPLAY))
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /**
     * Held where it stands by nothing the navigation knows — its legs give out, its speed taken to nothing — with the
     * way open: blocked, once its feet have not moved for ten samples.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatCannotMoveIsBlocked(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 6);
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        Vec3 goal = at(helper, 20.5, DECK + 1, 4.5);
        int[] heldAt = {0};
        walker.endsAs(
                helper,
                MoveRequest.toLocation(goal),
                PathFollowingResult.Code.BLOCKED,
                "held where it stands",
                400,
                w -> {
                    helper.assertFalse(w.lastResult.has(PathFollowingResult.PARTIAL_PATH), "not a partial path");
                    helper.assertTrue(w.body.getX() < goal.x - 8, "it did not get far");
                    int waited = w.ticks - heldAt[0];
                    // ten samples half a second apart from when it stopped: four and a half seconds and a little
                    helper.assertTrue(waited >= 85 && waited <= 130, "blocked " + waited + " ticks after it was held");
                });
        walker.onTick(w -> {
            if (w.ticks == 10) {
                heldAt[0] = w.ticks;
                w.body.getAttribute(Attributes.MOVEMENT_SPEED)
                        .addTransientModifier(new AttributeModifier(
                                ResourceLocation.fromNamespaceAndPath("estest", "held"),
                                -1.0,
                                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        });
    }

    /** A goal up on a pillar it cannot get onto: as near as it gets, then blocked by a partial path. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aGoalOutOfReachEndsAtThePartialPath(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 8);
        fill(helper, 18, DECK + 1, 4, 20, DECK + 3, 6, STONE);
        Walker walker = Walker.at(helper, 4, 5, mover -> {});
        Vec3 goal = at(helper, 19.5, DECK + 4, 5.5);
        MoveRequest request = MoveRequest.toLocation(goal);
        walker.endsAs(helper, request, PathFollowingResult.Code.BLOCKED, "the pillar's top", 500, w -> {
            helper.assertTrue(w.lastResult.has(PathFollowingResult.PARTIAL_PATH), "a partial path: " + w.lastResult);
            // the nearest place is a column beside the pillar, two across from its middle, stood on within the reach
            double across = Math.hypot(w.body.getX() - goal.x, w.body.getZ() - goal.z);
            helper.assertTrue(across < 2.6, "as near the pillar as it gets: " + across);
            helper.assertFalse(w.following.didMoveReachGoal(), "and not there");
        });
    }

    /** Asked to go where it stands: done at once, and told so. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aBodyAlreadyThereIsToldAtOnce(GameTestHelper helper) {
        deck(helper, 2, 2, 10, 10);
        Walker walker = Walker.at(helper, 5, 5, mover -> {});
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> {
                    MoveRequestResult result = walker.ai.moveToLocation(walker.body.position());
                    helper.assertTrue(result.code() == MoveRequestResult.Code.ALREADY_AT_GOAL, "answered " + result);
                    helper.assertTrue(
                            walker.results.size() == 1
                                    && walker.lastResult.isSuccess()
                                    && walker.lastResult.has(PathFollowingResult.ALREADY_AT_GOAL),
                            "told " + walker.results);
                    helper.assertTrue(walker.ids.get(0) == result.moveId(), "with its id");
                    helper.assertTrue(walker.following.status() == PathFollowingStatus.IDLE, "and idle");
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /**
     * Asked again on the way — farther on, as a chase asks — the first move is replaced, and the body never so much as
     * slows while the new path is found: it carries on along the old one. Straight on, so no turn slows it either; let
     * go for even the tick the path takes, it would brake to about half its speed.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aMoveAskedForAgainOnTheWayDoesNotStop(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 8);
        Walker walker = Walker.at(helper, 3, 4, mover -> {});
        Vec3 first = at(helper, 16.5, DECK + 1, 4.5);
        Vec3 second = at(helper, 26.5, DECK + 1, 4.5);
        double[] slowest = {Double.MAX_VALUE};
        long[] firstId = {0};
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> firstId[0] = walker.ai.moveToLocation(first).moveId())
                .thenIdle(30)
                .thenExecute(() -> {
                    MoveRequestResult again = walker.ai.moveToLocation(second);
                    helper.assertTrue(again.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL, "answered " + again);
                    helper.assertTrue(walker.ids.size() == 1 && walker.ids.get(0) == firstId[0], "the first ended");
                    PathFollowingResult replaced = walker.lastResult;
                    helper.assertTrue(
                            replaced.code() == PathFollowingResult.Code.ABORTED
                                    && replaced.has(PathFollowingResult.NEW_REQUEST)
                                    && replaced.has(PathFollowingResult.FORCED_SCRIPT),
                            "replaced by a new request from a script: " + replaced);
                })
                .thenExecuteFor(6, () -> slowest[0] = Math.min(slowest[0], walker.horizontalSpeed()))
                .thenExecute(() -> helper.assertTrue(
                        slowest[0] > 3.5, "kept walking while its new path was found: slowest " + slowest[0]))
                .thenWaitUntil(() -> helper.assertTrue(walker.results.size() == 2, "the second ends"))
                .thenExecute(() -> {
                    helper.assertTrue(walker.lastResult.isSuccess(), "the second got there: " + walker.lastResult);
                    assertNear(helper, walker.body.position(), second, REACH, "at the second place");
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    // ---- what the debug view reads (doc 50 §5.6) ----

    /**
     * A body somebody's F3+R is on keeps what its searches went through — every node, what reaching it cost, the path
     * it gave — and one nobody looks at keeps nothing; the view reads its move as it goes, and how it ended.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 700)
    @PrefixGameTestTemplate(false)
    public static void aWatchedBodyKeepsItsSearchAndTheViewReadsItsMove(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 22);
        fill(helper, 12, DECK + 1, 2, 12, DECK + 3, 17, STONE);
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        Vec3 goal = at(helper, 20.5, DECK + 1, 6.5);
        Vec3 back = at(helper, 6.5, DECK + 1, 6.5);
        Vec3[] askedFrom = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> {
                    helper.assertTrue(
                            walker.ai
                                    .moveTo(MoveRequest.toLocation(goal).setAsyncPathfinding(false))
                                    .isSuccessful(),
                            "asked, found at once");
                    helper.assertTrue(walker.following.lastSearch() == null, "nobody looking: nothing kept");
                    walker.ai.stopMovement();
                    walker.following.setRecordingSearches(true);
                    askedFrom[0] = walker.body.position();
                    helper.assertTrue(walker.ai.moveToLocation(goal).isSuccessful(), "asked again, looked at");
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.following.lastSearch() != null, "its search kept"))
                .thenExecute(() -> {
                    PathFollowingComponent.SearchRecord search = walker.following.lastSearch();
                    NavSearchTrace explored = search.explored();
                    NavPath path = search.path();
                    helper.assertTrue(
                            search.status() == NavPathfinder.Status.SUCCESS && path != null,
                            "found: " + search.status());
                    helper.assertTrue(path == walker.following.path(), "the path it gave is the one followed");
                    helper.assertTrue(
                            search.from().distanceTo(askedFrom[0]) < 0.05
                                    && search.to().distanceTo(goal) < 0.05,
                            "from where it stood to the goal: " + search.from() + " → " + search.to());
                    int closed = explored.closed().cardinality();
                    helper.assertTrue(
                            closed == explored.expanded()
                                    && explored.reached() == explored.count()
                                    && closed > path.size()
                                    && explored.count() > closed
                                    && !explored.truncated(),
                            "round the wall it went wider than its path: " + closed + " expanded of " + explored.count()
                                    + ", " + path.size() + " points");
                    for (int p = 0; p < path.size(); p++) {
                        int node = nodeUnder(explored, path, p);
                        helper.assertTrue(
                                node >= 0 && explored.closed().get(node),
                                "point " + p + " of its path was expanded on the way: " + describe(path));
                    }

                    long now = helper.getLevel().getGameTime();
                    NavDebugPayloads.BodyPath read = NavDebug.bodyPath(walker.body, walker.following, now);
                    helper.assertTrue(
                            read.entityId() == walker.body.getId()
                                    && read.status() == PathFollowingStatus.MOVING.ordinal()
                                    && read.requestId() == walker.following.currentRequestId()
                                    && read.ownPath()
                                    && !read.partial()
                                    && !read.direct()
                                    && read.onSearchedPath(),
                            "read moving, on the path its search gave: " + read.statusLine());
                    helper.assertTrue(
                            read.pathSize() == path.size()
                                    && read.points().length == path.size() * 3
                                    && read.kinds().length == path.size()
                                    && read.points()[3] == path.x(1)
                                    && read.kinds()[1] == path.kind(1),
                            "its path, point for point");
                    helper.assertTrue(read.segmentEnd() == walker.following.currentSegmentEnd(), "where it is on it");
                    Vec3 aim = walker.following.currentTargetLocation();
                    helper.assertTrue(
                            aim != null && read.aim().length == 3 && read.aim()[0] == aim.x && read.aim()[2] == aim.z,
                            "where it is steered");
                    helper.assertTrue(
                            read.goal().length == 3
                                    && Math.abs(read.goal()[0] - goal.x) < 1.0E-6
                                    && Math.abs(read.goal()[2] - goal.z) < 1.0E-6,
                            "where it goes");
                    helper.assertTrue(
                            Math.abs(read.reach() - 0.48f) < 0.005f,
                            "near enough is 0.48 across for this body, Unreal's defaults: " + read.reach());
                    helper.assertTrue(
                            read.lastCode() == PathFollowingResult.Code.ABORTED.ordinal()
                                    && (read.lastFlags() & PathFollowingResult.MOVEMENT_STOP) != 0,
                            "and the move before ended stopped: " + read.lastLine(now));

                    NavDebugPayloads.Trace trace = NavDebug.trace(walker.body.getId(), search);
                    helper.assertTrue(
                            trace.x().length == explored.count()
                                    && trace.closed().cardinality() == closed
                                    && trace.reached() == explored.reached()
                                    && trace.expanded() == closed
                                    && trace.footprint() == 1
                                    && trace.path().length == path.size() * 3
                                    && trace.ends().length == 6,
                            "and as it goes on the wire: " + trace.summary());
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.results.size() == 2, "it got there"))
                .thenExecute(() -> {
                    long now = helper.getLevel().getGameTime();
                    NavDebugPayloads.BodyPath read = NavDebug.bodyPath(walker.body, walker.following, now);
                    helper.assertTrue(
                            read.status() == PathFollowingStatus.IDLE.ordinal()
                                    && read.points().length == 0
                                    && read.pathSize() == 0
                                    && read.aim().length == 0
                                    && read.goal().length == 0,
                            "read idle, with no path: " + read.statusLine());
                    helper.assertTrue(
                            read.lastCode() == PathFollowingResult.Code.SUCCESS.ordinal()
                                    && read.lastTick() <= now
                                    && now - read.lastTick() < 5,
                            "and the move just ended a success: " + read.lastLine(now));

                    walker.following.setRecordingSearches(false);
                    helper.assertTrue(walker.following.lastSearch() == null, "let go when nobody looks any more");
                    helper.assertTrue(
                            walker.ai
                                    .moveTo(MoveRequest.toLocation(back).setAsyncPathfinding(false))
                                    .isSuccessful(),
                            "asked back, found at once");
                    helper.assertTrue(walker.following.lastSearch() == null, "and nothing kept of it");
                    walker.ai.stopMovement();
                    walker.following.setRecordingSearches(true);
                    helper.assertTrue(
                            walker.ai
                                    .moveTo(MoveRequest.toLocation(back).setAsyncPathfinding(false))
                                    .isSuccessful(),
                            "asked back again, looked at");
                    PathFollowingComponent.SearchRecord search = walker.following.lastSearch();
                    helper.assertTrue(
                            search != null && search.path() == walker.following.path(),
                            "a path found at once is kept as well");
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /**
     * A search that never got going — its goal on no cell — is kept too, empty, in place of the one before: shown the
     * older one, the view would say the body has a way it has not.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aSearchThatNeverStartedIsKeptToo(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Walker walker = Walker.at(helper, 4, 4, mover -> {});
        Vec3 there = at(helper, 18.5, DECK + 1, 4.5);
        Vec3 inTheAir = at(helper, 18.5, DECK + 6, 4.5);
        helper.startSequence()
                .thenWaitUntil(() -> walker.ready(helper))
                .thenExecute(() -> {
                    walker.following.setRecordingSearches(true);
                    helper.assertTrue(
                            walker.ai
                                    .moveTo(MoveRequest.toLocation(there).setAsyncPathfinding(false))
                                    .isSuccessful(),
                            "asked somewhere it can go");
                    PathFollowingComponent.SearchRecord found = walker.following.lastSearch();
                    helper.assertTrue(found != null && found.explored().count() > 0, "that search kept");
                    // over built ground, no floor in reach: refused before any search, as Unreal's — ground known to
                    // have none, not ground nobody knows yet (doc 50 §5.8). Asked for on this thread, as a search
                    // would be kept at once — one on a worker is kept a tick on at the soonest
                    helper.assertTrue(
                            walker.ai
                                            .moveTo(MoveRequest.toLocation(inTheAir)
                                                    .setAsyncPathfinding(false))
                                            .code()
                                    == MoveRequestResult.Code.FAILED,
                            "a goal over built ground with no floor, refused");
                    helper.assertTrue(walker.following.lastSearch() == found, "with no search");
                    walker.ai.moveTo(MoveRequest.toLocation(inTheAir)
                            .setAsyncPathfinding(false)
                            .setProjectGoalOnNavigation(false));
                    PathFollowingComponent.SearchRecord none = walker.following.lastSearch();
                    helper.assertTrue(
                            none != found
                                    && none.status() == NavPathfinder.Status.NO_END
                                    && none.explored().count() == 0
                                    && none.explored().reached() == 0
                                    && none.path() == null,
                            "and then one to the air in its place: " + (none == null ? null : none.status()));
                    NavDebugPayloads.Trace trace = NavDebug.trace(walker.body.getId(), none);
                    helper.assertTrue(
                            trace.summary().equals("search No end: 0 nodes, 0 expanded") && trace.ends().length == 6,
                            "read as such: " + trace.summary());
                })
                .thenExecute(walker::discard)
                .thenSucceed();
    }

    /**
     * What a viewer has around them: every body with a running path following within 64 blocks, nearest first — not
     * one farther — and the one their crosshair is on; never their own body. And the bodies told to keep their
     * searches are those, and let go of when nobody looks.
     *
     * <p>Other tests' bodies in this batch may be near enough to be listed too, so this asks only after its own.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void theViewListsWhatIsNearAndLooksAtTheOneInFront(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 22);
        Walker behind = Walker.at(helper, 4, 12, mover -> {});
        Walker ahead = Walker.at(helper, 16, 12, mover -> {});
        Walker far = Walker.at(helper, 21, 12, mover -> {});
        // the viewer's feet well off to the west — 49, 61 and 66 blocks from the three — and their eyes between the
        // first two, on the one ahead
        Vec3 feet = at(helper, -44.5, DECK + 1, 12.5);
        Vec3 eye = at(helper, 8.5, DECK + 2.6, 12.5);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(
                            ahead.body.onGround() && behind.body.onGround() && far.body.onGround(), "standing");
                    helper.assertTrue(ahead.following.isActive() && far.following.isActive(), "following paths");
                })
                .thenExecute(() -> {
                    Vec3 look = ahead.body
                            .getBoundingBox()
                            .getCenter()
                            .subtract(eye)
                            .normalize();
                    NavDebug.Survey survey = NavDebug.survey(helper.getLevel(), feet, eye, look, null);
                    List<Entity> listed = survey.nearestFirst().stream()
                            .map(NavDebug.Seen::body)
                            .toList();
                    helper.assertTrue(
                            listed.contains(behind.body) && listed.contains(ahead.body),
                            "both within 64 listed: " + listed);
                    helper.assertTrue(!listed.contains(far.body), "not the one 66 blocks off");
                    helper.assertTrue(
                            listed.indexOf(behind.body) < listed.indexOf(ahead.body),
                            "nearest first: 49 blocks before 61");
                    helper.assertTrue(
                            survey.focus() != null && survey.focus().body() == ahead.body,
                            "the crosshair is on the one ahead");
                    NavDebug.Survey own = NavDebug.survey(helper.getLevel(), feet, eye, look, ahead.body);
                    helper.assertTrue(
                            own.focus() == null || own.focus().body() != ahead.body,
                            "a viewer is never their own body's onlooker");

                    NavDebug.recordSearchesOf(List.of(ahead.following, behind.following));
                    helper.assertTrue(
                            ahead.following.isRecordingSearches() && behind.following.isRecordingSearches(),
                            "the listed keep their searches");
                    NavDebug.recordSearchesOf(List.of(ahead.following));
                    helper.assertTrue(
                            !behind.following.isRecordingSearches() && ahead.following.isRecordingSearches(),
                            "one no longer watched lets go");
                })
                // nobody views anything here: the next look, four ticks on at most, lets the last one go too
                .thenIdle(6)
                .thenExecute(() -> helper.assertTrue(
                        !ahead.following.isRecordingSearches(), "with no viewer, nobody keeps theirs"))
                .thenExecute(() -> {
                    ahead.discard();
                    behind.discard();
                    far.discard();
                })
                .thenSucceed();
    }

    /** The node of {@code trace} under point {@code p} of {@code path}, or −1. */
    private static int nodeUnder(NavSearchTrace trace, NavPath path, int p) {
        int x = (int) Math.floor(path.x(p) - trace.footprint() / 2.0);
        int z = (int) Math.floor(path.z(p) - trace.footprint() / 2.0);
        for (int i = 0; i < trace.count(); i++) {
            if (trace.x()[i] == x && trace.z()[i] == z && Math.abs(trace.stand16()[i] - path.y(p) * 16.0) <= 1.0) {
                return i;
            }
        }
        return -1;
    }

    // ---- the body ----

    /** A body that follows paths, and what it was told. */
    private static final class Walker {
        final StudioLivingEntity body;
        final AIControllerComponent ai;
        final PathFollowingComponent following;
        final NavMoverComponent mover;
        final List<Long> ids = new ArrayList<>();
        final List<PathFollowingResult> results = new ArrayList<>();
        PathFollowingResult lastResult;
        /** The path the move under way set off on — opening a door or a wall put up changes the ground, and the path. */
        @Nullable
        NavPath firstPath;

        @Nullable
        NavPath lastPath;

        int paths;
        /** The tick the newest path was taken up on. */
        int pathChangedAt;

        int ticks;
        private final List<BlockPos> watched = new ArrayList<>();
        private final List<BlockPos> seenOpen = new ArrayList<>();
        private final List<Consumer<Walker>> tickers = new ArrayList<>();

        private Walker(StudioLivingEntity body) {
            this.body = body;
            this.ai = ESEntityRuntime.find(body, AIControllerComponent.class);
            this.following = ESEntityRuntime.find(body, PathFollowingComponent.class);
            this.mover = ESEntityRuntime.find(body, NavMoverComponent.class);
            ai.addMoveCompletedListener((id, result) -> {
                ids.add(id);
                results.add(result);
                lastResult = result;
            });
        }

        static Walker at(GameTestHelper helper, int x, int z, Consumer<NavMoverComponent> tune) {
            return at(helper, x, z, DECK + 1, tune);
        }

        static Walker at(GameTestHelper helper, int x, int z, int y, Consumer<NavMoverComponent> tune) {
            return at(helper, x, z, y, tune, root -> {});
        }

        /** {@link #at}, with {@code shape} adding to its root what makes its body another shape. */
        static Walker at(
                GameTestHelper helper,
                int x,
                int z,
                int y,
                Consumer<NavMoverComponent> tune,
                Consumer<ESObject> shape) {
            StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, y, z));
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Walker");
                root.addComponent(new CharacterMovementComponent());
                shape.accept(root);
                root.addComponent(new AIControllerComponent());
                root.addComponent(new PathFollowingComponent());
                NavMoverComponent mover = new NavMoverComponent();
                tune.accept(mover);
                root.addComponent(mover);
                return root;
            });
            return new Walker(body);
        }

        /** Navigation built round it and round where it goes, and the body standing. */
        void ready(GameTestHelper helper) {
            NavigationSystem system = NavigationSystem.of(helper.getLevel());
            helper.assertTrue(body.onGround(), "not standing yet");
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
            helper.assertTrue(
                    system.section(body.getBlockX() >> 4, body.getBlockY() >> 4, body.getBlockZ() >> 4) != null,
                    "its own section not built");
        }

        void watch(BlockPos door) {
            watched.add(door);
        }

        boolean sawOpen(BlockPos door) {
            return seenOpen.contains(door);
        }

        void onTick(Consumer<Walker> ticker) {
            tickers.add(ticker);
        }

        double horizontalSpeed() {
            return Math.hypot(body.getX() - body.xo, body.getZ() - body.zo) * 20.0;
        }

        private void tick(GameTestHelper helper) {
            ticks++;
            NavPath path = following.path();
            if (path != null && path != lastPath && following.status() == PathFollowingStatus.MOVING) {
                if (firstPath == null) {
                    firstPath = path;
                }
                lastPath = path;
                paths++;
                pathChangedAt = ticks;
            }
            for (BlockPos door : watched) {
                BlockState state = helper.getBlockState(door);
                boolean open = state.hasProperty(DoorBlock.OPEN) && state.getValue(DoorBlock.OPEN);
                if (open && !seenOpen.contains(door)) {
                    seenOpen.add(door);
                }
            }
            for (Consumer<Walker> ticker : tickers) {
                ticker.accept(this);
            }
        }

        /** To {@code goal}, a place: it ends {@code SUCCESS} within {@code ticks}, then {@code then} checks. */
        @SafeVarargs
        final void goesTo(
                GameTestHelper helper,
                Vec3 goal,
                String what,
                int ticks,
                Consumer<Walker> then,
                Consumer<Walker>... after) {
            goesTo(helper, MoveRequest.toLocation(goal), what, ticks, then, after);
        }

        @SafeVarargs
        final void goesTo(
                GameTestHelper helper,
                MoveRequest request,
                String what,
                int ticks,
                Consumer<Walker> then,
                Consumer<Walker>... after) {
            endsAs(helper, request, PathFollowingResult.Code.SUCCESS, what, ticks, then, after);
        }

        /** Asked for {@code request}, the move ends as {@code code} within {@code ticks}; then {@code then} checks. */
        @SafeVarargs
        final void endsAs(
                GameTestHelper helper,
                MoveRequest request,
                PathFollowingResult.Code code,
                String what,
                int ticks,
                Consumer<Walker> then,
                Consumer<Walker>... after) {
            int[] started = {0};
            int[] count = {0};
            helper.startSequence()
                    .thenWaitUntil(() -> ready(helper))
                    .thenExecute(() -> {
                        count[0] = results.size();
                        started[0] = this.ticks;
                        firstPath = null;
                        paths = 0;
                        MoveRequestResult asked = ai.moveTo(request);
                        helper.assertTrue(
                                asked.code() == MoveRequestResult.Code.REQUEST_SUCCESSFUL,
                                what + ": asked, answered " + asked);
                    })
                    .thenWaitUntil(() -> {
                        tick(helper);
                        helper.assertTrue(
                                results.size() > count[0] || this.ticks - started[0] > ticks, what + ": still going");
                    })
                    .thenExecute(() -> {
                        helper.assertTrue(
                                results.size() > count[0],
                                what + ": not done in " + ticks + " ticks, " + following.status() + " at "
                                        + where(helper, body.position()));
                        helper.assertTrue(
                                lastResult.code() == code,
                                what + ": ended " + lastResult + ", not " + code + ", at "
                                        + where(helper, body.position()));
                        then.accept(this);
                        if (after.length == 0) {
                            discard();
                            helper.succeed();
                        } else {
                            Consumer<Walker> next = after[0];
                            next.accept(this);
                        }
                    });
        }

        void discard() {
            body.discard();
        }
    }

    // ---- the scene ----

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    private static String where(GameTestHelper helper, Vec3 at) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return String.format(
                Locale.ROOT, "(%.2f, %.2f, %.2f)", at.x - origin.getX(), at.y - origin.getY(), at.z - origin.getZ());
    }

    private static void assertNear(GameTestHelper helper, Vec3 at, Vec3 goal, double across, String what) {
        double d = Math.hypot(at.x - goal.x, at.z - goal.z);
        helper.assertTrue(
                d <= across && Math.abs(at.y - goal.y) < 0.6,
                what + ": " + String.format(Locale.ROOT, "%.2f across, %.2f up", d, at.y - goal.y));
    }

    private static String describe(@Nullable NavPath path) {
        if (path == null) {
            return "no path";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            out.append(NavPath.kindName(path.kind(i))).append(' ');
        }
        return out.toString().trim();
    }

    /** The deck: stone at {@link #DECK} from ({@code x0}, {@code z0}) to ({@code x1}, {@code z1}). */
    private static void deck(GameTestHelper helper, int x0, int z0, int x1, int z1) {
        fill(helper, x0, DECK, z0, x1, DECK, z1, STONE);
    }

    private static void put(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.setBlock(new BlockPos(x, y, z), state);
    }

    private static void fill(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    put(helper, x, y, z, state);
                }
            }
        }
    }

    private static void door(GameTestHelper helper, Block door, BlockPos lower, Direction facing, boolean open) {
        BlockState state =
                door.defaultBlockState().setValue(DoorBlock.FACING, facing).setValue(DoorBlock.OPEN, open);
        helper.setBlock(lower, state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(lower.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }
}
