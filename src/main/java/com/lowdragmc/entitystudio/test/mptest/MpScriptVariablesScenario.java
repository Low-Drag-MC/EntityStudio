package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * A script's replicated variables over a real connection (doc 68 §14): the driver wears a script whose server copy
 * sets three variables — one to every watching client, one to the owner's alone, one to nobody. The driver's client
 * gets the first two, the watcher's only the first, and each copy runs its On Rep Notify once per change it was sent;
 * a later change to one variable reaches both and is told again. An object of the watcher's body arrives on each
 * client as that client's copy of it.
 */
@LDLRegister(
        name = "es_mp_script_variables",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpScriptVariablesScenario implements MPScenario {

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
            sc.check("the server's library has the prefab", EsMpFixtures.has(EsMpFixtures.SCRIPT_VARIABLES));
        });
        s.allClients(
                "author the same fixture on each client",
                b -> b.step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check("this client's library has the prefab", EsMpFixtures.has(EsMpFixtures.SCRIPT_VARIABLES));
                }));
        s.server("stand the watcher near the driver", sc -> EsMpStage.stand(sc, 0, 4, 180f));
        s.serverSettle(20);
        s.server(
                "the driver wears the script",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_VARIABLES, "additive"));
        s.serverWaitUntil(
                "the server built it",
                sc -> serverScript(sc) != null && serverScript(sc).runner() != null);
        s.allClients("the mount reaches both clients", b -> b.timeoutMs(20_000)
                .waitUntil("this copy resolved the script", ctx -> {
                    ScriptComponent script = EsMpClient.scriptOf(ctx, EsMpStage.DRIVER_NAME);
                    return script != null && script.runner() != null;
                }));

        s.server("the server sets the three", sc -> {
            ScriptComponent script = serverScript(sc);
            sc.check("the script declares set", script != null && script.callCustomScriptEvent("set", Map.of()));
        });

        s.client(EsMpStage.DRIVER, "the owner is sent what is the owner's", b -> b.timeoutMs(15_000)
                .waitUntil("Shared and Secret arrived", ctx -> is(ctx, "Shared", 5f) && is(ctx, "Secret", 7f))
                .check("Plain did not: nobody is sent it", ctx -> variable(ctx, "Plain") == null)
                .check("Shared's notify ran once here", ctx -> is(ctx, "SharedNotified", 1f))
                .check("and Secret's", ctx -> is(ctx, "SecretNotified", 1f)));
        s.client(EsMpStage.WATCHER, "a watcher only what every watcher is sent", b -> b.timeoutMs(15_000)
                .waitUntil("Shared arrived", ctx -> is(ctx, "Shared", 5f))
                // the owner's message would have come with the shared one, in the same tick
                .waitMs(500)
                .check("Secret did not", ctx -> variable(ctx, "Secret") == null)
                .check("nor did its notify run", ctx -> variable(ctx, "SecretNotified") == null)
                .check("Plain did not", ctx -> variable(ctx, "Plain") == null)
                .check("Shared's notify ran once here", ctx -> is(ctx, "SharedNotified", 1f)));

        s.server("the server moves Shared alone", sc -> {
            ScriptComponent script = serverScript(sc);
            sc.check("the script declares bump", script != null && script.callCustomScriptEvent("bump", Map.of()));
        });
        s.allClients("and every copy follows, told once more", b -> b.timeoutMs(15_000)
                .waitUntil("Shared is the server's new value", ctx -> is(ctx, "Shared", 6f))
                .check("its notify ran a second time", ctx -> is(ctx, "SharedNotified", 2f)));
        s.client(
                EsMpStage.DRIVER,
                "the owner's Secret is left as it was",
                b -> b.check("Secret's notify did not run again", ctx -> is(ctx, "SecretNotified", 1f)));

        s.server(
                "the watcher wears the script too",
                sc -> EsMpStage.command(
                        sc,
                        "es mount " + EsMpStage.WATCHER_NAME + " " + EsMpFixtures.MOUNT + " "
                                + EsMpFixtures.SCRIPT_VARIABLES + " additive"));
        s.serverWaitUntil("the server built the watcher's", sc -> watcherScript(sc) != null);
        s.allClients("the watcher's reaches both clients", b -> b.timeoutMs(20_000)
                .waitUntil("this client has the watcher's tree", ctx -> watcherRoot(ctx) != null));
        s.server("the driver's Target is the watcher's root", sc -> {
            ScriptComponent script = serverScript(sc);
            ScriptComponent watcher = watcherScript(sc);
            sc.check(
                    "the script takes it",
                    script != null
                            && watcher != null
                            && script.writeVariable("Target", watcher.owner().root()));
        });
        s.allClients("each client finds the watcher's root in its own world", b -> b.timeoutMs(15_000)
                .waitUntil("Target is this client's copy of it", ctx -> {
                    ESObject root = watcherRoot(ctx);
                    return root != null && variable(ctx, "Target") == root;
                }));

        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.command(sc, "es unmount " + EsMpStage.WATCHER_NAME + " " + EsMpFixtures.MOUNT);
        });
    }

    @Nullable
    private static ScriptComponent serverScript(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), ScriptComponent.class);
    }

    @Nullable
    private static ScriptComponent watcherScript(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(EsMpStage.WATCHER), ScriptComponent.class);
    }

    @Nullable
    private static ESObject watcherRoot(TestContext ctx) {
        ScriptComponent script = EsMpClient.scriptOf(ctx, EsMpStage.WATCHER_NAME);
        return script == null || script.owner() == null ? null : script.owner().root();
    }

    @Nullable
    private static Object variable(TestContext ctx, String name) {
        return EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, name);
    }

    private static boolean is(TestContext ctx, String name, float expected) {
        return variable(ctx, name) instanceof Number number && Math.abs(number.floatValue() - expected) < 1e-4f;
    }
}
