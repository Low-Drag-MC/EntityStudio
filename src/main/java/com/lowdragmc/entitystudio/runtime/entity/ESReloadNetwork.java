package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * The receiving half of {@link ESReloadPrefabsPayload} — see it for why this exists.
 *
 * <p>Its own class rather than a third entry in {@code ESStateNetwork}, which is about component
 * state and says so: a reload is an authoring convenience and shares nothing with it but the event.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESReloadNetwork {

    private ESReloadNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(
                        ESReloadPrefabsPayload.TYPE, ESReloadPrefabsPayload.STREAM_CODEC, ESReloadNetwork::reload);
    }

    /**
     * Drops this client's trees. The next tick rebuilds them, from whatever the library says now — and what was derived
     * from more than its own asset is derived again ({@code ESAssets.reloaded}), as on the server.
     *
     * <p>⚠️ Every level this client has a runtime table for and not just the player's, for the same
     * reason the server end does it per level: a tree in a level nobody is standing in is still a
     * tree that was built from the old prefab.
     */
    private static void reload(ESReloadPrefabsPayload payload, IPayloadContext context) {
        ESAssets.reloaded();
        Player player = context.player();
        if (player != null) {
            ESLevelRuntime.reloadPrefabs(player.level());
        }
    }
}
