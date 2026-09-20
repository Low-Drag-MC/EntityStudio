package com.lowdragmc.entitystudio.runtime.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * <b>The look and move locks, as counters</b> — Unreal's {@code AController} flags, whose whole
 * content is the arithmetic ({@code Controller.cpp:185-203}).
 *
 * <p>{@code MovementGameTest} proves the move lock's <i>effect</i> through a real body; this proves
 * the counting, which is the part that has no world in it. ⚠️ The look half has no effect test at
 * all — what it gates is a client mixin at the point the mouse becomes a turn — so this is the only
 * thing holding it, which is worth knowing when reading it.
 */
class InputLockTest {

    private final CharacterMovementComponent mover = new CharacterMovementComponent();

    @Test
    void aFreshMoverIgnoresNothing() {
        assertFalse(mover.isMoveInputIgnored());
        assertFalse(mover.isLookInputIgnored());
    }

    @Test
    void theLooksLocksStackAndBothHaveToBeReleased() {
        mover.setIgnoreLookInput(true);
        mover.setIgnoreLookInput(true);
        assertTrue(mover.isLookInputIgnored());

        mover.setIgnoreLookInput(false);
        assertTrue(mover.isLookInputIgnored(), "one released of two is still held");

        mover.setIgnoreLookInput(false);
        assertFalse(mover.isLookInputIgnored());
    }

    /**
     * ⚠️ The clamp at zero, which is what stops an over-release from being a credit. Without it,
     * two stray {@code false}s make the next lock take three calls to undo — and the symptom is a
     * camera that will not lock, in a system whose whole job is locking it.
     */
    @Test
    void releasingMoreThanWasTakenDoesNotBankCredit() {
        mover.setIgnoreLookInput(false);
        mover.setIgnoreLookInput(false);
        mover.setIgnoreLookInput(true);
        assertTrue(mover.isLookInputIgnored(), "one lock still locks, however many releases came first");

        mover.setIgnoreMoveInput(false);
        mover.setIgnoreMoveInput(true);
        assertTrue(mover.isMoveInputIgnored());
    }

    @Test
    void aResetUndoesEveryLockOfThatKindAndLeavesTheOtherAlone() {
        mover.setIgnoreLookInput(true);
        mover.setIgnoreLookInput(true);
        mover.setIgnoreMoveInput(true);

        mover.resetIgnoreLookInput();
        assertFalse(mover.isLookInputIgnored(), "both look locks released at once");
        assertTrue(mover.isMoveInputIgnored(), "and the move lock is untouched — they are separate");

        mover.resetIgnoreMoveInput();
        assertFalse(mover.isMoveInputIgnored());
    }

    @Test
    void resetIgnoreInputFlagsReleasesBoth() {
        mover.setIgnoreLookInput(true);
        mover.setIgnoreLookInput(true);
        mover.setIgnoreMoveInput(true);
        mover.setIgnoreMoveInput(true);

        mover.resetIgnoreInputFlags();

        assertFalse(mover.isLookInputIgnored());
        assertFalse(mover.isMoveInputIgnored());
    }

    /**
     * ⚠️ Engaging the move lock drops what has already been pushed this tick. Unreal needs no
     * equivalent because its input is consumed every frame; ours accumulates until the solver takes
     * it, so a vector pushed a moment before the lock would arrive after it.
     */
    @Test
    void lockingMovementDropsAPushThatWasAlreadyMade() {
        mover.addInputVector(0f, 0f, 1f);
        mover.setIgnoreMoveInput(true);
        mover.addInputVector(0f, 0f, 1f);   // and refuses the next one

        assertEquals(0f, mover.requestedMove(new org.joml.Vector3f()).length(), 1e-4f);
    }
}
