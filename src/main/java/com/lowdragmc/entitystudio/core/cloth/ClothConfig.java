package com.lowdragmc.entitystudio.core.cloth;

import java.util.Objects;
import org.joml.Vector3f;

/**
 * Every live parameter of UE's skeletal-mesh cloth (the legacy {@code FPBDEvolution} path, design doc 72 §4.4): its
 * {@code UChaosClothConfig} plus the {@code UChaosClothSharedSimConfig} solver counts. UE's defaults throughout, in
 * blocks (UE's centimetres / 100), seconds and kilograms; a block is a metre, so densities and air need no conversion.
 *
 * <p>Left out on purpose: UE's dead fields ({@code bUseXPBDConstraints}, {@code ShapeTargetStiffness},
 * {@code VolumeStiffness}, {@code bUseLocalSpaceSimulation}) and the deprecated point-based wind model.
 *
 * <p>Two kinds of field. Those a {@link ClothBuild} bakes — {@link #maxDistance} (which particles are pinned, which
 * anchor the tethers), {@link #useGeodesicTethers}, {@link #flatnessRatio}, {@link #useBendingElements} and the self
 * collision's three switches and its spheres' size and spacing — take a rebuild to change, as UE's
 * {@code ClothConfigUpdated} recreates the cloth. Everything else is read each frame.
 */
public final class ClothConfig {

    public enum MassMode {
        /** {@link #uniformMass} on every particle */
        UNIFORM,
        /** {@link #totalMass} spread by area */
        TOTAL,
        /** {@link #density} kg per square block, by area */
        DENSITY
    }

    /** UE's {@code EChaosSoftsSimulationSpace}: the axes the velocity scales and clamps are measured along. */
    public enum VelocityScaleSpace {
        WORLD,
        COMPONENT,
        REFERENCE_BONE
    }

    /** UE's {@code EFictitiousForcesModel}: which rotation of the reference bone the centrifugal force comes from. */
    public enum FictitiousForces {
        NONE,
        /** The part of the turn carried rigidly, which the velocity scale kept the cloth from feeling */
        LEGACY,
        /** The part the cloth felt, the velocity scale's share */
        APPLIED_SCALE,
        /** The whole turn */
        FULL_SCALE
    }

    // ---- mass ----
    public MassMode massMode = MassMode.DENSITY;
    public float uniformMass = 0.00015f;
    public float totalMass = 0.5f;
    /** kg per square block: UE's kg/m², which needs no conversion */
    public float density = 0.35f;

    public float minPerParticleMass = 0.0001f;

    // ---- material ----
    public final ClothWeightedValue edgeStiffness = new ClothWeightedValue(1, 1);
    public final ClothWeightedValue bendingStiffness = new ClothWeightedValue(1, 1);
    /** Dihedral bending elements instead of springs across each shared edge */
    public boolean useBendingElements;
    /** Bending elements only: how far folded, relative to rest, counts as buckled */
    public float bucklingRatio;

    public final ClothWeightedValue bucklingStiffness = new ClothWeightedValue(1, 1);
    /** Bending elements only: 0 keeps the rest shape's folds, 1 rests flat */
    public final ClothWeightedValue flatnessRatio = new ClothWeightedValue(0, 1);

    public final ClothWeightedValue areaStiffness = new ClothWeightedValue(1, 1);

    // ---- long range attachment ----
    public final ClothWeightedValue tetherStiffness = new ClothWeightedValue(1, 1);
    /** 0.01..10: how far past its rest length a tether lets go */
    public final ClothWeightedValue tetherScale = new ClothWeightedValue(1, 1);
    /** Along the cloth's surface rather than straight through the air */
    public boolean useGeodesicTethers = true;

    // ---- collision ----
    /** Blocks (UE's 1 cm) */
    public float collisionThickness = 0.01f;

    public float friction = 0.8f;
    public boolean useCcd;

    // ---- self collision: one of UE's two kinds, triangles first (ChaosClothConstraints.cpp:511-556) ----
    /** UE's {@code bUseSelfCollisions}: every free point kept off the cloth's own triangles */
    public boolean useSelfCollisions;
    /** Blocks (UE's 2 cm), each side's: a point and a triangle are kept twice this apart */
    public float selfCollisionThickness = 0.02f;
    /** 0..1 (UE clamps it so) */
    public float selfCollisionFriction;
    /**
     * UE's {@code bUseSelfIntersections}, only with {@link #useSelfCollisions}: where the cloth has already passed
     * through itself, the springs of the part that went through are turned round to pull it back, and the crossing is
     * shrunk a little each substep
     */
    public boolean useSelfIntersections;
    /** UE's {@code bUseSelfCollisionSpheres}: spheres on a thinned set of the free points; only without the above */
    public boolean useSelfCollisionSpheres;
    /** Blocks (UE's 0.5 cm) */
    public float selfCollisionSphereRadius = 0.005f;
    /** 0..1 (UE clamps it so) */
    public float selfCollisionSphereStiffness = 1;
    /** At least 1: the points given a sphere are this many diameters apart at rest, at least */
    public float selfCollisionSphereRadiusCullMultiplier = 1;

