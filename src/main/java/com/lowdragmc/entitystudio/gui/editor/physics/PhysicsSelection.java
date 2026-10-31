package com.lowdragmc.entitystudio.gui.editor.physics;

/**
 * One selected thing in the physics asset editor — UE's selection kinds. By name and index rather than by object: an undo
 * replaces every object in the asset, and a selection that survives it has to be one that can be looked up again.
 */
public sealed interface PhysicsSelection {

    /** A bone, with or without a body — what bodies are added to */
    record Bone(String bone) implements PhysicsSelection {
    }

    /** The body on a bone */
    record Body(String bone) implements PhysicsSelection {
    }

    /** One shape of the body on a bone, by its place in the body's list */
    record Shape(String bone, int index) implements PhysicsSelection {
    }

    /** A constraint, by its joint name (UE's {@code JointName}: the child bone's, or {@code UserConstraint_N}) */
    record Constraint(String name) implements PhysicsSelection {
    }
}
