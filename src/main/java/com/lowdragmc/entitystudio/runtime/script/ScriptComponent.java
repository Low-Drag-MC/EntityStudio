package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcInvocation;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import net.minecraft.world.entity.Entity;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.Tag;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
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
        implements com.lowdragmc.entitystudio.core.montage.MontageListener {

    public static final String TYPE = "script";

    /**
     * The graph. Empty means the component does nothing, which is what a freshly added one does
     * until somebody assigns a script.
     */
    @Configurable(name = "es.script.asset", tips = "es.script.asset.tips")
    @ESAssetRef(InspectorFields.AssetKind.SCRIPT)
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

    private List<NodeModel> beginPlay = List.of();
    private List<NodeModel> endPlay = List.of();
    private List<NodeModel> tick = List.of();
    private List<InputEntry> input = List.of();
    /** The montage entries by the event they wait on; empty until a script with any resolves. */
    private java.util.Map<EsMontageNodes.Kind, List<NodeModel>> montageEntries = java.util.Map.of();
    /** The player this component listens to, once it found one on its tree. */
    @Nullable
    private com.lowdragmc.entitystudio.core.montage.MontagePlayer montagesListenedTo;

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
     * <p>Needs the script resolvable, for the variable's declared type; a name the script does
     * not declare as exposed is refused and said so once.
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
        if (isObjectReference(declaration)) {
            // an Object variable: kept as a reference to an object of this tree (by uuid, so it
            // survives saving and instantiation), handed to the script resolved. No declared
            // default to fall back to — an unset reference reads null (doc 14 §7.4.3)
            ESObjectRef ref = value instanceof ESObjectRef given ? given
                    : new ESObjectRef(value instanceof ESObject object ? object : null);
            if (!ref.isSet()) {
                variableOverrides.remove(name);
                active.setVariable(name, null);
                return;
            }
            CompoundTag tag = new CompoundTag();
            tag.put(REFERENCE_KEY, ref.serialize());
            variableOverrides.put(name, tag);
            active.setVariable(name, ref.resolve(root()));
            return;
        }
        if (value == null) {
            variableOverrides.remove(name);
            active.clearVariable(name);   // absent, so the graph reads the declaration's default
            return;
        }
        TypeConstant constant = new TypeConstant();
        constant.init(declaration.getDataTypeHandle());
        constant.setValue(coerced(declaration.getDataType(), value));
        variableOverrides.put(name, TypeConstant.serializeConstant(constant, ESRegistries.lookup()));
        active.setVariable(name, constant.getValue());
    }

    /**
     * A number in the declared numeric type. A row hands over whatever it parsed, a Java caller
     * whatever it had; LDLib2's constant would refuse to encode an {@code Integer} under a
     * {@code float} declaration and the override would save without its value.
     */
    private static Object coerced(Type declared, Object value) {
        if (!(value instanceof Number number)) {
            return value;
        }
        if (declared == float.class || declared == Float.class) {
            return number.floatValue();
        }
        if (declared == int.class || declared == Integer.class) {
            return number.intValue();
        }
        if (declared == double.class || declared == Double.class) {
            return number.doubleValue();
        }
        if (declared == long.class || declared == Long.class) {
            return number.longValue();
        }
        return value;
    }

    /**
     * This instance's value of an exposed variable, or null when it has none of its own. An Object
     * variable's is the {@link ESObjectRef}, not the object: what the component saves and what the
     * Hierarchy row shows; {@code resolve} it against the tree's root for the object itself.
     */
    @Nullable
    public Object variableOverride(String name) {
        CompoundTag tag = variableOverrides.get(name);
        if (tag == null) {
            return null;
        }
        if (tag.contains(REFERENCE_KEY)) {
            return ESObjectRef.deserialize(tag.getString(REFERENCE_KEY));
        }
        Constant constant = TypeConstant.deserializeConstant(tag, ESRegistries.lookup());
        return constant == null ? null : constant.getValue();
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
     * {@link #setVariable} it is not saved with the component. An Object variable takes an object
     * or a reference into the tree. False, and a warning, for a name the script does not expose.
     */
    public boolean writeVariable(String name, @Nullable Object value) {
        EsScriptRunner active = runner();
        VariableDeclarationModelBase declaration = active == null ? null : exposedVariable(active, name);
        if (declaration == null) {
            ESRpc.warnOnce("script-variable-write:" + script.ref() + ":" + name,
                    "script {} exposes no variable '{}' — the write was dropped", script.ref(), name);
            return false;
        }
        if (isObjectReference(declaration)) {
            ESObject object = value instanceof ESObjectRef ref ? ref.resolve(root())
                    : value instanceof ESObject given ? given : null;
            active.setVariable(name, object);
            return true;
        }
        active.setVariable(name, value == null ? null : coerced(declaration.getDataType(), value));
        return true;
    }

    /**
     * The saved values into a runner's store, from the declarations' defaults up: every exposed
     * variable is cleared first, so a value no longer overridden reads its default again after an
     * undo or a reload rather than what the store held before.
     *
     * <p>Only what the script <b>still</b> exposes, and only under the type it declares now.
     * Overrides outlive scripts: the variable may have been made private since, its type changed,
     * or the whole entry left over from another script this component pointed at. Each such entry
     * is dropped from the map (and so from the next save) rather than pushed into a store that
     * would read it as null.
     */
    private void applyOverrides(EsScriptRunner runner) {
        List<VariableDeclarationModelBase> exposed = exposedVariables(runner);
        for (VariableDeclarationModelBase declaration : exposed) {
            runner.clearVariable(declaration.getName());
        }
        for (Iterator<Map.Entry<String, CompoundTag>> it = variableOverrides.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, CompoundTag> entry = it.next();
            String name = entry.getKey();
            CompoundTag tag = entry.getValue();
            VariableDeclarationModelBase declaration = null;
            for (VariableDeclarationModelBase candidate : exposed) {
                if (name.equals(candidate.getName())) {
                    declaration = candidate;
                }
            }
            if (declaration == null) {
                dropOverride(it, name, "the script no longer exposes it");
                continue;
            }
            if (tag.contains(REFERENCE_KEY)) {
                if (!isObjectReference(declaration)) {
                    dropOverride(it, name, "it is saved as an object reference but declared " + declaration.getDataType());
                    continue;
                }
                runner.setVariable(name, ESObjectRef.deserialize(tag.getString(REFERENCE_KEY)).resolve(root()));
                continue;
            }
            Constant constant = TypeConstant.deserializeConstant(tag, ESRegistries.lookup());
            if (constant == null || isObjectReference(declaration)
                    || !Objects.equals(declaration.getDataType(), constant.getType())) {
                dropOverride(it, name, "it is saved as " + (constant == null ? "nothing readable" : constant.getType())
                        + " but declared " + declaration.getDataType());
                continue;
            }
            runner.setVariable(name, constant.getValue());
        }
        ESObject root = root();
        resolvedStructureEpoch = root == null ? -1 : root.structureEpoch();
    }

    private void dropOverride(Iterator<?> it, String name, String why) {
        ESRpc.warnOnce("script-override-stale:" + script.ref() + ":" + name,
                "script {}: the saved value of '{}' was dropped — {}", script.ref(), name, why);
        it.remove();
    }

    /**
     * Re-resolves the Object references when the tree changed shape since they were resolved: an
     * object the reference names may have arrived (added in the editor after the script resolved,
     * a nested prefab attached later) or gone, and the store must not go on handing the script an
     * object that is no longer in the tree.
     */
    private void followTreeChanges(EsScriptRunner runner) {
        ESObject root = root();
        if (root == null || root.structureEpoch() == resolvedStructureEpoch) {
            return;
        }
        resolvedStructureEpoch = root.structureEpoch();
        for (Map.Entry<String, CompoundTag> entry : variableOverrides.entrySet()) {
            CompoundTag tag = entry.getValue();
            if (tag.contains(REFERENCE_KEY)) {
                runner.setVariable(entry.getKey(), ESObjectRef.deserialize(tag.getString(REFERENCE_KEY)).resolve(root));
            }
        }
    }

    /** The prefab copies its objects with new uuids; the references follow (like every other component's). */
    @Override
    public void remapReferences(Map<UUID, UUID> oldToNew) {
        for (CompoundTag tag : variableOverrides.values()) {
            if (tag.contains(REFERENCE_KEY)) {
                ESObjectRef ref = ESObjectRef.deserialize(tag.getString(REFERENCE_KEY));
                ref.remap(oldToNew);
                tag.put(REFERENCE_KEY, ref.serialize());
            }
        }
        EsScriptRunner active = runner;
        if (active != null) {
            applyOverrides(active);
        }
    }

    private static final String REFERENCE_KEY = "ref";

    private static boolean isObjectReference(VariableDeclarationModelBase declaration) {
        return ESObject.class.equals(declaration.getDataType());
    }

    @Nullable
    private ESObject root() {
        return owner == null ? null : owner.root();
    }

    /** The script's exposed variables, in blackboard order. */
    static List<VariableDeclarationModelBase> exposedVariables(EsScriptRunner runner) {
        List<VariableDeclarationModelBase> exposed = new ArrayList<>();
        for (VariableDeclarationModelBase declaration : runner.graph().graphModel.getGraphVariableModels()) {
            if (declaration.getScope() == VariableScope.EXPOSED) {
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
        Constant initial = declaration.getInitializationModel();
        return initial == null ? null : initial.getValue();
    }

    /**
     * The exposed variables as Details rows under the script row, each edited through the
     * configurator LDLib2 keeps for the declared type — the same one the blackboard's own default
     * value row uses, here with the variable's name on it.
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
            if (isObjectReference(declaration)) {
                // the "drag a Hierarchy row here" reference row, the same one PoseSourceComponent's bones use
                father.addConfigurators(InspectorFields.objectRef(name,
                        () -> variableOverride(name) instanceof ESObjectRef ref ? ref : new ESObjectRef(),
                        object -> setVariable(name, object), this::root));
                continue;
            }
            IConfiguratorAccessor<?> accessor = ConfiguratorAccessors.findByType(declaration.getDataType());
            if (accessor == IConfiguratorAccessor.DEFAULT) {
                // a type LDLib2 has no editor for (an entity, a compound…): the fallback accessor
                // would draw a labelled row with nothing in it, which reads as broken. Such a value
                // is set from a graph (Set Script Variable), not typed in
                continue;
            }
            Object fallback = declaredDefault(declaration);
            Configurator row = valueRow(accessor, name,
                    () -> {
                        Object own = variableOverride(name);
                        return own == null ? fallback : own;
                    },
                    value -> setVariable(name, value));
            if (row instanceof ValueConfigurator<?> value && fallback != null) {
                // the declaration's default, not the accessor's own zero — it is what the row shows
                // when the value is cleared and what a reset returns to
                setDefault(value, fallback);
            }
            father.addConfigurators(row);
        }
    }

    /** {@code forceUpdate} on: the value changes under the row — undo, a Java caller, Set Script Variable. */
    @SuppressWarnings("unchecked")
    private static <T> Configurator valueRow(IConfiguratorAccessor<T> accessor, String name,
                                             Supplier<Object> getter, java.util.function.Consumer<Object> setter) {
        return accessor.create(name, () -> (T) getter.get(), setter::accept, true, null, null);
    }

    @SuppressWarnings("unchecked")
    private static <T> void setDefault(ValueConfigurator<T> row, Object value) {
        row.setDefaultValue((T) value);
    }

    // ---- persistence of the overrides (the @Persisted fields go the usual way) ----

    @Override
    public Tag serializeAdditionalNBT(HolderLookup.Provider provider) {
        if (variableOverrides.isEmpty()) {
            return EndTag.INSTANCE;   // the parser skips it, so a component with no values adds no key
        }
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
        EsScriptRunner active = runner;
        if (active != null) {
            applyOverrides(active);
        }
    }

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
        EsScriptRunner active = runner;
        if (active != null) {
            applyOverrides(active);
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
        forgetLatentPlays();
        if (begun) {
            begun = false;
            EsScriptRunner active = runner;
            if (active != null && !endPlay.isEmpty()) {
                active.execute(context(0f, null), endPlay);
            }
        }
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
        if (active != null) {
            followTreeChanges(active);
        }
        beginIfDue();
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
        if (montageEntries.isEmpty()) {
            return;
        }
        com.lowdragmc.entitystudio.core.montage.MontagePlayer player =
                EsMontageNodes.playerOn(owner);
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

    @Override
    public void onMontageStarted(com.lowdragmc.entitystudio.core.montage.MontageInstance instance) {
        fireMontage(EsMontageNodes.Kind.STARTED, instance.montage().name(), instance.instanceId(), false, "", false, "");
    }

    @Override
    public void onMontageBlendingOut(com.lowdragmc.entitystudio.core.montage.MontageInstance instance,
                                     boolean interrupted) {
        fireMontage(EsMontageNodes.Kind.BLENDING_OUT, instance.montage().name(), instance.instanceId(), interrupted,
                "", false, "");
    }

    @Override
    public void onMontageBlendedIn(com.lowdragmc.entitystudio.core.montage.MontageInstance instance) {
        fireMontage(EsMontageNodes.Kind.BLENDED_IN, instance.montage().name(), instance.instanceId(), false, "", false, "");
    }

    @Override
    public void onMontageEnded(com.lowdragmc.entitystudio.core.montage.Montage montage, int instanceId,
                               boolean interrupted) {
        fireMontage(EsMontageNodes.Kind.ENDED, montage.name(), instanceId, interrupted, "", false, "");
    }

    @Override
    public void onMontageSectionChanged(com.lowdragmc.entitystudio.core.montage.MontageInstance instance,
                                        String section, boolean looped) {
        fireMontage(EsMontageNodes.Kind.SECTION_CHANGED, instance.montage().name(), instance.instanceId(), false,
                section, looped, "");
    }

    @Override
    public void onMontageNotifyBegin(int instanceId, String notifyName,
                                     com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
        fireMontage(EsMontageNodes.Kind.NOTIFY_BEGIN, montageNameOf(fire), instanceId, false, "", false, notifyName);
    }

    @Override
    public void onMontageNotifyEnd(int instanceId, String notifyName,
                                   com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
        fireMontage(EsMontageNodes.Kind.NOTIFY_END, montageNameOf(fire), instanceId, false, "", false, notifyName);
    }

    // ---- the Play Montage node's latent pins (doc 24 §12.8): Unreal's PlayMontageCallbackProxy ----

    /** A play a {@code Play Montage} node of this script made, whose events come back to that node. */
    private record LatentPlay(NodeModel node, com.lowdragmc.entitystudio.core.montage.MontagePlayer player) {
    }

    private final Map<Integer, LatentPlay> latentPlays = new LinkedHashMap<>();
    /** Players the latent listener is on — the owner's, a weapon's: wherever a tracked play landed. */
    private final Set<com.lowdragmc.entitystudio.core.montage.MontagePlayer> latentListened = new java.util.HashSet<>();

    /**
     * ⚠️ A listener of its own, not the component. The component listens on the <b>owner's</b>
     * player for the On Montage entry nodes, which must hear that object's montages and nothing
     * else; a play aimed at a weapon is tracked on the weapon's player, and had the component
     * itself listened there, the character's entries would have heard the weapon's plays.
     */
    private final com.lowdragmc.entitystudio.core.montage.MontageListener latentListener =
            new com.lowdragmc.entitystudio.core.montage.MontageListener() {
                @Override
                public void onMontageBlendingOut(com.lowdragmc.entitystudio.core.montage.MontageInstance instance,
                                                 boolean interrupted) {
                    // Unreal's PlayMontageCallbackProxy: OnMontageBlendingOut → OnInterrupted or OnBlendOut
                    resumePlay(instance.instanceId(), interrupted ? "onInterrupted" : "onBlendOut", "", false);
                }

                @Override
                public void onMontageEnded(com.lowdragmc.entitystudio.core.montage.Montage montage, int instanceId,
                                           boolean interrupted) {
                    // OnMontageEnded → OnCompleted only when it was not interrupted (that pin already fired)
                    resumePlay(instanceId, interrupted ? null : "onCompleted", "", true);
                }

                @Override
                public void onMontageNotifyBegin(int instanceId, String notifyName,
                                                 com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
                    resumePlay(instanceId, "onNotifyBegin", notifyName, false);
                }

                @Override
                public void onMontageNotifyEnd(int instanceId, String notifyName,
                                               com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
                    resumePlay(instanceId, "onNotifyEnd", notifyName, false);
                }
            };

    /**
     * Remembers a play a {@code Play Montage} node of this script just made, so the montage's
     * later events come back to that node's latent pins, and listens on the player the play landed
     * on — the owner's or another object's alike.
     */
    public void trackPlay(com.lowdragmc.entitystudio.core.montage.MontagePlayer player, int instanceId, NodeModel node) {
        latentPlays.put(instanceId, new LatentPlay(node, player));
        if (latentListened.add(player)) {
            player.addListener(latentListener);
        }
    }

    /**
     * Runs the {@code Play Montage} node that made the play again, with the event as the run's
     * extra, so it fires the matching pin ({@link EsMontageNodes.MontageCallback}). {@code pin}
     * null means the event ends the tracking without firing anything.
     */
    private void resumePlay(int instanceId, @Nullable String pin, String notifyName, boolean over) {
        LatentPlay play = latentPlays.get(instanceId);
        EsScriptRunner active = runner;
        if (play == null) {
            return;
        }
        if (pin != null && active != null && isActive()) {
            active.execute(context(0f, new EsMontageNodes.MontageCallback(play.node(), pin, instanceId, notifyName)),
                    List.of(play.node()));
        }
        if (over) {
            latentPlays.remove(instanceId);
            forgetIdleLatentPlayers();
        }
    }

    /** Drops the listener on a player none of the tracked plays is on any more. */
    private void forgetIdleLatentPlayers() {
        Iterator<com.lowdragmc.entitystudio.core.montage.MontagePlayer> it = latentListened.iterator();
        while (it.hasNext()) {
            com.lowdragmc.entitystudio.core.montage.MontagePlayer player = it.next();
            boolean inUse = false;
            for (LatentPlay play : latentPlays.values()) {
                inUse |= play.player() == player;
            }
            if (!inUse) {
                player.removeListener(latentListener);
                it.remove();
            }
        }
    }

    private void forgetLatentPlays() {
        latentPlays.clear();
        for (com.lowdragmc.entitystudio.core.montage.MontagePlayer player : latentListened) {
            player.removeListener(latentListener);
        }
        latentListened.clear();
    }

    private static String montageNameOf(com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
        return fire.ref().source() instanceof com.lowdragmc.entitystudio.core.montage.Montage montage
                ? montage.name() : "";
    }

    /**
     * Runs the entries of that kind whose filter accepts the subject — the montage's name, or the
     * notify's for the two notify kinds. A fresh list per event rather than {@link #live}: a
     * {@code Play Montage} inside a run fires {@code started} at once, from inside that run.
     */
    private void fireMontage(EsMontageNodes.Kind kind, String montage, int instanceId, boolean interrupted,
                             String section, boolean looped, String notify) {
        List<NodeModel> entries = montageEntries.get(kind);
        EsScriptRunner active = runner;
        if (entries == null || entries.isEmpty() || active == null) {
            return;
        }
        String subject = kind == EsMontageNodes.Kind.NOTIFY_BEGIN || kind == EsMontageNodes.Kind.NOTIFY_END
                ? notify : montage;
        List<NodeModel> wanted = new ArrayList<>(entries.size());
        for (NodeModel node : entries) {
            String filter = node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsMontageNodes.MontageEntry entry ? entry.filter() : "";
            if (filter.isEmpty() || filter.equals(subject)) {
                wanted.add(node);
            }
        }
        if (!wanted.isEmpty()) {
            active.execute(context(0f, new EsMontageNodes.MontageEvent(kind, montage, instanceId, interrupted,
                    section, looped, notify)), wanted);
        }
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
     * with the compound as its one argument.
     *
     * @return whether the call ran or was sent — false when absorbed, dropped, or of another kind
     */
    public boolean callRpc(String name, RpcKind kind, CompoundTag args) {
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
        return ESRpc.call(this, rpcSchema.indexOf(name), new Object[]{args});
    }

    /** Runs one rpc entry with the decoded call — what every definition in {@link #rpcSchema} does. */
    private void runRpc(NodeModel entry, RpcKind kind, Object[] args, RpcInvocation invocation) {
        EsScriptRunner active = runner;
        if (active == null || !isActive()) {
            return;   // a switched-off script's entries are as silent as the rest of it
        }
        CompoundTag tag = args.length > 0 && args[0] instanceof CompoundTag t ? t : new CompoundTag();
        Entity sender = invocation.sender() instanceof Entity e ? e : null;
        active.execute(context(0f, new RpcContext(kind, tag, sender, invocation.local())), List.of(entry));
    }

    private ESRpcSchema<ESComponent> buildRpcSchema(EsScriptGraph graph) {
        List<NodeModel> entries = new ArrayList<>();
        for (Class<?> type : List.of(EsScriptNodes.ServerRpc.class, EsScriptNodes.ClientRpc.class,
                EsScriptNodes.MulticastRpc.class)) {
            entries.addAll(graph.entriesOf(type));
        }
        // by name, so the index is the same on both ends whatever order the author placed them in
        entries.sort(java.util.Comparator.comparing(node -> nameOf(node)));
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
            switch (kind) {
                case SERVER -> builder.server(name, RpcArgs.of(RpcArgType.NBT), handler);
                case CLIENT -> builder.client(name, RpcArgs.of(RpcArgType.NBT), handler);
                case MULTICAST -> builder.multicast(name, RpcArgs.of(RpcArgType.NBT), handler);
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
        CompoundTag tag = assets().script(ref);
        // Identity, not equality: the library hands out a new tag when an asset is saved over, which
        // is how a component notices an edit without diffing anything. Same trick
        // AnimationBlueprintComponent uses on the blueprint's IR.
        if (!ref.equals(resolvedScript) || tag != resolvedTag) {
            resolvedScript = ref;
            resolvedTag = tag;
            runner = EsScriptRunner.of(tag);
            index(runner);
            if (runner != null) {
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
        runner = null;
        resolvedScript = "";
        resolvedTag = null;
        index(null);
        forgetLatentPlays();
    }

    private void index(@Nullable EsScriptRunner runner) {
        int hadRpcs = rpcSchema.digest();
        if (runner == null) {
            beginPlay = List.of();
            endPlay = List.of();
            tick = List.of();
            input = List.of();
            montageEntries = java.util.Map.of();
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
        java.util.Map<EsMontageNodes.Kind, List<NodeModel>> montage = new java.util.EnumMap<>(EsMontageNodes.Kind.class);
        putEntries(montage, graph, EsMontageNodes.Kind.STARTED, EsMontageNodes.OnMontageStarted.class);
        putEntries(montage, graph, EsMontageNodes.Kind.BLENDING_OUT, EsMontageNodes.OnMontageBlendingOut.class);
        putEntries(montage, graph, EsMontageNodes.Kind.BLENDED_IN, EsMontageNodes.OnMontageBlendedIn.class);
        putEntries(montage, graph, EsMontageNodes.Kind.ENDED, EsMontageNodes.OnMontageEnded.class);
        putEntries(montage, graph, EsMontageNodes.Kind.SECTION_CHANGED, EsMontageNodes.OnMontageSectionChanged.class);
        putEntries(montage, graph, EsMontageNodes.Kind.NOTIFY_BEGIN, EsMontageNodes.OnMontageNotifyBegin.class);
        putEntries(montage, graph, EsMontageNodes.Kind.NOTIFY_END, EsMontageNodes.OnMontageNotifyEnd.class);
        montageEntries = montage.isEmpty() ? java.util.Map.of() : montage;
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
    private static void putEntries(java.util.Map<EsMontageNodes.Kind, List<NodeModel>> into, EsScriptGraph graph,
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
