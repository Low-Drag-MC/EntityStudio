package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * A jump and a double jump, pressed on a real client. Unreal's shape: the character mover decides a jump before the
 * tick ({@code OnMoverPreSimulationTick}) from the key's edge, and a double jump is a {@code MultiJumpMove} queued
 * there.
 *
 * <p>Nothing about either travels. The client works the jump out from its own request as it predicts, and the server
 * works the same jump out from the same request when it runs it, so the two must agree without being told; the check
 * that they did is that the client is never corrected, and that the server's copy went as high as the client's.
 *
 * <p>The server's copy is watched through a pre-simulation hook of its own, which the server runs once for every
 * request it simulates: the hook the jump comes from, put to a second use.
 */
@LDLRegister(
        name = "es_mp_jump",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpJumpScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.jump.corrections";
    private static final String GROUND = "es.mp.jump.ground";
    private static final String PEAK = "es.mp.jump.peak";
    private static final String CLIENT_PEAK = "es.mp.jump.client_peak";

    /** The server copy's highest point since {@link #watch} began, kept by the hook below. */
    private double serverPeak = Double.NEGATIVE_INFINITY;

    private final MovementComponent.PreSimulationListener tracker =
            (mover, input) -> serverPeak = Math.max(serverPeak, mover.state().locationY());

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
        s.server("stand the driver, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        // vanilla's 0.42 a tick, without its drag: 1.32
        jump(s, "a jump", EsMpFixtures.STRAFE_LOCKED, false, 1.2, 1.45);
        // the second one from part way up the first: well over a block and a half higher
        jump(s, "a double jump", EsMpFixtures.DOUBLE_JUMP, true, 1.9, 3.0);

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("unmount", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            if (mover != null) {
                mover.removePreSimulationListener(tracker);
            }
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    private void jump(
            MPScenarioBuilder s, String what, ResourceLocation prefab, boolean twice, double lowest, double highest) {
        s.server("give the driver " + prefab.getPath(), sc -> {
            MovementComponent old = EsMpStage.driverMover(sc);
            if (old != null) {
                old.removePreSimulationListener(tracker);
            }
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, prefab, "replace");
        });
        s.serverWaitUntil("the server has its mover", sc -> EsMpStage.driverMover(sc) != null);
        s.client(EsMpStage.DRIVER, "the driver predicts it, standing", b -> b.step("hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its copy is the one predicting, on its feet", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null
                            && mover.role() == MovementRole.AUTONOMOUS
                            && player != null
                            && player.onGround();
                })
                .settleMs(500)
                .step("note where it stands and its corrections", ctx -> {
                    ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied());
                    ctx.put(
                            GROUND,
                            EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME).getY());
                    ctx.put(
                            PEAK,
                            EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME).getY());
                }));
        s.server("watch the server's copy", sc -> {
            serverPeak = Double.NEGATIVE_INFINITY;
            EsMpStage.driverMover(sc).addPreSimulationListener(tracker);
        });

        s.client(EsMpStage.DRIVER, what, b -> {
            // each settle is the idle after the step it precedes: space down for 100 ms
            b.settleMs(100).step("press space", EsMpClient::holdJump);
            if (twice) {
                // part way up the first, still rising: the second has somewhere to go from, 150 ms after letting go
                b.settleMs(150)
                        .step("let go", EsMpClient::release)
                        .settleMs(100)
                        .step("press again, in the air", EsMpClient::holdJump)
                        .step("let go again", EsMpClient::release);
            } else {
                b.step("let go", EsMpClient::release);
            }
            b.timeoutMs(10_000).waitUntil("up and back down", ctx -> {
                Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                if (player == null) {
                    return false;
                }
                double ground = ctx.get(GROUND);
                ctx.put(PEAK, Math.max(ctx.<Double>get(PEAK), player.getY()));
                return ctx.<Double>get(PEAK) - ground > 0.5 && player.onGround();
            });
            b.check("it went as high as " + what + " goes", ctx -> {
                double rose = ctx.<Double>get(PEAK) - ctx.<Double>get(GROUND);
                ctx.log(what + " rose " + rose + " on the client");
                return rose > lowest && rose < highest;
            });
            b.check("and the server never had to correct it", ctx -> {
                int before = ctx.get(CORRECTIONS);
                int now = EsMpClient.ownMover(ctx).correctionsApplied();
                ctx.log("corrections " + before + " -> " + now);
                return now == before;
            });
        });
        s.fetch(CLIENT_PEAK, "how high the server's copy went", Double.class, sc -> serverPeak - EsMpStage.Y);
        s.client(
                EsMpStage.DRIVER,
                "the server's copy went as high",
                b -> b.check("the two ends jumped the same jump", ctx -> {
                    double server = ctx.get(CLIENT_PEAK);
                    double client = ctx.<Double>get(PEAK) - ctx.<Double>get(GROUND);
                    ctx.log("the server's copy rose " + server + ", the client's " + client);
                    return Math.abs(server - client) < 0.05;
                }));
    }
}
