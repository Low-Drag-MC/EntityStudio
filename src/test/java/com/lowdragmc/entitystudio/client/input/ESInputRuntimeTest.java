package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.testsupport.EmptyLibrary;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;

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
     * from nothing.</b> {@code MoveFlagRegistryTest} has already been bitten once by a sibling test
     * left holding a global registry, and the failure was four unrelated tests going red in an order
     * nobody chose.
     */
    @BeforeEach
    void install() {
        runtime.clear();
        ClientKeys.clearOverrides();
        PrefabAssets.installClient(library);
    }

    @AfterEach
    void uninstall() {
        runtime.clear();
        ClientKeys.clearOverrides();
        PrefabAssets.installClient(null);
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
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(MOUNTED, new InputContextDef()
                .bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X),
                        new InputMappingDef(WALK))));

        // ⚠️ Held at rest rather than left alone: an un-overridden key falls through to the real
        // device, which off a client thread is a null Minecraft. See ClientKeys#hold.
        ClientKeys.hold(SPACE, 0f);

        assertFalse(runtime.consumesMouse(), "nothing pushed, nothing taken over");

        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertFalse(runtime.consumesMouse(),
                "a context that binds keys but not the mouse must leave the camera alone");

        runtime.push(MOUNTED);
        runtime.advance(TICK);
        assertTrue(runtime.consumesMouse(), "and one that binds a mouse axis takes it");

        runtime.pop(MOUNTED);
        runtime.advance(TICK);
        assertFalse(runtime.consumesMouse(), "and gives it back when it goes");
    }

    // ---- the latch: what a simulation tick sees of the frames it spanned ----

    /**
     * ⚠️⚠️ <b>A tap that begins and ends between two simulation ticks must still reach the request.</b>
     *
     * <p>Evaluation runs on the <b>frame</b> clock, the way Unreal's does
     * ({@code ProcessInputStack} is called from {@code PlayerTick}, per frame). The request is a
     * <b>snapshot</b> taken on the simulation tick. So an action can start, trigger and complete
     * entirely inside the gap between two snapshots, and a consumer comparing levels — or reading
     * {@code event()}, which is only ever the <i>last frame's</i> transition — sees nothing at all.
     *
     * <p>50 ms is comfortably inside a human tap, and "the key I definitely pressed did nothing" is
     * the kind of bug that gets reported as "the game feels laggy". That is the same sentence
     * {@code ClientKeyEdges} was written for; this is the same problem one layer up, at the point
     * where a level becomes a snapshot.
     *
     * <p>Hence the latch: <b>the union of everything that fired since the last snapshot consumed
     * it</b>. Drained by the runtime at the tick boundary rather than by whoever read it, because
     * two producers on one entity would otherwise eat each other's events.
     */
    @Test
    void aTapEntirelyBetweenTwoSnapshotsIsStillSeen() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        runtime.push(ON_FOOT);

        // four frames at 240 Hz — comfortably inside one 50 ms tick
        float frame = 1f / 240f;
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(frame);
        runtime.advance(frame);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(frame);
        runtime.advance(frame);

        // the level is back to nothing and the last frame's transition is long gone
        assertEquals(TriggerState.NONE, runtime.state(JUMP).state());
        assertEquals(TriggerEvent.NONE, runtime.state(JUMP).event(),
                "the instant event is the last FRAME's, which is exactly why it cannot be the "
                        + "thing a snapshot reads");

        assertTrue(runtime.state(JUMP).firedSinceSnapshot(TriggerEvent.TRIGGERED),
                "the tap happened, and the tick that follows has to be able to act on it");
        assertTrue(runtime.state(JUMP).firedSinceSnapshot(TriggerEvent.COMPLETED),
                "including that it ended — a release handler must not be lost either");
    }

    /** ⚠️ Consumed once. A latch nobody clears would fire the same tap on every later tick. */
    @Test
    void theLatchIsClearedAtTheTickBoundary() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        runtime.push(ON_FOOT);

        ClientKeys.hold(SPACE, 1f);
        runtime.advance(1f / 240f);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(1f / 240f);
        assertTrue(runtime.state(JUMP).firedSinceSnapshot(TriggerEvent.TRIGGERED));

        runtime.endSimTick();

        assertFalse(runtime.state(JUMP).firedSinceSnapshot(TriggerEvent.TRIGGERED),
                "the snapshot consumed it; a second tick must not act on the same tap again");
        assertFalse(runtime.state(JUMP).firedSinceSnapshot(TriggerEvent.COMPLETED));
    }

    /**
     * ⚠️ The latch is a <b>union</b>, not the last thing that happened. A press that starts and
     * triggers on one frame and completes on another has done all three, and a snapshot that
     * remembered only the newest would drop the press.
     */
    @Test
    void theLatchIsTheUnionOfEveryEventInTheGap() {
        library.action(JUMP, new InputActionDef());
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        runtime.push(ON_FOOT);

        float frame = 1f / 240f;
        ClientKeys.hold(SPACE, 1f);
        runtime.advance(frame);
        ClientKeys.hold(SPACE, 0f);
        runtime.advance(frame);

        ActionInstance jump = runtime.state(JUMP);
        assertTrue(jump.firedSinceSnapshot(TriggerEvent.STARTED),
                "a Down trigger reaches TRIGGERED on the first frame and fires STARTED with it — "
                        + "see TriggerEvent.Internal.STARTED_AND_TRIGGERED");
        assertTrue(jump.firedSinceSnapshot(TriggerEvent.TRIGGERED));
        assertTrue(jump.firedSinceSnapshot(TriggerEvent.COMPLETED));
        assertFalse(jump.firedSinceSnapshot(TriggerEvent.CANCELED),
                "and nothing it did not do");
    }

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
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 1f);

        assertTrue(runtime.push(ON_FOOT), "the asset resolves, so the push takes");
        assertTrue(runtime.push(ON_FOOT), "and something else wants it too");
        assertEquals(2, runtime.pushCount(ON_FOOT));
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(), "the key is bound");

        runtime.pop(ON_FOOT);
        assertTrue(runtime.isPushed(ON_FOOT), "one holder let go, the other has not");
        assertEquals(1, runtime.pushCount(ON_FOOT));
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(),
                "and the key is still bound, which is the whole point of counting");

        runtime.pop(ON_FOOT);
        assertFalse(runtime.isPushed(ON_FOOT));
        assertEquals(0, runtime.pushCount(ON_FOOT));
        runtime.advance(TICK);
        assertFalse(runtime.isActive(), "nothing is bound any more");
        assertEquals(TriggerState.NONE, runtime.state(JUMP).state(),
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
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 1f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);

        assertFalse(runtime.push("estest:not_in_this_library"), "it could not be resolved");
        assertFalse(runtime.isPushed("estest:not_in_this_library"));
        assertEquals(0, runtime.pushCount("estest:not_in_this_library"));

        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(),
                "and what was already bound is untouched");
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
        library.context(WALK_CTX, new InputContextDef()
                .bind(new InputBinding(W, new InputMappingDef(WALK))));
        library.context(PRONE_CTX, new InputContextDef()
                .bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.22f)))));

        ClientKeys.hold(W, 1f);
        ClientKeys.hold(C, 1f);
        runtime.push(WALK_CTX);
        for (int i = 0; i < 20; i++) {
            runtime.advance(TICK);
        }
        assertEquals(TriggerState.TRIGGERED, runtime.state(WALK).state(), "what was asked for runs");
        assertEquals(TriggerState.NONE, runtime.state(PRONE).state(), "what was not, does not");
        assertEquals(0f, runtime.state(PRONE).elapsedSeconds(), 0f,
                "and it was not being timed in the background either");

        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(),
                "the hold starts when the context arrives — a second of held key before that "
                        + "counted for nothing");
        for (int i = 0; i < 4; i++) {
            runtime.advance(TICK);
        }
        assertEquals(TriggerState.TRIGGERED, runtime.state(PRONE).state(),
                "and completes 0.22 s after that, not before");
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
        library.context(ON_FOOT, new InputContextDef().priority(0)
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        library.context(MOUNTED, new InputContextDef().priority(10)
                .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 1f);

        // pushed in the "wrong" order on purpose: the answer is decided by the authored priority,
        // not by which happened to be pushed first
        runtime.push(ON_FOOT);
        runtime.push(MOUNTED);
        runtime.advance(TICK);

        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state(),
                "the overlay owns the key");
        assertEquals(TriggerState.NONE, runtime.state(JUMP).state(),
                "and the context underneath does not see it at all");

        runtime.pop(MOUNTED);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(),
                "the key comes back when the overlay goes");
        assertEquals(TriggerState.NONE, runtime.state(DISMOUNT).state(),
                "and the overlay's action stops answering");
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
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP)))
                .bind(new InputBinding(SPACE, new InputMappingDef(DISMOUNT))));
        ClientKeys.hold(SPACE, 1f);

        runtime.push(ON_FOOT);
        runtime.advance(TICK);

        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state());
        assertEquals(TriggerState.TRIGGERED, runtime.state(DISMOUNT).state());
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
        library.context(PRONE_CTX, new InputContextDef()
                .bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.22f)))));
        library.context(WALK_CTX, new InputContextDef()
                .bind(new InputBinding(W, new InputMappingDef(WALK))));

        ClientKeys.hold(C, 1f);
        ClientKeys.hold(W, 1f);
        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        runtime.advance(TICK);
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(),
                "0.10 s in, on the way to 0.22");

        runtime.push(WALK_CTX);          // a second prefab arrives; the binding list is rebuilt
        runtime.advance(TICK);
        runtime.advance(TICK);
        // ⚠️ Without this the test would pass against a runtime that ignored the second push
        // entirely — there would be no rebuild to survive, and the assertion below would be
        // measuring nothing.
        assertEquals(TriggerState.TRIGGERED, runtime.state(WALK).state(),
                "the second context really was taken on, so a rebuild really happened");
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(),
                "0.20 s in: still short of the hold, so it has not fired early either");

        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(PRONE).state(),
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
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(SPACE, new InputMappingDef(JUMP))));
        ClientKeys.hold(SPACE, 1f);
        ClientKeys.hold(C, 1f);
        runtime.push(ON_FOOT);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state());

        // the author rebinds it onto C and saves; nothing pushes or pops
        library.context(ON_FOOT, new InputContextDef()
                .bind(new InputBinding(C, new InputMappingDef(JUMP))));
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(JUMP).state(),
                "still firing, now from the key it was moved to");

        // ⚠️ Held at zero rather than un-overridden. Removing the override hands the key back to a
        // device that does not exist here, and the NPE that produces says "Minecraft is null" —
        // which reads like a harness limitation rather than the test asking the wrong question.
        ClientKeys.hold(C, 0f);
        runtime.advance(TICK);
        assertEquals(TriggerState.NONE, runtime.state(JUMP).state(),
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
     * <p>It also pins a requirement on the asset library that nothing else states: {@code
     * PrefabAssets.Resolver} must hand back the same tag object for an unchanged asset. A resolver
     * that copied per call would fail here.
     */
    @Test
    void anUnchangedLibraryIsNotReReadWhileSomethingIsMidHold() {
        // the timer on the binding: 0.25 s, nothing on the action
        library.action(PRONE, new InputActionDef());
        // the timer on the action: 0.45 s, nothing on the binding
        library.action(WALK, new InputActionDef().trigger(hold(0.45f)));
        library.context(PRONE_CTX, new InputContextDef()
                .bind(new InputBinding(C, new InputMappingDef(PRONE).trigger(hold(0.25f))))
                .bind(new InputBinding(W, new InputMappingDef(WALK))));
        ClientKeys.hold(C, 1f);
        ClientKeys.hold(W, 1f);
        runtime.push(PRONE_CTX);

        // 0.40 s: past the binding's hold, short of the action's, so both timers are demonstrably
        // running and exactly one has finished. That is the only window in which losing either is
        // distinguishable from losing neither.
        for (int i = 0; i < 8; i++) {
            runtime.advance(TICK);
        }
        assertEquals(TriggerState.TRIGGERED, runtime.state(PRONE).state(),
                "the binding's 0.25 s hold completed and stayed completed — a context re-read "
                        + "would have thrown its instanced chain away and restarted it");
        assertEquals(TriggerState.ONGOING, runtime.state(WALK).state(),
                "and the action's 0.45 s hold is still on its way, not fired early");

        runtime.advance(TICK);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(WALK).state(),
                "which fires at 0.50 s, the moment it was always going to — so an action nobody "
                        + "edited kept the runtime it had");
    }

    /** Editing an action — its triggers, not its bindings — is picked up the same way. */
    @Test
    void anEditedActionIsPickedUpToo() {
        library.action(PRONE, new InputActionDef());
        library.context(PRONE_CTX, new InputContextDef()
                .bind(new InputBinding(C, new InputMappingDef(PRONE))));
        ClientKeys.hold(C, 1f);
        runtime.push(PRONE_CTX);
        runtime.advance(TICK);
        assertEquals(TriggerState.TRIGGERED, runtime.state(PRONE).state(), "no trigger: bare value");

        // the author decides it should need holding, and saves
        library.action(PRONE, new InputActionDef().trigger(hold(0.22f)));
        runtime.advance(TICK);
        assertEquals(TriggerState.ONGOING, runtime.state(PRONE).state(),
                "the hold the author just typed is being counted, from now");
    }

    // ---- helpers ----

    private static HoldTrigger hold(float seconds) {
        HoldTrigger trigger = new HoldTrigger();
        trigger.holdSeconds = seconds;
        return trigger;
    }

    /**
     * The client's asset library, as a map of encoded tags.
     *
     * <p>Handed over as the objects themselves, because that is now what a resolver answers: the
     * asset <b>is</b> the definition. The encoded form is exercised where it belongs, by
     * {@code InputCodecsTest}.
     */
    private static final class Library extends EmptyLibrary {

        private final Map<String, InputActionDef> actions = new HashMap<>();
        private final Map<String, InputContextDef> contexts = new HashMap<>();

        /**
         * ⚠️ The reference is given here rather than read off the definition. An asset does not know
         * its own name — the library it is stored in does — which is exactly what a resolver is.
         */
        void action(String ref, InputActionDef def) {
            actions.put(ref, def);
        }

        void context(String ref, InputContextDef def) {
            contexts.put(ref, def);
        }

        @Nullable
        @Override
        public InputActionDef inputAction(String ref) {
            return actions.get(ref);
        }

        @Nullable
        @Override
        public InputContextDef inputContext(String ref) {
            return contexts.get(ref);
        }
    }
}
