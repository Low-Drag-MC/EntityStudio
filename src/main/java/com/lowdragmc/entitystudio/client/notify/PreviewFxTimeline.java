package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Effects that stand for a time on the timeline, not for a moment in the past. A notify fires and lets go, so
 * dragging the playhead re-poses the body exactly and leaves the effects showing whatever they had reached. Photon's
 * own timeline re-simulates ({@code SceneView.simulateTo}: forward is more ticks, backward a reset and a replay); this
 * is the same for a montage's effect notifies.
 *
 * <p>Only the effects are replayed, not the montage: replaying the driver would evaluate the graph once per tick and
 * fire every other kind of notify again — a scrub would play a hundred footsteps. The effects that should be alive at
 * the target time are started again in their own order, with the particle scene ticked between them, so one effect
 * costs {@code target − its own notify}.
 *
 * <p>Deliberately not covered: a notify inside a slot's clip. The montage timeline does not show those either (the
 * segment is one block).
 *
 * <p>The control flow is here and the scene behind {@link Sim}, so the order and the gaps can be asserted without a
 * particle engine.
 */
public final class PreviewFxTimeline {

    public static final float TICKS_PER_SECOND = 20f;

    /**
     * How far back a replay may reach (30 s). Otherwise a point notify near zero with the playhead half a minute later
     * would simulate six hundred ticks for an effect that died in the first two; past this the oldest effects are
     * missing, which is what they would look like anyway.
     */
    public static final int MAX_REPLAY_TICKS = 20 * 30;

    private static final float EPSILON = 1e-4f;

    private PreviewFxTimeline() {}

    /**
     * One effect to start, the montage time it starts at, and how far through its window the moment being
     * reconstructed is ({@code 0} for an instant notify, which has no window). The progress is computed here, where
     * the target time is known, so it is assertable without a particle engine.
     *
     * @param duration how long the window is, or {@code 0} for an instant notify — what turns a tick of the replay
     *                 into the progress the window had reached by then
     */
    public record Spawn(float at, PlaysPhotonFx effect, int notifyId, float progress, float duration) {

        /** How far through this window {@code seconds} is, the same way the window itself measures it. */
        public float progressAt(float seconds) {
            return duration <= 0f ? 0f : TimedPhotonFxNotify.progressAt(seconds - at, duration);
        }
    }

    /** Where a replay lands: a preview's particle scene, or a recorder in a test. */
    public interface Sim {
        /** Drop everything on screen — the replay is about to say what should be there instead. */
        void clear();

        /** Advance the scene by whole ticks. */
        void tick(int ticks);

        void spawn(Spawn spawn);

        /**
         * Pushes what a started effect's window animates, at the progress the replay has reached —
         * {@link PlaysPhotonFx#pushDrives} on whatever {@link #spawn} made of it.
         */
        default void drive(Spawn spawn, float progress) {}
    }

    /**
     * The effects that should be on screen at {@code target}, earliest first. A closed window is left out: its effect
     * was stopped when it closed. An instant one is kept however old: how long a Photon FX lives is the FX's business,
     * and ticking the replay forward is what makes a dead one die.
     */
    public static List<Spawn> spawnsAt(List<ClipDocument.NotifyItem> notifies, float target) {
        List<Spawn> out = new ArrayList<>();
        for (ClipDocument.NotifyItem item : notifies) {
            if (!(item.instance() instanceof PlaysPhotonFx plays) || plays.fx().isEmpty()) {
                continue;
            }
            if (item.time() > target + EPSILON) {
                continue;
            }
            if (item.isState() && target >= item.endTime() - EPSILON) {
                continue;
            }
            out.add(new Spawn(
                    item.time(),
                    plays,
                    item.id(),
                    item.isState() ? TimedPhotonFxNotify.progressAt(target - item.time(), item.duration()) : 0f,
                    item.isState() ? item.duration() : 0f));
        }
        out.sort(Comparator.comparingDouble(Spawn::at));
        return out;
    }

    /**
     * Clears the scene and runs {@code spawns} so that it stands for {@code target}: each is started at its own time
     * and the scene is ticked between them, then on to the target.
     *
     * <p>A window that animates properties is driven as the replay goes, not once at the end
     * ({@link PlaysPhotonFx#animatesProperties}): a particle reads its values at the tick it is emitted. Everything
     * left on screen is then driven once more with the progress the playhead itself stands for, which is not
     * tick-aligned.
     */
    public static void replay(List<Spawn> spawns, float target, Sim sim) {
        sim.clear();
        if (spawns.isEmpty()) {
            return;
        }
        int targetTick = ticksOf(target);
        int earliest = Math.max(ticksOf(spawns.get(0).at()), targetTick - MAX_REPLAY_TICKS);
        int cursor = earliest;
        List<Spawn> driven = new ArrayList<>();
        for (Spawn spawn : spawns) {
            int at = Math.max(ticksOf(spawn.at()), earliest);
            cursor = advance(sim, driven, cursor, at);
            sim.spawn(spawn);
            if (spawn.effect().animatesProperties()) {
                driven.add(spawn);
            }
        }
        advance(sim, driven, cursor, targetTick);
        for (Spawn spawn : driven) {
            sim.drive(spawn, spawn.progress());
        }
    }

    /**
     * Ticks the scene from {@code from} to {@code to}, pushing what the windows started so far animate as it goes — in
     * one call when there is nothing to push.
     */
    private static int advance(Sim sim, List<Spawn> driven, int from, int to) {
        if (to <= from) {
            return from;
        }
        if (driven.isEmpty()) {
            sim.tick(to - from);
            return to;
        }
        for (int tick = from; tick < to; tick++) {
            float seconds = tick / TICKS_PER_SECOND;
            for (Spawn spawn : driven) {
                sim.drive(spawn, spawn.progressAt(seconds));
            }
            sim.tick(1);
        }
        return to;
    }

    /**
     * Whether a paused preview's effects no longer stand for the moment it is showing: the playhead moved, or the
     * document changed under it. The version half is half the feature, not an optimisation: edits to an effect notify
     * leave the playhead where it was (see {@link PreviewFxScrub}) and bump the document's version
     * ({@code NotifyList.notifyEdited}).
     *
     * @param simTime    the playhead the scene currently stands for
     * @param simVersion the document version it was replayed from; -1 for "nothing yet"
     */
    public static boolean stale(float simTime, int simVersion, float playhead, int documentVersion) {
        return simVersion != documentVersion || Math.abs(playhead - simTime) > EPSILON;
    }

    /** Seconds to whole ticks, never negative. */
    public static int ticksOf(float seconds) {
        return Math.max(0, Math.round(seconds * TICKS_PER_SECOND));
    }

    /**
     * The seed an effect starts from, or 0 for "none — take the level's random", as an effect in a world always does.
     *
     * <p>The replay puts an effect at the right point in its life; only a seed makes it the same picture twice.
     * Unseeded, a scrub to 0.4 s shows an effect genuinely 0.4 s old but a different draw each time — right for a
     * game, wrong for comparing two frames. An author who wants the latter pins {@code Editor Seed}; the default is a
     * fresh one, because an effect that looks identical on every swing is the more common complaint.
     */
    public static long seedOf(Spawn spawn) {
        return spawn.effect().editorSeed();
    }
}
