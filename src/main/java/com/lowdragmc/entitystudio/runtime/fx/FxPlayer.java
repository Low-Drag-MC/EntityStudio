package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import org.jetbrains.annotations.Nullable;

/**
 * A component that plays one FX at its object; what a script's Play / Stop FX nodes drive.
 *
 * <p>Implemented by the client's {@code PhotonFxPlayerComponent}. A server tree carries an {@code UnknownComponent}
 * in its place, so a node that asks {@code instanceof FxPlayer} does nothing there, and a script call aimed at a
 * server's tree is a deliberate, silent no-op ({@code BuiltInMemberTargets}). A server-side script that wants an
 * effect asks a client through {@code es_client_rpc}.
 *
 * <p>Registering the type on the client alone does not get the stand-in, because an integrated server shares the client's
 * process and component registry. The stand-in comes from the type's {@code ESComponentType.clientOnly()} flag and the
 * swap {@code PrefabInstance.demoteClientOnly} and {@code ESObject.addComponent} make when the tree's host is on a
 * server level: decided from the level, not from which classes are loaded.
 */
@ScriptClass(category = "es_fx")
public interface FxPlayer {

    /**
     * Starts the FX, or restarts it when it is already playing. Nothing on a server, where no effect is drawn.
     *
     * @implNote Unreal's {@code Activate (bReset)} on a Niagara component.
     */
    @ScriptCallable(name = "playFX")
    void play();

    /**
     * Stops the FX.
     *
     * @param force drop what is visible at once, rather than let it drain
     * @implNote Unreal's {@code Deactivate}.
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

    /**
     * The FX this component plays, by its id.
     *
     * @implNote Unreal's {@code Get Niagara System Asset}.
     */
    @ScriptCallable(name = "getFXAsset", pure = true, keywords = "get niagara system asset")
    @ScriptPin(kind = "fx")
    String fx();

    /**
     * Makes this component play another FX. What was showing goes at once; the new FX starts if the old one was
     * playing, or if Play On Enable is on. The same FX again changes nothing.
     *
     * @param fx the FX's id, {@code photon:test} say; empty plays nothing
     * @implNote Unreal's {@code Set Niagara System Asset}, as {@code UNiagaraComponent::SetAsset}: the same asset
     * returns, the instance is destroyed, and {@code bAutoActivate || bWasActive} activates the new one.
     */
    @ScriptCallable(name = "setFXAsset", keywords = "set niagara system asset")
    void setFx(@ScriptPin(kind = "fx") String fx);

    /**
     * Whether the FX starts when the component does; Set FX Asset reads it too.
     *
     * @implNote Unreal's {@code bAutoActivate}.
     */
    @ScriptCallable(pure = true, keywords = "auto activate")
    boolean playOnEnable();

    /**
     * Sets Play On Enable. Nothing starts or stops now.
     *
     * @param playOnEnable start with the component
     * @implNote Unreal's {@code Set Auto Activate}.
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
