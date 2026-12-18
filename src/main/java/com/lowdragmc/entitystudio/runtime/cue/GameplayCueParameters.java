package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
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
 * @implNote Unreal's {@code FGameplayCueParameters}, the part of it a notify here reads; a montage's cue goes on the
 *           animated object as Unreal's goes on its mesh.
 *           {@code targetAttachComponent} crosses the wire as {@code NetObjects} names it — any mount's, on an entity;
 *           on none, an object of the body's own tree — and is played on only when it is of the body's own tree
 *           ({@code CueSpawnContext.anchor}).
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
        @ScriptProperty GameplayTag originalTag) {

    /** Nothing said — Unreal's default parameters. */
    public static final GameplayCueParameters NONE =
            new GameplayCueParameters(1f, 0f, EffectContext.NONE, null, null, 1, 1, null, null, null);

    public GameplayCueParameters {
        effectContext = effectContext == null ? EffectContext.NONE : effectContext;
        location = location == null ? new Vector3d() : new Vector3d(location);
        normal = normal == null ? new Vector3d() : new Vector3d(normal);
        matchedTagName = matchedTagName == null ? GameplayTag.NONE : matchedTagName;
        originalTag = originalTag == null ? GameplayTag.NONE : originalTag;
    }

    /**
     * For one cue of an effect — Unreal's {@code InvokeGameplayCueEvent(Spec, Event)}: the raw magnitude off what the
     * effect did to the cue's attribute, the normalized one off its level; and, for a cue {@linkplain EffectCue#atHit
     * played at the hit}, the hit's point and normal as its location.
     */
    public static GameplayCueParameters of(
            EffectCue cue, int level, @Nullable EffectContext context, Map<String, Float> modified) {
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
                null);
    }

    /** For a cue played on its own, from a context — Unreal's {@code FGameplayCueParameters(EffectContext)}. */
    public static GameplayCueParameters of(@Nullable EffectContext context) {
        EffectContext from = context == null ? EffectContext.NONE : context;
        return new GameplayCueParameters(1f, 0f, from, null, null, 1, from.abilityLevel(), null, null, null);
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
                original);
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
                originalTag);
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
                originalTag);
    }

    /** Whether somebody gave it a place to play at. */
    public boolean hasLocation() {
        return location.lengthSquared() != 0.0;
    }

    // ---- on the wire ----

    /** What crosses to the clients: everything but the two tags, which each copy fills in as it plays. */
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
                null);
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
