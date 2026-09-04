package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>The example character's attack and roll, over a real connection</b> — doc 24 §0's acceptance
 * scenario, on the assets {@link CharacterExample} writes rather than a fixture:
 *
 * <ol>
 *   <li>the driver clicks; their copy plays the attack <b>at once</b>, under a prediction key, asks
 *       the server with it, and is confirmed rather than duplicated when the record comes back;</li>
 *   <li>the watcher plays it from the server's record, with the attack's root motion arriving as a
 *       layered move in the proxy's mover rather than as a position;</li>
 *   <li>the server plays it under the driver's key on its own tick, and the {@code DamageWindow}
 *       opens <b>there and only there</b> — the clients hear the same notify and take the other
 *       exit;</li>
 *   <li>a request the server refuses — here because its copy is already attacking — comes back as
 *       {@code attack_rejected}, and the driver's prediction is taken back;</li>
 *   <li>a tap of V while walking rolls, by the same three-way agreement — and walking alone does
 *       not, which is the difference between an action's Started and its Triggered.</li>
 * </ol>
 *
 * <p>⚠️ The attack is a real 1.5 s clip and the roll one second, and a segment barrier costs real
 * time — more than either has to spare. So the press and everyone's look at it share <b>one</b>
 * segment, run on both clients at once: the driver's steps press and the watcher's are no-ops, and
 * then both poll for the montage, the watcher already looking when the record lands. Everything
 * that can wait is asserted afterwards through the script variables, which persist. The
 * tick-precise "no further behind the server than its record is old" line is asserted by
 * {@code es_mp_montage} on a three-second fixture, where there is time to fetch the server's
 * playhead between two looks.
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
    private static final String PREDICTED = "es.mp.attack.predicted";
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
        s.client(EsMpStage.DRIVER, "the driver wears it", b -> b
                .step("get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here and takes the controls", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(1_000));
        s.client(EsMpStage.WATCHER, "the watcher can see it", b -> b
                .timeoutMs(25_000)
                .waitUntil("the driver's tree reached this copy", ctx -> montagesOn(ctx) != null));

        // what the server had in hand the moment it served: captured inside the wait, because the
        // step after the next barrier is a second too late for a 1.5 s clip
        int[] served = {0};
        int[] servedKey = {0};
        int[] servedCount = {0};
        Montage[] attack = new Montage[1];

        // 1. the click, and everyone's look at it, in one segment
        s.allClients("the driver clicks and every copy plays the attack", b -> b
                .step("the driver clicks", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.hold(ctx, InputExample.ATTACK_KEY);
                    }
                })
                .settleMs(150)
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("the attack plays on this copy — at once and under a key on the driver, from the record on the watcher "
                        + "(if this never happens on the driver, the library's character predates the attack — see the first check)", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    ctx.log((isDriver(ctx) ? "driver" : "watcher") + " instances " + instances);
                    MontageInstance playing = instances == null ? null : instances.stream()
                            .filter(i -> (NAME + CharacterExample.ATTACK).equals(i.montage().name()) && i.isActive())
                            .findFirst().orElse(null);
                    if (playing == null) {
                        return false;
                    }
                    if (!isDriver(ctx)) {
                        return true;
                    }
                    if (playing.predictionKey() == 0) {
                        return false;
                    }
                    ctx.put(PREDICTED, playing.instanceId());
                    return true;
                })
                // ⚠️ A replication assertion on the watcher: the bridge that makes this move stands
                // down on a simulated copy, so the only way one can be here is that the authority's
                // move arrived in the replicated MoveState. On the driver it is the bridge's own.
                .waitUntil("and this copy's mover carries the lunge as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null && mover.state().layered.moves().stream()
                            .anyMatch(move -> move instanceof MontageRootMotionMove);
                })
                // ⚠️ Long enough for the server's record to have come back to the driver (it is sent
                // the tick the server plays), short enough that the clip is still playing. A record
                // that had NOT recognised the prediction would have played a second instance and
                // blended the predicted one out, and the id would differ.
                .settleMs(400)
                .check("on the driver, the server's record confirmed the prediction rather than replacing it "
                        + "(a watcher has nothing to confirm and passes)", ctx -> {
                    if (!isDriver(ctx)) {
                        return true;
                    }
                    List<MontageInstance> instances = instancesOn(ctx);
                    int predicted = ctx.<Integer>get(PREDICTED);
                    ctx.log("driver instances = " + instances + ", predicted " + predicted);
                    return instances != null && instances.size() == 1
                            && instances.get(0).instanceId() == predicted && instances.get(0).isActive();
                })
                .waitUntil("this copy's script heard it start", ctx ->
                        (NAME + CharacterExample.ATTACK).equals(driverVariable(ctx, InputExample.VAR_MONTAGE_STARTED))));

        // 2. the server: served under the driver's key, judged there and only there
        s.serverWaitUntil("the server played it from the request", sc -> {
            if (!(variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_SERVED) instanceof Integer id) || id <= 0) {
                return false;
            }
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            served[0] = id;
            servedCount[0] = instances == null ? -1 : instances.size();
            servedKey[0] = instances == null || instances.isEmpty() ? 0 : instances.get(0).predictionKey();
            var instance = blueprint == null ? null : blueprint.montages().instance(id);
            attack[0] = instance == null ? null : instance.montage();
            return true;
        });
        s.server("the server's copy carried the driver's key", sc -> {
            sc.check("one montage instance on the server when it served", servedCount[0] == 1);
            sc.check("under the driver's prediction key, not one of its own", servedKey[0] != 0);
            sc.check("and nothing was refused",
                    variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_REJECTED) == null);
            sc.check("the attack montage is in hand for the refusal below", attack[0] != null);
        });
        s.serverWaitUntil("the damage window opened on the server, where a hit is judged", sc ->
                CharacterExample.DAMAGE_WINDOW.equals(variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_DAMAGE_WINDOW)));
        s.allClients("each client saw the window's effects and never judged it", b -> b
                .timeoutMs(10_000)
                .waitUntil("its effects", ctx ->
                        CharacterExample.DAMAGE_WINDOW.equals(driverVariable(ctx, InputExample.VAR_WINDOW_FX)))
                .check("never the judgement", ctx -> driverVariable(ctx, InputExample.VAR_DAMAGE_WINDOW) == null)
                .check("and no refusal", ctx -> driverVariable(ctx, InputExample.VAR_ATTACK_REJECTED) == null));

        // 3. a refusal: the server's copy is busy with something the clients cannot see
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
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                })
                .step("click", ctx -> EsMpClient.hold(ctx, InputExample.ATTACK_KEY))
                .settleMs(150)
                .step("and let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the refusal arrived and the prediction was taken back", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    Object rejected = driverVariable(ctx, InputExample.VAR_ATTACK_REJECTED);
                    ctx.log("rejected = " + rejected + ", instances = " + instances);
                    return rejected instanceof Integer key && key != 0
                            && instances != null && instances.stream().noneMatch(MontageInstance::isActive);
                }));
        s.server("the server never served the second one", sc -> {
            sc.check("the refusal was recorded there",
                    variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_REJECTED) instanceof Integer key && key != 0);
            sc.check("and what it served is still the first attack",
                    Integer.valueOf(served[0]).equals(variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_ATTACK_SERVED)));
        });

        // 4. the roll: a tap of V while walking — predicted, served under the key, and its root
        //    motion carried to the watcher as a layered move rather than a position
        s.serverWaitUntil("the server's copy is idle again", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.allClients("the driver walks and taps V, and every copy rolls", b -> b
                .timeoutMs(10_000)
                .waitUntil("idle on this copy too", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                })
                .step("the driver holds W", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.holdForward(ctx);
                    }
                })
                // walking first, then the tap: the dodge is chorded on Move, which is read a frame late
                .settleMs(600)
                // a chorded action enters evaluation the moment its chord is met, and that is
                // Started — a graph listening to Started rolls on W alone. This copy has watched
                // the driver walk for 600 ms: nothing may have rolled yet.
                .check("walking alone started no roll on this copy", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.stream()
                            .noneMatch(i -> (NAME + CharacterExample.DODGE).equals(i.montage().name()));
                })
                .step("and taps V", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.holdForwardAnd(ctx, InputExample.DODGE_KEY);
                    }
                })
                .settleMs(150)
                .step("and lets go of everything", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("the roll plays on this copy, from its forward section — predicted and under a key on the driver", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    ctx.log((isDriver(ctx) ? "driver" : "watcher") + " instances " + instances);
                    MontageInstance rolling = instances == null ? null : instances.stream()
                            .filter(i -> (NAME + CharacterExample.DODGE).equals(i.montage().name()) && i.isActive())
                            .findFirst().orElse(null);
                    if (rolling == null || rolling.position() >= 0.99f) {
                        return false;
                    }
                    return !isDriver(ctx) || rolling.predictionKey() != 0;
                })
                .waitUntil("and this copy's mover carries the roll as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null && mover.state().layered.moves().stream()
                            .anyMatch(move -> move instanceof MontageRootMotionMove);
                }));
        s.serverWaitUntil("the server served the roll", sc ->
                variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_DODGE_SERVED) instanceof Integer id && id > 0);
        s.server("and refused nothing", sc ->
                sc.check("no roll was rejected", variableOn(sc.player(EsMpStage.DRIVER), InputExample.VAR_DODGE_REJECTED) == null));

        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
        s.teardownAllClients("give the keyboard and the camera back", b -> b
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /** Whether this client is the one holding the keyboard. */
    private static boolean isDriver(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player != null && EsMpStage.DRIVER_NAME.equals(player.getGameProfile().getName());
    }

    /** The driver's animation component as this client has it — its own, or the proxy it draws. */
    @Nullable
    private static AnimationBlueprintComponent montagesOn(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    /** The driver's montage instances on this client, or null before the tree has arrived. */
    @Nullable
    private static List<MontageInstance> instancesOn(TestContext ctx) {
        AnimationBlueprintComponent blueprint = montagesOn(ctx);
        return blueprint == null ? null : blueprint.montages().instances();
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
