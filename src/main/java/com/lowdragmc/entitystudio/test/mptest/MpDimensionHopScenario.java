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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * A player wearing a character goes to another dimension and back, and can still walk.
 *
 * <p>Changing dimension gives the client a new player entity, so its prediction starts over: a new copy of the mover,
 * numbering its requests from zero. Measured: the server's copy is rebuilt too (the player leaves one level and joins
 * another), so the two start over together (105 requests run before the hop, 71 after it, from zero). That is what
 * this keeps true; the case where the server's copy is not rebuilt is {@link MpMoverToggleScenario}'s.
 */
@LDLRegister(
        name = "es_mp_dimension_hop",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpDimensionHopScenario implements MPScenario {

    private static final String SEQ_BEFORE = "es.mp.hop.seq_before";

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

        // Walking, not standing: a copy with nothing to ask for sends nothing, and three seconds of standing numbered
        // four requests, too few for a session starting over to trip on. Each settle is the idle after the step it
        // precedes: W held five seconds, then half a second for the last requests to be run before the segment ends.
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

        s.server("to the nether, on its roof, and remember how far the requests had got", sc -> {
            ServerPrediction prediction = EsMpStage.driverMover(sc).peekPrediction();
            int seq = prediction == null ? -1 : prediction.lastAppliedSeq();
            double walked = sc.player(EsMpStage.DRIVER).getZ() - EsMpStage.Z;
            sc.log("the server had run the driver's requests up to " + seq + " and walked it " + walked);
            // the walk first: it is what the requests are meant to come from, so the count below is the walk's
            sc.check("the server walked the driver before the hop", walked > 10.0);
            sc.check("the requests had run up", seq > 60);
            sc.put(SEQ_BEFORE, seq);
            ServerLevel nether = sc.server().getLevel(Level.NETHER);
            sc.player(EsMpStage.DRIVER).teleportTo(nether, EsMpStage.X, 128.0, EsMpStage.Z, 0f, 0f);
        });
        s.serverSettle(40);
        s.server("and back to where it started", sc -> EsMpStage.resetDriver(sc));
        s.serverSettle(20);

        s.client(EsMpStage.DRIVER, "back, the new player predicts again and walks", b -> b.timeoutMs(20_000)
                .settleMs(1000)
                .waitUntil("the character on the new player, predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(1500)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(1000)
                .step("let go", EsMpClient::release));

        s.server("the server walked it: its requests were run, not taken for ones it had already run", sc -> {
            double went = sc.player(EsMpStage.DRIVER).getZ() - EsMpStage.Z;
            ServerPrediction prediction = EsMpStage.driverMover(sc).peekPrediction();
            sc.log("walked " + went + " on the server; requests run up to "
                    + (prediction == null ? "none" : prediction.lastAppliedSeq()) + ", " + sc.get(SEQ_BEFORE)
                    + " before the hop");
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
