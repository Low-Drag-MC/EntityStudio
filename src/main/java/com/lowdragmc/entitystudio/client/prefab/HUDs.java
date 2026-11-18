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
 * The live half of {@link HUDComponent}: one {@link ModularUI} per component instance, drawn straight onto the screen
 * in two GUI layers of our own — one under vanilla's HUD, one over it — and ticked once a client tick while its body
 * is the one looked through.
 *
 * <p>Each frame starts by asking which body the camera is on and what HUDs it wears ({@link #beginFrame}, before
 * vanilla's first layer), so the layers vanilla draws before ours already know what to leave out. A HUD is on the
 * screen when it runs, is worn by that body, shows in the current perspective, is drawn under a screen if one is open,
 * and has an interface to show. A hidden GUI takes them all off, as it does vanilla's HUD — vanilla's own switch does
 * not reach a layer a mod registers, so this asks it — and so does {@link #TOGGLE_KEY} bound to a key of its own.
 *
 * <p>The interface lives as a World UI's does ({@link ComponentUI}: built when first shown or asked for, kept until its
 * component stops, built again only when what it names changes) and needs none of a World UI's picture: drawn where it
 * is shown, every frame, at the screen's size.
 */
@OnlyIn(Dist.CLIENT)
public final class HUDs {

    /** The GUI layer over vanilla's HUD, after its boss bars and before the sleep fade. */
    public static final ResourceLocation ABOVE_LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud");

    /** The GUI layer under vanilla's HUD, after the camera overlays and before the crosshair. */
    public static final ResourceLocation BELOW_LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_below");

    /**
     * Shows or hides every HUD, in Controls as any key is. On F1, its default, it is vanilla's F1: the HUDs go with the
     * GUI F1 hides, and with it hidden any other way. Bound to a key of its own, it takes the HUDs alone off and puts
     * them back; a hidden GUI still hides them. In game only, as vanilla's F1.
     */
    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.es.toggle_huds",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F1,
            "key.categories.es");

    /** {@link #TOGGLE_KEY}, bound to a key of its own, took every HUD off the screen. They keep running. */
    private static boolean hidden;

    /**
     * Vanilla's layers in the order it draws them ({@code Gui}'s constructor) — what Hidden GUI Layers offers before
     * a world has drawn any, and first after one has.
     */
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

    /** Drawing order within a layer: Z Order, then the order the body wears them in (a stable sort keeps it). */
    private static final Comparator<Live> DRAW_ORDER = Comparator.comparingInt(live -> live.component.zOrder());

    /** The HUDs on the screen this frame, each layer's in drawing order. */
    private static final List<Live> ABOVE = new ArrayList<>();

    private static final List<Live> BELOW = new ArrayList<>();

    /** The layers the HUDs on the screen leave out this frame. */
    private static final Set<ResourceLocation> HIDDEN = new HashSet<>();

    /** Every layer drawn so far, vanilla's first, in the order first seen. Render thread only. */
    private static final LinkedHashSet<ResourceLocation> SEEN_LAYERS = new LinkedHashSet<>(VANILLA_LAYERS);

    /** {@link #SEEN_LAYERS} as last copied, for a search thread to read. */
    private static volatile List<ResourceLocation> seenLayersSnapshot = List.copyOf(SEEN_LAYERS);

    private static final List<HUDComponent> WORN = new ArrayList<>();

    private static int frame;

    /**
     * What {@link HUDComponent}'s calls and script nodes reach on this side — installed as {@link HUDWidgets}' answer at
     * client setup. Every method asks {@link #drawsHere} first: the install is process-wide, so a script on the
     * integrated server's copy of a tree reaches this too, and building an interface for it would be the server thread
     * writing the client's state.
     */
    public static final HUDWidgets.Access ACCESS = new HUDWidgets.Access() {
        @Nullable
        @Override
        public ModularUI userWidget(HUDComponent component) {
            if (!drawsHere(component) || !component.isActive()) {
                return null;
            }
            return LIVE.computeIfAbsent(component, Live::new).userWidget();
        }

        @Override
        public boolean setWidget(HUDComponent component, @Nullable UI widget) {
            if (!drawsHere(component) || !component.isActive()) {
                return false;
            }
            LIVE.computeIfAbsent(component, Live::new).ui.assign(widget);
            return true;
        }

        @Override
        public boolean isWidgetVisible(HUDComponent component) {
            Live live = drawsHere(component) ? LIVE.get(component) : null;
            return live != null && frame - live.drawnFrame <= 1;
        }

        @Override
        public List<ResourceLocation> guiLayers() {
            return seenLayersSnapshot;
        }
    };

    private HUDs() {}

    /**
     * Whether this component's interface is this side's to build: a tree in a client level, asked on the render thread
     * that owns every interface here. Not an editor's document or preview: nobody looks through one, so its HUD is
     * never on a screen.
     */
    private static boolean drawsHere(HUDComponent component) {
        if (!RenderSystem.isOnRenderThread() || component.owner() == null) {
            return false;
        }
        PrefabInstance tree = component.owner().tree();
        return tree != null && tree.level() != null && tree.level().isClientSide();
    }

    /** The GUI layer that draws the HUDs placed {@code layer}. */
    public static LayeredDraw.Layer layer(HUDLayer layer) {
        if (layer == HUDLayer.BELOW_VANILLA) {
            return (graphics, deltaTracker) -> render(graphics, deltaTracker, BELOW);
        }
        return (graphics, deltaTracker) -> {
            // The UI editor's HUD preview draws the game's frame behind the HUD being edited (doc 68 §4.2). Taken here,
            // before ours, or a HUD worn while it is edited shows twice: as saved in the picture, as being changed over
            // it. Vanilla's HUD is in the picture, and so are ours under it; what vanilla draws after this layer (chat,
            // titles, the scoreboard) is not — one pass over the GUI cannot leave out a layer vanilla draws over.
            if (GameFrameCapture.isWanted()) {
                graphics.flush();
                GameFrameCapture.capture();
            }
            render(graphics, deltaTracker, ABOVE);
        };
    }

    /**
     * Works out what is on the screen this frame and what it hides: the running HUDs worn by the body the camera is on,
     * in the current perspective, under an open screen only if drawn under one, with an interface to show — none while
     * the GUI is hidden or {@link #TOGGLE_KEY} has them off. Before vanilla's first layer, so the layers it hides are
     * hidden from the start of the frame.
     */
    static void beginFrame() {
        frame++;
        ABOVE.clear();
        BELOW.clear();
        HIDDEN.clear();
        releaseStopped();
        Minecraft minecraft = Minecraft.getInstance();
        Entity camera = minecraft.getCameraEntity();
        ESEntityRuntime runtime = camera == null || minecraft.level == null ? null : ESEntityRuntime.of(camera);
        if (runtime == null) {
            return;
        }
        WORN.clear();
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
        ABOVE.sort(DRAW_ORDER);
        BELOW.sort(DRAW_ORDER);
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker, List<Live> lives) {
        if (lives.isEmpty()) {
            return;
        }
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        for (Live live : lives) {
            live.draw(graphics, partialTick);
        }
    }

    /**
     * Whether a GUI layer is to be left out this frame, noting it among the layers Hidden GUI Layers offers if it
     * is new. Ours are not offered: a HUD hiding the layer it is drawn in would hide itself.
     */
    static boolean hides(ResourceLocation layer) {
        if (!layer.equals(ABOVE_LAYER) && !layer.equals(BELOW_LAYER) && SEEN_LAYERS.add(layer)) {
            seenLayersSnapshot = List.copyOf(SEEN_LAYERS);
        }
        return HIDDEN.contains(layer);
    }

    /**
     * Advances the interface of every HUD worn by the body looked through, once — called once per client tick. Worn is
     * enough: a perspective it is hidden in, an open screen, a hidden GUI or {@link #TOGGLE_KEY} stops its drawing, not
     * its running.
     *
     * <p>Over a copy of the table: a tick is author code, and author code may ask another component for its interface,
     * which adds that one to the table mid-walk.
     */
    public static void tick() {
        for (Live live : copyOfLive()) {
            if (!live.gone() && frame - live.wornFrame <= 1) {
                live.ui.tick();
            }
        }
    }

    /**
     * Lets go of what belongs to a component that stopped — every way a component ends pushes that synchronously. Over
     * a copy, and out of the table before letting go: an element's removal is author code too.
     */
    private static void releaseStopped() {
        for (Live live : copyOfLive()) {
            if (live.gone()) {
                LIVE.remove(live.component);
                live.ui.release();
            }
        }
    }

    /** Drops everything — called for every frame there is no level, which is leaving the world. */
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

    /** How many interfaces are alive. For tests. */
    public static int liveCount() {
        return LIVE.size();
    }

    /** Whether {@link #TOGGLE_KEY}, bound to a key of its own, has taken every HUD off the screen. */
    public static boolean hidden() {
        return hidden;
    }

    /** One component's interface and when it was last worn and drawn. */
    static final class Live {

        private final HUDComponent component;
        final ComponentUI ui;

        /** The last frame the body looked through wore this — see {@link #tick()}. */
        private int wornFrame = Integer.MIN_VALUE / 2;
        /** The last frame this was drawn — {@link HUDComponent#isWidgetVisible()}. */
        private int drawnFrame = Integer.MIN_VALUE / 2;

        Live(HUDComponent component) {
            this.component = component;
            // nothing of its own to let go of with the interface: it is drawn straight onto the screen
            this.ui = new ComponentUI(component, component::template, "hud", HUDs::asScreen, () -> {});
        }

        private boolean gone() {
            return component.owner() == null || !component.isActive();
        }

        /** {@link HUDComponent#userWidget()}: the interface, built now if it has not been, laid out at the screen. */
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
         * Brings the interface up to what the component names, laid out at the screen's size: built if it is new or
         * its source changed, laid out again when the screen changed size or gui scale (the same interface, so what a
         * script put in it stays).
         *
         * @return whether there is an interface to draw
         */
        private boolean prepare(int width, int height) {
            try {
                ModularUI modularUI = ui.current();
                if (modularUI == null) {
                    return false;
                }
                if (ui.takeFresh() || modularUI.getScreenWidth() != width || modularUI.getScreenHeight() != height) {
                    modularUI.init(width, height);
                }
                return true;
            } catch (Throwable throwable) {
                ui.failDraw("build", throwable);
                return false;
            }
        }

        /**
         * Draws the interface over what the screen holds.
         *
         * <p>Through a {@code GuiGraphics} of its own over the same buffers, at the layer's place in vanilla's stack:
         * an interface that throws halfway leaves whatever it pushed on its own pose and scissor stacks, not on the
         * ones every later layer (the chat, the debug screen) is drawn through. The scissor is also GL state, the
         * window's, so a failed draw switches it off.
         *
         * <p>Each HUD gets a clean depth buffer, and leaves one: an element lifted by its own z-index would otherwise
         * poke through the HUD drawn over it, or through the chat drawn after this layer.
         */
        private void draw(GuiGraphics graphics, float partialTick) {
            ModularUI modularUI = ui.modularUI();
            if (modularUI == null) {
                return;
            }
            // what the layers before this one batched goes down first: painter's order, whatever their depths
            graphics.flush();
            GuiGraphics own = new GuiGraphics(Minecraft.getInstance(), graphics.bufferSource());
            own.pose().last().pose().set(graphics.pose().last().pose());
            try (var ignored = ModularUI.scopedActive(modularUI)) {
                // no pointer: a HUD takes no input, and Integer.MAX_VALUE is how ModularHudLayer says "nowhere near"
                modularUI.getWidget().render(own, Integer.MAX_VALUE, Integer.MAX_VALUE, partialTick);
                own.flush();
                ui.drawSucceeded();
                drawnFrame = frame;
            } catch (Throwable throwable) {
                RenderSystem.disableScissor();
                ui.failDraw("draw", throwable);
            }
            RenderSystem.clear(GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
    }

    /**
     * What a HUD makes of an interface before it goes live: the root stretched over the whole screen whatever the
     * template says — in the flow rather than placed by its own position or margins, and with no size of its own that
     * every layout would put back. A HUD is the screen, as Unreal's {@code AddToViewport} fills the viewport and a Unity
     * canvas drives its root's rect; what is on the screen is placed inside the root.
     */
    static UI asScreen(UI ui) {
        // a DynamicSizeProvider is re-applied by every ModularUI.init, so it is left behind rather than overridden
        UI screen = ui.dynamicSize == null ? ui : UI.of(ui.rootElement, ui.stylesheets, null);
        screen.rootElement.layout(layout -> {
            layout.positionType(TaffyPosition.RELATIVE);
            layout.marginAll(0);
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        return screen;
    }

    /** The two GUI layers, the frame's start, vanilla's layers asking whether they are hidden, and the toggle key. */
    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
    public static final class Events {

        private Events() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            // on F1 a press is vanilla's F1, which hides the GUI and the HUDs with it: a switch of its own as well
            // would
            // fall out of step with vanilla's the first time one flips without the other (F3 + Esc pauses, then F1)
            boolean own = !TOGGLE_KEY.isDefault();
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

        /** Sees a layer even when something else cancelled it, so the list of layers to hide is complete. */
        @SubscribeEvent(receiveCanceled = true)
        public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
            if (hides(event.getName())) {
                event.setCanceled(true);
            }
        }
    }

    /** Registers the two GUI layers — on the mod bus, where layers are registered. */
    public static void registerLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, BELOW_LAYER, layer(HUDLayer.BELOW_VANILLA));
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY, ABOVE_LAYER, layer(HUDLayer.ABOVE_VANILLA));
    }

    /** Registers {@link #TOGGLE_KEY}, which puts it in Controls — on the mod bus too. */
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }
}
