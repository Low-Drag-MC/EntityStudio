package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * What a combo is told an input did — the tag, how ({@link ComboTiming}), for a release how long it had been held, and
 * whether the tag must be a link's exactly. What the rules decide from ({@link ComboRules#decide}), on the side the
 * input was made and again on the server as the client says it was made.
 *
 * <p>An input tag is taken exactly, as Lyra matches one: {@code input.attack.heavy} is the heavy attack's key, not a
 * kind of {@code input.attack}. A gameplay event is taken by a link of its tag or of one above it, as a trigger is.
 *
 * @param input       the input's tag — an input tag, or the tag of a gameplay event sent as a press
 * @param timing      down, up, or held
 * @param heldSeconds for a release, how long the input was held, by the side that made it; 0 otherwise
 * @param exact       whether only a link of this very tag takes it — an input tag's; a gameplay event's is not
 */
public record ComboPress(GameplayTag input, ComboTiming timing, float heldSeconds, boolean exact) {

    public ComboPress {
        input = input == null ? GameplayTag.NONE : input;
        timing = timing == null ? ComboTiming.PRESS : timing;
        heldSeconds = Float.isFinite(heldSeconds) ? Math.max(0f, heldSeconds) : 0f;
    }

    /** A gameplay event sent as {@code input} — a press, taken by a link of its tag or of one above it. */
    public static ComboPress press(GameplayTag input) {
        return new ComboPress(input, ComboTiming.PRESS, 0f, false);
    }

    /** The input tag {@code input} went down. */
    public static ComboPress inputPressed(GameplayTag input) {
        return new ComboPress(input, ComboTiming.PRESS, 0f, true);
    }

    /** The input tag {@code input} came up after {@code heldSeconds}. */
    public static ComboPress release(GameplayTag input, float heldSeconds) {
        return new ComboPress(input, ComboTiming.RELEASE, heldSeconds, true);
    }

    /** The input tag {@code input} is still down. */
    public static ComboPress held(GameplayTag input) {
        return new ComboPress(input, ComboTiming.HOLD, 0f, true);
    }

    /** Whether a link naming {@code linkInput} takes this tag — the same, or for a gameplay event one under it. */
    public boolean reaches(GameplayTag linkInput) {
        return exact ? input.equals(linkInput) : input.matches(linkInput);
    }
}
