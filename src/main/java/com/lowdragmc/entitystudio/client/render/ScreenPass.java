package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

/**
 * One of our core shaders drawn over every pixel of a viewport at once, for what is done to a frame already drawn.
 * Loaded the first time it is asked for; freed with whoever holds it ({@link #release}). Render thread.
 */
public final class ScreenPass {

    private final String name;

    @Nullable
    private ShaderInstance shader;

    private boolean attempted;

    /** @param name the shader's file, {@code assets/es/shaders/core/<name>.json}, over the format {@code POSITION} */
    public ScreenPass(String name) {
        this.name = name;
    }

    /** The shader, to give its uniforms and samplers to; null when it does not load, which the log says once. */
    @Nullable
    public ShaderInstance shader() {
        if (shader != null || attempted) {
            return shader;
        }
        attempted = true;
        try {
            shader = new ShaderInstance(
                    Minecraft.getInstance().getResourceManager(),
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, name),
                    DefaultVertexFormat.POSITION);
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[studio] failed to load the {} shader", name, e);
        }
        return shader;
    }

    /**
     * Draws {@code shader} over a rectangle of a framebuffer, with neither depth nor culling, and binds back what was
     * bound.
     *
     * @param blend sets the blending and the colour mask it is drawn with, both put back to what vanilla expects after
     */
    public static void draw(
            ShaderInstance shader, int framebuffer, int x, int y, int width, int height, Runnable blend) {
        int savedFbo = GlStateManager.getBoundFramebuffer();
        int[] savedViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
        shader.apply();
        try {
            // after apply: a pack locks the depth and colour masks as any program not its own is applied, and with
            // unknown shaders allowed binds its own framebuffer instead
            IrisCompat.unlockDepthColorIfLocked();
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            RenderSystem.viewport(x, y, width, height);
            GlStateManager._disableDepthTest();
            GlStateManager._depthMask(false);
            GlStateManager._disableCull();
            blend.run();

            BufferBuilder triangle =
                    Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            triangle.addVertex(-1f, -1f, 0f);
            triangle.addVertex(3f, -1f, 0f);
            triangle.addVertex(-1f, 3f, 0f);
            BufferUploader.draw(triangle.buildOrThrow());
        } finally {
            shader.clear();
            GlStateManager._colorMask(true, true, true, true);
            RenderSystem.defaultBlendFunc();
            GlStateManager._disableBlend();
            GlStateManager._enableCull();
            GlStateManager._depthMask(true);
            GlStateManager._enableDepthTest();
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            LatePass.restoreFramebuffer(savedFbo, savedViewport);
        }
    }

    /** Draws the depth {@code shader} gives each pixel alone, whatever is there, from the lower left corner on. */
    static void drawDepth(ShaderInstance shader, int framebuffer, int width, int height) {
        draw(shader, framebuffer, 0, 0, width, height, () -> {
            GlStateManager._colorMask(false, false, false, false);
            GlStateManager._enableDepthTest();
            GlStateManager._depthFunc(GL11.GL_ALWAYS);
            GlStateManager._depthMask(true);
        });
        GlStateManager._depthFunc(GL11.GL_LEQUAL);
    }

    /** Frees the shader, which is loaded again, from the resources as they are then, when it is next asked for. */
    public void release() {
        if (shader != null) {
            shader.close();
            shader = null;
        }
        attempted = false;
    }
}
