package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Builds the {@link DamageSource} for a hit of ours</b> — with the attacker on it.
 *
 * <p>The attacker is the whole point, and it is what makes damage dealt by this mod behave like
 * damage: the death message names them, the victim's AI turns on them, the statistic is credited,
 * an enchantment that answers an attacker fires. A {@code generic()} source has none of that.
 *
 * <p>⚠️ Its own file because there are now two callers — the {@code Apply Damage} script node and
 * the ability system routing an effect's damage into {@code hurt()}. This project has been bitten
 * repeatedly by the second copy of something drifting from the first ({@code ColliderGizmo} against
 * {@code ColliderOutlines}, and the two montage renderers); a damage source that differed between
 * "a script hit you" and "an effect hit you" would make death messages depend on which one an
 * author happened to use.
 */
public final class DamageSources {

    private DamageSources() {
    }

    /**
     * @param type a registered damage type id, or empty for the attacker's own kind
     * @return never null; {@code generic()} when there is no attacker to name
     */
    public static DamageSource of(Level level, @Nullable Entity attacker, @Nullable String type) {
        if (type != null && !type.isBlank()) {
            ResourceLocation id = ResourceLocation.tryParse(type.trim());
            Holder<DamageType> holder = id == null ? null
                    : level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                            .getHolder(ResourceKey.create(Registries.DAMAGE_TYPE, id))
                            .orElse(null);
            if (holder != null) {
                return new DamageSource(holder, attacker, attacker);
            }
            // ⚠️ Said once and carried on, rather than refused: a damage type from a mod that is not
            // installed should cost the flavour, not the hit.
            WarnOnce.warn("damage-type-" + type,
                    "[es] the damage type '{}' is not registered — falling back to the attacker's own kind",
                    type);
        }
        if (attacker instanceof Player player) {
            return level.damageSources().playerAttack(player);
        }
        if (attacker instanceof LivingEntity living) {
            return level.damageSources().mobAttack(living);
        }
        return level.damageSources().generic();
    }
}
