package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MontageCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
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
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * A walk out of a move ends it on every copy, for the built-in player, whose walk only its own client reads (doc 94
 * §12, review item 3) — the plays the client could not end alone: an ability only the server runs, one the server
 * starts and the client mirrors, a predicted one whose end the server takes from no client, and a montage the server
 * plays with no ability. Each is a swing whose window locks nothing and ends it on a walk once passed.
 *
 * <p>Each time: the swing starts, its window passes, the driver walks. The swing ends on the driver's client and stays
 * ended — the server's records, written before it heard, do not play it again — and ends on the server, ability and
 * montage, and on the watcher's client.
 */
@LDLRegister(
        name = "es_mp_walk_ends_server_plays",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWalkEndsServerPlaysScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String KIT_MOUNT = "kit";
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "mp_walk_out_kit");
    private static final String SERVER_ONLY = "estest:mp_walk_out_server_only";
    private static final String SERVER_INITIATED = "estest:mp_walk_out_server_initiated";
    private static final String SERVER_ENDS = "estest:mp_walk_out_server_ends";
    private static final String KEYS = "estest:mp_walk_out_keys";
    private static final String ABILITIES = "estest:mp_walk_out_abilities";
    private static final GameplayTag SERVER_ENDS_INPUT = GameplayTag.of("input.estest.mp_walk_out_server_ends");
    private static final String SERVER_ENDS_KEY = "key.keyboard.g";
    private static final String GLOBAL = "ldlib2/resources/global/";
    private static final String CLIP_FILE = "MpWalkOutStill.es_animation.nbt";
    private static final String MONTAGE_FILE = "MpWalkOutSwing.es_montage.nbt";
    /**
     * The swing's length: far past every wait below, so a swing that ends by running out never passes for one a walk
     * ended (at 4 s the server's wait outlasted it, and a server that ignored the client passed).
     */
    private static final float SECONDS = 20f;
    /** The window, which locks nothing: from 0.2 s to 0.6 s. */
    private static final float OPENS = 0.2f;

    private static final float LASTS = 0.4f;
    /** Where the driver walks: well past the window. */
    private static final float WALK_AT = 0.9f;
    /** How long the driver watches its swing stay ended. */
    private static final int STAYS_TICKS = 15;

    @Nullable
    private static String montageRef;

    /** The driver's watch over its ended swing: the game time it ends at, and whether the swing showed up again. */
    private static long watchUntil = -1;

    private static boolean playedAgain;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "movement", "player")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the swing", sc -> install());
        s.allClients("and on each client", b -> b.step("write", ctx -> install()));
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -3, 6, 180f));
        s.serverSettle(20);
        s.server("dress the driver: the built-in player, then the kit beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, KIT_MOUNT, KIT, "additive");
        });
        s.serverWaitUntil(
                "the server gave the swings to the body",
                sc -> spec(AbilitySystems.of(sc.player(EsMpStage.DRIVER)), SERVER_ENDS) != null);
        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b.step(
                        "look", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                .timeoutMs(20_000)
                .waitUntil(
                        "the driver's body is here", ctx -> EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, BODY)));
        s.client(EsMpStage.DRIVER, "the driver is ready", b -> b.step(
                        "behind the shoulder: a body nobody draws is not animated", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil(
                        "its swings are here",
                        ctx -> spec(AbilitySystems.of(self(ctx)), SERVER_ENDS) != null
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null));

        walkOut(s, "an ability only the server runs", SERVER_ONLY, sc -> activate(sc, SERVER_ONLY));
        walkOut(
                s,
                "an ability the server starts and the client mirrors",
                SERVER_INITIATED,
                sc -> activate(sc, SERVER_INITIATED));
        walkOut(s, "a predicted ability whose end the server takes from no client", SERVER_ENDS, null);
        walkOut(s, "a montage the server plays with no ability", null, MpWalkEndsServerPlaysScenario::playOnTheServer);

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, KIT_MOUNT);
            EsMpStage.unmount(sc, BODY);
        });
    }

    /**
     * One swing walked out of: started by the server ({@code start}), or by the driver's key where that is null.
     *
     * @param ability the ability playing it, or null for a montage the server plays itself
     */
    private static void walkOut(
            MPScenarioBuilder s, String label, @Nullable String ability, @Nullable Consumer<ServerContext> start) {
        s.server(label + ": the driver back at the start", EsMpStage::resetDriver);
        s.serverSettle(10);
        if (start != null) {
            s.server(label + ": the server starts it", start::accept);
        }
        s.client(EsMpStage.DRIVER, label + ": the driver walks out of it", b -> {
            if (start == null) {
                b.step("press G", ctx -> EsMpClient.hold(ctx, SERVER_ENDS_KEY))
                        .ticks(2)
                        .step("let go", EsMpClient::release);
            }
            b.timeoutMs(6_000)
                    .waitUntil("it plays here, past its window", ctx -> position(self(ctx)) > WALK_AT)
                    .step("hold W", EsMpClient::holdForward)
                    .timeoutMs(2_000)
                    .waitUntil("⭐ the walk ends it here", ctx -> !playing(self(ctx)))
                    .step("watch it", ctx -> {
                        watchUntil = -1;
                        playedAgain = false;
                    })
                    .waitUntil("watch it every frame for " + STAYS_TICKS + " ticks", ctx -> watched(self(ctx)))
                    .check(
                            "⭐ and it stays ended: the server's records do not play it again, not even for a frame",
                            ctx -> !playedAgain)
                    .step("let go", EsMpClient::release);
        });
        s.timeoutMs(3_000).serverWaitUntil(label + ": ⭐ the server ended it", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            AbilitySpec spec = ability == null ? null : spec(AbilitySystems.of(driver), ability);
            return !playing(driver) && (spec == null || !spec.isActive());
        });
        s.client(EsMpStage.WATCHER, label + ": ⭐ the watcher", b -> b.timeoutMs(3_000)
                .waitUntil("sees it ended", ctx -> !playing(EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME))));
    }

    private static void activate(ServerContext sc, String ability) {
        AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
        AbilitySpec spec = spec(system, ability);
        sc.check("set up: the server started " + ability, spec != null && system.tryActivateAbility(spec.handle()));
    }

    private static void playOnTheServer(ServerContext sc) {
        AnimationBlueprintComponent body =
                ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
        var tree = body == null || body.owner() == null ? null : body.owner().tree();
        Montage montage =
                tree == null || tree.assets() == null ? null : tree.assets().get(ESAssetKinds.MONTAGE, montageRef);
        sc.check(
                "set up: the server plays the swing",
                montage != null && body.montages().play(montage, montageRef, 1f, 0f, true) > 0);
    }

    /**
     * The swing: a still clip four seconds long, a window locking nothing over {@link #OPENS} to {@link #LASTS} after
     * that ends it on a walk once passed; the three abilities playing it, the key of the predicted one, and the prefab
     * granting them. The same on every process.
     */
    static void install() {
        File clipFile = asset(CLIP_FILE);
        Clip still = new Clip("MpWalkOutStill", SECONDS, false, new Track[0], Clip.NO_NOTIFIES, null);
        if (!AssetFile.write(clipFile, "es_animation", ClipCodec.write(still))) {
            throw new IllegalStateException("could not write the still clip into " + clipFile);
        }
        Montage montage = ESGameTestHelpers.montageOf(
                "MpWalkOutSwing",
                AssetFile.refFor(clipFile),
                SECONDS,
                Montage.defaultSections(),
                ESGameTestHelpers.noBlend(),
                true,
                NotifyEvent.state(1, OPENS, LASTS, 0, new InputLockWindowNotify(List.of(), true)));
        File montageFile = asset(MONTAGE_FILE);
        if (!AssetFile.write(montageFile, "es_montage", MontageCodec.write(montage))) {
            throw new IllegalStateException("could not write the swing into " + montageFile);
        }
        String ref = AssetFile.refFor(montageFile);
        montageRef = ref;
        GameplayAbilities.register(
                SERVER_ONLY,
                net(NetExecutionPolicy.SERVER_ONLY, NetSecurityPolicy.CLIENT_OR_SERVER),
                () -> run -> play(run, ref));
        GameplayAbilities.register(
                SERVER_INITIATED,
                net(NetExecutionPolicy.SERVER_INITIATED, NetSecurityPolicy.CLIENT_OR_SERVER),
                () -> run -> play(run, ref));
        GameplayAbilities.register(
                SERVER_ENDS,
                net(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.SERVER_ONLY_TERMINATION),
                () -> run -> play(run, ref));
        InputActions.register(
                SERVER_ENDS, new InputActionDef().valueType(InputValueType.BOOL).inputTags(SERVER_ENDS_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(SERVER_ENDS_KEY), new InputMappingDef(SERVER_ENDS)));
        InputContexts.register(KEYS, keys);
        AbilitySets.register(
                ABILITIES,
                new AbilitySetDef(
                        ABILITIES,
                        List.of(
                                new AbilitySetDef.Entry(SERVER_ONLY),
                                new AbilitySetDef.Entry(SERVER_INITIATED),
                                new AbilitySetDef.Entry(SERVER_ENDS, SERVER_ENDS_INPUT)),
                        List.of(),
                        List.of()));
        Prefabs.unregister(KIT);
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("WalkOutKit");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(ABILITIES));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            return root;
        });
    }

    private static AbilitySettings net(NetExecutionPolicy execution, NetSecurityPolicy security) {
        return AbilitySettings.NONE.withNet(new AbilityNetSettings(
                execution, security, true, false, false, InstancingPolicy.INSTANCED_PER_EXECUTION));
    }

    private static void play(AbilityActivation run, String ref) {
        PlayMontageAndWaitTask montage = PlayMontageAndWaitTask.playMontageAndWait(
                run,
                "",
                ref,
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

    private static File asset(String name) {
        return new File(LDLib2.getAssetsDir(), GLOBAL + name);
    }

    @Nullable
    private static MontageInstance active(@Nullable Entity body) {
        AnimationBlueprintComponent blueprint =
                body == null ? null : ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isActive()) {
                return instance;
            }
        }
        return null;
    }

    private static boolean playing(@Nullable Entity body) {
        return active(body) != null;
    }

    /** One frame of the watch: notes a swing back on {@code body}, and says whether the watch is over. */
    private static boolean watched(@Nullable Entity body) {
        if (body == null) {
            return false;
        }
        long now = body.level().getGameTime();
        if (watchUntil < 0) {
            watchUntil = now + STAYS_TICKS;
        }
        playedAgain |= playing(body);
        return now >= watchUntil;
    }

    /** Where the montage playing on {@code body} is, seconds; -1 when none plays. */
    private static float position(@Nullable Entity body) {
        MontageInstance instance = active(body);
        return instance == null ? -1f : instance.position();
    }

    @Nullable
    private static AbilitySpec spec(@Nullable AbilitySystemComponent system, String ability) {
        if (system == null) {
            return null;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(ability)) {
                return spec;
            }
        }
        return null;
    }

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    private static Player self(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }
}
