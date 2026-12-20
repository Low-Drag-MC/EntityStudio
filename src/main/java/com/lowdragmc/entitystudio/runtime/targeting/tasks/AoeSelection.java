package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.OptionalProfile;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapQuery;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTask;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Selects everything in an area — Unreal's {@code UTargetingSelectionTask_AOE}: a box, cylinder, sphere or capsule at
 * the source, or one of the source's own volumes where it stands.
 *
 * <p>Unreal's rules: the area sits at the source actor (else the context's location) plus an offset, in the
 * world or — with {@code useRelativeOffset} — in the source's own frame; it is turned as the source is,
 * then by the rotation offset; object types win over a profile, which wins over the channel; a body is found
 * once, first find winning; a cylinder is a box whose corners are cut by the body's distance from the axis;
 * every find is a hit made up where the body stands ({@link HitResult#found}).
 *
 * <p>Differences, each said: the default channel is ours ({@code es:attack} — whatever an attack can
 * hit; Unreal's {@code PhysicsBody} has no counterpart); an empty profile means "not a profile", where
 * Unreal's default {@code None} takes the profile branch, fails and falls back to WorldStatic; sizes are
 * plain numbers, not Unreal's level-scaled {@code FScalableFloat}; there is no {@code bTraceComplex}, having no
 * complex collision; and the offset's frame is ours — -Z forward, +X right, +Y up, as every ES rotation (doc 84). A new
 * one finds something:
 * a sphere of three blocks that leaves its source out, where Unreal's starts as a box of nothing.
 */
public class AoeSelection extends TargetingTask {

    /** Unreal's {@code ETargetingAOEShape}. */
    public enum Shape {
        BOX,
        CYLINDER,
        SPHERE,
        CAPSULE,
        SOURCE_COMPONENT
    }

    @Configurable(name = "es.targeting.aoe.shape", tips = "es.targeting.aoe.shape.tips")
    public Shape shapeType = Shape.SPHERE;

    @Configurable(name = "es.targeting.channel", tips = "es.targeting.channel.tips")
    public ChannelName collisionChannel = ChannelName.of(CollisionChannels.ATTACK_ID);

    @Configurable(name = "es.targeting.profile", tips = "es.targeting.profile.tips")
    @OptionalProfile
    public ProfileName collisionProfile = ProfileName.of("");

    @Configurable(name = "es.targeting.object_types", tips = "es.targeting.object_types.tips")
    public List<ChannelName> collisionObjectTypes = new ArrayList<>();

    @Configurable(name = "es.targeting.source_offset", tips = "es.targeting.aoe.source_offset.tips")
    public Vector3f defaultSourceOffset = new Vector3f();

    @Configurable(name = "es.targeting.aoe.rotation_offset", tips = "es.targeting.aoe.rotation_offset.tips")
    public Vector3f defaultSourceRotationOffset = new Vector3f();

    @Configurable(name = "es.targeting.aoe.relative_offset", tips = "es.targeting.aoe.relative_offset.tips")
    public boolean useRelativeOffset = false;

    @Configurable(name = "es.targeting.ignore_source", tips = "es.targeting.ignore_source.tips")
    public boolean ignoreSourceActor = true;

    @Configurable(name = "es.targeting.ignore_instigator", tips = "es.targeting.ignore_instigator.tips")
    public boolean ignoreInstigatorActor = false;

    @Configurable(name = "es.targeting.aoe.half_extent", tips = "es.targeting.aoe.half_extent.tips")
    public Vector3f halfExtent = new Vector3f();

    @Configurable(name = "es.targeting.aoe.radius", tips = "es.targeting.aoe.radius.tips")
    @ConfigNumber(
            range = {0, 256},
            wheel = 0.1)
    public float radius = 3f;

    @Configurable(name = "es.targeting.aoe.half_height", tips = "es.targeting.aoe.half_height.tips")
    @ConfigNumber(
            range = {0, 256},
            wheel = 0.1)
    public float halfHeight = 0f;

    @Configurable(name = "es.targeting.aoe.component", tips = "es.targeting.aoe.component.tips")
    public String componentTag = "";

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.AOE;
    }

    @Override
    public void execute(TargetingRequest request) {
        TargetingSourceContext context = request.context();
        Level level = context.level();
        if (level == null) {
            return;
        }
        Entity source = context.sourceActor();
        if (shapeType == Shape.SOURCE_COMPONENT) {
            selectWithVolume(request, source);
            return;
        }
        Vec3 at = sourceLocation(context);
        Quaternionf turn = sourceRotation(context).mul(degrees(defaultSourceRotationOffset));
        OverlapQuery query = Collision.overlap(level, shape(), turn, at);
        if (!collisionObjectTypes.isEmpty()) {
            List<String> types = new ArrayList<>(collisionObjectTypes.size());
            for (ChannelName type : collisionObjectTypes) {
                if (!type.id().isEmpty()) {
                    types.add(type.id());
                }
            }
            query.byObjectTypes(types.toArray(String[]::new));
        } else if (!collisionProfile.id().isEmpty()) {
            query.byProfile(collisionProfile.id());
        } else {
            query.byChannel(collisionChannel.id());
        }
        if (ignoreSourceActor && source != null) {
            query.ignore(source);
        }
        if (ignoreInstigatorActor && context.instigatorActor() != null) {
            query.ignore(context.instigatorActor());
        }
        if (!request.ignoredActors().isEmpty()) {
            query.ignore(request.ignoredActors().toArray(Entity[]::new));
        }
        found(request, query.tag(Targeting.TRACE_TAG).multi(), at);
    }

    /** Unreal's {@code SourceComponent} shape: the first volume on the source under {@link #componentTag}, as it stands. */
    private void selectWithVolume(TargetingRequest request, @Nullable Entity source) {
        ColliderComponent volume = null;
        if (source != null) {
            for (ColliderComponent each : Body.of(source).volumes()) {
                ESObject owner = each.owner();
                if (owner != null && owner.name().equals(componentTag)) {
                    volume = each;
                    break;
                }
            }
        }
        if (volume == null) {
            WarnOnce.warn(
                    "targeting-aoe-no-volume:" + componentTag,
                    "a targeting AOE asks for the source's "
                            + "volume on '{}', which the source does not carry — it finds nothing",
                    componentTag);
            return;
        }
        found(
                request,
                Collision.overlapVolume(volume).tag(Targeting.TRACE_TAG).multi(),
                volume.worldPositionAbsolute());
    }

    /** Unreal's {@code ProcessOverlapResults}: bodies only, once each, a cylinder's corners cut. */
    private void found(TargetingRequest request, List<OverlapResult> overlaps, Vec3 at) {
        for (OverlapResult overlap : overlaps) {
            Entity actor = overlap.entity();
            if (actor == null) {
                continue;
            }
            if (shapeType == Shape.CYLINDER) {
                double dx = actor.getX() - at.x;
                double dz = actor.getZ() - at.z;
                if (dx * dx + dz * dz > (double) halfExtent.x * halfExtent.x) {
                    continue;
                }
            }
            request.add(HitResult.found(actor, overlap.volume(), at, null, overlap.blocking()));
        }
    }

    private EsShape shape() {
        return switch (shapeType) {
            // A cylinder is the box around it, cut afterwards — Unreal's own trick
            case BOX, CYLINDER, SOURCE_COMPONENT -> EsShape.box(halfExtent.x, halfExtent.y, halfExtent.z);
            case SPHERE -> EsShape.sphere(radius);
            // Unreal's half height includes the caps; ours is the straight part's
            case CAPSULE -> EsShape.capsule(radius, Math.max(0f, halfHeight - radius));
        };
    }

    /** Unreal's {@code GetSourceLocation} + {@code GetSourceOffset}. */
    protected Vec3 sourceLocation(TargetingSourceContext context) {
        Vec3 at = context.location();
        Entity source = context.sourceActor();
        if (useRelativeOffset && source != null) {
            Vector3f local = sourceRotation(context).transform(new Vector3f(defaultSourceOffset));
            return at.add(local.x, local.y, local.z);
        }
        return at.add(defaultSourceOffset.x, defaultSourceOffset.y, defaultSourceOffset.z);
    }

    /**
     * Unreal's {@code GetSourceRotation}: the source actor's turn, or none. As every rotation ES hands out (doc 84):
     * its front is {@code -Z}, so an offset of {@code (0, 0, -2)} is two blocks ahead of it.
     */
    protected Quaternionf sourceRotation(TargetingSourceContext context) {
        Entity source = context.sourceActor();
        return source == null
                ? new Quaternionf()
                : Orientation.asRotation(IESEntity.of(source).esActorOrientation(new Quaternionf()), new Quaternionf());
    }

    static Quaternionf degrees(Vector3f euler) {
        return ESTransform.fromDegrees(euler);
    }
}
