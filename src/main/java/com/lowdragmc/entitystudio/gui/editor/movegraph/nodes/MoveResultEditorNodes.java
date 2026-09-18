package com.lowdragmc.entitystudio.gui.editor.movegraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * <b>What a movement graph answers with</b> — the three nodes a graph ends in.
 *
 * <p>A movement graph has no execution flow: it is a pure function from the frame to a proposal,
 * the way a transition rule is a pure function from the frame to a bool. So there is no "entry"
 * node and nothing to sequence — an author wires values into these, and which program a value ends
 * up in is decided by <i>which of these it reaches</i>.
 *
 * <ul>
 *   <li>{@link Proposed} — the move itself. Required, and the reason there is exactly one.</li>
 *   <li>{@link SetState} — one of the graph's own variables, as it will be next tick.</li>
 *   <li>{@link InitialState} — the same variable, as a fresh activation starts with it.</li>
 * </ul>
 *
 * <p>The fourth ending, <b>Is Finished</b>, is the transition rule's own Result node reused
 * wholesale: "has this run its course" is the same question shaped the same way, and giving it a
 * second node class would be two things to keep in step for no gain.
 */
public final class MoveResultEditorNodes {

    private MoveResultEditorNodes() {
    }

    /**
     * <b>The proposal</b> — Unreal's {@code FProposedMove}, as the end of a graph.
     *
     * <p>⚠️ {@code contributed} defaults to <b>on</b>. A graph with this node in it means to
     * propose something; defaulting the other way would make every author wire a constant true, and
     * forgetting it would produce a move that runs, replicates and does nothing.
     */
    @NodeAttribute(name = "es.node.move.proposed", group = "move", graphTypes = MoveGraph.class)
    public static class Proposed extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_PROPOSED;
        }

        @Override
        public List<String> exportedOptions() {
            return List.of("mode");
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            // ⚠️ An option rather than a pin: it names one of the modes this graph declares, and a
            // number arriving on a wire could not be checked against that list while compiling.
            // Blank asks for nothing, which is what almost every move wants — see
            // MoveGraphResult.MODE.
            context.addOption("mode", TypeHandles.STRING).withDefaultValue("").build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("velocity", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.velocity"))
                    .build();
            // ⚠️ Declared defaults, and not only so the pins read sensibly: a port without one
            // carries no editable constant, so a number typed into it has nowhere to live and never
            // reaches the IR. The turns default to nothing and the contribution to yes — see the
            // class note on why that way round.
            context.addInputPort("yaw", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.turn_yaw"))
                    .withDefaultValue(0f).build();
            context.addInputPort("pitch", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.turn_pitch"))
                    .withDefaultValue(0f).build();
            context.addInputPort("roll", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.turn_roll"))
                    .withDefaultValue(0f).build();
            context.addInputPort("contributed", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.port.contributed"))
                    .withDefaultValue(true).build();
        }
    }

    /** One of the graph's own variables, as it will be next tick — see {@code MoveGraphResult}. */
    @NodeAttribute(name = "es.node.move.set_state", group = "move", graphTypes = MoveGraph.class)
    public static class SetState extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_SET_STATE;
        }

        @Override
        public List<String> exportedOptions() {
            return List.of("var");
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("var", TypeHandles.STRING).withDefaultValue("").build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("value", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .withDefaultValue(0f).build();
        }
    }

    /**
     * The same variable, as a fresh activation starts with it — {@code ULayeredMoveLogic::OnStart}.
     *
     * <p>⚠️ Read on the move's <b>first tick</b> rather than when it was queued, so that it can see
     * the frame: "start at whatever speed the body had" is not answerable before the body has been
     * ticked. A variable with no node of this kind starts at its own declared default.
     */
    @NodeAttribute(name = "es.node.move.initial_state", group = "move", graphTypes = MoveGraph.class)
    public static class InitialState extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_INITIAL_STATE;
        }

        @Override
        public List<String> exportedOptions() {
            return List.of("var");
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("var", TypeHandles.STRING).withDefaultValue("").build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("value", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .withDefaultValue(0f).build();
        }
    }
}
