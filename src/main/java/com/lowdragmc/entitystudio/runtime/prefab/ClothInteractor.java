package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Changes a renderer's cloth while it runs — the cloth's own interactor ({@code UChaosClothingInteractor}), the
 * simulation's ({@code UClothingSimulationInteractor}) and the cloth properties of the component it is on
 * ({@code USkeletalMeshComponent}), in one place, as a renderer runs one cloth. What is set here lasts: it is handed to
 * the simulation on the next frame and again whenever the cloth is built anew (a changed mesh, another cloth, Recreate
 * Clothing Actors). Nothing set here, the cloth runs as its asset says. A number that is no number, or infinite, is
 * taken as 0.
 *
 * <p>Render thread or the tick, between frames, as the simulation's own requests are. What it reads back (Get Num
 * Cloths and the rest) is the last frame's, taken as the next one starts.
 *
 * <p>Scripts reach the cloth's and the simulation's settings through the renderer's Get Clothing Simulation
 * Interactor; what Unreal has on the component itself (blend weight, max distance scale, velocity scale, the teleport
 * thresholds, suspend, resume, teleport) is called on the renderer, as there.
 *
 * @implNote Unreal's two interactors are one here: a renderer runs one cloth, so the simulation's interactor and its
 *     one cloth's interactor ({@code GetClothingInteractor(Name)}) would be the same object twice.
 */
@ScriptClass(category = "es_cloth")
public final class ClothInteractor {

    private int changes;

    // ---- the component's ----
    private float blendWeight = 1;
    private float maxDistanceScale = 1;
    private float velocityScale = 1;
    private boolean suspended;
    private float teleportDistance = 3;
    private float teleportRotation;
    private boolean resetAfterTeleport = true;
    private boolean teleportRequested;
    private boolean resetRequested;
    private boolean teleportCancelled;
    private int recreations;
    private int physicsRefreshes;
    private int configRefreshes;

    // ---- the cloth's, each only once set ----
    private boolean animDriveSet;
    private float animDriveStiffnessLow, animDriveStiffnessHigh, animDriveDampingLow, animDriveDampingHigh;
    private boolean dampingSet;
    private float damping, localDamping;
    private boolean gravitySet;
    private float gravityScale;
    private boolean gravityOverride;
    private final Vector3f gravity = new Vector3f();
    private boolean solverGravitySet;
    private boolean solverGravityOn;
    private final Vector3f solverGravity = new Vector3f();
    private boolean collisionSet;
    private float thickness, friction;
    private boolean useCcd;
    private boolean selfThicknessSet;
    private float selfThickness;
    private boolean velocitySet;
    private final Vector3f linearVelocityScale = new Vector3f();
    private float angularVelocityScale, fictitiousAngularScale;
    private boolean airSet;
    private float dragLow, dragHigh, liftLow, liftHigh;
    private float airDensity = AIR_DENSITY;
    private final Vector3f wind = new Vector3f();
    private boolean outerAirSet;
    private float outerDragLow, outerDragHigh, outerLiftLow, outerLiftHigh;
    private boolean materialSet;
    private float edgeLow, edgeHigh, bendingLow, bendingHigh, areaLow, areaHigh;
    private boolean bucklingSet;
    private float bucklingRatio, bucklingLow, bucklingHigh;
    private boolean tethersSet;
    private float tetherStiffnessLow, tetherStiffnessHigh, tetherScaleLow, tetherScaleHigh;
    private boolean backstopSet;
    private boolean backstop;
    private boolean pressureSet;
    private float pressureLow, pressureHigh;
    private boolean clampsSet;
    private boolean clampLinearVelocity, clampLinearAcceleration, clampAngularVelocity, clampAngularAcceleration;
    private final Vector3f maxLinearVelocity = new Vector3f();
    private final Vector3f maxLinearAcceleration = new Vector3f();
    private float maxAngularVelocity, maxAngularAcceleration;
    private boolean iterationsSet;
    private int iterations;
    private boolean maxIterationsSet;
    private int maxIterations;
    private boolean substepsSet;
    private int substeps;

    // ---- read back from the last frame ----
    private int lastCloths, lastKinematic, lastDynamic, lastIterations, lastSubsteps;
    private float lastMillis;

    /** kg per cubic block: the air's, UE's 1.225 kg/m³ */
    private static final float AIR_DENSITY = 1.225f;

    ClothInteractor() {}

    // ---- the component's properties ----

    /** How far the drawn mesh goes from skinned to simulated: 0 all skinned, 1 all cloth (the default). */
    public void setBlendWeight(float weight) {
        blendWeight = finite(weight);
        changes++;
    }

    public float blendWeight() {
        return blendWeight;
    }

    /** Every painted max distance times this; 1 as painted. */
    public void setMaxDistanceScale(float scale) {
        maxDistanceScale = finite(scale);
        changes++;
    }

    public float maxDistanceScale() {
        return maxDistanceScale;
    }

