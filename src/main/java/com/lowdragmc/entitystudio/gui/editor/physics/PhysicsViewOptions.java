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

    /** UE's constraint drawing modes; a selected constraint always shows its limits */
    public enum Constraints {
        HIDDEN,
        /** Only where each joint is: its two frames */
        POSITIONS,
        LIMITS
    }

    /** UE's Constraint Scale: how big the joints are drawn, against UE's own 4 cm and 10 cm */
    public static final float[] CONSTRAINT_SCALES = {0.5f, 1, 2, 4};

    private static final String CONSTRAINTS = "physics.constraints";
    private static final String CONSTRAINTS_SELECTED_ONLY = "physics.constraints.selected_only";
    private static final String CONSTRAINTS_AS_POINTS = "physics.constraints.as_points";
    private static final String VIOLATED_LIMITS = "physics.constraints.violated";
    private static final String CONSTRAINT_SCALE = "physics.constraints.scale";
    private static final String BODIES = "physics.bodies";
    private static final String SELECTION_PATH = "physics.bodies.selection_path";
    private static final String MESH = "physics.mesh";
    private static final String XRAY = "physics.xray";
    private static final String COLOR_BY = "physics.color_by";
    private static final String MASS_LABELS = "physics.mass_labels";
    private static final String COUNTS = "physics.counts";
    private static final String CENTER_OF_MASS = "physics.center_of_mass";
    /** UE keeps a second set of the mesh, body, constraint and centre of mass modes for while it simulates */
    private static final String SIMULATING = ".simulating";
    private static final String SYMMETRY = "physics.symmetry";
    private static final String CONTACTS = "physics.simulating.contacts";
    private static final String VELOCITIES = "physics.simulating.velocities";
    private static final String ANIMATION_TARGET = "physics.simulating.animation_target";

    private PhysicsViewOptions() {
    }

    public static Bodies bodies() {
        return bodies(false);
    }

    /** UE's Collision Rendering Mode, or its Simulation Collision Rendering Mode */
    public static Bodies bodies(boolean simulating) {
        return pick(Bodies.values(), EditorPrefs.number(BODIES + suffix(simulating), Bodies.SOLID.ordinal()));
    }

    public static void setBodies(Bodies mode) {
        setBodies(false, mode);
    }

    public static void setBodies(boolean simulating, Bodies mode) {
        EditorPrefs.setNumber(BODIES + suffix(simulating), mode.ordinal());
    }

    /** Ours: with something selected, only the bodies on its path drawn and clicked — every bone above it and below */
    /** Ours (doc 56 §17.14, 2e-3): what is changed on one side changed on the other in the same step — Blender's X mirror */
    public static boolean symmetry() {
        return EditorPrefs.flag(SYMMETRY, false);
    }

    public static void setSymmetry(boolean on) {
        EditorPrefs.setFlag(SYMMETRY, on);
    }

    public static boolean selectionPathOnly() {
        return EditorPrefs.flag(SELECTION_PATH, true);
    }

    public static void setSelectionPathOnly(boolean on) {
        EditorPrefs.setFlag(SELECTION_PATH, on);
    }

    public static boolean meshShown() {
        return meshShown(false);
    }

    public static boolean meshShown(boolean simulating) {
        return EditorPrefs.flag(MESH + suffix(simulating), true);
    }

    public static void setMeshShown(boolean shown) {
        setMeshShown(false, shown);
    }

    public static void setMeshShown(boolean simulating, boolean shown) {
        EditorPrefs.setFlag(MESH + suffix(simulating), shown);
    }

    /** Ours, while simulating: where each body touches something, red where it is inside */
    public static boolean contacts() {
        return EditorPrefs.flag(CONTACTS, false);
    }

    public static void setContacts(boolean on) {
        EditorPrefs.setFlag(CONTACTS, on);
    }

    /** Ours, while simulating: how fast each simulated body moves, an arrow from its centre of mass */
    public static boolean velocities() {
        return EditorPrefs.flag(VELOCITIES, false);
    }

    public static void setVelocities(boolean on) {
        EditorPrefs.setFlag(VELOCITIES, on);
    }

    /** Ours, while simulating: the bodies where the animation has them, faint — what blending and pulls aim at */
    public static boolean animationTarget() {
        return EditorPrefs.flag(ANIMATION_TARGET, false);
    }

    public static void setAnimationTarget(boolean on) {
        EditorPrefs.setFlag(ANIMATION_TARGET, on);
    }

    private static String suffix(boolean simulating) {
        return simulating ? SIMULATING : "";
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
        return centerOfMass(false);
    }

    public static boolean centerOfMass(boolean simulating) {
        return EditorPrefs.flag(CENTER_OF_MASS + suffix(simulating), false);
    }

    public static void setCenterOfMass(boolean on) {
        setCenterOfMass(false, on);
    }

    public static void setCenterOfMass(boolean simulating, boolean on) {
        EditorPrefs.setFlag(CENTER_OF_MASS + suffix(simulating), on);
    }

    /** The asset's counts in the viewport's corner (UE's) */
    public static boolean counts() {
        return EditorPrefs.flag(COUNTS, true);
    }

    public static void setCounts(boolean on) {
        EditorPrefs.setFlag(COUNTS, on);
    }

    /** UE's edit-mode default: every joint with its limits */
    public static Constraints constraints() {
        return constraints(false);
    }

    /** While simulating UE's default is none: the joints are in the way of watching the bodies move */
    public static Constraints constraints(boolean simulating) {
        Constraints fallback = simulating ? Constraints.HIDDEN : Constraints.LIMITS;
        return pick(Constraints.values(), EditorPrefs.number(CONSTRAINTS + suffix(simulating), fallback.ordinal()));
    }

    public static void setConstraints(Constraints mode) {
        setConstraints(false, mode);
    }

    public static void setConstraints(boolean simulating, Constraints mode) {
        EditorPrefs.setNumber(CONSTRAINTS + suffix(simulating), mode.ordinal());
    }

    public static boolean constraintsSelectedOnly() {
        return EditorPrefs.flag(CONSTRAINTS_SELECTED_ONLY, false);
    }

    public static void setConstraintsSelectedOnly(boolean on) {
        EditorPrefs.setFlag(CONSTRAINTS_SELECTED_ONLY, on);
    }

    /** UE's Draw Constraints As Points: an unselected joint a dot at each of its frames */
    public static boolean constraintsAsPoints() {
        return EditorPrefs.flag(CONSTRAINTS_AS_POINTS, false);
    }

    public static void setConstraintsAsPoints(boolean on) {
        EditorPrefs.setFlag(CONSTRAINTS_AS_POINTS, on);
    }

    /** UE's Draw Violated Limits: a joint past a limit marks it */
    public static boolean violatedLimits() {
        return EditorPrefs.flag(VIOLATED_LIMITS, true);
    }

    public static void setViolatedLimits(boolean on) {
        EditorPrefs.setFlag(VIOLATED_LIMITS, on);
    }

    public static float constraintScale() {
        float stored = EditorPrefs.number(CONSTRAINT_SCALE, 1);
        return stored > 0 ? stored : 1;
    }

    public static void setConstraintScale(float scale) {
        EditorPrefs.setNumber(CONSTRAINT_SCALE, scale);
    }

    private static <E> E pick(E[] values, float stored) {
        int at = Math.round(stored);
        return values[at >= 0 && at < values.length ? at : 0];
    }
}
