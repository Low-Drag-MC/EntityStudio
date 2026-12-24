package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.ClientFxPlayback;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The surfaces of the bodies with an effect on them that asks for one: nothing is kept of any other body. The client
 * thread's.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class BodySurfaces {

    /** Ticks a body's is kept after it was last asked for. */
    private static final int KEPT_TICKS = 20;
    /** The most times its own size anything round a body is drawn. */
    private static final float LARGEST = 3f;
    /** A tick longer ago than any other, for what has not been yet. */
    static final int NEVER = Integer.MIN_VALUE / 2;

    private static final Map<Entity, DrawnSurface> DRAWN = new IdentityHashMap<>();
    private static final Map<PrefabInstance, ModelSurface> MODELS = new IdentityHashMap<>();
    private static final List<PutOff> PUT_OFF = new ArrayList<>();

    /** The client's ticks, which an editor's preview plays in whatever the level does. */
    private static int now;
    /** Those the level's effects have ticked in. */
    private static int levelNow;
    /** Another number each time bodies may be posed otherwise than before: a tick, or a replay within one. */
    private static int moment;

    private static boolean catchingUp;

    private BodySurfaces() {}

    static int now() {
        return now;
    }

    static int levelNow() {
        return levelNow;
    }

    /**
     * The surface of the body {@code executor} plays on.
     *
     * <p>{@link BoxSurface#SOMEBODY} for an effect on no body, which is measured from the effect and not from the level.
     */
    static BodySurface of(@Nullable IEffectExecutor executor) {
        return of(
                executor == null ? null : executor.owner(),
                executor instanceof PhotonFxExecutor ours ? ours.tree() : null);
    }

    private static BodySurface of(@Nullable Entity entity, @Nullable PrefabInstance on) {
        PrefabInstance tree = entity != null ? ESEntityRuntime.bodyTree(entity) : on;
        if (tree != null) {
            ModelSurface model = MODELS.computeIfAbsent(tree, ModelSurface::new);
            model.wantedAt = now;
            model.moment = moment;
            // asked first: it is what looks
            if (model.area() > 0f || !model.isUnknown()) {
                return model;
            }
            return entity == null ? BoxSurface.SOMEBODY : model.box(entity);
        }
        if (entity == null) {
            return BoxSurface.SOMEBODY;
        }
        // only the level's own pass is one whose places are the level's
        if (entity.level() != Minecraft.getInstance().level) {
            return BoxSurface.of(entity);
        }
        DrawnSurface drawn = DRAWN.computeIfAbsent(entity, DrawnSurface::new);
        drawn.wantedAt = levelNow;
        // Minecraft does not draw the body looked out of
        boolean unknown =
                drawn.isDrawn(levelNow) ? drawn.isUnknown() : catchingUp || FirstPersonBody.isLookedOutOf(entity);
        return unknown ? BoxSurface.of(entity) : drawn;
    }

    /**
     * How many times its own size what goes round the body {@code on} is, or its entity's, is drawn: by its surface, as a
     * thing twice as large round a body with four times as much of it would look lost, and the same thing too coarse.
     */
    public static float sizeOf(PrefabInstance on) {
        return sizeOf(of(on.host(), on));
    }

    static float sizeOf(BodySurface surface) {
        float of = surface.knownArea() / SurfaceAmount.PLAYER_AREA;
        return Mth.clamp((float) Math.sqrt(Math.sqrt(of)), 1f, LARGEST);
    }

    /** The way {@code executor}'s body faces {@code partialTicks} into the tick: level, 1 long. */
    public static void facing(@Nullable IEffectExecutor executor, float partialTicks, Vector3f dest) {
        Entity entity = executor == null ? null : executor.owner();
        if (entity != null) {
            facing(entity, partialTicks, dest);
            return;
        }
        dest.set(0f, 0f, -1f);
        if (executor instanceof PhotonFxExecutor ours && ours.tree() != null) {
            ours.tree().hostToWorld(new Matrix4f(), partialTicks, 0, 0, 0).transformDirection(dest);
        }
        level(dest);
    }

    static void facing(Entity entity, float partialTicks, Vector3f dest) {
        IESEntity.of(entity).esOrientation(partialTicks, new Quaternionf()).transform(dest.set(0f, 0f, 1f));
        level(dest);
    }

    private static void level(Vector3f dest) {
        dest.y = 0f;
        if (dest.lengthSquared() > 1e-6f) {
            dest.normalize();
        } else {
            dest.set(0f, 0f, -1f);
        }
    }

    /** Called for each object of an effect, each tick, before it gives off anything. */
    public static void tick(IFXObject object, IEffectExecutor executor) {
        BodyShape shape = BodyShape.of(object);
        if (shape != null) {
            shape.tick((ParticleEmitter) object, executor);
        }
    }

    /** Whether {@code executor} plays in the level, and not in an editor's preview. */
    static boolean isInLevel(IEffectExecutor executor) {
        return executor.getLevel() == Minecraft.getInstance().level;
    }

    /** Whether {@code executor} plays in the level as time goes there, and is not being caught up with. */
    static boolean isLive(IEffectExecutor executor) {
        return isInLevel(executor) && !catchingUp;
    }

    /** Another number each time {@link #of} may answer otherwise. */
    static int moment() {
        return moment;
    }

    /** Bodies have been posed anew since the last tick: an editor's playhead was dragged. */
    public static void posedAnew() {
        moment++;
    }

    /**
     * {@code executor}'s effect is about to be run through many ticks at once, to where it would have got to by now. No
     * frame comes between them, so its body is not waited for. {@link #endCatchUp} is to follow.
     */
    public static void beginCatchUp(IEffectExecutor executor) {
        posedAnew();
        catchingUp = true;
        PUT_OFF.removeIf(each -> {
            if (each.executor != executor) {
                return false;
            }
            each.begin(Math.max(0, each.from - levelNow));
            return true;
        });
    }

    public static void endCatchUp() {
        catchingUp = false;
    }

    /** An effect that is to begin at the level's tick {@code from}, and not before its body has been drawn. */
    private record PutOff(IEffectExecutor executor, Collection<IFXObject> objects, int from) {

        /** Whether it is waited for no longer: begun, or never going to be drawn by the look of it. */
        boolean begins() {
            int left = from - levelNow;
            if (left > 1) {
                return false;
            }
            // asked for from a tick ahead, to have been drawn in time
            boolean drawn = isReady(executor);
            if (left > 0 || (!drawn && left > -DrawnSurface.DRAWN_TICKS)) {
                return false;
            }
            begin(0);
            return true;
        }

        /** Has it begin in {@code delay} ticks, whatever is known of its body. */
        void begin(int delay) {
            if (executor instanceof PhotonFxExecutor ours) {
                ours.begins();
            }
            objects.forEach(each -> each.setDelay(delay));
        }
    }

    /**
     * The ticks to begin an effect of {@code objects} after, asked to begin after {@code delay} on {@code executor}'s
     * body. Longer when an emitter of it is to be on a surface that is not known before the body is drawn: it is then
     * begun from here, in the first tick after that. How many ticks go by between two frames is not known ahead.
     */
    public static int delayOf(Collection<IFXObject> objects, IEffectExecutor executor, int delay) {
        for (IFXObject object : objects) {
            if (BodyShape.of(object) != null) {
                if (!(of(executor) instanceof DrawnSurface) || (delay <= 0 && isReady(executor))) {
                    return delay;
                }
                PUT_OFF.add(new PutOff(executor, objects, levelNow + delay));
                return delay + DrawnSurface.DRAWN_TICKS + 1;
            }
        }
        return delay;
    }

    /** Whether there is nothing to wait for before particles are put on {@code executor}'s body. */
    static boolean isReady(IEffectExecutor executor) {
        return !(of(executor) instanceof DrawnSurface drawn) || drawn.isDrawn(levelNow) || isOutOfSight(executor);
    }

    /** Whether nothing of {@code executor}'s on its body would be seen: that is out of view, or it is not shown now. */
    static boolean isOutOfSight(@Nullable IEffectExecutor executor) {
        return isOutOfSight(executor, 0f);
    }

    /** As {@link #isOutOfSight(IEffectExecutor)}, of what is up to {@code beyond} blocks off the body. */
    static boolean isOutOfSight(@Nullable IEffectExecutor executor, float beyond) {
        Entity entity = executor == null ? null : executor.owner();
        Minecraft minecraft = Minecraft.getInstance();
        if (entity == null || entity.level() != minecraft.level) {
            return false;
        }
        if (!ClientFxPlayback.isSeen(entity)
                || (executor instanceof PhotonFxExecutor ours && !ours.isShownInThisPerspective())) {
            return true;
        }
        // none before the level's first frame
        Frustum frustum = minecraft.levelRenderer.getFrustum();
        return frustum != null && !entity.noCulling && !RenderBounds.isInView(entity, frustum, beyond);
    }

    /**
     * What the level's own pass is to draw {@code entity} into: {@code buffers}, or once a tick what also keeps its
     * faces, when an effect asks for them. {@link #kept} is to follow when it is not {@code buffers}.
     */
    public static MultiBufferSource keepFaces(Entity entity, MultiBufferSource buffers) {
        if (DRAWN.isEmpty() || IrisCompat.isShadowPass()) {
            return buffers;
        }
        DrawnSurface drawn = DRAWN.get(entity);
        return drawn == null || drawn.drawnAt == levelNow || drawn == buffers ? buffers : drawn.begin(buffers);
    }

    /** {@code entity} has been drawn, {@code x, y, z} from the camera, into what {@link #keepFaces} gave. */
    public static void kept(Entity entity, double x, double y, double z) {
        DrawnSurface drawn = DRAWN.get(entity);
        if (drawn != null) {
            drawn.end(x, y, z, levelNow);
        }
    }

    /** How many bodies' are kept: how one never let go of would be noticed. */
    public static int count() {
        return DRAWN.size() + MODELS.size();
    }

    /** Whether the level's effects tick: not while the game is paused or frozen. */
    private static boolean isLevelRunning() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level != null
                && !minecraft.isPaused()
                && minecraft.level.tickRateManager().runsNormally();
    }

    @SubscribeEvent
    public static void beforeClientTick(ClientTickEvent.Pre event) {
        if (!PUT_OFF.isEmpty() && isLevelRunning()) {
            PUT_OFF.removeIf(PutOff::begins);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        now++;
        moment++;
        if (!MODELS.isEmpty()) {
            MODELS.values().removeIf(model -> model.isDestroyed() || now - model.wantedAt > KEPT_TICKS);
        }
        boolean running = isLevelRunning();
        if (running) {
            levelNow++;
        }
        if (!DRAWN.isEmpty()) {
            DRAWN.entrySet()
                    .removeIf(each -> each.getKey().isRemoved() || levelNow - each.getValue().wantedAt > KEPT_TICKS);
        }
        SurfaceAmount.onClientTick(running);
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            DRAWN.clear();
            MODELS.clear();
            PUT_OFF.clear();
            BodyOutline.clear();
            SeenPixels.clear();
        }
    }

    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {}

        /** After a reload the textures are the same objects as before, with other pictures in them. */
        @SubscribeEvent
        public static void onReloadListeners(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) resources -> SeenPixels.clear());
        }
    }
}
