package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxSetup;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Editing a scene in an edit level of its own (doc 65 §10.3): a sandbox made of the scene's background with its terrain
 * on it, frozen, entered in creative and left as the player was. Server thread only.
 */
public final class SceneEditing {

    /**
     * An open edit level's: its history; what its unsaved blocks are kept under should its player leave the world, and
     * the document's settings as its editor last said, for the bounds to keep; and what its file was last written
     * with — the history's revision and the bounds — as the editor says once the write succeeded.
     */
    private static final class Editing {

        final SceneEditHistory history;
        String recoveryKey;
        SceneSettings settings;
        /** -1 for a level unsaved from the start: made of kept blocks, or carried over from one with unsaved blocks. */
        int savedRevision;
        /** Null with a level unsaved from the start. */
        @Nullable
        BoundingBox savedBounds;

        Editing(SceneEditHistory history, String recoveryKey, SceneSettings settings, Saved saved) {
            this.history = history;
            this.recoveryKey = recoveryKey;
            this.settings = settings;
            this.savedRevision = saved.revision();
            this.savedBounds = saved.bounds();
        }

        /** Blocks changed since the file was written, or bounds moved over blocks it does not have. */
        boolean unsaved() {
            return history.revision() != savedRevision || !settings.bounds().equals(savedBounds);
        }
    }

    /** What a save reads: the level's blocks inside the bounds, and the history's revision they are as of. */
    public record Captured(CompoundTag terrain, int revision) {}

    /** What a new level's file holds of it: as made, a level of the file is saved, one of kept blocks never was. */
    private record Saved(int revision, @Nullable BoundingBox bounds) {

        static final Saved NEVER = new Saved(-1, null);
    }

    private static final Map<ResourceKey<Level>, Editing> LEVELS = new HashMap<>();

    private SceneEditing() {}

    @Nullable
    public static SceneEditSnapshot snapshot(ServerPlayer player) {
        SceneEditSnapshot snapshot = player.getExistingDataOrNull(ESAttachments.SCENE_EDIT);
        return snapshot == null || snapshot.isNone() ? null : snapshot;
    }

    public static boolean isEditing(ServerPlayer player) {
        return snapshot(player) != null;
    }

    /** The edit level the player is editing in and stands in; null otherwise. */
    @Nullable
    public static SandboxLevel editLevel(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot != null
                        && player.level() instanceof SandboxLevel level
                        && level.dimension().equals(snapshot.level())
                ? level
                : null;
    }

    /** The scene's terrain as its file has it; empty for a scene never saved, or one that cannot be read. */
    public static SceneTerrain readTerrain(MinecraftServer server, Optional<ResourceLocation> scene) {
        if (scene.isEmpty()) {
            return SceneTerrain.EMPTY;
        }
        CompoundTag file = SceneFile.read(SceneLoader.fileFor(scene.get()));
        return file == null ? SceneTerrain.EMPTY : SceneTerrain.read(SceneFile.terrain(file), server.registryAccess());
    }

    /** The blocks kept under {@code key} ({@link SceneRecovery}); null when nothing is kept there, or it cannot be read. */
    @Nullable
    public static SceneTerrain readKept(MinecraftServer server, String key) {
        CompoundTag kept = SceneRecovery.read(key);
        return kept == null ? null : SceneTerrain.read(SceneFile.terrain(kept), server.registryAccess());
    }

    /**
     * Whether the bounds are inside the build height of the level {@code settings}' background makes: what is outside it
     * the level cannot hold, so going there would lose it.
     */
    public static boolean fitsHeight(MinecraftServer server, SceneSettings settings) {
        DimensionType type = settings.background().type(server).value();
        BoundingBox bounds = settings.bounds();
        return bounds.minY() >= type.minY() && bounds.maxY() < type.minY() + type.height();
    }

