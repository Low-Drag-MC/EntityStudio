package com.lowdragmc.entitystudio.core.combo;

/**
 * When a link's input takes it (doc 57 §11.3): as the input goes down, as it comes up, or while it is held as the
 * link's window is open. Ours: Unreal's Gameplay Ability System has no combo system.
 *
 * <p>A gameplay event is a press and nothing else — it has no release and is never held — so only a {@link #PRESS} link
 * answers one. The other two answer the input tags a body is told of ({@code AbilitySystemComponent
 * .abilityInputTagReleased}, {@code isInputTagHeld}).
 */
public enum ComboTiming {
    /** As the input goes down — what every link was before there were others. */
    PRESS,
    /**
     * As the input comes up, held for at least the link's {@link ComboLink#minHeldSeconds} — a charge let go of. A
     * move's release links are tried in the graph's order, so the longest charge goes first.
     */
    RELEASE,
    /**
     * While the input is held as the link's window is open — held through the move, the combo goes on by itself. Never
     * from the entry: a hold from nothing is a press.
     */
    HOLD
}
