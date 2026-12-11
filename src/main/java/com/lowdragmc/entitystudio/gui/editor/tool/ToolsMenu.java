package com.lowdragmc.entitystudio.gui.editor.tool;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.editor.ui.menu.MenuTab;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The editor's Tools menu: every registered tool ({@link EditorTools}), ticked while open. A click opens one beside
 * the Inspector, or closes it if it is open; one with nothing to work on here is listed dimmed.
 */
public final class ToolsMenu extends MenuTab {

    private final ESEditor editor;
    private final ToolContext context;
    private final Map<EditorTool, ToolView> open = new LinkedHashMap<>();

    public ToolsMenu(ESEditor editor) {
        super(editor);
        this.editor = editor;
        this.context = new ToolContext(editor);
    }

    @Override
    protected TreeBuilder.Menu createDefaultMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (EditorTool tool : EditorTools.all()) {
            if (view(tool) != null) {
                menu.leaf(Icons.CHECK, tool.name(), () -> close(tool));
            } else if (tool.canOpen(context)) {
                menu.leaf(tool.icon(), tool.name(), () -> open(tool));
            } else {
                menu.disabledLeaf(tool.icon(), Component.translatable(tool.name()));
            }
        }
        if (EditorTools.all().isEmpty()) {
            menu.disabledLeaf("es.tools.none");
        }
        return menu;
    }

    @Override
    protected Component getComponent() {
        return Component.translatable("es.tools");
    }

    public ToolContext context() {
        return context;
    }

    /** {@code tool}'s view, opened beside the Inspector and brought to the front; the open one if it is open. */
    public ToolView open(EditorTool tool) {
        ToolView view = view(tool);
        if (view == null) {
            ToolView made = tool.open(context);
            made.setOnRemove(() -> {
                open.remove(tool, made);
                made.closed();
            });
            open.put(tool, made);
            editor.placeView(made, () -> {
                ViewContainer inspector = editor.inspectorView.getViewContainer();
                return inspector != null ? inspector : editor.rightWindow.getRightTop();
            });
            view = made;
        }
        ViewContainer container = view.getViewContainer();
        if (container != null) {
            container.selectView(view);
        }
        return view;
    }

    public void close(EditorTool tool) {
        ToolView view = open.get(tool);
        if (view != null) {
            view.close();
        }
    }

    /** {@code tool}'s view while it is open in this editor, or null. */
    @Nullable
    public ToolView view(EditorTool tool) {
        ToolView view = open.get(tool);
        // taken down some other way than its own close — a layout reset — it is closed all the same
        if (view != null && view.getEditor() == null) {
            open.remove(tool);
            view.closed();
            return null;
        }
        return view;
    }
}
