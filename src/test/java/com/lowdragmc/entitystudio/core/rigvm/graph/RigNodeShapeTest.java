package com.lowdragmc.entitystudio.core.rigvm.graph;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.core.controlrig.units.ControlRigUnits;
import com.lowdragmc.entitystudio.core.rigvm.RigCompiler;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What a node is said to have for pins, against the two things that have to agree with it: a graph the compiler
 * takes (every wire of it must go between pins the description has, of one type), and the compiler itself (which
 * must know every pin the description gives).
 */
class RigNodeShapeTest {

    @BeforeAll
    static void nodes() {
        ControlRigUnits.ensureRegistered();
    }

    private static List<String> names(List<RigNodeShape.Pin> pins, boolean input, boolean execution) {
        List<String> names = new ArrayList<>();
        for (RigNodeShape.Pin pin : pins) {
            if (pin.input() == input && pin.isExecution() == execution) {
                names.add(pin.name());
            }
        }
        return names;
    }

    private static RigNodeShape.Pin pin(List<RigNodeShape.Pin> pins, String name, boolean input) {
        for (RigNodeShape.Pin pin : pins) {
            if (pin.name().equals(name) && pin.input() == input) {
                return pin;
            }
        }
        return null;
    }

    private static RigNodeShape.Context context(ControlRigAsset asset, RigGraph graph, RigGraph.Function enclosing) {
        return new RigNodeShape.Context() {
            @Override
            public RigType<?> variableType(String name) {
                for (RigVariables.Variable variable : asset.variables()) {
                    if (variable.name().equals(name)) {
                        return variable.type();
                    }
                }
                return null;
            }

            @Override
            public RigGraph.Function function(String name) {
                return graph.functions().get(name);
            }

            @Override
            public RigGraph.Function enclosing() {
                return enclosing;
            }
        };
    }

    /** Every wire and typed value of a graph, against the pins its nodes are said to have. */
    private static int check(RigGraph graph, RigNodeShape.Context context) {
        Map<Integer, List<RigNodeShape.Pin>> shapes = new LinkedHashMap<>();
        for (RigGraph.Node node : graph.nodes()) {
            List<RigNodeShape.Pin> pins = RigNodeShape.of(node, context);
            assertFalse(pins.isEmpty(), "a node with no pins at all: " + node);
            shapes.put(node.id(), pins);
            for (String typed : node.values().keySet()) {
                RigNodeShape.Pin to = pin(pins, typed, true);
                assertNotNull(to, node + " has a value typed on " + typed);
                assertFalse(to.isExecution(), node + ": " + typed);
            }
        }
        for (RigGraph.Link link : graph.links()) {
            RigNodeShape.Pin from = pin(shapes.get(link.fromNode()), link.fromPin(), false);
            RigNodeShape.Pin to = pin(shapes.get(link.toNode()), link.toPin(), true);
            assertNotNull(from, link + " leaves a pin " + graph.node(link.fromNode()) + " has not got");
            assertNotNull(to, link + " reaches a pin " + graph.node(link.toNode()) + " has not got");
            assertEquals(from.isExecution(), to.isExecution(), link.toString());
            if (!from.isExecution()) {
                assertSame(from.type(), to.type(), link + " carries one type from end to end");
            }
        }
        return graph.links().size();
    }

    @Test
    void aGraphTheCompilerTakesIsWiredOnlyBetweenPinsItsNodesAreSaidToHave() {
        WalkingRig.Config config = new WalkingRig.Config();
        config.pelvisBone = "body";
        config.legs.add(new WalkingRig.Leg("hip_0", "shin_0", "foot_0", 0));
        config.legs.add(new WalkingRig.Leg("hip_1", "shin_1", "foot_1", 1));
        ControlRigAsset asset = WalkingRig.graphAsset(config);
        RigGraph graph = asset.graph();
        assertEquals(List.of(), asset.define().graphMessages(), "and the compiler does take it");
        int wires = check(graph, context(asset, graph, null));
        for (RigGraph.Function function : graph.functions().values()) {
            wires += check(function.body(), context(asset, graph, function));
        }
        assertTrue(wires > 50, "a graph of some size: " + wires + " wires");
    }

