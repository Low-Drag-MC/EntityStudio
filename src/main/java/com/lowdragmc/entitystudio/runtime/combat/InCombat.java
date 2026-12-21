package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Who is fighting: an attack reaching a body puts it, and whoever made it, in combat — each given its in-combat effect,
 * {@code es:in_combat} unless its ability system names another ({@code AbilitySystemComponent.setInCombatEffect}),
 * which holds {@code state.in_combat} for its seconds after the last attack.
 *
 * <p>An attack is a hit landing ({@link HitEvents#dispatch}) on anybody but a friend ({@link AttackExclusion#friends}) —
 * blocked or not, with damage in it or only a stun — or damage naming who dealt it, arriving
 * ({@link DamageEvents#publishIncoming}): an arrow, a spell, a tick of {@code es:burning} or {@code es:poison}. Counted
 * whatever becomes of it — refused in {@code On Damage Incoming}, blocked, taken by a hurt cooldown — as a swing turned
 * away is still a fight; but not one refused before anything is told of it ({@code state.invulnerable}, a teammate,
 * Minecraft's own refusals). Not damage naming nobody (a fall, the void, Minecraft's own fire, poison and wither), not a
 * body's own, and only between bodies: a living one that is no armour stand, or one with an ability system — and not a
 * dead one.
 *
 * <p>Put in combat as the server tick ends, not as the attack lands: everything the attack sets off — the defender's
 * listeners, the damage it takes, the effects the hit applies, a formula asking whether it was fighting — reads the state
 * from before it, and a blow that kills puts only its dealer in combat.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class InCombat {

    /** This tick's fighters, each once, with one body it fought; the server thread's only. */
    private static final Map<Entity, Entity> FOUGHT = new LinkedHashMap<>();

    private InCombat() {}

    static void attacked(DamageEvents.Info info) {
        fought(info.victim(), info.attacker());
    }

    static void hit(Hit hit) {
        Entity attacker = hit.attacker();
        Entity target = hit.target();
        if (hit.authority() && attacker != null && target != null && !AttackExclusion.friends(attacker, target)) {
            fought(target, attacker);
        }
    }

    private static void fought(@Nullable Entity victim, @Nullable Entity attacker) {
        if (victim == null
                || attacker == null
                || attacker == victim
                || victim.level().isClientSide()) {
            return;
        }
        if (isBody(victim) && isBody(attacker)) {
            FOUGHT.putIfAbsent(victim, attacker);
            FOUGHT.putIfAbsent(attacker, victim);
        }
    }

    private static boolean isBody(Entity entity) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        if (system != null) {
            return !system.hasTag(EsGameplayTags.STATE_DEAD);
        }
        return entity instanceof LivingEntity living && !(entity instanceof ArmorStand) && !living.isDeadOrDying();
    }

    @SubscribeEvent
    public static void onServerTickEnd(ServerTickEvent.Post event) {
        if (FOUGHT.isEmpty()) {
            return;
        }
        // copied out: an effect going on runs listeners, and an attack one of them lands is the next tick's
        Map<Entity, Entity> now = new LinkedHashMap<>(FOUGHT);
        FOUGHT.clear();
        now.forEach(InCombat::enter);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        FOUGHT.clear();
    }

    private static void enter(Entity body, Entity other) {
        if (!body.isAlive()) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null) {
            system.enterCombat();
            return;
        }
        EffectDef def = GameplayEffects.def(StandardEffects.IN_COMBAT);
        PlainBodyTarget parked = def == null ? null : PlainBodyEffects.park(body, other);
        if (parked != null) {
            parked.apply(EffectSpec.of(def), other.getId());
        }
    }
}
