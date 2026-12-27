package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.FxSpawns;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.photon.client.PhotonParticleManager;
import com.lowdragmc.photon.client.fx.FXHelper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Holds a preview's effects to its playhead — the viewport half of {@link PreviewFxTimeline}, shared by the clip and
 * montage editors' previews: an effect notify fires and lets go, so a dragged playhead re-poses the body exactly and
 * leaves the particles showing whatever they had reached.
 *
 * <p>While the transport is playing this does nothing: the scene runs on its own clock and the two advance together.
 * While it is paused the particle scene is paused with it, and every change replays the effects that belong to the
 * new moment. When it plays again, a notify that fires on that first frame takes over its replayed effect
 * ({@link PreviewFxHandoff}) rather than starting another.
 *
 * <p>A change is the playhead or the document's version. Dragging the gizmo on an effect notify, typing an offset,
 * pointing it at another FX or deleting it all leave the playhead where it was, and an author who has just moved an
 * effect is looking straight at it; each of those bumps the version.
 */
public final class PreviewFxScrub {

    /** What the preview can tell this about the body the effects hang from. */
    public interface Scene {
        @Nullable
        PreviewPhotonFx effects();

        /** The pose an effect's bone is read from, or null while nothing resolves. */
        @Nullable
        BoneLocator bones();

        /**
         * The pose as it was at {@code seconds} of the clip or montage being previewed, as a locator answers it (the
         * level's), or null when this preview cannot sample one. What a replayed unattached effect is placed from, and
         * what any replayed effect copies a pose from: the live pose stands for the playhead, and an effect placed
         * from it was dragged around with the timeline. See {@link MontagePoseAt}.
         */
        @Nullable
        default BoneLocator bonesAt(float seconds) {
            return null;
        }

        /** The animated object — what an effect with no bone falls back to. */
        @Nullable
        ESObject body();

        /** The tree the effects are registered with, so the preview can stop them all. */
        @Nullable
        PrefabInstance tree();
    }

    /**
     * The tag the replay's effects are registered under, so a script asking for a tagged effect never picks one up.
     * No dots: {@code LangCoverageTest} reads a dotted string literal as a translation key.
     */
    private static final String SCRUB_TAG = "preview-scrub";

    private final Scene scene;
    private final PreviewFxHandoff handoff = new PreviewFxHandoff();
    /** The playhead and document the scene currently stands for; -1 means "nothing yet". */
    private float simTime;

    private int simVersion = -1;
    /** {@link FXHelper#generation} at the replay: one of its effects saved since still shows as it was. */
    private int simFx;

    private boolean paused;

    public PreviewFxScrub(Scene scene) {
        this.scene = scene;
    }

    public PreviewFxHandoff handoff() {
        return handoff;
    }

    /**
     * The transport is about to play from {@code playhead}. What the replay holds stands for the moment and document
     * it replayed, so a run that starts from anything else takes none of it: Play from the end rewinds to 0 before any
     * replay could follow, and the notify at 0 would otherwise take over the effect replayed for the end.
     */
    public void playingFrom(float playhead, int documentVersion) {
        if (stale(playhead, documentVersion)) {
            handoff.clear();
        }
    }

    private boolean stale(float playhead, int documentVersion) {
        return simFx != FXHelper.generation()
                || PreviewFxTimeline.stale(simTime, simVersion, playhead, documentVersion);
    }

    /** The tree the replayed effects were registered with is being destroyed, and they go with it. */
    public void treeDestroyed() {
        handoff.clear();
    }

