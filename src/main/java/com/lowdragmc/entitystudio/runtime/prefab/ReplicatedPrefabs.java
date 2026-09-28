package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * <b>A placed prefab the clients are told about</b> — Unreal's actor spawned on the server with
 * {@code bReplicates}: the server's copy is the one that acts, and every player near it is sent the class and
 * where it stands and puts up a copy of their own, which is taken down when the server's is.
 *
 * <p>What travels is the <b>class and the placement</b>, once, and the destroy — Unreal's initial replication
 * of an actor that replicates nothing else. The client's copy is the same prefab from its own library, standing
 * where the server's does, running its own Begin Play: the effects it draws are its own. What does not travel:
 * <ul>
 *   <li>what a spawner set on the server's copy (its spawn parameters) — the client's copy has the class's
 *       defaults, as an Unreal property not marked {@code Replicated} has;</li>
 *   <li>a move after the spawn;</li>
 *   <li>a player who comes near after the spawn — it is sent to those near <b>at</b> the spawn, which is what a
 *       thing that lasts seconds needs. Unreal's relevancy would send it late.</li>
 * </ul>
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ReplicatedPrefabs {

    private ReplicatedPrefabs() {
    }

    /** The server's copies that were sent, by what they were sent as. */
    private static final Map<PrefabInstance, Integer> SENT = new IdentityHashMap<>();
    /** A client's copies, by what the server sent them as. */
    private static final Int2ObjectOpenHashMap<PrefabInstance> RECEIVED = new Int2ObjectOpenHashMap<>();
    private static int nextId;

    /**
     * Puts {@code prefab} into the server's {@code level}, as {@link LocalPrefabs#spawn} does, and tells every
     * player near it to put up their own.
     *
     * @return the server's copy; null for a prefab the server has not got
     */
    @Nullable
    public static PrefabInstance spawn(ServerLevel level, ResourceLocation prefab, Vec3 position, Quaternionf rotation,
                                       @Nullable Consumer<PrefabInstance> beforeBeginPlay) {
        PrefabInstance made = LocalPrefabs.spawn(level, prefab, position, rotation, beforeBeginPlay);
        if (made == null) {
            return null;
        }
        int id = ++nextId;
        synchronized (SENT) {
            // one taken down with its level rather than by LocalPrefabs.destroy has nobody left to tell
            SENT.keySet().removeIf(PrefabInstance::isDestroyed);
            SENT.put(made, id);
        }
        Spawned payload = new Spawned(id, prefab, position, new Quaternionf(rotation));
        double reach = level.getServer().getPlayerList().getViewDistance() * 16d;
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(position) <= reach * reach) {
                ESPackets.sendTo(player, payload);
            }
        }
        return made;
    }

    /** Whether the server sent {@code instance} to the clients. */
    public static boolean isReplicated(PrefabInstance instance) {
        synchronized (SENT) {
            return SENT.containsKey(instance);
        }
    }

    /** {@link LocalPrefabs#destroy}'s half: a copy the server sent is taken down wherever it was sent. */
    static void destroyed(PrefabInstance instance) {
        Integer id;
        synchronized (SENT) {
            id = SENT.remove(instance);
        }
        if (id == null || !(instance.level() instanceof ServerLevel level)) {
            return;
        }
        Destroyed payload = new Destroyed(id);
        for (ServerPlayer player : level.players()) {
            ESPackets.sendTo(player, payload);
        }
    }

    // ---- the wire ----

    /** A place in the level, in doubles: a float far out from spawn is off by a block. */
    private static final StreamCodec<ByteBuf, Vec3> POSITION = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);

    /** "Put up a copy of this prefab, here." */
    public record Spawned(int id, ResourceLocation prefab, Vec3 position, Quaternionf rotation)
            implements CustomPacketPayload {

        public static final Type<Spawned> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "placed_prefab_spawned"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Spawned> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Spawned::id,
                ResourceLocation.STREAM_CODEC, Spawned::prefab,
                POSITION, Spawned::position,
                ByteBufCodecs.QUATERNIONF, Spawned::rotation,
                Spawned::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** "Take down the copy of that one." */
    public record Destroyed(int id) implements CustomPacketPayload {

        public static final Type<Destroyed> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "placed_prefab_destroyed"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Destroyed> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Destroyed::id, Destroyed::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(Spawned.TYPE, Spawned.STREAM_CODEC, ReplicatedPrefabs::putUp);
        registrar.playToClient(Destroyed.TYPE, Destroyed.STREAM_CODEC, ReplicatedPrefabs::takeDown);
    }

    /**
     * A client's copy. ⚠️ Not on an integrated server's own level: the player who is also the server gets the
     * payload like anyone else, and puts its copy into the <b>client's</b> level, which is the one it draws.
     */
    private static void putUp(Spawned payload, IPayloadContext context) {
        Player player = context.player();
        Level level = player == null ? null : player.level();
        if (level == null || !level.isClientSide()) {
            return;
        }
        RECEIVED.values().removeIf(PrefabInstance::isDestroyed);
        PrefabInstance made = LocalPrefabs.spawn(level, payload.prefab(), payload.position(), payload.rotation(), null);
        PrefabInstance old = made == null ? RECEIVED.remove(payload.id()) : RECEIVED.put(payload.id(), made);
        if (old != null && old != made) {
            // an id from a session before this one: the server counts from one again
            LocalPrefabs.destroy(old);
        }
    }

    private static void takeDown(Destroyed payload, IPayloadContext context) {
        LocalPrefabs.destroy(RECEIVED.remove(payload.id()));
    }
}
