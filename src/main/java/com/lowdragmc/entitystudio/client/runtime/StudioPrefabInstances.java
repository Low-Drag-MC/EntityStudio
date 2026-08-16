package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.client.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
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
        /** Position at the start of the current velocity window — see {@link #derive}. */
        private double windowX, windowY, windowZ;
        private float windowTime;
        private boolean hasWindow;
        private float velocityX, velocityY, velocityZ;
        private float smoothedSpeed;
        /** The entity this handle is animating, for {@link Host}. */
        @Nullable
        private StudioEntity hostEntity;
        private final Host host = new Host();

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
            this.hostEntity = entity;
            if (blueprint != null && blueprint.instance() != null) {
                blueprint.instance().setHost(host);
            }
            AnimContext context = blueprint == null ? null : blueprint.animContext();
            if (context != null) {
                derive(entity, dt, context);
                entity.mergeAuthoredInto(context);
            }
            instance.updateFrame(partialTicks);
            if (structureChanged) {
                // an attachment's own content only exists after that tick — the nested prefab
                // expands inside its component's update — so state addressed at an object the
                // attachment brought with it has nobody to land on until now
                instance.applyComponentState(entity.componentState());
            }
            StudioProfiler.endEval();
        }

        /**
         * How long a window position deltas are accumulated over before they become a velocity.
         *
         * <p>A client entity does not move smoothly: the server sends its position every couple of
         * ticks and the client applies it in one step, so the per-frame delta is a run of zeros
         * punctuated by a jump. Differencing that per frame measures the packet rate, not the
         * speed — it was reading 0.5 for an entity genuinely moving at 4 blocks/s. Accumulating
         * over a window longer than the packet interval turns it back into a velocity.
         */
        private static final float VELOCITY_WINDOW = 0.25f;

        /**
         * Fills the derived half of the context from the entity's own state (doc 16 §2.2).
         *
         * <p>These are recomputed locally every frame instead of being replicated: every client
         * already has the position and rotation they come from, so sending them would spend
         * bandwidth to create a second source of truth that can disagree with the first.
         */
        private void derive(StudioEntity entity, float dt, AnimContext context) {
            if (!hasWindow) {
                windowX = entity.getX();
                windowY = entity.getY();
                windowZ = entity.getZ();
                windowTime = 0f;
                hasWindow = true;
            }
            windowTime += dt;
            if (windowTime >= VELOCITY_WINDOW) {
                velocityX = (float) ((entity.getX() - windowX) / windowTime);
                velocityY = (float) ((entity.getY() - windowY) / windowTime);
                velocityZ = (float) ((entity.getZ() - windowZ) / windowTime);
                windowX = entity.getX();
                windowY = entity.getY();
                windowZ = entity.getZ();
                windowTime = 0f;
            }

            double horizontal = Math.sqrt(velocityX * velocityX + velocityZ * velocityZ);
            // and a low-pass on top, so the step between windows does not reach the blend as a step
            smoothedSpeed += ((float) horizontal - smoothedSpeed) * Math.min(1f, dt * 8f);

            context.setFloat(AnimContext.SPEED, smoothedSpeed);
            context.setFloat(AnimContext.VERTICAL_SPEED, velocityY);
            context.setBool(AnimContext.GROUNDED, entity.onGround());
            context.setBool(AnimContext.FALLING, !entity.onGround() && velocityY < -0.1f);
            context.setBool(AnimContext.IN_WATER, entity.isInWater());

            // Direction / SpeedForward / SpeedRight used to be computed here, in Java, and pushed
            // into fixed slots. They are pure functions of the velocity and the facing, both of
            // which the graph can now ask for (es.velocity / es.yaw), so deriving them for
            // everybody was deciding on everybody's behalf which questions may be asked. An author
            // who wants them writes them in the Event Graph — doc 14 §6.
        }

        /** What a running graph may ask about this entity — see {@code AnimHost}. */
        private final class Host implements com.lowdragmc.entitystudio.runtime.animation.AnimHost {
            @Override
            public org.joml.Vector3f velocity() {
                return new org.joml.Vector3f(velocityX, velocityY, velocityZ);
            }

            @Override
            public float yaw() {
                return hostEntity == null ? 0f : hostEntity.getYRot();
            }

            @Override
            public boolean grounded() {
                return hostEntity != null && hostEntity.onGround();
            }

            @Override
            public org.joml.Vector3f position() {
                return hostEntity == null ? new org.joml.Vector3f()
                        : new org.joml.Vector3f((float) hostEntity.getX(), (float) hostEntity.getY(),
                                (float) hostEntity.getZ());
            }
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
        PrefabInstance instance = PrefabInstance.create(entity.prefabRef(), PrefabContext.WORLD);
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
    public static int activeCount() {
        return HANDLES.size();
    }

    @Nullable
    public static Handle peek(int entityId) {
        return HANDLES.get(entityId);
    }

}
