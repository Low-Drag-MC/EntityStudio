package com.lowdragmc.entitystudio.core.ability;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>Who an ability is aimed at</b> — Unreal's {@code FGameplayAbilityTargetData} (doc 33 §28).
 *
 * <p>The thing that turns "sweep a box and get some entities" into something the ability system can
 * work with: one value naming the bodies, where the aim started and where it lands, which can be
 * handed to an effect, passed between nodes, and — the point of it existing at all — <b>checked</b>.
 * A client that reports what it hit is reporting target data; a server that decides whether to
 * believe it is validating target data. A bare {@code List<Entity>} can do neither.
 *
 * <p><b>One record where Unreal has three subclasses.</b> {@code FGameplayAbilityTargetData_ActorArray},
 * {@code _SingleTargetHit} and {@code _LocationInfo} exist there because C++ needs a type per shape
 * and each has to serialise itself; all three answer the same five questions, which are the fields
 * here. ⚠️ Stated rather than left to look like an omission: nothing is lost, because nothing in
 * Unreal reads a target datum as its concrete type — {@code GetActors} / {@code GetOrigin} /
 * {@code GetEndPoint} / {@code GetHitResult} is the whole interface, and the last of those is
 * {@code hit} below.
 *
 * @param actors   the bodies aimed at, never null and possibly empty
 * @param origin   where the aim came from, or null when it was not aimed from anywhere
 * @param endPoint where it lands, or null
 * @param hit      the hit this came from, when it came from one — {@code HasHitResult}
 */
public record TargetData(List<Entity> actors,
                         @Nullable Vec3 origin,
                         @Nullable Vec3 endPoint,
                         @Nullable com.lowdragmc.entitystudio.runtime.combat.Hit hit) {

    public static final TargetData EMPTY = new TargetData(List.of(), null, null, null);

    public TargetData {
        actors = actors == null ? List.of() : List.copyOf(actors);
    }

    /** Just the bodies — what a sweep or an overlap answers with. */
    public static TargetData of(List<Entity> actors) {
        return new TargetData(actors, null, null, null);
    }

    /** One body, which is the ordinary single-target case. */
    public static TargetData of(@Nullable Entity actor) {
        return actor == null ? EMPTY : new TargetData(List.of(actor), null, null, null);
    }

    /**
     * The bodies, and where the aim came from and went — what a sweep knows and a bare list forgets.
     * ⚠️ An effect that cares which way it was hit from (a knockback, a directional block) needs
     * these, and reconstructing them afterwards from the attacker's position is a different number
     * by the time it is asked.
     */
    public static TargetData of(List<Entity> actors, @Nullable Vec3 origin, @Nullable Vec3 endPoint) {
        return new TargetData(actors, origin, endPoint, null);
    }

    /** The data a single hit is — Unreal's {@code _SingleTargetHit}. */
    public static TargetData of(com.lowdragmc.entitystudio.runtime.combat.Hit hit) {
        if (hit == null) {
            return EMPTY;
        }
        return new TargetData(hit.target() == null ? List.of() : List.of(hit.target()),
                hit.attacker() == null ? null : hit.attacker().position(), hit.point(), hit);
    }

    public boolean isEmpty() {
        return actors.isEmpty();
    }

    public boolean hasOrigin() {
        return origin != null;
    }

    public boolean hasEndPoint() {
        return endPoint != null;
    }

    public boolean hasHit() {
        return hit != null;
    }

    /**
     * The same targets with anything that fails {@code allowed} taken out — what validating a
     * client's report looks like.
     *
     * <p>⚠️ Here rather than at each caller because the filtered result has to keep the origin and
     * the end point: a server that rebuilt the datum from the surviving actors alone would drop the
     * aim, and the effect that reads it would then read nothing rather than read something wrong —
     * which is harder to notice.
     */
    public TargetData filter(java.util.function.Predicate<Entity> allowed) {
        if (actors.isEmpty()) {
            return this;
        }
        List<Entity> kept = new java.util.ArrayList<>(actors.size());
        for (Entity actor : actors) {
            if (allowed.test(actor)) {
                kept.add(actor);
            }
        }
        return kept.size() == actors.size() ? this : new TargetData(kept, origin, endPoint, hit);
    }
}