    /** 0 to 1: how much of the body's movement the cloth feels at all; 0 moves it along with the body like a part of it. */
    public void setVelocityScale(float scale) {
        velocityScale = finite(scale);
        changes++;
    }

    public float velocityScale() {
        return velocityScale;
    }

    /** Stops simulating and carries the last shape along with the body until resumed. */
    public void suspend() {
        suspended = true;
        changes++;
    }

    /** Simulates again, from where the body is now, so the time away is not felt as one jerk. */
    public void resume() {
        suspended = false;
        changes++;
    }

    public boolean isSuspended() {
        return suspended;
    }

    /**
     * How far, in blocks, the bone the cloth hangs from may move in one frame before the cloth is carried over with it
     * instead of being thrown by the move; 0 or less never. 3 to start with (Unreal's 300 cm).
     */
    public void setTeleportDistanceThreshold(float threshold) {
        teleportDistance = finite(threshold);
        changes++;
    }

    public float teleportDistanceThreshold() {
        return teleportDistance;
    }

    /** How far, in degrees, the bone may turn in one frame before the cloth is carried over; 0 (the default) never. */
    public void setTeleportRotationThreshold(float threshold) {
        teleportRotation = finite(threshold);
        changes++;
    }

    public float teleportRotationThreshold() {
        return teleportRotation;
    }

    /** Whether a jump past the teleport thresholds also puts the cloth back to how it hangs at rest. On to start with. */
    public void setResetAfterTeleport(boolean reset) {
        resetAfterTeleport = reset;
        changes++;
    }

    public boolean resetAfterTeleport() {
        return resetAfterTeleport;
    }

    /** Next frame, carries the cloth over with the body as it hangs, without the movement throwing it. */
    public void teleport() {
        teleportRequested = true;
        changes++;
    }

    /** Next frame, puts the cloth back to how it hangs at rest, still. */
    public void teleportAndReset() {
        resetRequested = true;
        changes++;
    }

    /** Undoes a teleport or a reset asked for the next frame (Unreal's {@code ResetClothTeleportMode}). */
    public void resetTeleportMode() {
        teleportRequested = false;
        resetRequested = false;
        teleportCancelled = true;
        changes++;
    }

    /** What the next frame is asked to be, by this or by the simulation itself; {@code NONE} with neither. */
    public ClothSimulation.TeleportMode requestedTeleportMode(@Nullable ClothSimulation simulation) {
        if (resetRequested) {
            return ClothSimulation.TeleportMode.TELEPORT_AND_RESET;
        }
        if (teleportRequested) {
            return ClothSimulation.TeleportMode.TELEPORT;
        }
        return simulation == null || teleportCancelled
                ? ClothSimulation.TeleportMode.NONE
                : simulation.requestedTeleportMode();
    }

    /** Starts the cloth again on the next frame, from rest, on a simulation of its own (Recreate Clothing Actors). */
    public void recreate() {
        recreations++;
        changes++;
    }

    /** How many times the cloth was asked to start again: a cloth compares it to the last it saw. */
    int recreations() {
        return recreations;
    }

    // ---- the simulation's ----

    /**
     * Reads the shapes the cloth collides with again from its physics asset, on the next frame: for a physics asset
     * changed in place by code, as the cloth does by itself when the asset is reloaded or another one named.
     *
     * @implNote Unreal's {@code UClothingSimulationInteractor::PhysicsAssetUpdated}.
     */
    @ScriptCallable(name = "physicsAssetUpdated")
    public void physicsAssetUpdated() {
        physicsRefreshes++;
        changes++;
    }

    int physicsRefreshes() {
        return physicsRefreshes;
    }

    /**
     * Takes the cloth's settings again from its asset as it is now, on the next frame, without starting the cloth over;
     * what is set here stays on top. For a cloth asset changed in place by code. What decides which points are pinned
     * and how the cloth is built (its Max Distance, self collision's switches) takes Recreate Clothing Actors.
     *
     * @implNote Unreal's {@code UClothingSimulationInteractor::ClothConfigUpdated}.
     */
    @ScriptCallable(name = "clothConfigUpdated")
    public void clothConfigUpdated() {
        configRefreshes++;
        changes++;
    }

    int configRefreshes() {
        return configRefreshes;
    }

    /**
     * How hard the cloth is pulled toward where the animation puts it, as one number from 0 up, turned into a pull as
     * Set Anim Drive Linear turns one.
     *
     * @param stiffness 0 or more: 1 pulls it all the way each step
     * @implNote Unreal's {@code UClothingSimulationInteractor::SetAnimDriveSpringStiffness}, which calls
     *     {@code SetAnimDriveLinear} on every cloth.
     */
    @ScriptCallable(name = "setAnimDriveSpringStiffness")
    public void setAnimDriveSpringStiffness(float stiffness) {
        setAnimDriveLinear(stiffness);
    }

