package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A player on the physics backend whose client stalls for a moment as it walks, as a chunk loading or a collection
 * stalls one, and then whose server does (doc 61 §3.17). The server runs the frames the client sends nothing for on
 * what it held, and does not run them again when they come late; with the key held throughout, every tick runs the next
 * frame, none is passed, and the client is put right by nothing: its walk goes on as it was. A server that stalls runs
 * the frames that came meanwhile as it catches up on its ticks, one a tick, and passes none: the backlog drains by
 * itself.
 */
@LDLRegister(
        name = "es_mp_physics_stall",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPhysicsStallScenario implements MPScenario {

    /**
     * How long the client stalls, ms: well under the half second of silence after which the server stops the body, which
     * a stall this long with its frame's own time on top came near.
     */
    private static final long STALL_MS = 300;

    /**
     * How long the server stalls, ms: a backlog over the cushion for more than the ten ticks a standing one is dropped
     * after, as the server runs its ticks back to back, and well under the two seconds behind past which Minecraft skips
     * them instead.
     */
    private static final long SERVER_STALL_MS = 800;

    /** How far the driver walks back before the server stalls, blocks: about half a second into what is watched. */
    private static final double SERVER_STALL_AFTER = 6.0;

    private static final String RUNS = "es.mp.physics_stall.runs";
    private static final String WALK = "es.mp.physics_stall.walk", STOP_WATCHING = "es.mp.physics_stall.stop_watching";
    /** Runs again from the server's word after a stall, and the most the walk may be put off its pace, blocks. */
    private static final int MAX_RUNS = 2;

    private static final double MAX_PUT = 0.05;

    /** The driver's frames as the server ran them while watched: ticks, ticks that ran none, frames passed, most left. */
    private final int[] ran = new int[4];

    private final StringBuilder trace = new StringBuilder();

    @Nullable
    private Consumer<ServerTickEvent.Post> watching;

    @Nullable
    private Consumer<ServerTickEvent.Post> stalling;

    private boolean serverStalled;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "physics")
                .scenarioTimeoutMs(150_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the driver, the watcher out of the way to the east", sc -> EsMpStage.stand(sc, 7, 0, 0f));
        s.server(
                "wear the mover with the physics backend",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.PHYSICS_BODY, "replace"));
        s.serverSettle(20);
        s.server("watch which of the driver's frames each tick runs", this::watchFrames);

        s.client(EsMpStage.DRIVER, "the driver walks, stalls for a moment, walks on", b -> b.step(
                        "hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its copy steers the body, a body of its own physics", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null
                            && mover.role() == MovementRole.AUTONOMOUS
                            && mover.movesInThePhysics()
                            && !mover.isInterpolating();
                })
                // a settle is the wait after the step it comes before
                .settleMs(1500)
                .step("walk", EsMpClient::holdForward)
                .settleMs(500)
                .step("note its runs again, and watch its walk", MpPhysicsStallScenario::watchWalk)
                .settleMs(2000)
                .step("stall", ctx -> sleep(STALL_MS))
                .step("stop watching", MpPhysicsStallScenario::stopWatching)
                .step("stop", EsMpClient::release)
                .check("not run again from the server's word", MpPhysicsStallScenario::notRunAgain)
                .check("its walk not put off its pace", MpPhysicsStallScenario::onPace));
        s.server("the server ran one of its frames every tick, none passed", this::checkFrames);

        s.server("watch its frames again, the server to stall once the driver has walked back a way", sc -> {
            watchFrames(sc);
            stallOnceWalked(sc);
        });
        s.client(EsMpStage.DRIVER, "the driver walks back, the server stalls as it does", b -> b.settleMs(1000)
                .step("turn round and walk", ctx -> {
                    EsMpClient.turnViewBy(ctx, 180f);
                    EsMpClient.holdForward(ctx);
                })
                .settleMs(3500)
                .step("note its runs again, and watch its walk", MpPhysicsStallScenario::watchWalk)
                .step("stop watching", MpPhysicsStallScenario::stopWatching)
                .step("stop", EsMpClient::release)
                .check("not run again from the server's word", MpPhysicsStallScenario::notRunAgain)
                .check("its walk not put off its pace", MpPhysicsStallScenario::onPace));
        s.server("the server ran the frames that came as it stalled as it caught up, none passed", sc -> {
            stopStalling();
            sc.check("the server stalled", serverStalled);
            checkFrames(sc);
            sc.check("a backlog over the cushion longer than a standing one is dropped after", ran[3] >= 12);
        });

        s.teardownAllClients("give the keyboard back, stop watching", b -> b.step("release", EsMpClient::release)
                .step("stop watching", MpPhysicsStallScenario::stopWatching));
        s.teardownServer("unmount", sc -> {
            stopWatchingFrames();
            stopStalling();
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    /** The thread held, as a hitch holds it: its ticks run late, all at once. */
    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void watchWalk(TestContext ctx) {
        ctx.put(RUNS, EsMpClient.physicsRunsAgain(ctx));
        List<Double> walk = new ArrayList<>();
        ctx.put(WALK, walk);
        ctx.put(STOP_WATCHING, EsMpClient.afterThePhysicsEveryTick(ctx, at -> EsMpClient.ownPosition(at).z, walk));
    }

    private static boolean notRunAgain(TestContext ctx) {
        int runs = EsMpClient.physicsRunsAgain(ctx) - ctx.<Integer>get(RUNS);
        ctx.log("over the stall and the seconds after, the physics run again " + runs + " time(s)");
        return runs <= MAX_RUNS;
    }

    private static boolean onPace(TestContext ctx) {
        double[] steps = ctx.<List<Double>>get(WALK).stream()
                .mapToDouble(Double::doubleValue)
                .toArray();
        double[] each = new double[Math.max(0, steps.length - 1)];
        for (int i = 1; i < steps.length; i++) {
            each[i - 1] = steps[i] - steps[i - 1];
        }
        double[] sorted = each.clone();
        Arrays.sort(sorted);
        double pace = sorted.length == 0 ? Double.NaN : sorted[sorted.length / 2];
        double most = 0;
        for (double step : each) {
            most = Math.max(most, Math.abs(step - pace));
        }
        ctx.log("over " + each.length + " tick(s) it walked " + pace + " a tick, at most " + most + " off that");
        return each.length > 40 && Math.abs(pace) > 0.1 && most < MAX_PUT;
    }

    private void checkFrames(ServerContext sc) {
        stopWatchingFrames();
        sc.log("over the walk: " + ran[0] + " tick(s), " + ran[1] + " that ran none of its frames, " + ran[2]
                + " frame(s) passed, at most " + ran[3] + " waiting");
        sc.log("left waiting after each tick (- ran none, s passed one): " + trace);
        sc.check("watched", ran[0] > 40);
        sc.check("a frame every tick", ran[1] == 0);
        sc.check("none passed", ran[2] == 0);
    }

    /** From now on, each tick, which of the driver's frames the server ran. */
    private void watchFrames(ServerContext sc) {
        stopWatchingFrames();
        Arrays.fill(ran, 0);
        trace.setLength(0);
        ServerPlayer driver = sc.player(EsMpStage.DRIVER);
        int[] last = {ServerPrediction.NONE_HEARD};
        watching = event -> {
            // still called in the tick it is let go in, which may be the teardown's, after the driver's mover went
            MovementComponent mover = EsMpStage.driverMover(sc);
            ServerPrediction prediction = mover == null ? null : mover.peekPrediction();
            if (prediction == null) {
                return;
            }
            int frame = prediction.frameRanAt(driver.level().getGameTime());
            if (frame == ServerPrediction.NONE_HEARD && last[0] == ServerPrediction.NONE_HEARD) {
                return; // its stream not begun yet
            }
            ran[0]++;
            if (frame == ServerPrediction.NONE_HEARD) {
                ran[1]++;
                trace.append('-');
            } else {
                if (last[0] != ServerPrediction.NONE_HEARD && frame > last[0] + 1) {
                    ran[2] += frame - last[0] - 1;
                    trace.append('s');
                }
                last[0] = frame;
            }
            ran[3] = Math.max(ran[3], prediction.backlog());
            trace.append(prediction.backlog()).append(' ');
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, watching);
    }

    private void stopWatchingFrames() {
        if (watching != null) {
            NeoForge.EVENT_BUS.unregister(watching);
            watching = null;
        }
    }

    /** The server thread held once, at the end of the tick the driver is first that far from where it stands now. */
    private void stallOnceWalked(ServerContext sc) {
        stopStalling();
        serverStalled = false;
        ServerPlayer driver = sc.player(EsMpStage.DRIVER);
        double x = driver.getX(), z = driver.getZ();
        stalling = event -> {
            double dx = driver.getX() - x, dz = driver.getZ() - z;
            // still called in the tick it is let go in, which may be the teardown's, moving the driver away
            if (stalling != null && !serverStalled && dx * dx + dz * dz >= SERVER_STALL_AFTER * SERVER_STALL_AFTER) {
                serverStalled = true;
                sleep(SERVER_STALL_MS);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, stalling);
    }

    private void stopStalling() {
        if (stalling != null) {
            NeoForge.EVENT_BUS.unregister(stalling);
            stalling = null;
        }
    }

    private static void stopWatching(TestContext ctx) {
        Runnable stop = ctx.get(STOP_WATCHING);
        ctx.state().remove(STOP_WATCHING);
        if (stop != null) {
            stop.run();
        }
    }
}
