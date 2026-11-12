package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsMovementTarget;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The physics backend's other modes</b> (doc 61 §3.11): out of the water onto a bank, up a ladder, up off a pool's
 * bottom, into flight, a sprint ended by a wall, a layered move and a montage's travel — each beside the default
 * backend's, on the level's own ticks, which the physics steps with. A batch each: the pools and walls fill their areas.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsModesGameTest {

    private PhysicsModesGameTest() {}

    /**
     * ⭐⭐ <b>A swimmer climbs out onto a bank level with the water</b> (the user, 11-07: the physics one could not get out):
     * told of the bank across its way, it is given the climb's speed up, and the frame's end takes the body up with it.
     */
    @GameTest(template = "empty", batch = "es_physics_swim_out", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSwimmerClimbsOutOntoABank(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        RigidBaseGameTest.area(helper, 9, 10);
        // two pools two deep, x 1..3 and 5..7, z 1..4; a bank level with the water beyond (z 5..8), a wall behind it
        for (int y = 2; y <= 3; y++) {
            for (int x = 0; x <= 8; x++) {
                helper.setBlock(new BlockPos(x, y, 0), Blocks.STONE);
                for (int z = 1; z <= 4; z++) {
                    helper.setBlock(new BlockPos(x, y, z), x % 4 == 0 ? Blocks.STONE : Blocks.WATER);
                }
                for (int z = 5; z <= 8; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        for (int x = 0; x <= 8; x++) {
            for (int y = 4; y <= 6; y++) {
                helper.setBlock(new BlockPos(x, y, 9), Blocks.STONE);
            }
        }
        StudioEntity physical = body(helper, 2.5, 3.0, 2.5, true, swimming());
        StudioEntity swept = body(helper, 6.5, 3.0, 2.5, false, swimming());
        double top = helper.absoluteVec(new Vec3(0, 4, 0)).y;
        double face = helper.absoluteVec(new Vec3(0, 0, 5)).z;
        int[] out = {-1, -1};
        int[] ticks = {0};
        helper.onEachTick(() -> {
            ticks[0]++;
            if (out[0] < 0 && onTheBank(physical, top, face)) {
                out[0] = ticks[0];
            }
            if (out[1] < 0 && onTheBank(swept, top, face)) {
                out[1] = ticks[0];
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        out[0] >= 0 && out[1] >= 0,
                        "both out: the physics one at y "
                                + (physical.getY() - top) + " from the bank's top, z " + (physical.getZ() - face)
                                + " from its face, " + physical.movement().modeId()))
                .thenExecute(() -> {
                    EntityStudio.LOGGER.info(
                            "[es] out onto the bank in {} ticks with the physics backend, {} with the" + " default",
                            out[0],
                            out[1]);
                    helper.assertTrue(
                            physical.movement().target() instanceof PhysicsMovementTarget, "in the physics all along");
                    helper.assertTrue(out[0] <= out[1] + 40, "about as soon: " + out[0] + " against " + out[1]);
                    swept.discard();
                    finish(helper, physical, 9, 10);
                });
    }

    /**
     * ⭐ <b>It climbs a ladder</b>, pressed into the stone behind it, beside the default backend's. The speeds are logged:
     * the pull up is set after the move, and the frame's end drives the body with it at once, where the default backend
     * takes a tick of gravity off it first (doc 61 §3.11 B).
     */
    @GameTest(template = "empty", batch = "es_physics_ladder", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void itClimbsALadder(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 4, 7);
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST);
        for (int y = 2; y <= 7; y++) {
            for (int z : new int[] {1, 5}) {
                helper.setBlock(new BlockPos(2, y, z), Blocks.STONE);
                helper.setBlock(new BlockPos(1, y, z), ladder);
            }
        }
        // in the ladder's block, clear of its plate against the stone (VanillaMovementGameTest.standOnTheLadder)
        StudioEntity physical = body(helper, 1.38, 2.0, 1.5, true, null);
        StudioEntity swept = body(helper, 1.38, 2.0, 5.5, false, null);
        StudioEntity[] both = {physical, swept};
        double floor = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        int[] oneUp = {-1, -1};
        int[] threeUp = {-1, -1};
        int[] ticks = {0};
        double[] highest = new double[2];
        helper.onEachTick(() -> {
            ticks[0]++;
            for (int i = 0; i < 2; i++) {
                CharacterMovementComponent mover = both[i].movement();
                if (mover != null) {
                    mover.addInputVector(1f, 0f, 0f);
                }
                double rise = both[i].getY() - floor;
                highest[i] = Math.max(highest[i], rise);
                if (oneUp[i] < 0 && rise >= 1) {
                    oneUp[i] = ticks[0];
                }
                if (threeUp[i] < 0 && rise >= 3) {
                    threeUp[i] = ticks[0];
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        threeUp[0] >= 0 && threeUp[1] >= 0,
                        "both three blocks up: "
                                + highest[0] + " with the physics, " + highest[1] + " without, "
                                + physical.movement().modeId()))
                .thenExecute(() -> {
                    float physics = 2f * 20 / Math.max(1, threeUp[0] - oneUp[0]);
                    float swept2 = 2f * 20 / Math.max(1, threeUp[1] - oneUp[1]);
                    EntityStudio.LOGGER.info(
                            "[es] up a ladder at {} blocks a second with the physics backend, {} with the" + " default",
                            physics,
                            swept2);
                    helper.assertTrue(physical.movement().movesInThePhysics(), "in the physics all along");
                    swept.discard();
                    finish(helper, physical, 4, 7);
                });
    }

    /**
     * <b>A swimmer on a pool's bottom swims up</b>, as the default backend's does, rather than being held to the bottom as
     * a body standing on it is.
     */
    @GameTest(template = "empty", batch = "es_physics_swim_up", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSwimmerOnAPoolsBottomSwimsUp(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        RigidBaseGameTest.area(helper, 8, 4);
        // two pools four deep: x 1..3 and 5..7, z 1..3
        for (int y = 2; y <= 5; y++) {
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 4; z++) {
                    boolean wall = x % 4 == 0 || z == 0 || z == 4;
                    helper.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.WATER);
                }
            }
        }
        StudioEntity physical = body(
                helper,
                2.5,
                2.0,
                2.5,
                true,
                new InputProducerGameTest.ScriptedProducer().asking(0f, 0f, MoveFlags.JUMP));
        StudioEntity swept = body(
                helper,
                6.5,
                2.0,
                2.5,
                false,
                new InputProducerGameTest.ScriptedProducer().asking(0f, 0f, MoveFlags.JUMP));
        double bottom = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        double[] highest = new double[2];
        helper.onEachTick(() -> {
            highest[0] = Math.max(highest[0], physical.getY() - bottom);
            highest[1] = Math.max(highest[1], swept.getY() - bottom);
        });
        helper.startSequence().thenExecuteAfter(60, () -> {
            EntityStudio.LOGGER.info(
                    "[es] up off a pool's bottom {} with the physics backend, {} with the default",
                    highest[0],
                    highest[1]);
            helper.assertTrue(physical.movement().movesInThePhysics(), "in the physics all along");
            helper.assertTrue(highest[1] > 1, "the default backend's swims up: " + highest[1]);
            helper.assertTrue(
                    highest[0] > highest[1] * 0.7,
                    "and the physics one: " + highest[0] + " against " + highest[1] + ", "
                            + physical.movement().modeId());
            swept.discard();
            finish(helper, physical, 8, 4);
        });
    }

    /** <b>Put in flight, it flies up</b> as the default backend's does: in the air at the velocity flight asks. */
    @GameTest(template = "empty", batch = "es_physics_fly", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void itFliesUpAsTheDefaultBackends(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        RigidBaseGameTest.area(helper, 6, 4);
        // a velocity up asked all along: walking takes none of it, flight all
        StudioEntity physical =
                body(helper, 1.5, 2.0, 1.5, true, new InputProducerGameTest.ScriptedProducer().movingAt(0f, 2f, 0f));
        StudioEntity swept =
                body(helper, 4.5, 2.0, 1.5, false, new InputProducerGameTest.ScriptedProducer().movingAt(0f, 2f, 0f));
        double[] from = new double[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(physical) && standing(swept), "both standing"))
                .thenExecute(() -> {
                    from[0] = physical.getY();
                    from[1] = swept.getY();
                    helper.assertTrue(
                            physical.movement().queueNextMode(MovementModes.FLYING)
                                    && swept.movement().queueNextMode(MovementModes.FLYING),
                            "both put in flight");
                })
                .thenExecuteAfter(20, () -> {
                    double rose = physical.getY() - from[0];
                    double sweptRose = swept.getY() - from[1];
                    EntityStudio.LOGGER.info(
                            "[es] flew up {} with the physics backend, {} with the default", rose, sweptRose);
                    helper.assertTrue(
                            MovementModes.FLYING.equals(physical.movement().modeId()),
                            "still flying: " + physical.movement().modeId());
                    helper.assertTrue(physical.movement().movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(sweptRose > 1, "the default backend's flew up: " + sweptRose);
                    helper.assertTrue(
                            Math.abs(rose - sweptRose) < sweptRose * 0.15, "as far: " + rose + " against " + sweptRose);
                    swept.discard();
                    finish(helper, physical, 6, 4);
                });
    }

    /** <b>A sprint ends at a wall</b>, as vanilla's does: the move is told the wall stopped it. */
    @GameTest(template = "empty", batch = "es_physics_sprint", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSprintEndsAtAWall(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        RigidBaseGameTest.area(helper, 4, 9);
        for (int x = 0; x <= 4; x++) {
            for (int y = 2; y <= 4; y++) {
                helper.setBlock(new BlockPos(x, y, 7), Blocks.STONE);
            }
        }
        StudioEntity runner = body(
                helper,
                2.5,
                2.0,
                1.5,
                true,
                new InputProducerGameTest.ScriptedProducer().asking(1f, 0f, MoveFlags.SPRINT));
        double wall = helper.absoluteVec(new Vec3(0, 0, 7)).z;
        boolean[] sprinted = new boolean[1];
        double[] stoppedAt = {Double.NaN};
        helper.onEachTick(() -> {
            CharacterMovementComponent mover = runner.movement();
            if (mover == null) {
                return;
            }
            if (mover.isSprinting()) {
                sprinted[0] = true;
            } else if (sprinted[0] && Double.isNaN(stoppedAt[0])) {
                stoppedAt[0] = wall - (runner.getZ() + runner.getBbWidth() / 2);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(sprinted[0], "sprinting"))
                .thenWaitUntil(() -> helper.assertTrue(
                        !Double.isNaN(stoppedAt[0]),
                        "the sprint ended: at " + (wall - runner.getZ()) + " from the wall"))
                .thenExecute(() -> {
                    helper.assertTrue(stoppedAt[0] < 0.1, "at the wall: " + stoppedAt[0] + " short of it");
                    helper.assertTrue(runner.movement().movesInThePhysics(), "in the physics all along");
                    finish(helper, runner, 4, 9);
                });
    }

    /**
     * <b>A layered move carries it as far as the default backend's</b> — along the ground, and up off it: the move's
     * velocity is the frame's, and the frame's end drives the body with it.
     */
    @GameTest(template = "empty", batch = "es_physics_layered", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aLayeredMoveCarriesItAsTheDefaultBackends(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 6, 12);
        StudioEntity physical = body(helper, 1.5, 2.0, 1.5, true, null);
        StudioEntity swept = body(helper, 4.5, 2.0, 1.5, false, null);
        double[] from = new double[4];
        double[] rise = new double[2];
        boolean[] launched = new boolean[1];
        helper.onEachTick(() -> {
            if (launched[0]) {
                rise[0] = Math.max(rise[0], physical.getY() - from[2]);
                rise[1] = Math.max(rise[1], swept.getY() - from[3]);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(physical) && standing(swept), "both standing"))
                .thenIdle(5)
                .thenExecute(() -> {
                    from[0] = physical.getZ();
                    from[1] = swept.getZ();
                    helper.assertTrue(
                            physical.movement()
                                            .queueLayeredMove(LinearVelocityMove.push(
                                                    new Vector3f(0, 0, 6), 0.5f, MoveMixMode.OVERRIDE_VELOCITY))
                                    && swept.movement()
                                            .queueLayeredMove(LinearVelocityMove.push(
                                                    new Vector3f(0, 0, 6), 0.5f, MoveMixMode.OVERRIDE_VELOCITY)),
                            "both dashing");
                })
                .thenExecuteAfter(25, () -> {
                    double went = physical.getZ() - from[0];
                    double sweptWent = swept.getZ() - from[1];
                    EntityStudio.LOGGER.info(
                            "[es] a dash went {} with the physics backend, {} with the default", went, sweptWent);
                    helper.assertTrue(physical.movement().movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(sweptWent > 2, "the default backend's dash: " + sweptWent);
                    helper.assertTrue(
                            Math.abs(went - sweptWent) < sweptWent * 0.15, "as far: " + went + " against " + sweptWent);
                })
                .thenWaitUntil(() -> helper.assertTrue(standing(physical) && standing(swept), "both standing again"))
                .thenExecute(() -> {
                    from[2] = physical.getY();
                    from[3] = swept.getY();
                    launched[0] = true;
                    helper.assertTrue(
                            physical.movement()
                                            .queueLayeredMove(LinearVelocityMove.push(
                                                    new Vector3f(0, 8, 0), 0.25f, MoveMixMode.OVERRIDE_ALL))
                                    && swept.movement()
                                            .queueLayeredMove(LinearVelocityMove.push(
                                                    new Vector3f(0, 8, 0), 0.25f, MoveMixMode.OVERRIDE_ALL)),
                            "both launched");
                })
                .thenExecuteAfter(30, () -> {
                    EntityStudio.LOGGER.info(
                            "[es] a launch rose {} with the physics backend, {} with the default", rise[0], rise[1]);
                    helper.assertTrue(rise[1] > 1, "the default backend's launch: " + rise[1]);
                    helper.assertTrue(
                            Math.abs(rise[0] - rise[1]) < rise[1] * 0.2, "as high: " + rise[0] + " against " + rise[1]);
                    swept.discard();
                    finish(helper, physical, 6, 12);
                });
    }

    /**
     * <b>A montage's travel carries it as the default backend's</b> — four blocks along the model's +x, facing +z: the
     * world's −x. The frames the montage is played on are driven here as the client's driver drives them
     * ({@code ESGameTestHelpers.frameThenTick}); the ticks are the level's.
     */
    @GameTest(template = "empty", batch = "es_physics_montage", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aMontagesTravelCarriesItAsTheDefaultBackends(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 6);
        Clip lunge = ESGameTestHelpers.rootMotionClip("lunge", 4f);
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        StudioEntity physical = lunger(helper, 7.5, 1.5, true, lunge, montage);
        StudioEntity swept = lunger(helper, 7.5, 4.5, false, lunge, montage);
        StudioEntity[] both = {physical, swept};
        int[] frame = {2_000_000};
        helper.onEachTick(() -> {
            for (StudioEntity body : both) {
                var handle = ESEntityRuntime.of(body);
                if (handle != null) {
                    handle.updateFrame(++frame[0], 1f / 60f, true);
                    handle.afterFrame(frame[0], 1f / 60f);
                }
            }
        });
        double[] from = new double[4];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(physical) && standing(swept), "both standing"))
                .thenIdle(5)
                .thenExecute(() -> {
                    from[0] = physical.getX();
                    from[1] = swept.getX();
                    from[2] = physical.getZ();
                    from[3] = swept.getZ();
                    for (StudioEntity body : both) {
                        helper.assertTrue(
                                blueprintOf(body).montages().play(montage, MONTAGE_REF, 1f, 0f, true) > 0,
                                "the montage started");
                    }
                })
                .thenExecuteAfter(30, () -> {
                    double went = physical.getX() - from[0];
                    double sweptWent = swept.getX() - from[1];
                    EntityStudio.LOGGER.info(
                            "[es] a montage's travel went {} with the physics backend, {} with the default",
                            went,
                            sweptWent);
                    helper.assertTrue(physical.movement().movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(
                            Math.abs(sweptWent + 4) < 0.4,
                            "the default backend's: the whole lunge, along −x: " + sweptWent);
                    helper.assertTrue(Math.abs(went - sweptWent) < 0.3, "as far: " + went + " against " + sweptWent);
                    helper.assertTrue(
                            Math.abs(physical.getZ() - from[2]) < 0.2,
                            "and nothing sideways: " + (physical.getZ() - from[2]));
                    swept.discard();
                    finish(helper, physical, 9, 6);
                });
    }

    /**
     * ⭐ <b>A fall lands once, where the feet meet the floor</b> (doc 61 §3.11.2 review M1): dropped from five heights a
     * sixth of a block apart, so the last tick before the floor ends at every height the old way hung at — the landing
     * tick's body neither held up in the air nor let into the floor, and no landing twice. Read off the body, which the
     * physics has moved by the time a tick ends; the entity is put on it at the next.
     */
    @GameTest(template = "empty", batch = "es_physics_fall", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aFallLandsOnceWhereTheFeetMeetTheFloor(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 11, 3);
        StudioEntity[] bodies = new StudioEntity[5];
        for (int i = 0; i < bodies.length; i++) {
            bodies[i] = body(helper, 1.5 + 2 * i, 7.0 - i / 6.0, 1.5, true, null);
        }
        int[] landings = new int[bodies.length];
        boolean[] falling = new boolean[bodies.length];
        double[][] after = new double[bodies.length][];
        helper.onEachTick(() -> {
            for (int i = 0; i < bodies.length; i++) {
                CharacterMovementComponent mover = bodies[i].movement();
                if (mover == null || !(mover.target() instanceof PhysicsMovementTarget physical)) {
                    continue;
                }
                boolean now = MovementModes.FALLING.equals(mover.modeId());
                if (falling[i] && !now) {
                    landings[i]++;
                    after[i] = new double[] {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
                }
                falling[i] = now;
                if (after[i] != null) {
                    double y = physical.body().position(new org.joml.Vector3d()).y;
                    after[i][0] = Math.min(after[i][0], y);
                    after[i][1] = Math.max(after[i][1], y);
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (int i = 0; i < bodies.length; i++) {
                        helper.assertTrue(landings[i] > 0, "landed: " + i + " at " + bodies[i].getY());
                    }
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    for (int i = 0; i < bodies.length; i++) {
                        PhysicsMovementTarget physical =
                                (PhysicsMovementTarget) bodies[i].movement().target();
                        double rest = physical.body().position(new org.joml.Vector3d()).y;
                        EntityStudio.LOGGER.info(
                                "[es] a fall from {}: landed {} time(s), from the landing on {}..{} off"
                                        + " where it rests",
                                7.0 - i / 6.0,
                                landings[i],
                                after[i][0] - rest,
                                after[i][1] - rest);
                        helper.assertTrue(landings[i] == 1, "landed once: " + landings[i]);
                        helper.assertTrue(after[i][1] - rest < 0.05, "not held up in the air: " + (after[i][1] - rest));
                        helper.assertTrue(
                                after[i][0] - rest > -0.05, "nor let into the floor: " + (after[i][0] - rest));
                    }
                    for (int i = 1; i < bodies.length; i++) {
                        bodies[i].discard();
                    }
                    finish(helper, bodies[0], 11, 3);
                });
    }

    /** <b>A jump lands without sinking into the floor</b>: the fall it comes down with ends where it lands. */
    @GameTest(template = "empty", batch = "es_physics_jump_land", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aJumpLandsWithoutSinking(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 4, 4);
        StudioEntity jumper = body(helper, 2.5, 2.0, 2.5, true, null);
        double[] rest = {Double.NaN};
        double[] lowest = {Double.POSITIVE_INFINITY};
        boolean[] jumped = new boolean[1];
        helper.onEachTick(() -> {
            if (jumped[0] && jumper.movement().target() instanceof PhysicsMovementTarget physical) {
                lowest[0] = Math.min(lowest[0], physical.body().position(new org.joml.Vector3d()).y);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        standing(jumper) && jumper.movement().movesInThePhysics(), "standing in the physics"))
                .thenIdle(10)
                .thenExecute(() -> {
                    rest[0] = ((PhysicsMovementTarget) jumper.movement().target())
                            .body()
                            .position(new org.joml.Vector3d())
                            .y;
                    jumped[0] = true;
                    helper.assertTrue(jumper.movement().jump(), "it can jump");
                })
                .thenExecuteAfter(40, () -> {
                    EntityStudio.LOGGER.info("[es] a jump came down to {} off where it rests", lowest[0] - rest[0]);
                    helper.assertTrue(standing(jumper), "down again");
                    helper.assertTrue(lowest[0] - rest[0] > -0.03, "not into the floor: " + (lowest[0] - rest[0]));
                    finish(helper, jumper, 4, 4);
                });
    }

    /**
     * <b>Put elsewhere by an instant effect, it leaves the crate it stood on be</b> (doc 61 §3.11.2 review M2): what the
     * frame's start found under it is not under it after the teleport — held to it at the frame's end, it was pulled
     * back toward the crate and the crate yanked up after it.
     */
    @GameTest(template = "empty", batch = "es_physics_teleport", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aTeleportLeavesTheCrateItStoodOnBe(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 8, 5);
        for (int x = 6; x <= 7; x++) {
            for (int y = 2; y <= 4; y++) {
                for (int z = 1; z <= 3; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        var physics = com.lowdragmc.minebox3d.mc.LevelPhysics.of(helper.getLevel());
        Vec3 crateAt = helper.absoluteVec(new Vec3(2.5, 2.5, 2.5));
        var crate = physics.createBody(new com.lowdragmc.minebox3d.physics.BodyDef()
                .type(com.lowdragmc.minebox3d.physics.BodyType.DYNAMIC)
                .position(crateAt.x, crateAt.y, crateAt.z));
        crate.createShape(
                new com.lowdragmc.minebox3d.physics.ShapeDef().density(20f),
                com.lowdragmc.minebox3d.physics.Geometry.Box.of(0.5f, 0.5f, 0.5f));
        StudioEntity walker = body(helper, 2.5, 3.05, 2.5, true, null);
        Vec3 ledge = helper.absoluteVec(new Vec3(6.5, 5.0, 2.5));
        org.joml.Vector3d before = new org.joml.Vector3d();
        double[] crateMoved = new double[1];
        double[] lowest = {Double.POSITIVE_INFINITY};
        boolean[] put = new boolean[1];
        helper.onEachTick(() -> {
            if (put[0]) {
                crateMoved[0] = Math.max(
                        crateMoved[0], crate.position(new org.joml.Vector3d()).distance(before));
                lowest[0] = Math.min(lowest[0], walker.getY());
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        standing(walker) && walker.movement().movesInThePhysics() && walker.getY() > crateAt.y + 0.4,
                        "standing on the crate in the physics: " + walker.getY()))
                .thenIdle(10)
                .thenExecute(() -> {
                    crate.position(before);
                    put[0] = true;
                    helper.assertTrue(
                            walker.movement()
                                    .queueInstantEffect(
                                            com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect.to(
                                                    ledge.x, ledge.y, ledge.z)),
                            "put on the ledge");
                })
                .thenExecuteAfter(15, () -> {
                    EntityStudio.LOGGER.info(
                            "[es] put on a ledge off a crate: the crate moved {}, the body dipped to {} off"
                                    + " the ledge",
                            crateMoved[0],
                            lowest[0] - ledge.y);
                    helper.assertTrue(crateMoved[0] < 0.02, "the crate left be: it moved " + crateMoved[0]);
                    helper.assertTrue(
                            lowest[0] > ledge.y - 0.05, "and the body not pulled back down: " + (lowest[0] - ledge.y));
                    helper.assertTrue(
                            Math.abs(walker.getX() - ledge.x) < 0.1 && standing(walker),
                            "standing on the ledge: " + walker.position());
                    crate.destroy();
                    finish(helper, walker, 8, 5);
                });
    }

    // ---- the stage ----

    private static final String MONTAGE_REF = "lunge_m";

    /** A body with a mover, the physics backend on or not, asked to move by {@code asks} if any, facing +z. */
    private static StudioEntity body(
            GameTestHelper helper,
            double x,
            double y,
            double z,
            boolean physics,
            @Nullable InputProducerGameTest.ScriptedProducer asks) {
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos((int) x, (int) y + 1, (int) z));
        body.setPos(helper.absoluteVec(new Vec3(x, y, z)));
        body.setYRot(0f);
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject(physics ? "Physical" : "Swept");
            root.addComponent(mover(physics));
            if (asks != null) {
                root.addComponent(asks);
            }
            return root;
        });
        return body;
    }

    private static CharacterMovementComponent mover(boolean physics) {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setRigidBodies(
                physics
                        ? com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.PHYSICS
                        : com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.WALLS);
        return mover;
    }

    /** Pushing forward with Jump held, as a person swims for a bank. */
    private static InputProducerGameTest.ScriptedProducer swimming() {
        return new InputProducerGameTest.ScriptedProducer().asking(1f, 0f, MoveFlags.JUMP);
    }

    /** A body on the floor at {@code (x, 2, z)} facing +z, with a blueprint that plays {@code montage}. */
    private static StudioEntity lunger(
            GameTestHelper helper, double x, double z, boolean physics, Clip lunge, Montage montage) {
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos((int) x, 3, (int) z));
        body.setPos(helper.absoluteVec(new Vec3(x, 2.0, z)));
        body.setYRot(0f);
        AnimationBlueprintComponent component = ESGameTestHelpers.giveBlueprint(
                body,
                ESGameTestHelpers.montageSlotBlueprint("idle"),
                ESGameTestHelpers.clipLibrary(
                        ref -> "idle".equals(ref)
                                ? ESGameTestHelpers.constX("idle", "spine", 1f, 1f, true)
                                : lunge.name().equals(ref) ? lunge : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> root.addComponent(mover(physics)));
        component.setUpdateRateOptimization(false);
        return body;
    }

    private static AnimationBlueprintComponent blueprintOf(StudioEntity body) {
        var handle = ESEntityRuntime.of(body);
        for (var tree : handle.all()) {
            AnimationBlueprintComponent found = tree.root().getComponentInChildren(AnimationBlueprintComponent.class);
            if (found != null) {
                return found;
            }
        }
        throw new IllegalStateException("no blueprint on " + body);
    }

    private static boolean standing(StudioEntity body) {
        CharacterMovementComponent mover = body.movement();
        return body.tickCount > 2 && mover != null && mover.isGrounded();
    }

    private static boolean onTheBank(StudioEntity body, double top, double face) {
        return body.getY() >= top - 1.0E-3 && body.getZ() > face;
    }

    private static void finish(GameTestHelper helper, StudioEntity body, int x1, int z1) {
        body.discard();
        RigidBaseGameTest.forceChunks(helper, x1, z1, false);
        helper.succeed();
    }
}