    /**
     * How many times the solver works the cloth's constraints each sixtieth of a second: more is stiffer and costs more.
     * Followed by the frame rate, and never more than the maximum.
     *
     * @param iterations 1 or more
     * @implNote Unreal's {@code SetNumIterations}.
     */
    @ScriptCallable(name = "setNumIterations")
    public void setNumIterations(@ScriptPin(defaultValue = "1") int iterations) {
        iterationsSet = true;
        this.iterations = iterations;
        changes++;
    }

    /**
     * The most times the solver works the cloth's constraints in one frame, however long the frame.
     *
     * @param maxIterations 1 or more
     * @implNote Unreal's {@code SetMaxNumIterations}.
     */
    @ScriptCallable(name = "setMaxNumIterations")
    public void setMaxNumIterations(@ScriptPin(defaultValue = "10") int maxIterations) {
        maxIterationsSet = true;
        this.maxIterations = maxIterations;
        changes++;
    }

    /**
     * How many steps each frame is cut into: more keeps a fast cloth together and costs as much more.
     *
     * @param substeps 1 or more
     * @implNote Unreal's {@code SetNumSubsteps}.
     */
    @ScriptCallable(
            name = "setNumSubsteps",
            keywords = {"subdivisions"})
    public void setNumSubsteps(@ScriptPin(defaultValue = "1") int substeps) {
        substepsSet = true;
        this.substeps = substeps;
        changes++;
    }

    /**
     * How many cloths ran last frame: 1 while the renderer's cloth runs, else 0.
     *
     * @implNote Unreal's {@code GetNumCloths}.
     */
    @ScriptCallable(name = "getNumCloths", pure = true)
    public int numCloths() {
        return lastCloths;
    }

    /**
     * How many of the cloth's points the animation holds where it puts them, as last frame had them.
     *
     * @implNote Unreal's {@code GetNumKinematicParticles}.
     */
    @ScriptCallable(name = "getNumKinematicParticles", pure = true)
    public int numKinematicParticles() {
        return lastKinematic;
    }

    /**
     * How many of the cloth's points move by themselves, as last frame had them.
     *
     * @implNote Unreal's {@code GetNumDynamicParticles}.
     */
    @ScriptCallable(name = "getNumDynamicParticles", pure = true)
    public int numDynamicParticles() {
        return lastDynamic;
    }

    /**
     * How many times the solver worked the constraints last frame: it follows the frame rate, so it can differ from
     * the number set.
     *
     * @implNote Unreal's {@code GetNumIterations}.
     */
    @ScriptCallable(name = "getNumIterations", pure = true)
    public int numIterations() {
        return lastIterations;
    }

    /**
     * How many steps last frame was cut into.
     *
     * @implNote Unreal's {@code GetNumSubsteps}.
     */
    @ScriptCallable(name = "getNumSubsteps", pure = true)
    public int numSubsteps() {
        return lastSubsteps;
    }

    /**
     * How long the cloth took to simulate a frame, in milliseconds, averaged over the last frames so it reads steadily.
     *
     * @implNote Unreal's {@code GetSimulationTime}: the same running average, each frame moving it 3% of the way to
     *     that frame's time ({@code ChaosClothingSimulation.cpp:641-643}).
     */
    @ScriptCallable(name = "getSimulationTime", pure = true)
    public float simulationTime() {
        return lastMillis;
    }

    /** What the last frame read back: the cloth's counts and time, or nothing while it does not run. */
    void readBack(@Nullable ClothSimulation simulation, float millis) {
        if (simulation == null || simulation.framesSimulated() == 0) {
            lastCloths = lastKinematic = lastDynamic = lastIterations = lastSubsteps = 0;
            lastMillis = 0;
            return;
        }
        lastCloths = 1;
        lastKinematic = simulation.kinematicParticleCount();
        lastDynamic = simulation.dynamicParticleCount();
        lastIterations = simulation.lastIterations();
        lastSubsteps = simulation.lastSubsteps();
        lastMillis = millis;
    }

    // ---- the cloth's ----

    /**
     * How stiff the cloth's edges, its bending and its area are, each a Low and a High, the High where its layer is
     * painted full: 0 to 1 each, 1 the stiffest.
     *
     * @param edgeLow     0 to 1: the edges where nothing is painted
     * @param edgeHigh    0 to 1: where the Stretch Stiffness layer is painted full
     * @param bendingLow  0 to 1: the bending where nothing is painted
     * @param bendingHigh 0 to 1: where the Bend Stiffness layer is painted full
     * @param areaLow     0 to 1: the area where nothing is painted
     * @param areaHigh    0 to 1: where the Area Stiffness layer is painted full
     * @implNote Unreal's {@code UChaosClothingInteractor::SetMaterial}.
     */
    @ScriptCallable(
            name = "setMaterial",
            keywords = {"edge", "bending", "area", "stiffness"})
    public void setMaterial(
            @ScriptPin(defaultValue = "1") float edgeLow,
            @ScriptPin(defaultValue = "1") float edgeHigh,
            @ScriptPin(defaultValue = "1") float bendingLow,
            @ScriptPin(defaultValue = "1") float bendingHigh,
            @ScriptPin(defaultValue = "1") float areaLow,
            @ScriptPin(defaultValue = "1") float areaHigh) {
        materialSet = true;
        this.edgeLow = finite(edgeLow);
        this.edgeHigh = finite(edgeHigh);
        this.bendingLow = finite(bendingLow);
        this.bendingHigh = finite(bendingHigh);
        this.areaLow = finite(areaLow);
        this.areaHigh = finite(areaHigh);
        changes++;
    }

