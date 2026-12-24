package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.util.TriState;

/**
 * What a view puts on the screen besides the level: the black bars of a picture held to a film's shape
 * ({@code CameraComponent.constrainAspectRatio}), a fade to a colour, and the HUD hidden for a cutscene, the names over
 * bodies with it.
 *
 * <p>The bars are laid over a level drawn across the whole window, and the field of view is widened to match
 * ({@code CameraView.windowFov}), so what shows between them is what the film frames. Whoever places the camera sets
 * the picture size every frame ({@link #picture}); fades and the hidden HUD are held per requester until it lets go.
 *
 * <p>Fades are drawn above every layer, the HUD's included: a fade to black covers the hotbar too.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ViewScreen {

    private ViewScreen() {}

    /** The fades' layer, above every other. */
    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "view");

    /** The bars' layer, below every other. */
    public static final ResourceLocation BARS = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "view_bars");

    private static float pictureWidth = 1f;
    private static float pictureHeight = 1f;

    private record Fade(float amount, int color) {}

    private static final Map<Object, Fade> FADES = new IdentityHashMap<>();
    private static final Map<Object, Boolean> HUD_HIDDEN = new IdentityHashMap<>();

    /** How much of the window's width and height the picture keeps this frame, each 0..1: the rest is bars. */
    public static void picture(float width, float height) {
        pictureWidth = Math.max(0f, Math.min(1f, width));
        pictureHeight = Math.max(0f, Math.min(1f, height));
    }

    public static float pictureWidth() {
        return pictureWidth;
    }

    public static float pictureHeight() {
        return pictureHeight;
    }

    public static float windowAspect() {
        var window = Minecraft.getInstance().getWindow();
        return window.getHeight() <= 0 ? 0f : (float) window.getWidth() / window.getHeight();
    }

    /**
     * Covers the screen with {@code color} by {@code amount} (0..1), held for {@code by} until changed or
     * {@linkplain #release released}.
     *
     * @param color {@code 0xRRGGBB}
     */
    public static void fade(Object by, float amount, int color) {
        if (amount <= 0f) {
            FADES.remove(by);
        } else {
            FADES.put(by, new Fade(Math.min(1f, amount), color));
        }
    }

    public static void hideHud(Object by, boolean hidden) {
        if (hidden) {
            HUD_HIDDEN.put(by, Boolean.TRUE);
        } else {
            HUD_HIDDEN.remove(by);
        }
    }

    public static void release(Object by) {
        FADES.remove(by);
        HUD_HIDDEN.remove(by);
    }

    public static boolean isHudHidden() {
        return !HUD_HIDDEN.isEmpty();
    }

    /** 0..1: the strongest of the current fades. */
    public static float fadeAmount() {
        float most = 0f;
        for (Fade fade : FADES.values()) {
            most = Math.max(most, fade.amount);
        }
        return most;
    }

    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        FADES.clear();
        HUD_HIDDEN.clear();
        picture(1f, 1f);
    }

    /** With the HUD hidden every layer but ours goes, other mods' too: a cutscene shows only the picture. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (isHudHidden() && !event.getName().equals(LAYER) && !event.getName().equals(BARS)) {
            event.setCanceled(true);
        }
    }

    /**
     * With the HUD hidden no body has its name over it, as under F1: names are drawn with the body, on no layer. A mod
     * that says a name shows whatever happens is kept to, as it is under F1.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderNameTag(RenderNameTagEvent event) {
        if (isHudHidden() && event.canRender().isDefault()) {
            event.setCanRender(TriState.FALSE);
        }
    }

    /** The bars are part of the picture, so below the HUD: a hotbar kept through a shot is drawn over them. */
    private static void renderBars(GuiGraphics graphics, DeltaTracker delta) {
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        if (pictureHeight < 1f) {
            int bar = Math.round(height * (1f - pictureHeight) / 2f);
            graphics.fill(0, 0, width, bar, 0xFF000000);
            graphics.fill(0, height - bar, width, height, 0xFF000000);
        }
        if (pictureWidth < 1f) {
            int bar = Math.round(width * (1f - pictureWidth) / 2f);
            graphics.fill(0, 0, bar, height, 0xFF000000);
            graphics.fill(width - bar, 0, width, height, 0xFF000000);
        }
    }

    /** Draws the fades. */
    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        for (Fade fade : FADES.values()) {
            int alpha = Math.round(fade.amount * 255f);
            if (alpha > 0) {
                graphics.fill(0, 0, width, height, alpha << 24 | fade.color & 0xFFFFFF);
            }
        }
    }

    /** Mod bus: registers the bars and fade layers. */
    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
    public static final class Registration {

        private Registration() {}

        @SubscribeEvent
        public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
            event.registerBelowAll(BARS, ViewScreen::renderBars);
            event.registerAboveAll(LAYER, ViewScreen::render);
        }
    }
}
