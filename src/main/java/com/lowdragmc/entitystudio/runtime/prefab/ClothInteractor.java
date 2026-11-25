package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Changes a renderer's cloth while it runs — the cloth's own interactor ({@code UChaosClothingInteractor}) and the
 * cloth properties of the component it is on ({@code USkeletalMeshComponent}), in one place. What is set here lasts:
 * it is handed to the simulation on the next frame and again whenever the cloth is built anew (a changed mesh, another
 * cloth). Nothing set here, the cloth runs as its asset says.
 *
 * <p>Render thread or the tick, between frames, as the simulation's own requests are.
 */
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

    /** Blocks the bone the cloth hangs from may move in one frame before the cloth is carried over instead (3). */
    public void setTeleportDistanceThreshold(float blocks) {
        teleportDistance = blocks;
        changes++;
    }

    public float teleportDistanceThreshold() {
        return teleportDistance;
    }

    /** Degrees the bone the cloth hangs from may turn in one frame before the cloth is carried over; 0 never (0). */
    public void setTeleportRotationThreshold(float degrees) {
        teleportRotation = degrees;
        changes++;
    }

    public float teleportRotationThreshold() {
        return teleportRotation;
    }

    /** Whether a jump past those thresholds also puts the cloth back to how it hangs at rest (true). */
    public void setResetAfterTeleport(boolean reset) {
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

    /** How hard the cloth is pulled toward where the animation puts it, and how its motion away from that is damped. */
    public void setAnimDrive(float stiffnessLow, float stiffnessHigh, float dampingLow, float dampingHigh) {
        animDriveSet = true;
        animDriveStiffnessLow = stiffnessLow;
        animDriveStiffnessHigh = stiffnessHigh;
        animDriveDampingLow = dampingLow;
        animDriveDampingHigh = dampingHigh;
        changes++;
    }

    /** The share of its speed the cloth loses each sixtieth of a second, and how much its own wobble is damped. */
    public void setDamping(float damping, float localDamping) {
        dampingSet = true;
        this.damping = damping;
        this.localDamping = localDamping;
        changes++;
    }

    /** A scale on the world's gravity, or a gravity of the cloth's own (blocks per second squared). */
    public void setGravity(float scale, boolean useOwnGravity, Vector3fc gravity) {
        gravitySet = true;
        gravityScale = scale;
        gravityOverride = useOwnGravity;
        this.gravity.set(gravity);
        changes++;
    }

    /** Replaces the world's gravity for this cloth, its own gravity setting with it. */
    public void enableGravityOverride(Vector3fc gravity) {
        solverGravitySet = true;
        solverGravityOn = true;
        solverGravity.set(gravity);
        changes++;
    }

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
     * The same, and how far apart the cloth keeps its own layers when it collides with itself (blocks, each side's).
     *
     * @implNote Unreal's {@code SetCollision} with its {@code SelfCollisionThickness}.
     */
    public void setCollision(float thickness, float friction, boolean useCcd, float selfThickness) {
        setCollision(thickness, friction, useCcd);
        selfThicknessSet = true;
        this.selfThickness = selfThickness;
    }

    /** How much of the body's movement and turning the cloth feels, per axis of the bone it hangs from. */
    public void setVelocityScale(Vector3fc linear, float angular, float fictitiousAngularScale) {
        velocitySet = true;
        linearVelocityScale.set(linear);
        angularVelocityScale = angular;
        this.fictitiousAngularScale = fictitiousAngularScale;
        changes++;
    }

    /** How much the air holds the cloth back and lifts it where nothing is painted. */
    public void setAerodynamics(float drag, float lift) {
        aerodynamicsSet = true;
        this.drag = drag;
        this.lift = lift;
        changes++;
    }

    /** The two requests at once, as a cloth's own interactor takes them. */
    public void resetAndTeleport(boolean reset, boolean teleport) {
        if (reset) {
            teleportAndReset();
        } else if (teleport) {
            teleport();
        }
    }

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
            simulation.setAerodynamics(drag, lift);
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
