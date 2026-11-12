package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.CameraType;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * <b>The context stack: what is bound, what is masked, and what is not evaluated at all.</b>
 *
 * <p>Three of the properties asserted here were requirements before they were code — "add and remove
 * contexts", "the manager does not process actions nobody depends on", "a higher-priority context
 * wins" — and every one of them fails <i>silently</i>. A stack that latches instead of counting
 * leaves a weapon's bindings live after the weapon is gone; a runtime that evaluates everything in
 * the library burns time on actions no prefab asked for and, worse, runs their hold timers in the
 * background so that binding one later fires it instantly; masking that does not happen means Space
 * both jumps and dismounts.
 *
 * <p><b>Runnable without a game, on purpose.</b> {@link ClientKeys#sample} consults its overrides
 * before it touches {@code Minecraft}, so a key that has been {@linkplain ClientKeys#hold held} never
 * reaches one — the same seam the UI scenarios press, used here where there is no window at all.
 * Everything else this class touches is the asset library, which is installed below.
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
     * ⚠️ {@link InputCodecs} writes through LDLib2's persisted-field parser, which resolves an
     * accessor per type on first use — without these registered every asset here fails to encode
     * with {@code "No payload found for class float"}, a message about the harness that says nothing
     * about the runtime under test. In a launched game they are registered at mod init.
     */
    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    private final Library library = new Library();
    private final ESInputRuntime runtime = ESInputRuntime.get();

    /**
     * ⚠️ <b>One keyboard means one runtime, so everything here is global and every test has to start
     * from nothing.</b> This suite has been bitten once already by a sibling test left holding a
     * global registry (the move-flag registry, since removed), and the failure was four unrelated
     * tests going red in an order nobody chose.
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
     * ⚠️ <b>The mouse is only taken over while an active context actually binds it.</b>
     *
     * <p>{@code MouseHandlerMixin} asks this to decide whether vanilla still turns the player, and
     * the narrowness is the point: cancelling the turn for every driven player would freeze the
     * camera of anyone whose author had not written a look handler yet. "The camera stopped" is a
     * far worse failure than a feature being unreachable, and it is the fifth time this project has
     * been about to suppress a whole method to get at one line of it.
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

        // ⚠️ Held at rest rather than left alone: an un-overridden key falls through to the real
        // device, which off a client thread is a null Minecraft. See ClientKeys#hold.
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

    // ---- the latch: what a simulation tick sees of the frames it spanned ----

    // ---- the stack ----

    /**
     * ⚠️ <b>Pushes are counted, and the count is what decides whether the keys are live.</b>
     *
     * <p>Unreal's {@code CountRegistrations}, which it makes opt-in and this makes the only
     * behaviour: two prefabs on one entity may want the same context and neither may take it from the
     * other. The second half of each pair is the load-bearing one — the counter agreeing with itself
     * proves nothing if the bindings were dropped on the first pop anyway.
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
     * A context this side cannot resolve says so, and leaves everything else alone.
     *
     * <p>The honest answer for a server, a proxy client, or a prefab referencing a mod that is not
     * installed. Returning true and binding nothing would make "the keys did nothing" the only
     * symptom of a missing asset.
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
     * ⚠️⚠️ <b>An action no pushed context mentions is not evaluated — and "not evaluated" is asserted
     * as a fact about time, not as a state.</b>
     *
     * <p>This is the requirement the design was asked for in the first place. A runtime that
     * evaluated every action in the library would still report {@code NONE} for an unbound one
     * <i>if</i> nothing was pressed, so a test that only pressed nothing would pass against exactly
     * the implementation this forbids. So the key is held for a whole second first: a background
     * evaluation would have completed the 0.22 s hold long ago, and the action would fire on the tick
     * its context arrived instead of a quarter-second later.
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
     * Asking about an action nothing has ever heard of is answered, silently.
     *
     * <p>A blueprint node reads an action by name and the name may be misspelled, or belong to a mod
     * that is not installed. Null would put the same branch in every read node; a throw would take a
     * character's whole script down over a typo.
     */
    @Test
    void askingAboutAnUnknownActionIsAnsweredRatherThanThrown() {
        var silent = runtime.state("estest:no_such_action");
        assertNotNull(silent);
        assertEquals(TriggerState.NONE, silent.state());
        assertEquals(TriggerEvent.NONE, silent.event());
        assertFalse(silent.fires(TriggerEvent.TRIGGERED));
    }

    // ---- priority ----

    /**
     * ⚠️ <b>The higher-priority context takes the key and the lower one does not see it.</b>
     *
     * <p>What makes "while mounted" an overlay rather than a rewrite: Space is Jump on foot and
     * Dismount on a horse, and both contexts are pushed at once. Without the mask both fire, and the
     * player dismounts every time they try to jump.
     *
     * <p>The second half — popping the overlay hands the key back — is what makes it an overlay
     * rather than a permanent claim.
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

    // ---- a key already down as the bindings change ----

    /**
     * ⭐⭐ <b>The click that put an aim down is not also a swing.</b> An overlay binds the left button to confirm,
     * over a context binding it to a tapped attack; the confirm takes the overlay away with the button still
     * down, and the attack's binding goes live under a press it never saw. Unreal's answer
     * ({@code FModifyContextOptions::bIgnoreAllPressedKeysUntilRelease}, on by default,
     * {@code EnhancedInputSubsystemInterface.cpp:1170-1184}): a key already down means nothing to an on/off
     * action it newly binds until it has been let go. Before it, the release that ended the confirm was a tap.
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
     * ⚠️ <b>…but never within one context, and that is not an oversight.</b>
     *
     * <p>A context binding Space to both Jump and Dodge — one of them chorded — means both. Masking
     * inside a context would make a chord inexpressible, which is the feature the mask exists
     * alongside rather than instead of.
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
     * ⚠️⚠️ <b>A context filtered to a perspective binds nothing in the other one, and pressing F5
     * hands its keys straight over.</b>
     *
     * <p>The feature this exists for: "the light attack is the left button from behind the shoulder,
     * and vanilla's left button inside the head". Without the filter being applied at rebuild time the
     * binding is live in both, and the author's only recourse is a branch in every handler.
     *
     * <p>⚠️ Asserted in both directions with the key <b>physically held</b>, so what is being measured is the
     * arrangement rather than the press: a runtime that ignored the filter would fire in first person, and one
     * that never rebuilt on a perspective change would stay silent after the switch and the press after it.
     * Held <i>through</i> the switch it waits to be let go, as any key already down does when a binding goes
     * live ({@link #aKeyHeldOverTheChangeMeansNothingToWhatItNewlyBindsUntilLetGo}).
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
     * ⚠️⚠️⚠️ <b>A context that is not live does not mask a lower-priority one either.</b>
     *
     * <p>The reason the filter is applied <i>before</i> the keys are claimed. A third-person overlay at
     * priority 10 that still owned Space in first person would leave the first-person context's own
     * binding dead — and the symptom is a key that does nothing in one perspective while both assets
     * look correct, which is as close to unfindable as this framework gets.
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
     * ⚠️⚠️ <b>Suppression is a property of the live contexts, and follows them exactly.</b>
     *
     * <p>Read at the one moment a click can still be stopped, so every failure here is a click that
     * either does two things at once (the prefab's attack and vanilla's) or does nothing at all. The
     * perspective half is the one an author asked for: turn vanilla's left click off behind the
     * shoulder, leave it alone inside the head.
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
     * ⚠️ <b>Answered without waiting for a frame.</b>
     *
     * <p>Vanilla handles its keybinds inside the same client tick this runtime reconciles in, and the
     * frame that would otherwise rebuild comes afterwards — so the very first click after a prefab is
     * put on would be answered from the previous arrangement. Every assertion above is made with no
     * {@code advance} in between, which is what pins that.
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

    // ---- rebuilding ----

    /**
     * ⚠️⚠️ <b>Pushing something unrelated must not restart a hold that is halfway to firing.</b>
     *
     * <p>Contexts are pushed and popped by prefabs arriving and leaving, which happens while somebody
     * is mid-press: mount something, pick something up, and the crawl you were half a second into
     * starts again from zero. Unreal has to reinstate this by hand
     * ({@code UInputTrigger::OnTriggerReinstanced}); here it falls out of a binding that is still
     * pushed being literally the same object, and so keeping the chain instanced against it.
     *
     * <p>The hold is on the <b>mapping</b> rather than the action deliberately. An action's timers
     * live in a runtime the rebuild keeps by name anyway, so a hold authored there would survive even
     * an implementation that threw every binding away — which is the implementation this is here to
     * forbid.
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
        // ⚠️ Without this the test would pass against a runtime that ignored the second push
        // entirely — there would be no rebuild to survive, and the assertion below would be
        // measuring nothing.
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
     * ⚠️ An asset saved over in the editor is picked up by a context that is already pushed.
     *
     * <p>The workflow this framework is for: bind a key, run, change your mind, save, run again —
     * without leaving the world. The rest of the project answers this by comparing the identity of
     * the tag the library hands back ({@code PlayerInputComponent}, {@code AnimationBlueprint}
     * component) and this does the same, because the alternative is an editor whose input assets are
     * the only ones that need a reload to take effect.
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

        // ⚠️ Held at zero rather than un-overridden. Removing the override hands the key back to a
        // device that does not exist here, and the NPE that produces says "Minecraft is null" —
        // which reads like a harness limitation rather than the test asking the wrong question.
        ClientKeys.hold(C, 0f);
        runtime.advance(TICK);
        assertEquals(
                TriggerState.NONE,
                runtime.state(JUMP).state(),
                "and letting go of the NEW key stops it, which is what says the old binding is "
                        + "gone rather than merely joined");
    }

    /**
     * ⚠️⚠️ <b>A library nobody has edited is not re-read, and the assertion is a timer that has to
     * survive.</b>
     *
     * <p>The re-read is by design destructive: a context that changed drops its instanced chains, an
     * action that changed gets a new runtime. So the check for "has it changed" has to be exactly
     * right in both directions, and getting it wrong in <i>this</i> direction is the quiet one —
     * every asset stays correct on disk, nothing is logged, and the only symptom is that no hold
     * anywhere ever completes.
     *
     * <p><b>Two actions, because there are two branches and they lose different things.</b> A hold
     * on a <b>mapping</b> lives in that binding's instanced chain, which a re-read context drops; a
     * hold on an <b>action</b> lives in its runtime, which a re-read action replaces. A test
     * carrying only one of them leaves the other branch free to re-read on every tick for ever.
     *
     * <p>⚠️ They have to be two <i>separate</i> actions rather than one action holding both. Explicit
     * triggers combine with OR ({@link com.lowdragmc.entitystudio.runtime.input.TriggerGroup}), so an
     * action-level hold cannot hold back a mapping-level hold that has already fired — put them on
     * one action and the action's timer becomes unobservable, and the test quietly covers one branch
     * while claiming two.
     *
     * <p>It also pins a requirement on the asset library that {@code AssetSource} states: a source
     * must hand back the same object for an unchanged asset. One that copied per call would fail here.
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

        // 0.40 s: past the binding's hold, short of the action's, so both timers are demonstrably
        // running and exactly one has finished. That is the only window in which losing either is
        // distinguishable from losing neither.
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
     * The client's input assets, as maps of definitions.
     *
     * <p>Handed over as the objects themselves, because that is what a library answers: the asset
     * <b>is</b> the definition. The encoded form is exercised where it belongs, by
     * {@code InputCodecsTest}.
     */
    private static final class Library implements AssetSource {

        private final Map<String, InputActionDef> actions = new HashMap<>();
        private final Map<String, InputContextDef> contexts = new HashMap<>();

        /**
         * ⚠️ The reference is given here rather than read off the definition. An asset does not know
         * its own name — the library it is stored in does.
         */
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
