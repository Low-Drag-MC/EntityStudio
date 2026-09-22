package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;

/**
 * A rule that changes the mode <b>without belonging to any mode</b> — Unreal Mover's
 * {@code UBaseMovementModeTransition}.
 *
 * <p>A mode switches itself when only it could know: walking is what discovers it has walked off a
 * ledge, and swimming is what discovers the water ended. Those stay in the mode
 * ({@link ProposedMove#requestMode}).
 *
 * <p>This is the other kind — a rule that holds <b>whatever mode is running</b>. "Deep enough water
 * means swim" is true while walking, while falling, and while gliding, and none of those has any
 * business knowing what water is. Writing it into each of them means writing it three times and
 * forgetting it the fourth, and the fourth mode's bug is silent: it simply does not swim.
 *
 * <p><b>Evaluated before the mode runs</b>, once per slice of the tick, so a rule that fires costs
 * the mode it interrupts nothing.
 *
 * <p>Same two constraints as {@link MovementMode}: it reads only its arguments and its own authored
 * numbers — no world, no clock, no executor, because the whole tick has to be replayable — and it
 * keeps no per-mover state, which the same guard enforces by requiring every field to be annotated.
 */
public interface MoveTransition {

    /** Namespaced id. Used as the key its authored numbers are stored under. */
    String id();

    /**
     * <b>Which bundles of authored numbers this rule reads</b> — Unreal's
     * {@code UBaseMovementModeTransition::SharedSettingsClasses} ({@code MovementModeTransition.h:74-76}).
     *
     * <p>A transition declares them on the same terms a mode does, and for the same reason: "you are
     * deep enough to swim" and "this is how you swim" are one feature and one set of numbers, so the
     * depth belongs beside the swim speed rather than on the rule that reads it.
     */
    default java.util.List<MovementSettingsType<?>> sharedSettingsClasses() {
        return java.util.List.of();
    }

    /**
     * @return the mode this rule wants running instead, or null to leave the decision alone.
     *         Naming the mode already running, or one this mover's table does not have, is the same
     *         as null — a rule may be written once and used by movers that lack the destination.
     */
    @Nullable
    String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings);

    /** Called immediately before the switch this rule caused. */
    default void onTrigger(MoveState state, String from, String to) {
    }
}
