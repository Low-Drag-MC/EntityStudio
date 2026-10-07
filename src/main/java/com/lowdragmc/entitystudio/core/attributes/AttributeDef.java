package com.lowdragmc.entitystudio.core.attributes;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One attribute, declared</b> — the shape Unreal spells as a {@code FGameplayAttributeData}
 * member of a {@code UAttributeSet} subclass, plus the clamping its {@code PreAttributeChange} would
 * have had to be hand-written to do.
 *
 * <p>⚠️ <b>Declared by data, not by a C++ member.</b> Unreal's attribute <i>is</i> a reflected
 * field, so the set of attributes a game has is fixed at compile time and the bounds live in
 * hand-written override code. This is the commonest complaint about that layer, and doc 33 §4.2's
 * answer is this record: an id, a starting base, and the bounds — so a set can be authored in an
 * asset as readily as registered from Java, and the bounds are a property of the attribute rather
 * than of somebody remembering to clamp it.
 *
 * @param id           how everything addresses it, {@code es:health} style. Lower-cased on the way in
 * @param base         what a freshly spawned owner starts at — at level one, when it has a level curve
 * @param min          the floor, applied to <b>both</b> base and current. {@link Float#NEGATIVE_INFINITY} for none
 * @param max          the constant ceiling. {@link Float#POSITIVE_INFINITY} for none
 * @param meta         ⚠️ a working value that only exists <b>inside</b> an execution — Damage and Healing.
 *                     It is never replicated, never saved, and a duration effect may not modify it
 *                     ({@code GameplayPrediction.h:228-234}: meta attributes only make sense for instant
 *                     application). It is the "how much damage is being dealt right now" scratchpad that
 *                     an execution converts into a real change to health
 * @param replicate    whether other clients need to see it. Health does; a private cooldown counter does not
 * @param maxAttribute the ceiling that is another attribute — health under max health, mana under max mana — or empty.
 *                     What an Unreal project hand-writes in its set's {@code PreAttributeChange}
 *                     ({@code AttributeSet.h:216-220}); here a property of the attribute, which an asset can say. A
 *                     ceiling that comes down pulls the value down with it
 * @param baseCurve    the base by level, as a multiplier of {@link #base} — Unreal's scalable float, the form its
 *                     attribute initter's per-level tables come to ({@code AttributeSet.h:324-337}); null for none
 * @param initialOnly  whether only the first initialisation sets it, and a later one — a level gained — leaves it as it
 *                     is: health that is not refilled by a level up. Unreal's {@code ShouldInitProperty}, answered
 *                     in code ({@code AttributeSet.cpp}, {@code InitAttributeSetDefaults})
 */
public record AttributeDef(String id, float base, float min, float max, boolean meta, boolean replicate,
                           String maxAttribute, @Nullable ClipCurve baseCurve, boolean initialOnly) {

    /**
     * ⚠️ Nothing reads this; the asset is {@code AttributeSetCodec}'s, which carries the level curve. This one has no
     * curve to write, and drops it.
     */
    public static final Codec<AttributeDef> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(AttributeDef::id),
            Codec.FLOAT.optionalFieldOf("base", 0f).forGetter(AttributeDef::base),
            Codec.FLOAT.optionalFieldOf("min", Float.NEGATIVE_INFINITY).forGetter(AttributeDef::min),
            Codec.FLOAT.optionalFieldOf("max", Float.POSITIVE_INFINITY).forGetter(AttributeDef::max),
            Codec.BOOL.optionalFieldOf("meta", false).forGetter(AttributeDef::meta),
            Codec.BOOL.optionalFieldOf("replicate", true).forGetter(AttributeDef::replicate),
            Codec.STRING.optionalFieldOf("maxAttribute", "").forGetter(AttributeDef::maxAttribute),
            Codec.BOOL.optionalFieldOf("initialOnly", false).forGetter(AttributeDef::initialOnly)
    ).apply(instance, (id, base, min, max, meta, replicate, maxAttribute, initialOnly) ->
            new AttributeDef(id, base, min, max, meta, replicate, maxAttribute, null, initialOnly)));

    public AttributeDef {
        id = id == null ? "" : id.toLowerCase(java.util.Locale.ROOT);
        if (meta) {
            // ⚠️ Not a check an author can fail: nothing else in the codebase is allowed to persist
            // or send a meta attribute, so saying so here is cheaper than trusting every caller.
            replicate = false;
        }
        maxAttribute = maxAttribute == null ? "" : maxAttribute.toLowerCase(java.util.Locale.ROOT);
        if (maxAttribute.equals(id)) {
            maxAttribute = "";   // its own ceiling bounds nothing
        }
    }

    /** No ceiling attribute, no level curve. */
    public AttributeDef(String id, float base, float min, float max, boolean meta, boolean replicate) {
        this(id, base, min, max, meta, replicate, "", null, false);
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
        return new AttributeDef(id, base, min, max, meta, replicate, ceiling, baseCurve, initialOnly);
    }

    /** The same, its base by level — and whether only the first initialisation sets it. */
    public AttributeDef withBaseCurve(@Nullable ClipCurve curve, boolean onlyAtFirst) {
        return new AttributeDef(id, base, min, max, meta, replicate, maxAttribute, curve, onlyAtFirst);
    }

    public AttributeRef ref() {
        return AttributeRef.of(id);
    }

    /** {@code value} brought inside this attribute's constant bounds. */
    public float clamp(float value) {
        return Math.clamp(value, min, max);
    }

    /** Whether another attribute is its ceiling. */
    public boolean hasMaxAttribute() {
        return !maxAttribute.isEmpty();
    }

    /** Its base at {@code level} — {@link #base} times the curve there, or {@link #base} with no curve. */
    public float baseAt(int level) {
        return baseCurve == null ? base : base * baseCurve.valueAt(Math.max(1, level));
    }
}
