package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEvent;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionExtension;
import com.lowdragmc.entitystudio.core.statetree.StateTreeInstanceData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeReference;
import com.lowdragmc.entitystudio.core.statetree.StateTreeReferenceOverrides;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeScheduledTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ai.BrainComponent;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Runs a state tree on its body (doc 52) — Unreal's {@code UStateTreeComponent}, function by function: Start / Restart /
 * Stop / Pause / Resume Logic, events, the run status and its change event, and a tick that sleeps when the tree has
 * nothing to do ({@code ScheduleTickFrame}) and is woken by whatever gives it something — an event, a request, a finished
 * task ({@link StateTreeExecutionExtension}).
 *
 * <p>One component for every tree, AI or not (doc 52 §2.2): the context is the body it is on ({@link StateTreeComponentSchema});
 * anything else a node needs it asks for as external data — a component of the body, the body itself, its level — found
 * as the tree starts, and again as it ticks and stops ({@code CollectExternalData}).
 *
 * <p>Where it runs: on the server only by default, as Unreal's AI trees are (their controller exists nowhere else); with
 * {@link #runsOnClients} on, on every machine that has the body, each its own copy — Unreal's plain component. A copy that
 * does not run never ticks.
 *
 * <p>When it starts: at its Begin Play ({@link ESComponent#onBeginPlay}), as Unreal starts it there
 * ({@code bStartLogicAutomatically}) — a tree put in the level or spawned at once, one mounted on a body in its first
 * tick before anything of it ticks, one switched back on there and then — and it is ticked from then on as it asks. A
 * tree nothing put into play begins on its first tick instead.
 *
 * <p>A save over its asset: the tree running is stopped and the new one started, as a script saved over is
 * ({@code ScriptComponent}): the instance data belongs to the tree it was made for. Noticed when the component next ticks —
 * a tree asleep notices when it wakes — or when it is started again. An asset that does not resolve (gone, or caught
 * mid-write) leaves the running tree as it is, as Unreal's keeps the tree it holds.
 */
@ScriptClass(category = "es_ai/es_state_tree")
public class StateTreeComponent extends ESComponent implements BrainComponent {

    public static final String TYPE = "state_tree";
    /** Where the linked state tree overrides are saved beside the parameters set here ({@link #serializeAdditionalNBT}). */
    private static final String LINKED_KEY = "linked";

    /** What a change of run status hands over — Unreal's {@code FStateTreeRunStatusChanged}. */
    public record RunStatusChanged(StateTreeRunStatus runStatus) {}

    /** State Tree Run Status Changed — Unreal's {@code OnStateTreeRunStatusChanged}: started, finished, stopped. */
    public static final ESEvent<StateTreeComponent, RunStatusChanged> ON_STATE_TREE_RUN_STATUS_CHANGED =
            ESEvent.builder(
                            "es:state_tree/run_status_changed",
                            "es.event.state_tree.run_status_changed",
                            StateTreeComponent.class,
                            RunStatusChanged.class)
                    .docs("es.event.state_tree.run_status_changed")
                    .category("es.event.category.ai")
                    .providedBy("es.event.provider.state_tree")
                    .side(ESEvent.Side.BOTH)
                    .delegate(component -> component.runStatusChanged)
                    .locator(ESEventLocators.inTree(StateTreeComponent.class))
                    .param(
                            "runStatus",
                            StateTreeRunStatus.class,
                            "es.event.param.run_status",
                            RunStatusChanged::runStatus)
                    .build();

    /** The tree it runs — Unreal's {@code StateTreeRef}. */
    @Configurable(name = "es.state_tree.component.state_tree", tips = "es.state_tree.component.state_tree.tips")
    @ESAssetRef(ESAssetKinds.STATE_TREE_ID)
    private AssetRef stateTree = AssetRef.EMPTY;

    /** Unreal's {@code bStartLogicAutomatically}: started when it begins, else when someone calls Start Logic. */
    @Configurable(
            name = "es.state_tree.component.start_logic_automatically",
            tips = "es.state_tree.component.start_logic_automatically.tips")
    private boolean startLogicAutomatically = true;

    /** Where it runs — see the class comment: off, the server only; on, every machine that has the body. */
    @Configurable(name = "es.state_tree.component.run_on_clients", tips = "es.state_tree.component.run_on_clients.tips")
    private boolean runOnClients;

    /** The tree's parameters this component sets instead of the asset ({@link StateTreeComponentParameters}). Saved beside the fields. */
    private final transient StateTreeComponentParameters parameters =
            new StateTreeComponentParameters(this, this::resolveTree, () -> stateTree.ref());
    /**
     * Unreal's {@code LinkedStateTreeOverrides}: per state tag, the tree — and its parameters — a Linked Asset state with that
     * tag runs instead of its own asset, handed to every context the component makes ({@link #setContextRequirements}).
     * Saved beside the fields.
     */
    private final transient List<LinkedStateTreeOverride> linkedStateTreeOverrides = new ArrayList<>();

    /** Unreal's {@code InstanceData} — belongs to {@link #runningTree}. */
    private transient StateTreeInstanceData instanceData = new StateTreeInstanceData();

    private final transient MulticastDelegate<RunStatusChanged> runStatusChanged = new MulticastDelegate<>();
    private final transient Extension extension = new Extension(this);
    /** The compiled tree {@link #instanceData} was made for, or null before the first start. */
    @Nullable
    private transient StateTree runningTree;
    /**
     * The saved tree {@link #runningTree} was compiled from, held so the compile stays the one handed out: the library
     * keeps an unloaded tree only while something holds it (doc 66 §7.1), and read again it would compile anew — a save,
     * to {@link #followAsset}.
     */
    @Nullable
    private transient Object heldAsset;
    /** The asset {@link #runningTree} was started from — a tree the reference was changed under since is not followed. */
    private transient String runningRef = "";
    /** Unreal's {@code bIsRunning}: started and not stopped since — a finished tree still is. */
    private transient boolean running;
    /** Unreal's {@code bIsPaused}. */
    private transient boolean paused;
    /** Its Begin Play has run: from {@link #onBeginPlay}, or its first tick. */
    private transient boolean begun;
    /** Unreal's {@code CurrentlyRunningExecContext}: the context a tick or a start is inside, against re-entering. */
    @Nullable
    private transient StateTreeExecutionContext currentContext;
    /**
     * Unreal's {@code FTickFunction::LastIntervalTickSeconds}, in game ticks: when the tree ticks at an interval (anything
     * but every frame) it is handed the time since it last ran — or since it started — so a tree woken early or slowed by
     * a custom rate counts what passed; -1 while it ticks every frame, and after its tick was off (a tree woken from sleep
     * counts one tick, as Unreal's).
     */
    private transient long lastIntervalTick = -1L;
    /** Whether the tick is at an interval — Unreal's {@code bWasInterval}. */
    private transient boolean intervalTick;
    /**
     * What each tree's nodes were last handed ({@link #collectExternalData}) — the running tree's, and each tree its Linked
     * Asset states run, which collects its own (Unreal's external data is its frame's tree's). A component switched off is
     * not found again — the body's lookup takes running ones only — where Unreal's {@code FindComponentByClass} still finds
     * it; and a body going away is out of its level's table ({@code ESLevelRuntime.forget}) before this one stops its tree,
     * whose nodes then have to be told (Unreal's {@code EndPlay} stops the tree before anything is gone). So a component not
     * found is the one handed before, while it is not destroyed.
     */
    private final transient Map<StateTree, Object[]> lastExternalData = new IdentityHashMap<>();

    @Override
    public String type() {
        return TYPE;
    }

    // =====================================================================================================================
    // lifecycle
    // =====================================================================================================================

    @Override
    public void onEnable() {
        // a copy that does not run never ticks; the one that does keeps its tick on until it has begun
        setTickEnabled(runsHere());
    }

    /**
     * Unreal's Begin Play. Paused before it, the tree begins as it is resumed: started, it would enter its first states,
     * which play and move things, under whoever paused it.
     */
    @Override
    public void onBeginPlay() {
        if (runsHere() && !begun && !paused) {
            begin();
        }
    }

    /**
     * Unreal's {@code EndPlay}: stopped; switched back on, it begins again — as a new component would, not paused (Unreal's
     * component is not switched back on: an ended one is gone).
     */
    @Override
    public void onDisable() {
        stopLogic("Disabled");
        begun = false;
        paused = false;
    }

    @Override
    public void onDestroy() {
        stopLogic("Destroyed");
        // a recording of a component that is gone — replaced by its prefab saved again, its body removed — is nobody's
        // to look at: its breakpoints dropped, and a freeze one of them made let go of now rather than when its holds
        // lapse
        Level level = level();
        if (level != null && level.getServer() != null) {
            traceHolders.clear();
            releaseTrace(level.getServer());
        }
    }

    /** Unreal's {@code InitializeComponent} + {@code BeginPlay}. */
    private void begin() {
        begun = true;
        if (startLogicAutomatically) {
            String invalid = validReferenceError();
            if (invalid != null) {
                log().error("ValidateStateTreeReference: " + invalid + ". Cannot initialize.");
            }
            startLogic();
        } else {
            disableTick();
        }
    }

    /**
     * Unreal's {@code TickComponent}: the tree ticked with the time since it last was, and the next tick scheduled by
     * what the tree wants. On a tree nothing put into play, the first is its Begin Play instead (see the class comment).
     */
    @Override
    public void updateTick(float deltaSeconds) {
        if (!runsHere()) {
            setTickEnabled(false);
            return;
        }
        if (!begun) {
            if (!paused) {
                begin();
            }
            return;
        }
        if (followAsset()) {
            // the new tree started: its first tick comes when it asks for one, as Unreal's StartTree only schedules
            return;
        }
        float delta = deltaTime(deltaSeconds);
        if (!running || paused) {
            log().warning("TickComponent: Ticking a paused or a not running State Tree component.");
            disableTick();
            return;
        }
        StateTree tree = runningTree;
        if (tree == null) {
            log().warning("TickComponent: Trying to tick State Tree component with invalid asset.");
            running = false;
            disableTick();
            return;
        }
        if (currentContext != null) {
            log().error("Reentrant call to TickComponent is not allowed.");
            return;
        }
        StateTreeExecutionContext context = newContext(tree);
        currentContext = context;
        try {
            if (setContextRequirements(context, false)) {
                StateTreeRunStatus previous = context.getStateTreeRunStatus();
                StateTreeRunStatus current = context.tick(delta);
                scheduleTickFrame(context.getNextScheduledTick());
                if (current != previous) {
                    broadcast(current);
                }
            } else {
                log().warning("Context Requirements in TickComponent failed. Component tick is disabled.");
                disableTick();
            }
        } finally {
            currentContext = null;
        }
    }

    /**
     * Follows a save over the asset (see the class comment): the old tree stopped — its states left — and the new one
     * started, handed the events sent and not yet taken (the one that woke it among them). A finished tree, or one whose
     * asset was set to another since it started, is not started by a save: that waits for Start Logic. True when it started
     * the new one.
     */
    private boolean followAsset() {
        if (!running
                || currentContext != null
                || getStateTreeRunStatus() != StateTreeRunStatus.RUNNING
                || !stateTree.ref().equals(runningRef)) {
            return false;
        }
        StateTree current = resolveTree();
        if (current == null || current == runningTree) {
            return false;
        }
        List<StateTreeEvent> unsaid = new ArrayList<>();
        for (StateTreeEvent.Shared event : instanceData.eventQueue().events()) {
            unsaid.add(event.get());
        }
        startTree();
        if (running && runningTree == current && !unsaid.isEmpty()) {
            StateTreeExecutionContext context = newContext(current);
            for (StateTreeEvent event : unsaid) {
                context.sendEvent(event.tag(), event.payload(), event.origin());
            }
        }
        return true;
    }

    /** {@code FTickFunction::CalculateDeltaTime}: the frame's time, or at an interval the time since the last interval tick. */
    private float deltaTime(float frameSeconds) {
        Level level = level();
        if (!intervalTick || level == null) {
            lastIntervalTick = -1L;
            return frameSeconds;
        }
        long now = level.getGameTime();
        float delta = lastIntervalTick >= 0L ? (now - lastIntervalTick) / 20.0f : frameSeconds;
        lastIntervalTick = now;
        return delta;
    }

    // =====================================================================================================================
    // Start / Restart / Stop / Pause / Resume — UBrainComponent's, as UStateTreeComponent does them
    // =====================================================================================================================

    /**
     * Starts the tree — anew, if it runs already. Callable on every machine: a copy that does not run here (a client's,
     * unless the tree runs on clients too) does nothing.
     *
     * @implNote Unreal's {@code StartLogic}, callable on every machine as Unreal's is.
     */
    @Override
    @ScriptCallable
    public void startLogic() {
        startTree();
    }

    /**
     * The same as Start Logic.
     *
     * @implNote Unreal's {@code RestartLogic}.
     */
    @Override
    @ScriptCallable
    public void restartLogic() {
        startTree();
    }

    /**
     * Stops the tree; it stays stopped until started again.
     *
     * @param reason why, for the log
     * @implNote Unreal's {@code StopLogic}.
     */
    @Override
    @ScriptCallable
    public void stopLogic(String reason) {
        if (!running) {
            return;
        }
        disableTick();
        StateTree tree = runningTree;
        if (tree == null) {
            running = false;
            log().warning("StopLogic: Trying to stop State Tree component with invalid asset.");
            return;
        }
        if (currentContext != null) {
            // inside its own tick or start: the stop waits for the end of it, in the same context, as Unreal's does
            stopTree(currentContext);
            return;
        }
        StateTreeExecutionContext context = newContext(tree);
        if (setContextRequirements(context, false)) {
            stopTree(context);
        } else {
            log().warning("Context Requirements in StopLogic failed. Component tick is disabled.");
        }
    }

    private void stopTree(StateTreeExecutionContext context) {
        running = false;
        StateTreeRunStatus previous = context.getStateTreeRunStatus();
        StateTreeRunStatus current = context.stop();
        // a listener may start it again
        if (current != previous) {
            broadcast(current);
        }
    }

    /** Unreal's {@code Cleanup}. */
    @Override
    public void cleanup() {
        stopLogic("Cleanup");
    }

    /** Unreal's {@code PauseLogic}: no ticks until resumed; events still queue. */
    @Override
    public void pauseLogic(String reason) {
        paused = true;
        if (begun) {
            disableTick();
        }
    }

    /** Unreal's {@code ResumeLogic}: ticking again as the tree wants. */
    @Override
    public void resumeLogic(String reason) {
        paused = false;
        if (!begun) {
            if (isActive() && hasBegunPlay() && runsHere()) {
                begin();
            }
        } else if (running && runningTree != null) {
            scheduleTickFrame(newContext(runningTree).getNextScheduledTick());
        } else {
            disableTick();
        }
    }

    /**
     * Whether the tree is started and not stopped — a tree that finished still is.
     *
     * @implNote Unreal's {@code IsRunning}.
     */
    @Override
    @ScriptCallable(pure = true)
    public boolean isRunning() {
        return running;
    }

    /**
     * Whether the tree is paused: not ticked until resumed.
     *
     * @implNote Unreal's {@code IsPaused}.
     */
    @Override
    @ScriptCallable(pure = true)
    public boolean isPaused() {
        return paused;
    }

    /** Unreal's {@code StartTree}. */
    private void startTree() {
        if (!runsHere()) {
            return;
        }
        // the asset first, then its compile: held, it is what the compile is of
        Object asset = stateTree.isEmpty() ? null : assets().get(ESAssetKinds.STATE_TREE, stateTree.ref());
        StateTree tree = resolveTree();
        if (tree == null && running && runningTree != null && stateTree.ref().equals(runningRef)) {
            // its asset does not resolve now: Unreal's holds the tree it runs, and starts that one again
            tree = runningTree;
        }
        if (referenceError(tree) != null) {
            if (running) {
                // a tree saved over with one that cannot run here: the old one is not left running unattended
                stopLogic("The State Tree asset cannot run");
            }
            running = false;
            disableTick();
            return;
        }
        if (currentContext != null) {
            log().error("Reentrant call to StartTree is not allowed.");
            return;
        }
        if (tree != runningTree) {
            // the instance data is made for one tree: one still running on it is stopped first — its states left, as
            // Unreal's Start stops a running instance — and the new one starts from nothing
            if (running) {
                stopLogic("The State Tree asset changed");
                if (running) {
                    // somebody told of the stop started the new one already
                    return;
                }
            }
            // the recording goes on into the new run, as it does across a reset: a debugger looking at this body is
            // looking at it, whichever tree it runs — and a breakpoint the stop just hit has the world frozen on it
            StateTreeTrace trace = instanceData.trace();
            instanceData = new StateTreeInstanceData();
            instanceData.setTrace(trace);
            runningTree = tree;
            heldAsset = asset;
        }
        runningRef = stateTree.ref();
        // what an earlier run was handed is not this one's: a start finds everything again
        lastExternalData.clear();
        StateTreeExecutionContext context = newContext(tree);
        currentContext = context;
        boolean started = false;
        try {
            if (setContextRequirements(context, true)) {
                StateTreeRunStatus previous = context.getStateTreeRunStatus();
                StateTreeRunStatus current = context.start(StateTreeExecutionContext.StartParameters.DEFAULT
                        .withGlobalParameters(parameters.globalParameters(tree))
                        .withExtension(extension));
                started = true;
                running = current == StateTreeRunStatus.RUNNING;
                // Unreal's tick, enabled here, runs the next frame and counts its interval from then: the time is
                // counted from the start, however the next tick comes
                Level level = level();
                lastIntervalTick = level == null ? -1L : level.getGameTime();
                scheduleTickFrame(context.getNextScheduledTick());
                if (current != previous) {
                    broadcast(current);
                }
            } else {
                log().warning("Context Requirements in StartTree failed. Component tick is disabled.");
                disableTick();
            }
        } finally {
            if (!started && context.getStateTreeRunStatus() == StateTreeRunStatus.RUNNING) {
                // a node threw as the tree started: what it entered is left by the next Stop
                running = true;
            }
            currentContext = null;
        }
    }

    // =====================================================================================================================
    // the tree and its parameters
    // =====================================================================================================================

    /**
     * Sets the state tree it runs: refused while the tree runs; checked at once when the component is in the world (a
     * prefab being put together in code has nothing to check it against yet).
     *
     * @param stateTree the state tree asset to run from the next Start Logic
     * @implNote Unreal's {@code SetStateTree}.
     */
    @ScriptCallable
    public void setStateTree(@ScriptPin(kind = "asset:" + ESAssetKinds.STATE_TREE_ID) String stateTree) {
        if (instanceData.executionState().treeRunStatus() == StateTreeRunStatus.RUNNING) {
            log().warning("SetStateTree : Trying to change the state tree on a running instance.");
            return;
        }
        this.stateTree = AssetRef.of(stateTree);
        if (!this.stateTree.isEmpty() && runsHere()) {
            String invalid = validReferenceError();
            if (invalid != null) {
                log().error("ValidateStateTreeReference: " + invalid + ". Cannot initialize.");
            }
        }
    }

    /** The tree it runs. */
    @ScriptCallable(pure = true)
    public String getStateTree() {
        return stateTree.ref();
    }

    /**
     * Sets whether the tree starts as the body begins.
     *
     * @param startLogicAutomatically on, it starts by itself; off, it waits for Start Logic
     * @implNote Unreal's {@code SetStartLogicAutomatically}.
     */
    @ScriptCallable
    public void setStartLogicAutomatically(boolean startLogicAutomatically) {
        this.startLogicAutomatically = startLogicAutomatically;
    }

    public boolean startsLogicAutomatically() {
        return startLogicAutomatically;
    }

    /**
     * Sets a parameter of the tree for this component — Unreal's override flag on {@code FStateTreeReference}'s parameters,
     * kept to the parameter by its id; a running tree takes it at its next start, as Unreal's. Checked against the asset
     * when the component can see it — null only for a parameter that can hold nothing (an object, not a number); a prefab
     * put together in code before it is anywhere is kept by name and matched when the tree first starts. An object or a
     * component of this prefab is kept as a reference to it, one elsewhere as itself.
     *
     * @return false when the asset has no such parameter, or not of the value's type; with no asset to ask yet, for nothing,
     *         a list or an array, whose type only the asset can say
     */
    public boolean setParameterOverride(String name, @Nullable Object value) {
        return parameters.set(name, value, "setParameterOverride");
    }

    /** Lets the asset's value of a parameter through again — the one called {@code name} in the asset, or here. */
    public void clearParameterOverride(String name) {
        parameters.clear(name);
    }

    /** The parameters this component overrides, an object or a component as the reference it is kept as — read only. */
    public List<StateTreePropertyBag.Entry> parameterOverrides() {
        return parameters.entries();
    }

    // ---- linked state tree overrides ----

    /**
     * One row of the linked state tree overrides — Unreal's {@code FStateTreeReferenceOverrideItem}: the state tag it is
     * for, and the tree — by its asset — and the parameters such a state runs it with.
     */
    private final class LinkedStateTreeOverride {
        private GameplayTag stateTag;
        private AssetRef stateTree;
        private final StateTreeComponentParameters parameters =
                new StateTreeComponentParameters(StateTreeComponent.this, this::resolve, () -> stateTree.ref());

        private LinkedStateTreeOverride(GameplayTag stateTag, AssetRef stateTree) {
            this.stateTag = stateTag;
            this.stateTree = stateTree;
        }

        @Nullable
        private StateTree resolve() {
            return stateTree.isEmpty() ? null : assets().get(ESAssetKinds.COMPILED_STATE_TREE, stateTree.ref());
        }

        private LinkedStateTreeOverride copy() {
            LinkedStateTreeOverride copy = new LinkedStateTreeOverride(stateTag, stateTree);
            copy.parameters.read(parameters.write());
            return copy;
        }

        /** As a context takes it: {@code tree}, the one it names compiled now, its parameters with these overrides. */
        private StateTreeReference reference(@Nullable StateTree tree) {
            StateTreeReference reference = StateTreeReference.of(tree);
            if (tree != null) {
                StateTreePropertyBag given = parameters.globalParameters(tree);
                for (StateTreePropertyBag.Entry override : parameters.entries()) {
                    StateTreePropertyBag.Entry parameter = given.entry(override.id());
                    if (parameter != null) {
                        reference.setPropertyOverridden(parameter.id(), true);
                        reference.getParameters().set(parameter.name(), parameter.value());
                    }
                }
            }
            return reference;
        }
    }

    /**
     * Unreal's {@code SetLinkedStateTreeOverrides}: the whole table — per state tag, the tree and parameters a Linked Asset
     * state with that tag runs instead of its own asset — kept by each tree's asset (its name, as the asset library compiles
     * it) and each parameter set there; refused, said, when a tree of it is not of this component's kind
     * ({@link #fitsSchema}) or is no asset ({@link #kept}).
     */
    public void setLinkedStateTreeOverrides(StateTreeReferenceOverrides overrides) {
        List<LinkedStateTreeOverride> table = new ArrayList<>();
        for (StateTreeReferenceOverrides.Item item : overrides.getOverrideItems()) {
            StateTree tree = item.stateTreeReference().getStateTree();
            if (tree != null && !fitsSchema(StateTreeSchemas.classOf(tree))) {
                log().warning("SetLinkedStateTreeOverrides: Trying to set the linked overrides '" + item.stateTag()
                        + "' with a wrong schema. " + tree + ".");
                return;
            }
            LinkedStateTreeOverride kept =
                    kept(item.stateTag(), item.stateTreeReference(), "SetLinkedStateTreeOverrides");
            if (kept == null) {
                return;
            }
            table.add(kept);
        }
        linkedStateTreeOverrides.clear();
        linkedStateTreeOverrides.addAll(table);
    }

    /**
     * Unreal's {@code AddLinkedStateTreeOverrides}: {@code reference} for {@code stateTag} — the tag's row replaced where it
     * is, else one more; refused, said, for a tree not of this component's kind, or no asset.
     */
    public void addLinkedStateTreeOverrides(GameplayTag stateTag, StateTreeReference reference) {
        StateTree tree = reference.getStateTree();
        if (tree != null && !fitsSchema(StateTreeSchemas.classOf(tree))) {
            log().warning("AddLinkedStateTreeOverrides: Trying to set the linked overrides with the wrong schema. "
                    + tree + ".");
            return;
        }
        LinkedStateTreeOverride item = kept(stateTag, reference, "AddLinkedStateTreeOverrides");
        if (item != null) {
            StateTreeReferenceOverrides.put(linkedStateTreeOverrides, item, row -> row.stateTag);
        }
    }

    /**
     * The Linked Asset states with this tag run that State Tree asset, at its own parameters, instead of their own asset
     * — the tag's row replaced where it is. Refused, said, for a tree that cannot be found or is not of this component's
     * kind.
     *
     * @param stateTag  the tag of the Linked Asset states that run it
     * @param stateTree the tree they run instead of their own
     * @implNote Unreal's AddLinkedStateTreeOverrides, its node fed by Make State Tree Reference; a State Tree asset here.
     */
    @ScriptCallable
    public void addLinkedStateTreeOverrides(
            GameplayTag stateTag, @ScriptPin(kind = "asset:" + ESAssetKinds.STATE_TREE_ID) String stateTree) {
        StateTree tree = stateTree == null || stateTree.isEmpty()
                ? null
                : assets().get(ESAssetKinds.COMPILED_STATE_TREE, stateTree);
        if (tree == null && stateTree != null && !stateTree.isEmpty()) {
            log().warning("AddLinkedStateTreeOverrides: The State Tree '" + stateTree + "' cannot be found.");
            return;
        }
        addLinkedStateTreeOverrides(stateTag, StateTreeReference.of(tree));
    }

    /**
     * The Linked Asset states with this tag run their own asset again — the tag's row taken off.
     *
     * @param stateTag the tag whose row goes
     * @implNote Unreal's RemoveLinkedStateTreeOverrides.
     */
    @ScriptCallable
    public void removeLinkedStateTreeOverrides(GameplayTag stateTag) {
        // the last one moved into its place, as Unreal's RemoveAtSwap
        StateTreeReferenceOverrides.remove(linkedStateTreeOverrides, stateTag, row -> row.stateTag);
    }

    /**
     * A row kept for {@code reference}: its tree by the asset it was compiled from (its name), each parameter set there — or
     * none, said by {@code caller}, for a tree this side has no asset of: one built in code, which Unreal's pointer would
     * hold, would name nothing as a context next looks it up. Kept unasked while the component is in no tree yet, as a
     * parameter set then is.
     */
    @Nullable
    private LinkedStateTreeOverride kept(GameplayTag stateTag, StateTreeReference reference, String caller) {
        StateTree tree = reference.getStateTree();
        ESAssets library = assets();
        if (tree != null
                && library != ESAssets.NONE
                && library.get(ESAssetKinds.COMPILED_STATE_TREE, tree.name()) == null
                && library.get(ESAssetKinds.STATE_TREE, tree.name()) == null) {
            log().warning(caller + ": The State Tree '" + tree
                    + "' is no asset, and an override keeps its tree's asset.");
            return null;
        }
        LinkedStateTreeOverride item =
                new LinkedStateTreeOverride(stateTag, tree == null ? AssetRef.EMPTY : AssetRef.of(tree.name()));
        if (tree != null) {
            StateTreePropertyBag given = reference.getParameters();
            for (UUID id : reference.propertyOverrides()) {
                StateTreePropertyBag.Entry parameter = tree.defaultParameters().entry(id);
                StateTreePropertyBag.Entry value = given.entry(id);
                if (parameter != null && value != null) {
                    item.parameters.set(parameter, value.value());
                }
            }
        }
        return item;
    }

    /**
     * Whether a tree whose schema is of {@code schemaClass} may run in this component's place for a linked state — Unreal's:
     * its schema is the class of this component's tree's schema or one under it, the component schema when it has none; a
     * tree with no schema may not.
     */
    private boolean fitsSchema(@Nullable Class<?> schemaClass) {
        StateTree own = resolveTree();
        Class<?> base = own != null && own.schema() != null ? own.schema().getClass() : StateTreeComponentSchema.class;
        return schemaClass != null && base.isAssignableFrom(schemaClass);
    }

    /**
     * The class of the schema of the tree asset {@code ref}: its compiled tree's, else read off the asset — one that does not
     * compile is still of its kind, as Unreal's asset picker knows an asset's schema without loading it — or null for no
     * such asset, or one of a kind this build does not have.
     */
    @Nullable
    private Class<?> schemaClassOf(String ref) {
        StateTree tree = assets().get(ESAssetKinds.COMPILED_STATE_TREE, ref);
        if (tree != null) {
            return StateTreeSchemas.classOf(tree);
        }
        CompoundTag asset = assets().get(ESAssetKinds.STATE_TREE, ref);
        StateTreeSchemas.Type type = asset == null ? null : StateTreeSchemas.byId(StateTreeCodec.schemaTypeOf(asset));
        return type == null ? null : type.schemaClass();
    }

    /**
     * The table as {@code context} takes it: each row's tree compiled now and its parameters — null with no rows. A row whose
     * asset is there and does not compile is Unreal's tree not ready to run, which the context refuses with every override:
     * said, and none handed over — the states run their own asset.
     */
    @Nullable
    private StateTreeReferenceOverrides linkedOverridesForContext(StateTreeExecutionContext context) {
        if (linkedStateTreeOverrides.isEmpty()) {
            return null;
        }
        StateTreeReferenceOverrides table = new StateTreeReferenceOverrides();
        for (LinkedStateTreeOverride item : linkedStateTreeOverrides) {
            StateTree tree = item.resolve();
            if (tree == null
                    && !item.stateTree.isEmpty()
                    && assets().get(ESAssetKinds.STATE_TREE, item.stateTree.ref()) != null) {
                log().error("SetLinkedStateTreeOverrides: '" + context.getOwner() + "' using StateTree '"
                        + context.getStateTree() + "' trying to set override '" + item.stateTree.ref()
                        + "' but the tree is not initialized properly.");
                return null;
            }
            table.addOverride(new StateTreeReferenceOverrides.Item(item.stateTag, item.reference(tree)));
        }
        return table;
    }

    // ---- an object or a component of the prefab (doc 52 §4.1.1, ruling 1) ----

    /**
     * Whether a parameter of {@code type} is an object or a component — one this component points at in its own prefab, as
     * a script's exposed variable of the kind does ({@code ScriptVariableKinds}): the asset cannot, having no prefab. A
     * single one only: a list of them has no row to drag onto, as a script's has none.
     */
    public static boolean isPrefabReference(StateTreePropertyType type) {
        return !type.isContainer()
                && (ESObject.class.isAssignableFrom(type.type()) || ESComponent.class.isAssignableFrom(type.type()));
    }

    /** The prefab this component is in — what its object and component parameters point into. */
    @Nullable
    ESObject root() {
        ESObject owner = owner();
        return owner == null ? null : owner.root();
    }

    // ---- the Inspector ----

    /**
     * The asset's parameters below the fields — Unreal's {@code FStateTreeReference} details: each with its override switch
     * and its value, the asset's (and not to be edited) until the switch is on. A tree compiled anew — the asset saved over,
     * or another asset picked — syncs the overrides and makes the rows again, as Unreal's details do on
     * {@code OnPostCompile} and on a new asset. Then the linked state tree overrides ({@link #linkedRows}).
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.component.parameters", false);
        group.setId("es_st_component_parameters");
        ConfiguratorGroup linked = new ConfiguratorGroup("es.state_tree.component.linked_state_tree_overrides", false);
        linked.setId("es_st_component_linked_overrides");
        linked.setTips("es.state_tree.component.linked_state_tree_overrides.tips");
        // in the Inspector before their rows: making them syncs the overrides, a write that goes where the component is
        father.addConfigurators(group, linked);
        StateTree[] shown = {resolveTree()};
        parameterRows(group, shown[0]);
        linkedHeader(linked);
        List<Object> linkedShown = new ArrayList<>(linkedShape());
        linkedRows(linked);
        // on the component's own rows: a hidden group (no parameters yet) is not ticked
        father.addEventListener(UIEvents.TICK, e -> {
            StateTree now = resolveTree();
            if (now != shown[0]) {
                shown[0] = now;
                parameterRows(group, now);
            }
            List<Object> shape = linkedShape();
            if (!shape.equals(linkedShown)) {
                linkedShown.clear();
                linkedShown.addAll(shape);
                linkedRows(linked);
            }
        });
    }

    /** The group's rows for {@code tree}'s parameters, the overrides synced to them first; no group without any. */
    private void parameterRows(ConfiguratorGroup group, @Nullable StateTree tree) {
        group.removeAllConfigurators();
        parameters.rows(group, tree, "");
        group.setDisplay(tree != null && tree.defaultParameters().size() > 0);
    }

    /** What the linked overrides' rows were made for — each row, its tag, its tree and that compiled now. */
    private List<Object> linkedShape() {
        List<Object> shape = new ArrayList<>();
        for (LinkedStateTreeOverride item : linkedStateTreeOverrides) {
            shape.add(item);
            shape.add(item.stateTag);
            shape.add(item.stateTree);
            shape.add(item.resolve());
        }
        return shape;
    }

    /**
     * Unreal's array header on the linked state tree overrides: "+" adds a row, the empty button takes them all away —
     * each a change the Inspector records.
     */
    private void linkedHeader(ConfiguratorGroup group) {
        // written through the group: a running world's object may live on another thread (Configurator#write)
        Button add = smallButton("+", "es.state_tree.component.linked_override.add", () -> {
            group.write(
                    () -> linkedStateTreeOverrides.add(new LinkedStateTreeOverride(GameplayTag.NONE, AssetRef.EMPTY)));
            group.notifyChanges();
        });
        add.setId("es_st_linked_override_add");
        Button empty = smallButton("✕", "es.state_tree.component.linked_override.empty", () -> {
            group.write(linkedStateTreeOverrides::clear);
            group.notifyChanges();
        });
        empty.setId("es_st_linked_override_empty");
        int at = group.lineContainer.getChildren().indexOf(group.tip);
        group.lineContainer.addChildAt(
                empty, at < 0 ? group.lineContainer.getChildren().size() : at);
        group.lineContainer.addChildAt(
                add, at < 0 ? group.lineContainer.getChildren().size() - 1 : at);
    }

    /**
     * Unreal's linked state tree overrides in Details ({@code FStateTreeReferenceOverridesDetails}): a row each —
     * its tag, its tree (of this component's kind only: {@link #fitsSchema}), the tree's parameters under it as the
     * component's own are — and the array element's menu on it: Insert, Delete, Duplicate.
     */
    private void linkedRows(ConfiguratorGroup group) {
        group.removeAllConfigurators();
        for (int i = 0; i < linkedStateTreeOverrides.size(); i++) {
            LinkedStateTreeOverride item = linkedStateTreeOverrides.get(i);
            int index = i;
            ConfiguratorGroup row = new ConfiguratorGroup("", false);
            // in the group first: its parameter rows sync the overrides, a write that goes where the component is
            group.addConfigurators(row);
            // Unreal's element row is named by its tag
            row.setLabel(
                    item.stateTag.isValid()
                            ? Component.literal(item.stateTag.name())
                            : Component.translatable("es.state_tree.editor.target.none"));
            row.setId("es_st_linked_override_" + i);
            row.addConfigurators(InspectorFields.gameplayTag(
                    "es.state_tree.component.linked_state_tag",
                    () -> item.stateTag.isValid() ? item.stateTag.name() : "",
                    value -> {
                        GameplayTag tag = value == null || value.isEmpty() ? null : GameplayTag.tryOf(value);
                        item.stateTag = tag == null ? GameplayTag.NONE : tag;
                    }));
            row.addConfigurators(InspectorFields.assetRef(
                    "es.state_tree.component.linked_state_tree",
                    ESAssetKinds.STATE_TREE,
                    () -> item.stateTree.ref(),
                    value -> {
                        AssetRef picked = value == null || value.isEmpty() ? AssetRef.EMPTY : AssetRef.of(value);
                        // of its kind by the asset, compiling or not, as Unreal's picker filters by the schema
                        if (!picked.isEmpty() && !fitsSchema(schemaClassOf(picked.ref()))) {
                            log().warning(
                                            "Linked State Tree Overrides: Trying to set the linked overrides with the wrong "
                                                    + "schema. " + picked.ref() + ".");
                            return;
                        }
                        item.stateTree = picked;
                    }));
            item.parameters.rows(row, item.resolve(), "linked_" + i + "_");
            row.addMenuContributor((clicked, menu) -> {
                if (clicked != row) {
                    return;
                }
                menu.crossLine();
                menu.leaf(Component.translatable("es.state_tree.component.linked_override.insert"), () -> {
                    group.write(() -> linkedStateTreeOverrides.add(
                            index, new LinkedStateTreeOverride(GameplayTag.NONE, AssetRef.EMPTY)));
                    group.notifyChanges();
                });
                menu.leaf(Component.translatable("es.state_tree.component.linked_override.delete"), () -> {
                    group.write(() -> linkedStateTreeOverrides.remove(item));
                    group.notifyChanges();
                });
                menu.leaf(Component.translatable("es.state_tree.component.linked_override.duplicate"), () -> {
                    group.write(() ->
                            linkedStateTreeOverrides.add(linkedStateTreeOverrides.indexOf(item) + 1, item.copy()));
                    group.notifyChanges();
                });
            });
        }
    }

    private static Button smallButton(String glyph, String tooltipKey, Runnable onClick) {
        Button button = new Button();
        button.setText(glyph);
        button.layout(l -> {
            l.width(12);
            l.height(12);
        });
        button.style(style -> style.tooltips(Component.translatable(tooltipKey)));
        button.setOnClick(e -> onClick.run());
        // a header button must not also fold the group it sits on
        button.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        button.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        button.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        return button;
    }

    /**
     * What is saved beside the fields: the parameters set here under their ids, and — under {@code linked}, a list, in order:
     * an override found by a tag can be under another's ({@link StateTreeExecutionContext#getLinkedStateTreeOverrideForTag})
     * — each linked state tree override's tag, tree and parameters.
     */
    @Override
    public Tag serializeAdditionalNBT(HolderLookup.Provider provider) {
        CompoundTag tag = parameters.write();
        if (!linkedStateTreeOverrides.isEmpty()) {
            ListTag linked = new ListTag();
            for (LinkedStateTreeOverride item : linkedStateTreeOverrides) {
                CompoundTag row = new CompoundTag();
                row.putString("tag", item.stateTag.isValid() ? item.stateTag.name() : "");
                row.putString("tree", item.stateTree.ref());
                row.put("parameters", item.parameters.write());
                linked.add(row);
            }
            tag.put(LINKED_KEY, linked);
        }
        return tag;
    }

    @Override
    public void beforeDeserialize() {
        parameters.clear();
        linkedStateTreeOverrides.clear();
    }

    @Override
    public void deserializeAdditionalNBT(Tag tag, HolderLookup.Provider provider) {
        beforeDeserialize();
        if (tag instanceof CompoundTag compound) {
            // a parameter is under its id, which is never the list's key
            parameters.read(compound);
            for (Tag read : compound.getList(LINKED_KEY, Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) read;
                GameplayTag stateTag = GameplayTag.tryOf(row.getString("tag"));
                String tree = row.getString("tree");
                LinkedStateTreeOverride item = new LinkedStateTreeOverride(
                        stateTag == null ? GameplayTag.NONE : stateTag,
                        tree.isEmpty() ? AssetRef.EMPTY : AssetRef.of(tree));
                item.parameters.read(row.getCompound("parameters"));
                linkedStateTreeOverrides.add(item);
            }
        }
    }

    // =====================================================================================================================
    // events and status
    // =====================================================================================================================

    /**
     * Sends the tree an event: queued for the tree's next transitions, and the tree woken for them. Callable on every
     * machine; a copy whose tree does not run here (a client's, unless it runs on clients too) lets it go unsaid.
     *
     * @param tag     what the event is — what an On Event transition waits for
     * @param payload anything handed along with it, which a transition may bind from
     * @param origin  who sent it, for the debugger
     * @implNote Unreal's {@code SendStateTreeEvent}; the copy Unreal has on such a machine would have no tree to tell.
     */
    @ScriptCallable
    public void sendStateTreeEvent(GameplayTag tag, @Nullable Object payload, String origin) {
        if (!runsHere()) {
            return;
        }
        if (!running) {
            log().warning("SendStateTreeEvent: Trying to send event to a State Tree that is not started yet.");
            return;
        }
        StateTree tree = runningTree;
        if (tree == null) {
            log().warning("SendStateTreeEvent: Trying to send event to State Tree component with invalid asset.");
            return;
        }
        newContext(tree).sendEvent(tag, payload, origin == null ? "" : origin);
    }

    /** {@link #sendStateTreeEvent} with no payload and no origin. */
    public void sendStateTreeEvent(GameplayTag tag) {
        sendStateTreeEvent(tag, null, "");
    }

    /**
     * How the tree is doing: Running, Stopped, Succeeded, Failed or Unset.
     *
     * @implNote Unreal's {@code GetStateTreeRunStatus}.
     */
    @ScriptCallable(pure = true)
    public StateTreeRunStatus getStateTreeRunStatus() {
        return instanceData.executionState().treeRunStatus();
    }

    /** Unreal's {@code GetActiveStateNames} (a debugging aid): the active states, root to leaf. */
    public List<String> getActiveStateNames() {
        StateTree tree = runningTree;
        return tree == null ? List.of() : newContext(tree).getActiveStateNames();
    }

    /** Unreal's {@code OnStateTreeRunStatusChanged}, for Java. */
    public MulticastDelegate<RunStatusChanged> onStateTreeRunStatusChanged() {
        return runStatusChanged;
    }

    /** The compiled tree running, or null. */
    @Nullable
    public StateTree runningTree() {
        return runningTree;
    }

    /** What the running tree keeps per run — for the debugger. */
    public StateTreeInstanceData instanceData() {
        return instanceData;
    }

    // =====================================================================================================================
    // the debugger (doc 55) — the run recorded while somebody reads it
    // =====================================================================================================================

    /**
     * Ten seconds without a debugger asking and its hold on the recording lapses. Each asks every second while its tab is
     * open — in front or behind another — and lets go when the tab closes ({@link #stopRecording}); the lease is for one that
     * went without a word, its client gone. Not two: a client that stops drawing for a moment (a screenshot taken, the
     * window dragged) asks for nothing in it.
     */
    public static final int TRACE_LEASE_TICKS = 200;
    /** How many debuggers may hold one recording — a tab is one; past it a new one is not taken. */
    static final int MAX_TRACE_HOLDERS = 16;
    /** Who holds the recording → the server tick their hold lapses after. */
    private final transient Map<UUID, Long> traceHolders = new HashMap<>();

    /**
     * Records the run for a debugger while it holds on — its Record command, on the server thread. {@code holder} names the
     * debugger (one tab), so that two looking at the same run do not let go of each other's. The first starts the recording
     * with the states active now, as Unreal's first traced event of an instance sends them; each holds it
     * {@value #TRACE_LEASE_TICKS} ticks longer.
     *
     * <p>The lease counts the server's own ticks, not the game time: a world frozen at a breakpoint stops its game time,
     * and a debugger closed there would otherwise hold the recording — and the freeze — for good.
     */
    public void startRecording(MinecraftServer server, UUID holder) {
        if (instanceData.trace() == null) {
            StateTreeTrace trace = new StateTreeTrace(this::gameTime, running ? 1 : 0);
            if (running) {
                trace.activeStates(instanceData.executionState().activeFrames());
            }
            trace.onBreakpoint(event -> StateTreeDebugBreak.hit(this, trace));
            instanceData.setTrace(trace);
            StateTreeDebugBreak.tracing(this);
        }
        if (traceHolders.containsKey(holder) || traceHolders.size() < MAX_TRACE_HOLDERS) {
            traceHolders.put(holder, (long) server.getTickCount() + TRACE_LEASE_TICKS);
        }
    }

    /** A debugger letting go — its tab closed: the recording goes when nobody holds it, and a freeze it made with it. */
    public void stopRecording(MinecraftServer server, UUID holder) {
        if (traceHolders.remove(holder) != null && traceHolders.isEmpty()) {
            releaseTrace(server);
        }
    }

    /**
     * Holds that lapsed let go; the recording with the last — and a freeze it made. The server's tick from the server, not
     * through this component's level: its body may be gone.
     */
    void expireTrace(MinecraftServer server) {
        long now = server.getTickCount();
        traceHolders.values().removeIf(until -> now > until);
        if (traceHolders.isEmpty()) {
            releaseTrace(server);
        }
    }

    private void releaseTrace(MinecraftServer server) {
        StateTreeTrace trace = instanceData.trace();
        if (trace != null) {
            instanceData.setTrace(null);
            StateTreeDebugBreak.released(server, trace);
        }
    }

    /** The game tick now — what the recording stamps its events with. */
    public long gameTime() {
        Level level = level();
        return level == null ? 0L : level.getGameTime();
    }

    private void broadcast(StateTreeRunStatus status) {
        runStatusChanged.broadcast(new RunStatusChanged(status));
    }

    // =====================================================================================================================
    // scheduling — Unreal's ScheduleTickFrame / ConditionalEnableTick / DisableTick
    // =====================================================================================================================

    /** Unreal's {@code ScheduleTickFrame}: asleep, every tick, the next tick, or at the tree's rate. */
    private void scheduleTickFrame(StateTreeScheduledTick next) {
        if (!running || paused) {
            disableTick();
            return;
        }
        if (next.shouldSleep()) {
            disableTick();
            return;
        }
        setTickEnabled(true);
        if (next.shouldTickEveryFrames()) {
            intervalTick = false;
            setTickInterval(1);
        } else {
            // the next tick only is still an interval — Unreal's FORCE_TICK_INTERVAL_DT — and so counts the time since
            intervalTick = true;
            setTickInterval(next.shouldTickOnceNextFrame() ? 1 : ticksFor(next.tickRate()));
        }
    }

    /** A rate in seconds as whole ticks: the first tick at or past it, as Unreal's interval cool-down fires. */
    private static int ticksFor(float seconds) {
        return Math.max(1, (int) Math.ceil(seconds * 20.0f - 1.0e-4f));
    }

    /** Unreal's {@code ConditionalEnableTick}: something wants the tree ticked. */
    private void conditionalEnableTick() {
        scheduleTickFrame(StateTreeScheduledTick.nextFrame(StateTreeScheduledTick.Reason.FORCED));
    }

    /**
     * Unreal's {@code FStateTreeComponentExecutionExtension}: kept with the running tree, it wakes the component, and says
     * which component a node runs under — what a node written as a graph runs its graph as ({@code StateTreeGraphNodeRun}).
     */
    public static final class Extension implements StateTreeExecutionExtension {
        private final StateTreeComponent component;

        private Extension(StateTreeComponent component) {
            this.component = component;
        }

        public StateTreeComponent component() {
            return component;
        }

        @Override
        public void scheduleNextTick(StateTreeScheduledTick.Reason reason) {
            component.conditionalEnableTick();
        }
    }

    /** Unreal's {@code DisableTick}; a tick switched off forgets when it last ran ({@code SetTickFunctionEnable}). */
    private void disableTick() {
        setTickEnabled(false);
        lastIntervalTick = -1L;
    }

    // =====================================================================================================================
    // context — Unreal's SetContextRequirements / CollectExternalData
    // =====================================================================================================================

    private StateTreeExecutionContext newContext(StateTree tree) {
        StateTreeExecutionContext context = new StateTreeExecutionContext(hostEntity(), tree, instanceData);
        context.setLog(log());
        return context;
    }

    /**
     * Unreal's {@code UStateTreeComponent::SetContextRequirements}: the linked state tree overrides handed over — none to
     * hand, nothing to do: a context starts with none — then {@code StateTreeComponentSchema::SetContextRequirements}: the
     * owner of the class the tree's schema expects, and the external data found by {@link #collectExternalData}.
     */
    private boolean setContextRequirements(StateTreeExecutionContext context, boolean logErrors) {
        StateTreeReferenceOverrides overrides = linkedOverridesForContext(context);
        if (overrides != null) {
            context.setLinkedStateTreeOverrides(overrides);
        }
        if (!context.isValid()) {
            return false;
        }
        context.setExternalDataCollector(this::collectExternalData);
        if (!(context.getStateTree().schema() instanceof StateTreeComponentSchema schema)) {
            if (logErrors) {
                log().error("SetContextData: Expected StateTree asset to contain StateTreeComponentSchema. "
                        + "StateTree will not update.");
            }
            return false;
        }
        Entity owner = hostEntity();
        if (owner == null || !schema.ownerClass().isInstance(owner)) {
            if (logErrors) {
                log().error("SetContextData: Could not find context actor of type "
                        + schema.ownerClass().getSimpleName() + ". StateTree will not update.");
                log().error("SetContextRequirements: Missing external data requirements. StateTree will not update.");
            }
            return false;
        }
        return true;
    }

    /**
     * Unreal's {@code StateTreeComponentSchema::CollectExternalData}: a component — the body's running one of that class,
     * the driving mount's first ({@link ESEntityRuntime#find}), else the one handed {@code tree}'s nodes before
     * ({@link #lastExternalData}); an entity — the body, if it is one; a level — the body's. Each missing item said.
     */
    private boolean collectExternalData(
            StateTreeExecutionContext context,
            StateTree tree,
            List<StateTreeLinker.ExternalDataDesc> descs,
            Object[] out) {
        Level level = level();
        if (level == null) {
            log().error("CollectExternalData: External data can't find the world ('" + hostEntity()
                    + "' using StateTree '" + tree + "').");
            return false;
        }
        Entity owner = hostEntity();
        if (owner == null) {
            log().error("CollectExternalData: The external data owner is invalid (using StateTree '" + tree + "').");
            return false;
        }
        Object[] handedBefore = lastExternalData.get(tree);
        Object[] last = handedBefore != null && handedBefore.length == descs.size() ? handedBefore : null;
        int issues = 0;
        for (int i = 0; i < descs.size(); i++) {
            Class<?> type = descs.get(i).type();
            Object found = null;
            String what = null;
            if (ESComponent.class.isAssignableFrom(type)) {
                found = ESEntityRuntime.find(owner, type);
                if (found == null && last != null && last[i] instanceof ESComponent handed && !handed.isDestroyed()) {
                    found = handed;
                }
                what = "component";
            } else if (Entity.class.isAssignableFrom(type)) {
                found = type.isInstance(owner) ? owner : null;
                what = "actor";
            } else if (Level.class.isAssignableFrom(type)) {
                found = type.isInstance(level) ? level : null;
                what = "world";
            }
            out[i] = found;
            if (what != null && found == null) {
                log().error("StateTree " + tree + ": Could not find required " + what + " " + type.getSimpleName());
                issues++;
            }
        }
        if (issues == 0) {
            lastExternalData.put(tree, out.clone());
        }
        return issues == 0;
    }

    /** Unreal's {@code HasValidStateTreeReference}: why the reference cannot run, or null. */
    @Nullable
    private String validReferenceError() {
        return referenceError(resolveTree());
    }

    /** Unreal's {@code HasValidStateTreeReference}, of {@code tree} as the reference's. */
    @Nullable
    private String referenceError(@Nullable StateTree tree) {
        if (stateTree.isEmpty()) {
            return "The State Tree asset is not set";
        }
        if (tree == null || !tree.isReadyToRun()) {
            return "The State Tree schema is not ready to run";
        }
        if (!(tree.schema() instanceof StateTreeComponentSchema)) {
            return "The State Tree schema is not compatible";
        }
        return null;
    }

    @Nullable
    private StateTree resolveTree() {
        return stateTree.isEmpty() ? null : assets().get(ESAssetKinds.COMPILED_STATE_TREE, stateTree.ref());
    }

    /**
     * A tree in the world on an entity, or placed by itself — not a document — on the server, or on any machine when it runs
     * on clients too.
     */
    private boolean runsHere() {
        PrefabInstance tree = tree();
        return tree != null
                && !tree.isEditor()
                && (tree.host() != null || tree.isPlaced())
                && tree.level() != null
                && (tree.level() instanceof ServerLevel || runOnClients);
    }

    /** Whether every machine runs its own copy of the tree (Unreal's plain component), not only the server. */
    public boolean runsOnClients() {
        return runOnClients;
    }

    /** Sets {@link #runsOnClients}, from the next time it begins. */
    public void setRunOnClients(boolean runOnClients) {
        this.runOnClients = runOnClients;
    }

    /** The log, each message saying whose — Unreal's {@code UE_VLOG} names the owner its messages are about. */
    StateTreeLog log() {
        return log;
    }

    /**
     * Whose is worked out as a message is written, not for every context made. While the debugger records the run, it
     * hears them too (doc 55) — Unreal's Visual Logger, which this has not.
     */
    private final transient StateTreeLog log = new StateTreeLog() {
        @Override
        public void warning(String message) {
            StateTreeLog.DEFAULT.warning(hostEntity() + ": " + message);
            trace(StateTreeTraceEvent.Verbosity.WARNING, message);
        }

        @Override
        public void error(String message) {
            StateTreeLog.DEFAULT.error(hostEntity() + ": " + message);
            trace(StateTreeTraceEvent.Verbosity.ERROR, message);
        }

        @Override
        public void info(String message) {
            StateTreeLog.DEFAULT.info(hostEntity() + ": " + message);
            trace(StateTreeTraceEvent.Verbosity.LOG, message);
        }

        private void trace(StateTreeTraceEvent.Verbosity verbosity, String message) {
            StateTreeTrace trace = instanceData.trace();
            if (trace != null) {
                trace.log(verbosity, message);
            }
        }
    };
}
