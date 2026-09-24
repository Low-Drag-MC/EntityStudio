package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredInputExample;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import org.jetbrains.annotations.Nullable;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Somebody else's combo, watched from the other machine.</b>
 *
 * <p>The withered character's light chain is the busiest thing this project can put on a body: three
 * montage stages linked by a combo window, each carrying real root motion, on a mover that is also
 * running a locomotion blend space. What a <i>second</i> player sees of all that is the question
 * this answers, and it is the question a person asks about a multiplayer game first.
 *
 * <h2>⚠️ It needs the seeded library</h2>
 *
 * <p>{@code entitystudio:withered} is built by {@code /entitystudio_example withered} out of an
 * <b>imported</b> {@code withered.glb} — a source model, not something code can conjure. So this
 * scenario mounts a prefab that has to already be in each run directory, which is exactly what
 * {@code syncMpAssets} is for:
 *
 * <pre>gradlew runMpTest -PldMpTest=es_mp_withered_combo -PldMpSeedFrom=runs/uiTestShard0/ldlib2</pre>
 *
 * <p>⚠️ Without a library carrying it, the mount lands on nothing and the checks below say so by
 * name rather than by timing out — see {@code es_mp_missing_prefab}, which is about that case.
 *
 * <h2>⭐ What the numbers are for</h2>
 *
 * <p>Sampled <b>once per rendered frame</b> ({@link ESFrameDriver#frame} — a poll is not a frame,
 * and counting polls is what made every earlier smoothness figure in this suite meaningless). The
 * per-frame step is the number to read beside the knock-up's: montage travel moves a body a small
 * fraction of a block per tick and a knock-up moves more than a block, and almost everything about
 * how coarse each looks follows from that alone.
 */
@LDLRegister(name = "es_mp_withered_combo", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWitheredComboScenario implements MPScenario {

    /** What {@code /entitystudio_example withered} writes. */
    private static final ResourceLocation WITHERED = PrefabLoader.defaultId("withered");
    private static final String MOUNT = "body";

    private static final String DRAWN = "es.mp.combo.drawn";
    private static final String LAST_FRAME = "es.mp.combo.last_frame";
    private static final String MOUNTED = "es.mp.combo.mounted";

    /** Frames to watch per swing. About two seconds at 60fps, which spans a chain. */
    private static final int FRAMES = 120;

    /**
     * Where the server had the driver when the chain started.
     *
     * <p>A field rather than the context, because these two steps run on the <b>server</b> and the
     * scenario's context belongs to a client.
     */
    private double serverStartX;
    private double serverStartZ;
    /** How many light clicks before the heavy, and how far apart — inside the combo window. */
    private static final int LIGHTS = 2;
    private static final int BETWEEN_SWINGS_MS = 700;

    /** Which stage the heavy came in at, read on the driver and checked a step later. */
    private static final String HEAVY_SECTION = "es.mp.withered.heavy_section";
    /** The light chain's opening stage, so "it advanced" can be asked without naming stages. */
    private static final String FIRST_STAGE = "es.mp.withered.first_stage";
    /** Which stage the light chain was on when the heavy was asked for — the combo table's input. */
    private static final String STAGE_AT_CLICK = "es.mp.withered.stage_at_click";

    /** How many dodges to take at a walk — enough that a once-in-a-while fault has to show. */
    private static final int DODGES = 3;
    /** Latch for the dodge wait's one diagnostic line — a predicate is polled every frame. */
    private static final String SAID_NO_DODGE = "es.mp.withered.said_no_dodge";
    /** Every montage the WATCHER played, recorded by a listener rather than sampled. */
    private static final String WATCHER_SAW = "es.mp.withered.watcher_saw";

    private int dodgeCorrections;
    private int lightCorrections;
    private double speedAfterLight;

    /** The stage the dodge is playing, or null while no dodge is on the mesh. */
    @Nullable
    private static String dodgeSection(TestContext ctx) {
        var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
        if (blueprint == null) {
            return null;
        }
        return blueprint.montages().instances().stream()
                .filter(instance -> instance.montage().name().endsWith("Dodge"))
                .map(instance -> instance.currentSection())
                .findFirst().orElse(null);
    }

    /**
     * The stage the heavy is playing on this client, or null while no heavy is on the mesh.
     *
     * <p>Matched on the montage's <b>name</b> ending in "Heavy" rather than on a reference, because
     * what a library resolves a montage by is a file path on the machine that wrote it.
     */
    /** The stage the light chain is on, or null while no light is playing. */
    @Nullable
    private static String lightSection(TestContext ctx) {
        var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
        if (blueprint == null) {
            return null;
        }
        return blueprint.montages().instances().stream()
                .filter(instance -> instance.montage().name().endsWith("Light") && instance.isActive())
                .map(instance -> instance.currentSection())
                .findFirst().orElse(null);
    }

    /** Every montage on the mesh and the stage it is in — for the one question the table reads. */
    private static String lightState(TestContext ctx) {
        var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
        if (blueprint == null) {
            return "no blueprint";
        }
        var instances = blueprint.montages().instances();
        if (instances.isEmpty()) {
            return "nothing playing";
        }
        StringBuilder out = new StringBuilder();
        for (var instance : instances) {
            out.append(instance.montage().name()).append('@').append(instance.currentSection())
                    .append(instance.isActive() ? "" : "(blending out)").append(' ');
        }
        return out.toString().trim();
    }

    @Nullable
    private static String heavySection(TestContext ctx) {
        var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
        if (blueprint == null) {
            return null;
        }
        return blueprint.montages().instances().stream()
                .filter(instance -> instance.montage().name().endsWith("Heavy"))
                .map(instance -> instance.currentSection())
                .findFirst().orElse(null);
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "movement", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // ⚠️ Side-on. A body swinging straight at or away from the camera shows none of how evenly
        // its root motion is carrying it, which is the whole measurement.
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 2, 90f));
        s.serverSettle(20);

        s.server("mount the withered character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            // ⚠️⚠️ Take an earlier scenario's prefab off first: two mounts that both control the
            // host are two movers driving one body, and the leftover has no input producer here, so
            // it brakes every tick against the one that is walking. See MpDodgeScenario, which is
            // where that was measured.
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, WITHERED, "replace");
            sc.put(MOUNTED, true);
        });
        s.serverSettle(40);

        // ⚠️⚠️ FIRST person, and it is the subject of the screenshot that decides it. This client
        // wears no tree, so there is nothing of its own worth drawing — and in third person its own
        // player model sits in the middle of the frame, between the camera and the only thing this
        // scenario is a picture of. Reported as "看不太清，都被本人的模型挡住了".
        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b
                .step("out of its own way, facing them", ctx -> {
                    EsMpClient.firstPerson(ctx);
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                })
                .settleMs(600)
                .timeoutMs(25_000)
                .waitUntil("the character has arrived on this client", ctx ->
                        EsMpClient.mountCount(ctx, EsMpStage.DRIVER_NAME) > 0)
                .screenshot("80_before_the_chain"));

        // ⚠️ Third person on the driver too: the withered controls are third-person only, which
        // WitheredInputExample's context says at length — in first person the clicks do nothing and
        // this would look like the chain being broken.
        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b
                .step("behind the shoulder", EsMpClient::thirdPerson)
                .settleMs(400)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting",
                        ctx -> EsMpClient.ownMover(ctx) != null));

        /*
         * ⭐⭐⭐ Every montage this side actually PLAYS, recorded as it happens.
         *
         * Reported by eye: "withered 的第二个 montage 在观察者这直接丢失了，然后还看 withered 瞬移了
         * 一段". Those two are one fault — a body carried by travel whose animation never arrived is
         * a body that slides — and nothing in this suite could see it, because every check here
         * asks the DRIVER what it played and the watcher only ever got asked how evenly it drew.
         *
         * ⚠️ A listener rather than a poll: a montage that starts and ends between two frames is
         * invisible to sampling, and "it was missing" is exactly the case where it never draws.
         */
        s.client(EsMpStage.WATCHER, "open a window on what it draws", b -> b
                .step("start", ctx -> {
                    ctx.put(DRAWN, new ArrayList<Double>());
                    ctx.put(LAST_FRAME, -1);
                })
                .step("and listen for every montage that reaches this side", ctx -> {
                    var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
                    ctx.check("the watcher built the driver's animation component", blueprint != null);
                    if (blueprint != null) {
                        List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
                        ctx.put(WATCHER_SAW, seen);
                        blueprint.montages().addListener(new MontageListener() {
                            @Override
                            public void onMontageStarted(MontageInstance instance) {
                                seen.add(instance.montage().name());
                            }
                        });
                    }
                }));

        // ⚠️ On the driver too, and in its own JVM: MoveDebug's switch is a plain static, so the
        // server turning it on says nothing here. Without this the montage-event lines only exist
        // for one end, and the whole point of them is lining the two ends' seqs up against each
        // other — which is exactly what a PLAYHEAD disagreement is about.
        s.client(EsMpStage.DRIVER, "log what this end does with its montage requests",
                b -> b.step("on", ctx -> MoveDebug.logCorrections = true));

        /*
         * ⚠️ A swing nobody counts, first. The FIRST montage of a session decodes its clips on the
         * spot — about 190 ms — which is long enough that the client misses ticks, bursts them, and
         * overruns the server's request queue, so the server starts that montage's travel several
         * ticks late and corrects the owner for it. That is a real fault and a different one, and
         * it would otherwise land on whichever swing happened to be first. MpDodgeScenario pays the
         * same toll the same way.
         */
        s.client(EsMpStage.DRIVER, "warm the clips with a chain nobody is counting", b -> b
                .step("click", ctx -> EsMpClient.hold(ctx, WitheredInputExample.ATTACK_KEY))
                .settleMs(60)
                .step("let go", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("the light played", ctx -> lightSection(ctx) != null)
                // ⚠️ The HEAVY too, and that is not thoroughness: the toll is paid per montage, on
                // its own first play. Warming only the light left the heavy to pay it inside the
                // counted window, which is one correction — sometimes two — every run.
                .step("right click", ctx -> EsMpClient.hold(ctx, WitheredInputExample.HEAVY_KEY))
                .settleMs(60)
                .step("let go", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("the heavy played", ctx -> heavySection(ctx) != null)
                .timeoutMs(20_000)
                .waitUntil("and everything finished", ctx -> {
                    var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                })
                // ⚠️ The dodge pays the same toll on its own first play, and it is counted further
                // down — so it is warmed here with the rest.
                .step("and a dodge", EsMpClient::holdForwardAndSneak)
                .settleMs(120)
                .step("let go", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("the dodge played", ctx -> dodgeSection(ctx) != null)
                .timeoutMs(20_000)
                .waitUntil("and everything finished again", ctx -> {
                    var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                }));

        // ⭐⭐⭐ From here on, every correction the server sends the driver is counted — see the
        // check at the end of the chain, which is the one this scenario is really for.
        s.server("start counting what the server has to correct", sc -> {
            MoveDebug.reset();
            // ⚠️ And logging it, so a failure here arrives with the blame line rather than a number:
            // the server prints what it disagreed about, which is the whole of the diagnosis.
            MoveDebug.logCorrections = true;
            var driver = sc.player(EsMpStage.DRIVER);
            serverStartX = driver == null ? Double.NaN : driver.getX();
            serverStartZ = driver == null ? Double.NaN : driver.getZ();
        });

        /*
         * ⚠️⚠️⚠️ Driven by the STAGE the chain has reached, not by a stopwatch.
         *
         * The first version clicked and then waited a flat 700 ms. Measured: by the second click
         * the mesh reported "nothing playing" — the stage had ended and each click started a fresh
         * chain, so the heavy that followed correctly came in at stage "0" and the scenario read
         * that as the combo table being broken. It was the scenario being broken.
         *
         * A combo is a chain because each input lands while the previous stage is still running, so
         * that is what this waits for. Clicking promptly is safe: an input arriving before the
         * window opens is held by the example's press buffer rather than dropped.
         */
        s.client(EsMpStage.DRIVER, "light 1", b -> b
                .step("click", ctx -> EsMpClient.hold(ctx, WitheredInputExample.ATTACK_KEY))
                .settleMs(60)
                .step("let go", EsMpClient::release)
                .timeoutMs(20_000)
                // ⚠️ "a stage is playing", not a stage by name. The first version waited for "0"
                // and timed out: the heavy's stages are named for how many lights came before it,
                // but the LIGHT's are named for its own clips, and assuming the two share a naming
                // scheme is assuming something nobody wrote down.
                .waitUntil("the first stage is on the mesh", ctx -> lightSection(ctx) != null)
                .step("remember which stage that is", ctx -> ctx.put(FIRST_STAGE, lightSection(ctx))));

        s.client(EsMpStage.DRIVER, "light 2, while the first is still running", b -> b
                .step("click", ctx -> EsMpClient.hold(ctx, WitheredInputExample.ATTACK_KEY))
                .settleMs(60)
                .step("let go", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("the chain advanced to the next stage", ctx -> {
                    String stage = lightSection(ctx);
                    return stage != null && !stage.equals(ctx.get(FIRST_STAGE));
                }));

        /*
         * ⭐⭐⭐ Light, light, HEAVY — the combo table, driven the way a player drives it.
         *
         * The heavy's section name <b>is how many lights came before it</b>: the table reads the
         * stage that is playing rather than counting clicks, because a right click cancels the
         * stage it queued and a stage that never played must not be counted. So two lights then a
         * right click has to land on section "2", and that is what is asserted below — a heavy
         * that played its opening section instead would look identical on screen and be the whole
         * combo table not working.
         *
         * ⚠️ And it is QUEUED, not immediate: a right click inside a light's window waits for the
         * stage boundary rather than cutting it. So the wait below is for the heavy to appear, not
         * for the click to have been taken.
         */
        s.client(EsMpStage.DRIVER, "and a heavy to finish the chain", b -> b
                // ⚠️ What the light chain is doing AT THE MOMENT of the right click is the whole
                // input to the combo table: the heavy's stage is read off the stage that is
                // playing, so "nothing is playing" and "stage 2 is playing" give different heavies.
                .step("what is playing when the heavy is asked for", ctx -> {
                    ctx.log("at the right click, light = " + lightState(ctx));
                    ctx.put(STAGE_AT_CLICK, lightSection(ctx));
                })
                .step("right click", ctx -> EsMpClient.hold(ctx, WitheredInputExample.HEAVY_KEY))
                .settleMs(60)
                .step("let go", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("the heavy reaches the mesh", ctx -> heavySection(ctx) != null)
                .step("say which stage it came in at", ctx ->
                        ctx.put(HEAVY_SECTION, heavySection(ctx)))
                .screenshot("82_the_heavy"));

        s.client(EsMpStage.DRIVER, "check the combo table picked the right stage", b -> b
                /*
                 * ⚠️⚠️ Against the stage the chain was ACTUALLY on when the right click landed, not
                 * against the number of times this scenario clicked. That is the rule the combo
                 * table implements — the heavy's stage is the stage that was playing, because a
                 * right click cancels the light it queued and a light that never played must not be
                 * counted — and writing the expected number in by hand instead made this check fail
                 * on the run where the second light had not quite reached its stage yet. A test
                 * that restates the rule cannot tell you the rule is broken.
                 */
                .check("the heavy played the stage the light chain had reached", ctx -> {
                    String section = ctx.get(HEAVY_SECTION);
                    String atClick = ctx.get(STAGE_AT_CLICK);
                    ctx.log("the heavy came in at section '" + section + "'; the light chain was on '"
                            + atClick + "' when the heavy was asked for");
                    return section != null && section.equals(atClick);
                }));

        // ⚠️ And then walk, because "the montage ended and the body carried on" is the part a
        // player feels and no check in this file was making: the travel has to hand back to the
        // walking mode rather than leaving the body stuck or sliding.
        s.client(EsMpStage.DRIVER, "walk out of it", b -> b
                .timeoutMs(20_000)
                .waitUntil("the chain is over", ctx -> {
                    var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                })
                .step("hold W", EsMpClient::holdForward)
                .settleMs(1200)
                .step("let go", EsMpClient::release));

        /*
         * ⭐⭐⭐ Two things a player does constantly and nothing here was measuring, both of the same
         * shape: <b>a montage that begins and ends while a movement key is never released</b>.
         *
         * That is the case where the travel has to hand the body back to the walking mode cleanly.
         * A montage cut by the next one — which is all the chain above does — never exercises it,
         * and it is exactly where the reported "翻滚完会闪回一段距离" lived. Each window is counted
         * on its own, so a failure names which of the two broke.
         */
        s.server("count what dodging while walking costs", sc -> MoveDebug.reset());
        for (int dodge = 0; dodge < DODGES; dodge++) {
            s.client(EsMpStage.DRIVER, "dodge " + (dodge + 1) + ", walking into it", b -> b
                    // ⚠️⚠️ W and sneak go down TOGETHER, and then W stays. Holding W first and
                    // adding sneak half a second later never produced a dodge at all — measured,
                    // the mesh reported "nothing playing" for the full twenty seconds — while this
                    // order fires it every time, which is also the order the warm-up above uses.
                    // What the test is about is the other end anyway: W is still down while the
                    // dodge plays and after it ends, which is the hand-back this exists to check.
                    .step("hands off", EsMpClient::release)
                    .settleMs(200)
                    .step("W and sneak together", EsMpClient::holdForwardAndSneak)
                    .settleMs(120)
                    .step("drop sneak only, keep walking", EsMpClient::holdForward)
                    .step("clear the diagnosis latch", ctx -> ctx.put(SAID_NO_DODGE, false))
                    .timeoutMs(20_000)
                    // ⚠️ A wait that times out reports only the sentence it was given. One line of
                    // what WAS on the mesh separates "the dodge never fired" from "it fired under
                    // a name this does not match" — see the latch, which is there because a
                    // waitUntil predicate is polled every frame.
                    .waitUntil("the dodge reached the mesh", ctx -> {
                        if (dodgeSection(ctx) != null) {
                            return true;
                        }
                        if (!Boolean.TRUE.equals(ctx.get(SAID_NO_DODGE))) {
                            ctx.put(SAID_NO_DODGE, true);
                            ctx.log("no dodge yet; on the mesh: " + lightState(ctx));
                        }
                        return false;
                    })
                    .timeoutMs(20_000)
                    .waitUntil("and ended by itself", ctx -> dodgeSection(ctx) == null)
                    // still walking, which is the half that was reported broken
                    .settleMs(400));
        }
        s.server("what the dodges cost", sc -> {
            dodgeCorrections = MoveDebug.serverCorrections();
            sc.log("over " + DODGES + " dodges taken at a walk the server corrected the driver "
                    + dodgeCorrections + " time(s)");
        });

        s.server("count what a light taken at a walk costs", sc -> MoveDebug.reset());
        s.client(EsMpStage.DRIVER, "a light with W held down the whole time", b -> b
                .step("hold W", EsMpClient::holdForward)
                .settleMs(500)
                .step("left click, W still down", ctx ->
                        EsMpClient.holdForwardAnd(ctx, WitheredInputExample.ATTACK_KEY))
                .settleMs(60)
                .step("release the mouse only, W stays", EsMpClient::holdForward)
                .timeoutMs(20_000)
                .waitUntil("the light reached the mesh", ctx -> lightSection(ctx) != null)
                .timeoutMs(20_000)
                .waitUntil("and ran out on its own", ctx -> {
                    var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
                    return blueprint != null && blueprint.montages().instances().isEmpty();
                })
                // ⚠️ W re-asserted after the waits. A held key is an override that survives, but
                // `player.input` is an object vanilla owns and a wait that runs for seconds is long
                // enough for it to have been replaced — measured, the server had the body at a dead
                // stop with W supposedly down. Re-pressing costs nothing and makes the window this
                // measures the one it claims to.
                .step("W again, to be sure", EsMpClient::holdForward)
                // long enough for the walking mode to have taken the body back over
                .settleMs(600));
        /*
         * ⚠️⚠️ WAITED for, not sampled once after a settle. The travel hands the body back with
         * {@code finish.stop()} — a lunge ends where it lands — so the walk restarts from zero and
         * takes a couple of ticks to climb; a single reading taken at a fixed moment is racing that
         * climb and read 2.75 b/s (exactly one tick of acceleration) often enough to be a coin
         * flip. What is being asserted is that the walk <b>comes back</b>, and that is a question
         * with an answer, not a moment.
         */
        s.serverWaitUntil("the walk comes back after the montage", sc -> {
            var mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() > 4.0f;
        });
        s.server("what the light cost, and whether the walk came back", sc -> {
            lightCorrections = MoveDebug.serverCorrections();
            var mover = EsMpStage.driverMover(sc);
            speedAfterLight = mover == null ? Double.NaN : mover.horizontalSpeed();
            sc.log("a light taken at a walk cost " + lightCorrections
                    + " correction(s), and the body is now going " + speedAfterLight + " b/s");
            // ⚠️ The whole state, not just the number: "it is going 2.75" and "it is going 2.75
            // because something zeroed it a tick ago and it is climbing again" are different
            // findings, and only the second says what to fix.
            sc.log("SERVER after the light: " + MoveDebug.terms(mover));
        });
        s.client(EsMpStage.DRIVER, "hands off", b -> b.step("release", EsMpClient::release));

        s.client(EsMpStage.WATCHER, "every montage the chain contains reached this side", b -> b
                .check("the watcher played a light, a heavy and a dodge", ctx -> {
                    List<String> seen = ctx.get(WATCHER_SAW);
                    ctx.log("the watcher played: " + seen);
                    if (seen == null) {
                        return false;
                    }
                    boolean light = seen.stream().anyMatch(n -> n.endsWith("Light"));
                    boolean heavy = seen.stream().anyMatch(n -> n.endsWith("Heavy"));
                    boolean dodge = seen.stream().anyMatch(n -> n.endsWith("Dodge"));
                    return light && heavy && dodge;
                })
                // ⭐ And more than one light: the report was that the SECOND montage went missing,
                // which a check for "a light arrived" would pass straight over.
                .check("more than one light reached the watcher", ctx -> {
                    List<String> seen = ctx.get(WATCHER_SAW);
                    long lights = seen == null ? 0
                            : seen.stream().filter(n -> n.endsWith("Light")).count();
                    ctx.log("lights the watcher played: " + lights);
                    return lights >= 2;
                }));

        s.client(EsMpStage.WATCHER, "what it drew while the chain ran", b -> {
            b.timeoutMs(30_000).waitUntil("a chain's worth of frames", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                int frame = ESFrameDriver.frame();
                if (frame == ctx.<Integer>get(LAST_FRAME)) {
                    return drawn.size() >= FRAMES;
                }
                ctx.put(LAST_FRAME, frame);
                Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                if (driver != null) {
                    drawn.add(drawnZ(ctx, driver));
                    // ⚠️⚠️ Aimed every frame, not once before the shutter. Re-aiming in a step
                    // swings the whole view in one go, and in first person that is indistinguishable
                    // from the CAMERA teleporting — reported as "观察者会自己瞬移一个位置". Tracking
                    // costs nothing here (this poll already runs per frame) and it keeps the subject
                    // centred without ever moving the picture under the viewer.
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                }
                return drawn.size() >= FRAMES;
            });
            b.screenshot("81_mid_chain");
            b.check("the watcher saw the chain carry it", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                ctx.log("over " + drawn.size() + " frames: " + report(drawn));
                return !drawn.isEmpty();
            });
        });

        // the last attack's montage has to have finished: the divergence below happens at the end
        // of a montage's travel, not during it
        s.serverSettle(60);

        /*
         * ⭐⭐⭐ The check this scenario exists for, and the one nothing in this suite was making.
         *
         * A correction means the server disagreed with where the owner said it ended up, and threw
         * the owner's body back to the server's answer. On a loopback connection with nothing else
         * moving the driver, there is no honest reason for a single one — so every correction here
         * is a divergence between the two simulations, and a montage's travel is the only thing
         * driving this body.
         *
         * ⚠️⚠️⚠️ This is the shape of the reported bug: the travel used to end when the mesh's
         * montage disappeared, and a client advances its montages on the FRAME while a server
         * advances them on the TICK, so the two ends ran different numbers of root-motion ticks and
         * the server corrected the owner for the difference. Measured on master with
         * {@code /es movelog}: 0.243 of a block a roll, twice out of two. Everything else in this
         * suite passed throughout, because every other check asks what a body ended up doing rather
         * than whether the two copies agreed on the way.
         */
        s.server("the server never had to correct the driver", sc -> {
            var driver = sc.player(EsMpStage.DRIVER);
            double dx = (driver == null ? Double.NaN : driver.getX()) - serverStartX;
            double dz = (driver == null ? Double.NaN : driver.getZ()) - serverStartZ;
            double carried = Math.sqrt(dx * dx + dz * dz);
            int corrections = MoveDebug.serverCorrections();
            sc.log("the server carried the driver " + carried + " blocks over the chain, and corrected it "
                    + corrections + " time(s)");
            // ⚠️ First, because a chain that moved nobody would make the count trivially zero — the
            // check below has to be about agreement, not about nothing happening.
            sc.check("the server carried the body through the chain at all", carried > 0.2);
            /*
             * ⭐⭐⭐ A correction means the server threw the owner's body back to somewhere else. On
             * a loopback connection with one player attacking and nothing else touching them there
             * is barely an honest reason for any, and every other check in this suite is blind to
             * them: they ask what a body ended up doing, not whether the two copies agreed on the
             * way there.
             *
             * ⚠️⚠️ <b>One, not zero, and the one left is understood.</b> It lands on the FIRST
             * montage of the session and never on the later ones — the first play decodes its clip
             * on the spot, the client misses ticks and bursts them, and the burst overruns
             * {@code ServerPrediction.MAX_PENDING}, so the server starts the attack's travel some
             * ticks after the client did. ⚠️ Widening that queue is not the fix and was measured
             * not to be: 4 gives one, 8 gives two, 16 gives none. Warming the clip is. Pinned at one
             * so that a change which makes it two has to say so.
             *
             * ⚠️ What this does NOT cover: the montage-clock fault this scenario grew up beside.
             * Measured — putting that defect back leaves this scenario green, because withered's
             * chain cancels each montage at a named tick before its mesh instance goes. That one is
             * held by MontageRootMotionMoveTest and MontageMoverGameTest, both of which do go red
             * for it. A body whose montage is left to end by itself, which is where it actually
             * bit, has no scenario here yet.
             */
            sc.check("the server had to correct the driver more than once", corrections <= 1);

            // ⭐⭐⭐ The two windows where a montage begins AND ends with the movement key never
            // released — the shape the reported snap-back lived in. Zero, not a bound: nothing is
            // paying a first-play toll in these (everything is warmed above) and nothing else is
            // touching the body, so a single correction here is a real disagreement.
            sc.log("dodges cost " + dodgeCorrections + " correction(s); the light at a walk cost "
                    + lightCorrections + " and left the body at " + speedAfterLight + " b/s");
            sc.check("dodging at a walk pulled the driver", dodgeCorrections == 0);
            sc.check("a light taken at a walk pulled the driver", lightCorrections == 0);
            // ⚠️ And the body is WALKING again, not stuck and not sliding: the travel has to hand
            // back to the mode. A scenario that only counted corrections would pass on a body that
            // had stopped dead, because a body nobody is moving is one both ends agree about.
            sc.check("the walk came back after the montage", speedAfterLight > 4.0);
            // the chain, the dodges and the light at a walk: every stage borne out by the server's
            // own play of it — the first one's burst included, which reaches the server late but whole
            EsMpStage.checkMontageClaims(sc, 3);
        });

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b
                .step("release", ctx -> {
                    MoveDebug.logCorrections = false;
                    EsMpClient.release(ctx);
                }));
        s.teardownServer("unmount", sc -> {
            MoveDebug.logCorrections = false;
            EsMpStage.unmount(sc, MOUNT);
        });
    }

    /** Where this frame draws the body — the renderer's position, not the tick one. */
    private static double drawnZ(TestContext ctx, Player player) {
        float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
        return Mth.lerp(partial, player.zOld, player.getZ());
    }

    /**
     * The per-frame steps.
     *
     * <p>⚠️ Reported rather than asserted: it is derived from a frame rate, and a threshold on one
     * of those is a scenario that goes red on a busy machine. What it is for is being read.
     */
    private static String report(List<Double> drawn) {
        double biggest = 0;
        double travelled = 0;
        int still = 0;
        for (int i = 1; i < drawn.size(); i++) {
            double step = Math.abs(drawn.get(i) - drawn.get(i - 1));
            travelled += step;
            biggest = Math.max(biggest, step);
            if (step < 1e-9) {
                still++;
            }
        }
        return "it travelled " + travelled + " blocks, biggest single-frame step " + biggest
                + ", frames with no movement " + still + " of " + Math.max(0, drawn.size() - 1);
    }
}
