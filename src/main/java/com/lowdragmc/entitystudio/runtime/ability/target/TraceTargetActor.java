package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.TraceQuery;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ExposeOnSpawn;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A target actor that aims with a trace — Unreal's abstract {@code AGameplayAbilityTargetActor_Trace}: every frame it
 * traces where the player is aiming, moves itself (and its reticle) there, and when confirmed hands back the hit.
 *
 * <p>Aiming is two traces, Unreal's: the camera's ray, clipped to a sphere of {@link #maxRange} around where the aim
 * starts, finds what the player is looking at; the aim is then redrawn from the start towards that point. So the range
 * is measured from the caster, not from the camera, and a third-person camera still puts the target under the
 * crosshair.
 *
 * <p>Not Unreal's: the camera's ray is followed from beside the caster on. Unreal follows it from the camera, so
 * somebody standing between a shoulder camera and the caster takes the aim, and it lands behind the caster's back.
 */
public abstract class TraceTargetActor extends GameplayAbilityTargetActor {

    /** Unreal's 999999 cm, in blocks. */
    public static final float DEFAULT_MAX_RANGE = 9999.99f;
    /** Unreal's 16 cm debug sphere where the aim ends, in blocks. */
    private static final float DEBUG_END_RADIUS = 0.16f;

    /** How far the aim reaches from where it starts — Unreal's {@code MaxRange}. */
    @Configurable(name = "es.target_actor.max_range", tips = "es.target_actor.max_range.tips")
    @ExposeOnSpawn
    protected float maxRange = DEFAULT_MAX_RANGE;
    /**
     * What the traces are asked as — Unreal's {@code TraceProfile}. Unreal's default is no profile at all, which makes
     * its trace channel undefined ({@code GetCollisionProfileChannelAndResponseParams} leaves it unset); ours is
     * {@link CollisionProfiles#BLOCK_ALL}: stopped by everything.
     */
    @Configurable(name = "es.target_actor.trace_profile", tips = "es.target_actor.trace_profile.tips")
    @ExposeOnSpawn
    protected ProfileName traceProfile = ProfileName.of(CollisionProfiles.BLOCK_ALL);
    /** Whether what the camera found may tilt the aim — Unreal's {@code bTraceAffectsAimPitch}. */
    @Configurable(
            name = "es.target_actor.trace_affects_aim_pitch",
            tips = "es.target_actor.trace_affects_aim_pitch.tips")
    @ExposeOnSpawn
    protected boolean traceAffectsAimPitch = true;

    @Nullable
    protected WorldReticleComponent reticleActor;

    public void setMaxRange(float maxRange) {
        this.maxRange = Math.max(0f, maxRange);
    }

    public void setTraceProfile(String profile) {
        this.traceProfile =
                ProfileName.of(profile == null || profile.isEmpty() ? CollisionProfiles.BLOCK_ALL : profile);
    }

    /** The profile the traces are asked as — none given is {@link CollisionProfiles#BLOCK_ALL}. */
    protected String traceProfile() {
        return traceProfile.id().isEmpty() ? CollisionProfiles.BLOCK_ALL : traceProfile.id();
    }

    public void setTraceAffectsAimPitch(boolean affects) {
        this.traceAffectsAimPitch = affects;
    }

    @Nullable
    public WorldReticleComponent reticle() {
        return reticleActor;
    }

    /** Unreal's {@code PerformTrace}: where the aim lands this frame. */
    protected abstract HitResult performTrace(Entity source);

    /**
     * Unreal's {@code LineTraceWithFilter}: the first hit that is not a body the filter drops — and a dropped body that
     * blocks still ends the trace, as Unreal's does. Nothing met reads as a miss at the end.
     */
    protected HitResult lineTraceWithFilter(Level level, Vec3 start, Vec3 end, @Nullable Entity ignored) {
        return lineTraceWithFilter(level, start, end, ignored, null);
    }

    /** The same, meeting only the entities {@code met} says: any other is gone through as if it were not there. */
    protected HitResult lineTraceWithFilter(
            Level level, Vec3 start, Vec3 end, @Nullable Entity ignored, @Nullable Predicate<Entity> met) {
        return firstPassing(Collision.trace(level, start, end), ignored, met, start, end);
    }

    /** Unreal's {@code SweepWithFilter}: the same with a shape, whose hits include what it starts inside. */
    protected HitResult sweepWithFilter(Level level, Vec3 start, Vec3 end, EsShape shape, @Nullable Entity ignored) {
        return sweepWithFilter(level, start, end, shape, ignored, null);
    }

    /** The same, meeting only the entities {@code met} says: any other is gone through as if it were not there. */
    protected HitResult sweepWithFilter(
            Level level,
            Vec3 start,
            Vec3 end,
            EsShape shape,
            @Nullable Entity ignored,
            @Nullable Predicate<Entity> met) {
        TraceQuery sweep =
                Collision.sweep(level, shape, Collision.NO_TURN, start, end).findInitialOverlaps(true);
        return firstPassing(sweep, ignored, met, start, end);
    }

    private HitResult firstPassing(
            TraceQuery query, @Nullable Entity ignored, @Nullable Predicate<Entity> met, Vec3 start, Vec3 end) {
        query.byProfile(traceProfile());
        if (ignored != null) {
            query.ignore(ignored);
        }
        if (met != null) {
            query.filter(met);
        }
        return firstPassing(query.multi(), start, end);
    }

    private HitResult firstPassing(List<HitResult> hits, Vec3 start, Vec3 end) {
        for (HitResult hit : hits) {
            if (hit.entity() == null || passesFilter(hit.entity())) {
                return blocking(hit); // "treat it as a blocking hit"
            }
        }
        return miss(start, end);
    }

    /** A hit as Unreal's {@code bBlockingHit = true} copy of it. */
    protected static HitResult blocking(HitResult hit) {
        if (hit.blocking()) {
            return hit;
        }
        return new HitResult(
                hit.entity(),
                hit.volume(),
                hit.blockPos(),
                hit.face(),
                hit.objectType(),
                hit.location(),
                hit.impactPoint(),
                hit.normal(),
                hit.impactNormal(),
                hit.time(),
                hit.distance(),
                hit.traceStart(),
                hit.traceEnd(),
                true,
                hit.startPenetrating(),
                hit.myVolume());
    }

    /** Nothing met: Unreal's default {@code FHitResult} with its trace set — its location is the end. */
    protected static HitResult miss(Vec3 start, Vec3 end) {
        return new HitResult(
                null,
                null,
                null,
                null,
                "",
                end,
                end,
                new Vector3f(),
                1f,
                start.distanceTo(end),
                start,
                end,
                false,
                false,
                null);
    }

    /** The same hit found somewhere else — Unreal writes {@code Location} on the struct it holds. */
    protected static HitResult at(HitResult hit, Vec3 location) {
        return new HitResult(
                hit.entity(),
                hit.volume(),
                hit.blockPos(),
                hit.face(),
                hit.objectType(),
                location,
                hit.impactPoint(),
                hit.normal(),
                hit.impactNormal(),
                hit.time(),
                hit.distance(),
                hit.traceStart(),
                hit.traceEnd(),
                hit.blocking(),
                hit.startPenetrating(),
                hit.myVolume());
    }

    /** The same hit traced from somewhere else — Unreal resets the trace start so target data has the right origin. */
    protected static HitResult from(HitResult hit, Vec3 traceStart) {
        return new HitResult(
                hit.entity(),
                hit.volume(),
                hit.blockPos(),
                hit.face(),
                hit.objectType(),
                hit.location(),
                hit.impactPoint(),
                hit.normal(),
                hit.impactNormal(),
                hit.time(),
                hit.distance(),
                traceStart,
                hit.traceEnd(),
                hit.blocking(),
                hit.startPenetrating(),
                hit.myVolume());
    }

    /**
     * Where the aim goes — Unreal's {@code AimWithPlayerController}: along the view the player sees the crosshair in
     * ({@link PlayerViewPoints}) — a shoulder camera's, in third person — to what lies under it past the caster and
     * whoever stands beside them, then from {@code traceStart} to that.
     *
     * <p>With no player steering the body, Unreal {@code check}s and crashes (doc 41 §17.10.4 #4); ours aims along the
     * body's own look instead, which is what "the controller's view" is for a body nobody controls.
     *
     * @return the end of the aim, {@link #maxRange} from {@code traceStart}
     */
    protected Vec3 aimWithPlayerController(Entity source, Vec3 traceStart) {
        PlayerViewPoints.ViewPoint view = PlayerViewPoints.of(primaryPC != null ? primaryPC : source);
        Vec3 viewDir = view.direction();
        Vec3 viewStart = view.origin();
        Vec3 viewEnd = viewStart.add(viewDir.scale(maxRange));
        Vec3 clipped = clipCameraRayToAbilityRange(viewStart, viewDir, traceStart, maxRange);
        if (clipped != null) {
            viewEnd = clipped;
        }
        double beside = source.getEyePosition().subtract(viewStart).dot(viewDir);
        Vec3 from = viewStart.add(viewDir.scale(Mth.clamp(beside, 0, viewStart.distanceTo(viewEnd))));
        HitResult hit = firstPassing(
                Collision.trace(source.level(), from, viewEnd).ignoreWhatItStartsIn(), source, null, from, viewEnd);
        boolean useTraceResult = hit.blocking() && traceStart.distanceToSqr(hit.location()) <= maxRange * maxRange;
        Vec3 adjustedEnd = useTraceResult ? hit.location() : viewEnd;
        Vec3 adjustedAimDir = adjustedEnd.subtract(traceStart);
        adjustedAimDir = adjustedAimDir.lengthSqr() < 1e-12 ? viewDir : adjustedAimDir.normalize();
        if (!traceAffectsAimPitch && useTraceResult) {
            Vec3 originalAimDir = viewEnd.subtract(traceStart);
            if (originalAimDir.lengthSqr() > 1e-12) {
                originalAimDir = originalAimDir.normalize();
                double horizontal =
                        Math.sqrt(adjustedAimDir.x * adjustedAimDir.x + adjustedAimDir.z * adjustedAimDir.z);
                double pitch = Math.asin(Mth.clamp(originalAimDir.y, -1, 1));
                double scale = horizontal < 1e-9 ? 0 : Math.cos(pitch) / horizontal;
                adjustedAimDir = new Vec3(adjustedAimDir.x * scale, Math.sin(pitch), adjustedAimDir.z * scale);
                if (horizontal < 1e-9) {
                    adjustedAimDir = originalAimDir;
                }
            }
        }
        return traceStart.add(adjustedAimDir.scale(maxRange));
    }

    /**
     * Unreal's {@code ClipCameraRayToAbilityRange}: where the camera's ray leaves a sphere of {@code range}
     * around {@code center}, or null when it misses it (it points away with the center behind it).
     */
    @Nullable
    public static Vec3 clipCameraRayToAbilityRange(Vec3 camera, Vec3 direction, Vec3 center, double range) {
        Vec3 cameraToCenter = center.subtract(camera);
        double dotToCenter = cameraToCenter.dot(direction);
        if (dotToCenter < 0) {
            return null;
        }
        double distanceSquared = cameraToCenter.lengthSqr() - dotToCenter * dotToCenter;
        double radiusSquared = range * range;
        if (distanceSquared > radiusSquared) {
            return null;
        }
        double distanceAlongRay = dotToCenter + Math.sqrt(radiusSquared - distanceSquared);
        return camera.add(direction.scale(distanceAlongRay));
    }

    /**
     * Unreal's {@code StartTargeting}: the caster is the aim's source, and the reticle is put up — on the aiming
     * player's client, where it is seen (a server has nothing to draw it for), and put into play before it is
     * told its parameters, as Unreal's {@code SpawnActor} runs {@code BeginPlay} before {@code InitializeReticle}.
     */
    @Override
    public void startTargeting(AbilityActivation ability) {
        super.startTargeting(ability);
        sourceActor = ability.system().hostEntity();
        ResourceLocation reticle = reticleClass();
        Level level = level();
        if (reticle != null && level != null && level.isClientSide()) {
            PrefabInstance spawned = LocalPrefabs.spawn(level, reticle, position(), new Quaternionf(), null);
            reticleActor = spawned == null ? null : spawned.root().getComponent(WorldReticleComponent.class);
            if (spawned != null && reticleActor == null) {
                WarnOnce.warn(
                        "reticle-class-not-a-reticle:" + reticle,
                        "Reticle class '{}' has no World Reticle at its root, so it is not a reticle",
                        reticle);
                LocalPrefabs.destroy(spawned);
            }
            if (reticleActor != null) {
                reticleActor.initializeReticle(this, primaryPC, reticleAoeScale);
            }
        }
    }

    /**
     * Unreal's {@code Tick}: on every copy but a watcher's, trace and stand where the aim landed. The reticle
     * turns itself, every frame it is drawn.
     */
    @Override
    public void tick(float deltaSeconds) {
        Entity source = sourceActor;
        if (source != null && !isSimulated(source)) {
            HitResult hit = performTrace(source);
            Vec3 at = hit.entity() != null || hit.blockPos() != null ? hit.impactPoint() : hit.traceEnd();
            setPosition(at);
            if (debug) {
                DebugDraw.line(source.level(), source.getBoundingBox().getCenter(), at, DebugDraw.GREEN, false, 0f);
                DebugDraw.shape(
                        source.level(),
                        EsShape.sphere(DEBUG_END_RADIUS),
                        Collision.NO_TURN,
                        at,
                        DebugDraw.GREEN,
                        false,
                        0f);
            }
        }
    }

    /** A watcher's copy — Unreal's {@code ROLE_SimulatedProxy}, which does not aim. */
    private static boolean isSimulated(Entity source) {
        return source.level().isClientSide() && !ESEntityRuntime.isLocallyControlled(source);
    }

    /** Unreal's {@code ConfirmTargetingAndContinue}: the hit where the aim is now. */
    @Override
    public void confirmTargetingAndContinue() {
        if (sourceActor != null) {
            debug = false;
            broadcastTargetDataReady(makeTargetData(performTrace(sourceActor)));
        }
    }

    /** Unreal's {@code MakeTargetData}: one {@code SingleTargetHit}. */
    protected TargetDataHandle makeTargetData(HitResult hit) {
        return TargetDataHandle.fromHitResult(hit);
    }

    /** Unreal's {@code EndPlay}: the reticle goes with it. */
    @Override
    protected void onEndPlay() {
        if (reticleActor != null) {
            reticleActor.destroy();
            reticleActor = null;
        }
    }
}
