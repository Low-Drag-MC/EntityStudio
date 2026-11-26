package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.input.ESInputRuntime.BindingStatus;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime.BindingView;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime.ContextView;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * What the input runtime keeps for the debugger — the answer its rebuild ran on: which binding is live, which a
 * higher context masks and by what, which names an action that is not there, which belongs to a context the
 * perspective has switched off.
 *
 * <p>Each fails silently in play — a key that does nothing, with both assets looking right — which is why the
 * debugger shows them, and why the record must be the one the evaluation used rather than a second working-out.
 * Runnable without a game, as {@code ESInputRuntimeTest} is: every key is {@linkplain ClientKeys#hold held} at a
 * value, so nothing reaches for {@code Minecraft}.
 */
class ESInputRuntimeDebugTest {

    private static final float TICK = 1f / 20f;

    private static final String JUMP = "estest:jump";
    private static final String DISMOUNT = "estest:dismount";
    private static final String PRONE = "estest:prone";
    private static final String WALK = "estest:walk";
    private static final String NOWHERE = "estest:no_such_action";

    private static final String ON_FOOT = "estest:on_foot";
    private static final String MOUNTED = "estest:mounted";
    private static final String AIMING = "estest:aiming";

    private static final KeySpec SPACE = KeySpec.vanilla("key.jump");
    private static final KeySpec W = KeySpec.vanilla("key.forward");
    private static final KeySpec C = KeySpec.raw("key.keyboard.c");

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    private final Library library = new Library();
    private final ESInputRuntime runtime = ESInputRuntime.get();

    /** One keyboard, one runtime: every test starts from nothing — see {@code ESInputRuntimeTest}. */
    @BeforeEach
    void install() {
        runtime.clear();
        ClientKeys.clearOverrides();
        ESAssets.installClient(ESAssets.of(library));
        ClientKeys.hold(SPACE, 0f);
        ClientKeys.hold(W, 0f);
        ClientKeys.hold(C, 0f);
    }

    @AfterEach
    void uninstall() {
        runtime.clear();
        ClientKeys.clearOverrides();
        ESAssets.installClient(null);
    }

    private BindingView binding(String context, KeySpec key) {
        for (BindingView view : runtime.bindingsForDebug()) {
            if (view.contextRef().equals(context) && view.key().equals(key)) {
                return view;
            }
        }
        throw new AssertionError("no binding of " + key + " in " + context + ": " + runtime.bindingsForDebug());
    }

    /**
     * Each binding as the rebuild decided it. Space: the mount's, and the foot's masked by it — named, as Unreal's
     * {@code OVERRIDDEN BY ctx:action} names it. C: the mount binds it to an action that does not exist, and the
     * foot's prone is masked all the same — an unresolved binding still takes its key, which nothing but a log line
     * ever said. And the aim's whole context is off in first person, masking nothing.
     */
    @Test
    void theRebuildSaysWhatEachBindingIsAndWhoTookItsKey() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.action(PRONE, new InputActionDef());
        library.action(WALK, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .priority(0)
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP)))
                        .bind(new InputBinding(C, new InputMappingDef(PRONE)))
                        .bind(new InputBinding(W, new InputMappingDef(WALK))));
        library.context(
                MOUNTED,
                new InputContextDef()
                        .priority(10)
                        .suppressing(VanillaInteraction.BREAK_BLOCK)
                        .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT)))
                        .bind(new InputBinding(C, new InputMappingDef(NOWHERE))));
        library.context(
                AIMING,
                new InputContextDef()
                        .priority(20)
                        .perspective(PerspectiveFilter.THIRD_PERSON)
                        .suppressing(VanillaInteraction.ATTACK_ENTITY)
                        .bind(new InputBinding(W, new InputMappingDef(JUMP))));

        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.push(AIMING);
        runtime.advance(TICK);

        assertEquals(
                List.of(
                        new ContextView(AIMING, 20, PerspectiveFilter.THIRD_PERSON, false),
                        new ContextView(MOUNTED, 10, PerspectiveFilter.ANY, true),
                        new ContextView(ON_FOOT, 0, PerspectiveFilter.ANY, true)),
                runtime.contextsForDebug(),
                "highest priority first, the off one among them");

        assertEquals(BindingStatus.CONTEXT_OFF, binding(AIMING, W).status());
        assertEquals(BindingStatus.LIVE, binding(MOUNTED, SPACE).status());
        assertEquals(BindingStatus.UNRESOLVED_ACTION, binding(MOUNTED, C).status());

        BindingView jump = binding(ON_FOOT, SPACE);
        assertEquals(BindingStatus.MASKED, jump.status());
        assertEquals(MOUNTED, jump.maskedByContext(), "masked by the mount");
        assertEquals(DISMOUNT, jump.maskedByAction(), "and its dismount");

        BindingView prone = binding(ON_FOOT, C);
        assertEquals(
                BindingStatus.MASKED,
                prone.status(),
                "⚠️ an action that is not there still takes its key from the context below");
        assertEquals(NOWHERE, prone.maskedByAction());

        BindingView walk = binding(ON_FOOT, W);
        assertEquals(BindingStatus.LIVE, walk.status(), "the off context took nothing — W is still the foot's");
        assertEquals("", walk.maskedByContext(), "and a live binding is masked by nobody");

        assertEquals(
                List.of(DISMOUNT, WALK),
                runtime.actionsForDebug(),
                "only what a live binding feeds is evaluated, sorted as Unreal sorts them");
        assertEquals(
                Set.of(VanillaInteraction.BREAK_BLOCK),
                runtime.suppressedForDebug(),
                "what the live contexts turn off — the off one turns nothing off");
    }

    /**
     * Held over, and then not. A binding that goes live with its key already down is deaf to it until it
     * comes up (Unreal's {@code bShouldBeIgnored}) — the debugger says so while it lasts, because from the outside
     * it is a key that does nothing.
     */
    @Test
    void aBindingLiveUnderAHeldKeySaysItIsHeldOverUntilTheKeyComesUp() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                ON_FOOT, new InputContextDef().priority(0).bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(
                MOUNTED,
                new InputContextDef().priority(10).bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);
        assertEquals(BindingStatus.MASKED, binding(ON_FOOT, SPACE).status());

        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        runtime.pop(MOUNTED);
        runtime.advance(TICK);
        BindingView jump = binding(ON_FOOT, SPACE);
        assertEquals(BindingStatus.LIVE, jump.status(), "the mount gone, the key is the foot's");
        assertTrue(jump.heldOver(), "but it went live under a key already down");

        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        assertFalse(jump.heldOver(), "read now, not at the rebuild: up, it is listening again");
    }

    /** What the instanced chains say — the binding's own, and the action's — Unreal's {@code Triggers:} column. */
    @Test
    void aLiveBindingAndItsActionSayWhatTheirTriggersSay() {
        HoldTrigger actionHold = new HoldTrigger();
        actionHold.holdSeconds = 1f;
        HoldTrigger keyHold = new HoldTrigger();
        keyHold.holdSeconds = 0.4f;
        library.action(JUMP, new InputActionDef().trigger(actionHold));
        library.context(
                ON_FOOT,
                new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP).trigger(keyHold))));
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertEquals("", binding(ON_FOOT, SPACE).triggerDebugState(), "nothing held, nothing to say");

        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        runtime.advance(TICK);
        assertEquals(
                "Hold:0.10/0.40",
                binding(ON_FOOT, SPACE).triggerDebugState(),
                "the binding's own copy, which holds the timer — not the asset's, which never runs");
        assertEquals("Hold:0.10/1.00", runtime.actionTriggerDebugState(JUMP));
        assertEquals("", keyHold.debugState(), "the asset's trigger is untouched");
        assertEquals("", runtime.actionTriggerDebugState(DISMOUNT), "an action nothing evaluates says nothing");
    }

    /**
     * A binding to no action swallows its key: taken from the contexts below, feeding nothing — what the Input Context
     * Window teaches for blocking a key for a while, so said as that rather than as an action that is missing.
     */
    @Test
    void aBindingToNoActionSwallowsItsKey() {
        library.action(JUMP, new InputActionDef());
        library.context(
                ON_FOOT, new InputContextDef().priority(0).bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(
                MOUNTED, new InputContextDef().priority(10).bind(new InputBinding(SPACE, new InputMappingDef(""))));
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);

        assertEquals(BindingStatus.NO_ACTION, binding(MOUNTED, SPACE).status());
        assertEquals(BindingStatus.MASKED, binding(ON_FOOT, SPACE).status(), "and the key is not the foot's");
        assertEquals(List.of(), runtime.actionsForDebug(), "nothing is evaluated for it");
    }

    /**
     * Two contexts at one priority binding one key: the one pushed first keeps it, whatever they are called — not
     * whichever a hash happened to put first. Pushed both ways round, with names that sort the other way.
     */
    @Test
    void atEqualPriorityTheContextPushedFirstKeepsTheKey() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                MOUNTED,
                new InputContextDef().priority(5).bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        library.context(
                ON_FOOT, new InputContextDef().priority(5).bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));

        runtime.push(MOUNTED);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertEquals(BindingStatus.LIVE, binding(MOUNTED, SPACE).status(), "pushed first");
        assertEquals(BindingStatus.MASKED, binding(ON_FOOT, SPACE).status());

        runtime.clear();
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);
        assertEquals(BindingStatus.LIVE, binding(ON_FOOT, SPACE).status(), "pushed first the other way round");
        assertEquals(BindingStatus.MASKED, binding(MOUNTED, SPACE).status());

        runtime.push(ON_FOOT);
        runtime.pop(ON_FOOT);
        runtime.advance(TICK);
        assertEquals(
                BindingStatus.LIVE, binding(ON_FOOT, SPACE).status(), "a second claim and its release move nothing");
    }

    @Test
    void clearingForgetsWhatTheDebuggerWasShown() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertFalse(runtime.bindingsForDebug().isEmpty());

        runtime.clear();
        assertEquals(List.of(), runtime.contextsForDebug());
        assertEquals(List.of(), runtime.bindingsForDebug());
        assertEquals(List.of(), runtime.actionsForDebug());
        assertTrue(runtime.suppressedForDebug().isEmpty());
    }

    /** The test's own library: input assets by reference, as {@code ESInputRuntimeTest}'s is. */
    private static final class Library implements AssetSource {

        private final Map<String, InputActionDef> actions = new HashMap<>();
        private final Map<String, InputContextDef> contexts = new HashMap<>();

        void action(String ref, InputActionDef def) {
            actions.put(ref, def);
        }

        void context(String ref, InputContextDef def) {
            contexts.put(ref, def);
        }

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.INPUT_ACTION) {
                return kind.cast(actions.get(ref));
            }
            return kind == ESAssetKinds.INPUT_CONTEXT ? kind.cast(contexts.get(ref)) : null;
        }
    }
}
