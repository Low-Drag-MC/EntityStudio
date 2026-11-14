package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;

/**
 * How one body is pulled toward the animation in one physical animation profile, its strengths written as springs. A
 * spring of no frequency (in Physical mode, no stiffness and no damping) pulls nothing.
 *
 * @implNote Unreal's {@code FPhysicalAnimationData}, with springs in place of its strength numbers.
 */
@ScriptStruct
@ScriptClass(category = "es_physics", threadSafe = true)
public final class PhysicalAnimationSettings {

    /**
     * Pulls the orientation only, relative to the body above it; off, the position too, in the world.
     *
     * @implNote Unreal's local simulation.
     */
    @Configurable(name = "es.physics.animation.local", tips = "es.physics.animation.local.tips")
    @ScriptProperty(name = "isLocalSimulation", readOnly = true)
    public boolean local = true;
    /**
     * How hard it turns toward the animation, as a spring and damper.
     *
     * @implNote Unreal's orientation and angular velocity strengths.
     */
    @ScriptProperty(readOnly = true)
    public final SpringSetting orientation = new SpringSetting();
    /**
     * How hard it moves toward the animation, in the world only, as a spring and damper.
     *
     * @implNote Unreal's position and velocity strengths.
     */
    @ScriptProperty(readOnly = true)
    public final SpringSetting position = new SpringSetting();
    /** The most force the position pull uses, N; 0 for no limit. */
    @Configurable(name = "es.physics.animation.max_linear_force", tips = "es.physics.animation.max_linear_force.tips")
    @ConfigNumber(
            range = {0, 10000000},
            wheel = 1)
    @ScriptProperty(readOnly = true)
    public float maxLinearForce;
    /** The most torque the orientation pull uses, N·m; 0 for no limit. */
    @Configurable(name = "es.physics.animation.max_angular_force", tips = "es.physics.animation.max_angular_force.tips")
    @ConfigNumber(
            range = {0, 10000000},
            wheel = 1)
    @ScriptProperty(readOnly = true)
    public float maxAngularForce;

    /**
     * How a body is pulled toward the animation, for a script to hand on — its strengths written as the asset writes
     * them: springs.
     *
     * @param isLocalSimulation pull the orientation only, relative to the body above it; off, the position too, in the
     *                          world
     * @param orientation       how hard it turns toward the animation
     * @param position          how hard it moves toward the animation, in the world only
     * @param maxLinearForce    the most force the position pull uses, N; 0 for no limit
     * @param maxAngularForce   the most torque the orientation pull uses, N·m; 0 for no limit
     * @return the settings
     * @implNote Unreal's Make of {@code FPhysicalAnimationData}.
     */
    @ScriptCallable(pure = true)
    public static PhysicalAnimationSettings makePhysicalAnimationSettings(
            boolean isLocalSimulation,
            SpringSetting orientation,
            SpringSetting position,
            float maxLinearForce,
            float maxAngularForce) {
        PhysicalAnimationSettings settings = new PhysicalAnimationSettings();
        settings.local = isLocalSimulation;
        if (orientation != null) {
            settings.orientation.set(orientation);
        }
        if (position != null) {
            settings.position.set(position);
        }
        settings.maxLinearForce = Math.max(0, maxLinearForce);
        settings.maxAngularForce = Math.max(0, maxAngularForce);
        return settings;
    }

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
        return o instanceof PhysicalAnimationSettings p
                && local == p.local
                && orientation.equals(p.orientation)
                && position.equals(p.position)
                && Float.compare(maxLinearForce, p.maxLinearForce) == 0
                && Float.compare(maxAngularForce, p.maxAngularForce) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(local, orientation, position, maxLinearForce, maxAngularForce);
    }
}
