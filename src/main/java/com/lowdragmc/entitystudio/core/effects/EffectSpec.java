package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * <b>An application being prepared</b> — Unreal's {@code FGameplayEffectSpec}
 * ({@code GameplayEffect.h:1035}), and the thing that answers "the same effect, but how much".
 *
 * <p>⚠️⚠️ <b>The distinction this exists to make.</b> {@link EffectDef} is the asset — immutable,
 * shared by every body it is ever applied to. A spec is one <i>use</i> of it: at a level, from a
 * context, with the caller's numbers filled in, and with the snapshotted attributes already read.
 * Unreal separates them for the same reason, and the separation is what makes one {@code Damage}
 * asset serve every attack in the game.
 *
 * <p><b>Snapshotting happens here</b>, at creation, and that is the whole point of the word: an
 * arrow's damage is decided at the bow, so buffing the archer while it is in the air changes
 * nothing. A capture that is <i>not</i> snapshotted is left to be read at evaluation.
 *
 * <p>⚠️ The level is not decoration and is not the ability's: {@code MakeOutgoingSpec(class, level,
 * context)} is one call in Unreal, and every scalable magnitude in the effect reads that number.
 */
public final class EffectSpec {

    private final EffectDef def;
    private final int level;
    private final EffectContext context;
    private final Map<String, Float> setByCaller = new HashMap<>(0);
    /** What the source's attributes were when this was made — see the class note on snapshotting. */
    @Nullable
    private final AttributeContainer sourceSnapshot;

    public EffectSpec(EffectDef def, int level, EffectContext context,
                      @Nullable AttributeContainer source) {
        this.def = def;
        this.level = Math.max(1, level);
        this.context = context == null ? EffectContext.NONE : context;
        this.sourceSnapshot = source;
    }

    /** The commonest form: level 1, no context, no source. */
    public static EffectSpec of(EffectDef def) {
        return new EffectSpec(def, 1, EffectContext.NONE, null);
    }

    public EffectDef def() {
        return def;
    }

    public int level() {
        return level;
    }

    public EffectContext context() {
        return context;
    }

    @Nullable
    public AttributeContainer source() {
        return sourceSnapshot;
    }

    /**
     * Fills in a magnitude the effect asked for by name — Unreal's {@code SetSetByCallerMagnitude}.
     *
     * <p>This is what lets one {@code Damage} asset be every attack: the ability works out how much
     * and says so, and the effect carries the rules about armour, tags and stacking that are the
     * same whichever attack it was.
     */
    public EffectSpec setByCaller(String name, float magnitude) {
        if (name != null && !name.isEmpty()) {
            setByCaller.put(name, magnitude);
        }
        return this;
    }

    public Map<String, Float> callerMagnitudes() {
        return setByCaller;
    }

    /**
     * What one modifier comes to, for a given receiver.
     *
     * @param target whoever is receiving it, for a target-side capture
     */
    public float magnitudeOf(EffectModifier modifier, @Nullable AttributeContainer target) {
        return modifier.magnitude().compute(level, sourceSnapshot, target, setByCaller);
    }

    /** The effect's duration in seconds for this spec — see {@link EffectDef#duration}. */
    public float durationSeconds(@Nullable AttributeContainer target) {
        return def.durationMagnitude().compute(level, sourceSnapshot, target, setByCaller);
    }

    /** How long between ticks, seconds; {@code 0} for an effect that does not tick. */
    public float periodSeconds(@Nullable AttributeContainer target) {
        return def.period().compute(level, sourceSnapshot, target, setByCaller);
    }

    @Override
    public String toString() {
        return "EffectSpec{" + def.id() + " level " + level + "}";
    }
}
