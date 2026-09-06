package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyTypes;

/**
 * The notify types both sides have, registered at mod construction.
 *
 * <p>Every type here registers itself in its static initialiser too, so an asset that loads before
 * mod init already finds it; this exists so that the set is written down in one place and the
 * client's own bootstrap ({@code ClientNotifyTypes}) has something to follow. The sound and effect
 * types are deliberately <b>not</b> here — they are client classes, and a dedicated server must
 * never learn their ids (doc 27 §3.2).
 */
public final class RuntimeNotifyTypes {

    private RuntimeNotifyTypes() {
    }

    public static void bootstrap() {
        NotifyTypes.register(NamedNotify.TYPE);
        NotifyTypes.register(NamedNotifyState.TYPE);
        NotifyTypes.register(MontageNotify.TYPE);
        NotifyTypes.register(MontageNotifyWindow.TYPE);
        NotifyTypes.register(ScriptNotify.TYPE);
        NotifyTypes.register(ScriptNotifyState.TYPE);
    }
}
