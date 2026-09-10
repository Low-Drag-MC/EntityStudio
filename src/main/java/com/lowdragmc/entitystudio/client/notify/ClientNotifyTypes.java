package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyTypes;

/**
 * The notify types only a client has — the ones that play a sound or an effect. Registered from
 * {@code FMLClientSetupEvent} and from nowhere a dedicated server reaches (doc 27 §6-5): that
 * server never learns these ids, so a clip carrying one loads there as an {@code UnknownNotify} and
 * is never asked to do anything.
 *
 * <p>⚠️ <b>Which is only half of the split.</b> An <i>integrated</i> server runs in the client's
 * process against this very registry and dispatches the same clip, so registration says nothing
 * about which side a delivery is on. {@link ClientNotifies#deliversHere} is the other half and the
 * per-delivery one: every type here asks it first, and that is what keeps one swing from being
 * heard twice in a single-player world.
 *
 * <p>The types both sides have are {@code RuntimeNotifyTypes}.
 */
public final class ClientNotifyTypes {

    private ClientNotifyTypes() {
    }

    public static void bootstrap() {
        NotifyTypes.register(PlaySoundNotify.TYPE);
        NotifyTypes.register(PlayPhotonFxNotify.TYPE);
        NotifyTypes.register(TimedPhotonFxNotify.TYPE);
    }
}
