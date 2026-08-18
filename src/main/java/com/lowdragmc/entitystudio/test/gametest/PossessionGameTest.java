package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.control.ESPossession;
import com.lowdragmc.entitystudio.runtime.control.PossessionIntent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementProfiles;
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

    private static void buildFloor(GameTestHelper helper) {
        for (int x = -2; x <= 10; x++) {
            for (int z = -2; z <= 14; z++) {
                helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
            }
        }
    }

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        MovementProfiles.registerDefaults();
        buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        entity.setMovementProfile(MovementProfiles.HUMANOID);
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
    private static ServerPlayer mockDriver(GameTestHelper helper) {
        return helper.makeMockServerPlayerInLevel();
    }

    private static void dismiss(GameTestHelper helper, ServerPlayer driver) {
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
        buildFloor(helper);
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
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(1f, 0f, 90f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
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
     * packets added up, a client sending at frame rate would move faster than one sending at tick
     * rate, which is the oldest cheat in multiplayer movement and one nobody would see in testing
     * because every test sends exactly once.
     *
     * <p>Asserted as "press then release in the same tick does not move", because that is the case
     * the two designs actually disagree about: with accumulation the release adds zero and the press
     * still counts, and with clamping to 1 a doubled push is indistinguishable from a single one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLastRequestOfATickIsTheOneThatCounts(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(4, 2, 4));
        ServerPlayer driver = mockDriver(helper);
        try {
            ESPossession.possess(driver, entity);
            double startZ = entity.getZ();

            for (int i = 0; i < 10; i++) {
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESPossession.request(driver, entity.getId(), PossessionIntent.NONE);
                ESPossession.driveBeforeTick(entity);
                entity.tick();
            }

            assertTrue(helper, "a key released in the same tick must not still move it, got "
                            + (entity.getZ() - startZ),
                    Math.abs(entity.getZ() - startZ) < 0.05);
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
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(0f, 1f, 0f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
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
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
            }
            assertTrue(helper, "moving while the driver is talking",
                    entity.movement().horizontalSpeed() > 1f);

            // the client says nothing at all from here on
            for (int i = 0; i < 30; i++) {
                ESPossession.driveBeforeTick(entity);
                entity.tick();
            }

            assertEq(helper, "and stops when it stops", 0f, entity.movement().horizontalSpeed(), 1e-4f);
            assertTrue(helper, "but is still theirs to drive when they come back",
                    ESPossession.isDriving(driver));

            double resumedZ = entity.getZ();
            for (int i = 0; i < 10; i++) {
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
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
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(Float.NaN, 1e9f, Float.NaN, 1e9f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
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
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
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
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(theirs);
                ESPossession.driveBeforeTick(mine);
                theirs.tick();
                mine.tick();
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
     * never driven, which passes either way: {@code driveBeforeTick} matches on id too, so the stray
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
                    new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));

            ESPossession.possess(driver, second);   // switched, mid-flight
            double startZ = second.getZ();
            for (int i = 0; i < 10; i++) {
                // the client has not caught up yet and is still naming the old subject
                ESPossession.request(driver, first.getId(),
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.NONE));
                ESPossession.driveBeforeTick(second);
                second.tick();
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
                ESPossession.request(driver, entity.getId(),
                        new PossessionIntent(1f, 0f, 0f, 0f, MoveFlags.JUMP));
                ESPossession.driveBeforeTick(entity);
                entity.tick();
            }
            assertTrue(helper, "moving before release", entity.movement().horizontalSpeed() > 1f);

            ESPossession.release(driver);
            assertEq(helper, "stopped dead", 0f, entity.movement().horizontalSpeed(), 1e-4f);

            // and it stays stopped: no held key survived the release
            double afterZ = entity.getZ();
            for (int i = 0; i < 10; i++) {
                entity.tick();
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
