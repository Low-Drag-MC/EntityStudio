package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * <b>An ability runs where its policy says, and the two copies agree about it</b> — doc 41 §17.10, the
 * client's half of what {@code AbilityNetGameTest} drives on the server:
 *
 * <ul>
 *   <li>the grants reach the <b>owner's</b> client and nobody else's (Unreal's owner-only
 *       {@code ActivatableAbilities});</li>
 *   <li>a locally predicted ability the owner starts runs <b>at once</b> as predicting, runs on the
 *       server under the same key, and is confirmed; the owner's end ends the server's run;</li>
 *   <li>a server-initiated one starts on the server and then on the owner, under the server's key; the
 *       server's cancel cancels the owner's run;</li>
 *   <li>one the server refuses (a tag only the server holds) is <b>rejected</b> on the owner and undone;</li>
 *   <li>and a locally predicted one asked for on the server is handed to the owner, which runs it.</li>
 * </ul>
 */
@LDLRegister(name = "es_mp_ability_net", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAbilityNetScenario implements MPScenario {

    public static final String PREDICTED = "esmp:net_predicted";
    public static final String SERVER_INITIATED = "esmp:net_server_initiated";
    public static final String GATED = "esmp:net_gated";
    /** Waits for the player's confirm at once, and ends on it — on both copies. */
    public static final String CONFIRMER = "esmp:net_confirmer";
    /** What {@link EsMpFixtures#ABILITY_NET} grants. */
    public static final List<String> ABILITIES = List.of(PREDICTED, SERVER_INITIATED, GATED, CONFIRMER);
    /** Held only on the server's copy (a loose tag is never sent), so only the server refuses {@link #GATED}. */
    private static final String STUNNED = "state.stunned";

    /** This process's readings — each side reads its own. */
    private static final AtomicInteger ENDS = new AtomicInteger();
    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();
    private static final AtomicInteger CONFIRMS = new AtomicInteger();
    private static volatile String lastEndMode = "";

    /** Waits for the player's confirm, ends on it; a cancel cancels. */
    private static final class Confirmer implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            run.beginTask(java.util.UUID.randomUUID(),
                    new com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask(run,
                            () -> {
                                CONFIRMS.incrementAndGet();
                                run.end(false);
                            },
                            () -> run.end(true)));
        }
    }

    /** One that runs until something ends it, and remembers how its last run stood when it did. */
    private static final class Waiting implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
            lastEndMode = run.mode().name();
        }
    }

    /** On every process, before any tree resolves the grants. ⚠️ Defined, not reset: other scenarios share the registry. */
    static void register() {
        GameplayAbilities.define(PREDICTED, Waiting::new);
        GameplayAbilities.define(SERVER_INITIATED, AbilitySettings.NONE.withNet(
                AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_INITIATED)), Waiting::new);
        GameplayAbilities.define(GATED, AbilitySettings.of(null,
                new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.parse(STUNNED), null),
                null, null, null, "", ""), Waiting::new);
        GameplayAbilities.define(CONFIRMER, Confirmer::new);
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture and register its abilities on the server", sc -> {
            register();
            EsMpFixtures.install();
            sc.check("the server's library has the ability prefab", EsMpFixtures.has(EsMpFixtures.ABILITY_NET));
        });
        s.allClients("the same on each client", b -> b.step("write and register", ctx -> {
            register();
            EsMpFixtures.install();
            ctx.check("this client's library has the ability prefab", EsMpFixtures.has(EsMpFixtures.ABILITY_NET));
        }));
        s.server("stand the driver, the watcher nearby", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the ability body on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.ABILITY_NET, "control");
        });
        s.serverWaitUntil("the server granted all three", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null && system.abilities().size() == ABILITIES.size();
        });

        // ---- the grants are the owner's alone ----
        s.client(EsMpStage.DRIVER, "the owner is told the grants", b -> b
                .timeoutMs(25_000)
                .waitUntil("all three arrive", ctx -> {
                    AbilitySystemComponent system = ownSystem(ctx);
                    return system != null && ABILITIES.stream().allMatch(id -> system.abilityNamed(id) != null);
                })
                .check("and this copy is the steered one", ctx -> ownSystem(ctx).isLocallyControlled()));
        s.client(EsMpStage.WATCHER, "a watcher is not", b -> b
                .timeoutMs(25_000)
                .waitUntil("the driver's body has its ability system here", ctx -> driverSystemSeenBy(ctx) != null)
                .check("with no grants on it", ctx -> driverSystemSeenBy(ctx).abilities().isEmpty())
                .check("and it is nobody's to steer here", ctx -> !driverSystemSeenBy(ctx).isLocallyControlled()));

        // ---- predicted: runs at once, runs on the server under the same key, is confirmed ----
        s.client(EsMpStage.DRIVER, "the owner starts the predicted one", b -> b
                .step("press", ctx -> ctx.check("it started", ownSystem(ctx).tryActivateAbility(handle(ctx, PREDICTED))))
                .check("running here at once, as predicting", ctx -> {
                    AbilityActivation run = ownSystem(ctx).activation(handle(ctx, PREDICTED));
                    ctx.log("the owner's run: " + (run == null ? "-" : run.mode() + " " + run.activationKey()));
                    return run != null && run.activationKey().isLocalClientKey()
                            && (run.mode() == AbilityActivation.ActivationMode.PREDICTING
                            || run.mode() == AbilityActivation.ActivationMode.CONFIRMED);
                })
                .timeoutMs(10_000)
                .waitUntil("and the server confirms it", ctx -> {
                    AbilityActivation run = ownSystem(ctx).activation(handle(ctx, PREDICTED));
                    return run != null && run.mode() == AbilityActivation.ActivationMode.CONFIRMED;
                }));
        s.serverWaitUntil("the server runs it under the client's key", sc -> {
            AbilityActivation run = serverRun(sc, PREDICTED);
            return run != null && run.activationKey().isLocalClientKey()
                    && run.mode() == AbilityActivation.ActivationMode.AUTHORITY;
        });
        s.server("remember the server's ends", sc -> ENDS.set(0));
        s.client(EsMpStage.DRIVER, "the owner ends it", b -> b
                .step("end", ctx -> ownSystem(ctx).activation(handle(ctx, PREDICTED)).end(false))
                .check("ended here", ctx -> !ownSystem(ctx).abilityNamed(PREDICTED).isActive()));
        s.serverWaitUntil("and the server's run ends with it", sc -> !serverSpec(sc, PREDICTED).isActive());
        s.server("as an end, not a cancellation", sc -> sc.check("ended once, not cancelled",
                ENDS.get() == 1 && CANCELLED_ENDS.get() == 0));

        // ---- server-initiated: the server starts it, the owner follows; the server's cancel reaches it ----
        s.client(EsMpStage.DRIVER, "clear the owner's readings", b -> b.step("reset", ctx -> {
            ENDS.set(0);
            CANCELLED_ENDS.set(0);
        }));
        s.server("the server starts the server-initiated one", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("started", system.tryActivateAbility(serverSpec(sc, SERVER_INITIATED).handle()));
            AbilityActivation run = serverRun(sc, SERVER_INITIATED);
            sc.check("under the server's own key", run != null && run.activationKey().isServerInitiated());
        });
        s.client(EsMpStage.DRIVER, "the owner runs it too", b -> b
                .timeoutMs(10_000)
                .waitUntil("confirmed, under the server's key", ctx -> {
                    AbilityActivation run = ownSystem(ctx).activation(handle(ctx, SERVER_INITIATED));
                    return run != null && run.mode() == AbilityActivation.ActivationMode.CONFIRMED
                            && run.activationKey().isServerInitiated();
                }));
        s.server("the server cancels it", sc -> sc.check("cancelled",
                serverSystem(sc).endAbility(serverSpec(sc, SERVER_INITIATED).handle(), true)));
        s.client(EsMpStage.DRIVER, "and the owner's run is cancelled", b -> b
                .timeoutMs(10_000)
                .waitUntil("it stops", ctx -> !ownSystem(ctx).abilityNamed(SERVER_INITIATED).isActive())
                .check("as a cancellation", ctx -> CANCELLED_ENDS.get() == 1));

        // ---- rejected: the owner predicts, the server says no ----
        s.server("stun the server's copy alone", sc -> serverSystem(sc).addLooseTag(GameplayTag.of(STUNNED)));
        s.client(EsMpStage.DRIVER, "the owner predicts one the server will refuse", b -> b
                .step("press", ctx -> {
                    lastEndMode = "";
                    ctx.check("this copy lets it start", ownSystem(ctx).tryActivateAbility(handle(ctx, GATED)));
                })
                .timeoutMs(10_000)
                .waitUntil("and it is undone", ctx -> !ownSystem(ctx).abilityNamed(GATED).isActive())
                .check("as a rejected run", ctx -> {
                    ctx.log("it ended as " + lastEndMode);
                    return AbilityActivation.ActivationMode.REJECTED.name().equals(lastEndMode);
                }));
        s.server("the server never ran it", sc -> {
            sc.check("not running", !serverSpec(sc, GATED).isActive());
            serverSystem(sc).removeLooseTag(GameplayTag.of(STUNNED));
        });

        // ---- asked for on the server: handed to the owner, which runs it and asks back ----
        s.server("the server asks for the predicted one", sc -> sc.check("sent to the owner",
                serverSystem(sc).tryActivateAbility(serverSpec(sc, PREDICTED).handle())
                        && !serverSpec(sc, PREDICTED).isActive()));
        s.client(EsMpStage.DRIVER, "the owner runs it", b -> b
                .timeoutMs(10_000)
                .waitUntil("confirmed", ctx -> {
                    AbilityActivation run = ownSystem(ctx).activation(handle(ctx, PREDICTED));
                    return run != null && run.mode() == AbilityActivation.ActivationMode.CONFIRMED;
                }));
        s.serverWaitUntil("and the server runs it under the owner's key", sc -> {
            AbilityActivation run = serverRun(sc, PREDICTED);
            return run != null && run.activationKey().isLocalClientKey();
        });
        s.server("the server ends it", sc -> sc.check("ended", serverSystem(sc).endAbility(serverSpec(sc, PREDICTED).handle())));
        s.client(EsMpStage.DRIVER, "and the owner's run ends", b -> b
                .timeoutMs(10_000)
                .waitUntil("it stops", ctx -> !ownSystem(ctx).abilityNamed(PREDICTED).isActive()));

        // ---- the player's confirm reaches the server's wait ----
        s.server("clear the server's confirms", sc -> CONFIRMS.set(0));
        s.client(EsMpStage.DRIVER, "the owner starts one that waits for a confirm", b -> b
                .step("press", ctx -> {
                    CONFIRMS.set(0);
                    ctx.check("it started", ownSystem(ctx).tryActivateAbility(handle(ctx, CONFIRMER)));
                })
                .check("and waits on the player's confirm", ctx -> ownSystem(ctx).isGenericConfirmBound()));
        s.serverWaitUntil("the server's run waits for the player", sc -> {
            AbilityActivation run = serverRun(sc, CONFIRMER);
            return run != null && serverSpec(sc, CONFIRMER).isActive();
        });
        s.client(EsMpStage.DRIVER, "the player confirms", b -> b
                .step("confirm", ctx -> ownSystem(ctx).inputConfirm())
                .check("heard here, and the run ended", ctx -> CONFIRMS.get() == 1
                        && !ownSystem(ctx).abilityNamed(CONFIRMER).isActive()));
        s.serverWaitUntil("the server's wait heard it and its run ended", sc ->
                CONFIRMS.get() == 1 && !serverSpec(sc, CONFIRMER).isActive());

        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(ServerContext sc) {
        return AbilitySystems.of(sc.player(EsMpStage.DRIVER));
    }

    private static AbilitySpec serverSpec(ServerContext sc, String id) {
        return serverSystem(sc).abilityNamed(id);
    }

    @Nullable
    private static AbilityActivation serverRun(ServerContext sc, String id) {
        AbilitySystemComponent system = serverSystem(sc);
        AbilitySpec spec = system == null ? null : system.abilityNamed(id);
        return spec == null ? null : system.activation(spec.handle());
    }

    /**
     * ⚠️ Through {@link EsMpClient}, never {@code ctx.mc().player}: this class is loaded on the dedicated
     * server too, and a method handing a {@code LocalPlayer} on has the verifier load that class there.
     */
    @Nullable
    private static AbilitySystemComponent ownSystem(TestContext ctx) {
        var self = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return self == null ? null : AbilitySystems.of(self);
    }

    private static int handle(TestContext ctx, String id) {
        return ownSystem(ctx).abilityNamed(id).handle();
    }

    @Nullable
    private static AbilitySystemComponent driverSystemSeenBy(TestContext ctx) {
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return driver == null ? null : AbilitySystems.of(driver);
    }
}
