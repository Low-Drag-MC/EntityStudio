package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Which rule gets to change the mode — Unreal's evaluation in {@code UMovementModeStateMachine::OnSimulationTick},
 * except that a first-sub-step-only rule is honoured on global rules too ({@link MoveTransition#firstSubStepOnly}) and
 * a rule naming a mode the table lacks is skipped.
 *
 * <p>The running mode's own rules first, then the global ones; the first that names a mode wins; a
 * rule naming the running mode is not a match unless it allows re-entry; and a first-sub-step-only
 * rule is not asked once the tick has changed hands. Every one of those is a different answer to
 * "which mode is the body in now", and none of them shows up as anything but the wrong mode.
 */
class TransitionRulesTest {

    /** Modes that do nothing, so nothing but the rules decides anything. */
    private static class Idle implements MovementMode {
        private final String id;
        final List<String> events;

        Idle(String id, List<String> events) {
            this.id = id;
            this.events = events;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {}

        @Override
        public void onEnter(MoveState state, String from, MoveEnv env) {
            events.add("enter " + id + " from " + from);
        }

        @Override
        public void onExit(MoveState state, String to, MoveEnv env) {
            events.add("exit " + id + " to " + to);
        }
    }

    /** A mode that spends half the tick and hands the rest to {@code next}. */
    private static final class HandsOver implements MovementMode {
        private final String id;
        private final String next;

        HandsOver(String id, String next) {
            this.id = id;
            this.next = next;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            proposed.requestMode(next, input.dt / 2f);
        }
    }

    /**
     * A rule that names {@code to} whenever the body is in {@code from} (any mode, for null), and
     * counts how often it was asked.
     *
     * <p>A "from" at all, because a rule that names {@code c} from everywhere is asked again once the body is in
     * {@code c}'s neighbour, and two such rules chase each other round the mode-change cap — the rules being right and
     * the test being wrong, passing on whichever mode the cap happened to stop in.
     */
    private static final class Always extends MoveTransition {
        private final String id;
        private final String from;
        private final String to;
        int asked;
        final List<String> triggered = new ArrayList<>();

        Always(String id, String to) {
            this(id, null, to);
        }

        Always(String id, String from, String to) {
            this.id = id;
            this.from = from;
            this.to = to;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
            asked++;
            return from == null || from.equals(state.modeId) ? to : null;
        }

        @Override
        public void onTrigger(MoveState state, String from, String to) {
            triggered.add(from + " -> " + to);
        }
    }

    private static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
    };

    private static String step(ModeTable table, String from) {
        MoveState state = new MoveState();
        state.modeId = from;
        MoveSolver.step(
                state,
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                table,
                NOWHERE,
                new MoveSolver.Scratch());
        return state.modeId;
    }

    /** The running mode's own rules are asked before the global ones, and win. */
    @Test
    void aModesOwnRuleComesBeforeTheGlobalOnes() {
        List<String> events = new ArrayList<>();
        ModeTable table = new ModeTable()
                .put(new Idle("a", events))
                .put(new Idle("b", events))
                .put(new Idle("c", events))
                .transition(new Always("global", "a", "c"))
                .transition("a", new Always("own", "b"));
        assertEquals("b", step(table, "a"));
    }

    /** And only while that mode runs — in another mode, the global rule is the only one asked. */
    @Test
    void aModesOwnRuleIsOnlyAskedWhileItRuns() {
        List<String> events = new ArrayList<>();
        Always own = new Always("own", "b");
        ModeTable table = new ModeTable()
                .put(new Idle("a", events))
                .put(new Idle("b", events))
                .put(new Idle("c", events))
                .transition("a", own);
        assertEquals("c", step(table, "c"), "nothing is asked of c");
        assertEquals(0, own.asked, "a's rule was not asked while c ran");
    }

    /**
     * A rule that names the running mode is no veto. It is not a match, and the rules
     * after it are still asked — Unreal's {@code if (NextMode != CurrentModeName ||
     * bAllowModeReentry)}, else carry on. This used to end the search, so a rule that merely
     * agreed with where the body already was silenced every rule after it.
     */
    @Test
    void aRuleNamingTheRunningModeDoesNotSilenceTheRest() {
        List<String> events = new ArrayList<>();
        ModeTable table = new ModeTable()
                .put(new Idle("a", events))
                .put(new Idle("c", events))
                .transition(new Always("stay", "a", "a"))
                .transition(new Always("go", "a", "c"));
        assertEquals("c", step(table, "a"));
    }

    /**
     * Re-entry: a rule that allows it may name the running mode, and the mode is left and
     * entered again — told to start over — with the rule triggered on the way.
     */
    @Test
    void aReenteringRuleLeavesAndEntersTheSameMode() {
        List<String> events = new ArrayList<>();
        Always again = new Always("again", "a");
        again.allowModeReentry = true;
        again.firstSubStepOnly = true; // or it would fire on every slice it handed back
        ModeTable table = new ModeTable().put(new Idle("a", events)).transition(again);

        assertEquals("a", step(table, "a"));
        assertEquals(List.of("exit a to a", "enter a from a"), events, "out and back in, once");
        assertEquals(List.of("a -> a"), again.triggered);
    }

    /**
     * First sub-step only: once the tick has changed hands, the rule is not asked. Mode
     * {@code a} spends half the tick and hands over to {@code b}; {@code b}'s rules are asked on
     * the second slice, where only the one without the flag may fire.
     */
    @Test
    void aFirstSubStepOnlyRuleIsNotAskedOnceTheTickHasChangedHands() {
        List<String> events = new ArrayList<>();
        Always firstOnly = new Always("first_only", "c");
        firstOnly.firstSubStepOnly = true;
        ModeTable guarded = new ModeTable()
                .put(new HandsOver("a", "b"))
                .put(new Idle("b", events))
                .put(new Idle("c", events))
                .transition("b", firstOnly);
        assertEquals("b", step(guarded, "a"), "b was reached part-way through: not asked");
        assertEquals(0, firstOnly.asked);

        Always always = new Always("always", "c");
        ModeTable open = new ModeTable()
                .put(new HandsOver("a", "b"))
                .put(new Idle("b", events))
                .put(new Idle("c", events))
                .transition("b", always);
        assertEquals("c", step(open, "a"), "and without the flag it is");
    }

    /** The rule is told what it did — Unreal's {@code Trigger}. */
    @Test
    void aFiringRuleIsTriggeredWithWhereFromAndWhereTo() {
        List<String> events = new ArrayList<>();
        Always go = new Always("go", "b");
        ModeTable table = new ModeTable()
                .put(new Idle("a", events))
                .put(new Idle("b", events))
                .transition(go);
        step(table, "a");
        assertEquals(List.of("a -> b"), go.triggered);
    }

    // ---- the table's bookkeeping ----

    /** A mode's rules can be added for its id before the mode is put, and survive the put. */
    @Test
    void rulesAddedForAnIdSurviveTheModeBeingPut() {
        List<String> events = new ArrayList<>();
        Always early = new Always("early", "b");
        ModeTable table = new ModeTable()
                .transition("a", early)
                .put(new Idle("a", events))
                .put(new Idle("b", events));
        assertEquals(List.of(early), table.transitionsOf("a"));
        assertEquals("b", step(table, "a"));
    }

    /** A mode brings its own rules ({@code MovementMode.transitions()}), ahead of added ones. */
    @Test
    void aModeBringsItsOwnRulesAheadOfAddedOnes() {
        List<String> events = new ArrayList<>();
        Always brought = new Always("brought", "b");
        Always added = new Always("added", "c");
        MovementMode withRules = new Idle("a", events) {
            @Override
            public List<MoveTransition> transitions() {
                return List.of(brought);
            }
        };
        ModeTable table = new ModeTable()
                .transition("a", added)
                .put(withRules)
                .put(new Idle("b", events))
                .put(new Idle("c", events));
        assertEquals(List.of(brought, added), table.transitionsOf("a"));

        table.remove("a");
        assertEquals(
                List.of(added),
                table.transitionsOf("a"),
                "removed with what it brought; what was added for the id waits for it");
        assertTrue(table.allTransitions().isEmpty(), "and a rule waiting for an absent mode is not one that can run");
    }
}
