package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;

/** Lines for the cloth editor's viewport: segments, circles and arrows into a lines buffer, in the tree's space. */
final class ClothDraw {

    private static final int CIRCLE_SEGMENTS = 32;

    private ClothDraw() {}

    static void line(VertexConsumer out, float x0, float y0, float z0, float x1, float y1, float z1, int colour) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0e-6f) {
            return;
        }
        dx /= length;
        dy /= length;
        dz /= length;
        out.addVertex(x0, y0, z0).setColor(colour).setNormal(dx, dy, dz);
        out.addVertex(x1, y1, z1).setColor(colour).setNormal(dx, dy, dz);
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

    /** An arrow from {@code from} to {@code to}, a head a fifth of its length. */
    static void arrow(VertexConsumer out, Vector3f from, Vector3f to, int colour) {
        line(out, from, to, colour);
        Vector3f along = new Vector3f(to).sub(from);
        float length = along.length();
        if (length < 1.0e-5f) {
            return;
        }
        along.div(length);
        Vector3f side =
                Math.abs(along.y) < 0.9f ? new Vector3f(0, 1, 0).cross(along) : new Vector3f(1, 0, 0).cross(along);
        side.normalize().mul(length * 0.12f);
        Vector3f back = new Vector3f(to).sub(new Vector3f(along).mul(length * 0.2f));
        line(out, to, new Vector3f(back).add(side), colour);
        line(out, to, new Vector3f(back).sub(side), colour);
    }

    /** A small cross: a point you can see from every side. */
    static void cross(VertexConsumer out, float x, float y, float z, float r, int colour) {
        line(out, x - r, y, z, x + r, y, z, colour);
        line(out, x, y - r, z, x, y + r, z, colour);
        line(out, x, y, z - r, x, y, z + r, colour);
    }
}
