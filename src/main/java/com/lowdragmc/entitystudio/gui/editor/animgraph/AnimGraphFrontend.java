package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.VariableNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * The compiler front-end: a purely mechanical translation of the edit-time graph model into
 * {@link IRGraph} (design doc 07 §3.1). No validation happens here — the core back-end owns
 * every semantic check. Unknown node models (placemats, sticky notes, foreign nodes) are
 * simply skipped; wires touching skipped nodes are dropped with them.
 *
 * <p>State machine subgraphs join in with the state-machine editor nodes (v1a task 7).
 * The unit of translation is the {@link AnimationBlueprint}, not a graph: variables are a
 * blueprint-level concept (design doc 14), graphs only reference them by name.
 */
public final class AnimGraphFrontend {

    private AnimGraphFrontend() {}

    /**
     * The blueprint IS the compilation unit: its variable table becomes the IR's root
     * {@code variables} segment and its Main Anim Graph the IR root (design doc 14 §2.4).
     */
    public static IRGraph translate(AnimationBlueprint blueprint) {
        // The Event Graph is deliberately absent: it is a KilaGraph blueprint, stored as its own
        // asset segment and executed by KilaGraph's interpreter. The IR is the pose graph's
        // compiled form and nothing else — which is what it was before the Event Graph was
        // squeezed into a reserved nested key.
        IRGraph main = translateModel(blueprint.mainGraph().graphModel, IRGraph.ANIMGRAPH, blueprint);
        if (blueprint.layers().isEmpty()) {
            return main;
        }
        // Animation layers ride along as signature + body, the bodies keyed by layer name in the
        // same nested map state machines already use. Blueprint-level like the variable table, so
        // only the root graph carries them.
        List<com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer> signatures = new ArrayList<>();
        Map<String, IRGraph> nested = new java.util.HashMap<>(main.nested());
        for (var layer : blueprint.layers()) {
            signatures.add(layer.signature());
            nested.put(IRGraph.layerKey(layer.name()), translateModel(layer.graph().graphModel, IRGraph.LAYER, null));
        }
        return new IRGraph(
                main.irVersion(),
                main.graphType(),
                main.nodes(),
                main.wires(),
                main.variables(),
                nested,
                main.rootMotionMode(),
                signatures);
    }

    /**
     * <b>A graph that is not a blueprint's</b> — a movement graph, which is its own compilation
     * unit and carries no pose graph at all.
     *
     * <p>Here rather than in a second front-end because the translation is the same translation:
     * an {@link AnimEditorNode} declares its IR type and the options it needs carried, its unwired
     * pins become literals, and the wires come across as they are. What differs is only what the
     * result is then compiled <i>by</i> — {@code MoveGraphCompiler} rather than
     * {@code AnimGraphCompiler} — and the variable table, which a movement graph's asset owns.
     */
    public static IRGraph translateStandalone(GraphModel model, String graphType) {
        return translateModel(model, graphType, null);
    }

