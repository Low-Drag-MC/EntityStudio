package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>The viewport's Gizmos button</b> — Unity's dropdown of the same name.
 *
 * <p>One entry per <i>kind</i> of helper geometry anything has registered
 * ({@link ComponentGizmos#register}), ticked when it is being drawn, all ticked to begin with. It is
 * built from the registry rather than from a written-out list on purpose: the point of the switch is
 * that an add-on's component can appear in it without editing this file, which a hard-coded list
 * would quietly not do.
 *
 * <p>Everything about how it behaves — a menu rather than a strip of switches, staying open across a
 * click so several can be set in one go, closing when it loses focus — is
 * {@link PreviewOptionsMenu}'s, which already had to solve all of it for the view options. This is
 * the list, not a second menu.
 *
 * <p>⚠️ The entries' state is read through {@link ComponentGizmos#shown}, which is a preference and
 * therefore <b>global to the editor</b> rather than per document. That is Unity's behaviour and the
 * one an author expects: "stop drawing collider outlines" is a statement about how they want to
 * work, not about one prefab.
 */
public final class GizmoOptions {

    /** The id a UI test presses. */
    public static final String BUTTON_ID = "gizmo_options";

    private GizmoOptions() {}

    /**
     * The button, or null when nothing has registered a gizmo at all.
     *
     * <p>Null rather than an empty menu: a button that opens nothing is a promise the editor does
     * not keep, and the header it would take a slot in is the one thing this whole menu exists to
     * stop crowding.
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
     * Whether this kind is drawn at all.
     *
     * <p>⚠️ "Visible" rather than "Show", and the reason is not taste: the row beside it is "Show
     * All", and every helper that finds a menu row — {@code EsUiTest.clickMenuLeaf}, and a human
     * scanning for one — matches on containment, so "Show" would name both of them.
     */
    public static final String SHOW = "es.view.gizmo.visible";
    /**
     * Whether it is drawn for every object rather than only the selected one.
     *
     * <p>Two rows rather than one three-state switch because they are two questions: "I never want
     * to see collision volumes" and "I am placing several of them and need them all on screen at
     * once". Unity splits them the same way — the Gizmos dropdown's per-script tick, and the scene
     * view drawing a collider for the selection.
     */
    public static final String SHOW_ALL = "es.view.gizmo.show_all";
}
