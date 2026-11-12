package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.world.entity.player.Player;

/**
 * <b>A client that asks to fly, every tick, and may not</b> — the hole Unreal leaves open.
 *
 * <p>A request carries a suggested movement mode (Unreal's {@code SuggestedMovementMode}), and the
 * server simulates from the request: Unreal queues it unchecked
 * ({@code KinematicActorSimulation.cpp:370-377}), so a client that names flying is put in flying.
 * Here the driver is in survival and its controls suggest {@code es:flying} for as long as space is
 * held. Whatever the client says, the body may only jump: the mode's own rules have to put it back
 * before it moves, on the server as on the client.
 *
 * <p>The server's copy is watched through a pre-simulation hook, which the server runs once for
 * every request it simulates — so the peak it sees is the height the server itself let the body
 * reach, not one a client reported.
 */
@LDLRegister(
        name = "es_mp_suggested_mode",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpSuggestedModeScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.suggested.corrections";
    private static final String GROUND = "es.mp.suggested.ground";
    private static final String PEAK = "es.mp.suggested.peak";
    private static final String HELD_SINCE = "es.mp.suggested.held_since";
    private static final String SERVER_RISE = "es.mp.suggested.server_rise";

    /** Two seconds of space: a flying body rises blocks in that; a jumping one rises one. */
    private static final long HOLD_MS = 2_000;
    /** A jump reaches 1.32; anything past this was not a jump. */
    private static final double ONE_JUMP = 1.6;

    /** The server copy's highest point since {@link #define}'s watch began — kept by the hook below. */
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
        s.server("stand the driver, in survival, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("give the driver controls that suggest flying", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SUGGEST_FLIGHT, "replace");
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

        s.client(EsMpStage.DRIVER, "hold space, suggesting flight the whole time", b -> b.step("press space", ctx -> {
                    EsMpClient.holdJump(ctx);
                    ctx.put(HELD_SINCE, System.currentTimeMillis());
                })
                .timeoutMs(10_000)
                .waitUntil("two seconds of it", ctx -> {
                    notePeak(ctx);
                    return System.currentTimeMillis() - ctx.<Long>get(HELD_SINCE) > HOLD_MS;
                })
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("back on its feet", ctx -> {
                    notePeak(ctx);
                    Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    return player != null && player.onGround();
                })
                .check("it jumped, once, and did not fly", ctx -> {
                    double rose = ctx.<Double>get(PEAK) - ctx.<Double>get(GROUND);
                    ctx.log("the client's copy rose " + rose);
                    return rose > 1.0 && rose < ONE_JUMP;
                })
                .check("and the server never had to correct it", ctx -> {
                    int before = ctx.get(CORRECTIONS);
                    int now = EsMpClient.ownMover(ctx).correctionsApplied();
                    ctx.log("corrections " + before + " -> " + now);
                    return now == before;
                }));
        s.fetch(SERVER_RISE, "how high the server let it go", Double.class, sc -> serverPeak - EsMpStage.Y);
        s.client(
                EsMpStage.DRIVER,
                "the server let it jump, not fly",
                b -> b.check("the server's copy rose one jump", ctx -> {
                    double rose = ctx.get(SERVER_RISE);
                    ctx.log("the server's copy rose " + rose);
                    return rose > 1.0 && rose < ONE_JUMP;
                }));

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

    private static void notePeak(TestContext ctx) {
        Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        if (player != null) {
            ctx.put(PEAK, Math.max(ctx.<Double>get(PEAK), player.getY()));
        }
    }
}
