package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.ModifierFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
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

    public static final String VARIABLES_TAG = "variables";
    public static final String MAIN_TAG = "main";
    public static final String PREVIEW_SOURCE_TAG = "previewSource";
    /** Written only when the subject is a prefab; a Source Model subject keeps the pre-record byte layout. */
    public static final String PREVIEW_PREFAB_TAG = "previewPrefab";

    public static final String TARGET_SKELETON_TAG = "targetSkeleton";
    public static final String ROOT_MOTION_MODE_TAG = "rootMotionMode";
    public static final String EVENT_TAG = ESAssetKinds.BLUEPRINT_EVENT_SEGMENT;
    public static final String LAYERS_TAG = "layers";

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
    /** How this blueprint treats clip root motion — Unreal's class default of the same name, {@link RootMotionMode}. */
    private RootMotionMode rootMotionMode = RootMotionMode.DEFAULT;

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

    public RootMotionMode rootMotionMode() {
        return rootMotionMode;
    }

    public void setRootMotionMode(@Nullable RootMotionMode mode) {
        this.rootMotionMode = mode == null ? RootMotionMode.DEFAULT : mode;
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
        return trimmed.equals(layer.name()) || layer(trimmed) == null;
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
     * <p>Positional: the i-th new name replaces the i-th old one, so an edit is a rename (the Input Pose nodes reading
     * it follow) rather than a delete-plus-add (references orphaned). Entries past the old end are new inputs; a
     * shorter list drops the tail. Blank and duplicate entries are ignored, so a half-typed row cannot destroy the
     * signature.
     *
     * <p>The references are rewritten in one pass against the old names, not as a series of renames, which cannot
     * express a permutation: turning {@code [A, B, C]} into {@code [B, C, D]} one at a time would either be rejected or
     * chain A→B→C so a node reads a pose two positions away.
     *
     * @return false when nothing about the signature changed
     */
    public boolean setLayerInputs(AbpLayer layer, List<String> newInputs) {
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
        Map<String, String> renames = new HashMap<>();
        for (int i = 0; i < Math.min(before.size(), cleaned.size()); i++) {
            if (!before.get(i).equals(cleaned.get(i))) {
                renames.put(before.get(i), cleaned.get(i));
            }
        }
        layer.setInputs(cleaned);
        if (!renames.isEmpty()) {
            // scoped to this layer's own body: another layer's "In Pose" means a different pose
            remapOption(layer.graph().graphModel, LayerInputPoseEditorNode.OPTION_INPUT, renames);
        }
        // every call site's pose pins come from this signature, and every Input Pose node's label
        refreshVariableTypedNodes();
        return true;
    }

    public boolean removeLayer(AbpLayer layer) {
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
        if (handle == null) {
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
        return trimmed.equals(variable.getName()) || variable(trimmed) == null;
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
        if (!variables().contains(variable)) {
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

    // ---- serialization (the document's own two segments; the ir segment is added by the resource)

    /**
     * Migration only, and one way (design doc 39 §6). Nothing writes this segment any more — the variables are
     * serialized with the Event Graph's model — so an older document's list is read here and turned into declarations.
     * A document that already has declarations is left alone, or every variable would be duplicated.
     *
     * <p>Runs after the graph models are deserialized ({@code AnimationBlueprintResource}), since that is where the
     * declarations end up.
     */
    public void loadVariables(ListTag list) {
        if (list.isEmpty() || !variables().isEmpty()) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof CompoundTag tag)) {
                continue;
            }
            String name = tag.getString("name");
            if (name.isEmpty()) {
                continue;
            }
            // how many components the file recorded — the only evidence of an unknown type's width
            int width;
            if (tag.contains("width")) {
                width = tag.getInt("width");
            } else {
                width = 1;
                while (tag.contains("default" + width)) {
                    width++;
                }
                if (tag.contains("defaultZ")) {
                    width = Math.max(width, 3);
                }
            }
            VarType type = parseType(tag.getString("type"), width);
            TypeHandle handle = EsVarTypes.handleOf(type);
            if (handle == null) {
                EntityStudio.LOGGER.warn(
                        "variable '{}' was declared as '{}', which nothing can "
                                + "resolve — it was dropped rather than retyped",
                        name,
                        type.id());
                continue;
            }
            float[] defaults = new float[type.width()];
            for (int c = 0; c < defaults.length; c++) {
                String key = c == 0 ? "default" : "default" + c;
                defaults[c] = tag.contains(key) ? tag.getFloat(key) : tag.getFloat(c == 1 ? "defaultY" : "defaultZ");
            }
            // LOCAL, like a variable declared today: a rule depending on when a file was written would make
            // two blueprints side by side behave differently with nothing on screen to say why.
            var declaration = eventGraph.graphModel.createGraphVariableDeclaration(
                    handle, name, ModifierFlags.NONE, VariableScope.LOCAL, null, Integer.MAX_VALUE, null, null, null);
            if (declaration != null) {
                EsVariableDefaults.write(declaration, type, defaults);
            }
        }
    }

    /**
     * The type a pre-move document named.
     *
     * <p>The legacy spellings are checked first, by name, and that order is load-bearing: documents written while types
     * were an enum stored the constant name, and {@code TypeHandle} answers every name ({@code "BOOL"} resolves to
     * {@code TypeHandles$Unknown}). Resolving first turned a bool into a reference variable of an unknown type, which
     * takes no float slot, so every node reading it went quiet. {@code "movement"} is the mover type's old registered
     * name; it is derived from {@code MovementView} now.
     */
    private static VarType parseType(String raw, int width) {
        return switch (raw) {
            case "FLOAT" -> VarType.FLOAT;
            case "INT" -> VarType.INT;
            case "BOOL" -> VarType.BOOL;
            case "VECTOR", "vector" -> VarType.VECTOR;
            case "movement" -> EsVarTypes.MOVEMENT;
            default -> EsVarTypes.recorded(raw, width);
        };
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
