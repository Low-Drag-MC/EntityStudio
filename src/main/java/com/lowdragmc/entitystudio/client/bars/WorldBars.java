package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.Transform2D;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.style.Stylesheet;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11C;

/**
 * Bars over bodies' heads (doc 87 §14, §15.7), drawn on the screen rather than in the world: one interface over the
 * whole screen, a body's UI in it for each body near — its {@link WorldBarsComponent}'s, or the config's — placed each
 * frame where the body's anchor lands with the matrices the level was drawn with, at a size that shrinks with the
 * distance but never narrower than the body. Moved and scaled each frame; laid out again only when its width changes,
 * and every body's drawn together. No target per body and nothing a shader pack draws over; like a name tag, they show
 * through walls. A body's UI is built when its bars are first drawn: a bar that was not drawn last frame starts again
 * from the health or poise the body had the frame before, so the loss that brings it up still trails.
 *
 * <p>Who shows them is this player's choice ({@link ESClientConfig#worldBars}): a body whose prefab has a
 * {@link WorldBarsComponent}, unless it says it has none, and, with every body switched on, any other living one.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class WorldBars {

    public static final ResourceLocation LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_bars");

    /** Seconds over which bars fade out at the end of their linger. */
    static final float FADE = 0.5f;
    /** Seconds a body not drawn is remembered — its bars, when it was last hurt. */
    static final double FORGET_AFTER = 10.0;
    /** Full size up to this many blocks away, smaller further out. */
    static final float FULL_SIZE_WITHIN = 8f;

    static final float MIN_SCALE = 0.5f;

    /** GUI pixels wide at full size: the narrowest a bar is, however small its body. */
    static final float BASE_WIDTH = 40f;
    /** How much wider than its body a bar is, and the narrowest body counted, in blocks. */
    static final float BODY_MARGIN = 1.25f;

    static final float MIN_BODY_WIDTH = 0.75f;
    /** GUI pixels: the widest a bar is, however large its body or near. */
    static final float MAX_WIDTH = 120f;

    /** Frames between checks for a re-saved UI: a library lookup, not worth every frame ({@code ComponentUI}'s). */
    private static final int SOURCE_CHECK_FRAMES = 60;

    /**
     * Where the interface is told the pointer is: nowhere it could reach — {@code ComponentUI.NO_POINTER}, for the
     * reason given there.
     */
    private static final int NO_POINTER = Integer.MAX_VALUE - 1;

    /** A name over the bars: a line of Minecraft's font and two pixels under it. */
    private static final int NAME_HEIGHT = 11;

    /** Identity keys: an entity's state while it is near, pruned every tick ({@link #onClientTick}). */
    private static final Map<Entity, Seen> SEEN = new HashMap<>();

    private static final List<Drawn> DRAWN = new ArrayList<>();
    private static final Comparator<Drawn> FAR_TO_NEAR =
            Comparator.comparingDouble(Drawn::distance).reversed();
    private static final float[] READ = new float[3];
    private static final Vector3f SCREEN = new Vector3f();
    private static final Vector4f CLIP = new Vector4f();
    private static final Vector2f SIZE = new Vector2f();
    private static final RenderBox BOX = new RenderBox();

    /** What each UI reference was last found to be, and on which frame. */
    private static final Map<String, Source> SOURCES = new HashMap<>();

    @Nullable
    private static ModularUI modularUI;

    @Nullable
    private static UIElement root;

    private static int laidOutWidth = -1;
    private static int laidOutHeight = -1;
    private static int frame;
    private static int lastDrawn;
    private static int tickFailures;
    private static int drawFailures;

    /** The body in the crosshair out to the bars' distance, once a tick: vanilla's own pick stops at arm's length. */
    @Nullable
    private static Entity aimed;

    private WorldBars() {}

    /** A UI reference found: a {@link UIProviders.Factory}, a {@link UITemplate}. */
    private record Source(Object found, int frame) {}

    static final class Seen {
        double hurtAt = Double.NEGATIVE_INFINITY;
        double aimedAt = Double.NEGATIVE_INFINITY;
        double seenAt;
        float lastHealth = Float.NaN;
        float lastPoise = Float.NaN;
        /** The frame before's: what a bar shown by this frame's loss trails from. */
        float priorHealth = Float.NaN;

        float priorPoise = Float.NaN;

        /** What the body's UI was built from; null for nothing built yet. */
        @Nullable
        Object builtFrom;

        /** The body's UI in the interface, under its name; null when it could not be built. */
        @Nullable
        UIElement stack;

        @Nullable
        NameTag name;

        final List<StatBarElement> bars = new ArrayList<>(4);
        int drawnFrame = -1;
    }

    /** {@code width} in GUI pixels before {@code scale}. */
    record Drawn(
            Entity entity,
            Seen seen,
            @Nullable WorldBarsComponent component,
            Object source,
            float x,
            float y,
            float scale,
            int width,
            float alpha,
            double distance,
            @Nullable Component name) {}

    /** On the mod bus: under every other layer, as of the world — under a spyglass's mask, a pumpkin's blur. */
    public static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerBelowAll(LAYER, WorldBars::render);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && !IrisCompat.isShadowPass()
                && event.getCamera() == Minecraft.getInstance().gameRenderer.getMainCamera()) {
            collect(
                    event.getModelViewMatrix(),
                    event.getProjectionMatrix(),
                    event.getCamera(),
                    event.getFrustum(),
                    event.getPartialTick());
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        aimed = null;
        Minecraft minecraft = Minecraft.getInstance();
        // the interface holds the player it was made for, and with it that player's level: a respawn or a portal makes
        // a new one
        if (modularUI != null && modularUI.player != minecraft.player) {
            release();
        }
        if (SEEN.isEmpty()) {
            return;
        }
        if (ESClientConfig.worldBars() == ESClientConfig.WorldBarsMode.HURT_OR_AIMED) {
            aimed = aim(minecraft);
        }
        ClientLevel level = minecraft.level;
        double now = Util.getMillis() / 1000.0;
        for (Iterator<Map.Entry<Entity, Seen>> it = SEEN.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, Seen> entry = it.next();
            Entity entity = entry.getKey();
            if (entity.isRemoved() || entity.level() != level || now - entry.getValue().seenAt > FORGET_AFTER) {
                it.remove();
                discard(entry.getValue());
            }
        }
        ModularUI ui = modularUI;
        if (ui != null) {
            try {
                ui.tick();
                tickFailures = 0;
            } catch (Throwable throwable) {
                tickFailures = fail("tick", tickFailures, throwable);
            }
        }
    }

    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        release();
        aimed = null;
    }

    /** Lets go of the interface and every body's UI in it; built again when a body is next drawn. */
    private static void release() {
        ModularUI removed = modularUI;
        modularUI = null;
        root = null;
        laidOutWidth = -1;
        laidOutHeight = -1;
        SEEN.clear();
        DRAWN.clear();
        SOURCES.clear();
        lastDrawn = 0;
        tickFailures = 0;
        drawFailures = 0;
        if (removed != null) {
            try {
                removed.onRemoved();
            } catch (Throwable throwable) {
                EntityStudio.LOGGER.error("[world bars] failed while being let go of", throwable);
            }
        }
    }

    /** As vanilla's pick, from the camera entity's eyes, a block in the way stopping it — but out to the bars' distance. */
    @Nullable
    private static Entity aim(Minecraft minecraft) {
        Entity camera = minecraft.getCameraEntity();
        if (camera == null || minecraft.level == null) {
            return null;
        }
        double reach = ESClientConfig.worldBarsDistance();
        Vec3 eye = camera.getEyePosition();
        HitResult block = camera.pick(reach, 1f, false);
        double far = block.getType() == HitResult.Type.MISS
                ? reach
                : Ships.inWorld(minecraft.level, block.getLocation()).distanceTo(eye);
        Vec3 along = camera.getViewVector(1f).scale(far);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
                camera,
                eye,
                eye.add(along),
                camera.getBoundingBox().expandTowards(along).inflate(1.0),
                entity -> !entity.isSpectator() && entity.isPickable(),
                far * far);
        Entity entity = hit == null ? null : hit.getEntity();
        return entity instanceof PartEntity<?> part ? part.getParent() : entity;
    }

    /** For tests: the bodies whose bars were placed on the last frame. */
    public static int drawnCount() {
        return lastDrawn;
    }

    /** For tests: how wide {@code entity}'s UI was laid out on the last frame, in GUI pixels before its scale; 0 for none. */
    public static float drawnWidth(Entity entity) {
        Seen seen = SEEN.get(entity);
        return seen == null || seen.stack == null || seen.drawnFrame != frame ? 0f : seen.stack.getSizeWidth();
    }

    private static void collect(
            Matrix4f modelView, Matrix4f projection, Camera camera, Frustum frustum, DeltaTracker delta) {
        DRAWN.clear();
        frame++;
        ESClientConfig.WorldBarsMode mode = ESClientConfig.worldBars();
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        Player player = minecraft.player;
        // under F1 as name tags are: a mod's GUI layer is drawn under it
        if (mode == ESClientConfig.WorldBarsMode.OFF || level == null || player == null || minecraft.options.hideGui) {
            return;
        }
        double now = Util.getMillis() / 1000.0;
        float linger = ESClientConfig.worldBarsLinger();
        boolean everyBody = ESClientConfig.worldBarsOnEveryBody();
        String everyBodyUI = ESClientConfig.worldBarsStyle();
        double reach = ESClientConfig.worldBarsDistance();
        Vec3 eye = camera.getPosition();
        Entity cameraEntity = minecraft.getCameraEntity();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        for (Entity entity : level.entitiesForRendering()) {
            double distanceSqr = entity.distanceToSqr(eye);
            // nor over the player, whose bars the HUD has, while a sequence looks on from elsewhere
            if (entity == cameraEntity || entity == player || distanceSqr > reach * reach) {
                continue;
            }
            WorldBarsComponent component = ESEntityRuntime.find(entity, WorldBarsComponent.class);
            if (component == null
                    ? !everyBody || !(entity instanceof LivingEntity) || entity instanceof ArmorStand
                    : !component.shown()) {
                continue;
            }
            if (entity.isInvisibleTo(player) || entity.isSpectator() || RenderBounds.isPastItsDistance(entity, eye)) {
                continue;
            }
            Seen seen = SEEN.computeIfAbsent(entity, key -> new Seen());
            seen.seenAt = now;
            if (entity == aimed) {
                seen.aimedAt = now;
            }
            noteHurt(entity, seen, now);
            float alpha = alpha(mode, now, seen.hurtAt, seen.aimedAt, linger);
            if (alpha <= 0f) {
                continue;
            }
            Vector2f size = sizeOf(entity);
            float up = size.y + (component != null ? component.height() : 0.5f);
            if (!frustum.isVisible(
                    entity.getBoundingBox().expandTowards(0, Math.max(0f, up - entity.getBbHeight()), 0))) {
                continue;
            }
            // as the body itself is drawn: a frozen one stands where it was last ticked
            Vec3 at = entity.getPosition(
                    delta.getGameTimeDeltaPartialTick(!level.tickRateManager().isEntityFrozen(entity)));
            if (!project(
                    modelView,
                    projection,
                    (float) (at.x - eye.x),
                    (float) (at.y + up - eye.y),
                    (float) (at.z - eye.z),
                    width,
                    height,
                    SCREEN)) {
                continue;
            }
            double distance = Math.sqrt(distanceSqr);
            float scale = scale(distance);
            float pixelsPerBlock = projection.m00() * width / (2f * SCREEN.z);
            float barWidth = width(scale, size.x, pixelsPerBlock);
            Component name =
                    component != null && component.showsName() && !(entity instanceof Player) && !entity.hasCustomName()
                            ? entity.getDisplayName()
                            : null;
            Object source = source(component != null ? component.template().ref() : everyBodyUI);
            DRAWN.add(new Drawn(
                    entity,
                    seen,
                    component,
                    source,
                    SCREEN.x,
                    SCREEN.y,
                    scale,
                    Math.round(barWidth / scale),
                    alpha,
                    distance,
                    name));
        }
        // the nearest on top
        DRAWN.sort(FAR_TO_NEAR);
    }

    /** How wide and how high: its box, or what its prefab draws for one with none (a StudioEntity nothing moves). */
    private static Vector2f sizeOf(Entity entity) {
        SIZE.set(entity.getBbWidth(), entity.getBbHeight());
        PrefabInstance tree = SIZE.y > 0f ? null : ESEntityRuntime.bodyTree(entity);
        if (tree != null && RenderBounds.boxOf(tree, BOX)) {
            SIZE.set(Math.max(BOX.maxX() - BOX.minX(), BOX.maxZ() - BOX.minZ()), BOX.maxY())
                    .mul(tree.hostScale());
        }
        return SIZE;
    }

    /** A loss of health or poise is a hurt, shown or not; so is vanilla's own hurt flash. */
    private static void noteHurt(Entity entity, Seen seen, double now) {
        if (entity instanceof LivingEntity living && living.hurtTime > 0) {
            seen.hurtAt = now;
        }
        AbilitySystemComponent system = AbilitySystems.of(entity);
        float health = value(StatBars.HEALTH, entity, system);
        float poise = value(StatBars.POISE, entity, system);
        if (health < seen.lastHealth || poise < seen.lastPoise) {
            seen.hurtAt = now;
        }
        seen.priorHealth = seen.lastHealth;
        seen.priorPoise = seen.lastPoise;
        seen.lastHealth = health;
        seen.lastPoise = poise;
    }

    /** NaN for a value the body does not have, which no comparison takes for a loss. */
    private static float value(StatBar bar, Entity entity, @Nullable AbilitySystemComponent system) {
        return bar.reader().read(entity, system, READ) ? READ[0] : Float.NaN;
    }

    /**
     * What a UI reference names, a library one looked at again only now and then; one nothing answers to is the
     * built-in plain bars, so a reference mistyped in the config still shows them.
     */
    private static Object source(String ref) {
        Source known = SOURCES.get(ref);
        if (known != null && frame - known.frame() < SOURCE_CHECK_FRAMES) {
            return known.found();
        }
        Object found = UIProviders.get(ref);
        if (found == null && !ref.isEmpty()) {
            found = known == null
                    ? ESAssets.client().get(ESAssetKinds.UI, ref)
                    : ESAssets.client().getKnown(ESAssetKinds.UI, ref);
        }
        if (found == null) {
            found = UIProviders.get(BarTemplates.WORLD_PLAIN);
        }
        SOURCES.put(ref, new Source(found, frame));
        return found;
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        lastDrawn = DRAWN.size();
        if (DRAWN.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ModularUI ui = modularUI(graphics.guiWidth(), graphics.guiHeight());
        int order = 0;
        for (Drawn body : DRAWN) {
            place(body, order++);
        }
        // a frame whose level was not drawn draws none, rather than last frame's where the bodies were
        DRAWN.clear();
        for (Seen seen : SEEN.values()) {
            if (seen.stack != null && seen.drawnFrame != frame) {
                seen.stack.setDisplay(false);
            }
        }
        // what the layers before batched goes down first
        graphics.flush();
        GuiGraphics own = new GuiGraphics(minecraft, graphics.bufferSource());
        own.pose().last().pose().set(graphics.pose().last().pose());
        try (var ignored = ModularUI.scopedActive(ui)) {
            ui.getWidget().render(own, NO_POINTER, NO_POINTER, delta.getGameTimeDeltaPartialTick(false));
            own.flush();
            drawFailures = 0;
        } catch (Throwable throwable) {
            RenderSystem.disableScissor();
            try {
                own.flush();
            } catch (Throwable ignored) {
                // the draw already failed and is counted; what it left batched is lost
            }
            drawFailures = fail("draw", drawFailures, throwable);
        }
        // an element lifted by its z-index would otherwise poke through the layers drawn after
        RenderSystem.clear(GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /**
     * An interface that throws is logged; twice in a row in its draw, or in its tick, it is let go of and built afresh.
     * Counted apart, as {@code ComponentUI} does: one that throws on every tick draws fine in between.
     *
     * @return the failures counted now
     */
    private static int fail(String what, int before, Throwable throwable) {
        int failures = before + 1;
        EntityStudio.LOGGER.error("[world bars] failed to {} ({}/2)", what, failures, throwable);
        if (failures < 2) {
            return failures;
        }
        release();
        return 0;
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
            // ticked on the client tick, as a HUD is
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

    /**
     * The body's UI where it goes this frame: its bottom middle on the anchor, scaled about it — a move, not a layout —
     * and over the farther ones. Built first if new or its UI changed.
     */
    private static void place(Drawn body, int order) {
        Seen seen = body.seen();
        if (seen.builtFrom != body.source()) {
            build(body);
        }
        UIElement stack = seen.stack;
        if (stack == null) {
            return;
        }
        // not drawn last frame, its bars read nothing since: they start again, from before the loss that shows them
        if (seen.drawnFrame != frame - 1) {
            for (StatBarElement bar : seen.bars) {
                bar.restart(
                        StatBars.HEALTH.id().equals(bar.bar())
                                ? seen.priorHealth
                                : StatBars.POISE.id().equals(bar.bar()) ? seen.priorPoise : Float.NaN);
            }
        }
        seen.drawnFrame = frame;
        stack.setDisplay(true);
        int width = body.width();
        stack.layout(layout -> layout.width(width));
        stack.style(style -> style.transform2D(new Transform2D()
                        .translate(body.x() - width / 2f, body.y())
                        .scale(body.scale())
                        .pivot(0.5f, 1f))
                .zIndex(order));
        for (StatBarElement bar : seen.bars) {
            bar.setFade(body.alpha());
        }
        if (seen.name != null) {
            seen.name.show(body.name(), body.alpha());
        }
    }

    /** The body's UI, under a line for its name, its bottom on the top of the screen until it is moved. */
    private static void build(Drawn body) {
        Seen seen = body.seen();
        discard(seen);
        seen.builtFrom = body.source();
        UI built;
        try {
            built = body.source() instanceof UIProviders.Factory factory
                    ? factory.create(body.component())
                    : ((UITemplate) body.source()).createUI();
        } catch (Throwable throwable) {
            EntityStudio.LOGGER.error("[world bars] failed to build the bars of {}", body.entity(), throwable);
            return;
        }
        if (built == null || root == null) {
            return;
        }
        UIElement content = built.rootElement;
        // the UI's own stylesheets reach its body's elements alone, and go with them
        for (Stylesheet sheet : built.stylesheets) {
            content.addLocalStylesheet(sheet);
        }
        content.layout(layout -> layout.widthPercent(100));
        NameTag name = new NameTag();
        UIElement stack = new UIElement();
        stack.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(0);
            layout.bottomPercent(100);
            layout.flexDirection(FlexDirection.COLUMN);
        });
        stack.addChildren(name, content);
        root.addChild(stack);
        seen.stack = stack;
        seen.name = name;
        collectBars(content, body.entity(), seen.bars);
    }

    private static void collectBars(UIElement element, Entity body, List<StatBarElement> into) {
        if (element instanceof StatBarElement bar) {
            bar.setSource(body);
            into.add(bar);
        }
        for (UIElement child : element.getChildren()) {
            collectBars(child, body, into);
        }
    }

    private static void discard(Seen seen) {
        if (seen.stack != null && root != null) {
            root.removeChild(seen.stack);
        }
        seen.stack = null;
        seen.name = null;
        seen.bars.clear();
        seen.builtFrom = null;
    }

    /** Full size up close, smaller further out, down to {@link #MIN_SCALE}. */
    static float scale(double distance) {
        return (float) Math.max(MIN_SCALE, Math.min(1.0, FULL_SIZE_WITHIN / Math.max(distance, 1e-3)));
    }

    /**
     * How wide a body's bars are, in GUI pixels: the wider of {@link #BASE_WIDTH} at {@code scale} and the body's own
     * width with a margin on the screen ({@code pixelsPerBlock} where it stands), up to {@link #MAX_WIDTH}.
     */
    static float width(float scale, float bodyWidth, float pixelsPerBlock) {
        float body = Math.max(MIN_BODY_WIDTH, bodyWidth * BODY_MARGIN) * pixelsPerBlock;
        float width = Math.max(BASE_WIDTH * scale, Float.isFinite(body) ? body : 0f);
        return Math.min(MAX_WIDTH, width);
    }

    /**
     * How visible a body's bars are, {@code 0..1}: since it was last hurt (or aimed at, as {@code mode} says), full for
     * the linger and fading over its last {@link #FADE} seconds.
     */
    static float alpha(ESClientConfig.WorldBarsMode mode, double now, double hurtAt, double aimedAt, float linger) {
        double since =
                switch (mode) {
                    case OFF -> Double.POSITIVE_INFINITY;
                    case ALWAYS -> Double.NEGATIVE_INFINITY;
                    case HURT -> now - hurtAt;
                    case HURT_OR_AIMED -> now - Math.max(hurtAt, aimedAt);
                };
        if (!(since <= linger)) {
            return 0f;
        }
        return (float) Math.min(1.0, (linger - since) / FADE);
    }

    /**
     * Where a point, relative to the camera, lands on a screen {@code width × height} in GUI pixels, with the depth in
     * {@code into.z}; false when it is behind the camera.
     */
    static boolean project(
            Matrix4f modelView, Matrix4f projection, float x, float y, float z, int width, int height, Vector3f into) {
        Vector4f clip = CLIP.set(x, y, z, 1f);
        modelView.transform(clip);
        projection.transform(clip);
        if (clip.w <= 1.0E-4f) {
            return false;
        }
        into.set((clip.x / clip.w * 0.5f + 0.5f) * width, (0.5f - clip.y / clip.w * 0.5f) * height, clip.w);
        return true;
    }

    /** The body's name over its bars, in Minecraft's own font as a name tag is, fading with them. */
    private static final class NameTag extends UIElement {

        @Nullable
        private Component name;

        private float alpha;
        private boolean shown = true;

        NameTag() {
            layout(layout -> layout.height(NAME_HEIGHT));
            show(null, 0f);
        }

        void show(@Nullable Component name, float alpha) {
            this.name = name;
            this.alpha = alpha;
            boolean show = name != null;
            if (show != shown) {
                shown = show;
                setDisplay(show);
            }
        }

        @Override
        public void drawBackgroundAdditional(GUIContext context) {
            // text fades with the bars, but Minecraft draws a nearly clear colour as opaque
            if (name == null || alpha < 0.05f) {
                return;
            }
            Font font = context.mc.font;
            float middle = getContentX() + getContentWidth() / 2f;
            context.graphics.drawString(
                    font,
                    name,
                    Math.round(middle - font.width(name) / 2f),
                    (int) Math.floor(getContentY()),
                    BarPainters.argb(alpha, 0xFFFFFF),
                    true);
        }
    }
}
