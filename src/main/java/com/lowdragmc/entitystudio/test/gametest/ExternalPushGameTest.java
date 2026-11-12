package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Every way the world shoves a body, reaching a body an EntityStudio mover is driving.</b>
 *
 * <p>{@code EntityMovementTarget.sweep} assigns {@code deltaMovement} from the mover's own velocity
 * every tick, so anything written there from outside was overwritten before it could displace
 * anything. That was not a knockback bug — knockback was merely the one that got noticed, and it got
 * a hand-written bridge of its own. The full list, read out of the 21.1 sources rather than guessed:
 * {@code LivingEntity.knockback}, {@code FireworkRocketEntity}, {@code Explosion},
 * {@code Entity.push}, {@code updateFluidHeightAndDoFluidPushing}, {@code onInsideBubbleColumn},
 * and every block that bounces or grabs.
 *
 * <p><b>They share one mechanism</b> — a one-tick layered move — reached two ways: what the body's own
 * move meets (the blocks it stands in and lands on) is handed over where vanilla writes it
 * ({@code MovementComponent.absorbWorldPush}), and everything written between the body's ticks — a
 * current too — is read off the difference ({@code MovementComponent.absorbExternalPush}), which, for a
 * body a client is predicting, is the server's alone to decide (doc 54 §9). So what these tests are really about is that
 * the mechanism is <i>general</i>: unrelated sources, none of which the mover knows anything about, all
 * landing as a layered move, on the copies they belong to. The knockback case stayed where it was
 * ({@code MovementGameTest}), because its assertion is a comparison against a plain pig and it is now
 * that mechanism's best regression test.
 *
 * <p>⚠️ <b>Every one of these compares against a control that is driven too.</b> "The pig moved" is
 * also true of a pig that walked, fell, or was nudged by the one beside it; the only assertion worth
 * making is that the pig which was pushed went somewhere the identical pig which was not did not.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ExternalPushGameTest {

    private ExternalPushGameTest() {}

    /**
     * Two driven pigs, far enough apart not to shove each other, both settled and at rest.
     *
     * <p>⚠️ <b>Same lane.</b> Both start at z=1 with the whole of the test area's floor ahead of
     * them, because a control parked somewhere the subject's push would not have worked either
     * proves nothing — and "the control did not move" passes just as happily when the reason is a
     * wall. Measured: a control at z=5 could not be shoved at all, which made the exemption test
     * pass for the wrong reason and then fail for the right one.
     */
    private static Pig[] twoDrivenPigs(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pushed = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig control = ESGameTestHelpers.pig(helper, new BlockPos(5, 2, 1));
        MoverPrefabs.give(pushed);
        MoverPrefabs.give(control);
        // ⚠️ Settle first. absorbExternalPush has no baseline until the mover has finished one tick,
        // and deliberately so: without that guard the first tick would read the body's entire
        // existing motion as a push.
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pushed);
            ESGameTestHelpers.tick(control);
        }
        return new Pig[] {pushed, control};
    }

    private static void tickBoth(Pig[] pigs, int ticks) {
        for (int i = 0; i < ticks; i++) {
            ESGameTestHelpers.tick(pigs[0]);
            ESGameTestHelpers.tick(pigs[1]);
        }
    }

    /**
     * <b>One entity shoving another.</b> {@code Entity.push} — the most ordinary push in the game,
     * and the one that happens thousands of times a second in a crowded room.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneEntityShovingAnotherReachesADrivenBody(GameTestHelper helper) {
        Pig[] pigs = twoDrivenPigs(helper);
        double startZ = pigs[0].getZ();
        double controlZ = pigs[1].getZ();

        pigs[0].push(0.0, 0.0, 0.5);
        tickBoth(pigs, 10);

        double shoved = pigs[0].getZ() - startZ;
        double drifted = Math.abs(pigs[1].getZ() - controlZ);
        assertTrue(helper, "the shove displaced it (" + shoved + ")", shoved > 0.5);
        assertTrue(helper, "and the control did not move (" + drifted + ")", drifted < 0.1);
        helper.succeed();
    }

    /**
     * <b>An explosion.</b> Adds to {@code deltaMovement} from outside the entity's own tick, exactly
     * as a firework rocket assigns to it — one rule covers both, which is the point of the channel.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExplosionReachesADrivenBody(GameTestHelper helper) {
        Pig[] pigs = twoDrivenPigs(helper);
        double startZ = pigs[0].getZ();
        double controlZ = pigs[1].getZ();

        // written the way an explosion writes it, rather than by detonating one: a real blast would
        // also damage, set fire and break the floor, and none of that is what is under test
        pigs[0].setDeltaMovement(pigs[0].getDeltaMovement().add(0.0, 0.0, 0.6));
        tickBoth(pigs, 10);

        double blown = pigs[0].getZ() - startZ;
        assertTrue(helper, "the blast displaced it (" + blown + ")", blown > 0.5);
        assertTrue(helper, "and the control did not move", Math.abs(pigs[1].getZ() - controlZ) < 0.1);
        helper.succeed();
    }

    /**
     * <b>A push as gentle as a water current still gets through.</b>
     *
     * <p>The channel is a <i>subtraction</i>, so it needs a floor below which a difference is noise:
     * {@code LivingEntity.aiStep} zeroes any component of {@code deltaMovement} under 0.003 every
     * single tick, and that is a difference nobody made. The floor therefore has to sit above 0.003
     * and below the gentlest real push — {@code updateFluidHeightAndDoFluidPushing} adds about 0.014
     * per tick for flowing water, which is the tightest gap on the list.
     *
     * <p>Applied as a push of exactly that size rather than by building a river: the number is what
     * is under test, and a flowing-water fixture would be testing Minecraft's fluid spread instead —
     * measured, it also carried the subject nowhere in sixty ticks, so it would have been a test of
     * the fixture.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPushAsGentleAsACurrentIsNotMistakenForNoise(GameTestHelper helper) {
        Pig[] pigs = twoDrivenPigs(helper);
        double startZ = pigs[0].getZ();

        // held for a while, as a current is: one tick of 0.014 displaces a centimetre and a half
        for (int i = 0; i < 40; i++) {
            pigs[0].push(0.0, 0.0, 0.014);
            tickBoth(pigs, 1);
        }

        double carried = pigs[0].getZ() - startZ;
        assertTrue(helper, "the gentlest push on the list got through (" + carried + ")", carried > 0.3);
        helper.succeed();
    }

    /**
     * <b>A body shoved while it is running ends up running <i>and</i> shoved.</b>
     *
     * <p>The push is folded in as {@link com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode#ADDITIVE_VELOCITY}
     * rather than as an override, and this is the only situation where those two differ: an override
     * discards whatever the movement mode proposed for that tick, so a character shoved sideways
     * mid-stride would stop dead and slide. Additive is right for <i>every</i> source precisely
     * because what is absorbed is a difference — somebody who assigned a velocity has already had
     * the old one subtracted out of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aShoveDoesNotCancelTheStride(GameTestHelper helper) {
        Pig[] pigs = twoDrivenPigs(helper);
        CharacterMovementComponent runner = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(pigs[0])
                        instanceof CharacterMovementComponent m
                ? m
                : null;
        assertTrue(helper, "the runner has a mover", runner != null);

        double startX = pigs[0].getX();
        double startZ = pigs[0].getZ();
        // ⚠️ Shoved on EVERY tick, not once. A single shove costs an override exactly one tick of
        // stride, which is 0.2 blocks and hides inside any threshold worth writing — the first
        // version of this test asserted the right thing and could not tell the two apart.
        for (int i = 0; i < 12; i++) {
            runner.addInputVector(0f, 0f, 1f); // running along +Z the whole time
            pigs[0].push(0.15, 0.0, 0.0); // and shoved sideways, along +X
            tickBoth(pigs, 1);
        }

        double forward = pigs[0].getZ() - startZ;
        double sideways = pigs[0].getX() - startX;
        assertTrue(helper, "it was shoved sideways (" + sideways + ")", sideways > 0.3);
        assertTrue(helper, "and it kept running forward (" + forward + ")", forward > 0.8);
        helper.succeed();
    }

    /**
     * <b>And a body the author said is not pushed by the world is not pushed by the world.</b>
     *
     * <p>The switch exists for the things that are not physical objects in the world's sense — a
     * lift, a cutscene rig, a boss that decides for itself where it stands. Asserted against the
     * same shove that moves an ordinary one in the first test, so this cannot pass by the shove
     * having been too small.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyTheAuthorExemptedIsNotPushed(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig immovable = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig ordinary = ESGameTestHelpers.pig(helper, new BlockPos(5, 2, 1));
        CharacterMovementComponent exempt = MoverPrefabs.give(immovable, mover -> mover.setPushedByTheWorld(false));
        MoverPrefabs.give(ordinary);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(immovable);
            ESGameTestHelpers.tick(ordinary);
        }
        double immovableZ = immovable.getZ();
        double ordinaryZ = ordinary.getZ();

        immovable.push(0.0, 0.0, 0.5);
        ordinary.push(0.0, 0.0, 0.5);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(immovable);
            ESGameTestHelpers.tick(ordinary);
        }

        assertEq(helper, "nothing was queued", 0, exempt.state().layered.size());
        assertTrue(
                helper,
                "and it did not move (" + (immovable.getZ() - immovableZ) + ")",
                Math.abs(immovable.getZ() - immovableZ) < 0.1);
        assertTrue(helper, "while the identical shove moved the one that is", ordinary.getZ() - ordinaryZ > 0.5);
        helper.succeed();
    }

    /**
     * A mover that only <b>watches</b> its host must not decide the host was shoved.
     *
     * <p>Wings on a pig read the pig's velocity so the animation graph on them has something real to
     * blend; the pig is moved by its own AI and by vanilla. A watcher that absorbed pushes would be
     * queueing layered moves describing shoves it is not applying — and on the tick the mount gains
     * {@code CONTROL} those would all come true at once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverThatOnlyWatchesAbsorbsNothing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        pig.setNoAi(true);
        CharacterMovementComponent watcher =
                MoverPrefabs.give(pig, com.lowdragmc.entitystudio.runtime.entity.ESMountFlags.NONE, mover -> {});
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }

        pig.push(0.0, 0.0, 0.5);
        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(pig);
        }

        assertTrue(helper, "it really is only watching", !watcher.ownsTarget());
        // and the mechanism by which it is protected, stated rather than implied: a mover that does
        // not own what it is attached to is demoted to a proxy on the tick before the absorb runs
        assertEq(
                helper,
                "which makes it a proxy",
                com.lowdragmc.entitystudio.runtime.movement.MovementRole.SIMULATED,
                watcher.role());
        assertEq(helper, "so it queued nothing", 0, watcher.state().layered.size());
        helper.succeed();
    }

    /**
     * ⭐ <b>A client predicting its own body takes no shove from another body</b> — the server decides those, and puts
     * them on one of that client's frames (doc 54 §9). The same shove, given the copy nobody predicts, moves it.
     *
     * <p>⚠️ <b>This asserted the opposite until 2026-10-25</b>, on the reasoning that a shove the server decides is
     * written by server code, so a client-side difference cannot see one. It can: {@code Entity.push} runs on the
     * client too, from the client's copy of the other body — drawn a tenth of a second late — and the server echoes the
     * player's own velocity back to it on every hurt. In a boss fight four in five of the corrections were the two ends
     * shoving the player against two different bosses. What the body's own move meets is another matter, and every
     * copy takes that ({@link #aBubbleColumnLiftsADrivenBody}); a current is written between ticks and is the server's
     * ({@link #aCurrentIsTheServersAsEverythingBetweenTicksIs}).
     *
     * <p>⚠️ Asserted as displacement: an absorbed push is a one-tick layered move, so a list looked at afterwards is
     * empty whatever the rule — which is how a test of this once passed under both rules.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictingCopyLeavesAShoveFromAnotherBodyToTheServer(GameTestHelper helper) {
        Pig[] pigs = twoDrivenPigs(helper);
        var predicting = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(pigs[0]);
        predicting.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);
        double startZ = pigs[0].getZ();
        double controlZ = pigs[1].getZ();

        pigs[0].push(0.0, 0.0, 0.5);
        pigs[1].push(0.0, 0.0, 0.5);
        tickBoth(pigs, 10);

        assertEq(helper, "it owns the body it is driving", true, predicting.ownsTarget());
        double held = Math.abs(pigs[0].getZ() - startZ);
        double shoved = pigs[1].getZ() - controlZ;
        assertTrue(helper, "the copy nobody predicts was shoved (" + shoved + ")", shoved > 0.5);
        assertTrue(helper, "and the predicting copy was not (" + held + ")", held < 0.05);
        helper.succeed();
    }

    /**
     * <b>A current is written between the body's ticks, so it is the server's like everything else there</b> (doc 54
     * §11): it carries the copy nobody predicts, and the client steering a body does not take it from its own reading —
     * it is put on that client's frames by the server, as a blow is. ⚠️ The current was once an exception the predicting
     * copy worked out for itself, and that exception is what a replay lost — it was put on the body between frames,
     * where nothing a replay re-runs carries it.
     *
     * <p>Two lanes of real flowing water, a source at one end and the stream running down to nothing at the other, held
     * between walls so it runs one way. ⚠️ Laid as water lies once it has spread, a level a block, so the fluid's own
     * ticks find nothing to change.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCurrentIsTheServersAsEverythingBetweenTicksIs(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        int[] lanes = {1, 5};
        for (int x : lanes) {
            for (int z = -1; z <= 7; z++) {
                helper.setBlock(new BlockPos(x - 1, 2, z), net.minecraft.world.level.block.Blocks.STONE);
                helper.setBlock(new BlockPos(x + 1, 2, z), net.minecraft.world.level.block.Blocks.STONE);
            }
            helper.setBlock(new BlockPos(x, 2, -1), net.minecraft.world.level.block.Blocks.STONE);
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(
                        new BlockPos(x, 2, z),
                        net.minecraft.world.level.block.Blocks.WATER
                                .defaultBlockState()
                                .setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, z));
            }
        }
        Pig[] pigs = new Pig[lanes.length];
        for (int i = 0; i < lanes.length; i++) {
            pigs[i] = ESGameTestHelpers.pig(helper, new BlockPos(lanes[i], 2, 2));
            pigs[i].setNoAi(true); // a pig's own float goal jumps it in water
            MoverPrefabs.give(pigs[i]);
        }
        // ⚠️ Predicting from the first tick: a copy settled as the server's takes the current while it settles, and
        // the way that leaves it with reads afterwards as carried by its own reading (measured: 0.129).
        var predicting = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(pigs[0]);
        predicting.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);
        double predictingZ = pigs[0].getZ();
        tickBoth(pigs, 3);
        double serverZ = pigs[1].getZ();

        tickBoth(pigs, 40);

        double carried = Math.abs(pigs[0].getZ() - predictingZ);
        double carriedOnTheServer = pigs[1].getZ() - serverZ;
        assertTrue(
                helper,
                "the current carried the copy nobody predicts (" + carriedOnTheServer + ")",
                carriedOnTheServer > 0.3);
        assertTrue(helper, "and not the predicting copy, by its own reading (" + carried + ")", carried < 0.05);
        helper.succeed();
    }

    /**
     * ⭐ <b>A shove the server decides for a body a client steers lands on a frame that client has not run</b> —
     * Unreal's {@code Schedule Layered Move (Authority)}: three past the newest request the client sent, with no round
     * trip to wait on here, and not on the frame after it was shoved as it would on a body nobody steers. The client is
     * sent the same frame, so both ends run it there and neither is corrected.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShoveOnABodyAClientSteersLandsOnAFrameThatClientHasNotRun(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        try {
            net.minecraft.world.phys.Vec3 at =
                    net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
            player.setPos(at.x, at.y, at.z);
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(player));
            var stream = mover.prediction();
            for (int seq = 1; seq <= 3; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
            }
            // the client is two requests further on than the server has run
            stream.receive(request(4, player, mover));
            stream.receive(request(5, player, mover));
            double startZ = player.getZ();

            player.push(0.0, 0.0, 0.5);
            for (int frame = 4; frame <= 7; frame++) {
                stream.tick(mover);
                assertEq(helper, "frame " + frame + " ran", frame, stream.lastAppliedSeq());
                assertTrue(
                        helper,
                        "and the shove waited (" + (player.getZ() - startZ) + ")",
                        Math.abs(player.getZ() - startZ) < 0.05);
                stream.receive(request(frame + 2, player, mover));
            }
            stream.tick(mover);
            assertEq(helper, "frame 8 ran", 8, stream.lastAppliedSeq());
            assertTrue(
                    helper,
                    "and on it the shove landed, five heard + three (" + (player.getZ() - startZ) + ")",
                    player.getZ() - startZ > 0.3);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>With requests waiting on the server, a shove still lands on a frame the client has not run.</b> The waiting
     * ones are frames the client ran already — six to ten of them after a stall (doc 54 §14). The bound that keeps a
     * client from pushing its blows away was counted from the frame the server had run and fell among them, so every
     * shove in those seconds reached the client late.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShoveOnABodyWithRequestsWaitingLandsPastThem(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        try {
            net.minecraft.world.phys.Vec3 at =
                    net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
            player.setPos(at.x, at.y, at.z);
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(player));
            var stream = mover.prediction();
            for (int seq = 1; seq <= 3; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
            }
            // a stall: ten more of the client's frames waiting, which the client has run
            for (int seq = 4; seq <= 13; seq++) {
                stream.receive(request(seq, player, mover));
            }
            double startZ = player.getZ();

            player.push(0.0, 0.0, 0.5);
            int next = 14;
            while (stream.lastAppliedSeq() < 16) {
                stream.tick(mover);
                if (stream.lastAppliedSeq() < 16) {
                    assertTrue(
                            helper,
                            "by frame " + stream.lastAppliedSeq() + " the shove waited (" + (player.getZ() - startZ)
                                    + ")",
                            Math.abs(player.getZ() - startZ) < 0.05);
                }
                stream.receive(request(next++, player, mover));
            }
            stream.tick(mover);
            assertTrue(
                    helper,
                    "and it landed, thirteen heard + three (" + (player.getZ() - startZ) + ")",
                    player.getZ() - startZ > 0.3);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A client that sends its moves far ahead still takes its shove soon</b> — at most Unreal's 0.3 s past the frame
     * the server runs and another 0.3 s of the requests waiting, not past all of them: a client that kept its buffer full
     * would otherwise run seconds of its own path unshoved first (doc 54 §14, review).
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShoveOnABodyFarAheadLandsWithinTheBound(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        try {
            net.minecraft.world.phys.Vec3 at =
                    net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
            player.setPos(at.x, at.y, at.z);
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(player));
            var stream = mover.prediction();
            for (int seq = 1; seq <= 3; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
            }
            for (int seq = 4; seq <= 23; seq++) {
                stream.receive(request(seq, player, mover));
            }
            double startZ = player.getZ();

            // felt on the tick that takes frame 4: 4 + six of the nineteen waiting + six, not twenty-three heard +
            // three
            player.push(0.0, 0.0, 0.5);
            int next = 24;
            while (stream.lastAppliedSeq() < 16) {
                stream.tick(mover);
                if (stream.lastAppliedSeq() < 16) {
                    assertTrue(
                            helper,
                            "by frame " + stream.lastAppliedSeq() + " the shove waited (" + (player.getZ() - startZ)
                                    + ")",
                            Math.abs(player.getZ() - startZ) < 0.05);
                }
                stream.receive(request(next++, player, mover));
            }
            stream.tick(mover);
            assertTrue(
                    helper,
                    "and it landed on frame 16 (" + (player.getZ() - startZ) + ")",
                    player.getZ() - startZ > 0.3);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A shove on a body whose client has gone quiet waits for that client's frames</b> — the server stands the body
     * on the last of them while it is silent, so the shove lands on the frame the client will run next, not on this copy
     * alone at once. Taken at once, a client that stalled as the boss came up was never told and was corrected two
     * blocks when it spoke again (doc 54 §14).
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShoveOnABodyWhoseClientWentQuietWaitsForItsFrames(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        try {
            net.minecraft.world.phys.Vec3 at =
                    net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
            player.setPos(at.x, at.y, at.z);
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(player));
            var stream = mover.prediction();
            for (int seq = 1; seq <= 3; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
            }
            for (int i = 0; i < 12; i++) { // a client stalled past the silence the server waits out
                stream.tick(mover);
            }
            assertTrue(helper, "the server has stopped waiting for it", stream.isStopped());
            double startZ = player.getZ();

            player.push(0.0, 0.0, 0.5);
            for (int i = 0; i < 3; i++) {
                stream.tick(mover);
            }
            assertTrue(
                    helper,
                    "the shove waited through the silence (" + (player.getZ() - startZ) + ")",
                    Math.abs(player.getZ() - startZ) < 0.05);
            for (int seq = 4; seq <= 5; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
                assertTrue(
                        helper,
                        "and through frame " + seq + " (" + (player.getZ() - startZ) + ")",
                        Math.abs(player.getZ() - startZ) < 0.05);
            }
            stream.receive(request(6, player, mover));
            stream.tick(mover);
            assertTrue(
                    helper,
                    "and landed on frame 6, three heard + three (" + (player.getZ() - startZ) + ")",
                    player.getZ() - startZ > 0.3);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>Of the shoves felt while its client is quiet, one lands</b>: the body stands still, so each is felt from rest
     * and all would land on the same frame summed — three blows, three times the knockback nobody dealt (review,
     * doc 54 §14.1). One shove here moves it about half a block on its frame; three summed would be about one and a half.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClientGoneQuietTakesOneShoveForTheSilence(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        try {
            net.minecraft.world.phys.Vec3 at =
                    net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
            player.setPos(at.x, at.y, at.z);
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(player));
            var stream = mover.prediction();
            for (int seq = 1; seq <= 3; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
            }
            for (int i = 0; i < 12; i++) {
                stream.tick(mover);
            }
            assertTrue(helper, "the server has stopped waiting for it", stream.isStopped());
            double startZ = player.getZ();

            for (int i = 0; i < 3; i++) { // three blows, on three silent ticks
                player.push(0.0, 0.0, 0.5);
                stream.tick(mover);
            }
            for (int seq = 4; seq <= 6; seq++) {
                stream.receive(request(seq, player, mover));
                stream.tick(mover);
            }
            double moved = player.getZ() - startZ;
            assertTrue(helper, "a shove landed (" + moved + ")", moved > 0.3);
            assertTrue(helper, "one, not three summed (" + moved + ")", moved < 0.8);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** A request that asks for nothing, with a claim that agrees with the server: nothing here is about correcting. */
    private static com.lowdragmc.entitystudio.runtime.movement.MoveBatch request(
            int seq, net.minecraft.world.entity.Entity body, CharacterMovementComponent mover) {
        var state = mover.state();
        return new com.lowdragmc.entitystudio.runtime.movement.MoveBatch(
                1,
                java.util.List.of(new com.lowdragmc.entitystudio.core.movement.MoveIntent(seq)),
                body.getX(),
                body.getY(),
                body.getZ(),
                state.yaw,
                state.modeId,
                com.lowdragmc.entitystudio.runtime.movement.MoveBatch.trackOf(state),
                com.lowdragmc.entitystudio.runtime.movement.MoveBatch.modifiersOf(state));
    }

    /**
     * <b>A copy that is told the answer does not invent one.</b>
     *
     * <p>The other side of the same predicate, and the one that has to stay: a proxy is drawn from
     * the server's frames, which write its {@code deltaMovement} every tick, so it would read every
     * one of them as a shove and push itself. {@code MovementRole.simulates()} is the whole condition
     * — "does this copy run the solver" — where it once was "is this copy the server", which excluded
     * the predicting client from the bubble column too; which shoves a predicting copy takes is now a
     * question of where they come from ({@link #aPredictingCopyLeavesAShoveFromAnotherBodyToTheServer}).
     *
     * <p>And a shove that reaches a proxy from this side moves it nowhere: the shove is the server's
     * to apply, and it arrives in the frames.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyDoesNotAbsorbItsOwnReadings(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        pig.setNoAi(true);
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }
        mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.SIMULATED);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "a proxy of the body it drives is drawn from the server's frames", mover.isInterpolating());

        // what the server says, frame after frame: standing where it is, moving at a walk — every
        // one of those frames writes the walk into deltaMovement, which is what a proxy that
        // absorbed its own readings would take for a shove and add again
        net.minecraft.world.phys.Vec3 at = pig.position();
        long base = ESGameTestHelpers.clearFrame(pig.level());
        com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline timeline = null;
        for (int n = 0; n < 8; n++) {
            timeline = ESGameTestHelpers.tellProxy(mover, pig.level(), base + n, said -> {
                said.setLocationWorld(at.x, at.y, at.z);
                said.velocity.set(0f, 0f, 2f);
            });
        }
        pig.push(0.0, 0.0, 0.5); // and a shove from this side, which is not this side's to apply
        for (int i = 0; i < 5; i++) {
            timeline.advance();
            ESGameTestHelpers.tick(pig);
        }

        assertTrue(
                helper,
                "a proxy replays what it is told rather than working it out",
                !mover.role().simulates());
        assertEq(helper, "it is where the server says, shoved or not", (float) at.z, (float) pig.getZ(), 1e-6f);
        assertEq(
                helper,
                "and its velocity is the server's, not that plus its own readings",
                2f,
                mover.state().velocity.z,
                1e-6f);
        helper.succeed();
    }

    /**
     * <b>A bubble column lifts a driven body.</b>
     *
     * <p>The reported bug, and a different channel from every other test in this file. Knockback, an
     * explosion and one entity shoving another all write {@code deltaMovement} <i>between</i> ticks,
     * where {@code absorbExternalPush} sees them. A block writes it from <b>inside</b> the mover's own
     * {@code Entity.move} — {@code checkInsideBlocks} — where the baseline taken afterwards recorded
     * the shove as the mover's own work and swallowed it. So the whole family of blocks that push
     * (bubble columns, honey, cobweb, berry bushes) reached a driven body not at all, while
     * everything in a straight line above this passed.
     *
     * <p>{@code EntityMixin} brackets that one method and hands the difference to
     * {@code MovementComponent.absorbWorldPush}. Asserted as displacement rather than as a queued
     * move: an absorbed push is a one-tick layered move, so a list checked afterwards is empty
     * whatever the answer — which is exactly how the old prediction test managed to pass under both
     * rules.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBubbleColumnLiftsADrivenBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        BlockPos soul = new BlockPos(1, 2, 1);
        // ⚠️ The column block placed directly, not soul sand under water. Vanilla forms one through
        // BubbleColumnBlock.updateColumn on a neighbour update, and a structure built with setBlock
        // does not run that path — the water simply stayed water and the first version of this test
        // measured a pig sinking in a pond. What is under test is the push, not the formation.
        helper.setBlock(soul, net.minecraft.world.level.block.Blocks.SOUL_SAND);
        for (int y = 1; y <= 4; y++) {
            helper.setBlock(
                    soul.above(y),
                    net.minecraft.world.level.block.Blocks.BUBBLE_COLUMN
                            .defaultBlockState()
                            .setValue(net.minecraft.world.level.block.BubbleColumnBlock.DRAG_DOWN, false));
        }
        Pig pig = ESGameTestHelpers.pig(helper, soul.above(2));
        pig.setNoAi(true);
        MoverPrefabs.give(pig);
        double startY = pig.getY();

        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(pig);
        }

        double lifted = pig.getY() - startY;
        assertTrue(helper, "the column carried it up (" + lifted + ")", lifted > 0.5);
        helper.succeed();
    }
}
