package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * A lens's depth of field: what is off the focus of the camera being looked through is blurred, by how far off it is
 * and how wide the lens is open ({@code CameraComponent.aperture}, {@code focusDistance}).
 *
 * <p>Whoever places the camera says what its lens is, every frame it has an aperture ({@link #lens}); with nobody
 * saying, nothing is drawn and nothing is paid. Drawn as one pass over the finished level, before Minecraft's hands
 * and its HUD, which stay sharp.
 *
 * <p>Under a shader pack, and with Fabulous graphics, the pass here has no depth it can trust; the lens is then handed
 * to Photon's own depth of field effect ({@link #submitToPhoton}), which Photon draws where those let it. Coarser, and
 * there.
 *
 * @implNote The circle of confusion is a thin lens's: a focal length {@code f} open at {@code N}, focused at {@code S},
 *     throws a point at distance {@code d} onto a circle {@code f² / (N (S − f)) · |d − S| / d} across — on a film
 *     {@code h} high, that fraction of the picture's height. A block is a metre. Unreal computes the same from its
 *     cine camera's filmback ({@code FPostProcessSettings.DepthOfFieldFstop}, {@code DepthOfFieldFocalDistance}).
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class DepthOfField {

    private DepthOfField() {}

    private static final ResourceLocation CHAIN =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "shaders/post/depth_of_field.json");

    /** The chain's one target of its own: where the blurred picture is drawn before it is copied back. */
    private static final String SWAP = "swap";

    /** The largest blur drawn, as a fraction of the window's height: past it the pass costs more than it shows. */
    private static final float MAX_CIRCLE = 0.022f;

    private static boolean wanted;
    private static float focusDistance;
    private static float circleScale;

    /** What the pass was last drawn with, for a test and a debugger: 0 when it was not drawn. */
    private static float drawnScale;

    @Nullable
    private static PostChain chain;

    private static int chainWidth;
    private static int chainHeight;
    private static boolean broken;

    /**
     * The lens the frame being set up is looked through. Said again every frame, or the next is sharp.
     *
     * @param focus         blocks in front of the lens that are sharp
     * @param aperture      the f-number; 0 or less for a sharp picture
     * @param blur          how much of the blur shows, 0..1: a view blending in from one with none
     * @param sensorHeight  the film's height, in millimetres
     * @param filmFov       the angle the film sees up it, in degrees
     * @param pictureHeight how much of the window's height the film's picture keeps, 0..1
     */
    public static void lens(
            float focus, float aperture, float blur, float sensorHeight, float filmFov, float pictureHeight) {
        circleScale =
                CameraView.blurAtInfinity(focus, aperture, sensorHeight, filmFov) * Math.max(0f, blur) * pictureHeight;
        focusDistance = Math.max(0.05f, focus);
        wanted = circleScale > 1e-5f;
        throughPhoton = wanted && ownPassUnusable();
        if (throughPhoton) {
            // asked for now, while the frame is being set up: Photon runs its effects in the middle of the level
            submitToPhoton();
        }
    }

    /**
     * Whether the pass here cannot be drawn: a shader pack owns the picture and its depth, or Fabulous graphics has
     * cleared the level's depth by the time the pass would run.
     */
    private static boolean ownPassUnusable() {
        return IrisCompat.isUsingShaderPack() || Minecraft.useShaderTransparency();
    }

    /** The widest Photon's blur is asked to go: past this its few taps come apart into copies of the picture. */
    private static final float PHOTON_MAX_RADIUS = 3f;

    /** How many pixels of the window one unit of Photon's blur radius spreads over: its kernel, at half size. */
    private static final float PHOTON_RADIUS_PIXELS = 6.5f;

    @Nullable
    private static IResourcePath photonEffect;

    private static final Map<String, Object> PHOTON_PARAMS = new HashMap<>();

    /**
     * The same lens through Photon's own depth of field effect, which Photon draws where a shader pack lets it: focused
     * where this one is, blurring as a lens does, as wide as its blur goes. A coarser picture than the pass here — one
     * blurred copy of the frame mixed in by how far off the focus a pixel is — and the one there is under a pack.
     */
    private static void submitToPhoton() {
        if (photonEffect == null) {
            photonEffect = PhotonPostFX.parsePath("depth_of_field");
        }
        Minecraft minecraft = Minecraft.getInstance();
        float pixels = Math.min(MAX_CIRCLE, circleScale) * minecraft.getMainRenderTarget().height;
        PHOTON_PARAMS.put("Radius", Math.min(PHOTON_MAX_RADIUS, pixels / PHOTON_RADIUS_PIXELS));
        PHOTON_PARAMS.put("FocusDistance", focusDistance);
        // as a lens: a pixel's share of its own depth off the focus, the whole blur where that is all of it
        PHOTON_PARAMS.put("Lens", 1f);
        PHOTON_PARAMS.put("FocusRange", 1f);
        PHOTON_PARAMS.put("Near", 0.05f);
        PHOTON_PARAMS.put("Far", minecraft.gameRenderer.getDepthFar());
        PhotonPostFX.submit(photonEffect, PHOTON_PARAMS, 1f);
    }

    /** Whether the last lens was handed to Photon's effect rather than drawn by the pass here. */
    public static boolean isThroughPhoton() {
        return throughPhoton;
    }

    private static boolean throughPhoton;

    /** What the last frame's pass was drawn with ({@code CocScale}); 0 for a frame drawn sharp. */
    public static float drawnScale() {
        return drawnScale;
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        boolean draw = wanted;
        wanted = false;
        drawnScale = 0f;
        if (draw && throughPhoton) {
            // Photon drew it, earlier in the frame
            drawnScale = circleScale;
            return;
        }
        if (!draw || broken || ownPassUnusable()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.getMainRenderTarget();
        PostChain pass = chain(minecraft, main);
        if (pass == null) {
            return;
        }
        pass.setUniform("Near", 0.05f);
        pass.setUniform("Far", minecraft.gameRenderer.getDepthFar());
        pass.setUniform("FocusDistance", focusDistance);
        pass.setUniform("CocScale", circleScale);
        pass.setUniform("MaxCoc", Math.min(MAX_CIRCLE, circleScale));
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();
        pass.process(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        // Back onto the level's own picture by a plain copy of the colour, and not by a second pass of the chain: a
        // pass clears what it writes to — the level's depth with it — and Minecraft's own copying pass blends by
        // alpha, which the sky's cleared band above the horizon has none of; it came back black.
        RenderTarget blurred = pass.getTempTarget(SWAP);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, blurred.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0,
                0,
                blurred.width,
                blurred.height,
                0,
                0,
                main.width,
                main.height,
                GL11.GL_COLOR_BUFFER_BIT,
                GL11.GL_NEAREST);
        // as the level left them: what is drawn next (the hands, a later stage's listener) expects both
        main.bindWrite(false);
        RenderSystem.enableDepthTest();
        drawnScale = circleScale;
    }

    @Nullable
    private static PostChain chain(Minecraft minecraft, RenderTarget main) {
        if (chain != null && (chainWidth != main.width || chainHeight != main.height)) {
            chain.resize(main.width, main.height);
            chainWidth = main.width;
            chainHeight = main.height;
        }
        if (chain == null) {
            try {
                chain = new PostChain(minecraft.getTextureManager(), minecraft.getResourceManager(), main, CHAIN);
                chain.resize(main.width, main.height);
                chainWidth = main.width;
                chainHeight = main.height;
            } catch (Exception e) {
                // once: a pass that cannot be built is not built again every frame
                broken = true;
                EntityStudio.LOGGER.error("[es] the depth of field pass could not be made; pictures stay sharp", e);
            }
        }
        return chain;
    }

    /** Out of the world the pass and its window-sized target are let go of; the next lens makes them again. */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (chain != null) {
            chain.close();
            chain = null;
        }
    }

    /** The mod bus's half: shaders are loaded again with the resources, and the pass with them. */
    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
    public static final class Reload {

        private Reload() {}

        @SubscribeEvent
        public static void onRegisterShaders(RegisterShadersEvent event) {
            if (chain != null) {
                chain.close();
                chain = null;
            }
            broken = false;
        }
    }
}
