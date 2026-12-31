package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.dev.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePayloads;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.joml.Vector3f;

/**
 * Sequences played on a server (doc 69): the server-side tracks, playback time and control, and save / read-back.
 * Client-only playback (cameras) is covered by the uitest.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequenceGameTest {

    private static final double NEAR = 1e-3;

    private SequenceGameTest() {}

    /** Every track kind, and every field set away from its default, survives a write and read. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSequenceSavedReadsBackTheSame(GameTestHelper helper) {
        Sequence written = SequenceDemo.build("estest:lunge", "estest:fall");
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEq(helper, "the sequence a file gives back", written, read);
        assertEq(helper, "its bindings", 4, read.bindings().size());
        assertTrue(
                helper,
                "the camera cut names the camera by the id its binding kept",
                read.binding(SequenceDemo.CAMERA) != null);
        // the fields the demo leaves at their defaults
        CompoundTag payload = new CompoundTag();
        payload.putInt("damage", 7);
        Sequence other = Sequence.builder()
                .duration(4f)
                .frameRate(24f)
                .spawnAndKeep("prop", "estest:prop", tracks -> tracks.transform(keys ->
                                keys.at(0f, 1f, 2f, 3f).roll(1f, 15f).whenFinished(SequenceTrack.WhenFinished.RESTORE))
                        .event(1f, "hit", payload))
                .spawnOnClient(
                        "ghost",
                        "estest:ghost",
                        tracks -> tracks.property("camera", "fieldOfView", keys -> keys.key(0f, 1f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .role(
                        "actor",
                        "estest:stand_in",
                        tracks -> tracks.animation(
                                "Upper",
                                sections -> sections.section(AnimationTrack.Section.clip("estest:clip", 0.5f, 2f)
                                        .withOffset(0.25f)
                                        .withRate(1.5f)
                                        .withBlend(0f, 0.4f))))
                .track(new EventTrack(List.of(new EventTrack.Key(2f, "spark", new CompoundTag())), true))
                .camera("wide", tracks -> tracks.lookAt("actor", "body/head", 0.25f)
                        .focusOn("actor", "body/head", -0.5f)
                        .fx(FxTrack.Section.of(0.5f, 1.5f, "estest:sparks")
                                .at("lens")
                                .offset(0f, 0.5f, 0.25f)
                                .rotation(0f, 90f, 0f)
                                .detached()
                                .scale(2f)
                                .playRate(0.5f)
                                .destroyedAtEnd())
                        .fx(2.5f, "estest:burst")
                        .sound(SoundTrack.Key.of(1f, "estest:thud")
                                .at("lens")
                                .detached()
                                .volume(0.5f)
                                .pitch(0.8f)))
                .light(
                        "key",
                        tracks -> tracks.color("light", "color", keys -> keys.key(0f, 0x102030)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .postEffect("hue_saturation", keys -> keys.weight(0f, 0f)
                        .weight(1f, 1f)
                        .param("Saturation", 0f, 0f)
                        .param("Saturation", 2f, -1f)
                        .param("Hue", 0.1f))
                .sound(0f, "estest:sting")
                .cameraCut(shots -> shots.shot("wide", 0f, 2f)
                        .blendIn(0.5f)
                        .blend(AlphaBlendOption.EXP_OUT)
                        .additive("ghost", 2f, 3f)
                        .blendOut(0.25f)
                        .keepHud())
                .shake(shakes -> shakes.shake(
                        1f,
                        2f,
                        CameraShake.builder()
                                .pattern(CameraShake.Pattern.WAVE)
                                .fov(3f)
                                .build(),
                        0.5f))
                .fade(keys -> keys.key(0f, 1f).key(1f, 0f).color(0xFFEEDD))
                .build();
        assertEq(
                helper,
                "⭐ what is not at its default comes back too",
                other,
                SequenceCodec.read(SequenceCodec.write(other)));
        helper.succeed();
    }

    /** The look-at aims from where this tick's transform put the body, though it is listed before that track. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLookAtKeepsABodyTurnedTowardsAnotherFromWhereItsTransformPutIt(GameTestHelper helper) {
        // Spawned at the structure's corner, not (2, 2, 2): batch tests stand six blocks apart along x and each one's
        // box is cleared of entities when it succeeds (GameTestInfo.succeed). From (2, 2, 2) the watched, moved three
        // blocks over, stood in the neighbour's box and was discarded mid-test one run in three or four.
        Pig watcher = pig(helper, new BlockPos(0, 2, 0));
        Pig watched = pig(helper, new BlockPos(0, 2, 0));
        Vec3 from = watcher.position();
        Sequence sequence = Sequence.builder()
                .duration(1f)
                // The watched is behind-left of the watcher, so the keyed facing (straight on) is not the look-at's.
                // Both keep moving: a transform track with nothing new to write leaves its body alone, which would let
                // a look-at played before it pass by accident.
                .role("watcher", tracks -> tracks.lookAt("watched")
                        .transform(keys ->
                                keys.at(0f, 0f, 0f, 3f).at(1f, 0f, 0f, 3.5f).facing(0f, 0f, 0f)))
                .role(
                        "watched",
                        tracks ->
                                tracks.transform(keys -> keys.at(0f, 3f, 0f, 0f).at(1f, 3f, 0f, -1f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("watcher", watcher)
                .bind("watched", watched)
                .origin(from, 0f)
                .start();
        helper.runAfterDelay(3, () -> {
            float time = playing.time();
            assertTrue(
                    helper,
                    "the transform track has it where it is keyed, on its way: " + watcher.position(),
                    time > 0f && watcher.position().distanceTo(from.add(0, 0, 3 + 0.5 * time)) < NEAR);
            assertTrue(
                    helper,
                    "and the watched, listed after it, where it is keyed for this same tick: "
                            + watched.position().subtract(from) + " at " + time + " s",
                    watched.position().distanceTo(from.add(3, 0, -time)) < NEAR);
            Vec3 to = watched.getEyePosition().subtract(watcher.getEyePosition());
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            assertTrue(helper, "the watched is off to one side, or this says nothing", Math.abs(yaw) > 100f);
            // a tick stale would be a third of a degree out, hence the tight tolerance
            assertEq(helper, "⭐ turned to it, not as the transform track keyed", yaw, watcher.getYRot(), 0.05f);
            playing.stop();
            helper.succeed();
        });
    }

    /**
     * A moved body has its AI off until the last playback holding it ends; a protected slot takes no damage while the
     * playback that protects it runs. A body that is only sent events keeps its AI.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyTheSequenceMovesStandsAsideAndIsGivenBack(GameTestHelper helper) {
        Pig moved = pig(helper, new BlockPos(2, 2, 2));
        Pig told = pig(helper, new BlockPos(3, 2, 2));
        moved.setNoAi(false);
        told.setNoAi(false);
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role("moved", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)))
                .role("told", tracks -> tracks.event(0.5f, "now"))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("moved", moved)
                .bind("told", told)
                .origin(moved)
                .protect("moved")
                .start();
        assertTrue(helper, "⭐ its AI is off while the sequence has it", moved.isNoAi());
        assertTrue(helper, "the sequence has it", playing.holds(moved) && Sequences.holds(moved));
        assertTrue(helper, "⭐ a slot only told things keeps its own AI", !told.isNoAi() && !playing.holds(told));
        float health = moved.getHealth();
        moved.hurt(helper.getLevel().damageSources().generic(), 3f);
        assertEq(helper, "⭐ a blow does nothing to a protected body", health, moved.getHealth(), 1e-4f);
        assertTrue(
                helper,
                "⭐ and not by a flag that is saved with it: a server stopped now would save it as it should be",
                !moved.isInvulnerable());
        float other = told.getHealth();
        told.hurt(helper.getLevel().damageSources().generic(), 3f);
        assertTrue(helper, "one not protected is hurt as ever", told.getHealth() < other);
        SequencePlayer second = Sequences.play(helper.getLevel(), sequence)
                .bind("moved", moved)
                .origin(moved)
                .start();
        playing.stop();
        assertTrue(helper, "⭐ the first to end does not free a body the second still has", moved.isNoAi());
        moved.hurt(helper.getLevel().damageSources().generic(), 3f);
        assertTrue(helper, "the first one's protection ended with it", moved.getHealth() < health);
        second.stop();
        assertTrue(helper, "⭐ given back when the last playback ends: AI on", !moved.isNoAi());
        assertTrue(helper, "and nothing has it", !Sequences.holds(moved));
        helper.succeed();
    }

    /** The brain and the controller of a prefab saved meanwhile are others, held as those were. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHeldBodyIsHeldStillOnceItsPrefabIsSaved(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject();
            root.addComponent(new StateTreeComponent());
            root.addComponent(new ControllerComponent());
            return root;
        });
        StateTreeComponent brain = ESEntityRuntime.find(body, StateTreeComponent.class);
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("body", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .origin(body)
                .start();
        SequencePlayer second = Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .origin(body)
                .start();
        assertTrue(helper, "its brain is paused", brain.isPaused());
        assertEq(
                helper,
                "its walk and view ignored, by each",
                4,
                MoverPrefabs.controller(body).ignoreMoveInputCount()
                        + MoverPrefabs.controller(body).ignoreLookInputCount());
        buildAnew(body);
        StateTreeComponent next = ESEntityRuntime.find(body, StateTreeComponent.class);
        ControllerComponent controller = MoverPrefabs.controller(body);
        assertTrue(helper, "another brain", next != brain);
        assertTrue(helper, "⭐ paused too", next.isPaused());
        assertEq(helper, "⭐ its walk ignored by each still", 2, controller.ignoreMoveInputCount());
        assertEq(helper, "⭐ and its view", 2, controller.ignoreLookInputCount());
        playing.stop();
        assertTrue(helper, "the second has it still", next.isPaused() && controller.ignoreMoveInputCount() == 1);
        second.stop();
        assertTrue(helper, "⭐ its brain given back", !next.isPaused());
        assertEq(
                helper,
                "⭐ and its walk and view",
                0,
                controller.ignoreMoveInputCount() + controller.ignoreLookInputCount());
        buildAnew(body);
        assertTrue(
                helper,
                "⭐ and one saved later is let be",
                !ESEntityRuntime.find(body, StateTreeComponent.class).isPaused()
                        && MoverPrefabs.controller(body).ignoreMoveInputCount() == 0);
        helper.succeed();
    }

    /**
     * A mob saved with AI off by a playback that never ended (server stopped, chunk unloaded) gets its AI back when
     * loaded; one whose AI somebody else switched off stays off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobSavedWhileASequenceHadItIsPutRightWhenItIsLoaded(GameTestHelper helper) {
        Pig held = pig(helper, new BlockPos(2, 2, 2));
        held.setNoAi(false);
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("held", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("held", held)
                .origin(held)
                .start();
        // a mid-playback save, loaded into a body the playback never knew
        CompoundTag saved = held.saveWithoutId(new CompoundTag());
        assertTrue(helper, "it is saved with its AI off", saved.getBoolean("NoAI"));
        Pig loaded = EntityType.PIG.create(helper.getLevel());
        loaded.load(saved);
        loaded.setUUID(java.util.UUID.randomUUID());
        loaded.setPos(helper.absoluteVec(new Vec3(4.5, 2, 2.5)));
        assertTrue(helper, "and loaded that way", loaded.isNoAi());
        helper.getLevel().addFreshEntity(loaded);
        assertTrue(helper, "⭐ put right as it joins the level", !loaded.isNoAi());
        assertTrue(helper, "the one the playback still has is left to it", held.isNoAi());
        Pig still = pig(helper, new BlockPos(2, 2, 4));
        still.setNoAi(true);
        SequencePlayer other = Sequences.play(helper.getLevel(), sequence)
                .bind("held", still)
                .origin(still)
                .start();
        other.stop();
        assertTrue(helper, "⭐ off before, off after", still.isNoAi());
        playing.stop();
        loaded.discard();
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anApproachBringsABodyToItsMarkOverItsLength(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        Vec3 from = body.position();
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("body", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 2f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .origin(from, 0f)
                .approach(0.5f)
                .start();
        assertTrue(
                helper,
                "⭐ not put on its mark at the start: " + body.position(),
                body.position().distanceTo(from) < NEAR);
        // 5 ticks = half the approach
        helper.runAfterDelay(5, () -> {
            double gone = body.position().z - from.z;
            assertTrue(helper, "⭐ part of the way at " + playing.time() + " s: " + gone, gone > 0.3 && gone < 1.7);
        });
        helper.runAfterDelay(14, () -> {
            assertTrue(
                    helper,
                    "on its mark once the approach is over: " + body.position(),
                    body.position().distanceTo(from.add(0, 0, 2)) < NEAR);
            playing.stop();
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPairedSequenceIsLaidOutFromTheAttackerTowardsTheVictim(GameTestHelper helper) {
        Pig attacker = pig(helper, new BlockPos(2, 2, 2));
        Pig victim = pig(helper, new BlockPos(2, 2, 2));
        Vec3 from = attacker.position();
        // victim to the level's -X, so the sequence's ahead is -X
        victim.moveTo(from.x - 3, from.y, from.z, 0f, 0f);
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role(
                        "attacker",
                        tracks ->
                                tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f).facing(0f, 0f, 0f)))
                .role(
                        "victim",
                        tracks ->
                                tracks.transform(keys -> keys.at(0f, 0f, 0f, 2f).facing(0f, 180f, 0f)))
                .build();
        SequencePlayer playing = Sequences.playPaired(
                        helper.getLevel(), sequence, "attacker", attacker, "victim", victim)
                .start();
        assertTrue(
                helper,
                "both are in their slots",
                playing.entity("attacker") == attacker && playing.entity("victim") == victim);
        assertTrue(
                helper,
                "⭐ the victim is put two blocks from the attacker, the way it was from it: " + victim.position(),
                victim.position().distanceTo(from.add(-2, 0, 0)) < NEAR);
        assertEq(helper, "the attacker faces it", 90f, attacker.getYRot(), 0.01f);
        assertEq(helper, "and it faces back", -90f, Mth.wrapDegrees(victim.getYRot()), 0.01f);
        playing.stop();
        helper.succeed();
    }

    /** Stopping from inside an event listener: nothing after it in that step is played or said. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aListenerMayStopThePlaybackItIsListeningTo(GameTestHelper helper) {
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .event(0f, "first")
                .event(0f, "second")
                .role("nobody", tracks -> tracks.event(0f, "third"))
                .build();
        List<String> said = new ArrayList<>();
        List<Boolean> finished = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .onEvent(event -> {
                    said.add(event.name());
                    event.player().stop();
                })
                .onFinished(finished::add)
                .start();
        assertTrue(helper, "⭐ stopped, and nothing thrown on the way out", playing != null && playing.isFinished());
        assertEq(helper, "only what was said before it stopped", 1, said.size());
        assertEq(helper, "told once", List.of(false), finished);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFirstMomentIsSaidOnceHoweverLongItIsHeldThere(GameTestHelper helper) {
        Sequence sequence = Sequence.builder().duration(1f).event(0f, "start").build();
        List<String> said = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .onEvent(event -> said.add(event.name()))
                .start();
        playing.pause();
        helper.runAfterDelay(3, () -> {
            playing.resume();
        });
        helper.runAfterDelay(6, () -> {
            assertEq(helper, "⭐ once", List.of("start"), said);
            playing.stop();
            helper.succeed();
        });
    }

    /** The mover of a prefab saved meanwhile stands where the last one did, but level. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyKeyedToLookUpOrDownStillDoesOnceItsPrefabIsSaved(GameTestHelper helper) {
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("body", tracks -> tracks.transform(keys -> keys.key(0f, 0f, 0f, 0f, 0f, 30f)))
                .build();
        List<SequencePlayer> playing = new ArrayList<>();
        List<Pig> bodies = List.of(pig(helper, new BlockPos(1, 2, 1)), pig(helper, new BlockPos(3, 2, 3)));
        for (Pig body : bodies) {
            MoverPrefabs.giveBody(body, () -> {
                CharacterMovementComponent mover = new CharacterMovementComponent();
                mover.settings().get(CharacterMovementSettings.TYPE).shouldRemainVertical = false;
                ESObject root = new ESObject();
                root.addComponent(mover);
                return root;
            });
            playing.add(Sequences.play(helper.getLevel(), sequence)
                    .bind("body", body)
                    .origin(body)
                    .start());
        }
        Pig saved = bodies.getFirst();
        MovementComponent was = ESEntityRuntime.drivingMover(saved);
        assertEq(helper, "pitched as it is keyed", 30f, was.state().pitch, 1e-2f);
        buildAnew(saved);
        assertTrue(helper, "another mover", ESEntityRuntime.drivingMover(saved) != was);
        helper.runAfterDelay(4, () -> {
            assertEq(
                    helper,
                    "one let be keeps it",
                    30f,
                    ESEntityRuntime.drivingMover(bodies.getLast()).state().pitch,
                    1e-2f);
            assertEq(
                    helper,
                    "⭐ and so does the one saved",
                    30f,
                    ESEntityRuntime.drivingMover(saved).state().pitch,
                    1e-2f);
            playing.forEach(SequencePlayer::stop);
            helper.succeed();
        });
    }

    /** A name nobody registered plays nothing: {@code start()} returns null. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSequenceIsPlayedByTheNameItWasRegisteredUnder(GameTestHelper helper) {
        String ref = "estest:sequence_named";
        Sequences.unregister(ref);
        Sequence sequence =
                Sequences.register(ref, Sequence.builder().duration(0.2f).build());
        assertTrue(helper, "found by its name", Sequences.find(ref, false) == sequence);
        SequencePlayer playing = Sequences.play(helper.getLevel(), ref).start();
        assertTrue(helper, "played by its name", playing != null && playing.sequence() == sequence);
        playing.stop();
        assertTrue(
                helper,
                "⭐ no sequence, no playback",
                Sequences.play(helper.getLevel(), "estest:sequence_nobody_registered")
                                .start()
                        == null);
        Sequences.unregister(ref);
        helper.succeed();
    }

    /** Keys are in the origin's space: with the origin turned 90 degrees, a key along +Z moves the body sideways. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTransformTrackPutsABodyWhereTheSequenceHasItFromItsOrigin(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        Vec3 from = body.position();
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role(
                        "body",
                        tracks -> tracks.transform(keys ->
                                keys.at(0f, 0f, 0f, 0f).at(1f, 0f, 0f, 1f).facing(0f, 0f, 0f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .origin(from, 90f)
                .start();
        helper.runAfterDelay(6, () -> {
            float time = playing.time();
            assertTrue(helper, "it has played on", time > 0.2f && time < 0.5f);
            // yaw 90 faces -X, so the origin's +Z is the level's -X
            Vec3 expected = from.add(-time, 0, 0);
            assertTrue(
                    helper,
                    "⭐ along the origin's facing, not the level's: " + body.position() + " for " + expected,
                    body.position().distanceTo(expected) < NEAR);
            assertEq(helper, "faces the way the origin does", 90f, body.getYRot(), 0.01f);
            playing.stop();
            helper.succeed();
        });
    }

    /**
     * A transform measured from where its body starts (doc 69 §34): two bodies far apart, turned different ways, each
     * step one block back from wherever it stands, wherever the sequence is laid out. A role its playback gives an
     * origin of its own is measured from that instead of the sequence's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTransformMeasuredFromItsStartMovesItsBodyFromWhereItStands(GameTestHelper helper) {
        Pig near = pig(helper, new BlockPos(1, 2, 1));
        near.moveTo(near.getX(), near.getY(), near.getZ(), 90f, 0f);
        Pig far = pig(helper, new BlockPos(4, 2, 4));
        far.moveTo(far.getX(), far.getY(), far.getZ(), 0f, 0f);
        Pig given = pig(helper, new BlockPos(1, 2, 4));
        Vec3 nearFrom = near.position();
        Vec3 farFrom = far.position();
        // the origin the playback gives the third role: a marker standing two blocks off it, facing north
        ArmorStand marker = EntityType.ARMOR_STAND.create(helper.getLevel());
        Vec3 markedAt = helper.absoluteVec(new Vec3(3.5, 2, 1.5));
        marker.moveTo(markedAt.x, markedAt.y, markedAt.z, 180f, 0f);
        // a step back, turned a little: the facing keyed from its own facing too
        Consumer<TransformTrack.Builder> stepBack =
                keys -> keys.at(0f, 0f, 0f, 0f).at(1f, 0f, 0f, -1f).facing(0f, 30f, 0f);
        Sequence sequence = Sequence.builder()
                .duration(1f)
                .role("near", tracks -> tracks.transform(keys -> stepBack.accept(keys.fromStart())))
                .role("far", tracks -> tracks.transform(keys -> stepBack.accept(keys.fromStart())))
                .role("given", tracks -> tracks.transform(stepBack))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("near", near)
                .bind("far", far)
                .bind("given", given)
                // somewhere none of them is, turned another way: theirs, not this, is what they move from
                .origin(helper.absoluteVec(new Vec3(0.5, 2, 0.5)), 45f)
                .roleOrigin("given", marker)
                .start();
        assertTrue(helper, "played", playing != null);
        helper.runAfterDelay(30, () -> {
            assertTrue(helper, "played out", playing.isFinished());
            // yaw 90 faces -X: a step back is +X
            Vec3 nearTo = nearFrom.add(1, 0, 0);
            assertTrue(
                    helper,
                    "⭐ one block back from where it stood, its own way: " + near.position() + " for " + nearTo,
                    // across only: let go at the end, a body falls to the floor
                    near.position().subtract(nearTo).horizontalDistance() < NEAR);
            assertTrue(
                    helper,
                    "⭐ turned 30 from the way it stood: " + near.getYRot(),
                    Mth.degreesDifferenceAbs(near.getYRot(), 120f) < 0.5f);
            // yaw 0 faces +Z: a step back is -Z
            Vec3 farTo = farFrom.add(0, 0, -1);
            assertTrue(
                    helper,
                    "⭐ and the other from where it stood: " + far.position() + " for " + farTo,
                    far.position().subtract(farTo).horizontalDistance() < NEAR);
            assertTrue(
                    helper,
                    "⭐ turned 30 from the way it stood: " + far.getYRot(),
                    Mth.degreesDifferenceAbs(far.getYRot(), 30f) < 0.5f);
            // the marker faces north (-Z): a step back is +Z, from the marker
            Vec3 givenTo = markedAt.add(0, 0, 1);
            assertTrue(
                    helper,
                    "⭐ the role given an origin is measured from it: " + given.position() + " for " + givenTo,
                    given.position().subtract(givenTo).horizontalDistance() < NEAR);
            assertTrue(
                    helper,
                    "⭐ turned 30 from the way the marker faces: " + given.getYRot(),
                    Mth.degreesDifferenceAbs(given.getYRot(), 210f) < 0.5f);
            near.discard();
            far.discard();
            given.discard();
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStoppedSequencePutsBackWhatItsTracksWereToldTo(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        Vec3 from = body.position();
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role(
                        "body",
                        tracks -> tracks.transform(
                                keys -> keys.at(0f, 1f, 0f, 1f).whenFinished(SequenceTrack.WhenFinished.RESTORE)))
                .build();
        List<Boolean> finished = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .origin(from, 0f)
                .onFinished(finished::add)
                .start();
        assertTrue(helper, "moved at once", body.position().distanceTo(from.add(1, 0, 1)) < NEAR);
        helper.runAfterDelay(3, () -> {
            playing.stop();
            assertTrue(helper, "⭐ back where it stood", body.position().distanceTo(from) < NEAR);
            assertEq(helper, "told it was stopped, not played out", List.of(false), finished);
            assertTrue(helper, "over", playing.isFinished());
            assertTrue(
                    helper,
                    "and forgotten",
                    !Sequences.playing(helper.getLevel()).contains(playing));
            helper.succeed();
        });
    }

    /** Events fire once and in order, one keyed at time 0 included, and carry the body bound to their slot. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eventsAreSaidOnceAsTheSequencePlaysThroughThem(GameTestHelper helper) {
        Pig victim = pig(helper, new BlockPos(2, 2, 2));
        Sequence sequence = Sequence.builder()
                .duration(0.5f)
                .event(0f, "start")
                .role("victim", tracks -> tracks.event(0.2f, "kill"))
                .event(0.4f, "late")
                .build();
        List<String> said = new ArrayList<>();
        List<Entity> about = new ArrayList<>();
        List<Boolean> finished = new ArrayList<>();
        Sequences.play(helper.getLevel(), sequence)
                .bind("victim", victim)
                .onEvent(event -> said.add(event.name()))
                .onEvent("kill", event -> about.add(event.entity()))
                .onFinished(finished::add)
                .start();
        assertEq(helper, "⭐ what is keyed at the first moment is said at the start", List.of("start"), said);
        helper.runAfterDelay(14, () -> {
            assertEq(helper, "each once, in order", List.of("start", "kill", "late"), said);
            assertEq(helper, "about the body in the slot", List.of((Entity) victim), about);
            assertEq(helper, "played out", List.of(true), finished);
            helper.succeed();
        });
    }

    /** Started paused, even the time-0 event waits; a seek then skips what it passes over. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSeekSaysNothingOfWhatItPassesOver(GameTestHelper helper) {
        Sequence sequence = Sequence.builder()
                .duration(0.6f)
                .event(0f, "start")
                .event(0.2f, "kill")
                .event(0.5f, "late")
                .build();
        List<String> said = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .paused()
                .onEvent(event -> said.add(event.name()))
                .start();
        assertEq(helper, "held: nothing said yet", List.of(), said);
        playing.seek(0.3f);
        playing.resume();
        helper.runAfterDelay(10, () -> {
            assertEq(helper, "⭐ only what it played through", List.of("late"), said);
            helper.succeed();
        });
    }

    /** Each level tick advances one tick times the rate, and none while paused. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlaybackKeepsTimeByItsLevelsTicks(GameTestHelper helper) {
        SequencePlayer playing = Sequences.play(
                        helper.getLevel(), Sequence.builder().duration(60f).build())
                .start();
        float[] at = new float[3];
        helper.runAfterDelay(2, () -> at[0] = playing.time());
        helper.runAfterDelay(6, () -> {
            assertEq(helper, "four ticks, a fifth of a second", 0.2f, playing.time() - at[0], 1e-4f);
            playing.setRate(2f);
            at[1] = playing.time();
        });
        helper.runAfterDelay(10, () -> {
            assertEq(helper, "at twice the rate, twice as far", 0.4f, playing.time() - at[1], 1e-4f);
            playing.pause();
            at[2] = playing.time();
        });
        helper.runAfterDelay(14, () -> {
            assertEq(helper, "⭐ paused, it stays", at[2], playing.time(), 1e-6f);
            playing.stop();
            helper.succeed();
        });
    }

    /** The montage follows the sequence's time, seeks included, and is stopped when the sequence leaves the section. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAnimationTrackPlaysItsClipAsAMontageWhileTheSequenceIsInIt(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        AnimationBlueprintComponent blueprint = giveBlueprint(
                body,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> "swing".equals(ref)
                        ? constX("swing", "spine", 7f, 2f, false)
                        : "idle".equals(ref) ? constX("idle", "spine", 1f, 1f, true) : null));
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role(
                        "body",
                        tracks -> tracks.animation(
                                "",
                                // no blend out, so a montage let go is gone at once rather than blending out
                                sections -> sections.section(AnimationTrack.Section.clip("swing", 0.1f, 1.5f)
                                        .withBlend(0f, 0f))))
                .build();
        SequencePlayer playing =
                Sequences.play(helper.getLevel(), sequence).bind("body", body).start();
        assertTrue(
                helper,
                "nothing before its section",
                blueprint.montages().instances().isEmpty());
        helper.runAfterDelay(6, () -> {
            MontageInstance live = playing(blueprint);
            assertTrue(helper, "⭐ playing inside its section", live != null);
            assertTrue(
                    helper,
                    "the clip, as a montage of it: " + live.assetRef(),
                    "swing".equals(DynamicMontage.clipOf(live.assetRef())));
            assertEq(helper, "where the sequence has it", playing.time() - 0.1f, live.position(), 0.11f);
            playing.seek(1f);
            assertEq(helper, "⭐ a seek takes the montage with it", 0.9f, live.position(), 1e-3f);
            // past the section but before the clip's own end: the sequence lets go, not the clip running out
            playing.seek(1.9f);
            assertTrue(helper, "⭐ let go once the sequence has left its section", playing(blueprint) == null);
            playing.stop();
            helper.succeed();
        });
    }

    private static MontageInstance playing(AnimationBlueprintComponent blueprint) {
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isPlaying()) {
                return instance;
            }
        }
        return null;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPropertyTrackWritesAComponentsNumberAndPutsItBack(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        AnimationBlueprintComponent blueprint = giveBlueprint(
                body, montageSlotBlueprint("idle"), clipLibrary(), root -> root.addComponent(new CameraComponent()));
        CameraComponent camera = blueprint.owner().getComponent(CameraComponent.class);
        camera.fov = 55f;
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role(
                        "body",
                        tracks -> tracks.property("camera", "fieldOfView", keys -> keys.key(0f, 70f)
                                .key(1f, 30f)))
                .build();
        SequencePlayer playing =
                Sequences.play(helper.getLevel(), sequence).bind("body", body).start();
        assertEq(helper, "written at once", 70f, camera.fov, 1e-4f);
        helper.runAfterDelay(4, () -> {
            assertEq(helper, "⭐ where its curve is", 70f - 40f * playing.time(), camera.fov, 1e-3f);
            playing.stop();
            assertEq(helper, "⭐ and back to what it was", 55f, camera.fov, 1e-4f);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPrefabSavedWhileItsNumberIsKeyedIsLeftWithTheNumberItWasSavedWith(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        float[] saved = {55f};
        MoverPrefabs.giveBody(body, () -> {
            CameraComponent camera = new CameraComponent();
            camera.fov = saved[0];
            ESObject root = new ESObject();
            root.addComponent(camera);
            return root;
        });
        CameraComponent camera = ESEntityRuntime.find(body, CameraComponent.class);
        Sequence sequence = Sequence.builder()
                .duration(5f)
                .role("body", tracks -> tracks.property("camera", "fieldOfView", keys -> keys.key(0f, 70f)))
                .build();
        SequencePlayer playing =
                Sequences.play(helper.getLevel(), sequence).bind("body", body).start();
        assertEq(helper, "keyed", 70f, camera.fov, 1e-4f);
        saved[0] = 40f;
        buildAnew(body);
        CameraComponent next = ESEntityRuntime.find(body, CameraComponent.class);
        assertTrue(helper, "another camera", next != camera);
        assertEq(helper, "as it was saved", 40f, next.fov, 1e-4f);
        playing.seek(1f);
        assertEq(helper, "⭐ keyed too", 70f, next.fov, 1e-4f);
        playing.stop();
        assertEq(helper, "⭐ and back to what it was saved with", 40f, next.fov, 1e-4f);
        helper.succeed();
    }

    /** As its prefab saved has it, but at once: by the next tick another test's library may be the one asked. */
    private static void buildAnew(Entity body) {
        ESEntityRuntime.of(body).reloadAtNextTick();
        ESLevelRuntime.tick(body);
    }

    /**
     * Seeking or pausing from the last moment's listener keeps the playback alive; seeking back to 0 is how a script
     * loops a sequence.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aListenerOfTheLastMomentMaySendTheSequenceBackOrHoldItThere(GameTestHelper helper) {
        Sequence sequence = Sequence.builder()
                .duration(0.2f)
                .event(0f, "start")
                .event(0.2f, "end")
                .build();
        List<String> said = new ArrayList<>();
        List<Boolean> finished = new ArrayList<>();
        int[] ends = new int[1];
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .onEvent(event -> said.add(event.name()))
                .onEvent("end", event -> {
                    if (++ends[0] == 1) {
                        event.player().seek(0f);
                    } else if (ends[0] == 2) {
                        event.player().pause();
                    }
                })
                .onFinished(finished::add)
                .start();
        helper.runAfterDelay(6, () -> {
            assertEq(helper, "⭐ sent back to its start, it plays from there", List.of("start", "end", "start"), said);
            assertTrue(helper, "and is not over", !playing.isFinished() && finished.isEmpty());
        });
        helper.runAfterDelay(12, () -> {
            assertEq(helper, "round again to its end", List.of("start", "end", "start", "end"), said);
            assertTrue(helper, "⭐ held at its end, it is held", playing.isPaused() && finished.isEmpty());
            assertEq(helper, "at its end", 0.2f, playing.time(), 1e-5f);
            playing.resume();
        });
        helper.runAfterDelay(15, () -> {
            assertEq(helper, "resumed, its end is not said again", 4, said.size());
            assertEq(helper, "and now it is over, played out", List.of(true), finished);
            helper.succeed();
        });
    }

    /** A track that throws as it starts or as it plays. Not registered: it is never saved. */
    private record Faulty(boolean asItStarts) implements SequenceTrack {

        static final SequenceTrackType<Faulty> TYPE = new SequenceTrackType<>(
                        "estest:faulty", Faulty.class, track -> new CompoundTag(), tag -> new Faulty(true))
                .playedBy((track, context) -> {
                    if (track.asItStarts) {
                        throw new IllegalStateException("made to, as it starts");
                    }
                    return (time, previous, played) -> {
                        throw new IllegalStateException("made to, as it plays");
                    };
                });

        @Override
        public SequenceTrackType<?> type() {
            return TYPE;
        }
    }

    /** Whether it throws as it starts or as it plays; what the tracks before it did is restored too. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTrackThatThrowsEndsThePlaybackAndLeavesNothingHeld(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        body.setNoAi(false);
        Vec3 from = body.position();
        for (boolean asItStarts : new boolean[] {true, false}) {
            String when = asItStarts ? "as it starts: " : "as it plays: ";
            Sequence sequence = Sequence.builder()
                    .duration(5f)
                    .role(
                            "body",
                            tracks -> tracks.transform(
                                    keys -> keys.at(0f, 1f, 0f, 1f).whenFinished(SequenceTrack.WhenFinished.RESTORE)))
                    .track(new Faulty(asItStarts))
                    .build();
            List<Boolean> finished = new ArrayList<>();
            SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                    .bind("body", body)
                    .origin(from, 0f)
                    .onFinished(finished::add)
                    .start();
            assertTrue(helper, when + "⭐ over, and nothing thrown at whoever played it", playing.isFinished());
            assertEq(helper, when + "told it was stopped", List.of(false), finished);
            assertTrue(
                    helper,
                    when + "⭐ not left playing",
                    !Sequences.playing(helper.getLevel()).contains(playing));
            assertTrue(helper, when + "⭐ the body is its own", !body.isNoAi() && !Sequences.holds(body));
            assertTrue(
                    helper,
                    when + "and where it stood: " + body.position(),
                    body.position().distanceTo(from) < NEAR);
        }
        helper.succeed();
    }

    /**
     * The restore goes back to the state before the first sequence, not what the second found (the first one's
     * writes), in either stop order.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoSequencesThatPutABodyBackLeaveItAsItWasBeforeEither(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        AnimationBlueprintComponent blueprint = giveBlueprint(
                body, montageSlotBlueprint("idle"), clipLibrary(), root -> root.addComponent(new CameraComponent()));
        CameraComponent camera = blueprint.owner().getComponent(CameraComponent.class);
        camera.fov = 55f;
        Vec3 from = body.position();
        SequencePlayer first = Sequences.play(helper.getLevel(), putAndPutBack(1f, 70f))
                .bind("body", body)
                .origin(from, 0f)
                .start();
        SequencePlayer second = Sequences.play(helper.getLevel(), putAndPutBack(2f, 30f))
                .bind("body", body)
                .origin(from, 0f)
                .start();
        assertEq(helper, "the second's, written last", 30f, camera.fov, 1e-4f);
        assertTrue(helper, "and where it has the body", body.position().distanceTo(from.add(0, 0, 2)) < NEAR);

        first.stop();
        assertEq(helper, "⭐ the first to end puts nothing back while the second plays on", 30f, camera.fov, 1e-4f);
        assertTrue(helper, "nor the body", body.position().distanceTo(from.add(0, 0, 2)) < NEAR);

        second.stop();
        assertEq(helper, "⭐ the last to end puts back what it was before either", 55f, camera.fov, 1e-4f);
        assertTrue(
                helper,
                "⭐ and the body where it stood before either: " + body.position(),
                body.position().distanceTo(from) < NEAR);

        // reverse stop order
        first = Sequences.play(helper.getLevel(), putAndPutBack(1f, 70f))
                .bind("body", body)
                .origin(from, 0f)
                .start();
        second = Sequences.play(helper.getLevel(), putAndPutBack(2f, 30f))
                .bind("body", body)
                .origin(from, 0f)
                .start();
        second.stop();
        first.stop();
        assertEq(helper, "whichever ends first", 55f, camera.fov, 1e-4f);
        assertTrue(helper, "the body too", body.position().distanceTo(from) < NEAR);
        helper.succeed();
    }

    private static Sequence putAndPutBack(float along, float fov) {
        return Sequence.builder()
                .duration(5f)
                .role("body", tracks -> tracks.transform(
                                keys -> keys.at(0f, 0f, 0f, along).whenFinished(SequenceTrack.WhenFinished.RESTORE))
                        .property("camera", "fieldOfView", keys -> keys.key(0f, fov)))
                .build();
    }

    private static final ResourceLocation PROP = ResourceLocation.fromNamespaceAndPath("estest", "sequence_prop");

    /** Spawned bodies are removed whether the playback is stopped or plays out; a kept one is released instead. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatASequenceSpawnsGoesWithItUnlessItIsKept(GameTestHelper helper) {
        Prefabs.register(PROP, () -> new ESObject("Prop"));
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
        Sequence sequence = Sequence.builder()
                .duration(0.2f)
                .spawn("prop", PROP.toString(), tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 1f)))
                .spawnAndKeep("kept", PROP.toString(), tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f)))
                .spawn("nothing", "estest:no_such_prefab", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)))
                .build();

        SequencePlayer stopped =
                Sequences.play(helper.getLevel(), sequence).origin(at, 0f).start();
        Entity prop = stopped.entity("prop");
        Entity kept = stopped.entity("kept");
        assertTrue(helper, "⭐ spawned, both", prop != null && kept != null && prop.isAlive() && kept.isAlive());
        assertTrue(helper, "where the sequence has it", prop.position().distanceTo(at.add(0, 0, 1)) < NEAR);
        assertTrue(helper, "and the sequence's for the while", stopped.holds(prop) && Sequences.holds(prop));
        assertTrue(helper, "a prefab nobody has is nobody, and the rest plays", stopped.entity("nothing") == null);
        stopped.stop();
        assertTrue(helper, "⭐ stopped: what it spawned is taken away", prop.isRemoved());
        assertTrue(helper, "⭐ what it was to keep is left, its own", kept.isAlive() && !Sequences.holds(kept));
        kept.discard();

        SequencePlayer played =
                Sequences.play(helper.getLevel(), sequence).origin(at, 0f).start();
        Entity again = played.entity("prop");
        Entity keptAgain = played.entity("kept");
        helper.runAfterDelay(8, () -> {
            assertTrue(helper, "played out", played.isFinished());
            assertTrue(helper, "⭐ and its spawn gone with it", again != null && again.isRemoved());
            assertTrue(helper, "the one to keep still there", keptAgain != null && keptAgain.isAlive());
            keptAgain.discard();
            helper.succeed();
        });
    }

    /**
     * What a sequence spawns faces the way its origin does, its prefab's front (−Z) ahead (doc 84): a body at yaw 90
     * whose root's forward is west, not one turned round.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatASequenceSpawnsFacesTheWayItsOriginDoes(GameTestHelper helper) {
        Prefabs.register(PROP, () -> new ESObject("Prop"));
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
        Sequence sequence = Sequence.builder()
                .duration(0.2f)
                .spawn("prop", PROP.toString(), tracks -> {})
                .build();
        SequencePlayer playing =
                Sequences.play(helper.getLevel(), sequence).origin(at, 90f).start();
        Entity prop = playing.entity("prop");
        assertTrue(helper, "spawned", prop != null);
        assertEq(
                helper, "⭐ facing as the origin, Minecraft's yaw 90", 0f, Mth.wrapDegrees(prop.getYRot() - 90f), 0.01f);
        Vector3f forward =
                ESEntityRuntime.instance(prop, ESMount.BODY).root().transform().levelForward();
        assertTrue(helper, "⭐ its prefab's front, west: " + forward, forward.distance(-1f, 0f, 0f) < 1e-3f);
        playing.stop();
        helper.succeed();
    }

    /**
     * A spawned prefab with a lifetime track is there inside its section only: made as the section begins, taken away
     * as it ends, made anew by a seek back into it. Its events are said inside alone — the one keyed where it comes in
     * too, when that is played through.
     */
    @GameTest(template = "empty", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aSpawnedPrefabIsThereOnlyInsideItsLifetime(GameTestHelper helper) {
        Prefabs.register(PROP, () -> new ESObject("Prop"));
        Vec3 from = helper.absoluteVec(new Vec3(0.5, 2, 0.5));
        Sequence sequence = Sequence.builder()
                .duration(3f)
                .spawn("made", PROP.toString(), tracks -> tracks.lifetime(new LifetimeTrack.Section(1f, 1f))
                        .transform(keys -> keys.at(0f, 0f, 0f, 0f))
                        .event(0.5f, "before")
                        .event(1f, "came")
                        .event(1.5f, "inside")
                        .event(2.5f, "after"))
                .build();
        List<String> said = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .origin(from, 0f)
                .onEvent(event -> said.add(event.name()))
                .start();
        // counted in the level, a block around the origin: a neighbouring test's are outside it
        java.util.function.Supplier<List<StudioEntity>> around =
                () -> helper.getLevel().getEntitiesOfClass(StudioEntity.class, new AABB(from, from).inflate(1.5));
        assertTrue(helper, "it plays", playing != null && playing.isPlaying());
        assertTrue(
                helper,
                "⭐ not there before its section: " + around.get().size(),
                playing.entity("made") == null && around.get().isEmpty());
        Entity[] first = {null};
        helper.runAfterDelay(30, () -> {
            first[0] = playing.entity("made");
            assertTrue(
                    helper,
                    "⭐ there inside it, made by the sequence: " + around.get().size(),
                    first[0] != null && around.get().size() == 1 && around.get().get(0) == first[0]);
        });
        helper.runAfterDelay(50, () -> {
            assertTrue(
                    helper,
                    "⭐ taken away as its section ended: " + around.get().size(),
                    playing.entity("made") == null && around.get().isEmpty() && first[0].isRemoved());
            assertEq(helper, "⭐ said inside only, from where it came in", List.of("came", "inside"), said);
            playing.pause();
            playing.seek(1.2f);
            Entity again = playing.entity("made");
            assertTrue(
                    helper,
                    "⭐ a seek back in makes it anew",
                    again != null && again != first[0] && around.get().size() == 1);
            assertEq(helper, "and says nothing on the way", 2, said.size());
            playing.seek(0.2f);
            assertTrue(
                    helper,
                    "a seek out takes it away again",
                    again.isRemoved() && around.get().isEmpty());
            playing.stop();
            helper.succeed();
        });
    }

    private static final ResourceLocation STOPS_IT =
            ResourceLocation.fromNamespaceAndPath("estest", "sequence_stops_it");

    private static final ResourceLocation THROWS = ResourceLocation.fromNamespaceAndPath("estest", "sequence_throws");

    private static final String STOPPED_AT_ONCE = "estest:sequence_stopped_by_its_spawn";

    private static final String STOPPED_LATER = "estest:sequence_stopped_by_its_late_spawn";

    /** A spawned prefab's script whose Begin Play stops the playback that is making it. */
    private static final class StopsItsSequence extends ESComponent {
        static final String TYPE = "estest_stops_its_sequence";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onBeginPlay() {
            // by name: the level's other playbacks are other tests'
            if (level() instanceof ServerLevel level) {
                for (SequencePlayer player : Sequences.playing(level)) {
                    if (STOPPED_AT_ONCE.equals(player.ref()) || STOPPED_LATER.equals(player.ref())) {
                        player.stop();
                    }
                }
            }
        }
    }

    /** A spawned prefab's script whose Begin Play throws. */
    private static final class ThrowsAsItBegins extends ESComponent {
        static final String TYPE = "estest_throws_as_it_begins";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onBeginPlay() {
            throw new IllegalStateException("made to, as it begins play");
        }
    }

    /** The bodies of {@code prefab} standing near {@code at}. */
    private static List<StudioEntity> standing(GameTestHelper helper, ResourceLocation prefab, Vec3 at) {
        return helper.getLevel()
                .getEntitiesOfClass(
                        StudioEntity.class, new AABB(at, at).inflate(1.5), body -> prefab.equals(body.prefabRef()));
    }

    /**
     * A spawned prefab whose Begin Play stops the playback, made as the playback starts or as its lifetime brings it
     * in: the playback is over, and the body it was making goes with the rest rather than being left standing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnWhoseBeginPlayStopsThePlaybackIsTakenAwayWithIt(GameTestHelper helper) {
        ESComponents.register(StopsItsSequence.TYPE, StopsItsSequence::new);
        Prefabs.register(STOPS_IT, () -> {
            ESObject root = new ESObject("StopsIt");
            root.addComponent(new StopsItsSequence());
            return root;
        });
        if (!Sequences.has(STOPPED_AT_ONCE)) {
            Sequences.register(
                    STOPPED_AT_ONCE,
                    Sequence.builder()
                            .duration(2f)
                            .spawn("stopper", STOPS_IT.toString(), tracks -> {})
                            .build());
        }
        if (!Sequences.has(STOPPED_LATER)) {
            Sequences.register(
                    STOPPED_LATER,
                    Sequence.builder()
                            .duration(2f)
                            .spawn(
                                    "stopper",
                                    STOPS_IT.toString(),
                                    tracks -> tracks.lifetime(new LifetimeTrack.Section(0.2f, 1f)))
                            .build());
        }
        Vec3 from = helper.absoluteVec(new Vec3(0.5, 2, 0.5));
        List<Boolean> finished = new ArrayList<>();
        SequencePlayer atOnce = Sequences.play(helper.getLevel(), STOPPED_AT_ONCE)
                .origin(from, 0f)
                .onFinished(finished::add)
                .start();
        assertTrue(helper, "⭐ stopped as it began, by what it spawned", atOnce != null && atOnce.isFinished());
        assertEq(helper, "told it was stopped, once", List.of(false), finished);
        assertTrue(
                helper,
                "⭐ and what it spawned is not left standing: "
                        + standing(helper, STOPS_IT, from).size(),
                standing(helper, STOPS_IT, from).isEmpty());
        List<Boolean> laterFinished = new ArrayList<>();
        SequencePlayer later = Sequences.play(helper.getLevel(), STOPPED_LATER)
                .origin(from, 0f)
                .onFinished(laterFinished::add)
                .start();
        assertTrue(
                helper,
                "the other plays until its lifetime brings the spawn in",
                later != null
                        && later.isPlaying()
                        && standing(helper, STOPS_IT, from).isEmpty());
        helper.runAfterDelay(10, () -> {
            assertTrue(helper, "⭐ stopped by what its lifetime brought in", later.isFinished());
            assertEq(helper, "told it was stopped", List.of(false), laterFinished);
            assertTrue(
                    helper,
                    "⭐ and that body is not left standing either: "
                            + standing(helper, STOPS_IT, from).size(),
                    standing(helper, STOPS_IT, from).isEmpty());
            helper.succeed();
        });
    }

    /**
     * A spawned prefab whose Begin Play throws, made as the playback starts or as its lifetime brings it in: the
     * playback is stopped, nothing is thrown at whoever played it, and the body that threw is taken away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnWhoseBeginPlayThrowsStopsThePlaybackAndIsTakenAwayWithIt(GameTestHelper helper) {
        ESComponents.register(ThrowsAsItBegins.TYPE, ThrowsAsItBegins::new);
        Prefabs.register(THROWS, () -> {
            ESObject root = new ESObject("Throws");
            root.addComponent(new ThrowsAsItBegins());
            return root;
        });
        Vec3 from = helper.absoluteVec(new Vec3(0.5, 2, 0.5));
        List<Boolean> finished = new ArrayList<>();
        SequencePlayer atOnce = Sequences.play(
                        helper.getLevel(),
                        Sequence.builder()
                                .duration(2f)
                                .spawn("thrower", THROWS.toString(), tracks -> {})
                                .build())
                .origin(from, 0f)
                .onFinished(finished::add)
                .start();
        assertTrue(helper, "⭐ stopped as it began, and nothing thrown", atOnce != null && atOnce.isFinished());
        assertEq(helper, "told it was stopped", List.of(false), finished);
        assertTrue(
                helper,
                "⭐ the body that threw is not left standing: "
                        + standing(helper, THROWS, from).size(),
                standing(helper, THROWS, from).isEmpty());
        List<Boolean> laterFinished = new ArrayList<>();
        SequencePlayer later = Sequences.play(
                        helper.getLevel(),
                        Sequence.builder()
                                .duration(2f)
                                .spawn(
                                        "thrower",
                                        THROWS.toString(),
                                        tracks -> tracks.lifetime(new LifetimeTrack.Section(0.2f, 1f)))
                                .build())
                .origin(from, 0f)
                .onFinished(laterFinished::add)
                .start();
        assertTrue(
                helper,
                "the other plays until its lifetime brings the spawn in",
                later != null
                        && later.isPlaying()
                        && standing(helper, THROWS, from).isEmpty());
        helper.runAfterDelay(10, () -> {
            assertTrue(
                    helper,
                    "⭐ stopped by what its lifetime brought in throwing",
                    later.isFinished() && !Sequences.playing(helper.getLevel()).contains(later));
            assertEq(helper, "told it was stopped", List.of(false), laterFinished);
            assertTrue(
                    helper,
                    "⭐ and that body taken away: "
                            + standing(helper, THROWS, from).size(),
                    standing(helper, THROWS, from).isEmpty());
            helper.succeed();
        });
    }

    /**
     * A role with a lifetime track is the sequence's inside its section only: outside it the body is not held and its
     * keys do not move it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRoleIsTheSequencesOnlyInsideItsLifetime(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(0, 2, 0));
        Vec3 stood = body.position();
        Sequence sequence = Sequence.builder()
                .duration(3f)
                .role("who", tracks -> tracks.lifetime(new LifetimeTrack.Section(1f, 1f))
                        .transform(keys -> keys.at(0f, 2f, 0f, 0f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("who", body)
                .origin(stood, 0f)
                .paused()
                .start();
        assertTrue(helper, "it plays", playing != null && playing.isPaused());
        assertTrue(
                helper,
                "⭐ before its section the body is its own, where it stood",
                !Sequences.holds(body) && body.position().distanceTo(stood) < NEAR);
        assertTrue(helper, "and nobody to the sequence", playing.entity("who") == null);
        playing.seek(1.5f);
        assertTrue(
                helper,
                "⭐ inside it, held and put on its keys: " + body.position().subtract(stood),
                Sequences.holds(body) && body.position().distanceTo(stood.add(2, 0, 0)) < NEAR);
        assertTrue(helper, "and the sequence's to name", playing.entity("who") == body);
        playing.seek(2.5f);
        assertTrue(helper, "⭐ after it, let go", !Sequences.holds(body) && playing.entity("who") == null);
        playing.stop();
        helper.succeed();
    }

    /**
     * A disabled object is left out of the playing: its prefab is not spawned, the body handed in for its role is
     * nobody's to hold or move, its events are not said. The rest plays, and what was to follow it is keyed from the
     * origin as though it followed nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDisabledObjectIsLeftOutOfThePlaying(GameTestHelper helper) {
        Prefabs.register(PROP, () -> new ESObject("Prop"));
        Pig on = pig(helper, new BlockPos(0, 2, 0));
        Pig follower = pig(helper, new BlockPos(0, 2, 0));
        // away from the origin: keyed from it and keyed from the origin are then two different places
        Pig off = pig(helper, new BlockPos(2, 2, 2));
        Vec3 from = on.position();
        Vec3 stood = off.position();
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("off", tracks -> tracks.disabled()
                        .transform(keys -> keys.at(0f, 0f, 0f, -2f))
                        .event(0f, "said by the one left out"))
                .role("on", tracks -> tracks.transform(keys -> keys.at(0f, 2f, 0f, 0f))
                        .event(0f, "said"))
                .role("follower", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 2f, "off").placeOnly()))
                .spawn("left", PROP.toString(), tracks -> tracks.disabled().transform(keys -> keys.at(0f, 0f, 0f, 1f)))
                .spawn("made", PROP.toString(), tracks -> tracks.transform(keys -> keys.at(0f, -1f, 0f, 0f)))
                .build();
        List<String> said = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("off", off)
                .bind("on", on)
                .bind("follower", follower)
                .origin(from, 0f)
                .onEvent(event -> said.add(event.name()))
                .start();
        assertTrue(helper, "it plays", playing != null && playing.isPlaying());
        // counted in the level, not asked of the playback: a playback has no slot to ask a left-out object by. Both
        // are keyed a block from the origin, and the box is no wider than that: a neighbouring test's are outside it
        Entity made = playing.entity("made");
        List<StudioEntity> spawned =
                helper.getLevel().getEntitiesOfClass(StudioEntity.class, new AABB(from, from).inflate(1.5));
        assertTrue(
                helper,
                "⭐ of the two it was to spawn only the one that is on is there: " + spawned.size(),
                made != null && spawned.size() == 1 && spawned.get(0) == made);
        assertTrue(helper, "the body handed in for the other is not the sequence's", !Sequences.holds(off));
        assertTrue(
                helper,
                "⭐ and stands where it stood, not where its keys would have had it",
                off.position().distanceTo(stood) < NEAR);
        assertTrue(helper, "the rest plays", playing.holds(on) && on.position().distanceTo(from.add(2, 0, 0)) < NEAR);
        assertEq(helper, "⭐ its events are not said, the others are", List.of("said"), said);
        assertTrue(
                helper,
                "⭐ what was to follow it is keyed from the origin, not from where it stands: "
                        + follower.position().subtract(from),
                follower.position().distanceTo(from.add(1, 0, 0)) < NEAR);
        helper.runAfterDelay(3, () -> {
            // over the ground only: nobody holds it, so it may have settled onto the floor
            assertTrue(
                    helper,
                    "⭐ nor moved a few ticks in",
                    off.position().subtract(stood).horizontalDistance() < NEAR);
            assertTrue(helper, "while the rest is still held where it is keyed", playing.holds(on));
            playing.stop();
            helper.succeed();
        });
    }

    /** Edge cases of playback time: zero length, started past the end, a rate set before start, NaN inputs. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlaybackWithNoLengthOrStartedPastItsEndIsOverAtOnceAndSaysSo(GameTestHelper helper) {
        List<String> said = new ArrayList<>();
        List<Boolean> finished = new ArrayList<>();
        SequencePlayer none = Sequences.play(
                        helper.getLevel(),
                        Sequence.builder().duration(0f).event(0f, "only").build())
                .onEvent(event -> said.add(event.name()))
                .onFinished(finished::add)
                .start();
        Sequence short1 = Sequence.builder()
                .duration(0.5f)
                .event(0.1f, "passed")
                .event(0.5f, "end")
                .build();
        List<String> past = new ArrayList<>();
        List<Boolean> pastFinished = new ArrayList<>();
        SequencePlayer beyond = Sequences.play(helper.getLevel(), short1)
                .startAt(9f)
                .onEvent(event -> past.add(event.name()))
                .onFinished(pastFinished::add)
                .start();
        assertEq(helper, "begun where it ends, not past it", 0.5f, beyond.time(), 1e-6f);
        SequencePlayer fast = Sequences.play(
                        helper.getLevel(), Sequence.builder().duration(60f).build())
                .rate(2f)
                .start();
        SequencePlayer steady = Sequences.play(
                        helper.getLevel(), Sequence.builder().duration(60f).build())
                .rate(Float.NaN)
                .startAt(Float.NaN)
                .start();
        float[] at = new float[2];
        helper.runAfterDelay(2, () -> {
            at[0] = fast.time();
            at[1] = steady.time();
            steady.seek(Float.NaN);
            steady.setRate(Float.NaN);
        });
        helper.runAfterDelay(6, () -> {
            assertEq(helper, "⭐ no length: its one moment said once", List.of("only"), said);
            assertEq(helper, "⭐ and over, played out, once", List.of(true), finished);
            assertTrue(helper, "over", none.isFinished());
            assertEq(helper, "⭐ started at its end: nothing before it is said", List.of(), past);
            assertEq(helper, "and it is over, played out", List.of(true), pastFinished);
            assertEq(helper, "⭐ a rate said before it starts is its rate", 0.4f, fast.time() - at[0], 1e-4f);
            assertEq(
                    helper,
                    "⭐ a rate, a start and a seek that are no number change nothing",
                    0.2f,
                    steady.time() - at[1],
                    1e-4f);
            fast.stop();
            steady.stop();
            helper.succeed();
        });
    }

    /** A body removed mid-playback: the sequence plays on, and nothing is left held. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyGoneFromUnderASequenceIsPlayedOnWithout(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
        Pig other = pig(helper, new BlockPos(2, 2, 2));
        other.setNoAi(false);
        Vec3 from = body.position();
        Sequence sequence = Sequence.builder()
                .duration(0.5f)
                .role("body", tracks -> tracks.transform(
                                keys -> keys.at(0f, 0f, 0f, 0f).at(0.5f, 0f, 0f, 1f))
                        .event(0.3f, "late"))
                .role("other", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f)))
                .build();
        List<Entity> about = new ArrayList<>();
        List<Boolean> finished = new ArrayList<>();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("body", body)
                .bind("other", other)
                .origin(from, 0f)
                .onEvent("late", event -> about.add(event.entity()))
                .onFinished(finished::add)
                .start();
        helper.runAfterDelay(2, body::discard);
        helper.runAfterDelay(14, () -> {
            assertEq(helper, "⭐ played out all the same", List.of(true), finished);
            assertTrue(
                    helper,
                    "what it said of the body gone, it said of nobody",
                    about.size() == 1 && about.get(0) == null);
            assertTrue(helper, "⭐ and the other body is its own again", !other.isNoAi() && !Sequences.holds(other));
            // no stale hold count left behind: a new playback still takes and releases the other body
            SequencePlayer next = Sequences.play(helper.getLevel(), sequence)
                    .bind("other", other)
                    .origin(from, 0f)
                    .start();
            assertTrue(helper, "taken", other.isNoAi());
            next.stop();
            assertTrue(helper, "given back", !other.isNoAi());
            helper.succeed();
        });
    }

    /**
     * A montage ended by something else stays ended as the sequence plays on, and a seek starts it again (a playhead
     * dragged back into the section shows it). Its rate follows the sequence's pause and rate.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAnimationEndedUnderItsSectionIsBegunAgainWhereTheSequenceIsSent(GameTestHelper helper) {
        Pig body = pig(helper, new BlockPos(2, 2, 2));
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
                                "",
                                sections -> sections.section(AnimationTrack.Section.clip("swing", 0f, 4f)
                                        .withBlend(0f, 0f))))
                .build();
        SequencePlayer playing =
                Sequences.play(helper.getLevel(), sequence).bind("body", body).start();
        helper.runAfterDelay(3, () -> {
            MontageInstance live = playing(blueprint);
            assertTrue(helper, "playing in its section", live != null);
            assertEq(helper, "at the sequence's own rate", 1f, live.playRate(), 1e-6f);
            playing.pause();
            assertEq(helper, "⭐ held with the sequence", 0f, live.playRate(), 1e-6f);
            playing.resume();
            playing.setRate(2f);
        });
        helper.runAfterDelay(5, () -> {
            MontageInstance live = playing(blueprint);
            assertTrue(helper, "still playing", live != null);
            assertEq(helper, "⭐ and faster with it", 2f, live.playRate(), 1e-6f);
            playing.setRate(1f);
            blueprint.montages().stopInstance(live.instanceId(), 0f);
        });
        helper.runAfterDelay(9, () -> {
            assertTrue(
                    helper,
                    "⭐ ended by something else, it stays ended as the sequence plays on",
                    playing(blueprint) == null);
            playing.seek(1f);
            MontageInstance again = playing(blueprint);
            assertTrue(helper, "⭐ begun again where the sequence is sent", again != null);
            assertEq(helper, "at that moment of it", 1f, again.position(), 1e-3f);
            playing.stop();
            assertTrue(helper, "⭐ and let go of when the sequence is stopped", playing(blueprint) == null);
            helper.succeed();
        });
    }

    /**
     * Who plays an animation on a player's body is settled as its section begins: their client, whose claim is waited
     * for, or the server, which goes on by itself whatever is claimed later.
     */
    @GameTest(template = "empty", batch = "sequence_claims") // alone: it reloads the level, and from its library
    @PrefixGameTestTemplate(false)
    public static void aPlayersAnimationIsTheirClientsOnlyWhileItsClaimIsWaitedFor(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        NetworkRegistry.configureMockConnection(player.connection.getConnection());
        giveBlueprint(
                player,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> "swing".equals(ref)
                        ? constX("swing", "spine", 7f, 10f, false)
                        : "idle".equals(ref) ? constX("idle", "spine", 1f, 1f, true) : null),
                root -> root.addComponent(new CharacterMovementComponent()));
        Sequence sequence = Sequence.builder()
                .duration(60f)
                .role(
                        "body",
                        tracks -> tracks.animation("", sections -> {
                            for (int i = 0; i < 6; i++) {
                                sections.section(AnimationTrack.Section.clip("swing", 10f * i, 10f)
                                        .withBlend(0f, 0f));
                            }
                            // laid over the last, which goes on after it
                            sections.section(AnimationTrack.Section.clip("swing", 50.1f, 0.1f)
                                    .withBlend(0f, 0f));
                        }))
                .build();
        SequencePlayer playing =
                Sequences.play(helper.getLevel(), sequence).bind("body", player).start();
        BiConsumer<Integer, Integer> claim = (section, key) ->
                player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(new SequencePayloads.Claim(
                        playing.id(), sequence.binding("body").id(), 0, section, key, 0f)));
        Supplier<List<Integer>> keys =
                () -> ESEntityRuntime.find(player, AnimationBlueprintComponent.class).montages().instances().stream()
                        .filter(MontageInstance::isActive)
                        .map(MontageInstance::predictionKey)
                        .toList();
        helper.startSequence()
                .thenExecute(() -> {
                    assertEq(helper, "⭐ their client not heard yet: the server plays it", List.of(0), keys.get());
                    claim.accept(0, 71);
                    assertEq(helper, "⭐ and goes on doing so", List.of(0), keys.get());
                    steer(player, 1);
                    playing.seek(10f);
                    assertEq(helper, "heard: waited for", List.of(), keys.get());
                    claim.accept(1, 72);
                    assertEq(helper, "⭐ and theirs, under its key", List.of(72), keys.get());
                    playing.seek(20f);
                    assertEq(helper, "waited for again", List.of(), keys.get());
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ in vain: the server plays it", List.of(0), keys.get());
                    claim.accept(2, 73);
                    assertEq(helper, "⭐ and goes on doing so", List.of(0), keys.get());
                    steer(player, 2);
                    playing.seek(30f);
                    claim.accept(3, 74);
                    assertEq(helper, "⭐ the next one is theirs all the same", List.of(74), keys.get());
                    ESLevelRuntime.reloadPrefabs(helper.getLevel());
                    assertTrue(
                            helper,
                            "nothing to play on, its prefab just saved",
                            ESEntityRuntime.find(player, AnimationBlueprintComponent.class) == null);
                    playing.seek(40f);
                    claim.accept(4, 75);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ claimed meanwhile, it plays on the next tree", List.of(75), keys.get());
                    steer(player, 3);
                    playing.seek(9.9f);
                    claim.accept(1, 76);
                    assertEq(helper, "claimed before it begins here: not yet", List.of(), keys.get());
                })
                .thenIdle(4)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ theirs as soon as it does", List.of(76), keys.get());
                    claim.accept(2, 77);
                    steer(player, 4);
                    playing.seek(20f);
                    assertEq(helper, "⭐ one from before a seek is not", List.of(), keys.get());
                    playing.seek(49.95f);
                    claim.accept(5, 78);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertEq(helper, "claimed before it begins here", List.of(78), keys.get());
                    steer(player, 5);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ waited for as it comes back: it is claimed anew", List.of(), keys.get());
                    player.startRiding(helper.spawn(EntityType.ARMOR_STAND, new BlockPos(2, 2, 2)), true);
                    playing.seek(0f);
                    assertEq(helper, "⭐ riding, they no longer steer it: not waited for", List.of(0), keys.get());
                    playing.stop();
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    /** The server hears {@code player}'s client steer their body. */
    private static void steer(ServerPlayer player, int request) {
        MovementComponent mover = ESEntityRuntime.mover(player);
        MoveState state = mover.state();
        mover.prediction()
                .receive(new MoveBatch(
                        1,
                        List.of(new MoveIntent(request)),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        state.yaw,
                        state.modeId,
                        MoveBatch.trackOf(state),
                        MoveBatch.modifiersOf(state)));
    }

    /** One ended by something else before that stays ended. */
    @GameTest(template = "empty", batch = "sequence_prefabs_saved") // alone: it reloads the level, and from its library
    @PrefixGameTestTemplate(false)
    public static void anAnimationGoesOnAsItsPrefabIsSaved(GameTestHelper helper) {
        List<Pig> bodies = List.of(pig(helper, new BlockPos(1, 2, 1)), pig(helper, new BlockPos(3, 2, 3)));
        for (Pig body : bodies) {
            giveBlueprint(
                    body,
                    montageSlotBlueprint("idle"),
                    clipLibrary(ref -> "swing".equals(ref)
                            ? constX("swing", "spine", 7f, 4f, false)
                            : "idle".equals(ref) ? constX("idle", "spine", 1f, 1f, true) : null));
        }
        Pig body = bodies.getFirst();
        Pig other = bodies.getLast();
        Consumer<Sequence.BindingBuilder> swings = tracks -> tracks.animation(
                "",
                sections -> sections.section(
                        AnimationTrack.Section.clip("swing", 0f, 4f).withBlend(0f, 0f)));
        SequencePlayer playing = Sequences.play(
                        helper.getLevel(),
                        Sequence.builder()
                                .duration(5f)
                                .role("body", swings)
                                .role("other", swings)
                                .build())
                .bind("body", body)
                .bind("other", other)
                .start();
        AnimationBlueprintComponent[] was = new AnimationBlueprintComponent[1];
        Runnable save = () -> {
            was[0] = ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
            assertTrue(helper, "it plays", playing(was[0]) != null);
            ESLevelRuntime.reloadPrefabs(helper.getLevel());
        };
        Runnable goesOn = () -> {
            AnimationBlueprintComponent now = ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
            assertTrue(helper, "another blueprint", now != null && now != was[0]);
            assertEq(helper, "⭐ playing it, once", 1, now.montages().instances().size());
            assertEq(
                    helper,
                    "⭐ where the sequence has it",
                    playing.time(),
                    playing(now).position(),
                    0.11f);
        };
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    MontagePlayer montages = ESEntityRuntime.find(other, AnimationBlueprintComponent.class)
                            .montages();
                    montages.stopInstance(montages.instances().getFirst().instanceId(), 0f);
                })
                .thenIdle(3)
                .thenExecute(save)
                .thenIdle(3)
                .thenExecute(goesOn)
                .thenExecute(save)
                .thenIdle(3)
                .thenExecute(goesOn)
                .thenExecute(() -> {
                    AnimationBlueprintComponent others = ESEntityRuntime.find(other, AnimationBlueprintComponent.class);
                    assertTrue(helper, "⭐ the ended one is not begun again", playing(others) == null);
                    playing.stop();
                    AnimationBlueprintComponent now = ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
                    assertTrue(helper, "⭐ the other let go of with the sequence", playing(now) == null);
                })
                .thenSucceed();
    }

    /**
     * A body that follows another is where its own keys put it from the other, as the other stands this very tick,
     * though the follower is listed first. Following the place only, it keeps the sequence's own axes; with no keys it
     * sits on what it follows; past the section the same keys are measured from the origin again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyThatFollowsAnotherIsKeyedFromWhereTheOtherStands(GameTestHelper helper) {
        // all at the structure's corner: see aLookAtKeepsABodyTurned… for the neighbour's cleanup box
        Pig beside = pig(helper, new BlockPos(0, 2, 0));
        Pig placeOnly = pig(helper, new BlockPos(0, 2, 0));
        Pig riding = pig(helper, new BlockPos(0, 2, 0));
        Pig leader = pig(helper, new BlockPos(0, 2, 0));
        Vec3 from = leader.position();
        Sequence sequence = Sequence.builder()
                .duration(2f)
                // a block to the leader's left for the first second; listed before the leader it follows
                .role("beside", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 1f, "leader")))
                .role("placeOnly", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 1f, "leader").placeOnly()))
                .role("riding", tracks -> tracks.attach(AttachTrack.Section.of(0f, 1f, "leader")))
                // two blocks along the origin's facing in a second, turned a quarter
                .role(
                        "leader",
                        tracks -> tracks.transform(keys ->
                                keys.at(0f, 0f, 0f, 1f).at(1f, 0f, 0f, 3f).facing(0f, 90f, 0f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("beside", beside)
                .bind("placeOnly", placeOnly)
                .bind("riding", riding)
                .bind("leader", leader)
                .origin(from, 0f)
                .start();
        helper.runAfterDelay(6, () -> {
            float time = playing.time();
            Vec3 led = from.add(0, 0, 1 + 2 * time);
            assertTrue(helper, "inside the section", time > 0.2f && time < 0.9f);
            assertTrue(
                    helper,
                    "the leader where its own keys have it: " + leader.position(),
                    leader.position().distanceTo(led) < NEAR);
            // turned a quarter (yaw 90 looks down -X), the leader's left is the level's +Z
            assertTrue(
                    helper,
                    "⭐ a block to the leader's left, as it is turned and where it is this tick: "
                            + beside.position().subtract(led),
                    beside.position().distanceTo(led.add(0, 0, 1)) < NEAR);
            assertEq(helper, "⭐ and turned with it", 90f, Mth.wrapDegrees(beside.getYRot()), 0.01f);
            assertTrue(
                    helper,
                    "⭐ following the place only, a block along the sequence's own axis: "
                            + placeOnly.position().subtract(led),
                    placeOnly.position().distanceTo(led.add(1, 0, 0)) < NEAR);
            assertTrue(
                    helper,
                    "⭐ with no keys of its own, on what it follows: "
                            + riding.position().subtract(led),
                    riding.position().distanceTo(led) < NEAR);
        });
        helper.runAfterDelay(26, () -> {
            assertTrue(helper, "past the section, still playing", playing.time() > 1.1f && !playing.isFinished());
            assertTrue(
                    helper,
                    "⭐ its keys are measured from the origin again: "
                            + beside.position().subtract(from),
                    beside.position().distanceTo(from.add(1, 0, 0)) < NEAR);
            playing.stop();
            helper.succeed();
        });
    }

    /**
     * A section that runs to the sequence's end lasts its last moment. Over a moment before the sequence is, its body
     * would be played on that last tick from the origin, and left there: a leader's distance from where it had been
     * all along.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyThatFollowsAnotherToTheSequencesEndIsLeftOnIt(GameTestHelper helper) {
        Pig follower = pig(helper, new BlockPos(0, 2, 0));
        Pig leader = pig(helper, new BlockPos(0, 2, 0));
        Vec3 from = leader.position();
        Sequence sequence = Sequence.builder()
                .duration(0.3f)
                .role("follower", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 0.3f, "leader").placeOnly()))
                .role("leader", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 3f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("follower", follower)
                .bind("leader", leader)
                .origin(from, 0f)
                .start();
        helper.runAfterDelay(10, () -> {
            assertTrue(helper, "played out", playing.isFinished() && playing.hasPlayedOut());
            // over the ground only: let go of, it has been falling since
            Vec3 off = follower.position().subtract(from.add(1, 0, 3));
            assertTrue(
                    helper,
                    "⭐ left on what it followed to the end: "
                            + follower.position().subtract(from),
                    off.horizontalDistance() < NEAR);
            helper.succeed();
        });
    }

    /**
     * A section that can have its body follow nothing puts it nowhere it was not asked to be. Named to follow a role
     * nobody is cast in, the body is left where it stands: its keys are an offset from that role, and measured from
     * the origin they would be a place. Named to follow the sequence's camera, which no server has, or one of two
     * that name each other, its keys are measured from the origin as with no section at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSectionThatCanFollowNothingPutsItsBodyNowhereNew(GameTestHelper helper) {
        Pig waiting = pig(helper, new BlockPos(0, 2, 0));
        Pig ofTheCamera = pig(helper, new BlockPos(0, 2, 0));
        Pig one = pig(helper, new BlockPos(0, 2, 0));
        Pig other = pig(helper, new BlockPos(0, 2, 0));
        Vec3 from = waiting.position();
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .role("waiting", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 3f))
                        .attach(AttachTrack.Section.of(0f, 2f, "nobody")))
                .role("nobody", tracks -> {})
                .role("ofTheCamera", tracks -> tracks.transform(keys -> keys.at(0f, 2f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 2f, "lens")))
                .camera("lens", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 5f, 5f)))
                .role("one", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 1f))
                        .attach(AttachTrack.Section.of(0f, 2f, "other")))
                .role("other", tracks -> tracks.transform(keys -> keys.at(0f, -1f, 0f, 0f))
                        .attach(AttachTrack.Section.of(0f, 2f, "one")))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("waiting", waiting)
                .bind("ofTheCamera", ofTheCamera)
                .bind("one", one)
                .bind("other", other)
                .origin(from, 0f)
                .start();
        helper.runAfterDelay(10, () -> {
            assertTrue(helper, "still playing", playing.time() > 0.3f && !playing.isFinished());
            assertTrue(
                    helper,
                    "⭐ what it follows never came, and it was not put three blocks from the origin instead: "
                            + waiting.position().subtract(from),
                    waiting.position().distanceTo(from) < NEAR);
            assertTrue(
                    helper,
                    "⭐ a server's body cannot follow a camera each client makes: keyed from the origin, as without: "
                            + ofTheCamera.position().subtract(from),
                    ofTheCamera.position().distanceTo(from.add(2, 0, 0)) < NEAR);
            assertTrue(
                    helper,
                    "⭐ two that follow each other follow nothing, and neither runs off: "
                            + one.position().subtract(from) + ", "
                            + other.position().subtract(from),
                    one.position().distanceTo(from.add(0, 0, 1)) < NEAR
                            && other.position().distanceTo(from.add(-1, 0, 0)) < NEAR);
            playing.stop();
            helper.succeed();
        });
    }

    /**
     * What turns with a body is measured from that body as its look-at has left it facing, the same tick: not from the
     * facing its keys gave it a moment before the look-at turned it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatTurnsWithABodyFacesAsItsLookAtLeavesIt(GameTestHelper helper) {
        Pig carried = pig(helper, new BlockPos(0, 2, 0));
        Pig turned = pig(helper, new BlockPos(0, 2, 0));
        Pig watched = pig(helper, new BlockPos(0, 2, 0));
        Vec3 from = turned.position();
        Sequence sequence = Sequence.builder()
                .duration(2f)
                // two blocks in front of what it follows, and listed before it
                .role("carried", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 2f))
                        .attach(AttachTrack.Section.of(0f, 2f, "turned")))
                // keyed to face straight on, and kept looking at what walks along four blocks to its left; both keep
                // moving, so each tick has something to write
                .role("turned", tracks -> tracks.lookAt("watched")
                        .transform(keys ->
                                keys.at(0f, 0f, 0f, 0f).at(2f, 0f, 0f, 1f).facing(0f, 0f, 0f)))
                .role(
                        "watched",
                        tracks ->
                                tracks.transform(keys -> keys.at(0f, 4f, 0f, 0f).at(2f, 4f, 0f, 1f)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("carried", carried)
                .bind("turned", turned)
                .bind("watched", watched)
                .origin(from, 0f)
                .start();
        helper.runAfterDelay(6, () -> {
            assertTrue(helper, "playing", playing.time() > 0.2f && !playing.isFinished());
            // straight to its left: yaw -90 looks down +X
            assertEq(helper, "the look-at has it facing its left", -90f, Mth.wrapDegrees(turned.getYRot()), 0.05f);
            assertTrue(
                    helper,
                    "⭐ two blocks along where the look-at has it facing, not along where its keys had it: "
                            + carried.position().subtract(turned.position()),
                    carried.position().distanceTo(turned.position().add(2, 0, 0)) < 0.01);
            assertEq(helper, "⭐ and turned as it is", -90f, Mth.wrapDegrees(carried.getYRot()), 0.05f);
            playing.stop();
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOriginLaysTheSequenceOutInTheLevel(GameTestHelper helper) {
        SequenceOrigin origin = SequenceOrigin.at(new Vec3(10, 64, 10), 180f);
        Vec3 ahead = origin.toLevel(0f, 0f, 2f);
        assertTrue(
                helper,
                "two ahead of a body facing north is two north: " + ahead,
                ahead.distanceTo(new Vec3(10, 64, 8)) < NEAR);
        Vec3 left = origin.toLevel(1f, 0f, 0f);
        assertTrue(helper, "its left is the level's west: " + left, left.distanceTo(new Vec3(9, 64, 10)) < NEAR);
        helper.succeed();
    }

    /**
     * A body its mover turns faces where its mover has it, which is not where its controller looks: an origin taken
     * from it faces that way, a transform that keys no turn leaves it facing so, one easing it onto its mark eases from
     * that facing, and one that puts it back puts it back facing so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyItsMoverTurnsIsPlayedFacingAsItsBodyFacesNotWhereItLooks(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig body = pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(body);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        // facing east, looking south: nothing asks for a facing, so the mover keeps the one it is given
        mover.state().yaw = -90f;
        mover.setControlRotation(0f, 0f);
        ESLevelRuntime.tick(body);
        assertEq(helper, "set up: it faces east", -90f, Mth.wrapDegrees(Simulations.yawOf(body)), 0.01f);
        assertEq(helper, "set up: and looks south", 0f, Mth.wrapDegrees(body.getYRot()), 0.01f);
        assertEq(
                helper,
                "⭐ an origin taken from it faces as the body faces",
                -90f,
                Mth.wrapDegrees(SequenceOrigin.of(body).yaw()),
                0.01f);
        Vec3 from = body.position();
        Sequence step = Sequence.builder()
                .duration(5f)
                .role(
                        "body",
                        tracks -> tracks.transform(
                                keys -> keys.at(0f, 0f, 0f, 1f).whenFinished(SequenceTrack.WhenFinished.RESTORE)))
                .build();
        SequencePlayer playing = Sequences.play(helper.getLevel(), step)
                .bind("body", body)
                .origin(body)
                .start();
        // east is +X
        assertTrue(
                helper,
                "a block ahead of the way it faces: " + body.position().subtract(from),
                body.position().distanceTo(from.add(1, 0, 0)) < NEAR);
        assertEq(
                helper,
                "⭐ keyed no turn, it still faces as it faced",
                -90f,
                Mth.wrapDegrees(Simulations.yawOf(body)),
                0.01f);
        playing.stop();
        assertTrue(helper, "put back where it stood", body.position().distanceTo(from) < NEAR);
        assertEq(
                helper,
                "⭐ and facing as it faced, not where it looks",
                -90f,
                Mth.wrapDegrees(Simulations.yawOf(body)),
                0.01f);
        SequencePlayer eased = Sequences.play(helper.getLevel(), step)
                .bind("body", body)
                .origin(body)
                .approach(0.5f)
                .start();
        // at the start of the approach it is where, and as, it stood
        assertEq(
                helper,
                "⭐ eased onto its mark from the way it faces",
                -90f,
                Mth.wrapDegrees(Simulations.yawOf(body)),
                0.01f);
        eased.stop();
        helper.succeed();
    }
}
