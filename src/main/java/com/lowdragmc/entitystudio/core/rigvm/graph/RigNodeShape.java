package com.lowdragmc.entitystudio.core.rigvm.graph;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigCoreUnits;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The pins a node of a graph has: for any sort of node ({@link RigNodeKinds}), what goes in and what comes out, of
 * what type, in the order they are shown. What an editor draws a node from, so that it draws no pin the compiler
 * does not know and leaves none out; a graph has no other description of its own nodes.
 *
 * <p>A node's pins can depend on more than the node: a variable node's on the variable's type, a call's on the
 * function. Whoever asks says where to find those ({@link Context}); a node whose variable or function is not
 * there has the pins that do not depend on it.
 */
public final class RigNodeShape {

    private RigNodeShape() {}

    /** The node that counts for a timer on the execution wire: its inputs are the timer's. */
    private static final String TIMER_VALUE = "sim.timer_value";

    /**
     * One pin.
     *
     * @param type         what it carries; null for the order of execution
     * @param defaultValue what an input holds with nothing wired or typed; null for the type's own nothing
     * @param constant     whether an input is typed and never wired
     * @param choices      for an input that is text naming one of a set of things, the name of that set
     *                     ({@link com.lowdragmc.entitystudio.core.rigvm.RigUnit.Pin#choices}); empty otherwise
     */
    public record Pin(
            String name,
            @Nullable RigType<?> type,
            boolean input,
            @Nullable Object defaultValue,
            boolean constant,
            String doc,
            String choices) {

        public Pin(
                String name,
                @Nullable RigType<?> type,
                boolean input,
                @Nullable Object defaultValue,
                boolean constant,
                String doc) {
            this(name, type, input, defaultValue, constant, doc, "");
        }

        public boolean isExecution() {
            return type == null;
        }
    }

    /** What a node's pins may depend on besides the node. */
    public interface Context {
        /** The type of the variable of that name, or null. */
        @Nullable
        RigType<?> variableType(String name);

        /** The function of that name, or null. */
        @Nullable
        RigGraph.Function function(String name);

        /** The function whose body the node is in, or null for a node of the graph itself. */
        @Nullable
        RigGraph.Function enclosing();

        /** Nothing to ask: variables and functions are not known. */
        Context NONE = new Context() {
            @Override
            public RigType<?> variableType(String name) {
                return null;
            }

            @Override
            public RigGraph.Function function(String name) {
                return null;
            }

            @Override
            public RigGraph.Function enclosing() {
                return null;
            }
        };
    }

    public static List<Pin> of(RigGraph.Node node, Context context) {
        return of(node.kind(), node.ref(), node.types(), node.count(), context);
    }

