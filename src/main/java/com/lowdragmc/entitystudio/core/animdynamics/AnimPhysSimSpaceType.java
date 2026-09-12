package com.lowdragmc.entitystudio.core.animdynamics;

/**
 * The space a chain is simulated in — Unreal's {@code AnimPhysSimSpaceType}, and the same five.
 *
 * <p>What the choice decides is <b>whose motion the chain feels for free</b>. A body nailed to the
 * animation is dragged wherever the animation takes its bone; everything <i>outside</i> the chosen
 * space — the entity walking, the rig turning — has to be injected as a pseudo-force, and only by
 * the amounts {@code ComponentLinearAccScale} and {@code SimSpaceAngularAlpha} allow.
 */
public enum AnimPhysSimSpaceType {
    /** The rig's own space — the default. The entity's travel is injected, the animation's is felt. */
    Component,
    /** The prefab's space — the same as Component unless the rig sits offset inside the prefab. */
    Actor,
    /**
     * The level's space. Nothing is injected: the chain sits still in the world and only its nailed
     * root drags it along, so a lantern hanging off a cart swings exactly as a lantern would.
     * ⚠️ A teleport is then a chain dragged across the map until the reset distance catches it —
     * Unreal's tooltip says "not recommended", and it means it.
     */
    World,
    /** The root joint's space: the chain rides with the root and feels only what is injected. */
    RootRelative,
    /**
     * A named bone's space ({@code RelativeSpaceBone}): the chain rides with that bone — hair on a
     * head that snaps round in the animation stays on the head, instead of being flung by every
     * turn — and feels the bone's motion only by {@code SimSpaceAngularAlpha}.
     */
    BoneRelative
}
