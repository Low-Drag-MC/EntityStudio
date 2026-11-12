package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;

/**
 * <b>A physical material</b> ({@code es_physical_material}) — the rigid-body part of UE's {@code UPhysicalMaterial}: a
 * surface and a density. UE's defaults and UE's ranges.
 */
public final class PhysicalMaterial implements IConfigurable {

    /** How two surfaces' numbers make the contact's — UE's {@code EFrictionCombineMode}: a pair takes the later of the two. */
    public enum CombineMode {
        AVERAGE,
        MIN,
        MULTIPLY,
        MAX
    }

    @Configurable(name = "es.physics.material.friction", tips = "es.physics.material.friction.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.05)
    public float friction = 0.7f;

    @Configurable(name = "es.physics.material.friction_combine", tips = "es.physics.material.combine.tips")
    public CombineMode frictionCombine = CombineMode.AVERAGE;

    @Configurable(name = "es.physics.material.restitution", tips = "es.physics.material.restitution.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float restitution = 0.3f;

    @Configurable(name = "es.physics.material.restitution_combine", tips = "es.physics.material.combine.tips")
    public CombineMode restitutionCombine = CombineMode.AVERAGE;
    /** g/cm³ (water 1), as UE */
    @Configurable(name = "es.physics.material.density", tips = "es.physics.material.density.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.1)
    public float density = 1;
    /** UE's: mass is (volume × density) to this power, so big bodies are not as heavy as their size says */
    @Configurable(
            name = "es.physics.material.raise_mass_to_power",
            tips = "es.physics.material.raise_mass_to_power.tips")
    @ConfigNumber(
            range = {0.1, 1},
            wheel = 0.05)
    public float raiseMassToPower = 0.75f;
    /** Blocks per second below which a body may fall asleep (UE 1 cm/s) */
    @Configurable(
            name = "es.physics.material.sleep_linear_velocity",
            tips = "es.physics.material.sleep_linear_velocity.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.01)
    public float sleepLinearVelocity = 0.01f;

    public PhysicalMaterial set(PhysicalMaterial o) {
        friction = o.friction;
        frictionCombine = o.frictionCombine;
        restitution = o.restitution;
        restitutionCombine = o.restitutionCombine;
        density = o.density;
        raiseMassToPower = o.raiseMassToPower;
        sleepLinearVelocity = o.sleepLinearVelocity;
        return this;
    }

    public PhysicalMaterial copy() {
        return new PhysicalMaterial().set(this);
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof PhysicalMaterial o
                && Float.compare(friction, o.friction) == 0
                && frictionCombine == o.frictionCombine
                && Float.compare(restitution, o.restitution) == 0
                && restitutionCombine == o.restitutionCombine
                && Float.compare(density, o.density) == 0
                && Float.compare(raiseMassToPower, o.raiseMassToPower) == 0
                && Float.compare(sleepLinearVelocity, o.sleepLinearVelocity) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                friction,
                frictionCombine,
                restitution,
                restitutionCombine,
                density,
                raiseMassToPower,
                sleepLinearVelocity);
    }
}
