package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.control.ESPossession;
import com.lowdragmc.entitystudio.runtime.control.MoveBatch;
import com.lowdragmc.entitystudio.runtime.control.PossessionIntent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The rules a driver is held to, on the side that has to enforce them.
 *
 * <p>Everything here is reachable from a client, so everything here is a rule about not trusting
 * one. The transport is not exercised — {@code ESPossession} is driven directly, which is the shape
 * that lets these run at all, because a {@code GameTestServer} has no players in it and the mock one
 * has to be conjured.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PossessionGameTest {

    private PossessionGameTest() {
    }

    /**
     * One request, stamped and wrapped the way a client would send it.
     *
     * <p>Every test here used to hand {@code ESPossession} a bare intent. It takes a message now,
     * because a message is what carries the sequence number a correction refers to and the position
     * claim the server compares against — neither of which a single intent can express.
     *
     * <p>The claim is the entity's real position on purpose: these tests are about what the server
     * does with input, and a claim that disagreed would have every one of them also exercising the
     * correction path.
     */
    private static int seq;

    private static void send(ServerPlayer driver, StudioEntity entity, PossessionIntent intent) {
        ESPossession.request(driver, entity.getId(),
                new MoveBatch(java.util.List.of(intent.withSeq(seq++)),
                        entity.getX(), entity.getY(), entity.getZ()));
    }

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /**
     * A player, in a world that has none.
     *
     * <p>A GameTestServer runs with an empty player list, and possession is defined in terms of a
     * {@code ServerPlayer} because that is what the driver of something is. The mock goes through
     * {@code placeNewPlayer} over an embedded channel, so it is a real entry in a real player list —
     * and every test that makes one has to take it back out.
     *
     * <p><b>What it cannot do is receive a packet.</b> Its connection never negotiated any, so the
     * attachment that tells a driver's client what it is driving is skipped for it, by the same
     * check that covers a player mid-login. That half is asserted in the {@code es_possess} UI
     * scenario, against a client that really is listening; everything here is about the rules.
     */
    @SuppressWarnings("removal")
    /** Shared with {@link MovementPredictionGameTest}, which needs the same fake driver. */
    static ServerPlayer mockDriver(GameTestHelper helper) {
        return helper.makeMockServerPlayerInLevel();
    }

    static void dismiss(GameTestHelper helper, ServerPlayer driver) {
        ESPossession.release(driver);
        helper.getLevel().getServer().getPlayerList().remove(driver);
    }

    /** Possession is a relationship, and the client is told about it through the attachment. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void possessingRecordsTheRelationshipBothWays(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            assertTrue(helper, "nobody is driving yet", !ESPossession.isDriving(driver));

            assertTrue(helper, "the entity can be driven", ESPossession.possess(driver, entity));
            assertEq(helper, "the server knows who is driving what", entity,
                    ESPossession.possessedBy(driver));
            assertTrue(helper, "and says so", ESPossession.isDriving(driver));

            assertTrue(helper, "releasing reports that it did something", ESPossession.release(driver));
            assertTrue(helper, "after which nothing is being driven", ESPossession.idle());
            assertTrue(helper, "and releasing twice is a no-op, not an error",
                    !ESPossession.release(driver));
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Only things that can be driven can be driven.
     *
     * <p>A pig has no mover, and neither does a studio entity that was never given a profile. Both
     * have to be refused at the moment of possession rather than accepted and then silently ignored,
     * because the failure mode of the latter is a player whose keys do nothing and no message
     * anywhere saying why.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void somethingWithNoMoverCannotBeDriven(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        StudioEntity bare = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        ServerPlayer driver = mockDriver(helper);
        try {
            assertTrue(helper, "a pig has no mover", !ESPossession.possess(driver, pig));
            assertTrue(helper, "nor does a studio entity with no profile",
                    !ESPossession.possess(driver, bare));
            assertTrue(helper, "and a refusal leaves nothing behind", !ESPossession.isDriving(driver));
            assertTrue(helper, "a player cannot drive themselves", !ESPossession.possess(driver, driver));
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /** Intent in at one end, movement out at the other — through the real tick. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDriversIntentMovesTheEntityWhereItIsLooking(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            double startX = entity.getX();
            double startZ = entity.getZ();

            // yaw 90 faces -X; forward should take it that way and leave Z alone
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, 1f, 0f, 90f, 0f, MoveFlags.NONE));
                ESGameTestHelpers.tick(entity);
            }

            assertTrue(helper, "it should have travelled -X, got " + (entity.getX() - startX),
                    entity.getX() - startX < -0.5);
            assertTrue(helper, "and barely moved in Z, got " + (entity.getZ() - startZ),
                    Math.abs(entity.getZ() - startZ) < 0.2);
            assertEq(helper, "the control rotation is the driver's, not the body's", 90f,
                    entity.movement().controlYaw(), 1e-3f);
            assertTrue(helper, "and it is steered, not merely facing that way",
                    entity.movement().hasControlRotation());
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Two requests in one tick mean the later one, not both.
     *
     * <p>{@code addInputVector} accumulates, because several systems may push a mover in one tick —
     * a controller, a wind volume, a conveyor. A network client is not several systems. If its
     * requests added up, a client sending at frame rate would move faster than one sending at tick
     * rate, which is the oldest cheat in multiplayer movement and one nobody would see in testing
     * because every test sends exactly once.
     *
     * <p><b>This test used to assert the old mechanism and now asserts the new one.</b> Requests were
     * latched: the last of a tick replaced the others, so "press and release in the same tick" meant
     * the release. They are sequenced now, because a correction has to be able to name one — so five
     * requests in a tick are five distinct moves rather than four discarded ones, and what stops them
     * being spent all at once is that a tick only funds one. The old assertion would now be wrong to
     * make: a press at one sequence and a release at the next really are two ticks of input, and
     * applying both, in order, over two ticks is correct.
     *
     * <p>One tick's worth on the <i>first</i> tick of a possession is all this proves, and that is
     * deliberately not the whole rule — a driver whose packets were late may spend what they banked
     * and run several moves at once. {@link #sendingFasterThanTheWorldTicksBuysNothing} is the one
     * that holds over time.
     *
     * <p>Asserted against a control that sent once, in the same tick, on the same ground — a constant
     * would only say the entity moved about as far as expected, which is also true of an entity that
     * ignored four of the five.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBurstOfRequestsIsStillOneTickOfMovement(GameTestHelper helper) {
        StudioEntity once = spawnMover(helper, new BlockPos(2, 2, 2));
        StudioEntity burst = spawnMover(helper, new BlockPos(6, 2, 2));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, once);
            double startedAt = once.getZ();
            send(driver, once, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
            ESGameTestHelpers.tick(once);
            double oneTick = once.getZ() - startedAt;
            assertTrue(helper, "the control has to have moved, got " + oneTick, oneTick > 0.01);
            ESPossession.release(driver);

            ESPossession.possess(driver, burst);
            double burstStart = burst.getZ();
            for (int i = 0; i < 5; i++) {
                send(driver, burst, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
            }
            ESGameTestHelpers.tick(burst);
            double burstTick = burst.getZ() - burstStart;

            assertEq(helper, "five requests in one tick must move exactly one tick's worth",
                    (float) oneTick, (float) burstTick, 1e-6f);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * <b>Sending faster than the world ticks buys nothing, for as long as you keep it up.</b>
     *
     * <p>The server runs a driver's moves as fast as they arrive rather than one a tick — it has to,
     * or a queue that forms on a hiccup never drains and the entity is permanently late. What bounds
     * it instead is that a tick funds one move and a driver may only spend what it has banked, so
     * over any stretch of time the simulation gets at most as many ticks as really passed.
     *
     * <p>Fifteen ticks is long enough to matter: the burst test above only watches the first tick,
     * where nothing has been banked and any rule at all would pass. Here the cheat sends three times
     * as much for the whole run and has to arrive in the same place as the client that sent once a
     * tick — which is also the assertion that would notice the cap being raised, or removed, or
     * accidentally made per-message.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void sendingFasterThanTheWorldTicksBuysNothing(GameTestHelper helper) {
        // Adjacent lanes, both well inside the plot. They were four apart, and at x=6 the entity
        // covered 3.100 where the same fifteen moves covered 3.159 at x=2 — same floor, same Y, and
        // the same number of moves actually applied, so what differed was the world in that lane and
        // not the movement. buildFloor writes out to x=8, which is past the edge of a GameTest plot.
        // This assertion compares two entities against each other, so they have to be standing on
        // the same thing.
        StudioEntity honest = spawnMover(helper, new BlockPos(2, 2, 2));
        StudioEntity cheat = spawnMover(helper, new BlockPos(3, 2, 2));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, honest);
            double honestStart = honest.getZ();
            for (int tick = 0; tick < 15; tick++) {
                send(driver, honest, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESGameTestHelpers.tick(honest);
            }
            double fair = honest.getZ() - honestStart;
            ESPossession.release(driver);

            ESPossession.possess(driver, cheat);
            double cheatStart = cheat.getZ();
            for (int tick = 0; tick < 15; tick++) {
                for (int extra = 0; extra < 3; extra++) {
                    send(driver, cheat, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
                }
                ESGameTestHelpers.tick(cheat);
            }
            double gained = cheat.getZ() - cheatStart;

            assertTrue(helper, "the control has to have moved, got " + fair, fair > 1.0);
            assertEq(helper, "three moves a tick must not travel further than one a tick",
                    (float) fair, (float) gained, 1e-4f);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Strafing goes the way it goes in every other entity in the game.
     *
     * <p>The end-to-end half of {@code PossessionIntentTest}: the arithmetic is proved there, and
     * this proves the number reaching it is the one the client sends for the A key. A sign error
     * here walks and looks correct — same speed, same animation — and is only visible when somebody
     * strafes along a wall and slides the wrong way.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void strafingGoesTheWayVanillaStrafes(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(5, 2, 5));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            double startX = entity.getX();
            double startZ = entity.getZ();

            // yaw 0 faces +Z; A gives leftImpulse +1, and facing south your left is east (+X)
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, 0f, 1f, 0f, 0f, MoveFlags.NONE));
                ESGameTestHelpers.tick(entity);
            }

            assertTrue(helper, "strafing left from +Z must travel +X, got " + (entity.getX() - startX),
                    entity.getX() - startX > 0.5);
            assertTrue(helper, "and not forward, got " + (entity.getZ() - startZ),
                    Math.abs(entity.getZ() - startZ) < 0.2);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * A driver who stops sending stops the body.
     *
     * <p>The request is latched, so without an expiry the last one is applied for ever: an entity
     * somebody drove for a second sprints off in a straight line, with a driver who died, changed
     * dimension or walked out of its tracking range and a client that is no longer sending anything.
     * There is no event for "the client went quiet" — the silence <i>is</i> the event.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDriverWhoGoesQuietStopsTheBody(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESGameTestHelpers.tick(entity);
            }
            assertTrue(helper, "moving while the driver is talking",
                    entity.movement().horizontalSpeed() > 1f);

            // the client says nothing at all from here on
            for (int i = 0; i < 30; i++) {
                ESGameTestHelpers.tick(entity);
            }

            assertEq(helper, "and stops when it stops", 0f, entity.movement().horizontalSpeed(), 1e-4f);
            assertTrue(helper, "but is still theirs to drive when they come back",
                    ESPossession.isDriving(driver));

            double resumedZ = entity.getZ();
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESGameTestHelpers.tick(entity);
            }
            assertTrue(helper, "and moves again when they do, got " + (entity.getZ() - resumedZ),
                    entity.getZ() - resumedZ > 0.5);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Numbers off the network are cleaned at the boundary, not somewhere downstream.
     *
     * <p>A NaN is the one that matters. It is not merely large: it fails every comparison, so no
     * clamp further down ever fires, and a velocity that has taken one is broken for the rest of
     * the entity's life rather than for a tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void nonsenseFromTheWireCannotReachTheSolver(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, Float.NaN, 1e9f, Float.NaN, 1e9f, MoveFlags.NONE));
                ESGameTestHelpers.tick(entity);
            }

            assertTrue(helper, "the entity is still somewhere, got " + entity.position(),
                    Double.isFinite(entity.getX()) && Double.isFinite(entity.getY())
                            && Double.isFinite(entity.getZ()));
            assertTrue(helper, "at a speed a mover can have, got "
                            + entity.movement().horizontalSpeed(),
                    entity.movement().horizontalSpeed() <= entity.movement().maxSpeed() + 0.1f);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Logging out stops the body, without going through release.
     *
     * <p>Its own path, because a disconnecting player has no client left to tell — writing the
     * attachment for them throws on a connection that is closing. The body still has to stop, and
     * every other test in this file reaches that code through {@code release} instead.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDriverWhoLogsOutStopsTheBodyTheyLeft(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESGameTestHelpers.tick(entity);
            }
            assertTrue(helper, "moving before the driver leaves",
                    entity.movement().horizontalSpeed() > 1f);

            ESPossession.onDriverGone(driver);

            assertTrue(helper, "nothing is being driven any more", ESPossession.idle());
            assertEq(helper, "and the body they left stopped", 0f,
                    entity.movement().horizontalSpeed(), 1e-4f);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(driver);
        }
        helper.succeed();
    }

    /** A request naming something the sender is not driving is ignored, not obeyed. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRequestForSomebodyElsesEntityIsIgnored(GameTestHelper helper) {
        StudioEntity mine = spawnMover(helper, new BlockPos(2, 2, 2));
        StudioEntity theirs = spawnMover(helper, new BlockPos(6, 2, 2));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, mine);
            double startZ = theirs.getZ();
            double startMineZ = mine.getZ();

            for (int i = 0; i < 10; i++) {
                ESPossession.request(driver, theirs.getId(),
                    new MoveBatch(java.util.List.of(new PossessionIntent(seq++, 1f, 0f, 0f, 0f, MoveFlags.NONE)), theirs.getX(), theirs.getY(), theirs.getZ()));
                ESGameTestHelpers.tick(theirs);
                ESGameTestHelpers.tick(mine);
            }

            assertTrue(helper, "an entity this player does not drive must not move, got "
                            + (theirs.getZ() - startZ),
                    Math.abs(theirs.getZ() - startZ) < 0.05);
            // the half that actually needs the id check: without it the misaddressed request is
            // stored against the subject this player IS driving, and drives that one instead
            assertTrue(helper, "and neither must the one they are driving, got "
                            + (mine.getZ() - startMineZ),
                    Math.abs(mine.getZ() - startMineZ) < 0.05);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Packets still in flight for the last entity do not drive the next one.
     *
     * <p>The case the id check exists for, and the only one that can tell it is there: a driver who
     * switches subjects leaves a tick or two of requests naming the old one on the wire. Without the
     * check those are accepted as the current subject's intent, so taking the controls of something
     * makes it lurch in whatever direction the previous one was going — briefly, unreproducibly, and
     * with nothing in the log.
     *
     * <p>An earlier version of this file asserted the check by sending for an entity the player had
     * never driven, which passes either way: {@code driveTick} matches on id too, so the stray
     * intent had nowhere to go. Two guards, one test, and the test was measuring the other one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStaleRequestForThePreviousSubjectIsIgnored(GameTestHelper helper) {
        StudioEntity first = spawnMover(helper, new BlockPos(2, 2, 2));
        StudioEntity second = spawnMover(helper, new BlockPos(6, 2, 2));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, first);
            ESPossession.request(driver, first.getId(),
                    new MoveBatch(java.util.List.of(new PossessionIntent(seq++, 1f, 0f, 0f, 0f, MoveFlags.NONE)), first.getX(), first.getY(), first.getZ()));

            ESPossession.possess(driver, second);   // switched, mid-flight
            double startZ = second.getZ();
            for (int i = 0; i < 10; i++) {
                // the client has not caught up yet and is still naming the old subject
                ESPossession.request(driver, first.getId(),
                    new MoveBatch(java.util.List.of(new PossessionIntent(seq++, 1f, 0f, 0f, 0f, MoveFlags.NONE)), first.getX(), first.getY(), first.getZ()));
                ESGameTestHelpers.tick(second);
            }

            assertTrue(helper, "the new subject must not inherit the old one's controls, got "
                            + (second.getZ() - startZ),
                    Math.abs(second.getZ() - startZ) < 0.05);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /**
     * Letting go stops the body.
     *
     * <p>The solver has no opinion about whether anyone is steering: an abandoned mover keeps the
     * velocity it had. Without this a released entity coasts off at walking pace with nothing left
     * to stop it — and, having been released, nothing able to.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void releasingStopsTheBodyItWasDriving(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            for (int i = 0; i < 10; i++) {
                send(driver, entity, new PossessionIntent(0, 1f, 0f, 0f, 0f, MoveFlags.JUMP));
                ESGameTestHelpers.tick(entity);
            }
            assertTrue(helper, "moving before release", entity.movement().horizontalSpeed() > 1f);

            ESPossession.release(driver);
            assertEq(helper, "stopped dead", 0f, entity.movement().horizontalSpeed(), 1e-4f);

            // and it stays stopped: no held key survived the release
            double afterZ = entity.getZ();
            for (int i = 0; i < 10; i++) {
                ESGameTestHelpers.tick(entity);
            }
            assertTrue(helper, "and did not walk on afterwards, got " + (entity.getZ() - afterZ),
                    Math.abs(entity.getZ() - afterZ) < 0.05);
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }

    /** An entity that left the world takes its driver's controls with it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityLeavingReleasesItsDriver(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            assertTrue(helper, "driving", ESPossession.isDriving(driver));

            ESPossession.onDrivenGone(entity);

            assertTrue(helper, "the driver is free again", !ESPossession.isDriving(driver));
            assertTrue(helper, "and may take something else", ESPossession.idle());
        } finally {
            dismiss(helper, driver);
        }
        helper.succeed();
    }
}
