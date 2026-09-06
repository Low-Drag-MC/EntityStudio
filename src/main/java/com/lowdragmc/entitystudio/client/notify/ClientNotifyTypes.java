package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyTypes;

/**
 * The notify types only a client has — the ones that play a sound or an effect. Registered from
 * {@code FMLClientSetupEvent} and from nowhere a dedicated server reaches, which is the whole of
 * the client/server split for them (doc 27 §6-5): the server never learns these ids, so a clip
 * carrying one loads there as an {@code UnknownNotify} and is never asked to do anything.
 *
 * <p>The types both sides have are {@code RuntimeNotifyTypes}.
 */
public final class ClientNotifyTypes {

    private ClientNotifyTypes() {
    }

    public static void bootstrap() {
        NotifyTypes.register(PlaySoundNotify.TYPE);
        NotifyTypes.register(PlayEffectNotify.TYPE);
        NotifyTypes.register(TimedEffectNotify.TYPE);
    }
}
