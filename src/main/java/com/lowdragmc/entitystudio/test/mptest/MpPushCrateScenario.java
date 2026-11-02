package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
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
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A predicting player walking into synced crates MineBox3D simulates</b> (doc 58 §19): the server's copy of the
 * driver pushes the real crates as any body the server moves does; the client's pushes their replicas, which MineBox3D
 * then simulates there till the server has the push, rather than leaving them a round trip behind in the way — so the two
 * ends agree, and next to nothing is corrected ({@link #hardlyCorrected}). Measured before that: eight corrections in a
 * second and a half of pushing.
 *
 * <p>Three walks: one crate; one crate into another (the second simulated with it, not a wall held where the server last
 * had it); one crate into a body the client does not have (handed back as it touches it, the driver corrected to where
 * the server stopped it). After each, the replicas are where the server has the crates — handed back, not left where they
 * were simulated to.
 */
@LDLRegister(name = "es_mp_push_crate", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPushCrateScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.push_crate.corrections";
    private static final String CRATE = "es_crate", FIRST = "es_crate_first", SECOND = "es_crate_second",
            AGAINST = "es_crate_against";
    /** A body that is not synced: the driver's client never has it. */
    private static final String HIDDEN = "es_hidden";
    /** How far south of the driver a crate starts, blocks, and its half size. */
    private static final double AHEAD = 1.6;
    private static final float HALF = 0.4f;
    /** Where the second and third walks are, east and west of the first. */
    private static final double EAST = EsMpStage.X + 3, WEST = EsMpStage.X - 3;

    private final List<Body> bodies = new ArrayList<>();

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "prediction")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b
                .step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the driver, the watcher out of the way to the east", sc -> EsMpStage.stand(sc, 7, 0, 0f));
        s.server("wear the mover", sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "replace"));
        s.serverSettle(20);

        // one crate
        s.server("a synced crate just ahead of the driver", sc -> crate(sc, CRATE, EsMpStage.X, EsMpStage.Z + AHEAD));
        s.serverSettle(20);
        walk(s, "the crate", new String[]{CRATE});
        s.client(EsMpStage.DRIVER, "hardly corrected for pushing it: the client's crate goes as the server's", b -> b
                .check("hardly any corrections", MpPushCrateScenario::hardlyCorrected));
        s.server("the crate was pushed on the server", sc -> {
            double went = named(CRATE).position(new Vector3d()).z - (EsMpStage.Z + AHEAD);
            sc.log("the crate went " + went + " blocks south");
            sc.check("pushed along, not a wall", went > 0.5);
        });
        sameAsServer(s, CRATE);

        // one crate into another
        s.server("two crates in a row ahead of the driver, east of the first walk", sc -> {
            EsMpStage.place(sc.player(EsMpStage.DRIVER), sc.server().overworld(), EAST, EsMpStage.Z);
            crate(sc, FIRST, EAST, EsMpStage.Z + AHEAD);
            crate(sc, SECOND, EAST, EsMpStage.Z + AHEAD + 2 * HALF + 0.3);
        });
        s.serverSettle(20);
        walk(s, "the first crate into the second", new String[]{FIRST, SECOND});
        s.client(EsMpStage.DRIVER, "hardly corrected for it", b -> b
                .check("hardly any corrections", MpPushCrateScenario::hardlyCorrected));
        s.server("the second crate pushed along by the first", sc -> {
            double went = named(SECOND).position(new Vector3d()).z - (EsMpStage.Z + AHEAD + 2 * HALF + 0.3);
            sc.log("the second crate went " + went + " blocks south");
            sc.check("pushed along, not a wall", went > 0.3);
        });
        sameAsServer(s, FIRST);
        sameAsServer(s, SECOND);

        // one crate into a body the client does not have
        s.server("a crate ahead of the driver, west of the first walk, a body its client does not have just past it", sc -> {
            EsMpStage.place(sc.player(EsMpStage.DRIVER), sc.server().overworld(), WEST, EsMpStage.Z);
            crate(sc, AGAINST, WEST, EsMpStage.Z + AHEAD);
            Body hidden = LevelPhysics.of(sc.server().overworld()).createBody(new BodyDef().type(BodyType.STATIC)
                    .position(WEST, EsMpStage.Y + 0.5, EsMpStage.Z + AHEAD + HALF + 0.6).name(HIDDEN));
            hidden.createShape(new ShapeDef(), Geometry.Box.of(1, 0.5f, 0.25f)); // its face 0.35 past the crate's
            bodies.add(hidden);
        });
        s.serverSettle(20);
        walk(s, "the crate into what it cannot see", new String[0]);
        s.server("stopped against it on the server", sc -> {
            double front = named(AGAINST).position(new Vector3d()).z + HALF;
            double face = EsMpStage.Z + AHEAD + HALF + 0.35;
            sc.check("the crate's front at the hidden body's face", Math.abs(front - face) < 0.05);
        });
        sameAsServer(s, AGAINST);
        s.fetch("es.mp.push_crate.driver_z", "where the server has the driver", Double.class,
                sc -> sc.player(EsMpStage.DRIVER).getZ());
        s.client(EsMpStage.DRIVER, "the driver where the server has it: corrected back from where it walked on", b -> b
                .check("at the server's", ctx -> {
                    double off = Math.abs(EsMpClient.ownPosition(ctx).z - ctx.<Double>get("es.mp.push_crate.driver_z"));
                    ctx.log("walking a crate into what it cannot see cost " + corrections(ctx)
                            + " correction(s); the driver ends " + off + " off the server's");
                    return off < 0.05;
                }));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("take the bodies away, unmount", sc -> {
            for (Body body : bodies) {
                if (body.isValid()) {
                    body.destroy();
                }
            }
            bodies.clear();
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    /**
     * The driver walks south for a second and a half into what is ahead: the replicas named in {@code predicted} simulated
     * on its client while it pushes them; then let go, and waited for till every replica is the server's again.
     */
    private static void walk(MPScenarioBuilder s, String what, String[] predicted) {
        s.client(EsMpStage.DRIVER, "the driver walks " + what, b -> {
            b.step("hands off", EsMpClient::release)
                    .timeoutMs(20_000)
                    .waitUntil("its copy is the one predicting", ctx -> {
                        MovementComponent mover = EsMpClient.ownMover(ctx);
                        return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                    })
                    .settleMs(500)
                    .step("note its corrections", ctx -> {
                        ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied());
                        ctx.put(CORRECTIONS + ".distance", EsMpClient.ownMover(ctx).correctionDistance());
                    })
                    .step("walk", EsMpClient::holdForward);
            // ⚠️ a settle is the wait after the step it comes before: W held on for a second once the crates are met
            b.settleMs(1000).waitUntil("what it pushes simulated here, not waiting a round trip for the server to move it",
                    ctx -> {
                        for (String name : predicted) {
                            if (!EsMpClient.predictsBody(ctx, name)) {
                                return false;
                            }
                        }
                        return true;
                    });
            b.settleMs(600)
                    .step("stop", EsMpClient::release)
                    .step("count its corrections", ctx -> {
                        ctx.put(CORRECTIONS + ".cost", EsMpClient.ownMover(ctx).correctionsApplied()
                                - ctx.<Integer>get(CORRECTIONS));
                        double moved = EsMpClient.ownMover(ctx).correctionDistance()
                                - ctx.<Double>get(CORRECTIONS + ".distance");
                        ctx.put(CORRECTIONS + ".moved", moved);
                        ctx.log("they moved it " + moved + " blocks in all");
                    })
                    .timeoutMs(10_000)
                    .waitUntil("every crate the server's again", ctx -> !EsMpClient.predictsBody(ctx, CRATE)
                            && !EsMpClient.predictsBody(ctx, FIRST) && !EsMpClient.predictsBody(ctx, SECOND)
                            && !EsMpClient.predictsBody(ctx, AGAINST));
        });
    }

    /**
     * The last walk cost no more than a jittery link does: a tick no request arrives in and two in the next runs two of the
     * driver's frames against one MineBox3D step on the server, so the second is stopped by a crate that has not moved yet
     * (doc 54 §14.2, left as it is) — measured 2 to 5 corrections of 0.08 to 0.16 blocks in about one walk in ten. Before
     * the client simulated what it pushes, a walk cost eight.
     */
    private static boolean hardlyCorrected(TestContext ctx) {
        int cost = corrections(ctx);
        return cost <= 6 && ctx.<Double>get(CORRECTIONS + ".moved") < 1.0;
    }

    /** The corrections the last walk cost, as counted when it let go. */
    private static int corrections(TestContext ctx) {
        int cost = ctx.<Integer>get(CORRECTIONS + ".cost");
        ctx.log("the walk cost " + cost + " correction(s)");
        return cost;
    }

    /** The driver's replica of the crate {@code name} where the server has it: handed back, not left where it was simulated to. */
    private void sameAsServer(MPScenarioBuilder s, String name) {
        String key = "es.mp.push_crate." + name;
        s.fetch(key, "where the server has " + name, Double.class, sc -> named(name).position(new Vector3d()).z);
        s.client(EsMpStage.DRIVER, "the driver's replica of " + name + " where the server has it", b -> b
                .check(name + " at the server's", ctx -> {
                    Vector3d here = EsMpClient.replicaPosition(ctx, name);
                    double off = here == null ? Double.NaN : Math.abs(here.z - ctx.<Double>get(key));
                    ctx.log(name + " is " + off + " off the server's");
                    return off < 0.01;
                }));
    }

    private void crate(ServerContext sc, String name, double x, double z) {
        LevelPhysics physics = LevelPhysics.of(sc.server().overworld());
        sc.check("MineBox3D runs on the server", physics != null);
        Body body = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(x, EsMpStage.Y + HALF, z).name(name));
        body.createShape(new ShapeDef().density(20f), Geometry.Box.of(HALF, HALF, HALF));
        LevelBodies.setSynced(body, true);
        bodies.add(body);
    }

    private Body named(String name) {
        for (Body body : bodies) {
            if (body.isValid() && name.equals(body.name())) {
                return body;
            }
        }
        throw new IllegalStateException("no body " + name);
    }
}
