package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The example character's attack, over a real connection</b> — doc 24 §0's acceptance
 * scenario, on the assets {@link CharacterExample} writes rather than a fixture:
 *
 * <ol>
 *   <li>the driver clicks; their copy plays the attack <b>at once</b>, under a prediction key, and
 *       asks the server with it;</li>
 *   <li>the server plays it under that key on its own tick, and the {@code DamageWindow} opens
 *       <b>there and only there</b> — the clients hear the same notify and take the other exit;</li>
 *   <li>the watcher plays it from the server's record, no further behind than the tick the record
 *       is old; the driver recognises their own play by the key and does not play a second one;</li>
 *   <li>a request the server refuses — here because its copy is already attacking — comes back as
 *       {@code attack_rejected}, and the driver's prediction is taken back.</li>
 * </ol>
 *
 * <p>The refusal is staged the only way it can be without a second network: the server's copy is
 * given a montage <b>the clients are never told about</b> (played without an asset reference, which
 * the replication skips), so the driver's next click is sound on the driver and busy on the server.
 */
@LDLRegister(name = "es_mp_attack", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAttackScenario implements MPScenario {

    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");
    private static final String MOUNT = "body";
    private static final String NAME = "Character";
    private static final String SERVER_POSITION = "es.mp.attack.server_position";
    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it once with `gradlew runClient -PldTest=es_character` "
                    + "(which also refreshes a character built before it could attack), then re-run "
                    + "runMpTest (syncMpAssets copies runs/client/ldlib2 into every multi-process run directory).";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "script", "rpc", "character", "needs-library")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the character prefab", sc -> sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.allClients("and so does each client", b -> b
                .step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(CHARACTER))));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, CHARACTER, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        // which instance the driver predicted, so a later look can tell "confirmed" from "replaced"
        int[] predicted = {0};
        Montage[] attack = new Montage[1];
        int[] served = {0};

        // 1. the click: predicted here, asked for with the key
        s.client(EsMpStage.DRIVER, "the driver wears it and clicks", b -> b
                .step("get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here and takes the controls", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(1_000)
                .step("click", ctx -> EsMpClient.hold(ctx, InputExample.ATTACK_KEY))
                .settleMs(150)
                .step("and let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the attack plays here at once, predicted, under a key (if this never happens, the "
                        + "library's character predates the attack — see the first check's message)", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances = blueprint == null ? null : blueprint.montages().instances();
                    if (instances == null || instances.size() != 1 || instances.get(0).predictionKey() == 0) {
                        return false;
                    }
                    predicted[0] = instances.get(0).instanceId();
                    return true;
                })
                .waitUntil("and this side's script heard it start", ctx ->
                        (NAME + CharacterExample.ATTACK).equals(driverVariable(ctx, InputExample.VAR_ATTACK_STARTED))));

        // 2. the server serves it under the driver's key, and judges the window there
        s.serverWaitUntil("the server played it from the request", sc ->
                variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_SERVED) instanceof Integer id && id > 0);
        s.server("the server's copy carries the driver's key", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            sc.check("one montage instance on the server", instances != null && instances.size() == 1);
            sc.check("under the driver's prediction key, not one of its own",
                    instances != null && !instances.isEmpty() && instances.get(0).predictionKey() != 0);
            sc.check("and nothing was refused",
                    variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_REJECTED) == null);
            served[0] = (Integer) variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_SERVED);
            // the montage itself, in hand for the refusal staged below
            var instance = blueprint == null ? null : blueprint.montages().instance(served[0]);
            attack[0] = instance == null ? null : instance.montage();
            sc.check("the attack montage is in hand", attack[0] != null);
        });
        s.fetch(SERVER_POSITION, "where the server's playhead is", Double.class, sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            return instances == null || instances.isEmpty() ? -1.0 : (double) instances.get(0).position();
        });
        // 3. while it still plays: the driver was confirmed, not duplicated; the watcher plays it
        //    from the record. ⚠️ Before any wait on the window — the montage is short, and every
        //    barrier between here and there is time it spends playing without anyone looking.
        s.client(EsMpStage.DRIVER, "the driver's copy was confirmed, not duplicated", b -> b
                .check("one instance, the one it predicted", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances = blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("driver instances = " + instances + ", predicted " + predicted[0]);
                    return instances != null && instances.size() == 1 && instances.get(0).instanceId() == predicted[0];
                }));
        s.client(EsMpStage.WATCHER, "the watcher's copy plays it from the server's record", b -> b
                .timeoutMs(20_000)
                .waitUntil("the driver's tree reached this copy and the montage is playing here", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    ctx.log("watcher has " + blueprint + ", instances "
                            + (blueprint == null ? "none" : blueprint.montages().instances()));
                    return blueprint != null && !blueprint.montages().instances().isEmpty();
                })
                .check("no further behind the server than the tick its record is old", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    double server = ctx.get(SERVER_POSITION);
                    float here = blueprint.montages().instances().get(0).position();
                    ctx.log("server had " + server + " when asked, the watcher has " + here);
                    return server >= 0 && here >= server - 0.05f;
                })
                .timeoutMs(10_000)
                .waitUntil("its script heard the start", ctx ->
                        (NAME + CharacterExample.ATTACK).equals(driverVariable(ctx, InputExample.VAR_ATTACK_STARTED))));

        // 4. the window: judged on the server, only shown on the clients
        s.serverWaitUntil("the damage window opened on the server, where a hit is judged", sc ->
                CharacterExample.DAMAGE_WINDOW.equals(variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_DAMAGE_WINDOW)));
        s.client(EsMpStage.WATCHER, "the watcher saw the window's effects and never judged it", b -> b
                .timeoutMs(10_000)
                .waitUntil("its effects", ctx ->
                        CharacterExample.DAMAGE_WINDOW.equals(driverVariable(ctx, InputExample.VAR_WINDOW_FX)))
                .check("never the judgement", ctx -> driverVariable(ctx, InputExample.VAR_DAMAGE_WINDOW) == null));
        s.client(EsMpStage.DRIVER, "and so did the driver", b -> b
                .timeoutMs(10_000)
                .waitUntil("its effects", ctx ->
                        CharacterExample.DAMAGE_WINDOW.equals(driverVariable(ctx, InputExample.VAR_WINDOW_FX)))
                .check("never the judgement", ctx -> driverVariable(ctx, InputExample.VAR_DAMAGE_WINDOW) == null));

        // 5. a refusal: the server's copy is busy with something the clients cannot see
        s.serverWaitUntil("the first attack is over on the server", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.server("occupy the server's copy with a montage the clients are never told about", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            int id = blueprint == null || attack[0] == null ? -1 : blueprint.montages().play(attack[0], 1f, 0f, true);
            sc.check("it plays there", id > 0);
        });
        s.client(EsMpStage.DRIVER, "the driver clicks again and is refused", b -> b
                .timeoutMs(10_000)
                .waitUntil("the first attack is over here too", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                })
                .step("click", ctx -> EsMpClient.hold(ctx, InputExample.ATTACK_KEY))
                .settleMs(150)
                .step("and let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the refusal arrived and the prediction was taken back", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    Object rejected = driverVariable(ctx, InputExample.VAR_ATTACK_REJECTED);
                    ctx.log("rejected = " + rejected + ", instances = "
                            + (blueprint == null ? "none" : blueprint.montages().instances()));
                    return rejected instanceof Integer key && key != 0
                            && blueprint != null && blueprint.montages().instances().stream().noneMatch(i -> i.isActive());
                }));
        s.server("the server never served the second one", sc -> {
            sc.check("the refusal was recorded there",
                    variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_REJECTED) instanceof Integer key && key != 0);
            sc.check("and what it served is still the first attack",
                    Integer.valueOf(served[0]).equals(variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_SERVED)));
        });

        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
        s.teardownAllClients("give the keyboard and the camera back", b -> b
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /** The driver's animation component as this client has it — its own, or the proxy it draws. */
    @Nullable
    private static AnimationBlueprintComponent montagesOn(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    /** A variable of the driver's script as this client runs it. */
    @Nullable
    private static Object driverVariable(TestContext ctx, String name) {
        return EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, name);
    }

    @Nullable
    private static AnimationBlueprintComponent serverBlueprint(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
    }

    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
