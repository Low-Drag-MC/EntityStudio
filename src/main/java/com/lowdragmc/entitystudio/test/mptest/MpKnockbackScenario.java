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
 * the arrangement the type was actually built for: the server decides a body was hit, and the
 * <b>predicting</b> client has to run the shove on the frame the server does.
 *
 * <p>Two halves, and every part of them fails silently:
 * <ul>
 *   <li>a blow: the server puts it on a frame the client has not run yet and tells it which
 *       ({@code MovementComponent.scheduleForTheDriver}, Unreal's {@code Schedule Layered Move (Authority)}), so it
 *       arrives without a correction — the driver is {@code AUTONOMOUS}, refuses ordinary broadcasts and takes no
 *       shove of its own from anything but the world (doc 54 §9);</li>
 *   <li>a push the server queued for itself: it reaches the driver through a correction, whose replay has to re-run
 *       the shove rather than discard it — which is exactly what the {@code addImpulse} this replaced could never
 *       do.</li>
 * </ul>
 *
 * <p>The driver is <b>walking</b> when it is hit, on purpose. A stationary body moved by a shove
 * proves the shove arrived; a walking one also proves the shove <i>overcame</i> the walk rather than
 * being averaged into it — vanilla's own formula halves the existing velocity before subtracting the
 * push, and what reaches the mover is the whole of that difference.
 *
 * <h2>⚠️ What the first half does NOT prove</h2>
 *
 * <p>Where the two ends end up, alone. Measured, by mutating the knockback bridge back to writing the velocity
 * straight in, when the blow still arrived by a correction: client and server <b>still</b> 0.0 apart — a
 * <i>server-side, instantaneous</i> shove is carried by the correction's velocity whatever produced it, because the
 * server does not replay and the client restores the post-shove velocity wholesale. What tells the schedule apart is
 * that no correction was needed at all, which the first half now also asks.
 *
 * <p>So the second half exists, and it is the discriminating one for the replay: a shove <b>with a duration</b>,
 * which the client has to keep applying between corrections. A velocity written in once is a single
 * instant and cannot be replayed; a layered move is state, crosses in the correction, and is re-run.
 * That is the case the whole type was built for, and it is the case that goes red without it.
 */
@LDLRegister(
        name = "es_mp_knockback",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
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
    /** The driver's own count, kept on its own client: scratch does not cross processes. */
    private static final String CORRECTED_BEFORE = "es.mp.kb.corrected_before";

    private static final String BLOW_FROM = "es.mp.kb.blow_from";
    private static final String BLOW_TO = "es.mp.kb.blow_to";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "layered", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver facing +Z, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server(
                "give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver takes the controls and walks", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(WALK_MS)
                .step("hold W", EsMpClient::holdForward)
                .step(
                        "count the corrections so far",
                        ctx -> ctx.put(
                                CORRECTED_BEFORE, EsMpClient.ownMover(ctx).correctionsApplied())));

        // ⚠️ The hit is dealt on the SERVER and nowhere else. A shove the client also applied locally
        // would pass this scenario without the correction ever having worked — the client would be
        // right by having guessed, which is precisely the thing that cannot be told apart from
        // replication working unless only one side is allowed to know.
        // ⚠️ Fetched, not put in the scratch map. Scratch is per-process — a value the server
        // `put`s is invisible to every client, so a check reading it would silently compare against
        // its own fallback for ever. Only fetch() crosses.
        s.fetch(SERVER_Z_BEFORE, "where the server has the driver before the hit", Double.class, sc -> sc.player(
                        EsMpStage.DRIVER)
                .getZ());

        s.server("hit the driver, on the server only", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            // pushed backwards: the driver is walking +Z, so a shove from +Z fights the walk and the
            // two cannot be confused for one another
            driver.knockback(1.6, 0.0, 1.0);
            // ⚠️ and marked hurt, as a blow is (LivingEntity.hurt → markHurt): the server then echoes its own velocity
            // to the player it belongs to (ServerEntity.sendChanges), which the steering client must not take for a
            // second shove
            driver.hurtMarked = true;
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
        s.serverWaitUntil(
                "the shove reached the server's solver: travelling backwards, against " + "the walk it was doing",
                sc -> {
                    MovementComponent mover = EsMpStage.driverMover(sc);
                    return mover != null && mover.state().velocity.z < -1f;
                });
        s.serverSettle(5);

        // ⚠️ Everything comes to rest BEFORE the comparison. The first version of this scenario
        // fetched the server's position six ticks after the hit and then asked a still-walking
        // client to match it — comparing a live number against a stale one, which cannot converge
        // and times out looking exactly like a replication failure.
        s.client(EsMpStage.DRIVER, "the driver stops pressing", b -> b.step("let go", EsMpClient::release)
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

        s.fetch(
                SERVER_Z_AFTER,
                "where the server has the driver once everything is still",
                Double.class,
                sc -> sc.player(EsMpStage.DRIVER).getZ());

        s.client(EsMpStage.DRIVER, "the shove reached the predicting client", b -> {
            // The server put the shove on a frame this client had not run and told it which
            // (MovementComponent.scheduleForTheDriver — Unreal's Schedule Layered Move (Authority)); an autonomous
            // copy refuses the ordinary broadcast, and takes no shove of its own from anything but the world. So if
            // this
            // client is standing where the server says, the schedule put it there — and had the shove been lost, this
            // client would be roughly a knockback's worth of blocks further forward, at rest, for ever.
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
                ctx.log("hit at " + before + ", came to rest at " + after + " (walking +Z the whole time)");
                return after < before;
            });

            // ⭐ Without a correction: on the frame both ends were told, rather than the server's alone and the client
            // dragged after it. ⚠️ Until doc 54 §9 this was how it arrived, and this client also took the hurt's echo
            // of
            // the server's velocity for a shove of its own.
            b.check("and it got there without being corrected", ctx -> {
                int before = ctx.get(CORRECTED_BEFORE);
                int now = EsMpClient.ownMover(ctx).correctionsApplied();
                ctx.log("corrections: " + before + " before the hit, " + now + " now");
                return now == before;
            });
        });

        s.server("and the shove ended rather than lingering", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.check(
                    "a zero-duration move does not survive its tick",
                    mover != null && mover.state().layered.isEmpty());
        });

        // ---- the half that a velocity written straight in cannot pass ----

        // ⚠️ Five seconds, not the half a second this first used. A layered move has to outlive the
        // harness's own latency to be observable at all: two fetches and a barrier are several
        // hundred milliseconds of server ticks, and a ten-tick push had expired before anything
        // could look at it — which reads exactly like "the client never got it".
        s.server("push the driver for five seconds, server side only", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            mover.queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.push(
                    new org.joml.Vector3f(0f, 0f, -3f),
                    5f,
                    com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.OVERRIDE_VELOCITY));
            sc.check("the push is running on the server", mover.state().layered.size() == 1);
        });
        // sampled while it is still going, so what the client is compared against is a body being
        // pushed rather than one that has finished being pushed
        s.serverSettle(4);
        s.fetch(PUSH_ACTIVE, "whether the server is still pushing", Integer.class, sc -> EsMpStage.driverMover(sc)
                .state()
                .layered
                .size());
        // ⚠️ SPEED, not position. Position is the integral of the push, so comparing a fetched
        // sample against a live client reading measures the gap between the two readings — a
        // previous version of this check failed by exactly 3.75 blocks, which is 3 b/s times the
        // 1.25 s the intervening steps took. The velocity a push produces is constant for its
        // duration and so says "the same push is running here" without depending on when you look.
        s.fetch(
                PUSH_SPEED,
                "and how fast that push is moving it",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::horizontalSpeed));

        s.client(EsMpStage.DRIVER, "the predicting client is running the same push", b -> {
            b.check("the server says the push is still going", ctx -> ctx.<Integer>get(PUSH_ACTIVE) > 0);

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
                ctx.log("push speed: server " + server + ", here " + here + " (layered="
                        + (mover == null ? -1 : mover.state().layered.size()) + ")");
                return Math.abs(here - server) < 0.5;
            });
        });

        // And then position, which is only comparable once nothing is moving. Cancelling on the
        // server rather than waiting out the five seconds: what is being checked is that the two
        // ends agree, not how long a push lasts.
        s.server("stop the push", sc -> EsMpStage.driverMover(sc)
                .cancelLayeredMoves(com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.TYPE));
        s.serverWaitUntil("and the server's copy comes to rest", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() < 0.5f;
        });
        s.serverSettle(6);
        s.fetch(PUSH_Z, "where the push left it, once everything is still", Double.class, sc -> sc.player(
                        EsMpStage.DRIVER)
                .getZ());

        s.client(EsMpStage.DRIVER, "and the two ends agree about where the push left it", b -> b.timeoutMs(10_000)
                .waitUntil("this client stops too", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.horizontalSpeed() < 0.5f;
                })
                .check("at the same place", ctx -> {
                    double server = ctx.get(PUSH_Z);
                    var player = ctx.mc().player;
                    double here = player == null ? Double.NaN : player.getZ();
                    ctx.log("after the push: server " + server + ", here " + here + ", " + (here - server) + " apart");
                    return Math.abs(here - server) < 1.0;
                }));

        // ---- a blow one player strikes another: vanilla's own, which puts the struck player's velocity back ----

        // ⚠️ Player.attack sends the struck player its knockback and restores the server's copy
        // (Player.java:1341-1345) — vanilla leaves that knockback to the struck player's client. This client takes no
        // shove it did not work out from its own world, so with the server's copy restored the blow moved nobody
        // (doc 54 §9 review); PlayerMixin keeps it on the server, and the schedule carries it here
        // back where the stage stood it, the watcher six blocks behind, so the blow knocks it forward
        s.server("put the driver back in front of the watcher", EsMpStage::resetDriver);
        s.serverSettle(20);
        s.client(
                EsMpStage.DRIVER,
                "count the corrections before the blow",
                b -> b.step(
                        "count",
                        ctx -> ctx.put(
                                CORRECTED_BEFORE, EsMpClient.ownMover(ctx).correctionsApplied())));
        s.server("the watcher, behind, strikes the driver", sc -> {
            sc.put(BLOW_FROM, sc.player(EsMpStage.DRIVER).getZ());
            sc.player(EsMpStage.WATCHER).attack(sc.player(EsMpStage.DRIVER));
        });
        s.serverWaitUntil("the server's copy of the driver was knocked forward, away from the watcher", sc -> {
            Double from = sc.get(BLOW_FROM);
            return from != null && sc.player(EsMpStage.DRIVER).getZ() - from > 0.3;
        });
        s.serverWaitUntil("and comes to rest", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() < 0.5f;
        });
        s.serverSettle(4);
        s.fetch(BLOW_TO, "where the blow left it", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getZ());
        s.client(EsMpStage.DRIVER, "the blow reached this client too, without a correction", b -> b.timeoutMs(10_000)
                .waitUntil("at rest where the server says", ctx -> {
                    double server = ctx.get(BLOW_TO);
                    var player = ctx.mc().player;
                    double here = player == null ? Double.NaN : player.getZ();
                    ctx.log("after the blow: server " + server + ", here " + here);
                    return Math.abs(here - server) < 0.25;
                })
                .check("and nothing corrected it there", ctx -> {
                    int before = ctx.get(CORRECTED_BEFORE);
                    int now = EsMpClient.ownMover(ctx).correctionsApplied();
                    ctx.log("corrections: " + before + " before the blow, " + now + " now");
                    return now == before;
                }));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }
}
