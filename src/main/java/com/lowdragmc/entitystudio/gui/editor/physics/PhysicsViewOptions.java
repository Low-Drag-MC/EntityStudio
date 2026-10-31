package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;

/**
 * How the physics asset editor's viewport draws — the view half of UE's {@code UPhysicsAssetEditorOptions}, kept per user
 * in {@link EditorPrefs} as UE keeps its own, so every open tab and the next session agree.
 */
public final class PhysicsViewOptions {

    public enum Bodies {
        SOLID,
        WIREFRAME,
        SOLID_AND_WIREFRAME,
        HIDDEN;

        public boolean solid() {
            return this == SOLID || this == SOLID_AND_WIREFRAME;
        }

        public boolean wire() {
            return this == WIREFRAME || this == SOLID_AND_WIREFRAME;
        }
    }

    public enum ColorBy {
        /** Its own colour, from its bone's name: stays put however the asset is edited */
        BODY,
        PHYSICS_TYPE,
        COLLISION_GROUP,
        /** Light to heavy */
        MASS
    }

    private static final String BODIES = "physics.bodies";
    private static final String MESH = "physics.mesh";
    private static final String XRAY = "physics.xray";
    private static final String COLOR_BY = "physics.color_by";
    private static final String MASS_LABELS = "physics.mass_labels";
    private static final String COUNTS = "physics.counts";
    private static final String CENTER_OF_MASS = "physics.center_of_mass";

    private PhysicsViewOptions() {
    }

    public static Bodies bodies() {
        return pick(Bodies.values(), EditorPrefs.number(BODIES, Bodies.SOLID.ordinal()));
    }

    public static void setBodies(Bodies mode) {
        EditorPrefs.setNumber(BODIES, mode.ordinal());
    }

    public static boolean meshShown() {
        return EditorPrefs.flag(MESH, true);
    }

    public static void setMeshShown(boolean shown) {
        EditorPrefs.setFlag(MESH, shown);
    }

    /** The part of a body inside the mesh shows faintly through it, so the mesh need not be hidden to see what it hides. */
    public static boolean xray() {
        return EditorPrefs.flag(XRAY, true);
    }

    public static void setXray(boolean on) {
        EditorPrefs.setFlag(XRAY, on);
    }

    public static ColorBy colorBy() {
        return pick(ColorBy.values(), EditorPrefs.number(COLOR_BY, ColorBy.BODY.ordinal()));
    }

    public static void setColorBy(ColorBy colorBy) {
        EditorPrefs.setNumber(COLOR_BY, colorBy.ordinal());
    }

    public static boolean massLabels() {
        return EditorPrefs.flag(MASS_LABELS, false);
    }

    public static void setMassLabels(boolean on) {
        EditorPrefs.setFlag(MASS_LABELS, on);
    }

    /** UE's Center of Mass markers: a small cross where each body's mass is centred */
    public static boolean centerOfMass() {
        return EditorPrefs.flag(CENTER_OF_MASS, false);
    }

    public static void setCenterOfMass(boolean on) {
        EditorPrefs.setFlag(CENTER_OF_MASS, on);
    }

    /** The asset's counts in the viewport's corner (UE's) */
    public static boolean counts() {
        return EditorPrefs.flag(COUNTS, true);
    }

    public static void setCounts(boolean on) {
        EditorPrefs.setFlag(COUNTS, on);
    }

    private static <E> E pick(E[] values, float stored) {
        int at = Math.round(stored);
        return values[at >= 0 && at < values.length ? at : 0];
    }
}
