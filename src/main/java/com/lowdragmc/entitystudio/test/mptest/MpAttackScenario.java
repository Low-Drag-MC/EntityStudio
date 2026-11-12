package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The example character's attack and roll, over a real connection</b> — doc 24 §0's acceptance
 * scenario, on the assets {@link CharacterExample} writes rather than a fixture:
 *
 * <ol>
 *   <li>the driver clicks; their copy plays the attack <b>at once</b>, under a prediction key, asks
 *       the server with it, and is confirmed rather than duplicated when the record comes back;</li>
 *   <li>the watcher plays it from the server's record, with the attack's root motion arriving as a
 *       layered move in the proxy's mover rather than as a position;</li>
 *   <li>the server plays it under the driver's key on its own tick, and its montage player opens
 *       the {@code DamageWindow} there — the tick-accurate place a hit is judged;</li>
 *   <li>the server mirrors the driver: a press while the server's copy is busy with something the
 *       clients cannot see is still served under the driver's key, and the driver's prediction
 *       stands — nothing takes an unconfirmed prediction back on its own (the example used to
 *       carry an {@code attack_rejected} RPC for exactly this case; it was noise, see
 *       {@code InputExample.attackGraph});</li>
 *   <li>a tap of V while walking rolls, by the same three-way agreement — and walking alone does
 *       not, which is the difference between an action's Started and its Triggered.</li>
 * </ol>
 *
 * <p>Every observation is of the framework's own state — montage instances and their prediction
 * keys, the mover's layered moves, what a montage player's listener is told — and none of a
 * variable the script would have had to write for this scenario's benefit. Where the script's
 * <i>choice</i> is what matters (serving rather than refusing), the effect it has on those is
 * asserted instead.
 *
 * <p>⚠️ The attack is a real 1.5 s clip and the roll one second, and a segment barrier costs real
 * time — more than either has to spare. So the press and everyone's look at it share <b>one</b>
 * segment, run on both clients at once: the driver's steps press and the watcher's are no-ops, and
 * then both poll for the montage, the watcher already looking when the record lands. The
 * tick-precise "no further behind the server than its record is old" line is asserted by
 * {@code es_mp_montage} on a three-second fixture, where there is time to fetch the server's
 * playhead between two looks.
 *
 * <p>The disagreement is staged the only way it can be without a second network: the server's copy
 * is given a montage <b>the clients are never told about</b> (played without an asset reference,
 * which the replication skips), so the driver's next click is sound on the driver and lands on a
 * busy server — which serves it anyway, {@code Stop All Montages} replacing what it was doing.
 */