    /**
     * Call once per frame, after the tree has been advanced — where the notify dispatch spawned whatever the new
     * playhead opened, aged zero. A replay clears that with everything else and puts back what the moment calls for.
     */
    public void follow(
            boolean enabled,
            boolean playing,
            float playhead,
            int documentVersion,
            List<ClipDocument.NotifyItem> notifies) {
        PreviewPhotonFx fx = scene.effects();
        if (!enabled || playing) {
            // The tree's frame, which runs before this, delivered whatever was going to take an effect over. One left
            // here would be adopted by the same notify on a later lap.
            handoff.clear();
            if (fx != null) {
                resume(fx);
            }
            // Not "remember where we are": while the switch is off or the transport plays, the scene runs on its own
            // clock and stands for no playhead. Recording it here made the first paused frame look up to date, so
            // turning the switch on over an open window showed nothing until the playhead was nudged, and pausing
            // mid-play left whatever the effects had reached on screen.
            simVersion = -1;
            return;
        }
        if (fx == null) {
            return;
        }
        if (!paused) {
            // paused, or the scene goes on ageing the particles while the playhead stands still: their age has to be a
            // function of the playhead and nothing else
            fx.particles().pause();
            paused = true;
        }
        if (!stale(playhead, documentVersion)) {
            return;
        }
        simTime = playhead;
        simVersion = documentVersion;
        simFx = FXHelper.generation();
        // Always a replay, never "tick the difference forward": dragging forward past a notify has
        // to start it, and the difference alone would not. The replay begins at the earliest effect
        // still alive rather than at zero, so one effect costs the ticks since its own notify.
        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(notifies, playhead), playhead, sim(fx));
    }

    /**
     * The preview came round again. With the switch on, whatever the last round left in the air goes; otherwise an
     * effect that outlives its clip stays on top of the new round's, and three loops show three of everything.
     */
    public void looped(boolean clearOnLoop) {
        PreviewPhotonFx fx = scene.effects();
        if (fx != null && clearOnLoop) {
            dropAll(fx);
            simTime = 0f;
        }
    }

    /**
     * Everything in the scene goes, each effect stopped at once rather than only forgotten by the particle engine:
     * an emitter given a model of its own (a copied pose) draws through a render pass of its own, whose buffers a
     * forced stop frees and a dropped emitter leaves to the garbage collector, one more with every replay.
     */
    private void dropAll(PreviewPhotonFx fx) {
        PrefabInstance tree = scene.tree();
        LivePhotonFx live = tree == null ? null : LivePhotonFx.existing(tree);
        if (live != null) {
            live.stopAll(true);
        }
        fx.clear();
    }

    /** Hands the scene back its own clock — when the switch goes off, or the transport starts. */
    public void resume(PreviewPhotonFx fx) {
        if (paused) {
            fx.particles().play();
            paused = false;
        }
    }

    /** What the scene does for a replay: drop everything, tick, start one effect, drive it. */
    private PreviewFxTimeline.Sim sim(PreviewPhotonFx fx) {
        // What the replay has started, so that what a window animates can be pushed into it again as
        // the ticks go by. Keyed by the notify, which a replay starts exactly once.
        Map<Integer, PhotonFxInstance> started = new HashMap<>();
        return new PreviewFxTimeline.Sim() {
            @Override
            public void clear() {
                dropAll(fx);
                started.clear();
                handoff.clear();
                BodySurfaces.posedAnew();
            }

            @Override
            public void tick(int ticks) {
                try {
                    for (int i = 0; i < ticks; i++) {
                        // Photon's own seek: the intermediate ticks skip the per-tick visual
                        // recomputes, the last two run in full so the frame that is drawn is honest
                        PhotonParticleManager.setFastSimulation(i < ticks - 2);
                        fx.particles().tickInternal();
                    }
                } finally {
                    PhotonParticleManager.setFastSimulation(false);
                }
            }

            @Override
            public void spawn(PreviewFxTimeline.Spawn spawn) {
                BoneLocator bones = scene.bones();
                if (bones == null) {
                    return;
                }
                PlaysPhotonFx plays = spawn.effect();
                // An effect that follows nothing is placed once, from the moment it fired, not the moment the
                // playhead is at; otherwise it slides along the bone as the timeline is dragged, which the montage
                // never does when played. Only for an unattached one: an attached effect is re-placed every frame
                // from the live pose by its own executor, so a pose from the past would be overwritten anyway.
                BoneLocator at = plays.attached() ? bones : scene.bonesAt(spawn.at());
                PhotonFxInstance replayed = FxSpawns.spawn(
                        fx.level(),
                        plays.fx(),
                        new BoneAnchor(at == null ? bones : at, plays.bone(), null, scene.body()),
                        plays.attached(),
                        plays.locationOffset(),
                        plays.rotationOffset(),
                        plays.scale(),
                        new PhotonFxSource.Script(SCRUB_TAG),
                        scene.tree(),
                        PreviewFxTimeline.seedOf(spawn));
                if (replayed != null) {
                    // The replay carries the Play Rate too: the scrub spawns its own copies (not through
                    // PhotonFxNotifies.spawn), and at 1x a paused preview would show the FX at full speed while the
                    // same frame in a world shows it slowed. The notify's own rate alone, deliberately: a scrub
                    // reconstructs a moment with nothing advancing, so there is no montage rate for Follow
                    // Animation Rate to honour.
                    replayed.setPlayRate(plays.playRate());
                    // the pose the body had when the effect fired, not the one the playhead shows now: an unattached
                    // one was placed from it already
                    PoseCopyRows.copyInto(
                            replayed, plays, scene.body(), () -> plays.attached() ? scene.bonesAt(spawn.at()) : at);
                    started.put(spawn.notifyId(), replayed);
                    handoff.park(plays, replayed, spawn.progress() * spawn.duration());
                }
            }

            /**
             * What the window animates, at the progress the replay has reached: a playhead standing still has no
             * elapsed time for the window to push from, so the replay walks it ({@link PreviewFxTimeline#replay}).
             */
            @Override
            public void drive(PreviewFxTimeline.Spawn spawn, float progress) {
                PhotonFxInstance replayed = started.get(spawn.notifyId());
                if (replayed != null) {
                    spawn.effect().pushDrives(replayed, progress);
                }
            }
        };
    }
}
