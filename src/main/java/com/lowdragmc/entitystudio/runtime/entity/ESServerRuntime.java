package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * The server half of the instance lifecycle.
 *
 * <p>Only the sweep, for now: a dedicated server builds no trees, because it loads no assets
 * (design doc 16 §4.1). The table it sweeps is therefore empty today — this exists so that when
 * the movement component gives the server a reason to hold a tree, the thing that frees it is
 * already wired rather than remembered.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESServerRuntime {

    private ESServerRuntime() {
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!event.getLevel().isClientSide) {
            ESEntityInstances.prune(event.getLevel());
        }
    }
}
