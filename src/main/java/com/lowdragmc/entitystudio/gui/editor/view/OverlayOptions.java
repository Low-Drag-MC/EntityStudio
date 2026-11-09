package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The overlays' entries in the viewport's View menu</b> — where Unreal keeps <i>Preview Selected
 * Cameras</i>, beside the viewport's other show options.
 *
 * <p>One tick per kind anything has registered ({@link ComponentOverlays#register}), built from the
 * registry so an add-on's overlay is listed without editing this — whether it comes up when its
 * object is selected. How big one is and where it sits is the author's to drag, on the overlay itself
 * ({@link ViewportOverlays}).
 */
public final class OverlayOptions {

    private OverlayOptions() {
    }

    /** ⚠️ Built after the overlays have registered: the entries ARE the registry. */
    public static List<PreviewOptionsMenu.Option> options() {
        List<String> kinds = ComponentOverlays.kinds();
        List<PreviewOptionsMenu.Option> options = new ArrayList<>(kinds.size());
        for (String kind : kinds) {
            options.add(new PreviewOptionsMenu.Option(kind,
                    () -> ComponentOverlays.shown(kind),
                    on -> ComponentOverlays.setShown(kind, on)));
        }
        return options;
    }
}
