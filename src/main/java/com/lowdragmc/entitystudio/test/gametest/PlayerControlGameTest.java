package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The server simulating a body from what a client asked for, and vanilla staying out of it.
 *
 * <p>Not covered: the half that needs a second machine — a real client predicting, a correction crossing the wire,
 * what a third player sees (doc 21 Phase 4). These are the server's arithmetic and the mixin gates; the end-to-end look
 * is checked by hand with two clients.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerControlGameTest {

    private PlayerControlGameTest() {}

    /**
     * Players' velocity is broadcast. Vanilla withholds it ({@code EntityType.defaultTrackDeltasSupplier()} opens with
     * {@code this != PLAYER}, so {@code ServerEntity.sendChanges} skips the motion packet), and a remote player computes
     * none locally either ({@code LivingEntity.travel}'s body is inside {@code isControlledByLocalInstance()}): a mover
     * watching one reads zero, and a blend space plays idle over a running body with nothing logged.
     *
     * <p>Asserted because the write is a mixin against a {@code final} field set from a builder: a rename upstream turns
     * it into a no-op, and this is the only thing that would say so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayersVelocityIsBroadcast(GameTestHelper helper) {
        assertTrue(helper, "EntityType.PLAYER.trackDeltas() must be on", EntityType.PLAYER.trackDeltas());
        assertTrue(helper, "and nothing else was turned on by accident", !EntityType.PAINTING.trackDeltas());
        helper.succeed();
    }

    /**
     * A body an EntityStudio mover drives is not also integrated by vanilla. Two things moving one body neither throws
     * nor logs; it shows as an entity travelling at about twice the speed it animates at.
     *
     * <p>Both halves are asserted: each alone is passed by a gate stuck one way (never driven, or always driven).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillaDoesNotIntegrateABodyWeDrive(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity undriven = ESGameTestHelpers.pig(helper, new BlockPos(1, 4, 1));
        undriven.setDeltaMovement(Vec3.ZERO);
        undriven.setNoGravity(false);
        assertTrue(helper, "a pig nobody drives is not driven", !DrivenEntities.isDriven(undriven));
        undriven.travel(Vec3.ZERO);
        assertTrue(
                helper,
                "and vanilla pulls it down, got " + undriven.getDeltaMovement().y,
                undriven.getDeltaMovement().y < -1e-4);

        LivingEntity driven = ESGameTestHelpers.pig(helper, new BlockPos(3, 4, 1));
        MoverPrefabs.give(driven);
        driven.setDeltaMovement(Vec3.ZERO);
        assertTrue(helper, "the second pig is driven", DrivenEntities.isDriven(driven));
        driven.travel(Vec3.ZERO);
        assertEq(helper, "and vanilla left its velocity alone", 0f, (float) driven.getDeltaMovement().y, 1e-6f);
        helper.succeed();
    }

    /**
     * A prefab attached as decoration does not take movement over: a mount without {@code ESMountFlags.CONTROL} changes
     * nothing about the host. A gate asking "has a mover" instead of "has one that drives it" would let a pair of wings
     * stop a pig walking.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObservingPrefabDoesNotTakeMovementOver(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 4, 1));
        MoverPrefabs.observe(pig);

        assertTrue(helper, "it has a mover", ESEntityRuntime.mover(pig) != null);
        assertTrue(helper, "but nothing that drives it", !DrivenEntities.isDriven(pig));

        pig.setDeltaMovement(Vec3.ZERO);
        pig.travel(Vec3.ZERO);
        assertTrue(
                helper, "so vanilla still moves it, got " + pig.getDeltaMovement().y, pig.getDeltaMovement().y < -1e-4);
        helper.succeed();
    }

    /** A body in a boat is moved by the boat, whatever prefab it is wearing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPassengerIsLeftToItsVehicle(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity vehicle = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        LivingEntity rider = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        MoverPrefabs.give(rider);
        assertTrue(helper, "driven while standing", DrivenEntities.isDriven(rider));

        rider.startRiding(vehicle, true);
        assertTrue(helper, "it really is riding", rider.isPassenger());
        assertTrue(helper, "and is left alone while it does", !DrivenEntities.isDriven(rider));
        helper.succeed();
    }

    /**
     * The server moves the body from the request, not from a reported position. The queue is what makes the mover run
     * from a client's moves rather than local producers: {@code MovementComponent.updateTick} routes to it as soon as one
     * exists, so the first message is also the handover.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerSimulatesWhatTheClientAskedFor(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        double startZ = entity.getZ();

        for (int seq = 0; seq < 10; seq++) {
            mover.prediction().receive(batch(entity, forward(seq)));
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "it walked, from " + startZ + " to " + entity.getZ(), entity.getZ() - startZ > 1.0);
        assertTrue(helper, "and reports a real speed, got " + mover.horizontalSpeed(), mover.horizontalSpeed() > 1f);
        assertEq(helper, "with nothing left waiting", 0, mover.prediction().backlog());
        helper.succeed();
    }

    /**
     * A burst of requests is spent at a bounded rate, and the queue still drains. Guards a failure invisible elsewhere:
     * with one move per tick and moves arriving as fast as they are consumed, the queue is a random walk with a floor —
     * it grows on every hiccup and never recovers, so the path stays right and permanently late. Every position
     * assertion still passes; only other players notice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBurstIsSpentAtABoundedRate(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ServerPrediction prediction = mover.prediction();

        // that there is a bound is asserted, not its value: the depth is ServerPrediction's business (it has changed),
        // and a copy of the number here broke on every retune. What matters is that a client that never stops talking
        // cannot grow the queue without limit.
        for (int seq = 0; seq < 40; seq++) {
            prediction.receive(batch(entity, forward(seq)));
        }
        int queued = prediction.backlog();
        assertTrue(helper, "a burst is held at all, got " + queued, queued > 0);
        for (int seq = 40; seq < 80; seq++) {
            prediction.receive(batch(entity, forward(seq)));
        }
        assertEq(helper, "and twice as much arriving does not make it any deeper", queued, prediction.backlog());

        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "one tick does not spend it all in one go, left " + prediction.backlog(),
                prediction.backlog() > 0 && prediction.backlog() < queued);

        // generously more than the depth: draining is the property, how long it takes is MAX_CREDIT's business. Longer
        // than the driver may stay quiet (ServerPrediction.SILENCE_TICKS) on purpose: a queue Unreal's size outlasts
        // it, and going quiet must not leave what was received unrun
        for (int i = 0; i < queued * 2 + 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "but it does drain", 0, prediction.backlog());
        helper.succeed();
    }

    /**
     * The server corrects a client that claims to be somewhere it is not, and only then: a correction for a move the
     * client got right is pure cost — bandwidth, a rollback, a replay and a visual offset, to arrive where it already
     * was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyADisagreementProducesACorrection(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ServerPrediction prediction = mover.prediction();

        // a claim sent before the tick and measured after, as a client's is, agrees to within a tick of walking; asking
        // for nothing makes that zero
        prediction.receive(batch(entity, MoveIntent.NONE.withSeq(0)));
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "nothing to correct", prediction.correctionFor(mover, entity) == null);

        // and now a claim that is plainly wrong
        prediction.receive(new MoveBatch(
                1,
                List.of(MoveIntent.NONE.withSeq(1)),
                entity.getX() + 5,
                entity.getY(),
                entity.getZ(),
                mover.state().yaw,
                mover.state().modeId,
                MoveBatch.trackOf(mover.state()),
                MoveBatch.modifiersOf(mover.state())));
        ESGameTestHelpers.tick(entity);
        MoveCorrection correction = prediction.correctionFor(mover, entity);
        if (correction == null) {
            helper.fail("five blocks apart and no correction");
            return;
        }
        assertEq(helper, "which names the move it is about", 1, correction.seq());
        // the position is inside the encoded state, so it is asked by decoding what a client would. Measured before
        // decoding, so the comparison cannot become a tautology if decoding moves the entity.
        double serverX = entity.getX();
        var restored = new MoveSnapshot();
        assertTrue(helper, "and decodes", correction.into(restored, mover, entity));
        assertEq(helper, "and carries where the server really was", (float) serverX, (float) restored.x(), 1e-4f);
        helper.succeed();
    }

    /**
     * A client right about where it is but wrong about what it is running is corrected too — Unreal's
     * {@code FMoverSyncState::ShouldReconcile} compares the mode and which modifiers are on the body beside the position.
     * A slow the server put on a body moves it no differently on the tick it arrives, and one that only slows a turn
     * never does: judged by the position alone, the client would never hear of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientWrongAboutItsModeOrModifiersIsCorrected(GameTestHelper helper) {
        StudioEntity moded = drivable(helper, new BlockPos(1, 2, 1));
        StudioEntity slowed = drivable(helper, new BlockPos(5, 2, 1));
        MovementComponent modedMover = ESEntityRuntime.mover(moded);
        MovementComponent slowedMover = ESEntityRuntime.mover(slowed);
        if (modedMover == null || slowedMover == null) {
            helper.fail("the trees did not build");
            return;
        }
        // settled on the floor, and agreeing about everything
        for (int seq = 0; seq < 4; seq++) {
            modedMover.prediction().receive(batch(moded, MoveIntent.NONE.withSeq(seq)));
            slowedMover.prediction().receive(batch(slowed, MoveIntent.NONE.withSeq(seq)));
            ESGameTestHelpers.tick(moded);
            ESGameTestHelpers.tick(slowed);
            assertTrue(
                    helper,
                    "nothing to correct on " + seq,
                    modedMover.prediction().correctionFor(modedMover, moded) == null
                            && slowedMover.prediction().correctionFor(slowedMover, slowed) == null);
        }

        // the right place, in a mode the server is not running
        var state = modedMover.state();
        modedMover
                .prediction()
                .receive(new MoveBatch(
                        1,
                        List.of(MoveIntent.NONE.withSeq(4)),
                        moded.getX(),
                        moded.getY(),
                        moded.getZ(),
                        state.yaw,
                        "es:falling",
                        MoveBatch.trackOf(state),
                        MoveBatch.modifiersOf(state)));
        ESGameTestHelpers.tick(moded);
        assertTrue(
                helper,
                "a mode the server is not in is corrected",
                modedMover.prediction().correctionFor(modedMover, moded) != null);

        // the right place and mode, without the slow the server put on the body after the move. Still queued, and that
        // counts too: Unreal's FMovementModifierGroup::ShouldReconcile compares the queued list beside the active one
        slowedMover.prediction().receive(batch(slowed, MoveIntent.NONE.withSeq(4)));
        ESGameTestHelpers.tick(slowed);
        slowedMover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f));
        assertTrue(
                helper,
                "a modifier the client does not have is corrected",
                slowedMover.prediction().correctionFor(slowedMover, slowed) != null);
        helper.succeed();
    }

    /**
     * A client that starts predicting over — its mover switched off and on, a new copy on a new player — numbers its
     * requests from zero again, and the server runs them from there: the session they arrive under says the old numbers
     * are done with. Without it every request of the new session at or below the old session's last was taken for one
     * already run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNewPredictionIsRunFromItsFirstRequest(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ServerPrediction prediction = mover.prediction();
        for (int seq = 0; seq < 30; seq++) {
            prediction.receive(batch(7, entity, MoveIntent.NONE.withSeq(seq)));
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the first session ran to its last request", 29, prediction.lastAppliedSeq());

        for (int seq = 0; seq < 6; seq++) {
            prediction.receive(batch(8, entity, forward(seq)));
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "a new session's requests are run from its first", 5, prediction.lastAppliedSeq());
        assertTrue(helper, "and walk the body", mover.horizontalSpeed() > 1f);

        // a rejected read has no moves and starts no session: a repeat of the new session's own
        // move after it is still one already run
        var state = mover.state();
        prediction.receive(new MoveBatch(
                0,
                List.of(),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                state.yaw,
                state.modeId,
                MoveBatch.NO_TRACK,
                MoveBatch.modifiersOf(state)));
        prediction.receive(batch(8, entity, forward(3)));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "a repeat of an old move is still dropped", 5, prediction.lastAppliedSeq());
        helper.succeed();
    }

    /** Ten quiet ticks and the body is stopped once, then left to the world. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDriverWhoGoesQuietHasTheirBodyStopped(GameTestHelper helper) {
        StudioEntity entity = drivable(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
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
        assertEq(helper, "silence stops it rather than leaving it running", 0f, mover.horizontalSpeed(), 1e-3f);
        helper.succeed();
    }

    /**
     * The upstream message survives a round trip, blocks and all. The schema's fields are {@code MoveIntentTest}'s; this
     * asserts what {@link MoveBatch} adds: the sequence number outside the schema (it names the request rather than being
     * part of it) and the shape header written once per message, not per move. Both can go wrong in a way that still
     * decodes — a seq read after the fields instead of before still produces numbers, just not these.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUplinkMessageRoundTrips(GameTestHelper helper) {
        MoveIntent first = forward(7);
        CharacterIntentBlock character = first.block(CharacterIntentBlock.TYPE);
        character.yaw = 137.5f;
        character.flags = MoveFlags.LOOK | MoveFlags.SPRINT | MoveFlags.PRONE | MoveFlags.TOGGLE_FLY;

        MoveBatch sent = new MoveBatch(
                -123456789,
                List.of(first, forward(8), forward(9)),
                1.5,
                2.5,
                -3.5,
                -42.25f,
                "es:falling",
                0.375f,
                -1234567);
        ESStateBytes out = new ESStateBytes(64);
        sent.write(out);
        MoveBatch back = MoveBatch.read(ESStateBytes.reading(out.toByteArray()));

        assertEq(helper, "the prediction it belongs to", -123456789, back.session());
        assertEq(helper, "every move arrives", 3, back.moves().size());
        assertEq(helper, "and keeps its number", 7, back.moves().get(0).seq());
        assertEq(
                helper, "and the last one keeps its own", 9, back.moves().get(2).seq());
        CharacterIntentBlock arrived = CharacterIntentBlock.of(back.moves().get(0));
        assertEq(helper, "the push survives", 1f, arrived.forward, 1e-5f);
        assertEq(helper, "and the frame it was measured in", 137.5f, arrived.yaw, 1e-3f);
        assertTrue(
                helper,
                "and every button, the highest bit too",
                MoveFlags.has(arrived.flags, MoveFlags.PRONE)
                        && MoveFlags.has(arrived.flags, MoveFlags.SPRINT)
                        && MoveFlags.has(arrived.flags, MoveFlags.TOGGLE_FLY));
        assertEq(helper, "and the position claim", 1.5f, (float) back.clientX(), 1e-6f);
        assertEq(helper, "and its Z", -3.5f, (float) back.clientZ(), 1e-6f);
        // the claims beside the position say why two sides disagreed, and a wire field nothing reads back can be
        // silently dropped. Their widths differ, so a misordered read shows here rather than as a mysterious correction
        // later.
        assertEq(helper, "the facing it ended in", -42.25f, back.clientYaw(), 1e-6f);
        assertEq(helper, "the mode it was in", "es:falling", back.clientMode());
        assertEq(helper, "and how far into the montage carrying it", 0.375f, back.clientTrack(), 1e-6f);
        assertEq(helper, "and which modifiers were on it", -1234567, back.clientModifiers());
        helper.succeed();
    }

    /**
     * A stance the server was never configured for, arriving as a bit it decoded off the wire. The script that decides
     * to go prone runs on the client only, so a server with a crawling body did it from the request alone. Nothing is
     * special-cased for prone: it is a bit in the character block's buttons like any other, turned into a stance by
     * {@code CharacterMoveBlock} and a speed by {@code WalkingMode}.
     *
     * <p>Two bodies, one request apart: a single slow body proves nothing (wrong floor, never got going, batch dropped),
     * so the plain one is the control, fed the identical request with the bit cleared. The UI scenario asserts the same
     * through a real keyboard and connection; this one is headless and deterministic.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStanceTheServerOnlyLearnsFromTheWireReachesTheMode(GameTestHelper helper) {
        int prone = MoveFlags.PRONE;

        StudioEntity crawler = drivable(helper, new BlockPos(2, 2, 2));
        StudioEntity walker = drivable(helper, new BlockPos(6, 2, 2));
        MovementComponent crawlMover = ESEntityRuntime.mover(crawler);
        MovementComponent walkMover = ESEntityRuntime.mover(walker);
        if (crawlMover == null || walkMover == null) {
            helper.fail("the trees did not build");
            return;
        }
        double crawlStart = crawler.getZ();
        double walkStart = walker.getZ();

        for (int seq = 0; seq < 20; seq++) {
            // through the codec, not handed over as an object: a request passed straight to the queue would pass even
            // if the bit never survived being written down
            crawlMover.prediction().receive(overTheWire(batch(crawler, forward(seq, prone))));
            walkMover.prediction().receive(overTheWire(batch(walker, forward(seq, MoveFlags.NONE))));
            ESGameTestHelpers.tick(crawler);
            ESGameTestHelpers.tick(walker);
        }

        CharacterMoveBlock crawlStance = crawlMover.state().peek(CharacterMoveBlock.TYPE);
        CharacterMoveBlock walkStance = walkMover.state().peek(CharacterMoveBlock.TYPE);
        if (crawlStance == null || walkStance == null) {
            helper.fail("a body that walked has no character block");
            return;
        }
        assertTrue(helper, "the server decoded the bit into a stance", crawlStance.prone);
        assertTrue(helper, "and the control did not somehow acquire one", !walkStance.prone);

        double crawled = crawler.getZ() - crawlStart;
        double walked = walker.getZ() - walkStart;
        assertTrue(helper, "the control really walked, got " + walked, walked > 1.0);
        assertTrue(helper, "the crawler moved at all, got " + crawled, crawled > 0.0);
        // authored at 0.15 of the walk speed; half is a wide margin that still cannot be reached by
        // a body the flag never slowed down
        assertTrue(helper, "and crawled rather than walked: " + crawled + " against " + walked, crawled < walked * 0.5);
        helper.succeed();
    }

    /**
     * A message written against a shape this side does not share is dropped, not decoded: a block registered on one end
     * and not the other shifts every field after it, and the decode yields plausible numbers in the wrong slots. The
     * decoder here is the server, which never runs a producer and so is the end most likely to miss a block;
     * {@code MoveIntentBlocks.bootstrap()} prevents that, and this proves the fallback is a refusal rather than a guess.
     *
     * <p>Dropping the whole message is safe: another follows next tick, and reusing the last accepted request is what a
     * dropped packet already does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMessageOfAnotherShapeIsDroppedRatherThanDecoded(GameTestHelper helper) {
        ESStateBytes out = new ESStateBytes(64);
        out.varInt(1); // one move
        out.varInt(MoveIntent.schema().size() + 1); // …described by a schema one field wider
        out.i16(0x1234);
        out.i32(3);
        out.f32(1f);
        out.f64(0);
        out.f64(0);
        out.f64(0);

        MoveBatch back = MoveBatch.read(ESStateBytes.reading(out.toByteArray()));
        assertTrue(
                helper,
                "a shape we do not share must yield no moves",
                back.moves().isEmpty());
        assertEq(helper, "and no position claim either", 0f, (float) back.clientX(), 0f);
        helper.succeed();
    }

    /** An entity carrying a mover and a keyboard-shaped producer, ready to be driven remotely. */
    private static StudioEntity drivable(GameTestHelper helper) {
        return drivable(helper, new BlockPos(2, 2, 2));
    }

    /**
     * The same, somewhere else on the floor, for tests that need a control. {@code buildFloor}'s floor runs to x = 8, so
     * two bodies four blocks apart both have ground under them and neither stands where the other will walk.
     */
    private static StudioEntity drivable(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new ControllerComponent());
            return root;
        });
        return entity;
    }

    /** "Hold forward", numbered. */
    private static MoveIntent forward(int seq) {
        MoveIntent intent = new MoveIntent(seq);
        intent.block(CharacterIntentBlock.TYPE).forward = 1f;
        return intent;
    }

    /** …and holding something else at the same time. */
    private static MoveIntent forward(int seq, int flags) {
        MoveIntent intent = forward(seq);
        intent.block(CharacterIntentBlock.TYPE).flags = flags;
        return intent;
    }

    /** A message that has actually been written down and read back, as one from a client has. */
    private static MoveBatch overTheWire(MoveBatch sent) {
        ESStateBytes out = new ESStateBytes(64);
        sent.write(out);
        return MoveBatch.read(ESStateBytes.reading(out.toByteArray()));
    }

    /** One message, claiming the entity is exactly where the server currently has it. */
    private static MoveBatch batch(StudioEntity entity, MoveIntent move) {
        // the state is mirrored from the mover, not made up: a claim carrying a made-up mode is a disagreement
        return batch(1, entity, move);
    }

    /** {@link #batch(StudioEntity, MoveIntent)}, numbered in the client's prediction {@code session}. */
    private static MoveBatch batch(int session, StudioEntity entity, MoveIntent move) {
        var state = entity.movement().state();
        return new MoveBatch(
                session,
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
