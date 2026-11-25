package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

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

    @Configurable(name = "es.physics.body.physics_type", tips = "es.physics.body.physics_type.tips")
    public PhysicsType physicsType = PhysicsType.DEFAULT;
    /** UE's collision response: off, it collides with nothing */
    @Configurable(name = "es.physics.body.collision_enabled", tips = "es.physics.body.collision_enabled.tips")
    public boolean collisionEnabled = true;

    public final List<PhysicsShape> shapes = new ArrayList<>();

    @Configurable(name = "es.physics.body.consider_for_bounds", tips = "es.physics.body.consider_for_bounds.tips")
    public boolean considerForBounds = true;
    /** The {@code es_physical_material} its surface and density come from; null for the default */
    @Nullable
    public String physicalMaterial;

    /** Otherwise UE's (volume × density)^0.75 × {@link #massScale} */
    @Configurable(name = "es.physics.body.override_mass", tips = "es.physics.body.override_mass.tips")
    public boolean overrideMass;

    @Configurable(name = "es.physics.body.mass", tips = "es.physics.body.mass.tips")
    @ConfigNumber(
            range = {0.001, 100000},
            wheel = 0.5)
    public float massKg = 100;

    @Configurable(name = "es.physics.body.mass_scale", tips = "es.physics.body.mass_scale.tips")
    @ConfigNumber(
            range = {0.001, 100},
            wheel = 0.05)
    public float massScale = 1;
    /** Bone space, blocks */
    @Configurable(name = "es.physics.body.com_nudge", tips = "es.physics.body.com_nudge.tips")
    @ConfigNumber(
            range = {-16, 16},
            wheel = 0.01)
    public final Vector3f centerOfMassNudge = new Vector3f();

    @Configurable(name = "es.physics.body.inertia_scale", tips = "es.physics.body.inertia_scale.tips")
    @ConfigNumber(
            range = {0.001, 100},
            wheel = 0.05)
    public final Vector3f inertiaScale = new Vector3f(1, 1, 1);
    /** UE's: a small or thin body, or one jointed outside its shapes, made harder to turn while it simulates */
    @Configurable(name = "es.physics.body.inertia_conditioning", tips = "es.physics.body.inertia_conditioning.tips")
    public boolean inertiaConditioning = true;

    @Configurable(name = "es.physics.body.linear_damping", tips = "es.physics.body.linear_damping.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    public float linearDamping = 0.01f;

    @Configurable(name = "es.physics.body.angular_damping", tips = "es.physics.body.angular_damping.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    public float angularDamping;

    @Configurable(name = "es.physics.body.enable_gravity", tips = "es.physics.body.enable_gravity.tips")
    public boolean enableGravity = true;
    /** Beyond UE: a fraction of gravity */
    @Configurable(name = "es.physics.body.gravity_scale", tips = "es.physics.body.gravity_scale.tips")
    @ConfigNumber(
            range = {-10, 10},
            wheel = 0.05)
    public float gravityScale = 1;
    /**
     * Beyond UE (VRChat PhysBones): 0 to 1, how much gravity fades near the animated pose — a styled fringe keeps its shape
     * ({@code PhysicsAssetInstance.fadeGravity})
     */
    @Configurable(name = "es.physics.body.gravity_falloff", tips = "es.physics.body.gravity_falloff.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float gravityFalloff;
    /** Swept so it does not pass through thin things when fast */
    @Configurable(name = "es.physics.body.use_ccd", tips = "es.physics.body.use_ccd.tips")
    public boolean useCcd;

    /** Beyond UE (PhysBones): what of the world it hits */
    @Configurable(name = "es.physics.body.collide_blocks", tips = "es.physics.body.collide_blocks.tips")
    public boolean collideBlocks = true;

    @Configurable(name = "es.physics.body.collide_rigid_bodies", tips = "es.physics.body.collide_rigid_bodies.tips")
    public boolean collideRigidBodies = true;

    @Configurable(name = "es.physics.body.collide_entities", tips = "es.physics.body.collide_entities.tips")
    public boolean collideEntities = true;

    @Configurable(name = "es.physics.body.sleep_family", tips = "es.physics.body.sleep_family.tips")
    public SleepFamily sleepFamily = SleepFamily.NORMAL;

    @Configurable(
            name = "es.physics.body.sleep_threshold_multiplier",
            tips = "es.physics.body.sleep_threshold_multiplier.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.1)
    public float sleepThresholdMultiplier = 1;
    /** Ignores scale in the animation (breathing) */
    @Configurable(
            name = "es.physics.body.skip_scale_from_animation",
            tips = "es.physics.body.skip_scale_from_animation.tips")
    public boolean skipScaleFromAnimation;

    /** By physical animation profile; a body in none is not pulled */
    public final Map<String, PhysicalAnimationSettings> physicalAnimation = new LinkedHashMap<>();

    public final Provenance provenance = new Provenance();

    public PhysicsBody() {}

    public PhysicsBody(String bone) {
        this.bone = bone;
    }

    /**
     * Whether a rigid body, a ragdoll or physical animation has anything to simulate here: a body made only of shapes
     * cloth collides with ({@link PhysicsShape#clothOnly}) is left out of them, as a body with no shapes is.
     */
    public boolean hasRigidShapes() {
        for (PhysicsShape shape : shapes) {
            if (!shape.clothOnly()) {
                return true;
            }
        }
        return false;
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
        return ueMass(massVolume() * scale * scale * scale, density, raiseMassToPower, massScale);
    }

    /** UE's mass of {@code volume} cubic blocks at {@code density} g/cm³ — a rigid body component's too. */
    public static float ueMass(double volume, float density, float raiseMassToPower, float massScale) {
        double kilograms = volume * 1.0e6 * Math.max(density, 9.0e-5) * 0.001;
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
        inertiaConditioning = o.inertiaConditioning;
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
        return x instanceof PhysicsBody o
                && bone.equals(o.bone)
                && physicsType == o.physicsType
                && collisionEnabled == o.collisionEnabled
                && shapes.equals(o.shapes)
                && considerForBounds == o.considerForBounds
                && Objects.equals(physicalMaterial, o.physicalMaterial)
                && overrideMass == o.overrideMass
                && Float.compare(massKg, o.massKg) == 0
                && Float.compare(massScale, o.massScale) == 0
                && centerOfMassNudge.equals(o.centerOfMassNudge)
                && inertiaScale.equals(o.inertiaScale)
                && inertiaConditioning == o.inertiaConditioning
                && Float.compare(linearDamping, o.linearDamping) == 0
                && Float.compare(angularDamping, o.angularDamping) == 0
                && enableGravity == o.enableGravity
                && Float.compare(gravityScale, o.gravityScale) == 0
                && Float.compare(gravityFalloff, o.gravityFalloff) == 0
                && useCcd == o.useCcd
                && collideBlocks == o.collideBlocks
                && collideRigidBodies == o.collideRigidBodies
                && collideEntities == o.collideEntities
                && sleepFamily == o.sleepFamily
                && Float.compare(sleepThresholdMultiplier, o.sleepThresholdMultiplier) == 0
                && skipScaleFromAnimation == o.skipScaleFromAnimation
                && physicalAnimation.equals(o.physicalAnimation)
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
