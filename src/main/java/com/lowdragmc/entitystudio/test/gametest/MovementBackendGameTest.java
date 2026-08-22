package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.movement.StandaloneBackend;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The backend seam, and the property client prediction is built out of.
 *
 * <p>These run against a real entity in a real world on purpose. The solver's own replay test
 * ({@code MoveSolverTest.rollbackAndReplayReproducesTheSameState}) proves the pure function is
 * replayable, which was never in doubt; what is in doubt is everything around it — that a position
 * is restored as well as a state, that re-sampling the world from the replayed position gives the
 * same answer, and that {@code Entity.move}'s own bookkeeping does not get counted twice. None of
 * those exist without an entity.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementBackendGameTest {

    private MovementBackendGameTest() {
    }

    /**
     * Long enough for acceleration, a direction change and a jump; short enough to stay off the wall.
     *
     * <p>GameTest sizes its barrier box to the structure and {@code empty} is one block, so a mover
     * at walking pace reaches the invisible wall in about a second. The first version of these tests
     * ran twenty ticks: <b>both</b> runs walked into the barrier and stopped dead against it, which
     * makes "the replay ended in the same place" true no matter what the replay does. Every position
     * assertion here was passing for that reason. {@link #assertNeverHitTheWall} is what stops it
     * coming back silently.
     */
    private static final int WARMUP = 4;
    private static final int AFTER = 6;

    /**
     * Compares two world coordinates <b>as doubles</b>, narrowing only the difference.
     *
     * <p>GameTest runs at world coordinates in the millions, where one float step is a quarter of a
     * block. {@code assertEq((float) a, (float) b, 1e-6f)} is therefore not a tight comparison, it is
     * no comparison at all — and it was the other reason these tests were green. Subtract first.
     */
    private static void assertSamePlace(GameTestHelper helper, String label,
                                        double expected, double actual) {
        assertEq(helper, label + " (off by " + (actual - expected) + ")",
                0f, (float) (actual - expected), 1e-6f);
    }

    /**
     * The barrier makes every "they ended up together" assertion true for free, so prove it was
     * never touched.
     */
    private static void assertNeverHitTheWall(GameTestHelper helper, boolean hit) {
        assertTrue(helper, "it must not have run into the test barrier — everything else asserted "
                + "here is trivially true once two movers are both pressed against it", !hit);
    }

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /**
     * The intent for tick {@code i} of a run.
     *
     * <p>Deliberately not constant. A replay of "hold W for twenty ticks" reproduces itself even if
     * the recorded inputs are ignored entirely and the accumulator is re-read, because every tick
     * asks for the same thing — the first version of this test did exactly that and proved nothing.
     * Turning, stopping and jumping are what make replaying the <i>recorded</i> inputs necessary.
     */
    private static void driveTick(CharacterMovementComponent mover, int i) {
        if (i % 7 == 3) {
            mover.addInputVector(1f, 0f, 0f);       // turn
        } else if (i % 5 == 0) {
            mover.addInputVector(0f, 0f, 0f);       // coast
        } else {
            mover.addInputVector(0f, 0f, 1f);
        }
        mover.setIntentFlag(MoveFlags.JUMP, i == 4 || i == 11);
        mover.setIntentFlag(MoveFlags.SPRINT, i > 8);
    }

    /**
     * <b>The property everything else rests on.</b> Restore an old tick, replay the inputs since,
     * and land in exactly the same place in exactly the same state.
     *
     * <p>Exact, not approximate: divergence in a replay compounds, so a tolerance would hide the one
     * tick where it went wrong, which is the only tick that explains anything. The position is
     * allowed a double's worth of noise and nothing more.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void rollbackAndReplayLandsInTheSamePlace(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        double startX = entity.getX();
        double startZ = entity.getZ();
        boolean hitWall = false;
        for (int i = 0; i < WARMUP; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
            hitWall |= entity.horizontalCollision;
        }
        int mark = backend.latestTick();
        assertTrue(helper, "the ring recorded something to roll back to", mark >= 0);

        for (int i = WARMUP; i < WARMUP + AFTER; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
            hitWall |= entity.horizontalCollision;
        }

        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        MoveState expected = mover.state().copy();
        float walked = entity.walkDist;

        assertNeverHitTheWall(helper, hitWall);
        assertTrue(helper, "it actually went somewhere, otherwise this proves nothing",
                Math.abs(z - startZ) + Math.abs(x - startX) > 0.5);

        assertTrue(helper, "the tick was still in the ring", backend.replayFrom(mover, entity, mark));

        assertSamePlace(helper, "replayed to the same x", x, entity.getX());
        assertSamePlace(helper, "replayed to the same y", y, entity.getY());
        assertSamePlace(helper, "replayed to the same z", z, entity.getZ());
        assertTrue(helper, "and to the same movement state", mover.state().matches(expected));
        assertEq(helper, "and counted the same distance walked", walked, entity.walkDist, 1e-4f);
        helper.succeed();
    }

    /**
     * {@code Entity.move} counts how far it moved. A replay walks the same ground again.
     *
     * <p>Its own test because it is the representative of a whole family — {@code walkDist},
     * {@code moveDist}, {@code flyDist}, {@code fallDistance} are all accumulated by {@code move}
     * and all drive something visible (step sounds, view bob, fall damage). Double-counting them is
     * silent, gets worse with every correction, and would only ever be noticed as "the footsteps
     * sound wrong when the connection is bad".
     *
     * <p>Asserted against a run that was never rolled back, rather than against a constant: the
     * point is that a corrected mover ends up indistinguishable from an uncorrected one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void replayMustNotDoubleCountWhatMoveCounted(GameTestHelper helper) {
        StudioEntity plain = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity corrected = spawnMover(helper, new BlockPos(5, 2, 1));
        CharacterMovementComponent plainMover = plain.movement();
        CharacterMovementComponent correctedMover = corrected.movement();
        ReplayBackend backend = new ReplayBackend(64);
        correctedMover.setBackend(backend);

        boolean hitWall = false;
        for (int i = 0; i < WARMUP; i++) {
            driveTick(plainMover, i);
            driveTick(correctedMover, i);
            ESGameTestHelpers.tick(plain);
            ESGameTestHelpers.tick(corrected);
            hitWall |= plain.horizontalCollision || corrected.horizontalCollision;
        }
        int mark = backend.latestTick();
        for (int i = WARMUP; i < WARMUP + AFTER; i++) {
            driveTick(plainMover, i);
            driveTick(correctedMover, i);
            ESGameTestHelpers.tick(plain);
            ESGameTestHelpers.tick(corrected);
            hitWall |= plain.horizontalCollision || corrected.horizontalCollision;
        }

        assertNeverHitTheWall(helper, hitWall);
        assertTrue(helper, "walking registered at all, or this measures nothing",
                plain.walkDist > 0.2f);
        assertTrue(helper, "rolled back", backend.replayFrom(correctedMover, corrected, mark));

        assertEq(helper, "the corrected mover counted the same distance as the untouched one",
                plain.walkDist, corrected.walkDist, 1e-4f);
        assertEq(helper, "and the same move distance", plain.moveDist, corrected.moveDist, 1e-4f);
        helper.succeed();
    }

    /**
     * Swapping the driver must not change how the thing moves.
     *
     * <p>This is what makes the seam a seam. Two identical movers, identical inputs, different
     * backends: if {@link ReplayBackend} bookkeeping leaked into the simulation — an input consumed
     * twice, an env sampled at the wrong moment — they would drift apart, and every other test here
     * would still pass because they only ever compare a replay against itself.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBackendChangeDoesNotChangeHowItMoves(GameTestHelper helper) {
        StudioEntity standalone = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity replayed = spawnMover(helper, new BlockPos(5, 2, 1));
        CharacterMovementComponent a = standalone.movement();
        CharacterMovementComponent b = replayed.movement();

        assertEq(helper, "authoritative is the default", StandaloneBackend.INSTANCE.id(),
                a.backend().id());
        b.setBackend(new ReplayBackend(64));

        double aX = standalone.getX();
        double aZ = standalone.getZ();
        double bX = replayed.getX();
        double bZ = replayed.getZ();
        boolean hitWall = false;
        for (int i = 0; i < WARMUP + AFTER; i++) {
            driveTick(a, i);
            driveTick(b, i);
            ESGameTestHelpers.tick(standalone);
            ESGameTestHelpers.tick(replayed);
            hitWall |= standalone.horizontalCollision || replayed.horizontalCollision;
        }

        assertNeverHitTheWall(helper, hitWall);
        // spawned apart, so compare travel rather than absolute position — subtracting as doubles
        assertSamePlace(helper, "same distance north",
                standalone.getZ() - aZ, replayed.getZ() - bZ);
        assertSamePlace(helper, "same drift east",
                standalone.getX() - aX, replayed.getX() - bX);
        assertSamePlace(helper, "same height", standalone.getY(), replayed.getY());
        assertTrue(helper, "and the same movement state", a.state().matches(b.state()));
        helper.succeed();
    }

    /**
     * A correction is "at tick N you were <i>there</i>" — the mover moves, and keeps the inputs since.
     *
     * <p>The half a plain replay cannot show: {@link ReplayBackend#replayFrom} restores what the
     * mover itself recorded, so it reproduces its own history whether or not the restore does
     * anything useful. Handing in a different state and requiring the mover to end up somewhere else
     * — but still to have travelled the same way from there — is what proves the correction is
     * applied and the recorded inputs survive it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCorrectionMovesTheMoverAndKeepsTheInputsSince(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        boolean hitWall = false;
        for (int i = 0; i < WARMUP; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
            hitWall |= entity.horizontalCollision;
        }
        int mark = backend.latestTick();

        for (int i = WARMUP; i < WARMUP + AFTER; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
            hitWall |= entity.horizontalCollision;
        }
        assertNeverHitTheWall(helper, hitWall);
        double uncorrectedX = entity.getX();
        double uncorrectedY = entity.getY();
        double uncorrectedZ = entity.getZ();
        MoveState uncorrectedState = mover.state().copy();

        // A correction says "at the END of move `mark` you were here". The ring stores the state
        // BEFORE each move, so the state after `mark` is the one recorded for `mark + 1` — the same
        // instant under two names. Taking snapshotAt(mark) instead would be a correction for the end
        // of move mark-1, one tick of travel out, which is exactly the mistake correctAfter exists
        // to stop the production wiring making.
        MoveSnapshot afterMark = backend.snapshotAt(mark + 1);
        assertTrue(helper, "the state after that move is still in the ring", afterMark != null);

        // The server says: at the end of that move you were a block further back than you thought.
        // Backwards, because forwards is where the barrier is.
        final double shift = -1.0;
        entity.setPos(afterMark.x(), afterMark.y(), afterMark.z() + shift);
        mover.state().copyFrom(afterMark.state());
        MoveSnapshot correction = new MoveSnapshot();
        correction.capture(mover, entity);

        // Then put the mover back exactly where the uncorrected run left it.
        //
        // This line is the test. Without it the entity is still standing at the corrected position
        // when correctAfter is called, so the re-capture inside it picks the correction up for
        // free and the test passes with the correction being applied removed entirely — verified,
        // it did. Handing the correction in as data and requiring it to travel is the whole claim.
        entity.setPos(uncorrectedX, uncorrectedY, uncorrectedZ);
        mover.state().copyFrom(uncorrectedState);

        assertTrue(helper, "the correction applied",
                backend.correctAfter(mover, entity, mark, correction));

        assertSamePlace(helper, "it ends exactly that much off where it would have",
                uncorrectedZ + shift, entity.getZ());
        helper.succeed();
    }

    /**
     * <b>A correction the client already agrees with must move it nowhere at all.</b>
     *
     * <p>The sharpest statement of what "after move N" means, and the one that catches the mistake
     * the wiring actually made. Hand back the mover's own post-{@code mark} state, unaltered — what a
     * server that agreed with the prediction would send — and require the replay to reproduce the
     * position the client already had.
     *
     * <p>Off by one in either direction and it does not: replaying from {@code mark} inclusive
     * applies that move a second time and lands one tick of walking (~0.216 blocks) too far, which is
     * twelve times the tolerance that triggers a correction — so the server disagrees again, corrects
     * again, and a player on a perfect connection sees a permanent stutter while walking in a
     * straight line. Nothing throws, and every other assertion in this file still passes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCorrectionThatAgreesMovesNothing(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        boolean hitWall = false;
        for (int i = 0; i < WARMUP; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
            hitWall |= entity.horizontalCollision;
        }
        int mark = backend.latestTick();
        for (int i = WARMUP; i < WARMUP + AFTER; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
            hitWall |= entity.horizontalCollision;
        }
        assertNeverHitTheWall(helper, hitWall);

        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        MoveState expected = mover.state().copy();
        assertTrue(helper, "it has to have travelled, or agreeing is trivial",
                Math.abs(z - 1.5) + Math.abs(x - 1.5) > 0.5);

        // exactly what the mover itself computed for the end of `mark`
        MoveSnapshot agreeing = new MoveSnapshot();
        MoveSnapshot afterMark = backend.snapshotAt(mark + 1);
        assertTrue(helper, "the state after that move is still in the ring", afterMark != null);
        entity.setPos(afterMark.x(), afterMark.y(), afterMark.z());
        mover.state().copyFrom(afterMark.state());
        agreeing.capture(mover, entity);

        // put it back where the run left it, so the correction has to travel as data
        entity.setPos(x, y, z);
        mover.state().copyFrom(expected);

        assertTrue(helper, "the correction applied",
                backend.correctAfter(mover, entity, mark, agreeing));

        assertSamePlace(helper, "agreeing must move it nowhere (x)", x, entity.getX());
        assertSamePlace(helper, "agreeing must move it nowhere (y)", y, entity.getY());
        assertSamePlace(helper, "agreeing must move it nowhere (z)", z, entity.getZ());
        assertTrue(helper, "and leave it in the same state", mover.state().matches(expected));
        helper.succeed();
    }

    /**
     * A correction for the newest move has nothing to replay, and must not refuse for that reason.
     *
     * <p>The boundary the loop is easiest to get wrong at: there is no frame after {@code latestTick},
     * so the restore <i>is</i> the whole correction. Returning false here would drop the most recent
     * — and most relevant — correction a server can send.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCorrectionForTheNewestMoveIsJustARestore(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        for (int i = 0; i < WARMUP; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        int newest = backend.latestTick();

        MoveSnapshot correction = new MoveSnapshot();
        double target = entity.getZ() - 1.0;
        entity.setPos(entity.getX(), entity.getY(), target);
        correction.capture(mover, entity);
        entity.setPos(entity.getX(), entity.getY(), target + 1.0);

        assertTrue(helper, "a correction for the newest move must be accepted",
                backend.correctAfter(mover, entity, newest, correction));
        assertSamePlace(helper, "and lands exactly on it, with nothing replayed on top",
                target, entity.getZ());

        assertTrue(helper, "one older than anything held is refused",
                !backend.correctAfter(mover, entity, backend.earliestTick() - 2, correction));
        assertTrue(helper, "and so is one from the future",
                !backend.correctAfter(mover, entity, newest + 1, correction));
        helper.succeed();
    }

    /**
     * <b>A correction is announced once, not once per replayed tick.</b>
     *
     * <p>Everything that watched the simulation — a playhead, an effect, a cached blend — has to be
     * told that what it derived came from a history that was withdrawn. What it must not be told is
     * "step back" fifteen times: the count is the difference between "resynchronise" and "replay my
     * own state machine backwards", and only one of those is possible.
     *
     * <p>Who gets told is {@code MovementRollbackTest}'s job — it can build a mode table and a tree
     * to be told. What needs a real world is that the number is right after a real replay.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRollbackIsAnnouncedOncePerCorrection(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        for (int i = 0; i < WARMUP; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        int mark = backend.latestTick();
        for (int i = WARMUP; i < WARMUP + AFTER; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }

        assertEq(helper, "nothing has been corrected yet", 0, mover.rollbackEpoch());

        assertTrue(helper, "rolled back", backend.replayFrom(mover, entity, mark));
        assertEq(helper, "announced exactly once, not once per replayed tick",
                1, mover.rollbackEpoch());

        assertTrue(helper, "rolled back again", backend.replayFrom(mover, entity, mark));
        assertEq(helper, "and once more for the second correction", 2, mover.rollbackEpoch());
        helper.succeed();
    }

    /**
     * A refused correction announces nothing.
     *
     * <p>Otherwise every watcher resynchronises for a rollback that did not happen, which is worse
     * than the stale correction being dropped — and it is exactly what a "bump the epoch, then look
     * for the tick" ordering would do.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRefusedCorrectionAnnouncesNothing(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(8);
        mover.setBackend(backend);

        for (int i = 0; i < 30; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "a tick that aged out is refused", !backend.replayFrom(mover, entity, 3));
        assertEq(helper, "and nothing was announced", 0, mover.rollbackEpoch());

        assertTrue(helper, "one still in the ring is accepted", backend.replayFrom(mover, entity, 25));
        assertEq(helper, "which is announced", 1, mover.rollbackEpoch());
        helper.succeed();
    }

    /**
     * <b>The announcement arrives after the restore and before the replay.</b>
     *
     * <p>Documented as deliberate, so it had better be true. Told earlier, a watcher is looking at
     * the state that is about to be thrown away; told later, it spent the replay reacting to ticks
     * that were — from where it sits — a correction still in progress.
     *
     * <p>Pinned by having the mode record the velocity it is shown and comparing it against the
     * snapshot's, which differs from both the pre-rollback and the post-replay velocity. Driven by a
     * hand-built mover rather than one on a prefab, because the table has to contain a mode that
     * reports back, and a mode table is built by a mover subclass rather than chosen per instance.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAnnouncementLandsBetweenTheRestoreAndTheReplay(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        RecordingMover mover = new RecordingMover();
        mover.setTarget(new EntityMovementTarget(entity));
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        for (int i = 0; i < WARMUP; i++) {
            mover.addInputVector(0f, 0f, 1f);
            mover.tickMovement();
        }
        int mark = backend.latestTick();
        float atMark = backend.snapshotAt(mark).state().velocity.z;

        // then let go. Holding W throughout would have both moments sitting at maxWalkSpeed —
        // acceleration saturates in two ticks — and the comparison below would be of a number
        // against itself. The guard caught exactly that in the first version of this test.
        for (int i = 0; i < AFTER; i++) {
            mover.tickMovement();
        }
        float beforeRollback = mover.state().velocity.z;
        assertTrue(helper, "the two moments must differ or this proves nothing, both "
                + atMark, Math.abs(beforeRollback - atMark) > 0.01f);

        assertTrue(helper, "rolled back", backend.replayFrom(mover, entity, mark));

        assertEq(helper, "the mode was shown the restored state, not the one being discarded",
                atMark, mover.mode.sawVelocityZ, 1e-6f);
        assertTrue(helper, "and not the replayed one either, which is "
                        + mover.state().velocity.z,
                Math.abs(mover.mode.sawVelocityZ - mover.state().velocity.z) > 0.01f);
        helper.succeed();
    }

    /** A mover whose single mode reports what it was shown when told of a rollback. */
    private static final class RecordingMover extends MovementComponent {
        final RecordingMode mode = new RecordingMode();

        @Override
        public String type() {
            return "test_recording_mover";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(mode).starting(RecordingMode.ID);
        }
    }

    /** Walking, plus a note of the state it was handed on rollback. */
    private static final class RecordingMode extends WalkingMode {
        static final String ID = MovementModes.WALKING;
        float sawVelocityZ = Float.NaN;

        @Override
        public void onSimulationRollback(MoveState state) {
            sawVelocityZ = state.velocity.z;
        }
    }

    /**
     * The history is a ring, and a correction older than it is refused rather than misapplied.
     *
     * <p>Refused and <b>inert</b>: returning false while having already restored something would be
     * the worst of both, and is exactly what a naive "restore then look for the tick" ordering does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void historyIsBoundedAndStaleCorrectionsAreRefused(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(8);
        mover.setBackend(backend);

        for (int i = 0; i < 30; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }

        assertEq(helper, "the ring never grew past its size", 8, backend.recorded());
        assertEq(helper, "and holds the most recent ticks", 29, backend.latestTick());
        assertEq(helper, "oldest still correctable", 22, backend.earliestTick());

        double x = entity.getX();
        double z = entity.getZ();
        assertTrue(helper, "a tick that aged out is refused", !backend.replayFrom(mover, entity, 3));
        assertEq(helper, "and nothing moved", (float) x, (float) entity.getX(), 1e-9f);
        assertEq(helper, "and nothing moved", (float) z, (float) entity.getZ(), 1e-9f);
        assertTrue(helper, "a tick still in the ring is accepted",
                backend.replayFrom(mover, entity, 22));
        helper.succeed();
    }

    /**
     * <b>A rollback puts the facing back, on the entity as well as in the state.</b>
     *
     * <p>The facing lives in {@link MoveState}, so restoring the state restores it — but the entity
     * carries its own copy of the same number and the world draws that one. A replay resumed from
     * the right position facing the wrong way turns back toward its target from an angle the
     * original run never passed through, so it takes a different path there and every tick after it
     * disagrees. Nothing throws; the two ends simply arrive somewhere else.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRollbackPutsTheFacingBackOnBothCopies(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();

        entity.setYRot(40f);
        mover.state().yaw = 40f;
        MoveSnapshot snapshot = new MoveSnapshot();
        snapshot.capture(mover, entity);

        entity.setYRot(-130f);
        mover.state().yaw = -130f;

        snapshot.restore(mover, entity);
        assertEq(helper, "the simulation's facing came back", 40f, mover.state().yaw, 1e-4f);
        assertEq(helper, "and so did the one the world draws", 40f, entity.getYRot(), 1e-4f);
        helper.succeed();
    }

    /**
     * <b>An autonomous copy is not ticked by the tree; its input source owns its clock.</b>
     *
     * <p>The rule {@code MovementComponent.ticksItself} states. It matters because the order of
     * "read the keys" and "simulate them" is part of the answer, and the tree pump runs inside
     * {@code level.tickEntities()} where the order two entities tick in is whatever the iteration
     * produced — so an autonomous mover run from there would consume this tick's input or last
     * tick's depending on where the player sat in a list.
     *
     * <p><b>This was true by accident and is now true on purpose.</b> Nothing skipped an autonomous
     * mover: what stopped it simulating twice was that {@code ESPossession.driveTick} was reaching it
     * on the client and claiming the tick, because that table is static and single-player runs both
     * sides in one JVM. Measured at 119 client claims against 119 server ones. Remove the branch this
     * test guards and the client simulates every driven tick twice — once from the tree, once from
     * {@code PossessionClient.predictAndSend} — which reads as prediction running away from the
     * server rather than as a double tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAutonomousMoverIsNotTickedByItsTree(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);
        mover.setBackend(new ReplayBackend());

        // pushed hard, so "it did not move" cannot be confused with "there was nothing to do"
        for (int i = 0; i < 10; i++) {
            mover.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the tree left it alone", 0f, mover.horizontalSpeed(), 1e-4f);

        // and the same mover, ticked by the thing that owns its clock, does move — otherwise this
        // test would pass just as well against a mover that is broken
        for (int i = 0; i < 10; i++) {
            mover.addInputVector(0f, 0f, 1f);
            mover.tickMovement();
        }
        assertTrue(helper, "but its own driver still moves it, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() > 1f);
        helper.succeed();
    }
}
