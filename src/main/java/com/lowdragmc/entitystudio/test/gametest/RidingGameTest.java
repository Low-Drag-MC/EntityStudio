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
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.runtime.entity.RidingLibrary;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A player steering a body other than their own (doc 80 §4.1): the body's controlling passenger drives its mover, the
 * server runs the mover on that player's requests and lets go of them when the driver changes, vanilla's own vehicle
 * move stays out, a rider's own mover gives way, and vanilla's riding methods of a prefab body go to its
 * {@link Rideable}.
 *
 * <p>The answers are the test's own ({@link SaddleComponent}); a mod's real ones (seats, exits) are tested where they
 * live. Not covered here: the client's half — predicting the body, its camera and keys, a third player watching —
 * which {@code MpRidingScenario} checks with real clients.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RidingGameTest {

    private RidingGameTest() {}

    /**
     * Whoever the body names its controlling passenger steers it — its mover, its look — and nobody else: not a second
     * rider, and not a mob in the first place. The answer follows the body as riders come and go, rather than being
     * kept from when they got on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whoeverTheBodyNamesItsDriverSteersIt(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(4, 2, 3));
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        ServerPlayer second = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the first gets on", first.startRiding(car));
            assertTrue(helper, "the second gets on", second.startRiding(car));

            assertEq(helper, "the first steers the car", first, car.getControllingPassenger());
            assertEq(helper, "as the runtime sees it", first, ESEntityRuntime.controllingPlayer(car));
            assertEq(helper, "the car is what the first steers", car, DrivenEntities.steeredBody(first));
            assertEq(helper, "and so is its mover", car.movement(), DrivenEntities.steeredMover(first));
            assertEq(helper, "the car is aimed by the first's look", first, ControllerComponent.lookOf(car));
            assertTrue(helper, "the second steers nothing", DrivenEntities.steeredBody(second) == null);
            assertTrue(helper, "and no mover", DrivenEntities.steeredMover(second) == null);

            first.stopRiding();
            assertEq(helper, "the first out, the car names the second", second, car.getControllingPassenger());
            assertEq(helper, "who steers the car now", car.movement(), DrivenEntities.steeredMover(second));
            assertEq(helper, "and the first steers their own body again", first, DrivenEntities.steeredBody(first));

            second.stopRiding();
            Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
            assertTrue(helper, "a pig gets on", pig.startRiding(car));
            assertTrue(helper, "and steers nothing", car.getControllingPassenger() == null);
            assertTrue(helper, "the car's look is its own", ControllerComponent.lookOf(car) == car);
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
     * A body made of a prefab is ridden as its prefab's {@link Rideable} answers, every one of vanilla's riding methods:
     * who may get on, where they sit, turning their head, where they get off. The control is the same body with none,
     * which takes one passenger, as vanilla's entity does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPrefabBodysRidingMethodsGoToItsRideable(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(4, 2, 3));
        SaddleComponent saddle = saddle(car);
        Pig first = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig second = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Pig third = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 5));
        StudioEntity bare = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(6, 2, 1));
        // its own rider: a pig that has got off waits 60 ticks to get on anything again
        Pig onBare = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        assertTrue(helper, "the control takes one", onBare.startRiding(bare));
        assertTrue(helper, "and only one", !first.startRiding(bare));

        assertTrue(helper, "the car takes one", first.startRiding(car));
        assertTrue(helper, "and a second", second.startRiding(car));
        assertTrue(helper, "but not a third", !third.startRiding(car));
        assertEq(helper, "told of each that got on", 2, saddle.added);

        car.positionRider(first);
        car.positionRider(second);
        assertEq(helper, "the second sits where the car puts it", car.getY() + 0.5, second.getY(), 1e-6);
        assertEq(helper, "beside the first", 0.8, second.position().distanceTo(first.position()), 1e-4);

        second.turn(5, 0);
        assertEq(helper, "told it turned its head", 1, saddle.turned);

        second.stopRiding();
        assertEq(helper, "told it got off", 1, saddle.removed);
        assertEq(helper, "and put where the car says, x", car.getX() + 2, second.getX(), 1e-6);
        assertEq(helper, "z", car.getZ(), second.getZ(), 1e-6);
        helper.succeed();
    }

    /**
     * A rider with a mover of its own gives way to what it rides: still, though its producer asks it to walk, and
     * turned as the vehicle's {@link Rideable#riderRotation} says — leaning with it here. On a vanilla boat, which has
     * no such answer, it takes the way vanilla turned the body.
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
        assertEq(helper, "leaning as the car says", 15f, own.state().roll, 1e-3f);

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

    /**
     * What a graph asks of who rides what ({@link RidingLibrary}) is vanilla's own answer, on a stack: a zombie on a
     * pig in a boat with a chicken beside the pig. And on a prefab body, its {@link Rideable}'s.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphFindsWhoRidesWhat(GameTestHelper helper) {
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(1, 2, 1));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        Chicken chicken = helper.spawnWithNoFreeWill(EntityType.CHICKEN, 1, 2, 1);
        assertTrue(helper, "nobody rides yet", !RidingLibrary.isPassenger(pig));
        assertTrue(helper, "so no vehicle", RidingLibrary.getVehicle(pig) == null);
        assertTrue(helper, "and no root, rather than itself", RidingLibrary.getRootVehicle(pig) == null);
        assertTrue(
                helper, "nobody in the boat", RidingLibrary.getPassengers(boat).isEmpty());
        assertTrue(helper, "nobody steers it", RidingLibrary.getControllingPassenger(boat) == null);

        assertTrue(helper, "the pig gets in", pig.startRiding(boat, true));
        assertTrue(helper, "the chicken beside it", chicken.startRiding(boat, true));
        assertTrue(helper, "the zombie on the pig", zombie.startRiding(pig, true));
        assertTrue(helper, "the zombie rides", RidingLibrary.isPassenger(zombie));
        assertEq(helper, "the pig, right under it", pig, RidingLibrary.getVehicle(zombie));
        assertEq(helper, "the boat at the bottom", boat, RidingLibrary.getRootVehicle(zombie));
        assertEq(helper, "the boat under the pig too", boat, RidingLibrary.getRootVehicle(pig));
        assertEq(helper, "only those right in the boat", List.of(pig, chicken), RidingLibrary.getPassengers(boat));
        assertEq(helper, "the zombie on the pig", List.of(zombie), RidingLibrary.getPassengers(pig));
        assertEq(helper, "a boat is steered by its first", pig, RidingLibrary.getControllingPassenger(boat));

        zombie.stopRiding();
        assertTrue(helper, "off, it rides nothing", RidingLibrary.getVehicle(zombie) == null);
        assertTrue(
                helper,
                "and the pig carries nobody",
                RidingLibrary.getPassengers(pig).isEmpty());

        StudioEntity car = car(helper, new BlockPos(4, 2, 3));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "a player gets in the car", player.startRiding(car));
            assertEq(
                    helper, "the car steered as its Rideable says", player, RidingLibrary.getControllingPassenger(car));
            assertEq(helper, "found from the player", car, RidingLibrary.getVehicle(player));
        } finally {
            remove(helper, player);
        }
        assertTrue(helper, "nobody, nothing", RidingLibrary.getVehicle(null) == null);
        assertTrue(helper, "and nobody on it", RidingLibrary.getPassengers(null).isEmpty());
        helper.succeed();
    }

    /**
     * A body is saved with the one player riding it, as vanilla saves a boat: out of the level's save and into theirs,
     * and gone from the level as they leave. On either class of prefab body.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyLeavesWithTheOnePlayerRidingIt(GameTestHelper helper) {
        leavesWithItsPlayer(helper, car(helper, new BlockPos(2, 2, 3)));
        leavesWithItsPlayer(helper, body(helper, ESEntities.STUDIO_LIVING.get(), new BlockPos(5, 2, 3), false));
        helper.succeed();
    }

    private static void leavesWithItsPlayer(GameTestHelper helper, Entity body) {
        assertTrue(helper, "saved with the level while nobody rides it", body.shouldBeSaved());
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "a player gets on", player.startRiding(body));
            assertTrue(helper, "no longer saved with the level", !body.shouldBeSaved());
            assertTrue(helper, "but with the player", savedVehicle(player));
        } finally {
            leave(helper, player);
        }
        assertTrue(helper, "gone as they leave", helper.getLevel().getEntity(body.getUUID()) == null);
    }

    /**
     * Unless its {@link Rideable} keeps it in the level: saved there whoever rides it, left out of the player's own
     * save — the body would be put back a second time from it — and standing there empty as they leave.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyItsRideableKeepsStaysAsItsPlayerLeaves(GameTestHelper helper) {
        staysAsItsPlayerLeaves(helper, car(helper, new BlockPos(2, 2, 3)));
        staysAsItsPlayerLeaves(helper, body(helper, ESEntities.STUDIO_LIVING.get(), new BlockPos(5, 2, 3), false));
        helper.succeed();
    }

    private static void staysAsItsPlayerLeaves(GameTestHelper helper, Entity body) {
        saddle(body).stays = true;
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "a player gets on", player.startRiding(body));
            assertTrue(helper, "still saved with the level", body.shouldBeSaved());
            assertTrue(helper, "and not with the player", !savedVehicle(player));
        } finally {
            leave(helper, player);
        }
        assertEq(helper, "there as they have left", body, helper.getLevel().getEntity(body.getUUID()));
        assertTrue(helper, "nobody on it", body.getPassengers().isEmpty());
    }

    /**
     * Of bodies riding one another vanilla saves all or none with the player, asking the one at the bottom: a pig
     * ridden on a body that stays, stays with it; a body that would stay goes with the boat it stands in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodyAtTheBottomSaysWhetherAStackStays(GameTestHelper helper) {
        StudioEntity car = car(helper, new BlockPos(2, 2, 3));
        saddle(car).stays = true;
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 1));
        assertTrue(helper, "the pig gets on the car", pig.startRiding(car));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "a player on the pig", player.startRiding(pig, true));
            assertTrue(helper, "the car is saved with the level", car.shouldBeSaved());
            assertTrue(helper, "nothing with the player", !savedVehicle(player));
        } finally {
            leave(helper, player);
        }
        assertEq(helper, "the pig still on the car", List.of(pig), car.getPassengers());
        assertEq(helper, "in the level", pig, helper.getLevel().getEntity(pig.getUUID()));

        StudioEntity carried = car(helper, new BlockPos(5, 2, 3));
        saddle(carried).stays = true;
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(5, 2, 1));
        assertTrue(helper, "a car gets in a boat", carried.startRiding(boat, true));
        ServerPlayer other = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "a player in the car", other.startRiding(carried));
            assertTrue(helper, "the boat is saved with them", savedVehicle(other));
        } finally {
            leave(helper, other);
        }
        assertTrue(helper, "the boat gone", helper.getLevel().getEntity(boat.getUUID()) == null);
        assertTrue(helper, "and the car in it", helper.getLevel().getEntity(carried.getUUID()) == null);
        helper.succeed();
    }

    // ---- fixtures

    /** Whether what {@code player} rides is in the player's own save. */
    private static boolean savedVehicle(ServerPlayer player) {
        return player.saveWithoutId(new CompoundTag()).contains("RootVehicle");
    }

    /** As their client disconnects: still riding, unlike {@link #remove}. */
    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** A car: a mover steered by a player's input, ridden as {@link SaddleComponent} answers. */
    private static StudioEntity car(GameTestHelper helper, BlockPos at) {
        return car(helper, at, true);
    }

    private static StudioEntity car(GameTestHelper helper, BlockPos at, boolean moved) {
        return body(helper, ESEntities.STUDIO_ENTITY.get(), at, moved);
    }

    /** @param moved whether a mover drives it; without, it is a body vanilla places */
    private static <T extends Entity> T body(GameTestHelper helper, EntityType<T> type, BlockPos at, boolean moved) {
        SaddleComponent.register();
        ESGameTestHelpers.buildFloor(helper);
        T car = helper.spawn(type, at);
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
    static void answerTeleport(GameTestHelper helper, ServerPlayer player) {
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
