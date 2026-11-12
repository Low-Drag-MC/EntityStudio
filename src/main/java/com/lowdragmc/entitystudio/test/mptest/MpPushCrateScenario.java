package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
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
import java.util.List;
import org.joml.Vector3d;

/**
 * <b>A predicting player walking into a synced crate MineBox3D simulates</b>: the mover pushes no rigid body — Unreal's
 * Mover, which puts no force into physics bodies — so the crate is a wall to both copies of the driver, stays where it is
 * on the server, and nothing is corrected for it. (Pushing it, the server's copy moved a crate the client could only see a
 * round trip later: eight corrections in a second and a half.)
 */
@LDLRegister(
        name = "es_mp_push_crate",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPushCrateScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.push_crate.corrections";
    private static final String CRATE = "es_crate";
    private static final String CRATE_Z = "es.mp.push_crate.crate_z", DRIVER_Z = "es.mp.push_crate.driver_z";
    /** How far south of the driver the crate starts, blocks, and its half size. */
    private static final double AHEAD = 1.6;

    private static final float HALF = 0.4f;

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
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the driver, the watcher out of the way to the east", sc -> EsMpStage.stand(sc, 7, 0, 0f));
        s.server(
                "wear the mover", sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "replace"));
        s.serverSettle(20);
        s.server("a synced crate just ahead of the driver", sc -> crate(sc, CRATE, EsMpStage.X, EsMpStage.Z + AHEAD));
        s.serverSettle(20);

        s.client(EsMpStage.DRIVER, "the driver walks into the crate for a second and a half", b -> b.step(
                        "hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(500)
                .step(
                        "note its corrections",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied()))
                // ⚠️ a settle is the wait after the step it comes before
                .settleMs(1500)
                .step("walk", EsMpClient::holdForward)
                .settleMs(1000)
                .step("stop", EsMpClient::release)
                .check("not corrected for walking into it", ctx -> {
                    int cost = EsMpClient.ownMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("walking into the crate cost " + cost + " correction(s)");
                    return cost == 0;
                }));
        s.server("the crate stayed on the server, the driver stopped at it", sc -> {
            double went = named(CRATE).position(new Vector3d()).z - (EsMpStage.Z + AHEAD);
            double gap = (EsMpStage.Z + AHEAD - HALF)
                    - (sc.player(EsMpStage.DRIVER).getZ()
                            + sc.player(EsMpStage.DRIVER).getBbWidth() / 2);
            sc.log("the crate went " + went + " blocks south; the driver's front is " + gap + " short of its face");
            sc.check("a wall, not pushed", Math.abs(went) < 0.01);
            sc.check("walked up to it", gap > -0.01 && gap < 0.05);
        });
        s.fetch(CRATE_Z, "where the server has the crate", Double.class, sc -> named(CRATE)
                .position(new Vector3d())
                .z);
        s.fetch(DRIVER_Z, "where the server has the driver", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getZ());
        s.client(EsMpStage.DRIVER, "the driver's client has both where the server has them", b -> b.check(
                        "the crate at the server's", ctx -> {
                            Vector3d here = EsMpClient.replicaPosition(ctx, CRATE);
                            double off = here == null ? Double.NaN : Math.abs(here.z - ctx.<Double>get(CRATE_Z));
                            ctx.log("the crate is " + off + " off the server's");
                            return off < 0.01;
                        })
                .check("the driver at the server's", ctx -> {
                    double off = Math.abs(EsMpClient.ownPosition(ctx).z - ctx.<Double>get(DRIVER_Z));
                    ctx.log("the driver is " + off + " off the server's");
                    return off < 0.01;
                }));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("take the crate away, unmount", sc -> {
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

    private void crate(ServerContext sc, String name, double x, double z) {
        LevelPhysics physics = LevelPhysics.of(sc.server().overworld());
        sc.check("MineBox3D runs on the server", physics != null);
        Body body = physics.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(x, EsMpStage.Y + HALF, z)
                .name(name));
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
