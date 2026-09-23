package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>A shove that crosses a real connection.</b>
 *
 * <p>The GameTests prove a layered move survives a rollback on one machine. What they cannot reach is
 * the arrangement the type was actually built for: the server decides a body was hit, the
 * <b>predicting</b> client has already simulated past that moment without knowing, and a correction
 * has to arrive and put the shove into a timeline the client had already written.
 *
 * <p>That is three separate things, and every one of them fails silently:
 * <ul>
 *   <li>the group is {@code NET}, so a shove has to reach the driver at all;</li>
 *   <li>the driver is {@code AUTONOMOUS} and <b>refuses ordinary broadcasts</b> by design, so it can
 *       only learn about the shove through a correction;</li>
 *   <li>and the replay after that correction has to re-run the shove rather than discard it — which
 *       is exactly what the {@code addImpulse} this replaced could never do.</li>
 * </ul>
 *
 * <p>The driver is <b>walking</b> when it is hit, on purpose. A stationary body moved by a shove
 * proves the shove arrived; a walking one also proves the shove <i>overcame</i> the walk rather than
 * being averaged into it — vanilla's own formula halves the existing velocity before subtracting the
 * push, and what reaches the mover is the whole of that difference.
 *
 * <h2>⚠️ What the first half does NOT prove</h2>
 *
 * <p>Measured, by mutating the knockback bridge back to writing the velocity straight in: the
 * knockback half of this scenario <b>still passes</b> — client and server 0.0 apart. That is not a
 * weak test, it is a true fact about the case: a <i>server-side, instantaneous</i> shove is carried
 * by the correction's velocity whatever produced it, because the server does not replay and the
 * client restores the post-shove velocity wholesale.
 *
 * <p>So the second half exists, and it is the discriminating one: a shove <b>with a duration</b>,
 * which the client has to keep applying between corrections. A velocity written in once is a single
 * instant and cannot be replayed; a layered move is state, crosses in the correction, and is re-run.
 * That is the case the whole type was built for, and it is the case that goes red without it.
 */
