package com.lowdragmc.entitystudio.core.movement;

/**
 * The last say over a slice's proposal before it is executed — Unreal's {@code FMover_ProcessGeneratedMovement}:
 * "broadcast after proposed movement has been generated … allows for final modifications to proposed movement before
 * it's executed". Called once per slice, after the mode and the layered moves have proposed and been mixed and a
 * finished move's finish velocity has been applied, and before the platform's carry, the plane constraint and the
 * mode's execution. Bound with {@code MovementComponent.bindProcessGeneratedMovement}.
 *
 * <p>Inside the simulation, so it runs again whenever a correction replays the slice: like a mode, it must be a
 * function of what it is handed. Reading the world, the clock or anything outside {@code state} and {@code slice}
 * answers differently on the replay, and the two ends disagree about a move neither can see the cause of.
 */
@FunctionalInterface
public interface ProcessGeneratedMovement {

    /**
     * @param state    the state the slice started from — Unreal's {@code StartState}
     * @param slice    the input for this slice, whose {@code dt} is its length
     * @param proposed the proposal about to be executed; change it in place, its {@code velocity} and {@code delta}
     *     both, since the mode sweeps the one and keeps the other
     */
    void process(MoveState state, MoveInput slice, ProposedMove proposed);
}
