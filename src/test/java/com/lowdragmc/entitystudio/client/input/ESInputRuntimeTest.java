package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The context stack: what is bound, what is masked, and what is not evaluated at all.
 *
 * <p>Three of these were requirements before they were code — "add and remove contexts", "the manager does not
 * process actions nobody depends on", "a higher-priority context wins" — and each fails silently. A stack that
 * latches instead of counting leaves a weapon's bindings live after the weapon is gone; a runtime that evaluates the
 * whole library runs hold timers in the background, so binding one later fires it instantly; without masking, Space
 * both jumps and dismounts.
 *
 * <p>Runnable without a game on purpose: {@link ClientKeys#sample} consults its overrides before it touches
 * {@code Minecraft}, so a key that has been {@linkplain ClientKeys#hold held} never reaches one — the seam the UI
 * scenarios press. The only other thing touched is the asset library, installed below.
 */
class ESInputRuntimeTest {

    /** A tick, in the units the runtime counts in. */
    private static final float TICK = 1f / 20f;

    private static final String JUMP = "estest:jump";
    private static final String DISMOUNT = "estest:dismount";
    private static final String PRONE = "estest:prone";
    private static final String WALK = "estest:walk";

    private static final String ON_FOOT = "estest:on_foot";
    private static final String MOUNTED = "estest:mounted";
    private static final String PRONE_CTX = "estest:prone_ctx";
    private static final String WALK_CTX = "estest:walk_ctx";

    private static final KeySpec SPACE = KeySpec.vanilla("key.jump");
    private static final KeySpec W = KeySpec.vanilla("key.forward");
    private static final KeySpec C = KeySpec.raw("key.keyboard.c");

    /**
     * {@link InputCodecs} writes through LDLib2's persisted-field parser, which resolves an accessor per type on
     * first use; without these every asset fails to encode with {@code "No payload found for class float"}, which
     * says nothing about the runtime under test. A launched game registers them at mod init.
     */
    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
        BuiltinInputs.bootstrap();
    }

    private final Library library = new Library();
    private final ESInputRuntime runtime = ESInputRuntime.get();

    /**
     * One keyboard means one runtime, so everything here is global and every test starts from nothing. A sibling
     * test once left a global registry held, and four unrelated tests went red in an order nobody chose.
     */
    @BeforeEach
    void install() {
        runtime.clear();
        ClientKeys.clearOverrides();
        ESAssets.installClient(ESAssets.of(library));
    }

    @AfterEach
    void uninstall() {
        runtime.clear();
        ClientKeys.clearOverrides();
        ESAssets.installClient(null);
    }

    // ---- who gets to turn the player ----

    /**
     * The mouse is only taken over while an active context actually binds it.
     *
     * <p>{@code MouseHandlerMixin} asks this to decide whether vanilla still turns the player, and the narrowness is
     * the point: cancelling the turn for every driven player would freeze the camera of anyone whose author had not
     * written a look handler yet — far worse than a feature being unreachable.
     */
    @Test
    void theMouseIsOnlyTakenOverWhileSomethingBindsIt() {
        library.action(JUMP, new InputActionDef());
        library.action(WALK, new InputActionDef().valueType(InputValueType.AXIS2));
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(
                MOUNTED,
                new InputContextDef()
                        .bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X), new InputMappingDef(WALK))));

        // Held at rest rather than left alone: an un-overridden key falls through to the real device, which off a
        // client thread is a null Minecraft. See ClientKeys#hold.
        ClientKeys.hold(SPACE, 0f);

        assertFalse(runtime.consumesMouse(), "nothing pushed, nothing taken over");

        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertFalse(runtime.consumesMouse(), "a context that binds keys but not the mouse must leave the camera alone");

        runtime.push(MOUNTED);
        runtime.advance(TICK);
        assertTrue(runtime.consumesMouse(), "and one that binds a mouse axis takes it");

        runtime.pop(MOUNTED);
        runtime.advance(TICK);
        assertFalse(runtime.consumesMouse(), "and gives it back when it goes");
    }

    // ---- the stack ----

    /**
     * Pushes are counted, and the count decides whether the keys are live.
     *
     * <p>Unreal's {@code CountRegistrations}, which it makes opt-in and this makes the only behaviour: two prefabs on
     * one entity may want the same context and neither may take it from the other. The key assertions are the
     * load-bearing half — the counter agreeing with itself proves nothing if the bindings dropped on the first pop.
     */
    @Test
    void aContextStaysBoundUntilTheLastHolderLetsGo() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);

        assertTrue(runtime.push(ON_FOOT), "the asset resolves, so the push takes");
        assertTrue(runtime.push(ON_FOOT), "and something else wants it too");
        assertEquals(2, runtime.pushCount(ON_FOOT));
        runtime.advance(TICK);
        // pressed once it is bound: one already down would wait to be let go
        // (aKeyHeldOverTheChangeMeansNothingToWhatItNewlyBindsUntilLetGo)
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(), "the key is bound");

        runtime.pop(ON_FOOT);
        assertTrue(runtime.isPushed(ON_FOOT), "one holder let go, the other has not");
        assertEquals(1, runtime.pushCount(ON_FOOT));
        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(JUMP).state(),
                "and the key is still bound, which is the whole point of counting");

        runtime.pop(ON_FOOT);
        assertFalse(runtime.isPushed(ON_FOOT));
        assertEquals(0, runtime.pushCount(ON_FOOT));
        runtime.advance(TICK);
        assertFalse(runtime.isActive(), "nothing is bound any more");
        assertEquals(
                TriggerState.NONE,
                runtime.state(JUMP).state(),
                "and the action stops answering, with the key still physically held");
    }

    /** Popping something nobody pushed is a no-op rather than a negative count or a throw. */
    @Test
    void poppingSomethingThatWasNeverPushedDoesNothing() {
        runtime.pop("estest:never_pushed");
        assertEquals(0, runtime.pushCount("estest:never_pushed"));
        assertFalse(runtime.isActive());
    }

    /**
     * A context this side cannot resolve says so, and leaves everything else alone — for a server, a proxy client,
     * or a prefab referencing a mod that is not installed. Returning true and binding nothing would make "the keys
     * did nothing" the only symptom of a missing asset.
     */
    @Test
    void anUnresolvableContextIsRefusedWithoutDisturbingTheRest() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);

        assertFalse(runtime.push("estest:not_in_this_library"), "it could not be resolved");
        assertFalse(runtime.isPushed("estest:not_in_this_library"));
        assertEquals(0, runtime.pushCount("estest:not_in_this_library"));

        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(), "and what was already bound is untouched");
    }

    // ---- no listener, no work ----

    /**
     * An action no pushed context mentions is not evaluated, asserted as a fact about time rather than a state.
     *
     * <p>A runtime that evaluated the whole library would still report {@code NONE} for an unbound action if nothing
     * was pressed, so pressing nothing would pass against exactly the implementation this forbids. The key is held for
     * a whole second first: a background evaluation would have completed the 0.22 s hold long ago, and the action
     * would fire on the tick its context arrived instead of a quarter-second later.
     */
    @Test
    void anActionNoPushedContextMentionsIsNotEvaluatedAtAll() {
        library.action(WALK, new InputActionDef());
        library.action(PRONE, new InputActionDef());
        library.context(WALK_CTX, new InputContextDef().bind(new InputBinding(W, new InputMappingDef(WALK))));
        library.context(
                PRONE_CTX,
                new InputContextDef().bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.22f)))));

        ClientKeys.hold(W, 0f);
        ClientKeys.hold(C, 0f);
        runtime.push(WALK_CTX);
        runtime.advance(TICK);
        ClientKeys.hold(W, 1f);
        ClientKeys.hold(C, 1f);
        for (int i = 0; i < 20; i++) {
            runtime.advance(TICK);
        }
        assertEquals(TriggerState.TRIGGERED, runtime.state(WALK).state(), "what was asked for runs");
        assertEquals(TriggerState.NONE, runtime.state(PRONE).state(), "what was not, does not");
        assertEquals(
                0f, runtime.state(PRONE).elapsedSeconds(), 0f, "and it was not being timed in the background either");

        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(PRONE).state(),
                "a second of held key before the context arrived counts for nothing — not even from "
                        + "the moment it arrived: it waits to be let go");
        ClientKeys.hold(C, 0f);
        runtime.advance(TICK);
        ClientKeys.hold(C, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(), "the hold starts with a press of its own");
        for (int i = 0; i < 4; i++) {
            runtime.advance(TICK);
        }
        assertEquals(
                TriggerState.TRIGGERED, runtime.state(PRONE).state(), "and completes 0.22 s after that, not before");
    }

    /**
     * Asking about an action nothing has heard of is answered, silently: a node reads an action by name, which may
     * be misspelled or belong to a mod that is not installed. Null would put a branch in every read node; a throw
     * would take a character's whole script down over a typo.
     */
    @Test
    void askingAboutAnUnknownActionIsAnsweredRatherThanThrown() {
        var silent = runtime.state("estest:no_such_action");
        assertNotNull(silent);
        assertEquals(TriggerState.NONE, silent.state());
        assertEquals(TriggerEvent.NONE, silent.event());
        assertFalse(silent.fires(TriggerEvent.TRIGGERED));
    }

    /** A built-in picked from the panel is bound and read as the action its bare id names, not a second one. */
    @Test
    void aBuiltinPickedFromThePanelIsTheActionItsIdNames() {
        String picked = RegistryRefs.pickerRef(BuiltinInputs.JUMP);
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(picked))));
        ClientKeys.hold(SPACE, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);

        assertEquals(TriggerState.TRIGGERED, runtime.state(BuiltinInputs.JUMP).state());
        assertSame(runtime.state(BuiltinInputs.JUMP), runtime.state(picked));
        assertEquals(runtime.actionTriggerDebugState(BuiltinInputs.JUMP), runtime.actionTriggerDebugState(picked));
    }

    /** A context pushed as picked from the panel is popped by its id, and counted as one with it. */
    @Test
    void aBuiltinContextIsOneContextInEitherSpelling() {
        String picked = RegistryRefs.pickerRef(BuiltinInputs.DEFAULT_CONTROLS);
        assertTrue(runtime.push(picked));
        assertTrue(runtime.push(BuiltinInputs.DEFAULT_CONTROLS));
        assertEquals(2, runtime.pushCount(picked));
        assertTrue(runtime.isPushed(BuiltinInputs.DEFAULT_CONTROLS));

        runtime.pop(BuiltinInputs.DEFAULT_CONTROLS);
        runtime.pop(BuiltinInputs.DEFAULT_CONTROLS);
        assertFalse(runtime.isPushed(picked));
    }

    // ---- priority ----

    /**
     * The higher-priority context takes the key and the lower one does not see it — what makes "while mounted" an
     * overlay: Space is Jump on foot and Dismount on a horse, both contexts pushed at once; without the mask the
     * player dismounts every time they jump. Popping the overlay hands the key back, or it would be a permanent claim.
     */
    @Test
    void aHigherPriorityContextTakesTheKeyFromALowerOne() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                ON_FOOT, new InputContextDef().priority(0).bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(
                MOUNTED,
                new InputContextDef().priority(10).bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 0f);

        // pushed in the "wrong" order on purpose: the answer is decided by the authored priority,
        // not by which happened to be pushed first
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);

        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "the overlay owns the key");
        assertEquals(
                TriggerState.NONE, runtime.state(JUMP).state(), "and the context underneath does not see it at all");

        runtime.pop(MOUNTED);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(), "the key comes back when the overlay goes");
        assertEquals(TriggerState.NONE, runtime.state(DISMOUNT).state(), "and the overlay's action stops answering");
    }

    /**
     * The same key is the same physical key, whatever the binding calls it: a Raw Key Space over the Key Binding
     * {@code key.jump}, which is on Space, takes it, as two raw Spaces would — and gives it back once the player moves
     * Jump to another key in Controls. Masked by kind and name, both fired.
     */
    @Test
    void aRawKeyMasksAKeyBindingOnTheSameKey() {
        Map<String, String> boundTo = new HashMap<>(Map.of("key.jump", "key.keyboard.space"));
        KeyCatalogue.install(new KeyCatalogue.Source() {
            @Override
            public List<String> vanillaKeys() {
                return List.copyOf(boundTo.keySet());
            }

            @Override
            public List<String> rawKeys() {
                return List.of("key.keyboard.space", "key.keyboard.j");
            }

            @Override
            public String currentKey(String vanillaKey) {
                return boundTo.getOrDefault(vanillaKey, "");
            }
        });
        try {
            KeySpec rawSpace = KeySpec.raw("key.keyboard.space");
            library.action(JUMP, new InputActionDef());
            library.action(DISMOUNT, new InputActionDef());
            library.context(
                    ON_FOOT,
                    new InputContextDef().priority(0).bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
            library.context(
                    MOUNTED,
                    new InputContextDef().priority(10).bind(new InputBinding(rawSpace, new InputMappingDef(DISMOUNT))));
            ClientKeys.hold(SPACE, 0f);
            ClientKeys.hold(rawSpace, 0f);
            runtime.push(ON_FOOT);
            runtime.push(MOUNTED);
            runtime.advance(TICK);
            ClientKeys.hold(SPACE, 1f);
            ClientKeys.hold(rawSpace, 1f);
            runtime.advance(TICK);

            assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "the raw Space above takes it");
            assertEquals(TriggerState.NONE, runtime.state(JUMP).state(), "and Jump on Space below does not see it");
            assertEquals(ESInputRuntime.BindingStatus.MASKED, statusOf(JUMP), "masked, as the debugger says");

            boundTo.put("key.jump", "key.keyboard.j");
            ClientKeys.hold(SPACE, 0f);
            runtime.advance(TICK);
            assertEquals(ESInputRuntime.BindingStatus.LIVE, statusOf(JUMP), "moved to J in Controls, it is its own");
        } finally {
            KeyCatalogue.install(null);
        }
    }

    private ESInputRuntime.BindingStatus statusOf(String action) {
        for (ESInputRuntime.BindingView view : runtime.bindingsForDebug()) {
            if (view.actionId().equals(action)) {
                return view.status();
            }
        }
        throw new AssertionError("no binding feeds " + action);
    }

    // ---- a key already down as the bindings change ----

    /**
     * The click that put an aim down is not also a swing. An overlay binds the left button to confirm, over a context
     * binding it to a tapped attack; the confirm takes the overlay away with the button still down, and the attack's
     * binding goes live under a press it never saw. Unreal's answer
     * ({@code FModifyContextOptions::bIgnoreAllPressedKeysUntilRelease}, on by default): a key already down means
     * nothing to an on/off action it newly binds until it has been let go. Without it, the release that ended the
     * confirm was a tap.
     */
    @Test
    void aKeyHeldOverTheChangeMeansNothingToWhatItNewlyBindsUntilLetGo() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .priority(0)
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP).trigger(tap(0.3f)))));
        library.context(
                MOUNTED,
                new InputContextDef().priority(10).bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 0f);
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);

        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "the overlay's confirm");
        runtime.pop(MOUNTED);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(JUMP).state(),
                "held through the overlay going, the key means nothing to the binding under it");

        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(JUMP).state(),
                "and letting it go well inside a tap is not a tap — the swing that followed every confirm");

        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(), "a press of its own after that is");
    }

    /**
     * The same option, off — {@code push(ref, false)}, Unreal's {@code bIgnoreAllPressedKeysUntilRelease = false}:
     * a key held through the change acts at once. And only on/off actions wait at all: an axis held as a context
     * arrives — a walk key as a vehicle's context comes up — goes on meaning what it means.
     */
    @Test
    void withTheOptionOffOrOnAnAxisAHeldKeyActsAtOnce() {
        library.action(JUMP, new InputActionDef());
        library.action(WALK, new InputActionDef().valueType(InputValueType.AXIS1));
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(WALK_CTX, new InputContextDef().bind(new InputBinding(W, new InputMappingDef(WALK))));
        ClientKeys.hold(SPACE, 1f);
        ClientKeys.hold(W, 1f);

        runtime.push(ON_FOOT, false);
        runtime.push(WALK_CTX);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(), "the option off: held, and acting");
        assertEquals(TriggerState.TRIGGERED, runtime.state(WALK).state(), "an axis never waits");

        runtime.pop(ON_FOOT);
        runtime.advance(TICK);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertEquals(TriggerState.NONE, runtime.state(JUMP).state(), "and on, which is the default, it waits");
    }

    /**
     * Masking never happens within one context, deliberately: a context binding Space to both Jump and Dodge (one of
     * them chorded) means both, and masking inside a context would make a chord inexpressible.
     */
    @Test
    void oneContextMayBindOneKeyToTwoActions() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP)))
                        .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 0f);

        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);

        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state());
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state());
    }

    // ---- the perspective a context is live in ----

    /**
     * A context filtered to a perspective binds nothing in the other one, and pressing F5 hands its keys straight
     * over — for "the light attack is the left button behind the shoulder, and vanilla's left button inside the head".
     * Without the filter applied at rebuild time the binding is live in both, and the author's only recourse is a
     * branch in every handler.
     *
     * <p>Asserted in both directions with the key physically held, so what is measured is the arrangement rather than
     * the press: a runtime that ignored the filter would fire in first person, and one that never rebuilt on a
     * perspective change would stay silent after the switch and the press after it. Held through the switch it waits
     * to be let go, as any key already down does when a binding goes live
     * ({@link #aKeyHeldOverTheChangeMeansNothingToWhatItNewlyBindsUntilLetGo}).
     */
    @Test
    void aContextIsOnlyLiveInThePerspectiveItWasFilteredTo() {
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                MOUNTED,
                new InputContextDef()
                        .perspective(PerspectiveFilter.THIRD_PERSON)
                        .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 1f);

        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.push(MOUNTED);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(DISMOUNT).state(),
                "a third-person context binds nothing in first person");
        assertFalse(runtime.isActive(), "and has no live bindings at all, so nothing is evaluated");

        runtime.perspective(ViewPerspective.THIRD_PERSON_BACK);
        runtime.advance(TICK);
        assertTrue(runtime.isActive(), "the camera behind the body, it is live");
        assertEquals(
                TriggerState.NONE,
                runtime.state(DISMOUNT).state(),
                "and the key held through the switch waits to be let go");
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "and pressed again, it fires");

        runtime.perspective(ViewPerspective.THIRD_PERSON_FRONT);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(DISMOUNT).state(),
                "the mirror view is a third-person one too — still the same binding, so still firing");

        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(DISMOUNT).state(),
                "and going back inside the head gives the key up again");
    }

    /**
     * A context that is not live does not mask a lower-priority one either, which is why the filter is applied
     * before keys are claimed. A third-person overlay at priority 10 still owning Space in first person would leave
     * the first-person context's binding dead: a key that does nothing in one perspective while both assets look
     * correct, about as unfindable as this framework gets.
     */
    @Test
    void aContextThatIsNotLiveDoesNotClaimKeysFromOneThatIs() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .priority(0)
                        .perspective(PerspectiveFilter.FIRST_PERSON)
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(
                MOUNTED,
                new InputContextDef()
                        .priority(10)
                        .perspective(PerspectiveFilter.THIRD_PERSON)
                        .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 0f);

        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(JUMP).state(),
                "the low-priority context that IS live owns the key");
        assertEquals(
                TriggerState.NONE, runtime.state(DISMOUNT).state(), "and the higher-priority one is not there at all");

        runtime.perspective(ViewPerspective.THIRD_PERSON_BACK);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(DISMOUNT).state(),
                "in the other perspective the overlay is live and takes the key");
        assertEquals(
                TriggerState.NONE,
                runtime.state(JUMP).state(),
                "and now it is the first-person context that is not there");
    }

    // ---- what vanilla is not allowed to do ----

    /**
     * Suppression is a property of the live contexts, and follows them exactly. Read at the one moment a click can
     * still be stopped, so every failure is a click doing two things (the prefab's attack and vanilla's) or nothing.
     * The perspective half is what an author asked for: vanilla's left click off behind the shoulder, left alone
     * inside the head.
     */
    @Test
    void vanillaIsOnlySuppressedWhileALiveContextSaysSo() {
        library.action(JUMP, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .perspective(PerspectiveFilter.THIRD_PERSON)
                        .suppressing(VanillaInteraction.BREAK_BLOCK, VanillaInteraction.ATTACK_ENTITY)
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);

        assertFalse(runtime.suppresses(VanillaInteraction.BREAK_BLOCK), "nothing pushed, nothing suppressed");

        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.push(ON_FOOT);
        assertFalse(
                runtime.suppresses(VanillaInteraction.BREAK_BLOCK),
                "pushed, but not live in this perspective, so vanilla keeps its click");

        runtime.perspective(ViewPerspective.THIRD_PERSON_BACK);
        assertTrue(runtime.suppresses(VanillaInteraction.BREAK_BLOCK));
        assertTrue(runtime.suppresses(VanillaInteraction.ATTACK_ENTITY));
        assertFalse(
                runtime.suppresses(VanillaInteraction.USE_ITEM),
                "and only what it named: everything else is still vanilla's");

        runtime.pop(ON_FOOT);
        assertFalse(
                runtime.suppresses(VanillaInteraction.BREAK_BLOCK),
                "taking the prefab off gives vanilla its click back");
    }

    /**
     * Two contexts' suppressions add up, and popping one leaves the other's.
     *
     * <p>Like the test above, answered without waiting for a frame: vanilla handles its keybinds inside the client
     * tick this runtime reconciles in, and the frame that would otherwise rebuild comes afterwards, so the first click
     * after a prefab is put on would be answered from the previous arrangement. No {@code advance} between the
     * assertions is what pins that.
     */
    @Test
    void twoContextsSuppressionsAddUp() {
        library.action(JUMP, new InputActionDef());
        library.action(DISMOUNT, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .suppressing(VanillaInteraction.BREAK_BLOCK)
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(
                MOUNTED,
                new InputContextDef()
                        .suppressing(VanillaInteraction.USE_BLOCK)
                        .bind(new InputBinding(W, new InputMappingDef(DISMOUNT))));
        // at rest rather than left alone: a rebuild asks whether each new binding's key is down already
        ClientKeys.hold(SPACE, 0f);
        ClientKeys.hold(W, 0f);

        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        assertTrue(runtime.suppresses(VanillaInteraction.BREAK_BLOCK));
        assertTrue(
                runtime.suppresses(VanillaInteraction.USE_BLOCK),
                "a second context adds to the suppression rather than replacing it");

        runtime.pop(MOUNTED);
        assertTrue(runtime.suppresses(VanillaInteraction.BREAK_BLOCK), "and popping one leaves the other's");
        assertFalse(runtime.suppresses(VanillaInteraction.USE_BLOCK));
    }

    /** Leaving a world takes the suppression with it, or the next world starts unable to mine. */
    @Test
    void leavingAWorldGivesVanillaEverythingBack() {
        library.action(JUMP, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .suppressing(VanillaInteraction.BREAK_BLOCK)
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);
        runtime.perspective(ViewPerspective.THIRD_PERSON_BACK);
        runtime.push(ON_FOOT);
        assertTrue(runtime.suppresses(VanillaInteraction.BREAK_BLOCK));

        runtime.clear();
        assertFalse(runtime.suppresses(VanillaInteraction.BREAK_BLOCK));
        assertEquals(
                ViewPerspective.NONE,
                runtime.perspective(),
                "and it has not been told where the next world's camera is yet");
    }

    /** Vanilla's three camera states are this framework's three, and not each other's. */
    @Test
    void everyVanillaCameraTypeHasItsOwnPerspective() {
        assertEquals(ViewPerspective.FIRST_PERSON, ESClientInput.perspectiveOf(CameraType.FIRST_PERSON));
        assertEquals(ViewPerspective.THIRD_PERSON_BACK, ESClientInput.perspectiveOf(CameraType.THIRD_PERSON_BACK));
        assertEquals(ViewPerspective.THIRD_PERSON_FRONT, ESClientInput.perspectiveOf(CameraType.THIRD_PERSON_FRONT));
    }

    /**
     * Pressing F5 while an action is under way ends it rather than dropping it: a block held behind the shoulder hears
     * Completed when its context stops being live, and a hold still on its way hears Canceled — Unreal's
     * {@code NotifyInputActionsUnmapped}. Dropped silently, a block whose release is its Completed would stay up for
     * ever, and nothing in the asset would explain why.
     *
     * <p>Then it is gone: the frame after, the action is not evaluated any more and reads as idle; and an action that
     * comes back before its last evaluation keeps going rather than being dropped behind the runtime's back.
     */
    @Test
    void anActionUnderWayWhenItsContextGoesEndsRatherThanVanishing() {
        library.action(DISMOUNT, new InputActionDef());
        library.action(PRONE, new InputActionDef());
        library.context(
                MOUNTED,
                new InputContextDef()
                        .perspective(PerspectiveFilter.THIRD_PERSON)
                        .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT)))
                        .bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.22f)))));
        ClientKeys.hold(SPACE, 0f);
        ClientKeys.hold(C, 0f);
        runtime.perspective(ViewPerspective.THIRD_PERSON_BACK);
        runtime.push(MOUNTED);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        ClientKeys.hold(C, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "held: triggering");
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(), "0.05 s of a 0.22 s hold: on its way");

        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.advance(TICK);
        assertEquals(
                TriggerEvent.COMPLETED,
                runtime.state(DISMOUNT).event(),
                "the context went with the key still down: what was triggering completes");
        assertEquals(TriggerEvent.CANCELED, runtime.state(PRONE).event(), "and what was on its way is canceled");

        runtime.advance(TICK);
        assertEquals(TriggerEvent.NONE, runtime.state(DISMOUNT).event(), "said once, then gone");
        assertEquals(TriggerState.NONE, runtime.state(DISMOUNT).state());
        assertFalse(runtime.isActive(), "nothing is bound in first person");

        // back the other way with the key held: the binding is new, so the held key waits to be let go
        runtime.perspective(ViewPerspective.THIRD_PERSON_BACK);
        runtime.advance(TICK);
        assertEquals(TriggerState.NONE, runtime.state(DISMOUNT).state(), "a key held over the switch waits");
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "pressed again, it fires");

        // unmapped by one rebuild and mapped again by the next, before its last evaluation: kept, not dropped
        runtime.perspective(ViewPerspective.FIRST_PERSON);
        runtime.suppresses(VanillaInteraction.USE_ITEM); // a click gate rebuilds at once
        runtime.perspective(ViewPerspective.THIRD_PERSON_FRONT);
        runtime.advance(TICK);
        runtime.advance(TICK);
        assertTrue(runtime.isActive(), "still bound behind the body");
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(), "and its runtime still answers");
    }

    // ---- rebuilding ----

    /**
     * Pushing something unrelated must not restart a hold that is halfway to firing. Contexts come and go with
     * prefabs, while somebody is mid-press: mount something and the crawl you were half a second into starts from
     * zero. Unreal reinstates this by hand ({@code UInputTrigger::OnTriggerReinstanced}); here a binding still pushed
     * is the same object, so its instanced chain is kept.
     *
     * <p>The hold is on the mapping, not the action, deliberately: an action's timers live in a runtime the rebuild
     * keeps by name anyway, so a hold there would survive even an implementation that threw every binding away.
     */
    @Test
    void aRebuildDoesNotRestartAHoldInProgress() {
        library.action(PRONE, new InputActionDef());
        library.action(WALK, new InputActionDef());
        library.context(
                PRONE_CTX,
                new InputContextDef().bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.22f)))));
        library.context(WALK_CTX, new InputContextDef().bind(new InputBinding(W, new InputMappingDef(WALK))));

        ClientKeys.hold(C, 0f);
        ClientKeys.hold(W, 0f);
        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        ClientKeys.hold(C, 1f);
        runtime.advance(TICK);
        runtime.advance(TICK);
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(), "0.10 s in, on the way to 0.22");

        runtime.push(WALK_CTX); // a second prefab arrives; the binding list is rebuilt
        runtime.advance(TICK);
        // pressed after it arrived — one held through its arrival would wait to be let go
        ClientKeys.hold(W, 1f);
        runtime.advance(TICK);
        // Without this the test would pass against a runtime that ignored the second push: no rebuild to survive.
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(WALK).state(),
                "the second context really was taken on, so a rebuild really happened");
        assertEquals(
                TriggerState.ONGOING,
                runtime.state(PRONE).state(),
                "0.20 s in: still short of the hold, so it has not fired early either");

        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(PRONE).state(),
                "0.25 s: it fired at the moment it was always going to, so the rebuild did not "
                        + "put its timer back to zero");
    }

    /**
     * An asset saved over in the editor is picked up by a context that is already pushed: bind a key, run, change
     * your mind, save, run again, without leaving the world. Done like the rest of the project, by comparing the
     * identity of what the library hands back; otherwise input assets would be the only ones needing a reload.
     */
    @Test
    void anEditedAssetIsPickedUpWithoutRepushing() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);
        ClientKeys.hold(C, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state());

        // the author rebinds it onto C and saves; nothing pushes or pops
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(C, new InputMappingDef(JUMP))));
        runtime.advance(TICK);
        assertEquals(TriggerState.NONE, runtime.state(JUMP).state(), "the old key, still held, does nothing any more");
        ClientKeys.hold(C, 1f);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED, runtime.state(JUMP).state(), "firing again, now from the key it was moved to");

        // Held at zero rather than un-overridden: removing the override hands the key to a device that does not
        // exist here, and the "Minecraft is null" NPE reads like a harness limitation.
        ClientKeys.hold(C, 0f);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(JUMP).state(),
                "and letting go of the NEW key stops it, which is what says the old binding is "
                        + "gone rather than merely joined");
    }

    /**
     * A library nobody has edited is not re-read, asserted as a timer that has to survive.
     *
     * <p>A re-read is destructive by design (a changed context drops its instanced chains, a changed action gets a new
     * runtime), so "has it changed" must be right both ways; wrong in this direction is the quiet one — nothing logged,
     * and no hold anywhere ever completes.
     *
     * <p>Two actions, because the two branches lose different things: a hold on a mapping lives in the binding's
     * instanced chain, which a re-read context drops; a hold on an action lives in its runtime, which a re-read action
     * replaces. They must be separate actions: explicit triggers combine with OR
     * ({@link com.lowdragmc.entitystudio.runtime.input.TriggerGroup}), so on one action the action-level timer is
     * unobservable once the mapping-level hold fires, and the test would cover one branch while claiming two.
     *
     * <p>Also pins what {@code AssetSource} states: a source hands back the same object for an unchanged asset.
     */
    @Test
    void anUnchangedLibraryIsNotReReadWhileSomethingIsMidHold() {
        // the timer on the binding: 0.25 s, nothing on the action
        library.action(PRONE, new InputActionDef());
        // the timer on the action: 0.45 s, nothing on the binding
        library.action(WALK, new InputActionDef().trigger(hold(0.45f)));
        library.context(
                PRONE_CTX,
                new InputContextDef()
                        .bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.25f))))
                        .bind(new InputBinding(W, new InputMappingDef(WALK))));
        ClientKeys.hold(C, 0f);
        ClientKeys.hold(W, 0f);
        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        ClientKeys.hold(C, 1f);
        ClientKeys.hold(W, 1f);

        // 0.40 s: past the binding's hold, short of the action's — the only window in which losing either timer is
        // distinguishable from losing neither
        for (int i = 0; i < 8; i++) {
            runtime.advance(TICK);
        }
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(PRONE).state(),
                "the binding's 0.25 s hold completed and stayed completed — a context re-read "
                        + "would have thrown its instanced chain away and restarted it");
        assertEquals(
                TriggerState.ONGOING,
                runtime.state(WALK).state(),
                "and the action's 0.45 s hold is still on its way, not fired early");

        runtime.advance(TICK);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.TRIGGERED,
                runtime.state(WALK).state(),
                "which fires at 0.50 s, the moment it was always going to — so an action nobody "
                        + "edited kept the runtime it had");
    }

    /** Editing an action — its triggers, not its bindings — is picked up the same way. */
    @Test
    void anEditedActionIsPickedUpToo() {
        library.action(PRONE, new InputActionDef());
        library.context(PRONE_CTX, new InputContextDef().bind(new InputBinding(C, new InputMappingDef(PRONE))));
        ClientKeys.hold(C, 0f);
        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        ClientKeys.hold(C, 1f);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(PRONE).state(), "no trigger: bare value");

        // the author decides it should need holding, and saves
        library.action(PRONE, new InputActionDef().trigger(hold(0.22f)));
        runtime.advance(TICK);
        assertEquals(
                TriggerState.ONGOING,
                runtime.state(PRONE).state(),
                "the hold the author just typed is being counted, from now");
    }

    // ---- input tags ----

    /**
     * An action carrying input tags tells them once as it starts triggering and once as it stops — never once a frame
     * for as long as it is held, where Lyra presses every frame. A hold's tags go down only when the hold is met, and an
     * action without tags tells nothing.
     */
    @Test
    void anActionsInputTagsGoDownAsItTriggersAndUpAsItStops() {
        GameplayTag block = GameplayTag.of("input.estest_runtime.block");
        GameplayTag charge = GameplayTag.of("input.estest_runtime.charge");
        library.action(JUMP, new InputActionDef().inputTags(block));
        library.action(PRONE, new InputActionDef().inputTags(charge).trigger(hold(0.12f)));
        library.action(WALK, new InputActionDef());
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP)))
                        .bind(new InputBinding(C, new InputMappingDef(PRONE)))
                        .bind(new InputBinding(W, new InputMappingDef(WALK))));
        ClientKeys.hold(SPACE, 0f);
        ClientKeys.hold(C, 0f);
        ClientKeys.hold(W, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertTrue(edges().isEmpty(), "nothing down, nothing told");

        ClientKeys.hold(SPACE, 1f);
        ClientKeys.hold(W, 1f);
        runtime.advance(TICK);
        assertEquals(List.of("+input.estest_runtime.block"), edges(), "down: once, the untagged walk not at all");
        runtime.advance(TICK);
        runtime.advance(TICK);
        assertTrue(edges().isEmpty(), "held: nothing more");
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        assertEquals(List.of("-input.estest_runtime.block"), edges(), "up: once");

        ClientKeys.hold(C, 1f);
        runtime.advance(TICK);
        assertTrue(edges().isEmpty(), "a hold not yet met tells nothing");
        runtime.advance(TICK);
        runtime.advance(TICK);
        assertEquals(List.of("+input.estest_runtime.charge"), edges(), "met: down");
        ClientKeys.hold(C, 0f);
        runtime.advance(TICK);
        assertEquals(List.of("-input.estest_runtime.charge"), edges(), "let go: up");
    }

    /** A key held as its context goes still comes up: the action's last evaluation drops it, and its tags with it. */
    @Test
    void aTaggedActionWhoseContextGoesComesUp() {
        GameplayTag block = GameplayTag.of("input.estest_runtime.block");
        library.action(JUMP, new InputActionDef().inputTags(block));
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(List.of("+input.estest_runtime.block"), edges());
        runtime.pop(ON_FOOT);
        runtime.advance(TICK);
        assertEquals(List.of("-input.estest_runtime.block"), edges(), "⭐ up as its context went, the key still down");
    }

    /**
     * Two actions sharing a tag press it once: it goes down with the first and up with the last, so letting go of one
     * key while the other is held does not let go of the tag.
     */
    @Test
    void aTagTwoActionsShareGoesDownOnceAndUpWithTheLast() {
        GameplayTag attack = GameplayTag.of("input.estest_runtime.attack");
        library.action(JUMP, new InputActionDef().inputTags(attack));
        library.action(WALK, new InputActionDef().inputTags(attack));
        library.context(
                ON_FOOT,
                new InputContextDef()
                        .bind(new InputBinding(SPACE, new InputMappingDef(JUMP)))
                        .bind(new InputBinding(W, new InputMappingDef(WALK))));
        ClientKeys.hold(SPACE, 0f);
        ClientKeys.hold(W, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);

        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        ClientKeys.hold(W, 1f);
        runtime.advance(TICK);
        assertEquals(List.of("+input.estest_runtime.attack"), edges(), "down once, for two keys");
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        assertTrue(edges().isEmpty(), "⭐ one let go, the other still holds it");
        ClientKeys.hold(W, 0f);
        runtime.advance(TICK);
        assertEquals(List.of("-input.estest_runtime.attack"), edges(), "up with the last");
    }

    /** An action whose tags are edited while its key is held lets go of the tags it went down with. */
    @Test
    void anActionEditedWhileHeldLetsGoOfTheTagsItPressed() {
        GameplayTag before = GameplayTag.of("input.estest_runtime.before");
        GameplayTag after = GameplayTag.of("input.estest_runtime.after");
        library.action(JUMP, new InputActionDef().inputTags(before));
        library.context(ON_FOOT, new InputContextDef().bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 0f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(TICK);
        assertEquals(List.of("+input.estest_runtime.before"), edges());

        library.action(JUMP, new InputActionDef().inputTags(after));
        runtime.advance(TICK);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(TICK);
        runtime.advance(TICK);
        List<String> told = edges();
        assertTrue(told.contains("-input.estest_runtime.before"), "⭐ the tag it went down with comes up: " + told);
        assertTrue(!told.contains("-input.estest_runtime.after"), "not one it never pressed: " + told);
    }

    /** What the runtime would tell the body since the last read, as "+tag" for down and "-tag" for up. */
    private List<String> edges() {
        List<String> told = new ArrayList<>();
        runtime.drainTagEdges(
                edge -> told.add((edge.pressed() ? "+" : "-") + edge.tag().name()));
        return told;
    }

    // ---- helpers ----

    private static HoldTrigger hold(float seconds) {
        HoldTrigger trigger = new HoldTrigger();
        trigger.holdSeconds = seconds;
        return trigger;
    }

    private static TapTrigger tap(float seconds) {
        TapTrigger trigger = new TapTrigger();
        trigger.releaseSeconds = seconds;
        return trigger;
    }

    /**
     * The client's input assets, handed over as the definition objects themselves, as a library answers. The encoded
     * form is {@code InputCodecsTest}'s.
     */
    private static final class Library implements AssetSource {

        private final Map<String, InputActionDef> actions = new HashMap<>();
        private final Map<String, InputContextDef> contexts = new HashMap<>();

        /** The reference is given here: an asset does not know its own name, the library it is stored in does. */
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
