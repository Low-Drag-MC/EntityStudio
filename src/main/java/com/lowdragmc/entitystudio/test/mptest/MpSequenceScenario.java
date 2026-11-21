package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;

/**
 * A sequence played on a real server to real clients, so its packets are really encoded (single player hands them over
 * as objects). A player out of range is told nothing until they come near, and then of the playback as it is by then.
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

    /** Out of a playback's range, both from its origin and from its bodies. */
    private static final double FAR = 400;

    private static final float HELD_AT = 1.0f;
    private static final float SENT_TO = 1.4f;

    private static final ResourceLocation PROP = ResourceLocation.fromNamespaceAndPath("estest", "mp_sequence_prop");
    private static final String MADE = "made";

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
            // unnamed, so it is sent to each client whole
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

        // a lamp whose brightness never crosses the wire: each side's is what that side's own track writes
        s.client(EsMpStage.DRIVER, "the driver knows the prop", b -> b.step("register", ctx -> registerProp()));
        s.server("play one whose prop is there only part of the time, held before it comes", sc -> {
            ServerLevel level = sc.server().overworld();
            registerProp();
            SequencePlayer playing = Sequences.play(level, propSequence())
                    .origin(sc.player(EsMpStage.DRIVER))
                    .startAt(0.5f)
                    .paused()
                    .start();
            sc.check("it plays, with nothing made yet", playing != null && playing.entity(MADE) == null);
            sc.put(PLAYING, playing);
        });
        s.client(EsMpStage.DRIVER, "the driver is told of it, its prop not there", b -> b.timeoutMs(20_000)
                .waitUntil("told, held", ctx -> heldAt(ctx, 0.5f))
                .check("nothing made", ctx -> EsMpClient.sequence(ctx).entity(MADE) == null));
        s.server("the server sends it into the prop's time", sc -> {
            SequencePlayer playing = sc.get(PLAYING);
            playing.seek(1.5f);
            sc.check("the server made it", playing.entity(MADE) != null);
            sc.put(MADE, playing.entity(MADE));
        });
        s.client(EsMpStage.DRIVER, "and the driver is told which body it is", b -> b.timeoutMs(20_000)
                .waitUntil("there, and the body the server made", ctx -> {
                    SequencePlayer playing = EsMpClient.sequence(ctx);
                    return heldAt(ctx, 1.5f) && playing.entity(MADE) instanceof StudioEntity;
                }));
        s.server("the server sends it past the prop's time", sc -> {
            SequencePlayer playing = sc.get(PLAYING);
            playing.seek(2.5f);
            sc.check(
                    "the server took it away",
                    playing.entity(MADE) == null && sc.<Entity>get(MADE).isRemoved());
        });
        s.client(EsMpStage.DRIVER, "and the driver has it no more", b -> b.timeoutMs(20_000)
                .waitUntil(
                        "gone",
                        ctx -> heldAt(ctx, 2.5f) && EsMpClient.sequence(ctx).entity(MADE) == null));
        s.server("the server plays it through the prop's time from before it", sc -> {
            SequencePlayer playing = sc.get(PLAYING);
            playing.seek(0.5f);
            playing.resume();
        });
        s.client(
                EsMpStage.DRIVER,
                "the driver's clock gets there before the server says which body it made, and still plays it",
                b -> b.timeoutMs(20_000)
                        .waitUntil("⭐ inside, the prop's lamp as the driver's own track keys it", ctx -> {
                            SequencePlayer playing = EsMpClient.sequence(ctx);
                            Entity made = playing == null ? null : playing.entity(MADE);
                            LightComponent lamp =
                                    made == null ? null : ESEntityRuntime.find(made, LightComponent.class);
                            return playing != null
                                    && playing.time() > 1.2f
                                    && playing.time() < 1.8f
                                    && lamp != null
                                    && lamp.intensity == LIT;
                        }));
        s.server("held", sc -> sc.<SequencePlayer>get(PLAYING).pause());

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

    private static final float LIT = 3f;

    private static void registerProp() {
        BuiltInPrefabs.register(PROP, () -> {
            ESObject prop = new ESObject("Prop");
            prop.addComponent(new LightComponent());
            return prop;
        });
    }

    /** A prop there from 1 s for 1 s, its lamp keyed to {@link #LIT}. */
    private static Sequence propSequence() {
        return Sequence.builder()
                .duration(3f)
                .spawn(MADE, PROP.toString(), tracks -> tracks.lifetime(new LifetimeTrack.Section(1f, 1f))
                        .property(LightComponent.TYPE, "intensity", keys -> keys.key(0f, LIT)))
                .build();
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
