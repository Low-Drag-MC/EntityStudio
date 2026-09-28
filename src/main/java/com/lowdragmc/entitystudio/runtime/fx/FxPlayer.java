package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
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
 *
 * <p>From a script (doc 47) a call aimed at a server's tree is a deliberate no-op, and says nothing
 * ({@code BuiltInMemberTargets}).
 */
@ScriptClass(category = "es_fx")
public interface FxPlayer {

    /**
     * Starts the FX, or restarts it when it is already playing — Unreal's {@code Activate (bReset)} on a Niagara
     * component. Nothing on a server, where no effect is drawn.
     */
    @ScriptCallable(name = "playFX")
    void play();

    /**
     * Stops the FX — Unreal's {@code Deactivate}.
     *
     * @param force drop what is visible at once, rather than let it drain
     */
    @ScriptCallable(name = "stopFX")
    void stop(boolean force);

    /** Whether the component means to be playing — set by {@link #play}, cleared by {@link #stop} or the FX ending unlooped. */
    @ScriptCallable(name = "isFXPlaying", pure = true)
    boolean isPlaying();

    /** The current playback, or null when nothing is playing. */
    @Nullable
    @ScriptCallable(name = "getComponentFX", pure = true)
    FxHandle instance();
}
