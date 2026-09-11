package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;

/**
 * A notify that starts a Photon FX — {@link PlayPhotonFxNotify} and {@link TimedPhotonFxNotify}.
 *
 * <p>The two carry the same placement ({@link PlacedNotify}: bone, offset, rotation, scale) and
 * differ only in what ends the FX, so an editor that wants to <i>replay</i> them
 * ({@link PreviewFxTimeline}) can ask one interface instead of naming both classes and reading
 * their fields one at a time.
 */
public interface PlaysPhotonFx extends PlacedNotify {

    /** The Photon FX id, {@code namespace:path}. */
    String fx();

    /** Whether the FX follows its anchor after spawning. */
    boolean attached();

    /**
     * How fast the FX plays: 1 normal, 0.5 half speed. Multiplied by the animation's own rate when
     * {@link #followsAnimationRate()} says so — see {@link PhotonFxNotifies#rateFor}.
     */
    float playRate();

    /**
     * Whether the animation's playback rate multiplies into the FX's — Unreal's
     * {@code bApplyRateScaleAsTimeDilation} ({@code AnimNotifyState_TimedNiagaraEffect.cpp:40-43},
     * which sets the spawned component's {@code SetCustomTimeDilation(Animation->RateScale)}).
     */
    boolean followsAnimationRate();

    /**
     * The random seed the <b>editor preview</b> gives this FX, or 0 for a fresh one each time.
     *
     * <p>Only the preview reads it: in a world every playback should look a little different, which
     * is what an unseeded emitter does. In the editor the opposite is wanted while scrubbing — a
     * playhead dragged back and forth over the same frame should show the same picture, and it
     * cannot unless the particles start from the same numbers.
     */
    int editorSeed();

    /**
     * Writes whatever this notify animates on the FX, as of {@code progress} through its window
     * (doc 27 §10) — nothing, for a notify that animates nothing.
     *
     * <p>⚠️ Exists for the <b>preview's replay</b>. While an animation plays, a window pushes its
     * property animations every tick out of its own elapsed time; a paused, scrubbed preview has no
     * elapsed time — it reconstructs a moment — so the values have to be pushed from where the
     * playhead sits instead. Without it a scrubbed preview shows the FX at its authored value while
     * the same frame in a world shows it driven.
     */
    default void pushDrives(FxHandle fx, float progress) {
    }

    /**
     * Whether this notify animates any of the FX's properties. False for one that does not, which is
     * what lets a replay tick in whole batches.
     *
     * <p>⚠️ A replay has to push the values <b>as it goes</b> for a window that animates something: a
     * particle takes its start colour, its speed and its size at the tick it is emitted, so a replay
     * that pushed only the value the playhead stands for would emit the whole window with it — a
     * black-to-red gradient would come out all red, and a rate ramp would emit its peak from the
     * first tick. Nothing to push means nothing to interleave and the ticks can go in one call; see
     * {@link PreviewFxTimeline#replay}.
     */
    default boolean animatesProperties() {
        return false;
    }
}
