package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.render.ControlRigDebugRenderer;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * The Control Rigs a component runs — an animation blueprint's Control Rig nodes, or a Control Rig component's one
 * rig: for each, what it is made of, whether it still runs, what it has said, its variables and its controls as they
 * are now; and in the window, where there is time to watch it, what a frame of it costs and which of its nodes that
 * goes on.
 *
 * <p>Looking at a rig here also draws it in the world ({@link ControlRigDebugRenderer}): its controls' shapes and
 * what its nodes asked to have drawn, which in a game is drawn for nobody else.
 *
 * <p>Client only, as every pose is (doc 16 §4.1): this is this machine's copy, the one the body is drawn from.
 *
 * <p>The window's section ({@link ControlRigDebugSection}) shows a rig on its graphs, as the rig editor does, and
 * watches the rig run ({@link RigDebugger}) for as long as it is in sight and no longer: a watched rig is timed
 * instruction by instruction, which is not what a game should be paying for unseen.
 *
 * @param <C> the component the rigs are found on
 */
public final class ControlRigDebugger<C> implements ComponentDebugger<C> {

    /** A rig a component runs: the reference it is named by, the rig (null while none could be made), its weight. */
    public record Running(String ref, @Nullable ControlRig rig, float alpha) {}

    /** An animation blueprint's: one rig a Control Rig node, at the node's alpha. */
    public static final ControlRigDebugger<AnimationBlueprintComponent> BLUEPRINT =
            new ControlRigDebugger<>(ControlRigDebugger::blueprintRigs, "this blueprint has no Control Rig node");

    /** A Control Rig component's: its one rig, whole. */
    public static final ControlRigDebugger<ControlRigComponent> COMPONENT =
            new ControlRigDebugger<>(ControlRigDebugger::componentRigs, "this component names no rig");

    /** At most this many variables, controls or messages listed one by one; the rest counted. */
    private static final int LISTED = 16;

    /** How many of a rig's nodes are named as where its time goes. */
    private static final int HOTTEST = 3;

    private final Function<C, List<Running>> rigs;
    private final String none;

    private ControlRigDebugger(Function<C, List<Running>> rigs, String none) {
        this.rigs = rigs;
        this.none = none;
    }

    @Override
    public String titleKey() {
        return "es.debugger.section.control_rig";
    }

    @Override
    public void describe(DebugContext<C> context, List<DebugLine> into) {
        lines(context.local(), rig -> null, false, into);
    }

    @Override
    public void describeBrief(DebugContext<C> context, List<DebugLine> into) {
        lines(context.local(), rig -> null, true, into);
    }

    @Override
    public DebugSection createSection(DebugContext<C> context) {
        return new ControlRigDebugSection<>(context, this);
    }

    /** The rigs {@code component} runs now, in order; none for none. */
    List<Running> running(@Nullable C component) {
        return component == null ? List.of() : rigs.apply(component);
    }

