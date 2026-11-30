package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamageSource;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.lang.ref.WeakReference;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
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
import org.jetbrains.annotations.Nullable;

/**
 * Minecraft's damage sequence, as numbers the ability system owns — the other direction from
 * {@code AbilitySystemComponent#damage}, and what makes the framework the authority rather than one more participant.
 *
 * <p>Every behaviour is scaled, not switched: each of Minecraft's mitigations is multiplied by a {@link VanillaRule}'s
 * attribute — one is "as Minecraft does it" (the default), zero is "it does not happen", anything else a dial an effect
 * can turn (see {@link VanillaRule}).
 *
 * <p>The sequence, and where each dial lands — from {@code DamageContainer}'s class note, checked against
 * {@code LivingEntity} (1.21.1 / NeoForge 21.1.219):
 *
 * <ol>
 *   <li>{@code hurt()} → {@code isInvulnerableTo}</li>
 *   <li>{@link LivingIncomingDamageEvent} — cancellable, the amount is writable, and the only point early enough to
 *       reach the reductions that come later. Everything this class does to the numbers is registered here.</li>
 *   <li>{@link LivingShieldBlockEvent}</li>
 *   <li>armour → enchantments → mob effects, each via {@code setReduction}</li>
 *   <li>{@link LivingDamageEvent.Pre} — the last word on the number, but too late to reach armour</li>
 *   <li>absorption, then health, then {@link LivingDamageEvent.Post}</li>
 * </ol>
 *
 * <p>The mechanism is {@link DamageContainer#addModifier}: vanilla runs every registered function over its own
 * reduction before subtracting it, so {@code (c, r) -> r * factor} scales that one mitigation — no mixin, and other
 * mods' functions still run.
 *
 * <p>The factor is read when the reduction happens, not when it is registered: the lambdas capture the component, as
 * the body may be handed an effect between this event and {@code actuallyHurt} (a shield that broke, a retaliation).
 *
 * <p>Re-entrancy: our own damage path calls {@code hurt()} with a number an execution already worked out, which
 * lands back here. Its {@link DamageSource} — an {@link EsDamageSource} marked computed
 * ({@code AbilitySystemComponent#isOwnComputedHit}) — says so, and it is left alone; otherwise the victim's
 * mitigations would come off twice.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaDamageBridge {

    private VanillaDamageBridge() {}

    /**
     * The last hit a body with no ability system took, for the death it may turn out to be: a death comes inside the
     * same {@code hurt()} as its hit's {@code LivingDamageEvent.Post}, so the source is the same object. Weak, as nothing
     * else may follow to replace it.
     */
    private static WeakReference<DamageSource> plainBlowSource = new WeakReference<>(null);

    private static float plainBlow;

    /**
     * How much of {@code rule} a body has — its ability system's dial, on whichever side asks; Minecraft's whole for a
     * body with none. What the client's hurt sound is scaled by ({@link VanillaRule#HURT_SOUND}).
     */
    public static float factor(@Nullable Entity body, VanillaRule rule) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system == null ? rule.defaultValue() : Math.max(0f, system.vanillaFactor(rule));
    }

    /**
     * A body holding {@code state.invulnerable} takes no hit — Lyra's {@code Gameplay.DamageImmunity}, which its health
     * set reads before the damage lands. Every hit, an effect's included (an effect's damage reaches the body through
     * {@code hurt()} too), except one that goes through invulnerability as Minecraft's own creative mode lets it: the
     * void, {@code /kill}. {@link EventPriority#HIGH}: refused before anything is told of it or works its number out.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamageInvulnerable(LivingIncomingDamageEvent event) {
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && system.isAuthority() && system.hasTag(EsGameplayTags.STATE_INVULNERABLE)) {
            event.setCanceled(true);
        }
    }

    /**
     * Tells the receiving body's graphs before it happens, and lets them refuse or change it.
     *
     * <p>A separate handler from {@link #onIncomingDamage}, at NORMAL priority, so the refusal is decided before the LOW
     * one mitigates a hit about to be cancelled, and a body with no ability system is still told (a hit reaction is not
     * a GAS feature). Before the formula too, so a headshot's doubled blow is what the formula and the armour work on —
     * see {@link DamageEvents}.
     */
    @SubscribeEvent
    public static void onIncomingDamageEvents(LivingIncomingDamageEvent event) {
        var incoming = new DamageEvents.Incoming(
                DamageEvents.Info.of(event.getEntity(), event.getSource(), event.getAmount()));
        if (DamageEvents.publishIncoming(incoming)) {
            event.setCanceled(true);
        } else if (incoming.changed()) {
            event.setAmount(incoming.amount());
        }
    }

    /**
     * {@link EventPriority#LOW}, so mods that merely adjust the incoming number have spoken before the author's
     * formula, which is the last word on what a hit is worth.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageContainer container = event.getContainer();
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            // if we worked this hit out, the formula already took this body's mitigations off
            // (PlainBodyTarget#isOurComputedHit)
            if (PlainBodyTarget.isOurComputedHit(container.getSource())) {
                standDown(container);
            }
            return;
        }

        // scaled for every hit, ours included: how much of Minecraft's armour applies is the body's, not the hit's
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

    private static void scale(
            DamageContainer container,
            DamageContainer.Reduction reduction,
            AbilitySystemComponent system,
            VanillaRule rule) {
        container.addModifier(reduction, (c, amount) -> amount * system.vanillaFactor(rule));
    }

    /** Every reduction off, for a hit whose number is already the answer. */
    private static void standDown(DamageContainer container) {
        for (DamageContainer.Reduction reduction : DamageContainer.Reduction.values()) {
            container.addModifier(reduction, (c, amount) -> 0f);
        }
    }

    /**
     * Our reading of health, brought back in line after Minecraft has finished with the hit. {@code Post}, not
     * {@code Pre}: the first moment {@code getHealth()} is the number the player can see.
     */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && system.isAuthority()) {
            system.mirrorVanillaHealthNow();
            system.recordDamageTaken(event.getSource(), event.getNewDamage());
        } else if (system == null && !event.getEntity().level().isClientSide()) {
            plainBlowSource = new WeakReference<>(event.getSource());
            plainBlow = event.getNewDamage();
        }
        if (event.getSource() instanceof EsDamageSource ours) {
            ours.recordDealt(event.getNewDamage());
        }
        // after the mirror, so a graph asking this body's health reads the number the player sees;
        // getNewDamage(), not the original: a hit reaction scales against what got through the armour
        DamageEvents.publishDamaged(DamageEvents.Info.of(event.getEntity(), event.getSource(), event.getNewDamage()));
    }

    /**
     * {@code event.kill} to the killer of a body with no ability system: the one a body has tells its own killer
     * ({@code AbilitySystemComponent.onBodyDied}). Last to hear, as {@code BodyDeaths}: a death another mod refused is no
     * kill.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity body = event.getEntity();
        if (body.level().isClientSide() || AbilitySystems.of(body) != null) {
            return;
        }
        DamageSource source = event.getSource();
        float blow = source == plainBlowSource.get() ? plainBlow : 0f;
        plainBlowSource = new WeakReference<>(null);
        AbilitySystemComponent.onPlainBodyDied(body, source, blow);
    }

    /**
     * How much a raised shield blocks, scaled. At zero the block is refused outright, which is not blocking
     * nothing: a refused block does not damage the shield or play the blocking reaction.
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

    /** Healing: the dial first, then the effect, so the effect sees the number the dial left. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHeal(LivingHealEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority() || system.isOwnComputedHeal()) {
            return;
        }
        float healed = system.incomingHealing(event.getAmount() * system.vanillaFactor(VanillaRule.HEALING));
        if (healed <= 0f) {
            event.setCanceled(true);
            return;
        }
        event.setAmount(healed);
    }

    /**
     * Knockback. 0 is immovable — the opposite of Minecraft's {@code KNOCKBACK_RESISTANCE}, deliberately: every rule
     * in this family reads "how much of it applies to me". Minecraft's own resistance is applied by
     * {@code LivingEntity.knockback} after this event returns, so the two multiply.
     */
    @SubscribeEvent
    public static void onKnockBack(LivingKnockBackEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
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
     * Falling, through the damage multiplier, so feather fall and no fall damage are one dial at two settings. Zero
     * still cancels, so a fall worth nothing runs none of the rest of the sequence.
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
}
