package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import org.joml.Vector3f;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.FlyingMode;
import com.lowdragmc.entitystudio.core.movement.modes.GlidingMode;
import com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterClimbableTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFlightTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterGlideTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.LevitationTransition;

/**
 * <b>Something with legs, a floor, and modes.</b> The level a walking creature is.
 *
 * <p>Mover 2.0's {@code UCharacterMoverComponent} — its only subclass of the mover, and like it,
 * this adds no simulation of its own. What it contributes is which modes exist, the questions that
 * only make sense once there are legs ({@link #jumpCount()}), and the presses gameplay makes rather
 * than steers. The numbers live on the modes and in {@link com.lowdragmc.entitystudio.core.movement.SharedSettings};
 * this class used to declare five of them a second time and copy them across, which meant a profile
 * and an inspector could each believe they owned the walk speed.
 *
 * <p><b>Extending it is {@link #buildModes} and nothing else.</b> A dragon that glides overrides
 * that one method, adds its mode to the table, and is done — no id budget, no central switch, no
 * edits to this class. That is the difference from {@code MOVE_Custom}, and the reason Unreal's own
 * successor (Mover 2.0) is shaped this way.
 */
public class CharacterMovementComponent extends MovementComponent implements CharacterMovementView {

    @Override
    public String type() {
        return "character_movement";
    }

    /**
     * <b>Everything a vanilla player can do with its legs</b> — walk, fall, swim, climb, fly and
     * glide.
     *
     * <p>Override, call {@code super}, and add. Replacing an id is also allowed — a dragon can make
     * {@code es:gliding} mean something of its own without any of its callers knowing. A fresh
     * instance per mover, not a shared singleton, so the numbers on them are this creature's.
     *
     * <p>The rules are <b>transitions</b> rather than lines in each mode, which is what makes the
     * paragraph above true: a subclass that replaces {@code es:falling} inherits "deep water means
     * swim" without knowing the rule exists, and so does a mode written next year. Written into
     * walking and falling instead, each rule would apply to exactly the modes that happened to be
     * here on the day it was written — and there are five rules now, so that would be thirty places
     * to keep in step.
     */
    @Override
    protected ModeTable buildModes(ModeTable table) {
        return table
                .put(new WalkingMode())
                .put(new FallingMode())
                .put(new SwimmingMode())
                .put(new ClimbingMode())
                .put(new FlyingMode())
                .put(new GlidingMode())
                // ⚠️ ORDER IS PRIORITY, and it is vanilla's. LivingEntity.travel branches on water,
                // then lava, then an open elytra, then everything else — and inside that last branch
                // the climbable clamp runs first and levitation overwrites it — while creative
                // flight sits above the lot by turning off isAffectedByFluids and clearing the
                // fall-flying flag on its way past. Five rules in one order says here what vanilla
                // says in five places.
                .transition(new EnterFlightTransition())
                .transition(new EnterFluidTransition())
                .transition(new EnterGlideTransition())
                .transition(new LevitationTransition())
                .transition(new EnterClimbableTransition())
                .starting(MovementModes.FALLING);   // start airborne; the first tick finds the floor
    }

    // ---- jump, which is the one thing gameplay presses rather than steers ----

    public void setJumpHeld(boolean held) {
        setIntentFlag(MoveFlags.JUMP, held);
    }

    public void setSprinting(boolean sprinting) {
        setIntentFlag(MoveFlags.SPRINT, sprinting);
    }

    public void setSneaking(boolean sneaking) {
        setIntentFlag(MoveFlags.SNEAK, sneaking);
    }

    public int jumpCount() {
        return state.block(CharacterMoveBlock.TYPE).jumpCount;
    }

    /**
     * What a thing with legs is doing with them, read off the state the solver wrote.
     *
     * <p>The modes first: a body on a wing or under water is shaped by that whatever its legs say.
     * Then the legs — prone beats crouch, the same order {@code CharacterMoveBlock.observeInput}
     * applies the speed multipliers in. This is the <i>request</i>; whether there is room for it is
     * {@code MovementComponent}'s to decide.
     */
    @Override
    protected com.lowdragmc.entitystudio.core.movement.Stance requestedStance() {
        var mode = modes().get(state.modeId);
        if (mode != null) {
            if (mode.isGliding()) {
                return com.lowdragmc.entitystudio.core.movement.Stance.GLIDING;
            }
            if (mode.isSwimming()) {
                return com.lowdragmc.entitystudio.core.movement.Stance.SWIMMING;
            }
        }
        var legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            if (legs.prone) {
                return com.lowdragmc.entitystudio.core.movement.Stance.PRONE;
            }
            if (legs.crouching) {
                return com.lowdragmc.entitystudio.core.movement.Stance.CROUCHING;
            }
        }
        return com.lowdragmc.entitystudio.core.movement.Stance.STANDING;
    }

    // ---- CharacterMovementView: the questions only a thing with legs has ----

    /**
     * Standing on something walkable.
     *
     * <p>{@code peek} rather than {@code block}, so asking does not allocate the block on a mover
     * that happens never to have touched the ground.
     */
    @Override
    public boolean isGrounded() {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.grounded;
    }

    @Override
    public boolean isFalling() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isFalling();
    }

    @Override
    public boolean isSwimming() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isSwimming();
    }

    @Override
    public boolean isFlying() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isFlying();
    }

    @Override
    public boolean isGliding() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isGliding();
    }

    /**
     * Asked of the <b>mode</b>, not of {@code MoveEnv.climbable}.
     *
     * <p>The same reason {@link #isSwimming()} is: a mover whose table replaces {@code es:climbing}
     * with something of its own still answers yes, and a mover with no climbing mode at all answers
     * no even while standing in a ladder — which is the truth, because it is not climbing it.</p>
     */
    @Override
    public boolean isClimbing() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isClimbing();
    }

    /**
     * The stance, read from the state the solver wrote — <b>not</b> from the intent accumulator.
     *
     * <p>Reading the pending flags instead would answer for the copy that is being steered and
     * answer "no" on every other client, which is precisely the copy that needs to animate it.
     */
    @Override
    public boolean isCrouching() {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.crouching;
    }

    @Override
    public boolean isSprinting() {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.sprinting;
    }

    /** Straight up when there is no floor state to read — see {@link #isGrounded()}. */
    @Override
    public Vector3f groundNormal(Vector3f dest) {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs == null ? dest.set(0f, 1f, 0f) : dest.set(legs.groundNormal);
    }
}
