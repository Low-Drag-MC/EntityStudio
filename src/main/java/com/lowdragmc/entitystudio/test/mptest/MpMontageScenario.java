package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * A montage on both sides of a real connection (doc 24 §4.5):
 *
 * <ol>
 *   <li>the driver's copy predicts: {@code Begin Play} plays the attack locally under a prediction key and sends that
 *       key up with {@code Server RPC "attack"};</li>
 *   <li>the server plays it under the same key, on its own tick, and the {@code DamageWindow} opens there, which is
 *       the point, because that is where a hit is judged;</li>
 *   <li>the server's record reaches the watcher, who plays it, and the driver, who knows by the key that the play is
 *       its own and takes nothing from the record (as GAS's owner applies none) — no second play;</li>
 *   <li>a section jump made on the server reaches the watcher, which keeps being advanced once there; the driver keeps
 *       its own way;</li>
 *   <li>the root motion is a layered move in the mover's state, so the body travels on the server and the watcher's
 *       proxy carries the same move rather than being told a position;</li>
 *   <li>every copy hears it end;</li>
 *   <li>a play the server makes under no key — a server-only ability's — reaches the driver too, and so does a section
 *       jump the server makes in it, and its stop.</li>
 * </ol>
 *
 * <p>Each side is asked what it knows: the scripts report through their own variables and the players through their
 * own instances. The server's prediction key is fetched to the driver, so it is checked against the key the driver
 * sent up rather than merely against zero.
 *
 * <p>The section the server jumps to is one nothing links to ({@link EsMpFixtures#UNREACHABLE_SECTION}, which says
 * why).
 */
@LDLRegister(
        name = "es_mp_montage",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpMontageScenario implements MPScenario {

    /** The prediction key the driver played under, and the one the server's record carries. */
    private static final String DRIVER_KEY = "es.mp.montage.driver_key";

    private static final String SERVER_KEY = "es.mp.montage.server_key";
    /** Where a copy's montage was, so a later look can say it has moved on. */
    private static final String POSITION_SEEN = "es.mp.montage.position_seen";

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
        s.allClients(
                "author the same on each client",
                b -> b.step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check(
                            "this client's library has the montage prefab",
                            EsMpFixtures.has(EsMpFixtures.SCRIPT_MONTAGE));
                }));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        // Closed over rather than fetched: fetch() pushes a server value out to the clients, and this is needed only in
        // a later server step. The server lambdas below run in the server process, in order.
        double[] before = new double[2];
        // which instance this copy predicted, so a later look can tell "left alone" from "replaced"
        int[] predicted = {0};
        // the attack as the server has it, for the play it makes under no key at the end
        Montage[] attack = {null};
        String[] attackRef = {""};
        int[] unkeyed = {0};
        s.server("remember where the server has the driver before the attack", sc -> {
            before[0] = sc.player(EsMpStage.DRIVER).getX();
            before[1] = sc.player(EsMpStage.DRIVER).getZ();
        });
        s.server("mount the scripted prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_MONTAGE, "control");
        });

        // 1. the driver predicts, and asks
        s.client(EsMpStage.DRIVER, "the driver's copy plays the attack itself and sends the key up", b -> b.timeoutMs(
                        25_000)
                .waitUntil(
                        "the mount arrives and Begin Play ran",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null)
                .check(
                        "its Call Server RPC was sent",
                        ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent")))
                // Seeded before the check that fills it in. A failed check is recorded and the scenario carries on,
                // so a copy that never predicted would leave DRIVER_KEY unset and the driver step below would unbox a
                // null: an error where there should be a plain red check saying the prediction never happened.
                .step("start with no key of our own", ctx -> ctx.put(DRIVER_KEY, 0))
                .check("and the montage is already playing here, predicted, under a key", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances =
                            blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("driver instances = " + instances);
                    if (instances == null
                            || instances.size() != 1
                            || instances.get(0).predictionKey() == 0) {
                        return false;
                    }
                    predicted[0] = instances.get(0).instanceId();
                    // the number itself, so the server's record can be checked against this key, not just non-zero
                    ctx.put(DRIVER_KEY, instances.get(0).predictionKey());
                    return true;
                }));

        // 2. the server serves it on its own tick, and judges the window there
        s.serverWaitUntil(
                "the server played it from the request",
                sc -> variableOn(sc.player(EsMpStage.DRIVER), "served") instanceof Integer id && id > 0);
        s.server("the server's copy carries the driver's key", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(driver, AnimationBlueprintComponent.class);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            sc.log("server: component " + blueprint + ", instances " + instances + ", served "
                    + variableOn(driver, "served") + ", sent " + variableOn(driver, "sent"));
            sc.check("one montage instance on the server", instances != null && instances.size() == 1);
            sc.check(
                    "under a client's prediction key, not one of its own",
                    instances != null
                            && !instances.isEmpty()
                            && instances.get(0).predictionKey() != 0);
            sc.check(
                    "and the server never predicted: Begin Play took the other exit here",
                    variableOn(driver, "sent") == null);
        });
        // And it is the driver's own key, not merely a non-zero one: a key the server invented for itself would pass
        // "!= 0" and fail this.
        s.fetch(SERVER_KEY, "the prediction key the server's copy is playing under", Double.class, sc -> {
            var blueprint = ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            return instances == null || instances.isEmpty()
                    ? -1d
                    : (double) instances.get(0).predictionKey();
        });
        s.client(
                EsMpStage.DRIVER,
                "and it is this copy's key the server is playing under",
                b -> b.check("the server's record names the very play this copy predicted", ctx -> {
                    double server = ctx.get(SERVER_KEY);
                    int here = ctx.get(DRIVER_KEY);
                    ctx.log("server key " + server + ", the key this copy sent up " + here);
                    return here != 0 && (int) server == here;
                }));
        s.serverWaitUntil(
                "the damage window opened on the server, on the tick, through its handler",
                sc -> "DamageWindow".equals(variableOn(sc.player(EsMpStage.DRIVER), "window")));
        s.server("and it opened exactly once there", sc -> {
            Object count = variableOn(sc.player(EsMpStage.DRIVER), "windows");
            // Counted, not remembered: see EsMpFixtures.montageScript.
            sc.check(
                    "the DamageWindow was heard once, not once-or-more: " + count,
                    count instanceof Number n && Math.abs(n.floatValue() - 1f) < 1e-4f);
        });

        // 3. the watcher plays what the record says; the driver does not play it twice
        s.client(EsMpStage.WATCHER, "the watcher's copy plays it from the server's record", b -> b.timeoutMs(20_000)
                .waitUntil(
                        "the driver's tree reached this copy, with its animation component",
                        ctx -> montagesOn(ctx) != null)
                .step("say what this copy has", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    ctx.log("watcher component " + blueprint + ", instances "
                            + (blueprint == null ? "none" : blueprint.montages().instances()));
                })
                .timeoutMs(20_000)
                .waitUntil("the record arrived and the montage is playing here", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null
                            && !blueprint.montages().instances().isEmpty();
                })
                .check(
                        "this copy did not predict it: its Begin Play took the other exit",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") == null)
                .waitUntil("its script heard the montage start", ctx -> "MpAttack"
                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "started")))
                // A replication assertion, not a local one: the bridge that makes this move stands down on a
                // simulated copy, so one can only be here if the authority's move arrived in the replicated MoveState.
                .waitUntil("and its proxy mover carries the root motion as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null
                            && mover.state().layered.moves().stream()
                                    .anyMatch(move -> move instanceof MontageRootMotionMove);
                }));
        // Read now, while the play is surely still going here (its own end is 3 s in), with the server's record of it
        // already arrived: the watcher, waiting above, has it.
        s.client(
                EsMpStage.DRIVER,
                "the driver's copy took nothing from the record of its own play",
                b -> b.check("still the one instance this copy predicted, mid-play", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances =
                            blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("driver instances = " + instances + ", predicted #" + predicted[0]);
                    // Its identity, not just the count: a merge that played the server's record as a new montage and
                    // let the predicted one blend out would show one instance a moment later too, having restarted the
                    // attack under the author's feet. Only the id says left alone rather than replaced.
                    return instances != null
                            && instances.size() == 1
                            && instances.get(0).instanceId() == predicted[0];
                }));
        // Something only the server can have decided, so C and not B: currentSection() is a function of the playhead
        // alone, and a copy running the attack for itself walks into B without being told anything. No playhead
        // reaches UNREACHABLE_SECTION on its own, so a copy in it can only have been told. The watcher is told, and
        // follows. The driver made this play itself under its key and applies none of the server's record of it — GAS's
        // "if locally controlled, ignore the record" (MontageReplication) — so it keeps its own way: a copy that took
        // the record's section would be in C for the whole of its three seconds.
        s.server("the server jumps its copy to the section nothing links to", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(driver, AnimationBlueprintComponent.class);
            sc.check(
                    "the server still has it to jump",
                    blueprint != null && !blueprint.montages().instances().isEmpty());
            if (blueprint == null || blueprint.montages().instances().isEmpty()) {
                return; // a red check, not a step error on the line below
            }
            var instance = blueprint.montages().instances().get(0);
            attack[0] = instance.montage();
            attackRef[0] = instance.assetRef();
            sc.check(
                    "it was NOT already there — nothing gets there on its own",
                    !EsMpFixtures.UNREACHABLE_SECTION.equals(instance.currentSection()));
            sc.check(
                    "and the jump took",
                    blueprint.montages().jumpToSection(EsMpFixtures.UNREACHABLE_SECTION, instance.montage()));
        });
        // both copies at once, so each has the whole of C to see it in rather than one after the other across a barrier
        s.allClients(
                "the watcher followed the server into it and keeps running there; the driver kept its own way",
                b -> b.timeoutMs(15_000)
                        .waitUntil("the watcher is in the section nothing links to", ctx -> {
                            ctx.log("sections here = " + sectionsOn(ctx));
                            return isDriver(ctx) || inUnreachableSection(ctx);
                        })
                        .step("note where in the montage this copy is", ctx -> ctx.put(POSITION_SEEN, positionOn(ctx)))
                        // Two readings apart: "it is in C" says the jump arrived, not that the copy is still being
                        // advanced. A montage frozen where the record put it would satisfy every other check here and
                        // look like a body stuck mid-lunge. This proves the playhead moves on, by this copy's own
                        // advance or by a correction from the next record (about a second apart); it cannot tell which.
                        // That a simulated copy advances its own montages is MontageGameTest's. On the driver the wait
                        // is what gives the server's record time to arrive (a tick or two) and not be taken.
                        .settleMs(600)
                        .step("let it run", ctx -> {})
                        .check("the watcher moved on inside that section; the driver is not in it", ctx -> {
                            float wasAt = ctx.get(POSITION_SEEN);
                            float now = positionOn(ctx);
                            ctx.log("position " + wasAt + " -> " + now + ", sections " + sectionsOn(ctx));
                            if (isDriver(ctx)) {
                                // its own play, still going its own way or ended on its own — never replaced
                                AnimationBlueprintComponent blueprint = montagesOn(ctx);
                                var instances = blueprint == null
                                        ? null
                                        : blueprint.montages().instances();
                                return instances != null
                                        && (instances.isEmpty()
                                                || (instances.size() == 1
                                                        && instances.get(0).instanceId() == predicted[0]
                                                        && !inUnreachableSection(ctx)));
                            }
                            return now > wasAt + 0.05f && inUnreachableSection(ctx);
                        }));
        s.client(EsMpStage.DRIVER, "the driver's copy heard its own play", b -> b.check(
                        "and this copy is hearing it: started, and its window",
                        ctx -> "MpAttack".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "started"))
                                && "DamageWindow"
                                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "window")))
                // Once here too, and this copy is where a double would come from: it played the attack itself and was
                // then handed the server's record for the same play. A merge that ran the record's notifies as well as
                // the prediction's would leave `window` reading the same and this count reading two.
                .check("and heard the window open once, not once per copy of the play", ctx -> {
                    Object count = EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "windows");
                    ctx.log("windows heard on the driver = " + count);
                    return count instanceof Number n && Math.abs(n.floatValue() - 1f) < 1e-4f;
                }));

        // 4. the body travelled, on the server
        s.serverWaitUntil("the montage ended on the server", sc -> "yes"
                .equals(variableOn(sc.player(EsMpStage.DRIVER), "ended")));
        // What this number is made of, since the section layout decides it. The clip carries LUNGE_DISTANCE over the
        // whole of ATTACK_SECONDS (4 blocks over 6 s, two thirds of a block per second of montage advanced), and a
        // section jump is a setPosition, which advances nothing and carries the body nowhere. A→B is contiguous, so
        // the total advanced is whatever elapsed before the jump plus C's three seconds, and the travel is 0.667 ×
        // that: for a jump between one second in and the natural end at three, 2.7 to 4.0 blocks before friction,
        // inside the window below at both ends. If it ever goes red it will be the lower bound, and the honest fix is
        // a longer C, not a smaller number: this is about the body having moved.
        s.server("the lunge carried the driver's body through its mover", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            double dx = driver.getX() - before[0];
            double dz = driver.getZ() - before[1];
            double travelled = Math.sqrt(dx * dx + dz * dz);
            sc.check(
                    "the lunge carried the body, less what friction and the ground took: " + travelled + " (dx " + dx
                            + ", dz " + dz + ")",
                    travelled > 2.0 && travelled < 4.5);
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(driver, AnimationBlueprintComponent.class);
            sc.check(
                    "and the server's instance is gone",
                    blueprint != null && blueprint.montages().instances().isEmpty());
            // Read again now the whole montage has run: the check further up catches a window delivered twice on one
            // tick, this one a second opening anywhere later (a section jumped back over it, a record replayed).
            Object count = variableOn(driver, "windows");
            sc.check(
                    "and over the whole play the window opened exactly once: " + count,
                    count instanceof Number n && Math.abs(n.floatValue() - 1f) < 1e-4f);
            // None to bear out: Begin Play plays before the owner's requests are flowing, so the server carries this
            // play's travel itself and the driver never claims any. What is checked is that nothing sent was refused.
            EsMpStage.checkMontageClaims(sc, 0);
        });

        // 5. every copy heard it end
        s.client(EsMpStage.DRIVER, "nothing is left playing on the driver's copy", b -> b.timeoutMs(15_000)
                .waitUntil("its instance is gone", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                }));
        s.client(EsMpStage.WATCHER, "and so did the watcher's", b -> b.timeoutMs(15_000)
                .waitUntil("ended", ctx -> "yes".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "ended")))
                .waitUntil("and nothing is left playing", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                }));

        // 6. a play the server makes under no key — as a server-only ability's stagger is — reaches the driver too, and
        // so does what the server then decides about it: ours, where Unreal replicates no montage played outside an
        // ability and its owner applies none of what it does
        s.server("the server plays the attack on the driver under no key", sc -> {
            var blueprint = ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
            unkeyed[0] = blueprint == null || attack[0] == null
                    ? -1
                    : blueprint.montages().play(attack[0], attackRef[0], 1f, 0f, true);
            sc.check("it played", unkeyed[0] > 0);
        });
        s.client(EsMpStage.DRIVER, "the driver's copy plays it from the record", b -> b.timeoutMs(15_000)
                .waitUntil("one play here, under no key", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances =
                            blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("driver instances = " + instances);
                    return instances != null
                            && instances.size() == 1
                            && instances.get(0).predictionKey() == 0;
                }));
        s.server("the server jumps it to the section nothing links to", sc -> {
            var blueprint = ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
            var instance = blueprint == null ? null : blueprint.montages().instance(unkeyed[0]);
            sc.check("still playing there", instance != null && instance.isActive());
            sc.check(
                    "and the jump took",
                    instance != null
                            && blueprint
                                    .montages()
                                    .jumpToSection(EsMpFixtures.UNREACHABLE_SECTION, instance.montage()));
        });
        s.client(EsMpStage.DRIVER, "the driver's copy follows it there", b -> b.timeoutMs(15_000)
                .waitUntil("in the section nothing links to", ctx -> {
                    ctx.log("sections here = " + sectionsOn(ctx));
                    return inUnreachableSection(ctx);
                }));
        s.server("the server stops it", sc -> {
            var blueprint = ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
            sc.check("the stop took", blueprint != null && blueprint.montages().stopInstance(unkeyed[0], 0.1f));
        });
        s.client(EsMpStage.DRIVER, "and the driver's copy stops it too", b -> b.timeoutMs(15_000)
                .waitUntil("nothing is left playing", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                }));
        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    private static boolean isDriver(TestContext ctx) {
        return EsMpStage.DRIVER.equals(ctx.role());
    }

    /** Whether this client's copy of the driver plays one montage, in {@link EsMpFixtures#UNREACHABLE_SECTION}. */
    private static boolean inUnreachableSection(TestContext ctx) {
        AnimationBlueprintComponent blueprint = montagesOn(ctx);
        var instances = blueprint == null ? null : blueprint.montages().instances();
        return instances != null
                && instances.size() == 1
                && EsMpFixtures.UNREACHABLE_SECTION.equals(instances.get(0).currentSection());
    }

    private static String sectionsOn(TestContext ctx) {
        AnimationBlueprintComponent blueprint = montagesOn(ctx);
        var instances = blueprint == null ? null : blueprint.montages().instances();
        return instances == null
                ? "none"
                : instances.stream()
                        .map(i -> i.currentSection() + "@" + i.position())
                        .toList()
                        .toString();
    }

    /**
     * The driver's animation component as this client sees it. Not {@code EsMpClient.blueprintOf}, which looks under
     * {@code ESMount.BODY}: these fixtures mount under {@code control}, so that helper answers null and every assertion
     * built on it reads as "nothing is playing" rather than "I looked in the wrong place".
     */
    @Nullable
    private static AnimationBlueprintComponent montagesOn(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    /** How far into the montage this client's copy of the driver is, or -1 with nothing playing. */
    private static float positionOn(TestContext ctx) {
        AnimationBlueprintComponent blueprint = montagesOn(ctx);
        var instances = blueprint == null ? null : blueprint.montages().instances();
        return instances == null || instances.isEmpty() ? -1f : instances.get(0).position();
    }

    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
