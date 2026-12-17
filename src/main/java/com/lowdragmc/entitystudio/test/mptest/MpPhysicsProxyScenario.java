package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * Two players whose movers have the physics backend on (doc 61 §3.16): each client runs the other's body in its own
 * timeline while it is near, from what the server relays of it, rather than draws the server's frames of it. The
 * watcher walks a synced crate into the standing driver. On the driver's client the watcher, and the crate it pushes,
 * are where the server has them at the same frame of the driver's: the crate is pushed here by the watcher's body as it
 * is there, not by where the server had the watcher a round trip ago. Where all stopped, each client has both where the
 * server has them; sent far apart, each draws the other from the server's frames again.
 */
@LDLRegister(
        name = "es_mp_physics_proxy",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPhysicsProxyScenario implements MPScenario {

    private static final String SAMPLES = "es.mp.physics_proxy.samples", STOP = "es.mp.physics_proxy.stop";
    private static final String RUNS = "es.mp.physics_proxy.runs", SERVER = "es.mp.physics_proxy.server";
    private static final String TURNED = "es.mp.physics_proxy.turned";
    private static final String DRIVER_AT = "es.mp.physics_proxy.driver_at";
    private static final String WATCHER_AT = "es.mp.physics_proxy.watcher_at";

    private static final String CRATE = "es_proxy_crate";
    /** How far south of the driver the watcher starts, and the crate, blocks: inside what a client runs here. */
    private static final double APART = 6.5, CRATE_AT = 3.0;
    /** The crate's half size, blocks. */
    private static final float HALF = 0.4f;
    /** How far the crate has to have gone to count as moved, blocks. */
    private static final double MOVED = 0.05;
    /**
     * How far the driver's client may have the walking watcher from where the server has it at the same frame, blocks:
     * the same frames run on the same input. Drawn from the server's frames it is a round trip of walking behind.
     */
    private static final double WALKING = 0.01;
    /**
     * How far off the server's at the same frame no body on the driver's client may ever be, blocks: a round trip of
     * walking, about what drawing the watcher from the server's frames is off. Measured at most 0.26 (doc 61 §3.16).
     */
    private static final double RUN_AWAY = 0.5;
    /** Runs of the physics again over the push and the second after it: none of a storm. Measured 0–11. */
    private static final int MAX_RUNS = 20;
    /** How far a client may have a body from the server's once all stopped: within what runs the physics again. */
    private static final double AGREE = 0.1 + 0.01;

    /** Server: the driver's frame each tick ran, and the z of the driver, the watcher and the crate after it. */
    private final List<double[]> serverRows = new ArrayList<>();

    @Nullable
    private Consumer<ServerTickEvent.Post> recording;

    @Nullable
    private Body crate;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "physics")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the watcher south of the driver, facing it", sc -> EsMpStage.stand(sc, 0, APART, 180f));
        s.server("both wear the mover with the physics backend", sc -> {
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.PHYSICS_BODY, "replace");
            EsMpStage.command(
                    sc,
                    "es mount " + EsMpStage.WATCHER_NAME + " " + EsMpFixtures.MOUNT + " " + EsMpFixtures.PHYSICS_BODY
                            + " replace");
        });
        s.serverSettle(20);
        s.server("a synced crate between them", this::crate);
        s.serverSettle(20);
        s.client(EsMpStage.WATCHER, "the watcher runs the driver here", b -> b.step("hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its own body predicted in the physics", MpPhysicsProxyScenario::predictsItsOwn)
                .waitUntil(
                        "the driver run here, not drawn from the server's frames",
                        ctx -> runHere(EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME))));
        s.client(EsMpStage.DRIVER, "the driver runs the watcher here", b -> b.step("hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its own body predicted in the physics", MpPhysicsProxyScenario::predictsItsOwn)
                .waitUntil(
                        "the watcher run here, not drawn from the server's frames",
                        ctx -> runHere(EsMpClient.moverOf(ctx, EsMpStage.WATCHER_NAME)))
                .waitUntil("the crate here", ctx -> EsMpClient.replicaNamed(ctx, CRATE) != null));

        s.server("note where the server has all three after every tick", this::record);
        s.client(EsMpStage.WATCHER, "the watcher walks north", b -> b.step("walk", EsMpClient::holdForward));
        // a settle is the wait after the step it comes before; the watch over before a watcher who got past the crate
        // has walked out of what is run here
        s.client(EsMpStage.DRIVER, "the watcher pushes the crate into the standing driver", b -> b.settleMs(300)
                .step("the watcher's walk heard", ctx -> {})
                .settleMs(2500)
                .step("watch all three after every tick's steps", ctx -> {
                    ctx.put(RUNS, EsMpClient.physicsRunsAgain(ctx));
                    List<double[]> samples = new ArrayList<>();
                    ctx.put(SAMPLES, samples);
                    ctx.put(STOP, EsMpClient.afterThePhysicsEveryTick(ctx, MpPhysicsProxyScenario::sample, samples));
                })
                .step("stop watching", MpPhysicsProxyScenario::stopWatching)
                .check("the watcher run here all the while", ctx -> {
                    List<double[]> samples = ctx.get(SAMPLES);
                    long ran = samples.stream().filter(sample -> sample[3] == 1).count();
                    ctx.log("the watcher run here " + ran + " of " + samples.size() + " tick(s)");
                    return samples.size() > 40 && ran == samples.size();
                })
                .check("no storm of runs again", ctx -> {
                    int runs = EsMpClient.physicsRunsAgain(ctx) - ctx.<Integer>get(RUNS);
                    ctx.log("the physics run again " + runs + " time(s) over the push");
                    return runs <= MAX_RUNS;
                }));
        s.client(EsMpStage.WATCHER, "the watcher stops", b -> b.step("stop", EsMpClient::release));
        // up to the driver: there it is pushed into the driver, tips, or the watcher steps over it, by turns
        s.server("the server's watcher pushed the crate", sc -> {
            stopRecording();
            double crateWent = (EsMpStage.Z + CRATE_AT) - crate.position(new Vector3d()).z;
            double driverWent = EsMpStage.Z - sc.player(EsMpStage.DRIVER).getZ();
            sc.log("the crate went " + crateWent + " blocks north, the driver " + driverWent);
            sc.check("the crate pushed", crateWent > 1.5);
        });
        s.fetch(SERVER, "where the server had all three at each of the driver's frames", String.class, sc -> rows());
        s.client(
                EsMpStage.DRIVER,
                "the driver's client had the watcher and the crate where the server had them at the same frame",
                b -> b.check("frame by frame", MpPhysicsProxyScenario::sameFrames));

        s.serverSettle(20);
        s.fetch(DRIVER_AT, "where the server has the driver", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getZ());
        s.fetch(WATCHER_AT, "where the server has the watcher", Double.class, sc -> sc.player(EsMpStage.WATCHER)
                .getZ());
        s.allClients("each client has both where the server has them", b -> b.check("both at the server's", ctx -> {
                    double driver = zOf(ctx, EsMpStage.DRIVER_NAME) - ctx.<Double>get(DRIVER_AT);
                    double watcher = zOf(ctx, EsMpStage.WATCHER_NAME) - ctx.<Double>get(WATCHER_AT);
                    ctx.log("the driver " + driver + " and the watcher " + watcher + " off the server's");
                    return Math.abs(driver) < AGREE && Math.abs(watcher) < AGREE;
                })
                .check("the other's state, while it stood, relayed as unchanged", ctx -> {
                    MovementComponent own = EsMpClient.ownMover(ctx);
                    int unchanged = own == null ? 0 : own.relayedStatesTakenUnchanged();
                    ctx.log(unchanged + " state(s) relayed as unchanged taken");
                    return unchanged > 0;
                }));

        // every frame the driver's client runs the watcher on a guess has the look it last heard of, a round trip old
        s.client(EsMpStage.DRIVER, "note the runs again before the watcher turns, run here", b -> b.check(
                        "the watcher run here", ctx -> runHere(EsMpClient.moverOf(ctx, EsMpStage.WATCHER_NAME)))
                .step("note", ctx -> ctx.put(RUNS, EsMpClient.physicsRunsAgain(ctx))));
        s.client(EsMpStage.WATCHER, "the watcher turns on the spot", b -> b.settleMs(1500)
                .step("a little every tick", ctx -> {
                    List<Float> turned = new ArrayList<>();
                    ctx.put(TURNED, turned);
                    ctx.put(STOP, EsMpClient.everyTick(ctx, at -> EsMpClient.turnViewBy(at, 6f), turned));
                })
                .step("stop", MpPhysicsProxyScenario::stopWatching)
                .check("turned every tick", ctx -> {
                    int turned = ctx.<List<Float>>get(TURNED).size();
                    ctx.log("turned " + turned + " tick(s)");
                    return turned >= 20;
                }));
        s.client(EsMpStage.DRIVER, "the watcher's look alone ran nothing again here", b -> b.settleMs(500)
                .step("the last of it heard", ctx -> {})
                .check("no runs again", ctx -> {
                    int runs = EsMpClient.physicsRunsAgain(ctx) - ctx.<Integer>get(RUNS);
                    ctx.log("the watcher turning on the spot ran the physics again " + runs + " time(s) here");
                    return runs <= 1;
                })
                .check("still run here", ctx -> runHere(EsMpClient.moverOf(ctx, EsMpStage.WATCHER_NAME))));

        s.server(
                "send the watcher far east",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X + 40, EsMpStage.Z));
        s.client(EsMpStage.DRIVER, "the driver draws the watcher from the server's frames again", b -> b.timeoutMs(
                        20_000)
                .waitUntil("not run here", ctx -> drawnFromTheServer(EsMpClient.moverOf(ctx, EsMpStage.WATCHER_NAME)))
                .check("its own body predicted still", MpPhysicsProxyScenario::predictsItsOwn));
        s.client(EsMpStage.WATCHER, "the watcher draws the driver from the server's frames again", b -> b.timeoutMs(
                        20_000)
                .waitUntil("not run here", ctx -> drawnFromTheServer(EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME)))
                .check("its own body predicted still", MpPhysicsProxyScenario::predictsItsOwn));

        s.teardownAllClients("give the keyboard back, stop watching", b -> b.step("release", EsMpClient::release)
                .step("stop watching", MpPhysicsProxyScenario::stopWatching));
        s.teardownServer("take the crate away, unmount both", sc -> {
            stopRecording();
            if (crate != null && crate.isValid()) {
                crate.destroy();
            }
            crate = null;
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.command(sc, "es unmount " + EsMpStage.WATCHER_NAME + " " + EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    private void crate(ServerContext sc) {
        LevelPhysics physics = LevelPhysics.of(sc.server().overworld());
        sc.check("MineBox3D runs on the server", physics != null);
        crate = physics.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(EsMpStage.X, EsMpStage.Y + HALF, EsMpStage.Z + CRATE_AT)
                .name(CRATE));
        crate.createShape(new ShapeDef().density(20f), Geometry.Box.of(HALF, HALF, HALF));
        LevelBodies.setSynced(crate, true);
    }

    private void record(ServerContext sc) {
        stopRecording();
        serverRows.clear();
        ServerPlayer driver = sc.player(EsMpStage.DRIVER), watcher = sc.player(EsMpStage.WATCHER);
        Vector3d at = new Vector3d();
        recording = event -> {
            // still called in the tick it is let go in, which may be the teardown's, after the driver's mover went
            MovementComponent mover = EsMpStage.driverMover(sc);
            ServerPrediction prediction = mover == null ? null : mover.peekPrediction();
            int frame = prediction == null
                    ? ServerPrediction.NONE_HEARD
                    : prediction.frameRanAt(driver.level().getGameTime());
            if (crate != null && crate.isValid()) {
                serverRows.add(new double[] {
                    frame == ServerPrediction.NONE_HEARD ? -1 : frame,
                    driver.getZ(),
                    watcher.getZ(),
                    crate.position(at).z
                });
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, recording);
    }

    private void stopRecording() {
        if (recording != null) {
            NeoForge.EVENT_BUS.unregister(recording);
            recording = null;
        }
    }

    private String rows() {
        StringBuilder out = new StringBuilder();
        for (double[] row : serverRows) {
            out.append((int) row[0])
                    .append(',')
                    .append(row[1])
                    .append(',')
                    .append(row[2])
                    .append(',')
                    .append(row[3])
                    .append(';');
        }
        return out.toString();
    }

    /**
     * Each of the driver's frames both ends have, while the server ran one of them a tick: the crate set moving here on
     * the frame it was there; the watcher walking up to it where the server had it; and no body ever a round trip of
     * walking off, though once the crate is between the two the contacts differ a little at each end and are run again.
     * A tick the server ran none of the driver's frames, or two, its world went on a tick the driver's did not have (its
     * frames are run as they come, doc 61 §3.16): from there the two ends are a tick or more apart until the physics runs
     * again, and only meeting again by the end is asked.
     */
    private static boolean sameFrames(TestContext ctx) {
        Map<Integer, double[]> server = new HashMap<>();
        List<Integer> ticks = new ArrayList<>();
        for (String row : ctx.<String>get(SERVER).split(";")) {
            if (row.isEmpty()) {
                continue;
            }
            String[] at = row.split(",");
            int frame = Integer.parseInt(at[0]);
            ticks.add(frame);
            if (frame >= 0) {
                server.put(
                        frame,
                        new double[] {Double.parseDouble(at[1]), Double.parseDouble(at[2]), Double.parseDouble(at[3])});
            }
        }
        List<double[]> both = new ArrayList<>();
        for (double[] sample : ctx.<List<double[]>>get(SAMPLES)) {
            double[] there = server.get((int) sample[4]);
            if (there != null) {
                both.add(new double[] {
                    sample[4], sample[0], sample[1], sample[2], there[0], there[1], there[2], sample[5], sample[6]
                });
            }
        }
        if (both.size() < 40) {
            ctx.log("only " + both.size() + " frame(s) both had");
            return false;
        }
        // from the first frame watched, the last before the server's ticks stop running one of the driver's frames each
        int inStepUntil = Integer.MAX_VALUE;
        for (int i = ticks.indexOf((int) both.getFirst()[0]) + 1; i > 0 && i < ticks.size(); i++) {
            if (ticks.get(i) != ticks.get(i - 1) + 1) {
                inStepUntil = ticks.get(i - 1);
                break;
            }
        }
        double crateFrom = both.getFirst()[6];
        int movedHere = -1, movedThere = -1, inStep = 0;
        boolean pushed = false;
        double walking = 0, most = 0, atTheEnd = 0;
        List<Double> watcherOff = new ArrayList<>(), crateOff = new ArrayList<>(), driverOff = new ArrayList<>();
        for (int i = 0; i < both.size(); i++) {
            double[] at = both.get(i);
            double driver = Math.abs(at[1] - at[4]), watcher = Math.abs(at[2] - at[5]), crate = Math.abs(at[3] - at[6]);
            driverOff.add(driver);
            watcherOff.add(watcher);
            crateOff.add(crate);
            if (i >= both.size() - 10) {
                atTheEnd = Math.max(atTheEnd, Math.max(driver, Math.max(watcher, crate)));
            }
            pushed |= crateFrom - at[6] > MOVED;
            if (at[0] > inStepUntil) {
                continue;
            }
            inStep++;
            most = Math.max(most, Math.max(driver, Math.max(watcher, crate)));
            if (movedThere < 0 && crateFrom - at[6] > MOVED) {
                movedThere = (int) at[0];
            }
            if (movedHere < 0 && crateFrom - at[3] > MOVED) {
                movedHere = (int) at[0];
            }
            if (movedThere < 0) {
                walking = Math.max(walking, watcher);
            }
        }
        ctx.log("over " + both.size() + " frame(s) both had, " + inStep + " with the server a frame a tick"
                + (inStepUntil == Integer.MAX_VALUE ? "" : " (until frame " + inStepUntil + ")")
                + ": the crate moved at frame " + movedHere + " here, " + movedThere + " on the server; walking up to"
                + " it the watcher at most " + walking + " off the server's; at most " + most + " off in step, "
                + atTheEnd + " over the last 10; all along the watcher " + spread(watcherOff) + ", the crate "
                + spread(crateOff) + ", the driver " + spread(driverOff));
        boolean same = inStep >= 15
                && pushed
                && walking < WALKING
                && (movedThere < 0 ? inStepUntil != Integer.MAX_VALUE : Math.abs(movedHere - movedThere) <= 1)
                && most < RUN_AWAY
                && atTheEnd < AGREE;
        if (!same) {
            // r: the physics here recording what the server's word is held against; m: the frame's physics tick held
            StringBuilder dump = new StringBuilder("frame | here d w c | server d w c | r m:");
            for (double[] at : both) {
                dump.append(String.format(
                        " # %d | %.3f %.3f %.3f | %.3f %.3f %.3f | %d %d",
                        (int) at[0], at[1], at[2], at[3], at[4], at[5], at[6], (int) at[7], (int) at[8]));
            }
            ctx.log(dump.toString());
        }
        return same;
    }

    /** The median, the 95th percentile and the most. */
    private static String spread(List<Double> offs) {
        double[] sorted = offs.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(sorted);
        if (sorted.length == 0) {
            return "none";
        }
        return String.format(
                "median %.4f, p95 %.4f, most %.4f",
                sorted[sorted.length / 2],
                sorted[Math.min(sorted.length - 1, (int) (sorted.length * 0.95))],
                sorted[sorted.length - 1]);
    }

    private static boolean predictsItsOwn(TestContext ctx) {
        MovementComponent mover = EsMpClient.ownMover(ctx);
        return mover != null && mover.role() == MovementRole.AUTONOMOUS && mover.movesInThePhysics();
    }

    private static boolean runHere(@Nullable MovementComponent mover) {
        return mover != null && mover.runsHere() && !mover.isInterpolating() && mover.movesInThePhysics();
    }

    private static boolean drawnFromTheServer(@Nullable MovementComponent mover) {
        return mover != null && !mover.runsHere() && mover.isInterpolating() && !mover.movesInThePhysics();
    }

    /**
     * The z of the driver's body, the watcher's and the crate; whether the watcher is run here; the driver's frame;
     * whether the physics here records what the server's word is held against, and has the frame's physics tick.
     */
    private static double[] sample(TestContext ctx) {
        MovementComponent own = EsMpClient.ownMover(ctx);
        MovementComponent watcher = EsMpClient.moverOf(ctx, EsMpStage.WATCHER_NAME);
        Vector3d crate = EsMpClient.replicaPosition(ctx, CRATE);
        ReplayBackend replay = own != null && own.backend() instanceof ReplayBackend r ? r : null;
        int frame = replay != null ? replay.latestTick() : -1;
        LevelPhysics physics = EsMpClient.physicsHere(ctx);
        return new double[] {
            bodyZ(own),
            bodyZ(watcher),
            crate == null ? Double.NaN : crate.z,
            watcher != null && watcher.runsHere() ? 1 : 0,
            frame,
            physics != null && physics.rewind().isWatching() && physics.rewind().recordedTick() != Long.MIN_VALUE
                    ? 1
                    : 0,
            replay != null && replay.physicsTickOf(frame) != Long.MIN_VALUE ? 1 : 0
        };
    }

    private static double bodyZ(@Nullable MovementComponent mover) {
        return mover != null
                        && mover.target() instanceof PhysicsBodyTarget physical
                        && physical.body().isValid()
                ? physical.body().position(new Vector3d()).z
                : Double.NaN;
    }

    /** Where this client has the player named so. */
    private static double zOf(TestContext ctx, String username) {
        var player = EsMpClient.playerNamed(ctx, username);
        return player == null ? Double.NaN : player.getZ();
    }

    private static void stopWatching(TestContext ctx) {
        Runnable stop = ctx.get(STOP);
        ctx.state().remove(STOP);
        if (stop != null) {
            stop.run();
        }
    }
}
