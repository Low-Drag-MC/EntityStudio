package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * The receiving half of {@link ESReloadPrefabsPayload}. Not in {@code ESStateNetwork}, which is about component state:
 * a reload is an authoring convenience and shares nothing with it but the event.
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
     * The next tick builds the trees in the player's level anew, from whatever the library holds now. What was derived
     * from more than its own asset is derived again ({@code ESAssets.reloaded}), as on the server.
     */
    private static void reload(ESReloadPrefabsPayload payload, IPayloadContext context) {
        ESAssets.reloaded();
        ESPreload.reloaded(true);
        Player player = context.player();
        if (player != null) {
            ESLevelRuntime.reloadPrefabsAtNextTick(player.level());
        }
    }
}
