package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import org.jetbrains.annotations.Nullable;

/**
 * What a body is doing with Minecraft's own items, for its animation to show (doc 67 §6.5): eating, drawing a bow,
 * holding up a shield, swinging, and how each arm holds what is in its hand. A prefab worn as a body replaces the
 * model these used to move, so without them its arms do nothing while the player eats or draws.
 *
 * <p>Everything here is something every client already knows of every body: whether and with which hand it is using
 * an item, and its swing, travel with the entity, so another player sees the same as the one doing it. The attack
 * cooldown is the exception — only the player's own client counts it.
 *
 * <p>Arms rather than hands where a model is concerned: a left-handed body holds its main item in the left hand, as
 * Minecraft draws it.
 */
@ScriptClass(category = "es_items")
public final class ItemUseLibrary {

    private ItemUseLibrary() {}

    /**
     * Whether the body is using an item: eating, drinking, drawing a bow or a crossbow, holding up a shield or a
     * spyglass, and the like.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"eat", "drink", "draw bow", "block", "use item"})
    public static boolean isUsingItem(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor instanceof LivingEntity living && living.isUsingItem();
    }

    /**
     * Which arm holds the item in use; the main arm when nothing is.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"used hand", "use item"})
    public static HumanoidArm getItemUseArm(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (!(actor instanceof LivingEntity living)) {
            return HumanoidArm.RIGHT;
        }
        return armOf(living, living.isUsingItem() ? living.getUsedItemHand() : InteractionHand.MAIN_HAND);
    }

    /**
     * How the item in use is held — eating, drinking, a bow, a raised shield and so on; None when nothing is in use.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"use animation", "eat", "drink", "bow", "block"})
    public static ItemUseAnimation getItemUseAnimation(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (!(actor instanceof LivingEntity living) || !living.isUsingItem()) {
            return ItemUseAnimation.NONE;
        }
        return ItemUseAnimation.of(living.getUseItem().getUseAnimation());
    }

    /**
     * How long the item has been in use, in ticks, smoothly between ticks; 0 when nothing is.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"use time", "use duration", "charge"})
    public static float getItemUseTicks(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (!(actor instanceof LivingEntity living) || !living.isUsingItem()) {
            return 0f;
        }
        // as Minecraft times a drawn bow for its hands: a whole tick behind, plus how far into the next one
        return Math.max(0f, living.getTicksUsingItem() - 1f + partialTicks(living));
    }

    /**
     * How far along the use is, 0 to 1: how far a bow is drawn (Minecraft's own curve for it), a crossbow loaded, food
     * eaten, a potion drunk, a spyglass held to its minute; 0 when nothing is in use, and for what has no end, such as a
     * raised shield.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"bow pull", "draw", "charge", "eat progress"})
    public static float getItemUseProgress(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (!(actor instanceof LivingEntity living) || !living.isUsingItem()) {
            return 0f;
        }
        ItemStack using = living.getUseItem();
        float ticks = getItemUseTicks(actor);
        UseAnim anim = using.getUseAnimation();
        if (anim == UseAnim.BOW) {
            // BowItem.getPowerForTime's curve, on smooth ticks rather than whole ones
            float seconds = ticks / 20f;
            return Math.min(1f, (seconds * seconds + seconds * 2f) / 3f);
        }
        if (anim == UseAnim.CROSSBOW) {
            return Mth.clamp(ticks / CrossbowItem.getChargeDuration(using, living), 0f, 1f);
        }
        int duration = using.getUseDuration(living);
        // a shield's is the hour Minecraft gives what lasts until let go
        return duration <= 0 || duration >= LASTS_UNTIL_LET_GO ? 0f : Mth.clamp(ticks / duration, 0f, 1f);
    }

    /** A use duration this long is one with no end: Minecraft's 72000 for a shield or a bow. */
    private static final int LASTS_UNTIL_LET_GO = 72000;

