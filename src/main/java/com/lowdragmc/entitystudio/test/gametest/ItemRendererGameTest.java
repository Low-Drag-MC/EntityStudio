package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemDisplay;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Where an inventory renderer's stack comes from: the half of the feature that is not a picture.
 *
 * <p>GameTests rather than JUnit for a harder reason than usual: {@code ItemStack.EMPTY} cannot even be named in a
 * plain JUnit JVM (see {@code ESComponent}), and the answers here come from a real {@code LivingEntity} and a real
 * capability lookup. What is worth pinning is the two addressing schemes agreeing with the entity, and the boundaries
 * between them.
 *
 * <p>The picture is pinned separately, by the {@code es_item_render} scenario.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ItemRendererGameTest {

    private ItemRendererGameTest() {}

    private static InventoryRendererComponent reading(EntityItemSlot slot, int containerSlot) {
        InventoryRendererComponent renderer = new InventoryRendererComponent();
        renderer.setSlot(slot);
        renderer.setContainerSlot(containerSlot);
        return renderer;
    }

    /**
     * The equipment slots read what the entity is wearing, including on a mob.
     *
     * <p>And the index means something different there, which is why the named slots exist. The container assertion
     * below started life as "a mob exposes no container" and failed: NeoForge registers a fallback handler for every
     * living entity, so a zombie has one, six slots of hands and armour, nothing like the forty-one a player has.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void equipmentSlotsReadWhatTheEntityWears(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, sword);
        zombie.setItemSlot(EquipmentSlot.HEAD, helmet);

        assertTrue(
                helper,
                "the main hand is the sword",
                ItemStack.matches(sword, reading(EntityItemSlot.MAIN_HAND, 0).stackFor(zombie)));
        assertTrue(
                helper,
                "the head is the helmet",
                ItemStack.matches(helmet, reading(EntityItemSlot.HEAD, 0).stackFor(zombie)));
        assertTrue(
                helper,
                "and an empty slot is empty",
                reading(EntityItemSlot.OFF_HAND, 0).stackFor(zombie).isEmpty());

        assertTrue(
                helper,
                "a mob's container slot 0 is its main hand",
                ItemStack.matches(sword, reading(EntityItemSlot.CONTAINER, 0).stackFor(zombie)));
        assertTrue(
                helper,
                "and slot 5 its head — six slots, not forty-one",
                ItemStack.matches(helmet, reading(EntityItemSlot.CONTAINER, 5).stackFor(zombie)));
        assertTrue(
                helper,
                "past which there is nothing",
                reading(EntityItemSlot.CONTAINER, 6).stackFor(zombie).isEmpty());
        helper.succeed();
    }

    /**
     * {@link EntityItemSlot#CONTAINER} indexes the entity's own inventory, through the NeoForge capability: for a
     * player, the 41 slots {@code PlayerInvWrapper} exposes.
     *
     * <p>Slot 40 is asserted as well as slot 5 because the two come from different wrappers inside the combined one,
     * and an off-by-one in how they are chained would still answer correctly for everything in the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void containerSlotIndexesTheEntityInventory(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        try {
            ItemStack backpack = new ItemStack(Items.GOLDEN_APPLE, 3);
            ItemStack offhand = new ItemStack(Items.SHIELD);
            player.getInventory().setItem(5, backpack);
            player.getInventory().offhand.set(0, offhand);

            assertTrue(
                    helper,
                    "slot 5 is the backpack stack",
                    ItemStack.matches(
                            backpack, reading(EntityItemSlot.CONTAINER, 5).stackFor(player)));
            assertTrue(
                    helper,
                    "slot 40 is the off hand",
                    ItemStack.matches(
                            offhand, reading(EntityItemSlot.CONTAINER, 40).stackFor(player)));
            assertTrue(
                    helper,
                    "and the off-hand equipment slot agrees with it",
                    ItemStack.matches(
                            offhand, reading(EntityItemSlot.OFF_HAND, 0).stackFor(player)));
            assertTrue(
                    helper,
                    "an empty slot is empty",
                    reading(EntityItemSlot.CONTAINER, 6).stackFor(player).isEmpty());
            assertTrue(
                    helper,
                    "and an index nothing has is empty too",
                    reading(EntityItemSlot.CONTAINER, 999).stackFor(player).isEmpty());
            // Clamped on the way in, not merely tolerated on the way out: both draw nothing, so the clamp is invisible
            // from the picture, but it is what keeps a typo out of the saved prefab.
            InventoryRendererComponent clamped = reading(EntityItemSlot.CONTAINER, -3);
            assertEq(helper, "a negative index is clamped when it is set", 0, clamped.containerSlot());
            assertTrue(helper, "and reads empty", clamped.stackFor(player).isEmpty());
            assertTrue(
                    helper,
                    "the slot itself refuses a negative index",
                    EntityItemSlot.CONTAINER.from(player, -1).isEmpty());
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A container entity with a real inventory behind it, and the index that is past its end.
     *
     * <p>Without this test, deleting the bounds check in {@link EntityItemSlot} went unnoticed: a player and a mob are
     * both backed by {@code CombinedInvWrapper}, which answers EMPTY for an out-of-range index, while a chest
     * minecart's {@code InvWrapper} indexes a list and throws out of a draw.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anIndexPastTheEndOfARealContainerIsEmptyRatherThanAThrow(GameTestHelper helper) {
        var minecart = helper.spawn(EntityType.CHEST_MINECART, 1, 2, 1);
        ItemStack stored = new ItemStack(Items.GOLDEN_APPLE, 7);
        minecart.setItem(3, stored);

        assertTrue(
                helper,
                "slot 3 is what was put there",
                ItemStack.matches(stored, reading(EntityItemSlot.CONTAINER, 3).stackFor(minecart)));
        assertTrue(
                helper,
                "and an index past its twenty-seven is empty, not a crash",
                reading(EntityItemSlot.CONTAINER, 999).stackFor(minecart).isEmpty());
        assertTrue(
                helper,
                "a minecart wears nothing either",
                reading(EntityItemSlot.HEAD, 0).stackFor(minecart).isEmpty());
        helper.succeed();
    }

    /** No host: the editor before its substitution, and a tree that is nowhere. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withoutAHostEverySlotIsEmpty(GameTestHelper helper) {
        for (EntityItemSlot slot : EntityItemSlot.values()) {
            assertTrue(
                    helper,
                    slot.getSerializedName() + " is empty with no host",
                    reading(slot, 0).stackFor(null).isEmpty());
        }
        // an entity that is not a living one cannot wear anything, and has no inventory either
        var arrow = helper.spawn(EntityType.ARROW, 1, 2, 1);
        assertTrue(
                helper,
                "an arrow wears nothing",
                reading(EntityItemSlot.MAIN_HAND, 0).stackFor(arrow).isEmpty());
        assertTrue(
                helper,
                "and holds nothing",
                reading(EntityItemSlot.CONTAINER, 0).stackFor(arrow).isEmpty());
        helper.succeed();
    }

    /**
     * Every constant maps to the vanilla slot its name says, and {@code container} maps to none.
     *
     * <p>The mapping is what a saved prefab means, and getting one pair crossed would show as a helmet on a hand rather
     * than as anything failing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyNamedSlotMapsToItsVanillaSlot(GameTestHelper helper) {
        assertEq(helper, "mainhand", EquipmentSlot.MAINHAND, EntityItemSlot.MAIN_HAND.equipment());
        assertEq(helper, "offhand", EquipmentSlot.OFFHAND, EntityItemSlot.OFF_HAND.equipment());
        assertEq(helper, "head", EquipmentSlot.HEAD, EntityItemSlot.HEAD.equipment());
        assertEq(helper, "chest", EquipmentSlot.CHEST, EntityItemSlot.CHEST.equipment());
        assertEq(helper, "legs", EquipmentSlot.LEGS, EntityItemSlot.LEGS.equipment());
        assertEq(helper, "feet", EquipmentSlot.FEET, EntityItemSlot.FEET.equipment());
        assertEq(helper, "body", EquipmentSlot.BODY, EntityItemSlot.BODY.equipment());
        assertTrue(helper, "container maps to no vanilla slot", EntityItemSlot.CONTAINER.equipment() == null);
        helper.succeed();
    }

    /**
     * A renderer on a model's hand draws what is in that hand, as Minecraft does (doc 67 §6.5): a left-handed body
     * holds its main item in the left hand, so the right hand's renderer reads the off hand. And held, it is drawn as
     * Minecraft draws an item in that hand — the left one through the left-hand transform, which Minecraft mirrors.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandIsReadAndHeldAsTheBodysHandedness(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));

        zombie.setLeftHanded(false);
        assertEq(
                helper,
                "right-handed: the right hand holds the main item",
                Items.IRON_SWORD,
                held(zombie, EntityItemSlot.RIGHT_HAND));
        assertEq(helper, "and the left the off-hand one", Items.SHIELD, held(zombie, EntityItemSlot.LEFT_HAND));
        assertEq(
                helper,
                "the main hand is drawn as held on the right",
                ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                heldContext(zombie, EntityItemSlot.MAIN_HAND));

        zombie.setLeftHanded(true);
        assertEq(
                helper,
                "left-handed: the right hand holds the off-hand item",
                Items.SHIELD,
                held(zombie, EntityItemSlot.RIGHT_HAND));
        assertEq(helper, "and the left the main one", Items.IRON_SWORD, held(zombie, EntityItemSlot.LEFT_HAND));
        assertEq(
                helper,
                "the main hand is drawn as held on the left",
                ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
                heldContext(zombie, EntityItemSlot.MAIN_HAND));
        assertEq(
                helper,
                "a hand by arm is drawn on that arm whoever holds what",
                ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                heldContext(zombie, EntityItemSlot.RIGHT_HAND));
        assertTrue(
                helper,
                "a left-hand context is drawn mirrored",
                ItemDisplay.leftHanded(ItemDisplayContext.THIRD_PERSON_LEFT_HAND)
                        && !ItemDisplay.leftHanded(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND));
        assertEq(
                helper,
                "a slot that is not a hand is drawn as in the right",
                ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                heldContext(zombie, EntityItemSlot.HEAD));
        helper.succeed();
    }

    private static Item held(Entity host, EntityItemSlot slot) {
        return reading(slot, 0).stackFor(host).getItem();
    }

    private static ItemDisplayContext heldContext(Entity host, EntityItemSlot slot) {
        InventoryRendererComponent renderer = reading(slot, 0);
        renderer.setDisplayContext(ItemDisplay.HELD);
        return renderer.displayContextOn(host);
    }
}
