package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.BarStyles;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarsComponent;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BarPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What the bars read off a body (doc 87 §14): the bars it has, and none it has not. */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class StatBarsGameTest {

    private StatBarsGameTest() {}

    private static Zombie still(GameTestHelper helper, BlockPos at) {
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, at);
        zombie.setNoAi(true);
        return zombie;
    }

    private static boolean reads(StatBar bar, Mob body, float value, float max) {
        float[] into = new float[2];
        return bar.reader().read(body, AbilitySystems.of(body), into)
                && Math.abs(into[0] - value) < 1e-4f
                && Math.abs(into[1] - max) < 1e-4f;
    }

    private static boolean has(StatBar bar, Mob body) {
        return bar.reader().read(body, AbilitySystems.of(body), new float[2]);
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new GameTestAssertException(what);
        }
    }

    /**
     * A vanilla mob with no ability system has its own health as its health bar and none of the others; one with an
     * ability system that holds stamina has a stamina bar too, read off it, and still no mana or poise — and its health
     * bar is its living health, which moves the moment the health does.
     */
    @GameTest(template = "empty", timeoutTicks = 40)
    public static void aBodyHasTheBarsItHasTheNumbersFor(GameTestHelper helper) {
        buildFloor(helper);
        Zombie plain = still(helper, new BlockPos(1, 2, 1));
        plain.setHealth(7f);
        check(reads(StatBars.HEALTH, plain, 7f, 20f), "a plain zombie's health bar is its own health");
        check(
                !has(StatBars.STAMINA, plain) && !has(StatBars.MANA, plain) && !has(StatBars.POISE, plain),
                "and it has no other bar");

        Zombie held = still(helper, new BlockPos(3, 2, 1));
        giveBlueprintUnresolved(held, montageSlotBlueprint("idle"), clipLibrary(ref -> null, ref -> null), root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(
                    AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA, AttributeSets.STAMINA_SET));
            root.addComponent(system);
        });
        helper.succeedWhen(() -> {
            AbilitySystemComponent system = AbilitySystems.of(held);
            check(system != null && system.attributes().has(AttributeSets.STAMINA), "the stamina set is on");
            check(reads(StatBars.STAMINA, held, 20f, 20f), "its stamina bar is its stamina over its ceiling");
            check(!has(StatBars.MANA, held) && !has(StatBars.POISE, held), "no mana or poise set, no bar");
            held.setHealth(5f);
            check(reads(StatBars.HEALTH, held, 5f, 20f), "its health bar follows its health at once");
            check(StatBars.get("es:no_such_bar") == null, "a bar nobody registered is none");
        });
    }

    /** The two built-in prefabs, one component each. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void theBuiltInBarPrefabsCarryTheirComponents(GameTestHelper helper) {
        var hud = Prefabs.instantiate(BarPrefabs.HUD)
                .getComponentsInChildren(HUDBarsComponent.class, new ArrayList<HUDBarsComponent>());
        var world = Prefabs.instantiate(BarPrefabs.WORLD)
                .getComponentsInChildren(WorldBarsComponent.class, new ArrayList<WorldBarsComponent>());
        check(hud.size() == 1 && world.size() == 1, "one component each");
        helper.succeed();
    }

    /** Every setting of both components comes back from a save, the look included, which the editor sets itself. */
    @GameTest(template = "empty", timeoutTicks = 20)
    public static void theBarComponentsKeepTheirSettings(GameTestHelper helper) {
        HUDBarsComponent hud = new HUDBarsComponent();
        hud.setStyle(BarStyles.ORBS);
        hud.setBars(List.of(StatBars.MANA.id(), StatBars.HEALTH.id()));
        hud.setNumbers(false);
        hud.setHiddenGuiLayers(List.of("minecraft:food_level"));
        HUDBarsComponent hudBack = (HUDBarsComponent) reload(hud);
        check(BarStyles.ORBS.equals(hudBack.style()), "the HUD look");
        check(hudBack.bars().equals(List.of(StatBars.MANA.id(), StatBars.HEALTH.id())), "the HUD bars, in order");
        check(!hudBack.numbers(), "no numbers");
        check(hudBack.hiddenGuiLayers().equals(List.of("minecraft:food_level")), "the layers hidden");

        WorldBarsComponent world = new WorldBarsComponent();
        world.setShown(false);
        world.setStyle(BarStyles.SEGMENTED);
        world.setBars(List.of(StatBars.POISE.id()));
        world.setHeight(2.5f);
        WorldBarsComponent worldBack = (WorldBarsComponent) reload(world);
        check(!worldBack.shown(), "not shown");
        check(BarStyles.SEGMENTED.equals(worldBack.style()), "the world look");
        check(worldBack.bars().equals(List.of(StatBars.POISE.id())), "the world bars");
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
