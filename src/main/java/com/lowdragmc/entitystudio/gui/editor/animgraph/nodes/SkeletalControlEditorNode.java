package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The editor half of a skeletal control</b> — Unreal's {@code UAnimGraphNode_SkeletalControlBase}:
 * the {@code source} and {@code pose} pins, the alpha pin the input type asks for, and the
 * {@code Alpha} and {@code Performance} categories of the Inspector, for every node that extends
 * {@code SkeletalControlNode} in core. A node adds its own options, categories and bones and
 * nothing else.
 *
 * <h2>The pins follow the input type</h2>
 *
 * <p>Unreal shows {@code Alpha} for {@code Float}, {@code bEnabled} for {@code Bool}, and the curve
 * name for {@code Curve} ({@code CustomizePinData}). Here {@code Float} shows a float pin
 * {@code alpha}, {@code Bool} a bool pin {@code enabled}, and {@code Curve} no pin — the name is an
 * option, because value pins carry numbers and a curve name is a string. Changing the type
 * <b>re-defines</b> the node ({@link AnimEditorNode#writeOption}), which is what makes the pins
 * change; every other alpha property writes without re-defining, so a number can be typed in one
 * keystroke at a time.
 *
 * <h2>The Alpha category is the chosen type's rows</h2>
 *
 * <p>One selector, and under it only what that type reads: the two scale/bias tables for
 * {@code Float}, the blend settings for {@code Bool}, the curve name and the clamp table for
 * {@code Curve}. Unreal's details panel hides the same rows by the same rule; a curve editor under
 * a Float alpha is a control that edits something nothing reads.
 */
public abstract class SkeletalControlEditorNode extends AnimEditorNode {

    /** The defaults an author starts from — the runtime's own, so the two cannot drift. */
    protected static final SkeletalControlAlpha ALPHA_DEFAULTS = new SkeletalControlAlpha();

    /** The fields of {@link SkeletalControlAlpha} the Alpha category is made of, in Unreal's order. */
    static final List<String> ALPHA_FIELDS = List.of(
            "alphaInputType", "alphaScaleBias", "alphaBoolBlend", "alphaCurveName", "alphaScaleBiasClamp");
    /** And the Performance category's. */
    static final List<String> PERFORMANCE_FIELDS = List.of("lodThreshold");

    public static final String ALPHA_CATEGORY = "es.skeletal_control.category.alpha";
    public static final String PERFORMANCE_CATEGORY = "es.skeletal_control.category.performance";

    protected final SettingsRows alphaRows = new SettingsRows(this, ALPHA_DEFAULTS);

    /**
     * Whether this control's strength means anything. Observe Bone's does not — it writes no bone —
     * and Unreal hides its alpha pin and rows ({@code UAnimGraphNode_ObserveBone::CustomizePinData}
     * / {@code CustomizeDetails}); the options still exist and compile to their defaults.
     */
    protected boolean hasAlpha() {
        return true;
    }

    /** The node's own options — its bones, its settings tables. Declared before the shared ones. */
    protected abstract void defineOwnOptions(IOptionDefinitionContext context);

    /** The node's own Inspector categories, drawn above Alpha and Performance as Unreal orders them. */
    protected void defineOwnCategories(IOptionDefinitionContext context) {
    }

    /** The option ids of the node's own that reach the IR; the shared ones are added here. */
    protected abstract List<String> ownExportedOptions();

    @Override
    public final void onDefineOptions(IOptionDefinitionContext context) {
        defineOwnOptions(context);
        for (String field : ALPHA_FIELDS) {
            alphaRows.defineOptions(context, field);
        }
        for (String field : PERFORMANCE_FIELDS) {
            alphaRows.defineOptions(context, field);
        }
        defineOwnCategories(context);
        if (hasAlpha()) {
            alphaRows.category(context, "alphaCategory", ALPHA_CATEGORY, this::alphaCategory);
        }
        alphaRows.category(context, "performanceCategory", PERFORMANCE_CATEGORY,
                () -> alphaRows.group(PERFORMANCE_CATEGORY, true, PERFORMANCE_FIELDS));
    }

    /** The selector, and under it the rows of whichever recipe is chosen. */
    private Configurator alphaCategory() {
        ConfiguratorGroup group = new ConfiguratorGroup(ALPHA_CATEGORY, false);
        var selector = new ConfiguratorSelectorConfigurator<AlphaInputType>(
                "es.skeletal_control.alpha_input_type",
                this::alphaInputType,
                type -> {
                    // re-defined, not set: the pins are decided by this
                    if (getNodeModel() instanceof NodeModel model) {
                        writeOption(model, "alphaInputType", type.name());
                    }
                },
                AlphaInputType.Float, false, List.of(AlphaInputType.values()),
                type -> Component.translatable("es.skeletal_control.alpha_input_type." + type.name()).getString(),
                (type, container) -> {
                    switch (type) {
                        case Float -> {
                            container.addConfigurator(alphaRows.row("alphaScaleBias"));
                            container.addConfigurator(alphaRows.row("alphaScaleBiasClamp"));
                        }
                        case Bool -> container.addConfigurator(alphaRows.row("alphaBoolBlend"));
                        case Curve -> {
                            container.addConfigurator(alphaRows.row("alphaCurveName"));
                            container.addConfigurator(alphaRows.row("alphaScaleBiasClamp"));
                        }
                    }
                });
        selector.setTips("es.skeletal_control.alpha_input_type.tips");
        selector.selector.setId("es_skeletal_control_alpha_input_type");
        group.addConfigurator(selector);
        return group;
    }

    /** What the node's {@code alphaInputType} option says, by name; {@code Float} until written. */
    public AlphaInputType alphaInputType() {
        String saved = readStringOption("alphaInputType", AlphaInputType.Float.name());
        for (AlphaInputType type : AlphaInputType.values()) {
            if (type.name().equals(saved)) {
                return type;
            }
        }
        return AlphaInputType.Float;
    }

    /** The node's own pins, between {@code source} and the alpha pin. */
    protected void defineOwnPorts(IPortDefinitionContext context) {
    }

    @Override
    public final void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.source")).build();
        defineOwnPorts(context);
        // the settings the author promoted, after the node's own pins as Unreal lists optional ones
        for (SettingsRows table : tables) {
            table.definePinnedPorts(context);
        }
        if (hasAlpha()) {
            // Unreal's FAnimNode_SkeletalControlBase shows Alpha / bEnabled as a pin by default
            // (PinShownByDefault): "go rigid while this is happening" is a thing the graph knows
            switch (alphaInputType()) {
                case Float -> context.addInputPort("alpha", TypeHandles.FLOAT)
                        .withDisplayName(Component.translatable("es.node.port.alpha"))
                        .withDefaultValue(1f).build();
                case Bool -> context.addInputPort("enabled", TypeHandles.BOOL)
                        .withDisplayName(Component.translatable("es.node.port.enabled"))
                        .withDefaultValue(true).build();
                case Curve -> {
                }
            }
        }
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose")).build();
        // the title names the bone, and the bone is a Details row now — so the title has to follow it
        refreshTitle();
    }

    @Override
    public final List<String> exportedOptions() {
        List<String> ids = new ArrayList<>(ownExportedOptions());
        ids.addAll(alphaRows.optionIds(ALPHA_FIELDS));
        ids.addAll(alphaRows.optionIds(PERFORMANCE_FIELDS));
        return ids;
    }

    /** Every option id the shared categories produce — for the guard test. */
    public static List<String> sharedOptionIds() {
        SettingsRows rows = new SettingsRows(null, ALPHA_DEFAULTS);
        List<String> ids = new ArrayList<>(rows.optionIds(ALPHA_FIELDS));
        ids.addAll(rows.optionIds(PERFORMANCE_FIELDS));
        return ids;
    }
}
