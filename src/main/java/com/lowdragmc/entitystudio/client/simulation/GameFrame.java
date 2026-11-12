package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.client.RenderTargetScope;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The game's frame — the world and the HUD — copied into a texture for the editor's Game view (doc 63 §11). Taken
 * before the screen is drawn over it, so an editor shown as that screen is not in its own picture; with no screen, at
 * the end of the frame. Only while a view drew it in the last frame.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class GameFrame {

    /** Frames nobody drew it for before the texture is let go — a window-sized texture is tens of megabytes. */
    private static final int IDLE_FRAMES = 200;

    @Nullable
    private static TextureTarget target;

    private static int frame;
    private static int wantedAt = Integer.MIN_VALUE / 2;
    private static int copiedAt = Integer.MIN_VALUE / 2;
    private static int copies;

    private GameFrame() {}

    /** A view is drawing the frame: keep copying it. With no world there is nothing to copy, and the texture goes. */
    public static void request() {
        if (Minecraft.getInstance().level != null) {
            wantedAt = frame;
        }
    }

    /** The texture, or -1 when there is none. */
    public static int texture() {
        return target == null ? -1 : target.getColorTextureId();
    }

    public static int width() {
        return target == null ? 0 : target.width;
    }

    public static int height() {
        return target == null ? 0 : target.height;
    }

    public static int copies() {
        return copies;
    }

    @SubscribeEvent
    public static void beforeScreen(ScreenEvent.Render.Pre event) {
        // the HUD is drawn in batches; what is still in the batch is not in the frame yet
        event.getGuiGraphics().flush();
        capture();
    }

    @SubscribeEvent
    public static void afterFrame(RenderFrameEvent.Post event) {
        if (Minecraft.getInstance().screen == null) {
            capture();
        }
        frame++;
        if (target != null && frame - wantedAt > IDLE_FRAMES) {
            target.destroyBuffers();
            target = null;
        }
    }

    private static void capture() {
        Minecraft minecraft = Minecraft.getInstance();
        if (copiedAt == frame || frame - wantedAt > 1 || minecraft.level == null) {
            return;
        }
        RenderTarget main = minecraft.getMainRenderTarget();
        if (main.width <= 0 || main.height <= 0) {
            return;
        }
        copiedAt = frame;
        // ⚠️ the scope first: making or resizing a target binds the window's framebuffer on the way out
        try (var ignored = RenderTargetScope.capture()) {
            if (target == null || target.width != main.width || target.height != main.height) {
                if (target == null) {
                    target = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
                } else {
                    target.resize(main.width, main.height, Minecraft.ON_OSX);
                }
                // shown smaller than it was drawn: nearest, which every new target gets, shimmers and garbles the HUD
                target.setFilterMode(GL11.GL_LINEAR);
            }
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
            GlStateManager._glBlitFrameBuffer(
                    0,
                    0,
                    main.width,
                    main.height,
                    0,
                    0,
                    target.width,
                    target.height,
                    GL11.GL_COLOR_BUFFER_BIT,
                    GL11.GL_NEAREST);
            // ⚠️ the world leaves the main target's alpha wherever it likes: opaque, or the view would blend it away
            target.bindWrite(false);
            RenderSystem.colorMask(false, false, false, true);
            RenderSystem.clearColor(0, 0, 0, 1);
            RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.colorMask(true, true, true, true);
        }
        copies++;
    }
}
