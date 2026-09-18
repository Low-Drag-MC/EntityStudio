package com.lowdragmc.entitystudio.core.attributes;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * <b>One attribute, declared</b> — the shape Unreal spells as a {@code FGameplayAttributeData}
 * member of a {@code UAttributeSet} subclass, plus the clamping its {@code PreAttributeChange} would
 * have had to be hand-written to do.
 *
 * <p>⚠️ <b>Declared by data, not by a C++ member.</b> Unreal's attribute <i>is</i> a reflected
 * field, so the set of attributes a game has is fixed at compile time and the bounds live in
 * hand-written override code. This is the commonest complaint about that layer, and doc 33 §4.2's
 * answer is this record: an id, a starting base, and the two bounds — so a set can be authored in an
 * asset as readily as registered from Java, and the bounds are a property of the attribute rather
 * than of somebody remembering to clamp it.
 *
 * @param id        how everything addresses it, {@code es:health} style. Lower-cased on the way in
 * @param base      what a freshly spawned owner starts at
 * @param min       the floor, applied to <b>both</b> base and current. {@link Float#NEGATIVE_INFINITY} for none
 * @param max       the ceiling. ⚠️ Often another attribute (health vs max health), which this cannot
 *                  express — that is {@link AttributeSet}'s clamp hook, and this is only the constant
 *                  bound. Both exist because most attributes want the constant one and writing a hook
 *                  for "never below zero" on every one of them is how a clamp gets forgotten
 * @param meta      ⚠️ a working value that only exists <b>inside</b> an execution — Damage and Healing.
 *                  It is never replicated, never saved, and a duration effect may not modify it
 *                  ({@code GameplayPrediction.h:228-234}: meta attributes only make sense for instant
 *                  application). It is the "how much damage is being dealt right now" scratchpad that
 *                  an execution converts into a real change to health
 * @param replicate whether other clients need to see it. Health does; a private cooldown counter does not
 */
public record AttributeDef(String id, float base, float min, float max, boolean meta, boolean replicate) {

    public static final Codec<AttributeDef> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(AttributeDef::id),
            Codec.FLOAT.optionalFieldOf("base", 0f).forGetter(AttributeDef::base),
            Codec.FLOAT.optionalFieldOf("min", Float.NEGATIVE_INFINITY).forGetter(AttributeDef::min),
            Codec.FLOAT.optionalFieldOf("max", Float.POSITIVE_INFINITY).forGetter(AttributeDef::max),
            Codec.BOOL.optionalFieldOf("meta", false).forGetter(AttributeDef::meta),
            Codec.BOOL.optionalFieldOf("replicate", true).forGetter(AttributeDef::replicate)
    ).apply(instance, AttributeDef::new));

    public AttributeDef {
        id = id == null ? "" : id.toLowerCase(java.util.Locale.ROOT);
        if (meta) {
            // ⚠️ Not a check an author can fail: nothing else in the codebase is allowed to persist
            // or send a meta attribute, so saying so here is cheaper than trusting every caller.
            replicate = false;
        }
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

    public AttributeRef ref() {
        return AttributeRef.of(id);
    }

    /** {@code value} brought inside this attribute's constant bounds. */
    public float clamp(float value) {
        return Math.clamp(value, min, max);
    }
}
