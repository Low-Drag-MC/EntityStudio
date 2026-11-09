package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.body.StanceShape;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link BodyShapeComponent}'s box and eye height in F3+B's colours, at the tree's origin (where the entity stands),
 * whichever object the component sits on. The row picked in the Inspector's list is drawn, with the standing box faint
 * behind it ({@link GizmoContext#focusOf}); otherwise the standing box.
 */
public final class BodyShapeGizmo implements IComponentGizmo<BodyShapeComponent> {

    public static final String KIND = "es.gizmo.body_shape";

    private static final int BOX = 0xFFFFFFFF;
    private static final int STANDING = 0xFF6E6E6E;
    private static final int EYES = 0xFFFF4040;

    @Override
    public void draw(BodyShapeComponent component, ESObject owner, GizmoContext context) {
        Matrix4f toTree = new Matrix4f(owner.transform().localToWorld());
        if (Math.abs(toTree.determinant()) < 1e-12f) {
            return;
        }
        var poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            poseStack.mulPose(toTree.invert());
            var buffer = context.lines();
            if (!context.selected()) {
                RenderBufferUtils.drawEdges(poseStack, buffer, box(component.standing()), STANDING);
                return;
            }
            int row = rowOf(context.focusOf(component), component.shapes().size());
            StanceShape shape = component.standing();
            if (row >= 0) {
                RenderBufferUtils.drawEdges(poseStack, buffer, box(shape), STANDING);
                shape = component.shapes().get(row).shape;
            }
            RenderBufferUtils.drawEdges(poseStack, buffer, box(shape), BOX);
            RenderBufferUtils.drawEdges(poseStack, buffer, eyes(shape), EYES);
        } finally {
            poseStack.popPose();
        }
    }

    /** The row index of a {@code "shapes#2"} focus, or -1 (the standing box) for anything else. */
    static int rowOf(@Nullable String focus, int rows) {
        if (focus == null || !focus.startsWith("shapes#")) {
            return -1;
        }
        try {
            int row = Integer.parseInt(focus.substring("shapes#".length()));
            return row >= 0 && row < rows ? row : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static List<Pair<Vector3f, Vector3f>> box(StanceShape shape) {
        float r = shape.width / 2;
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(12);
        square(lines, r, 0);
        square(lines, r, shape.height);
        for (int corner = 0; corner < 4; corner++) {
            float x = (corner & 1) == 0 ? -r : r, z = (corner & 2) == 0 ? -r : r;
            lines.add(new Pair<>(new Vector3f(x, 0, z), new Vector3f(x, shape.height, z)));
        }
        return lines;
    }

    private static List<Pair<Vector3f, Vector3f>> eyes(StanceShape shape) {
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(4);
        square(lines, shape.width / 2, shape.eyeHeight);
        return lines;
    }

    private static void square(List<Pair<Vector3f, Vector3f>> lines, float r, float y) {
        lines.add(new Pair<>(new Vector3f(-r, y, -r), new Vector3f(r, y, -r)));
        lines.add(new Pair<>(new Vector3f(r, y, -r), new Vector3f(r, y, r)));
        lines.add(new Pair<>(new Vector3f(r, y, r), new Vector3f(-r, y, r)));
        lines.add(new Pair<>(new Vector3f(-r, y, r), new Vector3f(-r, y, -r)));
    }
}
