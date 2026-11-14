package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;

/**
 * The blueprint viewport's floor — Persona's {@code Show → Floor}: a flat ground at y = 0 that the grid draws and that
 * a Foot Placement in the previewed graph stands on. Switched off, the grid goes and the probe answers nothing, so the
 * node falls back to the animation's own ground plane and the pose is what the animation authored: how an author tells
 * "the animation is wrong" from "the ground is wrong".
 *
 * <p>Straight onto {@link EditorPrefs}, like the stats: a floor is not per document. Doc 36 §6 I5.
 */
public final class PreviewFloor {

    private static final GroundProbe FLOOR = GroundProbe.flat(0f);

    private PreviewFloor() {}

    /** The View-menu entry. */
    public static PreviewOptionsMenu.Option option() {
        return new PreviewOptionsMenu.Option(
                "es.preview.floor", PreviewFloor::isShown, on -> EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, on));
    }

    public static boolean isShown() {
        return EditorPrefs.flag(EditorPrefs.SHOW_FLOOR, true);
    }

    /** What a previewed graph's Foot Placement probes: the floor while it is shown, nothing otherwise. */
    public static GroundProbe probe() {
        return isShown() ? FLOOR : GroundProbe.NONE;
    }
}
