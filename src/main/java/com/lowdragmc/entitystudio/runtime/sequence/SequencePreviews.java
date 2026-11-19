package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

/**
 * A sequence being edited, played in the level in front of whoever edits it (doc 69 §6): the editor's preview is the
 * game itself, so what is seen is what a player will see — the real camera, the real lights, the real bodies.
 *
 * <p>The editor sends the sequence as it stands and where its playhead is; the server plays it held there, a few
 * blocks in front of the player, with the player as its one viewer. A role is stood in for by the prefab its slot
 * names for previewing; one with none plays empty-handed. The editor then steers it — plays it, holds it, drags it —
 * and sends the sequence again when it has been changed, which starts it afresh at the same moment on the same
 * stand-ins, in the same place.
 *
 * <p>A role can be <b>cast</b> instead: filled with a body that is in the level already, which the editor names when
 * it sends the sequence. The preview then plays on that body as a game would — moved, animated, told the sequence's
 * events — and where it stood when it was cast is remembered: let go of (cast no longer, or the preview over), it is
 * put back there. A cast that cannot be found plays as if there were none, and the answer says which were.
 *
 * <p>For those who may edit: a single player's host, or an operator, as the editor's simulation and {@code /es}.
 *
 * @implNote Unreal's Sequencer assigning a level actor to a binding ("Assign Actor"), and its restoring of what it
 *     animated when it closes ("pre-animated state") — of which what is restored here is where the body stood; what
 *     else a track changes is put back by the track itself, as in any playback.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SequencePreviews {

    private SequencePreviews() {}

    /** How far in front of the player a preview is laid out. */
    private static final double AHEAD = 4.0;

    /** A body of the level cast in a role, and where it stood when it was: where it is put back when let go of. */
    private record Cast(Entity body, Vec3 position, float yaw, float pitch) {}

    /** One player's preview: where it is laid out, who stands in for whom, and what is playing. */
    private static final class Session {
        ServerLevel level;
        SequenceOrigin origin;
        final Map<UUID, Entity> standIns = new HashMap<>();
        final Map<UUID, String> standInPrefabs = new HashMap<>();

        /** By slot: the roles filled with a body of the level, in place of a stand-in. */
        final Map<UUID, Cast> cast = new HashMap<>();

        @Nullable
        SequencePlayer playing;

        Session(ServerLevel level, SequenceOrigin origin) {
            this.level = level;
            this.origin = origin;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    // ---- what the editor says ----

    /** More casts than a sequence has roles for is not an editor's asking. */
    private static final int MAX_CAST = 256;

    /**
     * Play this, held or going, from {@code time}.
     *
     * @param request  the editor's own number for this asking, said back in the answer
     * @param sequence as {@link SequenceCodec#write}
     * @param cast     by slot, the body of the level that fills a role in place of its stand-in, by its own id
     */
    public record Show(int request, CompoundTag sequence, float time, boolean playing, Map<UUID, UUID> cast)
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
                                    from -> from.readUUID()));
                });

        @Override
        public Type<Show> type() {
            return TYPE;
        }
    }

    /** Steer what is showing: go to {@code time}, and play on from there or hold. */
    public record Steer(float time, boolean playing) implements CustomPacketPayload {

        public static final Type<Steer> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_steer"));

        public static final StreamCodec<FriendlyByteBuf, Steer> STREAM_CODEC = StreamCodec.of(
                (buffer, steer) -> {
                    buffer.writeFloat(steer.time);
                    buffer.writeBoolean(steer.playing);
                },
                buffer -> new Steer(buffer.readFloat(), buffer.readBoolean()));

        @Override
        public Type<Steer> type() {
            return TYPE;
        }
    }

    /** The preview is over: the stand-ins go. */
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
     * The server's answer to a {@link Show}, always given: what it is playing for it, as both sides name it; -1 for
     * nothing — the player may not preview here, or the sequence could not be read or played.
     *
     * @param cast     the slots whose cast it took and plays on; one asked for and not here, or not one a preview may
     *                 take, plays as if it had none
     * @param standIns the bodies it stands in for roles with, as this client numbers them: its own, which stay
     *                 standing between showings, and are nobody to cast a role with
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

    /** What this client's editor is being shown, as the server last said; -1 for nothing. */
    private static volatile int showing = -1;

    /** The last asking the server has answered. */
    private static volatile int answered = -1;

    /** The slots whose cast the server took, as it last said. */
    private static volatile Set<UUID> castShown = Set.of();

    /** The server's stand-ins, as it last said. */
    private static volatile Set<Integer> standInsShown = Set.of();

    /** The playback the server is showing this client's editor; -1 when it shows none. */
    public static int showing() {
        return showing;
    }

    /** The number of the last {@link Show} the server has answered; -1 before any. */
    public static int answered() {
        return answered;
    }

    /** The slots the server plays on the body they were cast with, of the last {@link Show} it answered. */
    public static Set<UUID> castShown() {
        return castShown;
    }

    /**
     * Whether a body of this client's level is one the server stands in for a role with, in what it last showed this
     * client's editor: there for the preview alone, and so nobody to cast a role with.
     */
    public static boolean isStandIn(Entity body) {
        return standInsShown.contains(body.getId());
    }

    /** This client has left its server: what it was being shown is nobody's any more. */
    public static void forgetShown() {
        showing = -1;
        answered = -1;
        castShown = Set.of();
        standInsShown = Set.of();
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
    }

    // ---- the server's side ----

    private static void show(Show show, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        // answered whatever comes of it: an editor left with no answer would wait for one for ever
        SequencePlayer playing = ask(player, show.sequence(), show.time(), show.playing(), show.cast());
        ESPackets.sendTo(
                player,
                new Showing(show.request(), playing == null ? -1 : playing.id(), castOf(player), standInsOf(player)));
    }

    /**
     * What an editor's asking comes to: the sequence played for {@code player} if they may preview and it can be
     * read and played, and otherwise nothing — <b>and nothing left of what they were shown before</b>. The editor
     * takes "nothing" as its preview being over and says no more about it, so a playing left running here would hold
     * its bodies — a mob's wits, a cast player's own feet — with nobody to let them go.
     *
     * @param sequence as {@link SequenceCodec#write}
     * @return what is playing for it; null when nothing is
     */
    @Nullable
    public static SequencePlayer ask(
            ServerPlayer player, CompoundTag sequence, float time, boolean playing, Map<UUID, UUID> cast) {
        SequencePlayer shown = null;
        if (SimulationNetwork.mayUse(player)) {
            try {
                shown = show(player, SequenceCodec.read(sequence), time, playing, cast);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.warn("[es] a sequence sent to be previewed could not be played", e);
            }
        }
        if (shown == null) {
            close(player);
        }
        return shown;
    }

    /** The stand-ins of {@code player}'s preview, as their client numbers them; none with no preview. */
    public static Set<Integer> standInsOf(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        Set<Integer> ids = new HashSet<>();
        if (session != null) {
            session.standIns.values().forEach(body -> ids.add(body.getId()));
        }
        return ids;
    }

    /** {@link #show(ServerPlayer, Sequence, float, boolean, Map)} with nobody cast: every role by its stand-in. */
    @Nullable
    public static SequencePlayer show(ServerPlayer player, Sequence sequence, float time, boolean playing) {
        return show(player, sequence, time, playing, Map.of());
    }

    /** The slots of {@code player}'s preview that play on a body cast for them; none with no preview. */
    public static Set<UUID> castOf(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session == null ? Set.of() : Set.copyOf(session.cast.keySet());
    }

    /**
     * Plays {@code sequence} in front of {@code player} as their editor's preview, in place of whatever it was
     * showing them.
     *
     * @param cast by slot, the body of the level that fills a role in place of its stand-in, by its own id
     */
    @Nullable
    public static SequencePlayer show(
            ServerPlayer player, Sequence sequence, float time, boolean playing, Map<UUID, UUID> cast) {
        ServerLevel level = player.serverLevel();
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.level != level) {
            close(player);
            session = null;
        }
        if (session == null) {
            Vec3 ahead = player.position()
                    .add(Vec3.directionFromRotation(0f, player.getYRot()).scale(AHEAD));
            session = new Session(level, SequenceOrigin.at(ahead, player.getYRot()));
            SESSIONS.put(player.getUUID(), session);
        }
        // stopped first: what it spawned is gone before anybody is cast, and a body is put back by nothing but this
        if (session.playing != null) {
            session.playing.stop();
            session.playing = null;
        }
        cast(session, player, sequence, cast);
        standIn(session, sequence);
        SequencePlayback playback = Sequences.play(level, sequence)
                .origin(session.origin)
                .viewers(player)
                .paused();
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
     * Who is cast, brought in line with what the editor now asks for: a body no longer wanted in its role — or gone,
     * or its role gone — is let go of and put back where it stood; one newly asked for is looked for in the level and,
     * found, remembered with where it stands. One still wanted is kept as it is, and with it where it first stood: a
     * sequence sent again is the same casting, not a new one from wherever the last playing left the body.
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
                putBack(session, each.getValue());
                held.remove();
            }
        }
        for (SequenceBinding binding : sequence.bindings()) {
            UUID who = wanted.get(binding.id());
            if (who == null || binding.kind() != SequenceBinding.Kind.ROLE || session.cast.containsKey(binding.id())) {
                continue;
            }
            Entity body = session.level.getEntity(who);
            if (body != null && body.isAlive() && mayCast(player, body)) {
                // facing as the putting back reads it: a mover's own, where one drives the body
                session.cast.put(
                        binding.id(),
                        new Cast(body, body.position(), Simulations.yawOf(body), Simulations.pitchOf(body)));
            }
        }
    }

    /**
     * Whether {@code body} may fill a role of {@code player}'s preview: not another player, who is nobody's to move
     * about for an editor; not a stand-in, this preview's or anybody's; and not a body already in a role — of this
     * preview or of another's. A body is in one preview at a time: two would each move it, and each put it back where
     * the other had it.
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

    /** Back where it stood when it was cast, if it is still there to be put: not one dead, or gone to another level. */
    private static void putBack(Session session, Cast cast) {
        Entity body = cast.body();
        if (body.isAlive() && body.level() == session.level) {
            Simulations.moveTo(body, cast.position(), cast.yaw(), cast.pitch());
        }
    }

    /**
     * A body for each role that names a prefab to be previewed with and has nobody cast: the ones already standing
     * are kept.
     */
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
            Entity body = StudioEntities.spawn(
                    session.level,
                    prefab,
                    session.origin.position(),
                    new Quaternionf(session.origin.rotation()),
                    StudioEntities.Options.DEFAULT,
                    null);
            if (body != null) {
                session.standIns.put(binding.id(), body);
                session.standInPrefabs.put(binding.id(), binding.prefab());
            }
        }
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
            playing.seek(steer.time());
        }
        if (steer.playing()) {
            playing.resume();
        }
    }

    /**
     * Ends {@code player}'s preview: what plays is stopped, its stand-ins are taken away, and the bodies cast in it
     * are put back where they stood.
     */
    public static void close(ServerPlayer player) {
        Session session = SESSIONS.remove(player.getUUID());
        if (session != null) {
            end(session);
        }
    }

    private static void end(Session session) {
        if (session.playing != null) {
            session.playing.stop();
        }
        session.standIns.values().forEach(Entity::discard);
        session.cast.values().forEach(cast -> putBack(session, cast));
        session.cast.clear();
    }

    /**
     * Before the level is saved: a stand-in is nobody's to find in the world next time, and a body cast is to be
     * saved where it stood, not where a preview left it.
     */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SESSIONS.values().forEach(SequencePreviews::end);
        SESSIONS.clear();
    }

    /** In another level a preview laid out in this one is nowhere the player can see: over, stand-ins and all. */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            close(player);
        }
    }

    /**
     * Respawned in another level than the preview's: a change of dimension that is not said as one
     * ({@code PlayerChangedDimensionEvent} is a portal's and a command's only).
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

    /** A preview does not outlive the player it is shown to. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            close(player);
        }
    }
}