    // ---- distances (blocks, design doc 72 §4.5) ----
    /** Below 0.001 blocks (UE's 0.1 cm) a particle is pinned to the animation */
    public final ClothWeightedValue maxDistance = new ClothWeightedValue(0, 1);

    public final ClothWeightedValue backstopDistance = new ClothWeightedValue(0, 1);
    public final ClothWeightedValue backstopRadius = new ClothWeightedValue(0, 1);
    /** The backstop distance already includes the radius (UE's old meaning) */
    public boolean useLegacyBackstop;

    // ---- damping ----
    /** The share of velocity removed per 60 Hz frame */
    public float damping = 0.01f;
    /** Damps the cloth's motion relative to its own centre of mass */
    public float localDamping;

    // ---- environment ----
    public final ClothWeightedValue drag = new ClothWeightedValue(0.035f, 1);
    public boolean enableOuterDrag;
    public final ClothWeightedValue outerDrag = new ClothWeightedValue(0.035f, 1);
    public final ClothWeightedValue lift = new ClothWeightedValue(0.035f, 1);
    public boolean enableOuterLift;
    public final ClothWeightedValue outerLift = new ClothWeightedValue(0.035f, 1);
    /** Pascals along the front face; negative pushes towards the back */
    public final ClothWeightedValue pressure = new ClothWeightedValue(0, 1);

    public boolean useGravityOverride;
    /** Scales the world's gravity (and a runtime override's), not {@link #gravity} */
    public float gravityScale = 1;
    /** Blocks per second squared, level axes */
    public final Vector3f gravity = new Vector3f(0, -9.80665f, 0);

    // ---- animation ----
    public final ClothWeightedValue animDriveStiffness = new ClothWeightedValue(0, 1);
    public final ClothWeightedValue animDriveDamping = new ClothWeightedValue(0, 1);

    public VelocityScaleSpace velocityScaleSpace = VelocityScaleSpace.REFERENCE_BONE;
    /** 0 carries the cloth rigidly with its reference bone, 1 leaves it all inertia */
    public final Vector3f linearVelocityScale = new Vector3f(0.75f);

    public boolean enableLinearVelocityClamping;
    /** Blocks per second */
    public final Vector3f maxLinearVelocity = new Vector3f(10);

    public boolean enableLinearAccelerationClamping;
    /** Blocks per second squared */
    public final Vector3f maxLinearAcceleration = new Vector3f(600);

    public float angularVelocityScale = 0.75f;
    public boolean enableAngularVelocityClamping;
    /** Radians per second */
    public float maxAngularVelocity = 200;

    public boolean enableAngularAccelerationClamping;
    public float maxAngularAcceleration = 12000;
    public FictitiousForces fictitiousForces = FictitiousForces.FULL_SCALE;
    /** 0..2 */
    public float fictitiousAngularScale = 1;

    // ---- solver (UChaosClothSharedSimConfig) ----
    /** Iterations per 60 Hz frame; the count follows the frame rate */
    public int iterationCount = 1;

    public int maxIterationCount = 10;
    public int subdivisionCount = 1;

    public ClothWeightedValue weighted(ClothTarget target) {
        return switch (target) {
            case MAX_DISTANCE -> maxDistance;
            case BACKSTOP_DISTANCE -> backstopDistance;
            case BACKSTOP_RADIUS -> backstopRadius;
            case ANIM_DRIVE_STIFFNESS -> animDriveStiffness;
            case ANIM_DRIVE_DAMPING -> animDriveDamping;
            case TETHER_STIFFNESS -> tetherStiffness;
            case TETHER_SCALE -> tetherScale;
            case DRAG -> drag;
            case LIFT -> lift;
            case EDGE_STIFFNESS -> edgeStiffness;
            case BENDING_STIFFNESS -> bendingStiffness;
            case AREA_STIFFNESS -> areaStiffness;
            case BUCKLING_STIFFNESS -> bucklingStiffness;
            case PRESSURE -> pressure;
            case FLATNESS_RATIO -> flatnessRatio;
            case OUTER_DRAG -> outerDrag;
            case OUTER_LIFT -> outerLift;
            case TETHER_ENDS -> null;
        };
    }

