package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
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
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * A cost and a cooldown, predicted (doc 41 §17.11): the GAS example's arcane bolt (J) on the driver, a watcher beside
 * it.
 *
 * <ol>
 *   <li>The press: on the driver's own client, the mana goes and the cooldown starts on the commit's tick, while its
 *       run is still a prediction.</li>
 *   <li>The answer: once the server's acknowledgement is in, the mana is spent once (never twice, not even for a
 *       frame) and the cooldown is the server's copy.</li>
 *   <li>A press while it cools down is refused on the client, and the server never hears of it.</li>
 *   <li>The watcher sees the bolt's channelling and its cooldown on the driver's body.</li>
 * </ol>
 *
 * <p>Seeded: the example is written by {@code es_gas} into a library this run is copied from.
 */
@LDLRegister(
        name = "es_mp_gas_predict",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpGasPredictScenario implements MPScenario {

    /** What {@code es_gas} writes. */
    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom("GasDemo"));

    private static final String MOUNT = "body";
    private static final float START = GasExample.MAX_MANA;
    private static final float SPENT = GasExample.MAX_MANA - GasExample.MANA_PER_CAST;

    // ---- what the driver's client recorded, with the tick it happened on ----
    private static final AtomicInteger COMMITS = new AtomicInteger();
    private static volatile int commitTick = -1;
    private static volatile String commitMode = "";
    private static volatile int commitKey;
    private static volatile int manaTick = -1;
    private static volatile int coolingTick = -1;
    private static volatile float lowestMana = Float.MAX_VALUE;
    private static volatile float lowestHeard = Float.MAX_VALUE;
    // ---- and the watcher's ----
    private static volatile boolean watcherSawChannelling;
    private static volatile boolean watcherSawCooldown;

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
        s.server("note how many activations have been asked for", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("the mana is full", system.attributes().base(GasExample.MANA) == START);
            requestsBefore = system.serverActivationRequests();
        });

        s.client(EsMpStage.WATCHER, "the watcher listens to the driver's tags", b -> b.timeoutMs(25_000)
                .waitUntil("the driver's body has arrived here", ctx -> driverSeenBy(ctx) != null)
                .step("listen", ctx -> {
                    AbilitySystemComponent driver = driverSeenBy(ctx);
                    ctx.check(
                            "the watcher is not given the driver's grants",
                            driver.abilities().isEmpty());
                    driver.addTagListener(
                            GameplayTag.of(GasExample.CHANNELING_TAG),
                            EventType.NEW_OR_REMOVED,
                            (tag, now, was) -> watcherSawChannelling |= now > 0);
                    driver.addTagListener(
                            GameplayTag.of(GasExample.ARCANE_COOLDOWN_TAG),
                            EventType.NEW_OR_REMOVED,
                            (tag, now, was) -> watcherSawCooldown |= now > 0);
                }));

        s.client(EsMpStage.DRIVER, "the driver casts the bolt", b -> b.timeoutMs(25_000)
                .waitUntil("its own copy has the bolt, and full mana", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    return own != null && arcane(own) != null && own.attribute(GasExample.MANA) == START;
                })
                .step("listen: the commit, the mana and the cooldown, each with its tick", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    Player self = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    int handle = arcane(own).handle();
                    own.onAbilityCommitted(committed -> {
                        if (committed.spec().handle() != handle) {
                            return;
                        }
                        COMMITS.incrementAndGet();
                        AbilityActivation run = own.activation(handle);
                        commitTick = self.tickCount;
                        commitMode = run == null ? "none" : run.mode().name();
                        commitKey = run == null ? 0 : run.activationKey().current();
                    });
                    own.attributes().addListener((owner, def, oldValue, newValue) -> {
                        if (def == null || !GasExample.MANA.equals(def.id())) {
                            return;
                        }
                        if (newValue < oldValue && manaTick < 0) {
                            manaTick = self.tickCount;
                        }
                        lowestHeard = Math.min(lowestHeard, newValue);
                    });
                    own.addTagListener(
                            GameplayTag.of(GasExample.ARCANE_COOLDOWN_TAG),
                            EventType.NEW_OR_REMOVED,
                            (tag, now, was) -> {
                                if (now > 0 && coolingTick < 0) {
                                    coolingTick = self.tickCount;
                                }
                            });
                })
                // each settle is the idle after the step it precedes: J down for 120 ms
                .settleMs(120)
                .step("press J", ctx -> EsMpClient.hold(ctx, GasExample.ARCANE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the bolt committed", ctx -> COMMITS.get() == 1)
                .check("⭐ on the commit's own tick the mana went and the cooldown began, as a prediction", ctx -> {
                    ctx.log("commit tick " + commitTick + " (" + commitMode + "), mana tick " + manaTick
                            + ", cooling tick " + coolingTick + ", mana " + own(ctx).attribute(GasExample.MANA));
                    return "PREDICTING".equals(commitMode) && manaTick == commitTick && coolingTick == commitTick;
                })
                .timeoutMs(10_000)
                .settleMs(200)
                .waitUntil("the server's acknowledgement arrives — watching the mana every frame", ctx -> {
                    lowestMana = Math.min(lowestMana, own(ctx).attribute(GasExample.MANA));
                    return own(ctx).isAcknowledged(commitKey);
                })
                // Per frame, which is what a bar draws. Within the one state read that brings the answer the base
                // arrives before the acknowledgement (last, as Unreal's), so a listener may hear the cost twice for
                // that instant: Unreal's predicted and replicated copies coexist until the key catches up too
                .check("the mana was spent once, never twice in any frame", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    lowestMana = Math.min(lowestMana, own.attribute(GasExample.MANA));
                    ctx.log("lowest mana seen " + lowestMana + " (heard " + lowestHeard + "), now "
                            + own.attribute(GasExample.MANA) + " (base "
                            + own.attributes().base(GasExample.MANA) + ")");
                    return lowestMana == SPENT
                            && own.attribute(GasExample.MANA) == SPENT
                            && own.attributes().base(GasExample.MANA) == SPENT;
                })
                .check("and nothing predicted is left: the cooldown is the server's copy", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    return own.active().stream().noneMatch(ActiveEffect::isPredicted)
                            && own.hasTag(GameplayTag.of(GasExample.ARCANE_COOLDOWN_TAG));
                })
                .timeoutMs(10_000)
                .waitUntil("the bolt has finished, still cooling down", ctx -> !arcane(own(ctx))
                        .isActive())
                .settleMs(120)
                .step("press J again, while it cools down", ctx -> EsMpClient.hold(ctx, GasExample.ARCANE_KEY))
                .settleMs(300)
                .step("let go", EsMpClient::release)
                .check("refused right here, for the cooldown, with nothing spent", ctx -> {
                    AbilitySystemComponent own = own(ctx);
                    AbilitySpec spec = arcane(own);
                    ctx.log("why not: " + own.whyNotActivate(spec.handle()) + ", commits " + COMMITS.get() + ", mana "
                            + own.attribute(GasExample.MANA));
                    return "on cooldown".equals(own.whyNotActivate(spec.handle()))
                            && !spec.isActive()
                            && COMMITS.get() == 1
                            && own.attribute(GasExample.MANA) == SPENT;
                }));

        s.serverSettle(20);
        s.server("the server was asked once, and spent once", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("one request, not two", system.serverActivationRequests() == requestsBefore + 1);
            sc.check("the mana spent once", system.attributes().base(GasExample.MANA) == SPENT);
        });

        s.client(EsMpStage.WATCHER, "the watcher saw the bolt on the driver", b -> b.timeoutMs(10_000)
                .waitUntil("its channelling and its cooldown", ctx -> watcherSawChannelling && watcherSawCooldown)
                .check("and the cooldown is still on", ctx -> driverSeenBy(ctx)
                        .hasTag(GameplayTag.of(GasExample.ARCANE_COOLDOWN_TAG))));

        s.teardownServer("take the demo off", sc -> EsMpStage.unmount(sc, MOUNT));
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

    @Nullable
    private static AbilitySystemComponent driverSeenBy(TestContext ctx) {
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return driver == null ? null : AbilitySystems.of(driver);
    }
}