    /** {@code root} is non-null only for the blueprint's Main Anim Graph — nested bodies (state
     *  machines, state bodies, transition rules) never carry a variable table of their own. */
    private static IRGraph translateModel(GraphModel model, String graphType, @Nullable AnimationBlueprint root) {
        List<IRNode> nodes = new ArrayList<>();
        Map<String, IRGraph> nested = new java.util.HashMap<>();
        Set<UUID> translated = new HashSet<>();
        for (AbstractNodeModel nodeModel : model.getNodeModels()) {
            if (nodeModel == null) {
                continue;
            }
            // subgraph-backed nodes: translate the node plus its nested graph (keyed by node uuid)
            if (nodeModel instanceof StateMachineNodeModel smNode) {
                // its title travels so a debugger can say which machine is in which state
                String machineName = smNode.getTitle() == null
                        ? "State Machine"
                        : smNode.getTitle().getString();
                nodes.add(new IRNode(smNode.getUid(), "anim.state_machine", Map.of("name", machineName)));
                translated.add(smNode.getUid());
                GraphModel inner = smNode.getSubgraphModel();
                if (inner != null) {
                    nested.put(smNode.getUid().toString(), translateModel(inner, IRGraph.STATE_MACHINE, null));
                }
                continue;
            }
            if (nodeModel instanceof StateNodeModel stateNode) {
                String name = stateNode.getTitle() == null
                        ? "State"
                        : stateNode.getTitle().getString();
                nodes.add(new IRNode(
                        stateNode.getUid(),
                        "sm.state",
                        Map.of(
                                "name",
                                name,
                                "enteredNotify",
                                stateNode.enteredNotify(),
                                "leftNotify",
                                stateNode.leftNotify(),
                                "fullyBlendedNotify",
                                stateNode.fullyBlendedNotify())));
                translated.add(stateNode.getUid());
                GraphModel body = stateNode.getSubgraphModel();
                if (body != null) {
                    nested.put(stateNode.getUid().toString(), translateModel(body, IRGraph.ANIMGRAPH, null));
                }
                continue;
            }
            IRNode node = translateNode(nodeModel);
            if (node != null) {
                nodes.add(node);
                translated.add(node.id());
            }
        }
        List<IRWire> wires = new ArrayList<>();
        for (WireModel wire : model.getWireModels()) {
            if (wire == null) {
                continue; // deleting a wire leaves a null hole in the model's wire list
            }
            var from = wire.getFromPort();
            var to = wire.getToPort();
            if (from == null || to == null || from.getNodeModel() == null || to.getNodeModel() == null) {
                continue;
            }
            UUID fromNode = from.getNodeModel().getUid();
            UUID toNode = to.getNodeModel().getUid();
            if (!translated.contains(fromNode) || !translated.contains(toNode)) {
                continue;
            }
            // A wire parked on a type-conflict placeholder carries a port id with the framework's
            // "!missing" suffix. It never came up before because no node's ports could change type;
            // a Linked Anim Layer node's pose pins come from its layer's signature, so they can.
            // Emitted as-is the compiler would look for a port nobody named, and report the input
            // as unconnected while the editor still draws the wire.
            if (isParkedPort(from.getPortId()) || isParkedPort(to.getPortId())) {
                continue;
            }
            // state→state wires are transitions: attach rule graph + attrs from its Result node
            if (model instanceof AnimStateMachineGraphModel smModel
                    && from.getNodeModel() instanceof StateNodeModel
                    && to.getNodeModel() instanceof StateNodeModel) {
                GraphModel ruleModel = smModel.ruleGraphFor(wire.getUid());
                if (ruleModel != null) {
                    String key = "rule-" + wire.getUid();
                    nested.put(key, translateModel(ruleModel, IRGraph.TRANSITION_RULE, null));
                    wires.add(new IRWire(
                            fromNode, from.getPortId(), toNode, to.getPortId(), transitionAttrs(ruleModel), key));
                    continue;
                }
            }
            wires.add(new IRWire(fromNode, from.getPortId(), toNode, to.getPortId()));
        }
        List<IRVariable> variables = new ArrayList<>();
        if (root != null) {
            for (var variable : root.variables()) {
                // The declaration's default is a typed Constant — a Vector3f, a Boolean — and the
                // IR wants the float components the parameter block is laid out with. One converter,
                // so "what does this variable start at" has one answer.
                com.lowdragmc.entitystudio.core.animgraph.ir.VarType type =
                        com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint.typeOf(variable);
                // ⚠️ A reference's default is an asset PATH, not a number — the blackboard's own
                // picker writes it into the same initialization constant a float default lives in,
                // and it has to travel or the variable arrives in the running graph pointing at
                // nothing. See IRVariable.
                variables.add(
                        type.isReference()
                                ? IRVariable.reference(
                                        variable.getName(),
                                        type,
                                        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults.readReference(
                                                variable))
                                : new IRVariable(
                                        variable.getName(),
                                        type,
                                        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults.read(
                                                variable, type)));
            }
        }
        // root motion mode is blueprint-level, exactly like the variable table: only the Main Anim
        // Graph carries the document's value, nested bodies get the default and never consult it
        return new IRGraph(
                IRGraph.CURRENT_VERSION,
                graphType,
                nodes,
                wires,
                variables,
                nested,
                root == null
                        ? com.lowdragmc.entitystudio.core.animgraph.RootMotionMode.DEFAULT
                        : root.rootMotionMode());
    }

    /** Whether a port id is LDLib2's type-conflict placeholder rather than a real port. */
    private static boolean isParkedPort(String portId) {
        return portId != null
                && portId.endsWith(com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel.TYPE_CONFLICT_SUFFIX);
    }

