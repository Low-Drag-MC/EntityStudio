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
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Sequences played on a server (doc 69, batch 1): the tracks a server plays — transform, animation, property, event —
 * the playback's time and what steers it, and a sequence saved and read back. On real bodies in a real level, on the
 * level's own ticks; what only a client plays (its cameras) is the uitest's.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequenceGameTest {

    private static final double NEAR = 1e-3;

    private SequenceGameTest() {}

    /** Every kind of track there is, written and read back the same. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSequenceSavedReadsBackTheSame(GameTestHelper helper) {
        Sequence written = SequenceDemo.build("estest:lunge", "estest:fall");
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEq(helper, "the sequence a file gives back", written, read);
        assertEq(helper, "its bindings", 3, read.bindings().size());
        assertTrue(
                helper,
                "the camera cut names the camera by the id its binding kept",
                read.binding(SequenceDemo.CAMERA) != null);
        // and everything the demo leaves at its default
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
                                sections -> sections.section(AnimationTrack.Section.of("estest:clip", 0.5f, 2f)
                                        .withOffset(0.25f)
                                        .withRate(1.5f)
                                        .withBlend(0f, 0.4f))))
                .track(new EventTrack(List.of(new EventTrack.Key(2f, "spark", new CompoundTag())), true))
                .camera("wide", tracks -> tracks.lookAt("actor", "body/head", 0.25f))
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

    /**
     * A body with a look-at is kept turned towards another slot's body, from wherever its own transform track has just
     * put it — though the look-at was added before the transform track.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLookAtKeepsABodyTurnedTowardsAnotherFromWhereItsTransformPutIt(GameTestHelper helper) {
        Pig watcher = pig(helper, new BlockPos(2, 2, 2));
        Pig watched = pig(helper, new BlockPos(2, 2, 2));
        Vec3 from = watcher.position();
        Sequence sequence = Sequence.builder()
                .duration(1f)
                // the watcher 3 along the origin's facing, the watched 3 to its left: the watched is to the watcher's
                // back left, and the facing the transform track keys (straight on) is not where it is
                // both still moving when looked at: a transform track that has nothing new to write leaves its body
                // alone, and a look-at played before it would then be left standing by accident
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
                    "and the watched, listed after it, where it is keyed for this same tick: " + watched.position(),
                    watched.position().distanceTo(from.add(3, 0, -time)) < NEAR);
            Vec3 to = watched.getEyePosition().subtract(watcher.getEyePosition());
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            assertTrue(helper, "the watched is off to one side, or this says nothing", Math.abs(yaw) > 100f);
            // to where the watched is this tick: a tick behind, it would be a third of a degree out
            assertEq(helper, "⭐ turned to it, not as the transform track keyed", yaw, watcher.getYRot(), 0.05f);
            playing.stop();
            helper.succeed();
        });
    }

    /** A listener may stop the playback from inside an event: nothing after it in that step is played or said. */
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

    /** Played through its first moment and then held there, a playback does not say that moment again. */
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

    /** A named sequence is found by its name; a name nobody registered plays nothing and says so with a null. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSequenceIsPlayedByTheNameItWasRegisteredUnder(GameTestHelper helper) {
        String ref = "estest:sequence_named";
        Sequences.undefine(ref);
        Sequence sequence =
                Sequences.define(ref, Sequence.builder().duration(0.2f).build());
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
        Sequences.undefine(ref);
        helper.succeed();
    }

    /**
     * A body is where the sequence has it, measured from the origin and turned with it: keyed a block along the
     * origin's facing, with the origin turned a quarter, it goes a block to the side.
     */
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
            // yaw 90 faces −X: the origin's +Z is the level's −X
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

    /** Stopped, a track told to put things back puts the body back where it stood. */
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

    /**
     * What a sequence says, it says once, in order, when it plays through the moment — the first moment included —
     * and about the body its slot stands for.
     */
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

    /** A seek plays nothing: what it passes over is never said. Held from the start, the first moment waits too. */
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

    /** The server's ticks are its clock: a tick's worth a tick at its rate, none while it is paused. */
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

    /**
     * A clip on an animation track is played as a montage on the body's blueprint for as long as the sequence is in
     * its section, where the sequence has it, and let go when the sequence leaves.
     */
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
                                // no blend out: let go is gone, not on its way out
                                sections -> sections.section(AnimationTrack.Section.of("swing", 0.1f, 1.5f)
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
            // moved by the sequence, which the montage could not know of: put where the sequence now has it
            playing.seek(1f);
            assertEq(helper, "⭐ a seek takes the montage with it", 0.9f, live.position(), 1e-3f);
            // and out of its section, with the clip itself not yet over: the sequence lets go, not the clip running out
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

    /** A keyed number is written to the component's property as the sequence goes, and put back when it ends. */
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

    /** The origin's own arithmetic: a point and a facing of the sequence, in the level. */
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
}
