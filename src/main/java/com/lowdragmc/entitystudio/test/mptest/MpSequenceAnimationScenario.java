package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * A sequence animates a player's own body with a root-motion animation, on a real connection: the player's client
 * plays it ahead of the server and claims it, the server plays it under the client's key, and the body is carried as a
 * montage an ability played would carry it — on the server, with no more than a correction or two on the client.
 *
 * <p>Played by the server alone it carried the body nowhere at all: a steered body's travel rides its client's moves,
 * and the server does not invent it (doc 69 §28).
 */
@LDLRegister(
        name = "es_mp_sequence_animation",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpSequenceAnimationScenario implements MPScenario {

    /** The example character {@code CharacterExample} writes: a mover, and a dodge with root motion. */
    private static final ResourceLocation CHARACTER = PrefabLoader.defaultId("character");

    /** Its dodge; played from the start, the forward roll. */
    private static final String DODGE = "file(./ldlib2/assets/ldlib2/resources/global/CharacterDodge.es_montage.nbt)";

    private static final String MOUNT = "body";
    private static final String ROLE = "roller";

    private static final String MISSING = "this process has no " + CHARACTER + " — run with a seeded library"
            + " (-PldMpSeedFrom=<a run directory>/ldlib2 whose library has the example character)";

    private static final String PLAYING = "es.mp.sequence_animation.playing";
    private static final String FROM = "es.mp.sequence_animation.from";
    private static final String CORRECTIONS = "es.mp.sequence_animation.corrections";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "sequence", "montage", "prediction", "needs-library")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the character prefab", sc -> sc.check(MISSING, EsMpFixtures.has(CHARACTER)));
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 3, 100f));
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, CHARACTER, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);
        s.client(EsMpStage.DRIVER, "the driver steers its own body", b -> b.step(
                        "behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(600)
                .step(
                        "count corrections from here",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));

        s.server("a sequence rolls the driver", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            sc.put(FROM, driver.position());
            Sequence sequence = Sequence.builder()
                    .duration(1.2f)
                    .role(
                            ROLE,
                            roller -> roller.animation(
                                    "", track -> track.section(AnimationTrack.Section.montage(DODGE, 0.1f, 0.9f))))
                    .build();
            SequencePlayer playing = Sequences.play(sc.server().overworld(), sequence)
                    .bind(ROLE, driver)
                    .origin(driver)
                    .start();
            sc.check("it plays on the server", playing != null && !playing.isFinished());
            sc.put(PLAYING, playing);
        });
        s.serverWaitUntil("it played out", sc -> sc.<SequencePlayer>get(PLAYING).isFinished());
        s.serverSettle(10);
        s.server("⭐ the roll carried the driver's body on the server", sc -> {
            Vec3 from = sc.get(FROM);
            double moved = sc.player(EsMpStage.DRIVER).position().subtract(from).horizontalDistance();
            sc.log("the roll carried the driver " + moved);
            sc.check("carried " + moved + " blocks", moved > 1.0);
        });
        s.client(
                EsMpStage.DRIVER,
                "⭐ and its own client carried it, hardly corrected",
                b -> b.step("count", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int corrections = mover.correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("corrected " + corrections + " times, " + mover.correctionDistance() + " in all");
                    ctx.check("corrected " + corrections + " times", corrections <= 2);
                }));
        s.server("take it off", sc -> EsMpStage.unmount(sc, MOUNT));
    }
}
