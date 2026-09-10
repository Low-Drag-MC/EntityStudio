package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.PlacedNotify;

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
}
