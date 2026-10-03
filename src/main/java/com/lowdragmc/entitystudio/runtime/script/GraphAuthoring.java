package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.MemberStruct;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * Building a graph in code, through the same model the editor's own mouse goes through.
 *
 * <p>Four operations — add a node, set an option, set an unwired port's constant, join two ports —
 * and every one of them routes into {@code CustomGraphModelImpl} rather than constructing anything
 * directly. That matters more than it looks: options define ports, so a node whose option was
 * written around the model has ports that do not exist yet, and the wire that should have failed
 * loudly instead lands on a stale port and is dropped at save time.
 *
 * <p>Lifted out of the GameTest helpers, which had it first. It is production code now because
 * {@code gui.editor.example} authors a shipping asset with it — and the test helpers delegate here,
 * so what a test builds and what the example builds cannot drift apart.
 *
 * <p>⚠️ <b>Moved out of {@code gui/editor/animgraph} and into {@code runtime}</b>, and the move is
 * the point: a prefab script is authored in code by the example <i>and</i> by a GameTest, and a
 * GameTest runs on a dedicated server where nothing under {@code gui} may be loaded. Everything here
 * touches only the graph <b>model</b> — no view, no editor — so the package it sat in was where it
 * grew up rather than where it belongs.
 */
public final class GraphAuthoring {

