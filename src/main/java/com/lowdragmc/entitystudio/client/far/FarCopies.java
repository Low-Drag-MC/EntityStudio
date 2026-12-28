package com.lowdragmc.entitystudio.client.far;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.far.FarBodiesPayload;
import com.lowdragmc.entitystudio.runtime.far.FarBodyWire;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The stand-ins of the bodies this client is told of from afar ({@link FarBodiesPayload}), in the level it is in.
 *
 * <p>When the body itself is sent, its stand-in is drawn on in its place for the few ticks it takes to be ready
 * ({@link #standsInFor}), then goes; when the body is no longer sent the server tells of it at once. So it is drawn once
 * all the while.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class FarCopies {

    private static final Map<UUID, FarCopy> COPIES = new LinkedHashMap<>();

    @Nullable
    private static ClientLevel level;

    private static int ticks;

    private FarCopies() {}

    public static void receive(FarBodiesPayload payload) {
        ClientLevel now = Minecraft.getInstance().level;
        if (now == null) {
            return;
        }
        if (payload.clear() || now != level) {
            clear();
            level = now;
        }
        for (UUID id : payload.gone()) {
            FarCopy copy = COPIES.get(id);
            if (copy != null) {
                copy.ended();
            }
        }
        for (FarBodiesPayload.Body body : payload.bodies()) {
            FarCopy copy = COPIES.computeIfAbsent(body.id(), id -> new FarCopy(now, id));
            try {
                copy.told(body);
            } catch (RuntimeException e) {
                WarnOnce.warn("far-copy-" + e.getClass().getName(), e, "A body is not shown from afar");
                COPIES.remove(body.id());
                copy.remove();
            }
        }
    }

    static Collection<FarCopy> all() {
        return COPIES.values();
    }

    /** Whether {@code entity} is not drawn yet, a stand-in still being in its place. */
    public static boolean standsInFor(Entity entity) {
        FarCopy copy = COPIES.isEmpty() ? null : COPIES.get(entity.getUUID());
        return copy != null && copy.standsInFor(entity);
    }

    /** What stands for the body {@code id} of the server's now; null for none. */
    @Nullable
    public static Entity of(UUID id) {
        FarCopy copy = COPIES.get(id);
        return copy == null ? null : copy.entity();
    }

    /** The body itself is here: before the first frame it could be drawn in. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        FarCopy copy =
                event.getLevel() != level ? null : COPIES.get(event.getEntity().getUUID());
        if (copy != null) {
            copy.joined(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() != level || COPIES.isEmpty()) {
            return;
        }
        ticks++;
        for (FarCopy copy : List.copyOf(COPIES.values())) {
            tick(copy);
        }
    }

    /** After what it rides, which has it where that is by then. */
    private static void tick(FarCopy copy) {
        if (!copy.beginsTick(ticks)) {
            return;
        }
        FarBodyWire.Ride ride = copy.ride();
        FarCopy vehicle = ride == null ? null : COPIES.get(ride.vehicle());
        if (vehicle != null) {
            tick(vehicle);
        }
        boolean done = true;
        try {
            done = !copy.tick();
        } catch (RuntimeException e) {
            WarnOnce.warn("far-copy-tick-" + e.getClass().getName(), e, "A body is no longer shown from afar");
        }
        if (done) {
            COPIES.remove(copy.id());
            copy.remove();
        }
    }

    /** Born again: the server starts over with a player, and may have nothing to tell of the ones it told before. */
    @SubscribeEvent
    public static void onPlayerReplaced(ClientPlayerNetworkEvent.Clone event) {
        clear();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == level) {
            clear();
            level = null;
        }
    }

    private static void clear() {
        COPIES.values().forEach(FarCopy::remove);
        COPIES.clear();
        FarDrawing.forget();
    }
}
