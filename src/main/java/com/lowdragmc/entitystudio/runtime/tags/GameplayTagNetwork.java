package com.lowdragmc.entitystudio.runtime.tags;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Hands a joining client the server's tag table, so a tag can cross the wire as an index ({@code TagWire}) with both
 * ends agreeing what the index means.
 *
 * <p>Unreal's equivalent is {@code FastReplication}, which simply requires both ends to have loaded identical tables;
 * a mismatch shows only as a different checksum of the table ({@code GetNetworkGameplayTagNodeIndexHash}, which it
 * logs). That holds for a packaged game and does not hold for a modded one, where a client may carry packs the server
 * does not and the other way round. So the table is sent, the way Minecraft sends its own registries and tags on
 * login: the server builds it before the level starts ({@link GameplayTags#buildNetTable}) and every player is handed
 * it on logging in, before any entity state that could name a tag.
 *
 * <p>A single-player world sends it to itself — one process, one registry — and applying a table that is already the
 * table is a no-op.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class GameplayTagNetwork {

    private GameplayTagNetwork() {}

    /** The table: every registered name in index order, and the digest to check it by. */
    public record TablePayload(List<String> names, int digest) implements CustomPacketPayload {

        public static final Type<TablePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gameplay_tags"));

        /** A ceiling, so a corrupt length cannot become an allocation. Unreal's index is 16 bits. */
        public static final int MAX_TAGS = 65535;

        public static final StreamCodec<RegistryFriendlyByteBuf, TablePayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.names.size());
                    for (String name : payload.names) {
                        buf.writeUtf(name);
                    }
                    buf.writeInt(payload.digest);
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_TAGS) {
                        throw new IllegalArgumentException("a tag table of " + count + " entries");
                    }
                    List<String> names = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        names.add(buf.readUtf());
                    }
                    return new TablePayload(names, buf.readInt());
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TablePayload.TYPE, TablePayload.STREAM_CODEC, GameplayTagNetwork::receive);
    }

    /** The server's tables are read and numbered before it has anyone to tell. */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        int tables = TagTables.load();
        int digest = GameplayTags.buildNetTable();
        EntityStudio.LOGGER.info(
                "[es] {} gameplay tags from {} tables, digest {}",
                GameplayTags.netTable().size(),
                tables,
                Integer.toHexString(digest));
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ESPackets.sendTo(player, current());
        }
    }

    /** The table as it stands, as a message. */
    public static TablePayload current() {
        List<GameplayTag> table = GameplayTags.netTable();
        List<String> names = new ArrayList<>(table.size());
        for (GameplayTag tag : table) {
            names.add(tag.name());
        }
        return new TablePayload(names, GameplayTags.netDigest());
    }

    private static void receive(TablePayload payload, IPayloadContext context) {
        apply(payload);
    }

    /** Takes the table; separate from the handler so a test can hand one in without a connection. */
    public static void apply(TablePayload payload) {
        GameplayTags.applyNetTable(payload.names());
        if (GameplayTags.netDigest() != payload.digest()) {
            EntityStudio.LOGGER.warn(
                    "[es] the gameplay tag table's digest is {} here and {} on the server — "
                            + "the two ends disagree about the names, which the index-based wire cannot survive",
                    Integer.toHexString(GameplayTags.netDigest()),
                    Integer.toHexString(payload.digest()));
        }
    }
}
