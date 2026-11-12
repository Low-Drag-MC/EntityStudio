package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Modes put on and taken off a running mover</b> — Unreal's {@code AddMovementModeFromObject}
 * and {@code RemoveMovementMode}, and the registration both of them owe.
 *
 * <p>What these pin is the bookkeeping around the table, because the table itself is simple and
 * the ways round it are not: a mode added without its settings reads null and does nothing; a mode
 * removed while the body is in it leaves a body in no mode, which the solver skips every tick of;
 * and a registration that is not paired with an unregistration is a mode that set itself up twice
 * or tore itself down never.
 */
class RuntimeModesTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** A mover with only the two ground modes, starting on its feet. */
    private static class Grounded extends MovementComponent {
        @Override
        public String type() {
            return "es:test_runtime_modes";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
        }
    }

    /** Writes down everything that happens to it, into a list the test shares. */
    private static class Recording implements MovementMode {
        private final String id;
        final List<String> events;
        final List<MoveTransition> rules;
        final List<MovementSettingsType<?>> needs;

        Recording(String id, List<String> events) {
            this(id, events, List.of(), List.of());
        }

        Recording(String id, List<String> events, List<MoveTransition> rules, List<MovementSettingsType<?>> needs) {
            this.id = id;
            this.events = events;
            this.rules = rules;
            this.needs = needs;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public List<MoveTransition> transitions() {
            return rules;
        }

        @Override
        public List<MovementSettingsType<?>> sharedSettingsClasses() {
            return needs;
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
        public void onRegistered(String modeId, MoveEnv env) {
            events.add(this + " registered as " + modeId);
        }

        @Override
        public void onUnregistered(MoveEnv env) {
            events.add(this + " unregistered");
        }

        @Override
        public void onEnter(MoveState state, String from, MoveEnv env) {
            events.add(this + " entered from " + from);
        }

        @Override
        public void onExit(MoveState state, String to, MoveEnv env) {
            events.add(this + " exited to " + to);
        }

        @Override
        public String toString() {
            return id;
        }
    }

    /** A rule that never fires, and says when it is registered. */
    private static final class Rule extends MoveTransition {
        private final String name;
        private final List<String> events;

        Rule(String name, List<String> events) {
            this.name = name;
            this.events = events;
        }

        @Override
        public String id() {
            return "es:test/" + name;
        }

        @Override
        public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
            return null;
        }

        @Override
        public void onRegistered() {
            events.add(name + " registered");
        }

        @Override
        public void onUnregistered() {
            events.add(name + " unregistered");
        }
    }

    // ---- adding ----

    /** ⭐ Added, found, registered under its id — and the rules it brought with it. */
    @Test
    void anAddedModeIsRegisteredWithItsRules() {
        List<String> events = new ArrayList<>();
        Grounded mover = new Grounded();
        Recording dash = new Recording("es:test/dash", events, List.of(new Rule("dash_rule", events)), List.of());

        assertTrue(mover.addMovementMode(dash));

        assertSame(dash, mover.findMode("es:test/dash"));
        assertEquals(List.of("es:test/dash registered as es:test/dash", "dash_rule registered"), events);
    }

    /**
     * The settings it needs are installed — and the ones already there are left as authored. A
     * refresh from scratch would have done the first and undone every number the author set.
     */
    @Test
    void anAddedModesSettingsAreInstalledAndNothingAuthoredIsLost() {
        Grounded mover = new Grounded();
        mover.modes();
        assertFalse(mover.settings().has(SwimmingSettings.TYPE), "a grounded mover does not swim");
        mover.settings().characterMovement().maxSpeed = 9.5f;

        mover.addMovementMode(
                new Recording("es:test/paddle", new ArrayList<>(), List.of(), List.of(SwimmingSettings.TYPE)));

        assertNotNull(mover.settings().get(SwimmingSettings.TYPE), "installed for the new mode");
        assertEquals(
                9.5f,
                mover.settings().characterMovement().maxSpeed,
                1e-6f,
                "and the walk speed the author set is still theirs");
    }

    /**
     * ⚠️ Replacing the mode the body is <b>in</b>: out of the old, into the new, the body staying
     * under the same id. Unreal swaps the object and nothing more, so its new mode's first tick is
     * one it was never activated for.
     */
    @Test
    void replacingTheRunningModeLeavesTheOldAndEntersTheNew() {
        List<String> events = new ArrayList<>();
        Grounded mover = new Grounded();
        Recording first = new Recording("es:test/hover", events);
        mover.addMovementMode(first);
        mover.state().modeId = "es:test/hover";
        events.clear();

        Recording second = new Recording("es:test/hover", events) {
            @Override
            public String toString() {
                return "second";
            }
        };
        mover.addMovementMode(second);

        assertEquals("es:test/hover", mover.state().modeId);
        assertSame(second, mover.findMode("es:test/hover"));
        assertEquals(
                List.of(
                        "es:test/hover exited to es:test/hover",
                        "es:test/hover unregistered",
                        "second registered as es:test/hover",
                        "second entered from es:test/hover"),
                events);
    }

    /** Replacing one the body is not in touches nothing but the registration. */
    @Test
    void replacingAnIdleModeDoesNotEnterOrExitAnything() {
        List<String> events = new ArrayList<>();
        Grounded mover = new Grounded();
        mover.addMovementMode(new Recording("es:test/hover", events));
        events.clear();

        mover.addMovementMode(new Recording("es:test/hover", events));

        assertEquals(List.of("es:test/hover unregistered", "es:test/hover registered as es:test/hover"), events);
        assertEquals(MovementModes.WALKING, mover.state().modeId);
    }

    // ---- removing ----

    /**
     * ⭐⭐ Removing the mode the body is <b>in</b> sends it to the starting mode, properly — out of
     * the one going, into the one it lands in. Left where it was, the body would be in a mode that
     * no longer exists: the solver skips a tick like that, every tick, silently.
     */
    @Test
    void removingTheRunningModeSendsTheBodyToTheStartingMode() {
        List<String> events = new ArrayList<>();
        Grounded mover = new Grounded();
        mover.addMovementMode(new Recording("es:test/hover", events));
        mover.state().modeId = "es:test/hover";
        events.clear();

        assertTrue(mover.removeMovementMode("es:test/hover"));

        assertEquals(MovementModes.WALKING, mover.state().modeId);
        assertNull(mover.findMode("es:test/hover"));
        assertEquals(List.of("es:test/hover exited to es:walking", "es:test/hover unregistered"), events);
    }

    /**
     * ⚠️ And when the mode going <b>is</b> the starting mode, the body goes somewhere else — the
     * starting mode is exactly the one place it cannot be sent.
     */
    @Test
    void removingTheStartingModeWhileInItSendsTheBodyElsewhere() {
        Grounded mover = new Grounded();
        mover.modes();
        mover.state().modeId = MovementModes.WALKING;

        mover.removeMovementMode(MovementModes.WALKING);

        assertEquals(MovementModes.FALLING, mover.state().modeId);
    }

    /** One the body is not in goes quietly, and the body stays where it was. */
    @Test
    void removingAnIdleModeLeavesTheBodyAlone() {
        List<String> events = new ArrayList<>();
        Grounded mover = new Grounded();
        mover.addMovementMode(new Recording("es:test/hover", events));
        events.clear();

        assertTrue(mover.removeMovementMode("es:test/hover"));
        assertFalse(mover.removeMovementMode("es:test/hover"), "and a second time finds nothing");

        assertEquals(List.of("es:test/hover unregistered"), events);
        assertEquals(MovementModes.WALKING, mover.state().modeId);
    }

    /**
     * Registration and unregistration come in pairs for rules <b>added for the id</b> too: such a
     * rule stays on the table for the next mode under the id, but it cannot run while there is
     * none, so it is told it has left and told again when it is back.
     */
    @Test
    void rulesAddedForAnIdAreUnregisteredWithTheModeAndRegisteredWithTheNext() {
        List<String> events = new ArrayList<>();
        Rule waiting = new Rule("waiting", events);
        Grounded mover = new Grounded() {
            @Override
            protected ModeTable buildModes(ModeTable table) {
                return super.buildModes(table).transition("es:test/hover", waiting);
            }
        };
        mover.modes();
        assertEquals(List.of(), events, "no mode, so nothing can ask it: not registered");

        mover.addMovementMode(new Recording("es:test/hover", events));
        mover.removeMovementMode("es:test/hover");
        mover.addMovementMode(new Recording("es:test/hover", events));

        assertEquals(
                List.of(
                        "es:test/hover registered as es:test/hover", "waiting registered",
                        "waiting unregistered", "es:test/hover unregistered",
                        "es:test/hover registered as es:test/hover", "waiting registered"),
                events);
    }

    /** ⚠️ One rule object put on two modes is registered once, and outlives either of them. */
    @Test
    void aRuleOnTwoModesIsRegisteredOnceAndStaysWhileEitherRuns() {
        List<String> events = new ArrayList<>();
        Rule shared = new Rule("shared", events);
        Grounded mover = new Grounded() {
            @Override
            protected ModeTable buildModes(ModeTable table) {
                return super.buildModes(table)
                        .transition(MovementModes.WALKING, shared)
                        .transition(MovementModes.FALLING, shared);
            }
        };
        mover.modes();
        assertEquals(List.of("shared registered"), events, "once, at build");

        mover.removeMovementMode(MovementModes.FALLING);
        assertEquals(List.of("shared registered"), events, "walking still asks it");

        mover.removeMovementMode(MovementModes.WALKING);
        assertEquals(List.of("shared registered", "shared unregistered"), events);
    }

    /** And an added mode that brings a rule some other mode already runs does not register it again. */
    @Test
    void anAddedModeSharingARuleDoesNotRegisterItAgain() {
        List<String> events = new ArrayList<>();
        Rule shared = new Rule("shared", events);
        Grounded mover = new Grounded() {
            @Override
            protected ModeTable buildModes(ModeTable table) {
                return super.buildModes(table).transition(MovementModes.WALKING, shared);
            }
        };
        mover.modes();
        events.clear();

        mover.addMovementMode(new Recording("es:test/hover", events, List.of(shared), List.of()));

        assertEquals(
                List.of("es:test/hover registered as es:test/hover"),
                events,
                "the rule was registered when walking took it, and is still running there");
    }

    /**
     * ⭐ A bundle a mode's <b>own</b> rule declares is installed — Unreal gathers the settings of the
     * transitions on every mode, not only of the state machine's global ones. The fluid rule reads
     * the swim depth; put on walking, on a mover with no swimming mode to declare the bundle for it,
     * it would read null and never fire.
     */
    @Test
    void aBundleAModesOwnRuleDeclaresIsInstalled() {
        Grounded mover = new Grounded() {
            @Override
            protected ModeTable buildModes(ModeTable table) {
                return super.buildModes(table)
                        .transition(
                                MovementModes.WALKING,
                                new com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition());
            }
        };
        mover.modes();
        assertTrue(mover.settings().has(SwimmingSettings.TYPE), "walking's fluid rule asked for the swim depth");
    }

    // ---- building ----

    /** ⭐ The modes {@code buildModes} puts are registered when the table is built — Unreal's
     * state machine hands each mode {@code OnRegistered} as it takes it. */
    @Test
    void theBuiltModesAreRegisteredOnceWhenTheTableIsBuilt() {
        List<String> events = new ArrayList<>();
        Grounded mover = new Grounded() {
            @Override
            protected ModeTable buildModes(ModeTable table) {
                return super.buildModes(table)
                        .put(new Recording("es:test/hover", events, List.of(new Rule("brought", events)), List.of()));
            }
        };
        assertEquals(List.of(), events, "not before anything asks for the table");
        mover.modes();
        mover.modes();
        assertEquals(
                List.of("es:test/hover registered as es:test/hover", "brought registered"),
                events,
                "once, however often the table is asked for");
    }
}