    /**
     * How stiff the cloth's edges, its bending and its area are, each as one number from 0 up where nothing is painted
     * — 1 the stiffest, and nothing changes past it — with the painted High at full stiffness.
     *
     * @param edgeStiffness    0 to 1: the edges
     * @param bendingStiffness 0 to 1: the bending
     * @param areaStiffness    0 to 1: the area
     * @implNote Unreal's {@code UChaosClothingInteractor::SetMaterialLinear}: each turned as Unreal turns its old linear
     *     stiffness, {@code clamp(ln(x) / ln(1000) + 1, 0, 1)}.
     */
    @ScriptCallable(
            name = "setMaterialLinear",
            keywords = {"edge", "bending", "area", "stiffness"})
    public void setMaterialLinear(
            @ScriptPin(defaultValue = "1") float edgeStiffness,
            @ScriptPin(defaultValue = "1") float bendingStiffness,
            @ScriptPin(defaultValue = "1") float areaStiffness) {
        setMaterial(
                ClothSimulation.fromLinearStiffness(edgeStiffness),
                1,
                ClothSimulation.fromLinearStiffness(bendingStiffness),
                1,
                ClothSimulation.fromLinearStiffness(areaStiffness),
                1);
    }

    /**
     * Where a cloth with bending elements stops resisting a fold, and how stiff it stays once folded past that.
     *
     * @param bucklingRatio  0 to 1: how far folded, from flat, before it gives
     * @param stiffnessLow   0 to 1: the stiffness once folded, where nothing is painted
     * @param stiffnessHigh  0 to 1: where the Buckling Stiffness layer is painted full
     * @implNote Unreal's {@code UChaosClothingInteractor::SetMaterialBuckling}. Its ratio is a pair of which only the
     *     first counts ({@code ChaosClothingSimulationInteractor.cpp:79-86}): one number here.
     */
    @ScriptCallable(
            name = "setMaterialBuckling",
            keywords = {"bending", "fold"})
    public void setMaterialBuckling(
            @ScriptPin(defaultValue = "0") float bucklingRatio,
            @ScriptPin(defaultValue = "1") float stiffnessLow,
            @ScriptPin(defaultValue = "1") float stiffnessHigh) {
        bucklingSet = true;
        this.bucklingRatio = finite(bucklingRatio);
        bucklingLow = finite(stiffnessLow);
        bucklingHigh = finite(stiffnessHigh);
        changes++;
    }

    /**
     * How the tethers hold the cloth to its pinned points: how stiff they are, and how far past its length at rest each
     * lets its point go, each a Low and a High.
     *
     * @param stiffnessLow  0 to 1: where nothing is painted
     * @param stiffnessHigh 0 to 1: where the Tether Stiffness layer is painted full
     * @param scaleLow      0.01 to 10: a point may go its length at rest times this, where nothing is painted
     * @param scaleHigh     0.01 to 10: where the Tether Length layer is painted full
     * @implNote Unreal's {@code UChaosClothingInteractor::SetLongRangeAttachment}.
     */
    @ScriptCallable(
            name = "setLongRangeAttachment",
            keywords = {"tether"})
    public void setLongRangeAttachment(
            @ScriptPin(defaultValue = "1") float stiffnessLow,
            @ScriptPin(defaultValue = "1") float stiffnessHigh,
            @ScriptPin(defaultValue = "1") float scaleLow,
            @ScriptPin(defaultValue = "1") float scaleHigh) {
        tethersSet = true;
        tetherStiffnessLow = finite(stiffnessLow);
        tetherStiffnessHigh = finite(stiffnessHigh);
        tetherScaleLow = finite(scaleLow);
        tetherScaleHigh = finite(scaleHigh);
        changes++;
    }

    /**
     * How the tethers hold the cloth to its pinned points, as one stiffness from 0 up where nothing is painted — turned
     * as Set Material Linear turns one — and one scale everywhere.
     *
     * @param stiffness 0 to 1
     * @param scale     0.01 to 10: a point may go its length at rest times this
     * @implNote Unreal's {@code UChaosClothingInteractor::SetLongRangeAttachmentLinear}.
     */
    @ScriptCallable(
            name = "setLongRangeAttachmentLinear",
            keywords = {"tether"})
    public void setLongRangeAttachmentLinear(
            @ScriptPin(defaultValue = "1") float stiffness, @ScriptPin(defaultValue = "1") float scale) {
        setLongRangeAttachment(ClothSimulation.fromLinearStiffness(stiffness), 1, scale, scale);
    }

