package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Closest to where the source is looking first — ours, for a lock-on: the raw score is the angle, in degrees, between
 * the source's view and the line from where it looks from to the middle of the body. A player's view is their camera,
 * a shoulder camera included ({@link PlayerViewPoints}), so the body nearest the crosshair ranks first; anything else
 * looks from its eyes along its look. Stacked after {@link SortByDistance} it ranks by both, as Unreal's sorts add up.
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
        PlayerViewPoints.ViewPoint view = PlayerViewPoints.of(source);
        Vec3 look = view.direction();
        Vec3 toward = actor.getBoundingBox().getCenter().subtract(view.origin());
        if (toward.lengthSqr() < 1.0e-12 || look.lengthSqr() < 1.0e-12) {
            return 0f;
        }
        double cos = look.normalize().dot(toward.normalize());
        return (float) Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
    }
}
