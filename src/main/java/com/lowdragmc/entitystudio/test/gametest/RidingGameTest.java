package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.riding.ESRiding;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A player steering a body other than their own (doc 80 §4.1): the body's controlling passenger drives its mover, the
 * server runs the mover on that player's requests and lets go of them when the driver changes, vanilla's own vehicle
 * move stays out, a rider's own mover gives way, and a prefab body's riding questions go to its {@code MountRules}.
 *
 * <p>The rules are the test's own ({@link SaddleComponent}); a mod's real ones (seats, exits) are tested where they
 * live. Not covered here: the client's half — predicting the body, its camera and keys, a third player watching —
 * which {@code MpRidingScenario} checks with real clients.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RidingGameTest {

    private RidingGameTest() {}

    /**
     * Whoever the body's rules name its controlling passenger steers it — its mover, its look — and nobody else: not a
     * second rider, and not a mob in the first place. The answer follows the rules as riders come and go, rather than
     * being kept from when they got on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whoeverTheRulesNameSteersTheBody(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(4, 2, 3));
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        ServerPlayer second = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the first gets on", first.startRiding(car));
            assertTrue(helper, "the second gets on", second.startRiding(car));

            assertEq(helper, "the first steers the car", first, car.getControllingPassenger());
            assertEq(helper, "as the runtime sees it", first, ESEntityRuntime.controllingPlayer(car));
            assertEq(helper, "the car is the first's", car, ESRiding.controlledMount(first));
            assertEq(helper, "and so is its mover", car.movement(), ESRiding.drivenMover(first));
            assertEq(helper, "the car is aimed by the first's look", first, ESRiding.lookOf(car));
            assertTrue(helper, "the second steers no mount", ESRiding.controlledMount(second) == null);
            assertTrue(helper, "and no mover", ESRiding.drivenMover(second) == null);

            first.stopRiding();
            assertEq(helper, "the first out, the rules name the second", second, car.getControllingPassenger());
            assertEq(helper, "who steers the car now", car.movement(), ESRiding.drivenMover(second));
            assertEq(helper, "and the first steers their own body again", null, ESRiding.controlledMount(first));

            second.stopRiding();
            Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
            assertTrue(helper, "a pig gets on", pig.startRiding(car));
            assertTrue(helper, "and steers nothing", car.getControllingPassenger() == null);
            assertTrue(helper, "the car's look is its own", ESRiding.lookOf(car) == car);
            helper.succeed();
        } finally {
            remove(helper, first, second);
        }
    }

    /**
     * The server runs the car on its driver's requests, and lets go of them when the driver changes — Unreal's
     * Unpossess. Kept, a player no longer steering would go on steering until the queue ran dry, and the next driver's
     * first request would be read against the last one's numbering.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCarRunsOnItsDriversRequestsUntilTheDriverChanges(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(2, 2, 2));
        MovementComponent mover = car.movement();
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        ServerPlayer second = helper.makeMockServerPlayerInLevel();
        try {
            ESGameTestHelpers.tick(car);
            first.startRiding(car);
            second.startRiding(car);
            ESGameTestHelpers.tick(car);
            Vec3 start = car.position();
            drive(car);
            double went = car.position().subtract(start).horizontalDistance();
            assertTrue(helper, "the car went where it was asked, " + went + " blocks", went > 1.0);
            assertTrue(helper, "on the driver's requests", mover.peekPrediction() != null);

            first.stopRiding();
            ESGameTestHelpers.tick(car);
            assertTrue(helper, "let go of once the second rider steers", mover.peekPrediction() == null);

            start = car.position();
            drive(car);
            went = car.position().subtract(start).horizontalDistance();
            assertTrue(helper, "and run on the new driver's, from their first, " + went + " blocks", went > 1.0);

            second.stopRiding();
            ESGameTestHelpers.tick(car);
            assertTrue(helper, "nobody steering, nobody's requests", mover.peekPrediction() == null);
            helper.succeed();
        } finally {
            remove(helper, first, second);
        }
    }

    /**
     * Vanilla's vehicle move, from the driver's client, does not place a body a mover drives: the mover is the
     * authority there. The control is the same body without a mover, which vanilla does place, so a packet that never
     * reached the handler's move (a teleport still awaited, a vehicle the handler had not seen) shows here as a failed
     * control instead of a pass.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVehicleMovePacketDoesNotPlaceABodyAMoverDrives(GameTestHelper helper) {
        StudioEntity driven = car(helper, new BlockPos(2, 2, 1));
        StudioEntity undriven = car(helper, new BlockPos(2, 2, 5), false);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "nothing drives the control", !DrivenEntities.isDriven(undriven));
            assertTrue(helper, "a mover drives the car", DrivenEntities.isDriven(driven));

            Vec3 was = undriven.position();
            sendVehicleMove(helper, player, undriven, was.add(0.5, 0, 0));
            assertEq(helper, "the control is placed where the client says", was.x + 0.5, undriven.getX(), 1e-4);
            player.stopRiding();

            was = driven.position();
            sendVehicleMove(helper, player, driven, was.add(0.5, 0, 0));
            assertEq(helper, "the car is not", was.x, driven.getX(), 1e-9);
            assertEq(helper, "in any direction", was.z, driven.getZ(), 1e-9);
            helper.succeed();
        } finally {
            remove(helper, player);
        }
    }

    /**
     * A body made of a prefab is ridden by the rules its prefab gives, every question of them: who may get on, where
     * they sit, turning their head, where they get off, a right click. The control is the same body with no rules,
     * which takes one passenger, as vanilla's entity does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPrefabBodysRidingQuestionsGoToItsRules(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(4, 2, 3));
        SaddleComponent saddle = saddle(car);
        Pig first = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig second = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Pig third = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 5));
        StudioEntity bare = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(6, 2, 1));
        // its own rider: a pig that has got off waits 60 ticks to get on anything again
        Pig onBare = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the control takes one", onBare.startRiding(bare));
            assertTrue(helper, "and only one", !first.startRiding(bare));

            assertTrue(helper, "the rules take one", first.startRiding(car));
            assertTrue(helper, "and a second", second.startRiding(car));
            assertTrue(helper, "but not a third", !third.startRiding(car));
            assertEq(helper, "told of each that got on", 2, saddle.added);

            car.positionRider(first);
            car.positionRider(second);
            assertEq(helper, "the second sits where the rules put it", car.getY() + 0.5, second.getY(), 1e-6);
            assertEq(helper, "beside the first", 0.8, second.position().distanceTo(first.position()), 1e-4);

            second.turn(5, 0);
            assertEq(helper, "told it turned its head", 1, saddle.turned);

            second.stopRiding();
            assertEq(helper, "told it got off", 1, saddle.removed);
            assertEq(helper, "and put where the rules say, x", car.getX() + 2, second.getX(), 1e-6);
            assertEq(helper, "z", car.getZ(), second.getZ(), 1e-6);

            player.setShiftKeyDown(true);
            car.interact(player, InteractionHand.MAIN_HAND);
            assertTrue(helper, "a sneaking right click is not a ride", !player.isPassenger());
            player.setShiftKeyDown(false);
            assertTrue(
                    helper,
                    "a right click is",
                    car.interact(player, InteractionHand.MAIN_HAND).consumesAction());
            assertEq(helper, "on this car", car, player.getVehicle());
            helper.succeed();
        } finally {
            remove(helper, player);
        }
    }

    /**
     * A rider with a mover of its own gives way to what it rides: still, though its producer asks it to walk, and
     * turned as the mount's rules say — leaning with it here. On a vanilla boat, which has no such rule, it takes the
     * way vanilla turned the body.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRidersOwnMoverGivesWayToWhatItRides(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(4, 2, 3));
        saddle(car).lean = 15f;
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        MovementComponent own = MoverPrefabs.give(pig);
        if (own == null) {
            helper.fail("the rider's tree did not build");
            return;
        }
        MoverPrefabs.walk(pig, 4f);
        pig.startRiding(car);
        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(car);
            ESGameTestHelpers.tick(pig);
            car.positionRider(pig);
        }
        assertTrue(helper, "not driven while riding", !DrivenEntities.isDriven(pig));
        assertEq(helper, "still, though asked to walk", 0f, own.state().velocity.length(), 1e-6f);
        assertEq(helper, "facing as the car does", 0f, Mth.wrapDegrees(own.state().yaw - car.getYRot()), 1e-3f);
        assertEq(helper, "leaning as the rules say", 15f, own.state().roll, 1e-3f);

        pig.stopRiding();
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(1, 2, 5));
        assertTrue(helper, "it gets in a boat", pig.startRiding(boat, true));
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertEq(helper, "still in the boat too", 0f, own.state().velocity.length(), 1e-6f);
        assertEq(helper, "turned as vanilla turned the body", pig.yBodyRot, own.state().yaw, 1e-3f);
        assertEq(helper, "upright", 0f, own.state().roll, 1e-6f);
        helper.succeed();
    }

    // ---- fixtures

    /** A car: a mover steered by a player's input, and {@link SaddleComponent}'s rules. */
    private static StudioEntity car(GameTestHelper helper, BlockPos at) {
        return car(helper, at, true);
    }

    /** @param moved whether a mover drives it; without, it is a body vanilla places */
    private static StudioEntity car(GameTestHelper helper, BlockPos at, boolean moved) {
        SaddleComponent.register();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity car = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.giveBody(car, () -> {
            ESObject root = new ESObject("Car");
            if (moved) {
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new PlayerInputComponent());
                root.addComponent(new ControllerComponent());
            }
            root.addComponent(new SaddleComponent());
            return root;
        });
        return car;
    }

    private static SaddleComponent saddle(Entity car) {
        SaddleComponent saddle = ESEntityRuntime.find(car, SaddleComponent.class);
        if (saddle == null) {
            throw new IllegalStateException("no saddle on " + car);
        }
        return saddle;
    }

    /** Ten ticks of "hold forward" from whoever steers the car, as their client would send it. */
    private static void drive(StudioEntity car) {
        for (int seq = 0; seq < 10; seq++) {
            car.movement().prediction().receive(batch(car, forward(seq)));
            ESGameTestHelpers.tick(car);
        }
    }

    /**
     * Seats {@code player} on {@code vehicle} and sends what their client would to move it to {@code to}, as the
     * handler would meet it: the teleport getting on caused answered, and the connection ticked once so it knows the
     * vehicle.
     */
    private static void sendVehicleMove(GameTestHelper helper, ServerPlayer player, Entity vehicle, Vec3 to) {
        assertTrue(helper, "the player gets in", player.startRiding(vehicle));
        assertEq(helper, "and steers it", player, vehicle.getControllingPassenger());
        answerTeleport(helper, player);
        player.connection.tick();
        Boat ghost = new Boat(EntityType.BOAT, helper.getLevel());
        ghost.setPos(to);
        player.connection.handleMoveVehicle(new ServerboundMoveVehiclePacket(ghost));
    }

    /**
     * Answers the last teleport the server sent {@code player}, as their client would: until it is, the server ignores
     * every move they send. The id is read off the packet that went out, not counted.
     */
    private static void answerTeleport(GameTestHelper helper, ServerPlayer player) {
        EmbeddedChannel channel =
                (EmbeddedChannel) player.connection.getConnection().channel();
        int id = -1;
        for (Object out = channel.readOutbound(); out != null; out = channel.readOutbound()) {
            if (out instanceof ClientboundPlayerPositionPacket teleport) {
                id = teleport.getId();
            }
        }
        assertTrue(helper, "a teleport went out to answer", id >= 0);
        player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(id));
    }

    private static void remove(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            player.stopRiding();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /** "Hold forward", numbered. */
    private static MoveIntent forward(int seq) {
        MoveIntent intent = new MoveIntent(seq);
        intent.block(CharacterIntentBlock.TYPE).forward = 1f;
        return intent;
    }

    /** One request, claiming the car is exactly where the server has it. */
    private static MoveBatch batch(StudioEntity entity, MoveIntent move) {
        var state = entity.movement().state();
        return new MoveBatch(
                1,
                List.of(move),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                state.yaw,
                state.modeId,
                MoveBatch.trackOf(state),
                MoveBatch.modifiersOf(state));
    }
}
