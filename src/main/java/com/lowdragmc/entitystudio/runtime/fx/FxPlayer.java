package com.lowdragmc.entitystudio.runtime.fx;

import org.jetbrains.annotations.Nullable;

/**
 * <b>A component that plays one FX at its object</b> — what a script's Play / Stop FX nodes drive.
 *
 * <p>Implemented by the client's {@code PhotonFxPlayerComponent}. A server tree carries an
 * {@code UnknownComponent} in its place, which is not one of these, so a node that asks
 * {@code instanceof FxPlayer} does nothing there — the server neither knows the runtime nor
 * pretends to, and a server-side script that wants an effect asks a client through
 * {@code es_client_rpc}.
 *
 * <p>⚠️ <b>Registering it on the client alone is not what does that.</b> An integrated server
 * shares the client's process and the client's component registry. The stand-in comes from the
 * type's {@code ESComponentType.clientOnly()} flag and the swap
 * {@code PrefabInstance.demoteClientOnly} / {@code ESObject.addComponent} make when the tree's host
 * is on a server level — a decision taken from the level, not from which classes are loaded.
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
