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
 * <b>The room a body takes up</b>, in the editor: {@link BodyShapeComponent}'s box — the one Minecraft moves, pushes and
 * looks out of — and its eye height, in the colours F3+B draws them in the game, about where the body stands: the tree's
 * origin, whatever object the component sits on.
 *
 * <p>The row of its list the author is working on in the Inspector is the box drawn — standing otherwise — with the
 * standing box faint behind it to measure the other against ({@link GizmoContext#focusOf}).
 */
public final class BodyShapeGizmo implements IComponentGizmo<BodyShapeComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.body_shape";

    private static final int BOX = 0xFFFFFFFF;
    private static final int STANDING = 0xFF6E6E6E;
    private static final int EYES = 0xFFFF4040;

    @Override
    public void draw(BodyShapeComponent component, ESObject owner, GizmoContext context) {
        Matrix4f toTree = new Matrix4f(owner.transform().localToWorld());
        if (Math.abs(toTree.determinant()) < 1e-12f) {
            return;   // an object scaled to nothing has no space to draw back out of
        }
        var poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            // the box is the entity's, about where it stands: the tree's origin, not the object the component is on
            poseStack.mulPose(toTree.invert());
            var buffer = context.lines();
            if (!context.selected()) {
                // the gizmo menu showing every body: the standing box alone
                RenderBufferUtils.drawEdges(poseStack, buffer, box(component.standing()), STANDING);
                return;
            }
            int row = rowOf(context.focusOf(component), component.shapes().size());
            if (row >= 0) {
                RenderBufferUtils.drawEdges(poseStack, buffer, box(component.standing()), STANDING);
            }
            StanceShape shape = component.shapeAt(row);
            RenderBufferUtils.drawEdges(poseStack, buffer, box(shape), BOX);
            RenderBufferUtils.drawEdges(poseStack, buffer, eyes(shape), EYES);
        } finally {
            poseStack.popPose();
        }
    }

    /** The row of the list the focus is on — {@code "shapes#2"} — or -1, the standing box, for anything else. */
    static int rowOf(@Nullable String focus, int rows) {
        if (focus == null || !focus.startsWith("shapes#")) {
            return -1;
        }
        try {
            int row = Integer.parseInt(focus.substring("shapes#".length()));
            return row < rows ? row : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The body's box: its width square about where it stands, its height up from its feet. */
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

    /** Where the eyes are, round the box at their height — F3+B's red rectangle. */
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
