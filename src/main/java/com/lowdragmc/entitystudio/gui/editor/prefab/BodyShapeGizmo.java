package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.movement.Stance;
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
 * <p>The stance whose group the author is working on in the Inspector is the box drawn — standing otherwise — with the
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
                RenderBufferUtils.drawEdges(poseStack, buffer, box(component.shape(Stance.STANDING)), STANDING);
                return;
            }
            Stance shown = stanceOf(context.focusOf(component));
            if (shown != Stance.STANDING) {
                RenderBufferUtils.drawEdges(poseStack, buffer, box(component.shape(Stance.STANDING)), STANDING);
            }
            StanceShape shape = component.shape(shown);
            RenderBufferUtils.drawEdges(poseStack, buffer, box(shape), BOX);
            RenderBufferUtils.drawEdges(poseStack, buffer, eyes(shape), EYES);
        } finally {
            poseStack.popPose();
        }
    }

    /** The stance a field of the component holds the box of, standing for anything else. */
    static Stance stanceOf(@Nullable String field) {
        if (field == null) {
            return Stance.STANDING;
        }
        return switch (field) {
            case "crouching" -> Stance.CROUCHING;
            case "prone" -> Stance.PRONE;
            case "swimming" -> Stance.SWIMMING;
            case "gliding" -> Stance.GLIDING;
            default -> Stance.STANDING;
        };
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
