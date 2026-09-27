package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The viewport's Overlays button</b> — Unity's Overlay menu, and where Unreal's
 * <i>Preview Selected Cameras</i> and <i>Camera Preview Size</i> live for this editor.
 *
 * <p>{@link GizmoOptions}' twin: one entry per kind anything has registered
 * ({@link ComponentOverlays#register}), built from the registry so an add-on's overlay is listed
 * without editing this, each opening its own switches — whether it comes up at all, and whatever the
 * overlay adds.
 */
public final class OverlayOptions {

    /** The id a UI test presses. */
    public static final String BUTTON_ID = "overlay_options";

    /** Whether this kind of overlay comes up when its object is selected. */
    public static final String SHOW = "es.view.overlay.visible";

    private OverlayOptions() {
    }

    /** The button, or null when nothing has registered an overlay — see {@link GizmoOptions#button}. */
    @Nullable
    public static UIElement button() {
        List<String> kinds = ComponentOverlays.kinds();
        if (kinds.isEmpty()) {
            return null;
        }
        List<PreviewOptionsMenu.Group> groups = new ArrayList<>(kinds.size());
        for (String kind : kinds) {
            List<PreviewOptionsMenu.Option> options = new ArrayList<>();
            options.add(new PreviewOptionsMenu.Option(SHOW,
                    () -> ComponentOverlays.shown(kind),
                    on -> ComponentOverlays.setShown(kind, on)));
            options.addAll(ComponentOverlays.options(kind));
            groups.add(new PreviewOptionsMenu.Group(kind, options));
        }
        return PreviewOptionsMenu.groupedButton(BUTTON_ID, "es.view.overlays", groups);
    }
}
