package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The target actors in play, and their tick</b> — what Unreal's world tick is to its target actors: the
 * server's are ticked with the server, a client's every frame (the reticle follows the aim, and a tick is a
 * twentieth of a second too slow for that). Each side ticks only its own, on its own thread.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class TargetActors {

    private static final List<GameplayAbilityTargetActor> SERVER = new ArrayList<>();
    private static final List<GameplayAbilityTargetActor> CLIENT = new ArrayList<>();

    private TargetActors() {
    }

    private static List<GameplayAbilityTargetActor> sideOf(GameplayAbilityTargetActor actor) {
        Level level = actor.level();
        return level != null && level.isClientSide() ? CLIENT : SERVER;
    }

    /** Puts a started actor into its side's tick. */
    public static void add(GameplayAbilityTargetActor actor) {
        List<GameplayAbilityTargetActor> side = sideOf(actor);
        if (!side.contains(actor)) {
            side.add(actor);
        }
    }

    static void remove(GameplayAbilityTargetActor actor) {
        SERVER.remove(actor);
        CLIENT.remove(actor);
    }

    /** How many are in play on both sides — the leak reading. */
    public static int live() {
        return SERVER.size() + CLIENT.size();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        tick(SERVER, 0.05f);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        List.copyOf(SERVER).forEach(GameplayAbilityTargetActor::destroy);
        SERVER.clear();
    }

    /** A client frame — called by the client's frame driver, which common code cannot subscribe to. */
    public static void tickClient(float deltaSeconds) {
        tick(CLIENT, deltaSeconds);
    }

    /** The client left its world: whatever was aiming there goes. */
    public static void forgetClient() {
        List.copyOf(CLIENT).forEach(GameplayAbilityTargetActor::destroy);
        CLIENT.clear();
    }

    private static void tick(List<GameplayAbilityTargetActor> side, float deltaSeconds) {
        if (side.isEmpty()) {
            return;
        }
        // over a copy: a tick may confirm, and a confirmed actor leaves the list
        for (GameplayAbilityTargetActor actor : List.copyOf(side)) {
            if (!actor.isDestroyed()) {
                actor.tick(deltaSeconds);
            }
        }
    }
}
