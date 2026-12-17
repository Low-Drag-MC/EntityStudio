package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.mixin.CreeperAccessor;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The standard rules on a body Minecraft moves and fights for — a vanilla or another mod's mob, a player — read as
 * they are read on a character: holding {@code state.movement_stopped} it does not walk, and with {@code ability.attack}
 * blocked it does not strike.
 *
 * <p>What such a body does of its own accord counts as {@link #ACTIONS}: a zombie's swing, a skeleton's arrow, a
 * creeper's fuse, an evoker's fangs, a player's left click. An item held in use counts by what it is ({@link
 * #actionOf}): a bow, a crossbow or a trident drawn is an attack, a shield raised a block, food and the rest nothing.
 * So whatever blocks or cancels attacks reaches it — the built-in crowd control, {@code es:disarm} and a mod's own
 * alike, with no rule per kind of control — and silence, which blocks skills only, leaves it alone as it leaves a
 * character's.
 *
 * <p>Where each half bites:
 *
 * <ul>
 *   <li>a mob held still (both) skips its whole AI step ({@code MobMixin}) — goals and brains alike, which is how
 *       Minecraft's own ravager is stunned; one that may not move only keeps its navigation and controls still, so it
 *       turns and strikes what is in reach; one that may not attack walks on, its fuse burning back
 *       ({@link #holdBack}), no bow drawn ({@link #onItemUseStart}), nothing it lets fly coming into the world
 *       ({@link #onJoin});</li>
 *   <li>a player who may not move has their movement keys emptied on their client, the side that moves them
 *       ({@code ControlledPlayerInput}); their clicks are held back there and refused again on the server
 *       ({@code ControlledHands});</li>
 *   <li>no body that may not move is carried off by a teleport of Minecraft's own — a pearl, a chorus fruit, an
 *       enderman's blink ({@link #onTeleport}); and what slips past all of it — a strike made from a mob's own tick, a
 *       client that did not listen — is refused as it lands ({@link #onIncomingDamage}).</li>
 * </ul>
 *
 * <p>Cancelling is interrupting ({@link #cancel}): a creeper's fuse goes back to the start, a bow being drawn is let
 * down — as a character's ability, cancelled, starts again from nothing.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaActions {

    /** What everything a vanilla body does counts as, for a block or a cancel to match. */
    public static final GameplayTagContainer ACTIONS = GameplayTagContainer.of(EsGameplayTags.ABILITY_ATTACK);

    /** What a shield raised counts as. */
    public static final GameplayTagContainer GUARD = GameplayTagContainer.of(EsGameplayTags.ABILITY_BLOCK);

    private VanillaActions() {}

    /** Whether {@code body} is holding {@code state.movement_stopped}, whichever kind of body it is. */
    public static boolean movementStopped(@Nullable Entity body) {
        return BodyTags.has(body, EsGameplayTags.STATE_MOVEMENT_STOPPED);
    }

    /**
     * Whether {@code body}'s attacks are blocked: by its ability system's blocks — an effect's and a running
     * ability's — or, for a body with none, by the effects parked on it.
     */
    public static boolean attackBlocked(@Nullable Entity body) {
        return blocked(body, ACTIONS);
    }

    /** Whether abilities matching {@code tags} are blocked on {@code body}, whichever kind of body it is. */
    public static boolean blocked(@Nullable Entity body, GameplayTagContainer tags) {
        if (body == null) {
            return false;
        }
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null) {
            return system.areAbilityTagsBlocked(tags);
        }
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        return parked != null && parked.areAbilityTagsBlocked(tags);
    }

    /** Neither moving nor attacking: a mob's whole AI step goes, a player's hands do nothing. */
    public static boolean heldStill(@Nullable Entity body) {
        return held(body) == (MOVEMENT_STOPPED | ATTACK_BLOCKED);
    }

    /** {@link #held}: holding {@code state.movement_stopped}. */
    public static final int MOVEMENT_STOPPED = 1;

    /** {@link #held}: {@code ability.attack} blocked. */
    public static final int ATTACK_BLOCKED = 2;

    /**
     * Both halves at once — {@link #MOVEMENT_STOPPED} and {@link #ATTACK_BLOCKED} — with one look for the body's
     * ability system: what every mob asks every tick.
     */
    public static int held(@Nullable Entity body) {
        if (body == null) {
            return 0;
        }
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null) {
            return (system.hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED) ? MOVEMENT_STOPPED : 0)
                    | (system.areAbilityTagsBlocked(ACTIONS) ? ATTACK_BLOCKED : 0);
        }
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        if (parked == null) {
            return 0;
        }
        return (parked.ownedTags().hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED) ? MOVEMENT_STOPPED : 0)
                | (parked.areAbilityTagsBlocked(ACTIONS) ? ATTACK_BLOCKED : 0);
    }

    /**
     * What using {@code stack} counts as, by how it is used: a bow, a crossbow or a trident drawn is an attack
     * ({@link #ACTIONS}), a shield raised a block ({@link #GUARD}); food, a drink, a spyglass, a horn or a brush is
     * none — only a body held still is kept from those.
     */
    @Nullable
    public static GameplayTagContainer actionOf(ItemStack stack) {
        return switch (stack.getUseAnimation()) {
            case BOW, CROSSBOW, SPEAR -> ACTIONS;
            case BLOCK -> GUARD;
            default -> null;
        };
    }

    /** Whether {@code body} may use {@code stack} now: not held still, and what the use counts as not blocked. */
    public static boolean mayUse(LivingEntity body, ItemStack stack) {
        if (heldStill(body)) {
            return false;
        }
        GameplayTagContainer action = actionOf(stack);
        return action == null || !blocked(body, action);
    }

    /**
     * Each tick a mob may not attack — its AI step skipped for being held still, or run on for a body that may still
     * move: a creeper's fuse burns back rather than on. It runs in the creeper's own tick, set going by a goal; left as
     * it was, it would burn down under a stun, and a disarmed creeper's goal lights it again each tick. One lit by
     * flint and steel is Minecraft's to burn: it lights itself again every tick.
     */
    public static void holdBack(Mob mob) {
        if (mob instanceof Creeper creeper) {
            creeper.setSwellDir(-1);
        }
    }

    /**
     * An effect cancelling abilities matching {@code tags} (and not {@code except}) on {@code body}: what it is doing
     * that matches is interrupted — the fuse back to nothing, the bow let down, the shield lowered. On the server: a
     * player's client follows the item use it is told has stopped.
     *
     * @return 1 when something was interrupted, else 0
     */
    public static int cancel(
            @Nullable Entity body, @Nullable GameplayTagContainer tags, @Nullable GameplayTagContainer except) {
        if (!(body instanceof LivingEntity living) || living.level().isClientSide()) {
            return 0;
        }
        boolean interrupted = false;
        if (living.isUsingItem() && matches(actionOf(living.getUseItem()), tags, except)) {
            living.stopUsingItem();
            interrupted = true;
        }
        if (living instanceof Creeper creeper
                && creeper instanceof CreeperAccessor fuse
                && fuse.entitystudio$swell() > 0
                && matches(ACTIONS, tags, except)) {
            fuse.entitystudio$setSwell(0);
            fuse.entitystudio$setOldSwell(0);
            creeper.setSwellDir(-1);
            interrupted = true;
        }
        return interrupted ? 1 : 0;
    }

    private static boolean matches(
            @Nullable GameplayTagContainer action,
            @Nullable GameplayTagContainer tags,
            @Nullable GameplayTagContainer except) {
        return action != null && action.hasAny(tags) && !action.hasAny(except);
    }

    /**
     * An item use that may not start does not: a bow is not drawn, a shield not raised, and for a body held still
     * nothing is eaten either. On both sides, for any body: a player's own client knows when its ability system
     * replicates the tags, and the server refuses for one that does not.
     */
    @SubscribeEvent
    public static void onItemUseStart(LivingEntityUseItemEvent.Start event) {
        if (!mayUse(event.getEntity(), event.getItem())) {
            event.setCanceled(true);
        }
    }

    /**
     * A body that may not move is not carried off by a teleport of Minecraft's own (an ender pearl landing, a chorus
     * fruit eaten, an enderman's or a shulker's blink) nor by another mod's that asks the same — a command's still
     * moves it. A pearl that lands is spent; a rider it would have carried off is already down.
     */
    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent event) {
        if (!(event instanceof EntityTeleportEvent.TeleportCommand)
                && !(event instanceof EntityTeleportEvent.SpreadPlayersCommand)
                && movementStopped(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /**
     * What a mob whose attacks are blocked lets loose, naming itself its owner — an arrow, a fireball, a trident, a
     * potion thrown, a shulker's bullet, an evoker's fangs or vex, a cloud of breath — does not come into the world:
     * it is the mob's attack, whatever goal or brain made it. A drop is not an attack. A mob's only: a player's attacks
     * are the clicks and the draws held back as they start ({@code ControlledHands}), and what a character spawns is
     * our own prefab, not an entity of these kinds.
     */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk()
                || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof TraceableEntity owned)
                || owned instanceof ItemEntity) {
            return;
        }
        if (owned.getOwner() instanceof Mob owner && attackBlocked(owner)) {
            event.setCanceled(true);
        }
    }

    /**
     * A blow struck by a body whose attacks are blocked does not land — what the AI step and the client cannot stop:
     * a strike made in a mob's own tick (a slime's touch, a guardian's beam, a warden's boom, another mod's boss), a
     * player whose client did not hold the click back. Struck by the body itself only: an arrow it loosed before, a
     * poison it put on, thorns answering a blow, our own hits are not its attack. Nor is an explosion: once a fuse is
     * lit it is Minecraft's to finish — a creeper lit with flint and steel, a wither coming into the world — and a
     * creeper's own fuse is kept from ever burning down ({@link #holdBack}).
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (source instanceof EsDamageSource
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || source.is(DamageTypes.THORNS)
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || !(source.getEntity() instanceof LivingEntity striker)
                || source.getDirectEntity() != striker
                || striker.level().isClientSide()) {
            return;
        }
        if (attackBlocked(striker)) {
            event.setCanceled(true);
        }
    }
}
