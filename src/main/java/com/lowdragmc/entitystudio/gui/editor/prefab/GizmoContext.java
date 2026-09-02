package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

/**
 * Everything an {@link IComponentGizmo} needs for one frame — {@code PrefabRenderContext} for the
 * editor's viewport.
 *
 * @param poseStack    positioned at <b>the owning object</b>, not at the tree root. The in-game
 *                     drawers get the root because a renderer chooses its own matrix; a gizmo is
 *                     always about the object it is on, so the choice is made here instead.
 * @param partialTicks where between ticks this frame falls, for anything that animates
 * @param selected     whether this object is the one the Hierarchy and the transform gizmo are on.
 *                     ⚠️ Passed rather than looked up: a gizmo that reached for the editor's current
 *                     selection would be a stateless singleton reading global state, and would draw
 *                     the same answer into a second open document.
 */
public record GizmoContext(PoseStack poseStack, MultiBufferSource bufferSource,
                           float partialTicks, boolean selected) {
}
