package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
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

    private PlayerControlGameTest() {}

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
        assertTrue(helper, "EntityType.PLAYER.trackDeltas() must be on", EntityType.PLAYER.trackDeltas());
        assertTrue(helper, "and nothing else was turned on by accident", !EntityType.PAINTING.trackDeltas());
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
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ServerPrediction prediction = mover.prediction();

        // ⚠️ The BOUND is asserted rather than its value. It used to be "no more than four", which
        // is the same number written twice — once in ServerPrediction and once here — so tuning it
        // broke this test without telling anyone anything. What matters is that a client which
        // never stops talking cannot make the queue grow without limit; the depth that happens to
        // be is ServerPrediction's business, and it changed once already.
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

        // generously more than the depth, because draining is the property and how long it takes is
        // MAX_CREDIT's business. ⚠️ Longer than the driver may stay quiet (ServerPrediction.SILENCE_TICKS):
        // a queue Unreal's size outlasts it, and going quiet must not leave what was received unrun
        for (int i = 0; i < queued * 2 + 4; i++) {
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
        MovementComponent mover = ESEntityRuntime.mover(entity);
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
        // ⚠️ Where the body is is inside the encoded state now, not three doubles beside it, so the
        // only honest way to ask is to decode the thing a client would decode. Measured before, so
        // the comparison could not become a tautology if decoding ever moved the entity again.
        double serverX = entity.getX();
        var restored = new com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot();
        assertTrue(helper, "and decodes", correction.into(restored, mover, entity));
        assertEq(helper, "and carries where the server really was", (float) serverX, (float) restored.x(), 1e-4f);
        helper.succeed();
    }

    /**
     * ⭐ <b>And a client right about where it is but wrong about what it is running</b> — Unreal's
     * {@code FMoverSyncState::ShouldReconcile}, which compares the mode and which modifiers are on the
     * body beside the position ({@code MoverSimulationTypes.h:290-295}). A slow the server put on a
     * body moves it no differently on the tick it arrives, and one that only slows a turn never
     * moves it differently at all: judged by the position alone, the client never heard of it.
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

        // the right place and mode, without the slow the server put on the body after the move.
        // Still queued, and that counts too: Unreal compares the queued list beside the active one
        // (MovementModifier.cpp:557-578)
        slowedMover.prediction().receive(batch(slowed, MoveIntent.NONE.withSeq(4)));
        ESGameTestHelpers.tick(slowed);
        slowedMover.queueModifier(com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier.of(0.5f, -1f));
        assertTrue(
                helper,
                "a modifier the client does not have is corrected",
                slowedMover.prediction().correctionFor(slowedMover, slowed) != null);
        helper.succeed();
    }

    /**
     * ⭐ A client that starts predicting over — its mover switched off and on, a new copy on a new
     * player — numbers its requests from zero again, and the server runs them from there: the session
     * they arrive under says the old numbers are done with. Without it every request of the new
     * session at or below the old session's last was taken for one already run.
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
     * <b>The upstream message survives a round trip, blocks and all.</b>
     *
     * <p>The schema does the fields — {@code MoveIntentTest} proves that, including for a block this
     * package has never heard of. What {@link MoveBatch} adds on top is what is asserted here: the
     * sequence number lives <i>outside</i> the schema because it names the request rather than being
     * part of it, and the shape header is written once for the whole message rather than once per
     * move. Both are easy to get subtly wrong in a way that still decodes — a seq read after the
     * fields instead of before still produces numbers, just not these ones.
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
        // ⚠️ The three beside the position, because they are what says WHY two sides disagreed, and
        // a wire field nothing reads back is a field that can be silently dropped. Each is a
        // different width — a float, a string and a float — so a misordered read shows up here
        // rather than as a mysterious correction months later.
        assertEq(helper, "the facing it ended in", -42.25f, back.clientYaw(), 1e-6f);
        assertEq(helper, "the mode it was in", "es:falling", back.clientMode());
        assertEq(helper, "and how far into the montage carrying it", 0.375f, back.clientTrack(), 1e-6f);
        assertEq(helper, "and which modifiers were on it", -1234567, back.clientModifiers());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A stance the server was never configured for, arriving as a bit it decoded off the
     * wire.</b>
     *
     * <p>This is the far end of the demonstration the input refactor exists for, and it is the half
     * that cannot be faked: the script that decides to go prone runs on the <b>client</b> and nowhere
     * else, so a server that ends up with a crawling body did it from the request alone. Nothing here
     * is special-cased for prone — the character block's Prone field is a bit in its buttons like any
     * other, turned into a stance by {@code CharacterMoveBlock} and into a speed by {@code WalkingMode}.
     *
     * <p><b>Two bodies, one request apart.</b> A single body crawling proves nothing on its own: a
     * mover can be slow because the floor is wrong, because it never got going, or because the batch
     * was dropped. The plain one is the control, and it is fed the identical request with the bit
     * cleared.
     *
     * <p>The UI scenario asserts the same thing through a real keyboard and a real connection. This
     * one runs headless and deterministically, which is what makes it the version that fails on
     * somebody else's machine.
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
            // ⚠️ Through the codec, not handed over as an object. The claim is that the server
            // learns the stance from the message, and a request passed straight to the queue would
            // hold just as true if the bit never survived being written down.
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
     * ⚠️ <b>A message written against a shape this side does not share is dropped, not decoded.</b>
     *
     * <p>This is the guard the state side had to learn the hard way: a block registered on one end
     * and not the other shifts every field after it, and the decode produces perfectly plausible
     * numbers in the wrong slots. On this side the decoder is the <i>server</i>, which never runs a
     * producer, so it is the end most likely to be missing a block —
     * {@code MoveIntentBlocks.bootstrap()} is what stops that happening and this is what proves the
     * fallback is a refusal rather than a guess.
     *
     * <p>Dropping the whole message is safe: another follows next tick, and the server reusing the
     * last request it accepted is what a dropped packet already does.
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
     * The same, somewhere else on the floor — for the tests that need a control to compare against.
     *
     * <p>The floor {@code buildFloor} lays runs to x = 8, so two bodies four blocks apart both have
     * ground under them and neither is standing where the other will walk.
     */
    private static StudioEntity drivable(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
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
        // ⚠️ The state is mirrored from the mover rather than made up, so that this really is the
        // "we agree about everything" message its name says: a claim carrying a made-up mode is a
        // disagreement, and would read as one the moment anything looks at why a correction fired.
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
