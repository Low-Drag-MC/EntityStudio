package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * ⭐⭐⭐ <b>The mover asks its controller</b> — Unreal's {@code APawn::IsMoveInputIgnored}, which is
 * the single line {@code GetController() != nullptr && GetController()->IsMoveInputIgnored()}
 * ({@code Pawn.cpp:810}), and the gate it feeds in {@code Internal_AddMovementInput}.
 *
 * <p>This is the join the controller refactor created, so nothing older is holding it: the counter
 * is on one component and the push is refused on another, and a lookup that found the wrong object
 * — or none — would leave every lock silently doing nothing.
 *
 * <h2>⚠️⚠️⚠️ What this file replaced could not fail</h2>
 *
 * <p>The test that used to cover the last case here asserted {@code requestedMove().length() == 0}
 * immediately after {@code addInputVector}, and <b>that is zero no matter what</b>:
 * {@code requestedMove} reads {@code pending.intent}, which only {@link MovementComponent#consumeInput}
 * ever fills. It passed with the lock, without the lock, and would have passed with
 * {@code addInputVector} deleted. Every case below takes the tick first, which is the only reason
 * any of them can go red.
 */
class MoveInputGateTest {

    private final ESObject body = new ESObject("Body");
    private final CharacterMovementComponent mover = new CharacterMovementComponent();
    private final ControllerComponent controller = new ControllerComponent();

    /** The push the solver would be handed, after the tick has taken it. */
    private float pushed() {
        mover.consumeInput();
        return mover.requestedMove(new Vector3f()).length();
    }

    @Test
    void aMoverRefusesAPushWhileItsControllerHoldsTheMoveLock() {
        body.addComponent(mover);
        body.addComponent(controller);

        controller.setIgnoreMoveInput(true);
        mover.addInputVector(0f, 0f, 1f);
        assertEquals(0f, pushed(), 1e-4f, "the push was refused");

        controller.setIgnoreMoveInput(false);
        mover.addInputVector(0f, 0f, 1f);
        assertEquals(
                1f,
                pushed(),
                1e-4f,
                "and taken again once the lock came off — without this "
                        + "the test would pass on a mover that refuses everything");
    }

    /**
     * ⚠️ <b>No controller is not a lock.</b> Unreal's pawn answers {@code false} for an unpossessed
     * one, and every prefab authored before the controller component existed is in exactly that
     * state: a body that stopped walking because nobody had added a component would be this
     * refactor breaking every world that already exists.
     */
    @Test
    void aMoverWithNoControllerIsNotIgnored() {
        body.addComponent(mover);

        assertFalse(mover.isMoveInputIgnored());
        mover.addInputVector(0f, 0f, 1f);
        assertEquals(1f, pushed(), 1e-4f);
    }

    /**
     * ⚠️ A controller on the prefab that is switched off is the same as no controller — the counters
     * are released when it stops running, and the search only looks at running components.
     */
    @Test
    void aSwitchedOffControllerHoldsNothing() {
        body.addComponent(mover);
        body.addComponent(controller);
        controller.setIgnoreMoveInput(true);
        assertTrue(mover.isMoveInputIgnored(), "held while it is running");

        controller.setEnabled(false);

        assertFalse(mover.isMoveInputIgnored());
        mover.addInputVector(0f, 0f, 1f);
        assertEquals(1f, pushed(), 1e-4f);
    }

    /**
     * ⚠️⚠️ <b>A push made before the lock still lands</b>, and the tick after it does not — one tick
     * of walking, which is Unreal's window too: it gates {@code AddMovementInput} and nothing
     * downstream of it.
     *
     * <p>There was a clear-on-engage that closed this, and it had to go when {@code force} arrived:
     * a second gate at consume time cannot tell a forced push from an ordinary one, so it swallowed
     * the conveyor along with the walk. Pinned rather than left unstated, because "the lock is not
     * retroactive" is exactly the kind of thing somebody reimplements by accident.
     */
    @Test
    void aPushMadeBeforeTheLockStillLandsAndTheNextOneDoesNot() {
        body.addComponent(mover);
        body.addComponent(controller);

        mover.addInputVector(0f, 0f, 1f);
        controller.setIgnoreMoveInput(true);
        assertEquals(1f, pushed(), 1e-4f, "already in hand when the lock came on");

        mover.addInputVector(0f, 0f, 1f);
        assertEquals(0f, pushed(), 1e-4f, "and the next tick is refused");
    }

    /**
     * ⭐⭐⭐ <b>The request that travels says nothing about walking either.</b>
     *
     * <p>A producer does not call {@code addInputVector} — it writes forward and strafe into the
     * request the mover is assembling — and that request is <b>recorded and sent upstream</b>. So
     * zeroing it at the gather is not a second helping of the same gate: it decides what the server
     * is told. Leave it out and a client that locked its own movement still asks the server to walk,
     * the server has no lock of its own to refuse with, and the body walks while the client insists
     * it is standing still. That is a correction storm, and it presents as a network problem.
     *
     * <p>⚠️ This is the only thing holding that line. The end-to-end version in
     * {@code ControllerGameTest} passes with the zeroing deleted, because the request loops back
     * through {@code MoveIntent.applyTo} into the gate it already has — which is exactly the shape
     * of "covered twice, and the important half not at all".
     */
    @Test
    void theRequestAProducerBuiltCarriesNoWalkWhileTheLockIsHeld() {
        body.addComponent(mover);
        body.addComponent(controller);
        var walker = new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent();
        walker.setSpeed(mover.settings().characterMovement().maxSpeed);
        body.addComponent(walker);

        var asked = mover.gatherInput();
        assertEquals(1f, forwardOf(asked), 1e-4f, "unlocked, the producer asks for a full walk");

        controller.setIgnoreMoveInput(true);
        assertEquals(
                0f,
                forwardOf(mover.gatherInput()),
                1e-4f,
                "and locked, the request that would go on the wire asks for nothing");
    }

    /**
     * A velocity is move input too: refused by the lock like a push, and taken again once it is
     * off — or a path follower walks a body whose controller is holding it still.
     */
    @Test
    void aVelocityInputIsRefusedWhileTheLockIsHeld() {
        body.addComponent(mover);
        body.addComponent(controller);

        controller.setIgnoreMoveInput(true);
        mover.setVelocityInput(new Vector3f(2f, 0f, 0f));
        var refused = mover.consumeInput();
        assertEquals(
                com.lowdragmc.entitystudio.core.movement.MoveInputType.DIRECTIONAL_INTENT,
                refused.moveInputType,
                "refused");
        assertEquals(0f, refused.intent.length(), 0f);

        controller.setIgnoreMoveInput(false);
        mover.setVelocityInput(new Vector3f(2f, 0f, 0f));
        var taken = mover.consumeInput();
        assertEquals(
                com.lowdragmc.entitystudio.core.movement.MoveInputType.VELOCITY,
                taken.moveInputType,
                "and taken once the lock came off");
        assertEquals(2f, taken.intent.x, 0f);
    }

    /**
     * And the request that goes on the wire carries none either — the same reason the stick is
     * zeroed there ({@link #theRequestAProducerBuiltCarriesNoWalkWhileTheLockIsHeld}).
     */
    @Test
    void theRequestCarriesNoVelocityWhileTheLockIsHeld() {
        body.addComponent(mover);
        body.addComponent(controller);
        var input = new com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent();
        body.addComponent(input);

        controller.setIgnoreMoveInput(true);
        input.externalIntent().moveVelocity(3f, 0f, 0f);
        var character = mover.gatherInput().peek(com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.TYPE);
        assertEquals(
                com.lowdragmc.entitystudio.core.movement.MoveInputType.DIRECTIONAL_INTENT, character.moveInputType);
        assertEquals(0f, character.velocity.length(), 0f);
    }

    /**
     * ⚠️ <b>A velocity and a suggested mode last the tick they were given for</b>, like everything
     * else in the intent. Latched, a path follower that stopped asking would keep the body going
     * for ever, and a suggestion would be a standing order.
     */
    @Test
    void aVelocityAndASuggestionLastOneTick() {
        body.addComponent(mover);
        mover.setVelocityInput(new Vector3f(2f, 0f, 0f));
        mover.setSuggestedMovementMode("es:flying");
        var first = mover.consumeInput();
        assertEquals(com.lowdragmc.entitystudio.core.movement.MoveInputType.VELOCITY, first.moveInputType);
        assertEquals("es:flying", first.suggestedMovementMode);

        var second = mover.consumeInput();
        assertEquals(
                com.lowdragmc.entitystudio.core.movement.MoveInputType.DIRECTIONAL_INTENT,
                second.moveInputType,
                "the velocity was not asked for again");
        assertEquals(0f, second.intent.length(), 0f);
        assertEquals("", second.suggestedMovementMode, "nor the mode");
    }

    private static float forwardOf(com.lowdragmc.entitystudio.core.movement.MoveIntent intent) {
        var character = intent.peek(com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.TYPE);
        return character == null ? 0f : character.forward;
    }

    /**
     * ⭐ <b>A lock takes the walk and not the shove.</b> Unreal needs a {@code bForce} flag on
     * {@code AddMovementInput} because a forced push goes through the same funnel there; here a
     * conveyor, a wind volume or a knockback is a <b>layered move</b>, which never touches this
     * method — so the same guarantee falls out of the architecture instead of out of a parameter.
     *
     * <p>Asserted rather than assumed, because "the lock does not eat a knockback" is the kind of
     * thing that is true by accident until somebody routes a shove through the input vector.
     */
    @Test
    void aLockTakesTheWalkAndNotTheShove() {
        body.addComponent(mover);
        body.addComponent(controller);
        controller.setIgnoreMoveInput(true);

        mover.state()
                .layered
                .add(com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.push(
                        new Vector3f(0f, 0f, 8f),
                        1f,
                        com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.OVERRIDE_VELOCITY));
        var proposed = new com.lowdragmc.entitystudio.core.movement.ProposedMove();
        var input = new com.lowdragmc.entitystudio.core.movement.MoveInput();
        input.dt = 0.05f;
        mover.state()
                .layered
                .generate(
                        mover.state(),
                        input,
                        new com.lowdragmc.entitystudio.core.movement.MoveEnv(),
                        new com.lowdragmc.entitystudio.core.movement.SharedSettings(),
                        new com.lowdragmc.entitystudio.core.movement.MovementMixer(),
                        proposed);

        assertEquals(8f, proposed.velocity.z, 1e-4f, "the shove is a layered move and the lock never sees it");
        mover.addInputVector(0f, 0f, 1f);
        assertEquals(0f, pushed(), 1e-4f, "while the walk it does see is still refused");
    }
}
