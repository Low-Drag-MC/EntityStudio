package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Closest to where the source is looking first</b> — ours, for a lock-on: the raw score is the angle, in
 * degrees, between the source's look (a living body's head, else its facing) and the line from its eyes to
 * the middle of the body. Stacked after {@link SortByDistance} it ranks by both, as Unreal's sorts add up.
 */
public class SortByAngle extends SortTask {

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.SORT_BY_ANGLE;
    }

    @Override
    protected float rawScore(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        Entity source = request.context().sourceActor();
        if (actor == null || source == null) {
            return 0f;
        }
        Vec3 look = source instanceof LivingEntity living ? living.getLookAngle() : source.getForward();
        Vec3 toward = actor.getBoundingBox().getCenter().subtract(source.getEyePosition());
        if (toward.lengthSqr() < 1.0e-12 || look.lengthSqr() < 1.0e-12) {
            return 0f;
        }
        double cos = look.normalize().dot(toward.normalize());
        return (float) Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
    }
}
