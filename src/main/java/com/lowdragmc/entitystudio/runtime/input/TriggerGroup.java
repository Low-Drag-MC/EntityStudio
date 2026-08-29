package com.lowdragmc.entitystudio.runtime.input;

import java.util.List;

/**
 * Folds a set of triggers into one answer — Unreal's {@code FTriggerStateTracker}
 * ({@code InputAction.h:157}, implementation at {@code InputAction.cpp:73}).
 *
 * <p>The rules, transcribed from Epic's own comment and from {@code GetState()}:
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
 * <p>Reused across the mappings of one action, because an action's answer is the fold over
 * <b>every</b> mapping's triggers plus its own — that is what makes "jump on Space or on gamepad A,
 * either of which may have its own hold time" one action with one answer.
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

    /** Back to knowing nothing — called once per action per tick, before the mappings are folded. */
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
     * What an action with no triggers at all is worth.
     *
     * <p>Set from the modified value: a non-zero value with nothing qualifying it <b>is</b> the
     * trigger, which is why "map a key to an action and bind Triggered" works with no configuration.
     * Unreal calls this {@code SetStateForNoTriggers} and its own comment calls it hacky; it is kept
     * because the alternative — an implicit {@code Down} nobody declared — makes "this action has no
     * triggers" a lie the editor would then have to show.
     */
    public void setStateForNoTriggers(TriggerState state) {
        noTriggerState = state;
    }

    /**
     * Runs one list of triggers and folds their answers in.
     *
     * <p>⚠️ <b>Every trigger is updated, even once something is blocking.</b> Skipping is what makes
     * a hold stop accumulating while a menu is open and then complete instantly when it closes.
     */
    public TriggerState evaluate(TriggerContext context, List<InputTrigger> triggers,
                                 InputValue value, float deltaSeconds) {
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
                    // deliberately contributes nothing to the positive case; blocks() below is its
                    // whole effect
                }
            }
            blocking |= trigger.blocks(state);
        }
        return state();
    }

    /**
     * The fold so far — {@code FTriggerStateTracker::GetState}, with one correction.
     *
     * <p>⚠️ <b>The correction is the "only blockers ran" case.</b> Unreal reaches
     * {@code bTriggered = (!bFoundExplicit || bAnyExplictTriggered) && bAllImplicitsTriggered},
     * which for a list containing nothing but blockers is {@code true && true} — so an action whose
     * only trigger is a chord blocker fires <b>whenever the blocked condition is absent</b>,
     * including when nothing is pressed at all. Unreal never notices because it skips mappings whose
     * key produced no event this frame; this runtime evaluates every active mapping every tick
     * (there are few, and a repeated tap has to keep counting while nothing is held), so the case is
     * reachable here and would present as an action that fires forever.
     *
     * <p>The fix is Epic's own documented rule rather than a new one: <i>"Implicits == 0,
     * Explicits == 0 — always fire, unless value is 0"</i> ({@code InputAction.h:160}). Blockers are
     * neither, so a list of only blockers falls back to what a bare value means.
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
     * Whether any of the triggers folded in belonged to a <b>mapping</b> rather than to the action.
     *
     * <p>Load-bearing in one place: when a mapping had its own triggers, the action's triggers may
     * not raise the answer above what the mapping decided — see {@link ActionRuntime}. Without it,
     * "Space, but only after a hold" plus a plain {@code Down} on the action would fire instantly.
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
     * {@code FTriggerStateTracker::operator>=}, which ties the state to whether anything was
     * evaluated.
     *
     * <p>Used to keep the "most interesting" mapping when several feed one action: a key that is
     * triggering beats one that is merely ongoing, and either beats one whose triggers never ran.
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
