package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTask;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * <b>Selects the source itself</b> — Unreal's {@code UTargetingSelectionTask_SourceActor}
 * ({@code TargetingSelectionTask_SourceActor.cpp:19–64}): the self-cast, the heal that lands on its caster.
 * Its hit is where the body stands, at distance and time zero — the only result with a time of zero.
 */
public class SourceActorSelection extends TargetingTask {

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.SOURCE_ACTOR;
    }

    @Override
    public void execute(TargetingRequest request) {
        Entity source = request.context().sourceActor();
        if (source == null) {
            return;
        }
        Vec3 at = source.position();
        request.add(new HitResult(
                source,
                null,
                null,
                null,
                CollisionChannels.BODY_ID,
                at,
                at,
                new Vector3f(),
                0f,
                0.0,
                at,
                at,
                false,
                false,
                null));
    }
}
