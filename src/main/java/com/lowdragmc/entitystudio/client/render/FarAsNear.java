package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The bodies seen from afar ({@code client/far}) before those who lay something over all the level's depth has far away:
 * a shader pack the sky, from about the render distance on, whatever that is; a mod that draws terrain of its own past
 * the level's ({@link DistantTerrain}) that.
 *
 * <p>The bodies are drawn where they are, so what stands in front hides them. For as long as it takes the other to do
 * that, and no longer, the level's depth has them nearer. What is drawn before and after, the particles, the water,
 * their own see-through parts, lies in front of them and behind them as it does.
 *
 * <p>What is see-through leaves no depth, and goes with what lies behind it: with that far away, it is covered however
 * near it is. Where the other comes after it is drawn, its depth is told for as long too ({@link LatePass#tellDepths}).
 * Render thread.
 */
public final class FarAsNear {

    /** Up to how much of the distance asked for everybody leaves what is drawn there. */
    public static final float CLEAR = 0.5f;

    private static final ScreenPass NEARER = new ScreenPass("es_far_as_near");
    private static final ScreenPass PUT = new ScreenPass("es_give_back_depth");

    /** The level's depth as it is told. */
    private static final SceneCopy TOLD = new SceneCopy(true);
    /** As it is, before and after they are drawn; before it is told, from then on. */
    private static final SceneCopy BEFORE = new SceneCopy(true);

    private static final SceneCopy AFTER = new SceneCopy(true);
    private static final SceneCopy NOW = new SceneCopy(true);

    private static int toldFramebuffer;

    /** As {@link #drawn} was last given them. */
    private static final Matrix4f projection = new Matrix4f();

    private static float within;

    /** Of the level being drawn: whether some of them are nearer in {@link #TOLD}, and whether it is told so. */
    private static boolean anyNearer;

    private static boolean told;

    private FarAsNear() {}

    /** Before the first of them is drawn, all that is not one of them drawn. */
    public static void begin() {
        copy(TOLD);
        copy(BEFORE);
    }

    /**
     * The last of them is drawn, through {@code projection}.
     *
     * @param within they are told no further than a little over half of this away
     */
    public static void drawn(Matrix4f projection, float within) {
        FarAsNear.projection.set(projection);
        FarAsNear.within = within;
        anyNearer = nearer(BEFORE, toldFramebuffer());
    }

    /** Puts what is drawn into the level's depth since it was {@code without} into {@code framebuffer}'s, nearer. */
    private static boolean nearer(SceneCopy without, int framebuffer) {
        ShaderInstance shader = NEARER.shader();
        if (shader == null) {
            return false;
        }
        RenderTarget main = main();
        float scale = LateUnderPack.levelScale();
        shader.setSampler("Without", without.texture());
        shader.setSampler("With", copy(AFTER));
        shader.safeGetUniform("LevelProj").set(projection);
        shader.safeGetUniform("LevelProjInverse").set(projection.invert(new Matrix4f()));
        shader.safeGetUniform("LevelSize").set(main.width * scale, main.height * scale);
        shader.safeGetUniform("Within").set(within);
        ScreenPass.drawDepth(shader, framebuffer, main.width, main.height);
        return true;
    }

    /**
     * Has the level's depth say so, right before the other goes by it.
     *
     * @return whether there is something to {@link #takeBack}
     */
    public static boolean tell() {
        return tell(null, null);
    }

    /**
     * {@link #tell()}, and of what of ours is drawn already and left no depth.
     *
     * @param afar   draws the depth of what of that is seen from afar, which is told nearer; null for none
     * @param others draws the depth of the rest, which is told where it is; null for none
     */
    static boolean tell(@Nullable Runnable afar, @Nullable Runnable others) {
        told = (anyNearer || afar != null || others != null) && PUT.shader() != null;
        if (!told) {
            return false;
        }
        copy(BEFORE);
        if (anyNearer) {
            put(AFTER, TOLD);
        }
        if (afar != null) {
            copy(TOLD);
            afar.run();
            nearer(TOLD, main().frameBufferId);
        }
        if (others != null) {
            others.run();
        }
        copy(TOLD);
        anyNearer = false;
        return true;
    }

    /** Has it say where they are again, the other done with that. */
    public static void takeBack() {
        if (told) {
            told = false;
            put(TOLD, BEFORE);
        }
    }

    /** Puts {@code with} in the place of what is {@code laid} in the level's depth, but where nearer things are since. */
    private static void put(SceneCopy laid, SceneCopy with) {
        ShaderInstance shader = PUT.shader();
        if (shader == null) {
            return;
        }
        RenderTarget main = main();
        shader.setSampler("Now", copy(NOW));
        shader.setSampler("Laid", laid.texture());
        shader.setSampler("Before", with.texture());
        ScreenPass.drawDepth(shader, main.frameBufferId, main.width, main.height);
    }

    private static int copy(SceneCopy into) {
        RenderTarget main = main();
        return into.copy(main.frameBufferId, main.getDepthTextureId());
    }

    private static RenderTarget main() {
        return Minecraft.getInstance().getMainRenderTarget();
    }

    private static int toldFramebuffer() {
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
        anyNearer = false;
        told = false;
    }

    static void endFrame() {
        forgetLevel();
        TOLD.endFrame();
        BEFORE.endFrame();
        AFTER.endFrame();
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
        BEFORE.release();
        AFTER.release();
        NOW.release();
        if (toldFramebuffer != 0) {
            GlStateManager._glDeleteFramebuffers(toldFramebuffer);
            toldFramebuffer = 0;
        }
    }
}
