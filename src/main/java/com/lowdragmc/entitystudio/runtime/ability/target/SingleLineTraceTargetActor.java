package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Aims at whatever the aim meets — Unreal's {@code AGameplayAbilityTargetActor_SingleLineTrace}
 * ({@code GameplayAbilityTargetActor_SingleLineTrace.cpp}): one trace from where the aim starts along the
 * player's aim; confirmed, it hands back what it hit — or the end of the line — as one hit.
 *
 * <p>Its reticle stands where the line ended, or on the body it hit when the reticle's {@code Snap To Targeted
 * Actor} is on, and hears whether it is on a body ({@code On Targeting An Actor}).
 *
 * <p>⚠️ "On a body" is ours: Unreal's asks whether the hit has an actor, and in Unreal a wall is an actor too; a
 * block is not an entity here, so only a body counts.
 */
public class SingleLineTraceTargetActor extends TraceTargetActor {

    public static final String TYPE = "single_line_trace_target_actor";

    /** Unreal's 100 cm debug sphere at the end of the line, in blocks. */
    private static final float DEBUG_END_RADIUS = 1f;

    @Override
    public String type() {
        return TYPE;
    }

    /** Unreal's {@code PerformTrace} ({@code GameplayAbilityTargetActor_SingleLineTrace.cpp:17–62}). */
    @Override
    protected HitResult performTrace(Entity source) {
        Level level = source.level();
        Vec3 traceStart = startLocation().location();
        Vec3 traceEnd = aimWithPlayerController(source, traceStart);
        HitResult hit = lineTraceWithFilter(level, traceStart, traceEnd, source);
        if (!hit.blocking()) {
            hit = at(hit, traceEnd); // "default to end of trace line if we don't hit anything"
        }
        if (reticleActor != null) {
            Entity body = hit.blocking() ? hit.entity() : null;
            reticleActor.setLocation(
                    body != null && reticleActor.snapToTargetedActor() ? body.position() : hit.location());
            reticleActor.setIsTargetAnActor(body != null);
        }
        if (debug) {
            DebugDraw.line(level, traceStart, traceEnd, DebugDraw.GREEN, false, 0f);
            DebugDraw.shape(
                    level, EsShape.sphere(DEBUG_END_RADIUS), Collision.NO_TURN, traceEnd, DebugDraw.GREEN, false, 0f);
        }
        return hit;
    }
}
