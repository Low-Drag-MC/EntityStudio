package com.lowdragmc.entitystudio.gui.editor.movegraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * Reading the movement frame: the only way an authored graph can ask about anything.
 *
 * <p>{@link MoveGraphContext} is the whole of what there is to read, the purity boundary made into data: a graph runs
 * inside {@code MoveSolver.step}, which is replayed from a snapshot on every correction, so it must have no way to
 * reach a clock, a block or an entity. These two nodes and the graph's own variables are its entire vocabulary.
 *
 * <p>Two nodes rather than one, split by what comes out (a number or a vector). One node whose output type changed
 * with its setting would need dynamic ports, which in this toolkit re-order a node's pins and have caught this project
 * out before, and a wire already drawn would be left attached to a pin of the wrong type.
 *
 * <p>A picker, not a text field: the reading travels as its name (a slot index would break the day the layout gains
 * a slot, see {@code MoveGraphContext}), and a String option's generic row is free text, where a name typed slightly
 * wrong parses to nothing and falls back silently. So the row only offers the names that exist.
 */
public final class MoveReadingEditorNodes {

    private MoveReadingEditorNodes() {}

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

    /**
     * What the palette shows for a reading.
     *
     * <p>Half these names are derived: a movement block's fields become readings by being in its schema
     * ({@code MoveGraphContext}), so nobody writes a lang key for them and a block a mod registers has none. So a key
     * when there is one, and otherwise the field's own name made readable, never a raw key on screen.
     */
    private static String label(String reading) {
        String key = "es.move.reading." + reading;
        if (I18n.exists(key)) {
            return I18n.get(key);
        }
        // a block's request and its state are both readable, under one block id: the request's are marked, or the
        // character's Jump pressed and its jumping state would both read "Character · …"
        boolean intent = reading.startsWith(INTENT);
        String field = intent ? reading.substring(INTENT.length()) : reading;
        int dot = field.lastIndexOf('.');
        if (dot < 0) {
            return humanise(reading);
        }
        String block = field.substring(0, dot);
        return (intent ? intentBlockName(block) : blockName(block)) + " · " + humanise(field.substring(dot + 1));
    }

    /** How {@code MoveGraphContext} marks a reading of a block's request rather than its state. */
    private static final String INTENT = "intent.";

    /** {@code es:character} reads as "Character" — the namespace is noise in a palette. */
    private static String blockName(String blockId) {
        int colon = blockId.indexOf(':');
        return humanise(colon < 0 ? blockId : blockId.substring(colon + 1));
    }

    /** A request block by the name its input fields go under ("Character Input"), or its id's words and "Input". */
    private static String intentBlockName(String blockId) {
        MoveIntentBlockType<?> type = MoveIntentBlocks.byId(blockId);
        if (type != null && I18n.exists(type.labelKey())) {
            return I18n.get(type.labelKey());
        }
        return I18n.get("es.move.reading.intent_block", blockName(blockId));
    }

    /** {@code groundNormal} and {@code ground_normal} both read as "Ground Normal". */
    private static String humanise(String name) {
        StringBuilder out = new StringBuilder(name.length() + 4);
        boolean capitalise = true;
        for (int i = 0; i < name.length(); i++) {
            char character = name.charAt(i);
            if (character == '_') {
                out.append(' ');
                capitalise = true;
                continue;
            }
            if (Character.isUpperCase(character) && !out.isEmpty() && !capitalise) {
                out.append(' ');
            }
            out.append(capitalise ? Character.toUpperCase(character) : character);
            capitalise = false;
        }
        return out.toString();
    }

    /**
     * The option row both nodes share: a searchable picker over the names of the right width.
     *
     * <p>Searchable rather than a dropdown because the list is derived and open: every field of every registered
     * movement block is in it ({@code MoveGraphContext}), so it is already past forty entries and grows when anyone
     * adds a block. The search matches the label as well as the name, so typing "crouch" finds
     * {@code es:character.crouching} without knowing which block it lives on.
     *
     * <p>The name on the option, which the node and the Inspector both label the row with; none on the picker.
     */
    private static void defineReading(IOptionDefinitionContext context, int width, String fallback) {
        context.addOption("reading", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.move.reading"))
                .withDefaultValue(fallback)
                .withConfigurable((value, type) ->
                        IConfigurable.create(group -> group.addConfigurator(picker(value, width, fallback))))
                .build();
    }

    private static SearchComponentConfigurator<String> picker(
            IFieldValueConfigurable value, int width, String fallback) {
        return new SearchComponentConfigurator<>(
                "",
                () -> value.getValue() instanceof String chosen ? chosen : fallback,
                chosen -> value.setValue(chosen == null ? fallback : chosen),
                fallback,
                true,
                (word, handler) -> matches(word, width, handler),
                MoveReadingEditorNodes::label,
                UIElementProvider.text(reading -> Component.literal(reading == null ? "---" : label(reading))));
    }

    /**
     * Runs off the UI thread, so it checks for interruption: the query moves on while a worker is still walking the
     * candidates.
     */
    private static void matches(String word, int width, Consumer<String> handler) {
        String query = word.toLowerCase(Locale.ROOT);
        for (String reading : readingsOfWidth(width)) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (reading.toLowerCase(Locale.ROOT).contains(query)
                    || label(reading).toLowerCase(Locale.ROOT).contains(query)) {
                handler.accept(reading);
            }
        }
    }

    /**
     * A number off the frame: elapsed, the body's speed, gravity, whether it is on the ground.
     *
     * <p>The readings about legs (grounded, the ticks in the air) answer 0 on a mover that has no
     * {@code CharacterMoveBlock}: a flying sword has no legs, and a graph queued onto one must degrade rather than
     * fail.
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
                    .withTooltips(Tooltips.of("es.node.move.value.port"))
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
                    .withTooltips(Tooltips.of("es.node.move.vector.port"))
                    .build();
        }
    }
}