    /**
     * The pins of a node of {@code kind}: execution in, values in, execution out, values out.
     *
     * @param types the ids of the types the node is used with; one that is no type is as if it were not given
     */
    public static List<Pin> of(String kind, String ref, List<String> types, int count, Context context) {
        // as the compiler does before it looks a node up: asked before anything was compiled, the library would
        // be empty and every node of it pinless
        RigCoreUnits.ensureRegistered();
        List<Pin> pins = new ArrayList<>();
        RigType<?> type = types.isEmpty() ? null : RigType.byId(types.get(0));
        switch (kind) {
            case RigNodeKinds.UNIT -> unit(ref, types, pins);
            case RigNodeKinds.EVENT -> pins.add(executionOut(RigNodeKinds.THEN));
            case RigNodeKinds.BRANCH -> {
                pins.add(executionIn());
                pins.add(in(RigNodeKinds.CONDITION, RigType.BOOL));
                pins.add(executionOut(RigNodeKinds.TRUE));
                pins.add(executionOut(RigNodeKinds.FALSE));
                pins.add(executionOut(RigNodeKinds.COMPLETED));
            }
            case RigNodeKinds.SEQUENCE -> {
                pins.add(executionIn());
                for (int k = 0; k < count; k++) {
                    pins.add(executionOut(Integer.toString(k)));
                }
            }
            case RigNodeKinds.FOR_LOOP -> {
                pins.add(executionIn());
                pins.add(in(RigNodeKinds.COUNT, RigType.INT));
                pins.add(executionOut(RigNodeKinds.BODY));
                pins.add(executionOut(RigNodeKinds.COMPLETED));
                pins.add(out(RigNodeKinds.INDEX, RigType.INT));
                pins.add(out(RigNodeKinds.RATIO, RigType.FLOAT));
            }
            case RigNodeKinds.FOR_EACH -> {
                pins.add(executionIn());
                if (type != null) {
                    pins.add(in(RigNodeKinds.ARRAY, RigType.arrayOf(type)));
                }
                pins.add(executionOut(RigNodeKinds.BODY));
                pins.add(executionOut(RigNodeKinds.COMPLETED));
                if (type != null) {
                    pins.add(out(RigNodeKinds.ELEMENT, type));
                }
                pins.add(out(RigNodeKinds.INDEX, RigType.INT));
                pins.add(out(RigNodeKinds.COUNT, RigType.INT));
                pins.add(out(RigNodeKinds.RATIO, RigType.FLOAT));
            }
            case RigNodeKinds.BREAK, RigNodeKinds.CONTINUE -> pins.add(executionIn());
            case RigNodeKinds.IF -> {
                pins.add(in(RigNodeKinds.CONDITION, RigType.BOOL));
                if (type != null) {
                    pins.add(in(RigNodeKinds.TRUE, type));
                    pins.add(in(RigNodeKinds.FALSE, type));
                    pins.add(out(RigNodeKinds.RESULT, type));
                }
            }
            case RigNodeKinds.SELECT -> {
                pins.add(in(RigNodeKinds.INDEX, RigType.INT));
                if (type != null) {
                    for (int k = 0; k < count; k++) {
                        pins.add(in(Integer.toString(k), type));
                    }
                    pins.add(out(RigNodeKinds.RESULT, type));
                }
            }
            case RigNodeKinds.SWITCH -> {
                pins.add(executionIn());
                boolean byEnum = type != null && type.isEnum();
                pins.add(in(RigNodeKinds.INDEX, byEnum ? type : RigType.INT));
                if (byEnum) {
                    for (Object constant : type.constants()) {
                        pins.add(executionOut(((Enum<?>) constant).name()));
                    }
                } else {
                    for (int k = 0; k < count; k++) {
                        pins.add(executionOut(Integer.toString(k)));
                    }
                }
                pins.add(executionOut(RigNodeKinds.DEFAULT));
                pins.add(executionOut(RigNodeKinds.COMPLETED));
            }
            case RigNodeKinds.RUN_ONCE -> {
                pins.add(executionIn());
                pins.add(executionOut(RigNodeKinds.ONCE));
                pins.add(executionOut(RigNodeKinds.COMPLETED));
            }
            case RigNodeKinds.TIMER -> {
                pins.add(executionIn());
                RigUnitInfo value = RigUnits.get(TIMER_VALUE);
                if (value != null) {
                    for (RigUnitInfo.Pin pin : value.pins()) {
                        if (pin.direction() == RigUnitInfo.Direction.INPUT) {
                            pins.add(new Pin(
                                    pin.name(), pin.type(), true, pin.defaultValue(), pin.constant(), pin.doc()));
                        }
                    }
                }
                pins.add(executionOut(RigNodeKinds.JUST_STARTED));
                pins.add(executionOut(RigNodeKinds.IS_RUNNING));
                pins.add(executionOut(RigNodeKinds.JUST_FINISHED));
                pins.add(executionOut(RigNodeKinds.COMPLETED));
                pins.add(out(RigNodeKinds.TIME, RigType.FLOAT));
                pins.add(out(RigNodeKinds.RATIO, RigType.FLOAT));
            }
            case RigNodeKinds.GET_VARIABLE -> {
                RigType<?> variable = context.variableType(ref);
                if (variable != null) {
                    pins.add(out(RigNodeKinds.VALUE, variable));
                }
            }
            case RigNodeKinds.SET_VARIABLE -> {
                pins.add(executionIn());
                RigType<?> variable = context.variableType(ref);
                if (variable != null) {
                    pins.add(in(RigNodeKinds.VALUE, variable));
                }
                pins.add(executionOut(RigNodeKinds.THEN));
            }
            case RigNodeKinds.MAKE_ARRAY -> {
                if (type != null) {
                    for (int k = 0; k < count; k++) {
                        pins.add(in(Integer.toString(k), type));
                    }
                    pins.add(out(RigNodeKinds.ARRAY, RigType.arrayOf(type)));
                }
            }
            case RigNodeKinds.INVOKE -> {
                pins.add(executionIn());
                pins.add(executionOut(RigNodeKinds.THEN));
            }
            case RigNodeKinds.CALL -> {
                RigGraph.Function function = context.function(ref);
                if (function != null) {
                    if (!function.pure()) {
                        pins.add(executionIn());
                    }
                    parameters(function.inputs(), true, pins);
                    if (!function.pure()) {
                        pins.add(executionOut(RigNodeKinds.THEN));
                    }
                    parameters(function.outputs(), false, pins);
                }
            }
            case RigNodeKinds.FUNCTION_ENTRY -> {
                RigGraph.Function function = context.enclosing();
                if (function != null) {
                    if (!function.pure()) {
                        pins.add(executionOut(RigNodeKinds.THEN));
                    }
                    // what the function is given comes out of where it starts
                    parameters(function.inputs(), false, pins);
                }
            }
            case RigNodeKinds.FUNCTION_RETURN -> {
                RigGraph.Function function = context.enclosing();
                if (function != null) {
                    if (!function.pure()) {
                        pins.add(executionIn());
                    }
                    parameters(function.outputs(), true, pins);
                }
            }
            default -> {
                // a sort of node this does not know has no pins to draw
            }
        }
        return pins;
    }

