package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityTicker;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodies;
import com.lowdragmc.entitystudio.runtime.scene.SceneChunkGenerator;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.simulation.EntityData;
import com.lowdragmc.entitystudio.runtime.simulation.HeldStill;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A sequence being edited, played in the level in front of its editor (doc 69 §6): the preview is the game itself, so
 * what is seen is what a player will see — the real camera, lights and bodies.
 *
 * <p>The editor sends the sequence and its playhead; the server plays it held there — where the editor lays it out, or
 * a few blocks in front of the player — with the player as its one viewer. A role is stood in for by the prefab its
 * slot names for previewing, or left empty. The editor then steers it and resends the sequence when it changes, which
 * restarts it at the same moment in the same place, on the same stand-ins and the same bodies it spawned
 * ({@link SequenceHandover}). Played to its end it is held on its last moment, where the editor's playhead stays: over,
 * it would have let go of everything, and the picture would be the game's again.
 *
 * <p>A role can be <b>cast</b> instead: filled with a body already in the level, named by the editor. The preview plays
 * on that body as a game would, and where it stood when cast is remembered: once let go of (uncast, or the preview
 * over) it is put back there. A cast that cannot be found plays as if there were none, and the answer says which were
 * taken.
 *
 * <p>Only for those who may edit (a single-player host or an operator), as for the editor's simulation and
 * {@code /es}.
 *
 * @implNote Unreal's Sequencer "Assign Actor" and its restoring of "pre-animated state" on close. Here only where the
 *     body stood is restored by this class; whatever else a track changes is put back by the track
 *     ({@link TrackContext#restores}).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SequencePreviews {

    private SequencePreviews() {}

    /** Blocks in front of the player a preview is laid out. */
    private static final double AHEAD = 4.0;

    /**
     * A level body cast in a role, with where it stood when cast: where it is put back.
     *
     * @param broughtIn an object a scene keeps for later, brought into the scene's preview to be cast: taken away
     *                  again, not put back
     * @param root      what it rode as it was cast, itself for nothing: what it is saved with
     */
    private record Cast(Entity body, Entity root, Vec3 position, float yaw, float pitch, boolean broughtIn) {}

    /**
     * Where an editor asks its preview to be laid out: a place in the level and the way the sequence faces there.
     *
     * @param yaw degrees, as an entity's
     */
    public record Placed(Vec3 at, float yaw) {}

    private static final class Session {
        ServerLevel level;
        SequenceOrigin origin;

        /** What the editor last asked for; null for in front of the player, as they stood when it was laid out. */
        @Nullable
        Placed asked;

        final Map<UUID, Entity> standIns = new HashMap<>();
        final Map<UUID, String> standInPrefabs = new HashMap<>();

        /** By slot id, like the stand-in maps. */
        final Map<UUID, Cast> cast = new HashMap<>();

        @Nullable
        SequencePlayer playing;

        /**
         * What its client is told stands still, by id: in a scene's preview the file's objects (held unless the
         * sequence plays on them), in an edit level what stood when last shown ({@link #tellStill}).
         */
        Set<UUID> still = Set.of();

        /** In a scene's preview, its file's objects, read as the preview starts: what a role may bring in. */
        ScenePreviews.FileObjects scene = ScenePreviews.FileObjects.NONE;

        /**
         * In a scene's edit level: what is made there is a step of the scene's History and one of its objects, so what
         * the preview brings in is told apart as it comes ({@link #broughtIn}), and taken away with the preview.
         */
        boolean editLevel;

        final Set<Entity> cameIn = Collections.newSetFromMap(new IdentityHashMap<>());

        /**
         * In an edit level, what it plays on as the scene has it ({@link Cast#root}), saved before the preview touched
         * it, as running gives it state of its own. By the entity: undone meanwhile, the scene's is another one.
         */
        final Map<Entity, CompoundTag> savesBefore = new IdentityHashMap<>();

        /** In an edit level, each block the preview's run changed, as it first was ({@link #tookBlockChange}). */
        final Map<BlockPos, BlockBefore> blocksBefore = new LinkedHashMap<>();

        Session(ServerLevel level, SequenceOrigin origin) {
            this.level = level;
            this.origin = origin;
        }

        /**
         * In a frozen level run for this one: what the sequence plays on (and what rides with it), and what the
         * preview brought in. In a scene's preview also whatever is not the scene's file's, as nothing else is made
         * there; in its edit level the author's own may be, and stand.
         */
        boolean runs(Entity entity) {
            SequencePlayer now = playing;
            if (now != null && now.playsOn(entity) || cameIn.contains(entity.getRootVehicle())) {
                return true;
            }
            return !editLevel && !still.contains(entity.getUUID());
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    // What a preview brings into a scene's edit level (doc 69 §33): made while the preview itself works on the server
    // thread — shown, steered, closed — or while that level ticks, which it does only for the preview: everything
    // ticking there then (the bodies it plays on with their scripts, its director, its playback) is the preview's. The
    // author's own come in from their packets and the editor's tools, between ticks.

    private static int doing;

    /** A level running for a preview, mid-tick; null between ticks. */
    @Nullable
    private static Level ticking;

    /** Runs {@code work} as the preview's own: what it makes in an edit level is the preview's. */
    static void asThePreviews(Runnable work) {
        doing++;
        try {
            work.run();
        } finally {
            doing--;
        }
    }

    /**
     * Whether {@code entity}, coming into {@code level} made there, is brought in by a preview: in a scene's edit
     * level, not a step of its History nor one of its objects, and taken away with the preview.
     */
    public static boolean broughtIn(ServerLevel level, Entity entity) {
        if (doing == 0 && ticking != level) {
            return false;
        }
        for (Session session : SESSIONS.values()) {
            if (session.editLevel && session.level == level) {
                session.cameIn.add(entity);
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code entity} is what a preview brought into a scene's edit level, its stand-ins included: none of the
     * scene's, whatever the editor's tools do to it.
     */
    public static boolean isBroughtIn(Entity entity) {
        Entity root = entity.getRootVehicle();
        for (Session session : SESSIONS.values()) {
            if (session.editLevel && (session.cameIn.contains(root) || session.standIns.containsValue(root))) {
                return true;
            }
        }
        return false;
    }

    /** First of all the level's tick, before any of what runs in it. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLevelTickPre(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof SandboxLevel sandbox && sandbox.runsForPreview()) {
            ticking = sandbox;
        }
    }

    /** Last of all of it: its sequences and its placed prefabs tick in this same event. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLevelTickPost(LevelTickEvent.Post event) {
        if (ticking == event.getLevel()) {
            ticking = null;
        }
    }

    /**
     * A scene's editor tools are about to change {@code entity} of its edit level (doc 69 §33). One a preview there
     * plays on is put back where it stood first, that preview closed (its editor told): the change starts from the
     * scene's pose, not the sequence's, and nothing puts it back over the author's change after.
     */
    public static void beforeSceneEdit(ServerLevel level, Entity entity) {
        Entity root = entity.getRootVehicle();
        closePlayingOn(level, cast -> cast.root() == root || cast.body().getRootVehicle() == root);
    }

    /** The same before a step of the scene's History puts its object {@code id} back, or takes it out. */
    public static void beforeSceneEdit(ServerLevel level, UUID id) {
        closePlayingOn(level, cast -> cast.root().getUUID().equals(id));
    }

    private static void closePlayingOn(ServerLevel level, Predicate<Cast> which) {
        List<UUID> closing = new ArrayList<>();
        SESSIONS.forEach((player, session) -> {
            if (session.level == level && session.cast.values().stream().anyMatch(which)) {
                closing.add(player);
            }
        });
        for (UUID id : closing) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player != null) {
                closeAndTell(player);
            } else {
                finish(id);
            }
        }
    }

    /** A scene's edit level running for a preview, where what runs must leave the scene's blocks as they are. */
    private static boolean editedSceneRunsForPreview(@Nullable Object level) {
        return level instanceof SandboxLevel sandbox
                && sandbox.runsForPreview()
                && sandbox.purpose() == SandboxPurpose.SCENE_EDIT;
    }

    private record BlockBefore(BlockState state, @Nullable CompoundTag entity) {}

    /**
     * Whether a change to {@code pos} of a scene's edit level is made by what runs there for a preview — a plate
     * stepped on, a door a villager opens, a crop a bee grows: kept as it was, to be put back as the preview ends, and
     * no step of the scene's History. Any change at all, not a list of the ways a body can change a block.
     */
    public static boolean tookBlockChange(
            Level level, BlockPos pos, BlockState before, @Nullable CompoundTag beforeEntity) {
        if ((doing == 0 && ticking != level) || !editedSceneRunsForPreview(level)) {
            return false;
        }
        for (Session session : SESSIONS.values()) {
            if (session.editLevel && session.level == level) {
                session.blocksBefore.putIfAbsent(pos.immutable(), new BlockBefore(before, beforeEntity));
                return true;
            }
        }
        return false;
    }

    /** As the scene's History puts a block back: no neighbour told, nothing dropped. */
    private static void putBack(ServerLevel level, BlockPos pos, BlockBefore was) {
        Clearable.tryClear(level.getBlockEntity(pos));
        level.setBlock(pos, was.state(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        BlockEntity placed = was.entity() == null ? null : level.getBlockEntity(pos);
        if (placed != null) {
            placed.loadWithComponents(was.entity(), level.registryAccess());
            placed.setChanged();
            level.sendBlockUpdated(pos, was.state(), was.state(), Block.UPDATE_CLIENTS);
        }
    }

    @SubscribeEvent
    public static void onMobGriefing(EntityMobGriefingEvent event) {
        if (editedSceneRunsForPreview(event.getEntity().level())) {
            event.setCanGrief(false);
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (editedSceneRunsForPreview(event.getLevel())) {
            event.getAffectedBlocks().clear();
        }
    }

    @SubscribeEvent
    public static void onTrample(BlockEvent.FarmlandTrampleEvent event) {
        if (editedSceneRunsForPreview(event.getLevel())) {
            event.setCanceled(true);
        }
    }

    // Not played, a preview stands still (doc 69 §33): paused, or held on its last moment, what it plays on is frozen
    // as a frozen level's entities are (HeldStill) — no fall, no walk, no animation of its own — until it plays again.
    // Moved by the sequence all the same: a seek puts what is keyed where it is keyed.

    /** The bodies of previews not playing, as root vehicles; read on every entity's tick, so kept, not worked out. */
    private static final Set<Entity> HELD = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Whether {@code entity} is held still by a preview that is not playing; never a player ({@link HeldStill}). */
    public static boolean holdsStill(Entity entity) {
        return !HELD.isEmpty() && HELD.contains(entity.getRootVehicle());
    }

    /**
     * Drawn by what its mover, its physics or its prefabs send, which only their own ticks send, and take in on the
     * client: a client's copy of one held still takes no move of the server's, nor the animation the sequence plays on
     * it. So held on the server alone (its client draws it from those, and still animates), and ticked once after the
     * preview moves it ({@link #letSendOnce}).
     */
    public static boolean heldOnServerAlone(Entity root) {
        return movesItself(root) || root.getSelfAndPassengers().anyMatch(ESEntityTicker::hasTrees);
    }

    private static boolean movesItself(Entity entity) {
        return DrivenEntities.isDriven(entity) || RigidBodies.drivesEntity(entity);
    }

    private static void noteHeld() {
        HELD.clear();
        for (Session session : SESSIONS.values()) {
            SequencePlayer playing = session.playing;
            if (playing != null && !playing.isFinished() && playing.isPaused()) {
                playing.bodies().forEach(body -> HELD.add(body.getRootVehicle()));
            }
        }
    }

    /**
     * After {@code player}'s preview moved what it holds (shown again, steered), for its clients to be sent it. One its
     * mover or physics draws ticks once, held again at the end of that tick ({@link #onServerTick}): one tick of its own
     * — a fall of a hair — for the picture to agree with the server. Of any other only its prefabs tick: a whole tick
     * would let a mob whose AI the sequence leaves alone walk off.
     */
    private static void letSendOnce(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || session.playing == null) {
            return;
        }
        Set<Entity> roots = new LinkedHashSet<>();
        session.playing.bodies().forEach(body -> roots.add(body.getRootVehicle()));
        roots.retainAll(HELD);
        letSendOnce(roots);
    }

    private static void letSendOnce(Set<Entity> roots) {
        for (Entity root : roots) {
            if (movesItself(root)) {
                HELD.remove(root);
                continue;
            }
            for (Entity each : root.getSelfAndPassengers().toList()) {
                // a player's own ticks go on
                if (!(each instanceof Player) && ESEntityTicker.hasTrees(each)) {
                    ESEntityTicker.tickTrees(each);
                }
            }
        }
    }

    /** The held ones built anew since they last ticked (a prefab saved): what the sequence put on them is not sent. */
    private static Set<Entity> heldStandingBy() {
        Set<Entity> roots = new LinkedHashSet<>();
        for (Entity root : HELD) {
            if (root.getSelfAndPassengers().anyMatch(SequencePreviews::isStandingBy)) {
                roots.add(root);
            }
        }
        return roots;
    }

    private static boolean isStandingBy(Entity entity) {
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        return trees != null && trees.isStandingBy();
    }

    /** A preview pauses itself at its end, and its bodies change as it plays (a spawn, a rebind). */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!SESSIONS.isEmpty() || !HELD.isEmpty()) {
            noteHeld();
            asThePreviews(() -> letSendOnce(heldStandingBy()));
        }
        if (!WAITING.isEmpty()) {
            // after that: a body letSendOnce lets go has the next tick to send its move in
            showWaiting(event.getServer());
        }
    }

    /**
     * What the scene's file has for {@code root}, a body of its edit level a preview there plays on: as it was before,
     * standing where the scene has it, whatever the sequence and its own running have made of it at the moment. Null for
     * any other.
     */
    @Nullable
    public static CompoundTag savedAsItWas(Entity root) {
        for (Session session : SESSIONS.values()) {
            CompoundTag before = session.savesBefore.get(root);
            if (before != null) {
                return before.copy();
            }
        }
        return null;
    }

    /** Decoding cap: more casts than any sequence has roles is not an editor's request. */
    private static final int MAX_CAST = 256;

    /**
     * Play this from {@code time}, held or playing.
     *
     * @param request  the editor's number for this request, echoed in the answer
     * @param sequence as {@link SequenceCodec#write}
     * @param cast     slot id to the UUID of the level body cast in that role instead of its stand-in
     * @param place    where to lay it out; null for in front of the player
     * @param origin   a body in the level to lay it out on, where it stands and faces, before {@code place}: an anchor
     *                 of the scene previewed. Null for none
     */
    public record Show(
            int request,
            CompoundTag sequence,
            float time,
            boolean playing,
            Map<UUID, UUID> cast,
            @Nullable Placed place,
            @Nullable UUID origin)
            implements CustomPacketPayload {

        public static final Type<Show> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_show"));

        public static final StreamCodec<FriendlyByteBuf, Show> STREAM_CODEC = StreamCodec.of(
                (buffer, show) -> {
                    buffer.writeVarInt(show.request);
                    buffer.writeNbt(show.sequence);
                    buffer.writeFloat(show.time);
                    buffer.writeBoolean(show.playing);
                    buffer.writeMap(show.cast, (to, slot) -> to.writeUUID(slot), (to, body) -> to.writeUUID(body));
                    buffer.writeBoolean(show.place != null);
                    if (show.place != null) {
                        buffer.writeVec3(show.place.at());
                        buffer.writeFloat(show.place.yaw());
                    }
                    buffer.writeNullable(show.origin, (to, origin) -> to.writeUUID(origin));
                },
                buffer -> {
                    int request = buffer.readVarInt();
                    CompoundTag sequence = buffer.readNbt();
                    return new Show(
                            request,
                            sequence == null ? new CompoundTag() : sequence,
                            buffer.readFloat(),
                            buffer.readBoolean(),
                            buffer.readMap(
                                    FriendlyByteBuf.limitValue(HashMap::new, MAX_CAST),
                                    from -> from.readUUID(),
                                    from -> from.readUUID()),
                            buffer.readBoolean() ? new Placed(buffer.readVec3(), buffer.readFloat()) : null,
                            buffer.readNullable(from -> from.readUUID()));
                });

        @Override
        public Type<Show> type() {
            return TYPE;
        }
    }

    /**
     * Go to {@code time}, then play on or hold.
     *
     * @param jumped the author moved the playhead there: everything played on is stood back where it starts first. Not
     *               for a pause or a play, whose time is only the editor's copy of where the preview had got to
     */
    public record Steer(float time, boolean playing, boolean jumped) implements CustomPacketPayload {

        public static final Type<Steer> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_steer"));

        public static final StreamCodec<FriendlyByteBuf, Steer> STREAM_CODEC = StreamCodec.of(
                (buffer, steer) -> {
                    buffer.writeFloat(steer.time);
                    buffer.writeBoolean(steer.playing);
                    buffer.writeBoolean(steer.jumped);
                },
                buffer -> new Steer(buffer.readFloat(), buffer.readBoolean(), buffer.readBoolean()));

        @Override
        public Type<Steer> type() {
            return TYPE;
        }
    }

    public record Close() implements CustomPacketPayload {

        public static final Type<Close> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_close"));

        public static final StreamCodec<FriendlyByteBuf, Close> STREAM_CODEC = StreamCodec.unit(new Close());

        @Override
        public Type<Close> type() {
            return TYPE;
        }
    }

    /**
     * The server's answer to every {@link Show}: the playback id, or -1 when nothing plays (the player may not preview
     * here, or the sequence could not be read or played).
     *
     * @param cast     the slots whose cast it took; one not found or not castable plays as if it had none
     * @param standIns the stand-ins by client entity id: kept between showings, and never castable
     */
    public record Showing(int request, int playback, Set<UUID> cast, Set<Integer> standIns)
            implements CustomPacketPayload {

        public static final Type<Showing> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_showing"));

        public static final StreamCodec<FriendlyByteBuf, Showing> STREAM_CODEC = StreamCodec.of(
                (buffer, showing) -> {
                    buffer.writeVarInt(showing.request);
                    buffer.writeVarInt(showing.playback);
                    buffer.writeCollection(showing.cast, (to, slot) -> to.writeUUID(slot));
                    buffer.writeCollection(showing.standIns, (to, body) -> to.writeVarInt(body));
                },
                buffer -> new Showing(
                        buffer.readVarInt(),
                        buffer.readVarInt(),
                        buffer.readCollection(
                                FriendlyByteBuf.limitValue(HashSet::new, MAX_CAST), from -> from.readUUID()),
                        buffer.readCollection(
                                FriendlyByteBuf.limitValue(HashSet::new, MAX_CAST), from -> from.readVarInt())));

        @Override
        public Type<Showing> type() {
            return TYPE;
        }
    }

    /** Decoding cap: a scene's objects, riders included. */
    private static final int MAX_STILL = 1 << 16;

    /**
     * Which bodies of the scene an editor's preview runs in are held still (doc 69 §31): the scene's own objects by
     * id, but for those the sequence plays on. Sent as the level starts running for the preview, and empty once it is
     * frozen again.
     */
    public record StillObjects(Set<UUID> objects) implements CustomPacketPayload {

        public static final Type<StillObjects> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_still"));

        public static final StreamCodec<FriendlyByteBuf, StillObjects> STREAM_CODEC = StreamCodec.of(
                (buffer, still) -> buffer.writeCollection(still.objects, (to, id) -> to.writeUUID(id)),
                buffer -> new StillObjects(buffer.readCollection(
                        FriendlyByteBuf.limitValue(HashSet::new, MAX_STILL), from -> from.readUUID())));

        @Override
        public Type<StillObjects> type() {
            return TYPE;
        }
    }

    private static volatile Set<UUID> stillShown = Set.of();

    /**
     * The scene's own objects the server holds still in the level it runs this client's preview in; empty when it
     * runs none.
     */
    public static Set<UUID> stillShown() {
        return stillShown;
    }

    private static volatile int showing = -1;

    private static volatile int answered = -1;

    private static volatile Set<UUID> castShown = Set.of();

    private static volatile Set<Integer> standInsShown = Set.of();

    /** The playback the server is showing this client's editor; -1 when it shows none. */
    public static int showing() {
        return showing;
    }

    /** The number of the last {@link Show} the server has answered; -1 before any. */
    public static int answered() {
        return answered;
    }

    /** The slots whose cast the server took, in the last {@link Show} it answered. */
    public static Set<UUID> castShown() {
        return castShown;
    }

    /** Whether {@code body} is one of the server's stand-ins in what it last showed, and so not castable. */
    public static boolean isStandIn(Entity body) {
        return standInsShown.contains(body.getId());
    }

    /** The playback shown goes on under another number, before the answer to its {@link Show} says so. */
    static void shownAs(int before, int now) {
        if (showing == before) {
            showing = now;
        }
    }

    /** Called when this client leaves its server. */
    public static void forgetShown() {
        showing = -1;
        answered = -1;
        closed = false;
        castShown = Set.of();
        standInsShown = Set.of();
        stillShown = Set.of();
    }

    private static volatile boolean closed;

    /**
     * Whether the server ended this client's preview of its own since last asked ({@link #closeAndTell}): the scene's
     * editor changed what it played on.
     */
    public static boolean takeClosed() {
        boolean was = closed;
        closed = false;
        return was;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Show.TYPE, Show.STREAM_CODEC, SequencePreviews::show);
        registrar.playToServer(Steer.TYPE, Steer.STREAM_CODEC, (steer, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                steer(player, steer);
            }
        });
        registrar.playToServer(Close.TYPE, Close.STREAM_CODEC, (close, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                close(player);
            }
        });
        registrar.playToClient(Showing.TYPE, Showing.STREAM_CODEC, (answer, context) -> {
            showing = answer.playback();
            castShown = Set.copyOf(answer.cast());
            standInsShown = Set.copyOf(answer.standIns());
            if (answer.request() == CLOSED) {
                closed = true;
            } else {
                answered = answer.request();
            }
        });
        registrar.playToClient(
                StillObjects.TYPE,
                StillObjects.STREAM_CODEC,
                (still, context) -> stillShown = Set.copyOf(still.objects()));
    }

    /** What an editor asked for, put off until the scene it plays in has come in ({@link #hasComeIn}). */
    private record Waiting(Consumer<ServerPlayer> show, int until) {}

    /** By player, the last asked for. */
    private static final Map<UUID, Waiting> WAITING = new HashMap<>();

    /** Ticks it waits at most; then it is shown with what is there. */
    private static final int COMES_IN_TICKS = 200;

    private static void show(Show show, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            // the editor waits for its answer, however long the scene takes
            onceIn(player, shownTo -> showAndAnswer(shownTo, show));
        }
    }

    /**
     * Does {@code show} once the scene {@code player} has just entered has its objects, now where it has them already:
     * they come in with their chunks, after the player, and a role whose body is not there yet would be played by a
     * stand-in beside it, over a floor still missing. Asked again meanwhile, only the last is done; none once the
     * preview is closed.
     */
    public static void onceIn(ServerPlayer player, Consumer<ServerPlayer> show) {
        Waiting before = WAITING.remove(player.getUUID());
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.level == player.serverLevel() || hasComeIn(player)) {
            show.accept(player);
            return;
        }
        int until = before != null ? before.until() : player.server.getTickCount() + COMES_IN_TICKS;
        WAITING.put(player.getUUID(), new Waiting(show, until));
    }

    /** Whether the scene {@code player} stands in has its objects, as far as they see; true for any other level. */
    private static boolean hasComeIn(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!(level.getChunkSource().getGenerator() instanceof SceneChunkGenerator scene)) {
            return true;
        }
        ChunkTrackingView seen = player.getChunkTrackingView();
        for (long chunk : scene.objectChunks()) {
            if (seen.isInViewDistance(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) && !level.areEntitiesLoaded(chunk)) {
                return false;
            }
        }
        return true;
    }

    private static void showWaiting(MinecraftServer server) {
        for (Map.Entry<UUID, Waiting> each : List.copyOf(WAITING.entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(each.getKey());
            if (player == null) {
                WAITING.remove(each.getKey());
            } else if (hasComeIn(player)
                    || server.getTickCount() >= each.getValue().until()) {
                WAITING.remove(each.getKey());
                each.getValue().show().accept(player);
            }
        }
    }

    private static void showAndAnswer(ServerPlayer player, Show show) {
        Placed on = show.origin() == null ? null : placedOn(player.serverLevel(), show.origin());
        // answered whatever comes of it: an editor left with no answer would wait for one for ever
        SequencePlayer playing =
                ask(player, show.sequence(), show.time(), show.playing(), show.cast(), on != null ? on : show.place());
        ESPackets.sendTo(
                player,
                new Showing(show.request(), playing == null ? -1 : playing.id(), castOf(player), standInsOf(player)));
    }

    /**
     * Plays the sequence for {@code player} if they may preview and it can be read and played; otherwise returns null
     * <b>and closes what they were shown before</b>. The editor takes null as its preview being over and says no more,
     * so a playback left running here would hold its bodies (a mob's AI, a cast player's feet) with nobody to let go.
     *
     * @param sequence as {@link SequenceCodec#write}
     */
    @Nullable
    public static SequencePlayer ask(
            ServerPlayer player, CompoundTag sequence, float time, boolean playing, Map<UUID, UUID> cast) {
        return ask(player, sequence, time, playing, cast, null);
    }

    /** @param place where it is laid out; null for in front of {@code player} */
    @Nullable
    public static SequencePlayer ask(
            ServerPlayer player,
            CompoundTag sequence,
            float time,
            boolean playing,
            Map<UUID, UUID> cast,
            @Nullable Placed place) {
        SequencePlayer shown = null;
        if (SimulationNetwork.mayUse(player)) {
            try {
                shown = show(player, SequenceCodec.read(sequence), time, playing, cast, place);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.warn("[es] a sequence sent to be previewed could not be played", e);
            }
        }
        if (shown == null) {
            close(player);
        }
        return shown;
    }

    /** Where {@code body} of {@code level} stands, facing as it faces; null when the level has no such body. */
    @Nullable
    public static Placed placedOn(ServerLevel level, UUID body) {
        Entity at = level.getEntity(body);
        return at == null ? null : new Placed(at.position(), Simulations.yawOf(at));
    }

    /** Entity ids of {@code player}'s stand-ins; empty with no preview. */
    public static Set<Integer> standInsOf(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        Set<Integer> ids = new HashSet<>();
        if (session != null) {
            session.standIns.values().forEach(body -> ids.add(body.getId()));
        }
        return ids;
    }

    @Nullable
    public static SequencePlayer show(ServerPlayer player, Sequence sequence, float time, boolean playing) {
        return show(player, sequence, time, playing, Map.of());
    }

    /**
     * Where {@code player}'s preview is laid out: where their editor asks, when that is a place in a part of the level
     * that is loaded; else a few blocks in front of them, facing as they face.
     */
    private static SequenceOrigin laidOut(ServerPlayer player, @Nullable Placed place) {
        if (place != null
                && Double.isFinite(place.at().x)
                && Double.isFinite(place.at().y)
                && Double.isFinite(place.at().z)
                && Float.isFinite(place.yaw())) {
            BlockPos at = BlockPos.containing(place.at());
            ServerLevel level = player.serverLevel();
            if (level.isInWorldBounds(at)
                    && level instanceof SandboxLevel sandbox
                    && sandbox.purpose().frozen()) {
                // a place in a scene's numbers, saved with the sequence: laid out there wherever the player is, its
                // chunk made if it is not yet, so what the editor draws and what plays agree
                level.getChunkAt(at);
                return SequenceOrigin.at(place.at(), place.yaw());
            }
            if (level.isInWorldBounds(at) && level.isLoaded(at)) {
                return SequenceOrigin.at(place.at(), place.yaw());
            }
        }
        Vec3 ahead = player.position()
                .add(Vec3.directionFromRotation(0f, player.getYRot()).scale(AHEAD));
        return SequenceOrigin.at(ahead, player.getYRot());
    }

    /** Slots of {@code player}'s preview that play on a cast body; empty with no preview. */
    public static Set<UUID> castOf(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session == null ? Set.of() : Set.copyOf(session.cast.keySet());
    }

    /**
     * Plays {@code sequence} in front of {@code player} as their editor's preview, replacing whatever it showed.
     *
     * @param cast slot id to the UUID of the level body cast in that role instead of its stand-in
     */
    @Nullable
    public static SequencePlayer show(
            ServerPlayer player, Sequence sequence, float time, boolean playing, Map<UUID, UUID> cast) {
        return show(player, sequence, time, playing, cast, null);
    }

    /**
     * @param place where it is laid out; null for in front of {@code player}. Asked for again as it was, the preview
     *              stays where it is laid out: in front of the player is where they stood when it was first shown
     */
    @Nullable
    public static SequencePlayer show(
            ServerPlayer player,
            Sequence shown,
            float time,
            boolean playing,
            Map<UUID, UUID> cast,
            @Nullable Placed place) {
        doing++;
        try {
            SequencePlayer started = showNow(player, shown, time, playing, cast, place);
            noteHeld();
            letSendOnce(player);
            return started;
        } finally {
            doing--;
        }
    }

    @Nullable
    private static SequencePlayer showNow(
            ServerPlayer player,
            Sequence shown,
            float time,
            boolean playing,
            Map<UUID, UUID> cast,
            @Nullable Placed place) {
        // a disabled object has no stand-in and holds no cast body: to the preview it is not there
        Sequence sequence = shown.played();
        ServerLevel level = player.serverLevel();
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.level != level) {
            close(player);
            session = null;
        }
        boolean laidAfresh = session != null && !Objects.equals(session.asked, place);
        if (session == null) {
            if (level instanceof SandboxLevel sandbox && sandbox.runsForPreview()) {
                // a frozen level runs for one preview at a time: another would hold the first's bodies still, and its
                // end freeze the level under the first
                return null;
            }
            session = new Session(level, laidOut(player, place));
            session.asked = place;
            SESSIONS.put(player.getUUID(), session);
            if (level instanceof SandboxLevel sandbox && sandbox.purpose().frozen()) {
                // a scene's preview or edit level is frozen as made: run for what the sequence moves, the rest standing
                session.editLevel = sandbox.purpose() == SandboxPurpose.SCENE_EDIT;
                if (!session.editLevel) {
                    session.scene = ScenePreviews.sceneOf(player)
                            .map(ScenePreviews::objectsOf)
                            .orElse(ScenePreviews.FileObjects.NONE);
                    session.still = session.scene.ids();
                    ESPackets.sendTo(player, new StillObjects(session.still));
                }
                sandbox.runOnly(session::runs);
            }
        }
        session.cameIn.removeIf(Entity::isRemoved);
        // over first: a body is put back by nothing but this
        SequenceHandover left = session.playing == null ? null : session.playing.giveWay();
        session.playing = null;
        try {
            if (laidAfresh) {
                session.asked = place;
                session.origin = laidOut(player, place);
            }
            cast(session, player, sequence, cast, left);
            standIn(session, sequence);
            startOver(session, sequence);
            SequencePlayback playback = Sequences.play(level, sequence)
                    .origin(session.origin)
                    .viewers(player)
                    .startAt(time)
                    .startPaused(!playing)
                    .heldAtEnd()
                    .previewed()
                    .takesOver(left);
            for (SequenceBinding binding : sequence.bindings()) {
                Cast real = session.cast.get(binding.id());
                Entity body = real != null ? real.body() : session.standIns.get(binding.id());
                if (body != null) {
                    playback.bind(binding.name(), body);
                }
            }
            session.playing = playback.start();
        } finally {
            if (left != null) {
                left.close();
            }
        }
        if (session.editLevel) {
            tellStill(player, session);
        }
        return session.playing;
    }

    /**
     * An edit level's client is told what stands as the preview is shown: all there but what the preview runs. The
     * author's objects come and go between showings; the server asks {@link Session#runs} as they do.
     */
    private static void tellStill(ServerPlayer player, Session session) {
        Set<UUID> still = new HashSet<>();
        for (Entity entity : session.level.getAllEntities()) {
            if (!(entity instanceof Player) && !session.runs(entity)) {
                still.add(entity.getUUID());
            }
        }
        if (!still.equals(session.still)) {
            session.still = Set.copyOf(still);
            ESPackets.sendTo(player, new StillObjects(session.still));
        }
    }

    /**
     * Brings the cast in line with what the editor now asks: a body no longer wanted (or gone, or its role gone) is put
     * back where it stood; a newly asked one is found in the level and remembered with where it stands. One still
     * wanted keeps where it first stood: a sequence sent again is the same casting, not a new one from wherever the
     * last playing left the body.
     *
     * @param left what the last playing left: its own bodies are nobody's to cast
     */
    private static void cast(
            Session session,
            ServerPlayer player,
            Sequence sequence,
            Map<UUID, UUID> wanted,
            @Nullable SequenceHandover left) {
        Iterator<Map.Entry<UUID, Cast>> held = session.cast.entrySet().iterator();
        while (held.hasNext()) {
            Map.Entry<UUID, Cast> each = held.next();
            SequenceBinding binding = sequence.binding(each.getKey());
            Entity body = each.getValue().body();
            boolean still = binding != null
                    && binding.kind() == SequenceBinding.Kind.ROLE
                    && body.getUUID().equals(wanted.get(each.getKey()))
                    && body.isAlive()
                    && body.level() == session.level;
            if (!still) {
                letGo(session, each.getValue());
                held.remove();
            }
        }
        for (SequenceBinding binding : sequence.bindings()) {
            UUID who = wanted.get(binding.id());
            if (who == null || binding.kind() != SequenceBinding.Kind.ROLE || session.cast.containsKey(binding.id())) {
                continue;
            }
            Entity body = session.level.getEntity(who);
            boolean broughtIn = false;
            if (body == null && session.level instanceof SandboxLevel sandbox) {
                // in a scene's preview, an object it keeps for later (a boss that comes in with its cutscene)
                body = ScenePreviews.bringInKept(sandbox, session.scene.saves().get(who));
                broughtIn = body != null;
            }
            if (body != null && body.isAlive() && mayCast(player, body) && (left == null || !left.made(body))) {
                Entity root = body.getRootVehicle();
                if (session.editLevel && !session.savesBefore.containsKey(root)) {
                    CompoundTag before = SceneObjects.save(root);
                    if (before != null) {
                        session.savesBefore.put(root, before);
                    }
                }
                // facing as putBack reads it: the mover's own where one drives the body
                session.cast.put(
                        binding.id(),
                        new Cast(
                                body,
                                root,
                                body.position(),
                                Simulations.yawOf(body),
                                Simulations.pitchOf(body),
                                broughtIn));
            } else if (broughtIn) {
                takeAway(body);
            }
        }
    }

    /**
     * Not another player (nobody's to move about for an editor), not any preview's stand-in, and not a body already
     * cast in any preview: two previews would each move it and each put it back where the other had it.
     */
    private static boolean mayCast(ServerPlayer player, Entity body) {
        if (body instanceof Player && body != player) {
            return false;
        }
        for (Session session : SESSIONS.values()) {
            if (session.standIns.containsValue(body)) {
                return false;
            }
            for (Cast other : session.cast.values()) {
                if (other.body() == body) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Back where it stood when cast, unless it is dead or gone to another level. */
    private static void putBack(Session session, Cast cast) {
        Entity body = cast.body();
        if (body.isAlive() && body.level() == session.level) {
            Simulations.moveTo(body, cast.position(), cast.yaw(), cast.pitch());
        }
    }

    /** Uncast: put back, or taken away again when it was brought in to be cast. */
    private static void letGo(Session session, Cast cast) {
        if (cast.broughtIn()) {
            takeAway(cast.body());
            return;
        }
        putBack(session, cast);
        boolean stillPlayedOn =
                session.cast.values().stream().anyMatch(other -> other != cast && other.root() == cast.root());
        if (!stillPlayedOn && asItWas(session, cast.root())) {
            EntityData.sendAgain(session.level, cast.root());
        }
    }

    /** In an edit level, {@code root} and what it carries as the scene has them, not only where. */
    private static boolean asItWas(Session session, Entity root) {
        CompoundTag before = session.savesBefore.remove(root);
        if (before == null || !root.isAlive() || root.level() != session.level) {
            return false;
        }
        EntityData.putBack(session.level, root, before);
        return true;
    }

    /** With what rides it: it was brought in with them, and a discarded vehicle only lets them off. */
    private static void takeAway(Entity body) {
        body.getSelfAndPassengers().toList().forEach(Entity::discard);
    }

    /** A stand-in for each uncast role that names a preview prefab; those already standing are kept. */
    private static void standIn(Session session, Sequence sequence) {
        Iterator<Map.Entry<UUID, Entity>> standing = session.standIns.entrySet().iterator();
        while (standing.hasNext()) {
            Map.Entry<UUID, Entity> each = standing.next();
            SequenceBinding binding = sequence.binding(each.getKey());
            boolean wanted = binding != null
                    && binding.kind() == SequenceBinding.Kind.ROLE
                    && !session.cast.containsKey(each.getKey())
                    && binding.prefab().equals(session.standInPrefabs.get(each.getKey()))
                    && each.getValue().isAlive();
            if (!wanted) {
                each.getValue().discard();
                session.standInPrefabs.remove(each.getKey());
                standing.remove();
            }
        }
        for (SequenceBinding binding : sequence.bindings()) {
            if (binding.kind() != SequenceBinding.Kind.ROLE
                    || session.standIns.containsKey(binding.id())
                    || session.cast.containsKey(binding.id())) {
                continue;
            }
            ResourceLocation prefab = ResourceLocation.tryParse(binding.prefab());
            if (prefab == null || binding.prefab().isEmpty()) {
                continue;
            }
            SequenceBinding.StandIn at = binding.standIn();
            Entity body = StudioEntities.spawn(
                    session.level,
                    prefab,
                    session.origin.toLevel(at.x(), at.y(), at.z()),
                    Orientation.asRotation(facing(session, at), new Quaternionf()),
                    StudioEntities.Options.DEFAULT,
                    null);
            if (body != null) {
                session.standIns.put(binding.id(), body);
                session.standInPrefabs.put(binding.id(), binding.prefab());
            }
        }
    }

    /** Which way a stand-in standing {@code at} faces in the level, as a body is turned. */
    private static Quaternionf facing(Session session, SequenceBinding.StandIn at) {
        return session.origin.toLevel(Orientation.toQuaternion(at.yaw(), 0f, 0f, new Quaternionf()), new Quaternionf());
    }

    /**
     * Every body the preview plays on, back where it starts: a stand-in where its role says it stands, a cast body
     * where it stood. On every jump of the playhead, as a sequence played from there would find them — what moved a
     * body as the preview played on (an animation's travel) is not undone by playing it backwards.
     */
    private static void startOver(Session session, Sequence sequence) {
        session.standIns.forEach((id, body) -> {
            SequenceBinding binding = sequence.binding(id);
            if (binding == null || !body.isAlive()) {
                return;
            }
            SequenceBinding.StandIn at = binding.standIn();
            Vector3f angles = Orientation.yawPitchRollOf(facing(session, at), new Vector3f());
            Simulations.moveTo(body, session.origin.toLevel(at.x(), at.y(), at.z()), angles.x, 0f);
        });
        session.cast.values().forEach(cast -> putBack(session, cast));
    }

    /** What {@link Steer} asks of {@code player}'s preview; nothing with none. */
    public static void steer(ServerPlayer player, Steer steer) {
        Session session = SESSIONS.get(player.getUUID());
        SequencePlayer playing = session == null ? null : session.playing;
        if (playing == null || playing.isFinished()) {
            return;
        }
        doing++;
        try {
            // held first, then moved: one moved first plays on for the ticks before it is held
            if (!steer.playing()) {
                playing.pause();
            }
            if (Math.abs(playing.time() - steer.time()) > 1e-4f) {
                if (steer.jumped()) {
                    startOver(session, playing.sequence());
                }
                playing.seek(steer.time());
            }
            if (steer.playing()) {
                playing.resume();
            }
            noteHeld();
            letSendOnce(player);
        } finally {
            doing--;
        }
    }

    /** Stops {@code player}'s preview, removes its stand-ins and puts cast bodies back where they stood. */
    public static void close(ServerPlayer player) {
        WAITING.remove(player.getUUID());
        Session session = finish(player.getUUID());
        if (session != null && !session.still.isEmpty()) {
            ESPackets.sendTo(player, new StillObjects(Set.of()));
        }
    }

    /** The answer a server sends of its own when it ends an editor's preview: not to any request. */
    private static final int CLOSED = -2;

    /**
     * {@link #close}, the server's own doing: the player's editor is told, and switches its preview off rather than
     * waiting on one that is gone.
     */
    public static void closeAndTell(ServerPlayer player) {
        if (SESSIONS.containsKey(player.getUUID())) {
            close(player);
            ESPackets.sendTo(player, new Showing(CLOSED, -1, Set.of(), Set.of()));
        }
    }

    /**
     * Ends {@code player}'s session, still one while it ends: what its ending makes (a director's End Play) is the
     * preview's too, and taken away with the rest.
     */
    @Nullable
    private static Session finish(UUID player) {
        Session session = SESSIONS.get(player);
        if (session == null) {
            return null;
        }
        try {
            asThePreviews(() -> end(session));
        } finally {
            SESSIONS.remove(player);
            noteHeld();
        }
        return session;
    }

    /** Each step on its own: one that throws must not leave the rest undone, nor a level running for nobody. */
    private static void end(Session session) {
        guarded(() -> {
            if (session.playing != null) {
                session.playing.stop();
            }
        });
        session.standIns.values().forEach(standIn -> guarded(standIn::discard));
        Set<Entity> ran = new LinkedHashSet<>();
        for (Cast cast : List.copyOf(session.cast.values())) {
            ran.add(cast.body());
            guarded(() -> {
                if (cast.broughtIn()) {
                    takeAway(cast.body());
                } else {
                    putBack(session, cast);
                }
            });
        }
        session.cast.clear();
        for (Entity root : List.copyOf(session.savesBefore.keySet())) {
            guarded(() -> asItWas(session, root));
        }
        session.savesBefore.clear();
        if (session.editLevel) {
            // none of it the scene's: an edit level keeps what is in it
            // each by itself: one of the scene's own may have got on it
            session.cameIn.stream().filter(Entity::isAlive).toList().forEach(entity -> guarded(entity::discard));
            session.cameIn.clear();
            // while it still runs for the preview, so that putting them back is no step of History either
            List.copyOf(session.blocksBefore.entrySet())
                    .forEach(was -> guarded(() -> putBack(session.level, was.getKey(), was.getValue())));
            session.blocksBefore.clear();
        }
        if (session.level instanceof SandboxLevel sandbox && sandbox.runsForPreview()) {
            // frozen again as made: what came in meanwhile stays where the preview left it
            guarded(() -> sandbox.runOnly(null));
            // and sent again as it stands: frozen, a client's copy takes no move from the server (a body put back would
            // stay where the sequence left it there)
            for (Entity entity : sandbox.getAllEntities()) {
                if (!(entity instanceof Player) && !session.still.contains(entity.getUUID()) && entity.isAlive()) {
                    ran.add(entity);
                }
            }
            for (Entity entity : ran) {
                if (entity.isAlive() && entity.level() == sandbox) {
                    guarded(() -> EntityData.sendAgain(sandbox, entity));
                }
            }
        }
    }

    private static void guarded(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] ending a sequence preview threw; the rest of it is ended", e);
        }
    }

    /**
     * Before the level is saved: a stand-in must not be found in the world next time, and a cast body is saved where
     * it stood, not where a preview left it.
     */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        List.copyOf(SESSIONS.keySet()).forEach(SequencePreviews::finish);
        SESSIONS.clear();
        WAITING.clear();
        HELD.clear();
        ticking = null;
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            close(player);
        }
    }

    /**
     * Respawning into another level is a change of dimension that does not fire as one
     * ({@code PlayerChangedDimensionEvent} is for portals and commands only).
     */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Session session = SESSIONS.get(player.getUUID());
            if (session != null && session.level != player.serverLevel()) {
                close(player);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            close(player);
        }
    }
}
