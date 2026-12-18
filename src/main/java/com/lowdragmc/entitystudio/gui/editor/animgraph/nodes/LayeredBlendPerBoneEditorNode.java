package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.LayeredBlendSettings;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CurveBlendOption;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Per-bone layered blend (Unreal's Layered Blend Per Bone). A base pose with layers stacked on it, each affecting only
 * the bones it names, and each with a {@code blendN}/{@code weightN} pin pair of its own.
 *
 * <p>The layers are a list, and the list is the count. Unreal has no layer-count number anywhere:
 * {@code FAnimNode_LayeredBoneBlend} holds three parallel arrays ({@code BlendPoses}, {@code BlendMasks},
 * {@code LayerSetup}), {@code AddPose()} appends to them together and {@code RemovePose(i)} takes the same index out of
 * each; the editor's only entry points are {@code AddPinToBlendByFilter()} and {@code RemovePinFromBlendByFilter(Pin)}.
 * So there is no layer-count option here either (there was one, invented because a node's option set is fixed at
 * definition time while its layer count is not): {@link #layerCount()} is the length of what is stored, and
 * {@link #setLayers} is the one way it changes.
 *
 * <p>Per-layer data still lives in two packed strings, because the option set really is fixed at definition time.
 * {@code filters} separates layers with {@code ';'} and {@code masks} with {@code '\n'}, neither of which can occur
 * inside what they separate. No author types either string: the rows are the interface, and {@link #setLayers} is the
 * only writer, so the two can never come to disagree about how many layers there are.
 *
 * <p>{@code blendMode} is Unreal's {@code ELayeredBoneBlendMode}, both values, and the reason both exist:
 *
 * <ul>
 *   <li>{@link #MODE_BRANCH_FILTER} (the default, and Unreal's) — bones named on this node, per layer, each with a
 *       {@code BlendDepth}. Right for a one-off that means nothing anywhere else.</li>
 *   <li>{@link #MODE_BLEND_MASK} — a table on the skeleton, named per layer. Right for a mask two layers have to
 *       agree on, and the only way to get a graded per-bone alpha that is authored rather than computed from a
 *       depth.</li>
 * </ul>
 *
 * <p>Both are kept when the mode is flipped, so changing your mind does not throw away the work.
 */
@NodeAttribute(name = "es.node.layered_blend_per_bone", group = "pose", graphTypes = AnimGraph.class)
public class LayeredBlendPerBoneEditorNode extends AnimEditorNode {

    public static final String MODE_BRANCH_FILTER = "BranchFilter";
    public static final String MODE_BLEND_MASK = "BlendMask";
    /** Ours, not Unreal's (its pose arrays are unbounded): the range the ports below and the compiler accept. */
    public static final int MAX_LAYERS = 8;

    private static final List<String> CURVE_BLEND_OPTIONS =
            Arrays.stream(CurveBlendOption.values()).map(Enum::name).toList();

    /** {@link Layer#origin()} of a layer that has just been added and has no pins of its own yet. */
    public static final int NEW_LAYER = -1;

    /**
     * One layer of the stack: the bones it names, the mask it names, and where it came from.
     *
     * <p>{@code origin} is the index this layer currently occupies on the node, or {@link #NEW_LAYER} for one the
     * author has just added. Not stored and not read downstream: it lets {@link #setLayers} be handed a re-ordered
     * list and still know which pin's wire belongs where. Without it two layers naming the same bones are
     * indistinguishable, and "dragged layer 2 above layer 1" reads exactly like "retyped both".
     */
    public record Layer(int origin, List<BranchFilters.Entry> bones, String mask) {
        public Layer {
            bones = List.copyOf(bones);
            mask = mask == null ? "" : mask;
        }

        public Layer withBones(List<BranchFilters.Entry> bones) {
            return new Layer(origin, bones, mask);
        }

        public Layer withMask(String mask) {
            return new Layer(origin, bones, mask);
        }
    }

    @Override
    public String irTypeId() {
        return "anim.layered_blend_per_bone";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        // The layer list is hosted by `filters` rather than having an option of its own, because it edits two
        // options at once and an option's configurable is handed only its own value. It reads and writes the node,
        // not `value`. Named as the list is: the Inspector titles an option's row with the option's name, and a
        // blank one erased the list's title.
        context.addOption("filters", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.layers"))
                .withDefaultValue("")
                // No "Raw" text field beside the rows: with a bone field on every row it had nothing left to offer,
                // and it was built once and never re-read the option, so every edit through the rows left it stale.
                .withConfigurable((value, type) -> IConfigurable.create(
                        group -> group.addConfigurator(ConfiguratorLayouts.fitName(new LayerListConfigurator(this)))))
                .showInInspectorOnly()
                .build();
        // the name on the option, which the Inspector labels the row with; none on the selector
        context.addOption("blendMode", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.blend_mode"))
                .withDefaultValue(MODE_BRANCH_FILTER)
                .withConfigurable(FittedRows.of(
                        (value, type) -> IConfigurable.create(group -> group.addConfigurator(new SelectorConfigurator<>(
                                "",
                                () -> value.getValue() instanceof String s && !s.isEmpty() ? s : MODE_BRANCH_FILTER,
                                value::setValue,
                                MODE_BRANCH_FILTER,
                                false,
                                List.of(MODE_BRANCH_FILTER, MODE_BLEND_MASK),
                                mode -> Component.translatable(
                                                MODE_BLEND_MASK.equals(mode)
                                                        ? "es.node.option.blend_mode.mask"
                                                        : "es.node.option.blend_mode.branch_filter")
                                        .getString())))))
                .showInInspectorOnly()
                .build();
        // Storage only: a layer's mask is edited on that layer's row, beside its bones, because
        // that is where an author is looking when they decide which of the two the layer uses.
        context.addOption("masks", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withoutConfigurator()
                .showInInspectorOnly()
                .build();
        context.addOption("curveBlendOption", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.curve_blend_option"))
                .withDefaultValue(CurveBlendOption.DEFAULT.name())
                .withConfigurable((value, type) -> ChoiceOptions.build(
                        value,
                        () -> CURVE_BLEND_OPTIONS,
                        option -> EnumAccessor.getEnumDisplayKey(CurveBlendOption.parse(option))))
                .showInInspectorOnly()
                .build();
        for (String field : settingsFields()) {
            settings.defineOptions(context, field);
        }
        settings.category(
                context,
                "settingsCategory",
                SETTINGS_CATEGORY,
                () -> settings.group(SETTINGS_CATEGORY, false, SETTINGS_FIELDS));
        settings.category(
                context,
                "performanceCategory",
                SkeletalControlEditorNode.PERFORMANCE_CATEGORY,
                () -> settings.group(SkeletalControlEditorNode.PERFORMANCE_CATEGORY, true, PERFORMANCE_FIELDS));
    }

    private static final LayeredBlendSettings DEFAULTS = new LayeredBlendSettings();
    public static final String SETTINGS_CATEGORY = "es.layered_blend.category.settings";
    /** Unreal's Config category's flags, in its order. */
    static final List<String> SETTINGS_FIELDS = List.of(
            "meshSpaceRotationBlend",
            "rootSpaceRotationBlend",
            "meshSpaceScaleBlend",
            "blendRootMotionBasedOnRootBone",
            "updateBasePoseFirst");
    /** The same row the skeletal controls' Performance category has. */
    static final List<String> PERFORMANCE_FIELDS = List.of("lodThreshold");

    private final SettingsRows settings = new SettingsRows(this, DEFAULTS);

    /** Every {@link LayeredBlendSettings} field, in category order — for the guard test. */
    public static List<String> settingsFields() {
        List<String> fields = new ArrayList<>(SETTINGS_FIELDS);
        fields.addAll(PERFORMANCE_FIELDS);
        return fields;
    }

    @Override
    public List<String> exportedOptions() {
        List<String> ids = new ArrayList<>(List.of("curveBlendOption"));
        ids.addAll(settings.optionIds(settingsFields()));
        return ids;
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("base", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.base"))
                .build();
        int layers = layerCount();
        for (int i = 0; i < layers; i++) {
            context.addInputPort("blend" + i, AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.translatable("es.node.port.blend_n", i))
                    .build();
            context.addInputPort("weight" + i, TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.weight_n", i))
                    .withDefaultValue(1f)
                    .build();
        }
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }

    // ---------------------------------------------------------------- reading the layers

    /**
     * How many layers this node has: the length of what is stored, not a number anyone set.
     *
     * <p>Both packed strings are consulted and the longer wins. {@link #setLayers} writes them together so they agree;
     * taking the longer means a node that somehow holds only masks still shows a row for each, rather than hiding
     * layers the compiler will go on to read.
     */
    public int layerCount() {
        int fromFilters = readStringOption("filters", "").split(";", -1).length;
        int fromMasks = readStringOption("masks", "").split("\n", -1).length;
        return Math.max(1, Math.min(MAX_LAYERS, Math.max(fromFilters, fromMasks)));
    }

    /** The layers as they stand, each tagged with the index it currently occupies. */
    public List<Layer> layers() {
        String filters = readStringOption("filters", "");
        String masks = readStringOption("masks", "");
        int count = layerCount();
        List<Layer> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(new Layer(i, BranchFilters.entriesAt(filters, i), maskAt(masks, i)));
        }
        return out;
    }

    public boolean usesBlendMasks() {
        return MODE_BLEND_MASK.equalsIgnoreCase(readStringOption("blendMode", MODE_BRANCH_FILTER));
    }

    /** The mask reference of one layer, or {@code ""}. */
    public String maskRef(int layer) {
        return maskAt(readStringOption("masks", ""), layer);
    }

    /** One layer's slice of the inline branch filter — see {@link BranchFilters}. */
    public String filterRef(int layer) {
        return BranchFilters.segmentAt(readStringOption("filters", ""), layer);
    }

    // ---------------------------------------------------------------- writing the layers

    /**
     * Replaces the whole layer list: the one writer, and the one place pins can change.
     *
     * <p>An edit that only changes what a layer says writes the two options and stops. One that changes the shape of
     * the list (an add, a remove, a re-order) also re-defines the node so the pins follow, and moves the wires with
     * the layers they belong to.
     */
    public void setLayers(List<Layer> next) {
        if (!(getNodeModel() instanceof NodeModel model)) {
            return;
        }
        List<Layer> wanted = clampToPins(next);
        int before = layerCount();
        boolean structural = wanted.size() != before;
        for (int i = 0; !structural && i < wanted.size(); i++) {
            structural = wanted.get(i).origin() != i;
        }

        Map<String, Object> values = new LinkedHashMap<>();
        List<String> filterParts = new ArrayList<>(wanted.size());
        List<String> maskParts = new ArrayList<>(wanted.size());
        for (Layer layer : wanted) {
            filterParts.add(BranchFilters.write(layer.bones()));
            maskParts.add(layer.mask());
        }
        values.put("filters", String.join(";", filterParts));
        values.put("masks", String.join("\n", maskParts));

        if (!structural) {
            // No wire surgery, and no re-define of our own: nothing about the ports can have changed, and the
            // expensive path tears every layer wire down and builds it back, which on an edit arriving once per
            // keystroke churns the graph's wires on every character typed.
            //
            // That is not "the node is not re-defined": LDLib2 registers a listener on every option's constant
            // (OptionBuilder.build), so a change from a configurator re-defines the node by itself. Harmless
            // (re-defining re-uses the ports, and the field being typed in survives it), but it means a UI-driven
            // add would grow its pins even with the call below removed, so only the game tests can hold this half up.
            setOptions(model, values);
            return;
        }
        PinState[] was = capturePins(model, before);
        clearLayerWires(model, before);
        writeOptions(model, values);
        restorePins(model, wanted, was);
    }

    /**
     * Appends an empty layer, and with it a {@code blendN}/{@code weightN} pair: Unreal's
     * {@code FAnimNode_LayeredBoneBlend::AddPose()}, which is what its editor's Add Pin calls.
     */
    public void addLayer() {
        List<Layer> next = new ArrayList<>(layers());
        next.add(new Layer(NEW_LAYER, List.of(), ""));
        setLayers(next);
    }

    /**
     * Removes one layer and its pins, sliding every layer below it up — Unreal's
     * {@code RemovePose(i)} plus the pin shuffle its editor does around it.
     */
    public void removeLayer(int layer) {
        List<Layer> next = new ArrayList<>(layers());
        // The last layer stays: a node with none passes its base pose straight through and the compiler reports it as
        // an error, so an author who removed it would be left with a node that looks finished and refuses to build.
        // The row's − is disabled for the same reason; this is here so the rule does not live only in the UI.
        if (layer < 0 || layer >= next.size() || next.size() <= 1) {
            return;
        }
        next.remove(layer);
        setLayers(next);
    }

    /** At least one layer, at most {@link #MAX_LAYERS} — the range the ports and compiler accept. */
    private static List<Layer> clampToPins(List<Layer> next) {
        if (next.isEmpty()) {
            return List.of(new Layer(NEW_LAYER, List.of(), ""));
        }
        return next.size() <= MAX_LAYERS ? next : List.copyOf(next.subList(0, MAX_LAYERS));
    }

    // ---------------------------------------------------------------- moving the wires

    /** What a layer's two pins were holding before the list changed shape. */
    private record PinState(@Nullable PortModel pose, @Nullable PortModel weight, @Nullable Object weightValue) {}

    private PinState[] capturePins(NodeModel model, int count) {
        PinState[] out = new PinState[count];
        for (int i = 0; i < count; i++) {
            out[i] = new PinState(
                    sourceOf(model, "blend" + i), sourceOf(model, "weight" + i), constantOf(model, "weight" + i));
        }
        return out;
    }

    /**
     * Drops every layer wire before the ports are rebuilt.
     *
     * <p>Not left to the re-define: a port that disappears while a wire still reaches it becomes a missing-port
     * placeholder rather than being deleted, so the removed layer would go on being drawn as an error.
     */
    private void clearLayerWires(NodeModel model, int count) {
        for (int i = 0; i < count; i++) {
            disconnect(model, "blend" + i);
            disconnect(model, "weight" + i);
        }
    }

    /**
     * Puts each layer's wires back on the pin that layer now occupies.
     *
     * <p>Unreal's {@code UAnimGraphNode_BlendListBase::RemovePinsFromOldPins}, which deletes the removed index's old
     * pins and renames every later one to {@code index - 1} before the reconstruction matches old pins to new by name.
     * So removing the middle layer of three leaves the third layer's pose still wired, on the pin the third layer
     * now is.
     */
    private void restorePins(NodeModel model, List<Layer> wanted, PinState[] was) {
        for (int i = 0; i < wanted.size(); i++) {
            int from = wanted.get(i).origin();
            PinState state = from >= 0 && from < was.length ? was[from] : null;
            if (state == null) {
                continue; // a layer the author has just added: nothing was ever on it
            }
            connect(model, "blend" + i, state.pose());
            connect(model, "weight" + i, state.weight());
            if (state.weightValue() != null) {
                setConstant(model, "weight" + i, state.weightValue());
            }
        }
    }

    @Nullable
    private static PortModel sourceOf(NodeModel model, String portId) {
        GraphModel graph = model.getGraphModel();
        PortModel port = model.getInputsById().get(portId);
        if (graph == null || port == null) {
            return null;
        }
        for (WireModel wire : graph.getWiresForPort(port)) {
            if (wire.getToPort() == port) {
                return wire.getFromPort();
            }
        }
        return null;
    }

    private static void disconnect(NodeModel model, String portId) {
        GraphModel graph = model.getGraphModel();
        PortModel port = model.getInputsById().get(portId);
        if (graph == null || port == null) {
            return;
        }
        graph.deleteWires(new ArrayList<>(graph.getWiresForPort(port)));
    }

    private static void connect(NodeModel model, String portId, @Nullable PortModel source) {
        GraphModel graph = model.getGraphModel();
        PortModel port = model.getInputsById().get(portId);
        if (graph == null || port == null || source == null) {
            return;
        }
        graph.createWire(port, source);
    }

    @Nullable
    private static Object constantOf(NodeModel model, String portId) {
        PortModel port = model.getInputsById().get(portId);
        if (port == null) {
            return null;
        }
        var constant = model.getInputConstantsById().get(port.getUniqueName());
        return constant == null ? null : constant.getValue();
    }

    private static void setConstant(NodeModel model, String portId, Object value) {
        PortModel port = model.getInputsById().get(portId);
        if (port == null) {
            return;
        }
        var constant = model.getInputConstantsById().get(port.getUniqueName());
        if (constant != null) {
            constant.setValue(value);
        }
    }

    // ---------------------------------------------------------------- the packed mask list

    public static String maskAt(String packed, int layer) {
        if (packed.isEmpty() || layer < 0) {
            return "";
        }
        String[] parts = packed.split("\n", -1);
        return layer < parts.length ? parts[layer] : "";
    }

    /**
     * The list with one layer replaced, padded to {@code layers} entries.
     *
     * <p>Padded rather than trimmed to the longest set entry: the row for layer 2 must exist even
     * while layers 0 and 1 are empty, or setting a mask on the last layer alone would write a
     * one-element list and land on the first.
     */
    public static String withMaskAt(String packed, int layer, String ref, int layers) {
        List<String> parts = new ArrayList<>(List.of(packed.isEmpty() ? new String[0] : packed.split("\n", -1)));
        while (parts.size() < Math.max(layers, layer + 1)) {
            parts.add("");
        }
        parts.set(layer, ref == null ? "" : ref);
        return String.join("\n", parts);
    }
}
