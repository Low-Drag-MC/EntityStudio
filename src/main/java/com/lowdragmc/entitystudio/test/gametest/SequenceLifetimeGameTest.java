package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * What becomes of a playback when the things it plays on come and go under it: a player who leaves its level, who is
 * told of it, and the level itself going.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequenceLifetimeGameTest {

    /** Its own batch: a mock player in the level is somebody for every other test's mobs to look at. */
    private static final String BATCH = "sequence_lifetime";

    /** And one more of its own: it ends everything that plays in the level, whoever started it. */
    private static final String UNLOAD_BATCH = "sequence_unload";

    private static final double NEAR = 1e-3;

    private SequenceLifetimeGameTest() {}

    private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 0f, 0f);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /**
     * A player a sequence moves who goes to another dimension is the same body in another level, where the sequence's
     * marks are nowhere: the sequence lets go of them, moves them no more, and does not put them "back" there.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayerGoneToAnotherDimensionIsLeftAloneThere(GameTestHelper helper) {
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 2, 0)));
        ServerPlayer player = player(helper, at);
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role(
                        "body",
                        tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 1f)
                                .at(4f, 0f, 0f, 2f)
                                .whenFinished(SequenceTrack.WhenFinished.RESTORE)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("body", player)
                .origin(at, 0f)
                .start();
        assertTrue(helper, "put on its mark", player.position().distanceTo(at.add(0, 0, 1)) < NEAR);
        assertTrue(helper, "and the sequence's", playing.holds(player) && Sequences.holds(player));
        Vec3 there = new Vec3(0.5, 200, 0.5);
        helper.runAfterDelay(2, () -> player.teleportTo(nether, there.x, there.y, there.z, 0f, 0f));
        helper.runAfterDelay(6, () -> {
            try {
                assertTrue(helper, "gone", player.level() == nether);
                assertTrue(
                        helper,
                        "⭐ not put at the sequence's marks there: " + player.position(),
                        player.position().distanceTo(there) < NEAR);
                assertTrue(helper, "⭐ nor the sequence's any more", !playing.holds(player) && !Sequences.holds(player));
                assertTrue(helper, "its slot is nobody for now", playing.entity("body") == null);
                playing.stop();
                assertTrue(
                        helper,
                        "⭐ nor put back where it stood, which is a place of the level it left: " + player.position(),
                        player.level() == nether && player.position().distanceTo(there) < NEAR);
            } finally {
                leave(helper, player);
            }
            helper.succeed();
        });
    }

    /**
     * Whoever stands by a body a sequence plays on is told of it, wherever the sequence is laid out from — played on a
     * body with no origin said, that is the level's own zero, near nobody. And one who leaves is told again on coming
     * back: forgotten as told.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whoeverStandsByABodyOfASequenceIsToldOfIt(GameTestHelper helper) {
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 2, 0)));
        ServerPlayer watcher = player(helper, at);
        Pig body = pig(helper, new BlockPos(1, 2, 1));
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("body", tracks -> tracks.event(4f, "late"))
                .build();
        SequencePlayer nowhere = Sequences.play(helper.getLevel(), sequence).start();
        SequencePlayer onBody =
                Sequences.play(helper.getLevel(), sequence).bind("body", body).start();
        try {
            assertTrue(
                    helper, "the level's zero is far from here, or this says nothing", at.distanceTo(Vec3.ZERO) > 1000);
            assertTrue(
                    helper, "one with nobody near it is told to nobody", !nowhere.wasToldForTests(watcher.getUUID()));
            assertTrue(
                    helper, "⭐ told of the one on the body they stand by", onBody.wasToldForTests(watcher.getUUID()));
        } finally {
            leave(helper, watcher);
        }
        assertTrue(helper, "⭐ gone, they are no longer one who was told", !onBody.wasToldForTests(watcher.getUUID()));
        nowhere.stop();
        onBody.stop();
        helper.succeed();
    }

    /**
     * A level going ends everything that plays in it, as stopped: bodies put back and their own again. And whatever a
     * listener plays on being told so is ended too — it would hold its bodies in a level that is gone.
     */
    @GameTest(template = "empty", batch = UNLOAD_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLevelGoingEndsWhatPlaysInItAndWhateverThatPlaysInTurn(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        body.setNoAi(false);
        Vec3 from = body.position();
        Sequence sequence = Sequence.builder()
                .duration(30f)
                .role(
                        "body",
                        tracks -> tracks.transform(
                                keys -> keys.at(0f, 1f, 0f, 1f).whenFinished(SequenceTrack.WhenFinished.RESTORE)))
                .build();
        List<Boolean> finished = new ArrayList<>();
        List<SequencePlayer> played = new ArrayList<>();
        playAgainWhenStopped(helper, sequence, body, from, finished, played);
        assertTrue(helper, "playing, the body moved and held", body.position().distanceTo(from) > 1 && body.isNoAi());

        Sequences.unload(helper.getLevel());

        assertEq(helper, "⭐ the one playing and the two it led to, each told it was stopped", 3, finished.size());
        assertTrue(helper, "none of them played out", !finished.contains(true));
        for (SequencePlayer each : played) {
            assertTrue(helper, "⭐ every one of them over", each.isFinished());
        }
        assertTrue(
                helper,
                "⭐ nothing left playing",
                Sequences.playing(helper.getLevel()).isEmpty());
        assertTrue(helper, "⭐ the body its own again", !body.isNoAi() && !Sequences.holds(body));
        assertTrue(
                helper,
                "and where it stood: " + body.position(),
                body.position().distanceTo(from) < NEAR);
        helper.succeed();
    }

    /** Plays {@code sequence}, and when told it was stopped plays it again — twice over, then lets it be. */
    private static void playAgainWhenStopped(
            GameTestHelper helper,
            Sequence sequence,
            Pig body,
            Vec3 from,
            List<Boolean> finished,
            List<SequencePlayer> played) {
        played.add(Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .origin(from, 0f)
                .onFinished(completed -> {
                    finished.add(completed);
                    if (played.size() < 3) {
                        playAgainWhenStopped(helper, sequence, body, from, finished, played);
                    }
                })
                .start());
    }
}
