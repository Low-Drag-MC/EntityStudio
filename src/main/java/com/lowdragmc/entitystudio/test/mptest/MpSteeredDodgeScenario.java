package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>A roll steered while it is happening</b> — the case {@code es_mp_dodge} deliberately does not
 * cover, and the one where the two simulations have the most to disagree about.
 *
 * <h2>Why a straight roll proves nothing about a steered one</h2>
 *
 * <p>A montage's travel is rotated into the world by the body's facing <b>on the tick it is
 * applied</b> ({@code MontageRootMotionMove}: {@code rotateY(MODEL_HALF_TURN - state.yaw)}). While
 * the facing is constant that is one multiplication both ends do identically, and a straight roll
 * lands where a straight roll lands. Turn the view during the roll and the facing becomes a
 * <b>different number on every tick of it</b>, each one multiplying that tick's slice of travel —
 * so the path is an arc, and any disagreement about the facing at tick <i>n</i> is baked into every
 * step after it. The landing point is the integral of thirteen small disagreements rather than one.
 *
 * <p>⭐ And the facing is not something the server is told: it is something the server
 * <b>recomputes</b>, from the look angle that rides along in the request
 * ({@code CharacterIntentBlock.yaw}) and its own copy of the turn rules. So this is a real test of
 * that reconstruction under the one input that makes it hard.
 *
 * <h2>What is asserted, and why it is the correction count</h2>
 *
 * <p>The two ends live in separate processes, so no single step can compare their positions. It
 * does not need to: <b>a correction is the disagreement</b>. The server compares its own state
 * against the owner's every tick — {@code MoveState.matches}, which includes yaw by <i>exact</i>
 * float equality — and throws the body back when they part. Zero corrections through a steered roll
 * is the strongest statement available and the one a player would feel the absence of.
 *
 * <p>⚠️ Measured against a control window of the same walk with the same view sweep and no roll in
 * it, for {@code es_mp_dodge}'s reason: a roll measured on top of a body that is already drifting
 * measures the drift.
 *
 * <h2>How this is known to be able to fail</h2>
 *
 * <p>A correction-count assertion passes very easily, so it was checked against two deliberate
 * defects rather than trusted:
 *
 * <ul>
 *   <li>⚠️ <b>Stopping the server taking the look angle out of the request</b> ({@code
 *       MoveIntent.applyTo}'s {@code setControlRotation}) leaves this <b>green</b>, and that is
 *       correct rather than a hole: {@code CharacterIntentBlock.worldPush} rotates forward/strafe
 *       into the world by the request's own yaw, so the push already carries the look. With
 *       {@code orientToMovement} on — which this character uses — the facing follows the push, and
 *       the control rotation is only consulted for the other branch and for the leash.</li>
 *   <li>⭐ <b>Rounding the request's yaw to 15° on the server only</b> (in {@code ServerPrediction},
 *       just before {@code applyTo}) turns it <b>red</b>: 5/7, with both preconditions still green
 *       — the roll still travelled and still turned — and both correction counts failing. That is
 *       the shape of the real defect this exists for, and the only way to produce it is to make the
 *       two ends reconstruct the facing differently.</li>
 * </ul>
 */
