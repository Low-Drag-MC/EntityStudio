package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

/**
 * Keeps the keyboard inside a document editor's own pane.
 *
 * <p>ModularUI focuses the nearest focusable ancestor of whatever was clicked, and keyboard events
 * only travel through the focused element's ancestors. A document root that is not focusable
 * therefore never appears in that chain: clicking its viewport or an empty part of it leaves the
 * focus on the editor root instead, and the editor's shortcuts — which resolve the transport and the
 * viewport they act on from the focus chain — cannot tell which document the author is in.
 *
 * <p>Nothing here takes focus away from anything: a text field still gets focused, and still gets
 * its keys first.
 */
public final class DocumentFocus {

    private DocumentFocus() {
    }

    /** Makes {@code root} — a document editor's own element — able to hold the focus. */
    public static void claimFor(UIElement root) {
        root.setFocusable(true);
    }
}
