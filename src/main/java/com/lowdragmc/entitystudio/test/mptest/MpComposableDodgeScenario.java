package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputActions;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A dodge a prefab worn beside the built-in player brings, over the network (doc 76, doc 80 §11.20): a kit on a mount
 * of its own grants the ability and binds its key; the ability plays a montage whose root motion carries the body, and
 * the built-in player has no mover, so vanilla's movement is what moves it.
 *
 * <ol>
 *   <li>The driver's key starts the dodge, predicted: its own copy carries the body.</li>
 *   <li>Every tick of it the body goes on at the montage's pace — none stands still, none is pulled back by the
 *       server.</li>
 *   <li>The server and the watcher have the driver where it went, and the ability is over on both ends.</li>
 *   <li>Dodged again with the view turned past the body, and again walking sideways, it goes the same way from the
 *       view: vanilla's body angle, behind the view or turned toward the walk, does not steer it. The server and the
 *       watcher hold the body at that view while it goes.</li>
 *   <li>Dodged with the body turned a quarter left of the view first (doc 80 §11.20 二十二), it goes along the view, the
 *       view left where it looks: the server and the watcher hold the body there, the server facing it so in play, and
 *       once over every copy has it back at the view and lets it go.</li>
 * </ol>
 */
@LDLRegister(
        name = "es_mp_composable_dodge",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpComposableDodgeScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String KIT_MOUNT = "kit";
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "mp_dodge_kit");
    private static final String DODGE = "estest:mp_kit_dodge";
    private static final String KEYS = "estest:mp_kit_keys";
    private static final String ABILITIES = "estest:mp_kit_abilities";
    private static final GameplayTag DODGE_INPUT = GameplayTag.of("input.estest.mp_kit_dodge");
    private static final String DODGE_KEY = "key.keyboard.r";
    /** The same dodge with the body turned a quarter left of the view first, and let follow the view after. */
    private static final String TURNED = "estest:mp_kit_turned_dodge";

    private static final GameplayTag TURNED_INPUT = GameplayTag.of("input.estest.mp_kit_turned_dodge");
    private static final String TURNED_KEY = "key.keyboard.g";
    private static final String START = "es.mp.dodge.start";
    private static final String WATCHING = "es.mp.dodge.watching";
    private static final String VIEW = "es.mp.dodge.view";
    /** {@code EsMpFixtures}' attack played straight through: three seconds, two thirds of a block a second. */
    private static final double LUNGE = 2.0;

    private static final double PACE = LUNGE / 60;

    /** The driver's: where it is and whether its moves carry it, at the end of each tick. */
    private static final List<Sample> SAMPLES = new ArrayList<>();

    private static Vec3 serverStart = Vec3.ZERO;

    private record Sample(Vec3 at, boolean carried) {}

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "movement", "prediction")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures and the kit", sc -> {
            EsMpFixtures.install();
            install();
        });
        s.allClients(
                "and on each client",
                b -> b.step("write", ctx -> {
                    EsMpFixtures.install();
                    install();
                }));
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -1, 6, 180f));
        s.serverSettle(20);
        s.server("dress the driver: the built-in player, then the kit beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, KIT_MOUNT, KIT, "additive");
        });
        s.serverWaitUntil("⭐ the server gave the kit's dodge to the body's ability system", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            return system != null && dodge(system) != null;
        });
        s.server("note where the server has the driver", sc -> {
            serverStart = sc.player(EsMpStage.DRIVER).position();
            sc.check(
                    "and no mover of ours drives it",
                    ESEntityRuntime.drivingMover(sc.player(EsMpStage.DRIVER)) == null);
        });
        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b.step(
                        "look", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(20_000)
                .waitUntil(
                        "the driver's body is built here",
                        ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, BODY))
                .step("note where it is", ctx -> ctx.put(START, driver(ctx).position())));

        s.client(EsMpStage.DRIVER, "the driver dodges with the kit's key", b -> b.step(
                        "behind the shoulder: a body nobody draws is not animated", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil(
                        "its own ability system was told of the dodge",
                        ctx -> driver(ctx) != null
                                && AbilitySystems.of(driver(ctx)) != null
                                && dodge(AbilitySystems.of(driver(ctx))) != null)
                .timeoutMs(20_000)
                .waitUntil(
                        "its body has its blueprint",
                        ctx -> EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME)
                                                .instance()
                                        != null)
                .step("note where it is, and watch it every tick", ctx -> {
                    ctx.put(START, driver(ctx).position());
                    watch(ctx);
                })
                .settleMs(80)
                .step("press R", ctx -> EsMpClient.hold(ctx, DODGE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("⭐ the dodge carries its body", ctx -> carried(driver(ctx)))
                .timeoutMs(10_000)
                .waitUntil("⭐ and is over: nothing carries it", ctx -> !carried(driver(ctx)))
                .step("stop watching", MpComposableDodgeScenario::stopWatching)
                .check("⭐ it went the montage's length", ctx -> {
                    double went = horizontal(ctx.get(START), driver(ctx).position());
                    ctx.log("the driver went " + went + " blocks");
                    return Math.abs(went - LUNGE) < 0.3;
                })
                .check(
                        "⭐ every tick it was carried, it went on at the montage's pace: none stood still, none was"
                                + " pulled back",
                        ctx -> evenlyCarried(ctx, ctx.get(START), driver(ctx).position()))
                .check("⭐ to the right of the view it set off with: the lunge is the model's +x", ctx -> wentRight(ctx))
                .timeoutMs(5_000)
                .waitUntil(
                        "⭐ the dodge ended here",
                        ctx -> dodge(AbilitySystems.of(driver(ctx))) != null
                                && !dodge(AbilitySystems.of(driver(ctx))).isActive()));

        s.serverSettle(10);
        s.server("⭐ the server has the driver where it went", sc -> {
            double went = horizontal(serverStart, sc.player(EsMpStage.DRIVER).position());
            sc.log("the server's copy went " + went + " blocks");
            sc.check("the dodge's length", Math.abs(went - LUNGE) < 0.3);
            sc.check(
                    "nothing carries the server's copy",
                    IESEntity.of(sc.player(EsMpStage.DRIVER)).esLayeredMoves() == null);
            sc.check(
                    "⭐ and the dodge ended here too",
                    !dodge(AbilitySystems.of(sc.player(EsMpStage.DRIVER))).isActive());
        });
        s.client(EsMpStage.WATCHER, "the watcher saw it go", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ the dodge's length here", ctx -> {
                    double went = horizontal(ctx.get(START), driver(ctx).position());
                    ctx.log("the watcher has it " + went + " blocks on");
                    return Math.abs(went - LUNGE) < 0.3;
                }));

        // The body's angle and the view are two numbers. Standing, vanilla keeps the body 50 degrees behind a view
        // turned further; walking sideways, it turns the body 50 degrees toward the walk. A dodge goes the way the
        // view looks all the same, and the body is turned to it.
        s.client(EsMpStage.DRIVER, "the driver dodges again with the view turned away from the body", b -> b.step(
                        "turn the view 70 degrees, standing", ctx -> EsMpClient.turnViewBy(ctx, 70f))
                .timeoutMs(3_000)
                .waitUntil(
                        "vanilla leaves the body behind the view",
                        ctx -> Math.abs(Mth.wrapDegrees(driver(ctx).getYRot() - driver(ctx).yBodyRot)) > 30f)
                .step("watch it", MpComposableDodgeScenario::watch)
                .step("press R", ctx -> EsMpClient.hold(ctx, DODGE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("⭐ the dodge carries its body", ctx -> carried(driver(ctx)))
                .check(
                        "⭐ turned to the view",
                        ctx -> Math.abs(Mth.wrapDegrees(driver(ctx).getYRot() - driver(ctx).yBodyRot)) < 1f));
        heldAtTheViewEverywhere(s, "the view turned away");
        s.client(EsMpStage.DRIVER, "the view turned away: the dodge goes on", b -> over(b).check(
                        "⭐ to the right of the view, not of the body", ctx -> wentRight(ctx)));
        s.client(EsMpStage.DRIVER, "and once more walking sideways", b -> b.step("hold A", EsMpClient::holdLeft)
                .timeoutMs(3_000)
                .waitUntil(
                        "vanilla turns the body toward the walk",
                        ctx -> Math.abs(Mth.wrapDegrees(driver(ctx).getYRot() - driver(ctx).yBodyRot)) > 30f)
                .step("watch it", MpComposableDodgeScenario::watch)
                .step("press R as well", ctx -> EsMpClient.hold(ctx, DODGE_KEY))
                .timeoutMs(10_000)
                .waitUntil("⭐ the dodge carries its body", ctx -> carried(driver(ctx)))
                .step("let go of both", EsMpClient::release));
        heldAtTheViewEverywhere(s, "walking sideways");
        s.client(EsMpStage.DRIVER, "walking sideways: the dodge goes on", b -> over(b).check(
                        "⭐ to the right of the view, not of the walk", ctx -> wentRight(ctx)));

        // The body turned its own way, the view left where it looks: a quarter left of the view, so the lunge to the
        // body's right goes along the view.
        s.client(EsMpStage.DRIVER, "the driver dodges with its body turned a quarter left", b -> b.step(
                        "watch it", MpComposableDodgeScenario::watch)
                .step("press G", ctx -> EsMpClient.hold(ctx, TURNED_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("⭐ the dodge carries its body", ctx -> carried(driver(ctx)))
                .check("⭐ the body a quarter left of the view, and the view where it was", ctx -> {
                    Player driver = driver(ctx);
                    return Math.abs(Mth.wrapDegrees(driver.yBodyRot - driver.getYRot() + 90f)) < 1f
                            && Math.abs(Mth.wrapDegrees(driver.getYRot() - ctx.<Float>get(VIEW))) < 0.01f;
                }));
        s.serverWaitUntil(
                "turned: ⭐ the server holds the driver's body a quarter left, and faces it so in play", sc -> {
                    Player driver = sc.player(EsMpStage.DRIVER);
                    float held = IESEntity.of(driver).esRootMotionYaw();
                    return !Float.isNaN(held)
                            && Math.abs(Mth.wrapDegrees(held - driver.getYRot() + 90f)) < 1f
                            && Math.abs(Mth.wrapDegrees(BodyFacing.actorYaw(driver) - held)) < 0.01f;
                });
        s.client(EsMpStage.WATCHER, "turned: the watcher", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ has the driver's body a quarter left of its view", ctx -> {
                    Player driver = driver(ctx);
                    return driver != null && Math.abs(Mth.wrapDegrees(driver.yBodyRot - driver.getYRot() + 90f)) < 2f;
                }));
        s.client(EsMpStage.DRIVER, "turned: the dodge goes on", b -> over(b, TURNED)
                .check("⭐ to the right of the body: along the view", ctx -> went(ctx, 0f))
                .timeoutMs(3_000)
                .waitUntil(
                        "⭐ over, the body comes round to the view and is let go",
                        ctx -> Float.isNaN(IESEntity.of(driver(ctx)).esRootMotionYaw())
                                && Math.abs(Mth.wrapDegrees(driver(ctx).yBodyRot
                                                - driver(ctx).getYRot()))
                                        < 0.5f));
        s.serverWaitUntil("turned: ⭐ the server lets go of the driver's body and faces it at the view in play", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            return Float.isNaN(IESEntity.of(driver).esRootMotionYaw())
                    && Math.abs(Mth.wrapDegrees(BodyFacing.actorYaw(driver) - driver.getYRot())) < 0.01f;
        });
        s.client(EsMpStage.WATCHER, "turned, over: the watcher", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ has the driver's body back at its view", ctx -> {
                    Player driver = driver(ctx);
                    return driver != null && Math.abs(Mth.wrapDegrees(driver.yBodyRot - driver.getYRot())) < 2f;
                }));

        s.teardownClient(
                EsMpStage.DRIVER,
                "give the keyboard back and stop watching",
                b -> b.step("release", ctx -> {
                    EsMpClient.release(ctx);
                    stopWatching(ctx);
                }));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, KIT_MOUNT);
            EsMpStage.unmount(sc, BODY);
        });
    }

    /**
     * While the dodge holds the driver's body, the server and the watcher have it at the view the driver set off with:
     * the facing the driver publishes, not vanilla's body angle on either of them.
     */
    private static void heldAtTheViewEverywhere(MPScenarioBuilder s, String label) {
        s.serverWaitUntil(label + ": ⭐ the server holds the driver's body at its view", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            float held = IESEntity.of(driver).esRootMotionYaw();
            return !Float.isNaN(held) && Math.abs(Mth.wrapDegrees(held - driver.getYRot())) < 1f;
        });
        s.client(EsMpStage.WATCHER, label + ": the watcher", b -> b.timeoutMs(5_000)
                .waitUntil("⭐ has the driver's body turned to its view", ctx -> {
                    Player driver = driver(ctx);
                    return driver != null && Math.abs(Mth.wrapDegrees(driver.yBodyRot - driver.getYRot())) < 2f;
                }));
    }

    /** The driver's dodge carried to its end, the samples stopped, and the ability over. */
    private static ScenarioBuilder over(ScenarioBuilder b) {
        return over(b, DODGE);
    }

    private static ScenarioBuilder over(ScenarioBuilder b, String ability) {
        return b.timeoutMs(10_000)
                .waitUntil("and is over", ctx -> !carried(driver(ctx)))
                .step("stop watching", MpComposableDodgeScenario::stopWatching)
                .timeoutMs(5_000)
                .waitUntil(
                        "the dodge ended here",
                        ctx -> ability(AbilitySystems.of(driver(ctx)), ability) != null
                                && !ability(AbilitySystems.of(driver(ctx)), ability)
                                        .isActive());
    }

    /** The kit: the dodges, their keys, and the prefab granting them. The same on every process. */
    static void install() {
        GameplayAbilities.register(DODGE, AbilitySettings.NONE, () -> MpComposableDodgeScenario::lunge);
        GameplayAbilities.register(TURNED, AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                Entity body = run.getAvatarActorFromActorInfo();
                if (body != null) {
                    // the server's half turns nothing: the driver's client says where its body faces
                    BodyFacing.setFollowsView(body, false);
                    BodyFacing.setActorYaw(body, body.getYRot() - 90f);
                }
                lunge(run);
            }

            @Override
            public void onEnd(AbilityActivation run, boolean cancelled) {
                if (run.getAvatarActorFromActorInfo() != null) {
                    BodyFacing.setFollowsView(run.getAvatarActorFromActorInfo(), true);
                }
            }
        });
        InputActions.register(
                DODGE, new InputActionDef().valueType(InputValueType.BOOL).inputTags(DODGE_INPUT));
        InputActions.register(
                TURNED, new InputActionDef().valueType(InputValueType.BOOL).inputTags(TURNED_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(DODGE_KEY), new InputMappingDef(DODGE)));
        keys.bind(new InputBinding(KeySpec.raw(TURNED_KEY), new InputMappingDef(TURNED)));
        InputContexts.register(KEYS, keys);
        AbilitySets.register(
                ABILITIES,
                new AbilitySetDef(
                        ABILITIES,
                        List.of(
                                new AbilitySetDef.Entry(DODGE, DODGE_INPUT),
                                new AbilitySetDef.Entry(TURNED, TURNED_INPUT)),
                        List.of(),
                        List.of()));
        Prefabs.unregister(KIT);
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("Kit");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(ABILITIES));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            return root;
        });
    }

    /** {@code EsMpFixtures}' attack, its root motion carrying the body, the ability over with it. */
    private static void lunge(AbilityActivation run) {
        PlayMontageAndWaitTask montage = PlayMontageAndWaitTask.playMontageAndWait(
                run,
                "",
                EsMpFixtures.attackMontageRef(),
                1f,
                "",
                true,
                0f,
                false,
                run.system().owner(),
                true,
                0,
                MoveMixMode.OVERRIDE_ALL,
                RootMotionTurn.MOVER_SETTING);
        montage.onCompleted.add(event -> run.end(false));
        montage.onInterrupted.add(event -> run.end(true));
        montage.onCancelled.add(event -> run.end(true));
        run.beginTask(montage);
    }

    /** The steps of the ticks the dodge carried the body, signed along the way it went; the last, cut short, aside. */
    private static boolean evenlyCarried(TestContext ctx, Vec3 from, Vec3 to) {
        Vec3 way = to.subtract(from);
        List<Double> steps = new ArrayList<>();
        for (int i = 1; i < SAMPLES.size(); i++) {
            Sample before = SAMPLES.get(i - 1);
            Sample after = SAMPLES.get(i);
            if (before.carried() && after.carried()) {
                Vec3 step = after.at().subtract(before.at());
                steps.add(Math.signum(step.x * way.x + step.z * way.z) * Math.hypot(step.x, step.z));
            }
        }
        ctx.log("carried " + steps.size() + " ticks, a step's pace " + String.format(Locale.ROOT, "%.4f", PACE) + ": "
                + steps.stream()
                        .map(step -> String.format(Locale.ROOT, "%.4f", step))
                        .collect(Collectors.joining(" ")));
        if (steps.size() < 50) {
            return false;
        }
        for (double step : steps.subList(0, steps.size() - 1)) {
            if (step < PACE * 0.5 || step > PACE * 1.5) {
                return false;
            }
        }
        return true;
    }

    private static Sample sample(TestContext ctx) {
        Player self = driver(ctx);
        return self == null ? new Sample(Vec3.ZERO, false) : new Sample(self.position(), carried(self));
    }

    /** Records the driver every tick from now, and the view it has. */
    private static void watch(TestContext ctx) {
        ctx.put(VIEW, driver(ctx).getYRot());
        SAMPLES.clear();
        ctx.put(WATCHING, EsMpClient.everyTick(ctx, MpComposableDodgeScenario::sample, SAMPLES));
    }

    /** Whether the ticks the dodge carried the body went a quarter turn right of the view watched from. */
    private static boolean wentRight(TestContext ctx) {
        return went(ctx, 90f);
    }

    /** Whether the ticks the dodge carried the body went {@code fromView} degrees off the view watched from. */
    private static boolean went(TestContext ctx, float fromView) {
        Sample first = null;
        Sample last = null;
        for (Sample sample : SAMPLES) {
            if (sample.carried()) {
                first = first == null ? sample : first;
                last = sample;
            }
        }
        if (first == null || first == last) {
            return false;
        }
        Vec3 way = last.at().subtract(first.at());
        float went = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-way.x, way.z)) - ctx.<Float>get(VIEW));
        ctx.log("carried " + String.format(Locale.ROOT, "%.1f", went) + " degrees from the view");
        return Math.abs(Mth.wrapDegrees(went - fromView)) < 5f;
    }

    private static void stopWatching(TestContext ctx) {
        if (ctx.state().remove(WATCHING) instanceof Runnable watching) {
            watching.run();
        }
    }

    private static boolean carried(@Nullable Entity entity) {
        return entity != null && IESEntity.of(entity).esLayeredMoves() != null;
    }

    @Nullable
    private static AbilitySpec dodge(@Nullable AbilitySystemComponent system) {
        return ability(system, DODGE);
    }

    @Nullable
    private static AbilitySpec ability(@Nullable AbilitySystemComponent system, String id) {
        if (system == null) {
            return null;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(id)) {
                return spec;
            }
        }
        return null;
    }

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static Player driver(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    private static double horizontal(Vec3 from, Vec3 to) {
        return Math.hypot(to.x - from.x, to.z - from.z);
    }
}
