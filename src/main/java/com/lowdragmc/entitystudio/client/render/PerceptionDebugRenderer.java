package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.debug.PerceptionDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * An AI perception, drawn where it is (doc 50 §6): Unreal's gameplay debugger "Perception" category (the sight and
 * hearing configs' and {@code UAIPerceptionComponent}'s {@code DescribeSelfToGameplayDebugger}), for every perception
 * the debugger is looking at ({@code F3 + E}, a window's tab). Sight's cone (its two edges and the line it looks
 * along, turned about the vertical as Unreal's are) and its sight and lose-sight rings, green and pink; hearing's ring,
 * yellow; and a mark at each stimulus with a line to it from the eyes, in its sense's colour, dimmed once it is lost.
 *
 * <p>From the server's readings, the only side that perceives: what is drawn is a few ticks old.
 */
public final class PerceptionDebugRenderer {

    private static final int RING_SEGMENTS = 48;
    private static final int LOSE_SIGHT = 0xFFFF40C0;
    private static final float MARK = 0.25f;

    private PerceptionDebugRenderer() {}

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Camera camera) {
        List<PerceptionDebugSnapshot> readings = DebugReceiver.latestOf(PerceptionReading.INSTANCE);
        if (readings.isEmpty()) {
            return;
        }
        Vec3 eye = camera.getPosition();
        Matrix4f pose = poseStack.last().pose();
        VertexConsumer lines = bufferSource.getBuffer(RenderType.lines());
        for (PerceptionDebugSnapshot reading : readings) {
            draw(lines, pose, eye, reading);
        }
        bufferSource.endBatch(RenderType.lines());
    }

    private static void draw(VertexConsumer lines, Matrix4f pose, Vec3 camera, PerceptionDebugSnapshot reading) {
        float x = (float) (reading.eyeX() - camera.x);
        float y = (float) (reading.eyeY() - camera.y);
        float z = (float) (reading.eyeZ() - camera.z);
        double yaw = Math.atan2(reading.dirZ(), reading.dirX());
        for (PerceptionDebugSnapshot.Sense sense : reading.senses()) {
            if (!sense.enabled()) {
                continue;
            }
            if (AISenses.SIGHT.equals(sense.id())) {
                float far = Math.max(sense.radius(), sense.loseRadius());
                double half = Math.toRadians(Math.min(180f, sense.halfAngle()));
                ray(lines, pose, x, y, z, yaw, far, sense.color());
                ray(lines, pose, x, y, z, yaw + half, far, sense.color());
                ray(lines, pose, x, y, z, yaw - half, far, sense.color());
                ring(lines, pose, x, y, z, sense.radius(), sense.color());
                ring(lines, pose, x, y, z, sense.loseRadius(), LOSE_SIGHT);
            } else if (sense.radius() > 0f) {
                ring(lines, pose, x, y, z, sense.radius(), sense.color());
            }
        }
        for (PerceptionDebugSnapshot.Known known : reading.known()) {
            for (PerceptionDebugSnapshot.Stimulus stimulus : known.stimuli()) {
                int color = stimulus.sensed() ? stimulus.color() : dim(stimulus.color());
                float sx = (float) (stimulus.x() - camera.x);
                float sy = (float) (stimulus.y() - camera.y);
                float sz = (float) (stimulus.z() - camera.z);
                line(lines, pose, x, y, z, sx, sy, sz, color);
                line(lines, pose, sx - MARK, sy, sz, sx + MARK, sy, sz, color);
                line(lines, pose, sx, sy - MARK, sz, sx, sy + MARK, sz, color);
                line(lines, pose, sx, sy, sz - MARK, sx, sy, sz + MARK, color);
            }
        }
    }

    /** A line from the eyes out along {@code yaw}, level. */
    private static void ray(
            VertexConsumer lines, Matrix4f pose, float x, float y, float z, double yaw, float length, int color) {
        line(
                lines,
                pose,
                x,
                y,
                z,
                x + (float) (Math.cos(yaw) * length),
                y,
                z + (float) (Math.sin(yaw) * length),
                color);
    }

    /** A level ring round the eyes. */
    private static void ring(VertexConsumer lines, Matrix4f pose, float x, float y, float z, float radius, int color) {
        if (radius <= 0f) {
            return;
        }
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a = Math.PI * 2 * i / RING_SEGMENTS;
            double b = Math.PI * 2 * (i + 1) / RING_SEGMENTS;
            line(
                    lines,
                    pose,
                    x + (float) (Math.cos(a) * radius),
                    y,
                    z + (float) (Math.sin(a) * radius),
                    x + (float) (Math.cos(b) * radius),
                    y,
                    z + (float) (Math.sin(b) * radius),
                    color);
        }
    }

    private static void line(
            VertexConsumer lines,
            Matrix4f pose,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            int color) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0E-6f) {
            return;
        }
        lines.addVertex(pose, x0, y0, z0).setColor(color).setNormal(dx / length, dy / length, dz / length);
        lines.addVertex(pose, x1, y1, z1).setColor(color).setNormal(dx / length, dy / length, dz / length);
    }

    /** Half as bright, as Unreal draws a stimulus no longer sensed. */
    private static int dim(int argb) {
        int r = (argb >> 16 & 0xFF) / 2;
        int g = (argb >> 8 & 0xFF) / 2;
        int b = (argb & 0xFF) / 2;
        return argb & 0xFF000000 | r << 16 | g << 8 | b;
    }
}
