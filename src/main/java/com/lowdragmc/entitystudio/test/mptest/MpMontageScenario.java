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
 *   <li>a section jump made on the server reaches both copies, and both keep being advanced once
 *       they are there;</li>
 *   <li>the root motion is a layered move in the mover's state, so the body travels on the server
 *       and the watcher's proxy carries the same move rather than being told a position;</li>
 *   <li>every copy hears it end.</li>
 * </ol>
 *
 * <p>Each side is asked what <i>it</i> knows — the scripts report through their own variables and
 * the players through their own instances. What crosses processes is fetched: where the server had
 * the driver before the attack, so the travel can be measured against it, and the prediction key
 * the server is playing under, so the driver can check it against the one it sent up rather than
 * merely against zero.
 *
 * <p>⚠️ <b>The section the server jumps to is one nothing links to</b>
 * ({@link EsMpFixtures#UNREACHABLE_SECTION}). {@code currentSection()} is a function of the
 * playhead, so any section the montage plays through is somewhere a copy arrives on its own — and
 * this scenario used to jump to a section beginning half way through, which the driver's own
 * prediction walked into unaided. See the note on that constant.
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
        s.client(EsMpStage.DRIVER, "the driver's copy plays the attack itself and sends the key up", b -> b.timeoutMs(
                        25_000)
                .waitUntil(
                        "the mount arrives and Begin Play ran",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null)
                .check(
                        "its Call Server RPC was sent",
                        ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent")))
                // ⚠️ Seeded before the check that fills it in. A failed check is RECORDED and the
                // scenario carries on, so a copy that never predicted would leave DRIVER_KEY unset
                // and the driver step below would unbox a null — an error where there should be a
                // plain red check saying the prediction never happened.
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
                    // the number itself, so the server's record can be checked against THIS key
                    // rather than merely against zero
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
        // ⚠️ And it is the driver's OWN key, not merely a non-zero one — which is the whole claim
        // and was not being made. The server's value is fetched to the clients and the driver
        // compares it with what it captured at play time; a key the server invented for itself
        // would pass "!= 0" and fail this.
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
            // ⚠️ Counted, not remembered. The name alone reads the same after one fire and after
            // four, so a window delivered twice — by a dispatch that drained its queue twice, or by
            // a prediction and a record that each ran it — looked exactly like a healthy one.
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
                // ⚠️ This is a replication assertion, not a local one: the bridge that makes this
                // move stands down on a simulated copy, so the only way one can be here is that
                // the authority's move arrived in the replicated MoveState.
                .waitUntil("and its proxy mover carries the root motion as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null
                            && mover.state().layered.moves().stream()
                                    .anyMatch(move -> move instanceof MontageRootMotionMove);
                }));
        // ⚠️⚠️ Something only the server can have decided — and it has to be {@code C}, not {@code
        // B}. {@code currentSection()} is a function of the playhead alone
        // ({@code montage.sectionIndexFromPosition(position)}), so a copy running the attack for
        // itself walks into {@code B} at the hand-over without being told anything at all: "it
        // followed the server into section B, which nothing here asked for" was satisfied by the
        // driver's own prediction, on a fixture where B began half way through. Nothing links to
        // {@link EsMpFixtures#UNREACHABLE_SECTION}, so no playhead reaches it on its own, and the
        // driver being in it is a fact that can only have come down the wire. Without this, GAS's
        // "if locally controlled, ignore the record" — which §4.5 deliberately rejected — would not
        // fail a single check on the driver.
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
            sc.check(
                    "it was NOT already there — nothing gets there on its own",
                    !EsMpFixtures.UNREACHABLE_SECTION.equals(instance.currentSection()));
            sc.check(
                    "and the jump took",
                    blueprint.montages().jumpToSection(EsMpFixtures.UNREACHABLE_SECTION, instance.montage()));
        });
        // both copies at once, so each has the whole of C to see it in rather than one after the
        // other across a barrier
        s.allClients("every copy followed the server into it, and keeps running inside it", b -> b.timeoutMs(15_000)
                .waitUntil("this copy is in the section nothing links to", ctx -> {
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances =
                            blueprint == null ? null : blueprint.montages().instances();
                    ctx.log("sections here = "
                            + (instances == null
                                    ? "none"
                                    : instances.stream()
                                            .map(i -> i.currentSection() + "@" + i.position())
                                            .toList()));
                    return instances != null
                            && instances.size() == 1
                            && EsMpFixtures.UNREACHABLE_SECTION.equals(
                                    instances.get(0).currentSection());
                })
                .step("note where in the montage this copy is", ctx -> ctx.put(POSITION_SEEN, positionOn(ctx)))
                // ⚠️ Two readings a third of a second apart, not one: "it is in C" says the jump
                // arrived, and says nothing at all about whether the copy is still being advanced.
                // A montage frozen at the position the record put it at would satisfy every other
                // check in this scenario, and would look, on screen, like a body stuck mid-lunge.
                // ⚠️ What this proves is that the playhead moves on — by this copy's own advance or
                // by a correction from the next record, which arrive about a second apart. Telling
                // those two apart is not something a scenario at this level can do; that a
                // simulated copy advances its own montages is MontageGameTest's.
                .settleMs(300)
                .step("let it run", ctx -> {})
                .check("and it moved on inside that same section", ctx -> {
                    float wasAt = ctx.get(POSITION_SEEN);
                    AnimationBlueprintComponent blueprint = montagesOn(ctx);
                    var instances =
                            blueprint == null ? null : blueprint.montages().instances();
                    float now = positionOn(ctx);
                    ctx.log("position " + wasAt + " -> " + now + ", section "
                            + (instances == null || instances.isEmpty()
                                    ? "none"
                                    : instances.get(0).currentSection()));
                    return instances != null
                            && instances.size() == 1
                            && now > wasAt + 0.05f
                            && EsMpFixtures.UNREACHABLE_SECTION.equals(
                                    instances.get(0).currentSection());
                }));
        s.client(EsMpStage.DRIVER, "the driver's copy was confirmed, not duplicated", b -> b.check(
                        "still the one instance this copy predicted, mid-play", ctx -> {
                            AnimationBlueprintComponent blueprint = montagesOn(ctx);
                            var instances = blueprint == null
                                    ? null
                                    : blueprint.montages().instances();
                            ctx.log("driver instances = " + instances + ", predicted #" + predicted[0]);
                            // ⚠️ Its identity, not just the count. A merge that played the server's record
                            // as a new montage and let the predicted one blend out would show one instance
                            // a moment later too — and would have restarted the attack under the author's
                            // feet. Only the id says it was confirmed rather than replaced.
                            return instances != null
                                    && instances.size() == 1
                                    && instances.get(0).instanceId() == predicted[0];
                        })
                .check(
                        "and this copy is hearing it: started, and its window",
                        ctx -> "MpAttack".equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "started"))
                                && "DamageWindow"
                                        .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "window")))
                // ⚠️ Once here too, and this copy is where a double would come from: it played the
                // attack itself and was then handed the server's record for the same play. A merge
                // that ran the record's notifies as well as the prediction's would leave `window`
                // reading exactly the same and this count reading two.
                .check("and heard the window open once, not once per copy of the play", ctx -> {
                    Object count = EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "windows");
                    ctx.log("windows heard on the driver = " + count);
                    return count instanceof Number n && Math.abs(n.floatValue() - 1f) < 1e-4f;
                }));

        // 4. the body travelled, on the server
        s.serverWaitUntil("the montage ended on the server", sc -> "yes"
                .equals(variableOn(sc.player(EsMpStage.DRIVER), "ended")));
        // ⚠️ <b>What this number is made of</b>, since the section layout decides it. The clip
        // carries LUNGE_DISTANCE over the whole of ATTACK_SECONDS — 4 blocks over 6 s, two thirds of
        // a block per second of montage <i>advanced</i> — and a section jump is a setPosition, which
        // advances nothing and so carries the body nowhere. A→B is contiguous, so the only skipped
        // time is none: the total advanced is whatever elapsed before the jump plus C's three
        // seconds after it, and the travel is 0.667 × that. For a jump landing anywhere between one
        // second in and the natural end at three, that is 2.7 to 4.0 blocks before friction —
        // inside the window below at both ends, and narrower than the old fixture, which relied on
        // friction to stay under the ceiling. If it ever does go red it will be the LOWER bound, and
        // the honest fix is a longer C, not a smaller number: this is about the body having moved.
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
            // ⚠️ Read again now the whole montage has run, not only at the moment it opened: the
            // check further up caught a window delivered twice on one tick, and this one catches a
            // second opening anywhere later — a section jumped back over it, a record replayed.
            Object count = variableOn(driver, "windows");
            sc.check(
                    "and over the whole play the window opened exactly once: " + count,
                    count instanceof Number n && Math.abs(n.floatValue() - 1f) < 1e-4f);
            // ⚠️ None to bear out, measured: Begin Play plays before the owner's requests are flowing,
            // so the server carries this play's travel itself and the driver never claims any. What
            // is checked is that nothing it did send was refused.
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

    /** How far into the montage this client's copy of the driver is, or -1 with nothing playing. */
    private static float positionOn(com.lowdragmc.lowdraglib2.uitest.TestContext ctx) {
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
