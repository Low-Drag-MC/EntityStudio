package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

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
 * @param chainFocus   which chain of a graph the viewport is looking at, by its bound bone —
 *                     {@code null} where the viewport has no such notion, {@code ""} where it has
 *                     one and nothing is picked. Only a blueprint's own preview sets it, because it
 *                     is the only viewport where a node in a graph is the thing being tuned.
 *                     ⚠️ Passed rather than looked up, for the same reason {@code selected} is.
 * @param inspectorFocus which field of a component the Inspector has the author working on ({@link #focusOf}) — null
 *                     where the viewport has no Inspector. Only the prefab editor's sets it.
 */
public record GizmoContext(PoseStack poseStack, MultiBufferSource bufferSource,
                           float partialTicks, boolean selected,
                           @Nullable String chainFocus,
                           @Nullable java.util.function.Function<ESComponent, String> inspectorFocus) {

    /**
     * The field of {@code component} the author is working on in the Inspector — its open group they last clicked, as
     * {@code ESObjectInspector.focusOf} has it — or null: what a gizmo with more than one thing to show shows, as the chain
     * a graph has chosen is what a blueprint's preview draws.
     */
    @Nullable
    public String focusOf(ESComponent component) {
        return inspectorFocus == null ? null : inspectorFocus.apply(component);
    }

    /**
     * <b>The line buffer a gizmo draws into.</b> Here rather than left to each gizmo, because the
     * render type is what makes the x-ray work and it has to be the same one for all of them.
     *
     * <p>⚠️ {@code noDepthLines}, not {@code RenderType.lines()}. A gizmo describes something
     * <i>inside</i> a body — a volume, a simulated bone, a camera pivot — so it has to be drawn over
     * the mesh, and turning the depth test off around the flush is not enough on its own:
     * {@code RenderType.lines()} carries vanilla's {@code LEQUAL_DEPTH_TEST}, whose
     * {@code setupRenderState} switches the test back <b>on</b> as the batch goes out. The one that
     * leaves the current state alone is the one with the {@code NO_DEPTH_TEST} shard, and it only
     * does the right thing in a pass that has already disabled it —
     * {@code PrefabSceneAdapter.drawGizmos}.
     */
    public com.mojang.blaze3d.vertex.VertexConsumer lines() {
        return bufferSource.getBuffer(
                com.lowdragmc.entitystudio.client.render.ESRenderTypes.gizmoLines());
    }
}
