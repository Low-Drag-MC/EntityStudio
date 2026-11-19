package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import org.jetbrains.annotations.Nullable;

/**
 * The game's frame as an editor view draws it ({@link GameFrame}): for the Game view, and for any other view that shows
 * the level as it is — the sequence editor's preview. There is one frame, the game window's, whoever draws it.
 */
public final class GamePicture {

    private GamePicture() {}

    /** The frame, over whatever rectangle it is drawn into; nothing while there is none. */
    public static final IGuiTexture FRAME = (graphics, mouseX, mouseY, x, y, width, height, partialTicks) -> {
        int texture = GameFrame.texture();
        if (texture < 0) {
            return;
        }
        // drawn at once while the UI's drawing waits in a batch: the view's background would be drawn over it
        graphics.flush();
        var pose = graphics.pose().last().pose();
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0);
        buffer.addVertex(pose, x + width, y, 0).setUv(1, 1);
        buffer.addVertex(pose, x, y, 0).setUv(0, 1);
        buffer.addVertex(pose, x, y + height, 0).setUv(0, 0);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    };

    /**
     * Where the picture is drawn in {@code frame}: the whole of it at the window's proportions, letterboxed.
     *
     * @return {@code x, y, width, height}; null with no frame yet
     */
    public static float @Nullable [] within(UIElement frame) {
        if (GameFrame.texture() < 0 || GameFrame.height() == 0) {
            return null;
        }
        float aspect = GameFrame.width() / (float) GameFrame.height();
        float width = frame.getContentWidth();
        float height = width / aspect;
        if (height > frame.getContentHeight()) {
            height = frame.getContentHeight();
            width = height * aspect;
        }
        return new float[] {
            frame.getContentX() + (frame.getContentWidth() - width) / 2,
            frame.getContentY() + (frame.getContentHeight() - height) / 2,
            width,
            height
        };
    }
}