    @Test
    void theGraphsOwnNodesHaveThePinsTheirKindsSay() {
        RigNodeShape.Context none = RigNodeShape.Context.NONE;
        List<RigNodeShape.Pin> branch = RigNodeShape.of(RigNodeKinds.BRANCH, "", List.of(), 0, none);
        assertEquals(List.of("execute"), names(branch, true, true));
        assertEquals(List.of("condition"), names(branch, true, false));
        assertEquals(List.of("true", "false", "completed"), names(branch, false, true));
        assertSame(RigType.BOOL, pin(branch, "condition", true).type());

        List<RigNodeShape.Pin> sequence = RigNodeShape.of(RigNodeKinds.SEQUENCE, "", List.of(), 3, none);
        assertEquals(List.of("0", "1", "2"), names(sequence, false, true));

        List<RigNodeShape.Pin> each =
                RigNodeShape.of(RigNodeKinds.FOR_EACH, "", List.of(RigType.VECTOR3.id()), 0, none);
        assertSame(RigType.arrayOf(RigType.VECTOR3), pin(each, "array", true).type());
        assertSame(RigType.VECTOR3, pin(each, "element", false).type());
        assertEquals(List.of("element", "index", "count", "ratio"), names(each, false, false));
        assertEquals(List.of("body", "completed"), names(each, false, true));

        // a value chosen has no execution pins, and as many choices as it is told
        List<RigNodeShape.Pin> select = RigNodeShape.of(RigNodeKinds.SELECT, "", List.of(RigType.FLOAT.id()), 3, none);
        assertEquals(List.of(), names(select, true, true));
        assertEquals(List.of("index", "0", "1", "2"), names(select, true, false));
        assertSame(RigType.FLOAT, pin(select, "result", false).type());

        // a switch by a number has its ways out numbered; by an enum, named for its constants
        List<RigNodeShape.Pin> byNumber = RigNodeShape.of(RigNodeKinds.SWITCH, "", List.of(), 2, none);
        assertEquals(List.of("0", "1", "default", "completed"), names(byNumber, false, true));
        assertSame(RigType.INT, pin(byNumber, "index", true).type());
        RigType<RigSpace> space = RigType.enumOf(RigSpace.class);
        List<RigNodeShape.Pin> byEnum = RigNodeShape.of(RigNodeKinds.SWITCH, "", List.of(space.id()), 0, none);
        assertSame(space, pin(byEnum, "index", true).type());
        List<String> ways = new ArrayList<>();
        for (RigSpace constant : RigSpace.values()) {
            ways.add(constant.name());
        }
        ways.add("default");
        ways.add("completed");
        assertEquals(ways, names(byEnum, false, true));

        // a timer's inputs are those of the node that counts for it, with what they start at
        List<RigNodeShape.Pin> timer = RigNodeShape.of(RigNodeKinds.TIMER, "", List.of(), 0, none);
        assertEquals(List.of("reset", "speed", "duration", "repeats"), names(timer, true, false));
        assertEquals(List.of("just_started", "is_running", "just_finished", "completed"), names(timer, false, true));
        assertEquals(List.of("time", "ratio"), names(timer, false, false));
    }

    @Test
    void aNodeOfTheLibraryHasItsOwnPinsAndAStepHasExecutionRoundThem() {
        RigNodeShape.Context none = RigNodeShape.Context.NONE;
        // one that only works a value out
        List<RigNodeShape.Pin> add = RigNodeShape.of(RigNodeKinds.UNIT, "math.float.add", List.of(), 0, none);
        assertEquals(List.of(), names(add, true, true));
        assertEquals(List.of("a", "b"), names(add, true, false));
        assertEquals(List.of("result"), names(add, false, false));
        // a step
        List<RigNodeShape.Pin> set = RigNodeShape.of(RigNodeKinds.UNIT, "hierarchy.set_transform", List.of(), 0, none);
        assertEquals(List.of("execute"), names(set, true, true));
        assertEquals(List.of("then"), names(set, false, true));
        assertNotNull(pin(set, "item", true));
        // a family is nothing until it is told its type, and then a pin it changes is one going in and one coming
        // out of the same name
        assertEquals(List.of(), RigNodeShape.of(RigNodeKinds.UNIT, RigArrayUnits.ADD, List.of(), 0, none));
        List<RigNodeShape.Pin> append =
                RigNodeShape.of(RigNodeKinds.UNIT, RigArrayUnits.ADD, List.of(RigType.FLOAT.id()), 0, none);
        assertSame(RigType.arrayOf(RigType.FLOAT), pin(append, "array", true).type());
        assertSame(RigType.arrayOf(RigType.FLOAT), pin(append, "array", false).type());
        assertSame(RigType.FLOAT, pin(append, "element", true).type());
        // what a pin starts at comes with it
        List<RigNodeShape.Pin> timer = RigNodeShape.of(RigNodeKinds.UNIT, "sim.timer_value", List.of(), 0, none);
        assertNotNull(pin(timer, "duration", true).defaultValue());
        // and a node nothing registers has none
        assertEquals(List.of(), RigNodeShape.of(RigNodeKinds.UNIT, "no.such.node", List.of(), 0, none));
        assertEquals(List.of(), RigNodeShape.of("no such kind", "", List.of(), 0, none));
    }

