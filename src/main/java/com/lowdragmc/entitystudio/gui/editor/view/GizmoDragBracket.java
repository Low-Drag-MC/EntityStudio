package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The begin and end a gizmo drag never had.</b>
 *
 * <p>LDLib2's transform gizmo writes its target many times a frame for as long as the mouse is
 * down and says nothing at either end. Whoever wants "that drag was one thing" — one undo step,
 * one snapshot before and one after — has to bracket it from outside, and the viewport's own
 * mouse down and up are the bracket: listened for in the capture phase so nothing in between can
 * swallow them, exactly as {@code ClipRecorder} does for a bone. This is that pair, reusable by
 * every viewport that hands the gizmo a timeline's handle.
 *
 * <p>A press that moves nothing still opens and closes a bracket; whoever listens compares before
 * with after and records nothing. A release the viewport never saw (the cursor left it) is closed
 * by the next press, or by the target changing.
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
