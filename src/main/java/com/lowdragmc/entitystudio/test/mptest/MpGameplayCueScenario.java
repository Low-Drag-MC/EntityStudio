package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Cues across the wire (doc 33 §29): the driver wears the GAS demo, a watcher stands beside; each process listens for
 * the cues on the driver's body.
 *
 * <ol>
 *   <li>The server puts a lasting effect on the driver: both clients play it going on, from the effect they are sent;
 *       given again, both play it again (sent, as Unreal multicasts a stack landing); run out, both play it coming
 *       off. An instant one is played once on each, by the multicast. The server plays nothing.</li>
 *   <li>The driver casts the arcane bolt, predicted: its own client plays the spend and the cooldown as it predicts
 *       them, and the server's answer plays neither again, nor takes the cooldown off when the prediction is let go;
 *       the watcher plays each once, from the server.</li>
 *   <li>The server puts an aura on the driver by itself and takes it off: both clients play it going on — the
 *       multicast's On Active and the list's While Active — and coming off, once.</li>
 *   <li>Under Mixed the watcher is sent no effect: it plays the glow from the minimal list, the driver from the effect
 *       it is sent, each once.</li>
 * </ol>
 *
 * <p>Seeded: the GAS demo is written by {@code es_gas} into the library this run is copied from.
 */
