package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxSetup;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * A scene shown as saved, for a prefab to be simulated on it (doc 65 §10.25): a frozen level made of its file as a
 * simulation on it is, the player a spectator flying the editor's camera to where the simulation is to start. A prefab
 * simulation on that scene starts from the preview and returns to it; anything else leaves it for home first.
 */
public final class ScenePreviews {

    private ScenePreviews() {}

    @Nullable
    public static SceneEditSnapshot snapshot(ServerPlayer player) {
        SceneEditSnapshot snapshot = player.getExistingDataOrNull(ESAttachments.SCENE_PREVIEW);
        return snapshot == null || snapshot.isNone() ? null : snapshot;
    }

    public static boolean isPreviewing(ServerPlayer player) {
        return snapshot(player) != null;
    }

    /** The scene previewed, wherever the player stands (in a simulation from the preview, say). */
    public static Optional<ResourceLocation> sceneOf(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot == null ? Optional.empty() : snapshot.scene();
    }

    /** The preview's level, wherever the player stands. */
    @Nullable
    public static SandboxLevel levelOf(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot != null && player.server.getLevel(snapshot.level()) instanceof SandboxLevel level
                ? level
                : null;
    }

    /**
     * Into a preview of {@code scene}, at its start. From home the player's snapshot is taken; from a preview of
     * another scene they go straight across, that one closed and the way home kept.
     *
     * @return the preview's level, or null when refused — editing a scene, simulating, dead, or the trip refused by
     *         another mod; nothing has changed then
     * @throws IllegalArgumentException when the scene cannot be read; nothing has changed then
     */
    @Nullable
    public static SandboxLevel open(ServerPlayer player, ResourceLocation scene) {
        if (SceneEditing.isEditing(player) || Simulations.isSimulating(player) || !player.isAlive()) {
            return null;
        }
        SceneEditSnapshot was = snapshot(player);
        SandboxLevel previewing = levelOf(player);
        if (was != null && was.scene().equals(Optional.of(scene)) && previewing != null && !previewing.isClosing()) {
            tell(player);
            return previewing;
        }
        SandboxSetup setup = SceneStage.preview(player.server, scene);
        if (was == null) {
            player.stopRiding();
            if (player.isSleeping()) {
                player.stopSleepInBed(true, true);
            }
            // before the snapshot: the grid, the cursor and an open container empty into the inventory as they go
            PlayerTrips.closeMenus(player);
        }
        SandboxLevel level = Sandboxes.create(player.server, setup, player);
        // made before anyone is sent, as vanilla prepares the spawn: the trip then takes a teleport, not a generation
        level.getChunkAt(BlockPos.containing(level.start()));
        SceneEditSnapshot snapshot = was != null
                ? was.in(Optional.of(scene), level.dimension())
                : new SceneEditSnapshot(
                        player.saveWithoutId(new CompoundTag()),
                        PlayerTrips.transientModifiers(player),
                        player.level().dimension(),
                        player.position(),
                        player.getYRot(),
                        player.getXRot(),
                        Optional.of(scene),
                        level.dimension());
        player.setData(ESAttachments.SCENE_PREVIEW, snapshot);
        if (was == null) {
            PlayerTrips.unmountNow(player);
        }
        if (!PlayerTrips.move(player, level, level.start(), level.startYaw(), level.startPitch())) {
            if (was == null) {
                PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
                player.removeData(ESAttachments.SCENE_PREVIEW);
            } else {
                player.setData(ESAttachments.SCENE_PREVIEW, was);
            }
            Sandboxes.close(level);
            return null;
        }
        if (previewing != null) {
            Sandboxes.close(previewing);
        }
        arrived(player, level);
        tell(player);
        return level;
    }

