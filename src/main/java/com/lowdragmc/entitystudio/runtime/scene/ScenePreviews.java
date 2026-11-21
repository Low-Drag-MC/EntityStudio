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
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * A scene shown as it is saved, for a prefab to be simulated on it (doc 65 §10.25): a level made of its file as a
 * simulation on it is, frozen, its player a spectator — looking round it, flying the editor's camera to where the
 * simulation is to start. A simulation of a prefab on that scene goes from the preview and back into it; anything
 * else leaves it first, for home.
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

    /** The scene previewed, wherever the player stands — in a simulation from the preview, say; none when not. */
    public static Optional<ResourceLocation> sceneOf(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot == null ? Optional.empty() : snapshot.scene();
    }

    /** The preview's level, wherever the player stands; null when they have none. */
    @Nullable
    public static SandboxLevel levelOf(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot != null && player.server.getLevel(snapshot.level()) instanceof SandboxLevel level
                ? level
                : null;
    }

    /**
     * Into a preview of {@code scene}, entered at its start: from home, the player's snapshot taken; from a preview of
     * another scene, straight across, that one closed and the way home kept.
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
     * Out of the preview as the player was, its level closed — a simulation from it stopped first, its way home being into
     * the preview. A dead player is respawned first.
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
            // still in it, the way home kept for another try: as it has its players, nothing in it theirs to change
            SandboxLevel level = levelOf(player);
            if (level != null && player.level() == level) {
                arrived(player, level);
            }
            return player;
        }
        player.removeData(ESAttachments.SCENE_PREVIEW);
        closeLevel(player.server, snapshot);
        // a level's tick state is the server's again: frozen or not, as the world is
        player.server.tickRateManager().updateJoiningPlayer(player);
        tell(player);
        return player;
    }

    /**
     * Logging out: put back before the save is written — after a simulation from the preview was put back into it. One
     * whose move is refused keeps the snapshot for the next login.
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
     * In the preview again, back from a simulation from it: what the game resends a player arriving anywhere — the
     * server's tick state, unfrozen — put right.
     */
    static void cameBack(ServerPlayer player) {
        SandboxLevel level = levelOf(player);
        if (level != null && player.level() == level) {
            arrived(player, level);
        }
    }

    /** A spectator, nothing in the level changed by them; its clock and everything in it standing still for them too. */
    private static void arrived(ServerPlayer player, SandboxLevel level) {
        player.setGameMode(GameType.SPECTATOR);
        player.connection.send(ClientboundTickingStatePacket.from(level.tickRateManager()));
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

    /** The player's client told what they preview now. */
    public static void tell(ServerPlayer player) {
        ESPackets.sendTo(player, new SimulationPayloads.Previewing(sceneOf(player), "", ""));
    }
}
