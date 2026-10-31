package com.lowdragmc.entitystudio.core.physics;

import java.util.Objects;

/**
 * How one body is pulled toward the animation in one physical animation profile — UE's {@code FPhysicalAnimationData},
 * its strengths written as springs (doc 56 §17.2). A spring of no frequency or stiffness pulls nothing.
 */
public final class PhysicalAnimationSettings {

    /** Pull the orientation only, relative to the parent body (UE's local simulation); otherwise also the position, in the world */
    public boolean local = true;
    public final SpringSetting orientation = new SpringSetting();
    /** World mode only */
    public final SpringSetting position = new SpringSetting();
    /** N; 0 for no limit */
    public float maxLinearForce;
    /** N·m; 0 for no limit */
    public float maxAngularForce;

    public PhysicalAnimationSettings set(PhysicalAnimationSettings other) {
        local = other.local;
        orientation.set(other.orientation);
        position.set(other.position);
        maxLinearForce = other.maxLinearForce;
        maxAngularForce = other.maxAngularForce;
        return this;
    }

    public PhysicalAnimationSettings copy() {
        return new PhysicalAnimationSettings().set(this);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PhysicalAnimationSettings p && local == p.local && orientation.equals(p.orientation)
                && position.equals(p.position) && Float.compare(maxLinearForce, p.maxLinearForce) == 0
                && Float.compare(maxAngularForce, p.maxAngularForce) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(local, orientation, position, maxLinearForce, maxAngularForce);
    }
}
