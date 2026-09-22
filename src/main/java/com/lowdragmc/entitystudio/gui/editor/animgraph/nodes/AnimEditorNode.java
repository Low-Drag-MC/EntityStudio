package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import net.minecraft.network.chat.Component;

/**
 * Base class of every EntityStudio animation-graph editor node. Editor nodes are pure
 * definitions (ports + options) — no evaluation lives here; the compiler front-end translates
 * them to IR by {@link #irTypeId()} and the core back-end owns all semantics (design doc 07).
 */
public abstract class AnimEditorNode extends Node {

    /** The stable IR type id this node translates to (see core NodeTypeIds). */
    public abstract String irTypeId();

    /**
     * Option ids this node needs carried into the IR, whatever their type.
     *
     * <p>Declared here rather than in the front-end's switch because that switch has now silently
     * dropped three different nodes' options, and each time the resulting error accused the author
     * of something they had not done. A declaration that lives on the node cannot fall out of step
     * with the node.
     */
    public java.util.List<String> exportedOptions() {
        return java.util.List.of();
    }

    /**
     * The blueprint whose variable table this node's names resolve against, or {@code null} when
     * there is none yet.
     *
     * <p>Walks up the graph chain rather than requiring every subgraph to carry a pointer: a state
     * body or a transition rule is created reflectively in several places, and one of them would
     * eventually forget. Only the two roots are attached.
     *
     * <p>Null is a normal state, not a failure — during deserialization the nodes exist before the
     * variables do, and a node in a graph opened outside a blueprint has no table at all. Callers
     * must degrade rather than assume.
     */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint blueprint() {
        var model = getNodeModel();
        var graphModel = model == null ? null : model.getGraphModel();
        while (graphModel != null) {
            if (graphModel instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl custom
                    && custom.getGraph() instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.BlueprintOwned owned) {
                var blueprint = owned.blueprint();
                if (blueprint != null) {
                    return blueprint;
                }
            }
            graphModel = graphModel.getParentGraph();
        }
        return null;
    }

    /**
     * The declared type of the variable this node's {@code var} option names, or {@code null} when
     * the name resolves to nothing.
     */
    @org.jetbrains.annotations.Nullable
    protected com.lowdragmc.entitystudio.core.animgraph.ir.VarType variableType() {
        var blueprint = blueprint();
        if (blueprint == null) {
            return null;
        }
        var variable = blueprint.variable(readStringOption("var", ""));
        return variable == null ? null
                : com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint
                        .typeOf(variable);
    }

    @Override
    public Component getDisplayName() {
        var attribute = getClass().getAnnotation(NodeAttribute.class);
        return attribute == null ? Component.literal(getClass().getSimpleName())
                : Component.translatable(attribute.name());
    }

    /**
     * Writes {@link #getDisplayName()} back onto the node model, so a title that names one of the
     * node's settings follows that setting.
     *
     * <p>⚠️⚠️ <b>The model's title is a stored value, captured once</b>, when the node is created
     * ({@code CustomNodeModelImpl#initCustomNode}) — it is not a call back into the node. So a
     * title built from an option was right at the moment of the drop and stayed that way for ever
     * afterwards; the Linked Anim Layer and the Anim Dynamics node had one and neither ever showed
     * it. Now that every setting is a Details row, the title is the only thing on the node that
     * says <i>which</i> clip, cache or slot it is, so it has to keep up.
     *
     * <p>Called at the end of {@code onDefinePorts} by the nodes with such a title. LDLib2
     * re-defines a node whenever an option's value changes, which is exactly the moment.
     */
    protected void refreshTitle() {
        var model = getNodeModel();
        if (model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel node) {
            node.setTitle(getDisplayName());
        }
    }

    /**
     * The rig the blueprint's editor is previewing on, or {@code null} when this node's blueprint is
     * not open in one — so a bone field on the node can say when the name is not a bone the preview
     * has. Null is the ordinary case for a node built by a test or a fixture and degrades to a plain
     * text box, never to an error.
     */
    @org.jetbrains.annotations.Nullable
    protected com.lowdragmc.entitystudio.core.skeleton.Skeleton previewSkeleton() {
        var blueprint = blueprint();
        if (blueprint == null) {
            return null;
        }
        // ⚠️ Every open editor, not the one on screen: the question is which editor has THIS blueprint
        // open. Asking only the current one turned the other editor's bone fields into plain text
        // boxes — the documented no-preview fallback, so it said nothing about being wrong.
        for (var editor : com.lowdragmc.entitystudio.gui.editor.ESEditor.open()) {
            for (var view : editor.rootWindow.getAllViews()) {
                if (view instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView abp
                        && abp.blueprint() == blueprint) {
                    var driver = abp.previewDriver();
                    return driver == null ? null : driver.poseSkeleton();
                }
            }
        }
        return null;
    }

