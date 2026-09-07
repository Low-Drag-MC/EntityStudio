package com.lowdragmc.entitystudio.runtime.fx;

import org.jetbrains.annotations.Nullable;

/**
 * <b>A component that plays one FX at its object</b> — what a script's Play / Stop FX nodes drive.
 *
 * <p>Implemented by the client's {@code FXPlayerComponent}, which is registered on the client
 * alone; a server loads the same prefab with an {@code UnknownComponent} in its place, which is
 * not one of these, so a node that asks {@code instanceof FxPlayer} does nothing there. That is the
 * whole of the split: the server neither knows the runtime nor pretends to, and a server-side
 * script that wants an effect asks a client through {@code es_client_rpc}.
 */
public interface FxPlayer {

    /** Starts the FX, or restarts it when it is already playing. */
    void play();

    /** Stops the FX: {@code force} drops what is visible at once, otherwise it drains. */
    void stop(boolean force);

    /** Whether the component means to be playing — set by {@link #play}, cleared by {@link #stop} or the FX ending unlooped. */
    boolean isPlaying();

    /** The current playback, or null when nothing is playing. */
    @Nullable
    FxHandle instance();
}
