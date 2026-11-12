package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.client.fx.FxSpawns;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.photon.client.PhotonParticleManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Holds a preview's effects to its playhead</b> — the viewport half of {@link PreviewFxTimeline},
 * shared by the clip editor's preview and the montage editor's because the problem is the same in
 * both: an effect notify fires and lets go, so a dragged playhead re-poses the body exactly and
 * leaves the particles showing whatever they had reached.
 *
 * <p>While the transport is <b>playing</b> this does nothing: the scene runs on its own clock and
 * the two advance together, which is already right. While it is <b>paused</b> the particle scene is
 * paused with it and every change replays the effects that belong to the new moment.
 *
 * <p><b>What counts as a change</b> is the playhead <i>and the document's version</i>. Dragging the
 * gizmo on an effect notify, typing an offset into the Details pane, pointing it at another FX or
 * deleting it outright all leave the playhead where it was — and an author who has just moved an
 * effect is looking straight at it, so "it did not move until I nudged the timeline" is the whole
 * complaint. Every one of those bumps the version.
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
         * The pose <b>as it was at {@code seconds}</b> of the montage being previewed, or null when
         * this preview cannot sample one.
         *
         * <p>⚠️ What a replayed effect has to be placed from. The live pose stands for the playhead,
         * and a replay is putting back something that happened earlier — so an effect that does not
         * follow anything was being placed from a pose it never fired in, and dragging the timeline
         * dragged it around with it. See {@link MontagePoseAt}.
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
     * The tag the replay's effects are registered under, so a script asking for a tagged effect
     * never picks one up.
     *
     * <p>⚠️ No dots: {@code LangCoverageTest} reads a dotted string literal as a translation key an
     * author would be shown, and this one is a registry tag. It caught this exact line.
     */
    private static final String SCRUB_TAG = "preview-scrub";

    private final Scene scene;
    /** The playhead and document the scene currently stands for; -1 means "nothing yet". */
    private float simTime;

    private int simVersion = -1;
    private boolean paused;

    public PreviewFxScrub(Scene scene) {
        this.scene = scene;
    }

    /**
     * Call once per frame, after the tree has been advanced — which is where the notify dispatch
     * spawned whatever the new playhead opened, aged zero. A replay clears that along with
     * everything else and puts back what the moment actually calls for.
     */
    public void follow(
            boolean enabled,
            boolean playing,
            float playhead,
            int documentVersion,
            List<ClipDocument.NotifyItem> notifies) {
        PreviewPhotonFx fx = scene.effects();
        if (fx == null) {
            return;
        }
        if (!enabled || playing) {
            resume(fx);
            // ⚠️ NOT "remember where we are". While the switch is off, or while the transport plays,
            // the scene stands for nothing in particular — it is running on its own clock. Recording
            // the playhead here made the first paused frame look up to date, so turning the switch on
            // over an open window showed nothing at all until the playhead was nudged, and pausing
            // mid-play left whatever the effects had reached on screen.
            simVersion = -1;
            return;
        }
        if (!paused) {
            // ⚠️ Paused, or the scene goes on ageing the particles while the playhead stands still:
            // the whole point is that their age is a function of the playhead and nothing else
            fx.particles().pause();
            paused = true;
        }
        if (!PreviewFxTimeline.stale(simTime, simVersion, playhead, documentVersion)) {
            return;
        }
        simTime = playhead;
        simVersion = documentVersion;
        // Always a replay, never "tick the difference forward": dragging forward past a notify has
        // to start it, and the difference alone would not. The replay begins at the earliest effect
        // still alive rather than at zero, so one effect costs the ticks since its own notify.
        PreviewFxTimeline.replay(PreviewFxTimeline.spawnsAt(notifies, playhead), playhead, sim(fx));
    }

    /**
     * The preview came round again. With the switch on, whatever the last round left in the air goes
     * with it — an effect that outlives its own clip is otherwise still there on top of the new
     * round's, and three loops show three of everything.
     */
    public void looped(boolean clearOnLoop) {
        PreviewPhotonFx fx = scene.effects();
        if (fx != null && clearOnLoop) {
            fx.particles().clear();
            simTime = 0f;
        }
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
                fx.particles().clear();
                started.clear();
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
                // ⚠️⚠️⚠️ An effect that does not follow anything is placed ONCE, and the moment it
                // is placed from is the moment it fired — not the moment the playhead is at now.
                // The two are the same only when the scrub happens to be sitting on the notify, so
                // an unattached effect used to slide along the bone as the timeline was dragged,
                // which is nothing the montage does when it is played.
                //
                // ⚠️ Only for an unattached one, and not as a special case: an attached effect is
                // re-placed every frame from the live pose by its own executor, so handing it a
                // pose from the past would be overwritten on the next frame anyway.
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
                    // ⚠️ The replay has to carry the Play Rate as well, or a paused preview shows the
                    // FX at full speed while the same frame in a world shows it slowed — the scrub
                    // spawns its own copies (this path, not PhotonFxNotifies.spawn) and would
                    // otherwise leave every one of them at 1x.
                    //
                    // The notify's own rate alone, deliberately: Follow Animation Rate multiplies by
                    // the montage's rate, and a scrub is a reconstruction of a moment with nothing
                    // advancing — there is no montage rate in effect to honour.
                    replayed.setPlayRate(plays.playRate());
                    started.put(spawn.notifyId(), replayed);
                }
            }

            /**
             * And what the window animates, at the progress the replay has reached — a playhead that
             * is standing still has no elapsed time for the window to push from, so the replay walks
             * it ({@link PreviewFxTimeline#replay}).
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
