package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The cues of bodies with no ability system, over the network, where what they wear and where they are changes while
 * an effect is on (doc 93 §7).
 *
 * <ol>
 *   <li>A pig in a hat, and nothing else: its cue plays on the pig, not on the hat.</li>
 *   <li>A bare pig given two lasting effects whose cues one notify plays (its tag their parent's): the loop starts on
 *       the pig. It then puts on a body. The watcher walks out of sight and back and is told the loop again — on the
 *       pig, as before. The shorter effect runs out: the loop goes on, the other still holds a child of its tag. The
 *       longer runs out: the loop comes off, on both clients, and nothing is left running.</li>
 *   <li>The driver, wearing nothing, given a lasting effect: its loop plays on its own client. It goes to the nether,
 *       where its client makes it again, and the loop is told to the new one.</li>
 * </ol>
 *
 * <p>Needs no library: everything is registered from Java on every process ({@link #install}).
 */
@LDLRegister(
        name = "es_mp_plain_body_cues",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPlainBodyCuesScenario implements MPScenario {

    private static final ResourceLocation BODY_PREFAB =
            ResourceLocation.fromNamespaceAndPath("estest", "mp_plain_body");
    private static final ResourceLocation HAT_PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "mp_plain_hat");
    private static final String HAT = "hat";
    private static final String FIRE = "estest:mp_plain_fire";
    private static final String ICE = "estest:mp_plain_ice";
    private static final String MARKED = "estest:mp_plain_mark";
    private static final String GLOWING = "estest:mp_plain_glow";
    private static final GameplayTag EMBER = GameplayTag.of("gameplaycue.mpplain.ember");
    private static final GameplayTag EMBER_FIRE = GameplayTag.of("gameplaycue.mpplain.ember.fire");
    private static final GameplayTag EMBER_ICE = GameplayTag.of("gameplaycue.mpplain.ember.ice");
    private static final GameplayTag MARK = GameplayTag.of("gameplaycue.mpplain.mark");
    private static final GameplayTag GLOW = GameplayTag.of("gameplaycue.mpplain.glow");
    /** Long enough for the body to go on and the watcher to walk out of sight and back while both are on. */
    private static final float FIRE_SECONDS = 30f;

    private static final float ICE_SECONDS = 50f;
    /** Outlasting the scenario: taken off in the teardown. */
    private static final float LASTING_SECONDS = 600f;

    private static final String EMBER_PIG = "es_mp_plain_ember";
    private static final String HAT_PIG = "es_mp_plain_hat";

    /** What this process heard, by the notify's tag, in order: {@code "<event> on <entity|prefab>:<who>"}. */
    private static final Map<GameplayTag, List<String>> HEARD = new ConcurrentHashMap<>();

    /** The server's: the driver's mounts before the scenario took them off, put back in the teardown. */
    private static List<ESMount> driverWore = List.of();

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "cue", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("register and listen, on the server", sc -> {
            install();
            listen();
        });
        s.allClients(
                "and on each client",
                b -> b.step("register and listen", ctx -> {
                    install();
                    listen();
                }));
        s.server("stand the watcher behind the driver, take off what the driver wears", sc -> {
            EsMpStage.stand(sc, 0, -6, 0f);
            IESEntity driver = IESEntity.of(sc.player(EsMpStage.DRIVER));
            driverWore = List.copyOf(driver.esMounts());
            for (ESMount mount : driverWore) {
                driver.removeESMount(mount.id());
            }
            sc.log("the driver wore " + driverWore.stream().map(ESMount::id).toList());
        });
        s.serverWaitUntil(
                "the driver has no ability system", sc -> AbilitySystems.of(sc.player(EsMpStage.DRIVER)) == null);
        s.server("two pigs in front of the driver, standing still; one puts on a hat", sc -> {
            Pig ember = pig(sc, EMBER_PIG, EsMpStage.X + 2, EsMpStage.Z + 3);
            Pig hatted = pig(sc, HAT_PIG, EsMpStage.X - 2, EsMpStage.Z + 3);
            if (hatted != null) {
                IESEntity.of(hatted).addESMount(new ESMount(HAT, HAT_PREFAB, ESMountFlags.ADDITIVE));
            }
            sc.check("both pigs", ember != null && hatted != null);
        });
        s.allClients("the pigs reached every client, the hat on", b -> b.timeoutMs(15_000)
                .waitUntil(
                        "both here, the hat built",
                        ctx -> pig(ctx, EMBER_PIG) != null
                                && pig(ctx, HAT_PIG) != null
                                && IESEntity.of(pig(ctx, HAT_PIG)).esInstance(HAT) != null));

        s.server("a lasting mark on the hatted pig; fire and ice on the bare one", sc -> {
            sc.check("the mark landed", apply(pig(sc, HAT_PIG), MARKED));
            sc.check("the fire landed", apply(pig(sc, EMBER_PIG), FIRE));
            sc.check("the ice landed", apply(pig(sc, EMBER_PIG), ICE));
        });
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays the mark and the embers going on", b -> b.timeoutMs(10_000)
                    .waitUntil(
                            "both arrived",
                            ctx -> !peek(MARK).isEmpty() && peek(EMBER).size() >= 2)
                    .settleMs(300)
                    .check("⭐ the mark on the hatted pig itself, not on its hat", ctx -> {
                        ctx.log("mark " + peek(MARK));
                        return !peek(MARK).isEmpty()
                                && peek(MARK).stream().allMatch(heard -> heard.endsWith(" on entity:hat"));
                    })
                    .check("the embers' loop on the bare pig", ctx -> {
                        ctx.log("ember " + peek(EMBER));
                        return peek(EMBER).getFirst().equals("ON_ACTIVE on entity:ember")
                                && GameplayCueManager.runningOn(pig(ctx, EMBER_PIG)) == 1;
                    }));
        }

        s.server("the bare pig puts on a body", sc -> IESEntity.of(pig(sc, EMBER_PIG))
                .addESMount(new ESMount(ESMount.BODY, BODY_PREFAB, ESMountFlags.SKIN)));
        s.allClients("the body reached every client", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "built",
                        ctx -> pig(ctx, EMBER_PIG) != null
                                && IESEntity.of(pig(ctx, EMBER_PIG)).esInstance(ESMount.BODY) != null));

        s.server(
                "the watcher walks far off",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X + 400, EsMpStage.Z, 0f));
        s.client(EsMpStage.WATCHER, "the pig is gone from here, and its loop with it", b -> b.timeoutMs(25_000)
                .waitUntil("out of sight", ctx -> pig(ctx, EMBER_PIG) == null)
                .check("the embers' loop ended as it went", ctx -> {
                    ctx.log("ember " + peek(EMBER));
                    return peek(EMBER).getLast().equals("end on entity:ember");
                }));
        s.server(
                "and back",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X, EsMpStage.Z - 6, 0f));
        s.client(EsMpStage.WATCHER, "is told the loop again", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the pig is here again, in its body",
                        ctx -> pig(ctx, EMBER_PIG) != null
                                && IESEntity.of(pig(ctx, EMBER_PIG)).esInstance(ESMount.BODY) != null)
                .timeoutMs(10_000)
                .waitUntil("something arrived", ctx -> !peek(EMBER).getLast().startsWith("end "))
                .settleMs(300)
                .check("⭐ on the pig, as it was before it wore a body, and running", ctx -> {
                    ctx.log("ember " + peek(EMBER));
                    return peek(EMBER).getLast().equals("WHILE_ACTIVE on entity:ember")
                            && GameplayCueManager.runningOn(pig(ctx, EMBER_PIG)) == 1;
                }));
        s.server(
                "the fire was still on when the watcher got back",
                sc -> sc.check("fire on", holds(pig(sc, EMBER_PIG), FIRE)));

        s.timeoutMs((long) (FIRE_SECONDS * 1000) + 10_000)
                .serverWaitUntil("the fire ran out", sc -> !holds(pig(sc, EMBER_PIG), FIRE));
        s.server("the ice still on", sc -> sc.check("ice on", holds(pig(sc, EMBER_PIG), ICE)));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "the loop goes on while the ice holds", b -> b.settleMs(1000)
                    .check("⭐ not taken off, and still running", ctx -> {
                        ctx.log("ember " + peek(EMBER));
                        return peek(EMBER).stream().noneMatch(heard -> heard.startsWith("REMOVED"))
                                && GameplayCueManager.runningOn(pig(ctx, EMBER_PIG)) == 1;
                    }));
        }

        s.timeoutMs((long) ((ICE_SECONDS - FIRE_SECONDS) * 1000) + 10_000)
                .serverWaitUntil("the ice ran out", sc -> !holds(pig(sc, EMBER_PIG), ICE));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays the loop coming off as the ice runs out", b -> b.timeoutMs(10_000)
                    .waitUntil("it came off", ctx -> peek(EMBER).stream().anyMatch(h -> h.startsWith("REMOVED")))
                    .settleMs(300)
                    .check("⭐ off, once, on the pig, and nothing left running on it", ctx -> {
                        ctx.log("ember " + peek(EMBER));
                        List<String> removed = peek(EMBER).stream()
                                .filter(heard -> heard.startsWith("REMOVED"))
                                .toList();
                        return removed.equals(List.of("REMOVED on entity:ember"))
                                && GameplayCueManager.runningOn(pig(ctx, EMBER_PIG)) == 0;
                    }));
        }

        s.server("a lasting glow on the driver, who wears nothing", sc -> {
            sc.check("it has no ability system", AbilitySystems.of(sc.player(EsMpStage.DRIVER)) == null);
            sc.check("the glow landed", apply(sc.player(EsMpStage.DRIVER), GLOWING));
        });
        s.client(EsMpStage.DRIVER, "plays the glow on itself", b -> b.timeoutMs(10_000)
                .waitUntil("it arrived", ctx -> !peek(GLOW).isEmpty())
                .settleMs(300)
                .check("its loop, on itself", ctx -> {
                    ctx.log("glow " + peek(GLOW));
                    return peek(GLOW).getFirst().equals("ON_ACTIVE on entity:driver")
                            && GameplayCueManager.runningOn(self(ctx)) == 1;
                }));
        s.server("to the nether, on its roof", sc -> {
            ServerLevel nether = sc.server().getLevel(Level.NETHER);
            sc.player(EsMpStage.DRIVER).teleportTo(nether, EsMpStage.X, 128.0, EsMpStage.Z, 0f, 0f);
        });
        s.serverSettle(20);
        s.server(
                "the glow went with it",
                sc -> sc.check(
                        "in the nether, glowing",
                        sc.player(EsMpStage.DRIVER).level().dimension() == Level.NETHER
                                && holds(sc.player(EsMpStage.DRIVER), GLOWING)));
        s.client(EsMpStage.DRIVER, "its client made it again, in the nether", b -> b.timeoutMs(15_000)
                .waitUntil(
                        "there",
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == Level.NETHER
                                && self(ctx) != null)
                .settleMs(1500)
                .check("⭐ the old one's loop ended, and the new one was told it", ctx -> {
                    ctx.log("glow " + peek(GLOW));
                    List<String> glow = peek(GLOW);
                    int ended = glow.lastIndexOf("end on entity:driver");
                    return ended >= 0
                            && glow.subList(ended, glow.size()).contains("WHILE_ACTIVE on entity:driver")
                            && GameplayCueManager.runningOn(self(ctx)) == 1;
                }));

        s.teardownAllClients("stop listening", b -> b.step("stop listening", ctx -> stopListening()));
        s.teardownServer("stop listening, take the pigs and the glow away, dress the driver again", sc -> {
            stopListening();
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            PlainBodyTarget parked = PlainBodyEffects.of(driver);
            if (parked != null) {
                parked.removeMatching(EffectQuery.ofDefinition(GLOWING), null);
            }
            EsMpStage.resetDriver(sc);
            for (String name : List.of(EMBER_PIG, HAT_PIG)) {
                Pig pig = pig(sc, name);
                if (pig != null) {
                    pig.discard();
                }
            }
            IESEntity wearer = IESEntity.of(driver);
            for (ESMount mount : driverWore) {
                wearer.addESMount(mount);
            }
            driverWore = List.of();
            EsMpStage.creative(sc);
        });
    }

    /**
     * The effects, each one cue; the body and the hat, empty prefabs. The same on every process, and again harmlessly.
     */
    static void install() {
        GameplayEffects.register(EffectDef.builder(FIRE)
                .lasting(FIRE_SECONDS)
                .cue(EffectCue.of(GameplayTagContainer.of(EMBER_FIRE)))
                .build());
        GameplayEffects.register(EffectDef.builder(ICE)
                .lasting(ICE_SECONDS)
                .cue(EffectCue.of(GameplayTagContainer.of(EMBER_ICE)))
                .build());
        GameplayEffects.register(EffectDef.builder(MARKED)
                .lasting(LASTING_SECONDS)
                .cue(EffectCue.of(GameplayTagContainer.of(MARK)))
                .build());
        GameplayEffects.register(EffectDef.builder(GLOWING)
                .lasting(LASTING_SECONDS)
                .cue(EffectCue.of(GameplayTagContainer.of(GLOW)))
                .build());
        Prefabs.unregister(BODY_PREFAB);
        Prefabs.register(BODY_PREFAB, () -> new ESObject("PlainBody"));
        Prefabs.unregister(HAT_PREFAB);
        Prefabs.register(HAT_PREFAB, () -> new ESObject("Hat"));
    }

    // ---- listening ----

    /**
     * Writes down every event on one of the scenario's bodies, and where it played: on the entity, or on a prefab it
     * wears. An instanced one keeps a loop per entity, as a looping notify does.
     */
    private static final class Listening implements GameplayCueNotify {
        private final GameplayTag tag;
        private final boolean instanced;

        Listening(GameplayTag tag, boolean instanced) {
            this.tag = tag;
            this.instanced = instanced;
        }

        private void heard(String what) {
            heardOf(tag).add(what);
        }

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            PrefabInstance tree = target.tree();
            String who = who(tree == null ? null : tree.host());
            if (who != null) {
                heard(event.name() + " on prefab:" + target.name());
            }
        }

        @Override
        public void handle(Entity target, GameplayCueEvent event, GameplayCueParameters parameters) {
            String who = who(target);
            if (who != null) {
                heard(event.name() + " on entity:" + who);
            }
        }

        @Nullable
        @Override
        public Instance instantiate(Entity target) {
            String who = who(target);
            if (!instanced || who == null) {
                return null;
            }
            return new Instance() {
                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
                    heard(event.name() + " on entity:" + who);
                    return event == GameplayCueEvent.REMOVED;
                }

                @Override
                public void end() {
                    heard("end on entity:" + who);
                }
            };
        }
    }

    private static List<String> heardOf(GameplayTag tag) {
        return HEARD.computeIfAbsent(tag, t -> Collections.synchronizedList(new ArrayList<>()));
    }

    private static List<String> peek(GameplayTag tag) {
        List<String> list = heardOf(tag);
        synchronized (list) {
            return List.copyOf(list);
        }
    }

    private static void listen() {
        HEARD.clear();
        GameplayCueManager.register(EMBER, new Listening(EMBER, true));
        GameplayCueManager.register(MARK, new Listening(MARK, false));
        GameplayCueManager.register(GLOW, new Listening(GLOW, true));
    }

    private static void stopListening() {
        for (GameplayTag tag : List.of(EMBER, MARK, GLOW)) {
            GameplayCueManager.unregister(tag);
        }
    }

    // ---- the bodies ----

    /** Which of the scenario's bodies {@code entity} is, or null for any other. */
    @Nullable
    private static String who(@Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        if (entity instanceof Pig && entity.getCustomName() != null) {
            String name = entity.getCustomName().getString();
            return name.equals(EMBER_PIG) ? "ember" : name.equals(HAT_PIG) ? "hat" : null;
        }
        return entity instanceof Player player
                        && EsMpStage.DRIVER_NAME.equals(player.getGameProfile().getName())
                ? "driver"
                : null;
    }

    @Nullable
    private static Pig pig(ServerContext sc, String name, double x, double z) {
        Pig pig = EntityType.PIG.create(sc.level());
        if (pig == null) {
            return null;
        }
        pig.setNoAi(true);
        pig.setCustomName(Component.literal(name));
        pig.moveTo(x, EsMpStage.Y, z, 180f, 0f);
        sc.level().addFreshEntity(pig);
        return pig;
    }

    /** The server's pig by its name, or null. */
    @Nullable
    private static Pig pig(ServerContext sc, String name) {
        for (Entity entity : sc.level().getAllEntities()) {
            if (entity instanceof Pig pig
                    && pig.getCustomName() != null
                    && name.equals(pig.getCustomName().getString())) {
                return pig;
            }
        }
        return null;
    }

    /** The pig as this client has it, or null when it is not in this client's level at all. */
    @Nullable
    private static Entity pig(TestContext ctx, String name) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof Pig
                    && entity.getCustomName() != null
                    && name.equals(entity.getCustomName().getString())) {
                return entity;
            }
        }
        return null;
    }

    /** The driver as its own client has it. Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static Entity self(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    private static boolean apply(@Nullable Entity body, String effect) {
        EffectDef def = GameplayEffects.def(effect);
        return body != null && def != null && PlainBodyTarget.applyTo(body, null, EffectSpec.of(def), 0);
    }

    private static boolean holds(@Nullable Entity body, String effect) {
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        if (parked == null) {
            return false;
        }
        for (ActiveEffect active : parked.active()) {
            if (active.spec().def().id().equals(EffectDef.idOf(effect))) {
                return true;
            }
        }
        return false;
    }
}
