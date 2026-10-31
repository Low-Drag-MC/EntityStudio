package com.lowdragmc.entitystudio.core.physics;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One rigid body on one bone — UE's {@code USkeletalBodySetup} with its {@code DefaultInstance}. Where it is comes from the
 * bone; its shapes are in the bone's space. UE's defaults, in kg and blocks.
 */
public final class PhysicsBody {

    /** UE's {@code ESleepFamily}: how readily it falls asleep. */
    public enum SleepFamily {
        NORMAL,
        /** Sleeps at a twentieth of the speed: pendulums and slow swings keep going */
        SENSITIVE,
        /** {@link #sleepThresholdMultiplier} times */
        CUSTOM
    }

    public String bone = "";
    public PhysicsType physicsType = PhysicsType.DEFAULT;
    /** UE's collision response: off, it collides with nothing */
    public boolean collisionEnabled = true;
    public final List<PhysicsShape> shapes = new ArrayList<>();
    public boolean considerForBounds = true;
    /** The {@code es_physical_material} its surface and density come from; null for the default */
    @Nullable
    public String physicalMaterial;

    /** Otherwise UE's (volume × density)^0.75 × {@link #massScale} */
    public boolean overrideMass;
    public float massKg = 100;
    public float massScale = 1;
    /** Bone space, blocks */
    public final Vector3f centerOfMassNudge = new Vector3f();
    public final Vector3f inertiaScale = new Vector3f(1, 1, 1);

    public float linearDamping = 0.01f;
    public float angularDamping;
    public boolean enableGravity = true;
    /** Beyond UE: a fraction of gravity */
    public float gravityScale = 1;
    /** Beyond UE (VRChat PhysBones): 0 to 1, how much gravity fades near the animated pose — a styled fringe keeps its shape */
    public float gravityFalloff;
    /** Swept so it does not pass through thin things when fast */
    public boolean useCcd;

    /** Beyond UE (PhysBones): what of the world it hits */
    public boolean collideBlocks = true;
    public boolean collideRigidBodies = true;
    public boolean collideEntities = true;

    public SleepFamily sleepFamily = SleepFamily.NORMAL;
    public float sleepThresholdMultiplier = 1;
    /** Ignores scale in the animation (breathing) */
    public boolean skipScaleFromAnimation;

    /** By physical animation profile; a body in none is not pulled */
    public final Map<String, PhysicalAnimationSettings> physicalAnimation = new LinkedHashMap<>();
    public final Provenance provenance = new Provenance();

    public PhysicsBody() {
    }

    public PhysicsBody(String bone) {
        this.bone = bone;
    }

    /** Cubic blocks of the shapes that count toward its mass. */
    public float massVolume() {
        float volume = 0;
        for (PhysicsShape shape : shapes) {
            if (shape.contributeToMass) {
                volume += shape.volume();
            }
        }
        return volume;
    }

    public float mass(float density, float raiseMassToPower) {
        return mass(density, raiseMassToPower, 1);
    }

    /**
     * UE's mass ({@code BodyUtils::ApplyMassPropertiesModifiers}), our units: density in g/cm³, volume in cubic blocks (a
     * block is a metre), so the same body weighs what it would in UE. The shapes at a bone's {@code scale} weigh first and
     * the power is taken of that (UE scales the shapes before it weighs them).
     */
    public float mass(float density, float raiseMassToPower, float scale) {
        if (overrideMass) {
            return Math.max(massKg, 0.001f);
        }
        double kilograms = massVolume() * scale * scale * scale * 1.0e6 * Math.max(density, 9.0e-5) * 0.001;
        double power = Math.min(Math.max(raiseMassToPower, 1.0e-4), 1);
        return (float) Math.max(0.001, Math.pow(kilograms, power) * massScale);
    }

    public PhysicsBody set(PhysicsBody o) {
        bone = o.bone;
        physicsType = o.physicsType;
        collisionEnabled = o.collisionEnabled;
        shapes.clear();
        for (PhysicsShape shape : o.shapes) {
            shapes.add(shape.copy());
        }
        considerForBounds = o.considerForBounds;
        physicalMaterial = o.physicalMaterial;
        overrideMass = o.overrideMass;
        massKg = o.massKg;
        massScale = o.massScale;
        centerOfMassNudge.set(o.centerOfMassNudge);
        inertiaScale.set(o.inertiaScale);
        linearDamping = o.linearDamping;
        angularDamping = o.angularDamping;
        enableGravity = o.enableGravity;
        gravityScale = o.gravityScale;
        gravityFalloff = o.gravityFalloff;
        useCcd = o.useCcd;
        collideBlocks = o.collideBlocks;
        collideRigidBodies = o.collideRigidBodies;
        collideEntities = o.collideEntities;
        sleepFamily = o.sleepFamily;
        sleepThresholdMultiplier = o.sleepThresholdMultiplier;
        skipScaleFromAnimation = o.skipScaleFromAnimation;
        physicalAnimation.clear();
        o.physicalAnimation.forEach((profile, settings) -> physicalAnimation.put(profile, settings.copy()));
        provenance.set(o.provenance);
        return this;
    }

    public PhysicsBody copy() {
        return new PhysicsBody().set(this);
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof PhysicsBody o && bone.equals(o.bone) && physicsType == o.physicsType
                && collisionEnabled == o.collisionEnabled && shapes.equals(o.shapes)
                && considerForBounds == o.considerForBounds && Objects.equals(physicalMaterial, o.physicalMaterial)
                && overrideMass == o.overrideMass && Float.compare(massKg, o.massKg) == 0
                && Float.compare(massScale, o.massScale) == 0 && centerOfMassNudge.equals(o.centerOfMassNudge)
                && inertiaScale.equals(o.inertiaScale) && Float.compare(linearDamping, o.linearDamping) == 0
                && Float.compare(angularDamping, o.angularDamping) == 0 && enableGravity == o.enableGravity
                && Float.compare(gravityScale, o.gravityScale) == 0 && Float.compare(gravityFalloff, o.gravityFalloff) == 0
                && useCcd == o.useCcd && collideBlocks == o.collideBlocks && collideRigidBodies == o.collideRigidBodies
                && collideEntities == o.collideEntities && sleepFamily == o.sleepFamily
                && Float.compare(sleepThresholdMultiplier, o.sleepThresholdMultiplier) == 0
                && skipScaleFromAnimation == o.skipScaleFromAnimation && physicalAnimation.equals(o.physicalAnimation)
                && provenance.equals(o.provenance);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bone, physicsType, shapes);
    }

    @Override
    public String toString() {
        return "PhysicsBody[" + bone + ", " + shapes + "]";
    }
}
