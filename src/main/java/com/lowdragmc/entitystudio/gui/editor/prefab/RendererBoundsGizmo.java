package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.prefab.BoundedRenderer;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

/**
 * A renderer's culling box ({@link RenderBounds#boxOf}) and the spheres its draw distances end at, drawn while its Bounds
 * &amp; Culling group is the Inspector's focus ({@link GizmoContext#focusOf}). One with no box (an effect) gets only the
 * spheres, about its object, which is what it is measured to.
 */
public final class RendererBoundsGizmo implements IComponentGizmo<ESComponent> {

    public static final String KIND = "es.gizmo.render_bounds";

    /** The settings' field name on every renderer that has them. */
    static final String FIELD = "bounds";

    private static final int BOX = 0xFF4FD3FF;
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
            return;
        }
        RenderBox box = new RenderBox();
        boolean known = RenderBounds.boxOf(component, box) && !box.isEmpty();
        if (!known && !focused) {
            return;
        }
        var poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            // the box is in the tree's space
            poseStack.mulPose(toTree.invert());
            var buffer = context.lines();
            if (known) {
                RenderBufferUtils.drawEdges(poseStack, buffer, edges(box), focused ? BOX : IDLE);
            }
            if (!focused) {
                return;
            }
            Matrix4f local = new Matrix4f(owner.transform().localToWorld());
            Vector3f middle = known
                    ? new Vector3f(
                            (box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2, (box.minZ() + box.maxZ()) / 2)
                    : local.getTranslation(new Vector3f());
            float radius = known
                    ? new Vector3f(box.maxX() - box.minX(), box.maxY() - box.minY(), box.maxZ() - box.minZ()).length()
                            / 2
                    : 0f;
            BoundsSettings settings = bounded.boundsSettings();
            float scale = (float) Entity.getViewScale();
            // as BoundsSettings.drawnAt measures: far limit to the ball's nearest point, near limit to its furthest
            if (!settings.neverDistanceCull && settings.maxDrawDistance > 0) {
                RenderBufferUtils.drawEdges(
                        poseStack, buffer, sphere(middle, settings.maxDrawDistance * scale + radius), FAR);
            }
            if (settings.minDrawDistance > 0 && settings.minDrawDistance * scale > radius) {
                RenderBufferUtils.drawEdges(
                        poseStack, buffer, sphere(middle, settings.minDrawDistance * scale - radius), NEAR);
            }
        } finally {
            poseStack.popPose();
        }
    }

    private static List<Pair<Vector3f, Vector3f>> edges(RenderBox box) {
        Vector3f middle = new Vector3f(
                (box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2, (box.minZ() + box.maxZ()) / 2);
        EsShape shape = EsShape.box(
                (box.maxX() - box.minX()) / 2, (box.maxY() - box.minY()) / 2, (box.maxZ() - box.minZ()) / 2);
        return ColliderGizmo.edges(shape, new Quaternionf(), middle);
    }

    private static List<Pair<Vector3f, Vector3f>> sphere(Vector3f middle, float radius) {
        return ColliderGizmo.edges(EsShape.sphere(radius), new Quaternionf(), middle);
    }
}
