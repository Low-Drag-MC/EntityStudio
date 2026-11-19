package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The editor's preview played on bodies of the level (doc 69 §18): a role cast with one is previewed on it, and the
 * body is put back where it stood when the preview lets go of it.
 *
 * <p>The server's half, asked as the editor's packet asks it. Everything stays within two blocks of the structure's
 * corner — the player faces along z, so the preview is laid out four blocks that way, and the keys bring the bodies
 * back towards the corner from there: further out they would stand in the next test's block, and be discarded when
 * that test succeeds.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequencePreviewGameTest {

    /** Its own batch: a mock player in the level is somebody for every other test's mobs to look at. */
    private static final String BATCH = "sequence_preview";

    private static final double NEAR = 1e-3;

    private SequencePreviewGameTest() {}

    /**
     * A role with a key that puts its body {@code back} blocks short of where the preview is laid out, turned a
     * quarter from the way the preview faces.
     */
    private static Sequence.Builder role(Sequence.Builder builder, String name, float back) {
        return builder.role(name, tracks -> tracks.transform(keys -> at(keys, back)));
    }

    private static void at(TransformTrack.Builder keys, float back) {
        keys.at(0f, 0f, 0f, -back).facing(0f, 90f, 0f);
    }

    /**
     * A role cast with a body of the level is previewed on that body: it fills the slot and is moved where the
     * sequence has it. Shown again — an edit, the same cast — it is the same casting; and with the preview closed the
     * body is back where it stood before it was ever cast, not where the last showing found it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRoleCastWithABodyOfTheLevelIsPreviewedOnItAndTheBodyIsPutBack(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        float faced = body.getYRot();
        Sequence sequence = role(Sequence.builder().duration(2f), "body", 2f).build();
        UUID slot = sequence.binding("body").id();
        Map<UUID, UUID> cast = Map.of(slot, body.getUUID());

        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false, cast);
        assertTrue(helper, "shown", shown != null && !shown.isFinished());
        assertTrue(helper, "⭐ the body cast fills the slot", shown.entity("body") == body);
        assertEq(
                helper,
                "⭐ and the answer says the slot plays on its cast",
                Set.of(slot),
                SequencePreviews.castOf(player));
        Vec3 mark = shown.origin().toLevel(0f, 0f, -2f);
        assertTrue(
                helper,
                "⭐ moved where the sequence has it: " + body.position() + " for " + mark,
                body.position().distanceTo(mark) < NEAR && stood.distanceTo(mark) > 0.5);
        assertTrue(
                helper,
                "and turned as the sequence has it, a quarter from the way it is laid out: " + body.getYRot() + " for "
                        + (shown.origin().yaw() + 90f) + ", from " + faced,
                Math.abs(Mth.wrapDegrees(body.getYRot() - shown.origin().yaw() - 90f)) < 0.01f
                        && Math.abs(Mth.wrapDegrees(body.getYRot() - faced)) > 45f);

        SequencePlayer again = SequencePreviews.show(player, sequence, 1f, false, cast);
        assertTrue(helper, "shown again, afresh", again != null && again != shown && shown.isFinished());
        assertTrue(helper, "on the same body", again.entity("body") == body);

        SequencePreviews.close(player);
        assertTrue(helper, "over", again.isFinished());
        assertTrue(
                helper,
                "⭐ the body is back where it stood before it was cast: " + body.position() + " for " + stood,
                body.position().distanceTo(stood) < NEAR);
        assertEq(helper, "⭐ facing as it faced", faced, body.getYRot(), 0.01f);
        assertTrue(
                helper,
                "nobody is cast with no preview",
                SequencePreviews.castOf(player).isEmpty());
        leave(helper, player, body);
        helper.succeed();
    }

    /**
     * Cast no longer — the editor sends the sequence again without it — a body is let go of and put back at once,
     * with the preview still showing and its slot now nobody's.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyCastNoLongerIsPutBackWhileThePreviewGoesOn(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        Sequence sequence = role(Sequence.builder().duration(2f), "body", 2f).build();
        UUID slot = sequence.binding("body").id();

        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false, Map.of(slot, body.getUUID()));
        assertTrue(helper, "cast and moved", shown != null && body.position().distanceTo(stood) > 0.5);

        SequencePlayer without = SequencePreviews.show(player, sequence, 0.5f, false, Map.of());
        assertTrue(helper, "still showing", without != null && !without.isFinished());
        assertTrue(helper, "⭐ the slot is nobody's", without.entity("body") == null);
        assertTrue(
                helper,
                "⭐ and the body is back where it stood: " + body.position() + " for " + stood,
                body.position().distanceTo(stood) < NEAR);
        assertTrue(
                helper,
                "the answer says nobody is cast",
                SequencePreviews.castOf(player).isEmpty());
        SequencePreviews.close(player);
        leave(helper, player, body);
        helper.succeed();
    }

    /**
     * Who may be cast: a body that is not there is not, and its slot plays as if nobody were asked for; a body fills
     * one role only, the first that asks for it; the player whose preview it is may be cast, and is put back as any
     * body is; another player may not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCastThatIsNotThereOrTakenOrAnotherPlayerIsPreviewedWithout(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ServerPlayer other = player(helper);
        Vec3 stoodPlayer = player.position();
        Pig body = pig(helper, 1, 1);
        Sequence.Builder builder = Sequence.builder().duration(2f);
        // in the order they are asked: the sequence's own
        role(builder, "gone", 1f);
        role(builder, "first", 2f);
        role(builder, "second", 3f);
        role(builder, "self", 3.5f);
        role(builder, "stranger", 1f);
        Sequence sequence = builder.build();
        Map<UUID, UUID> cast = new HashMap<>();
        cast.put(sequence.binding("gone").id(), UUID.randomUUID());
        cast.put(sequence.binding("first").id(), body.getUUID());
        cast.put(sequence.binding("second").id(), body.getUUID());
        cast.put(sequence.binding("self").id(), player.getUUID());
        cast.put(sequence.binding("stranger").id(), other.getUUID());

        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false, cast);
        assertTrue(helper, "shown", shown != null && !shown.isFinished());
        assertTrue(helper, "⭐ a body that is not there fills nothing", shown.entity("gone") == null);
        assertTrue(
                helper,
                "⭐ a body fills the first role that asks for it, and no second",
                shown.entity("first") == body && shown.entity("second") == null);
        assertTrue(helper, "⭐ the player whose preview it is may be cast", shown.entity("self") == player);
        assertTrue(helper, "⭐ another player may not", shown.entity("stranger") == null);
        assertEq(
                helper,
                "the answer names the two that were",
                Set.of(sequence.binding("first").id(), sequence.binding("self").id()),
                SequencePreviews.castOf(player));
        assertTrue(helper, "the player was moved by it", player.position().distanceTo(stoodPlayer) > 0.2);

        SequencePreviews.close(player);
        assertTrue(
                helper,
                "⭐ and is put back as any body is: " + player.position() + " for " + stoodPlayer,
                player.position().distanceTo(stoodPlayer) < NEAR);
        helper.getLevel().getServer().getPlayerList().remove(other);
        leave(helper, player, body);
        helper.succeed();
    }

    /**
     * An asking that comes to nothing — here a player who may not preview, as one whose operator's rights were taken
     * mid-edit; a sequence that cannot be read comes to the same — ends what the player was being shown: the editor
     * takes the refusal as its preview being over and says no more, so nothing else would let the bodies go.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAskingRefusedLetsGoOfWhatWasShownBefore(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        Sequence sequence = role(Sequence.builder().duration(2f), "body", 2f).build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());

        // shown by the server's own hand: a test's player is no operator, and could not ask for it
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false, cast);
        assertTrue(helper, "cast and moved", shown != null && body.position().distanceTo(stood) > 0.5);

        SequencePlayer asked = SequencePreviews.ask(player, SequenceCodec.write(sequence), 0.5f, false, cast);
        assertTrue(helper, "the asking is refused: a test's player may not preview", asked == null);
        assertTrue(helper, "⭐ what was showing is over", shown.isFinished());
        assertTrue(
                helper,
                "⭐ and its body is back where it stood: " + body.position() + " for " + stood,
                body.position().distanceTo(stood) < NEAR);
        assertTrue(
                helper,
                "nothing is left of the preview",
                SequencePreviews.castOf(player).isEmpty());
        leave(helper, player, body);
        helper.succeed();
    }

    /**
     * A body is in one preview at a time: cast in one player's, it is refused another's — two would each move it, and
     * each put it back where the other had it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyCastInOnePreviewIsRefusedAnother(GameTestHelper helper) {
        ServerPlayer first = player(helper);
        ServerPlayer second = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        Sequence sequence = role(Sequence.builder().duration(2f), "body", 2f).build();
        Sequence other = role(Sequence.builder().duration(2f), "body", 3f).build();

        SequencePlayer shown = SequencePreviews.show(
                first, sequence, 0.5f, false, Map.of(sequence.binding("body").id(), body.getUUID()));
        assertTrue(helper, "cast in the first", shown != null && shown.entity("body") == body);
        Vec3 mark = body.position();

        SequencePlayer theirs = SequencePreviews.show(
                second, other, 0.5f, false, Map.of(other.binding("body").id(), body.getUUID()));
        assertTrue(helper, "the second is shown", theirs != null && !theirs.isFinished());
        assertTrue(
                helper,
                "⭐ without the body the first has",
                theirs.entity("body") == null && SequencePreviews.castOf(second).isEmpty());
        assertTrue(helper, "which stays on the first's mark", body.position().distanceTo(mark) < NEAR);

        SequencePreviews.close(second);
        assertTrue(
                helper,
                "⭐ the second's closing moves nothing of the first's",
                body.position().distanceTo(mark) < NEAR && shown.entity("body") == body && !shown.isFinished());
        SequencePreviews.close(first);
        assertTrue(helper, "the first's puts it back", body.position().distanceTo(stood) < NEAR);
        helper.getLevel().getServer().getPlayerList().remove(second);
        leave(helper, first, body);
        helper.succeed();
    }

    /**
     * A role that names a prefab is stood in for until it is cast: cast, its stand-in is taken away and the body of
     * the level fills the slot; cast no longer, a stand-in is there again. And a stand-in is nobody to cast a role
     * with: it is the preview's own, there for the preview alone.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRoleIsStoodInForUntilItIsCastAndAStandInIsNobodyToCast(GameTestHelper helper) {
        BuiltInPrefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("body", STAND_IN.toString(), tracks -> tracks.transform(keys -> at(keys, 2f)))
                .build();
        UUID slot = sequence.binding("body").id();

        SequencePlayer plain = SequencePreviews.show(player, sequence, 0.5f, false, Map.of());
        Entity standIn = plain == null ? null : plain.entity("body");
        assertTrue(helper, "⭐ not cast, the role is stood in for", standIn != null && standIn != body);
        assertEq(
                helper,
                "and the answer names the stand-in",
                Set.of(standIn.getId()),
                SequencePreviews.standInsOf(player));

        SequencePlayer cast = SequencePreviews.show(player, sequence, 0.5f, false, Map.of(slot, body.getUUID()));
        assertTrue(helper, "⭐ cast, the body of the level fills the slot", cast != null && cast.entity("body") == body);
        assertTrue(
                helper,
                "⭐ and the stand-in is taken away",
                standIn.isRemoved() && SequencePreviews.standInsOf(player).isEmpty());

        SequencePlayer again = SequencePreviews.show(player, sequence, 0.5f, false, Map.of());
        Entity second = again == null ? null : again.entity("body");
        assertTrue(
                helper,
                "⭐ cast no longer, a stand-in is there again",
                second != null && second != body && second != standIn && second.isAlive());
        assertTrue(
                helper, "and the body is back where it stood", body.position().distanceTo(stood) < NEAR);

        SequencePlayer refused = SequencePreviews.show(player, sequence, 0.5f, false, Map.of(slot, second.getUUID()));
        assertTrue(
                helper,
                "⭐ a stand-in is nobody to cast the role with",
                refused != null && SequencePreviews.castOf(player).isEmpty());
        assertTrue(
                helper,
                "the role is stood in for as before, by the same stand-in",
                refused.entity("body") == second && second.isAlive());

        SequencePreviews.close(player);
        assertTrue(helper, "closed, the stand-in goes", second.isRemoved());
        leave(helper, player, body);
        helper.succeed();
    }

    /**
     * A preview nobody closed — its player gone from the server, or gone to another dimension — is over all the same:
     * the body cast in it is put back, and its stand-in is not left standing in the level. Respawned where the preview
     * is, its player has it still.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPreviewNobodyClosedEndsWithItsPlayerGoingAndPutsEverythingBack(GameTestHelper helper) {
        BuiltInPrefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("cast", tracks -> tracks.transform(keys -> at(keys, 2f)))
                .role("stood", STAND_IN.toString(), tracks -> tracks.transform(keys -> at(keys, 3f)))
                .build();
        UUID slot = sequence.binding("cast").id();
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        for (boolean loggedOut : new boolean[] {false, true}) {
            String how = loggedOut ? "gone from the server: " : "gone to another dimension: ";
            ServerPlayer player = player(helper);
            Pig body = pig(helper, 1, 1);
            Vec3 stood = body.position();
            SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false, Map.of(slot, body.getUUID()));
            Entity standIn = shown == null ? null : shown.entity("stood");
            assertTrue(helper, how + "shown, cast and stood in for", standIn != null && shown.entity("cast") == body);
            assertTrue(helper, how + "the body moved", body.position().distanceTo(stood) > 0.5);

            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerRespawnEvent(player, false));
            assertTrue(helper, how + "respawned where it is shown, it is still shown", !shown.isFinished());

            if (loggedOut) {
                helper.getLevel().getServer().getPlayerList().remove(player);
            } else {
                player.teleportTo(nether, 0.5, 200, 0.5, 0f, 0f);
            }
            assertTrue(helper, how + "⭐ over", shown.isFinished());
            assertTrue(
                    helper,
                    how + "⭐ the body back where it stood: " + body.position(),
                    body.position().distanceTo(stood) < NEAR);
            assertTrue(helper, how + "⭐ the stand-in gone", standIn.isRemoved());
            assertTrue(
                    helper, how + "nobody cast", SequencePreviews.castOf(player).isEmpty());
            body.discard();
            if (!loggedOut) {
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
        }
        helper.succeed();
    }

    private static final ResourceLocation STAND_IN =
            ResourceLocation.fromNamespaceAndPath("estest", "preview_stand_in");

    /** At the structure's corner, facing along z: the preview is laid out four blocks that way. */
    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 2, 0)));
        player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 0f, 0f);
        return player;
    }

    private static Pig pig(GameTestHelper helper, int x, int z) {
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(x, 2, z));
        pig.setNoGravity(true);
        return pig;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player, Pig body) {
        body.discard();
        helper.getLevel().getServer().getPlayerList().remove(player);
    }
}
