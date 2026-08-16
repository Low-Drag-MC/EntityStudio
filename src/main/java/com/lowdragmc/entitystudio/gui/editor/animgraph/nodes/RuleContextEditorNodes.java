package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.gui.editor.animgraph.TransitionRuleGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

/**
 * Rule-graph-only context readers (design doc 06 §6.2): seconds since the current state was
 * entered, and the most-relevant player's normalized playback position.
 */
public final class RuleContextEditorNodes {

    private RuleContextEditorNodes() {
    }

    @NodeAttribute(name = "es.node.state_time", group = "rule", graphTypes = TransitionRuleGraph.class)
    public static class StateTime extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "rule.state_time";
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.seconds"))
                    .build();
        }
    }

    @NodeAttribute(name = "es.node.playback_ratio", group = "rule", graphTypes = TransitionRuleGraph.class)
    public static class PlaybackRatio extends AnimEditorNode {
        @Override
        public String irTypeId() {
            return "rule.playback_ratio";
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.ratio"))
                    .build();
        }
    }
}
