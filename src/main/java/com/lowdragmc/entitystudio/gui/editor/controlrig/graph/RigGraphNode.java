package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigValueRows;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortConnectorUI;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A node of a rig graph in the editor: any node. It holds what a node of the graph the game runs holds
 * ({@code RigGraph.Node}: what sort of node, what it is a node of, the types and the count it is used with), and
 * draws the pins that sort of node has ({@link RigNodeShape}). So there is one node class for the whole node
 * library and the graph's own machinery, and a node registered in Java by anybody is in the editor without anything
 * being written for it.
 *
 * <p>The four are options of the node, hidden unless they are the node's to choose: a variable's node shows which
 * variable, a node over any type shows the type, a sequence shows how many steps. Changing one draws the node again
 * with the pins it then has; a wire on a pin that is still there stays.
 *
 * <p>A value typed on a pin is the pin's own (kept as the type's text, {@link RigTypeHandles#codec}). A pin that is
 * typed and never wired ({@code RigUnit.Pin#constant}) is an option and has no connector.
 */
@NodeAttribute(name = "es.rig_node", group = "es_rig", graphTypes = RigEditorGraph.class)
public class RigGraphNode extends Node {

    public static final String KIND = "node_kind";
    public static final String REF = "node_ref";
    public static final String TYPES = "node_types";
    public static final String COUNT = "node_count";

    /**
     * The number the node has in the graph the game runs, for a node drawn from such a graph; -1 for one put down in
     * the editor, which is given a number when the graph is made. Kept so that a graph drawn and made again has its
     * nodes by the same numbers: what is said of a rig running elsewhere (which node ran, where it stopped) is said
     * by them.
     */
    public static final String NUMBER = "node_number";

    /**
     * What the output of a pin a node changes in place is called, after the pin's name. The editor tells a pasted
     * wire's ends by id alone, inputs first: an output with its input's id would be pasted as a wire from the input.
     */
    public static final String OUT_SUFFIX = "#out";

    public RigGraphNode() {}

    // ---------------------------------------------------------------------------------------------- what it is

    public String kind() {
        return text(KIND);
    }

    public String ref() {
        return text(REF);
    }

    /** The ids of the types the node is used with. */
    public List<String> types() {
        String joined = text(TYPES);
        return joined.isEmpty() ? List.of() : List.of(joined.split(","));
    }

    public int count() {
        var option = getNodeOptionById(COUNT);
        Object value = option == null
                ? null
                : option.tryGetValue(Object.class).result().orElse(null);
        return value instanceof Number number ? Math.max(0, number.intValue()) : 0;
    }

    /** See {@link #NUMBER}: the node's number in the graph it was drawn from, or -1. */
    public int number() {
        var option = getNodeOptionById(NUMBER);
        Object value = option == null
                ? null
                : option.tryGetValue(Object.class).result().orElse(null);
        return value instanceof Number number ? number.intValue() : -1;
    }

    private String text(String optionId) {
        var option = getNodeOptionById(optionId);
        Object value = option == null
                ? null
                : option.tryGetValue(Object.class).result().orElse(null);
        return value instanceof String string ? string : "";
    }

    /** The graph this node is in, or null for a node not in a rig graph (one being made for a menu). */
    @Nullable
    private RigEditorGraph graph() {
        var model = getNodeModel();
        var graphModel = model == null ? null : model.getGraphModel();
        return graphModel instanceof CustomGraphModelImpl custom && custom.getGraph() instanceof RigEditorGraph graph
                ? graph
                : null;
    }

    /** The pins this node has, as what it is and the graph it is in say. */
    public List<RigNodeShape.Pin> shape() {
        RigEditorGraph graph = graph();
        return RigNodeShape.of(
                kind(), ref(), types(), count(), graph == null ? RigNodeShape.Context.NONE : graph.shapeContext());
    }

    /** The id of the port a pin of the shape is drawn as. */
    public static String portId(List<RigNodeShape.Pin> shape, RigNodeShape.Pin pin) {
        if (pin.input()) {
            return pin.name();
        }
        for (RigNodeShape.Pin other : shape) {
            if (other.input() && other.name().equals(pin.name())) {
                return pin.name() + OUT_SUFFIX;
            }
        }
        return pin.name();
    }

    /** The pin a port's id names: an output's without what tells it from an input of the same name. */
    public static String pinName(String portId) {
        return portId.endsWith(OUT_SUFFIX) ? portId.substring(0, portId.length() - OUT_SUFFIX.length()) : portId;
    }

    // -------------------------------------------------------------------------------------------------- options

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption(KIND, TypeHandles.STRING)
                .withDefaultValue("")
                .withoutConfigurator()
                .build();
        String kind = kind();
        var ref = context.addOption(REF, TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.rig.option.ref." + (kind.isEmpty() ? "none" : kind)));
        if (kind.equals(RigNodeKinds.GET_VARIABLE)
                || kind.equals(RigNodeKinds.SET_VARIABLE)
                || kind.equals(RigNodeKinds.CALL)
                || kind.equals(RigNodeKinds.EVENT)
                || kind.equals(RigNodeKinds.INVOKE)) {
            // the kinds whose reference is the author's to choose, and so is shown
            ref.withTooltips(Tooltips.of(Component.translatable("es.rig.option.ref." + kind + ".tips")));
        }
        switch (kind) {
            case RigNodeKinds.GET_VARIABLE, RigNodeKinds.SET_VARIABLE ->
                ref.withConfigurable((value, type) -> nameList(value, this::variableNames));
            case RigNodeKinds.CALL -> ref.withConfigurable((value, type) -> nameList(value, this::functionNames));
            case RigNodeKinds.EVENT -> {
                // a name: an event of the author's own is named here (see below for the rig's own)
            }
            case RigNodeKinds.INVOKE -> ref.withConfigurable((value, type) -> nameList(value, this::eventNames));
            default -> ref.withoutConfigurator();
        }
        var refOption = ref.build();
        // One of the rig's own events is what it is, and another of them is another node from the menu: nothing
        // to type. Said after the option is built, since what it holds cannot be asked for before.
        if (kind.equals(RigNodeKinds.EVENT) && RigEvents.isBuiltIn(ref()) && refOption instanceof NodeOption option) {
            option.portModel.setConfiguratorEnabled(false);
        }
        var types = context.addOption(TYPES, TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.rig.option.type"));
        List<String> offered = offeredTypes(kind);
        if (offered.isEmpty()) {
            types.withoutConfigurator();
        } else {
            // a box to search in and not a list: see RigTypeRow
            types.withConfigurable((value, type) -> IConfigurable.create(group -> {
                        var row = RigTypeRow.of(
                                "",
                                () -> value.getValue() instanceof String id ? id : "",
                                value::setValue,
                                () -> offered);
                        row.searchComponent.layout(l -> l.minWidth(TYPE_WIDTH));
                        group.addConfigurator(row);
                    }))
                    .withTooltips(Tooltips.of(Component.translatable("es.rig.option.type.tips")));
        }
        types.build();
        var count = context.addOption(COUNT, TypeHandles.INT)
                .withDefaultValue(0)
                .withDisplayName(Component.translatable("es.rig.option.count." + (kind.isEmpty() ? "none" : kind)));
        if (!counted(kind)) {
            count.withoutConfigurator();
        } else {
            count.withTooltips(Tooltips.of(Component.translatable("es.rig.option.count." + kind + ".tips")));
        }
        count.build();
        context.addOption(NUMBER, TypeHandles.INT)
                .withDefaultValue(-1)
                .withoutConfigurator()
                .build();
        // the pins that are typed and never wired are options too, each of its pin's type
        for (RigNodeShape.Pin pin : shape()) {
            if (pin.input() && pin.constant() && !pin.isExecution()) {
                var option = context.addOption(pin.name(), RigTypeHandles.of(pin.type()))
                        .withDisplayName(pinLabel(pin));
                Component tips = pinTips(pin);
                if (tips != null) {
                    option.withTooltips(Tooltips.of(tips));
                }
                if (RigTypeHandles.typed(pin.type())) {
                    Codec<Object> codec = RigTypeHandles.codec(pin.type());
                    if (codec != null) {
                        option.withCodec(codec);
                    }
                    Object start = fresh(pin.type(), pin.defaultValue());
                    if (start != null) {
                        option.withDefaultValue(start);
                    }
                }
                ITypeConfigurable rows = valueConfigurable(pin);
                if (rows != null) {
                    option.withConfigurable(rows);
                }
                option.build();
            }
        }
    }

    private List<String> variableNames() {
        List<String> names = new ArrayList<>();
        RigEditorGraph graph = graph();
        if (graph != null) {
            for (RigVariables.Variable variable : graph.host().variables()) {
                // an output is the host's to read and the rig's to set: nothing to keep it from being read here too
                names.add(variable.name());
            }
        }
        String current = ref();
        if (!current.isEmpty() && !names.contains(current)) {
            // one that is gone: still shown, so the node says what it wants
            names.add(current);
        }
        return names;
    }

    /** The events a node may run: those of the author's own the rig handles, and the one it names now. */
    private List<String> eventNames() {
        List<String> names = new ArrayList<>();
        RigEditorGraph graph = graph();
        if (graph != null) {
            names.addAll(graph.host().customEvents());
        }
        String current = ref();
        if (!current.isEmpty() && !names.contains(current)) {
            names.add(current);
        }
        return names;
    }

    /**
     * What the rows of a pin's value are made with on this node: the rig the graph belongs to, for a row that picks
     * one of its elements.
     *
     * @param folded whether a value of several rows starts folded: on the node, and not in the Details pane
     */
    public RigValueRows.Context valueContext(boolean folded) {
        return new RigValueRows.Context(
                () -> {
                    RigEditorGraph graph = graph();
                    return graph == null ? null : graph.host().hierarchy();
                },
                set -> {
                    RigEditorGraph graph = graph();
                    return graph == null ? null : graph.host().names(set);
                },
                folded);
    }

    /**
     * The rows a typed pin's value is set by on the node: the names of its set to pick from, for a pin of text that
     * says it is one of them; otherwise the rows the rig editor has for its type ({@link RigValueRows}), folded, for
     * a type the graph editor has no row of its own for. Null to leave it to the graph editor.
     */
    @Nullable
    private ITypeConfigurable valueConfigurable(RigNodeShape.Pin pin) {
        if (isPicked(pin)) {
            return (value, type) -> nameRow(value, pin.choices());
        }
        if (RigTypeHandles.editorsOwn(pin.type())) {
            return null;
        }
        return (value, type) -> IConfigurable.create(group -> {
            Configurator row = RigValueRows.row("", pin.type(), value::getValue, value::setValue, valueContext(true));
            if (row != null) {
                group.addConfigurator(row);
            }
        });
    }

    // ----------------------------------------------------------------------------------- typed in the Details pane

    /**
     * The pins that have a value typed on them now, by name: the inputs that can be typed and have no wire, and the
     * pins that are only ever typed. What the Details pane has a row for.
     */
    public List<String> typedPinNames() {
        List<String> names = new ArrayList<>();
        for (RigNodeShape.Pin pin : shape()) {
            if (isTypedNow(pin)) {
                names.add(pin.name());
            }
        }
        return names;
    }

    /**
     * What the Details pane's rows for this node are made from: each typed pin's name and type. A pin can keep its name
     * and change its type (a Switch by a number made one by an enum), and a row made for the old type would write the
     * wrong kind of value into it.
     */
    public List<String> detailsKey() {
        List<String> key = new ArrayList<>();
        for (RigNodeShape.Pin pin : shape()) {
            if (isTypedNow(pin)) {
                key.add(pin.name() + ":" + pin.type().id());
            }
        }
        return key;
    }

    private boolean isTypedNow(RigNodeShape.Pin pin) {
        if (!pin.input() || pin.isExecution() || !RigTypeHandles.typed(pin.type())) {
            return false;
        }
        PortModel port = valuePort(pin.name(), pin.constant());
        return port != null && port.isConfiguratorEnabled() && (pin.constant() || !port.isConnected());
    }

    /** Where a pin's typed value is held: its port, or for a pin that is only ever typed, its option. */
    @Nullable
    private PortModel valuePort(String name, boolean constant) {
        if (constant) {
            return getNodeOptionById(name) instanceof NodeOption option ? option.portModel : null;
        }
        return getNodeModel() instanceof NodeModel node ? node.getInputsById().get(name) : null;
    }

    /** How a row of the Details pane writes a pin: as one of the editor's edits, kept for undoing. */
    @FunctionalInterface
    public interface PinWrite {

        /** Makes {@code change}, a write of the pin called {@code pin}. */
        void write(String pin, Runnable change);
    }

    /**
     * A row for each pin with a value typed on it ({@link #typedPinNames}), open, under the pin's name and with its
     * description for a tip: the same rows as on the node, for the Details pane. Each reads the pin of this node as it
     * is when it is read, and writes it through {@code write}.
     */
    public List<Configurator> valueRows(PinWrite write) {
        List<Configurator> rows = new ArrayList<>();
        for (RigNodeShape.Pin pin : shape()) {
            if (!isTypedNow(pin)) {
                continue;
            }
            String name = pin.name();
            boolean constant = pin.constant();
            Supplier<Object> get = () -> {
                PortModel port = valuePort(name, constant);
                return port == null ? null : port.getValue();
            };
            Consumer<Object> set = value -> write.write(name, () -> {
                PortModel port = valuePort(name, constant);
                if (port != null) {
                    port.setValue(value);
                    port.notifyValueChanged();
                }
            });
            Configurator row = isPicked(pin)
                    ? nameSelector(pinLabelKey(pin), get, set, () -> pickable(get, pin.choices()))
                    : RigValueRows.row(pinLabelKey(pin), pin.type(), get, set, valueContext(false));
            if (row == null) {
                continue;
            }
            Component tips = pinTips(pin);
            if (tips != null) {
                row.setTips(tips);
            }
            rows.add(row);
        }
        return rows;
    }

    /**
     * Whether a pin's text is picked from a list here rather than typed: the pin says which set of names it is one
     * of ({@code RigUnit.Pin#choices}), and the rig this graph belongs to has that set.
     */
    private boolean isPicked(RigNodeShape.Pin pin) {
        RigEditorGraph graph = graph();
        return pin.type() == RigType.STRING
                && !pin.choices().isEmpty()
                && graph != null
                && graph.host().names(pin.choices()) != null;
    }

    /**
     * The row such a pin is set by: the names of its set, as a list. What the pin names now is in the list whether
     * or not anything is called that: a name that is gone, or not there yet, is still what the node asks for.
     */
    private IConfigurable nameRow(IFieldValueConfigurable value, String set) {
        return nameList(value, () -> pickable(value::getValue, set));
    }

    /** The names of a set to pick from, with the one named now first when nothing is called that. */
    private List<String> pickable(Supplier<Object> value, String set) {
        List<String> names = new ArrayList<>();
        RigEditorGraph graph = graph();
        List<String> known = graph == null ? null : graph.host().names(set);
        if (known != null) {
            names.addAll(known);
        }
        String current = value.get() instanceof String text ? text : "";
        if (!names.contains(current)) {
            names.add(0, current);
        }
        return names;
    }

    private static IConfigurable nameList(IFieldValueConfigurable value, Supplier<List<String>> names) {
        return IConfigurable.create(
                group -> group.addConfigurator(nameSelector("", value::getValue, value::setValue, names)));
    }

    /**
     * A list to pick one of some names from: as wide as the longest of the names, up to a point. The stock list is
     * as narrow as its row leaves it, which on a node is a few letters, and a name cut to {@code Con} is not one
     * that can be read.
     */
    private static SelectorConfigurator<String> nameSelector(
            String label, Supplier<Object> get, Consumer<Object> set, Supplier<List<String>> names) {
        List<String> resolved = names.get();
        String fallback = resolved.isEmpty() ? "" : resolved.getFirst();
        SelectorConfigurator<String> row = new SelectorConfigurator<>(
                label,
                () -> get.get() instanceof String text ? text : fallback,
                set::accept,
                fallback,
                true,
                resolved,
                name -> name);
        // the words, and the arrow beside them
        int width = Math.max(MIN_LIST_WIDTH, Math.min(MAX_LIST_WIDTH, Words.widest(resolved) + 26));
        row.selector.layout(l -> l.minWidth(width));
        return row;
    }

    private static final int MIN_LIST_WIDTH = 44;
    /** A type's name is a word or two: wide enough for most, and the box scrolls the rest. */
    private static final int TYPE_WIDTH = 90;

    private static final int MAX_LIST_WIDTH = 150;

    /**
     * How wide words are drawn. A class of its own, loaded only when a row is built: this node's class is loaded
     * where there is no client (a server compiles rig graphs too), and must not name the client's classes itself.
     */
    private static final class Words {

        static int widest(List<String> words) {
            var font = net.minecraft.client.Minecraft.getInstance().font;
            int widest = 0;
            for (String word : words) {
                widest = Math.max(widest, font.width(word));
            }
            return widest;
        }
    }

    private List<String> functionNames() {
        List<String> names = new ArrayList<>();
        RigEditorGraph graph = graph();
        if (graph != null) {
            for (RigGraph.Function function : graph.host().functions()) {
                if (!function.name().equals(graph.function())) {
                    names.add(function.name());
                }
            }
        }
        String current = ref();
        if (!current.isEmpty() && !names.contains(current)) {
            names.add(current);
        }
        return names;
    }

    /** Whether a node of that kind has a number of pins the author chooses. */
    private boolean counted(String kind) {
        return switch (kind) {
            case RigNodeKinds.SEQUENCE, RigNodeKinds.SELECT, RigNodeKinds.MAKE_ARRAY -> true;
            // by an enum its ways out are the enum's
            case RigNodeKinds.SWITCH -> types().isEmpty();
            default -> false;
        };
    }

    /**
     * The types a node of that kind may be told it is used with, by id; empty for a kind that takes none. For a
     * family of the node library, those it has a member for.
     */
    private List<String> offeredTypes(String kind) {
        List<String> offered = new ArrayList<>();
        switch (kind) {
            case RigNodeKinds.IF, RigNodeKinds.SELECT, RigNodeKinds.MAKE_ARRAY, RigNodeKinds.FOR_EACH -> {
                for (RigType<?> type : RigType.all()) {
                    if (!type.isArray()) {
                        offered.add(type.id());
                    }
                }
            }
            case RigNodeKinds.SWITCH -> {
                // by a whole number, or by one of the enums
                offered.add("");
                for (RigType<?> type : RigType.all()) {
                    if (type.isEnum()) {
                        offered.add(type.id());
                    }
                }
            }
            case RigNodeKinds.UNIT -> {
                RigUnitFactory family = RigUnits.get(ref()) == null ? RigUnits.factory(ref()) : null;
                if (family != null && family.typeParameters() == 1) {
                    for (RigType<?> type : RigType.all()) {
                        try {
                            family.instantiate(List.of(type));
                            offered.add(type.id());
                        } catch (IllegalArgumentException e) {
                            // the family has no member for it
                        }
                    }
                }
            }
            default -> {}
        }
        offered.sort(null);
        return offered;
    }

    // ---------------------------------------------------------------------------------------------------- ports

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        List<RigNodeShape.Pin> shape = shape();
        for (RigNodeShape.Pin pin : shape) {
            if (pin.isExecution()) {
                (pin.input()
                                ? context.addInputPort(pin.name(), TypeHandles.EXECUTION_FLOW)
                                : context.addOutputPort(pin.name(), TypeHandles.EXECUTION_FLOW))
                        .withConnectorUI(PortConnectorUI.FLOW)
                        .withDisplayName(pinLabel(pin))
                        .build();
                continue;
            }
            TypeHandle handle = RigTypeHandles.of(pin.type());
            Component tips = pinTips(pin);
            if (!pin.input()) {
                var port = context.addOutputPort(portId(shape, pin), handle).withDisplayName(pinLabel(pin));
                if (tips != null) {
                    port.withTooltips(Tooltips.of(tips));
                }
                port.build();
                continue;
            }
            if (pin.constant()) {
                // an option
                continue;
            }
            var port = context.addInputPort(pin.name(), handle).withDisplayName(pinLabel(pin));
            if (tips != null) {
                port.withTooltips(Tooltips.of(tips));
            }
            if (!RigTypeHandles.typed(pin.type())) {
                // nothing to type: an array, a pose
                port.withoutConfigurator().withoutSerialization();
            } else {
                Codec<Object> codec = RigTypeHandles.codec(pin.type());
                if (codec != null) {
                    port.withCodec(codec);
                }
                Object start = fresh(pin.type(), pin.defaultValue());
                if (start != null) {
                    port.withDefaultValue(start);
                }
                ITypeConfigurable rows = valueConfigurable(pin);
                if (rows != null) {
                    port.withConfigurable(rows);
                }
            }
            port.build();
        }
        // the title is taken once when the node is made, before it is told what it is: handed over again each
        // time it is drawn
        var model = getNodeModel();
        if (model instanceof AbstractNodeModel node) {
            node.setTitle(getDisplayName());
            // and what it does, for whoever rests the pointer on its title
            Component does = description();
            if (does != null) {
                node.setTooltip(does);
            }
        }
    }

    // --------------------------------------------------------------------------------------------- what it does

    /**
     * What the node does, in a sentence or a few: a node of the library's as its library entry says it, one of the
     * graph's own kinds and one of the rig's own events as the language file does. Null for a node nothing is said
     * of.
     */
    @Nullable
    public Component description() {
        String kind = kind();
        String ref = ref();
        switch (kind) {
            case "":
                return null;
            case RigNodeKinds.UNIT: {
                RigUnitInfo unit = RigUnits.get(ref);
                RigUnitFactory family = unit == null ? RigUnits.factory(ref) : null;
                String doc = unit != null ? unit.doc() : family != null ? family.doc() : "";
                return doc.isBlank() ? null : Component.literal(doc);
            }
            case RigNodeKinds.EVENT:
                return RigEvents.isBuiltIn(ref)
                        ? Component.translatable("es.control_rig.event." + eventKey(ref) + ".tips")
                        : Component.translatable("es.rig.node.custom_event.tips");
            default:
                return Component.translatable("es.rig.node." + kind + ".tips");
        }
    }

    /** Where the node is in the Add Node menu, for saying where it came from; empty for none. */
    private String category() {
        if (!kind().equals(RigNodeKinds.UNIT)) {
            return "";
        }
        RigUnitInfo unit = RigUnits.get(ref());
        RigUnitFactory family = unit == null ? RigUnits.factory(ref()) : null;
        return unit != null ? unit.category() : family != null ? family.category() : "";
    }

    /**
     * What the Add Node menu shows beside the entry that is chosen, and the rig editor beside the node that is
     * selected: what the node does, and what each of its pins is for.
     */
    @Override
    @Nullable
    public UIElement createDescriptionUI() {
        return Described.build(this);
    }

    /**
     * The panel that says what a node does. A class of its own, loaded only when a panel is asked for: this node's
     * class is loaded where there is no client (a server compiles rig graphs too).
     */
    private static final class Described {

        @Nullable
        static UIElement build(RigGraphNode node) {
            Component does = node.description();
            NodeDescriptionUI ui =
                    NodeDescriptionUI.create().header(node, node.category().replace('|', '/'));
            if (does != null) {
                ui.paragraph(does);
            }
            List<RigNodeShape.Pin> shape = node.shape();
            // what goes in, then what comes out: the same word may be on both sides of a node
            pins(ui, node, shape, true);
            pins(ui, node, shape, false);
            return ui.hasContent() ? ui.build() : null;
        }

        private static void pins(
                NodeDescriptionUI ui, RigGraphNode node, List<RigNodeShape.Pin> shape, boolean inputs) {
            boolean any = false;
            for (RigNodeShape.Pin pin : shape) {
                Component tips = pin.isExecution() || pin.input() != inputs ? null : node.pinTips(pin);
                if (tips == null) {
                    continue;
                }
                if (!any) {
                    ui.section(inputs ? "es.rig.node.described.inputs" : "es.rig.node.described.outputs");
                    any = true;
                }
                ui.entry(pinLabel(pin), RigTypeHandles.of(pin.type()), tips);
            }
        }
    }

    /**
     * A value for a pin to start at that is the pin's own: what a node of the library gives for a default is one
     * object every node of that sort would otherwise share and change.
     */
    @Nullable
    static Object fresh(RigType<?> type, @Nullable Object value) {
        if (value == null) {
            return type.hasText() ? type.parse(type.format(type.defaultValue())) : null;
        }
        return type.hasText() ? type.parse(type.format(value)) : null;
    }

    // ---------------------------------------------------------------------------------------------------- names

    @Override
    public Component getDisplayName() {
        String kind = kind();
        String ref = ref();
        return switch (kind) {
            case "" -> Component.translatable("es.rig_node");
            case RigNodeKinds.UNIT -> unitName(ref);
            case RigNodeKinds.EVENT -> eventName(ref);
            case RigNodeKinds.GET_VARIABLE -> Component.translatable("es.rig.node.get_variable.named", ref);
            case RigNodeKinds.SET_VARIABLE -> Component.translatable("es.rig.node.set_variable.named", ref);
            case RigNodeKinds.INVOKE -> Component.translatable("es.rig.node.invoke.named", ref);
            case RigNodeKinds.CALL -> Component.literal(ref);
            default -> Component.translatable("es.rig.node." + kind);
        };
    }

    /**
     * What an event is called: one of the rig's own in the language being read, one of the author's as the author
     * named it.
     */
    public static Component eventName(String event) {
        if (event.isEmpty()) {
            return Component.translatable("es.rig.node.custom_event");
        }
        if (!RigEvents.isBuiltIn(event)) {
            return Component.literal(event);
        }
        return Component.translatableWithFallback("es.control_rig.event." + eventKey(event), event);
    }

    /** One of the rig's own events as the language file knows it: {@code PostConstruction} is {@code post_construction}. */
    private static String eventKey(String event) {
        return event.replaceAll("(?<=[a-z])(?=[A-Z])", "_").replace(' ', '_').toLowerCase(Locale.ROOT);
    }

    /** A node of the library's name: its own, or in the language being read when somebody has written it there. */
    public static Component unitName(String id) {
        RigUnitInfo unit = RigUnits.get(id);
        RigUnitFactory family = unit == null ? RigUnits.factory(id) : null;
        String name = unit != null ? unit.name() : family != null ? family.name() : id;
        return Component.translatableWithFallback("es.rig.unit." + id, name);
    }

    /** What a pin is called: its name in words, or in the language being read when somebody has written it there. */
    public static Component pinLabel(RigNodeShape.Pin pin) {
        return Component.translatableWithFallback("es.pin." + pin.name(), words(pin.name()));
    }

    /** {@link #pinLabel} as a row is named: the key where somebody has written it, otherwise the words. */
    public static String pinLabelKey(RigNodeShape.Pin pin) {
        String key = "es.pin." + pin.name();
        return Language.getInstance().has(key) ? key : words(pin.name());
    }

    /**
     * What a pin is for: in the language being read where somebody has written it there, otherwise as the node's library
     * entry says it; null for a pin nothing is said of. Keyed by the node as well as the pin
     * ({@code es.pin.<node>.<pin>.tips}): one name is the pin of many nodes, each for something of its own.
     */
    @Nullable
    public Component pinTips(RigNodeShape.Pin pin) {
        if (kind().equals(RigNodeKinds.UNIT)) {
            String key = "es.pin." + ref() + "." + pin.name() + ".tips";
            if (Language.getInstance().has(key)) {
                return Component.translatable(key);
            }
        }
        return pin.doc().isEmpty() ? null : Component.literal(pin.doc());
    }

    /** {@code primaryAxis} as {@code Primary Axis}, {@code just_started} as {@code Just Started}. */
    static String words(String name) {
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '_') {
                words.append(' ');
            } else if (i == 0 || name.charAt(i - 1) == '_') {
                words.append(Character.toUpperCase(c));
            } else if (Character.isUpperCase(c) && !Character.isUpperCase(name.charAt(i - 1))) {
                words.append(' ').append(c);
            } else {
                words.append(c);
            }
        }
        return words.toString();
    }
}
