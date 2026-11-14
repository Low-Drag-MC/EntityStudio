package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;

/**
 * A player's mover switched off and on again, and the player can still walk.
 *
 * <p>Off, the client's copy stops predicting; on again, it starts a new prediction (a new history, its requests
 * numbered from zero) while the server's copy is the same one it was, and remembers the last request it ran. A server
 * that took every request numbered at or below that one for a copy it had already run drops the whole new session
 * until the new numbering catches up with the old: the driver walks on its own screen and is pulled back, for as long
 * as it had been walking before.
 */
@LDLRegister(
        name = "es_mp_mover_toggle",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpMoverToggleScenario implements MPScenario {

    private static final String SEQ_BEFORE = "es.mp.toggle.seq_before";
    private static final String CLIENT_MOVER = "es.mp.toggle.client_mover";
    private static final String SERVER_MOVER = "es.mp.toggle.server_mover";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver, the watcher to the south", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server(
                "give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        // each settle is the idle after the step it precedes: W held five seconds, as es_mp_dimension_hop's
        s.client(
                EsMpStage.DRIVER, "the driver predicts, and walks its requests well past zero", b -> b.timeoutMs(20_000)
                        .waitUntil("and this copy is the one predicting", ctx -> {
                            MovementComponent mover = EsMpClient.ownMover(ctx);
                            return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                        })
                        .settleMs(5000)
                        .step("hold W", EsMpClient::holdForward)
                        .settleMs(500)
                        .step("let go", EsMpClient::release));

        s.server("switch the mover off, and remember how far the requests had got", sc -> {
            ServerPrediction prediction = EsMpStage.driverMover(sc).peekPrediction();
            int seq = prediction == null ? -1 : prediction.lastAppliedSeq();
            double walked = sc.player(EsMpStage.DRIVER).getZ() - EsMpStage.Z;
            sc.log("the server had run the driver's requests up to " + seq + " and walked it " + walked);
            // the walk first: it is what the requests are meant to come from, so the count below is the walk's
            sc.check("the server walked the driver before the switch", walked > 10.0);
            sc.check("the requests had run up", seq > 60);
            sc.put(SEQ_BEFORE, seq);
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.put(SERVER_MOVER, mover);
            mover.setEnabled(false);
        });
        // Held on to: switched off, it is no longer the mover driving the player, and asking the player for its driving
        // mover answers null until it is switched on again
        s.client(EsMpStage.DRIVER, "and the driver's own copy", b -> b.step("off", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    ctx.put(CLIENT_MOVER, mover);
                    mover.setEnabled(false);
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "it no longer predicts",
                        ctx -> ctx.<MovementComponent>get(CLIENT_MOVER).role() != MovementRole.AUTONOMOUS));
        s.server("back on", sc -> {
            EsMpStage.resetDriver(sc);
            sc.<MovementComponent>get(SERVER_MOVER).setEnabled(true);
        });
        s.client(EsMpStage.DRIVER, "back on, the driver predicts again and walks", b -> b.step(
                        "on", ctx -> ctx.<MovementComponent>get(CLIENT_MOVER).setEnabled(true))
                .timeoutMs(5_000)
                .settleMs(1000)
                .waitUntil(
                        "predicting again",
                        ctx -> ctx.<MovementComponent>get(CLIENT_MOVER).role() == MovementRole.AUTONOMOUS)
                .settleMs(1500)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(1000)
                .step("let go", EsMpClient::release));

        s.server("the server walked it: its requests were run, not taken for ones it had already run", sc -> {
            double went = sc.player(EsMpStage.DRIVER).getZ() - EsMpStage.Z;
            ServerPrediction prediction = EsMpStage.driverMover(sc).peekPrediction();
            sc.log("walked " + went + " on the server; requests run up to "
                    + (prediction == null ? "none" : prediction.lastAppliedSeq()) + ", "
                    + sc.get(SEQ_BEFORE) + " before");
            sc.check("walked on the server", went > 2.0);
        });

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }
}
