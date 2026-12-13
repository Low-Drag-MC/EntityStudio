package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A montage's root motion carrying a player who wears the built-in player and no mover (doc 80 §11.20): moved on the
 * player's own client, through vanilla's movement, and told to everyone else the way any player's walking is.
 *
 * <ol>
 *   <li>The driver's own client plays the lunge on its body: its copy travels, the server's copy does not move it
 *       (vanilla takes a player's position from the player), and both the server and the watcher end up with it where
 *       the driver put it.</li>
 *   <li>The facing the animation owns is published by the driver's copy and arrives on the server's and the
 *       watcher's; once it is over, nobody holds one.</li>
 * </ol>
 *
 * <p>Played at half rate: the attack is three seconds straight through, and the harness's segments take turns, so the
 * server and the watcher each get a look while it is still going.
 */
@LDLRegister(
        name = "es_mp_vanilla_root_motion",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpVanillaRootMotionScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String START = "es.mp.vrm.start";
    private static final String SERVER_YAW = "es.mp.vrm.server_yaw";
    private static final String END = "es.mp.vrm.end";
    private static final float RATE = 0.5f;
    /** Two thirds of a block a second, three seconds of it straight through: {@code EsMpFixtures}' attack. */
    private static final double LUNGE = 2.0;

    /** The server's: where it had the driver before the lunge. */
    private static Vec3 serverStart = Vec3.ZERO;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "movement", "replication")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures", sc -> EsMpFixtures.install());
        s.allClients("and on each client", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -1, 6, 180f));
        s.server("dress the driver in the built-in player alone", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
        });
        s.serverSettle(20);
        s.serverWaitUntil("the server has the body", sc -> body(sc.player(EsMpStage.DRIVER)) != null);
        s.server("note where the server has the driver", sc -> {
            serverStart = sc.player(EsMpStage.DRIVER).position();
            sc.check(
                    "and no mover of ours drives it",
                    ESEntityRuntime.drivingMover(sc.player(EsMpStage.DRIVER)) == null);
        });
        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b.step(
                        "look", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(20_000)
                .waitUntil(
                        "the driver's body is built here",
                        ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, BODY))
                .step("note where it is", ctx -> ctx.put(START, driver(ctx).position())));

        s.client(EsMpStage.DRIVER, "the driver plays the lunge on its own body", b -> b.step(
                        "behind the shoulder: a body nobody draws is not animated", EsMpClient::thirdPerson)
                .timeoutMs(20_000)
                .waitUntil("its body has its blueprint and the montage", ctx -> {
                    AnimationBlueprintComponent body = body(driver(ctx));
                    boolean ready = body != null && body.instance() != null && montage(body) != null;
                    if (!ready) {
                        ctx.log("body " + (body != null) + ", graph " + (body != null && body.instance() != null)
                                + ", montage " + (body != null && montage(body) != null));
                    }
                    return ready;
                })
                .step("play it", ctx -> {
                    ctx.put(START, driver(ctx).position());
                    AnimationBlueprintComponent body = body(driver(ctx));
                    int id = body.montages().play(montage(body), EsMpFixtures.attackMontageRef(), RATE, 0f, true);
                    ctx.log("played as " + id);
                })
                .timeoutMs(5_000)
                .waitUntil("⭐ its own copy carries the travel", ctx -> {
                    IESEntity self = IESEntity.of(driver(ctx));
                    return self.esLayeredMoves() != null && !Float.isNaN(self.esRootMotionYaw());
                }));
        // as text: a NaN is no JSON number
        s.fetchOn(
                EsMpStage.DRIVER,
                SERVER_YAW,
                "the facing the server holds the driver to",
                String.class,
                sc -> String.valueOf(IESEntity.of(sc.player(EsMpStage.DRIVER)).esRootMotionYaw()));
        s.client(
                EsMpStage.DRIVER,
                "the server took the driver's facing",
                b -> b.check("⭐ the same facing", ctx -> {
                    float yaw = Float.parseFloat(ctx.get(SERVER_YAW));
                    ctx.log("the server holds the driver at " + yaw + ", the driver at "
                            + IESEntity.of(driver(ctx)).esRootMotionYaw());
                    return !Float.isNaN(yaw)
                            && Math.abs(yaw - IESEntity.of(driver(ctx)).esRootMotionYaw()) < 1f;
                }));
        s.server(
                "the server's copy is not the one moving it",
                sc -> sc.check(
                        "nothing carries the server's copy",
                        IESEntity.of(sc.player(EsMpStage.DRIVER)).esLayeredMoves() == null));
        s.fetchOn(
                EsMpStage.WATCHER,
                SERVER_YAW,
                "the facing the server holds the driver to",
                String.class,
                sc -> String.valueOf(IESEntity.of(sc.player(EsMpStage.DRIVER)).esRootMotionYaw()));
        s.client(EsMpStage.WATCHER, "the watcher holds the driver to it too", b -> b.timeoutMs(5_000)
                .waitUntil(
                        "⭐ a facing held here",
                        ctx -> !Float.isNaN(IESEntity.of(driver(ctx)).esRootMotionYaw()))
                .check("⭐ the driver's own", ctx -> {
                    float here = IESEntity.of(driver(ctx)).esRootMotionYaw();
                    float server = Float.parseFloat(ctx.get(SERVER_YAW));
                    ctx.log("the watcher holds the driver at " + here + ", the server at " + server);
                    return Math.abs(Mth.wrapDegrees(here - server)) < 1f;
                })
                .check(
                        "the body drawn to it",
                        ctx -> Math.abs(driver(ctx).yBodyRot
                                        - IESEntity.of(driver(ctx)).esRootMotionYaw())
                                < 0.01f));

        s.client(EsMpStage.DRIVER, "the lunge plays out on the driver", b -> b.timeoutMs(15_000)
                .waitUntil(
                        "⭐ over: nothing carries it",
                        ctx -> IESEntity.of(driver(ctx)).esLayeredMoves() == null)
                .check(
                        "⭐ and nothing owns its facing",
                        ctx -> Float.isNaN(IESEntity.of(driver(ctx)).esRootMotionYaw()))
                .check("⭐ it travelled the lunge", ctx -> {
                    double went = horizontal(ctx.get(START), driver(ctx).position());
                    ctx.log("the driver went " + went + " blocks");
                    return Math.abs(went - LUNGE) < 0.3;
                })
                .step("note where it stopped", ctx -> ctx.put(END, driver(ctx).position())));
        s.serverSettle(10);
        s.server("⭐ the server has the driver where it put itself", sc -> {
            Vec3 at = sc.player(EsMpStage.DRIVER).position();
            double went = horizontal(serverStart, at);
            sc.log("the server's copy went " + went + " blocks");
            sc.check("the lunge's length", Math.abs(went - LUNGE) < 0.3);
            sc.check(
                    "⭐ and holds no facing",
                    Float.isNaN(IESEntity.of(sc.player(EsMpStage.DRIVER)).esRootMotionYaw()));
        });
        s.client(EsMpStage.WATCHER, "the watcher saw it go", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ the lunge's length here", ctx -> {
                    double went = horizontal(ctx.get(START), driver(ctx).position());
                    ctx.log("the watcher has it " + went + " blocks on");
                    return Math.abs(went - LUNGE) < 0.3;
                })
                .waitUntil(
                        "⭐ and holds no facing",
                        ctx -> Float.isNaN(IESEntity.of(driver(ctx)).esRootMotionYaw())));

        s.teardownServer("take the body off and everyone back to creative", sc -> {
            EsMpStage.unmount(sc, BODY);
            EsMpStage.creative(sc);
        });
    }

    @Nullable
    private static AnimationBlueprintComponent body(@Nullable Entity entity) {
        PrefabInstance tree = entity == null ? null : ESEntityRuntime.instance(entity, BODY);
        return tree == null ? null : tree.root().getComponent(AnimationBlueprintComponent.class);
    }

    @Nullable
    private static Montage montage(AnimationBlueprintComponent body) {
        var tree = body.owner() == null ? null : body.owner().tree();
        var assets = tree == null ? null : tree.assets();
        return assets == null ? null : assets.get(ESAssetKinds.MONTAGE, EsMpFixtures.attackMontageRef());
    }

    private static Player driver(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    private static double horizontal(Vec3 from, Vec3 to) {
        return Math.hypot(to.x - from.x, to.z - from.z);
    }
}
