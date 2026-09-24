package com.lowdragmc.entitystudio;

import com.lowdragmc.entitystudio.runtime.entity.ESCommands;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPrefabAssets;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Server-side hooks. The client's own hooks live in {@code client/EntityStudioClientListeners}. */
@EventBusSubscriber(modid = EntityStudio.MODID)
public class EntityStudioCommonListeners {

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(ESCommands.create());
    }

    /** A fresh server library, so one world's parsed assets do not outlive it. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PrefabAssets.installServer(new ServerPrefabAssets());
    }
}
