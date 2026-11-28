package com.lowdragmc.entitystudio.test;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.gametest.framework.GameTestServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Settings a test run's world starts with that a player's would not: the GameTest server, the uitest harness
 * ({@code ldlib2.uitest.run}) and the multiplayer harness ({@code ldlib2.mptest.role}).
 *
 * <p>The built-in player is not put on first joins: every scenario logs a new player into a new world, and they draw,
 * count and move vanilla's player (a GameTest's mock players join too). The tests of it call
 * {@code DefaultPlayerBody.firstJoin} themselves.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class HarnessDefaults {

    private HarnessDefaults() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        boolean harness = event.getServer() instanceof GameTestServer
                || System.getProperty("ldlib2.uitest.run") != null
                || System.getProperty("ldlib2.mptest.role") != null;
        if (harness) {
            ((ModConfigSpec.BooleanValue) ESServerConfig.SPEC.getValues().get("players.wearBuiltInPlayerOnFirstJoin"))
                    .set(false);
        }
    }
}