    /**
     * Into a new edit level made of {@code settings}' background with {@code terrain} on it. From an edit level already
     * open, straight from the one to the other — the trip home skipped, the way home kept.
     *
     * @param recoveryKey what the level's unsaved blocks are kept under should the player leave the world
     * @param restored    {@code terrain} is kept blocks, not the scene's file: unsaved from the start
     * @return the edit level, or null when the player could not be moved or is simulating — nothing has changed then
     */
    @Nullable
    public static SandboxLevel open(
            ServerPlayer player,
            Optional<ResourceLocation> scene,
            SceneSettings settings,
            SceneTerrain terrain,
            String recoveryKey,
            boolean restored) {
        if (Simulations.isSimulating(player)) {
            return null;
        }
        Saved saved = restored ? Saved.NEVER : new Saved(0, settings.bounds());
        SceneEditSnapshot editing = snapshot(player);
        SandboxLevel old = editLevel(player);
        if (editing != null && old != null) {
            return switchLevel(player, editing, old, scene, settings, terrain, recoveryKey, saved, false);
        }
        if (editing != null) {
            player = close(player);
            if (isEditing(player)) {
                return null;
            }
        } else if (!player.isAlive()) {
            player = PlayerTrips.respawn(player);
        }
        player.stopRiding();
        if (player.isSleeping()) {
            player.stopSleepInBed(true, true);
        }
        SandboxLevel level = create(player, settings, terrain, recoveryKey, saved);
        PlayerTrips.closeMenus(player);
        var snapshot = new SceneEditSnapshot(
                player.saveWithoutId(new CompoundTag()),
                PlayerTrips.transientModifiers(player),
                player.level().dimension(),
                player.position(),
                player.getYRot(),
                player.getXRot(),
                scene,
                level.dimension());
        player.setData(ESAttachments.SCENE_EDIT, snapshot);
        PlayerTrips.unmountNow(player);
        if (!PlayerTrips.move(player, level, entry(level), level.startYaw(), level.startPitch())) {
            PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
            player.removeData(ESAttachments.SCENE_EDIT);
            closeLevel(level);
            return null;
        }
        arrived(player, level);
        tell(player);
        return level;
    }

    /**
     * Into a new edit level for new settings — another background — made of what the open one has inside the bounds;
     * the open one closed. The player's snapshot stays the one taken going in. History starts over: its steps name
     * blocks of the level that is gone.
     *
     * @return the new edit level, or null when the player is not editing or could not be moved
     */
    @Nullable
    public static SandboxLevel reopen(ServerPlayer player, SceneSettings settings) {
        SceneEditSnapshot snapshot = snapshot(player);
        SandboxLevel old = editLevel(player);
        Editing editing = old == null ? null : LEVELS.get(old.dimension());
        if (snapshot == null || editing == null) {
            return null;
        }
        // unsaved blocks carried over stay unsaved: the new level's history starts at nothing done
        return switchLevel(
                player,
                snapshot,
                old,
                snapshot.scene(),
                settings,
                SceneTerrain.capture(old, settings.bounds()),
                editing.recoveryKey,
                editing.unsaved() ? Saved.NEVER : new Saved(0, editing.savedBounds),
                true);
    }

    /**
     * From the edit level {@code old} straight into a new one, which the player's snapshot then names; {@code old}
     * closed. The client hears of the new level only — never of being home in between, which would part it from the
     * scene asking.
     *
     * @param stay where the player is in {@code old}, as when the same scene is made again; else at the new one's entry
     */
    @Nullable
    private static SandboxLevel switchLevel(
            ServerPlayer player,
            SceneEditSnapshot snapshot,
            SandboxLevel old,
            Optional<ResourceLocation> scene,
            SceneSettings settings,
            SceneTerrain terrain,
            String recoveryKey,
            Saved saved,
            boolean stay) {
        SandboxLevel level = create(player, settings, terrain, recoveryKey, saved);
        player.setData(ESAttachments.SCENE_EDIT, snapshot.in(scene, level.dimension()));
        boolean moved = stay
                ? PlayerTrips.move(player, level, player.position(), player.getYRot(), player.getXRot())
                : PlayerTrips.move(player, level, entry(level), level.startYaw(), level.startPitch());
        if (!moved) {
            player.setData(ESAttachments.SCENE_EDIT, snapshot);
            closeLevel(level);
            return null;
        }
        closeLevel(old);
        arrived(player, level);
        tell(player);
        return level;
    }

