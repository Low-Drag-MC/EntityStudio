package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A remote call round trip over a real connection</b> — doc 24 §6.3's multi-client half:
 *
 * <ol>
 *   <li>every copy's {@code Begin Play} takes {@code Switch Has Authority}'s remote exit and calls
 *       {@code Server RPC "hello"} — the driver's is <b>sent</b>, the watcher's is <b>absorbed</b>,
 *       so the server runs it exactly once;</li>
 *   <li>the server's entry calls {@code Multicast RPC "shout"}, which runs on the server and on
 *       both clients.</li>
 * </ol>
 *
 * <p>The script reports through variables read on each process — nothing is fetched and compared
 * across processes, because what is being checked is precisely that each side did its own part.
 */
@LDLRegister(
        name = "es_mp_script_rpc",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpScriptRpcScenario implements MPScenario {

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "script", "rpc", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefab and its script on the server", sc -> {
            EsMpFixtures.install();
            sc.check("the server's library has the rpc prefab", EsMpFixtures.has(EsMpFixtures.SCRIPT_RPC));
        });
        s.allClients(
                "author the same fixture on each client",
                b -> b.step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check("this client's library has the rpc prefab", EsMpFixtures.has(EsMpFixtures.SCRIPT_RPC));
                }));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("mount the scripted prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_RPC, "control");
        });

        s.client(EsMpStage.DRIVER, "the driver's copy calls the server", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the mount arrives and Begin Play ran",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null)
                .check(
                        "its Call Server RPC was sent, not absorbed",
                        ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent"))));
        s.client(EsMpStage.WATCHER, "the watcher's copy tries too", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the mount reaches the watcher and Begin Play ran",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null)
                .check(
                        "its Call Server RPC was absorbed: this copy does not own the entity",
                        ctx -> Boolean.FALSE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent"))));

        s.serverSettle(20);
        s.server("the server ran the call once, from the owner, and multicast from it", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            Object hits = variableOn(driver, "hits");
            sc.check(
                    "Server RPC 'hello' ran exactly once (the watcher's call never arrived): " + hits,
                    hits instanceof Number n && Math.abs(n.floatValue() - 1f) < 1e-4f);
            sc.check("and the entry saw who called: the driver", variableOn(driver, "from") == driver);
            sc.check("the multicast ran on the server itself", "yes".equals(variableOn(driver, "shouted")));
        });

        s.client(EsMpStage.DRIVER, "the multicast reached the driver", b -> b.timeoutMs(15_000)
                .waitUntil("Multicast RPC 'shout' ran on this copy", ctx -> "yes"
                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "shouted"))));
        s.client(EsMpStage.WATCHER, "and the watcher", b -> b.timeoutMs(15_000)
                .waitUntil("Multicast RPC 'shout' ran on this copy too", ctx -> "yes"
                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "shouted"))));

        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
