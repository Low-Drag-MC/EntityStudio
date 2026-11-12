package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.TwoWayBlendSettings;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * Blend — Unreal's Two Way Blend ({@code UAnimGraphNode_TwoWayBlend}): {@code lerp(A, B, alpha)}, with what Unreal's
 * Details shows for it —
 * <ul>
 *   <li><b>Settings</b>: the alpha's input type and the chosen recipe's rows — a number through Scale Bias and its
 *       clamp, a switch faded by Blend Settings, or a named curve ({@link AlphaRows}, the skeletal controls' own);</li>
 *   <li><b>Option</b>: Reset Child On Activation and Always Update Children.</li>
 * </ul>
 * The pin follows the input type: Alpha for a number, Enabled for a switch, none for a curve.
 */
@NodeAttribute(name = "es.node.blend", group = "pose", graphTypes = AnimGraph.class)
public class BlendEditorNode extends AnimEditorNode {

    static final TwoWayBlendSettings DEFAULTS = new TwoWayBlendSettings();
    static final List<String> OPTION_FIELDS = List.of("resetChildOnActivation", "alwaysUpdateChildren");
    public static final String SETTINGS_CATEGORY = "es.blend.category.settings";

    private final SettingsRows rows = new SettingsRows(this, DEFAULTS);

    @Override
    public String irTypeId() {
        return "anim.blend";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        for (String field : AlphaRows.FIELDS) {
            rows.defineOptions(context, field);
        }
        for (String field : OPTION_FIELDS) {
            rows.defineOptions(context, field);
        }
        rows.category(context, "settingsCategory", SETTINGS_CATEGORY, () -> {
            ConfiguratorGroup group = new ConfiguratorGroup(SETTINGS_CATEGORY, false);
            var selector = AlphaRows.selector(this, rows);
            selector.selector.setId("es_blend_alpha_input_type");
            group.addConfigurator(selector);
            return group;
        });
        rows.category(
                context,
                "optionCategory",
                BlendByEditorNodes.OPTION_CATEGORY,
                () -> rows.group(BlendByEditorNodes.OPTION_CATEGORY, false, OPTION_FIELDS));
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("a", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.literal("A"))
                .build();
        context.addInputPort("b", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.literal("B"))
                .build();
        // Unreal's Alpha defaults to 0 — all of A — where a skeletal control's is 1
        AlphaRows.definePin(context, AlphaRows.inputType(this), 0f);
        // the settings the author promoted, after the node's own pins as Unreal lists optional ones
        rows.definePinnedPorts(context);
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
    }

    @Override
    public List<String> exportedOptions() {
        List<String> ids = new ArrayList<>(rows.optionIds(AlphaRows.FIELDS));
        ids.addAll(rows.optionIds(OPTION_FIELDS));
        return ids;
    }
}
