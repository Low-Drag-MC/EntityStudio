package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

/**
 * What a third party sees of a body that is not facing where it is going.
 *
 * <p>A single process cannot test this. Solo, the client that drives a mover is {@code AUTONOMOUS} and refuses the
 * broadcast by design, and the only other copy of the state is the integrated server's, in the same heap: no packet
 * carrying the orientation is ever decoded by a process that did not already have the answer. Orientation is
 * replicated for the copy on somebody else's screen, which only a second client has.
 *
 * <p>A wears a prefab that hands its movement to EntityStudio and holds the strafe key. B stands off to the side
 * watching, and every assertion about the body angle is made on B's copy, not A's and not the server's.
 *
 * <p>It runs twice, against two prefabs differing in exactly one authored flag (authored, never set at runtime: see
 * {@link EsMpFixtures}):
 *
 * <ul>
 *   <li>{@code mp_strafe_locked}, {@code orientRotationToMovement = false}: the body faces the look, so a strafing
 *       character travels at a right angle to the way it points. The vanilla-like scheme, and the angle between the
 *       two is the strafe axis a 2D locomotion blend space is driven by.</li>
 *   <li>{@code mp_strafe_free}, {@code orientRotationToMovement = true}: the body turns to face where it goes, the
 *       third-person action-game scheme.</li>
 * </ul>
 *
 * <p>Were orientation replication not working, B would draw A pointing along the travel direction in both runs,
 * because that is what {@code LivingEntity.tickHeadTurn} derives for any player it is not told about, and it looks
 * entirely plausible. The failure is not a crash or a missing entity but a believable wrong angle, and only a second
 * client can tell the two apart.
 */
