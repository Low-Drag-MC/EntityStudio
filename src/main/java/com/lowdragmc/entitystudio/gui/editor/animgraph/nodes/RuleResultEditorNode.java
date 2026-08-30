package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendProfileResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * The fixed result node of a transition-rule graph: the boolean wired into {@code in} decides
 * whether the transition fires; unconnected = the transition relies on exit time alone.
 * The transition's own properties (crossfade duration, exit time, priority) live here as
 * options — the rule graph is the transition's editing surface, so its Result node is their
 * natural home (and the wire itself needs no custom, non-round-trippable model class).
 */
@NodeAttribute(name = "es.node.rule_result", group = "rule", graphTypes = TransitionRuleGraph.class)
public class RuleResultEditorNode extends AnimEditorNode {

    @Override
    public String irTypeId() {
        return "rule.result";
    }

    @Override
    public void onDefineOptions(IOptionDefinitionContext context) {
        context.addOption("duration", TypeHandles.FLOAT).withDefaultValue(0.2f).build();
        context.addOption("hasExitTime", TypeHandles.BOOL).withDefaultValue(false).build();
        context.addOption("exitTime", TypeHandles.FLOAT).withDefaultValue(0.9f).build();
        context.addOption("priority", TypeHandles.INT).withDefaultValue(0).build();
        // Unreal's per-bone transition (FAnimationActiveTransitionEntry::BlendProfile,
        // AnimNode_StateMachine.h:68): "Specifying this will make the transition evaluate per-bone".
        // Blank is the ordinary whole-skeleton crossfade, and stays the default.
        context.addOption("blendProfile", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(new AssetRefConfigurator<>(
                                "es.transition.blend_profile",
                                () -> value.getValue() instanceof String s ? s : "",
                                value::setValue,
                                BlendProfileResource.INSTANCE, BlendProfile.class,
                                ref -> Icons.NODE))))
                .build();
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addInputPort("in", TypeHandles.BOOL)
                .withDisplayName(Component.translatable("es.node.port.can_enter"))
                .build();
    }
}
