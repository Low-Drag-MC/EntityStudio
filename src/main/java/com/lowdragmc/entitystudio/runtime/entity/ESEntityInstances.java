package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabContext;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The live object trees, one per {@link ESMount}, kept alongside the entities that declare them.
 *
 * <p><b>Driven by the tick, never by the draw.</b> The previous version of this
 * was client-only and reached only from {@code StudioEntityRenderer.render}, which
 * meant an entity that had never been on screen had no tree, no components and no animation state
 * at all — and one that walked out of view stopped advancing, so its playheads and state machines
 * silently froze until it came back. That is survivable for a decoration and fatal for anything
 * whose components carry state the world depends on, which is every direction this is going.
 *
 * <p>Off to the side rather than on the entity, because {@code Entity} is a class we do not own and
 * a field on it would exist for every entity in the world to serve the few that carry anything.
 *
 * <p><b>Keyed per level, not per side.</b> Entity ids are only unique within a level, and
 * {@code LevelTickEvent.Post} fires once per {@code ServerLevel} per tick — so a table shared by
 * every dimension gets swept by whichever one ticked last, and every handle belonging to the others
 * is destroyed and rebuilt on the next tick, round the loop, forever.
 *
 * <p>Each inner map is touched only by the thread that owns its level, so the maps themselves need
 * no synchronisation; the outer one is concurrent because the client thread and the integrated
 * server thread both reach it.
 */
public final class ESEntityInstances {

    /** One entity's trees, plus what they were built from, so a changed mount set is noticed. */
    public static final class Handle {
        private final Map<String, PrefabInstance> instances = new LinkedHashMap<>();
        /** mount id -> the prefab reference its tree was built from. */
        private final Map<String, ResourceLocation> builtFrom =
                new LinkedHashMap<>();
        /** Ids whose prefab did not resolve, and how many ticks until the next attempt. */
        private final Map<String, Integer> retries = new LinkedHashMap<>();

        /**
         * When any of these trees was last <b>drawn</b>, on {@code System.nanoTime()}'s clock; 0 if
         * never.
         *
         * <p>The one thing a test can ask that only the renderer can answer. Everything else — the
         * position, the velocity, the pose the graph computed — is true of an entity nobody is
         * looking at, so a check built on any of it passes over a screenshot of an empty field.
         */
        private long lastDrawnNanos;

        /**
         * Messages that arrived for this entity and have not been applied yet — client side.
         *
         * <p><b>Held rather than applied on arrival, and that is what stops a delta channel needing
         * a round trip on every join.</b> Packets are handled before the entity tick, and the tree a
         * message addresses is built <i>by</i> the entity tick, so applying on arrival would find no
         * slots for anything that was told about in the same tick it appeared. Applied straight
         * after {@link #sync} instead, which is the same client tick — no latency, and the queue is
         * normally one entry long.
         *
         * <p>In order, because a delta is only meaningful after the ones before it. TCP guarantees
         * they arrive that way; this is only about not reordering them ourselves.
         *
         * <p>Here rather than in a table of its own, because this <i>is</i> the per-entity per-level
         * record and a second one keyed the same way would be a second thing to create, sweep and
         * forget. {@code ESStateSync} and {@code ESStateReceiver} own the meaning; the storage is
         * the handle's.
         */
        @Nullable
        private java.util.ArrayDeque<byte[]> inbox;

        /** Ticks before this copy may ask the server for its whole state again. */
        private int resyncCooldown;

        /**
         * The slot count this copy last asked about.
         *
         * <p>Asking again with the same tree would get the same answer and fail the same way — an
         * entity whose prefab this client does not have would otherwise ask for ever, three times a
         * minute, and never be able to use the reply. A tree that has since grown is a different
         * question and worth asking again.
         */
        private int resyncedShape = -1;

        public void receive(byte[] message) {
            if (inbox == null) {
                inbox = new java.util.ArrayDeque<>(2);
            }
            if (inbox.size() >= MAX_INBOX) {
                // further behind than any transient tree mismatch explains. Dropping the oldest
                // keeps the newest, and the slot that could not be applied will ask for a resync
                inbox.pollFirst();
            }
            inbox.addLast(message);
        }

