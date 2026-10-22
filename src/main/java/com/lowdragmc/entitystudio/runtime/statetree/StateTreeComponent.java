package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEvent;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionExtension;
import com.lowdragmc.entitystudio.core.statetree.StateTreeInstanceData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeScheduledTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>Runs a state tree on its body</b> (doc 52) — Unreal's {@code UStateTreeComponent} ({@code StateTreeComponent.h/.cpp}),
 * function by function: Start / Restart / Stop / Pause / Resume Logic, events, the run status and its change event, and a
 * tick that sleeps when the tree has nothing to do ({@code ScheduleTickFrame}) and is woken by whatever gives it something —
 * an event, a request, a finished task ({@link StateTreeExecutionExtension}).
 *
 * <p>One component for every tree, AI or not (doc 52 §2.2): the context is the body it is on ({@link StateTreeComponentSchema});
 * anything else a node needs it asks for as external data — a component of the body, the body itself, its level — found
 * as the tree starts, and again as it ticks and stops ({@code CollectExternalData}).
 *
 * <h2>Where it runs</h2>
 *
 * <p><b>On the server only</b> by default, as Unreal's AI trees are (their controller exists nowhere else); with
 * {@link #runsOnClients} on, on every machine that has the body, each its own copy — Unreal's plain component. A copy that
 * does not run never ticks.
 *
 * <h2>When it starts</h2>
 *
 * <p>Unreal starts it at Begin Play ({@code bStartLogicAutomatically}) and ticks it from the next frame. A tree mounted on a
 * body has no Begin Play here ({@link ESComponent#onBeginPlay}), so it begins on its first tick instead, and is ticked from
 * the one after — the same order. A tree put in the level or spawned begins at once.
 *
 * <h2>A save over its asset</h2>
 *
 * <p>The tree running is stopped and the new one started, as a script saved over is ({@code ScriptComponent}): the instance
 * data belongs to the tree it was made for. Noticed when the component next ticks — a tree asleep notices when it wakes —
 * or when it is started again. An asset that does not resolve (gone, or caught mid-write) leaves the running tree as it
 * is, as Unreal's keeps the tree it holds.
 */
@ScriptClass(category = "es_ai/es_state_tree")
public class StateTreeComponent extends ESComponent implements com.lowdragmc.entitystudio.runtime.ai.BrainComponent {

    public static final String TYPE = "state_tree";

    /** What a change of run status hands over — Unreal's {@code FStateTreeRunStatusChanged}. */
    public record RunStatusChanged(StateTreeRunStatus runStatus) {
    }

    /** <b>State Tree Run Status Changed</b> — Unreal's {@code OnStateTreeRunStatusChanged}: started, finished, stopped. */
    public static final ESEvent<StateTreeComponent, RunStatusChanged> ON_STATE_TREE_RUN_STATUS_CHANGED = ESEvent
            .builder("entitystudio:state_tree/run_status_changed", "es.event.state_tree.run_status_changed",
                    StateTreeComponent.class, RunStatusChanged.class)
            .docs("es.event.state_tree.run_status_changed")
            .category("es.event.category.ai")
            .providedBy("es.event.provider.state_tree")
            .side(ESEvent.Side.BOTH)
            .delegate(component -> component.runStatusChanged)
            .locator(ESEventLocators.inTree(StateTreeComponent.class))
            .param("runStatus", StateTreeRunStatus.class, "es.event.param.run_status", RunStatusChanged::runStatus)
            .build();

    /** The tree it runs — Unreal's {@code StateTreeRef}. */
    @Configurable(name = "es.state_tree.component.state_tree", tips = "es.state_tree.component.state_tree.tips")
    @ESAssetRef(ESAssetKinds.STATE_TREE_ID)
    private AssetRef stateTree = AssetRef.EMPTY;

    /** Unreal's {@code bStartLogicAutomatically}: started when it begins, else when someone calls Start Logic. */
    @Configurable(name = "es.state_tree.component.start_logic_automatically",
            tips = "es.state_tree.component.start_logic_automatically.tips")
    private boolean startLogicAutomatically = true;

    /** Where it runs — see the class comment: off, the server only; on, every machine that has the body. */
    @Configurable(name = "es.state_tree.component.run_on_clients", tips = "es.state_tree.component.run_on_clients.tips")
    private boolean runOnClients;

    /**
     * The tree's parameters this component sets instead of the asset — Unreal's {@code FStateTreeReference} parameters with
     * their override flags ({@code PropertyOverrides}): only what is here is overridden, the rest follow the asset; each
     * keeps to its parameter by the parameter's id, so a rename in the asset keeps it ({@link #syncParameters}). Saved
     * beside the fields.
     */
    private final transient StateTreePropertyBag parameterOverrides = new StateTreePropertyBag();

    /** Unreal's {@code InstanceData} — belongs to {@link #runningTree}. */
    private transient StateTreeInstanceData instanceData = new StateTreeInstanceData();
    private final transient MulticastDelegate<RunStatusChanged> runStatusChanged = new MulticastDelegate<>();
    private final transient Extension extension = new Extension(this);
    /** The compiled tree {@link #instanceData} was made for, or null before the first start. */
    @Nullable
    private transient StateTree runningTree;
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
     * Unreal's {@code FTickFunction::LastIntervalTickSeconds} ({@code TickTaskManager.cpp:2825-2846}), in game ticks: when
     * the tree ticks at an interval (anything but every frame) it is handed the time since it last ran — or since it
     * started — so a tree woken early or slowed by a custom rate counts what passed; -1 while it ticks every frame, and
     * after its tick was off (a tree woken from sleep counts one tick, as Unreal's).
     */
    private transient long lastIntervalTick = -1L;
    /** Whether the tick is at an interval — Unreal's {@code bWasInterval}. */
    private transient boolean intervalTick;
    /**
     * What the running tree's nodes were last handed ({@link #collectExternalData}). A component switched off is not found
     * again — the body's lookup takes running ones only — where Unreal's {@code FindComponentByClass} still finds it; and a
     * body going away is out of its level's table ({@code ESLevelRuntime.forget}) before this one stops its tree, whose nodes
     * then have to be told (Unreal's {@code EndPlay} stops the tree before anything is gone). So a component not found is
     * the one handed before, while it is not destroyed.
     */
    @Nullable
    private transient Object[] lastExternalData;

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

    /** A tree put in the level or spawned begins at once — Unreal's Begin Play. */
    @Override
    public void onBeginPlay() {
        if (runsHere() && !begun) {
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
     * Unreal's {@code TickComponent} — after the first, which is its Begin Play (see the class comment): the tree ticked
     * with the time since it last was, and the next tick scheduled by what the tree wants.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        if (!runsHere()) {
            setTickEnabled(false);
            return;
        }
        if (!begun) {
            begin();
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
        if (!running || currentContext != null || getStateTreeRunStatus() != StateTreeRunStatus.RUNNING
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
     * Unreal's {@code StartLogic}: starts the tree — anew, if it runs already. Callable on every machine, as Unreal's
     * ({@code BrainComponent.h:142-151}): a copy that does not run here (a client's, unless the tree runs on clients too)
     * does nothing.
     */
    @Override
    @ScriptCallable
    public void startLogic() {
        startTree();
    }

    /** Unreal's {@code RestartLogic}: the same as Start Logic. */
    @Override
    @ScriptCallable
    public void restartLogic() {
        startTree();
    }

    /**
     * Unreal's {@code StopLogic}: stops the tree; it stays stopped until started again.
     *
     * @param reason why, for the log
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
            // inside its own tick or start: the stop waits for the end of it, in the same context (Unreal's :245-249)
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
        disableTick();
    }

    /** Unreal's {@code ResumeLogic}: ticking again as the tree wants. */
    @Override
    public void resumeLogic(String reason) {
        paused = false;
        if (running && runningTree != null) {
            scheduleTickFrame(newContext(runningTree).getNextScheduledTick());
        } else {
            disableTick();
        }
    }

    /** Unreal's {@code IsRunning}: started and not stopped — a tree that finished still is. */
    @Override
    @ScriptCallable(pure = true)
    public boolean isRunning() {
        return running;
    }

    /** Unreal's {@code IsPaused}: paused, not ticked, until resumed. */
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
            // Unreal's Start stops a running instance (StateTreeExecutionContext.cpp:1486-1490) — and the new one starts
            // from nothing
            if (running) {
                stopLogic("The State Tree asset changed");
                if (running) {
                    // somebody told of the stop started the new one already
                    return;
                }
            }
            instanceData = new StateTreeInstanceData();
            runningTree = tree;
        }
        runningRef = stateTree.ref();
        // what an earlier run was handed is not this one's: a start finds everything again
        lastExternalData = null;
        StateTreeExecutionContext context = newContext(tree);
        currentContext = context;
        boolean started = false;
        try {
            if (setContextRequirements(context, true)) {
                StateTreeRunStatus previous = context.getStateTreeRunStatus();
                StateTreeRunStatus current = context.start(StateTreeExecutionContext.StartParameters.DEFAULT
                        .withGlobalParameters(globalParameters(tree)).withExtension(extension));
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
     * Unreal's {@code SetStateTree}: refused while the tree runs; checked at once when the component is in the world (a
     * prefab being put together in code has nothing to check it against yet).
     *
     * @param stateTree the state tree asset to run from the next Start Logic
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
     * Unreal's {@code SetStartLogicAutomatically}: whether the tree starts as the body begins.
     *
     * @param startLogicAutomatically on, it starts by itself; off, it waits for Start Logic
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
     * component of this prefab is kept as a reference to it, one elsewhere as itself ({@link #keptType}).
     *
     * @return false when the asset has no such parameter, or not of the value's type; with no asset to ask yet, for nothing,
     *         a list or an array, whose type only the asset can say
     */
    public boolean setParameterOverride(String name, @Nullable Object value) {
        StateTree tree = resolveTree();
        if (tree != null) {
            StateTreePropertyBag.Entry parameter = tree.defaultParameters().entry(name);
            if (parameter == null) {
                log().warning("setParameterOverride: The State Tree '" + stateTree.ref() + "' has no parameter '" + name
                        + "'.");
                return false;
            }
            if (!fits(parameter.type(), value)) {
                log().warning("setParameterOverride: '" + name + "' is a " + parameter.type().type().getSimpleName()
                        + ", not " + (value == null ? "nothing" : "a " + value.getClass().getSimpleName()) + ".");
                return false;
            }
            setOverride(parameter, value);
            return true;
        }
        if (value == null || value instanceof List<?> || value.getClass().isArray()) {
            log().warning("setParameterOverride: '" + name + "' needs the tree to say its type — set it once the component "
                    + "is in the world.");
            return false;
        }
        // no asset to ask yet: kept by its name, which the tree's first start matches (syncParameters)
        StateTreePropertyType kept = keptType(StateTreePropertyType.of(value.getClass()), value);
        parameterOverrides.add(name, kept);
        parameterOverrides.set(name, stored(kept, value));
        return true;
    }

    /**
     * {@code parameter} overridden with {@code value} — under its id and its name in the asset; the others synced first, so
     * their names are the asset's and none is another's now (two parameters that swapped names).
     */
    private void setOverride(StateTreePropertyBag.Entry parameter, @Nullable Object value) {
        StateTree tree = resolveTree();
        if (tree != null) {
            syncParameters(tree);
        }
        StateTreePropertyBag.Entry before = parameterOverrides.entry(parameter.id());
        if (before != null) {
            parameterOverrides.remove(before.name());
        }
        StateTreePropertyType kept = keptType(parameter.type(), value);
        parameterOverrides.add(parameter.id(), parameter.name(), kept);
        parameterOverrides.set(parameter.name(), stored(kept, value));
    }

    /** Lets the asset's value of a parameter through again — the one called {@code name} in the asset, or here. */
    public void clearParameterOverride(String name) {
        StateTree tree = resolveTree();
        StateTreePropertyBag.Entry parameter = tree == null ? null : tree.defaultParameters().entry(name);
        StateTreePropertyBag.Entry override = parameter == null ? null : parameterOverrides.entry(parameter.id());
        parameterOverrides.remove(override != null ? override.name() : name);
    }

    /** The parameters this component overrides, an object or a component as the reference it is kept as — read only. */
    public List<StateTreePropertyBag.Entry> parameterOverrides() {
        return parameterOverrides.entries();
    }

    /**
     * Whether a value may be a parameter of {@code type}: of its class (a number boxed), a list's elements each of its
     * element's class; nothing only where the type can hold nothing (an object). An object or a component may also be
     * given as a reference to one, whose class is checked as the tree starts ({@link #found}).
     */
    private static boolean fits(StateTreePropertyType type, @Nullable Object value) {
        if (isPrefabReference(type)) {
            return value == null || type.type().isInstance(value) || storedType(type).type().isInstance(value);
        }
        if (value == null) {
            return !type.isContainer() && !type.type().isPrimitive();
        }
        if (type.container() == StateTreePropertyType.Container.ARRAY) {
            return type.type().isInstance(value);
        }
        if (type.isContainer()) {
            if (!(value instanceof List<?> list) || type.elementType() == null) {
                return false;
            }
            Class<?> element = StateTreeStructs.box(type.elementType());
            for (Object item : list) {
                if (item == null ? type.elementType().isPrimitive() : !element.isInstance(item)) {
                    return false;
                }
            }
            return true;
        }
        return StateTreeStructs.box(type.type()).isInstance(value);
    }

    /**
     * Unreal's {@code SyncParameters} ({@code StateTreeReference.cpp:8-33}): each override keeps to its parameter by id —
     * renamed with it — and goes when the asset no longer has it. One with an id the asset does not know is matched by its
     * name once and takes the parameter's id: an override set in code before the asset was there (doc 52 §3.8.3).
     */
    private void syncParameters(StateTree tree) {
        StateTreePropertyBag defaults = tree.defaultParameters();
        // made again by id, not renamed in place: two parameters that swapped names would each find the other's name taken
        List<StateTreePropertyBag.Entry> overrides = parameterOverrides.entries();
        parameterOverrides.clear();
        for (StateTreePropertyBag.Entry override : overrides) {
            StateTreePropertyBag.Entry parameter = defaults.entry(override.id());
            if (parameter == null) {
                StateTreePropertyBag.Entry byName = defaults.entry(override.name());
                boolean taken = byName != null && overrides.stream().anyMatch(other -> other.id().equals(byName.id()));
                parameter = taken ? null : byName;
            }
            if (parameter == null || parameterOverrides.entry(parameter.id()) != null) {
                continue;
            }
            if (override.unread() != null && override.type().equals(parameter.type())) {
                // a class this build does not have, as before: kept as the file had it
                parameterOverrides.addUnread(parameter.id(), parameter.name(), override.unread());
                continue;
            }
            // laid out as the asset's parameter is now (Unreal re-lays the stored bag out at sync): a new type takes the
            // value as Unreal's CopyMatchingValues does — so what the Inspector shows and the file saves is of that type
            Object value = migrated(override, parameter);
            StateTreePropertyType kept = keptType(parameter.type(), value);
            parameterOverrides.add(parameter.id(), parameter.name(), kept);
            parameterOverrides.set(parameter.name(), stored(kept, value));
        }
    }

    /**
     * An override's value as {@code parameter}'s type holds it — Unreal's {@code CopyMatchingValues}
     * ({@code PropertyBag.cpp:1158-1245}): the same type copied, a number converted, an object of the class kept — else the
     * asset's value. An object or a component parameter keeps the reference it is kept as, or what it is set to outside the
     * prefab while that is of the parameter's class — else none.
     */
    @Nullable
    private static Object migrated(StateTreePropertyBag.Entry override, StateTreePropertyBag.Entry parameter) {
        StateTreePropertyType kept = storedType(parameter.type());
        if (override.type().equals(kept)) {
            return StateTreeStructs.copyValue(override.value());
        }
        if (isPrefabReference(parameter.type())) {
            return parameter.type().type().isInstance(override.value()) ? override.value() : stored(kept, null);
        }
        if (!override.type().isContainer() && !parameter.type().isContainer() && override.value() != null
                && (isNumber(override.type().type()) && isNumber(parameter.type().type())
                || fits(parameter.type(), override.value()))) {
            return StateTreeEditorOps.migrateValue(override.value(), override.type(), parameter.type());
        }
        return StateTreeStructs.copyValue(parameter.value());
    }

    /**
     * The asset's parameters with this component's overrides, each overridden one's value as its parameter's type holds
     * it ({@link #syncParameters} first) — Unreal's {@code MigrateToNewBagInstanceWithOverrides}.
     */
    private StateTreePropertyBag globalParameters(StateTree tree) {
        syncParameters(tree);
        StateTreePropertyBag parameters = tree.defaultParameters().copy();
        for (StateTreePropertyBag.Entry override : parameterOverrides.entries()) {
            StateTreePropertyBag.Entry parameter = parameters.entry(override.id());
            if (parameter != null) {
                parameters.set(parameter.name(), found(parameter, migrated(override, parameter)));
            }
        }
        return parameters;
    }

    private static boolean isNumber(Class<?> type) {
        Class<?> boxed = StateTreeStructs.box(type);
        return boxed == Boolean.class || Number.class.isAssignableFrom(boxed);
    }

    // ---- an object or a component of the prefab (doc 52 §4.1.1, ruling 1) ----

    /**
     * Whether a parameter of {@code type} is an object or a component — one this component points at in its own prefab, as
     * a script's exposed variable of the kind does ({@code ScriptVariableKinds}): the asset cannot, having no prefab. A
     * single one only: a list of them has no row to drag onto, as a script's has none.
     */
    public static boolean isPrefabReference(StateTreePropertyType type) {
        return !type.isContainer() && (ESObject.class.isAssignableFrom(type.type())
                || ESComponent.class.isAssignableFrom(type.type()));
    }

    /**
     * What an override of a parameter of {@code type} set to {@code value} is kept as: one of this prefab as a reference
     * ({@link #storedType}); one elsewhere — another body's object, a component on no object — as itself, as Unreal's
     * object parameter points at any object: held while this component is, and saved as nothing, a saved prefab having no
     * way to name it.
     */
    private StateTreePropertyType keptType(StateTreePropertyType type, @Nullable Object value) {
        ESObject object = value instanceof ESComponent component ? component.owner()
                : value instanceof ESObject found ? found : null;
        boolean elsewhere = (value instanceof ESObject || value instanceof ESComponent)
                && (object == null || root() == null || object.root() != root());
        return elsewhere ? type : storedType(type);
    }

    /**
     * What an override of a parameter of {@code type} is kept and saved as: an object as an {@link ESObjectRef}, a component
     * as an {@link ESComponentRef} — found as the tree starts ({@link #found}) — anything else as itself.
     */
    private static StateTreePropertyType storedType(StateTreePropertyType type) {
        if (!isPrefabReference(type)) {
            return type;
        }
        return StateTreePropertyType.of(ESObject.class.isAssignableFrom(type.type()) ? ESObjectRef.class
                : ESComponentRef.class);
    }

    /** {@code value} as an override kept as {@code kept} holds it: an object or a component as a reference to it. */
    @Nullable
    private static Object stored(StateTreePropertyType kept, @Nullable Object value) {
        if (kept.type() == ESObjectRef.class && !(value instanceof ESObjectRef)) {
            return new ESObjectRef(value instanceof ESObject object ? object : null);
        }
        if (kept.type() == ESComponentRef.class && !(value instanceof ESComponentRef)) {
            return new ESComponentRef(value instanceof ESComponent component ? component : null);
        }
        return StateTreeStructs.copyValue(value);
    }

    /**
     * An override as the tree is handed it: a reference as what it names in this component's prefab, as a script's exposed
     * variable is resolved — nothing when that is gone, or no longer of the parameter's class (said).
     */
    @Nullable
    private Object found(StateTreePropertyBag.Entry parameter, @Nullable Object stored) {
        Object value = stored instanceof ESObjectRef ref ? ref.resolve(root())
                : stored instanceof ESComponentRef ref ? ref.resolve(root()) : stored;
        if (value != null && isPrefabReference(parameter.type()) && !parameter.type().type().isInstance(value)) {
            log().warning("StartTree: The parameter '" + parameter.name() + "' is a "
                    + parameter.type().type().getSimpleName() + ", and what it is set to here is not; it is left empty.");
            return null;
        }
        return value;
    }

    /** The prefab this component is in — what its object and component parameters point into. */
    @Nullable
    private ESObject root() {
        ESObject owner = owner();
        return owner == null ? null : owner.root();
    }

    // ---- the Inspector ----

    /**
     * The asset's parameters below the fields — Unreal's {@code FStateTreeReference} details: each with its override switch
     * and its value, the asset's (and not to be edited) until the switch is on. A tree compiled anew — the asset saved over,
     * or another asset picked — syncs the overrides and makes the rows again, as Unreal's details do on
     * {@code OnPostCompile} and on a new asset ({@code StateTreeReferenceDetails.cpp:139-200}).
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.component.parameters", false);
        group.setId("es_st_component_parameters");
        StateTree[] shown = {resolveTree()};
        parameterRows(group, shown[0]);
        // on the component's own rows: a hidden group (no parameters yet) is not ticked
        father.addEventListener(UIEvents.TICK, e -> {
            StateTree now = resolveTree();
            if (now != shown[0]) {
                shown[0] = now;
                parameterRows(group, now);
            }
        });
        father.addConfigurators(group);
    }

    /** The group's rows for {@code tree}'s parameters, the overrides synced to them first; no group without any. */
    private void parameterRows(ConfiguratorGroup group, @Nullable StateTree tree) {
        group.removeAllConfigurators();
        if (tree != null) {
            syncParameters(tree);
            for (StateTreePropertyBag.Entry parameter : tree.defaultParameters().entries()) {
                group.addConfigurators(overrideRow(parameter));
            }
        }
        group.setDisplay(tree != null && tree.defaultParameters().size() > 0);
    }

    private Configurator overrideRow(StateTreePropertyBag.Entry parameter) {
        UUID id = parameter.id();
        Configurator row = isPrefabReference(parameter.type()) ? referenceRow(parameter) : valueRow(parameter);
        row.setId("es_st_override_" + parameter.name());
        // a row of its own, so switching is a change of its own (Unreal's override toggle is one transaction, the value
        // another) — an editor merging a row's run of changes would make the two one step
        BooleanConfigurator overridden = new BooleanConfigurator("", () -> parameterOverrides.entry(id) != null, on -> {
            StateTree tree = resolveTree();
            StateTreePropertyBag.Entry asset = tree == null ? null : tree.defaultParameters().entry(id);
            if (asset == null) {
                return;
            }
            if (on) {
                // Unreal's SetPropertyOverridden keeps the value shown: the asset's, now this component's
                setOverride(asset, asset.value());
            } else {
                StateTreePropertyBag.Entry override = parameterOverrides.entry(id);
                if (override != null) {
                    parameterOverrides.remove(override.name());
                }
            }
        }, false, true);
        overridden.setId("es_st_override_switch_" + parameter.name());
        overridden.toggle.style(style -> style.tooltips(Component.translatable("es.state_tree.component.override.tips")));
        row.lineContainer.addChildAt(overridden, 0);
        // the value is the asset's, and read only, until it is overridden
        row.addEventListener(UIEvents.TICK, e -> {
            boolean on = parameterOverrides.entry(id) != null;
            row.inlineContainer.setActive(on);
            if (row instanceof ConfiguratorGroup list) {
                list.configuratorContainer.setActive(on);
            }
        });
        return row;
    }

    private Configurator valueRow(StateTreePropertyBag.Entry parameter) {
        UUID id = parameter.id();
        StateTreePropertyType type = parameter.type();
        Object fallback = type.defaultValue();
        // the row is for the type the parameter had when it was made: one the asset has given another type since shows its
        // type's default and writes nothing — LDLib2's list row throws on a value not a list
        return StateTreeParameterRows.valueRow(parameter.name(), type, () -> {
            StateTreePropertyBag.Entry override = parameterOverrides.entry(id);
            if (override != null) {
                return override.type().equals(type) ? override.value() : fallback;
            }
            StateTree tree = resolveTree();
            StateTreePropertyBag.Entry asset = tree == null ? null : tree.defaultParameters().entry(id);
            return asset == null || !asset.type().equals(type) ? fallback : asset.value();
        }, value -> {
            StateTreePropertyBag.Entry override = parameterOverrides.entry(id);
            if (override != null && override.type().equals(type)) {
                parameterOverrides.set(override.name(), value);
            }
        });
    }

    /**
     * An object or a component parameter's row: the "drag it here" slot a script's exposed variable of the kind has — an
     * object off the Hierarchy, a component of the parameter's class off its bar in the Inspector. Empty until overridden,
     * the asset having nothing to point at.
     */
    private Configurator referenceRow(StateTreePropertyBag.Entry parameter) {
        UUID id = parameter.id();
        Class<?> wanted = parameter.type().type();
        if (ESObject.class.isAssignableFrom(wanted)) {
            return InspectorFields.objectRef(parameter.name(),
                    () -> overrideValue(id) instanceof ESObjectRef ref ? ref : new ESObjectRef(),
                    object -> pointAt(id, new ESObjectRef(wanted.isInstance(object) ? object : null)), this::root);
        }
        return InspectorFields.componentRef(parameter.name(), wanted.asSubclass(ESComponent.class),
                () -> overrideValue(id) instanceof ESComponentRef ref ? ref : new ESComponentRef(),
                component -> pointAt(id, new ESComponentRef(component)), this::root);
    }

    @Nullable
    private Object overrideValue(UUID id) {
        StateTreePropertyBag.Entry override = parameterOverrides.entry(id);
        return override == null ? null : override.value();
    }

    /** An overridden object or component parameter pointed at what {@code ref} names; nothing while not overridden. */
    private void pointAt(UUID id, Object ref) {
        StateTreePropertyBag.Entry override = parameterOverrides.entry(id);
        if (override != null && override.type().type() == ref.getClass()) {
            parameterOverrides.set(override.name(), ref);
        }
    }

    @Override
    public Tag serializeAdditionalNBT(HolderLookup.Provider provider) {
        return StateTreeCodec.writeOverrides(parameterOverrides);
    }

    @Override
    public void beforeDeserialize() {
        parameterOverrides.clear();
    }

    @Override
    public void deserializeAdditionalNBT(Tag tag, HolderLookup.Provider provider) {
        beforeDeserialize();
        if (tag instanceof CompoundTag compound) {
            StateTreeCodec.readOverrides(compound, parameterOverrides);
        }
    }

    // =====================================================================================================================
    // events and status
    // =====================================================================================================================

    /**
     * Unreal's {@code SendStateTreeEvent}: queued for the tree's next transitions, and the tree woken for them. Callable on
     * every machine; a copy whose tree does not run here (a client's, unless it runs on clients too) lets it go unsaid —
     * the copy Unreal has there would have no tree to tell.
     *
     * @param tag     what the event is — what an On Event transition waits for
     * @param payload anything handed along with it, which a transition may bind from
     * @param origin  who sent it, for the debugger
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

    /** Unreal's {@code GetStateTreeRunStatus}. */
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

    private void broadcast(StateTreeRunStatus status) {
        runStatusChanged.broadcast(new RunStatusChanged(status));
    }

    // =====================================================================================================================
    // scheduling — Unreal's ScheduleTickFrame / ConditionalEnableTick / DisableTick
    // =====================================================================================================================

    /** {@code StateTreeComponent.cpp:298-342}: asleep, every tick, the next tick, or at the tree's rate. */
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
     * Unreal's {@code FStateTreeComponentExecutionExtension} ({@code StateTreeComponent.h:25-34}): kept with the running
     * tree, it wakes the component, and says which component a node runs under — what a node written as a graph runs its
     * graph as ({@code StateTreeGraphNodeRun}).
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

    /** Unreal's {@code DisableTick}; a tick switched off forgets when it last ran ({@code SetTickFunctionEnable}, :2452-2455). */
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
     * {@code StateTreeComponentSchema::SetContextRequirements} (:155-208): the owner of the class the tree's schema expects,
     * and the external data found by {@link #collectExternalData}.
     */
    private boolean setContextRequirements(StateTreeExecutionContext context, boolean logErrors) {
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
                log().error("SetContextData: Could not find context actor of type " + schema.ownerClass().getSimpleName()
                        + ". StateTree will not update.");
                log().error("SetContextRequirements: Missing external data requirements. StateTree will not update.");
            }
            return false;
        }
        return true;
    }

    /**
     * {@code StateTreeComponentSchema::CollectExternalData} (:210-275): a component — the body's running one of that class,
     * the driving mount's first ({@link ESEntityRuntime#find}), else the one handed before ({@link #lastExternalData}); an
     * entity — the body, if it is one; a level — the body's. Each missing item said.
     */
    private boolean collectExternalData(StateTreeExecutionContext context, StateTree tree,
                                        List<StateTreeLinker.ExternalDataDesc> descs, Object[] out) {
        Level level = level();
        if (level == null) {
            log().error("CollectExternalData: External data can't find the world ('" + hostEntity() + "' using StateTree '"
                    + tree + "').");
            return false;
        }
        Entity owner = hostEntity();
        if (owner == null) {
            log().error("CollectExternalData: The external data owner is invalid (using StateTree '" + tree + "').");
            return false;
        }
        Object[] last = tree == runningTree && lastExternalData != null && lastExternalData.length == descs.size()
                ? lastExternalData : null;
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
        if (issues == 0 && tree == runningTree) {
            lastExternalData = out.clone();
        }
        return issues == 0;
    }

    /** {@code HasValidStateTreeReference}: why the reference cannot run, or null. */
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
        return tree != null && !tree.isEditor() && (tree.host() != null || tree.isPlaced()) && tree.level() != null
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
    private StateTreeLog log() {
        return log;
    }

    /** Whose is worked out as a message is written, not for every context made. */
    private final transient StateTreeLog log = new StateTreeLog() {
        @Override
        public void warning(String message) {
            StateTreeLog.DEFAULT.warning(hostEntity() + ": " + message);
        }

        @Override
        public void error(String message) {
            StateTreeLog.DEFAULT.error(hostEntity() + ": " + message);
        }
    };
}
