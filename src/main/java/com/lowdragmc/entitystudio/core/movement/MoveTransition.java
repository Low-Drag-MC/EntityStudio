package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * A rule that changes the mode — Unreal Mover's {@code UBaseMovementModeTransition}
 * ({@code MovementModeTransition.h:37-94}), and a base class for the same reason that one is: the
 * two flags every transition carries are authored per instance.
 *
 * <p>A mode switches itself when only it could know: walking is what discovers it has walked off a
 * ledge, and swimming is what discovers the water ended. Those stay in the mode
 * ({@link ProposedMove#requestMode}).
 *
 * <p>This is the other kind — a rule, and one that does not live in the modes it interrupts. "Deep
 * enough water means swim" is true while walking, while falling and while gliding, none of which has
 * any business knowing what water is. It belongs either to <b>one mode</b>, asked only while that
 * mode runs (Unreal's {@code UBaseMovementMode::Transitions}), or to <b>no mode</b>, asked whatever
 * is running (the state machine's global transitions) — see {@link ModeTable#transition} for both.
 * The character puts every one of its rules on the modes it may interrupt, because which modes a
 * rule is on is how Unreal says which rule wins ({@code MovementModes.character}).
 *
 * <p><b>Evaluated before the mode runs</b>, once per slice of the tick: the mode's own first, then
 * the global ones, the first that names a mode winning — Unreal's order
 * ({@code MovementModeStateMachine.cpp:405-440}). ⚠️ <b>Before the mode generates its move, where
 * Unreal evaluates after</b> and hands the rule the proposed move. Generating is not free of
 * consequences here: a layered move that ended is collected with its finish velocity, one that
 * begins fires its {@code onStart} and samples the world, and the platform's carry is spent — each
 * once per tick. Evaluated afterwards, a rule that fired would throw the slice away with all of that
 * in it. The price is Unreal's extra argument: no rule here can read the proposed move.
 *
 * <p>Same two constraints as {@link MovementMode}: it reads only its arguments and its own authored
 * numbers — no world, no clock, no executor, because the whole tick has to be replayable — and it
 * keeps no per-mover state, which the same guard enforces by requiring every field to be annotated.
 */
public abstract class MoveTransition {

    /**
     * <b>Whether this rule may send the body into the mode it is already in</b> — Unreal's
     * {@code bAllowModeReentry} ({@code MovementModeTransition.h:78-81}).
     *
     * <p>Off, a rule naming the running mode is simply not a match, and the rules after it are
     * still asked. On, it fires: {@link #onTrigger} runs, the slice is handed back unspent, and the
     * mode is left and entered again — {@code onExit} and {@code onEnter} both run, which is how a
     * mode is told to start over.
     *
     * <p>⚠️ The hooks are the header's word for it ("reenter a mode"). The 5.8 state machine queues
     * the transition's destination without its re-enter flag ({@code MovementModeStateMachine.cpp:416,
     * 464} into {@code QueueNextMode}'s default), so there the rule fires and the mode is <i>not</i>
     * re-entered — the name and the behaviour disagree, and this follows the name.
     */
    @Configurable(name = "es.movement.transition.allow_mode_reentry",
            tips = "es.movement.transition.allow_mode_reentry.tips")
    public boolean allowModeReentry = false;

    /**
     * <b>Whether this rule is only asked on the tick's first slice</b> — Unreal's
     * {@code bFirstSubStepOnly} ({@code MovementModeTransition.h:83-89}): "modes reached after
     * transitions or mode changes in the current update will not consider this transition".
     *
     * <p>What makes a re-entering rule safe to leave on: without it, a rule that always fires into
     * the running mode would be asked again on the slice it handed back, and again, until the
     * solver's mode-change cap stopped the tick.
     *
     * <p>⚠️ Honoured on global rules too. Unreal checks it only on a mode's own
     * ({@code MovementModeStateMachine.cpp:410}); its global loop asks every rule on every slice,
     * whatever the flag says. The flag's description draws no such line, so this follows the
     * description.
     */
    @Configurable(name = "es.movement.transition.first_substep_only",
            tips = "es.movement.transition.first_substep_only.tips")
    public boolean firstSubStepOnly = false;

    /** Namespaced id. Used as the key its authored numbers are stored under. */
    public abstract String id();

    /**
     * <b>Which bundles of authored numbers this rule reads</b> — Unreal's
     * {@code UBaseMovementModeTransition::SharedSettingsClasses} ({@code MovementModeTransition.h:74-76}).
     *
     * <p>A transition declares them on the same terms a mode does, and for the same reason: "you are
     * deep enough to swim" and "this is how you swim" are one feature and one set of numbers, so the
     * depth belongs beside the swim speed rather than on the rule that reads it.
     */
    public java.util.List<MovementSettingsType<?>> sharedSettingsClasses() {
        return java.util.List.of();
    }

    /**
     * @return the mode this rule wants running instead, or null to leave the decision alone. Naming
     *         one this mover's table does not have is the same as null — a rule may be written once
     *         and used by movers that lack the destination. Naming the running mode is a match only
     *         when {@link #allowModeReentry}.
     */
    @Nullable
    public abstract String evaluate(MoveState state, MoveInput input, MoveEnv env,
                                    SharedSettings settings);

    /** Called immediately before the switch this rule caused — Unreal's {@code Trigger}. */
    public void onTrigger(MoveState state, String from, String to) {
    }

    /**
     * This rule was added to a mover — Unreal's {@code OnRegistered}. Called once per mover it is
     * put on, when the mover's table is built or the rule is added to a running one.
     */
    public void onRegistered() {
    }

    /** This rule was taken off a mover — Unreal's {@code OnUnregistered}. */
    public void onUnregistered() {
    }
}