        public byte @Nullable [] pollMessage() {
            return inbox == null ? null : inbox.pollFirst();
        }

        public boolean hasPendingMessages() {
            return inbox != null && !inbox.isEmpty();
        }

        /**
         * Lets the next request through even though the tree has not changed.
         *
         * <p>The once-per-shape rule exists to stop an entity whose prefab this side does not have
         * from asking for ever. A component that has just stopped refusing broadcasts is the other
         * case: the tree is fine and the reply is genuinely useful.
         */
        public void forgetResyncedShape() {
            resyncedShape = -1;
        }

        /** Whether this copy may ask for a full snapshot now, starting the cooldown if it may. */
        public boolean requestResync() {
            if (resyncCooldown > 0 || resyncedShape == replicating.size()) {
                return false;
            }
            resyncedShape = replicating.size();
            resyncCooldown = RESYNC_COOLDOWN_TICKS;
            return true;
        }

        private Handle() {
        }

        /**
         * The replicating components of every tree, in slot order — rebuilt only when a tree is.
         *
         * <p>The trees are dozens of objects and two of them replicate anything, so deriving this
         * every tick was <b>2.26 µs per entity</b> — 3.9 ms of server tick at seventeen hundred
         * entities, spent walking bones to discover the same two components. The set only changes
         * when a mount is added, removed or repointed, which is exactly when {@link #sync} rebuilds
         * a tree.
         *
         * <p>Built in mount order, which is what makes it the slot order too: this list <i>is</i> the
         * addressing scheme {@code ESStateBlob} writes against.
         */
        private java.util.List<com.lowdragmc.entitystudio.runtime.prefab.ESComponent> replicating =
                java.util.List.of();

        /** The summed {@link ESObject#structureEpoch()} the slot list was built against. */
        private int builtShape = -1;

        /**
         * A fingerprint of the slot list's component types, in slot order.
         *
         * <p><b>Two sides that disagree about the tree must not exchange deltas.</b> A slot is a
         * position, and the two sides are allowed to differ for a tick — a mount arrives, a nested
         * prefab expands — during which the server's slot 0 and the client's slot 0 can be different
         * components. The frame length stops that from corrupting the slots <i>after</i> it; nothing
         * stopped the mask being interpreted against the wrong schema and one component's bytes
         * being decoded into another's. A full snapshot carries a per-slot schema digest and is
         * safe; a delta carries this instead, which is two bytes for the whole entity.
         *
         * <p>Built from {@code type()} rather than from a counter, because it has to mean the same
         * thing on both sides: a counter of local mutations does not (the server retries a prefab
         * the client already has, and the two diverge for ever).
         */
        private short shapeHash;

        public short shapeHash() {
            return shapeHash;
        }

        /**
         * One field mask per slot, reused every tick — server side.
         *
         * <p>Sized with the slot list rather than allocated per publish, because "which fields
         * changed" is computed for every entity that declared a change, every tick it declares one.
         */
        private long[] masks = new long[0];

        public java.util.List<com.lowdragmc.entitystudio.runtime.prefab.ESComponent> replicating() {
            return replicating;
        }

        /** Scratch parallel to {@link #replicating()}. The caller fills it and reads it back. */
        public long[] masks() {
            return masks;
        }

        /**
         * Whether any component on any of these trees has declared a change.
         *
         * <p>Walked straight over the instance map with plain loops: no mount lookup, no attachment
         * read, no visitor, no allocation. This runs for every entity carrying anything every server
         * tick, and going through {@code ESStateBlob.walk} instead — which resolves the mount list
         * and then looks each instance up by id — measured at <b>3 µs per entity</b>, which is most
         * of what the change detection was supposed to save.
         *
         * <p>Order does not matter here, which is why this may use the map: "did anything change" is
         * not "which slot changed".
         */
        public boolean anyStateDirty() {
            for (int i = 0; i < replicating.size(); i++) {
                if (replicating.get(i).isStateDirty()) {
                    return true;
                }
            }
            return false;
        }

