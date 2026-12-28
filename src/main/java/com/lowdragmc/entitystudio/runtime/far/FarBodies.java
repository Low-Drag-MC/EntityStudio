package com.lowdragmc.entitystudio.runtime.far;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.mixin.ServerLevelEntitiesAccessor;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.ESStatePayload;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.MountStates;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A server level's bodies seen from further than Minecraft sends them ({@link VisibleDistance}, doc 99 §2.3), and which
 * player sees which. Saved with the level.
 *
 * <p>A player near enough whom Minecraft does not send a body is told what it is and where ({@link FarBodiesPayload}).
 * While the body is in the level the player is then one of its watchers ({@link ESStateSync#watchers}): its components'
 * state and its remote calls go to them as to those nearby, so a far body moves and plays as a near one does and going
 * from one to the other changes nothing.
 *
 * <p>A body that leaves with its chunk is kept as it was: its save data, and what is told of it made from that. After a
 * restart the latter is made when somebody first is near enough, off trees built for it alone
 * ({@link ESLevelRuntime#readAside}); the bytes themselves are not saved, as they hold numbers a registry or a prefab
 * gives out anew. It is forgotten once its chunk is back without it.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class FarBodies extends SavedData {

    public static final String ID = "es_far_bodies";

    private static final Factory<FarBodies> FACTORY = new Factory<>(FarBodies::new, FarBodies::load);

    /** Ticks between two looks at one body: whether it is still there, what it looks like, who sees it. */
    static final int LOOK_PERIOD = 10;

    /** Ticks between two of where a body is. */
    private static final int MOTION_PERIOD = 2;

    /** How much further off a body is lost from sight than it comes into it, so one at the edge does not come and go. */
    private static final double MARGIN = 16;

    /** Minecraft sends every body in view at least this far, two chunks: one seen no further is not of these. */
    private static final float SENT_ANYWAY = 32f;

    /**
     * Whether one seen from {@code distance} may be seen with its chunk away. The chunks nearer than this are loaded
     * round every player: what is kept and saved of one seen no further would be for nobody.
     */
    private static boolean isSeenAway(ServerLevel level, float distance) {
        int loaded = (level.getServer().getPlayerList().getViewDistance() - 1) * 16;
        return distance > Math.max(SENT_ANYWAY, loaded);
    }

    /** Of each tick, for making ready what was saved. One is made whatever it takes. */
    private static final long READY_NANOS = 2_000_000L;

    private static final class Far {
        final UUID id;
        /** How far away it is seen, before the server's limit. */
        float distance;

        double x, y, z;
        /** How far its box goes from its middle: a body is seen as far off as the nearest of it is. */
        double size;
        /** The chunk it is saved with, its vehicle's when it rides one. */
        long chunk;

        int sky, block;

        @Nullable
        FarBodyWire.Ride ride;

        @Nullable
        Entity entity;

        /**
         * Its save data while it is told of as it was: it is away, or back and its trees still have their prefabs' values
         * ({@link MountStates}). Null while it is told of as it is.
         */
        @Nullable
        CompoundTag saved;

        /** What is told of it is still to be made from {@link #saved}. */
        boolean unread;

        /** It was among those the level was last saved or read with. */
        boolean isInFile;

        /**
         * What is told of it, each replaced when it changes; null before somebody sees it, and while it cannot be read,
         * its prefab missing or another mod's part of it gone.
         */
        byte @Nullable [] look;

        byte @Nullable [] state;
        byte @Nullable [] motion;

        /** The mounts {@link #look} was made with. */
        @Nullable
        ESMounts mounts;

        /** The {@link #clock} it was made at. */
        int lookedAt = -1;

        /** Who sees it from afar and is told its state as it changes: nobody while it is told of as it was. */
        final List<ServerPlayer> watching = new ArrayList<>(0);

        Far(UUID id) {
            this.id = id;
        }

        boolean isLive() {
            return entity != null && saved == null;
        }

        /** Whether it is saved with the level. */
        boolean isKept() {
            return !isLive() || isSeenAway((ServerLevel) entity.level(), distance);
        }

        int entityId() {
            return isLive() ? entity.getId() : FarBodiesPayload.Body.NOT_LOADED;
        }
    }

    /** What a player was told of one body last. */
    private record Told(int entityId, byte[] look, byte @Nullable [] state, byte[] motion) {}

    private static final class View {
        final Map<UUID, Told> told = new HashMap<>();
        /** Nothing was sent yet: the player's client may still hold what a life before this one was told. */
        boolean fresh = true;

        final Set<UUID> gone = new LinkedHashSet<>();
        final List<FarBodiesPayload.Body> bodies = new ArrayList<>();
        int bytes;
        /** Those told of for the first time with this: their whole state goes after it. */
        final List<Far> begun = new ArrayList<>();
    }

    private final Map<UUID, Far> bodies = new HashMap<>();
    private final Map<ServerPlayer, View> views = new HashMap<>();

    /** Those given a distance to be seen from since the last tick. Weakly held: one may be of a tree built aside. */
    private final List<WeakReference<Entity>> arrived = new ArrayList<>();

    /** Its own count: the game's time stands still in a frozen level, where players go on walking. */
    private int clock;

    private FarBodies() {}

    @Nullable
    private static FarBodies existing(ServerLevel level) {
        return level.getDataStorage().get(FACTORY, ID);
    }

    // ---- what the rest of the mod calls ----

    /** {@code entity} has a prefab that may have it seen from afar, or one that says so anew. */
    public static void arrived(Entity entity) {
        if (entity.level() instanceof ServerLevel level) {
            level.getDataStorage().computeIfAbsent(FACTORY, ID).arrived.add(new WeakReference<>(entity));
        }
    }

    /** Who sees {@code entity} from afar and is told its state as it changes. */
    public static List<ServerPlayer> watching(ServerLevel level, Entity entity) {
        FarBodies all = existing(level);
        Far far = all == null || all.bodies.isEmpty() ? null : all.bodies.get(entity.getUUID());
        return far == null || far.entity != entity ? List.of() : far.watching;
    }

    /** Once per level tick, after the tick's state was sent. */
    public static void tick(Level level) {
        if (level instanceof ServerLevel server) {
            FarBodies all = existing(server);
            if (all != null) {
                all.tick(server);
            }
        }
    }

    /** {@code entity} is leaving {@code level}, ended or not, its trees still on it. */
    public static void left(Level level, Entity entity) {
        FarBodies all = level instanceof ServerLevel server ? existing(server) : null;
        if (all == null) {
            return;
        }
        if (entity instanceof ServerPlayer player) {
            all.views.remove(player);
            for (Far far : all.bodies.values()) {
                far.watching.remove(player);
            }
        }
        Far far = all.bodies.get(entity.getUUID());
        if (far != null) {
            all.left(far, entity);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        FarBodies all = event.getTarget().level() instanceof ServerLevel level ? existing(level) : null;
        Far far = all == null ? null : all.bodies.get(event.getTarget().getUUID());
        if (far != null && event.getEntity() instanceof ServerPlayer player) {
            all.stop(player, far);
        }
    }

    /**
     * What {@code player}, whom Minecraft sends {@code entity} no longer, is sent in place of its {@code removal}: that,
     * and what they are told of it from afar, if they see it.
     */
    public static Packet<?> withRemoval(ServerPlayer player, Entity entity, Packet<?> removal) {
        FarBodies all = entity.level() instanceof ServerLevel level && !entity.isRemoved() ? existing(level) : null;
        Far far = all == null ? null : all.bodies.get(entity.getUUID());
        if (far == null || player.isRemoved() || player.level() != entity.level()) {
            return removal;
        }
        if (far.isLive()) {
            place(far, entity);
        }
        all.look((ServerLevel) entity.level(), player, far);
        View view = all.views.get(player);
        return view == null ? removal : ESPackets.together(player, removal, all.take(player, view));
    }

    // ---- the tick ----

    private void tick(ServerLevel level) {
        takeArrived(level);
        if (bodies.isEmpty() && views.isEmpty()) {
            return;
        }
        clock++;
        long deadline = System.nanoTime() + READY_NANOS;
        boolean readied = false;
        for (Iterator<Far> all = bodies.values().iterator(); all.hasNext(); ) {
            Far far = all.next();
            boolean due = Math.floorMod(far.id.hashCode() + clock, LOOK_PERIOD) == 0
                    // at once: what it is told of next is about the trees of its mounts as they are now
                    || !far.watching.isEmpty() && far.mounts != ESMounts.of(far.entity);
            if (!due) {
                if (clock % MOTION_PERIOD == 0 && !far.watching.isEmpty()) {
                    move(far);
                }
                continue;
            }
            if (!refresh(level, far)) {
                all.remove();
                setDirty();
                tellGone(far);
                continue;
            }
            for (ServerPlayer player : level.players()) {
                // one near enough whom Minecraft still sends it too: nothing of it is missing when that stops
                if (far.unread && isNear(player, far, false) && !(readied && System.nanoTime() > deadline)) {
                    readied = true;
                    if (!makeReady(level, far)) {
                        all.remove();
                        setDirty();
                        tellGone(far);
                        break;
                    }
                }
                look(level, player, far);
            }
        }
        for (Map.Entry<ServerPlayer, View> each : views.entrySet()) {
            flush(each.getKey(), each.getValue());
        }
    }

    private void takeArrived(ServerLevel level) {
        for (int i = 0; i < arrived.size(); i++) {
            Entity entity = arrived.get(i).get();
            if (entity != null && !entity.isRemoved() && entity.level() == level) {
                if (level.getEntity(entity.getId()) != entity) {
                    continue; // in a chunk not up yet: looked at again
                }
                if (!bodies.containsKey(entity.getUUID())) {
                    Far far = new Far(entity.getUUID());
                    if (begin(level, far, entity)) {
                        bodies.put(far.id, far);
                        if (far.isKept()) {
                            setDirty();
                        }
                    }
                }
            }
            arrived.remove(i--);
        }
    }

    /** @return false when it is not seen from afar after all */
    private boolean begin(ServerLevel level, Far far, Entity entity) {
        if (!refresh(level, far)) {
            return false;
        }
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        if (trees != null && MountStates.isOwedTo(entity, trees)) {
            far.saved = save(entity); // told of as that has it until its trees do
            far.unread = far.saved != null;
        }
        return true;
    }

    /**
     * Brings {@code far} up to date with the level.
     *
     * @return false when it is seen from afar no longer: it ended while it was away, or says so itself
     */
    private boolean refresh(ServerLevel level, Far far) {
        Entity entity = level.getEntity(far.id);
        if (entity == null) {
            far.entity = null;
            // known though not found: in a chunk loaded no further than its edge, about to go
            return far.saved != null
                    && (!level.areEntitiesLoaded(far.chunk)
                            || ((ServerLevelEntitiesAccessor) level)
                                    .entitystudio$entityManager()
                                    .isLoaded(far.id));
        }
        far.entity = entity;
        if (ESMounts.of(entity).isEmpty()) {
            return false;
        }
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        if (trees == null
                || trees.isEmpty()
                || far.saved != null && (trees.isStandingBy() || MountStates.isOwedTo(entity, trees))) {
            return true;
        }
        far.distance = VisibleDistance.furthest(entity, trees);
        if (far.distance <= SENT_ANYWAY) {
            return false;
        }
        far.saved = null;
        far.unread = false;
        far.state = null;
        place(far, entity);
        BlockPos at = BlockPos.containing(entity.getLightProbePosition(1f));
        far.sky = level.getBrightness(LightLayer.SKY, at);
        far.block = level.getBrightness(LightLayer.BLOCK, at);
        if (!far.watching.isEmpty()) {
            makeLook(level, far);
            move(far, FarBodyWire.Motion.of(entity, far.sky, far.block, far.ride));
        }
        return true;
    }

    private static void place(Far far, Entity entity) {
        Vec3 at = FarBodyWire.placeOf(entity);
        far.x = at.x;
        far.y = at.y;
        far.z = at.z;
        AABB box = entity.getBoundingBox();
        far.size = Mth.length(box.getXsize(), box.getYsize(), box.getZsize()) / 2;
        far.chunk = entity.getRootVehicle().chunkPosition().toLong();
        far.ride = FarBodyWire.Ride.of(entity);
    }

    private void makeLook(ServerLevel level, Far far) {
        far.lookedAt = clock;
        far.mounts = ESMounts.of(far.entity);
        byte[] look = lookOf(level, far.entity);
        if (look != null && !Arrays.equals(look, far.look)) {
            far.look = look;
        }
    }

    /** Null when it cannot be written, which other mods have a say in, or is too much to send. */
    private static byte @Nullable [] lookOf(ServerLevel level, Entity entity) {
        try {
            byte[] look = FarBodyWire.look(level, entity);
            if (FarBodiesPayload.fits(look)) {
                return look;
            }
            WarnOnce.warn(
                    "far-body-large-" + entity.getType(),
                    "{} is not shown from afar: what it looks like takes {} bytes",
                    entity.getType(),
                    look.length);
        } catch (RuntimeException e) {
            WarnOnce.warn("far-body-look-" + entity.getType(), e, "{} is not shown from afar", entity.getType());
        }
        return null;
    }

    /** Null when it has none, none that can be written, or more than can be sent: it is then seen as its prefabs have it. */
    private static byte @Nullable [] stateOf(Entity entity, ESEntityRuntime trees) {
        try {
            byte[] state = ESStateSync.wholeState(trees);
            return state != null && FarBodiesPayload.fits(state) ? state : null;
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "far-body-state-" + entity.getType(),
                    e,
                    "{} is shown from afar without its state",
                    entity.getType());
            return null;
        }
    }

    /** The prefabs may be others now: what is told of those that are away is made again when somebody is near. */
    public static void reloaded(Level level) {
        FarBodies all = level instanceof ServerLevel server ? existing(server) : null;
        if (all == null) {
            return;
        }
        for (Far far : all.bodies.values()) {
            if (far.saved != null) {
                far.unread = true;
                far.look = null;
                far.state = null;
                far.distance = ESObject.MAX_VISIBLE_DISTANCE; // until its prefab is asked
            }
        }
    }

    private static void move(Far far, FarBodyWire.Motion motion) {
        byte[] now = motion.write();
        if (!Arrays.equals(now, far.motion)) {
            far.motion = now;
        }
    }

    /** Between two looks, for those who see it: only where it is. */
    private void move(Far far) {
        move(far, FarBodyWire.Motion.of(far.entity));
        for (ServerPlayer player : far.watching) {
            tell(player, far);
        }
    }

    /** Whether {@code player} sees {@code far} from afar, and is told what changed about it, or that they no longer do. */
    private void look(ServerLevel level, ServerPlayer player, Far far) {
        View view = views.get(player);
        boolean told = view != null && view.told.containsKey(far.id);
        boolean cannotBeRead = far.saved != null && !far.unread && far.look == null;
        if (cannotBeRead || !sees(level, player, far, told)) {
            if (told) {
                stop(player, far);
            }
            return;
        }
        if (far.isLive() && (far.look == null || far.motion == null || far.watching.isEmpty())) {
            if (far.lookedAt != clock) {
                makeLook(level, far);
            }
            move(far, FarBodyWire.Motion.of(far.entity));
        }
        if (far.look != null) {
            tell(player, far);
        }
    }

    private static boolean sees(ServerLevel level, ServerPlayer player, Far far, boolean already) {
        return isNear(player, far, already)
                && (far.entity == null
                        || far.entity.broadcastToPlayer(player)
                                && !level.getChunkSource()
                                        .chunkMap
                                        .getPlayersWatching(far.entity)
                                        .contains(player));
    }

    /** @param already whether they see it now */
    private static boolean isNear(ServerPlayer player, Far far, boolean already) {
        double reach = Math.min(far.distance, ESServerConfig.farVisibilityLimit());
        if (reach <= 0 || far.id.equals(player.getUUID())) {
            return false;
        }
        reach += far.size + (already ? MARGIN : 0);
        return player.distanceToSqr(far.x, far.y, far.z) <= reach * reach;
    }

    private void tell(ServerPlayer player, Far far) {
        View view = views.computeIfAbsent(player, key -> new View());
        Told told = view.told.get(far.id);
        boolean begins = told == null || told.entityId != far.entityId();
        byte[] look = told == null || told.look != far.look ? far.look : null;
        byte[] state = far.isLive() || told != null && told.state == far.state ? null : far.state;
        byte[] motion = told == null || told.motion != far.motion ? far.motion : null;
        if (!begins && look == null && state == null && motion == null) {
            return;
        }
        FarBodiesPayload.Body body = new FarBodiesPayload.Body(far.id, far.entityId(), look, state, motion);
        if (!view.bodies.isEmpty() && view.bytes + body.bytes() > FarBodiesPayload.FULL_BYTES) {
            flush(player, view);
        }
        view.bodies.add(body);
        view.bytes += body.bytes();
        view.told.put(far.id, new Told(far.entityId(), far.look, far.state, far.motion));
        if (begins && far.isLive()) {
            view.begun.add(far);
        }
    }

    private void stop(ServerPlayer player, Far far) {
        far.watching.remove(player);
        View view = views.get(player);
        if (view != null && view.told.remove(far.id) != null) {
            view.gone.add(far.id);
            view.begun.remove(far);
            view.bodies.removeIf(body -> body.id().equals(far.id));
        }
    }

    private void tellGone(Far far) {
        for (ServerPlayer player : views.keySet()) {
            stop(player, far);
        }
    }

    private void flush(ServerPlayer player, View view) {
        Packet<?> packet = ESPackets.together(player, null, take(player, view));
        if (packet != null) {
            player.connection.send(packet);
        }
    }

    /** What {@code player} is still to be told: with a body told of for the first time all of its state, or a frame shows it without. */
    private List<CustomPacketPayload> take(ServerPlayer player, View view) {
        if (view.gone.isEmpty() && view.bodies.isEmpty()) {
            return List.of();
        }
        List<CustomPacketPayload> taken = new ArrayList<>(1 + view.begun.size());
        taken.add(new FarBodiesPayload(view.fresh, List.copyOf(view.gone), List.copyOf(view.bodies)));
        view.fresh = false;
        view.gone.clear();
        view.bodies.clear();
        view.bytes = 0;
        for (Far far : view.begun) {
            if (far.isLive()) {
                byte[] state = ESStateSync.fullMessage(far.entity, player);
                if (state != null) {
                    taken.add(new ESStatePayload(state));
                }
                if (!far.watching.contains(player)) {
                    far.watching.add(player);
                }
            }
        }
        view.begun.clear();
        return taken;
    }

    // ---- away ----

    /** It ended, or it is going with its chunk and is told of as it is now until it is back. */
    private void left(Far far, Entity entity) {
        far.watching.clear();
        ServerLevel level = (ServerLevel) entity.level();
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        // its trees never had what it was saved with: read from that again, told of as it was till then
        boolean unread =
                trees == null || trees.isEmpty() || trees.isStandingBy() || MountStates.isOwedTo(entity, trees);
        if (!unread) {
            far.distance = VisibleDistance.furthest(entity, trees);
        }
        boolean ended = entity.isRemoved() && !entity.getRemovalReason().shouldSave();
        CompoundTag saved = ended || !isSeenAway(level, far.distance) ? null : save(entity);
        if (saved == null) {
            bodies.remove(far.id);
            tellGone(far);
            if (!entity.isRemoved()) {
                arrived.add(new WeakReference<>(entity)); // it only went where the level is not up, and may be back
            }
        } else {
            far.entity = null;
            far.saved = saved;
            far.unread = unread;
            place(far, entity);
            if (!unread) {
                far.look = lookOf(level, entity);
                far.state = stateOf(entity, trees);
                far.motion = FarBodyWire.Motion.of(entity, far.sky, far.block, far.ride)
                        .write();
            }
        }
        setDirty();
    }

    /** What {@code entity} would be saved as, without who rides it; null for one that is not saved. */
    @Nullable
    private static CompoundTag save(Entity entity) {
        if (!entity.getType().canSerialize() || !entity.getRootVehicle().shouldBeSaved()) {
            return null;
        }
        try {
            CompoundTag saved = new CompoundTag();
            saved.putString("id", EntityType.getKey(entity.getType()).toString());
            entity.saveWithoutId(saved);
            saved.remove("Passengers");
            return saved;
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "far-body-save-" + entity.getType(), e, "{} is not kept to be seen from afar", entity.getType());
            return null;
        }
    }

    /**
     * Makes what is told of {@code far} from its save data. One that cannot be read stays, told of to nobody, until the
     * prefabs are read again or it is back.
     *
     * @return false when it is seen from afar no longer by what its prefabs are now
     */
    private static boolean makeReady(ServerLevel level, Far far) {
        far.unread = false;
        far.look = null;
        try {
            Entity entity = EntityType.create(far.saved, level).orElse(null);
            if (entity == null) {
                return true;
            }
            // one that rode was saved in the middle of what it rode
            entity.setPos(far.x, far.y, far.z);
            boolean[] stays = {true};
            ESLevelRuntime.readAside(entity, trees -> {
                float distance = VisibleDistance.furthest(entity, trees);
                if (far.entity != null ? distance > SENT_ANYWAY : isSeenAway(level, distance)) {
                    far.distance = distance;
                    far.state = stateOf(entity, trees);
                    far.motion = FarBodyWire.Motion.of(entity, far.sky, far.block, far.ride)
                            .write();
                    far.look = lookOf(level, entity);
                } else {
                    stays[0] = !trees.isWhole(ESMounts.of(entity));
                }
            });
            // never in the level: not one that arrives, though its trees said so just now
            entity.setRemoved(Entity.RemovalReason.DISCARDED);
            return stays[0];
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "far-body-read-" + far.saved.getString("id"),
                    e,
                    "{} cannot be shown from afar as it was saved",
                    far.saved.getString("id"));
            return true;
        }
    }

    // ---- saving ----

    /** Those in the level change all the time and are looked at as they are saved. */
    @Override
    public boolean isDirty() {
        if (super.isDirty()) {
            return true;
        }
        for (Far far : bodies.values()) {
            if (far.isLive() && (far.isInFile || far.isKept())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Far far : bodies.values()) {
            CompoundTag saved = !far.isKept() ? null : far.isLive() ? save(far.entity) : far.saved;
            far.isInFile = saved != null;
            if (saved == null) {
                continue;
            }
            if (far.isLive()) {
                place(far, far.entity);
            }
            CompoundTag each = new CompoundTag();
            each.putUUID("uuid", far.id);
            each.putFloat("distance", far.distance);
            each.putDouble("x", far.x);
            each.putDouble("y", far.y);
            each.putDouble("z", far.z);
            each.putDouble("size", far.size);
            each.putLong("chunk", far.chunk);
            each.putByte("light", (byte) (far.sky << 4 | far.block));
            if (far.ride != null) {
                each.put("ride", far.ride.save());
            }
            each.put("entity", saved);
            list.add(each);
        }
        tag.put("bodies", list);
        return tag;
    }

    public static FarBodies load(CompoundTag tag, HolderLookup.Provider registries) {
        FarBodies all = new FarBodies();
        ListTag list = tag.getList("bodies", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            if (!each.hasUUID("uuid")) {
                continue;
            }
            Far far = new Far(each.getUUID("uuid"));
            far.distance = each.getFloat("distance");
            far.x = each.getDouble("x");
            far.y = each.getDouble("y");
            far.z = each.getDouble("z");
            far.size = each.getDouble("size");
            far.chunk = each.getLong("chunk");
            int light = each.getByte("light") & 0xFF;
            far.sky = light >> 4;
            far.block = light & 15;
            far.ride = FarBodyWire.Ride.load(each.getCompound("ride"));
            far.saved = each.getCompound("entity");
            far.unread = true;
            far.isInFile = true;
            all.bodies.put(far.id, far);
        }
        return all;
    }
}
