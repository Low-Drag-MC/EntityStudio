package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcInvocation;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticle;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import net.minecraft.world.entity.Entity;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.Tag;

import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A script on a prefab — Unreal's Actor Blueprint, as a component.</b> Runs on both sides.
 *
 * <p>It holds one script asset and enters it from whichever of the script's entry nodes the moment
 * calls for (doc 24 §5.3):
 *
 * <table>
 *   <tr><th>entry</th><th>when</th><th>where</th></tr>
 *   <tr><td>{@code Begin Play}</td><td>the component starts running</td><td>both sides</td></tr>
 *   <tr><td>{@code End Play}</td><td>it stops</td><td>both sides</td></tr>
 *   <tr><td>{@code Tick}</td><td>every simulation tick</td><td>both sides</td></tr>
 *   <tr><td>{@code Input Action}</td><td>an action fires, on the frame</td><td>the client steering the body</td></tr>
 * </table>
 *
 * <p>The input entries are not run from here but from {@code PlayerInputComponent.updateFrame},
 * which owns the frame cache the handlers write into and the control rotation they accumulate —
 * Unreal's {@code UEnhancedInputComponent} binding actions to functions on the actor blueprint.
 * That component finds every script on its tree and asks each to {@link #runInput run what fired}.
 *
 * <h2>Why a second component rather than a script on the input component</h2>
 *
 * <p>The script used to live on {@code PlayerInputComponent}, which ran it on the client frame and
 * nowhere else. An attack needs the <b>server</b> to run an RPC entry and <b>both</b> sides to run
 * notify and montage callbacks, none of which is "input". A boss with a script and no keyboard
 * would have had to carry a component called player input; Unreal has a Character BP and an
 * EnhancedInputComponent as two things, and so does this.
 *
 * <h2>Nothing runs in the editor</h2>
 *
 * <p>A document open in the prefab editor is a tree with no entity, and Unreal runs neither
 * {@code BeginPlay} nor {@code Tick} on an actor that is being edited. {@link #runsHere} says no
 * for it; the notify handler path is separate and does fire in the clip editor's preview, because
 * lighting a notify up is what that preview is for.
 */
public class ScriptComponent extends ESComponent
        implements MontageListener, LatentHost,
        com.lowdragmc.entitystudio.runtime.movement.ImpactReceiver {

    public static final String TYPE = "script";

    /**
     * The graph. Empty means the component does nothing, which is what a freshly added one does
     * until somebody assigns a script.
     */
    @Configurable(name = "es.script.asset", tips = "es.script.asset.tips")
    @ESAssetRef(ESAssetKinds.SCRIPT_ID)
    private AssetRef script = AssetRef.EMPTY;

    /**
     * This instance's values for the script's <b>exposed</b> variables (the blackboard's Exposed
     * scope — Unreal's Instance Editable), by name, each as LDLib2 serialises a constant of the
     * declared type. What the Details rows edit and what {@link #setVariable} writes; applied to
     * the runner's variable store whenever a runner is built, so the graph reads them where an
     * unset variable would read its declaration's default (design doc 24 §12.3 item 5).
     *
     * <p>Kept serialised rather than as values because the declared type — needed to serialise a
     * value — lives in the script, and the script is not always resolvable when the component is
     * saved (no tree, a library that has not loaded it yet).
     */
    private final Map<String, CompoundTag> variableOverrides = new LinkedHashMap<>();

    /**
     * Values given through {@link #setVariable} before the script could be resolved — a prefab
     * built in code sets them before the component is on a tree — applied, and turned into
     * overrides, the moment a runner exists. Null means "clear".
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
    private List<InputEntry> input = List.of();
    /** The montage entries by the event they wait on; empty until a script with any resolves. */
    private Map<EsMontageNodes.Kind, List<NodeModel>> montageEntries = Map.of();
    /** The script's {@code Custom Event} entries by name — what {@link #callEvent} and a timer set by event run. */
    private Map<String, List<NodeModel>> customEvents = Map.of();
    /** The script's {@code On Hit} entries — what an attack window's hits are delivered to (doc 32 §3.4). */
    private List<NodeModel> onHit = List.of();
    private List<NodeModel> onTakeHit = List.of();
    /** The script's {@code On Movement Impact} entries — what the mover's blocked sweeps go to. */
    private List<NodeModel> onImpact = List.of();
    private List<NodeModel> onOverlapBegin = List.of();
    private List<NodeModel> onOverlapEnd = List.of();
    private List<NodeModel> onActorOverlapBegin = List.of();
    private List<NodeModel> onActorOverlapEnd = List.of();
    private List<NodeModel> onDamaged = List.of();
    private List<NodeModel> onDamageIncoming = List.of();
    private List<NodeModel> onPointDamage = List.of();
    private List<NodeModel> onRadialDamage = List.of();
    private List<NodeModel> onInstigatedAnyDamage = List.of();
    /**
     * The entity whose events the entries above are subscribed to, the subscriptions, and the
     * runner they were made for — see {@link #listenForBody}.
     */
    @Nullable
    private net.minecraft.world.entity.Entity bodyListenedTo;
    private final List<com.lowdragmc.entitystudio.core.util.Subscription> bodySubscriptions = new ArrayList<>(0);
    private int bodyListenEpoch = -1;
    /** Overlaps already open when the entries subscribed, owed to them after Begin Play — see {@link #openOverlaps}. */
    private List<com.lowdragmc.entitystudio.runtime.collision.Overlap> owedBegins = List.of();
    /** The player this component listens to, once it found one on its tree. */
    @Nullable
    private MontagePlayer montagesListenedTo;
    /** The tree shape {@link #listenForMontages} last searched; {@code -1} means "not yet". */
    private int listenEpoch = -1;
    /** The script's {@code On Tag Changed} entries — run when the owner's ability system's tags move. */
    private List<NodeModel> onTagChanged = List.of();
    /** The ability system component this listens to for those, once it found one; see {@link #listenForTags}. */
    @Nullable
    private com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent tagsListenedTo;
    @Nullable
    private com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.TagRegistration tagRegistration;
    /** The tree shape {@link #listenForTags} last searched. */
    private int tagListenEpoch = -1;
    /** The script's {@code On Mover Tag Added/Removed} entries — run when its body's mover's tags move. */
    private List<NodeModel> onMoverTagAdded = List.of();
    private List<NodeModel> onMoverTagRemoved = List.of();
    /** The mover this listens to for those; see {@link #listenForMoverTags}. */
    @Nullable
    private MovementComponent moverTagsListenedTo;
    /** What {@link #listenForMoverTags} last resolved against: the host, its whole shape, whether it rode. */
    private boolean moverTagResolved;
    @Nullable
    private Entity moverTagHost;
    private int moverTagListenEpoch;
    private boolean moverTagHostRiding;
    private final MovementComponent.GameplayTagListener moverTagListener = new MovementComponent.GameplayTagListener() {
        @Override
        public void onGameplayTagAdded(MovementComponent mover, GameplayTag tag,
                                       MovementComponent.MoverEventContext context, boolean external) {
            fireMoverTag(onMoverTagAdded, new EsMoverTagNodes.MoverTagEvent(tag, external,
                    context.causedByRollback()));
        }

        @Override
        public void onGameplayTagRemoved(MovementComponent mover, GameplayTag tag,
                                         MovementComponent.MoverEventContext context, boolean external) {
            fireMoverTag(onMoverTagRemoved, new EsMoverTagNodes.MoverTagEvent(tag, external,
                    context.causedByRollback()));
        }
    };
    /** The script's {@code On Warp Begin/Update/End} entries — run by the mover's warping as a window comes and goes. */
    private List<NodeModel> onWarp = List.of();
    /** The script's {@code On Root Motion} entries — a script root motion window's rewrite of a tick's travel. */
    private List<NodeModel> onRootMotion = List.of();
    /** The script's {@code On Warp Condition} entries — a script switch-off condition's answer. */
    private List<NodeModel> onWarpCondition = List.of();
    /** The script's reticle entries, by event — run when this script's prefab is a target actor's reticle. */
    private Map<WorldReticle.EventKind, List<NodeModel>> reticleEntries = Map.of();

    /**
     * The remote calls this script declares — one per rpc entry node, by name, sorted so both ends
     * number them alike. Empty until the asset resolves; rebuilt with the runner.
     */
    private ESRpcSchema<ESComponent> rpcSchema = ESRpcSchema.empty();

    /** Whether {@code Begin Play} has run and {@code End Play} is therefore owed. */
    private boolean begun;

    /** This moment's live entries. Reused — a run is one thread at a time. */
    private final List<NodeModel> live = new ArrayList<>();

    /** An {@code Input Action} entry and the action it waits on. */
    private record InputEntry(NodeModel node, String actionId) {
    }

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
     * Sets this instance's value of an exposed variable, or clears it back to the declaration's
     * default with {@code null}. Takes effect at once on a running script — the next node that
     * reads the variable sees it — and is saved with the component.
     *
     * <p>What a value <i>is</i> for a given variable — an object becomes a uuid reference, a
     * montage a library path, a number the declared width — is the variable's kind's business
     * ({@link ScriptVariableKinds}); nothing here branches on a type.
     *
     * <p>Needs the script resolvable, for the variable's declaration; before that the value is
     * kept and applied when a runner appears. A name the script does not declare as exposed is
     * refused and said so once.
     */
    public void setVariable(String name, @Nullable Object value) {
        EsScriptRunner active = runner();
        if (active == null) {
            // not resolvable yet — no tree, or a library that has not loaded the script. Kept,
            // not dropped: a prefab built in code sets its values before it is anywhere
            pendingVariables.put(name, value);
            return;
        }
        VariableDeclarationModelBase declaration = exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce("script-variable:" + script.ref() + ":" + name,
                    "script {} declares no exposed variable '{}' — the value was not set", script.ref(), name);
            return;
        }
        ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
        Object stored = kind.stored(value, root(), declaration);
        if (stored == null) {
            variableOverrides.remove(name);
            active.clearVariable(name);   // absent, so the graph reads the declaration's default
            return;
        }
        variableOverrides.put(name, ScriptVariableKinds.wrap(kind, stored, declaration));
        active.setVariable(name, kind.resolve(stored, root()));
    }

    /**
     * This instance's value of an exposed variable in its <b>stored</b> form, or null when it has
     * none of its own: the number, the {@link ESObjectRef} (not the object), the
     * {@link ESComponentRef}, the asset's path. What the component saves and what a row shows;
     * readable off any tree, since the saved value carries its kind.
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
     * An exposed variable as the running script reads it: the store's value when one has been
     * given, else the declaration's default. Null, and a warning, for a name the script does not
     * expose — what {@code Get Script Variable} answers.
     */
    @Nullable
    public Object readVariable(String name) {
        EsScriptRunner active = runner();
        VariableDeclarationModelBase declaration = active == null ? null : exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce("script-variable-read:" + script.ref() + ":" + name,
                    "script {} exposes no variable '{}' — it reads as nothing", script.ref(), name);
            return null;
        }
        return active.hasVariable(name) ? active.variable(name) : declaredDefault(declaration);
    }

    /**
     * Writes an exposed variable of the running script — what {@code Set Script Variable} does,
     * from this script or another object's. For the game, not the asset: unlike
     * {@link #setVariable} it is not saved with the component. Takes whatever the kind takes: an
     * object or a reference for an ESObject variable, a component for an ESComponent one, a path
     * for an asset. False, and a warning, for a name the script does not expose.
     */
    public boolean writeVariable(String name, @Nullable Object value) {
        EsScriptRunner active = runner();
        VariableDeclarationModelBase declaration = active == null ? null : exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce("script-variable-write:" + script.ref() + ":" + name,
                    "script {} exposes no variable '{}' — the write was dropped", script.ref(), name);
            return false;
        }
        ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
        Object stored = kind.stored(value, root(), declaration);
        active.setVariable(name, stored == null ? null : kind.resolve(stored, root()));
        return true;
    }

    /**
     * The saved values into a runner's store, from the declarations' defaults up: every exposed
     * variable is cleared first, so a value no longer overridden reads its default again after an
     * undo or a reload rather than what the store held before.
     *
     * <p>Only what the script <b>still</b> exposes, and only under the kind it declares now.
     * Overrides outlive scripts. A value for a variable the script no longer exposes (made private,
     * or left over from another script this component pointed at) is dropped from the map, and so
     * from the next save. A value that is still declared but cannot be read the way it was saved —
     * a kind this build does not know, or a type the declaration has since changed away from — is
     * <b>kept and not applied</b>: the bytes may read again under the add-on that wrote them or
     * after the author changes the type back, and a store that would have read it as null is no
     * worse for being left at the declaration's default.
     */
    private void applyOverrides(EsScriptRunner runner) {
        List<VariableDeclarationModelBase> exposed = exposedVariables(runner);
        for (VariableDeclarationModelBase declaration : exposed) {
            runner.clearVariable(declaration.getName());
        }
        for (Iterator<Map.Entry<String, CompoundTag>> it = variableOverrides.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, CompoundTag> entry = it.next();
            String name = entry.getKey();
            VariableDeclarationModelBase declaration = null;
            for (VariableDeclarationModelBase candidate : exposed) {
                if (name.equals(candidate.getName())) {
                    declaration = candidate;
                }
            }
            if (declaration == null) {
                ESRpc.warnOnce("script-override-stale:" + script.ref() + ":" + name,
                        "script {}: the saved value of '{}' was dropped — the script no longer exposes it",
                        script.ref(), name);
                it.remove();
                continue;
            }
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.kindOf(entry.getValue());
            Object stored = ScriptVariableKinds.unwrap(entry.getValue(), declaration);
            if (kind == null || stored == null) {
                ESRpc.warnOnce("script-override-unread:" + script.ref() + ":" + name,
                        "script {}: the saved value of '{}' was kept but not applied — saved as {}, declared {}",
                        script.ref(), name, kind == null ? "a kind this build does not know" : kind.id(),
                        declaration.getDataType());
                continue;
            }
            runner.setVariable(name, kind.resolve(stored, root()));
        }
        ESObject root = root();
        resolvedStructureEpoch = root == null ? -1 : root.structureEpoch();
    }

    /**
     * Re-resolves the references when the tree changed shape since they were resolved: an object
     * a reference names may have arrived (added in the editor after the script resolved, a nested
     * prefab attached later) or gone, and the store must not go on handing the script an object
     * that is no longer in the tree.
     */
    private void followTreeChanges(EsScriptRunner runner) {
        ESObject root = root();
        if (root == null || root.structureEpoch() == resolvedStructureEpoch) {
            return;
        }
        resolvedStructureEpoch = root.structureEpoch();
        for (Map.Entry<String, CompoundTag> entry : variableOverrides.entrySet()) {
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.kindOf(entry.getValue());
            if (kind == null || !kind.isReference()) {
                continue;
            }
            Object stored = ScriptVariableKinds.unwrap(entry.getValue(), null);
            if (stored != null) {
                runner.setVariable(entry.getKey(), kind.resolve(stored, root));
            }
        }
    }

    @Nullable
    private ESObject root() {
        return owner == null ? null : owner.root();
    }

    /** The script's exposed variables, in blackboard order. */
    static List<VariableDeclarationModelBase> exposedVariables(EsScriptRunner runner) {
        List<VariableDeclarationModelBase> exposed = new ArrayList<>();
        // ⚠️ The model's list is sparse — a deleted variable leaves a null so the indices the nodes
        // hold stay put. Without the guard, deleting one crashed this on the next Inspector rebuild.
        for (VariableDeclarationModelBase declaration : runner.graph().graphModel.getGraphVariableModels()) {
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
    private static Object declaredDefault(VariableDeclarationModelBase declaration) {
        // moved to ScriptVariableKinds when the animation blueprint's component grew the same
        // rows; kept as a private forwarder so this file still reads the way it did
        return ScriptVariableKinds.declaredDefault(declaration);
    }

    /**
     * The exposed variables as Details rows under the script row, each drawn by its kind
     * ({@link ScriptVariableKinds#row}): a number row, a Hierarchy-drop row for an ESObject, a
     * component-drop row for an ESComponent, the library picker for an asset.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        EsScriptRunner active = runner();
        if (active == null) {
            return;
        }
        for (VariableDeclarationModelBase declaration : exposedVariables(active)) {
            String name = declaration.getName();
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
            Configurator row = ScriptVariableKinds.row(kind, name,
                    () -> variableOverride(name), value -> setVariable(name, value), this::root,
                    declaredDefault(declaration), declaration);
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
     * The overrides go before the fields are read, not in {@link #deserializeAdditionalNBT}: the
     * parser only calls that when the key is present, and a save with no values has none — an
     * undo back to "nothing overridden" must still clear what is there.
     */
    @Override
    public void beforeDeserialize() {
        variableOverrides.clear();
        reapplyOverrides();
    }

    /**
     * ⚠️ Applied to the running graph only when it is still the graph {@code script} names. The
     * parser has just read the fields, so {@code script} may now name another graph while
     * {@link #runner} is still the one before; checking the restored values against that one
     * dropped them as "no longer exposed" (an undo across a script change did exactly that). Then
     * the resolution is invalidated instead and the next {@link #runner()} applies them to the
     * graph they belong to. Same graph, the runner keeps its identity and its state, and the
     * values land in it at once — which is also what an undo back to "no values" needs.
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
     * ⚠️ <b>{@code Begin Play} is NOT delivered from here</b> but from the first {@link #updateTick}
     * after the component started running. {@code onEnable} fires while the entity's runtime is
     * still building the tree — before the runtime has registered it — so a remote call made from
     * {@code Begin Play} at this moment has no rpc slot to be addressed by and is dropped on the
     * client (the multi-client rpc scenario found exactly that). Unreal orders it the same way:
     * {@code BeginPlay} runs after the actor's components are registered, not during.
     */
    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        if (montagesListenedTo != null) {
            montagesListenedTo.removeListener(this);
            montagesListenedTo = null;
        }
        stopListeningForTags();
        stopListeningForMoverTags();
        stopListeningForBody();
        // ⚠️ And forget what the searches were memoised on: switching a component off and on again
        // changes no tree's shape, so a memo left standing matched on the way back and nothing was
        // ever subscribed again — every montage, tag and mover tag entry dead for good
        listenEpoch = -1;
        tagListenEpoch = -1;
        moverTagResolved = false;
        retireRunner();
    }

    /**
     * The graph on its way out — the component switched off, the script re-assigned or saved
     * over, the reference cleared: its {@code End Play} runs if its {@code Begin Play} did, its
     * latent plays are forgotten (their nodes belong to it, and executing them on the next graph
     * would at best do nothing and at worst disable the script), and {@code Begin Play} is owed
     * again to whatever graph comes next.
     */
    private void retireRunner() {
        forgetLatentPlays();
        forgetLatentTimers();
        if (begun) {
            begun = false;
            EsScriptRunner outgoing = runner;
            if (outgoing != null && !endPlay.isEmpty()) {
                outgoing.execute(context(0f, null), endPlay);
            }
        }
    }

    /**
     * The exposed-variable rows follow the script: saved over — with a new exposed variable, say —
     * the library hands out a new tag, {@link #runner()} resolves anew and the epoch moves, and the
     * editor polling this rebuilds the pane. Resolving in here is what lets a component with no
     * rows yet notice at all; nothing else in the editor asks for the runner.
     *
     * <p>⚠️ An epoch, not "did the runner change since the frame last looked": the Inspector's own
     * rows read the variables every tick and that read re-resolves the runner first, so a
     * before/after comparison at any one call site sees nothing move.
     */
    @Override
    public int detailsEpoch() {
        runner();
        return runnerEpoch;
    }

    /**
     * Every simulation tick, on both sides. {@code Begin Play} is delivered from here, on the first
     * tick the component runs on — see {@link #onEnable} for why not earlier — and on the first
     * tick the asset resolves when it resolved late; a script with no {@code Tick} entry then costs
     * one empty check per tick.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        if (!runsHere()) {
            return;
        }
        // resolve (which indexes the entries) and subscribe BEFORE Begin Play: a Play Montage in
        // Begin Play fires started on the spot, and a listener attached afterwards misses it
        EsScriptRunner active = runner();
        listenForMontages();
        listenForTags();
        listenForMoverTags();
        listenForBody();
        if (active != null) {
            followTreeChanges(active);
        }
        beginIfDue();
        tellOwedBegins();
        if (active != null && !tick.isEmpty()) {
            active.execute(context(deltaSeconds, null), tick);
        }
    }

    // ---- montage events (doc 24 §4.9.3): the component is the listener, its entries the handlers ----

    /**
     * Subscribes to the montages of the owner's animation blueprint component (its own, else the
     * first below it — {@link EsMontageNodes#playerOn}), once there is one and the script has an
     * entry that wants to hear. The events a script hears are its own object's, the same object
     * its unwired montage nodes act on. Retried every tick until then:
     * the blueprint component may resolve after this one, or be added later.
     */
    private void listenForMontages() {
        // ⚠️ The search below is a subtree walk, and this runs every tick of every script component
        // that has a montage entry. What it looks for only moves when the tree's shape does, so ask
        // the tree's own counter first: a component added or removed anywhere bumps it, which is
        // exactly when a different blueprint could become the answer. (Not a latch — see below for
        // why the answer has to be re-checked at all.)
        // ⚠️ The epoch ALONE. It used to also require that a player had been found, which inverted
        // the memo in the case it was written for: a tree with montage entries and no animation
        // blueprint never finds one, so the guard never held and the subtree walk ran every tick —
        // the walk that cannot even stop early, because it is looking for something absent. The
        // reason given for re-checking (the blueprint component being swapped) is a component being
        // added or removed, which bumps the epoch anyway.
        int epoch = owner == null ? -1 : owner.root().structureEpoch();
        if (epoch == listenEpoch) {
            return;
        }
        listenEpoch = epoch;
        // no entry wants to hear (any more — the script may have changed): off whatever player
        // the previous script was on, not left registered there for nothing
        MontagePlayer player = montageEntries.isEmpty() ? null : EsMontageNodes.playerOn(owner);
        if (player == montagesListenedTo) {
            return;
        }
        // ⚠️ Compared, not latched. The player is a field of one animation blueprint component,
        // and removing that component and adding another (an ordinary edit in the Inspector)
        // leaves a script subscribed to a player nothing advances any more — the montage events
        // simply stop arriving, with nothing to say why.
        if (montagesListenedTo != null) {
            montagesListenedTo.removeListener(this);
        }
        montagesListenedTo = player;
        if (player != null) {
            player.addListener(this);
        }
    }

    // ---- tag events: the same shape, on the owner's ability system component ----

    /**
     * Subscribes to the owner's ability system component ({@link
     * com.lowdragmc.entitystudio.runtime.ability.AbilitySystems#of}) once there is one and the
     * script has an {@code On Tag Changed} entry; memoised on the tree's shape and compared, not
     * latched, for the reasons {@link #listenForMontages} gives.
     */
    private void listenForTags() {
        int epoch = owner == null ? -1 : owner.root().structureEpoch();
        if (epoch == tagListenEpoch) {
            return;
        }
        tagListenEpoch = epoch;
        com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent system = onTagChanged.isEmpty()
                ? null : com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(owner);
        if (system == tagsListenedTo) {
            return;
        }
        stopListeningForTags();
        tagsListenedTo = system;
        if (system != null) {
            tagRegistration = system.addTagListener(
                    com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                    this::fireTagChanged);
        }
    }

    private void stopListeningForTags() {
        if (tagsListenedTo != null) {
            tagsListenedTo.removeTagListener(tagRegistration);
            tagsListenedTo = null;
            tagRegistration = null;
        }
    }

    /**
     * Runs the {@code On Tag Changed} entries whose filter the moved tag is under — an entry on
     * {@code state} hears {@code state.stunned}. A fresh list per event, as {@link #fireMontage}.
     */
    private void fireTagChanged(GameplayTag tag, int count, int previous) {
        EsScriptRunner active = runner;
        if (active == null || onTagChanged.isEmpty() || !isActive()) {
            return;
        }
        List<NodeModel> wanted = null;
        for (NodeModel node : onTagChanged) {
            EsTagNodes.TagEntry entry = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsTagNodes.TagEntry found ? found : null;
            if (entry == null) {
                continue;
            }
            String filter = entry.filter();
            GameplayTag wantedTag = filter.isEmpty() ? null : GameplayTag.tryOf(filter);
            // ⚠️ The event arrives once per tag in the chain (the tag, then each ancestor), so an
            // entry filtered to `state` must take the `state` event and NOT also the `state.stunned`
            // one — exact here, hierarchical by virtue of the ancestor events themselves.
            if (wantedTag == null ? filter.isEmpty() : tag == wantedTag) {
                if (wanted == null) {
                    wanted = new ArrayList<>(2);
                }
                wanted.add(node);
            }
        }
        if (wanted != null) {
            active.execute(context(0f, new EsTagNodes.TagEvent(tag, count, previous)), wanted);
        }
    }

    // ---- mover tag events: the same shape, on the tree's mover ----

    /**
     * Subscribes to the mover driving the body this script rides, once there is one and the script
     * has an {@code On Mover Tag} entry — the mover its unwired tag nodes talk about
     * ({@code EsMoverTagNodes} aims at {@code DrivenEntities.drivingMover}), which may live on
     * another mount's tree. So it is memoised on the whole entity's shape and on whether it rides,
     * not on this tree's, and asked again once the mover it holds stops running.
     */
    private void listenForMoverTags() {
        boolean wanted = !onMoverTagAdded.isEmpty() || !onMoverTagRemoved.isEmpty();
        PrefabInstance tree = owner == null ? null : owner.tree();
        Entity host = wanted && tree != null ? tree.host() : null;
        ESEntityRuntime runtime = host == null ? null : ESEntityRuntime.of(host);
        int epoch = runtime == null ? 0 : runtime.shapeEpoch();
        boolean riding = host != null && host.isPassenger();
        if (moverTagResolved && host == moverTagHost && epoch == moverTagListenEpoch
                && riding == moverTagHostRiding
                && (moverTagsListenedTo == null || moverTagsListenedTo.isActive())) {
            return;
        }
        moverTagResolved = true;
        moverTagHost = host;
        moverTagListenEpoch = epoch;
        moverTagHostRiding = riding;
        MovementComponent mover = host == null ? null : DrivenEntities.drivingMover(host);
        if (mover == moverTagsListenedTo) {
            return;
        }
        stopListeningForMoverTags();
        moverTagsListenedTo = mover;
        if (mover != null) {
            mover.addGameplayTagListener(moverTagListener);
        }
    }

    private void stopListeningForMoverTags() {
        if (moverTagsListenedTo != null) {
            moverTagsListenedTo.removeGameplayTagListener(moverTagListener);
            moverTagsListenedTo = null;
        }
    }

    /**
     * Runs the entries whose filter the tag is under — an entry on {@code mover} hears
     * {@code mover.is_falling}; an empty one hears every tag. A fresh list per event, as
     * {@link #fireTagChanged}.
     */
    private void fireMoverTag(List<NodeModel> entries, EsMoverTagNodes.MoverTagEvent event) {
        EsScriptRunner active = runner;
        if (active == null || entries.isEmpty() || !isActive()) {
            return;
        }
        List<NodeModel> wanted = null;
        for (NodeModel node : entries) {
            EsMoverTagNodes.MoverTagEntry entry = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsMoverTagNodes.MoverTagEntry found ? found : null;
            if (entry == null) {
                continue;
            }
            String filter = entry.filter();
            GameplayTag wantedTag = filter.isEmpty() ? null : GameplayTag.tryOf(filter);
            if (wantedTag == null ? filter.isEmpty() : event.tag().matches(wantedTag)) {
                if (wanted == null) {
                    wanted = new ArrayList<>(2);
                }
                wanted.add(node);
            }
        }
        if (wanted != null) {
            active.execute(context(0f, event), wanted);
        }
    }

    // ---- a target actor's reticle (doc 41 §17.10) ----

    /**
     * <b>An event of the reticle this script's prefab is</b> — Unreal's reticle Blueprint events
     * ({@link WorldReticle}), run on the entries that answer it.
     */
    public void fireReticle(WorldReticle.ReticleEvent event) {
        // ⚠️ Resolved here rather than read: a reticle's first event (its parameters) comes the moment it is put
        // up, before anything has ticked the tree — and the entries are indexed when the runner is
        EsScriptRunner active = runner();
        List<NodeModel> entries = reticleEntries.get(event.kind());
        if (active == null || entries == null || entries.isEmpty() || !isActive()) {
            return;
        }
        active.execute(context(0f, event), new ArrayList<>(entries));
    }

    private static void putReticle(Map<WorldReticle.EventKind, List<NodeModel>> into, EsScriptGraph graph,
                                   WorldReticle.EventKind kind, Class<?> entry) {
        List<NodeModel> found = graph.entriesOf(entry);
        if (!found.isEmpty()) {
            into.put(kind, found);
        }
    }

    // ---- motion warping: the window's events and the two hooks (doc 34 §3.8) ----

    /**
     * Runs the {@code On Warp Begin/Update/End} entries of {@code kind} whose target-name filter
     * the window's target matches — Unreal's {@code OnWarpBegin/Update/End} on the notify, delivered
     * here by the mover's warping ({@code TreeWarpScripts}). Empty filter hears every window.
     */
    public void fireWarp(EsMotionWarpingNodes.WarpEventKind kind, com.lowdragmc.entitystudio.core.warp.WarpWindow window) {
        EsScriptRunner active = runner;
        if (active == null || onWarp.isEmpty() || !isActive()) {
            return;
        }
        EsMotionWarpingNodes.WarpEvent event = new EsMotionWarpingNodes.WarpEvent(kind, window);
        List<NodeModel> wanted = null;
        for (NodeModel node : onWarp) {
            EsMotionWarpingNodes.WarpEntry entry = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsMotionWarpingNodes.WarpEntry found ? found : null;
            if (entry == null || entry.kind() != kind) {
                continue;
            }
            String filter = entry.filter();
            if (filter.isEmpty() || filter.equals(event.targetName())) {
                if (wanted == null) {
                    wanted = new ArrayList<>(2);
                }
                wanted.add(node);
            }
        }
        if (wanted != null) {
            active.execute(context(0f, event), wanted);
        }
    }

    /**
     * A script root motion window's tick — Unreal's {@code BP_ProcessRootMotion}: runs the
     * {@code On Root Motion} entries of {@code event} with the travel on their pins, and takes back
     * what a {@code Set Root Motion} downstream wrote.
     *
     * @return whether any entry of that event ran — the travel is left as it was when none did, or
     *         when the graph never reached {@code Set Root Motion}
     */
    public boolean processRootMotion(String event, com.lowdragmc.entitystudio.core.warp.WarpContext ctx, float[] delta) {
        EsScriptRunner active = runner;
        if (active == null || onRootMotion.isEmpty() || !isActive() || event == null || event.isEmpty()) {
            return false;
        }
        List<NodeModel> wanted = entriesFor(onRootMotion, event);
        if (wanted == null) {
            return false;
        }
        EsMotionWarpingNodes.RootMotionCall call = new EsMotionWarpingNodes.RootMotionCall(event, ctx, delta);
        active.execute(context(ctx.dt, call), wanted);
        if (call.answered) {
            delta[0] = call.result.x;
            delta[1] = call.result.y;
            delta[2] = call.result.z;
            ctx.yawDeltaDeg = call.resultYawDeg;
        }
        return true;
    }

    /**
     * A script switch-off condition's question — Unreal's {@code BP_Check}: runs the
     * {@code On Warp Condition} entries of {@code event}; it holds when one reached
     * {@code Set Warp Condition} with true.
     */
    public boolean checkWarpCondition(String event, com.lowdragmc.entitystudio.core.warp.ConditionContext ctx) {
        EsScriptRunner active = runner;
        if (active == null || onWarpCondition.isEmpty() || !isActive() || event == null || event.isEmpty()) {
            return false;
        }
        List<NodeModel> wanted = entriesFor(onWarpCondition, event);
        if (wanted == null) {
            return false;
        }
        EsMotionWarpingNodes.ConditionCall call = new EsMotionWarpingNodes.ConditionCall(event, ctx);
        active.execute(context(0f, call), wanted);
        return call.answered && call.holds;
    }

    /** The entries whose event option is {@code event}; null when none. */
    @Nullable
    private static List<NodeModel> entriesFor(List<NodeModel> entries, String event) {
        List<NodeModel> wanted = null;
        for (NodeModel node : entries) {
            EsMotionWarpingNodes.EventEntry entry = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsMotionWarpingNodes.EventEntry found ? found : null;
            if (entry != null && event.equals(entry.event())) {
                if (wanted == null) {
                    wanted = new ArrayList<>(2);
                }
                wanted.add(node);
            }
        }
        return wanted;
    }

    @Override
    public void onMontageStarted(MontageInstance instance) {
        fireMontage(EsMontageNodes.Kind.STARTED, instance.montage(), instance.assetRef(), instance.instanceId(),
                false, "", false, "");
    }

    @Override
    public void onMontageBlendingOut(MontageInstance instance,
                                     boolean interrupted) {
        fireMontage(EsMontageNodes.Kind.BLENDING_OUT, instance.montage(), instance.assetRef(), instance.instanceId(),
                interrupted, "", false, "");
    }

    @Override
    public void onMontageBlendedIn(MontageInstance instance) {
        fireMontage(EsMontageNodes.Kind.BLENDED_IN, instance.montage(), instance.assetRef(), instance.instanceId(),
                false, "", false, "");
    }

    @Override
    public void onMontageEnded(Montage montage, String assetRef, int instanceId,
                               boolean interrupted) {
        fireMontage(EsMontageNodes.Kind.ENDED, montage, assetRef, instanceId, interrupted, "", false, "");
    }

    @Override
    public void onMontageSectionChanged(MontageInstance instance,
                                        String section, boolean looped) {
        fireMontage(EsMontageNodes.Kind.SECTION_CHANGED, instance.montage(), instance.assetRef(),
                instance.instanceId(), false, section, looped, "");
    }

    @Override
    public void onMontageNotifyBegin(int instanceId, String notifyName,
                                     NotifyFire fire) {
        MontageInstance instance = playingInstance(instanceId);
        fireMontage(EsMontageNodes.Kind.NOTIFY_BEGIN, instance == null ? null : instance.montage(),
                instance == null ? "" : instance.assetRef(), instanceId, false, "", false, notifyName);
    }

    @Override
    public void onMontageNotifyEnd(int instanceId, String notifyName,
                                   NotifyFire fire) {
        MontageInstance instance = playingInstance(instanceId);
        fireMontage(EsMontageNodes.Kind.NOTIFY_END, instance == null ? null : instance.montage(),
                instance == null ? "" : instance.assetRef(), instanceId, false, "", false, notifyName);
    }

    /**
     * The instance a notify came from, so an entry can be limited to one montage as well as to one
     * notify name.
     *
     * <p>⚠️ Null would mean the delivery does not know its montage, under which every filter but
     * "any" refuses and the entry does not run — the shape of a damage window that opens and never
     * closes. A review round argued that a window closed <i>by its montage ending</i> lands there,
     * since {@code advance} drops the instance before the queue it filled is drained. It does not:
     * every delivery reachable from a test still finds its instance, including a window left open
     * when the play ended (asserted in {@code aWindowClosedByTheMontageEndingStillReachesItsEntry}).
     * A one-frame retention was written for it and reverted — it could not have helped anyway, since
     * the deliveries that would arrive after removal arrive a frame later still.
     */
    @Nullable
    private MontageInstance playingInstance(int instanceId) {
        MontagePlayer player = montagesListenedTo;
        return player == null ? null : player.instance(instanceId);
    }

    // ---- the Play Montage node's latent pins (doc 24 §12.8): Unreal's PlayMontageCallbackProxy ----

    /**
     * A play a {@code Play Montage} node of this script made, whose events come back to that node.
     *
     * <p>⚠️ Keyed by the <b>player and</b> the instance id, not the id alone: ids are one player's
     * counter, so a play on the character and a play aimed at a weapon can both be instance 1, and
     * the second would have taken over the first's node.
     */
    private record LatentKey(MontagePlayer player, int instanceId) {
    }

    /**
     * A tracked play: the node that made it, and <b>who to run that node through</b>.
     *
     * <p>⚠️⚠️ The host is not always this component. A {@code Play Montage} inside an <b>ability's</b>
     * graph has to come back into that graph and has to stop coming back when the ability ends, and
     * only the activation knows both — so the run's latent host is carried here and the resume goes
     * through it. Without it the callback pins of every montage played by an ability would be wires
     * that never fire, which is the quietest failure this layer has.
     */
    private record LatentPlay(NodeModel node, LatentHost host) {
    }

    private final Map<LatentKey, LatentPlay> latentPlays = new LinkedHashMap<>();
    /**
     * The listener on each player a tracked play landed on — the owner's, a weapon's. One per
     * player, so an event knows which player's instance it names.
     */
    private final Map<MontagePlayer, MontageListener> latentListened = new HashMap<>();

    /**
     * ⚠️ A listener of its own, not the component. The component listens on the <b>owner's</b>
     * player for the On Montage entry nodes, which must hear that object's montages and nothing
     * else; a play aimed at a weapon is tracked on the weapon's player, and had the component
     * itself listened there, the character's entries would have heard the weapon's plays.
     */
    private MontageListener latentListenerOn(MontagePlayer player) {
        return new MontageListener() {
            @Override
            public void onMontageBlendedIn(MontageInstance instance) {
                // ⚠️ Unreal's OnBlendedIn. The event has always been here and there was no pin for
                // it, so "the montage is fully on" was a moment a script could not name — the one an
                // ability waits for before it commits to anything the animation promises.
                resumePlay(player, instance.instanceId(), "onBlendedIn", "", false);
            }

            @Override
            public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                // Unreal's PlayMontageCallbackProxy: OnMontageBlendingOut → OnInterrupted or OnBlendOut
                resumePlay(player, instance.instanceId(), interrupted ? "onInterrupted" : "onBlendOut", "", false);
            }

            @Override
            public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
                // OnMontageEnded → OnCompleted only when it was not interrupted (that pin already fired)
                resumePlay(player, instanceId, interrupted ? null : "onCompleted", "", true);
            }

            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                resumePlay(player, instanceId, "onNotifyBegin", notifyName, false);
            }

            @Override
            public void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
                resumePlay(player, instanceId, "onNotifyEnd", notifyName, false);
            }
        };
    }

    /**
     * Remembers a play a {@code Play Montage} node of this script just made, so the montage's
     * later events come back to that node's latent pins, and listens on the player the play landed
     * on — the owner's or another object's alike.
     */
    public void trackPlay(MontagePlayer player, int instanceId, NodeModel node) {
        trackPlay(player, instanceId, node, this);
    }

    /**
     * The same, for a run whose graph is not this component's — an ability's.
     *
     * <p>⚠️ The tracking stays here even then, because the <b>listener</b> belongs to whoever is
     * watching the player and one per component is the arrangement that already works. What the
     * host decides is only where the event is delivered.
     */
    public void trackPlay(MontagePlayer player, int instanceId, NodeModel node, LatentHost host) {
        latentPlays.put(new LatentKey(player, instanceId), new LatentPlay(node, host == null ? this : host));
        latentListened.computeIfAbsent(player, p -> {
            MontageListener listener = latentListenerOn(p);
            p.addListener(listener);
            return listener;
        });
    }

    /**
     * Runs the {@code Play Montage} node that made the play again, with the event as the run's
     * extra, so it fires the matching pin ({@link EsMontageNodes.MontageCallback}). {@code pin}
     * null means the event ends the tracking without firing anything.
     */
    private void resumePlay(MontagePlayer player, int instanceId, @Nullable String pin, String notifyName,
                            boolean over) {
        LatentKey key = new LatentKey(player, instanceId);
        LatentPlay play = latentPlays.get(key);
        if (play == null) {
            return;
        }
        if (over) {
            // before the run, not after: the run's end asks whether anything is still pending to
            // decide whether to keep what the entries published, and this play no longer is
            latentPlays.remove(key);
        }
        if (pin != null && isActive()) {
            // ⚠️ Through the play's host, which is this component for a script and the activation
            // for an ability — see LatentPlay. The host decides whether it still wants the event.
            play.host().resume(play.node(),
                    new EsMontageNodes.MontageCallback(play.node(), pin, instanceId, notifyName));
        }
        if (over) {
            forgetIdleLatentPlayers();
        }
    }

    /** Drops the listener on a player none of the tracked plays is on any more. */
    private void forgetIdleLatentPlayers() {
        Iterator<Map.Entry<MontagePlayer, MontageListener>> it = latentListened.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<MontagePlayer, MontageListener> listened = it.next();
            boolean inUse = false;
            for (LatentKey key : latentPlays.keySet()) {
                inUse |= key.player() == listened.getKey();
            }
            if (!inUse) {
                listened.getKey().removeListener(listened.getValue());
                it.remove();
            }
        }
    }

    private void forgetLatentPlays() {
        latentPlays.clear();
        latentListened.forEach(MontagePlayer::removeListener);
        latentListened.clear();
    }

    // ---- the latent nodes' host (doc 24 §14): Delay and the timer nodes wait on the tree's timers ----

    /** The timer each latent node has pending, by node — what tells a re-trigger apart. */
    private final Map<UUID, ESTimers.Handle> latentTimers = new HashMap<>();

    @Override
    public Object timerOwner() {
        return this;
    }

    /**
     * Back into the graph at {@code node} with {@code extra} — the road the montage callbacks
     * take too. Nothing when the component has stopped running scripts: a timer that fires after
     * the graph was retired was cleared with it, and one that fires on a disabled component is
     * dropped rather than run on a graph that was told it stopped.
     */
    @Override
    public void resume(NodeModel node, Object extra) {
        EsScriptRunner active = runner;
        if (active != null && isActive() && runsHere()) {
            active.execute(context(0f, extra), List.of(node));
        }
    }

    @Override
    @Nullable
    public ESTimers.Handle latentHandle(UUID node) {
        return latentTimers.get(node);
    }

    @Override
    public void rememberLatent(UUID node, ESTimers.Handle handle) {
        if (handle == null || !handle.isSet()) {
            latentTimers.remove(node);
        } else {
            latentTimers.put(node, handle);
        }
    }

    /**
     * Runs the script's {@code Custom Event} entries named {@code name} with {@code args} by
     * parameter name — Unreal's custom event called from Java, from {@code Call Custom Event}, or
     * from a timer set by event. A parameter not in {@code args} reads its type's default. Queued
     * when a run is under way, dropped while the component is switched off.
     *
     * @return whether the script declares such an event, whatever became of the run
     */
    @Override
    public boolean callEvent(String name, @Nullable Map<String, Object> args) {
        List<NodeModel> entries = customEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        EsScriptRunner active = runner;
        if (active != null && isActive() && runsHere()) {
            active.execute(context(0f, new EsLatentNodes.EventCall(name, args == null ? Map.of() : args)), entries);
        }
        return true;
    }

    /**
     * {@link #callEvent(String, Map)} with the values in the order the event declares its
     * parameters — {@code callEvent("hit", 3f, attacker)}; none for an event without any.
     */
    public boolean callEvent(String name, Object... values) {
        return callEvent(name, EventParams.byPosition(customEventParams(name), values));
    }

    /** The names of the script's {@code Custom Event} entries — what a caller may ask for. */
    public Set<String> customEventNames() {
        return Collections.unmodifiableSet(customEvents.keySet());
    }

    /**
     * The parameters the script's {@code Custom Event} {@code name} declares, in pin order —
     * what {@link #callEvent(String, Object...)} matches values to. Empty for an event the script
     * does not declare, or declares without parameters.
     */
    public List<EventParams.Param> customEventParams(String name) {
        List<NodeModel> entries = customEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        return entries.get(0) instanceof ICustomNodeModel custom
                && custom.getNode() instanceof EsLatentNodes.CustomEventEntry event ? event.params() : List.of();
    }

    /** The graph is going: whatever its latent nodes were waiting for is off. */
    private void forgetLatentTimers() {
        ESTimers timers = timers();
        if (timers != null) {
            for (ESTimers.Handle handle : latentTimers.values()) {
                timers.clear(handle);
            }
        }
        latentTimers.clear();
    }

    /**
     * Runs the entries of that kind whose filter accepts the subject — the montage's name, or the
     * notify's for the two notify kinds. A fresh list per event rather than {@link #live}: a
     * {@code Play Montage} inside a run fires {@code started} at once, from inside that run.
     */
    private void fireMontage(EsMontageNodes.Kind kind, @Nullable Montage montage, String assetRef, int instanceId,
                             boolean interrupted, String section, boolean looped, String notify) {
        List<NodeModel> entries = montageEntries.get(kind);
        EsScriptRunner active = runner;
        if (entries == null || entries.isEmpty() || active == null) {
            return;
        }
        boolean isNotify = kind == EsMontageNodes.Kind.NOTIFY_BEGIN || kind == EsMontageNodes.Kind.NOTIFY_END;
        List<NodeModel> wanted = null;
        for (NodeModel node : entries) {
            EsMontageNodes.MontageEntry entry = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsMontageNodes.MontageEntry found ? found : null;
            if (entry == null) {
                continue;
            }
            // A notify entry's own filter is the notify's NAME — the one thing it is limited to that
            // is not a montage — and its montage option narrows that to one montage or one tag. Every
            // other kind has only the montage filter.
            boolean matches = isNotify
                    ? (entry.filter().isEmpty() || entry.filter().equals(notify))
                            && MontageFilter.accepts(entry.montageFilter(), montage, assetRef)
                    : MontageFilter.accepts(entry.filter(), montage, assetRef);
            if (matches) {
                // allocated only for an event something is actually listening for
                if (wanted == null) {
                    wanted = new ArrayList<>(2);
                }
                wanted.add(node);
            }
        }
        if (wanted != null) {
            active.execute(context(0f, new EsMontageNodes.MontageEvent(kind,
                    montage == null ? "" : montage.name(), assetRef, instanceId, interrupted,
                    section, looped, notify)), wanted);
        }
    }

    // ---- the body's events (doc 41 §6.6): an entry node IS a subscription ----

    /**
     * <b>Subscribes the event entries to the entity this tree rides</b> — its {@link
     * com.lowdragmc.entitystudio.runtime.collision.Body} delegates, which every tree it wears and a
     * plain Minecraft mob have alike. Only the entries the script has; re-done when the script or the
     * entity changes, and dropped when the component switches off.
     *
     * <p>⚠️ On the <b>entity</b>, not the tree, so a hit dealt by a window on the character's other
     * mount, or damage arriving while this script sits on a weapon prefab, is heard the same way —
     * Unreal's actor events are the actor's, whichever component it was.
     */
    private void listenForBody() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        net.minecraft.world.entity.Entity host = tree == null ? null : tree.host();
        boolean wants = !onHit.isEmpty() || !onTakeHit.isEmpty() || !onOverlapBegin.isEmpty()
                || !onOverlapEnd.isEmpty() || !onActorOverlapBegin.isEmpty() || !onActorOverlapEnd.isEmpty()
                || !onDamaged.isEmpty() || !onDamageIncoming.isEmpty() || !onPointDamage.isEmpty()
                || !onRadialDamage.isEmpty() || !onInstigatedAnyDamage.isEmpty();
        net.minecraft.world.entity.Entity target = wants ? host : null;
        if (target == bodyListenedTo && bodyListenEpoch == runnerEpoch) {
            return;
        }
        stopListeningForBody();
        bodyListenEpoch = runnerEpoch;
        if (target == null) {
            return;
        }
        bodyListenedTo = target;
        // ⚠️ Each handler reads its entries only after the runner has resolved: a save that lands
        // between two events rebuilds the runner inside the first one's runner(), and a list read
        // before that is the old graph's nodes run on the new runner
        var body = com.lowdragmc.entitystudio.runtime.collision.Body.of(target);
        if (!onHit.isEmpty()) {
            bodySubscriptions.add(body.onHit(hit -> runHitEntries(() -> onHit, hit)));
        }
        if (!onTakeHit.isEmpty()) {
            bodySubscriptions.add(body.onTakeHit(hit -> runHitEntries(() -> onTakeHit, hit)));
        }
        if (!onOverlapBegin.isEmpty()) {
            bodySubscriptions.add(body.onComponentBeginOverlap(overlap -> runOverlapEntries(() -> onOverlapBegin, overlap)));
        }
        if (!onOverlapEnd.isEmpty()) {
            bodySubscriptions.add(body.onComponentEndOverlap(overlap -> {
                if (!forgiveOwed(overlap)) {
                    runOverlapEntries(() -> onOverlapEnd, overlap);
                }
            }));
        }
        if (!onActorOverlapBegin.isEmpty()) {
            bodySubscriptions.add(body.onBeginOverlap(overlap -> runEntries(() -> onActorOverlapBegin, overlap)));
        }
        if (!onActorOverlapEnd.isEmpty()) {
            bodySubscriptions.add(body.onEndOverlap(overlap -> {
                if (!forgiveOwed(overlap)) {
                    runEntries(() -> onActorOverlapEnd, overlap);
                }
            }));
        }
        if (!onDamageIncoming.isEmpty()) {
            bodySubscriptions.add(body.onDamageIncoming(incoming -> runEntries(() -> onDamageIncoming, incoming)));
        }
        if (!onPointDamage.isEmpty()) {
            bodySubscriptions.add(body.onPointDamage(info -> runEntries(() -> onPointDamage, info)));
        }
        if (!onRadialDamage.isEmpty()) {
            bodySubscriptions.add(body.onRadialDamage(info -> runEntries(() -> onRadialDamage, info)));
        }
        if (!onDamaged.isEmpty()) {
            bodySubscriptions.add(body.onAnyDamage(info -> runEntries(() -> onDamaged, info)));
        }
        if (!onInstigatedAnyDamage.isEmpty()) {
            bodySubscriptions.add(body.onInstigatedAnyDamage(info -> runEntries(() -> onInstigatedAnyDamage, info)));
        }
        owedBegins = openOverlaps(target);
    }

    private void stopListeningForBody() {
        for (var subscription : bodySubscriptions) {
            subscription.close();
        }
        bodySubscriptions.clear();
        bodyListenedTo = null;
        bodyListenEpoch = -1;
        owedBegins = List.of();
    }

    /**
     * <b>What was already overlapping when the entries subscribed</b> — Unreal's
     * {@code UpdateInitialOverlaps}, which tells a freshly spawned actor what it is already touching
     * once its {@code BeginPlay} has run ({@code Actor.cpp:4801}). Without it a script that starts
     * inside a trigger — its entity spawned there, or the script saved over while it stood in one —
     * hears the end of something it never heard begin.
     */
    private List<com.lowdragmc.entitystudio.runtime.collision.Overlap> openOverlaps(
            net.minecraft.world.entity.Entity host) {
        List<com.lowdragmc.entitystudio.runtime.collision.Overlap> open = new ArrayList<>(0);
        if (!onActorOverlapBegin.isEmpty()) {
            for (var other : com.lowdragmc.entitystudio.runtime.collision.Body.of(host).overlappingEntities()) {
                open.add(new com.lowdragmc.entitystudio.runtime.collision.Overlap(null, host, other, null));
            }
        }
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (!onOverlapBegin.isEmpty() && tree != null) {
            for (var volume : tree.root().getComponentsInChildren(
                    com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.class, new ArrayList<>(2))) {
                open.addAll(volume.openOverlaps());
            }
        }
        return open.isEmpty() ? List.of() : open;
    }

    /**
     * Whether {@code ended} is a Begin still owed — then it is struck off and its End is not told
     * either: the entries never heard it begin (Begin Play switched the trigger off, say), and an End
     * of nothing takes a count below zero. Unreal has no such case: nothing overlaps before BeginPlay.
     */
    private boolean forgiveOwed(com.lowdragmc.entitystudio.runtime.collision.Overlap ended) {
        int owed = owedBegins.indexOf(ended);
        if (owed < 0) {
            return false;
        }
        var left = new ArrayList<>(owedBegins);
        left.remove(owed);
        owedBegins = left.isEmpty() ? List.of() : left;
        return true;
    }

    /** Tells the entries what was already open when they subscribed — after Begin Play, and only what still is. */
    private void tellOwedBegins() {
        if (owedBegins.isEmpty()) {
            return;
        }
        var owed = owedBegins;
        owedBegins = List.of();
        for (var overlap : owed) {
            if (overlap.entityLevel()) {
                if (com.lowdragmc.entitystudio.runtime.collision.Body.of(overlap.self()).isOverlapping(overlap.other())) {
                    runEntries(() -> onActorOverlapBegin, overlap);
                }
            } else if (overlap.volume() != null && overlap.volume().holds(overlap)) {
                runOverlapEntries(() -> onOverlapBegin, overlap);
            }
        }
    }

    /**
     * <b>An attack of this entity's hit something</b> (doc 32 §3.4), or somebody's attack hit it: the
     * entries whose window filter accepts it run, with the {@link com.lowdragmc.entitystudio.runtime.combat.Hit}
     * as what their nodes reach.
     *
     * <p>Called on <b>both sides</b> — the window sweeps on each of them — so the hit's own
     * {@code authority} pin is what a graph gates damage on. A switched-off script hears nothing,
     * the same gate the tick and the montage events have.
     */
    private void runHitEntries(java.util.function.Supplier<List<NodeModel>> which,
                               com.lowdragmc.entitystudio.runtime.combat.Hit hit) {
        EsScriptRunner active = runner();
        List<NodeModel> entries = which.get();
        if (active == null || entries.isEmpty() || !isActive()) {
            return;
        }
        // a fresh list per hit rather than `live`: a graph answering a hit may fire something that
        // produces another hit (a riposte, a chain), from inside this run
        List<NodeModel> wanted = new ArrayList<>(entries.size());
        for (NodeModel node : entries) {
            String filter = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsCombatNodes.HitEntry entry ? entry.filter() : "";
            if (filter.isEmpty() || filter.equals(hit.window())) {
                wanted.add(node);
            }
        }
        if (!wanted.isEmpty()) {
            active.execute(context(0f, hit), wanted);
        }
    }

    /**
     * <b>The mover on this tree was stopped by something</b>: the {@code On Movement Impact}
     * entries run, with the impact as what their pins read.
     *
     * <p>Raised by whichever machine simulated the tick and never during a correction's replay —
     * {@code MovementComponent.announceImpact} says why. So unlike {@code On Hit}, a graph here
     * does <b>not</b> have to gate on authority to avoid double-counting; it has to gate only if
     * what it does is the server's to do.
     */
    @Override
    public void onMovementImpact(
            com.lowdragmc.entitystudio.runtime.movement.MovementImpact impact) {
        EsScriptRunner active = runner();
        if (active == null || onImpact.isEmpty() || !isActive()) {
            return;
        }
        active.execute(context(0f, impact), onImpact);
    }

    /**
     * <b>One of this tree's volumes started or stopped overlapping something</b>: the entries whose
     * volume filter names it run. The entity's volume-level delegate hears every volume it carries,
     * so the ones on its other mounts are left to those mounts' scripts — "every volume on this
     * body" is this tree's, as it always was.
     *
     * <p>⚠️ Both sides, like hits: colliders are placed on the client too.
     */
    private void runOverlapEntries(java.util.function.Supplier<List<NodeModel>> which,
                                   com.lowdragmc.entitystudio.runtime.collision.Overlap overlap) {
        var volume = overlap.volume();
        // the volume's tree, not its object's: an attack window's Shape is on this tree and has no object
        if (volume == null || owner == null || volume.tree() != owner.tree()) {
            return;
        }
        EsScriptRunner active = runner();
        List<NodeModel> entries = which.get();
        if (active == null || entries.isEmpty() || !isActive()) {
            return;
        }
        String name = EsCollisionNodes.volumeName(volume);
        // a fresh list per event, for the reason hits state: a graph answering one may produce
        // another from inside this run
        List<NodeModel> wanted = new ArrayList<>(entries.size());
        for (NodeModel node : entries) {
            String filter = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsCollisionNodes.OverlapEntry entry ? entry.filter() : "";
            if (filter.isEmpty() || filter.equals(name)) {
                wanted.add(node);
            }
        }
        if (!wanted.isEmpty()) {
            active.execute(context(0f, overlap), wanted);
        }
    }

    /** Runs a set of entries with {@code extra} as the run's payload. */
    private void runEntries(java.util.function.Supplier<List<NodeModel>> which, Object extra) {
        EsScriptRunner active = runner();
        List<NodeModel> entries = which.get();
        if (active == null || entries.isEmpty() || !isActive()) {
            return;
        }
        // a copy per event, for the reason hits state: answering one may produce another
        active.execute(context(0f, extra), new ArrayList<>(entries));
    }

    /** Only from {@link #updateTick}, which has already asked {@link #runsHere}. */
    private void beginIfDue() {
        if (begun) {
            return;
        }
        EsScriptRunner active = runner();
        if (active == null) {
            return;   // no script, or none this side can read yet: begin when it arrives
        }
        begun = true;
        if (!beginPlay.isEmpty()) {
            active.execute(context(0f, null), beginPlay);
        }
    }

    /**
     * Whether this copy runs lifecycle and tick entries: a tree on an entity, not a document.
     * Every copy of an entity runs them — the server's, the driver's and every watcher's — as an
     * actor blueprint does on every machine that has the actor.
     */
    private boolean runsHere() {
        PrefabInstance tree = owner == null ? null : owner.tree();
        return tree != null && !tree.isEditor() && tree.host() != null;
    }

    // ---- input, driven by PlayerInputComponent ----

    /**
     * Runs every {@code Input Action} entry whose action did something this frame, with
     * {@code host} as what the nodes reach. Returns whether anything ran, so the caller knows
     * whether a control rotation could have been asked for.
     */
    public boolean runInput(ScriptInputHost host, float deltaSeconds) {
        EsScriptRunner active = runner();
        // a switched-off script hears nothing: the input component fans out to every script on the
        // tree, so the gate is here, beside the one on the tick and on the montage events
        if (active == null || input.isEmpty() || !isActive()) {
            return false;
        }
        live.clear();
        ActionSource actions = ActionSource.Holder.get();
        for (int i = 0; i < input.size(); i++) {
            InputEntry entry = input.get(i);
            if (actions.state(entry.actionId()).event() != TriggerEvent.NONE) {
                live.add(entry.node());
            }
        }
        if (live.isEmpty()) {
            return false;
        }
        active.execute(context(deltaSeconds, host), live);
        return true;
    }

    /** Whether the script has any {@code Input Action} entry — what makes a body steerable. */
    public boolean hasInputEntries() {
        // a switched-off script does not claim the body either: the input component asks this to
        // decide whether to author a request at all, and "deaf but steering" would be a stop
        return isActive() && runner() != null && !input.isEmpty();
    }

    private ScriptContext context(float deltaSeconds, @Nullable Object extra) {
        return ScriptContext.of(owner, this, deltaSeconds, extra);
    }

    // ---- remote calls (doc 24 §6.2): the table is the graph's entry nodes ----

    /**
     * The graph's rpc entries as this component's calls. Passive: it answers what the last resolve
     * indexed and does not resolve, because the entity runtime asks this while rebuilding its slot
     * tables, and resolving there would rebuild them from inside the rebuild.
     */
    @Override
    public ESRpcSchema<ESComponent> rpcSchema() {
        return rpcSchema;
    }

    /**
     * What the three Call RPC nodes do: the named call, checked against the kind the node promised,
     * with the values its entry declared, in order.
     *
     * @return whether the call ran or was sent — false when absorbed, dropped, or of another kind
     */
    public boolean callRpc(String name, RpcKind kind, Object... args) {
        ESRpcSchema.Definition<ESComponent> definition = rpcSchema.byName(name);
        if (definition == null || definition.kind() != kind) {
            // said once per script and name: a Call Server RPC wired to a Multicast entry runs
            // on the wrong side silently otherwise, which is the failure the kind exists to prevent
            ESRpc.warnOnce("rpc-call-kind:" + script.ref() + ":" + name, definition == null
                    ? "script {} calls rpc '{}' which it does not declare"
                    : "script {} calls rpc '{}' as {} but it is declared {}", script.ref(), name, kind,
                    definition == null ? null : definition.kind());
            return false;
        }
        return ESRpc.call(this, rpcSchema.indexOf(name), args);
    }

    /** Runs one rpc entry with the decoded call — what every definition in {@link #rpcSchema} does. */
    private void runRpc(NodeModel entry, RpcKind kind, Object[] args, RpcInvocation invocation) {
        EsScriptRunner active = runner;
        if (active == null || !isActive()) {
            return;   // a switched-off script's entries are as silent as the rest of it
        }
        Entity sender = invocation.sender() instanceof Entity e ? e : null;
        active.execute(context(0f, new RpcContext(kind, args == null ? new Object[0] : args, sender,
                invocation.local())), List.of(entry));
    }

    private ESRpcSchema<ESComponent> buildRpcSchema(EsScriptGraph graph) {
        List<NodeModel> entries = new ArrayList<>();
        for (Class<?> type : List.of(EsScriptNodes.ServerRpc.class, EsScriptNodes.ClientRpc.class,
                EsScriptNodes.MulticastRpc.class)) {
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
                continue;   // an entry without a name cannot be called; not an error, just unfinished
            }
            if (name.equals(last)) {
                ESRpc.warnOnce("rpc-dup:" + script.ref() + ":" + name,
                        "script {} declares rpc '{}' twice; only the first is reachable", script.ref(), name);
                continue;
            }
            last = name;
            ESRpcSchema.RpcHandler<ESComponent> handler = (component, args, invocation) ->
                    ((ScriptComponent) component).runRpc(node, kind, args, invocation);
            // What the entry declares, and nothing at all for one that declares none. Both ends read
            // the declaration out of the same asset, so the digest agrees without anything about it
            // travelling.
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
                ? entry.rpcName() : "";
    }

    @Nullable
    private static RpcKind kindOf(NodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof EsScriptNodes.RpcEntry entry
                ? entry.rpcKind() : null;
    }

    // ---- the runner ----

    /** The runner, resolved or re-resolved. Null when there is no script this side can read. */
    @Nullable
    public EsScriptRunner runner() {
        String ref = script.ref();
        if (ref.isEmpty()) {
            if (runner != null) {
                drop();
            }
            return null;
        }
        if (owner == null || owner.tree() == null) {
            return runner;   // not on a tree yet: whatever was last resolved, or nothing
        }
        CompoundTag tag = assets().get(ESAssetKinds.SCRIPT, ref);
        // Identity, not equality: the library hands out a new tag when an asset is saved over, which
        // is how a component notices an edit without diffing anything. Same trick
        // AnimationBlueprintComponent uses on the blueprint's IR.
        if (!ref.equals(resolvedScript) || tag != resolvedTag) {
            retireRunner();
            resolvedScript = ref;
            resolvedTag = tag;
            runner = EsScriptRunner.of(tag);
            runnerEpoch++;
            index(runner);
            if (runner != null) {
                // the chains a Delay or a montage pin will resume read their entry's outputs
                runner.retainExecOutputsWhile(() -> !latentTimers.isEmpty() || !latentPlays.isEmpty());
                applyOverrides(runner);
                if (!pendingVariables.isEmpty()) {
                    Map<String, Object> pending = new LinkedHashMap<>(pendingVariables);
                    pendingVariables.clear();
                    pending.forEach(this::setVariable);
                }
            }
        }
        return runner;
    }

    private void drop() {
        retireRunner();
        runner = null;
        resolvedScript = "";
        resolvedTag = null;
        runnerEpoch++;
        index(null);
    }

    private void index(@Nullable EsScriptRunner runner) {
        int hadRpcs = rpcSchema.digest();
        if (runner == null) {
            beginPlay = List.of();
            endPlay = List.of();
            tick = List.of();
            input = List.of();
            montageEntries = Map.of();
            listenEpoch = -1;
            customEvents = Map.of();
            onHit = List.of();
            onTakeHit = List.of();
            onImpact = List.of();
            onOverlapBegin = List.of();
            onOverlapEnd = List.of();
            onActorOverlapBegin = List.of();
            onActorOverlapEnd = List.of();
            onDamaged = List.of();
            onDamageIncoming = List.of();
            onPointDamage = List.of();
            onRadialDamage = List.of();
            onInstigatedAnyDamage = List.of();
            onTagChanged = List.of();
            tagListenEpoch = -1;
            onMoverTagAdded = List.of();
            onMoverTagRemoved = List.of();
            moverTagResolved = false;
            onWarp = List.of();
            onRootMotion = List.of();
            onWarpCondition = List.of();
            reticleEntries = Map.of();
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
        Map<String, List<NodeModel>> events = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomEvent event
                    && !event.eventName().isEmpty()) {
                events.computeIfAbsent(event.eventName(), k -> new ArrayList<>()).add(node);
            }
        }
        customEvents = events.isEmpty() ? Map.of() : events;
        onHit = graph.entriesOf(EsCombatNodes.OnHit.class);
        onTakeHit = graph.entriesOf(EsCombatNodes.OnTakeHit.class);
        onImpact = graph.entriesOf(EsMovementNodes.OnMovementImpact.class);
        onOverlapBegin = graph.entriesOf(EsCollisionNodes.OnOverlapBegin.class);
        onOverlapEnd = graph.entriesOf(EsCollisionNodes.OnOverlapEnd.class);
        onActorOverlapBegin = graph.entriesOf(EsCollisionNodes.OnActorBeginOverlap.class);
        onActorOverlapEnd = graph.entriesOf(EsCollisionNodes.OnActorEndOverlap.class);
        onDamaged = graph.entriesOf(EsCombatNodes.OnDamaged.class);
        onDamageIncoming = graph.entriesOf(EsCombatNodes.OnDamageIncoming.class);
        onPointDamage = graph.entriesOf(EsCombatNodes.OnPointDamage.class);
        onRadialDamage = graph.entriesOf(EsCombatNodes.OnRadialDamage.class);
        onInstigatedAnyDamage = graph.entriesOf(EsCombatNodes.OnInstigatedAnyDamage.class);
        onTagChanged = graph.entriesOf(EsTagNodes.OnTagChanged.class);
        // same memo, same reason as listenEpoch below: re-indexing is not a shape change
        tagListenEpoch = -1;
        onMoverTagAdded = graph.entriesOf(EsMoverTagNodes.OnMoverTagAdded.class);
        onMoverTagRemoved = graph.entriesOf(EsMoverTagNodes.OnMoverTagRemoved.class);
        moverTagResolved = false;
        List<NodeModel> warp = new ArrayList<>(graph.entriesOf(EsMotionWarpingNodes.OnWarpBegin.class));
        warp.addAll(graph.entriesOf(EsMotionWarpingNodes.OnWarpUpdate.class));
        warp.addAll(graph.entriesOf(EsMotionWarpingNodes.OnWarpEnd.class));
        onWarp = warp.isEmpty() ? List.of() : warp;
        onRootMotion = graph.entriesOf(EsMotionWarpingNodes.OnRootMotion.class);
        onWarpCondition = graph.entriesOf(EsMotionWarpingNodes.OnWarpCondition.class);
        Map<WorldReticle.EventKind, List<NodeModel>> reticle = new EnumMap<>(WorldReticle.EventKind.class);
        putReticle(reticle, graph, WorldReticle.EventKind.VALID_TARGET_CHANGED, EsReticleNodes.OnValidTargetChanged.class);
        putReticle(reticle, graph, WorldReticle.EventKind.TARGETING_AN_ACTOR, EsReticleNodes.OnTargetingAnActor.class);
        putReticle(reticle, graph, WorldReticle.EventKind.PARAMETERS_INITIALIZED, EsReticleNodes.OnParametersInitialized.class);
        putReticle(reticle, graph, WorldReticle.EventKind.MATERIAL_PARAM_FLOAT, EsReticleNodes.OnMaterialParamFloat.class);
        putReticle(reticle, graph, WorldReticle.EventKind.MATERIAL_PARAM_VECTOR, EsReticleNodes.OnMaterialParamVector.class);
        reticleEntries = reticle.isEmpty() ? Map.of() : reticle;
        Map<EsMontageNodes.Kind, List<NodeModel>> montage = new EnumMap<>(EsMontageNodes.Kind.class);
        putEntries(montage, graph, EsMontageNodes.Kind.STARTED, EsMontageNodes.OnMontageStarted.class);
        putEntries(montage, graph, EsMontageNodes.Kind.BLENDING_OUT, EsMontageNodes.OnMontageBlendingOut.class);
        putEntries(montage, graph, EsMontageNodes.Kind.BLENDED_IN, EsMontageNodes.OnMontageBlendedIn.class);
        putEntries(montage, graph, EsMontageNodes.Kind.ENDED, EsMontageNodes.OnMontageEnded.class);
        putEntries(montage, graph, EsMontageNodes.Kind.SECTION_CHANGED, EsMontageNodes.OnMontageSectionChanged.class);
        putEntries(montage, graph, EsMontageNodes.Kind.NOTIFY_BEGIN, EsMontageNodes.OnMontageNotifyBegin.class);
        putEntries(montage, graph, EsMontageNodes.Kind.NOTIFY_END, EsMontageNodes.OnMontageNotifyEnd.class);
        montageEntries = montage.isEmpty() ? Map.of() : montage;
        // ⚠️ The subscription is memoised on the tree's shape, and re-indexing is not a shape change
        // — the script asset was saved over, or the component was pointed at another one. Without
        // this a script whose last montage entry has just been deleted stays registered on the
        // player for good, which is the leak the compare below exists to avoid.
        listenEpoch = -1;
        // An entry naming no action is kept out: it would be asked about the empty id every frame,
        // and a silent action never fires. An author who has dropped the node in and not yet picked
        // an action has exactly that node.
        List<InputEntry> found = new ArrayList<>();
        for (NodeModel node : graph.entriesOf(EsInputNodes.InputActionEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsInputNodes.InputActionEvent event
                    && !event.actionId().isEmpty()) {
                found.add(new InputEntry(node, event.actionId()));
            }
        }
        input = List.copyOf(found);
    }

    /** Only kinds with an entry go in, so an empty map means "nothing to listen for". */
    private static void putEntries(Map<EsMontageNodes.Kind, List<NodeModel>> into, EsScriptGraph graph,
                                   EsMontageNodes.Kind kind,
                                   Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> type) {
        List<NodeModel> found = graph.entriesOf(type);
        if (!found.isEmpty()) {
            into.put(kind, found);
        }
    }

    /**
     * The entity runtime numbers rpc slots from what components declare; a table that appeared or
     * changed when the asset resolved is a change the tree's structure epoch has to carry, or the
     * slot the other end is talking about is not the one this side has.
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
