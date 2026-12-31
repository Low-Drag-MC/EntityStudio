package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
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
import com.lowdragmc.entitystudio.runtime.sequence.SequencePayloads;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.jetbrains.annotations.Nullable;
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

    /**
     * The playhead moved, a body is stood back where it was cast first, facing as it faced there; its keys turn it again
     * even where they say what they said before.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyFacesAsItsKeysSayAfterThePlayheadIsMoved(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        float faced = body.getYRot();
        // turned where it stands: put where it is already, only its facing tells whether it was put again
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("body", tracks -> tracks.transform(keys -> keys.facing(0f, faced + 90f, 0f)))
                .build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false, cast);
        assertTrue(helper, "cast", shown != null && shown.entity("body") == body);
        float keyed = shown.origin().yaw() + faced + 90f;
        assertEq(helper, "turned as its keys say", 0f, Mth.wrapDegrees(Simulations.yawOf(body) - keyed), 0.01f);

        SequencePreviews.steer(player, new SequencePreviews.Steer(1f, false, true));
        assertEq(helper, "the playhead there", 1f, shown.time(), 1e-4f);
        assertEq(helper, "⭐ turned so still", 0f, Mth.wrapDegrees(Simulations.yawOf(body) - keyed), 0.01f);
        SequencePreviews.close(player);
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
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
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
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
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
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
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
     * A preview is laid out where its editor asks, its stand-ins put there; asked for again as it was, it stays as it
     * is. A place that is no place (in no loaded part of the level, not a number) is not taken: the preview is
     * laid out in front of the player, as with none asked for.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPreviewIsLaidOutWhereItsEditorAsks(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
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
                "⭐ and its stand-in is put there, the same one",
                second == first && first.isAlive() && second.position().distanceTo(there) < NEAR);

        SequencePlayer again = SequencePreviews.show(player, sequence, 1f, false, Map.of(), asked);
        assertTrue(
                helper,
                "asked for again as it was, it stays there",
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
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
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
     * A sequence changed is shown again on the bodies it spawned, put where it has them now: made anew they would be
     * gone from the picture meanwhile. One whose prefab is another one, or was saved since, is made anew; one no longer
     * in the sequence goes; and none is left once the preview is over, one kept when the sequence ends neither.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aChangedPreviewGoesOnWithTheBodiesItSpawned(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        Prefabs.register(FILMED, SequencePreviewGameTest::filmed);
        ServerPlayer player = player(helper);
        BiFunction<ResourceLocation, Float, Sequence> spawning = (prefab, back) -> Sequence.builder()
                .duration(2f)
                .spawn("body", prefab.toString(), tracks -> tracks.transform(keys -> at(keys, back)))
                .spawnAndKeep("kept", STAND_IN.toString(), tracks -> {})
                .build();

        SequencePlayer shown = SequencePreviews.show(player, spawning.apply(STAND_IN, 2f), 0.5f, false);
        Entity body = shown == null ? null : shown.entity("body");
        Entity kept = shown == null ? null : shown.entity("kept");
        assertTrue(helper, "both are spawned", body != null && kept != null);
        assertTrue(helper, "and its player told", shown.wasToldForTests(player.getUUID()));
        kept.moveTo(kept.getX() + 1, kept.getY(), kept.getZ());

        SequencePlayer moved = SequencePreviews.show(player, spawning.apply(STAND_IN, 3f), 0.5f, false);
        assertTrue(helper, "shown anew", moved != null && moved != shown && shown.isFinished());
        assertTrue(
                helper,
                "⭐ on the bodies there",
                moved.entity("body") == body && moved.entity("kept") == kept && body.isAlive() && kept.isAlive());
        assertTrue(
                helper,
                "⭐ where the sequence has it now",
                body.position().distanceTo(moved.origin().toLevel(0f, 0f, -3f)) < NEAR);
        assertTrue(
                helper,
                "⭐ and at the origin, where it has nothing to say of one",
                kept.position().distanceTo(moved.origin().position()) < NEAR);
        assertTrue(
                helper,
                "⭐ its player told of it in the other's place, not of the other's end",
                moved.wasToldForTests(player.getUUID()) && !shown.wasToldForTests(player.getUUID()));

        SequencePlayer other = SequencePreviews.show(player, spawning.apply(FILMED, 3f), 0.5f, false);
        Entity second = other == null ? null : other.entity("body");
        assertTrue(
                helper,
                "⭐ of another prefab, it is made anew",
                body.isRemoved() && second != null && second != body && other.entity("kept") == kept);

        ESAssets.reloaded();
        SequencePlayer reloaded = SequencePreviews.show(player, spawning.apply(FILMED, 3f), 0.5f, false);
        assertTrue(
                helper,
                "⭐ and once the prefabs may have changed",
                second.isRemoved() && reloaded.entity("body") != null && kept.isRemoved());

        Entity third = reloaded.entity("body");
        Entity left = reloaded.entity("kept");
        SequencePreviews.show(player, Sequence.builder().duration(2f).build(), 0.5f, false);
        assertTrue(helper, "⭐ in the sequence no longer, they are gone", third.isRemoved() && left.isRemoved());

        SequencePlayer last = SequencePreviews.show(player, spawning.apply(STAND_IN, 2f), 0.5f, false);
        Entity standing = last.entity("kept");
        assertTrue(helper, "spawned again", standing != null && standing.isAlive());
        SequencePreviews.close(player);
        assertTrue(helper, "⭐ closed, none is left", standing.isRemoved());
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * Played from its top a preview is a playing from the start: what it spawns begins its play then too. A body that is
     * there only part of the time is gone on with while it is there, and gone where it is not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPreviewPlayedFromItsTopSpawnsAnewAndALifetimeEndsWhereItEnds(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .spawn("body", STAND_IN.toString(), tracks -> tracks.lifetime(new LifetimeTrack.Section(0f, 1f)))
                .build();
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false);
        Entity body = shown == null ? null : shown.entity("body");
        assertTrue(helper, "it is there", body != null);

        SequencePlayer again = SequencePreviews.show(player, sequence, 0.7f, false);
        assertTrue(helper, "⭐ shown again while it is there, the same", again.entity("body") == body && body.isAlive());
        SequencePlayer after = SequencePreviews.show(player, sequence, 1.5f, false);
        assertTrue(helper, "⭐ past its time, gone", after.entity("body") == null && body.isRemoved());

        SequencePlayer back = SequencePreviews.show(player, sequence, 0f, false);
        Entity held = back.entity("body");
        assertTrue(helper, "there at the top", held != null);
        SequencePlayer played = SequencePreviews.show(player, sequence, 0f, true);
        Entity anew = played.entity("body");
        assertTrue(
                helper, "⭐ played from the top, spawned anew", held.isRemoved() && anew != null && played.isPlaying());
        SequencePlayer changed = SequencePreviews.show(player, sequence, 0.2f, true);
        assertTrue(
                helper,
                "⭐ changed as it plays, gone on with",
                changed.entity("body") == anew && anew.isAlive() && changed.isPlaying());

        SequencePreviews.close(player);
        assertTrue(helper, "closed, gone", anew.isRemoved());
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /** A body the preview spawned that got on something goes wherever that does: made anew, to stand where it is wanted. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSpawnedBodyThatRidesIsMadeAnew(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .spawn("body", STAND_IN.toString(), tracks -> {})
                .build();
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false);
        Entity body = shown == null ? null : shown.entity("body");
        Pig ridden = pig(helper, 3, 3);
        assertTrue(helper, "it gets on", body != null && body.startRiding(ridden, true));

        SequencePlayer again = SequencePreviews.show(player, sequence, 0.5f, false);
        Entity anew = again.entity("body");
        assertTrue(
                helper,
                "⭐ made anew, on nothing",
                body.isRemoved() && anew != null && anew != body && !anew.isPassenger());
        assertTrue(
                helper,
                "⭐ where the sequence has it",
                anew.position().distanceTo(again.origin().position()) < NEAR);
        assertTrue(helper, "what it rode stands", ridden.isAlive());
        SequencePreviews.close(player);
        leave(helper, player, ridden);
        helper.succeed();
    }

    /**
     * A preview shown again keeps the seed it began with, and tells it to whoever comes near later: they would see other
     * picks of its random ranges than its editor does.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void whoComesLaterIsToldTheSeedAPreviewKept(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Sequence sequence = Sequence.builder().duration(2f).build();
        SequencePlayer first = SequencePreviews.show(player, sequence, 0.5f, false);
        SequencePlayer again = SequencePreviews.show(player, sequence, 0.7f, false);
        assertTrue(
                helper,
                "another playing with the first's seed",
                first != null && again.id() != first.id() && again.seed() == first.seed());
        ServerPlayer later = player(helper);
        EmbeddedChannel channel =
                (EmbeddedChannel) later.connection.getConnection().channel();
        ChannelAttributes.getOrCreateCommonChannels(later.connection.getConnection(), ConnectionProtocol.PLAY)
                .add(SequencePayloads.Start.TYPE.id());
        int[] told = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    channel.flushOutbound();
                    for (Object sent; (sent = channel.readOutbound()) != null; ) {
                        if (sent instanceof ClientboundCustomPayloadPacket packet
                                && packet.payload() instanceof SequencePayloads.Start start
                                && start.id() == again.id()) {
                            told[0] = start.seed();
                        }
                    }
                    assertTrue(helper, "told of the playing", told[0] >= 0);
                })
                .thenExecute(() -> {
                    assertEq(helper, "⭐ and of its seed", first.seed(), told[0]);
                    SequencePreviews.close(player);
                    helper.getLevel().getServer().getPlayerList().remove(player);
                    helper.getLevel().getServer().getPlayerList().remove(later);
                })
                .thenSucceed();
    }

    /** A body the preview spawned is still there as it is shown again, and is nobody to cast. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyThePreviewSpawnedIsNobodyToCast(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = player(helper);
        Sequence sequence = role(Sequence.builder().duration(2f), "role", 2f)
                .spawn("body", STAND_IN.toString(), tracks -> {})
                .build();
        SequencePlayer shown = SequencePreviews.show(player, sequence, 0.5f, false);
        Entity body = shown == null ? null : shown.entity("body");
        assertTrue(helper, "spawned", body != null);
        SequencePlayer cast = SequencePreviews.show(
                player, sequence, 0.5f, false, Map.of(sequence.binding("role").id(), body.getUUID()));
        assertTrue(
                helper,
                "⭐ not cast, and still the sequence's own",
                SequencePreviews.castOf(player).isEmpty()
                        && cast.entity("role") == null
                        && cast.entity("body") == body);
        SequencePreviews.close(player);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * A track that keeps what it wrote as the sequence ends keeps nothing on a preview's body: taken out of the sequence,
     * it would otherwise still be seen on the body gone on with.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTrackTakenOutOfAPreviewLeavesNothingOnItsBody(GameTestHelper helper) {
        Prefabs.register(FILMED, SequencePreviewGameTest::filmed);
        ServerPlayer player = player(helper);
        Sequence keyed = Sequence.builder()
                .duration(2f)
                .spawn(
                        "body",
                        FILMED.toString(),
                        tracks -> tracks.property("camera", "fieldOfView", keys -> keys.key(0f, 30f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .build();
        Sequence unkeyed = Sequence.builder()
                .duration(2f)
                .spawn("body", FILMED.toString(), tracks -> {})
                .build();
        SequencePlayer shown = SequencePreviews.show(player, keyed, 0.5f, false);
        CameraComponent camera = ESEntityRuntime.find(shown.entity("body"), CameraComponent.class);
        assertTrue(helper, "it has its camera", camera != null);
        assertEq(helper, "keyed", 30f, camera.fov, 1e-4f);
        SequencePlayer without = SequencePreviews.show(player, unkeyed, 0.5f, false);
        assertTrue(
                helper, "the same body", ESEntityRuntime.find(without.entity("body"), CameraComponent.class) == camera);
        assertEq(helper, "⭐ as it was made", FILMED_FOV, camera.fov, 1e-4f);
        SequencePreviews.close(player);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    private static final ResourceLocation FILMED = ResourceLocation.fromNamespaceAndPath("estest", "preview_filmed");
    private static final float FILMED_FOV = 55f;

    private static ESObject filmed() {
        ESObject root = new ESObject("Filmed");
        CameraComponent camera = new CameraComponent();
        camera.fov = FILMED_FOV;
        root.addComponent(camera);
        return root;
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
        List<ChunkPos> chunks = ChunkPos.rangeClosed(
                        new ChunkPos(new BlockPos(bounds.minX(), 0, bounds.minZ())),
                        new ChunkPos(new BlockPos(bounds.maxX(), 0, bounds.maxZ())))
                .toList();
        helper.startSequence()
                .thenExecute(() -> {
                    preview[0] = ScenePreviews.open(player[0], scene);
                    assertTrue(helper, "in the scene's preview", preview[0] != null && player[0].level() == preview[0]);
                    assertTrue(
                            helper,
                            "frozen as made",
                            preview[0].tickRateManager().isFrozen());
                    // the hero's mark can be in the chunk beside, and no body is found in one not loaded
                    chunks.forEach(pos -> preview[0].setChunkForced(pos.x, pos.z, true));
                })
                // its chunks made, their entities are in once the level has seen to them
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the scene's objects in its preview",
                        chunks.stream().allMatch(pos -> preview[0].areEntitiesLoaded(pos.toLong()))
                                && preview[0].getEntity(hero.getUUID()) != null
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
                            "the scene's armor stand plays the hero: " + shown[0].entity("hero") + " for " + heroIn,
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
     * What a preview plays on a body it holds still reaches its clients, though the body does not tick: the animation at
     * the playhead, shown there and moved to.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatAHeldPreviewPlaysOnABodyWithoutAMoverIsSent(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Pig body = pig(helper, 1, 1);
        AnimationBlueprintComponent blueprint = giveBlueprint(
                body,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> "swing".equals(ref)
                        ? constX("swing", "spine", 7f, 2f, false)
                        : "idle".equals(ref) ? constX("idle", "spine", 1f, 1f, true) : null));
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role(
                        "body",
                        tracks -> tracks.animation(
                                "", sections -> sections.section(AnimationTrack.Section.clip("swing", 0f, 2f))))
                .build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());
        TickRateManager ticks = helper.getLevel().tickRateManager();
        int[] ticked = new int[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    assertTrue(helper, "nothing drives it", !DrivenEntities.isDriven(body));
                    assertTrue(helper, "nothing left to send", ESStateSync.queued(body) == null);
                    SequencePreviews.show(player, sequence, 0.5f, false, cast);
                    ticked[0] = body.tickCount;
                    assertEq(
                            helper,
                            "its clip plays, at the playhead",
                            0.5f,
                            blueprint.montages().instances().getFirst().position(),
                            1e-3f);
                    assertTrue(helper, "⭐ and is sent", ESStateSync.queued(body) != null);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertTrue(helper, "held still", ticks.isEntityFrozen(body));
                    assertEq(helper, "⭐ the body itself not ticked", ticked[0], body.tickCount);
                    assertTrue(helper, "sent, and nothing more to send", ESStateSync.queued(body) == null);
                    SequencePreviews.show(player, sequence, 1f, false, cast);
                    assertTrue(helper, "⭐ sent again as the playhead moves", ESStateSync.queued(body) != null);
                    SequencePreviews.close(player);
                    leave(helper, player, body);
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
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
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
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ the author's newcomer is a step",
                            revision[0] + 1,
                            SceneEditing.revision(player));
                    // the editor's tools renaming the stand-in: none of the scene's for that. Changed, not only
                    // touched: an object touched and left as it was makes no step either way
                    SceneEditing.entityChanging(level, brought[0].getId());
                    brought[0].setCustomName(Component.literal("renamed"));
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ the stand-in changed by the tools is no step",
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

    /** The top of {@link #FLOOR} over its body, and how far over that {@link #WALKER} is put: it falls onto it. */
    private static final double FLOOR_TOP = 1;

    private static final double DROPPED = 1.5;

    private static final ResourceLocation FLOOR = ResourceLocation.fromNamespaceAndPath("estest", "preview_floor");
    private static final ResourceLocation WALKER = ResourceLocation.fromNamespaceAndPath("estest", "preview_walker");

    private static void registerFloorAndWalker() {
        Prefabs.register(FLOOR, () -> {
            ESObject root = new ESObject("Floor");
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.BOX;
            collider.shape().halfExtents.set(3f, (float) FLOOR_TOP / 2, 3f);
            collider.offset().set(0f, (float) FLOOR_TOP / 2, 0f);
            collider.setProfile(CollisionProfiles.BLOCK_ALL);
            root.addComponent(collider);
            return root;
        });
        Prefabs.register(WALKER, () -> {
            ESObject root = new ESObject("Walker");
            root.addComponent(new AbilitySystemComponent());
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
    }

    private static <T extends Entity & StudioBodied> T bodied(T entity, ResourceLocation prefab, Vec3 at) {
        entity.moveTo(at.x, at.y, at.z, 0f, 0f);
        entity.setPrefabRef(prefab);
        return entity;
    }

    @Nullable
    private static PrefabInstance treeOf(Entity body) {
        return ESEntityRuntime.instance(body, ESMount.BODY);
    }

    private static boolean standsBy(Entity body) {
        PrefabInstance tree = treeOf(body);
        return tree != null && tree.isStandingBy();
    }

    /**
     * A body previewed in its scene on a floor of the scene's own stands on it: what the scene holds still for the
     * preview has never ticked, and is there all the same (doc 97).
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aBodyPreviewedInItsSceneStandsOnTheScenesFloor(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        registerFloorAndWalker();
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(base.below(), Blocks.STONE.defaultBlockState());
        Vec3 stands = Vec3.atBottomCenterOf(base).add(0, 2, 0);
        Entity floor = bodied(ESEntities.STUDIO_ENTITY.get().create(level), FLOOR, stands);
        Entity walker =
                bodied(ESEntities.STUDIO_LIVING.get().create(level), WALKER, stands.add(0, FLOOR_TOP + DROPPED, 0));
        walker.setYRot(90f);
        BoundingBox bounds = BoundingBox.fromCorners(base.offset(-1, -1, -1), base.offset(4, 6, 4));
        ListTag objects = new ListTag();
        objects.add(SceneObjects.save(floor));
        objects.add(SceneObjects.save(walker));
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
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("hero", STAND_IN.toString(), tracks -> {})
                .build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("hero").id(), walker.getUUID());
        ServerPlayer[] player = {SceneGameTest.player(helper)};
        SandboxLevel[] preview = new SandboxLevel[1];
        helper.startSequence()
                .thenExecute(() -> {
                    preview[0] = ScenePreviews.open(player[0], scene);
                    assertTrue(helper, "in the scene's preview", preview[0] != null && player[0].level() == preview[0]);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the scene's objects in its preview",
                        preview[0].getEntity(walker.getUUID()) != null
                                && preview[0].getEntity(floor.getUUID()) != null))
                // a GameTest server's view distance is none: what ticks is the chunk a player is in
                .thenExecute(() -> {
                    assertTrue(helper, "beside the walker", PlayerTrips.move(player[0], preview[0], stands, 0f, 0f));
                    preview[0].getChunkSource().move(player[0]); // as a client's next move would have it
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "the walker's chunk ticks", preview[0].isPositionEntityTicking(walker.blockPosition())))
                .thenExecute(() -> {
                    SequencePlayer shown = SequencePreviews.show(
                            player[0], sequence, 0f, true, cast, new SequencePreviews.Placed(stands, 0f));
                    assertTrue(helper, "shown", shown != null && !shown.isFinished());
                    assertTrue(
                            helper,
                            "⭐ what it plays on built before it plays",
                            treeOf(preview[0].getEntity(walker.getUUID())) != null);
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    Entity walkerIn = preview[0].getEntity(walker.getUUID());
                    Entity floorIn = preview[0].getEntity(floor.getUUID());
                    assertTrue(helper, "the walker runs", treeOf(walkerIn) != null && !standsBy(walkerIn));
                    assertTrue(helper, "⭐ the floor stands by, never ticked", standsBy(floorIn));
                    assertEq(helper, "⭐ stood on", stands.y + FLOOR_TOP, walkerIn.getY(), 0.1);
                    assertEq(helper, "⭐ facing as the scene has it", 90f, Simulations.yawOf(walkerIn), 0.1f);
                    SequencePreviews.close(player[0]);
                    player[0] = ScenePreviews.close(player[0]);
                    SceneGameTest.leave(helper, player[0]);
                    level.setBlockAndUpdate(base.below(), Blocks.AIR.defaultBlockState());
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
     * Asked for as the scene is entered, before its objects have come in with their chunks: shown once they have, on the
     * scene's own body, and never on a stand-in beside it; given up before that, never shown.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPreviewAskedForBeforeItsSceneHasComeInPlaysOnTheScenesBody(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(base.below(), Blocks.STONE.defaultBlockState());
        BoundingBox bounds = BoundingBox.fromCorners(base.offset(-1, -1, -1), base.offset(4, 6, 4));
        // where the player comes in, so in a chunk that is made whatever the server's view distance
        Vec3 middle = Vec3.atBottomCenterOf(bounds.getCenter());
        Entity walker = bodied(ESEntities.STUDIO_LIVING.get().create(level), STAND_IN, middle);
        ListTag objects = new ListTag();
        objects.add(SceneObjects.save(walker));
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
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("hero", STAND_IN.toString(), tracks -> {})
                .build();
        UUID hero = sequence.binding("hero").id();
        Map<UUID, UUID> cast = Map.of(hero, walker.getUUID());
        // shown directly: asking is for operators, which a test's player is not
        Consumer<ServerPlayer> show = to -> SequencePreviews.show(to, sequence, 0f, true, cast);
        ServerPlayer[] player = {SceneGameTest.player(helper)};
        SandboxLevel[] preview = new SandboxLevel[1];
        Runnable ask = () -> {
            preview[0] = ScenePreviews.open(player[0], scene);
            assertTrue(helper, "in the scene's preview", preview[0] != null && player[0].level() == preview[0]);
            assertTrue(helper, "its object not in yet", preview[0].getEntity(walker.getUUID()) == null);
            SequencePreviews.onceIn(player[0], show);
            assertTrue(
                    helper,
                    "⭐ no stand-in",
                    SequencePreviews.standInsOf(player[0]).isEmpty());
        };
        helper.startSequence()
                .thenExecute(() -> {
                    ask.run();
                    SequencePreviews.close(player[0]);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "its object in", preview[0].getEntity(walker.getUUID()) != null))
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ given up, not shown", Set.of(), SequencePreviews.castOf(player[0]));
                    player[0] = ScenePreviews.close(player[0]);
                    ask.run();
                })
                .thenWaitUntil(() -> assertEq(helper, "⭐ on it", Set.of(hero), SequencePreviews.castOf(player[0])))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ still no stand-in",
                            SequencePreviews.standInsOf(player[0]).isEmpty());
                    SequencePreviews.close(player[0]);
                    player[0] = ScenePreviews.close(player[0]);
                    SceneGameTest.leave(helper, player[0]);
                    level.setBlockAndUpdate(base.below(), Blocks.AIR.defaultBlockState());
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
     * The same in the edit level of the scene being edited, whose bodies are data and nothing else until then: the
     * floor holds the body the sequence plays on, a mob of the scene's own is left alone, and what running makes of the
     * body is none of the scene's — not saved mid-preview, and gone from it after, its trees with it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aBodyPreviewedInTheSceneBeingEditedIsLeftAsTheSceneHasIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        registerFloorAndWalker();
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        Vec3 stands = EDIT_GROUND.add(0, 2, 0);
        Entity floor = bodied(ESEntities.STUDIO_ENTITY.get().create(level), FLOOR, stands);
        Entity walker =
                bodied(ESEntities.STUDIO_LIVING.get().create(level), WALKER, stands.add(0, FLOOR_TOP + DROPPED, 0));
        Entity bystander = bodied(ESEntities.STUDIO_LIVING.get().create(level), WALKER, EDIT_GROUND.add(5, 0, 0));
        List<Entity> all = List.of(floor, walker, bystander);
        // an effect whose attribute modifier is saved with it, and somebody on its back
        ((LivingEntity) walker)
                .addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, MobEffectInstance.INFINITE_DURATION));
        Entity rider = EntityType.BLOCK_DISPLAY.create(level);
        rider.moveTo(walker.position());
        rider.startRiding(walker, true);
        all.forEach(level::addFreshEntityWithPassengers);
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("hero", STAND_IN.toString(), tracks -> {})
                .build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("hero").id(), walker.getUUID());
        Map<UUID, CompoundTag> before = new HashMap<>();
        GameTestSequence steps = helper.startSequence()
                .thenWaitUntil(() -> all.forEach(body -> assertTrue(
                        helper,
                        "the scene's objects in its edit level, its chunks ticking",
                        level.getEntity(body.getUUID()) == body
                                && level.isPositionEntityTicking(body.blockPosition()))))
                .thenIdle(2)
                .thenExecute(() -> {
                    for (Entity body : all) {
                        assertTrue(helper, "⭐ nothing built in a scene that only stands", treeOf(body) == null);
                        before.put(body.getUUID(), SceneObjects.save(body));
                    }
                    SequencePlayer shown = SequencePreviews.show(
                            player, sequence, 0f, true, cast, new SequencePreviews.Placed(stands, 0f));
                    assertTrue(helper, "shown", shown != null && !shown.isFinished());
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    assertTrue(helper, "the walker runs", treeOf(walker) != null && !standsBy(walker));
                    assertEq(helper, "⭐ stood on", stands.y + FLOOR_TOP, walker.getY(), 0.1);
                    assertTrue(helper, "⭐ the floor stands by", standsBy(floor));
                    assertTrue(helper, "⭐ the mob left alone", treeOf(bystander) == null);
                    // what running may make of a body, on top of the state its trees keep
                    ((LivingEntity) walker).getAttribute(Attributes.MAX_HEALTH).setBaseValue(50);
                    ((LivingEntity) walker)
                            .getAttribute(Attributes.MAX_HEALTH)
                            .addPermanentModifier(
                                    new AttributeModifier(STAND_IN, 5, AttributeModifier.Operation.ADD_VALUE));
                    ((LivingEntity) walker).removeEffect(MobEffects.MOVEMENT_SPEED);
                    ((LivingEntity) walker).addEffect(new MobEffectInstance(MobEffects.GLOWING, 200));
                    rider.stopRiding();
                    rider.setPos(EDIT_GROUND.add(6, 0, 6));
                    walker.setCustomName(Component.literal("previewed"));
                    walker.addTag("previewed");
                    assertTrue(
                            helper,
                            "running gave it state of its own",
                            walker.getExistingDataOrNull(ESAttachments.STATE) != null);
                    ListTag saved =
                            SceneEditing.captureTerrain(player, EDIT_BOUNDS).objects();
                    assertEq(helper, "the scene's three", 3, saved.size());
                    for (int i = 0; i < saved.size(); i++) {
                        CompoundTag object = saved.getCompound(i);
                        assertEq(
                                helper,
                                "⭐ saved mid-preview as the scene has it",
                                before.get(object.getUUID(Entity.UUID_TAG)),
                                object);
                    }
                    SequencePreviews.close(player);
                    assertTrue(helper, "⭐ its rider on it again", rider.getVehicle() == walker);
                    for (Entity body : all) {
                        assertTrue(helper, "⭐ no tree left on " + body, treeOf(body) == null);
                        assertEq(helper, "⭐ as the scene has it", before.get(body.getUUID()), withoutReadOnes(body));
                    }
                })
                .thenIdle(3)
                .thenExecute(() -> all.forEach(
                        body -> assertTrue(helper, "⭐ nor built again after", body.isAlive() && treeOf(body) == null)));
        leaveTheScene(steps, helper, player, level.dimension());
    }

    /**
     * A step of the scene's History taken back, and made again, while a preview plays on its object: the preview is
     * closed first, and the object stays where the step has it, the preview's close not putting it back over that.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aStepUndoneUnderAPreviewStaysUndone(GameTestHelper helper) {
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        Vec3 first = EDIT_GROUND.add(3, 0, 0);
        Vec3 then = EDIT_GROUND.add(-3, 0, 0);
        UUID id = armourStand(level, first).getUUID();
        Sequence sequence = role(Sequence.builder().duration(5f), "body", -2f).build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), id);
        int[] step = new int[1];
        GameTestSequence steps = helper.startSequence()
                .thenWaitUntil(
                        () -> assertTrue(helper, "the armour stand in the edit level", level.getEntity(id) != null))
                .thenIdle(1)
                .thenExecute(() -> {
                    SceneEditing.entityChanging(level, level.getEntity(id).getId());
                    Simulations.moveTo(level.getEntity(id), then, 0f, 0f);
                })
                .thenIdle(1)
                .thenExecute(() -> step[0] = SceneEditing.revision(player));
        for (boolean undo : new boolean[] {true, false}) {
            Vec3 stays = undo ? first : then;
            SequencePlayer[] shown = new SequencePlayer[1];
            steps = steps.thenExecute(() -> {
                        shown[0] = SequencePreviews.show(
                                player, sequence, 0f, true, cast, new SequencePreviews.Placed(EDIT_GROUND, 0f));
                        assertTrue(
                                helper,
                                "shown on the armour stand",
                                shown[0] != null && shown[0].entity("body") == level.getEntity(id));
                    })
                    .thenIdle(3)
                    .thenExecute(() -> {
                        assertTrue(
                                helper,
                                "moved by the sequence",
                                level.getEntity(id).position().distanceTo(stays) > 1);
                        assertTrue(
                                helper,
                                "the move is step " + step[0],
                                undo ? SceneEditing.undo(player, step[0]) : SceneEditing.redo(player, step[0]));
                        assertTrue(helper, "⭐ its preview is closed", shown[0].isFinished() && !level.runsForPreview());
                    })
                    .thenIdle(3)
                    .thenExecute(() -> assertTrue(
                            helper,
                            "⭐ where the step has it: " + level.getEntity(id).position(),
                            level.getEntity(id).position().distanceTo(stays) < NEAR));
        }
        leaveTheScene(steps, helper, player, level.dimension());
    }

    /** Its save without the attributes at their type's own values: one only read is in it from then on. */
    private static CompoundTag withoutReadOnes(Entity body) {
        CompoundTag save = SceneObjects.save(body);
        if (body instanceof LivingEntity living) {
            save.getList("attributes", Tag.TAG_COMPOUND).removeIf(each -> {
                CompoundTag attribute = (CompoundTag) each;
                AttributeInstance held = living.getAttribute(BuiltInRegistries.ATTRIBUTE
                        .getHolder(ResourceLocation.parse(attribute.getString("id")))
                        .orElseThrow());
                return !attribute.contains("modifiers")
                        && attribute.getDouble("base")
                                == DefaultAttributes.getSupplier(ESEntities.STUDIO_LIVING.get())
                                        .getBaseValue(held.getAttribute());
            });
        }
        return save;
    }

    /**
     * A block changed in the scene being edited by what runs there for a preview (doc 69 §36) — a plate the body the
     * sequence moves onto it steps on, in its own tick — is no step of the scene's History, and is put back as the
     * preview ends. One the author sets meanwhile, from outside the level's tick, is a step as ever, and stays.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aBlockChangedByWhatRunsForAPreviewInTheSceneBeingEditedIsNoStepAndIsPutBack(
            GameTestHelper helper) {
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        BlockPos plate = BlockPos.containing(EDIT_GROUND.add(0, 0, 2));
        level.setBlockAndUpdate(plate, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
        ArmorStand body = armourStand(level, EDIT_GROUND.add(3, 0, 0));
        Vec3 stood = body.position();
        // keyed onto the plate: two blocks ahead of the origin, which faces south
        Sequence sequence = role(Sequence.builder().duration(5f), "body", -2f).build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());
        BlockPos authors = BlockPos.containing(EDIT_GROUND.add(5, 0, 5));
        int[] revision = new int[1];
        SequencePlayer[] shown = new SequencePlayer[1];
        GameTestSequence steps = helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "the armour stand in the edit level", level.getEntity(body.getUUID()) != null))
                .thenIdle(1)
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    shown[0] = SequencePreviews.show(
                            player, sequence, 0f, true, cast, new SequencePreviews.Placed(EDIT_GROUND, 0f));
                    assertTrue(
                            helper, "shown on the armour stand", shown[0] != null && shown[0].entity("body") == body);
                    // moved onto it by the sequence, it steps on it only in its own tick, as the level ticks
                    assertTrue(helper, "not stepped on as it is shown", !pressed(level, plate));
                })
                .thenWaitUntil(() -> assertTrue(helper, "stepped on as the preview plays", pressed(level, plate)))
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ the plate stepped on is no step of the scene's History",
                            revision[0],
                            SceneEditing.revision(player));
                    // the author's own, while the preview plays but outside the level's tick: theirs, as ever
                    level.setBlockAndUpdate(authors, Blocks.GLASS.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ a block the author sets meanwhile is a step",
                            revision[0] + 1,
                            SceneEditing.revision(player));
                    SequencePreviews.close(player);
                    assertEq(
                            helper,
                            "⭐ closed, the plate is put back as the scene has it",
                            Blocks.STONE_PRESSURE_PLATE.defaultBlockState(),
                            level.getBlockState(plate));
                    assertTrue(
                            helper,
                            "the author's block stays",
                            level.getBlockState(authors).is(Blocks.GLASS));
                    assertTrue(
                            helper,
                            "the armour stand back where it stood: " + body.position(),
                            body.position().distanceTo(stood) < NEAR);
                })
                .thenIdle(1)
                .thenExecute(() -> assertEq(
                        helper, "⭐ nor is putting it back a step", revision[0] + 1, SceneEditing.revision(player)));
        leaveTheScene(steps, helper, player, key);
    }

    /** No mob spawns in the scene being edited while it runs for a preview: it would walk through the shot. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void nothingSpawnsInTheSceneBeingEditedWhileItRunsForAPreview(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        ChunkPos chunk = new ChunkPos(BlockPos.containing(EDIT_GROUND));
        SequencePlayer[] shown = new SequencePlayer[1];
        GameTestSequence steps = helper.startSequence()
                // the player's chunk ticks once the level has seen to it
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the player's chunk may spawn before the preview",
                        level.isNaturalSpawningAllowed(chunk)))
                .thenExecute(() -> {
                    shown[0] = SequencePreviews.show(
                            player, standingIn(), 0f, true, Map.of(), new SequencePreviews.Placed(EDIT_GROUND, 0f));
                    assertTrue(helper, "shown, the level running for it", shown[0] != null && level.runsForPreview());
                    assertTrue(
                            helper,
                            "⭐ nothing spawns while the level runs for the preview",
                            !level.isNaturalSpawningAllowed(chunk));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "nor as it plays on",
                            shown[0].isPlaying() && !level.isNaturalSpawningAllowed(chunk));
                    SequencePreviews.close(player);
                    assertTrue(
                            helper,
                            "⭐ frozen again, the chunk may spawn as before",
                            !level.runsForPreview() && level.isNaturalSpawningAllowed(chunk));
                });
        leaveTheScene(steps, helper, player, key);
    }

    /**
     * A frozen level runs for one preview at a time: another player's there, while it runs for one, is refused. Taken,
     * it would hold the first's bodies still, and its end would freeze the level under the first.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void anotherPlayersPreviewInALevelRunningForOneIsRefused(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = SceneGameTest.player(helper);
        ServerPlayer other = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            helper.getLevel().getServer().getPlayerList().remove(other);
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        Sequence sequence = standingIn();
        SequencePreviews.Placed there = new SequencePreviews.Placed(EDIT_GROUND, 0f);
        SequencePlayer[] shown = new SequencePlayer[1];
        float[] time = new float[1];
        GameTestSequence steps = helper.startSequence()
                .thenExecute(() -> {
                    // as the editor's own trips move a player: a sandbox's walls stop any other
                    assertTrue(
                            helper,
                            "the other player in the same edit level",
                            PlayerTrips.move(other, level, EDIT_GROUND, 0f, 0f));
                    shown[0] = SequencePreviews.show(player, sequence, 0f, true, Map.of(), there);
                    assertTrue(
                            helper,
                            "the first's shown, the level running for it",
                            shown[0] != null && level.runsForPreview());
                    Entity standIn = shown[0].entity("body");
                    SequencePlayer theirs = SequencePreviews.show(other, sequence, 0f, true, Map.of(), there);
                    assertTrue(helper, "⭐ the other's preview there is refused", theirs == null);
                    assertTrue(
                            helper,
                            "with nothing of it made",
                            SequencePreviews.standInsOf(other).isEmpty());
                    // the other's is nothing to close: the level still runs for the first
                    SequencePreviews.close(other);
                    assertTrue(
                            helper,
                            "⭐ the first's goes on, the level running for it",
                            !shown[0].isFinished() && shown[0].isPlaying() && level.runsForPreview());
                    assertTrue(
                            helper,
                            "⭐ what it plays on is not held still",
                            standIn != null && !level.tickRateManager().isEntityFrozen(standIn));
                    time[0] = shown[0].time();
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "and it plays on: " + shown[0].time(),
                            shown[0].isPlaying() && shown[0].time() > time[0]);
                    SequencePreviews.close(player);
                    assertTrue(
                            helper,
                            "⭐ the first's closed, the level is frozen again",
                            !level.runsForPreview() && level.tickRateManager().isFrozen());
                    helper.getLevel().getServer().getPlayerList().remove(other);
                });
        leaveTheScene(steps, helper, player, key);
    }

    /**
     * The scene being edited exported mid-preview is written as it stands without the preview: ended first, so no
     * stand-in is in the file, and the object it casts is where the scene has it, not where the sequence had it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void theSceneBeingEditedIsExportedWithoutItsPreview(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        Pig hero = EntityType.PIG.create(level);
        Vec3 heroStood = EDIT_GROUND.add(3, 0, 0);
        hero.moveTo(heroStood.x, heroStood.y, heroStood.z, 0f, 0f);
        hero.setNoAi(true);
        level.addFreshEntity(hero);
        Sequence sequence = role(Sequence.builder().duration(3f), "hero", -2f)
                .role("body", STAND_IN.toString(), tracks -> tracks.standIn(0f, 0f, 4f, 0f))
                .build();
        Vec3 heroKeyed = EDIT_GROUND.add(0, 0, 2);
        Map<UUID, UUID> cast = Map.of(sequence.binding("hero").id(), hero.getUUID());
        Path file = exportFile();
        SequencePlayer[] shown = new SequencePlayer[1];
        Entity[] standIn = new Entity[1];
        GameTestSequence steps = helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "the scene's pig in its edit level", level.getEntity(hero.getUUID()) != null))
                .thenExecute(() -> {
                    shown[0] = SequencePreviews.show(
                            player, sequence, 0f, true, cast, new SequencePreviews.Placed(EDIT_GROUND, 0f));
                    assertTrue(helper, "shown on the scene's pig", shown[0] != null && shown[0].entity("hero") == hero);
                    standIn[0] = shown[0].entity("body");
                    assertTrue(helper, "stood in for", standIn[0] != null);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the pig where the sequence has it: " + hero.position(),
                        hero.position().distanceTo(heroKeyed) < NEAR))
                .thenExecute(() -> {
                    assertTrue(helper, "exported", SceneEditing.export(player, file) == null);
                    assertTrue(
                            helper,
                            "⭐ the preview ended first",
                            shown[0].isFinished() && !level.runsForPreview() && standIn[0].isRemoved());
                    ListTag entities = readStructure(file).getList("entities", Tag.TAG_COMPOUND);
                    Set<UUID> ids = new HashSet<>();
                    Vec3 heroSaved = null;
                    for (int i = 0; i < entities.size(); i++) {
                        CompoundTag saved = entities.getCompound(i).getCompound("nbt");
                        if (!saved.hasUUID(Entity.UUID_TAG)) {
                            continue;
                        }
                        ids.add(saved.getUUID(Entity.UUID_TAG));
                        if (saved.getUUID(Entity.UUID_TAG).equals(hero.getUUID())) {
                            ListTag pos = saved.getList("Pos", Tag.TAG_DOUBLE);
                            heroSaved = new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2));
                        }
                    }
                    // counted as well as named: an entity that cannot be saved is in the file with no id
                    assertTrue(
                            helper,
                            "⭐ in the file the scene's pig alone, no stand-in: " + entities.size() + " " + ids,
                            entities.size() == 1 && ids.equals(Set.of(hero.getUUID())));
                    assertTrue(
                            helper,
                            "⭐ where the scene has it, not where the sequence had it: " + heroSaved,
                            heroSaved != null && heroSaved.distanceTo(heroStood) < NEAR);
                });
        leaveTheScene(steps, helper, player, key);
    }

    /**
     * A player logging out mid-preview in the scene they edit: the preview ends before the edit level keeps the scene's
     * unsaved changes for them, so what it brought in is gone, and a block it changed is put back — in the level, and
     * in what is kept.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPlayerLoggingOutMidPreviewLeavesTheSceneTheyEditAsItWas(GameTestHelper helper) {
        Prefabs.register(STAND_IN, () -> new ESObject("StandIn"));
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = openEditLevel(player);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        BlockPos plate = BlockPos.containing(EDIT_GROUND.add(0, 0, 2));
        level.setBlockAndUpdate(plate, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
        ArmorStand body = armourStand(level, EDIT_GROUND.add(3, 0, 0));
        Vec3 stood = body.position();
        Sequence sequence = role(Sequence.builder().duration(5f), "body", -2f)
                .role("extra", STAND_IN.toString(), tracks -> tracks.standIn(0f, 0f, 4f, 0f))
                .build();
        Map<UUID, UUID> cast = Map.of(sequence.binding("body").id(), body.getUUID());
        SequencePlayer[] shown = new SequencePlayer[1];
        Entity[] standIn = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "the armour stand in the edit level", level.getEntity(body.getUUID()) != null))
                .thenExecute(() -> {
                    shown[0] = SequencePreviews.show(
                            player, sequence, 0f, true, cast, new SequencePreviews.Placed(EDIT_GROUND, 0f));
                    standIn[0] = shown[0] == null ? null : shown[0].entity("extra");
                    assertTrue(
                            helper,
                            "shown, cast and stood in for",
                            standIn[0] != null && shown[0].entity("body") == body);
                })
                .thenWaitUntil(() -> assertTrue(helper, "stepped on as the preview plays", pressed(level, plate)))
                .thenExecute(() -> {
                    SceneGameTest.leave(helper, player);
                    assertTrue(
                            helper,
                            "⭐ over with its player gone",
                            shown[0].isFinished()
                                    && SequencePreviews.castOf(player).isEmpty());
                    assertTrue(helper, "⭐ the level runs for nobody", !level.runsForPreview());
                    assertTrue(helper, "⭐ what it brought in is gone", standIn[0].isRemoved());
                    assertEq(
                            helper,
                            "⭐ the plate put back",
                            Blocks.STONE_PRESSURE_PLATE.defaultBlockState(),
                            level.getBlockState(plate));
                    assertTrue(
                            helper,
                            "the armour stand back where it stood: " + body.position(),
                            body.position().distanceTo(stood) < NEAR);
                    SceneEditing.Contents kept =
                            SceneEditing.readKept(helper.getLevel().getServer(), SceneGameTest.keptFor(player));
                    assertTrue(helper, "the scene's unsaved changes kept for them", kept != null);
                    assertEq(
                            helper,
                            "⭐ kept with the plate as the scene has it",
                            Blocks.STONE_PRESSURE_PLATE.defaultBlockState(),
                            kept.terrain().blockAt(plate));
                })
                .thenWaitUntil(() -> assertTrue(helper, "left the scene", !SceneEditing.isEditing(player)))
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(player)))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, key))
                .thenSucceed();
    }

    /** An edit level's bounds, and the ground at their middle, where its player comes in. */
    private static final BoundingBox EDIT_BOUNDS =
            new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);

    private static final Vec3 EDIT_GROUND = new Vec3(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 0.5);

    /** A new scene on the flat background, empty; null when no edit level was made. */
    private static SandboxLevel openEditLevel(ServerPlayer player) {
        return SceneGameTest.open(
                player, new SceneSettings(SceneBackground.FLAT, EDIT_BOUNDS, 6000), SceneTerrain.EMPTY);
    }

    /** Out of the edit level, what it kept for the player deleted, and the level gone. */
    private static void leaveTheScene(
            GameTestSequence steps, GameTestHelper helper, ServerPlayer player, ResourceKey<Level> key) {
        steps.thenExecute(() -> SceneGameTest.leave(helper, player))
                .thenWaitUntil(() -> assertTrue(helper, "left the scene", !SceneEditing.isEditing(player)))
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(player)))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, key))
                .thenSucceed();
    }

    /** A role stood in for two blocks ahead of the origin: something for a preview to play. */
    private static Sequence standingIn() {
        return Sequence.builder()
                .duration(3f)
                .role("body", STAND_IN.toString(), tracks -> tracks.standIn(0f, 0f, 2f, 0f))
                .build();
    }

    /** A body that steps on what it stands in as it ticks, which a mob without AI does not: it never moves itself. */
    private static ArmorStand armourStand(ServerLevel level, Vec3 at) {
        ArmorStand stand = EntityType.ARMOR_STAND.create(level);
        stand.moveTo(at.x, at.y, at.z, 0f, 0f);
        level.addFreshEntity(stand);
        return stand;
    }

    private static boolean pressed(Level level, BlockPos plate) {
        BlockState state = level.getBlockState(plate);
        return state.is(Blocks.STONE_PRESSURE_PLATE) && state.getValue(PressurePlateBlock.POWERED);
    }

    private static Path exportFile() {
        try {
            return Files.createTempFile("es_sequence_export", ".nbt");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The structure file read, and deleted. */
    private static CompoundTag readStructure(Path file) {
        try {
            CompoundTag structure = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            Files.deleteIfExists(file);
            return structure;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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

    /** So far from the test, on the side that stays in its chunk: the one beside is not waited for, nor found in. */
    private static Pig pig(GameTestHelper helper, int x, int z) {
        BlockPos test = helper.absolutePos(BlockPos.ZERO);
        Pig pig = helper.spawnWithNoFreeWill(
                EntityType.PIG,
                new BlockPos((test.getX() & 15) + x < 16 ? x : -x, 2, (test.getZ() & 15) + z < 16 ? z : -z));
        pig.setNoGravity(true);
        return pig;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player, Pig body) {
        body.discard();
        helper.getLevel().getServer().getPlayerList().remove(player);
    }
}
