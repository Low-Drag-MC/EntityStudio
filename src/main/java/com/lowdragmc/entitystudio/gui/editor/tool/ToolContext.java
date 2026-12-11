package com.lowdragmc.entitystudio.gui.editor.tool;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * What a tool works on: the editor's open document and its selection, read when asked rather than captured, so a tool
 * left open follows the author from one document and one object to the next.
 */
public final class ToolContext {

    private final ESEditor editor;

    public ToolContext(ESEditor editor) {
        this.editor = editor;
    }

    public ESEditor editor() {
        return editor;
    }

    /** The open prefab, or null when the open document is not one. */
    @Nullable
    public PrefabSession prefab() {
        return editor.prefabSession();
    }

    /** The open scene, or null when the open document is not one. */
    @Nullable
    public SceneSession scene() {
        return editor.sceneSession();
    }

    /** The object selected in the open prefab, or null. */
    @Nullable
    public ESObject selected() {
        PrefabSession prefab = prefab();
        return prefab == null ? null : prefab.selected();
    }

    /**
     * Every object selected in the open prefab, top to bottom: several when the Hierarchy has several rows selected. A
     * copy, so a {@link #state} taken now does not follow later changes.
     */
    public List<ESObject> selection() {
        PrefabSession prefab = prefab();
        return prefab == null ? List.of() : prefab.selectionInOrder();
    }

    /**
     * What the context is, as something to compare: the document and the selection. A tool's view that sees it change
     * shows the new one.
     */
    Object state() {
        Object document = prefab() != null ? prefab() : scene();
        return new State(document, selection());
    }

    private record State(@Nullable Object document, List<ESObject> selection) {}
}
