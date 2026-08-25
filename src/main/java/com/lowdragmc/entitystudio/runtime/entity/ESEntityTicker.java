package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;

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
        if (!studio.hasESContent() && !ESLevelRuntime.isTracked(entity)) {
            return;
        }
        ESEntityRuntime runtime = ESLevelRuntime.tick(entity);
        // after the trees ran, so what is published is this tick's answer and not last tick's —
        // which is what the movement mode used to cost when the entity published it before the pump.
        // The runtime is passed down rather than looked up again: this is the per-entity per-tick
        // path, and the lookup is two map reads that the pump has already done.
        if (runtime == null) {
            return;
        }
        if (entity.level().isClientSide) {
            ESStateReceiver.apply(entity, runtime);
            smoothProxy(entity);
        } else {
            ESStateSync.tick(entity, runtime);
        }
    }

    /**
     * One step of a watching client's interpolation, for <b>any</b> entity carrying a mover.
     *
     * <p>The other half of the fix described on {@code EntityMixin}: a replicated position arriving
     * is useless if nothing consumes it. This lived on {@code StudioEntity.tick} and so ran for our
     * own entity class alone, which stopped being the only thing that can carry a mover the moment
     * movement became a component on a prefab.
     *
     * <p>The autonomous copy is skipped because it is not being told anything — it simulates, and
     * corrections reach it on their own channel naming the move they refer to.
     */
    private static void smoothProxy(Entity entity) {
        var mover = ESEntityRuntime.drivingMover(entity);
        if (mover == null) {
            return;
        }
        mover.decayVisualOffset();
        if (mover.role() != com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS) {
            mover.clientLerpStep(entity);
        }
    }

    /** Prefab instances are per-entity state; nothing else frees them when an entity despawns. */
    @SubscribeEvent
    public static void onLevelTick(net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) {
        // before the sweep: the tick's changes are collected per entity and sent per player, so the
        // sending happens once, here, after every entity has had its say
        ESStateSync.flush(event.getLevel());
        StudioProfiler.onLevelTick(event.getLevel().isClientSide, event.getLevel().getGameTime());
        // the state cache lives on the entity runtime, so one sweep frees both
        ESLevelRuntime.prune(event.getLevel());
    }

    /**
     * A level that unloaded takes everything with it — ids mean nothing once it is gone.
     *
     * <p>One call, not two. The trees and the outbound state queue used to be separate per-level
     * tables that had to be forgotten in step by agreement; they are one object now, so there is no
     * longer a second one to forget.
     */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.world.level.Level level) {
            ESLevelRuntime.unload(level);
        }
    }
}
