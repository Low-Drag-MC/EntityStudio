package com.lowdragmc.entitystudio.client.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.runtime.combat.LockOnComponent;
import com.lowdragmc.entitystudio.runtime.combat.LockOnMarkers;
import com.lowdragmc.entitystudio.runtime.combat.LockOnPresets;
import com.lowdragmc.entitystudio.runtime.combat.LockOnRules;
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
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11C;

/**
 * The local player's target lock on this machine (doc 87 §17): its frame — the lock and switch actions, the mouse,
 * turning the view — and what is drawn for the body locked on. On the screen, the marker
 * ({@link LockOnComponent#marker}) is centred where the lock's aim point lands, the size it lays itself out at, and like
 * a name tag shows through walls; off it, or behind the view, the edge marker ({@link LockOnComponent#edgeMarker}) sits
 * on the screen's edge toward it, turned from pointing up to point there ({@link LockOnRules#edge}). Which of the two
 * the perspective allows ({@link LockOnComponent#markersIn}); under F1 neither.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class LockOnView {

    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "lock_on");

    /** The built-in marker's picture, 7 by 7 GUI pixels. */
    public static final ResourceLocation DIAMOND =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "textures/gui/lock_on/diamond.png");

    /**
     * The built-in edge marker's picture, 9 by 5 GUI pixels, pointing up: sides differing by an even number, so turned
     * a quarter about its middle it still lands on whole pixels.
     */
    public static final ResourceLocation ARROW =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "textures/gui/lock_on/arrow.png");

    private static final int DIAMOND_SIZE = 7;
    private static final int ARROW_WIDTH = 9;
    private static final int ARROW_HEIGHT = 5;

    /**
     * How far in from the screen's sides and top the edge marker's middle stays, GUI pixels; and from its bottom, clear
     * of the hotbar, the hearts and the armour above them.
     */
    private static final float EDGE_SIDE = 16f;

    private static final float EDGE_TOP = 16f;
    private static final float EDGE_BOTTOM = 56f;

    /** Where the interface is told the pointer is: nowhere it could reach ({@code ComponentUI.NO_POINTER}). */
    private static final int NO_POINTER = Integer.MAX_VALUE - 1;

    /** Vanilla's units to degrees ({@code Entity.turn}). */
    private static final float MOUSE_DEGREES = 0.15f;

    /** Frames between looks for a re-saved interface: a library lookup, not worth every frame (as the bars over heads). */
    private static final int SOURCE_CHECK_FRAMES = 60;

    private static final Slot MARKER = new Slot("marker", LockOnPresets.MARKER);
    private static final Slot EDGE = new Slot("edge marker", LockOnPresets.EDGE_MARKER);

    @Nullable
    private static LockOnComponent frameFailedFor;

    private static final Vector4f CLIP = new Vector4f();
    private static final Vector3f EDGE_AT = new Vector3f();

    @Nullable
    private static ModularUI modularUI;

    @Nullable
    private static UIElement root;

    private static int laidOutWidth = -1;
    private static int laidOutHeight = -1;

    private LockOnView() {}

    /** The built-in marker's and edge marker's interfaces; from the client's component setup. */
    public static void register() {
        UIProviders.register(LockOnPresets.MARKER, component -> picture(DIAMOND, DIAMOND_SIZE, DIAMOND_SIZE));
        UIProviders.register(LockOnPresets.EDGE_MARKER, component -> picture(ARROW, ARROW_WIDTH, ARROW_HEIGHT));
    }

    private static UI picture(ResourceLocation texture, int width, int height) {
        UIElement picture = new UIElement();
        picture.layout(layout -> {
            layout.width(width);
            layout.height(height);
        });
        picture.style(style -> style.backgroundTexture(SpriteTexture.of(texture)));
        return UI.of(picture);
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
            frameFailedFor = null;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        try {
            lock.frame(
                    seconds,
                    minecraft.screen == null ? mouseX * MOUSE_DEGREES : 0f,
                    !FirstPersonBody.isLookedOutOf(player),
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
        MARKER.placed = false;
        EDGE.placed = false;
        Minecraft minecraft = Minecraft.getInstance();
        LockOnComponent lock = of(minecraft.player);
        Entity target = lock == null ? null : lock.getTarget();
        if (target == null || minecraft.options.hideGui) {
            return;
        }
        LockOnMarkers shown = lock.markersIn(FirstPersonBody.isLookedOutOf(minecraft.player));
        if (shown == LockOnMarkers.NONE) {
            return;
        }
        float partialTicks = event.getPartialTick()
                .getGameTimeDeltaPartialTick(!target.level().tickRateManager().isEntityFrozen(target));
        Vec3 point = lock.targetPoint(partialTicks);
        Vec3 eye = event.getCamera().getPosition();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        Vector4f clip = CLIP.set((float) (point.x - eye.x), (float) (point.y - eye.y), (float) (point.z - eye.z), 1f);
        event.getModelViewMatrix().transform(clip);
        event.getProjectionMatrix().transform(clip);
        // as WorldBars.project: nearer the eye's plane than this is not in front of it
        boolean ahead = clip.w > 1.0E-4f;
        if (ahead) {
            float x = (clip.x / clip.w * 0.5f + 0.5f) * width;
            float y = (0.5f - clip.y / clip.w * 0.5f) * height;
            if (x >= 0f && x <= width && y >= 0f && y <= height) {
                if (shown.marker()) {
                    MARKER.place(x, y, 0f, lock.marker().ref(), lock);
                }
                return;
            }
        }
        if (!shown.edgeMarker()) {
            return;
        }
        // undivided, the clip position still points the way to turn — behind the eye too, where dividing flips it
        LockOnRules.edge(
                clip.x * width, -clip.y * height, !ahead, width, height, EDGE_SIDE, EDGE_TOP, EDGE_BOTTOM, EDGE_AT);
        EDGE.place(EDGE_AT.x, EDGE_AT.y, EDGE_AT.z, lock.edgeMarker().ref(), lock);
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
                // only what is displayed ticks
                for (Slot slot : new Slot[] {MARKER, EDGE}) {
                    if (slot.shown) {
                        EntityStudio.LOGGER.error("[lock on] the {} failed to tick", slot.name, throwable);
                        slot.broken = slot.builtFrom;
                    }
                }
                release();
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        release();
        MARKER.forget();
        EDGE.forget();
        frameFailedFor = null;
    }

    /** For tests: whether the marker was drawn on the last frame, and where. */
    public static boolean markerDrawn() {
        return MARKER.drawn;
    }

    public static float markerX() {
        return MARKER.drawnX;
    }

    public static float markerY() {
        return MARKER.drawnY;
    }

    /** For tests: whether the edge marker was drawn on the last frame, where, and turned how far from up. */
    public static boolean edgeDrawn() {
        return EDGE.drawn;
    }

    public static float edgeX() {
        return EDGE.drawnX;
    }

    public static float edgeY() {
        return EDGE.drawnY;
    }

    public static float edgeAngle() {
        return EDGE.drawnAngle;
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        MARKER.drawn = false;
        EDGE.drawn = false;
        Slot slot = MARKER.placed ? MARKER : EDGE.placed ? EDGE : null;
        // a frame whose level was not drawn draws none, rather than last frame's where the body was
        MARKER.placed = false;
        EDGE.placed = false;
        if (slot != MARKER) {
            MARKER.hide();
        }
        if (slot != EDGE) {
            EDGE.hide();
        }
        if (slot == null) {
            return;
        }
        if (slot.source == null || slot.source == slot.broken) {
            slot.hide();
            return;
        }
        ModularUI ui = modularUI(graphics.guiWidth(), graphics.guiHeight());
        if (slot.builtFrom != slot.source || slot.builtFor != slot.lock) {
            slot.build();
        }
        UIElement shown = slot.element;
        if (shown == null) {
            return;
        }
        shown.setDisplay(true);
        slot.shown = true;
        // on whole pixels of the screen, so a pixel picture stays sharp
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        float x = (float) (Math.round((slot.atX - shown.getSizeWidth() / 2f) * scale) / scale);
        float y = (float) (Math.round((slot.atY - shown.getSizeHeight() / 2f) * scale) / scale);
        float angle = slot.atAngle;
        shown.style(style -> style.transform2D(new Transform2D().translate(x, y).rotation(angle)));
        graphics.flush();
        GuiGraphics own = new GuiGraphics(Minecraft.getInstance(), graphics.bufferSource());
        own.pose().last().pose().set(graphics.pose().last().pose());
        try (var ignored = ModularUI.scopedActive(ui)) {
            ui.getWidget().render(own, NO_POINTER, NO_POINTER, delta.getGameTimeDeltaPartialTick(false));
            own.flush();
            slot.drawn = true;
            slot.drawnX = slot.atX;
            slot.drawnY = slot.atY;
            slot.drawnAngle = angle;
        } catch (Throwable throwable) {
            RenderSystem.disableScissor();
            try {
                own.flush();
            } catch (Throwable ignored) {
                // the draw already failed and is logged; what it left batched is lost
            }
            EntityStudio.LOGGER.error("[lock on] the {} failed to draw", slot.name, throwable);
            slot.broken = slot.source;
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

    private static void release() {
        ModularUI removed = modularUI;
        modularUI = null;
        root = null;
        MARKER.unbuild();
        EDGE.unbuild();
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

    /** One interface the view draws, from a reference the lock holds: what it names, what was built, where it goes. */
    private static final class Slot {

        final String name;

        /** The built-in a reference nobody has stands in with. */
        final String fallback;

        /** The reference last looked up, what it named, and how many frames ago. */
        @Nullable
        String knownRef;

        @Nullable
        Object knownSource;

        int knownAge;

        /** What failed to draw or tick: not built again until the reference names something else. */
        @Nullable
        Object broken;

        /** The element in the interface, and what it was built from; null for none built. */
        @Nullable
        UIElement element;

        @Nullable
        Object builtFrom;

        /** The lock it was built for: a built-in interface is given it, so another lock builds afresh. */
        @Nullable
        LockOnComponent builtFor;

        boolean shown;

        /** Whether it goes anywhere this frame; where, in GUI pixels, and turned how far. */
        boolean placed;

        float atX;
        float atY;
        float atAngle;

        @Nullable
        Object source;

        @Nullable
        LockOnComponent lock;

        boolean drawn;
        float drawnX = Float.NaN;
        float drawnY = Float.NaN;
        float drawnAngle;

        Slot(String name, String fallback) {
            this.name = name;
            this.fallback = fallback;
        }

        void place(float atX, float atY, float angle, String ref, LockOnComponent lock) {
            this.placed = true;
            this.atX = atX;
            this.atY = atY;
            this.atAngle = angle;
            this.source = source(ref);
            this.lock = lock;
        }

        /**
         * A reference: a built-in interface, else a UI file; one nobody has, the built-in. Null for an empty reference,
         * which draws none.
         */
        @Nullable
        private Object source(String ref) {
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
                found = UIProviders.get(fallback);
            }
            knownRef = ref;
            knownSource = found;
            knownAge = 0;
            return found;
        }

        /** The element from {@link #source}, its top left on the screen's until it is moved. */
        void build() {
            if (element != null && root != null) {
                root.removeChild(element);
            }
            element = null;
            shown = false;
            builtFrom = source;
            builtFor = lock;
            UI built;
            try {
                built = source instanceof UIProviders.Factory factory
                        ? factory.create(lock)
                        : ((UITemplate) source).createUI();
            } catch (Throwable throwable) {
                EntityStudio.LOGGER.error("[lock on] failed to build the {}", name, throwable);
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
            element = content;
        }

        void hide() {
            if (element != null) {
                element.setDisplay(false);
            }
            shown = false;
        }

        void unbuild() {
            element = null;
            builtFrom = null;
            builtFor = null;
            lock = null;
            shown = false;
        }

        void forget() {
            knownRef = null;
            knownSource = null;
            broken = null;
        }
    }
}
