package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.MoveIgnores;
import com.lowdragmc.entitystudio.runtime.collision.OverlapLedger;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyCopies;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.far.FarBodies;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Drives every entity's prefab trees, on both sides, and ends them when their entity or level goes.
 *
 * <p>{@code EntityTickEvent.Post} rather than an injection into {@code Entity.tick}: the event fires at the call site
 * in {@code tickNonPassenger}, so it reaches the vanilla families that override {@code tick()} without calling
 * {@code super} (displays, markers, item frames, paintings, minecarts, TNT, falling blocks, end crystals), on which a
 * mount was otherwise accepted, replicated and silently ignored. It also runs after the whole tick, where an injection
 * into {@code Entity.tick} runs before AI and {@code move()}, as subclasses call {@code super.tick()} first.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ESEntityTicker {

    private ESEntityTicker() {}

    /** Before anything in the tick reads the old position, cancelled or not. */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onEntityTickStart(EntityTickEvent.Pre event) {
        IESEntity.of(event.getEntity()).esSetTickReached(true);
        MovedBetweenTicks.tickStarts(event.getEntity());
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        PlainBodyEffects.tick(entity);
        if (hasTrees(entity)) {
            tickTrees(entity);
        }
    }

    /**
     * The fast path out for the many entities that carry nothing, but not on "has content" alone: the tick also tears
     * the trees down, and an entity whose last mount was just removed has no content and still a tree.
     */
    private static boolean hasTrees(Entity entity) {
        return entity instanceof IESEntity studio && (studio.hasESContent() || ESLevelRuntime.isTracked(entity));
    }

    /**
     * A client's {@code tickNonPassenger} ended without the entity's {@code EntityTickEvent}: another mod left its tick
     * out, as some do for what the camera does not see. Its trees tick all the same. The server's copy goes on, and a
     * mover that stands still here leaves the body where it was last seen: in view of nobody, so never ticked again, and
     * missing from where it really is. One whose event was cancelled (a frozen entity) is not ticked: something meant it.
     *
     * @param untouched whether nothing of the tick was done, the entity's old position not taken either
     */
    public static void tickLeftOut(Entity entity, boolean untouched) {
        if (!hasTrees(entity)) {
            return;
        }
        if (untouched) {
            entity.setOldPosAndRot();
            entity.tickCount++;
        }
        MovedBetweenTicks.tickStarts(entity);
        tickTrees(entity);
    }

    /** Its trees' tick: built if they are not, run, and what they publish sent or taken in. */
    public static void tickTrees(Entity entity) {
        if (!entity.level().isClientSide) {
            // the trees built last tick take the state the body was saved with, before this tick runs them
            MountStates.applyPending(entity);
        }
        ESEntityRuntime runtime = ESLevelRuntime.tick(entity);
        // after the trees ran, so what is published is this tick's answer, not last tick's. The runtime is passed
        // down rather than looked up again on this per-entity per-tick path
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
     * The drawing's own clock, for any entity with a driving mover: a correction's offset spent a little, and a watched
     * body's look eased toward what vanilla said ({@code EntityMixin}). Not the autonomous copy's look, which it steers
     * rather than is told.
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

    /** Last, as one before it may cancel the coming in. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        ESLevelRuntime.arrived(event.getEntity());
    }

    /** Before any entity's tick, and in a frozen level too, which has none. */
    @SubscribeEvent
    public static void onLevelTickStart(LevelTickEvent.Pre event) {
        ESLevelRuntime.standBy(event.getLevel());
    }

    /**
     * An entity is leaving its level's tracking: free its trees now if it is gone. {@code EntityLeaveLevelEvent} fires
     * synchronously inside {@code Entity.setRemoved}, on both sides; on the client it is the only despawn hook there is.
     *
     * <p>The {@code isRemoved()} guard is what makes this right. The event means "this level stopped tracking it", not
     * "it stopped existing": an entity that moves into a section whose chunk is not loaded is untracked, alive, and will
     * be tracked again, and ending its trees would throw away every playhead, blueprint variable and movement mode it
     * held. {@code setRemoved} writes the reason before calling the level callback, so the guard is exact. So this sees
     * only one of the two orders an entity can end in; {@code ESLevelRuntime.prune} sees the other.
     */
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        Entity entity = event.getEntity();
        // every leave, not only a removal: an untracked entity is not there to be overlapped, and nothing would tick
        // the volumes that noticed it to say so (Unreal ends an actor's overlaps when it is unregistered). Before the
        // trees go, so a handler still finds the entity's own volumes where they were
        OverlapLedger.endEverythingWith(entity);
        FarBodies.left(event.getLevel(), entity);
        if (entity.isRemoved()) {
            // told before its trees go, so a script on one hears it (doc 90)
            EndPlayReason reason = EntityLifecycle.reasonFor(entity);
            EntityLifecycle.ended(entity, reason);
            ESLevelRuntime.forget(event.getLevel(), entity.getId(), reason);
        } else {
            // untracked and alive: its trees stay, but its volumes leave the world, or a trigger would find one where
            // it was. Back once it is tracked (ESLevelRuntime.standBy), and as it ticks a swing's own Shape, which no
            // tree holds
            for (var volume : Body.of(entity).volumes()) {
                volume.leaveWorld();
            }
            ESLevelRuntime.leftLevel(entity);
            OpenAttackWindows.leaveWorld(entity);
        }
    }

    /** Flushes this tick's outbound state, then frees anything that has been removed since. */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        // after every entity has had its say: changes are collected per entity and sent once per player
        ESStateSync.flush(event.getLevel());
        // whoever starts seeing one from afar is sent its whole state as it is now, and the changes from the next tick
        // on
        FarBodies.tick(event.getLevel());
        // a remote call held for a tree that never comes is aged out, not left for good
        ESRpc.expirePending(event.getLevel());
        StudioProfiler.onLevelTick(
                event.getLevel().isClientSide, event.getLevel().getGameTime());
        // after every body's own tick, which is what runs the effects on it
        PlainBodyEffects.sweep(event.getLevel());
        PlainBodyCopies.tick(event.getLevel());
        // after the entities, whose trees made and dropped bodies: the ones made since are told whom to let through
        MoveIgnores.tick(event.getLevel());
        // the prefabs standing in the level by themselves (a target actor, its reticle), on either side
        ESLevelRuntime.tickPlaced(event.getLevel());
        // a server's sequences, on by a tick (doc 69): a client's go by its frames
        Sequences.tick(event.getLevel());
        // the other half of onEntityLeaveLevel, not a fallback: ends the entities of an unloading chunk, which reach
        // that event still alive. See ESLevelRuntime.prune
        ESLevelRuntime.prune(event.getLevel());
        // who got on and off what this tick, every entity having moved; after the gone have ended, so the scripts of
        // one unloaded with its chunk hear none of it, as those of one killed do (doc 90 §7)
        EntityRiding.tick(event.getLevel());
        // what changed surfaces held, looked at again once everything this tick has been put where it goes
        BuildableSurfaces.tick(event.getLevel());
    }

    /** A level that unloaded takes everything with it; ids mean nothing once it is gone. */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            // before the trees go: what a sequence put up or looked through is taken down by the sequence
            Sequences.unload(level);
            // before the trees go too: their buildable colliders leave with the level, which takes nothing down
            BuildableSurfaces.unload(level);
            ESLevelRuntime.unload(level);
            // after the trees, whose teardown may still put a roof (a script's end asking a volume)
            WeatherRoofs.unload(level);
            // in this handler so the two cannot get out of step. It owns native memory: an unreleased collision world
            // leaks off-heap, where no heap dump names this mod
            CollisionWorld.unload(level);
            // the ragdolls' scene: native bodies too, the trees' own already let go of above (doc 56 §20)
            LevelPhysicsScene.unload(level);
            // after the trees, whose release closes their windows properly; this is the backstop (see
            // OpenAttackWindows.unload)
            OpenAttackWindows.unload(level);
            // the poisons on that level's ordinary mobs, and a client's copies of them
            PlainBodyEffects.unload(level);
            PlainBodyCopies.unload(level);
            NavigationSystem.unload(level);
            // perception listeners and sources (doc 50 §6)
            PerceptionSystem.unload(level);
            // by actor, and an actor holds its level
            DebugDraw.flushDebugStrings(level);
        }
    }
}
