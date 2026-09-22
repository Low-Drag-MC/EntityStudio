package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

/**
 * <b>Minecraft's damage sequence, as numbers the ability system owns</b> — the other direction from
 * {@code AbilitySystemComponent#damage}, and the half that makes the framework the authority rather
 * than one more participant.
 *
 * <h2>Every behaviour is scaled, not switched</h2>
 *
 * <p>Each of Minecraft's mitigations is multiplied by a {@link VanillaRule}'s attribute before it is
 * applied. One means "as Minecraft does it" and is the default, zero means "it does not happen", and
 * everything else is a dial an effect can turn — see {@link VanillaRule} for why that is the shape.
 * A boolean answers "does armour apply" and nothing else; what an author wants is a brittle debuff
 * that halves it for ten seconds, and that is not a boolean's question.
 *
 * <h2>The sequence, and where each dial lands</h2>
 *
 * <p>Read from {@code DamageContainer}'s own class note and checked against {@code LivingEntity}
 * (1.21.1 / NeoForge 21.1.219). The whole thing is open; the only real decision is <i>where</i>:
 *
 * <ol>
 *   <li>{@code hurt()} → {@code isInvulnerableTo}</li>
 *   <li>⭐ <b>{@link LivingIncomingDamageEvent}</b> — cancellable, the amount is writable, and
 *       <b>the only point early enough to reach the reductions that come later</b>. Everything this
 *       class does to the numbers is registered here.</li>
 *   <li>{@link LivingShieldBlockEvent}</li>
 *   <li>armour → enchantments → mob effects, each via {@code setReduction}</li>
 *   <li>{@link LivingDamageEvent.Pre} — the last word on the number, but far too late to reach
 *       armour, which vanilla has already taken off</li>
 *   <li>absorption, then health, then {@link LivingDamageEvent.Post}</li>
 * </ol>
 *
 * <p>⭐ The mechanism is {@link DamageContainer#addModifier}: vanilla runs every registered function
 * over its own reduction before subtracting it, so {@code (c, r) -> r * factor} scales that one
 * mitigation and nothing else. No mixin, no ordering fight with other mods, and anything else that
 * registers a function still runs.
 *
 * <p>⚠️⚠️ <b>The factor is read when the reduction happens, not when it is registered.</b> The
 * lambdas capture the component rather than the number, because between this event and
 * {@code actuallyHurt} the body may have been handed an effect by something else in the sequence —
 * a shield that broke, a retaliation that triggered. Reading late costs an attribute lookup and
 * means the dial is honest about when it was turned.
 *
 * <p>⚠️⚠️⚠️ <b>Re-entrancy.</b> Our own damage path calls {@code hurt()} with a number an execution
 * already worked out, and that lands right back here. It is recognised by the identity of its
 * {@link DamageSource} ({@code AbilitySystemComponent#isOwnComputedHit}) and left alone — otherwise
 * the victim's mitigations would come off a number they had already come off, which reads as
 * "armour is twice as good as it says".
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaDamageBridge {

    private VanillaDamageBridge() {
    }

    /**
     * ⚠️ {@link EventPriority#LOW}, so that mods which merely adjust the incoming number have said
     * their piece before the author's formula sees it. The author's formula is the last word on what
     * a hit is worth, which is the whole point of owning it.
     */
    /**
     * <b>Tells the receiving body's graphs before it happens, and lets them refuse.</b>
     *
     * <p>⚠️⚠️ A separate handler from {@link #onIncomingDamage}, at <b>NORMAL</b> priority, so the
     * refusal is decided before the LOW-priority one spends any effort mitigating a hit that is
     * about to be cancelled — and so a body with no ability system is still told. Tying "react to
     * being hit" to the ability system would have made it a GAS feature, which it is not: a
     * character can want a hit reaction without a single attribute on it.
     */
    @SubscribeEvent
    public static void onIncomingDamageEvents(LivingIncomingDamageEvent event) {
        var info = new com.lowdragmc.entitystudio.runtime.combat.DamageEvents.Info(
                event.getEntity(), event.getSource().getEntity(), event.getAmount(),
                com.lowdragmc.entitystudio.runtime.combat.HitContext.originNow(),
                com.lowdragmc.entitystudio.runtime.combat.HitContext.hitNow(),
                event.getSource());
        var incoming = new com.lowdragmc.entitystudio.runtime.combat.DamageEvents.Incoming(info);
        if (com.lowdragmc.entitystudio.runtime.combat.DamageEvents.publishIncoming(incoming)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageContainer container = event.getContainer();
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            // ⚠️⚠️ A body with no ability system still gets one thing from us: if WE worked this hit
            // out, its mitigations have already been taken off by the formula, using this body's own
            // numbers. See PlainBodyTarget#isOurComputedHit.
            if (com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget
                    .isOurComputedHit(container.getSource())) {
                standDown(container);
            }
            return;
        }

        // ⚠️ The mitigations are scaled for every hit, including one we worked out ourselves: "how
        // much of Minecraft's armour applies to me" is a property of the BODY, not of the hit.
        scale(container, DamageContainer.Reduction.ARMOR, system, VanillaRule.ARMOR);
        scale(container, DamageContainer.Reduction.ENCHANTMENTS, system, VanillaRule.PROTECTION);
        scale(container, DamageContainer.Reduction.MOB_EFFECTS, system, VanillaRule.RESISTANCE);
        scale(container, DamageContainer.Reduction.ABSORPTION, system, VanillaRule.ABSORPTION);
        container.setPostAttackInvulnerabilityTicks(
                Math.max(0, Math.round(system.vanillaFactor(VanillaRule.HURT_COOLDOWN))));

        if (system.isOwnComputedHit(container.getSource())) {
            return;
        }
        float raw = container.getNewDamage() * system.vanillaFactor(VanillaRule.DAMAGE_TAKEN);
        container.setNewDamage(system.incomingDamage(container.getSource().getEntity(), raw));
    }

    private static void scale(DamageContainer container, DamageContainer.Reduction reduction,
                              AbilitySystemComponent system, VanillaRule rule) {
        container.addModifier(reduction, (c, amount) -> amount * system.vanillaFactor(rule));
    }

    /** Every reduction off, for a hit whose number is already the answer. */
    private static void standDown(DamageContainer container) {
        for (DamageContainer.Reduction reduction : DamageContainer.Reduction.values()) {
            container.addModifier(reduction, (c, amount) -> 0f);
        }
    }

    /**
     * Our reading of health, brought back in line after Minecraft has finished with the hit.
     *
     * <p>⚠️ {@code Post} and not {@code Pre}: this is the first moment {@code getHealth()} is the
     * number the player can see. Doing it earlier mirrors what we <i>expected</i> to happen, which
     * is exactly the class of bug the mirror exists to prevent.
     */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && system.isAuthority()) {
            system.mirrorVanillaHealthNow();
        }
        // ⚠️ AFTER the mirror, so a graph asking this body's health reads the number the player can
        // see rather than the one it had a line ago. The ordering is the whole reason the mirror is
        // in this handler at all.
        //
        // ⚠️ getNewDamage(), not the original: what a hit reaction is scaled against is what got
        // through the armour, not what was swung.
        com.lowdragmc.entitystudio.runtime.combat.DamageEvents.publishDamaged(
                new com.lowdragmc.entitystudio.runtime.combat.DamageEvents.Info(
                        event.getEntity(), event.getSource().getEntity(), event.getNewDamage(),
                        com.lowdragmc.entitystudio.runtime.combat.HitContext.originNow(),
                        com.lowdragmc.entitystudio.runtime.combat.HitContext.hitNow(),
                        event.getSource()));
    }

    /**
     * How much a raised shield blocks.
     *
     * <p>⚠️ Scaled rather than switched off, so "your guard is worth half while you are staggered"
     * is a debuff and not a special case. At zero the block is refused outright, which is not the
     * same as blocking nothing: a refused block does not damage the shield and does not play the
     * blocking reaction.
     */
    @SubscribeEvent
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            return;
        }
        float factor = system.vanillaFactor(VanillaRule.SHIELD);
        if (factor <= 0f) {
            event.setBlocked(false);
            return;
        }
        if (factor != 1f) {
            event.setBlockedDamage(event.getBlockedDamage() * factor);
        }
    }

    /**
     * Healing.
     *
     * <p>⚠️ The dial first, then the effect. The dial is the cheap answer to "this body does not
     * heal by itself"; the effect is the rich one, and it should see the number the dial left rather
     * than a number that is about to be scaled behind its back.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHeal(LivingHealEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority() || system.isOwnComputedHeal()) {
            return;
        }
        float healed = system.incomingHealing(
                event.getAmount() * system.vanillaFactor(VanillaRule.HEALING));
        if (healed <= 0f) {
            event.setCanceled(true);
            return;
        }
        event.setAmount(healed);
    }

    /**
     * Knockback.
     *
     * <p>⚠️ 0 is immovable, which is the opposite way round from Minecraft's own
     * {@code KNOCKBACK_RESISTANCE} — and deliberately so: every rule in this family reads "how much
     * of it applies to me", and one that read the other way would be the one everybody gets wrong.
     *
     * <p>⚠️ Minecraft's own {@code KNOCKBACK_RESISTANCE} is applied by {@code LivingEntity.knockback}
     * <b>after</b> this event returns, so the two multiply — ours is not instead of it.
     */
    @SubscribeEvent
    public static void onKnockBack(LivingKnockBackEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            return;
        }
        // ⚠️⚠️⚠️ An effect has said what this hit's shove is, so Minecraft's own does not also
        // happen. Without this the two ADD, "a gentle shove" comes out stronger than vanilla's, and
        // there is no number at all that means "do not move them".
        if (system.hasAuthoredKnockback()) {
            event.setCanceled(true);
            return;
        }
        float factor = system.vanillaFactor(VanillaRule.KNOCKBACK);
        if (factor <= 0f) {
            event.setCanceled(true);
            return;
        }
        if (factor != 1f) {
            event.setStrength(event.getStrength() * factor);
        }
    }

    /**
     * Falling.
     *
     * <p>⚠️ Through the damage multiplier rather than by cancelling, so "feather fall" and "this
     * body does not take fall damage" are the same dial at two settings. Zero still cancels, because
     * a fall worth nothing should not run the rest of the sequence at all.
     */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            return;
        }
        float factor = system.vanillaFactor(VanillaRule.FALL_DAMAGE);
        if (factor <= 0f) {
            event.setCanceled(true);
            return;
        }
        if (factor != 1f) {
            event.setDamageMultiplier(event.getDamageMultiplier() * factor);
        }
    }

    /**
     * Dying.
     *
     * <p>⚠️ Not cancellable here and not meant to be — this is the cleanup, not a veto. Unreal's
     * equivalent is the {@code CancelAllAbilities} plus effect sweep every project writes into its
     * own death handler; ours is off by default because a death animation that is itself an ability,
     * or a curse meant to outlive the body, are real designs.
     */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && system.isAuthority() && system.vanillaApplies(VanillaRule.CLEAR_ON_DEATH)) {
            system.onDied();
        }
    }

    /** Used by the tests to name the same body Minecraft would. */
    public static boolean bridges(LivingEntity entity) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        return system != null && system.isAuthority();
    }
}
