package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.test.gametest.SaddleComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * A player steering a body other than their own (doc 80 §4.1): getting in, the driver's client predicts the car rather
 * than its own body, the server runs the car on its requests and the watcher sees it go; out again, the driver's own
 * body is theirs once more and the car the server's. Then one drives and the other rides, and when the driver gets out
 * the car ({@link SaddleComponent}: the first rider steers) hands it to the other, whose client takes it over.
 *
 * <p>Every getting in is the server's {@code startRiding}, and every getting out a held shift through the client, as a
 * player does it.
 */
@LDLRegister(
        name = "es_mp_riding",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpRidingScenario implements MPScenario {

    private static final String CAR_ID = "es.mp.riding.car";
    private static final String CORRECTIONS = "es.mp.riding.corrections";
    private static final String START = "es.mp.riding.start";
    private static final String SERVER_CAR = "es.mp.riding.server_car";
    private static final String DRIVER_ON_CAR = "es.mp.riding.driver_on_car";

    @Nullable
    private volatile StudioEntity car;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "prediction", "riding")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the driver, the watcher two blocks east", sc -> EsMpStage.stand(sc, 2, 0, 0f));
        s.server(
                "the driver's own body is ours",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "replace"));
        s.server("a car between them, facing south", sc -> {
            ServerLevel level = sc.server().overworld();
            StudioEntity made = ESEntities.STUDIO_ENTITY.get().create(level);
            sc.check("a studio entity", made != null);
            made.moveTo(EsMpStage.X + 1, EsMpStage.Y, EsMpStage.Z + 2, 0f, 0f);
            level.addFreshEntity(made);
            made.setPrefabRef(EsMpFixtures.RIDING_CAR);
            car = made;
        });
        s.serverWaitUntil("the server's car has its mover and its riding answers", sc -> {
            StudioEntity c = car;
            return c != null && c.movement() != null && Rideable.of(c) != null;
        });
        s.fetch(CAR_ID, "which car", Integer.class, sc -> car.getId());

        // ---- the driver alone

        s.client(EsMpStage.DRIVER, "the driver's own body is predicted, and the car is here", b -> b.timeoutMs(20_000)
                .waitUntil("both", ctx -> {
                    MovementComponent own = EsMpClient.ownMover(ctx);
                    Entity c = carHere(ctx);
                    return own != null && own.role() == MovementRole.AUTONOMOUS && c != null && Rideable.of(c) != null;
                }));
        // Getting on is the server's startRiding, where every way in ends: a right click on a boat, /ride, a key a mod
        // binds. What the car does about it is EntityStudio's; how a player asks to get in is the mod's.
        s.server(
                "the driver gets in",
                sc -> sc.check("on", sc.player(EsMpStage.DRIVER).startRiding(car)));
        s.client(EsMpStage.DRIVER, "and predicts the car", b -> b.timeoutMs(10_000)
                .waitUntil("riding it, predicting the car", ctx -> isPredictingTheCar(ctx))
                .check(
                        "and its own body is not what it steers",
                        ctx -> EsMpClient.ownMover(ctx) != DrivenEntities.steeredMover(EsMpClient.self(ctx)))
                .step(
                        "note the car's corrections",
                        ctx -> ctx.put(CORRECTIONS, carMover(ctx).correctionsApplied())));
        s.serverWaitUntil(
                "the server has the driver steering",
                sc -> car.getControllingPassenger() == sc.player(EsMpStage.DRIVER));
        s.fetch(START, "where the car starts", String.class, sc -> at(car));

        // A settle is the wait after the step it is set for, so each hold is "settleMs(how long), then hold W".
        s.client(EsMpStage.DRIVER, "drive forward a second and a half", b -> b.settleMs(1500)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(800)
                .step("let go", EsMpClient::release)
                .check("the car went", ctx -> {
                    double went = distance(ctx.get(START), at(carHere(ctx)));
                    ctx.log("the driver's car went " + went + " blocks");
                    return went > 2.0;
                })
                .check("and the server never corrected it", ctx -> {
                    int cost = carMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("driving cost " + cost + " correction(s)");
                    return cost == 0;
                }));
        s.server("the server's car went too", sc -> {
            double went = distance(at(car), (EsMpStage.X + 1) + "," + car.getY() + "," + (EsMpStage.Z + 2));
            sc.log("the server's car went " + went + " blocks");
            sc.check("more than two blocks", went > 2.0);
        });
        s.fetch(SERVER_CAR, "where the server has the car", String.class, sc -> at(car));
        s.fetch(
                DRIVER_ON_CAR,
                "where the driver sits on it",
                String.class,
                sc -> offset(car, sc.player(EsMpStage.DRIVER)));
        s.client(EsMpStage.WATCHER, "the watcher sees the car where the server has it", b -> b.timeoutMs(10_000)
                .waitUntil("caught up", ctx -> {
                    Entity c = carHere(ctx);
                    return c != null && distance(ctx.get(SERVER_CAR), at(c)) < 0.05;
                })
                .check("with the driver on it", ctx -> {
                    Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    String here = offset(carHere(ctx), driver);
                    ctx.log("the driver sits at " + here + " on the car here, " + ctx.get(DRIVER_ON_CAR)
                            + " on the server's");
                    return driver != null && driver.isPassenger() && distance(here, ctx.get(DRIVER_ON_CAR)) < 0.15;
                })
                .check("the car not predicted here", ctx -> carMover(ctx).role() != MovementRole.AUTONOMOUS));

        s.client(EsMpStage.DRIVER, "the driver gets out", b -> b.timeoutMs(10_000)
                .step("hold shift", EsMpClient::holdSneak)
                .waitUntil("out", MpRidingScenario::isOut)
                .step("let go", EsMpClient::release)
                .waitUntil("its own body predicted again, the car not", ctx -> {
                    MovementComponent own = EsMpClient.ownMover(ctx);
                    MovementComponent carMover = carMover(ctx);
                    return own != null
                            && own.role() == MovementRole.AUTONOMOUS
                            && DrivenEntities.steeredMover(EsMpClient.self(ctx)) == own
                            && carMover != null
                            && carMover.role() != MovementRole.AUTONOMOUS;
                })
                .step(
                        "note its own corrections",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));
        s.serverWaitUntil(
                "the server's car let go of the driver's requests",
                sc -> car.getControllingPassenger() == null && car.movement().peekPrediction() == null);
        s.client(EsMpStage.DRIVER, "and walks off", b -> b.step(
                        "note where it is", ctx -> ctx.put(START, at(EsMpClient.self(ctx))))
                .settleMs(800)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(500)
                .step("let go", EsMpClient::release)
                .check("it walked", ctx -> distance(ctx.get(START), at(EsMpClient.self(ctx))) > 1.5)
                .check("never corrected", ctx -> {
                    int cost = EsMpClient.ownMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("walking off cost " + cost + " correction(s)");
                    return cost == 0;
                }));

        // ---- one drives, one rides, then the other drives

        s.server("both back beside the car", sc -> {
            ServerLevel level = sc.server().overworld();
            EsMpStage.place(sc.player(EsMpStage.DRIVER), level, car.getX() - 1, car.getZ() - 1.5, 0f);
            EsMpStage.place(sc.player(EsMpStage.WATCHER), level, car.getX() + 1, car.getZ() - 1.5, 0f);
        });
        s.serverSettle(20);
        s.server("the driver gets in again, then the watcher", sc -> {
            sc.check("the driver on", sc.player(EsMpStage.DRIVER).startRiding(car));
            sc.check("the watcher on", sc.player(EsMpStage.WATCHER).startRiding(car));
        });
        s.client(EsMpStage.DRIVER, "the driver predicts the car again", b -> b.timeoutMs(10_000)
                .waitUntil("predicting the car again", MpRidingScenario::isPredictingTheCar)
                .step(
                        "note the car's corrections",
                        ctx -> ctx.put(CORRECTIONS, carMover(ctx).correctionsApplied())));
        s.client(EsMpStage.WATCHER, "the watcher rides it", b -> b.timeoutMs(10_000)
                .waitUntil("riding it", ctx -> EsMpClient.self(ctx).getVehicle() == carHere(ctx))
                .check(
                        "steering nothing",
                        ctx -> DrivenEntities.steeredBody(EsMpClient.self(ctx)) == null
                                && DrivenEntities.steeredMover(EsMpClient.self(ctx)) == null)
                .check("the car not predicted here", ctx -> carMover(ctx).role() != MovementRole.AUTONOMOUS));
        s.server("the server agrees", sc -> {
            sc.check("both on", car.getPassengers().size() == 2);
            sc.check("the driver steering", car.getControllingPassenger() == sc.player(EsMpStage.DRIVER));
        });
        s.fetch(START, "where the car starts", String.class, sc -> at(car));
        s.client(EsMpStage.DRIVER, "drive the two of them a second", b -> b.settleMs(1000)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(800)
                .step("let go", EsMpClient::release)
                .check("never corrected", ctx -> {
                    int cost = carMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("driving with a passenger cost " + cost + " correction(s)");
                    return cost == 0;
                }));
        s.fetch(SERVER_CAR, "where the server has the car", String.class, sc -> at(car));
        s.client(EsMpStage.WATCHER, "the passenger was carried", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "the car here where the server has it",
                        ctx -> distance(ctx.get(SERVER_CAR), at(carHere(ctx))) < 0.05)
                .check("a long way from where it started", ctx -> distance(ctx.get(START), at(carHere(ctx))) > 1.5)
                .check("and the passenger on it, beside the driver", ctx -> {
                    Entity c = carHere(ctx);
                    Player me = EsMpClient.self(ctx);
                    double off = me.position().subtract(c.position()).horizontalDistance();
                    ctx.log("the passenger sits " + off + " from the car's middle");
                    return me.getVehicle() == c && Math.abs(off - 0.4) < 0.05;
                }));

        s.client(EsMpStage.DRIVER, "the driver gets out", b -> b.timeoutMs(10_000)
                .step("hold shift", EsMpClient::holdSneak)
                .waitUntil("out", MpRidingScenario::isOut)
                .step("let go", EsMpClient::release));
        s.serverWaitUntil(
                "the car is handed to the watcher",
                sc -> car.getControllingPassenger() == sc.player(EsMpStage.WATCHER));
        s.client(EsMpStage.WATCHER, "the watcher takes the car over", b -> b.timeoutMs(10_000)
                .waitUntil("predicting it", MpRidingScenario::isPredictingTheCar)
                .step(
                        "note the car's corrections",
                        ctx -> ctx.put(CORRECTIONS, carMover(ctx).correctionsApplied()))
                .step("note where it is", ctx -> ctx.put(START, at(carHere(ctx))))
                .settleMs(1000)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(800)
                .step("let go", EsMpClient::release)
                .check("the car went", ctx -> distance(ctx.get(START), at(carHere(ctx))) > 1.5)
                .check("never corrected", ctx -> {
                    int cost = carMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("the watcher driving cost " + cost + " correction(s)");
                    return cost == 0;
                })
                .step("hold shift", EsMpClient::holdSneak)
                .waitUntil("out", MpRidingScenario::isOut)
                .step("let go", EsMpClient::release));
        s.serverWaitUntil(
                "nobody steers the car, nobody's requests",
                sc -> car.getControllingPassenger() == null && car.movement().peekPrediction() == null);

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("take the car away", sc -> {
            for (ServerPlayer player : sc.players()) {
                player.stopRiding();
            }
            if (car != null) {
                car.discard();
                car = null;
            }
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    // Every reach for this client's player goes through EsMpClient: this class is loaded on the dedicated server too.

    private static boolean isPredictingTheCar(TestContext ctx) {
        Player me = EsMpClient.self(ctx);
        MovementComponent carMover = carMover(ctx);
        return me.getVehicle() == carHere(ctx)
                && carMover != null
                && DrivenEntities.steeredMover(me) == carMover
                && carMover.role() == MovementRole.AUTONOMOUS;
    }

    private static boolean isOut(TestContext ctx) {
        return !EsMpClient.self(ctx).isPassenger();
    }

    @Nullable
    private static Entity carHere(TestContext ctx) {
        Integer id = ctx.get(CAR_ID);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    @Nullable
    private static MovementComponent carMover(TestContext ctx) {
        Entity c = carHere(ctx);
        return c == null ? null : ESEntityRuntime.drivingMover(c);
    }

    private static String at(@Nullable Entity entity) {
        return entity == null ? "NaN,NaN,NaN" : entity.getX() + "," + entity.getY() + "," + entity.getZ();
    }

    /** Where {@code rider} is from {@code vehicle}, as {@link #at} writes a place. */
    private static String offset(@Nullable Entity vehicle, @Nullable Entity rider) {
        return vehicle == null || rider == null
                ? "NaN,NaN,NaN"
                : (rider.getX() - vehicle.getX()) + "," + (rider.getY() - vehicle.getY()) + ","
                        + (rider.getZ() - vehicle.getZ());
    }

    private static double distance(String a, String b) {
        String[] p = a.split(",");
        String[] q = b.split(",");
        double dx = Double.parseDouble(p[0]) - Double.parseDouble(q[0]);
        double dy = Double.parseDouble(p[1]) - Double.parseDouble(q[1]);
        double dz = Double.parseDouble(p[2]) - Double.parseDouble(q[2]);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