    /**
     * A node of the node library: its own pins, between an execution pin in and one out unless it only works values
     * out. A pin it changes in place is both an input and an output of the one name; what it remembers is no pin.
     */
    private static void unit(String ref, List<String> typeIds, List<Pin> pins) {
        RigUnitInfo unit;
        try {
            List<RigType<?>> types = new ArrayList<>();
            for (String id : typeIds) {
                RigType<?> type = RigType.byId(id);
                if (type == null) {
                    return;
                }
                types.add(type);
            }
            unit = RigUnits.resolve(ref, types);
        } catch (IllegalArgumentException e) {
            // a family not yet told what types it is used with, or told ones it has no member for
            return;
        }
        if (unit == null) {
            return;
        }
        if (!unit.isPure()) {
            pins.add(executionIn());
        }
        for (RigUnitInfo.Pin pin : unit.pins()) {
            if (pin.isInput()) {
                pins.add(new Pin(
                        pin.name(), pin.type(), true, pin.defaultValue(), pin.constant(), pin.doc(), pin.choices()));
            }
        }
        if (!unit.isPure()) {
            pins.add(executionOut(RigNodeKinds.THEN));
        }
        for (RigUnitInfo.Pin pin : unit.pins()) {
            if (pin.isOutput()) {
                pins.add(new Pin(pin.name(), pin.type(), false, null, false, pin.doc()));
            }
        }
    }

    private static void parameters(List<RigGraph.Parameter> parameters, boolean input, List<Pin> pins) {
        for (RigGraph.Parameter parameter : parameters) {
            RigType<?> type = RigType.byId(parameter.type());
            if (type != null) {
                pins.add(new Pin(parameter.name(), type, input, null, false, ""));
            }
        }
    }

    private static Pin executionIn() {
        return new Pin(RigNodeKinds.EXECUTE, null, true, null, false, "");
    }

    private static Pin executionOut(String name) {
        return new Pin(name, null, false, null, false, "");
    }

    private static Pin in(String name, RigType<?> type) {
        return new Pin(name, type, true, null, false, "");
    }

    private static Pin out(String name, RigType<?> type) {
        return new Pin(name, type, false, null, false, "");
    }
}