@LDLRegister(
        name = "es_mp_steered_dodge",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpSteeredDodgeScenario implements MPScenario {

    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");
    private static final String MOUNT = "body";

    /** Long enough that the roll is a tap made WHILE walking — see {@code CharacterScenario}. */
    private static final int WALK_BEFORE_ROLL_MS = 700;

    /** Degrees per sweep step, and how many. Twelve times eight is most of a right angle. */
    private static final float TURN_STEP_DEGREES = 8f;

    private static final int TURN_STEPS = 12;

    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it once with "
                    + "`gradlew runParTest -PldTest=es_character -PldTestJobs=1`, then re-run runMpTest "
                    + "with -PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    /** Read in server steps, which run in the server process — hence fields rather than context keys. */
    private double serverStartX;

    private double serverStartZ;
    private float serverStartYaw;
    private int sweptWalkCorrections;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "montage", "prediction", "needs-library")
                .scenarioTimeoutMs(300_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the character prefab", sc -> sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(CHARACTER))));

        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 3, 100f));
        s.serverSettle(20);
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            // another scenario's prefab left on means two movers driving one body — see es_mp_dodge
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, CHARACTER, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b.step(
                        "out of its own way", EsMpClient::firstPerson)
                .step("face them", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(25_000)
                .waitUntil(
                        "a tree for the driver reaches this client",
                        ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, MOUNT))
                .settleMs(400));

        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b
                // third person, and not a preference: Minecraft draws no local player in first
                // person, so nothing advances the montage — see es_mp_dodge's class comment
                .step("behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(400));

        // ---- the warm-up roll: pays for the first play's clip decode, and is not measured ----
        rollAndSteer(s, "warm up the clips with one roll nobody is counting");

        /*
         * ⭐ The control: the same walk and the same view sweep, with no roll in it.
         *
         * ⚠️ The sweep has to be in the control too. Turning while walking already changes the
         * facing every tick, so a control that walked straight would leave this scenario unable to
         * tell "steering a roll desynchronises the ends" from "steering does".
         */
        s.client(EsMpStage.DRIVER, "walk and turn, with no roll anywhere near it", b -> {
            b.step("hands off", EsMpClient::release)
                    .settleMs(250)
                    .step("hold W", EsMpClient::holdForward)
                    .settleMs(400);
        });
        s.server("count a swept walk", sc -> {
            MoveDebug.reset();
            MoveDebug.logCorrections = true;
        });
        s.client(EsMpStage.DRIVER, "sweep the view while walking", b -> {
            for (int i = 0; i < TURN_STEPS; i++) {
                b.step("turn " + i, ctx -> ctx.log("look now at " + EsMpClient.turnViewBy(ctx, TURN_STEP_DEGREES)))
                        .settleMs(60);
            }
        });
        s.serverSettle(10);
        s.server("what a swept walk costs", sc -> {
            sweptWalkCorrections = MoveDebug.serverCorrections();
            sc.log("over a swept walk with no roll the server corrected the driver " + sweptWalkCorrections
                    + " time(s)");
        });

        // ---- the measured roll ----
        s.server("start counting what a steered roll costs", sc -> {
            MoveDebug.reset();
            var driver = sc.player(EsMpStage.DRIVER);
            serverStartX = driver == null ? Double.NaN : driver.getX();
            serverStartZ = driver == null ? Double.NaN : driver.getZ();
            MovementComponent mover = EsMpStage.driverMover(sc);
            serverStartYaw = mover == null ? Float.NaN : mover.state().yaw;
        });
        s.client(
                EsMpStage.DRIVER,
                "log what this end does with its montage requests",
                b -> b.step("on", ctx -> MoveDebug.logCorrections = true));

        rollAndSteer(s, "roll again, turning the view the whole way through");

        s.client(EsMpStage.WATCHER, "what it looks like from over there", b -> {
            for (int follow = 0; follow < 8; follow++) {
                b.step("follow " + follow, ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                        .settleMs(60);
            }
            b.screenshot("95_after_the_steered_roll");
        });

        s.serverSettle(20);
        s.server("the two ends agreed the whole way through a steered roll", sc -> {
            var driver = sc.player(EsMpStage.DRIVER);
            double dx = (driver == null ? Double.NaN : driver.getX()) - serverStartX;
            double dz = (driver == null ? Double.NaN : driver.getZ()) - serverStartZ;
            double carried = Math.sqrt(dx * dx + dz * dz);
            MovementComponent mover = EsMpStage.driverMover(sc);
            float turned =
                    mover == null ? Float.NaN : Math.abs(MovementUtils.wrapDegrees(mover.state().yaw - serverStartYaw));
            int corrections = MoveDebug.serverCorrections();
            sc.log("the server carried the driver " + carried + " blocks while turning it "
                    + turned + " degrees, and corrected it " + corrections
                    + " time(s); the same walk and sweep with no roll cost " + sweptWalkCorrections);

            // ⚠️ Both preconditions first: a roll that moved nobody, or one the view sweep never
            // actually turned, would make the correction count trivially zero — and the check below
            // has to be about agreement, not about nothing having happened.
            sc.check("the server carried the body through the roll at all", carried > 0.5);
            sc.check("and the body really was turned while it was carried, not rolled straight", turned > 30f);
            sc.check("a plain swept walk needs no corrections either", sweptWalkCorrections == 0);
            /*
             * ⭐⭐⭐ The check this scenario exists for.
             *
             * The facing is a different number on every tick of the roll, and every one of them
             * multiplies that tick's slice of root motion travel. If the server rebuilt the facing
             * from the request even slightly differently from the client that predicted it, the
             * paths would fan apart and the body would be thrown back — which is what a player sees
             * as the end of a roll not being where they rolled to.
             */
            sc.check("the server had to correct the driver during a steered roll", corrections == 0);
            // both rolls' travel, borne out by the server's own play of each
            EsMpStage.checkMontageClaims(sc, 2);
        });

        s.teardownClient(
                EsMpStage.DRIVER,
                "give the keyboard back",
                b -> b.step("release", ctx -> {
                    MoveDebug.logCorrections = false;
                    EsMpClient.release(ctx);
                }));
        s.teardownServer("unmount", sc -> {
            MoveDebug.logCorrections = false;
            EsMpStage.unmount(sc, MOUNT);
        });
        s.teardownServer("creative again", EsMpStage::creative);
    }

    /**
     * One roll with the view swept through it: tap V while W stays down, then turn continuously
     * from the moment the montage starts until it ends by itself.
     *
     * <p>⚠️ <b>Everything up first, every time.</b> W held continuously from before the previous
     * roll leaves the dodge's chord already satisfied, so tapping V again is not the edge the action
     * triggers on and the second roll never happens — {@code es_mp_dodge} records the same trap.
     *
     * <p>⚠️⚠️ The sweep starts <b>after</b> the roll has been confirmed to be running, not at the
     * tap. Turning first would steer the walk that precedes the montage and make the interesting
     * window shorter than the assertion assumes.
     */
    private static void rollAndSteer(MPScenarioBuilder s, String what) {
        s.client(EsMpStage.DRIVER, what, b -> {
            b.step("hands off", ctx -> {
                        ctx.put(SAID_NO_ROLL, false);
                        EsMpClient.release(ctx);
                    })
                    .settleMs(250)
                    .step("hold W", EsMpClient::holdForward)
                    .settleMs(WALK_BEFORE_ROLL_MS)
                    .step("tap V, still walking", ctx -> EsMpClient.holdForwardAnd(ctx, InputExample.DODGE_KEY))
                    .settleMs(120)
                    .step("let go of V, keep walking", EsMpClient::holdForward)
                    .timeoutMs(20_000)
                    .waitUntil("the roll has started", MpSteeredDodgeScenario::rollingAndSaying);
            for (int i = 0; i < TURN_STEPS; i++) {
                b.step("turn " + i + " mid-roll", ctx -> EsMpClient.turnViewBy(ctx, TURN_STEP_DEGREES))
                        .settleMs(60);
            }
            b.timeoutMs(20_000).waitUntil("and it ended by itself", ctx -> !rolling(ctx));
        });
    }

    /** Latch key, so the "no roll yet" line is said once rather than once per frame. */
    private static final String SAID_NO_ROLL = "es.mp.steered_dodge.said_no_roll";

    /**
     * {@link #rolling} with the montage list attached, once, when the answer is no.
     *
     * <p>⚠️⚠️⚠️ Once. A {@code waitUntil} predicate is polled every <b>frame</b>, and logging from
     * inside one grew a report without bound and ate a whole multi-process run's budget — see
     * {@code MpDodgeScenario}, which learned it the hard way.
     */
    private static boolean rollingAndSaying(TestContext ctx) {
        if (rolling(ctx)) {
            return true;
        }
        if (!Boolean.TRUE.equals(ctx.get(SAID_NO_ROLL))) {
            ctx.put(SAID_NO_ROLL, true);
            var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
            ctx.log("no roll yet; montages = "
                    + (blueprint == null
                            ? "no blueprint on this client"
                            : blueprint.montages().instances()));
        }
        return false;
    }

    /** Whether the driver's own copy is playing anything at all. */
    private static boolean rolling(TestContext ctx) {
        var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
        return blueprint != null && !blueprint.montages().instances().isEmpty();
    }
}
