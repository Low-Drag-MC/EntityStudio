package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.ModeChangeRecord;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.*;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Scheduled effects on real bodies — Unreal's {@code ScheduleInstantMovementEffect}: that a
 * replay runs one again on the frame it ran on, that one arriving too late is put on its frame by a
 * replay and ends where an on-time one would, that a predicting owner's own schedule and effect are
 * its own and kept with its frames, and that a server running a client's requests counts frames the
 * way that client does — which is what lets the two agree on "frame N" at all.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScheduledMovementGameTest {

    private ScheduledMovementGameTest() {}

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /**
     * A hop along +z. Airborne, so it keeps travelling for several frames and where the body is a
     * few frames later says which frame it started on — a shove along the ground is braked to a halt
     * within a frame and ends in the same place whenever it came.
     */
    private static ApplyVelocityEffect shove() {
        return ApplyVelocityEffect.of(0f, 5f, 3f).forcing(MovementModes.FALLING);
    }

    /**
     * A replay runs a scheduled effect again, on the frame it ran on. Unreal's queue loses
     * it: the entry is removed when it runs, and a rollback to before that frame restores a state
     * without its consequences. Here the replayed run has to end exactly where the first one did.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplayRunsAScheduledEffectAgain(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        mover.setEventSchedulingMinDelay(0.15f); // three frames

        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        int mark = backend.latestTick();
        double startZ = entity.getZ();
        assertTrue(helper, "scheduled", mover.scheduleInstantEffect(shove()));
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double z = entity.getZ();
        MoveState expected = mover.state().copy();
        assertTrue(helper, "the shove happened: moved " + (z - startZ), z - startZ > 0.1);

        assertTrue(helper, "replayed", backend.replayFrom(mover, entity, mark + 1));

        assertEq(
                helper,
                "the replay ended where the run did (off by " + (entity.getZ() - z) + ")",
                0f,
                (float) (entity.getZ() - z),
                1e-6f);
        assertTrue(helper, "in the same state", mover.state().matches(expected));
        helper.succeed();
    }

    /**
     * What was still to come goes with the mover as it is switched off, asked for a later frame or for the next: its
     * frames are not run, and on again they are others.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatWasToComeGoesWithTheMoverSwitchedOff(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setBackend(new ReplayBackend(64)); // which numbers the frames it runs, however fast they come
        mover.setEventSchedulingMinDelay(0.15f); // three frames
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double startZ = entity.getZ();
        assertTrue(helper, "scheduled", mover.scheduleInstantEffect(shove()));
        mover.receiveScheduled(100L, 6, shove());
        assertTrue(helper, "and queued", mover.queueInstantEffect(shove()));

        mover.setEnabled(false);
        mover.setEnabled(true);
        for (int i = 0; i < 12; i++) {
            ESGameTestHelpers.tick(entity);
        }

        double moved = Math.abs(entity.getZ() - startZ);
        assertTrue(helper, "nobody shoved it (" + moved + ")", moved < 0.05);
        assertTrue(helper, "and one scheduled now comes", mover.scheduleInstantEffect(shove()));
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "the shove happened", entity.getZ() - startZ > 0.1);
        helper.succeed();
    }

    /**
     * One that arrives for a frame already run is put on that frame by a replay, and ends where one that arrived in
     * time would have. What an owner does when a server's scheduled effect reaches it late: no correction, and no
     * effect applied a few frames late either.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLateArrivalEndsWhereAnOnTimeOneWould(GameTestHelper helper) {
        StudioEntity onTime = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity late = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 2, 1));
        MoverPrefabs.give(late);
        CharacterMovementComponent onTimeMover = onTime.movement();
        CharacterMovementComponent lateMover = late.movement();
        onTimeMover.assumeRole(MovementRole.AUTONOMOUS);
        lateMover.assumeRole(MovementRole.AUTONOMOUS);
        // settle both on the floor, frame for frame
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(onTime);
            ESGameTestHelpers.tick(late);
        }
        double onTimeStart = onTime.getZ();
        double lateStart = late.getZ();

        // frames 0..3 have run; the shove is for frame 5
        onTimeMover.receiveScheduled(-100L, 5, shove());
        for (int i = 0; i < 4; i++) { // frames 4..7
            ESGameTestHelpers.tick(onTime);
            ESGameTestHelpers.tick(late);
        }
        // and the late one hears of it now, with frame 5 two frames behind it
        lateMover.receiveScheduled(-100L, 5, shove());
        ESGameTestHelpers.tick(onTime); // frame 8
        ESGameTestHelpers.tick(late); // replays 5..7, then frame 8

        double onTimeMoved = onTime.getZ() - onTimeStart;
        double lateMoved = late.getZ() - lateStart;
        assertTrue(helper, "the shove happened: moved " + onTimeMoved, onTimeMoved > 0.1);
        assertEq(
                helper,
                "the late one ended where the on-time one did (off by " + (lateMoved - onTimeMoved) + ")",
                0f,
                (float) (lateMoved - onTimeMoved),
                1e-6f);
        assertEq(helper, "by a replay", 1, lateMover.scheduledReplays());
        assertEq(helper, "which the one in time never needed", 0, onTimeMover.scheduledReplays());
        helper.succeed();
    }

    /**
     * A predicting owner's schedule is its own, counted in its own frames — the last one it
     * ran plus the delay, which is the number a server running its requests gives the same frame.
     * Nothing about it is sent: the server runs what its own code schedules.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictingOwnersScheduleCountsItsOwnFrames(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        mover.setEventSchedulingMinDelay(0.15f); // three frames
        ESGameTestHelpers.tick(entity); // frame 0
        ESGameTestHelpers.tick(entity); // frame 1

        double x = entity.getX();
        assertTrue(
                helper,
                "scheduled",
                mover.scheduleInstantEffect(TeleportEffect.to(x + 1.0, entity.getY(), entity.getZ())));
        ESGameTestHelpers.tick(entity); // frame 2
        ESGameTestHelpers.tick(entity); // frame 3
        assertTrue(helper, "not yet", Math.abs(entity.getX() - x) < 0.5);
        ESGameTestHelpers.tick(entity); // frame 4
        assertEq(helper, "on frame 1 + 3", 1f, (float) (entity.getX() - x), 1e-3f);
        helper.succeed();
    }

    /**
     * A predicting owner's own effect runs again when a replay goes back over its frame —
     * it is on the input of that frame ({@code MoveInput.localEffects}), which is what
     * {@link ReplayBackend} records and replays, so a correction that reaches back past it does not
     * lose it. Never on the request, which is the other half: the server runs its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictingOwnersOwnEffectRunsAgainOnAReplay(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        int mark = backend.latestTick();
        double startZ = entity.getZ();
        assertTrue(helper, "queued", mover.queueInstantEffect(shove()));
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double z = entity.getZ();
        MoveState expected = mover.state().copy();
        assertTrue(helper, "the shove happened: moved " + (z - startZ), z - startZ > 0.1);
        // and once: an input that kept last frame's effects would hop the body on every frame after
        assertTrue(
                helper,
                "once, and the body has landed and stopped: " + mover.state().modeId + " at "
                        + mover.state().velocity.z,
                MovementModes.WALKING.equals(mover.state().modeId) && Math.abs(mover.state().velocity.z) < 0.05f);

        assertTrue(helper, "replayed", backend.replayFrom(mover, entity, mark + 1));

        assertEq(
                helper,
                "the replay ended where the run did (off by " + (entity.getZ() - z) + ")",
                0f,
                (float) (entity.getZ() - z),
                1e-6f);
        assertTrue(helper, "in the same state", mover.state().matches(expected));
        helper.succeed();
    }

    /**
     * {@code setVelocity} from Java is predicted like any instant effect: on a predicting owner it rides the input of
     * the frame it ran on, so a replay reaching back past it runs it again. Written into the state, as it was, a replay
     * from before it ended somewhere else — a correction pulling the body back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVelocitySetFromJavaRunsAgainOnAReplay(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity control = spawnMover(helper, new BlockPos(3, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        predictingOwner(control);
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
            ESGameTestHelpers.tick(control);
        }
        int mark = backend.latestTick();
        double startZ = entity.getZ();
        double controlStartZ = control.getZ();
        mover.setVelocity(0f, 0f, 9f);
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
            ESGameTestHelpers.tick(control);
        }
        double z = entity.getZ();
        MoveState expected = mover.state().copy();
        double extra = (z - startZ) - (control.getZ() - controlStartZ);
        assertTrue(helper, "the velocity carried it further than walking alone: " + extra, extra > 0.05);

        assertTrue(helper, "replayed", backend.replayFrom(mover, entity, mark + 1));

        assertEq(
                helper,
                "the replay ended where the run did (off by " + (entity.getZ() - z) + ")",
                0f,
                (float) (entity.getZ() - z),
                1e-6f);
        assertTrue(helper, "in the same state", mover.state().matches(expected));
        helper.succeed();
    }

    /**
     * What a prediction queued for a frame it will not run is dropped with it — a copy that
     * stops predicting before its next frame does not carry the old prediction's effect into the new
     * role's first tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectQueuedForAPredictionThatEndedIsDropped(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double startZ = entity.getZ();
        assertTrue(helper, "queued", mover.queueInstantEffect(shove()));
        mover.assumeRole(MovementRole.AUTHORITY);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "never shoved", 0f, (float) (entity.getZ() - startZ), 1e-3f);
        helper.succeed();
    }

    /**
     * And what a server told a prediction about goes with it: kept, it ran in the next session at a
     * frame that meant something else there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatAServerScheduledForAPredictionThatEndedIsDropped(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double startZ = entity.getZ();
        mover.receiveScheduled(-100L, 6, shove()); // for a frame this session has not reached
        ESGameTestHelpers.tick(entity); // frame 4: in the queue now, waiting for 6
        mover.receiveScheduled(-101L, 7, shove()); // and one still on its way in
        mover.assumeRole(MovementRole.AUTHORITY);
        mover.assumeRole(MovementRole.AUTONOMOUS); // a new session, numbered from 0 again
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "never shoved", 0f, (float) (entity.getZ() - startZ), 1e-3f);
        helper.succeed();
    }

    /**
     * Two arriving late, one after the other, both stay where they belong. The second's replay starts from what its
     * frame started from as the first's replay changed it; starting from before the first replay once undid the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSecondLateArrivalKeepsTheFirst(GameTestHelper helper) {
        StudioEntity onTime = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity late = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 2, 1));
        MoverPrefabs.give(late);
        CharacterMovementComponent onTimeMover = onTime.movement();
        CharacterMovementComponent lateMover = late.movement();
        onTimeMover.assumeRole(MovementRole.AUTONOMOUS);
        lateMover.assumeRole(MovementRole.AUTONOMOUS);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(onTime);
            ESGameTestHelpers.tick(late);
        }
        double onTimeStart = onTime.getZ();
        double lateStart = late.getZ();

        // a shove for frame 5 and another for frame 7, which overrides its velocity: losing the
        // first loses the ground it covered on frames 5 and 6
        onTimeMover.receiveScheduled(-100L, 5, shove());
        onTimeMover.receiveScheduled(-101L, 7, shove());
        for (int i = 0; i < 5; i++) { // frames 4..8
            ESGameTestHelpers.tick(onTime);
            ESGameTestHelpers.tick(late);
        }
        lateMover.receiveScheduled(-100L, 5, shove());
        ESGameTestHelpers.tick(onTime); // frame 9
        ESGameTestHelpers.tick(late); // replays 5..8, then frame 9
        lateMover.receiveScheduled(-101L, 7, shove());
        ESGameTestHelpers.tick(onTime); // frame 10
        ESGameTestHelpers.tick(late); // replays 7..9, then frame 10

        double onTimeMoved = onTime.getZ() - onTimeStart;
        double lateMoved = late.getZ() - lateStart;
        assertTrue(helper, "the shoves happened: moved " + onTimeMoved, onTimeMoved > 0.1);
        assertEq(helper, "by two replays", 2, lateMover.scheduledReplays());
        assertEq(
                helper,
                "and the late one ended where the on-time one did (off by " + (lateMoved - onTimeMoved) + ")",
                0f,
                (float) (lateMoved - onTimeMoved),
                1e-6f);
        helper.succeed();
    }

    /**
     * One arriving late together with a correction that covers its frame runs once. The server's state for the end of
     * that frame already has whatever the server ran by then — here nothing, so the shove must not happen at all. The
     * correction's replay once ran it on the first frame after: a lag spike delivering both applied a knockback twice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLateArrivalACorrectionCoversRunsOnce(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        for (int i = 0; i < 7; i++) { // frames 0..6
            ESGameTestHelpers.tick(entity);
        }
        double startZ = entity.getZ();
        // the server's word for the end of frame 6, and a shove for frame 5 that it names — with this copy half a block
        // from it, so the word is taken rather than found agreeing
        mover.receiveCorrection(MoveCorrection.of(6, mover));
        mover.receiveScheduled(-100L, 5, shove());
        entity.setPos(entity.getX(), entity.getY(), startZ + 0.5);
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the correction was taken", 1, mover.correctionsApplied());
        assertEq(helper, "and the shove it covers never ran on top of it", 0f, (float) (entity.getZ() - startZ), 1e-3f);
        helper.succeed();
    }

    /**
     * A correction for a frame this copy already ended where the server did is not taken — Unreal's
     * client-side {@code ShouldReconcile}. The boss fight's shape (doc 54 §14): a shove lands late and is replayed into
     * place, and the server's word for a frame after it — judged from a claim sent before the replay — names where this
     * copy already ended that frame. Taken, it rolled the body back and forward to the same place and counted as a
     * correction.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCorrectionForWhereThisCopyAlreadyEndedIsNotTaken(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        for (int i = 0; i < 9; i++) { // frames 0..8
            ESGameTestHelpers.tick(entity);
        }
        mover.receiveScheduled(-100L, 6, shove());
        ESGameTestHelpers.tick(entity); // replays 6..8, then frame 9 — in the air since frame 6
        // what the server, which ran the shove on time, says of frame 9
        var word = MoveCorrection.of(9, mover);
        double at9 = entity.getZ();
        ESGameTestHelpers.tick(entity); // frames 10, 11
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "still travelling, so frame 9 is not where it is now (" + (entity.getZ() - at9) + ")",
                Math.abs(entity.getZ() - at9) > 0.05);

        mover.receiveCorrection(word);
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the shove was replayed into place", 1, mover.scheduledReplays());
        assertEq(helper, "and the word for frame 9 found it already there", 0, mover.correctionsApplied());

        // the same state named for frame 8, which this copy ended a step short of it
        mover.receiveCorrection(new MoveCorrection(8, word.state()));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "one that disagrees is still taken", 1, mover.correctionsApplied());
        helper.succeed();
    }

    /**
     * The server putting the body somewhere ({@code MoveCorrection.teleport}) is run on from as a correction is, but it
     * is not one: taken where this copy already is (what changed may be only that the body stopped), and not counted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTeleportIsTakenButNotCountedAsACorrection(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = predictingOwner(entity);
        for (int i = 0; i < 9; i++) { // frames 0..8
            ESGameTestHelpers.tick(entity);
        }
        var word = MoveCorrection.of(8, mover);
        ESGameTestHelpers.tick(entity); // frame 9
        int teleports = mover.teleports();

        mover.receiveCorrection(new MoveCorrection(8, word.state(), true));
        ESGameTestHelpers.tick(entity);

        assertEq(helper, "taken, though this copy agreed", teleports + 1, mover.teleports());
        assertEq(helper, "and not counted as a correction", 0, mover.correctionsApplied());
        helper.succeed();
    }

    /**
     * A copy predicting its own body: something producing input — at a speed of nothing — is what
     * makes it one, and the role is the rest.
     */
    private static CharacterMovementComponent predictingOwner(StudioEntity entity) {
        CharacterMovementComponent mover = entity.movement();
        mover.owner().addComponent(new WalkForwardComponent());
        mover.assumeRole(MovementRole.AUTONOMOUS);
        return mover;
    }

    /**
     * What is scheduled for a client's request waits for that request through a silence. A
     * server running a body whose driver has gone quiet runs it as the last request again, so
     * nothing it had scheduled for the client's later frames runs early — at a frame the client
     * will number differently when it comes back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScheduleWaitsThroughTheDriversSilence(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setEventSchedulingMinDelay(0.15f); // three requests
        for (int seq = 1; seq <= 3; seq++) {
            mover.prediction().receive(request(seq, entity));
            ESGameTestHelpers.tick(entity);
        }
        double x = entity.getX();
        mover.scheduleInstantEffect(TeleportEffect.to(x + 1.0, entity.getY(), entity.getZ()));

        // a game clock far from the requests' numbers, or "numbered by the game clock" and "numbered as the last
        // request" are the same few small numbers (a hand-ticked GameTest entity's clock does not run on its own)
        entity.tickCount = 1000;
        for (int i = 0; i < 15; i++) { // quiet, and past the timeout that runs the body without it
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "the server ran the body through the silence",
                mover.peekPrediction().isStopped());
        assertTrue(helper, "and the teleport waited", Math.abs(entity.getX() - x) < 0.5);

        for (int seq = 4; seq <= 6; seq++) {
            mover.prediction().receive(request(seq, entity));
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "for request 6", 1f, (float) (entity.getX() - x), 1e-3f);
        helper.succeed();
    }

    /**
     * What ran on the last request before a silence runs once, not once a tick. Through the silence the server runs the
     * body as that request again — the same frame number tick after tick, not a replay — and an entry that ran on it
     * once took each of those ticks for a replay of its frame: an upward shove relaunched the body twenty times a
     * second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatRanOnTheLastRequestRunsOnceThroughASilence(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setEventSchedulingMinDelay(0.05f); // the next request
        for (int seq = 1; seq <= 3; seq++) {
            mover.prediction().receive(request(seq, entity));
            ESGameTestHelpers.tick(entity);
        }
        double floor = entity.getY();
        mover.scheduleInstantEffect(
                ApplyVelocityEffect.of(0f, 6f, 0f).additive(true).forcing(MovementModes.FALLING));
        entity.tickCount = 1000; // see aScheduleWaitsThroughTheDriversSilence
        mover.prediction().receive(request(4, entity));
        ESGameTestHelpers.tick(entity); // the shove, on request 4
        double launched = entity.getY() - floor;

        double highest = entity.getY();
        for (int i = 0; i < 40; i++) { // quiet, and well past the timeout
            ESGameTestHelpers.tick(entity);
            highest = Math.max(highest, entity.getY());
        }
        assertTrue(
                helper,
                "the server ran the body through the silence",
                mover.peekPrediction().isStopped());
        assertTrue(helper, "the shove ran on its request: rose " + launched, launched > 0.1);
        assertTrue(
                helper,
                "and never again: " + (highest - floor) + " above the floor at the most",
                highest - floor < 1.0);
        helper.succeed();
    }

    /**
     * Scheduled before a client's first request, it keeps the wait it had left — counted in
     * game ticks until then, and in the client's requests from then on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScheduleOutlastsTheSwitchToTheClientsNumbering(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setEventSchedulingMinDelay(0.15f); // three frames
        // a game clock far from the requests' numbers — see aScheduleWaitsThroughTheDriversSilence
        entity.tickCount = 1000;
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);
        double x = entity.getX();
        mover.scheduleInstantEffect(TeleportEffect.to(x + 1.0, entity.getY(), entity.getZ()));

        for (int seq = 1; seq <= 2; seq++) {
            mover.prediction().receive(request(seq, entity));
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "not yet", Math.abs(entity.getX() - x) < 0.5);
        mover.prediction().receive(request(3, entity));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "on the third frame, as it was going to be", 1f, (float) (entity.getX() - x), 1e-3f);
        helper.succeed();
    }

    /** A request whose number is {@code seq}, asking for nothing. */
    private static MoveBatch request(int seq, StudioEntity entity) {
        MoveState state = entity.movement().state();
        return new MoveBatch(
                1,
                List.of(new MoveIntent(seq)),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                0f,
                state.modeId,
                MoveBatch.NO_TRACK,
                MoveBatch.modifiersOf(state));
    }

    /**
     * A server running a client's request numbers the frame as the client did — the
     * request's own number, not the server's tick count. Without it "frame N" means two different
     * ticks on the two ends and nothing scheduled for it could land on the same one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientsRequestIsNumberedAsTheClientNumberedIt(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ESGameTestHelpers.tick(entity); // a frame numbered by the game's clock first

        mover.prediction().receive(request(4200, entity));
        mover.queueNextMode(mover.state().modeId, true); // a re-entry: recorded whatever mode it is in
        ESGameTestHelpers.tick(entity);

        ModeChangeRecord record =
                mover.rollbackBlackboard().tryGet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
        assertTrue(helper, "the change was recorded", record != null);
        assertEq(helper, "on the request's number", 4200, record.tick());
        helper.succeed();
    }

    /**
     * What a server schedules for a body a client drives is counted in that client's requests — the delay after the
     * last one run — so it runs when the request with that number does, on the server as on the client it is sent to.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerSchedulesInTheClientsNumbering(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setEventSchedulingMinDelay(0.15f); // three requests
        for (int seq = 1; seq <= 3; seq++) {
            mover.prediction().receive(request(seq, entity));
            ESGameTestHelpers.tick(entity);
        }

        double x = entity.getX();
        assertTrue(
                helper,
                "scheduled",
                mover.scheduleInstantEffect(TeleportEffect.to(x + 1.0, entity.getY(), entity.getZ())));
        for (int seq = 4; seq <= 5; seq++) {
            mover.prediction().receive(request(seq, entity));
            ESGameTestHelpers.tick(entity);
            assertTrue(helper, "not on request " + seq, Math.abs(entity.getX() - x) < 0.5);
        }
        mover.prediction().receive(request(6, entity));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "on request 3 + 3", 1f, (float) (entity.getX() - x), 1e-3f);
        helper.succeed();
    }
}
