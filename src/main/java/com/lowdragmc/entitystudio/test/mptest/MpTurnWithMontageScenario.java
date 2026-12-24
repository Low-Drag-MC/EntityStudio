package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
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
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A move that turns the body as it starts, over the network (doc 94, gaps 14 and 15): the built-in player, set to face
 * its walk and turning at its rate, dashes with a montage whose ability first turns the body to the direction held.
 *
 * <ol>
 *   <li>D held two ticks first, the body part way round to it, then the dash: the server has the body turned on the
 *       first of its ticks the montage plays; the watcher sees the turn and the montage start on the same tick — the
 *       body neither turned ahead of the montage nor the montage playing a tick at the old facing — and the body held
 *       there while it plays.</li>
 *   <li>D and the dash key pressed in the same frame, standing: the dash goes by that frame's D, so the body turns right
 *       of the view as it starts — on the driver, the server and the watcher alike, turn and montage together.</li>
 * </ol>
 */
@LDLRegister(
        name = "es_mp_turn_with_montage",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpTurnWithMontageScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String KIT_MOUNT = "kit";
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "mp_turn_kit");
    private static final String DASH = "estest:mp_turn_dash";
    private static final String KEYS = "estest:mp_turn_keys";
    private static final String ABILITIES = "estest:mp_turn_abilities";
    private static final GameplayTag DASH_INPUT = GameplayTag.of("input.estest.mp_turn_dash");
    private static final String DASH_KEY = "key.keyboard.r";
    /**
     * The body's turn toward its walk, degrees a second: 9 a tick, so two ticks of D leave it 18 round, and a slow frame
     * running a few ticks more before the dash key is read still leaves it well short.
     */
    private static final float TURNING_RATE = 180f;
    /** How far off the facing a tick may be and still count as it. */
    private static final float WITHIN = 3f;
    /** The ticks after the montage's first that the facing has to stay held. */
    private static final int HELD_TICKS = 10;

    private static final String WATCHING = "es.mp.turn.watching";

    /** The driver's body, every tick on the process watching: whether a montage plays on it, its facing, its view. */
    private static final List<Sample> SAMPLES = new ArrayList<>();

    private record Sample(boolean playing, float facing, float view) {}

    @Nullable
    private static Consumer<ServerTickEvent.Post> serverWatch;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "movement", "prediction", "player")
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
        s.serverWaitUntil("the server gave the kit's dash to the body", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            return system != null && dash(system) != null && PlayerFacing.of(sc.player(EsMpStage.DRIVER)) != null;
        });
        s.server("set the body to face its walk, turning at its rate", sc -> {
            PlayerFacingComponent facing = PlayerFacing.of(sc.player(EsMpStage.DRIVER));
            facing.setMode(PlayerFacingComponent.Mode.MOVEMENT);
            facing.setTurningRate(TURNING_RATE);
        });
        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b.step(
                        "look", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(20_000)
                .waitUntil(
                        "the driver's body and its setting are here",
                        ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, BODY)
                                && mode(driver(ctx)) == PlayerFacingComponent.Mode.MOVEMENT));
        s.client(EsMpStage.DRIVER, "the driver is ready", b -> b.step(
                        "behind the shoulder: a body nobody draws is not animated", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil(
                        "its dash and its setting are here",
                        ctx -> driver(ctx) != null
                                && dash(AbilitySystems.of(driver(ctx))) != null
                                && mode(driver(ctx)) == PlayerFacingComponent.Mode.MOVEMENT
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null));

        dash(s, "D held first", false);
        dash(s, "D in the same frame", true);

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownAllClients("stop watching", b -> b.step("stop", MpTurnWithMontageScenario::stopWatching));
        s.teardownServer("stop watching, undress the driver", sc -> {
            stopWatchingOnTheServer();
            EsMpStage.unmount(sc, KIT_MOUNT);
            EsMpStage.unmount(sc, BODY);
        });
    }

    /**
     * One dash right of the view, watched every tick on every process. {@code together}: D and the dash key go down in
     * one frame, standing; otherwise D is held two ticks first.
     */
    private static void dash(MPScenarioBuilder s, String label, boolean together) {
        s.server(label + ": the driver back at the start", EsMpStage::resetDriver);
        s.serverSettle(10);
        // a facing set by its walk stays where the last dash, or the last scenario, left it
        s.client(EsMpStage.DRIVER, label + ": turn the view to the body", b -> b.step(
                        "turn the view",
                        ctx -> EsMpClient.turnViewBy(
                                ctx,
                                Mth.wrapDegrees(BodyFacing.actorYaw(driver(ctx))
                                        - driver(ctx).getYRot())))
                .ticks(5));
        s.server(label + ": watch the server's copy", MpTurnWithMontageScenario::watchOnTheServer);
        s.allClients(label + ": watch the driver here", b -> b.step("watch", MpTurnWithMontageScenario::watch));
        s.client(EsMpStage.DRIVER, label + ": the driver dashes", b -> {
            b.timeoutMs(3_000).waitUntil("a few ticks seen standing", ctx -> SAMPLES.size() >= 3);
            if (together) {
                b.step(
                        "press D and R in the next frame",
                        ctx -> EsMpClient.atNextFrame(() -> {
                            EsMpClient.holdRight(ctx);
                            EsMpClient.hold(ctx, DASH_KEY);
                        }));
            } else {
                b.step("hold D", EsMpClient::holdRight)
                        .ticks(2)
                        .step("and press R", ctx -> EsMpClient.hold(ctx, DASH_KEY));
            }
            b.timeoutMs(5_000)
                    .waitUntil("the montage plays here", ctx -> playing(driver(ctx)))
                    .step("let go", EsMpClient::release);
            heldThenStop(b);
            b.check("⭐ here, turned right of the view on the montage's first tick, held there", ctx -> turned(ctx));
        });
        s.server(label + ": stop watching the server's copy", sc -> stopWatchingOnTheServer());
        s.server(
                label + ": ⭐ the server",
                sc -> sc.check(
                        "had the body turned on the first of its ticks the montage played, and held it there",
                        turnedOnTheServer(sc)));
        s.client(EsMpStage.WATCHER, label + ": ⭐ the watcher", b -> {
            b.timeoutMs(5_000).waitUntil("the montage plays here", ctx -> playing(driver(ctx)));
            heldThenStop(b);
            b.check("saw the turn and the montage start on the same tick, and the body held there", ctx -> turned(ctx));
        });
        s.client(EsMpStage.DRIVER, label + ": the dash over", b -> b.timeoutMs(6_000)
                .waitUntil(
                        "nothing plays, and the dash ended",
                        ctx -> !playing(driver(ctx))
                                && dash(AbilitySystems.of(driver(ctx))) != null
                                && !dash(AbilitySystems.of(driver(ctx))).isActive()));
        s.serverWaitUntil(label + ": and on the server", sc -> !playing(sc.player(EsMpStage.DRIVER)));
    }

    /** {@link #HELD_TICKS} ticks seen after the montage's first, then the samples stopped. */
    private static void heldThenStop(ScenarioBuilder b) {
        b.timeoutMs(5_000)
                .waitUntil(
                        HELD_TICKS + " ticks of it seen",
                        ctx -> firstPlaying() >= 0 && SAMPLES.size() > firstPlaying() + HELD_TICKS)
                .step("stop watching", MpTurnWithMontageScenario::stopWatching);
    }

    /**
     * Whether the samples have the body turned right of the view from the montage's first tick on, for
     * {@link #HELD_TICKS} ticks, and on no tick before it.
     */
    private static boolean turned(TestContext ctx) {
        int first = firstPlaying();
        ctx.log("the montage's first tick: " + first + " of " + SAMPLES.size() + "; off the right of the view: "
                + SAMPLES.stream()
                        .map(sample ->
                                String.format(Locale.ROOT, "%s%.1f", sample.playing() ? "*" : "", offRight(sample)))
                        .collect(Collectors.joining(" ")));
        if (first < 1) {
            return false;
        }
        for (int i = 0; i < SAMPLES.size(); i++) {
            boolean there = Math.abs(offRight(SAMPLES.get(i))) < WITHIN;
            if (i < first ? there : i <= first + HELD_TICKS && !there) {
                return false;
            }
        }
        return true;
    }

    /** How far the facing is from a quarter right of the view, degrees, either way. */
    private static float offRight(Sample sample) {
        return Mth.wrapDegrees(sample.facing() - sample.view() - 90f);
    }

    private static int firstPlaying() {
        for (int i = 0; i < SAMPLES.size(); i++) {
            if (SAMPLES.get(i).playing()) {
                return i;
            }
        }
        return -1;
    }

    private static Sample sample(@Nullable Player driver) {
        return driver == null
                ? new Sample(false, Float.NaN, Float.NaN)
                : new Sample(playing(driver), BodyFacing.actorYaw(driver), driver.getYRot());
    }

    private static void watch(TestContext ctx) {
        SAMPLES.clear();
        ctx.put(WATCHING, EsMpClient.afterThePhysicsEveryTick(ctx, c -> sample(driver(c)), SAMPLES));
    }

    private static void stopWatching(TestContext ctx) {
        if (ctx.state().remove(WATCHING) instanceof Runnable watching) {
            watching.run();
        }
    }

    /** The server's copy every tick, the facing it plays by: what the server holds the body at, else its own. */
    private static void watchOnTheServer(ServerContext sc) {
        stopWatchingOnTheServer();
        SAMPLES.clear();
        Player driver = sc.player(EsMpStage.DRIVER);
        Consumer<ServerTickEvent.Post> listener = event -> {
            float held = IESEntity.of(driver).esRootMotionYaw();
            SAMPLES.add(new Sample(
                    playing(driver), Float.isNaN(held) ? BodyFacing.actorYaw(driver) : held, driver.getYRot()));
        };
        NeoForge.EVENT_BUS.addListener(listener);
        serverWatch = listener;
    }

    private static void stopWatchingOnTheServer() {
        if (serverWatch != null) {
            NeoForge.EVENT_BUS.unregister(serverWatch);
            serverWatch = null;
        }
    }

    private static boolean turnedOnTheServer(ServerContext sc) {
        int first = firstPlaying();
        sc.log("the server's first montage tick: " + first + " of " + SAMPLES.size() + "; off the right of the view: "
                + SAMPLES.stream()
                        .map(sample ->
                                String.format(Locale.ROOT, "%s%.1f", sample.playing() ? "*" : "", offRight(sample)))
                        .collect(Collectors.joining(" ")));
        if (first < 1 || SAMPLES.size() <= first + HELD_TICKS) {
            return false;
        }
        for (int i = first; i <= first + HELD_TICKS; i++) {
            if (Math.abs(offRight(SAMPLES.get(i))) >= WITHIN) {
                return false;
            }
        }
        return true;
    }

    /** The kit: the dash, its key, and the prefab granting them. The same on every process. */
    static void install() {
        GameplayAbilities.register(DASH, AbilitySettings.NONE, () -> run -> {
            if (run.getAvatarActorFromActorInfo() instanceof LivingEntity body
                    && run.system().isLocallyControlled()) {
                Vector3f way = ActorLibrary.getPendingMovementInputVector(body);
                if (way.lengthSquared() > 1e-6f) {
                    BodyFacing.setActorYaw(body, (float) Math.toDegrees(Math.atan2(-way.x, way.z)));
                }
            }
            lunge(run);
        });
        InputActions.register(
                DASH, new InputActionDef().valueType(InputValueType.BOOL).inputTags(DASH_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(DASH_KEY), new InputMappingDef(DASH)));
        InputContexts.register(KEYS, keys);
        AbilitySets.register(
                ABILITIES,
                new AbilitySetDef(ABILITIES, List.of(new AbilitySetDef.Entry(DASH, DASH_INPUT)), List.of(), List.of()));
        Prefabs.unregister(KIT);
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("TurnKit");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(ABILITIES));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            return root;
        });
    }

    /** {@code EsMpFixtures}' attack, its root motion carrying the body and its turn holding it, the dash over with it. */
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

    /** Whether a montage plays on the body here, not blending out. */
    private static boolean playing(@Nullable Entity body) {
        AnimationBlueprintComponent blueprint =
                body == null ? null : ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
        return blueprint != null && blueprint.montages().instances().stream().anyMatch(MontageInstance::isActive);
    }

    @Nullable
    private static PlayerFacingComponent.Mode mode(@Nullable Player player) {
        PlayerFacingComponent facing = PlayerFacing.of(player);
        return facing == null ? null : facing.mode();
    }

    @Nullable
    private static AbilitySpec dash(@Nullable AbilitySystemComponent system) {
        if (system == null) {
            return null;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(DASH)) {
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
}
