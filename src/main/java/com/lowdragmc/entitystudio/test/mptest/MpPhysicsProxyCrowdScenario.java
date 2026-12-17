package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovePayloads;
import com.lowdragmc.entitystudio.runtime.movement.MoveStateCodec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * A crowd of movers on the physics backend standing round a player's, more of them than one relay message holds (doc 61
 * §3.16): the client runs every one here, each standing in for its synced body, kept while they stand by states relayed
 * as unchanged. Then each way of being let go: five gone, five taken off the physics backend (no longer relayed, let go
 * once silent), five riding five others (the riders let go, those ridden still run here), and the rest with the driver's
 * own prediction once its physics mover is taken off; and no body of a let-go one left behind.
 */
@LDLRegister(
        name = "es_mp_physics_proxy_crowd",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPhysicsProxyCrowdScenario implements MPScenario {

    private static final String IDS = "es.mp.physics_proxy_crowd.ids", RUNS = "es.mp.physics_proxy_crowd.runs";
    private static final String UNCHANGED = "es.mp.physics_proxy_crowd.unchanged";
    private static final String TICKS = "es.mp.physics_proxy_crowd.ticks", STOP = "es.mp.physics_proxy_crowd.stop";
    private static final String OWN = "es.mp.physics_proxy_crowd.own";

    /**
     * A block apart all round the driver, this many out each way, the driver's own block and those next to it left
     * clear: all within what a client takes in to run.
     */
    private static final int REACH = 4;
    /** How many are let go each way. */
    private static final int EACH = 5;

    private final List<StudioEntity> crowd = new ArrayList<>();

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
        s.server("stand the watcher far off", sc -> EsMpStage.stand(sc, 40, 0, 0f));
        s.server(
                "the driver wears the mover with the physics backend",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.PHYSICS_BODY, "replace"));
        s.server("a crowd on the physics backend round the driver", this::crowd);
        s.serverWaitUntil("each with its body in the physics", sc -> crowd.stream()
                .allMatch(e -> e.movement() != null && e.movement().movesInThePhysics()));
        s.server("more of them than one message holds", sc -> {
            int state = MoveStateCodec.write(crowd.getFirst().movement()).length;
            ESStateBytes input = new ESStateBytes(64);
            new MoveInput().write(input);
            int least = crowd.size() * (state + input.size());
            sc.log(crowd.size() + " records of at least " + (state + input.size()) + " bytes, " + least + " against "
                    + MovePayloads.MAX_MESSAGE + " a message");
            sc.check("more than one message's worth", least > MovePayloads.MAX_MESSAGE);
        });
        s.fetch(IDS, "the crowd, in the order made", String.class, sc -> {
            StringBuilder ids = new StringBuilder();
            for (StudioEntity e : crowd) {
                ids.append(e.getId()).append(',');
            }
            return ids.toString();
        });

        s.client(EsMpStage.DRIVER, "the driver runs every one of them here", b -> b.step(
                        "hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its own body predicted in the physics", MpPhysicsProxyCrowdScenario::predictsItsOwn)
                .waitUntil("each run here", ctx -> runHere(ctx, ids(ctx)) == ids(ctx).size())
                .check("each standing in for its synced body, its own body besides", ctx -> {
                    int[] bodies = bodiesHere(ctx);
                    int run = runHere(ctx, ids(ctx));
                    ctx.put(OWN, bodies[0] - run);
                    ctx.log(run + " run here, " + bodies[0] + " stand-in(s), " + bodies[1] + " mover bodies");
                    return bodies[0] - run >= 0 && bodies[0] - run <= 1 && bodies[1] == run + 1;
                })
                .settleMs(2000)
                .step("watch them stand", ctx -> {
                    ctx.put(RUNS, EsMpClient.physicsRunsAgain(ctx));
                    ctx.put(UNCHANGED, EsMpClient.ownMover(ctx).relayedStatesTakenUnchanged());
                    List<Long> ticks = new ArrayList<>();
                    ctx.put(TICKS, ticks);
                    ctx.put(STOP, EsMpClient.everyTick(ctx, at -> System.nanoTime(), ticks));
                })
                .step("stop watching", MpPhysicsProxyCrowdScenario::stopWatching)
                .check("all still run here, kept by states relayed as unchanged", ctx -> {
                    int run = runHere(ctx, ids(ctx));
                    int unchanged =
                            EsMpClient.ownMover(ctx).relayedStatesTakenUnchanged() - ctx.<Integer>get(UNCHANGED);
                    int runs = EsMpClient.physicsRunsAgain(ctx) - ctx.<Integer>get(RUNS);
                    List<Long> ticks = ctx.get(TICKS);
                    double most = 0;
                    for (int i = 1; i < ticks.size(); i++) {
                        most = Math.max(most, (ticks.get(i) - ticks.get(i - 1)) / 1.0E6);
                    }
                    ctx.log(run + " run here; " + unchanged + " state(s) taken as unchanged; the physics run again "
                            + runs + " time(s); " + ticks.size() + " tick(s) in two seconds, the longest " + most
                            + " ms");
                    return run == ids(ctx).size() && unchanged > ids(ctx).size() * 20 && runs <= 2;
                }));

        s.server("five gone, five off the physics backend, five riding five others", sc -> {
            for (int i = 0; i < EACH; i++) {
                crowd.get(i).discard();
                crowd.get(EACH + i).movement().setRigidBodies(RigidBodyInteraction.WALLS);
                sc.check("riding", crowd.get(2 * EACH + i).startRiding(crowd.get(3 * EACH + i), true));
            }
        });
        s.client(EsMpStage.DRIVER, "each let go, the rest still run here", b -> b.timeoutMs(10_000)
                .waitUntil("let go", ctx -> {
                    List<Integer> ids = ids(ctx);
                    for (int i = 0; i < ids.size(); i++) {
                        boolean gone = EsMpClient.entityHere(ctx, ids.get(i)) == null;
                        boolean run = runHere(ctx, ids.subList(i, i + 1)) == 1;
                        boolean expected = i < EACH ? gone : i < 3 * EACH ? !gone && !run : run;
                        if (!expected) {
                            return false;
                        }
                    }
                    return true;
                })
                .check("no body of a let-go one left behind", ctx -> {
                    int[] bodies = bodiesHere(ctx);
                    int run = runHere(ctx, ids(ctx));
                    ctx.log(run + " run here, " + bodies[0] + " stand-in(s), " + bodies[1] + " mover bodies");
                    return run == ids(ctx).size() - 3 * EACH
                            && bodies[0] - run == ctx.<Integer>get(OWN)
                            && bodies[1] == run + 1;
                }));

        s.server("the driver's physics mover taken off", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
        s.client(EsMpStage.DRIVER, "with its own prediction, all it ran here let go", b -> b.timeoutMs(10_000)
                .waitUntil("none run here", ctx -> runHere(ctx, ids(ctx)) == 0)
                .check("no stand-in nor mover body left", ctx -> {
                    int[] bodies = bodiesHere(ctx);
                    ctx.log(bodies[0] + " stand-in(s), " + bodies[1] + " mover bodies");
                    return bodies[0] == 0 && bodies[1] == 0;
                }));

        s.teardownAllClients("give the keyboard back, stop watching", b -> b.step("release", EsMpClient::release)
                .step("stop watching", MpPhysicsProxyCrowdScenario::stopWatching));
        s.teardownServer("the crowd gone, the driver unmounted", sc -> {
            for (StudioEntity e : crowd) {
                e.stopRiding();
                e.discard();
            }
            crowd.clear();
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    private void crowd(ServerContext sc) {
        ServerLevel level = sc.server().overworld();
        crowd.clear();
        for (int dz = -REACH; dz <= REACH; dz++) {
            for (int dx = -REACH; dx <= REACH; dx++) {
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    continue;
                }
                StudioEntity made = ESEntities.STUDIO_ENTITY.get().create(level);
                sc.check("a studio entity", made != null);
                made.moveTo(EsMpStage.X + dx, EsMpStage.Y, EsMpStage.Z + dz, 0f, 0f);
                level.addFreshEntity(made);
                made.setPrefabRef(EsMpFixtures.PHYSICS_BODY);
                crowd.add(made);
            }
        }
    }

    private static List<Integer> ids(TestContext ctx) {
        List<Integer> ids = new ArrayList<>();
        for (String id : ctx.<String>get(IDS).split(",")) {
            if (!id.isEmpty()) {
                ids.add(Integer.parseInt(id));
            }
        }
        return ids;
    }

    /** How many of {@code ids} this client runs here. */
    private static int runHere(TestContext ctx, List<Integer> ids) {
        int run = 0;
        for (int id : ids) {
            Entity entity = EsMpClient.entityHere(ctx, id);
            MovementComponent mover = entity == null ? null : ESEntityRuntime.drivingMover(entity);
            if (mover != null && mover.runsHere() && mover.movesInThePhysics()) {
                run++;
            }
        }
        return run;
    }

    /** The bodies standing in for synced ones here, and the movers' own bodies here (not the copies of the server's). */
    private static int[] bodiesHere(TestContext ctx) {
        LevelPhysics physics = EsMpClient.physicsHere(ctx);
        int standIns = 0, movers = 0;
        if (physics != null) {
            for (Body body : physics.world().bodies()) {
                if (SyncedBodies.isStandIn(body)) {
                    standIns++;
                }
                if (PhysicsMovementTarget.BODY_NAME.equals(body.name()) && !SyncedBodies.isReplica(body)) {
                    movers++;
                }
            }
        }
        return new int[] {standIns, movers};
    }

    private static boolean predictsItsOwn(TestContext ctx) {
        MovementComponent mover = EsMpClient.ownMover(ctx);
        return mover != null && mover.role() == MovementRole.AUTONOMOUS && mover.movesInThePhysics();
    }

    private static void stopWatching(TestContext ctx) {
        Runnable stop = ctx.get(STOP);
        ctx.state().remove(STOP);
        if (stop != null) {
            stop.run();
        }
    }
}
