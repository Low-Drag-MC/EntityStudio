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
 * <b>The damage volume of the selected Attack Window, drawn in the preview.</b>
 *
 * <p>Why it exists: the shape an attack window carries on a bone is a radius and two offsets, and
 * until they are drawn an author's only way to find out whether they were right is to leave the editor
 * and swing at something. The collider components have had this since they were written
 * ({@code ColliderGizmo}); a notify's own shape had nothing, and it is the one that is harder to guess
 * because it moves with an animated bone.
 *
 * <p><b>Drawn from the gizmo's own transform</b>, not from the bone table a second time. The timeline
 * hands the viewport a {@link NotifyOffsetHandle} for the notify being inspected, and that handle
 * already composes {@code bone × offset × rotation} — the same composition the window is swept with.
 * Reading its {@code position()} and {@code rotation()} means the outline cannot disagree with the
 * gizmo the author is dragging, which is exactly the class of bug two independent derivations produce.
 *
 * <p>⚠️ Only while an attack window is the thing selected, and only in its Shape mode: in Colliders
 * mode the volumes are the prefab's and are drawn by their own gizmos, where they belong.
 */
public final class PreviewAttackVolume {

    private PreviewAttackVolume() {}

    /** Amber, as the in-world drawing uses for a volume that hurts rather than one that can be hurt. */
    private static final int COLOUR = 0xFFFFA53C;

    /**
     * <b>Whether the gizmo this target belongs to should be on the screen right now.</b>
     *
     * <p>Reconciled per frame by the previews rather than decided when the notify was inspected: an
     * attack window's placement comes and goes with its own {@code Attack Volume} mode, and the rows
     * that change it are rebuilt by the selector without the inspection running again. Asked of
     * everything, so a target that is not a notify's placement at all (a bone handle) is simply live.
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
