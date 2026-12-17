package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.BarPresets;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarRow;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Bars over bodies' heads (doc 87 §14), drawn on the screen rather than in the world: each body's anchor is projected
 * with the matrices the level was drawn with, then the bars are painted in a GUI layer at a size that shrinks with the
 * distance — but never narrower than the body itself. No target per body and nothing a shader pack draws over; like a
 * name tag, they show through walls.
 *
 * <p>Who shows them is this player's choice ({@link ESClientConfig#worldBars}): a body whose prefab has a
 * {@link WorldBarsComponent} — in its rows, unless it says it has none — and, with every body switched on, any other
 * living one in the config's preset.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class WorldBars {

    public static final ResourceLocation LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_bars");

    /** Seconds over which bars fade out at the end of their linger. */
    static final float FADE = 0.5f;
    /** Seconds a body not drawn is remembered — its trail, when it was last hurt. */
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

    /** Identity keys: an entity's state while it is near, pruned every tick ({@link #onClientTick}). */
    private static final Map<Entity, Seen> SEEN = new HashMap<>();

    private static final List<Drawn> DRAWN = new ArrayList<>();
    private static final Comparator<Drawn> FAR_TO_NEAR =
            Comparator.comparingDouble(Drawn::distance).reversed();
    private static final float[] READ = new float[3];
    private static final Set<String> UPDATED = new HashSet<>();
    private static final Vector3f SCREEN = new Vector3f();
    private static final Vector4f CLIP = new Vector4f();

    /** The rows of the config's preset, for bodies without a component: made again when the config changes. */
    private static List<WorldBarRow> everyBodyRows = List.of();

    @Nullable
    private static String everyBodyPreset;

    private static int lastDrawn;

    /** The body in the crosshair out to the bars' distance, once a tick: vanilla's own pick stops at arm's length. */
    @Nullable
    private static Entity aimed;

    private WorldBars() {}

    record Shown(WorldBarRow row, BarTrack track) {}

    static final class Seen {
        final Map<String, BarTrack> tracks = new HashMap<>(4);
        /** Bottom row first, as they are drawn. */
        final List<Shown> shown = new ArrayList<>(4);

        double hurtAt = Double.NEGATIVE_INFINITY;
        double aimedAt = Double.NEGATIVE_INFINITY;
        double seenAt;
    }

    /** {@code width} in the painters' pixels, before {@code scale}. */
    record Drawn(
            Seen seen,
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
        if (SEEN.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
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
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SEEN.clear();
        DRAWN.clear();
        lastDrawn = 0;
        aimed = null;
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
                : block.getLocation().distanceTo(eye);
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

    /** For tests: the bodies whose bars were drawn on the last frame. */
    public static int drawnCount() {
        return lastDrawn;
    }

    private static void collect(
            Matrix4f modelView, Matrix4f projection, Camera camera, Frustum frustum, DeltaTracker delta) {
        DRAWN.clear();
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
        String preset = ESClientConfig.worldBarsStyle();
        if (!preset.equals(everyBodyPreset)) {
            everyBodyPreset = preset;
            everyBodyRows = BarPresets.worldRows(preset);
        }
        double reach = ESClientConfig.worldBarsDistance();
        Vec3 eye = camera.getPosition();
        Entity cameraEntity = minecraft.getCameraEntity();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        for (Entity entity : level.entitiesForRendering()) {
            double distanceSqr = entity.distanceToSqr(eye);
            if (entity == cameraEntity || distanceSqr > reach * reach) {
                continue;
            }
            WorldBarsComponent component = ESEntityRuntime.find(entity, WorldBarsComponent.class);
            if (component == null
                    ? !everyBody || !(entity instanceof LivingEntity) || entity instanceof ArmorStand
                    : !component.shown()) {
                continue;
            }
            if (entity.isInvisibleTo(player) || entity.isSpectator()) {
                continue;
            }
            Seen seen = SEEN.computeIfAbsent(entity, key -> new Seen());
            seen.seenAt = now;
            if (entity == aimed) {
                seen.aimedAt = now;
            }
            if (entity instanceof LivingEntity living && living.hurtTime > 0) {
                seen.hurtAt = now;
            }
            if (!read(entity, component != null ? component.rows() : everyBodyRows, seen, now)) {
                continue;
            }
            float alpha = alpha(mode, now, seen.hurtAt, seen.aimedAt, linger);
            float above = component != null ? component.height() : 0.5f;
            if (alpha <= 0f
                    || !frustum.isVisible(entity.getBoundingBoxForCulling().expandTowards(0, Math.max(0f, above), 0))) {
                continue;
            }
            // as the body itself is drawn: a frozen one stands where it was last ticked
            Vec3 at = entity.getPosition(
                    delta.getGameTimeDeltaPartialTick(!level.tickRateManager().isEntityFrozen(entity)));
            if (!project(
                    modelView,
                    projection,
                    (float) (at.x - eye.x),
                    (float) (at.y + entity.getBbHeight() + above - eye.y),
                    (float) (at.z - eye.z),
                    width,
                    height,
                    SCREEN)) {
                continue;
            }
            double distance = Math.sqrt(distanceSqr);
            float scale = scale(distance);
            float pixelsPerBlock = projection.m00() * width / (2f * SCREEN.z);
            float barWidth = width(scale, entity.getBbWidth(), pixelsPerBlock);
            Component name =
                    component != null && component.showsName() && !(entity instanceof Player) && !entity.hasCustomName()
                            ? entity.getDisplayName()
                            : null;
            DRAWN.add(new Drawn(seen, SCREEN.x, SCREEN.y, scale, Math.round(barWidth / scale), alpha, distance, name));
        }
        // the nearest on top
        DRAWN.sort(FAR_TO_NEAR);
    }

    /**
     * Brings the body's bars up to date, each once however many rows show it; false when none of the rows is shown. A
     * loss of health or poise is a hurt, shown or not.
     */
    private static boolean read(Entity entity, List<WorldBarRow> rows, Seen seen, double now) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        seen.shown.clear();
        UPDATED.clear();
        for (int i = rows.size() - 1; i >= 0; i--) {
            WorldBarRow row = rows.get(i);
            String id = row.bar();
            BarTrack track = seen.tracks.get(id);
            if (!UPDATED.contains(id)) {
                StatBar bar = StatBars.get(id);
                READ[2] = 0f;
                if (bar == null || !bar.reader().read(entity, system, READ)) {
                    continue;
                }
                if (track == null) {
                    track = new BarTrack(bar);
                    seen.tracks.put(id, track);
                }
                if ((bar == StatBars.HEALTH || bar == StatBars.POISE) && track.dropped(READ[0])) {
                    seen.hurtAt = now;
                }
                track.update(READ[0], READ[1], READ[2], now);
                UPDATED.add(id);
            }
            if (track != null && (!row.hidesWhenFull() || !track.full())) {
                seen.shown.add(new Shown(row, track));
            }
        }
        return !seen.shown.isEmpty();
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        lastDrawn = DRAWN.size();
        if (DRAWN.isEmpty()) {
            return;
        }
        // every body's fills drawn together rather than one by one
        graphics.drawManaged(() -> draw(graphics, Minecraft.getInstance().font));
        // a frame whose level was not drawn draws none, rather than last frame's where the bodies were
        DRAWN.clear();
    }

    private static void draw(GuiGraphics graphics, Font font) {
        for (Drawn drawn : DRAWN) {
            graphics.pose().pushPose();
            graphics.pose().translate(drawn.x(), drawn.y(), 0f);
            graphics.pose().scale(drawn.scale(), drawn.scale(), 1f);
            int bottom = 0;
            for (Shown shown : drawn.seen().shown) {
                bottom -= BarPainters.world(shown.row().look())
                        .paint(graphics, font, shown.track(), shown.row(), drawn.width(), bottom, drawn.alpha());
            }
            // text fades with the bars, but Minecraft draws a nearly clear colour as opaque
            if (drawn.name() != null && drawn.alpha() >= 0.05f) {
                graphics.drawString(
                        font,
                        drawn.name(),
                        -font.width(drawn.name()) / 2,
                        // a line's descenders and shadow fill all of it: one more for a gap above the bars
                        bottom - 2 - font.lineHeight,
                        BarPainters.argb(drawn.alpha(), 0xFFFFFF),
                        true);
            }
            graphics.pose().popPose();
        }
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
}
