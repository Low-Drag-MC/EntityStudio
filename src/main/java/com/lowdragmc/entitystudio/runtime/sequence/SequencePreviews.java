package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.simulation.EntityData;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A sequence being edited, played in the level in front of its editor (doc 69 §6): the preview is the game itself, so
 * what is seen is what a player will see — the real camera, lights and bodies.
 *
 * <p>The editor sends the sequence and its playhead; the server plays it held there, a few blocks in front of the
 * player, with the player as its one viewer. A role is stood in for by the prefab its slot names for previewing, or
 * left empty. The editor then steers it and resends the sequence when it changes, which restarts it at the same moment
 * on the same stand-ins in the same place. Played to its end it is held on its last moment, where the editor's
 * playhead stays: over, it would have let go of everything, and the picture would be the game's again.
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
 *     body stood is restored by this class; whatever else a track changes is put back by the track, as in any
 *     playback.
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
     */
    private record Cast(Entity body, Vec3 position, float yaw, float pitch, boolean broughtIn) {}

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

        /** In a scene's preview, the scene's own objects by id: held still unless the sequence plays on them. */
        Set<UUID> still = Set.of();

        /** In a scene's preview, its file's objects, read as the preview starts: what a role may bring in. */
        ScenePreviews.FileObjects scene = ScenePreviews.FileObjects.NONE;

        Session(ServerLevel level, SequenceOrigin origin) {
            this.level = level;
            this.origin = origin;
        }

        /**
         * In a scene's preview, run for this one: what the sequence plays on (and what rides with it), and whatever
         * is not the scene's — a stand-in, what the sequence or its events bring in. The scene's own stand as it has
         * them.
         */
        boolean runs(Entity entity) {
            if (!still.contains(entity.getUUID())) {
                return true;
            }
            SequencePlayer now = playing;
            return now != null && now.playsOn(entity);
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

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

    /** Called when this client leaves its server. */
    public static void forgetShown() {
        showing = -1;
        answered = -1;
        castShown = Set.of();
        standInsShown = Set.of();
        stillShown = Set.of();
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Show.TYPE, Show.STREAM_CODEC, SequencePreviews::show);
        registrar.playToServer(Steer.TYPE, Steer.STREAM_CODEC, SequencePreviews::steer);
        registrar.playToServer(Close.TYPE, Close.STREAM_CODEC, (close, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                close(player);
            }
        });
        registrar.playToClient(Showing.TYPE, Showing.STREAM_CODEC, (answer, context) -> {
            showing = answer.playback();
            castShown = Set.copyOf(answer.cast());
            standInsShown = Set.copyOf(answer.standIns());
            answered = answer.request();
        });
        registrar.playToClient(
                StillObjects.TYPE,
                StillObjects.STREAM_CODEC,
                (still, context) -> stillShown = Set.copyOf(still.objects()));
    }

    private static void show(Show show, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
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
                    && sandbox.purpose() == SandboxPurpose.SCENE_PREVIEW) {
                // a scene's numbers, saved with the sequence: laid out there wherever the player is, the scene made
                // there if it is not yet, so what the editor draws and what plays agree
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
            session = new Session(level, laidOut(player, place));
            session.asked = place;
            SESSIONS.put(player.getUUID(), session);
            if (level instanceof SandboxLevel sandbox && sandbox.purpose() == SandboxPurpose.SCENE_PREVIEW) {
                // a scene's preview is frozen as made: run for what the sequence moves, the rest of it standing
                session.scene = ScenePreviews.sceneOf(player)
                        .map(ScenePreviews::objectsOf)
                        .orElse(ScenePreviews.FileObjects.NONE);
                session.still = session.scene.ids();
                sandbox.runOnly(session::runs);
                ESPackets.sendTo(player, new StillObjects(session.still));
            }
        }
        // stopped first: what it spawned is gone before anybody is cast, and a body is put back by nothing but this
        if (session.playing != null) {
            session.playing.stop();
            session.playing = null;
        }
        if (laidAfresh) {
            // the stand-ins are made again there: one no track moves would stay where the sequence was
            session.asked = place;
            session.origin = laidOut(player, place);
            session.standIns.values().forEach(Entity::discard);
            session.standIns.clear();
            session.standInPrefabs.clear();
        }
        cast(session, player, sequence, cast);
        standIn(session, sequence);
        startOver(session, sequence);
        SequencePlayback playback = Sequences.play(level, sequence)
                .origin(session.origin)
                .viewers(player)
                .paused()
                .heldAtEnd()
                .previewed();
        for (SequenceBinding binding : sequence.bindings()) {
            Cast real = session.cast.get(binding.id());
            Entity body = real != null ? real.body() : session.standIns.get(binding.id());
            if (body != null) {
                playback.bind(binding.name(), body);
            }
        }
        SequencePlayer started = playback.start();
        if (started == null) {
            return null;
        }
        session.playing = started;
        if (time > 0f) {
            started.seek(time);
        }
        if (playing) {
            started.resume();
        }
        return started;
    }

    /**
     * Brings the cast in line with what the editor now asks: a body no longer wanted (or gone, or its role gone) is put
     * back where it stood; a newly asked one is found in the level and remembered with where it stands. One still
     * wanted keeps where it first stood: a sequence sent again is the same casting, not a new one from wherever the
     * last playing left the body.
     */
    private static void cast(Session session, ServerPlayer player, Sequence sequence, Map<UUID, UUID> wanted) {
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
            if (body != null && body.isAlive() && mayCast(player, body)) {
                // facing as putBack reads it: the mover's own where one drives the body
                session.cast.put(
                        binding.id(),
                        new Cast(body, body.position(), Simulations.yawOf(body), Simulations.pitchOf(body), broughtIn));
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
        } else {
            putBack(session, cast);
        }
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
                    facing(session, at),
                    StudioEntities.Options.DEFAULT,
                    null);
            if (body != null) {
                session.standIns.put(binding.id(), body);
                session.standInPrefabs.put(binding.id(), binding.prefab());
            }
        }
    }

    /** Which way a stand-in standing {@code at} faces in the level. */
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

    private static void steer(Steer steer, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        Session session = SESSIONS.get(player.getUUID());
        SequencePlayer playing = session == null ? null : session.playing;
        if (playing == null || playing.isFinished()) {
            return;
        }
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
    }

    /** Stops {@code player}'s preview, removes its stand-ins and puts cast bodies back where they stood. */
    public static void close(ServerPlayer player) {
        Session session = SESSIONS.remove(player.getUUID());
        if (session != null) {
            end(session);
            if (!session.still.isEmpty()) {
                ESPackets.sendTo(player, new StillObjects(Set.of()));
            }
        }
    }

    private static void end(Session session) {
        if (session.playing != null) {
            session.playing.stop();
        }
        session.standIns.values().forEach(Entity::discard);
        session.cast.values().forEach(cast -> letGo(session, cast));
        List<Entity> ran = new ArrayList<>();
        session.cast.values().forEach(cast -> ran.add(cast.body()));
        session.cast.clear();
        if (session.level instanceof SandboxLevel sandbox && sandbox.runsForPreview()) {
            // frozen again as made: what came in meanwhile stays where the preview left it
            sandbox.runOnly(null);
            // and sent again as it stands: frozen, a client's copy takes no move from the server (a body put back would
            // stay where the sequence left it there)
            for (Entity entity : sandbox.getAllEntities()) {
                if (!(entity instanceof Player) && !session.still.contains(entity.getUUID()) && entity.isAlive()) {
                    ran.add(entity);
                }
            }
            for (Entity entity : ran) {
                if (entity.isAlive() && entity.level() == sandbox) {
                    EntityData.sendAgain(sandbox, entity);
                }
            }
        }
    }

    /**
     * Before the level is saved: a stand-in must not be found in the world next time, and a cast body is saved where
     * it stood, not where a preview left it.
     */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SESSIONS.values().forEach(SequencePreviews::end);
        SESSIONS.clear();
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
