package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;

/**
 * <b>Who started an effect</b> — the tag a {@link LivePhotonFx} registry finds it back by.
 *
 * <p>Unreal's timed effect finds its own particle component again by iterating the mesh's
 * attached children and matching the socket name ({@code AnimNotifyState_TimedParticleEffect.cpp:44-50});
 * the Niagara one matches a component tag. This is that tag, typed: a notify's identity within
 * its asset, the component that owns the effect, or a name a script chose.
 */
public sealed interface PhotonFxSource {

    /**
     * A notify's delivery. {@code sourceName} + {@code eventId} + {@code montageInstanceId} is the
     * same identity {@code NotifyRef.sameWindow} uses; {@code label} is what the author sees on the
     * bar and what a script asks for.
     */
    record Notify(String sourceName, int eventId, int montageInstanceId, String label) implements PhotonFxSource {
    }

    /** A component's own effect — at most one at a time, and the component is its owner. */
    record Component(ESComponent component) implements PhotonFxSource {
    }

    /** Started by a script, under a name the script chose; empty for an anonymous one. */
    record Script(String tag) implements PhotonFxSource {
    }

    static Notify notify(NotifyContext ctx) {
        return new Notify(ctx.sourceName(), ctx.event().id(), ctx.fire().ref().montageInstanceId(), ctx.name());
    }
}
