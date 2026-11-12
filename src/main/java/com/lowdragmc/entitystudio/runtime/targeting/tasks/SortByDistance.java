package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Narrowphase;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Nearest first</b> — Unreal's {@code UTargetingFilterTask_SortByDistance}
 * ({@code TargetingFilterTask_SortByDistance.cpp:9–31}): the raw score is the <b>squared</b> distance from the
 * source (the source actor, else the context's location — no offset) to where the body stands.
 *
 * <p>With {@code useDistanceToNearestBlockingCollider}, the distance is to the nearest point of the body's
 * volumes that block {@code collisionChannel} — Unreal's {@code ActorGetDistanceToCollision}: zero inside one,
 * and where none blocks, the body's position after all. The default channel is ours:
 * {@code es:vanilla_aim}, which every part blocks, so "nearest collider" means nearest part.
 */
public class SortByDistance extends SortTask {

    @Configurable(
            name = "es.targeting.sort_distance.nearest_collider",
            tips = "es.targeting.sort_distance.nearest_collider.tips")
    public boolean useDistanceToNearestBlockingCollider = false;

    @Configurable(name = "es.targeting.channel", tips = "es.targeting.sort_distance.channel.tips")
    public ChannelName collisionChannel = ChannelName.of(CollisionChannels.VANILLA_AIM_ID);

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.SORT_BY_DISTANCE;
    }

    @Override
    protected float rawScore(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        if (actor == null) {
            return 0f;
        }
        Vec3 from = request.context().location();
        if (useDistanceToNearestBlockingCollider) {
            double nearest = nearestBlockingSqr(actor, from);
            if (nearest >= 0) {
                return (float) nearest;
            }
        }
        return (float) actor.position().distanceToSqr(from);
    }

    /** The squared distance to the nearest volume blocking the channel, or -1 when none does. */
    private double nearestBlockingSqr(Entity actor, Vec3 from) {
        double best = -1;
        EsShape shape = new EsShape();
        for (ColliderComponent volume : Body.of(actor).volumes()) {
            if (!volume.isInWorld() || volume.responseTo(collisionChannel.id()) != ChannelResponse.BLOCK) {
                continue;
            }
            Vec3 centre = volume.worldPositionAbsolute();
            double d = Narrowphase.pointDistanceSqr(
                    volume.worldShape(shape),
                    volume.worldRotation(),
                    centre.x,
                    centre.y,
                    centre.z,
                    from.x,
                    from.y,
                    from.z);
            if (best < 0 || d < best) {
                best = d;
                if (best == 0) {
                    break; // inside: Unreal stops there too
                }
            }
        }
        return best;
    }
}
