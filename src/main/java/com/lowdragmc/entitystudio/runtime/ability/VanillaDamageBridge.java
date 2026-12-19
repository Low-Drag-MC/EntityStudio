package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamageSource;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.combat.UnlivingTarget;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.lang.ref.WeakReference;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Minecraft's damage sequence, as numbers the ability system owns — the other direction from
 * {@code AbilitySystemComponent#damage}, and what makes the framework the authority rather than one more participant.
 *
 * <p>One sequence for every hit on a living body, whoever dealt it — an effect's, a script's, Minecraft's — and
 * whether the body has an ability system or not:
 *
 * <ol>
 *   <li>{@code hurt()}: difficulty scaling (a player's), {@code isInvulnerableTo}</li>
 *   <li>{@link LivingIncomingDamageEvent} — cancellable, the amount writable, and the only point early enough to reach
 *       the reductions that come later. Refused here: a teammate's ({@code TeamDamageGate}), an invulnerable body's
 *       ({@link #onIncomingDamageInvulnerable}); then On Damage Incoming's Set Damage / Cancel
 *       ({@link #onIncomingDamageEvents}); then {@code es:vanilla_damage_taken} on a hit our own code did not deal, and
 *       every mitigation's dial registered ({@link #onIncomingDamage})</li>
 *   <li>{@link LivingShieldBlockEvent}</li>
 *   <li>armour → mob effects → enchantments, each via {@code setReduction} — the armour is the body's one armour
 *       number ({@code es:armor}, {@code VanillaAttributeBridge.Unit.TOTAL}), counted here and nowhere else</li>
 *   <li>{@link LivingDamageEvent.Pre}: {@code es:damage_taken}, then the body's Incoming Damage Effect
 *       ({@link #onDamagePre})</li>
 *   <li>absorption, then health, then {@link LivingDamageEvent.Post}</li>
 * </ol>
 *
 * <p>Every mitigation is scaled, not switched: each is multiplied by a {@link VanillaRule}'s attribute — one is "as
 * Minecraft does it" (the default), zero is "it does not happen", anything else a dial an effect can turn. The
 * mechanism is {@link DamageContainer#addModifier}: vanilla runs every registered function over its own reduction before
 * subtracting it, so {@code (c, r) -> r * factor} scales that one mitigation — no mixin, and other mods' functions still
 * run. The factor is read when the reduction happens, not when it is registered: the lambdas capture the component, as
 * the body may be handed an effect between this event and {@code actuallyHurt} (a shield that broke, a retaliation).
 *
 * <p>An effect's damage is the raw number its formula worked out ({@code DamageExecution} takes no armour off), so it
 * goes through all of this like any other hit — the sequence never has to tell one of ours from Minecraft's, except for
 * {@code es:vanilla_damage_taken}, which is Minecraft's hits' dial alone.
 *
 * <p>A body with an ability system and no {@code hurt()} (a {@code StudioEntity} prop) takes an effect's hit through
 * the same steps in the same order, run by its ability system ({@code AbilitySystemComponent.damage}).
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
     * The blow a body with no ability system is about to die of when it came with no hit — the last of its health
     * written by an effect ({@code PlainBodyTarget.writeBase}) — so its killer is told what the kill took.
     */
    public static void recordPlainBlow(DamageSource source, float blow) {
        plainBlowSource = new WeakReference<>(source);
        plainBlow = blow;
    }

    /**
     * How much of {@code rule} a body has — its ability system's dial, on whichever side asks; Minecraft's whole for a
     * body with none. What the client's hurt sound is scaled by ({@link VanillaRule#HURT_SOUND}).
     */
    public static float factor(@Nullable Entity body, VanillaRule rule) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system == null ? rule.defaultValue() : Math.max(0f, system.vanillaFactor(rule));
    }

    /**
     * Whether {@code source} goes past the body's own say on its hits — the void, {@code /kill}: what Minecraft lets
     * through creative mode ({@code bypasses_invulnerability}) is let past {@code state.invulnerable},
     * {@code es:damage_taken}, {@code es:vanilla_damage_taken} and the Incoming Damage Effect too, so that nothing a body
     * holds can keep it in the void, or alive through {@code /kill}.
     */
    public static boolean pastTheBodysSay(@Nullable DamageSource source) {
        return source != null && source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    /**
     * A body holding {@code state.invulnerable} takes no hit — Lyra's {@code Gameplay.DamageImmunity}, which its health
     * set reads before the damage lands. Every hit, an effect's included (an effect's damage reaches the body through
     * {@code hurt()} too), except one that goes through invulnerability as Minecraft's own creative mode lets it: the
     * void, {@code /kill}. A body with no ability system holds it from a lasting effect parked on it
     * ({@link BodyTags}). {@link EventPriority#HIGH}: refused before anything is told of it or works its number out.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamageInvulnerable(LivingIncomingDamageEvent event) {
        if (pastTheBodysSay(event.getSource())) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system != null && !system.isAuthority()) {
            return;
        }
        if (BodyTags.has(event.getEntity(), EsGameplayTags.STATE_INVULNERABLE)) {
            event.setCanceled(true);
        }
    }

    /**
     * A player's click, refused on the server when their {@link VanillaRule#MELEE} is at 0: before any of it happens,
     * whatever it would strike — a living body, a boat, a frame, a crystal. Not an effect's gate on a thing
     * ({@link UnlivingTarget.EffectAttack}): the effect is the body's own move, not Minecraft's melee.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlayerMelee(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide()
                && !(event instanceof UnlivingTarget.EffectAttack)
                && !(factor(player, VanillaRule.MELEE) > 0f)) {
            event.setCanceled(true);
        }
    }

    /**
     * Minecraft's own melee scaled by its striker's {@link VanillaRule#MELEE} — a player's click and its sweep, a mob's
     * blow — and refused at 0. Before anything is told of the hit, so On Damage Incoming hears what lands.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingMelee(LivingIncomingDamageEvent event) {
        LivingEntity striker = meleeStriker(event.getSource());
        if (striker == null || striker.level().isClientSide()) {
            return;
        }
        float factor = factor(striker, VanillaRule.MELEE);
        if (!(factor > 0f)) {
            event.setCanceled(true);
        } else if (factor != 1f) {
            event.setAmount(event.getAmount() * factor);
        }
    }

    /** The body whose own melee, Minecraft's, this blow is, or null: a player's click, a mob's blow, a bee's sting. */
    @Nullable
    public static LivingEntity meleeStriker(DamageSource source) {
        LivingEntity striker = VanillaActions.strikerOf(source);
        return striker != null
                        && (source.is(DamageTypes.PLAYER_ATTACK)
                                || source.is(DamageTypes.MOB_ATTACK)
                                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                                || source.is(DamageTypes.STING))
                ? striker
                : null;
    }

    /**
     * Tells the receiving body's graphs before it happens, and lets them refuse or change it.
     *
     * <p>A separate handler from {@link #onIncomingDamage}, at NORMAL priority, so the refusal is decided before the LOW
     * one mitigates a hit about to be cancelled, and a body with no ability system is still told (a hit reaction is not
     * a GAS feature). Before the armour, so a headshot's doubled blow is what the armour works on — for every hit, an
     * effect's included: its formula worked out the raw number and took no armour off — see {@link DamageEvents}.
     */
    @SubscribeEvent
    public static void onIncomingDamageEvents(LivingIncomingDamageEvent event) {
        var incoming = new DamageEvents.Incoming(
                DamageEvents.Info.of(event.getEntity(), event.getSource(), event.getAmount()));
        if (DamageEvents.publishIncoming(incoming)) {
            event.setCanceled(true);
        } else if (incoming.changed()) {
            // never below nothing, as a script's Set Damage is not: a negative blow would heal
            event.setAmount(Math.max(0f, incoming.amount()));
        }
    }

    /**
     * The body's dials on Minecraft's mitigations, for every hit — how much of Minecraft's armour applies is the
     * body's, not the hit's — and {@code es:vanilla_damage_taken} on a hit our own code did not deal, before the armour
     * works on it — not on the void or {@code /kill} ({@link #pastTheBodysSay}). {@link EventPriority#LOW}, so mods
     * that merely adjust the incoming number have spoken first.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageContainer container = event.getContainer();
        AbilitySystemComponent system = AbilitySystems.of(event.getEntity());
        if (system == null || !system.isAuthority()) {
            return;
        }
        scale(container, DamageContainer.Reduction.ARMOR, system, VanillaRule.ARMOR);
        scale(container, DamageContainer.Reduction.ENCHANTMENTS, system, VanillaRule.PROTECTION);
        scale(container, DamageContainer.Reduction.MOB_EFFECTS, system, VanillaRule.RESISTANCE);
        scale(container, DamageContainer.Reduction.ABSORPTION, system, VanillaRule.ABSORPTION);
        container.setPostAttackInvulnerabilityTicks(
                Math.max(0, Math.round(system.vanillaFactor(VanillaRule.HURT_COOLDOWN))));
        if (!(container.getSource() instanceof EsDamageSource) && !pastTheBodysSay(container.getSource())) {
            container.setNewDamage(container.getNewDamage() * system.vanillaFactor(VanillaRule.DAMAGE_TAKEN));
        }
    }

    private static void scale(
            DamageContainer container,
            DamageContainer.Reduction reduction,
            AbilitySystemComponent system,
            VanillaRule rule) {
        container.addModifier(reduction, (c, amount) -> amount * system.vanillaFactor(rule));
    }

    /**
     * What got through the armour, resistance and enchantments, then: × {@code es:damage_taken}, and then the body's
     * Incoming Damage Effect — every hit, before absorption hearts. A body with no ability system has its
     * {@code es:damage_taken} from a lasting effect parked on it, and no incoming effect. Neither has the void or
     * {@code /kill} ({@link #pastTheBodysSay}). {@link EventPriority#LOW}, so a mod's own change to the number is what
     * these work on.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDamagePre(LivingDamageEvent.Pre event) {
        LivingEntity body = event.getEntity();
        if (body.level().isClientSide() || pastTheBodysSay(event.getSource())) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null) {
            if (system.isAuthority()) {
                float taken = event.getNewDamage() * damageTaken(system.attributes());
                event.setNewDamage(system.incomingDamage(event.getSource(), taken));
            }
        } else {
            PlainBodyTarget parked = PlainBodyEffects.of(body);
            if (parked != null) {
                event.setNewDamage(event.getNewDamage() * damageTaken(parked.attributes()));
            }
        }
        // a hit never heals: Minecraft takes a negative number off the health as readily as a positive one
        // (actuallyHurt), and an incoming effect that did not run hands back what it was given
        if (event.getNewDamage() < 0f) {
            event.setNewDamage(0f);
        }
    }

    /** {@code es:damage_taken}, one for a body that has not got it. */
    public static float damageTaken(AttributeContainer attributes) {
        return attributes.has(AttributeSets.DAMAGE_TAKEN) ? attributes.current(AttributeSets.DAMAGE_TAKEN) : 1f;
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
     * kill. And any body's super armour lets go of Minecraft's knockback resistance as it dies, whatever it still holds
     * ({@link VanillaAttributeBridge#holdFirm}; a dead body is not held again).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity body = event.getEntity();
        if (body.level().isClientSide()) {
            return;
        }
        VanillaAttributeBridge.holdFirm(body, false);
        if (AbilitySystems.of(body) != null) {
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
     * Knockback, scaled: 0 is immovable — the opposite of Minecraft's {@code KNOCKBACK_RESISTANCE}, deliberately: every
     * rule in this family reads "how much of it applies to me". Minecraft's own resistance is applied by
     * {@code LivingEntity.knockback} after this event returns, so the two multiply. Not every push comes here — a Punch
     * bow's extra push, a warden's sonic boom do not — which is why super armour is Minecraft's knockback resistance
     * held at 1 ({@link VanillaAttributeBridge#holdFirm}) and not a refusal here.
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
