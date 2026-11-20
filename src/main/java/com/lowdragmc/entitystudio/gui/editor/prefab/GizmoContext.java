package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.Function;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * Everything an {@link IComponentGizmo} needs for one frame: {@code PrefabRenderContext} for the editor's viewport.
 *
 * @param poseStack    positioned at the owning object, not at the tree root. The in-game drawers get the root because
 *                     a renderer chooses its own matrix; a gizmo is always about the object it is on.
 * @param partialTicks where between ticks this frame falls, for anything that animates
 * @param selected     whether this object is the one the Hierarchy and the transform gizmo are on. Passed rather than
 *                     looked up: a stateless singleton reading the editor's current selection would draw the same
 *                     answer into a second open document.
 * @param chainFocus   which chain of a graph the viewport is looking at, by its bound bone: {@code null} where the
 *                     viewport has no such notion, {@code ""} where it has one and nothing is picked. Set by a
 *                     blueprint's own preview, where a node in a graph is the thing being tuned, and by the physics
 *                     asset editor's, whose blueprint is its own and has nothing picked. Passed rather than looked up,
 *                     for the same reason as {@code selected}.
 * @param inspectorFocus the Inspector's focus per component ({@link #focusOf}); null where the viewport has no Inspector
 */
public record GizmoContext(
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        float partialTicks,
        boolean selected,
        @Nullable String chainFocus,
        @Nullable Function<ESComponent, String> inspectorFocus) {

    /** What a gizmo with more than one thing to show should show for {@code component}; see {@code ESObjectInspector.focusOf}. */
    @Nullable
    public String focusOf(ESComponent component) {
        return inspectorFocus == null ? null : inspectorFocus.apply(component);
    }

    /**
     * The line buffer a gizmo draws into. Here rather than left to each gizmo, because the render type is what makes
     * the x-ray work and it has to be the same one for all of them.
     *
     * <p>{@code ESRenderTypes.gizmoLines()}, a type with the {@code NO_DEPTH_TEST} shard, not
     * {@code RenderType.lines()}. A gizmo describes something inside a body (a volume, a simulated bone, a camera
     * pivot), so it has to be drawn over the mesh, and turning the depth test off around the flush is not enough on
     * its own: {@code RenderType.lines()} carries vanilla's {@code LEQUAL_DEPTH_TEST}, whose {@code setupRenderState}
     * switches the test back on as the batch goes out. The {@code NO_DEPTH_TEST} shard leaves the current state alone,
     * so it only does the right thing in a pass that has already disabled the test
     * ({@code PrefabSceneAdapter.drawGizmos}).
     */
    public VertexConsumer lines() {
        return bufferSource.getBuffer(ESRenderTypes.gizmoLines());
    }
}
