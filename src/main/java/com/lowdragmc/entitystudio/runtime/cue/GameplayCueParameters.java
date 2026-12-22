package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.GameplayEventWire;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * What a cue is told. A struct a script makes and breaks, for the cue functions that take parameters (Execute
 * GameplayCueWithParams On Owner and the like).
 *
 * @param normalizedMagnitude the effect's level placed in the cue's Min Level to Max Level range — {@code 0..1}, how
 *                            big to play it
 * @param rawMagnitude        what the effect did to the cue's magnitude attribute, or {@code 0}
 * @param effectContext       where it came from — who, what, where it landed; a notify plays at the hit when it was a
 *                            blocking one
 * @param location            where to play it, when somebody said — zero for "at the target"
 * @param normal              which way the surface there faces
 * @param gameplayEffectLevel the effect's level
 * @param abilityLevel        the level of the ability that played it
 * @param targetAttachComponent the object of the body's tree it plays on instead of the body — a montage's cue plays
 *                            on the object the montage animates; none for the body. An object outside the body's own
 *                            tree is ignored, and the cue plays on the body
 * @param matchedTagName      the tag the notify that plays it answers — the cue's own, or the nearest parent with one;
 *                            filled in as it is played
 * @param originalTag         the cue's own tag; filled in as it is played
 * @param aggregatedSourceTags what the effect says about where it came from: the applier's tags as it was made, the
 *                            effect's asset tags, the ones this application was given, and what its formula marked
 *                            this execution with — a critical hit's effect.critical among them. Empty for a cue played
 *                            on its own, unless the script gives some
 * @param aggregatedTargetTags the tags the body it landed on held as it landed, before the effect's own went on — at
 *                            each tick, for a periodic effect's. Empty for a cue played on its own, unless the script
 *                            gives some
 * @implNote Unreal's {@code FGameplayCueParameters}, the part of it a notify here reads; a montage's cue goes on the
 *           animated object as Unreal's goes on its mesh.
 *           {@code targetAttachComponent} crosses the wire as {@code NetObjects} names it — any mount's, on an entity;
 *           on none, an object of the body's own tree — and is played on only when it is of the body's own tree
 *           ({@code CueSpawnContext.anchor}).
 *           The two tag sets are Unreal's, filled as {@code InitGameplayCueParameters_GESpec} fills them, from the spec
 *           of the copy that plays the cue. A client's copy of a lasting effect is sent neither the applier's tags nor
 *           the target's (Unreal's {@code CapturedSourceTags} and {@code CapturedTargetTags} are not replicated), so
 *           what it plays going on, while on and coming off carries the effect's asset tags and this application's
 *           alone. The minimal list (Mixed, Minimal) tells the others just as much, each entry the effect's own and
 *           told again when a stack brings the effect a new spec, so a notify's row plays alike on every client —
 *           Unreal's tells them only the context. An execution, and a lasting effect landing again, is multicast with
 *           what the authority's spec said, as Unreal's {@code FGameplayEffectSpecForRPC} carries it, by tag index as
 *           Unreal's container is sent. What the player predicted plays on their own screen from the prediction, as
 *           Unreal's does: a predicted hit ran no formula, so it carries nothing a formula marked; a predicted lasting
 *           effect goes on with the tags this client captured, more than its copy of the server's comes off with.
 */
