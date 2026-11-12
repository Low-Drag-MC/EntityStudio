package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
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
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An effect changed while it is on, as both clients see it</b> — doc 33 §38b: the server takes a stack off an effect
 * on the driver, sets its Set By Caller number and its level, and then takes it off by its asset tag; the driver's own
 * client and a watcher each hold a copy and follow every step.
 *
 * <ol>
 *   <li>Three stacks of a blessing worth 2 each: both copies have three, and the max health they work out is up 6.</li>
 *   <li>One stack off, the number set to 5, the level to 3: both copies have two stacks at level three, up 10 — and the
 *       effect still on, a count taken down being no removal.</li>
 *   <li>Taken off by its asset tag: both copies gone, and the max health back.</li>
 * </ol>
 *
 * <p>⚠️ Seeded: the GAS demo is written by {@code es_gas}. The blessing is registered from Java in each process, so a
 * client makes its copy from its own.
 */
@LDLRegister(
        name = "es_mp_effect_edit",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpEffectEditScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom("GasDemo"));
    private static final String MOUNT = "body";
    private static final GameplayTag AMOUNT = GameplayTag.of("data.mpedit.amount");
    private static final GameplayTag BLESSED = GameplayTag.of("effect.mpedit.blessed");
    private static final float EPS = 1e-3f;

    /** What this process saw the driver's max health at before the blessing — each process its own. */
    private static volatile float before = Float.NaN;
    /** The server's handle for the blessing. */
    private int handle;

    /** Max health as the Set By Caller says, a stack, stacking to four — registered from Java on every side. */
    private static EffectDef blessing() {
        return GameplayEffects.define(EffectDef.builder("estest:mp_edit_blessing")
                .lasting(120f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 4)
                .modifier(EffectModifier.of(
                        AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(BLESSED)))
                .build());
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "effects", "replication", "needs-library")
                .scenarioTimeoutMs(180_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -4, 2, 90f));
        s.serverSettle(20);
        s.server("mount the GAS demo on the driver", sc -> {
            blessing();
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server's copy has its vitals", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null && system.attributes().has(AttributeSets.MAX_HEALTH);
        });
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "the blessing known here, and the max health before it", b -> b.timeoutMs(25_000)
                    .waitUntil(
                            "the driver's body has arrived here",
                            ctx -> driverSeenBy(ctx) != null
                                    && driverSeenBy(ctx).attributes().has(AttributeSets.MAX_HEALTH))
                    .step("note it", ctx -> {
                        blessing();
                        before = driverSeenBy(ctx).attribute(AttributeSets.MAX_HEALTH);
                        ctx.log("max health before: " + before);
                    }));
        }

        s.server("three stacks of a blessing worth 2 each", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            for (int i = 0; i < 3; i++) {
                handle = system.applyEffect(EffectSpec.of(blessing()).setByCaller(AMOUNT, 2f), 0);
            }
            sc.check("it is on, three stacks", handle > 0 && system.getActiveGameplayEffectStackCount(handle) == 3);
        });
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "a copy of three stacks", b -> b.timeoutMs(10_000)
                    .waitUntil(
                            "it arrived",
                            ctx -> copyOf(ctx) != null && copyOf(ctx).stacks() == 3)
                    .check("up 6", ctx -> {
                        float now = driverSeenBy(ctx).attribute(AttributeSets.MAX_HEALTH);
                        ctx.log("max health " + now);
                        return Math.abs(now - (before + 6f)) < EPS;
                    }));
        }

        s.server("one stack off, the number 5, the level 3", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            sc.check("one stack off", system.removeActiveGameplayEffect(handle, 1));
            system.updateActiveGameplayEffectSetByCallerMagnitude(handle, AMOUNT, 5f);
            system.setActiveGameplayEffectLevel(handle, 3);
            sc.check("two stacks at level three here", system.getActiveGameplayEffectStackCount(handle) == 2);
        });
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "⭐ the copy follows: two stacks at level three, up 10", b -> b.timeoutMs(10_000)
                    .waitUntil("two stacks at level three", ctx -> {
                        ActiveEffect copy = copyOf(ctx);
                        return copy != null && copy.stacks() == 2 && copy.spec().level() == 3;
                    })
                    .check("⭐ up 10 — the server's new number, at the new count", ctx -> {
                        float now = driverSeenBy(ctx).attribute(AttributeSets.MAX_HEALTH);
                        ctx.log("max health " + now);
                        return Math.abs(now - (before + 10f)) < EPS;
                    }));
        }

        s.server(
                "taken off by its asset tag",
                sc -> sc.check(
                        "one came off",
                        serverSystem(sc).removeActiveEffectsWithTags(GameplayTagContainer.of(BLESSED)) == 1));
        for (String client : List.of(EsMpStage.DRIVER, EsMpStage.WATCHER)) {
            s.client(client, "the copy goes with it", b -> b.timeoutMs(10_000)
                    .waitUntil("gone", ctx -> copyOf(ctx) == null)
                    .check(
                            "and the max health back",
                            ctx -> Math.abs(driverSeenBy(ctx).attribute(AttributeSets.MAX_HEALTH) - before) < EPS));
        }

        s.teardownServer("take the demo off", sc -> EsMpStage.unmount(sc, MOUNT));
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(ServerContext sc) {
        var driver = sc.player(EsMpStage.DRIVER);
        return driver == null ? null : AbilitySystems.of(driver);
    }

    /** ⚠️ Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static AbilitySystemComponent driverSeenBy(TestContext ctx) {
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return driver == null ? null : AbilitySystems.of(driver);
    }

    /** This client's copy of the blessing on the driver, or null. */
    @Nullable
    private static ActiveEffect copyOf(TestContext ctx) {
        AbilitySystemComponent driver = driverSeenBy(ctx);
        if (driver == null) {
            return null;
        }
        for (ActiveEffect effect : driver.active()) {
            if (effect.def().id().equals("estest:mp_edit_blessing")) {
                return effect;
            }
        }
        return null;
    }
}
