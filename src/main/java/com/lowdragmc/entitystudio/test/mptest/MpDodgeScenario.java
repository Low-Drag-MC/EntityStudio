package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * A roll, on a real connection, with nobody cancelling it: the shape of a bug a player reported as "walking right
 * with D held, tap V to roll, and after the roll the body snaps back some distance".
 *
 * <p>A combo's corrections cannot show this. Measured by putting the defect back: the old withered example's chain
 * ({@code es_mp_withered_combo}, since deleted) stayed green. Every attack in a chain is cut by the next one, so its
 * travel is ended by a {@code CANCEL} that names a tick long before the mesh's montage instance goes away, and the
 * fault was in what happens when the montage ends by itself, which a combo never lets happen.
 *
 * <p>A dodge does. {@code CharacterExample}'s is four unlinked sections; tapping V plays one and it runs out on its
 * own. That is the only path in the examples where the montage disappearing is the first thing that could end the
 * travel, which is why it is the one that broke: a client advances its montages on the frame and a server on the
 * tick, so the two ends reached that moment a fraction of a tick apart, one ran a tick of root motion the other did
 * not, and the server corrected the owner for it, 0.243 of a block every roll.
 *
 * <p>So the assertion is not about where the body ends up but that the server never has to correct the driver at
 * all: the two simulations agreed the whole way through a roll neither of them was told to stop.
 *
 * <p>The warm-up roll is not padding. The first montage of a session decodes its clips on the spot, about 190 ms,
 * long enough that the client misses ticks and then bursts them, and the server runs the burst later than the client
 * ran it. That is a real effect and a different one, and it would land on whichever roll came first; rolling once
 * before the counters are reset pays the decode, so what is measured afterwards is the montage clock alone.
 *
 * <p>The two cameras differ, and neither is a preference. The driver is in third person: Minecraft draws no local
 * player in first person, so nothing calls {@code noteDrawn()} for the driver's own tree and its montage would advance
 * on the tick ({@code AnimationBlueprintComponent.tickMontages}) rather than on the frame, the clock this bug lives
 * on. The watcher is in first person because it wears no tree and its own player model would otherwise be a wall
 * between the camera and the subject.
 */
