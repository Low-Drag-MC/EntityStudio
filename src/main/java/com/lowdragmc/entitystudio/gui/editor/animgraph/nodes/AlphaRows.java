package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>The editor half of {@link AlphaSettings}</b> — the input type's selector with only the chosen recipe's rows
 * under it, and the pin the type asks for — for every node with an alpha to drive: the skeletal controls and the
 * Blend node. Unreal writes the same {@code CustomizePinData} on both ({@code UAnimGraphNode_SkeletalControlBase},
 * {@code UAnimGraphNode_TwoWayBlend.cpp:59-81}).
 *
 * <h2>The pins follow the input type</h2>
 *
 * <p>Unreal shows {@code Alpha} for {@code Float}, {@code bEnabled} for {@code Bool}, and the curve name for
 * {@code Curve}. Here {@code Float} shows a float pin {@code alpha}, {@code Bool} a bool pin {@code enabled}, and
 * {@code Curve} no pin — the name is an option, because value pins carry numbers and a curve name is a string.
 * Changing the type <b>re-defines</b> the node ({@link AnimEditorNode#writeOption}), which is what makes the pins
 * change; every other alpha property writes without re-defining, so a number can be typed in one keystroke at a time.
 *
 * <h2>The rows are the chosen type's</h2>
 *
 * <p>One selector, and under it only what that type reads: the two scale/bias tables for {@code Float}, the blend
 * settings for {@code Bool}, the curve name and the clamp table for {@code Curve}. Unreal's details panel hides the
 * same rows by the same rule; a curve editor under a Float alpha is a control that edits something nothing reads.
 */
final class AlphaRows {

    private AlphaRows() {}

    /** The fields of {@link AlphaSettings}, in Unreal's order — the options both nodes declare and export. */
    static final List<String> FIELDS =
            List.of("alphaInputType", "alphaScaleBias", "alphaBoolBlend", "alphaCurveName", "alphaScaleBiasClamp");

    /** The input type's selector, and under it the rows of whichever recipe is chosen. */
    static ConfiguratorSelectorConfigurator<AlphaInputType> selector(AnimEditorNode node, SettingsRows rows) {
        var selector = new ConfiguratorSelectorConfigurator<AlphaInputType>(
                "es.skeletal_control.alpha_input_type",
                () -> inputType(node),
                type -> {
                    // re-defined, not set: the pins are decided by this
                    if (node.getNodeModel() instanceof NodeModel model) {
                        AnimEditorNode.writeOption(model, "alphaInputType", type.name());
                    }
                },
                AlphaInputType.Float,
                false,
                List.of(AlphaInputType.values()),
                type -> Component.translatable("es.skeletal_control.alpha_input_type." + type.name())
                        .getString(),
                (type, container) -> {
                    switch (type) {
                        case Float -> {
                            container.addConfigurator(rows.row("alphaScaleBias"));
                            container.addConfigurator(rows.row("alphaScaleBiasClamp"));
                        }
                        case Bool -> container.addConfigurator(rows.row("alphaBoolBlend"));
                        case Curve -> {
                            container.addConfigurator(rows.row("alphaCurveName"));
                            container.addConfigurator(rows.row("alphaScaleBiasClamp"));
                        }
                    }
                });
        selector.setTips("es.skeletal_control.alpha_input_type.tips");
        return selector;
    }

    /** What the node's {@code alphaInputType} option says, by name; {@code Float} until written. */
    static AlphaInputType inputType(AnimEditorNode node) {
        String saved = node.readStringOption("alphaInputType", AlphaInputType.Float.name());
        for (AlphaInputType type : AlphaInputType.values()) {
            if (type.name().equals(saved)) {
                return type;
            }
        }
        return AlphaInputType.Float;
    }

    /**
     * The pin the input type reads, shown by default as Unreal shows it ({@code PinShownByDefault}).
     *
     * @param alphaDefault what the {@code alpha} pin holds unwired — a control's is 1, a blend's 0, each Unreal's
     */
    static void definePin(IPortDefinitionContext context, AlphaInputType type, float alphaDefault) {
        switch (type) {
            case Float ->
                context.addInputPort("alpha", TypeHandles.FLOAT)
                        .withDisplayName(Component.translatable("es.node.port.alpha"))
                        .withDefaultValue(alphaDefault)
                        .build();
            case Bool ->
                context.addInputPort("enabled", TypeHandles.BOOL)
                        .withDisplayName(Component.translatable("es.node.port.enabled"))
                        .withDefaultValue(true)
                        .build();
            case Curve -> {}
        }
    }
}
