package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.BodySyncPayload;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * What a move does besides colliding, for a body the physics moves (doc 61 §3.12): a fall hurts, slime bounces it,
 * a pressure plate is pressed, its steps are counted and a web slows it — by the default backend's own steps for a move
 * made without {@code Entity.move}, each beside the default backend's, on the level's own ticks. (A sneaking player kept
 * from an edge is vanilla's {@code Player} alone: no test body is one.)
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsVanillaEffectsGameTest {

    private PhysicsVanillaEffectsGameTest() {}

    /** A fall hurts it as much as the default backend's: five blocks onto stone. */
    @GameTest(template = "empty", batch = "es_physics_fall_damage", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aFallHurtsAsTheDefaultBackends(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 6, 3);
        LivingEntity physical = body(helper, ESEntities.STUDIO_LIVING.get(), 1.5, 7.0, 1.5, true);
        LivingEntity swept = body(helper, ESEntities.STUDIO_LIVING.get(), 4.5, 7.0, 1.5, false);
        physical.invulnerableTime = 0;
        swept.invulnerableTime = 0;
        float[] health = {physical.getHealth(), swept.getHealth()};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(physical) && standing(swept), "both down"))
                .thenIdle(5)
                .thenExecute(() -> {
                    float lost = health[0] - physical.getHealth();
                    float sweptLost = health[1] - swept.getHealth();
                    EntityStudio.LOGGER.info(
                            "[es] a five block fall took {} with the physics backend, {} with the default",
                            lost,
                            sweptLost);
                    helper.assertTrue(mover(physical).movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(sweptLost > 0, "the default backend's fall hurt: " + sweptLost);
                    helper.assertTrue(Math.abs(lost - sweptLost) < 0.6f, "as much: " + lost + " against " + sweptLost);
                    swept.discard();
                    finish(helper, physical, 6, 3);
                });
    }

    /** A slime block bounces it back up as it bounces the default backend's: the move it came down with, turned round. */
    @GameTest(template = "empty", batch = "es_physics_slime", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSlimeBlockBouncesItAsTheDefaultBackends(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 6, 3);
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.SLIME_BLOCK);
        helper.setBlock(new BlockPos(4, 1, 1), Blocks.SLIME_BLOCK);
        Entity physical = body(helper, ESEntities.STUDIO_ENTITY.get(), 1.5, 6.0, 1.5, true);
        Entity swept = body(helper, ESEntities.STUDIO_ENTITY.get(), 4.5, 6.0, 1.5, false);
        Entity[] both = {physical, swept};
        double top = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        boolean[] down = new boolean[2];
        double[] rebound = new double[2];
        helper.onEachTick(() -> {
            for (int i = 0; i < 2; i++) {
                double above = both[i].getY() - top;
                down[i] |= above < 0.05;
                if (down[i]) {
                    rebound[i] = Math.max(rebound[i], above);
                }
            }
        });
        helper.startSequence().thenExecuteAfter(60, () -> {
            EntityStudio.LOGGER.info(
                    "[es] off slime it rose {} with the physics backend, {} with the default", rebound[0], rebound[1]);
            helper.assertTrue(mover(physical).movesInThePhysics(), "in the physics all along");
            helper.assertTrue(rebound[1] > 0.5, "the default backend's bounced: " + rebound[1]);
            helper.assertTrue(
                    rebound[0] > rebound[1] * 0.6 && rebound[0] < rebound[1] * 1.6,
                    "about as high: " + rebound[0] + " against " + rebound[1]);
            swept.discard();
            finish(helper, physical, 6, 3);
        });
    }

    /** It walks slower over slime, as the default backend's body does: the block it stands on damps its walk. */
    @GameTest(template = "empty", batch = "es_physics_slime_walk", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void itWalksSlowerOverSlime(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 6, 12);
        for (int z = 0; z < 12; z++) {
            helper.setBlock(new BlockPos(1, 1, z), Blocks.SLIME_BLOCK);
        }
        Entity slowed = body(helper, ESEntities.STUDIO_ENTITY.get(), 1.5, 2.0, 1.5, true);
        Entity plain = body(helper, ESEntities.STUDIO_ENTITY.get(), 4.5, 2.0, 1.5, true);
        Entity[] both = {slowed, plain};
        boolean[] walking = new boolean[1];
        double[] from = new double[2];
        helper.onEachTick(() -> {
            if (walking[0]) {
                for (Entity body : both) {
                    mover(body).addInputVector(0f, 0f, 1f);
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(slowed) && standing(plain), "both down"))
                .thenExecute(() -> walking[0] = true)
                .thenIdle(10)
                .thenExecute(() -> {
                    from[0] = slowed.getZ();
                    from[1] = plain.getZ();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    double slowedWent = slowed.getZ() - from[0];
                    double plainWent = plain.getZ() - from[1];
                    helper.assertTrue(mover(slowed).movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(plainWent > 1.0, "the control walked: " + plainWent);
                    helper.assertTrue(
                            slowedWent < plainWent * 0.8, "slower over slime: " + slowedWent + " against " + plainWent);
                    helper.assertTrue(slowedWent > 0.1, "but it walked: " + slowedWent);
                    plain.discard();
                    finish(helper, slowed, 6, 12);
                });
    }

    /** It presses a pressure plate it walks over: the blocks it goes through are touched. */
    @GameTest(template = "empty", batch = "es_physics_plate", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void itPressesAPressurePlate(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 4, 8);
        BlockPos plate = new BlockPos(2, 2, 5);
        helper.setBlock(plate, Blocks.OAK_PRESSURE_PLATE);
        Entity walker = body(helper, ESEntities.STUDIO_ENTITY.get(), 2.5, 2.0, 1.5, true);
        boolean[] pressed = new boolean[1];
        helper.onEachTick(() -> {
            MovementComponent mover = mover(walker);
            if (mover != null) {
                mover.addInputVector(0f, 0f, 1f);
            }
            pressed[0] |= helper.getBlockState(plate).getValue(PressurePlateBlock.POWERED);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pressed[0], "the plate pressed: walked to " + walker.position()))
                .thenExecute(() -> {
                    helper.assertTrue(mover(walker).movesInThePhysics(), "in the physics all along");
                    finish(helper, walker, 4, 8);
                });
    }

    /** Its steps are counted as the default backend's: the distance its footsteps fall on, six tenths a block walked. */
    @GameTest(template = "empty", batch = "es_physics_steps", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void itsStepsAreCountedAsTheDefaultBackends(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 6, 12);
        Entity physical = body(helper, ESEntities.STUDIO_ENTITY.get(), 1.5, 2.0, 1.5, true);
        Entity swept = body(helper, ESEntities.STUDIO_ENTITY.get(), 4.5, 2.0, 1.5, false);
        Entity[] both = {physical, swept};
        double[] from = new double[4];
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                for (Entity body : both) {
                    mover(body).addInputVector(0f, 0f, 1f);
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(physical) && standing(swept), "both standing"))
                .thenIdle(5)
                .thenExecute(() -> {
                    for (int i = 0; i < 2; i++) {
                        from[2 * i] = both[i].getZ();
                        from[2 * i + 1] = both[i].moveDist;
                    }
                    walking[0] = true;
                })
                .thenExecuteAfter(30, () -> walking[0] = false)
                // stopped: a physics body is put where the steps left it, its move counted as its next tick reads it
                .thenIdle(20)
                .thenExecute(() -> {
                    double[] ratio = new double[2];
                    for (int i = 0; i < 2; i++) {
                        ratio[i] = (both[i].moveDist - from[2 * i + 1]) / (both[i].getZ() - from[2 * i]);
                    }
                    EntityStudio.LOGGER.info(
                            "[es] steps counted {} a block with the physics backend, {} with the default",
                            ratio[0],
                            ratio[1]);
                    helper.assertTrue(mover(physical).movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(Math.abs(ratio[1] - 0.6) < 0.05, "the default backend's: " + ratio[1]);
                    helper.assertTrue(Math.abs(ratio[0] - 0.6) < 0.05, "the physics one's: " + ratio[0]);
                    swept.discard();
                    finish(helper, physical, 6, 12);
                });
    }

    /** A web slows it, as it slows the default backend's: well under half its pace on open ground. */
    @GameTest(template = "empty", batch = "es_physics_web", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aWebSlowsIt(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 6, 14);
        for (int z = 6; z <= 13; z++) {
            helper.setBlock(new BlockPos(1, 2, z), Blocks.COBWEB);
            helper.setBlock(new BlockPos(4, 2, z), Blocks.COBWEB);
        }
        Entity physical = body(helper, ESEntities.STUDIO_ENTITY.get(), 1.5, 2.0, 1.5, true);
        Entity swept = body(helper, ESEntities.STUDIO_ENTITY.get(), 4.5, 2.0, 1.5, false);
        Entity[] both = {physical, swept};
        double webStart = helper.absoluteVec(new Vec3(0, 0, 6)).z;
        int[] reached = {-1, -1};
        int[] ticks = {0};
        double[] at = new double[2];
        helper.onEachTick(() -> {
            ticks[0]++;
            for (int i = 0; i < 2; i++) {
                MovementComponent mover = mover(both[i]);
                if (mover != null) {
                    mover.addInputVector(0f, 0f, 1f);
                }
                if (reached[i] < 0 && both[i].getZ() + both[i].getBbWidth() / 2 > webStart) {
                    reached[i] = ticks[0];
                    at[i] = both[i].getZ();
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(reached[0] >= 0 && reached[1] >= 0, "both at the webs"))
                .thenIdle(40)
                .thenExecute(() -> {
                    double went = physical.getZ() - at[0];
                    double sweptWent = swept.getZ() - at[1];
                    float walk = ((CharacterMovementComponent) mover(physical))
                            .settings()
                            .characterMovement()
                            .maxSpeed;
                    EntityStudio.LOGGER.info(
                            "[es] two seconds in webs went {} with the physics backend, {} with the default"
                                    + " ({} on open ground)",
                            went,
                            sweptWent,
                            walk * 2);
                    helper.assertTrue(mover(physical).movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(sweptWent < walk, "the default backend's slowed: " + sweptWent);
                    helper.assertTrue(went > 0.05 && went < walk, "and the physics one's: " + went);
                    swept.discard();
                    finish(helper, physical, 6, 14);
                });
    }

    /**
     * A web slows it once along a wall: pushed into a wall in webs, what got along the wall is the mode's — taken up
     * before the web, the frame's end slowing it once — as fast as the default backend's.
     */
    @GameTest(template = "empty", batch = "es_physics_web_wall", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aWebSlowsItOnceAlongAWall(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 14);
        for (int z = 0; z <= 14; z++) {
            for (int y = 2; y <= 3; y++) {
                helper.setBlock(new BlockPos(3, y, z), Blocks.STONE);
                helper.setBlock(new BlockPos(7, y, z), Blocks.STONE);
            }
            if (z >= 4) {
                helper.setBlock(new BlockPos(2, 2, z), Blocks.COBWEB);
                helper.setBlock(new BlockPos(6, 2, z), Blocks.COBWEB);
            }
        }
        Entity physical = body(helper, ESEntities.STUDIO_ENTITY.get(), 2.5, 2.0, 1.5, true);
        Entity swept = body(helper, ESEntities.STUDIO_ENTITY.get(), 6.5, 2.0, 1.5, false);
        Entity[] both = {physical, swept};
        double webStart = helper.absoluteVec(new Vec3(0, 0, 4)).z;
        double[] at = {Double.NaN, Double.NaN};
        helper.onEachTick(() -> {
            for (int i = 0; i < 2; i++) {
                MovementComponent mover = mover(both[i]);
                if (mover != null) {
                    mover.addInputVector(0.7f, 0f, 0.7f);
                }
                if (Double.isNaN(at[i]) && both[i].getZ() > webStart + 0.5) {
                    at[i] = both[i].getZ();
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(!Double.isNaN(at[0]) && !Double.isNaN(at[1]), "both in the webs"))
                .thenIdle(40)
                .thenExecute(() -> {
                    double went = physical.getZ() - at[0];
                    double sweptWent = swept.getZ() - at[1];
                    EntityStudio.LOGGER.info(
                            "[es] two seconds along a wall in webs went {} with the physics backend, {} with"
                                    + " the default",
                            went,
                            sweptWent);
                    helper.assertTrue(mover(physical).movesInThePhysics(), "in the physics all along");
                    helper.assertTrue(sweptWent > 0.3, "the default backend's got along: " + sweptWent);
                    helper.assertTrue(
                            went > sweptWent * 0.5,
                            "and the physics one's, slowed once: " + went + " against " + sweptWent);
                    swept.discard();
                    finish(helper, physical, 7, 14);
                });
    }

    /**
     * Its predicting copy run again in a web keeps the web's slowdown and its steps: the frames run again take the
     * slowdown each took the first time, and touch what they went through — so the frame after goes on as slowly, and
     * the steps the run again took back are counted again.
     */
    @GameTest(template = "empty", batch = "es_physics_web_resim", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void itsPredictingCopyRunAgainInAWebKeepsItsPace(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 4, 16);
        for (int z = 4; z <= 15; z++) {
            helper.setBlock(new BlockPos(2, 2, z), Blocks.COBWEB);
        }
        Entity walker = body(helper, ESEntities.STUDIO_ENTITY.get(), 2.5, 2.0, 1.5, true);
        var physics = LevelPhysics.of(helper.getLevel());
        double webStart = helper.absoluteVec(new Vec3(0, 0, 4)).z;
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover(walker).addInputVector(0f, 0f, 1f);
            }
        });
        double[] mark = new double[6];
        int[] runs = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker), "standing"))
                .thenExecute(() -> {
                    mover(walker).assumeRole(MovementRole.AUTONOMOUS);
                    walking[0] = true;
                })
                .thenWaitUntil(() -> helper.assertTrue(walker.getZ() > webStart + 1, "into the webs: " + walker.getZ()))
                .thenExecute(() -> {
                    mark[0] = walker.getZ();
                    mark[1] = walker.moveDist;
                })
                .thenExecuteAfter(10, () -> {
                    mark[2] = walker.getZ();
                    // the server's word of its body three frames back, a fifth of a block on: the physics runs again
                    var mover = mover(walker);
                    var replay = (ReplayBackend) mover.backend();
                    var own = ((PhysicsMovementTarget) mover.target()).body();
                    int frame = replay.latestTick() - 3;
                    long tick = replay.physicsTickOf(frame);
                    Vector3d then = physics.rewind().history().position(tick, own, new Vector3d());
                    helper.assertTrue(then != null, "the frame's tick recorded");
                    var state =
                            new BodySyncPayload.State(901, then.x, then.y, then.z + 0.2, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0);
                    physics.sync()
                            .apply(new BodySyncPayload(
                                    List.of(new BodySyncPayload.Spawn(
                                            901,
                                            PhysicsMovementTarget.BODY_NAME,
                                            0,
                                            EntityShapes.tagOf(walker),
                                            0,
                                            new long[0],
                                            List.of(),
                                            state,
                                            null,
                                            null)),
                                    List.of(),
                                    new int[0],
                                    false,
                                    0,
                                    BodySyncPayload.NO_FRAME));
                    runs[0] = physics.rewind().resimulations();
                    physics.sync().apply(new BodySyncPayload(List.of(), List.of(state), new int[0], false, 0, frame));
                    mark[3] = walker.getZ();
                })
                .thenExecuteAfter(10, () -> {
                    mark[4] = walker.getZ();
                    mark[5] = walker.moveDist;
                    double before = (mark[2] - mark[0]) / 10, after = (mark[4] - mark[3]) / 9;
                    double stepsPerBlock = (mark[5] - mark[1]) / (mark[4] - mark[0]);
                    EntityStudio.LOGGER.info(
                            "[es] in a web, run again: {} a tick before, {} after; steps {} a block",
                            before,
                            after,
                            stepsPerBlock);
                    helper.assertTrue(physics.rewind().resimulations() > runs[0], "the physics ran again");
                    helper.assertTrue(after < before * 2 + 0.01, "as slowly after it: " + after + " against " + before);
                    helper.assertTrue(
                            Math.abs(stepsPerBlock - 0.6) < 0.1, "its steps counted through it: " + stepsPerBlock);
                    walking[0] = false;
                    finish(helper, walker, 4, 16);
                });
    }

    // ---- the stage ----

    /** A body with a mover, the physics backend on or not, facing +z. */
    private static <T extends Entity> T body(
            GameTestHelper helper, EntityType<T> type, double x, double y, double z, boolean physics) {
        T body = helper.spawn(type, new BlockPos((int) x, (int) y + 1, (int) z));
        body.setPos(helper.absoluteVec(new Vec3(x, y, z)));
        body.setYRot(0f);
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject(physics ? "Physical" : "Swept");
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setRigidBodies(physics ? RigidBodyInteraction.PHYSICS : RigidBodyInteraction.WALLS);
            root.addComponent(mover);
            return root;
        });
        return body;
    }

    private static MovementComponent mover(Entity body) {
        return ESEntityRuntime.mover(body);
    }

    private static boolean standing(Entity body) {
        MovementComponent mover = mover(body);
        return body.tickCount > 2 && mover instanceof CharacterMovementComponent character && character.isGrounded();
    }

    private static void finish(GameTestHelper helper, Entity body, int x1, int z1) {
        body.discard();
        RigidBaseGameTest.forceChunks(helper, x1, z1, false);
        helper.succeed();
    }
}
