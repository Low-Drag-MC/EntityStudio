package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.BarLooks;
import com.lowdragmc.entitystudio.runtime.combat.BarPresets;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarRow;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarsComponent;
import com.lowdragmc.entitystudio.runtime.combat.HUDPlace;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarRow;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BarPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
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

    /** The two built-in prefabs, one component each, in the default presets. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void theBuiltInBarPrefabsCarryTheirComponents(GameTestHelper helper) {
        var hud = Prefabs.instantiate(BarPrefabs.HUD)
                .getComponentsInChildren(HUDBarsComponent.class, new ArrayList<HUDBarsComponent>());
        var world = Prefabs.instantiate(BarPrefabs.WORLD)
                .getComponentsInChildren(WorldBarsComponent.class, new ArrayList<WorldBarsComponent>());
        check(hud.size() == 1 && world.size() == 1, "one component each");
        check(BarPresets.COLUMNS.equals(hud.getFirst().preset()), "the HUD's rows are the Columns preset");
        check(BarPresets.PLAIN.equals(world.getFirst().preset()), "the world's rows are the Plain preset");
        helper.succeed();
    }

    /**
     * A component's rows are a preset's until one is edited, Custom then; picking a preset fills them anew, with rows of
     * their own — editing one does not change the preset. A row moved to a place its look is not drawn in takes the
     * place's first look.
     */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void rowsArePresetsUntilEdited(GameTestHelper helper) {
        HUDBarsComponent hud = new HUDBarsComponent();
        check(BarPresets.COLUMNS.equals(hud.preset()), "a new component's rows are Columns");
        hud.rows().getFirst().setThin(true);
        check(BarPresets.CUSTOM.equals(hud.preset()), "⭐ one row edited: Custom");
        hud.usePreset(BarPresets.ORBS);
        check(BarPresets.ORBS.equals(hud.preset()), "⭐ a preset picked: its rows");
        hud.rows().getFirst().setNumbers(false);
        check(
                BarPresets.hudRows(BarPresets.ORBS).getFirst().showsNumbers(),
                "⭐ editing the rows did not edit the preset");
        hud.usePreset("estest:no_such_preset");
        check(BarPresets.COLUMNS.equals(hud.preset()), "a preset nobody registered is Columns");

        HUDBarRow row = HUDBarRow.of(StatBars.HEALTH.id(), HUDPlace.LEFT, BarLooks.CELLS);
        row.setPlace(HUDPlace.RIGHT);
        check(BarLooks.CELLS.equals(row.look()), "moved to another column, its look stays");
        row.setPlace(HUDPlace.HOTBAR_LEFT);
        check(BarLooks.ORB.equals(row.look()), "⭐ beside the hotbar, a column's look becomes an orb");
        row.setPlace(HUDPlace.CROSSHAIR_RIGHT);
        check(BarLooks.ARC.equals(row.look()), "⭐ beside the crosshair, an arc");
        check(BarLooks.hud(HUDPlace.CROSSHAIR_LEFT).equals(List.of(BarLooks.ARC)), "the looks offered there: the arc");

        WorldBarsComponent world = new WorldBarsComponent();
        world.usePreset(BarPresets.POSTURE);
        check(BarPresets.POSTURE.equals(world.preset()), "a world preset picked");
        world.rows().add(WorldBarRow.of(StatBars.MANA.id(), BarLooks.LINE));
        check(BarPresets.CUSTOM.equals(world.preset()), "a row added: Custom");
        helper.succeed();
    }

    /** Every setting of both components comes back from a save, every field of every row. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void theBarComponentsKeepTheirSettings(GameTestHelper helper) {
        HUDBarsComponent hud = new HUDBarsComponent();
        List<HUDBarRow> rows = List.of(
                HUDBarRow.of(StatBars.MANA.id(), HUDPlace.HOTBAR_RIGHT, BarLooks.ORB)
                        .numbers(true),
                HUDBarRow.of(StatBars.FOOD.id(), HUDPlace.RIGHT, BarLooks.ICONS)
                        .thin(true)
                        .hideWhenFull(true),
                HUDBarRow.of("estest:a_mods_bar", HUDPlace.WIDE, "estest:a_mods_look"));
        hud.setRows(rows);
        hud.setHiddenGuiLayers(List.of("minecraft:experience_bar"));
        HUDBarsComponent hudBack = (HUDBarsComponent) reload(hud);
        check(HUDBarRow.sameRows(rows, hudBack.rows()), "⭐ the HUD rows, in order, every field");
        check(BarPresets.CUSTOM.equals(hudBack.preset()), "and so Custom");
        check(hudBack.hiddenGuiLayers().equals(List.of("minecraft:experience_bar")), "the layers hidden");

        WorldBarsComponent world = new WorldBarsComponent();
        world.setShown(false);
        List<WorldBarRow> worldRows = List.of(
                WorldBarRow.of(StatBars.POISE.id(), BarLooks.POSTURE).thin(true),
                WorldBarRow.of(StatBars.HEALTH.id(), BarLooks.SEGMENTED).hideWhenFull(true));
        world.setRows(worldRows);
        world.setShowName(true);
        world.setHeight(2.5f);
        WorldBarsComponent worldBack = (WorldBarsComponent) reload(world);
        check(!worldBack.shown(), "not shown");
        check(WorldBarRow.sameRows(worldRows, worldBack.rows()), "⭐ the world rows, in order, every field");
        check(worldBack.showsName(), "the name shown");
        check(worldBack.height() == 2.5f, "the height");
        helper.succeed();
    }

    private static ESComponent reload(ESComponent component) {
        ESComponent back = ESComponents.create(component.type());
        check(back != null, component.type() + " is registered");
        back.deserialize(component.serialize());
        return back;
    }
}