    /**
     * Out of the preview as the player was, its level closed. A simulation from it is stopped first (its way home is
     * into the preview), and a dead player respawned.
     *
     * @return the player as they now are — a new object when they had to be respawned; still previewing when a move was
     *         refused
     */
    public static ServerPlayer close(ServerPlayer player) {
        if (snapshot(player) == null) {
            return player;
        }
        player = Simulations.stop(player);
        SceneEditSnapshot snapshot = snapshot(player);
        if (snapshot == null || Simulations.isSimulating(player)) {
            return player;
        }
        if (!player.isAlive()) {
            player = PlayerTrips.respawn(player);
        }
        PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
        if (!PlayerTrips.move(
                player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            // still in it, the way home kept for another try: spectator and frozen again, as on arrival
            SandboxLevel level = levelOf(player);
            if (level != null && player.level() == level) {
                arrived(player, level);
            }
            return player;
        }
        player.removeData(ESAttachments.SCENE_PREVIEW);
        closeLevel(player.server, snapshot);
        // the tick state the client has is the server's again: frozen or not, as the world is
        player.server.tickRateManager().updateJoiningPlayer(player);
        tell(player);
        return player;
    }

    /**
     * Logging out: put back home before the save is written, after any simulation from the preview has put them back
     * into it. One whose move is refused keeps the snapshot for the next login.
     */
    static void leave(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return;
        }
        PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
        ServerLevel home = home(player.server, snapshot);
        if (player.isRemoved()) {
            player.setServerLevel(home);
            player.moveTo(
                    snapshot.position().x,
                    snapshot.position().y,
                    snapshot.position().z,
                    snapshot.yRot(),
                    snapshot.xRot());
            player.removeData(ESAttachments.SCENE_PREVIEW);
        } else if (PlayerTrips.move(player, home, snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            player.removeData(ESAttachments.SCENE_PREVIEW);
        }
        closeLevel(player.server, snapshot);
    }

    /** Logging in with a snapshot: the server stopped without letting them out, or a move home was refused. */
    static void recover(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return;
        }
        PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
        if (PlayerTrips.move(
                player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            player.removeData(ESAttachments.SCENE_PREVIEW);
            closeLevel(player.server, snapshot);
        }
        tell(player);
    }

    /**
     * Back in the preview from a simulation: puts right what the game resends any arriving player (the server's tick
     * state, unfrozen).
     */
    static void cameBack(ServerPlayer player) {
        SandboxLevel level = levelOf(player);
        if (level != null && player.level() == level) {
            arrived(player, level);
        }
    }

    /** A spectator, so they change nothing; the level's frozen tick state sent so it stands still for their client. */
    private static void arrived(ServerPlayer player, SandboxLevel level) {
        player.setGameMode(GameType.SPECTATOR);
        Sandboxes.sendTicks(player, level);
    }

    private static ServerLevel home(MinecraftServer server, SceneEditSnapshot snapshot) {
        ServerLevel level = server.getLevel(snapshot.dimension());
        return level != null && !(level instanceof SandboxLevel) ? level : server.overworld();
    }

    private static void closeLevel(MinecraftServer server, SceneEditSnapshot snapshot) {
        if (server.getLevel(snapshot.level()) instanceof SandboxLevel level
                && level.purpose() == SandboxPurpose.SCENE_PREVIEW) {
            Sandboxes.close(level);
        }
    }

    /**
     * A scene's objects as its file has them, read once for a preview of it (doc 69 §31).
     *
     * @param ids   every object's id, riders' included
     * @param saves each object (not its riders) by its id
     */
    public record FileObjects(Set<UUID> ids, Map<UUID, CompoundTag> saves) {

        public static final FileObjects NONE = new FileObjects(Set.of(), Map.of());
    }

    /** {@link FileObjects#NONE} when the scene cannot be read. */
    public static FileObjects objectsOf(ResourceLocation scene) {
        CompoundTag file;
        try {
            file = SceneFile.read(SceneLoader.fileFor(SceneLoader.checkId(scene)));
        } catch (IllegalArgumentException e) {
            return FileObjects.NONE;
        }
        if (file == null) {
            return FileObjects.NONE;
        }
        Set<UUID> ids = new HashSet<>();
        Map<UUID, CompoundTag> saves = new HashMap<>();
        ListTag objects = SceneFile.objects(file);
        for (int i = 0; i < objects.size(); i++) {
            CompoundTag save = objects.getCompound(i);
            idsIn(save, ids);
            if (save.hasUUID(Entity.UUID_TAG)) {
                saves.put(save.getUUID(Entity.UUID_TAG), save);
            }
        }
        return new FileObjects(Set.copyOf(ids), Map.copyOf(saves));
    }

    /**
     * Brings an object the scene keeps for later ({@link SceneObjects#SPAWN_LATER}) into a preview of it, as a world it
     * is put into brings one in when the game asks (doc 69 §31): for a sequence previewed there to have it play a
     * role. With its id in the scene for its UUID, as every object in a preview has; its riders with it. Null when it
     * is no object kept for later, is in already, or could not be made or added.
     */
    @Nullable
    public static Entity bringInKept(SandboxLevel level, @Nullable CompoundTag save) {
        if (level.purpose() != SandboxPurpose.SCENE_PREVIEW
                || save == null
                || !SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER)
                || !save.hasUUID(Entity.UUID_TAG)
                || level.getEntity(save.getUUID(Entity.UUID_TAG)) != null) {
            return null;
        }
        Entity made = EntityType.loadEntityRecursive(SceneObjects.unmarked(save.copy()), level, entity -> entity);
        return made != null && level.tryAddFreshEntityWithPassengers(made) ? made : null;
    }

    private static void idsIn(CompoundTag save, Set<UUID> into) {
        if (save.hasUUID(Entity.UUID_TAG)) {
            into.add(save.getUUID(Entity.UUID_TAG));
        }
        ListTag riders = save.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < riders.size(); i++) {
            idsIn(riders.getCompound(i), into);
        }
    }

    /** Tells the player's client what they preview now. */
    public static void tell(ServerPlayer player) {
        ESPackets.sendTo(player, new SimulationPayloads.Previewing(sceneOf(player), "", ""));
    }
}
