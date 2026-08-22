package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.control.ESPossession;
import com.lowdragmc.entitystudio.runtime.control.MoveBatch;
import com.lowdragmc.entitystudio.runtime.control.PossessionIntent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import com.lowdragmc.entitystudio.runtime.movement.MoveStateCodec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The server half of client prediction, and the proxy half of everything else.
 *
 * <p>A {@code GameTestServer} has no client, so what cannot be covered here is the round trip
 * itself — that is the autotest's job. What <b>can</b> be covered is every decision either end makes
 * on its own: which requests the server applies and how many, when it decides the client is wrong,
 * what it says when it does, and what a copy that is not driving anything reads instead of guessing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementPredictionGameTest {

    private MovementPredictionGameTest() {
    }

    private static int seq;

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /** A message carrying one move and an honest position claim. */
    private static void send(ServerPlayer driver, StudioEntity entity, float forward) {
        sendClaiming(driver, entity, forward, entity.getX(), entity.getY(), entity.getZ());
    }

    private static void sendClaiming(ServerPlayer driver, StudioEntity entity, float forward,
                                     double x, double y, double z) {
        ESPossession.request(driver, entity.getId(),
                new MoveBatch(List.of(new PossessionIntent(seq++, forward, 0f, 0f, 0f,
                        MoveFlags.NONE)), x, y, z));
    }

    private static ServerPlayer mockDriver(GameTestHelper helper) {
        return PossessionGameTest.mockDriver(helper);
    }

    /**
     * A mover standing still on a settled floor.
     *
     * <p>Every correction test uses one, and the reason is that a claim is made <i>before</i> the
     * server simulates the move it belongs to — that is what a network is. For a moving entity a
     * test would have to know where the server is about to be in order to claim it correctly, and
     * the first version of these tests dodged that by claiming the position from before the tick,
     * which meant the comparison never ran and every assertion passed for free.
     *
     * <p>Standing still, "where the client thinks it is" and "where the server will put it" are the
     * same number, so a truthful claim is expressible and an untruthful one is exactly as far off as
     * the test says.
     */
    private static StudioEntity settledMover(GameTestHelper helper, BlockPos at) {
        StudioEntity entity = spawnMover(helper, at);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        return entity;
    }

    /**
     * <b>A gap in the stream costs no ground.</b>
     *
     * <p>The request stream is the only thing telling the server what the player is doing, and it
     * arrives over a network that delays things. Eight moves delivered one a tick and the same eight
     * delivered in a clump after a stall have to leave the entity in the same place, because the
     * client that produced them simulated eight moves either way.
     *
     * <p>This is the second answer to that question. The first was to <b>repeat</b> the last request
     * through a gap, so the entity kept walking and the stall was invisible — which is a nicer thing
     * to watch and the wrong thing to do. A repeat is a simulation step the client never took, so
     * every gap left the server one step further along than the client predicting it, and the driver
     * paid for that smoothness by being yanked backwards. Standing still for the missing tick and
     * covering the ground when the moves arrive keeps the two ends equal, which is what the whole of
     * prediction rests on.
     *
     * <p>Equal to a hair, not approximately: the same eight moves from the same state are the same
     * arithmetic, and a tick with nothing to apply changes nothing at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGapInTheStreamCostsNoGround(GameTestHelper helper) {
        StudioEntity steady = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity stalled = spawnMover(helper, new BlockPos(5, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            // one move a tick, nothing lost, nothing late
            ESPossession.possess(driver, steady);
            double steadyStart = steady.getZ();
            for (int tick = 0; tick < 14; tick++) {
                if (tick < 8) {
                    send(driver, steady, 1f);
                }
                ESGameTestHelpers.tick(steady);
            }
            double unbroken = steady.getZ() - steadyStart;
            ESPossession.release(driver);

            // the same eight moves, three of them held up and delivered together
            ESPossession.possess(driver, stalled);
            double stalledStart = stalled.getZ();
            for (int tick = 0; tick < 14; tick++) {
                // ticks 2, 3 and 4 deliver nothing; their moves turn up on tick 5 alongside its own
                int arriving = switch (tick) {
                    case 0, 1, 6, 7 -> 1;
                    case 5 -> 4;
                    default -> 0;
                };
                for (int i = 0; i < arriving; i++) {
                    send(driver, stalled, 1f);
                }
                ESGameTestHelpers.tick(stalled);
            }
            double throughTheStall = stalled.getZ() - stalledStart;

            assertTrue(helper, "the control has to have moved, got " + unbroken, unbroken > 0.5);
            assertEq(helper, "a stalled connection must not cost the entity ground",
                    (float) unbroken, (float) throughTheStall, 1e-4f);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * <b>A backlog drains, rather than becoming the new normal.</b>
     *
     * <p>The rule in one story. A tick funds one move, so four arriving at once on a possession that
     * has banked nothing run one and leave three waiting — that is the rate limit. Three ticks with
     * nothing to run bank three, so the next arrival of four runs all four — that is the drain.
     *
     * <p>Without the second half nothing is visibly wrong and everything is late. Moves arrive at
     * exactly the rate they are consumed, so a queue that shortens by at most one a tick is a random
     * walk that grows on every hiccup and has no way back down: measured over a possession it climbed
     * to the queue limit and stayed, a fifth of a second of lag that no check could see because the
     * server was running the right moves in the right order at the wrong time.
     *
     * <p>Asserted on the backlog rather than on distance travelled, because distance cannot tell the
     * difference: the same moves in the same order arrive at the same place whenever they are run.
     * <i>When</i> is the entire subject.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBacklogDrainsWhenItHasBeenPaidFor(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);

            for (int i = 0; i < 4; i++) {
                send(driver, entity, 1f);
            }
            assertEq(helper, "four arrived", 4, ESPossession.backlogOf(driver));
            ESGameTestHelpers.tick(entity);
            assertEq(helper, "a tick funds one move, so three must still be waiting",
                    3, ESPossession.backlogOf(driver));

            // three more, one a tick, which is the honest rate and banks nothing
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(entity);
            }
            assertEq(helper, "and the rest run at a move a tick", 0, ESPossession.backlogOf(driver));

            // now three ticks with nothing at all to run — a stalled connection, from here
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(entity);
            }
            for (int i = 0; i < 4; i++) {
                send(driver, entity, 1f);
            }
            ESGameTestHelpers.tick(entity);
            assertEq(helper, "four arriving together on a driver who waited three ticks for them "
                    + "must all run at once", 0, ESPossession.backlogOf(driver));
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * A resent move is the same move, not another one.
     *
     * <p>Every message repeats the last few requests so a dropped packet costs nothing. That only
     * works if arriving twice means what arriving once meant — otherwise the redundancy that was
     * supposed to hide packet loss becomes a speed multiplier, and the harder a connection struggles
     * the faster the entity goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aResentMoveIsNotAppliedTwice(GameTestHelper helper) {
        StudioEntity once = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity thrice = spawnMover(helper, new BlockPos(5, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, once);
            double onceStart = once.getZ();
            for (int i = 0; i < 5; i++) {
                send(driver, once, 1f);
                ESGameTestHelpers.tick(once);
            }
            double honest = once.getZ() - onceStart;
            ESPossession.release(driver);

            ESPossession.possess(driver, thrice);
            double thriceStart = thrice.getZ();
            for (int i = 0; i < 5; i++) {
                PossessionIntent move = new PossessionIntent(seq++, 1f, 0f, 0f, 0f, MoveFlags.NONE);
                // the same move in three messages, which is exactly what the redundancy sends
                for (int repeat = 0; repeat < 3; repeat++) {
                    ESPossession.request(driver, thrice.getId(), new MoveBatch(List.of(move),
                            thrice.getX(), thrice.getY(), thrice.getZ()));
                }
                ESGameTestHelpers.tick(thrice);
            }
            double resent = thrice.getZ() - thriceStart;

            assertTrue(helper, "the control has to have moved, got " + honest, honest > 0.2);
            assertEq(helper, "a move resent three times must move it once",
                    (float) honest, (float) resent, 1e-6f);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * A client that ends up where the server does is left alone.
     *
     * <p>The cheap half of the decision and the one worth asserting first: a correction for a move
     * the client got right costs bandwidth on the way out and a rollback, a replay and a visual
     * catch-up on the way in, all to arrive where the entity already was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientThatAgreesIsNotCorrected(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            for (int i = 0; i < 8; i++) {
                // claiming exactly where the server will end up, which is what a correct prediction
                // produces — the client simulated the same input against the same world
                sendClaiming(driver, entity, 0f, entity.getX(), entity.getY(), entity.getZ());
                ESGameTestHelpers.tick(entity);
                assertTrue(helper, "agreement must not be corrected",
                        ESPossession.checkForCorrection(driver, entity) == null);
            }
            assertTrue(helper, "and it really was standing still, so the claim meant something",
                    Math.abs(entity.getZ() - entity.zo) < 1e-6);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * A client that drifted is corrected, and told what to correct <i>to</i>.
     *
     * <p>Both halves matter. A correction naming the wrong move puts the client back to a moment it
     * has already replayed past; one carrying the wrong position or a stale state sends it somewhere
     * the server is not, and it will be corrected again next tick, and the tick after that.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientThatDriftedIsCorrectedToWhereTheServerIs(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);

            // the client claims to be a metre further along than the server has it
            int claimed = seq;
            sendClaiming(driver, entity, 0f, entity.getX(), entity.getY(), entity.getZ() + 1.0);
            ESGameTestHelpers.tick(entity);

            MoveCorrection correction = ESPossession.checkForCorrection(driver, entity);
            assertTrue(helper, "a metre of drift has to be corrected", correction != null);
            assertEq(helper, "it must name the move the claim was about", claimed, correction.seq());
            assertEq(helper, "and carry where the server is", (float) 0f,
                    (float) (correction.z() - entity.getZ()), 1e-6f);

            MoveState carried = new MoveState();
            MoveStateCodec.read(correction.state(), carried);
            assertEq(helper, "and the state the server is in", entity.movement().modeId(),
                    carried.modeId);
            assertTrue(helper, "including a velocity, not a default one",
                    Math.abs(carried.velocity.z - entity.movement().state().velocity.z) < 1e-6f);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * One correction per disagreement, not one per tick.
     *
     * <p>A correction takes a round trip to have any effect. Sending the next before the first could
     * possibly have arrived means the client rolls back twice for one disagreement, and the second
     * rollback is computed against a history the first already replaced. Unreal throttles the same
     * thing by time; this asserts that a client which keeps claiming the same wrong position is told
     * once and then left to act on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCorrectionIsNotRepeatedEveryTick(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            int corrections = 0;
            for (int i = 0; i < 6; i++) {
                sendClaiming(driver, entity, 0f, entity.getX(), entity.getY(), entity.getZ() + 5.0);
                ESGameTestHelpers.tick(entity);
                if (ESPossession.checkForCorrection(driver, entity) != null) {
                    corrections++;
                }
            }
            assertTrue(helper, "six ticks of the same disagreement must not be six corrections, got "
                    + corrections, corrections >= 1 && corrections <= 2);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * <b>A standing backlog must not switch corrections off.</b>
     *
     * <p>The real client repeats its last three inputs in every message, so one dropped message
     * leaves the server holding a move it has not simulated yet — the idle tick is wasted, the next
     * message brings two new moves and only one is popped, and the queue never empties again. While
     * that lasted, the newest claim named a move newer than the newest applied one, and the gate
     * that compared them refused to compare at all: <b>corrections were off, silently, for the rest
     * of the possession</b>. A client could then walk through a wall and never be told.
     *
     * <p>Reproduced by delivering two moves in one message, which is what a redundant resend after a
     * drop looks like from the server's side.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBacklogDoesNotSwitchCorrectionsOff(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);

            // two new moves in one message: the server can only apply one this tick, so a backlog of
            // one is standing from here on
            int first = seq++;
            int second = seq++;
            ESPossession.request(driver, entity.getId(), new MoveBatch(
                    List.of(new PossessionIntent(first, 0f, 0f, 0f, 0f, MoveFlags.NONE),
                            new PossessionIntent(second, 0f, 0f, 0f, 0f, MoveFlags.NONE)),
                    entity.getX(), entity.getY(), entity.getZ() + 5.0));

            ESGameTestHelpers.tick(entity);
            // the claim in that message described `second`, and `first` is what was applied, so
            // there is nothing to compare yet — correct, and not the defect
            ESPossession.checkForCorrection(driver, entity);

            ESGameTestHelpers.tick(entity);
            assertTrue(helper, "once the move the claim described is applied, it must be compared "
                            + "even though a backlog stood in between",
                    ESPossession.checkForCorrection(driver, entity) != null);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * A released mover forgets where the driver was looking.
     *
     * <p>The control rotation is latched while something is steering, so that an aim offset can be
     * computed from the difference between where the body faces and where the player looks. Left
     * latched after release, the mover reports the ex-driver's last look direction for the rest of
     * its life and the documented fallback — the body's own facing — becomes unreachable. The
     * symptom is an upper body twisted toward wherever somebody was standing minutes ago, which is
     * the exact bug the fallback was added to fix.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReleasedMoverForgetsWhereTheDriverWasLooking(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        entity.setYRot(0f);
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            ESPossession.request(driver, entity.getId(), new MoveBatch(
                    List.of(new PossessionIntent(seq++, 0f, 0f, 90f, 0f, MoveFlags.NONE)),
                    entity.getX(), entity.getY(), entity.getZ()));
            ESGameTestHelpers.tick(entity);

            assertTrue(helper, "steered while driven", entity.movement().hasControlRotation());
            assertEq(helper, "and looking where the driver was", 90f,
                    entity.movement().controlYaw(), 1e-4f);

            ESPossession.release(driver);

            assertTrue(helper, "and nothing is steering it any more",
                    !entity.movement().hasControlRotation());
            assertEq(helper, "so it looks where its body faces", entity.getYRot(),
                    entity.movement().controlYaw(), 1e-4f);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * <b>A driven entity ignores its own authored walk.</b>
     *
     * <p>They are alternatives: {@code walk_forward} is how a command drives an entity nobody is
     * holding the controls of. Applying both means the server pushes the mover with something the
     * client's prediction has never heard of, so the two ends disagree by that much every tick and
     * the server corrects a client that did nothing wrong, for as long as the possession lasts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrivenEntityIgnoresItsAuthoredWalk(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        MoverPrefabs.walk(entity, 4f);
        entity.setYRot(0f);
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            double startZ = entity.getZ();
            for (int i = 0; i < 8; i++) {
                // an idle request: the player is holding nothing
                sendClaiming(driver, entity, 0f, entity.getX(), entity.getY(), entity.getZ());
                ESGameTestHelpers.tick(entity);
            }
            assertEq(helper, "a driven entity must stand still when the driver asks for nothing",
                    0f, (float) (entity.getZ() - startZ), 1e-6f);
        } finally {
            PossessionGameTest.dismiss(helper, driver);
        }

        // and the authored walk still works once nobody is driving
        double resumed = entity.getZ();
        for (int i = 0; i < 8; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "released, the authored walk drives it again, got "
                + (entity.getZ() - resumed), entity.getZ() - resumed > 0.3);
        helper.succeed();
    }

    /**
     * The authored walk speed is blocks per second, as its own documentation says.
     *
     * <p>It was divided by the current mode's ceiling, which for walking is the <i>sprint</i> speed —
     * so an author who typed the mover's own walk speed got 77% of it, no value could ever reach it,
     * and the number meant something different again in the air and in water. The same field on an
     * entity without a mover has always delivered exactly what it says, so installing a mover
     * silently changed what an author's number meant.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAuthoredWalkSpeedIsBlocksPerSecond(GameTestHelper helper) {
        StudioEntity entity = settledMover(helper, new BlockPos(1, 2, 1));
        float asked = entity.movement().settings().maxWalkSpeed;
        MoverPrefabs.walk(entity, asked);
        entity.setYRot(0f);

        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }

        assertEq(helper, "asking for the walk speed must produce the walk speed",
                asked, entity.movement().horizontalSpeed(), 0.05f);
        helper.succeed();
    }

    /**
     * <b>Hitting water fast slows down fast.</b>
     *
     * <p>The mode used to shed speed at a fixed rate regardless of how much there was, so water took
     * as long to stop a thirty-five-block-a-second dive as a two-block-a-second swim: an entity that
     * fell twenty blocks carried the fall for nearly two seconds and thirty blocks of descent,
     * straight through the water column, while the mode's own documentation said it sinks slowly.
     * Every test entered at rest, so nothing noticed.
     *
     * <p>Asserted as a bound on how far it gets in half a second, which is what a player sees.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void hittingWaterFastShedsSpeedFast(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        for (int y = 2; y <= 5; y++) {
            for (int x = 0; x <= 2; x++) {
                for (int z = 0; z <= 2; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.WATER);
                }
            }
        }
        entity.teleportTo(entity.getX(), entity.getY() + 3.0, entity.getZ());
        mover.state().velocity.set(0f, -35f, 0f);
        mover.state().modeId = MovementModes.SWIMMING;

        double startY = entity.getY();
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double fell = startY - entity.getY();

        assertEq(helper, "and it is swimming, not falling", MovementModes.SWIMMING, mover.modeId());
        assertTrue(helper, "half a second after hitting the water it must have shed most of that "
                + "speed, got " + mover.state().velocity.y, mover.state().velocity.y > -6f);
        assertTrue(helper, "so it cannot have sunk far, got " + fell, fell < 6.0);
        helper.succeed();
    }

    /**
     * <b>A replay sees the water it is actually in, not the water it was in when the tick started.</b>
     *
     * <p>{@code Entity.getFluidHeight} is a cache filled once per tick and never refreshed by a
     * reposition, so a replay — which restores an old position and re-samples at each step — read one
     * frozen sample for every replayed tick. Rolling back from dry land into water replayed the dry
     * ticks as submerged and the reverse; the mover came out in the wrong mode, in the wrong place,
     * and the next comparison with the server disagreed by metres.
     *
     * <p>Driven directly at the sampler, because that is where the defect is and a sampler that is
     * right at an arbitrary position is the property every replayed tick depends on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSamplerReadsFluidAtWhereverTheBodyIsNow(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        for (int y = 2; y <= 4; y++) {
            for (int x = 4; x <= 6; x++) {
                for (int z = 0; z <= 2; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.WATER);
                }
            }
        }
        ESGameTestHelpers.tick(entity);   // fills vanilla's own per-tick fluid cache, on dry land

        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(entity, env, entity.movement().settings());
        assertEq(helper, "dry where it stands", 0f, env.fluidHeight, 1e-6f);

        // move it into the water without ticking — which is exactly what a rollback does
        var pool = helper.absolutePos(new BlockPos(5, 2, 1));
        entity.setPos(pool.getX() + 0.5, pool.getY(), pool.getZ() + 0.5);
        MoveEnvSampler.sample(entity, env, entity.movement().settings());
        assertTrue(helper, "and wet the instant it is moved there, got " + env.fluidHeight,
                env.fluidHeight > 0.5f);

        // and back again
        var dry = helper.absolutePos(new BlockPos(1, 2, 1));
        entity.setPos(dry.getX() + 0.5, dry.getY(), dry.getZ() + 0.5);
        MoveEnvSampler.sample(entity, env, entity.movement().settings());
        assertEq(helper, "dry again, with no tick in between", 0f, env.fluidHeight, 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A proxy reads the replicated velocity, and carries the body forward with it.</b>
     *
     * <p>This is what a client's copy of an entity somebody else is driving does. The number is not
     * new and not extra: {@code EntityMovementTarget} already writes it to {@code deltaMovement}
     * every tick and vanilla already broadcasts it, because {@code studio_entity} is not on
     * {@code EntityType.trackDeltas}'s exclusion list.
     *
     * <p><b>The moving half replaced a version that deliberately moved nothing</b>, on the reasoning
     * that vanilla's interpolation already owned the position and a second thing pushing it would
     * fight. Measured, that reasoning cost 150 ms: interpolation alone can only ever sit behind the
     * position it was given. Now the drift covers the ground and the interpolation corrects it, and
     * what is left is the transport delay. See {@link SimulatedBackend}.
     *
     * <p>Asserted as "moved by the replicated delta", not "moved a bit": the whole claim is that the
     * guess is the server's own per-tick displacement rather than an approximation of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyCarriesTheReplicatedVelocityForward(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);

        // what the server's own sweep would have set, and what vanilla replicates
        entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));
        double startZ = entity.getZ();
        double startX = entity.getX();

        mover.addInputVector(1f, 0f, 0f);   // a proxy is not steered from here; this must be dropped
        mover.tickMovement();

        assertEq(helper, "the velocity is the replicated one, per second", 4.0f,
                mover.state().velocity.z, 1e-4f);
        assertEq(helper, "and horizontal speed agrees", 4.0f, mover.horizontalSpeed(), 1e-4f);
        assertEq(helper, "one tick of it must have been travelled", 0.2f,
                (float) (entity.getZ() - startZ), 1e-6f);
        assertEq(helper, "and nothing sideways, which is where the local intent pointed",
                0f, (float) (entity.getX() - startX), 1e-9f);

        mover.tickMovement();
        assertEq(helper, "and local intent must not have been banked for later", 4.0f,
                mover.state().velocity.z, 1e-4f);
        assertEq(helper, "a second tick carries it a second time", 0.4f,
                (float) (entity.getZ() - startZ), 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A guess stops being made once nobody is confirming it.</b>
     *
     * <p>Carrying a velocity forward is estimation while the thing being estimated keeps saying
     * where it is, and invention once it stops. A connection that stalls would otherwise walk the
     * drawn body out of the world at four blocks a second and leave it there, and the first packet
     * back would arrive as a teleport across everything it invented.
     *
     * <p>The velocity is zeroed along with the motion, and that is the half worth asserting
     * separately: a body standing still with a run cycle playing under it is a worse lie than a body
     * standing still, and the animation reads {@code horizontalSpeed()} rather than the position.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyStopsGuessingWhenNobodyConfirmsIt(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);
        entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));
        double startZ = entity.getZ();

        // ten ticks is the allowance, and all ten of them still move it
        for (int i = 0; i < 10; i++) {
            mover.tickMovement();
        }
        double travelled = entity.getZ() - startZ;
        assertTrue(helper, "it must still be estimating throughout the allowance, got " + travelled,
                travelled > 1.9);
        double stoppedAt = entity.getZ();

        for (int i = 0; i < 5; i++) {
            mover.tickMovement();
        }
        assertEq(helper, "and past the allowance it must stop rather than invent",
                0f, (float) (entity.getZ() - stoppedAt), 1e-6f);
        assertEq(helper, "with the velocity given up too, so nothing downstream animates a run",
                0f, mover.horizontalSpeed(), 1e-6f);

        // and a position arriving starts it again, which is what makes this a pause and not a death
        mover.notePositionReplicated();
        entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));
        double before = entity.getZ();
        mover.tickMovement();
        assertEq(helper, "being told where it is starts the estimate again", 0.2f,
                (float) (entity.getZ() - before), 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A mover that does not own its body reads it and does not push it.</b>
     *
     * <p>The configuration is real and reachable: {@code character_movement} is a registered prefab
     * component, so it can be authored into a prefab and mounted on a pig — and it is <i>meant</i> to
     * be, because that is how an animation graph on that prefab gets a first-hand velocity instead of
     * differencing an interpolated position.
     *
     * <p>What that mover must not do is move the pig, which is already being moved by its own AI on
     * the server and by vanilla's interpolation on every client. Carrying the replicated velocity
     * forward was added for {@code StudioEntity}, where the mover <i>is</i> what decides the position;
     * applied to a mounted host it is a second thing pushing the same body, and the symptom is an
     * entity travelling at roughly twice the speed its legs are animating at. Nothing throws.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountedMoverWatchesItsHostRatherThanPushingIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents.register();
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(1, 2, 1));

        // Through the real path, not by setting a flag: a prefab whose root carries a mover, built
        // against a context whose host entity is the pig. Nothing here tells the mover it is a
        // passenger — it has to work that out from having been given a host rather than a target,
        // which is the only signal the prefab pump can give it.
        var template = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("wings");
        template.addComponent(new CharacterMovementComponent());
        var context = new com.lowdragmc.entitystudio.runtime.prefab.PrefabContext(
                () -> true, false, pig, new TemplateOnly("test:wings", template));
        var instance = com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.create(
                "test:wings", context);
        assertTrue(helper, "the mounted tree was built", instance != null);

        double startZ = pig.getZ();
        double startY = pig.getY();
        for (int i = 0; i < 5; i++) {
            pig.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));   // as the server's own tracker would
            instance.updateTick();
        }

        assertEq(helper, "it must not have pushed the pig along", 0f,
                (float) (pig.getZ() - startZ), 1e-9f);
        assertEq(helper, "nor dropped it — a solver with no intent still applies gravity", 0f,
                (float) (pig.getY() - startY), 1e-9f);

        MovementComponent mounted = instance.root().getComponent(MovementComponent.class);
        assertTrue(helper, "the tree really does carry one", mounted != null);
        assertEq(helper, "and it is a proxy, because the body is not its to move",
                MovementRole.SIMULATED, mounted.role());
        assertEq(helper, "which still reads what the host is doing, per second", 4.0f,
                mounted.horizontalSpeed(), 1e-4f);
        helper.succeed();
    }

    /** A library with exactly one prefab in it and no assets at all. */
    private record TemplateOnly(String ref,
                                com.lowdragmc.entitystudio.runtime.prefab.ESObject template)
            implements com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver {
        @Override
        public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.material.MaterialData material(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.Clip clip(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String r) {
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintIr(String r) {
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintEventGraph(String r) {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(String r) {
            return ref.equals(r) ? template : null;
        }
    }

    /**
     * A guess cannot walk through a wall.
     *
     * <p>The drift goes through the ordinary sweep — {@code Entity.move(MoverType.SELF, …)} — for the
     * same reason everything else here does: whatever stops the server stops this copy, at the same
     * place, without either of them having to be told about the other. An extrapolation that ignored
     * collision would put the drawn body inside the wall for as long as the guess lasted and then
     * yank it out, which is precisely the artefact that gives client-side prediction its bad name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGuessCannotWalkThroughAWall(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        helper.setBlock(new BlockPos(1, 2, 3), Blocks.STONE);
        helper.setBlock(new BlockPos(1, 3, 3), Blocks.STONE);
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);

        double wallFace = helper.absolutePos(new BlockPos(1, 2, 3)).getZ();
        for (int i = 0; i < 9; i++) {
            entity.setDeltaMovement(new Vec3(0.0, 0.0, 0.2));   // the server still says "forward"
            mover.tickMovement();
        }

        assertTrue(helper, "it must have set off, got " + entity.getZ(),
                entity.getZ() > helper.absolutePos(new BlockPos(1, 2, 1)).getZ());
        assertTrue(helper, "and stopped at the wall rather than inside it, front face at "
                        + (entity.getZ() + entity.getBbWidth() / 2) + " vs wall at " + wallFace,
                entity.getZ() + entity.getBbWidth() / 2 <= wallFace + 1e-6);
        helper.succeed();
    }

    /**
     * <b>A proxy is told about the ground; it does not read vanilla's copy of it.</b>
     *
     * <p>{@code onGround} does ride in every movement packet, and taking it from there is what this
     * used to do. The problem is <i>when</i>: {@code ServerLevel.tick()} runs {@code ChunkMap.tick()}
     * — where vanilla broadcasts position, rotation and {@code onGround} — <b>before</b> it ticks the
     * entities that the mode and the ground normal come out of. So vanilla's answer is one tick older
     * than the two values it would be read beside, and a landing seen as "walking, not grounded" for
     * a tick is a blend that pops.
     *
     * <p>All three now arrive on the mover's own channel, from one tick. The one that could not have
     * come from anywhere else is the normal: before this, {@code SimulatedBackend} allocated the
     * floor block by writing {@code grounded} into it, which defeated the "no floor state, assume
     * straight up" fallback — so every proxy in the game reported a <b>zero vector</b> as the
     * direction of the ground it was standing on, and {@code es_get_ground_normal} read it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyIsToldAboutTheGroundRatherThanReadingVanillas(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 3, 1));
        CharacterMovementComponent mover = entity.movement();
        mover.setRole(MovementRole.SIMULATED);
        mover.setBackend(SimulatedBackend.INSTANCE);

        // what the authority's tick produced when it landed: three facts, one tick
        CharacterMovementComponent authority = new CharacterMovementComponent();
        authority.settleState();
        authority.state().modeId = MovementModes.WALKING;
        authority.state().block(CharacterMoveBlock.TYPE).land(1f);
        var schema = authority.stateSchema();
        var wire = new com.lowdragmc.entitystudio.core.state.ESStateBytes();
        schema.write(authority, schema.netMask(), wire);

        // start it where a real proxy starts: nothing on this side ever runs a mode, so the only
        // way the floor state can be anything but empty is that it arrived. Without this the test
        // passes on whatever the entity simulated for itself before it became a proxy
        mover.state().block(CharacterMoveBlock.TYPE).reset();
        assertEq(helper, "a proxy that has been told nothing has no floor under it", 0f,
                mover.groundNormal(new Vector3f()).y(), 1e-6f);

        // vanilla still says airborne, because its packet was assembled a tick earlier
        entity.setOnGround(false);
        schema.read(mover, schema.netMask(),
                com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(wire.toByteArray()));
        mover.tickMovement();

        assertTrue(helper, "grounded because it was told, not because vanilla had caught up yet",
                mover.isGrounded());
        assertEq(helper, "in the mode that came from the same tick", MovementModes.WALKING,
                mover.modeId());
        Vector3f normal = mover.groundNormal(new Vector3f());
        assertEq(helper, "standing on a real direction rather than a zero vector", 1f, normal.y(),
                0.02f);
        assertEq(helper, "and the jump budget the landing refreshed", 0, mover.jumpCount());

        // and it stays told: a later tick must not quietly overwrite it from the older source
        mover.tickMovement();
        assertTrue(helper, "which survives the next tick", mover.isGrounded());
        helper.succeed();
    }

    /**
     * An autonomous copy ignores the position vanilla is interpolating toward.
     *
     * <p>It computed its own this tick; the server's is a round trip old. Applying both means the
     * body is dragged backwards every time a movement packet lands, which reads as the entity
     * fighting the player. Corrections arrive on their own channel carrying the move they refer to,
     * and a position with no sequence attached cannot be told from one that has been superseded.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAutonomousCopyIgnoresTheInterpolationTarget(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        entity.movement().assumeRole(MovementRole.AUTONOMOUS);
        double startZ = entity.getZ();

        entity.lerpTo(entity.getX(), entity.getY(), startZ + 10.0, 0f, 0f, 3);
        for (int i = 0; i < 5; i++) {
            entity.clientLerpStep();
        }

        assertEq(helper, "a stale target must not drag an autonomous body",
                0f, (float) (entity.getZ() - startZ), 1e-9f);

        // and it starts obeying again the moment it stops being the one deciding — immediately,
        // because a copy with a mover is placed where the server says rather than eased toward it
        entity.movement().assumeRole(MovementRole.SIMULATED);
        entity.lerpTo(entity.getX(), entity.getY(), startZ + 1.0, 0f, 0f, 3);
        assertEq(helper, "a proxy takes the server's position at once",
                1f, (float) (entity.getZ() - startZ), 1e-6f);
        entity.clientLerpStep();
        assertEq(helper, "and the interpolation does not then drag it somewhere else",
                1f, (float) (entity.getZ() - startZ), 1e-6f);
        helper.succeed();
    }

    /**
     * The visual offset absorbs a correction and then gets out of the way.
     *
     * <p>It is what stops a correction being a jump on screen. A large one is refused outright:
     * beyond a couple of blocks the cause is a teleport rather than a mispredict, and smoothing that
     * draws the body sliding across the intervening ground.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theVisualOffsetAbsorbsACorrectionAndRefusesATeleport(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));

        assertEq(helper, "nothing to catch up with yet", 0f,
                (float) entity.movement().visualOffset(1f).lengthSqr(), 1e-9f);

        double wasZ = entity.getZ();
        entity.setPos(entity.getX(), entity.getY(), wasZ + 0.5);
        entity.movement().noteVisualDisplacement(entity, entity.getX(), entity.getY(), wasZ);
        assertEq(helper, "the drawn body stays where it was", -0.5f,
                (float) entity.movement().visualOffset(1f).z, 1e-6f);

        double faraway = entity.getZ();
        entity.setPos(entity.getX(), entity.getY(), faraway + 50.0);
        entity.movement().noteVisualDisplacement(entity, entity.getX(), entity.getY(), faraway);
        assertEq(helper, "a teleport is not smoothed, it is just where you now are", 0f,
                (float) entity.movement().visualOffset(1f).lengthSqr(), 1e-9f);
        helper.succeed();
    }

    /**
     * A mover exists on the client too, so the animation has something to ask.
     *
     * <p>Asserted here as "an entity given a profile has a mover before anything simulated it",
     * because the client's own path — {@code tick()} behind an {@code isClientSide} guard — has no
     * server to run on. What it protects is the change that makes every other client-side number
     * first-hand: while {@code esMovement()} was null on a client, every question about speed, mode
     * or ground was answered by estimating.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProfileGivesTheEntityAMoverWhicheverSideItIsOn(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        assertTrue(helper, "the mover is there", entity.esMovement() != null);
        assertEq(helper, "and it is the authority on a server", MovementRole.AUTHORITY,
                entity.movementRole());

        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "and it settled on a real mode, which is what gets replicated",
                !entity.movement().modeId().isEmpty());
        assertTrue(helper, "a mover with legs starts by finding the floor",
                MovementModes.FALLING.equals(entity.movement().modeId())
                        || MovementModes.WALKING.equals(entity.movement().modeId()));
        helper.succeed();
    }
}
