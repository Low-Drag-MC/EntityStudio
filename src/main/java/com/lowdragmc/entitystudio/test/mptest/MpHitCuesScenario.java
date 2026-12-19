package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.animation.Montages;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputActions;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A hit's cues over the network (doc 93): the driver wears the built-in player and a kit beside it, presses R, and
 * the swing strikes a vanilla pig in front of it.
 *
 * <ol>
 *   <li>The server deals the swing's damage, once: its copy of the body is posed for the window's length, though the
 *       built-in player's blueprint never poses on a server.</li>
 *   <li>The spark of the damage effect, set to play at the hit, plays on the pig on both clients, told where the blade
 *       met it, on its skin on the driver's side — a pig has no ability system, and its cues are sent all the
 *       same.</li>
 *   <li>The attack's own clang plays on the driver's body on both clients, at the same place.</li>
 *   <li>A lasting smoke on the pig: both clients play it going on. The watcher walks out of sight and its loop ends
 *       there; walks back and is told the loop again. As the smoke runs out, both play it coming off.</li>
 *   <li>The server plays none of it.</li>
 * </ol>
 *
 * <p>Needs no library: the built-in player is in the jar, and everything else is registered from Java on every
 * process ({@link #install}).
 */
@LDLRegister(
        name = "es_mp_hit_cues",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpHitCuesScenario implements MPScenario {

    private static final String HAND = "mainhand";
    private static final ResourceLocation KIT_PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "mp_hit_kit");
    private static final String SWING = "estest:mp_hit_swing";
    private static final String KEYS = "estest:mp_hit_keys";
    private static final String KIT = "estest:mp_hit_kit_set";
    private static final String STRIKE = "estest:mp_hit_strike";
    private static final String SMOKE = "estest:mp_hit_smoke";
    private static final GameplayTag SWING_INPUT = GameplayTag.of("input.estest.mp_hit_swing");
    private static final String SWING_KEY = "key.keyboard.r";
    private static final GameplayTag SPARK = GameplayTag.of("gameplaycue.mphit.spark");
    private static final GameplayTag CLANG = GameplayTag.of("gameplaycue.mphit.clang");
    private static final GameplayTag SMOKING = GameplayTag.of("gameplaycue.mphit.smoke");
    private static final float DAMAGE = 3f;
    /** Long enough for the watcher to walk out of sight and back while it is on. */
    private static final float SMOKE_SECONDS = 40f;

    private static final String PIG_NAME = "es_mp_hit_cues_pig";

    /** What this process heard, by cue tag: each event, where it played and whether it was told a place. */
    private static final Map<GameplayTag, List<Heard>> HEARD = new ConcurrentHashMap<>();

    /** One event as a notify heard it. */
    private record Heard(String event, String on, @Nullable Vec3 at) {

        @Override
        public String toString() {
            return event + " on " + on + (at == null ? "" : " at " + at);
        }
    }

    /** The server's: the pig, by id, and its health before the swing. */
    private static int pigId = -1;

    private static float pigBefore;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "attack", "cue", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("register the kit and listen, on the server", sc -> {
            install();
            listen();
        });
        s.allClients(
                "and on each client",
                b -> b.step("register and listen", ctx -> {
                    install();
                    listen();
                }));
        s.server("stand the watcher behind the driver, facing it", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("dress the driver: the built-in player, then the kit beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, ESMount.BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, HAND, KIT_PREFAB, "additive");
        });
        s.serverWaitUntil("the server gave the kit's swing to the body", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            return system != null && swing(system) != null;
        });
        s.server("a pig in front of the driver, standing still", sc -> {
            Pig pig = EntityType.PIG.create(sc.level());
            sc.check("a pig", pig != null);
            if (pig == null) {
                return;
            }
            pig.setNoAi(true);
            pig.setCustomName(Component.literal(PIG_NAME));
            var health = pig.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) {
                health.setBaseValue(100);
            }
            pig.setHealth(100f);
            pig.moveTo(EsMpStage.X, EsMpStage.Y, EsMpStage.Z + 1.2, 180f, 0f);
            sc.level().addFreshEntity(pig);
            pigId = pig.getId();
            pigBefore = pig.getHealth();
        });
        s.allClients("the pig reached every client", b -> b.timeoutMs(10_000)
                .waitUntil("it is here", ctx -> pig(ctx) != null));

        s.client(EsMpStage.DRIVER, "the driver swings", b -> b.step("behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil(
                        "its own ability system was told of the swing",
                        ctx -> self(ctx) != null
                                && AbilitySystems.of(self(ctx)) != null
                                && swing(AbilitySystems.of(self(ctx))) != null)
                .settleMs(150)
                .step("press R", ctx -> EsMpClient.hold(ctx, SWING_KEY))
                .step("let go", EsMpClient::release));

        s.serverWaitUntil("the pig took the blow", sc -> pigHealth(sc) < pigBefore);
        s.serverSettle(20);
        s.server(
                "⭐ the server dealt the swing's damage, once",
                sc -> sc.check(
                        "it lost " + DAMAGE + " (lost " + (pigBefore - pigHealth(sc)) + ")",
                        Math.abs(pigBefore - pigHealth(sc) - DAMAGE) < 1e-3f));

        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays the spark on the pig and the clang on the driver, at the hit", b -> b.timeoutMs(
                            10_000)
                    .settleMs(300)
                    .waitUntil(
                            "both arrived, and the smoke went on",
                            ctx -> !peek(SPARK).isEmpty()
                                    && !peek(CLANG).isEmpty()
                                    && peek(SMOKING).size() >= 2)
                    .check("⭐ the spark, once, on the pig itself, told where the blade met it", ctx -> {
                        ctx.log("spark " + peek(SPARK) + ", clang " + peek(CLANG) + ", smoke " + peek(SMOKING));
                        List<Heard> spark = peek(SPARK);
                        return spark.size() == 1
                                && spark.getFirst().event().equals("EXECUTED")
                                && spark.getFirst().on().equals("pig")
                                && onPigFacingDriver(ctx, spark.getFirst().at());
                    })
                    .check("⭐ the clang, once, on the driver's body, where the blade met the pig", ctx -> {
                        List<Heard> clang = peek(CLANG);
                        return clang.size() == 1
                                && clang.getFirst().event().equals("EXECUTED")
                                && clang.getFirst().on().equals("driver")
                                && onPigFacingDriver(ctx, clang.getFirst().at());
                    })
                    .check("⭐ the smoke went on, on the pig", ctx -> peek(SMOKING).subList(0, 2).stream()
                            .map(heard -> heard.event() + " on " + heard.on())
                            .toList()
                            .equals(List.of("ON_ACTIVE on pig", "WHILE_ACTIVE on pig"))));
        }

        s.server(
                "the watcher walks far off",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X + 400, EsMpStage.Z, 0f));
        s.client(EsMpStage.WATCHER, "the pig is gone from here, and its loop with it", b -> b.timeoutMs(25_000)
                .waitUntil("out of sight", ctx -> pig(ctx) == null)
                .check("⭐ the smoke's loop ended as it went", ctx -> {
                    ctx.log("smoke " + peek(SMOKING));
                    return peek(SMOKING).getLast().event().equals("end");
                }));
        s.server(
                "and back",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X, EsMpStage.Z - 6, 0f));
        s.client(EsMpStage.WATCHER, "is told the smoke again", b -> b.timeoutMs(25_000)
                .waitUntil("the pig is here again", ctx -> pig(ctx) != null)
                .timeoutMs(10_000)
                .settleMs(300)
                .waitUntil(
                        "the smoke arrived",
                        ctx -> !peek(SMOKING).getLast().event().equals("end"))
                .check("⭐ its loop, not its going on, which is long over", ctx -> {
                    ctx.log("smoke " + peek(SMOKING));
                    List<Heard> smoke = peek(SMOKING);
                    return smoke.size() == 4
                            && smoke.get(3).event().equals("WHILE_ACTIVE")
                            && smoke.get(3).on().equals("pig");
                }));

        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "plays the smoke coming off as it runs out", b -> b.timeoutMs(
                            (long) (SMOKE_SECONDS * 1000) + 10_000)
                    .settleMs(300)
                    .waitUntil(
                            "it came off",
                            ctx -> peek(SMOKING).getLast().event().equals("REMOVED"))
                    .check("⭐ off, once, and nothing left running on the pig", ctx -> {
                        ctx.log("smoke " + peek(SMOKING));
                        List<Heard> smoke = peek(SMOKING);
                        return smoke.stream()
                                                .filter(heard -> heard.event().equals("REMOVED"))
                                                .count()
                                        == 1
                                && GameplayCueManager.runningOn(pig(ctx)) == 0;
                    }));
        }
        s.server(
                "⭐ nothing played on the server",
                sc -> sc.check(
                        "not the spark, the clang or the smoke",
                        peek(SPARK).isEmpty()
                                && peek(CLANG).isEmpty()
                                && peek(SMOKING).isEmpty()));

        s.teardownAllClients("stop listening, give the keyboard and the camera back", b -> b.step(
                        "stop listening", ctx -> stopListening())
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("stop listening, take the pig away, undress the driver", sc -> {
            stopListening();
            if (pigId >= 0 && sc.level().getEntity(pigId) != null) {
                sc.level().getEntity(pigId).discard();
            }
            pigId = -1;
            EsMpStage.unmount(sc, HAND);
            EsMpStage.unmount(sc, ESMount.BODY);
            EsMpStage.creative(sc);
        });
    }

    /**
     * The kit: a swing on the body's upper half whose window is a sphere on the right hand, dealing a strike (its
     * spark set to play at the hit) and a lasting smoke, and a clang of its own; the swing's ability and key. The same
     * on every process, and again harmlessly.
     */
    static void install() {
        GameplayEffects.register(EffectDef.builder(STRIKE)
                .execution(DamageExecution.ID)
                .cue(EffectCue.atHit(GameplayTagContainer.of(SPARK)))
                .build());
        GameplayEffects.register(EffectDef.builder(SMOKE)
                .lasting(SMOKE_SECONDS)
                .cue(EffectCue.of(GameplayTagContainer.of(SMOKING)))
                .build());
        AttackNotify window = new AttackNotify("Swing");
        window.setSourceMode(AttackNotify.SourceMode.SHAPE);
        window.shape().shape.kind = EsShape.Kind.SPHERE;
        window.shape().shape.radius = 1.6f;
        window.shape().bone = BoneName.of("grip_r");
        window.actions()
                .effect(STRIKE)
                .setByCaller(DamageExecution.DAMAGE_CALLER, DAMAGE)
                .effect(SMOKE)
                .cue(CLANG);
        Montages.register(
                SWING,
                new Montage(
                        SWING,
                        Montage.DEFAULT_GROUP,
                        List.of(new MontageSlotTrack(
                                PlayerAnimLayers.SLOT_UPPER_BODY,
                                List.of(new MontageSegment(PlayerModelAssets.clipRef("swing_right"), 0f, 1f)))),
                        List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                        new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                        new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                        -1f,
                        true,
                        "",
                        0,
                        new NotifyEvent[] {NotifyEvent.state(1, 0.05f, 0.5f, 0, window)}));
        GameplayAbilities.register(SWING, AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                run.system().playMontage(run, SWING, 1f, "", 0f);
                run.end(false);
            }
        });
        InputActions.register(
                SWING, new InputActionDef().valueType(InputValueType.BOOL).inputTags(SWING_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(SWING)));
        InputContexts.register(KEYS, keys);
        AbilitySets.register(
                KIT,
                new AbilitySetDef(KIT, List.of(new AbilitySetDef.Entry(SWING, SWING_INPUT)), List.of(), List.of()));
        Prefabs.unregister(KIT_PREFAB);
        Prefabs.register(KIT_PREFAB, () -> {
            ESObject root = new ESObject("Kit");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(KIT));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            return root;
        });
    }

    // ---- listening ----

    /** Writes down every event on the pig or on the driver's body; a loop is one per target, as a looping notify is. */
    private static final class Listening implements GameplayCueNotify {
        private final GameplayTag tag;
        private final boolean instanced;

        Listening(GameplayTag tag, boolean instanced) {
            this.tag = tag;
            this.instanced = instanced;
        }

        private void heard(String event, String on, GameplayCueParameters parameters) {
            var at = parameters.location();
            heardOf(tag).add(new Heard(event, on, parameters.hasLocation() ? new Vec3(at.x, at.y, at.z) : null));
        }

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            PrefabInstance tree = target.tree();
            Entity host = tree == null ? null : tree.host();
            if (host != null && EsMpStage.DRIVER_NAME.equals(host.getName().getString())) {
                heard(event.name(), "driver", parameters);
            }
        }

        @Override
        public void handle(Entity target, GameplayCueEvent event, GameplayCueParameters parameters) {
            if (isPig(target)) {
                heard(event.name(), "pig", parameters);
            }
        }

        @Nullable
        @Override
        public Instance instantiate(Entity target) {
            if (!instanced || !isPig(target)) {
                return null;
            }
            return new Instance() {
                private boolean active;

                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
                    heard(event.name(), "pig", parameters);
                    active |= event == GameplayCueEvent.ON_ACTIVE || event == GameplayCueEvent.WHILE_ACTIVE;
                    return event == GameplayCueEvent.REMOVED || (event == GameplayCueEvent.EXECUTED && !active);
                }

                @Override
                public void end() {
                    heardOf(tag).add(new Heard("end", "pig", null));
                }
            };
        }
    }

    private static List<Heard> heardOf(GameplayTag tag) {
        return HEARD.computeIfAbsent(tag, t -> Collections.synchronizedList(new ArrayList<>()));
    }

    private static List<Heard> peek(GameplayTag tag) {
        List<Heard> list = heardOf(tag);
        synchronized (list) {
            return List.copyOf(list);
        }
    }

    private static void listen() {
        HEARD.clear();
        GameplayCueManager.register(SPARK, new Listening(SPARK, false));
        GameplayCueManager.register(CLANG, new Listening(CLANG, false));
        GameplayCueManager.register(SMOKING, new Listening(SMOKING, true));
    }

    private static void stopListening() {
        for (GameplayTag tag : List.of(SPARK, CLANG, SMOKING)) {
            GameplayCueManager.unregister(tag);
        }
    }

    // ---- looking ----

    private static boolean isPig(@Nullable Entity entity) {
        return entity instanceof Pig
                && entity.getCustomName() != null
                && PIG_NAME.equals(entity.getCustomName().getString());
    }

    /** The pig as this client has it, or null when it is not in this client's level at all. */
    @Nullable
    private static Entity pig(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            if (isPig(entity)) {
                return entity;
            }
        }
        return null;
    }

    /**
     * A place given, on the skin of the pig as this client has it and on the driver's side of it: where the blade met
     * it, also when the blade starts its window already touching the pig — not the pig's middle.
     */
    private static boolean onPigFacingDriver(TestContext ctx, @Nullable Vec3 at) {
        Entity pig = pig(ctx);
        Entity driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        if (at == null || pig == null || driver == null) {
            return false;
        }
        AABB box = pig.getBoundingBox();
        Vec3 middle = box.getCenter();
        Vec3 towardsDriver =
                driver.position().add(0, driver.getBbHeight() * 0.5, 0).subtract(middle);
        boolean onSkin = box.inflate(0.01).contains(at) && !box.deflate(0.01).contains(at);
        ctx.log("met at " + at + "; the pig " + box + "; on its skin " + onSkin + ", "
                + at.distanceTo(middle) + " from its middle, facing the driver by "
                + at.subtract(middle).dot(towardsDriver));
        return onSkin && at.distanceTo(middle) > 0.2 && at.subtract(middle).dot(towardsDriver) > 0;
    }

    private static float pigHealth(ServerContext sc) {
        return pigId >= 0 && sc.level().getEntity(pigId) instanceof Pig pig ? pig.getHealth() : Float.NaN;
    }

    @Nullable
    private static AbilitySpec swing(AbilitySystemComponent system) {
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(SWING)) {
                return spec;
            }
        }
        return null;
    }

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static Entity self(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }
}
