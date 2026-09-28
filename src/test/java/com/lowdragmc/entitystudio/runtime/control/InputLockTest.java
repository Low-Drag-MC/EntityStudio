package com.lowdragmc.entitystudio.runtime.control;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * <b>The look and move locks, as counters</b> — Unreal's {@code AController} flags, whose whole
 * content is the arithmetic ({@code Controller.cpp:185-203}).
 *
 * <p>{@code MovementGameTest} proves the move lock's <i>effect</i> through a real body; this proves
 * the counting, which is the part that has no world in it. ⚠️ The look half has no effect test at
 * all — what it gates is {@code addYawInput} and a client mixin, both at the point a mouse movement
 * becomes a turn — so this is the only thing holding it, which is worth knowing when reading it.
 *
 * <p>⚠️⚠️ <b>This used to live in {@code runtime.movement} and call these on the mover.</b> They are
 * the controller's in Unreal and they are the controller's here now; the move that made this file
 * change packages is the whole point of {@link ControllerComponent}.
 */
class InputLockTest {

    private final ControllerComponent controller = new ControllerComponent();

    @Test
    void aFreshControllerIgnoresNothing() {
        assertFalse(controller.isMoveInputIgnored());
        assertFalse(controller.isLookInputIgnored());
    }

    @Test
    void theLookLocksStackAndBothHaveToBeReleased() {
        controller.setIgnoreLookInput(true);
        controller.setIgnoreLookInput(true);
        assertTrue(controller.isLookInputIgnored());

        controller.setIgnoreLookInput(false);
        assertTrue(controller.isLookInputIgnored(), "one released of two is still held");

        controller.setIgnoreLookInput(false);
        assertFalse(controller.isLookInputIgnored());
    }

    /**
     * ⚠️ <b>The same for move, spelled out rather than assumed from the look one.</b> A mutation
     * sweep found this missing: {@code setIgnoreMoveInput} could be rewritten as a plain boolean and
     * every unit test stayed green, because the only stacking case named the <i>look</i> lock. The
     * two are separate fields with separate call sites and nothing makes them agree.
     */
    @Test
    void theMoveLocksStackTheSameWay() {
        controller.setIgnoreMoveInput(true);
        controller.setIgnoreMoveInput(true);
        assertTrue(controller.isMoveInputIgnored());

        controller.setIgnoreMoveInput(false);
        assertTrue(controller.isMoveInputIgnored(), "one released of two is still held");

        controller.setIgnoreMoveInput(false);
        assertFalse(controller.isMoveInputIgnored());
    }

    /**
     * ⚠️ The clamp at zero, which is what stops an over-release from being a credit. Without it,
     * two stray {@code false}s make the next lock take three calls to undo — and the symptom is a
     * camera that will not lock, in a system whose whole job is locking it.
     */
    @Test
    void releasingMoreThanWasTakenDoesNotBankCredit() {
        controller.setIgnoreLookInput(false);
        controller.setIgnoreLookInput(false);
        controller.setIgnoreLookInput(true);
        assertTrue(controller.isLookInputIgnored(),
                "one lock still locks, however many releases came first");

        controller.setIgnoreMoveInput(false);
        controller.setIgnoreMoveInput(true);
        assertTrue(controller.isMoveInputIgnored());
    }

    @Test
    void aResetUndoesEveryLockOfThatKindAndLeavesTheOtherAlone() {
        controller.setIgnoreLookInput(true);
        controller.setIgnoreLookInput(true);
        controller.setIgnoreMoveInput(true);

        controller.resetIgnoreLookInput();
        assertFalse(controller.isLookInputIgnored(), "both look locks released at once");
        assertTrue(controller.isMoveInputIgnored(),
                "and the move lock is untouched — they are separate");

        controller.resetIgnoreMoveInput();
        assertFalse(controller.isMoveInputIgnored());
    }

    @Test
    void resetIgnoreInputFlagsReleasesBoth() {
        controller.setIgnoreLookInput(true);
        controller.setIgnoreLookInput(true);
        controller.setIgnoreMoveInput(true);
        controller.setIgnoreMoveInput(true);

        controller.resetIgnoreInputFlags();

        assertFalse(controller.isLookInputIgnored());
        assertFalse(controller.isMoveInputIgnored());
    }

    /**
     * <b>The client calls land on the same counters</b> — {@code ClientIgnoreLookInput} is
     * {@code SetIgnoreLookInput} with a wire in front of it, and this is the "without a wire" half: a
     * controller on no body is steered by no player, so each is taken where it is called, never sent.
     */
    @Test
    void theClientCallsTakeTheSameLocks() {
        assertTrue(controller.clientIgnoreLookInput(true), "taken, with no player to send it to");
        assertTrue(controller.isLookInputIgnored());

        controller.clientIgnoreMoveInput(true);
        assertTrue(controller.isMoveInputIgnored());

        controller.clientResetIgnoreInputFlags();
        assertFalse(controller.isLookInputIgnored());
        assertFalse(controller.isMoveInputIgnored());
    }

    /**
     * <b>What the client calls send lands on the right counter</b> — each remote call by the name the client calls
     * send it under, each onto its own lock. The calls above never send on a body no player steers, so the
     * declarations are reached here directly.
     *
     * <p>⚠️ Reachable because a component with no entity behind it is the standalone case and {@code ESRpc} runs
     * every kind locally there ("the editor, a test's stub"). So this covers the declaration, the argument decode
     * and the dispatch — everything except the hop, which is {@code ESRpc}'s own and tested with it.
     * {@code ControllerGameTest} pins that the declared kind really is {@code CLIENT}, because nothing here could
     * tell.
     */
    @Test
    void eachRemoteCallTakesItsOwnLock() {
        assertTrue(controller.rpc(ControllerComponent.IGNORE_MOVE, true), "ran, with nothing to send it to");
        assertTrue(controller.isMoveInputIgnored(), "ignore_move is the walk's");
        assertFalse(controller.isLookInputIgnored(), "and not the view's");

        controller.rpc(ControllerComponent.IGNORE_LOOK, true);
        assertTrue(controller.isLookInputIgnored(), "ignore_look is the view's");

        controller.rpc(ControllerComponent.IGNORE_MOVE, false);
        assertFalse(controller.isMoveInputIgnored(), "false gives one back");
        assertTrue(controller.isLookInputIgnored(), "the view's only");

        controller.rpc(ControllerComponent.IGNORE_MOVE, true);
        controller.rpc(ControllerComponent.RESET_IGNORE);
        assertFalse(controller.isLookInputIgnored(), "reset_ignore frees the view");
        assertFalse(controller.isMoveInputIgnored(), "and the walk");
    }

    /**
     * ⚠️ Taking the prefab off releases what it was holding. A controller that went away mid-lock
     * would leave a body unable to walk with the only object that could free it gone — Unreal's
     * {@code UnPossess}, after which the pawn asks a null controller and is not ignored.
     */
    @Test
    void aControllerThatStopsRunningIsNotStillHoldingTheControls() {
        controller.setIgnoreLookInput(true);
        controller.setIgnoreMoveInput(true);

        controller.onDisable();

        assertFalse(controller.isLookInputIgnored());
        assertFalse(controller.isMoveInputIgnored());
    }
}
