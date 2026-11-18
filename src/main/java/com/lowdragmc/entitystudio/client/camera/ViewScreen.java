package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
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
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/**
 * What a view puts on the screen besides the level: the black bars of a picture held to a film's shape
 * ({@code CameraComponent.constrainAspectRatio}), a fade to a colour, and the HUD taken away for a cutscene.
 *
 * <p>The bars are laid over a level drawn across the whole window; the field of view is widened to match
 * ({@code CameraView.windowFov}), so what shows between them is what the film frames. Whoever places the camera says
 * how much of the window the picture keeps, every frame ({@link #picture}); fades and the hidden HUD are held by
 * whoever asked, and let go of by them.
 *
 * <p>Drawn as one layer above every other, the HUD's included: a fade to black covers the hotbar too.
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

    /** The window's shape, width over height. */
    public static float windowAspect() {
        var window = Minecraft.getInstance().getWindow();
        return window.getHeight() <= 0 ? 0f : (float) window.getWidth() / window.getHeight();
    }

    /**
     * Covers the screen with {@code color} by {@code amount} (0 not at all, 1 wholly), for {@code by}, until it says
     * otherwise or {@linkplain #release lets go}.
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

    /** Takes the HUD away for as long as {@code by} holds it away. */
    public static void hideHud(Object by, boolean hidden) {
        if (hidden) {
            HUD_HIDDEN.put(by, Boolean.TRUE);
        } else {
            HUD_HIDDEN.remove(by);
        }
    }

    /** Everything {@code by} put on the screen comes off. */
    public static void release(Object by) {
        FADES.remove(by);
        HUD_HIDDEN.remove(by);
    }

    public static boolean isHudHidden() {
        return !HUD_HIDDEN.isEmpty();
    }

    /** How much the screen is covered now, 0..1: the most any fade asks for. */
    public static float fadeAmount() {
        float most = 0f;
        for (Fade fade : FADES.values()) {
            most = Math.max(most, fade.amount);
        }
        return most;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        FADES.clear();
        HUD_HIDDEN.clear();
        picture(1f, 1f);
    }

    /** With the HUD hidden every layer but ours goes, another mod's too: a cutscene shows the picture and nothing else. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (isHudHidden() && !event.getName().equals(LAYER) && !event.getName().equals(BARS)) {
            event.setCanceled(true);
        }
    }

    /** The bars: part of the picture, so under the HUD — a hotbar kept through a shot is drawn over them. */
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

    /** The fades: over everything, the HUD too. */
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

    /** The mod bus's half: the layer itself. */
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
