package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarRow;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarsComponent;
import com.lowdragmc.entitystudio.runtime.combat.HUDPlace;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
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
 * hearts are its — and hides the vanilla bars their rows stand for, and the GUI layers they name, while they are
 * drawn. Off under F1, with the HUDs' own key, and where vanilla draws no hearts (creative, spectator).
 *
 * <p>The columns over the hotbar are vanilla's: a left row goes where the hearts' next row would, by the count vanilla
 * keeps of that side ({@link Gui#leftHeight}), and adds to it, so the armour and air vanilla still draws stand above —
 * and a mod's bars after ours.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class HUDBars {

    /** The rows across the hotbar, beside it and around the crosshair: under both columns. */
    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_bars");

    public static final ResourceLocation LEFT_LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_bars_left");
    public static final ResourceLocation RIGHT_LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_bars_right");

    /**
     * Where a row across starts: vanilla writes the experience level in the middle, outlined, 27 to 36 up from the
     * bottom — over the columns' first row, which leave the middle free, but not over a row across.
     */
    private static final int ABOVE_XP_LEVEL = 46;

    record Shown(HUDBarRow row, BarTrack track) {}

    private static final List<HUDBarsComponent> WORN = new ArrayList<>();
    private static final Set<ResourceLocation> HIDDEN = new HashSet<>();
    private static final Map<HUDPlace, List<Shown>> SHOWN = new EnumMap<>(HUDPlace.class);
    /** The camera entity's bars by id; another camera entity starts afresh. */
    private static final Map<String, BarTrack> TRACKS = new HashMap<>();

    private static final Set<String> UPDATED = new HashSet<>();
    private static final float[] READ = new float[3];

    @Nullable
    private static Entity tracked;

    static {
        for (HUDPlace place : HUDPlace.values()) {
            SHOWN.put(place, new ArrayList<>());
        }
    }

    private HUDBars() {}

    /** On the mod bus: a column after vanilla's own first row of that side, the rest before both. */
    public static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.PLAYER_HEALTH, LAYER, HUDBars::renderOthers);
        event.registerAbove(VanillaGuiLayers.PLAYER_HEALTH, LEFT_LAYER, HUDBars::renderLeft);
        event.registerAbove(VanillaGuiLayers.FOOD_LEVEL, RIGHT_LAYER, HUDBars::renderRight);
    }

    /** Before vanilla's first layer: what to draw this frame, and so what is hidden for the whole of it. */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        WORN.clear();
        HIDDEN.clear();
        UPDATED.clear();
        SHOWN.values().forEach(List::clear);
        Minecraft minecraft = Minecraft.getInstance();
        Entity camera = minecraft.getCameraEntity();
        // a mod's layer is drawn under F1 and in creative too: vanilla only switches its own off
        ESEntityRuntime runtime = camera == null
                        || minecraft.level == null
                        || minecraft.options.hideGui
                        || HUDs.hidden()
                        || minecraft.gameMode == null
                        || !minecraft.gameMode.canHurtPlayer()
                ? null
                : ESEntityRuntime.of(camera);
        if (runtime != null) {
            runtime.findAll(HUDBarsComponent.class, WORN);
        }
        if (WORN.isEmpty()) {
            if (camera != tracked) {
                // let go of the body before, perhaps of a level since left
                TRACKS.clear();
                tracked = null;
            }
            return;
        }
        if (camera != tracked) {
            TRACKS.clear();
            tracked = camera;
        }
        AbilitySystemComponent system = AbilitySystems.of(camera);
        double now = Util.getMillis() / 1000.0;
        for (HUDBarsComponent component : WORN) {
            for (String id : component.hiddenGuiLayers()) {
                ResourceLocation layer = HUDComponent.guiLayer(id);
                if (layer != null) {
                    HIDDEN.add(layer);
                }
            }
            for (HUDBarRow row : component.rows()) {
                BarTrack track = read(row.bar(), camera, system, now);
                if (track == null) {
                    continue;
                }
                // the vanilla bar goes as long as the body has the value, shown or not: else it would blink in
                if (track.bar().replaces() != null) {
                    HIDDEN.add(track.bar().replaces());
                }
                if (!row.hidesWhenFull() || !track.full()) {
                    SHOWN.get(row.place()).add(new Shown(row, track));
                }
            }
        }
    }

    /** The camera entity's bar {@code id} brought up to date — once a frame however many rows show it — or null. */
    @Nullable
    private static BarTrack read(String id, Entity camera, @Nullable AbilitySystemComponent system, double now) {
        BarTrack track = TRACKS.get(id);
        if (UPDATED.contains(id)) {
            return track;
        }
        StatBar bar = StatBars.get(id);
        READ[2] = 0f;
        if (bar == null || !bar.reader().read(camera, system, READ)) {
            TRACKS.remove(id);
            return null;
        }
        if (track == null) {
            track = new BarTrack(bar);
            TRACKS.put(id, track);
        }
        track.update(READ[0], READ[1], READ[2], now);
        UPDATED.add(id);
        return track;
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
        UPDATED.clear();
        SHOWN.values().forEach(List::clear);
        TRACKS.clear();
        tracked = null;
    }

    private static void renderOthers(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        Gui gui = minecraft.gui;
        int across = Math.max(ABOVE_XP_LEVEL, Math.max(gui.leftHeight, gui.rightHeight));
        across = paint(graphics, HUDPlace.WIDE, across);
        if (!SHOWN.get(HUDPlace.WIDE).isEmpty()) {
            gui.leftHeight = across;
            gui.rightHeight = across;
        }
        paint(graphics, HUDPlace.HOTBAR_LEFT, 0);
        paint(graphics, HUDPlace.HOTBAR_RIGHT, 0);
        paint(graphics, HUDPlace.CROSSHAIR_LEFT, 0);
        paint(graphics, HUDPlace.CROSSHAIR_RIGHT, 0);
    }

    private static void renderLeft(GuiGraphics graphics, DeltaTracker delta) {
        Gui gui = Minecraft.getInstance().gui;
        gui.leftHeight = paint(graphics, HUDPlace.LEFT, gui.leftHeight);
    }

    private static void renderRight(GuiGraphics graphics, DeltaTracker delta) {
        Gui gui = Minecraft.getInstance().gui;
        gui.rightHeight = paint(graphics, HUDPlace.RIGHT, gui.rightHeight);
    }

    /** Draws the rows of {@code place} from {@code offset} on; returns how far they reach. */
    private static int paint(GuiGraphics graphics, HUDPlace place, int offset) {
        List<Shown> rows = SHOWN.get(place);
        if (rows.isEmpty()) {
            return offset;
        }
        Minecraft minecraft = Minecraft.getInstance();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        int[] reach = {offset};
        // a row is many fills, an orb one a line: drawn together rather than one by one
        graphics.drawManaged(() -> {
            for (Shown shown : rows) {
                reach[0] += BarPainters.hud(shown.row().look(), place)
                        .paint(
                                graphics,
                                minecraft.font,
                                shown.track(),
                                shown.row(),
                                new BarPainters.Spot(place, width, height, reach[0]));
            }
        });
        return reach[0];
    }

    /** For tests: the rows drawn this frame in {@code place}. */
    public static int shownCount(HUDPlace place) {
        return SHOWN.get(place).size();
    }

    /** For tests: whether the GUI layer {@code layer} is hidden this frame. */
    public static boolean hides(ResourceLocation layer) {
        return HIDDEN.contains(layer);
    }
}
