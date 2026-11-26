package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.kilagraph.graph.util.KGSearchConfigurators;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The parameters a {@code Custom Script Event} declares: Unreal's user-defined pins on a
 * {@code UK2Node_CustomEvent} (design doc 24 §14.6).
 *
 * <p>A declaration is a list of (name, type), packed as {@code name=typeId;name=typeId} into one option on the event
 * node, so a saved script carries it and a caller can read it from the script it names
 * ({@link ScriptAssets#customScriptEvents}). The event has one output per parameter and a caller one input,
 * addressed by position ({@link #portId}: {@code p0, p1, …}) with the name as the label. Renaming a parameter
 * therefore changes what its pin says, not which pin it is, and its wires stay (Unreal keeps them through
 * {@code ReconstructNode} by matching old pins to new; positional ids need no matching). Removing or reordering
 * parameters moves pins, as it does there.
 *
 * <p>Values travel by name, as a {@code Map<String, Object>}: what Java hands to
 * {@code ScriptComponent.callCustomScriptEvent}, what {@code Call Custom Script Event} builds from its pins, what a
 * timer set by event captured. A parameter the caller did not name reads its type's default.
 */
public final class EventParams {

    /**
     * One parameter: its name (the pin's label), the type the pin takes, and what the pin starts out holding.
     *
     * <p>{@code declaredDefault} has to go on the pin: an input pin nothing is wired to reads back as its type's zero,
     * not null, so there is no later moment at which "the author did not touch this" can be told from "the author
     * typed 0". Without it, {@code KnockUpExample}'s hang dial (default 1) got 0 from every caller that left the pin
     * alone, and the arc silently came out in the wrong shape.
     *
     * <p>Null means the declaration has none, the ordinary case: a script's custom event parameters are named and
     * typed but not given values.
     */
    public record Param(String name, TypeHandle type, @Nullable Object declaredDefault) {

        public Param {
            name = sanitizeName(name);
            type = type == null ? TypeHandles.UNKNOWN : type;
        }

        public Param(String name, TypeHandle type) {
            this(name, type, null);
        }

        public Param withName(String newName) {
            return new Param(newName, type, declaredDefault);
        }

        public Param withType(TypeHandle newType) {
            return new Param(name, newType, declaredDefault);
        }
    }

    /** The option the declaration is stored in, on a {@code Custom Script Event} node. */
    public static final String OPTION = "params";
    /** What a freshly added parameter is called until the author renames it. */
    public static final String NEW_PARAM = "param";

    private EventParams() {}

    /** The pin of the parameter at {@code index}, on the event's outputs and on a caller's inputs alike. */
    public static String portId(int index) {
        return "p" + index;
    }

    /** A name the packing can carry: without its separators, trimmed. Empty stays empty — a row being typed into. */
    public static String sanitizeName(@Nullable String name) {
        return name == null ? "" : name.replace(";", "").replace("=", "").trim();
    }

    public static List<Param> parse(@Nullable String packed) {
        if (packed == null || packed.isEmpty()) {
            return List.of();
        }
        List<Param> out = new ArrayList<>();
        for (String row : packed.split(";", -1)) {
            int eq = row.indexOf('=');
            String name = eq < 0 ? row : row.substring(0, eq);
            String typeId = eq < 0 ? "" : row.substring(eq + 1);
            out.add(new Param(name, typeId.isEmpty() ? TypeHandles.UNKNOWN : TypeHandle.create(typeId)));
        }
        return List.copyOf(out);
    }

    public static String write(List<Param> params) {
        StringBuilder packed = new StringBuilder();
        for (Param param : params) {
            if (!packed.isEmpty()) {
                packed.append(';');
            }
            packed.append(param.name()).append('=').append(param.type().getIdentification());
        }
        return packed.toString();
    }

    /**
     * Every {@code Custom Script Event} a graph declares, by name, in graph order — what a caller's
     * dropdown offers and what its pins mirror. A name declared twice keeps its first
     * declaration's parameters; Unreal refuses the second, we run both and mirror the first.
     */
    public static Map<String, List<Param>> declaredIn(@Nullable GraphModel model) {
        if (model == null) {
            return Map.of();
        }
        Map<String, List<Param>> events = new LinkedHashMap<>();
        for (var node : model.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEventEntry event) {
                String name = event.eventName();
                if (!name.isEmpty()) {
                    events.putIfAbsent(name, event.params());
                }
            }
        }
        return Collections.unmodifiableMap(events);
    }

    /**
     * A value of {@code type} as a saved tag — the way a graph saves a constant of that type on a pin, so whatever a pin
     * can hold, a stored argument can (a sequence's event key carries its director event's arguments so). Null for a
     * type with no saved form.
     */
    @Nullable
    public static Tag encode(TypeHandle type, @Nullable Object value) {
        TypeConstant constant = new TypeConstant();
        constant.init(type);
        if (value != null) {
            constant.setValue(value);
        }
        return TypeConstant.serializeConstant(constant, Platform.getFrozenRegistry())
                .get("value");
    }

    /** {@link #encode} read back: the value, or null for a tag that does not read as {@code type}. */
    @Nullable
    public static Object decode(TypeHandle type, @Nullable Tag tag) {
        if (tag == null) {
            return null;
        }
        CompoundTag saved = new CompoundTag();
        saved.putString("type", type.getIdentification());
        saved.put("value", tag);
        Constant constant = TypeConstant.deserializeConstant(saved, Platform.getFrozenRegistry());
        return constant == null || constant.isDeserializeFailed() ? null : constant.getValue();
    }

    /** The value {@code param} takes on a call with {@code args}: the one named, else the type's default. */
    @Nullable
    public static Object valueFor(Param param, @Nullable Map<String, Object> args) {
        if (args != null && args.containsKey(param.name())) {
            return args.get(param.name());
        }
        return param.type().getDefaultValue();
    }

    /**
     * Arguments by name from values in declaration order — the Java caller's positional form,
     * {@code callCustomScriptEvent("hit", 3f, target)}. Values past the declaration are ignored; parameters
     * past the values read their defaults.
     */
    public static Map<String, Object> byPosition(List<Param> params, Object... values) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < params.size() && i < values.length; i++) {
            args.put(params.get(i).name(), values[i]);
        }
        return args;
    }

    /**
     * Re-defines every caller of {@code eventName} in {@code model}, so their pins follow a
     * changed declaration — Unreal reconstructing the call nodes when the event's pins change.
     * The event node itself needs nothing: LDLib2 re-defines a node whenever one of its options
     * changes.
     */
    public static void refreshCallers(@Nullable GraphModel model, String eventName) {
        for (NodeModel caller : callersOf(model, eventName)) {
            caller.defineNode();
        }
    }

    /**
     * Writes onto every caller in {@code model} the declaration it mirrors, so that a load which builds the caller
     * before its event (node order on load is not promised), or before the other script it names can be read, still
     * gives it its parameter pins, and the wires and constants on them survive. Unreal's call node saves its own pins
     * for the same reason. Called before a script graph is written out ({@code EsScriptGraph}); a caller whose event
     * cannot be found keeps what it last wrote.
     *
     * <p>Writing the option re-defines the caller (LDLib2 does that for any option change), which is harmless: the
     * declaration it then reads is the one it already mirrors.
     */
    public static void mirrorCallers(@Nullable GraphModel model) {
        if (model == null) {
            return;
        }
        // a plain copy, not List.copyOf: the node list keeps a null hole where a deleted node
        // was, and the first undo snapshot after deleting a node serialises the graph through here
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEventCaller caller
                    && node instanceof NodeModel nodeModel) {
                List<Param> declared =
                        EsLatentNodes.declaredEvents(caller.scriptRef(), model).get(caller.eventName());
                if (declared == null) {
                    continue;
                }
                String packed = write(declared);
                if (!packed.equals(caller.mirror())) {
                    GraphAuthoring.setOption(nodeModel, EsLatentNodes.CallCustomScriptEvent.MIRROR_OPTION, packed);
                }
            }
        }
    }

    // ---- changing a declaration under wires ----

    /**
     * Replaces the declaration on {@code event} with {@code after}, moving the wires and constants on its pins and on
     * every caller's with the parameters they belong to: Unreal's {@code ReconstructNode}, which keeps a wire on the
     * pin of the same name. Here pins are positional, so what a rename leaves alone, a removal or a re-order has to
     * carry.
     *
     * <p>Each parameter of {@code before} is looked for in {@code after} (same name and type; a parameter changed in
     * place keeps its index), which says where its pin went. Every wire and embedded constant on the old pins is taken
     * off first (a pin that vanishes under a wire is kept by the graph model as a missing-port placeholder rather than
     * deleted), then the option is written, the event and its callers are re-defined, and what was captured is put
     * back on the pins the parameters now occupy. A parameter that is gone takes its wires with it, as in Unreal.
     */
    public static void redeclare(
            @Nullable GraphModel model,
            @Nullable NodeModel event,
            String eventName,
            List<Param> before,
            List<Param> after) {
        redeclare(model, event, callersOf(model, eventName), before, after);
    }

    /**
     * The same, for a declaration whose callers are found some other way: an rpc entry's, whose call nodes are
     * matched by kind as well as by name ({@code EsScriptNodes.RpcCaller}).
     *
     * <p>Every list of parameters has to come through here, not through {@code setOption(OPTION, …)}. Writing the
     * option re-defines only the node that owns it, so an entry edited that way grows its pins while every caller goes
     * on drawing the old declaration's (the single {@code args} compound, for one that had none) until something else
     * re-defines them. A test that builds a graph and loads it cannot see this: a load defines every node once, from
     * the declaration, so both ends agree.
     */
    public static void redeclare(
            @Nullable GraphModel model,
            @Nullable NodeModel event,
            List<NodeModel> callers,
            List<Param> before,
            List<Param> after) {
        if (event == null) {
            return;
        }
        int[] moved = mapIndices(before, after);
        boolean structural = before.size() != after.size();
        for (int i = 0; !structural && i < moved.length; i++) {
            structural = moved[i] != i;
        }
        if (!structural) {
            // a rename or a retype in place: no pin moves, so no wire is touched — re-defining
            // re-uses a port by id, and tearing every wire down to build it back on each commit
            // is churn the graph would show
            GraphAuthoring.setOption(event, OPTION, write(after));
            callers.forEach(NodeModel::defineNode);
            return;
        }
        List<List<PortModel>> outputs = new ArrayList<>();
        for (int i = 0; i < before.size(); i++) {
            outputs.add(targetsOf(model, event.getOutputsById().get(portId(i))));
            disconnect(model, event.getOutputsById().get(portId(i)));
        }
        Map<NodeModel, Captured[]> inputs = new LinkedHashMap<>();
        for (NodeModel caller : callers) {
            Captured[] captured = new Captured[before.size()];
            for (int i = 0; i < before.size(); i++) {
                PortModel port = caller.getInputsById().get(portId(i));
                captured[i] = new Captured(sourceOf(model, port), constantOf(caller, port));
                disconnect(model, port);
            }
            inputs.put(caller, captured);
        }

        GraphAuthoring.setOption(event, OPTION, write(after)); // re-defines the event
        callers.forEach(NodeModel::defineNode);

        for (int i = 0; i < before.size(); i++) {
            int to = moved[i];
            if (to < 0) {
                continue; // removed: its wires go with it
            }
            PortModel output = event.getOutputsById().get(portId(to));
            for (PortModel target : outputs.get(i)) {
                connect(model, target, output);
            }
            for (var entry : inputs.entrySet()) {
                PortModel input = entry.getKey().getInputsById().get(portId(to));
                Captured captured = entry.getValue()[i];
                connect(model, input, captured.source());
                if (captured.constant() != null) {
                    setConstant(entry.getKey(), input, captured.constant());
                }
            }
        }
    }

    /** What an input pin was holding: the output wired into it, and its embedded constant. */
    private record Captured(@Nullable PortModel source, @Nullable Object constant) {}

    /**
     * Where each parameter of {@code before} is in {@code after}, or -1 for gone. Matched by
     * equality, each new slot used once; a parameter no longer equal to anything — renamed, or
     * retyped — is taken to be the one still at its index, when that slot is free.
     */
    static int[] mapIndices(List<Param> before, List<Param> after) {
        int[] moved = new int[before.size()];
        boolean[] used = new boolean[after.size()];
        Arrays.fill(moved, -1);
        for (int i = 0; i < before.size(); i++) {
            for (int j = 0; j < after.size(); j++) {
                if (!used[j] && after.get(j).equals(before.get(i))) {
                    moved[i] = j;
                    used[j] = true;
                    break;
                }
            }
        }
        for (int i = 0; i < before.size(); i++) {
            if (moved[i] < 0 && i < after.size() && !used[i]) {
                moved[i] = i;
                used[i] = true;
            }
        }
        return moved;
    }

    private static List<NodeModel> callersOf(@Nullable GraphModel model, String eventName) {
        List<NodeModel> callers = new ArrayList<>();
        if (model == null || eventName.isEmpty()) {
            return callers;
        }
        for (var node : model.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEventCaller caller
                    && eventName.equals(caller.eventName())
                    && node instanceof NodeModel nodeModel) {
                callers.add(nodeModel);
            }
        }
        return callers;
    }

    private static List<PortModel> targetsOf(@Nullable GraphModel model, @Nullable PortModel output) {
        List<PortModel> targets = new ArrayList<>();
        if (model == null || output == null) {
            return targets;
        }
        for (WireModel wire : model.getWiresForPort(output)) {
            if (wire.getFromPort() == output) {
                targets.add(wire.getToPort());
            }
        }
        return targets;
    }

    @Nullable
    private static PortModel sourceOf(@Nullable GraphModel model, @Nullable PortModel input) {
        if (model == null || input == null) {
            return null;
        }
        for (WireModel wire : model.getWiresForPort(input)) {
            if (wire.getToPort() == input) {
                return wire.getFromPort();
            }
        }
        return null;
    }

    private static void disconnect(@Nullable GraphModel model, @Nullable PortModel port) {
        if (model != null && port != null) {
            model.deleteWires(new ArrayList<>(model.getWiresForPort(port)));
        }
    }

    private static void connect(@Nullable GraphModel model, @Nullable PortModel input, @Nullable PortModel output) {
        if (model != null && input != null && output != null) {
            model.createWire(input, output);
        }
    }

    @Nullable
    private static Object constantOf(NodeModel node, @Nullable PortModel port) {
        if (port == null) {
            return null;
        }
        var constant = node.getInputConstantsById().get(port.getUniqueName());
        return constant == null ? null : constant.getValue();
    }

    private static void setConstant(NodeModel node, @Nullable PortModel port, Object value) {
        if (port == null) {
            return;
        }
        var constant = node.getInputConstantsById().get(port.getUniqueName());
        if (constant != null) {
            constant.trySetValue(value); // a parameter retyped under a constant of the old type keeps its default
        }
    }

    // ---- the rows an author edits ----

    /**
     * The list on the event node: a row per parameter with its name and type, add / remove /
     * reorder — Unreal's Inputs list in the event's Details. Reads the declaration every time and
     * hands every change to {@code commit} whole, which is {@link #redeclare} on the node.
     *
     * <p>Untitled: the option it edits carries the name, which the node draws beside the list and the Inspector
     * puts on it.
     */
    public static Configurator rows(
            Supplier<List<Param>> current, Consumer<List<Param>> commit, Supplier<Collection<TypeHandle>> types) {
        ArrayConfiguratorGroup<Param> group =
                new ArrayConfiguratorGroup<>("", false, current, (get, set) -> row(get, set, types), true);
        group.setAddDefault(() -> new Param(NEW_PARAM, TypeHandles.FLOAT));
        group.setCanAdd(true);
        group.setCanRemove(true);
        group.setCanReorder(true);
        group.setOnUpdate(params -> commit.accept(List.copyOf(params)));
        group.addButton.setId("es_param_add");
        group.removeButton.setId("es_param_remove");
        return group;
    }

    /**
     * One parameter: a foldable group titled with the parameter's name, holding its name and type.
     *
     * <p>The title is re-set when the name is committed, not only built from it. The array group rebuilds a row only
     * when the value it holds stops matching the list ({@code ArrayConfiguratorGroup.screenTick}), and typing goes
     * through the row's own setter, which updates that value in place (so the field is not replaced under the
     * cursor). Nothing else would relabel the group on a rename.
     */
    private static Configurator row(Supplier<Param> get, Consumer<Param> set, Supplier<Collection<TypeHandle>> types) {
        ConfiguratorGroup row = new ConfiguratorGroup(get.get().name(), false);
        StringConfigurator name = new StringConfigurator(
                "es.node.option.param_name",
                () -> get.get().name(),
                value -> {
                    set.accept(get.get().withName(value));
                    row.setLabel(value);
                },
                "",
                false);
        SearchComponentConfigurator<TypeHandle> type = new SearchComponentConfigurator<>(
                "es.node.option.param_type",
                () -> get.get().type(),
                picked -> set.accept(get.get().withType(picked)),
                KGSearchConfigurators.typeHandleSearch(types),
                false);
        // repeated once per row, so a test picks a row with query("#es_param_name").nth(i)
        name.textField.setId("es_param_name");
        type.setId("es_param_type");
        row.addConfigurator(name);
        row.addConfigurator(type);
        return row;
    }
}
