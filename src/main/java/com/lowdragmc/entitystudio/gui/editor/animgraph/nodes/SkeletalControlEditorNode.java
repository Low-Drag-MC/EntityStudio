package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>The editor half of a skeletal control</b> — Unreal's {@code UAnimGraphNode_SkeletalControlBase}:
 * the {@code source} and {@code pose} pins, the alpha pin the input type asks for, and the
 * {@code Alpha} and {@code Performance} categories of the Inspector, for every node that extends
 * {@code SkeletalControlNode} in core. A node adds its own options, categories and bones and
 * nothing else.
 *
 * <p>The pins follow the input type and the Alpha category is the chosen type's rows — {@link AlphaRows}, which the
 * Blend node shares.
 */
public abstract class SkeletalControlEditorNode extends AnimEditorNode {

    /** The defaults an author starts from — the runtime's own, so the two cannot drift. */
    protected static final SkeletalControlAlpha ALPHA_DEFAULTS = new SkeletalControlAlpha();

    /** The fields of {@link SkeletalControlAlpha} the Alpha category is made of, in Unreal's order. */
    static final List<String> ALPHA_FIELDS = AlphaRows.FIELDS;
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
    protected void defineOwnCategories(IOptionDefinitionContext context) {}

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
        alphaRows.category(
                context,
                "performanceCategory",
                PERFORMANCE_CATEGORY,
                () -> alphaRows.group(PERFORMANCE_CATEGORY, true, PERFORMANCE_FIELDS));
    }

    /** The selector, and under it the rows of whichever recipe is chosen. */
    private Configurator alphaCategory() {
        ConfiguratorGroup group = new ConfiguratorGroup(ALPHA_CATEGORY, false);
        var selector = AlphaRows.selector(this, alphaRows);
        selector.selector.setId("es_skeletal_control_alpha_input_type");
        group.addConfigurator(selector);
        return group;
    }

    /** What the node's {@code alphaInputType} option says, by name; {@code Float} until written. */
    public AlphaInputType alphaInputType() {
        return AlphaRows.inputType(this);
    }

    /** The node's own pins, between {@code source} and the alpha pin. */
    protected void defineOwnPorts(IPortDefinitionContext context) {}

    @Override
    public final void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("source", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.source"))
                .build();
        defineOwnPorts(context);
        // the settings the author promoted, after the node's own pins as Unreal lists optional ones
        for (SettingsRows table : tables) {
            table.definePinnedPorts(context);
        }
        if (hasAlpha()) {
            // Unreal's FAnimNode_SkeletalControlBase shows Alpha / bEnabled as a pin by default
            // (PinShownByDefault): "go rigid while this is happening" is a thing the graph knows
            AlphaRows.definePin(context, alphaInputType(), 1f);
        }
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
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