@LDLRegister(
        name = "es_mp_attack",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAttackScenario implements MPScenario {

    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");
    private static final String MOUNT = "body";
    private static final String NAME = "Character";
    private static final String PREDICTED = "es.mp.attack.predicted";
    /** The dodge instances this copy could already see when the walk ended — none, if all is well. */
    private static final String ROLLS_BEFORE_TAP = "es.mp.attack.rolls_before_tap";

    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it with `gradlew runParTest -PldTest=es_character -PldTestJobs=1` "
                    + "(which also refreshes a character built before it could attack), then re-run "
                    + "runMpTest with -PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "script", "rpc", "character", "needs-library")
                .scenarioTimeoutMs(300_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the character prefab", sc -> sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(CHARACTER))));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, CHARACTER, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        // what the server's montage player reports opening: written on the server thread by its
        // listener, read by later server steps.
        // ⚠️ Kept in a local so teardown can take it off again. It is the one global registration
        // this suite makes with no inverse, and {@code addListener} dedupes by identity — so a
        // second run in the same session would stack a second listener, feeding a {@code
        // serverWindows} nobody reads. Unmounting does carry the player away with the tree, which
        // is what has kept this harmless rather than what makes it right.
        List<String> serverWindows = new CopyOnWriteArrayList<>();
        MontageListener[] windowListener = new MontageListener[1];
        s.server("listen on the server for the damage window", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            sc.check("the server's copy has its animation component", blueprint != null);
            if (blueprint != null) {
                windowListener[0] = new MontageListener() {
                    @Override
                    public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                        serverWindows.add(notifyName);
                    }
                };
                blueprint.montages().addListener(windowListener[0]);
            }
        });
        s.client(EsMpStage.DRIVER, "the driver wears it", b -> b.step("get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here and takes the controls", ctx -> EsMpClient.ownMover(ctx) != null)
                // ⚠️ With a step to hang it off. settleMs binds to the NEXT step and waits after
                // that step's body, so the trailing `.settleMs(1_000)` this replaced was never
                // consumed by anything: the block ended, the builder went with it, and the second
                // the author wanted between taking the controls and the first click never passed.
                .settleMs(1_000)
                .step("let the controls settle before anything is pressed", ctx -> {}));
        s.client(EsMpStage.WATCHER, "the watcher can see it", b -> b.timeoutMs(25_000)
                .waitUntil("the driver's tree reached this copy", ctx -> montagesOn(ctx) != null));

        // what the server had in hand the moment it served: captured inside the wait, because the
        // step after the next barrier is a second too late for a 1.5 s clip
        int[] served = {0};
        int[] servedCount = {0};
        Montage[] attack = new Montage[1];

        // 1. the click, and everyone's look at it, in one segment
        s.allClients("the driver clicks and every copy plays the attack", b -> b.step("the driver clicks", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.hold(ctx, InputExample.ATTACK_KEY);
                    }
                })
                // ⚠️ settleMs binds to the NEXT step and waits after its body, so the hold needs a
                // step of its own to be held for — on the release step it was held for ~60 ms
                .settleMs(150)
                .step("holds it", ctx -> {})
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil(
                        "the attack plays on this copy — at once and under a key on the driver, from the record on the watcher "
                                + "(if this never happens on the driver, the library's character predates the attack — see the first check)",
                        ctx -> {
                            List<MontageInstance> instances = instancesOn(ctx);
                            ctx.log((isDriver(ctx) ? "driver" : "watcher") + " instances " + instances);
                            MontageInstance playing = instances == null
                                    ? null
                                    : instances.stream()
                                            .filter(i -> (NAME + CharacterExample.ATTACK)
                                                            .equals(i.montage().name())
                                                    && i.isActive())
                                            .findFirst()
                                            .orElse(null);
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
                    return mover != null
                            && mover.state().layered.moves().stream()
                                    .anyMatch(move -> move instanceof MontageRootMotionMove);
                })
                // ⚠️ Long enough for the server's record to have come back to the driver (it is sent
                // the tick the server plays), short enough that the clip is still playing. A record
                // that had NOT recognised the prediction would have played a second instance and
                // blended the predicted one out, and the id would differ.
                //
                // ⚠️⚠️ The 400 ms are the substance, so they get a step to hang off. settleMs binds
                // to the NEXT step and waits AFTER that step's body — so as `.settleMs(400).check(..)`
                // the check ran on the default sixty milliseconds, quite possibly before the
                // server's record had been sent at all, and "confirmed rather than replaced" was
                // being asked of a copy that had only ever seen its own prediction.
                .settleMs(400)
                .step("let the server's record make the round trip", ctx -> {})
                .check(
                        "on the driver, the server's record confirmed the prediction rather than replacing it "
                                + "(a watcher has nothing to confirm and passes)",
                        ctx -> {
                            if (!isDriver(ctx)) {
                                return true;
                            }
                            List<MontageInstance> instances = instancesOn(ctx);
                            int predicted = ctx.<Integer>get(PREDICTED);
                            ctx.log("driver instances = " + instances + ", predicted " + predicted);
                            return instances != null
                                    && instances.size() == 1
                                    && instances.get(0).instanceId() == predicted
                                    && instances.get(0).isActive();
                        }));

        // 2. the server: served under the driver's key, the window opened there
        s.serverWaitUntil("the server played it under the driver's key, not one of its own", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            MontageInstance playing = instances == null
                    ? null
                    : instances.stream()
                            .filter(i -> i.predictionKey() != 0 && i.isActive())
                            .findFirst()
                            .orElse(null);
            if (playing == null) {
                return false;
            }
            served[0] = playing.instanceId();
            servedCount[0] = instances.size();
            attack[0] = playing.montage();
            return true;
        });
        s.server("and only that", sc -> {
            sc.check("one montage instance on the server when it served", servedCount[0] == 1);
            sc.check(
                    "the attack montage is in hand for the refusal below",
                    attack[0] != null && (NAME + CharacterExample.ATTACK).equals(attack[0].name()));
        });
        s.serverWaitUntil(
                "the damage window opened on the server, where a hit is judged",
                sc -> serverWindows.contains(CharacterExample.DAMAGE_WINDOW));

        // 3. the server mirrors the client. Busy with something the clients cannot see, it still
        //    serves the next press under the driver's key, and what the driver predicted stands:
        //    the press is the driver's decision, and nothing takes an unconfirmed prediction back
        //    on its own (doc 24 §7 — there is no rejection RPC in the example any more).
        s.serverWaitUntil("the first attack is over on the server", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.server("occupy the server's copy with a montage the clients are never told about", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            int id = blueprint == null || attack[0] == null
                    ? -1
                    : blueprint.montages().play(attack[0], 1f, 0f, true);
            sc.check("it plays there", id > 0);
        });
        s.client(EsMpStage.DRIVER, "the driver clicks again and is served, not refused", b -> b.timeoutMs(10_000)
                .waitUntil("the first attack is over here too", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                })
                .timeoutMs(3_000)
                .waitUntil("click again: the second attack is predicted here, under a key", ctx -> {
                    if (ctx.get("es.mp.attack.second_click", null) == null) {
                        ctx.put("es.mp.attack.second_click", System.nanoTime());
                        EsMpClient.hold(ctx, InputExample.ATTACK_KEY);
                        return false;
                    }
                    long since = System.nanoTime() - ctx.<Long>get("es.mp.attack.second_click");
                    if (since > 150_000_000L && ctx.get("es.mp.attack.second_release", null) == null) {
                        ctx.put("es.mp.attack.second_release", true);
                        EsMpClient.release(ctx);
                    }
                    // ⚠️ The click lives inside this wait, pressed on its first poll and released
                    // 150 ms later, rather than as two steps before it: written as steps, the
                    // second click of this scenario never produced a prediction, while the same
                    // steps did for the first. Not run down; acting and looking in one wait is the
                    // shape that has held every time.
                    List<MontageInstance> instances = instancesOn(ctx);
                    ctx.log("second click +" + since / 1_000_000 + "ms: " + instances);
                    MontageInstance predicted = instances == null
                            ? null
                            : instances.stream()
                                    .filter(i -> i.predictionKey() != 0 && i.isActive())
                                    .findFirst()
                                    .orElse(null);
                    if (predicted != null) {
                        ctx.put("es.mp.attack.second_id", predicted.instanceId());
                    }
                    return predicted != null;
                })
                // ⚠️ Long enough for a refusal to have come back had there been one — the graph
                // that had one took the prediction back within a round trip — and well short of
                // the clip's own 1.5 s, so "still playing" cannot be the clip merely not being over.
                .settleMs(600)
                .step("give a refusal the round trip it would have needed", ctx -> {})
                .check("and the prediction stands: nothing took it back", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    int second = ctx.get("es.mp.attack.second_id");
                    ctx.log("600 ms after the second click: " + instances);
                    return instances != null
                            && instances.stream().anyMatch(i -> i.instanceId() == second && i.isActive());
                }));
        s.serverWaitUntil(
                "the server served the second one under the driver's key, in place of what it was busy with", sc -> {
                    AnimationBlueprintComponent blueprint = serverBlueprint(sc);
                    var instances =
                            blueprint == null ? null : blueprint.montages().instances();
                    return instances != null
                            && instances.stream().anyMatch(i -> i.predictionKey() != 0 && i.isActive())
                            && instances.stream().noneMatch(i -> i.predictionKey() == 0 && i.isActive());
                });

        // 4. the roll: a tap of V while walking — predicted, served under the key, and its root
        //    motion carried to the watcher as a layered move rather than a position
        s.serverWaitUntil("the server's copy is idle again", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.allClients("the driver walks and taps V, and every copy rolls", b -> b.timeoutMs(10_000)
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
                //
                // ⚠️ The 600 ms are the substance of the check below, so they hang off a step of
                // their own. settleMs binds to the NEXT step and waits AFTER its body, so
                // `.settleMs(600).check(..)` asked "has walking started a roll?" after the default
                // sixty milliseconds — three frames — and then waited 600 ms with nobody looking.
                .settleMs(600)
                .step("watch the driver walk, touching nothing else", ctx -> {})
                // a chorded action enters evaluation the moment its chord is met, and that is
                // Started — a graph listening to Started rolls on W alone. This copy has watched
                // the driver walk for 600 ms: nothing may have rolled yet.
                .check("walking alone started no roll on this copy", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    ctx.log("after the walk: " + instances);
                    // ⚠️ Remembered as well as asserted, so the wait below cannot be satisfied by a
                    // roll that started during the walk — a check records a failure and lets the
                    // scenario carry on, and the next thing that happens is a wait for exactly the
                    // instance that should not exist yet
                    ctx.put(
                            ROLLS_BEFORE_TAP,
                            instances == null
                                    ? List.of()
                                    : instances.stream()
                                            .filter(i -> (NAME + CharacterExample.DODGE)
                                                    .equals(i.montage().name()))
                                            .map(MontageInstance::instanceId)
                                            .toList());
                    return instances != null
                            && instances.stream().noneMatch(i -> (NAME + CharacterExample.DODGE)
                                    .equals(i.montage().name()));
                })
                .step("and taps V", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.holdForwardAnd(ctx, InputExample.DODGE_KEY);
                    }
                })
                .settleMs(150)
                .step("holds it", ctx -> {})
                .step("and lets go of everything", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil(
                        "the roll plays on this copy, from its forward section — predicted and under a key on the driver",
                        ctx -> {
                            List<MontageInstance> instances = instancesOn(ctx);
                            ctx.log((isDriver(ctx) ? "driver" : "watcher") + " instances " + instances);
                            List<Integer> before = ctx.get(ROLLS_BEFORE_TAP);
                            MontageInstance rolling = instances == null
                                    ? null
                                    : instances.stream()
                                            .filter(i -> (NAME + CharacterExample.DODGE)
                                                            .equals(i.montage().name())
                                                    && i.isActive())
                                            // ⚠️ Not one that was already there when the walk ended: this wait is
                                            // the other half of "walking alone started no roll", and without the
                                            // filter a roll the walk had wrongly started would satisfy it
                                            .filter(i -> !before.contains(i.instanceId()))
                                            .findFirst()
                                            .orElse(null);
                            if (rolling == null || rolling.position() >= 0.99f) {
                                return false;
                            }
                            return !isDriver(ctx) || rolling.predictionKey() != 0;
                        })
                .waitUntil("and this copy's mover carries the roll as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null
                            && mover.state().layered.moves().stream()
                                    .anyMatch(move -> move instanceof MontageRootMotionMove);
                }));
        s.serverWaitUntil("the server played the roll under the driver's key", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            return instances != null
                    && instances.stream()
                            .anyMatch(i -> (NAME + CharacterExample.DODGE)
                                            .equals(i.montage().name())
                                    && i.predictionKey() != 0);
        });

        // two attacks and the roll — the second attack served on a busy server — every one's travel
        // borne out by the server's own play of it. Settled first: the roll's START rides a request
        // the server may not have simulated yet the moment its play is seen.
        s.serverSettle(10);
        s.server("the server bore out every travel the driver asked for", sc -> EsMpStage.checkMontageClaims(sc, 3));
        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
        s.teardownAllClients("give the keyboard and the camera back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            // the listener first, and guarded: teardown runs after success, failure AND abort, so
            // the tree it was attached to may already be gone
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            if (blueprint != null && windowListener[0] != null) {
                blueprint.montages().removeListener(windowListener[0]);
            }
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /** Whether this client is the one holding the keyboard. */
    private static boolean isDriver(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player != null
                && EsMpStage.DRIVER_NAME.equals(player.getGameProfile().getName());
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

    @Nullable
    private static AnimationBlueprintComponent serverBlueprint(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
    }
}
