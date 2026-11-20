package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDLayer;
import com.lowdragmc.entitystudio.runtime.prefab.HUDWidgets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.client.GameFrameCapture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11C;

/**
 * The live half of {@link HUDComponent}: one {@link ModularUI} per component, drawn in two GUI layers of our own (under
 * and over vanilla's HUD) and ticked on the client tick while the body the camera is on wears it.
 *
 * <p>Vanilla's hidden GUI does not reach a layer a mod registers, so it is checked here.
 */
@OnlyIn(Dist.CLIENT)
public final class HUDs {

    public static final ResourceLocation ABOVE_LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud");

    public static final ResourceLocation BELOW_LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_below");

    /**
     * Shows or hides every HUD. On F1, its default, it is vanilla's F1 and keeps no switch of its own: vanilla flips its
     * hidden GUI without clicking key mappings when F3 + Esc paused the game, and two switches would fall out of step.
     * Bound to another key, it hides the HUDs alone; a hidden GUI still hides them.
     */
    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.es.toggle_huds",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F1,
            "key.categories.es");

    private static boolean hidden;

    /** Vanilla's layers in the order it draws them: what Hidden GUI Layers offers before a world has drawn any. */
    private static final List<ResourceLocation> VANILLA_LAYERS = List.of(
            VanillaGuiLayers.CAMERA_OVERLAYS,
            VanillaGuiLayers.CROSSHAIR,
            VanillaGuiLayers.HOTBAR,
            VanillaGuiLayers.JUMP_METER,
            VanillaGuiLayers.EXPERIENCE_BAR,
            VanillaGuiLayers.PLAYER_HEALTH,
            VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.FOOD_LEVEL,
            VanillaGuiLayers.VEHICLE_HEALTH,
            VanillaGuiLayers.AIR_LEVEL,
            VanillaGuiLayers.SELECTED_ITEM_NAME,
            VanillaGuiLayers.SPECTATOR_TOOLTIP,
            VanillaGuiLayers.EXPERIENCE_LEVEL,
            VanillaGuiLayers.EFFECTS,
            VanillaGuiLayers.BOSS_OVERLAY,
            VanillaGuiLayers.SLEEP_OVERLAY,
            VanillaGuiLayers.DEMO_OVERLAY,
            VanillaGuiLayers.DEBUG_OVERLAY,
            VanillaGuiLayers.SCOREBOARD_SIDEBAR,
            VanillaGuiLayers.OVERLAY_MESSAGE,
            VanillaGuiLayers.TITLE,
            VanillaGuiLayers.CHAT,
            VanillaGuiLayers.TAB_LIST,
            VanillaGuiLayers.SUBTITLE_OVERLAY,
            VanillaGuiLayers.SAVING_INDICATOR);

    /** Identity, not equality — {@code WorldUIs.LIVE}'s reason. */
    private static final Map<HUDComponent, Live> LIVE = new IdentityHashMap<>();

    /** Z Order; a stable sort keeps equal ones in the order the body wears them. */
    private static final Comparator<Live> DRAW_ORDER = Comparator.comparingInt(live -> live.component.zOrder());

    private static final List<Live> ABOVE = new ArrayList<>();
    private static final List<Live> BELOW = new ArrayList<>();
    private static final Set<ResourceLocation> HIDDEN = new HashSet<>();
    private static final List<HUDComponent> WORN = new ArrayList<>();

    private static final LinkedHashSet<ResourceLocation> SEEN_LAYERS = new LinkedHashSet<>(VANILLA_LAYERS);

    /** {@link #SEEN_LAYERS} for the Inspector's search thread. */
    private static volatile List<ResourceLocation> seenLayersSnapshot = List.copyOf(SEEN_LAYERS);

    private static int frame;

    /**
     * Every method asks {@link #drawsHere} first: the install is process-wide, and a script on the integrated server's
     * copy of a tree must not build client state from the server thread.
     */
    public static final HUDWidgets.Access ACCESS = new HUDWidgets.Access() {
        @Nullable
        @Override
        public ModularUI userWidget(HUDComponent component) {
            if (!drawsHere(component) || !component.isActive() || !mayShowHere(component)) {
                return null;
            }
            return LIVE.computeIfAbsent(component, Live::new).userWidget();
        }

        @Override
        public boolean setWidget(HUDComponent component, @Nullable UI widget) {
            if (!drawsHere(component) || !component.isActive() || !mayShowHere(component)) {
                return false;
            }
            LIVE.computeIfAbsent(component, Live::new).ui.assign(widget);
            return true;
        }

        @Override
        public boolean isWidgetVisible(HUDComponent component) {
            Live live = drawsHere(component) ? LIVE.get(component) : null;
            return live != null && live.drawnFrame == frame;
        }

        @Override
        public List<ResourceLocation> guiLayers() {
            return seenLayersSnapshot;
        }
    };

    private HUDs() {}

    /** A tree in a client level, asked on the render thread. Not an editor's document: nobody looks through one. */
    private static boolean drawsHere(HUDComponent component) {
        if (!RenderSystem.isOnRenderThread() || component.owner() == null) {
            return false;
        }
        PrefabInstance tree = component.owner().tree();
        return tree != null && tree.level() != null && tree.level().isClientSide();
    }

    /**
     * Whether this machine shows it, or may: worn by its player or by the body the camera is on, or built here already
     * (looked through once, it keeps its state). Every other player's HUD reaches this client with their body and runs
     * their scripts here too; built for each that asked, a crowded server would build and lay out one per player.
     */
    private static boolean mayShowHere(HUDComponent component) {
        if (LIVE.containsKey(component)) {
            return true;
        }
        Entity host = component.owner().tree().host();
        Minecraft minecraft = Minecraft.getInstance();
        return host != null && (host == minecraft.player || host == minecraft.getCameraEntity());
    }

    private static LayeredDraw.Layer layer(HUDLayer layer) {
        if (layer == HUDLayer.BELOW_VANILLA) {
            return (graphics, deltaTracker) -> render(graphics, deltaTracker, BELOW);
        }
        return (graphics, deltaTracker) -> {
            // the UI editor's HUD preview draws this copy behind the HUD being edited: taken before ours, or a HUD worn
            // while it is edited shows twice, as saved and as being changed (doc 68 §4.2)
            if (GameFrameCapture.isWanted()) {
                graphics.flush();
                GameFrameCapture.capture();
            }
            render(graphics, deltaTracker, ABOVE);
        };
    }

    /** Before vanilla's first layer, so the layers the HUDs hide are hidden for the whole frame. */
    static void beginFrame() {
        frame++;
        ABOVE.clear();
        BELOW.clear();
        HIDDEN.clear();
        WORN.clear();
        releaseStopped();
        Minecraft minecraft = Minecraft.getInstance();
        Entity camera = minecraft.getCameraEntity();
        ESEntityRuntime runtime = camera == null || minecraft.level == null ? null : ESEntityRuntime.of(camera);
        if (runtime == null) {
            return;
        }
        runtime.findAll(HUDComponent.class, WORN);
        if (WORN.isEmpty()) {
            return;
        }
        ViewPerspective perspective = ESCameraDriver.perspective();
        boolean off = minecraft.options.hideGui || hidden;
        boolean underScreen = minecraft.screen != null;
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        for (HUDComponent component : WORN) {
            if (!drawsHere(component)) {
                continue;
            }
            Live live = LIVE.computeIfAbsent(component, Live::new);
            live.wornFrame = frame;
            if (off
                    || (underScreen && !component.showUnderScreens())
                    || !component.perspective().matches(perspective)
                    || !live.prepare(width, height)) {
                continue;
            }
            (component.layer() == HUDLayer.BELOW_VANILLA ? BELOW : ABOVE).add(live);
            for (String id : component.hiddenGuiLayers()) {
                ResourceLocation layer = HUDComponent.guiLayer(id);
                if (layer != null) {
                    HIDDEN.add(layer);
                }
            }
        }
        WORN.clear();
        ABOVE.sort(DRAW_ORDER);
        BELOW.sort(DRAW_ORDER);
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker, List<Live> lives) {
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        for (Live live : lives) {
            live.draw(graphics, partialTick);
        }
    }

    /** Notes a layer for Hidden GUI Layers. Ours are never offered nor hidden: a HUD would hide itself. */
    static boolean hides(ResourceLocation layer) {
        if (layer.equals(ABOVE_LAYER) || layer.equals(BELOW_LAYER)) {
            return false;
        }
        if (SEEN_LAYERS.add(layer)) {
            seenLayersSnapshot = List.copyOf(SEEN_LAYERS);
        }
        return HIDDEN.contains(layer);
    }

    /**
     * Ticks every HUD worn on the last frame, shown or not. Over a copy: a tick is author code, which may ask another
     * component for its interface and add it to the table.
     */
    public static void tick() {
        for (Live live : copyOfLive()) {
            if (!live.gone() && live.wornFrame == frame) {
                live.ui.tick();
            }
        }
    }

    /** Over a copy and out of the table first: an element's removal is author code too. */
    private static void releaseStopped() {
        for (Live live : copyOfLive()) {
            if (live.gone()) {
                LIVE.remove(live.component);
                live.ui.release();
            }
        }
    }

    /** Called for every frame with no level. */
    public static void releaseAll() {
        List<Live> all = copyOfLive();
        LIVE.clear();
        ABOVE.clear();
        BELOW.clear();
        HIDDEN.clear();
        for (Live live : all) {
            live.ui.release();
        }
    }

    private static List<Live> copyOfLive() {
        return LIVE.isEmpty() ? List.of() : new ArrayList<>(LIVE.values());
    }

    /** For tests. */
    public static int liveCount() {
        return LIVE.size();
    }

    /** The interface built here for {@code component}, or null; builds none: a debugger looks at what there is. */
    @Nullable
    public static ModularUI liveInterface(HUDComponent component) {
        Live live = LIVE.get(component);
        return live == null ? null : live.ui.modularUI();
    }

    /** Whether {@link #TOGGLE_KEY}, bound to a key of its own, has the HUDs off. */
    public static boolean hidden() {
        return hidden;
    }

    static final class Live {

        private final HUDComponent component;
        final ComponentUI ui;

        private int wornFrame = Integer.MIN_VALUE / 2;
        private int drawnFrame = Integer.MIN_VALUE / 2;
        private int laidOutWidth = -1;
        private int laidOutHeight = -1;

        Live(HUDComponent component) {
            this.component = component;
            this.ui = new ComponentUI(component, component::template, "hud", HUDs::asScreen, () -> {});
        }

        private boolean gone() {
            return component.owner() == null || !component.isActive();
        }

        @Nullable
        private ModularUI userWidget() {
            Minecraft minecraft = Minecraft.getInstance();
            return prepare(
                            minecraft.getWindow().getGuiScaledWidth(),
                            minecraft.getWindow().getGuiScaledHeight())
                    ? ui.modularUI()
                    : null;
        }

        /**
         * Built if new or its source changed; laid out again when the screen size or gui scale changed, keeping what a
         * script put in it. The size is noted only once the layout went through, so one that threw is tried again.
         */
        private boolean prepare(int width, int height) {
            try {
                ModularUI modularUI = ui.current();
                if (modularUI == null) {
                    return false;
                }
                if (ui.takeFresh()) {
                    laidOutWidth = -1;
                }
                if (laidOutWidth != width || laidOutHeight != height) {
                    modularUI.init(width, height);
                    laidOutWidth = width;
                    laidOutHeight = height;
                }
                return true;
            } catch (Throwable throwable) {
                ui.failDraw("build", throwable);
                return false;
            }
        }

        /**
         * Through a {@code GuiGraphics} of its own, so one that throws halfway leaves its pose and scissor pushes off the
         * stacks the later layers (the chat, the debug screen) use; what it batched goes down in its place either way,
         * not over what is drawn after it. The depth buffer is cleared after each HUD, or an element lifted by its
         * z-index pokes through the HUDs and layers drawn after it.
         */
        private void draw(GuiGraphics graphics, float partialTick) {
            ModularUI modularUI = ui.modularUI();
            if (modularUI == null) {
                return;
            }
            // what the layers before this one batched goes down first, whatever its depth
            graphics.flush();
            GuiGraphics own = new GuiGraphics(Minecraft.getInstance(), graphics.bufferSource());
            own.pose().last().pose().set(graphics.pose().last().pose());
            try (var ignored = ModularUI.scopedActive(modularUI)) {
                // a HUD takes no input
                modularUI.getWidget().render(own, ComponentUI.NO_POINTER, ComponentUI.NO_POINTER, partialTick);
                own.flush();
                ui.drawSucceeded();
                drawnFrame = frame;
            } catch (Throwable throwable) {
                RenderSystem.disableScissor();
                try {
                    own.flush();
                } catch (Throwable ignored) {
                    // the draw already failed and is counted; what it left batched is lost
                }
                ui.failDraw("draw", throwable);
            }
            RenderSystem.clear(GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
    }

    /**
     * The root over the whole screen whatever the template or a stylesheet says: inline, min and max too, which would
     * otherwise clamp it. A {@code DynamicSizeProvider} is dropped rather than overridden: every {@code ModularUI.init}
     * applies it again.
     */
    static UI asScreen(UI ui) {
        UI screen = ui.dynamicSize == null ? ui : UI.of(ui.rootElement, ui.stylesheets, null);
        screen.rootElement.layout(layout -> {
            layout.positionType(TaffyPosition.RELATIVE);
            layout.marginAll(0);
            layout.widthPercent(100);
            layout.heightPercent(100);
            layout.minWidthPercent(100);
            layout.minHeightPercent(100);
            layout.maxWidthPercent(100);
            layout.maxHeightPercent(100);
        });
        return screen;
    }

    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
    public static final class Events {

        private Events() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            // unbound, nothing could switch them back on
            boolean own = !TOGGLE_KEY.isDefault() && !TOGGLE_KEY.isUnbound();
            while (TOGGLE_KEY.consumeClick()) {
                if (own) {
                    hidden = !hidden;
                }
            }
            if (!own) {
                hidden = false;
            }
        }

        @SubscribeEvent
        public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
            beginFrame();
        }

        /** Also when another mod cancelled the layer, so Hidden GUI Layers sees every layer. */
        @SubscribeEvent(receiveCanceled = true)
        public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
            if (hides(event.getName())) {
                event.setCanceled(true);
            }
        }
    }

    /** On the mod bus. */
    public static void registerLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, BELOW_LAYER, layer(HUDLayer.BELOW_VANILLA));
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY, ABOVE_LAYER, layer(HUDLayer.ABOVE_VANILLA));
    }

    /** On the mod bus. */
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }
}
