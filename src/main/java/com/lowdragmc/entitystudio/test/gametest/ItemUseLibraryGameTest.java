package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseAnimation;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * What a body is doing with Minecraft's items, read the way its player model would be posed (doc 67 §6.5,
 * {@code ItemUseLibrary}): on a real mob, because the answers are a living entity's own state.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ItemUseLibraryGameTest {

    private ItemUseLibraryGameTest() {}

    /**
     * A bow drawn in the main hand takes both arms, as a player's model does; the off hand's shield is only held. And
     * a left-handed body draws it with the left arm.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrawnBowPosesBothArmsOnTheMainSide(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        assertTrue(helper, "not using anything yet", !ItemUseLibrary.isUsingItem(zombie));
        assertEq(helper, "so no use", ItemUseAnimation.NONE, ItemUseLibrary.getItemUseAnimation(zombie));
        assertEq(
                helper,
                "a bow held, not drawn",
                ItemArmPose.ITEM,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.RIGHT));

        zombie.setLeftHanded(false);
        zombie.startUsingItem(InteractionHand.MAIN_HAND);
        assertTrue(helper, "drawing", ItemUseLibrary.isUsingItem(zombie));
        assertEq(helper, "a bow's use", ItemUseAnimation.BOW, ItemUseLibrary.getItemUseAnimation(zombie));
        assertEq(helper, "with the main arm", HumanoidArm.RIGHT, ItemUseLibrary.getItemUseArm(zombie));
        assertEq(
                helper,
                "the main arm draws",
                ItemArmPose.BOW_AND_ARROW,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.RIGHT));
        assertEq(
                helper,
                "and the shield's arm only holds, the bow taking both",
                ItemArmPose.ITEM,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.LEFT));
        float progress = ItemUseLibrary.getItemUseProgress(zombie);
        assertTrue(helper, "drawn from nothing: " + progress, progress >= 0f && progress < 0.2f);
        zombie.stopUsingItem();

        zombie.setLeftHanded(true);
        zombie.startUsingItem(InteractionHand.MAIN_HAND);
        assertEq(
                helper,
                "left-handed, the left arm draws",
                ItemArmPose.BOW_AND_ARROW,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.LEFT));
        assertEq(helper, "and is the arm in use", HumanoidArm.LEFT, ItemUseLibrary.getItemUseArm(zombie));
        zombie.stopUsingItem();
        helper.succeed();
    }

    /**
     * The two-handed rule, both ways round: a loaded crossbow in the off hand is held up on its own, and a bow drawn in
     * the main hand takes that arm too, so it only holds the crossbow. An off hand holding something that is never
     * posed would read the same with the rule or without it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTwoHandedPoseTakesTheOtherArm(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        zombie.setLeftHanded(false);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, loadedCrossbow());
        assertEq(
                helper,
                "on its own, the off hand's loaded crossbow is held up",
                ItemArmPose.CROSSBOW_HOLD,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.LEFT));
        zombie.startUsingItem(InteractionHand.MAIN_HAND);
        assertEq(
                helper,
                "the bow drawn takes that arm, which only holds the crossbow",
                ItemArmPose.ITEM,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.LEFT));
        assertEq(
                helper,
                "and the drawing arm draws",
                ItemArmPose.BOW_AND_ARROW,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.RIGHT));
        zombie.stopUsingItem();
        helper.succeed();
    }

    /**
     * A bow drawn for a second is drawn by Minecraft's own curve, and keeps being drawn: the progress is read off the
     * ticks the use has run, not off a constant.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBowIsDrawnAlongMinecraftsCurve(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        zombie.startUsingItem(InteractionHand.MAIN_HAND);
        assertEq(helper, "nothing drawn yet", 0f, ItemUseLibrary.getItemUseProgress(zombie));
        helper.runAfterDelay(20, () -> {
            float ticks = ItemUseLibrary.getItemUseTicks(zombie);
            float progress = ItemUseLibrary.getItemUseProgress(zombie);
            // the same arithmetic BowItem.getPowerForTime does on the whole ticks the use has run
            float seconds = ticks / 20f;
            float expected = Math.min(1f, (seconds * seconds + seconds * 2f) / 3f);
            assertTrue(helper, "still drawing after a second", ItemUseLibrary.isUsingItem(zombie));
            assertTrue(helper, "and most of a second has run: " + ticks, ticks >= 15f && ticks <= 21f);
            assertEq(helper, "drawn as Minecraft draws it", expected, progress, 1e-4f);
            assertTrue(helper, "which by then is most of the way: " + progress, progress > 0.6f);
            zombie.stopUsingItem();
            helper.succeed();
        });
    }

    private static ItemStack loadedCrossbow() {
        ItemStack loaded = new ItemStack(Items.CROSSBOW);
        loaded.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        return loaded;
    }

    /** A raised shield is a block on its own arm alone, and a loaded crossbow is held up when not in use. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aShieldBlocksAndALoadedCrossbowIsHeldUp(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        zombie.setLeftHanded(false);
        ItemStack loaded = new ItemStack(Items.CROSSBOW);
        loaded.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        zombie.setItemSlot(EquipmentSlot.MAINHAND, loaded);
        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));

        assertTrue(helper, "the crossbow is loaded", ItemUseLibrary.isCrossbowLoaded(zombie, HumanoidArm.RIGHT));
        assertEq(
                helper, "and held up", ItemArmPose.CROSSBOW_HOLD, ItemUseLibrary.getArmPose(zombie, HumanoidArm.RIGHT));
        assertEq(
                helper,
                "which takes the other arm too",
                ItemArmPose.ITEM,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.LEFT));

        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        zombie.startUsingItem(InteractionHand.OFF_HAND);
        assertEq(helper, "the shield is raised", ItemUseAnimation.BLOCK, ItemUseLibrary.getItemUseAnimation(zombie));
        assertEq(helper, "on its own arm", ItemArmPose.BLOCK, ItemUseLibrary.getArmPose(zombie, HumanoidArm.LEFT));
        assertEq(
                helper,
                "the sword is only held",
                ItemArmPose.ITEM,
                ItemUseLibrary.getArmPose(zombie, HumanoidArm.RIGHT));
        assertEq(helper, "a shield has no end to reach", 0f, ItemUseLibrary.getItemUseProgress(zombie));
        zombie.stopUsingItem();
        helper.succeed();
    }
}
