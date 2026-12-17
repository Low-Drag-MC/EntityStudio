package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarsComponent;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

/**
 * Draws the {@link HUDBarsComponent}s on the camera entity — the body this screen looks through, as vanilla's own
 * hearts are its — and hides the GUI layers they name while they are drawn. Off under F1 and with the HUDs' own key, as
 * the HUDs.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class HUDBars {

    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_bars");

    private static final List<HUDBarsComponent> WORN = new ArrayList<>();
    private static final Set<ResourceLocation> HIDDEN = new HashSet<>();
    /** The camera entity's bars by id; another camera entity starts afresh. */
    private static final Map<String, BarTrack> TRACKS = new HashMap<>();

    private static final List<BarTrack> SHOWN = new ArrayList<>();
    private static final float[] READ = new float[2];

    @Nullable
    private static Entity tracked;

    private HUDBars() {}

    /** On the mod bus: among vanilla's bars, under the boss bars. */
    public static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.BOSS_OVERLAY, LAYER, HUDBars::render);
    }

    /** Before vanilla's first layer, so what the bars hide is hidden for the whole frame. */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        WORN.clear();
        HIDDEN.clear();
        Minecraft minecraft = Minecraft.getInstance();
        Entity camera = minecraft.getCameraEntity();
        // a mod's layer is drawn under F1 too: only vanilla's own are switched off by it
        ESEntityRuntime runtime =
                camera == null || minecraft.level == null || minecraft.options.hideGui || HUDs.hidden()
                        ? null
                        : ESEntityRuntime.of(camera);
        if (runtime != null) {
            runtime.findAll(HUDBarsComponent.class, WORN);
        }
        if (WORN.isEmpty() && camera != tracked) {
            // let go of the body before, perhaps of a level since left
            TRACKS.clear();
            tracked = null;
        }
        for (HUDBarsComponent component : WORN) {
            for (String id : component.hiddenGuiLayers()) {
                ResourceLocation layer = HUDComponent.guiLayer(id);
                if (layer != null) {
                    HIDDEN.add(layer);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (HIDDEN.contains(event.getName())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        WORN.clear();
        HIDDEN.clear();
        TRACKS.clear();
        tracked = null;
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity camera = minecraft.getCameraEntity();
        if (WORN.isEmpty() || camera == null) {
            return;
        }
        if (camera != tracked) {
            TRACKS.clear();
            tracked = camera;
        }
        AbilitySystemComponent system = AbilitySystems.of(camera);
        double now = Util.getMillis() / 1000.0;
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        for (HUDBarsComponent component : WORN) {
            SHOWN.clear();
            for (String id : component.bars()) {
                StatBar bar = StatBars.get(id);
                if (bar == null || !bar.reader().read(camera, system, READ)) {
                    continue;
                }
                BarTrack track = TRACKS.get(id);
                if (track == null) {
                    track = new BarTrack(bar);
                    TRACKS.put(id, track);
                }
                if (!SHOWN.contains(track)) {
                    track.update(READ[0], READ[1], now);
                    SHOWN.add(track);
                }
            }
            if (!SHOWN.isEmpty()) {
                BarPainters.hud(component.style())
                        .paint(graphics, minecraft.font, SHOWN, width, height, component.numbers());
            }
        }
    }
}