@LDLRegister(
        name = "es_mp_gameplay_cue",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpGameplayCueScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom("GasDemo"));
    private static final String MOUNT = "body";
    private static final GameplayTag GLOW = GameplayTag.of("gameplaycue.mpcue.glow");
    private static final GameplayTag FLASH = GameplayTag.of("gameplaycue.mpcue.flash");
    private static final GameplayTag AURA = GameplayTag.of("gameplaycue.mpcue.aura");
    private static final GameplayTag CAST = GameplayTag.of(GasExample.ARCANE_CAST_CUE);
    private static final GameplayTag COOLING = GameplayTag.of(GasExample.ARCANE_COOLING_CUE);
    private static final float GLOW_SECONDS = 4f;

    /** Registered from Java, so every process resolves them by name — a client's copy is made from its own. */
    private static EffectDef glow() {
        return GameplayEffects.register(EffectDef.builder("estest:mp_cue_glow")
                .lasting(GLOW_SECONDS)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .cue(EffectCue.of(GameplayTagContainer.of(GLOW)))
                .build());
    }

    private static EffectDef flash() {
        return GameplayEffects.register(EffectDef.builder("estest:mp_cue_flash")
                .cue(EffectCue.of(GameplayTagContainer.of(FLASH)))
                .build());
    }

    /** What this process heard on the driver's body, by cue tag. */
    private static final Map<GameplayTag, List<String>> HEARD = new ConcurrentHashMap<>();

    /** Writes down every event on a body steered by the driver — one instance per body, as a looping notify is. */
    private static final class Listening implements GameplayCueNotify {
        private final GameplayTag tag;

        Listening(GameplayTag tag) {
            this.tag = tag;
        }

        private boolean onDriver(ESObject target) {
            var tree = target.tree();
            Entity host = tree == null ? null : tree.host();
            return host != null && EsMpStage.DRIVER_NAME.equals(host.getName().getString());
        }

        /**
         * The event, marked when the body holds a prediction as it is played — what tells the caster's own playing of
         * the cast apart from the server's coming back.
         */
        private static String told(ESObject target, GameplayCueEvent event) {
            AbilitySystemComponent system = AbilitySystems.of(target);
            boolean predicting = system != null && system.active().stream().anyMatch(effect -> effect.isPredicted());
            return event.name() + (predicting ? " (predicted)" : "");
        }

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            if (onDriver(target)) {
                heard(tag).add(told(target, event));
            }
        }

        @Nullable
        @Override
        public Instance instantiate(ESObject target) {
            if (!onDriver(target)) {
                return null;
            }
            return new Instance() {
                private boolean active;

                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
                    heard(tag).add(told(target, event));
                    active |= event == GameplayCueEvent.ON_ACTIVE || event == GameplayCueEvent.WHILE_ACTIVE;
                    return event == GameplayCueEvent.REMOVED || (event == GameplayCueEvent.EXECUTED && !active);
                }

                @Override
                public void end() {}
            };
        }
    }

    private static List<String> heard(GameplayTag tag) {
        return HEARD.computeIfAbsent(tag, t -> Collections.synchronizedList(new ArrayList<>()));
    }

    private static List<String> take(GameplayTag tag) {
        List<String> list = heard(tag);
        synchronized (list) {
            List<String> taken = List.copyOf(list);
            list.clear();
            return taken;
        }
    }

    private static List<String> peek(GameplayTag tag) {
        List<String> list = heard(tag);
        synchronized (list) {
            return List.copyOf(list);
        }
    }

    /** In this process: the effects defined, the notifies listening, nothing heard yet. */
    private static void listen() {
        glow();
        flash();
        HEARD.clear();
        for (GameplayTag tag : List.of(GLOW, FLASH, AURA, CAST, COOLING)) {
            GameplayCueManager.register(tag, new Listening(tag));
        }
    }

    private static void stopListening() {
        for (GameplayTag tag : List.of(GLOW, FLASH, AURA, CAST, COOLING)) {
            GameplayCueManager.unregister(tag);
        }
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "replication", "prediction", "cue", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -4, 2, 90f));
        s.serverSettle(20);
        s.server("mount the GAS demo on the driver, and listen here", sc -> {
            listen();
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server's copy has the bolt", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null && arcane(system) != null;
        });
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "listen for the driver's cues", b -> b.timeoutMs(25_000)
                    .waitUntil("the driver's body has arrived here", ctx -> driver(ctx) != null)
                    .step("listen", ctx -> listen()));
        }

        // ---- 1: the server's effects ----
        s.server("a lasting glow and an instant flash on the driver", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("the glow goes on", system.applyEffectToSelf(glow()));
            sc.check("the flash lands", system.applyEffectToSelf(flash()));
        });
        // Each client reads its whole log and never clears it mid-way: the clients' steps run one after the other, and
        // by the second one's turn the glow may already have moved on.
        //
        // Every "once" below is read a while after the first arrived, so a second has had time to: the settle is the
        // idle after the step it precedes, so it hangs off the wait, not the check.
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays the glow going on and the flash once", b -> b.timeoutMs(10_000)
                    .settleMs(300)
                    .waitUntil(
                            "both arrived",
                            ctx -> peek(GLOW).size() >= 2 && !peek(FLASH).isEmpty())
                    .check("the glow went on in front of it", ctx -> {
                        ctx.log("glow " + peek(GLOW) + ", flash " + peek(FLASH));
                        return peek(GLOW).subList(0, 2).equals(List.of("ON_ACTIVE", "WHILE_ACTIVE"));
                    })
                    .check("the flash once", ctx -> peek(FLASH).equals(List.of("EXECUTED"))));
        }
        s.server(
                "the glow given again",
                sc -> sc.check("it lands", serverSystem(sc).applyEffectToSelf(glow())));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays it again, and then it runs out", b -> b.timeoutMs(
                            (long) (GLOW_SECONDS * 1000) + 10_000)
                    .settleMs(300)
                    .waitUntil("it ran out", ctx -> peek(GLOW).contains("REMOVED"))
                    .check("on, on again as it landed again, and off once", ctx -> {
                        ctx.log("glow " + peek(GLOW));
                        return take(GLOW)
                                .equals(List.of("ON_ACTIVE", "WHILE_ACTIVE", "ON_ACTIVE", "WHILE_ACTIVE", "REMOVED"));
                    })
                    .check(
                            "its loop gone",
                            ctx -> GameplayCueManager.runningOn(driver(ctx).owner()) == 0)
                    .check("the flash still once", ctx -> take(FLASH).equals(List.of("EXECUTED"))));
        }
        s.server("nothing played on the server", sc -> {
            sc.check(
                    "not the glow, not the flash",
                    peek(GLOW).isEmpty() && peek(FLASH).isEmpty());
        });

        // ---- 2: the bolt, predicted ----
        s.client(EsMpStage.DRIVER, "the driver casts the bolt", b -> b.timeoutMs(10_000)
                .waitUntil("its own copy has the bolt", ctx -> driver(ctx) != null && arcane(driver(ctx)) != null)
                .settleMs(120)
                .step("press J", ctx -> EsMpClient.hold(ctx, GasExample.ARCANE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil(
                        "the spend and the cooldown played",
                        ctx -> !peek(CAST).isEmpty() && peek(COOLING).size() >= 2)
                .timeoutMs(10_000)
                .settleMs(1_000)
                .waitUntil(
                        "the server's answer is in: nothing predicted is left",
                        ctx -> driver(ctx).active().stream().noneMatch(effect -> effect.isPredicted())
                                && driver(ctx).hasTag(GameplayTag.of(GasExample.ARCANE_COOLDOWN_TAG)))
                .check("⭐ the spend played once, as predicted — the server's did not play it again", ctx -> {
                    ctx.log("cast " + peek(CAST) + ", cooling " + peek(COOLING));
                    return peek(CAST).equals(List.of("EXECUTED (predicted)"));
                })
                .check(
                        "⭐ the cooldown went on once, as predicted, and letting the prediction go took nothing off",
                        ctx -> peek(COOLING).equals(List.of("ON_ACTIVE (predicted)", "WHILE_ACTIVE (predicted)"))));
        s.client(EsMpStage.WATCHER, "the watcher plays each once, from the server", b -> b.timeoutMs(10_000)
                .settleMs(500)
                .waitUntil(
                        "both arrived",
                        ctx -> !peek(CAST).isEmpty() && peek(COOLING).size() >= 2)
                .check("the spend once", ctx -> {
                    ctx.log("cast " + peek(CAST) + ", cooling " + peek(COOLING));
                    return peek(CAST).equals(List.of("EXECUTED"));
                })
                .check(
                        "the cooldown going on once",
                        ctx -> peek(COOLING).subList(0, 2).equals(List.of("ON_ACTIVE", "WHILE_ACTIVE"))
                                && !peek(COOLING)
                                        .subList(2, peek(COOLING).size())
                                        .contains("ON_ACTIVE")));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            List<String> expected = client.equals(EsMpStage.DRIVER)
                    ? List.of("ON_ACTIVE (predicted)", "WHILE_ACTIVE (predicted)", "REMOVED")
                    : List.of("ON_ACTIVE", "WHILE_ACTIVE", "REMOVED");
            s.client(client, "the cooldown comes off once", b -> b.timeoutMs(
                            (long) (GasExample.ARCANE_COOLDOWN_SECONDS * 1000) + 10_000)
                    .settleMs(300)
                    .waitUntil("it ran out", ctx -> peek(COOLING).size() >= 3)
                    .check("off, once", ctx -> {
                        ctx.log("cooling " + peek(COOLING));
                        return peek(COOLING).equals(expected);
                    }));
        }
        s.server(
                "the server played none of the bolt either",
                sc -> sc.check(
                        "not the spend, not the cooldown",
                        peek(CAST).isEmpty() && peek(COOLING).isEmpty()));

        // ---- 3: a cue put on by itself ----
        s.server("an aura put on the driver by itself", sc -> {
            serverSystem(sc).addGameplayCue(AURA, GameplayCueParameters.NONE);
            sc.check("the server holds it", serverSystem(sc).isGameplayCueActive(AURA));
        });
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays the aura going on", b -> b.timeoutMs(10_000)
                    .settleMs(300)
                    .waitUntil("it arrived", ctx -> peek(AURA).size() >= 2)
                    // the multicast's On Active and the list's While Active cross separately, in either order
                    .check("on, once each way", ctx -> {
                        ctx.log("aura " + peek(AURA));
                        return peek(AURA).size() == 2 && peek(AURA).containsAll(List.of("ON_ACTIVE", "WHILE_ACTIVE"));
                    })
                    .check("and the body holds it", ctx -> driver(ctx).isGameplayCueActive(AURA)));
        }
        s.server("the aura taken off", sc -> serverSystem(sc).removeGameplayCue(AURA));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays it coming off", b -> b.timeoutMs(10_000)
                    .settleMs(300)
                    .waitUntil("it came off", ctx -> peek(AURA).contains("REMOVED"))
                    .check("off, once", ctx -> {
                        ctx.log("aura " + peek(AURA));
                        return take(AURA).size() == 3;
                    })
                    .check(
                            "tag and loop gone",
                            ctx -> !driver(ctx).isGameplayCueActive(AURA)
                                    && GameplayCueManager.runningOn(driver(ctx).owner()) == 0));
        }

        // ---- 4: Mixed — the watcher is sent no effects, and sees their cues all the same ----
        s.server(
                "the driver's body goes Mixed", sc -> serverSystem(sc).setReplicationMode(EffectReplicationMode.MIXED));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(
                    client,
                    "and its copy here",
                    b -> b.step("Mixed", ctx -> driver(ctx).setReplicationMode(EffectReplicationMode.MIXED)));
        }
        s.server(
                "the glow on the driver, under Mixed",
                sc -> sc.check("it lands", serverSystem(sc).applyEffectToSelf(glow())));
        s.client(
                EsMpStage.WATCHER,
                "⭐ the watcher, sent no effect, plays its cue from the minimal list",
                b -> b.timeoutMs((long) (GLOW_SECONDS * 1000) + 10_000)
                        .settleMs(300)
                        .waitUntil("it went on and ran out", ctx -> peek(GLOW).contains("REMOVED"))
                        .check("sent no effect", ctx -> driver(ctx).active().isEmpty())
                        .check("on once each way, off once", ctx -> {
                            ctx.log("glow " + peek(GLOW));
                            List<String> glow = take(GLOW);
                            return glow.size() == 3
                                    && glow.subList(0, 2).containsAll(List.of("ON_ACTIVE", "WHILE_ACTIVE"))
                                    && glow.get(2).equals("REMOVED");
                        }));
        s.client(EsMpStage.DRIVER, "the driver plays it from the effect it is sent, once", b -> b.timeoutMs(
                        (long) (GLOW_SECONDS * 1000) + 10_000)
                .settleMs(300)
                .waitUntil("it ran out", ctx -> peek(GLOW).contains("REMOVED"))
                .check("on, off, and not again from the minimal list", ctx -> {
                    ctx.log("glow " + peek(GLOW));
                    return take(GLOW).equals(List.of("ON_ACTIVE", "WHILE_ACTIVE", "REMOVED"));
                }));
        s.server("back to Full", sc -> serverSystem(sc).setReplicationMode(EffectReplicationMode.FULL));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(
                    client,
                    "and here",
                    b -> b.step("Full", ctx -> driver(ctx).setReplicationMode(EffectReplicationMode.FULL)));
        }

        // in teardown, so a run that failed half-way leaves no notify registered for the scenarios after it
        s.teardownAllClients("stop listening", b -> b.step("stop listening", ctx -> stopListening()));
        s.teardownServer("take the demo off", sc -> {
            stopListening();
            EsMpStage.unmount(sc, MOUNT);
        });
    }

    /** The bolt's grant, found by what it is rather than by a name the library may have numbered. */
    @Nullable
    private static AbilitySpec arcane(AbilitySystemComponent system) {
        GameplayTag tag = GameplayTag.of(GasExample.ARCANE_TAG);
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().settings().assetTags().hasTag(tag)) {
                return spec;
            }
        }
        return null;
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(ServerContext sc) {
        var driver = sc.player(EsMpStage.DRIVER);
        return driver == null ? null : AbilitySystems.of(driver);
    }

    /**
     * The driver's ability system as this client holds it: its own on the driver's client, a copy on the watcher's.
     * Through {@link EsMpClient}: this class is loaded on the dedicated server too.
     */
    @Nullable
    private static AbilitySystemComponent driver(TestContext ctx) {
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return driver == null ? null : AbilitySystems.of(driver);
    }
}
