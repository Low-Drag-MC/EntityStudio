package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The Details rows of a Control Rig node for what it carries across besides the pose: which of the rig's variables
 * and controls are pins, which curves go to and from which variables, and which events the rig runs.
 *
 * <p>Nothing here is typed that can be picked: the variables, controls and events offered are the ones the chosen rig
 * has. A curve's name is typed, because the curves a graph carries come from whatever clips play in it and are not a
 * list anybody holds.
 *
 * <p>Every row writes through to the node's option as it is edited; the lists are packed into one text option each
 * ({@link ControlRigBindings}), which is what the graph saves and the compiler reads.
 */
final class ControlRigBindingRows {

    static final String PINS = "es.control_rig_node.category.pins";
    static final String CURVES = "es.control_rig_node.category.curves";
    static final String EVENTS = "es.control_rig_node.category.events";

    private ControlRigBindingRows() {}

    // ----------------------------------------------------------------------------------------- what a rig offers

    /** The variables and controls of a rig that a pin can drive, variables first, in the rig's own order. */
    static List<ControlRigBindings.PinSpec> offeredPins(@Nullable ControlRigDefinition rig) {
        List<ControlRigBindings.PinSpec> pins = new ArrayList<>();
        if (rig == null) {
            return pins;
        }
        for (RigVariables.Variable variable : rig.variables().variables()) {
            if (variable.isPublic() && !variable.readOnly() && ControlRigBindings.isPinnable(variable.type())) {
                pins.add(new ControlRigBindings.PinSpec(
                        ControlRigBindings.Target.VARIABLE,
                        ControlRigBindings.isVector(variable.type()),
                        variable.name()));
            }
        }
        for (RigElement element : rig.hierarchy().elementsOfType(RigElementType.CONTROL)) {
            RigControlElement control = (RigControlElement) element;
            RigControlType type = control.settings().controlType;
            if (control.settings().isAnimatable() && ControlRigBindings.isPinnable(type)) {
                pins.add(new ControlRigBindings.PinSpec(
                        ControlRigBindings.Target.CONTROL, ControlRigBindings.isVector(type), control.name()));
            }
        }
        return pins;
    }

    /** Whether a pin is an on-off one: a boolean variable or control of the rig. */
    static boolean isBoolean(@Nullable ControlRigDefinition rig, ControlRigBindings.PinSpec pin) {
        if (rig == null || pin.vector()) {
            return false;
        }
        if (pin.target() == ControlRigBindings.Target.VARIABLE) {
            int index = rig.variables().index(pin.name());
            return index >= 0 && rig.variables().variables().get(index).type() == RigType.BOOL;
        }
        RigControlElement control = rig.hierarchy().findControl(pin.name());
        return control != null && control.settings().controlType == RigControlType.BOOL;
    }

    /**
     * What an unwired pin starts at, as three numbers of which a number pin has the first: the variable's own
     * default or the control's initial value, so that making either a pin changes nothing. A scale control ticked
     * and left alone would otherwise be driven to a scale of nothing.
     */
    static Vector3f pinDefault(@Nullable ControlRigDefinition rig, ControlRigBindings.PinSpec pin) {
        Vector3f value = new Vector3f();
        if (rig == null) {
            return value;
        }
        if (pin.target() == ControlRigBindings.Target.VARIABLE) {
            int index = rig.variables().index(pin.name());
            Object set =
                    index < 0 ? null : rig.variables().variables().get(index).defaultValue();
            if (set instanceof Boolean flag) {
                value.x = flag ? 1f : 0f;
            } else if (set instanceof Number number) {
                value.x = number.floatValue();
            } else if (set instanceof Vector3fc vector) {
                value.set(vector);
            } else if (set instanceof Vector2fc vector) {
                value.set(vector.x(), vector.y(), 0f);
            }
            return value;
        }
        // Read off a copy: reading a hierarchy works values out and keeps them, and the definition's own is shared
        // with every rig running from it.
        RigHierarchy authored = new RigHierarchy();
        authored.copyFrom(rig.hierarchy());
        RigControlElement control = authored.findControl(pin.name());
        if (control != null) {
            RigControlValue initial =
                    authored.getControlValue(control, RigControlValueType.INITIAL, new RigControlValue());
            value.set(initial.values[0], initial.values[1], initial.values[2]);
        }
        return value;
    }

