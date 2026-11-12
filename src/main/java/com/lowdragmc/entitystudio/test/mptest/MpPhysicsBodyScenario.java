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
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import org.joml.Vector3d;

/**
 * <b>A player whose mover has the physics backend on, walking into a synced crate</b> (doc 61 §3.9): on the server the
 * player is a body of the physics and pushes the crate along; its client predicts its own body and the crate round it,
 * the physics run again where the server's word is more than 10 cm off what it ran — which a push on a LAN seldom is.
 * Where both stopped, the client has the player and the crate where the server has them.
 */
@LDLRegister(
        name = "es_mp_physics_body",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPhysicsBodyScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.physics_body.corrections";
    private static final String RUNS = "es.mp.physics_body.runs";
    /**
     * At most so many runs again over the push and the second after it: no storm. ⚠️ Not none — measured 4 to 7 (doc 61
     * §3.9.1): the capsule rides up on the crate's top edge and the crate tips, at frames a little apart on the two ends
     * (contacts are not restored by a run again, Unreal's neither), so the crate's turn is off by more than Unreal's 4°.
     * No correction at all: a physics character's state goes to its client every frame instead (§3.9.4).
     */
    private static final int MAX_RUNS = 12, MAX_CORRECTIONS = 0;

    private static final String CRATE = "es_physics_crate";
    private static final String CRATE_Z = "es.mp.physics_body.crate_z", DRIVER_Z = "es.mp.physics_body.driver_z";
    /** How far south of the driver the crate starts, blocks, and its half size. */
    private static final double AHEAD = 1.6;

    private static final float HALF = 0.4f;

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
        s.server("stand the driver, the watcher out of the way to the east", sc -> EsMpStage.stand(sc, 7, 0, 0f));
        s.server(
                "wear the mover with the physics backend",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.PHYSICS_BODY, "replace"));
        s.serverSettle(20);
        s.server("a synced crate just ahead of the driver", this::crate);
        s.serverSettle(20);

        s.client(EsMpStage.DRIVER, "the driver walks into the crate for a second and a half", b -> b.step(
                        "hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its copy steers the body, a body of its own physics", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null
                            && mover.role() == MovementRole.AUTONOMOUS
                            && mover.movesInThePhysics()
                            && !mover.isInterpolating();
                })
                .waitUntil("the crate simulated here, round it", ctx -> {
                    var crate = EsMpClient.replicaNamed(ctx, CRATE);
                    return crate != null && SyncedBodies.isSimulated(crate);
                })
                .step("note its corrections and runs again", ctx -> {
                    ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied());
                    ctx.put(RUNS, EsMpClient.physicsRunsAgain(ctx));
                })
                // ⚠️ a settle is the wait after the step it comes before
                .settleMs(1500)
                .step("walk", EsMpClient::holdForward)
                .settleMs(1000)
                .step("stop", EsMpClient::release)
                .settleMs(1000)
                .check("seldom run again or corrected", ctx -> {
                    int corrected = EsMpClient.ownMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    int runs = EsMpClient.physicsRunsAgain(ctx) - ctx.<Integer>get(RUNS);
                    ctx.log("walking into the crate: " + corrected + " correction(s), the physics run again " + runs
                            + " time(s)");
                    return corrected <= MAX_CORRECTIONS && runs <= MAX_RUNS;
                }));
        s.server("the server's body pushed the crate and walked on behind it", sc -> {
            double went = crate.position(new Vector3d()).z - (EsMpStage.Z + AHEAD);
            double front = sc.player(EsMpStage.DRIVER).getZ()
                    + sc.player(EsMpStage.DRIVER).getBbWidth() / 2;
            sc.log("the crate went " + went + " blocks south; the driver's front is at " + front
                    + ", where its face started at " + (EsMpStage.Z + AHEAD - HALF));
            sc.check("pushed", went > 0.5);
            sc.check("walked on", front > EsMpStage.Z + AHEAD - HALF + 0.3);
        });
        s.serverSettle(20);
        s.fetch(CRATE_Z, "where the server has the crate", Double.class, sc -> crate.position(new Vector3d()).z);
        s.fetch(DRIVER_Z, "where the server has the driver", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getZ());
        // within what runs the physics again (Unreal's 10 cm): nearer is not held on either end
        s.client(EsMpStage.DRIVER, "the driver's client has both where the server has them", b -> b.check(
                        "the crate at the server's", ctx -> {
                            Vector3d here = EsMpClient.replicaPosition(ctx, CRATE);
                            double off = here == null ? Double.NaN : Math.abs(here.z - ctx.<Double>get(CRATE_Z));
                            ctx.log("the crate is " + off + " off the server's");
                            return off < 0.1;
                        })
                .check("the driver at the server's", ctx -> {
                    double off = Math.abs(EsMpClient.ownPosition(ctx).z - ctx.<Double>get(DRIVER_Z));
                    ctx.log("the driver is " + off + " off the server's");
                    return off < 0.1;
                }));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("take the crate away, unmount", sc -> {
            if (crate != null && crate.isValid()) {
                crate.destroy();
            }
            crate = null;
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    private void crate(ServerContext sc) {
        LevelPhysics physics = LevelPhysics.of(sc.server().overworld());
        sc.check("MineBox3D runs on the server", physics != null);
        crate = physics.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(EsMpStage.X, EsMpStage.Y + HALF, EsMpStage.Z + AHEAD)
                .name(CRATE));
        crate.createShape(new ShapeDef().density(20f), Geometry.Box.of(HALF, HALF, HALF));
        LevelBodies.setSynced(crate, true);
    }
}
