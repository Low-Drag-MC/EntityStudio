package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;

/**
 * The notify handler kinds that live in {@code runtime} rather than {@code core}, registered on
 * both sides at mod construction — the second half of {@link NotifyHandlers#bootstrap()}.
 *
 * <p>Two bootstraps rather than one because of the layering: {@code core} may not name a runtime
 * class, and {@code es:script} needs the script runner. {@code NotifyHandlersBootstrapTest} calls
 * both and then checks every concrete handler kind under the mod against what the two listed, so a
 * kind added to either package without a line here is a red test rather than a clip whose handler
 * silently loads as a named notify.
 */
public final class RuntimeNotifyHandlers {

    private RuntimeNotifyHandlers() {
    }

    public static void bootstrap() {
        NotifyHandlers.bootstrap();
        // ship() is idempotent, so this and the handler class's own static registration agree
        // whichever runs first — a clip that loaded before mod init has already done it
        NotifyHandlers.ship(ScriptNotifyHandler.ID, ScriptNotifyHandler::new);
        NotifyHandlers.ship(MontageNotifyWindowHandler.ID, MontageNotifyWindowHandler::new);
    }
}
