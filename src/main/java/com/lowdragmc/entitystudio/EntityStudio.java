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
        // Before anything can deserialize a prefab: LDLib2 memoizes the accessor it finds for a
        // type on first lookup, so registering after the first component is read would leave that
        // type permanently resolved to the wrong (default) accessor.
        com.lowdragmc.entitystudio.runtime.prefab.ESAccessors.registerAll();
        com.lowdragmc.entitystudio.runtime.entity.ESEntities.register(modEventBus);
        com.lowdragmc.entitystudio.runtime.entity.ESAttachments.register(modEventBus);
        modEventBus.addListener(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent.class,
                event -> event.enqueueWork(
                        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents::register));
    }
}
