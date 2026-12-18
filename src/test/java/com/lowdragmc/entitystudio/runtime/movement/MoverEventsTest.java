package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.Subscription;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The mover's simulation events that live inside the simulation (doc 90 §7): {@link MoverEvents#ON_PRE_SIMULATION_TICK}
 * and {@link MoverEvents#ON_POST_SIMULATION_TICK}, told around every solve with its frame, length and whether it is a
 * replay; and that what is told once a tick settles is not told from in here.
 *
 * <p>Here rather than in a GameTest because the solve runs without a world. The settled round needs
 * {@code tickMovement} and so an entity: {@code MoverEventsGameTest}, which also runs a real replay.
 */
class MoverEventsTest {

    private static final String A = "test:events_a";
    private static final String B = "test:events_b";
    private static final GameplayTag ONE = GameplayTag.of("test.events_one");
    private static final GameplayTag TWO = GameplayTag.of("test.events_two");

    /** A mode that does nothing, so what is heard is the events and nothing else. */
    private record Still(String id) implements MovementMode {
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
    }

    /** Sends the body to {@code to} while {@code flag} is held. */
    private static final class OnFlag extends MoveTransition {
        private final String id;
        private final int flag;
        private final String to;

        OnFlag(String id, int flag, String to) {
            this.id = id;
            this.flag = flag;
            this.to = to;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
            return input.has(flag) ? to : null;
        }
    }

    /** Two still modes, and a rule from the first to the second while jump is held. */
    private static final class TwoModeMover extends MovementComponent {
        @Override
        public String type() {
            return "test_mover_events_two_mode";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new Still(A))
                    .put(new Still(B))
                    .transition(A, new OnFlag("test:events_a_to_b", MoveFlags.JUMP, B))
                    .starting(A);
        }
    }

    private static void tick(MovementComponent mover, int frame, float dt, int flags) {
        MoveInput input = new MoveInput();
        input.dt = dt;
        input.tick = frame;
        input.flags = flags;
        mover.solve(input, (delta, out) -> {
            out.reset();
            out.moved.set(delta);
        });
    }

    private static void tick(MovementComponent mover, int frame) {
        tick(mover, frame, 0.05f, MoveFlags.NONE);
    }

    private static String said(String when, MoverEvents.SimulationTick tick) {
        return when + " " + tick.frame() + " " + tick.deltaSeconds() + (tick.resimulating() ? " resim" : "");
    }

    /** Every solve is told before and after it runs, with its own frame and length, the mover itself handed over. */
    @Test
    void eachTickIsToldBeforeAndAfterItRuns() {
        TwoModeMover mover = new TwoModeMover();
        List<String> heard = new ArrayList<>();
        List<MovementComponent> from = new ArrayList<>();
        mover.onPreSimulation(tick -> {
            heard.add(said("pre", tick));
            from.add(tick.mover());
        });
        mover.onPostSimulation(tick -> {
            heard.add(said("post", tick));
            from.add(tick.mover());
        });

        tick(mover, 1, 0.05f, MoveFlags.NONE);
        tick(mover, 2, 0.025f, MoveFlags.NONE);

        assertEquals(List.of("pre 1 0.05", "post 1 0.05", "pre 2 0.025", "post 2 0.025"), heard);
        assertTrue(from.stream().allMatch(m -> m == mover), "the mover is handed over");
    }

    /**
     * Inside the simulation: a mode queued from the pre tick is the tick's own, before the step, and the post tick sees
     * the step done — Unreal's character mover queues its jump there.
     */
    @Test
    void whatThePreTickQueuesIsThatTicksAndThePostTickSeesItDone() {
        TwoModeMover mover = new TwoModeMover();
        tick(mover, 1);
        boolean[] queued = {false};
        List<String> seen = new ArrayList<>();
        mover.onPreSimulation(tick -> {
            if (tick.frame() == 2) {
                queued[0] = mover.queueNextMode(B);
            }
            seen.add("pre " + mover.modeId());
        });
        mover.onPostSimulation(tick -> seen.add("post " + mover.modeId()));

        tick(mover, 2);

        assertTrue(queued[0], "queued from the pre tick");
        assertEquals(List.of("pre " + A, "post " + B), seen, "run by the very tick it was queued in");
    }

    /**
     * A replayed tick is told again and says so: the flag is the solve's own ({@code MoveEnv.resimulating}, which a
     * backend sets as it replays — the GameTest replays for real).
     */
    @Test
    void aReplayedTickIsToldAgainAsOne() {
        TwoModeMover mover = new TwoModeMover();
        tick(mover, 1);
        List<String> heard = new ArrayList<>();
        mover.onPreSimulation(tick -> heard.add(said("pre", tick)));
        mover.onPostSimulation(tick -> heard.add(said("post", tick)));

        mover.env.resimulating = true;
        tick(mover, 1);
        mover.env.resimulating = false;
        tick(mover, 2);

        assertEquals(List.of("pre 1 0.05 resim", "post 1 0.05 resim", "pre 2 0.05", "post 2 0.05"), heard);
    }

    /**
     * What settles is held for the round after the tick: a transition fires and the mode changes inside the solve (the
     * in-simulation hook hears it), but the transition, mode change and finalize events are not told from in there.
     */
    @Test
    void whatSettlesIsNotToldFromInsideTheSimulation() {
        TwoModeMover mover = new TwoModeMover();
        tick(mover, 1);
        List<String> told = new ArrayList<>();
        List<String> inSimulation = new ArrayList<>();
        mover.onTransitionTriggered(t -> told.add("transition " + t.transition()));
        mover.onModeChanged(c -> told.add("mode " + c.next()));
        mover.onPostFinalize(f -> told.add("finalize"));
        mover.addMovementModeChangedListener((m, previous, next) -> inSimulation.add(previous + ">" + next));

        tick(mover, 2, 0.05f, MoveFlags.JUMP);

        assertEquals(List.of(A + ">" + B), inSimulation, "the rule fired inside the solve");
        assertEquals(B, mover.modeId());
        assertEquals(List.of(), told, "and nothing settled was told from there");
    }

    /**
     * Each returns the subscription that stops it: closed from inside its own telling, the listeners after it still
     * hear that one and it hears no more; closed from outside, no more either. The older Java hook's add returns one
     * too.
     */
    @Test
    void closingStopsTheTellingEvenFromInsideIt() {
        TwoModeMover mover = new TwoModeMover();
        int[] selfClosing = {0};
        int[] after = {0};
        int[] closedOutside = {0};
        int[] hook = {0};
        Subscription[] own = new Subscription[1];
        own[0] = mover.onPreSimulation(tick -> {
            selfClosing[0]++;
            own[0].close();
        });
        mover.onPreSimulation(tick -> after[0]++);
        Subscription post = mover.onPostSimulation(tick -> closedOutside[0]++);
        Subscription older = mover.addPreSimulationListener((m, input) -> hook[0]++);

        tick(mover, 1);
        post.close();
        older.close();
        tick(mover, 2);
        tick(mover, 3);

        assertEquals(1, selfClosing[0], "closed while being told, it heard that once");
        assertEquals(3, after[0], "and the one after it missed nothing");
        assertEquals(1, closedOutside[0]);
        assertEquals(1, hook[0]);
    }

    /**
     * The older tag hook's add returns the subscription that takes it off: closed, its listener hears no more, and
     * closed again it takes off nothing else. The script events on top of it close the same way.
     */
    @Test
    void theTagHooksSubscriptionTakesItOffAndClosingTwiceIsHarmless() {
        TwoModeMover mover = new TwoModeMover();
        tick(mover, 1);
        List<String> closed = new ArrayList<>();
        List<String> open = new ArrayList<>();
        List<String> scripted = new ArrayList<>();
        Subscription closing = mover.addGameplayTagListener(heard(closed));
        mover.addGameplayTagListener(heard(open));
        Subscription script = MovementComponent.ON_GAMEPLAY_TAG_ADDED.listen(
                mover, Map.of(), change -> scripted.add("+" + change.tag().name()));

        mover.addGameplayTag(ONE);
        closing.close();
        closing.close();
        script.close();
        mover.addGameplayTag(TWO);
        mover.removeGameplayTag(ONE);

        assertEquals(List.of("+" + ONE.name()), closed, "closed, it heard no more");
        assertEquals(List.of("+" + ONE.name()), scripted, "nor did the script event closed");
        assertEquals(
                List.of("+" + ONE.name(), "+" + TWO.name(), "-" + ONE.name()),
                open,
                "closing twice took nothing else off");
    }

    private static MovementComponent.GameplayTagListener heard(List<String> into) {
        return new MovementComponent.GameplayTagListener() {
            @Override
            public void onGameplayTagAdded(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                into.add("+" + tag.name());
            }

            @Override
            public void onGameplayTagRemoved(
                    MovementComponent m,
                    GameplayTag tag,
                    MovementComponent.MoverEventContext context,
                    boolean external) {
                into.add("-" + tag.name());
            }
        };
    }

    /** The script events reach the same telling as the Java methods, and their subscriptions close the same way. */
    @Test
    void theScriptEventsHearTheSameTicks() {
        TwoModeMover mover = new TwoModeMover();
        List<String> heard = new ArrayList<>();
        Subscription pre =
                MoverEvents.ON_PRE_SIMULATION_TICK.listen(mover, Map.of(), tick -> heard.add("pre " + tick.frame()));
        Subscription post =
                MoverEvents.ON_POST_SIMULATION_TICK.listen(mover, Map.of(), tick -> heard.add("post " + tick.frame()));

        tick(mover, 1);
        pre.close();
        post.close();
        tick(mover, 2);

        assertEquals(List.of("pre 1", "post 1"), heard);
    }

    /** The mode changed event's filter is the mode the body went into, not the one it left; unset, it lets all by. */
    @Test
    void theModeFilterIsTheNewMode() {
        TwoModeMover mover = new TwoModeMover();
        var into = new MoverEvents.ModeChanged(mover, A, B, false);
        var back = new MoverEvents.ModeChanged(mover, B, A, false);

        assertTrue(MoverEvents.ON_MOVEMENT_MODE_CHANGED.accepts(Map.of("mode", B), into));
        assertFalse(MoverEvents.ON_MOVEMENT_MODE_CHANGED.accepts(Map.of("mode", B), back));
        assertTrue(MoverEvents.ON_MOVEMENT_MODE_CHANGED.accepts(Map.of(), back));
    }
}
