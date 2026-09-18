package com.lowdragmc.entitystudio.gui.editor.movegraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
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
            return List.of("mode", "mixMode", "priority", "duration", "finishMode",
                    "finishX", "finishY", "finishZ", "finishClamp");
        }

        /**
         * <b>The move's own settings live here</b> — its mix mode, its priority, how long it lasts
         * and what it leaves behind.
         *
         * <p>⚠️ On this node rather than in a document beside the graph, which is the call
         * {@code RuleResultEditorNode} already makes for a transition: "the rule graph is the
         * transition's editing surface, so its Result node is their natural home". The same is true
         * here, and it buys something concrete — a movement graph is then <b>one graph and nothing
         * else</b>, so it is a stock {@code GraphResource} and the whole editor comes with it
         * instead of being written again.
         */
        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            // ⚠️ An option rather than a pin: it names one of the modes this graph declares, and a
            // number arriving on a wire could not be checked against that list while compiling.
            // Blank asks for nothing, which is what almost every move wants — see
            // MoveGraphResult.MODE.
            context.addOption("mode", TypeHandles.STRING).withDefaultValue("").build();
            // ⚠️ Stored by NAME, like the transition's blend mode: an enum ordinal moves the day the
            // list grows, and this one is persisted.
            context.addOption("mixMode", TypeHandles.STRING)
                    .withDefaultValue(MoveMixMode.ADDITIVE_VELOCITY.name()).build();
            context.addOption("priority", TypeHandles.INT).withDefaultValue(0).build();
            /// Seconds; 0 is one tick and negative is until cancelled — {@code LayeredMove.duration}.
            context.addOption("duration", TypeHandles.FLOAT).withDefaultValue(0f).build();
            context.addOption("finishMode", TypeHandles.STRING)
                    .withDefaultValue(FinishVelocity.Mode.MAINTAIN.name()).build();
            context.addOption("finishX", TypeHandles.FLOAT).withDefaultValue(0f).build();
            context.addOption("finishY", TypeHandles.FLOAT).withDefaultValue(0f).build();
            context.addOption("finishZ", TypeHandles.FLOAT).withDefaultValue(0f).build();
            context.addOption("finishClamp", TypeHandles.FLOAT).withDefaultValue(0f).build();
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

    /**
     * The shape both state-writing nodes share: the variable's name, and one pin of its width.
     *
     * <p>⚠️⚠️ <b>Split by width, like the readings next door.</b> A movement graph's variables may
     * be vectors — the table, the compiler and the asset all carry the width — so a scalar-only
     * pin would leave a vector state variable <i>declarable but unwritable</i>: the author gets a
     * slot they can read and nothing that can ever fill it. The palette needs the width up front,
     * so it is the node class that carries it rather than an option.
     */
    private abstract static class StateWrite extends AnimEditorNode {

        abstract TypeHandle valueType();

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
            var value = context.addInputPort("value", valueType())
                    .withDisplayName(Component.translatable("es.node.port.value"));
            if (valueType() == TypeHandles.FLOAT) {
                // a pin without a declared default carries no editable constant; vectors have none
                // anywhere in this editor, so a vector is wired rather than typed
                value.withDefaultValue(0f);
            }
            value.build();
        }
    }

    /** One of the graph's own variables, as it will be next tick — see {@code MoveGraphResult}. */
    @NodeAttribute(name = "es.node.move.set_state", group = "move", graphTypes = MoveGraph.class)
    public static class SetState extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_SET_STATE;
        }

        @Override
        TypeHandle valueType() {
            return TypeHandles.FLOAT;
        }
    }

    /** The same, for a variable that is a vector. */
    @NodeAttribute(name = "es.node.move.set_state_vector", group = "move", graphTypes = MoveGraph.class)
    public static class SetStateVector extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_SET_STATE;
        }

        @Override
        TypeHandle valueType() {
            return AnimTypeHandles.VECTOR;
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
    public static class InitialState extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_INITIAL_STATE;
        }

        @Override
        TypeHandle valueType() {
            return TypeHandles.FLOAT;
        }
    }

    /** The same, for a variable that is a vector. */
    @NodeAttribute(name = "es.node.move.initial_state_vector", group = "move", graphTypes = MoveGraph.class)
    public static class InitialStateVector extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_INITIAL_STATE;
        }

        @Override
        TypeHandle valueType() {
            return AnimTypeHandles.VECTOR;
        }
    }
}
