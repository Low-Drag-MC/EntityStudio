package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.ClientFxPlayback;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.fx.timeline.Clip;
import com.lowdragmc.photon.client.fx.timeline.Timeline;
import com.lowdragmc.photon.client.fx.timeline.TimelineSection;
import com.lowdragmc.photon.client.fx.timeline.Track;
import com.lowdragmc.photon.client.gameobject.FXInstanceObject;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.gui.editor.view.timeline.PhotonTrackTypes;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * How an effect ends once the tree it was started on is gone, in the same tick or in the middle of it. Naturally:
 * attached, it gives off nothing more and what is in the air plays out; not attached or at a place, it plays to its end
 * there, and one that would never end is ended. Or at once, with forced death or another of the body in its place. While the tree lives both are found and
 * stopped through it. Nothing of the tree is kept by what outlives it, nothing plays on in an editor's preview, and
 * nothing is left of a level left.
 */
@LDLRegisterClient(
        name = "es_fx_at_a_place",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FxAtAPlaceScenario implements UIScenario {

    private static final String BURST = "es_uitest_place_burst";
    private static final String LOOP = "es_uitest_place_loop";
    /** One whose timeline goes round, one with that placed in it, one whose particles never age. */
    private static final String ROUND = "es_uitest_place_round";

    private static final String NESTED = "es_uitest_place_nested";
    private static final String AGELESS = "es_uitest_place_ageless";
    private static final List<String> ALL = List.of(BURST, LOOP, ROUND, NESTED, AGELESS);
    private static final String EMITTER = "Sparks";
    private static final String TAG = "place";

    private static final int SPARKS = 5;
    private static final int LASTS = 30;
    /** Past the end of what the loop gave off before it was let go of. */
    private static final int LOOPED = 12;

    private static final String TREE = "es.place.tree";
    private static final String PLAYING = "es.place.playing";
    private static final String BESIDE = "es.place.beside";
    private static final String BEGUN = "es.place.begun";
    private static final String HOME = "es.place.home";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "fx")
                .scenarioTimeoutMs(120_000)
                .defaultTimeoutMs(10_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effects out of the library", ctx -> {
            for (String name : ALL) {
                try {
                    Files.deleteIfExists(file(name));
                } catch (IOException e) {
                    ctx.log("could not delete " + file(name) + ": " + e);
                }
            }
            reload();
        });
        s.teardownServer("home", sc -> {
            Vec3 home = sc.get(HOME);
            if (home != null) {
                sc.player().teleportTo(sc.server().overworld(), home.x, home.y, home.z, 0f, 0f);
            }
        });
        s.step("an effect that ends, and those that do not", ctx -> {
            PoseCopyScenario.writeEffect(file(BURST), List.of(burst()));
            PoseCopyScenario.writeEffect(file(LOOP), List.of(loop()));
            ParticleEmitter again = burst();
            PoseCopyScenario.writeEffect(file(ROUND), List.of(again), goingRound(again));
            PoseCopyScenario.writeEffect(
                    file(NESTED), List.of(new FXInstanceObject(ResourceLocation.parse(id(ROUND)))));
            ParticleEmitter ageless = burst();
            ageless.config.setStartLifetime(NumberFunction.constant(0));
            PoseCopyScenario.writeEffect(file(AGELESS), List.of(ageless));
            reload();
        });
        EsUiTest.untilFound(
                s, ALL.stream().map(fx -> PoseCopyScenario.effectAsset(id(fx))).toArray(ResourceLocation[]::new));
        EsUiTest.untilEntitiesTick(s, 8);
        atAPlace(s);
        onABody(s);
        loops(s);
        neverOver(s);
        forced(s);
        byAComponent(s);
        heldStill(s);
        whileTheTreeLives(s);
        keepsNothing(s);
        inAPreview(s);
        leftBehind(s);
    }

    private static void atAPlace(ScenarioBuilder s) {
        s.step("at a place, its tree gone in the same tick", ctx -> {
            play(ctx, BURST, true);
            tree(ctx).destroy();
        });
        s.check("nothing is registered of it", ctx -> LivePhotonFx.existing(tree(ctx)) == null);
        s.waitUntil("⭐ it plays all the same", ctx -> inTheAir(ctx) == SPARKS);
        endsByItself(s);

        s.step("at a place", ctx -> play(ctx, BURST, true));
        s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
        s.step("its tree gone in the middle of it", ctx -> tree(ctx).destroy()).ticks(4);
        s.check("⭐ it goes on", ctx -> inTheAir(ctx) == SPARKS);
        endsByItself(s);
    }

    private static void endsByItself(ScenarioBuilder s) {
        s.waitUntil("it ends", ctx -> !playing(ctx).isAlive());
        s.check("⭐ not before its time", ctx -> {
            // the server sets the level's time now and then, a tick or two to either side
            long lasted = ctx.mc().level.getGameTime() - ctx.<Long>get(BEGUN);
            ctx.log("it lasted " + lasted + " ticks");
            return lasted > LASTS - 5;
        });
    }

    private static void onABody(ScenarioBuilder s) {
        s.step("attached", ctx -> ctx.put(PLAYING, spawn(stand(ctx), BURST, true)));
        s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
        s.step("its body gone", ctx -> tree(ctx).destroy()).ticks(4);
        s.check(
                "⭐ it has ended, and what is in the air plays out",
                ctx -> !playing(ctx).isAlive() && inTheAir(ctx) == SPARKS);
        s.waitUntil("to the last of it", ctx -> inTheAir(ctx) == 0);

        s.step("on the body, not attached", ctx -> {
            ctx.put(PLAYING, spawn(stand(ctx), BURST, false));
            ctx.put(BEGUN, ctx.mc().level.getGameTime());
        });
        s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
        s.step("its body gone", ctx -> tree(ctx).destroy()).ticks(4);
        s.check("⭐ it stays behind", ctx -> inTheAir(ctx) == SPARKS);
        endsByItself(s);
    }

    private static void loops(ScenarioBuilder s) {
        s.step("a loop at a place", ctx -> play(ctx, LOOP, true)).ticks(3 * LOOPED);
        s.check("it goes on while its tree lives", ctx -> inTheAir(ctx) > LOOPED / 2);
        s.step("its tree gone", ctx -> tree(ctx).destroy()).ticks(3);
        s.check("⭐ what is in the air stays there", ctx -> inTheAir(ctx) > 0);
        s.ticks(LOOPED + 2);
        s.check("⭐ and is the last of it", ctx -> !playing(ctx).isAlive() && inTheAir(ctx) == 0);
    }

    private static void neverOver(ScenarioBuilder s) {
        for (String fx : List.of(ROUND, NESTED, AGELESS)) {
            s.step(fx + " at a place", ctx -> play(ctx, fx, true)).ticks(3 * LASTS);
            s.check("it goes on while its tree lives", ctx -> playing(ctx).isAlive());
            s.step("its tree gone", ctx -> tree(ctx).destroy()).ticks(LASTS + 5);
            s.check("⭐ and comes to an end", ctx -> !playing(ctx).isAlive() && inTheAir(ctx) == 0);
        }
        s.step("one left behind", ctx -> {
            play(ctx, BURST, true);
            tree(ctx).destroy();
        });
        s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
        s.step("started over", ctx -> playing(ctx).restart());
        s.check("⭐ is not, nobody being left to end it", ctx -> inTheAir(ctx) == SPARKS);
        endsByItself(s);
    }

    private static void forced(ScenarioBuilder s) {
        for (boolean attached : new boolean[] {true, false}) {
            s.step(attached ? "attached, with forced death" : "not attached, with forced death", ctx -> {
                PhotonFxInstance made = spawn(stand(ctx), BURST, attached);
                made.setForcedDeath(true);
                ctx.put(PLAYING, made);
            });
            s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
            s.step("its body gone", ctx -> tree(ctx).destroy()).ticks(1);
            s.check("⭐ nothing is left of it", ctx -> !playing(ctx).isAlive() && inTheAir(ctx) == 0);
        }
    }

    /** An FX Player's effect ends as it says when the whole tree goes, and at once when it is only switched off. */
    private static void byAComponent(ScenarioBuilder s) {
        for (boolean forced : new boolean[] {false, true}) {
            s.step(forced ? "an FX Player with forced death" : "an FX Player", ctx -> player(ctx)
                    .setForcedDeath(forced));
            s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
            s.step("its tree gone", ctx -> tree(ctx).destroy()).ticks(2);
            s.check(
                    forced ? "⭐ nothing is left of it" : "⭐ what is in the air plays out",
                    ctx -> !playing(ctx).isAlive() && inTheAir(ctx) == (forced ? 0 : SPARKS));
        }
        s.step("an FX Player, and one played at a place", ctx -> {
            player(ctx);
            ctx.put(BESIDE, atPlace(tree(ctx), BURST, before(ctx).add(1, 0, 0)));
        });
        s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
        s.step("their tree replaced", ctx -> tree(ctx).destroy(EndPlayReason.REPLACED))
                .ticks(2);
        s.check(
                "⭐ nothing is left beside what its successor plays",
                ctx -> !playing(ctx).isAlive()
                        && inTheAir(ctx) == 0
                        && !ctx.<PhotonFxInstance>get(BESIDE).isAlive());

        s.step("an FX Player", ctx -> player(ctx));
        s.waitUntil("it plays", ctx -> inTheAir(ctx) == SPARKS);
        s.step("switched off", ctx -> tree(ctx)
                        .root()
                        .getComponent(PhotonFxPlayerComponent.class)
                        .setEnabled(false))
                .ticks(2);
        s.check("nothing is left of it", ctx -> !playing(ctx).isAlive() && inTheAir(ctx) == 0);
        s.step("its tree gone", ctx -> tree(ctx).destroy());
    }

    private static PhotonFxPlayerComponent player(TestContext ctx) {
        PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
        player.setFx(id(BURST));
        stand(ctx).root().addComponent(player);
        ctx.put(PLAYING, made(player.fxInstance()));
        return player;
    }

    private static void heldStill(ScenarioBuilder s) {
        for (String fx : List.of(BURST, LOOP)) {
            s.step(fx + " at a place", ctx -> play(ctx, fx, true));
            s.waitUntil("it plays", ctx -> inTheAir(ctx) >= SPARKS);
            s.step("held still by its tree, which goes", ctx -> {
                playing(ctx).setPlayRate(0);
                tree(ctx).destroy();
            });
            s.check("⭐ nobody is left to let it go on: it goes too", ctx -> !playing(ctx)
                    .isAlive());
        }
    }

    private static void whileTheTreeLives(ScenarioBuilder s) {
        s.step("a loop at a place", ctx -> play(ctx, LOOP, true)).ticks(4);
        s.check(
                "⭐ found by its tag, and through its tree",
                ctx -> ClientFxPlayback.INSTANCE.ofTag(tree(ctx), TAG).size() == 1
                        && ClientFxPlayback.INSTANCE.isPlaying(tree(ctx)));
        s.step("everything of the tree's stopped", ctx -> ClientFxPlayback.INSTANCE.stopAll(tree(ctx), true));
        s.check("⭐ with it", ctx -> !playing(ctx).isAlive());
        s.step("the tree gone", ctx -> tree(ctx).destroy());
    }

    private static void keepsNothing(ScenarioBuilder s) {
        s.step("at a place, and its tree gone", ctx -> {
            play(ctx, BURST, true);
            PrefabInstance tree = tree(ctx);
            tree.destroy();
            ctx.put(TREE, new WeakReference<>(tree));
        });
        s.waitUntil("⭐ the tree is let go of while it plays", ctx -> {
            System.gc();
            return ctx.<WeakReference<?>>get(TREE).get() == null;
        });
        s.waitUntil("it ends", ctx -> !playing(ctx).isAlive());
    }

    /** The level of a preview is the tree's: a rebuilt one plays into it again, and would find the old one's there. */
    private static void inAPreview(ScenarioBuilder s) {
        s.step("in an editor's preview", ctx -> {
            TrackedDummyWorld level = new TrackedDummyWorld();
            PreviewPhotonFx preview = PreviewPhotonFx.attach(level);
            for (String fx : List.of(BURST, LOOP)) {
                PrefabInstance tree = PrefabInstance.forEditor(() -> true).adopt(new ESObject("previewed"));
                LivePhotonFx.of(tree).bindLevel(level);
                PhotonFxInstance made = atPlace(tree, fx, Vec3.ZERO);
                for (int i = 0; i < 4; i++) {
                    preview.particles().tick();
                }
                int before = preview.liveParticles();
                tree.destroy();
                preview.particles().tick();
                ctx.log(fx + ": " + before + " in the preview, " + preview.liveParticles() + " once its tree is gone");
                ctx.require("it plays in the preview", before > 0);
                ctx.require("⭐ nothing of it is left there", !made.isAlive() && preview.liveParticles() == 0);
            }
        });
    }

    private static void leftBehind(ScenarioBuilder s) {
        s.step("a loop at a place, held by nobody here", ctx -> {
            play(ctx, LOOP, true);
            ctx.put(PLAYING, new WeakReference<>(playing(ctx)));
            ctx.put(TREE, new WeakReference<>(tree(ctx)));
        });
        s.server("off to the Nether", sc -> {
            Vec3 at = sc.player().position();
            sc.put(HOME, at);
            ServerLevel nether = sc.server().getLevel(Level.NETHER);
            sc.player().teleportTo(nether, at.x, 128.0, at.z, 0f, 0f);
        });
        s.timeoutMs(30_000)
                .waitUntil(
                        "in the Nether",
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == Level.NETHER
                                && ctx.mc().player != null);
        s.step("whoever placed the tree takes it away", ctx -> {
            if (ctx.<WeakReference<?>>get(TREE).get() instanceof PrefabInstance tree) {
                tree.destroy();
            }
        });
        s.waitUntil("⭐ nothing of it is kept", ctx -> {
            System.gc();
            return ctx.<WeakReference<?>>get(PLAYING).get() == null
                    && ctx.<WeakReference<?>>get(TREE).get() == null;
        });
    }

    // ---- what is played, and on what

    /** A tree of its own that stands before the player. */
    private static PrefabInstance stand(TestContext ctx) {
        PrefabInstance tree = PrefabInstance.placedIn(ctx.mc().level, before(ctx), new Quaternionf())
                .adopt(new ESObject("stands"));
        ctx.put(TREE, tree);
        return tree;
    }

    private static void play(TestContext ctx, String fx, boolean away) {
        ctx.put(PLAYING, atPlace(stand(ctx), fx, before(ctx).add(away ? 1 : 0, 0, 0)));
        ctx.put(BEGUN, ctx.mc().level.getGameTime());
    }

    private static Vec3 before(TestContext ctx) {
        return ctx.mc().player.position().add(0, 1.5, -4);
    }

    private static PhotonFxInstance atPlace(PrefabInstance tree, String fx, Vec3 place) {
        return made(ClientFxPlayback.INSTANCE.spawnAtLocation(
                tree, id(fx), place, new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f(1f), TAG));
    }

    private static PhotonFxInstance spawn(PrefabInstance tree, String fx, boolean attached) {
        return made(ClientFxPlayback.INSTANCE.spawnAround(
                tree, id(fx), attached, new Vector3f(), new Vector3f(), new Vector3f(1f), TAG));
    }

    private static PhotonFxInstance made(@Nullable FxHandle handle) {
        if (handle instanceof PhotonFxInstance made) {
            return made;
        }
        throw new IllegalStateException("nothing was played");
    }

    private static PrefabInstance tree(TestContext ctx) {
        return ctx.get(TREE);
    }

    private static PhotonFxInstance playing(TestContext ctx) {
        return ctx.get(PLAYING);
    }

    /** What drains is counted too, though its handle is not alive any more. */
    private static int inTheAir(TestContext ctx) {
        return playing(ctx).object(EMITTER) instanceof ParticleEmitter emitter ? emitter.getParticleAmount() : 0;
    }

    // ---- the effects

    private static ParticleEmitter burst() {
        ParticleEmitter emitter = emitter(4, LASTS);
        emitter.config.setLooping(false);
        emitter.config.emission.setEmissionRate(NumberFunction.constant(0));
        EmissionSetting.Burst burst = new EmissionSetting.Burst();
        burst.setCount(NumberFunction.constant(SPARKS));
        burst.cycles = 1;
        emitter.config.emission.getBursts().add(burst);
        return emitter;
    }

    /** {@code emitter} on for a while, over and over. */
    private static Timeline goingRound(ParticleEmitter emitter) {
        Track on = PhotonTrackTypes.ACTIVATOR.create().targetId(emitter.id());
        on.clips().add(new Clip(0, 10, 1));
        Timeline timeline = new Timeline();
        timeline.tracks().add(on);
        timeline.sections().add(new TimelineSection("round", 0).repeat(TimelineSection.FOREVER));
        return timeline;
    }

    private static ParticleEmitter loop() {
        ParticleEmitter emitter = emitter(10, LOOPED);
        emitter.config.setLooping(true);
        emitter.config.emission.setEmissionRate(NumberFunction.constant(1));
        return emitter;
    }

    private static ParticleEmitter emitter(int duration, int lifetime) {
        ParticleEmitter emitter = new ParticleEmitter();
        emitter.setName(EMITTER);
        emitter.config.setDuration(duration);
        emitter.config.setStartLifetime(NumberFunction.constant(lifetime));
        emitter.config.setStartSpeed(NumberFunction.constant(0));
        return emitter;
    }

    private static String id(String name) {
        return "es:" + name;
    }

    private static Path file(String name) {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/" + name + ".fx");
    }

    private static void reload() {
        FXHelper.invalidate(
                ALL.stream().map(fx -> ResourceLocation.parse(id(fx))).toList());
    }
}
