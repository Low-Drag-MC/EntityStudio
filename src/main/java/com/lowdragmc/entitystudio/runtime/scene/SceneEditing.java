package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxSetup;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import io.netty.buffer.ByteBuf;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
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
     * An open edit level: its objects and history, the key its unsaved changes are kept under should its player leave
     * the world, the document's settings as its editor last sent them, and what its file was last written with.
     */
    private static final class Editing {

        final SandboxLevel level;
        final SceneObjects objects;
        final SceneEditHistory history;
        String recoveryKey;
        SceneSettings settings;
        /** -1 for a level unsaved from the start: made of kept blocks, or carried over from one with unsaved blocks. */
        int savedRevision;
        /** Null with a level unsaved from the start. */
        @Nullable
        BoundingBox savedBounds;
        /** The bounds whose chunks are held loaded. */
        @Nullable
        private BoundingBox held;

        Editing(SandboxLevel level, SceneObjects objects, String recoveryKey, SceneSettings settings, Saved saved) {
            this.level = level;
            this.objects = objects;
            this.history = new SceneEditHistory(level, objects);
            this.recoveryKey = recoveryKey;
            this.savedRevision = saved.revision();
            this.savedBounds = saved.bounds();
            setSettings(settings);
        }

        void setSettings(SceneSettings settings) {
            this.settings = settings;
            hold(settings.bounds());
        }

        /**
         * Keeps the chunks inside {@code bounds} loaded while the scene is edited, the player away simulating it too:
         * an object in an unloaded chunk is in no lookup, and undoing it would take out nothing.
         */
        private void hold(BoundingBox bounds) {
            if (bounds.equals(held)) {
                return;
            }
            ServerChunkCache chunks = level.getChunkSource();
            if (held != null) {
                SceneClips.columns(held).forEach(pos -> chunks.removeRegionTicket(SCENE_AREA, pos, 0, pos));
            }
            SceneClips.columns(bounds).forEach(pos -> chunks.addRegionTicket(SCENE_AREA, pos, 0, pos));
            held = bounds;
        }

        /** Changed since the file was written, or bounds moved over what it does not have. */
        boolean unsaved() {
            return history.revision() != savedRevision || !settings.bounds().equals(savedBounds);
        }

        /**
         * Its objects read again from {@code level}, those a sequence previewed there plays on read where they stand in
         * the scene, not where the sequence has them that moment (doc 69 §33).
         */
        void refresh(SandboxLevel level) {
            SequencePreviews.asItStood(level, () -> {
                objects.refresh(level);
                return null;
            });
        }

        /**
         * Its blocks and objects inside {@code bounds} as a scene file keeps them, with this tick's changes and any
         * paste still going in.
         */
        Captured capture(SandboxLevel level, BoundingBox bounds, @Nullable ServerPlayer owner) {
            ScenePlacing.finish(level);
            history.flush(owner);
            refresh(level);
            return new Captured(
                    SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                    objects.write(bounds),
                    history.revision());
        }
    }

    /** What a level is made of: a scene file's terrain and objects, or what was kept of an edit level. */
    public record Contents(SceneTerrain terrain, SceneObjects objects) {

        public static Contents empty() {
            return new Contents(SceneTerrain.EMPTY, SceneObjects.read(new ListTag()));
        }

        @Nullable
        static Contents of(@Nullable CompoundTag file, MinecraftServer server) {
            return file == null
                    ? null
                    : new Contents(
                            SceneTerrain.read(SceneFile.terrain(file), server.registryAccess()),
                            SceneObjects.read(SceneFile.objects(file)));
        }
    }

    /** A save's read of the level: blocks and objects inside the bounds, and the history revision they are as of. */
    public record Captured(CompoundTag terrain, ListTag objects, int revision) {}

    /** What a new level counts as saved: one made of the scene's file is saved as made; one of kept blocks, never. */
    private record Saved(int revision, @Nullable BoundingBox bounds) {

        static final Saved NEVER = new Saved(-1, null);
    }

    private static final Map<ResourceKey<Level>, Editing> LEVELS = new HashMap<>();

    private static final TicketType<ChunkPos> SCENE_AREA =
            TicketType.create("es_scene_area", Comparator.comparingLong(ChunkPos::toLong));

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
        SandboxLevel level = levelOf(player);
        return level != null && player.level() == level ? level : null;
    }

    /** The edit level the player is editing, wherever they stand — in a simulation of it, say; null otherwise. */
    @Nullable
    public static SandboxLevel levelOf(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        return snapshot != null && player.server.getLevel(snapshot.level()) instanceof SandboxLevel level
                ? level
                : null;
    }

    /**
     * The scene as its file has it; empty for a scene never saved. Null when its file cannot be read or is gone: an
     * empty level opened instead would be saved over that file.
     */
    @Nullable
    public static Contents readContents(MinecraftServer server, Optional<ResourceLocation> scene) {
        return scene.isEmpty()
                ? Contents.empty()
                : Contents.of(SceneFile.read(SceneLoader.fileFor(scene.get())), server);
    }

    /** What was kept under {@code key} ({@link SceneRecovery}); null when nothing is, or it cannot be read. */
    @Nullable
    public static Contents readKept(MinecraftServer server, String key) {
        return Contents.of(SceneRecovery.read(key), server);
    }

    /**
     * Into a new edit level made of {@code settings}' background with {@code contents} on it. From an edit level
     * already open, straight from one to the other: the trip home skipped, the snapshot taken going in kept.
     *
     * @param recoveryKey what the level's unsaved changes are kept under should the player leave the world
     * @param restored    {@code contents} were kept, not the scene's file: unsaved from the start
     * @return the edit level, or null when the player is simulating or could not be moved
     */
    @Nullable
    public static SandboxLevel open(
            ServerPlayer player,
            Optional<ResourceLocation> scene,
            SceneSettings settings,
            Contents contents,
            String recoveryKey,
            boolean restored) {
        if (Simulations.isSimulating(player)) {
            return null;
        }
        // a preview left first (doc 65 §10.25): the snapshot going in is of the player as they are at home
        if (ScenePreviews.isPreviewing(player)) {
            player = ScenePreviews.close(player);
            if (ScenePreviews.isPreviewing(player)) {
                return null;
            }
        }
        Saved saved = restored ? Saved.NEVER : new Saved(0, settings.bounds());
        SceneEditSnapshot editing = snapshot(player);
        SandboxLevel old = editLevel(player);
        if (editing != null && old != null) {
            return switchLevel(player, editing, old, scene, settings, contents, recoveryKey, saved, false);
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
        SandboxLevel level = create(player, settings, contents, recoveryKey, saved);
        return enter(player, scene, level, entry(level), level.startYaw(), level.startPitch());
    }

    /**
     * Into a new edit level copying the world the player stands in, read through to it as needed like the "This World"
     * simulation's copy, entered where they stand: a new scene started from the current world. What the bounds hold
     * when saved is the scene; opened again, it stands on its background. Unsaved from the start.
     *
     * @return the edit level, or null when the player is in a sandbox, editing, simulating, or could not be moved
     */
    @Nullable
    public static SandboxLevel openFromWorld(ServerPlayer player, SceneSettings settings, String recoveryKey) {
        if (!Simulations.isSimulating(player) && ScenePreviews.isPreviewing(player)) {
            player = ScenePreviews.close(player);
        }
        if (Simulations.isSimulating(player) || isEditing(player) || player.level() instanceof SandboxLevel) {
            return null;
        }
        if (!player.isAlive()) {
            player = PlayerTrips.respawn(player);
        }
        player.stopRiding();
        if (player.isSleeping()) {
            player.stopSleepInBed(true, true);
        }
        ServerLevel source = player.serverLevel();
        SandboxLevel level = Sandboxes.create(
                player.server,
                new SandboxSetup(
                        SandboxPurpose.SCENE_EDIT,
                        source.dimensionTypeRegistration(),
                        // wrapped so a chunk the world never had spawns no animals, which would become objects
                        new SceneChunkGenerator(
                                source.getChunkSource().getGenerator(),
                                SceneTerrain.EMPTY,
                                SceneObjects.Generation.NONE),
                        source,
                        source.isFlat(),
                        player.position(),
                        player.getYRot(),
                        player.getXRot(),
                        source.getDayTime()),
                player);
        LEVELS.put(
                level.dimension(),
                new Editing(level, SceneObjects.read(new ListTag()), recoveryKey, settings, Saved.NEVER));
        level.getChunkAt(player.blockPosition());
        return enter(player, Optional.empty(), level, player.position(), player.getYRot(), player.getXRot());
    }

    /** The player's snapshot taken and the player moved into {@code level}; null, and nothing changed, when refused. */
    @Nullable
    private static SandboxLevel enter(
            ServerPlayer player,
            Optional<ResourceLocation> scene,
            SandboxLevel level,
            Vec3 at,
            float yRot,
            float xRot) {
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
        if (!PlayerTrips.move(player, level, at, yRot, xRot)) {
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
     * Into a new edit level for new settings (another background), made of what the open one has inside the bounds;
     * the open one closed, the snapshot taken going in kept. History starts over: its steps name blocks of the level
     * that is gone.
     *
     * @return the new edit level, or null when the player is not editing or could not be moved
     */
    @Nullable
    public static SandboxLevel reopen(ServerPlayer player, SceneSettings settings) {
        SceneEditSnapshot snapshot = snapshot(player);
        SandboxLevel old = editLevel(player);
        Editing editing = old == null ? null : LEVELS.get(old.dimension());
        if (snapshot == null || editing == null || Simulations.isSimulating(player)) {
            return null;
        }
        ScenePlacing.finish(old);
        editing.history.flush(player);
        editing.refresh(old);
        // what was unsaved stays unsaved: the new level's history starts at nothing done
        return switchLevel(
                player,
                snapshot,
                old,
                snapshot.scene(),
                settings,
                new Contents(SceneTerrain.capture(old, settings.bounds()), editing.objects.copy()),
                editing.recoveryKey,
                editing.unsaved() ? Saved.NEVER : new Saved(0, editing.savedBounds),
                true);
    }

    /**
     * From the edit level {@code old} straight into a new one, which the snapshot then names; {@code old} closed. The
     * client hears only of the new level, never of being home in between, which would part it from the scene asking.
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
            Contents contents,
            String recoveryKey,
            Saved saved,
            boolean stay) {
        SandboxLevel level = create(player, settings, contents, recoveryKey, saved);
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
     * Out of the edit level as the player was, the level closed; a dead player respawned first. Restored only once
     * home: one whose move home is refused stays in the edit level as it has them, not with their own game mode and
     * inventory in it.
     *
     * @return the player as they now are — a new object when respawned; still editing when the move home was refused
     */
    public static ServerPlayer close(ServerPlayer player) {
        if (snapshot(player) == null) {
            return player;
        }
        // a simulation of the scene first: its way home is into the edit level about to go
        player = Simulations.stop(player);
        SceneEditSnapshot snapshot = snapshot(player);
        if (snapshot == null || Simulations.isSimulating(player)) {
            return player;
        }
        if (!player.isAlive()) {
            player = PlayerTrips.respawn(player);
        }
        if (!PlayerTrips.move(
                player, home(player.server, snapshot), snapshot.position(), snapshot.yRot(), snapshot.xRot())) {
            return player;
        }
        PlayerTrips.restore(player, snapshot.player(), snapshot.transientModifiers());
        // what a dimension change sends its client (abilities, the slot held) went before the save was read back
        player.onUpdateAbilities();
        player.server.getPlayerList().sendAllPlayerInfo(player);
        player.removeData(ESAttachments.SCENE_EDIT);
        closeLevel(player.server, snapshot);
        // the server's own tick state again, frozen or not, in place of the edit level's
        player.server.tickRateManager().updateJoiningPlayer(player);
        tell(player);
        return player;
    }

    /**
     * Logging out: restored before the save is written; one whose move is refused keeps the snapshot for the next
     * login. The level's unsaved blocks are kept first: it goes, and its editor could not ask.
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

    /**
     * Back in the edit level, by a respawn or from a simulation of it: arriving anywhere, the game resends the server's
     * tick state, unfrozen, so the level's is sent again.
     */
    static void cameBack(ServerPlayer player) {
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
     * The player's edit level inside {@code bounds} as a scene file keeps it, for a save. Reading it does not mark it
     * saved, since the write may yet fail: {@link #saved} does, once written. Null when not editing.
     */
    @Nullable
    public static Captured captureTerrain(ServerPlayer player, BoundingBox bounds) {
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        return editing == null ? null : editing.capture(level, bounds, player);
    }

    /**
     * The scene's file was written with what {@link #captureTerrain} read at {@code revision}, inside {@code settings}'
     * bounds: nothing to keep should the world be left now, unless the blocks change again. Saved for the first time
     * or as another, it is {@code scene}, kept under {@code recoveryKey}, from now on.
     */
    public static void saved(
            ServerPlayer player,
            Optional<ResourceLocation> scene,
            int revision,
            SceneSettings settings,
            String recoveryKey) {
        SceneEditSnapshot snapshot = snapshot(player);
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (snapshot == null || editing == null || !SceneSettings.fitsWidth(settings.bounds())) {
            return;
        }
        editing.savedRevision = revision;
        editing.savedBounds = settings.bounds();
        editing.setSettings(settings);
        editing.recoveryKey = recoveryKey;
        if (!scene.equals(snapshot.scene())) {
            player.setData(ESAttachments.SCENE_EDIT, snapshot.in(scene, snapshot.level()));
            tell(player);
        }
    }

    /**
     * The document's settings and recovery key as they now are: the bounds its unsaved blocks would be kept by, and the
     * key (a scene saved for the first time, or as another, is kept by its id).
     */
    public static void settingsChanged(ServerPlayer player, SceneSettings settings, String recoveryKey) {
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (editing == null) {
            return;
        }
        editing.recoveryKey = recoveryKey;
        if (SceneSettings.fitsWidth(settings.bounds())) {
            editing.setSettings(settings);
        }
    }

    /** Its unsaved changes inside the bounds kept under its recovery key, before it goes. */
    private static void keepUnsaved(SandboxLevel level) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing == null) {
            return;
        }
        // this tick's changes and any paste going in counted before asking whether anything is unsaved
        ScenePlacing.finish(level);
        editing.history.flush(null);
        if (!editing.unsaved()) {
            return;
        }
        Captured captured = editing.capture(level, editing.settings.bounds(), null);
        if (!SceneRecovery.write(editing.recoveryKey, editing.settings, captured.terrain(), captured.objects())) {
            EntityStudio.LOGGER.error("[es] the scene's unsaved changes could not be kept: {}", editing.recoveryKey);
        }
    }

    /** The player's edit level's history revision, counting every step, undo and redo; 0 when not editing. */
    public static int revision(ServerPlayer player) {
        SceneEditSnapshot snapshot = snapshot(player);
        Editing editing = snapshot == null ? null : LEVELS.get(snapshot.level());
        return editing == null ? 0 : editing.history.revision();
    }

    /**
     * The id of the player's edit level, which its history steps' ids count within. Unlike its dimension, which a level
     * made later may be given again, no other level has it. Null when not editing.
     */
    @Nullable
    public static UUID levelId(ServerPlayer player) {
        SceneEditHistory history = history(player);
        return history == null ? null : history.id();
    }

    /**
     * Puts back what a history step changed. A paste still going in is finished first, as a step of its own after the
     * ones the editor's History showed.
     *
     * @return whether the player has that step
     */
    public static boolean undo(ServerPlayer player, int step) {
        SceneEditHistory history = history(player);
        settle(player);
        boolean done = history != null && history.undo(step);
        if (done) {
            tell(player);
        }
        return done;
    }

    public static boolean redo(ServerPlayer player, int step) {
        SceneEditHistory history = history(player);
        settle(player);
        boolean done = history != null && history.redo(step);
        if (done) {
            tell(player);
        }
        return done;
    }

    /**
     * {@link #undo(ServerPlayer, int)}, only for a step of the edit level {@code level} ({@link #levelId}): ids count
     * from 1 in each level, and an editor can be left holding another's.
     */
    public static boolean undo(ServerPlayer player, UUID level, int step) {
        return level.equals(levelId(player)) && undo(player, step);
    }

    public static boolean redo(ServerPlayer player, UUID level, int step) {
        return level.equals(levelId(player)) && redo(player, step);
    }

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

    /** {@code entity} about to come into an edit level, made there rather than loaded with its chunk. */
    static void objectAdded(ServerLevel level, Entity entity) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing != null) {
            editing.history.objectAdded(entity);
        }
    }

    /** {@code entity} gone from an edit level for good (taken out, or killed), not unloaded with its chunk. */
    static void objectRemoved(ServerLevel level, Entity entity) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing != null) {
            editing.history.objectRemoved(entity);
        }
    }

    /** The editor's tools are about to change the entity of network id {@code entity}, if this is an edit level. */
    public static void entityChanging(ServerLevel level, int entity) {
        Editing editing = LEVELS.get(level.dimension());
        Entity changing = editing == null ? null : level.getEntity(entity);
        if (changing != null) {
            // one a sequence previewed here plays on goes back where the scene has it, its preview over (doc 69 §33)
            SequencePreviews.beforeSceneEdit(level, changing);
            editing.history.objectChanging(changing);
        }
    }

    /**
     * {@code entity} loaded into an edit level with its chunk: one the scene does not have was there all along (in a
     * copy of a world, the world's own) and is one of its objects from now on.
     */
    static void objectLoaded(ServerLevel level, Entity entity) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing != null) {
            editing.history.objectLoaded(entity);
        }
    }

    /** Names this tick's step of {@code level}'s History {@code key} of {@code arg}, whatever it changes. */
    public static void label(ServerLevel level, String key, String arg) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing != null) {
            editing.history.label(key, arg);
        }
    }

    public static boolean isEditLevel(Level level) {
        return LEVELS.containsKey(level.dimension());
    }

    /**
     * {@code clip} put into the player's edit level, turned and mirrored, filling a box from {@code anchor}: over the
     * next ticks if large, and one History step once in (a paste, or an import of the scene it is), its entities new
     * objects. With {@code air} false the blocks where it has air are kept; its entities only with {@code entities}.
     * Block entities it builds over are kept whole and emptied first: no undo to an emptied chest, no spilled items.
     *
     * @return done with null once it is in, else with why not
     */
    public static CompletableFuture<Component> paste(
            ServerPlayer player,
            SceneClip clip,
            BlockPos anchor,
            Rotation rotation,
            Mirror mirror,
            boolean entities,
            boolean air) {
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (editing == null || Simulations.isSimulating(player)) {
            return CompletableFuture.completedFuture(Component.translatable("es.scene.paste.away"));
        }
        if (clip.volume() > SceneClip.MAX_VOLUME) {
            return CompletableFuture.completedFuture(Component.translatable(
                    "es.scene.import.too_big", Long.toString(clip.volume()), Long.toString(SceneClip.MAX_VOLUME)));
        }
        // checked as a placement into a world is: the anchor was typed, the clip read from a file
        ScenePlacing.Refused refused = ScenePlacing.refusal(level, clip, anchor, rotation, mirror);
        if (refused != null) {
            return CompletableFuture.completedFuture(refused.reason());
        }
        // a paste already going in, and what was done before it, are steps of their own
        ScenePlacing.finish(level);
        editing.history.flush(player);
        editing.history.label(clip.isScene() ? "es.scene.history.import_scene" : "es.scene.history.paste", clip.name());
        editing.history.hold(true);
        return ScenePlacing.paste(level, clip, anchor, rotation, mirror, air, entities, editing.history::keepAndEmpty)
                .handle((placed, failed) -> {
                    editing.history.hold(false);
                    if (failed == null) {
                        return null;
                    }
                    if (failed instanceof CancellationException) {
                        // its level was left or closed before it was all in
                        return Component.translatable("es.scene.paste.away");
                    }
                    EntityStudio.LOGGER.error("[es] pasting {} into the scene failed", clip.name(), failed);
                    return Component.translatable("es.scene.refused.failed");
                });
    }

    /** Where something stands and faces. */
    public record Spot(Vec3 pos, float yaw, float pitch) {

        public static final StreamCodec<ByteBuf, Spot> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE,
                spot -> spot.pos.x,
                ByteBufCodecs.DOUBLE,
                spot -> spot.pos.y,
                ByteBufCodecs.DOUBLE,
                spot -> spot.pos.z,
                ByteBufCodecs.FLOAT,
                Spot::yaw,
                ByteBufCodecs.FLOAT,
                Spot::pitch,
                (x, y, z, yaw, pitch) -> new Spot(new Vec3(x, y, z), yaw, pitch));

        /** Every number finite: a spot a client sends is checked before anyone is put there. */
        public boolean finite() {
            return Double.isFinite(pos.x)
                    && Double.isFinite(pos.y)
                    && Double.isFinite(pos.z)
                    && Float.isFinite(yaw)
                    && Float.isFinite(pitch);
        }
    }

    /**
     * The anchor a player simulating the scene starts at, as the edit level has it now; null when the scene names none,
     * or it is gone.
     */
    @Nullable
    public static Spot spawnOf(ServerPlayer player) {
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        UUID id = editing == null ? null : editing.settings.spawn().orElse(null);
        if (id == null) {
            return null;
        }
        if (level.getEntity(id) instanceof SceneAnchor anchor && !anchor.isRemoved()) {
            return new Spot(anchor.position(), anchor.getYRot(), anchor.getXRot());
        }
        return spotOf(editing.objects.get(id));
    }

    /** Where an anchor's save stands and faces; null for what is no anchor. */
    @Nullable
    static Spot spotOf(@Nullable CompoundTag save) {
        if (save == null || !SceneObjects.isAnchor(save)) {
            return null;
        }
        ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
        ListTag turn = save.getList("Rotation", Tag.TAG_FLOAT);
        return pos.size() == 3
                ? new Spot(
                        new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)),
                        turn.getFloat(0),
                        turn.getFloat(1))
                : null;
    }

    /** The prefab a player simulating the scene they edit plays as; none for the vanilla player. */
    public static Optional<ResourceLocation> playerOf(ServerPlayer player) {
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        return editing == null ? Optional.empty() : editing.settings.player();
    }

    /** Finishes a paste going into the player's edit level and flushes its history, before the level is copied. */
    public static void settle(ServerPlayer player) {
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (editing != null) {
            ScenePlacing.finish(level);
            editing.history.flush(player);
        }
    }

    /**
     * Gives {@code copy}, a simulation of the player's scene, the placement record a world it is placed into would have
     * (its objects, anchors and objects for later), so what plays the scene finds them as it would in a world. The
     * stand-ins and objects for later stay out of the copy as it loads them ({@link SceneEditEvents#onEntityJoin}).
     */
    public static void played(ServerPlayer player, SandboxLevel copy) {
        SceneEditSnapshot snapshot = snapshot(player);
        SandboxLevel level = editLevel(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (snapshot == null || editing == null) {
            return;
        }
        editing.refresh(level);
        ScenePlacements placements = ScenePlacements.of(copy);
        placements.add(ScenePlacement.asPlayed(
                placements,
                placements.takeId(),
                snapshot.scene().orElse(UNSAVED),
                editing.settings.bounds(),
                editing.objects,
                level.registryAccess()));
    }

    /** A placement's scene when the scene was never saved. */
    private static final ResourceLocation UNSAVED =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "unsaved");

    /**
     * The player's scene as its edit level has it now, objects included, written to {@code file} as a {@code .nbt} or
     * a {@code .schem} by its extension.
     *
     * @return null when it was written, else why not
     */
    @Nullable
    public static Component export(ServerPlayer player, Path file) {
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        if (editing == null) {
            return Component.translatable("es.scene.paste.away");
        }
        // a file of the level as it stands, entities and all: no sequence previewed in it to be written in
        SequencePreviews.closeAndTell(player);
        ScenePlacing.finish(level);
        editing.history.flush(player);
        editing.refresh(level);
        try {
            SceneClips.export(level, editing.settings.bounds(), file);
            return null;
        } catch (SceneClips.Refused refused) {
            return refused.reason();
        }
    }

    /**
     * {@code entity} taken out of an edit level as the editor's Delete takes it, with what rides it: a rider is part of
     * the object, and let off it would be left behind, in no save.
     */
    public static void takeOut(ServerLevel level, Entity entity) {
        Editing editing = LEVELS.get(level.dimension());
        if (editing != null) {
            SequencePreviews.beforeSceneEdit(level, entity);
            editing.history.objectChanging(entity);
        }
        SceneEditHistory.takeOut(entity);
    }

    @Nullable
    private static SceneEditHistory history(ServerPlayer player) {
        SandboxLevel level = levelOf(player);
        Editing editing = level == null ? null : LEVELS.get(level.dimension());
        return editing == null ? null : editing.history;
    }

    private static SandboxLevel create(
            ServerPlayer player, SceneSettings settings, Contents contents, String recoveryKey, Saved saved) {
        MinecraftServer server = player.server;
        BoundingBox bounds = settings.bounds();
        Vec3 above = new Vec3(
                bounds.getCenter().getX() + 0.5,
                bounds.maxY() + 1,
                bounds.getCenter().getZ() + 0.5);
        SandboxLevel level = Sandboxes.create(
                server,
                new SandboxSetup(
                        SandboxPurpose.SCENE_EDIT,
                        SceneBackground.type(server.registryAccess()),
                        new SceneChunkGenerator(
                                settings.background().generator(server.registryAccess()),
                                contents.terrain(),
                                contents.objects().forGeneration()),
                        null,
                        true,
                        above,
                        0f,
                        20f,
                        settings.dayTime()),
                player);
        LEVELS.put(level.dimension(), new Editing(level, contents.objects(), recoveryKey, settings, saved));
        // made before anyone is sent, as vanilla prepares the spawn: the trip then takes a teleport, not a generation
        level.getChunkAt(BlockPos.containing(above));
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
        Sandboxes.sendTicks(player, level);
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
        // a paste going in is dropped where it is; unsaved changes, if they are to be kept, already were
        ScenePlacing.cancel(level);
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
        if (snapshot == null) {
            return SceneEditPayloads.State.IDLE;
        }
        UUID id = levelId(player);
        // none for a level gone while its snapshot stays, as a move home refused at logging out leaves it
        Optional<SceneEditPayloads.EditLevel> level = id == null
                ? Optional.empty()
                : Optional.of(new SceneEditPayloads.EditLevel(snapshot.level().location(), id));
        return new SceneEditPayloads.State(true, snapshot.scene(), level, revision(player), "", "");
    }
}
