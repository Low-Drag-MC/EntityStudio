package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredGasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>An ability steers its montage from the client, and the server follows</b> — doc 33 §35.31 E–F, the withered GAS
 * example's Strike (F) on the driver, a watcher beside it. The light chain's three stages are not linked: played alone,
 * Strike plays stage 1 and ends. Here the driver's own run relinks stage 1 to stage 2 and then jumps to stage 3 — calls
 * made on the client alone, so the server's montage can only go there by the client's requests (Unreal's
 * {@code ServerCurrentMontageSetNextSectionName} and {@code ServerCurrentMontageJumpToSectionName}).
 *
 * <ol>
 *   <li>The relink is held on the driver until the server answers its key, and then let go.</li>
 *   <li>The server's montage plays stage 2 after stage 1, and then stage 3.</li>
 *   <li>The watcher is told the strike's montage is the body's current one.</li>
 * </ol>
 *
 * <p>⚠️ Seeded: the example is written by {@code es_withered_gas} into a library this run is copied from.
 */
@LDLRegister(name = "es_mp_ability_montage", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAbilityMontageScenario implements MPScenario {

    /** What {@code es_withered_gas} writes. */
    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom("WitheredGasDemo"));
    private static final String MOUNT = "body";

    // ---- the server's strike montage: the sections it moved into ----
    private static final List<String> SERVER_SECTIONS = new CopyOnWriteArrayList<>();
    // ---- the driver's ----
    @Nullable
    private static volatile AbilityActivation strikeRun;
    private static volatile String montage = "";
    // ---- the watcher's ----
    private static volatile boolean watcherSawCurrent;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "replication", "prediction")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -4, 2, 90f));
        s.serverSettle(20);
        s.server("mount the withered GAS demo on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server's copy has the strike", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null && strike(system) != null && blueprintOf(system) != null;
        });
        s.server("write down which sections the server's montages move into", sc -> {
            SERVER_SECTIONS.clear();
            blueprintOf(serverSystem(sc)).montages().addListener(new MontageListener() {
                @Override
                public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
                    SERVER_SECTIONS.add(section);
                }
            });
        });

        s.client(EsMpStage.WATCHER, "the watcher listens to the driver's montages", b -> b
                .timeoutMs(25_000)
                .waitUntil("the driver's body has arrived here", ctx -> driverSeenBy(ctx) != null
                        && blueprintOf(driverSeenBy(ctx)) != null)
                .step("listen", ctx -> {
                    watcherSawCurrent = false;
                    AbilitySystemComponent driver = driverSeenBy(ctx);
                    blueprintOf(driver).montages().addListener(new MontageListener() {
                        @Override
                        public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
                            // a stage in: the ability system's word on which montage is current has arrived by now
                            watcherSawCurrent |= instance.assetRef().equals(driver.getCurrentMontage())
                                    && driver.getAnimatingAbility() == null;
                        }
                    });
                }));

        s.client(EsMpStage.DRIVER, "the driver strikes, and steers its montage from the ability", b -> b
                .timeoutMs(25_000)
                .waitUntil("its own copy has the strike", ctx -> own(ctx) != null && strike(own(ctx)) != null)
                .step("listen for the strike's run", ctx -> {
                    strikeRun = null;
                    montage = "";
                    AbilitySystemComponent own = own(ctx);
                    int handle = strike(own).handle();
                    own.onAbilityActivated(run -> {
                        if (run.spec().handle() == handle) {
                            strikeRun = run;
                        }
                    });
                })
                // ⚠️ A settle is the wait AFTER the next step: here, F held for 80 ms before it is let go
                .settleMs(80)
                .step("press F", ctx -> EsMpClient.hold(ctx, WitheredGasExample.STRIKE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the strike runs here, its montage the body's current one", ctx -> {
                    AbilityActivation run = strikeRun;
                    return run != null && own(ctx).isAnimatingAbility(run) && !own(ctx).getCurrentMontage().isEmpty();
                })
                .step("⭐ from the ability: stage 1 goes on into stage 2 — relinked here, and held until the server "
                        + "answers", ctx -> {
                    montage = own(ctx).getCurrentMontage();
                    ctx.log("the strike plays '" + montage + "', in section '" + own(ctx).getCurrentMontageSectionName()
                            + "'");
                    strikeRun.montageSetNextSectionName("1", "2");
                    // ⚠️ asked in the same step: the server's answer can be back within a tick, and no packet is read
                    // in the middle of a step
                    MontageInstance light = light(ctx);
                    ctx.require("relinked here", light != null && "2".equals(own(ctx).currentMontageGetNextSectionName()));
                    ctx.require("and held", light.isLinkHeld(0));
                })
                .timeoutMs(5_000)
                .waitUntil("⭐ the server answered: let go", ctx -> light(ctx) != null && !light(ctx).isLinkHeld(0))
                .timeoutMs(10_000)
                // ⚠️ and then 200 ms more, for the server too: its montage advances on its own tick, up to one behind this
                // one — a jump that reached it still in stage 1 would take it from 1 to 3, and the link would never have
                // been seen to work. Stage 2 is over half a second long
                .settleMs(200)
                .waitUntil("into stage 2 here", ctx -> "2".equals(own(ctx).getCurrentMontageSectionName()))
                .step("⭐ from the ability: jump to stage 3", ctx -> strikeRun.montageJumpToSection("3"))
                .check("in stage 3 here", ctx -> "3".equals(own(ctx).getCurrentMontageSectionName())));

        s.serverSettle(20);
        s.server("⭐ the server's montage went where the client asked: stage 2, then stage 3", sc -> {
            sc.log("the server's sections: " + SERVER_SECTIONS);
            sc.check("stage 2 after stage 1 — the link nobody made on the server", SERVER_SECTIONS.contains("2"));
            sc.check("then stage 3 — the jump nobody made on the server",
                    SERVER_SECTIONS.indexOf("3") > SERVER_SECTIONS.indexOf("2"));
        });

        s.client(EsMpStage.WATCHER, "the watcher was told which montage was current", b -> b
                .timeoutMs(10_000)
                .waitUntil("⭐ the strike's, with nobody animating it here", ctx -> watcherSawCurrent));

        s.teardownServer("take the demo off", sc -> EsMpStage.unmount(sc, MOUNT));
    }

    /** The strike's grant, found by its asset rather than by a name the library may have numbered. */
    @Nullable
    private static AbilitySpec strike(AbilitySystemComponent system) {
        for (AbilitySpec spec : system.abilities()) {
            // ⚠️ case aside: a library names an asset by its file, which it writes in lower case
            if (spec.def().id().toLowerCase(java.util.Locale.ROOT).contains("strikeability")) {
                return spec;
            }
        }
        return null;
    }

    @Nullable
    private static AnimationBlueprintComponent blueprintOf(@Nullable AbilitySystemComponent system) {
        return system == null ? null : MontagePlays.blueprintOf(system.owner());
    }

    /** The strike's montage on the driver's own copy, while it plays. */
    @Nullable
    private static MontageInstance light(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprintOf(own(ctx));
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isActive() && instance.assetRef().equals(montage)) {
                return instance;
            }
        }
        return null;
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(ServerContext sc) {
        var driver = sc.player(EsMpStage.DRIVER);
        return driver == null ? null : AbilitySystems.of(driver);
    }

    /** ⚠️ Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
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