    /** Transition attrs live as options on the rule graph's fixed Result node (design doc 06 §6.1). */
    private static Map<String, Object> transitionAttrs(GraphModel ruleModel) {
        for (AbstractNodeModel nodeModel : ruleModel.getNodeModels()) {
            if (nodeModel instanceof ICustomNodeModel custom
                    && custom.getNode()
                            instanceof
                            com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode result) {
                Map<String, Object> attrs = new LinkedHashMap<>();
                attrs.put("duration", result.readFloatOption("duration", 0.2f));
                attrs.put("hasExitTime", result.readBoolOption("hasExitTime", false));
                attrs.put("exitTime", result.readFloatOption("exitTime", 0.9f));
                attrs.put("priority", result.readIntOption("priority", 0));
                attrs.put("blendProfile", result.readStringOption("blendProfile", ""));
                attrs.put(
                        "blendMode",
                        result.readStringOption(
                                "blendMode", com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.DEFAULT.name()));
                attrs.put("curve", result.readStringOption("curve", ""));
                attrs.put("disabled", result.readBoolOption("disabled", false));
                attrs.put("minTimeBeforeReentry", result.readFloatOption("minTimeBeforeReentry", -1f));
                attrs.put("startNotify", result.readStringOption("startNotify", ""));
                attrs.put("endNotify", result.readStringOption("endNotify", ""));
                attrs.put("interruptNotify", result.readStringOption("interruptNotify", ""));
                return attrs;
            }
        }
        return Map.of();
    }

