package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.OverlapLedger;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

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

    private ESEntityTicker() {}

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
        tickTrees(entity);
    }

    /** Its trees' tick: built if they are not, run, and what they publish sent or taken in. */
    public static void tickTrees(Entity entity) {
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
     * The drawing's own clock, for <b>any</b> entity carrying a mover: a correction's offset spent a
     * little, and a watched body's look eased toward what vanilla said ({@code EntityMixin}).
     *
     * <p>The autonomous copy's look is skipped because it is not being told it — it steers it.
     */
    private static void smoothProxy(Entity entity) {
        var mover = ESEntityRuntime.drivingMover(entity);
        if (mover == null) {
            return;
        }
        mover.decayVisualOffset();
        if (mover.role() != MovementRole.AUTONOMOUS) {
            mover.clientLerpStep(entity);
        }
    }

    /**
     * <b>An entity is finished — free its trees, now.</b>
     *
     * <p>{@code EntityLeaveLevelEvent} fires synchronously inside {@code Entity.setRemoved}, on
     * <b>both</b> sides ({@code ClientLevel:1131}, {@code ServerLevel:1820}). The client half is the
     * one that had no other honest answer: entities appear and vanish there because the server said
     * so, and none of that has a despawn hook of its own. Nobody had looked for this event; it exists.
     *
     * <p>⚠️⚠️ <b>The {@code isRemoved()} guard is the whole of getting this right.</b> The event means
     * "this level's storage stopped <i>tracking</i> it", which is not "it stopped existing" — an
     * entity that moves into a section whose chunk is not loaded is untracked and perfectly alive, and
     * will be tracked again. Ending its trees there throws away every playhead, blueprint variable and
     * movement mode it held, and hands back null in the same tick. That is not hypothetical: ungated,
     * it made {@code StudioEntity.movement()} null in the middle of {@code MovementProxyGameTest}'s
     * teleport case. {@code setRemoved} writes the reason before calling the level callback, so the
     * guard is exact.
     *
     * <p>Which also means this sees only one of the two orders an entity can end in;
     * {@code ESLevelRuntime.prune} sees the other, and explains the split.
     */
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        Entity entity = event.getEntity();
        // ⚠️ Every leave, not only a removal: an entity this level stopped tracking is not in it to be
        // overlapped either, and nothing would tick the volumes that noticed it to say so. Unreal ends
        // an actor's overlaps when it is unregistered for the same reason. Before the trees go, so a
        // handler still finds the entity's own volumes where they were.
        OverlapLedger.endEverythingWith(entity);
        if (entity.isRemoved()) {
            ESLevelRuntime.forget(event.getLevel(), entity.getId());
        } else {
            // untracked and alive: its trees stay, and so would its volumes, where it was — a trigger
            // would find one there on its next update. Out until it ticks again and places them: the
            // prefab's, and a swing's own Shape, which no tree holds.
            for (var volume : Body.of(entity).volumes()) {
                volume.leaveWorld();
            }
            OpenAttackWindows.leaveWorld(entity);
        }
    }

    /** Flushes this tick's outbound state, then frees anything that has been removed since. */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        // before the sweep: the tick's changes are collected per entity and sent per player, so the
        // sending happens once, here, after every entity has had its say
        ESStateSync.flush(event.getLevel());
        // a remote call held for a tree that never comes is aged out here, not left for good
        ESRpc.expirePending(event.getLevel().isClientSide);
        StudioProfiler.onLevelTick(
                event.getLevel().isClientSide, event.getLevel().getGameTime());
        // ⚠️ Per level and not per entity: a mob carrying a poison is rare, and the per-entity path
        // above is the one that exists to make an entity carrying nothing cost nothing.
        PlainBodyEffects.tick(event.getLevel());
        // the prefabs standing in the level by themselves — a target actor, its reticle — on either side
        ESLevelRuntime.tickPlaced(event.getLevel());
        // the other half of onEntityLeaveLevel, not a fallback for it: this is what ends the
        // entities of an unloading chunk, which are untracked before they are removed and so reach
        // that event while still alive. See ESLevelRuntime.prune.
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
        if (event.getLevel() instanceof Level level) {
            ESLevelRuntime.unload(level);
            // ⚠️ Here rather than in its own handler, so the two cannot get out of step — and
            // because this one owns NATIVE memory: a level whose collision world is not released
            // leaks off-heap, where no heap dump will name this mod.
            CollisionWorld.unload(level);
            // and the ragdolls' scene: native bodies too, the trees' own already let go of above (doc 56 §20)
            LevelPhysicsScene.unload(level);
            // ⚠️ And the attack windows of that level, AFTER the trees: releasing them is what closes
            // a window properly, and this is the backstop for one that somehow was not — see
            // OpenAttackWindows.unload, which is where the reasoning lives.
            OpenAttackWindows.unload(level);
            // and the poisons on that level's ordinary mobs: entity ids mean nothing once it is gone
            PlainBodyEffects.unload(level);
            // and its navigation data — sections of a level nobody can path in any more
            NavigationSystem.unload(level);
            // and its perception — listeners and sources of a level nobody perceives in any more (doc 50 §6)
            PerceptionSystem.unload(level);
        }
    }
}
