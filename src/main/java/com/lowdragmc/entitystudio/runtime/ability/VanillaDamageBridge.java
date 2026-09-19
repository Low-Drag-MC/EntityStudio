package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaTakeover;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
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
 * <b>Minecraft's damage sequence, handed to the ability system</b> — the other direction from
 * {@code AbilitySystemComponent#damage}, and the half that makes the framework the authority rather
 * than one more participant.
 *
 * <h2>The sequence, and where each switch lands</h2>
 *
 * <p>Read from {@code DamageContainer}'s own class note and checked against {@code LivingEntity}
 * (1.21.1 / NeoForge 21.1.219). The whole thing is open; the only real decision is <i>where</i>:
 *
 * <ol>
 *   <li>{@code hurt()} → {@code isInvulnerableTo}</li>
 *   <li>⭐ <b>{@link LivingIncomingDamageEvent}</b> — cancellable, the amount is writable, and
 *       <b>the only point early enough to switch off the reductions that come later</b>. Everything
 *       this class does to the numbers happens here.</li>
 *   <li>{@link LivingShieldBlockEvent}</li>
 *   <li>armour → enchantments → mob effects, each via {@code setReduction}</li>
 *   <li>{@link LivingDamageEvent.Pre} — the last word on the number, but far too late to stop
 *       vanilla having already taken armour off</li>
 *   <li>absorption, then health, then {@link LivingDamageEvent.Post}</li>
 * </ol>
 *
 * <p>⭐ The mechanism for switching a reduction off is {@link DamageContainer#addModifier}: vanilla
 * runs every registered function over its own reduction before subtracting it, so
 * {@code (container, reduction) -> 0f} means "this reduction does not exist". No mixin, no
 * ordering fight with other mods, and anything else that registers a function still runs.
 *
 * <p>⚠️⚠️⚠️ <b>Re-entrancy.</b> Our own damage path calls {@code hurt()} with a number an execution
 * already worked out, and that lands right back here. It is recognised by the identity of its
 * {@link DamageSource} ({@code AbilitySystemComponent#isOwnComputedHit}) and passed straight
 * through — otherwise the victim's armour would be subtracted a second time from a number it had
 * already been subtracted from, which reads as "armour is twice as good as it says".
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaDamageBridge {

    private VanillaDamageBridge() {
    }

    /**
     * ⚠️ {@link EventPriority#LOW}, so that mods which merely adjust the incoming number have said
     * their piece before the author's formula sees it. The author's formula is the last word on what
     * a hit is worth, which is the whole point of taking it over.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            return;
        }
        DamageContainer container = event.getContainer();

        // ⚠️ The reductions first and unconditionally on the switches, even for a hit we worked out
        // ourselves: "my armour formula replaces Minecraft's" is a property of the BODY, and a body
        // whose armour is ours must not have Minecraft's applied to anything.
        if (system.takesOver(VanillaTakeover.ARMOR)) {
            container.addModifier(DamageContainer.Reduction.ARMOR, (c, reduction) -> 0f);
        }
        if (system.takesOver(VanillaTakeover.ENCHANTMENT_PROTECTION)) {
            container.addModifier(DamageContainer.Reduction.ENCHANTMENTS, (c, reduction) -> 0f);
        }
        if (system.takesOver(VanillaTakeover.MOB_EFFECT_RESISTANCE)) {
            container.addModifier(DamageContainer.Reduction.MOB_EFFECTS, (c, reduction) -> 0f);
        }
        if (system.takesOver(VanillaTakeover.ABSORPTION)) {
            container.addModifier(DamageContainer.Reduction.ABSORPTION, (c, reduction) -> 0f);
        }
        if (system.takesOver(VanillaTakeover.HURT_COOLDOWN)) {
            // ⚠️ Zero, not "shorter". The twenty ticks are Minecraft's rate limit for Minecraft's
            // melee; a body whose pacing comes from ability cooldowns and effect periods has its
            // own, and two rate limits stacked means half of the second one silently does nothing.
            container.setPostAttackInvulnerabilityTicks(0);
        }

        if (!system.takesOver(VanillaTakeover.INCOMING_DAMAGE)) {
            return;
        }
        if (system.isOwnComputedHit(container.getSource())) {
            return;
        }
        container.setNewDamage(
                system.incomingDamage(container.getSource().getEntity(), container.getNewDamage()));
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
    }

    /** Shields, when the author's blocking ability owns blocking instead. */
    @SubscribeEvent
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && system.isAuthority() && system.takesOver(VanillaTakeover.SHIELD)) {
            event.setBlocked(false);
        }
    }

    /**
     * Healing, the same way as damage.
     *
     * <p>⚠️ Through the same {@code es:healing} scratchpad, so an author writes one effect and it
     * works whether the heal came from a golden apple or from their own ability.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHeal(LivingHealEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()
                || !system.takesOver(VanillaTakeover.HEALING)
                || system.isOwnComputedHeal()) {
            return;
        }
        float healed = system.incomingHealing(event.getAmount());
        if (healed <= 0f) {
            event.setCanceled(true);
            return;
        }
        event.setAmount(healed);
    }

    /**
     * Knockback, scaled by {@code es:knockback_resistance}.
     *
     * <p>⚠️ Ours rather than Minecraft's attribute even though the two mean the same thing, because
     * the point of the switch is that a <i>gameplay effect</i> can move it — a stance that plants
     * you, a heavy armour buff. Minecraft's own attribute is still there and still applies; this is
     * on top, which is why it multiplies rather than replaces.
     */
    @SubscribeEvent
    public static void onKnockBack(LivingKnockBackEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority() || !system.takesOver(VanillaTakeover.KNOCKBACK)) {
            return;
        }
        float resistance = system.attribute(AttributeSets.KNOCKBACK_RESISTANCE);
        if (resistance >= 1f) {
            event.setCanceled(true);
            return;
        }
        event.setStrength(event.getStrength() * (1f - Math.max(0f, resistance)));
    }

    /**
     * Falling.
     *
     * <p>⚠️ The switch turns Minecraft's fall damage <b>off</b> rather than rerouting it: the height
     * is the input an author's own effect wants, and Minecraft's "three hearts per block over three"
     * is one particular answer to it. The graph hears about the landing through the mover, which
     * already knows about it; duplicating that here would give an author two places to write the
     * same rule.
     */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && system.isAuthority() && system.takesOver(VanillaTakeover.FALL_DAMAGE)) {
            event.setCanceled(true);
        }
    }

    /**
     * Dying.
     *
     * <p>⚠️ Not cancellable here and not meant to be — this is the cleanup, not a veto. Unreal's
     * equivalent is the {@code CancelAllAbilities} plus effect sweep that every project writes into
     * its own death handler; the reason it is a switch rather than automatic is that a death
     * animation which is itself an ability, or a curse meant to outlive the body, are real designs.
     */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority() || !system.takesOver(VanillaTakeover.DEATH_CLEANUP)) {
            return;
        }
        system.onDied();
    }

    /** Used by the tests to name the same body Minecraft would. */
    public static boolean bridges(LivingEntity entity) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        return system != null && system.isAuthority();
    }
}
