package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.ModifierFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * The Animation Blueprint document (design doc 14 §2.1) — Unreal's Animation Blueprint asset: a container whose
 * contents are blueprint-level, not graph-level. It owns
 *
 * <ul>
 *   <li>the Main Anim Graph,
 *   <li>the Event Graph (a KilaGraph blueprint, doc 18 §14) and its blackboard, which is the blueprint's variable
 *       table, and
 *   <li>the {@link AbpLayer} table — the animation layers this blueprint declares (doc 06 §5.15).
 * </ul>
 *
 * <p>The variables were once a table of this class's own, so LDLib2's blackboard would not be a second table to drift
 * from; that table had four types, no scope, no default-value editor and no codec, so an ABP could not declare a type
 * its own Event Graph carried. There is still one table, the blackboard's, and all of that comes with it (design doc 39
 * §6).
 *
 * <p>Edit-time only: the runtime reads the asset's {@code ir} segment (doc 07 §7).
 */
public class AnimationBlueprint {

    public static final String MAIN_TAG = "main";
    public static final String PREVIEW_SOURCE_TAG = "previewSource";
    /** Written only when the subject is a prefab; a Source Model subject keeps the pre-record byte layout. */
    public static final String PREVIEW_PREFAB_TAG = "previewPrefab";

    public static final String TARGET_SKELETON_TAG = "targetSkeleton";
    /** Written only when set, like the target skeleton. */
    public static final String PREVIEW_MAIN_TAG = "previewMain";

    public static final String ROOT_MOTION_MODE_TAG = "rootMotionMode";
    public static final String EVENT_TAG = ESAssetKinds.BLUEPRINT_EVENT_SEGMENT;
    public static final String LAYERS_TAG = "layers";
    /** Written only when there are any, like the target skeleton. */
    public static final String JAVA_UPDATES_TAG = ESAssetKinds.BLUEPRINT_JAVA_UPDATES_SEGMENT;
    /** Written only when there are any. */
    public static final String LAYER_INTERFACES_TAG = "layerInterfaces";

    private static final String DEFAULT_VARIABLE_NAME = "NewVar";
    private static final String DEFAULT_LAYER_NAME = "NewLayer";

    /**
     * The animation layers this blueprint declares (design doc 06 §5.15) — reusable pose functions, and the interface
     * another blueprint implements to override one at runtime.
     */
    private final List<AbpLayer> layers = new ArrayList<>();

    private final AnimGraph mainGraph;
    /**
     * The Event Graph — Unreal's {@code Blueprint Update Animation}: runs once per update, before the pose graph, and
     * writes the variables that graph reads. Always present (an empty one costs nothing), so there is no "add an event
     * graph" step to discover.
     */
    private final EsEventGraph eventGraph = new EsEventGraph(true);
    /** Last logged front-end failure, so a broken document logs once and not once per dirty poll. */
    @Nullable
    private String lastTranslationFailure;
    /**
     * What the editor's preview viewport instantiates — a Source Model whole, or a Prefab (see {@link PreviewSubject}).
     * The blueprint's own, like Unreal's Preview Mesh stored on the asset, so the preview does not depend on whatever
     * prefab happens to be open.
     */
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    /**
     * The rig this blueprint is authored against — Unreal's {@code UAnimBlueprint::TargetSkeleton}, kept beside the
     * preview mesh. Blank means the rig the preview subject brings, the right default since the rig usually is the
     * model's.
     *
     * <p>Needed because the model's own rig is an import product in {@code cache/} and per-bone tables are authored on
     * a copy of it; without a way to say "use my copy", a mask added to it was invisible in the preview and absent from
     * the blend profile dropdown.
     *
     * <p>Preview and authoring only: at runtime a graph is bound to the skeleton the prefab's
     * {@code AnimationBlueprintComponent} names, and this never reaches the IR.
     */
    private String targetSkeleton = "";
    /**
     * The blueprint the preview runs this one on, linked as an overlay — Unreal's Preview Animation Blueprint, applied
     * as linked layers: an overlay's own pose graph is usually empty, and what its layers do only shows inside the
     * blueprint that calls them. Blank previews this blueprint by itself. Preview only, like the subject.
     */
    private String previewMainBlueprint = "";
    /** How this blueprint treats clip root motion — Unreal's class default of the same name, {@link RootMotionMode}. */
    private RootMotionMode rootMotionMode = RootMotionMode.DEFAULT;
    /**
     * Ids of the Java updates ({@code BlueprintJavaUpdates}) run before the Event Graph, in order. The variables they
     * write are this blueprint's as a parent class's properties are a child blueprint's in Unreal: declared for it, and
     * not removed, renamed or retyped while the update is picked ({@link #requiredBy}).
     */
    private final List<String> javaUpdates = new ArrayList<>();
    /**
     * The animation layer interfaces this blueprint implements, by reference (doc 76). Every layer they list is
     * declared here with their input poses, and keeps its name and inputs while the interface is implemented
     * ({@link #interfaceOf}), as an Unreal blueprint's layers from an interface do.
     */
    private final List<String> layerInterfaces = new ArrayList<>();

