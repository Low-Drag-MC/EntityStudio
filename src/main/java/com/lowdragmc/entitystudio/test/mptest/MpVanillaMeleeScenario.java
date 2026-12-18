package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

/**
 * Minecraft's own melee as the striker's dial (doc 94, gap 5), over the network: the driver wears the built-in player
 * and clicks the watcher with its real mouse button.
 *
 * <ol>
 *   <li>The dial at 0: the client still sends its click, and the server refuses it — the watcher is not hurt.</li>
 *   <li>The dial back at 1: the same click hurts the watcher, by the driver.</li>
 * </ol>
 */
@LDLRegister(
        name = "es_mp_vanilla_melee",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpVanillaMeleeScenario implements MPScenario {

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "combat", "vanilla")
                .scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // two blocks south of the driver, facing it: in reach of a click
        s.server("stand the watcher in reach", sc -> EsMpStage.stand(sc, 0, 2, 180f));
        s.server("the driver in creative, the watcher not: a creative player is never hurt", sc -> {
            sc.player(EsMpStage.DRIVER).setGameMode(GameType.CREATIVE);
            sc.player(EsMpStage.WATCHER).setGameMode(GameType.SURVIVAL);
        });
        s.serverSettle(20);
        s.server("dress the driver in the built-in player", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, ESMount.BODY, PlayerPrefab.ID, "skin");
        });
        s.serverWaitUntil("the server built its ability system", sc -> system(sc) != null);

        s.server("turn the driver's melee dial to 0", sc -> dial(sc, 0f));
        swing(s, "the dial at 0");
        s.server("⭐ the server refused the click: the watcher was not hurt", sc -> {
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            sc.check(
                    "not hurt just now (invulnerable for " + watcher.invulnerableTime + " ticks, health "
                            + watcher.getHealth() + ")",
                    watcher.invulnerableTime == 0 && watcher.getHealth() >= watcher.getMaxHealth());
        });

        s.server("turn it back to 1", sc -> dial(sc, 1f));
        swing(s, "the dial at 1");
        s.server("⭐ the same click hurts the watcher, by the driver", sc -> {
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            var last = watcher.getLastDamageSource();
            sc.check(
                    "hurt just now (invulnerable for " + watcher.invulnerableTime + " ticks)",
                    watcher.invulnerableTime > 0);
            sc.check("by the driver (" + last + ")", last != null && last.getEntity() == sc.player(EsMpStage.DRIVER));
        });

        s.teardownServer("undress the driver, everyone creative again", sc -> {
            EsMpStage.unmount(sc, ESMount.BODY);
            EsMpStage.creative(sc);
        });
    }

    /** The driver looks at the watcher's middle and clicks; ten ticks for the server to answer. */
    private static void swing(MPScenarioBuilder s, String label) {
        s.server(label + ": the watcher whole", sc -> {
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            watcher.setHealth(watcher.getMaxHealth());
            watcher.invulnerableTime = 0;
        });
        s.client(EsMpStage.DRIVER, label + ": the driver clicks the watcher", b -> b.timeoutMs(20_000)
                .waitUntil("the watcher is here", ctx -> EsMpClient.playerNamed(ctx, EsMpStage.WATCHER_NAME) != null)
                .step("look at it", ctx -> {
                    var watcher = EsMpClient.playerNamed(ctx, EsMpStage.WATCHER_NAME);
                    EsMpClient.lookAtPoint(ctx, watcher.getX(), watcher.getY() + 1.0, watcher.getZ());
                })
                .settleMs(300)
                .check("the crosshair is on the watcher", ctx -> {
                    Entity picked = EsMpClient.crosshairEntity(ctx);
                    ctx.log("crosshair -> " + picked);
                    return picked != null && picked == EsMpClient.playerNamed(ctx, EsMpStage.WATCHER_NAME);
                })
                .step("click", ctx -> ctx.log("clicked " + EsMpClient.attackCrosshairTarget(ctx))));
        s.serverSettle(10);
    }

    private static void dial(ServerContext sc, float value) {
        system(sc).attributes().setBase(VanillaRule.MELEE.attribute(), value);
    }

    private static AbilitySystemComponent system(ServerContext sc) {
        return AbilitySystems.of(sc.player(EsMpStage.DRIVER));
    }
}
