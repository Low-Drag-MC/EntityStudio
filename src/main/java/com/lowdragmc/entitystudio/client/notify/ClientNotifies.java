package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;

/**
 * The one question every client-only notify asks first: <b>is this delivery on the side that
 * draws and listens?</b>
 *
 * <p>A dedicated server never has these classes. But a single-player world is one JVM holding a
 * client <i>and</i> an integrated server, both dispatching notifies off the same montage against
 * the same process-wide registry — so "the class exists" says nothing about which side is calling.
 * The {@link NotifyEnvironment} does: a client, or an editor preview (whose tree rides no entity
 * and is never a server). The integrated server's dispatcher answers neither and plays nothing,
 * which is what keeps a swing from sounding twice.
 */
public final class ClientNotifies {

    private ClientNotifies() {
    }

    public static boolean deliversHere(NotifyEnvironment env) {
        return env.clientSide() || env.editorPreview();
    }
}
