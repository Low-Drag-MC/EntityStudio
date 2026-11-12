package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Hands every client what the server set about teams while it runs ({@link Teams#setTeamAttitude},
 * {@link Teams#setFriendlyFire}) — as it changes, and as a player joins — so that a client's own sweep, its sparks,
 * strikes the bodies the server strikes, and a graph asking on the client answers as the server does (doc 52 §4.19.20).
 * The team settings tables both sides read off the same library, as collision settings are; a team's members travel
 * with the bodies ({@code ESAttachments.TEAM}, the AI controller's replicated team).
 *
 * <p>⚠️ What a server said lasts only while the client plays there ({@link #forgetServer}), as the ability cheats'; a
 * world this process hosts is not told — its server's overrides are these very ones.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class TeamsNetwork {

    /** Whether what is set here is what a server this client plays on said — so it goes as the client leaves. */
    private static volatile boolean toldByServer;

    private TeamsNetwork() {}

    /** What the server set: friendly fire by team, and attitudes by pair. */
    public record OverridesPayload(Map<String, Boolean> friendlyFire, Map<String, String> attitudes)
            implements CustomPacketPayload {

        public static final Type<OverridesPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "team_overrides"));

        /** A ceiling, so a corrupt length cannot become an allocation. */
        private static final int MAX_ROWS = 65535;

        public static final StreamCodec<RegistryFriendlyByteBuf, OverridesPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.friendlyFire.size());
                    payload.friendlyFire.forEach((team, on) -> {
                        buf.writeUtf(team);
                        buf.writeBoolean(on);
                    });
                    buf.writeVarInt(payload.attitudes.size());
                    payload.attitudes.forEach((pair, attitude) -> {
                        buf.writeUtf(pair);
                        buf.writeUtf(attitude);
                    });
                },
                buf -> {
                    Map<String, Boolean> friendlyFire = new HashMap<>();
                    int teams = rows(buf.readVarInt());
                    for (int i = 0; i < teams; i++) {
                        friendlyFire.put(buf.readUtf(), buf.readBoolean());
                    }
                    Map<String, String> attitudes = new HashMap<>();
                    int pairs = rows(buf.readVarInt());
                    for (int i = 0; i < pairs; i++) {
                        attitudes.put(buf.readUtf(), buf.readUtf());
                    }
                    return new OverridesPayload(friendlyFire, attitudes);
                });

        private static int rows(int count) {
            if (count < 0 || count > MAX_ROWS) {
                throw new IllegalArgumentException("team overrides of " + count + " rows");
            }
            return count;
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        /** The overrides as they stand, as a message: a pair as {@code from>towards}. */
        static OverridesPayload of(Teams.Layer layer) {
            Map<String, Boolean> friendlyFire = new HashMap<>();
            layer.friendlyFire().forEach((team, on) -> friendlyFire.put(team.name(), on));
            Map<String, String> attitudes = new HashMap<>();
            layer.attitudes()
                    .forEach((pair, attitude) -> attitudes.put(
                            pair.from().name() + ">" + pair.towards().name(), attitude.name()));
            return new OverridesPayload(friendlyFire, attitudes);
        }

        /** The message as overrides; a row that does not read is left out. */
        Teams.Layer toLayer() {
            Map<GameplayTag, Boolean> friendly = new HashMap<>();
            friendlyFire.forEach((team, on) -> friendly.put(GameplayTag.of(team), on));
            Map<Teams.Pair, TeamAttitude> pairs = new HashMap<>();
            attitudes.forEach((pair, attitude) -> {
                int split = pair.indexOf('>');
                if (split < 0) {
                    return;
                }
                try {
                    pairs.put(
                            new Teams.Pair(
                                    GameplayTag.of(pair.substring(0, split)),
                                    GameplayTag.of(pair.substring(split + 1))),
                            TeamAttitude.valueOf(attitude));
                } catch (IllegalArgumentException unknown) {
                    // an attitude this side has no word for
                }
            });
            return new Teams.Layer(Map.copyOf(friendly), Map.copyOf(pairs));
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(OverridesPayload.TYPE, OverridesPayload.STREAM_CODEC, TeamsNetwork::receive);
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ESPackets.sendTo(player, OverridesPayload.of(Teams.overrides()));
        }
    }

    /** Tells every player on the running server what is set now; nothing without one. */
    static void tellEveryone() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        OverridesPayload payload = OverridesPayload.of(Teams.overrides());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ESPackets.sendTo(player, payload);
        }
    }

    private static void receive(OverridesPayload payload, IPayloadContext context) {
        // a world this process hosts: its server's overrides are these
        if (context.connection().isMemoryConnection()) {
            return;
        }
        Teams.applyOverrides(payload.toLayer());
        toldByServer = true;
    }

    /** As this client leaves a server: what it was told goes — back to what the tables say. */
    public static void forgetServer() {
        if (!toldByServer) {
            return;
        }
        toldByServer = false;
        Teams.resetOverrides();
    }
}
