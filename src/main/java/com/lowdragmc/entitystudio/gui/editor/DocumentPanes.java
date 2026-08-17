package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.lowdraglib2.editor.ui.View;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The panes that belong to a document editor's own window tree and must stay in it.
 *
 * <p>A document editor (the Animation Blueprint window, the Blend Space window) hosts a nested
 * {@code SplittableWindow} tree with its own panes — preview, outliner, details, graph tabs. Each
 * of those editors already sets a {@code viewFilter} on its root, which is what stops one of the
 * <i>editor's</i> panes (the Scene, say) being dropped into a document. That check is one-way:
 * {@code SplittableWindow.acceptsView} consults its own filter and then walks UP to its parent
 * window, and a document's root has no parent — so nothing the editor's windows do is ever
 * consulted, and equally nothing consults the document when a pane is dragged the other way.
 *
 * <p>Dragged outward, a document's pane therefore landed in the editor's dock tree: it left the
 * document (which is then missing a pane it cannot get back) and it survived the document being
 * closed.
 *
 * <p>This is the other half of the pair: the editor's root asks here before accepting anything, so
 * confinement holds in both directions. The tab strips are covered too, but not from here —
 * {@code ViewContainer} consults its window's {@code acceptsView} directly as of LDLib2 2.2.35.1,
 * because its tab header runs its own drag handling and used to ignore the window's filter
 * entirely. Weakly held, so forgetting to {@link #release} a pane cannot keep it alive.
 */
public final class DocumentPanes {

    private static final Set<View> CONFINED =
            Collections.newSetFromMap(new WeakHashMap<>());

    private DocumentPanes() {
    }

    /** Marks a pane as belonging to a document editor's window tree. */
    public static void confine(View pane) {
        CONFINED.add(pane);
    }

    public static void release(View pane) {
        CONFINED.remove(pane);
    }

    /** Whether this view lives inside some document editor and must not dock in the shell. */
    public static boolean isConfined(View view) {
        return CONFINED.contains(view);
    }
}
