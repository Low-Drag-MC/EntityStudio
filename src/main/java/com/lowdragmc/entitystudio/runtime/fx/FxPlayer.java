package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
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

    /** Whether the component means to be playing — set by Play FX, cleared by Stop FX or the FX ending unlooped. */
    @ScriptCallable(name = "isFXPlaying", pure = true)
    boolean isPlaying();

    /** The current playback, or null when nothing is playing. */
    @Nullable
    @ScriptCallable(name = "getComponentFX", pure = true)
    FxHandle instance();

    /** The FX this component plays, by its id — Unreal's {@code Get Niagara System Asset}. */
    @ScriptCallable(name = "getFXAsset", pure = true, keywords = "get niagara system asset")
    @ScriptPin(kind = "fx")
    String fx();

    /**
     * Makes this component play another FX — Unreal's {@code Set Niagara System Asset}. What was showing goes at
     * once; the new FX starts if the old one was playing, or if Play On Enable is on. The same FX again changes
     * nothing.
     *
     * @param fx the FX's id, {@code photon:test} say; empty plays nothing
     * @implNote {@code UNiagaraComponent::SetAsset}, {@code NiagaraComponent.cpp:4620-4694}: same asset returns,
     * the instance is destroyed, and {@code bAutoActivate || bWasActive} activates the new one.
     */
    @ScriptCallable(name = "setFXAsset", keywords = "set niagara system asset")
    void setFx(@ScriptPin(kind = "fx") String fx);

    /**
     * Whether the FX starts when the component does — Unreal's {@code bAutoActivate}, which Set FX Asset reads
     * too.
     */
    @ScriptCallable(pure = true, keywords = "auto activate")
    boolean playOnEnable();

    /**
     * Sets Play On Enable — Unreal's {@code Set Auto Activate}. Nothing starts or stops now.
     *
     * @param playOnEnable start with the component
     */
    @ScriptCallable(keywords = "set auto activate")
    void setPlayOnEnable(boolean playOnEnable);

    /** Whether the FX starts again each time it ends, for as long as the component means to be playing. */
    @ScriptCallable(pure = true)
    boolean loop();

    /**
     * Sets Loop. A playback already under way ends or repeats by the new answer when it ends.
     *
     * @param loop start again each time it ends
     */
    @ScriptCallable
    void setLoop(boolean loop);

    /** Whether a playback follows the object after it spawns, or stays where it spawned. */
    @ScriptCallable(pure = true)
    boolean attached();

    /**
     * Sets Attached — for the next playback: one already under way keeps what it spawned with.
     *
     * @param attached follow the object after spawning
     */
    @ScriptCallable
    void setAttached(boolean attached);
}
