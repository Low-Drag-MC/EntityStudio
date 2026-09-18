package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Lends a mover to a body that has none</b>, so that a launch or a knockback is the same layered
 * move on a vanilla zombie as on one of our own characters.
 *
 * <h2>The problem this exists for</h2>
 *
 * <p>A {@link LayeredMove} lives in {@code MoveState}, which lives on a
 * {@link MovementComponent}, which lives on a prefab mounted on an entity. Our characters have one;
 * a pig does not, and vanilla's physics has no seam to hang "do not apply gravity for the next
 * fifteen ticks" on — {@code aiStep} subtracts it every tick, unconditionally. So a knock-up that
 * <i>hangs</i> is not expressible on a vanilla body at all, and the alternative to this was a second
 * movement implementation running beside the solver, which is exactly the thing
 * {@code WalkForwardComponent} records having deleted once.
 *
 * <h2>What it does</h2>
 *
 * <p>Mounts {@link #PREFAB} — a tree of one object carrying a {@link CharacterMovementComponent} and
 * a {@link TemporaryMoverComponent} — under a reserved id, with {@link ESMountFlags#LOGIC}:
 * <b>drives the body, is never drawn</b>. The host keeps its own model and its own everything else.
 * When the last layered move ends, the passenger takes itself off again and vanilla has the body
 * back. {@link TemporaryMoverComponent} is the half that decides when.
 *
 * <p>⚠️ <b>Never on a body that already has a driving mover.</b> {@link #ensure} hands the existing
 * one back: two movers on one body is two things writing one velocity, which does not throw, does
 * not log, and presents as an entity travelling at roughly twice the speed it animates at
 * ({@code DrivenEntities} says the same thing about the suppression predicate).
 *
 * <h2>⚠️ It is a real mover, with everything that implies</h2>
 *
 * <p>For as long as it is mounted, the body is ours: vanilla's {@code travel} is suppressed, so a
 * mob's own pathfinding moves nothing. That is what a knock-up <i>wants</i> — a launched zombie is
 * not supposed to be walking — and it is why handing the body back promptly is not a tidiness
 * concern but the feature working at all.
 *
 * <p>⚠️ A <b>player</b> is a different question and is deliberately not special-cased here. A player
 * predicts their own movement, so a mount that arrives mid-flight has to reach their client, build
 * there and start predicting, and the ticks in between are the client's own physics disagreeing with
 * the server's. Launching a player works best when the player already has a mover, which is the case
 * this project's own characters are in.
 */
public final class TemporaryMovers {

    /**
     * The mount id, reserved.
     *
     * <p>Fixed rather than generated, so that a second launch on a body that is still hanging from
     * the first re-uses the same mount instead of stacking movers — {@code ESMounts.with} treats one
     * id as one mount, so the second add is an update.
     */
    public static final String MOUNT_ID = "es_temporary_mover";

    /** The built-in tree — see {@link BuiltInPrefabs}, which is why this needs no file anywhere. */
    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "temporary_mover");

    private TemporaryMovers() {
    }

    /** Declares {@link #PREFAB}. Called by {@code BuiltInPrefabs.bootstrap} on both dists. */
    public static void register() {
        BuiltInPrefabs.register(PREFAB, TemporaryMovers::build);
    }

    /**
     * One object, two components, no geometry.
     *
     * <p>A {@code CharacterMovementComponent} rather than a bare {@link MovementComponent} because a
     * launched body has to <b>land</b>: falling, the ground check and the walking mode it returns to
     * are all on the character mover, and a plain one would leave the body drifting at the velocity
     * the arc ended on.
     */
    private static ESObject build() {
        ESObject root = new ESObject("TemporaryMover");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new TemporaryMoverComponent());
        return root;
    }

    /**
     * <b>Starts a layered move on any body</b>, lending it a mover first if it has none.
     *
     * <p>⚠️ <b>The move cannot be queued on the tick the mount is added.</b> Both sides build the
     * tree inside {@code ESEntityRuntime.sync}, so at the moment this returns there is no mover to
     * put anything into — and the caller is a graph node that fired once from a notify and will
     * never run again. So the move waits in {@link #PENDING} and
     * {@link TemporaryMoverComponent} takes it on its first tick, which is the same tick the tree
     * appears.
     *
     * @return whether the move will run — false only on a client, or on a body that cannot carry a
     *         mount at all
     */
    public static boolean start(Entity entity, LayeredMove move) {
        MovementComponent existing = DrivenEntities.drivingMover(entity);
        if (existing != null) {
            return existing.queueLayeredMove(move);
        }
        if (!(entity instanceof IESEntity es) || entity.level().isClientSide()) {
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
     * <p>⚠️ <b>Bounded, and it drops the oldest.</b> An entry lives for one tick in the ordinary
     * case; it outlives that only when the body it was for is removed before its tree is built, and
     * nothing tells us that happened. A cap turns "a slow leak on a server that despawns things
     * mid-launch" into "the oldest waiting launch is dropped", which is a launch that did not happen
     * rather than a map that grows for a week.
     *
     * <p>By {@code UUID} rather than by entity id, which is per level: two levels number their
     * entities independently and a knock-up in the Nether must not collect one from the Overworld.
     */
    private static final int MAX_PENDING = 256;

    private static final Map<UUID, List<LayeredMove>> PENDING =
            new LinkedHashMap<>(16, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, List<LayeredMove>> eldest) {
                    return size() > MAX_PENDING;
                }
            };

    /** Whether this body is being driven by a mover we lent it rather than by one of its own. */
    public static boolean isLent(Entity entity) {
        return entity instanceof IESEntity es && es.esMount(MOUNT_ID) != null;
    }
}