@LDLRegister(name = "es_mp_knockback", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpKnockbackScenario implements MPScenario {

    /** Long enough to be at a steady walking speed when the hit lands. */
    private static final int WALK_MS = 1200;

    private static final String SERVER_Z_BEFORE = "es.mp.kb.server_z_before";
    private static final String SERVER_Z_AFTER = "es.mp.kb.server_z_after";
    private static final String SERVER_SPEED = "es.mp.kb.server_speed";
    private static final String PUSH_Z = "es.mp.kb.push_z";
    private static final String PUSH_ACTIVE = "es.mp.kb.push_active";
    private static final String PUSH_SPEED = "es.mp.kb.push_speed";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "layered", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b
                .step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver facing +Z, the watcher behind",
                sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver takes the controls and walks", b -> b
                .timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(WALK_MS)
                .step("hold W", EsMpClient::holdForward));

        // ⚠️ The hit is dealt on the SERVER and nowhere else. A shove the client also applied locally
        // would pass this scenario without the correction ever having worked — the client would be
        // right by having guessed, which is precisely the thing that cannot be told apart from
        // replication working unless only one side is allowed to know.
        // ⚠️ Fetched, not put in the scratch map. Scratch is per-process — a value the server
        // `put`s is invisible to every client, so a check reading it would silently compare against
        // its own fallback for ever. Only fetch() crosses.
        s.fetch(SERVER_Z_BEFORE, "where the server has the driver before the hit", Double.class,
                sc -> sc.player(EsMpStage.DRIVER).getZ());

        s.server("hit the driver, on the server only", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            // pushed backwards: the driver is walking +Z, so a shove from +Z fights the walk and the
            // two cannot be confused for one another
            driver.knockback(1.6, 0.0, 1.0);
        });
        // ⚠️ The sanity check is the VELOCITY rather than the layered move that carried it. Vanilla
        // writes a shove into deltaMovement and the mover notices on its next tick
        // (MovementComponent.absorbExternalPush) — so at the instant knockback returns there is
        // nothing queued yet, and one tick later the move has already been spent and dropped,
        // because a shove lasts exactly one tick. What the shove leaves behind is the velocity.
        // ⚠️⚠️ WAITED for, not read once a tick later. The server simulates the driver's body only
        // when a request from it has arrived (ServerPrediction spends one per move), so the tick
        // after the hit is the tick the shove lands on only if that tick's request was already
        // there. One run in five it was not, and a single look read the walk.
        s.serverWaitUntil("the shove reached the server's solver: travelling backwards, against "
                + "the walk it was doing", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null && mover.state().velocity.z < -1f;
        });
        s.serverSettle(5);

        // ⚠️ Everything comes to rest BEFORE the comparison. The first version of this scenario
        // fetched the server's position six ticks after the hit and then asked a still-walking
        // client to match it — comparing a live number against a stale one, which cannot converge
        // and times out looking exactly like a replication failure.
        s.client(EsMpStage.DRIVER, "the driver stops pressing", b -> b
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("and comes to rest", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.horizontalSpeed() < 0.5f;
                }));
        s.serverWaitUntil("and so does the server's copy", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() < 0.5f;
        });
        s.serverSettle(4);

        s.fetch(SERVER_Z_AFTER, "where the server has the driver once everything is still",
                Double.class, sc -> sc.player(EsMpStage.DRIVER).getZ());

        s.client(EsMpStage.DRIVER, "the shove reached the predicting client", b -> {
            // A correction is the ONLY channel that can carry this: an autonomous copy refuses the
            // ordinary broadcast. So if this client is standing where the server says, reconciliation
            // put it there — and if the shove had been lost in the replay, this client would be
            // roughly a knockback's worth of blocks further forward, at rest, for ever.
            b.check("this client is where the server says, at rest", ctx -> {
                double server = ctx.get(SERVER_Z_AFTER);
                var player = ctx.mc().player;
                double here = player == null ? Double.NaN : player.getZ();
                ctx.log("server " + server + ", here " + here + ", " + (here - server) + " apart");
                return Math.abs(here - server) < 1.0;
            });

            // Pushed BACK, not merely slowed. The driver was walking +Z at about 4 b/s and the hit
            // sends it -Z at about 32, so a body that had only been stopped would have finished
            // ahead of where it was hit — this is what tells "the shove replaced the walk" apart
            // from "the shove was averaged into it", which is the meaning of OVERRIDE_VELOCITY.
            b.check("and the hit sent it backwards through its own walk", ctx -> {
                double before = ctx.get(SERVER_Z_BEFORE);
                double after = ctx.get(SERVER_Z_AFTER);
                ctx.log("hit at " + before + ", came to rest at " + after
                        + " (walking +Z the whole time)");
                return after < before;
            });
        });

        s.server("and the shove ended rather than lingering", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.check("a zero-duration move does not survive its tick",
                    mover != null && mover.state().layered.isEmpty());
        });

        // ---- the half that a velocity written straight in cannot pass ----

        // ⚠️ Five seconds, not the half a second this first used. A layered move has to outlive the
        // harness's own latency to be observable at all: two fetches and a barrier are several
        // hundred milliseconds of server ticks, and a ten-tick push had expired before anything
        // could look at it — which reads exactly like "the client never got it".
        s.server("push the driver for five seconds, server side only", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            mover.queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered
                    .LinearVelocityMove.push(new org.joml.Vector3f(0f, 0f, -3f), 5f,
                            com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode
                                    .OVERRIDE_VELOCITY));
            sc.check("the push is running on the server", mover.state().layered.size() == 1);
        });
        // sampled while it is still going, so what the client is compared against is a body being
        // pushed rather than one that has finished being pushed
        s.serverSettle(4);
        s.fetch(PUSH_ACTIVE, "whether the server is still pushing", Integer.class,
                sc -> EsMpStage.driverMover(sc).state().layered.size());
        // ⚠️ SPEED, not position. Position is the integral of the push, so comparing a fetched
        // sample against a live client reading measures the gap between the two readings — a
        // previous version of this check failed by exactly 3.75 blocks, which is 3 b/s times the
        // 1.25 s the intervening steps took. The velocity a push produces is constant for its
        // duration and so says "the same push is running here" without depending on when you look.
        s.fetch(PUSH_SPEED, "and how fast that push is moving it", Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::horizontalSpeed));

        s.client(EsMpStage.DRIVER, "the predicting client is running the same push", b -> {
            b.check("the server says the push is still going", ctx ->
                    ctx.<Integer>get(PUSH_ACTIVE) > 0);

            // ⚠️ THE assertion of this file. The client is autonomous: it refuses broadcasts and
            // simulates its own ticks, so the only way it can be running a move nobody told it to
            // start is that the correction carried the move itself and its replay re-ran it.
            //
            // It went red for real: the client discarded every one of these because it had never
            // class-loaded LinearVelocityMove, so its type registry was empty and the wire index
            // resolved to nothing. See LayeredMoves.bootstrap.
            b.timeoutMs(10_000).waitUntil("and this client is running it too", ctx -> {
                MovementComponent mover = EsMpClient.ownMover(ctx);
                return mover != null && !mover.state().layered.isEmpty();
            });
            b.check("at the same speed the server is pushing it", ctx -> {
                MovementComponent mover = EsMpClient.ownMover(ctx);
                double server = ctx.get(PUSH_SPEED);
                double here = mover == null ? Double.NaN : mover.horizontalSpeed();
                ctx.log("push speed: server " + server + ", here " + here
                        + " (layered=" + (mover == null ? -1 : mover.state().layered.size()) + ")");
                return Math.abs(here - server) < 0.5;
            });
        });

        // And then position, which is only comparable once nothing is moving. Cancelling on the
        // server rather than waiting out the five seconds: what is being checked is that the two
        // ends agree, not how long a push lasts.
        s.server("stop the push", sc -> EsMpStage.driverMover(sc).cancelLayeredMoves(
                com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.TYPE));
        s.serverWaitUntil("and the server's copy comes to rest", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() < 0.5f;
        });
        s.serverSettle(6);
        s.fetch(PUSH_Z, "where the push left it, once everything is still", Double.class,
                sc -> sc.player(EsMpStage.DRIVER).getZ());

        s.client(EsMpStage.DRIVER, "and the two ends agree about where the push left it", b -> b
                .timeoutMs(10_000)
                .waitUntil("this client stops too", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.horizontalSpeed() < 0.5f;
                })
                .check("at the same place", ctx -> {
                    double server = ctx.get(PUSH_Z);
                    var player = ctx.mc().player;
                    double here = player == null ? Double.NaN : player.getZ();
                    ctx.log("after the push: server " + server + ", here " + here
                            + ", " + (here - server) + " apart");
                    return Math.abs(here - server) < 1.0;
                }));

        s.teardownAllClients("give the keyboard back", b -> b
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }
}
