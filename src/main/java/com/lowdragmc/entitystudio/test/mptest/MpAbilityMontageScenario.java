package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An ability steers its montage from the client, and the server follows</b> — doc 33 §35.31 E–F, the wither queen's
 * Dodge (left alt) on the driver, a watcher beside it. The dodge montage's four sections are not linked: played alone,
 * the dodge plays the one its direction picks — back, with nothing held — and ends. Here the driver's own run relinks
 * back to left and then jumps to right — calls made on the client alone, so the server's montage can only go there by
 * the client's requests (Unreal's {@code ServerCurrentMontageSetNextSectionName} and
 * {@code ServerCurrentMontageJumpToSectionName}).
 *
 * <ol>
 *   <li>The relink is held on the driver until the server answers its key, and then let go.</li>
 *   <li>The server's montage plays left after back, and then right.</li>
 *   <li>The watcher is told the dodge's montage is the body's current one.</li>
 * </ol>
 *
 * <p>⚠️ Seeded: the prefab is written by {@code es_ares_wither_queen} into a library this run is copied from.
 */
@LDLRegister(
        name = "es_mp_ability_montage",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAbilityMontageScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(AresWitherQueenExample.PREFAB);
    private static final String MOUNT = "body";
    /** The section the dodge plays with nothing held, the one it is relinked on to, and the one jumped to. */
    private static final String FIRST = "B";

    private static final String LINKED = "L";
    private static final String JUMPED = "R";

    // ---- the server's dodge montage: the sections it moved into ----
    private static final List<String> SERVER_SECTIONS = new CopyOnWriteArrayList<>();
    // ---- the driver's ----
    @Nullable
    private static volatile AbilityActivation dodgeRun;

    private static volatile String montage = "";
    // ---- the watcher's ----
    private static volatile boolean watcherSawCurrent;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "replication", "prediction", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -4, 2, 90f));
        s.serverSettle(20);
        s.server("mount the wither queen on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server's copy has the dodge", sc -> {
            AbilitySystemComponent system = serverSystem(sc);
            return system != null && dodge(system) != null && blueprintOf(system) != null;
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

        s.client(EsMpStage.WATCHER, "the watcher listens to the driver's montages", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "the driver's body has arrived here",
                        ctx -> driverSeenBy(ctx) != null && blueprintOf(driverSeenBy(ctx)) != null)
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

        // third person: her controls are third person only
        s.client(EsMpStage.DRIVER, "the driver dodges, and steers its montage from the ability", b -> b.step(
                        "behind the shoulder", EsMpClient::thirdPerson)
                .settleMs(400)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(25_000)
                .waitUntil("its own copy has the dodge", ctx -> own(ctx) != null && dodge(own(ctx)) != null)
                .step("listen for the dodge's run", ctx -> {
                    dodgeRun = null;
                    montage = "";
                    AbilitySystemComponent own = own(ctx);
                    int handle = dodge(own).handle();
                    own.onAbilityActivated(run -> {
                        if (run.spec().handle() == handle) {
                            dodgeRun = run;
                        }
                    });
                })
                // ⚠️ A settle is the wait AFTER the next step: here, alt held for 80 ms before it is let go
                .settleMs(80)
                .step("press left alt, no direction held", ctx -> EsMpClient.hold(ctx, AresWitherQueenInput.DODGE_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("the dodge runs here, its montage the body's current one", ctx -> {
                    AbilityActivation run = dodgeRun;
                    return run != null
                            && own(ctx).isAnimatingAbility(run)
                            && !own(ctx).getCurrentMontage().isEmpty();
                })
                .step(
                        "⭐ from the ability: back goes on into left — relinked here, and held until the server answers",
                        ctx -> {
                            montage = own(ctx).getCurrentMontage();
                            ctx.log("the dodge plays '" + montage + "', in section '"
                                    + own(ctx).getCurrentMontageSectionName() + "'");
                            ctx.require(
                                    "it started back, as nothing was held",
                                    FIRST.equals(own(ctx).getCurrentMontageSectionName()));
                            dodgeRun.montageSetNextSectionName(FIRST, LINKED);
                            // ⚠️ asked in the same step: the server's answer can be back within a tick, and no packet
                            // is read
                            // in the middle of a step
                            MontageInstance played = played(ctx);
                            ctx.require(
                                    "relinked here",
                                    played != null && LINKED.equals(own(ctx).currentMontageGetNextSectionName()));
                            ctx.require("and held", played.isLinkHeld(dodgeSection(FIRST)));
                        })
                .timeoutMs(5_000)
                .waitUntil(
                        "⭐ the server answered: let go",
                        ctx -> played(ctx) != null && !played(ctx).isLinkHeld(dodgeSection(FIRST)))
                .timeoutMs(10_000)
                // ⚠️ and then 200 ms more, for the server too: its montage advances on its own tick, up to one behind
                // this
                // one — a jump that reached it still in the first section would take it straight to the third, and the
                // link would never have been seen to work. Left is over a second long
                .settleMs(200)
                .waitUntil("into left here", ctx -> LINKED.equals(own(ctx).getCurrentMontageSectionName()))
                .step("⭐ from the ability: jump to right", ctx -> dodgeRun.montageJumpToSection(JUMPED))
                .check("in right here", ctx -> JUMPED.equals(own(ctx).getCurrentMontageSectionName())));

        s.serverSettle(20);
        s.server("⭐ the server's montage went where the client asked: left, then right", sc -> {
            sc.log("the server's sections: " + SERVER_SECTIONS);
            sc.check("left after back — the link nobody made on the server", SERVER_SECTIONS.contains(LINKED));
            sc.check(
                    "then right — the jump nobody made on the server",
                    SERVER_SECTIONS.indexOf(JUMPED) > SERVER_SECTIONS.indexOf(LINKED));
        });

        s.client(EsMpStage.WATCHER, "the watcher was told which montage was current", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ the dodge's, with nobody animating it here", ctx -> watcherSawCurrent));

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("take the queen off", sc -> EsMpStage.unmount(sc, MOUNT));
    }

    /** The dodge's grant, found by its asset rather than by a name the library may have numbered. */
    @Nullable
    private static AbilitySpec dodge(AbilitySystemComponent system) {
        for (AbilitySpec spec : system.abilities()) {
            // ⚠️ case aside: a library names an asset by its file, which it writes in lower case
            if (spec.def().id().toLowerCase(Locale.ROOT).contains("dodge")) {
                return spec;
            }
        }
        return null;
    }

    /** Where {@code name} is among the dodge montage's sections, which is how a link is held. */
    private static int dodgeSection(String name) {
        return AresMoves.DODGE_SECTIONS.indexOf(name);
    }

    @Nullable
    private static AnimationBlueprintComponent blueprintOf(@Nullable AbilitySystemComponent system) {
        return system == null ? null : MontagePlays.blueprintOf(system.owner());
    }

    /** The dodge's montage on the driver's own copy, while it plays. */
    @Nullable
    private static MontageInstance played(TestContext ctx) {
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
