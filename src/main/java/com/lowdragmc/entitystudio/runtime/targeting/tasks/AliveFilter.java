package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * <b>Drops the dead and the gone</b> — ours; Unreal leaves it to a Blueprint filter. A body that has left the
 * world, a living one dying, and a spectator are dropped: none of them can be hit.
 */
public class AliveFilter extends FilterTask {

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.ALIVE;
    }

    @Override
    protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        if (actor == null || actor.isRemoved() || !actor.isAlive() || actor.isSpectator()) {
            return true;
        }
        return actor instanceof LivingEntity living && living.isDeadOrDying();
    }
}