    private static List<String> numberVariables(@Nullable ControlRigDefinition rig, boolean writable) {
        List<String> names = new ArrayList<>();
        if (rig == null) {
            return names;
        }
        for (RigVariables.Variable variable : rig.variables().variables()) {
            if (variable.isPublic() && variable.type() == RigType.FLOAT && !(writable && variable.readOnly())) {
                names.add(variable.name());
            }
        }
        return names;
    }

    // ------------------------------------------------------------------------------------------------- the pins

    /**
     * A tick box for each variable and control the rig offers. One that is ticked and the rig no longer has (the rig
     * was changed, or is chosen by a pin and so not known here) is still listed, so that it can be unticked.
     */
    static Configurator pins(ControlRigEditorNode node) {
        return new ConfiguratorGroup(PINS, false) {
            private List<ControlRigBindings.PinSpec> builtFor = List.of();

            {
                rebuild(listed(node));
            }

            private void rebuild(List<ControlRigBindings.PinSpec> listed) {
                removeAllConfigurators();
                builtFor = listed;
                for (ControlRigBindings.PinSpec pin : listed) {
                    addConfigurator(new BooleanConfigurator(
                                    pin.name(),
                                    () -> node.pins().contains(pin),
                                    on -> node.setPin(pin, on),
                                    false,
                                    true)
                            .setTips(
                                    pin.target() == ControlRigBindings.Target.CONTROL
                                            ? "es.control_rig_node.pin.control.tips"
                                            : "es.control_rig_node.pin.variable.tips"));
                }
                if (listed.isEmpty()) {
                    // a line that says so: an empty group reads as rows that failed to load
                    addConfigurator(new Configurator("es.control_rig_node.category.pins.empty")
                            .setTips("es.control_rig_node.category.pins.none"));
                }
            }

            /**
             * The rows follow the rig: the inspector is built once, when the node is selected, and choosing a rig
             * after that changes what there is to tick. On the tick after, not inside the selector's own click.
             */
            @Override
            public void screenTick() {
                super.screenTick();
                List<ControlRigBindings.PinSpec> listed = listed(node);
                if (!listed.equals(builtFor)) {
                    rebuild(listed);
                }
            }
        };
    }

    private static List<ControlRigBindings.PinSpec> listed(ControlRigEditorNode node) {
        List<ControlRigBindings.PinSpec> listed = new ArrayList<>(offeredPins(node.rigDefinition()));
        for (ControlRigBindings.PinSpec pin : node.pins()) {
            if (!listed.contains(pin)) {
                listed.add(pin);
            }
        }
        return listed;
    }

    // ----------------------------------------------------------------------------------------------- the curves

    /** One row of either curve list while it is edited: the same shape both ways round. */
    static final class CurveRow {
        String curve = "";
        String variable = "";
    }

    static Configurator curves(ControlRigEditorNode node) {
        ConfiguratorGroup group = new ConfiguratorGroup(CURVES, false);
        group.addConfigurator(curveList(
                        "es.control_rig_node.curve_inputs",
                        "es.control_rig_node.curve_inputs.row",
                        node::curveInputRows,
                        node::setCurveInputRows,
                        () -> numberVariables(node.rigDefinition(), true),
                        "es_control_rig_curve_in")
                .setTips("es.control_rig_node.curve_inputs.tips"));
        group.addConfigurator(curveList(
                        "es.control_rig_node.curve_outputs",
                        "es.control_rig_node.curve_outputs.row",
                        node::curveOutputRows,
                        node::setCurveOutputRows,
                        () -> numberVariables(node.rigDefinition(), false),
                        "es_control_rig_curve_out")
                .setTips("es.control_rig_node.curve_outputs.tips"));
        return group;
    }

