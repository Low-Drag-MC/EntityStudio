package com.lowdragmc.entitystudio.runtime.control;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * The look and move locks, as counters — Unreal's {@code AController} {@code IgnoreMoveInput} /
 * {@code IgnoreLookInput}, whose whole content is the arithmetic in {@code SetIgnoreLookInput} and its siblings.
 *
 * <p>{@code MovementGameTest} proves the move lock's effect through a real body, and {@code ControllerGameTest} the
 * look lock's on {@code addYawInput}; the vanilla-mouse check in {@code MouseHandlerMixin} has no effect test. This
 * proves the counting, which is the part that has no world in it.
 *
 * <p>The locks are the controller's, as in Unreal, not the mover's (they used to be), which is the point of
 * {@link ControllerComponent}.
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
     * The same for move, spelled out rather than assumed from the look one: the two are separate fields with
     * separate call sites and nothing makes them agree. Without this, {@code setIgnoreMoveInput} rewritten as a plain
     * boolean kept every unit test green.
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
     * The clamp at zero, which is what stops an over-release from being a credit. Without it, two stray
     * {@code false}s make the next lock take three calls to undo — and the symptom is a camera that will not lock.
     */
    @Test
    void releasingMoreThanWasTakenDoesNotBankCredit() {
        controller.setIgnoreLookInput(false);
        controller.setIgnoreLookInput(false);
        controller.setIgnoreLookInput(true);
        assertTrue(controller.isLookInputIgnored(), "one lock still locks, however many releases came first");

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
        assertTrue(controller.isMoveInputIgnored(), "and the move lock is untouched — they are separate");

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
     * The client calls land on the same counters: {@code ClientIgnoreLookInput} is {@code SetIgnoreLookInput} with a
     * wire in front of it, and this is the "without a wire" half — a controller on no body is on no player's, so each
     * is taken where it is called, never sent.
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
     * What the client calls send lands on the right counter — each remote call by the name the client calls send it
     * under, each onto its own lock. The calls above never send for a controller on no player, so the declarations are
     * reached here directly.
     *
     * <p>Reachable because a component with no entity behind it is the standalone case and {@code ESRpc} runs every
     * kind locally there. So this covers the declaration, the argument decode and the dispatch — everything except the
     * hop, which is {@code ESRpc}'s own and tested with it. {@code ControllerGameTest} pins that the declared kind
     * really is {@code CLIENT}, because nothing here could tell.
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
     * Taking the prefab off releases what it was holding. A controller that went away mid-lock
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
