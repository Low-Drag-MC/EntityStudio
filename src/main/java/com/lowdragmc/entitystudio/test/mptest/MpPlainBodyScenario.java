package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Bodies with no ability system across the wire (doc 87 §26): a vanilla pig between two players, and the driver as they
 * are, wearing nothing.
 *
 * <ol>
 *   <li>A curse on the pig: both clients play its cue going on and hold its tag; an instant hit plays once on each, told
 *       the critical hit its formula rolled. The server plays nothing.</li>
 *   <li>The watcher walks out of sight and comes back: their new copy of the pig hears it While Active, and holds the
 *       tag.</li>
 *   <li>The GAS demo mounted on the pig brings it an ability system: the cue and the tag come off on both.</li>
 *   <li>A curse on the driver: they hear their own, as the watcher does; stunned, their own client knows to stop walking;
 *       and they still hold the curse in another dimension, where their client made them anew.</li>
 * </ol>
 *
 * <p>Seeded: the GAS demo is written by {@code es_gas} into the library this run is copied from.
 */
@LDLRegister(
        name = "es_mp_plain_body",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPlainBodyScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom("GasDemo"));
    private static final String PIG = "es.mp.plain_body.pig";
    /** How a client tells it: what the server puts by does not reach one. */
    private static final String PIG_NAME = "mp_plain_pig";

    private static final GameplayTag LOOP = GameplayTag.of("gameplaycue.mppb.loop");
    private static final GameplayTag FLASH = GameplayTag.of("gameplaycue.mppb.flash");
    private static final GameplayTag STATE = GameplayTag.of("state.mppb.cursed");
    private static final String CURSE = "estest:mp_pb_curse";

    private static final List<String> BOTH = List.of(EsMpStage.DRIVER, EsMpStage.WATCHER);

    /** What this process heard: the cue, the event, and whether it was told a critical hit. */
    private static final List<String> HEARD = Collections.synchronizedList(new ArrayList<>());

    private static EffectDef curse() {
        return GameplayEffects.register(EffectDef.builder(CURSE)
                .lasting(600f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(STATE)))
                .cue(EffectCue.of(GameplayTagContainer.of(LOOP)))
                .build());
    }

    private static EffectDef flash() {
        Executions.register(
                "estest:mp_pb_flash", (context, output) -> output.addAssetTag(EsGameplayTags.EFFECT_CRITICAL));
        return GameplayEffects.register(EffectDef.builder("estest:mp_pb_flash")
                .execution("estest:mp_pb_flash")
                .requireModifierSuccessToTriggerCues(false)
                .cue(EffectCue.of(GameplayTagContainer.of(FLASH)))
                .build());
    }

    private record Listening(String name) implements GameplayCueNotify {

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            boolean critical = parameters.aggregatedSourceTags().hasTagExact(EsGameplayTags.EFFECT_CRITICAL);
            HEARD.add(name + " " + event.name() + (critical ? " critical" : ""));
        }
    }

    private static List<String> heard() {
        synchronized (HEARD) {
            return List.copyOf(HEARD);
        }
    }

    private static List<String> take() {
        synchronized (HEARD) {
            List<String> taken = List.copyOf(HEARD);
            HEARD.clear();
            return taken;
        }
    }

    private static void listen() {
        HEARD.clear();
        GameplayCueManager.register(LOOP, new Listening("loop"));
        GameplayCueManager.register(FLASH, new Listening("flash"));
    }

    private static void stopListening() {
        GameplayCueManager.unregister(LOOP);
        GameplayCueManager.unregister(FLASH);
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "replication", "cue", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the watcher off to the side, the driver wearing nothing", sc -> {
            listen();
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.stand(sc, -4, 2, 90f);
        });
        s.allClients("listen", b -> b.step("listen", ctx -> listen()));
        s.serverSettle(20);
        s.server("a pig between them", sc -> {
            Pig pig = EntityType.PIG.create(sc.server().overworld());
            pig.moveTo(EsMpStage.X - 2, EsMpStage.Y, EsMpStage.Z + 4, 0f, 0f);
            pig.setNoAi(true);
            pig.setSilent(true);
            pig.setPersistenceRequired();
            pig.setCustomName(Component.literal(PIG_NAME));
            sc.server().overworld().addFreshEntity(pig);
            sc.put(PIG, pig.getId());
        });
        s.serverSettle(10);

        // ---- 1: on, and hit ----
        s.server("the pig cursed, and hit", sc -> {
            sc.check("the curse lands", PlainBodyTarget.applyTo(pig(sc), null, EffectSpec.of(curse()), 0));
            sc.check("the hit lands", PlainBodyTarget.applyTo(pig(sc), null, EffectSpec.of(flash()), 0));
        });
        for (String client : BOTH) {
            s.client(client, "hears both", b -> b.timeoutMs(10_000)
                    .settleMs(300)
                    .waitUntil("they arrived", ctx -> heard().size() >= 3)
                    .check("⭐ on once, and the critical hit once", ctx -> {
                        List<String> heard = take();
                        ctx.log("heard " + heard);
                        return heard.equals(List.of("loop ON_ACTIVE", "loop WHILE_ACTIVE", "flash EXECUTED critical"));
                    })
                    .check("⭐ and holds the tag", ctx -> held(pigHere(ctx)) && BodyTags.has(pigHere(ctx), LOOP)));
        }
        s.server("nothing played on the server", sc -> sc.check("nothing heard", heard().isEmpty()));

        // ---- 2: seen again ----
        s.server(
                "the watcher far away",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X + 400, EsMpStage.Z));
        s.client(EsMpStage.WATCHER, "loses sight of it", b -> b.timeoutMs(20_000)
                .waitUntil("the pig is not here", ctx -> pigHere(ctx) == null)
                .step("forget what was heard", ctx -> take()));
        s.server(
                "and back",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X - 4, EsMpStage.Z + 2, 90f));
        s.client(EsMpStage.WATCHER, "sees it again", b -> b.timeoutMs(20_000)
                .settleMs(300)
                .waitUntil("the pig is here, and its cue", ctx -> pigHere(ctx) != null && !heard().isEmpty())
                .check("⭐ on already", ctx -> {
                    List<String> heard = take();
                    ctx.log("heard " + heard);
                    return heard.equals(List.of("loop WHILE_ACTIVE"));
                })
                .check("⭐ and holds the tag", ctx -> held(pigHere(ctx))));
        s.client(
                EsMpStage.DRIVER,
                "who never looked away, hears nothing",
                b -> b.check("nothing", ctx -> take().isEmpty()));

        // ---- 3: an ability system arrives ----
        s.server(
                "the GAS demo on the pig",
                sc -> EsMpStage.command(sc, "es mount " + pig(sc).getStringUUID() + " body " + PREFAB + " replace"));
        s.serverWaitUntil("it has a system", sc -> AbilitySystems.of(pig(sc)) != null);
        s.server("what was parked is gone", sc -> sc.check("gone", PlainBodyEffects.of(pig(sc)) == null));
        for (String client : BOTH) {
            s.client(client, "hears it come off", b -> b.timeoutMs(20_000)
                    .settleMs(300)
                    .waitUntil(
                            "its system is here, and the cue off",
                            ctx -> AbilitySystems.of(pigHere(ctx)) != null && heard().contains("loop REMOVED"))
                    .check("⭐ off for good, whatever it was moved to on the way", ctx -> {
                        List<String> heard = take();
                        ctx.log("heard " + heard);
                        return heard.getLast().equals("loop REMOVED") && !heard.contains("loop ON_ACTIVE");
                    })
                    .check("⭐ the tag gone", ctx -> !held(pigHere(ctx))));
        }

        // ---- 4: a player wearing nothing ----
        s.server(
                "the driver cursed",
                sc -> sc.check(
                        "it lands",
                        PlainBodyTarget.applyTo(sc.player(EsMpStage.DRIVER), null, EffectSpec.of(curse()), 0)));
        for (String client : BOTH) {
            s.client(client, "hears the driver's", b -> b.timeoutMs(10_000)
                    .settleMs(300)
                    .waitUntil("it arrived", ctx -> heard().size() >= 2)
                    .check("⭐ on, once", ctx -> take().equals(List.of("loop ON_ACTIVE", "loop WHILE_ACTIVE")))
                    .check("⭐ and the tag", ctx -> held(EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME))));
        }
        s.server(
                "and stunned",
                sc -> sc.check(
                        "it lands",
                        PlainBodyTarget.applyTo(
                                sc.player(EsMpStage.DRIVER),
                                null,
                                EffectSpec.of(GameplayEffects.def(StandardEffects.STUN))
                                        .setByCaller(EsGameplayTags.DATA_DURATION, 60f),
                                0)));
        s.client(EsMpStage.DRIVER, "stops walking on their own client", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ it knows", ctx -> VanillaActions.movementStopped(EsMpClient.self(ctx))));
        s.server("the stun off", sc -> PlainBodyEffects.of(sc.player(EsMpStage.DRIVER))
                .removeMatching(EffectQuery.ofDefinition(StandardEffects.STUN), null));
        s.client(EsMpStage.DRIVER, "walks again", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ it knows", ctx -> !VanillaActions.movementStopped(EsMpClient.self(ctx)))
                .check("⭐ the curse still on", ctx -> held(EsMpClient.self(ctx)))
                .step("forget what was heard", ctx -> take()));
        s.server("the driver to the nether", sc -> sc.player(EsMpStage.DRIVER)
                .teleportTo(sc.server().getLevel(Level.NETHER), EsMpStage.X, 128.0, EsMpStage.Z, 0f, 0f));
        s.client(EsMpStage.DRIVER, "made anew there", b -> b.timeoutMs(20_000)
                .settleMs(300)
                .waitUntil("there, and told", ctx -> EsMpClient.isIn(ctx, Level.NETHER) && !heard().isEmpty())
                .check("⭐ on already", ctx -> {
                    List<String> heard = take();
                    ctx.log("heard " + heard);
                    return heard.equals(List.of("loop WHILE_ACTIVE"));
                })
                .check("⭐ and still the tag", ctx -> held(EsMpClient.self(ctx))));
        s.server("cured there", sc -> PlainBodyEffects.of(sc.player(EsMpStage.DRIVER))
                .removeMatching(EffectQuery.ofDefinition(CURSE), null));
        s.client(EsMpStage.DRIVER, "off", b -> b.timeoutMs(10_000)
                .settleMs(300)
                .waitUntil("it came off", ctx -> !heard().isEmpty())
                .check("⭐ once", ctx -> take().equals(List.of("loop REMOVED")))
                .check("⭐ the tag gone", ctx -> !held(EsMpClient.self(ctx))));

        s.teardownAllClients("stop listening", b -> b.step("stop listening", ctx -> stopListening()));
        s.teardownServer("the pig gone, the driver back", sc -> {
            stopListening();
            Pig pig = pig(sc);
            if (pig != null) {
                pig.discard();
            }
            PlainBodyTarget parked = PlainBodyEffects.of(sc.player(EsMpStage.DRIVER));
            if (parked != null) {
                parked.removeMatching(EffectQuery.ofDefinition(CURSE), null);
            }
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    private static boolean held(@Nullable Entity body) {
        return body != null && BodyTags.has(body, STATE);
    }

    @Nullable
    private static Pig pig(ServerContext sc) {
        Integer id = sc.get(PIG);
        return id == null || !(sc.server().overworld().getEntity(id) instanceof Pig pig) ? null : pig;
    }

    /** The pig as this client has it. */
    @Nullable
    private static Entity pigHere(TestContext ctx) {
        return EsMpClient.entityNamed(ctx, PIG_NAME);
    }
}