@LDLRegister(
        name = "es_mp_dodge",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpDodgeScenario implements MPScenario {

    /** The example character {@code CharacterExample} writes, and what {@code /es mount} takes. */
    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");

    private static final String MOUNT = "body";

    /** Long enough that the roll is a tap made while walking: see {@link #rollOnce}. */
    private static final int WALK_BEFORE_ROLL_MS = 700;

    /** What to say when the library has not been seeded, so nobody has to go and find out. */
    private static final String MISSING =
            "this process has no " + CHARACTER + " — the example character comes from a .glb that is "
                    + "not in the repository. Build it once with "
                    + "`gradlew runParTest -PldTest=es_character -PldTestJobs=1`, then re-run runMpTest "
                    + "with -PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    /** Where the server had the driver when the measured roll started — a field, because these run there. */
    private double serverStartX;

    private double serverStartZ;
    /** What the same walk costs with no roll in it — the control, read by the check at the end. */
    private int walkCorrections;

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

        // To the side and a little back, not ahead: the roll travels forward, and a watcher the driver is rolling
        // straight at sees the least of how far it went.
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 3, 100f));
        s.serverSettle(20);

        // Reset first: scenarios in one run share a world and a driver, and starting from wherever the last one
        // finished is how a body ends up mounted twice or standing somewhere the walk does not fit.
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            // Take the other scenarios' prefab off first. A mount left behind by an earlier one was a second prefab
            // carrying a second mover, which nothing refused: both trees said they control the host, so both movers
            // drove it. The leftover had no input producer on the server, so it solved with an empty intent and
            // braked the body every tick while the real one walked it, and the server corrected the owner for the
            // difference about seven times a second.
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, CHARACTER, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b
                // first person: see the class comment
                .step("out of its own way", EsMpClient::firstPerson)
                .step("face them", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(25_000)
                .settleMs(400)
                .waitUntil(
                        "a tree for the driver reaches this client",
                        ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, MOUNT))
                .screenshot("90_before_the_roll"));

        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b
                // third person, and not a preference: see the class comment
                .step("behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(400));

        // ---- the warm-up roll: pays for the first play's clip decode, and is not measured ----
        rollOnce(s, "warm up the clips with one roll nobody is counting");

        /*
         * A window with no roll in it, measured first and on its own. Without it this scenario cannot tell "a roll
         * desynchronises the two ends" from "this body desynchronises and a roll was happening at the time" (a count
         * from before the walk once reported fifteen corrections, which read as a catastrophic montage bug and was
         * nothing of the kind). Plain walking is the control, and it has to be the same walk (same prefab, key and
         * client) or it is not one.
         */
        // up to speed before the count starts: the 400 ms hang off the hold so they pass before the segment ends
        s.client(EsMpStage.DRIVER, "just walk for a moment", b -> b.settleMs(250)
                .step("hands off", EsMpClient::release)
                .settleMs(400)
                .step("hold W", EsMpClient::holdForward));
        s.server("count a plain walk, with no montage anywhere near it", sc -> {
            MoveDebug.reset();
            MoveDebug.logCorrections = true;
            MoveDebug.trace(40); // two seconds of ticks, one line each (MoveDebug.trace)
        });
        s.client(EsMpStage.DRIVER, "trace this end's ticks too", b -> b.step("on", ctx -> MoveDebug.trace(40)));
        // Sampled repeatedly rather than once at the end: a single reading cannot tell a body that is steadily slower
        // from one oscillating between accelerating and braking, and the second means the input is arriving on some
        // ticks and not others.
        s.client(EsMpStage.DRIVER, "keep walking, and nothing else", b -> {
            for (int sample = 0; sample < 6; sample++) {
                // The entity's own deltaMovement beside the mover's state: the state is what the simulation decided,
                // the delta what the body was actually given. A state that oscillates while the delta is steady is a
                // sampling artefact; both oscillating is a real one.
                b.settleMs(250)
                        .step(
                                "sample " + sample,
                                ctx -> ctx.log("CLIENT " + MoveDebug.terms(EsMpClient.ownMover(ctx)) + " "
                                        + body(EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME))));
            }
        });
        s.server("what an ordinary walk costs", sc -> {
            walkCorrections = MoveDebug.serverCorrections();
            sc.log("over a second and a half of plain walking the server corrected the driver " + walkCorrections
                    + " time(s)");
            sc.log("SERVER " + MoveDebug.terms(EsMpStage.driverMover(sc)) + " " + body(sc.player(EsMpStage.DRIVER)));
        });

        s.server("start counting what the roll costs", sc -> {
            MoveDebug.reset();
            var driver = sc.player(EsMpStage.DRIVER);
            serverStartX = driver == null ? Double.NaN : driver.getX();
            serverStartZ = driver == null ? Double.NaN : driver.getZ();
        });
        // On the driver too: MoveDebug's switch is a plain static and these are separate JVMs, so the server turning it
        // on says nothing here. Without it a failure arrives as a number with no way to line the two ends' seqs up.
        s.client(
                EsMpStage.DRIVER,
                "log what this end does with its montage requests",
                b -> b.step("on", ctx -> MoveDebug.logCorrections = true));

        // ---- the measured roll ----
        rollOnce(s, "roll again, with both ends being watched");

        // Tracked, not re-aimed in one step: the driver walks the better part of twenty blocks between the two shots,
        // and swinging the camera in a single step reads, in first person, as the camera itself teleporting. Aiming
        // in small steps keeps the subject centred without jerking the view.
        s.client(EsMpStage.WATCHER, "what it looks like from over there", b -> {
            for (int follow = 0; follow < 8; follow++) {
                b.step("follow " + follow, ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                        .settleMs(60);
            }
            b.screenshot("91_after_the_roll");
        });

        s.serverSettle(20);
        s.server("the server never had to correct the driver through a roll", sc -> {
            var driver = sc.player(EsMpStage.DRIVER);
            double dx = (driver == null ? Double.NaN : driver.getX()) - serverStartX;
            double dz = (driver == null ? Double.NaN : driver.getZ()) - serverStartZ;
            double carried = Math.sqrt(dx * dx + dz * dz);
            int corrections = MoveDebug.serverCorrections();
            sc.log("the server carried the driver " + carried + " blocks through the roll, and corrected it "
                    + corrections + " time(s); the same walk with no roll in it cost "
                    + walkCorrections);
            // First, because a roll that moved nobody would make the count trivially zero: the check below has to be
            // about agreement, not about nothing having happened.
            sc.check("the server carried the body through the roll at all", carried > 0.5);
            /*
             * The check this scenario is for. A correction is the server throwing the owner's body back to somewhere
             * else, and on a loopback connection with one player rolling and nothing else touching them there is no
             * honest reason for a single one. It is what the player saw: the snap back after the roll was this
             * correction. Nothing else in the suite noticed, because every other check asks what a body ended up doing
             * rather than whether the two copies agreed on the way there, and by the time the roll is over they agree
             * again.
             *
             * The plain walk is checked first, and it has caught a fault of its own: when this scenario was written,
             * this body walked at different speeds on the two ends with no montage anywhere near it, which nothing
             * else in the suite could see because nothing else compares the two simulations while both are running.
             */
            sc.check("an ordinary walk with this body desynchronises the two ends", walkCorrections == 0);
            // Only believable once the line above is green: a roll measured on top of a body that is already drifting
            // is measuring the drift.
            sc.check("the server had to correct the driver during a roll", corrections == 0);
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
     * One roll: tap V while W stays down, then wait for the montage to start and run out on its own.
     *
     * <p>Tapped, and tapped after the walk has been going a while. The dodge is chorded on Move, a chord reads the
     * other action's state from the previous frame, and a chorded action enters evaluation the moment its chord is
     * met, so pressing both together is not "V while moving" but two keys going down on a frame where nothing had
     * moved yet. {@code CharacterScenario} has the long version.
     *
     * <p>And it waits for the montage to go, not merely to start. Nothing cancels it: the section it plays links to
     * nothing, so it reaches the end and blends out, which is the moment the two ends used to part.
     */
    private static void rollOnce(MPScenarioBuilder s, String what) {
        s.client(EsMpStage.DRIVER, what, b -> b
                // Everything up first, every time: with W held since before the first roll, the chord was already
                // satisfied and tapping V again was not the edge the action triggers on, so a second roll never
                // happened. A person doing this twice lets go in between; so does this.
                // false, not null: the context is backed by a map that will not hold one, and clearing the latch
                // with null threw an NPE whose only trace was "step 'hands off' ERROR - null".
                // Each settleMs is the idle after the step it precedes, so it is how long that step's keys stay as
                // they are: 250 ms with nothing down, a 700 ms walk, then V for 120 ms.
                .settleMs(250)
                .step("hands off", ctx -> {
                    ctx.put(SAID_NO_ROLL, false);
                    EsMpClient.release(ctx);
                })
                .settleMs(WALK_BEFORE_ROLL_MS)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(120)
                .step("tap V, still walking", ctx -> EsMpClient.holdForwardAnd(ctx, InputExample.DODGE_KEY))
                .step("let go of V, keep walking", EsMpClient::holdForward)
                .timeoutMs(20_000)
                .waitUntil("the roll has started", MpDodgeScenario::rollingAndSaying)
                .timeoutMs(20_000)
                .waitUntil("and has ended by itself", ctx -> !rolling(ctx)));
    }

    /**
     * {@link #rolling} with the montage list attached, once, when the answer is no.
     *
     * <p>A wait that times out reports the sentence it was given and nothing else, so "the roll has started" failing
     * says only that it did not, not whether the montage was missing, playing under another name, or the blueprint
     * never found here. Those have three different fixes, so one line of what was actually there is worth having.
     *
     * <p>Once, and the latch is not tidiness. A {@code waitUntil} predicate is polled every frame, so logging from
     * inside one writes tens of lines a second into the report for as long as the wait runs. Without the latch this
     * wedged the whole multi-process run rather than failing the scenario: the report grew without bound, this
     * scenario ate its 300 s budget, and the run aborted the next scenario along with it.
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

    /** Latch for {@link #rollingAndSaying}, cleared before each roll so both rolls may say it once. */
    private static final String SAID_NO_ROLL = "es.mp.dodge.said_no_roll";

    /**
     * What the entity says about itself, beside what the simulation says.
     *
     * <p>{@code Entity}, never {@code ctx.mc().player} nor anything else whose type is client-only. A scenario class is
     * instantiated on every process, the dedicated server included ({@code AutoRegistry.noArgsCreator} news one up to
     * register it), and handing a {@code LocalPlayer} to a method typed {@code Entity} (as {@code ctx.mc().player}
     * handed to this would) makes the verifier load {@code LocalPlayer} there, which throws "Attempted to load class
     * net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER". The throw is swallowed into one line
     * during mod construction, the server ends up with one fewer scenario than the clients, and the clients sit at the
     * first barrier waiting for a server segment that never runs until the timeout budget is gone, taking the next
     * scenario down with it: it reads exactly like a hang in the thing being tested. Go through {@link EsMpClient},
     * whose accessors return {@code Player}.
     *
     * <p>{@code horizontalCollision}, vanilla's own field, is the one that matters here: {@code WalkingMode} hands the
     * velocity over to {@link com.lowdragmc.entitystudio.core.movement.MovementUtils#adoptSweptVelocity} whenever it
     * is set, which replaces the speed the mode asked for with the speed the world allowed. A body that reports a
     * collision every tick on flat ground never reaches its own walk speed, and the size of its box is the first thing
     * to ask about.
     */
    private static String body(@Nullable Entity entity) {
        if (entity == null) {
            return "no entity";
        }
        var box = entity.getBoundingBox();
        return "delta=" + entity.getDeltaMovement()
                + " hCollision=" + entity.horizontalCollision
                + " vCollision=" + entity.verticalCollision
                + " onGround=" + entity.onGround()
                + " box=" + String.format("%.3fx%.3fx%.3f", box.getXsize(), box.getYsize(), box.getZsize())
                + " y=" + String.format("%.4f", entity.getY());
    }

    /** Whether this client's own body is playing the dodge montage. */
    private static boolean rolling(TestContext ctx) {
        var blueprint = EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME);
        if (blueprint == null) {
            return false;
        }
        return blueprint.montages().instances().stream()
                .anyMatch(instance -> instance.montage().name().endsWith(CharacterExample.DODGE));
    }
}