    private static Configurator curveList(
            String title,
            String rowTitle,
            Supplier<List<CurveRow>> source,
            Consumer<List<CurveRow>> sink,
            Supplier<List<String>> variables,
            String buttonId) {
        ArrayConfiguratorGroup<CurveRow> list = new RigRowList<>(title, source, variables, (get, set) -> {
            ConfiguratorGroup row = new ConfiguratorGroup(rowTitle, false);
            row.addConfigurator(new StringConfigurator(
                            "es.control_rig_node.curve",
                            () -> get.get().curve,
                            text -> {
                                get.get().curve = text;
                                set.accept(get.get());
                            },
                            "",
                            true)
                    .setTips("es.control_rig_node.curve.tips"));
            row.addConfigurator(new SelectorConfigurator<>(
                            "es.control_rig_node.variable",
                            () -> get.get().variable,
                            name -> {
                                get.get().variable = name;
                                set.accept(get.get());
                            },
                            "",
                            true,
                            withCurrent(variables.get(), get.get().variable),
                            name -> name.isEmpty() ? "es.asset_ref.none" : name)
                    .setTips("es.control_rig_node.variable.tips"));
            return row;
        });
        list.setAddDefault(CurveRow::new);
        list.setCanAdd(true);
        list.setCanRemove(row -> true);
        list.setCanReorder(true);
        list.setOnUpdate(sink);
        list.addButton.setId(buttonId + "_add");
        list.removeButton.setId(buttonId + "_remove");
        return list;
    }

    // ------------------------------------------------------------------------------------------ the event queue

    /** One event of the queue while it is edited. */
    static final class EventRow {
        String event = RigEvents.FORWARDS_SOLVE;
    }

    static Configurator events(ControlRigEditorNode node) {
        ArrayConfiguratorGroup<EventRow> list = new RigRowList<>(
                EVENTS,
                node::eventRows,
                () -> offeredEvents(node.rigDefinition()),
                (get, set) -> new SelectorConfigurator<>(
                                "es.control_rig_node.event",
                                () -> get.get().event,
                                name -> {
                                    get.get().event = name;
                                    set.accept(get.get());
                                },
                                RigEvents.FORWARDS_SOLVE,
                                true,
                                withCurrent(offeredEvents(node.rigDefinition()), get.get().event),
                                ControlRigBindingRows::eventLabel)
                        .setTips("es.control_rig_node.event.tips"));
        list.setAddDefault(EventRow::new);
        list.setCanAdd(true);
        list.setCanRemove(row -> true);
        list.setCanReorder(true);
        list.setOnUpdate(node::setEventRows);
        list.addButton.setId("es_control_rig_event_add");
        list.removeButton.setId("es_control_rig_event_remove");
        return list;
    }

    /** What a row shows for an event: the rig's own events by the names their author gave them. */
    private static String eventLabel(String event) {
        return switch (event) {
            case RigEvents.FORWARDS_SOLVE -> "es.control_rig.event.forwards_solve";
            case RigEvents.BACKWARDS_SOLVE -> "es.control_rig.event.backwards_solve";
            case RigEvents.CONSTRUCTION -> "es.control_rig.event.construction";
            default -> event;
        };
    }

    /**
     * A list whose rows offer choices the chosen rig decides. The inspector is built once, when the node is selected,
     * and a rig chosen after that offers other variables and events: the rows are built again when what is offered
     * changes, on the tick after and not inside the selector's own click.
     */
    private static final class RigRowList<T> extends ArrayConfiguratorGroup<T> {
        private final Supplier<List<String>> offered;
        private List<String> builtFor;

        RigRowList(
                String name, Supplier<List<T>> source, Supplier<List<String>> offered, IConfiguratorProvider<T> row) {
            super(name, false, source, row, true);
            this.offered = offered;
            this.builtFor = offered.get();
        }

        @Override
        public void screenTick() {
            List<String> now = offered.get();
            if (!now.equals(builtFor)) {
                builtFor = now;
                for (Configurator configurator : new ArrayList<>(getConfigurators())) {
                    if (configurator instanceof ArrayConfiguratorGroup.ItemConfigurator) {
                        removeConfigurator(configurator);
                    }
                }
                setSelected(null);
                // the rows come back from the source in super.screenTick(), built against the rig there is now
            }
            super.screenTick();
        }
    }

    private static List<String> offeredEvents(@Nullable ControlRigDefinition rig) {
        List<String> events = new ArrayList<>(RigEvents.QUEUEABLE);
        if (rig != null) {
            events.addAll(rig.userEvents());
        }
        return events;
    }

    /** The choices, with what is chosen now among them even when the rig no longer offers it. */
    private static List<String> withCurrent(List<String> offered, String current) {
        List<String> choices = new ArrayList<>(offered);
        if (!choices.contains(current)) {
            choices.add(0, current);
        }
        return choices;
    }
}
