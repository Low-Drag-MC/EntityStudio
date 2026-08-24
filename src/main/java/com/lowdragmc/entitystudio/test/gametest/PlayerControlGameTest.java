package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The server simulating a body from what a client asked for, and vanilla staying out of it.</b>
 *
 * <p>What these cannot reach is the half that needs a second machine — a real client predicting, a
 * real correction crossing the wire, and what a <i>third</i> player sees. Doc 21 Phase 4 says so
 * plainly and this file does not pretend otherwise: the pieces below are the server's arithmetic and
 * the mixin gates, each provable on one machine, and the end-to-end look is checked by hand with two
 * clients.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerControlGameTest {

    private PlayerControlGameTest() {
    }

    /**
     * <b>Players' velocity is broadcast now.</b> Vanilla withholds it, and a mover watching one
     * reads zero.
     *
     * <p>{@code EntityType.defaultTrackDeltasSupplier()} opens with {@code this != PLAYER}, so
     * {@code ServerEntity.sendChanges} skips the motion packet entirely — and a remote player
     * computes no velocity locally either, because {@code LivingEntity.travel}'s body sits inside
     * {@code isControlledByLocalInstance()}. The result is a blend space mixing an idle over a body
     * that is visibly running, with nothing logged, because zero looks exactly like standing still.
     *
     * <p>Asserted rather than trusted because the write is a mixin against a {@code final} field
     * set from a builder: a rename upstream turns it into a no-op, and this is the only thing that
     * would say so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayersVelocityIsBroadcast(GameTestHelper helper) {
        assertTrue(helper, "EntityType.PLAYER.trackDeltas() must be on",
                EntityType.PLAYER.trackDeltas());
        assertTrue(helper, "and nothing else was turned on by accident",
                !EntityType.PAINTING.trackDeltas());
        helper.succeed();
    }

    /**
     * A body an EntityStudio mover drives is not also integrated by vanilla.
     *
     * <p>Two things moving one body does not throw and does not log; it presents as an entity
     * travelling at roughly twice the speed it animates at. The check is direct: call
     * {@code travel} on a body in mid-air and see whether gravity was applied to its velocity.
     *
     * <p>Both halves are asserted, because a gate that is always true and a gate that is always
     * false are equally green against the first half alone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillaDoesNotIntegrateABodyWeDrive(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity undriven = helper.spawn(EntityType.PIG, new BlockPos(1, 4, 1));
        undriven.setDeltaMovement(Vec3.ZERO);
        undriven.setNoGravity(false);
        assertTrue(helper, "a pig nobody drives is not driven", !DrivenEntities.isDriven(undriven));
        undriven.travel(Vec3.ZERO);
        assertTrue(helper, "and vanilla pulls it down, got " + undriven.getDeltaMovement().y,
                undriven.getDeltaMovement().y < -1e-4);

        LivingEntity driven = helper.spawn(EntityType.PIG, new BlockPos(3, 4, 1));
        MoverPrefabs.give(driven);
        driven.setDeltaMovement(Vec3.ZERO);
        assertTrue(helper, "the second pig is driven", DrivenEntities.isDriven(driven));
        driven.travel(Vec3.ZERO);
        assertEq(helper, "and vanilla left its velocity alone",
                0f, (float) driven.getDeltaMovement().y, 1e-6f);
        helper.succeed();
    }

    /**
     * A prefab attached as decoration does <b>not</b> take movement over.
     *
     * <p>A mount without {@code ESMountFlags.CONTROL} says in as many words that nothing about the
     * host changes.
     * If the suppression gate asked "does this entity have a mover" instead of "does it have one
     * that drives it", a pair of wings would stop a pig walking — and the pig would stand there
     * flapping, which is a bug report about the wings.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObservingPrefabDoesNotTakeMovementOver(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = helper.spawn(EntityType.PIG, new BlockPos(1, 4, 1));
        MoverPrefabs.observe(pig);

        assertTrue(helper, "it has a mover", ESEntityInstances.mover(pig) != null);
        assertTrue(helper, "but nothing that drives it", !DrivenEntities.isDriven(pig));

        pig.setDeltaMovement(Vec3.ZERO);
        pig.travel(Vec3.ZERO);
        assertTrue(helper, "so vanilla still moves it, got " + pig.getDeltaMovement().y,
                pig.getDeltaMovement().y < -1e-4);
        helper.succeed();
    }

    /** A body in a boat is moved by the boat, whatever prefab it is wearing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPassengerIsLeftToItsVehicle(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity vehicle = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        LivingEntity rider = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        MoverPrefabs.give(rider);
        assertTrue(helper, "driven while standing", DrivenEntities.isDriven(rider));

        rider.startRiding(vehicle, true);
        assertTrue(helper, "it really is riding", rider.isPassenger());
        assertTrue(helper, "and is left alone while it does", !DrivenEntities.isDriven(rider));
        helper.succeed();
    }

    /**
     * <b>The server moves the body from the request, not from a reported position.</b>
     *
     * <p>Which is the whole milestone in one assertion. The queue is what makes the mover run from
     * a client's moves rather than from local producers: {@code MovementComponent.updateTick} routes
     * to it as soon as one exists, so the first message is also the handover.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerSimulatesWhatTheClientAskedFor(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        double startZ = entity.getZ();

        for (int seq = 0; seq < 10; seq++) {
            mover.prediction().receive(batch(entity, forward(seq)));
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "it walked, from " + startZ + " to " + entity.getZ(),
                entity.getZ() - startZ > 1.0);
        assertTrue(helper, "and reports a real speed, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() > 1f);
        assertEq(helper, "with nothing left waiting", 0, mover.prediction().backlog());
        helper.succeed();
    }

    /**
     * A burst of requests is spent at a bounded rate, and the queue still drains.
     *
     * <p>The failure this guards is invisible from anywhere else: with one move per tick and moves
     * arriving at the rate they are consumed, the queue is a random walk with a floor — it grows on
     * every hiccup and never recovers, so the entity's path stays perfectly right and happens
     * permanently late. Every position assertion still passes; only other players notice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBurstIsSpentAtABoundedRate(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ServerPrediction prediction = mover.prediction();

        // more than the queue holds, so what survives is the newest — an old move is a move the
        // client is already well past
        for (int seq = 0; seq < 8; seq++) {
            prediction.receive(batch(entity, forward(seq)));
        }
        int queued = prediction.backlog();
        assertTrue(helper, "the queue is bounded, got " + queued, queued > 0 && queued <= 4);

        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "and one tick does not spend it all in one go, left " + prediction.backlog(),
                prediction.backlog() < queued);

        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "but it does drain", 0, prediction.backlog());
        helper.succeed();
    }

    /**
     * The server corrects a client that claims to be somewhere it is not — and only then.
     *
     * <p>Agreement is the normal case and a correction for a move the client got right is pure cost:
     * bandwidth out, and a rollback, a replay and a visual offset in, all to arrive where the entity
     * already was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyADisagreementProducesACorrection(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ServerPrediction prediction = mover.prediction();

        // a claim that matches wherever the server ends up: sent before the tick, measured after,
        // which is exactly what a client does — so the two agree to within a tick of walking. Ask
        // for nothing, so a tick of walking is zero.
        prediction.receive(batch(entity, MoveIntent.NONE.withSeq(0)));
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "nothing to correct", prediction.correctionFor(mover, entity) == null);

        // and now a claim that is plainly wrong
        prediction.receive(new MoveBatch(List.of(MoveIntent.NONE.withSeq(1)),
                entity.getX() + 5, entity.getY(), entity.getZ()));
        ESGameTestHelpers.tick(entity);
        MoveCorrection correction = prediction.correctionFor(mover, entity);
        if (correction == null) {
            helper.fail("five blocks apart and no correction");
            return;
        }
        assertEq(helper, "which names the move it is about", 1, correction.seq());
        assertEq(helper, "and carries where the server really was",
                (float) entity.getX(), (float) correction.x(), 1e-4f);
        helper.succeed();
    }

    /** Ten quiet ticks and the body is stopped once, then left to the world. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDriverWhoGoesQuietHasTheirBodyStopped(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }

        for (int seq = 0; seq < 6; seq++) {
            mover.prediction().receive(batch(entity, forward(seq)));
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "moving to begin with", mover.horizontalSpeed() > 1f);

        for (int i = 0; i < 15; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "silence stops it rather than leaving it running",
                0f, mover.horizontalSpeed(), 1e-3f);
        helper.succeed();
    }

    /** An entity carrying a mover and a keyboard-shaped producer, ready to be driven remotely. */
    private static StudioEntity drivable(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            return root;
        });
        return entity;
    }

    /** "Hold forward", numbered. */
    private static MoveIntent forward(int seq) {
        return new MoveIntent(seq, 1f, 0f, 0f, 0f, 0f, MoveFlags.NONE);
    }

    /** One message, claiming the entity is exactly where the server currently has it. */
    private static MoveBatch batch(StudioEntity entity, MoveIntent move) {
        return new MoveBatch(List.of(move), entity.getX(), entity.getY(), entity.getZ());
    }
}
