package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Drives every entity's prefab trees, on both sides.
 *
 * <p>{@code EntityTickEvent.Post} rather than an injection into {@code Entity.tick}, because the
 * two are not equivalent: the event fires at the <i>call site</i> in {@code tickNonPassenger}, so it
 * reaches the eight vanilla families that override {@code tick()} without calling {@code super}
 * (displays, markers, item frames, paintings, minecarts, TNT, falling blocks, end crystals) — on
 * which a mount was previously accepted, replicated, and then silently ignored for ever. It also
 * genuinely runs after the whole tick, where the injection ran before AI and before {@code move()},
 * since every subclass that matters calls {@code super.tick()} first.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESEntityTicker {

    private ESEntityTicker() {
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        // The overwhelming majority of entities carry nothing, so this is the fast path out — but it
        // cannot be "has content" alone: the tick is also what tears the trees down, and an entity
        // whose last mount was just removed has no content and still has a tree.
        if (!(entity instanceof IESEntity studio)) {
            return;
        }
        if (studio.hasESContent() || ESEntityInstances.isTracked(entity)) {
            ESEntityInstances.tick(entity);
        }
    }

    /** Prefab instances are per-entity state; nothing else frees them when an entity despawns. */
    @SubscribeEvent
    public static void onLevelTick(net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) {
        ESEntityInstances.prune(event.getLevel());
    }

    /** A level that unloaded takes its whole table with it — ids mean nothing once it is gone. */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.world.level.Level level) {
            ESEntityInstances.forget(level);
        }
    }
}
