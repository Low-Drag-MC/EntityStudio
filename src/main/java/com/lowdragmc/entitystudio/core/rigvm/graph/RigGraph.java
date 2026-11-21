package com.lowdragmc.entitystudio.core.rigvm.graph;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * A rig graph as data: nodes, the wires between their pins, and the functions it can call. What the compiler takes
 * ({@code RigCompiler}), what a graph built in Java ({@link RigGraphBuilder}) and a graph drawn in an editor both
 * come to, and what a rig asset saves.
 *
 * <p>Nothing here knows what a node does: a node names a kind, and for a kind that needs one a reference (a unit's
 * id, an event's or a variable's or a function's name). Values typed on pins are text in the pin's type's own
 * writing ({@code RigType#format}), which is what makes a graph something that can be saved.
 *
 * <p>Immutable.
 *
 * @implNote Unreal's {@code URigVMGraph} model, without the editor's half of it.
 */
public final class RigGraph {

    /**
     * One node.
     *
     * @param id     its number in this graph; what wires and compile messages name it by
     * @param kind   what sort of node: one of {@link RigNodeKinds}
     * @param ref    what it is a node of, for a kind that needs saying: a unit's id, an event's name, a variable's,
     *               a function's. Empty otherwise
     * @param types  the ids of the types it is used with, for a node over any type: an array's elements, the type a
     *               selection is of
     * @param count  how many of the pins it has a varying number of: a sequence's steps, a selection's choices, an
     *               array's elements, a switch's cases
     * @param values what is typed on its input pins, by pin name, as text
     */
    public record Node(int id, String kind, String ref, List<String> types, int count, Map<String, String> values) {

        public Node {
            types = List.copyOf(types);
            values = Map.copyOf(values);
        }
    }

    /**
     * A wire, from an output pin to an input pin: a value's, or the order of execution's.
     */
    public record Link(int fromNode, String fromPin, int toNode, String toPin) {}

    /** A pin of a function: one of what it takes or gives. */
    public record Parameter(String name, String type) {}

    /**
     * A graph that other graphs call as a node. Compiled into each place it is called from, so a node inside it that
     * remembers something remembers it separately for each call, and a function cannot call itself.
     *
     * @param pure whether a call has no execution pin: the body is then nothing but nodes that work values out
     * @param body the function's graph, with one {@link RigNodeKinds#FUNCTION_ENTRY} whose outputs are the inputs
     *             and one {@link RigNodeKinds#FUNCTION_RETURN} whose inputs are the outputs
     */
    public record Function(String name, List<Parameter> inputs, List<Parameter> outputs, boolean pure, RigGraph body) {

        public Function {
            inputs = List.copyOf(inputs);
            outputs = List.copyOf(outputs);
        }
    }

    public static final RigGraph EMPTY = new RigGraph(List.of(), List.of(), Map.of());

    private final List<Node> nodes;
    private final List<Link> links;
    private final Map<String, Function> functions;

    public RigGraph(List<Node> nodes, List<Link> links, Map<String, Function> functions) {
        this.nodes = List.copyOf(nodes);
        this.links = List.copyOf(links);
        // in the order given: it is the order an author made them in and lists them by, and a graph saved and read
        // back has to be the graph it was
        this.functions = Collections.unmodifiableMap(new LinkedHashMap<>(functions));
    }

    public List<Node> nodes() {
        return nodes;
    }

    public List<Link> links() {
        return links;
    }

    /** The functions this graph's nodes may call, by name. */
    public Map<String, Function> functions() {
        return functions;
    }

    @Nullable
    public Node node(int id) {
        for (Node node : nodes) {
            if (node.id() == id) {
                return node;
            }
        }
        return null;
    }
}
