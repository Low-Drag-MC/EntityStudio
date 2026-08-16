package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * "Re-inspect the current selection" hook.
 *
 * <p>Lives with the prefab framework rather than with the editor because it is an INVERSION point:
 * components call it, the editor installs the handler. Keeping it in the editor package would make
 * the framework depend on the editor, which is the wrong direction (design doc 17 §3).
 *
 * <p>Component configurators that change
 * what the inspector should SHOW (mesh reference resolved -> material rows appear, component
 * added/removed) call {@link #request()}; the active {@link ESEditor} installs the handler
 * that rebuilds the inspector for the last-selected object.
 */
public final class InspectorRefresh {
    private static Runnable handler;

    private InspectorRefresh() {
    }

    public static void setHandler(Runnable h) {
        handler = h;
    }

    public static void request() {
        if (handler != null) {
            handler.run();
        }
    }
}
