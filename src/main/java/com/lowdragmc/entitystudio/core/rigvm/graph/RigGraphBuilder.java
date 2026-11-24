package com.lowdragmc.entitystudio.core.rigvm.graph;

import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a {@link RigGraph} in Java: the second way to author a rig, between writing its logic as methods and drawing
 * it in an editor. For generating rigs from code, and for tests.
 *
 * <pre>{@code
 * RigGraphBuilder g = new RigGraphBuilder();
 * var spine = g.unit("hierarchy.get_transform").set("item", RigElementKey.bone("spine"));
 * var raised = g.unit("math.vector3.add").in("a", spine.out("translation")).set("b", new Vector3f(0, 1, 0));
 * var move = g.unit("hierarchy.set_translation")
 *         .set("item", RigElementKey.bone("spine"))
 *         .in("translation", raised.out("result"));
 * g.event("Forwards Solve").then(move);
 * RigGraph graph = g.build();
 * }</pre>
 *
 * <p>Nothing is checked here: a pin that does not exist, a wire between two types, a node no event reaches are all
 * the compiler's to say, with the node they are about, the same for a graph from here as for one from an editor.
 */
public final class RigGraphBuilder {

    /** An output pin of a node: what {@link Node#in} wires from. */
    public record Pin(int node, String name) {}

    private final List<Node> nodes = new ArrayList<>();
    private final List<RigGraph.Link> links = new ArrayList<>();
    private final Map<String, RigGraph.Function> functions = new LinkedHashMap<>();
    private int nextId;

    /** One node being built. */
    public final class Node {
        private final int id;
        private final String kind;
        private final String ref;
        private final List<String> types;
        private final int count;
        private final Map<String, String> values = new LinkedHashMap<>();

        private Node(String kind, String ref, List<String> types, int count) {
            this.id = nextId++;
            this.kind = kind;
            this.ref = ref;
            this.types = types;
            this.count = count;
            nodes.add(this);
        }

        public int id() {
            return id;
        }

        /** Types a value on an input pin, as the text of the pin's type. */
        public Node set(String pin, String text) {
            values.put(pin, text);
            return this;
        }

        public Node set(String pin, float value) {
            return set(pin, RigType.FLOAT.format(value));
        }

        public Node set(String pin, int value) {
            return set(pin, RigType.INT.format(value));
        }

        public Node set(String pin, boolean value) {
            return set(pin, RigType.BOOL.format(value));
        }

        /**
         * Types a value on an input pin: a vector, a transform, an enum constant, an element's key, an array, anything
         * whose class is a rig type that can be written as text.
         */
        public Node set(String pin, Object value) {
            if (value instanceof String text) {
                return set(pin, text);
            }
            RigType<?> type = typeOf(value);
            return set(pin, type.format(value));
        }

        /** Wires an input pin from another node's output. */
        public Node in(String pin, Pin from) {
            links.add(new RigGraph.Link(from.node(), from.name(), id, pin));
            return this;
        }

        /** An output pin of this node, to wire from. */
        public Pin out(String pin) {
            return new Pin(id, pin);
        }

        /**
         * Runs {@code next} after this node: wires this node's {@link RigNodeKinds#THEN} to it.
         *
         * @return {@code next}, to go on from
         */
        public Node then(Node next) {
            return on(RigNodeKinds.THEN, next);
        }

        /**
         * Runs {@code next} from one of this node's execution outputs: a branch's {@code true}, a loop's
         * {@code body}.
         *
         * @return {@code next}, to go on from
         */
        public Node on(String executionPin, Node next) {
            links.add(new RigGraph.Link(id, executionPin, next.id, RigNodeKinds.EXECUTE));
            return next;
        }

        private RigGraph.Node build() {
            return new RigGraph.Node(id, kind, ref, types, count, values);
        }
    }

    private static RigType<?> typeOf(Object value) {
        if (value instanceof RigArray array) {
            // every array is one class: its type is its elements'
            return RigType.arrayOf(array.elementType());
        }
        RigType<?> type = RigType.forClass(value.getClass());
        if (type == null) {
            // a vector handed in as its implementation, an anonymous enum constant
            for (Class<?> c = value.getClass(); c != null && type == null; c = c.getSuperclass()) {
                type = RigType.forClass(c);
                for (Class<?> face : c.getInterfaces()) {
                    if (type == null) {
                        type = RigType.forClass(face);
                    }
                }
            }
        }
        if (type == null) {
            throw new IllegalArgumentException("a " + value.getClass().getName() + " is not a value of any rig type");
        }
        return type;
    }

    private static List<String> ids(RigType<?>... types) {
        List<String> ids = new ArrayList<>();
        for (RigType<?> type : types) {
            ids.add(type.id());
        }
        return ids;
    }

    /** A node of the node library; with the types it is used with, for one of a family over any type. */
    public Node unit(String id, RigType<?>... types) {
        return new Node(RigNodeKinds.UNIT, id, ids(types), 0);
    }

