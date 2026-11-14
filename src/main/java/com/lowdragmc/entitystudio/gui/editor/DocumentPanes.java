package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The panes that belong to a document editor's own window tree and must stay in it.
 *
 * <p>A document editor (the Animation Blueprint window, the Blend Space window) hosts a nested
 * {@code SplittableWindow} tree with its own panes — preview, outliner, details, graph tabs — and sets a
 * {@code viewFilter} on its root, which stops the editor's panes (the Scene, say) being dropped into the document.
 * That check is one-way: {@code SplittableWindow.acceptsView} consults its own filter and then walks up to its parent
 * window, and a document's root has no parent, so nothing consults the document when one of its panes is dragged out.
 * Such a pane landed in the editor's dock tree: the document lost it for good, and it survived the document closing.
 *
 * <p>This is the other half: the editor's root asks here before accepting anything. The tab strips are covered by
 * {@code ViewContainer}, which consults its window's {@code acceptsView} as of LDLib2 2.2.35.1 (its tab header runs
 * its own drag handling and used to ignore the filter). Weakly held, so forgetting to {@link #release} a pane cannot
 * keep it alive.
 */
public final class DocumentPanes {

    private static final Set<View> CONFINED = Collections.newSetFromMap(new WeakHashMap<>());

    private DocumentPanes() {}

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
