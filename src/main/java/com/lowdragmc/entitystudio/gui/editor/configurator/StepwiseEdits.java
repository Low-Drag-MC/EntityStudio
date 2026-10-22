package com.lowdragmc.entitystudio.gui.editor.configurator;

/**
 * <b>A row whose edits are separate steps</b> — a row that is a small editor of its own (a curve drawn in place), whose every
 * gesture Unreal makes a transaction of its own ("Move Keys", "Add Key", "Delete Keys", {@code SCurveEditor.cpp}).
 *
 * <p>A panel that records a row's changes merges the changes one row makes in a row into one undo step — right for a number
 * typed digit by digit, wrong here: three keys added and one deleted would be one step, and one undo would take all four
 * back. Such a panel asks this instead of using the row itself as what the changes belong to.
 */
public interface StepwiseEdits {

    /**
     * What the row's latest change belongs to: equal for every change of one gesture (a drag's moves are one step), different
     * from one gesture to the next.
     */
    Object editStep();
}
