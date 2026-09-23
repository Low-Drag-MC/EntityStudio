package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;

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
 * steering; a producer sits on the other side of that line.
 *
 * <p><b>It no longer has to ask whether somebody else has the controls.</b> It used to — a driven
 * mover and a walk speed would both push, the two ends would disagree by that much every tick, and
 * the server corrected a client that had done nothing wrong. Now the mover decides: a mover with a
 * {@code ServerPrediction} is running a client's recorded moves and never gathers local input at
 * all, so the question cannot arise. One rule, in the place that knows the answer.
 */
public class WalkForwardComponent extends InputProducerComponent {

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
     * Asks for "forward, this hard", and nothing about which way forward is.
     *
     * <p>The builder arrives seeded with the body's own facing, so plain {@code forward} already
     * means along the body. That replaced a block of trigonometry here which turned the mover's yaw
     * into a world vector — and which had to agree, term for term, with the inverse the request
     * format applies at the other end.
     */
    @Override
    public void produceInput(int simTick, MoveIntentBuilder out) {
        if (speed <= 0f || owner() == null) {
            return;
        }
        MovementComponent mover = owner().getComponentInParent(MovementComponent.class);
        if (mover == null) {
            return;
        }
        // Magnitude is meaningful, so a speed below the mover's maximum asks for less than full —
        // and the maximum "full" means is the ground walk speed, NOT mover.maxSpeed(). The latter is
        // the current mode's ceiling, which exists to normalise an animation play rate: inverting a
        // speed request through it made the number mean three different things — walking returns
        // maxWalkSpeed × sprintMultiplier so an asked-for 4.317 came out as 3.32 and nothing could
        // ever reach 4.317; falling returns maxWalkSpeed so the body sped up 30% stepping off a
        // ledge; swimming returns swimSpeed, a third divisor.
        var character = mover.settings().characterMovement();
        float walk = character == null ? 0f : character.maxSpeed;
        out.move(Math.min(1f, speed / Math.max(0.01f, walk)), 0f);
    }
}
