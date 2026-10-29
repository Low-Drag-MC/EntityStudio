package com.lowdragmc.entitystudio.core.combo;

/**
 * <b>Start the combo at this move</b> — what an activation asked for by move rather than by press carries, as its event's
 * optional object ({@code tryActivateComboAt}): on the activation itself, so it lasts as long as the activation does — a
 * start that waits for a window, one sent to the other side — where a value handed over beside it would be gone.
 *
 * @param move the move's name in the combo graph
 */
public record ComboStart(String move) {

    public ComboStart {
        move = move == null ? "" : move;
    }
}
