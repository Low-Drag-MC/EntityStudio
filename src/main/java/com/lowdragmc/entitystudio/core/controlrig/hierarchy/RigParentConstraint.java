package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * One parent of a null or a control, and how much it counts: now, and in the rig as authored (what a reset goes back
 * to).
 *
 * @implNote Unreal's {@code FRigElementParentConstraint}, without its per-solve cache: Unreal's own solver marks that
 *     cache stale before every use and says so ({@code ComputeParentConstraintIndices}).
 */
public final class RigParentConstraint {

    RigTransformElement parent;
    final RigElementWeight weight = new RigElementWeight();
    final RigElementWeight initialWeight = new RigElementWeight();
    /** What this parent is called where spaces are listed; empty for the parent's own name. */
    String displayLabel = "";

    RigParentConstraint(RigTransformElement parent) {
        this.parent = parent;
    }

    public RigTransformElement parent() {
        return parent;
    }

    /** The weight in force: the initial one for an initial transform, else the current one. */
    public RigElementWeight weight(boolean initial) {
        return initial ? initialWeight : weight;
    }

    public String displayLabel() {
        return displayLabel;
    }
}
