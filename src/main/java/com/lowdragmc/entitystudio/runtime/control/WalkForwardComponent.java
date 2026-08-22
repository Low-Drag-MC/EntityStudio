package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Walks whatever mover is above it in the tree, forward, at a fixed speed.
 *
 * <p>The whole of it is five lines, and they were already written — on {@code StudioEntity}, reading
 * a replicated tag, under the name {@code driveFromAuthoredWalk}. Nothing about them was ever about
 * that entity: read a number, turn it into a push, hand the push to a mover. That is the definition
 * of an input producer, so this is where it goes.
 *
 * <p>Beside it on that class was {@code legacyWalk}, which ran when there was no mover: its own
 * gravity constants, its own {@code setDeltaMovement}, its own {@code move(MoverType.SELF, …)}. That
 * was a <b>second movement implementation</b> living next to the solver, and it is gone. An entity
 * with no mover does not move, which is the honest answer and the one that keeps there being one
 * way to move.
 *
 * <p><b>Not replicated.</b> The speed is the server's, the server walks the body, and every client
 * is told where the body ended up by the ordinary entity tracker. Replicating the <i>request</i> as
 * well would spend bandwidth to let a client re-derive an answer it is already being sent.
 *
 * <p>Lives in {@code control} rather than {@code movement} because that is what it is: something
 * that decides what a mover should be asked to do. Movement deliberately knows nothing about who is
 * steering — that is why {@code MoveDrivers} exists — and a producer sits on the other side of that
 * line, free to ask whether a player has taken the controls.
 */
public class WalkForwardComponent extends ESComponent {

    public static final String TYPE = "walk_forward";

    /**
     * Blocks per second. Zero — the default — is "stand still", not "walk at zero", so a prefab that
     * carries this component without anybody setting it behaves exactly as one without it.
     */
    @Configurable(name = "es.walk_forward.speed")
    @ConfigNumber(range = {0f, 64f})
    private float speed;

    @Override
    public String type() {
        return TYPE;
    }

    public float speed() {
        return speed;
    }

    public void setSpeed(float speed) {
        this.speed = Math.max(0f, speed);
    }

    /**
     * Pushes the mover forward, once per tick, before it simulates.
     *
     * <p>Runs on both sides and is harmless on the client: a client's copy of somebody else's body
     * is a proxy, and {@code SimulatedBackend} discards accumulated intent rather than acting on it.
     */
    @Override
    public void updateTick() {
        if (speed <= 0f || owner() == null) {
            return;
        }
        MovementComponent mover = owner().getComponentInParent(MovementComponent.class);
        if (mover == null) {
            return;
        }
        // A driver and this are alternatives, never both. The client predicts exactly the driver's
        // intent and has never heard of a walk speed, so adding one on top makes the two ends
        // disagree by that much every tick — and the server then corrects a client that did nothing
        // wrong, for as long as the possession lasts.
        net.minecraft.world.entity.Entity host = owner().context().hostEntity();
        if (host != null && ESPossession.driverOf(host) != null) {
            return;
        }
        float yaw = mover.yaw();
        // Magnitude is meaningful, so a speed below the mover's maximum asks for less than full —
        // and the maximum "full" means is the ground walk speed, NOT mover.maxSpeed(). The latter is
        // the current mode's ceiling, which exists to normalise an animation play rate: inverting a
        // speed request through it made the number mean three different things — walking returns
        // maxWalkSpeed × sprintMultiplier so an asked-for 4.317 came out as 3.32 and nothing could
        // ever reach 4.317; falling returns maxWalkSpeed so the body sped up 30% stepping off a
        // ledge; swimming returns swimSpeed, a third divisor.
        float fraction = Math.min(1f, speed / Math.max(0.01f, mover.settings().maxWalkSpeed));
        float radians = yaw * ((float) StrictMath.PI / 180f);
        mover.addInputVector(-(float) StrictMath.sin(radians) * fraction, 0f,
                (float) StrictMath.cos(radians) * fraction);
    }
}
