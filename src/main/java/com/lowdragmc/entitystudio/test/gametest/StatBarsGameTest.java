package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.BarLooks;
import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.BarPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDLayer;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What the bars read off a body (doc 87 §14, §15): the bars it has, and none it has not; the rows they are drawn in. */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class StatBarsGameTest {

    private static final float EPS = 1e-4f;
    /** A UI other than the default, named and never looked up. */
    private static final String OTHER_UI = "estest:other_bars";
    /** An execution taking four food. */
    private static final String STARVE = "estest:bars_starve";

    private StatBarsGameTest() {}

    private static Zombie still(GameTestHelper helper, BlockPos at) {
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, at);
        zombie.setNoAi(true);
        return zombie;
    }

    private static boolean reads(StatBar bar, Entity body, float value, float max, float extra) {
        float[] into = new float[3];
        return bar.reader().read(body, AbilitySystems.of(body), into)
                && Math.abs(into[0] - value) < EPS
                && Math.abs(into[1] - max) < EPS
                && Math.abs(into[2] - extra) < EPS;
    }

    private static boolean has(StatBar bar, Entity body) {
        return bar.reader().read(body, AbilitySystems.of(body), new float[3]);
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new GameTestAssertException(what);
        }
    }

    private static void checkEq(float expected, float actual, String what) {
        check(Math.abs(expected - actual) < EPS, what + ": expected " + expected + ", was " + actual);
    }

    /**
     * A vanilla mob with no ability system has its own health as its health bar, absorption on top, and none of the
     * others; one with an ability system that holds stamina has a stamina bar too, read off it, and still no mana,
     * poise or hunger — and its health bar is its living health, which moves the moment the health does.
     */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void aBodyHasTheBarsItHasTheNumbersFor(GameTestHelper helper) {
        buildFloor(helper);
        Zombie plain = still(helper, new BlockPos(1, 2, 1));
        plain.setHealth(7f);
        // absorption is capped by its own ceiling, 0 unless an effect raised it
        plain.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(4.0);
        plain.setAbsorptionAmount(3f);
        check(
                reads(StatBars.HEALTH, plain, 7f, 20f, 3f),
                "a plain zombie's health bar is its own health, absorption on top");
        check(
                !has(StatBars.STAMINA, plain)
                        && !has(StatBars.MANA, plain)
                        && !has(StatBars.POISE, plain)
                        && !has(StatBars.FOOD, plain),
                "and it has no other bar");

        Zombie held = still(helper, new BlockPos(3, 2, 1));
        giveBlueprintUnresolved(held, montageSlotBlueprint("idle"), clipLibrary(ref -> null, ref -> null), root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(
                    AttributeSets.VITALS,
                    AttributeSets.COMBAT,
                    AttributeSets.VANILLA,
                    AttributeSets.STAMINA_SET,
                    AttributeSets.HUNGER_SET));
            root.addComponent(system);
        });
        helper.succeedWhen(() -> {
            AbilitySystemComponent system = AbilitySystems.of(held);
            check(system != null && system.attributes().has(AttributeSets.STAMINA), "the stamina set is on");
            check(reads(StatBars.STAMINA, held, 20f, 20f, 0f), "its stamina bar is its stamina over its ceiling");
            check(
                    reads(StatBars.FOOD, held, 20f, 20f, 5f),
                    "⭐ not a player: its hunger bar is its hunger set, saturation on top");
            check(!has(StatBars.MANA, held) && !has(StatBars.POISE, held), "no mana or poise set, no bar");
            held.setHealth(5f);
            check(reads(StatBars.HEALTH, held, 5f, 20f, 0f), "its health bar follows its health at once");
            check(StatBars.get("es:no_such_bar") == null, "a bar nobody registered is none");
        });
    }

    /**
     * A player's hunger and saturation are es:food and es:saturation, both ways: Minecraft's side moved, ours follows by
     * the next tick; ours written, Minecraft's is at once — its whole points, ours keeping the fraction, no more than 20,
     * and saturation never above it. Its hunger bar reads
     * Minecraft's, saturation on top.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void aPlayersHungerIsItsFoodLevelBothWays(GameTestHelper helper) {
        ResourceLocation body = ResourceLocation.fromNamespaceAndPath("estest", "bars_hunger_body");
        Prefabs.unregister(body);
        Prefabs.register(body, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AbilitySystemComponent())
                    .setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.HUNGER_SET));
            return root;
        });
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            check(
                    reads(StatBars.FOOD, player, 20f, 20f, 5f),
                    "with no ability system, Minecraft's own: 20, saturation 5");
            IESEntity.of(player).addESMount(new ESMount(ESMount.BODY, body, ESMountFlags.SKIN));
            player.getFoodData().setFoodLevel(17);
            ESLevelRuntime.tick(player);
            ESLevelRuntime.tick(player);
            AbilitySystemComponent system = AbilitySystems.of(player);
            check(system != null && system.attributes().has(AttributeSets.FOOD), "the hunger set is on");
            checkEq(17f, system.attributes().base(AttributeSets.FOOD), "⭐ its food level from the start, not 20");
            checkEq(5f, system.attributes().base(AttributeSets.SATURATION), "and its saturation");
            checkEq(20f, system.attribute(AttributeSets.MAX_FOOD), "the ceiling, Minecraft's");

            FoodData food = player.getFoodData();
            food.setFoodLevel(13);
            food.setSaturation(2.5f);
            ESLevelRuntime.tick(player);
            checkEq(13f, system.attributes().base(AttributeSets.FOOD), "⭐ Minecraft's food level moved: ours follows");
            checkEq(2.5f, system.attributes().base(AttributeSets.SATURATION), "⭐ and its saturation");

            system.writeBase(AttributeSets.FOOD, 6.5f);
            check(
                    food.getFoodLevel() == 6,
                    "⭐ ours written: Minecraft's at once, its whole points (" + food.getFoodLevel() + ")");
            ESLevelRuntime.tick(player);
            checkEq(6.5f, system.attributes().base(AttributeSets.FOOD), "⭐ ours keeps its fraction, a tick later too");
            system.writeBase(AttributeSets.FOOD, system.attributes().base(AttributeSets.FOOD) - 0.5f);
            system.writeBase(AttributeSets.FOOD, system.attributes().base(AttributeSets.FOOD) - 0.5f);
            check(food.getFoodLevel() == 5, "⭐ half a point taken twice is a point (" + food.getFoodLevel() + ")");
            system.writeBase(AttributeSets.SATURATION, 30f);
            checkEq(5f, food.getSaturationLevel(), "⭐ saturation no higher than the food level");
            checkEq(5f, system.attributes().base(AttributeSets.SATURATION), "ours too");
            system.writeBase(AttributeSets.MAX_FOOD, 30f);
            system.writeBase(AttributeSets.FOOD, 25f);
            check(food.getFoodLevel() == 20, "⭐ never above Minecraft's 20 (" + food.getFoodLevel() + ")");
            checkEq(20f, system.attributes().base(AttributeSets.FOOD), "and ours brought back to it");
            system.writeBase(AttributeSets.MAX_FOOD, 20f);
            system.writeBase(AttributeSets.FOOD, 3f);
            checkEq(3f, food.getSaturationLevel(), "⭐ a lower food level takes saturation down with it");
            checkEq(3f, system.attributes().base(AttributeSets.SATURATION), "ours too");
            ESLevelRuntime.tick(player);
            check(food.getFoodLevel() == 3, "and a tick later nothing has moved back");
            check(reads(StatBars.FOOD, player, 3f, 20f, 3f), "⭐ its hunger bar: 3 of 20, saturation 3 on top");
        } finally {
            IESEntity.of(player).removeESMount(ESMount.BODY);
            ESLevelRuntime.tick(player);
            Prefabs.unregister(body);
        }
        helper.succeed();
    }

    /**
     * Any write of a player's es:food or es:saturation is Minecraft's at once, not only one through {@code writeBase}: a
     * write straight into the base, as a mod makes; an execution's output; a lowered ceiling pulling food down. Each
     * stays a tick later, where the next tick used to take Minecraft's back over it.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void everyWriteOfAPlayersHungerIsMinecraftsAtOnce(GameTestHelper helper) {
        ResourceLocation body = ResourceLocation.fromNamespaceAndPath("estest", "bars_hunger_write_body");
        Prefabs.unregister(body);
        Prefabs.register(body, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AbilitySystemComponent())
                    .setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.HUNGER_SET));
            return root;
        });
        Executions.register(STARVE, (context, output) -> output.add(AttributeSets.FOOD, -4f));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            IESEntity.of(player).addESMount(new ESMount(ESMount.BODY, body, ESMountFlags.SKIN));
            ESLevelRuntime.tick(player);
            ESLevelRuntime.tick(player);
            AbilitySystemComponent system = AbilitySystems.of(player);
            check(system != null && system.attributes().has(AttributeSets.FOOD), "the hunger set is on");
            FoodData food = player.getFoodData();
            food.setSaturation(8f);
            ESLevelRuntime.tick(player);
            checkEq(8f, system.attributes().base(AttributeSets.SATURATION), "saturation 8 to start from");

            system.attributes().setBase(AttributeSets.FOOD, 9.5f);
            check(
                    food.getFoodLevel() == 9,
                    "⭐ straight into the base: Minecraft's at once (" + food.getFoodLevel() + ")");
            ESLevelRuntime.tick(player);
            checkEq(9.5f, system.attributes().base(AttributeSets.FOOD), "⭐ and a tick later ours is still its own");

            system.applyEffectToSelf(EffectDef.builder("estest:bars_starve_effect")
                    .execution(STARVE)
                    .build());
            check(food.getFoodLevel() == 5, "⭐ an execution's: Minecraft's at once (" + food.getFoodLevel() + ")");
            checkEq(5f, food.getSaturationLevel(), "saturation under the lower food level");
            ESLevelRuntime.tick(player);
            checkEq(5.5f, system.attributes().base(AttributeSets.FOOD), "⭐ and a tick later ours is still its own");

            system.writeBase(AttributeSets.MAX_FOOD, 3f);
            checkEq(3f, system.attributes().base(AttributeSets.FOOD), "a lowered ceiling pulls ours down");
            check(food.getFoodLevel() == 3, "⭐ and Minecraft's with it, at once (" + food.getFoodLevel() + ")");
            ESLevelRuntime.tick(player);
            check(food.getFoodLevel() == 3, "and a tick later nothing has moved back");
            checkEq(3f, system.attributes().base(AttributeSets.FOOD), "ours neither");

            food.setFoodLevel(10);
            ESLevelRuntime.tick(player);
            checkEq(3f, system.attributes().base(AttributeSets.FOOD), "eating over the ceiling: ours held at it");
            check(
                    food.getFoodLevel() == 3,
                    "⭐ and Minecraft's held with it, which has no ceiling of its own (" + food.getFoodLevel() + ")");

            system.attributes().setBase(AttributeSets.SATURATION, 1.5f);
            checkEq(1.5f, food.getSaturationLevel(), "⭐ saturation straight into the base: Minecraft's at once");
            system.attributes().setBase(AttributeSets.SATURATION, 50f);
            checkEq(3f, food.getSaturationLevel(), "⭐ and under the food level");

            system.writeBase(AttributeSets.MAX_FOOD, 30f);
            system.attributes().setBase(AttributeSets.FOOD, 25f);
            check(food.getFoodLevel() == 20, "⭐ a ceiling over 20: Minecraft's 20 (" + food.getFoodLevel() + ")");
            checkEq(20f, system.attributes().base(AttributeSets.FOOD), "⭐ and ours with it");

            system.attributes().setBase(AttributeSets.FOOD, Float.NaN);
            system.attributes().setBase(AttributeSets.SATURATION, Float.NaN);
            check(food.getFoodLevel() == 20, "⭐ a NaN is not Minecraft's (" + food.getFoodLevel() + ")");
            checkEq(3f, food.getSaturationLevel(), "⭐ nor for saturation");
            ESLevelRuntime.tick(player);
            checkEq(20f, system.attributes().base(AttributeSets.FOOD), "⭐ a tick later ours is Minecraft's again");
            checkEq(3f, system.attributes().base(AttributeSets.SATURATION), "saturation too");
            system.writeBase(AttributeSets.FOOD, Float.NaN);
            checkEq(20f, system.attributes().base(AttributeSets.FOOD), "⭐ through writeBase: Minecraft's at once");
        } finally {
            IESEntity.of(player).removeESMount(ESMount.BODY);
            ESLevelRuntime.tick(player);
            Prefabs.unregister(body);
        }
        helper.succeed();
    }

    /**
     * A level whose food ceiling is lower pulls the player's food down with it, and Minecraft's food at once: the
     * level's own numbers are not writes, what they move is.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void aLevelLoweringTheFoodCeilingLowersMinecraftsFood(GameTestHelper helper) {
        String levelled = "estest:bars_levelled_hunger";
        AttributeSets.register(AttributeSetDef.of(
                levelled,
                AttributeDef.of(AttributeSets.MAX_FOOD, 20f, 1f, Float.POSITIVE_INFINITY)
                        .withBaseCurve(
                                new ClipCurve(
                                        "level", Interpolation.LINEAR, new float[] {1f, 2f}, new float[] {1f, 0.4f}),
                                false),
                AttributeDef.atLeast(AttributeSets.FOOD, 20f, 0f).withMaxAttribute(AttributeSets.MAX_FOOD),
                AttributeDef.atLeast(AttributeSets.SATURATION, 5f, 0f).withMaxAttribute(AttributeSets.FOOD)));
        ResourceLocation body = ResourceLocation.fromNamespaceAndPath("estest", "bars_levelled_hunger_body");
        Prefabs.unregister(body);
        Prefabs.register(body, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AbilitySystemComponent()).setAttributeSets(List.of(AttributeSets.VITALS, levelled));
            return root;
        });
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            IESEntity.of(player).addESMount(new ESMount(ESMount.BODY, body, ESMountFlags.SKIN));
            ESLevelRuntime.tick(player);
            ESLevelRuntime.tick(player);
            AbilitySystemComponent system = AbilitySystems.of(player);
            check(system != null && system.attributes().has(AttributeSets.FOOD), "the set is on");
            FoodData food = player.getFoodData();
            check(food.getFoodLevel() == 20, "level one: twenty (" + food.getFoodLevel() + ")");

            system.initAttributeSetDefaults(2, false);
            checkEq(8f, system.attributes().base(AttributeSets.MAX_FOOD), "level two's ceiling");
            checkEq(8f, system.attributes().base(AttributeSets.FOOD), "ours pulled under it");
            check(food.getFoodLevel() == 8, "⭐ and Minecraft's at once (" + food.getFoodLevel() + ")");
            ESLevelRuntime.tick(player);
            check(food.getFoodLevel() == 8, "⭐ and a tick later (" + food.getFoodLevel() + ")");
            checkEq(8f, system.attributes().base(AttributeSets.FOOD), "ours too");
        } finally {
            IESEntity.of(player).removeESMount(ESMount.BODY);
            ESLevelRuntime.tick(player);
            Prefabs.unregister(body);
        }
        helper.succeed();
    }

    /**
     * A set given later whose food ceiling is under the player's food pulls it down, and Minecraft's at once: the set's
     * own numbers are not writes, what they move is.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void aSetGivenLaterLoweringTheFoodCeilingLowersMinecraftsFood(GameTestHelper helper) {
        String foodOnly = "estest:bars_food_only";
        AttributeSets.register(AttributeSetDef.of(
                foodOnly,
                AttributeDef.atLeast(AttributeSets.FOOD, 20f, 0f).withMaxAttribute(AttributeSets.MAX_FOOD),
                AttributeDef.atLeast(AttributeSets.SATURATION, 5f, 0f).withMaxAttribute(AttributeSets.FOOD)));
        AttributeSetDef ceiling = AttributeSets.register(AttributeSetDef.of(
                "estest:bars_food_ceiling", AttributeDef.of(AttributeSets.MAX_FOOD, 6f, 1f, Float.POSITIVE_INFINITY)));
        ResourceLocation body = ResourceLocation.fromNamespaceAndPath("estest", "bars_food_only_body");
        Prefabs.unregister(body);
        Prefabs.register(body, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AbilitySystemComponent()).setAttributeSets(List.of(AttributeSets.VITALS, foodOnly));
            return root;
        });
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            IESEntity.of(player).addESMount(new ESMount(ESMount.BODY, body, ESMountFlags.SKIN));
            ESLevelRuntime.tick(player);
            ESLevelRuntime.tick(player);
            AbilitySystemComponent system = AbilitySystems.of(player);
            check(system != null && system.attributes().has(AttributeSets.FOOD), "the set is on");
            FoodData food = player.getFoodData();
            checkEq(20f, system.attributes().base(AttributeSets.FOOD), "twenty, as Minecraft's");

            system.grantAttributeSet(ceiling);
            checkEq(6f, system.attributes().base(AttributeSets.FOOD), "ours pulled under the ceiling given");
            check(food.getFoodLevel() == 6, "⭐ and Minecraft's at once (" + food.getFoodLevel() + ")");
            ESLevelRuntime.tick(player);
            check(food.getFoodLevel() == 6, "⭐ and a tick later (" + food.getFoodLevel() + ")");
        } finally {
            IESEntity.of(player).removeESMount(ESMount.BODY);
            ESLevelRuntime.tick(player);
            Prefabs.unregister(body);
        }
        helper.succeed();
    }

    /**
     * The HUD prefab is a plain HUD showing the built-in columns, under vanilla's HUD with its hearts and food hidden;
     * the world one a World Bars in the built-in plain bars.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void theBuiltInBarPrefabsShowTheBuiltInBars(GameTestHelper helper) {
        var huds = Prefabs.instantiate(BarPrefabs.HUD)
                .getComponentsInChildren(HUDComponent.class, new ArrayList<HUDComponent>());
        var worlds = Prefabs.instantiate(BarPrefabs.WORLD)
                .getComponentsInChildren(WorldBarsComponent.class, new ArrayList<WorldBarsComponent>());
        check(huds.size() == 1 && worlds.size() == 1, "one component each");
        HUDComponent hud = huds.getFirst();
        check(BarTemplates.HUD_COLUMNS.equals(hud.template().ref()), "⭐ the HUD shows the built-in columns");
        check(hud.layer() == HUDLayer.BELOW_VANILLA, "⭐ under vanilla's HUD, so its armour stands on the bars");
        check(
                hud.isGuiLayerHidden("minecraft:player_health") && hud.isGuiLayerHidden("minecraft:food_level"),
                "⭐ vanilla's hearts and food hidden");
        check(
                BarTemplates.WORLD_PLAIN.equals(worlds.getFirst().template().ref()),
                "the world's are the built-in plain bars");
        helper.succeed();
    }

    /**
     * A stat bar element is an element of LDLib2's registry, here on a server too, and every field of it comes back
     * from a save; a look or a bar nobody registered is kept as it was named.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void aStatBarElementKeepsItsSettings(GameTestHelper helper) {
        StatBarElement element = new StatBarElement()
                .setBar("estest:a_mods_bar")
                .setLook("estest:a_mods_look")
                .setNumbers(true)
                .setHideWhenFull(true)
                .setMirrored(true)
                .setVanillaColumn(StatBarElement.VanillaColumn.RIGHT);
        check(element.isLDLRegister(), "⭐ registered as a UI element");
        var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Tag saved = UIElement.CODEC.encodeStart(ops, element).getOrThrow();
        UIElement read = UIElement.CODEC.parse(ops, saved).getOrThrow();
        check(read instanceof StatBarElement, "⭐ read back as a stat bar, not a plain element: " + read);
        StatBarElement back = (StatBarElement) read;
        check("estest:a_mods_bar".equals(back.bar()), "the bar");
        check("estest:a_mods_look".equals(back.look()), "the look");
        check(back.showsNumbers() && back.hidesWhenFull() && back.isMirrored(), "the switches");
        check(back.vanillaColumn() == StatBarElement.VanillaColumn.RIGHT, "the column");

        StatBarElement plain = new StatBarElement();
        check(
                StatBars.HEALTH.id().equals(plain.bar()) && BarLooks.BAR.equals(plain.look()),
                "a new one: health, a bar");
        check(plain.setBar("").bar().equals(StatBars.HEALTH.id()), "no bar is health");
        helper.succeed();
    }

    /** Every setting of World Bars comes back from a save. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void worldBarsKeepsItsSettings(GameTestHelper helper) {
        WorldBarsComponent world = new WorldBarsComponent();
        world.setShown(false);
        world.setTemplate(AssetRef.of(OTHER_UI));
        world.setShowName(true);
        world.setHeight(2.5f);
        WorldBarsComponent back = (WorldBarsComponent) reload(world);
        check(!back.shown(), "not shown");
        check(OTHER_UI.equals(back.template().ref()), "⭐ the UI");
        check(back.showsName(), "the name shown");
        check(back.height() == 2.5f, "the height");
        helper.succeed();
    }

    private static ESComponent reload(ESComponent component) {
        ESComponent back = ESComponents.create(component.type());
        check(back != null, component.type() + " is registered");
        back.deserialize(component.serialize());
        return back;
    }
}
