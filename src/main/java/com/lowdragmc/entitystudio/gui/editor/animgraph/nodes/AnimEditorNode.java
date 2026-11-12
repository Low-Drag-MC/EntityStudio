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
     * ⭐⭐⭐ <b>The documentation panel beside a selected node, assembled the way the blueprint
     * editor's is</b> — {@code KilaGraph.NodeDescriptions}, which is deliberately graph-agnostic:
     * the shader graph and the blueprint both route here, and now so does every node of ours.
     *
     * <p>Everything comes from lang keys under {@code kg.node.<node id>}, so a node is documented
     * by adding text and nothing else:
     *
     * <table>
     *   <tr><td>{@code .tooltip}</td><td>the summary line — also the hover tooltip</td></tr>
     *   <tr><td>{@code .desc.1} … {@code .N}</td><td>body paragraphs</td></tr>
     *   <tr><td>{@code .in.<port>} / {@code .out.<port>}</td><td>one line per pin, with its type chip</td></tr>
     *   <tr><td>{@code .option.<id>.tooltip}</td><td>a row's meaning, and {@code .<value>} for a choice</td></tr>
     *   <tr><td>{@code .example.1} … {@code .N}</td><td>a worked example</td></tr>
     *   <tr><td>{@code .note.1} … {@code .N}</td><td>caveats, drawn as warnings</td></tr>
     * </table>
     *
     * <p>⚠️⚠️⚠️ <b>What this replaced was a bare wrapped paragraph on five nodes out of sixty-one</b>
     * — a hand-rolled {@code TextElement} in {@code MoveResultEditorNodes}, with every other node in
     * the animation blueprint, the transition rules and the movement graph showing nothing at all.
     * The panel was not missing because nobody had written the text; it was missing because each
     * node had to build its own UI to have any, and fifty-six of them reasonably did not. Routing
     * the base class at the shared builder turns "document a node" into "write a lang entry", which
     * is the only version of it that gets done.
     *
     * <p>⚠️ Returns null for a node with no keys at all, which keeps the side panel collapsed rather
     * than showing an empty header. That is {@code NodeDescriptions}' own rule and it is why this
     * could be switched on for everything before the text existed for everything.
     */
    @Override
    public com.lowdragmc.lowdraglib2.gui.ui.UIElement createDescriptionUI() {
        return com.lowdragmc.kilagraph.graph.util.NodeDescriptions.build(this);
    }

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

    /** The settings tables this node's options come from — each registers itself on construction. */
    final java.util.List<SettingsRows> tables = new java.util.ArrayList<>();

    /**
     * Whether this option is one of a settings table's that can never be a pin — a field without
     * Unreal's pin metadata, or a category header. The table's field carries the decision, as
     * Unreal's property does (see {@code SettingsOptions#isPinnable}).
     */
    public boolean isUnpinnableTableOption(String optionId) {
        for (SettingsRows table : tables) {
            if (table.isUnpinnable(optionId)) {
                return true;
            }
        }
        return false;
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
                    && custom.getGraph()
                            instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.BlueprintOwned owned) {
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
        return variable == null
                ? null
                : com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint.typeOf(variable);
    }

    @Override
    public Component getDisplayName() {
        var attribute = getClass().getAnnotation(NodeAttribute.class);
        return attribute == null
                ? Component.literal(getClass().getSimpleName())
                : Component.translatable(attribute.name());
    }

    /**
     * Writes {@link #getDisplayName()} back onto the node model, so a title that names one of the
     * node's settings follows that setting.
     *
     * <p>⚠️⚠️ <b>The model's title is a stored value captured once</b>
     * ({@code CustomNodeModelImpl#initCustomNode}), not a call back into the node — so a title built
     * from an option was right at the moment of the drop and never again. The Linked Anim Layer and
     * the Anim Dynamics node both had one and neither ever showed it. With every setting in the
     * Details, the title is the only thing on the node saying which clip or slot it is.
     *
     * <p>Called at the end of {@code onDefinePorts}: LDLib2 re-defines a node whenever an option's
     * value changes, which is exactly the moment.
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
        var driver = previewDriver();
        return driver == null ? null : driver.poseSkeleton();
    }

    /**
     * The live evaluation behind the blueprint's preview, or {@code null} outside an open editor —
     * what a node's readout of "where is this bone right now" reads. Same route and same nulls as
     * {@link #previewSkeleton()}.
     */
    @org.jetbrains.annotations.Nullable
    protected com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance previewInstance() {
        var blueprint = blueprint();
        var debugged = blueprint == null
                ? null
                : com.lowdragmc.entitystudio.gui.editor.animgraph.AnimDebugSource.forBlueprint(blueprint);
        if (debugged != null) {
            // which instance, not just which component: a debugger can be on a linked layer's
            return debugged.debugInstance();
        }
        var driver = previewDriver();
        return driver == null ? null : driver.instance();
    }

    /**
     * The component this node's blueprint is being debugged on: a debugger window's body when the
     * document is the debugger's, else the preview viewport's, when this node's blueprint is open in one.
     */
    @org.jetbrains.annotations.Nullable
    private com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent previewDriver() {
        var blueprint = blueprint();
        if (blueprint == null) {
            return null;
        }
        var debugged = com.lowdragmc.entitystudio.gui.editor.animgraph.AnimDebugSource.forBlueprint(blueprint);
        if (debugged != null) {
            return debugged.debugComponent();
        }
        // ⚠️ Every open editor, not the one on screen: the question is which editor has THIS blueprint
        // open. Asking only the current one turned the other editor's bone fields into plain text
        // boxes — the documented no-preview fallback, so it said nothing about being wrong.
        for (var editor : com.lowdragmc.entitystudio.gui.editor.ESEditor.open()) {
            for (var view : editor.rootWindow.getAllViews()) {
                if (view instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView abp
                        && abp.blueprint() == blueprint) {
                    return abp.previewDriver();
                }
            }
        }
        return null;
    }

    /**
     * A bone this node names: the option it is written in, the option's label, and the name — what
     * the rig check ({@code RigValidation}) reads to say "this rig has no such bone" on the node.
     */
    public record BoneRef(String optionId, String label, String bone) {}

    /** Every bone this node names, blanks included (the check skips them). Empty for a node naming none. */
    public java.util.List<BoneRef> boneReferences() {
        return java.util.List.of();
    }

    /** Current option value with type coercion, falling back when missing (editor-value read). */
    public int readIntOption(String optionId, int fallback) {
        Object raw = rawOption(optionId);
        return raw instanceof Number number ? number.intValue() : fallback;
    }

    /**
     * A bone-valued option's name, or {@code ""} when it is unset.
     *
     * <p>Here rather than copied into every node that has a bone on its body: nine of them had the
     * identical three-line body, and a tenth would have made it ten.
     */
    public String boneOption(String optionId) {
        return rawOption(optionId) instanceof com.lowdragmc.entitystudio.core.skeleton.BoneName bone ? bone.name() : "";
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
        // ⚠️ Unwrapped: a pinnable setting stores the value AND its mode, and every reader here
        // wants the value. Unwrapping in the one place they share is what kept "clip" a String for
        // the IR export and every caller that never heard of pinning. rawPinnableOption has the mode.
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
