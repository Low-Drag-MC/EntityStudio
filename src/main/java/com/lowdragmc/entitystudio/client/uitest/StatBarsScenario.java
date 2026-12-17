package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.bars.BarPainters;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.runtime.combat.BarStyles;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarsComponent;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.BarPrefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The bars (doc 87 §14), looked at on the screen. On oneself: none until HUD Bars is worn; worn, the health bar is
 * there and the hearts are not; hurt, what it took off trails behind the fill, then the bar is shorter by as much;
 * Orbs and Souls draw it too; gone under F1; taken off, gone. Over a villager, shown only after a hurt: none while bars
 * show only over bodies that ask for them; with every body on, none while it is only aimed at, there once it is hurt,
 * gone once the linger is over; shown while aimed at too, back, and still from ten blocks off; none beyond the distance
 * set; never behind the camera, over an invisible body, over an armour stand nor with the setting off; with a World Bars
 * component of its own, there with every body off, gone under F1, and gone when the component says it has none.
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
    private static final String CONFIG = "es.stat_bars.config";
    private static final String START = "es.stat_bars.start";
    private static final String BARE = "es.stat_bars.bare";
    private static final String FULL = "es.stat_bars.full";

    private record Config(
            ESClientConfig.WorldBarsMode when,
            boolean everyBody,
            String style,
            float linger,
            int distance,
            boolean hideGui) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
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
            ESClientConfig.setWorldBarsStyle(BarStyles.PLAIN);
            ESClientConfig.setWorldBarsLinger(LINGER);
            ESClientConfig.setWorldBarsDistance(DISTANCE);
        });
        s.server("whole health that does not come back by itself, looking north along the ground", sc -> {
            var player = sc.player();
            GameRules.BooleanValue regen = sc.level().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION);
            sc.put(REGEN, regen.get());
            regen.set(false, sc.server());
            player.setHealth(player.getMaxHealth());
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

        hud(s);
        world(s);

        s.teardown("the bar settings and the GUI back as they were", ctx -> {
            Config config = ctx.get(CONFIG);
            if (config != null) {
                ESClientConfig.setWorldBars(config.when());
                ESClientConfig.setWorldBarsOnEveryBody(config.everyBody());
                ESClientConfig.setWorldBarsStyle(config.style());
                ESClientConfig.setWorldBarsLinger(config.linger());
                ESClientConfig.setWorldBarsDistance(config.distance());
                ctx.mc().options.hideGui = config.hideGui();
            }
        });
        s.teardownServer("take the bars and the villager off, give the health and its rule back", sc -> {
            Villager villager = sc.get(VILLAGER);
            if (villager != null) {
                villager.discard();
            }
            ArmorStand stand = sc.get(STAND);
            if (stand != null) {
                stand.discard();
            }
            command(sc, "es unmount @s bars");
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
        s.timeoutMs(10_000).waitUntil("the bars are worn here", ctx -> hudBars(ctx) != null);
        s.waitMs(500)
                .screenshot("stat_bars_classic")
                .step("count the health bar", ctx -> {
                    ctx.put(FULL, red());
                    ctx.log("health red, whole: " + ctx.<Integer>get(FULL));
                })
                .check("⭐ the classic health bar is on the screen", ctx -> ctx.<Integer>get(FULL) > 1000)
                .check("⭐ the hearts are not", ctx -> {
                    int gone = heartsChanged(ctx.get(BARE), EsUiTest.screenSnapshot());
                    ctx.log("pixels changed where the hearts were: " + gone);
                    return gone > 200;
                });

        s.server("hurt for six of twenty", sc -> command(sc, "damage @s 6"))
                .waitUntil("the hurt is here", ctx -> ctx.mc().player.getHealth() < 20f)
                .waitMs(150)
                .check("⭐ what the hurt took off stays behind the fill for a moment", ctx -> {
                    int trail = trail();
                    ctx.log("trail right after the hurt: " + trail);
                    return trail > 200;
                })
                .screenshot("stat_bars_classic_hurt")
                .waitMs(1500)
                .check("⭐ the fill went down by as much, the trail drained", ctx -> {
                    double ratio = (double) red() / ctx.<Integer>get(FULL);
                    ctx.log("health red after the hurt, of whole: " + String.format("%.3f", ratio) + ", trail "
                            + trail());
                    // fourteen of twenty is 0.7: a ratio, not "fewer", which a bar that lost a pixel passes
                    return ratio > 0.6 && ratio < 0.8 && trail() < 20;
                });

        for (String style : new String[] {BarStyles.ORBS, BarStyles.SOULS}) {
            s.step("the look: " + style, ctx -> hudBars(ctx).setStyle(style))
                    .waitMs(400)
                    .screenshot("stat_bars_" + style.substring(style.indexOf(':') + 1))
                    .check("⭐ " + style + " draws the health too", ctx -> {
                        int drawn = red();
                        ctx.log(style + " health red: " + drawn);
                        return drawn > 300;
                    });
        }

        s.step("hide the GUI, as F1 does", ctx -> ctx.mc().options.hideGui = true)
                .waitMs(300)
                .check("⭐ the bars go with the rest of it", ctx -> red() < 20)
                .step("show it again", ctx -> ctx.mc().options.hideGui = false)
                .waitMs(300)
                .check("⭐ and they are back", ctx -> red() > 300);

        s.server("take HUD Bars off", sc -> command(sc, "es unmount @s bars"));
        s.timeoutMs(10_000).waitUntil("the bars are gone here", ctx -> hudBars(ctx) == null);
        s.waitMs(300).check("⭐ no health bar of ours any more", ctx -> red() < 20);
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
        s.check("⭐ hurt, its bars are over it", ctx -> {
                    ctx.log("drawn " + WorldBars.drawnCount() + ", health red " + red() + ", its health "
                            + (aimed(ctx) instanceof Villager villager ? villager.getHealth() : -1f));
                    return WorldBars.drawnCount() == 1 && red() > 100;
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
        s.step("segmented", ctx -> worldBars(ctx).setStyle(BarStyles.SEGMENTED))
                .waitMs(400)
                .screenshot("world_bars_segmented")
                .check("⭐ a body that asks for bars has them with every body off", ctx -> {
                    ctx.log("drawn " + WorldBars.drawnCount() + ", health red " + red());
                    return WorldBars.drawnCount() == 1 && red() > 100;
                });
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
    private static HUDBarsComponent hudBars(TestContext ctx) {
        return ctx.mc().player == null ? null : ESEntityRuntime.find(ctx.mc().player, HUDBarsComponent.class);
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

    /** How many pixels differ between two frames where vanilla draws its hearts. */
    private static int heartsChanged(int[] before, int[] after) {
        var window = Minecraft.getInstance().getWindow();
        int width = window.getWidth();
        int scale = (int) Math.round(window.getGuiScale());
        int guiWidth = window.getGuiScaledWidth();
        int guiHeight = window.getGuiScaledHeight();
        int changed = 0;
        for (int y = (guiHeight - 39) * scale; y < (guiHeight - 30) * scale; y++) {
            for (int x = (guiWidth / 2 - 91) * scale; x < (guiWidth / 2 - 10) * scale; x++) {
                int i = y * width + x;
                if (i >= 0 && i < before.length && i < after.length && before[i] != after[i]) {
                    changed++;
                }
            }
        }
        return changed;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
