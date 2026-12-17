package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.bars.BarPainters;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.BarPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The bars (doc 87 §14, §15), looked at on the screen. On oneself: none until HUD Bars is worn; worn, in its default
 * UI, health where vanilla's hearts were and hunger where its food was to the pixel, the bars the player has no value
 * for not shown, saturation along the hunger bar's top, the values in the bars' own small digits; the hearts and food
 * hidden by the HUD itself, with its bars elsewhere too; vanilla's armour standing above the health bar as it would
 * over the hearts; none in creative; hurt, what it took off trails behind the fill, then the bar is shorter by as
 * much; the other built-in UIs draw the health too, one that hides it while full does; gone under F1; as icons, in
 * vanilla's place, and taken off, vanilla's own drawn the same. Over a villager, shown only after a hurt: none while bars
 * show only over bodies that ask for them; with every body on, none while it is only aimed at, there once it is hurt,
 * gone once the linger is over; shown while aimed at too, back, and still from ten blocks off; none beyond the distance
 * set; never behind the camera, over an invisible body, over an armour stand nor with the setting off; with a World Bars
 * component of its own, there with every body off, wider than the old fixed width up close, its name over it when
 * asked, gone under F1, and gone when the component says it has none.
 */
@LDLRegisterClient(
        name = "es_stat_bars",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StatBarsScenario implements UIScenario {

    /** The health bar's fill, as drawn — the one colour that is surely ours on a grassy screen. */
    private static final int HEALTH_RED = StatBars.HEALTH.color();

    private static final int TRAIL_PINK = BarPainters.trailColor(HEALTH_RED);
    private static final int FOOD_BROWN = StatBars.FOOD.color();
    /** Saturation, along the top of the hunger bar. */
    private static final int GOLD = 0xF0D060;

    private static final int WHITE = 0xFFFFFF;
    /** A saturation no meal gives, so the client's having it is the sync's doing. */
    private static final float SATURATION = 3.5f;

    private static final int TOLERANCE = 6;
    private static final double LINGER = 2.0;
    /** The linger, after the half second a hurt shows for, and some. */
    private static final long PAST_THE_LINGER_MS = 3000;

    private static final int DISTANCE = 32;
    /** Well past arm's length, where vanilla's own pick finds nobody. */
    private static final double FAR = 10.0;
    /** How far ahead the villager stands, in the crosshair. */
    private static final double NEAR = 2.5;

    private static final String VILLAGER = "es.stat_bars.villager";
    private static final String STAND = "es.stat_bars.stand";
    private static final String REGEN = "es.stat_bars.regen";
    private static final String ICONS = "es.stat_bars.icons";
    private static final String CONFIG = "es.stat_bars.config";
    private static final String START = "es.stat_bars.start";
    private static final String BARE = "es.stat_bars.bare";
    private static final String WORN = "es.stat_bars.worn";
    private static final String ARMOURED = "es.stat_bars.armoured";
    private static final String FULL = "es.stat_bars.full";
    private static final String NAMELESS = "es.stat_bars.nameless";
    private static final String HIDING = "es.stat_bars.hiding";
    private static final String LAYERS = "es.stat_bars.layers";

    private record Config(
            ESClientConfig.WorldBarsMode when,
            boolean everyBody,
            String preset,
            float linger,
            int distance,
            boolean hideGui) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.setGameMode(GameType.SURVIVAL);
        s.step("the GUI shown; bars only over bodies that ask, for " + LINGER + " seconds", ctx -> {
            ctx.put(
                    CONFIG,
                    new Config(
                            ESClientConfig.worldBars(),
                            ESClientConfig.worldBarsOnEveryBody(),
                            ESClientConfig.worldBarsStyle(),
                            ESClientConfig.worldBarsLinger(),
                            ESClientConfig.worldBarsDistance(),
                            ctx.mc().options.hideGui));
            ctx.mc().options.hideGui = false;
            ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.HURT_OR_AIMED);
            ESClientConfig.setWorldBarsOnEveryBody(false);
            ESClientConfig.setWorldBarsStyle(BarTemplates.WORLD_PLAIN);
            ESClientConfig.setWorldBarsLinger(LINGER);
            ESClientConfig.setWorldBarsDistance(DISTANCE);
        });
        s.server("whole health that does not come back by itself, fed, looking north along the ground", sc -> {
            var player = sc.player();
            GameRules.BooleanValue regen = sc.level().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION);
            sc.put(REGEN, regen.get());
            regen.set(false, sc.server());
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            player.getFoodData().setSaturation(5f);
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
            sc.put(START, player.position());
        });
        s.serverTicks(5)
                .waitMs(500)
                .step("look at the screen without bars", ctx -> {
                    ctx.put(BARE, EsUiTest.screenSnapshot());
                    ctx.log("health red without bars: " + red());
                })
                .check("no health bar of ours yet", ctx -> red() < 20);
        // the food level already 20 and saturation not running out: Minecraft sends nothing for this
        s.server(
                        "saturation down to 3.5, the food level as it was",
                        sc -> sc.player().getFoodData().setSaturation(SATURATION))
                .timeoutMs(3_000)
                .waitUntil(
                        "⭐ this player's client is told its saturation all the same",
                        ctx -> ctx.mc().player.getFoodData().getSaturationLevel() == SATURATION);

        hud(s);
        world(s);

        s.teardown("the bar settings and the GUI back as they were", ctx -> {
            Config config = ctx.get(CONFIG);
            if (config != null) {
                ESClientConfig.setWorldBars(config.when());
                ESClientConfig.setWorldBarsOnEveryBody(config.everyBody());
                ESClientConfig.setWorldBarsStyle(config.preset());
                ESClientConfig.setWorldBarsLinger(config.linger());
                ESClientConfig.setWorldBarsDistance(config.distance());
                ctx.mc().options.hideGui = config.hideGui();
            }
        });
        s.teardownServer("take the bars, armour and the villager off, give the health and its rule back", sc -> {
            Villager villager = sc.get(VILLAGER);
            if (villager != null) {
                villager.discard();
            }
            ArmorStand stand = sc.get(STAND);
            if (stand != null) {
                stand.discard();
            }
            command(sc, "es unmount @s bars");
            sc.player().setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            Boolean regen = sc.get(REGEN);
            if (regen != null) {
                sc.level()
                        .getGameRules()
                        .getRule(GameRules.RULE_NATURAL_REGENERATION)
                        .set(regen, sc.server());
            }
            sc.player().setHealth(sc.player().getMaxHealth());
        });
    }

    private static void hud(ScenarioBuilder s) {
        s.server("wear HUD Bars", sc -> command(sc, "es mount @s bars " + BarPrefabs.HUD + " additive"));
        s.timeoutMs(10_000).waitUntil("the bars are worn here", ctx -> hud(ctx) != null);
        s.waitMs(500)
                .screenshot("stat_bars_columns")
                .step("look at the bars", ctx -> {
                    int[] frame = EsUiTest.screenSnapshot();
                    ctx.put(WORN, frame);
                    ctx.put(FULL, red());
                    ctx.log("health red, whole: " + ctx.<Integer>get(FULL) + "; where the hearts were "
                            + countIn(frame, HEALTH_RED, left(39)) + ", hunger where the food was "
                            + countIn(frame, FOOD_BROWN, right(39)) + ", saturation "
                            + countIn(frame, GOLD, right(39)));
                })
                .check("⭐ the health bar is where the hearts were, to the pixel", ctx -> {
                    StatBarElement health = shownBar(ctx, StatBars.HEALTH.id());
                    ctx.log("the health element at " + (health == null ? "none" : Arrays.toString(at(health))));
                    return health != null
                            && Arrays.equals(at(health), new int[] {w() / 2 - 91, h() - 39, 81, 9})
                            && countIn(ctx.get(WORN), HEALTH_RED, left(39)) > 1000;
                })
                .check("⭐ the hunger bar is where the food was", ctx -> {
                    StatBarElement food = shownBar(ctx, StatBars.FOOD.id());
                    return food != null
                            && Arrays.equals(at(food), new int[] {w() / 2 + 10, h() - 39, 81, 9})
                            && countIn(ctx.get(WORN), FOOD_BROWN, right(39)) > 1000;
                })
                .check(
                        "⭐ the bars the player has no value for (stamina, mana, poise) are not shown",
                        ctx -> shownBars(ctx) == 2)
                .check("⭐ saturation along the hunger bar's top, from its right end as its fill", ctx -> {
                    int[] food = right(39);
                    int middle = (food[0] + food[2]) / 2;
                    int outer = countIn(ctx.get(WORN), GOLD, new int[] {middle, food[1], food[2], food[3]});
                    int inner = countIn(ctx.get(WORN), GOLD, new int[] {food[0], food[1], middle, food[3]});
                    ctx.log("saturation gold in the outer half " + outer + ", the inner " + inner);
                    // 3.5 of 20 is 14 of the bar's 79 pixels
                    return outer > 40 && inner == 0;
                })
                .check("⭐ the values written in the bars' own small digits, inside the bar", ctx -> {
                    int[] frame = ctx.get(WORN);
                    int inside = countIn(frame, WHITE, new int[] {left(39)[0], h() - 37, left(39)[2], h() - 32});
                    int above = countIn(frame, WHITE, new int[] {left(39)[0], h() - 41, left(39)[2], h() - 37});
                    ctx.log("white in the digits' five rows " + inside + ", above them " + above);
                    // Minecraft's own font is seven rows tall and would reach above the five
                    return inside > 40 && above == 0;
                });

        // the bars drawn elsewhere, so what shows where the hearts were is vanilla's or nothing; frames a moment apart,
        // as the world behind lightens over the run
        s.step("the same HUD in a UI with its bars at the top of the screen", ctx -> hud(ctx).setTemplate(
                                AssetRef.of(BarTemplates.WORLD_PLAIN)))
                .waitMs(400)
                .step("look with the hearts and food hidden", ctx -> ctx.put(HIDING, EsUiTest.screenSnapshot()))
                .check("its bars are drawn, none of them over the hotbar", ctx -> {
                    int low = countIn(ctx.get(HIDING), HEALTH_RED, new int[] {0, h() - 60, w(), h()});
                    ctx.log("health red low " + low + ", anywhere " + red());
                    return low == 0 && red() > 100;
                })
                .step("the HUD hides no layers", ctx -> {
                    ctx.put(LAYERS, List.copyOf(hud(ctx).hiddenGuiLayers()));
                    hud(ctx).setHiddenGuiLayers(List.of());
                })
                .waitMs(400)
                .check("⭐ vanilla's hearts and food come back: it was the HUD hiding them", ctx -> {
                    int[] frame = EsUiTest.screenSnapshot();
                    int hearts = changedIn(ctx.get(HIDING), frame, left(39));
                    int food = changedIn(ctx.get(HIDING), frame, right(39));
                    ctx.log("changed where the hearts are " + hearts + ", the food " + food);
                    return hearts > 200 && food > 200;
                })
                .step("its layers hidden again", ctx -> hud(ctx).setHiddenGuiLayers(ctx.get(LAYERS)))
                .waitMs(400)
                .check("⭐ and gone again", ctx -> {
                    int[] frame = EsUiTest.screenSnapshot();
                    int hearts = changedIn(ctx.get(HIDING), frame, left(39));
                    int food = changedIn(ctx.get(HIDING), frame, right(39));
                    ctx.log("changed from the first hidden look: hearts " + hearts + ", food " + food);
                    return hearts < 30 && food < 30;
                })
                .step("the columns again", ctx -> hud(ctx).setTemplate(AssetRef.of(BarTemplates.HUD_COLUMNS)))
                .waitMs(400);

        s.server("an iron chestplate on", sc -> sc.player()
                        .setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE)))
                .serverTicks(3)
                .waitMs(400)
                .step("look again", ctx -> ctx.put(ARMOURED, EsUiTest.screenSnapshot()))
                .check("⭐ vanilla's armour stands on the health bar, as it would on the hearts", ctx -> {
                    int above = changedIn(ctx.get(WORN), ctx.get(ARMOURED), left(49));
                    // the bar's own red, not every pixel: its frame lets through a sky that lightens as the test runs
                    int before = countIn(ctx.get(WORN), HEALTH_RED, left(39));
                    int after = countIn(ctx.get(ARMOURED), HEALTH_RED, left(39));
                    ctx.log("changed a row up " + above + ", the bar's red " + before + " then " + after);
                    return above > 100 && before > 1000 && Math.abs(before - after) < 30;
                })
                .server("and off", sc -> sc.player().setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY));

        s.setGameMode(GameType.CREATIVE)
                .timeoutMs(5_000)
                .waitUntil("creative here", ctx -> ctx.mc().gameMode.getPlayerMode() == GameType.CREATIVE)
                .waitMs(300)
                .check("⭐ none in creative, as no hearts", ctx -> red() < 20)
                .setGameMode(GameType.SURVIVAL)
                .timeoutMs(5_000)
                .waitUntil("survival here", ctx -> ctx.mc().gameMode.getPlayerMode() == GameType.SURVIVAL)
                .waitMs(300)
                .check("and back in survival", ctx -> red() > 1000);

        s.server("hurt for six of twenty", sc -> command(sc, "damage @s 6"))
                .waitUntil("the hurt is here", ctx -> ctx.mc().player.getHealth() < 20f)
                .waitMs(150)
                .check("⭐ what the hurt took off stays behind the fill for a moment", ctx -> {
                    int trail = trail();
                    ctx.log("trail right after the hurt: " + trail);
                    return trail > 200;
                })
                .screenshot("stat_bars_columns_hurt")
                .waitMs(1500)
                .check("⭐ the fill went down by as much, the trail drained", ctx -> {
                    double ratio = (double) red() / ctx.<Integer>get(FULL);
                    ctx.log("health red after the hurt, of whole: " + String.format("%.3f", ratio) + ", trail "
                            + trail());
                    // fourteen of twenty is 0.7: a ratio, not "fewer", which a bar that lost a pixel passes
                    return ratio > 0.6 && ratio < 0.8 && trail() < 20;
                });

        for (String preset : new String[] {
            BarTemplates.HUD_WIDE,
            BarTemplates.HUD_CELLS,
            BarTemplates.HUD_LONG,
            BarTemplates.HUD_ORBS,
            BarTemplates.HUD_LINES,
            BarTemplates.HUD_CROSSHAIR
        }) {
            // an arc round the crosshair is the smallest of them
            int least = BarTemplates.HUD_CROSSHAIR.equals(preset) ? 60 : 300;
            s.step("the UI: " + preset, ctx -> hud(ctx).setTemplate(AssetRef.of(preset)))
                    .waitMs(400)
                    .screenshot("stat_bars_" + preset.substring(preset.indexOf('/') + 1))
                    .check("⭐ " + preset + " draws the health too, clear of the experience level", ctx -> {
                        int drawn = red();
                        // where vanilla writes the level, outlined: the columns leave it free, a row across starts
                        // above
                        int level = countIn(EsUiTest.screenSnapshot(), HEALTH_RED, new int[] {
                            w() / 2 - 10, h() - 37, w() / 2 + 10, h() - 26
                        });
                        ctx.log(preset + " health red: " + drawn + ", where the level is written " + level);
                        return drawn > least && level == 0;
                    });
        }
        s.server("whole again", sc -> sc.player().setHealth(sc.player().getMaxHealth()))
                .waitUntil("whole here", ctx -> ctx.mc().player.getHealth() >= 20f)
                .waitMs(800)
                .check(
                        "⭐ an arc hidden while full is gone",
                        ctx -> red() < 20 && shownBar(ctx, StatBars.HEALTH.id()) == null);

        s.step("the columns again", ctx -> hud(ctx).setTemplate(AssetRef.of(BarTemplates.HUD_COLUMNS)))
                .waitMs(400)
                .step("hide the GUI, as F1 does", ctx -> ctx.mc().options.hideGui = true)
                .waitMs(300)
                .check("⭐ the bars go with the rest of it", ctx -> red() < 20)
                .step("show it again", ctx -> ctx.mc().options.hideGui = false)
                .waitMs(300)
                .check("⭐ and they are back", ctx -> red() > 300);

        s.step("the UI: icons", ctx -> hud(ctx).setTemplate(AssetRef.of(BarTemplates.HUD_ICONS)))
                .waitMs(400)
                .screenshot("stat_bars_icons")
                .step("look at them", ctx -> ctx.put(ICONS, EsUiTest.screenSnapshot()))
                .check("⭐ the hearts and the food are ours, in vanilla's place", ctx -> {
                    StatBarElement health = shownBar(ctx, StatBars.HEALTH.id());
                    StatBarElement food = shownBar(ctx, StatBars.FOOD.id());
                    return health != null
                            && food != null
                            && Arrays.equals(at(health), new int[] {w() / 2 - 91, h() - 39, 81, 9})
                            && Arrays.equals(at(food), new int[] {w() / 2 + 10, h() - 39, 81, 9});
                });

        s.server("take HUD Bars off", sc -> command(sc, "es unmount @s bars"));
        s.timeoutMs(10_000).waitUntil("the bars are gone here", ctx -> hud(ctx) == null);
        s.waitMs(400)
                .check("⭐ no health bar of ours any more, and vanilla's hearts and food back as ours were", ctx -> {
                    int[] vanilla = EsUiTest.screenSnapshot();
                    int hearts = changedIn(ctx.get(ICONS), vanilla, left(39));
                    int food = changedIn(ctx.get(ICONS), vanilla, right(39));
                    ctx.log("icons against vanilla's: hearts changed " + hearts + ", food " + food);
                    // whole health and food both times: saturation's line is a row above
                    return red() < 20 && hearts < 30 && food < 30;
                });
    }

    private static void world(ScenarioBuilder s) {
        s.server("a still villager two and a half blocks ahead, in the crosshair", sc -> {
            Vec3 start = sc.get(START);
            Villager villager = EntityType.VILLAGER.create(sc.level());
            sc.check("a villager made", villager != null);
            villager.moveTo(start.x, start.y, start.z - NEAR, 0f, 0f);
            villager.setNoAi(true);
            villager.setSilent(true);
            sc.level().addFreshEntity(villager);
            sc.put(VILLAGER, villager);
        });
        s.timeoutMs(10_000).waitUntil("the crosshair is on the villager", ctx -> aimed(ctx) instanceof Villager);

        s.step("only after a hurt", ctx -> ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.HURT));
        hurt(s, "a body that asks for no bars, hurt");
        s.check("⭐ no bars over it", ctx -> WorldBars.drawnCount() == 0 && red() < 20);

        s.waitMs(PAST_THE_LINGER_MS)
                .step("bars over every body", ctx -> ESClientConfig.setWorldBarsOnEveryBody(true))
                .waitMs(300)
                .check("⭐ aimed at, unhurt: none, as only a hurt shows them", ctx -> WorldBars.drawnCount() == 0);
        hurt(s, "hurt again");
        // before the screenshot, which at this size takes long enough to reach the fade
        s.check("⭐ hurt, its bars are over it, what the hurt that brought them up took off trailing", ctx -> {
                    int trail = trail();
                    ctx.log("drawn " + WorldBars.drawnCount() + ", health red " + red() + ", trail " + trail
                            + ", its health " + (aimed(ctx) instanceof Villager villager ? villager.getHealth() : -1f));
                    return WorldBars.drawnCount() == 1 && red() > 100 && trail > 50;
                })
                .screenshot("world_bars_plain");
        s.waitMs(PAST_THE_LINGER_MS)
                .check("⭐ the linger over, gone though it is aimed at", ctx -> WorldBars.drawnCount() == 0);

        s.step(
                        "after a hurt or while aimed at",
                        ctx -> ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.HURT_OR_AIMED))
                .waitMs(300)
                .check("⭐ aimed at, it shows unhurt", ctx -> WorldBars.drawnCount() == 1);
        s.server("the villager " + FAR + " blocks off, still in the crosshair", sc -> place(sc, FAR))
                .serverTicks(5)
                .waitMs(PAST_THE_LINGER_MS)
                .check("⭐ aimed at past arm's length, it still shows", ctx -> {
                    ctx.log("drawn " + WorldBars.drawnCount() + ", vanilla's pick " + aimed(ctx));
                    return aimed(ctx) == null && WorldBars.drawnCount() == 1;
                });
        s.step("bars only within four blocks", ctx -> ESClientConfig.setWorldBarsDistance(4))
                .waitMs(300)
                .check("⭐ further off than that, none", ctx -> WorldBars.drawnCount() == 0)
                .step("within " + DISTANCE + " again", ctx -> ESClientConfig.setWorldBarsDistance(DISTANCE));
        s.server("back to " + NEAR + " blocks off", sc -> place(sc, NEAR))
                .timeoutMs(10_000)
                .waitUntil("the crosshair is on the villager again", ctx -> aimed(ctx) instanceof Villager);

        s.step("always", ctx -> ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.ALWAYS));
        s.server("turn round", sc -> turn(sc, 0f))
                .serverTicks(5)
                .waitMs(400)
                .check("⭐ not drawn behind the camera", ctx -> WorldBars.drawnCount() == 0 && red() < 20);
        s.server("turn back", sc -> turn(sc, 180f)).serverTicks(5).waitMs(400);
        s.check("back in sight, drawn again", ctx -> WorldBars.drawnCount() == 1);
        s.server("the villager invisible", sc -> sc.<Villager>get(VILLAGER).setInvisible(true))
                .serverTicks(3)
                .waitMs(300)
                .check("⭐ none over a body this player cannot see", ctx -> WorldBars.drawnCount() == 0);
        s.server("visible again, an armour stand beside it", sc -> {
                    Villager villager = sc.get(VILLAGER);
                    villager.setInvisible(false);
                    ArmorStand stand = EntityType.ARMOR_STAND.create(sc.level());
                    sc.check("an armour stand made", stand != null);
                    stand.moveTo(villager.getX() + 1.5, villager.getY(), villager.getZ(), 0f, 0f);
                    sc.level().addFreshEntity(stand);
                    sc.put(STAND, stand);
                })
                .serverTicks(3)
                .waitMs(300)
                .check("⭐ over the villager, not over the armour stand", ctx -> WorldBars.drawnCount() == 1);
        s.step("never", ctx -> ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.OFF))
                .waitMs(300)
                .check("⭐ off is off", ctx -> WorldBars.drawnCount() == 0);

        s.step("always, and not over every body", ctx -> {
            ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.ALWAYS);
            ESClientConfig.setWorldBarsOnEveryBody(false);
        });
        s.server(
                "give the villager a World Bars of its own",
                sc -> command(
                        sc,
                        "es mount @e[type=minecraft:villager,limit=1,sort=nearest] bars " + BarPrefabs.WORLD
                                + " additive"));
        s.timeoutMs(10_000).waitUntil("its World Bars is here", ctx -> worldBars(ctx) != null);
        s.step("segmented", ctx -> worldBars(ctx).setTemplate(AssetRef.of(BarTemplates.WORLD_SEGMENTED)))
                .waitMs(400)
                .screenshot("world_bars_segmented")
                .check("⭐ a body that asks for bars has them with every body off", ctx -> {
                    ctx.log("drawn " + WorldBars.drawnCount() + ", health red " + red());
                    return WorldBars.drawnCount() == 1 && red() > 100;
                });

        s.step("plain", ctx -> worldBars(ctx).setTemplate(AssetRef.of(BarTemplates.WORLD_PLAIN)))
                .server("the villager whole", sc -> {
                    Villager villager = sc.get(VILLAGER);
                    villager.setHealth(villager.getMaxHealth());
                })
                .waitMs(800)
                .check("⭐ up close, wider than the 40 every bar used to be: its body and some", ctx -> {
                    int[] extent = redExtent(EsUiTest.screenSnapshot());
                    double scale = Minecraft.getInstance().getWindow().getGuiScale();
                    double wide = extent == null ? 0 : (extent[1] - extent[0] + 1) / scale;
                    ctx.log("the whole health bar " + String.format("%.1f", wide) + " GUI pixels wide");
                    return wide > 42;
                })
                .step("look before the name", ctx -> ctx.put(NAMELESS, EsUiTest.screenSnapshot()))
                .step("its name asked for", ctx -> worldBars(ctx).setShowName(true))
                .waitMs(300)
                .screenshot("world_bars_name")
                .check("⭐ its name is written over its bars", ctx -> {
                    int[] before = ctx.get(NAMELESS);
                    int[] after = EsUiTest.screenSnapshot();
                    int[] extent = redExtent(after);
                    if (extent == null) {
                        return false;
                    }
                    int scale =
                            (int) Math.round(Minecraft.getInstance().getWindow().getGuiScale());
                    int width = Minecraft.getInstance().getWindow().getWidth();
                    int written = 0;
                    for (int y = Math.max(0, extent[2] - 16 * scale); y < extent[2]; y++) {
                        for (int x = Math.max(0, extent[0] - 30 * scale); x <= extent[1] + 30 * scale; x++) {
                            int i = y * width + x;
                            if (i < after.length && near(after[i], WHITE) && !near(before[i], WHITE)) {
                                written++;
                            }
                        }
                    }
                    ctx.log("white pixels new over the bar: " + written);
                    return written > 20;
                })
                .step("no name", ctx -> worldBars(ctx).setShowName(false));

        s.step("hide the GUI, as F1 does", ctx -> ctx.mc().options.hideGui = true)
                .waitMs(300)
                .check("⭐ no bars over it, as no name tags", ctx -> WorldBars.drawnCount() == 0 && red() < 20)
                .step("show it again", ctx -> ctx.mc().options.hideGui = false)
                .waitMs(300)
                .check("⭐ back over it", ctx -> WorldBars.drawnCount() == 1);
        s.step("it says it has none", ctx -> worldBars(ctx).setShown(false))
                .waitMs(300)
                .check("⭐ and then it has none", ctx -> WorldBars.drawnCount() == 0 && red() < 20);
    }

    /** Past the hurt cooldown, so the hurt lands rather than being swallowed by the one before. */
    private static void hurt(ScenarioBuilder s, String what) {
        s.server(what, sc -> {
                    sc.<Villager>get(VILLAGER).invulnerableTime = 0;
                    command(sc, "damage @e[type=minecraft:villager,limit=1,sort=nearest] 4");
                })
                .serverTicks(3)
                .waitMs(300);
    }

    private static void place(ServerContext sc, double ahead) {
        Vec3 start = sc.get(START);
        sc.<Villager>get(VILLAGER).teleportTo(start.x, start.y, start.z - ahead);
    }

    private static void turn(ServerContext sc, float yaw) {
        var player = sc.player();
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, 0f);
    }

    @Nullable
    private static Entity aimed(TestContext ctx) {
        return ctx.mc().crosshairPickEntity;
    }

    @Nullable
    private static HUDComponent hud(TestContext ctx) {
        return ctx.mc().player == null ? null : ESEntityRuntime.find(ctx.mc().player, HUDComponent.class);
    }

    /** The stat bars of the HUD's interface as built here, shown this frame. */
    private static List<StatBarElement> shown(TestContext ctx) {
        HUDComponent hud = hud(ctx);
        ModularUI ui = hud == null ? null : HUDs.liveInterface(hud);
        List<StatBarElement> bars = new ArrayList<>();
        if (ui != null) {
            collect(ui.ui.rootElement, bars);
        }
        return bars;
    }

    private static void collect(UIElement element, List<StatBarElement> bars) {
        if (!element.isDisplayed()) {
            return;
        }
        if (element instanceof StatBarElement bar) {
            bars.add(bar);
        }
        for (UIElement child : element.getChildren()) {
            collect(child, bars);
        }
    }

    private static int shownBars(TestContext ctx) {
        return shown(ctx).size();
    }

    @Nullable
    private static StatBarElement shownBar(TestContext ctx, String bar) {
        for (StatBarElement element : shown(ctx)) {
            if (bar.equals(element.bar())) {
                return element;
            }
        }
        return null;
    }

    /** Where an element was laid out, {x, y, width, height}, floored as the bars paint. */
    private static int[] at(StatBarElement element) {
        int x = (int) Math.floor(element.getPositionX());
        int y = (int) Math.floor(element.getPositionY());
        return new int[] {
            x,
            y,
            (int) Math.floor(element.getPositionX() + element.getSizeWidth()) - x,
            (int) Math.floor(element.getPositionY() + element.getSizeHeight()) - y
        };
    }

    @Nullable
    private static WorldBarsComponent worldBars(TestContext ctx) {
        Entity villager = aimed(ctx);
        return villager == null ? null : ESEntityRuntime.find(villager, WorldBarsComponent.class);
    }

    private static int red() {
        return EsUiTest.countPixelsOnScreen(HEALTH_RED, TOLERANCE);
    }

    private static int trail() {
        return EsUiTest.countPixelsOnScreen(TRAIL_PINK, TOLERANCE);
    }

    private static int h() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    private static int w() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    /** The left column's row whose top vanilla counts {@code offset} up from the bottom, in GUI pixels. */
    private static int[] left(int offset) {
        int middle = Minecraft.getInstance().getWindow().getGuiScaledWidth() / 2;
        return new int[] {middle - 91, h() - offset, middle - 10, h() - offset + 9};
    }

    private static int[] right(int offset) {
        int middle = Minecraft.getInstance().getWindow().getGuiScaledWidth() / 2;
        return new int[] {middle + 10, h() - offset, middle + 91, h() - offset + 9};
    }

    /** Screen pixels of {@code rgb} in a GUI rectangle {x0, y0, x1, y1} of a {@link EsUiTest#screenSnapshot}. */
    private static int countIn(int[] frame, int rgb, int[] rect) {
        var window = Minecraft.getInstance().getWindow();
        int width = window.getWidth();
        int scale = (int) Math.round(window.getGuiScale());
        int count = 0;
        for (int y = rect[1] * scale; y < rect[3] * scale; y++) {
            for (int x = rect[0] * scale; x < rect[2] * scale; x++) {
                int i = y * width + x;
                if (i >= 0 && i < frame.length && near(frame[i], rgb)) {
                    count++;
                }
            }
        }
        return count;
    }

    /** Screen pixels that differ between two snapshots in a GUI rectangle. */
    private static int changedIn(int[] before, int[] after, int[] rect) {
        var window = Minecraft.getInstance().getWindow();
        int width = window.getWidth();
        int scale = (int) Math.round(window.getGuiScale());
        int changed = 0;
        for (int y = rect[1] * scale; y < rect[3] * scale; y++) {
            for (int x = rect[0] * scale; x < rect[2] * scale; x++) {
                int i = y * width + x;
                if (i >= 0 && i < before.length && i < after.length && differs(before[i], after[i])) {
                    changed++;
                }
            }
        }
        return changed;
    }

    /** Where the health red is on the screen: {minX, maxX, minY} in screen pixels, or null for none. */
    @Nullable
    private static int[] redExtent(int[] frame) {
        int width = Minecraft.getInstance().getWindow().getWidth();
        int minX = Integer.MAX_VALUE;
        int maxX = -1;
        int minY = Integer.MAX_VALUE;
        for (int i = 0; i < frame.length; i++) {
            if (near(frame[i], HEALTH_RED)) {
                int x = i % width;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, i / width);
            }
        }
        return maxX < 0 ? null : new int[] {minX, maxX, minY};
    }

    /** Whether a snapshot's pixel (Minecraft packs them ABGR) is {@code rgb}, within the tolerance. */
    private static boolean near(int abgr, int rgb) {
        return Math.abs((abgr & 0xFF) - ((rgb >> 16) & 0xFF)) <= TOLERANCE
                && Math.abs(((abgr >> 8) & 0xFF) - ((rgb >> 8) & 0xFF)) <= TOLERANCE
                && Math.abs(((abgr >> 16) & 0xFF) - (rgb & 0xFF)) <= TOLERANCE;
    }

    /** Two frames' pixel, told apart past the step or two the world behind see-through pixels moves by between frames. */
    private static boolean differs(int a, int b) {
        for (int shift = 0; shift < 24; shift += 8) {
            if (Math.abs(((a >> shift) & 0xFF) - ((b >> shift) & 0xFF)) > TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
