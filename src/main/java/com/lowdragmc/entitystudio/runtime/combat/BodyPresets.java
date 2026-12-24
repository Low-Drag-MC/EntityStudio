package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * Prefabs with nothing to see, that make a mob stand up to crowd control: an ability system on the mob's own numbers,
 * given its toughness as an ability set. For every mob of a kind by {@code DefaultMounts}, or on one to try:
 *
 * <pre>{@code /es mount @e[type=iron_golem,limit=1] by_type es:poise_body}</pre>
 */
public final class BodyPresets {

    /** No crowd control lands on it, ever. */
    public static final ResourceLocation CC_IMMUNE = id("cc_immune_body");

    /**
     * In super armour until its poise is worn out ({@code es:poise_damage}); then staggered, and open to every other
     * control, until the poise is back.
     */
    public static final ResourceLocation POISE = id("poise_body");

    private BodyPresets() {}

    /** From common setup, both sides. Idempotent. */
    public static void register() {
        String ccImmune = CC_IMMUNE.toString();
        AbilitySets.register(
                ccImmune,
                new AbilitySetDef(
                        ccImmune, List.of(), EffectEntry.of(List.of(StandardEffects.CC_IMMUNE_INNATE)), List.of()));
        Prefabs.register(CC_IMMUNE, () -> body("CcImmuneBody", ccImmune, StandardEffects.POISE_BROKEN));

        String poise = POISE.toString();
        AbilitySets.register(
                poise,
                new AbilitySetDef(
                        poise,
                        List.of(),
                        EffectEntry.of(List.of(StandardEffects.POISE_ARMOR, StandardEffects.POISE_REGEN)),
                        List.of(AttributeSets.POISE_SET)));
        Prefabs.register(POISE, () -> body("PoiseBody", poise, StandardEffects.POISE_BROKEN_STAGGER));
    }

    private static ESObject body(String name, String abilitySet, String poiseBreakEffect) {
        ESObject root = new ESObject(name);
        root.setWornAs(ESMountFlags.ADDITIVE);
        AbilitySystemComponent system = root.addComponent(new AbilitySystemComponent());
        system.setKeepsBodyNumbers(true);
        system.setAbilitySetRefs(List.of(abilitySet));
        system.setPoiseBreakEffect(poiseBreakEffect);
        return root;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path);
    }
}
