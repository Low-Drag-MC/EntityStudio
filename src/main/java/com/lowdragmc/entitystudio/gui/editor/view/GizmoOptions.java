package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.ArrayList;
import java.util.List;

/**
 * The viewport's Gizmos button — Unity's dropdown of the same name.
 *
 * <p>One entry per kind of helper geometry anything has registered ({@link ComponentGizmos#register}), ticked when it
 * is drawn, all ticked to begin with. Built from the registry, not a written-out list, so an add-on's component appears
 * in it without editing this file.
 *
 * <p>How it behaves (a menu, staying open across a click so several can be set in one go, closing when it loses focus)
 * is {@link PreviewOptionsMenu}'s; this is only the list.
 *
 * <p>The state is read through {@link ComponentGizmos#shown}, a preference global to the editor rather than per
 * document. That is Unity's behaviour: "stop drawing collider outlines" is about how the author works, not about one
 * prefab.
 */
public final class GizmoOptions {

    /** The id a UI test presses. */
    public static final String BUTTON_ID = "gizmo_options";

    private GizmoOptions() {}

    /**
     * The button, or null when nothing has registered a gizmo at all: a button that opens nothing would only crowd the
     * header.
     */
    public static UIElement button() {
        List<String> kinds = ComponentGizmos.kinds();
        if (kinds.isEmpty()) {
            return null;
        }
        List<PreviewOptionsMenu.Group> groups = new ArrayList<>(kinds.size());
        for (String kind : kinds) {
            groups.add(new PreviewOptionsMenu.Group(
                    kind,
                    List.of(
                            new PreviewOptionsMenu.Option(
                                    SHOW, () -> ComponentGizmos.shown(kind), on -> ComponentGizmos.setShown(kind, on)),
                            new PreviewOptionsMenu.Option(
                                    SHOW_ALL,
                                    () -> ComponentGizmos.showAll(kind),
                                    on -> ComponentGizmos.setShowAll(kind, on)))));
        }
        return PreviewOptionsMenu.groupedButton(BUTTON_ID, "es.view.gizmos", groups);
    }

    /**
     * Whether this kind is drawn at all. "Visible" rather than "Show": the row beside it is "Show All", and finding a
     * menu row ({@code EsUiTest.clickMenuLeaf}, or a human scanning) matches on containment, so "Show" would name both.
     */
    public static final String SHOW = "es.view.gizmo.visible";
    /**
     * Whether it is drawn for every object rather than only the selected one. Two rows rather than one three-state
     * switch because they are two questions ("never show collision volumes", "show them all while I place several").
     * Unity splits them the same way: the Gizmos dropdown's per-script tick, and the scene view drawing a collider for
     * the selection.
     */
    public static final String SHOW_ALL = "es.view.gizmo.show_all";
}
