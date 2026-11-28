package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a {@link TransformGizmo} drag into one {@link TimelineHost.GizmoDrag} bracket (begin on handle grab, end on
 * release, cancel, or target/mode change).
 *
 * <p>Uses {@link TransformGizmo#setOnDragStart} and {@link TransformGizmo#setOnDragEnd} directly rather than raw
 * viewport mouse events, so releasing outside the viewport still commits the drag and right-click cancelling restores
 * the target before {@code ended()} compares before with after.
 */
public final class GizmoDragBracket {

    @Nullable
    private TimelineHost.GizmoDrag drag;

    private boolean open;

    public GizmoDragBracket(SceneEditor sceneEditor) {
        TransformGizmo gizmo = sceneEditor.getTransformGizmo();
        gizmo.setOnDragStart(this::began);
        gizmo.setOnDragEnd(cancelled -> ended());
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
