package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;

/** UE's {@code FConstraintDrive}: toward the target position by the spring, the target velocity by its damper, or both. */
public final class DriveSettings {

    @Configurable(name = "es.physics.drive.position", tips = "es.physics.drive.position.tips")
    public boolean positionDrive;

    @Configurable(name = "es.physics.drive.velocity", tips = "es.physics.drive.velocity.tips")
    public boolean velocityDrive;

    public final SpringSetting spring = new SpringSetting(2, 1);
    /**
     * N, or N·m for an angle, along each axis; 0 for no limit (UE). With the spring in frequency mode, per unit of the moved
     * mass — an acceleration — as UE's acceleration mode has it.
     */
    @Configurable(name = "es.physics.drive.max_force", tips = "es.physics.drive.max_force.tips")
    @ConfigNumber(
            range = {0, 10000000},
            wheel = 1)
    public float maxForce;

    public boolean isOn() {
        return positionDrive || velocityDrive;
    }

    public DriveSettings set(DriveSettings other) {
        positionDrive = other.positionDrive;
        velocityDrive = other.velocityDrive;
        spring.set(other.spring);
        maxForce = other.maxForce;
        return this;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof DriveSettings d
                && positionDrive == d.positionDrive
                && velocityDrive == d.velocityDrive
                && spring.equals(d.spring)
                && Float.compare(maxForce, d.maxForce) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(positionDrive, velocityDrive, spring, maxForce);
    }
}
