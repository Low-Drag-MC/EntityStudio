package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent.Mode;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's facing settings over the network (doc 89): the server sets them, the driver's client turns the
 * body by them, and the server and a watcher hold their copies where it says.
 *
 * <ol>
 *   <li>Facing its walk, the driver walks left with the view south: every copy has the body east, and stopped, every
 *       copy leaves it there rather than bringing it round to the view.</li>
 *   <li>Facing the camera, the driver turns its view standing: every copy has the body turn with it.</li>
 *   <li>Back on vanilla's way, once the body has come round to the view and been let go, every copy has it within
 *       vanilla's reach of the view.</li>
 * </ol>
 */
@LDLRegister(
        name = "es_mp_player_facing",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPlayerFacingScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    /** East: the way A walks with the view south. */
    private static final float EAST = -90f;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "player")
                .scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -1, 6, 180f));
        s.serverSettle(20);
        s.server("dress the driver in the built-in player", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
        });
        s.serverWaitUntil(
                "the server built the driver's body", sc -> PlayerFacing.of(sc.player(EsMpStage.DRIVER)) != null);
        s.server("set it to face its walk, on the server", sc -> PlayerFacing.of(sc.player(EsMpStage.DRIVER))
                .setMode(Mode.MOVEMENT));

        // facing the walk
        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b.step(
                        "look", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(20_000)
                .waitUntil(
                        "⭐ the driver's body and its setting reached here", ctx -> mode(driver(ctx)) == Mode.MOVEMENT));
        s.client(EsMpStage.DRIVER, "the driver walks left", b -> b.step("behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(20_000)
                .waitUntil("the setting reached here", ctx -> mode(driver(ctx)) == Mode.MOVEMENT)
                .step("hold A", EsMpClient::holdLeft)
                .waitMs(1000)
                .check("⭐ its body turned to the walk, east, the view still south", ctx -> {
                    Player driver = driver(ctx);
                    ctx.log("driver: body " + driver.yBodyRot + ", view " + driver.getYRot());
                    return off(driver.yBodyRot, EAST) < 20f && off(driver.getYRot(), 0f) < 1f;
                }));
        s.serverWaitUntil("⭐ the server's copy faces the walk", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            return off(driver.yBodyRot, EAST) < 30f;
        });
        s.client(EsMpStage.WATCHER, "walking: the watcher", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ has the driver's body facing its walk", ctx -> {
                    Player driver = driver(ctx);
                    return driver != null && off(driver.yBodyRot, EAST) < 30f;
                }));
        s.client(EsMpStage.DRIVER, "the driver stops", b -> b.step("let go", EsMpClient::release)
                .timeoutMs(3_000)
                .waitUntil("stopped", ctx -> driver(ctx).getDeltaMovement().horizontalDistanceSqr() < 1e-4)
                .waitMs(500)
                .check("⭐ its body stays where it walked", ctx -> off(driver(ctx).yBodyRot, EAST) < 20f));
        s.server("⭐ stopped, the server's copy stays where it walked too", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            sc.log("server: body " + driver.yBodyRot + ", view " + driver.getYRot());
            sc.check("not brought round to the view", off(driver.yBodyRot, EAST) < 30f);
        });
        s.client(
                EsMpStage.WATCHER,
                "stopped: the watcher",
                b -> b.check("⭐ has the driver's body where it walked", ctx -> {
                    Player driver = driver(ctx);
                    ctx.log("watcher: body " + driver.yBodyRot + ", view " + driver.getYRot());
                    return off(driver.yBodyRot, EAST) < 30f;
                }));

        // facing the camera
        s.server("set it to face the camera, on the server", sc -> PlayerFacing.of(sc.player(EsMpStage.DRIVER))
                .setMode(Mode.CAMERA));
        s.client(EsMpStage.DRIVER, "the driver turns its view, standing", b -> b.timeoutMs(5_000)
                .waitUntil("the setting reached here", ctx -> mode(driver(ctx)) == Mode.CAMERA)
                .step("turn the view 120 degrees", ctx -> EsMpClient.turnViewBy(ctx, 120f))
                .timeoutMs(3_000)
                .waitUntil(
                        "⭐ its body comes round with the view",
                        ctx -> off(driver(ctx).yBodyRot, driver(ctx).getYRot()) < 1f));
        s.serverWaitUntil("⭐ the server's copy faces the view", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            return off(driver.getYRot(), 120f) < 1f && off(driver.yBodyRot, driver.getYRot()) < 2f;
        });
        s.client(EsMpStage.WATCHER, "facing the camera: the watcher", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ has the driver's body facing its view", ctx -> {
                    Player driver = driver(ctx);
                    // a view sent to a watcher is a byte: 1.4 degrees a step
                    return driver != null
                            && off(driver.getYRot(), 120f) < 2f
                            && off(driver.yBodyRot, driver.getYRot()) < 2f;
                }));

        // vanilla's way again
        s.server("back to vanilla's way, on the server", sc -> PlayerFacing.of(sc.player(EsMpStage.DRIVER))
                .setMode(Mode.VANILLA));
        s.client(EsMpStage.DRIVER, "the driver turns its view again", b -> b.timeoutMs(5_000)
                .waitUntil("the setting reached here", ctx -> mode(driver(ctx)) == Mode.VANILLA)
                // turned meanwhile, the view would be where the body comes round to
                .waitUntil(
                        "and the body is let go",
                        ctx -> Float.isNaN(IESEntity.of(driver(ctx)).esRootMotionYaw()))
                .step("turn the view 100 degrees", ctx -> EsMpClient.turnViewBy(ctx, 100f))
                .timeoutMs(3_000)
                .waitUntil("⭐ its body is left within vanilla's reach of the view, behind it", ctx -> {
                    float behind = off(driver(ctx).yBodyRot, driver(ctx).getYRot());
                    return behind > 30f && behind < 51f;
                }));
        s.serverWaitUntil("⭐ and the server's copy", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            return off(driver.getYRot(), 220f) < 1f && off(driver.yBodyRot, driver.getYRot()) < 51f;
        });
        s.client(EsMpStage.WATCHER, "vanilla's way: the watcher", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ has the driver's body within vanilla's reach of its view", ctx -> {
                    Player driver = driver(ctx);
                    return driver != null
                            && off(driver.getYRot(), 220f) < 2f
                            && off(driver.yBodyRot, driver.getYRot()) < 51f;
                }));

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, BODY);
            EsMpStage.creative(sc);
        });
    }

    @Nullable
    private static Player driver(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    @Nullable
    private static Mode mode(@Nullable Player player) {
        PlayerFacingComponent facing = PlayerFacing.of(player);
        return facing == null ? null : facing.mode();
    }

    private static float off(float a, float b) {
        return Math.abs(Mth.wrapDegrees(a - b));
    }
}
