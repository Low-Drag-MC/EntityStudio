package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.ActionRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which input contexts are active, and what every action they mention is worth this tick.</b>
 *
 * <p>Unreal's {@code UEnhancedInputLocalPlayerSubsystem} plus the {@code UEnhancedPlayerInput} it
 * owns. One instance, because there is one keyboard: this is the same reasoning the deleted
 * possession tables used, and it was wrong <i>there</i> for a reason that does not apply here —
 * those were keyed by entity id in a JVM that runs both a client and a server with matching ids, so
 * the server's records were reachable from the client thread. Nothing here is keyed by anything a
 * server has, and the whole class is unreachable from the server dist.
 *
 * <h2>Contexts are reference counted</h2>
 *
 * <p>Two prefabs on one entity may want the same context and neither may take it from the other, so
 * {@link #push} counts up and {@link #pop} counts down — Unreal's
 * {@code EMappingContextRegistrationTrackingMode::CountRegistrations}, which it makes opt-in and we
 * make the only behaviour. Nobody has yet described a case where "remove it however many times it
 * was added" is what somebody meant.
 *
 * <p><b>An action nobody has pushed a context for is not evaluated at all</b>, which is the
 * requirement this design was asked for in the first place: no listener, no work.
 *
 * <h2>Priority masks keys, at build time</h2>
 *
 * <p>When two active contexts bind the same key, the higher-priority one takes it and the lower one
 * does not see it. Decided when the binding list is rebuilt rather than per tick, so what an action
 * is worth does not depend on the order things were evaluated in — Unreal draws the line in the same
 * place ({@code RebuildControlMappings}).
 *
 * <p>⚠️ <b>Masking is per key across contexts, never within one.</b> A context binding Space to both
 * Jump and Dodge (one of them chorded) means both, which is the whole point of chords; a
 * <i>lower-priority</i> context binding Space means nothing while the higher one is pushed.
 *
 * <h2>A context is live in a perspective, or it is not there at all</h2>
 *
 * <p>{@link InputContextDef#perspective} gates a whole context on which perspective the player is
 * looking through, and the gate is applied <b>before</b> its keys are claimed — so a third-person
 * context does not own the left button in first person, and does not
 * {@linkplain #suppresses suppress} vanilla's use of it either. One concept, both answers; see the
 * field's own note on why that is not two fields.
 */
public final class ESInputRuntime {

    private static final ESInputRuntime INSTANCE = new ESInputRuntime();

    public static ESInputRuntime get() {
        return INSTANCE;
    }

    private ESInputRuntime() {}

    /** Pushed contexts by asset reference, with how many times each was asked for. */
    private final Map<String, Pushed> pushed = new LinkedHashMap<>();

    /** One per action any pushed context mentions. Survives a rebuild — see {@link #rebuild}. */
    private final Map<String, Bound> actions = new HashMap<>();

    /** Flattened, priority-masked, with instanced trigger and modifier chains. */
    private List<Live> live = List.of();

    /** Reused so a rebuild does not throw away a hold that is halfway done. */
    private final Map<InputBinding, Live> liveByBinding = new HashMap<>();

    /**
     * Bindings that went live while their key was already down, deaf to it until it comes up — Unreal's
     * {@code FEnhancedActionKeyMapping::bShouldBeIgnored}. By identity: a live binding is a record of chains.
     */
    private final Set<Live> heldOver = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * Whether the next rebuild leaves the keys already down alone — Unreal's
     * {@code bIgnoreAllPressedKeysUntilReleaseOnRebuild}: on, unless a push or pop since the last rebuild said
     * otherwise, and on again after it.
     */
    private boolean ignoreHeldOnRebuild = true;

    private boolean dirty;
    private float now;

    /**
     * Which perspective the player is looking through, as {@code ESClientInput} last measured it.
     *
     * <p>⚠️ <b>Pushed in rather than read from {@code Minecraft} here</b>, and that is not ceremony:
     * every test in {@code ESInputRuntimeTest} runs this class with no game behind it, and one
     * {@code options.getCameraType()} on this path would turn all of them into an NPE about a null
     * client. The client driver already measures the view for the look delta on the same hook.
     */
    private ViewPerspective perspective = ViewPerspective.NONE;

    /**
     * What the live contexts are suppressing. Recomputed by {@link #rebuild}, never per click.
     *
     * <p>Reused rather than replaced: a rebuild happens when a prefab arrives or the camera changes,
     * and an {@link EnumSet} allocation per change is the kind of garbage this class is written to
     * avoid everywhere else.
     */
    private final EnumSet<VanillaInteraction> suppressed = EnumSet.noneOf(VanillaInteraction.class);

    /**
     * A pushed context, and the tag it was decoded from.
     *
     * <p>The definition is the identity {@link #refreshAssets} compares: the library hands back a
     * different object once the author has saved over the asset.
     */
    private record Pushed(InputContextDef def, int count) {}

    /** An action being evaluated, and likewise the definition it came from. */
    private record Bound(ActionRuntime runtime, InputActionDef def) {}

    /** One binding, with chains this runtime owns rather than shares with the asset. */
    private record Live(KeySpec key, String actionId, List<InputTrigger> triggers, List<InputModifier> modifiers) {}

    /** Who took a key in a rebuild: the context, and the action of its first binding on it. */
    private record Claim(String contextRef, String actionId) {}

    // ---- contexts ----

    /**
     * Adds a context, or notes that something else also wants one already present.
     *
     * @param ref the asset reference; resolved through the client library
     * @return whether the context is now active — false means the asset could not be resolved
     */
    public boolean push(String ref) {
        return push(ref, true);
    }

    /**
     * The same, and whether a key already down as it takes effect waits to come up before it means anything —
     * see {@link #pop(String, boolean)}.
     */
    public boolean push(String ref, boolean ignoreHeldKeys) {
        if (ref == null || ref.isEmpty()) {
            return false;
        }
        Pushed existing = pushed.get(ref);
        if (existing != null) {
            pushed.put(ref, new Pushed(existing.def(), existing.count() + 1));
            return true;
        }
        InputContextDef def = ESAssets.client().get(ESAssetKinds.INPUT_CONTEXT, ref);
        if (def == null) {
            EntityStudio.LOGGER.warn(
                    "[es] an input context was pushed that this side cannot "
                            + "resolve: {} — the actions it binds will never fire",
                    ref);
            return false;
        }
        pushed.put(ref, new Pushed(def, 1));
        changed(ignoreHeldKeys);
        return true;
    }

    /** Removes one claim on a context; the context goes when the last one does. */
    public void pop(String ref) {
        pop(ref, true);
    }

    /**
     * The same, and whether a key already down as the change takes effect waits to come up first.
     *
     * @param ignoreHeldKeys Unreal's {@code FModifyContextOptions::bIgnoreAllPressedKeysUntilRelease}, on by
     *                       default there too: an on/off action a key newly means is deaf to that key until it has
     *                       been let go — so the click that put an aim down does not swing once the aim's keys are
     *                       gone and the click is the attack's again. Off, a key held through the change acts at
     *                       once. Every push and pop that changes the stack before the next rebuild has to want it
     *                       for it to be off
     */
    public void pop(String ref, boolean ignoreHeldKeys) {
        Pushed existing = pushed.get(ref);
        if (existing == null) {
            return;
        }
        if (existing.count() > 1) {
            pushed.put(ref, new Pushed(existing.def(), existing.count() - 1));
            return;
        }
        pushed.remove(ref);
        changed(ignoreHeldKeys);
    }

    /**
     * The stack changed: rebuilt before it is next read — Unreal's {@code RequestRebuildControlMappings}, whose
     * options pile up until the rebuild takes them.
     */
    private void changed(boolean ignoreHeldKeys) {
        ignoreHeldOnRebuild &= ignoreHeldKeys;
        dirty = true;
    }

    /** Whether the named context is active at all. */
    public boolean isPushed(String ref) {
        return pushed.containsKey(ref);
    }

    /** How many things are holding it — what a test asserts to prove counting rather than latching. */
    public int pushCount(String ref) {
        Pushed existing = pushed.get(ref);
        return existing == null ? 0 : existing.count();
    }

    /**
     * Drops everything. Leaving a world, or a test tidying up.
     *
     * <p>⚠️ Also drops the action runtimes, and so every hold timer with them. That is right for the
     * two callers — a world that is gone and a test that is finished — and would be wrong for a
     * rebuild, which is why {@link #rebuild} does not do it.
     */
    public void clear() {
        pushed.clear();
        actions.clear();
        liveByBinding.clear();
        heldOver.clear();
        ignoreHeldOnRebuild = true;
        live = List.of();
        consumesMouse = false;
        suppressed.clear();
        perspective = ViewPerspective.NONE;
        dirty = false;
        debugContexts = List.of();
        debugBindings = List.of();
        debugActions = List.of();
    }

    // ---- the view ----

    /**
     * <b>Tells this runtime which perspective the player is looking through.</b> Called by
     * {@code ESClientInput} on both of its hooks, before anything reads the answer.
     *
     * <p>A change rebuilds the binding list, because a context filtered to a perspective is live in
     * that perspective and nowhere else — see {@link InputContextDef#perspective} — so pressing F5 has
     * to be able to hand a key from one context to another, or to vanilla.
     */
    public void perspective(ViewPerspective perspective) {
        ViewPerspective now = perspective == null ? ViewPerspective.NONE : perspective;
        if (this.perspective == now) {
            return;
        }
        this.perspective = now;
        dirty = true;
    }

    /** What a script reads through {@code ActionSource.perspective()}. */
    public ViewPerspective perspective() {
        return perspective;
    }

    /**
     * <b>Whether a live context has turned this vanilla interaction off.</b>
     *
     * <p>Read by {@code ESClientInput}'s interaction gate — the one place a click can still be stopped
     * before anything is sent. Decided at rebuild time like {@link #consumesMouse()}, because the
     * answer only changes when a context is pushed, popped, edited, or falls in or out of the current
     * perspective.
     */
    public boolean suppresses(VanillaInteraction interaction) {
        if (dirty) {
            // ⚠️ Vanilla handles the keybinds inside the same client tick this runtime reconciles in,
            // and the frame that would otherwise rebuild comes after. Without this, the click on the
            // tick a prefab is put on — or the tick F5 is pressed — is answered from the previous
            // arrangement, which is exactly the click an author tests with.
            rebuild();
        }
        return suppressed.contains(interaction);
    }

    // ---- reading ----

    /**
     * What the named action is worth, and what it just did.
     *
     * <p>Answers a silent instance for an action nothing has pushed a context for, rather than null:
     * a blueprint asking about an action whose context is not active is asking a reasonable question
     * with a reasonable answer, and making every read site null-check would be the same branch
     * repeated once per node.
     */
    public ActionInstance state(String actionId) {
        Bound bound = actions.get(actionId);
        return bound == null ? SILENT : bound.runtime().instance();
    }

    /**
     * <b>Whether an active context binds the mouse</b>, and therefore whether the prefab is taking
     * the camera over this frame.
     *
     * <p>Read by {@code MouseHandlerMixin} to decide whether vanilla still turns the player. ⚠️ It
     * has to be this narrow: cancelling the turn for every driven player would freeze the camera of
     * anyone whose author had not written a look handler yet, and "the camera stopped" is a far
     * worse failure than a feature not being reachable.
     *
     * <p>Decided when the binding list is rebuilt rather than scanned per frame — the answer only
     * changes when a context is pushed or popped.
     */
    public boolean consumesMouse() {
        return consumesMouse;
    }

    /** See {@link #consumesMouse()}. Recomputed by {@link #rebuild}. */
    private boolean consumesMouse;

    /** Whether anything at all is bound — the cheap gate before doing per-tick work. */
    public boolean isActive() {
        return !live.isEmpty();
    }

    private static final ActionInstance SILENT = new ActionInstance();

    // ---- what the debugger reads ----
    //
    // Unreal's `showdebug EnhancedInput` (EnhancedInputSubsystemInterfaceDebug.cpp:133-412) works out what each
    // mapping is — live, overridden by a higher context — again while it draws. Ours is decided once, in
    // rebuild(), and used to be thrown away there; it is kept now, as it was decided, so the debugger shows the
    // answer the evaluation is running on rather than a second opinion of it. Built with the binding list, which
    // already allocates its own: a handful of records per push, pop or perspective change, nothing per frame.

    /** Where one binding of a pushed context stands, as the last rebuild decided. */
    public enum BindingStatus {
        /** Its key feeds its action. */
        LIVE,
        /** A higher-priority context binds the same key, and this one does not see it — Unreal's "OVERRIDDEN BY". */
        MASKED,
        /**
         * Its action resolves to nothing on this side, so the key does nothing — said once as a log warning, and
         * here. ⚠️ The key is still <b>taken</b>: a lower-priority context binding it does not see it either.
         */
        UNRESOLVED_ACTION,
        /** Its whole context is not live in the perspective the player is looking through. */
        CONTEXT_OFF
    }

    /**
     * A pushed context as the last rebuild ordered it.
     *
     * @param live whether it is live in the perspective of that rebuild — see {@link InputContextDef#perspective}
     */
    public record ContextView(String ref, int priority, PerspectiveFilter perspective, boolean live) {}

    /**
     * <b>One binding of a pushed context, as the last rebuild decided it</b> — and, for a live one, a window onto
     * the chain this runtime instanced for it, which is where its triggers keep their state.
     *
     * <p>⚠️ The status is the rebuild's and holds until the next one. Whether a live binding is still deaf to a
     * key held through that rebuild ({@link #heldOver}) and what its triggers say ({@link #triggerDebugState})
     * change frame to frame and are read now.
     */
    public final class BindingView {
        private final String contextRef;
        private final KeySpec key;
        private final String actionId;
        private final BindingStatus status;

        @Nullable
        private final Claim maskedBy;

        @Nullable
        private final Live live;

        private BindingView(
                String contextRef,
                KeySpec key,
                String actionId,
                BindingStatus status,
                @Nullable Claim maskedBy,
                @Nullable Live live) {
            this.contextRef = contextRef;
            this.key = key;
            this.actionId = actionId;
            this.status = status;
            this.maskedBy = maskedBy;
            this.live = live;
        }

        /** The context the binding is in, by the reference it was pushed under. */
        public String contextRef() {
            return contextRef;
        }

        public KeySpec key() {
            return key;
        }

        public String actionId() {
            return actionId;
        }

        public BindingStatus status() {
            return status;
        }

        /** For a {@link BindingStatus#MASKED} binding, the context that took its key; empty otherwise. */
        public String maskedByContext() {
            return maskedBy == null ? "" : maskedBy.contextRef();
        }

        /** And the action that context's own binding of the key feeds; empty when not masked. */
        public String maskedByAction() {
            return maskedBy == null ? "" : maskedBy.actionId();
        }

        /**
         * Whether it is live but still deaf to a key that was down as it went live — Unreal's
         * {@code bShouldBeIgnored}, see {@link ESInputRuntime#heldOver}. Cleared when the key comes up.
         */
        public boolean heldOver() {
            return live != null && ESInputRuntime.this.heldOver.contains(live);
        }

        /** What its instanced triggers say of themselves now ({@link InputTrigger#debugState}); empty when not live. */
        public String triggerDebugState() {
            return live == null ? "" : InputTrigger.debugStates(live.triggers());
        }
    }

    /** See {@link #contextsForDebug()}. Replaced whole by {@link #rebuild}. */
    private List<ContextView> debugContexts = List.of();
    /** See {@link #bindingsForDebug()}. Replaced whole by {@link #rebuild}. */
    private List<BindingView> debugBindings = List.of();
    /** See {@link #actionsForDebug()}. Replaced whole by {@link #rebuild}. */
    private List<String> debugActions = List.of();
    /** {@link #suppressed}, read-only — made once, so reading it costs nothing. */
    private final Set<VanillaInteraction> suppressedView = Collections.unmodifiableSet(suppressed);

    /**
     * Every pushed context, highest priority first — the order the keys were handed out in, and the order
     * Unreal's debug view lists them in ({@code EnhancedInputSubsystemInterfaceDebug.cpp:134}). How many times
     * each is pushed is {@link #pushCount}, which can change without a rebuild.
     */
    public List<ContextView> contextsForDebug() {
        return debugContexts;
    }

    /** Every binding of every pushed context, in the order {@link #contextsForDebug()} lists the contexts. */
    public List<BindingView> bindingsForDebug() {
        return debugBindings;
    }

    /**
     * Every action being evaluated — the ones a live binding feeds — sorted by reference, as Unreal sorts them
     * ({@code EnhancedInputSubsystemInterfaceDebug.cpp:253}). What each is worth is {@link #state}.
     */
    public List<String> actionsForDebug() {
        return debugActions;
    }

    /** What an evaluated action's own triggers say of themselves; empty for one not evaluated. */
    public String actionTriggerDebugState(String actionId) {
        Bound bound = actions.get(actionId);
        return bound == null ? "" : bound.runtime().triggerDebugState();
    }

    /**
     * What the live contexts are suppressing, as the last rebuild decided — read-only. The debugger's read: it
     * does not rebuild, where {@link #suppresses} does.
     */
    public Set<VanillaInteraction> suppressedForDebug() {
        return suppressedView;
    }

    // ---- the tick ----

    /**
     * Evaluates every active action once, advancing every trigger's clock by {@code deltaSeconds}.
     *
     * <p><b>Called once per rendered frame</b>, from {@code ESClientInput}. Unreal evaluates in the
     * same place — {@code ProcessInputStack} is reached from {@code APlayerController::PlayerTick},
     * which is an actor tick, and {@code UInputTriggerTimedBase} accumulates that frame's delta
     * straight into {@code HeldDuration}.
     *
     * <p>⚠️ <b>It used to be per simulation tick</b>, on the argument that the request it feeds is
     * per tick. That confused two things: how often the state is <i>maintained</i>, and when it is
     * <i>read</i>. A tap is 50 ms or less, so at 20 Hz a whole press could fall between two
     * evaluations — which is why {@code ClientKeyEdges} had to count edges from GLFW callbacks to
     * see what the sampling missed. Maintaining at frame rate and snapshotting on the tick is the
     * arrangement that does not need to guess.
     *
     * @param deltaSeconds real seconds since the previous evaluation
     */
    public void advance(float deltaSeconds) {
        refreshAssets();
        if (dirty) {
            rebuild();
        }
        now += deltaSeconds;
        // a screen that has just taken the input takes the keys that are down with it — see ClientKeyEdges
        ClientKeyEdges.track();
        boolean withheld = !ClientKeyEdges.gameHasInput();
        if (live.isEmpty()) {
            ClientKeyEdges.drain();
            return;
        }
        for (Bound bound : actions.values()) {
            bound.runtime().beginEvaluation();
        }
        for (int i = 0; i < live.size(); i++) {
            Live binding = live.get(i);
            Bound bound = actions.get(binding.actionId());
            if (bound == null) {
                continue;
            }
            ClientKeys.Sample sample = ClientKeys.sample(binding.key());
            int releases = sample.releases();
            if (!heldOver.isEmpty() && heldOver.contains(binding)) {
                if (releases == 0 && sample.value().isNonZero()) {
                    continue; // still the press it went live under
                }
                // up at last — Unreal clears it on the release itself (EnhancedPlayerInput.cpp:309-324), and
                // that release is not one this binding saw the press of
                heldOver.remove(binding);
                releases = Math.max(0, releases - 1);
            }
            context.edges(sample.presses(), releases);
            bound.runtime().feed(context, binding.triggers(), binding.modifiers(), sample.value(), deltaSeconds);
        }
        context.edges(0, 0);
        for (Bound bound : actions.values()) {
            bound.runtime().endEvaluation(context, deltaSeconds, withheld);
        }
        ClientKeyEdges.drain();
    }

    /**
     * What a trigger is allowed to know. See {@link TriggerContext}.
     *
     * <p><b>One instance, re-aimed per binding</b> rather than one per binding per tick. Safe
     * because a trigger is handed this synchronously and may not keep it — the interface is four
     * reads and nothing on it is worth retaining — and because there is exactly one keyboard, so
     * this class is single-threaded by construction. It was an allocation per bound key per tick
     * for a pair of ints.
     */
    private final class Context implements TriggerContext {
        private int presses;
        private int releases;

        private void edges(int presses, int releases) {
            this.presses = presses;
            this.releases = releases;
        }

        @Override
        public TriggerState stateOf(String actionId) {
            return state(actionId).state();
        }

        @Override
        public float now() {
            return now;
        }

        @Override
        public int presses() {
            return presses;
        }

        @Override
        public int releases() {
            return releases;
        }
    }

    /** Reused every tick — see {@link Context}. */
    private final Context context = new Context();

    // ---- building ----

    /**
     * Flattens the pushed contexts into one masked, instanced list.
     *
     * <p><b>Action runtimes survive.</b> An action still mentioned keeps the instance it had, so
     * pushing an unrelated context does not restart a hold that is halfway to firing. Unreal has to
     * do this by hand ({@code UInputTrigger::OnTriggerReinstanced}); here it falls out of the
     * definitions being immutable and shared, so a binding from a context that is still pushed is
     * literally the same object and keeps the same instanced chain.
     *
     * <p>⭐ <b>A binding that was not live before starts afresh</b>, and if its key is already down and its
     * action is on/off, it is deaf to that key until it comes up ({@link #heldOver}) — Unreal's new mapping
     * under {@code bIgnoreAllPressedKeysUntilRelease} ({@code EnhancedInputSubsystemInterface.cpp:1170-1184}).
     * Without it, the left click that confirmed an aim came back as a swing on its way up: the aim's context
     * went, the attack's binding under it went live with the button still down, and its tap saw the release.
     */
    private void rebuild() {
        dirty = false;
        Set<Live> wasLive = Collections.newSetFromMap(new IdentityHashMap<>());
        wasLive.addAll(live);
        // the reference travels with the definition: it is the only name a context has, and the one
        // an author can act on when the warning below names it
        List<Map.Entry<String, Pushed>> ordered = new ArrayList<>(pushed.entrySet());
        // highest priority first, so the first context to claim a key is the one that keeps it
        ordered.sort(Comparator.comparingInt((Map.Entry<String, Pushed> entry) ->
                        entry.getValue().def().priority())
                .reversed());

        // ⚠️ Keyed by the whole spec, not by its id. A key mapping named key.jump and a raw key
        // named key.jump are two different devices, and masking one with the other would have a
        // context silently disable a binding it does not share a device with. Valued by who took it,
        // which only the debugger reads.
        Map<KeySpec, Claim> claimedKeys = new HashMap<>();
        Set<String> wantedActions = new HashSet<>();
        List<Live> built = new ArrayList<>();
        List<ContextView> contextViews = new ArrayList<>(ordered.size());
        List<BindingView> bindingViews = new ArrayList<>();
        suppressed.clear();
        for (Map.Entry<String, Pushed> entry : ordered) {
            InputContextDef context = entry.getValue().def();
            // ⚠️ Before the keys are claimed, so a context that is not live in this perspective does
            // not mask a lower-priority one either. "Not live" has to mean the same thing to every
            // question, or the third-person context would keep owning the left button in first person
            // while doing nothing with it.
            boolean liveHere = context.liveIn(perspective);
            contextViews.add(new ContextView(entry.getKey(), context.priority(), context.perspective(), liveHere));
            if (!liveHere) {
                for (InputBinding binding : context.bindings()) {
                    bindingViews.add(new BindingView(
                            entry.getKey(), binding.key(), binding.actionId(), BindingStatus.CONTEXT_OFF, null, null));
                }
                continue;
            }
            suppressed.addAll(context.suppressed());
            Map<KeySpec, Claim> claimedHere = new HashMap<>();
            for (InputBinding binding : context.bindings()) {
                KeySpec key = binding.key();
                Claim owner = claimedKeys.get(key);
                if (owner != null && !claimedHere.containsKey(key)) {
                    // a higher-priority context owns this key
                    bindingViews.add(new BindingView(
                            entry.getKey(), key, binding.actionId(), BindingStatus.MASKED, owner, null));
                    continue;
                }
                claimedHere.putIfAbsent(key, new Claim(entry.getKey(), binding.actionId()));
                InputActionDef action = actionDef(binding.actionId());
                if (action == null) {
                    EntityStudio.LOGGER.warn(
                            "[es] input context {} binds {} to an action this side " + "cannot resolve: {}",
                            entry.getKey(),
                            key,
                            binding.actionId());
                    bindingViews.add(new BindingView(
                            entry.getKey(), key, binding.actionId(), BindingStatus.UNRESOLVED_ACTION, null, null));
                    continue;
                }
                wantedActions.add(binding.actionId());
                Live kept = liveByBinding.get(binding);
                if (kept == null || !wasLive.contains(kept)) {
                    // new to the list, or back after being masked: a chain from where it left off would
                    // answer for presses it never saw
                    kept = instantiate(binding);
                    liveByBinding.put(binding, kept);
                    if (ignoreHeldOnRebuild
                            && action.valueType() == InputValueType.BOOL
                            && ClientKeys.sample(key).value().isNonZero()) {
                        heldOver.add(kept);
                    }
                }
                built.add(kept);
                bindingViews.add(
                        new BindingView(entry.getKey(), key, binding.actionId(), BindingStatus.LIVE, null, kept));
            }
            claimedKeys.putAll(claimedHere);
        }
        ignoreHeldOnRebuild = true;
        Set<Live> isLive = Collections.newSetFromMap(new IdentityHashMap<>());
        isLive.addAll(built);
        heldOver.retainAll(isLive);
        live = List.copyOf(built);
        consumesMouse = false;
        for (int i = 0; i < live.size(); i++) {
            if (KeyCatalogue.isMouseAxis(live.get(i).key())) {
                consumesMouse = true;
                break;
            }
        }

        actions.keySet().retainAll(wantedActions);
        liveByBinding.keySet().removeIf(binding -> !wantedActions.contains(binding.actionId()));

        debugContexts = List.copyOf(contextViews);
        debugBindings = List.copyOf(bindingViews);
        List<String> evaluated = new ArrayList<>(wantedActions);
        Collections.sort(evaluated);
        debugActions = List.copyOf(evaluated);
    }

    private static Live instantiate(InputBinding binding) {
        List<InputTrigger> triggers =
                new ArrayList<>(binding.mapping().triggers().size());
        for (InputTrigger trigger : binding.mapping().triggers()) {
            triggers.add(trigger.copy());
        }
        List<InputModifier> modifiers =
                new ArrayList<>(binding.mapping().modifiers().size());
        for (InputModifier modifier : binding.mapping().modifiers()) {
            modifiers.add(modifier.copy());
        }
        return new Live(binding.key(), binding.actionId(), List.copyOf(triggers), List.copyOf(modifiers));
    }

    /** The action's definition, loading and caching a runtime for it on first use. */
    @Nullable
    private InputActionDef actionDef(String ref) {
        Bound existing = actions.get(ref);
        if (existing != null) {
            return existing.def();
        }
        InputActionDef def = ESAssets.client().get(ESAssetKinds.INPUT_ACTION, ref);
        if (def == null) {
            return null;
        }
        actions.put(ref, new Bound(new ActionRuntime(def), def));
        return def;
    }

    // ---- assets the author is still editing ----

    /**
     * <b>Picks up an asset that has been saved over since it was decoded.</b>
     *
     * <p>Bind a key, run, change your mind, save, keep playing: that is the workflow the whole editor
     * is for, and without this the input assets would be the only ones needing a world reload to take
     * effect. The test is <b>tag identity</b>, which is how the rest of the project answers the same
     * question — {@code PlayerInputComponent} on its script, the animation component on its IR — and
     * it works because the library hands back the stored tag rather than a copy, and stores a new one
     * when an asset is written.
     *
     * <p>⚠️ <b>This replaced an {@code invalidateAssets()} that nothing ever called and that could
     * not have worked anyway.</b> It cleared the decoded <i>actions</i> and left the pushed contexts
     * standing, so the one thing its own comment promised — a context edited in the resource panel —
     * was precisely what it did not do. A method with no callers is not a dormant feature; it is a
     * claim in the shape of code, and this file made one.
     *
     * <p>A reference that resolves to nothing is <b>left alone</b> rather than unbound. A save is not
     * atomic from here, and dropping a player's controls for the frame an asset happens to be
     * missing would be a worse failure than briefly running the previous version of it.
     */
    private void refreshAssets() {
        if (pushed.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Pushed> entry : pushed.entrySet()) {
            Pushed held = entry.getValue();
            InputContextDef def = ESAssets.client().get(ESAssetKinds.INPUT_CONTEXT, entry.getKey());
            if (def == null || def == held.def()) {
                // unchanged — including every built-in, which is a constant and answers the same
                // object for ever, so this is also the branch that keeps them off the rebuild path
                continue;
            }
            // the old bindings are about to become unreachable, and liveByBinding is keyed by them:
            // left in, they would be instanced chains for a version of the context that no longer
            // exists, held for as long as the runtime does
            for (InputBinding binding : held.def().bindings()) {
                liveByBinding.remove(binding);
            }
            entry.setValue(new Pushed(def, held.count()));
            dirty = true;
        }
        for (Map.Entry<String, Bound> entry : actions.entrySet()) {
            InputActionDef def = ESAssets.client().get(ESAssetKinds.INPUT_ACTION, entry.getKey());
            if (def == null || def == entry.getValue().def()) {
                continue;
            }
            // ⚠️ Its timers start again, and that is the honest answer: the trigger the author just
            // typed has been running for zero seconds. Carrying a hold across a change to how long
            // the hold is would fire it at a duration that is in neither version of the asset.
            entry.setValue(new Bound(new ActionRuntime(def), def));
            dirty = true;
        }
    }
}
