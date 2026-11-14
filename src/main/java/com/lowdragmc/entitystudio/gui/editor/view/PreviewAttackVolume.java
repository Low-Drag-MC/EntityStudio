package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyOffsetHandle;
import com.lowdragmc.entitystudio.gui.editor.prefab.ColliderGizmo;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.jetbrains.annotations.Nullable;

/**
 * The damage volume of the selected Attack Window, drawn in the preview, so an author need not leave the editor and
 * swing at something to check a shape that moves with an animated bone. The collider components have the same
 * ({@code ColliderGizmo}).
 *
 * <p>Drawn from the gizmo's own transform, not from the bone table a second time: the {@link NotifyOffsetHandle} the
 * timeline hands the viewport already composes {@code bone × offset × rotation}, as the window is swept, so the outline
 * cannot disagree with the gizmo being dragged.
 *
 * <p>Only while an attack window is selected, and only in its Shape mode: in Colliders mode the volumes are the
 * prefab's and drawn by their own gizmos.
 */
public final class PreviewAttackVolume {

    private PreviewAttackVolume() {}

    /** Amber, as the in-world drawing uses for a volume that hurts rather than one that can be hurt. */
    private static final int COLOUR = 0xFFFFA53C;

    /**
     * Whether the gizmo this target belongs to should be on the screen right now.
     *
     * <p>Asked per frame by the previews rather than decided when the notify was inspected: an attack window's
     * placement comes and goes with its own {@code Attack Volume} mode, and the rows that change it are rebuilt by the
     * selector without the inspection running again. A target that is not a notify's placement (a bone handle) is
     * live.
     *
     * @param gizmoTarget whatever the preview last handed the transform gizmo
     */
    public static boolean placementIsLive(@Nullable ITransform gizmoTarget) {
        return !(gizmoTarget instanceof NotifyOffsetHandle handle)
                || handle.placed().isPlaced();
    }

    /**
     * Draws the selected attack window's volume, if that is what is selected.
     *
     * @param gizmoTarget whatever the preview last handed the transform gizmo; anything that is not an
     *                    attack window's placement draws nothing
     */
    public static void draw(PoseStack poseStack, MultiBufferSource buffers, @Nullable ITransform gizmoTarget) {
        if (!(gizmoTarget instanceof NotifyOffsetHandle handle)
                || !(handle.placed() instanceof AttackNotify attack)
                || !attack.isPlaced()) {
            return;
        }
        EsShape shape = attack.shape().shape;
        RenderBufferUtils.drawEdges(
                poseStack,
                buffers.getBuffer(RenderType.lines()),
                ColliderGizmo.edges(shape, handle.rotation(), handle.position()),
                COLOUR);
    }
}
