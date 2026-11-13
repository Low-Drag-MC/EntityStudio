package com.lowdragmc.entitystudio.runtime.input;

import java.util.List;

/**
 * Folds a set of triggers into one answer — Unreal's {@code FTriggerStateTracker}.
 *
 * <p>The rules, transcribed from Unreal's comment and {@code GetState()}:
 *
 * <pre>
 *   no triggers at all        → whatever the caller says a bare value means
 *   explicits only            → at least one explicit met
 *   implicits only            → every implicit met
 *   both                      → every implicit met AND at least one explicit met
 *   anything blocking         → nothing fires, whatever the above said
 *   otherwise, anything alive → Ongoing
 * </pre>
 *
 * <p>{@link ActionRuntime} folds each mapping into its own group, keeps the one furthest along
 * ({@link #atLeastAsFarAs}), and folds the action's own triggers on top of that.
 */
public final class TriggerGroup {

    private TriggerState noTriggerState = TriggerState.NONE;
    private boolean evaluatedAny;
    private boolean foundExplicit;
    private boolean foundImplicit;
    private boolean anyExplicitTriggered;
    private boolean allImplicitsTriggered = true;
    private boolean foundActive;
    private boolean blocking;

    /** Back to knowing nothing, before a fold starts. */
    public void reset() {
        noTriggerState = TriggerState.NONE;
        evaluatedAny = false;
        foundExplicit = false;
        foundImplicit = false;
        anyExplicitTriggered = false;
        allImplicitsTriggered = true;
        foundActive = false;
        blocking = false;
        mappingTriggersApplied = false;
    }

    /**
     * What an action with no triggers at all is worth — Unreal's {@code SetStateForNoTriggers}.
     *
     * <p>Set from the modified value: a non-zero value with nothing qualifying it is the trigger, so "map a key and
     * bind Triggered" works with no configuration. Unreal's comment calls this hacky; kept because the alternative,
     * an implicit {@code Down} nobody declared, makes "this action has no triggers" a lie the editor would show.
     */
    public void setStateForNoTriggers(TriggerState state) {
        noTriggerState = state;
    }

    /**
     * Runs one list of triggers and folds their answers in. Every trigger is updated even once something is blocking
     * (see {@link InputTrigger#update}).
     */
    public TriggerState evaluate(
            TriggerContext context, List<InputTrigger> triggers, InputValue value, float deltaSeconds) {
        for (int i = 0; i < triggers.size(); i++) {
            InputTrigger trigger = triggers.get(i);
            evaluatedAny = true;
            TriggerState state = trigger.update(context, value, deltaSeconds);
            trigger.rememberValue(value);

            switch (trigger.kind()) {
                case EXPLICIT -> {
                    foundExplicit = true;
                    anyExplicitTriggered |= state == TriggerState.TRIGGERED;
                    foundActive |= state != TriggerState.NONE;
                }
                case IMPLICIT -> {
                    foundImplicit = true;
                    allImplicitsTriggered &= state == TriggerState.TRIGGERED;
                    foundActive |= state != TriggerState.NONE;
                }
                case BLOCKER -> {
                    // nothing for the positive case; blocks() below is its whole effect
                }
            }
            blocking |= trigger.blocks(state);
        }
        return state();
    }

    /**
     * The fold so far — {@code FTriggerStateTracker::GetState}, with one correction for a list of only blockers.
     *
     * <p>Unreal's {@code (!bFoundExplicit || bAnyExplictTriggered) && bAllImplicitsTriggered} is true for such a list,
     * so an action whose only trigger is a chord blocker fires whenever the blocked condition is absent, even with
     * nothing pressed. Unreal never sees it because it skips mappings whose key produced no event; this runtime
     * evaluates every active mapping every time (a repeated tap must keep counting while nothing is held), so here it
     * would be an action that fires forever. The fix is Unreal's own documented rule, "Implicits == 0, Explicits == 0
     * — always fire, unless value is 0": blockers are neither, so a list of only blockers falls back to what a bare
     * value means.
     */
    public TriggerState state() {
        if (!evaluatedAny) {
            return noTriggerState;
        }
        if (blocking) {
            return TriggerState.NONE;
        }
        if (!foundExplicit && !foundImplicit) {
            return noTriggerState;
        }
        boolean triggered = (!foundExplicit || anyExplicitTriggered) && allImplicitsTriggered;
        if (triggered) {
            return TriggerState.TRIGGERED;
        }
        return foundActive ? TriggerState.ONGOING : TriggerState.NONE;
    }

    /**
     * Whether any of the triggers folded in belonged to a mapping rather than to the action. When one did, the
     * action's triggers may not raise the answer above the mapping's (see {@link ActionRuntime}).
     */
    public void setMappingTriggersApplied(boolean applied) {
        mappingTriggersApplied = applied;
    }

    public boolean mappingTriggersApplied() {
        return mappingTriggersApplied;
    }

    private boolean mappingTriggersApplied;

    /**
     * Whether this group is at least as far along as {@code other} — Unreal's
     * {@code FTriggerStateTracker::operator>=}, which ties the state to whether anything was evaluated. Keeps the most
     * interesting mapping when several feed one action: triggering beats ongoing, and either beats a mapping whose
     * triggers never ran.
     */
    public boolean atLeastAsFarAs(TriggerGroup other) {
        int mine = state().ordinal() * 2 + (evaluatedAny ? 1 : 0);
        int theirs = other.state().ordinal() * 2 + (other.evaluatedAny ? 1 : 0);
        return mine >= theirs;
    }

    /** Takes over another group's fold — how the winning mapping's answer is retained. */
    public void copyFrom(TriggerGroup other) {
        noTriggerState = other.noTriggerState;
        evaluatedAny = other.evaluatedAny;
        foundExplicit = other.foundExplicit;
        foundImplicit = other.foundImplicit;
        anyExplicitTriggered = other.anyExplicitTriggered;
        allImplicitsTriggered = other.allImplicitsTriggered;
        foundActive = other.foundActive;
        blocking = other.blocking;
        mappingTriggersApplied = other.mappingTriggersApplied;
    }
}
