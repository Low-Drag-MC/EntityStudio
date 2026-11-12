package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.NodeFormatting;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the four nodes made of a graph share</b> ({@link StateTreeGraphTask}, {@link StateTreeGraphCondition},
 * {@link StateTreeGraphEvaluator}, {@link StateTreeGraphConsideration}) — Unreal's Blueprint wrapper structs
 * ({@code FStateTreeBlueprintTaskWrapper} …, {@code 52-research/ue-blueprint-nodes.md} §1.3): the graph asset found on the
 * side asking, checked as the tree compiles and kept — the payload it was compiled with is what runs, whatever is saved
 * over it later (doc 52 §4.1.1, ruling 2) — and the runs ({@link #runFor}).
 */
public final class StateTreeGraphNodes {

    /** A node made of a graph: its asset, and the payload its tree was compiled with. */
    public interface GraphNode {
        AssetRef graph();

        @Nullable
        CompoundTag compiledPayload();

        void setCompiledPayload(@Nullable CompoundTag payload);
    }

    /**
     * A condition's or a consideration's runtime data — what a tree instance keeps the node's run in from start to stop: the
     * run is started afresh at each question ({@link StateTreeGraphNodeRun#ask}), not made again.
     */
    public static final class RunSlot {
        @Nullable
        StateTreeGraphNodeRun run;
    }

    private StateTreeGraphNodes() {}

    /**
     * The asset's payload on the side asking — the library deriving the tree being compiled, else the client's (an editor
     * looking), else the server's — or null.
     */
    @Nullable
    public static CompoundTag payloadOf(@Nullable AssetRef ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        ESAssets deriving = ESAssets.deriving();
        if (deriving != null) {
            return deriving.get(ESAssetKinds.STATE_TREE_NODE, ref.ref());
        }
        CompoundTag payload = ESAssets.client().get(ESAssetKinds.STATE_TREE_NODE, ref.ref());
        return payload != null ? payload : ESAssets.server().get(ESAssetKinds.STATE_TREE_NODE, ref.ref());
    }

    /** What the node's asset says now, or null when it cannot be read. */
    @Nullable
    public static StateTreeGraphSignature signatureOf(GraphNode node) {
        return StateTreeGraphSignature.of(payloadOf(node.graph()));
    }

    /** The node's properties as they are now — {@link StateTreeNodeBase#getInstanceDataBag}. */
    @Nullable
    static StateTreePropertyBag layoutOf(GraphNode node) {
        StateTreeGraphSignature signature = signatureOf(node);
        return signature == null ? null : signature.layout();
    }

    /**
     * The graph's icon — Unreal's wrapper {@code GetIconName} answers its class's, unset by default, so a node of a graph
     * shows none unless the graph sets one ({@code StateTreeTaskBlueprintBase.cpp:225-249}).
     */
    static String iconName(GraphNode node) {
        StateTreeGraphSignature signature = signatureOf(node);
        return signature == null ? "" : signature.settings().iconName;
    }

    /** The graph's icon colour, Unreal's Grey by default. */
    static int iconColor(GraphNode node) {
        StateTreeGraphSignature signature = signatureOf(node);
        return signature == null ? StateTreeNodeBase.GREY : signature.settings().iconColor;
    }

    /**
     * What a node of the graph is called — Unreal's Blueprint class display name ({@code StateTreeEditorNode.cpp:219-224}):
     * the graph's Display Name, else its asset's file name in words, as Unreal's is the class name's
     * ({@code NameToDisplayString}). Null when the graph cannot be read: the node's type's name, as Unreal's wrapper without
     * an instance object goes by its struct's.
     */
    @Nullable
    static String typeName(GraphNode node) {
        StateTreeGraphSignature signature = signatureOf(node);
        if (signature == null) {
            return null;
        }
        if (!signature.settings().displayName.isEmpty()) {
            return signature.settings().displayName;
        }
        return StateTreeEditorBindings.toDisplayString(assetName(node.graph().ref()), false);
    }

    /**
     * What the editor says of a node's type under its name — Unreal's class tooltip, a Blueprint's Description in its Class
     * Settings: the graph's Tooltip; none without one.
     */
    @Nullable
    static StateTreeText typeTooltip(GraphNode node) {
        StateTreeGraphSignature signature = signatureOf(node);
        return signature == null || signature.settings().tooltip.isEmpty()
                ? null
                : StateTreeText.literal(signature.settings().tooltip);
    }

    /**
     * An asset's own name — {@code look_around} of {@code file(…/look_around.es_state_tree_node.nbt)}, as the editor names an
     * asset ({@code AssetLookup.displayName}), or of a bare {@code ns:folder/look_around}: the reference's last part, its file
     * type left off. Read off the string: a library's resource paths are the editor's classes, which a server has not.
     */
    static String assetName(String ref) {
        String path = ref;
        int open = ref.indexOf('(');
        if (open > 0 && ref.endsWith(")")) {
            path = ref.substring(open + 1, ref.length() - 1);
        }
        String name = path.substring(Math.max(path.lastIndexOf(':'), path.lastIndexOf('/')) + 1);
        if (name.endsWith(".nbt")) {
            name = name.substring(0, name.length() - ".nbt".length());
        }
        int dot = name.lastIndexOf('.');
        return dot > 0 && name.startsWith("es_", dot + 1) ? name.substring(0, dot) : name;
    }

    /**
     * What a node of the graph says it does — Unreal's wrapper {@code GetDescription}
     * ({@code StateTreeTaskBlueprintBase.cpp:211-223}, {@code StateTreeNodeBlueprintBase.cpp:137-161}): the graph's
     * Description, else what its Get Description answers for the node as edited ({@code context}); none when neither says
     * anything, and the editor goes by {@link #typeName}, as Unreal's falls back to the class's display name. Asked for rich
     * text, either is read as Unreal's rich text block reads it ({@link StateTreeText#markup}).
     */
    @Nullable
    static StateTreeText description(GraphNode node, @Nullable StateTreeNodeBase.DescriptionContext context) {
        CompoundTag payload = payloadOf(node.graph());
        StateTreeGraphSignature signature = StateTreeGraphSignature.of(payload);
        if (signature == null) {
            return null;
        }
        NodeFormatting formatting = context == null ? NodeFormatting.RICH_TEXT : context.formatting();
        if (!signature.settings().description.isEmpty()) {
            return written(signature.settings().description, formatting);
        }
        if (context == null
                || !signature.has(EsStateTreeNodes.GetDescription.class)
                || !(context.instanceData() instanceof StateTreePropertyBag data)) {
            return null;
        }
        StateTreeGraphNodeRun describer =
                describer(payload, signature, node.graph().ref());
        String said = describer == null ? "" : describer.describe(data, context);
        return said.isEmpty() ? null : written(said, formatting);
    }

    private static StateTreeText written(String words, NodeFormatting formatting) {
        return formatting == NodeFormatting.RICH_TEXT ? StateTreeText.markup(words) : StateTreeText.literal(words);
    }

    /** One run per payload that only ever answers Get Description — made once, as a description is asked every frame. */
    private static final Map<CompoundTag, StateTreeGraphNodeRun> DESCRIBERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    @Nullable
    private static StateTreeGraphNodeRun describer(
            CompoundTag payload, StateTreeGraphSignature signature, String sayAs) {
        synchronized (DESCRIBERS) {
            StateTreeGraphNodeRun known = DESCRIBERS.get(payload);
            if (known != null) {
                return known;
            }
            EsScriptRunner runner = EsScriptRunner.of(
                    StateTreeNodeGraphCodec.graphOf(payload), EsStateTreeNodeGraph.factory(signature.settings().base));
            if (runner == null) {
                return null;
            }
            StateTreeGraphNodeRun made = new StateTreeGraphNodeRun(runner, signature, sayAs);
            DESCRIBERS.put(payload, made);
            return made;
        }
    }

    /**
     * The node's graph checked as the tree compiles — set, found, of the node's kind, readable (ours: Unreal's editor cannot
     * make a wrapper without its class) — and its payload pinned as what the tree runs; false with the reason said when not.
     */
    static boolean compile(GraphNode node, StateTreeNodeTypes.Kind kind, StateTreeNodeBase.CompileContext context) {
        node.setCompiledPayload(null);
        if (node.graph() == null || node.graph().isEmpty()) {
            context.addValidationError("No graph is set: the node does nothing.");
            return false;
        }
        CompoundTag payload = payloadOf(node.graph());
        if (payload == null) {
            context.addValidationError("The graph '" + node.graph().ref() + "' cannot be found.");
            return false;
        }
        StateTreeNodeGraphSettings settings = StateTreeNodeGraphCodec.settingsOf(payload);
        if (settings.base != kind) {
            context.addValidationError(
                    "The graph '" + node.graph().ref() + "' is a " + settings.base + " graph, not a " + kind + " one.");
            return false;
        }
        if (StateTreeGraphSignature.of(payload) == null) {
            context.addValidationError("The graph '" + node.graph().ref() + "' cannot be read.");
            return false;
        }
        node.setCompiledPayload(payload);
        return true;
    }

    /** The signature of what the compiled node runs, or null for a node whose tree did not compile it. */
    @Nullable
    static StateTreeGraphSignature compiledSignature(GraphNode node) {
        return StateTreeGraphSignature.of(node.compiledPayload());
    }

    /**
     * The run kept with {@code instance} ({@link #existingRun}), made now if there is none; null when the compiled graph
     * cannot run. It goes when {@code instance} does, as Unreal's instance object does.
     */
    @Nullable
    static StateTreeGraphNodeRun runFor(GraphNode node, StateTreeNodeTypes.Kind kind, Object instance) {
        StateTreeGraphNodeRun run = existingRun(instance);
        if (run != null) {
            return run;
        }
        CompoundTag payload = node.compiledPayload();
        StateTreeGraphSignature signature = StateTreeGraphSignature.of(payload);
        if (payload == null || signature == null) {
            return null;
        }
        EsScriptRunner runner =
                EsScriptRunner.of(StateTreeNodeGraphCodec.graphOf(payload), EsStateTreeNodeGraph.factory(kind));
        if (runner == null) {
            WarnOnce.warn(
                    "state-tree-graph-unrunnable-" + node.graph().ref(),
                    "the state tree node graph '{}' could not" + " be made to run",
                    node.graph().ref());
            return null;
        }
        String sayAs = node.graph().ref();
        run = kind == StateTreeNodeTypes.Kind.TASK
                ? new StateTreeGraphNodeRun.TaskRun(runner, signature, sayAs)
                : new StateTreeGraphNodeRun(runner, signature, sayAs);
        if (instance instanceof StateTreePropertyBag bag) {
            bag.setAttachment(run);
        } else if (instance instanceof RunSlot slot) {
            slot.run = run;
        }
        return run;
    }

    /**
     * The run kept with {@code instance} — a task's or an evaluator's data, a condition's or a consideration's
     * {@link RunSlot} — or null for none yet.
     */
    @Nullable
    static StateTreeGraphNodeRun existingRun(@Nullable Object instance) {
        if (instance instanceof StateTreePropertyBag bag) {
            return bag.attachment() instanceof StateTreeGraphNodeRun run ? run : null;
        }
        return instance instanceof RunSlot slot ? slot.run : null;
    }

    // ---- components a graph's Context variables ask for (doc 52 §4.1.1, ruling 1) ----

    /** Whether {@code property} is a Context variable of a component's class — found on the owner, not bound. */
    static boolean findsContext(GraphNode node, String property) {
        // the compiled node asks what it was compiled with; one in an editor, what its graph says now
        StateTreeGraphSignature signature =
                node.compiledPayload() != null ? compiledSignature(node) : signatureOf(node);
        StateTreeGraphSignature.Variable variable = signature == null ? null : signature.variable(property);
        return variable != null && isComponentContext(variable);
    }

    /**
     * Whether the editor shows the Parameter {@code property} — Unreal's Blueprint node shows a variable whose usage is a
     * Parameter only when it is instance-editable, here its being shown in the tree; all of them while the graph cannot be read.
     */
    static boolean showsParameter(GraphNode node, String property) {
        StateTreeGraphSignature signature = signatureOf(node);
        StateTreeGraphSignature.Variable variable = signature == null ? null : signature.variable(property);
        return variable == null || variable.instanceEditable();
    }

    // ---- the node picker's entries (doc 52 §4.5) ----

    /**
     * The picker's entries for a node of {@code kind} made of a graph: one per graph of that kind in the library on the side
     * asking, but those whose settings keep them out of it — Unreal's picker lists each Blueprint class of the base, and a
     * Blueprint's "Generate Abstract Class" keeps it out ({@code ue-blueprint-nodes.md} §9.1). Each called what a node of it
     * goes by, filed under its graph's Category, a new one made by {@code make}.
     */
    static List<StateTreeNodeTypes.Entry> entries(
            StateTreeNodeTypes.Type type,
            StateTreeNodeTypes.Kind kind,
            Function<AssetRef, ? extends StateTreeNodeBase> make) {
        List<StateTreeNodeTypes.Entry> entries = new ArrayList<>();
        ESAssets library = library();
        for (String ref : library.refs(ESAssetKinds.STATE_TREE_NODE)) {
            CompoundTag payload = library.get(ESAssetKinds.STATE_TREE_NODE, ref);
            if (payload == null) {
                continue;
            }
            StateTreeNodeGraphSettings settings = StateTreeNodeGraphCodec.settingsOf(payload);
            if (settings.base != kind || settings.hidden) {
                continue;
            }
            AssetRef graph = AssetRef.of(ref);
            StateTreeNodeBase node = make.apply(graph);
            String name = node instanceof GraphNode made ? typeName(made) : null;
            List<String> category = new ArrayList<>();
            for (String level : settings.category.split("\\|")) {
                if (!level.isBlank()) {
                    category.add(level.trim());
                }
            }
            entries.add(new StateTreeNodeTypes.Entry(
                    type.id() + "@" + ref,
                    type,
                    StateTreeText.literal(name == null ? ref : name),
                    List.copyOf(category),
                    () -> make.apply(graph),
                    candidate -> candidate.getClass() == type.nodeClass()
                            && candidate instanceof GraphNode of
                            && graph.equals(of.graph())));
        }
        return entries;
    }

    /** The library on the side asking — the one deriving a tree, else the client's (an editor looking), else the server's. */
    private static ESAssets library() {
        ESAssets deriving = ESAssets.deriving();
        if (deriving != null) {
            return deriving;
        }
        ESAssets client = ESAssets.client();
        return client.refs(ESAssetKinds.STATE_TREE_NODE).isEmpty() ? ESAssets.server() : client;
    }

    /**
     * A Context variable of one kind of component — not of any component: the body has many, and which one it got would be
     * an accident of their order; that one is bound by hand, as Unreal's Context property that matches nothing.
     */
    private static boolean isComponentContext(StateTreeGraphSignature.Variable variable) {
        return variable.usage() == StateTreeProperty.Usage.CONTEXT
                && !variable.type().isContainer()
                && ESComponent.class.isAssignableFrom(variable.type().type())
                && variable.type().type() != ESComponent.class;
    }

    /**
     * Each component-typed Context variable asked for as external data — as a Java node's {@code link} asks
     * ({@code StateTreeComponentSchema}'s {@code CollectExternalData} finds it on the owner, or the tree does not start).
     */
    static Map<UUID, StateTreeLinker.Handle<?>> linkComponents(GraphNode node, StateTreeLinker linker) {
        StateTreeGraphSignature signature = compiledSignature(node);
        if (signature == null) {
            return Map.of();
        }
        Map<UUID, StateTreeLinker.Handle<?>> handles = new HashMap<>();
        for (StateTreeGraphSignature.Variable variable : signature.variables()) {
            if (isComponentContext(variable)) {
                handles.put(
                        variable.id(), linker.linkExternalData(variable.type().type()));
            }
        }
        return handles;
    }

    /** The components found into the node's data, before a call — unless a binding put something there. */
    static void fillComponents(
            Map<UUID, StateTreeLinker.Handle<?>> handles,
            StateTreeExecutionContext context,
            StateTreePropertyBag data) {
        for (Map.Entry<UUID, StateTreeLinker.Handle<?>> handle : handles.entrySet()) {
            StateTreePropertyBag.Entry entry = data.entry(handle.getKey());
            if (entry != null && entry.value() == null) {
                data.set(entry.name(), context.getExternalData(handle.getValue()));
            }
        }
    }
}