    @Test
    void variablesAndFunctionsGiveTheirNodesTheirPins() {
        ControlRigAsset asset = new ControlRigAsset();
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .input("Aim", RigType.VECTOR3, null)
                        .build()
                        .variables());
        RigGraphBuilder g = new RigGraphBuilder();
        var twice = g.function("twice", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        twice.end();
        var step = g.function("step", false).input("by", RigType.INT);
        step.end();
        RigGraph graph = g.build();
        RigNodeShape.Context context = context(asset, graph, null);

        List<RigNodeShape.Pin> get = RigNodeShape.of(RigNodeKinds.GET_VARIABLE, "Aim", List.of(), 0, context);
        assertEquals(List.of("value"), names(get, false, false));
        assertSame(RigType.VECTOR3, get.get(0).type());
        List<RigNodeShape.Pin> set = RigNodeShape.of(RigNodeKinds.SET_VARIABLE, "Aim", List.of(), 0, context);
        assertEquals(List.of("execute"), names(set, true, true));
        assertEquals(List.of("value"), names(set, true, false));
        assertEquals(List.of("then"), names(set, false, true));
        // a variable that is not there leaves its node without the pin that would be its value
        assertEquals(List.of(), RigNodeShape.of(RigNodeKinds.GET_VARIABLE, "Gone", List.of(), 0, context));
        assertEquals(
                List.of(),
                names(RigNodeShape.of(RigNodeKinds.SET_VARIABLE, "Gone", List.of(), 0, context), true, false));

        // a call has the function's parameters, and execution pins unless the function only works a value out
        List<RigNodeShape.Pin> pure = RigNodeShape.of(RigNodeKinds.CALL, "twice", List.of(), 0, context);
        assertEquals(List.of(), names(pure, true, true));
        assertEquals(List.of("value"), names(pure, true, false));
        assertEquals(List.of("result"), names(pure, false, false));
        List<RigNodeShape.Pin> call = RigNodeShape.of(RigNodeKinds.CALL, "step", List.of(), 0, context);
        assertEquals(List.of("execute"), names(call, true, true));
        assertEquals(List.of("then"), names(call, false, true));
        assertSame(RigType.INT, pin(call, "by", true).type());
        // inside it, what it is given comes out of where it starts and what it gives goes into where it ends
        RigNodeShape.Context inside = context(asset, graph, graph.functions().get("twice"));
        assertEquals(
                List.of("value"),
                names(RigNodeShape.of(RigNodeKinds.FUNCTION_ENTRY, "", List.of(), 0, inside), false, false));
        assertEquals(
                List.of("result"),
                names(RigNodeShape.of(RigNodeKinds.FUNCTION_RETURN, "", List.of(), 0, inside), true, false));
        RigNodeShape.Context insideStep =
                context(asset, graph, graph.functions().get("step"));
        assertEquals(
                List.of("then"),
                names(RigNodeShape.of(RigNodeKinds.FUNCTION_ENTRY, "", List.of(), 0, insideStep), false, true));
        assertEquals(
                List.of("execute"),
                names(RigNodeShape.of(RigNodeKinds.FUNCTION_RETURN, "", List.of(), 0, insideStep), true, true));
    }

    /**
     * The other way round: a value typed on every pin the description gives one of the graph's own nodes is a value
     * on a pin the compiler knows. (What else is wrong with such a graph, a break outside a loop say, is not this
     * test's.)
     */
    @Test
    void theCompilerKnowsEveryPinANodeIsSaidToHave() {
        String number = RigType.FLOAT.id();
        Object[][] nodes = {
            {RigNodeKinds.BRANCH, List.of(), 0},
            {RigNodeKinds.FOR_LOOP, List.of(), 0},
            {RigNodeKinds.IF, List.of(number), 0},
            {RigNodeKinds.SELECT, List.of(number), 3},
            {RigNodeKinds.SWITCH, List.of(), 2},
            {RigNodeKinds.SWITCH, List.of(RigType.enumOf(RigSpace.class).id()), 0},
            {RigNodeKinds.TIMER, List.of(), 0},
            {RigNodeKinds.MAKE_ARRAY, List.of(number), 2},
        };
        for (Object[] each : nodes) {
            String kind = (String) each[0];
            @SuppressWarnings("unchecked")
            List<String> types = (List<String>) each[1];
            int count = (Integer) each[2];
            Map<String, String> values = new LinkedHashMap<>();
            for (RigNodeShape.Pin pin : RigNodeShape.of(kind, "", types, count, RigNodeShape.Context.NONE)) {
                if (pin.input() && !pin.isExecution() && pin.type().hasText()) {
                    Object value = pin.type().defaultValue();
                    values.put(pin.name(), pin.type().format(value));
                }
            }
            assertFalse(values.isEmpty(), kind + " has pins to type on");
            RigGraph graph = new RigGraph(
                    List.of(
                            new RigGraph.Node(1, RigNodeKinds.EVENT, "Run", List.of(), 0, Map.of()),
                            new RigGraph.Node(2, kind, "", types, count, values)),
                    List.of(new RigGraph.Link(1, RigNodeKinds.THEN, 2, RigNodeKinds.EXECUTE)),
                    Map.of());
            RigCompiler.Result result = RigCompiler.compile(
                    graph, new RigCompiler.Settings(RigVariables.Layout.EMPTY, RigContext.class, 1000));
            for (RigCompiler.Message message : result.messages()) {
                assertFalse(message.text().contains("has not got"), kind + ": " + message);
            }
        }
    }
}
