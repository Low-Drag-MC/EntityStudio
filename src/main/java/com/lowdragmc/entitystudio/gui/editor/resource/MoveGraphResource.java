package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphView;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.IVariable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResourceProviderContainer;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.IGraphReferenceResolver;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import java.lang.reflect.Type;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * An authored layered move: the library's shelf for a movement graph.
 *
 * <p>A {@link GraphResource}, so the editor comes with it: double-clicking one opens LDLib2's standard graph editor
 * (node library, variables panel, save-back) with no bespoke container. {@code ScriptResource} makes the same call:
 * an Animation Blueprint has a container of its own because it is a document with several graphs and a table beside
 * them; a movement graph is one graph, so the stock path is the right shape. That holds because the move's settings
 * live on its {@code Proposed Move} node rather than beside the graph.
 *
 * <p>The saved tag carries the compiled IR as well as the document. {@link #serializeGraphResource} writes three
 * segments, split as doc 07 §7 splits an Animation Blueprint:
 *
 * <ul>
 *   <li>{@code graph}: the editor's node models. Only the editor reads it.</li>
 *   <li>{@code ir}: the translated form. Only this is read at run time, which is what lets a dedicated server run an
 *       authored move at all: it has no editor and no node classes to deserialise one with.</li>
 *   <li>{@code variables}: what the graph declares, as the machine needs it: name, type, default, and whether it is
 *       state. See {@code MoveGraphAssetCompiler}.</li>
 * </ul>
 *
 * <p>A translation failure costs the {@code ir} segment and not the document, so a graph that does not compile can
 * still be opened and fixed; readers must tolerate it being absent.
 */
public class MoveGraphResource extends GraphResource<MoveGraph> {

    public static final MoveGraphResource INSTANCE = new MoveGraphResource();

    public static final String GRAPH_TAG = "graph";
    public static final String IR_TAG = "ir";
    public static final String VARIABLES_TAG = "variables";

    protected MoveGraphResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.MOVE_GRAPH;
    }

    @Override
    public String getName() {
        return "move_graph";
    }

    /** A new one arrives with its Proposed Move node already placed ({@link MoveGraph}). */
    @Override
    public MoveGraph createGraph() {
        return new MoveGraph();
    }

    /** The canvas marks the nodes the graph's last check complained about. */
    @Override
    public Supplier<? extends GraphView> getGraphViewFactory() {
        return MoveGraphView::new;
    }

    /**
     * The stock container, with the save made to write this resource's tag form.
     *
     * <p>Without this, Save writes the bare graph model ({@code GraphEditorView} serialises {@code graph.graphModel}
     * as the default tag form), and the asset comes back out of the library with no {@code ir} segment: the move stops
     * compiling and the only sign is one line in the log. {@code ScriptResource} stores the model and nothing else; a
     * resource that wraps it has to say so here. This is the hook {@code GraphResourceProviderContainer} names for
     * it, and it serves the dirty check as well as the save, which keeps the two in agreement.
     */
    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return RegisteredFolders.decorate(
                new GraphResourceProviderContainer<MoveGraph>(this, provider) {
                    {
                        // the built-in moves by their names (Jump To), in the panel and the picker, not es:jump_to
                        nameSupplier = RegisteredFolders.names(provider, nameSupplier);
                    }

                    @Override
                    protected GraphEditorView createEditorView() {
                        return new GraphEditorView(getGraphViewFactory()) {
                            @Override
                            public CompoundTag serializeGraph() {
                                return getGraph() instanceof MoveGraph move
                                        ? MoveGraphResource.this.serializeGraphResource(move)
                                        : super.serializeGraph();
                            }
                        };
                    }
                }.setUiSupplier(path -> new UIElement()
                        .layout(layout -> {
                            layout.widthPercent(100);
                            layout.heightPercent(100);
                        })
                        .style(style -> style.backgroundTexture(ESIcons.MOVE_GRAPH_BG))));
    }

    @Override
    public CompoundTag serializeGraphResource(MoveGraph graph) {
        CompoundTag root = new CompoundTag();
        root.put(GRAPH_TAG, graph.graphModel.serializeNBT(Platform.getFrozenRegistry()));
        IRGraph ir = AnimGraphFrontend.translateStandalone(graph.graphModel, MoveGraph.IR_TYPE);
        root.put(IR_TAG, AnimGraphIRCodec.write(ir));
        root.put(VARIABLES_TAG, variablesOf(graph, ir));
        return root;
    }

    @Override
    public MoveGraph deserializeGraphResource(CompoundTag tag, @Nullable IGraphReferenceResolver resolver) {
        // false: the saved graph brings its own Proposed Move, and a second would be a second proposal, which the
        // compiler refuses, on a document nobody touched
        MoveGraph graph = new MoveGraph(false);
        // Before and after, as the base class does and for its reason: a nested subgraph wants the resolver during
        // the load, a sibling reference only resolves once the model is whole. Dropping it costs every reference in
        // the graph, which the editor shows as a node with no ports rather than as a load that went wrong.
        graph.graphModel.setReferenceResolver(resolver);
        if (tag.get(GRAPH_TAG) instanceof CompoundTag graphTag) {
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), graphTag);
        }
        graph.graphModel.setReferenceResolver(resolver);
        graph.restoreFixedNodesAfterDeserialize();
        return graph;
    }

    /**
     * Which of a graph's variables are state: the single rule, here rather than repeated at each caller.
     *
     * <p>A variable is state if something writes it: a {@code Set State} or {@code Initial State} node names it.
     * There is no flag to set and none to get wrong: a parameter is a slot nothing writes and a state variable is one
     * {@code Generate Move} answers with, so the graph already says which is which by its shape. Anything that asks a
     * second way can disagree with the asset the game actually loads, which is why {@code MoveGraphDocument} asks
     * this.
     */
    public static Set<String> stateVariablesOf(IRGraph ir) {
        Set<String> written = new HashSet<>();
        for (IRNode node : ir.nodes()) {
            if (NodeTypeIds.MOVE_SET_STATE.equals(node.typeId())
                    || NodeTypeIds.MOVE_INITIAL_STATE.equals(node.typeId())) {
                written.add(node.stringOption("var", ""));
            }
        }
        return written;
    }

    /** What the graph declares, flattened for the runtime. */
    public static ListTag variablesOf(MoveGraph graph, IRGraph ir) {
        Set<String> written = stateVariablesOf(ir);
        ListTag declared = new ListTag();
        for (var variable : graph.getVariables()) {
            VarType type = varTypeOf(variable.getDataType());
            if (type == null) {
                // a type the movement machine cannot carry (it runs on floats). The graph reading such a variable
                // reports it as unknown by name, which is the useful message.
                continue;
            }
            CompoundTag tag = new CompoundTag();
            String name = variable.getName();
            tag.putString("name", name);
            tag.putString("type", type.id());
            tag.putBoolean("state", written.contains(name));
            tag.put("defaults", defaultsOf(variable, type));
            declared.add(tag);
        }
        return declared;
    }

    /**
     * A declared variable's default, flattened to one float per slot. Read rather than assumed to be zero: it is the
     * value {@code CompiledMoveGraph.newParameters} hands a fresh activation, so a move queued without overriding a
     * parameter the author gave a value to would otherwise do nothing.
     */
    private static ListTag defaultsOf(IVariable variable, VarType type) {
        ListTag defaults = new ListTag();
        Object value = variable.tryGetDefaultValue(Object.class).result().orElse(null);
        if (type == VarType.VECTOR) {
            Vector3f vector = value instanceof Vector3f declared ? declared : new Vector3f();
            defaults.add(FloatTag.valueOf(vector.x));
            defaults.add(FloatTag.valueOf(vector.y));
            defaults.add(FloatTag.valueOf(vector.z));
            return defaults;
        }
        float scalar =
                value instanceof Number number ? number.floatValue() : value instanceof Boolean flag && flag ? 1f : 0f;
        defaults.add(FloatTag.valueOf(scalar));
        return defaults;
    }

    /**
     * The movement machine's type for one the toolkit declared. Null for anything else, and that is the whole type
     * rule: {@code ExprProgram} runs on floats, so a variable that is not a number, a flag or a vector cannot be
     * carried. {@link MoveGraph#getSupportTypes} keeps those from being declarable; this is the second gate, for an
     * asset that came from somewhere else.
     */
    @Nullable
    private static VarType varTypeOf(Type declared) {
        if (declared == Float.class || declared == float.class) {
            return VarType.FLOAT;
        }
        if (declared == Integer.class || declared == int.class) {
            return VarType.INT;
        }
        if (declared == Boolean.class || declared == boolean.class) {
            return VarType.BOOL;
        }
        if (declared == Vector3f.class) {
            return VarType.VECTOR;
        }
        return null;
    }
}