    /**
     * Switches the backstop on or off: the spheres behind the cloth that keep it out of the body, as painted.
     *
     * @param enabled on to keep the cloth out of the body, off to let it through
     * @implNote Unreal's {@code UChaosClothingInteractor::SetBackstop}.
     */
    @ScriptCallable(name = "setBackstop")
    public void setBackstop(@ScriptPin(defaultValue = "true") boolean enabled) {
        backstopSet = true;
        backstop = enabled;
        changes++;
    }

    /**
     * How the cloth meets the body's shapes: how far from them it keeps (blocks), how it drags along them, and whether
     * fast points are swept so they cannot pass through.
     */
    public void setCollision(float thickness, float friction, boolean useCcd) {
        collisionSet = true;
        selfThicknessSet = false;
        this.thickness = finite(thickness);
        this.friction = finite(friction);
        this.useCcd = useCcd;
        changes++;
    }

    /**
     * How the cloth meets the body's shapes and itself: how far from them it keeps, how it drags along them, whether
     * fast points are swept so they cannot pass through, and how far apart it keeps its own layers.
     *
     * @param thickness     blocks kept from the body's shapes
     * @param friction      0 to 1, how much it drags along them
     * @param useCcd        whether a fast point is swept along its path, so it cannot pass through a shape
     * @param selfThickness blocks each side keeps from the other where the cloth meets itself
     * @implNote Unreal's {@code UChaosClothingInteractor::SetCollision} with its {@code SelfCollisionThickness} (1 cm,
     *     0.8, off, 2 cm).
     */
    @ScriptCallable(name = "setCollision")
    public void setCollision(
            @ScriptPin(defaultValue = "0.01") float thickness,
            @ScriptPin(defaultValue = "0.8") float friction,
            @ScriptPin(defaultValue = "false") boolean useCcd,
            @ScriptPin(defaultValue = "0.02") float selfThickness) {
        setCollision(thickness, friction, useCcd);
        selfThicknessSet = true;
        this.selfThickness = finite(selfThickness);
    }

    /**
     * How hard the cloth is pulled toward where the animation puts it, and how its motion away from there is damped:
     * each a Low and a High, the High where an Anim Drive layer is painted full.
     *
     * @param stiffnessLow  0 to 1: the pull where nothing is painted
     * @param stiffnessHigh 0 to 1: the pull where the layer is painted full
     * @param dampingLow    0 to 1: the damping where nothing is painted
     * @param dampingHigh   0 to 1: the damping where the layer is painted full
     * @implNote Unreal's {@code UChaosClothingInteractor::SetAnimDrive}.
     */
    @ScriptCallable(name = "setAnimDrive")
    public void setAnimDrive(
            @ScriptPin(defaultValue = "0") float stiffnessLow,
            @ScriptPin(defaultValue = "1") float stiffnessHigh,
            @ScriptPin(defaultValue = "0") float dampingLow,
            @ScriptPin(defaultValue = "1") float dampingHigh) {
        animDriveSet = true;
        animDriveStiffnessLow = finite(stiffnessLow);
        animDriveStiffnessHigh = finite(stiffnessHigh);
        animDriveDampingLow = finite(dampingLow);
        animDriveDampingHigh = finite(dampingHigh);
        changes++;
    }

    /**
     * How hard the cloth is pulled toward where the animation puts it where the Animation Pull layer is painted full, as one
     * number from 0 up — turned as Set Material Linear turns one — with no pull where nothing is painted and the damping
     * from none to full.
     *
     * @param stiffness 0 to 1
     * @implNote Unreal's {@code UChaosClothingInteractor::SetAnimDriveLinear}.
     */
    @ScriptCallable(name = "setAnimDriveLinear")
    public void setAnimDriveLinear(@ScriptPin(defaultValue = "0") float stiffness) {
        setAnimDrive(0, ClothSimulation.fromLinearStiffness(stiffness), 0, 1);
    }

    /**
     * How quickly the cloth loses its motion: the share of its speed it loses each sixtieth of a second, and how much
     * its own wobble about its middle is damped.
     *
     * @param damping      0 to 1, the share of speed lost each sixtieth of a second
     * @param localDamping 0 to 1, the share of its own wobble lost
     * @implNote Unreal's {@code UChaosClothingInteractor::SetDamping}.
     */
    @ScriptCallable(name = "setDamping")
    public void setDamping(
            @ScriptPin(defaultValue = "0.01") float damping, @ScriptPin(defaultValue = "0") float localDamping) {
        dampingSet = true;
        this.damping = finite(damping);
        this.localDamping = finite(localDamping);
        changes++;
    }

