package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import org.jetbrains.annotations.Nullable;

/**
 * The begin and end a gizmo drag does not have.
 *
 * <p>LDLib2's transform gizmo writes its target many times a frame while the mouse is down and says nothing at either
 * end, so "that drag was one thing" (one undo step, a snapshot before and after) has to be bracketed from outside: by
 * the viewport's own mouse down and up, listened for in the capture phase so nothing in between can swallow them, as
 * {@code ClipRecorder} does for a bone. Reusable by every viewport that hands the gizmo a timeline's handle.
 *
 * <p>A press that moves nothing still opens and closes a bracket; the listener compares before with after and records
 * nothing. A release the viewport never saw (the cursor left it) is closed by the next press, or by the target
 * changing.
 */
public final class GizmoDragBracket {

    @Nullable
    private TimelineHost.GizmoDrag drag;

    private boolean open;

    public GizmoDragBracket(SceneEditor sceneEditor) {
        sceneEditor.addEventListener(UIEvents.MOUSE_DOWN, e -> began(), true);
        sceneEditor.addEventListener(UIEvents.MOUSE_UP, e -> ended(), true);
    }

    /** Who hears the next drags; null for nobody. Closes a bracket left open on the previous listener. */
    public void listen(@Nullable TimelineHost.GizmoDrag drag) {
        ended();
        this.drag = drag;
    }

    private void began() {
        ended();
        if (drag != null) {
            open = true;
            drag.began();
        }
    }

    private void ended() {
        if (open) {
            open = false;
            if (drag != null) {
                drag.ended();
            }
        }
    }
}
