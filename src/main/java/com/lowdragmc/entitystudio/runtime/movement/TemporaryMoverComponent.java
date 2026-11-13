package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import net.minecraft.world.entity.Entity;

/**
 * Takes its own mount away again once the body it was lent to ({@code TemporaryMovers}) has stopped being pushed.
 * Without it the body keeps a mover for life and vanilla stops moving it: its AI paths and the body does not follow.
 *
 * <p>The component decides, not the caller: the node that queued the launch finished the instant it queued it. So the
 * rule lives with what can see the group: no layered moves left, hand the body back.
 *
 * <p>"Empty" is also true before the first move arrives, so it waits up to {@link #GRACE_TICKS} for one, and leaves
 * anyway if none comes.
 *
 * <p>It also cleans up on load: the mount is saved with the entity, so a server stopped mid-launch brings it back with
 * an empty group, treated as a finished launch.
 */
public class TemporaryMoverComponent extends ESComponent {

    public static final String TYPE = "temporary_mover";

    /**
     * How many ticks to wait for the first layered move before giving up on this mount: long enough for a caller that
     * queues on a later tick, short enough that nobody notices the body's AI stopped.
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
            // the client builds the same tree (the mount replicates), but handing the body back is the server's call:
            // a client unmounting on its own would be undone by the next sync and disagree meanwhile about who drives
            return;
        }
        MovementComponent mover = owner().getComponent(MovementComponent.class);
        if (mover == null) {
            release(host);
            return;
        }
        // before the emptiness check: the move this mount was added for waits here, since there was no mover to put
        // it in when it was asked for
        TemporaryMovers.drainInto(host, mover);
        if (!mover.state().layered.isEmpty()) {
            sawAMove = true;
            return;
        }
        if (!sawAMove && waited++ < GRACE_TICKS) {
            return; // the move it was mounted for has not been queued yet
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
