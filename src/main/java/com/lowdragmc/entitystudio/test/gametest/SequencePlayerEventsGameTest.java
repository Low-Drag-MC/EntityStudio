package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerEvents;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * A sequence player's playback events (doc 90 §7): Play, Pause, Stop and Finished as Unreal's sequence player tells
 * them — a player of several rounds telling them once for all its rounds — and what its sequence says from an event
 * track.
 *
 * <p>The player is on a pig's prefab, playing only when asked, its roles bound by hand: no scene is placed.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequencePlayerEventsGameTest {

    private static final String BATCH = "es_sequence_player_events";

    private static final ResourceLocation DIRECTOR =
            ResourceLocation.fromNamespaceAndPath("estest", "sequence_player_events_director");

    /** A fifth of a second, saying "round" at its first moment: a round's start, numbered by {@link Heard}. */
    private static final String SHORT = "estest:sequence_player_events_short";

    /** Its own event, then its actor's. */
    private static final String SAID = "estest:sequence_player_events_said";

    /** Of no length: over on the tick after it starts. */
    private static final String ZERO = "estest:sequence_player_events_zero";

    private static final String MOUNT = "body";

    private SequencePlayerEventsGameTest() {}

    // ---- play, pause, stop, finished ----

    /** Played: told Play as it starts, of the playback {@code play()} returned; at its end Stop, then Finished. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void playIsToldAsItStartsThenStopAndFinishedAtItsEnd(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        List<String> throughEvents = new ArrayList<>();
        SequencePlayerEvents.ON_PLAY.listen(player, told -> throughEvents.add("play"));
        SequencePlayerEvents.ON_STOP.listen(player, told -> throughEvents.add("stop"));
        SequencePlayerEvents.ON_FINISHED.listen(player, told -> throughEvents.add("finished"));

        SequencePlayer playing = player.play();
        assertTrue(helper, "it plays", playing != null && player.getPlayback() == playing);
        assertEq(helper, "told Play as it started", List.of("play 1"), heard.told);
        assertTrue(helper, "of the playback play() returned", heard.playback(1) == playing);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "over", playing.isFinished()))
                .thenExecute(() -> {
                    assertTrue(helper, "played to its end, not stopped", playing.hasPlayedOut());
                    assertEq(
                            helper,
                            "at its end: Stop, then Finished",
                            List.of("play 1", "stop 1", "finished 1"),
                            heard.told);
                    assertEq(
                            helper,
                            "the same through the events a script picks",
                            List.of("play", "stop", "finished"),
                            throughEvents);
                })
                .thenSucceed();
    }

    /**
     * Paused: told Pause, and held it neither plays out nor tells more; resumed, told Play again, and it goes on to
     * Stop and Finished at its end.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void pauseIsToldAndAResumeIsToldPlay(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        List<String> throughEvents = new ArrayList<>();
        SequencePlayerEvents.ON_PLAY.listen(player, told -> throughEvents.add("play"));
        SequencePlayerEvents.ON_PAUSE.listen(player, told -> throughEvents.add("pause"));

        SequencePlayer playing = player.play();
        assertTrue(helper, "it plays", playing != null);
        playing.pause();
        assertEq(helper, "told Pause", List.of("play 1", "pause 1"), heard.told);
        helper.startSequence()
                // longer than the sequence is
                .thenExecuteAfter(6, () -> {
                    assertTrue(helper, "held, it has not played out", playing.isPaused());
                    assertEq(helper, "nor told anything while held", List.of("play 1", "pause 1"), heard.told);
                    playing.resume();
                    assertEq(helper, "let go on: told Play", List.of("play 1", "pause 1", "play 1"), heard.told);
                })
                .thenWaitUntil(() -> assertTrue(helper, "over", playing.isFinished()))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "and at its end Stop, then Finished",
                            List.of("play 1", "pause 1", "play 1", "stop 1", "finished 1"),
                            heard.told);
                    assertEq(
                            helper,
                            "the same through the events a script picks",
                            List.of("play", "pause", "play"),
                            throughEvents);
                })
                .thenSucceed();
    }

    /**
     * Played again while it plays: the old playback told Stop, then the new one Play — and stopped, Stop without
     * Finished. A listener closed after the first Play hears no other.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void playingAgainStopsTheOldThenPlaysTheNew(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        List<String> closedAfterFirst = new ArrayList<>();
        Subscription closing = player.onPlay(told -> closedAfterFirst.add("play"));

        SequencePlayer first = player.play();
        closing.close();
        SequencePlayer second = player.play();
        assertTrue(
                helper,
                "a new playback, the first over",
                first != null && second != null && second != first && first.isFinished());
        assertEq(
                helper,
                "the old one told Stop, then the new one Play",
                List.of("play 1", "stop 1", "play 2"),
                heard.told);
        player.stop();
        assertEq(helper, "stopped: Stop, not Finished", List.of("play 1", "stop 1", "play 2", "stop 2"), heard.told);
        assertEq(
                helper,
                "a listener closed after the first Play heard only that one",
                List.of("play"),
                closedAfterFirst);
        helper.succeed();
    }

    /**
     * Listeners that stop or play from inside the telling: a Play listener stopping what began has it told Stop once;
     * a Stop listener playing again from inside a play leaves what it played as what plays, nothing left playing that
     * the player no longer knows of.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void listenersStoppingOrPlayingAgainAreToldEachEndOnce(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);

        Subscription stopping = player.onPlay(told -> player.stop());
        SequencePlayer first = player.play();
        stopping.close();
        assertTrue(helper, "stopped by its Play listener", first != null && first.isFinished() && !player.isPlaying());
        assertEq(helper, "told Play, then Stop once", List.of("play 1", "stop 1"), heard.told);

        SequencePlayer second = player.play();
        boolean[] once = {true};
        Subscription replaying = player.onStop(told -> {
            if (once[0]) {
                once[0] = false;
                player.play();
            }
        });
        SequencePlayer third = player.play();
        replaying.close();
        assertTrue(
                helper,
                "what the Stop listener played is what plays",
                second != null && second.isFinished() && third != null && third == player.getPlayback());
        assertEq(
                helper,
                "the second told Stop, the listener's Play, and no other",
                List.of("play 1", "stop 1", "play 2", "stop 2", "play 3"),
                heard.told);
        player.stop();
        assertEq(
                helper,
                "stopping it ends the one that plays",
                List.of("play 1", "stop 1", "play 2", "stop 2", "play 3", "stop 3"),
                heard.told);
        helper.succeed();
    }

    /** Switched off: told Stop, and a Stop listener playing it again starts nothing. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayerSwitchedOffStartsNothingFromItsStop(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        List<SequencePlayer> replayed = new ArrayList<>();
        player.onStop(told -> replayed.add(player.play()));

        SequencePlayer first = player.play();
        player.setEnabled(false);
        assertTrue(helper, "what played is over", first != null && first.isFinished() && !player.isPlaying());
        assertEq(helper, "told Stop", List.of("play 1", "stop 1"), heard.told);
        assertTrue(helper, "and its listener's Play refused", replayed.size() == 1 && replayed.get(0) == null);
        helper.succeed();
    }

    /**
     * A player of three rounds: Play once as the first begins, Stop and Finished once after the last — nothing as one
     * round ends and the next begins.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayerOfSeveralRoundsIsToldOnceForThemAll(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 3);
        Heard heard = new Heard(player);

        assertTrue(helper, "it plays", player.play() != null);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "every round over", heard.told.stream().anyMatch(told -> told.startsWith("finished"))))
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "three rounds played", List.of("round 1", "round 2", "round 3"), heard.said);
                    assertEq(
                            helper,
                            "Play as the first began, Stop and Finished after the last, nothing between",
                            List.of("play 1", "stop 3", "finished 3"),
                            heard.told);
                })
                .thenSucceed();
    }

    /**
     * A player of several rounds stopped in the tick between two of them — the one before played out, the next not
     * yet begun — is told Stop, as stopped at any other moment, and not Finished.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayerOfSeveralRoundsStoppedBetweenThemIsToldStop(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 3);
        Heard heard = new Heard(player);

        SequencePlayer first = player.play();
        assertTrue(helper, "it plays", first != null);
        helper.startSequence()
                // a round plays out with the level's sequences, after the trees; the next begins on the tree's next
                // tick, so this is the tick between
                .thenWaitUntil(() -> assertTrue(helper, "the first round played out", first.isFinished()))
                .thenExecute(() -> {
                    assertTrue(helper, "and the next not begun", player.getPlayback() == null);
                    assertTrue(helper, "yet it still plays, between its rounds", player.isPlaying());
                    assertEq(helper, "nothing told as the first ended", List.of("play 1"), heard.told);
                    player.stop();
                    assertEq(helper, "stopped between rounds: told Stop", List.of("play 1", "stop 1"), heard.told);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertTrue(helper, "and no round begins after", !player.isPlaying());
                    assertEq(helper, "nor anything more told", List.of("play 1", "stop 1"), heard.told);
                })
                .thenSucceed();
    }

    /**
     * A player whose sequence is taken away between two rounds plays no more: the round before was its last, told
     * Stop on the tick the next would have begun, and not Finished.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayerWhoseNextRoundCannotBeginIsToldStop(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 3);
        Heard heard = new Heard(player);

        SequencePlayer first = player.play();
        assertTrue(helper, "it plays", first != null);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the first round played out", first.isFinished()))
                .thenExecute(() -> {
                    assertTrue(helper, "and the next not begun", player.getPlayback() == null);
                    player.setSequenceRef("");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "the first was the last: told Stop", List.of("play 1", "stop 1"), heard.told);
                    assertTrue(helper, "and it plays no more", !player.isPlaying());
                    player.stop();
                    assertEq(helper, "a stop after tells nothing more", List.of("play 1", "stop 1"), heard.told);
                })
                .thenSucceed();
    }

    /** Held as it starts (a listener pausing it at its first moment): told Play, then Pause. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlaybackHeldAsItStartsIsToldPlayThenPause(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        player.onSequenceEvent(said -> said.playback().pause());

        SequencePlayer held = player.play();
        assertTrue(helper, "held as it started", held != null && held.isPaused());
        assertEq(helper, "told Play, then Pause", List.of("play 1", "pause 1"), heard.told);
        held.resume();
        player.stop();
        assertEq(
                helper,
                "then as any other: resumed Play, stopped Stop",
                List.of("play 1", "pause 1", "play 1", "stop 1"),
                heard.told);
        helper.succeed();
    }

    /** Stopped as it starts (a listener stopping it at its first moment): still told Play, then Stop — not Finished. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlaybackStoppedAsItStartsIsToldPlayThenStop(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        player.onSequenceEvent(said -> said.playback().stop());

        SequencePlayer cut = player.play();
        assertTrue(helper, "over as it started", cut != null && cut.isFinished() && !player.isPlaying());
        assertEq(helper, "told Play, then Stop", List.of("play 1", "stop 1"), heard.told);
        helper.succeed();
    }

    /**
     * The player itself stopped as its playback starts (a listener of the first moment's event, as a director's Begin
     * Play would): it plays then, and asked to play again starts nothing; the stop is kept until the start is done,
     * then the playback really stops — told Play, then Stop, once each. The next play is not stopped by it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayerStoppedAsItStartsStopsOnceItHasStarted(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        List<String> asItStarted = new ArrayList<>();
        Subscription stopping = player.onSequenceEvent(said -> {
            asItStarted.add("playing " + player.isPlaying());
            asItStarted.add("played again " + player.play());
            player.stop();
        });

        SequencePlayer first = player.play();
        stopping.close();
        assertEq(
                helper,
                "it plays as it starts, and starts nothing more",
                List.of("playing true", "played again null"),
                asItStarted);
        assertTrue(
                helper,
                "stopped once started",
                first != null && first.isFinished() && !first.hasPlayedOut() && !player.isPlaying());
        assertEq(helper, "told Play, then Stop, once each", List.of("play 1", "stop 1"), heard.told);
        assertEq(helper, "one playback started", List.of("round 1"), heard.said);

        SequencePlayer second = player.play();
        assertTrue(helper, "the next play plays", second != null && second == player.getPlayback());
        player.stop();
        assertEq(helper, "and is told as any other", List.of("play 1", "stop 1", "play 2", "stop 2"), heard.told);
        helper.succeed();
    }

    /**
     * A sequence of no length played twice over, its Play listener stopping the player: told Stop once, and not
     * Finished, with no round after. Played again without that listener, its two rounds are told once: Play, then Stop
     * and Finished after the second.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSequenceOfNoLengthStoppedByItsPlayListenerIsToldStopOnce(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, ZERO, 2);
        Heard heard = new Heard(player);

        Subscription stopping = player.onPlay(told -> player.stop());
        SequencePlayer first = player.play();
        stopping.close();
        assertTrue(helper, "stopped", first != null && first.isFinished() && !player.isPlaying());
        assertEq(helper, "told Play, then Stop once", List.of("play 1", "stop 1"), heard.told);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "no round after, nor Finished", List.of("play 1", "stop 1"), heard.told);
                    assertTrue(helper, "played again", player.play() != null);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "both rounds over", heard.told.stream().anyMatch(told -> told.startsWith("finished"))))
                .thenIdle(5)
                .thenExecute(() -> assertEq(
                        helper,
                        "Play as the first round began, Stop and Finished after the second",
                        List.of("play 1", "stop 1", "play 2", "stop 3", "finished 3"),
                        heard.told))
                .thenSucceed();
    }

    /** A Play listener playing it again: what the outer {@code play()} returns is what the listener played. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayListenerPlayingAgainIsWhatPlayReturns(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SHORT, 1);
        Heard heard = new Heard(player);
        SequencePlayer[] replayed = new SequencePlayer[1];
        boolean[] once = {true};
        Subscription replaying = player.onPlay(told -> {
            if (once[0]) {
                once[0] = false;
                replayed[0] = player.play();
            }
        });

        SequencePlayer outer = player.play();
        replaying.close();
        assertTrue(
                helper,
                "play() returned what the listener played, which plays",
                replayed[0] != null && outer == replayed[0] && outer == player.getPlayback());
        assertTrue(helper, "the first is over", heard.playback(1).isFinished());
        assertEq(
                helper,
                "the first told Play then Stop, the listener's Play",
                List.of("play 1", "stop 1", "play 2"),
                heard.told);
        player.stop();
        assertEq(
                helper,
                "stopping it ends the one that plays",
                List.of("play 1", "stop 1", "play 2", "stop 2"),
                heard.told);
        helper.succeed();
    }

    /**
     * Its entity thrown away, or its tree taken off, while it plays: what played is over, told Stop and not Finished —
     * nor anything more once the sequence's length has passed.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlayerWhoseTreeGoesWhileItPlaysIsToldStop(GameTestHelper helper) {
        SequencePlayerComponent thrownAway = director(helper, SHORT, 1);
        Heard thrownHeard = new Heard(thrownAway);
        SequencePlayer first = thrownAway.play();
        assertTrue(helper, "it plays", first != null);
        thrownAway.hostEntity().discard();
        assertTrue(helper, "thrown away, what played is over", first.isFinished() && !first.hasPlayedOut());
        assertEq(helper, "and told Stop", List.of("play 1", "stop 1"), thrownHeard.told);

        SequencePlayerComponent takenOff = director(helper, SHORT, 1);
        Heard takenHeard = new Heard(takenOff);
        SequencePlayer second = takenOff.play();
        assertTrue(helper, "it plays", second != null);
        Entity host = takenOff.hostEntity();
        IESEntity.of(host).removeESMount(MOUNT);
        ESLevelRuntime.tick(host);
        assertTrue(helper, "its tree taken off", ESEntityRuntime.instance(host, MOUNT) == null);
        assertTrue(helper, "what played is over", second.isFinished() && !second.hasPlayedOut());
        assertEq(helper, "and told Stop", List.of("play 1", "stop 1"), takenHeard.told);
        helper.startSequence()
                // longer than the sequence is
                .thenIdle(6)
                .thenExecute(() -> {
                    assertEq(helper, "nothing more", List.of("play 1", "stop 1"), thrownHeard.told);
                    assertEq(helper, "for either", List.of("play 1", "stop 1"), takenHeard.told);
                })
                .thenSucceed();
    }

    // ---- what it says ----

    /**
     * An event track's event is told with its name and the body it is about: nobody for the sequence's own, the role's
     * body for a role's. A name filter lets only that name through; a subscription closed before it played hears
     * nothing.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anEventIsToldWithItsNameAndBody(GameTestHelper helper) {
        SequencePlayerComponent player = director(helper, SAID, 1);
        Pig actor = pig(helper, new BlockPos(4, 2, 1));
        actor.setCustomName(Component.literal("actor"));
        player.setRoleObject("actor", actor.getUUID());
        SequencePlayer[] playing = new SequencePlayer[1];
        List<String> every = new ArrayList<>();
        player.onSequenceEvent(said -> every.add(said.name() + " " + nameOf(said.entity())
                + (said.player() == player && said.playback() == playing[0] ? "" : " (of another playback)")));
        List<String> cues = new ArrayList<>();
        SequencePlayerEvents.ON_EVENT.listen(
                player, Map.of("name", "cue"), said -> cues.add(said.name() + " " + nameOf(said.entity())));
        List<String> closed = new ArrayList<>();
        player.onSequenceEvent(said -> closed.add(said.name())).close();

        playing[0] = player.play();
        assertTrue(helper, "it plays", playing[0] != null);
        assertEq(helper, "the actor plays the role", actor, playing[0].entity("actor"));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "over", playing[0].isFinished()))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "its own event about nobody, the role's about the actor",
                            List.of("own nobody", "cue actor"),
                            every);
                    assertEq(helper, "the name filter let through only its name", List.of("cue actor"), cues);
                    assertEq(helper, "a subscription closed before it played heard nothing", List.of(), closed);
                })
                .thenSucceed();
    }

    // ---- registered ----

    /** Each is a script's to pick. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theEventsAreThereForScripts(GameTestHelper helper) {
        for (var event : List.of(
                SequencePlayerEvents.ON_PLAY,
                SequencePlayerEvents.ON_PAUSE,
                SequencePlayerEvents.ON_STOP,
                SequencePlayerEvents.ON_FINISHED,
                SequencePlayerEvents.ON_EVENT)) {
            assertTrue(helper, event.id() + " is registered", ESEvents.byId(event.id()) == event);
        }
        helper.succeed();
    }

    // ---- fixtures ----

    /**
     * What a sequence player tells, in order — "play 1", "pause 1", "stop 1", "finished 1" — and what its sequence
     * says, as "round 1". Each playback is numbered as it is first heard of, its first moment's event included, so a
     * player's rounds count 1, 2, 3.
     */
    private static final class Heard {
        final List<String> told = new ArrayList<>();
        final List<String> said = new ArrayList<>();
        private final List<SequencePlayer> playbacks = new ArrayList<>();

        Heard(SequencePlayerComponent player) {
            player.onPlay(playback -> told("play", player, playback));
            player.onPause(playback -> told("pause", player, playback));
            player.onStop(playback -> told("stop", player, playback));
            player.onFinished(playback -> told("finished", player, playback));
            player.onSequenceEvent(event -> said.add(event.name() + " " + number(event.playback())
                    + (event.player() == player ? "" : " (of another player)")));
        }

        private void told(String what, SequencePlayerComponent player, SequencePlayerEvents.Playback playback) {
            told.add(what + " " + number(playback.playback())
                    + (playback.player() == player ? "" : " (of another player)"));
        }

        private int number(SequencePlayer playback) {
            int at = playbacks.indexOf(playback);
            if (at < 0) {
                playbacks.add(playback);
                return playbacks.size();
            }
            return at + 1;
        }

        SequencePlayer playback(int number) {
            return playbacks.get(number - 1);
        }
    }

    /** A pig carrying a sequence player that plays {@code sequence} {@code loops} times, when asked. */
    private static SequencePlayerComponent director(GameTestHelper helper, String sequence, int loops) {
        registered();
        Pig host = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(host).addESMount(new ESMount(MOUNT, DIRECTOR, ESMountFlags.NONE));
        ESLevelRuntime.tick(host);
        SequencePlayerComponent player = ESEntityRuntime.find(host, SequencePlayerComponent.class);
        assertTrue(helper, "the player built", player != null);
        player.setSequenceRef(sequence);
        player.setLoops(loops);
        return player;
    }

    private static void registered() {
        Prefabs.register(DIRECTOR, () -> {
            ESObject root = new ESObject("Director");
            SequencePlayerComponent player = root.addComponent(new SequencePlayerComponent());
            player.setAutoPlay(false);
            player.setViewers(SequencePlayerComponent.Viewers.NOBODY);
            return root;
        });
        if (!Sequences.has(SHORT)) {
            Sequences.register(
                    SHORT, Sequence.builder().duration(0.2f).event(0f, "round").build());
        }
        if (!Sequences.has(SAID)) {
            // between ticks, so neither sits on the edge of one
            Sequences.register(
                    SAID,
                    Sequence.builder()
                            .duration(0.3f)
                            .event(0.07f, "own")
                            .role("actor", tracks -> tracks.event(0.12f, "cue"))
                            .build());
        }
        if (!Sequences.has(ZERO)) {
            Sequences.register(ZERO, Sequence.builder().duration(0f).build());
        }
    }

    private static String nameOf(@Nullable Entity entity) {
        return entity == null ? "nobody" : entity.getName().getString();
    }
}