    /**
     * Out of the edit level as the player was, the level closed. A dead player is respawned first.
     *
     * @return the player as they now are — a new object when they had to be respawned; still editing when the move
     *         home was refused
     */
    public static ServerPlayer close(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return player;
        }
        if (!player.isAlive()) {
            player = PlayerTrips.respawn(player);
        }
        PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
        if (!PlayerTrips.move(
                player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            return player;
        }
        player.removeData(ESAttachments.SCENE_EDIT);
        closeLevel(player.server, snapshot);
        // a level's tick state is the server's again: frozen or not, as the world is
        player.server.tickRateManager().updateJoiningPlayer(player);
        tell(player);
        return player;
    }

    /**
     * Logging out: put back before the save is written. One whose move is refused keeps the snapshot for the next
     * login. The level's unsaved blocks kept first: it goes, and its editor, which could not ask, still has the scene.
     */
    static void leave(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        if (snapshot == null) {
            return;
        }
        if (player.server.getLevel(snapshot.level()) instanceof SandboxLevel level) {
            keepUnsaved(level);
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
            player.removeData(ESAttachments.SCENE_EDIT);
        } else if (PlayerTrips.move(player, home, snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            player.removeData(ESAttachments.SCENE_EDIT);
        }
        closeLevel(player.server, snapshot);
    }

    static void respawned(ServerPlayer player) {
        SandboxLevel level = editLevel(player);
        if (level != null) {
            arrived(player, level);
        }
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
            player.removeData(ESAttachments.SCENE_EDIT);
            closeLevel(player.server, snapshot);
        }
    }

    /**
     * What the player's edit level has inside {@code bounds}, as a scene file keeps it, for a save. Not saved by being
     * read: the file may yet fail to be written — {@link #saved} once it was. Null when not editing.
     */
    @Nullable
    public static Captured captureTerrain(ServerPlayer player, BoundingBox bounds) {
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        return editing == null
                ? null
                : new Captured(
                        SceneTerrain.capture(level, bounds).write(level.registryAccess()), editing.history.revision());
    }

    /**
     * The scene's file written with what {@link #captureTerrain} read at {@code revision}, inside {@code settings}'
     * bounds: nothing to keep should the world be left now — unless the blocks change again. Saved for the first time or
     * as another, it is {@code scene} and kept by {@code recoveryKey} from now on.
     */
    public static void saved(
            ServerPlayer player,
            Optional<ResourceLocation> scene,
            int revision,
            SceneSettings settings,
            String recoveryKey) {
        SceneEditSnapshot snapshot = snapshot(player);
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (snapshot == null || editing == null || !SceneSettings.fitsWidth(settings.bounds())) {
            return;
        }
        editing.savedRevision = revision;
        editing.savedBounds = settings.bounds();
        editing.settings = settings;
        editing.recoveryKey = recoveryKey;
        if (!scene.equals(snapshot.scene())) {
            player.setData(ESAttachments.SCENE_EDIT, snapshot.in(scene, snapshot.level()));
            tell(player);
        }
    }

    /**
     * The document's settings and recovery key as they now are: the bounds its unsaved blocks would be kept by, and
     * under what — a scene saved for the first time, or as another, is kept by its id.
     */
    public static void settingsChanged(ServerPlayer player, SceneSettings settings, String recoveryKey) {
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (editing == null) {
            return;
        }
        editing.recoveryKey = recoveryKey;
        if (SceneSettings.fitsWidth(settings.bounds())) {
            editing.settings = settings;
        }
    }