    private static IRNode translateNode(AbstractNodeModel model) {
        if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimEditorNode editorNode) {
            Map<String, Object> options = new LinkedHashMap<>();
            collectExplicitOptions(editorNode, options);
            if (model instanceof NodeModel nodeModel) {
                collectPinConstants(nodeModel, options);
                applyPinnedSettings(editorNode, options);
            }
            return new IRNode(model.getUid(), editorNode.irTypeId(), options);
        }
        // framework variable node (no longer creatable — the blackboard is retired — but a stale
        // one must still translate so the compiler can report it as an unknown variable)
        if (model instanceof VariableNodeModel variableNode) {
            var declaration = variableNode.getDeclarationModel();
            if (declaration != null) {
                return new IRNode(model.getUid(), "var.get", Map.of("var", declaration.getName()));
            }
        }
        return null;
    }

    /**
     * Copies a node's authored options into the IR.
     *
     * <p>Two sources, and the second one exists because the first kept failing. The switch below is
     * a whitelist that has to stay in step with the node classes, and three times now a new node's
     * options were silently dropped — the compiler then reports something that reads like an
     * authoring mistake ("unknown variable ''", "unknown function ''") while the real fault is
     * here, in the translation. So a node may instead declare its own
     * {@link AnimEditorNode#exportedOptions()}, which cannot be forgotten from a distance: the
     * declaration sits on the node that needs it.
     *
     * <p>New nodes should use that. The switch stays for the ones that predate it and for the cases
     * that do more than copy a value (layer filters, sync groups).
     */
    private static void collectExplicitOptions(AnimEditorNode node, Map<String, Object> options) {
        switch (node.irTypeId()) {
            case "anim.sequence_player" -> {
                options.put("clip", node.readStringOption("clip", ""));
                options.put("loop", node.readStringOption("loop", "UseClip"));
                options.put("startPosition", node.readFloatOption("startPosition", 0f));
                putSyncOptions(node, options);
            }
            case "anim.blend_space" -> {
                options.put("blendSpace", node.readStringOption("blendSpace", ""));
                putSyncOptions(node, options);
            }
            case "anim.layered_blend_per_bone" -> {
                // ⚠️ The count is asked of the node, not read from an option. The editor node has no
                // layer-count option — its layers are a list and the length is the count, the way
                // Unreal's three arrays are. The IR still carries a number because by then it IS
                // just an array length, and the compiler wants it before it walks the pins.
                int layers = node
                                instanceof
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode
                                        layered
                        ? layered.layerCount()
                        : 1;
                options.put("layers", layers);
                String blendMode = node.readStringOption(
                        "blendMode",
                        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode
                                .MODE_BRANCH_FILTER);
                options.put("blendMode", blendMode);
                // BOTH are carried, whichever mode is selected. The compiler reads only the one the
                // mode names, and keeping the other means flipping the mode back does not silently
                // discard a filter or a set of masks the author spent time on.
                parseFilters(node.readStringOption("filters", ""), layers, options);
                putMaskRefs(node.readStringOption("masks", ""), layers, options);
            }
            case "var.get" -> options.put("var", node.readStringOption("var", ""));
            // anim.blend_bool / anim.blend_int: their exportedOptions() — every pose's blend time and the settings
            case "anim.save_cached_pose", "anim.use_cached_pose" ->
                options.put("name", node.readStringOption("name", ""));
            // in this switch and not in exportedOptions(): the name comes from the node, not from
            // the option, because a layer can be selected by index and resolved to its name
            case "anim.linked_anim_layer" ->
                options.put(
                        "layer",
                        node
                                        instanceof
                                        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode
                                                linked
                                ? linked.layerName()
                                : node.readStringOption("layer", ""));
            case "anim.layer_input_pose" -> {
                // resolved here rather than stored: the graph references the input by NAME, but the
                // compiled node addresses it positionally, so a rename never has to touch the IR
                int index = node
                                instanceof
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode input
                        ? input.inputIndex()
                        : 0;
                options.put("index", index);
            }
            default -> {}
        }
        // whatever the node itself says it needs — the path that cannot be forgotten
        for (String optionId : node.exportedOptions()) {
            options.putIfAbsent(optionId, exported(node.rawOption(optionId)));
        }
    }

    /**
     * Copies a node option's stored value into the IR, narrowed to what {@link IRNode} can carry.
     *
     * <p>⚠️ This route used to run through {@code readStringOption}, which returns its fallback for
     * anything that is not a String — so a node that declared a NUMBER in {@code exportedOptions()}
     * had it arrive as {@code ""} and the compiler quietly used its own default. The physics bone
     * node's cone angle, stiffness, damping and gravity all went that way: every value an author
     * typed was discarded, the solver ran on defaults, and nothing about that is visible from
     * outside — the tail still moves, just not the way it was authored to.
     *
     * <p>An unrecognised type becomes its {@code toString()} rather than nothing, because a value
     * the IR has no slot for is still better read as text than silently replaced by a default.
     */
    private static Object exported(@Nullable Object raw) {
        if (raw == null) {
            return "";
        }
        if (raw instanceof String
                || raw instanceof Integer
                || raw instanceof Float
                || raw instanceof Boolean
                || raw instanceof int[]
                || raw instanceof float[]
                || raw instanceof String[]) {
            return raw;
        }
        if (raw instanceof Number number) {
            return number.floatValue();
        }
        if (raw instanceof Enum<?> constant) {
            return constant.name();
        }
        if (raw instanceof org.joml.Vector3f vector) {
            return new float[] {vector.x, vector.y, vector.z}; // the IR carries a vector as its components
        }
        if (raw instanceof com.lowdragmc.entitystudio.core.skeleton.BoneName bone) {
            return bone.name(); // the compiler reads a bone by its name
        }
        return raw.toString();
    }

    /**
     * Parses the layered-blend {@code filters} option — layers ';'-separated, entries
     * {@code bone:depth} ','-separated — into the IR's per-layer bone/depth arrays.
     */
    /** Sync group + role, shared by every node that can join a group (design doc 06 §7). */
    private static void putSyncOptions(AnimEditorNode node, Map<String, Object> options) {
        options.put("syncGroup", node.readStringOption("syncGroup", ""));
        options.put("syncRole", node.readStringOption("syncRole", "CAN_BE_LEADER"));
    }

    /**
     * Unpacks the {@code masks} option — one asset reference per layer, {@code '\n'}-separated — into
     * the IR's per-layer keys, so the compiler reads a mask exactly the way it reads a filter.
     *
     * <p>A layer with no reference gets {@code ""} rather than nothing, so the compiler can tell
     * "this layer has no mask" (which it warns about) from "this graph predates masks entirely".
     */
    private static void putMaskRefs(String masks, int layers, Map<String, Object> options) {
        String[] parts = masks.isEmpty() ? new String[0] : masks.split("\n", -1);
        for (int i = 0; i < layers; i++) {
            options.put("layer" + i + ".mask", i < parts.length ? parts[i] : "");
        }
    }

    /**
     * Unpacks the {@code filters} option into the IR's per-layer bone and depth arrays.
     *
     * <p>⚠️ The grammar itself lives in {@link BranchFilters} and not here. It used to be parsed
     * inline, which made this the only reader — so the details pane could only offer a text field to
     * type it into, and the rig check had to be a second parser.
     */
    private static void parseFilters(String filters, int layers, Map<String, Object> options) {
        for (int i = 0; i < layers; i++) {
            // named(): a row the author added and has not filled in yet is a row, not a bone
            List<BranchFilters.Entry> entries = BranchFilters.named(BranchFilters.entriesAt(filters, i));
            String[] bones = new String[entries.size()];
            int[] depths = new int[entries.size()];
            for (int e = 0; e < entries.size(); e++) {
                bones[e] = entries.get(e).bone();
                depths[e] = entries.get(e).depth();
            }
            options.put("layer" + i + ".bones", bones);
            options.put("layer" + i + ".depths", depths);
        }
    }

    /** Unconnected-pin embedded constants → {@code pin.<portId>} options (the back-end's fallbacks). */
    private static void collectPinConstants(NodeModel nodeModel, Map<String, Object> options) {
        for (Map.Entry<String, Constant> entry :
                nodeModel.getInputConstantsById().entrySet()) {
            Object value = safeConstantValue(entry.getValue());
            String key = "pin." + entry.getKey();
            if (value instanceof Float f) {
                options.putIfAbsent(key, f);
            } else if (value instanceof Double d) {
                options.putIfAbsent(key, (float) (double) d);
            } else if (value instanceof Integer i) {
                options.putIfAbsent(key, i);
            } else if (value instanceof Boolean b) {
                options.putIfAbsent(key, b);
            } else if (value instanceof org.joml.Vector3f v) {
                // a vector pin's default — a Modify Bone's translation, an IK's effector — as the
                // three floats the IR carries a vector as (see `exported`)
                options.putIfAbsent(key, new float[] {v.x, v.y, v.z});
            } else if (value instanceof String s) {
                // ⚠️ Strings carry too, and they did not until settings could be pinned. An asset
                // reference IS a string here (see SequencePlayerEditorNode's clip), so a pinned
                // Sequence whose value the author typed into the PORT — which is the only place it
                // can be typed once it is a port — had nowhere to travel and compiled to "".
                options.putIfAbsent(key, s);
            }
        }
    }

    /**
     * Lets a pinned setting's PORT value stand in for the option it was promoted from.
     *
     * <p>⚠️⚠️ The option is still the source while the setting is not pinned, and still holds the
     * last value afterwards — see {@code PinnableOptions}. What changes on pinning is only where an
     * author can type: the Details row is gone and the port's default is the control. So this
     * overwrites the option with the port's value, and only for settings that are actually pinned.
     *
     * <p>⚠️ Unwired only. A pinned port with a wire is driven by the graph, and what the IR gets
     * then is the wire — handled by the compiler, not here.
     */
    private static void applyPinnedSettings(AnimEditorNode node, Map<String, Object> options) {
        for (String optionId : List.copyOf(options.keySet())) {
            if (optionId.startsWith("pin.")) {
                continue;
            }
            if (!com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.PinnableOptions.isPinned(node, optionId)) {
                continue;
            }
            Object pinned = options.get("pin." + optionId);
            // ⚠️ Same shape only. A setting whose PIN type differs from its own — the Sequence
            // Player's Loop, a three-way string that pins as a boolean — must keep its own value
            // here, or the compiler reads a Boolean through stringOption and silently gets the
            // fallback. Those settings read "pin.<id>" themselves, which is still right there.
            Object current = options.get(optionId);
            if (pinned != null && (current == null || current.getClass() == pinned.getClass())) {
                options.put(optionId, pinned);
            }
        }
    }

    /**
     * A constant's value, or null when it has none. Pose-typed ports (and other types without
     * a registered default) carry a Constant whose value is null — Mojang's
     * {@code DataResult.Success.result()} then throws NPE via {@code Optional.of(null)},
     * so the read has to be defensive.
     */
    private static Object safeConstantValue(Constant constant) {
        if (constant == null) {
            return null;
        }
        try {
            return constant.tryGetValue(Object.class).result().orElse(null);
        } catch (Exception e) {
            return null;
        }
    }
}
