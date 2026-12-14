package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.ActionRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeyKind;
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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * Which input contexts are active, and what every action they mention is worth now. Unreal's
 * {@code UEnhancedInputLocalPlayerSubsystem} plus the {@code UEnhancedPlayerInput} it owns.
 *
 * <p>One instance, because there is one keyboard. Singleton tables keyed by entity id were wrong elsewhere because the
 * integrated server shares the JVM and the ids, so its records were reachable from the client thread; nothing here is
 * keyed by anything a server has, and the class is unreachable from the server dist.
 *
 * <p>Contexts are reference counted: two prefabs on one entity may want the same context and neither may take it from
 * the other, so {@link #push} counts up and {@link #pop} counts down. Unreal's
 * {@code EMappingContextRegistrationTrackingMode::CountRegistrations}, opt-in there and the only behaviour here: nobody
 * has described a case where "remove it however many times it was added" is what was meant.
 *
 * <p>An action nobody has pushed a context for is not evaluated at all — the requirement this design was asked for: no
 * listener, no work.
 *
 * <p>When two active contexts bind the same key, the higher-priority one takes it and the lower one does not see it;
 * at equal priority, the one pushed first. Decided when the binding list is rebuilt rather than per evaluation, so what an action is worth does not depend on
 * evaluation order; Unreal draws the line in the same place ({@code RebuildControlMappings}). The same key is the same
 * physical key: a Key Binding counts as the key it is on now, so a Raw Key Space masks {@code key.jump} on Space and
 * the other way round ({@code KeyCatalogue.physicalKey}). Masking is per key across
 * contexts, never within one: a context binding Space to both Jump and Dodge (one of them chorded) means both, which is
 * the point of chords.
 *
 * <p>{@link InputContextDef#perspective} gates a whole context on the perspective the player is looking through, and
 * the gate is applied before its keys are claimed — so a third-person context neither owns the left button in first
 * person nor {@linkplain #suppresses suppresses} vanilla's use of it. See that field for why this is one concept and
 * not two fields.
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

    /**
     * Actions the last rebuild left with no mapping while they were in progress: kept for one more evaluation, fed
     * nothing, so the press under way ends as Canceled or Completed rather than vanishing. Pressing F5 while a block is
     * held is the case that matters: the block's context goes, and without this the block never hears its key come up.
     * Unreal's {@code UEnhancedPlayerInput::NotifyInputActionsUnmapped} (its value reset, evaluated once more).
     */
    private final Set<String> unmapped = new HashSet<>();

    /**
     * Actions that had their last evaluation; dropped at the start of the next one, so what they fired is readable for
     * the frame it fired in. Unreal drops them at the end of the same {@code ProcessInputStack}, after its delegates
     * have run; ours are read after {@link #advance} returns.
     */
    private final Set<String> retired = new HashSet<>();

    /** What the last rebuild bound. A retired action is only dropped if it is still not among them. */
    private Set<String> wanted = Set.of();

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
     * The key each key binding of a live context was on at the last rebuild, by its name: masking is by the key a
     * binding is pressed by, so rebinding one in Controls has to rebuild ({@link #keysMoved}).
     */
    private Map<String, String> keysAtRebuild = Map.of();

    /**
     * Which perspective the player is looking through, as {@code ESClientInput} last measured it. Pushed in rather
     * than read from {@code Minecraft} here: {@code ESInputRuntimeTest} runs this class with no game behind it, and one
     * {@code options.getCameraType()} on this path would make every test an NPE.
     */
    private ViewPerspective perspective = ViewPerspective.NONE;

    /**
     * What the live contexts are suppressing. Recomputed by {@link #rebuild}, never per click; reused rather than
     * replaced, to avoid an allocation per rebuild.
     */
    private final EnumSet<VanillaInteraction> suppressed = EnumSet.noneOf(VanillaInteraction.class);

    /**
     * A pushed context, and how many times it was asked for. The definition is the identity {@link #refreshAssets}
     * compares: the library hands back a different object once the author has saved over the asset.
     */
    private record Pushed(InputContextDef def, int count) {}

    /** An action being evaluated, and likewise the definition it came from. */
    private record Bound(ActionRuntime runtime, InputActionDef def) {}

    /**
     * An input tag went down or came up in the last evaluation — what the ability system of the body the player steers
     * is told ({@link #drainTagEdges}).
     *
     * @param tag     the input tag
     * @param pressed whether it went down or came up
     */
    public record TagEdge(GameplayTag tag, boolean pressed) {}

    /**
     * The actions triggering at the end of the last evaluation, each with the input tags it went down with — what its
     * release lets go of, even if its definition has changed since.
     */
    private final Map<String, GameplayTagContainer> triggering = new HashMap<>();

    /**
     * How many triggering actions hold each input tag: two actions sharing a tag press it once, and it comes up when
     * the last lets go.
     */
    private final Map<GameplayTag, Integer> tagHolders = new HashMap<>();

    /** What {@link #advance} found since the last {@link #drainTagEdges}, in the order it found it. */
    private final List<TagEdge> tagEdges = new ArrayList<>();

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
    public boolean push(String asked, boolean ignoreHeldKeys) {
        if (asked == null || asked.isEmpty()) {
            return false;
        }
        // one entry however it was picked, so a pop by the other spelling finds it
        String ref = RegistryRefs.bareId(asked);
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
    public void pop(String asked, boolean ignoreHeldKeys) {
        String ref = RegistryRefs.bareId(asked);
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
        return pushed.containsKey(RegistryRefs.bareId(ref));
    }

    /** How many things are holding it — what a test asserts to prove counting rather than latching. */
    public int pushCount(String ref) {
        Pushed existing = pushed.get(RegistryRefs.bareId(ref));
        return existing == null ? 0 : existing.count();
    }

    /**
     * Drops everything: leaving a world, or a test tidying up. Also drops the action runtimes and every hold timer
     * with them — right for those callers, wrong for a rebuild, which is why {@link #rebuild} does not do it.
     */
    public void clear() {
        pushed.clear();
        actions.clear();
        unmapped.clear();
        retired.clear();
        // nothing told of the keys that were down: the body they were down on is going with the world
        triggering.clear();
        tagHolders.clear();
        tagEdges.clear();
        wanted = Set.of();
        liveByBinding.clear();
        heldOver.clear();
        ignoreHeldOnRebuild = true;
        live = List.of();
        consumesMouse = false;
        suppressed.clear();
        perspective = ViewPerspective.NONE;
        dirty = false;
        keysAtRebuild = Map.of();
        debugContexts = List.of();
        debugBindings = List.of();
        debugActions = List.of();
    }

    // ---- the view ----

    /**
     * Tells this runtime which perspective the player is looking through. Called by {@code ESClientInput} on its tick
     * and frame hooks, before anything reads the answer. A change rebuilds the binding list: a context filtered to a
     * perspective is live only there ({@link InputContextDef#perspective}), so pressing F5 has to be able to hand a
     * key from one context to another, or to vanilla.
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
     * Whether a live context has turned this vanilla interaction off. Read by {@code ESClientInput}'s click and wheel
     * gates, the one place each can still be stopped before anything is sent. Decided at rebuild time like
     * {@link #consumesMouse()}: the answer only changes when a context is pushed, popped, edited, or falls in or out
     * of the current perspective.
     */
    public boolean suppresses(VanillaInteraction interaction) {
        if (dirty) {
            // Vanilla handles the keybinds inside the client tick this runtime reconciles in, and the frame that
            // would otherwise rebuild comes after. Without this, the click on the tick a prefab is put on (or F5 is
            // pressed) is answered from the previous arrangement — exactly the click an author tests with.
            rebuild();
        }
        return suppressed.contains(interaction);
    }

    // ---- reading ----

    /**
     * What the named action is worth, and what it just did. A silent instance, not null, for an action no pushed
     * context mentions: asking about an inactive action is a reasonable question, and a null would mean the same
     * check at every read site.
     */
    public ActionInstance state(String actionId) {
        // bindings key actions by bare id (InputMappingDef)
        Bound bound = actions.get(RegistryRefs.bareId(actionId));
        return bound == null ? SILENT : bound.runtime().instance();
    }

    /**
     * Whether a live context binds a mouse axis, and therefore whether the prefab takes the camera over. Read by
     * {@code MouseHandlerMixin} to decide whether vanilla still turns the player. It has to be this narrow: cancelling
     * the turn for every driven player would freeze the camera of anyone whose author had not written a look handler
     * yet, a far worse failure than a feature not being reachable. Decided at rebuild time, not scanned per frame.
     */
    public boolean consumesMouse() {
        return consumesMouse;
    }

    /** See {@link #consumesMouse()}. Recomputed by {@link #rebuild}. */
    private boolean consumesMouse;

    /** Whether anything at all is bound — the cheap gate before per-frame work. */
    public boolean isActive() {
        return !live.isEmpty();
    }

    private static final ActionInstance SILENT = new ActionInstance();

    // ---- what the debugger reads ----
    //
    // Unreal's `showdebug EnhancedInput` works out again while it draws what each mapping is (live, overridden by a
    // higher context). Ours is kept as rebuild() decided it, so the debugger shows the answer the evaluation runs on
    // rather than a second opinion. Built with the binding list: a handful of records per push, pop or perspective
    // change, nothing per frame.

    /** Where one binding of a pushed context stands, as the last rebuild decided. */
    public enum BindingStatus {
        /** Its key feeds its action. */
        LIVE,
        /** A higher-priority context binds the same key, and this one does not see it — Unreal's "OVERRIDDEN BY". */
        MASKED,
        /**
         * Its action resolves to nothing on this side, so the key does nothing — said once as a log warning, and
         * here. The key is still taken: a lower-priority context binding it does not see it either.
         */
        UNRESOLVED_ACTION,
        /** It names no action: the key is taken from every context below and does nothing — a key swallowed. */
        NO_ACTION,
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
     * One binding of a pushed context, as the last rebuild decided it — and, for a live one, a window onto the chain
     * this runtime instanced for it, where its triggers keep their state. The status holds until the next rebuild;
     * {@link #heldOver} and {@link #triggerDebugState} change frame to frame and are read now.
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
     * Every pushed context, highest priority first — the order the keys were handed out in, and the order Unreal's
     * debug view lists them in. How many times each is pushed is {@link #pushCount}, which can change without a
     * rebuild.
     */
    public List<ContextView> contextsForDebug() {
        return debugContexts;
    }

    /** Every binding of every pushed context, in the order {@link #contextsForDebug()} lists the contexts. */
    public List<BindingView> bindingsForDebug() {
        return debugBindings;
    }

    /**
     * Every action being evaluated — the ones a live binding feeds — sorted by reference, as Unreal's debug view
     * sorts them. What each is worth is {@link #state}.
     */
    public List<String> actionsForDebug() {
        return debugActions;
    }

    /** What an evaluated action's own triggers say of themselves; empty for one not evaluated. */
    public String actionTriggerDebugState(String actionId) {
        Bound bound = actions.get(RegistryRefs.bareId(actionId));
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
     * Evaluates every active action once, advancing every trigger's clock by {@code deltaSeconds}. Called once per
     * rendered frame, from {@code ESClientInput}, as Unreal evaluates per actor tick ({@code ProcessInputStack} from
     * {@code APlayerController::PlayerTick}, with {@code UInputTriggerTimedBase} accumulating that frame's delta into
     * {@code HeldDuration}).
     *
     * <p>It used to run per simulation tick, because the request it feeds is per tick. That confused how often the
     * state is maintained with when it is read: a tap is 50 ms or less, so at 20 Hz a whole press could fall between
     * two evaluations. Maintained per frame, read by the tick.
     *
     * @param deltaSeconds real seconds since the previous evaluation
     */
    public void advance(float deltaSeconds) {
        refreshAssets();
        if (!retired.isEmpty()) {
            for (String actionId : retired) {
                if (!wanted.contains(actionId)) {
                    actions.remove(actionId);
                }
            }
            retired.clear();
        }
        if (dirty || keysMoved()) {
            rebuild();
        }
        now += deltaSeconds;
        // a screen that has just taken the input takes the keys that are down with it — see ClientKeyEdges
        ClientKeyEdges.track();
        boolean withheld = !ClientKeyEdges.gameHasInput();
        if (live.isEmpty() && unmapped.isEmpty()) {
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
                // up at last — Unreal clears it on the release itself (UEnhancedPlayerInput::InputKey), and that
                // release is not one this binding saw the press of
                heldOver.remove(binding);
                releases = Math.max(0, releases - 1);
            }
            context.edges(sample.presses(), releases);
            bound.runtime().feed(context, binding.triggers(), binding.modifiers(), sample.value(), deltaSeconds);
        }
        context.edges(0, 0);
        // the unmapped ones too: fed nothing, they fall to None, which is the Canceled or Completed they owe
        for (Bound bound : actions.values()) {
            bound.runtime().endEvaluation(context, deltaSeconds, withheld);
        }
        noteTagEdges();
        retired.addAll(unmapped);
        unmapped.clear();
        ClientKeyEdges.drain();
    }

    /** Whether a key binding has been moved to another key since the last rebuild. */
    private boolean keysMoved() {
        for (Map.Entry<String, String> bound : keysAtRebuild.entrySet()) {
            if (!bound.getValue().equals(KeyCatalogue.currentKey(bound.getKey()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Which actions started or stopped triggering, as edges of their input tags — one each way, never one per frame
     * held: a press is the action reaching Triggered, its release the action leaving it (Completed, or back to
     * Ongoing). An unmapped action's last evaluation drops it to None, so a key held as its context goes still comes
     * up; an action dropped altogether lets go of its tags too.
     */
    private void noteTagEdges() {
        for (Map.Entry<String, Bound> entry : actions.entrySet()) {
            boolean now = entry.getValue().runtime().instance().state() == TriggerState.TRIGGERED;
            boolean was = triggering.containsKey(entry.getKey());
            if (now && !was) {
                GameplayTagContainer tags = entry.getValue().def().inputTags().copy();
                triggering.put(entry.getKey(), tags);
                for (GameplayTag tag : tags) {
                    if (tagHolders.merge(tag, 1, Integer::sum) == 1) {
                        tagEdges.add(new TagEdge(tag, true));
                    }
                }
            } else if (!now && was) {
                letGo(triggering.remove(entry.getKey()));
            }
        }
        if (triggering.isEmpty()) {
            return;
        }
        for (Iterator<Map.Entry<String, GameplayTagContainer>> it =
                        triggering.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<String, GameplayTagContainer> held = it.next();
            if (!actions.containsKey(held.getKey())) {
                it.remove();
                letGo(held.getValue());
            }
        }
    }

    private void letGo(GameplayTagContainer tags) {
        for (GameplayTag tag : tags) {
            Integer holders = tagHolders.get(tag);
            if (holders == null) {
                continue;
            }
            if (holders > 1) {
                tagHolders.put(tag, holders - 1);
            } else {
                tagHolders.remove(tag);
                tagEdges.add(new TagEdge(tag, false));
            }
        }
    }

    /**
     * Hands over, in order, the input tag edges found since the last call, and forgets them — read once per evaluation,
     * by {@code ESClientInput}, which tells the body the player steers.
     */
    public void drainTagEdges(Consumer<TagEdge> to) {
        if (tagEdges.isEmpty()) {
            return;
        }
        List<TagEdge> edges = List.copyOf(tagEdges);
        tagEdges.clear();
        for (TagEdge edge : edges) {
            to.accept(edge);
        }
    }

    /**
     * What a trigger is allowed to know. See {@link TriggerContext}.
     *
     * <p>One instance, re-aimed per binding rather than allocated per binding per evaluation. Safe because a trigger
     * is handed it synchronously and may not keep it, and this class is single-threaded (one keyboard).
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

    /** Reused every evaluation — see {@link Context}. */
    private final Context context = new Context();

    // ---- building ----

    /**
     * Flattens the pushed contexts into one masked, instanced list.
     *
     * <p>Action runtimes survive: an action still mentioned keeps its instance, so pushing an unrelated context does
     * not restart a hold halfway to firing. Unreal does this by hand ({@code UInputTrigger::OnTriggerReinstanced});
     * here the definitions are immutable and shared, so a binding from a context still pushed is the same object and
     * keeps the same instanced chain.
     *
     * <p>A binding that was not live before starts afresh, and if its key is already down and its action is on/off,
     * it is deaf to that key until it comes up ({@link #heldOver}) — Unreal's new mapping under
     * {@code bIgnoreAllPressedKeysUntilRelease} ({@code RebuildControlMappings}). Without it the left click that
     * confirmed an aim came back as a swing on its way up: the aim's context went, the attack's binding went live with
     * the button down, and its tap saw the release.
     */
    private void rebuild() {
        dirty = false;
        Set<Live> wasLive = Collections.newSetFromMap(new IdentityHashMap<>());
        wasLive.addAll(live);
        // the reference travels with the definition: it is the only name a context has, and the one
        // an author can act on when the warning below names it
        List<Map.Entry<String, Pushed>> ordered = new ArrayList<>(pushed.entrySet());
        // highest priority first, so the first context to claim a key is the one that keeps it; stable over the push
        // order, so of two at one priority the one pushed first keeps it (Unreal leaves a tie unordered)
        ordered.sort(Comparator.comparingInt((Map.Entry<String, Pushed> entry) ->
                        entry.getValue().def().priority())
                .reversed());

        // Keyed by the key each binding is pressed by (KeyCatalogue.physicalKey), not its spec: a raw Space and the key
        // binding key.jump on Space are one key, and a raw key named key.jump is no key binding's. Valued by who took
        // it, which only the debugger reads.
        Map<KeySpec, Claim> claimedKeys = new HashMap<>();
        Map<String, String> resolved = new HashMap<>();
        Set<String> wantedActions = new HashSet<>();
        List<Live> built = new ArrayList<>();
        List<ContextView> contextViews = new ArrayList<>(ordered.size());
        List<BindingView> bindingViews = new ArrayList<>();
        suppressed.clear();
        for (Map.Entry<String, Pushed> entry : ordered) {
            InputContextDef context = entry.getValue().def();
            // Before the keys are claimed, so a context not live in this perspective does not mask a lower-priority
            // one either; otherwise the third-person context would own the left button in first person while doing
            // nothing with it.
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
                KeySpec pressedBy = KeyCatalogue.physicalKey(key);
                if (key.kind() == KeyKind.VANILLA && !key.isEmpty()) {
                    resolved.put(key.id(), KeyCatalogue.currentKey(key.id()));
                }
                Claim owner = claimedKeys.get(pressedBy);
                if (owner != null && !claimedHere.containsKey(pressedBy)) {
                    // a higher-priority context owns this key
                    bindingViews.add(new BindingView(
                            entry.getKey(), key, binding.actionId(), BindingStatus.MASKED, owner, null));
                    continue;
                }
                claimedHere.putIfAbsent(pressedBy, new Claim(entry.getKey(), binding.actionId()));
                if (binding.actionId().isEmpty()) {
                    // bound to nothing on purpose: how a context swallows a key, which the Input Context Window's
                    // tip teaches, so no warning
                    bindingViews.add(new BindingView(
                            entry.getKey(), key, binding.actionId(), BindingStatus.NO_ACTION, null, null));
                    continue;
                }
                InputActionDef action = actionDef(binding.actionId());
                if (action == null) {
                    WarnOnce.warn(
                            "input_context_action:" + entry.getKey() + ":" + binding.actionId(),
                            "input context {} binds {} to an action this side cannot resolve: {}",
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
        keysAtRebuild = Map.copyOf(resolved);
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

        // An action no longer mapped goes now if it was idle; one in progress gets a last evaluation first (unmapped)
        for (Iterator<Map.Entry<String, Bound>> it = actions.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Bound> entry = it.next();
            if (wantedActions.contains(entry.getKey())) {
                continue;
            }
            if (entry.getValue().runtime().instance().state() == TriggerState.NONE) {
                it.remove();
            } else {
                unmapped.add(entry.getKey());
            }
        }
        unmapped.retainAll(actions.keySet());
        unmapped.removeAll(wantedActions);
        wanted = Set.copyOf(wantedActions);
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
     * Picks up an asset saved over since it was decoded: bind a key, run, change your mind, save, keep playing —
     * without this the input assets would be the only ones needing a world reload. The test is object identity: the
     * library hands back the same decoded definition until the asset is written.
     *
     * <p>A reference that resolves to nothing is left alone rather than unbound. A save is not atomic from here, and
     * dropping a player's controls for the frame an asset happens to be missing is worse than briefly running its
     * previous version.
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
            // Its timers start again: carrying a hold across a change to how long the hold is would fire it at a
            // duration that is in neither version of the asset.
            entry.setValue(new Bound(new ActionRuntime(def), def));
            dirty = true;
        }
    }
}