@LDLRegister(
        name = "es_mp_orientation",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpOrientationScenario implements MPScenario {

    /** How long the strafe key is held. Long enough to reach a steady direction, not a long walk. */
    private static final int STRAFE_MS = 1500;

    // scratch keys — filled by fetch() from the server, read in the watcher's checks
    private static final String SERVER_YAW = "es.mp.server_yaw";
    private static final String SERVER_SPEED = "es.mp.server_speed";
    private static final String SERVER_TRAVEL_YAW = "es.mp.server_travel_yaw";

    /** The watcher's per-frame record of where it drew the driver; see the check that reads it. */
    private static final String DRAWN_PATH = "es.mp.orientation.drawn";

    private static final String PATH_FRAME = "es.mp.orientation.path_frame";
    private static final String WORST_BACKWARDS = "es.mp.orientation.worst_backwards";
    /** About a second at 60fps — long enough to see pacing, short enough not to leave the field. */
    private static final int PATH_FRAMES = 60;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "orientation", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // Every process authors the fixtures into its own library (EsMpFixtures says why). The server first, because a
        // client that mounts before the server can resolve the id would be racing a 60-tick retry cooldown.
        s.server("author the fixture prefabs on the server", sc -> {
            EsMpFixtures.install();
            sc.check("the server's library has the locked prefab", EsMpFixtures.has(EsMpFixtures.STRAFE_LOCKED));
        });
        s.allClients(
                "author the same fixture prefabs on each client",
                b -> b.step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check(
                            "this client's library has the locked prefab",
                            EsMpFixtures.has(EsMpFixtures.STRAFE_LOCKED));
                }));

        // Six blocks behind: inside the driver's tracking range, so the mount attachment and the state deltas are
        // genuinely sent, and far enough back for a shot of a whole body.
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        run(s, "welded to the camera", EsMpFixtures.STRAFE_LOCKED, "10_locked");
        run(s, "free to face where it goes", EsMpFixtures.STRAFE_FREE, "20_free");

        s.teardownAllClients("give the keyboard and the camera back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("take the mount off whatever happened above", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /**
     * One control scheme, end to end: mount it on the driver, strafe, and make the watcher answer for the angle. A
     * helper because the two runs differ in exactly one asset id; spelling both out would invite changing one and not
     * the other, the failure a two-scheme test is least able to notice.
     */
    private static void run(MPScenarioBuilder s, String what, ResourceLocation prefab, String shot) {
        s.server("mount " + prefab.getPath() + " on the driver (" + what + ")", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, prefab, "control");
        });
        s.serverWaitUntil(
                "the server built the driver's tree and has a mover for them", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives and builds a tree", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy starts predicting", ctx -> {
                    var mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                }));

        // Deliberately the first thing the watcher is asked. It never presses anything and never hears a correction:
        // its copy of the driver exists because a mount attachment was replicated to a player watching the chunk, and
        // its tree because its own library had the prefab. Both are no-ops in one process, and load-bearing here.
        s.client(EsMpStage.WATCHER, "the watcher builds its own copy of the driver's tree", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the mount reaches the watcher", ctx -> EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME) != null)
                .check("and this copy is not the one predicting", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    ctx.log("the watcher's copy of the driver's mover is "
                            + (mover == null ? "absent" : mover.role().name()));
                    return mover != null && mover.role() != MovementRole.AUTONOMOUS;
                }));

        s.client(EsMpStage.DRIVER, "the driver holds the strafe key", b -> b
                // Behind the body, or the driver's own screenshot below is a picture of grass: MC draws no local
                // player in first person, and neither does ESMountRenderer.
                .step("get behind the body", EsMpClient::thirdPerson)
                .settleMs(STRAFE_MS)
                .step("hold A", EsMpClient::holdLeft));

        // Sampled on the server at a known point in the scenario rather than whenever a client step happens to fire
        // (MPScenarioBuilder.fetch).
        s.fetch(
                SERVER_YAW,
                "the body angle the server holds",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::yaw));
        s.fetch(
                SERVER_SPEED,
                "how fast the server thinks the driver is going",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::horizontalSpeed));
        s.fetch(
                SERVER_TRAVEL_YAW,
                "which way the server has the driver travelling",
                Double.class,
                MpOrientationScenario::serverTravelYaw);

        /*
         * A steady-state reading from both ends, logged: the control for es_mp_dodge. This prefab has no geometry and
         * no collider, so if the example character walks at different speeds on the two ends while this one settles at
         * its walk speed and agrees across the wire, the fault is the character's body rather than the mover.
         *
         * After the fetches, not before: the checks below are written against the numbers fetched STRAFE_MS into the
         * strafe.
         */
        // a wait of its own, not a settle: a settle on the reading would come after it, and the server's line below
        // would be read 1.2 s later than this end's
        s.client(EsMpStage.DRIVER, "hold it long enough to reach a steady speed", b -> b.waitMs(1200)
                .step(
                        "what a body with no collider settles at",
                        ctx -> ctx.log("CLIENT " + MoveDebug.terms(EsMpClient.ownMover(ctx)))));
        s.server(
                "and what the server has for the same body",
                sc -> sc.log("SERVER " + MoveDebug.terms(EsMpStage.driverMover(sc))));

        /*
         * How evenly the watcher draws it, measured rather than felt: a report by eye that the watcher's view had gone
         * from smooth to stuttering had nothing here to agree or disagree with it.
         *
         * Sampled once per rendered frame, at the drawn position rather than getX(), which changes twenty times a
         * second whatever the frame rate (MpProxyArcScenario has both lessons). Logged, not asserted, for the same
         * reason as the arc's smoothness: headless and windowed runs disagree about frame pacing by roughly ten times.
         * What is asserted is the one thing that cannot be a frame-rate artefact: a body drawn travelling backwards
         * along a strafe it is holding.
         */
        s.client(EsMpStage.WATCHER, "how evenly this side draws the strafe", b -> {
            b.step("open a window", ctx -> {
                ctx.put(DRAWN_PATH, new ArrayList<Double>());
                ctx.put(PATH_FRAME, -1);
            });
            b.timeoutMs(20_000).waitUntil("a second of frames", ctx -> {
                List<Double> path = ctx.get(DRAWN_PATH);
                int frame = ESFrameDriver.frame();
                if (frame == ctx.<Integer>get(PATH_FRAME)) {
                    return path.size() >= PATH_FRAMES;
                }
                ctx.put(PATH_FRAME, frame);
                Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                if (driver != null) {
                    float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
                    path.add(Mth.lerp(partial, driver.xOld, driver.getX()));
                }
                return path.size() >= PATH_FRAMES;
            });
            b.check("the watcher drew it moving", ctx -> {
                List<Double> path = ctx.get(DRAWN_PATH);
                double worstStep = 0;
                double worstBackwards = 0;
                int stalled = 0;
                double travelled = path.isEmpty() ? 0 : path.getLast() - path.getFirst();
                for (int i = 1; i < path.size(); i++) {
                    double step = path.get(i) - path.get(i - 1);
                    worstStep = Math.max(worstStep, Math.abs(step));
                    if (Math.abs(step) < 1e-9) {
                        stalled++;
                    } else if (Math.signum(step) != Math.signum(travelled)) {
                        worstBackwards = Math.max(worstBackwards, Math.abs(step));
                    }
                }
                ctx.log("over " + path.size() + " frames the watcher drew it travel " + travelled
                        + " blocks; biggest single-frame step " + worstStep
                        + ", frames it did not move at all " + stalled
                        + ", worst backwards step " + worstBackwards);
                ctx.put(WORST_BACKWARDS, worstBackwards);
                return Math.abs(travelled) > 0.5;
            });
            // Not a frame-rate artefact: a body strafed one way and drawn going the other is this copy being dragged
            // back, not this copy drawing coarsely.
            b.check(
                    "the watcher drew it travelling backwards along its own strafe",
                    ctx -> ctx.<Double>get(WORST_BACKWARDS) < 0.15);
        });

        s.client(EsMpStage.WATCHER, "the watcher answers for where the driver points (" + what + ")", b -> {
            b.check("the driver is really strafing, or nothing below measures anything", ctx -> {
                double speed = ctx.get(SERVER_SPEED);
                ctx.log("the server has the driver moving at " + speed + " b/s");
                return speed > 1.0;
            });

            // The one that says orientation crossed the wire. This client did not simulate it and cannot have derived
            // it: it is not told the driver's look direction separately, and facing the look the body angle is not
            // the travel direction, so deriving it the vanilla way would give an answer ninety degrees out.
            b.check("this copy holds the same body angle as the server", ctx -> {
                var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                if (mover == null) {
                    return false;
                }
                double server = ctx.get(SERVER_YAW);
                float apart = Mth.wrapDegrees((float) (server - mover.yaw()));
                ctx.log("server " + server + ", here " + mover.yaw() + ", " + apart + " apart");
                return Math.abs(apart) < 5f;
            });

            // And the number the world is drawn at: yBodyRot is what LivingEntityRenderer turns the model by. If it
            // and the mover disagreed, every query would be right and the picture wrong, invisibly from the machine
            // doing the driving.
            b.check("and the angle it is drawn at is the angle the mover holds", ctx -> {
                var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                float drawn = EsMpClient.drawnBodyYaw(ctx, EsMpStage.DRIVER_NAME);
                if (mover == null || Float.isNaN(drawn)) {
                    return false;
                }
                ctx.log("yBodyRot " + drawn + " against mover " + mover.yaw());
                return Math.abs(Mth.wrapDegrees(drawn - mover.yaw())) < 1e-2f;
            });

            // What the two schemes differ in: the angle between where the body points and where it travels. Ninety
            // degrees is a sidestep, zero a body that turned to face its travel.
            boolean locked = prefab.equals(EsMpFixtures.STRAFE_LOCKED);
            b.check("the direction is what this leash means", ctx -> {
                var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                if (mover == null) {
                    return false;
                }
                double travel = ctx.get(SERVER_TRAVEL_YAW);
                float direction = Mth.wrapDegrees((float) (travel - mover.yaw()));
                ctx.log("travelling at " + travel + ", body at " + mover.yaw() + " -> "
                        + direction + " degrees off the body, expecting "
                        + (locked ? "+-90" : "~0"));
                return locked ? Math.abs(Math.abs(direction) - 90f) < 20f : Math.abs(direction) < 20f;
            });

            b.settleMs(300).step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME));
            b.screenshot(shot + "_watcher_sees_driver");
        });

        // The same moment from the driver's own screen: what the person pressing the key sees beside what everybody
        // else sees. Facing the look they disagree about which way the body points, and that disagreement is the
        // feature.
        s.client(EsMpStage.DRIVER, "and the same moment from the driver's own screen", b -> b.screenshot(
                        shot + "_driver_own_view")
                .step("release", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("and comes to a stop", ctx -> {
                    var mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.horizontalSpeed() < 0.5f;
                }));

        s.server("unmount, so the next run starts from vanilla", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
        s.serverWaitUntil("the server let go of the driver", sc -> EsMpStage.driverMover(sc) == null);
    }

    // ---- the server's own view ----

    /** Which way the driver is actually travelling on the server, as a yaw. */
    private static double serverTravelYaw(ServerContext sc) {
        MovementComponent mover = EsMpStage.driverMover(sc);
        if (mover == null) {
            return Double.NaN;
        }
        Vector3f velocity = mover.velocity(new Vector3f());
        return Orientation.yawOf(velocity.x, velocity.z);
    }
}
