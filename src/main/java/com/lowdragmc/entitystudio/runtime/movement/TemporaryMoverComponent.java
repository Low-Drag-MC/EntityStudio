package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import net.minecraft.world.entity.Entity;

/**
 * <b>Takes its own mount away again</b> once the body it was lent to has stopped being pushed.
 *
 * <p>{@code TemporaryMovers} mounts a mover-only prefab onto a body that has none, so a launch or a
 * knockback can be a layered move on anything rather than only on our own characters. This is the
 * other half of that: without it the zombie keeps an EntityStudio mover for the rest of its life,
 * which means <b>vanilla stops moving it</b> — its own AI would path and the body would not follow,
 * because {@code DrivenEntities} answers "something else is in charge" for ever.
 *
 * <p>⚠️ <b>The component decides, not the caller.</b> The node that queued the launch finished
 * executing the instant it queued it; nothing there is still running when the arc ends. So the rule
 * lives with the thing that can see the group: no layered moves left, hand the body back.
 *
 * <p>⚠️ <b>A grace tick, because "empty" is also true before the first tick.</b> A mount arrives and
 * is ticked in the same {@code ESEntityRuntime.sync}, but the move is queued by the caller after
 * the mount is added — so on the tick it appears the group is legitimately empty and unmounting
 * then would remove the mover before it had ever run. {@link #GRACE_TICKS} is how long it waits for
 * the first move to show up; if none ever does, it leaves anyway rather than lingering.
 *
 * <p>⚠️ <b>It also cleans up on load.</b> The mount attachment is serialised with the entity, so a
 * server that stopped mid-launch brings the mount back with an empty group — which this treats
 * exactly as it treats a finished launch, because that is what it is.
 */
public class TemporaryMoverComponent extends ESComponent {

    public static final String TYPE = "temporary_mover";

    /**
     * How many ticks to wait for the first layered move before giving up on this mount.
     *
     * <p>Twenty — a second. Long enough that a caller which mounts and then queues on a later tick
     * still works, short enough that a body left with a mover nobody used is handed back before
     * anybody notices its AI has stopped.
     */
    public static final int GRACE_TICKS = 20;

    private int waited;
    private boolean sawAMove;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void updateTick(float deltaSeconds) {
        Entity host = hostEntity();
        if (host == null || host.level().isClientSide()) {
            // The client builds the same tree because the mount replicates, but the decision to hand
            // the body back is the server's — a client that unmounted on its own would be undone by
            // the next attachment sync and would meanwhile disagree about who is driving.
            return;
        }
        MovementComponent mover = owner().getComponent(MovementComponent.class);
        if (mover == null) {
            release(host);
            return;
        }
        // ⚠️ Before the emptiness check, not after: the move this mount was added FOR is waiting
        // here, because on the tick it was asked for there was no mover to put it in.
        TemporaryMovers.drainInto(host, mover);
        if (!mover.state().layered.isEmpty()) {
            sawAMove = true;
            return;
        }
        if (!sawAMove && waited++ < GRACE_TICKS) {
            return;   // the move it was mounted for has not been queued yet
        }
        release(host);
    }

    /** Removes the mount this component arrived on, which destroys this tree. */
    private void release(Entity host) {
        if (host instanceof IESEntity es) {
            es.removeESMount(TemporaryMovers.MOUNT_ID);
        }
    }
}
