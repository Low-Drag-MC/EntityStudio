package com.lowdragmc.entitystudio.core.combo;

/**
 * <b>What a move does with its own key pressed after its windows</b> (doc 57 §11.16) — {@link ComboMove#latePress}. Its
 * own keys are the ones its own ways on take and the one the entry starts it with; "after" is once every window of those
 * ways has closed and its cancel point has passed. Before that, a press no window of its own takes is nothing, whatever
 * this says. A press of another key is another string's, at the cancel point, as ever.
 */
public enum ComboLatePress {
    /** Nothing: the move plays out. A press after its windows is nothing, as one before them is. */
    NOTHING,
    /** The entry's way for the press: the chain starts over. */
    ENTRY,
    /** The move starts over. */
    SELF
}
