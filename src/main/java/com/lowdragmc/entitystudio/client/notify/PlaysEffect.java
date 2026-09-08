package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.PlacedNotify;

/**
 * A notify that starts a Photon FX — {@link PlayEffectNotify} and {@link TimedEffectNotify}.
 *
 * <p>The two carry the same placement ({@link PlacedNotify}: bone, offset, rotation, scale) and
 * differ only in what ends the effect, so an editor that wants to <i>replay</i> them
 * ({@link PreviewFxTimeline}) can ask one interface instead of naming both classes and reading
 * their fields one at a time.
 */
public interface PlaysEffect extends PlacedNotify {

    /** The Photon FX id, {@code namespace:path}. */
    String effect();

    /** Whether the effect follows its anchor after spawning. */
    boolean attached();

    /**
     * The random seed the <b>editor preview</b> gives this effect, or 0 for a fresh one each time.
     *
     * <p>Only the preview reads it: in a world every playback should look a little different, which
     * is what an unseeded emitter does. In the editor the opposite is wanted while scrubbing — a
     * playhead dragged back and forth over the same frame should show the same picture, and it
     * cannot unless the particles start from the same numbers.
     */
    int editorSeed();
}