        /** Re-derives the slot list. Called only when the set of trees changed. */
        private void rebuildSlots(ESMounts mounts) {
            var slots = new ArrayList<com.lowdragmc.entitystudio.runtime.prefab.ESComponent>(2);
            for (ESMount mount : mounts.mounts()) {
                PrefabInstance instance = instances.get(mount.id());
                if (instance != null) {
                    collectSlots(instance.root(), slots);
                }
            }
            replicating = slots.isEmpty() ? java.util.List.of() : slots;
            if (masks.length != replicating.size()) {
                masks = new long[replicating.size()];
            }
            int rolling = 17;
            for (int i = 0; i < replicating.size(); i++) {
                rolling = rolling * 31 + replicating.get(i).type().hashCode();
            }
            shapeHash = (short) (rolling ^ (rolling >>> 16));
        }

        private static void collectSlots(com.lowdragmc.entitystudio.runtime.prefab.ESObject object,
                                         List<com.lowdragmc.entitystudio.runtime.prefab.ESComponent> into) {
            for (var component : object.components()) {
                if (component.replicatesState()) {
                    into.add(component);
                }
            }
            for (var child : object.childObjects()) {
                collectSlots(child, into);
            }
        }

        public void noteDrawn() {
            lastDrawnNanos = System.nanoTime();
        }

        public long lastDrawnNanos() {
            return lastDrawnNanos;
        }



        @Nullable
        public PrefabInstance instance(String mountId) {
            return instances.get(mountId);
        }

        public boolean isEmpty() {
            return instances.isEmpty();
        }

        /** Every live tree, in mount order — what a renderer walks. */
        public List<PrefabInstance> all() {
            return new ArrayList<>(instances.values());
        }

        /**
         * Brings the trees in line with what the entity currently declares, then ticks them.
         *
         * <p>Both halves are here because they have to happen in this order and on the same
         * schedule: a mount that arrived this tick should be running by the end of it.
         */
        void sync(Entity entity, ESMounts mounts) {
            int before = instances.size();
            boolean changed = instances.keySet().removeIf(id -> mounts.find(id) == null);
            builtFrom.keySet().removeIf(id -> mounts.find(id) == null);
            retries.keySet().removeIf(id -> mounts.find(id) == null);

            for (ESMount mount : mounts.mounts()) {
                ResourceLocation had = builtFrom.get(mount.id());
                if (had != null && had.equals(mount.prefab())) {
                    continue;   // already built from exactly this reference
                }
                if (had != null) {
                    instances.remove(mount.id());   // repointed at a different prefab
                    retries.remove(mount.id());
                    changed = true;
                }
                // Both sides build the tree (doc 17 §3'): it is entity data, and a component's
                // replicated state cannot be addressed if the two sides disagree about what is in
                // it. What differs is the library behind PrefabContext.forEntity — the server's
                // answers structure and refuses geometry (ServerPrefabAssets) — and what each side
                // then does with a component, which is declared where that side lives.
                //
                // a prefab this side does not have is a permanent condition, not a transient
                // one — retry, but on a cooldown, or every miss re-reads the library every tick
                Integer wait = retries.get(mount.id());
                if (wait != null && wait > 0) {
                    retries.put(mount.id(), wait - 1);
                    continue;
                }
                // its own context, carrying the entity: a movement component has to know what it moves
                PrefabInstance built = PrefabInstance.create(mount.prefab(),
                        PrefabContext.forEntity(entity, () -> controls(entity, mount.id())));
                if (built == null) {
                    retries.put(mount.id(), RETRY_TICKS);
                    continue;
                }
                retries.remove(mount.id());
                builtFrom.put(mount.id(), mount.prefab());
                instances.put(mount.id(), built);
                changed = true;
            }
            if (changed || instances.size() != before) {
                rebuildSlots(mounts);
            }

            for (PrefabInstance instance : instances.values()) {
                instance.updateTick();
            }

            // AFTER the pump, and that is the whole point: a nested prefab expands inside
            // PrefabInstanceComponent.updateTick, so a tree gains objects — and possibly replicating
            // components — on a tick long after it was instantiated. Rebuilding only when the set of
            // trees changed would leave those components without a slot for ever, silently.
            int shape = 0;
            for (PrefabInstance instance : instances.values()) {
                shape += instance.root().structureEpoch();
            }
            if (shape != builtShape) {
                builtShape = shape;
                rebuildSlots(mounts);
            }
            if (resyncCooldown > 0) {
                resyncCooldown--;
            }
        }
    }

