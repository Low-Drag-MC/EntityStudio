package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * <b>Who an ability is aimed at, as a list</b> — Unreal's {@code FGameplayAbilityTargetDataHandle}
 * ({@code GameplayAbilityTargetTypes.h:202–296}) and the part of {@code UAbilitySystemBlueprintLibrary}
 * that makes and reads one (doc 41 §10.1).
 *
 * <p><b>A list because a hit is one entry.</b> A sweep that met three bodies is three
 * {@link TargetData.SingleTargetHit}s, each with its own part and point; an effect applied to the handle
 * gives each body a context holding its own hit ({@link AbilitySystemComponent#applyEffectToTargets}),
 * so a calculation reads "the head" for the one struck in the head.
 *
 * <p>⚠️ Immutable. Unreal's handle shares its entries between copies and {@code Append} adds to the one
 * it is called on; its Blueprint {@code AppendTargetDataHandle} takes the handle by value and so answers a
 * new one — which is what {@link #append} does.
 *
 * <p>⚠️ An index out of range reads as nothing — Unreal's {@code IsValidIndex} guard on every getter.
 */
public final class TargetDataHandle {

    public static final TargetDataHandle EMPTY = new TargetDataHandle(List.of());

    private final List<TargetData> entries;

    private TargetDataHandle(List<TargetData> entries) {
        this.entries = entries;
    }

    public static TargetDataHandle of(TargetData... entries) {
        return of(List.of(entries));
    }

    public static TargetDataHandle of(List<? extends TargetData> entries) {
        if (entries == null || entries.isEmpty()) {
            return EMPTY;
        }
        List<TargetData> kept = new ArrayList<>(entries.size());
        for (TargetData entry : entries) {
            if (entry != null) {
                kept.add(entry);
            }
        }
        return kept.isEmpty() ? EMPTY : new TargetDataHandle(Collections.unmodifiableList(kept));
    }

    // ---- making one: UAbilitySystemBlueprintLibrary ----

    /** Unreal's {@code AbilityTargetDataFromHitResult}: one entry holding the hit. */
    public static TargetDataHandle fromHitResult(HitResult hit) {
        return hit == null ? EMPTY : of(new TargetData.SingleTargetHit(hit));
    }

    /**
     * One entry per hit — what Unreal's target actors do with a multi-trace
     * ({@code FGameplayAbilityTargetingLocationInfo::MakeTargetDataHandleFromHitResults}).
     */
    public static TargetDataHandle fromHitResults(List<HitResult> hits) {
        List<TargetData> entries = new ArrayList<>(hits == null ? 0 : hits.size());
        if (hits != null) {
            for (HitResult hit : hits) {
                if (hit != null) {
                    entries.add(new TargetData.SingleTargetHit(hit));
                }
            }
        }
        return of(entries);
    }

    /** An attack's hit, keeping which swing it was. */
    public static TargetDataHandle fromHit(Hit hit) {
        return hit == null ? EMPTY : of(new TargetData.SingleTargetHit(hit));
    }

    public static TargetDataHandle fromHits(List<Hit> hits) {
        List<TargetData> entries = new ArrayList<>(hits == null ? 0 : hits.size());
        if (hits != null) {
            for (Hit hit : hits) {
                if (hit != null) {
                    entries.add(new TargetData.SingleTargetHit(hit));
                }
            }
        }
        return of(entries);
    }

    /** Unreal's {@code AbilityTargetDataFromActor}: one entry naming one body, with no source. */
    public static TargetDataHandle fromActor(Entity actor) {
        return of(new TargetData.ActorArray(null, actor == null ? List.of() : List.of(actor)));
    }

    /**
     * Unreal's {@code AbilityTargetDataFromActorArray}: every body in one entry, or with
     * {@code onePerEntry} one entry each — and then a body that is gone is left out rather than made an
     * entry of nobody.
     */
    public static TargetDataHandle fromActors(List<Entity> actors, boolean onePerEntry) {
        return fromActors(null, actors, onePerEntry);
    }

    /**
     * The same with where they were picked from — Unreal's
     * {@code FGameplayAbilityTargetingLocationInfo::MakeTargetDataHandleFromActors}.
     */
    public static TargetDataHandle fromActors(@Nullable TargetingLocation source, List<Entity> actors,
                                              boolean onePerEntry) {
        if (!onePerEntry) {
            return of(new TargetData.ActorArray(source, actors));
        }
        List<TargetData> entries = new ArrayList<>(actors == null ? 0 : actors.size());
        if (actors != null) {
            for (Entity actor : actors) {
                if (actor != null && !actor.isRemoved()) {
                    entries.add(new TargetData.ActorArray(source, List.of(actor)));
                }
            }
        }
        return of(entries);
    }

    /** Unreal's {@code AbilityTargetDataFromLocations}. */
    public static TargetDataHandle fromLocations(TargetingLocation source, TargetingLocation target) {
        return of(new TargetData.LocationInfo(source, target));
    }

    /** Unreal's {@code AppendTargetDataHandle}: this handle's entries, then {@code other}'s. */
    public TargetDataHandle append(@Nullable TargetDataHandle other) {
        if (other == null || other.entries.isEmpty()) {
            return this;
        }
        if (entries.isEmpty()) {
            return other;
        }
        List<TargetData> joined = new ArrayList<>(entries.size() + other.entries.size());
        joined.addAll(entries);
        joined.addAll(other.entries);
        return new TargetDataHandle(Collections.unmodifiableList(joined));
    }

    public TargetDataHandle with(TargetData entry) {
        return entry == null ? this : append(of(entry));
    }

    /**
     * <b>Keeps the bodies {@code filter} passes</b> — Unreal's {@code FilterTargetData}
     * ({@code AbilitySystemBlueprintLibrary.cpp}).
     *
     * <p>Unreal's rules, all three of which surprise: an entry that names <b>no bodies</b> is dropped
     * whatever the filter — a {@link TargetData.LocationInfo} never survives filtering; an entry that
     * loses every body is dropped; and one that loses only some keeps its shape with fewer bodies, which
     * only an {@link TargetData.ActorArray} can. A null filter keeps every body — Unreal's empty handle.
     */
    public TargetDataHandle filter(@Nullable TargetDataFilter filter) {
        List<TargetData> kept = new ArrayList<>(entries.size());
        for (TargetData entry : entries) {
            List<Entity> actors = entry.actors();
            if (actors.isEmpty()) {
                continue;
            }
            List<Entity> passed = new ArrayList<>(actors.size());
            for (Entity actor : actors) {
                if (filter == null || filter.passes(actor)) {
                    passed.add(actor);
                }
            }
            if (passed.isEmpty()) {
                continue;
            }
            TargetData out = entry;
            if (passed.size() < actors.size()) {
                // Unreal check()s here; only a list can lose some of its bodies, and only a list has more than one
                out = entry.withActors(passed);
                if (out == null) {
                    continue;
                }
            }
            kept.add(out);
        }
        return of(kept);
    }

    // ---- reading one ----

    /** Unreal's {@code GetDataCountFromTargetData}. */
    public int size() {
        return entries.size();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Unreal's {@code IsValid(Index)}. */
    public boolean isValid(int index) {
        return index >= 0 && index < entries.size();
    }

    @Nullable
    public TargetData get(int index) {
        return isValid(index) ? entries.get(index) : null;
    }

    public List<TargetData> entries() {
        return entries;
    }

    /** Unreal's {@code GetActorsFromTargetData}. */
    public List<Entity> actors(int index) {
        TargetData entry = get(index);
        return entry == null ? List.of() : entry.actors();
    }

    /**
     * Unreal's {@code GetAllActorsFromTargetData}: every entry's bodies in order, <b>repeats kept</b> as
     * Unreal keeps them — a body hit in two places is in the list twice.
     */
    public List<Entity> allActors() {
        List<Entity> all = new ArrayList<>(entries.size());
        for (TargetData entry : entries) {
            all.addAll(entry.actors());
        }
        return all;
    }

    /** Unreal's {@code DoesTargetDataContainActor}. */
    public boolean containsActor(int index, @Nullable Entity actor) {
        return actor != null && actors(index).contains(actor);
    }

    /** Unreal's {@code TargetDataHasActor}. */
    public boolean hasActor(int index) {
        return !actors(index).isEmpty();
    }

    /** Unreal's {@code TargetDataHasHitResult}. */
    public boolean hasHitResult(int index) {
        TargetData entry = get(index);
        return entry != null && entry.hasHitResult();
    }

    /** Unreal's {@code GetHitResultFromTargetData}, or null where Unreal answers an empty one. */
    @Nullable
    public HitResult hitResult(int index) {
        TargetData entry = get(index);
        return entry == null ? null : entry.hitResult();
    }

    /** The attack's hit an entry came from, when it came from one. */
    @Nullable
    public Hit hit(int index) {
        TargetData entry = get(index);
        return entry == null ? null : entry.hit();
    }

    /** Unreal's {@code TargetDataHasOrigin}: a hit counts as one. */
    public boolean hasOrigin(int index) {
        TargetData entry = get(index);
        return entry != null && (entry.hasHitResult() || entry.hasOrigin());
    }

    /** Unreal's {@code GetTargetDataOrigin}, its location. */
    public Vec3 origin(int index) {
        TargetData entry = get(index);
        return entry == null || !entry.hasOrigin() ? Vec3.ZERO : entry.origin();
    }

    /** Unreal's {@code GetTargetDataOrigin}, its rotation. */
    public Quaternionf originRotation(int index) {
        TargetData entry = get(index);
        return entry == null || !entry.hasOrigin() ? new Quaternionf() : entry.originRotation();
    }

    /** Unreal's {@code TargetDataHasEndPoint}: a hit counts as one. */
    public boolean hasEndPoint(int index) {
        TargetData entry = get(index);
        return entry != null && (entry.hasHitResult() || entry.hasEndPoint());
    }

    /** Unreal's {@code GetTargetDataEndPoint}: the hit's location first. */
    public Vec3 endPoint(int index) {
        TargetData entry = get(index);
        if (entry == null) {
            return Vec3.ZERO;
        }
        HitResult hit = entry.hitResult();
        if (hit != null) {
            return hit.location();
        }
        return entry.hasEndPoint() ? entry.endPoint() : Vec3.ZERO;
    }

    /** Unreal's {@code GetTargetDataEndPointTransform}, its rotation. */
    public Quaternionf endPointRotation(int index) {
        TargetData entry = get(index);
        return entry == null ? new Quaternionf() : entry.endPointRotation();
    }

    @Override
    public String toString() {
        return "TargetDataHandle" + entries;
    }
}
