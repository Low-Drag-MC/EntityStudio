package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.prefab.ExposeOnSpawn;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Everyone within a radius — Unreal's {@code AGameplayAbilityTargetActor_Radius}: confirmed, it hands back every body
 * within {@link #radius} of where the aim starts, as one {@code ActorArray}.
 *
 * <p>Two of Unreal's defaults, kept: it runs on the server ({@code ShouldProduceTargetDataOnServer} — the client only
 * confirms), and the caster is counted if it stands inside; a filter with {@code No Self} leaves it out. It has no
 * reticle.
 */
public class RadiusTargetActor extends GameplayAbilityTargetActor {

    public static final String TYPE = "radius_target_actor";

    private static final float DEBUG_SECONDS = 2f;

    /** Unreal's {@code Radius}, in blocks. */
    @Configurable(name = "es.target_actor.radius", tips = "es.target_actor.radius.tips")
    @ExposeOnSpawn
    protected float radius;

    public RadiusTargetActor() {
        shouldProduceTargetDataOnServer = true;
    }

    @Override
    public String type() {
        return TYPE;
    }

    public void setRadius(float radius) {
        this.radius = radius;
    }

    public float radius() {
        return radius;
    }

    @Override
    public void startTargeting(AbilityActivation ability) {
        super.startTargeting(ability);
        sourceActor = ability.system().hostEntity();
    }

    /** Unreal's {@code ConfirmTargetingAndContinue}: the bodies around where the aim starts, now. */
    @Override
    public void confirmTargetingAndContinue() {
        if (sourceActor != null) {
            Vec3 origin = startLocation().location();
            broadcastTargetDataReady(makeTargetData(performOverlap(origin)));
        }
    }

    /** Unreal's {@code MakeTargetData}: one {@code ActorArray}, its source the start location, not the literal origin. */
    protected TargetDataHandle makeTargetData(List<Entity> actors) {
        return owningAbility == null
                ? TargetDataHandle.EMPTY
                : TargetDataHandle.fromActors(startLocation(), actors, false);
    }

    /**
     * Unreal's {@code PerformOverlap}: a sphere asked for bodies ({@code ECC_Pawn}), each once, the filter's
     * leftovers kept in the order they were found.
     */
    protected List<Entity> performOverlap(Vec3 origin) {
        Level level = sourceActor == null ? level() : sourceActor.level();
        List<Entity> hitActors = new ArrayList<>();
        if (level == null || radius <= 0f) {
            return hitActors;
        }
        List<OverlapResult> overlaps = Collision.overlap(level, EsShape.sphere(radius), Collision.NO_TURN, origin)
                .byObjectTypes(CollisionChannels.BODY_ID)
                .multi();
        for (OverlapResult overlap : overlaps) {
            // a vanilla part's owner: the dragon itself is not pickable, its parts are
            Entity body = Body.ownerOf(overlap.entity());
            if (body instanceof LivingEntity && !hitActors.contains(body) && passesFilter(body)) {
                hitActors.add(body);
            }
        }
        if (debug) {
            // Unreal's: red when it found nobody, for two seconds
            DebugDraw.shape(
                    level,
                    EsShape.sphere(radius),
                    Collision.NO_TURN,
                    origin,
                    hitActors.isEmpty() ? DebugDraw.RED : DebugDraw.GREEN,
                    false,
                    DEBUG_SECONDS);
        }
        return hitActors;
    }
}
