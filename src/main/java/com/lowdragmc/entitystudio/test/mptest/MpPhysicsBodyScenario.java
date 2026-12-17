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
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * A player whose mover has the physics backend on, walking into a synced crate (doc 61 §3.9): on the server the player
 * is a body of the physics and pushes the crate along; its client predicts its own body and the crate round it, the
 * physics run again where the server's word is more than 10 cm off what it ran, which a push on a LAN seldom is.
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
     * At most so many runs again over the push and the second after it: no storm. Not none, measured 4 to 7 (doc 61
     * §3.9.1): the capsule rides up on the crate's top edge and the crate tips, at frames a little apart on the two ends
     * (contacts are not restored by a run again, Unreal's neither), so the crate's turn is off by more than Unreal's 4°.
     * No correction at all: a physics character's state goes to its client every frame instead (§3.9.4).
     */
    private static final int MAX_RUNS = 12, MAX_CORRECTIONS = 0;

    private static final String GAPS = "es.mp.physics_body.gaps", DRAWN = "es.mp.physics_body.drawn";
    private static final String READ = "es.mp.physics_body.read";
    private static final String STOP_WATCHING = "es.mp.physics_body.stop_watching";
    /** How far across the driver's client may have its player from its body after the steps, blocks. */
    private static final double MAX_GAP = 1.0E-3;
    /** How far east something else puts the standing driver in its tick, blocks. */
    private static final double SHIFT = 0.5;

    private static final String CRATE = "es_physics_crate";
    private static final String CRATE_Z = "es.mp.physics_body.crate_z", DRIVER_Z = "es.mp.physics_body.driver_z";
    /** How far south of the driver the crate starts, blocks, and its half size. */
    private static final double AHEAD = 1.6;

    private static final float HALF = 0.4f;

    private Body crate;
    /** Where the server had the driver when counting began, and the moves its bookkeeping was given since ([x, z]). */
    private final double[] walked = new double[4];

    @Nullable
    private Consumer<ServerTickEvent.Post> counting;

    @Nullable
    private Consumer<EntityTickEvent.Pre> shifting;

    private boolean shifted;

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
        s.server(
                "note where the server has the driver, and add up the moves its bookkeeping is given",
                sc -> count(sc.player(EsMpStage.DRIVER)));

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
                    List<Double> gaps = new ArrayList<>();
                    ctx.put(GAPS, gaps);
                    List<double[]> drawn = new ArrayList<>();
                    ctx.put(DRAWN, drawn);
                    List<double[]> read = new ArrayList<>();
                    ctx.put(READ, read);
                    Runnable stopGaps = EsMpClient.afterThePhysicsEveryTick(ctx, EsMpClient::ownBodyGap, gaps);
                    Runnable stopDrawn = EsMpClient.beforeEveryTick(ctx, EsMpClient::ownDrawnBetween, drawn);
                    Runnable stopRead = EsMpClient.ownReadEveryTick(ctx, read);
                    ctx.put(STOP_WATCHING, (Runnable) () -> {
                        stopGaps.run();
                        stopDrawn.run();
                        stopRead.run();
                    });
                })
                // a settle is the wait after the step it comes before
                .settleMs(1500)
                .step("walk", EsMpClient::holdForward)
                .settleMs(1000)
                .step("stop", EsMpClient::release)
                .settleMs(1000)
                .step("stop watching", MpPhysicsBodyScenario::stopWatching)
                .check("seldom run again or corrected", ctx -> {
                    int corrected = EsMpClient.ownMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    int runs = EsMpClient.physicsRunsAgain(ctx) - ctx.<Integer>get(RUNS);
                    ctx.log("walking into the crate: " + corrected + " correction(s), the physics run again " + runs
                            + " time(s)");
                    return corrected <= MAX_CORRECTIONS && runs <= MAX_RUNS;
                })
                .check("where its body is once the physics has stepped", ctx -> {
                    List<Double> gaps = ctx.get(GAPS);
                    int ticks = 0;
                    double most = 0;
                    for (double gap : gaps) {
                        if (!Double.isNaN(gap)) {
                            ticks++;
                            most = Math.max(most, gap);
                        }
                    }
                    ctx.log("over " + ticks + " tick(s) the player stood at most " + most + " off its body");
                    return ticks > 40 && most < MAX_GAP;
                })
                .check("drawn on from where the last tick left it", ctx -> {
                    double[] jumps = EsMpClient.drawnJumps(ctx.get(DRAWN));
                    ctx.log("over " + (int) jumps[1] + " tick(s), " + (int) jumps[2]
                            + " across a run again, the player's drawing jumped at most " + jumps[0]);
                    return jumps[1] > 40 && jumps[0] < 1.0E-9;
                })
                .check("its ticks read the steps' move as their own, run again in them or not", ctx -> {
                    int ticks = 0, ranAgain = 0;
                    double most = 0, off = 0;
                    for (double[] tick : ctx.<List<double[]>>get(READ)) {
                        // run again the tick before: the move read sets out from where that run left the body
                        if (tick[5] != 0) {
                            continue;
                        }
                        ticks++;
                        ranAgain += tick[4] != 0 ? 1 : 0;
                        most = Math.max(most, Math.hypot(tick[0], tick[1]));
                        off = Math.max(off, Math.hypot(tick[0] - tick[2], tick[1] - tick[3]));
                    }
                    ctx.log("over " + ticks + " tick(s), " + ranAgain + " run again, the player read a move of at most "
                            + most + " a tick, at most " + off + " off what the steps before had moved its body");
                    // of the 50 or so watched, the one after each of up to MAX_RUNS runs again is left out
                    return ticks > 30 && most > 0.1 && off < 1.0E-9;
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
        // its walk counted, its fall, the chunks loaded round it: not the walk statistic, counted only on the ground
        s.server("the server's bookkeeping was given the driver's walk as it went", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            double went = Math.hypot(driver.getX() - walked[0], driver.getZ() - walked[1]) * 100;
            double off = countedOff(driver, 0);
            sc.log("the driver went " + went + " cm across; its bookkeeping's moves added up to " + off
                    + " cm off that");
            sc.check("went", went > 100);
            sc.check("each move given once", off < 0.01);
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

        // another mod's setPos in its tick is no move of its own
        s.server("as its tick starts, something else puts the standing driver half a block east", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            count(driver);
            shifted = false;
            shifting = event -> {
                if (event.getEntity() == driver && !shifted) {
                    shifted = true;
                    driver.setPos(driver.getX() + SHIFT, driver.getY(), driver.getZ());
                }
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityTickEvent.Pre.class, shifting);
        });
        s.serverSettle(20);
        s.server("the server's bookkeeping was not given that", sc -> {
            stopShifting();
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            double went = driver.getX() - walked[0];
            double off = countedOff(driver, SHIFT);
            sc.log("put " + SHIFT * 100 + " cm east, the driver went " + went * 100
                    + " cm east; its bookkeeping's moves" + " added up to " + off + " cm off that less the put");
            sc.check("put", shifted && Math.abs(went - SHIFT) < 0.05);
            sc.check("not given as a move", off < 0.01);
        });

        s.teardownAllClients("give the keyboard back, stop watching", b -> b.step("release", EsMpClient::release)
                .step("stop watching", MpPhysicsBodyScenario::stopWatching));
        s.teardownServer("take the crate away, unmount", sc -> {
            stopCounting();
            stopShifting();
            if (crate != null && crate.isValid()) {
                crate.destroy();
            }
            crate = null;
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    /** Adds up the moves the server's bookkeeping gives {@code driver} from now on, each tick it is given one. */
    private void count(ServerPlayer driver) {
        stopCounting();
        walked[0] = driver.getX();
        walked[1] = driver.getZ();
        walked[2] = 0;
        walked[3] = 0;
        // a tick its mover did not run leaves the last one's, which is not given again
        Vec3[] last = {driver.getKnownMovement()};
        counting = event -> {
            Vec3 move = driver.getKnownMovement();
            if (move != last[0]) {
                last[0] = move;
                walked[2] += move.x;
                walked[3] += move.z;
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, counting);
    }

    /** How far the moves counted since {@link #count} add up to off how far the driver went, less {@code putX}, cm. */
    private double countedOff(ServerPlayer driver, double putX) {
        stopCounting();
        double wentX = driver.getX() - walked[0] - putX;
        double wentZ = driver.getZ() - walked[1];
        return Math.hypot(walked[2] - wentX, walked[3] - wentZ) * 100;
    }

    private void stopCounting() {
        if (counting != null) {
            NeoForge.EVENT_BUS.unregister(counting);
            counting = null;
        }
    }

    private void stopShifting() {
        if (shifting != null) {
            NeoForge.EVENT_BUS.unregister(shifting);
            shifting = null;
        }
    }

    private static void stopWatching(TestContext ctx) {
        Runnable stop = ctx.get(STOP_WATCHING);
        ctx.state().remove(STOP_WATCHING);
        if (stop != null) {
            stop.run();
        }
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
