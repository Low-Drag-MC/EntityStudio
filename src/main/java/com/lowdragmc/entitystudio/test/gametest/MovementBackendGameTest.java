package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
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

    private MovementBackendGameTest() {}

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
    private static void assertSamePlace(GameTestHelper helper, String label, double expected, double actual) {
        assertEq(helper, label + " (off by " + (actual - expected) + ")", 0f, (float) (actual - expected), 1e-6f);
    }

    /**
     * The barrier makes every "they ended up together" assertion true for free, so prove it was
     * never touched.
     */
    private static void assertNeverHitTheWall(GameTestHelper helper, boolean hit) {
        assertTrue(
                helper,
                "it must not have run into the test barrier — everything else asserted "
                        + "here is trivially true once two movers are both pressed against it",
                !hit);
    }

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        // ⚠️ And the barrier box off the floor, at the height the bodies walk. The two movers start a
        // step from it, the drive turns east the tick before it jumps, and the air mode's control —
        // which a jump's take-off tick is under — barely brakes that drift: placed on the wrong side
        // of the box, one of them ended the tick against the barrier, which the assertion below
        // refuses and rightly. What these tests compare is two movers, not the wall.
        for (int x = -1; x <= 8; x++) {
            for (int z = -1; z <= 7; z++) {
                for (int y = 2; y <= 4; y++) {
                    BlockPos cell = new BlockPos(x, y, z);
                    if (helper.getBlockState(cell).is(net.minecraft.world.level.block.Blocks.BARRIER)) {
                        helper.setBlock(cell, net.minecraft.world.level.block.Blocks.AIR);
                    }
                }
            }
        }
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /**
     * ⭐ <b>The floor check asks the world and moves nothing</b> — Unreal's {@code FindFloor}, which
     * walking puts a body back on its floor with. Standing, the floor is right there; lifted a little,
     * it is that far down; lifted past the reach, there is none.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFloorCheckFindsTheFloorWithoutMovingTheBody(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        EntityMovementTarget target = new EntityMovementTarget(entity);
        double standing = entity.getY();
        assertEq(helper, "standing, the floor is under its feet", 0f, target.floorBelow(0.4f), 1e-3f);

        entity.setPos(entity.getX(), standing + 0.25, entity.getZ());
        assertEq(helper, "a quarter of a block up, it is that far down", 0.25f, target.floorBelow(0.4f), 1e-3f);
        assertEq(helper, "and asking did not move the body", standing + 0.25, entity.getY(), 1e-9);

        entity.setPos(entity.getX(), standing + 0.6, entity.getZ());
        assertTrue(helper, "out of reach, there is none", target.floorBelow(0.4f) == Float.POSITIVE_INFINITY);
        entity.discard();
        helper.succeed();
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
            mover.addInputVector(1f, 0f, 0f); // turn
        } else if (i % 5 == 0) {
            mover.addInputVector(0f, 0f, 0f); // coast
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
        assertTrue(
                helper,
                "it actually went somewhere, otherwise this proves nothing",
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
     * <b>⚠️ A shove in flight survives a rollback. This is what layered moves exist for.</b>
     *
     * <p>The predecessor was {@code addImpulse(x, y, z)}, two lines that added straight to
     * {@code MoveState.velocity}. A replayed tick is reproduced from three things — the snapshot it
     * started from, the recorded {@code MoveInput}, and the world it re-samples — and a velocity
     * written in from the side is in <b>none</b> of them. So the first correction after any shove
     * replayed the tick without it and the shove had never happened, with nothing thrown and nothing
     * logged. A layered move lives in the state, so the snapshot holds it, <i>partly elapsed</i>, and
     * the replay carries on from there.
     *
     * <p>⚠️ <b>The mark is taken while the shove is mid-flight, and it has to be.</b> The first draft
     * of this test marked <i>before</i> queueing the shove and asserted the replay reproduced it —
     * which failed, correctly: a snapshot from before a shove does not contain that shove, and a
     * rollback to that point is <i>supposed</i> to undo it (that is the next test). What this one
     * pins is the other half: a correction naming a tick during the shove must not lose the rest of
     * it, and must resume from the right {@code elapsed} rather than restarting or finishing early.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayeredMoveSurvivesARollback(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        for (int i = 0; i < 4; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }

        // long enough to still be running at the mark and for a while after it, so the replay has to
        // reproduce the shove's PROGRESS and not merely its existence
        mover.queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.push(
                new org.joml.Vector3f(0f, 0f, 8f),
                0.5f,
                com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.OVERRIDE_VELOCITY));

        for (int i = 4; i < 7; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        int mark = backend.latestTick();
        assertEq(
                helper,
                "the shove is still running at the mark",
                1,
                mover.state().layered.size());
        double zAtMark = entity.getZ();

        for (int i = 7; i < 12; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        double z = entity.getZ();
        MoveState expected = mover.state().copy();
        assertTrue(helper, "it kept moving after the mark, or this proves nothing", Math.abs(z - zAtMark) > 0.2);

        assertTrue(helper, "the tick was still in the ring", backend.replayFrom(mover, entity, mark));

        assertSamePlace(helper, "the replay reproduced the rest of the shove", z, entity.getZ());
        assertTrue(helper, "and the whole state with it", mover.state().matches(expected));
        helper.succeed();
    }

    /**
     * The group is part of the snapshot, so a rollback can also <b>undo</b> a shove that the server
     * never agreed to.
     *
     * <p>The mirror of the test above and the half that a naive "snapshot the moves" implementation
     * gets wrong: restoring has to remove moves queued after the mark, not merely re-add ones that
     * were there before it. A group that only ever grew would leave a predicting client running a
     * knockback the server had rejected, for ever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRollbackRemovesAShoveTheServerNeverMade(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        for (int i = 0; i < 4; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        int mark = backend.latestTick();

        mover.queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.push(
                new org.joml.Vector3f(0f, 0f, 8f),
                5f,
                com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.OVERRIDE_VELOCITY));
        driveTick(mover, 4);
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the shove is running", 1, mover.state().layered.size());

        // the authoritative state as of the mark: no shove, because the server never made one
        MoveSnapshot authoritative = backend.snapshotAt(mark);
        assertTrue(helper, "the snapshot is still in the ring", authoritative != null);
        assertEq(
                helper,
                "and it has no shove in it",
                0,
                authoritative.state().layered.size());

        assertTrue(helper, "the correction applied", backend.correctAfter(mover, entity, mark - 1, authoritative));
        assertEq(helper, "the shove is gone", 0, mover.state().layered.size());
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
        assertTrue(helper, "walking registered at all, or this measures nothing", plain.walkDist > 0.2f);
        assertTrue(helper, "rolled back", backend.replayFrom(correctedMover, corrected, mark));

        assertEq(
                helper,
                "the corrected mover counted the same distance as the untouched one",
                plain.walkDist,
                corrected.walkDist,
                1e-4f);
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

        assertEq(
                helper,
                "authoritative is the default",
                StandaloneBackend.INSTANCE.id(),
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
        assertSamePlace(helper, "same distance north", standalone.getZ() - aZ, replayed.getZ() - bZ);
        assertSamePlace(helper, "same drift east", standalone.getX() - aX, replayed.getX() - bX);
        assertSamePlace(helper, "same height", standalone.getY(), replayed.getY());
        // ⚠️ The state holds a location now, and these two were deliberately spawned four blocks
        // apart — so the comparison is made at a common place. Everything else in a state is the
        // claim being tested ("the backend changes nothing about how it moves"); where the two
        // bodies are was asserted as travel, just above, which is the only form of it that means
        // anything for movers that started somewhere different.
        MoveState sameSpot = b.state().copy();
        sameSpot.setLocationWorld(
                a.state().locationX(), a.state().locationY(), a.state().locationZ());
        assertTrue(helper, "and the same movement state", a.state().matches(sameSpot));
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

        // ⚠️ The replay runs a block back from where the first run did, through space the first run
        // never proved clear. A neighbour's leftover step there once ate the replay's sideways drift
        // and this test reported it as an 0.026 error in the correction — so the replay's own
        // collisions are watched, from the hook that runs before each of its ticks, and the last
        // tick's after it.
        boolean[] replayHit = {false};
        mover.addPreSimulationListener((m, input) -> replayHit[0] |= entity.horizontalCollision);
        assertTrue(helper, "the correction applied", backend.correctAfter(mover, entity, mark, correction));
        replayHit[0] |= entity.horizontalCollision;
        assertTrue(
                helper,
                "the corrected replay must not run into anything either — a block behind "
                        + "the body makes the comparison below one against a wall",
                !replayHit[0]);

        assertSamePlace(
                helper, "it ends exactly that much off where it would have", uncorrectedZ + shift, entity.getZ());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A correction is not read as a shove on the tick after it.</b>
     *
     * <p>A replay runs outside the tick, so the velocity it leaves on the body is not the one the
     * tick before it wrote — and that is what the next tick's push detector compares against. Left
     * alone, the difference the correction made reads as somebody shoving the body, and is applied a
     * second time as an additive move the server never made: the next divergence, and the next
     * correction.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCorrectionIsNotReadAsAShove(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        for (int i = 0; i < WARMUP; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        int mark = backend.latestTick();
        for (int i = WARMUP; i < WARMUP + 2; i++) {
            driveTick(mover, i);
            ESGameTestHelpers.tick(entity);
        }
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        MoveState uncorrected = mover.state().copy();

        // the server says: at the end of that move the body was on its way up — which leaves it with
        // a velocity after the replay nothing like the one the tick before wrote
        MoveSnapshot afterMark = backend.snapshotAt(mark + 1);
        entity.setPos(afterMark.x(), afterMark.y(), afterMark.z());
        mover.state().copyFrom(afterMark.state());
        mover.state().modeId = MovementModes.FALLING;
        mover.state().velocity.y = 8f;
        // ⚠️ and sideways: the drive jumps on the tick after the mark, so a correction that only
        // sends the body up leaves it moving almost exactly as the run it replaces did — 0.32 against
        // 0.34 — and nothing, fixed or not, can be taken for a shove. That emptied this test
        mover.state().velocity.x = 6f;
        MoveSnapshot correction = new MoveSnapshot();
        correction.capture(mover, entity);
        entity.setPos(x, y, z);
        mover.state().copyFrom(uncorrected);

        assertTrue(helper, "the correction applied", backend.correctAfter(mover, entity, mark, correction));
        driveTick(mover, WARMUP + 2);
        ESGameTestHelpers.tick(entity);

        assertTrue(
                helper,
                "and nothing was taken for a shove: " + mover.state().layered.moves(),
                mover.state().layered.isEmpty());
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
        assertTrue(
                helper,
                "it has to have travelled, or agreeing is trivial",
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

        assertTrue(helper, "the correction applied", backend.correctAfter(mover, entity, mark, agreeing));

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

        assertTrue(
                helper,
                "a correction for the newest move must be accepted",
                backend.correctAfter(mover, entity, newest, correction));
        assertSamePlace(helper, "and lands exactly on it, with nothing replayed on top", target, entity.getZ());

        assertTrue(
                helper,
                "one older than anything held is refused",
                !backend.correctAfter(mover, entity, backend.earliestTick() - 2, correction));
        assertTrue(
                helper, "and so is one from the future", !backend.correctAfter(mover, entity, newest + 1, correction));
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
        assertEq(helper, "announced exactly once, not once per replayed tick", 1, mover.rollbackEpoch());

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
     * <p>Pinned by a watcher on the mover's tree recording the velocity it is shown and comparing it
     * against the snapshot's, which differs from both the pre-rollback and the post-replay velocity.
     * Driven by a hand-built mover on a bare tree rather than one on a prefab, so that nothing but
     * the watcher is listening.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAnnouncementLandsBetweenTheRestoreAndTheReplay(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        WalkingMover mover = new WalkingMover();
        mover.setTarget(new EntityMovementTarget(entity));
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        com.lowdragmc.entitystudio.runtime.prefab.ESObject tree =
                new com.lowdragmc.entitystudio.runtime.prefab.ESObject("root");
        tree.addComponent(mover);
        VelocityWatcher watcher = new VelocityWatcher(mover);
        tree.addComponent(watcher);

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
        assertTrue(
                helper,
                "the two moments must differ or this proves nothing, both " + atMark,
                Math.abs(beforeRollback - atMark) > 0.01f);

        assertTrue(helper, "rolled back", backend.replayFrom(mover, entity, mark));

        assertEq(
                helper,
                "the watcher was shown the restored state, not the one being discarded",
                atMark,
                watcher.sawVelocityZ,
                1e-6f);
        assertTrue(
                helper,
                "and not the replayed one either, which is " + mover.state().velocity.z,
                Math.abs(watcher.sawVelocityZ - mover.state().velocity.z) > 0.01f);
        helper.succeed();
    }

    /** A mover that only walks. */
    private static final class WalkingMover extends MovementComponent {

        @Override
        public String type() {
            return "test_walking_mover";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new WalkingMode()).starting(MovementModes.WALKING);
        }
    }

    /** A component on the mover's tree that notes the velocity it is shown when told of a rollback. */
    private static final class VelocityWatcher extends com.lowdragmc.entitystudio.runtime.prefab.ESComponent {
        private final MovementComponent mover;
        float sawVelocityZ = Float.NaN;

        VelocityWatcher(MovementComponent mover) {
            this.mover = mover;
        }

        @Override
        public String type() {
            return "test_velocity_watcher";
        }

        @Override
        public void onSimulationRollback() {
            sawVelocityZ = mover.state().velocity.z;
        }
    }

    /**
     * ⭐ <b>The rollback blackboard is wound back to the first move run again</b> — the one a replay
     * names, and the one <i>after</i> the one a correction names.
     *
     * <p>Pinned by a mode that, every frame, reads the stamp the frame before it left on the board
     * and then leaves its own. The first frame run again must find the stamp of the frame before
     * it: wound one frame too far and that stamp is gone, one frame too few and the frame finds its
     * own, left by the timeline being thrown away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRollbackBoardIsWoundBackToTheFirstMoveRunAgain(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        StampingMover mover = new StampingMover();
        mover.setTarget(new EntityMovementTarget(entity));
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        for (int i = 0; i < WARMUP + AFTER; i++) {
            mover.tickMovement();
        }
        int mark = backend.latestTick() - 3;
        assertEq(helper, "every frame found the one before it", mark - 2, mover.mode.foundIn(mark - 1));

        mover.mode.found.clear();
        assertTrue(helper, "replayed", backend.replayFrom(mover, entity, mark));
        assertEq(
                helper,
                "a replay from " + mark + " runs " + mark + " first",
                mark,
                mover.mode.found.get(0)[0]);
        assertEq(helper, "which finds " + (mark - 1) + "'s stamp", mark - 1, mover.mode.foundIn(mark));

        mover.mode.found.clear();
        MoveSnapshot afterTheOneBefore = backend.snapshotAt(mark);
        assertTrue(helper, "corrected", backend.correctAfter(mover, entity, mark - 1, afterTheOneBefore));
        assertEq(
                helper,
                "a correction after " + (mark - 1) + " runs " + mark + " first",
                mark,
                mover.mode.found.get(0)[0]);
        assertEq(helper, "which finds " + (mark - 1) + "'s stamp", mark - 1, mover.mode.foundIn(mark));
        helper.succeed();
    }

    /** A mover whose single mode stamps the rollback blackboard. */
    private static final class StampingMover extends MovementComponent {
        final StampingMode mode = new StampingMode();

        @Override
        public String type() {
            return "test_stamping_mover";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(mode).starting(MovementModes.WALKING);
        }
    }

    /** Walking, plus: each frame reads the last stamp on the rollback board, then leaves its own. */
    private static final class StampingMode extends WalkingMode {
        static final String KEY = "es_test:stamp";
        /** Each frame run and the stamp it found — -1 for none — in the order they ran. */
        final java.util.List<int[]> found = new java.util.ArrayList<>();

        int foundIn(int frame) {
            for (int[] entry : found) {
                if (entry[0] == frame) {
                    return entry[1];
                }
            }
            return Integer.MIN_VALUE;
        }

        @Override
        public void generateMove(
                MoveState state,
                com.lowdragmc.entitystudio.core.movement.MoveInput input,
                com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                com.lowdragmc.entitystudio.core.movement.SharedSettings settings,
                com.lowdragmc.entitystudio.core.movement.ProposedMove out) {
            var board = env.rollbackBlackboard;
            board.createEntry(
                    KEY,
                    Integer.class,
                    com.lowdragmc.entitystudio.core.movement.RollbackBlackboard.EntrySettings.event(16));
            Integer stamp = board.tryGet(KEY, Integer.class);
            found.add(new int[] {input.tick, stamp == null ? -1 : stamp});
            board.trySet(KEY, input.tick);
            super.generateMove(state, input, env, settings, out);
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
        assertTrue(helper, "a tick still in the ring is accepted", backend.replayFrom(mover, entity, 22));
        helper.succeed();
    }

    /**
     * <b>A rollback puts the whole orientation back, and the tick it happens inside puts it on the
     * body.</b>
     *
     * <p>All three angles, because an orientation restored in one axis is not an orientation: a
     * replay resumed from the right position facing the wrong way turns back toward its target from
     * an angle the original run never passed through, takes a different path there, and disagrees on
     * every tick after. Nothing throws; the two ends simply arrive somewhere else.
     *
     * <p>The snapshot restores the <b>state</b> and deliberately does not touch the entity. That is
     * the change worth asserting: there is one writer of a body angle now — {@code applyOrientation},
     * once per tick, after the backend has run — and a rollback happens inside that tick, so the
     * world's copy is re-established by the same line that establishes it every other tick. Two
     * writers is exactly the fault this whole area was fixing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRollbackPutsTheFacingBackOnBothCopies(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();
        // nothing must turn its heading back on its own, and nothing does: no facing is asked for

        mover.state().yaw = 40f;
        mover.state().pitch = 5f;
        mover.state().roll = -12f;
        MoveSnapshot snapshot = new MoveSnapshot();
        snapshot.capture(mover, entity);

        mover.state().yaw = -130f;
        mover.state().pitch = 0f;
        mover.state().roll = 0f;

        snapshot.restore(mover, entity);
        assertEq(helper, "the simulation's facing came back", 40f, mover.state().yaw, 1e-4f);
        assertEq(helper, "and its pitch", 5f, mover.state().pitch, 1e-4f);
        assertEq(helper, "and its roll — the axis the entity has nowhere to keep", -12f, mover.state().roll, 1e-4f);

        // and the tick the rollback lives inside is what puts it on the world
        ESGameTestHelpers.tick(entity);
        assertEq(
                helper,
                "which the world is then drawn at",
                40f,
                com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(entity).esBodyYaw(),
                1e-4f);
        helper.succeed();
    }
}
