package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * <b>Effects that stand for a time on the timeline, not for a moment in the past.</b>
 *
 * <p>A notify fires and lets go: the particles then live on their own clock, so dragging the
 * playhead re-poses the body exactly and leaves the effects showing whatever they happened to be
 * showing. Photon's own timeline does not have this problem because it re-simulates
 * ({@code SceneView.simulateTo}: forward is more ticks, backward is a reset and a replay), and this
 * is the same thing for a montage's effect notifies.
 *
 * <p><b>Only the effects are integrated, not the montage.</b> Replaying the driver would mean
 * evaluating the graph once per tick and firing every other kind of notify again — a scrub would
 * play a hundred footsteps. Instead the effects that should be alive at the target time are started
 * again in their own order, and the particle scene is ticked <i>between</i> them: one effect costs
 * {@code target − its own notify}, which is what "integrate from the notify that started it" means
 * when there is more than one.
 *
 * <p>What it does not cover, deliberately: a notify inside a slot's clip. The montage timeline does
 * not show those either — the segment is one block — so an author scrubbing a montage is not looking
 * for them.
 *
 * <p>The control flow is here and the scene is behind {@link Sim} so that the order and the gaps can
 * be asserted without a particle engine.
 */
public final class PreviewFxTimeline {

    public static final float TICKS_PER_SECOND = 20f;

    /**
     * How far back a replay may reach. A point notify near zero with the playhead half a minute
     * later would otherwise simulate six hundred ticks for an effect that died in the first two;
     * past this the replay starts here and the oldest effects are simply missing, which is what they
     * would look like anyway.
     */
    public static final int MAX_REPLAY_TICKS = 20 * 30;

    private static final float EPSILON = 1e-4f;

    private PreviewFxTimeline() {}

    /**
     * One effect to start, the montage time it starts at, and how far through its window the moment
     * being reconstructed is — {@code 0} for an instant notify, which has no window.
     *
     * <p>The progress is computed here, where the target time is known, rather than in the scene:
     * what an effect's property animations should read at this moment is part of "what stands for
     * this time", and it is assertable without a particle engine.
     *
     * @param duration how long the window is, or {@code 0} for an instant notify — what turns a tick
     *                 of the replay into the progress the window had reached by then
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
     * The effects that should be on screen at {@code target}, earliest first.
     *
     * <p>A window that has closed is left out: its effect was stopped when it closed. An instant one
     * is kept however old it is — how long a Photon FX lives is the FX's business, and ticking the
     * replay forward is what makes a dead one die.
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
     * Clears the scene and runs {@code spawns} so that it stands for {@code target}: each is started
     * at its own time and the scene is ticked between them, then on to the target.
     *
     * <p>⚠️ A window that <b>animates properties</b> is driven as the replay goes rather than once at
     * the end ({@link PlaysPhotonFx#animatesProperties}): what a particle is emitted with is read at
     * the tick it is emitted, so the values have to walk the window the way they did when it played.
     * Everything the replay leaves on screen is then driven once more with the progress the playhead
     * itself stands for, which is what the drawn frame is measured against and is not tick-aligned.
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
     * Ticks the scene from {@code from} to {@code to}, pushing what the windows started so far
     * animate as it goes — in one call when there is nothing to push, which is every replay that has
     * no property animations in it.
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
     * Whether a paused preview's effects no longer stand for the moment it is showing — the playhead
     * moved, <b>or the document changed under it</b>.
     *
     * <p>⚠️ The version half is not an optimisation, it is half the feature. Dragging an effect
     * notify's gizmo, typing an offset into the Details pane, pointing it at another FX or deleting
     * it outright all leave the playhead exactly where it was, and an author who has just moved an
     * effect is looking straight at it: "it did not move until I nudged the timeline" was the
     * complaint. Every one of those edits bumps the document's version
     * ({@code NotifyList.notifyEdited}), which is what makes them a change here.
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
     * The seed an effect starts from, or 0 for "none — take the level's random", which is what an
     * effect in a world always does.
     *
     * <p>⚠️ <b>The replay puts an effect at the right point in its life; only a seed makes it the
     * same picture twice.</b> Unseeded, a scrub to 0.4 s shows an effect that is genuinely 0.4 s old
     * every time, but a different draw of it — which is right for a game and wrong for comparing two
     * frames. An author who wants the second kind pins {@code Editor Seed}; the default is a fresh
     * one, because an effect that looks identical on every swing is the more common complaint.
     */
    public static long seedOf(Spawn spawn) {
        return spawn.effect().editorSeed();
    }
}
