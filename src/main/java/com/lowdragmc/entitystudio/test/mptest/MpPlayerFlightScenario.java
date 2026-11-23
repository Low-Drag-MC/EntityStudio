package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;

/**
 * The built-in player ({@code es:player}, doc 71 §11) flying in creative, as somebody else sees it.
 *
 * <p>Only a second client can test this: whether a player flies is in their abilities, which Minecraft sends to that
 * player alone ({@code ClientboundPlayerAbilitiesPacket}). Their own client and the server know; the watcher's copy says
 * not flying however long they hover, and its blueprint has to tell from how they move. A single process would read
 * the flag off the local player and pass without the guess ever running.
 */
@LDLRegister(
        name = "es_mp_player_flight",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPlayerFlightScenario implements MPScenario {

    /** {@link VanillaPlayerAnimUpdate.BaseState}: standing and creative flight. */
    private static final float LOCOMOTION = VanillaPlayerAnimUpdate.BaseState.LOCOMOTION.ordinal();

    private static final float FLY = VanillaPlayerAnimUpdate.BaseState.FLY.ordinal();

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "player", "replication")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // six blocks ahead, facing back: the driver is in the middle of the watcher's picture
        s.server("stand the driver, the watcher ahead facing them", sc -> EsMpStage.stand(sc, 0, 6, 180f));
        s.server(
                "give the driver the built-in player",
                sc -> EsMpStage.mount(sc, ESMount.BODY, PlayerPrefab.ID, "skin"));
        s.serverSettle(20);
        s.client(EsMpStage.WATCHER, "the watcher sees the driver standing", b -> b.step(
                        "look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(20_000)
                // the Event Graph runs where the body is drawn: a check on a copy nobody draws reads its defaults
                .waitUntil(
                        "the driver's body is built and drawn here",
                        ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, ESMount.BODY)
                                && EsMpClient.drawnRecently(ctx, EsMpStage.DRIVER_NAME, 500))
                .timeoutMs(5_000)
                .waitUntil("standing", ctx -> base(ctx) == LOCOMOTION));

        s.server("the driver takes off in creative, three blocks up", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            driver.setGameMode(GameType.CREATIVE);
            driver.getAbilities().flying = true;
            driver.onUpdateAbilities();
            driver.teleportTo(sc.server().overworld(), EsMpStage.X, EsMpStage.Y + 3, EsMpStage.Z, 0f, 0f);
            driver.connection.teleport(EsMpStage.X, EsMpStage.Y + 3, EsMpStage.Z, 0f, 0f);
        });
        s.client(EsMpStage.WATCHER, "the watcher sees them fly, though nobody told it", b -> b.step(
                        "look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .check("this client was not told the driver flies", ctx -> {
                    Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    return driver != null && !driver.getAbilities().flying;
                })
                .timeoutMs(5_000)
                .waitUntil("the body flies on the watcher's screen", ctx -> base(ctx) == FLY)
                .screenshot("10_flying"));

        s.server("land", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            driver.getAbilities().flying = false;
            driver.onUpdateAbilities();
            EsMpStage.resetDriver(sc);
        });
        s.client(EsMpStage.WATCHER, "and on its feet again", b -> b.step(
                        "look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(5_000)
                .waitUntil("standing", ctx -> base(ctx) == LOCOMOTION));

        s.teardownServer("take the body off and everyone back to creative", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            driver.getAbilities().flying = false;
            driver.onUpdateAbilities();
            EsMpStage.unmount(sc, ESMount.BODY);
            EsMpStage.creative(sc);
        });
    }

    private static float base(TestContext ctx) {
        float base = EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, "Base");
        ctx.log("the driver's body state on the watcher: " + base);
        return base;
    }
}
