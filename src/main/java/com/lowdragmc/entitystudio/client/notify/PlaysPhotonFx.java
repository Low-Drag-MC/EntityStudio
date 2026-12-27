package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import java.util.List;

/**
 * A notify that starts a Photon FX — {@link PlayPhotonFxNotify} and {@link TimedPhotonFxNotify}. The two carry the
 * same placement ({@link PlacedNotify}: bone, offset, rotation, scale) and differ in what ends the FX, so an editor
 * replaying them ({@link PreviewFxTimeline}) asks one interface instead of naming both classes.
 */
public interface PlaysPhotonFx extends PlacedNotify {

    /** The Photon FX id, {@code namespace:path}. */
    String fx();

    /** Whether the FX follows its anchor after spawning. */
    boolean attached();

    /** Whether the FX is dropped at once when its body is gone, rather than let come to its end ({@link FxHandle}). */
    boolean forcedDeath();

    /**
     * How fast the FX plays: 1 normal, 0.5 half speed. Multiplied by the animation's own rate when
     * {@link #followsAnimationRate()} says so — see {@link PhotonFxNotifies#rateFor}.
     */
    float playRate();

    /**
     * Whether the animation's playback rate multiplies into the FX's — Unreal's
     * {@code bApplyRateScaleAsTimeDilation}, which sets the spawned component's
     * {@code SetCustomTimeDilation(Animation->RateScale)}.
     */
    boolean followsAnimationRate();

    /**
     * The random seed the editor preview gives this FX, or 0 for a fresh one each time. Only the preview reads it: in
     * a world every playback should look a little different, but a playhead scrubbed back and forth over one frame
     * should show the same picture, which needs the particles to start from the same numbers.
     */
    int editorSeed();

    /**
     * The FX's model emitters that take a still copy of the body as the FX starts: an afterimage left where the body
     * was, in the pose it had ({@link PhotonFxInstance#copyPose}). Empty for none, and the emitters draw their own
     * models as authored.
     */
    List<String> poseCopies();

    /**
     * Writes whatever this notify animates on the FX, as of {@code progress} through its window (doc 27 §10) —
     * nothing, for a notify that animates nothing.
     *
     * <p>For the preview's replay: while an animation plays, a window pushes its drives out of its own elapsed time,
     * but a paused, scrubbed preview reconstructs a moment and has none, so the values are pushed from where the
     * playhead sits. Without it a scrubbed preview shows the FX at its authored value while the same frame in a world
     * shows it driven.
     */
    default void pushDrives(FxHandle fx, float progress) {}

    /**
     * Whether this notify animates any of the FX's properties. False lets a replay tick in whole batches.
     *
     * <p>For one that does, a replay has to push the values as it goes: a particle takes its start colour, speed and
     * size at the tick it is emitted, so pushing only the playhead's value would emit the whole window with it — a
     * black-to-red gradient would come out all red, a rate ramp would emit its peak from the first tick. See
     * {@link PreviewFxTimeline#replay}.
     */
    default boolean animatesProperties() {
        return false;
    }
}