@ScriptStruct
@ScriptClass(category = "es_gameplay_cue", threadSafe = true)
public record GameplayCueParameters(
        @ScriptProperty float normalizedMagnitude,
        @ScriptProperty float rawMagnitude,
        @ScriptProperty EffectContext effectContext,
        @ScriptProperty Vector3d location,
        @ScriptProperty Vector3d normal,
        @ScriptProperty int gameplayEffectLevel,
        @ScriptProperty int abilityLevel,
        @ScriptProperty @Nullable ESObject targetAttachComponent,
        @ScriptProperty GameplayTag matchedTagName,
        @ScriptProperty GameplayTag originalTag,
        @ScriptProperty GameplayTagContainer aggregatedSourceTags,
        @ScriptProperty GameplayTagContainer aggregatedTargetTags) {

    /** Nothing said — Unreal's default parameters. */
    public static final GameplayCueParameters NONE =
            new GameplayCueParameters(1f, 0f, EffectContext.NONE, null, null, 1, 1, null, null, null, null, null);

    public GameplayCueParameters {
        effectContext = effectContext == null ? EffectContext.NONE : effectContext;
        location = location == null ? new Vector3d() : new Vector3d(location);
        normal = normal == null ? new Vector3d() : new Vector3d(normal);
        matchedTagName = matchedTagName == null ? GameplayTag.NONE : matchedTagName;
        originalTag = originalTag == null ? GameplayTag.NONE : originalTag;
        aggregatedSourceTags = frozen(aggregatedSourceTags);
        aggregatedTargetTags = frozen(aggregatedTargetTags);
    }

    /**
     * For one cue of an effect, from what its spec says (Unreal's {@code InvokeGameplayCueEvent(Spec, Event)} and
     * {@code InitGameplayCueParameters_GESpec}), or what was sent of it ({@code FGameplayEffectSpecForRPC}): the raw
     * magnitude off what the effect did to the cue's attribute, the normalized one off its level, the two tag sets; and,
     * for a cue {@linkplain EffectCue#atHit played at the hit}, the hit's point and normal as its location.
     */
    public static GameplayCueParameters of(
            EffectCue cue,
            int level,
            @Nullable EffectContext context,
            Map<String, Float> modified,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags) {
        Float raw = cue.magnitudeAttribute().isEmpty()
                ? null
                : modified.get(cue.magnitudeAttribute().id());
        EffectContext from = context == null ? EffectContext.NONE : context;
        KeptHit hit = cue.atHit() ? from.hit() : null;
        return new GameplayCueParameters(
                cue.normalizeLevel(level),
                raw == null ? 0f : raw,
                from,
                hit == null ? null : vector(hit.impactPoint()),
                hit == null ? null : new Vector3d(hit.impactNormal()),
                level,
                from.abilityLevel(),
                null,
                null,
                null,
                sourceTags,
                targetTags);
    }

    /**
     * The source tags a lasting effect's cues are told wherever the effect itself is not sent: its asset tags and this
     * application's, no more than a copy sent the effect knows — so a notify's row plays alike on both.
     */
    public static GameplayTagContainer replicatedSourceTags(EffectSpec spec) {
        GameplayTagContainer sent = new GameplayTagContainer();
        sent.addAll(spec.def().assetTags());
        sent.addAll(spec.dynamicAssetTags());
        return sent.frozenCopy();
    }

    /** For a cue played on its own, from a context — Unreal's {@code FGameplayCueParameters(EffectContext)}. */
    public static GameplayCueParameters of(@Nullable EffectContext context) {
        EffectContext from = context == null ? EffectContext.NONE : context;
        return new GameplayCueParameters(
                1f, 0f, from, null, null, 1, from.abilityLevel(), null, null, null, null, null);
    }

    /**
     * For a cue played on its own where the context's hit landed — the hit's point and normal as its location, the
     * context as it is; {@link #of(EffectContext)} when it carries no hit. An attack's Cues row.
     */
    public static GameplayCueParameters atHit(@Nullable EffectContext context) {
        EffectContext from = context == null ? EffectContext.NONE : context;
        KeptHit hit = from.hit();
        if (hit == null) {
            return of(from);
        }
        return new GameplayCueParameters(
                1f,
                0f,
                from,
                vector(hit.impactPoint()),
                new Vector3d(hit.impactNormal()),
                1,
                from.abilityLevel(),
                null,
                null,
                null,
                null,
                null);
    }

    /** For a cue played where something was hit — see {@code GameplayCueLibrary.makeGameplayCueParametersFromHitResult}. */
    public static GameplayCueParameters of(@Nullable HitResult hitResult) {
        if (hitResult == null) {
            return NONE;
        }
        var at = hitResult.location();
        var normal = hitResult.impactNormal();
        return new GameplayCueParameters(
                1f,
                0f,
                EffectContext.NONE.withHitResult(hitResult),
                new Vector3d(at.x, at.y, at.z),
                new Vector3d(normal.x(), normal.y(), normal.z()),
                1,
                1,
                null,
                null,
                null,
                null,
                null);
    }

    /** The same, as handed to the notify that answers {@code matched} for the cue {@code original}. */
    public GameplayCueParameters tagged(GameplayTag matched, GameplayTag original) {
        return new GameplayCueParameters(
                normalizedMagnitude,
                rawMagnitude,
                effectContext,
                location,
                normal,
                gameplayEffectLevel,
                abilityLevel,
                targetAttachComponent,
                matched,
                original,
                aggregatedSourceTags,
                aggregatedTargetTags);
    }

    /** The same, with the ability level an ability's own cue gets — Unreal's {@code K2_ExecuteGameplayCueWithParams}. */
    public GameplayCueParameters withAbilityLevel(int level) {
        return new GameplayCueParameters(
                normalizedMagnitude,
                rawMagnitude,
                effectContext,
                location,
                normal,
                gameplayEffectLevel,
                level,
                targetAttachComponent,
                matchedTagName,
                originalTag,
                aggregatedSourceTags,
                aggregatedTargetTags);
    }

    /** The same, played on {@code object} rather than on the body — what a montage's cue is told. */
    public GameplayCueParameters withTargetAttachComponent(@Nullable ESObject object) {
        return new GameplayCueParameters(
                normalizedMagnitude,
                rawMagnitude,
                effectContext,
                location,
                normal,
                gameplayEffectLevel,
                abilityLevel,
                object,
                matchedTagName,
                originalTag,
                aggregatedSourceTags,
                aggregatedTargetTags);
    }

    /** Whether somebody gave it a place to play at. */
    public boolean hasLocation() {
        return location.lengthSquared() != 0.0;
    }

    /**
     * Whether the two tag sets meet the requirements, each its own: the source requirements by
     * {@link #aggregatedSourceTags}, the target's by {@link #aggregatedTargetTags}. Empty requirements pass.
     */
    public boolean meets(
            @Nullable GameplayTagRequirements sourceRequirements,
            @Nullable GameplayTagRequirements targetRequirements) {
        return (sourceRequirements == null || sourceRequirements.met(aggregatedSourceTags))
                && (targetRequirements == null || targetRequirements.met(aggregatedTargetTags));
    }

    /** A set of its own that nobody can change afterwards: a script that broke it and a notify share one. */
    private static GameplayTagContainer frozen(@Nullable GameplayTagContainer tags) {
        return tags == null ? GameplayTagContainer.EMPTY : tags.frozenCopy();
    }

    // ---- on the wire ----

    /**
     * What crosses to the clients: everything but the matched and original tags, which each copy fills in as it plays —
     * the two tag sets too, as Unreal's {@code NetSerialize} sends them.
     */
    public CompoundTag write(@Nullable Level level) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("normalized", normalizedMagnitude);
        tag.putFloat("raw", rawMagnitude);
        tag.put("context", GameplayEventWire.writeContext(effectContext, level));
        if (hasLocation()) {
            tag.put("location", vector(location));
        }
        if (normal.lengthSquared() != 0.0) {
            tag.put("normal", vector(normal));
        }
        tag.putInt("level", gameplayEffectLevel);
        tag.putInt("abilityLevel", abilityLevel);
        if (targetAttachComponent != null) {
            tag.putUUID("attach", targetAttachComponent.uuid()); // the same object has the same id on every copy
            // and on an entity, which of its mounts: one prefab mounted twice has the same ids in both
            CompoundTag at = NetObjects.write(targetAttachComponent);
            if (at != null) {
                tag.put("attachAt", at);
            }
        }
        GameplayEventWire.putTags(tag, "sourceTags", aggregatedSourceTags);
        GameplayEventWire.putTags(tag, "targetTags", aggregatedTargetTags);
        return tag;
    }

    /**
     * @param body the body it plays on, whose tree the attach component is looked for in when it is on no entity — on
     *             one, it is found where it was sent from
     */
    public static GameplayCueParameters read(CompoundTag tag, @Nullable Level level, @Nullable ESObject body) {
        EffectContext context =
                level == null ? EffectContext.NONE : GameplayEventWire.readContext(tag.getCompound("context"), level);
        ESObject attach;
        if (tag.contains("attachAt", Tag.TAG_COMPOUND)) {
            attach = NetObjects.read(tag.getCompound("attachAt"), level) instanceof ESObject found ? found : null;
        } else {
            attach = body != null && tag.hasUUID("attach") ? body.root().findByUuid(tag.getUUID("attach")) : null;
        }
        return new GameplayCueParameters(
                tag.getFloat("normalized"),
                tag.getFloat("raw"),
                context,
                vector(tag, "location"),
                vector(tag, "normal"),
                tag.getInt("level"),
                tag.getInt("abilityLevel"),
                attach,
                null,
                null,
                GameplayEventWire.getTags(tag, "sourceTags"),
                GameplayEventWire.getTags(tag, "targetTags"));
    }

    private static Vector3d vector(Vec3 value) {
        return new Vector3d(value.x, value.y, value.z);
    }

    private static ListTag vector(Vector3dc value) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(value.x()));
        list.add(DoubleTag.valueOf(value.y()));
        list.add(DoubleTag.valueOf(value.z()));
        return list;
    }

    @Nullable
    private static Vector3d vector(CompoundTag tag, String key) {
        ListTag list = tag.getList(key, Tag.TAG_DOUBLE);
        return list.size() == 3 ? new Vector3d(list.getDouble(0), list.getDouble(1), list.getDouble(2)) : null;
    }
}
