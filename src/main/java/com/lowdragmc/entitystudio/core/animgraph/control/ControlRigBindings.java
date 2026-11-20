package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.animgraph.nodes.VectorPin;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * What a Control Rig node carries across between the graph it is in and the rig it runs, besides the pose: pins of
 * the graph that drive variables and controls of the rig, curves of the graph read into variables, variables written
 * out as curves, and an event queue of the node's own.
 *
 * <p>By name, and resolved against the rig the node is running when it has one: a node can be given another rig
 * while it runs, and a name the rig does not have is simply not driven.
 *
 * @implNote Unreal's {@code FAnimNode_ControlRig}: the exposed variables and controls of
 *     {@code FAnimNode_CustomProperty}, {@code InputMapping} and {@code OutputMapping}, and {@code EventQueue}.
 */
public final class ControlRigBindings {

    /** What a pin drives. */
    public enum Target {
        /** A public variable of the rig. */
        VARIABLE,
        /** A control: its value, as an animator would set it. */
        CONTROL
    }

    /**
     * One pin. A number, a whole number and a boolean come through {@code value} (a boolean is "not zero"); a
     * vector through {@code vector}. Exactly one of the two is set.
     */
    public record Input(Target target, String name, @Nullable ValuePin value, @Nullable VectorPin vector) {

        public Input {
            if ((value == null) == (vector == null)) {
                throw new IllegalArgumentException(name + " needs a value pin or a vector pin, and not both");
            }
        }

        public static Input variable(String name, ValuePin value) {
            return new Input(Target.VARIABLE, name, value, null);
        }

        public static Input variable(String name, VectorPin vector) {
            return new Input(Target.VARIABLE, name, null, vector);
        }

        public static Input control(String name, ValuePin value) {
            return new Input(Target.CONTROL, name, value, null);
        }

        public static Input control(String name, VectorPin vector) {
            return new Input(Target.CONTROL, name, null, vector);
        }
    }

    /** A curve of the pose flowing in, read into a number variable of the rig each frame. */
    public record CurveInput(String curve, String variable) {}

    /** A number variable of the rig, written out as a curve each frame. */
    public record CurveOutput(String variable, String curve) {}

    // ------------------------------------------------------------------------- as a graph's node holds them

    /** The node options these are kept in, as text, and the port a pin is on. */
    public static final String OPTION_PINS = "rigPins";

    public static final String OPTION_CURVE_INPUTS = "curveInputs";
    public static final String OPTION_CURVE_OUTPUTS = "curveOutputs";
    public static final String OPTION_EVENT_QUEUE = "eventQueue";

    private static final String ENTRY_SEPARATOR = ";";
    private static final String FIELD_SEPARATOR = ",";
    private static final String PAIR_SEPARATOR = ">";

    /**
     * One pin as the node declares it, before there is a graph to wire it into: what it drives, and whether it is a
     * number or a vector, which decides the kind of port it is.
     */
    public record PinSpec(Target target, boolean vector, String name) {}

    // ---- what a pin can drive: a number or a vector, which is all a graph's pin carries

    /** Whether a variable of this type is set from a vector pin rather than a number pin. */
    public static boolean isVector(RigType<?> type) {
        return type == RigType.VECTOR3 || type == RigType.VECTOR2;
    }

    /** Whether a pin can set a variable of this type at all. */
    public static boolean isPinnable(RigType<?> type) {
        return type == RigType.FLOAT || type == RigType.INT || type == RigType.BOOL || isVector(type);
    }

    /** Whether a control of this kind is set from a vector pin rather than a number pin. */
    public static boolean isVector(RigControlType type) {
        return type == RigControlType.POSITION
                || type == RigControlType.SCALE
                || type == RigControlType.ROTATOR
                || type == RigControlType.VECTOR2D;
    }

    /** Whether a pin can set a control of this kind at all: the transforms it cannot. */
    public static boolean isPinnable(RigControlType type) {
        return isVector(type)
                || type == RigControlType.FLOAT
                || type == RigControlType.SCALE_FLOAT
                || type == RigControlType.INTEGER
                || type == RigControlType.BOOL;
    }

    /**
     * The port a declared pin is on. By what it drives and not by its place in the list, so that a pin taken off
     * the node leaves the wires of the others on the pins they were drawn to.
     */
    public static String pinPort(PinSpec pin) {
        // letters, digits and underscores only: a graph editor reads a dot in a port's id as a port inside a port
        StringBuilder port = new StringBuilder(pin.target() == Target.CONTROL ? "rigControl_" : "rigVariable_");
        for (int i = 0; i < pin.name().length(); i++) {
            char c = pin.name().charAt(i);
            port.append(Character.isLetterOrDigit(c) ? c : '_');
        }
        return port.toString();
    }

