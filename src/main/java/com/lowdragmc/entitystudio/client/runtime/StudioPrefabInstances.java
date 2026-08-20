package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabContext;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * One live {@link PrefabInstance} per visible {@link StudioEntity}, plus the derivation of that
 * entity's {@link AnimContext} (design doc 16 §2.1, doc 17 D1).
 *
 * <p>Client-side and per-entity by nature, so it lives beside the renderer rather than on the
 * entity: an entity object exists on the server too, where none of this may.
 *
 * <p>Animators and skin palettes live inside the prefab's own components, so this only has to
 * keep one tree per entity, feed it the context, and tick it.
 */
public final class StudioPrefabInstances {

    public static final class Handle {
        private final PrefabInstance instance;
        private long lastNanos;
        /** What the graph asks about the entity — movement first-hand, or observed if it has none. */
        @Nullable
        private EntityAnimHost host;

        private Handle(PrefabInstance instance) {
            this.instance = instance;
        }

        public PrefabInstance instance() {
            return instance;
        }

        public ESObject root() {
            return instance.root();
        }

        /** The tree's pose source, when it has one — what the autotest reads joint matrices from. */
        @Nullable
        public IPoseSource poseSource() {
            return instance.root().findPoseSource();
        }

        /**
         * When this tree was last <b>drawn</b>, on {@code System.nanoTime()}'s clock. 0 if never.
         *
         * <p>The one thing a scenario can ask that only the renderer can answer. Everything else
         * available to a test — position, velocity, mode, the pose the graph computed — is true of an
         * entity nobody is looking at, so a check built on any of it passes over a screenshot of an
         * empty field. This does not: it is written by {@link #updateForFrame} and by nothing else.
         */
        public long lastDrawnNanos() {
            return lastNanos;
        }

        /**
         * Applies the replicated tiers, derives the context, and advances by real elapsed time.
         *
         * <p>Time comes from the wall clock rather than from {@code partialTicks}: animation runs
         * on the render frame while gameplay runs on the tick (doc 16 §3.2), and a value that wraps
         * 0→1 twenty times a second is not a duration.
         */
        public void updateForFrame(StudioEntity entity, float partialTicks) {
            boolean structureChanged = instance.applyStructure(entity.structure());
            instance.applyComponentState(entity.componentState());

            long now = System.nanoTime();
            float dt = lastNanos == 0 ? 0f : (now - lastNanos) / 1_000_000_000f;
            lastNanos = now;
            dt = Mth.clamp(dt, 0f, 0.25f);   // a stalled frame must not teleport the playhead

            StudioProfiler.beginEval();
            AnimationBlueprintComponent blueprint =
                    instance.root().getComponentInParent(AnimationBlueprintComponent.class);
            if (host == null || host.entity() != entity) {
                host = new EntityAnimHost(entity);
            }
            host.update(dt);
            if (blueprint != null && blueprint.instance() != null) {
                blueprint.instance().setHost(host);
            }
            AnimContext context = blueprint == null ? null : blueprint.animContext();
            if (context != null) {
                host.derive(context);
                entity.mergeAuthoredInto(context);
            }
            com.lowdragmc.entitystudio.client.prefab.PrefabAnimators.updateSubtree(instance.root(), partialTicks);
            if (structureChanged) {
                // an attachment's own content only exists after that tick — the nested prefab
                // expands inside its component's update — so state addressed at an object the
                // attachment brought with it has nobody to land on until now
                instance.applyComponentState(entity.componentState());
            }
            StudioProfiler.endEval();
        }

    }

    private static final Map<Integer, Handle> HANDLES = new HashMap<>();
    /** Entities whose prefab did not resolve, and the frame count until the next attempt. */
    private static final Map<Integer, Integer> RETRIES = new HashMap<>();
    private static final int RETRY_FRAMES = 60;

    private StudioPrefabInstances() {
    }

    /**
     * The instance for this entity, created on first sight. Null while the prefab does not resolve
     * — a client that does not have the asset installed simply draws nothing (doc 16 §4.1).
     */
    @Nullable
    public static Handle of(StudioEntity entity) {
        Handle existing = HANDLES.get(entity.getId());
        if (existing != null) {
            return existing;
        }
        // an unresolved prefab must not re-read the library every frame for every entity: the
        // asset may simply not be installed on this client, and that is a permanent condition
        Integer wait = RETRIES.get(entity.getId());
        if (wait != null && wait > 0) {
            RETRIES.put(entity.getId(), wait - 1);
            return null;
        }
        PrefabInstance instance = PrefabInstance.create(entity.prefabRef(), PrefabContext.forEntity(entity));
        if (instance == null) {
            RETRIES.put(entity.getId(), RETRY_FRAMES);
            return null;
        }
        RETRIES.remove(entity.getId());
        Handle handle = new Handle(instance);
        HANDLES.put(entity.getId(), handle);
        return handle;
    }

    /** Drops instances whose entity is gone. Called on client tick. */
    public static void pruneRemoved() {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            HANDLES.clear();
            RETRIES.clear();
            return;
        }
        RETRIES.keySet().removeIf(id -> !(level.getEntity(id) instanceof StudioEntity));
        Iterator<Map.Entry<Integer, Handle>> it = HANDLES.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!(level.getEntity(entry.getKey()) instanceof StudioEntity)) {
                it.remove();   // the GPU buffers are shared and outlive any one entity
            }
        }
    }

    /** Live instance count — one per entity with a resolved prefab. Used by the autotest harness. */
    /**
     * Advances every live instance by one tick.
     *
     * <p>Separate from {@link Handle#updateForFrame}, and the reason is a bug this table had from
     * the start: it was driven <b>only</b> by the renderer, so an entity's structure — a nested
     * prefab expanding, a reference resolving — happened if and only if somebody was looking at it.
     * That was invisible while structure also ran on the frame; it stopped being invisible when
     * structure moved to the tick, where it belongs.
     */
    public static void tickAll() {
        for (Handle handle : HANDLES.values()) {
            PrefabInstance instance = handle.instance();
            if (instance != null) {
                instance.updateTick();
            }
            if (handle.host != null) {
                // the estimator samples position, and position changes on the tick. Driving it from
                // the frame was what forced it to average over a quarter of a second to see anything
                handle.host.updateOnTick();
            }
        }
    }

    public static int activeCount() {
        return HANDLES.size();
    }

    @Nullable
    public static Handle peek(int entityId) {
        return HANDLES.get(entityId);
    }

}
