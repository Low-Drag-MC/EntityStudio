package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Changes a renderer's cloth while it runs — the cloth's own interactor ({@code UChaosClothingInteractor}) and the
 * cloth properties of the component it is on ({@code USkeletalMeshComponent}), in one place. What is set here lasts:
 * it is handed to the simulation on the next frame and again whenever the cloth is built anew (a changed mesh, another
 * cloth). Nothing set here, the cloth runs as its asset says.
 *
 * <p>Render thread or the tick, between frames, as the simulation's own requests are.
 *
 * <p>Scripts reach it through the renderer's Get Clothing Simulation Interactor; what the renderer offers itself
 * (blend weight, max distance scale, velocity scale, suspend, resume, teleport) is called on the renderer.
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
    private boolean aerodynamicsSet;
    private float drag, lift;
    private final Vector3f wind = new Vector3f();

    ClothInteractor() {}

    // ---- the component's properties ----

    /** How far the drawn mesh goes from skinned to simulated: 0 all skinned, 1 all cloth (the default). */
    public void setBlendWeight(float weight) {
        blendWeight = weight;
        changes++;
    }

    public float blendWeight() {
        return blendWeight;
    }

    /** Every painted max distance times this; 1 as painted. */
    public void setMaxDistanceScale(float scale) {
        maxDistanceScale = scale;
        changes++;
    }

    public float maxDistanceScale() {
        return maxDistanceScale;
    }

    /** 0 to 1: how much of the body's movement the cloth feels at all; 0 moves it along with the body like a part of it. */
    public void setVelocityScale(float scale) {
        velocityScale = scale;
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
     * instead of being thrown by the move. 3 to start with.
     *
     * @param threshold blocks
     * @implNote Unreal's {@code SetTeleportDistanceThreshold}, on the component there; 300 cm.
     */
    @ScriptCallable(name = "setTeleportDistanceThreshold")
    public void setTeleportDistanceThreshold(@ScriptPin(defaultValue = "3") float threshold) {
        teleportDistance = threshold;
        changes++;
    }

    /**
     * How far, in blocks, the bone the cloth hangs from may move in one frame before the cloth is carried over.
     *
     * @implNote Unreal's {@code GetTeleportDistanceThreshold}.
     */
    @ScriptCallable(name = "getTeleportDistanceThreshold", pure = true)
    public float teleportDistanceThreshold() {
        return teleportDistance;
    }

    /**
     * How far, in degrees, the bone the cloth hangs from may turn in one frame before the cloth is carried over with it;
     * 0 (the default) never.
     *
     * @param threshold degrees
     * @implNote Unreal's {@code SetTeleportRotationThreshold}, on the component there.
     */
    @ScriptCallable(name = "setTeleportRotationThreshold")
    public void setTeleportRotationThreshold(float threshold) {
        teleportRotation = threshold;
        changes++;
    }

    /**
     * How far, in degrees, the bone the cloth hangs from may turn in one frame before the cloth is carried over; 0 never.
     *
     * @implNote Unreal's {@code GetTeleportRotationThreshold}.
     */
    @ScriptCallable(name = "getTeleportRotationThreshold", pure = true)
    public float teleportRotationThreshold() {
        return teleportRotation;
    }

    /**
     * Whether a jump past the teleport thresholds also puts the cloth back to how it hangs at rest. On to start with.
     *
     * @param reset back to rest after such a jump, or only carried over
     * @implNote Unreal's {@code bResetAfterTeleport}, on the component there.
     */
    @ScriptCallable(name = "setResetAfterTeleport")
    public void setResetAfterTeleport(@ScriptPin(defaultValue = "true") boolean reset) {
        resetAfterTeleport = reset;
        changes++;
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

    // ---- the cloth's ----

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
        animDriveStiffnessLow = stiffnessLow;
        animDriveStiffnessHigh = stiffnessHigh;
        animDriveDampingLow = dampingLow;
        animDriveDampingHigh = dampingHigh;
        changes++;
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
        this.damping = damping;
        this.localDamping = localDamping;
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
        this.gravityScale = gravityScale;
        gravityOverride = useOwnGravity;
        gravity.set(ownGravity == null ? ZERO : ownGravity);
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
    public void enableGravityOverride(@ScriptPin(defaultValue = "0, -9.81, 0") Vector3fc gravity) {
        solverGravitySet = true;
        solverGravityOn = true;
        solverGravity.set(gravity == null ? ZERO : gravity);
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

    /** How far from a body's shapes the cloth keeps (blocks), how it drags along them, and whether it is swept. */
    public void setCollision(float thickness, float friction, boolean useCcd) {
        collisionSet = true;
        selfThicknessSet = false;
        this.thickness = thickness;
        this.friction = friction;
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
        this.selfThickness = selfThickness;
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
        this.linearVelocityScale.set(linearVelocityScale == null ? ZERO : linearVelocityScale);
        this.angularVelocityScale = angularVelocityScale;
        this.fictitiousAngularScale = fictitiousAngularScale;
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
        aerodynamicsSet = true;
        this.drag = drag;
        this.lift = lift;
        this.wind.set(windVelocity == null ? ZERO : windVelocity);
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

    // ---- handing it over ----

    /** What has been set since a given count: a cloth applies again when this moves. */
    int changes() {
        return changes;
    }

    /** Everything set, onto a simulation; the requests once. */
    void applyTo(ClothSimulation simulation) {
        simulation.setBlendWeight(blendWeight);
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
        if (aerodynamicsSet) {
            simulation.setAerodynamics(drag, lift, wind);
        }
        if (resetRequested) {
            simulation.teleportAndReset();
        } else if (teleportRequested) {
            simulation.teleport();
        }
        resetRequested = false;
        teleportRequested = false;
    }
}
