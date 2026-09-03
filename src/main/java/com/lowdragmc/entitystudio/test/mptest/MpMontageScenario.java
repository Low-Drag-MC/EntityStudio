package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A montage on both sides of a real connection</b> — doc 24 §4.5, and the acceptance line P5
 * exists for:
 *
 * <ol>
 *   <li>the driver's copy <b>predicts</b>: {@code Begin Play} plays the attack locally under a
 *       prediction key and sends that key up with {@code Server RPC "attack"};</li>
 *   <li>the server plays it under the same key, on its own tick, and the {@code DamageWindow}
 *       opens <b>there</b> — which is the whole point, because that is where a hit is judged;</li>
 *   <li>the server's record reaches the watcher, who plays it, and the driver, who recognises its
 *       own play by the key and does <b>not</b> play a second one;</li>
 *   <li>the root motion is a layered move in the mover's state, so the body travels on the server
 *       and the watcher's proxy carries the same move rather than being told a position;</li>
 *   <li>every copy hears it end.</li>
 * </ol>
 *
 * <p>Each side is asked what <i>it</i> knows — the scripts report through their own variables and
 * the players through their own instances. The only thing fetched across processes is where the
 * server had the driver before the attack, so the travel can be measured against it.
 */
@LDLRegister(name = "es_mp_montage", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpMontageScenario implements MPScenario {

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "script", "rpc", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefab, its script, montage and clip on the server", sc -> {
            EsMpFixtures.install();
            sc.check("the server's library has the montage prefab", EsMpFixtures.has(EsMpFixtures.SCRIPT_MONTAGE));
        });
        s.allClients("author the same on each client", b -> b
                .step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check("this client's library has the montage prefab",
                            EsMpFixtures.has(EsMpFixtures.SCRIPT_MONTAGE));
                }));
        s.server("stand the driver facing +Z, the watcher behind them",
                sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        // ⚠️ A local, not the scratch map and not fetch(). Scratch is per-process and fetch()
        // pushes a server value out to the CLIENTS — neither leaves it readable in a later server
        // step, which is the one place this is needed. The lambdas below run in the server process,
        // in order, so closing over an array is what "remember this until later here" means.
        double[] before = new double[2];
        // which instance this copy predicted, so a later look can tell "confirmed" from "replaced"
        int[] predicted = {0};
        s.server("remember where the server has the driver before the attack", sc -> {
            before[0] = sc.player(EsMpStage.DRIVER).getX();
            before[1] = sc.player(EsMpStage.DRIVER).getZ();
        });
        s.server("mount the scripted prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_MONTAGE, "control");
        });

        // 1. the driver predicts, and asks
        s.client(EsMpStage.DRIVER, "the driver's copy plays the attack itself and sends the key up", b -> b
                .timeoutMs(25_000)
                .waitUntil("the mount arrives and Begin Play ran",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null)
                .check("its Call Server RPC was sent", ctx ->
                        Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent")))
                .check("and the montage is already playing here, predicted, under a key", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances = blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("driver instances = " + instances);
                    if (instances == null || instances.size() != 1 || instances.get(0).predictionKey() == 0) {
                        return false;
                    }
                    predicted[0] = instances.get(0).instanceId();
                    return true;
                }));

        // 2. the server serves it on its own tick, and judges the window there
        s.serverWaitUntil("the server played it from the request", sc ->
                variableOn(sc.player(EsMpStage.DRIVER), "served") instanceof Integer id && id > 0);
        s.server("the server's copy carries the driver's key", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(driver, AnimationBlueprintComponent.class);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            sc.log("server: component " + blueprint + ", instances " + instances
                    + ", served " + variableOn(driver, "served") + ", sent " + variableOn(driver, "sent"));
            sc.check("one montage instance on the server", instances != null && instances.size() == 1);
            sc.check("under the driver's prediction key, not one of its own",
                    instances != null && !instances.isEmpty() && instances.get(0).predictionKey() != 0);
            sc.check("and the server never predicted: Begin Play took the other exit here",
                    variableOn(driver, "sent") == null);
        });
        s.serverWaitUntil("the damage window opened on the server, on the tick, through its handler", sc ->
                "DamageWindow".equals(variableOn(sc.player(EsMpStage.DRIVER), "window")));

        // 3. the watcher plays what the record says; the driver does not play it twice
        s.client(EsMpStage.WATCHER, "the watcher's copy plays it from the server's record", b -> b
                .timeoutMs(20_000)
                .waitUntil("the driver's tree reached this copy, with its animation component",
                        ctx -> montagesOn(ctx) != null)
                .step("say what this copy has", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    ctx.log("watcher component " + blueprint + ", instances "
                            + (blueprint == null ? "none" : blueprint.montages().instances()));
                })
                .timeoutMs(20_000)
                .waitUntil("the record arrived and the montage is playing here", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && !blueprint.montages().instances().isEmpty();
                })
                .check("this copy did not predict it: its Begin Play took the other exit", ctx ->
                        EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") == null)
                .waitUntil("its script heard the montage start", ctx ->
                        "MpAttack".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "started")))
                // ⚠️ This is a replication assertion, not a local one: the bridge that makes this
                // move stands down on a simulated copy, so the only way one can be here is that
                // the authority's move arrived in the replicated MoveState.
                .waitUntil("and its proxy mover carries the root motion as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null && mover.state().layered.moves().stream()
                            .anyMatch(move -> move instanceof MontageRootMotionMove);
                }));
        // ⚠️ Something only the server can have decided, so the driver's checks below cannot be
        // satisfied by its own prediction alone. Without this, every assertion on the driver is
        // about the montage IT started — and re-adding GAS's "if locally controlled, ignore the
        // record" (which §4.5 deliberately rejected) would not fail a single one of them.
        s.server("the server jumps its copy to the second section", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(driver, AnimationBlueprintComponent.class);
            sc.check("the server still has it to jump", blueprint != null && !blueprint.montages().instances().isEmpty());
            var instance = blueprint.montages().instances().get(0);
            sc.check("and the jump took", blueprint.montages().jumpToSection("B", instance.montage()));
        });
        s.client(EsMpStage.DRIVER, "the driver's copy was confirmed, not duplicated", b -> b
                .timeoutMs(15_000)
                .waitUntil("it followed the server into section B, which nothing here asked for", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances = blueprint == null ? null : blueprint.montages().instances();
                    return instances != null && instances.size() == 1
                            && "B".equals(instances.get(0).currentSection());
                })
                .check("still the one instance this copy predicted, mid-play", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances = blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("driver instances = " + instances + ", predicted #" + predicted[0]);
                    // ⚠️ Its identity, not just the count. A merge that played the server's record
                    // as a new montage and let the predicted one blend out would show one instance
                    // a moment later too — and would have restarted the attack under the author's
                    // feet. Only the id says it was confirmed rather than replaced.
                    return instances != null && instances.size() == 1
                            && instances.get(0).instanceId() == predicted[0];
                })
                .check("and this copy is hearing it: started, and its window", ctx ->
                        "MpAttack".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "started"))
                                && "DamageWindow".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "window"))));

        // 4. the body travelled, on the server
        s.serverWaitUntil("the montage ended on the server", sc ->
                "yes".equals(variableOn(sc.player(EsMpStage.DRIVER), "ended")));
        s.server("the lunge carried the driver's body through its mover", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            double dx = driver.getX() - before[0];
            double dz = driver.getZ() - before[1];
            double travelled = Math.sqrt(dx * dx + dz * dz);
            sc.check("a four-block lunge, less what friction and the ground took: " + travelled
                    + " (dx " + dx + ", dz " + dz + ")", travelled > 2.0 && travelled < 4.5);
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(driver, AnimationBlueprintComponent.class);
            sc.check("and the server's instance is gone",
                    blueprint != null && blueprint.montages().instances().isEmpty());
        });

        // 5. every copy heard it end
        s.client(EsMpStage.DRIVER, "nothing is left playing on the driver's copy", b -> b
                .timeoutMs(15_000)
                .waitUntil("its instance is gone", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                }));
        s.client(EsMpStage.WATCHER, "and so did the watcher's", b -> b
                .timeoutMs(15_000)
                .waitUntil("ended", ctx -> "yes".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "ended")))
                .waitUntil("and nothing is left playing", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                }));
        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    /**
     * The driver's animation component as <b>this</b> client sees it.
     *
     * <p>⚠️ Not {@code EsMpClient.blueprintOf}, which looks under {@code ESMount.BODY}: these
     * fixtures mount under {@code control}, so that helper answers null and every assertion built
     * on it reads as "nothing is playing" rather than "I looked in the wrong place".
     */
    @Nullable
    private static AnimationBlueprintComponent montagesOn(com.lowdragmc.lowdraglib2.uitest.TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