    /** Current option value with type coercion, falling back when missing (editor-value read). */
    public int readIntOption(String optionId, int fallback) {
        Object raw = rawOption(optionId);
        return raw instanceof Number number ? number.intValue() : fallback;
    }

    public String readStringOption(String optionId, String fallback) {
        Object raw = rawOption(optionId);
        return raw instanceof String s ? s : fallback;
    }

    public float readFloatOption(String optionId, float fallback) {
        Object raw = rawOption(optionId);
        return raw instanceof Number number ? number.floatValue() : fallback;
    }

    public boolean readBoolOption(String optionId, boolean fallback) {
        Object raw = rawOption(optionId);
        if (raw instanceof Boolean b) return b;
        if (raw instanceof Number number) return number.floatValue() != 0f;
        return fallback;
    }

    /**
     * A node option's stored value, or {@code null} when the node has no such option.
     *
     * <p>Public because the IR export copies options through: the readers above each coerce to ONE
     * type and fall back otherwise, which is right for a caller that knows what it wants and wrong
     * for a caller carrying a value it does not interpret. Going through
     * {@link #readStringOption} is what made {@link #exportedOptions()} String-only, and a number
     * declared there arrived in the IR as {@code ""}.
     */
    public Object rawOption(String optionId) {
        // ⚠️ Unwrapped. A setting an author may promote to a pin stores a PinnableValue — the value
        // AND whether it is pinned — and every reader here wants the value. Unwrapping in the one
        // place they all go through is what kept "clip" a String for the IR export, the compiler and
        // every caller that never heard of pinning. Ask rawPinnableOption for the mode.
        return PinnableValue.unwrap(rawPinnableOption(optionId));
    }

    /** The option's stored value with its pin mode intact — see {@link PinnableOptions}. */
    public Object rawPinnableOption(String optionId) {
        var option = getNodeOptionById(optionId);
        if (option == null) {
            return null;
        }
        return option.tryGetValue(Object.class).result().orElse(null);
    }

    /**
     * Writes a node option's embedded value and re-defines the node (dynamic ports follow
     * options). The read side is on the node instance; the write side has to go through the
     * MODEL, which is where the option's backing constant lives.
     */
    public static void writeOption(NodeModel model, String optionId, Object value) {
        writeOptions(model, java.util.Collections.singletonMap(optionId, value));
    }

    /**
     * Writes several options and re-defines the node <b>once</b>.
     *
     * <p>One call rather than a {@link #writeOption} each, for options that describe one thing
     * between them: a layered blend keeps its filters and its masks in two options, and re-defining
     * between the two writes would rebuild the ports from a filter list that had already grown and
     * a mask list that had not — a pin count neither option describes.
     */
    public static void writeOptions(NodeModel model, java.util.Map<String, Object> values) {
        setOptions(model, values);
        model.defineNode();
    }

    /**
     * Writes option values <b>without</b> re-defining the node.
     *
     * <p>For an edit that cannot change the ports — a bone's name, a mask's name. Re-defining is
     * what rebuilds the node element, and rebuilding it while the author is typing in one of its
     * fields takes the keyboard away after the first character.
     */
    public static void setOptions(NodeModel model, java.util.Map<String, Object> values) {
        java.util.Map<String, NodeOption> byId = new java.util.HashMap<>();
        for (NodeOption option : model.getNodeOptions()) {
            byId.put(option.id, option);
        }
        for (var entry : values.entrySet()) {
            NodeOption option = byId.get(entry.getKey());
            if (option == null) {
                throw new IllegalArgumentException("Unknown option: " + entry.getKey());
            }
            var constant = model.getInputConstantsById().get(option.portModel.getUniqueName());
            if (constant == null) {
                throw new IllegalStateException("No constant for option " + entry.getKey());
            }
            constant.setValue(entry.getValue());
        }
    }

}
