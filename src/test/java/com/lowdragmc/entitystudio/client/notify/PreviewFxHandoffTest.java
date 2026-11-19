package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.TestFxHandles;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyDispatcher;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A paused preview's replayed effects handed to the notifies that fire as playing resumes ({@link PreviewFxHandoff}):
 * the window reopened by resuming a paused montage carries on with the replay's effect instead of starting its FX over.
 *
 * <p>The delivery has no tree and the preview no particle scene, so a notify that does not take an effect over starts
 * nothing ({@link PhotonFxNotifies#spawn} returns null) — which is how "it started its own" shows here.
 */
class PreviewFxHandoffTest {

    private static final float STEP = 0.125f;

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    private static NotifyEnvironment preview(PreviewFxHandoff handoff) {
        NotifyEnvironment env = new NotifyEnvironment();
        env.setEditorPreview(true);
        env.putService(PreviewFxHandoff.class, handoff);
        return env;
    }

    private static NotifyContext delivery(NotifyEvent event, PreviewFxHandoff handoff) {
        NotifyRef ref = new NotifyRef(event, "montage", "montage", 1f, event.time(), false, 1);
        NotifyPhase phase = event.isState() ? NotifyPhase.BEGIN : NotifyPhase.POINT;
        return new NotifyContext(
                new NotifyFire(ref, phase, event.duration(), 0f, false, 1), new Object(), null, null, preview(handoff));
    }

    private static PhotonFxInstance replayed() {
        return TestFxHandles.handle(() -> true, force -> {});
    }

    @Test
    void aWindowReopeningTakesTheReplayedEffectOverFromWhereTheReplayStood() {
        TimedPhotonFxNotify slash = new TimedPhotonFxNotify("photon:test");
        NotifyEvent window = NotifyEvent.state(7, 0.25f, 1f, 0, slash);
        PreviewFxHandoff handoff = new PreviewFxHandoff();
        PhotonFxInstance copy = replayed();
        handoff.park(slash, copy, 0.4f);

        TimedPhotonFxNotify.Running running = slash.begin(delivery(window, handoff));

        assertNotNull(running, "the replay's effect, not a new one (which this delivery has nowhere to start)");
        assertSame(copy, running.instance);
        assertEquals(0.4f, running.elapsed, 1e-6f, "the window's progress goes on from the paused moment, not from 0");
        assertNull(handoff.take(slash), "handed over once: the next lap starts its own");
    }

    @Test
    void anotherNotifyWithTheSameIdDoesNotTakeIt() {
        // a montage's own notify and one inside a segment clip are numbered in separate documents
        TimedPhotonFxNotify montageOwn = new TimedPhotonFxNotify("photon:test");
        TimedPhotonFxNotify segmentClips = new TimedPhotonFxNotify("photon:test");
        PreviewFxHandoff handoff = new PreviewFxHandoff();
        PhotonFxInstance copy = replayed();
        handoff.park(montageOwn, copy, 0.4f);

        assertNull(segmentClips.begin(delivery(NotifyEvent.state(7, 0.25f, 1f, 0, segmentClips), handoff)));

        PreviewFxHandoff.Parked kept = handoff.take(montageOwn);
        assertNotNull(kept, "still there for the notify it was replayed for");
        assertSame(copy, kept.instance());
    }

    @Test
    void anInstantFiredOnThePlayheadTakesItsReplayOver() {
        // the playhead left on an instant, then Play: the run starts there and fires it, and the replay already
        // shows it
        PlayPhotonFxNotify burst = new PlayPhotonFxNotify("photon:test");
        PreviewFxHandoff handoff = new PreviewFxHandoff();
        handoff.park(burst, replayed(), 0f);

        burst.notify(delivery(NotifyEvent.instant(3, 0.5f, 0, burst), handoff));

        assertNull(handoff.take(burst), "taken over rather than played a second time");
    }

    /**
     * The reported case end to end, minus the viewport: a montage paused inside a Timed Photon FX window and resumed.
     * Pausing ends the window (a paused montage reports nothing, as in Unreal); the replay puts its copy up; resuming
     * opens the window again, which must take that copy — shown by the window stopping it when it ends.
     */
    @Test
    void resumingAPausedMontageInsideAWindowCarriesOnWithTheReplayedEffect() {
        TimedPhotonFxNotify slash = new TimedPhotonFxNotify("photon:test");
        Clip clip = new Clip("swing", 2f, false, new Track[0], Clip.NO_NOTIFIES, null);
        MontageBlend instant = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");
        Montage montage = new Montage(
                "swing_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        "DefaultSlot", List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                instant,
                instant,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                "",
                0,
                new NotifyEvent[] {NotifyEvent.state(7, 0.25f, 1f, 0, slash)});
        MontagePlayer player = new MontagePlayer(name -> clip.name().equals(name) ? clip : null);
        PreviewFxHandoff handoff = new PreviewFxHandoff();
        NotifyDispatcher dispatcher = new NotifyDispatcher(preview(handoff));
        dispatcher.setMontages(player);
        player.setNotifySink(dispatcher);
        List<String> phases = new ArrayList<>();
        dispatcher.addListener(fire -> {
            if (fire.phase() != NotifyPhase.TICK) {
                phases.add(fire.phase().name());
            }
        });

        player.play(montage, 1f, 0f, true);
        frames(player, dispatcher, 4); // 0.5 s, inside the window
        player.setPaused(true, null);
        frames(player, dispatcher, 2);
        assertEquals(List.of("BEGIN", "END"), phases, "pausing the montage ends the window");

        // what the paused preview's replay leaves: the effect as it stands at 0.5 s, 0.25 s into the window
        List<Boolean> stops = new ArrayList<>();
        handoff.park(slash, TestFxHandles.handle(() -> true, stops::add), 0.25f);

        player.setPaused(false, null);
        frames(player, dispatcher, 1);
        assertEquals(List.of("BEGIN", "END", "BEGIN"), phases, "resuming opens it again");
        assertNull(handoff.take(slash), "and that opening took the replayed effect");

        frames(player, dispatcher, 6); // past the window's end at 1.25 s
        assertEquals("END", phases.get(phases.size() - 1));
        assertEquals(List.of(false), stops, "the window owns it: its end stops it (draining, Destroy At End off)");
    }

    @Test
    void keptWhilePausedAndDroppedOnceTheTransportPlays() {
        PreviewFxScrub scrub = scrubWithNoScene();
        TimedPhotonFxNotify slash = new TimedPhotonFxNotify("photon:test");

        scrub.handoff().park(slash, replayed(), 0.4f);
        scrub.follow(true, false, 0.5f, 0, List.of());
        assertNotNull(scrub.handoff().take(slash), "a paused frame leaves it for the resume");

        scrub.handoff().park(slash, replayed(), 0.4f);
        scrub.follow(true, true, 0.5f, 0, List.of());
        assertNull(scrub.handoff().take(slash), "what the first played frame did not take, a later lap must not");
    }

    @Test
    void turningTheScrubOffDropsIt() {
        PreviewFxScrub scrub = scrubWithNoScene();
        TimedPhotonFxNotify slash = new TimedPhotonFxNotify("photon:test");
        scrub.handoff().park(slash, replayed(), 0.4f);

        scrub.follow(false, false, 0.5f, 0, List.of());

        assertNull(scrub.handoff().take(slash));
    }

    @Test
    void aRunFromAMomentNoReplayStandsForTakesNothing() {
        PreviewFxScrub scrub = scrubWithNoScene();
        TimedPhotonFxNotify slash = new TimedPhotonFxNotify("photon:test");
        scrub.handoff().park(slash, replayed(), 0.4f);

        scrub.playingFrom(0.5f, 0);

        assertNull(scrub.handoff().take(slash));
    }

    @Test
    void destroyingThePreviewTreeDropsItsEffects() {
        // they were registered with that tree and stopped with it: taken over, the window would show nothing
        PreviewFxScrub scrub = scrubWithNoScene();
        TimedPhotonFxNotify slash = new TimedPhotonFxNotify("photon:test");
        scrub.handoff().park(slash, replayed(), 0.4f);

        scrub.treeDestroyed();

        assertNull(scrub.handoff().take(slash));
    }

    private static PreviewFxScrub scrubWithNoScene() {
        return new PreviewFxScrub(new PreviewFxScrub.Scene() {
            @Override
            public PreviewPhotonFx effects() {
                return null;
            }

            @Override
            public BoneLocator bones() {
                return null;
            }

            @Override
            public ESObject body() {
                return null;
            }

            @Override
            public PrefabInstance tree() {
                return null;
            }
        });
    }

    /** One preview frame: the montage advances, then the graph delivers what it queued. */
    private static void frames(MontagePlayer player, NotifyDispatcher dispatcher, int count) {
        for (int i = 0; i < count; i++) {
            player.advance(STEP);
            dispatcher.dispatch(player.notifyQueue(), STEP);
        }
    }
}