    /** Its unsaved blocks inside the bounds kept under its recovery key, before it goes. */
    private static void keepUnsaved(SandboxLevel level) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing == null || !editing.unsaved()) {
            return;
        }
        CompoundTag terrain =
                SceneTerrain.capture(level, editing.settings.bounds()).write(level.registryAccess());
        if (!SceneRecovery.write(editing.recoveryKey, editing.settings, terrain)) {
            EntityStudio.LOGGER.error("[es] the scene's unsaved blocks could not be kept: {}", editing.recoveryKey);
        }
    }

    /** How many times the player's edit level's blocks have changed; 0 when not editing. */
    public static int revision(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        Editing editing = snapshot == null ? null : LEVELS.get(snapshot.level());
        return editing == null ? 0 : editing.history.revision();
    }

    /** Puts back what a history step changed. @return whether the player has that step */
    public static boolean undo(ServerPlayer player, int step) {
        SceneEditHistory history = history(player);
        boolean done = history != null && history.undo(step);
        if (done) {
            tell(player);
        }
        return done;
    }

    public static boolean redo(ServerPlayer player, int step) {
        SceneEditHistory history = history(player);
        boolean done = history != null && history.redo(step);
        if (done) {
            tell(player);
        }
        return done;
    }

    /** Each edit level's changes made since the last, sent to its owner as steps. */
    static void flushHistories(MinecraftServer server) {
        for (var entry : LEVELS.entrySet()) {
            if (server.getLevel(entry.getKey()) instanceof SandboxLevel level) {
                entry.getValue().history.flush(server.getPlayerList().getPlayer(level.owner()));
            }
        }
    }

    static void clearHistories() {
        LEVELS.values().forEach(editing -> editing.history.stop());
        LEVELS.clear();
    }

    @Nullable
    private static SceneEditHistory history(ServerPlayer player) {
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        return editing == null ? null : editing.history;
    }

    private static SandboxLevel create(
            ServerPlayer player, SceneSettings settings, SceneTerrain terrain, String recoveryKey, Saved saved) {
        MinecraftServer server = player.server;
        SceneBackground background = settings.background();
        BoundingBox bounds = settings.bounds();
        Vec3 above = new Vec3(
                bounds.getCenter().getX() + 0.5,
                bounds.maxY() + 1,
                bounds.getCenter().getZ() + 0.5);
        SandboxLevel level = Sandboxes.create(
                server,
                new SandboxSetup(
                        SandboxPurpose.SCENE_EDIT,
                        background.type(server),
                        new SceneChunkGenerator(background.generator(server), terrain),
                        null,
                        background.flatSky(),
                        above,
                        0f,
                        20f,
                        settings.dayTime()),
                player);
        // made before anyone is sent, as vanilla prepares the spawn: the trip then takes a teleport, not a generation
        level.getChunkAt(BlockPos.containing(above));
        LEVELS.put(level.dimension(), new Editing(new SceneEditHistory(level), recoveryKey, settings, saved));
        return level;
    }

    /**
     * On whatever stands at the middle of the bounds — the scene's floor, or the background's — or above the bounds
     * where nothing does, over the void.
     */
    private static Vec3 entry(SandboxLevel level) {
        Vec3 above = level.start();
        int ground =
                level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(above.x), (int) Math.floor(above.z));
        return ground > level.getMinBuildHeight() && ground <= above.y ? new Vec3(above.x, ground, above.z) : above;
    }

    /** In creative, flying, its clock and everything in it standing still on this player's client too. */
    private static void arrived(ServerPlayer player, SandboxLevel level) {
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.connection.send(ClientboundTickingStatePacket.from(level.tickRateManager()));
    }

    private static ServerLevel home(MinecraftServer server, SceneEditSnapshot snapshot) {
        ServerLevel level = server.getLevel(snapshot.dimension());
        return level != null && !(level instanceof SandboxLevel) ? level : server.overworld();
    }

    private static void closeLevel(MinecraftServer server, SceneEditSnapshot snapshot) {
        if (server.getLevel(snapshot.level()) instanceof SandboxLevel level) {
            closeLevel(level);
        }
    }

    private static void closeLevel(SandboxLevel level) {
        Editing editing = LEVELS.remove(level.dimension());
        if (editing != null) {
            editing.history.stop();
        }
        Sandboxes.close(level);
    }

    static void tell(ServerPlayer player) {
        ESPackets.sendTo(player, state(player));
    }

    static SceneEditPayloads.State state(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot == null
                ? SceneEditPayloads.State.IDLE
                : new SceneEditPayloads.State(
                        true, snapshot.scene(), Optional.of(snapshot.level().location()), revision(player), "", "");
    }
}