    /** A fresh blueprint: no variables, one Main Anim Graph carrying the fixed Output Pose. */
    public AnimationBlueprint() {
        this(new AnimGraph());
    }

    public AnimationBlueprint(AnimGraph mainGraph) {
        this.mainGraph = mainGraph;
        // the graph's live compile diagnostics resolve variables through us
        mainGraph.attachBlueprint(this);
        // the Event Graph types its Get/Set pins from this document's variable table
        eventGraph.setVariableTypes(this::variableType);
    }

    public AnimGraph mainGraph() {
        return mainGraph;
    }

    public EsEventGraph eventGraph() {
        return eventGraph;
    }

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        this.previewSubject = subject == null ? PreviewSubject.NONE : subject;
    }

    /** The Source Model subject's reference, or {@code ""} when the subject is a prefab or nothing. */
    public String previewSource() {
        return previewSubject.sourceRef();
    }

    /** Names a Source Model as the subject — the pre-record API, still what an import or example sets. */
    public void setPreviewSource(String previewSource) {
        this.previewSubject = PreviewSubject.source(previewSource);
    }

    /** @see #targetSkeleton */
    public String targetSkeleton() {
        return targetSkeleton;
    }

    public void setTargetSkeleton(String targetSkeleton) {
        this.targetSkeleton = targetSkeleton == null ? "" : targetSkeleton;
    }

    /** @see #previewMainBlueprint */
    public String previewMainBlueprint() {
        return previewMainBlueprint;
    }

    public void setPreviewMainBlueprint(@Nullable String ref) {
        this.previewMainBlueprint = ref == null ? "" : ref;
    }

    public RootMotionMode rootMotionMode() {
        return rootMotionMode;
    }

    public void setRootMotionMode(@Nullable RootMotionMode mode) {
        this.rootMotionMode = mode == null ? RootMotionMode.DEFAULT : mode;
    }

    public List<String> javaUpdates() {
        return List.copyOf(javaUpdates);
    }

    /**
     * Picks the Java updates in order and declares every variable they write that the blueprint lacks, at the update's
     * default. Variables of an update no longer picked stay as ordinary variables: the graphs may read them.
     *
     * @return whether a variable was declared
     */
    public boolean setJavaUpdates(List<String> ids) {
        javaUpdates.clear();
        for (String id : ids) {
            if (id != null && !id.isEmpty() && !javaUpdates.contains(id)) {
                javaUpdates.add(id);
            }
        }
        return declareJavaUpdateVariables();
    }

    /**
     * Declares what the picked updates write and the blueprint lacks: a variable a newer version of an update added, or
     * a blueprint edited elsewhere.
     *
     * @return whether one was declared
     */
    public boolean declareJavaUpdateVariables() {
        boolean added = false;
        for (String id : javaUpdates) {
            BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(id);
            if (update == null) {
                continue;
            }
            for (BlueprintJavaUpdates.Variable wanted : update.variables()) {
                if (variable(wanted.name()) != null) {
                    continue;
                }
                VariableDeclarationModelBase declared = addVariable(wanted.type());
                if (declared == null) {
                    continue;
                }
                // named outright, not renamed: a rename rewrites every node naming the placeholder, and a reader left
                // over from a deleted NewVar would be turned into a reader of this
                declared.setName(wanted.name());
                if (wanted.defaultValue() != 0f) {
                    EsVariableDefaults.set(declared, wanted.defaultValue());
                }
                added = true;
            }
        }
        if (added) {
            refreshVariableTypedNodes();
        }
        return added;
    }

    /**
     * The first picked update that writes this variable, or null. Such a variable keeps its name and type while the
     * update is picked: the update finds it by both. One with the right name and the wrong type is not held (the update
     * cannot write it anyway), so it can be retyped; {@link #wrongTypes} reports it.
     */
    @Nullable
    public BlueprintJavaUpdates.Update requiredBy(VariableDeclarationModelBase variable) {
        for (String id : javaUpdates) {
            BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(id);
            BlueprintJavaUpdates.Variable wanted = update == null ? null : update.variable(variable.getName());
            if (wanted != null && wanted.type() == typeOf(variable)) {
                return update;
            }
        }
        return null;
    }

    /** A variable a picked update writes, declared with another type than the update's. */
    public record WrongType(
            VariableDeclarationModelBase variable, BlueprintJavaUpdates.Update update, VarType wanted) {}

    public List<WrongType> wrongTypes() {
        List<WrongType> wrong = new ArrayList<>();
        for (String id : javaUpdates) {
            BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(id);
            if (update == null) {
                continue;
            }
            for (BlueprintJavaUpdates.Variable wanted : update.variables()) {
                VariableDeclarationModelBase declared = variable(wanted.name());
                if (declared != null && typeOf(declared) != wanted.type()) {
                    wrong.add(new WrongType(declared, update, wanted.type()));
                }
            }
        }
        return wrong;
    }

    /**
     * This blueprint's variables, in blackboard order, read live off the Event Graph's model rather than copied (a
     * snapshot would be a second table).
     *
     * <p>The model's list is sparse: deleting a variable leaves a null, because nodes that read a variable hold its
     * index and the indices must stay put. LDLib2's own callers all filter; iterating it straight crashed the autosave
     * on the tick after a delete ({@code ExposedVariables.write} asking a hole for its scope). This is the one place
     * that filters, rather than every call site; nothing downstream indexes into the result.
     */
    public List<VariableDeclarationModelBase> variables() {
        List<VariableDeclarationModelBase> live = eventGraph.graphModel.getGraphVariableModels();
        List<VariableDeclarationModelBase> present = new ArrayList<>(live.size());
        for (VariableDeclarationModelBase variable : live) {
            if (variable != null) {
                present.add(variable);
            }
        }
        return Collections.unmodifiableList(present);
    }

    // ---- animation layer interfaces (doc 76)

    public List<String> layerInterfaces() {
        return List.copyOf(layerInterfaces);
    }

    /**
     * Picks the interfaces this blueprint implements and declares what they list that it lacks
     * ({@link #declareInterfaceLayers}). A layer of an interface no longer picked stays, as an ordinary layer.
     *
     * @return whether a layer was declared or given the interface's inputs
     */
    public boolean setLayerInterfaces(List<String> refs) {
        layerInterfaces.clear();
        for (String ref : refs) {
            if (ref != null && !ref.isEmpty() && !layerInterfaces.contains(ref)) {
                layerInterfaces.add(ref);
            }
        }
        return declareInterfaceLayers();
    }

    /**
     * Declares every layer the implemented interfaces list and this blueprint lacks, with the interface's input poses:
     * an Input Pose for the first, and nothing wired to the Output Pose. Left so, the layer is empty — linked into
     * another blueprint it changes nothing ({@code AnimGraphInstance.implementsLayer}), so an overlay implementing an
     * interface of twelve layers to fill two takes over those two. A layer of that name already here is given the
     * interface's inputs if it has others: what links into it is matched by both. An interface that cannot be read
     * declares nothing, and its layers stay as they are.
     *
     * @return whether anything was declared or changed
     * @implNote Unreal's interface stubs: a layer function nothing is wired into is not {@code bImplemented}.
     */
    public boolean declareInterfaceLayers() {
        boolean changed = false;
        for (String ref : layerInterfaces) {
            AnimLayerInterface iface = resolveInterface(ref);
            if (iface == null) {
                continue;
            }
            for (IRLayer wanted : iface.layers()) {
                AbpLayer existing = layer(wanted.name());
                if (existing == null) {
                    addLayer(new AbpLayer(
                            wanted.name(),
                            new AnimLayerGraph(),
                            wanted.inputs(),
                            !wanted.inputs().isEmpty()));
                    changed = true;
                } else if (!existing.inputs().equals(wanted.inputs())) {
                    changed |= applyLayerInputs(existing, wanted.inputs());
                }
            }
        }
        if (changed) {
            refreshVariableTypedNodes();
        }
        return changed;
    }

    /**
     * The first implemented interface listing this layer, or null. Such a layer is not renamed, removed or given other
     * inputs while the interface is implemented: the blueprints implementing it, and the ones linked into them, find
     * it by both.
     */
    @Nullable
    public String interfaceOf(AbpLayer layer) {
        for (String ref : layerInterfaces) {
            AnimLayerInterface iface = resolveInterface(ref);
            if (iface != null && iface.layer(layer.name()) != null) {
                return ref;
            }
        }
        return null;
    }

    /** The editor's library, the registered ones (the built-in player's) first. */
    @Nullable
    private static AnimLayerInterface resolveInterface(String ref) {
        return ESAssets.client().get(ESAssetKinds.ANIM_LAYER_INTERFACE, ref);
    }

    // ---- animation layers

    public List<AbpLayer> layers() {
        return Collections.unmodifiableList(layers);
    }

    @Nullable
    public AbpLayer layer(String name) {
        for (AbpLayer layer : layers) {
            if (layer.name().equals(name)) {
                return layer;
            }
        }
        return null;
    }

    /** Appends a layer with a unique auto-generated name; returns it for immediate inspection. */
    public AbpLayer addLayer() {
        AbpLayer layer = new AbpLayer(uniqueLayerName(DEFAULT_LAYER_NAME));
        layer.graph().attachBlueprint(this);
        layers.add(layer);
        return layer;
    }

    /** Restores a layer read from disk (its graph model has already been deserialized). */
    public void addLayer(AbpLayer layer) {
        layer.graph().attachBlueprint(this);
        layers.add(layer);
    }

    public boolean canRenameLayer(AbpLayer layer, @Nullable String newName) {
        String trimmed = newName == null ? "" : newName.trim();
        if (trimmed.isEmpty() || "Main".equals(trimmed)) {
            return false; // Main names the Anim Graph's root; a layer called Main would be ambiguous
        }
        if (trimmed.equals(layer.name())) {
            return true;
        }
        return layer(trimmed) == null && interfaceOf(layer) == null;
    }

    /**
     * Renames a layer and every call site that targets it. Rewriting the references is not optional, as for
     * variables: a {@code Linked Anim Layer} node whose layer no longer resolves loses its signature, so its pose pins
     * collapse and the authored wires park on placeholders.
     */
    public boolean renameLayer(AbpLayer layer, String newName) {
        if (!layers.contains(layer) || !canRenameLayer(layer, newName)) {
            return false;
        }
        String from = layer.name();
        String to = newName.trim();
        layer.setName(to);
        forEachGraphModel(model -> remapOption(model, "layer", Map.of(from, to)));
        refreshVariableTypedNodes();
        return true;
    }

    /**
     * Rewrites a layer's whole input pose list at once — what the Details pane's comma-separated row commits.
     *
     * <p>An input is followed by its name first ({@link #inputOrigins}): one still in the list is the same input
     * wherever it moved, so deleting or reordering never hands one input's pose to another. What is left over is read
     * as renames, in order: a name gone where a new one appeared is a rename (the Input Pose nodes reading it follow);
     * a name gone with nothing in its place is deleted (its readers report the input they name is gone). Blank and
     * duplicate entries are ignored, so a half-typed row cannot destroy the signature.
     *
     * <p>The pose pins of the call sites ({@code in0}, {@code in1}, …) are by position, so their wires are moved with
     * the inputs they belong to, and a deleted input's wire is dropped. It used to be left where it was: deleting the
     * first of two inputs fed the first input's pose to the second.
     *
     * <p>The references are rewritten in one pass against the old names, not as a series of renames, which cannot
     * express a permutation.
     *
     * @return false when nothing about the signature changed, or the layer is an implemented interface's
     */
    public boolean setLayerInputs(AbpLayer layer, List<String> newInputs) {
        return interfaceOf(layer) == null && applyLayerInputs(layer, newInputs);
    }

    /**
     * Sets how this blueprint's implementation of a layer fades in and out (design doc 92). Allowed on an interface's
     * layer as well: the signature is the interface's, the fade is this implementation's own.
     *
     * @return false when nothing changed
     */
    public boolean setLayerBlend(AbpLayer layer, IRLayerBlend blend) {
        if (!layers.contains(layer) || layer.blend().equals(blend)) {
            return false;
        }
        layer.setBlend(blend);
        return true;
    }

    private boolean applyLayerInputs(AbpLayer layer, List<String> newInputs) {
        if (!layers.contains(layer)) {
            return false;
        }
        List<String> cleaned = new ArrayList<>();
        for (String candidate : newInputs) {
            String trimmed = candidate == null ? "" : candidate.trim();
            if (!trimmed.isEmpty() && !cleaned.contains(trimmed)) {
                cleaned.add(trimmed);
            }
        }
        List<String> before = List.copyOf(layer.inputs());
        if (before.equals(cleaned)) {
            return false;
        }
        int[] origin = inputOrigins(before, cleaned);
        Map<String, String> renames = new HashMap<>();
        for (int i = 0; i < cleaned.size(); i++) {
            if (origin[i] >= 0 && !before.get(origin[i]).equals(cleaned.get(i))) {
                renames.put(before.get(origin[i]), cleaned.get(i));
            }
        }
        // what each call site's pose pins hold, taken off before the pins change: a wire left on a pin that goes away
        // becomes a missing-port placeholder rather than being deleted
        List<NodeModel> callSites = new ArrayList<>();
        forEachGraphModel(model -> collectCallSites(model, layer.name(), callSites));
        List<PortModel[]> held = new ArrayList<>(callSites.size());
        for (NodeModel callSite : callSites) {
            PortModel[] sources = new PortModel[before.size()];
            for (int i = 0; i < sources.length; i++) {
                sources[i] = sourceOf(callSite, "in" + i);
                disconnect(callSite, "in" + i);
            }
            held.add(sources);
        }
        layer.setInputs(cleaned);
        if (!renames.isEmpty()) {
            // scoped to this layer's own body: another layer's "In Pose" means a different pose
            remapOption(layer.graph().graphModel, LayerInputPoseEditorNode.OPTION_INPUT, renames);
        }
        // every call site's pose pins come from this signature, and every Input Pose node's label
        refreshVariableTypedNodes();
        for (int site = 0; site < callSites.size(); site++) {
            PortModel[] sources = held.get(site);
            for (int i = 0; i < cleaned.size(); i++) {
                if (origin[i] >= 0) {
                    connect(callSites.get(site), "in" + i, sources[origin[i]]);
                }
            }
        }
        return true;
    }

    /**
     * For each new input, the old input it continues, or -1 for a new one: the same name first, then the names that
     * went paired in order with the names that came — see {@link #setLayerInputs}.
     */
    static int[] inputOrigins(List<String> before, List<String> after) {
        List<Integer> gone = new ArrayList<>();
        for (int i = 0; i < before.size(); i++) {
            if (!after.contains(before.get(i))) {
                gone.add(i);
            }
        }
        int[] origin = new int[after.size()];
        int nextGone = 0;
        for (int i = 0; i < after.size(); i++) {
            int same = before.indexOf(after.get(i));
            origin[i] = same >= 0 ? same : nextGone < gone.size() ? gone.get(nextGone++) : -1;
        }
        return origin;
    }

    /** Every Linked Anim Layer node calling {@code layerName}, nested graphs included. */
    private static void collectCallSites(GraphModel model, String layerName, List<NodeModel> into) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof LinkedAnimLayerEditorNode call
                    && layerName.equals(call.layerName())) {
                into.add(nodeModel);
            }
        }
        var nested = model.getLocalSubGraphs();
        if (nested != null) {
            for (var subGraph : nested) {
                collectCallSites(subGraph, layerName, into);
            }
        }
    }

    @Nullable
    private static PortModel sourceOf(NodeModel model, String portId) {
        GraphModel graph = model.getGraphModel();
        PortModel port = model.getInputsById().get(portId);
        if (graph == null || port == null) {
            return null;
        }
        for (WireModel wire : graph.getWiresForPort(port)) {
            if (wire.getToPort() == port) {
                return wire.getFromPort();
            }
        }
        return null;
    }

    private static void disconnect(NodeModel model, String portId) {
        GraphModel graph = model.getGraphModel();
        PortModel port = model.getInputsById().get(portId);
        if (graph != null && port != null) {
            graph.deleteWires(new ArrayList<>(graph.getWiresForPort(port)));
        }
    }

    private static void connect(NodeModel model, String portId, @Nullable PortModel source) {
        GraphModel graph = model.getGraphModel();
        PortModel port = model.getInputsById().get(portId);
        if (graph != null && port != null && source != null) {
            graph.createWire(port, source);
        }
    }

    /** Refused for a layer an implemented interface lists ({@link #interfaceOf}). */
    public boolean removeLayer(AbpLayer layer) {
        if (interfaceOf(layer) != null) {
            return false;
        }
        boolean removed = layers.remove(layer);
        if (removed) {
            // call sites now name a layer that is gone; let their pins settle so the diagnostics say
            // "unknown animation layer" instead of leaving a stale signature on screen
            refreshVariableTypedNodes();
        }
        return removed;
    }

    private String uniqueLayerName(String base) {
        if (layer(base) == null) {
            return base;
        }
        for (int i = 1; ; i++) {
            String candidate = base + i;
            if (layer(candidate) == null) {
                return candidate;
            }
        }
    }

    /**
     * Re-runs port definition on every node in every graph, at every dive level. Needed after loading (the graphs are
     * deserialized before the variable table, so every Get/Set node defined its pins against an empty table and fell
     * back to Float) and whenever a variable is retyped (or a Vector variable sits behind a Float pin with no error).
     *
     * <p>Not destructive: retyping a pin is supported by the toolkit — a wire that stops being legal parks on a
     * conflict marker and revives if the type comes back.
     */
    public void refreshVariableTypedNodes() {
        // Twice. A wire is reconciled as each end is redefined, so when both ends retype, the first pass
        // sees one new type against one old one and parks the wire on a conflict marker; the second runs
        // with both ends correct and revives it. Redefining is idempotent, so the extra pass costs only time.
        for (int pass = 0; pass < 2; pass++) {
            forEachGraphModel(AnimationBlueprint::redefine);
        }
    }

    /** Every root graph model this document owns: Main, the Event Graph, and one per layer. */
    private void forEachGraphModel(Consumer<GraphModel> action) {
        action.accept(mainGraph.graphModel);
        action.accept(eventGraph.graphModel);
        for (AbpLayer layer : layers) {
            action.accept(layer.graph().graphModel);
        }
    }

    /**
     * A named option of any node that has one, read straight off the model.
     *
     * @return the value, or {@code null} when the node has no such option
     */
    @Nullable
    private static String readOption(NodeModel model, String optionId) {
        for (var option : model.getNodeOptions()) {
            if (!optionId.equals(option.id)) {
                continue;
            }
            var constant = model.getInputConstantsById().get(option.portModel.getUniqueName());
            Object value = constant == null ? null : constant.getValue();
            return value instanceof String name ? name : null;
        }
        return null;
    }

    private static void redefine(GraphModel model) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel) {
                nodeModel.defineNode();
            }
        }
        var nested = model.getLocalSubGraphs();
        if (nested != null) {
            for (var subGraph : nested) {
                redefine(subGraph);
            }
        }
    }

    /**
     * The declared type of a variable, or {@code null} if this blueprint has no such variable — what the Event Graph
     * types its Get/Set pins from. Read live, so a rename or retype shows the next time a pin is defined.
     */
    @Nullable
    public VarType variableType(String name) {
        VariableDeclarationModelBase variable = variable(name);
        return variable == null ? null : typeOf(variable);
    }

    /**
     * Whether this variable's value is sent to the clients drawing the entity (design doc 39 §7) — Unreal's
     * per-property {@code Replicated}, ticked in the variable's details.
     *
     * <p>Off unless the author says otherwise, and only offered for a type that can be encoded
     * ({@code EsVarTypes.canReplicate}): a tick that silently dropped the value would read like a feature, and its
     * failure — another player seeing the wrong pose — shows nowhere a single-player editor would look.
     */
    public boolean isReplicated(VariableDeclarationModelBase variable) {
        return EsVariableDeclarationModel.isReplicated(variable);
    }

    /**
     * @return false when the type cannot be encoded, so nothing was changed — the caller should not
     * have offered the tick
     */
    public boolean setReplicated(VariableDeclarationModelBase variable, boolean replicated) {
        if (replicated && !EsVarTypes.canReplicate(variable.getDataTypeHandle())) {
            return false;
        }
        // a Java update writes it on every client every frame, over whatever the server sent
        if (replicated && requiredBy(variable) != null) {
            return false;
        }
        return EsVariableDeclarationModel.setReplicated(variable, replicated);
    }

    /** Which lane and width a declaration occupies — see {@code EsVarTypes} for the whole rule. */
    public static VarType typeOf(VariableDeclarationModelBase variable) {
        return EsVarTypes.of(variable.getDataTypeHandle());
    }

    /**
     * Retypes a variable, re-seeding its default and re-defining every node that reads it — all three together. The
     * constant holds a value of the old type until re-seeded (a Vector3 retyped to Float would hand a {@code Vector3f}
     * to a float accessor), and a getter not re-defined keeps a pin of the old type with live wires on it.
     *
     * @return false when nothing can resolve a handle for the type
     */
    public boolean setVariableType(VariableDeclarationModelBase variable, VarType type) {
        TypeHandle handle = EsVarTypes.handleOf(type);
        if (handle == null || requiredBy(variable) != null && !handle.equals(variable.getDataTypeHandle())) {
            return false;
        }
        variable.setDataTypeHandle(handle);
        variable.createInitializationValue();
        refreshVariableTypedNodes();
        return true;
    }

    @Nullable
    public VariableDeclarationModelBase variable(String name) {
        for (VariableDeclarationModelBase variable : variables()) {
            if (variable.getName().equals(name)) {
                return variable;
            }
        }
        return null;
    }

    /**
     * Appends a variable with a unique auto-generated name; returns it for immediate inspection.
     *
     * <p>{@link VariableScope#LOCAL} by default, as Unreal's blueprint variables are: the graph's own business until an
     * author says otherwise. Widening it to {@link VariableScope#EXPOSED} puts an override row on every component
     * carrying this blueprint; an EXPOSED default made the scope mean nothing, with a row for every working part of the
     * graph.
     */
    @Nullable
    public VariableDeclarationModelBase addVariable(TypeHandle type) {
        return eventGraph.graphModel.createGraphVariableDeclaration(
                type,
                uniqueName(DEFAULT_VARIABLE_NAME),
                ModifierFlags.NONE,
                VariableScope.LOCAL,
                null,
                Integer.MAX_VALUE,
                null,
                null,
                null);
    }

    /**
     * The same, for code holding a lane type rather than a handle — examples, fixtures and tests that build a blueprint
     * in Java.
     *
     * @return null when nothing can resolve a handle for the type, as the blackboard answers for a type it cannot
     * declare
     */
    @Nullable
    public VariableDeclarationModelBase addVariable(VarType type) {
        TypeHandle handle = EsVarTypes.handleOf(type);
        if (handle == null) {
            // Logged, not returned quietly: callers go straight on to renameVariable, which takes null
            // without complaint, so every node naming the variable would dangle with nothing to say why.
            EntityStudio.LOGGER.warn("no type handle resolves '{}'; no variable was declared", type.id());
            return null;
        }
        return addVariable(handle);
    }

    /**
     * Whether {@link #renameVariable} would accept this name — non-blank and either unchanged or not taken. Lets the
     * editing widgets reject bad input up front.
     */
    public boolean canRename(VariableDeclarationModelBase variable, @Nullable String newName) {
        String trimmed = newName == null ? "" : newName.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        if (trimmed.equals(variable.getName())) {
            return true;
        }
        return requiredBy(variable) == null && variable(trimmed) == null;
    }

    /**
     * Renames in place, rewriting every node that referenced the old name in every graph (Main, Event, each layer) at
     * every nesting level.
     *
     * <p>Doc 14 Q19 originally left the getters dangling for the live diagnostics to report. That stopped being
     * tenable once pins became data-driven: a dangling reference drops the pin back to Float and parks every wire
     * hanging off it.
     *
     * @return false when the name is blank or already taken (the variable is left untouched)
     */
    public boolean renameVariable(VariableDeclarationModelBase variable, String newName) {
        if (!variables().contains(variable) || !canRename(variable, newName)) {
            return false;
        }
        String from = variable.getName();
        String to = newName.trim();
        variable.setName(to);
        // the replicate tick lives on the declaration, so the rename carries it
        forEachGraphModel(model -> remapOption(model, "var", Map.of(from, to)));
        refreshVariableTypedNodes();
        return true;
    }

    /**
     * Rewrites node option values everywhere in a graph and its nested subgraphs. The option is read off the model, not
     * off a node base class: the Event Graph's Get/Set are KilaGraph AnnotatedNodes, which a class check would quietly
     * skip, leaving them pointing at a name that no longer exists.
     */
    private static void remapOption(GraphModel model, String optionId, Map<String, String> renames) {
        for (var node : model.getNodeModels()) {
            if (!(node instanceof NodeModel nodeModel)) {
                continue;
            }
            // One lookup per node, against the values before this call: a sequence of individual renames
            // cannot express a permutation (see setLayerInputs). The null check matters: most nodes have no
            // such option, and an immutable Map throws on a null key rather than missing.
            String from = readOption(nodeModel, optionId);
            String to = from == null ? null : renames.get(from);
            if (to != null) {
                AnimEditorNode.writeOption(nodeModel, optionId, to);
            }
        }
        var nested = model.getLocalSubGraphs();
        if (nested != null) {
            for (var subGraph : nested) {
                remapOption(subGraph, optionId, renames);
            }
        }
    }

    public boolean removeVariable(VariableDeclarationModelBase variable) {
        if (!variables().contains(variable) || requiredBy(variable) != null) {
            return false;
        }
        // false: the blackboard deletes the Event Graph's own Get/Set nodes, but the pose graphs' readers
        // are left dangling on purpose — "unknown variable" is a message an author can act on, where
        // nodes vanishing from a graph they were not looking at is not.
        eventGraph.graphModel.deleteVariableDeclaration(variable, false);
        refreshVariableTypedNodes();
        return true;
    }

    /**
     * Dedup gate for front-end failure logging, per document: on the resource singleton, two open blueprints took turns
     * resetting each other's marker and one broken graph logged a stack trace every dirty poll.
     *
     * @return true the first time this exact failure is seen for this document
     */
    public boolean noteTranslationFailure(@Nullable String signature) {
        if (signature != null && signature.equals(lastTranslationFailure)) {
            return false;
        }
        lastTranslationFailure = signature;
        return true;
    }

    private String uniqueName(String base) {
        if (variable(base) == null) {
            return base;
        }
        for (int i = 1; ; i++) {
            String candidate = base + i;
            if (variable(candidate) == null) {
                return candidate;
            }
        }
    }
}
