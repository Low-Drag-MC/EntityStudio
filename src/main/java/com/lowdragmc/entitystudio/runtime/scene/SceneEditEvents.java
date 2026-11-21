package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Keeps a scene's editor in its edit level, and the level's history going to the editor (doc 65 §10.3, §10.8).
 *
 * <p>Logging out and in after a simulation's: one run from the edit level first goes back into it, and only then does
 * the edit level go back to the world.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SceneEditEvents {

    private SceneEditEvents() {}

    /** Back where they came in, as a simulation's sandbox does: the void under a scene is easy to fall into. */
    @SubscribeEvent
    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        SceneEditSnapshot edited = SceneEditing.snapshot(player);
        // a scene's preview too (doc 65 §10.25): a spectator flown out of the world dies of it, and comes back into it
        SceneEditSnapshot snapshot = edited != null ? edited : ScenePreviews.snapshot(player);
        // simulating the scene, they come back in the simulation's sandbox: its own handler says where
        if (snapshot != null
                && !Simulations.isSimulating(player)
                && player.server.getLevel(snapshot.level()) instanceof SandboxLevel level
                && !level.isClosing()) {
            event.setDimensionTransition(new DimensionTransition(
                    level,
                    level.start(),
                    Vec3.ZERO,
                    level.startYaw(),
                    level.startPitch(),
                    DimensionTransition.DO_NOTHING));
        }
    }

    @SubscribeEvent
    public static void onRespawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.cameBack(player);
            ScenePreviews.cameBack(player);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.cameBack(player);
            ScenePreviews.cameBack(player);
        }
    }

    /**
     * Made in an edit level — put down, hatched from an egg, summoned — not loaded with its chunk. In a simulation of a
     * scene, its stand-ins and the objects for later stay out as its chunks bring them, as a world it is put into does
     * not get them (doc 65 §10.20).
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            if (event.loadedFromDisk()
                    && level instanceof SandboxLevel copy
                    && copy.source() != null
                    && SceneEditing.isEditLevel(copy.source())
                    && SceneObjects.leftOutOfPlay(event.getEntity())) {
                event.setCanceled(true);
                return;
            }
            if (event.loadedFromDisk()) {
                SceneEditing.objectLoaded(level, event.getEntity());
            } else {
                SceneEditing.objectAdded(level, event.getEntity());
            }
        }
    }

    /** Taken out of an edit level, or killed: not unloaded, nor gone to another dimension. */
    /**
     * Nothing is hurt in an edit level: frozen, a mob killed would lie there dying for good, its loot new objects.
     * {@code /kill} takes an object out, as the editor's Delete does — a step of the History.
     */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity entity = event.getEntity();
        if (!(entity instanceof Player)
                && entity.level() instanceof ServerLevel level
                && SceneEditing.isEditLevel(level)) {
            event.setCanceled(true);
            if (event.getSource().is(DamageTypes.GENERIC_KILL)) {
                SceneEditing.takeOut(level, entity);
            }
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        Entity entity = event.getEntity();
        Entity.RemovalReason reason = entity.getRemovalReason();
        if ((reason == Entity.RemovalReason.KILLED || reason == Entity.RemovalReason.DISCARDED)
                && event.getLevel() instanceof ServerLevel level) {
            SceneEditing.objectRemoved(level, entity);
        }
    }

    /** Fired before the player's save is written ({@code PlayerList.remove}), so what is saved is them put back. */
    /**
     * After a simulation's ({@code SimulationEvents}, at the normal priority), whose way home may be into the edit level
     * or the preview.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.leave(player);
            ScenePreviews.leave(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.recover(player);
            ScenePreviews.recover(player);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        // before the histories: a paste done this tick is a step of this tick
        ScenePlacing.tick(event.getServer());
        SceneEditing.flushHistories(event.getServer());
        SceneClips.tick(event.getServer());
    }

    /** A placement under way stops where it is, its chunks let go of while the levels are still there. */
    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        ScenePlacing.clear();
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        ScenePlacing.clear();
        SceneEditing.clearHistories();
        SceneClips.clear();
        SceneAssets.INSTANCE.clear();
    }
}
