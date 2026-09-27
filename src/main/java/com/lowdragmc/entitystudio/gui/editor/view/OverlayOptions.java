package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The viewport's Overlays button</b> — Unity's Overlay menu, and where Unreal's
 * <i>Preview Selected Cameras</i> lives for this editor.
 *
 * <p>{@link GizmoOptions}' twin, and flatter: one tick per kind anything has registered
 * ({@link ComponentOverlays#register}), built from the registry so an add-on's overlay is listed
 * without editing this — whether it comes up when its object is selected, which is all Unity's
 * menu says about an overlay too. How big one is and where it sits is the author's to drag, on the
 * overlay itself ({@link ViewportOverlays}).
 */
public final class OverlayOptions {

    /** The id a UI test presses. */
    public static final String BUTTON_ID = "overlay_options";

    private OverlayOptions() {
    }

    /** The button, or null when nothing has registered an overlay — see {@link GizmoOptions#button}. */
    @Nullable
    public static UIElement button() {
        List<String> kinds = ComponentOverlays.kinds();
        if (kinds.isEmpty()) {
            return null;
        }
        List<PreviewOptionsMenu.Option> options = new ArrayList<>(kinds.size());
        for (String kind : kinds) {
            options.add(new PreviewOptionsMenu.Option(kind,
                    () -> ComponentOverlays.shown(kind),
                    on -> ComponentOverlays.setShown(kind, on)));
        }
        return PreviewOptionsMenu.button(BUTTON_ID, "es.view.overlays", options);
    }
}
