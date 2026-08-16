package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The bridge from a graph element on screen to the live evaluation behind the blueprint's preview
 * — what Unreal calls debugging an Animation Blueprint. Every graph element can ask "how much pose
 * weight is flowing through the node I was compiled from right now", and the wires and state boxes
 * render themselves from the answer.
 *
 * <p>Resolution goes up the UI tree rather than through constructor plumbing on purpose: every
 * subgraph dive builds a fresh view from the graph editor's factory, so anything handed in at
 * construction would only reach the level that happened to be open at the time. The document's
 * preview is a property of the {@link ABPEditorView} the element sits inside, and that never
 * changes under it.
 */
public final class AnimGraphDebug {

    /** Below this a branch is pruned by the runtime anyway — treat it as not flowing. */
    public static final float ACTIVE_EPS = 1e-3f;

    private AnimGraphDebug() {
    }

    /** The live preview instance for the document {@code element} belongs to, or null. */
    @Nullable
    public static AnimGraphInstance instanceOf(UIElement element) {
        ABPEditorView editor = element.getFirstAncestorOfType(ABPEditorView.class);
        if (editor == null) {
            return null;
        }
        var driver = editor.previewDriver();
        return driver == null ? null : driver.instance();
    }

    /** Whether that preview is advancing time (frozen overlays read as "paused", not "dead"). */
    public static boolean isPlaying(UIElement element) {
        ABPEditorView editor = element.getFirstAncestorOfType(ABPEditorView.class);
        var driver = editor == null ? null : editor.previewDriver();
        return driver != null && driver.isPlaying();
    }

    /**
     * Pose weight currently flowing through the node that editor element was compiled from, or
     * {@code 0} when there is no preview, the graph was compiled without debug info, or the branch
     * was pruned this frame.
     */
    public static float weightOf(@Nullable AnimGraphInstance instance, @Nullable UUID editorNodeUid) {
        if (instance == null || editorNodeUid == null) {
            return 0f;
        }
        int slot = instance.binding().graph().debugSlot(editorNodeUid);
        return slot < 0 ? 0f : instance.debugWeight(slot);
    }
}
