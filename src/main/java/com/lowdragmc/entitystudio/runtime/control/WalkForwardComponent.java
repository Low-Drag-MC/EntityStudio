package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Walks whatever mover is above it in the tree, forward, at a fixed speed.
 *
 * <p>It replaced a walk built into {@code StudioEntity}, beside which ran a second movement implementation for
 * entities with no mover. That one is gone: an entity with no mover does not move, so there is one way to move.
 *
 * <p>In {@code control}, not {@code movement}: it decides what a mover is asked to do, and movement knows nothing
 * about who is steering. Nor does it check whether somebody else has the controls (it used to, and a driven body
 * got corrected for doing nothing wrong): a mover with a {@code ServerPrediction} runs a client's recorded moves
 * and never gathers local input.
 *
 * <p>Not replicated: the server walks the body, and clients are told where it ended up.
 */
public class WalkForwardComponent extends InputProducerComponent {

    public static final String TYPE = "walk_forward";

    /** Blocks per second. 0, the default, asks for nothing, so an unset component behaves as no component. */
    @Configurable(name = "es.walk_forward.speed", tips = "es.walk_forward.speed.tips")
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
     * Asks for "forward, this hard". The builder arrives facing the body's way, so forward is along it and there is
     * no world-space trigonometry here to keep in step with the request format's inverse.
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
        // Full is the ground walk speed, not mover.maxSpeed(): that is the current mode's ceiling, there to normalise
        // an animation play rate (the sprint speed while walking, the walk speed while falling, the swim speed), and
        // dividing by it made the same speed ask for three different pushes — never reaching the asked-for speed on
        // the ground, and speeding up 30% stepping off a ledge.
        var character = mover.settings().characterMovement();
        float walk = character == null ? 0f : character.maxSpeed;
        out.move(Math.min(1f, speed / Math.max(0.01f, walk)), 0f);
    }
}