    /** {@code variable,number,Reach;control,vector,Hand}: in the order their ports are listed. */
    public static String writePins(List<PinSpec> pins) {
        StringBuilder text = new StringBuilder();
        for (PinSpec pin : pins) {
            if (!text.isEmpty()) {
                text.append(ENTRY_SEPARATOR);
            }
            text.append(pin.target() == Target.CONTROL ? "control" : "variable")
                    .append(FIELD_SEPARATOR)
                    .append(pin.vector() ? "vector" : "number")
                    .append(FIELD_SEPARATOR)
                    .append(pin.name());
        }
        return text.toString();
    }

    /** What {@link #writePins} wrote. An entry that is not three fields is left out. */
    public static List<PinSpec> parsePins(@Nullable String text) {
        List<PinSpec> pins = new java.util.ArrayList<>();
        for (String entry : entries(text)) {
            String[] fields = entry.split(FIELD_SEPARATOR, 3);
            if (fields.length == 3 && !fields[2].isEmpty()) {
                pins.add(new PinSpec(
                        fields[0].equals("control") ? Target.CONTROL : Target.VARIABLE,
                        fields[1].equals("vector"),
                        fields[2]));
            }
        }
        return pins;
    }

    /** {@code Curve>Variable;Other>Reach}. */
    public static String writeCurveInputs(List<CurveInput> inputs) {
        StringBuilder text = new StringBuilder();
        for (CurveInput input : inputs) {
            if (!text.isEmpty()) {
                text.append(ENTRY_SEPARATOR);
            }
            text.append(input.curve()).append(PAIR_SEPARATOR).append(input.variable());
        }
        return text.toString();
    }

    public static List<CurveInput> parseCurveInputs(@Nullable String text) {
        List<CurveInput> inputs = new java.util.ArrayList<>();
        for (String entry : entries(text)) {
            int at = entry.indexOf(PAIR_SEPARATOR);
            if (at > 0 && at < entry.length() - 1) {
                inputs.add(new CurveInput(entry.substring(0, at), entry.substring(at + 1)));
            }
        }
        return inputs;
    }

    /** {@code Variable>Curve;Reach>Other}. */
    public static String writeCurveOutputs(List<CurveOutput> outputs) {
        StringBuilder text = new StringBuilder();
        for (CurveOutput output : outputs) {
            if (!text.isEmpty()) {
                text.append(ENTRY_SEPARATOR);
            }
            text.append(output.variable()).append(PAIR_SEPARATOR).append(output.curve());
        }
        return text.toString();
    }

    public static List<CurveOutput> parseCurveOutputs(@Nullable String text) {
        List<CurveOutput> outputs = new java.util.ArrayList<>();
        for (String entry : entries(text)) {
            int at = entry.indexOf(PAIR_SEPARATOR);
            if (at > 0 && at < entry.length() - 1) {
                outputs.add(new CurveOutput(entry.substring(0, at), entry.substring(at + 1)));
            }
        }
        return outputs;
    }

    /** {@code Forwards Solve;Recoil}; nothing for the rig's own queue. */
    public static String writeEventQueue(List<String> events) {
        return String.join(ENTRY_SEPARATOR, events);
    }

    public static List<String> parseEventQueue(@Nullable String text) {
        return entries(text);
    }

    private static List<String> entries(@Nullable String text) {
        List<String> entries = new java.util.ArrayList<>();
        if (text == null) {
            return entries;
        }
        for (String entry : text.split(ENTRY_SEPARATOR)) {
            String trimmed = entry.trim();
            if (!trimmed.isEmpty()) {
                entries.add(trimmed);
            }
        }
        return entries;
    }

    public static final ControlRigBindings NONE = new ControlRigBindings(List.of(), List.of(), List.of(), List.of());

    private final Input[] inputs;
    private final CurveInput[] curveInputs;
    private final CurveOutput[] curveOutputs;
    private final String[] eventQueue;

    /**
     * @param eventQueue the events the rig runs each frame, in order; empty for the rig's own queue
     */
    public ControlRigBindings(
            List<Input> inputs, List<CurveInput> curveInputs, List<CurveOutput> curveOutputs, List<String> eventQueue) {
        this.inputs = inputs.toArray(Input[]::new);
        this.curveInputs = curveInputs.toArray(CurveInput[]::new);
        this.curveOutputs = curveOutputs.toArray(CurveOutput[]::new);
        this.eventQueue = eventQueue.toArray(String[]::new);
    }

    public int inputCount() {
        return inputs.length;
    }

    public Input input(int index) {
        return inputs[index];
    }

    public int curveInputCount() {
        return curveInputs.length;
    }

    public CurveInput curveInput(int index) {
        return curveInputs[index];
    }

    public int curveOutputCount() {
        return curveOutputs.length;
    }

    public CurveOutput curveOutput(int index) {
        return curveOutputs[index];
    }

    /** The node's own event queue; empty for the rig's. A copy: the node hands it to each rig it makes. */
    public String[] eventQueue() {
        return eventQueue.clone();
    }

    public boolean hasEventQueue() {
        return eventQueue.length > 0;
    }
}