    /**
     * Whether the mount named {@code id} currently lets its tree write to {@code entity}.
     *
     * <p>Read live, every time a component asks — which is why {@code PrefabContext} takes a
     * supplier. Flags can change on a mount without its prefab changing, and {@link Handle#sync}
     * rebuilds a tree only when the <b>prefab</b> changes, so anything that froze this at build time
     * would go on answering with the flags the mount had when it was first seen. See
     * {@code MovementComponent.refreshOwnership} for what that cost.
     */
    private static boolean controls(Entity entity, String mountId) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        ESMount mount = mounts == null ? null : mounts.find(mountId);
        return mount != null && mount.controls();
    }

    private static final int RETRY_TICKS = 60;

    /**
     * How many unapplied messages one entity may hold before the oldest is dropped.
     *
     * <p>The queue exists to bridge the gap between a message arriving and this side's tree being
     * built, which is a tick or two. Anything longer is a tree that is not coming — an asset this
     * side does not have — and holding a growing pile of deltas for it would be a leak that looks
     * like a memory bug rather than the missing prefab it is.
     */
    private static final int MAX_INBOX = 8;

    /** Ticks between one entity's requests for its whole state, so a stuck copy is not a flood. */
    private static final int RESYNC_COOLDOWN_TICKS = 20;

    /** One table per level. Identity-keyed: a reloaded level is a different level. */
    private static final Map<Level, Map<Integer, Handle>> HANDLES = new ConcurrentHashMap<>();

    private ESEntityInstances() {
    }

    private static Map<Integer, Handle> table(Entity entity) {
        return HANDLES.computeIfAbsent(entity.level(), level -> new LinkedHashMap<>());
    }

    /**
     * Advances one entity's trees. Called from the entity tick, on whichever side is running it.
     *
     * <p>Entities that carry nothing cost one map lookup on the attachment and return — which is
     * every entity in the world, so it has to stay that cheap.
     */
    @Nullable
    public static Handle tick(Entity entity) {
        // getExistingDataOrNull, not getData: the latter writes and syncs on a miss (see IESEntity)
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        Map<Integer, Handle> table = table(entity);
        if (mounts == null || mounts.isEmpty()) {
            Handle existing = table.get(entity.getId());
            if (existing != null && existing.hasPendingMessages()) {
                // state arrived before the mount list did. Dropping the handle here would throw the
                // message away silently and leave this copy stale about everything in it
                return existing;
            }
            table.remove(entity.getId());   // it used to carry something and no longer does
            return null;
        }
        Handle handle = table.computeIfAbsent(entity.getId(), id -> new Handle());
        handle.sync(entity, mounts);
        return handle;
    }

    @Nullable
    public static Handle handle(Entity entity) {
        return table(entity).get(entity.getId());
    }

    /**
     * The handle, made if there is not one — for state that arrived before the tick that would have
     * created it. Nothing else should use this: a handle exists because an entity carries a mount.
     */
    public static Handle handleForIncomingState(Entity entity) {
        return table(entity).computeIfAbsent(entity.getId(), id -> new Handle());
    }


    /**
     * Whether this entity has trees that still need tearing down.
     *
     * <p>The tick guard needs this as well as "does it declare anything": removing the last mount
     * leaves an entity with no content and a live tree, and only a tick can free it.
     */
    public static boolean isTracked(Entity entity) {
        Map<Integer, Handle> table = HANDLES.get(entity.level());
        return table != null && table.containsKey(entity.getId());
    }

    /**
     * The mover describing this entity's movement, or {@code null} when nothing attached to it has
     * one.
     *
     * <p><b>The only route to an entity's mover.</b> A movement component lives on a prefab, like
     * every other component; an entity has one because something attached a prefab that carries one.
     * There is no field on any entity class holding a mover — there was, on {@code StudioEntity},
     * and it made "which entity types can move" a question about our class hierarchy instead of a
     * question about what somebody attached.
     *
     * <p><b>Driving trees first.</b> Two prefabs on one entity can both carry a mover — a boss and a
     * pair of wings — and only the ones attached with a policy that
     * {@code ESMountFlags.CONTROL} are describing the entity's own movement.
     * The other kind is describing itself. Within a rank it is mount order, so the answer is a
     * property of what was attached rather than of iteration.
     *
     * <p><b>Searches downward</b> ({@code getComponentInChildren}), which is the opposite direction
     * from how an Animation Blueprint resolves the mover it is about ({@code getComponentInParent},
     * from its own object). That is deliberate and the two are allowed to differ on a deep tree —
     * see {@link com.lowdragmc.entitystudio.runtime.prefab.ESObject#getComponentInParent}. This one
     * is asked by something holding a whole tree; that one is asked by something inside it.
     */
    @Nullable
    public static MovementComponent mover(Entity entity) {
        return find(entity, MovementComponent.class);
    }

    /**
     * The mover that is <b>in charge of</b> this entity, or null when nothing is.
     *
     * <p>Different question from {@link #mover}, and the difference is the point. That one answers
     * "what is this entity's movement like" and falls back to an observing mover when there is no
     * driving one, because a pair of wings on a pig can describe the pig perfectly well. This one
     * answers "what may be steered", which nothing observing ever is — a keyboard must not end up
     * driving a wing.
     *
     * <p>Decided from the <b>mount policy</b> rather than from the mover, so the answer is available
     * before the mover has ever ticked. {@code MovementComponent.ownsTarget()} says the same thing
     * afterwards, and a gate that used it would let vanilla move the body for the one tick before
     * the first simulation.
     */
    @Nullable
    public static MovementComponent drivingMover(Entity entity) {
        Handle handle = handle(entity);
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (handle == null || mounts == null) {
            return null;
        }
        for (var entry : handle.instances.entrySet()) {
            ESMount mount = mounts.find(entry.getKey());
            if (mount == null || !mount.controls()) {
                continue;
            }
            MovementComponent found = entry.getValue().root()
                    .getComponentInChildren(MovementComponent.class);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * A component of {@code type} on one of this entity's trees, driving trees first.
     *
     * <p>The general form {@link #mover} is a special case of. Same ranking, and for the same
     * reason: two prefabs on one entity can both carry the same kind of component, and the one
     * attached with {@code ESMountFlags.CONTROL} is the one
     * describing the entity rather than describing itself.
     */
    @Nullable
    public static <T> T find(Entity entity, Class<T> type) {
        Handle handle = handle(entity);
        if (handle == null) {
            return null;
        }
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        T observer = null;
        for (var entry : handle.instances.entrySet()) {
            T found = entry.getValue().root().getComponentInChildren(type);
            if (found == null) {
                continue;
            }
            ESMount mount = mounts == null ? null : mounts.find(entry.getKey());
            if (mount != null && mount.controls()) {
                return found;
            }
            if (observer == null) {
                observer = found;
            }
        }
        return observer;
    }

    @Nullable
    public static PrefabInstance instance(Entity entity, String mountId) {
        Handle handle = handle(entity);
        return handle == null ? null : handle.instance(mountId);
    }

    /** Nothing else frees these when an entity despawns, so a level tick sweeps them. */
    public static void prune(Level level) {
        Map<Integer, Handle> table = HANDLES.get(level);
        if (table == null) {
            return;
        }
        Iterator<Map.Entry<Integer, Handle>> it = table.entrySet().iterator();
        while (it.hasNext()) {
            if (level.getEntity(it.next().getKey()) == null) {
                it.remove();
            }
        }
    }

    /** Everything a level held, dropped when it unloads. */
    public static void forget(Level level) {
        HANDLES.remove(level);
    }

    /** Live handle count for one level — one per entity carrying anything. Used by the tests. */
    public static int activeCount(Level level) {
        Map<Integer, Handle> table = HANDLES.get(level);
        return table == null ? 0 : table.size();
    }

    public static void clear() {
        HANDLES.clear();
    }
}
