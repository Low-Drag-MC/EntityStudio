package com.lowdragmc.entitystudio.gui.editor.movegraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Reading the movement frame</b> — the only way an authored graph can ask about anything.
 *
 * <p>{@link MoveGraphContext} is the whole of what there is to read, and that is the purity
 * boundary made into data: a graph runs inside {@code MoveSolver.step}, which is replayed from a
 * snapshot on every correction, so it must have no way to reach a clock, a block or an entity. It
 * has none — these two nodes and the graph's own variables are its entire vocabulary.
 *
 * <h2>⚠️ Two nodes rather than one, split by what comes out</h2>
 *
 * <p>Some readings are a number and some are a vector. One node whose output type changed with a
 * dropdown would need dynamic ports, which in this toolkit re-order a node's pins and have caught
 * this project out before; and a wire already drawn would be left attached to a pin of the wrong
 * type. Two nodes, each with a dropdown already filtered to the right width, cannot do either.
 *
 * <h2>⚠️ A dropdown, not a text field</h2>
 *
 * <p>The reading travels as its <b>name</b> (a slot index would break the day the layout gains a
 * slot — see {@code MoveGraphContext}), and a String option's generic row is free text.
 * {@code RuleResultEditorNode} records what that costs: a name typed slightly wrong parses to
 * nothing and falls back silently. So the row is a selector over the names that exist.
 */
public final class MoveReadingEditorNodes {

    private MoveReadingEditorNodes() {
    }

    /** The readings of a given width, sorted, for a selector's list. */
    private static List<String> readingsOfWidth(int width) {
        List<String> found = new ArrayList<>();
        for (String reading : MoveGraphContext.readings()) {
            if (MoveGraphContext.widthOf(reading) == width) {
                found.add(reading);
            }
        }
        found.sort(String::compareTo);
        return found;
    }

    /** {@code es.move.reading.<name>}, so the palette reads "Ground Friction" rather than a key. */
    private static String label(String reading) {
        return I18n.get("es.move.reading." + reading);
    }

    /** The option row both nodes share: a selector over the names of the right width. */
    private static void defineReading(IOptionDefinitionContext context, int width, String fallback) {
        context.addOption("reading", TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue(fallback)
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(new SelectorConfigurator<>("es.move.reading",
                                () -> value.getValue() instanceof String s ? s : fallback,
                                value::setValue, fallback, false,
                                readingsOfWidth(width), MoveReadingEditorNodes::label))))
                .build();
    }

    /**
     * A number off the frame: elapsed, the body's speed, gravity, whether it is on the ground.
     *
     * <p>⚠️ The readings about legs — grounded, the jump count — answer <b>0</b> on a mover that has
     * no {@code CharacterMoveBlock}. A flying sword has no legs, and a graph queued onto one must
     * degrade rather than fail; a knockback does not care either way.
     */
    @NodeAttribute(name = "es.node.move.value", group = "move", graphTypes = MoveGraph.class)
    public static class Value extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_CONTEXT;
        }

        @Override
        public List<String> exportedOptions() {
            return List.of("reading");
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            defineReading(context, 1, "elapsed");
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addOutputPort("out", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }
    }

    /** A vector off the frame: the velocity, the facing, what was asked for, the floor's normal. */
    @NodeAttribute(name = "es.node.move.vector", group = "move", graphTypes = MoveGraph.class)
    public static class Vector extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_CONTEXT;
        }

        @Override
        public List<String> exportedOptions() {
            return List.of("reading");
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            defineReading(context, 3, "velocity");
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addOutputPort("out", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .build();
        }
    }
}
