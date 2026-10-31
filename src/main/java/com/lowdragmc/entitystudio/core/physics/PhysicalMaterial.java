package com.lowdragmc.entitystudio.core.physics;

import java.util.Objects;

/**
 * <b>A physical material</b> ({@code es_physical_material}) — the rigid-body part of UE's {@code UPhysicalMaterial}: a
 * surface and a density. UE's defaults.
 */
public final class PhysicalMaterial {

    /** How two surfaces' numbers make the contact's — UE's {@code EFrictionCombineMode}: a pair takes the later of the two. */
    public enum CombineMode {
        AVERAGE,
        MIN,
        MULTIPLY,
        MAX
    }

    public float friction = 0.7f;
    public CombineMode frictionCombine = CombineMode.AVERAGE;
    public float restitution = 0.3f;
    public CombineMode restitutionCombine = CombineMode.AVERAGE;
    /** g/cm³ (water 1), as UE */
    public float density = 1;
    /** UE's: mass is (volume × density) to this power, so big bodies are not as heavy as their size says */
    public float raiseMassToPower = 0.75f;
    /** Blocks per second below which a body may fall asleep (UE 1 cm/s) */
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
        return x instanceof PhysicalMaterial o && Float.compare(friction, o.friction) == 0
                && frictionCombine == o.frictionCombine && Float.compare(restitution, o.restitution) == 0
                && restitutionCombine == o.restitutionCombine && Float.compare(density, o.density) == 0
                && Float.compare(raiseMassToPower, o.raiseMassToPower) == 0
                && Float.compare(sleepLinearVelocity, o.sleepLinearVelocity) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(friction, frictionCombine, restitution, restitutionCombine, density, raiseMassToPower,
                sleepLinearVelocity);
    }
}
