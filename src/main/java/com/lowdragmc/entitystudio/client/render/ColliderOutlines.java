package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Colliders drawn in the world, under F3+B</b> — beside the box vanilla already draws.
 *
 * <p>The same switch, deliberately: {@code F3+B} is the gesture a Minecraft player already knows for
 * "show me the shapes", and a collider is a shape. Giving it a switch of its own would be a second
 * thing to find out about, and one nobody would find.
 *
 * <p>⚠️ This is not the editor's gizmo ({@code gui/editor/prefab/ColliderGizmo}) and cannot be. That
 * one draws in the <b>object's</b> space, from the authored offset, inside the editor's viewport;
 * this draws in <b>level</b> space, from where the volume actually is this frame, in a running game
 * — which is exactly the difference worth seeing. A volume drawn here at the wrong place is the bug
 * the editor's outline could never show, because in the editor there is no pose evaluation to be
 * behind and no server deciding not to have one.
 *
 * <p>⚠️ <b>Enabled and disabled volumes are drawn differently.</b> A bone-mounted collider is out of
 * the world whenever its joint is not being posed, and "why did my arrow go through the sword" has
 * exactly that answer most of the time. A wireframe that looked the same either way would hide the
 * one thing somebody turning this on is trying to find out.
 */
public final class ColliderOutlines {

    private ColliderOutlines() {
    }

    private static final int IN_WORLD = 0xFF56C271;
    private static final int OUT_OF_WORLD = 0x60C25656;
    /** As {@code ColliderGizmo}: the two pictures of one volume have to be the same picture. */
    private static final int SEGMENTS = 24;

