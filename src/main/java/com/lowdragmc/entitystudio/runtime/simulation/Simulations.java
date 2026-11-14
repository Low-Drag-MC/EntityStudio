package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.ESReloadPrefabsPayload;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * Simulating a prefab: into a sandbox and back out as if nothing happened (doc 63 §5.2–§5.3). The snapshot is read
 * back before the player is moved home, so the move itself resends the client everything that changed, as a trip to
 * the Nether does. Server thread only.
 */
public final class Simulations {

    /** The id the prefab is worn under in {@link SimulationMode#PLAY}. */
    public static final String MOUNT_ID = "simulation";
    /** The longest mount id the editor puts on a body. */
    public static final int MOUNT_ID_MAX = 64;

    private static final double PLACE_DISTANCE = 5;
    /** How far a body dropped into the air comes down to a floor; beyond that it is left where it was dropped. */
    private static final int PLACE_FALL = 16;

    /**
     * The player this class is moving in or out — the one thing through a sandbox's walls. Them alone: what another mod
     * moves along during the trip (a pet following on the dimension change) would be lost with the sandbox.
     */
    @Nullable
    private static ServerPlayer moving;

    private Simulations() {}

    public static boolean canRead(ResourceLocation prefab) {
        return BuiltInPrefabs.has(prefab) || ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString()) != null;
    }

    public static SimulationMode recommend(ResourceLocation prefab) {
        return SimulationMode.recommend(read(prefab));
    }

    @Nullable
    public static SimulationSnapshot snapshot(ServerPlayer player) {
        SimulationSnapshot snapshot = player.getExistingDataOrNull(ESAttachments.SIMULATION);
        return snapshot == null || snapshot.isNone() ? null : snapshot;
    }

    /** The sandbox the player simulates and stands in, if they may change it from the editor; null otherwise. */
    @Nullable
    public static SandboxLevel ownSandbox(ServerPlayer player) {
        SimulationSnapshot snapshot = snapshot(player);
        return snapshot != null
                        && isTheServers(player)
                        && SimulationNetwork.mayUse(player)
                        && player.level() instanceof SandboxLevel sandbox
                        && sandbox.dimension().equals(snapshot.sandbox())
                ? sandbox
                : null;
    }

    /** A respawn's corpse keeps the snapshot and the sandbox it died in: an editor still holding it is answered no. */
    static boolean isTheServers(ServerPlayer player) {
        return player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    public static boolean isSimulating(ServerPlayer player) {
        return snapshot(player) != null;
    }

    static boolean isMoving(Entity entity) {
        return moving != null && entity == moving;
    }

    /**
     * Starts simulating {@code prefab} in a new sandbox, stopping one already running first.
     *
     * @return the sandbox, or null when the player could not be moved (another mod refused the trip) — nothing has
     *         changed then
     * @throws IllegalArgumentException when the server cannot read the prefab ({@link #canRead})
     */
    @Nullable
    public static SandboxLevel start(
            ServerPlayer player, ResourceLocation prefab, SimulationMode mode, SimulationStage stage) {
        if (!canRead(prefab)) {
            throw new IllegalArgumentException("the server cannot read prefab " + prefab);
        }
        if (isSimulating(player)) {
            player = stop(player);
            if (isSimulating(player)) {
                return null;
            }
        } else if (!player.isAlive()) {
            player = respawn(player);
        }
        MinecraftServer server = player.server;
        player.stopRiding();
        if (player.isSleeping()) {
            // out of the bed before the snapshot, which would otherwise put them back in it without the bed knowing
            player.stopSleepInBed(true, true);
        }
        SandboxLevel sandbox = Sandboxes.create(server, stage, player);
        // made before anyone is sent, as vanilla prepares the spawn: the trip then takes a teleport, not a generation
        sandbox.getChunkAt(BlockPos.containing(sandbox.start()));
        // the grid, the cursor and an open container empty into the inventory as the player leaves the level — so
        // before the snapshot, or what was in them is lost
        closeMenus(player);
        var snapshot = new SimulationSnapshot(
                player.saveWithoutId(new CompoundTag()),
                transientModifiers(player),
                player.level().dimension(),
                player.position(),
                player.getYRot(),
                player.getXRot(),
                prefab,
                mode,
                stage,
                sandbox.dimension(),
                new CompoundTag());
        player.setData(ESAttachments.SIMULATION, snapshot);
        // taken off in the world it was built in; it comes back with the snapshot
        unmountNow(player);
        if (!move(player, sandbox, sandbox.start(), sandbox.startYaw(), sandbox.startPitch())) {
            restore(player, snapshot);
            player.removeData(ESAttachments.SIMULATION);
            Sandboxes.close(sandbox);
            return null;
        }
        if (mode == SimulationMode.PLAY) {
            player.setGameMode(GameType.SURVIVAL);
            IESEntity.of(player).addESMount(new ESMount(MOUNT_ID, prefab, playFlags(prefab)));
        } else {
            player.setGameMode(GameType.SPECTATOR);
            place(sandbox, prefab, mode == SimulationMode.PLACE_LIVING);
        }
        SimulationNetwork.tell(player, snapshot);
        return sandbox;
    }

    /**
     * Ends {@code player}'s simulation: their save read back, them moved home, the sandbox closed. A dead player is
     * respawned first.
     *
     * @return the player as they now are — a new object when they had to be respawned; still simulating when the move
     *         home was refused
     */
    public static ServerPlayer stop(ServerPlayer player) {
        SimulationSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return player;
        }
        if (!player.isAlive()) {
            player = respawn(player);
        }
        restore(player, snapshot);
        if (!move(player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            return player;
        }
        player.removeData(ESAttachments.SIMULATION);
        ServerWideValues.restore(player.server, snapshot);
        closeSandbox(player.server, snapshot);
        SimulationNetwork.tell(player, null);
        return player;
    }

    /**
     * {@code /es reload} for {@code player}'s sandbox alone, and its clients told to do the same.
     *
     * @return false when the player is not simulating
     */
    public static boolean reload(ServerPlayer player) {
        SimulationSnapshot snapshot = snapshot(player);
        if (snapshot == null || !(player.server.getLevel(snapshot.sandbox()) instanceof SandboxLevel sandbox)) {
            return false;
        }
        ESAssets.reloaded();
        ESLevelRuntime.reloadPrefabs(sandbox);
        for (ServerPlayer inside : sandbox.players()) {
            ESPackets.sendTo(inside, ESReloadPrefabsPayload.INSTANCE);
        }
        return true;
    }

    /**
     * Logging out: put back before the save is written. A player dead long enough to be removed from the level cannot
     * be moved, so their save is pointed home instead; one whose move is refused keeps the snapshot for the next login.
     */
    static void leave(ServerPlayer player) {
        SimulationSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return;
        }
        restore(player, snapshot);
        ServerLevel home = home(player.server, snapshot);
        if (player.isRemoved()) {
            player.setServerLevel(home);
            player.moveTo(
                    snapshot.position().x,
                    snapshot.position().y,
                    snapshot.position().z,
                    snapshot.yRot(),
                    snapshot.xRot());
            player.removeData(ESAttachments.SIMULATION);
        } else if (move(player, home, snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            player.removeData(ESAttachments.SIMULATION);
        }
        // before the world's data is saved behind them; kept in a snapshot that stays, they are put back again at login
        ServerWideValues.restore(player.server, snapshot);
        closeSandbox(player.server, snapshot);
    }

    /** Logging in with a snapshot: the server stopped without letting them out, or a move home was refused. */
    static void recover(ServerPlayer player) {
        SimulationSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return;
        }
        restore(player, snapshot);
        // a crash saved the world as the simulation had it
        ServerWideValues.restore(player.server, snapshot);
        if (move(player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            player.removeData(ESAttachments.SIMULATION);
            closeSandbox(player.server, snapshot);
        }
    }

    /** Whoever is still in a closing sandbox. */
    static void evict(SandboxLevel sandbox) {
        for (ServerPlayer player : List.copyOf(sandbox.players())) {
            if (isSimulating(player)) {
                stop(player);
            } else {
                ServerLevel overworld = player.server.overworld();
                move(player, overworld, Vec3.atBottomCenterOf(overworld.getSharedSpawnPos()), 0f, 0f);
            }
        }
    }

    @Nullable
    private static ESObject read(ResourceLocation prefab) {
        return BuiltInPrefabs.has(prefab)
                ? BuiltInPrefabs.instantiate(prefab)
                : ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString());
    }

    private static int playFlags(ResourceLocation prefab) {
        ESObject root = read(prefab);
        // CONTROL with nothing feeding it would hold the player still; without controls it is worn over a body vanilla
        // moves
        return root != null && root.getComponentInChildren(PlayerInputComponent.class) != null
                ? ESMountFlags.REPLACE
                : ESMountFlags.ADDITIVE;
    }

    static Entity place(SandboxLevel sandbox, ResourceLocation prefab, boolean alive) {
        Vec3 start = sandbox.start();
        Vec3 forward = Vec3.directionFromRotation(0f, sandbox.startYaw());
        BlockPos at = ground(
                sandbox,
                BlockPos.containing(
                        start.x + forward.x * PLACE_DISTANCE, start.y, start.z + forward.z * PLACE_DISTANCE),
                16);
        return put(sandbox, alive, Vec3.atBottomCenterOf(at), sandbox.startYaw() + 180f, ESMount.body(prefab));
    }

    /**
     * A body wearing {@code mount} dropped into the sandbox from the editor (doc 63 §11.12, §11.24): set down on the
     * floor under {@code at}, facing {@code viewer} — as living as Play would put its prefab, a prop when it would be
     * watched as one.
     */
    public static Entity placeAt(SandboxLevel sandbox, ESMount mount, Vec3 at, Vec3 viewer) {
        BlockPos floor = ground(sandbox, BlockPos.containing(at), PLACE_FALL);
        float facing = (float) Math.toDegrees(Math.atan2(-(viewer.x - at.x), viewer.z - at.z));
        return put(
                sandbox,
                recommend(mount.prefab()) != SimulationMode.PLACE_PROP,
                new Vec3(at.x, floor.getY(), at.z),
                facing,
                mount);
    }

    /** Whether the mount {@code id} is {@code entity}'s own prefab — a studio body's {@link ESMount#BODY}. */
    public static boolean isOwnBody(Entity entity, String id) {
        return entity instanceof StudioBodied && ESMount.BODY.equals(id);
    }

    /** A mount id the editor may give: some text, at most {@link #MOUNT_ID_MAX} long, no space round it. */
    public static boolean isMountId(String id) {
        return !id.isBlank() && id.length() <= MOUNT_ID_MAX && id.equals(id.strip());
    }

    /**
     * Whether {@code player}'s editor may change what {@code entity} wears (doc 63 §11.24): a body in their own
     * sandbox, or themselves; never another player.
     */
    public static boolean mayChangeMounts(ServerPlayer player, Entity entity) {
        return entity.isAlive()
                && entity.level() == ownSandbox(player)
                && (entity == player || !(entity instanceof Player));
    }

    /**
     * {@code mount} put on {@code entity} from {@code player}'s editor (doc 63 §11.24) — a mount of the same id replaced,
     * which is also how one already worn is worn otherwise: its tree kept, as {@code ESEntityRuntime} keeps a tree
     * whose prefab did not change.
     *
     * @return whether it was
     */
    public static boolean wear(ServerPlayer player, Entity entity, ESMount mount) {
        if (!mayChangeMounts(player, entity) || !isMountId(mount.id()) || !canRead(mount.prefab())) {
            return false;
        }
        IESEntity.of(entity).addESMount(mount);
        return true;
    }

    /**
     * The mount {@code id} taken off {@code entity} from {@code player}'s editor (doc 63 §11.24). Not a studio body's
     * own: that is the body, which Delete takes away. On anything else "body" is a name like any.
     *
     * @return whether it was
     */
    public static boolean takeOff(ServerPlayer player, Entity entity, String id) {
        if (!mayChangeMounts(player, entity) || isOwnBody(entity, id)) {
            return false;
        }
        IESEntity es = IESEntity.of(entity);
        if (es.esMounts().stream().noneMatch(mount -> mount.id().equals(id))) {
            return false;
        }
        es.removeESMount(id);
        return true;
    }

    /**
     * A body put somewhere else by the editor (doc 63 §11.12, §11.19, §11.21): there, facing so, and still — by its mover
     * when one drives it, whose own facing and pitch are what it faces; a player its mover does not drive by vanilla's
     * {@code /tp}. The pitch is where it looks, up or down. As vanilla's own teleports do, it takes no account of what it
     * is put into.
     */
    public static void moveTo(Entity entity, Vec3 at, float yaw, float pitch) {
        float clamped = Mth.clamp(pitch, -90f, 90f);
        MovementComponent mover = ESEntityRuntime.drivingMover(entity);
        if (mover != null) {
            // a player's own client, predicting the body, hears of it as a correction — or has placed it itself
            mover.placeNow(at.x, at.y, at.z, yaw, clamped);
            entity.xRotO = entity.getXRot();
            return;
        }
        if (entity instanceof ServerPlayer player) {
            // where a player is, its client says: set here alone, the next move it sends takes the body back
            player.teleportTo(player.serverLevel(), at.x, at.y, at.z, Set.of(), yaw, clamped);
            return;
        }
        entity.moveTo(at.x, at.y, at.z, yaw, clamped);
        // a client's copy may be easing towards where the server last said it was (said again every 60 ticks) and
        // would ease back there, so its target is moved too. A server's own body drops the target on its next tick
        entity.lerpTo(at.x, at.y, at.z, yaw, clamped, 1);
        entity.setDeltaMovement(Vec3.ZERO);
        if (entity instanceof LivingEntity living) {
            living.setYBodyRot(yaw);
            living.setYHeadRot(yaw);
        }
    }

    /**
     * Which way {@link #moveTo} has the body facing: its mover's own facing when one drives it. Not the entity's yaw
     * there — on a client that is the look the server sends, rounded to a 256th of a turn and only taken in on a tick, so
     * a frozen proxy keeps the old one; and a controller's look is not where the body faces.
     */
    public static float yawOf(Entity entity) {
        MovementComponent mover = ESEntityRuntime.drivingMover(entity);
        return mover != null ? mover.state().yaw : entity.getYRot();
    }

    /** The pitch {@link #moveTo} has it at, read as {@link #yawOf} reads the facing. */
    public static float pitchOf(Entity entity) {
        MovementComponent mover = ESEntityRuntime.drivingMover(entity);
        return mover != null ? mover.state().pitch : entity.getXRot();
    }

    private static Entity put(SandboxLevel sandbox, boolean alive, Vec3 at, float facing, ESMount mount) {
        StudioBodied body = alive
                ? ESEntities.STUDIO_LIVING.get().create(sandbox)
                : ESEntities.STUDIO_ENTITY.get().create(sandbox);
        if (body == null) {
            throw new IllegalStateException("could not create a studio entity");
        }
        Entity self = body.esSelf();
        self.moveTo(at.x, at.y, at.z, facing, 0f);
        if (self instanceof LivingEntity living) {
            living.setYBodyRot(facing);
            living.setYHeadRot(facing);
        }
        sandbox.addFreshEntity(self);
        // after it is in the world: a mount is a synced attachment, and one set before reaches nobody
        IESEntity.of(self).addESMount(mount);
        return self;
    }

    /**
     * Where a player who died in {@code sandbox} comes back: its start, set down on the floor under it. A copy of the
     * world starts where the player was — perhaps flying, and Play makes them survival: respawned there, they would fall
     * to their death again every time.
     */
    static Vec3 respawnPoint(SandboxLevel sandbox) {
        BlockPos start = BlockPos.containing(sandbox.start());
        return Vec3.atBottomCenterOf(ground(sandbox, start, start.getY() - sandbox.getMinBuildHeight()));
    }

    /** Up out of a wall or a fluid, then down at most {@code down} blocks to whatever floor is under it. */
    private static BlockPos ground(SandboxLevel sandbox, BlockPos column, int down) {
        BlockPos.MutableBlockPos at = column.mutable();
        for (int i = 0; i < 8 && !room(sandbox, at); i++) {
            at.move(Direction.UP);
        }
        for (int i = 0; i < down && room(sandbox, at.below()); i++) {
            at.move(Direction.DOWN);
        }
        return at.immutable();
    }

    private static boolean room(SandboxLevel sandbox, BlockPos feet) {
        return free(sandbox, feet) && free(sandbox, feet.above());
    }

    private static boolean free(SandboxLevel sandbox, BlockPos pos) {
        return sandbox.getBlockState(pos).getCollisionShape(sandbox, pos).isEmpty()
                && sandbox.getFluidState(pos).isEmpty();
    }

    /**
     * Reads the snapshot back onto the player where they stand. {@code Entity.load} only overwrites what the save
     * holds, so what the simulation added — effects, modifiers, tags, attachments, the worn prefab — comes off first.
     */
    static void restore(ServerPlayer player, SimulationSnapshot snapshot) {
        CompoundTag saved = snapshot.player().copy();
        // load drops effects into the map without the callbacks that apply them; they go back through addEffect
        ListTag effects = saved.getList("active_effects", Tag.TAG_COMPOUND);
        saved.remove("active_effects");
        // where they stand: loaded as saved they would be set down at their home coordinates inside the sandbox; the
        // move home puts them there
        saved.put("Pos", doubles(player.getX(), player.getY(), player.getZ()));
        saved.put("Rotation", floats(player.getYRot(), player.getXRot()));
        saved.put("Motion", doubles(0, 0, 0));
        // the sandbox's grid, cursor and container would otherwise empty into the restored inventory on the way out
        closeMenus(player);
        // before load, so the simulated tree's teardown cannot undo what load puts back
        unmountNow(player);
        player.removeAllEffects();
        dropModifiersNotIn(player, saved.getList("attributes", Tag.TAG_COMPOUND), snapshot.transientModifiers());
        dropAttachmentsNotIn(player, saved.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY));
        player.getTags().clear();
        if (!saved.contains("NeoForgeData")) {
            CompoundTag persistent = player.getPersistentData();
            for (String key : List.copyOf(persistent.getAllKeys())) {
                persistent.remove(key);
            }
        }
        player.setGameMode(GameType.byId(saved.getInt("playerGameType")));
        player.load(saved);
        // the previous mode too (F3+F4), which setGameMode just made the simulation's
        player.loadGameTypes(saved);
        for (int i = 0; i < effects.size(); i++) {
            MobEffectInstance effect = MobEffectInstance.load(effects.getCompound(i));
            if (effect != null) {
                player.addEffect(effect);
            }
        }
        // load put the mounts back without telling anyone; setting them is what syncs them
        ESMounts mounts = player.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts != null) {
            player.setData(ESAttachments.MOUNTS, mounts);
        }
    }

    /**
     * The client told only when a container's screen is open: a close sent for the inventory closes whatever screen
     * the client shows — the editor watching the simulation.
     */
    private static void closeMenus(ServerPlayer player) {
        if (player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        } else {
            player.doCloseContainer();
        }
    }

    /** Modifiers the save does not keep (equipment's, mostly), by attribute. */
    private static Map<ResourceLocation, List<ResourceLocation>> transientModifiers(ServerPlayer player) {
        Map<ResourceLocation, List<ResourceLocation>> out = new HashMap<>();
        ListTag saved = player.getAttributes().save();
        for (int i = 0; i < saved.size(); i++) {
            CompoundTag entry = saved.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(entry.getString("id"));
            AttributeInstance instance = id == null ? null : instance(player, id);
            if (instance == null) {
                continue;
            }
            Set<ResourceLocation> permanent = modifierIds(entry);
            List<ResourceLocation> others = new ArrayList<>();
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (!permanent.contains(modifier.id())) {
                    others.add(modifier.id());
                }
            }
            if (!others.isEmpty()) {
                out.put(id, others);
            }
        }
        return out;
    }

    /**
     * Takes off every modifier the snapshot does not account for — {@code AttributeInstance.load} only adds the saved
     * ones. An attribute instance made during the simulation gets its default base back.
     */
    private static void dropModifiersNotIn(
            ServerPlayer player, ListTag savedAttributes, Map<ResourceLocation, List<ResourceLocation>> transients) {
        Map<String, CompoundTag> before = new HashMap<>();
        for (int i = 0; i < savedAttributes.size(); i++) {
            before.put(savedAttributes.getCompound(i).getString("id"), savedAttributes.getCompound(i));
        }
        var defaults = DefaultAttributes.getSupplier(EntityType.PLAYER);
        ListTag now = player.getAttributes().save();
        for (int i = 0; i < now.size(); i++) {
            ResourceLocation id = ResourceLocation.tryParse(now.getCompound(i).getString("id"));
            var holder = id == null
                    ? null
                    : BuiltInRegistries.ATTRIBUTE.getHolder(id).orElse(null);
            AttributeInstance instance =
                    holder == null ? null : player.getAttributes().getInstance(holder);
            if (instance == null) {
                continue;
            }
            CompoundTag was = before.get(id.toString());
            Set<ResourceLocation> keep = was == null ? new HashSet<>() : modifierIds(was);
            keep.addAll(transients.getOrDefault(id, List.of()));
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (!keep.contains(modifier.id())) {
                    instance.removeModifier(modifier.id());
                }
            }
            if (was == null && defaults.hasAttribute(holder)) {
                instance.setBaseValue(defaults.getBaseValue(holder));
            }
        }
    }

    private static Set<ResourceLocation> modifierIds(CompoundTag savedAttribute) {
        Set<ResourceLocation> ids = new HashSet<>();
        ListTag modifiers = savedAttribute.getList("modifiers", Tag.TAG_COMPOUND);
        for (int i = 0; i < modifiers.size(); i++) {
            AttributeModifier modifier = AttributeModifier.load(modifiers.getCompound(i));
            if (modifier != null) {
                ids.add(modifier.id());
            }
        }
        return ids;
    }

    @Nullable
    private static AttributeInstance instance(ServerPlayer player, ResourceLocation id) {
        return BuiltInRegistries.ATTRIBUTE
                .getHolder(id)
                .map(holder -> player.getAttributes().getInstance(holder))
                .orElse(null);
    }

    /** Every saved attachment the snapshot does not have, but the snapshot's own. */
    private static void dropAttachmentsNotIn(ServerPlayer player, CompoundTag saved) {
        CompoundTag now = player.serializeAttachments(player.registryAccess());
        if (now == null) {
            return;
        }
        for (String key : now.getAllKeys()) {
            if (saved.contains(key)) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(key);
            AttachmentType<?> type = id == null ? null : NeoForgeRegistries.ATTACHMENT_TYPES.get(id);
            if (type != null && type != ESAttachments.SIMULATION.get()) {
                player.removeData(type);
            }
        }
    }

    /**
     * The death screen's respawn. {@code PlayerList.respawn} leaves pointing the connection at the new player to its
     * caller ({@code handleClientCommand}); left on the corpse, every later packet would move a player no longer in
     * the world.
     */
    private static ServerPlayer respawn(ServerPlayer player) {
        ServerPlayer reborn = player.server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
        reborn.connection.player = reborn;
        return reborn;
    }

    private static ListTag doubles(double... values) {
        ListTag list = new ListTag();
        for (double value : values) {
            list.add(DoubleTag.valueOf(value));
        }
        return list;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float value : values) {
            list.add(FloatTag.valueOf(value));
        }
        return list;
    }

    private static void unmountNow(ServerPlayer player) {
        if (player.hasData(ESAttachments.MOUNTS)) {
            player.removeData(ESAttachments.MOUNTS);
            ESLevelRuntime.tick(player);
        }
    }

    private static ServerLevel home(MinecraftServer server, SimulationSnapshot snapshot) {
        ServerLevel level = server.getLevel(snapshot.dimension());
        return level != null && !(level instanceof SandboxLevel) ? level : server.overworld();
    }

    private static void closeSandbox(MinecraftServer server, SimulationSnapshot snapshot) {
        if (server.getLevel(snapshot.sandbox()) instanceof SandboxLevel sandbox) {
            Sandboxes.close(sandbox);
        }
    }

    /** As {@code /tp} moves a player — out of a bed and off a mount too. @return whether they are now in {@code level} */
    private static boolean move(ServerPlayer player, ServerLevel level, Vec3 pos, float yRot, float xRot) {
        ServerPlayer outer = moving;
        moving = player;
        try {
            player.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), yRot, xRot);
        } finally {
            moving = outer;
        }
        return player.level() == level;
    }
}
