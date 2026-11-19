package com.lowdragmc.entitystudio.core.attributes;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * One attribute, declared — what Unreal spells as a {@code FGameplayAttributeData} member of a {@code UAttributeSet}
 * subclass, plus the clamping its {@code PreAttributeChange} would hand-write.
 *
 * <p>Differs: declared by data, not by a reflected C++ member, so a set can be authored in an asset as readily as
 * registered from Java, and the bounds belong to the attribute (doc 33 §4.2).
 *
 * @param id           how everything addresses it, {@code es:health} style. Lower-cased on the way in
 * @param base         what a freshly spawned owner starts at — times its level curve there, when it has one
 * @param min          the floor, applied to both base and current. {@link Float#NEGATIVE_INFINITY} for none
 * @param max          the constant ceiling. {@link Float#POSITIVE_INFINITY} for none
 * @param meta         a working value that only exists inside an execution — Damage and Healing. Never replicated,
 *                     never saved, and a duration effect may not modify it (Unreal's prediction notes: meta
 *                     attributes only work on instant effects)
 * @param replicate    whether clients are sent it — every client watching the owner, the owner's own included. Off,
 *                     a client only works it out from its starting value and the effects it knows of
 * @param ownerOnly    with {@link #replicate}, whether only the owning player's client is sent it — Unreal's
 *                     {@code COND_OwnerOnly} on the attribute's {@code DOREPLIFETIME_CONDITION_NOTIFY}. Every other
 *                     client works it out as if it were not replicated. False whenever {@link #replicate} is
 * @param maxAttribute the ceiling that is another attribute — health under max health — or empty. What an Unreal
 *                     project hand-writes in {@code PreAttributeChange} / {@code PreAttributeBaseChange} and
 *                     {@code PostAttributeChange}; see {@link AttributeSets#installCeilings}
 * @param baseCurve    the base by level, as a multiplier of {@link #base} — the form of Unreal's scalable float. Unreal's
 *                     attribute initter reads the value per level off a curve table instead
 *                     ({@code FAttributeSetInitterDiscreteLevels::PreloadAttributeSetData}): the same thing said
 *                     another way. Null for none
 * @param initialOnly  whether only the first initialisation sets it, and a later one (a level gained) leaves it — health
 *                     not refilled by a level up. Unreal's {@code ShouldInitProperty}, asked by
 *                     {@code InitAttributeSetDefaults}
 */
public record AttributeDef(
        String id,
        float base,
        float min,
        float max,
        boolean meta,
        boolean replicate,
        boolean ownerOnly,
        String maxAttribute,
        @Nullable ClipCurve baseCurve,
        boolean initialOnly) {

    public AttributeDef {
        id = id == null ? "" : id.toLowerCase(Locale.ROOT);
        if (meta) {
            // A meta attribute is never persisted or sent; enforced here rather than by every caller.
            replicate = false;
        }
        ownerOnly &= replicate;
        maxAttribute = maxAttribute == null ? "" : maxAttribute.toLowerCase(Locale.ROOT);
        if (maxAttribute.equals(id)) {
            maxAttribute = ""; // its own ceiling bounds nothing
        }
    }

    /** No ceiling attribute, no level curve, sent to every client watching when replicated. */
    public AttributeDef(String id, float base, float min, float max, boolean meta, boolean replicate) {
        this(id, base, min, max, meta, replicate, false, "", null, false);
    }

    /** The commonest declaration: a bounded, replicated value. */
    public static AttributeDef of(String id, float base, float min, float max) {
        return new AttributeDef(id, base, min, max, false, true);
    }

    /** A value with a floor and no ceiling — stamina before its max is known, a damage counter. */
    public static AttributeDef atLeast(String id, float base, float min) {
        return new AttributeDef(id, base, min, Float.POSITIVE_INFINITY, false, true);
    }

    /** A scratchpad that only an execution sees. See {@link #meta}. */
    public static AttributeDef meta(String id) {
        return new AttributeDef(id, 0f, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, true, false);
    }

    /** The same, never above {@code ceiling} — another attribute. */
    public AttributeDef withMaxAttribute(String ceiling) {
        return new AttributeDef(id, base, min, max, meta, replicate, ownerOnly, ceiling, baseCurve, initialOnly);
    }

    /** The same, its base by level — and whether only the first initialisation sets it. */
    public AttributeDef withBaseCurve(@Nullable ClipCurve curve, boolean onlyAtFirst) {
        return new AttributeDef(id, base, min, max, meta, replicate, ownerOnly, maxAttribute, curve, onlyAtFirst);
    }

    /** The same, replicated to the owning player's client alone ({@link #ownerOnly}) or to every watching one. */
    public AttributeDef withOwnerOnly(boolean onlyTheOwner) {
        return new AttributeDef(
                id, base, min, max, meta, replicate, onlyTheOwner, maxAttribute, baseCurve, initialOnly);
    }

    public AttributeRef ref() {
        return AttributeRef.of(id);
    }

    /**
     * {@code value} brought inside this attribute's constant bounds. Not {@code Math.clamp}, which throws on an authored
     * floor above the ceiling: here the floor wins.
     */
    public float clamp(float value) {
        return Math.max(min, Math.min(value, max));
    }

    /** Whether another attribute is its ceiling. */
    public boolean hasMaxAttribute() {
        return !maxAttribute.isEmpty();
    }

    /** Its base at {@code level} — {@link #base} times the curve there, or {@link #base} with no curve. */
    public float baseAt(int level) {
        return baseCurve == null ? base : base * baseCurve.valueAt(Math.max(1, level));
    }

    /**
     * Whether its level curve says anything at {@code level} — from its first key to its last. Unreal's initter has a
     * value only for the levels its curve table runs over ({@code PreloadAttributeSetData}) and sets nothing for a
     * level past them ({@code InitAttributeSetDefaults}). True with no curve: there is nothing to run past.
     */
    public boolean hasBaseAt(int level) {
        return baseCurve == null || (level >= baseCurve.startTime() && level <= baseCurve.endTime());
    }
}