    /**
     * How the cloth falls: a scale on the world's gravity, or a gravity of the cloth's own.
     *
     * @param gravityScale  the world's gravity times this
     * @param useOwnGravity fall by Own Gravity instead of the world's
     * @param ownGravity    the cloth's own gravity, blocks per second squared
     * @implNote Unreal's {@code UChaosClothingInteractor::SetGravity} ({@code -981} cm/s² there).
     */
    @ScriptCallable(name = "setGravity")
    public void setGravity(
            @ScriptPin(defaultValue = "1") float gravityScale,
            @ScriptPin(defaultValue = "false") boolean useOwnGravity,
            @ScriptPin(defaultValue = "0, -9.81, 0") Vector3fc ownGravity) {
        gravitySet = true;
        this.gravityScale = finite(gravityScale);
        gravityOverride = useOwnGravity;
        finite(ownGravity, gravity);
        changes++;
    }

    /**
     * Replaces the world's gravity for this cloth with another, its own gravity setting with it, until Disable Gravity
     * Override.
     *
     * @param gravity blocks per second squared
     * @implNote Unreal's {@code UClothingSimulationInteractor::EnableGravityOverride}.
     */
    @ScriptCallable(name = "enableGravityOverride")
    public void enableGravityOverride(Vector3fc gravity) {
        solverGravitySet = true;
        solverGravityOn = true;
        finite(gravity, solverGravity);
        changes++;
    }

    /**
     * The cloth falls by the world's gravity again, as its own settings say.
     *
     * @implNote Unreal's {@code UClothingSimulationInteractor::DisableGravityOverride}.
     */
    @ScriptCallable(name = "disableGravityOverride")
    public void disableGravityOverride() {
        solverGravitySet = true;
        solverGravityOn = false;
        changes++;
    }

    /**
     * How much of the body's movement and turning the cloth feels, along each axis of the bone it hangs from: 0 carries
     * it along like a part of the body, 1 leaves it all behind.
     *
     * @param linearVelocityScale    0 to 1 along each axis, how much of the bone's movement it feels
     * @param angularVelocityScale   0 to 1, how much of the bone's turning it feels
     * @param fictitiousAngularScale 0 to 2, how strongly the turning throws it outward
     * @implNote Unreal's {@code UChaosClothingInteractor::SetVelocityScale}.
     */
    @ScriptCallable(name = "setVelocityScale")
    public void setVelocityScale(
            @ScriptPin(defaultValue = "0.75, 0.75, 0.75") Vector3fc linearVelocityScale,
            @ScriptPin(defaultValue = "0.75") float angularVelocityScale,
            @ScriptPin(defaultValue = "1") float fictitiousAngularScale) {
        velocitySet = true;
        finite(linearVelocityScale, this.linearVelocityScale);
        this.angularVelocityScale = finite(angularVelocityScale);
        this.fictitiousAngularScale = finite(fictitiousAngularScale);
        changes++;
    }

    /**
     * Limits on how fast the body's movement may throw the cloth, each switched on or off: how fast the bone the cloth
     * hangs from may be felt to move and to speed up, and to turn and to speed up its turning. Off, there is no limit.
     *
     * @param enableLinearVelocityClamping      limit how fast its movement is felt
     * @param maxLinearVelocity                 blocks per second along each axis
     * @param enableLinearAccelerationClamping  limit how fast its speeding up is felt
     * @param maxLinearAcceleration             blocks per second squared along each axis
     * @param enableAngularVelocityClamping     limit how fast its turning is felt
     * @param maxAngularVelocity                radians per second
     * @param enableAngularAccelerationClamping limit how fast its turning speeds up
     * @param maxAngularAcceleration            radians per second squared
     * @implNote Unreal's {@code UChaosClothingInteractor::SetVelocityClamps}: its 1000 cm/s and 60000 cm/s² in blocks;
     *     a clamp switched off is our switch off, where Unreal writes the largest float.
     */
    @ScriptCallable(name = "setVelocityClamps")
    public void setVelocityClamps(
            @ScriptPin(defaultValue = "false") boolean enableLinearVelocityClamping,
            @ScriptPin(defaultValue = "10, 10, 10") Vector3fc maxLinearVelocity,
            @ScriptPin(defaultValue = "false") boolean enableLinearAccelerationClamping,
            @ScriptPin(defaultValue = "600, 600, 600") Vector3fc maxLinearAcceleration,
            @ScriptPin(defaultValue = "false") boolean enableAngularVelocityClamping,
            @ScriptPin(defaultValue = "200") float maxAngularVelocity,
            @ScriptPin(defaultValue = "false") boolean enableAngularAccelerationClamping,
            @ScriptPin(defaultValue = "12000") float maxAngularAcceleration) {
        clampsSet = true;
        clampLinearVelocity = enableLinearVelocityClamping;
        finite(maxLinearVelocity, this.maxLinearVelocity);
        clampLinearAcceleration = enableLinearAccelerationClamping;
        finite(maxLinearAcceleration, this.maxLinearAcceleration);
        clampAngularVelocity = enableAngularVelocityClamping;
        this.maxAngularVelocity = finite(maxAngularVelocity);
        clampAngularAcceleration = enableAngularAccelerationClamping;
        this.maxAngularAcceleration = finite(maxAngularAcceleration);
        changes++;
    }

