package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;

/**
 * Lines for the cloth editor's brush: segments and circles into a lines buffer, in the tree's space. The debug views
 * are {@link ClothDebugLines}, shared with F3+B.
 */
final class ClothDraw {

    private static final int CIRCLE_SEGMENTS = 32;

    private ClothDraw() {}

    static void line(VertexConsumer out, float x0, float y0, float z0, float x1, float y1, float z1, int colour) {
        ClothDebugLines.line(out, x0, y0, z0, x1, y1, z1, colour);
    }

    static void line(VertexConsumer out, Vector3f a, Vector3f b, int colour) {
        line(out, a.x, a.y, a.z, b.x, b.y, b.z, colour);
    }

    /** A circle of radius {@code r} about {@code centre}, square to {@code normal}. */
    static void circle(VertexConsumer out, Vector3f centre, Vector3f normal, float r, int colour) {
        Vector3f n = new Vector3f(normal);
        if (n.lengthSquared() < 1.0e-12f) {
            n.set(0, 1, 0);
        }
        n.normalize();
        Vector3f u = Math.abs(n.y) < 0.9f ? new Vector3f(0, 1, 0).cross(n) : new Vector3f(1, 0, 0).cross(n);
        u.normalize();
        Vector3f v = new Vector3f(n).cross(u);
        Vector3f previous = new Vector3f(), next = new Vector3f();
        for (int i = 0; i <= CIRCLE_SEGMENTS; i++) {
            double angle = 2 * Math.PI * i / CIRCLE_SEGMENTS;
            next.set(u)
                    .mul((float) Math.cos(angle) * r)
                    .add(new Vector3f(v).mul((float) Math.sin(angle) * r))
                    .add(centre);
            if (i > 0) {
                line(out, previous, next, colour);
            }
            previous.set(next);
        }
    }
}
