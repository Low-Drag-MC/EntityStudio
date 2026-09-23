package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What {@link DebugDraw} holds, drawn</b> — this client's level's lines and, in a game it hosts,
 * the server level's of the same dimension (a server-side script asked with its debug on).
 *
 * <p>Depth-tested, as Unreal draws debug lines by default ({@code SDPG_World}): a trace behind a wall
 * is hidden by it. Always on, unlike the F3+B outlines — a query that asks to be drawn is an author
 * asking to see it, and the switch is on the query.
 */
public final class DebugDrawRenderer {

    private DebugDrawRenderer() {
    }

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Camera camera) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        List<DebugDraw.Mark> marks = new ArrayList<>(DebugDraw.marks(level));
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null) {
            ServerLevel hosted = server.getLevel(level.dimension());
            if (hosted != null) {
                marks.addAll(DebugDraw.marks(hosted));
            }
        }
        if (marks.isEmpty()) {
            return;
        }
        // vanilla's own pending lines go out first, as they would have without us
        bufferSource.endBatch(RenderType.lines());
        VertexConsumer buffer = bufferSource.getBuffer(RenderType.lines());
        Matrix4f pose = poseStack.last().pose();
        double cx = camera.getPosition().x;
        double cy = camera.getPosition().y;
        double cz = camera.getPosition().z;
        // how many blocks one pixel is at one block away: a point is sized on screen, as Unreal's is
        double pixelAtOne = 2.0 * Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0)
                / Math.max(1, minecraft.getWindow().getHeight());
        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();
        for (DebugDraw.Mark mark : marks) {
            Vector3f a = new Vector3f((float) (mark.ax() - cx), (float) (mark.ay() - cy), (float) (mark.az() - cz));
            if (!mark.isPoint()) {
                Vector3f b = new Vector3f((float) (mark.bx() - cx), (float) (mark.by() - cy), (float) (mark.bz() - cz));
                ColliderOutlines.segment(buffer, pose, a, b, mark.argb());
                continue;
            }
            float half = (float) (a.length() * pixelAtOne * mark.pointSize() / 2.0);
            Vector3f l = new Vector3f(left).mul(half);
            Vector3f u = new Vector3f(up).mul(half);
            Vector3f topLeft = new Vector3f(a).add(l).add(u);
            Vector3f topRight = new Vector3f(a).sub(l).add(u);
            Vector3f bottomRight = new Vector3f(a).sub(l).sub(u);
            Vector3f bottomLeft = new Vector3f(a).add(l).sub(u);
            // a square facing the camera, crossed, since a line pass cannot fill one
            ColliderOutlines.segment(buffer, pose, topLeft, topRight, mark.argb());
            ColliderOutlines.segment(buffer, pose, topRight, bottomRight, mark.argb());
            ColliderOutlines.segment(buffer, pose, bottomRight, bottomLeft, mark.argb());
            ColliderOutlines.segment(buffer, pose, bottomLeft, topLeft, mark.argb());
            ColliderOutlines.segment(buffer, pose, topLeft, bottomRight, mark.argb());
            ColliderOutlines.segment(buffer, pose, topRight, bottomLeft, mark.argb());
        }
        bufferSource.endBatch(RenderType.lines());
    }
}