    public ClothConfig set(ClothConfig o) {
        massMode = o.massMode;
        uniformMass = o.uniformMass;
        totalMass = o.totalMass;
        density = o.density;
        minPerParticleMass = o.minPerParticleMass;
        useBendingElements = o.useBendingElements;
        bucklingRatio = o.bucklingRatio;
        useGeodesicTethers = o.useGeodesicTethers;
        collisionThickness = o.collisionThickness;
        friction = o.friction;
        useCcd = o.useCcd;
        useSelfCollisions = o.useSelfCollisions;
        selfCollisionThickness = o.selfCollisionThickness;
        selfCollisionFriction = o.selfCollisionFriction;
        useSelfIntersections = o.useSelfIntersections;
        useSelfCollisionSpheres = o.useSelfCollisionSpheres;
        selfCollisionSphereRadius = o.selfCollisionSphereRadius;
        selfCollisionSphereStiffness = o.selfCollisionSphereStiffness;
        selfCollisionSphereRadiusCullMultiplier = o.selfCollisionSphereRadiusCullMultiplier;
        useLegacyBackstop = o.useLegacyBackstop;
        damping = o.damping;
        localDamping = o.localDamping;
        enableOuterDrag = o.enableOuterDrag;
        enableOuterLift = o.enableOuterLift;
        useGravityOverride = o.useGravityOverride;
        gravityScale = o.gravityScale;
        gravity.set(o.gravity);
        velocityScaleSpace = o.velocityScaleSpace;
        linearVelocityScale.set(o.linearVelocityScale);
        enableLinearVelocityClamping = o.enableLinearVelocityClamping;
        maxLinearVelocity.set(o.maxLinearVelocity);
        enableLinearAccelerationClamping = o.enableLinearAccelerationClamping;
        maxLinearAcceleration.set(o.maxLinearAcceleration);
        angularVelocityScale = o.angularVelocityScale;
        enableAngularVelocityClamping = o.enableAngularVelocityClamping;
        maxAngularVelocity = o.maxAngularVelocity;
        enableAngularAccelerationClamping = o.enableAngularAccelerationClamping;
        maxAngularAcceleration = o.maxAngularAcceleration;
        fictitiousForces = o.fictitiousForces;
        fictitiousAngularScale = o.fictitiousAngularScale;
        iterationCount = o.iterationCount;
        maxIterationCount = o.maxIterationCount;
        subdivisionCount = o.subdivisionCount;
        for (ClothTarget target : ClothTarget.values()) {
            ClothWeightedValue mine = weighted(target);
            if (mine != null) {
                mine.set(o.weighted(target));
            }
        }
        return this;
    }

    public ClothConfig copy() {
        return new ClothConfig().set(this);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ClothConfig c)) {
            return false;
        }
        for (ClothTarget target : ClothTarget.values()) {
            if (!Objects.equals(weighted(target), c.weighted(target))) {
                return false;
            }
        }
        return massMode == c.massMode
                && uniformMass == c.uniformMass
                && totalMass == c.totalMass
                && density == c.density
                && minPerParticleMass == c.minPerParticleMass
                && useBendingElements == c.useBendingElements
                && bucklingRatio == c.bucklingRatio
                && useGeodesicTethers == c.useGeodesicTethers
                && collisionThickness == c.collisionThickness
                && friction == c.friction
                && useCcd == c.useCcd
                && useSelfCollisions == c.useSelfCollisions
                && selfCollisionThickness == c.selfCollisionThickness
                && selfCollisionFriction == c.selfCollisionFriction
                && useSelfIntersections == c.useSelfIntersections
                && useSelfCollisionSpheres == c.useSelfCollisionSpheres
                && selfCollisionSphereRadius == c.selfCollisionSphereRadius
                && selfCollisionSphereStiffness == c.selfCollisionSphereStiffness
                && selfCollisionSphereRadiusCullMultiplier == c.selfCollisionSphereRadiusCullMultiplier
                && useLegacyBackstop == c.useLegacyBackstop
                && damping == c.damping
                && localDamping == c.localDamping
                && enableOuterDrag == c.enableOuterDrag
                && enableOuterLift == c.enableOuterLift
                && useGravityOverride == c.useGravityOverride
                && gravityScale == c.gravityScale
                && gravity.equals(c.gravity)
                && velocityScaleSpace == c.velocityScaleSpace
                && linearVelocityScale.equals(c.linearVelocityScale)
                && enableLinearVelocityClamping == c.enableLinearVelocityClamping
                && maxLinearVelocity.equals(c.maxLinearVelocity)
                && enableLinearAccelerationClamping == c.enableLinearAccelerationClamping
                && maxLinearAcceleration.equals(c.maxLinearAcceleration)
                && angularVelocityScale == c.angularVelocityScale
                && enableAngularVelocityClamping == c.enableAngularVelocityClamping
                && maxAngularVelocity == c.maxAngularVelocity
                && enableAngularAccelerationClamping == c.enableAngularAccelerationClamping
                && maxAngularAcceleration == c.maxAngularAcceleration
                && fictitiousForces == c.fictitiousForces
                && fictitiousAngularScale == c.fictitiousAngularScale
                && iterationCount == c.iterationCount
                && maxIterationCount == c.maxIterationCount
                && subdivisionCount == c.subdivisionCount;
    }

    @Override
    public int hashCode() {
        return Objects.hash(massMode, density, damping, edgeStiffness, maxDistance, iterationCount);
    }
}
