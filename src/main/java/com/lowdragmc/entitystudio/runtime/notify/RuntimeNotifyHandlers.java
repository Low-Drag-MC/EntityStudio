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

    /** The last kind this bootstrap named — so the field is read and the class initialised. */
    @SuppressWarnings("unused")
    private static volatile String SHIPPED = "";

    public static void bootstrap() {
        NotifyHandlers.bootstrap();
        // naming the type initialises the class, whose static ship() call is the registration;
        // a class already initialised by a clip that loaded first has registered already
        SHIPPED = ScriptNotifyHandler.TYPE.id();
    }
}
