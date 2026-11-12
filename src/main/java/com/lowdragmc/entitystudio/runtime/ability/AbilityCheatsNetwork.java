package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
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

/**
 * Hands every client the server's ability cheats ({@link AbilitySystemCheats}) — as the {@code /es ability} commands
 * change them, and as a player joins. Unreal's live in each process's console and are not replicated; ours are set on the
 * server alone, and a client that had not been told would refuse in its own gate what it then could not predict
 * (doc 33 §37.13). A world this process hosts is not told — the server it runs has the same switches already.
 *
 * <p>⚠️ What a server said lasts only while the client plays there: leaving, the switches go back to a fresh game's
 * ({@link #forgetServer}), so a server's cheats never follow a player into the next world they open (doc 33 §37.15).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class AbilityCheatsNetwork {

    /** Whether the switches here are what a server this client plays on said — so they go as it leaves. */
    private static volatile boolean toldByServer;

    private AbilityCheatsNetwork() {}

    /** The three switches as they stand. */
    public record CheatsPayload(boolean ignoreCooldowns, boolean ignoreCosts, float globalAbilityScale)
            implements CustomPacketPayload {

        public static final Type<CheatsPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "ability_cheats"));

        public static final StreamCodec<RegistryFriendlyByteBuf, CheatsPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBoolean(payload.ignoreCooldowns);
                    buf.writeBoolean(payload.ignoreCosts);
                    buf.writeFloat(payload.globalAbilityScale);
                },
                buf -> new CheatsPayload(buf.readBoolean(), buf.readBoolean(), buf.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(CheatsPayload.TYPE, CheatsPayload.STREAM_CODEC, AbilityCheatsNetwork::receive);
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ESPackets.sendTo(player, current());
        }
    }

    /** The switches as they stand, as a message. */
    public static CheatsPayload current() {
        return new CheatsPayload(
                AbilitySystemCheats.ignoreCooldowns,
                AbilitySystemCheats.ignoreCosts,
                AbilitySystemCheats.globalAbilityScale);
    }

    /** Tells every player on {@code server} the switches as they now stand. */
    public static void tellEveryone(MinecraftServer server) {
        CheatsPayload payload = current();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ESPackets.sendTo(player, payload);
        }
    }

    private static void receive(CheatsPayload payload, IPayloadContext context) {
        // a world this process hosts: its server's switches are these very statics — taking the message would only put
        // back, a tick late, what a second command in the meantime had changed
        if (context.connection().isMemoryConnection()) {
            return;
        }
        apply(payload);
    }

    /**
     * Takes the server's switches, until the client leaves; separate from the handler so a test can hand one in without
     * a connection.
     */
    public static void apply(CheatsPayload payload) {
        AbilitySystemCheats.ignoreCooldowns = payload.ignoreCooldowns();
        AbilitySystemCheats.ignoreCosts = payload.ignoreCosts();
        AbilitySystemCheats.globalAbilityScale =
                Float.isFinite(payload.globalAbilityScale()) ? payload.globalAbilityScale() : 1f;
        toldByServer = true;
    }

    /**
     * As this client leaves a server: if it took that server's switches, they go — back to a fresh game's. A world it
     * hosted told it nothing, so what was switched there stays this process's own, as Unreal's console variables do.
     */
    public static void forgetServer() {
        if (!toldByServer) {
            return;
        }
        toldByServer = false;
        AbilitySystemCheats.ignoreCooldowns = false;
        AbilitySystemCheats.ignoreCosts = false;
        AbilitySystemCheats.globalAbilityScale = 1f;
    }
}