    private GraphAuthoring() {
    }

    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass) {
        return addNode(model, nodeClass, new Vector2f());
    }

    /**
     * Same, at a chosen position.
     *
     * <p>Worth having even when nothing looks at it: everything spawned at the origin overlaps into
     * an unreadable pile, and an example asset is meant to be opened and read.
     */
    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass,
                                    Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, nodeClass);
    }

    /**
     * An {@code Event} entry for {@code event} — placed the way the editor places one: the node, then its
     * event, which is what gives it its pins and its filter pins.
     */
    public static NodeModel addEvent(CustomGraphModelImpl model, ESEvent<?, ?> event) {
        return addEvent(model, event, new Vector2f());
    }

    public static NodeModel addEvent(CustomGraphModelImpl model, ESEvent<?, ?> event, Vector2f position) {
        NodeModel node = addNode(model, EsDelegateNodes.OnEvent.class, position);
        setOption(node, EsDelegateNodes.EVENT_OPTION, event.id());
        return node;
    }

    /**
     * A {@code Create Event} naming this graph's {@code Custom Script Event} {@code event} — what a timer's Event pin
     * takes; its {@code event} output is the value, its {@code p0}, {@code p1}… the event's parameters.
     */
    public static NodeModel addCreateEvent(CustomGraphModelImpl model, String event, Vector2f position) {
        NodeModel node = addNode(model, EsLatentNodes.CreateEvent.class, position);
        setOption(node, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, event);
        return node;
    }

    /**
     * A {@code Set Movement Input} writing {@code fields} — placed the way the editor places one: the node, its
     * input block, then the fields ticked, which is what gives it its pins (each named as
     * {@link EsInputNodes.SetMovementInput#pinId} says).
     *
     * @param fields one or more fields of one block
     */
    public static NodeModel addMovementInput(CustomGraphModelImpl model, Vector2f position, MoveInputField... fields) {
        NodeModel node = addNode(model, EsInputNodes.SetMovementInput.class, position);
        if (fields.length == 0) {
            return node;
        }
        MoveIntentBlockType<?> block = fields[0].block();
        for (MoveInputField field : fields) {
            if (field.block() != block) {
                throw new IllegalArgumentException("one Set Movement Input writes one block: " + field
                        + " is not a field of " + block.id());
            }
        }
        setOption(node, EsInputNodes.SetMovementInput.INPUT_OPTION, block.id());
        setOption(node, EsInputNodes.SetMovementInput.FIELDS_OPTION, MoveInputField.qualifiedIds(List.of(fields)));
        return node;
    }

    /**
     * A {@code Call Function} for one script function of {@code owner} — placed the way the menu places one: the
     * node, then its member, which gives it its pins (named after the method's parameters). A function that starts a
     * task is placed as its task node ({@link MemberNodes.CallTask}), as the menu places it: one output per delegate,
     * named after it, and the payload's properties after them; a latent one as {@link MemberNodes.CallLatent}, whose
     * way on is {@link MemberNodes#COMPLETED}.
     *
     * @param name the function's script name — its method name unless {@code @ScriptCallable(name)} says otherwise
     */
    public static NodeModel addFunction(CustomGraphModelImpl model, Class<?> owner, String name, Vector2f position) {
        MemberFunction function = ScriptMembers.of(owner).function(name);
        if (function == null) {
            throw new IllegalArgumentException(owner.getSimpleName() + " has no script function '" + name + "'");
        }
        NodeModel node = addNode(model, MemberNodes.nodeFor(function), position);
        setOption(node, MemberNodes.MEMBER_OPTION, function.ref());
        return node;
    }

    /** A {@code Get} for one script property of {@code owner}, placed as {@link #addFunction} places a function. */
    public static NodeModel addGetter(CustomGraphModelImpl model, Class<?> owner, String name, Vector2f position) {
        return addProperty(model, owner, name, MemberNodes.GetProperty.class, position);
    }

    /**
     * A {@code Break} for a {@code @ScriptStruct}: its value in on {@link MemberNodes#STRUCT}, each property out on a
     * pin of the property's name. Its Make, where it has one, is {@code addFunction(model, struct, "make<Name>", …)}.
     */
    public static NodeModel addBreak(CustomGraphModelImpl model, Class<?> struct, Vector2f position) {
        MemberStruct member = ScriptMembers.of(struct).struct();
        if (member == null) {
            throw new IllegalArgumentException(struct.getSimpleName() + " is not a script struct");
        }
        NodeModel placed = addNode(model, MemberNodes.BreakStruct.class, position);
        setOption(placed, MemberNodes.MEMBER_OPTION, member.ref());
        return placed;
    }

    /** A {@code Set} for one writable script property of {@code owner}. */
    public static NodeModel addSetter(CustomGraphModelImpl model, Class<?> owner, String name, Vector2f position) {
        return addProperty(model, owner, name, MemberNodes.SetProperty.class, position);
    }

    private static NodeModel addProperty(CustomGraphModelImpl model, Class<?> owner, String name,
                                         Class<? extends Node> node, Vector2f position) {
        MemberProperty property = ScriptMembers.of(owner).property(name);
        if (property == null) {
            throw new IllegalArgumentException(owner.getSimpleName() + " has no script property '" + name + "'");
        }
        if (node == MemberNodes.SetProperty.class && property.readOnly()) {
            // the menu offers no Set for it either
            throw new IllegalArgumentException(owner.getSimpleName() + "." + name + " is read-only");
        }
        NodeModel placed = addNode(model, node, position);
        setOption(placed, MemberNodes.MEMBER_OPTION, property.ref());
        return placed;
    }

    /**
     * What an event node's filter pin says while nothing is wired into it — by the filter's own name, as the
     * event declares it ({@code "volume"}, {@code "tag"}): an {@code Event}'s or a {@code Bind Event}'s.
     */
    public static void setFilter(NodeModel eventNode, String filterName, String value) {
        setInputConstant(eventNode, EsDelegateNodes.filterPin(filterName), value);
    }

    /** The first {@code Event} entry in {@code model} for {@code event}, or null. */
    @Nullable
    public static NodeModel findEvent(CustomGraphModelImpl model, ESEvent<?, ?> event) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsDelegateNodes.OnEvent entry && entry.event() == event) {
                return nodeModel;
            }
        }
        return null;
    }

    /**
     * A property block inside a context node — KilaGraph's {@code Entity Info} holds the entity once
     * and stacks a block per property read off it.
     *
     * <p>The block is made through the same three steps the editor's item library takes (a fresh
     * block model, its parent set <b>before</b> {@code onCreateNode}, then inserted), because a
     * block's port types come from the parent it is created under: created loose and attached
     * afterwards it would carry the untyped ports of a block with no context.
     */
    public static NodeModel addBlock(CustomGraphModelImpl model, NodeModel context,
                                     Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode> blockClass) {
        if (!(context instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ContextNodeModel contextModel)) {
            throw new IllegalArgumentException("not a context node: " + context.getName());
        }
        com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode node;
        try {
            node = blockClass.getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot instantiate block " + blockClass.getName(), e);
        }
        var block = new com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.CustomBlockNodeModelImpl();
        block.setGraphModel(model);
        block.setSpawnFlags(SpawnFlags.DEFAULT);
        block.initCustomNode(node);
        block.setContextNodeModel(contextModel);
        block.onCreateNode();
        contextModel.insertBlock(block, -1);
        return block;
    }

    /**
     * Sets a node option's embedded value and re-defines the node.
     *
     * <p>⚠️ <b>The redefine is not optional.</b> Options define ports, so a node whose option was
     * written without one has ports describing the option it used to have — and the wire that should
     * have failed loudly instead lands on a stale port and is dropped at save time.
     */
    public static void setOption(NodeModel node, String optionId, Object value) {
        for (NodeOption option : node.getNodeOptions()) {
            if (!option.id.equals(optionId)) {
                continue;
            }
            var constant = node.getInputConstantsById().get(option.portModel.getUniqueName());
            if (constant == null) {
                throw new IllegalStateException("No constant for option " + optionId);
            }
            // ⚠️⚠️ A setting an author may promote to a pin stores its value wrapped — the value AND
            // the mode — so writing a bare one here stores something the option's codec cannot
            // encode, and the setting is gone on the next load. This is the authoring entry point
            // every fixture, example and test writes through, so the shape is honoured once, here.
            //
            // ⚠️ Asked of the DEFAULT rather than of the current value: the default is what the node
            // declared and never changes, while the current value is whatever was written last — so
            // reading it would make "is this pinnable" depend on whether anyone had written to it
            // correctly before.
            boolean pinned = false;
            if (constant.getDefaultValue() instanceof PinnableValue<?> declared
                    && !(value instanceof PinnableValue<?>)) {
                Object current = constant.tryGetValue(Object.class).result().orElse(null);
                // the mode is carried over: writing a value must not silently unpin a setting
                pinned = current instanceof PinnableValue<?> held ? held.pin() : declared.pin();
                constant.setValue(new PinnableValue<>(pinned, value));
            } else {
                constant.setValue(value);
            }
            node.defineNode();
            if (pinned) {
                // ⚠️⚠️ And the pin's own value, while nothing is wired into it: a pinned setting reads its PORT, and the
                // port was made with the value the setting held then — a redefine keeps a port's constant. A setting
                // pinned by default (a blend list's blend times) written here once compiled the old number: the sword
                // example said 0.15 s and played 0.1
                for (var port : node.getInputPorts()) {
                    if (optionId.equals(port.getPortId())) {
                        var portConstant = node.getInputConstantsById().get(port.getUniqueName());
                        if (portConstant != null) {
                            portConstant.setValue(value);
                        }
                    }
                }
            }
            return;
        }
        throw new IllegalArgumentException("Unknown option: " + optionId);
    }

    /**
     * Sets an unconnected input port's embedded constant.
     *
     * <p>⚠️ Refuses a value of another type than the pin's rather than keeping it: a constant is saved by its pin's
     * type, so an {@code Integer} on a {@code float} pin fails to save and quietly comes back as the default — a
     * generated asset or a test fixture then runs on a number nobody wrote, and nothing says so.
     */
    public static void setInputConstant(NodeModel node, String portId, Object value) {
        var constant = node.getInputConstantsById().get(portId);
        if (constant == null) {
            throw new IllegalStateException("No input constant for " + portId);
        }
        if (!constant.trySetValue(value)) {
            throw new IllegalArgumentException("Input " + portId + " takes " + constant.getType().getTypeName()
                    + ", not " + (value == null ? "null" : value.getClass().getSimpleName() + " " + value)
                    + " — it would not save");
        }
    }

    public static PortModel port(NodeModel node, String portId, boolean input) {
        for (PortModel candidate : input ? node.getInputsByDisplayOrder()
                : node.getOutputsByDisplayOrder()) {
            if (portId.equals(candidate.getPortId())) {
                return candidate;
            }
        }
        List<String> has = new ArrayList<>();
        for (PortModel candidate : input ? node.getInputsByDisplayOrder() : node.getOutputsByDisplayOrder()) {
            has.add(candidate.getPortId());
        }
        throw new IllegalArgumentException("No " + (input ? "input" : "output") + " port '" + portId + "' on '"
                + node.getTitle().getString() + "', which has " + has);
    }

    /** Wires node A's output to node B's input, through the graph model. */
    public static void wire(CustomGraphModelImpl model, NodeModel from, String fromPort,
                            NodeModel to, String toPort) {
        connect(model, from, fromPort, to, toPort);
    }

    /**
     * The same, handing back the wire.
     *
     * <p>A state machine's transition <i>is</i> a wire, and everything about it — the rule graph, the
     * blend duration, the priority — hangs off that wire's uid. Fishing it back out of the model
     * afterwards works only while there is one, which is exactly not the case in a locomotion graph.
     */
    public static WireModel connect(CustomGraphModelImpl model, NodeModel from, String fromPort,
                                    NodeModel to, String toPort) {
        return model.createWire(port(to, toPort, true), port(from, fromPort, false));
    }

    /** The first node in {@code model} whose backing node is a {@code nodeClass}. */
    @Nullable
    public static NodeModel find(CustomGraphModelImpl model, Class<?> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }

    /** The same, but a missing one is a build error rather than a null that surfaces later. */
    public static NodeModel require(CustomGraphModelImpl model, Class<?> nodeClass) {
        NodeModel found = find(model, nodeClass);
        if (found == null) {
            throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in this graph");
        }
        return found;
    }
}
