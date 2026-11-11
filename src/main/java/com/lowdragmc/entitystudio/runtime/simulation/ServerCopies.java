package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PropertyPath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The server's copy of the object the editor's Inspector shows, streamed to whoever watches it, and its edits applied one
 * property at a time (doc 63 §11.15). Only in the asker's own sandbox.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ServerCopies {

    /** Path names for the own properties that are not fields: set through their setters, as the Inspector's rows do. */
    public static final String SWITCH = "enabled";
    public static final String VISIBLE = "visible";

    private static final Map<UUID, ObjectAddress> WATCHERS = new ConcurrentHashMap<>();
    /** The last edit applied per player, sent with every copy so the client can drop copies older than its edits. */
    private static final Map<UUID, Integer> APPLIED = new ConcurrentHashMap<>();

    private ServerCopies() {
    }

    static void inspect(SimulationPayloads.Inspect inspect, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            watch(player, inspect.address().orElse(null));
        }
    }

    static void edit(SimulationPayloads.Edit edit, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            edit(player, edit);
        }
    }

    /** @return whether it is watched now: only while the player is in their own sandbox */
    public static boolean watch(ServerPlayer player, @Nullable ObjectAddress address) {
        if (address == null || Simulations.ownSandbox(player) == null) {
            WATCHERS.remove(player.getUUID());
            return false;
        }
        WATCHERS.put(player.getUUID(), address);
        send(player, address);
        return true;
    }

    /**
     * @return whether it was set: only in the player's own sandbox. ⚠️ Counted as applied whether or not: the client
     * drops every copy older than its last edit, and one to an object just gone would otherwise stop them all.
     */
    public static boolean edit(ServerPlayer player, SimulationPayloads.Edit edit) {
        APPLIED.put(player.getUUID(), edit.sequence());
        SandboxLevel sandbox = Simulations.ownSandbox(player);
        ESObject object = sandbox == null ? null : edit.address().resolve(sandbox);
        if (object == null) {
            return false;
        }
        boolean set;
        try {
            set = apply(object, edit.component().orElse(null), edit.path(), edit.data());
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] {}'s edit to {} could not be applied", player.getName().getString(),
                    edit.path(), e);
            set = false;
        }
        send(player, edit.address());
        return set;
    }

    /** Own properties and components, without children. */
    public static CompoundTag copyOf(ESObject object) {
        return object.serialize(child -> null);
    }

    /**
     * Sets one edited property on the live object: the edited data is read into a detached scratch copy and only the
     * property at {@code path} is carried over (see {@link PropertyPath} for why the live one is never deserialized).
     *
     * @param component the edited component, or null for the object's own properties
     * @param path      field names from the component, or from the object's transform; {@link #SWITCH} /
     *                  {@link #VISIBLE} for the own switches
     * @return whether it was set
     */
    public static boolean apply(ESObject object, @Nullable UUID component, List<String> path, CompoundTag data) {
        if (path.isEmpty()) {
            return false;
        }
        if (component == null) {
            ESObject edited = ESObject.deserialize(data);
            return switch (path.getFirst()) {
                case SWITCH -> {
                    object.setEnabled(edited.isEnabled());
                    yield true;
                }
                case VISIBLE -> {
                    object.setVisible(edited.isVisible());
                    yield true;
                }
                default -> copyAcross(edited.transform(), object.transform(), path);
            };
        }
        ESComponent live = object.componentById(component);
        ESComponent edited = live == null ? null : ESComponents.create(live.type());
        if (edited == null) {
            return false;
        }
        edited.deserialize(data);
        boolean set;
        if (path.equals(List.of(SWITCH))) {
            live.setEnabled(edited.isEnabled());
            set = true;
        } else {
            set = copyAcross(edited, live, path);
        }
        if (set) {
            live.markStateDirty();
        }
        return set;
    }

    private static boolean copyAcross(Object from, Object to, List<String> names) {
        List<Field> source = PropertyPath.resolve(from, names);
        List<Field> target = PropertyPath.resolve(to, names);
        return source != null && target != null && PropertyPath.set(to, target, PropertyPath.get(from, source));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (WATCHERS.isEmpty() || event.getServer().getTickCount() % DebugNetwork.PERIOD_TICKS != 0) {
            return;
        }
        for (Map.Entry<UUID, ObjectAddress> entry : WATCHERS.entrySet()) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null || Simulations.ownSandbox(player) == null) {
                WATCHERS.remove(entry.getKey());
            } else {
                send(player, entry.getValue());
            }
        }
    }

    private static void send(ServerPlayer player, ObjectAddress address) {
        ESObject object = address.resolve(player.level());
        ESPackets.sendTo(player, new SimulationPayloads.ServerCopy(address,
                Optional.ofNullable(object).map(ServerCopies::copyOf), APPLIED.getOrDefault(player.getUUID(), 0)));
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        WATCHERS.remove(event.getEntity().getUUID());
        APPLIED.remove(event.getEntity().getUUID());
    }

    @Nullable
    public static ObjectAddress watchedBy(UUID player) {
        return WATCHERS.get(player);
    }
}
