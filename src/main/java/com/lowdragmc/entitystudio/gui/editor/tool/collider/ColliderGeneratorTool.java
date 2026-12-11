package com.lowdragmc.entitystudio.gui.editor.tool.collider;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.gui.editor.tool.EditorTool;
import com.lowdragmc.entitystudio.gui.editor.tool.ToolContext;
import com.lowdragmc.entitystudio.gui.editor.tool.ToolView;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;

/**
 * Colliders for an imported model, made from its meshes: Unity's one-click collider tools, Unreal's Auto Convex
 * Collision. Works on the selected object of a prefab and those under it, each mesh its own colliders.
 */
public final class ColliderGeneratorTool implements EditorTool {

    public static final String ID = "es:collider_generator";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "es.tool.collider_generator";
    }

    @Override
    public IGuiTexture icon() {
        return ComponentIcons.of(ESComponents.of(ColliderComponent.TYPE));
    }

    /** A prefab is open: what it works on is a prefab's objects, a scene's being instances that take no components. */
    @Override
    public boolean canOpen(ToolContext context) {
        return context.prefab() != null;
    }

    @Override
    public ToolView open(ToolContext context) {
        return new ColliderGeneratorView(this, context);
    }
}
