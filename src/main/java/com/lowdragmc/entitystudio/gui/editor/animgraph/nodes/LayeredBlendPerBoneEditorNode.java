package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-bone layered blend (Unreal's Layered Blend Per Bone). {@code layers} drives the dynamic
 * blendN/weightN port pairs, and {@code blendMode} decides where each layer's per-bone weights come
 * from — Unreal's {@code ELayeredBoneBlendMode} ({@code AnimNode_LayeredBoneBlend.h:13-16}), both
 * values:
 *
 * <ul>
 *   <li>{@link #MODE_BRANCH_FILTER} (the default, and Unreal's) — an inline filter written on this
 *       node in the {@code filters} option, one layer per {@code ';'} segment, entries as
 *       {@code bone:depth} ({@code depth 0} = include the subtree, {@code -1} = exclude), e.g.
 *       {@code "arm_l:0, arm_r:0; head:0"}. Right for a one-off that means nothing anywhere else.</li>
 *   <li>{@link #MODE_BLEND_MASK} — a table <b>on the skeleton</b>, named per layer. Right for a
 *       mask two layers have to agree on, and the only way to get a <b>graded</b> per-bone alpha:
 *       a branch filter has one bit per bone by construction.</li>
 * </ul>
 *
 * <p>The mask references live in one {@code masks} option rather than one option per layer, because
 * the option set is fixed when the node is defined and the layer count is not. They are joined with
 * {@code '\n'} — a separator no resource path can contain, which is the same reasoning the clip
 * preview uses to pack two references into one comparison — and <b>no author ever types the
 * string</b>: the details pane renders one asset picker per layer and rewrites the whole list.
 *
 * <h2>⚠️ Every option here is {@code showInInspectorOnly()}</h2>
 *
 * <p>A layer's configuration is a bone list per layer, a mode, a count and up to eight mask pickers.
 * Drawn <b>on the node</b> that is a wall of controls inside a box whose actual job is to show which
 * poses are wired into which pins — the graph stops being readable at three of these. In the
 * inspector it is the same information with room for it, and the node keeps its
 * {@code base}/{@code blendN}/{@code weightN} pins, which are what a reader is looking at.
 */
@NodeAttribute(name = "es.node.layered_blend_per_bone", group = "pose", graphTypes = AnimGraph.class)
public class LayeredBlendPerBoneEditorNode extends AnimEditorNode {

    public static final String MODE_BRANCH_FILTER = "BranchFilter";
    public static final String MODE_BLEND_MASK = "BlendMask";
    /** Unreal caps its own pose pins the same way; the ports below already clamp to this. */
    public static final int MAX_LAYERS = 8;

    @Override
    public String irTypeId() {
        return "anim.layered_blend_per_bone";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption("layers", TypeHandles.INT).withDefaultValue(1).showInInspectorOnly().build();
        // ⚠️ One ARRAY of bones per layer (BranchFilterConfigurator), plus the packed value once at
        // the bottom as an escape hatch. Until this existed the only way to write a filter was to
        // type "arm_l:0, arm_r:0; head:0" into a single field and know the grammar: a semicolon
        // that silently means "next layer", a ":-1" that silently means "exclude", and a bone name
        // nothing compared against the rig until the character failed to move at run time.
        context.addOption("filters", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    if (usesBlendMasks()) {
                        return;   // mask mode: the filter is not read, so do not offer to edit it
                    }
                    int layers = layerCount();
                    for (int i = 0; i < layers; i++) {
                        group.addConfigurator(new BranchFilterConfigurator(
                                this, i, layers,
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue));
                    }
                    // ⚠️ The packed value, once, at the bottom — an escape hatch and not the place
                    // the filter is written. It used to be the only way in, which is what made a
                    // semicolon that silently means "next layer" something an author had to know.
                    StringConfigurator raw = new StringConfigurator(
                            "es.node.option.branch_filter.raw",
                            () -> value.getValue() instanceof String s ? s : "",
                            value::setValue,
                            "", false);
                    raw.textField.setId("es_branch_raw");
                    raw.setTips(Component.translatable("es.node.option.branch_filter.raw.tip"));
                    group.addConfigurator(ConfiguratorLayouts.shrinkLabel(raw));
                }))
                .showInInspectorOnly()
                .build();
        context.addOption("blendMode", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue(MODE_BRANCH_FILTER)
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(new SelectorConfigurator<>(
                                "es.node.option.blend_mode",
                                () -> value.getValue() instanceof String s && !s.isEmpty()
                                        ? s : MODE_BRANCH_FILTER,
                                value::setValue,
                                MODE_BRANCH_FILTER, false,
                                List.of(MODE_BRANCH_FILTER, MODE_BLEND_MASK),
                                mode -> Component.translatable(MODE_BLEND_MASK.equals(mode)
                                        ? "es.node.option.blend_mode.mask"
                                        : "es.node.option.blend_mode.branch_filter").getString()))))
                .showInInspectorOnly()
                .build();
        // One row per existing layer. ⚠️ The layer count is read HERE, when the pane is built, and
        // not in this method's body — options are cleared before onDefineOptions runs and only
        // registered after it returns, so reading one from inside it always answers null.
        context.addOption("masks", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    if (!MODE_BLEND_MASK.equalsIgnoreCase(readStringOption("blendMode", MODE_BRANCH_FILTER))) {
                        return;   // branch-filter mode: the pickers would edit something unread
                    }
                    int layers = layerCount();
                    for (int i = 0; i < layers; i++) {
                        int layer = i;
                        group.addConfigurator(BlendProfileOptions.selector(
                                "es.node.option.blend_mask", this,
                                () -> maskAt(value.getValue() instanceof String s ? s : "", layer),
                                name -> value.setValue(withMaskAt(
                                        value.getValue() instanceof String s ? s : "", layer, name, layers)),
                                BlendProfileMode.BLEND_MASK));
                    }
                }))
                .showInInspectorOnly()
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("base", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.base"))
                .build();
        int layers = layerCount();
        for (int i = 0; i < layers; i++) {
            context.addInputPort("blend" + i, AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.literal("Blend " + i))
                    .build();
            context.addInputPort("weight" + i, TypeHandles.FLOAT)
                    .withDisplayName(Component.literal("Weight " + i))
                    .withDefaultValue(1f)
                    .build();
        }
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }

    /** How many layers this node has, clamped to what the ports and the compiler will accept. */
    public int layerCount() {
        return Math.max(1, Math.min(MAX_LAYERS, readIntOption("layers", 1)));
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

    // ---- the packed mask list. Only these three touch the encoding.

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
        List<String> parts = new ArrayList<>(List.of(packed.isEmpty()
                ? new String[0] : packed.split("\n", -1)));
        while (parts.size() < Math.max(layers, layer + 1)) {
            parts.add("");
        }
        parts.set(layer, ref == null ? "" : ref);
        return String.join("\n", parts);
    }
}
