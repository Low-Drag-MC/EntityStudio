package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcInvocation;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventCall;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A script on a prefab: Unreal's Actor Blueprint, as a component. Runs on both sides.
 *
 * <p>It holds one script asset and enters it from whichever of the script's entry nodes the moment calls for
 * (doc 24 §5.3):
 *
 * <table>
 *   <tr><th>entry</th><th>when</th><th>where</th></tr>
 *   <tr><td>{@code Begin Play}</td><td>the component starts running</td><td>both sides</td></tr>
 *   <tr><td>{@code End Play}</td><td>it stops</td><td>both sides</td></tr>
 *   <tr><td>{@code Tick}</td><td>every simulation tick</td><td>both sides</td></tr>
 *   <tr><td>{@code Custom Script Event}, the rpc entries</td><td>called by name</td><td>where called</td></tr>
 *   <tr><td>{@code On Rep Notify}</td><td>a replicated variable is set, or arrives changed</td><td>where it changes
 *   </td></tr>
 *   <tr><td>every other entry</td><td>the event it names fires</td><td>where it fires</td></tr>
 * </table>
 *
 * <p>Every other entry is an event some class declared ({@code ESEvent}): a hit, an overlap, a montage, a tag, a
 * reticle, an input action. This class knows none of them by name: {@link ScriptEventBindings} subscribes each entry on
 * whatever its event finds for this script, which is Unreal's component-bound events, and {@code Bind Event} adds more
 * at run time.
 *
 * <p>A component of its own rather than a script on the input component, where it once lived and ran on the client
 * frame only: an attack needs the server to run an RPC entry and both sides to run notify and montage callbacks, none
 * of which is input, and a boss with a script and no keyboard would have had to carry a component called player
 * input. Unreal has a Character BP and an EnhancedInputComponent as two things, and so does this.
 *
 * <p>Nothing runs in the editor: a document open in the prefab editor is a tree with no entity, and Unreal runs
 * neither {@code BeginPlay} nor {@code Tick} on an actor being edited ({@link #runsHere} says no for it). The notify
 * handler path is separate and does fire in the clip editor's preview, because lighting a notify up is what that
 * preview is for.
 */
public class ScriptComponent extends ESComponent implements LatentHost, ScriptTaskHost {

    public static final String TYPE = "script";

    /**
     * The graph. Empty means the component does nothing, which is what a freshly added one does
     * until somebody assigns a script.
     */
    @Configurable(name = "es.script.asset", tips = "es.script.asset.tips")
    @ESAssetRef(ESAssetKinds.SCRIPT_ID)
    private AssetRef script = AssetRef.EMPTY;

    /**
     * This instance's values for the script's exposed variables (the blackboard's Exposed scope, Unreal's Instance
     * Editable), by name, each as LDLib2 serialises a constant of the declared type. What the Details rows edit and
     * what {@link #setVariable} writes; applied to the runner's variable store whenever a runner is built, so the
     * graph reads them where an unset variable would read its declaration's default (design doc 24 §12.3 item 5).
     *
     * <p>Kept serialised rather than as values because the declared type, needed to serialise a value, lives in the
     * script, and the script is not always resolvable when the component is saved (no tree, a library that has not
     * loaded it yet).
     */
    private final Map<String, CompoundTag> variableOverrides = new LinkedHashMap<>();

    /**
     * Values given through {@link #setVariable} before the script could be resolved (a prefab built in code sets them
     * before the component is on a tree), applied and turned into overrides the moment a runner exists. Null means
     * "clear".
     */
    private final Map<String, Object> pendingVariables = new LinkedHashMap<>();

    /** The tree shape the reference overrides were last resolved against — see {@link #updateTick}. */
    private int resolvedStructureEpoch = -1;

    /** Rebuilt when the reference changes or the asset is saved over. */
    @Nullable
    private EsScriptRunner runner;

    private String resolvedScript = "";

    @Nullable
    private CompoundTag resolvedTag;
    /** Bumped every time the runner is resolved anew or dropped; {@link #detailsEpoch} reports it. */
    private int runnerEpoch;

    private List<NodeModel> beginPlay = List.of();
    private List<NodeModel> endPlay = List.of();
    private List<NodeModel> tick = List.of();
    /** The script's {@code Custom Script Event} entries by name — what {@link #callCustomScriptEvent} and a timer set by event run. */
    private Map<String, List<NodeModel>> customScriptEvents = Map.of();
    /** The script's {@code On Rep Notify} entries, by the name of the replicated variable each runs for. */
    private Map<String, List<NodeModel>> repNotifies = Map.of();

    /** Which of the script's variables replicate, and their slots of this component's state. */
    private final ReplicatedScriptVariables replicated = new ReplicatedScriptVariables();

    /** Java's listeners on replicated variables, by name ({@link #onRepNotify}). */
    private final Map<String, MulticastDelegate<Object>> repListeners = new HashMap<>();

    /**
     * Every event entry of the graph, subscribed, whatever class declared the event ({@code ESEvent}). Nothing about
     * any one event lives in this class: an entry names its event, the event says where to find what raises it, and a
     * firing runs the entry.
     */
    private final ScriptEventBindings events = new ScriptEventBindings(new ScriptEventBindings.Host() {
        @Override
        public void resolve() {
            runner();
        }

        /**
         * There and then, from inside a run of this script too (a tag its flow added, a montage it played), before
         * the node that set it off goes on, as Unreal's delegate runs a Blueprint event inside its broadcast.
         */
        @Override
        public void runEventEntries(List<NodeModel> entries, ESEventCall call) {
            EsScriptRunner active = runner();
            // nor into a graph that took over as this fired and has not begun: its events are bound as it begins
            if (active == null || !takesCalls() || beginWaits) {
                return;
            }
            active.executeNow(context(ScriptContext.timeOf(call), call), entries);
        }

        @Override
        public String side() {
            return ScriptComponent.this.side();
        }

        @Override
        public boolean hasBegun() {
            return begun;
        }
    });

    /** What this graph bound with {@code Bind Event} — let go with the graph. */
    private final BoundEvents boundEvents = new BoundEvents(this::side);

    /**
     * The remote calls this script declares, one per rpc entry node, by name, sorted so both ends number them alike.
     * Empty until the asset resolves; rebuilt with the runner.
     */
    private ESRpcSchema<ESComponent> rpcSchema = ESRpcSchema.empty();

    /** Whether {@code Begin Play} has run and {@code End Play} is therefore owed. */
    private boolean begun;

    @Override
    public String type() {
        return TYPE;
    }

    public String scriptRef() {
        return script.ref();
    }

    public void setScriptRef(String ref) {
        this.script = AssetRef.of(ref);
    }

    /** The Details row's setter: another script means other exposed variables, so the pane rebuilds. */
    @ConfigSetter(field = "script")
    public void setScript(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(script)) {
            return;
        }
        script = next;
        InspectorRefresh.request();
    }

    // ---- exposed variables (design doc 24 §12.3 item 5) ----

    /**
     * Sets this instance's value of an exposed variable, or clears it back to the declaration's default with
     * {@code null}. Takes effect at once on a running script (the next node that reads the variable sees it) and is
     * saved with the component.
     *
     * <p>What a value is for a given variable (an object becomes a uuid reference, a montage a library path, a number
     * the declared width) is the variable's kind's business ({@link ScriptVariableKinds}); nothing here branches on a
     * type.
     *
     * <p>Needs the script resolvable, for the variable's declaration; before that the value is kept and applied when
     * a runner appears. A name the script does not declare as exposed is refused and said so once.
     */
    public void setVariable(String name, @Nullable Object value) {
        EsScriptRunner active = runner();
        if (active == null) {
            // not resolvable yet (no tree, or a library that has not loaded the script). Kept, not dropped: a prefab
            // built in code sets its values before it is anywhere
            pendingVariables.put(name, value);
            return;
        }
        VariableDeclarationModelBase declaration = exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce(
                    "script-variable:" + script.ref() + ":" + name,
                    "script {} declares no exposed variable '{}' — the value was not set",
                    script.ref(),
                    name);
            return;
        }
        ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
        Object stored = kind.stored(value, root(), declaration);
        if (replicated.replicates(name)) {
            markStateDirty();
        }
        if (stored == null) {
            variableOverrides.remove(name);
            active.clearVariable(name); // absent, so the graph reads the declaration's default
            return;
        }
        variableOverrides.put(name, ScriptVariableKinds.wrap(kind, stored, declaration));
        active.setVariable(name, kind.resolve(stored, root()));
    }

    /**
     * This instance's value of an exposed variable in its stored form, or null when it has none of its own: the
     * number, the {@link ESObjectRef} (not the object), the {@code ESComponentRef}, the asset's path. What the
     * component saves and what a row shows; readable off any tree, since the saved value carries its kind.
     */
    @Nullable
    public Object variableOverride(String name) {
        CompoundTag saved = variableOverrides.get(name);
        if (saved == null) {
            return null;
        }
        EsScriptRunner active = runner();
        return ScriptVariableKinds.unwrap(saved, active == null ? null : exposedVariable(active, name));
    }

    /** A row's read: {@link #variableOverride} without resolving the runner again, which may be off this side's thread. */
    @Nullable
    private Object shownOverride(String name) {
        CompoundTag saved = variableOverrides.get(name);
        EsScriptRunner active = runner;
        return saved == null
                ? null
                : ScriptVariableKinds.unwrap(saved, active == null ? null : exposedVariable(active, name));
    }

    /** The names this instance has values of its own for. */
    public Set<String> overriddenVariables() {
        return Collections.unmodifiableSet(variableOverrides.keySet());
    }

    /** Whether the script declares an exposed variable of that name — what another script may reach. */
    public boolean exposes(String name) {
        EsScriptRunner active = runner();
        return active != null && exposedVariable(active, name) != null;
    }

    /**
     * An exposed variable as the running script reads it: the store's value when one has been given, else the
     * declaration's default. Null, and a warning, for a name the script does not expose. What
     * {@code Get Script Variable} answers.
     */
    @Nullable
    public Object readVariable(String name) {
        EsScriptRunner active = runner();
        VariableDeclarationModelBase declaration = active == null ? null : exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce(
                    "script-variable-read:" + script.ref() + ":" + name,
                    "script {} exposes no variable '{}' — it reads as nothing",
                    script.ref(),
                    name);
            return null;
        }
        return active.hasVariable(name) ? active.variable(name) : declaredDefault(declaration);
    }

    /**
     * What the running script holds in {@code name}, whatever the variable's scope — Java's read, as Unreal's C++ reaches
     * a Blueprint's variables by reflection whether or not they are public; {@link #readVariable} is the scripts' own,
     * held to exposed ones. On a client a replicated variable reads what the server sent. Null before the script
     * resolves, and for a name it does not declare, which is said once.
     */
    @Nullable
    public Object variable(String name) {
        EsScriptRunner active = runner();
        if (active == null) {
            return null;
        }
        VariableDeclarationModelBase declaration = declaredVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce(
                    "script-variable-java-read:" + script.ref() + ":" + name,
                    "script {} declares no variable '{}' — it reads as nothing",
                    script.ref(),
                    name);
            return null;
        }
        return active.hasVariable(name) ? active.variable(name) : declaredDefault(declaration);
    }

    /**
     * Hears a replicated variable whenever the script's {@code On Rep Notify} for it would run, with the value it then
     * holds: a {@code Set} on this copy, and on a client a value from the server other than the one held, the tick after
     * it arrived. Kept across the script resolving again; closing what this returns lets go.
     */
    public Subscription onRepNotify(String name, Consumer<Object> listener) {
        EsScriptRunner active = runner;
        if (active != null && !replicated.replicates(name)) {
            ESRpc.warnOnce(
                    "rep-listener-unreplicated:" + script.ref() + ":" + name,
                    "script {}: '{}' does not replicate — a listener on it is never told",
                    script.ref(),
                    name);
        }
        return repListeners
                .computeIfAbsent(name, k -> new MulticastDelegate<>())
                .add(listener);
    }

    /**
     * Writes an exposed variable of the running script: what {@code Set Script Variable} does, from this script or
     * another object's. For the game, not the asset: unlike {@link #setVariable} it is not saved with the component.
     * Takes whatever the kind takes: an object or a reference for an ESObject variable, a component for an ESComponent
     * one, a path for an asset. False, and a warning, for a name the script does not expose.
     *
     * <p>A write as a {@code Set} node's: a replicated variable is sent, and its {@code On Rep Notify} runs here and
     * now, as a Blueprint setting another's RepNotify variable calls the function.
     */
    public boolean writeVariable(String name, @Nullable Object value) {
        EsScriptRunner active = runner();
        VariableDeclarationModelBase declaration = active == null ? null : exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce(
                    "script-variable-write:" + script.ref() + ":" + name,
                    "script {} exposes no variable '{}' — the write was dropped",
                    script.ref(),
                    name);
            return false;
        }
        if (value != null && declaration.getDataType() instanceof Class<?> type && type.isInstance(value)) {
            // held as a Set node holds it: through the kind, another entity's object would come back as the one at the
            // same place in this tree
            active.setVariable(name, value);
        } else {
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
            Object stored = kind.stored(value, root(), declaration);
            active.setVariable(name, stored == null ? null : kind.resolve(stored, root()));
        }
        variableSet(name);
        return true;
    }

    /**
     * The saved values into a runner's store, from the declarations' defaults up: every exposed variable is cleared
     * first, so a value no longer overridden reads its default again after an undo or a reload rather than what the
     * store held before.
     *
     * <p>Only what the script still exposes, and only under the kind it declares now; overrides outlive scripts. A
     * value for a variable the script no longer exposes (made private, or left over from another script this component
     * pointed at) is dropped from the map, and so from the next save. A value still declared but unreadable the way it
     * was saved (a kind this build does not know, or a type the declaration has since changed away from) is kept and
     * not applied: the bytes may read again under the add-on that wrote them or after the author changes the type
     * back, and a store that would have read it as null is no worse for being left at the declaration's default.
     */
    private void applyOverrides(EsScriptRunner runner) {
        List<VariableDeclarationModelBase> exposed = exposedVariables(runner);
        for (VariableDeclarationModelBase declaration : exposed) {
            runner.clearVariable(declaration.getName());
        }
        for (Iterator<Map.Entry<String, CompoundTag>> it =
                        variableOverrides.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<String, CompoundTag> entry = it.next();
            String name = entry.getKey();
            VariableDeclarationModelBase declaration = null;
            for (VariableDeclarationModelBase candidate : exposed) {
                if (name.equals(candidate.getName())) {
                    declaration = candidate;
                }
            }
            if (declaration == null) {
                ESRpc.warnOnce(
                        "script-override-stale:" + script.ref() + ":" + name,
                        "script {}: the saved value of '{}' was dropped — the script no longer exposes it",
                        script.ref(),
                        name);
                it.remove();
                continue;
            }
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.kindOf(entry.getValue());
            Object stored = ScriptVariableKinds.unwrap(entry.getValue(), declaration);
            if (kind == null || stored == null) {
                ESRpc.warnOnce(
                        "script-override-unread:" + script.ref() + ":" + name,
                        "script {}: the saved value of '{}' was kept but not applied — saved as {}, declared {}",
                        script.ref(),
                        name,
                        kind == null ? "a kind this build does not know" : kind.id(),
                        declaration.getDataType());
                continue;
            }
            runner.setVariable(name, kind.resolve(stored, root()));
        }
        ESObject root = root();
        resolvedStructureEpoch = root == null ? -1 : root.structureEpoch();
        if (replicated.any()) {
            markStateDirty();
        }
    }

    /**
     * Re-resolves the references when the tree changed shape since they were resolved: an object a reference names
     * may have arrived (added in the editor after the script resolved, a nested prefab attached later) or gone, and the
     * store must not go on handing the script an object that is no longer in the tree.
     */
    private void followTreeChanges(EsScriptRunner runner) {
        ESObject root = root();
        if (root == null || root.structureEpoch() == resolvedStructureEpoch) {
            return;
        }
        resolvedStructureEpoch = root.structureEpoch();
        for (Map.Entry<String, CompoundTag> entry : variableOverrides.entrySet()) {
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.kindOf(entry.getValue());
            // on a copy, a value the server sent is newer than the prefab's, and would not be sent again
            if (kind == null || !kind.isReference() || replicated.hasReceived(entry.getKey())) {
                continue;
            }
            Object stored = ScriptVariableKinds.unwrap(entry.getValue(), null);
            if (stored != null) {
                runner.setVariable(entry.getKey(), kind.resolve(stored, root));
            }
        }
        if (replicated.any()) {
            markStateDirty();
        }
    }

    @Nullable
    private ESObject root() {
        return owner == null ? null : owner.root();
    }

    /** The script's exposed variables, in blackboard order. */
    static List<VariableDeclarationModelBase> exposedVariables(EsScriptRunner runner) {
        List<VariableDeclarationModelBase> exposed = new ArrayList<>();
        // the model's list is sparse: a deleted variable leaves a null so the indices the nodes hold stay put.
        // Without the guard, deleting one crashed this on the next Inspector rebuild.
        for (VariableDeclarationModelBase declaration :
                runner.graph().graphModel.getGraphVariableModels()) {
            if (declaration != null && declaration.getScope() == VariableScope.EXPOSED) {
                exposed.add(declaration);
            }
        }
        return exposed;
    }

    @Nullable
    private static VariableDeclarationModelBase exposedVariable(EsScriptRunner runner, String name) {
        for (VariableDeclarationModelBase declaration : exposedVariables(runner)) {
            if (name.equals(declaration.getName())) {
                return declaration;
            }
        }
        return null;
    }

    @Nullable
    private static VariableDeclarationModelBase declaredVariable(EsScriptRunner runner, String name) {
        for (VariableDeclarationModelBase declaration :
                runner.graph().graphModel.getGraphVariableModels()) {
            if (declaration != null && name.equals(declaration.getName())) {
                return declaration;
            }
        }
        return null;
    }

    @Nullable
    private static Object declaredDefault(VariableDeclarationModelBase declaration) {
        // ScriptVariableKinds' rule, shared with the animation blueprint's component, which has the same rows
        return ScriptVariableKinds.declaredDefault(declaration);
    }

    /**
     * The exposed variables as Details rows under the script row, each drawn by its kind
     * ({@link ScriptVariableKinds#row}): a number row, a Hierarchy-drop row for an ESObject, a component-drop row for
     * an ESComponent, the library picker for an asset.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        // resolving may retire the runner and build another: a write, done where the component lives
        father.write(this::runner);
        EsScriptRunner active = runner;
        if (active == null) {
            return;
        }
        for (VariableDeclarationModelBase declaration : exposedVariables(active)) {
            String name = declaration.getName();
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
            Configurator row = ScriptVariableKinds.row(
                    kind,
                    name,
                    () -> shownOverride(name),
                    value -> setVariable(name, value),
                    this::root,
                    declaredDefault(declaration),
                    declaration);
            if (row != null) {
                father.addConfigurators(row);
            }
        }
    }

    // ---- persistence of the overrides (the @Persisted fields go the usual way) ----

    /** Written even when empty, so a nested prefab's override of one variable is not an override of the whole map. */
    @Override
    public Tag serializeAdditionalNBT(HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        for (var entry : variableOverrides.entrySet()) {
            tag.put(entry.getKey(), entry.getValue().copy());
        }
        return tag;
    }

    /**
     * The overrides go before the fields are read, not in {@link #deserializeAdditionalNBT}: the parser only calls
     * that when the key is present, and a save with no values has none, yet an undo back to "nothing overridden" must
     * still clear what is there.
     */
    @Override
    public void beforeDeserialize() {
        variableOverrides.clear();
        reapplyOverrides();
    }

    /**
     * Applied to the running graph only when it is still the graph {@code script} names. The parser has just read the
     * fields, so {@code script} may now name another graph while {@link #runner} is still the one before, and checking
     * the restored values against that one drops them as "no longer exposed" (an undo across a script change did).
     * Then the resolution is invalidated instead and the next {@link #runner()} applies them to the graph they belong
     * to. Same graph, the runner keeps its identity and its state, and the values land in it at once, which is also
     * what an undo back to "no values" needs.
     */
    @Override
    public void deserializeAdditionalNBT(Tag tag, HolderLookup.Provider provider) {
        variableOverrides.clear();
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                if (compound.get(key) instanceof CompoundTag value) {
                    variableOverrides.put(key, value.copy());
                }
            }
        }
        reapplyOverrides();
    }

    private void reapplyOverrides() {
        EsScriptRunner active = runner;
        if (active != null && script.ref().equals(resolvedScript)) {
            applyOverrides(active);
        } else {
            resolvedTag = null;
        }
    }

    // ---- lifecycle ----

    /**
     * Subscribes the event entries, as Unreal binds a Blueprint's component-bound events as the actor is constructed,
     * before anything can fire them.
     *
     * <p>{@code Begin Play} is not run from here but from {@link #onBeginPlay}, which follows before anything of the
     * tree ticks: {@code onEnable} fires while the entity's runtime is still building the tree, before the runtime has
     * registered it, so a remote call made from {@code Begin Play} at this moment would have no rpc slot to be
     * addressed by and be dropped on the client. Unreal orders it the same way: {@code BeginPlay} runs after the
     * actor's components are registered, not during.
     */
    @Override
    public void onEnable() {
        boundEvents.open();
        if (runsHere()) {
            runner();
            events.refresh(owner);
        }
    }

    @Override
    public void onDisable() {
        // unbinding forgets what the subscriptions were made against too: switching a component off and on again
        // changes no tree's shape, so a memo left standing would match on the way back and nothing would ever be
        // subscribed again
        events.unbind();
        EndPlayReason reason = stopReason();
        retireRunner(reason == null ? EndPlayReason.DISABLED : reason);
    }

    /**
     * The graph on its way out (the component switched off, the script re-assigned or saved over, the reference
     * cleared): its {@code End Play} runs if its {@code Begin Play} did, its latent plays are forgotten (their nodes
     * belong to it, and executing them on the next graph would at best do nothing and at worst disable the script),
     * and {@code Begin Play} is owed again to whatever graph comes next.
     *
     * @param reason what {@code End Play} hands its graph: the component's, or {@link EndPlayReason#REPLACED} for a
     *     graph swapped out under a running component
     */
    private void retireRunner(EndPlayReason reason) {
        beginWaits = false;
        heldForBegin = List.of();
        forgetTasks();
        forgetLatentActions();
        // closed before End Play runs: what it binds would fire into a graph that has gone
        boundEvents.close();
        if (begun) {
            begun = false;
            EsScriptRunner outgoing = runner;
            if (outgoing != null && !endPlay.isEmpty()) {
                // and what End Play starts is let go as it starts: it is past the sweep above, and nothing would be
                // left to take it back
                retiring = true;
                try {
                    outgoing.execute(context(0f, reason), endPlay);
                } finally {
                    retiring = false;
                }
            }
        }
    }

    /**
     * The exposed-variable rows follow the script: saved over (with a new exposed variable, say), the library hands
     * out a new tag, {@link #runner()} resolves anew and the epoch moves, and the editor polling this rebuilds the
     * pane. Resolving in here is what lets a component with no rows yet notice at all; nothing else in the editor asks
     * for the runner.
     *
     * <p>An epoch, not "did the runner change since the frame last looked": the Inspector's own rows read the
     * variables every tick and that read re-resolves the runner first, so a before/after comparison at any one call
     * site sees nothing move.
     */
    @Override
    public int detailsEpoch() {
        runner();
        return runnerEpoch;
    }

    /**
     * Every simulation tick, on both sides. A script with no {@code Tick} entry costs one empty check per tick.
     *
     * <p>{@code Begin Play} has normally run by now ({@link #onBeginPlay}); a graph that took over since the last tick
     * (replaced, saved over, arriving late) begins here, before anything of it runs ({@link #runner()}).
     */
    @Override
    public void updateTick(float deltaSeconds) {
        if (!runsHere()) {
            return;
        }
        EsScriptRunner active = runner();
        if (active != null) {
            followTreeChanges(active);
            replicated.followReferences(active, root());
            if (replicated.dropDestroyed(active)) {
                markStateDirty();
            }
        }
        if (beginWaits) {
            beginNow(false);
        }
        // what arrived since the last tick, told after the whole message is in, as Unreal calls RepNotifies once an
        // actor's properties are all received: a notify reading another component's replicated state sees this
        // message's, not the one before, whichever slot came first
        tellArrived();
        beginNow(false);
        if (active != null && !tick.isEmpty()) {
            active.execute(context(deltaSeconds, null), tick);
        }
        tickTasks(deltaSeconds);
    }

    /**
     * Ticks the tasks its graph holds that tick ({@link ScriptTask#tickTask}), over a copy, as Unreal's tasks
     * component: one started by another's tick is ticked from the next, one another's tick ended is not. One that
     * throws is said once for this side, the script and where it threw, and ended: it would throw again every tick.
     */
    private void tickTasks(float deltaSeconds) {
        if (tasks.isEmpty()) {
            return;
        }
        for (ScriptTask task : List.copyOf(tasks)) {
            if (!hasTask(task) || !task.isTickingTask()) {
                continue;
            }
            try {
                task.tickTask(deltaSeconds);
            } catch (Exception | LinkageError e) {
                StackTraceElement[] at = e.getStackTrace();
                WarnOnce.warn(
                        "script-task-tick-threw-" + side() + "-" + resolvedScript + "#"
                                + e.getClass().getName() + "@" + (at.length == 0 ? "?" : at[0]),
                        e,
                        "a task of the script '{}' threw as it ticked; it has ended",
                        resolvedScript);
                endTask(task);
            }
        }
    }

    /**
     * {@code Begin Play}, when the component begins play ({@link ESComponent#onBeginPlay}): a spawned prefab the moment
     * it is spawned, as Unreal's actor, whose {@code BeginPlay} runs inside {@code SpawnActor}, so it is listening
     * before whatever spawned it tells it anything; any other tree on an entity in its first tick, before any of its
     * components ticks, so a mover's first landing or the first input reach a script that has begun; a
     * script switched back on there and then. After every other component's own Begin Play ({@link #beginsPlayLast}),
     * the entity's other new prefabs' included. A graph given to it while it runs begins in its next tick instead
     * ({@link #runner()}).
     */
    @Override
    public void onBeginPlay() {
        if (runsHere()) {
            beginNow();
        }
    }

    /** The actor blueprint of its prefab: its {@code Begin Play} follows the components', as Unreal's does. */
    @Override
    protected boolean beginsPlayLast() {
        return true;
    }

    /** Inside {@link #beginNow}: a graph resolved there is begun by it, not again from {@link #runner()}. */
    private boolean beginning;

    /**
     * Resolves, subscribes, then {@code Begin Play} if it is owed, then what was already under way and what was held
     * for it. Resolving first, so a graph replaced since is the one subscribed and begun; subscribing before
     * {@code Begin Play}: a {@code Play Montage} in it fires started on the spot, and a listener attached afterwards
     * would miss it.
     */
    private void beginNow() {
        beginNow(true);
    }

    /** @param resolve whether to resolve first; false for a caller that just has */
    private void beginNow(boolean resolve) {
        if (beginning) {
            return;
        }
        beginning = true;
        try {
            if (resolve) {
                runner();
            }
            events.refresh(owner);
            beginIfDue();
            events.tellOwed();
        } finally {
            beginning = false;
        }
        runHeldForBegin();
    }

    // ---- the tasks its graph started (doc 47 §13.4): Play Montage's, as Unreal's PlayMontageCallbackProxy ----

    /** The tasks running for this script's graph — given back when the graph goes. */
    private final List<ScriptTask> tasks = new ArrayList<>(0);

    /**
     * Holds a task and starts it. Refused, and the task cancelled, while the component runs no graph: nothing would
     * take it back.
     */
    @Override
    public boolean beginTask(ScriptTask task) {
        if (task == null) {
            return false;
        }
        if (runner == null || !isActive() || !runsHere() || retiring) {
            task.cancel();
            return false;
        }
        tasks.add(task);
        task.activate();
        return true;
    }

    /**
     * A task ending itself; only one still held, as Unreal's {@code EndTask} does nothing to a task already finished:
     * one the graph's going let go of that ends itself after is not cancelled again.
     */
    @Override
    public void endTask(ScriptTask task) {
        if (!tasks.removeIf(running -> running == task)) {
            return;
        }
        task.cancel();
        EsScriptRunner active = runner;
        if (active != null) {
            // a task ends after its last chain ran (a montage's On Completed), and that run kept what the entries
            // published for it
            active.settle();
        }
    }

    @Override
    public boolean hasTask(ScriptTask task) {
        for (ScriptTask running : tasks) {
            if (running == task) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs the node's delegate chain there and then ({@link ScriptTaskHost#fireTask}). Nothing when the component runs
     * no graph any more, or for a node of another graph: one saved over since the task was started.
     */
    @Override
    public void fireTask(NodeModel node, Object extra) {
        EsScriptRunner active = runner;
        if (active != null && isActive() && runsHere() && node.getGraphModel() == active.graph().graphModel) {
            active.executeNow(context(ScriptContext.timeOf(extra), extra), List.of(node));
        }
    }

    /**
     * The graph is going: its tasks are given back. Copied first, as a task's cancel may end another. Each is let go
     * whatever another's cancel throws ({@link #letGo}).
     */
    private void forgetTasks() {
        if (!tasks.isEmpty()) {
            List<ScriptTask> running = new ArrayList<>(tasks);
            tasks.clear();
            for (ScriptTask task : running) {
                letGo(task::cancel);
            }
        }
    }

    /**
     * One thing of the outgoing graph's let go of (a task's cancel, a latent wait's): what it throws (a mod's task, a
     * class it reaches that is not there) is said once for this side, the script going and where it threw, and the
     * rest let go all the same, as an ability's run lets go of its own. A throw used to stop the graph's going there,
     * leaving the rest waiting into the next graph, its bindings open, its End Play never run.
     *
     * <p>The script going is the one resolved ({@code resolvedScript}), not the reference: re-resolving retires the
     * old graph after the reference already names the next one, and dropping it after it is cleared.
     */
    private void letGo(Runnable step) {
        try {
            step.run();
        } catch (Exception | LinkageError e) {
            StackTraceElement[] at = e.getStackTrace();
            String going = resolvedScript;
            WarnOnce.warn(
                    "script-let-go-threw-" + side() + "-" + going + "#"
                            + e.getClass().getName() + "@" + (at.length == 0 ? "?" : at[0].toString()),
                    e,
                    "something the script '{}' was letting go of threw; the rest is let go all the same",
                    going);
        }
    }

    /** Which machine this copy is, for what it says: its level's side, the server's when it has no level. */
    private String side() {
        Level level = level();
        return level != null && level.isClientSide() ? "client" : "server";
    }

    // ---- the latent calls' host (doc 24 §14): Delay and the timer nodes wait on the tree's timers ----

    /** The action each latent node waits on, by node: Unreal's FLatentActionManager, for this graph. */
    private final Map<UUID, LatentAction> latentActions = new HashMap<>();
    /**
     * True while the outgoing graph's End Play runs: a wait or a task it starts is past the sweep, with nothing left to
     * take it back, so it is let go as it is started, as an ended ability lets its own go.
     */
    private boolean retiring;

    @Override
    public Object timerOwner() {
        return this;
    }

    /**
     * Back into the graph at {@code node} with {@code extra}: a wait finishing (a bound event's firing runs there and
     * then instead, {@link #resumeNow}, as does a task's delegate, {@link #fireTask}). Nothing when the component has
     * stopped running scripts: a timer that fires after the graph was retired was cleared with it, and one that fires
     * on a disabled component is dropped rather than run on a graph that was told it stopped.
     *
     * <p>And nothing for a node of another graph: a wait started by a graph that has since been saved over comes back
     * to a node the running one does not have.
     */
    @Override
    public void resume(NodeModel node, Object extra) {
        EsScriptRunner active = runner;
        if (active != null && isActive() && runsHere() && node.getGraphModel() == active.graph().graphModel) {
            active.execute(context(ScriptContext.timeOf(extra), extra), List.of(node));
        } else if (extra instanceof LatentInfo.Resume finished) {
            finished.completes(); // the node will not go on, so its finished wait is let go here
        }
    }

    /** {@link #resume} there and then, under the same conditions: a bound event's firing. */
    @Override
    public void resumeNow(NodeModel node, Object extra) {
        EsScriptRunner active = runner;
        if (active != null && isActive() && runsHere() && node.getGraphModel() == active.graph().graphModel) {
            active.executeNow(context(ScriptContext.timeOf(extra), extra), List.of(node));
        }
    }

    @Override
    @Nullable
    public LatentAction latentAction(UUID node) {
        return latentActions.get(node);
    }

    @Override
    public void putLatentAction(UUID node, @Nullable LatentAction action) {
        if (action == null) {
            latentActions.remove(node);
        } else if (retiring || !isActive()) {
            action.cancel();
        } else {
            latentActions.put(node, action);
        }
    }

    /**
     * Runs the script's {@code Custom Script Event} entries named {@code name} with {@code args} by parameter name:
     * Unreal's custom event called from Java, from {@code Call Custom Script Event} or from a timer set by event. A
     * parameter not in {@code args} reads its type's default. There and then, inside a run of the script under way
     * too (its chain has run before the calling node goes on, as Unreal's call), and dropped while the component is
     * switched off or its body has yet to tick ({@link #isStandingBy()}).
     *
     * @return whether the script declares such an event, whatever became of the run
     */
    @Override
    public boolean callCustomScriptEvent(String name, @Nullable Map<String, Object> args) {
        List<NodeModel> entries = customScriptEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        if (beginWaits) {
            holdForBegin(() -> callCustomScriptEvent(name, args));
            return true;
        }
        EsScriptRunner active = runner;
        if (active != null && takesCalls()) {
            active.executeNow(
                    context(0f, new EsLatentNodes.CustomScriptEventCall(name, args == null ? Map.of() : args)),
                    entries);
        }
        return true;
    }

    /**
     * {@link #callCustomScriptEvent(String, Map)} with the values in the order the event declares its parameters,
     * {@code callCustomScriptEvent("hit", 3f, attacker)}; none for an event without any.
     */
    public boolean callCustomScriptEvent(String name, Object... values) {
        return callCustomScriptEvent(name, EventParams.byPosition(customScriptEventParams(name), values));
    }

    /**
     * Runs the custom script event {@code name} on a target, that exact script or every script of an object (unwired,
     * the node passes the caller's own owner): what {@code Call Custom Script Event} does.
     *
     * <p>An object's own scripts, not its subtree's: a component an object may have several of is not the same
     * question as "the one blueprint under here", and fanning an event down into a child prefab's scripts is not what
     * naming the parent means.
     *
     * @return whether any of them declares it
     */
    public static boolean callCustomScriptEvent(
            @Nullable ESTarget target, String name, @Nullable Map<String, Object> args) {
        if (target instanceof ScriptComponent one) {
            return one.callCustomScriptEvent(name, args);
        }
        ESObject object = target == null ? null : target.targetObject();
        boolean any = false;
        if (object != null) {
            for (ESComponent component : object.components()) {
                if (component instanceof ScriptComponent script) {
                    any |= script.callCustomScriptEvent(name, args);
                }
            }
        }
        return any;
    }

    /** The names of the script's {@code Custom Script Event} entries — what a caller may ask for. */
    public Set<String> customScriptEventNames() {
        runner();
        return Collections.unmodifiableSet(customScriptEvents.keySet());
    }

    /** Whether the script declares a {@code Custom Script Event} of that name. */
    public boolean declaresCustomScriptEvent(String name) {
        runner();
        return customScriptEvents.containsKey(name);
    }

    /**
     * The parameters the script's {@code Custom Script Event} {@code name} declares, in pin order: what
     * {@link #callCustomScriptEvent(String, Object...)} matches values to. Empty for an event the script does not
     * declare, or declares without parameters.
     */
    public List<EventParams.Param> customScriptEventParams(String name) {
        runner();
        List<NodeModel> entries = customScriptEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        return entries.get(0) instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsLatentNodes.CustomScriptEventEntry event
                ? event.params()
                : List.of();
    }

    @Override
    public BoundEvents boundEvents() {
        return boundEvents;
    }

    /** The graph is going: whatever its latent nodes were waiting for is off, each whatever another's cancel throws. */
    private void forgetLatentActions() {
        if (latentActions.isEmpty()) {
            return;
        }
        List<LatentAction> pending = List.copyOf(latentActions.values());
        latentActions.clear();
        for (LatentAction action : pending) {
            letGo(action::cancel);
        }
    }

    /** Only from {@link #beginNow}, whose callers have already asked {@link #runsHere}. */
    private void beginIfDue() {
        if (begun) {
            return;
        }
        EsScriptRunner active = runner();
        if (active == null) {
            return; // no script, or none this side can read yet: begin when it arrives
        }
        begun = true;
        beginWaits = false;
        if (!beginPlay.isEmpty()) {
            active.execute(context(0f, null), beginPlay);
        }
    }

    /**
     * Whether this copy runs its script: a tree in the world (on an entity, or placed by itself), not a document.
     * Every copy of an entity runs it (the server's, the driver's and every watcher's), as an actor blueprint does on
     * every machine that has the actor.
     */
    private boolean runsHere() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        return tree != null && !tree.isEditor() && (tree.host() != null || tree.isPlaced());
    }

    /** Whether its entries run when called: on, in the world, and its body's first tick not still to come. */
    private boolean takesCalls() {
        return isActive() && runsHere() && !isStandingBy();
    }

    private ScriptContext context(float deltaSeconds, @Nullable Object extra) {
        return ScriptContext.of(owner, this, deltaSeconds, extra);
    }

    // ---- replicated variables (doc 68 §14): Unreal's replicated Blueprint variables and their RepNotify ----

    /**
     * {@link ReplicatedScriptVariables#FIELDS} slots to every watching client and as many to the owner's alone; which
     * variable is in which slot is the script's business. Not saved, as a script's other running values are not.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        ESStateSchema.Builder<ScriptComponent> self = builder.as(ScriptComponent.class);
        defineSlots(self, "vars.", ESStateField.NET, ReplicatedScriptVariables.WATCHERS);
        defineSlots(self, "ownerVars.", ESStateField.OWNER, ReplicatedScriptVariables.OWNER);
    }

    private static void defineSlots(
            ESStateSchema.Builder<ScriptComponent> builder, String prefix, int flags, int channel) {
        for (int i = 0; i < ReplicatedScriptVariables.FIELDS; i++) {
            int slot = i;
            builder.custom(
                    prefix + slot,
                    flags,
                    (self, out) -> self.replicated.write(channel, slot, self.runner, self.root(), out),
                    (self, in) -> self.replicated.read(channel, slot, self.runner, self.root(), in));
        }
    }

    private void variableSet(String name) {
        if (replicated.replicates(name)) {
            markStateDirty();
        }
        runRepNotify(name);
    }

    private void tellArrived() {
        for (String name : replicated.takeArrived()) {
            runRepNotify(name);
        }
    }

    private void runRepNotify(String name) {
        EsScriptRunner active = runner;
        if (active == null || !takesCalls()) {
            return;
        }
        if (beginWaits) {
            holdForBegin(() -> runRepNotify(name));
            return;
        }
        List<NodeModel> entries = repNotifies.get(name);
        if (entries != null) {
            active.executeNow(context(0f, null), entries);
        }
        MulticastDelegate<Object> listeners = repListeners.get(name);
        if (listeners != null && !listeners.isEmpty() && replicated.replicates(name)) {
            listeners.broadcast(variable(name));
        }
    }

    /**
     * The {@code On Rep Notify} entries by variable. One naming a variable that does not replicate (any more) is said
     * once and left out: it would never run.
     */
    private Map<String, List<NodeModel>> indexRepNotifies(EsScriptGraph graph) {
        Map<String, List<NodeModel>> found = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsScriptNodes.OnRepNotify.class)) {
            if (!(node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsScriptNodes.OnRepNotify entry)) {
                continue;
            }
            VariableDeclarationModelBase declaration = entry.declaration();
            if (declaration == null || !replicated.replicates(declaration.getName())) {
                if (!runsHere()) {
                    continue; // a document being edited: a node placed a moment ago has no variable picked yet
                }
                ESRpc.warnOnce(
                        "rep-notify-unreplicated:" + script.ref() + ":" + node.getUid(),
                        "script {}: an On Rep Notify names {}, which does not replicate — it never runs",
                        script.ref(),
                        declaration == null ? "no variable" : "'" + declaration.getName() + "'");
                continue;
            }
            found.computeIfAbsent(declaration.getName(), k -> new ArrayList<>()).add(node);
        }
        return found.isEmpty() ? Map.of() : found;
    }

    // ---- remote calls (doc 24 §6.2): the table is the graph's entry nodes ----

    /**
     * The graph's rpc entries as this component's calls. Passive: it answers what the last resolve indexed and does
     * not resolve, because the entity runtime asks this while rebuilding its slot tables, and resolving there would
     * rebuild them from inside the rebuild.
     */
    @Override
    public ESRpcSchema<ESComponent> rpcSchema() {
        return rpcSchema;
    }

    /**
     * What the three Call RPC nodes do: the named call, checked against the kind the node promised,
     * with the values its entry declared, in order.
     *
     * @return whether the call ran or was sent; false when absorbed, dropped, or of another kind
     */
    public boolean callRpc(String name, RpcKind kind, Object... args) {
        ESRpcSchema.Definition<ESComponent> definition = rpcSchema.byName(name);
        if (definition == null || definition.kind() != kind) {
            // said once per script and name: a Call Server RPC wired to a Multicast entry runs
            // on the wrong side silently otherwise, which is the failure the kind exists to prevent
            ESRpc.warnOnce(
                    "rpc-call-kind:" + script.ref() + ":" + name,
                    definition == null
                            ? "script {} calls rpc '{}' which it does not declare"
                            : "script {} calls rpc '{}' as {} but it is declared {}",
                    script.ref(),
                    name,
                    kind,
                    definition == null ? null : definition.kind());
            return false;
        }
        return ESRpc.call(this, rpcSchema.indexOf(name), args);
    }

    /**
     * Runs one rpc entry with the decoded call: what every definition in {@link #rpcSchema} does. There and then: a
     * call that runs on this machine, made from inside a run of this script, has run its entry before the calling node
     * goes on, as Unreal's RPC executed locally is a plain call.
     */
    private void runRpc(NodeModel entry, RpcKind kind, Object[] args, RpcInvocation invocation) {
        EsScriptRunner active = runner;
        if (active == null || !isActive() || isStandingBy()) {
            return; // a switched-off script's entries are as silent as the rest of it, as is one yet to begin
        }
        if (beginWaits) {
            holdForBegin(() -> runRpc(entry, kind, args, invocation));
            return;
        }
        Entity sender = invocation.sender() instanceof Entity e ? e : null;
        active.executeNow(
                context(0f, new RpcContext(kind, args == null ? new Object[0] : args, sender, invocation.local())),
                List.of(entry));
    }

    private ESRpcSchema<ESComponent> buildRpcSchema(EsScriptGraph graph) {
        List<NodeModel> entries = new ArrayList<>();
        for (Class<?> type : List.of(
                EsScriptNodes.ServerRpc.class, EsScriptNodes.ClientRpc.class, EsScriptNodes.MulticastRpc.class)) {
            entries.addAll(graph.entriesOf(type));
        }
        // by name, so the index is the same on both ends whatever order the author placed them in
        entries.sort(Comparator.comparing(node -> nameOf(node)));
        ESRpcSchema.Builder<ESComponent> builder = ESRpcSchema.builder();
        String last = null;
        for (NodeModel node : entries) {
            String name = nameOf(node);
            RpcKind kind = kindOf(node);
            if (name.isEmpty() || kind == null) {
                continue; // an entry without a name cannot be called; not an error, just unfinished
            }
            if (name.equals(last)) {
                ESRpc.warnOnce(
                        "rpc-dup:" + script.ref() + ":" + name,
                        "script {} declares rpc '{}' twice; only the first is reachable",
                        script.ref(),
                        name);
                continue;
            }
            last = name;
            ESRpcSchema.RpcHandler<ESComponent> handler =
                    (component, args, invocation) -> ((ScriptComponent) component).runRpc(node, kind, args, invocation);
            // what the entry declares, and nothing at all for one that declares none. Both ends read the declaration
            // out of the same asset, so the digest agrees without anything about it travelling
            RpcArgs args = EsScriptNodes.rpcArgsOf(node);
            switch (kind) {
                case SERVER -> builder.server(name, args, handler);
                case CLIENT -> builder.client(name, args, handler);
                case MULTICAST -> builder.multicast(name, args, handler);
            }
        }
        return builder.build();
    }

    private static String nameOf(NodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof EsScriptNodes.RpcEntry entry
                ? entry.rpcName()
                : "";
    }

    @Nullable
    private static RpcKind kindOf(NodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof EsScriptNodes.RpcEntry entry
                ? entry.rpcKind()
                : null;
    }

    // ---- what the debugger reads (doc 51): ScriptReading on the server, ScriptDebugger on a client ----
    //
    // Passive, every one: none of them resolves. runner() re-resolves when the asset was saved over, and that retires
    // the graph (End Play, its waits, its tasks), so a debugger that only looks must not be what changes what it is
    // looking at. Field reads; nothing here costs a tick anything.

    /** The runner as last resolved, without resolving again — null when there is none. */
    @Nullable
    public EsScriptRunner resolvedRunner() {
        return runner;
    }

    /** Bumped whenever the runner is resolved anew or dropped — what a reader keeps the graph's shape against. */
    public int runnerEpoch() {
        return runnerEpoch;
    }

    /**
     * Whether the graph's {@code Begin Play} entry has run on this copy, so its {@code End Play} is owed. Not the
     * component's {@link #hasBegunPlay()}: a graph that took over waits for the component's next tick, and one not
     * resolved yet has not begun at all.
     */
    public boolean hasGraphBegunPlay() {
        return begun;
    }

    /** The nodes a latent action waits under on this copy — a {@code Delay}, a timer — by node uid. */
    public Set<UUID> pendingLatentNodes() {
        return Collections.unmodifiableSet(latentActions.keySet());
    }

    /** How many of the tasks its graph started still run on this copy — a {@code Play Montage}'s. */
    public int runningTaskCount() {
        return tasks.size();
    }

    /** How many of its event entries listen to {@code event} on {@code source} now — for a debugger. */
    public int entriesListening(ESEvent<?, ?> event, Object source) {
        return events.entriesOn(event, source);
    }

    /** The {@code Custom Script Event} names as the runner was last indexed — {@link #customScriptEventNames()} without resolving. */
    public Set<String> indexedCustomScriptEventNames() {
        return Collections.unmodifiableSet(customScriptEvents.keySet());
    }

    // ---- the runner ----

    /**
     * The runner, resolved or re-resolved. Null when there is no script this side can read.
     *
     * <p>A graph resolved anew while the component is in play (the script replaced or saved over, or arriving late)
     * takes over here, where that is noticed, its predecessor's {@code End Play} run; its own {@code Begin Play} waits
     * for the component's next tick, before its {@code Tick} ({@link #beginWaits}), so it never runs inside whatever
     * noticed (an Inspector's frame, another script reading a variable). Asked again from inside the swap (the outgoing
     * {@code End Play} reading the script), it answers the graph being replaced rather than resolving a second time.
     */
    @Nullable
    public EsScriptRunner runner() {
        String ref = script.ref();
        if (ref.isEmpty()) {
            if (runner != null && !resolving) {
                drop();
            }
            return null;
        }
        if (owner == null || owner.tree() == null || resolving) {
            return runner; // not on a tree yet: whatever was last resolved, or nothing
        }
        CompoundTag tag = assets().get(ESAssetKinds.SCRIPT, ref);
        // identity, not equality: the library hands out a new tag when an asset is saved over, which is how a
        // component notices an edit without diffing anything (AnimationBlueprintComponent does the same on its IR)
        if (!ref.equals(resolvedScript) || tag != resolvedTag) {
            // inside its own Begin Play (beginNow) the graph begins straight after; off, or not in play yet, it begins
            // as the component does
            boolean waits = hasBegunPlay() && isActive() && runsHere() && !beginning;
            resolving = true;
            try {
                retireRunner(EndPlayReason.REPLACED);
                resolvedScript = ref;
                resolvedTag = tag;
                runner = EsScriptRunner.of(tag);
                runnerEpoch++;
                beginWaits = waits && runner != null;
                index(runner);
                if (runner != null) {
                    // the chains a Delay, a task or a bound event will resume read their entry's outputs
                    runner.retainExecOutputsWhile(
                            () -> !latentActions.isEmpty() || !tasks.isEmpty() || !boundEvents.isEmpty());
                    boundEvents.open();
                    runner.onVariableSet(this::variableSet);
                    applyOverrides(runner);
                    if (!pendingVariables.isEmpty()) {
                        Map<String, Object> pending = new LinkedHashMap<>(pendingVariables);
                        pendingVariables.clear();
                        pending.forEach(this::setVariable);
                    }
                    // after the overrides: what the server sent is newer than what the prefab says
                    replicated.applyToNewRunner(runner, root());
                }
            } finally {
                resolving = false;
            }
        }
        return runner;
    }

    /** Inside {@link #runner()}'s resolving: what it is asked meanwhile is answered from what is there. */
    private boolean resolving;

    /**
     * A graph that took over while the component is in play, its {@code Begin Play} waiting for the component's next
     * tick. Until then none of it runs: its events are bound as it begins, and a custom event, a remote call or a
     * RepNotify reaching it is held and run straight after its {@code Begin Play} ({@link #holdForBegin}).
     */
    private boolean beginWaits;

    private List<Runnable> heldForBegin = List.of();

    /** Only while {@link #beginWaits}: asked first, so a call made while nothing waits allocates nothing. */
    private void holdForBegin(Runnable run) {
        if (heldForBegin.isEmpty()) {
            heldForBegin = new ArrayList<>(2);
        }
        heldForBegin.add(run);
    }

    private void runHeldForBegin() {
        EsScriptRunner graph = runner;
        while (begun && !heldForBegin.isEmpty()) {
            List<Runnable> held = heldForBegin;
            heldForBegin = List.of();
            for (Runnable run : held) {
                if (runner != graph) {
                    return; // replaced by what ran: the rest was for the graph that went
                }
                run.run();
            }
        }
    }

    private void drop() {
        retireRunner(EndPlayReason.REPLACED);
        runner = null;
        resolvedScript = "";
        resolvedTag = null;
        runnerEpoch++;
        index(null);
    }

    private void index(@Nullable EsScriptRunner runner) {
        int hadRpcs = rpcSchema.digest();
        replicated.index(runner == null ? null : runner.graph());
        markStateDirty();
        if (runner == null) {
            beginPlay = List.of();
            endPlay = List.of();
            tick = List.of();
            customScriptEvents = Map.of();
            repNotifies = Map.of();
            events.index(null);
            rpcSchema = ESRpcSchema.empty();
            noteRpcTableChanged(hadRpcs);
            return;
        }
        EsScriptGraph graph = runner.graph();
        rpcSchema = buildRpcSchema(graph);
        noteRpcTableChanged(hadRpcs);
        beginPlay = graph.entriesOf(EsScriptNodes.BeginPlay.class);
        endPlay = graph.entriesOf(EsScriptNodes.EndPlay.class);
        tick = graph.entriesOf(EsScriptNodes.Tick.class);
        repNotifies = indexRepNotifies(graph);
        Map<String, List<NodeModel>> named = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event
                    && !event.eventName().isEmpty()) {
                named.computeIfAbsent(event.eventName(), k -> new ArrayList<>()).add(node);
            }
        }
        customScriptEvents = named.isEmpty() ? Map.of() : named;
        // indexing lets go of what the previous graph subscribed to: re-indexing is not a shape change, and a graph
        // whose last entry of an event was just deleted must not stay subscribed to it
        events.index(graph);
    }

    /**
     * The entity runtime numbers rpc slots from what components declare; a table that appeared or changed when the
     * asset resolved is a change the tree's structure epoch has to carry, or the slot the other end is talking about
     * is not the one this side has.
     */
    private void noteRpcTableChanged(int before) {
        if (rpcSchema.digest() != before && owner != null) {
            owner.noteShapeChanged();
        }
    }

    @Override
    public String toString() {
        return "ScriptComponent{script=" + script.ref() + "}";
    }
}
