package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Keeps a scene's editor in its edit level, and the level's history going to the editor (doc 65 §10.3). */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SceneEditEvents {

    private SceneEditEvents() {}

    /** Back where they came in, as a simulation's sandbox does: the void under a scene is easy to fall into. */
    @SubscribeEvent
    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        SceneEditSnapshot snapshot = SceneEditing.snapshot(player);
        if (snapshot != null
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

    /** Respawned in its edit level: told again it is frozen, which the respawn's own packets undo, and flying again. */
    @SubscribeEvent
    public static void onRespawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.respawned(player);
        }
    }

    /** Fired before the player's save is written ({@code PlayerList.remove}), so what is saved is them put back. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.leave(player);
        }
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SceneEditing.recover(player);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        SceneEditing.flushHistories(event.getServer());
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        SceneEditing.clearHistories();
    }
}
