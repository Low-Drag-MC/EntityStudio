package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.*;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.Nullable;

/**
 * An ability runs where its policy says, and the two copies agree about it: doc 41 §17.10, the client's half of what
 * {@code AbilityNetGameTest} drives on the server.
 *
 * <ul>
 *   <li>the grants reach the owner's client and nobody else's (Unreal's owner-only {@code ActivatableAbilities});</li>
 *   <li>a locally predicted ability the owner starts runs at once as predicting, runs on the server under the same
 *       key, and is confirmed; the owner's end ends the server's run;</li>
 *   <li>a server-initiated one starts on the server and then on the owner, under the server's key; the server's cancel
 *       cancels the owner's run;</li>
 *   <li>one the server refuses (a tag only the server holds) is rejected on the owner and undone;</li>
 *   <li>a locally predicted one asked for on the server is handed to the owner, which runs it;</li>
 *   <li>a run the owner's listener starts again inside the server's cancel is cancelled too, on both copies;</li>
 *   <li>an owner with its ability system switched off leaves the server's run alone;</li>
 *   <li>an owner whose copy throws as it starts tells the server, whose run ends;</li>
 *   <li>and a server that switches its ability system off ends the owner's run too.</li>
 * </ul>
 */
@LDLRegister(
        name = "es_mp_ability_net",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAbilityNetScenario implements MPScenario {

    public static final String PREDICTED = "esmp:net_predicted";
    public static final String SERVER_INITIATED = "esmp:net_server_initiated";
    public static final String GATED = "esmp:net_gated";
    /** Waits for the player's confirm at once, and ends on it — on both copies. */
    public static final String CONFIRMER = "esmp:net_confirmer";
    /** Predicted, on one instance kept for the grant; on the owner, what hears its cancel ends it and starts it again. */
    public static final String RESTARTER = "esmp:net_restarter";
    /** Server-initiated; its owner's copy throws as it starts. */
    public static final String BREAKS_ON_OWNER = "esmp:net_breaks_on_owner";
    /** What {@link EsMpFixtures#ABILITY_NET} grants. */
    public static final List<String> ABILITIES =
            List.of(PREDICTED, SERVER_INITIATED, GATED, CONFIRMER, RESTARTER, BREAKS_ON_OWNER);
    /** Held only on the server's copy (a loose tag is never sent), so only the server refuses {@link #GATED}. */
    private static final String STUNNED = "state.stunned";

    /** This process's readings — each side reads its own. */
    private static final AtomicInteger ENDS = new AtomicInteger();

    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();
    private static final AtomicInteger CONFIRMS = new AtomicInteger();
    /** How many runs of {@link #RESTARTER} this process began. */
    private static final AtomicInteger RESTARTER_STARTS = new AtomicInteger();

    private static volatile String lastEndMode = "";
    /** This process's ability system as it was switched off — one switched off is not found by looking for it. */
    @Nullable
    private static volatile AbilitySystemComponent switchedOff;

    /**
     * Runs until something ends it; on the owner's copy, what hears it cancelled ends it and starts it again — a
     * montage's On Interrupted reaching End Ability and then Try Activate.
     */
    private static final class RestartsOnCancel implements GameplayAbility {
        /** This run's listener — taken back as the run ends, so the one instance does not pile them up. */
        @Nullable
        private Subscription heard;

        @Override
        public void onActivate(AbilityActivation run) {
            RESTARTER_STARTS.incrementAndGet();
            heard = run.onGameplayAbilityCancelled.add(ignored -> {
                run.end(false);
                if (!run.system().isAuthority()) {
                    run.system().tryActivateAbility(run.spec().handle());
                }
            });
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            if (heard != null) {
                heard.close();
                heard = null;
            }
        }
    }

    /**
     * Runs until something ends it, but its owner's copy throws as it starts. The owner's log has the throw, said once
     * as a start the server sent that threw ({@code ability-remote-threw-client-…}): expected, the scenario does not
     * read logs.
     */
    private static final class BreaksOnOwner implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            if (!run.system().isAuthority()) {
                throw new IllegalStateException("thrown as the owner's copy starts");
            }
        }
    }

    /** Waits for the player's confirm, ends on it; a cancel cancels. */
    private static final class Confirmer implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            var task = WaitConfirmCancelTask.waitConfirmCancel(run);
            task.onConfirm.add(confirmed -> {
                CONFIRMS.incrementAndGet();
                run.end(false);
            });
            task.onCancel.add(cancelled -> run.end(true));
            run.beginTask(task);
        }
    }

    /** One that runs until something ends it, and remembers how its last run stood when it did. */
    private static final class Waiting implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
            lastEndMode = run.mode().name();
        }
    }

    /** On every process, before any tree resolves the grants. Defined, not reset: other scenarios share the registry. */
    static void register() {
        GameplayAbilities.register(PREDICTED, Waiting::new);
        GameplayAbilities.register(
                SERVER_INITIATED,
                AbilitySettings.NONE.withNet(
                        AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_INITIATED)),
                Waiting::new);
        GameplayAbilities.register(
                GATED,
                AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.parse(STUNNED), null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                Waiting::new);
        GameplayAbilities.register(CONFIRMER, Confirmer::new);
        GameplayAbilities.register(
                RESTARTER,
                AbilitySettings.NONE.withNet(
                        AbilityNetSettings.DEFAULT.withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR)),
                RestartsOnCancel::new);
        GameplayAbilities.register(
                BREAKS_ON_OWNER,
                AbilitySettings.NONE.withNet(
                        AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_INITIATED)),
                BreaksOnOwner::new);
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
        s.allClients(
                "the same on each client",
                b -> b.step("write and register", ctx -> {
                    register();
                    EsMpFixtures.install();
                    ctx.check(
                            "this client's library has the ability prefab", EsMpFixtures.has(EsMpFixtures.ABILITY_NET));
                }));
        s.server("stand the driver, the watcher nearby", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the ability body on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.ABILITY_NET, "control");
        });
        s.serverWaitUntil("the server granted every one", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null && system.abilities().size() == ABILITIES.size();
        });

        // ---- the grants are the owner's alone ----
        s.client(EsMpStage.DRIVER, "the owner is told the grants", b -> b.timeoutMs(25_000)
                .waitUntil("every one arrives", ctx -> {
                    AbilitySystemComponent system = ownSystem(ctx);
                    return system != null && ABILITIES.stream().allMatch(id -> system.abilityNamed(id) != null);
                })
                .check("and this copy is the steered one", ctx -> ownSystem(ctx).isLocallyControlled()));
        s.client(EsMpStage.WATCHER, "a watcher is not", b -> b.timeoutMs(25_000)
                .waitUntil("the driver's body has its ability system here", ctx -> driverSystemSeenBy(ctx) != null)
                .check(
                        "with no grants on it",
                        ctx -> driverSystemSeenBy(ctx).abilities().isEmpty())
                .check("and it is nobody's to steer here", ctx -> !driverSystemSeenBy(ctx)
                        .isLocallyControlled()));

        // ---- predicted: runs at once, runs on the server under the same key, is confirmed ----
        s.client(EsMpStage.DRIVER, "the owner starts the predicted one", b -> b.step(
                        "press",
                        ctx -> ctx.check("it started", ownSystem(ctx).tryActivateAbility(handle(ctx, PREDICTED))))
                .check("running here at once, as predicting", ctx -> {
                    AbilityActivation run = ownSystem(ctx).activation(handle(ctx, PREDICTED));
                    ctx.log("the owner's run: " + (run == null ? "-" : run.mode() + " " + run.activationKey()));
                    return run != null
                            && run.activationKey().isLocalClientKey()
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
            return run != null
                    && run.activationKey().isLocalClientKey()
                    && run.mode() == AbilityActivation.ActivationMode.AUTHORITY;
        });
        // both counters, here rather than relying on a fresh JVM: the server's own cancel below counts into the same
        // statics, so a second run in one process would start this check with a cancel already on it
        s.server("clear the server's ends", sc -> {
            ENDS.set(0);
            CANCELLED_ENDS.set(0);
        });
        s.client(EsMpStage.DRIVER, "the owner ends it", b -> b.step(
                        "end",
                        ctx -> ownSystem(ctx).activation(handle(ctx, PREDICTED)).end(false))
                .check(
                        "ended here",
                        ctx -> !ownSystem(ctx).abilityNamed(PREDICTED).isActive()));
        s.serverWaitUntil("and the server's run ends with it", sc -> !serverSpec(sc, PREDICTED)
                .isActive());
        s.server(
                "as an end, not a cancellation",
                sc -> sc.check("ended once, not cancelled", ENDS.get() == 1 && CANCELLED_ENDS.get() == 0));

        // ---- server-initiated: the server starts it, the owner follows; the server's cancel reaches it ----
        s.client(
                EsMpStage.DRIVER,
                "clear the owner's readings",
                b -> b.step("reset", ctx -> {
                    ENDS.set(0);
                    CANCELLED_ENDS.set(0);
                }));
        s.server("the server starts the server-initiated one", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check(
                    "started",
                    system.tryActivateAbility(serverSpec(sc, SERVER_INITIATED).handle()));
            AbilityActivation run = serverRun(sc, SERVER_INITIATED);
            sc.check(
                    "under the server's own key",
                    run != null && run.activationKey().isServerInitiated());
        });
        s.client(EsMpStage.DRIVER, "the owner runs it too", b -> b.timeoutMs(10_000)
                .waitUntil("confirmed, under the server's key", ctx -> {
                    AbilityActivation run = ownSystem(ctx).activation(handle(ctx, SERVER_INITIATED));
                    return run != null
                            && run.mode() == AbilityActivation.ActivationMode.CONFIRMED
                            && run.activationKey().isServerInitiated();
                }));
        s.server(
                "the server cancels it",
                sc -> sc.check(
                        "cancelled",
                        serverSystem(sc)
                                .endAbility(serverSpec(sc, SERVER_INITIATED).handle(), true)));
        s.client(EsMpStage.DRIVER, "and the owner's run is cancelled", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "it stops",
                        ctx -> !ownSystem(ctx).abilityNamed(SERVER_INITIATED).isActive())
                .check("as a cancellation", ctx -> CANCELLED_ENDS.get() == 1));

        // ---- rejected: the owner predicts, the server says no ----
        s.server("stun the server's copy alone", sc -> serverSystem(sc).addLooseTag(GameplayTag.of(STUNNED)));
        s.client(EsMpStage.DRIVER, "the owner predicts one the server will refuse", b -> b.step("press", ctx -> {
                    lastEndMode = "";
                    ctx.check("this copy lets it start", ownSystem(ctx).tryActivateAbility(handle(ctx, GATED)));
                })
                .timeoutMs(10_000)
                .waitUntil(
                        "and it is undone",
                        ctx -> !ownSystem(ctx).abilityNamed(GATED).isActive())
                .check("as a rejected run", ctx -> {
                    ctx.log("it ended as " + lastEndMode);
                    return AbilityActivation.ActivationMode.REJECTED.name().equals(lastEndMode);
                }));
        s.server("the server never ran it", sc -> {
            sc.check("not running", !serverSpec(sc, GATED).isActive());
            serverSystem(sc).removeLooseTag(GameplayTag.of(STUNNED));
        });

        // ---- asked for on the server: handed to the owner, which runs it and asks back ----
        s.server(
                "the server asks for the predicted one",
                sc -> sc.check(
                        "sent to the owner",
                        serverSystem(sc)
                                        .tryActivateAbility(
                                                serverSpec(sc, PREDICTED).handle())
                                && !serverSpec(sc, PREDICTED).isActive()));
        s.client(EsMpStage.DRIVER, "the owner runs it", b -> b.timeoutMs(10_000).waitUntil("confirmed", ctx -> {
            AbilityActivation run = ownSystem(ctx).activation(handle(ctx, PREDICTED));
            return run != null && run.mode() == AbilityActivation.ActivationMode.CONFIRMED;
        }));
        s.serverWaitUntil("and the server runs it under the owner's key", sc -> {
            AbilityActivation run = serverRun(sc, PREDICTED);
            return run != null && run.activationKey().isLocalClientKey();
        });
        s.server(
                "the server ends it",
                sc -> sc.check(
                        "ended",
                        serverSystem(sc).endAbility(serverSpec(sc, PREDICTED).handle())));
        s.client(EsMpStage.DRIVER, "and the owner's run ends", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "it stops",
                        ctx -> !ownSystem(ctx).abilityNamed(PREDICTED).isActive()));

        // ---- the player's confirm reaches the server's wait ----
        s.server("clear the server's confirms", sc -> CONFIRMS.set(0));
        s.client(EsMpStage.DRIVER, "the owner starts one that waits for a confirm", b -> b.step("press", ctx -> {
                    CONFIRMS.set(0);
                    ctx.check("it started", ownSystem(ctx).tryActivateAbility(handle(ctx, CONFIRMER)));
                })
                .check("and waits on the player's confirm", ctx -> ownSystem(ctx)
                        .isGenericConfirmBound()));
        s.serverWaitUntil("the server's run waits for the player", sc -> {
            AbilityActivation run = serverRun(sc, CONFIRMER);
            return run != null && serverSpec(sc, CONFIRMER).isActive();
        });
        s.client(EsMpStage.DRIVER, "the player confirms", b -> b.step(
                        "confirm", ctx -> ownSystem(ctx).inputConfirm())
                .check(
                        "heard here, and the run ended",
                        ctx -> CONFIRMS.get() == 1
                                && !ownSystem(ctx).abilityNamed(CONFIRMER).isActive()));
        s.serverWaitUntil(
                "the server's wait heard it and its run ended",
                sc -> CONFIRMS.get() == 1 && !serverSpec(sc, CONFIRMER).isActive());

        // ---- a cancel the server sent, whose listener on the owner starts the run again: Unreal's EndAbility after
        //      the broadcast cancels that run too, and the server is told, so its run under the new key ends with it
        //      (doc 33 §35.8, §35.9) ----
        s.server("count the server's runs of the restarting one", sc -> RESTARTER_STARTS.set(0));
        s.client(
                EsMpStage.DRIVER,
                "the owner starts the one that restarts on a cancel",
                b -> b.step(
                        "press",
                        ctx -> ctx.check("it started", ownSystem(ctx).tryActivateAbility(handle(ctx, RESTARTER)))));
        s.serverWaitUntil(
                "the server runs it", sc -> serverSpec(sc, RESTARTER).isActive() && RESTARTER_STARTS.get() == 1);
        s.server(
                "the server cancels it",
                sc -> sc.check(
                        "cancelled",
                        serverSystem(sc).endAbility(serverSpec(sc, RESTARTER).handle(), true)));
        s.client(
                EsMpStage.DRIVER,
                "on the owner, its listener started it again, and that run was cancelled too",
                b -> b.timeoutMs(10_000).waitUntil("nothing of it runs here", ctx -> !ownSystem(ctx)
                        .abilityNamed(RESTARTER)
                        .isActive()));
        s.serverWaitUntil(
                "the server ran the owner's second run and ended it as it was told",
                sc -> RESTARTER_STARTS.get() == 2 && !serverSpec(sc, RESTARTER).isActive());

        // ---- an owner that switched its ability system off leaves the server's runs alone (§35.9) ----
        s.client(
                EsMpStage.DRIVER,
                "the owner switches its ability system off",
                b -> b.step("off", ctx -> {
                    switchedOff = ownSystem(ctx);
                    switchedOff.setEnabled(false);
                }));
        s.server(
                "the server starts the server-initiated one",
                sc -> sc.check(
                        "started",
                        serverSystem(sc)
                                .tryActivateAbility(
                                        serverSpec(sc, SERVER_INITIATED).handle())));
        s.serverSettle(40);
        s.server(
                "its run goes on: the switched-off owner did not end it",
                sc -> sc.check("still running", serverSpec(sc, SERVER_INITIATED).isActive()));
        s.client(EsMpStage.DRIVER, "the owner ran nothing of it, and switches back on", b -> b.check(
                        "nothing of it runs here",
                        ctx -> !switchedOff.abilityNamed(SERVER_INITIATED).isActive())
                .step("on", ctx -> switchedOff.setEnabled(true)));
        s.server(
                "the server ends it",
                sc -> sc.check(
                        "ended",
                        serverSystem(sc)
                                .endAbility(serverSpec(sc, SERVER_INITIATED).handle())));

        // ---- an owner whose copy of a server-started run threw as it started tells the server, whose run ends: an
        //      ended copy says so, as Unreal's does (§35.10) ----
        s.server("the server starts the one that breaks on its owner", sc -> {
            sc.check(
                    "started",
                    serverSystem(sc)
                            .tryActivateAbility(serverSpec(sc, BREAKS_ON_OWNER).handle()));
            sc.check("and runs here", serverSpec(sc, BREAKS_ON_OWNER).isActive());
        });
        s.serverWaitUntil(
                "the owner's copy threw, said so, and the server's run ended",
                sc -> !serverSpec(sc, BREAKS_ON_OWNER).isActive());

        // ---- a server that switches its ability system off ends the owner's run too: the switch is not sent, and the
        //      owner's copy is only ended by being told (§35.12) ----
        s.server(
                "the server starts the server-initiated one once more",
                sc -> sc.check(
                        "started",
                        serverSystem(sc)
                                .tryActivateAbility(
                                        serverSpec(sc, SERVER_INITIATED).handle())));
        s.client(EsMpStage.DRIVER, "the owner runs it too", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "running here",
                        ctx -> ownSystem(ctx).abilityNamed(SERVER_INITIATED).isActive()));
        s.server("the server switches its ability system off", sc -> {
            switchedOff = serverSystem(sc);
            switchedOff.setEnabled(false);
            sc.check(
                    "its run ended", !switchedOff.abilityNamed(SERVER_INITIATED).isActive());
        });
        s.client(EsMpStage.DRIVER, "and the owner's run is over", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "it stops",
                        ctx -> !ownSystem(ctx).abilityNamed(SERVER_INITIATED).isActive()));
        s.server("the server switches back on", sc -> switchedOff.setEnabled(true));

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
     * Through {@link EsMpClient}, never {@code ctx.mc().player}: this class is loaded on the dedicated server too, and
     * a method handing a {@code LocalPlayer} on has the verifier load that class there.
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
