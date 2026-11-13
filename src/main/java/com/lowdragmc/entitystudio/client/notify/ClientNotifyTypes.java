package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyTypes;

/**
 * The notify types only a client has — the ones that play a sound or an effect. Registered from
 * {@code FMLClientSetupEvent} and from nowhere a dedicated server reaches (doc 27 §6-5): that server never learns these
 * ids, so a clip carrying one loads there as an {@code UnknownNotify} and is never asked to do anything.
 *
 * <p>That is only half the split: an integrated server shares this registry and dispatches the same clip.
 * {@link ClientNotifies#deliversHere} is the per-delivery half, which every type here asks first.
 *
 * <p>The types both sides have are {@code RuntimeNotifyTypes}.
 */
public final class ClientNotifyTypes {

    private ClientNotifyTypes() {}

    public static void bootstrap() {
        NotifyTypes.register(PlaySoundNotify.TYPE);
        NotifyTypes.register(PlayPhotonFxNotify.TYPE);
        NotifyTypes.register(TimedPhotonFxNotify.TYPE);
    }
}
