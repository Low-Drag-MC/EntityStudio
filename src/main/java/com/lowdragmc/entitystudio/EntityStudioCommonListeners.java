package com.lowdragmc.entitystudio;

import com.lowdragmc.entitystudio.runtime.entity.ESCommands;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Server-side hooks. The client's own hooks live in {@code client/EntityStudioClientListeners}. */
@EventBusSubscriber(modid = EntityStudio.MODID)
public class EntityStudioCommonListeners {

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(ESCommands.create());
    }
}
