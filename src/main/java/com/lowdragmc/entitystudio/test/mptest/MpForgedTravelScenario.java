package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A client asking for montage travel the server is not playing</b> — the case the server's check
 * on a claimed travel ({@code MontageClaims}) exists for, over a real connection.
 *
 * <p>A predicted montage's travel rides the client's request so that both ends start it on the tick
 * the owner did; before the check, the server ran whatever travel a request named. Here the driver's
 * client asks its own mover for travel directly — the attack's, which it has, with no play and no
 * RPC behind it — three ways:
 *
 * <ol>
 *   <li><b>under no key</b>: refused on arrival, the server's copy never moves, and the client is
 *       pulled back to it;</li>
 *   <li><b>under a key the server never played</b>: run on the client's word for the half second a
 *       late RPC would need, then taken back — the body moved that far and no further;</li>
 *   <li><b>again, under another made-up key</b>: refused on arrival, because after a take-back the
 *       client's word runs nothing until a START is borne out on arrival.</li>
 * </ol>
 *
 * <p>The fixture's Begin Play plays the attack honestly first, which is the baseline: that one is
 * borne out, and nothing is refused.
 *
 * <p>⚠️ The driver stands still throughout, so every block the server's copy moves is travel.
 */
@LDLRegister(
        name = "es_mp_forged_travel",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpForgedTravelScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.forged.corrections";
    private static final String CLIENT_X = "es.mp.forged.client_x";
    private static final String SERVER_X = "es.mp.forged.server_x";
    private static final String SERVER_Z = "es.mp.forged.server_z";
    /** A key no play was made under — nothing on the server has it. */
    private static final int FORGED_KEY = 0x5EED;

    /** Two ticks of the attack's slow lunge: anything past this is travel, not noise. */
    private static final double STOOD_STILL = 0.05;
    /**
     * The most one provisional run may carry the body: the grace's eleven ticks of the lunge's two
     * thirds of a block a second, 0.37, with room for one more tick.
     */
    private static final double ONE_GRACE = 0.45;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "movement", "prediction")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures", sc -> EsMpFixtures.install());
        s.allClients("and on each client", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the driver, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the scripted prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_MONTAGE, "control");
        });

        s.client(EsMpStage.DRIVER, "the driver's Begin Play attacks, honestly", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "its Begin Play ran and asked the server",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                }));
        s.serverWaitUntil("the honest attack is over on the server", sc -> "yes"
                .equals(variableOn(sc.player(EsMpStage.DRIVER), "ended")));
        s.serverSettle(20);
        s.server("nothing honest was refused", sc -> EsMpStage.checkMontageClaims(sc, 0));
        // both ends' montage requests in the logs, lined up by the seq they ran on
        s.server("log what the server does with montage requests", sc -> MoveDebug.logCorrections = true);
        s.client(
                EsMpStage.DRIVER,
                "and what the client does",
                b -> b.step("on", ctx -> MoveDebug.logCorrections = true));

        forge(s, "under no key", 0);
        s.server("refused on arrival, and the server's copy never moved", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            double moved = moved(sc);
            sc.log("refused " + mover.montageClaimsRejected() + ", taken back " + mover.montageClaimsCancelled()
                    + "; the server moved the driver " + moved);
            sc.check("the START was refused", mover.montageClaimsRejected() == 1);
            sc.check("the body stood still: " + moved, moved < STOOD_STILL);
        });

        forge(s, "under a key the server never played", FORGED_KEY);
        s.server("run for the grace, then taken back", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            double moved = moved(sc);
            sc.log("refused " + mover.montageClaimsRejected() + ", taken back " + mover.montageClaimsCancelled()
                    + "; the server moved the driver " + moved);
            sc.check("the travel was taken back", mover.montageClaimsCancelled() == 1);
            sc.check("after running on the client's word: " + moved, moved > STOOD_STILL);
            sc.check("for the grace and no longer: " + moved, moved < ONE_GRACE);
        });

        forge(s, "again, under another made-up key", FORGED_KEY + 1);
        s.server("refused on arrival this time: the client's word runs nothing now", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            double moved = moved(sc);
            sc.log("refused " + mover.montageClaimsRejected() + ", taken back " + mover.montageClaimsCancelled()
                    + "; the server moved the driver " + moved);
            sc.check("the START was refused", mover.montageClaimsRejected() == 2);
            sc.check("and not run first", mover.montageClaimsCancelled() == 1);
            sc.check("the body stood still: " + moved, moved < STOOD_STILL);
        });

        s.fetch(SERVER_X, "where the server has the driver, x", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getX());
        s.fetch(SERVER_Z, "and z", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getZ());
        s.client(
                EsMpStage.DRIVER,
                "the client stands where the server has it",
                b -> b.check("pulled back to the server's copy every time", ctx -> {
                    Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    double dx = player.getX() - ctx.<Double>get(SERVER_X);
                    double dz = player.getZ() - ctx.<Double>get(SERVER_Z);
                    ctx.log("the client is " + Math.sqrt(dx * dx + dz * dz) + " from the server's copy");
                    return Math.sqrt(dx * dx + dz * dz) < 0.1;
                }));

        s.teardownClient(EsMpStage.DRIVER, "logging off", b -> b.step("off", ctx -> MoveDebug.logCorrections = false));
        s.teardownServer("unmount", sc -> {
            MoveDebug.logCorrections = false;
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /**
     * The driver's client asks its own mover for the attack's travel under {@code key}, with no play
     * behind it, and waits to be corrected for it — its own copy runs the travel, and the server's
     * does not, or not for long.
     */
    private static void forge(MPScenarioBuilder s, String how, int key) {
        s.server("note where the server has the driver, before the travel " + how, sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            sc.put(SERVER_X, driver.getX());
            sc.put(SERVER_Z, driver.getZ());
        });
        s.client(EsMpStage.DRIVER, "the client asks for the attack's travel " + how, b -> b.step(
                        "note its corrections and where it is", ctx -> {
                            ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied());
                            ctx.put(
                                    CLIENT_X,
                                    EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME)
                                            .getX());
                        })
                .check("asked", ctx -> EsMpClient.ownMover(ctx)
                        .requestMontageMove(
                                MontageMoveIntentBlock.START, EsMpFixtures.attackMontageRef(), 0f, 1f, 0f, key))
                // a correction is due the first tick the two copies part, and the grace is half a
                // second: a second and a half covers both with room to spare
                .settleMs(1500)
                .step("let its own copy run it", ctx -> {})
                .check("and was pulled back to the server's copy", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    double x =
                            EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME).getX();
                    ctx.log("corrections " + ctx.get(CORRECTIONS) + " -> " + mover.correctionsApplied()
                            + "; the client is " + (x - ctx.<Double>get(CLIENT_X)) + " along x from where it asked"
                            + "; its moves " + mover.state().layered.moves());
                    return mover.correctionsApplied() > ctx.<Integer>get(CORRECTIONS);
                })
                .step("end the travel on its own copy, in case a replay kept it", ctx -> EsMpClient.ownMover(ctx)
                        .requestMontageMove(MontageMoveIntentBlock.CANCEL, EsMpFixtures.attackMontageRef(), 0f, 1f))
                .settleMs(500)
                .step("and let the two ends settle", ctx -> {}));
    }

    /** How far the server has moved the driver since {@link #forge} noted where it was. */
    private static double moved(ServerContext sc) {
        ServerPlayer driver = sc.player(EsMpStage.DRIVER);
        double dx = driver.getX() - sc.<Double>get(SERVER_X);
        double dz = driver.getZ() - sc.<Double>get(SERVER_Z);
        return Math.sqrt(dx * dx + dz * dz);
    }

    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
