package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Calls one of this blueprint's animation layers — Unreal's {@code Linked Anim Layer}
 * (design doc 06 §5.15).
 *
 * <p>By default it runs this blueprint's own body for that layer. At runtime the implementation
 * can be swapped for another blueprint's, which is the point of the whole feature: one locomotion
 * blueprint, several weapon blueprints, and the walk cycle never restarts when the weapon changes.
 *
 * <p><b>The pose pins come from the layer's signature</b>, not from an option on this node. That
 * makes the call site and the body impossible to disagree — declaring a second input pose grows a
 * second pin here on the next redefine, and there is no "arity" field for the two to drift on.
 */
@NodeAttribute(name = "es.node.linked_anim_layer", group = "pose", graphTypes = AnimGraph.class)
public class LinkedAnimLayerEditorNode extends AnimEditorNode {

    public static final String OPTION_LAYER = "layer";

    @Override
    public String irTypeId() {
        return "anim.linked_anim_layer";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption(OPTION_LAYER, TypeHandles.STRING)
                .withDefaultValue("")
                .withDisplayName(Component.translatable("es.node.option.layer"))
                .withConfigurable((value, type) -> ChoiceOptions.build(value, this::declaredLayerNames))
                .showInInspectorOnly()
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        List<String> inputs = signatureInputs();
        for (int i = 0; i < inputs.size(); i++) {
            context.addInputPort("in" + i, AnimTypeHandles.POSE_LOCAL)
                    .withDisplayName(Component.literal(inputs.get(i)))
                    .build();
        }
        context.addOutputPort("pose", AnimTypeHandles.POSE_LOCAL)
                .withDisplayName(Component.translatable("es.node.port.pose"))
                .build();
        refreshTitle();
    }

    /**
     * The layer this call site targets, or {@code ""} when nothing is chosen yet.
     *
     * <p><b>No "first declared layer" fallback.</b> The pins come from {@link #signatureInputs},
     * which cannot guess either, so a fallback here would make the node draw one generic pin and
     * compile as a call to a layer that might take three — the wires the author drew would go to
     * inputs the compiler never looks at. An unassigned call site is an authoring mistake and gets
     * told so, exactly like a Sequence Player with no clip.
     */
    public String layerName() {
        return readStringOption(OPTION_LAYER, "");
    }

    /**
     * The input pose names of the targeted layer.
     *
     * <p>An unresolved layer yields <b>one</b> pin rather than none. During deserialization the
     * graphs exist before the layer table does, and a node that offered no pins at that moment
     * would have its authored wire parked on a placeholder; one pin is the shape of every layer
     * anyone actually writes, so the common case survives the load untouched.
     */
    private List<String> signatureInputs() {
        AbpLayer layer = resolveLayer();
        if (layer == null) {
            return List.of("In Pose");
        }
        return new ArrayList<>(layer.inputs());
    }

    @Nullable
    private AbpLayer resolveLayer() {
        AnimationBlueprint blueprint = blueprint();
        if (blueprint == null) {
            return null;
        }
        String name = layerName();
        return name.isEmpty() ? null : blueprint.layer(name);
    }

    private List<String> declaredLayerNames() {
        AnimationBlueprint blueprint = blueprint();
        if (blueprint == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (AbpLayer layer : blueprint.layers()) {
            names.add(layer.name());
        }
        return names;
    }

    @Override
    public Component getDisplayName() {
        String name = readStringOption(OPTION_LAYER, "");
        return name.isEmpty()
                ? Component.translatable("es.node.linked_anim_layer")
                : Component.translatable("es.node.linked_anim_layer.named", name);
    }
}
