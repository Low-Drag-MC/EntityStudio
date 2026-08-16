package com.lowdragmc.entitystudio;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(EntityStudio.MODID)
public class EntityStudio {
    public static final String MODID = "entitystudio";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EntityStudio(IEventBus modEventBus, ModContainer modContainer) {
        com.lowdragmc.entitystudio.runtime.entity.ESEntities.register(modEventBus);
    }
}