    /**
     * Whether the body is swinging its arm: an attack, a block hit, an item used with a swing.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"swing", "attack", "punch"})
    public static boolean isSwinging(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor instanceof LivingEntity living && living.swinging;
    }

    /**
     * Which arm is swinging, or was last; the main arm before any swing.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"swing", "attack", "hand"})
    public static HumanoidArm getSwingingArm(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (!(actor instanceof LivingEntity living)) {
            return HumanoidArm.RIGHT;
        }
        return armOf(living, living.swingingArm == null ? InteractionHand.MAIN_HAND : living.swingingArm);
    }

    /**
     * How far through its swing the arm is, 0 to 1, smoothly between ticks: Minecraft's own swing, the one its arm
     * follows; 0 when not swinging.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"swing", "attack", "punch"})
    public static float getSwingProgress(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor instanceof LivingEntity living ? living.getAttackAnim(partialTicks(living)) : 0f;
    }

    /**
     * How charged the next attack is, 0 to 1: a player's attack cooldown, where 1 is a full-strength hit; 1 for any
     * other body. The player's own client and the server count it from each attack; another player's client only
     * sees it restart when that player changes what is in hand.
     *
     * @param actor whose; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"attack cooldown", "attack strength", "charge"})
    public static float getAttackStrength(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor instanceof Player player ? player.getAttackStrengthScale(partialTicks(player)) : 1f;
    }

    /**
     * How an arm holds what is in its hand, by Minecraft's rules for a player: empty, holding, a raised shield, a drawn
     * bow, a loaded crossbow and so on. A pose that takes both arms leaves the other one only holding what it holds.
     * Another mod's item that poses arms its own way reads as Other, or Other Two-Handed, on a client; on a server, as
     * holding.
     *
     * @param actor whose; unwired, this script's own body
     * @param arm   which arm
     */
    @ScriptCallable(
            pure = true,
            keywords = {"arm pose", "hold", "aim bow", "crossbow"})
    public static ItemArmPose getArmPose(@ScriptPin(defaultToSelf = true) @Nullable Entity actor, HumanoidArm arm) {
        if (!(actor instanceof LivingEntity living)) {
            return ItemArmPose.EMPTY;
        }
        HumanoidArm main = living.getMainArm();
        InteractionHand hand = arm == main ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (hand == InteractionHand.OFF_HAND
                && poseOf(living, InteractionHand.MAIN_HAND).twoHanded()) {
            // PlayerRenderer.setModelProperties: the main hand's two-handed pose takes the other arm with it
            return living.getOffhandItem().isEmpty() ? ItemArmPose.EMPTY : ItemArmPose.ITEM;
        }
        return poseOf(living, hand);
    }

    /**
     * Whether the crossbow in an arm's hand is loaded.
     *
     * @param actor whose; unwired, this script's own body
     * @param arm   which arm
     */
    @ScriptCallable(
            pure = true,
            keywords = {"crossbow", "loaded", "charged"})
    public static boolean isCrossbowLoaded(@ScriptPin(defaultToSelf = true) @Nullable Entity actor, HumanoidArm arm) {
        if (!(actor instanceof LivingEntity living)) {
            return false;
        }
        ItemStack held =
                living.getItemInHand(arm == living.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
        return held.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(held);
    }

    /** {@code PlayerRenderer.getArmPose}, without what only a client can ask a modded item. */
    private static ItemArmPose poseOf(LivingEntity living, InteractionHand hand) {
        ItemStack held = living.getItemInHand(hand);
        if (held.isEmpty()) {
            return ItemArmPose.EMPTY;
        }
        if (living.getUsedItemHand() == hand && living.getUseItemRemainingTicks() > 0) {
            switch (held.getUseAnimation()) {
                case BLOCK:
                    return ItemArmPose.BLOCK;
                case BOW:
                    return ItemArmPose.BOW_AND_ARROW;
                case SPEAR:
                    return ItemArmPose.THROW_SPEAR;
                case CROSSBOW:
                    return ItemArmPose.CROSSBOW_CHARGE;
                case SPYGLASS:
                    return ItemArmPose.SPYGLASS;
                case TOOT_HORN:
                    return ItemArmPose.TOOT_HORN;
                case BRUSH:
                    return ItemArmPose.BRUSH;
                default:
                    break;
            }
        } else if (!living.swinging && held.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(held)) {
            return ItemArmPose.CROSSBOW_HOLD;
        }
        // where Minecraft asks the item's own client extension, so a modded two-handed weapon takes both arms
        ItemArmPose modded = ItemArmPose.clientPoseOf(living, hand, held);
        return modded != null ? modded : ItemArmPose.ITEM;
    }

    /**
     * How far into the tick to read what is smoothed between ticks: the frame's on a client, the whole tick on a
     * server — where a single player's client frame would otherwise leak in and make the same check land a tick apart
     * from one run to the next.
     */
    private static float partialTicks(LivingEntity living) {
        return living.level().isClientSide() ? FrameTime.partialTicks() : 1f;
    }

    private static HumanoidArm armOf(LivingEntity living, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND
                ? living.getMainArm()
                : living.getMainArm().getOpposite();
    }
}
