package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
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
 * <p>For those who may edit: a single player's host, or an operator, as the editor's simulation and {@code /es}.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SequencePreviews {

    private SequencePreviews() {}

    /** How far in front of the player a preview is laid out. */
    private static final double AHEAD = 4.0;

    /** One player's preview: where it is laid out, who stands in for whom, and what is playing. */
    private static final class Session {
        ServerLevel level;
        SequenceOrigin origin;
        final Map<UUID, Entity> standIns = new HashMap<>();
        final Map<UUID, String> standInPrefabs = new HashMap<>();

        @Nullable
        SequencePlayer playing;

        Session(ServerLevel level, SequenceOrigin origin) {
            this.level = level;
            this.origin = origin;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    // ---- what the editor says ----

    /**
     * Play this, held or going, from {@code time}.
     *
     * @param request  the editor's own number for this asking, said back in the answer
     * @param sequence as {@link SequenceCodec#write}
     */
    public record Show(int request, CompoundTag sequence, float time, boolean playing) implements CustomPacketPayload {

        public static final Type<Show> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_show"));

        public static final StreamCodec<FriendlyByteBuf, Show> STREAM_CODEC = StreamCodec.of(
                (buffer, show) -> {
                    buffer.writeVarInt(show.request);
                    buffer.writeNbt(show.sequence);
                    buffer.writeFloat(show.time);
                    buffer.writeBoolean(show.playing);
                },
                buffer -> {
                    int request = buffer.readVarInt();
                    CompoundTag sequence = buffer.readNbt();
                    return new Show(
                            request,
                            sequence == null ? new CompoundTag() : sequence,
                            buffer.readFloat(),
                            buffer.readBoolean());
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
     */
    public record Showing(int request, int playback) implements CustomPacketPayload {

        public static final Type<Showing> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_preview_showing"));

        public static final StreamCodec<FriendlyByteBuf, Showing> STREAM_CODEC = StreamCodec.of(
                (buffer, showing) -> {
                    buffer.writeVarInt(showing.request);
                    buffer.writeVarInt(showing.playback);
                },
                buffer -> new Showing(buffer.readVarInt(), buffer.readVarInt()));

        @Override
        public Type<Showing> type() {
            return TYPE;
        }
    }

    /** What this client's editor is being shown, as the server last said; -1 for nothing. */
    private static volatile int showing = -1;

    /** The last asking the server has answered. */
    private static volatile int answered = -1;

    /** The playback the server is showing this client's editor; -1 when it shows none. */
    public static int showing() {
        return showing;
    }

    /** The number of the last {@link Show} the server has answered; -1 before any. */
    public static int answered() {
        return answered;
    }

    /** This client has left its server: what it was being shown is nobody's any more. */
    public static void forgetShown() {
        showing = -1;
        answered = -1;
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
            answered = answer.request();
        });
    }

    // ---- the server's side ----

    private static void show(Show show, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        // answered whatever comes of it: an editor left with no answer would wait for one for ever
        SequencePlayer playing = null;
        if (SimulationNetwork.mayUse(player)) {
            try {
                playing = show(player, SequenceCodec.read(show.sequence()), show.time(), show.playing());
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.warn("[es] a sequence sent to be previewed could not be played", e);
            }
        }
        ESPackets.sendTo(player, new Showing(show.request(), playing == null ? -1 : playing.id()));
    }

    /**
     * Plays {@code sequence} in front of {@code player} as their editor's preview, in place of whatever it was
     * showing them.
     */
    @Nullable
    public static SequencePlayer show(ServerPlayer player, Sequence sequence, float time, boolean playing) {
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
        if (session.playing != null) {
            session.playing.stop();
            session.playing = null;
        }
        standIn(session, sequence);
        SequencePlayback playback = Sequences.play(level, sequence)
                .origin(session.origin)
                .viewers(player)
                .paused();
        for (SequenceBinding binding : sequence.bindings()) {
            Entity body = session.standIns.get(binding.id());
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

    /** A body for each role that names a prefab to be previewed with: the ones already standing are kept. */
    private static void standIn(Session session, Sequence sequence) {
        Iterator<Map.Entry<UUID, Entity>> standing = session.standIns.entrySet().iterator();
        while (standing.hasNext()) {
            Map.Entry<UUID, Entity> each = standing.next();
            SequenceBinding binding = sequence.binding(each.getKey());
            boolean wanted = binding != null
                    && binding.kind() == SequenceBinding.Kind.ROLE
                    && binding.prefab().equals(session.standInPrefabs.get(each.getKey()))
                    && each.getValue().isAlive();
            if (!wanted) {
                each.getValue().discard();
                session.standInPrefabs.remove(each.getKey());
                standing.remove();
            }
        }
        for (SequenceBinding binding : sequence.bindings()) {
            if (binding.kind() != SequenceBinding.Kind.ROLE || session.standIns.containsKey(binding.id())) {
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

    /** Ends {@code player}'s preview: what plays is stopped, and its stand-ins are taken away. */
    public static void close(ServerPlayer player) {
        Session session = SESSIONS.remove(player.getUUID());
        if (session == null) {
            return;
        }
        if (session.playing != null) {
            session.playing.stop();
        }
        session.standIns.values().forEach(Entity::discard);
    }

    /** Before the level is saved: a stand-in is nobody's to find in the world next time. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (Session session : SESSIONS.values()) {
            if (session.playing != null) {
                session.playing.stop();
            }
            session.standIns.values().forEach(Entity::discard);
        }
        SESSIONS.clear();
    }

    /** In another level a preview laid out in this one is nowhere the player can see: over, stand-ins and all. */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            close(player);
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
