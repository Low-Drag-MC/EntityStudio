package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One piece of who an ability is aimed at</b> — Unreal's {@code FGameplayAbilityTargetData}
 * ({@code GameplayAbilityTargetTypes.h:80–170}); a {@link TargetDataHandle} is a list of them (doc 41 §10.1).
 *
 * <p>Unreal's three shapes, with Unreal's answers to the same five questions — which bodies, which hit,
 * from where, to where, and whether the bodies can be swapped:
 *
 * <ul>
 *   <li>{@link SingleTargetHit} — one hit: a sweep that met three bodies is three of these, each with its
 *       own part and point.</li>
 *   <li>{@link ActorArray} — bodies picked from somewhere: an area around the caster.</li>
 *   <li>{@link LocationInfo} — two points and no bodies: a ground target.</li>
 * </ul>
 *
 * <p>⚠️ <b>Bodies are held, not looked up</b>, and {@link #actors()} leaves out the ones that have left
 * the world since — Unreal's weak pointers resolving to null, without the nulls. A target datum lives
 * from the query that made it to the apply that spends it; an effect that keeps the hit keeps a
 * {@link com.lowdragmc.entitystudio.runtime.combat.KeptHit} instead, which holds nothing.
 *
 * <p>⚠️⚠️ Not on the wire yet, so a client cannot report what it aimed at and a server has nothing to
 * validate — that is doc 41 §10.5, which needs ability prediction first (C6).
 */
public sealed interface TargetData permits TargetData.SingleTargetHit, TargetData.ActorArray, TargetData.LocationInfo {

    /** The bodies this names that are still in the world — Unreal's {@code GetActors}. Never null. */
    List<Entity> actors();

    /**
     * A copy naming other bodies — Unreal's {@code SetActors} — or null for a shape whose bodies are not
     * a list, which is every shape but {@link ActorArray} ({@code GameplayAbilityTargetTypes.h:583}).
     */
    @Nullable
    TargetData withActors(List<Entity> actors);

    /** The hit, for a {@link SingleTargetHit} — Unreal's {@code GetHitResult}. */
    @Nullable
    default HitResult hitResult() {
        return null;
    }

    /** The attack's own hit, when an attack of ours made this — what says which swing it was. */
    @Nullable
    default Hit hit() {
        return null;
    }

    default boolean hasHitResult() {
        return hitResult() != null;
    }

    /** Unreal's {@code HasOrigin}. */
    boolean hasOrigin();

    /** Where the aim came from — Unreal's {@code GetOrigin().GetLocation()}; the level's zero without one. */
    Vec3 origin();

    /** Which way the aim pointed from there — Unreal's {@code GetOrigin().GetRotation()}. A fresh quaternion. */
    Quaternionf originRotation();

    /** Unreal's {@code HasEndPoint}. */
    boolean hasEndPoint();

    /** Where it lands — Unreal's {@code GetEndPoint}; the level's zero without one. */
    Vec3 endPoint();

    /** Unreal's {@code GetEndPointTransform().GetRotation()}: unturned but for {@link LocationInfo}. */
    default Quaternionf endPointRotation() {
        return new Quaternionf();
    }

    /**
     * <b>Writes this onto an effect's context</b> — Unreal's {@code AddTargetDataToContext}
     * ({@code GameplayAbilityTargetTypes.cpp:68–88}): the bodies if asked for, the hit <b>only if the
     * context has none yet</b>, and the origin, which replaces one already there.
     */
    default EffectContext addTo(EffectContext context, boolean includeActors) {
        EffectContext out = context;
        if (includeActors) {
            List<Entity> actors = actors();
            if (!actors.isEmpty()) {
                out = out.addActors(actors, false);
            }
        }
        HitResult result = hitResult();
        if (result != null && out.hit() == null) {
            Hit hit = hit();
            out = hit != null ? out.withHit(hit) : out.withHitResult(result);
        }
        if (hasOrigin()) {
            out = out.withOrigin(origin());
        }
        return out;
    }

    // ---- the three shapes ----

    /**
     * <b>One hit</b> — Unreal's {@code FGameplayAbilityTargetData_SingleTargetHit}
     * ({@code GameplayAbilityTargetTypes.h:560–640}).
     *
     * <p>Its origin is where the trace started, turned toward where it was going, and its end point is
     * where the travelling shape was when it met — {@code Location}, not {@code ImpactPoint}, as Unreal's.
     *
     * @param result what was met
     * @param hit    the attack's hit it came from, or null for a trace's
     */
    record SingleTargetHit(HitResult result, @Nullable Hit hit) implements TargetData {

        public SingleTargetHit {
            if (result == null) {
                throw new IllegalArgumentException("a single-target hit needs its hit");
            }
        }

        public SingleTargetHit(HitResult result) {
            this(result, null);
        }

        public SingleTargetHit(Hit hit) {
            this(hit.result(), hit);
        }

        @Override
        public List<Entity> actors() {
            Entity entity = result.entity();
            return entity == null || entity.isRemoved() ? List.of() : List.of(entity);
        }

        @Override
        public @Nullable TargetData withActors(List<Entity> actors) {
            return null;
        }

        @Override
        public HitResult hitResult() {
            return result;
        }

        @Override
        public boolean hasOrigin() {
            return true;
        }

        @Override
        public Vec3 origin() {
            return result.traceStart();
        }

        @Override
        public Quaternionf originRotation() {
            return facing(result.traceEnd().subtract(result.traceStart()), new Quaternionf());
        }

        @Override
        public boolean hasEndPoint() {
            return true;
        }

        @Override
        public Vec3 endPoint() {
            return result.location();
        }
    }

    /**
     * <b>Bodies picked from somewhere</b> — Unreal's {@code FGameplayAbilityTargetData_ActorArray}
     * ({@code GameplayAbilityTargetTypes.h:457–545}): the origin faces the first body still there, and the
     * end point is where that body stands.
     *
     * <p>⚠️ <b>Without a source it has no origin</b>, where Unreal's always has one: its
     * {@code AbilityTargetDataFromActor} leaves the source at the identity transform, so the origin it
     * reports — and writes onto every effect's context — is the level's zero. Stricter than Unreal on
     * purpose: a knockback that reads the origin would push away from the world's centre.
     *
     * @param source where they were picked from, or null
     * @param bodies the bodies
     */
    record ActorArray(@Nullable TargetingLocation source, List<Entity> bodies) implements TargetData {

        public ActorArray {
            bodies = bodies == null ? List.of() : List.copyOf(withoutNulls(bodies));
        }

        @Override
        public List<Entity> actors() {
            for (Entity body : bodies) {
                if (body.isRemoved()) {
                    List<Entity> live = new ArrayList<>(bodies.size());
                    for (Entity each : bodies) {
                        if (!each.isRemoved()) {
                            live.add(each);
                        }
                    }
                    return live;
                }
            }
            return bodies;
        }

        @Override
        public TargetData withActors(List<Entity> actors) {
            return new ActorArray(source, actors);
        }

        @Override
        public boolean hasOrigin() {
            return source != null;
        }

        @Override
        public Vec3 origin() {
            return source == null ? Vec3.ZERO : source.location();
        }

        @Override
        public Quaternionf originRotation() {
            if (source == null) {
                return new Quaternionf();
            }
            Vec3 from = source.location();
            for (Entity body : bodies) {
                if (!body.isRemoved()) {
                    Vec3 toward = body.position().subtract(from);
                    // Unreal's IsNormalized check: a body standing on the origin has no direction
                    if (toward.lengthSqr() > 1.0e-8) {
                        return facing(toward, new Quaternionf());
                    }
                    break;
                }
            }
            return source.rotation();
        }

        @Override
        public boolean hasEndPoint() {
            for (Entity body : bodies) {
                if (!body.isRemoved()) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public Vec3 endPoint() {
            for (Entity body : bodies) {
                if (!body.isRemoved()) {
                    return body.position();
                }
            }
            return Vec3.ZERO;
        }
    }

    /**
     * <b>Two points and no bodies</b> — Unreal's {@code FGameplayAbilityTargetData_LocationInfo}
     * ({@code GameplayAbilityTargetTypes.h:390–445}): a ground target, a line drawn from the hand.
     */
    record LocationInfo(TargetingLocation source, TargetingLocation target) implements TargetData {

        public LocationInfo {
            source = source == null ? TargetingLocation.literal(Vec3.ZERO) : source;
            target = target == null ? TargetingLocation.literal(Vec3.ZERO) : target;
        }

        @Override
        public List<Entity> actors() {
            return List.of();
        }

        @Override
        public @Nullable TargetData withActors(List<Entity> actors) {
            return null;
        }

        @Override
        public boolean hasOrigin() {
            return true;
        }

        @Override
        public Vec3 origin() {
            return source.location();
        }

        @Override
        public Quaternionf originRotation() {
            return source.rotation();
        }

        @Override
        public boolean hasEndPoint() {
            return true;
        }

        @Override
        public Vec3 endPoint() {
            return target.location();
        }

        @Override
        public Quaternionf endPointRotation() {
            return target.rotation();
        }
    }

    /**
     * The turn that points along {@code direction} — Unreal's {@code FVector::Rotation()}: yaw and pitch,
     * no roll; a zero direction is no turn.
     */
    static Quaternionf facing(Vec3 direction, Quaternionf dest) {
        double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        if (horizontal < 1.0e-9 && Math.abs(direction.y) < 1.0e-9) {
            return dest.identity();
        }
        float yaw = horizontal < 1.0e-9 ? 0f : Orientation.yawOf((float) direction.x, (float) direction.z);
        // Minecraft's pitch looks down when positive
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
        return Orientation.toQuaternion(yaw, pitch, 0f, dest);
    }

    private static List<Entity> withoutNulls(List<Entity> bodies) {
        // ⚠️ Not contains(null): an immutable list throws on being asked
        List<Entity> out = new ArrayList<>(bodies.size());
        for (Entity body : bodies) {
            if (body != null) {
                out.add(body);
            }
        }
        return out;
    }
}
