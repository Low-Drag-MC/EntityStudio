package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The bodies seen from afar ({@code client/far}) under a shader pack. A pack lays the sky over what its depth has about
 * as far away as the render distance, whatever that is: what we draw past there would never be seen.
 *
 * <p>They are drawn where they are, so what stands in front hides them. For as long as the pack lights and fogs what is
 * opaque, and no longer, its depth has them nearer than that fog, and going out into it toward the end of how far each
 * is seen. What is drawn before and after, the particles, the water, their own see-through parts, lies in front of them
 * and behind them as it does. Render thread.
 */
public final class FarUnderPack {

    /** Up to how much of the render distance every pack leaves what it draws clear. */
    public static final float CLEAR = 0.5f;

    private static final ScreenPass NEARER = new ScreenPass("es_far_under_pack");
    private static final ScreenPass PUT = new ScreenPass("es_give_back_depth");

    /** The level's depth as it is told the pack. */
    private static final SceneCopy TOLD = new SceneCopy(true);
    /** As it is, before and after the last of them were drawn. */
    private static SceneCopy before = new SceneCopy(true);

    private static SceneCopy after = new SceneCopy(true);
    private static final SceneCopy NOW = new SceneCopy(true);

    private static int toldFramebuffer;

    // of the level being drawn
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static boolean begun;
    private static boolean anyNearer;

    private FarUnderPack() {}

    /** Before the first of them is drawn, all that is not one of them drawn. Nothing the second time. */
    public static void begin(Matrix4f projection) {
        if (begun) {
            return;
        }
        begun = true;
        PROJECTION.set(projection);
        copy(TOLD);
        copy(after);
    }

    /**
     * Some of them are drawn.
     *
     * @param fog where those go out of sight
     */
    public static void drawn(DrawFog fog) {
        SceneCopy last = before;
        before = after;
        after = last;
        copy(after);
        ShaderInstance shader = NEARER.shader();
        if (shader == null) {
            return;
        }
        RenderTarget main = main();
        float scale = LateUnderPack.levelScale();
        shader.setSampler("Without", before.texture());
        shader.setSampler("With", after.texture());
        shader.safeGetUniform("LevelProj").set(PROJECTION);
        shader.safeGetUniform("LevelProjInverse").set(PROJECTION.invert(new Matrix4f()));
        shader.safeGetUniform("LevelSize").set(main.width * scale, main.height * scale);
        shader.safeGetUniform("RenderDistance")
                .set(Minecraft.getInstance().gameRenderer.getRenderDistance());
        shader.safeGetUniform("Fog").set(fog.start(), fog.end());
        ScreenPass.drawDepth(shader, told(), main.width, main.height);
        anyNearer = true;
    }

    /**
     * Has the pack's depth say so, right before it lights what is opaque.
     *
     * @return whether there is something to {@link #takeBack}
     */
    public static boolean tell() {
        return anyNearer && put(after, TOLD);
    }

    /** Has it say where they are again, the pack done with that. */
    public static void takeBack() {
        anyNearer = false;
        put(TOLD, after);
    }

    /** Puts {@code with} in the place of what is {@code laid} in the level's depth, but where nearer things are since. */
    private static boolean put(SceneCopy laid, SceneCopy with) {
        ShaderInstance shader = PUT.shader();
        if (shader == null) {
            return false;
        }
        RenderTarget main = main();
        shader.setSampler("Now", copy(NOW));
        shader.setSampler("Laid", laid.texture());
        shader.setSampler("Before", with.texture());
        ScreenPass.drawDepth(shader, main.frameBufferId, main.width, main.height);
        return true;
    }

    private static int copy(SceneCopy into) {
        RenderTarget main = main();
        return into.copy(main.frameBufferId, main.getDepthTextureId());
    }

    /** A pack's depth is the main target's. */
    private static RenderTarget main() {
        return Minecraft.getInstance().getMainRenderTarget();
    }

    /** {@link #TOLD}, to draw into. */
    private static int told() {
        int saved = GlStateManager.getBoundFramebuffer();
        if (toldFramebuffer == 0) {
            toldFramebuffer = GlStateManager.glGenFramebuffers();
        }
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, toldFramebuffer);
        GlStateManager._glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, TOLD.texture(), 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, saved);
        return toldFramebuffer;
    }

    /** Lets go of a level, one that broke off too. */
    static void forgetLevel() {
        begun = false;
        anyNearer = false;
    }

    static void endFrame() {
        forgetLevel();
        TOLD.endFrame();
        before.endFrame();
        after.endFrame();
        NOW.endFrame();
    }

    static void reloadShaders() {
        NEARER.release();
        PUT.release();
    }

    static void release() {
        forgetLevel();
        reloadShaders();
        TOLD.release();
        before.release();
        after.release();
        NOW.release();
        if (toldFramebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(toldFramebuffer);
            toldFramebuffer = 0;
        }
    }
}