    /** {@link #setAerodynamics(float, float, Vector3fc)} with no wind of the cloth's own. */
    public void setAerodynamics(float drag, float lift) {
        setAerodynamics(drag, lift, ZERO);
    }

    /**
     * How the air holds the cloth back and lifts it — painted or not — and a wind of the cloth's own, blown on top of
     * the level's wind sources.
     *
     * @param drag 0 to 10, how much the air holds it back
     * @param lift 0 to 10, how much the air lifts it across its flow
     * @param windVelocity blocks per second along the level's axes, added to the wind where it hangs
     * @implNote Unreal's {@code UChaosClothingInteractor::SetAerodynamics} (cm/s there): Low and High alike, the air's
     *     density 1.225 kg/m³.
     */
    @ScriptCallable(name = "setAerodynamics")
    public void setAerodynamics(
            @ScriptPin(defaultValue = "0.07") float drag,
            @ScriptPin(defaultValue = "0.035") float lift,
            Vector3fc windVelocity) {
        airSet = true;
        dragLow = dragHigh = finite(drag);
        liftLow = liftHigh = finite(lift);
        airDensity = AIR_DENSITY;
        finite(windVelocity, wind);
        changes++;
    }

    /**
     * How the air holds the cloth back and lifts it on each side, each a Low and a High (the High where its layer is
     * painted full), how thick the air is, and a wind of the cloth's own blown on top of the level's. The outer pair is
     * for air coming at the cloth's back, used where its Own Drag Behind and Own Lift Behind are switched on.
     *
     * @param dragLow       0 to 10: where nothing is painted
     * @param dragHigh      0 to 10: where the Drag layer is painted full
     * @param liftLow       0 to 10: where nothing is painted
     * @param liftHigh      0 to 10: where the Lift layer is painted full
     * @param airDensity    kg per cubic block (a block is a metre): 1.225 is air at sea level
     * @param windVelocity  blocks per second along the level's axes, added to the wind where it hangs
     * @param outerDragLow  0 to 10: from behind, where nothing is painted
     * @param outerDragHigh 0 to 10: from behind, where the Drag Behind layer is painted full
     * @param outerLiftLow  0 to 10: from behind, where nothing is painted
     * @param outerLiftHigh 0 to 10: from behind, where the Lift Behind layer is painted full
     * @implNote Unreal's {@code UChaosClothingInteractor::SetWind}: its 1.225e-6 kg/cm³ is 1.225 kg per cubic block,
     *     its wind's cm/s ÷ 100 ({@code ChaosClothingSimulationInteractor.cpp:148-160}).
     */
    @ScriptCallable(
            name = "setWind",
            keywords = {"drag", "lift", "air", "density"})
    public void setWind(
            @ScriptPin(defaultValue = "0.07") float dragLow,
            @ScriptPin(defaultValue = "0.5") float dragHigh,
            @ScriptPin(defaultValue = "0.07") float liftLow,
            @ScriptPin(defaultValue = "0.5") float liftHigh,
            @ScriptPin(defaultValue = "1.225") float airDensity,
            Vector3fc windVelocity,
            @ScriptPin(defaultValue = "0.07") float outerDragLow,
            @ScriptPin(defaultValue = "0.5") float outerDragHigh,
            @ScriptPin(defaultValue = "0.07") float outerLiftLow,
            @ScriptPin(defaultValue = "0.5") float outerLiftHigh) {
        airSet = true;
        outerAirSet = true;
        this.dragLow = finite(dragLow);
        this.dragHigh = finite(dragHigh);
        this.liftLow = finite(liftLow);
        this.liftHigh = finite(liftHigh);
        this.airDensity = finite(airDensity);
        finite(windVelocity, wind);
        this.outerDragLow = finite(outerDragLow);
        this.outerDragHigh = finite(outerDragHigh);
        this.outerLiftLow = finite(outerLiftLow);
        this.outerLiftHigh = finite(outerLiftHigh);
        changes++;
    }

    /**
     * A push on the cloth along its facing, as if it held air in: each a Low and a High, the High where the Pressure
     * layer is painted full; below 0 it pulls in.
     *
     * @param low  -100 to 100: where nothing is painted
     * @param high -100 to 100: where the Pressure layer is painted full
     * @implNote Unreal's {@code UChaosClothingInteractor::SetPressure}.
     */
    @ScriptCallable(name = "setPressure")
    public void setPressure(@ScriptPin(defaultValue = "0") float low, @ScriptPin(defaultValue = "1") float high) {
        pressureSet = true;
        pressureLow = finite(low);
        pressureHigh = finite(high);
        changes++;
    }

