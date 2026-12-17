package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A crate that is a rigid body, seen by two clients (doc 56 §21.7 #6, #9, #14): the server's body falls and is shoved;
 * on each client the crate's entity and its root object are where the server's are, following the copy MineBox3D keeps
 * there: no body of the client's own, and vanilla's position packets not what it is drawn at.
 */
@LDLRegister(
        name = "es_mp_rigid_crate",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpRigidCrateScenario implements MPScenario {

    private static final String ID = "es.mp.rigid_crate.id";
    private static final String AT = "es.mp.rigid_crate.at";
    private static final String COPY = "es.mp.rigid_crate.copy";
    private static final String TURN = "es.mp.rigid_crate.turn";
    private static final String SEEN = "es.mp.rigid_crate.seen", DRAWN = "es.mp.rigid_crate.drawn";
    private static final String STOP_WATCHING = "es.mp.rigid_crate.stop_watching";

    @Nullable
    private StudioEntity crate;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "physics")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the players, the watcher to the east", sc -> EsMpStage.stand(sc, 7, 0, 0f));
        s.server("a crate three blocks up, south of the driver", sc -> {
            ServerLevel level = sc.server().overworld();
            StudioEntity made = ESEntities.STUDIO_ENTITY.get().create(level);
            sc.check("a studio entity", made != null);
            made.moveTo(EsMpStage.X, EsMpStage.Y + 3, EsMpStage.Z + 3, 0f, 0f);
            level.addFreshEntity(made);
            made.setPrefabRef(EsMpFixtures.RIGID_CRATE);
            crate = made;
        });
        s.serverSettle(60);
        s.server("it landed, its entity where its body is", sc -> {
            RigidBodyComponent body = rigidBody(crate);
            sc.check(
                    "a simulating body on the server",
                    body != null && body.currentBody() != null && body.isSimulatingPhysics());
            Vector3d at = body.currentBody().position(new Vector3d());
            sc.log("the crate lies at " + at);
            sc.check("on the ground", Math.abs(at.y - EsMpStage.Y) < 0.05);
            sc.check("the entity where the body is", crate.position().distanceToSqr(at.x, at.y, at.z) < 1e-6);
        });
        sameOnEachClient(s, "landed");
        // the copy made once: made again every tick (a body remade on the server whenever it was asked), it was a new
        // copy on every client every tick, and what a push predicted against was gone the next. The settle is the idle
        // after the step it precedes, so it hangs off the note.
        s.allClients("the copy of it stays the same body", b -> b.settleMs(1000)
                .step(
                        "note it",
                        ctx -> ctx.put(
                                COPY,
                                rigidBody(ctx.mc().level.getEntity(ctx.<Integer>get(ID + ".landed")))
                                        .currentBody()))
                .check(
                        "the same body a second later",
                        ctx -> ctx.get(COPY)
                                == rigidBody(ctx.mc().level.getEntity(ctx.<Integer>get(ID + ".landed")))
                                        .currentBody()));

        s.allClients(
                "watch the crate's entity against the copy, each tick once the physics has stepped",
                b -> b.step("watch", ctx -> {
                    List<double[]> seen = new ArrayList<>();
                    ctx.put(SEEN, seen);
                    List<double[]> drawn = new ArrayList<>();
                    ctx.put(DRAWN, drawn);
                    Runnable stopSeen = EsMpClient.afterThePhysicsEveryTick(ctx, MpRigidCrateScenario::gap, seen);
                    Runnable stopDrawn =
                            EsMpClient.beforeEveryTick(ctx, at -> EsMpClient.drawnBetween(at, landed(at)), drawn);
                    ctx.put(STOP_WATCHING, (Runnable) () -> {
                        stopSeen.run();
                        stopDrawn.run();
                    });
                }));
        s.server("shove it east, spinning", sc -> {
            rigidBody(crate).addImpulse(new Vector3f(6, 0, 0), true);
            rigidBody(crate).getPhysicsBody().setPhysicsAngularVelocityInRadians(new Vector3f(0, 5, 0), false);
        });
        s.serverSettle(40);
        s.server("it slid east, turned, and stopped", sc -> {
            sc.log("the crate is at " + crate.position());
            sc.check("moved east", crate.getX() > EsMpStage.X + 0.5);
        });
        sameOnEachClient(s, "shoved");
        // not a tick of the slide behind it: its colliders are drawn there, and what stands on it placed from there
        s.allClients("the crate's entity where the copy is all along the slide, on each client", b -> b.step(
                        "stop watching", MpRigidCrateScenario::stopWatching)
                .check("where the copy is", ctx -> {
                    List<double[]> seen = ctx.get(SEEN);
                    int ticks = 0;
                    double most = 0, slid = 0;
                    double[] last = null;
                    for (double[] tick : seen) {
                        if (tick == null) {
                            continue;
                        }
                        ticks++;
                        most = Math.max(most, tick[0]);
                        slid = Math.max(slid, last == null ? 0 : Math.abs(tick[1] - last[1]));
                        last = tick;
                    }
                    ctx.log("over " + ticks + " tick(s) the entity stood at most " + most + " off the copy, which slid"
                            + " at most " + slid + " a tick");
                    return ticks > 20 && slid > 0.05 && most < 1.0E-3;
                })
                .check("drawn on from where the last tick left it", ctx -> {
                    double[] jumps = EsMpClient.drawnJumps(ctx.get(DRAWN));
                    ctx.log("over " + (int) jumps[1] + " tick(s), " + (int) jumps[2]
                            + " across a run again, the crate's drawing jumped at most " + jumps[0]);
                    return jumps[1] > 20 && jumps[0] < 1.0E-9;
                }));
        // the turn: vanilla's packets carry none of it, so only following MineBox3D's copy draws it
        s.fetch(TURN, "how the server's body is turned", String.class, sc -> {
            Quaternionf turn = rigidBody(crate).currentBody().rotation(new Quaternionf());
            return turn.x + "," + turn.y + "," + turn.z + "," + turn.w;
        });
        s.allClients("its root object turned as the server's body is, on each client", b -> b.timeoutMs(10_000)
                .waitUntil("turned the same", ctx -> {
                    RigidBodyComponent body = rigidBody(ctx.mc().level.getEntity(ctx.<Integer>get(ID + ".shoved")));
                    if (body == null) {
                        return false;
                    }
                    String[] q = ctx.<String>get(TURN).split(",");
                    Quaternionf server = new Quaternionf(
                            Float.parseFloat(q[0]),
                            Float.parseFloat(q[1]),
                            Float.parseFloat(q[2]),
                            Float.parseFloat(q[3]));
                    Quaternionf here = body.owner().transform().levelMatrix().getNormalizedRotation(new Quaternionf());
                    float dot = Math.abs(here.dot(server));
                    ctx.log("turned " + here + " here, " + server + " on the server: " + dot);
                    return dot > 0.9999f && Math.abs(server.y) > 0.05f;
                }));

        s.teardownAllClients("stop watching", b -> b.step("stop watching", MpRigidCrateScenario::stopWatching));
        s.teardownServer("take the crate away", sc -> {
            if (crate != null) {
                crate.discard();
                crate = null;
            }
            EsMpStage.creative(sc);
        });
    }

    /** Each client's crate where the server's is, drawn from MineBox3D's copy of the server's body. */
    private void sameOnEachClient(MPScenarioBuilder s, String when) {
        s.fetch(ID + "." + when, "the crate's entity id", Integer.class, sc -> crate.getId());
        s.fetch(
                AT + "." + when,
                "where the server has it",
                String.class,
                sc -> crate.getX() + "," + crate.getY() + "," + crate.getZ());
        s.allClients("the crate " + when + " where the server's is, on each client", b -> b.timeoutMs(10_000)
                .waitUntil("its entity and its root object at the server's, following MineBox3D's copy", ctx -> {
                    Entity entity =
                            ctx.mc().level == null ? null : ctx.mc().level.getEntity(ctx.<Integer>get(ID + "." + when));
                    RigidBodyComponent body = rigidBody(entity);
                    Body copy = body == null ? null : body.currentBody();
                    if (copy == null || !SyncedBodies.isReplica(copy)) {
                        return false;
                    }
                    String[] parts = ctx.<String>get(AT + "." + when).split(",");
                    double off = entity.position()
                            .distanceTo(new Vec3(
                                    Double.parseDouble(parts[0]),
                                    Double.parseDouble(parts[1]),
                                    Double.parseDouble(parts[2])));
                    float objectOff = body.owner()
                            .transform()
                            .levelPosition()
                            .distance((float) entity.getX(), (float) entity.getY(), (float) entity.getZ());
                    ctx.log("the crate is " + off + " off the server's, its root object " + objectOff
                            + " off its entity");
                    return off < 0.02 && objectOff < 0.02;
                }));
    }

    @Nullable
    private static Entity landed(TestContext ctx) {
        return ctx.mc().level == null ? null : ctx.mc().level.getEntity(ctx.<Integer>get(ID + ".landed"));
    }

    /** How far the landed crate's entity is from the copy, and where along east the copy is; null with no copy. */
    @Nullable
    private static double[] gap(TestContext ctx) {
        Entity entity = landed(ctx);
        RigidBodyComponent body = rigidBody(entity);
        Body copy = body == null ? null : body.currentBody();
        if (copy == null || !SyncedBodies.isReplica(copy)) {
            return null;
        }
        Vector3d at = copy.position(new Vector3d());
        return new double[] {entity.position().distanceTo(new Vec3(at.x, at.y, at.z)), at.x};
    }

    private static void stopWatching(TestContext ctx) {
        Runnable stop = ctx.get(STOP_WATCHING);
        ctx.state().remove(STOP_WATCHING);
        if (stop != null) {
            stop.run();
        }
    }

    @Nullable
    private static RigidBodyComponent rigidBody(@Nullable Entity entity) {
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            RigidBodyComponent found = tree.root().getComponent(RigidBodyComponent.class);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
