package com.lowdragmc.entitystudio.gui.editor.tool;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

/**
 * A tool's view: docked beside the Inspector while the tool is open, gone when it is closed. It watches the context —
 * the open document and its selection — and is told when either changes, so one left open follows the author around.
 *
 * <p>Closed without asking: a tool keeps nothing that closing it could lose. What it wrote is in the document and its
 * history; what it only showed (a preview in the viewport) it takes away in {@link #closed}.
 */
public abstract class ToolView extends View {

    protected final EditorTool tool;
    protected final ToolContext context;
    private Object seen;

    protected ToolView(EditorTool tool, ToolContext context) {
        super(tool.name(), tool.icon());
        this.tool = tool;
        this.context = context;
        setCanRemove(true);
        seen = context.state();
        addEventListener(UIEvents.TICK, e -> {
            Object now = context.state();
            if (!now.equals(seen)) {
                seen = now;
                contextChanged();
            }
        });
    }

    public EditorTool tool() {
        return tool;
    }

    /** The open document or its selection is another one than when this view last looked. */
    protected abstract void contextChanged();

    /** The tool was closed: anything it drew outside its own view goes with it. */
    protected void closed() {}

    @Override
    protected void onClose() {
        closeImmediately();
    }

    /** Closes it, as its tab's close does. */
    public void close() {
        closeImmediately();
    }
}