    /**
     * Puts the cloth back to how it hangs at rest, or carries it over with the body as it hangs, on the next frame.
     *
     * @param reset    back to rest, still
     * @param teleport carried over without the movement throwing it; ignored when Reset is on
     * @implNote Unreal's {@code UChaosClothingInteractor::ResetAndTeleport}.
     */
    @ScriptCallable(name = "resetAndTeleport")
    public void resetAndTeleport(
            @ScriptPin(defaultValue = "false") boolean reset, @ScriptPin(defaultValue = "false") boolean teleport) {
        if (reset) {
            teleportAndReset();
        } else if (teleport) {
            teleport();
        }
    }

    private static final Vector3fc ZERO = new Vector3f();

    /**
     * What a setter keeps of a number: 0 for one that is no number or infinite, as a wind source's setters do — one such
     * value would turn every point of the cloth into no number, for as long as it runs.
     */
    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0;
    }

    /** {@link #finite(float)} along each axis, into {@code into}; none for no vector. */
    private static void finite(@Nullable Vector3fc value, Vector3f into) {
        if (value == null) {
            into.zero();
        } else {
            into.set(finite(value.x()), finite(value.y()), finite(value.z()));
        }
    }

    // ---- handing it over ----

    /** What has been set since a given count: a cloth applies again when this moves. */
    int changes() {
        return changes;
    }

    /** Everything set, onto a simulation; the requests once. */
    void applyTo(ClothSimulation simulation) {
        simulation.setMaxDistanceScale(maxDistanceScale);
        simulation.setClothVelocityScale(velocityScale);
        simulation.setTeleportDistanceThreshold(teleportDistance);
        simulation.setTeleportRotationThreshold(teleportRotation);
        simulation.setResetAfterTeleport(resetAfterTeleport);
        if (suspended && !simulation.isSuspended()) {
            simulation.suspend();
        } else if (!suspended && simulation.isSuspended()) {
            simulation.resume();
        }
        if (materialSet) {
            simulation.setMaterial(edgeLow, edgeHigh, bendingLow, bendingHigh, areaLow, areaHigh);
        }
        if (bucklingSet) {
            simulation.setMaterialBuckling(bucklingRatio, bucklingLow, bucklingHigh);
        }
        if (tethersSet) {
            simulation.setLongRangeAttachment(tetherStiffnessLow, tetherStiffnessHigh, tetherScaleLow, tetherScaleHigh);
        }
        if (backstopSet) {
            simulation.setBackstop(backstop);
        }
        if (animDriveSet) {
            simulation.setAnimDrive(
                    animDriveStiffnessLow, animDriveStiffnessHigh, animDriveDampingLow, animDriveDampingHigh);
        }
        if (dampingSet) {
            simulation.setDamping(damping, localDamping);
        }
        if (gravitySet) {
            simulation.setGravity(gravityScale, gravityOverride, gravity);
        }
        if (solverGravitySet) {
            if (solverGravityOn) {
                simulation.enableGravityOverride(solverGravity);
            } else {
                simulation.disableGravityOverride();
            }
        }
        if (collisionSet) {
            if (selfThicknessSet) {
                simulation.setCollision(thickness, friction, useCcd, selfThickness);
            } else {
                simulation.setCollision(thickness, friction, useCcd);
            }
        }
        if (velocitySet) {
            simulation.setVelocityScale(linearVelocityScale, angularVelocityScale, fictitiousAngularScale);
        }
        if (clampsSet) {
            simulation.setVelocityClamps(
                    clampLinearVelocity,
                    maxLinearVelocity,
                    clampLinearAcceleration,
                    maxLinearAcceleration,
                    clampAngularVelocity,
                    maxAngularVelocity,
                    clampAngularAcceleration,
                    maxAngularAcceleration);
        }
        if (airSet) {
            // Set Aerodynamics leaves the outer pair as it was, as Unreal's does; Set Wind sets it
            if (outerAirSet) {
                simulation.setWind(
                        dragLow,
                        dragHigh,
                        liftLow,
                        liftHigh,
                        airDensity,
                        wind,
                        outerDragLow,
                        outerDragHigh,
                        outerLiftLow,
                        outerLiftHigh);
            } else {
                simulation.setWind(
                        dragLow,
                        dragHigh,
                        liftLow,
                        liftHigh,
                        airDensity,
                        wind,
                        simulation.config().outerDrag.low,
                        simulation.config().outerDrag.high,
                        simulation.config().outerLift.low,
                        simulation.config().outerLift.high);
            }
        }
        if (pressureSet) {
            simulation.setPressure(pressureLow, pressureHigh);
        }
        if (iterationsSet) {
            simulation.setIterations(iterations);
        }
        if (maxIterationsSet) {
            simulation.setMaxIterations(maxIterations);
        }
        if (substepsSet) {
            simulation.setSubsteps(substeps);
        }
        if (teleportCancelled) {
            simulation.resetTeleportMode();
        }
        if (resetRequested) {
            simulation.teleportAndReset();
        } else if (teleportRequested) {
            simulation.teleport();
        }
        resetRequested = false;
        teleportRequested = false;
        teleportCancelled = false;
    }
}
