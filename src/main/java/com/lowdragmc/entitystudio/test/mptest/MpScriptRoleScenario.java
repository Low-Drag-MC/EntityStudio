package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.script.NetRole;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One script, three copies, three different answers</b> — the acceptance line for doc 24 P2:
 * {@code Switch Has Authority} takes the right exit on each of the three machines that hold an
 * entity, and {@code Get Net Role} names each copy correctly.
 *
 * <p>A GameTest has one process and can only ever see {@code AUTHORITY}. Everything an attack
 * graph is going to split on — "decide here, merely show there" — lives in the other two answers,
 * and only a client that is driving and a client that is watching can give them. Hence this.
 *
 * <p>The script runs {@code Tick -> role, local, branch}, so each copy's variables are read off
 * its own runner, on its own machine, after its own ticks: nothing here is fetched from another
 * process and compared, because the whole point is that the three processes disagree.
 */
@LDLRegister(
        name = "es_mp_script_role",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpScriptRoleScenario implements MPScenario {

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "script", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefab and its script on the server", sc -> {
            EsMpFixtures.install();
            sc.check("the server's library has the script-role prefab", EsMpFixtures.has(EsMpFixtures.SCRIPT_ROLE));
        });
        s.allClients(
                "author the same fixture on each client",
                b -> b.step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check(
                            "this client's library has the script-role prefab",
                            EsMpFixtures.has(EsMpFixtures.SCRIPT_ROLE));
                }));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("mount the scripted prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_ROLE, "control");
        });
        s.serverWaitUntil(
                "the server's copy of the script has ticked",
                sc -> variableOn(sc.player(EsMpStage.DRIVER), "role") != null);
        s.server("the server's copy is the authority, and does not locally control a remote player", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            sc.check("Get Net Role = AUTHORITY", NetRole.AUTHORITY == variableOn(driver, "role"));
            sc.check("Switch Has Authority took the authority exit", "authority".equals(variableOn(driver, "branch")));
            sc.check(
                    "Is Locally Controlled is false for a player steered from elsewhere",
                    Boolean.FALSE.equals(variableOn(driver, "local")));
            sc.check(
                    "and the mover's role says the same",
                    EsMpStage.driverMover(sc) != null
                            && EsMpStage.driverMover(sc).role() == MovementRole.AUTHORITY);
        });

        s.client(EsMpStage.DRIVER, "the driver's copy is autonomous", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the mount arrives, the script resolves and ticks",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "role") != null)
                .check("Get Net Role = AUTONOMOUS", ctx -> {
                    Object role = EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "role");
                    ctx.log("the driver's own copy says " + role);
                    return NetRole.AUTONOMOUS == role;
                })
                .check("Switch Has Authority took the remote exit", ctx -> "remote"
                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "branch")))
                .check(
                        "Is Locally Controlled: this is the keyboard",
                        ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "local")))
                .timeoutMs(15_000)
                .waitUntil("and the mover agrees once it starts predicting", ctx -> {
                    var mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                }));

        s.client(EsMpStage.WATCHER, "the watcher's copy is simulated", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the mount reaches the watcher, and its script ticks",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "role") != null)
                .check("Get Net Role = SIMULATED", ctx -> {
                    Object role = EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "role");
                    ctx.log("the watcher's copy of the driver says " + role);
                    return NetRole.SIMULATED == role;
                })
                .check("Switch Has Authority took the remote exit", ctx -> "remote"
                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "branch")))
                .check(
                        "Is Locally Controlled: somebody else's keyboard",
                        ctx -> Boolean.FALSE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "local")))
                .check("and the mover on this copy agrees", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null && mover.role() == MovementRole.SIMULATED;
                }));

        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    /** A variable of the script on the server's copy of a player's tree, or null before it ran. */
    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
