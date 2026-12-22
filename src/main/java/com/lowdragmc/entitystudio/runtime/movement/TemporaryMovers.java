package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Lends a mover to a body that has none, so a launch or a knockback is the same layered move on a vanilla zombie as on
 * our own characters.
 *
 * <p>A {@link LayeredMove} lives in the state of a {@link MovementComponent} on a mounted prefab. Vanilla's physics
 * has no seam for "no gravity for the next fifteen ticks" ({@code aiStep} applies it every tick), so a knock-up that
 * hangs cannot be expressed on a vanilla body; the alternative was a second movement implementation beside the
 * solver, the kind {@code WalkForwardComponent} records having deleted.
 *
 * <p>Mounts {@link #PREFAB} (one object with a {@link CharacterMovementComponent} and a
 * {@link TemporaryMoverComponent}) under a reserved id with {@link ESMountFlags#LOGIC}: drives the body, never drawn.
 * When the last layered move ends, {@link TemporaryMoverComponent} takes the mount off and vanilla has the body back.
 *
 * <p>Never on a body that already has a driving mover: {@link #start} queues on that one, since two movers writing one
 * velocity move the body at about twice the speed it animates at.
 *
 * <p>While mounted it is a real mover: vanilla's {@code travel} is suppressed, so a mob's pathfinding moves nothing.
 * That is what a knock-up wants, and why handing the body back promptly is the feature working at all.
 *
 * <p>A player is deliberately not special-cased. A player predicts their own movement, so a mount arriving mid-flight
 * must reach their client and start predicting there, and the ticks in between disagree with the server. Launching a
 * player works best when the player already has a mover.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class TemporaryMovers {

    /**
     * The mount id, reserved. Fixed so a second launch on a body still hanging from the first re-uses the mount
     * instead of stacking movers ({@code ESMounts.with} treats one id as one mount).
     */
    public static final String MOUNT_ID = "es_temporary_mover";

    /** The built-in tree, needing no file ({@link Prefabs}). */
    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "temporary_mover");

    private TemporaryMovers() {}

    /** Declares {@link #PREFAB}. Called by {@code Prefabs.bootstrap} on both dists. */
    public static void register() {
        Prefabs.register(PREFAB, TemporaryMovers::build);
    }

    /**
     * One object, two components, no geometry. A character mover, not a bare {@link MovementComponent}, because a
     * launched body has to land: falling, the ground check and the walking mode are on the character mover.
     */
    private static ESObject build() {
        ESObject root = new ESObject("TemporaryMover");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new TemporaryMoverComponent());
        return root;
    }

    /**
     * Starts a layered move on any body, lending it a mover first if it has none.
     *
     * <p>The move cannot be queued when the mount is added: the tree is built inside {@code ESEntityRuntime.sync}, so
     * when this returns there is no mover yet, and the caller (a graph node fired once from a notify) will not run
     * again. So the move waits in {@link #PENDING}, and {@link TemporaryMoverComponent} takes it on its first tick, the
     * tick the tree appears.
     *
     * @return whether the move will run: false only on a client, or on a body that cannot carry a mount
     */
    public static boolean start(Entity entity, LayeredMove move) {
        if (entity.level().isClientSide()) {
            return false;
        }
        MovementComponent existing = DrivenEntities.drivingMover(entity);
        if (existing != null) {
            return existing.queueLayeredMove(move);
        }
        if (!(entity instanceof IESEntity es)) {
            return false;
        }
        es.addESMount(new ESMount(MOUNT_ID, PREFAB, ESMountFlags.LOGIC));
        synchronized (PENDING) {
            PENDING.computeIfAbsent(entity.getUUID(), key -> new ArrayList<>(1)).add(move);
        }
        return true;
    }

    /** Hands over whatever was queued for this body before its lent mover existed. */
    static void drainInto(Entity host, MovementComponent mover) {
        List<LayeredMove> waiting;
        synchronized (PENDING) {
            waiting = PENDING.remove(host.getUUID());
        }
        if (waiting == null) {
            return;
        }
        for (int i = 0; i < waiting.size(); i++) {
            mover.queueLayeredMove(waiting.get(i));
        }
    }

    /**
     * Moves waiting for a mover that is one tick away.
     *
     * <p>Bounded, dropping the oldest. An entry normally lives one tick; it outlives that only when its body is removed
     * before its tree is built, which nothing reports. The cap turns that leak into a dropped launch.
     *
     * <p>By {@code UUID}, not entity id, which is per level: a knock-up in the Nether must not collect one from the
     * Overworld.
     */
    private static final int MAX_PENDING = 256;

    private static final Map<UUID, List<LayeredMove>> PENDING = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, List<LayeredMove>> eldest) {
            return size() > MAX_PENDING;
        }
    };

    /** The next world's bodies may be the same players, whom this one's last launches are not for. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        synchronized (PENDING) {
            PENDING.clear();
        }
    }

    /** Whether this body is being driven by a mover we lent it rather than by one of its own. */
    public static boolean isLent(Entity entity) {
        return entity instanceof IESEntity es && es.esMount(MOUNT_ID) != null;
    }
}
