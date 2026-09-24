package com.lowdragmc.entitystudio.core.ability;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>Who an ability is aimed at</b> — Unreal's {@code FGameplayAbilityTargetData} (doc 33 §28).
 *
 * <p>Unreal has three subclasses — {@code _ActorArray}, {@code _SingleTargetHit},
 * {@code _LocationInfo} — because C++ needs a type per shape and each has to serialise itself. All
 * three answer the same questions, which are the components here, and nothing in Unreal reads a
 * target datum as its concrete type: {@code GetActors} / {@code GetOrigin} / {@code GetEndPoint} /
 * {@code GetHitResult} is the whole interface.
 *
 * <p>⚠️ {@code origin}, {@code endPoint} and {@code hit} are written by an attack's events (doc 41
 * §7.5) and by nothing else yet — they are what an effect that cares which direction it was hit from
 * reads, and reconstructing them afterwards from the attacker's position is a different number by the
 * time it is asked. The targeting tasks that fill them otherwise are doc 33 §28.2.
 *
 * <p>⚠️⚠️ This record is <b>not</b> on the wire yet, so a client cannot report what it hit and a
 * server has nothing to validate. That is the half that makes target data more than a list, and it
 * needs ability prediction first (doc 33 §26.3).
 *
 * @param actors   the bodies aimed at, never null and possibly empty
 * @param origin   where the aim came from, or null
 * @param endPoint where it lands, or null
 * @param hit      the hit this came from, or null — Unreal's {@code HasHitResult}
 */
public record TargetData(List<Entity> actors,
                         @Nullable Vec3 origin,
                         @Nullable Vec3 endPoint,
                         // ⚠️ Fully qualified because `core` imports nothing from `runtime`.
                         @Nullable com.lowdragmc.entitystudio.runtime.combat.Hit hit) {

    public TargetData {
        actors = actors == null ? List.of() : List.copyOf(actors);
    }

    /** Just the bodies — what a sweep or an overlap answers with. */
    public static TargetData of(List<Entity> actors) {
        return new TargetData(actors, null, null, null);
    }

    public boolean isEmpty() {
        return actors.isEmpty();
    }
}
