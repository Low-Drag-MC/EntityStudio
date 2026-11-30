package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.UndoableGraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/**
 * An edit of the open graph as one step of its history: the whole model is kept before and after, so a node made
 * with a local subgraph of its own (a state, a state machine) goes and comes back with it.
 */
final class AnimGraphEditCommand extends UndoableGraphCommand {

    private final Component name;
    private final Consumer<GraphModel> edit;

    AnimGraphEditCommand(String nameKey, Consumer<GraphModel> edit) {
        this.name = Component.translatable(nameKey);
        this.edit = edit;
    }

    @Override
    public Component getCommandName() {
        return name;
    }

    @Override
    public void execute() {
        edit.accept(graphModel);
    }
}
