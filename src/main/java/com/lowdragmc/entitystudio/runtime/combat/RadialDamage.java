package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>A blast, as one victim met it</b> — Unreal's {@code FRadialDamageEvent} ({@code DamageEvents.h}):
 * where it went off, how it falls off, and every part of this victim it reached.
 *
 * @param origin        the epicentre
 * @param params        how much, and how it falls off with distance
 * @param componentHits the parts of this victim the blast reached, <b>nearest first</b> — Unreal's order
 *                      is whatever the overlap returned and its {@code GetBestHitInfo} takes the first,
 *                      so putting the nearest there makes "the first" the one the damage was measured by
 */
public record RadialDamage(Vec3 origin, Params params, List<HitResult> componentHits) {

    public RadialDamage {
        componentHits = List.copyOf(componentHits);
    }

    /**
     * Unreal's {@code FRadialDamageParams}.
     *
     * @param baseDamage    at the epicentre and anywhere inside {@code innerRadius}
     * @param minimumDamage at {@code outerRadius}, and nothing beyond
     * @param falloff       the exponent between the two radii; 0 is no falloff at all
     */
    public record Params(float baseDamage, float minimumDamage, float innerRadius, float outerRadius,
                         float falloff) {

        /** Unreal's {@code GetDamageScale} ({@code DamageEvents.cpp:49–72}), word for word. */
        public float damageScale(double distanceFromEpicentre) {
            float inner = Math.max(0f, innerRadius);
            float outer = Math.max(outerRadius, inner);
            double distance = Math.max(0.0, distanceFromEpicentre);
            if (distance >= outer) {
                return 0f;
            }
            if (falloff == 0f || distance <= inner) {
                return 1f;
            }
            return (float) Math.pow(1.0 - (distance - inner) / (outer - inner), falloff);
        }

        /**
         * What a victim whose nearest part is {@code distance} away takes — Unreal's
         * {@code InternalTakeRadialDamage}: {@code Lerp(MinimumDamage, BaseDamage, max(0, scale))}
         * ({@code Actor.cpp:3483–3509}).
         */
        public float damageAt(double distance) {
            float scale = Math.max(0f, damageScale(distance));
            return minimumDamage + (baseDamage - minimumDamage) * scale;
        }
    }

    /** The nearest part the blast reached — what the damage was measured by. */
    @Nullable
    public HitResult closest() {
        return componentHits.isEmpty() ? null : componentHits.get(0);
    }

    /** How far the nearest part was from the epicentre. */
    public double distance() {
        HitResult closest = closest();
        return closest == null ? Double.MAX_VALUE : closest.impactPoint().distanceTo(origin);
    }
}