    /** Where an event starts: go on from it with {@link Node#then}. */
    public Node event(String name) {
        return new Node(RigNodeKinds.EVENT, name, List.of(), 0);
    }

    public Node branch() {
        return new Node(RigNodeKinds.BRANCH, "", List.of(), 0);
    }

    public Node sequence(int steps) {
        return new Node(RigNodeKinds.SEQUENCE, "", List.of(), steps);
    }

    public Node forLoop() {
        return new Node(RigNodeKinds.FOR_LOOP, "", List.of(), 0);
    }

    public Node forEach(RigType<?> element) {
        return new Node(RigNodeKinds.FOR_EACH, "", ids(element), 0);
    }

    public Node breakLoop() {
        return new Node(RigNodeKinds.BREAK, "", List.of(), 0);
    }

    public Node continueLoop() {
        return new Node(RigNodeKinds.CONTINUE, "", List.of(), 0);
    }

    /** One value or another of a type, by a condition. */
    public Node ifElse(RigType<?> type) {
        return new Node(RigNodeKinds.IF, "", ids(type), 0);
    }

    /** One of {@code choices} values of a type, by an index. */
    public Node select(RigType<?> type, int choices) {
        return new Node(RigNodeKinds.SELECT, "", ids(type), choices);
    }

    public Node switchOn(int cases) {
        return new Node(RigNodeKinds.SWITCH, "", List.of(), cases);
    }

    /** Goes one of several ways by an enum's value: the ways out are named for its constants. */
    public Node switchOn(RigType<?> enumType) {
        return new Node(RigNodeKinds.SWITCH, "", ids(enumType), 0);
    }

    /** Does what hangs from its {@code once} pin the first time it is reached, and never again. */
    public Node runOnce() {
        return new Node(RigNodeKinds.RUN_ONCE, "", List.of(), 0);
    }

    /** A timer on the execution wire: see {@link RigNodeKinds#TIMER}. */
    public Node timer() {
        return new Node(RigNodeKinds.TIMER, "", List.of(), 0);
    }

    public Node getVariable(String name) {
        return new Node(RigNodeKinds.GET_VARIABLE, name, List.of(), 0);
    }

    public Node setVariable(String name) {
        return new Node(RigNodeKinds.SET_VARIABLE, name, List.of(), 0);
    }

    /** An array of {@code size} elements, each typed or wired on the pin of its index. */
    public Node makeArray(RigType<?> element, int size) {
        return new Node(RigNodeKinds.MAKE_ARRAY, "", ids(element), size);
    }

    /** An array of the values given. */
    @SafeVarargs
    public final <T> Node arrayOf(RigType<T> element, T... values) {
        Node array = makeArray(element, values.length);
        for (int i = 0; i < values.length; i++) {
            array.set(Integer.toString(i), element.format(values[i]));
        }
        return array;
    }

    /** Runs another event of this graph. */
    public Node invoke(String event) {
        return new Node(RigNodeKinds.INVOKE, event, List.of(), 0);
    }

    /** Calls a function added with {@link #function}. */
    public Node call(String function) {
        return new Node(RigNodeKinds.CALL, function, List.of(), 0);
    }

    /** A function being built: its own graph between an entry and a return. */
    public final class FunctionBuilder {
        private final String name;
        private final boolean pure;
        private final List<RigGraph.Parameter> inputs = new ArrayList<>();
        private final List<RigGraph.Parameter> outputs = new ArrayList<>();

        /** The function's own graph: add its nodes here. */
        public final RigGraphBuilder body = new RigGraphBuilder();

        /** Where the function starts: its outputs are the function's inputs. */
        public final Node entry;

        /** Where the function ends: its inputs are the function's outputs. */
        public final Node result;

        private FunctionBuilder(String name, boolean pure) {
            this.name = name;
            this.pure = pure;
            this.entry = body.new Node(RigNodeKinds.FUNCTION_ENTRY, "", List.of(), 0);
            this.result = body.new Node(RigNodeKinds.FUNCTION_RETURN, "", List.of(), 0);
        }

        public FunctionBuilder input(String pin, RigType<?> type) {
            inputs.add(new RigGraph.Parameter(pin, type.id()));
            return this;
        }

        public FunctionBuilder output(String pin, RigType<?> type) {
            outputs.add(new RigGraph.Parameter(pin, type.id()));
            return this;
        }

        /** Adds the function to the graph being built. */
        public void end() {
            functions.put(name, new RigGraph.Function(name, inputs, outputs, pure, body.build()));
        }
    }

    /**
     * Starts a function other nodes of this graph call.
     *
     * @param pure whether it only works values out: no execution pin on its calls
     */
    public FunctionBuilder function(String name, boolean pure) {
        return new FunctionBuilder(name, pure);
    }

    public RigGraph build() {
        List<RigGraph.Node> built = new ArrayList<>();
        for (Node node : nodes) {
            built.add(node.build());
        }
        return new RigGraph(built, links, functions);
    }
}
