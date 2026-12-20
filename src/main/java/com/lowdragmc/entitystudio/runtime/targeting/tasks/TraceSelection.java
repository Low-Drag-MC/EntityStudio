package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.OptionalProfile;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.runtime.ability.TargetData;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.TraceQuery;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTask;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Selects what a trace from the source meets — Unreal's {@code UTargetingSelectionTask_Trace}: a line, sphere, capsule
 * or box sent from the source along its aim, every body on the way (or only the one that blocked), nearest first, once
 * each.
 *
 * <p>The direction is Unreal's order: {@code explicitTraceDirection} if set; else a living body's look —
 * Minecraft's head yaw and pitch, which is Unreal's control rotation; else the body's facing. The start is
 * the source plus {@code defaultSourceOffset} in the world, as Unreal's.
 *
 * <p>Override {@link #traceDirection}, {@link #traceLength} or {@link #additionalActorsToIgnore} in Java —
 * Unreal's {@code BlueprintNativeEvent} hooks.
 *
 * <p>The swept sizes are Unreal's defaults turned from centimetres into blocks. A new one meets a body: five blocks
 * long, on {@code es:vanilla_aim} (what bodies block, as Trace By Channel's default), leaving its source out — where
 * Unreal's starts 10 cm long on Visibility, which bodies here ignore. There is no {@code bComplexTrace}, having no
 * complex collision. And an async request here traces as the task says — Unreal's async path always traces multi,
 * whatever {@code bMultiTrace} is.
 */
public class TraceSelection extends TargetingTask {

    /** Unreal's {@code ETargetingTraceType}. */
    public enum Type {
        LINE,
        SPHERE,
        CAPSULE,
        BOX
    }

    @Configurable(name = "es.targeting.trace.type", tips = "es.targeting.trace.type.tips")
    public Type traceType = Type.LINE;

    @Configurable(name = "es.targeting.channel", tips = "es.targeting.trace.channel.tips")
    public ChannelName traceChannel = ChannelName.of(CollisionChannels.VANILLA_AIM_ID);

    @Configurable(name = "es.targeting.profile", tips = "es.targeting.profile.tips")
    @OptionalProfile
    public ProfileName collisionProfile = ProfileName.of("");

    @Configurable(name = "es.targeting.trace.radius", tips = "es.targeting.trace.radius.tips")
    @ConfigNumber(
            range = {0, 64},
            wheel = 0.05)
    public float sweptTraceRadius = 0.1f;

    @Configurable(name = "es.targeting.trace.half_height", tips = "es.targeting.trace.half_height.tips")
    @ConfigNumber(
            range = {0, 64},
            wheel = 0.05)
    public float sweptTraceCapsuleHalfHeight = 0.1f;

    @Configurable(name = "es.targeting.trace.box", tips = "es.targeting.trace.box.tips")
    public Vector3f sweptTraceBoxHalfExtent = new Vector3f(0.1f, 0.1f, 0.1f);

    @Configurable(name = "es.targeting.trace.rotation", tips = "es.targeting.trace.rotation.tips")
    public Vector3f sweptTraceRotation = new Vector3f();

    @Configurable(name = "es.targeting.trace.length", tips = "es.targeting.trace.length.tips")
    @ConfigNumber(
            range = {0, 512},
            wheel = 0.5)
    public float defaultTraceLength = 5f;

    @Configurable(name = "es.targeting.source_offset", tips = "es.targeting.trace.source_offset.tips")
    public Vector3f defaultSourceOffset = new Vector3f();

    @Configurable(name = "es.targeting.trace.direction", tips = "es.targeting.trace.direction.tips")
    public Vector3f explicitTraceDirection = new Vector3f();

    @Configurable(name = "es.targeting.trace.multi", tips = "es.targeting.trace.multi.tips")
    public boolean multiTrace = true;

    @Configurable(name = "es.targeting.ignore_source", tips = "es.targeting.ignore_source.tips")
    public boolean ignoreSourceActor = true;

    @Configurable(name = "es.targeting.ignore_instigator", tips = "es.targeting.ignore_instigator.tips")
    public boolean ignoreInstigatorActor = false;

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.TRACE;
    }

    @Override
    public void execute(TargetingRequest request) {
        TargetingSourceContext context = request.context();
        Level level = context.level();
        if (level == null) {
            return;
        }
        Vec3 direction = traceDirection(request);
        direction = direction.lengthSqr() > 1.0e-12 ? direction.normalize() : Vec3.ZERO;
        Vec3 start = context.location().add(defaultSourceOffset.x, defaultSourceOffset.y, defaultSourceOffset.z);
        Vec3 end = start.add(direction.scale(traceLength(request)));
        // Unreal turns a capsule and a box to the aim, then by the swept rotation; a line and a sphere not at all
        Quaternionf turn =
                TargetData.facing(direction, new Quaternionf()).mul(AoeSelection.degrees(sweptTraceRotation));
        TraceQuery query =
                switch (traceType) {
                    case LINE -> Collision.trace(level, start, end);
                    case SPHERE ->
                        Collision.sweep(level, EsShape.sphere(sweptTraceRadius), new Quaternionf(), start, end);
                    case CAPSULE ->
                        Collision.sweep(
                                level,
                                EsShape.capsule(
                                        Math.max(0f, sweptTraceRadius),
                                        Math.max(0f, sweptTraceCapsuleHalfHeight - Math.max(0f, sweptTraceRadius))),
                                turn,
                                start,
                                end);
                    case BOX ->
                        Collision.sweep(
                                level,
                                EsShape.box(
                                        sweptTraceBoxHalfExtent.x,
                                        sweptTraceBoxHalfExtent.y,
                                        sweptTraceBoxHalfExtent.z),
                                turn,
                                start,
                                end);
                };
        if (!collisionProfile.id().isEmpty()) {
            query.byProfile(collisionProfile.id());
        } else {
            query.byChannel(traceChannel.id());
        }
        Entity source = context.sourceActor();
        if (ignoreSourceActor && source != null) {
            query.ignore(source);
        }
        if (ignoreInstigatorActor && context.instigatorActor() != null) {
            query.ignore(context.instigatorActor());
        }
        List<Entity> more = additionalActorsToIgnore(request);
        if (!more.isEmpty()) {
            query.ignore(more.toArray(Entity[]::new));
        }
        query.tag(Targeting.TRACE_TAG);
        if (multiTrace) {
            for (HitResult hit : query.multi()) {
                request.add(hit);
            }
        } else {
            HitResult hit = query.single();
            if (hit != null) {
                request.add(hit);
            }
        }
    }

    /** Unreal's {@code GetTraceDirection}. */
    protected Vec3 traceDirection(TargetingRequest request) {
        if (explicitTraceDirection.lengthSquared() > 0f) {
            return new Vec3(explicitTraceDirection.x, explicitTraceDirection.y, explicitTraceDirection.z);
        }
        Entity source = request.context().sourceActor();
        if (source instanceof LivingEntity living) {
            return living.getLookAngle();
        }
        if (source != null) {
            Vector3f forward =
                    IESEntity.of(source).esOrientation(1f, new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
            return new Vec3(forward.x, forward.y, forward.z);
        }
        return Vec3.ZERO;
    }

    /** Unreal's {@code GetTraceLength}. */
    protected float traceLength(TargetingRequest request) {
        return defaultTraceLength;
    }

    /** Unreal's {@code GetAdditionalActorsToIgnore}. */
    protected List<Entity> additionalActorsToIgnore(TargetingRequest request) {
        return List.of();
    }
}
