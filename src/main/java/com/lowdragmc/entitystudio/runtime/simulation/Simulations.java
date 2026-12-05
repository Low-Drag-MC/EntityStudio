package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.ESReloadPrefabsPayload;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountStates;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.scene.SceneStage;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

/**
 * Simulating a prefab: into a sandbox and back out as if nothing happened (doc 63 §5.2–§5.3). The snapshot is read
 * back before the player is moved home, so the move itself resends the client everything that changed, as a trip to
 * the Nether does. Server thread only.
 */
public final class Simulations {

    /** The id the prefab is worn under in {@link SimulationMode#PLAY}. */
    public static final String MOUNT_ID = "simulation";

    public static final int MOUNT_ID_MAX = 64;

    private static final double PLACE_DISTANCE = 5;
    /** How far a body dropped into the air comes down to a floor; beyond that it is left where it was dropped. */
    private static final int PLACE_FALL = 16;

    private Simulations() {}

    public static boolean canRead(ResourceLocation prefab) {
        return Prefabs.has(prefab) || ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString()) != null;
    }

    /**
     * Whether a body dropped into the sandbox wearing {@code root} is put down living: someone's controls, a brain or an
     * ability system want a body that can be hurt; anything else is a prop.
     */
    public static boolean placedAlive(@Nullable ESObject root) {
        return root != null
                && (root.getComponentInChildren(PlayerInputComponent.class) != null
                        || root.getComponentInChildren(AIControllerComponent.class) != null
                        || root.getComponentInChildren(AbilitySystemComponent.class) != null);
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

    /**
     * Starts simulating {@code prefab} in a new sandbox, stopping one already running first.
     *
     * @return the sandbox, or null when the player could not be moved (another mod refused the trip), or the stage is
     *         {@link SimulationStage#SCENE} and they edit no scene, or it is another and they edit one. Refused for the
     *         stage, nothing has changed; refused the trip, what goes first is done already (a running simulation
     *         stopped, a preview closed, a paste finished, the player off their mount)
     * @throws IllegalArgumentException when the server cannot read the prefab ({@link #canRead}); not checked for
     *                                  {@link SimulationStage#SCENE}, which puts no prefab in
     */
    @Nullable
    public static SandboxLevel start(
            ServerPlayer player, ResourceLocation prefab, SimulationMode mode, SimulationStage stage) {
        return start(player, prefab, mode, stage, SimulationStage.Options.NONE);
    }

    /**
     * {@link #start(ServerPlayer, ResourceLocation, SimulationMode, SimulationStage)} with the stage's options: the
     * scene {@link SimulationStage#SCENE_FILE} is made of, and where the player starts in a scene.
     *
     * @throws IllegalArgumentException as that does; when the scene cannot be read (before anything has changed if it
     *                                  has no file); or when the start spot is not a place ({@link #isStartSpot})
     */
    @Nullable
    public static SandboxLevel start(
            ServerPlayer player,
            ResourceLocation prefab,
            SimulationMode mode,
            SimulationStage stage,
            SimulationStage.Options options) {
        // a scene's own objects are what runs in it: no prefab of its own to put in (doc 65 §8.1)
        boolean edited = stage == SimulationStage.SCENE;
        if (!edited && !canRead(prefab)) {
            throw new IllegalArgumentException("the server cannot read prefab " + prefab);
        }
        Optional<ResourceLocation> scene = options.scene();
        if (stage == SimulationStage.SCENE_FILE
                && !scene.map(SceneStage::exists).orElse(false)) {
            throw new IllegalArgumentException(
                    "the server has no scene " + scene.map(Object::toString).orElse(""));
        }
        SceneEditing.Spot from = options.from().orElse(null);
        if (from != null && !isStartSpot(player, stage, from)) {
            throw new IllegalArgumentException("not a place to start at: " + from);
        }
        if (edited ? SceneEditing.editLevel(player) == null : SceneEditing.isEditing(player)) {
            return null;
        }
        // a sequence previewed where the player is ends first, its stand-ins gone and what it moved put back: a scene's
        // edit level is copied as it stands (doc 69 §33), and the player's trip would end it anyway
        SequencePreviews.close(player);
        // one on the previewed scene goes from its preview and back into it; any other, from home (doc 65 §10.25)
        if (ScenePreviews.isPreviewing(player)
                && !(stage == SimulationStage.SCENE_FILE
                        && ScenePreviews.sceneOf(player).equals(scene))) {
            player = ScenePreviews.close(player);
            if (ScenePreviews.isPreviewing(player)) {
                return null;
            }
        }
        if (isSimulating(player)) {
            player = stop(player);
            if (isSimulating(player)) {
                return null;
            }
        } else if (!player.isAlive()) {
            player = PlayerTrips.respawn(player);
        }
        MinecraftServer server = player.server;
        player.stopRiding();
        if (player.isSleeping()) {
            // out of the bed before the snapshot, which would otherwise put them back in it without the bed knowing
            player.stopSleepInBed(true, true);
        }
        if (edited) {
            // a paste under way finishes, with its History step, before the scene is copied
            SceneEditing.settle(player);
        }
        // the default pawn: a scene is played as its own player prefab; a prefab simulated on a scene as itself
        ResourceLocation playedAs =
                !edited ? prefab : SceneEditing.playerOf(player).orElse(null);
        SandboxLevel sandbox = Sandboxes.create(server, stage, mode, options, player);
        // made before anyone is sent, as vanilla prepares the spawn: the trip then takes a teleport, not a generation
        sandbox.getChunkAt(BlockPos.containing(sandbox.start()));
        // the grid, the cursor and an open container empty into the inventory as the player leaves the level — so
        // before the snapshot, or what was in them is lost
        PlayerTrips.closeMenus(player);
        var snapshot = new SimulationSnapshot(
                player.saveWithoutId(new CompoundTag()),
                PlayerTrips.transientModifiers(player),
                player.level().dimension(),
                player.position(),
                player.getYRot(),
                player.getXRot(),
                prefab,
                mode,
                stage,
                stage == SimulationStage.SCENE_FILE ? scene : Optional.empty(),
                sandbox.dimension(),
                new CompoundTag());
        player.setData(ESAttachments.SIMULATION, snapshot);
        // taken off in the world it was built in; it comes back with the snapshot
        PlayerTrips.unmountNow(player);
        if (!PlayerTrips.move(player, sandbox, sandbox.start(), sandbox.startYaw(), sandbox.startPitch())) {
            restore(player, snapshot);
            player.removeData(ESAttachments.SIMULATION);
            Sandboxes.close(sandbox);
            return null;
        }
        List<PreMounts.Issue> leftOut = new ArrayList<>();
        if (mode == SimulationMode.PLAY) {
            player.setGameMode(GameType.SURVIVAL);
            ESObject root = playedAs == null ? null : read(playedAs);
            if (root != null) {
                for (ESMount mount : played(playedAs, root, options.wornAs(), leftOut)) {
                    IESEntity.of(player).addESMount(mount);
                }
            }
        } else {
            player.setGameMode(GameType.SPECTATOR);
            if (!edited && mode != SimulationMode.WATCH) {
                place(sandbox, placed(prefab, read(prefab), leftOut), mode == SimulationMode.PLACE_LIVING);
            }
        }
        SimulationNetwork.tellStarted(player, snapshot, leftOut);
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
            player = PlayerTrips.respawn(player);
        }
        restore(player, snapshot);
        if (!PlayerTrips.move(
                player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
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
        ESPreload.reloaded(false);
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
        } else if (PlayerTrips.move(player, home, snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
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
        if (PlayerTrips.move(
                player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            player.removeData(ESAttachments.SIMULATION);
            closeSandbox(player.server, snapshot);
        }
    }

    /** Whoever is still in a closing sandbox. */
    static void evict(SandboxLevel sandbox) {
        for (ServerPlayer player : List.copyOf(sandbox.players())) {
            if (isSimulating(player)) {
                stop(player);
            } else if (SceneEditing.isEditing(player)) {
                SceneEditing.close(player);
            } else {
                ServerLevel overworld = player.server.overworld();
                PlayerTrips.move(player, overworld, Vec3.atBottomCenterOf(overworld.getSharedSpawnPos()), 0f, 0f);
            }
        }
    }

    @Nullable
    private static ESObject read(ResourceLocation prefab) {
        return Prefabs.has(prefab)
                ? Prefabs.instantiate(prefab)
                : ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString());
    }

    /**
     * What Play as Player puts on the player for {@code prefab} (doc 76 §9.20): its Pre-mounts that hold, in order,
     * then it under its own id, worn as the editor asked for this run, else as {@code /es mount} without flags would
     * ({@link ESMountFlags#unasked}). Each left out is added to {@code leftOut}.
     */
    private static List<ESMount> played(
            ResourceLocation prefab, ESObject root, int asked, List<PreMounts.Issue> leftOut) {
        PreMounts.Plan plan = preMounts(prefab, root);
        leftOut.addAll(plan.issues());
        List<ESMount> mounts = new ArrayList<>(plan.first());
        mounts.add(
                new ESMount(plan.ownId(), prefab, asked != ESObject.WORN_AS_AUTO ? asked : ESMountFlags.unasked(root)));
        return mounts;
    }

    /**
     * What a placed body wears for {@code prefab}: the prefab as the body, as it always was, and over it its Pre-mounts
     * that hold — unless one of them is the body: then the prefab goes on after them under its own id, worn as it says
     * it is (the Worn As picked for a run is Play's).
     */
    public static List<ESMount> placed(
            ResourceLocation prefab, @Nullable ESObject root, List<PreMounts.Issue> leftOut) {
        return placed(prefab, root, preMounts(prefab, root), leftOut);
    }

    /**
     * {@link #placed(ResourceLocation, ESObject, List)} with the Pre-mounts resolved by the caller, against the prefabs
     * its side has: an editor preview puts up the same trees (doc 76 §10.8).
     */
    public static List<ESMount> placed(
            ResourceLocation prefab, @Nullable ESObject root, PreMounts.Plan plan, List<PreMounts.Issue> leftOut) {
        boolean bodyWorn = plan.first().stream().anyMatch(mount -> ESMount.BODY.equals(mount.id()));
        List<ESMount> mounts = new ArrayList<>();
        for (PreMounts.Issue issue : plan.issues()) {
            // as the body, the prefab goes on under no id of its own: one that is not one changes nothing
            if (bodyWorn || issue.index() != PreMounts.OWN) {
                leftOut.add(issue);
            }
        }
        if (!bodyWorn) {
            mounts.add(ESMount.body(prefab));
        }
        mounts.addAll(plan.first());
        if (bodyWorn) {
            mounts.add(new ESMount(plan.ownId(), prefab, ESMountFlags.unasked(root)));
        }
        return mounts;
    }

    private static PreMounts.Plan preMounts(ResourceLocation prefab, @Nullable ESObject root) {
        return root == null
                ? new PreMounts.Plan(List.of(), MOUNT_ID, List.of())
                : PreMounts.resolve(prefab, root.preMounts(), root.preMountedAs(), Simulations::canRead);
    }

    static Entity place(SandboxLevel sandbox, List<ESMount> mounts, boolean alive) {
        Vec3 start = sandbox.start();
        Vec3 forward = Vec3.directionFromRotation(0f, sandbox.startYaw());
        BlockPos at = ground(
                sandbox,
                BlockPos.containing(
                        start.x + forward.x * PLACE_DISTANCE, start.y, start.z + forward.z * PLACE_DISTANCE),
                16);
        return put(sandbox, alive, Vec3.atBottomCenterOf(at), sandbox.startYaw() + 180f, mounts);
    }

    /**
     * A body wearing {@code mount} dropped into the sandbox from the editor (doc 63 §11.12, §11.24): set down on the
     * floor under {@code at}, facing {@code viewer}, living or a prop as {@link #placedAlive} says.
     */
    public static Entity placeAt(SandboxLevel sandbox, ESMount mount, Vec3 at, Vec3 viewer) {
        BlockPos floor = ground(sandbox, BlockPos.containing(at), PLACE_FALL);
        return put(
                sandbox,
                placedAlive(read(mount.prefab())),
                new Vec3(at.x, floor.getY(), at.z),
                facing(at, viewer),
                List.of(mount));
    }

    /** A type the editor may put down: any a command may summon — never a player. */
    public static boolean canSpawn(EntityType<?> type) {
        return type.canSummon();
    }

    /**
     * An entity of {@code type} put down as {@link #placeAt} puts a body, made as a summoned one is (a mob dressed and
     * varied). Null when none could be made, as for a type disabled in this world.
     */
    @Nullable
    public static Entity spawnAt(SandboxLevel sandbox, EntityType<?> type, Vec3 at, Vec3 viewer) {
        Entity made = type.create(sandbox);
        if (made == null) {
            return null;
        }
        BlockPos floor = ground(sandbox, BlockPos.containing(at), PLACE_FALL);
        float facing = facing(at, viewer);
        made.moveTo(at.x, floor.getY(), at.z, facing, 0f);
        if (made instanceof LivingEntity living) {
            living.setYBodyRot(facing);
            living.setYHeadRot(facing);
        }
        if (made instanceof Mob mob) {
            // after it stands where it goes: a jockey's mount is made where its rider is
            EventHooks.finalizeMobSpawn(
                    mob, sandbox, sandbox.getCurrentDifficultyAt(floor), MobSpawnType.COMMAND, null);
        }
        return sandbox.tryAddFreshEntityWithPassengers(made) ? made : null;
    }

    /** Turned to look at {@code viewer} from {@code at}. */
    private static float facing(Vec3 at, Vec3 viewer) {
        return (float) Math.toDegrees(Math.atan2(-(viewer.x - at.x), viewer.z - at.z));
    }

    public static boolean isMountId(String id) {
        return !id.isBlank() && id.length() <= MOUNT_ID_MAX && id.equals(id.strip());
    }

    /**
     * Whether {@code player}'s simulation on {@code stage} may start them at {@code spot}
     * ({@link SimulationStage.Options#from()}): finite, where vanilla's {@code /tp} may put a player
     * ({@link Level#isInSpawnableBounds}), and inside the border the sandbox will have. For the scene being edited
     * that is the edit level's, which it is copied with; a level of its own has the game's, which reaches nearly as
     * far. Past it, a chunk would be generated out there and the player put past the border. Not limited to the build
     * height: a camera flown above a scene is a place to drop in from, as for {@code /tp}.
     */
    public static boolean isStartSpot(ServerPlayer player, SimulationStage stage, SceneEditing.Spot spot) {
        if (!spot.finite() || !Level.isInSpawnableBounds(BlockPos.containing(spot.pos()))) {
            return false;
        }
        SandboxLevel copied = stage == SimulationStage.SCENE ? SceneEditing.editLevel(player) : null;
        return copied == null || copied.getWorldBorder().isWithinBounds(spot.pos());
    }

    /**
     * Whether {@code player}'s editor may change what {@code entity} wears (doc 63 §11.24): a body in their own
     * sandbox or the scene's edit level they stand in, or themselves; never another player.
     */
    public static boolean mayChangeMounts(ServerPlayer player, Entity entity) {
        Level level = entity.level();
        return entity.isAlive()
                && (level == ownSandbox(player) || level == SceneEditing.editLevel(player))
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
     * The mount {@code id} taken off {@code entity} from {@code player}'s editor (doc 63 §11.24), any of them — a studio
     * body's own too, the body left as it is, wearing nothing; the Runtime pane lists it still, to put something on it
     * again or delete it.
     *
     * @return whether it was
     */
    public static boolean takeOff(ServerPlayer player, Entity entity, String id) {
        if (!mayChangeMounts(player, entity)) {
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
        } else if (entity instanceof ServerPlayer player) {
            // where a player is, its client says: set here alone, the next move it sends takes the body back
            player.teleportTo(player.serverLevel(), at.x, at.y, at.z, Set.of(), yaw, clamped);
        } else {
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
        // a body whose saved state has not reached its trees yet (in a frozen level, never ticked) would be taken back
        // to where that state has it, facing included, once it does
        MountStates.placedFromOutside(entity);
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

    private static Entity put(SandboxLevel sandbox, boolean alive, Vec3 at, float facing, List<ESMount> mounts) {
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
        for (ESMount mount : mounts) {
            IESEntity.of(self).addESMount(mount);
        }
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

    static void restore(ServerPlayer player, SimulationSnapshot snapshot) {
        PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
    }

    /**
     * Where they came from, a scene's edit level or preview included: frozen, the simulation went from it and goes back
     * into it (doc 65 §10.25). The overworld when that is gone or closing, or is a sandbox that is not frozen.
     */
    private static ServerLevel home(MinecraftServer server, SimulationSnapshot snapshot) {
        ServerLevel level = server.getLevel(snapshot.dimension());
        boolean welcome = level != null
                && (!(level instanceof SandboxLevel sandbox)
                        || sandbox.purpose().frozen() && !sandbox.isClosing());
        return welcome ? level : server.overworld();
    }

    private static void closeSandbox(MinecraftServer server, SimulationSnapshot snapshot) {
        if (server.getLevel(snapshot.sandbox()) instanceof SandboxLevel sandbox) {
            Sandboxes.close(sandbox);
        }
    }
}
