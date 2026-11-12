package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodyEvent;
import com.lowdragmc.minebox3d.physics.Body;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A client's copies of the servers' root rigid bodies, by entity</b> (doc 56 §21.7 #6, #9): a root body is a MineBox3D
 * synced body, named {@link RigidBodyComponent#BODY_NAME} and made with its entity's id as its user data, and its copy
 * here is what the entity and its root object follow. Only on a client's levels: a server has no copies.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SyncedRigidBodies {

    private static final Map<Level, Int2ObjectOpenHashMap<Body>> BY_ENTITY = new WeakHashMap<>();

    private SyncedRigidBodies() {}

    /** The copy of entity {@code entityId}'s root body in {@code level}, or null while there is none. */
    @Nullable
    public static Body replicaOf(Level level, int entityId) {
        Int2ObjectOpenHashMap<Body> copies = BY_ENTITY.get(level);
        Body found = copies == null ? null : copies.get(entityId);
        return found != null && found.isValid() ? found : null;
    }

    @SubscribeEvent
    public static void onAdded(SyncedBodyEvent.Added event) {
        Body replica = event.getReplica();
        if (RigidBodyComponent.BODY_NAME.equals(replica.name()) && replica.userData() >= 0) {
            BY_ENTITY
                    .computeIfAbsent(event.getLevel(), level -> new Int2ObjectOpenHashMap<>())
                    .put((int) replica.userData(), replica);
        }
    }

    /**
     * ⚠️ Let go with its level: a copy's script handle holds the level, so a weak key alone never goes — and a client
     * leaving a world closes its physics without a Removed for each copy.
     */
    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            BY_ENTITY.remove(level);
        }
    }

    @SubscribeEvent
    public static void onRemoved(SyncedBodyEvent.Removed event) {
        Body replica = event.getReplica();
        Int2ObjectOpenHashMap<Body> copies = BY_ENTITY.get(event.getLevel());
        if (copies != null
                && RigidBodyComponent.BODY_NAME.equals(replica.name())
                && copies.get((int) replica.userData()) == replica) {
            copies.remove((int) replica.userData());
        }
    }
}
