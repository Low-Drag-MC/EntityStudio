package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;

/**
 * A sequence played on a real server to real clients: what is said of it crosses a wire, which in single player it
 * never does — a packet there is handed over as the object it is. The viewer is sent the sequence whole and looks
 * through it; a player out of hearing is told nothing until they come near, and then of it as it is by then; both
 * follow the server where it sends it, and are told when it stops.
 */
@LDLRegister(
        name = "es_mp_sequence",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpSequenceScenario implements MPScenario {

    private static final String PLAYING = "es.mp.sequence.playing";
    private static final String ATTACKER = "es.mp.sequence.attacker";
    private static final String VICTIM = "es.mp.sequence.victim";

    /** Further than a playback is told of: from its origin, and from its bodies. */
    private static final double FAR = 400;

    private static final float HELD_AT = 1.0f;
    private static final float SENT_TO = 1.4f;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "sequence", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the driver, and the watcher far out of hearing", sc -> {
            EsMpStage.stand(sc, 0, -6, 0f);
            EsMpStage.place(sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X + FAR, EsMpStage.Z);
        });
        s.serverSettle(40);
        s.server("play a sequence in front of the driver, as its viewer, held part-way in", sc -> {
            ServerLevel level = sc.server().overworld();
            Pig attacker = pig(level, EsMpStage.Z + 3);
            Pig victim = pig(level, EsMpStage.Z + 5);
            // with no name: sent to each client whole
            SequencePlayer playing = Sequences.play(level, SequenceDemo.build("", ""))
                    .bind(SequenceDemo.ATTACKER, attacker)
                    .bind(SequenceDemo.VICTIM, victim)
                    .origin(attacker)
                    .viewers(sc.player(EsMpStage.DRIVER))
                    .startAt(HELD_AT)
                    .paused()
                    .start();
            sc.check("it plays on the server", playing != null && !playing.isFinished());
            sc.put(PLAYING, playing);
            sc.put(ATTACKER, attacker);
            sc.put(VICTIM, victim);
        });

        s.client(EsMpStage.DRIVER, "the driver is sent it whole, and looks through it", b -> b.timeoutMs(20_000)
                .waitUntil("told, and held where the server holds it", ctx -> heldAt(ctx, HELD_AT))
                .check(
                        "the sequence itself, read back as the server has it",
                        ctx -> EsMpClient.sequence(ctx).sequence().equals(SequenceDemo.build("", "")))
                .waitUntil("its roles are the bodies the server bound", ctx -> {
                    SequencePlayer playing = EsMpClient.sequence(ctx);
                    return playing.entity(SequenceDemo.ATTACKER) instanceof Pig
                            && playing.entity(SequenceDemo.VICTIM) instanceof Pig
                            && playing.entity(SequenceDemo.ATTACKER) != playing.entity(SequenceDemo.VICTIM);
                })
                .waitUntil("and its camera has their view", EsMpClient::sequenceHasView));
        s.client(EsMpStage.WATCHER, "the watcher, far off, is told nothing of it", b -> b.settleMs(2000)
                .check("nothing plays here", ctx -> EsMpClient.sequence(ctx) == null));

        s.server(
                "the watcher comes near",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X, EsMpStage.Z - 6));
        s.client(
                EsMpStage.WATCHER,
                "and is told of it as it is by now: part-way in, held, and not theirs to look through",
                b -> b.timeoutMs(20_000)
                        .waitUntil("told, where the server holds it", ctx -> heldAt(ctx, HELD_AT))
                        .settleMs(500)
                        .check(
                                "their view is their own",
                                ctx -> !EsMpClient.sequenceHasView(ctx) && EsMpClient.looksThroughItself(ctx)));

        s.server("the server sends it on", sc -> sc.<SequencePlayer>get(PLAYING).seek(SENT_TO));
        s.allClients("and each client follows it there", b -> b.timeoutMs(20_000)
                .waitUntil("there, held", ctx -> heldAt(ctx, SENT_TO)));

        s.server("the server stops it", sc -> {
            SequencePlayer playing = sc.get(PLAYING);
            playing.stop();
            sc.check("over on the server", playing.isFinished());
            sc.check("the driver is nobody's to hold", !Sequences.holds(sc.player(EsMpStage.DRIVER)));
        });
        s.allClients("and each client is told", b -> b.timeoutMs(20_000)
                .waitUntil("nothing plays here any more", ctx -> EsMpClient.sequence(ctx) == null));
        s.client(EsMpStage.DRIVER, "the driver has their view back", b -> b.timeoutMs(20_000)
                .waitUntil(
                        "through their own eyes, their HUD back",
                        ctx -> !EsMpClient.sequenceHasView(ctx) && EsMpClient.looksThroughItself(ctx)));

        s.teardownServer("stop whatever still plays, and take the bodies away", sc -> {
            Sequences.stopAll(sc.server().overworld());
            if (sc.get(ATTACKER) instanceof Pig attacker) {
                attacker.discard();
            }
            if (sc.get(VICTIM) instanceof Pig victim) {
                victim.discard();
            }
            EsMpStage.resetDriver(sc);
            EsMpStage.place(sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X, EsMpStage.Z - 6);
            EsMpStage.creative(sc);
        });
    }

    private static boolean heldAt(TestContext ctx, float time) {
        SequencePlayer playing = EsMpClient.sequence(ctx);
        return playing != null
                && playing.status() == SequencePlayer.Status.PAUSED
                && Math.abs(playing.time() - time) < 1e-3f;
    }

    private static Pig pig(ServerLevel level, double z) {
        Pig pig = EntityType.PIG.create(level);
        pig.setNoAi(true);
        pig.setPersistenceRequired();
        pig.moveTo(EsMpStage.X, EsMpStage.Y, z, 0f, 0f);
        level.addFreshEntity(pig);
        return pig;
    }
}
