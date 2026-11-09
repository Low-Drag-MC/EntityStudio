package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.prefab.BoundedRenderer;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.List;

/**
 * <b>Where a renderer is culled</b>, in the editor (doc 62 §7) — drawn while the author is working on its Bounds &amp;
 * Culling in the Inspector ({@link GizmoContext#focusOf}): the box the world culls it by ({@link RenderBounds#boxOf}: a box
 * of its own, or where it draws, grown by its bounds scale) and the spheres its draw distances end at, as they are measured
 * — from the camera to the ball round that box, times Minecraft's Entity Distance. A renderer that cannot say where it draws
 * and has no box of its own (an effect) has only its spheres, about its object, which is what it is measured to. With the
 * gizmo menu showing them all, every other renderer's box is drawn too, darker.
 */
public final class RendererBoundsGizmo implements IComponentGizmo<ESComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.render_bounds";

    /** The field the settings are in, on every renderer that has them */
    static final String FIELD = "bounds";

    private static final int BOX = 0xFF4FD3FF;
    /** Every renderer's box, while the gizmo menu shows them all */
    private static final int IDLE = 0xFF2E7E99;
    private static final int FAR = 0xFFFF9F3F;
    private static final int NEAR = 0xFFB07FFF;

    @Override
    public void draw(ESComponent component, ESObject owner, GizmoContext context) {
        if (!(component instanceof BoundedRenderer bounded)) {
            return;
        }
        boolean focused = context.selected() && FIELD.equals(context.focusOf(component));
        if (!focused && !ComponentGizmos.showAll(KIND)) {
            return;
        }
        Matrix4f toTree = new Matrix4f(owner.transform().localToWorld());
        if (Math.abs(toTree.determinant()) < 1e-12f) {
            return;   // an object scaled to nothing has no space to draw back out of
        }
        RenderBox box = new RenderBox();
        boolean known = RenderBounds.boxOf(component, box) && !box.isEmpty();
        if (!known && !focused) {
            return;
        }
        var poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            // the box is in the tree's space, as the drawers measure it
            poseStack.mulPose(toTree.invert());
            var buffer = context.lines();
            if (known) {
                RenderBufferUtils.drawEdges(poseStack, buffer, edges(box), focused ? BOX : IDLE);
            }
            if (!focused) {
                return;
            }
            // one that cannot say how big it is is measured to its object, as the world measures it
            Matrix4f local = new Matrix4f(owner.transform().localToWorld());
            Vector3f middle = known ? new Vector3f((box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2,
                    (box.minZ() + box.maxZ()) / 2) : local.getTranslation(new Vector3f());
            float radius = known ? new Vector3f(box.maxX() - box.minX(), box.maxY() - box.minY(),
                    box.maxZ() - box.minZ()).length() / 2 : 0f;
            BoundsSettings settings = bounded.boundsSettings();
            float scale = (float) Entity.getViewScale();
            // past the far one by the ball's nearest point, nearer than the near one by its furthest
            if (!settings.neverDistanceCull && settings.maxDrawDistance > 0) {
                RenderBufferUtils.drawEdges(poseStack, buffer, sphere(middle, settings.maxDrawDistance * scale + radius),
                        FAR);
            }
            if (settings.minDrawDistance > 0 && settings.minDrawDistance * scale > radius) {
                RenderBufferUtils.drawEdges(poseStack, buffer, sphere(middle, settings.minDrawDistance * scale - radius),
                        NEAR);
            }
        } finally {
            poseStack.popPose();
        }
    }

    private static List<Pair<Vector3f, Vector3f>> edges(RenderBox box) {
        Vector3f middle = new Vector3f((box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2,
                (box.minZ() + box.maxZ()) / 2);
        EsShape shape = EsShape.box((box.maxX() - box.minX()) / 2, (box.maxY() - box.minY()) / 2,
                (box.maxZ() - box.minZ()) / 2);
        return ColliderGizmo.edges(shape, new Quaternionf(), middle);
    }

    private static List<Pair<Vector3f, Vector3f>> sphere(Vector3f middle, float radius) {
        return ColliderGizmo.edges(EsShape.sphere(radius), new Quaternionf(), middle);
    }
}
