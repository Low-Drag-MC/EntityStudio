package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A rule that changes the mode — Unreal Mover's {@code UBaseMovementModeTransition}, and a base class for the same
 * reason: the two flags every transition carries are authored per instance.
 *
 * <p>A mode switches itself when only it could know — walking discovers it walked off a ledge, swimming that the
 * water ended ({@link ProposedMove#requestMode}). This is the other kind: a rule that does not live in the modes it
 * interrupts. "Deep enough water means swim" holds while walking, falling and gliding, none of which should know
 * what water is. It belongs to one mode, asked only while that mode runs (Unreal's
 * {@code UBaseMovementMode::Transitions}), or to no mode, asked whatever runs (the state machine's global
 * transitions) — see {@link ModeTable#transition} for both. The character puts every rule on the modes it may
 * interrupt, because which modes a rule is on is how Unreal says which rule wins ({@code MovementModes.character}).
 *
 * <p>Evaluated once per slice, the mode's own first, then the global ones, the first that names a mode winning —
 * Unreal's order. But before the mode generates its move, where Unreal evaluates after and hands the rule the
 * proposed move: generating has consequences here (a layered move that ended is collected with its finish velocity,
 * one that begins fires {@code onStart} and samples the world, the platform's carry is spent, each once per tick),
 * and a rule firing afterwards would throw the slice away with all of that in it. The price is Unreal's extra
 * argument: no rule here can read the proposed move.
 *
 * <p>Same two constraints as {@link MovementMode}: it reads only its arguments and its own authored numbers (no
 * world, clock or executor, since the tick has to be replayable), and it keeps no per-mover state, enforced by the
 * same guard requiring every field to be annotated.
 */
public abstract class MoveTransition {

    /**
     * Whether this rule may send the body into the mode it is already in — Unreal's {@code bAllowModeReentry}.
     *
     * <p>Off, a rule naming the running mode is not a match, and the rules after it are still asked. On, it fires:
     * {@link #onTrigger} runs, the slice is handed back unspent, and the mode is left and entered again
     * ({@code onExit} and {@code onEnter} both run), which is how a mode is told to start over.
     *
     * <p>The hooks follow the header's word ("reenter a mode"). Unreal 5.8's state machine queues the destination
     * without its re-enter flag ({@code QueueNextMode}'s default), so there the rule fires and the mode is not
     * re-entered: name and behaviour disagree, and this follows the name.
     */
    @Configurable(
            name = "es.movement.transition.allow_mode_reentry",
            tips = "es.movement.transition.allow_mode_reentry.tips")
    public boolean allowModeReentry = false;

    /**
     * Whether this rule is only asked on the tick's first slice — Unreal's {@code bFirstSubStepOnly}: "modes reached
     * after transitions or mode changes in the current update will not consider this transition". What makes a
     * re-entering rule safe to leave on: without it, a rule that always fires into the running mode would be asked
     * again on the slice it handed back, and again, until the solver's mode-change cap stopped the tick.
     *
     * <p>Honoured on global rules too. Unreal checks it only on a mode's own; its global loop asks every rule on every
     * slice whatever the flag says. The flag's description draws no such line, so this follows the description.
     */
    @Configurable(
            name = "es.movement.transition.first_substep_only",
            tips = "es.movement.transition.first_substep_only.tips")
    public boolean firstSubStepOnly = false;

    /** Namespaced id. Used as the key its authored numbers are stored under. */
    public abstract String id();

    /**
     * A rule's name in the lang file: {@code es:leave_ground} → {@code es.movement_transition.es_leave_ground}. Built
     * from the id, as a mode's is ({@link MovementModes#labelKey}), so another mod's rule gets a key of its own under
     * its own namespace: {@code mymod:enter_vent} → {@code mymod.movement_transition.enter_vent}.
     */
    public static String labelKey(String id) {
        return MovementModes.langKey("movement_transition", id);
    }

    /**
     * Which bundles of authored numbers this rule reads — Unreal's
     * {@code UBaseMovementModeTransition::SharedSettingsClasses}. Declared on the same terms as a mode's: "deep enough
     * to swim" and "this is how you swim" are one feature and one set of numbers, so the depth belongs beside the swim
     * speed rather than on the rule that reads it.
     */
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of();
    }

    /**
     * @return the mode this rule wants running instead, or null to leave the decision alone. Naming one this mover's
     *     table does not have is the same as null, so a rule may be written once and used by movers that lack the
     *     destination. Naming the running mode is a match only when {@link #allowModeReentry}.
     */
    @Nullable
    public abstract String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings);

    /** Called immediately before the switch this rule caused — Unreal's {@code Trigger}. */
    public void onTrigger(MoveState state, String from, String to) {}

    /**
     * This rule was added to a mover — Unreal's {@code OnRegistered}. Once per mover it is put on, when the mover's
     * table is built or the rule is added to a running one.
     */
    public void onRegistered() {}

    /** This rule was taken off a mover — Unreal's {@code OnUnregistered}. */
    public void onUnregistered() {}
}