    /** Draws every collider in the level, in level space, with the camera already offset out. */
    public static void render(PoseStack poseStack, MultiBufferSource bufferSource, Vec3 camera) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            return;
        }
        VertexConsumer buffer = bufferSource.getBuffer(RenderType.lines());
        List<ColliderComponent> colliders = new ArrayList<>();
        for (ESEntityRuntime runtime : ESLevelRuntime.tracked(minecraft.level)) {
            Entity host = runtime.entity();
            if (host == null || !host.isAlive()) {
                continue;
            }
            colliders.clear();
            for (PrefabInstance tree : runtime.all()) {
                tree.root().getComponentsInChildren(ColliderComponent.class, colliders);
            }
            for (ColliderComponent collider : colliders) {
                if (collider.isActive()) {
                    draw(poseStack, buffer, camera, collider);
                }
            }
        }
    }

    private static void draw(PoseStack poseStack, VertexConsumer buffer, Vec3 camera,
                             ColliderComponent collider) {
        boolean live = collider.isInWorld();
        int colour = live ? IN_WORLD : OUT_OF_WORLD;
        // ⚠️ Absolute minus camera, subtracted as doubles and narrowed once — the same rule the
        // collision world's origin follows, and for the same reason. Taking the relative position
        // and subtracting the camera would be mixing two different frames; taking the absolute one
        // as a float first would throw away the very bits that make it land on the model.
        Vec3 absolute = collider.worldPositionAbsolute();
        Vector3f at = new Vector3f((float) (absolute.x - camera.x), (float) (absolute.y - camera.y),
                (float) (absolute.z - camera.z));
        Quaternionf turn = new Quaternionf(collider.worldRotation());
        Matrix4f pose = poseStack.last().pose();
        // ⚠️ At the scale the VOLUME was built at, not at the authored numbers. A collider follows
        // its object's world scale (`ColliderComponent.worldScale`), so an outline drawn from the
        // authored radius is a picture of a volume nothing tests against the moment anything in the
        // chain is scaled — which is the failure this whole drawing exists to catch.
        for (float[] line : edges(scaled(collider))) {
            segment(buffer, pose,
                    place(line[0], line[1], line[2], turn, at),
                    place(line[3], line[4], line[5], turn, at), colour);
        }
    }

    /** The collider's shape at its object's world scale, or the shape itself when there is none. */
    private static EsShape scaled(ColliderComponent collider) {
        float scale = collider.worldScale();
        if (Math.abs(scale - 1f) < 1.0E-4f) {
            return collider.shape();
        }
        EsShape shape = collider.shape().copy();
        shape.radius *= scale;
        shape.halfHeight *= scale;
        shape.halfExtents.mul(scale);
        return shape;
    }

    private static Vector3f place(float x, float y, float z, Quaternionf turn, Vector3f at) {
        Vector3f point = new Vector3f(x, y, z);
        turn.transform(point);
        return point.add(at);
    }

    private static void segment(VertexConsumer buffer, Matrix4f pose, Vector3f a, Vector3f b,
                                int colour) {
        Vector3f direction = new Vector3f(b).sub(a);
        if (direction.lengthSquared() > 1.0E-9f) {
            direction.normalize();
        } else {
            direction.set(0f, 1f, 0f);
        }
        buffer.addVertex(pose, a.x, a.y, a.z).setColor(colour)
                .setNormal(direction.x, direction.y, direction.z);
        buffer.addVertex(pose, b.x, b.y, b.z).setColor(colour)
                .setNormal(direction.x, direction.y, direction.z);
    }

    /**
     * The shape's outline as flat {@code [ax, ay, az, bx, by, bz]} rows, in the volume's own space.
     *
     * <p>Flat arrays rather than a pair type: this runs per collider per frame under a debug switch
     * and the shapes are static per component, so the allocation that matters is the one that is not
     * made rather than the one that reads nicely.
     */
    private static List<float[]> edges(EsShape shape) {
        List<float[]> lines = new ArrayList<>();
        switch (shape.kind) {
            case BOX -> box(lines, shape.halfExtents);
            case SPHERE -> {
                circle(lines, shape.radius, 0f, 0, 2);
                circle(lines, shape.radius, 0f, 0, 1);
                circle(lines, shape.radius, 0f, 2, 1);
            }
            case CAPSULE -> {
                circle(lines, shape.radius, shape.halfHeight, 0, 2);
                circle(lines, shape.radius, -shape.halfHeight, 0, 2);
                float r = shape.radius;
                float h = shape.halfHeight;
                lines.add(new float[]{r, -h, 0f, r, h, 0f});
                lines.add(new float[]{-r, -h, 0f, -r, h, 0f});
                lines.add(new float[]{0f, -h, r, 0f, h, r});
                lines.add(new float[]{0f, -h, -r, 0f, h, -r});
                cap(lines, r, h, 1f);
                cap(lines, r, h, -1f);
            }
        }
        return lines;
    }

    private static void box(List<float[]> lines, Vector3f half) {
        float[][] corners = new float[8][];
        int i = 0;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    corners[i++] = new float[]{sx * half.x, sy * half.y, sz * half.z};
                }
            }
        }
        int[][] pairs = {
                {0, 1}, {2, 3}, {4, 5}, {6, 7},
                {0, 2}, {1, 3}, {4, 6}, {5, 7},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] pair : pairs) {
            float[] a = corners[pair[0]];
            float[] b = corners[pair[1]];
            lines.add(new float[]{a[0], a[1], a[2], b[0], b[1], b[2]});
        }
    }

    private static void circle(List<float[]> lines, float radius, float along, int axisA, int axisB) {
        float[] previous = null;
        float[] first = null;
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = i * 2 * Math.PI / SEGMENTS;
            float[] point = new float[3];
            point[axisA] = (float) (Math.cos(angle) * radius);
            point[axisB] = (float) (Math.sin(angle) * radius);
            point[3 - axisA - axisB] = along;
            if (previous != null) {
                lines.add(new float[]{previous[0], previous[1], previous[2],
                        point[0], point[1], point[2]});
            } else {
                first = point;
            }
            previous = point;
        }
        lines.add(new float[]{previous[0], previous[1], previous[2], first[0], first[1], first[2]});
    }

    private static void cap(List<float[]> lines, float radius, float halfHeight, float direction) {
        int steps = SEGMENTS / 2;
        for (int plane = 0; plane < 2; plane++) {
            float[] previous = null;
            for (int i = 0; i <= steps; i++) {
                double angle = i * Math.PI / steps;
                float flat = (float) (Math.cos(angle) * radius);
                float up = (float) (Math.sin(angle) * radius) * direction;
                float[] point = plane == 0
                        ? new float[]{flat, halfHeight * direction + up, 0f}
                        : new float[]{0f, halfHeight * direction + up, flat};
                if (previous != null) {
                    lines.add(new float[]{previous[0], previous[1], previous[2],
                            point[0], point[1], point[2]});
                }
                previous = point;
            }
        }
    }
}
