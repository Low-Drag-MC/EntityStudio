package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The ability cheats reach the clients (doc 33 §37.13): the GAS example's arcane bolt (J) on the driver, cooling down,
 * and the server's {@code /es ability ignorecooldowns true}.
 *
 * <ol>
 *   <li>Cooling down, a press is refused on the driver's own client, as ever.</li>
 *   <li>The server switches cooldowns off, and both clients are told, the driver's and the watcher's.</li>
 *   <li>Still cooling down, a press now starts the bolt on the driver's client as a prediction, and the server takes
 *       it: two requests, two casts paid.</li>
 * </ol>
 *
 * <p>The dedicated server's switches are its own process's; a client knows them only by what it is sent, which is
 * what this is about: a client never told would refuse the press in its own gate, and the server would never hear of
 * it. What a player is sent as they join is not covered: both clients are in before any scenario runs. Teardown
 * switches them off again, telling every client, so no scenario after this one starts with them on. Seeded: the
 * example is written by {@code es_gas}.
 */
@LDLRegister(
        name = "es_mp_ability_cheats",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAbilityCheatsScenario implements MPScenario {

    /** What {@code es_gas} writes. */
    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom("GasDemo"));

    private static final String MOUNT = "body";
    private static final float START = GasExample.MAX_MANA;
    private static final float TWICE = GasExample.MAX_MANA - 2 * GasExample.MANA_PER_CAST;

    // ---- what the driver's client recorded ----
    private static final AtomicInteger COMMITS = new AtomicInteger();
    private static volatile String commitMode = "";
    private static volatile int commitKey;

    /** The server's count of activation requests before the first press. */
    private int requestsBefore;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "replication", "prediction", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -4, 2, 90f));
        s.serverSettle(20);
        s.server("mount the GAS demo on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server's copy has the bolt and the mana", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null
                    && arcane(system) != null
                    && system.attributes().has(GasExample.MANA);
        });
        s.server("the cheats are off; note how many activations have been asked for", sc -> {
            sc.check(
                    "the server's cheats are off",
                    !AbilitySystemCheats.ignoreCooldowns
                            && !AbilitySystemCheats.ignoreCosts
                            && AbilitySystemCheats.globalAbilityScale == 1f);
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("the mana is full", system.attributes().base(GasExample.MANA) == START);
            requestsBefore = system.serverActivationRequests();
        });

        s.client(EsMpStage.DRIVER, "the driver casts, and is refused while it cools down", b -> b.timeoutMs(25_000)
                .waitUntil("its own copy has the bolt, and full mana", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    return own != null && arcane(own) != null && own.attribute(GasExample.MANA) == START;
                })
                .check("its cheats are off", ctx -> !AbilitySystemCheats.ignoreCooldowns)
                .step("listen to the bolt's commits", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    int handle = arcane(own).handle();
                    own.onAbilityCommitted(committed -> {
                        if (committed.spec().handle() != handle) {
                            return;
                        }
                        AbilityActivation run = own.activation(handle);
                        commitMode = run == null ? "none" : run.mode().name();
                        commitKey = run == null ? 0 : run.activationKey().current();
                        COMMITS.incrementAndGet();
                    });
                })
                // each settle is the idle after the step it precedes: J down for 120 ms
                .settleMs(120)
                .step("press J", ctx -> EsMpClient.hold(ctx, GasExample.ARCANE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the bolt committed", ctx -> COMMITS.get() == 1)
                .timeoutMs(10_000)
                .waitUntil("the bolt has finished, still cooling down", ctx -> !arcane(own(ctx))
                        .isActive())
                .check("cooling down, it is refused right here", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    String why = own.whyNotActivate(arcane(own).handle());
                    ctx.log("why not: " + why);
                    return "on cooldown".equals(why);
                }));

        s.server("switch cooldowns off, for everyone", sc -> EsMpStage.command(sc, "es ability ignorecooldowns true"));
        s.server(
                "the server's own switch is on",
                sc -> sc.check("ignoring cooldowns", AbilitySystemCheats.ignoreCooldowns));

        s.client(EsMpStage.WATCHER, "the watcher is told", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ ignoring cooldowns, as the server said", ctx -> AbilitySystemCheats.ignoreCooldowns));

        s.client(EsMpStage.DRIVER, "the driver casts again, still cooling down", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ told: ignoring cooldowns", ctx -> AbilitySystemCheats.ignoreCooldowns)
                .check("⭐ still cooling down, and nothing here refuses it", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    String why = own.whyNotActivate(arcane(own).handle());
                    ctx.log("why not: " + why);
                    return own.hasTag(GameplayTag.of(GasExample.ARCANE_COOLDOWN_TAG)) && why == null;
                })
                .settleMs(120)
                .step("press J", ctx -> EsMpClient.hold(ctx, GasExample.ARCANE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the bolt committed again", ctx -> COMMITS.get() == 2)
                .check("⭐ here first, as a prediction", ctx -> {
                    ctx.log("second commit: " + commitMode);
                    return "PREDICTING".equals(commitMode);
                })
                .timeoutMs(10_000)
                .settleMs(200)
                .waitUntil("the server's acknowledgement", ctx -> own(ctx).isAcknowledged(commitKey))
                .check("⭐ and the server took it: two casts paid, in the server's copy", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    ctx.log("mana " + own.attribute(GasExample.MANA) + " (base "
                            + own.attributes().base(GasExample.MANA) + ")");
                    return own.attribute(GasExample.MANA) == TWICE
                            && own.attributes().base(GasExample.MANA) == TWICE;
                }));

        s.serverSettle(20);
        s.server("the server was asked twice, and spent twice", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("two requests", system.serverActivationRequests() == requestsBefore + 2);
            sc.check("two casts paid", system.attributes().base(GasExample.MANA) == TWICE);
        });

        s.teardownServer("switch the cheats off again, telling everyone, and take the demo off", sc -> {
            EsMpStage.command(sc, "es ability ignorecooldowns false");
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

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static AbilitySystemComponent own(TestContext ctx) {
        var self = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return self == null ? null : AbilitySystems.of(self);
    }
}
