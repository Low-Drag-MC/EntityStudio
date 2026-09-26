package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>A modifier's {@code onPreMovement}/{@code onPostMovement}</b> — Unreal's, around every sub-step
 * ({@code MovementModeStateMachine.cpp:290-294, 519-523}).
 *
 * <p>What is pinned is <i>when</i> they run, because every wrong answer to that is invisible until a
 * modifier relies on it: once per tick instead of per slice, and a mode that hands half a tick on
 * runs its second half without them; around the mode only, and a slice a transition took has a pre
 * with no post; outside the simulation, and a write from a hook is one a correction cannot replay.
 */
class ModifierHooksTest {

    private static final float DT = 0.05f;

    /** Writes down every hook, with the slice it was handed and whether it was a lived tick. */
    private static class Recording extends MovementModifier {
        static final MovementModifierType<Recording> TYPE =
                MovementModifiers.register("es:test/hook_recording",
                        () -> new Recording("", new ArrayList<>()));

        final String name;
        final List<String> events;

        Recording(String name, List<String> events) {
            this.name = name;
            this.events = events;
            this.duration = -1f;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {
        }

        @Override
        public void onPreMovement(Context context, MoveInput slice) {
            events.add(name + "pre " + slice.dt + (context.resimulating() ? " again" : ""));
        }

        @Override
        public void onPostMovement(Context context, MoveInput slice) {
            events.add(name + "post " + slice.dt + (context.resimulating() ? " again" : ""));
        }

        @Override
        public void write(ESStateOut out) {
        }

        @Override
        public void read(ESStateIn in) {
        }

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new Recording(name, events));
        }
    }

    /**
     * Crouches the body before every slice. ⚠️ Its own {@link #copy}: a snapshot is made of copies,
     * and a copy that came back as the parent class would replay without the hook — which is the
     * first thing this test caught, in itself.
     */
    private static final class ForcesCrouch extends Recording {
        ForcesCrouch() {
            super("", new ArrayList<>());
        }

        @Override
        public void onPreMovement(Context context, MoveInput slice) {
            context.state().block(CharacterMoveBlock.TYPE).crouching = true;
        }

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new ForcesCrouch());
        }
    }

    /** A mode that does nothing, so the hooks are the only thing that happens. */
    private record Idle(String id) implements MovementMode {
        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 SharedSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
        }
    }

    /** Spends half the slice and hands the rest to {@code next}. */
    private record HandsOver(String id, String next) implements MovementMode {
        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 SharedSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
            proposed.requestMode(next, input.dt / 2f);
        }
    }

    /** A state already in {@code mode}, with {@code modifiers} active. */
    private static MoveState running(String mode, MovementModifier... modifiers) {
        MoveState state = new MoveState();
        state.modeId = mode;
        for (MovementModifier modifier : modifiers) {
            state.modifiers.queue(modifier);
        }
        state.modifiers.flush(0f, () -> state);
        return state;
    }

    private static void step(MoveState state, ModeTable table, MoveSolver.Scratch scratch) {
        MoveInput input = new MoveInput();
        input.dt = DT;
        MoveSolver.step(state, input, new MoveEnv(), SharedSettings.defaults(), table,
                Worlds.NOWHERE, scratch);
    }

    // ---- when ----

    /** A tick in one piece: pre, then post, each handed the whole tick. */
    @Test
    void aTickInOnePieceIsPreThenPost() {
        List<String> events = new ArrayList<>();
        MoveState state = running("a", new Recording("", events));
        step(state, new ModeTable().put(new Idle("a")), new MoveSolver.Scratch());
        assertEquals(List.of("pre " + DT, "post " + DT), events);
    }

    /**
     * ⭐ Per slice, not per tick: a mode that hands half the tick on is followed by a second slice,
     * and the modifier is around that one too, handed the half that is left.
     */
    @Test
    void aTickTheModeHandsOnHasHooksAroundEachSlice() {
        List<String> events = new ArrayList<>();
        MoveState state = running("a", new Recording("", events));
        step(state, new ModeTable().put(new HandsOver("a", "b")).put(new Idle("b")),
                new MoveSolver.Scratch());
        assertEquals(List.of("pre " + DT, "post " + DT, "pre " + DT / 2f, "post " + DT / 2f),
                events);
    }

    /**
     * ⚠️ A slice a transition took before the mode ran still ends with a post — Unreal fires both
     * for every sub-step whatever happened in it, so a modifier that pairs them may rely on it.
     */
    @Test
    void aSliceATransitionTookStillEndsWithAPost() {
        List<String> events = new ArrayList<>();
        MoveState state = running("a", new Recording("", events));
        ModeTable table = new ModeTable().put(new Idle("a")).put(new Idle("b"))
                .transition("a", new MoveTransition() {
                    @Override
                    public String id() {
                        return "es:test/always_b";
                    }

                    @Override
                    public String evaluate(MoveState state, MoveInput input, MoveEnv env,
                                           SharedSettings settings) {
                        return "b";
                    }
                });
        step(state, table, new MoveSolver.Scratch());
        assertEquals("b", state.modeId);
        assertEquals(List.of("pre " + DT, "post " + DT, "pre " + DT, "post " + DT), events);
    }

    /** And a body in a mode nobody registered, which the solver skips, still gets its post. */
    @Test
    void aSkippedTickStillEndsWithAPost() {
        List<String> events = new ArrayList<>();
        MoveState state = running("nowhere", new Recording("", events));
        step(state, new ModeTable().put(new Idle("a")), new MoveSolver.Scratch());
        assertEquals(List.of("pre " + DT, "post " + DT), events);
    }

    /**
     * A hook that cancels a modifier does not make the one after it miss its own: the loop walks a
     * copy of the active list, not the list a cancel removes from.
     *
     * <p>⚠️ And the one cancelled still closes the slice it opened. Unreal takes the active list once
     * per sub-step and hands both hooks that list ({@code MovementModeStateMachine.cpp:290,
     * 520-523}); taken again for the post, the quitter had its pre and never its post.
     */
    @Test
    void aHookCancellingAModifierDoesNotSkipTheNextAndStillClosesItsSlice() {
        List<String> events = new ArrayList<>();
        Recording quitter = new Recording("quitter ", events) {
            @Override
            public void onPreMovement(Context context, MoveInput slice) {
                super.onPreMovement(context, slice);
                context.state().modifiers.cancel(handle());
            }
        };
        Recording after = new Recording("after ", events);
        after.tagged(GameplayTag.of("after"));   // or the two match and the second is refused as a duplicate
        MoveState state = running("a", quitter, after);
        step(state, new ModeTable().put(new Idle("a")), new MoveSolver.Scratch());
        assertEquals(List.of("quitter pre " + DT, "after pre " + DT, "quitter post " + DT,
                "after post " + DT), events);
    }

    /**
     * ⚠️ The post of a slice whose mode asked for another is fired in the mode it asked for —
     * Unreal advances to the next mode and then fires it ({@code MovementModeStateMachine.cpp:
     * 516-523}), the same side of the change a transition's slice is on.
     */
    @Test
    void thePostOfASliceThatChangedModeIsFiredInTheNewMode() {
        List<String> events = new ArrayList<>();
        Recording watcher = new Recording("", events) {
            @Override
            public void onPostMovement(Context context, MoveInput slice) {
                events.add("post in " + context.state().modeId);
            }
        };
        MoveState state = running("a", watcher);
        step(state, new ModeTable().put(new HandsOver("a", "b")).put(new Idle("b")),
                new MoveSolver.Scratch());
        assertEquals(List.of("pre " + DT, "post in b", "pre " + DT / 2f, "post in b"), events);
    }

    // ---- what they may do ----

    /**
     * ⭐⭐ <b>A hook may write the state</b>, because it runs inside the simulation: a replay from
     * the same snapshot runs it again and comes out the same. Here the hook forces a crouch, and the
     * walk that follows is a crouched walk.
     */
    @Test
    void aHookWritesTheStateAndAReplayReproducesIt() {
        MovementModifier crouch = new ForcesCrouch();
        MoveInput input = new MoveInput();
        input.dt = DT;
        input.intent.set(0f, 0f, 1f);

        MoveState free = Worlds.in(MovementModes.WALKING);
        MoveState crouched = Worlds.in(MovementModes.WALKING);
        crouched.modifiers.queue(crouch);
        crouched.modifiers.flush(0f, () -> crouched);
        MoveState replay = new MoveState();
        replay.copyFrom(crouched);

        Vector3f freeWent = Worlds.run(free, input, new MoveEnv(), Worlds.characterTable(),
                Worlds.FLOOR, 10);
        Vector3f crouchedWent = Worlds.run(crouched, input, new MoveEnv(), Worlds.characterTable(),
                Worlds.FLOOR, 10);
        Vector3f replayWent = Worlds.run(replay, input, new MoveEnv(), Worlds.characterTable(),
                Worlds.FLOOR, 10);

        assertTrue(crouchedWent.z < freeWent.z * 0.6f,
                "the hook's crouch slowed the walk: " + crouchedWent.z + " vs " + freeWent.z);
        assertEquals(crouchedWent.z, replayWent.z, 0f, "and a replay from the snapshot is exact");
        assertTrue(crouched.matches(replay));
    }

    /**
     * The hooks are told when a tick is not a lived one, so a sound in one plays once. A trajectory
     * prediction runs them on its copy and says so.
     */
    @Test
    void aPredictionRunsTheHooksAndSaysItIsNotALivedTick() {
        List<String> events = new ArrayList<>();
        MoveState state = running(MovementModes.WALKING, new Recording("", events));
        MovePredictor.predict(state, new MoveInput(), new MoveEnv(), SharedSettings.defaults(),
                Worlds.characterTable(), DT, 1, new MovePredictor.Scratch(), new MoveTrajectory(4));
        assertEquals(List.of("pre " + DT + " again", "post " + DT + " again"), events);
    }

    // ---- finding one ----

    /** By handle, active or queued, and not after it is gone — Unreal's {@code FindMovementModifier}. */
    @Test
    void aModifierIsFoundByItsHandleWhileItIsActiveOrQueued() {
        MoveState state = new MoveState();
        int active = state.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f));
        state.modifiers.flush(0f, () -> state);
        int queued = state.modifiers.queue(ScaledSpeedModifier.of(0.8f, -1f).tagged(GameplayTag.of("second")));

        assertNotNull(state.modifiers.find(active), "active");
        assertNotNull(state.modifiers.find(queued), "queued");
        assertNull(state.modifiers.find(MovementModifier.NO_HANDLE), "the handle nothing holds");

        state.modifiers.cancel(active);
        assertNull(state.modifiers.find(active), "and gone once cancelled");
    }

    /**
     * By class, subclasses included — Unreal's {@code IsChildOf} — and the active one before a
     * queued one.
     */
    @Test
    void aModifierIsFoundByItsClassSubclassesIncludedActiveFirst() {
        MoveState state = new MoveState();
        Recording first = new Recording("first", new ArrayList<>());
        Recording sub = new Recording("sub", new ArrayList<>()) {
        };
        sub.tagged(GameplayTag.of("sub"));
        state.modifiers.queue(sub);
        state.modifiers.flush(0f, () -> state);
        state.modifiers.queue(first);

        assertSame(sub, state.modifiers.find(Recording.class),
                "a subclass answers for its parent, and the active one before the queued one");
        assertNull(state.modifiers.find(ScaledSpeedModifier.class));

        state.modifiers.cancel(sub.handle());
        assertSame(first, state.modifiers.find(Recording.class), "then the queued one");
    }
}
