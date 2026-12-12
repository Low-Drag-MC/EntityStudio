package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The prefab viewport's right-click menu, as Unreal's level viewport has one. On an object it selects it first unless
 * it is selected already, then offers the Hierarchy's menu for it ({@link HierarchyView#objectMenu}) and two of the
 * viewport's own: hiding the selection in the editor (the Hierarchy's eye) and framing it. On empty space: pasting
 * under the root, framing everything, and the camera back where it started.
 */
public final class ViewportMenu {

    private ViewportMenu() {}

    /**
     * @param object what the right click landed on, or null for nothing
     * @param x      where, in the UI's coordinates
     * @param y      as {@code x}
     */
    public static void open(PrefabSession session, @Nullable ESObject object, float x, float y) {
        ViewportNavigation navigation = ViewportNavigation.of(session.sceneView.sceneEditor);
        TreeBuilder.Menu menu;
        if (object != null) {
            if (!session.selection().contains(object)) {
                session.hierarchyView.select(object);
            }
            menu = session.hierarchyView.objectMenu(object);
            menu.crossLine();
            // only hiding: what is hidden is not drawn, so no right click lands on it; the Hierarchy's eye shows it
            List<ESObject> selection = List.copyOf(session.selection());
            menu.leaf(
                    Icons.EYE_OFF,
                    "es.viewport.menu.hide",
                    () -> selection.forEach(each -> EditorVisibility.setHidden(each, true)));
            if (navigation != null) {
                menu.leaf("es.viewport.menu.frame", navigation::frameFocus);
            }
        } else {
            menu = TreeBuilder.Menu.start();
            ESObject root = session.root();
            if (NestedPrefabEditing.hasCopied() && !HierarchyView.isStandIn(root)) {
                menu.leaf(Icons.PASTE, "es.hierarchy.paste", () -> session.prefabs.pasteInto(root));
            }
            if (navigation != null) {
                menu.leaf("es.viewport.menu.frame_all", () -> {
                    PreviewCamera.Framing framing = PreviewCamera.framing(root);
                    if (framing != null) {
                        navigation.frame(framing);
                    }
                });
                menu.leaf(Icons.CAMERA, "es.viewport.menu.reset_camera", navigation::resetCamera);
            }
        }
        session.editor.openMenu(x, y, menu);
    }
}
