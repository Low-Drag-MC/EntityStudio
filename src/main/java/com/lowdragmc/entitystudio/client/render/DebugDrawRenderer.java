package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>What {@link DebugDraw} holds, drawn</b> — this client's level's lines and, in a game it hosts,
 * the server level's of the same dimension (a server-side script asked with its debug on).
 *
 * <p>Lines depth-tested, as Unreal draws debug lines by default ({@code SDPG_World}): a trace behind a
 * wall is hidden by it. Strings over everything, as Unreal's HUD draws them. Always on, unlike the
 * F3+B outlines — a query that asks to be drawn is an author asking to see it, and the switch is on
 * the query.
 */
public final class DebugDrawRenderer {

    /** What the strings are drawn into before they are flushed — theirs alone. */
    private static final ByteBufferBuilder TEXT_BYTES = new ByteBufferBuilder(1536);

    private DebugDrawRenderer() {}

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Camera camera) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        List<DebugDraw.Mark> marks = new ArrayList<>(DebugDraw.marks(level));
        List<DebugDraw.Text> texts = new ArrayList<>(DebugDraw.texts(level));
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null) {
            ServerLevel hosted = server.getLevel(level.dimension());
            if (hosted != null) {
                marks.addAll(DebugDraw.marks(hosted));
                texts.addAll(DebugDraw.texts(hosted));
            }
        }
        // how many blocks one pixel is at one block away: a point and a string are sized on screen, as Unreal's are
        double pixelAtOne = 2.0
                * Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0)
                / Math.max(1, minecraft.getWindow().getHeight());
        if (!texts.isEmpty()) {
            renderTexts(poseStack, camera, texts, pixelAtOne);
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

    /**
     * Unreal's HUD debug text ({@code HUD.cpp:683-773}): each string facing the camera, its top left at its place, the
     * font's pixels the GUI's at {@code scale}, over the world rather than in it; one behind the camera is not drawn.
     */
    private static void renderTexts(PoseStack poseStack, Camera camera, List<DebugDraw.Text> texts, double pixelAtOne) {
        // the strings' own buffers: flushing them flushes the strings alone, not the level's other batches still
        // pending
        // (a translucent one drawn early would be drawn out of order)
        MultiBufferSource.BufferSource bufferSource = MultiBufferSource.immediate(TEXT_BYTES);
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        double guiScale = minecraft.getWindow().getGuiScale();
        double cx = camera.getPosition().x;
        double cy = camera.getPosition().y;
        double cz = camera.getPosition().z;
        Vector3f look = camera.getLookVector();
        for (DebugDraw.Text text : texts) {
            double dx = text.x() - cx;
            double dy = text.y() - cy;
            double dz = text.z() - cz;
            if (dx * look.x() + dy * look.y() + dz * look.z() <= 0.0) {
                continue;
            }
            float scale = (float) (Math.sqrt(dx * dx + dy * dy + dz * dz) * pixelAtOne * guiScale * text.scale());
            poseStack.pushPose();
            poseStack.translate(dx, dy, dz);
            poseStack.mulPose(camera.rotation());
            poseStack.scale(scale, -scale, scale);
            font.drawInBatch(
                    text.text(),
                    0f,
                    0f,
                    text.argb(),
                    text.shadow(),
                    poseStack.last().pose(),
                    bufferSource,
                    Font.DisplayMode.SEE_THROUGH,
                    0,
                    LightTexture.FULL_BRIGHT);
            poseStack.popPose();
        }
        bufferSource.endBatch();
    }
}
