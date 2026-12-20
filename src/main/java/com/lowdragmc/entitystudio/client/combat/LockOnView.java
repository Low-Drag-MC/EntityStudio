package com.lowdragmc.entitystudio.client.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.combat.LockOnComponent;
import com.lowdragmc.entitystudio.runtime.combat.LockOnPresets;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.Transform2D;
import com.lowdragmc.lowdraglib2.gui.ui.style.Stylesheet;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11C;

/**
 * The local player's target lock on this machine (doc 87 §17): its frame — the lock and switch actions, the mouse,
 * turning the view — and the marker on the body locked on, drawn on the screen where the lock's aim point lands. The
 * marker is the lock's UI ({@link LockOnComponent#marker}), centred on the point, the size it lays itself out at; like
 * a name tag it shows through walls, and under F1 it is hidden.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class LockOnView {

    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "lock_on");

    /** The built-in marker's picture, 7 by 7 GUI pixels. */
    public static final ResourceLocation DIAMOND =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "textures/gui/lock_on/diamond.png");

    private static final int DIAMOND_SIZE = 7;

    /** Where the interface is told the pointer is: nowhere it could reach ({@code ComponentUI.NO_POINTER}). */
    private static final int NO_POINTER = Integer.MAX_VALUE - 1;

    /** Vanilla's units to degrees ({@code Entity.turn}). */
    private static final float MOUSE_DEGREES = 0.15f;

    /** Frames between looks for a re-saved marker: a library lookup, not worth every frame (as the bars over heads). */
    private static final int SOURCE_CHECK_FRAMES = 60;

    /** The marker reference last looked up, what it named, and how many frames ago. */
    @Nullable
    private static String knownRef;

    @Nullable
    private static Object knownSource;

    private static int knownAge;

    /** A marker that failed to draw or tick: not built again until the reference names something else. */
    @Nullable
    private static Object broken;

    @Nullable
    private static LockOnComponent frameFailedFor;

    private static final Vector3f SCREEN = new Vector3f();

    @Nullable
    private static ModularUI modularUI;

    @Nullable
    private static UIElement root;

    /** The marker in the interface, and what it was built from; null for none built. */
    @Nullable
    private static UIElement marker;

    @Nullable
    private static Object builtFrom;

    /** The lock the marker was built for: a built-in marker is given it, so another lock builds afresh. */
    @Nullable
    private static LockOnComponent builtFor;

    private static int laidOutWidth = -1;
    private static int laidOutHeight = -1;

    /** Where the marker goes this frame, in GUI pixels; NaN for nowhere. */
    private static float markerX = Float.NaN;

    private static float markerY = Float.NaN;

    @Nullable
    private static Object markerSource;

    @Nullable
    private static LockOnComponent markerLock;

    private static boolean drawnLastFrame;
    private static float drawnX = Float.NaN;
    private static float drawnY = Float.NaN;

    private LockOnView() {}

    /** The built-in marker's interface; from the client's component setup. */
    public static void register() {
        UIProviders.register(LockOnPresets.MARKER, component -> diamond());
    }

    private static UI diamond() {
        UIElement diamond = new UIElement();
        diamond.layout(layout -> {
            layout.width(DIAMOND_SIZE);
            layout.height(DIAMOND_SIZE);
        });
        diamond.style(style -> style.backgroundTexture(SpriteTexture.of(DIAMOND)));
        return UI.of(diamond);
    }

    /** On the mod bus: under every other layer, as the bars over heads are. */
    public static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerBelowAll(LAYER, LockOnView::render);
    }

    /** The local player's lock, if they carry one. */
    @Nullable
    public static LockOnComponent of(@Nullable LocalPlayer player) {
        return player == null ? null : ESEntityRuntime.findCached(player, LockOnComponent.class);
    }

    /**
     * The lock's frame, from the client's frame pass after the frame's input handlers ({@code ESClientInput}), with
     * the mouse's sideways motion this frame.
     */
    public static void frame(@Nullable LocalPlayer player, float seconds, float mouseX) {
        LockOnComponent lock = of(player);
        if (lock == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        try {
            lock.frame(
                    seconds,
                    minecraft.screen == null ? mouseX * MOUSE_DEGREES : 0f,
                    !minecraft.options.getCameraType().isFirstPerson(),
                    !minecraft.isPaused());
        } catch (RuntimeException e) {
            // once per lock: a frame that throws throws every frame
            if (frameFailedFor != lock) {
                frameFailedFor = lock;
                EntityStudio.LOGGER.error("[lock on] the frame failed", e);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || IrisCompat.isShadowPass()
                || event.getCamera() != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        markerX = Float.NaN;
        Minecraft minecraft = Minecraft.getInstance();
        LockOnComponent lock = of(minecraft.player);
        Entity target = lock == null ? null : lock.getTarget();
        if (target == null || minecraft.options.hideGui) {
            return;
        }
        float partialTicks = event.getPartialTick()
                .getGameTimeDeltaPartialTick(!target.level().tickRateManager().isEntityFrozen(target));
        Vec3 point = lock.targetPoint(partialTicks);
        Vec3 eye = event.getCamera().getPosition();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        if (WorldBars.project(
                event.getModelViewMatrix(),
                event.getProjectionMatrix(),
                (float) (point.x - eye.x),
                (float) (point.y - eye.y),
                (float) (point.z - eye.z),
                width,
                height,
                SCREEN)) {
            markerX = SCREEN.x;
            markerY = SCREEN.y;
            markerSource = source(lock.marker().ref());
            markerLock = lock;
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        // the interface holds the player it was made for: a respawn or a portal makes a new one
        if (modularUI != null && modularUI.player != minecraft.player) {
            release();
        }
        if (modularUI != null) {
            try {
                modularUI.tick();
            } catch (Throwable throwable) {
                EntityStudio.LOGGER.error("[lock on] the marker failed to tick", throwable);
                broken = builtFrom;
                release();
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        release();
        knownRef = null;
        knownSource = null;
        broken = null;
        frameFailedFor = null;
    }

    /** For tests: whether the marker was drawn on the last frame, and where. */
    public static boolean markerDrawn() {
        return drawnLastFrame;
    }

    public static float markerX() {
        return drawnX;
    }

    public static float markerY() {
        return drawnY;
    }

    /**
     * A marker reference: a built-in interface, else a UI file; one nobody has, the built-in diamond. Null for an
     * empty reference, which draws none.
     */
    @Nullable
    private static Object source(String ref) {
        if (ref.isEmpty()) {
            return null;
        }
        boolean known = ref.equals(knownRef);
        if (known && ++knownAge < SOURCE_CHECK_FRAMES) {
            return knownSource;
        }
        Object found = UIProviders.get(ref);
        if (found == null) {
            found = known
                    ? ESAssets.client().getKnown(ESAssetKinds.UI, ref)
                    : ESAssets.client().get(ESAssetKinds.UI, ref);
        }
        if (found == null) {
            found = UIProviders.get(LockOnPresets.MARKER);
        }
        knownRef = ref;
        knownSource = found;
        knownAge = 0;
        return found;
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        drawnLastFrame = false;
        float atX = markerX;
        float atY = markerY;
        // a frame whose level was not drawn draws none, rather than last frame's where the body was
        markerX = Float.NaN;
        if (Float.isNaN(atX) || markerSource == null || markerSource == broken) {
            if (marker != null) {
                marker.setDisplay(false);
            }
            return;
        }
        ModularUI ui = modularUI(graphics.guiWidth(), graphics.guiHeight());
        if (builtFrom != markerSource || builtFor != markerLock) {
            build(markerSource, markerLock);
        }
        UIElement shown = marker;
        if (shown == null) {
            return;
        }
        shown.setDisplay(true);
        // on whole pixels of the screen, so a pixel picture stays sharp
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        float x = (float) (Math.round((atX - shown.getSizeWidth() / 2f) * scale) / scale);
        float y = (float) (Math.round((atY - shown.getSizeHeight() / 2f) * scale) / scale);
        shown.style(style -> style.transform2D(new Transform2D().translate(x, y)));
        graphics.flush();
        GuiGraphics own = new GuiGraphics(Minecraft.getInstance(), graphics.bufferSource());
        own.pose().last().pose().set(graphics.pose().last().pose());
        try (var ignored = ModularUI.scopedActive(ui)) {
            ui.getWidget().render(own, NO_POINTER, NO_POINTER, delta.getGameTimeDeltaPartialTick(false));
            own.flush();
            drawnLastFrame = true;
            drawnX = atX;
            drawnY = atY;
        } catch (Throwable throwable) {
            RenderSystem.disableScissor();
            try {
                own.flush();
            } catch (Throwable ignored) {
                // the draw already failed and is logged; what it left batched is lost
            }
            EntityStudio.LOGGER.error("[lock on] the marker failed to draw", throwable);
            broken = markerSource;
            release();
        }
        RenderSystem.clear(GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    private static ModularUI modularUI(int width, int height) {
        ModularUI ui = modularUI;
        if (ui == null) {
            UIElement screen = new UIElement();
            screen.layout(layout -> {
                layout.widthPercent(100);
                layout.heightPercent(100);
            });
            ui = ModularUI.of(UI.of(screen), Minecraft.getInstance().player);
            ui.setTickWhileRending(false);
            modularUI = ui;
            root = screen;
            laidOutWidth = -1;
        }
        if (laidOutWidth != width || laidOutHeight != height) {
            ui.init(width, height);
            laidOutWidth = width;
            laidOutHeight = height;
        }
        return ui;
    }

    /** The marker from {@code source}, its top left on the screen's until it is moved. */
    private static void build(Object source, @Nullable LockOnComponent lock) {
        if (marker != null && root != null) {
            root.removeChild(marker);
        }
        marker = null;
        builtFrom = source;
        builtFor = lock;
        UI built;
        try {
            built = source instanceof UIProviders.Factory factory
                    ? factory.create(lock)
                    : ((UITemplate) source).createUI();
        } catch (Throwable throwable) {
            EntityStudio.LOGGER.error("[lock on] failed to build the marker", throwable);
            return;
        }
        if (built == null || root == null) {
            return;
        }
        UIElement content = built.rootElement;
        for (Stylesheet sheet : built.stylesheets) {
            content.addLocalStylesheet(sheet);
        }
        content.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(0);
            layout.top(0);
        });
        root.addChild(content);
        marker = content;
    }

    private static void release() {
        ModularUI removed = modularUI;
        modularUI = null;
        root = null;
        marker = null;
        builtFrom = null;
        builtFor = null;
        markerLock = null;
        laidOutWidth = -1;
        laidOutHeight = -1;
        if (removed != null) {
            try {
                removed.onRemoved();
            } catch (Throwable throwable) {
                EntityStudio.LOGGER.error("[lock on] failed while being let go of", throwable);
            }
        }
    }
}
