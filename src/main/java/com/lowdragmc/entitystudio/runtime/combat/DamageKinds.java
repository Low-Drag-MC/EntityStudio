package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * What kind of damage a hit was, as a word a damage number's style can go by ({@link DamageNumbers}): one of ours by the
 * {@code effect.damage.*} tag its effect carries — {@code fire} for {@code effect.damage.fire}, and a tag a game adds
 * under it, {@code effect.damage.holy}, is {@code holy} — and Minecraft's by its damage type.
 */
public final class DamageKinds {

    public static final String PHYSICAL = "physical";
    public static final String FIRE = "fire";
    public static final String FROST = "frost";
    public static final String LIGHTNING = "lightning";
    public static final String POISON = "poison";
    public static final String MAGIC = "magic";

    private static final String UNDER = EsGameplayTags.EFFECT_DAMAGE.name() + ".";

    private DamageKinds() {}

    /** The kind of {@code source}'s damage on {@code victim}; {@link #PHYSICAL} when nothing says otherwise. */
    public static String of(DamageSource source, @Nullable Entity victim) {
        if (source instanceof EsDamageSource ours && ours.spec() != null) {
            String kind = ofTags(ours.spec());
            if (kind != null) {
                return kind;
            }
        }
        return ofVanilla(source, victim);
    }

    /**
     * The first word under {@code effect.damage} among the effect's tags, the vanilla and unblockable marks aside; null
     * for none.
     */
    @Nullable
    static String ofTags(EffectSpec spec) {
        for (GameplayTag tag : spec.allAssetTags()) {
            String name = tag.name();
            if (!name.startsWith(UNDER)
                    || tag.matches(EsGameplayTags.EFFECT_DAMAGE_VANILLA)
                    || tag.matches(EsGameplayTags.EFFECT_DAMAGE_UNBLOCKABLE)) {
                continue;
            }
            int end = name.indexOf('.', UNDER.length());
            return name.substring(UNDER.length(), end < 0 ? name.length() : end);
        }
        return null;
    }

    /**
     * Minecraft's: burning and lava are fire, powder snow frost, a lightning bolt lightning, the wither and a poison's
     * ticks poison, a potion's harm and dragon's breath magic. A poison's tick is magic damage with nobody behind it, on
     * a body that is poisoned: that is how it is told from a potion of harming.
     */
    static String ofVanilla(DamageSource source, @Nullable Entity victim) {
        if (source.is(DamageTypeTags.IS_FIRE)) {
            return FIRE;
        }
        if (source.is(DamageTypeTags.IS_FREEZING)) {
            return FROST;
        }
        if (source.is(DamageTypeTags.IS_LIGHTNING)) {
            return LIGHTNING;
        }
        if (source.is(DamageTypes.WITHER)) {
            return POISON;
        }
        if (source.is(DamageTypes.MAGIC)
                && source.getEntity() == null
                && victim instanceof LivingEntity living
                && living.hasEffect(MobEffects.POISON)) {
            return POISON;
        }
        if (source.is(DamageTypes.MAGIC)
                || source.is(DamageTypes.INDIRECT_MAGIC)
                || source.is(DamageTypes.DRAGON_BREATH)) {
            return MAGIC;
        }
        return PHYSICAL;
    }
}
