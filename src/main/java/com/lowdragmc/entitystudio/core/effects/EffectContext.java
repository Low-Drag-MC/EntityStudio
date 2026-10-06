package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.util.Destroyable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Where an effect came from</b> — Unreal's {@code FGameplayEffectContext}
 * ({@code GameplayEffectTypes.h:247–474}).
 *
 * <p>Not decoration. Half of what a game does with an effect needs to know who caused it: aggro,
 * "slain by", a thorns effect that hits back, a cue that plays at the point of impact, a damage
 * number that has to be shown in the attacker's colour. Unreal learned this the hard way — its
 * context grew from nothing to a dozen fields — and the reason it is a record here rather than
 * three arguments is that it gets passed through every layer unchanged.
 *
 * <p>⚠️ <b>{@code instigator} and {@code causer} are different on purpose.</b> The instigator is who
 * is responsible — the player who fired; the causer is what actually did it — the arrow. Aggro
 * belongs to the first, the impact effect to the second, and a game that conflates them credits
 * kills to arrows.
 *
 * <p>⚠️⚠️ <b>Nothing here holds a body.</b> A context is stored on an active effect and outlives the
 * frame it was made in by as long as the effect lasts; Unreal's holds its actors through weak pointers
 * for that reason. Bodies are ids, looked up when asked; the hit is a
 * {@link com.lowdragmc.entitystudio.runtime.combat.KeptHit}; the source object is held weakly.
 *
 * <p>⚠️ Immutable, so Unreal's {@code Duplicate} is the record itself: {@code ApplyGameplayEffectSpec}
 * copies the context per target so one target's hit does not accumulate onto the next, and here every
 * {@code with…} already answers a new one.
 *
 * @param instigatorId the network id of whoever is responsible, or {@code 0}
 * @param causerId     the network id of what physically did it, or {@code 0}
 * @param abilityId    the ability that applied it, or empty
 * @param abilityLevel that ability's level — Unreal's {@code AbilityLevel}
 * @param hit          where it landed, or null — Unreal's {@code HitResult}
 * @param origin       where it came from, or null — Unreal's {@code WorldOrigin}; a hit's trace start when
 *                     nothing set one first
 * @param actorIds     the bodies the aim named — Unreal's {@code Actors}, as ids
 * @param sourceObjectRef what it came from — a weapon, a spell's item — held weakly, or null. Unreal's
 *                        {@code SourceObject}; read it through {@link #sourceObject()}
 */
public record EffectContext(int instigatorId, int causerId, String abilityId, int abilityLevel,
                            @Nullable com.lowdragmc.entitystudio.runtime.combat.KeptHit hit,
                            @Nullable Vec3 origin, List<Integer> actorIds,
                            @Nullable WeakReference<Object> sourceObjectRef) {

    /** No context — a script that applied an effect to itself with nothing to say about why. */
    public static final EffectContext NONE = new EffectContext(0, 0, "", 1, null, null, List.of(), null);

    public EffectContext {
        abilityId = abilityId == null ? "" : abilityId;
        actorIds = actorIds == null ? List.of() : List.copyOf(actorIds);
    }

    /** Ids rather than entities, because a context is stored on an active effect and outlives a frame. */
    public static EffectContext from(@Nullable Entity instigator, @Nullable Entity causer) {
        return new EffectContext(instigator == null ? 0 : instigator.getId(),
                causer == null ? 0 : causer.getId(), "", 1, null, null, List.of(), null);
    }

    public EffectContext withAbility(String id) {
        return withAbility(id, abilityLevel);
    }

    /** Unreal's {@code SetAbility}: which ability, at which level. */
    public EffectContext withAbility(String id, int level) {
        return new EffectContext(instigatorId, causerId, id, level, hit, origin, actorIds, sourceObjectRef);
    }

    /**
     * An attack's hit, <b>replacing</b> any hit already there — Unreal's {@code AddHitResult(hit, bReset=true)}:
     * the origin is reset with it and becomes the hit's trace start.
     */
    public EffectContext withHit(@Nullable com.lowdragmc.entitystudio.runtime.combat.Hit newHit) {
        return newHit == null ? withKeptHit(null, true)
                : withKeptHit(com.lowdragmc.entitystudio.runtime.combat.KeptHit.of(newHit), true);
    }

    /** A trace's hit, the same way. */
    public EffectContext withHitResult(@Nullable com.lowdragmc.entitystudio.runtime.collision.HitResult result) {
        return result == null ? withKeptHit(null, true)
                : withKeptHit(com.lowdragmc.entitystudio.runtime.combat.KeptHit.of(result), true);
    }

    /**
     * Unreal's {@code AddHitResult(hit, bReset)} ({@code GameplayEffectTypes.cpp:244–258}): with
     * {@code reset} the old hit and origin go; without it a context that already has a hit keeps it —
     * where Unreal asserts — and the origin becomes the trace start only if there was none.
     */
    public EffectContext withKeptHit(@Nullable com.lowdragmc.entitystudio.runtime.combat.KeptHit newHit,
                                     boolean reset) {
        if (!reset && hit != null) {
            return this;
        }
        Vec3 from = reset ? null : origin;
        if (newHit != null && from == null) {
            from = newHit.traceStart();
        }
        return new EffectContext(instigatorId, causerId, abilityId, abilityLevel, newHit, from, actorIds,
                sourceObjectRef);
    }

    /** Unreal's {@code AddOrigin}. */
    public EffectContext withOrigin(@Nullable Vec3 newOrigin) {
        return new EffectContext(instigatorId, causerId, abilityId, abilityLevel, hit, newOrigin, actorIds,
                sourceObjectRef);
    }

    /** Unreal's {@code AddActors(actors, bReset)}: appended, or in place of the old ones with {@code reset}. */
    public EffectContext addActors(List<Entity> actors, boolean reset) {
        List<Integer> ids = new ArrayList<>(reset ? actors.size() : actorIds.size() + actors.size());
        if (!reset) {
            ids.addAll(actorIds);
        }
        for (Entity actor : actors) {
            if (actor != null) {
                ids.add(actor.getId());
            }
        }
        return new EffectContext(instigatorId, causerId, abilityId, abilityLevel, hit, origin, ids, sourceObjectRef);
    }

    /**
     * Unreal's {@code AddSourceObject} — held weakly, as Unreal's is. ⚠️ So hand it something somebody else keeps alive
     * — a body, an item, an object of a tree. A value made on the spot for the call is gone whenever the collector
     * runs, and an item stack is no better: a slot hands out a new one on many of its changes.
     */
    public EffectContext withSourceObject(@Nullable Object source) {
        return new EffectContext(instigatorId, causerId, abilityId, abilityLevel, hit, origin, actorIds,
                source == null ? null : new WeakReference<>(source));

    }

    /**
     * ⚠️ Looked up rather than held: an entity reference kept on an active effect for a minute is a
     * reference to something that may have died, unloaded or been replaced, and this layer is not
     * the right owner of that problem ({@code entitystudio-lifecycle-ownership} says why).
     */
    @Nullable
    public Entity instigator(@Nullable Level level) {
        return level == null || instigatorId == 0 ? null : level.getEntity(instigatorId);
    }

    @Nullable
    public Entity causer(@Nullable Level level) {
        return level == null || causerId == 0 ? null : level.getEntity(causerId);
    }

    /** Unreal's {@code GetActors}: the ones still in {@code level}. */
    public List<Entity> actors(@Nullable Level level) {
        if (level == null || actorIds.isEmpty()) {
            return List.of();
        }
        List<Entity> out = new ArrayList<>(actorIds.size());
        for (int id : actorIds) {
            Entity actor = level.getEntity(id);
            if (actor != null) {
                out.add(actor);
            }
        }
        return out;
    }

    /** Unreal's {@code GetSourceObject}, or null once it is gone ({@link #liveSource}). */
    @Nullable
    public Object sourceObject() {
        return liveSource(sourceObjectRef);
    }

    /**
     * What a source object held weakly reads as — nothing once it is gone; and a body is gone as it is removed, an
     * object or a component of a tree as it is destroyed ({@link Destroyable}), rather than when it is collected:
     * Unreal's weak pointer reads null for an actor and its components as soon as they are destroyed
     * ({@code DestroyActor} marks them garbage, {@code LevelActor.cpp:1055-1057}, which {@code FWeakObjectPtr::Get} does
     * not answer with, {@code WeakObjectPtr.h:215-218}). Anything else lasts until it is collected.
     */
    @Nullable
    public static Object liveSource(@Nullable WeakReference<Object> reference) {
        Object source = reference == null ? null : reference.get();
        boolean gone = source instanceof Entity entity ? entity.isRemoved()
                : source instanceof Destroyable destroyable && destroyable.isDestroyed();
        return gone ? null : source;
    }

    /** Unreal's {@code HasOrigin}. */
    public boolean hasOrigin() {
        return origin != null;
    }
}
