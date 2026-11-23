package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The server side of the editor's preview on bodies of the level (doc 69 §18): a role cast with a body is previewed on
 * it, and the body is put back when the preview lets go.
 *
 * <p>Everything stays within two blocks of the structure's corner: the preview is laid out four blocks along the
 * player's facing (z) and the keys bring bodies back towards the corner. Further out they would stand in the next
 * test's box and be discarded when that test succeeds.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequencePreviewGameTest {

    /** Own batch: a mock player in the level would be a target for every other test's mobs. */
    private static final String BATCH = "sequence_preview";

    private static final double NEAR = 1e-3;

    private SequencePreviewGameTest() {}

    /** A role keyed {@code back} blocks short of the preview's origin, turned 90 degrees from its facing. */
    private static Sequence.Builder role(Sequence.Builder builder, String name, float back) {
        return builder.role(name, tracks -> tracks.transform(keys -> at(keys, back)));
    }

    private static void at(TransformTrack.Builder keys, float back) {
        keys.at(0f, 0f, 0f, -back).facing(0f, 90f, 0f);
    }

    /**
     * Shown again after an edit, the cast holds; closed, the body returns to where it stood before the first showing,
     * not the last.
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
     * Missing bodies, a body already taken by an earlier role, and other players are not cast; the previewing player
     * may be, and is put back like any body.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCastThatIsNotThereOrTakenOrAnotherPlayerIsPreviewedWithout(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ServerPlayer other = player(helper);
        Vec3 stoodPlayer = player.position();
        Pig body = pig(helper, 1, 1);
        Sequence.Builder builder = Sequence.builder().duration(2f);
        // "first" is by the sequence's role order, not the cast map's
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
     * A refused request (no permission, or an unreadable sequence) ends the current preview: the editor treats a
     * refusal as the preview being over and sends nothing more, so nothing else would release the bodies.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAskingRefusedLetsGoOfWhatWasShownBefore(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        Sequence sequence = role(Sequence.builder().duration(2f), "body", 2f).build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());

        // shown directly: the mock player is not an operator, so asking would be refused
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

    /** Two previews on one body would each move it and put it back where the other had it. */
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
     * Casting removes the prefab stand-in and uncasting brings a new one; a stand-in belongs to the preview and cannot
     * itself be cast.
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
     * A disabled role is not there to the preview: it gets no stand-in, and a body cast in it is put back where it
     * stood. Switched back on, it is stood in for again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDisabledRoleHasNeitherStandInNorCastBody(GameTestHelper helper) {
        BuiltInPrefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        Vec3 stood = body.position();
        Sequence on = Sequence.builder()
                .duration(2f)
                .role("body", STAND_IN.toString(), tracks -> tracks.transform(keys -> at(keys, 2f)))
                .build();
        Sequence off = Sequence.builder()
                .duration(2f)
                .role("body", STAND_IN.toString(), tracks -> tracks.disabled().transform(keys -> at(keys, 2f)))
                .build();
        UUID slot = on.binding("body").id();

        // stood in for first, with nobody cast: the stand-in is what disabling has to take away
        SequencePlayer plain = SequencePreviews.show(player, on, 0.5f, false, Map.of());
        Entity standIn = plain == null ? null : plain.entity("body");
        assertTrue(helper, "stood in for while it is on", standIn != null && standIn.isAlive());
        SequencePlayer disabled = SequencePreviews.show(player, off, 0.5f, false, Map.of());
        assertTrue(helper, "the preview goes on without it", disabled != null && disabled.isPaused());
        assertTrue(
                helper,
                "⭐ disabled, its stand-in is taken away and no other made",
                standIn.isRemoved() && SequencePreviews.standInsOf(player).isEmpty());

        // and with a body cast in it: the body is let go of and put back
        SequencePlayer cast = SequencePreviews.show(player, on, 0.5f, false, Map.of(slot, body.getUUID()));
        assertTrue(helper, "cast while it is on", cast != null && cast.entity("body") == body);
        assertTrue(helper, "and moved by the preview", body.position().distanceTo(stood) > 0.5);
        SequencePreviews.show(player, off, 0.5f, false, Map.of(slot, body.getUUID()));
        assertTrue(
                helper,
                "⭐ disabled, nobody is cast",
                SequencePreviews.castOf(player).isEmpty());
        assertTrue(
                helper, "⭐ and the body is back where it stood", body.position().distanceTo(stood) < NEAR);
        assertTrue(
                helper,
                "with no stand-in in its place",
                SequencePreviews.standInsOf(player).isEmpty());

        SequencePlayer again = SequencePreviews.show(player, on, 0.5f, false, Map.of());
        Entity back = again == null ? null : again.entity("body");
        assertTrue(helper, "⭐ switched back on, it is stood in for", back != null && back.isAlive());

        SequencePreviews.close(player);
        leave(helper, player, body);
        helper.succeed();
    }

    /** Covers logging out and changing dimension; a respawn in the preview's own level keeps the preview. */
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

    /**
     * A preview is laid out where its editor asks, its stand-ins made again there; asked for again as it was, it stays
     * as it is. A place that is no place (in no loaded part of the level, not a number) is not taken: the preview is
     * laid out in front of the player, as with none asked for.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPreviewIsLaidOutWhereItsEditorAsks(GameTestHelper helper) {
        BuiltInPrefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        // no keys: it stands where the sequence is laid out
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("body", STAND_IN.toString(), tracks -> {})
                .build();
        // the player faces +Z (yaw 0), and a preview left to itself is 4 blocks on from them
        Vec3 inFront = player.position().add(0, 0, 4);

        SequencePlayer left = SequencePreviews.show(player, sequence, 0.5f, false, Map.of());
        Entity first = left == null ? null : left.entity("body");
        assertTrue(
                helper,
                "asked for nowhere, in front of the player",
                first != null && left.origin().position().distanceTo(inFront) < NEAR);

        Vec3 there = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
        SequencePreviews.Placed asked = new SequencePreviews.Placed(there, 90f);
        SequencePlayer placed = SequencePreviews.show(player, sequence, 0.5f, false, Map.of(), asked);
        Entity second = placed == null ? null : placed.entity("body");
        assertTrue(
                helper,
                "⭐ laid out where it is asked for, facing as asked",
                placed != null
                        && placed.origin().position().distanceTo(there) < NEAR
                        && Mth.degreesDifferenceAbs(placed.origin().yaw(), 90f) < 0.01f);
        assertTrue(
                helper,
                "⭐ and its stand-in is made again there, the one left behind taken away",
                first.isRemoved() && second != null && second.position().distanceTo(there) < NEAR);

        SequencePlayer again = SequencePreviews.show(player, sequence, 1f, false, Map.of(), asked);
        assertTrue(
                helper,
                "asked for again as it was, nothing of it is made again",
                again != null
                        && again.entity("body") == second
                        && again.origin().position().distanceTo(there) < NEAR);

        SequencePlayer unloaded = SequencePreviews.show(
                player, sequence, 0.5f, false, Map.of(), new SequencePreviews.Placed(there.add(500_000, 0, 0), 0f));
        assertTrue(
                helper,
                "⭐ a place in no loaded part of the level is not taken: in front of the player",
                unloaded != null && unloaded.origin().position().distanceTo(inFront) < NEAR);
        SequencePlayer broken = SequencePreviews.show(
                player, sequence, 0.5f, false, Map.of(), new SequencePreviews.Placed(new Vec3(Double.NaN, 0, 0), 0f));
        assertTrue(
                helper,
                "⭐ nor one that is not a number",
                broken != null && broken.origin().position().distanceTo(inFront) < NEAR);

        SequencePreviews.close(player);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * A preview played to its end is held on its last moment, where its editor's playhead stays: over, it would have
     * let go of everything it shows. What runs to the sequence's end is still on there — a body that follows another
     * to the end is on it, not where its keys would put it from the origin. Let go on from there, it stays held.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPreviewPlayedToItsEndIsHeldOnItsLastMoment(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig leader = pig(helper, 1, 1);
        Pig follower = pig(helper, 1, 1);
        Sequence sequence = Sequence.builder()
                .duration(0.3f)
                .role("leader", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 3f)))
                .role("follower", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 0.3f, "leader").placeOnly()))
                .build();
        Map<UUID, UUID> cast = Map.of(
                sequence.binding("leader").id(), leader.getUUID(),
                sequence.binding("follower").id(), follower.getUUID());

        SequencePlayer shown = SequencePreviews.show(player, sequence, 0f, true, cast);
        assertTrue(helper, "shown, playing", shown != null && !shown.isPaused() && !shown.isFinished());
        helper.runAfterDelay(10, () -> {
            assertTrue(helper, "⭐ played to its end, it is not over", !shown.isFinished());
            assertTrue(helper, "⭐ but held", shown.isPaused());
            assertEq(helper, "⭐ at its end", 0.3f, shown.time(), 1e-5f);
            Vec3 on = shown.origin().toLevel(1f, 0f, 3f);
            assertTrue(
                    helper,
                    "⭐ with what follows another to the end still on it: " + follower.position() + " for " + on,
                    follower.position().distanceTo(on) < NEAR);
            shown.resume();
        });
        helper.runAfterDelay(14, () -> {
            assertTrue(helper, "⭐ let go on from its end, it is held there again", shown.isPaused());
            assertTrue(helper, "and still not over", !shown.isFinished());
            SequencePreviews.close(player);
            assertTrue(helper, "closed, it is", shown.isFinished());
            follower.discard();
            leave(helper, player, leader);
            helper.succeed();
        });
    }

    /**
     * A role's stand-in stands where the role says, turned as it says, from the preview's origin; moved off it by the
     * preview playing, it is stood back there when the preview is shown again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aStandInStandsWhereItsRoleSaysAndIsStoodBackThereShownAgain(GameTestHelper helper) {
        BuiltInPrefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("body", STAND_IN.toString(), tracks -> tracks.standIn(1f, 0f, 3f, 90f))
                .build();
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0f, false, Map.of());
        Entity standIn = shown == null ? null : shown.entity("body");
        assertTrue(helper, "it is stood in for", standIn != null);
        Vec3 wanted = shown.origin().toLevel(1f, 0f, 3f);
        float yaw = Orientation.yawPitchRollOf(
                        shown.origin()
                                .toLevel(Orientation.toQuaternion(90f, 0f, 0f, new Quaternionf()), new Quaternionf()),
                        new Vector3f())
                .x;
        assertTrue(
                helper,
                "⭐ the stand-in stands where its role says, from the origin: " + standIn.position() + " for " + wanted,
                standIn.position().subtract(wanted).horizontalDistance() < NEAR);
        assertEq(helper, "⭐ turned as it says", 0f, Mth.wrapDegrees(Simulations.yawOf(standIn) - yaw), 0.5f);

        standIn.moveTo(wanted.x + 3, wanted.y, wanted.z - 2, standIn.getYRot() + 40f, 0f);
        SequencePlayer again = SequencePreviews.show(player, sequence, 0.5f, false, Map.of());
        assertTrue(helper, "the same stand-in", again != null && again.entity("body") == standIn);
        assertTrue(
                helper,
                "⭐ shown again, it is stood back there",
                standIn.position().subtract(wanted).horizontalDistance() < NEAR
                        && Math.abs(Mth.wrapDegrees(Simulations.yawOf(standIn) - yaw)) < 0.5f);
        SequencePreviews.close(player);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * The preview runs the sequence's director, but plays through what changes the level unheard: of two keys of the
     * director's event, only the one marked for the preview reaches it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aPreviewsDirectorHearsOnlyTheEventsMarkedForThePreview(GameTestHelper helper) {
        SequenceScriptGameTest.installDirector();
        ServerPlayer player = player(helper);
        CompoundTag shownToo = new CompoundTag();
        shownToo.put("at", EventParams.encode(TypeHandleHelpers.fromType(Vector3f.class), new Vector3f(1f, 2f, 3f)));
        CompoundTag notShown = new CompoundTag();
        notShown.put("at", EventParams.encode(TypeHandleHelpers.fromType(Vector3f.class), new Vector3f(9f, 9f, 9f)));
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .director(SequenceScriptGameTest.PICKER_REF)
                .eventInPreview(0.1f, "picked", shownToo, Map.of())
                .event(0.2f, "picked", notShown, Map.of())
                .build();
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0f, true, Map.of());
        assertTrue(
                helper,
                "⭐ the preview has its director",
                shown != null && shown.isPreview() && shown.director() != null);
        ScriptComponent script = shown.director().root().getComponent(ScriptComponent.class);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "played past both keys", shown.time() > 0.4f))
                .thenExecute(() -> {
                    Object at = script.runner() == null ? null : script.runner().variable("at");
                    assertEq(
                            helper,
                            "⭐ the key for the preview reached it, and the other did not after it",
                            new Vector3f(1f, 2f, 3f),
                            at);
                    SequencePreviews.close(player);
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    /**
     * A sequence previewed in its scene (doc 69 §31): the scene's preview, frozen as made, runs for it — what it plays
     * on and what comes in since, the rest of the scene held still. Laid out on the scene's anchor; a role played by
     * an object the scene keeps for later brings it in, and the preview over takes it away again and freezes the
     * level once more.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSequenceIsPreviewedInItsSceneOnTheScenesObjects(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        for (int x = -1; x <= 4; x++) {
            for (int z = -1; z <= 4; z++) {
                level.setBlockAndUpdate(base.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            }
        }
        Pig pig = sceneObject(EntityType.PIG.create(level), base, 0.5, 0.5, 0f);
        SceneAnchor anchor = sceneObject(ESEntities.SCENE_ANCHOR.get().create(level), base, 2.5, 2.5, 180f);
        anchor.setCustomName(Component.literal("seq_spot"));
        ArmorStand hero = sceneObject(EntityType.ARMOR_STAND.create(level), base, 1.5, 0.5, 0f);
        Zombie boss = sceneObject(EntityType.ZOMBIE.create(level), base, 3.5, 0.5, 0f);
        boss.addTag(SceneObjects.SPAWN_LATER);
        BoundingBox bounds = BoundingBox.fromCorners(base.offset(-1, -1, -1), base.offset(4, 2, 4));
        ListTag objects = new ListTag();
        for (Entity entity : List.<Entity>of(pig, anchor, hero, boss)) {
            objects.add(SceneObjects.save(entity));
        }
        ResourceLocation scene = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/sequence_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(scene),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                                objects)));
        Vec3 anchorAt = anchor.position();
        Vec3 heroStood = hero.position();
        Sequence sequence = role(role(Sequence.builder().duration(2f), "hero", 1f), "boss", -1f)
                .build();
        Map<UUID, UUID> cast = Map.of(
                sequence.binding("hero").id(), hero.getUUID(),
                sequence.binding("boss").id(), boss.getUUID());
        ServerPlayer[] player = {SceneGameTest.player(helper)};
        SandboxLevel[] preview = new SandboxLevel[1];
        SequencePlayer[] shown = new SequencePlayer[1];
        int[] pigTicks = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    preview[0] = ScenePreviews.open(player[0], scene);
                    assertTrue(helper, "in the scene's preview", preview[0] != null && player[0].level() == preview[0]);
                    assertTrue(
                            helper,
                            "frozen as made",
                            preview[0].tickRateManager().isFrozen());
                })
                // its chunks made, their entities are in once the level has seen to them
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the scene's objects in its preview",
                        preview[0].getEntity(hero.getUUID()) != null
                                && preview[0].getEntity(pig.getUUID()) != null
                                && preview[0].getEntity(anchor.getUUID()) != null))
                .thenExecute(() -> {
                    // show, not ask: a mock player is nobody who may edit
                    shown[0] = SequencePreviews.show(
                            player[0],
                            sequence,
                            0f,
                            true,
                            cast,
                            SequencePreviews.placedOn(preview[0], anchor.getUUID()));
                    assertTrue(helper, "shown", shown[0] != null && !shown[0].isFinished());
                    TickRateManager ticks = preview[0].tickRateManager();
                    assertTrue(
                            helper,
                            "⭐ the level runs for the preview",
                            preview[0].runsForPreview() && !ticks.isFrozen() && ticks.runsNormally());
                    Entity heroIn = preview[0].getEntity(hero.getUUID());
                    Entity bossIn = preview[0].getEntity(boss.getUUID());
                    Entity pigIn = preview[0].getEntity(pig.getUUID());
                    assertTrue(
                            helper,
                            "the scene's armor stand plays the hero",
                            heroIn != null && shown[0].entity("hero") == heroIn);
                    assertTrue(
                            helper,
                            "⭐ the object the scene keeps for later is brought in to play the boss",
                            bossIn != null && shown[0].entity("boss") == bossIn);
                    assertTrue(
                            helper,
                            "⭐ laid out on the anchor: " + shown[0].origin().position() + " for " + anchorAt,
                            shown[0].origin().position().distanceTo(anchorAt) < NEAR
                                    && Math.abs(Mth.wrapDegrees(
                                                    shown[0].origin().yaw() - 180f))
                                            < 0.01f);
                    assertTrue(
                            helper,
                            "⭐ what the sequence plays on runs",
                            !ticks.isEntityFrozen(heroIn) && !ticks.isEntityFrozen(bossIn));
                    assertTrue(
                            helper,
                            "⭐ the rest of the scene is held still",
                            pigIn != null && ticks.isEntityFrozen(pigIn));
                    Pig newcomer = EntityType.PIG.create(preview[0]);
                    newcomer.moveTo(anchorAt.x, anchorAt.y, anchorAt.z);
                    preview[0].addFreshEntity(newcomer);
                    assertTrue(helper, "⭐ what comes in meanwhile runs", !ticks.isEntityFrozen(newcomer));
                    newcomer.discard();
                    pigTicks[0] = pigIn.tickCount;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Entity heroIn = preview[0].getEntity(hero.getUUID());
                    Entity bossIn = shown[0].entity("boss");
                    Entity pigIn = preview[0].getEntity(pig.getUUID());
                    assertTrue(
                            helper,
                            "⭐ the sequence played on: " + shown[0].time(),
                            shown[0].isPlaying() && shown[0].time() > 0.1f);
                    Vec3 mark = shown[0].origin().toLevel(0f, 0f, -1f);
                    assertTrue(
                            helper,
                            "the hero where the sequence has it: " + heroIn.position() + " for " + mark,
                            heroIn.position().distanceTo(mark) < NEAR);
                    assertEq(helper, "⭐ the scene's pig never ticked", pigTicks[0], pigIn.tickCount);
                    SequencePreviews.close(player[0]);
                    assertTrue(
                            helper,
                            "⭐ frozen again once the preview is over",
                            !preview[0].runsForPreview()
                                    && preview[0].tickRateManager().isFrozen());
                    assertTrue(helper, "⭐ the boss brought in is taken away again", bossIn.isRemoved());
                    assertTrue(
                            helper,
                            "the hero back where the scene has it: " + heroIn.position(),
                            heroIn.position().distanceTo(heroStood) < NEAR);
                    player[0] = ScenePreviews.close(player[0]);
                    SceneGameTest.leave(helper, player[0]);
                    try {
                        Files.deleteIfExists(SceneLoader.fileFor(scene).toPath());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, preview[0].dimension()))
                .thenSucceed();
    }

    /**
     * Not playing, a preview holds what it plays on still (doc 69 §33): a body cast in the air stays there, unticked,
     * while the preview is paused; played, it falls as the game would have it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPreviewNotPlayingHoldsWhatItPlaysOnStill(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        // a body that falls with no will of its own: a mob without AI does not fall at all
        ArmorStand body = EntityType.ARMOR_STAND.create(level);
        Vec3 aloft = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 6, 1)));
        body.moveTo(aloft.x, aloft.y, aloft.z, 0f, 0f);
        level.addFreshEntity(body);
        Sequence sequence =
                Sequence.builder().duration(5f).role("body", tracks -> {}).build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0f, false, cast);
        assertTrue(helper, "shown on the body", shown != null && shown.entity("body") == body);
        int ticked = body.tickCount;
        helper.startSequence()
                .thenIdle(10)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ held still while the preview is paused",
                            level.tickRateManager().isEntityFrozen(body));
                    assertEq(helper, "⭐ not ticked meanwhile", ticked, body.tickCount);
                    assertTrue(
                            helper,
                            "⭐ still in the air: " + body.position() + " for " + aloft,
                            body.position().distanceTo(aloft) < NEAR);
                    SequencePlayer played = SequencePreviews.show(player, sequence, 0f, true, cast);
                    assertTrue(helper, "played", played != null && played.isPlaying());
                    assertTrue(
                            helper,
                            "⭐ playing, it is let go",
                            !level.tickRateManager().isEntityFrozen(body));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "⭐ played, it falls: " + body.position(), body.getY() < aloft.y - 0.5))
                .thenExecute(() -> {
                    SequencePreviews.show(player, sequence, 1f, false, cast);
                    assertTrue(
                            helper,
                            "paused again, held again",
                            level.tickRateManager().isEntityFrozen(body));
                    SequencePreviews.close(player);
                    assertTrue(
                            helper,
                            "⭐ closed, nothing holds it",
                            !level.tickRateManager().isEntityFrozen(body));
                    body.discard();
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    /**
     * Previewed in the edit level of the scene being edited (doc 69 §33): the level, frozen, runs for the preview — the
     * sequence plays, what it plays on and what it spawns run, the scene's other object stands — and what the preview
     * brings in is none of the scene's: no step of its History, not saved with it even if the editor's tools touch it,
     * taken away with the preview. The scene's object it casts is saved where the scene has it; what the author puts in
     * meanwhile is theirs; and the editor's tools changing the cast object end the preview, the object back first.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSequenceIsPreviewedInTheSceneBeingEditedAndLeavesNothingOfItThere(GameTestHelper helper) {
        BuiltInPrefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = SceneGameTest.player(helper);
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SandboxLevel level =
                SceneGameTest.open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        Vec3 ground = new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 0.5);
        // the scene's own: a pig the sequence casts as its hero, and an armour stand it leaves alone
        Pig hero = EntityType.PIG.create(level);
        Vec3 heroStood = ground.add(3, 0, 0);
        hero.moveTo(heroStood.x, heroStood.y, heroStood.z, 0f, 0f);
        hero.setNoAi(true);
        level.addFreshEntity(hero);
        ArmorStand bystander = EntityType.ARMOR_STAND.create(level);
        bystander.moveTo(ground.x - 3, ground.y, ground.z, 0f, 0f);
        level.addFreshEntity(bystander);
        // keyed two blocks ahead of the origin, which faces south: (0.5, y, 2.5)
        Sequence sequence = role(Sequence.builder().duration(3f), "hero", -2f)
                .role("body", STAND_IN.toString(), tracks -> tracks.standIn(0f, 0f, 2f, 0f))
                .spawn("prop", STAND_IN.toString(), tracks -> tracks.lifetime(new LifetimeTrack.Section(0.3f, 2f)))
                .build();
        Vec3 heroKeyed = ground.add(0, 0, 2);
        Map<UUID, UUID> cast = Map.of(sequence.binding("hero").id(), hero.getUUID());
        int[] revision = new int[1];
        SequencePlayer[] shown = new SequencePlayer[1];
        Entity[] brought = new Entity[2];
        Pig[] newcomer = new Pig[1];
        helper.startSequence()
                // its chunks made, the objects are in once the level has seen to them
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the scene's objects in its edit level",
                        level.getEntity(hero.getUUID()) != null && level.getEntity(bystander.getUUID()) != null))
                .thenIdle(1)
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    shown[0] = SequencePreviews.show(
                            player, sequence, 0f, true, cast, new SequencePreviews.Placed(ground, 0f));
                    assertTrue(helper, "shown", shown[0] != null && !shown[0].isFinished());
                    assertTrue(helper, "the scene's pig plays the hero", shown[0].entity("hero") == hero);
                    brought[0] = shown[0].entity("body");
                    assertTrue(helper, "stood in for", brought[0] != null);
                    assertTrue(
                            helper,
                            "⭐ laid out at the scene's numbers asked for: "
                                    + shown[0].origin().position(),
                            shown[0].origin().position().distanceTo(ground) < NEAR);
                    TickRateManager ticks = level.tickRateManager();
                    assertTrue(
                            helper,
                            "⭐ the edit level runs for the preview",
                            level.runsForPreview() && ticks.runsNormally());
                    assertTrue(
                            helper,
                            "⭐ what it plays on runs",
                            !ticks.isEntityFrozen(brought[0]) && !ticks.isEntityFrozen(hero));
                    assertTrue(helper, "⭐ the scene's other object stands", ticks.isEntityFrozen(bystander));
                })
                .thenWaitUntil(() -> {
                    brought[1] = shown[0].entity("prop");
                    assertTrue(helper, "played on to the prop's coming in: " + shown[0].time(), brought[1] != null);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ the sequence plays: " + shown[0].time(),
                            shown[0].isPlaying() && shown[0].time() > 0.3f);
                    assertTrue(
                            helper,
                            "⭐ what the preview brought in is no step of the scene's History",
                            SceneEditing.revision(player) == revision[0]);
                    assertTrue(
                            helper,
                            "the hero where the sequence has it: " + hero.position(),
                            hero.position().distanceTo(heroKeyed) < NEAR);
                    ListTag saved = SceneEditing.captureTerrain(player, bounds).objects();
                    Set<UUID> ids = new HashSet<>();
                    Vec3 heroSaved = null;
                    for (int i = 0; i < saved.size(); i++) {
                        CompoundTag object = saved.getCompound(i);
                        ids.add(object.getUUID(Entity.UUID_TAG));
                        if (object.getUUID(Entity.UUID_TAG).equals(hero.getUUID())) {
                            ListTag pos = object.getList("Pos", Tag.TAG_DOUBLE);
                            heroSaved = new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2));
                        }
                    }
                    assertTrue(
                            helper,
                            "⭐ nor saved with the scene, which keeps its own objects",
                            ids.contains(hero.getUUID())
                                    && ids.contains(bystander.getUUID())
                                    && !ids.contains(brought[0].getUUID())
                                    && !ids.contains(brought[1].getUUID()));
                    assertTrue(
                            helper,
                            "⭐ the hero saved where the scene has it, not where the sequence does: " + heroSaved,
                            heroSaved != null && heroSaved.distanceTo(heroStood) < NEAR);
                    assertTrue(
                            helper,
                            "⭐ and still where the sequence has it after: " + hero.position(),
                            hero.position().distanceTo(heroKeyed) < NEAR);
                    // the author's own, put in meanwhile: theirs, as ever
                    newcomer[0] = EntityType.PIG.create(level);
                    newcomer[0].moveTo(ground.x - 3, ground.y, ground.z + 3, 0f, 0f);
                    level.addFreshEntity(newcomer[0]);
                    // the editor's tools on the stand-in: none of the scene's for that
                    SceneEditing.entityChanging(level, brought[0].getId());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ the author's newcomer is a step; the stand-in touched by the tools is none",
                            revision[0] + 1,
                            SceneEditing.revision(player));
                    assertTrue(
                            helper,
                            "⭐ the newcomer stands, as the scene's own do",
                            level.tickRateManager().isEntityFrozen(newcomer[0]));
                    // the tools about to change the hero: the preview ends first, the hero back where the scene has it
                    SceneEditing.entityChanging(level, hero.getId());
                    assertTrue(
                            helper,
                            "⭐ the hero changed by the tools ends the preview",
                            shown[0].isFinished()
                                    && SequencePreviews.castOf(player).isEmpty());
                    assertTrue(
                            helper,
                            "⭐ and is back where it stood first: " + hero.position(),
                            hero.position().distanceTo(heroStood) < NEAR);
                    assertTrue(
                            helper, "⭐ taken away with the preview", brought[0].isRemoved() && brought[1].isRemoved());
                    assertTrue(
                            helper,
                            "⭐ the level frozen again",
                            !level.runsForPreview() && level.tickRateManager().isFrozen());
                    assertTrue(
                            helper,
                            "the scene's own still there, the newcomer too",
                            hero.isAlive() && bystander.isAlive() && newcomer[0].isAlive());
                })
                .thenExecute(() -> SceneGameTest.leave(helper, player))
                .thenWaitUntil(() -> assertTrue(helper, "left the scene", !SceneEditing.isEditing(player)))
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(player)))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, key))
                .thenSucceed();
    }

    /** One of a scene's objects: made, never added to the level, as a scene file keeps it. */
    private static <T extends Entity> T sceneObject(T entity, BlockPos base, double x, double z, float yaw) {
        entity.moveTo(base.getX() + x, base.getY(), base.getZ() + z, yaw, 0f);
        return entity;
    }

    private static final ResourceLocation STAND_IN =
            ResourceLocation.fromNamespaceAndPath("estest", "preview_stand_in");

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