    private static List<Running> blueprintRigs(AnimationBlueprintComponent component) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return List.of();
        }
        List<Running> found = new ArrayList<>();
        for (ControlRigNode node : instance.nodesOf(ControlRigNode.class)) {
            found.add(new Running(node.rigRef(instance), node.rig(instance), node.actualAlpha(instance)));
        }
        return found;
    }

    private static List<Running> componentRigs(ControlRigComponent component) {
        String ref = component.controlRigRef().ref();
        return ref.isEmpty() ? List.of() : List.of(new Running(ref, component.currentRig(), 1f));
    }

    /** The rigs {@code component} runs now, each with the reference that names it. */
    Map<ControlRig, String> rigsOf(@Nullable C component) {
        Map<ControlRig, String> made = new IdentityHashMap<>();
        for (Running each : running(component)) {
            if (each.rig() != null) {
                made.put(each.rig(), each.ref());
            }
        }
        return made;
    }

    /**
     * Every rig of a component, described, and said to be looked at so that it is drawn in the world.
     *
     * @param watching the debugger watching a rig, or null for a rig nobody is timing
     */
    void lines(@Nullable C component, Function<ControlRig, RigDebugger> watching, boolean brief, List<DebugLine> into) {
        List<Running> found = running(component);
        if (!found.isEmpty()) {
            // A rig is read below, and on a frame nothing of its body was drawn the workers may still be running
            // it: what it has said is a list being added to, and a control's place is worked out as it is asked
            // for.
            ESAnimParallel.await();
        }
        if (found.isEmpty()) {
            if (!brief) {
                into.add(new DebugLine("  " + none, DIM));
            }
            return;
        }
        for (Running each : found) {
            String name = shortName(each.ref());
            ControlRig rig = each.rig();
            if (rig == null) {
                into.add(
                        new DebugLine("  " + name + ": no rig made, its asset was not found or does not compile", BAD));
                continue;
            }
            ControlRigDebugRenderer.show(rig);
            describe(rig, name, each.alpha(), watching.apply(rig), brief, into);
        }
    }

    /** The asset's own name out of a reference to it: what comes after the last slash, without what says its kind. */
    static String shortName(String ref) {
        if (ref.isEmpty()) {
            return "(no rig chosen)";
        }
        String name = ref.substring(ref.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * One rig as lines, from the rig alone: so that what is said can be said of any rig, whoever runs it.
     *
     * @param alpha    how much of the rig's pose the blueprint takes, 0 to 1
     * @param watching the debugger watching it, for what a frame costs; null for none
     */
    public static void describe(
            ControlRig rig,
            String name,
            float alpha,
            @Nullable RigDebugger watching,
            boolean brief,
            List<DebugLine> into) {
        RigHierarchy hierarchy = rig.hierarchy();
        int[] counts = new int[RigElementType.count()];
        for (int i = 0, n = hierarchy.size(); i < n; i++) {
            counts[hierarchy.get(i).key().type().ordinal()]++;
        }
        into.add(new DebugLine(name, HEADING));
        into.add(new DebugLine(
                "  " + hierarchy.size() + " elements: "
                        + counts[RigElementType.BONE.ordinal()] + " bones, "
                        + counts[RigElementType.CONTROL.ordinal()] + " controls, "
                        + counts[RigElementType.NULL.ordinal()] + " nulls, "
                        + counts[RigElementType.SOCKET.ordinal()] + " sockets, "
                        + counts[RigElementType.CURVE.ordinal()] + " curves",
                WHITE));
        StringBuilder events = new StringBuilder();
        for (String event : RigEvents.QUEUEABLE) {
            if (rig.supportsEvent(event)) {
                events.append(events.isEmpty() ? "" : ", ").append(event);
            }
        }
        into.add(new DebugLine(
                String.format(Locale.ROOT, "  weight %.2f · has: %s", alpha, events.isEmpty() ? "no event" : events),
                alpha < 1f - 1e-3f ? MODIFIED : DIM));
        if (rig.hasFailed()) {
            into.add(new DebugLine("  stopped: it broke while running, and runs no more until it starts over", BAD));
        }
        List<RigContext.Message> messages = rig.context().messages();
        if (watching != null && watching.rig() == rig && watching.isWatching()) {
            into.add(new DebugLine(
                    "  " + watching.instructionCount() + " instructions · " + micros(watching.totalAverageNanos())
                            + " a frame",
                    WHITE));
            for (RigDebugger.Hot hot : watching.hottest(HOTTEST)) {
                into.add(new DebugLine(
                        "    " + micros(hot.averageNanos()) + (hot.runs() > 1 ? " ×" + hot.runs() : "") + "  "
                                + hot.label(),
                        DIM));
            }
        }
        if (brief) {
            if (!messages.isEmpty()) {
                into.add(new DebugLine(
                        "  " + messages.size() + (messages.size() == 1 ? " message" : " messages"), worst(messages)));
            }
            return;
        }
        variables(rig.variables(), into);
        controls(hierarchy, into);
        if (!messages.isEmpty()) {
            into.add(new DebugLine("  Said", WHITE));
            for (int i = 0; i < messages.size() && i < LISTED; i++) {
                RigContext.Message message = messages.get(i);
                into.add(new DebugLine(
                        "    " + message.severity().name().toLowerCase(Locale.ROOT)
                                + (message.event().isEmpty() ? "" : " · " + message.event()) + " · "
                                + message.text(),
                        colour(message.severity())));
            }
            more(messages.size(), into);
        }
    }

    private static void variables(RigVariables variables, List<DebugLine> into) {
        List<RigVariables.Variable> declared = variables.layout().variables();
        if (declared.isEmpty()) {
            return;
        }
        into.add(new DebugLine("  Variables", WHITE));
        for (int index = 0; index < declared.size() && index < LISTED; index++) {
            RigVariables.Variable variable = declared.get(index);
            String value = RigDebugger.describe(variable.type(), valueOf(variables, index));
            String role = !variable.isPublic() ? "its own" : variable.readOnly() ? "out" : "in";
            into.add(new DebugLine(
                    "    " + variable.name() + " = " + (value == null ? "(nothing)" : value) + "  (" + role + ")",
                    DIM));
        }
        more(declared.size(), into);
    }

    /** A variable's value now, whichever way its type is kept. */
    @Nullable
    private static Object valueOf(RigVariables variables, int index) {
        RigType<?> type = variables.type(index);
        return switch (type.lane()) {
            case FLOAT -> variables.getFloat(index);
            case INT -> {
                int raw = variables.getInt(index);
                if (type == RigType.BOOL) {
                    yield raw != 0;
                }
                if (type.isEnum()) {
                    Object[] constants = type.constants();
                    yield raw >= 0 && raw < constants.length ? constants[raw] : null;
                }
                yield raw;
            }
            default -> variables.get(index);
        };
    }

    private static void controls(RigHierarchy hierarchy, List<DebugLine> into) {
        List<RigControlElement> controls = new ArrayList<>();
        for (int i = 0, n = hierarchy.size(); i < n; i++) {
            RigElement each = hierarchy.get(i);
            if (each instanceof RigControlElement control) {
                controls.add(control);
            }
        }
        if (controls.isEmpty()) {
            return;
        }
        into.add(new DebugLine("  Controls", WHITE));
        RigControlValue value = new RigControlValue();
        Trs local = new Trs();
        for (int i = 0; i < controls.size() && i < LISTED; i++) {
            RigControlElement control = controls.get(i);
            hierarchy.getControlValue(control, RigControlValueType.CURRENT, value);
            String shown =
                    switch (control.settings().controlType) {
                        case BOOL -> String.valueOf(value.getBool());
                        case INTEGER -> String.valueOf(value.getInt());
                        case FLOAT, SCALE_FLOAT -> RigDebugger.describe(RigType.FLOAT, value.getFloat());
                        default -> RigDebugger.describe(RigType.TRANSFORM, hierarchy.getLocalTransform(control, local));
                    };
            into.add(new DebugLine(
                    "    " + control.key().name() + " = " + shown + "  ("
                            + control.settings().controlType.name().toLowerCase(Locale.ROOT) + ")",
                    DIM));
        }
        more(controls.size(), into);
    }

    private static void more(int size, List<DebugLine> into) {
        if (size > LISTED) {
            into.add(new DebugLine("    … " + (size - LISTED) + " more", DIM));
        }
    }

    private static int worst(List<RigContext.Message> messages) {
        int colour = DIM;
        for (RigContext.Message message : messages) {
            if (message.severity() == RigContext.Severity.ERROR) {
                return BAD;
            }
            if (message.severity() == RigContext.Severity.WARNING) {
                colour = MODIFIED;
            }
        }
        return colour;
    }

    private static int colour(RigContext.Severity severity) {
        return switch (severity) {
            case ERROR -> BAD;
            case WARNING -> MODIFIED;
            case INFO -> DIM;
        };
    }

    private static String micros(double nanos) {
        return String.format(Locale.ROOT, "%.1f µs", nanos / 1000.0);
    }
}
